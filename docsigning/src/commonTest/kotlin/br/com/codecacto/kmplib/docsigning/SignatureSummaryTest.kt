package br.com.codecacto.kmplib.docsigning

import br.com.codecacto.kmplib.ui.components.StatusTone
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SignatureSummaryTest {

    private val assinado = """
        {"id":"sig_1","status":"SIGNED","sentAt":1765540800000,"expiresAt":1766145600000,
         "openedAt":1765541000000,"signedAt":1765541200000,"refusedAt":null,"refusalReason":null,
         "originalSha256":"aa11","signedSha256":"bb22"}
    """.trimIndent()

    @Test
    fun le_o_json_do_contrato_com_todos_os_campos() {
        val s = SignatureSummary.decode(assinado)
        assertEquals("sig_1", s.id)
        assertEquals(SignatureStatus.SIGNED, s.status)
        assertEquals(1765540800000, s.sentAt)
        assertEquals(1766145600000, s.expiresAt)
        assertEquals(1765541000000, s.openedAt)
        assertEquals(1765541200000, s.signedAt)
        assertNull(s.refusedAt)
        assertNull(s.refusalReason)
        assertEquals("aa11", s.originalSha256)
        assertEquals("bb22", s.signedSha256)
        assertTrue(s.hasSignedDocument)
    }

    @Test
    fun opcionais_ausentes_viram_nulo_e_campo_novo_do_servidor_e_ignorado() {
        val s = SignatureSummary.decode(
            """{"id":"x","status":"PENDING","sentAt":1,"expiresAt":2,"originalSha256":"h","campoNovo":true}""",
        )
        assertEquals(SignatureStatus.PENDING, s.status)
        assertNull(s.openedAt)
        assertNull(s.signedSha256)
        assertFalse(s.hasSignedDocument)
    }

    @Test
    fun recusado_traz_motivo() {
        val s = SignatureSummary.decode(
            """{"id":"x","status":"REFUSED","sentAt":1,"expiresAt":9,"refusedAt":5,
               "refusalReason":"Valor errado","originalSha256":"h"}""",
        )
        assertEquals(SignatureStatus.REFUSED, s.status)
        assertEquals(5, s.refusedAt)
        assertEquals("Valor errado", s.refusalReason)
    }

    @Test
    fun status_desconhecido_nao_derruba_a_leitura() {
        val s = SignatureSummary.decode(
            """{"id":"x","status":"ARCHIVED","sentAt":1,"expiresAt":2,"originalSha256":"h"}""",
        )
        assertEquals(SignatureStatus.UNKNOWN, s.status)
    }

    @Test
    fun todos_os_status_do_contrato_sao_lidos_e_escritos_pelo_nome() {
        listOf("PENDING", "SIGNED", "REFUSED", "EXPIRED", "REVOKED").forEach { nome ->
            assertEquals(nome, SignatureStatus.fromWire(nome).name)
            val s = SignatureSummary(nome.lowercase(), SignatureStatus.fromWire(nome), 1, 2, originalSha256 = "h")
            val volta = Json.parseToJsonElement(Json.encodeToString(SignatureSummary.serializer(), s)).jsonObject
            assertEquals(nome, volta["status"]!!.jsonPrimitive.content)
        }
        assertEquals(SignatureStatus.SIGNED, SignatureStatus.fromWire(" signed "))
        assertEquals(SignatureStatus.UNKNOWN, SignatureStatus.fromWire(null))
        assertEquals(SignatureStatus.UNKNOWN, SignatureStatus.fromWire("UNKNOWN"))
    }

    @Test
    fun ida_e_volta_preserva_o_resumo() {
        val s = SignatureSummary.decode(assinado)
        assertEquals(s, SignatureSummary.decode(Json.encodeToString(SignatureSummary.serializer(), s)))
    }

    @Test
    fun le_lista() {
        val lista = SignatureSummary.decodeList("[$assinado]")
        assertEquals(1, lista.size)
    }

    @Test
    fun pendente_com_prazo_vencido_vira_vencido_na_tela() {
        val s = SignatureSummary("x", SignatureStatus.PENDING, sentAt = 1, expiresAt = 100, originalSha256 = "h")
        assertEquals(SignatureStatus.PENDING, s.effectiveStatus(99))
        assertEquals(SignatureStatus.EXPIRED, s.effectiveStatus(100))
        val assinado = s.copy(status = SignatureStatus.SIGNED)
        assertEquals(SignatureStatus.SIGNED, assinado.effectiveStatus(1_000))
    }

    @Test
    fun acoes_por_situacao() {
        val base = SignatureSummary("x", SignatureStatus.PENDING, 1, 100, originalSha256 = "h")
        assertEquals(
            setOf(SignatureAction.VIEW_ORIGINAL, SignatureAction.RESEND, SignatureAction.REVOKE),
            base.availableActions(50),
        )
        // Vencido não se cancela.
        assertEquals(setOf(SignatureAction.VIEW_ORIGINAL, SignatureAction.RESEND), base.availableActions(100))
        assertEquals(
            setOf(SignatureAction.VIEW_SIGNED, SignatureAction.VIEW_ORIGINAL),
            base.copy(status = SignatureStatus.SIGNED).availableActions(50),
        )
        listOf(SignatureStatus.REFUSED, SignatureStatus.REVOKED, SignatureStatus.EXPIRED).forEach {
            assertEquals(
                setOf(SignatureAction.VIEW_ORIGINAL, SignatureAction.RESEND),
                base.copy(status = it).availableActions(50),
            )
        }
        assertEquals(setOf(SignatureAction.VIEW_ORIGINAL), base.copy(status = SignatureStatus.UNKNOWN).availableActions(50))
    }

    @Test
    fun acoes_visiveis_cruzam_situacao_com_o_que_o_app_ligou_na_ordem() {
        val pendente = SignatureSummary("x", SignatureStatus.PENDING, 1, 100, originalSha256 = "h")
        assertEquals(
            listOf(SignatureAction.VIEW_ORIGINAL, SignatureAction.REVOKE),
            visibleSignatureActions(pendente, 50, setOf(SignatureAction.REVOKE, SignatureAction.VIEW_SIGNED, SignatureAction.VIEW_ORIGINAL)),
        )
        assertEquals(emptyList(), visibleSignatureActions(pendente, 50, emptySet()))
    }

    @Test
    fun tom_de_cada_situacao() {
        assertEquals(StatusTone.WARNING, SignatureStatus.PENDING.tone)
        assertEquals(StatusTone.SUCCESS, SignatureStatus.SIGNED.tone)
        assertEquals(StatusTone.DANGER, SignatureStatus.REFUSED.tone)
        assertEquals(StatusTone.NEUTRAL, SignatureStatus.EXPIRED.tone)
        assertEquals(StatusTone.NEUTRAL, SignatureStatus.REVOKED.tone)
        assertEquals(StatusTone.NEUTRAL, SignatureStatus.UNKNOWN.tone)
    }

    @Test
    fun toString_nao_leva_motivo_nem_hash() {
        val s = SignatureSummary("x", SignatureStatus.REFUSED, 1, 2, refusalReason = "Fulano CPF 123", originalSha256 = "segredo")
        val t = s.toString()
        assertFalse("Fulano" in t)
        assertFalse("segredo" in t)
        assertTrue("hasRefusalReason=true" in t)
    }

    @Test
    fun ids_de_automacao() {
        assertEquals("assinatura-selo-signed", SignatureTestTags.chip(SignatureStatus.SIGNED))
        assertEquals("assinatura-selo-pending", SignatureTestTags.chip(SignatureStatus.PENDING))
        assertEquals(SignatureTestTags.REVOKE, SignatureTestTags.action(SignatureAction.REVOKE))
    }
}
