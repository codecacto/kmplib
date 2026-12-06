package br.com.codecacto.kmplib.account

import br.com.codecacto.kmplib.sync.rest.DomainApiClient
import br.com.codecacto.kmplib.sync.rest.DomainTokenProvider
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 2.391.0 — código por e-mail em ação destrutiva + "Começar do zero" com lixeira. */
class SensitiveCodeAndDataResetTest {

    private data class Chamada(val method: HttpMethod, val path: String, val body: String?)

    private fun api(chamadas: MutableList<Chamada>, responder: (HttpMethod, String) -> Pair<HttpStatusCode, String>): DomainApiClient {
        val engine = MockEngine { req ->
            chamadas += Chamada(req.method, req.url.encodedPath, (req.body as? TextContent)?.text)
            val (status, body) = responder(req.method, req.url.encodedPath)
            respond(body, status, headersOf("Content-Type", "application/json"))
        }
        return DomainApiClient(HttpClient(engine), DomainTokenProvider { "tok" }, "https://api.example.com")
    }

    private fun erro(code: String, extra: String = ""): String =
        """{"code":"$code","message":"recusado","details":{$extra}}"""

    // ------------------------------------------------------------------------ puro

    @Test
    fun sanitiza_soAlgarismos_ate6() {
        assertEquals("123456", sanitizeSensitiveCode("Seu código: 123 456"))
        assertEquals("123456", sanitizeSensitiveCode("1234567"))
        assertEquals("", sanitizeSensitiveCode("abc"))
    }

    @Test
    fun tipoDeErro_peloCodigoDoServidor() {
        assertEquals(SensitiveCodeErrorKind.INVALID, SensitiveCodeErrorKind.fromServerCode("EMAIL_CODE_INVALID"))
        assertEquals(SensitiveCodeErrorKind.EMAIL_REQUIRED, SensitiveCodeErrorKind.fromServerCode("EMAIL_REQUIRED"))
        assertNull(SensitiveCodeErrorKind.fromServerCode("CONFIRMATION_REQUIRED"))
        assertTrue(SensitiveCodeErrorKind.LOCKED.isFieldError && SensitiveCodeErrorKind.LOCKED.needsNewCode)
        assertFalse(SensitiveCodeErrorKind.INVALID.needsNewCode)
        assertFalse(SensitiveCodeErrorKind.RATE_LIMITED.isFieldError)
        val e = AccountDeletionRequestException(400, "x", serverCode = "EMAIL_CODE_EXPIRED")
        assertEquals(SensitiveCodeErrorKind.EXPIRED, e.sensitiveCodeErrorKind())
        assertNull(IllegalStateException().sensitiveCodeErrorKind())
    }

    @Test
    fun corpos_doContrato() {
        assertEquals("""{"acao":"ZERAR_DADOS"}""", sensitiveCodeRequestBody(SensitiveAction.RESET_DATA))
        assertEquals("/app/v1/me/data/sensitive-code", sensitiveCodePath("/app/v1/me/data/"))
        assertEquals(
            """{"confirmacao":"EXCLUIR","codigo":"123456"}""",
            accountDeletionConfirmationBody("confirmacao", " EXCLUIR ", "123 456"),
        )
        assertEquals("""{"confirmacao":"EXCLUIR"}""", accountDeletionConfirmationBody("confirmacao", "EXCLUIR", null))
        assertEquals(
            """{"escopo":"TUDO","confirmacao":"zerar","codigo":"000111"}""",
            dataResetRequestBody(DataResetScope.ALL, " zerar ", "000111"),
        )
    }

    @Test
    fun contagemDoReenvio() {
        val s = SensitiveCodeState(sent = SensitiveCodeSent("a"), resendAvailableAtMillis = 10_000)
        assertEquals(60, SensitiveCodeState(resendAvailableAtMillis = 60_000).resendSecondsLeft(0))
        assertEquals(1, s.resendSecondsLeft(9_500))
        assertEquals(0, s.resendSecondsLeft(10_000))
        assertFalse(s.canRequest(9_999))
        assertTrue(s.canRequest(10_000))
    }

