package br.com.codecacto.kmplib.imageeditor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Menor escala de uma marca na pinça (2.390.0). */
const val PHOTO_EDITOR_MIN_MARK_SCALE: Float = 0.3f

/** Maior escala de uma marca na pinça (2.390.0). */
const val PHOTO_EDITOR_MAX_MARK_SCALE: Float = 6f

/**
 * Tamanho e giro de uma marca (2.390.0), aplicados em torno do CENTRO dela ([pivotOf]) depois da geometria.
 *
 * Fica separado dos pontos de propósito: a foto não é quadrada, e girar pontos NORMALIZADOS (0..1 nos dois eixos)
 * deformaria a marca. O giro é feito no espaço em pixels da foto, na hora de desenhar — o mesmo na tela e no JPEG.
 * A escala multiplica também a espessura e a letra: a marca ampliada fica mais grossa, como no Instagram, e com o
 * mesmo peso visual na tela e na foto salva (tudo é fração do menor lado da foto).
 *
 * @property scale 1 = tamanho em que foi desenhada; presa em [PHOTO_EDITOR_MIN_MARK_SCALE]..[PHOTO_EDITOR_MAX_MARK_SCALE].
 * @property rotationDegrees giro no sentido HORÁRIO, em graus, em (-180, 180].
 */
data class MarkTransform(val scale: Float = 1f, val rotationDegrees: Float = 0f) {
    val isIdentity: Boolean get() = scale == 1f && rotationDegrees == 0f

    /** Esta transformação depois de mais uma pinça: escala multiplicada (presa) e giro somado (normalizado). */
    fun combined(zoomChange: Float, rotationChange: Float): MarkTransform = MarkTransform(
        scale = (scale * zoomChange).coerceIn(PHOTO_EDITOR_MIN_MARK_SCALE, PHOTO_EDITOR_MAX_MARK_SCALE),
        rotationDegrees = normalizeDegrees(rotationDegrees + rotationChange),
    )

    companion object {
        val Identity: MarkTransform = MarkTransform()
    }
}

/** Ângulo levado a (-180, 180]. */
internal fun normalizeDegrees(degrees: Float): Float {
    var d = degrees % 360f
    if (d <= -180f) d += 360f
    if (d > 180f) d -= 360f
    return d
}

/** Um retângulo em pixels da foto (sem a transformação da marca). */
data class MarkBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float, tolerance: Float = 0f): Boolean =
        x >= left - tolerance && x <= right + tolerance && y >= top - tolerance && y <= bottom + tolerance
}

/**
 * A foto em pixels (a da tela encaixada ou a da exportação): é o espaço em que a marca gira. Como espessura e letra são
 * frações do menor lado, qualquer tamanho com a mesma proporção dá o mesmo resultado.
 */
data class MarkFrame(val width: Float, val height: Float) {
    val side: Float get() = min(width, height)

    fun x(p: MarkPoint): Float = p.x * width
    fun y(p: MarkPoint): Float = p.y * height
}

/**
 * Onde fica o balão de um texto na foto, SEM a transformação: quem mede de verdade é o `TextMeasurer` da tela
 * ([textMarkBox] em `PhotoMarksDrawing`); [estimateTextMarkBox] é a conta aproximada usada quando não há medidor
 * (modelo puro, teste).
 */
typealias TextMarkBoxProvider = (PhotoMark.Text, MarkFrame) -> MarkBox

/**
 * Estimativa do balão do texto: largura média de letra em negrito ≈ 0,58 da altura, quebra quando passa de 90% da
 * foto, margem e preso dentro da foto (a mesma regra do desenho).
 */
val estimateTextMarkBox: TextMarkBoxProvider = { mark, frame ->
    val fonte = mark.width.textFraction * frame.side
    val margem = fonte * 0.35f
    val larguraMax = max(1f, frame.width * 0.9f - 2 * margem)
    val larguraCrua = mark.text.length * fonte * 0.58f
    val linhas = max(1, kotlin.math.ceil(larguraCrua / larguraMax).toInt())
    val largura = min(larguraCrua, larguraMax) + 2 * margem
    val altura = linhas * fonte * 1.2f + 2 * margem
    clampedBalloon(frame.x(mark.center), frame.y(mark.center), largura, altura, frame)
}

/** O balão de [largura]×[altura] centrado no ponto, preso inteiro dentro da foto (o toque pode ser na borda). */
internal fun clampedBalloon(cx: Float, cy: Float, largura: Float, altura: Float, frame: MarkFrame): MarkBox {
    val esquerda = (cx - largura / 2f).coerceIn(0f, max(0f, frame.width - largura))
    val topo = (cy - altura / 2f).coerceIn(0f, max(0f, frame.height - altura))
    return MarkBox(esquerda, topo, esquerda + largura, topo + altura)
}

/** O retângulo que contém a geometria da marca (sem espessura e sem transformação), em pixels de [frame]. */
fun PhotoMark.baseBounds(frame: MarkFrame, textBox: TextMarkBoxProvider = estimateTextMarkBox): MarkBox = when (this) {
    is PhotoMark.Freehand -> {
        val xs = points.map { frame.x(it) }
        val ys = points.map { frame.y(it) }
        if (xs.isEmpty()) MarkBox(0f, 0f, 0f, 0f) else MarkBox(xs.min(), ys.min(), xs.max(), ys.max())
    }
    is PhotoMark.Circle -> MarkBox(
        min(frame.x(start), frame.x(end)), min(frame.y(start), frame.y(end)),
        max(frame.x(start), frame.x(end)), max(frame.y(start), frame.y(end)),
    )
    is PhotoMark.Arrow -> MarkBox(
        min(frame.x(start), frame.x(end)), min(frame.y(start), frame.y(end)),
        max(frame.x(start), frame.x(end)), max(frame.y(start), frame.y(end)),
    )
    is PhotoMark.Text -> textBox(this, frame)
}

