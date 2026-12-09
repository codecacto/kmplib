package br.com.codecacto.kmplib.imageeditor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue

/**
 * O estado do [PhotoEditor]: o [model] (marcas, histórico, ferramenta, cor, espessura) e o [viewport] (pinça).
 * Fica de fora do editor para quem chama poder ler `model.hasMarks` ou começar com outra ferramenta/cor.
 *
 * Toda operação delega ao [PhotoEditorModel] puro — é ele que o teste cobre.
 */
@Stable
class PhotoEditorState(initial: PhotoEditorModel = PhotoEditorModel()) {
    var model: PhotoEditorModel by mutableStateOf(initial)
        private set

    var viewport: PhotoEditorViewport by mutableStateOf(PhotoEditorViewport(0f, 0f, 0f, 0f))
        private set

    val hasMarks: Boolean get() = model.hasMarks

    fun selectTool(tool: PhotoEditorTool) { model = model.selectTool(tool) }
    fun selectColor(color: PhotoEditorColor) { model = model.selectColor(color) }
    fun selectWidth(width: PhotoEditorStrokeWidth) { model = model.selectWidth(width) }
    fun beginStroke(at: MarkPoint) { model = model.beginStroke(at) }
    fun extendStroke(to: MarkPoint) { model = model.extendStroke(to) }
    fun endStroke() { model = model.endStroke() }
    fun cancelStroke() { model = model.cancelStroke() }
    fun tapAt(at: MarkPoint) { model = model.tapAt(at) }
    fun confirmText(text: String) { model = model.confirmText(text) }
    fun cancelText() { model = model.cancelText() }
    fun undo() { model = model.undo() }
    fun redo() { model = model.redo() }
    fun clear() { model = model.clear() }

    // Mexer nas marcas já colocadas (2.390.0) — ver o KDoc do [PhotoEditor] para a regra de toque.
    fun select(index: Int?) { model = model.select(index) }
    fun clearSelection() { model = model.clearSelection() }
    fun cycleSelection(forward: Boolean) { model = model.cycleSelection(forward) }
    fun beginManipulation(index: Int) { model = model.beginManipulation(index) }
    fun translateSelected(dx: Float, dy: Float) { model = model.translateSelected(dx, dy) }
    fun transformSelected(zoomChange: Float, rotationChange: Float, panDx: Float = 0f, panDy: Float = 0f) {
        model = model.transformSelected(zoomChange, rotationChange, panDx, panDy)
    }
    fun endManipulation(delete: Boolean = false) { model = model.endManipulation(delete) }
    fun cancelManipulation() { model = model.cancelManipulation() }
    fun deleteSelected() { model = model.deleteSelected() }
    fun startTextEdit(index: Int) { model = model.startTextEdit(index) }

    /**
     * Abre a caixa de um texto NOVO (2.392.0). Sem [at], no meio do que está À VISTA da foto (com zoom, o meio da
     * imagem pode estar fora da tela).
     */
    fun openNewText(at: MarkPoint? = null) { model = model.openNewText(at ?: visibleCenter()) }

    /** O ponto da foto no meio da área de desenho (preso à foto). */
    fun visibleCenter(): MarkPoint {
        val v = viewport
        if (v.fittedWidth <= 0f) return MarkPoint(0.5f, 0.5f)
        return v.toImage(v.canvasWidth / 2f, v.canvasHeight / 2f).clamped()
    }

    /** A área de desenho ou a foto mudou de tamanho (abriu, girou a tela). */
    fun onLayout(canvasWidth: Float, canvasHeight: Float, imageWidth: Float, imageHeight: Float) {
        val v = viewport
        viewport = if (v.imageWidth != imageWidth || v.imageHeight != imageHeight) {
            PhotoEditorViewport(canvasWidth, canvasHeight, imageWidth, imageHeight)
        } else {
            v.resized(canvasWidth, canvasHeight)
        }
    }

    /** Pinça/arrasto com dois dedos. */
    fun transform(zoomChange: Float, centroidX: Float, centroidY: Float, panX: Float, panY: Float) {
        viewport = viewport.transformed(zoomChange, centroidX, centroidY, panX, panY)
    }

    fun resetZoom() { viewport = viewport.reset() }

    companion object {
        /**
         * Guarda as marcas, a ferramenta, a cor e a espessura (girar a tela, processo recriado). O histórico de
         * desfazer não viaja: depois de recriar, o desfazer recomeça das marcas que estão na foto.
         */
        val Saver: Saver<PhotoEditorState, Any> = listSaver(
            save = { s -> listOf(s.model.tool.ordinal, s.model.color.ordinal, s.model.width.ordinal, encodeMarks(s.model.marks)) },
            restore = { l ->
                PhotoEditorState(
                    PhotoEditorModel(
                        marks = decodeMarks(l[3] as List<*>),
                        tool = PhotoEditorTool.entries[l[0] as Int],
                        color = PhotoEditorColor.entries[l[1] as Int],
                        width = PhotoEditorStrokeWidth.entries[l[2] as Int],
                    ),
                )
            },
        )
    }
}

