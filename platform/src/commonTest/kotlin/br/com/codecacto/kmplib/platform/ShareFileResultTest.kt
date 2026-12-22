package br.com.codecacto.kmplib.platform

import br.com.codecacto.kmplib.platform.audience.AppAudience
import br.com.codecacto.kmplib.platform.audience.KmpLibAudience
import br.com.codecacto.kmplib.platform.audience.withParentalGate
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ShareFileResultTest {

    private class Antigo(val falha: Boolean = false) : ShareHandler {
        var envios = 0
        override fun shareText(text: String, title: String) = Unit
        override fun shareImage(imageBytes: ByteArray, fileName: String, title: String) = Unit
        override fun shareFile(fileBytes: ByteArray, fileName: String, mimeType: String, title: String) {
            if (falha) error("sem folha")
            envios++
        }
    }

    private val resultados = mutableListOf<ShareFileResult>()
    private fun ShareHandler.enviar() = shareFileForResult(ByteArray(1), "a.pdf", "application/pdf") { resultados += it }

    @AfterTest
    fun volta() = KmpLibAudience.configure(AppAudience.GENERAL)

    @Test
    fun handlerAntigoRespondeSemMudarNada() {
        val h = Antigo()
        h.withParentalGate().enviar()
        assertEquals(1, h.envios)
        assertEquals(listOf(ShareFileResult.UNKNOWN), resultados)
    }

    @Test
    fun falhaVemComoResultadoENaoComoExcecao() {
        Antigo(falha = true).enviar()
        assertEquals(listOf(ShareFileResult.FAILED), resultados)
    }

    @Test
    fun portaoDePaisRecusadoECancelado() {
        KmpLibAudience.configure(AppAudience.KIDS) // sem host na tela, o portão nega na hora
        val h = Antigo()
        h.withParentalGate().enviar()
        assertEquals(0, h.envios)
        assertEquals(listOf(ShareFileResult.CANCELLED), resultados)
    }

    @Test
    fun entregaUmaVezSo() {
        val once = ShareResultOnce { resultados += it }
        assertTrue(once.deliver(ShareFileResult.SENT))
        assertFalse(once.deliver(ShareFileResult.UNKNOWN))
        assertEquals(listOf(ShareFileResult.SENT), resultados)
    }

    @Test
    fun limpezaDaExportacaoPoupaSoOSalvamentoEmAndamento() {
        assertEquals(listOf("a", "c"), exportsToPurge(listOf("a", "b", "c"), inProgress = "b"))
        assertEquals(listOf("a", "b"), exportsToPurge(listOf("a", "b"), inProgress = null))
    }
}
