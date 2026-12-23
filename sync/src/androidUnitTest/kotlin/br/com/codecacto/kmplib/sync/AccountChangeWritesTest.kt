package br.com.codecacto.kmplib.sync

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import br.com.codecacto.kmplib.core.identity.SignedInAccount
import br.com.codecacto.kmplib.firebase.storage.UploadRequest
import br.com.codecacto.kmplib.firebase.storage.UploadStatus
import br.com.codecacto.kmplib.sync.db.SyncDatabase
import br.com.codecacto.kmplib.sync.rest.DomainApiClient
import br.com.codecacto.kmplib.sync.rest.DomainResult
import br.com.codecacto.kmplib.sync.rest.DomainSessionAccount
import br.com.codecacto.kmplib.sync.rest.DomainTokenProvider
import br.com.codecacto.kmplib.sync.rest.RestEntityMirror
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Gravação DIRETA durante a troca de conta, linha a linha da regra, com o dono lido do SQLite e o log do aparelho. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AccountChangeWritesTest {

    @Serializable
    private data class Nota(val id: String, val texto: String, val servidor: String? = null)

    /** [comServidor] = a entidade sabe dizer se o registro veio do servidor. */
    private class Notas(private val comServidor: Boolean) : SyncableEntity<Nota> {
        override val name = "nota"
        override val serializer: KSerializer<Nota> = Nota.serializer()
        override fun clientIdOf(model: Nota) = model.id
        override fun serverIdOf(model: Nota): String? = if (comServidor) model.servidor else null
        override fun updatedAtOf(model: Nota): String? = null
    }

    init { Class.forName("org.sqlite.JDBC") }

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { SyncDatabase.Schema.create(it) }
    private val db = SyncDatabase(driver)
    private lateinit var store: SqlDelightSyncStore
    private lateinit var notas: LocalRepository<Nota>
    private lateinit var espelho: RestEntityMirror<Nota>

    @BeforeTest fun preparar() {
        SignedInAccount.publish(null)
        ShadowLog.clear()
    }

    @AfterTest fun fechar() {
        SignedInAccount.publish(null)
        driver.close()
    }

    /** O app abrindo: o banco é o mesmo, o que estava só em memória se perdeu. */
    private fun TestScope.abrirApp() {
        store = SqlDelightSyncStore(db, UnconfinedTestDispatcher(testScheduler))
        notas = LocalRepository(Notas(comServidor = false), store)
        espelho = RestEntityMirror("nota", store, Nota.serializer(), Nota::id)
    }

    private fun entrar(conta: String?) = SignedInAccount.publish(conta)

    /** A entrou, gravou uma nota e saiu: espelho sem dono, e o banco já teve dono. */
    private suspend fun TestScope.aPassouPorAqui() {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        notas.put(Nota("a1", "da-a"))
        entrar(null)
        store.setAccountScope(null)
    }

    private fun donos(): Map<String, String> = db.syncEntityQueries.selectEntityAllAccounts("nota").executeAsList()
        .associate { Json.decodeFromString(Nota.serializer(), it.payload_json).texto to it.account_id }

    private fun recusasNoLog() = ShadowLog.getLogsForTag("SyncOwner").count { "Gravação recusada" in it.msg }

    private fun motor() = DefaultSyncEngine(store, object : SyncPort {
        override suspend fun pull(req: SyncPullRequest) = SyncPullResponse(serverTime = "2026-12-23T00:00:00Z")
        override suspend fun push(req: SyncPushRequest) = SyncPushResponse(serverTime = "2026-12-23T00:00:00Z")
    }).apply { register(Notas(comServidor = true)) }

    // -- Espelho sem dono ------------------------------------------------------

    @Test
    fun `sem dono - o que nasce no aparelho espera e fica na conta que entrou`() = runTest {
        aPassouPorAqui()
        val motor = motor()
        entrar("conta-b")
        val gravacoes = listOf(
            async { notas.put(Nota("b1", "put")) },
            async { notas.putAll(listOf(Nota("b2", "putAll"))) },
            async { motor.enqueue("nota", SyncOpType.CREATE, Nota("b3", "enqueue")) },
        )
        runCurrent()
        assertEquals(mapOf("da-a" to "conta-a"), donos(), "nada nasce sem dono")
        store.setAccountScope("conta-b")
        gravacoes.forEach { it.await() }
        assertEquals(mapOf("da-a" to "conta-a", "put" to "conta-b", "putAll" to "conta-b", "enqueue" to "conta-b"), donos())
        assertEquals(0, store.refusedWrites.value)
    }

    @Test
    fun `sem dono - o que foi baixado e recusado sem esperar`() = runTest {
        aPassouPorAqui()
        val comServidor = LocalRepository(Notas(comServidor = true), store)
        entrar("conta-b")
        assertFailsWith<AccountChangedException> { comServidor.put(Nota("s1", "baixada", servidor = "s1")) }
        assertFailsWith<AccountChangedException> {
            comServidor.putAll(listOf(Nota("n", "nova"), Nota("s1", "baixada", servidor = "s1")))
        }
        assertFalse(espelho.putClean(Nota("s1", "baixada")))
        assertFalse(espelho.mergeClean(listOf(Nota("s2", "baixada"))), "quem baixou sabe que não entrou")
        assertFalse(espelho.reconcile(listOf(Nota("s2", "baixada"))))
        assertEquals(0L, currentTime, "dado baixado não espera")
        assertEquals(mapOf("da-a" to "conta-a"), donos())
        assertEquals(5, recusasNoLog(), "toda recusa fica no log")
        assertEquals(0, store.refusedWrites.value, "cópia do servidor não é trabalho da pessoa")
        store.setAccountScope("conta-b")
        assertTrue(espelho.mergeClean(listOf(Nota("s2", "uniu"))))
        assertTrue(espelho.reconcile(listOf(Nota("s3", "conciliou"))))
        assertEquals(mapOf("da-a" to "conta-a", "conciliou" to "conta-b"), donos())
    }

    @Test
    fun `sem dono - a sessao que vai a outra conta e volta grava so na de quem pediu`() = runTest {
        aPassouPorAqui()
        entrar("conta-b")
        val gravacao = async { notas.put(Nota("b1", "da-b")) }
        runCurrent()
        entrar("conta-c")
        entrar("conta-b")
        runCurrent()
        assertFalse(gravacao.isCompleted)
        store.setAccountScope("conta-b")
        gravacao.await()
        assertEquals(mapOf("da-a" to "conta-a", "da-b" to "conta-b"), donos())
    }

    @Test
    fun `sem dono - o espelho que abre para outra conta e volta nunca recebe nela o que foi pedido antes`() = runTest {
        aPassouPorAqui()
        entrar("conta-b")
        val gravacao = async { runCatching { notas.put(Nota("b1", "da-b")) } }
        runCurrent()
        entrar("conta-c")
        store.setAccountScope("conta-c")
        runCurrent()
        entrar("conta-b")
        store.setAccountScope("conta-b")
        assertIs<AccountChangedException>(gravacao.await().exceptionOrNull())
        assertEquals(mapOf("da-a" to "conta-a"), donos())
        assertEquals(1, store.refusedWrites.value)
    }

    @Test
    fun `sem dono - a sessao que muda durante a espera recusa e nao grava na nova`() = runTest {
        aPassouPorAqui()
        entrar("conta-b")
        val gravacao = async { runCatching { notas.put(Nota("b1", "da-b")) } }
        runCurrent()
        entrar("conta-c")
        store.setAccountScope("conta-c")
        assertIs<AccountChangedException>(gravacao.await().exceptionOrNull())
        assertEquals(mapOf("da-a" to "conta-a"), donos())
        assertEquals(1, store.refusedWrites.value)
    }

    @Test
    fun `sem dono - passado o prazo recusa e nada fica gravado`() = runTest {
        aPassouPorAqui()
        entrar("conta-b")
        assertFailsWith<AccountChangedException> { notas.put(Nota("b1", "da-b")) }
        assertEquals(OWNER_WAIT_MILLIS, currentTime)
        assertFailsWith<AccountChangedException> { motor().enqueue("nota", SyncOpType.CREATE, Nota("b2", "da-b")) }
        assertEquals(mapOf("da-a" to "conta-a"), donos())
        assertEquals(2, store.refusedWrites.value)
    }

    @Test
    fun `sem dono - registro que ja e de outra conta nao passa para a que entrou`() = runTest {
        aPassouPorAqui()
        val motor = motor()
        entrar("conta-b")
        val tardias = listOf(
            async { runCatching { notas.put(Nota("a1", "marcada como enviada")) } },
            async { runCatching { motor.enqueue("nota", SyncOpType.UPDATE, Nota("a1", "editada")) } },
        )
        runCurrent()
        store.setAccountScope("conta-b")
        tardias.forEach { assertIs<AccountChangedException>(it.await().exceptionOrNull()) }
        assertEquals(mapOf("da-a" to "conta-a"), donos())
    }

    // -- Espelho ainda da conta anterior -----------------------------------------

    @Test
    fun `espelho da conta anterior - recusa na hora por qualquer caminho`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        notas.put(Nota("a1", "da-a"))
        val motor = motor()
        entrar("conta-b")
        val caminhos: Map<String, suspend () -> Unit> = mapOf(
            "put" to { notas.put(Nota("b", "x")) },
            "putAll" to { notas.putAll(listOf(Nota("b", "x"))) },
            "enqueue" to { motor.enqueue("nota", SyncOpType.CREATE, Nota("b", "x")) },
            "enqueue delete" to { motor.enqueue("nota", SyncOpType.DELETE, Nota("a1", "x")) },
            "putDirty" to { espelho.putDirty(Nota("b", "x"), SyncOpType.CREATE) },
            "putDirty delete" to { espelho.putDirty(Nota("a1", "x"), SyncOpType.DELETE) },
            "tombstone" to { espelho.tombstone("a1") },
            "replaceAll vazio" to { notas.replaceAll(emptyList()) },
        )
        var recusas = 0
        for ((nome, gravar) in caminhos) {
            assertIs<AccountChangedException>(runCatching { gravar() }.exceptionOrNull(), nome)
            recusas++
            assertEquals(mapOf("da-a" to "conta-a"), donos(), nome)
            assertEquals(recusas, store.refusedWrites.value, nome)
            assertEquals(recusas, recusasNoLog(), nome)
        }
        assertEquals(0L, currentTime)
    }

    // -- Fora de corrotina --------------------------------------------------------

    @Test
    fun `fora de corrotina o try devolve falso e quem chama segue`() = runTest {
        aPassouPorAqui()
        entrar("conta-b")
        assertFalse(notas.tryPut(Nota("b1", "x")))
        assertFalse(espelho.tryPutDirty(Nota("b2", "x"), SyncOpType.CREATE))
        assertFalse(espelho.tryTombstone("a1"))
        store.transaction {
            db.syncEntityQueries.setCursor("conta-a", "prova", "x")
            notas.tryPut(Nota("b1", "x"))
        }
        assertEquals("x", db.syncEntityQueries.getCursor("conta-a", "prova").executeAsOne().cursor, "a transação de quem chama fica")
        assertEquals(mapOf("da-a" to "conta-a"), donos())
        assertEquals(4, store.refusedWrites.value)
        store.setAccountScope("conta-b")
        assertTrue(notas.tryPut(Nota("b1", "da-b")))
        assertTrue(espelho.tryPutDirty(Nota("b2", "suja"), SyncOpType.CREATE))
        assertEquals("conta-b", donos()["da-b"])
        assertEquals("conta-b", donos()["suja"])
    }

    // -- Recusa nunca calada ---------------------------------------------------------

    // -- Apagar -------------------------------------------------------------------

    @Test
    fun `apagar durante a troca nunca leva a linha da conta anterior`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        notas.put(Nota("a1", "da-a"))
        entrar("conta-b") // o espelho ainda é da conta A
        assertFailsWith<AccountChangedException> { notas.delete("a1") }
        assertFailsWith<AccountChangedException> { notas.clear() }
        assertFalse(notas.tryDelete("a1"))
        store.transaction {
            db.syncEntityQueries.setCursor("conta-a", "prova", "x")
            notas.tryDelete("a1")
        }
        assertEquals("x", db.syncEntityQueries.getCursor("conta-a", "prova").executeAsOne().cursor, "a transação de quem chama fica")
        assertEquals(mapOf("da-a" to "conta-a"), donos())
        assertEquals(4, store.refusedWrites.value)
        assertEquals(4, recusasNoLog())
        assertEquals(0, currentTime, "apagar não espera")
    }

    @Test
    fun `apagar sem dono recusa e depois da troca so alcanca a conta que entrou`() = runTest {
        aPassouPorAqui()
        entrar("conta-b")
        assertFailsWith<AccountChangedException> { notas.delete("a1") }
        assertFailsWith<AccountChangedException> { notas.clear() }
        assertFalse(notas.tryDelete("a1"))
        store.setAccountScope("conta-b")
        notas.putAll(listOf(Nota("b1", "um"), Nota("b2", "dois"), Nota("b3", "tres")))
        assertTrue(notas.tryDelete("b1"))
        notas.delete("b2")
        assertTrue(notas.tryDelete("a1"), "não é dela: nada a apagar")
        assertEquals(mapOf("da-a" to "conta-a", "tres" to "conta-b"), donos())
        notas.clear()
        assertEquals(mapOf("da-a" to "conta-a"), donos())
    }

    @Test
    fun `confirmar o envio apagando da fila alcanca a conta que enviou`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        notas.putAll(listOf(Nota("op-1", "enviada"), Nota("op-2", "outra")))
        store.withAccount(api()) { conta ->
            entrar("conta-b")
            store.setAccountScope("conta-b")
            conta.of(notas).delete("op-1")
        }
        assertEquals(mapOf("outra" to "conta-a"), donos())
    }

    @Test
    fun `recusa engolida continua no log e na contagem sem nenhuma tela`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        entrar("conta-b")
        val fechariam = mutableListOf<Throwable>()
        val tela = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler) + CoroutineExceptionHandler { _, e -> fechariam += e })
        tela.launch { runCatching { notas.put(Nota("1", "x")) } }
        tela.launch { notas.put(Nota("2", "x")) }
        tela.async { notas.put(Nota("3", "x")) }
        runCurrent()
        assertEquals(emptyList(), fechariam)
        assertEquals(3, store.refusedWrites.value)
        assertEquals(3, recusasNoLog())
        assertTrue(ShadowLog.getLogs().none { "conta-a" in it.msg || "conta-b" in it.msg }, "o id da conta não vai ao log")
        store.acknowledgeRefusedWrites()
        assertEquals(0, store.refusedWrites.value)
    }

    // -- Pânico do RondAki -------------------------------------------------------------

    /** A fila do vigia: trava, confere se o item existe e grava, no escopo do app e sem captura. */
    private inner class FilaDoVigia(private val escopo: CoroutineScope) {
        private val trava = Mutex()
        fun acionar(id: String) {
            escopo.launch { trava.withLock { if (notas.get(id) == null) notas.put(Nota(id, "panico")) } }
        }
    }

    @Test
    fun `panico acionado logo depois do login nao se perde nem fecha o app`() = runTest {
        aPassouPorAqui()
        val fechariam = mutableListOf<Throwable>()
        val app = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler) + CoroutineExceptionHandler { _, e -> fechariam += e })
        val vistos = mutableListOf<List<Nota>>()
        app.launch { notas.observeAll().collect { vistos += it } }
        entrar("vigia-b")
        FilaDoVigia(app).acionar("p1")
        runCurrent()
        advanceTimeBy(1_500) // a raiz do app demora a declarar o dono
        store.setAccountScope("vigia-b")
        runCurrent()
        assertEquals(emptyList(), fechariam)
        assertEquals("vigia-b", donos()["panico"])
        assertEquals(listOf("panico"), vistos.last().map { it.texto }, "aparece na fila de quem acionou")
        assertEquals(0, store.refusedWrites.value)
        app.coroutineContext[kotlinx.coroutines.Job]!!.cancel()
    }

    // -- Linha sem dono: só a primeira conta adota ----------------------------------------

    /** Linha gravada sem dono, como a fila de uma versão antiga do app. */
    private fun linhaSemDono(id: String, texto: String) {
        SqlDelightSyncStore(db).pinned("").upsertPendente(id, texto)
    }

    private fun SyncStore.upsertPendente(id: String, texto: String) =
        RestEntityMirror("nota", this, Nota.serializer(), Nota::id).putDirty(Nota(id, texto), SyncOpType.CREATE)

    @Test
    fun `a primeira conta do aparelho adota a fila antiga`() = runTest {
        linhaSemDono("v1", "fila-antiga")
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        store.setAccountScope("conta-a")
        assertEquals(mapOf("fila-antiga" to "conta-a"), donos())
        assertEquals(1L, store.countDirty())
    }

    @Test
    fun `fila antiga sem dono nao passa para outra conta quando o banco ja teve dono`() = runTest {
        aPassouPorAqui()
        linhaSemDono("v1", "fila-antiga")
        abrirApp()
        entrar("conta-b")
        store.setAccountScope("conta-b")
        assertEquals(mapOf("da-a" to "conta-a", "fila-antiga" to ""), donos())
        assertEquals(0L, store.countDirty(), "não sobe com a credencial de quem entrou")
        assertEquals(1L, store.countLegacyRows())
    }

    @Test
    fun `o gravado sem ninguem na sessao depois da saida nao passa para quem entra`() = runTest {
        aPassouPorAqui()
        notas.put(Nota("n1", "sem-sessao"))
        entrar("conta-b")
        store.setAccountScope("conta-b")
        assertEquals("", donos()["sem-sessao"])
        assertEquals(emptyList(), notas.getAll())
    }

    @Test
    fun `gravar sem ninguem na sessao em banco que ja teve dono conta e sai no log`() = runTest {
        aPassouPorAqui()
        abrirApp() // processo novo: só o banco sabe que houve dono
        notas.put(Nota("s1", "um"))
        assertTrue(notas.tryPut(Nota("s2", "dois")))
        espelho.putDirty(Nota("s3", "tres"), SyncOpType.CREATE)
        espelho.putClean(Nota("srv", "baixada"))
        runCatching { store.transaction { notas.tryPut(Nota("s4", "desfeita")); error("desfaz") } }
        assertEquals(3, store.unownedWrites.value)
        assertEquals(3, ShadowLog.getLogsForTag("SyncOwner").count { "Gravação sem dono" in it.msg })
        assertEquals(0, store.refusedWrites.value, "foi gravado: não é recusa")
        store.acknowledgeUnownedWrites()
        assertEquals(0, store.unownedWrites.value)
        entrar("conta-a")
        store.setAccountScope("conta-a")
        notas.put(Nota("a2", "com dono"))
        assertEquals(0, store.unownedWrites.value)
        assertNull(notas.get("s1"), "nem a própria conta as vê")
    }

    @Test
    fun `app sem conta nao conta gravacao sem dono`() = runTest {
        abrirApp()
        repeat(3) { notas.put(Nota("n$it", "x$it")) }
        assertEquals(0, store.unownedWrites.value)
        // O mesmo processo passa a ter conta e depois fica sem ninguém: aí conta.
        entrar("conta-a")
        store.setAccountScope("conta-a")
        entrar(null)
        store.setAccountScope(null)
        notas.put(Nota("n9", "depois"))
        assertEquals(1, store.unownedWrites.value)
    }

    @Test
    fun `apagar os dados da conta anterior e reabrir o app nao faz o banco esquecer que teve dono`() = runTest {
        val limpezas: Map<String, () -> Unit> = mapOf(
            "conta" to { store.deleteAccountData("conta-a") },
            "aparelho" to { store.deleteAll() },
        )
        for ((nome, limpar) in limpezas) {
            aPassouPorAqui()
            limpar()
            abrirApp()
            notas.put(Nota("n1", "sem-sessao"))
            entrar("conta-b")
            store.setAccountScope("conta-b")
            assertEquals(mapOf("sem-sessao" to ""), donos(), nome)
            entrar(null)
        }
    }

    // -- Pronto para a conta da sessão -----------------------------------------------------

    @Test
    fun `o espelho so fica pronto quando e da conta da sessao`() = runTest {
        abrirApp()
        val vistos = mutableListOf<Boolean>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { store.accountReady.collect { vistos += it } }
        assertTrue(store.accountReady.value, "sem ninguém na sessão")
        entrar("conta-a")
        assertFalse(store.accountReady.value, "primeiro login do aparelho, dono ainda não declarado")
        val espera = async { store.awaitAccountReady() }
        runCurrent()
        assertFalse(espera.isCompleted)
        store.setAccountScope("conta-a")
        espera.await()
        entrar("conta-b")
        assertFalse(store.accountReady.value)
        store.setAccountScope("conta-b")
        assertTrue(store.accountReady.value)
        runCurrent()
        assertEquals(listOf(true, false, true, false, true), vistos)
    }

    // -- withAccount ---------------------------------------------------------------------------

    private val pedidos = mutableListOf<String>()

    private fun TestScope.api(porteira: CompletableDeferred<Unit>? = null) = DomainApiClient(
        HttpClient(MockEngine) {
            engine {
                dispatcher = UnconfinedTestDispatcher(testScheduler)
                addHandler { req ->
                    pedidos += "${req.headers[HttpHeaders.Authorization]} ${req.url.encodedPath}"
                    porteira?.await()
                    respond("ok", HttpStatusCode.OK)
                }
            }
        },
        DomainTokenProvider { SignedInAccount.id.value },
        "https://api.example.com",
        sessionAccount = DomainSessionAccount { it },
    )

    @Test
    fun `trabalho preso a conta grava na dela mesmo que outra entre no meio e nao fala em nome da nova`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        val porteira = CompletableDeferred<Unit>()
        val trabalho = async {
            store.withAccount(api(porteira)) { conta ->
                assertIs<DomainResult.Success<String>>(conta.api.getJson("/v1/leituras"))
                conta.of(notas).putAll(listOf(Nota("s1", "baixada")))
                assertTrue(conta.of(espelho).putClean(Nota("s2", "pelo-espelho")))
                conta.isStillCurrent to conta.api.getJson("/v1/leituras")
            }
        }
        runCurrent()
        entrar("conta-b")
        store.setAccountScope("conta-b")
        porteira.complete(Unit)
        val (aindaDela, segundo) = trabalho.await()
        assertEquals(mapOf("baixada" to "conta-a", "pelo-espelho" to "conta-a"), donos())
        assertFalse(aindaDela)
        assertTrue(assertIs<DomainResult.Error>(segundo).isAccountChanged)
        assertEquals(listOf("Bearer conta-a /v1/leituras"), pedidos)
    }

    @Test
    fun `trabalho preso a conta nao comeca com o espelho de outra nem ressuscita o que foi apagado`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        assertFailsWith<AccountChangedException> {
            store.withAccount(api()) { conta ->
                conta.of(notas).put(Nota("s1", "antes"))
                store.deleteAccountData("conta-a")
                conta.of(notas).put(Nota("s1", "depois"))
            }
        }
        assertEquals(emptyMap(), donos())
        entrar("conta-b")
        var rodou = false
        assertFailsWith<AccountChangedException> { store.withAccount(api()) { rodou = true } }
        assertFalse(rodou)
    }

    @Test
    fun `trabalho preso a conta depois da saida ainda marca o que ficou guardado`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        espelho.putDirty(Nota("local-1", "pendente"), SyncOpType.CREATE)
        store.withAccount(api()) { conta ->
            store.deleteSyncedRows() // saída mantendo as pendências
            conta.of(espelho).markSynced("local-1", Nota("srv-1", "pendente"))
        }
        assertEquals(0L, store.countDirty())
        assertEquals(mapOf("pendente" to "conta-a"), donos())
        assertEquals("srv-1", store.resolveServerId("local-1"), "a linha que ficou guardou a tradução do id")
    }

    @Test
    fun `limpar a copia por dentro do trabalho e baixar de novo grava tudo`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        espelho.putClean(Nota("s0", "copia velha"))
        espelho.putDirty(Nota("local-1", "pendente"), SyncOpType.CREATE)
        store.withAccount(api()) { conta ->
            assertEquals(1, conta.store.deleteSyncedRows())
            conta.of(notas).putAll(listOf(Nota("s1", "um")))
            assertTrue(conta.of(espelho).putClean(Nota("s2", "dois")))
            assertTrue(conta.of(espelho).mergeClean(listOf(Nota("s3", "tres"))))
            conta.store.setCursor("nota", "pagina-1")
            conta.store.deleteAccountData(conta.accountId)
            conta.of(notas).put(Nota("s4", "depois de tudo limpo"))
        }
        assertEquals(mapOf("depois de tudo limpo" to "conta-a"), donos())
        store.withAccount(api()) { conta ->
            conta.store.deleteSyncedRows()
            conta.store.setCursor("nota", "pagina-2")
        }
        assertEquals("pagina-2", store.getCursor("nota"))
    }

    @Test
    fun `limpeza de fora durante o trabalho recusa a linha e o cursor mesmo se ele tambem limpar`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        espelho.putClean(Nota("s0", "copia velha"))
        store.withAccount(api()) { conta ->
            store.deleteAccountData("conta-a")
            assertFailsWith<AccountChangedException> { conta.store.setCursor("nota", "pagina-1") }
            assertFailsWith<AccountChangedException> { conta.store.rememberServerId("nota", "local-0", "s0") }
            conta.store.setCursor("nota", null)
            conta.store.deleteSyncedRows()
            assertFalse(conta.of(espelho).putClean(Nota("s1", "voltou")))
            assertFalse(conta.of(espelho).pinnedTo("conta-a").putClean(Nota("s1", "voltou")), "o repositório da lib prende de novo")
            assertFailsWith<AccountChangedException> { conta.store.setCursor("nota", "pagina-1") }
        }
        assertEquals(emptyMap(), donos())
        assertNull(store.getCursor("nota"))
        assertNull(store.resolveServerId("local-0"))
        assertEquals(0, store.refusedWrites.value)
    }

    // -- Fila em memória -------------------------------------------------------------------------

    @Suppress("DEPRECATION")
    @Test
    fun `anexo que entrou sem ninguem na sessao vira falha visivel em vez de esperar para sempre`() = runTest {
        val fila = br.com.codecacto.kmplib.sync.rest.RestUploadQueue(api())
        fila.enqueue(UploadRequest("f1", "a.jpg", "/v1/a", byteArrayOf(1), "image/jpeg"))
        entrar("conta-a")
        fila.process()
        val item = fila.items.value.single()
        assertEquals(UploadStatus.FAILED, item.status)
        assertFalse(item.errorMessage.isNullOrBlank())
        assertEquals(emptyList(), pedidos)
        fila.retry("f1")
        assertEquals(UploadStatus.FAILED, fila.items.value.single().status)
    }

    // -- Motor por lote ------------------------------------------------------------------------------

    @Test
    fun `exclusao e cursor baixados para quem saiu nao tocam o espelho de quem entrou`() = runTest {
        abrirApp()
        entrar("conta-a")
        store.setAccountScope("conta-a")
        val motor = DefaultSyncEngine(store, object : SyncPort {
            override suspend fun pull(req: SyncPullRequest): SyncPullResponse {
                entrar("conta-b")
                store.setAccountScope("conta-b")
                espelho.putClean(Nota("srv-1", "da-b"))
                return SyncPullResponse(
                    serverTime = "2026-12-23T00:00:00Z",
                    nextCursor = "cursor-da-a",
                    changes = mapOf("nota" to listOf(SyncDelta("srv-1", updatedAt = "2026-12-23T00:00:00Z", deleted = true))),
                )
            }
            override suspend fun push(req: SyncPushRequest) = SyncPushResponse(serverTime = "2026-12-23T00:00:00Z")
        }).apply { register(Notas(comServidor = true)) }
        motor.pull()
        assertEquals(mapOf("da-b" to "conta-b"), donos())
        assertNull(store.getCursor("nota"))
    }
}