    @Test
    fun lixeira_situacaoEParse() {
        val lista = parseDataResetRecords(
            """{"itens":[{"id":"r1","escopo":"MOVIMENTO","feitoPor":"Ana","feitoEm":"2026-12-06T10:00:00Z","restauravelAte":"2027-01-05T10:00:00Z","restauradoEm":null},{"escopo":"TUDO"}]}""",
        )!!
        assertEquals(1, lista.size)
        val r = lista.single()
        assertEquals(DataResetScope.MOVEMENT, r.scope)
        assertEquals("Ana", r.doneBy)
        val ate = parseIsoMillis("2027-01-05T10:00:00Z")!!
        assertEquals(DataResetRecordStatus.RESTORABLE, r.statusAt(ate - 1))
        assertEquals(DataResetRecordStatus.EXPIRED, r.statusAt(ate))
        assertEquals(DataResetRecordStatus.RESTORED, r.copy(restoredAt = "2026-12-07T00:00:00Z").statusAt(0))
        assertEquals(DataResetRecordStatus.EXPIRED, r.copy(restorableUntil = "lixo").statusAt(0))
        assertEquals(2, parseDataResetRecords("""[{"id":"a"},{"id":"b"}]""")!!.size)
        assertNull(parseDataResetRecords("<html/>"))
        assertEquals("a%2Fb", encodePathSegment("a/b"))
    }

    // ------------------------------------------------------------------------ controller do código

    private class FakeCodes(var resposta: Result<SensitiveCodeSent>) : SensitiveCodeRepository {
        val pedidos = mutableListOf<SensitiveAction>()
        override suspend fun requestCode(action: SensitiveAction): Result<SensitiveCodeSent> {
            pedidos += action
            return resposta
        }
    }

    private fun TestScope.controller(codes: FakeCodes, relogio: () -> Long) =
        SensitiveCodeController(codes, SensitiveAction.DELETE_ACCOUNT, this, relogio)

    @Test
    fun controller_pedeDigitaEMarcaErroNoCampo() = runTest {
        var agora = 1_000L
        val codes = FakeCodes(Result.success(SensitiveCodeSent("lo***@gmail.com", 600, 60)))
        val c = controller(codes) { agora }
        c.request()
        advanceUntilIdle()
        assertEquals("lo***@gmail.com", c.state.value.sent?.sentTo)
        assertEquals(61_000, c.state.value.resendAvailableAtMillis)
        assertNull(c.request(), "dentro da contagem não pede de novo")

        c.updateCode("12a3456789")
        assertEquals("123456", c.state.value.code)
        assertTrue(c.state.value.canSubmit)

        assertTrue(c.handleFailure(AccountDeletionRequestException(400, "x", serverCode = "EMAIL_CODE_INVALID")))
        assertEquals(SensitiveCodeErrorKind.INVALID, c.state.value.codeError)
        c.updateCode("654321")
        assertNull(c.state.value.codeError, "digitar limpa o 'incorreto'")

        assertTrue(c.handleFailure(DataResetException(400, "x", serverCode = "EMAIL_CODE_LOCKED")))
        assertFalse(c.state.value.canSubmit)
        c.updateCode("111111")
        assertEquals(SensitiveCodeErrorKind.LOCKED, c.state.value.codeError, "esgotado só sai com código novo")

        agora = 61_000
        c.request()
        advanceUntilIdle()
        assertEquals(2, codes.pedidos.size)
        assertEquals("", c.state.value.code)
        assertNull(c.state.value.codeError)

        assertFalse(c.handleFailure(IllegalStateException("rede")))
    }

    @Test
    fun controller_limiteEContaSemEmail() = runTest {
        val codes = FakeCodes(
            Result.failure(SensitiveCodeException(429, "x", SensitiveCodeErrorKind.RATE_LIMITED, retryAfterSeconds = 30)),
        )
        val c = controller(codes) { 0L }
        c.request()
        advanceUntilIdle()
        assertEquals(SensitiveCodeErrorKind.RATE_LIMITED, c.state.value.requestError?.kind)
        assertEquals(30, c.state.value.resendSecondsLeft(0))
        assertNull(c.state.value.sent)
    }

