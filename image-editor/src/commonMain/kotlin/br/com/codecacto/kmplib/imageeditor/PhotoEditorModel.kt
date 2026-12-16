package br.com.codecacto.kmplib.imageeditor

import br.com.codecacto.kmplib.core.text.takeSafe
import kotlin.math.hypot

/** A ferramenta escolhida na barra do [PhotoEditor]. */
enum class PhotoEditorTool {
    /** Traço livre com o dedo. */
    DRAW,

    /** Círculo (elipse) do ponto onde o dedo desceu até onde soltou. */
    CIRCLE,

    /** Seta do ponto onde o dedo desceu (cauda) até onde soltou (ponta). */
    ARROW,

    /**
     * Texto digitado DIRETO sobre a foto (2.392.0, como no Instagram): o botão abre a caixa no meio da área visível,
     * o toque na foto abre a caixa naquele ponto; o texto sai com fundo legível.
     */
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

/**
 * Uma marca sobre a foto. Imutável: o histórico guarda listas delas.
 *
 * Desde a 2.390.0 toda marca tem [transform] (tamanho e giro, default sem nenhum) e pode ser movida depois de
 * colocada ([translated]); quem já cria marcas pelos construtores não muda nada — o parâmetro novo é o último e tem
 * default.
 */
sealed interface PhotoMark {
    val color: PhotoEditorColor
    val width: PhotoEditorStrokeWidth

    /** Tamanho e giro aplicados em torno do centro da marca (ver [MarkTransform]). */
    val transform: MarkTransform

    /** O ponto que representa a marca para mantê-la sobre a foto ao arrastar (centro da geometria, normalizado). */
    val anchor: MarkPoint

    /** A mesma marca deslocada de ([dx], [dy]) em coordenadas normalizadas. */
    fun translated(dx: Float, dy: Float): PhotoMark

    /** A mesma marca com outra [MarkTransform]. */
    fun withTransform(transform: MarkTransform): PhotoMark

    /** A mesma marca com outra cor e espessura (marca selecionada + toque na paleta). */
    fun restyled(color: PhotoEditorColor, width: PhotoEditorStrokeWidth): PhotoMark

    /** Traço livre. Um ponto só = um pingo (toque sem arrastar). */
    data class Freehand(
        val points: List<MarkPoint>,
        override val color: PhotoEditorColor,
        override val width: PhotoEditorStrokeWidth,
        override val transform: MarkTransform = MarkTransform.Identity,
    ) : PhotoMark {
        override val anchor: MarkPoint
            get() = if (points.isEmpty()) MarkPoint(0.5f, 0.5f) else MarkPoint(
                (points.minOf { it.x } + points.maxOf { it.x }) / 2f,
                (points.minOf { it.y } + points.maxOf { it.y }) / 2f,
            )

        override fun translated(dx: Float, dy: Float): PhotoMark = copy(points = points.map { MarkPoint(it.x + dx, it.y + dy) })
        override fun withTransform(transform: MarkTransform): PhotoMark = copy(transform = transform)
        override fun restyled(color: PhotoEditorColor, width: PhotoEditorStrokeWidth): PhotoMark = copy(color = color, width = width)
    }

    /** Elipse inscrita no retângulo de [start] a [end]. */
    data class Circle(
        val start: MarkPoint,
        val end: MarkPoint,
        override val color: PhotoEditorColor,
        override val width: PhotoEditorStrokeWidth,
        override val transform: MarkTransform = MarkTransform.Identity,
    ) : PhotoMark {
        override val anchor: MarkPoint get() = MarkPoint((start.x + end.x) / 2f, (start.y + end.y) / 2f)
        override fun translated(dx: Float, dy: Float): PhotoMark =
            copy(start = MarkPoint(start.x + dx, start.y + dy), end = MarkPoint(end.x + dx, end.y + dy))
        override fun withTransform(transform: MarkTransform): PhotoMark = copy(transform = transform)
        override fun restyled(color: PhotoEditorColor, width: PhotoEditorStrokeWidth): PhotoMark = copy(color = color, width = width)
    }

