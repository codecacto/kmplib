package br.com.codecacto.kmplib.pdf

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 2.395.0 — o PDF REAL do `PdfDocument` (Skia) com a linha de assinatura: o PDFBox-Android extrai o
 * rótulo-âncora inteiro e com acento, numa página só, junto do nome. É o texto que o servidor
 * (backlib-document-signing) procura para carimbar a assinatura.
 *
 * Roda em aparelho/emulador: `./gradlew :kmplib-pdf:connectedDebugAndroidTest`. A sequência de desenho
 * que leva a isto é provada na JVM por `DocumentPdfSignatureAndroidTest` (androidUnitTest).
 */
@RunWith(AndroidJUnit4::class)
class DocumentPdfSignatureDeviceTest {

    private val rotulo = "Assinatura do LOCATÁRIO"
    private val nome = "Mariana Costa Cliente"

    @Before
    fun setUp() {
        PDFBoxResourceLoader.init(InstrumentationRegistry.getInstrumentation().targetContext)
    }

    @Test
    fun rotuloExtraidoInteiroComAcentoEBlocoNaMesmaPagina() {
        for (linhas in 24..40) {
            val data = DocumentPdfData(
                company = DocumentPdfCompany("Locadora Exemplo"),
                title = "Contrato",
                sections = listOf(
                    DocumentSection.Table(
                        columns = listOf(DocumentColumn("Item"), DocumentColumn("Valor", DocumentAlign.END)),
                        rows = List(linhas) { DocumentRow(listOf("Equipamento $it", "R$ $it,00")) },
                    ),
                    DocumentSection.KeepTogether(
                        listOf(
                            DocumentSection.Paragraph(text = "Declaro que recebi os equipamentos em perfeito estado."),
                            DocumentSection.SignatureLine(label = rotulo, name = nome),
                        ),
                    ),
                ),
            )
            PDDocument.load(createDocumentPdfGenerator().generate(data)).use { doc ->
                val paginas = (1..doc.numberOfPages).map { n ->
                    PDFTextStripper().apply { startPage = n; endPage = n }.getText(doc)
                }
                val comRotulo = paginas.indices.filter { paginas[it].contains(rotulo) }
                assertEquals("rótulo extraído inteiro, com Á, em uma página só ($linhas linhas): $paginas", 1, comRotulo.size)
                val pagina = paginas[comRotulo.single()]
                assertTrue("nome na página do rótulo ($linhas linhas)", pagina.contains(nome))
                assertTrue("declaração na página do rótulo ($linhas linhas)", pagina.contains("perfeito estado"))
            }
        }
    }
}
