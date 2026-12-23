package br.com.codecacto.kmplib.face

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Cópia do quadro em pé, RGB de 8 bits, só na memória. */
internal class RgbImage(val width: Int, val height: Int, val bytes: ByteArray) {
    init {
        require(width > 0 && height > 0 && bytes.size == width * height * 3) { "Medidas da imagem não batem" }
    }

    fun channel(x: Int, y: Int, c: Int): Int =
        if (x < 0 || y < 0 || x >= width || y >= height) 0 else bytes[(y * width + x) * 3 + c].toInt() and 0xFF

    fun wipe() = bytes.fill(0)
}

/**
 * Um quadro da câmera enquanto ele vale. As coordenadas são as do quadro EM PÉ e sem espelho; a plataforma cuida da
 * rotação. Depois que a chamada volta, a memória é do sistema de novo.
 */
internal interface FaceFrame {
    val width: Int
    val height: Int

    /** Luz de 0 a 255. */
    fun luma(x: Int, y: Int): Int

    /** `null` = a plataforma não conseguiu copiar. */
    fun copyRgb(): RgbImage?
}

/**
 * A foto da conferência, guardada só na memória. Serve para o app mandar UMA foto quando o rosto não conferiu.
 *
 * **É do app: chame [close] assim que mandar ou desistir.** Não é gravada em arquivo em momento nenhum.
 */
class FacePhoto internal constructor(private val image: RgbImage) {
    private var closed = false

    /** JPEG sem EXIF. `null` = já apagada ou a plataforma não codificou. Chame fora da thread de tela. */
    fun toJpeg(quality: Int = 85): ByteArray? = if (closed) null else encodeFaceJpeg(image, quality.coerceIn(1, 100))

    /** Zera a imagem na memória. O JPEG que o app já pegou é responsabilidade dele. */
    fun close() {
        closed = true
        image.wipe()
    }

    override fun toString(): String = "FacePhoto(***)"
}

internal class FaceLight(val brightness: Float, val sharpness: Float)

/** Luz e nitidez dentro da caixa do rosto. O laplaciano usa vizinhos de verdade; só os pontos são amostrados. */
internal fun measureLight(frame: FaceFrame, box: FaceBox): FaceLight {
    val left = max(1, box.left.toInt())
    val top = max(1, box.top.toInt())
    val right = min(frame.width - 2, box.right.toInt())
    val bottom = min(frame.height - 2, box.bottom.toInt())
    if (right - left < 8 || bottom - top < 8) return FaceLight(0f, 0f)
    val step = max(1, max(right - left, bottom - top) / LIGHT_SAMPLES)
    var count = 0
    var lumaSum = 0.0
    var sum = 0.0
    var squares = 0.0
    var y = top
    while (y <= bottom) {
        var x = left
        while (x <= right) {
            val center = frame.luma(x, y)
            val laplacian =
                (frame.luma(x - 1, y) + frame.luma(x + 1, y) + frame.luma(x, y - 1) + frame.luma(x, y + 1) - 4 * center).toDouble()
            lumaSum += center
            sum += laplacian
            squares += laplacian * laplacian
            count++
            x += step
        }
        y += step
    }
    val mean = sum / count
    return FaceLight((lumaSum / count / 255.0).toFloat(), (squares / count - mean * mean).toFloat())
}

private const val LIGHT_SAMPLES = 96

/** Índice no buffer da câmera do ponto (x, y) do quadro em pé, girado [rotation] graus no sentido horário. */
internal fun uprightToBuffer(x: Int, y: Int, bufferWidth: Int, bufferHeight: Int, rotation: Int): Pair<Int, Int> =
    when (rotation) {
        90 -> y to bufferHeight - 1 - x
        180 -> bufferWidth - 1 - x to bufferHeight - 1 - y
        270 -> bufferWidth - 1 - y to x
        else -> x to y
    }

/**
 * Abertura do olho pelo contorno (iPhone): altura sobre largura, medida na inclinação da cabeça, levada a 0..1.
 * As duas pontas da faixa são estimativa, não medição.
 */
