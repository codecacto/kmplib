package br.com.codecacto.kmplib.camera.analysis

/**
 * A luma (o Y do YUV, 0..255) de um quadro, lida **em pé**: `(x, y)` é a coordenada na imagem já
 * girada para a orientação da tela, que é a mesma do preview e da foto da câmera guiada.
 *
 * As plataformas entregam o plano Y como veio do sensor (deitado) e dizem quantos graus ele precisa
 * girar; [RotatedLumaSource] faz a conta sem copiar o quadro — o analisador lê só as poucas mil
 * amostras de que precisa.
 */
interface LumaSource {
    /** Largura do quadro em pé, em pixels. */
    val width: Int

    /** Altura do quadro em pé, em pixels. */
    val height: Int

    /** Luma em 0..255 do pixel `(x, y)` do quadro em pé. */
    fun luma(x: Int, y: Int): Int
}

/**
 * Base para o plano Y de um buffer com **passo de linha** e **passo de pixel** próprios e uma
 * rotação (graus, sentido horário, para ficar em pé — a convenção do `ImageProxy.imageInfo` do
 * CameraX): 0, 90, 180 ou 270.
 */
abstract class RotatedLumaSource(
    val bufferWidth: Int,
    val bufferHeight: Int,
    rotationDegrees: Int,
) : LumaSource {
    val rotationDegrees: Int = normalizeRotation(rotationDegrees)

    final override val width: Int = if (this.rotationDegrees % 180 == 0) bufferWidth else bufferHeight
    final override val height: Int = if (this.rotationDegrees % 180 == 0) bufferHeight else bufferWidth

    /** A luma crua (0..255) do pixel `(bx, by)` do buffer como veio do sensor. */
    protected abstract fun bufferLuma(bx: Int, by: Int): Int

    final override fun luma(x: Int, y: Int): Int = when (rotationDegrees) {
        90 -> bufferLuma(y, bufferHeight - 1 - x)
        180 -> bufferLuma(bufferWidth - 1 - x, bufferHeight - 1 - y)
        270 -> bufferLuma(bufferWidth - 1 - y, x)
        else -> bufferLuma(x, y)
    }
}

/**
 * Um plano Y num `ByteArray` (testes, ou quem já tem a luma copiada). [rowStride] e [pixelStride]
 * em bytes; [offset] é o primeiro byte do plano.
 */
class LumaFrame(
    private val data: ByteArray,
    bufferWidth: Int,
    bufferHeight: Int,
    private val rowStride: Int = bufferWidth,
    private val pixelStride: Int = 1,
    rotationDegrees: Int = 0,
    private val offset: Int = 0,
) : RotatedLumaSource(bufferWidth, bufferHeight, rotationDegrees) {
    init {
        require(bufferWidth > 0 && bufferHeight > 0) { "quadro vazio" }
        require(pixelStride >= 1 && rowStride >= (bufferWidth - 1) * pixelStride + 1) { "passo inválido" }
        require(offset + (bufferHeight - 1) * rowStride + (bufferWidth - 1) * pixelStride < data.size) {
            "o plano não cabe no buffer"
        }
    }

    override fun bufferLuma(bx: Int, by: Int): Int = data[offset + by * rowStride + bx * pixelStride].toInt() and 0xFF
}

/** 0, 90, 180 ou 270 — qualquer múltiplo de 90 (inclusive negativo) cai num deles; o resto vira 0. */
internal fun normalizeRotation(degrees: Int): Int {
    val r = ((degrees % 360) + 360) % 360
    return if (r % 90 == 0) r else 0
}

/**
 * Os graus (horário) que um buffer na orientação [bufferOrientation] precisa girar para ficar em pé
 * na [interfaceOrientation]. As duas no código do `AVCaptureVideoOrientation`/`UIInterfaceOrientation`
 * do iOS (que coincidem): 1 retrato, 2 retrato de cabeça para baixo, 3 paisagem à direita, 4 paisagem
 * à esquerda. Fora da faixa conta como retrato.
 */
internal fun rotationForOrientations(bufferOrientation: Long, interfaceOrientation: Long): Int =
    normalizeRotation(orientationAngle(bufferOrientation) - orientationAngle(interfaceOrientation))

private fun orientationAngle(orientation: Long): Int = when (orientation) {
    2L -> 180
    3L -> 90
    4L -> 270
    else -> 0
}
