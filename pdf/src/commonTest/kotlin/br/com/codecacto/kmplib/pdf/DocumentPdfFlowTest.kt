package br.com.codecacto.kmplib.pdf

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 2.394.0 — espaço, grupo que não se separa e linha de assinatura no PDF de documento. A régua é comum
 * aos dois renderizadores, então é ela que se prova aqui.
 */
class DocumentPdfFlowTest {

    private val left = 40f
    private val right = 555f
    private val contentTop = 40f
    private val contentBottom = 802f

    /** Fonte de mentira: 5 pt por caractere. */
    private val measurer = DocumentSectionMeasurer(left, right) { text, _, _ -> text.length * 5f }

    private val assinatura = DocumentSection.SignatureLine(
        label = "Assinatura do LOCATÁRIO",
        name = "Mariana Costa — Cliente",
    )

    @Test
    fun linhaDeAssinaturaReservaOEspacoLivreAcimaDaLinhaEORotuloLogoAbaixo() {
        val l = DocumentSignatureLayout.compute(assinatura, top = 100f, left = left, right = right)
        assertEquals(156f, l.lineY, "56 pt livres acima da linha")
        assertEquals("Assinatura do LOCATÁRIO", l.label, "o rótulo sai inteiro, como texto")
        assertEquals(l.lineY + 13f, l.labelBaseline)
        assertEquals("Mariana Costa — Cliente", l.name)
        assertEquals(l.labelBaseline + 13f, l.nameBaseline)
        assertEquals(left, l.lineStartX)
        assertEquals(left + 240f, l.lineEndX)
        assertEquals(left + 120f, l.centerX, "rótulo centralizado na linha: o carimbo (centralizado no rótulo) cai sobre ela")
        assertEquals(l.nameBaseline!! + 5f, l.bottom)
    }

    @Test
    fun linhaDeAssinaturaSemNomeTerminaNoRotulo() {
        val l = DocumentSignatureLayout.compute(assinatura.copy(name = "  "), 0f, left, right)
        assertNull(l.name)
        assertNull(l.nameBaseline)
        assertEquals(l.labelBaseline + 5f, l.bottom)
    }

    @Test
    fun linhaCentralizadaOuNoFimELimitadaALarguraUtil() {
        val centro = DocumentSignatureLayout.compute(assinatura.copy(align = DocumentAlign.CENTER), 0f, left, right)
        assertEquals((left + right) / 2f, centro.centerX)
        val fim = DocumentSignatureLayout.compute(assinatura.copy(align = DocumentAlign.END), 0f, left, right)
        assertEquals(right, fim.lineEndX)
        val larga = DocumentSignatureLayout.compute(assinatura.copy(lineWidthPt = 5000f), 0f, left, right)
        assertEquals(left, larga.lineStartX)
        assertEquals(right, larga.lineEndX)
    }

    @Test
    fun textoCentralizadoNuncaSaiDaMargem() {
        assertEquals(left, DocumentSignatureLayout.centeredStart(200f, centerX = left + 10f, left = left, right = right))
        assertEquals(right - 200f, DocumentSignatureLayout.centeredStart(200f, centerX = right - 10f, left = left, right = right))
        assertEquals(left, DocumentSignatureLayout.centeredStart(9999f, centerX = 300f, left = left, right = right))
        assertEquals(250f, DocumentSignatureLayout.centeredStart(100f, centerX = 300f, left = left, right = right))
    }

    @Test
    fun blocoDeAssinaturaMedeOBlocoInteiroComTitulo() {
        assertEquals(56f + 13f + 13f + 5f, measurer.required(assinatura))
        assertEquals(22f + 87f, measurer.required(assinatura.copy(title = "Assinaturas")))
    }

    @Test
    fun oBlocoDeAssinaturaNuncaSeSeparaEntrePaginas() {
        val required = measurer.required(assinatura)
        var y = contentTop
        while (y <= contentBottom) {
            val start = if (DocumentPdfFlow.keepTogetherBreaksPage(y, required, contentTop, contentBottom)) contentTop else y
            val l = DocumentSignatureLayout.compute(assinatura, start, left, right)
            assertTrue(l.bottom <= contentBottom, "começando em $y o bloco terminaria em ${l.bottom}")
            assertTrue(start + assinatura.signingSpacePt == l.lineY, "o espaço livre fica na mesma página da âncora")
            y += 1f
        }
    }

