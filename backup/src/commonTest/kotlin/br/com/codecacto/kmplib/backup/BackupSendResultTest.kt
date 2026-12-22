package br.com.codecacto.kmplib.backup

import br.com.codecacto.kmplib.platform.ShareFileResult
import br.com.codecacto.kmplib.platform.ShareHandler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BackupSendResultTest {

    private class Folha : ShareHandler {
        var aoTerminar: ((ShareFileResult) -> Unit)? = null
        var enviado: String? = null
        override fun shareText(text: String, title: String) = Unit
        override fun shareImage(imageBytes: ByteArray, fileName: String, title: String) = Unit
        override fun shareFile(fileBytes: ByteArray, fileName: String, mimeType: String, title: String) = Unit
        override fun shareFileForResult(
            fileBytes: ByteArray, fileName: String, mimeType: String, title: String, onResult: (ShareFileResult) -> Unit,
        ) {
            enviado = "$fileName|$mimeType"
            aoTerminar = onResult
        }
    }

    private val copia = BackupFile("diario.copia", byteArrayOf(1), BackupManifest("diario", 1, "2026-12-22T00:00:00Z", "1.0"))
    private val resultados = mutableListOf<ShareFileResult>()

    @Test
    fun oResultadoSoChegaQuandoAFolhaTermina() {
        val folha = Folha()
        sendBackup(copia, { resultados += it }) { folha }
        assertEquals("diario.copia|${BackupArchive.MIME_TYPE}", folha.enviado)
        assertTrue(resultados.isEmpty())
        folha.aoTerminar!!(ShareFileResult.CANCELLED)
        assertEquals(listOf(ShareFileResult.CANCELLED), resultados)
    }

    @Test
    fun semContextoDaLibEFalhaENaoSilencio() {
        sendBackup(copia, { resultados += it }) { error("kmplib sem Context") }
        assertEquals(listOf(ShareFileResult.FAILED), resultados)
    }

    @Test
    fun enviarSemPedirResultadoContinuaValendo() {
        var pedidos = 0
        BackupFileActions(saveFn = {}, sendFn = { _, _ -> pedidos++ }, pickFn = {}).send(copia)
        assertEquals(1, pedidos)
    }
}