    /** Seta de [start] (cauda) a [end] (ponta). */
    data class Arrow(
        val start: MarkPoint,
        val end: MarkPoint,
        override val color: PhotoEditorColor,
        override val width: PhotoEditorStrokeWidth,
        override val transform: MarkTransform = MarkTransform.Identity,
    ) : PhotoMark {
        override val anchor: MarkPoint get() = MarkPoint((start.x + end.x) / 2f, (start.y + end.y) / 2f)
        override fun translated(dx: Float, dy: Float): PhotoMark =
            copy(start = MarkPoint(start.x + dx, start.y + dy), end = MarkPoint(end.x + dx, end.y + dy))
        override fun withTransform(transform: MarkTransform): PhotoMark = copy(transform = transform)
        override fun restyled(color: PhotoEditorColor, width: PhotoEditorStrokeWidth): PhotoMark = copy(color = color, width = width)
    }

    /** Texto centrado em [center], com fundo que contrasta com a [color]. */
    data class Text(
        val center: MarkPoint,
        val text: String,
        override val color: PhotoEditorColor,
        override val width: PhotoEditorStrokeWidth,
        override val transform: MarkTransform = MarkTransform.Identity,
    ) : PhotoMark {
        override val anchor: MarkPoint get() = center
        override fun translated(dx: Float, dy: Float): PhotoMark = copy(center = MarkPoint(center.x + dx, center.y + dy))
        override fun withTransform(transform: MarkTransform): PhotoMark = copy(transform = transform)
        override fun restyled(color: PhotoEditorColor, width: PhotoEditorStrokeWidth): PhotoMark = copy(color = color, width = width)

        override fun toString(): String =
            "Text(center=$center, length=${text.length}, color=$color, width=$width, transform=$transform)"
    }
}

/**
 * O que um dedo que DESCE faz no [PhotoEditor] (2.390.0) — a regra de "desenhar ou mexer", pura e testada
 * ([PhotoEditorModel.pressAction]).
 */
enum class PhotoEditorPress {
    /** Fora de qualquer marca: a ferramenta atual age (desenha; com Texto, o toque abre a digitação). */
    USE_TOOL,

    /** Sobre uma marca que se pega direto: arrastar move, pinça muda tamanho/giro, toque seleciona (texto: edita). */
    MOVE_MARK,

