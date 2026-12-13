@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package br.com.codecacto.kmplib.pdf

import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.PDFKit.PDFDocument
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * 2.394.0 — a linha de assinatura no PDF do iOS: o rótulo sai como TEXTO (o PDFKit o acha) e o bloco
 * não se separa entre páginas, qualquer que seja o enchimento antes dele. Roda no simulador (Mac).
 */
class DocumentPdfSignatureIosRenderTest {

    @Test
    fun rotuloSaiComoTextoEOBlocoFicaNaMesmaPagina() {
        // Enchimentos diferentes empurram o bloco para perto do fim da página em algum deles.
        for (rows in listOf(26, 28, 30, 32, 34)) {
            val data = DocumentPdfData(
                company = DocumentPdfCompany("Empresa"),
                title = "Contrato",
                sections = listOf(
                    DocumentSection.Table(
                        columns = listOf(DocumentColumn("Item"), DocumentColumn("Valor")),
                        rows = List(rows) { DocumentRow(listOf("Linha $it", "R$ $it,00")) },
                    ),
                    DocumentSection.SignatureLine(label = "Assinatura do LOCATARIO", name = "Mariana Costa Cliente"),
                ),
            )
            val document = assertNotNull(PDFDocument(data = generateDocumentPdfBytes(data).toNSData()))
            val pages = (0 until document.pageCount().toInt()).map { document.pageAtIndex(it.toULong())?.string ?: "" }
            val comRotulo = pages.indices.filter { pages[it].contains("Assinatura do LOCATARIO") }
            assertEquals(1, comRotulo.size, "rótulo em uma página só ($rows linhas)")
            assertTrue(pages[comRotulo.single()].contains("Mariana Costa Cliente"), "nome junto do rótulo ($rows linhas)")
        }
    }
}

private fun ByteArray.toNSData(): NSData =
    usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
