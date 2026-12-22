package br.com.codecacto.kmplib.sync.rest

import br.com.codecacto.kmplib.core.network.ConnectivityObserver
import br.com.codecacto.kmplib.core.storage.BlobStore
import br.com.codecacto.kmplib.core.storage.InMemoryBlobStore
import br.com.codecacto.kmplib.sync.FakeSyncStore
import br.com.codecacto.kmplib.sync.SyncOpType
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Serializable
private data class Moeda(val id: String, val nome: String)

private object MoedaCrud : RestCrudEntity<Moeda> {
    override val name = "moeda"
    override val serializer: KSerializer<Moeda> = Moeda.serializer()
    override fun idOf(model: Moeda) = model.id
    override fun encodeBody(model: Moeda) = Json.encodeToString(Moeda.serializer(), model)
    override fun decodeModel(body: String) = Json.decodeFromString(Moeda.serializer(), body)
    override fun decodeList(body: String) = Json.decodeFromString(ListSerializer(Moeda.serializer()), body)
    override fun withLocalId(model: Moeda, clientId: String) = model.copy(id = clientId)
}

/**
 * As guardas da fila (2.404.0): limite de requisições (429), dono da credencial, linha que saiu do espelho durante o
 * envio e registro confirmado durante a leitura da lista.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RestSyncGuardsTest {

    private val json = headersOf(HttpHeaders.ContentType, "application/json")
    private val store = FakeSyncStore()
    private val blobs = InMemoryBlobStore()

    /** Quem está logado agora — o token é o próprio nome da conta. */
    private var sessao: String? = null
    private val pedidos = mutableListOf<String>()

    /** O servidor roda no relógio do teste: sem isso o MockEngine responde noutra thread e o tempo virtual corre antes. */
    private fun TestScope.api(
        confereConta: Boolean = true,
        tokens: DomainTokenProvider = DomainTokenProvider { sessao },
        responder: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
    ) = DomainApiClient(
        HttpClient(MockEngine) {
            engine {
                dispatcher = UnconfinedTestDispatcher(testScheduler)
                addHandler { req ->
                    val conta = req.headers[HttpHeaders.Authorization]?.removePrefix("Bearer ")
                    pedidos += "$conta ${req.method.value} ${req.url.encodedPath}"
                    responder(req)
                }
            }
        },
        tokens,
        "https://api.example.com",
        texts = DomainApiTexts(sessionExpired = "Session expired.", rateLimited = "Too many requests."),
        sessionAccount = if (confereConta) DomainSessionAccount { it } else null,
    )

    private fun repo(
        api: DomainApiClient,
        modo: RestWriteMode = RestWriteMode.OnlineFirst,
        agora: () -> Long = { 0L },
    ) = OfflineFirstRestRepository(api, MoedaCrud, store, "/v1/moedas", writeMode = modo, nowMillis = agora)
        .also { RateLimitGate.of(api, store).clock = agora }

    private fun fila(api: DomainApiClient, agora: () -> Long = { 0L }) =
        RestUploadOutbox(api, store, blobs, nowMillis = agora, isMetered = { false })
            .also { RateLimitGate.of(api, store).clock = agora }

    private suspend fun RestUploadOutbox.foto(id: String) = assertIs<UploadEnqueueResult.Queued>(
        enqueue(byteArrayOf(1, 2, 3), "$id.jpg", "image/jpeg", "/v1/fotos", id = id),
    )

    private fun entrar(conta: String) {
        sessao = conta
        store.setAccountScope(conta)
    }

    private fun MockRequestHandleScope.criada(req: HttpRequestData): HttpResponseData {
        val corpo = (req.body as? TextContent)?.text
        val nome = corpo?.let { Json.decodeFromString(Moeda.serializer(), it).nome } ?: "foto"
        return respond("""{"id":"srv-$nome","nome":"$nome"}""", HttpStatusCode.Created, json)
    }

    private fun MockRequestHandleScope.devagar(retryAfter: String? = null): HttpResponseData =
        respond("", HttpStatusCode.TooManyRequests, retryAfter?.let { headersOf(HttpHeaders.RetryAfter, it) } ?: headersOf())

    private fun MockRequestHandleScope.lista(vararg moedas: Moeda): HttpResponseData =
        respond(Json.encodeToString(ListSerializer(Moeda.serializer()), moedas.toList()), HttpStatusCode.OK, json)

    /** Servidor que aceita [porJanela] envios por minuto. */
    private inner class Limitado(private val scope: TestScope, private val porJanela: Int, private val retryAfter: String?) {
        var aceitos = 0
        var recusados = 0
        private var janela = -1L
        private var naJanela = 0
        fun MockRequestHandleScope.responder(req: HttpRequestData): HttpResponseData {
            if (req.method == HttpMethod.Get) return lista()
            val atual = scope.currentTime / 60_000L
            if (atual != janela) { janela = atual; naJanela = 0 }
            if (naJanela >= porJanela) { recusados++; return devagar(retryAfter) }
            naJanela++
            aceitos++
            return criada(req)
        }
    }

    // -- 429 ---------------------------------------------------------------

    @Test
    fun `lote de fotos maior que o limite sobe inteiro sem gastar tentativa`() = runTest {
        entrar("A")
        val servidor = Limitado(this, porJanela = 3, retryAfter = "60")
        val fila = fila(api { req -> with(servidor) { responder(req) } }) { currentTime }
        repeat(20) { fila.foto("f$it") }
        val motor = RestCrudSyncEngine(listOf(fila), ConnectivityObserver(), backgroundScope, store = store)
        motor.start()
        runCurrent()
        assertEquals(3, servidor.aceitos)
        assertEquals(1, servidor.recusados, "a fila para no primeiro 429")
        assertTrue(fila.pending().all { (it.state as RestRowState.Pending).attempts == 0 })

        advanceTimeBy(8 * 60_000L)
        runCurrent()
        assertEquals(20, servidor.aceitos)
        assertTrue(fila.pending().isEmpty())
        assertTrue(servidor.recusados <= 8, "uma recusa por espera, sem laço apertado: ${servidor.recusados}")
        assertNull(fila.rateLimitPause.value)
    }

    @Test
    fun `lote de registros maior que o limite sobe inteiro sem gastar tentativa`() = runTest {
        entrar("A")
        val servidor = Limitado(this, porJanela = 3, retryAfter = null)
        val repo = repo(api { req -> with(servidor) { responder(req) } }) { currentTime }
        repeat(8) { repo.mirror.putDirty(Moeda("local-$it", "m$it"), SyncOpType.CREATE) }
        repo.drainOutbox()
        assertEquals(3, servidor.aceitos)
        assertEquals(1, servidor.recusados)
        assertTrue(repo.getAllCachedWithState().filter { it.isPending }.none { it.hasDeliveryTrouble })

        repo.drainOutbox()
        assertEquals(1, servidor.recusados, "dentro da espera nada sai")

        repeat(3) {
            advanceTimeBy(RateLimitGate.MAX_WAIT_MILLIS)
            repo.drainOutbox()
        }
        assertEquals(8, servidor.aceitos)
        assertTrue(repo.mirror.dirtyRows().isEmpty())
    }

    @Test
    fun `Retry-After ausente em segundos e em data`() = runTest {
        entrar("A")
        var cabecalho: String? = null
        val api = api { devagar(cabecalho) }
        var agora = 1_000_000L
        val fila = fila(api) { agora }
        fila.foto("a")

        assertTrue(fila.drainNow().paused)
        assertEquals(60_000L, assertNotNull(fila.rateLimitPause.value).waitMillis)
        agora += 60_000L
        fila.drainNow()
        assertEquals(120_000L, assertNotNull(fila.rateLimitPause.value).waitMillis, "sem o cabeçalho a espera dobra")

        agora += 120_000L
        cabecalho = "30"
        fila.drainNow()
        assertEquals(30_000L, assertNotNull(fila.rateLimitPause.value).waitMillis)

        agora += 30_000L
        cabecalho = "Fri, 31 Dec 2100 23:59:59 GMT"
        fila.drainNow()
        assertEquals(RateLimitGate.MAX_WAIT_MILLIS, assertNotNull(fila.rateLimitPause.value).waitMillis, "a data vale e o teto segura")

        agora += RateLimitGate.MAX_WAIT_MILLIS
        cabecalho = "0"
        fila.drainNow()
        assertEquals(RateLimitGate.MIN_WAIT_MILLIS, assertNotNull(fila.rateLimitPause.value).waitMillis, "zero não vira laço apertado")
        assertEquals(0, assertIs<RestRowState.Pending>(fila.stateOf("a")).attempts)
        assertEquals(5, pedidos.size)
    }

    @Test
    fun `erro 5xx continua contando tentativa e passando para o proximo`() = runTest {
        entrar("A")
        val fila = fila(api { respond("", HttpStatusCode.ServiceUnavailable) })
        fila.foto("a")
        fila.foto("b")
        val r = fila.drainNow()
        assertFalse(r.paused)
        assertEquals(2, pedidos.size)
        assertEquals(1, assertIs<RestRowState.Pending>(fila.stateOf("a")).attempts)
        assertEquals(1, assertIs<RestRowState.Pending>(fila.stateOf("b")).attempts)
        assertNull(fila.rateLimitPause.value)
    }

    @Test
    fun `a pausa de uma conta nao segura a outra nem prende quando o relogio volta`() {
        var agora = 1_000_000L
        val portao = RateLimitGate { agora }
        portao.onRateLimited("A", DomainResult.Error(429, "x"))
        assertTrue(portao.isPaused("A"))
        assertFalse(portao.isPaused("B"))
        agora = 0L
        assertFalse(portao.isPaused("A"))
    }

    @Test
    fun `pedidos em voo que levam 429 juntos nao dobram a espera e o aceite atrasado nao a encerra`() {
        var agora = 0L
        val portao = RateLimitGate { agora }
        portao.onRateLimited("A", DomainResult.Error(429, "x"))
        agora = 1_000L
        portao.onRateLimited("A", DomainResult.Error(429, "x"))
        assertEquals(1, assertNotNull(portao.pause.value).consecutive)
        agora = 2_000L
        portao.onAccepted("A")
        assertTrue(portao.isPaused("A"))
        agora = 61_000L
        portao.onAccepted("A")
        assertNull(portao.pause.value)
    }

    @Test
    fun `salvar durante a espera guarda na fila sem ir a rede`() = runTest {
        entrar("A")
        val repo = repo(api { devagar("60") }, RestWriteMode.LocalFirst)
        assertTrue(repo.create(Moeda("", "um")).isSuccess)
        assertTrue(repo.create(Moeda("", "dois")).isSuccess)
        assertEquals(1, pedidos.size)
        assertEquals(2, repo.mirror.drainableRows().size)
    }

    // -- Dono da fila ------------------------------------------------------

    @Test
    fun `sessao de B com a fila de A nao envia item nem foto e nao marca falha`() = runTest {
        entrar("A")
        val api = api { criada(it) }
        val repo = repo(api)
        val fila = fila(api)
        repo.mirror.putDirty(Moeda("local-1", "rara"), SyncOpType.CREATE)
        fila.foto("f1")
        sessao = "B" // B entrou; o espelho ainda é de A

        repo.drainOutbox()
        assertTrue(fila.drainNow().paused)
        assertFalse(repo.refresh())

        assertTrue(pedidos.isEmpty())
        assertTrue(repo.stateOf("local-1").isUntriedPending)
        assertTrue(fila.stateOf("f1").isUntriedPending)

        sessao = "A"
        repo.drainOutbox()
        fila.drainNow()
        assertEquals(listOf("A POST /v1/moedas", "A POST /v1/fotos"), pedidos)
    }

    @Test
    fun `troca de conta com envio em voo para o ciclo no item seguinte`() = runTest {
        entrar("A")
        val chegou = CompletableDeferred<Unit>()
        val solta = CompletableDeferred<Unit>()
        val repo = repo(api { req -> chegou.complete(Unit); solta.await(); criada(req) })
        repo.mirror.putDirty(Moeda("local-1", "um"), SyncOpType.CREATE)
        repo.mirror.putDirty(Moeda("local-2", "dois"), SyncOpType.CREATE)

        val ciclo = async { repo.drainOutbox() }
        chegou.await()
        sessao = "B"
        solta.complete(Unit)
        ciclo.await()

        assertEquals(listOf("A POST /v1/moedas"), pedidos, "o segundo item não sai com a credencial de B")
        assertTrue(repo.stateOf("local-1").isSynced)
        assertTrue(repo.stateOf("local-2").isUntriedPending)
    }

    @Test
    fun `repeticao depois do 401 nao sai com a conta que entrou`() = runTest {
        entrar("A")
        val api = api(tokens = { forcado -> if (forcado) "B" else "A" }) { respond("", HttpStatusCode.Unauthorized) }
        val repo = repo(api)
        val fila = fila(api)
        repo.mirror.putDirty(Moeda("local-1", "um"), SyncOpType.CREATE)
        fila.foto("f1")
        repo.drainOutbox()
        fila.drainNow()
        assertEquals(listOf("A POST /v1/moedas", "A POST /v1/fotos"), pedidos)
        assertTrue(repo.stateOf("local-1").isUntriedPending)
        assertTrue(fila.stateOf("f1").isUntriedPending)
    }

    @Test
    fun `a lista de B nao entra no espelho de A`() = runTest {
        entrar("A")
        val repo = repo(api { lista(Moeda("b1", "de B")) })
        repo.mirror.putClean(Moeda("a1", "de A"))
        sessao = "B"
        assertFalse(repo.refresh())
        assertIs<DomainResult.Error>(repo.refreshPage())
        assertEquals(listOf("a1"), repo.getAllCached().map { it.id })
        assertTrue(pedidos.isEmpty())
    }

    @Test
    fun `troca de titular com a lista em voo nao grava nada`() = runTest {
        entrar("A")
        val solta = CompletableDeferred<Unit>()
        val repo = repo(api { solta.await(); lista(Moeda("a1", "de A")) })
        val leitura = async { repo.refresh() }
        runCurrent()
        entrar("B")
        solta.complete(Unit)
        assertFalse(leitura.await())
        assertTrue(repo.getAllCached().isEmpty())
    }

    @Test
    fun `envio disparado pela tela com a sessao de outra conta nao sai`() = runTest {
        entrar("A")
        sessao = "B"
        val api = api { criada(it) }
        val formulario = repo(api).create(Moeda("", "x"))
        assertTrue(assertIs<DomainResult.Error>(formulario).isAccountChanged)
        assertTrue(store.getDirty("moeda").isEmpty(), "o formulário segue aberto; nada vai para a fila de A")

        val toque = repo(api, RestWriteMode.LocalFirst).create(Moeda("", "y"))
        assertTrue(toque.isSuccess)
        assertTrue(assertNotNull(toque.getOrNull()).let { repo(api).stateOf(it.id) }.isUntriedPending)
        assertTrue(pedidos.isEmpty())
    }

    @Test
    fun `resposta de criacao que chega depois da troca nao entra no espelho de quem entrou`() = runTest {
        entrar("A")
        val solta = CompletableDeferred<Unit>()
        val repo = repo(api { req -> solta.await(); criada(req) })
        val salvar = async { repo.create(Moeda("", "x")) }
        runCurrent()
        entrar("B")
        solta.complete(Unit)
        assertTrue(salvar.await().isSuccess)
        assertTrue(repo.getAllCached().isEmpty())
    }

    @Test
    fun `primeira abertura com a sessao restaurada no primeiro pedido envia normalmente`() = runTest {
        store.setAccountScope("A") // o escopo volta do aparelho; a sessão só carrega quando alguém pede o token
        val repo = repo(api(tokens = { sessao ?: "A".also { sessao = it } }) { req ->
            if (req.method == HttpMethod.Get) lista(Moeda("srv-um", "um")) else criada(req)
        })
        repo.mirror.putDirty(Moeda("local-1", "um"), SyncOpType.CREATE)
        assertTrue(RestCrudSyncEngine(listOf(repo), ConnectivityObserver(), store = store).syncNow())
        assertEquals(listOf("srv-um"), repo.getAllCached().map { it.id })
    }

    @Test
    fun `app que nao informa a conta da sessao segue enviando`() = runTest {
        entrar("A")
        sessao = "qualquer"
        val repo = repo(api(confereConta = false) { criada(it) })
        repo.mirror.putDirty(Moeda("local-1", "um"), SyncOpType.CREATE)
        repo.drainOutbox()
        assertTrue(repo.stateOf("local-1").isSynced)
    }

    // -- Conta que muda enquanto a escrita espera a vez ---------------------

    /** Segura a 1ª escrita no servidor, deixa [escrita] esperando a vez dela, troca A por B e solta. */
    private suspend fun TestScope.trocaDeContaNaEspera(
        modo: RestWriteMode,
        escrita: suspend OfflineFirstRestRepository<Moeda>.() -> DomainResult<*>,
    ): Pair<DomainResult<*>, OfflineFirstRestRepository<Moeda>> {
        val solta = CompletableDeferred<Unit>()
        // Sem a conferência da credencial: a captura do titular tem de bastar.
        val repo = repo(api(confereConta = false) { solta.await(); respond("""{"id":"a1","nome":"x"}""", HttpStatusCode.OK, json) }, modo)
        entrar("B")
        repo.mirror.putClean(Moeda("a2", "de B"))
        entrar("A")
        repo.mirror.putClean(Moeda("a1", "um"))
        repo.mirror.putClean(Moeda("a2", "dois"))
        val primeira = async { repo.update(Moeda("a1", "um novo")) }
        runCurrent()
        val segunda = async { repo.escrita() }
        runCurrent()
        entrar("B")
        solta.complete(Unit)
        primeira.await()
        val r = segunda.await()
        assertEquals(listOf("A PUT /v1/moedas/a1"), pedidos, "a segunda nao sai com a credencial de B")
        assertEquals("de B", repo.getCached("a2")?.nome)
        assertTrue(repo.mirror.dirtyRows().isEmpty(), "nada entra na fila de B")
        return r to repo
    }

    @Test
    fun `edicao que esperava a vez nao sai em nome de quem entrou`() = runTest {
        val (r, _) = trocaDeContaNaEspera(RestWriteMode.OnlineFirst) { update(Moeda("a2", "dois novo")) }
        assertTrue(assertIs<DomainResult.Error>(r).isAccountChanged)
        assertEquals("Session expired.", r.message, "no idioma da tela")
    }

    @Test
    fun `edicao ja guardada que esperava a vez fica na fila do dono`() = runTest {
        val (r, repo) = trocaDeContaNaEspera(RestWriteMode.LocalFirst) { update(Moeda("a2", "dois novo")) }
        assertEquals("dois novo", assertIs<Moeda>(r.getOrNull()).nome, "devolve o que a pessoa gravou, nao o de B")
        entrar("A")
        assertEquals("dois novo", repo.getCached("a2")?.nome)
        assertTrue(repo.stateOf("a2").isUntriedPending)
    }

    @Test
    fun `exclusao que esperava a vez nao exclui em nome de quem entrou`() = runTest {
        for (modo in RestWriteMode.entries) {
            pedidos.clear()
            val (r, _) = trocaDeContaNaEspera(modo) { delete("a2") }
            assertTrue(assertIs<DomainResult.Error>(r).isAccountChanged, "$modo")
        }
    }

    @Test
    fun `exclusao cuja resposta chega depois da troca nao diz que deu certo`() = runTest {
        for (status in listOf(HttpStatusCode.NoContent, HttpStatusCode.NotFound, HttpStatusCode.BadGateway)) {
            entrar("A")
            val solta = CompletableDeferred<Unit>()
            val repo = repo(api { solta.await(); respond("", status) })
            repo.mirror.putClean(Moeda("a1", "um"))
            val excluir = async { repo.delete("a1") }
            runCurrent()
            entrar("B")
            solta.complete(Unit)
            assertTrue(assertIs<DomainResult.Error>(excluir.await()).isAccountChanged, "status ${status.value}")
            assertTrue(repo.mirror.dirtyRows().isEmpty())
        }
    }

    @Test
    fun `foto guardada durante a troca de conta nao cai na fila de quem entrou`() = runTest {
        entrar("A")
        val solta = CompletableDeferred<Unit>()
        val lento = object : BlobStore by blobs {
            override suspend fun write(id: String, bytes: ByteArray): Boolean { solta.await(); return blobs.write(id, bytes) }
        }
        val fila = RestUploadOutbox(api { criada(it) }, store, lento, nowMillis = { 0L }, isMetered = { false })
        val guardar = async { fila.enqueue(byteArrayOf(1), "a.jpg", "image/jpeg", "/v1/fotos", id = "f1") }
        runCurrent()
        entrar("B")
        solta.complete(Unit)
        assertIs<UploadEnqueueResult.Rejected>(guardar.await())
        assertTrue(fila.pending().isEmpty())
        assertTrue(blobs.ids().isEmpty(), "o arquivo nao fica orfao")
    }

    @Test
    fun `foto lida do disco durante a troca de conta nao sai`() = runTest {
        entrar("A")
        val lendo = CompletableDeferred<Unit>()
        val solta = CompletableDeferred<Unit>()
        val lento = object : BlobStore by blobs {
            override suspend fun read(id: String): ByteArray? { lendo.complete(Unit); solta.await(); return blobs.read(id) }
        }
        val fila = RestUploadOutbox(api(confereConta = false) { criada(it) }, store, lento, nowMillis = { 0L }, isMetered = { false })
        fila.foto("f1")
        val ciclo = async { fila.drainNow() }
        lendo.await()
        entrar("B")
        solta.complete(Unit)
        assertTrue(ciclo.await().paused)
        assertTrue(pedidos.isEmpty())
    }

    @Test
    fun `descartar foto que esperava a vez nao descarta a de quem entrou`() = runTest {
        entrar("B")
        val solta = CompletableDeferred<Unit>()
        var segurar = false
        val lento = object : BlobStore by blobs {
            override suspend fun write(id: String, bytes: ByteArray): Boolean {
                if (segurar) solta.await()
                return blobs.write(id, bytes)
            }
        }
        val fila = RestUploadOutbox(api { criada(it) }, store, lento, nowMillis = { 0L }, isMetered = { false })
        fila.foto("perfil")
        entrar("A")
        segurar = true
        val outra = async { fila.enqueue(byteArrayOf(1), "a.jpg", "image/jpeg", "/v1/fotos", id = "f1") }
        runCurrent()
        val descarte = async { fila.discard("perfil") }
        runCurrent()
        entrar("B")
        solta.complete(Unit)
        outra.await()
        assertFalse(descarte.await())
        assertEquals(listOf("perfil"), fila.pending().map { it.model.id })
    }

    // -- Sem credencial agora ----------------------------------------------

    @Test
    fun `sem credencial e com o dono ativo a escrita entra na fila`() = runTest {
        entrar("A")
        val repo = repo(api { req -> if (req.method == HttpMethod.Delete) respond("", HttpStatusCode.NoContent) else criada(req) })
        repo.mirror.putClean(Moeda("a1", "um"))
        repo.mirror.putClean(Moeda("a2", "dois"))
        sessao = null

        val nova = assertNotNull(repo.create(Moeda("", "nova")).getOrNull())
        assertTrue(repo.update(Moeda("a1", "um novo")).isSuccess)
        assertTrue(repo.delete("a2").isSuccess)
        assertTrue(pedidos.isEmpty())
        assertTrue(repo.stateOf(nova.id).isUntriedPending, "nao conta tentativa")
        assertTrue(repo.stateOf("a1").isUntriedPending)
        assertTrue(repo.getAllCached().none { it.id == "a2" })
        repo.drainOutbox()
        assertEquals(3, repo.mirror.drainableRows().size)
        assertTrue(repo.stateOf("a1").isUntriedPending)

        sessao = "A"
        repo.drainOutbox()
        assertTrue(repo.mirror.dirtyRows().isEmpty())
        assertEquals(3, pedidos.size)
    }

    @Test
    fun `refresh sem credencial depois do 401 guarda a escrita e a foto`() = runTest {
        entrar("A")
        var renova = false
        val api = api(tokens = { forcado -> if (forcado && !renova) null else "A" }) { req ->
            if (renova) criada(req) else respond("", HttpStatusCode.Unauthorized)
        }
        val repo = repo(api)
        val fila = fila(api)
        val nova = assertNotNull(repo.create(Moeda("", "nova")).getOrNull())
        assertTrue(repo.stateOf(nova.id).isUntriedPending)
        fila.foto("f1")
        assertTrue(fila.drainNow().paused)
        assertTrue(fila.stateOf("f1").isUntriedPending)
        renova = true
        repo.drainOutbox()
        fila.drainNow()
        assertTrue(repo.mirror.dirtyRows().isEmpty())
        assertTrue(fila.pending().isEmpty())
    }

    @Test
    fun `fila sem dono declarado nao sai quando a conta e conferida`() = runTest {
        sessao = "B"
        val api = api { criada(it) }
        val repo = repo(api, RestWriteMode.LocalFirst)
        val fila = fila(api)
        assertTrue(repo.create(Moeda("", "x")).isSuccess)
        fila.foto("f1")
        repo.drainOutbox()
        assertTrue(fila.drainNow().paused)
        assertTrue(pedidos.isEmpty())
        assertEquals(1, repo.mirror.drainableRows().size)

        val semConferir = repo(api(confereConta = false) { criada(it) }, RestWriteMode.LocalFirst)
        semConferir.drainOutbox()
        assertEquals(1, pedidos.size, "app de uma conta so segue enviando")
    }

    // -- 429 compartilhado --------------------------------------------------

    @Test
    fun `o 429 de um segura os outros da mesma conta e o download da lista`() = runTest {
        entrar("A")
        val api = api { req -> if (req.method == HttpMethod.Get) lista() else devagar("60") }
        val fila = fila(api) { currentTime }
        val repo = repo(api) { currentTime }
        repo.mirror.putDirty(Moeda("local-1", "um"), SyncOpType.CREATE)
        fila.foto("f1")
        fila.drainNow()
        repo.drainOutbox()
        assertFalse(repo.refresh())
        assertEquals(listOf("A POST /v1/fotos"), pedidos)
        assertNotNull(repo.rateLimitPause.value)

        entrar("B")
        assertTrue(repo.refresh(), "a pausa e da conta A")
        entrar("A")
        advanceTimeBy(60_000L)
        assertTrue(repo.refresh())
        assertEquals(3, pedidos.size)
    }

    @Test
    fun `o 429 da lista pausa e o motor volta uma vez so`() = runTest {
        entrar("A")
        var livre = false
        val api = api { req -> if (!livre) devagar("60") else if (req.method == HttpMethod.Get) lista() else criada(req) }
        val repo = repo(api) { currentTime }
        val fila = fila(api) { currentTime }
        RestCrudSyncEngine(listOf(repo, fila), ConnectivityObserver(), backgroundScope, store = store).start()
        runCurrent()
        assertEquals(listOf("A GET /v1/moedas"), pedidos)
        fila.foto("f1")
        assertTrue(fila.drainNow().paused)
        livre = true
        advanceTimeBy(60_001L)
        runCurrent()
        assertEquals(listOf("A GET /v1/moedas", "A POST /v1/fotos", "A GET /v1/moedas"), pedidos, "um ciclo, nao um por participante")
    }

    /** Motor ligado, uma foto na fila e a 1ª tentativa já recusada com 60 s de espera. */
    private suspend fun TestScope.filaEmEspera(relogio: () -> Long): Pair<RestUploadOutbox, OfflineFirstRestRepository<Moeda>> {
        entrar("A")
        var recusas = 1
        val api = api { req ->
            if (req.url.encodedPath == "/v1/fotos" && recusas-- > 0) devagar("60")
            else if (req.method == HttpMethod.Get) respond("{}", HttpStatusCode.OK, json) else criada(req)
        }
        val fila = fila(api, relogio)
        val repo = repo(api, agora = relogio)
        fila.foto("f1")
        RestCrudSyncEngine(listOf(fila), ConnectivityObserver(), backgroundScope, store = store).start()
        runCurrent()
        assertEquals(listOf("A POST /v1/fotos"), pedidos)
        return fila to repo
    }

    @Test
    fun `espera encerrada por outro pedido aceito ainda solta a fila`() = runTest {
        // Com o aparelho dormindo, o relógio anda e o despertar da corrotina não.
        var dormiu = 0L
        val (fila, repo) = filaEmEspera { currentTime + dormiu }
        dormiu = 61_000L
        repo.refreshPage()
        assertNull(fila.rateLimitPause.value, "o pedido da tela encerrou a espera")
        runCurrent()
        assertTrue(fila.pending().isEmpty(), "$pedidos")
        advanceTimeBy(120_000L)
        assertEquals(3, pedidos.size, "um ciclo so: $pedidos")
    }

    @Test
    fun `acordar antes da hora espera o que falta e solta a fila`() = runTest {
        var atraso = 0L
        val (fila, _) = filaEmEspera { currentTime - atraso }
        atraso = 10_000L
        advanceTimeBy(60_001L)
        assertEquals(1, pedidos.size, "ainda dentro da espera")
        advanceTimeBy(10_000L)
        runCurrent()
        assertTrue(fila.pending().isEmpty(), "$pedidos")
    }

    @Test
    fun `escrita da tela durante a espera guarda na fila sem ir a rede`() = runTest {
        entrar("A")
        val repo = repo(api { devagar("60") }) { currentTime }
        repo.mirror.putClean(Moeda("a1", "um"))
        repo.mirror.putClean(Moeda("a2", "dois"))
        assertTrue(repo.create(Moeda("", "x")).isSuccess)
        assertEquals(1, pedidos.size)
        assertTrue(repo.create(Moeda("", "y")).isSuccess)
        assertTrue(repo.update(Moeda("a1", "um novo")).isSuccess)
        assertTrue(repo.delete("a2").isSuccess)
        assertEquals(1, pedidos.size, "$pedidos")
        assertEquals(4, repo.mirror.drainableRows().size)
        assertEquals("um novo", repo.getCached("a1")?.nome)
        assertTrue(repo.getAllCached().none { it.id == "a2" })
    }

    // -- Linha que saiu durante o envio ------------------------------------

    @Test
    fun `foto descartada durante o envio nao volta quando o servidor falha`() = runTest {
        for (status in listOf(HttpStatusCode.ServiceUnavailable, HttpStatusCode.TooManyRequests, HttpStatusCode.BadRequest)) {
            entrar("conta-${status.value}")
            val chegou = CompletableDeferred<Unit>()
            val solta = CompletableDeferred<Unit>()
            val fila = fila(api { chegou.complete(Unit); solta.await(); respond("", status) })
            fila.foto("f${status.value}")
            val ciclo = async { fila.drainNow() }
            chegou.await()
            assertTrue(fila.discard("f${status.value}"))
            solta.complete(Unit)
            ciclo.await()
            assertTrue(fila.pending().isEmpty(), "status ${status.value}")
            assertNull(store.getByHandle(DEFAULT_UPLOAD_ENTITY, "f${status.value}"))
        }
    }

    @Test
    fun `trocar o so no Wi-Fi durante o envio que falha nao e desfeito`() = runTest {
        entrar("A")
        val chegou = CompletableDeferred<Unit>()
        val solta = CompletableDeferred<Unit>()
        val fila = fila(api { chegou.complete(Unit); solta.await(); respond("", HttpStatusCode.BadGateway) })
        fila.foto("f1")
        val ciclo = async { fila.drainNow() }
        chegou.await()
        fila.setWifiOnly("f1", true)
        solta.complete(Unit)
        ciclo.await()
        val linha = fila.pending().single()
        assertTrue(linha.model.wifiOnly)
        assertTrue(linha.model.nextAttemptAtMillis > 0L)
    }

    @Test
    fun `registro tirado do aparelho durante o envio nao volta`() = runTest {
        for (status in listOf(HttpStatusCode.OK, HttpStatusCode.BadGateway, HttpStatusCode.TooManyRequests)) {
            entrar("conta-${status.value}")
            val chegou = CompletableDeferred<Unit>()
            val solta = CompletableDeferred<Unit>()
            val repo = repo(
                api {
                    chegou.complete(Unit)
                    solta.await()
                    respond("""{"id":"a1","nome":"nova"}""", status, json)
                },
            )
            repo.mirror.putClean(Moeda("a1", "velha"))
            val salvar = async { repo.update(Moeda("a1", "nova")) }
            chegou.await()
            repo.mirror.removeHard("a1")
            solta.complete(Unit)
            salvar.await()
            assertNull(repo.mirror.rowFor("a1"), "status ${status.value}")

            repo.mirror.putDirty(Moeda("local-9", "nove"), SyncOpType.CREATE)
            repo.mirror.removeHard("local-9")
            repo.drainOutbox()
            assertNull(repo.mirror.rowFor("local-9"))
        }
    }

    @Test
    fun `edicao que esperava a vez nao recria registro que saiu do aparelho`() = runTest {
        for (status in listOf(HttpStatusCode.TooManyRequests, HttpStatusCode.BadGateway)) {
            entrar("conta-${status.value}")
            val solta = CompletableDeferred<Unit>()
            val repo = repo(api { solta.await(); respond("", status) })
            repo.mirror.putClean(Moeda("a1", "um"))
            repo.mirror.putClean(Moeda("a2", "dois"))
            val primeira = async { repo.update(Moeda("a1", "um novo")) }
            runCurrent()
            val segunda = async { repo.update(Moeda("a2", "dois novo")) }
            runCurrent()
            repo.mirror.removeHard("a2")
            solta.complete(Unit)
            primeira.await()
            assertIs<DomainResult.Error>(segunda.await(), "nada foi guardado: nao e sucesso (${status.value})")
            assertNull(repo.mirror.rowFor("a2"), "status ${status.value}")
        }
    }

    // -- Lista em voo ------------------------------------------------------

    @Test
    fun `o que foi confirmado durante a leitura da lista fica e o excluido em outro aparelho sai na seguinte`() = runTest {
        entrar("A")
        var segurar: CompletableDeferred<Unit>? = CompletableDeferred()
        var naLista = arrayOf(Moeda("a1", "um"), Moeda("a2", "dois antigo"), Moeda("a3", "tres"))
        val repo = repo(
            api { req ->
                when (req.method) {
                    HttpMethod.Get -> { segurar?.await(); lista(*naLista) }
                    HttpMethod.Delete -> respond("", HttpStatusCode.NoContent)
                    HttpMethod.Put -> respond("""{"id":"a2","nome":"dois novo"}""", HttpStatusCode.OK, json)
                    else -> criada(req)
                }
            },
        )
        listOf("a1" to "um", "a2" to "dois antigo", "a3" to "tres", "a4" to "quatro")
            .forEach { (id, nome) -> repo.mirror.putClean(Moeda(id, nome)) }

        val leitura = async { repo.refresh() }
        runCurrent()
        repo.create(Moeda("", "nova")) // entra no servidor depois da foto que a lista tirou
        repo.update(Moeda("a2", "dois novo"))
        repo.delete("a3")
        segurar?.complete(Unit)
        assertTrue(leitura.await())

        assertEquals(
            mapOf("a1" to "um", "a2" to "dois novo", "srv-nova" to "nova"),
            repo.getAllCached().associate { it.id to it.nome },
            "a4 saiu de verdade; o confirmado no meio ficou como o servidor confirmou",
        )

        // Agora a lista é posterior a tudo: a nova foi excluída em outro aparelho e sai.
        segurar = null
        naLista = arrayOf(Moeda("a1", "um"), Moeda("a2", "dois novo"))
        assertTrue(repo.refresh())
        assertEquals(setOf("a1", "a2"), repo.getAllCached().map { it.id }.toSet())
    }

    @Test
    fun `item que estava na fila e subiu durante a leitura da lista nao some`() = runTest {
        entrar("A")
        val solta = CompletableDeferred<Unit>()
        val repo = repo(api { req -> if (req.method == HttpMethod.Get) { solta.await(); lista() } else criada(req) })
        repo.mirror.putDirty(Moeda("local-1", "rara"), SyncOpType.CREATE)
        val leitura = async { repo.refresh() }
        runCurrent()
        repo.drainOutbox()
        solta.complete(Unit)
        assertTrue(leitura.await())
        assertEquals("rara", repo.getCached("local-1")?.nome)
    }
}
