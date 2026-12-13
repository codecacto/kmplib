package br.com.codecacto.kmplib.pdf

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * 2.395.0 — o caminho de desenho da 2.394.0 no renderizador ANDROID (`drawSignatureLine`,
 * `drawKeepTogether`, `drawSpacer` do [AndroidDocumentPdfGenerator]), que até aqui só tinha a régua
 * comum ([DocumentPdfFlowTest]) e o render do iOS.
 *
 * O backend PDF do Skia (o que o `PdfDocument` usa) não existe fora do aparelho — nem no runtime nativo
 * do Robolectric 4.16, conferido —, então o teste troca o destino das páginas ([AndroidPdfPageSink]) por
 * um que grava cada chamada de desenho, página a página, e roda o MESMO código do gerador. O que se
 * prova é o que decide a extração no servidor: o rótulo-âncora vai ao PDF numa chamada `drawText` só,
 * com a string inteira e o "Á" pré-composto (U+00C1), na mesma página da linha e do espaço livre acima
 * dela. A extração do arquivo real fica no teste instrumentado (`androidInstrumentedTest`).
 */
class DocumentPdfSignatureAndroidTest {

    private val rotulo = "Assinatura do LOCATÁRIO"
    private val nome = "Mariana Costa Cliente"
    private val contentTop = 40f
    private val contentBottom = 802f

    // --- Gravação ------------------------------------------------------------

    private data class Texto(val text: String, val x: Float, val y: Float)
    private data class Linha(val x0: Float, val y0: Float, val x1: Float, val y1: Float)
    private data class Retangulo(val left: Float, val top: Float, val right: Float, val bottom: Float)

    /** Canvas que só anota o que o gerador desenha (o `android.jar` de teste devolve valores padrão). */
    private class PaginaGravada(val numero: Int) : Canvas() {
        val textos = mutableListOf<Texto>()
        val linhas = mutableListOf<Linha>()
        val retangulos = mutableListOf<Retangulo>()

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) {
            textos += Texto(text, x, y)
        }

        override fun drawLine(startX: Float, startY: Float, stopX: Float, stopY: Float, paint: Paint) {
            linhas += Linha(startX, startY, stopX, stopY)
        }

        override fun drawRect(left: Float, top: Float, right: Float, bottom: Float, paint: Paint) {
            retangulos += Retangulo(left, top, right, bottom)
        }