    @Test
    fun grupoQueCabeNaoViraPaginaENemGrupoMaiorQueAPagina() {
        assertFalse(DocumentPdfFlow.keepTogetherBreaksPage(100f, 87f, contentTop, contentBottom))
        assertTrue(DocumentPdfFlow.keepTogetherBreaksPage(contentBottom - 60f, 87f, contentTop, contentBottom))
        assertFalse(DocumentPdfFlow.keepTogetherBreaksPage(contentBottom - 87f, 87f, contentTop, contentBottom), "cabe no limite")
        assertFalse(DocumentPdfFlow.keepTogetherBreaksPage(contentBottom - 10f, 5000f, contentTop, contentBottom), "maior que a página: pagina normal")
        assertFalse(DocumentPdfFlow.keepTogetherBreaksPage(contentTop, 5000f, contentTop, contentBottom), "já no topo: nada a ganhar")
    }

    @Test
    fun grupoMedeTituloFilhosEOEspacoEntreEles() {
        val grupo = DocumentSection.KeepTogether(
            title = "Assinaturas",
            sections = listOf(
                DocumentSection.Total(label = "Total", value = "R$ 10,00"),
                DocumentSection.Total(label = "Pago", value = "R$ 10,00"),
            ),
        )
        assertEquals(22f + 38f + 14f + 38f, measurer.required(grupo))
        val comEspaco = grupo.copy(sections = listOf(grupo.sections[0], DocumentSection.Spacer(30f), grupo.sections[1]))
        assertEquals(22f + 38f + 30f + 38f, measurer.required(comEspaco), "o espaço explícito substitui o padrão")
        val aninhado = DocumentSection.KeepTogether(listOf(grupo, assinatura))
        assertEquals(measurer.required(grupo) + 14f + 87f, measurer.required(aninhado))
    }

    @Test
    fun paragrafoMedeAsLinhasEAFolgaMinimaDoRenderizador() {
        // Uma linha só ainda exige os 40 pt livres que o renderizador confere antes de começar.
        assertEquals(40f, measurer.required(DocumentSection.Paragraph(text = "curto")))
        val texto = List(30) { "palavra" }.joinToString(" ") // 30 × 35 pt + espaços → quebra em linhas
        val linhas = DocumentPdfFlow.wrapParagraph(texto, right - left) { it.length * 5f }
        assertTrue(linhas.size > 1)
        assertEquals(12f + linhas.size * 14f, measurer.required(DocumentSection.Paragraph(text = texto)))
    }

    @Test
    fun espacoSubstituiOEspacamentoPadraoDosDoisLados() {
        val total = DocumentSection.Total(label = "a", value = "b")
        val espaco = DocumentSection.Spacer(56f)
        assertEquals(0f, DocumentPdfFlow.gapBefore(total, espaco, first = 14f))
        assertEquals(0f, DocumentPdfFlow.gapBefore(espaco, total, first = 14f))
        assertEquals(14f, DocumentPdfFlow.gapBefore(total, total, first = 0f))
        assertEquals(14f, DocumentPdfFlow.gapBefore(null, total, first = 14f))
        assertEquals(0f, DocumentPdfFlow.gapBefore(null, total, first = 0f))
        assertEquals(56f, measurer.required(espaco))
        assertTrue(DocumentPdfFlow.spacerOverflows(contentBottom - 10f, 56f, contentBottom))
        assertFalse(DocumentPdfFlow.spacerOverflows(100f, 56f, contentBottom))
    }

    @Test
    fun paragrafoDescartaLinhaVaziaComoSempre() {
        assertEquals(listOf("a", "b"), DocumentPdfFlow.wrapParagraph("a\n\n\nb", 1000f) { it.length * 5f })
    }

    @Test
    fun valoresInvalidosSaoRecusados() {
        assertFailsWith<IllegalArgumentException> { DocumentSection.Spacer(-1f) }
        assertFailsWith<IllegalArgumentException> { DocumentSection.SignatureLine(label = " ") }
        assertFailsWith<IllegalArgumentException> { DocumentSection.SignatureLine(label = "x", signingSpacePt = 301f) }
        assertFailsWith<IllegalArgumentException> { DocumentSection.SignatureLine(label = "x", lineWidthPt = 0f) }
    }

    @Test
    fun novasSecoesViajamEmJson() {
        val data = DocumentPdfData(
            company = DocumentPdfCompany("Empresa"),
            title = "Contrato",
            sections = listOf(
                DocumentSection.Spacer(20f),
                DocumentSection.KeepTogether(title = "Assinaturas", sections = listOf(assinatura)),
            ),
        )
        val json = Json.encodeToString(DocumentPdfData.serializer(), data)
        assertEquals(data, Json.decodeFromString(DocumentPdfData.serializer(), json))
        assertNull(DocumentSection.Spacer(1f).title)
    }
}
