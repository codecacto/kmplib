package br.com.codecacto.kmplib.fiscal

import br.com.codecacto.kmplib.sync.rest.DomainResult
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.JsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 2.399.0 — locação de bens móveis (`990401`), serviços `99.xx` fora do ISS e os erros novos do contrato. */
class FiscalMovableGoodsTest {

    private val cnpj = "11222333000181"
    private val cpf = "52998224725"
    private val bem = FiscalMovableGoodDraft(ncm = "84743100", descricao = "Betoneira 400 L", quantidade = "2")

    private fun empresa(padroes: FiscalDefaultsDraft) = FiscalEmitterDraft(
        documento = cnpj,
        razaoSocial = "Locadora Bom Preço LTDA",
        telefone = "65999990000",
        endereco = FiscalAddressDraft(cep = "78000000", logradouro = "Rua A", numero = "10", bairro = "Centro", uf = "MT", cidade = "Cuiabá"),
        regime = RegimeApuracao.SIMPLES,
        padroes = padroes,
    )

    @Test
    fun `codigos fora do ISS e locacao de bens moveis`() {
        assertTrue(isOutsideIssService("990401"))
        assertTrue(isOutsideIssService("99.04.01"))
        assertTrue(isOutsideIssService("990101"))
        assertFalse(isOutsideIssService("010101"))
        assertFalse(isOutsideIssService("99"))
        assertTrue(isMovableGoodsRental("99.04.01"))
        assertFalse(isMovableGoodsRental("990101"))
        assertFalse(isMovableGoodsRental(null))
    }

    @Test
    fun `bem movel serializa com quantidade 1 por padrao e o pedido sem bens omite o campo`() {
        val s = FiscalApi.json.encodeToString(NfseBemMovel.serializer(), NfseBemMovel("84743100", "Betoneira"))
        assertEquals("""{"ncm":"84743100","descricao":"Betoneira","quantidade":1}""", s)
        val p = FiscalApi.json.decodeFromString(FiscalPadroes.serializer(), """{"bensMoveis":[{"ncm":"84743100","descricao":"Betoneira"}]}""")
        assertEquals(listOf(NfseBemMovel("84743100", "Betoneira", 1)), p.bensMoveis)
        val semBens = toInvoiceBody(FiscalInvoiceDraft(competencia = "2026-12-17", codigoTributacaoNacional = "010101", descricao = "x", valorServico = "10"))
        assertFalse("bensMoveis" in FiscalApi.json.encodeToString(NfsePedido.serializer(), semBens))
    }

    @Test
    fun `cadastro na locacao manda bens e NBS e nao manda aliquota nem retencao de ISS`() {
        val d = empresa(
            FiscalDefaultsDraft(
                codigoTributacaoNacional = "990401", nbs = "111019000", aliquotaIss = "3", issRetido = true,
                bensMoveis = listOf(bem, FiscalMovableGoodDraft()), totaisSimples = "6",
            ),
        )
        assertTrue(validateEmitterStep(FiscalSetupStep.SERVICO, d).isEmpty())
        val p = toEmitterBody(d).padroes
        assertEquals("111019000", p.nbs)
        assertNull(p.aliquotaIss)
        assertNull(p.issRetido)
        assertNull(p.tributacaoIss)
        // A linha em branco não vai.
        assertEquals(listOf(NfseBemMovel("84743100", "Betoneira 400 L", 2)), p.bensMoveis)
        // Volta do servidor igual.
        val back = emitterToDraft(FiscalEmissor("u1", padroes = p))
        assertEquals(listOf(bem), back.padroes.bensMoveis)
    }

    @Test
    fun `bens fora da locacao nao vao e o servico comum segue com ISS`() {
        val p = toEmitterBody(empresa(FiscalDefaultsDraft(codigoTributacaoNacional = "010101", aliquotaIss = "2", bensMoveis = listOf(bem), totaisSimples = "6"))).padroes
        assertNull(p.bensMoveis)
        assertEquals("2.00", p.aliquotaIss)
    }