    @Test
    fun rest_pedeCodigo_e_lerErros() = runTest {
        val chamadas = mutableListOf<Chamada>()
        val ok = RestSensitiveCodeRepository(api(chamadas) { _, _ ->
            HttpStatusCode.Accepted to """{"enviadoPara":"lo***@gmail.com","expiraEmSegundos":600,"reenviarEmSegundos":60}"""
        }, "/app/v1/me/data")
        assertEquals("lo***@gmail.com", ok.requestCode(SensitiveAction.DELETE_ACCOUNT).getOrThrow().sentTo)
        assertEquals("/app/v1/me/data/sensitive-code", chamadas.single().path)
        assertEquals("""{"acao":"EXCLUIR_CONTA"}""", chamadas.single().body)

        val limite = RestSensitiveCodeRepository(api(mutableListOf()) { _, _ ->
            HttpStatusCode.TooManyRequests to erro("EMAIL_CODE_RATE_LIMITED", "\"reenviarEmSegundos\":42")
        })
        val e = assertIs<SensitiveCodeException>(limite.requestCode(SensitiveAction.RESET_DATA).exceptionOrNull())
        assertEquals(SensitiveCodeErrorKind.RATE_LIMITED, e.kind)
        assertEquals(42, e.retryAfterSeconds)

        val semEmail = RestSensitiveCodeRepository(api(mutableListOf()) { _, _ -> HttpStatusCode.Conflict to erro("EMAIL_REQUIRED") })
        assertEquals(
            SensitiveCodeErrorKind.EMAIL_REQUIRED,
            (semEmail.requestCode(SensitiveAction.RESET_DATA).exceptionOrNull() as SensitiveCodeException).kind,
        )
    }

    @Test
    fun rest_exclusaoComCodigo_noCorpo() = runTest {
        val chamadas = mutableListOf<Chamada>()
        val repo = RestAccountDeletionRepository(
            api(chamadas) { _, _ -> HttpStatusCode.Accepted to "" },
            AccountDeletionPaths.forMe("/app/v1/me/data"),
            AccountDeletionState(),
        )
        assertTrue(repo.requestDeletion("EXCLUIR", "123456").getOrThrow().pending)
        assertEquals("""{"confirmacao":"EXCLUIR","codigo":"123456"}""", chamadas.single().body)

        val recusa = RestAccountDeletionRepository(
            api(mutableListOf()) { _, _ -> HttpStatusCode.BadRequest to erro("EMAIL_CODE_INVALID") },
            state = AccountDeletionState(),
        ).requestDeletion("EXCLUIR", "000000").exceptionOrNull()!!
        assertEquals(SensitiveCodeErrorKind.INVALID, recusa.sensitiveCodeErrorKind())
    }

    // ------------------------------------------------------------------------ zerar

    private class FakeReset(var resposta: Result<DataResetResult>) : DataResetRepository {
        val zerados = mutableListOf<Triple<DataResetScope, String, String>>()
        var lista: Result<List<DataResetRecord>> = Result.success(emptyList())
        val restaurados = mutableListOf<String>()
        var restauracao: Result<Unit> = Result.success(Unit)
        override suspend fun reset(scope: DataResetScope, confirmation: String, code: String): Result<DataResetResult> {
            zerados += Triple(scope, confirmation, code)
            return resposta
        }
        override suspend fun list(): Result<List<DataResetRecord>> = lista
        override suspend fun restore(id: String): Result<Unit> {
            restaurados += id
            return restauracao
        }
    }

    private val feito = DataResetResult("r1", "MOVIMENTO", "2026-12-06T10:00:00Z", "2027-01-05T10:00:00Z")

    @Test
    fun fluxo_escolhePalavraCodigoEConfirma() = runTest {
        val codes = FakeCodes(Result.success(SensitiveCodeSent("a***@b.com")))
        val repo = FakeReset(Result.success(feito))
        val flow = DataResetFlow(repo, SensitiveCodeController(codes, SensitiveAction.RESET_DATA, this) { 0L }, this)

        flow.next()
        assertEquals(DataResetStep.CHOOSE, flow.state.value.step, "sem escolha não avança")
        flow.select(DataResetScope.MOVEMENT)
        flow.next()
        assertEquals(DataResetStep.CONFIRM_WORD, flow.state.value.step)
        flow.updateTyped("zera")
        flow.next()
        assertEquals(DataResetStep.CONFIRM_WORD, flow.state.value.step, "palavra errada não avança")
        flow.updateTyped(" zerar ")
        flow.next()
        advanceUntilIdle()
        assertEquals(DataResetStep.CODE, flow.state.value.step)
        assertEquals(listOf(SensitiveAction.RESET_DATA), codes.pedidos)

        assertNull(flow.submit(), "código incompleto não envia")
        flow.code.updateCode("123456")
        flow.submit()
        flow.submit()
        advanceUntilIdle()
        assertEquals(1, repo.zerados.size, "duplo toque = um envio")
        assertEquals(Triple(DataResetScope.MOVEMENT, " zerar ", "123456"), repo.zerados.single())
        assertEquals(feito, flow.state.value.result)

        flow.back()
        flow.back()
        flow.next()
        advanceUntilIdle()
        assertEquals(1, codes.pedidos.size, "voltar e avançar não pede outro código")
    }