/** Um [PhotoEditorState] que sobrevive a girar a tela. */
@Composable
fun rememberPhotoEditorState(
    initialTool: PhotoEditorTool = PhotoEditorTool.DRAW,
    initialColor: PhotoEditorColor = PhotoEditorColor.RED,
    initialWidth: PhotoEditorStrokeWidth = PhotoEditorStrokeWidth.THICK,
): PhotoEditorState = rememberSaveable(saver = PhotoEditorState.Saver) {
    PhotoEditorState(PhotoEditorModel(tool = initialTool, color = initialColor, width = initialWidth))
}

// Formato salvável (só tipos que o Bundle aceita): cada marca é uma lista [tipo, cor, espessura, …].
// Desde a 2.390.0 o tipo vem somado de TIPO_COM_TRANSFORMACAO e, depois da espessura, [escala, giro]; o formato antigo
// (sem os dois) continua sendo lido.
private const val TIPO_LIVRE = 0
private const val TIPO_CIRCULO = 1
private const val TIPO_SETA = 2
private const val TIPO_TEXTO = 3
private const val TIPO_COM_TRANSFORMACAO = 10

internal fun encodeMarks(marks: List<PhotoMark>): List<List<Any>> = marks.map { m ->
    val base = listOf<Any>(m.color.ordinal, m.width.ordinal, m.transform.scale, m.transform.rotationDegrees)
    when (m) {
        is PhotoMark.Freehand -> listOf<Any>(TIPO_LIVRE + TIPO_COM_TRANSFORMACAO) + base + m.points.flatMap { listOf(it.x, it.y) }
        is PhotoMark.Circle -> listOf<Any>(TIPO_CIRCULO + TIPO_COM_TRANSFORMACAO) + base + listOf(m.start.x, m.start.y, m.end.x, m.end.y)
        is PhotoMark.Arrow -> listOf<Any>(TIPO_SETA + TIPO_COM_TRANSFORMACAO) + base + listOf(m.start.x, m.start.y, m.end.x, m.end.y)
        is PhotoMark.Text -> listOf<Any>(TIPO_TEXTO + TIPO_COM_TRANSFORMACAO) + base + listOf(m.center.x, m.center.y, m.text)
    }
}

internal fun decodeMarks(raw: List<*>): List<PhotoMark> = raw.mapNotNull { item ->
    val l = item as? List<*> ?: return@mapNotNull null
    val tipoBruto = l.getOrNull(0) as? Int ?: return@mapNotNull null
    val cor = PhotoEditorColor.entries.getOrNull(l.getOrNull(1) as? Int ?: -1) ?: return@mapNotNull null
    val espessura = PhotoEditorStrokeWidth.entries.getOrNull(l.getOrNull(2) as? Int ?: -1) ?: return@mapNotNull null
    val comTransformacao = tipoBruto >= TIPO_COM_TRANSFORMACAO
    val tipo = if (comTransformacao) tipoBruto - TIPO_COM_TRANSFORMACAO else tipoBruto
    val t = if (!comTransformacao) {
        MarkTransform.Identity
    } else {
        val escala = l.getOrNull(3) as? Float ?: return@mapNotNull null
        val giro = l.getOrNull(4) as? Float ?: return@mapNotNull null
        MarkTransform(escala.coerceIn(PHOTO_EDITOR_MIN_MARK_SCALE, PHOTO_EDITOR_MAX_MARK_SCALE), normalizeDegrees(giro))
    }
    val resto = l.drop(if (comTransformacao) 5 else 3)
    fun f(i: Int): Float? = resto.getOrNull(i) as? Float
    when (tipo) {
        TIPO_LIVRE -> {
            val nums = resto.mapNotNull { it as? Float }
            if (nums.size < 2) null else PhotoMark.Freehand(nums.chunked(2).filter { it.size == 2 }.map { MarkPoint(it[0], it[1]) }, cor, espessura, t)
        }
        TIPO_CIRCULO, TIPO_SETA -> {
            val a = MarkPoint(f(0) ?: return@mapNotNull null, f(1) ?: return@mapNotNull null)
            val b = MarkPoint(f(2) ?: return@mapNotNull null, f(3) ?: return@mapNotNull null)
            if (tipo == TIPO_CIRCULO) PhotoMark.Circle(a, b, cor, espessura, t) else PhotoMark.Arrow(a, b, cor, espessura, t)
        }
        TIPO_TEXTO -> {
            val c = MarkPoint(f(0) ?: return@mapNotNull null, f(1) ?: return@mapNotNull null)
            val texto = resto.getOrNull(2) as? String ?: return@mapNotNull null
            PhotoMark.Text(c, texto, cor, espessura, t)
        }
        else -> null
    }
}
