package br.com.codecacto.kmplib.platform

import br.com.codecacto.kmplib.platform.audience.withParentalGate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WhatsAppFileShareTest {

    @Test
    fun `com whatsapp pessoal instalado vai direto nele`() {
        val plan = planWhatsAppFileShare(platformAllowsDirect = true) { it == "com.whatsapp" || it == "com.whatsapp.w4b" }
        assertEquals(WhatsAppFileSharePlan.Direct("com.whatsapp"), plan)
    }

    @Test
    fun `so o business instalado vai no business`() {
        val plan = planWhatsAppFileShare(platformAllowsDirect = true) { it == "com.whatsapp.w4b" }
        assertEquals(WhatsAppFileSharePlan.Direct("com.whatsapp.w4b"), plan)
    }

    @Test
    fun `sem whatsapp cai na folha com o motivo`() {
        val plan = planWhatsAppFileShare(platformAllowsDirect = true) { false }
        assertEquals(WhatsAppFileSharePlan.ShareSheet(WhatsAppShareSheetReason.WHATSAPP_NOT_INSTALLED), plan)
    }

    @Test
    fun `plataforma que nao mira app (ios) vai na folha mesmo com whatsapp`() {
        val plan = planWhatsAppFileShare(platformAllowsDirect = false) { true }
        assertEquals(WhatsAppFileSharePlan.ShareSheet(WhatsAppShareSheetReason.PLATFORM_REQUIRES_SHARE_SHEET), plan)
    }

    @Test
    fun `texto em branco nao vai junto e o resto e aparado`() {
        assertNull(whatsAppFileShareText(""))
        assertNull(whatsAppFileShareText("   \n"))
        assertNull(whatsAppFileShareText(null))
        assertEquals("Segue o laudo.", whatsAppFileShareText("  Segue o laudo. "))
    }

    private class Recorder : ShareHandler {
        val files = mutableListOf<Triple<String, String, String>>()
        override fun shareText(text: String, title: String) = Unit
        override fun shareImage(imageBytes: ByteArray, fileName: String, title: String) = Unit
        override fun shareFile(fileBytes: ByteArray, fileName: String, mimeType: String, title: String) {
            files += Triple(fileName, mimeType, title)
        }
    }

    @Test
    fun `handler escrito a mao usa o shareFile e diz por que`() {
        val h = Recorder()
        val r = h.shareFileToWhatsApp(byteArrayOf(1, 2), "laudo.pdf", text = "oi", title = "Laudo")
        assertEquals(WhatsAppFileShareResult.OpenedShareSheet(WhatsAppShareSheetReason.HANDLER_WITHOUT_DIRECT_SHARE), r)
        assertEquals(listOf(Triple("laudo.pdf", "application/pdf", "Laudo")), h.files)
    }

    @Test
    fun `fora do modo infantil o portao repassa direto e devolve o resultado`() {
        val h = Recorder()
        val r = h.withParentalGate().shareFileToWhatsApp(byteArrayOf(1), "a.pdf")
        assertEquals(WhatsAppFileShareResult.OpenedShareSheet(WhatsAppShareSheetReason.HANDLER_WITHOUT_DIRECT_SHARE), r)
        assertEquals(1, h.files.size)
    }
}
