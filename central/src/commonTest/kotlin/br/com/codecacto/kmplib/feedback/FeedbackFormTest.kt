package br.com.codecacto.kmplib.feedback

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respondOk
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FeedbackFormTest {

    private val br = FeedbackContactPolicy.WHATSAPP_REQUIRED
    private val global = FeedbackContactPolicy.EMAIL_REQUIRED

    @Test
    fun formularioCompletoPodeEnviar() {
        val recusados = validateFeedbackForm(FeedbackMotivo.BUG, "O app fecha ao abrir", "", "65999998888", true, br)
        assertTrue(recusados.isEmpty())
    }

    @Test
    fun formularioVazioRecusaTudoNaOrdemDaTela() {
        assertEquals(
            listOf(FeedbackField.MOTIVO, FeedbackField.MENSAGEM, FeedbackField.WHATSAPP),
            validateFeedbackForm(null, "", "", "", false, br),
        )
        assertEquals(
            listOf(FeedbackField.MOTIVO, FeedbackField.MENSAGEM, FeedbackField.EMAIL),
            validateFeedbackForm(null, "", "", "", false, global),
        )
    }

    @Test
    fun mensagemSoComEspacoNaoConta() {
        val recusados = validateFeedbackForm(FeedbackMotivo.OUTRO, "  \n\t ", "", "65999998888", true, br)
        assertEquals(listOf(FeedbackField.MENSAGEM), recusados)
    }

    @Test
    fun brEmailOpcionalSoRecusaQuandoPreenchidoErrado() {
        assertTrue(validateFeedbackForm(FeedbackMotivo.ELOGIO, "Muito bom", "   ", "65999998888", true, br).isEmpty())
        assertTrue(validateFeedbackForm(FeedbackMotivo.ELOGIO, "Muito bom", " nome@dominio.com.br ", "65999998888", true, br).isEmpty())
        assertEquals(
            listOf(FeedbackField.EMAIL),
            validateFeedbackForm(FeedbackMotivo.ELOGIO, "Muito bom", "nome@", "65999998888", true, br),
        )
    }

    @Test
    fun globalEmailObrigatorioEWhatsappOpcional() {
        assertTrue(validateFeedbackForm(FeedbackMotivo.ELOGIO, "Great", "ana@example.com", "", false, global).isEmpty())
        assertEquals(
            listOf(FeedbackField.EMAIL),
            validateFeedbackForm(FeedbackMotivo.ELOGIO, "Great", "", "", false, global),
        )
        // WhatsApp opcional, mas incompleto quando preenchido é recusado.
        assertEquals(
            listOf(FeedbackField.WHATSAPP),
            validateFeedbackForm(FeedbackMotivo.ELOGIO, "Great", "ana@example.com", "+3519", false, global),
        )
    }

    @Test
    fun primeiroRecusadoSegueAOrdemDaPolitica() {
        assertEquals(
            listOf(FeedbackField.WHATSAPP, FeedbackField.EMAIL),
            validateFeedbackForm(FeedbackMotivo.DUVIDA, "Como exporto?", "x", "659", false, br),
        )
        assertEquals(
            listOf(FeedbackField.EMAIL, FeedbackField.WHATSAPP),
            validateFeedbackForm(FeedbackMotivo.DUVIDA, "How?", "x", "+3519", false, global),
        )
    }

    @Test
    fun politicaPeloAlcanceDaLoja() {
        assertEquals(global, FeedbackContactPolicy.forStoreReach("GLOBAL"))
        assertEquals(global, FeedbackContactPolicy.forStoreReach(" global "))
        assertEquals(br, FeedbackContactPolicy.forStoreReach("BR"))
        assertEquals(br, FeedbackContactPolicy.forStoreReach(""))
        assertEquals(br, FeedbackContactPolicy.forStoreReach(null))
    }

    @Test
    fun semDeclararSegueOIdiomaDaTela() {
        assertEquals(br, FeedbackContactPolicy.forLanguage("pt-BR"))
        for (tag in listOf("en", "es", "pt-PT")) assertEquals(global, FeedbackContactPolicy.forLanguage(tag), tag)
    }

    private fun config(policy: FeedbackContactPolicy, emailOnly: Boolean? = null) =
        FeedbackConfig("app", HttpClient(MockEngine { respondOk() }), contactPolicy = policy, emailOnly = emailOnly)

    @Test
    fun modoInfantilPedeSoEmailMesmoComWhatsappDeclarado() {
        val kids = resolveFeedbackContact(null, null, config(br), isKids = true)
        assertEquals(FeedbackContact(global, emailOnly = true), kids)
        assertEquals("", kids.optional("65999998888"), "nome e WhatsApp preenchidos pelo app não são enviados")
    }

    @Test
    fun adultoGlobalContinuaComWhatsappOpcional() {
        val adult = resolveFeedbackContact(null, null, config(global), isKids = false)
        assertEquals(FeedbackContact(global, emailOnly = false), adult)
        assertEquals("Ana", adult.optional(" Ana "))
    }

    @Test
    fun aTelaVenceADeclaracaoDoApp() {
        assertEquals(FeedbackContact(br, false), resolveFeedbackContact(br, null, config(global), isKids = false))
        assertEquals(FeedbackContact(global, true), resolveFeedbackContact(br, true, config(br), isKids = false))
        assertEquals(FeedbackContact(br, false), resolveFeedbackContact(null, false, config(br, true), isKids = true))
    }
}