    @Test
    fun fluxo_recusas() = runTest {
        val codes = FakeCodes(Result.success(SensitiveCodeSent("a")))
        val repo = FakeReset(Result.failure(DataResetException(400, "x", serverCode = "EMAIL_CODE_EXPIRED")))
        val flow = DataResetFlow(repo, SensitiveCodeController(codes, SensitiveAction.RESET_DATA, this) { 0L }, this)
        flow.select(DataResetScope.ALL); flow.next(); flow.updateTyped("ZERAR"); flow.next(); advanceUntilIdle()
        flow.code.updateCode("123456")
        flow.submit(); advanceUntilIdle()
        assertEquals(SensitiveCodeErrorKind.EXPIRED, flow.code.state.value.codeError)
        assertNull(flow.state.value.errorMessage)

        repo.resposta = Result.failure(DataResetException(400, "x", serverCode = "CONFIRMATION_REQUIRED"))
        flow.code.handleFailure(IllegalStateException()) // nada
        flow.reset()
        flow.select(DataResetScope.ALL); flow.next(); flow.updateTyped("ZERAR"); flow.next(); advanceUntilIdle()
        flow.code.updateCode("123456")
        flow.submit(); advanceUntilIdle()
        assertEquals(DataResetStep.CONFIRM_WORD, flow.state.value.step)
        assertTrue(flow.state.value.wordRejected)

        repo.resposta = Result.failure(DataResetException(403, "local", serverMessage = "Só o administrador pode zerar."))
        flow.next(); advanceUntilIdle()
        flow.submit(); advanceUntilIdle()
        assertEquals("Só o administrador pode zerar.", flow.state.value.errorMessage)
    }

    @Test
    fun lixeira_carregaEDesfaz() = runTest {
        val repo = FakeReset(Result.success(feito))
        val registro = DataResetRecord("r1", "TUDO", "Ana", "2026-12-06T10:00:00Z", "2027-01-05T10:00:00Z")
        repo.lista = Result.success(listOf(registro))
        val c = DataResetTrashController(repo, this)
        assertTrue(c.state.value.isLoading)
        c.load(); advanceUntilIdle()
        assertEquals(listOf(registro), c.state.value.items)
        assertFalse(c.state.value.isLoading)

        repo.lista = Result.success(listOf(registro.copy(restoredAt = "2026-12-07T00:00:00Z")))
        c.restore("r1"); advanceUntilIdle()
        assertEquals(listOf("r1"), repo.restaurados)
        assertEquals("r1", c.state.value.restoredId)
        assertEquals("2026-12-07T00:00:00Z", c.state.value.items.single().restoredAt)

        repo.restauracao = Result.failure(DataResetException(409, "local", serverMessage = "Já foi desfeito."))
        c.consumeMessages()
        c.restore("r1"); advanceUntilIdle()
        assertEquals("Já foi desfeito.", c.state.value.restoreError)

        repo.lista = Result.failure(DataResetException(-1, "Sem conexão"))
        c.load(byUser = true); advanceUntilIdle()
        assertNull(c.state.value.loadError, "com lista à vista, a falha não apaga a lista")
    }

    @Test
    fun rest_zerarListarRestaurar() = runTest {
        val chamadas = mutableListOf<Chamada>()
        val repo = RestDataResetRepository(api(chamadas) { m, p ->
            when {
                m == HttpMethod.Post && p.endsWith("/restaurar") -> HttpStatusCode.OK to "{}"
                m == HttpMethod.Post -> HttpStatusCode.OK to
                    """{"id":"r1","escopo":"MOVIMENTO","feitoEm":"2026-12-06T10:00:00Z","restauravelAte":"2027-01-05T10:00:00Z"}"""
                else -> HttpStatusCode.OK to "[]"
            }
        }, "/rachao/v1/grupos/g1/zerar/")
        assertEquals(feito, repo.reset(DataResetScope.MOVEMENT, "ZERAR", "123456").getOrThrow())
        assertEquals("/rachao/v1/grupos/g1/zerar", chamadas[0].path)
        assertEquals(emptyList(), repo.list().getOrThrow())
        repo.restore("r1").getOrThrow()
        assertEquals("/rachao/v1/grupos/g1/zerar/r1/restaurar", chamadas[2].path)
    }
}