    /**
     * Sobre um traço/círculo/seta NÃO selecionado com a ferramenta Riscar: arrastar DESENHA por cima (riscar sobre o
     * que já foi riscado nunca é bloqueado); só o toque sem arrastar seleciona a marca.
     */
    DRAW_OR_SELECT,
}

/**
 * Arrasto menor que isto (fração da imagem) não vira círculo nem seta — foi toque sem querer. O traço livre vira
 * pingo, que é marca legítima.
 */
const val PHOTO_EDITOR_MIN_SHAPE_DRAG: Float = 0.015f

/** Limite do texto digitado (uma etiqueta, não um parágrafo). */
const val PHOTO_EDITOR_MAX_TEXT_LENGTH: Int = 80

/**
 * O estado PURO do editor: marcas, histórico de desfazer/refazer, a marca em andamento, o texto sendo digitado, a
 * marca selecionada e a ferramenta/cor/espessura escolhidas. Cada operação devolve um modelo novo — é o que o
 * [PhotoEditorState] guarda e o que o teste exercita sem Compose.
 *
 * Histórico por FOTOGRAFIA da lista: cada mudança empilha a lista anterior. As listas são curtas (dezenas de marcas),
 * e assim "Limpar tudo" também se desfaz. Mexer numa marca (2.390.0) — mover, girar, mudar o tamanho, trocar o texto,
 * a cor ou excluir — também é UMA entrada: o gesto inteiro (descer o dedo, arrastar, pinçar, soltar) vira uma
 * fotografia só ([beginManipulation] … [endManipulation]), e não uma por quadro.
 */
data class PhotoEditorModel(
    val marks: List<PhotoMark> = emptyList(),
    val undoStack: List<List<PhotoMark>> = emptyList(),
    val redoStack: List<List<PhotoMark>> = emptyList(),
    val draft: PhotoMark? = null,
    val tool: PhotoEditorTool = PhotoEditorTool.DRAW,
    val color: PhotoEditorColor = PhotoEditorColor.RED,
    val width: PhotoEditorStrokeWidth = PhotoEditorStrokeWidth.THICK,
    /** Ponto onde o texto NOVO vai entrar enquanto a pessoa digita; `null` = nenhum texto novo em digitação. */
    val pendingTextAt: MarkPoint? = null,
    /** A marca selecionada (índice em [marks]); `null` = nenhuma. Não entra no histórico. */
    val selectedIndex: Int? = null,
    /** As marcas de ANTES do gesto em andamento sobre a marca selecionada; `null` = nenhum gesto. */
    val manipulationBase: List<PhotoMark>? = null,
    /** O texto já colocado que está sendo editado (índice em [marks]); `null` = nenhum. */
    val editingTextIndex: Int? = null,
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val hasMarks: Boolean get() = marks.isNotEmpty()

    /** O que se desenha: as marcas mais a que está sendo feita agora. */
    val visibleMarks: List<PhotoMark> get() = draft?.let { marks + it } ?: marks

    /** A marca selecionada, se houver. */
    val selectedMark: PhotoMark? get() = selectedIndex?.let { marks.getOrNull(it) }

    /** O texto em edição, se houver. */
    val editingText: PhotoMark.Text? get() = editingTextIndex?.let { marks.getOrNull(it) as? PhotoMark.Text }

    /** Há um gesto em andamento sobre a marca selecionada. */
    val isManipulating: Boolean get() = manipulationBase != null

    /**
     * Há um texto em digitação (novo ou edição). O nome vem de quando a digitação era num diálogo; desde a 2.392.0 é a
     * caixa sobre a foto ([isEditingText] é o mesmo valor).
     */
    val isTextDialogOpen: Boolean get() = pendingTextAt != null || editingText != null

    /** Há um texto sendo digitado sobre a foto (novo ou edição) — 2.392.0. */
    val isEditingText: Boolean get() = isTextDialogOpen

    /**
     * O que se desenha na foto enquanto a caixa de texto está aberta (2.392.0): as marcas visíveis SEM o texto que está
     * sendo editado — ele aparece na caixa de digitação, não duas vezes.
     */
    val marksOnCanvas: List<PhotoMark>
        get() {
            val editando = editingTextIndex?.takeIf { editingText != null } ?: return visibleMarks
            return visibleMarks.filterIndexed { i, _ -> i != editando }
        }

    fun selectTool(tool: PhotoEditorTool): PhotoEditorModel = copy(tool = tool, draft = null, pendingTextAt = null).semSelecao()

    /**
     * Escolhe a cor das próximas marcas; com uma marca selecionada, ela muda de cor também (entra no histórico).
     * Com um texto em digitação (2.392.0), a cor vale para a caixa na hora e entra no histórico junto com o texto, ao
     * concluir ([confirmText]) — uma entrada só.
     */
    fun selectColor(color: PhotoEditorColor): PhotoEditorModel = copy(color = color).restyleSelected()

    /** Escolhe a espessura das próximas marcas; com uma marca selecionada, ela muda também (entra no histórico). */
    fun selectWidth(width: PhotoEditorStrokeWidth): PhotoEditorModel = copy(width = width).restyleSelected()

    private fun restyleSelected(): PhotoEditorModel {
        if (editingTextIndex != null) return this // aplicado no confirmText, junto com o texto
        val i = selectedIndex ?: return this
        val m = marks.getOrNull(i) ?: return this
        if (m.color == color && m.width == width) return this
        return commit(marks.replaced(i, m.restyled(color, width)))
    }

    /** O dedo desceu no ponto [at]. Com a ferramenta de texto não faz nada: texto entra pelo toque ([tapAt]). */
    fun beginStroke(at: MarkPoint): PhotoEditorModel {
        val p = at.clamped()
        val nova: PhotoMark = when (tool) {
            PhotoEditorTool.DRAW -> PhotoMark.Freehand(listOf(p), color, width)
            PhotoEditorTool.CIRCLE -> PhotoMark.Circle(p, p, color, width)
            PhotoEditorTool.ARROW -> PhotoMark.Arrow(p, p, color, width)
            PhotoEditorTool.TEXT -> return this
        }
        return copy(draft = nova).semSelecao()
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

    /**
     * Toque simples (sem arrastar) FORA das marcas em [at]: com uma marca selecionada, só tira a seleção; senão, com
     * a ferramenta de texto, abre a digitação ali.
     */
    fun tapAt(at: MarkPoint): PhotoEditorModel = when {
        selectedIndex != null -> semSelecao()
        tool == PhotoEditorTool.TEXT -> copy(pendingTextAt = at.clamped())
        else -> this
    }

    /**
     * O que o dedo que desce sobre a marca [hitIndex] (de [hitTestMarks]; `null` = fora das marcas) deve fazer:
     *
     * - fora de marca → [PhotoEditorPress.USE_TOOL];
     * - sobre a marca JÁ selecionada, ou sobre um TEXTO, ou com Círculo/Seta/Texto escolhidos → [PhotoEditorPress.MOVE_MARK];
     * - sobre traço/círculo/seta não selecionado com Riscar → [PhotoEditorPress.DRAW_OR_SELECT] (arrastar risca por
     *   cima, tocar seleciona) — quem risca não fica preso numa marca só por começar em cima dela.
     */
    fun pressAction(hitIndex: Int?): PhotoEditorPress {
        val alvo = hitIndex?.let { marks.getOrNull(it) } ?: return PhotoEditorPress.USE_TOOL
        return when {
            hitIndex == selectedIndex -> PhotoEditorPress.MOVE_MARK
            alvo is PhotoMark.Text -> PhotoEditorPress.MOVE_MARK
            tool == PhotoEditorTool.DRAW -> PhotoEditorPress.DRAW_OR_SELECT
            else -> PhotoEditorPress.MOVE_MARK
        }
    }

    /** Seleciona a marca [index] (fora da lista = tira a seleção). */
    fun select(index: Int?): PhotoEditorModel =
        if (index == null || index !in marks.indices) semSelecao() else copy(selectedIndex = index, draft = null)

    fun clearSelection(): PhotoEditorModel = semSelecao()

    /** Seleção pelo leitor de tela: vai para a próxima marca ([forward]) ou a anterior, dando a volta. */
    fun cycleSelection(forward: Boolean): PhotoEditorModel {
        if (marks.isEmpty()) return this
        val atual = selectedIndex
        val proximo = when {
            atual == null -> if (forward) marks.lastIndex else 0
            forward -> (atual + 1) % marks.size
            else -> (atual - 1 + marks.size) % marks.size
        }
        return select(proximo)
    }

    /** Começa um gesto sobre a marca [index]: ela fica selecionada e o estado de antes é guardado para UM desfazer. */
    fun beginManipulation(index: Int): PhotoEditorModel {
        if (index !in marks.indices) return this
        return copy(selectedIndex = index, manipulationBase = marks, draft = null)
    }

    /**
     * Arrasta a marca selecionada por ([dx], [dy]) normalizados. O centro dela fica sempre sobre a foto: ela pode
     * encostar na borda, mas não sumir para fora.
     */
    fun translateSelected(dx: Float, dy: Float): PhotoEditorModel {
        val i = selectedIndex ?: return this
        val m = marks.getOrNull(i) ?: return this
        val a = m.anchor
        val ddx = (a.x + dx).coerceIn(0f, 1f) - a.x
        val ddy = (a.y + dy).coerceIn(0f, 1f) - a.y
        if (ddx == 0f && ddy == 0f) return this
        return copy(marks = marks.replaced(i, m.translated(ddx, ddy)))
    }

    /**
     * A pinça sobre a marca selecionada: multiplica o tamanho por [zoomChange], soma [rotationChange] graus (horário)
     * e arrasta por ([panDx], [panDy]) normalizados.
     */
    fun transformSelected(zoomChange: Float, rotationChange: Float, panDx: Float = 0f, panDy: Float = 0f): PhotoEditorModel {
        val i = selectedIndex ?: return this
        val m = marks.getOrNull(i) ?: return this
        val transformada = copy(marks = marks.replaced(i, m.withTransform(m.transform.combined(zoomChange, rotationChange))))
        return transformada.translateSelected(panDx, panDy)
    }

    /**
     * Fim do gesto: se a marca mudou, o estado de antes entra no histórico (um desfazer volta o gesto inteiro). Com
     * [delete] (soltou sobre a lixeira), a marca sai — e também se desfaz.
     */
    fun endManipulation(delete: Boolean = false): PhotoEditorModel {
        val base = manipulationBase ?: return this
        val semGesto = copy(manipulationBase = null)
        val i = selectedIndex
        if (delete && i != null && i in marks.indices) {
            return semGesto.copy(
                marks = marks.filterIndexed { idx, _ -> idx != i },
                undoStack = undoStack + listOf(base),
                redoStack = emptyList(),
                selectedIndex = null,
            )
        }
        if (marks == base) return semGesto
        return semGesto.copy(undoStack = undoStack + listOf(base), redoStack = emptyList())
    }

    /** O gesto foi interrompido (o sistema tirou o toque): a marca volta a como estava. */
    fun cancelManipulation(): PhotoEditorModel {
        val base = manipulationBase ?: return this
        return copy(marks = base, manipulationBase = null)
    }

    /** Exclui a marca selecionada (botão "Excluir marca"); entra no histórico. */
    fun deleteSelected(): PhotoEditorModel {
        val i = selectedIndex ?: return this
        if (i !in marks.indices) return semSelecao()
        return commit(marks.filterIndexed { idx, _ -> idx != i }).copy(selectedIndex = null, manipulationBase = null)
    }

    /**
     * Abre a caixa de um texto NOVO em [at] (2.392.0): toque no botão Texto (no meio da área visível) ou na foto com a
     * ferramenta Texto. A ferramenta passa a ser Texto e a seleção sai.
     */
    fun openNewText(at: MarkPoint = MarkPoint(0.5f, 0.5f)): PhotoEditorModel =
        copy(tool = PhotoEditorTool.TEXT, draft = null).semSelecao().copy(pendingTextAt = at.clamped())

    /**
     * Abre a edição do texto já colocado [index] (toque no texto, como no Instagram), NO LUGAR. A cor e a espessura
     * escolhidas passam a ser as dele, para a paleta mostrar o que ele tem e a troca valer para ele.
     */
    fun startTextEdit(index: Int): PhotoEditorModel {
        val texto = marks.getOrNull(index) as? PhotoMark.Text ?: return this
        return copy(
            editingTextIndex = index,
            selectedIndex = index,
            pendingTextAt = null,
            draft = null,
            manipulationBase = null,
            color = texto.color,
            width = texto.width,
        )
    }

    /**
     * Confirma o texto digitado ("Concluir" ou toque fora da caixa). Texto NOVO em branco = nada entra (a caixa é
     * descartada). Na EDIÇÃO de um texto já colocado: em branco = o texto sai (como apagar tudo no Instagram); texto e
     * cor/espessura iguais aos de antes = nada muda; senão troca, mantendo lugar, tamanho e giro, com a cor e a
     * espessura escolhidas durante a digitação. Tudo entra no histórico, uma entrada só.
     */
    fun confirmText(text: String): PhotoEditorModel {
        val limpo = text.trim().takeSafe(PHOTO_EDITOR_MAX_TEXT_LENGTH)
        val editando = editingTextIndex
        if (editando != null) {
            val atual = marks.getOrNull(editando) as? PhotoMark.Text ?: return copy(editingTextIndex = null)
            val fechado = copy(editingTextIndex = null)
            return when {
                limpo.isEmpty() -> fechado.commit(marks.filterIndexed { i, _ -> i != editando }).copy(selectedIndex = null)
                limpo == atual.text && color == atual.color && width == atual.width -> fechado
                else -> fechado.commit(marks.replaced(editando, atual.copy(text = limpo, color = color, width = width)))
            }
        }
        val at = pendingTextAt ?: return this
        if (limpo.isEmpty()) return copy(pendingTextAt = null)
        return commit(marks + PhotoMark.Text(at, limpo, color, width)).copy(pendingTextAt = null)
    }

    fun cancelText(): PhotoEditorModel = copy(pendingTextAt = null, editingTextIndex = null)

    fun undo(): PhotoEditorModel {
        if (!canUndo) return this
        return copy(
            marks = undoStack.last(),
            undoStack = undoStack.dropLast(1),
            redoStack = redoStack + listOf(marks),
            draft = null,
        ).semSelecao()
    }

    fun redo(): PhotoEditorModel {
        if (!canRedo) return this
        return copy(
            marks = redoStack.last(),
            redoStack = redoStack.dropLast(1),
            undoStack = undoStack + listOf(marks),
            draft = null,
        ).semSelecao()
    }

    /** Tira todas as marcas — e entra no histórico, então "Desfazer" traz de volta. */
    fun clear(): PhotoEditorModel =
        (if (!hasMarks) copy(draft = null) else commit(emptyList()).copy(draft = null)).semSelecao()

    private fun commit(novas: List<PhotoMark>): PhotoEditorModel =
        copy(marks = novas, undoStack = undoStack + listOf(marks), redoStack = emptyList())

    private fun semSelecao(): PhotoEditorModel = copy(selectedIndex = null, manipulationBase = null, editingTextIndex = null)
}

private fun <T> List<T>.replaced(index: Int, value: T): List<T> = mapIndexed { i, v -> if (i == index) value else v }
