package br.com.codecacto.kmplib.account

import br.com.codecacto.kmplib.core.storage.AccountLocalDataPurger
import br.com.codecacto.kmplib.core.storage.LocalPendingChanges
import br.com.codecacto.kmplib.core.storage.LocalPurgeReport
import br.com.codecacto.kmplib.core.storage.SignOutPendingPolicy
import br.com.codecacto.kmplib.firebase.auth.AuthException
import br.com.codecacto.kmplib.firebase.auth.IAuthRepository
import br.com.codecacto.kmplib.firebase.auth.User
import br.com.codecacto.kmplib.sync.rest.DomainApiClient
import br.com.codecacto.kmplib.sync.rest.DomainTokenProvider
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.content.OutgoingContent
import io.ktor.http.content.TextContent
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AccountDeletionServiceTest {

    private val jsonHeader = headersOf("Content-Type", "application/json")

    /** Fake mínimo — só os membros usados pelo serviço têm comportamento; o resto é inerte. */
    private class FakeAuth(
        private val user: User?,
        private val deleteResult: Result<Unit> = Result.success(Unit),
    ) : IAuthRepository {
        var deleteCalled = false
        override val currentUserSync: User? = user
        override val currentUser: Flow<User?> = flowOf(user)
        override val isLoggedIn: Flow<Boolean> = flowOf(user != null)
        override val isLoggedInSync: Boolean = user != null
        override suspend fun deleteAccount(password: String?): Result<Unit> {
            deleteCalled = true
            return deleteResult
        }
        override suspend fun signInWithEmail(email: String, password: String): Result<User> = Result.failure(NotImplementedError())
        override suspend fun signInWithGoogle(idToken: String, accessToken: String?): Result<User> = Result.failure(NotImplementedError())
        override suspend fun signInWithApple(idToken: String, nonce: String): Result<User> = Result.failure(NotImplementedError())
        override suspend fun signUpWithEmail(email: String, password: String, displayName: String?): Result<User> = Result.failure(NotImplementedError())
        override suspend fun sendPasswordResetEmail(email: String): Result<Unit> = Result.success(Unit)
        override suspend fun updateProfile(displayName: String?, photoUrl: String?): Result<Unit> = Result.success(Unit)
        override suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> = Result.success(Unit)
        var signOutCalled = false
        override suspend fun signOut() { signOutCalled = true }
        override suspend fun sendEmailVerification(): Result<Unit> = Result.success(Unit)
        override suspend fun getIdToken(forceRefresh: Boolean): Result<String> = Result.success("tok")
    }

    private fun api(responder: (method: HttpMethod, path: String) -> Pair<HttpStatusCode, String>): DomainApiClient {
        val engine = MockEngine { req ->
            val (status, body) = responder(req.method, req.url.encodedPath)
            respond(content = body, status = status, headers = jsonHeader)
        }
        val provider = DomainTokenProvider { _ -> "tok" }
        return DomainApiClient(HttpClient(engine), provider, "https://api.example.com")
    }

    private val user = User(id = "uid-1", email = "u@x.com")

    @Test
    fun `sem usuario autenticado falha sem chamar backend`() = runTest {
        var called = false
        val service = AccountDeletionService(
            api = api { _, _ -> called = true; HttpStatusCode.OK to "" },
            auth = FakeAuth(user = null),
        )
        val r = service.deleteAccountAndData()
        assertTrue(r.isFailure)
        assertTrue(r.exceptionOrNull() is AuthException.NotAuthenticated)
        assertTrue(!called)
    }

    @Test
    fun `wipe que pede reautenticacao devolve o erro tipado e nao desloga`() = runTest {
        val auth = FakeAuth(user = user)
        val service = AccountDeletionService(
            api = api { _, _ ->
                HttpStatusCode.Unauthorized to
                    """{"message":"Confirme sua identidade para continuar.","code":"REAUTH_REQUIRED","details":{"maxAgeSeconds":"300"}}"""
            },
            auth = auth,
            credencialSaiNoWipe = true,
        )
        val e = service.deleteAccountAndData(confirmation = "EXCLUIR").exceptionOrNull()
        val reauth = kotlin.test.assertIs<br.com.codecacto.kmplib.core.network.ReauthRequiredException>(e)
        assertEquals(300L, reauth.maxAgeSeconds)
        assertFalse(auth.signOutCalled, "reautenticação não é logout")
        assertFalse(auth.deleteCalled)
    }

    @Test
    fun `wipe ok e conta excluida retorna Completed`() = runTest {
        val auth = FakeAuth(user = user)
        val service = AccountDeletionService(
            api = api { _, path -> assertEquals("/v1/me/data", path); HttpStatusCode.NoContent to "" },
            auth = auth,
        )
        val r = service.deleteAccountAndData()
        assertEquals(AccountDeletionResult.Completed, r.getOrNull())
        assertTrue(auth.deleteCalled)
    }

    @Test
    fun `falha no wipe aborta sem excluir a conta`() = runTest {
        val auth = FakeAuth(user = user)
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.InternalServerError to "boom" },
            auth = auth,
        )
        val r = service.deleteAccountAndData()
        assertTrue(r.isFailure)
        assertTrue(!auth.deleteCalled)
    }

    @Test
    fun `wipe ok mas re-login recente retorna DataWipedAccountPending`() = runTest {
        val auth = FakeAuth(user = user, deleteResult = Result.failure(AuthException.RequiresRecentLogin))
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = auth,
        )
        val r = service.deleteAccountAndData()
        assertEquals(AccountDeletionResult.DataWipedAccountPending, r.getOrNull())
    }

    @Test
    fun `export devolve corpo do backend`() = runTest {
        val service = AccountDeletionService(
            api = api { _, path -> assertEquals("/v1/me/export", path); HttpStatusCode.OK to """{"tomadores":[]}""" },
            auth = FakeAuth(user = user),
        )
        val r = service.exportData()
        assertEquals("""{"tomadores":[]}""", r.getOrNull())
    }

    /**
     * **own-auth**: a credencial mora na mesma base que o wipe apaga. O `deleteAccount` do
     * `EmailPasswordAuthRepository` responde `UnsupportedOperation` de propósito — e traduzir isso
     * em `DataWipedAccountPending` fazia o app pedir um segundo login para remover um login que já
     * não existe.
     */
    @Test
    fun `own-auth - wipe apaga a credencial encerra a sessao e retorna Completed`() = runTest {
        val auth = FakeAuth(user, deleteResult = Result.failure(AuthException.UnknownError("unsupported")))
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = auth,
            credencialSaiNoWipe = true,
        )

        val r = service.deleteAccountAndData()

        assertEquals(AccountDeletionResult.Completed, r.getOrNull())
        assertTrue(auth.signOutCalled, "a sessão local precisa cair")
        assertFalse(auth.deleteCalled, "não há IdP externo a chamar em own-auth")
    }
    /**
     * Registra a ordem das chamadas: a limpeza local vem DEPOIS de a sessão cair, e tudo — do
     * DELETE à limpeza — dentro da pausa do sync. [escopo] é o titular do espelho, que o app pode
     * trocar no meio (o ouvinte de sessão faz `setAccountScope(null)` no signOut).
     */
    private class Purger(
        private val eventos: MutableList<String>,
        private val falha: Throwable? = null,
        var escopo: String? = "conta-a",
    ) : AccountLocalDataPurger {
        override fun activeAccountId(): String? = escopo
        override suspend fun pendingChanges() = LocalPendingChanges.NONE
        override suspend fun purgeAccount(accountId: String): LocalPurgeReport {
            eventos += "purge:$accountId"
            falha?.let { throw it }
            return LocalPurgeReport()
        }
        override suspend fun purgeOnSignOut(accountId: String, pending: SignOutPendingPolicy) = LocalPurgeReport()
        override suspend fun <T> withSyncPaused(block: suspend () -> T): T {
            eventos += "pausa"
            try {
                return block()
            } finally {
                eventos += "retoma"
            }
        }
    }

    @Test
    fun `wipe ok apaga o dado local da conta depois de encerrar a sessao`() = runTest {
        val eventos = mutableListOf<String>()
        val auth = object : IAuthRepository by FakeAuth(user) {
            override suspend fun signOut() { eventos += "signOut" }
        }
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = auth,
            credencialSaiNoWipe = true,
            localData = Purger(eventos),
        )

        val r = service.deleteAccountAndData()

        assertEquals(AccountDeletionResult.Completed, r.getOrNull())
        assertEquals(listOf("pausa", "signOut", "purge:conta-a", "retoma"), eventos)
    }

    @Test
    fun `wipe falhou - o dado local da conta NAO e apagado`() = runTest {
        val eventos = mutableListOf<String>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.InternalServerError to """{"error":"x"}""" },
            auth = FakeAuth(user),
            localData = Purger(eventos),
        )

        assertTrue(service.deleteAccountAndData().isFailure)
        assertEquals(listOf("pausa", "retoma"), eventos, "a conta continua existindo; a fila offline dela também")
    }

    @Test
    fun `re-login pendente tambem limpa o aparelho - os dados do servidor ja sairam`() = runTest {
        val eventos = mutableListOf<String>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = FakeAuth(user, deleteResult = Result.failure(AuthException.RequiresRecentLogin)),
            localData = Purger(eventos),
        )

        assertEquals(AccountDeletionResult.DataWipedAccountPending, service.deleteAccountAndData().getOrNull())
        assertEquals(listOf("pausa", "purge:conta-a", "retoma"), eventos)
    }

    @Test
    fun `falha na limpeza local nao desfaz o resultado da exclusao`() = runTest {
        val eventos = mutableListOf<String>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = FakeAuth(user),
            credencialSaiNoWipe = true,
            localData = Purger(eventos, falha = IllegalStateException("disco")),
        )

        assertEquals(AccountDeletionResult.Completed, service.deleteAccountAndData().getOrNull())
    }

    /**
     * 2.218.0 — o app que liga o escopo à SESSÃO troca o titular para "sem conta" no signOut. A
     * limpeza lia o escopo depois disso: apagava o bucket vazio e dizia que deu certo.
     */
    @Test
    fun `escopo trocado no signOut - a limpeza apaga a conta capturada ANTES do wipe`() = runTest {
        val eventos = mutableListOf<String>()
        val purger = Purger(eventos)
        val auth = object : IAuthRepository by FakeAuth(user) {
            override suspend fun signOut() {
                eventos += "signOut"
                purger.escopo = null
            }
        }
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = auth,
            credencialSaiNoWipe = true,
            localData = purger,
        )

        service.deleteAccountAndData()

        assertTrue("purge:conta-a" in eventos, "a conta que saiu, não o escopo do instante: $eventos")
    }

    /** 2.218.0 — nenhum ciclo de sync entre o DELETE e a limpeza: tudo dentro da pausa. */
    @Test
    fun `o DELETE no servidor acontece com o sync ja segurado`() = runTest {
        val eventos = mutableListOf<String>()
        val service = AccountDeletionService(
            api = api { method, _ -> eventos += "HTTP ${method.value}"; HttpStatusCode.NoContent to "" },
            auth = object : IAuthRepository by FakeAuth(user) {
                override suspend fun signOut() { eventos += "signOut" }
            },
            credencialSaiNoWipe = true,
            localData = Purger(eventos),
        )

        service.deleteAccountAndData()

        assertEquals(listOf("pausa", "HTTP DELETE", "signOut", "purge:conta-a", "retoma"), eventos)
    }

    @Test
    fun `sair da sessao falha depois do wipe - a limpeza do aparelho roda mesmo assim`() = runTest {
        val eventos = mutableListOf<String>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = object : IAuthRepository by FakeAuth(user) {
                override suspend fun signOut() { error("cofre indisponivel") }
            },
            credencialSaiNoWipe = true,
            localData = Purger(eventos),
        )

        assertEquals(AccountDeletionResult.Completed, service.deleteAccountAndData().getOrNull())
        assertTrue("purge:conta-a" in eventos, "$eventos")
    }

    @Test
    fun `excluir a conta lanca depois do wipe - a limpeza do aparelho roda mesmo assim`() = runTest {
        val eventos = mutableListOf<String>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = object : IAuthRepository by FakeAuth(user) {
                override suspend fun deleteAccount(password: String?): Result<Unit> = error("sdk indisponivel")
            },
            localData = Purger(eventos),
        )

        assertEquals(AccountDeletionResult.DataWipedAccountPending, service.deleteAccountAndData().getOrNull())
        assertTrue("purge:conta-a" in eventos, "$eventos")
    }

    @Test
    fun `excluir a conta que nunca responde - em 30 s fica pendente e o aparelho e limpo`() = runTest {
        val eventos = mutableListOf<String>()
        val chegouAoProvedor = CompletableDeferred<Unit>()
        val fimDoTeste = CompletableDeferred<Result<Unit>>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = object : IAuthRepository by FakeAuth(user) {
                override suspend fun deleteAccount(password: String?): Result<Unit> {
                    chegouAoProvedor.complete(Unit)
                    return fimDoTeste.await()
                }
            },
            localData = Purger(eventos),
        )

        val pedido = async { service.deleteAccountAndData() }
        chegouAoProvedor.await() // a rede do teste responde em tempo real: o prazo só conta daqui
        testScheduler.advanceTimeBy(29_000)
        val dentroDoPrazo = pedido.isCompleted
        testScheduler.advanceTimeBy(5_000)
        testScheduler.runCurrent()
        val depoisDoPrazo = pedido.isCompleted
        fimDoTeste.complete(Result.success(Unit)) // sem isto, reprovar aqui travaria a suíte
        assertFalse(dentroDoPrazo, "ainda dentro do prazo")
        assertTrue(depoisDoPrazo, "presa no provedor de login")
        assertEquals(AccountDeletionResult.DataWipedAccountPending, pedido.await().getOrNull())
        assertTrue("purge:conta-a" in eventos, "$eventos")
    }

    @Test
    fun `provedor de login que ignora o cancelamento tambem nao prende a limpeza`() = runTest {
        val eventos = mutableListOf<String>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = object : IAuthRepository by FakeAuth(user) {
                override suspend fun deleteAccount(password: String?): Result<Unit> =
                    withContext(NonCancellable) { delay(3_600_000); Result.success(Unit) }
            },
            localData = Purger(eventos),
        )

        val antes = testScheduler.currentTime
        assertEquals(AccountDeletionResult.DataWipedAccountPending, service.deleteAccountAndData().getOrNull())
        assertEquals(30_000L, testScheduler.currentTime - antes)
        assertTrue("purge:conta-a" in eventos, "$eventos")
    }

    /** A tela da conta some quando a sessão cai, e leva junto quem pediu a exclusão. */
    private suspend fun TestScope.fecharATelaDurante(
        entrou: CompletableDeferred<Unit>,
        pedido: suspend () -> Unit,
    ) {
        val tela = launch { pedido() }
        entrou.await()
        tela.cancelAndJoin()
    }

    private fun autenticacaoLenta(eventos: MutableList<String>, entrou: CompletableDeferred<Unit>) =
        object : IAuthRepository by FakeAuth(user) {
            override suspend fun signOut() {
                entrou.complete(Unit)
                delay(5_000)
                eventos += "signOut"
            }
        }

    @Test
    fun `tela fechada durante o signOut - a exclusao termina de sair e de limpar o aparelho`() = runTest {
        val eventos = mutableListOf<String>()
        val entrou = CompletableDeferred<Unit>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = autenticacaoLenta(eventos, entrou),
            credencialSaiNoWipe = true,
            localData = Purger(eventos),
        )
        fecharATelaDurante(entrou) { service.deleteAccountAndData() }
        assertEquals(listOf("pausa", "signOut", "purge:conta-a", "retoma"), eventos)
    }

    @Test
    fun `tela fechada durante o signOut - a exclusao com carencia tambem limpa o aparelho`() = runTest {
        val eventos = mutableListOf<String>()
        val entrou = CompletableDeferred<Unit>()
        val estado = AccountDeletionState()
        val api = api { _, _ -> HttpStatusCode.Accepted to """{"status":"PENDING_DELETION"}""" }
        val service = AccountDeletionService(
            api = api,
            auth = autenticacaoLenta(eventos, entrou),
            localData = Purger(eventos),
            deletionRepository = RestAccountDeletionRepository(api, state = estado),
            deletionState = estado,
        )
        fecharATelaDurante(entrou) { service.scheduleAccountDeletion("EXCLUIR") }
        assertEquals(listOf("pausa", "signOut", "purge:conta-a", "retoma"), eventos)
        assertFalse(estado.isPending)
    }

    @Test
    fun `signOut que termina em cancelamento proprio nao pula a limpeza`() = runTest {
        val eventos = mutableListOf<String>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = object : IAuthRepository by FakeAuth(user) {
                override suspend fun signOut() = throw CancellationException("escopo do cofre encerrado")
            },
            credencialSaiNoWipe = true,
            localData = Purger(eventos),
        )
        assertEquals(AccountDeletionResult.Completed, service.deleteAccountAndData().getOrNull())
        assertTrue("purge:conta-a" in eventos, "$eventos")
    }

    @Test
    fun `espelho sem titular - a limpeza local e recusada e o wipe segue`() = runTest {
        val eventos = mutableListOf<String>()
        val service = AccountDeletionService(
            api = api { _, _ -> HttpStatusCode.NoContent to "" },
            auth = FakeAuth(user),
            credencialSaiNoWipe = true,
            localData = Purger(eventos, escopo = null),
        )

        assertEquals(AccountDeletionResult.Completed, service.deleteAccountAndData().getOrNull())
        assertEquals(listOf("pausa", "retoma"), eventos, "nada de 'purge:' sem conta nomeada")
    }
    /** Cliente que devolve [status] e guarda método, caminho, corpo e content-type de cada chamada. */
    private class Gravador {
        val chamadas = mutableListOf<Triple<HttpMethod, String, String?>>()
        var contentType: String? = null
        fun api(status: HttpStatusCode, resposta: String = ""): DomainApiClient {
            val engine = MockEngine { req ->
                val corpo = when (val b = req.body) {
                    is TextContent -> b.text
                    is OutgoingContent.ByteArrayContent -> b.bytes().decodeToString()
                    is OutgoingContent.NoContent -> null
                    else -> "?"
                }
                contentType = req.body.contentType?.toString()
                chamadas += Triple(req.method, req.url.encodedPath, corpo)
                respond(content = resposta, status = status, headers = headersOf("Content-Type", "application/json"))
            }
            return DomainApiClient(HttpClient(engine), DomainTokenProvider { _ -> "tok" }, "https://api.example.com")
        }
    }

    @Test
    fun `com confirmacao o DELETE leva o corpo confirmacao aparado`() = runTest {
        val g = Gravador()
        val service = AccountDeletionService(api = g.api(HttpStatusCode.NoContent), auth = FakeAuth(user), credencialSaiNoWipe = true)

        val r = service.deleteAccountAndData(confirmation = "  excluir ")

        assertEquals(AccountDeletionResult.Completed, r.getOrNull())
        assertEquals(1, g.chamadas.size)
        val (metodo, caminho, corpo) = g.chamadas.single()
        assertEquals(HttpMethod.Delete, metodo)
        assertEquals("/v1/me/data", caminho)
        assertEquals("""{"confirmacao":"excluir"}""", corpo)
        assertTrue(g.contentType.orEmpty().startsWith("application/json"))
    }

    @Test
    fun `sem confirmacao o DELETE segue sem corpo`() = runTest {
        val g = Gravador()
        val service = AccountDeletionService(api = g.api(HttpStatusCode.NoContent), auth = FakeAuth(user), credencialSaiNoWipe = true)

        service.deleteAccountAndData()

        val corpo = g.chamadas.single().third
        assertTrue(corpo == null || corpo.isEmpty(), "DELETE de sempre não ganha corpo: '$corpo'")
    }

    @Test
    fun `backend recusa a confirmacao - conta preservada e mensagem do servidor`() = runTest {
        val g = Gravador()
        val auth = FakeAuth(user)
        val service = AccountDeletionService(
            api = g.api(HttpStatusCode.BadRequest, """{"error":"CONFIRMATION_REQUIRED","message":"Digite EXCLUIR para confirmar"}"""),
            auth = auth,
            credencialSaiNoWipe = true,
        )

        val r = service.deleteAccountAndData(confirmation = "sim")

        assertTrue(r.isFailure)
        assertFalse(auth.signOutCalled)
        assertFalse(auth.deleteCalled)
    }

    @Test
    fun `nome do campo configuravel e valor escapado pelo serializador`() {
        assertEquals("""{"confirmation":"a\"b"}""", accountDeletionConfirmationBody("confirmation", " a\"b "))
    }
}
