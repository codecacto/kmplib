package br.com.codecacto.kmplib.imageeditor

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** A cor de tinta como `Color` do Compose. */
val PhotoEditorColor.composeColor: Color get() = Color(argb.toInt())

/**
 * Fundo do texto: escuro translúcido sob tinta clara (amarelo, branco), claro translúcido sob tinta escura — o texto
 * fica legível sobre folha, solo ou céu.
 */
internal fun PhotoEditorColor.textBackground(): Color =
    if (isLight) Color.Black.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.82f)

/**
 * As duas pernas da ponta da seta, em coordenadas absolutas: pontos que, ligados à [end], formam o "V". Comprimento
 * [headLength] (preso a 45% da haste, para a seta curta não virar só ponta), abertura de ±28°.
 */
internal fun arrowHead(start: Offset, end: Offset, headLength: Float): Pair<Offset, Offset> {
    val comprimento = hypot(end.x - start.x, end.y - start.y)
    val cabeca = min(headLength, comprimento * 0.45f)
    val angulo = atan2(end.y - start.y, end.x - start.x)
    val abertura = 28.0 * kotlin.math.PI / 180.0
    fun perna(sinal: Int): Offset {
        val a = angulo + kotlin.math.PI - sinal * abertura
        return Offset(end.x + (cabeca * cos(a)).toFloat(), end.y + (cabeca * sin(a)).toFloat())
    }
    return perna(1) to perna(-1)
}

/**
 * Desenha [marks] sobre uma foto que ocupa [imageRect] neste [DrawScope]. É a MESMA função na tela (foto encaixada)
 * e na exportação (foto inteira, resolução original): espessura e letra são frações do menor lado de [imageRect],
 * e o tamanho/giro de cada marca ([PhotoMark.transform], 2.390.0) é aplicado em torno do centro dela no espaço em
 * pixels da foto — então a foto salva sai igual ao que se viu.
 *
 * @param textMeasurer de `rememberTextMeasurer()` na tela; na exportação, um `TextMeasurer` próprio.
 */
fun DrawScope.drawPhotoMarks(marks: List<PhotoMark>, imageRect: Rect, textMeasurer: TextMeasurer) {
    val lado = min(imageRect.width, imageRect.height)
    if (lado <= 0f) return
    marks.forEach { mark -> drawTransformed(mark, imageRect, textMeasurer) { drawOneMark(mark, imageRect, lado, textMeasurer) } }
}

/** Aplica a [PhotoMark.transform] em torno do centro da marca e desenha [block]. */
private inline fun DrawScope.drawTransformed(
    mark: PhotoMark,
    imageRect: Rect,
    textMeasurer: TextMeasurer,
    crossinline block: DrawScope.() -> Unit,
) {
    val t = mark.transform
    if (t.isIdentity) {
        block()
        return
    }
    val frame = MarkFrame(imageRect.width, imageRect.height)
    val (px, py) = mark.pivotOf(frame, textMarkBoxProvider(textMeasurer, this))
    val pivot = Offset(imageRect.left + px, imageRect.top + py)
    withTransform({
        rotate(t.rotationDegrees, pivot)
        scale(t.scale, t.scale, pivot)
    }) { block() }
}

