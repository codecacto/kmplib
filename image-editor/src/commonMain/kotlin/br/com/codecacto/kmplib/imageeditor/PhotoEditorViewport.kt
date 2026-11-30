package br.com.codecacto.kmplib.imageeditor

import kotlin.math.max
import kotlin.math.min

/** Ampliação máxima da pinça. */
const val PHOTO_EDITOR_MAX_ZOOM: Float = 5f

/**
 * Onde a foto está na tela do editor, em pixels da área de desenho: encaixada inteira ([ContentScale.Fit][androidx.compose.ui.layout.ContentScale.Fit]),
 * centrada, e depois ampliada por [zoom] em torno do centro da área e deslocada por [panX]/[panY].
 *
 * Regra pura (sem Compose): converte o toque da tela em [MarkPoint] da imagem, aplica a pinça e trava o arrasto
 * para a foto não sair da vista.
 */
data class PhotoEditorViewport(
    val canvasWidth: Float,
    val canvasHeight: Float,
    val imageWidth: Float,
    val imageHeight: Float,
    val zoom: Float = 1f,
    val panX: Float = 0f,
    val panY: Float = 0f,
) {
    private val fitScale: Float =
        if (imageWidth <= 0f || imageHeight <= 0f) 0f else min(canvasWidth / imageWidth, canvasHeight / imageHeight)

    /** Largura da foto encaixada, sem a ampliação. */
    val fittedWidth: Float get() = imageWidth * fitScale

    /** Altura da foto encaixada, sem a ampliação. */
    val fittedHeight: Float get() = imageHeight * fitScale

    /** Canto esquerdo da foto encaixada (sem ampliação). */
    val fittedLeft: Float get() = (canvasWidth - fittedWidth) / 2f

    /** Topo da foto encaixada (sem ampliação). */
    val fittedTop: Float get() = (canvasHeight - fittedHeight) / 2f

    private val centerX: Float get() = canvasWidth / 2f
    private val centerY: Float get() = canvasHeight / 2f

    /** O ponto da TELA ([x], [y]) na imagem, normalizado (pode cair fora de 0..1 se o toque foi fora da foto). */
    fun toImage(x: Float, y: Float): MarkPoint {
        if (fittedWidth <= 0f || fittedHeight <= 0f) return MarkPoint(0f, 0f)
        val baseX = (x - panX - centerX) / zoom + centerX
        val baseY = (y - panY - centerY) / zoom + centerY
        return MarkPoint((baseX - fittedLeft) / fittedWidth, (baseY - fittedTop) / fittedHeight)
    }

    /** O ponto normalizado [p] da imagem na tela (o inverso de [toImage]). */
    fun toScreen(p: MarkPoint): Pair<Float, Float> {
        val baseX = fittedLeft + p.x * fittedWidth
        val baseY = fittedTop + p.y * fittedHeight
        return (centerX + (baseX - centerX) * zoom + panX) to (centerY + (baseY - centerY) * zoom + panY)
    }

    /**
     * A pinça: amplia por [zoomChange] mantendo o ponto sob os dedos ([centroidX], [centroidY]) no lugar e arrasta
     * por [panChangeX]/[panChangeY]. Ampliação presa em 1..[PHOTO_EDITOR_MAX_ZOOM]; deslocamento preso para a foto
     * não sair da vista (com zoom 1 ela volta ao centro).
     */
    fun transformed(
        zoomChange: Float,
        centroidX: Float,
        centroidY: Float,
        panChangeX: Float,
        panChangeY: Float,
    ): PhotoEditorViewport {
        val novoZoom = (zoom * zoomChange).coerceIn(1f, PHOTO_EDITOR_MAX_ZOOM)
        val razao = novoZoom / zoom
        val novoPanX = centroidX + panChangeX - centerX - (centroidX - panX - centerX) * razao
        val novoPanY = centroidY + panChangeY - centerY - (centroidY - panY - centerY) * razao
        return copy(zoom = novoZoom).withPan(novoPanX, novoPanY)
    }

    /** Volta ao enquadramento inteiro. */
    fun reset(): PhotoEditorViewport = copy(zoom = 1f, panX = 0f, panY = 0f)

    /** Mesma foto numa área de outro tamanho (girou a tela): mantém a ampliação, re-trava o deslocamento. */
    fun resized(width: Float, height: Float): PhotoEditorViewport =
        copy(canvasWidth = width, canvasHeight = height).withPan(panX, panY)

    private fun withPan(x: Float, y: Float): PhotoEditorViewport {
        val maxX = max(0f, (fittedWidth * zoom - canvasWidth) / 2f)
        val maxY = max(0f, (fittedHeight * zoom - canvasHeight) / 2f)
        return copy(panX = x.coerceIn(-maxX, maxX), panY = y.coerceIn(-maxY, maxY))
    }
}