        override fun drawBitmap(bitmap: Bitmap, left: Float, top: Float, paint: Paint?) = Unit
    }

    private class DestinoGravado : AndroidPdfPageSink {
        val paginas = mutableListOf<PaginaGravada>()
        var fechadas = 0

        override fun startPage(width: Int, height: Int, number: Int): Canvas {
            check(fechadas == paginas.size) { "página $number aberta sem fechar a anterior" }
            return PaginaGravada(number).also { paginas += it }
        }

        override fun finishPage() {
            fechadas++
        }

        override fun toByteArray(): ByteArray = ByteArray(0)
    }

    private fun desenhar(sections: List<DocumentSection>): List<PaginaGravada> {
        val destino = DestinoGravado()
        AndroidDocumentPdfGenerator { destino }.generate(
            DocumentPdfData(company = DocumentPdfCompany("Locadora Exemplo"), title = "Contrato", sections = sections),
        )
        assertEquals(destino.paginas.size, destino.fechadas, "toda página aberta foi fechada")
        assertEquals((1..destino.paginas.size).toList(), destino.paginas.map { it.numero }, "páginas numeradas em ordem")
        return destino.paginas
    }

    private fun tabela(linhas: Int) = DocumentSection.Table(
        columns = listOf(DocumentColumn("Item"), DocumentColumn("Valor", DocumentAlign.END)),
        rows = List(linhas) { DocumentRow(listOf("Equipamento $it", "R$ $it,00")) },
    )

    private fun assinatura() = DocumentSection.SignatureLine(label = rotulo, name = nome)

    private fun near(a: Float, b: Float) = abs(a - b) < 0.01f

    /** Onde o bloco de assinatura caiu, conferindo que ele está inteiro e sozinho no seu espaço. */
    private data class Bloco(val pagina: Int, val linhaY: Float)

    private fun conferirBloco(paginas: List<PaginaGravada>, contexto: String): Bloco {
        // (a) O rótulo é UMA chamada drawText, com a string exata — nenhum pedaço dele em outra chamada.
        val comRotulo = paginas.flatMap { p -> p.textos.filter { it.text == rotulo }.map { p to it } }
        assertEquals(1, comRotulo.size, "rótulo desenhado uma vez, inteiro ($contexto)")
        val pedacos = paginas.flatMap { it.textos }.filter { t ->
            t.text != rotulo && (t.text.contains("LOCAT") || t.text.contains("Assinatura") || t.text.contains("RIO"))
        }
        assertTrue(pedacos.isEmpty(), "rótulo não se parte em várias chamadas ($contexto): $pedacos")
        val (pagina, texto) = comRotulo.single()
        assertTrue(texto.text.contains('Á'), "o Á vai pré-composto, como o servidor procura ($contexto)")
        assertEquals(rotulo.length, texto.text.length, "sem caractere a mais nem a menos ($contexto)")

        // (b) Linha de assinatura logo acima do rótulo, na MESMA página.
        val linha = pagina.linhas.singleOrNull { near(it.y0, it.y1) && near(it.y0, texto.y - DocumentPdfFlow.SIGNATURE_TEXT_STEP) }
            ?: fail("linha de assinatura na página do rótulo ($contexto)")
        assertTrue(near(linha.x1 - linha.x0, DocumentSection.SignatureLine.DEFAULT_LINE_WIDTH_PT), "linha com a largura pedida ($contexto)")
        val nomeDesenhado = pagina.textos.singleOrNull { it.text == nome } ?: fail("nome na página do rótulo ($contexto)")
        assertTrue(near(nomeDesenhado.y, texto.y + DocumentPdfFlow.SIGNATURE_TEXT_STEP), "nome logo abaixo do rótulo ($contexto)")
        assertTrue(nomeDesenhado.y + DocumentPdfFlow.SIGNATURE_BOTTOM_PAD <= contentBottom, "bloco termina dentro da página ($contexto)")

        // O espaço livre acima da linha está na mesma página e VAZIO: é onde o servidor carimba.
        val topoDoEspaco = linha.y0 - DocumentSection.SignatureLine.DEFAULT_SIGNING_SPACE_PT
        assertTrue(topoDoEspaco >= contentTop, "espaço livre começa dentro da página ($contexto)")
        val invasores = pagina.textos.filter { it.y > topoDoEspaco && it.y < linha.y0 } +
            pagina.linhas.filter { it !== linha && maxOf(it.y0, it.y1) > topoDoEspaco && minOf(it.y0, it.y1) < linha.y0 } +
            pagina.retangulos.filter { it.bottom > topoDoEspaco && it.top < linha.y0 }
        assertTrue(invasores.isEmpty(), "nada desenhado no espaço de assinatura ($contexto): $invasores")
        return Bloco(pagina.numero, linha.y0)
    }

    // --- Testes --------------------------------------------------------------

    @Test
    fun rotuloSaiInteiroComAcentoENaMesmaPaginaDoEspacoLivrePertoDoFimDaPagina() {
        val blocos = (24..40).associateWith { linhas ->
            val paginas = desenhar(listOf(tabela(linhas), assinatura()))
            val bloco = conferirBloco(paginas, "$linhas linhas")
            val ultimaLinhaDaTabela = paginas.last { p -> p.textos.any { it.text == "Equipamento ${linhas - 1}" } }.numero
            Triple(bloco, ultimaLinhaDaTabela, paginas.size)
        }
        // O enchimento leva o bloco ao fim da página 1 em algum caso…
        assertTrue(
            blocos.values.any { (b, tab, _) -> b.pagina == 1 && tab == 1 && b.linhaY > 700f },
            "algum caso com o bloco inteiro no fim da página 1: $blocos",
        )
        // …e em outro ele não cabe e vai INTEIRO para a página seguinte (a tabela acabou na anterior).
        val quebrou = blocos.values.filter { (b, tab, _) -> b.pagina == tab + 1 }
        assertTrue(quebrou.isNotEmpty(), "algum caso em que o bloco pula de página: $blocos")
        quebrou.forEach { (b, _, _) ->
            assertTrue(
                near(b.linhaY, contentTop + DocumentSection.SignatureLine.DEFAULT_SIGNING_SPACE_PT),
                "bloco que pulou começa no topo da página nova: $b",
            )
        }
    }

    @Test
    fun keepTogetherComDeclaracaoEAssinaturaNaoSeSeparaEntrePaginas() {
        val declaracao = "Declaro que recebi os equipamentos em perfeito estado."
        for (linhas in 24..40) {
            val paginas = desenhar(
                listOf(
                    tabela(linhas),
                    DocumentSection.KeepTogether(
                        listOf(
                            DocumentSection.Paragraph(text = declaracao),
                            DocumentSection.Spacer(12f),
                            assinatura(),
                        ),
                    ),
                ),
            )
            val bloco = conferirBloco(paginas, "grupo, $linhas linhas")
            val paginaDaDeclaracao = paginas.single { p -> p.textos.any { it.text == declaracao } }.numero
            assertEquals(paginaDaDeclaracao, bloco.pagina, "declaração e assinatura na mesma página ($linhas linhas)")
        }
    }

    @Test
    fun spacerRespeitaAAlturaEmPontos() {
        fun yDoSegundo(altura: Float): Pair<Float, Float> {
            val p = desenhar(
                listOf(
                    DocumentSection.Info(rows = listOf(DocumentInfoRow("Primeiro", "a"))),
                    DocumentSection.Spacer(altura),
                    DocumentSection.Info(rows = listOf(DocumentInfoRow("Segundo", "b"))),
                ),
            ).single()
            return p.textos.single { it.text == "Primeiro" }.y to p.textos.single { it.text == "Segundo" }.y
        }
        for (altura in listOf(0f, 7.5f, 36f, 120f)) {
            val (primeiro, segundo) = yDoSegundo(altura)
            // Linha do Info avança 16 pt; o Spacer substitui o espaço padrão dos dois lados.
            assertTrue(
                near(segundo - primeiro, DocumentPdfFlow.INFO_ROW_ADVANCE + altura),
                "Spacer($altura) separa exatamente $altura pt (deu ${segundo - primeiro - DocumentPdfFlow.INFO_ROW_ADVANCE})",
            )
        }
    }

    @Test
    fun spacerQueEstouraAPaginaViraPaginaNovaSemEmpurrarOResto() {
        val paginas = desenhar(
            listOf(
                tabela(30),
                DocumentSection.Spacer(400f),
                DocumentSection.Info(rows = listOf(DocumentInfoRow("Depois", "c"))),
            ),
        )
        val depois = paginas.single { p -> p.textos.any { it.text == "Depois" } }
        assertEquals(paginas.size, depois.numero, "o que vem depois está na última página")
        assertTrue(depois.numero > 1)
        assertTrue(
            near(depois.textos.single { it.text == "Depois" }.y, contentTop + 11f),
            "página nova começa no topo, sem carregar o resto do espaço",
        )
    }
}
