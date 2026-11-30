package br.com.codecacto.kmplib.imageeditor

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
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
 * então a foto salva sai igual ao que se viu.
 *
 * @param textMeasurer de `rememberTextMeasurer()` na tela; na exportação, um `TextMeasurer` próprio.
 */
fun DrawScope.drawPhotoMarks(marks: List<PhotoMark>, imageRect: Rect, textMeasurer: TextMeasurer) {
    val lado = min(imageRect.width, imageRect.height)
    if (lado <= 0f) return
    fun ponto(p: MarkPoint) = Offset(imageRect.left + p.x * imageRect.width, imageRect.top + p.y * imageRect.height)

    marks.forEach { mark ->
        val cor = mark.color.composeColor
        val espessura = mark.width.strokeFraction * lado
        val traco = Stroke(width = espessura, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (mark) {
            is PhotoMark.Freehand -> {
                if (mark.points.size == 1) {
                    drawCircle(cor, radius = espessura / 2f, center = ponto(mark.points.first()))
                } else {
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
            is PhotoMark.Text -> drawMarkText(mark, ponto(mark.center), imageRect, lado, textMeasurer)
        }
    }
}

private fun DrawScope.drawMarkText(mark: PhotoMark.Text, centro: Offset, imageRect: Rect, lado: Float, textMeasurer: TextMeasurer) {
    val tamanhoPx = mark.width.textFraction * lado
    val estilo = TextStyle(
        color = mark.color.composeColor,
        fontSize = tamanhoPx.toSp(),
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
    val margem = tamanhoPx * 0.35f
    val larguraMax = (imageRect.width * 0.9f - 2 * margem).toInt().coerceAtLeast(1)
    val medida = textMeasurer.measure(mark.text, estilo, constraints = Constraints(maxWidth = larguraMax), density = this)
    val largura = medida.size.width + 2 * margem
    val altura = medida.size.height + 2 * margem
    // O balão fica inteiro dentro da foto, mesmo com o toque na borda.
    val esquerda = (centro.x - largura / 2f).coerceIn(imageRect.left, maxOf(imageRect.left, imageRect.right - largura))
    val topo = (centro.y - altura / 2f).coerceIn(imageRect.top, maxOf(imageRect.top, imageRect.bottom - altura))
    drawRoundRect(
        color = mark.color.textBackground(),
        topLeft = Offset(esquerda, topo),
        size = Size(largura, altura),
        cornerRadius = CornerRadius(margem * 1.2f, margem * 1.2f),
    )
    drawText(medida, topLeft = Offset(esquerda + margem, topo + margem))
}
