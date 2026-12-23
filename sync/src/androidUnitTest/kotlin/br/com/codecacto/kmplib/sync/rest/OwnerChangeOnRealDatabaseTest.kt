package br.com.codecacto.kmplib.sync.rest

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import br.com.codecacto.kmplib.core.identity.SignedInAccount
import br.com.codecacto.kmplib.core.network.ConnectivityObserver
import br.com.codecacto.kmplib.core.storage.InMemoryBlobStore
import br.com.codecacto.kmplib.core.storage.SignOutPendingPolicy
import br.com.codecacto.kmplib.firebase.storage.UploadRequest
import br.com.codecacto.kmplib.sync.DefaultSyncEngine
import br.com.codecacto.kmplib.sync.LegacyRowsPolicy
import br.com.codecacto.kmplib.sync.LocalRepository
import br.com.codecacto.kmplib.sync.SqlDelightSyncStore
import br.com.codecacto.kmplib.sync.SyncAccountDataPurger
import br.com.codecacto.kmplib.sync.SyncDelta
import br.com.codecacto.kmplib.sync.SyncOpType
import br.com.codecacto.kmplib.sync.SyncPort
import br.com.codecacto.kmplib.sync.SyncPullRequest
import br.com.codecacto.kmplib.sync.SyncPullResponse
import br.com.codecacto.kmplib.sync.SyncPushRequest
import br.com.codecacto.kmplib.sync.SyncPushResponse
import br.com.codecacto.kmplib.sync.SyncState
import br.com.codecacto.kmplib.sync.SyncableEntity
import br.com.codecacto.kmplib.sync.background.BackgroundSyncResult
import br.com.codecacto.kmplib.sync.background.BackgroundSyncWork
import br.com.codecacto.kmplib.sync.db.SyncDatabase
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * O dono de cada linha na troca de conta, lido do SQLite de verdade (a coluna `account_id`), com a sincronização da conta
 * anterior presa num pedido lento. Só API pública: roda igual na versão que tinha o defeito.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OwnerChangeOnRealDatabaseTest {

    @Serializable
    private data class Nota(val id: String, val texto: String)

    private object NotaCrud : RestCrudEntity<Nota> {
        override val name = "nota"
        override val serializer: KSerializer<Nota> = Nota.serializer()
        override fun idOf(model: Nota) = model.id
        override fun encodeBody(model: Nota) = Json.encodeToString(Nota.serializer(), model)
        override fun decodeModel(body: String) = Json.decodeFromString(Nota.serializer(), body)
        override fun decodeList(body: String) = Json.decodeFromString(ListSerializer(Nota.serializer()), body)
        override fun withLocalId(model: Nota, clientId: String) = model.copy(id = clientId)
    }

    private object NotaLocal : SyncableEntity<Nota> {
        override val name = "nota"
        override val serializer: KSerializer<Nota> = Nota.serializer()
        override fun clientIdOf(model: Nota) = model.id
        override fun serverIdOf(model: Nota): String? = null
        override fun updatedAtOf(model: Nota): String? = null
    }

    init { Class.forName("org.sqlite.JDBC") }

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { SyncDatabase.Schema.create(it) }
    private val db = SyncDatabase(driver)
    private lateinit var store: SqlDelightSyncStore

    private var sessao: String? = null
    private val pedidos = mutableListOf<String>()

    /** Enquanto fechada, o servidor não responde: é a sincronização lenta. */
    private var porteira: CompletableDeferred<Unit>? = null

    @BeforeTest fun limparSessao() = SignedInAccount.publish(null)

    @AfterTest fun fechar() {
        SignedInAccount.publish(null)
        driver.close()
    }

    private fun sessaoDe(conta: String?) {
        sessao = conta
        SignedInAccount.publish(conta)
    }

    private fun TestScope.abrir() { store = SqlDelightSyncStore(db, UnconfinedTestDispatcher(testScheduler)) }

    private fun TestScope.api(confereConta: Boolean = true) = DomainApiClient(
        HttpClient(MockEngine) {
            engine {
                dispatcher = UnconfinedTestDispatcher(testScheduler)
                addHandler { req ->
                    pedidos += "${req.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")} ${req.method.value} ${req.url.encodedPath}" +
                        req.url.parameters["page"]?.let { "?page=$it" }.orEmpty()
                    porteira?.await()
                    responder(req)
                }
            }
        },
        DomainTokenProvider { sessao },
        "https://api.example.com",
        sessionAccount = if (confereConta) DomainSessionAccount { it } else null,
    )

    private fun MockRequestHandleScope.responder(req: HttpRequestData): HttpResponseData {
        val json = headersOf(HttpHeaders.ContentType, "application/json")
        if (req.method == HttpMethod.Get) {
            // Páginas cheias até a 3: sem ninguém interromper, a leitura pediria a seguinte.
            val pagina = req.url.parameters["page"]
            if ((pagina?.toIntOrNull() ?: 1) > 3) return respond("[]", HttpStatusCode.OK, json)
            return respond("""[{"id":"lista-$pagina-1","texto":"x"},{"id":"lista-$pagina-2","texto":"y"}]""", HttpStatusCode.OK, json)
        }
        val texto = (req.body as? TextContent)?.text?.let { Json.decodeFromString(Nota.serializer(), it).texto } ?: "foto"
        return respond("""{"id":"srv-$texto","texto":"$texto"}""", HttpStatusCode.Created, json)
    }

    private fun repo(api: DomainApiClient, modo: RestWriteMode = RestWriteMode.LocalFirst) =
        OfflineFirstRestRepository(api, NotaCrud, store, "/v1/notas", refreshPageSize = 2, writeMode = modo)

    private fun TestScope.motor(vararg partes: RestCrudSyncParticipant) =
        RestCrudSyncEngine(partes.toList(), ConnectivityObserver(), backgroundScope, store = store)

    /** `dono` para `texto`, direto da tabela. */
    private fun donos(entidade: String = "nota"): Map<String, String> =
        db.syncEntityQueries.selectEntityAllAccounts(entidade).executeAsList()
            .associate { Json.decodeFromString(Nota.serializer(), it.payload_json).texto to it.account_id }

    private fun linha(texto: String) =
        db.syncEntityQueries.selectEntityAllAccounts("nota").executeAsList()
            .single { Json.decodeFromString(Nota.serializer(), it.payload_json).texto == texto }

    private fun recusada(r: DomainResult<*>) =
        assertEquals(DomainResult.ACCOUNT_CHANGED_CODE, assertIs<DomainResult.Error>(r, "esperava recusa, veio $r").code)

    /** A conta A com uma nota na fila, e o ciclo dela preso no envio. */
    private suspend fun TestScope.contaASincronizandoDevagar(notas: OfflineFirstRestRepository<Nota>, motor: RestCrudSyncEngine) {
        sessaoDe("conta-a")
        store.setAccountScope("conta-a", LegacyRowsPolicy.Isolate)
        notas.mirror.putDirty(Nota("local-a1", "a1"), SyncOpType.CREATE)
        porteira = CompletableDeferred()
        launch { motor.syncNow() }
        runCurrent()
        assertEquals(listOf("conta-a POST /v1/notas"), pedidos)
    }

    // -- Login --------------------------------------------------------------

    @Test
    fun `login - registro criado antes de o espelho ter dono espera e nasce da conta que entrou`() = runTest {
        abrir()
        val notas = repo(api())
        sessaoDe("conta-a")
        val gravacao = async { notas.create(Nota("", "nova")) }
        runCurrent()
        store.setAccountScope("conta-a", LegacyRowsPolicy.Isolate)
        assertIs<DomainResult.Success<Nota>>(gravacao.await())
        assertEquals(mapOf("nova" to "conta-a"), donos())
    }

    @Test
    fun `login - sem o app declarar o dono a gravacao e recusada e nada fica sem dono`() = runTest {
        abrir()
        sessaoDe("conta-a")
        for (modo in RestWriteMode.entries) {
            val notas = repo(api(), modo)
            recusada(notas.create(Nota("", "nova")))
            recusada(notas.update(Nota("srv-1", "editada")))
            assertFalse(notas.refresh())
        }
        assertEquals(emptyMap(), donos())
    }

    // -- Troca com a sincronização da conta anterior em curso -----------------

    @Test
    fun `troca com sincronizacao lenta - a gravacao de quem entrou nunca cai na conta anterior`() = runTest {
        abrir()
        val notas = repo(api())
        val motor = motor(notas)
        contaASincronizandoDevagar(notas, motor)

        sessaoDe("conta-b")
        val troca = launch { motor.setAccountScope("conta-b", LegacyRowsPolicy.Isolate) }
        val gravacao = async { notas.create(Nota("", "da-b")) }
        runCurrent()
        assertEquals(mapOf("a1" to "conta-a"), donos(), "nada se grava enquanto a troca não termina")

        porteira!!.complete(Unit)
        troca.join()
        assertIs<DomainResult.Success<Nota>>(gravacao.await())
        assertEquals("conta-b", donos()["da-b"])
        assertEquals("conta-a", donos()["a1"])
    }

    @Test
    fun `troca com sincronizacao lenta - o ciclo para depois do pedido em curso e assenta a resposta na fila dele`() = runTest {
        abrir()
        val notas = repo(api())
        val motor = motor(notas)
        contaASincronizandoDevagar(notas, motor)
        notas.mirror.putDirty(Nota("local-a2", "a2"), SyncOpType.CREATE)

        sessaoDe("conta-b")
        val troca = launch { motor.setAccountScope("conta-b", LegacyRowsPolicy.Isolate) }
        runCurrent()
        porteira!!.complete(Unit)
        troca.join()

        assertEquals("conta-b", store.accountScope.value)
        assertEquals(1, pedidos.size, "nem a segunda nota, nem as páginas da lista: $pedidos")
        linha("a1").let {
            assertEquals("conta-a", it.account_id)
            assertEquals(0L, it.dirty, "o servidor já aceitou: não pode subir de novo quando a conta voltar")
            assertEquals("srv-a1", it.server_id)
        }
        linha("a2").let {
            assertEquals("conta-a", it.account_id)
            assertEquals(1L, it.dirty)
        }
    }

    @Test
    fun `leitura da lista para entre as paginas quando a troca e pedida`() = runTest {
        abrir()
        val notas = repo(api())
        val motor = motor(notas)
        sessaoDe("conta-a")
        store.setAccountScope("conta-a", LegacyRowsPolicy.Isolate)
        porteira = CompletableDeferred()
        launch { motor.syncNow() }
        runCurrent()
        val troca = launch { motor.setAccountScope("conta-b", LegacyRowsPolicy.Isolate) }
        runCurrent()
        porteira!!.complete(Unit)
        troca.join()
        assertEquals(listOf("conta-a GET /v1/notas?page=1"), pedidos)
        assertEquals(emptyMap(), donos())
    }

    @Test
    fun `troca que nao termina recusa a gravacao nova em vez de grava-la na conta errada`() = runTest {
        abrir()
        val notas = repo(api())
        val motor = motor(notas)
        contaASincronizandoDevagar(notas, motor)
        sessaoDe("conta-b")
        val troca = launch { motor.setAccountScope("conta-b", LegacyRowsPolicy.Isolate) }
        recusada(notas.create(Nota("", "da-b")))
        assertEquals(mapOf("a1" to "conta-a"), donos())
        porteira!!.complete(Unit)
        troca.join()
    }

    @Test
    fun `durante a troca o registro da conta anterior nao e editado nem excluido nem mostrado`() = runTest {
        abrir()
        val notas = repo(api())
        val motor = motor(notas)
        contaASincronizandoDevagar(notas, motor)
        val vistas = mutableListOf<List<Nota>>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { notas.observeAll().collect { vistas += it } }
        assertEquals("a1", vistas.last().single().texto)

        sessaoDe("conta-b")
        runCurrent()
        assertEquals(emptyList(), vistas.last())
        assertEquals(emptyList(), notas.getAllCached())
        recusada(notas.update(Nota("local-a1", "mexida")))
        recusada(notas.delete("local-a1"))
        assertEquals(mapOf("a1" to "conta-a"), donos())
        porteira!!.complete(Unit)
    }

    @Test
    fun `gravacao direta no espelho durante a troca falha em vez de gravar no dono errado`() = runTest {
        abrir()
        val notas = repo(api())
        val direto = LocalRepository(NotaLocal, store)
        sessaoDe("conta-a")
        store.setAccountScope("conta-a")
        direto.put(Nota("1", "da-a"))
        sessaoDe("conta-b")
        assertFailsWith<IllegalStateException> { direto.put(Nota("2", "da-b")) }
        assertFailsWith<IllegalStateException> { notas.mirror.putDirty(Nota("3", "outra"), SyncOpType.CREATE) }
        notas.mirror.confirm(Nota("4", "resposta tardia")) // eco do servidor: descartado, sem derrubar a tela
        assertEquals(mapOf("da-a" to "conta-a"), donos())
        store.setAccountScope("conta-b")
        direto.put(Nota("2", "da-b"))
        assertEquals("conta-b", donos()["da-b"])
    }

    @Test
    fun `troca direta no espelho com pedido em curso - a resposta vai para a fila de quem enviou`() = runTest {
        abrir()
        val notas = repo(api())
        sessaoDe("conta-a")
        store.setAccountScope("conta-a", LegacyRowsPolicy.Isolate)
        porteira = CompletableDeferred()
        val envio = async { notas.create(Nota("", "a1")) }
        runCurrent()
        sessaoDe("conta-b")
        store.setAccountScope("conta-b", LegacyRowsPolicy.Isolate)
        porteira!!.complete(Unit)
        assertIs<DomainResult.Success<Nota>>(envio.await())
        assertEquals(mapOf("a1" to "conta-a"), donos())
        assertEquals(0L, linha("a1").dirty)
    }

    @Test
    fun `troca rapida entre duas contas termina na ultima e nada fica na do meio nem sem dono`() = runTest {
        abrir()
        val notas = repo(api())
        val motor = motor(notas)
        contaASincronizandoDevagar(notas, motor)
        sessaoDe("conta-b")
        val paraB = launch { motor.setAccountScope("conta-b") }
        val tocouComoB = async { notas.create(Nota("", "tocada-na-b")) }
        runCurrent()
        sessaoDe("conta-a")
        val paraA = launch { motor.setAccountScope("conta-a") }
        runCurrent()
        porteira!!.complete(Unit)
        paraB.join(); paraA.join()
        recusada(tocouComoB.await()) // quem tocou foi a B: abrir a espera na A não a torna dona do registro
        assertEquals("conta-a", store.accountScope.value)
        assertIs<DomainResult.Success<Nota>>(notas.create(Nota("", "a-de-novo")))
        assertEquals("conta-a", donos()["a-de-novo"])
        assertTrue(donos().values.none { it.isEmpty() }, donos().toString())
        assertTrue(donos().values.none { it == "conta-b" }, donos().toString())
        assertFalse("tocada-na-b" in donos(), donos().toString())
    }

    // -- Saída ----------------------------------------------------------------

    @Test
    fun `saida com sincronizacao lenta - nada nasce sem dono para a proxima conta adotar`() = runTest {
        abrir()
        val notas = repo(api())
        val motor = motor(notas)
        contaASincronizandoDevagar(notas, motor)
        sessaoDe(null)
        val saida = launch { motor.setAccountScope(null) }
        val atrasada = async { notas.create(Nota("", "atrasada")) }
        runCurrent()
        porteira!!.complete(Unit)
        saida.join()
        recusada(atrasada.await())

        sessaoDe("conta-b")
        motor.setAccountScope("conta-b") // adota o que estiver sem dono
        assertEquals(mapOf("a1" to "conta-a"), donos())
    }

    @Test
    fun `limpeza da conta anterior funciona com a sessao ja na conta nova`() = runTest {
        abrir()
        sessaoDe("conta-a")
        store.setAccountScope("conta-a")
        val notas = repo(api())
        notas.mirror.putDirty(Nota("local-1", "pendente"), SyncOpType.CREATE)
        notas.mirror.putClean(Nota("srv-9", "sincronizada"))
        sessaoDe("conta-b")
        val limpeza = SyncAccountDataPurger(store)
        assertTrue(limpeza.purgeOnSignOut("conta-a", SignOutPendingPolicy.Keep).failures == 0)
        assertEquals(mapOf("pendente" to "conta-a"), donos())
        limpeza.purgeAccount("conta-a")
        assertEquals(emptyMap(), donos())
    }

    // -- Arquivos -------------------------------------------------------------

    @Test
    fun `foto tirada durante a troca nao entra na fila da conta anterior e a ja enviada sai dela`() = runTest {
        abrir()
        val blobs = InMemoryBlobStore()
        val retornos = mutableListOf<String>()
        val fila = RestUploadOutbox(api(), store, blobs, isMetered = { false }, onUploaded = { u, _ -> retornos += u.id })
        suspend fun foto(id: String) = fila.enqueue(byteArrayOf(1), "$id.jpg", "image/jpeg", "/v1/fotos", id = id)
        sessaoDe("conta-a")
        store.setAccountScope("conta-a")
        assertIs<UploadEnqueueResult.Queued>(foto("f1"))
        porteira = CompletableDeferred()
        val envio = async { fila.drainNow() }
        runCurrent()
        sessaoDe("conta-b")
        assertIs<UploadEnqueueResult.Rejected>(foto("f2"))
        store.setAccountScope("conta-b")
        porteira!!.complete(Unit)
        envio.await()
        assertEquals(emptyList(), store.getRowsAcrossAccounts(DEFAULT_UPLOAD_ENTITY).map { it.local_id to it.account_id })
        assertEquals(emptyList(), retornos, "o retorno gravaria no espelho de quem entrou")
    }

    @Test
    fun `foto de registro da conta anterior tirada na espera nao nasce na conta que entrou`() = runTest {
        abrir()
        val blobs = InMemoryBlobStore()
        val fila = RestUploadOutbox(api(), store, blobs, isMetered = { false })
        sessaoDe("conta-a")
        store.setAccountScope("conta-a")
        LocalRepository(NotaLocal, store).put(Nota("n1", "da-a"))
        sessaoDe("conta-b")
        fun foto(id: String, dono: String) = async {
            fila.enqueue(byteArrayOf(1), "$id.jpg", "image/jpeg", "/v1/fotos", ownerEntity = "nota", ownerHandle = dono, id = id)
        }
        val daAnterior = foto("f1", " n1 ")
        val nova = foto("f2", "n2")
        runCurrent()
        store.setAccountScope("conta-b")
        assertIs<UploadEnqueueResult.Rejected>(daAnterior.await())
        assertIs<UploadEnqueueResult.Queued>(nova.await())
        assertEquals(listOf("f2" to "conta-b"), store.getRowsAcrossAccounts(DEFAULT_UPLOAD_ENTITY).map { it.local_id to it.account_id })
        assertEquals(1L, blobs.totalBytes(), "a foto recusada não fica no disco")
    }

    @Suppress("DEPRECATION")
    @Test
    fun `fila em memoria so envia o que e da conta da sessao`() = runTest {
        val fila = RestUploadQueue(api(confereConta = false))
        sessaoDe("conta-a")
        fila.enqueue(UploadRequest("da-a", "a.jpg", "/v1/a", byteArrayOf(1), "image/jpeg"))
        sessaoDe("conta-b")
        fila.enqueue(UploadRequest("da-b", "b.jpg", "/v1/b", byteArrayOf(1), "image/jpeg"))
        fila.process()
        assertEquals(listOf("conta-b POST /v1/b"), pedidos)
        sessaoDe("conta-a")
        fila.process()
        assertEquals("conta-a POST /v1/a", pedidos.last())
    }

    // -- Motor por lote (DefaultSyncEngine) --------------------------------------

    @Test
    fun `lista baixada pelo motor por lote nao entra no espelho de quem entrou no meio`() = runTest {
        abrir()
        val porta = object : SyncPort {
            override suspend fun pull(req: SyncPullRequest): SyncPullResponse {
                delay(1_000)
                return SyncPullResponse(
                    serverTime = "2026-12-23T00:00:00Z",
                    changes = mapOf("nota" to listOf(SyncDelta("srv-1", updatedAt = "2026-12-23T00:00:00Z", payload = Json.parseToJsonElement("""{"id":"srv-1","texto":"da-a"}""")))),
                )
            }
            override suspend fun push(req: SyncPushRequest) = SyncPushResponse(serverTime = "2026-12-23T00:00:00Z")
        }
        val motor = DefaultSyncEngine(store = store, port = porta).apply { register(NotaLocal) }
        sessaoDe("conta-a")
        store.setAccountScope("conta-a")
        val ciclo = launch { motor.pull() }
        runCurrent()
        sessaoDe("conta-b")
        store.setAccountScope("conta-b")
        ciclo.join()
        assertEquals(emptyMap(), donos())
    }

    // -- Quem grava direto e não captura ----------------------------------------

    /** Roda [gravar] como a tela roda: numa corrotina própria, sem captura. Devolve o que fecharia o app. */
    private fun TestScope.semCaptura(gravar: suspend () -> Unit): List<Throwable> {
        val fechariam = mutableListOf<Throwable>()
        val tela = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler) + CoroutineExceptionHandler { _, e -> fechariam += e })
        tela.launch { gravar() }
        runCurrent()
        tela.cancel()
        return fechariam
    }

    /** A conta A gravou uma nota e a sessão já é de B, com o espelho ainda de A. */
    private suspend fun TestScope.trocaEmAndamento() {
        abrir()
        sessaoDe("conta-a")
        store.setAccountScope("conta-a")
        LocalRepository(NotaLocal, store).put(Nota("1", "da-a"))
        sessaoDe("conta-b")
    }

    @Test
    fun `gravacao direta sem captura durante a troca nao fecha o app nem diz que salvou`() = runTest {
        trocaEmAndamento()
        val direto = LocalRepository(NotaLocal, store)
        val espelho = repo(api()).mirror
        val gravacoes: Map<String, suspend () -> Unit> = mapOf(
            "put" to { direto.put(Nota("2", "x")) },
            "putAll" to { direto.putAll(listOf(Nota("2", "x"))) },
            "replaceAll" to { direto.replaceAll(listOf(Nota("2", "x"))) },
            "putDirty" to { espelho.putDirty(Nota("2", "x"), SyncOpType.CREATE) },
            "tombstone" to { espelho.tombstone("1") },
            "patchIfPresent" to { espelho.patchIfPresent(Nota("1", "x")) },
        )
        for ((nome, gravar) in gravacoes) {
            var disseSalvo = false
            assertEquals(emptyList(), semCaptura { gravar(); disseSalvo = true }, "$nome fecharia o app")
            assertFalse(disseSalvo, "$nome foi recusado e a tela seguiu como salvo")
            assertEquals(mapOf("da-a" to "conta-a"), donos(), nome)
            assertEquals(0L, linha("da-a").deleted, nome)
        }
    }

    @Test
    fun `recusa no meio da transacao desfaz o que veio antes`() = runTest {
        trocaEmAndamento()
        val fila = repo(api()).mirror
        // Apaga o rascunho e enfileira o envio, juntos: recusado o envio, o rascunho fica.
        val fechariam = semCaptura {
            store.transaction {
                store.deleteHard("nota", "1")
                fila.putDirty(Nota("envio", "x"), SyncOpType.CREATE)
            }
        }
        assertEquals(emptyList(), fechariam)
        // Direto do espelho: durante a troca o repositório não mostra nada, tenha o rascunho ficado ou não.
        assertTrue("da-a" in store.getByLocalId("nota", "1")?.payload_json.orEmpty())
    }

    @Test
    fun `quem captura a falha continua recebendo a recusa`() = runTest {
        trocaEmAndamento()
        val direto = LocalRepository(NotaLocal, store)
        assertTrue(runCatching { direto.put(Nota("2", "x")) }.exceptionOrNull() is IllegalStateException)
    }

    @Test
    fun `participante do app que grava direto na troca encerra o ciclo sem parar os proximos`() = runTest {
        abrir()
        sessaoDe("conta-a")
        store.setAccountScope("conta-a")
        val direto = LocalRepository(NotaLocal, store)
        var trocar = true
        val motor = motor(object : RestCrudSyncParticipant {
            override suspend fun drainOutbox(parentRemap: Map<String, String>): Map<String, String> {
                if (trocar) sessaoDe("conta-b")
                direto.put(Nota("2", "do-ciclo"))
                return emptyMap()
            }
            override suspend fun refresh() = true
        })
        assertFalse(motor.syncNow())
        assertEquals(SyncState.Idle, motor.state.value, "troca de conta não é falha de sincronização")
        assertEquals(emptyMap(), donos())
        trocar = false
        store.setAccountScope("conta-b")
        assertTrue(motor.syncNow())
        assertEquals(mapOf("do-ciclo" to "conta-b"), donos())
    }

    @Test
    fun `segundo plano interrompido pela troca pede nova tentativa`() = runTest {
        trocaEmAndamento()
        val direto = LocalRepository(NotaLocal, store)
        BackgroundSyncWork.register { direto.put(Nota("2", "x")); BackgroundSyncResult.SUCCESS }
        try {
            assertEquals(BackgroundSyncResult.RETRY, BackgroundSyncWork.run())
        } finally {
            BackgroundSyncWork.clear()
        }
    }

    // -- Quem não é alcançado pela regra ------------------------------------------

    @Test
    fun `app que nunca declara dono continua gravando com alguem logado`() = runTest {
        abrir()
        sessaoDe("conta-a")
        assertIs<DomainResult.Success<Nota>>(repo(api(confereConta = false)).create(Nota("", "nova")))
        LocalRepository(NotaLocal, store).put(Nota("2", "outra"))
        assertEquals(mapOf("nova" to "", "outra" to ""), donos())
    }

    @Test
    fun `dono que e empresa e nao a conta da sessao continua gravando`() = runTest {
        abrir()
        sessaoDe("conta-a")
        store.setAccountScope("empresa-1")
        LocalRepository(NotaLocal, store).put(Nota("1", "da-empresa"))
        assertEquals(mapOf("da-empresa" to "empresa-1"), donos())
    }

    @Test
    fun `sem ninguem na sessao o uso sem conta continua gravando`() = runTest {
        abrir()
        assertIs<DomainResult.Success<Nota>>(repo(api()).create(Nota("", "anonima")))
        assertEquals(mapOf("anonima" to ""), donos())
        assertNull(sessao)
    }
}