    @Test
    fun `validacao dos bens com as chaves do servidor`() {
        val e = mutableMapOf<String, FiscalFieldError>()
        validateMovableGoods(
            "bensMoveis",
            listOf(
                FiscalMovableGoodDraft(ncm = "8474", descricao = "", quantidade = "0"),
                FiscalMovableGoodDraft(ncm = "84743100", descricao = "x".repeat(151), quantidade = ""),
            ),
            required = true,
            out = e,
        )
        assertEquals(FiscalFieldError.Issue(FiscalIssue.NCM_INVALIDO), e["bensMoveis[0].ncm"])
        assertEquals(FiscalFieldError.Issue(FiscalIssue.OBRIGATORIO), e["bensMoveis[0].descricao"])
        assertEquals(FiscalFieldError.Issue(FiscalIssue.QUANTIDADE_INVALIDA), e["bensMoveis[0].quantidade"])
        assertEquals(FiscalFieldError.Issue(FiscalIssue.DESCRICAO_LONGA), e["bensMoveis[1].descricao"])
        assertNull(e["bensMoveis[1].quantidade"])
        val vazio = mutableMapOf<String, FiscalFieldError>()
        validateMovableGoods("bensMoveis", listOf(FiscalMovableGoodDraft()), required = true, out = vazio)
        assertEquals(FiscalFieldError.Issue(FiscalIssue.BENS_OBRIGATORIOS), vazio["bensMoveis"])
        val opcional = mutableMapOf<String, FiscalFieldError>()
        validateMovableGoods("padroes.bensMoveis", emptyList(), required = false, out = opcional)
        assertTrue(opcional.isEmpty())
    }

    private val emissorLocacao = FiscalEmissor(
        ref = "u1",
        padroes = FiscalPadroes(
            codigoTributacaoNacional = "990401", nbs = "111019000", descricaoServico = "Locação de equipamentos",
            tributacaoIss = null, bensMoveis = listOf(NfseBemMovel("84743100", "Betoneira 400 L", 2)),
        ),
    )

    @Test
    fun `nota da locacao abre com os bens do padrao e sai sem ISS`() {
        val d = initialInvoiceDraft(emissorLocacao, null, today = "2026-12-17")
            .copy(tomadorDocumento = cpf, tomadorNome = "Mariana Costa", valorServico = "350")
        assertEquals(listOf(bem), d.bensMoveis)
        assertEquals("111019000", d.nbs)
        assertTrue(validateInvoiceDraft(d.copy(aliquotaIss = "999")).isEmpty(), "alíquota não é conferida no 99.xx")
        val body = toInvoiceBody(d.copy(aliquotaIss = "3", issRetido = true))
        assertNull(body.valores.iss)
        assertEquals(listOf(NfseBemMovel("84743100", "Betoneira 400 L", 2)), body.bensMoveis)
        val sent = FiscalApi.json.encodeToString(NfsePedido.serializer(), body)
        assertFalse("\"iss\"" in sent, sent)
        val obj = FiscalApi.json.parseToJsonElement(sent).jsonObject
        assertEquals(2, obj["bensMoveis"]!!.jsonArray[0].jsonObject["quantidade"]!!.jsonPrimitive.int)
        assertEquals("111019000", (obj["servico"] as JsonObject)["nbs"]!!.jsonPrimitive.content)
    }

    @Test
    fun `nota da locacao sem bens nem NBS marca os campos`() {
        val e = FiscalEmissor("u1", padroes = FiscalPadroes(codigoTributacaoNacional = "990401"))
        val d = initialInvoiceDraft(e, null, today = "2026-12-17").copy(tomadorDocumento = cpf, tomadorNome = "Mariana", descricao = "Locação", valorServico = "10")
        val errs = validateInvoiceDraft(d)
        assertEquals(FiscalFieldError.Issue(FiscalIssue.BENS_OBRIGATORIOS), errs["bensMoveis"])
        assertEquals(FiscalFieldError.Issue(FiscalIssue.OBRIGATORIO), errs["servico.nbs"])
    }

