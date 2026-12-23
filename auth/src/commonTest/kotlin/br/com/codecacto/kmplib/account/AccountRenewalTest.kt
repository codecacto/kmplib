package br.com.codecacto.kmplib.account

import br.com.codecacto.kmplib.sync.rest.DomainApiClient
import br.com.codecacto.kmplib.sync.rest.DomainTokenProvider
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A renovação da assinatura na exclusão da conta: contrato, o que se oferece, cancelar e reler, e o portão. */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountRenewalTest {

    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private val cartao = AccountRenewal("a", AccountRenewalSituation.RENEWING, store = false, stopsWithAccount = true)
    private val loja = AccountRenewal("l", AccountRenewalSituation.NONE, store = true, stopsWithAccount = true)

    private class Repo(primeira: Result<List<AccountRenewal>>, depois: Result<List<AccountRenewal>>? = null) : AccountRenewalRepository {
        val fila = listOfNotNull(primeira, depois).toMutableList()
        var leituras = 0
        val cancelados = mutableListOf<String?>()
        var resposta: Result<Boolean> = Result.success(true)
        var espera: CompletableDeferred<Unit>? = null

        override suspend fun renewals(): Result<List<AccountRenewal>> {
            leituras++
            return if (fila.size > 1) fila.removeAt(0) else fila.first()
        }

        override suspend fun cancel(renewal: AccountRenewal): Result<Boolean> {
            cancelados += renewal.id
            espera?.await()
            return resposta
        }
    }

    private fun ok(vararg r: AccountRenewal) = Result.success(r.toList())
    private val semRede = Result.failure<List<AccountRenewal>>(AccountRenewalException(-1))
    private fun TestScope.controle(repo: Repo) =
        AccountRenewalController(repo, kotlinx.coroutines.CoroutineScope(UnconfinedTestDispatcher(testScheduler)))

    // ---------------------------------------------------------------- contrato

    @Test
    fun le_oContrato_eONaoReconhecidoViraDesconhecida() {
        val lidas = assertNotNull(
            parseAccountRenewals(
                """{"assinaturas":[
                {"id":"a","situacao":"renovando","naLoja":false,"acessoAte":"2027-01-10T00:00:00Z","paraComAExclusao":true},
                {"id":" ","situacao":"nova_situacao","naLoja":null,"acessoAte":null,"paraComAExclusao":"sim"},
                {"situacao":"parando"},{"situacao":"parada"},{"situacao":"sem_renovacao","naLoja":true}]}""",
            ),
        )
        assertEquals(AccountRenewal("a", AccountRenewalSituation.RENEWING, false, "2027-01-10T00:00:00Z", true), lidas[0])
        assertEquals(AccountRenewal(null, AccountRenewalSituation.UNKNOWN, null, null, null), lidas[1])
        assertEquals(
            listOf(AccountRenewalSituation.STOPPING, AccountRenewalSituation.STOPPED, AccountRenewalSituation.NONE),
            lidas.drop(2).map { it.situation },
        )
        assertNull(parseAccountRenewals("{}"))
        assertNull(parseAccountRenewals("<html>"))
    }

    @Test
    fun soOfereceCancelar_aDoCartaoQueSaiComAConta_eIdentificada() {
        fun tipos(vararg r: AccountRenewal) = accountRenewalKindsOf(r.toList())
        assertEquals(listOf(AccountRenewalKind.CANCEL), tipos(cartao))
        assertEquals(listOf(AccountRenewalKind.CANCEL), tipos(cartao.copy(id = null)), "uma só: o servidor cancela a da sessão")
        assertEquals(listOf(AccountRenewalKind.KEPT), tipos(cartao.copy(stopsWithAccount = false)))
        assertEquals(listOf(AccountRenewalKind.UNAVAILABLE), tipos(cartao.copy(stopsWithAccount = null)))
        assertEquals(listOf(AccountRenewalKind.STORE), tipos(loja))
        assertEquals(listOf(AccountRenewalKind.CANCEL, AccountRenewalKind.CANCEL), tipos(cartao, cartao.copy(id = "b")))
        assertEquals(
            listOf(AccountRenewalKind.UNAVAILABLE, AccountRenewalKind.UNAVAILABLE),
            tipos(cartao.copy(id = null), cartao.copy(id = null)),
            "várias sem id: cancelar poderia atingir outra",
        )
        assertEquals(listOf(AccountRenewalKind.UNAVAILABLE, AccountRenewalKind.UNAVAILABLE), tipos(cartao, cartao))
    }

    // ---------------------------------------------------------------- repositório

    private fun rest(status: HttpStatusCode, body: String, pedidos: MutableList<Pair<String, String?>> = mutableListOf()) =
        RestAccountRenewalRepository(
            DomainApiClient(
                HttpClient(
                    MockEngine { req ->
                        pedidos += "${req.method.value} ${req.url.encodedPath}" to (req.body as? TextContent)?.text
                        respond(body, status, headersOf("Content-Type", "application/json"))
                    },
                ),
                DomainTokenProvider { "tok" },
                "https://api.example.com",
            ),
        )

    @Test
    fun semARota_nadaMuda_eOutraFalhaNaoViraNaoHa() = runTest {
        for (s in listOf(HttpStatusCode.NotFound, HttpStatusCode.MethodNotAllowed, HttpStatusCode.NotImplemented)) {
            assertEquals(emptyList(), rest(s, "{}").renewals().getOrThrow(), "$s")
        }
        for (s in listOf(HttpStatusCode.Forbidden, HttpStatusCode.InternalServerError)) {
            assertTrue(rest(s, "{}").renewals().isFailure, "$s")
        }
        assertTrue(rest(HttpStatusCode.OK, "{}").renewals().isFailure, "corpo fora do contrato")
    }

    @Test
    fun cancela_aEscolhida_eLeOResultado() = runTest {
        val pedidos = mutableListOf<Pair<String, String?>>()
        assertEquals(true, rest(HttpStatusCode.OK, """{"canceled":true}""", pedidos).cancel(cartao).getOrThrow())
        assertEquals("POST /v1/subscription/cancel" to """{"assinatura":"a"}""", pedidos.single())
        assertEquals(false, rest(HttpStatusCode.OK, """{"canceled":false}""", pedidos).cancel(cartao.copy(id = null)).getOrThrow())
        assertEquals("{}", pedidos.last().second)
        assertTrue(rest(HttpStatusCode.OK, "").cancel(cartao).isFailure, "sem resposta legível não se diz que cancelou")
        val e = rest(HttpStatusCode.Conflict, """{"code":"SUBSCRIPTION_KEPT_BY_OTHER_OWNER","message":"x"}""").cancel(cartao).exceptionOrNull()
        assertTrue((e as AccountRenewalException).isKeptByOther)
        assertEquals(409, e.httpCode)
    }

    // ---------------------------------------------------------------- cancelar e reler

    @Test
    fun perguntaAntes_cancelaUmaVez_eRele() = runTest {
        val repo = Repo(ok(cartao), ok(cartao.copy(situation = AccountRenewalSituation.STOPPED))).apply { espera = CompletableDeferred() }
        val c = controle(repo)
        c.load()
        c.load()
        assertEquals(1, repo.leituras, "não consulta duas vezes")
        c.confirmCancel()
        assertEquals(emptyList(), repo.cancelados, "sem a pergunta aberta, nada se cancela")
        c.askCancel("a")
        c.dismissCancel()
        c.confirmCancel()
        assertEquals(emptyList(), repo.cancelados, "voltar da pergunta não cancela")
        c.askCancel("a")
        c.confirmCancel()
        c.confirmCancel()
        c.retry()
        assertTrue(c.state.value.isCanceling)
        repo.espera!!.complete(Unit)
        assertEquals(listOf<String?>("a"), repo.cancelados, "duplo toque cancela uma vez")
        assertFalse(c.state.value.isCanceling)
        assertEquals(2, repo.leituras)
        assertEquals(AccountRenewalStatusLine.STOPPED, accountRenewalRowsOf(c.state.value).single().status)
    }

    @Test
    fun aceitou_masARenovacaoSegueLigada_naoDizQueParou() = runTest {
        val c = controle(Repo(ok(cartao)))
        c.load(); c.askCancel("a"); c.confirmCancel()
        val linha = accountRenewalRowsOf(c.state.value).single()
        assertEquals(AccountRenewalStatusLine.NOT_CONFIRMED, linha.status)
        assertFalse(linha.offersCancel)
        c.retry()
        assertTrue(accountRenewalRowsOf(c.state.value).single().offersCancel, "consultar de novo devolve o botão")
    }

    @Test
    fun releituraSemElaOuQueFalhou_mantemOQueOServidorConfirmou() = runTest {
        for (depois in listOf(ok(), semRede)) {
            val c = controle(Repo(ok(cartao), depois))
            c.load(); c.askCancel("a"); c.confirmCancel()
            assertEquals(AccountRenewalStatusLine.STOPPED, accountRenewalRowsOf(c.state.value).single().status)
        }
        val c = controle(Repo(ok(cartao), ok()).apply { resposta = Result.success(false) })
        c.load(); c.askCancel("a"); c.confirmCancel()
        assertEquals(AccountRenewalStatusLine.NOTHING_TO_CANCEL, accountRenewalRowsOf(c.state.value).single().status)
    }

    @Test
    fun falhou_dizNoLugar_eDeixaTentarDeNovo() = runTest {
        // Era -1 (sem conexão) até a revisão de segurança de 23/dez: queda não prova que falhou, e virou o caso abaixo.
        val repo = Repo(ok(cartao)).apply { resposta = Result.failure(AccountRenewalException(403)) }
        val c = controle(repo)
        c.load(); c.askCancel("a"); c.confirmCancel()
        assertEquals(AccountRenewalCancelError.FAILED, accountRenewalRowsOf(c.state.value).single().error)
        assertEquals("a", c.state.value.confirmingKey)
        repo.resposta = Result.success(true)
        c.confirmCancel()
        assertEquals(2, repo.cancelados.size)
        assertNull(c.state.value.failure)
    }

    private val inconclusivas = listOf(-1, 200, 408, 500, 503).map { AccountRenewalException(it) } + IllegalStateException("x")

    @Test
    fun caiuDepoisDoEnvio_consultaDeNovo_eOServidorDizQueParou() = runTest {
        for (e in inconclusivas) {
            for ((lida, esperado) in listOf(
                ok(cartao.copy(situation = AccountRenewalSituation.STOPPED)) to AccountRenewalStatusLine.STOPPED,
                ok(cartao.copy(situation = AccountRenewalSituation.STOPPING)) to AccountRenewalStatusLine.STOPPING,
                ok() to AccountRenewalStatusLine.NOTHING_TO_CANCEL,
            )) {
                val repo = Repo(ok(cartao), lida).apply { resposta = Result.failure(e) }
                val c = controle(repo)
                c.load(); c.askCancel("a"); c.confirmCancel()
                assertEquals(2, repo.leituras, "$e")
                val linha = accountRenewalRowsOf(c.state.value).single()
                assertEquals(esperado, linha.status, "$e")
                assertNull(linha.error, "$e: cancelou, não se diz que falhou")
                assertFalse(linha.offersCancel)
                assertNull(c.state.value.confirmingKey)
            }
        }
    }

    @Test
    fun caiuDepoisDoEnvio_eNaoDeuParaConfirmar_naoAfirmaNada() = runTest {
        for (e in inconclusivas) {
            for (depois in listOf(ok(cartao), ok(cartao.copy(situation = AccountRenewalSituation.UNKNOWN)), semRede)) {
                val repo = Repo(ok(cartao), depois).apply { resposta = Result.failure(e) }
                val c = controle(repo)
                c.load(); c.askCancel("a"); c.confirmCancel()
                val linha = accountRenewalRowsOf(c.state.value).single()
                assertEquals(AccountRenewalCancelError.UNCONFIRMED, linha.error, "$e")
                assertTrue(linha.offersRetry)
                assertFalse(linha.status == AccountRenewalStatusLine.STOPPED)
                assertFalse(c.state.value.isCanceling, "não fica presa")
                c.retry()
                assertNull(c.state.value.failure)
                assertEquals(3, repo.leituras)
            }
        }
        val repo = Repo(ok(cartao)).apply { resposta = Result.failure(AccountRenewalException(-1)) }
        val c = controle(repo)
        c.load(); c.askCancel("a"); c.confirmCancel()
        repo.resposta = Result.success(true)
        c.confirmCancel()
        assertEquals(2, repo.cancelados.size, "ainda renovando: a pessoa pode cancelar de novo")
    }

    @Test
    fun desconhecida_naoAfirmaCobranca_nemQueParaNemQueContinua() {
        for (para in listOf(true, false, null)) {
            for (antes in listOf(true, false)) {
                val r = AccountRenewal("a", AccountRenewalSituation.UNKNOWN, store = null, stopsWithAccount = para)
                val linha = accountRenewalRowsOf(AccountRenewalState(renewals = listOf(r)), beforeRequest = antes).single()
                assertEquals(AccountRenewalStatusLine.UNREAD, linha.status, "$para $antes")
                assertFalse(linha.kept)
                assertFalse(linha.unavailable)
                assertTrue(linha.storeMaybe)
                assertTrue(linha.offersRetry)
            }
        }
        val desconhecida = cartao.copy(situation = AccountRenewalSituation.UNKNOWN)
        val cancelada = AccountRenewalState(renewals = listOf(desconhecida), outcomes = mapOf("a" to true))
        assertEquals(AccountRenewalStatusLine.STOPPED, accountRenewalRowsOf(cancelada).single().status, "nunca \"ainda aparece ativa\"")
    }

    @Test
    fun outroDonoFica_dizERele() = runTest {
        val repo = Repo(ok(cartao), ok(cartao.copy(stopsWithAccount = false))).apply {
            resposta = Result.failure(AccountRenewalException(409, AccountRenewalException.KEPT_BY_OTHER_OWNER))
        }
        val c = controle(repo)
        c.load(); c.askCancel("a"); c.confirmCancel()
        val linha = accountRenewalRowsOf(c.state.value).single()
        assertTrue(linha.kept)
        assertFalse(linha.offersCancel)
        assertEquals(AccountRenewalCancelError.KEPT_BY_OTHER, linha.error)
        assertEquals(2, repo.leituras)
    }

    @Test
    fun consultaFalhou_naoOfereceCancelar_eDeixaConsultarDeNovo() = runTest {
        val c = controle(Repo(semRede, ok(cartao)))
        c.load()
        assertTrue(c.state.value.isUnread)
        assertTrue(accountRenewalRowsOf(c.state.value).none { it.offersCancel })
        c.retry()
        assertFalse(c.state.value.isUnread)
        assertTrue(accountRenewalRowsOf(c.state.value).single().offersCancel)
    }

    @Test
    fun duasEmpresas_cancelaSoAEscolhida() = runTest {
        val b = cartao.copy(id = "b")
        val repo = Repo(ok(cartao, b), ok(cartao, b.copy(situation = AccountRenewalSituation.STOPPING)))
        val c = controle(repo)
        c.load(); c.askCancel("b"); c.confirmCancel()
        assertEquals(listOf<String?>("b"), repo.cancelados)
        val (primeira, segunda) = accountRenewalRowsOf(c.state.value)
        assertTrue(primeira.offersCancel)
        assertEquals(AccountRenewalStatusLine.STOPPED, segunda.status)
    }

    @Test
    fun trocouAConta_aRespostaAtrasadaNaoEscreveNada() = runTest {
        val repo = Repo(ok(cartao)).apply { espera = CompletableDeferred() }
        val c = controle(repo)
        c.load(); c.askCancel("a"); c.confirmCancel()
        c.reset()
        repo.espera!!.complete(Unit)
        assertEquals(AccountRenewalState(), c.state.value)
        assertEquals(1, repo.leituras)
    }

    @Test
    fun naLoja_soOAviso_eAntesDoPedidoNaoHaBotaoDeCancelar() {
        val naLoja = accountRenewalRowsOf(AccountRenewalState(renewals = listOf(loja))).single()
        assertTrue(naLoja.store)
        assertFalse(naLoja.offersCancel)
        val antes = accountRenewalRowsOf(AccountRenewalState(renewals = listOf(cartao)), beforeRequest = true).single()
        assertFalse(antes.offersCancel)
        assertEquals(AccountRenewalStatusLine.STOPS_WITH_REQUEST, antes.status)
        assertTrue(accountRenewalRowsOf(AccountRenewalState(renewals = listOf(loja)), beforeRequest = true).single().store)
        assertTrue(
            accountRenewalRowsOf(AccountRenewalState(renewals = listOf(loja.copy(store = false)))).isEmpty(),
            "sem assinatura, a tela fica como era",
        )
    }

    // ---------------------------------------------------------------- portão

    private class Exclusao(private val st: AccountDeletionState) : AccountDeletionRepository {
        var restauracoes = 0
        override suspend fun requestDeletion(confirmation: String?) = Result.success(AccountDeletionStatus(pending = true))
        override suspend fun deletionStatus() = Result.success(AccountDeletionStatus(pending = true)).onSuccess { st.report(it) }
        override suspend fun restore(): Result<AccountDeletionStatus> {
            restauracoes++
            return Result.success(AccountDeletionStatus.NotPending).onSuccess { st.clear() }
        }
    }

    @Test
    fun portao_desligadoPorPadrao_eSoConsultaComExclusaoPedida() = runTest {
        val st = AccountDeletionState()
        assertNull(AccountDeletionGateViewModel(Exclusao(st), st).renewalController)

        val repo = Repo(ok(cartao))
        val exclusao = Exclusao(st)
        val vm = AccountDeletionGateViewModel(exclusao, st, renewal = repo)
        assertEquals(0, repo.leituras, "conta normal: nem lê a cobrança")
        vm.dispatch(AccountDeletionGateAction.AccountChanged("u1"))
        assertEquals(1, repo.leituras)

        val c = vm.renewalController!!
        repo.espera = CompletableDeferred()
        c.askCancel("a"); c.confirmCancel()
        vm.dispatch(AccountDeletionGateAction.Restore)
        assertEquals(0, exclusao.restauracoes, "restaurar espera o cancelamento em curso")
        repo.espera!!.complete(Unit)
        vm.dispatch(AccountDeletionGateAction.Restore)
        assertEquals(1, exclusao.restauracoes)
        assertEquals(AccountRenewalState(), c.state.value, "saiu da carência: esquece")
    }

    @Test
    fun portao_contaSeguinteNaoHerdaAAssinatura() = runTest {
        val st = AccountDeletionState()
        val repo = Repo(ok(cartao), ok(loja))
        val vm = AccountDeletionGateViewModel(Exclusao(st), st, renewal = repo)
        vm.dispatch(AccountDeletionGateAction.AccountChanged("u1"))
        vm.dispatch(AccountDeletionGateAction.AccountChanged("u2"))
        assertEquals(listOf(loja), vm.renewalController!!.state.value.renewals)
        vm.dispatch(AccountDeletionGateAction.AccountChanged(null))
        assertEquals(AccountRenewalState(), vm.renewalController!!.state.value)
    }
}
