package br.com.codecacto.kmplib.imageeditor

import kotlin.math.hypot

/** A ferramenta escolhida na barra do [PhotoEditor]. */
enum class PhotoEditorTool {
    /** Traço livre com o dedo. */
    DRAW,

    /** Círculo (elipse) do ponto onde o dedo desceu até onde soltou. */
    CIRCLE,

    /** Seta do ponto onde o dedo desceu (cauda) até onde soltou (ponta). */
    ARROW,

    /** Toca no ponto, digita, o texto aparece ali com fundo legível. */
    TEXT,
}

/**
 * As 4 cores de marca. São cor de TINTA sobre a foto (conteúdo da imagem), não cor de tema: não mudam com o
 * claro/escuro do app nem com a marca dele. [argb] = 0xAARRGGBB.
 */
enum class PhotoEditorColor(val argb: Long) {
    RED(0xFFE53935),
    YELLOW(0xFFFFD600),
    WHITE(0xFFFFFFFF),
    BLACK(0xFF111111),
    ;

    /** Cor clara (amarelo, branco): o texto ganha fundo escuro; as escuras ganham fundo claro. */
    val isLight: Boolean get() = this == YELLOW || this == WHITE
}

/**
 * As 2 espessuras. Valem em fração do MENOR lado da imagem, para a marca ter o mesmo peso visual na tela e na foto
 * exportada, em qualquer resolução.
 *
 * @property strokeFraction largura do traço / menor lado.
 * @property textFraction altura da letra / menor lado.
 */
enum class PhotoEditorStrokeWidth(val strokeFraction: Float, val textFraction: Float) {
    THIN(0.008f, 0.045f),
    THICK(0.018f, 0.065f),
}

/** Um ponto em coordenadas NORMALIZADAS da imagem: (0,0) canto superior esquerdo, (1,1) inferior direito. */
data class MarkPoint(val x: Float, val y: Float) {
    /** Distância a [other] em unidades normalizadas (largura e altura da imagem valem 1). */
    fun distanceTo(other: MarkPoint): Float = hypot(x - other.x, y - other.y)

    /** Este ponto preso à imagem (o dedo pode sair dela arrastando). */
    fun clamped(): MarkPoint = MarkPoint(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
}

/** Uma marca sobre a foto. Imutável: o histórico guarda listas delas. */
sealed interface PhotoMark {
    val color: PhotoEditorColor
    val width: PhotoEditorStrokeWidth

    /** Traço livre. Um ponto só = um pingo (toque sem arrastar). */
    data class Freehand(
        val points: List<MarkPoint>,
        override val color: PhotoEditorColor,
        override val width: PhotoEditorStrokeWidth,
    ) : PhotoMark

    /** Elipse inscrita no retângulo de [start] a [end]. */
    data class Circle(
        val start: MarkPoint,
        val end: MarkPoint,
        override val color: PhotoEditorColor,
        override val width: PhotoEditorStrokeWidth,
    ) : PhotoMark

    /** Seta de [start] (cauda) a [end] (ponta). */
    data class Arrow(
        val start: MarkPoint,
        val end: MarkPoint,
        override val color: PhotoEditorColor,
        override val width: PhotoEditorStrokeWidth,
    ) : PhotoMark

