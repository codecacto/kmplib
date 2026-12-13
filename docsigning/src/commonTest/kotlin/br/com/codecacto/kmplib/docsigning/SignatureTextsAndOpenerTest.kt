package br.com.codecacto.kmplib.docsigning

import br.com.codecacto.kmplib.platform.FileOpenResult
import br.com.codecacto.kmplib.platform.FileOpener
import br.com.codecacto.kmplib.platform.ShareHandler
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignatureTextsAndOpenerTest {

    private val texts = SignatureTexts()

    @Test
    fun rotulos_padrao_em_pt_br() {
        assertEquals("Aguardando assinatura", texts.statusLabel(SignatureStatus.PENDING))
        assertEquals("Assinado", texts.statusLabel(SignatureStatus.SIGNED))
        assertEquals("Recusado", texts.statusLabel(SignatureStatus.REFUSED))
        assertEquals("Vencido", texts.statusLabel(SignatureStatus.EXPIRED))
        assertEquals("Cancelado", texts.statusLabel(SignatureStatus.REVOKED))
        assertEquals("Ver documento assinado", texts.actionLabel(SignatureAction.VIEW_SIGNED))
        assertEquals("Ver original", texts.actionLabel(SignatureAction.VIEW_ORIGINAL))
        assertEquals("Reenviar", texts.actionLabel(SignatureAction.RESEND))
        assertEquals("Cancelar link", texts.actionLabel(SignatureAction.REVOKE))
    }

    @Test
    fun todo_status_e_toda_acao_tem_texto() {
        SignatureStatus.entries.forEach { assertTrue(texts.statusLabel(it).isNotBlank(), it.name) }
        SignatureAction.entries.forEach { assertTrue(texts.actionLabel(it).isNotBlank(), it.name) }
    }

    @Test
    fun produto_troca_a_frase_com_copy() {
        val locasys = texts.copy(viewSigned = "Ver contrato assinado")
        assertEquals("Ver contrato assinado", locasys.actionLabel(SignatureAction.VIEW_SIGNED))
    }

    @Test
    fun mensagem_do_desfecho_de_abrir() {
        assertNull(texts.openResultMessage(SignatureDocumentOpenResult.OPENED))
        assertNull(texts.openResultMessage(SignatureDocumentOpenResult.SHARED))
        assertEquals(texts.notPdf, texts.openResultMessage(SignatureDocumentOpenResult.NOT_A_PDF))
        assertEquals(texts.openFailed, texts.openResultMessage(SignatureDocumentOpenResult.FAILED))
    }

    private fun fmt(millis: Long) = "t$millis"

    @Test
    fun linhas_do_pendente_dizem_vence_em_e_ainda_nao_aberto() {
        val s = SignatureSummary("x", SignatureStatus.PENDING, sentAt = 10, expiresAt = 100, originalSha256 = "h")
        val linhas = signatureDetailLines(s, texts, nowMillis = 50, formatInstant = ::fmt)
        assertEquals(
            listOf(
                SignatureDetailLine("Enviado em", "t10"),
                SignatureDetailLine("Vence em", "t100"),
                SignatureDetailLine("Aberto em", "Ainda não aberto"),
            ),
            linhas,
        )
        val aberto = signatureDetailLines(s.copy(openedAt = 20), texts, 50, formatInstant = ::fmt)
        assertEquals(SignatureDetailLine("Aberto em", "t20"), aberto[2])
    }

    /**
     * 2.395.0 — o cartão guarda as linhas com a SITUAÇÃO EFETIVA na chave, não o instante: prova de que o instante
     * só muda as linhas quando a situação muda (pendente → vencido), para qualquer situação.
     */
    @Test
    fun linhas_so_mudam_com_o_agora_quando_a_situacao_efetiva_muda() {
        val pendente = SignatureSummary("x", SignatureStatus.PENDING, sentAt = 10, expiresAt = 100, originalSha256 = "h")
        val antes = listOf(11L, 50L, 99L).map { signatureDetailLines(pendente, texts, it, formatInstant = ::fmt) }
        assertTrue(antes.all { it == antes.first() }, "mesmo pendente, mesmas linhas a qualquer instante")
        assertTrue(listOf(11L, 50L, 99L).all { pendente.effectiveStatus(it) == SignatureStatus.PENDING })

        val depois = listOf(100L, 500L, 10_000L).map { signatureDetailLines(pendente, texts, it, formatInstant = ::fmt) }
        assertTrue(depois.all { it == depois.first() }, "mesmo vencido, mesmas linhas a qualquer instante")
        assertFalse(antes.first() == depois.first(), "virar vencido muda as linhas — e muda a chave")

        val fechados = listOf(
            pendente.copy(status = SignatureStatus.SIGNED, signedAt = 40),
            pendente.copy(status = SignatureStatus.REFUSED, refusedAt = 40, refusalReason = "Valor errado"),
            pendente.copy(status = SignatureStatus.REVOKED),
        )
        fechados.forEach { s ->
            assertEquals(
                signatureDetailLines(s, texts, 50, formatInstant = ::fmt),
                signatureDetailLines(s, texts, 10_000, formatInstant = ::fmt),
                "${s.status}: o prazo passar não muda nada",
            )
        }
    }

    @Test
    fun linhas_do_vencido_dizem_venceu_em() {
        val s = SignatureSummary("x", SignatureStatus.PENDING, sentAt = 10, expiresAt = 100, originalSha256 = "h")
        val linhas = signatureDetailLines(s, texts, nowMillis = 200, formatInstant = ::fmt)
        assertEquals(listOf("Enviado em", "Venceu em"), linhas.map { it.label })
    }

    @Test
    fun linhas_do_assinado() {
        val s = SignatureSummary("x", SignatureStatus.SIGNED, 10, 100, openedAt = 20, signedAt = 30, originalSha256 = "h")
        val linhas = signatureDetailLines(s, texts, 50, formatInstant = ::fmt)
        assertEquals(listOf("Enviado em", "Aberto em", "Assinado em"), linhas.map { it.label })
        assertEquals("t30", linhas.last().value)
    }

    @Test
    fun linhas_do_recusado_trazem_o_motivo_ou_o_aviso_de_sem_motivo() {
        val s = SignatureSummary("x", SignatureStatus.REFUSED, 10, 100, refusedAt = 40, refusalReason = "  Valor errado ", originalSha256 = "h")
        val linhas = signatureDetailLines(s, texts, 50, formatInstant = ::fmt)
        assertEquals(SignatureDetailLine("Recusado em", "t40"), linhas[1])
        assertEquals(SignatureDetailLine("Motivo", "Valor errado", SignatureTestTags.REFUSAL_REASON), linhas.last())
        val semMotivo = signatureDetailLines(s.copy(refusalReason = " "), texts, 50, formatInstant = ::fmt)
        assertEquals("Sem motivo informado", semMotivo.last().value)
    }

    @Test
    fun nome_do_arquivo() {
        assertEquals("Contrato 123.pdf", signatureDocumentFileName("Contrato 123", SignatureDocumentKind.ORIGINAL))
        assertEquals(
            "Contrato 123 - assinado.pdf",
            signatureDocumentFileName("Contrato 123", SignatureDocumentKind.SIGNED),
        )
        assertEquals("Contrato 1 2 - signed.pdf", signatureDocumentFileName("Contrato 1/2", SignatureDocumentKind.SIGNED, "signed"))
        assertEquals("documento.pdf", signatureDocumentFileName("  ", SignatureDocumentKind.ORIGINAL))
        assertEquals("a b.pdf", signatureDocumentFileName("a:\n b.pdf", SignatureDocumentKind.ORIGINAL))
        val longo = signatureDocumentFileName("x".repeat(300), SignatureDocumentKind.ORIGINAL)
        assertEquals(80 + ".pdf".length, longo.length)
    }

    @Test
    fun reconhece_pdf() {
        assertTrue(looksLikePdf("%PDF-1.7\n...".encodeToByteArray()))
        assertTrue(looksLikePdf(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "%PDF-1.4".encodeToByteArray()))
        assertFalse(looksLikePdf("<html>erro</html>".encodeToByteArray()))
        assertFalse(looksLikePdf(ByteArray(0)))
    }

    private val pdf = "%PDF-1.7 conteudo".encodeToByteArray()

    private class FakeOpener(val result: FileOpenResult) : FileOpener {
        var chamadas = mutableListOf<Pair<String, String>>()
        override fun open(fileBytes: ByteArray, fileName: String, mimeType: String): FileOpenResult {
            chamadas += fileName to mimeType
            return result
        }
    }

    private class FakeShare(val falha: Boolean = false) : ShareHandler {
        val arquivos = mutableListOf<String>()
        override fun shareText(text: String, title: String) = Unit
        override fun shareImage(imageBytes: ByteArray, fileName: String, title: String) = Unit
        override fun shareFile(fileBytes: ByteArray, fileName: String, mimeType: String, title: String) {
            if (falha) error("sem janela")
            arquivos += fileName
        }
    }

    @Test
    fun abre_no_visualizador_do_sistema() {
        val opener = FakeOpener(FileOpenResult.Opened)
        val share = FakeShare()
        val r = openSignatureDocument(pdf, "Contrato 9", SignatureDocumentKind.SIGNED, texts, opener) { share }
        assertEquals(SignatureDocumentOpenResult.OPENED, r)
        assertEquals(listOf("Contrato 9 - assinado.pdf" to "application/pdf"), opener.chamadas)
        assertTrue(share.arquivos.isEmpty())
    }

    @Test
    fun sem_visualizador_vai_para_compartilhar() {
        val share = FakeShare()
        val r = openSignatureDocument(pdf, "Contrato 9", SignatureDocumentKind.ORIGINAL, texts, FakeOpener(FileOpenResult.NoAppAvailable)) { share }
        assertEquals(SignatureDocumentOpenResult.SHARED, r)
        assertEquals(listOf("Contrato 9.pdf"), share.arquivos)
        val falhou = openSignatureDocument(pdf, "C", SignatureDocumentKind.ORIGINAL, texts, FakeOpener(FileOpenResult.NoAppAvailable)) { FakeShare(falha = true) }
        assertEquals(SignatureDocumentOpenResult.FAILED, falhou)
    }

    @Test
    fun falha_ao_abrir_e_bytes_que_nao_sao_pdf() {
        assertEquals(
            SignatureDocumentOpenResult.FAILED,
            openSignatureDocument(pdf, "C", SignatureDocumentKind.ORIGINAL, texts, FakeOpener(FileOpenResult.Failed)) { FakeShare() },
        )
        val opener = FakeOpener(FileOpenResult.Opened)
        assertEquals(
            SignatureDocumentOpenResult.NOT_A_PDF,
            openSignatureDocument("<html>".encodeToByteArray(), "C", SignatureDocumentKind.ORIGINAL, texts, opener) { FakeShare() },
        )
        assertTrue(opener.chamadas.isEmpty())
    }
}