    @Test
    fun `servico sugerido entra so quando o emissor nao tem servico padrao`() {
        val sug = FiscalSuggestedService.rentalOfMovableGoods()
        assertEquals(FISCAL_CODIGO_LOCACAO_BENS_MOVEIS, sug.codigoTributacaoNacional)
        val semPadrao = initialInvoiceDraft(FiscalEmissor("u1"), null, today = "2026-12-17", suggestedService = sug)
        assertEquals("990401", semPadrao.codigoTributacaoNacional)
        assertEquals("111019000", semPadrao.nbs)
        assertEquals("Locação de equipamentos", semPadrao.descricao)
        val comPadrao = initialInvoiceDraft(FiscalEmissor("u1", padroes = FiscalPadroes(codigoTributacaoNacional = "010101")), null, today = "2026-12-17", suggestedService = sug)
        assertEquals("010101", comPadrao.codigoTributacaoNacional)
        assertEquals("", comPadrao.nbs)
    }

    @Test
    fun `cartao do servico sugerido no cadastro`() {
        val sug = FiscalSuggestedService.rentalOfMovableGoods(nbs = "111013000", nbsDescricao = "Construção")
        val d = empresa(FiscalDefaultsDraft(codigoTributacaoNacional = "010101", descricaoServico = "Aluguel"))
        assertTrue(shouldOfferSuggestedService(d, sug))
        assertFalse(shouldOfferSuggestedService(d, null))
        val applied = d.withSuggestedService(sug)
        assertEquals("990401", applied.padroes.codigoTributacaoNacional)
        assertEquals("111013000", applied.padroes.nbs)
        assertEquals("Construção", applied.padroes.descricaoNbs)
        assertEquals("Aluguel", applied.padroes.descricaoServico, "descrição já preenchida fica")
        assertFalse(shouldOfferSuggestedService(applied, sug))
    }

    @Test
    fun `volta do cadastro preenche so o que esta em branco`() {
        val digitado = FiscalInvoiceDraft(competencia = "2026-12-17", descricao = "Betoneira para a obra", tomadorNome = "Mariana")
        val d = digitado.withEmitterDefaults(emissorLocacao, includeFlags = false)
        assertEquals("Betoneira para a obra", d.descricao)
        assertEquals("Mariana", d.tomadorNome)
        assertEquals("990401", d.codigoTributacaoNacional)
        assertEquals(listOf(bem), d.bensMoveis)
    }

    @Test
    fun `pendencias novas caem na etapa do servico`() {
        assertEquals(FiscalSetupStep.SERVICO, setupStepOf(FiscalErrorCodes.BENS_MOVEIS_PADRAO_AUSENTES, "padroes.bensMoveis"))
        assertEquals(FiscalSetupStep.SERVICO, setupStepOf(FiscalErrorCodes.BENS_MOVEIS_PADRAO_AUSENTES, null))
        assertEquals(FiscalSetupStep.SERVICO, setupStepOf(FiscalErrorCodes.NBS_PADRAO_AUSENTE, null))
    }

    @Test
    fun `erros novos do contrato`() {
        val susp = fiscalErrorOf(DomainResult.Error(422, "x", serverCode = "EMISSOR_SUSPENSO", serverMessage = "suspensa", details = mapOf("x" to "y")))
        assertEquals(FiscalErrorKind.FORBIDDEN, susp.kind)
        assertTrue(susp.fields.isEmpty(), "não é erro de campo")
        assertEquals(FiscalErrorKind.FORBIDDEN, fiscalErrorOf(DomainResult.Error(422, "x", serverCode = "FISCAL_AMBIENTE_NAO_LIBERADO")).kind)
        assertEquals(FiscalErrorKind.RATE_LIMIT, fiscalErrorOf(DomainResult.Error(429, "x", serverCode = "LIMITE_DO_INTEGRADOR")).kind)
    }
}