/** O centro em torno do qual a marca gira e cresce: o centro de [baseBounds]. */
fun PhotoMark.pivotOf(frame: MarkFrame, textBox: TextMarkBoxProvider = estimateTextMarkBox): Pair<Float, Float> {
    val b = baseBounds(frame, textBox)
    return b.centerX to b.centerY
}

/** O ponto (em pixels de [frame]) levado para o espaço da marca SEM transformação (desfaz giro e escala). */
internal fun PhotoMark.toUntransformed(x: Float, y: Float, frame: MarkFrame, textBox: TextMarkBoxProvider): Pair<Float, Float> {
    if (transform.isIdentity) return x to y
    val (cx, cy) = pivotOf(frame, textBox)
    val rad = -transform.rotationDegrees * PI / 180.0
    val dx = x - cx
    val dy = y - cy
    val rx = (dx * cos(rad) - dy * sin(rad)).toFloat()
    val ry = (dx * sin(rad) + dy * cos(rad)).toFloat()
    return (cx + rx / transform.scale) to (cy + ry / transform.scale)
}

/**
 * Onde o ponto (x, y) da geometria da marca vai parar DEPOIS da transformação, em pixels de [frame] — a mesma conta que
 * o desenho faz (`rotate` + `scale` em torno de [pivotOf]); inverso de [toUntransformed].
 */
internal fun PhotoMark.toTransformed(x: Float, y: Float, frame: MarkFrame, textBox: TextMarkBoxProvider): Pair<Float, Float> {
    if (transform.isIdentity) return x to y
    val (cx, cy) = pivotOf(frame, textBox)
    val rad = transform.rotationDegrees * PI / 180.0
    val dx = (x - cx) * transform.scale
    val dy = (y - cy) * transform.scale
    return (cx + (dx * cos(rad) - dy * sin(rad)).toFloat()) to (cy + (dx * sin(rad) + dy * cos(rad)).toFloat())
}

/**
 * A marca está sob o ponto [at] (normalizado)? Traço, círculo e seta respondem pela LINHA (até meia espessura mais
 * [tolerancePx]) — o miolo do círculo continua livre para desenhar dentro dele; texto responde pelo balão inteiro.
 *
 * @param tolerancePx folga do dedo, em pixels de [frame] (a tela converte de dp).
 */
fun PhotoMark.isHitAt(
    at: MarkPoint,
    frame: MarkFrame,
    tolerancePx: Float,
    textBox: TextMarkBoxProvider = estimateTextMarkBox,
): Boolean {
    if (frame.side <= 0f) return false
    val (x, y) = toUntransformed(frame.x(at), frame.y(at), frame, textBox)
    // A folga é do dedo na TELA: no espaço da marca ampliada ela encolhe junto.
    val folga = tolerancePx / transform.scale
    val meia = width.strokeFraction * frame.side / 2f
    return when (this) {
        is PhotoMark.Freehand -> {
            val pts = points.map { frame.x(it) to frame.y(it) }
            when {
                pts.isEmpty() -> false
                pts.size == 1 -> hypot(x - pts[0].first, y - pts[0].second) <= meia + folga
                else -> pts.zipWithNext().any { (a, b) -> segmentDistance(x, y, a.first, a.second, b.first, b.second) <= meia + folga }
            }
        }
        is PhotoMark.Arrow ->
            segmentDistance(x, y, frame.x(start), frame.y(start), frame.x(end), frame.y(end)) <= meia + folga
        is PhotoMark.Circle -> ellipseOutlineDistance(x, y, baseBounds(frame, textBox)) <= meia + folga
        is PhotoMark.Text -> baseBounds(frame, textBox).contains(x, y, folga)
    }
}

/**
 * A marca de CIMA sob o ponto [at] (a última desenhada vence, como na tela), ou `null`. Ver [PhotoMark.isHitAt].
 */
fun hitTestMarks(
    marks: List<PhotoMark>,
    at: MarkPoint,
    frame: MarkFrame,
    tolerancePx: Float,
    textBox: TextMarkBoxProvider = estimateTextMarkBox,
): Int? {
    for (i in marks.indices.reversed()) {
        if (marks[i].isHitAt(at, frame, tolerancePx, textBox)) return i
    }
    return null
}

/** Distância do ponto ao segmento AB. */
internal fun segmentDistance(px: Float, py: Float, ax: Float, ay: Float, bx: Float, by: Float): Float {
    val vx = bx - ax
    val vy = by - ay
    val len2 = vx * vx + vy * vy
    if (len2 <= 0f) return hypot(px - ax, py - ay)
    val t = (((px - ax) * vx + (py - ay) * vy) / len2).coerceIn(0f, 1f)
    return hypot(px - (ax + t * vx), py - (ay + t * vy))
}

/**
 * Distância aproximada do ponto ao CONTORNO da elipse inscrita em [box] (radial: ao longo da reta que sai do centro).
 * Elipse achatada demais vira segmento.
 */
internal fun ellipseOutlineDistance(px: Float, py: Float, box: MarkBox): Float {
    val a = (box.right - box.left) / 2f
    val b = (box.bottom - box.top) / 2f
    val cx = box.centerX
    val cy = box.centerY
    if (a < 1e-3f) return segmentDistance(px, py, cx, box.top, cx, box.bottom)
    if (b < 1e-3f) return segmentDistance(px, py, box.left, cy, box.right, cy)
    val dx = px - cx
    val dy = py - cy
    val r = sqrt((dx / a) * (dx / a) + (dy / b) * (dy / b))
    if (r < 1e-6f) return min(a, b)
    return abs(hypot(dx, dy) * (1f - 1f / r))
}