private fun DrawScope.drawOneMark(mark: PhotoMark, imageRect: Rect, lado: Float, textMeasurer: TextMeasurer) {
    fun ponto(p: MarkPoint) = Offset(imageRect.left + p.x * imageRect.width, imageRect.top + p.y * imageRect.height)
    val cor = mark.color.composeColor
    val espessura = mark.width.strokeFraction * lado
    val traco = Stroke(width = espessura, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (mark) {
        is PhotoMark.Freehand -> {
            if (mark.points.size == 1) {
                drawCircle(cor, radius = espessura / 2f, center = ponto(mark.points.first()))
            } else if (mark.points.isNotEmpty()) {
                // Curva suave: cada trecho vai até o ponto médio, com o ponto real como controle.
                val path = Path()
                val primeiro = ponto(mark.points.first())
                path.moveTo(primeiro.x, primeiro.y)
                for (i in 1 until mark.points.size) {
                    val anterior = ponto(mark.points[i - 1])
                    val atual = ponto(mark.points[i])
                    path.quadraticTo(anterior.x, anterior.y, (anterior.x + atual.x) / 2f, (anterior.y + atual.y) / 2f)
                }
                val ultimo = ponto(mark.points.last())
                path.lineTo(ultimo.x, ultimo.y)
                drawPath(path, cor, style = traco)
            }
        }
        is PhotoMark.Circle -> {
            val a = ponto(mark.start)
            val b = ponto(mark.end)
            val topLeft = Offset(min(a.x, b.x), min(a.y, b.y))
            drawOval(cor, topLeft = topLeft, size = Size(kotlin.math.abs(a.x - b.x), kotlin.math.abs(a.y - b.y)), style = traco)
        }
        is PhotoMark.Arrow -> {
            val a = ponto(mark.start)
            val b = ponto(mark.end)
            drawLine(cor, a, b, strokeWidth = espessura, cap = StrokeCap.Round)
            val (p1, p2) = arrowHead(a, b, headLength = maxOf(espessura * 4.5f, lado * 0.05f))
            val path = Path().apply {
                moveTo(p1.x, p1.y)
                lineTo(b.x, b.y)
                lineTo(p2.x, p2.y)
            }
            drawPath(path, cor, style = traco)
        }
        is PhotoMark.Text -> {
            val layout = textMarkLayout(mark, Size(imageRect.width, imageRect.height), textMeasurer, this)
            val box = layout.box
            drawRoundRect(
                color = mark.color.textBackground(),
                topLeft = Offset(imageRect.left + box.left, imageRect.top + box.top),
                size = Size(box.right - box.left, box.bottom - box.top),
                cornerRadius = CornerRadius(layout.margin * 1.2f, layout.margin * 1.2f),
            )
            drawText(layout.text, topLeft = Offset(imageRect.left + box.left + layout.margin, imageRect.top + box.top + layout.margin))
        }
    }
}

/** O texto medido e o balão dele (em pixels relativos ao canto da foto), sem a transformação. */
internal class TextMarkLayout(val text: TextLayoutResult, val box: MarkBox, val margin: Float)

/**
 * Mede o texto da marca para uma foto de [imageSize] em pixels: letra = fração do menor lado, quebra em 90% da largura,
 * balão preso inteiro dentro da foto. É a conta do desenho E do toque (o balão que se vê é o que se pega).
 */
internal fun textMarkLayout(mark: PhotoMark.Text, imageSize: Size, textMeasurer: TextMeasurer, density: Density): TextMarkLayout {
    val lado = min(imageSize.width, imageSize.height)
    val tamanhoPx = mark.width.textFraction * lado
    val estilo = with(density) {
        TextStyle(
            color = mark.color.composeColor,
            fontSize = tamanhoPx.toSp(),
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
        )
    }
    val margem = tamanhoPx * 0.35f
    val larguraMax = (imageSize.width * 0.9f - 2 * margem).toInt().coerceAtLeast(1)
    val medida = textMeasurer.measure(mark.text, estilo, constraints = Constraints(maxWidth = larguraMax), density = density)
    val largura = medida.size.width + 2 * margem
    val altura = medida.size.height + 2 * margem
    val frame = MarkFrame(imageSize.width, imageSize.height)
    val box = clampedBalloon(frame.x(mark.center), frame.y(mark.center), largura, altura, frame)
    return TextMarkLayout(medida, box, margem)
}

/** O [TextMarkBoxProvider] que mede de verdade (tela e exportação), para o toque pegar o balão que se vê. */
internal fun textMarkBoxProvider(textMeasurer: TextMeasurer, density: Density): TextMarkBoxProvider = { mark, frame ->
    textMarkLayout(mark, Size(frame.width, frame.height), textMeasurer, density).box
}

/**
 * O contorno tracejado em volta da marca selecionada (2.390.0), girado e ampliado junto com ela. Só na TELA — nunca
 * na foto exportada. Duas linhas (escura por baixo, clara por cima) para aparecer sobre qualquer foto.
 */
internal fun DrawScope.drawMarkSelection(mark: PhotoMark, imageRect: Rect, textMeasurer: TextMeasurer, screenScale: Float) {
    val lado = min(imageRect.width, imageRect.height)
    if (lado <= 0f) return
    val frame = MarkFrame(imageRect.width, imageRect.height)
    val b = mark.baseBounds(frame, textMarkBoxProvider(textMeasurer, this))
    val folga = when (mark) {
        is PhotoMark.Text -> 6.dp.toPx() / screenScale
        else -> mark.width.strokeFraction * lado / 2f + 8.dp.toPx() / screenScale
    }
    // A escala da marca não pode engrossar o contorno: compensa dentro do transform.
    val compensa = screenScale * mark.transform.scale
    val largura = 2.dp.toPx() / compensa
    val traco = 8.dp.toPx() / compensa
    drawTransformed(mark, imageRect, textMeasurer) {
        val topLeft = Offset(imageRect.left + b.left - folga, imageRect.top + b.top - folga)
        val size = Size(b.right - b.left + 2 * folga, b.bottom - b.top + 2 * folga)
        val raio = CornerRadius(6.dp.toPx() / compensa)
        drawRoundRect(Color.Black.copy(alpha = 0.55f), topLeft, size, raio, style = Stroke(width = largura * 2.2f))
        drawRoundRect(
            Color.White,
            topLeft,
            size,
            raio,
            style = Stroke(width = largura, pathEffect = PathEffect.dashPathEffect(floatArrayOf(traco, traco * 0.7f))),
        )
    }
}