internal fun eyeOpennessFromContour(points: List<FacePoint>, axisX: Float, axisY: Float): Float? {
    val length = kotlin.math.hypot(axisX, axisY)
    if (points.size < 4 || length <= 0f) return null
    val ux = axisX / length
    val uy = axisY / length
    val along = points.map { it.x * ux + it.y * uy }
    val across = points.map { it.y * ux - it.x * uy }
    val width = along.max() - along.min()
    if (width <= 0f) return null
    val ratio = (across.max() - across.min()) / width
    return ((ratio - CLOSED_EYE) / (OPEN_EYE - CLOSED_EYE)).coerceIn(0f, 1f)
}

private const val CLOSED_EYE = 0.08f
private const val OPEN_EYE = 0.30f

/**
 * Recorte de 112 x 112 com olhos e boca sempre no mesmo lugar, na forma que o SFace espera. As posições-alvo e o
 * cálculo são os do `FaceRecognizerSF` do OpenCV (`face_recognize.cpp`).
 *
 * Desvio: usamos 4 pontos (olhos e cantos da boca). O quinto do OpenCV é a PONTA do nariz, e o ML Kit devolve a BASE;
 * misturar os dois entortaria o recorte. O efeito na precisão precisa ser medido.
 */
internal object FaceAligner {
    const val SIZE = 112

    private val targetX = doubleArrayOf(38.2946, 73.5318, 41.5493, 70.7299)
    private val targetY = doubleArrayOf(51.6963, 51.5014, 92.3655, 92.2041)

    /** x' = a·x - b·y + tx; y' = b·x + a·y + ty (só giro, escala e deslocamento). */
    class Transform(val a: Double, val b: Double, val tx: Double, val ty: Double)

    /** Mínimos quadrados entre os pontos do rosto e os alvos. `null` = pontos coincidentes. */
    fun transformFor(landmarks: FaceLandmarks): Transform? {
        val points = listOf(landmarks.imageLeftEye, landmarks.imageRightEye, landmarks.imageLeftMouth, landmarks.imageRightMouth)
        val meanX = points.sumOf { it.x.toDouble() } / points.size
        val meanY = points.sumOf { it.y.toDouble() } / points.size
        val goalX = targetX.average()
        val goalY = targetY.average()
        var dot = 0.0
        var cross = 0.0
        var squares = 0.0
        points.forEachIndexed { i, point ->
            val px = point.x - meanX
            val py = point.y - meanY
            val qx = targetX[i] - goalX
            val qy = targetY[i] - goalY
            dot += px * qx + py * qy
            cross += px * qy - py * qx
            squares += px * px + py * py
        }
        if (squares < 1e-6) return null
        val a = dot / squares
        val b = cross / squares
        if (a * a + b * b < 1e-12) return null
        return Transform(a, b, goalX - (a * meanX - b * meanY), goalY - (b * meanX + a * meanY))
    }

    /** Planos R, G e B, um depois do outro, de 0 a 255 e sem subtrair média: o modelo do OpenCV faz isso por dentro. */
    fun align(image: RgbImage, landmarks: FaceLandmarks): FloatArray? {
        val t = transformFor(landmarks) ?: return null
        val scale = t.a * t.a + t.b * t.b
        val out = FloatArray(3 * SIZE * SIZE)
        for (v in 0 until SIZE) {
            for (u in 0 until SIZE) {
                val dx = u - t.tx
                val dy = v - t.ty
                val x = (t.a * dx + t.b * dy) / scale
                val y = (t.a * dy - t.b * dx) / scale
                val x0 = kotlin.math.floor(x).toInt()
                val y0 = kotlin.math.floor(y).toInt()
                val fx = x - x0
                val fy = y - y0
                for (c in 0 until 3) {
                    val upper = image.channel(x0, y0, c) * (1 - fx) + image.channel(x0 + 1, y0, c) * fx
                    val lower = image.channel(x0, y0 + 1, c) * (1 - fx) + image.channel(x0 + 1, y0 + 1, c) * fx
                    out[c * SIZE * SIZE + v * SIZE + u] = (upper * (1 - fy) + lower * fy).roundToInt().toFloat()
                }
            }
        }
        return out
    }
}