    /** Texto centrado em [center], com fundo que contrasta com a [color]. */
    data class Text(
        val center: MarkPoint,
        val text: String,
        override val color: PhotoEditorColor,
        override val width: PhotoEditorStrokeWidth,
    ) : PhotoMark {
        override fun toString(): String = "Text(center=$center, length=${text.length}, color=$color, width=$width)"
    }
}

/**
 * Arrasto menor que isto (fração da imagem) não vira círculo nem seta — foi toque sem querer. O traço livre vira
 * pingo, que é marca legítima.
 */
const val PHOTO_EDITOR_MIN_SHAPE_DRAG: Float = 0.015f

/** Limite do texto digitado (uma etiqueta, não um parágrafo). */
const val PHOTO_EDITOR_MAX_TEXT_LENGTH: Int = 80

/**
 * O estado PURO do editor: marcas, histórico de desfazer/refazer, a marca em andamento, o texto sendo digitado e a
 * ferramenta/cor/espessura escolhidas. Cada operação devolve um modelo novo — é o que o [PhotoEditorState] guarda e o
 * que o teste exercita sem Compose.
 *
 * Histórico por FOTOGRAFIA da lista: cada mudança empilha a lista anterior. As listas são curtas (dezenas de marcas),
 * e assim "Limpar tudo" também se desfaz.
 */
data class PhotoEditorModel(
    val marks: List<PhotoMark> = emptyList(),
    val undoStack: List<List<PhotoMark>> = emptyList(),
    val redoStack: List<List<PhotoMark>> = emptyList(),
    val draft: PhotoMark? = null,
    val tool: PhotoEditorTool = PhotoEditorTool.DRAW,
    val color: PhotoEditorColor = PhotoEditorColor.RED,
    val width: PhotoEditorStrokeWidth = PhotoEditorStrokeWidth.THICK,
    /** Ponto onde o texto vai entrar enquanto a pessoa digita; `null` = sem diálogo de texto. */
    val pendingTextAt: MarkPoint? = null,
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val hasMarks: Boolean get() = marks.isNotEmpty()

    /** O que se desenha: as marcas mais a que está sendo feita agora. */
    val visibleMarks: List<PhotoMark> get() = draft?.let { marks + it } ?: marks

    fun selectTool(tool: PhotoEditorTool): PhotoEditorModel = copy(tool = tool, draft = null, pendingTextAt = null)
    fun selectColor(color: PhotoEditorColor): PhotoEditorModel = copy(color = color)
    fun selectWidth(width: PhotoEditorStrokeWidth): PhotoEditorModel = copy(width = width)

    /** O dedo desceu no ponto [at]. Com a ferramenta de texto não faz nada: texto entra pelo toque ([tapAt]). */
    fun beginStroke(at: MarkPoint): PhotoEditorModel {
        val p = at.clamped()
        val nova: PhotoMark = when (tool) {
            PhotoEditorTool.DRAW -> PhotoMark.Freehand(listOf(p), color, width)
            PhotoEditorTool.CIRCLE -> PhotoMark.Circle(p, p, color, width)
            PhotoEditorTool.ARROW -> PhotoMark.Arrow(p, p, color, width)
            PhotoEditorTool.TEXT -> return this
        }
        return copy(draft = nova)
    }

    /** O dedo andou até [to]. */
    fun extendStroke(to: MarkPoint): PhotoEditorModel {
        val p = to.clamped()
        return when (val d = draft) {
            null -> this
            is PhotoMark.Freehand ->
                // Ponto praticamente em cima do anterior não acrescenta nada ao traço, só peso.
                if (d.points.last().distanceTo(p) < 0.0015f) this else copy(draft = d.copy(points = d.points + p))
            is PhotoMark.Circle -> copy(draft = d.copy(end = p))
            is PhotoMark.Arrow -> copy(draft = d.copy(end = p))
            is PhotoMark.Text -> this
        }
    }

    /** O dedo subiu: a marca em andamento entra no histórico (círculo/seta curtos demais são descartados). */
    fun endStroke(): PhotoEditorModel {
        val d = draft ?: return this
        val valida = when (d) {
            is PhotoMark.Freehand -> d.points.isNotEmpty()
            is PhotoMark.Circle -> d.start.distanceTo(d.end) >= PHOTO_EDITOR_MIN_SHAPE_DRAG
            is PhotoMark.Arrow -> d.start.distanceTo(d.end) >= PHOTO_EDITOR_MIN_SHAPE_DRAG
            is PhotoMark.Text -> d.text.isNotBlank()
        }
        return if (valida) commit(marks + d).copy(draft = null) else copy(draft = null)
    }

    /** A marca em andamento some sem entrar no histórico (o segundo dedo desceu: é pinça, não desenho). */
    fun cancelStroke(): PhotoEditorModel = copy(draft = null)

    /** Toque simples em [at]: com a ferramenta de texto abre a digitação ali. */
    fun tapAt(at: MarkPoint): PhotoEditorModel =
        if (tool == PhotoEditorTool.TEXT) copy(pendingTextAt = at.clamped()) else this

    /** Confirma o texto digitado (em branco = nada entra). */
    fun confirmText(text: String): PhotoEditorModel {
        val at = pendingTextAt ?: return this
        val limpo = text.trim().take(PHOTO_EDITOR_MAX_TEXT_LENGTH)
        if (limpo.isEmpty()) return copy(pendingTextAt = null)
        return commit(marks + PhotoMark.Text(at, limpo, color, width)).copy(pendingTextAt = null)
    }

    fun cancelText(): PhotoEditorModel = copy(pendingTextAt = null)

    fun undo(): PhotoEditorModel {
        if (!canUndo) return this
        return copy(
            marks = undoStack.last(),
            undoStack = undoStack.dropLast(1),
            redoStack = redoStack + listOf(marks),
            draft = null,
        )
    }

    fun redo(): PhotoEditorModel {
        if (!canRedo) return this
        return copy(
            marks = redoStack.last(),
            redoStack = redoStack.dropLast(1),
            undoStack = undoStack + listOf(marks),
            draft = null,
        )
    }

    /** Tira todas as marcas — e entra no histórico, então "Desfazer" traz de volta. */
    fun clear(): PhotoEditorModel = if (!hasMarks) copy(draft = null) else commit(emptyList()).copy(draft = null)

    private fun commit(novas: List<PhotoMark>): PhotoEditorModel =
        copy(marks = novas, undoStack = undoStack + listOf(marks), redoStack = emptyList())
}
