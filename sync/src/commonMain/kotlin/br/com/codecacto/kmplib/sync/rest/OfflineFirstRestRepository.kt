package br.com.codecacto.kmplib.sync.rest

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.core.util.KmpLibCoreInternalApi
import br.com.codecacto.kmplib.core.util.currentTimeMillis
import br.com.codecacto.kmplib.sync.SyncOpType
import br.com.codecacto.kmplib.sync.AccountChangedException
import br.com.codecacto.kmplib.sync.SyncStore
import br.com.codecacto.kmplib.sync.canPin
import br.com.codecacto.kmplib.sync.isOwnerChanging
import br.com.codecacto.kmplib.sync.ownerForWrite
import br.com.codecacto.kmplib.sync.pinnedTo
import br.com.codecacto.kmplib.sync.stillOwnedBy
import br.com.codecacto.kmplib.sync.db.Synced_entity
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.random.Random
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

/**
 * Descreve como uma entidade de domínio participa da CRUD offline-first REST — sem acoplar a lib ao
 * domínio (paralelo ao [SyncableEntity][br.com.codecacto.kmplib.sync.SyncableEntity] do engine
 * `/pull`+`/push`, mas para backends **REST-CRUD**). O app implementa uma instância por tipo.
 *
 * O modelo de domínio [T] é o que fica no espelho (payload). O corpo enviado ao backend ([encodeBody])
 * e a resposta lida dele ([decodeModel]/[decodeList]) podem ser DTOs de fio distintos — o app faz o
 * mapeamento aqui (ex.: `Empresa` ↔ `UpsertEmpresaRequest`/`EmpresaResponse`).
 *
 * @param T modelo de domínio (`@Serializable`).
 */
interface RestCrudEntity<T : Any> {
    /** Nome lógico estável da entidade (chave no espelho). Ex.: "empresa". */
    val name: String

    /** Serializer kotlinx do modelo — usado para o `payload_json` do espelho. */
    val serializer: KSerializer<T>

    /** Id canônico do modelo (server id quando sincronizado; client id offline). */
    fun idOf(model: T): String

    /** Corpo JSON para `POST` (create) e `PUT` (update). Tipicamente o "upsert" do app. */
    fun encodeBody(model: T): String

    /** Decodifica a resposta (item) do servidor em modelo de domínio. */
    fun decodeModel(body: String): T

    /** Decodifica a resposta de lista do servidor em modelos de domínio. */
    fun decodeList(body: String): List<T>

    /**
     * Decodifica a resposta de lista **com os metadados de paginação** do envelope
     * (`PageResponse { data, page, size, total }`) num [RestPage]. É o que permite o
     * [OfflineFirstRestRepository.refresh] **paginar o dataset COMPLETO** antes de reconciliar: no
     * offline-first o espelho local precisa conter TODOS os registros (senão o app não funciona
     * offline e o `deleteHard` da [RestEntityMirror.reconcile] apagaria tudo além da 1ª página).
     *
     * **Retrocompatível:** o default deriva de [decodeList] com metadados **desconhecidos** (`null`).
     * Nesse caso o `refresh` ainda pagina, parando quando uma página vem **incompleta**
     * (`items.size < size`) — o que basta para backends que devolvem `?page=&size=` corretamente.
     * Descritores cujo backend expõe o envelope devem **sobrescrever** para também devolver
     * `page`/`size`/`total`, habilitando a parada precisa por `total` (e evitando 1 GET extra).
     */
    fun decodePage(body: String): RestPage<T> = RestPage(items = decodeList(body))

    /**
     * Produz a instância local para um create **offline**: aplica o [clientId] gerado e quaisquer
     * timestamps provisórios (`createdAt`/`updatedAt`). O id migra para o do servidor no drain.
     */
    fun withLocalId(model: T, clientId: String): T

    /**
     * Aplica um id ao modelo. Usado quando o app opera um registro pelo **handle** que carregou na
     * navegação e o id já migrou para o do servidor: a lib normaliza o modelo para o id canônico
     * antes de falar com a rede.
     *
     * Default: delega a [withLocalId] — que já é exatamente "copie o modelo com este id". Sobrescreva
     * só se aplicar um client id envolver algo a mais (ex.: carimbar `createdAt` provisório).
     */
    fun withId(model: T, id: String): T = withLocalId(model, id)

    /**
     * Remapeia as **FKs pendentes** do modelo antes do push (clientId local do pai → serverId), a
     * partir do [remap] acumulado no ciclo de sync. Ex.: um lançamento criado offline referencia uma
     * empresa também criada offline — quando a empresa é confirmada, seu clientId vira serverId e este
     * hook corrige a FK antes de enviar o lançamento. Default: identidade (entidade sem FKs).
     *
     * **Desde a 2.93.0 o [remap] recebido também enxerga o remap DURÁVEL** (mapeamentos de ciclos
     * anteriores e de outras execuções do app), não só o do ciclo corrente — e, mesmo quando este
     * hook não é implementado, o corpo enviado passa por uma tradução genérica
     * ([RestPayloadRemap]). Nenhum app precisa mudar para receber a correção.
     */
    fun remapRefs(model: T, remap: Map<String, String>): T = model
}

/**
 * Uma página de uma resposta de lista REST-CRUD: os [items] já decodificados + os metadados de
 * paginação do envelope (`PageResponse { data, page, size, total }`), quando o backend os expõe.
 * Devolvido por [RestCrudEntity.decodePage] para o [OfflineFirstRestRepository] paginar o dataset
 * completo (refresh) ou dirigir uma paginação server-side pura ([OfflineFirstRestRepository.refreshPage]).
 *
 * @param items itens desta página (o `.data` do envelope, já como modelo de domínio).
 * @param page número 1-based desta página (`null` se o descriptor não expõe — cai no fallback por tamanho).
 * @param size tamanho de página **do servidor** (`null` se desconhecido).
 * @param total total de registros no servidor (`null` se desconhecido).
 */
data class RestPage<T>(
    val items: List<T>,
    val page: Int? = null,
    val size: Int? = null,
    val total: Long? = null,
) {
    /**
     * `true`/`false` se há mais páginas depois desta (requer [page]/[size]/[total]); `null` se os
     * metadados não vieram no envelope (paginação por tamanho de página).
     */
    val hasNextPage: Boolean?
        get() = if (page != null && size != null && total != null) page.toLong() * size < total else null
}

/**
 * **Repositório genérico offline-first sobre um backend REST-CRUD.** Peça de topo do bloco promovido na
 * kmplib 2.63.0 (piloto MinhasHoras da Onda 3), reusável pelos ~14 apps que migram Firestore → backend
 * REST-CRUD central e precisavam reescrever esta camada à mão.
 *
 * - **Leitura** serve do **espelho local** ([RestEntityMirror]/SQLDelight) — funciona offline; a UI
 *   nunca espera rede.
 * - **Escrita otimista + sync:** [create]/[update]/[delete] — ver [RestWriteMode] para os dois
 *   caminhos ([RestWriteMode.OnlineFirst], default, e [RestWriteMode.LocalFirst]).
 * - **Reconciliação por GET** ([refresh]) e **remap de FK** (id temporário local → id do servidor) no
 *   [drainOutbox], via [RestCrudEntity.remapRefs].
 *
 * ### A escrita NUNCA some (2.91.0 — GAP-KL-M-RESTCRUD-LOCALFIRST)
 * Até a 2.90.0 só a falha de **transporte** (código sentinela [DomainResult.OFFLINE_CODE]) caía na
 * outbox: com rede presente e servidor respondendo **5xx/timeout**, a escrita do usuário
 * **desaparecia**. Agora toda falha é classificada ([classifyRestFailure]):
 *
 * | Falha | O que acontece com a escrita |
 * |---|---|
 * | transporte / 5xx / 408 / 401 pós-refresh | vai para a **outbox** e retenta (devolve `Success`) |
 * | 429 | vai para a **outbox** sem contar tentativa, e a fila inteira espera o `Retry-After` (2.404.0) |
 * | sessão de outra conta | o pedido não sai ([DomainApiClient.boundTo]); a fila fica como está (2.404.0) |
 * | 4xx de validação / 403 / 404 | `OnlineFirst`: nada persistido, devolve `Error` (o formulário corrige) · `LocalFirst`: linha fica [RestRowState.Failed], com o erro **preservado e visível** |
 * | **402** | `DomainResult.Quota` (Paywall) — semântica intacta |
 *
 * ### O registro criado offline sobe como CREATE (2.92.0 — GAP-KL-M-RESTCRUD-PENDINGOP)
 * A operação pendente de uma linha é derivada do **estado dela** ([resolveOutboxOp]), não da última
 * chamada: enquanto `server_id == null` a linha **nunca existiu no servidor**, então `update()` só
 * troca o payload (a operação segue `CREATE`) e `delete()` a apaga **localmente**, sem tocar a rede.
 * Antes, o primeiro `update()` sobre um registro criado offline trocava `CREATE` por `UPDATE` e o
 * drain fazia `PUT /…/local-…` → **404** → linha marcada como recusada: a execução offline inteira
 * (iniciar a rota sem rede e marcar embarques) nunca subia. O drain **cura** linhas já gravadas
 * assim por versões anteriores.
 *
 * ### O id migra; o handle do app, não (2.93.0 — GAP-KL-M-RESTCRUD-IDMIGRATION)
 * Um registro criado offline nasce com id local e ganha o id do servidor quando sincroniza. Até a
 * 2.92.0 essa migração **quebrava tudo que apontasse para o id local**:
 * - a tela aberta com o id local (congelado no back stack) passava a consultar uma linha que já não
 *   existia — no "Todos a Bordo", as telas de execução mostravam "nenhum passageiro" e a conferência
 *   final calculava sobre lista vazia, dando "Tudo certo!" com as crianças ainda no veículo;
 * - um **filho** que não drenasse no mesmo ciclo do pai subia a FK com o id local (o remap vivia
 *   numa variável do ciclo), o backend recusava por `FOREIGN KEY`/UUID, a recusa era **terminal** e
 *   o registro ficava `Failed` para sempre — perda definitiva de dado.
 *
 * Agora: `client_id` é a **âncora permanente** da linha (nunca é sobrescrito pelo id do servidor) e
 * toda leitura/escrita aceita **handle** — o id que o app recebeu no [create] continua valendo para
 * [observeById]/[getCached]/[stateOf]/[update]/[delete] depois da migração. A tradução
 * `clientId → serverId` é gravada de forma **durável** no instante da migração, então sobrevive a
 * ciclos, a drenagem parcial e a reinício de processo. Para correlacionar **filhos**, use
 * [observeCanonicalId] (reativo) ou [ids]`.same(...)`.
 *
 * ### Estado por linha (a UI não precisa de overlay próprio)
 * [observeAllWithState]/[stateOf] expõem `pendente / falhou / sincronizado` por registro
 * ([RestRowState]); [requeueFailed]/[discardFailed] resolvem a linha recusada. Antes disso cada app
 * inventava um overlay em memória — que morria com o processo, levando junto a escrita recusada.
 *
 * ### O histórico de recusa sobrevive ao toque seguinte (2.94.0 — GAP-KL-M-RESTCRUD-REJECTHISTORY)
 * O estado ATUAL da falha é (corretamente) limpo por uma escrita nova — a intenção nova substitui a
 * recusa. Mas o **histórico de entrega** (`attempts` e [RestRowState.rejection]) não: ele descreve a
 * entrega, não o conteúdo. Antes, um toque posterior zerava tudo e a linha voltava a ser
 * indistinguível de uma pendência nova legítima, que o app dá por boa: no "Todos a Bordo", um
 * registro recusado pelo servidor e tocado de novo **sem sinal** virava "Tudo certo!" na conferência.
 * Use [hasDeliveryTrouble] para decidir o que pode ser dado por bom.
 *
 * ### Padrão de uso (composição — recomendado)
 * O app **compõe** este repositório dentro do seu repositório de domínio (que implementa a interface
 * usada pelos ViewModels) e traduz [DomainResult] → `Result`/exceções do app (ex.: `Quota` →
 * `QuotaException`). Endpoints **custom** (ex.: `PATCH /.../status`) usam [mirror] + o [DomainApiClient]
 * diretamente. Registre no [RestCrudSyncEngine] passando os repositórios **na ordem de dependência**
 * (pais primeiro), para o remap de FK fluir.
 *
 * @param api cliente REST de domínio (Bearer Firebase + 401-refresh + 402→quota).
 * @param descriptor descritor da entidade (mapeamento domínio ↔ fio).
 * @param store espelho local (SQLDelight) — 1 por app, compartilhado entre entidades.
 * @param collectionPath caminho da coleção (sem barra final). Ex.: "/v1/empresas".
 * @param json Json tolerante do espelho (default [restMirrorJson]).
 * @param clientIdFactory gerador de id local para create offline (default [newRestClientId]).
 * @param refreshPageSize tamanho de página usado pelo [refresh] paginado (`?size=`). Default
 *   [DEFAULT_REFRESH_PAGE_SIZE] = teto do contrato REST-CRUD (100). **Não deve exceder o máximo de
 *   página do backend** (senão o servidor clampa e a parada por "página incompleta" dispararia cedo).
 * @param writeMode caminho da escrita — ver [RestWriteMode]. Default [RestWriteMode.OnlineFirst]
 *   (compatível). Use [RestWriteMode.LocalFirst] quando o toque do usuário **é o registro**.
 * @param nowMillis relógio (injetável para teste).
 */
open class OfflineFirstRestRepository<T : Any>(
    protected val api: DomainApiClient,
    protected val descriptor: RestCrudEntity<T>,
    protected val store: SyncStore,
    protected val collectionPath: String,
    protected val json: Json = restMirrorJson,
    private val clientIdFactory: () -> String = ::newRestClientId,
    protected val refreshPageSize: Int = DEFAULT_REFRESH_PAGE_SIZE,
    protected val writeMode: RestWriteMode = RestWriteMode.OnlineFirst,
    private val nowMillis: () -> Long = ::currentTimeMillis,
) : RestCrudSyncParticipant {

    /**
     * Limite de requisições do servidor (429, 2.404.0), dividido com os outros participantes do mesmo servidor e
     * conta. Durante a espera a escrita vai direto para a fila e o [refresh] não sai. [getById] e [refreshPage], que a
     * pessoa está olhando, saem.
     */
    private val rateLimit = RateLimitGate.of(api, store)

    override val rateLimitPause: StateFlow<RestSyncPause?> get() = rateLimit.pause

    /** Espelho local da entidade — exposto para os endpoints custom do app reconciliarem o cache. */
    val mirror: RestEntityMirror<T> = RestEntityMirror(
        name = descriptor.name,
        store = store,
        serializer = descriptor.serializer,
        idOf = descriptor::idOf,
        json = json,
    )

    /**
     * Tradutor de identidade (`id local ⇄ id do servidor`) — use no lugar de `==` ao comparar ids que
     * podem ter migrado (tipicamente a **FK de um filho** contra o handle do pai). Ver [RestIdResolver].
     */
    val ids: RestIdResolver = RestIdResolver(store)

    /**
     * **Um envio por vez, por repositório** (2.328.0 — auditoria de ordem). A escrita direta do modo
     * local-first e a drenagem da outbox disputavam a mesma linha: duas versões do mesmo registro em
     * voo chegam ao servidor em qualquer ordem, e a antiga podia sobrescrever a nova. Com o envio
     * serializado (e sempre do estado CORRENTE da linha, relido sob a trava), a ordem de chegada é a
     * ordem de gravação. Gravar no espelho NÃO espera a trava — o toque da pessoa salva na hora.
     */
    private val sendLock = Mutex()

    private val collection: String = "/" + collectionPath.trim('/')
    protected fun itemPath(id: String): String = "$collection/$id"

    /** Caminho da coleção com paginação (`?page=&size=`) — teto do contrato: `size` 1..100. */
    protected fun pagedPath(page: Int, size: Int): String {
        val sep = if (collection.contains('?')) '&' else '?'
        return "$collection${sep}page=$page&size=$size"
    }

    // -- Leitura (espelho, offline) ----------------------------------------

    fun observeAll(): Flow<List<T>> = mirror.observeVisible()

    /**
     * Observa um registro pelo seu **handle estável** — o id que o app recebeu no [create] e carrega
     * na navegação. Continua emitindo o mesmo registro **depois** de o id migrar de local para
     * servidor (2.93.0); antes, a tela aberta com um id local esvaziava no meio do uso, assim que o
     * drain migrava o id.
     */
    fun observeById(id: String): Flow<T?> = mirror.observeVisibleById(id)

    /** `null` durante a troca de conta: o que há no espelho ainda é de quem saiu. */
    fun getCached(id: String): T? = if (store.isOwnerChanging) null else mirror.get(id)

    /** Vazia durante a troca de conta. Quem age sobre o vazio (reagendar lembrete) espera a troca antes de ler. */
    fun getAllCached(): List<T> = if (store.isOwnerChanging) emptyList() else mirror.getVisible()

    // -- Identidade estável (2.93.0) ---------------------------------------

    /**
     * Id **canônico** de um handle: o id do servidor quando o registro já subiu, o id local enquanto
     * não subiu.
     *
     * Use ao montar a URL de um endpoint **custom** do app (`PATCH /v1/rotas/{id}/encerrar`) e como
     * chave de correlação de **filhos** — o app nunca precisa saber *quando* a migração aconteceu,
     * só perguntar o id corrente.
     */
    fun canonicalId(handle: String): String = mirror.canonicalIdOf(handle)

    /**
     * [canonicalId] **reativo**: emite o handle enquanto o registro é só local e o id do servidor
     * assim que ele migra.
     *
     * Use para montar a **URL** de um endpoint custom (`PATCH /v1/rotas/{id}/encerrar`). Para
     * correlacionar **filhos**, use [observeChildren]/[observeHandles] — comparar a FK do filho por
     * igualdade com este id derruba metade da lista quando o drain é interrompido (ver [ids]).
     */
    fun observeCanonicalId(handle: String): Flow<String> = mirror.observeCanonicalId(handle)

    /**
     * **Conjunto de handles** do registro, reativo: emite `{handle}` enquanto ele só existe local e
     * `{handle, idDoServidor}` assim que o id migra.
     *
     * É o que se usa para correlacionar filhos sem perder metade da lista. A resolução roda no
     * dispatcher do [ids] (nunca na thread do coletor — consultar o remap é leitura de banco).
     *
     * ```kotlin
     * rotaRepo.observeHandles(rotaHandle).flatMapLatest { hs ->
     *     passageiroRepo.observeAll().map { l -> l.filter { it.rotaId in hs } }
     * }
     * ```
     */
    fun observeHandles(handle: String): Flow<Set<String>> =
        mirror.observeCanonicalId(handle)
            .map { canonico -> ids.handlesOf(handle) + ids.handlesOf(canonico) }
            .flowOn(ids.dispatcher)
            .distinctUntilChanged()

    /**
     * **Filhos deste registro, correlacionados por conjunto de handles** — o atalho para o padrão
     * que os ~14 apps da onda REST-CRUD reencontram.
     *
     * Resolve os dois problemas de uma vez:
     * 1. **id que migra:** reage à migração do pai (via [observeHandles]) e aceita a FK do filho em
     *    qualquer um dos dois estados. Enquanto o drain estiver interrompido, filhos já migrados
     *    (FK = id do servidor) e filhos ainda locais (FK = id local) **convivem** — comparar por
     *    igualdade com um dos dois derrubaria a outra metade;
     * 2. **thread:** a resolução acontece fora do contexto do coletor.
     *
     * ```kotlin
     * rotaRepo.observeChildren(rotaHandle, passageiroRepo.observeAll()) { it.rotaId }
     * ```
     *
     * @param handle id do pai como a tela o carrega (local ou do servidor).
     * @param children fluxo dos filhos (tipicamente `filhoRepo.observeAll()`).
     * @param refOf FK do filho para o pai (`null`/em branco = filho sem pai, filtrado fora).
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun <C> observeChildren(
        handle: String,
        children: Flow<List<C>>,
        refOf: (C) -> String?,
    ): Flow<List<C>> = observeHandles(handle).flatMapLatest { handles ->
        children.map { lista -> lista.filter { filho -> refOf(filho)?.let { it in handles } == true } }
    }

    // -- Estado de escrita por linha (2.91.0) ------------------------------

    /**
     * Espelho visível **com o estado de sync de cada linha** (`pendente / falhou / sincronizado`) —
     * é o que permite a lista mostrar "enviando…" e "não salvo" **sem overlay em memória** no app.
     */
    fun observeAllWithState(): Flow<List<RestRow<T>>> = mirror.observeVisibleWithState()

    /** Uma linha visível com o seu estado de sync. */
    fun observeByIdWithState(id: String): Flow<RestRow<T>?> = mirror.observeVisibleWithStateById(id)

    fun getAllCachedWithState(): List<RestRow<T>> = if (store.isOwnerChanging) emptyList() else mirror.getVisibleWithState()

    /** Estado de sync de uma linha (síncrono). [RestRowState.Synced] se ela não existe localmente. */
    fun stateOf(id: String): RestRowState = mirror.stateOf(id)

    /** Linhas que o servidor **recusou** (4xx terminal ou 402), com o erro preservado. */
    fun failedRows(): List<RestRow<T>> = mirror.failedRows()

    /**
     * Retry **explícito** de uma linha recusada: devolve-a à outbox drenável preservando o conteúdo
     * local. O envio acontece no próximo ciclo — chame `engine.syncNow()` em seguida para tentar já.
     *
     * @return `false` se não havia linha recusada com esse id.
     */
    fun requeueFailed(id: String): Boolean {
        if (!stateOf(id).isFailed) return false
        mirror.clearFailure(id)
        return true
    }

    /** Retry explícito de **todas** as linhas recusadas desta entidade. Devolve quantas voltaram à fila. */
    fun requeueAllFailed(): Int {
        val recusadas = mirror.failedRows().map { descriptor.idOf(it.model) }
        recusadas.forEach { mirror.clearFailure(it) }
        return recusadas.size
    }

    /**
     * Descarta uma escrita recusada (o usuário desistiu de corrigir): remove a linha local. Um
     * `create` recusado simplesmente some (nunca existiu no servidor); um `update`/`delete` recusado
     * volta na versão do servidor no próximo [refresh].
     *
     * @return `false` se não havia linha recusada com esse id.
     */
    fun discardFailed(id: String): Boolean {
        if (!stateOf(id).isFailed) return false
        mirror.removeHard(id)
        return true
    }

    /** Cache-first: se não estiver no espelho, busca por `GET {collection}/{id}`. */
    suspend fun getById(id: String): DomainResult<T?> {
        getCached(id)?.let { return DomainResult.Success(it) }
        return when (val r = api.forOwner(accountNow()).getJson(itemPath(canonicalId(id)))) {
            is DomainResult.Success -> DomainResult.Success(decodeOrNull(r.data))
            is DomainResult.Quota -> r
            is DomainResult.Error -> if (r.code == 404) DomainResult.Success(null) else r
        }
    }

    // -- Escrita otimista + sync -------------------------------------------

    /**
     * Cria o registro. Em [RestWriteMode.OnlineFirst] chama o servidor primeiro e grava LIMPO o que
     * ele devolveu; em [RestWriteMode.LocalFirst] grava na outbox **antes** de tocar a rede e
     * reconcilia depois. Em ambos, falha **retentável** (rede/5xx/timeout) fica na outbox e devolve
     * `Success` com o modelo local — a escrita nunca some.
     */
    suspend fun create(model: T): DomainResult<T> = gravarComo(id = null) { titular ->
        if (writeMode == RestWriteMode.LocalFirst) createLocalFirst(model, titular) else createOnlineFirst(model, titular)
    }

    /**
     * [block] em nome do dono do espelho, ou [ACCOUNT_CHANGED_CODE] sem gravar nada: a sessão já é de outra conta, a
     * troca está em andamento, ou há alguém logado e o espelho está sem dono. Registro novo ([id] nulo) espera um pouco
     * pela troca antes de ser recusado; o que já existia nunca passa para outra conta.
     */
    private suspend fun <R> gravarComo(id: String?, block: suspend (titular: String) -> DomainResult<R>): DomainResult<R> {
        val titular = store.ownerForWrite(descriptor.name, listOfNotNull(id), mayWait = id == null, requiresOwner = api.queueLacksOwner("")) ?: return contaMudou()
        return try {
            block(titular)
        } catch (_: AccountChangedException) {
            contaMudou()
        }
    }

    private suspend fun createOnlineFirst(model: T, titular: String): DomainResult<T> {
        val mirror = mirror.pinnedTo(titular)
        if (rateLimit.isPaused(titular)) return DomainResult.Success(guardarCriacao(mirror, model))
        return when (val r = api.writingAs(titular).postJson(collection, descriptor.encodeBody(model))) {
            is DomainResult.Success -> {
                rateLimit.onAccepted(titular)
                val saved = decodeOrNull(r.data) ?: return DomainResult.Error(INVALID_RESPONSE_CODE, INVALID_RESPONSE_MESSAGE)
                // O servidor já aceitou; só não se grava no espelho de quem entrou no meio do caminho.
                if (aindaTitular(titular)) mirror.putClean(saved)
                DomainResult.Success(saved)
            }
            is DomainResult.Quota -> r
            is DomainResult.Error -> if (podeEnfileirar(r, titular)) {
                // Rede ausente OU servidor instável: a escrita vai para a outbox e converge sozinha.
                val local = guardarCriacao(mirror, model)
                contarFalha(mirror, descriptor.idOf(local), titular, r)
                DomainResult.Success(local)
            } else {
                r // terminal/402: nada persistido — o formulário mostra o erro e corrige.
            }
        }
    }

    private fun guardarCriacao(mirror: RestEntityMirror<T>, model: T): T =
        descriptor.withLocalId(model, clientIdFactory()).also { mirror.putDirty(it, SyncOpType.CREATE) }

    /** A escrita que falhou com [erro] entra na outbox? Nunca se a conta mudou: seria a fila de outra pessoa. */
    private fun podeEnfileirar(erro: DomainResult.Error, titular: String): Boolean =
        !erro.isAccountChanged && classifyRestFailure(erro.code).isRetryable && aindaTitular(titular)

    /** Falha retentável de uma escrita direta: o 429 pausa a fila; o que não saiu não conta; o resto conta tentativa. */
    private fun contarFalha(mirror: RestEntityMirror<T>, id: String, titular: String, erro: DomainResult.Error) = when {
        erro.isRateLimited -> rateLimit.onRateLimited(titular, erro)
        erro.isOffline || erro.isNoCredential -> Unit
        else -> mirror.bumpAttempt(id, erro.message)
    }

    private suspend fun createLocalFirst(model: T, titular: String): DomainResult<T> {
        val local = guardarCriacao(mirror.pinnedTo(titular), model) // grava ANTES da rede: o toque já está salvo.
        return writeThrough(descriptor.idOf(local), local, titular)
    }

    /**
     * Envia AGORA a linha recém-gravada (modo local-first), pela MESMA rotina da drenagem e sob a
     * mesma trava ([sendLock]): o que sobe é o estado corrente da linha. Falha retentável ou pai ainda
     * não criado ⇒ a escrita fica na outbox e a chamada devolve `Success` com o modelo local;
     * recusa terminal/402 ⇒ a linha vira `Failed` e a chamada devolve o erro.
     *
     * [titular] é o de quando a linha foi gravada. Mudou enquanto se esperava a trava ⇒ nada sai e nada se lê do
     * espelho de quem entrou; a escrita está na fila de quem a fez.
     */
    private suspend fun writeThrough(handle: String, local: T, titular: String): DomainResult<T> {
        val desfecho = sendLock.withLock {
            when {
                !aindaTitular(titular) || filaSemDono(titular) -> SendOutcome.OwnerChanged
                // Servidor pediu para esperar: a escrita já está na fila e sobe com ela.
                rateLimit.isPaused(titular) -> SendOutcome.RateLimited
                else -> sendRow(handle, SendContext(titular, emptyMap()))
            }
        }
        return when (desfecho) {
            is SendOutcome.Sent -> DomainResult.Success(desfecho.model ?: local)
            is SendOutcome.Refused -> desfecho.result
            SendOutcome.OwnerChanged -> DomainResult.Success(local)
            else -> mirror.pinnedTo(titular).let { espelho ->
                DomainResult.Success(espelho.rowFor(handle)?.let { espelho.decode(it.payload_json) } ?: local)
            }
        }
    }

    /**
     * Atualiza o registro — mesma política de falha do [create] (ver [RestWriteMode]).
     *
     * **Linha ainda pendente de criação** (criada offline, `server_id == null`): não há o que
     * atualizar no servidor — um `PUT /…/local-…` renderia 404 e marcaria a escrita como recusada.
     * A alteração grava no espelho e a operação pendente **continua CREATE** ([resolveOutboxOp]); o
     * drain envia **um único POST** com o payload mais recente. Devolve `Success` com o modelo local,
     * porque a escrita **foi aceita** (o estado da linha é [RestRowState.Pending]).
     */
    suspend fun update(model: T): DomainResult<T> = gravarComo(descriptor.idOf(model)) { titular -> atualizar(model, titular) }

    /** [titular] vem de antes de ler o espelho e de esperar a trava: é de quem chamou. */
    private suspend fun atualizar(model: T, titular: String): DomainResult<T> {
        val mirror = mirror.pinnedTo(titular)
        val alvo = normalizeHandle(mirror, model)
        if (mirror.isLocalOnly(descriptor.idOf(alvo))) {
            mirror.putDirty(alvo, SyncOpType.UPDATE) // resolveOutboxOp preserva o CREATE pendente
            return DomainResult.Success(alvo)
        }
        if (writeMode == RestWriteMode.LocalFirst) return updateLocalFirst(alvo, titular)
        // Também antes da trava: a linha pode sair do aparelho (limpeza) enquanto a edição espera a vez.
        return updateOnlineFirst(alvo, titular, existia = mirror.rowFor(descriptor.idOf(alvo)) != null)
    }

    /**
     * Normaliza um modelo cujo id é um **handle antigo** (o id local com que o registro nasceu) para
     * o id canônico atual. Sem isto, o app que guardou o modelo em memória antes do sync faria
     * `PUT /…/local-…` — 404 — mesmo com o registro já existindo no servidor.
     */
    private fun normalizeHandle(mirror: RestEntityMirror<T>, model: T): T {
        val handle = descriptor.idOf(model)
        val canonico = mirror.canonicalIdOf(handle)
        return if (canonico == handle) model else descriptor.withId(model, canonico)
    }

    private suspend fun updateOnlineFirst(model: T, titular: String, existia: Boolean): DomainResult<T> = sendLock.withLock {
        if (!aindaTitular(titular)) return@withLock contaMudou()
        val mirror = mirror.pinnedTo(titular)
        val id = descriptor.idOf(model)
        // Grava no aparelho? Não, se a conta mudou ou se a linha saiu do espelho na espera ou no envio (limpeza).
        fun cabeGravar() = aindaTitular(titular) && (!existia || mirror.rowFor(id) != null)
        if (rateLimit.isPaused(titular)) {
            // Nem enviada nem guardada: dizer que deu certo perderia a edição calado.
            if (!cabeGravar()) return@withLock DomainResult.Error(429, textos().rateLimited)
            mirror.putDirty(model, SyncOpType.UPDATE)
            return@withLock DomainResult.Success(model)
        }
        when (val r = api.writingAs(titular).putJson(itemPath(id), descriptor.encodeBody(model))) {
            is DomainResult.Success -> {
                rateLimit.onAccepted(titular)
                val saved = decodeOrNull(r.data) ?: model
                if (cabeGravar()) mirror.confirm(saved)
                DomainResult.Success(saved)
            }
            is DomainResult.Quota -> r
            is DomainResult.Error -> if (podeEnfileirar(r, titular) && cabeGravar()) {
                mirror.putDirty(model, SyncOpType.UPDATE)
                contarFalha(mirror, id, titular, r)
                DomainResult.Success(model)
            } else {
                r
            }
        }
    }

    private suspend fun updateLocalFirst(model: T, titular: String): DomainResult<T> {
        mirror.pinnedTo(titular).putDirty(model, SyncOpType.UPDATE) // grava ANTES da rede.
        return writeThrough(descriptor.idOf(model), model, titular)
    }

    /**
     * Exclui o registro. 404 = já não existe no servidor ⇒ remove local e devolve sucesso. Falha
     * retentável vira **tombstone** (replay no reconnect). Em [RestWriteMode.LocalFirst] o tombstone
     * é gravado **antes** da rede e uma recusa terminal **reexibe** a linha marcada como não-salva —
     * o registro continua existindo no servidor, e esconder isso seria mentir para o usuário.
     *
     * **Linha que nunca subiu** (criada offline, `server_id == null`): a exclusão é **local e
     * imediata**, sem tocar a rede — o servidor não conhece o id `local-…` e só devolveria um 404
     * previsível (que a máquina de estados leria como recusa terminal).
     *
     * **A conta mudou antes de a exclusão ficar registrada no aparelho** (2.404.0): devolve [ACCOUNT_CHANGED_CODE],
     * nunca sucesso — nem quando o servidor respondeu 404, nem quando ele já tinha excluído.
     */
    suspend fun delete(handle: String): DomainResult<Unit> = gravarComo(handle) { titular ->
        // O titular vem de antes de esperar a trava: é de quem chamou.
        sendLock.withLock { if (aindaTitular(titular)) excluir(handle, titular) else contaMudou() }
    }

    private suspend fun excluir(handle: String, titular: String): DomainResult<Unit> {
        val mirror = mirror.pinnedTo(titular)
        // Sob a trava (2.328.0): um POST da criação em voo termina ANTES de decidir se a linha é só
        // local — senão o registro criado no servidor reaparecia no aparelho depois de excluído.
        if (mirror.isLocalOnly(handle)) {
            mirror.removeHard(handle)
            return DomainResult.Success(Unit)
        }
        val id = mirror.canonicalIdOf(handle)
        val guardaAntes = writeMode == RestWriteMode.LocalFirst
        // Servidor pediu para esperar: a exclusão vai para a fila, nos dois modos.
        val pausada = rateLimit.isPaused(titular)
        if (guardaAntes || pausada) mirror.tombstone(id)
        if (pausada || guardaAntes && filaSemDono(titular)) return DomainResult.Success(Unit)
        val r = api.writingAs(titular).delete(itemPath(id))
        // A conta mudou durante o pedido: nada se escreve no espelho de quem entrou. Só é sucesso se a exclusão já
        // estava registrada na fila do dono.
        if (!aindaTitular(titular)) return if (guardaAntes) DomainResult.Success(Unit) else contaMudou()
        return when (r) {
            is DomainResult.Success -> {
                rateLimit.onAccepted(titular)
                mirror.removeHard(id)
                DomainResult.Success(Unit)
            }
            is DomainResult.Quota -> {
                if (writeMode == RestWriteMode.LocalFirst) mirror.markFailed(id, 402, quotaMessage(r))
                r
            }
            is DomainResult.Error -> when {
                r.code == 404 -> { mirror.removeHard(id); DomainResult.Success(Unit) }
                // Sessão de outra conta: o pedido não saiu. Em local-first a exclusão já está na fila do dono.
                r.isAccountChanged -> if (writeMode == RestWriteMode.LocalFirst) DomainResult.Success(Unit) else r
                classifyRestFailure(r.code).isRetryable -> {
                    mirror.tombstone(id)
                    contarFalha(mirror, id, titular, r)
                    DomainResult.Success(Unit)
                }
                else -> {
                    // Terminal (403/409/422…): em local-first a linha volta a aparecer, sinalizada.
                    if (writeMode == RestWriteMode.LocalFirst) mirror.markFailed(id, r.code, r.message)
                    r
                }
            }
        }
    }

    /** A frase da linha recusada: a do servidor quando veio (2.316.0), senão a genérica com o recurso. */
    private fun quotaMessage(quota: DomainResult.Quota): String =
        quota.serverMessage
            ?: "Limite do plano atingido${quota.quota.feature.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: ""}."

    // -- Sync (RestCrudSyncParticipant) ------------------------------------

    /**
     * Baixa **o dataset COMPLETO** do servidor paginando o envelope (`GET {collection}?page=&size=` até
     * esgotar) e reconcilia o espelho (preserva pendências locais). Só reconcilia após acumular TODAS as
     * páginas — o `deleteHard` da [RestEntityMirror.reconcile] só é seguro sobre o conjunto completo;
     * caso contrário todo registro além da 1ª página seria apagado a cada refresh (defeito B1). Erro em
     * qualquer página aborta sem reconciliar (não deleta nada com base num conjunto parcial).
     *
     * Parada: página vazia, **página incompleta** (`items.size < size`), `total` alcançado
     * (`page*size >= total`, quando o envelope o expõe), ou **nenhum id novo** (salvaguarda contra
     * backend que ignora `?page=` e repete a lista). Limite duro [MAX_REFRESH_PAGES] anti-loop.
     *
     * O que o servidor confirmou **depois** de a leitura começar (salvar no formulário durante o download) não é
     * removido nem trocado pela versão da lista (2.404.0): resolve-se na leitura seguinte.
     */
    override suspend fun refresh(): Boolean = mirror.readingList { leitura -> baixarTudo(leitura) }

    /** A leitura também conta para o limite do servidor: o 429 dela segura a fila, e o aceite encerra a contagem. */
    private fun anotarLimite(titular: String, r: DomainResult<*>) {
        if (r is DomainResult.Success) rateLimit.onAccepted(titular)
        if (r is DomainResult.Error && r.isRateLimited) rateLimit.onRateLimited(titular, r)
    }

    private suspend fun baixarTudo(leitura: RestListRead): Boolean {
        val titular = accountNow()
        if (store.isOwnerChanging || rateLimit.isPaused(titular)) return false
        // Cada página sai com a credencial do titular, ou não sai: a lista de outra conta nem chega aqui.
        val leitor = api.writingAs(titular)
        val accumulated = LinkedHashMap<String, T>()
        var page = 1
        while (page <= MAX_REFRESH_PAGES) {
            // Entre uma página e outra: com a troca de conta pedida, o resto da lista não interessa.
            if (!aindaTitular(titular)) return false
            when (val r = leitor.getJson(pagedPath(page, refreshPageSize)).also { anotarLimite(titular, it) }) {
                is DomainResult.Success -> {
                    val decoded = runCatching { descriptor.decodePage(r.data) }.getOrNull() ?: return false
                    val before = accumulated.size
                    decoded.items.forEach { accumulated[descriptor.idOf(it)] = it }
                    val gainedNew = accumulated.size > before
                    val effectiveSize = decoded.size ?: refreshPageSize
                    val shortPage = decoded.items.size < effectiveSize
                    val reachedTotal = decoded.total?.let { page.toLong() * effectiveSize >= it } ?: false
                    if (decoded.items.isEmpty() || shortPage || reachedTotal || !gainedNew) break
                    page++
                }
                else -> return false // Quota/Error: não reconcilia sobre conjunto parcial.
            }
        }
        // O titular pode ter mudado entre o GET e a escrita: reconciliar agora gravaria o dado de
        // quem saiu dentro do bucket de quem entrou.
        if (!aindaTitular(titular)) return false
        mirror.pinnedTo(titular).reconcile(accumulated.values.toList(), leitura)
        return true
    }

    /**
     * Recarrega **UMA página** do servidor (`GET {collection}?page=&size=`) e faz **upsert-only**
     * ([RestEntityMirror.mergeClean], preservando linhas dirty), **sem** reconcile-delete. Para domínios
     * com **paginação/busca server-side pura** — onde o espelho é um cache PARCIAL de janelas visitadas e
     * apagar "o que não veio nesta página" removeria itens de outras páginas. Devolve o [RestPage] (itens
     * + metadados) para a UI paginar (`hasNextPage`). Distinto do [refresh] (dataset completo + reconcile).
     * Candidato C-02 do ReciboFácil.
     */
    suspend fun refreshPage(page: Int = 1, size: Int = refreshPageSize): DomainResult<RestPage<T>> =
        mirror.readingList { leitura -> baixarPagina(page, size, leitura) }

    private suspend fun baixarPagina(page: Int, size: Int, leitura: RestListRead): DomainResult<RestPage<T>> {
        val titular = accountNow()
        if (store.isOwnerChanging) return contaMudou()
        return when (val r = api.writingAs(titular).getJson(pagedPath(page, size)).also { anotarLimite(titular, it) }) {
            is DomainResult.Success -> {
                val decoded = runCatching { descriptor.decodePage(r.data) }.getOrNull()
                    ?: return DomainResult.Error(INVALID_RESPONSE_CODE, INVALID_RESPONSE_MESSAGE)
                if (!aindaTitular(titular)) {
                    contaMudou()
                } else {
                    mirror.pinnedTo(titular).mergeClean(decoded.items, leitura)
                    DomainResult.Success(decoded)
                }
            }
            is DomainResult.Quota -> r
            is DomainResult.Error -> r
        }
    }

    /**
     * Drena a outbox desta entidade (create/update/delete) contra o backend, aplicando o [parentRemap]
     * acumulado (FK de pais já sincronizados). Retorna o `clientId → serverId` dos **creates** que
     * confirmou, para o [RestCrudSyncEngine] alimentar o remap dos filhos. Pausa (retorna o que já fez)
     * ao perder a rede — a outbox é preservada e retentada no próximo ciclo.
     *
     * **Consome só as linhas drenáveis** ([RestEntityMirror.drainableRows]): o que o servidor recusou
     * de forma terminal fica de fora até o app pedir [requeueFailed]. Antes da 2.91.0 uma linha
     * recusada por validação era retentada **em todo ciclo, para sempre**, sem nunca convergir e sem
     * ninguém saber.
     *
     * ### FK de pai que sincronizou em OUTRO ciclo (2.93.0)
     * O [parentRemap] cobre só o ciclo corrente. Se o filho não drenou junto do pai (queda de sinal
     * no meio do drain, app fechado entre os dois `POST`s), no ciclo seguinte não há mais nada a
     * drenar no pai e o remap chega **vazio** — a FK subia apontando para o id local, o backend
     * recusava por `FOREIGN KEY`/UUID e a linha ficava `Failed` para sempre. Agora a resolução
     * consulta também o **remap durável** ([SyncStore.resolveServerId]), gravado no instante da
     * migração de cada id, e o corpo enviado passa por uma tradução genérica ([RestPayloadRemap]) —
     * o que faz a correção valer inclusive para quem não implementa [RestCrudEntity.remapRefs].
     *
     * ### O titular é reconferido a cada linha (2.94.0 — GAP-KL-M-SYNC-SCOPERACE)
     * A outbox é lida uma vez, no início; se a conta trocar no meio da drenagem, as linhas restantes
     * são de quem saiu e o `Bearer` já é de quem entrou — **o dado de uma conta subiria dentro da
     * outra**. O push para na hora e devolve o que já confirmou; a outbox de quem saiu fica intacta
     * e sobe quando ele voltar. A resposta da requisição em voo é gravada na fila dele, não na de quem entrou.
     */
    override suspend fun drainOutbox(parentRemap: Map<String, String>): Map<String, String> {
        val titular = accountNow()
        if (filaSemDono(titular)) {
            AppLogger.w(TAG, "Outbox de '${descriptor.name}' não enviada: espelho sem dono (setAccountScope).")
            return emptyMap()
        }
        if (rateLimit.isPaused(titular)) return emptyMap()
        val ctx = SendContext(titular, parentRemap)
        var fila = mirror.drainableRows().map { it.local_id }
        // Linha segurada por apontar para um pai ainda não criado ganha outra volta se, nesta mesma
        // drenagem, algum pai foi criado — é o que resolve pai e filho da MESMA entidade num ciclo só,
        // qualquer que seja a ordem em que estavam na outbox.
        while (fila.isNotEmpty()) {
            val seguradas = mutableListOf<String>()
            val criadosAntes = ctx.added.size
            for (localId in fila) {
                if (!aindaTitular(ctx.titular)) return abortarPush(ctx.added)
                when (sendLock.withLock { sendRow(localId, ctx) }) {
                    SendOutcome.OwnerChanged -> return abortarPush(ctx.added)
                    SendOutcome.Offline -> return ctx.added // sem rede: o resto também não vai
                    SendOutcome.RateLimited -> return ctx.added // 429: o resto levaria o mesmo não
                    SendOutcome.Held -> seguradas += localId
                    else -> Unit
                }
            }
            fila = if (ctx.added.size > criadosAntes) seguradas else emptyList()
        }
        return ctx.added
    }

    /** Estado de um envio (drenagem ou escrita direta): titular, remap do ciclo e pais pendentes. */
    private inner class SendContext(val titular: String, val parentRemap: Map<String, String>) {
        val added = mutableMapOf<String, String>()

        /** O espelho e o banco do titular deste envio, seja de quem for o espelho quando a resposta chegar. */
        val mirror: RestEntityMirror<T> = this@OfflineFirstRestRepository.mirror.pinnedTo(titular)
        private val store: SyncStore = this@OfflineFirstRestRepository.store.pinnedTo(titular)

        /**
         * A resposta que chegou depois da troca de conta ainda pode ser gravada, na fila de quem a pediu? Sem isso o
         * registro já aceito seria enviado de novo quando a conta voltasse.
         */
        val podeAssentar: Boolean = this@OfflineFirstRestRepository.store.canPin(titular)

        /** O cliente que só fala em nome do titular deste envio. */
        val envio: DomainApiClient = api.writingAs(titular)

        /** O dono mudou durante o pedido e não há como gravar a resposta na fila dele. */
        fun trocouSemAssentar(): Boolean = !podeAssentar && !aindaTitular(titular)

        /** Cache do ciclo: um id resolvido uma vez não volta ao banco (nem repete o "não migrou"). */
        private val cache = HashMap<String, String?>()
        var temRemap = parentRemap.isNotEmpty() || store.countIdRemap() > 0L

        /** Ids de linhas (de qualquer entidade) ainda pendentes de CRIAÇÃO no servidor. */
        val pendentes: MutableSet<String> = store.pendingCreateIds().toMutableSet()

        fun resolveRef(id: String): String? =
            added[id] ?: parentRemap[id] ?: cache.getOrPut(id) { store.resolveServerId(id) }

        /** Corpo do push com as FKs já traduzidas (hook do app primeiro, varredura genérica depois). */
        fun bodyOf(model: T): String {
            val bruto = descriptor.encodeBody(model)
            return if (temRemap) RestPayloadRemap.applyToBody(bruto, json, ::resolveRef) else bruto
        }

        /**
         * O payload aponta para um registro que **ainda não existe no servidor**? (2.328.0)
         * Enviar agora subiria a FK com o id local → `FOREIGN KEY`/UUID → recusa **terminal** e o
         * filho perdido. A linha é **segurada** (fica pendente, sem contar tentativa) e sobe quando o
         * pai for aceito. Só segura o que é dela: as demais linhas seguem.
         */
        fun aguardaPai(row: Synced_entity): Boolean {
            if (pendentes.isEmpty()) return false
            val proprios = setOfNotNull(row.local_id, row.client_id, row.server_id)
            return RestPayloadRemap.candidateIds(row.payload_json, json).any { id ->
                id !in proprios && id in pendentes && resolveRef(id) == null
            }
        }
    }

    /**
     * **Envia UMA linha da outbox, a partir do estado CORRENTE dela** — rotina única da drenagem e da
     * escrita direta local-first. Chamar SEMPRE sob [sendLock].
     *
     * A linha é relida aqui (não confia no snapshot de quem chamou): pode ter sido enviada, apagada ou
     * reescrita enquanto esperava a trava. A confirmação passa por [RestEntityMirror.settleSent], que
     * não deixa a resposta de um envio antigo apagar uma gravação mais nova (2.328.0).
     */
    private suspend fun sendRow(handle: String, ctx: SendContext): SendOutcome<T> {
        if (!aindaTitular(ctx.titular)) return SendOutcome.OwnerChanged // antes de ler: o espelho já é de outro.
        val mirror = ctx.mirror
        val row = mirror.rowFor(handle) ?: return SendOutcome.Skipped
        if (row.dirty == 0L || row.failed == 1L) return SendOutcome.Skipped
        val decoded = mirror.decode(row.payload_json)
        if (decoded == null) {
            // Payload ilegível (schema mudou sob a linha): não há o que enviar — para e mostra.
            mirror.markFailed(row.local_id, INVALID_PAYLOAD_CODE, INVALID_PAYLOAD_MESSAGE)
            return SendOutcome.Refused(DomainResult.Error(INVALID_PAYLOAD_CODE, INVALID_PAYLOAD_MESSAGE))
        }
        // A operação enviada sai do ESTADO da linha, não só do que foi gravado em `pending_op`:
        // sem `server_id` a linha nunca existiu no servidor, logo é sempre um POST (e um delete
        // sobre ela se resolve local). Isto também **cura** linhas gravadas por versões
        // anteriores, que trocavam o CREATE pendente por UPDATE e ficavam presas em 404.
        val op = resolveOutboxOp(
            requested = row.pending_op?.let { SyncOpType.fromWire(it) } ?: SyncOpType.UPDATE,
            knownLocally = true,
            hasServerId = row.server_id != null,
        )
        if (op == null) {
            mirror.removeHard(row.local_id) // delete de algo que nunca subiu: nada a enviar
            return SendOutcome.Skipped
        }
        if (op != SyncOpType.DELETE && ctx.aguardaPai(row)) return SendOutcome.Held
        // O hook do app enxerga o remap do ciclo **e** os mapeamentos duráveis dos ids que este
        // payload realmente referencia (mapa materializado — nada de `Map` mentiroso/preguiçoso).
        val remapDaLinha =
            if (ctx.temRemap) ctx.parentRemap + RestPayloadRemap.resolveFor(row.payload_json, json, ctx::resolveRef)
            else ctx.parentRemap
        val model = descriptor.remapRefs(decoded, remapDaLinha)
        val enviado = row.payload_json
        return when (op) {
            SyncOpType.CREATE -> {
                val r = ctx.envio.postJson(collection, ctx.bodyOf(model))
                // A resposta chegou DEPOIS de um login/logout: escrever agora criaria o registro
                // de quem saiu dentro do espelho de quem entrou. Fail-closed — ver [abortarPush].
                // Com o espelho preso ao titular, ela é gravada na fila DELE.
                if (ctx.trocouSemAssentar()) return SendOutcome.OwnerChanged
                when (r) {
                    is DomainResult.Success -> {
                        rateLimit.onAccepted(ctx.titular)
                        val saved = decodeOrNull(r.data)
                        if (saved == null) {
                            // Aceito, resposta ilegível: retentar duplicaria o registro no servidor.
                            mirror.markFailed(row.local_id, INVALID_RESPONSE_CODE, INVALID_RESPONSE_MESSAGE)
                            SendOutcome.Refused(DomainResult.Error(INVALID_RESPONSE_CODE, INVALID_RESPONSE_MESSAGE))
                        } else {
                            val serverId = descriptor.idOf(saved)
                            ctx.added[row.client_id] = serverId
                            ctx.added[row.local_id] = serverId
                            ctx.pendentes.remove(row.client_id)
                            ctx.pendentes.remove(row.local_id)
                            // settleSent grava o remap DURÁVEL: o filho que drenar num ciclo
                            // futuro (ou noutra execução do app) ainda acha este id.
                            mirror.settleSent(row.local_id, enviado, saved, descriptor::withId)
                            if (row.client_id != serverId) ctx.temRemap = true
                            SendOutcome.Sent(saved)
                        }
                    }
                    is DomainResult.Error -> failure(row, enviado, r, ctx)
                    is DomainResult.Quota -> refuse(ctx, row, enviado, 402, quotaMessage(r), r)
                }
            }
            // A URL usa o id do SERVIDOR da linha (a chave que ele conhece), não o id que por
            // acaso está dentro do payload — que pode ser um handle antigo.
            SyncOpType.UPDATE -> {
                val r = ctx.envio.putJson(itemPath(row.server_id ?: descriptor.idOf(model)), ctx.bodyOf(model))
                if (ctx.trocouSemAssentar()) return SendOutcome.OwnerChanged
                when (r) {
                    is DomainResult.Success -> {
                        rateLimit.onAccepted(ctx.titular)
                        val saved = decodeOrNull(r.data) ?: model
                        mirror.settleSent(row.local_id, enviado, saved, descriptor::withId)
                        SendOutcome.Sent(saved)
                    }
                    is DomainResult.Error -> failure(row, enviado, r, ctx)
                    is DomainResult.Quota -> refuse(ctx, row, enviado, 402, quotaMessage(r), r)
                }
            }
            SyncOpType.DELETE -> {
                val r = ctx.envio.delete(itemPath(row.server_id ?: descriptor.idOf(model)))
                if (ctx.trocouSemAssentar()) return SendOutcome.OwnerChanged
                when {
                    r is DomainResult.Success || (r is DomainResult.Error && r.code == 404) -> {
                        rateLimit.onAccepted(ctx.titular)
                        // 404: já não existe lá. Só sai do aparelho se continua excluída aqui.
                        if (mirror.rowFor(row.local_id)?.deleted != 0L) mirror.removeHard(row.local_id)
                        SendOutcome.Sent(null)
                    }
                    r is DomainResult.Error -> failure(row, enviado, r, ctx)
                    r is DomainResult.Quota -> refuse(ctx, row, enviado, 402, quotaMessage(r), r)
                    else -> SendOutcome.Skipped
                }
            }
        }
    }

    /** A linha ainda tem o payload que foi enviado (ninguém gravou por cima durante o envio)? */
    private fun aindaIgual(ctx: SendContext, row: Synced_entity, enviado: String): Boolean =
        ctx.mirror.rowFor(row.local_id)?.payload_json == enviado

    /** Falha de envio: rede, 429 e sessão de outra conta → pausa; retentável → conta tentativa; terminal → recusa. */
    private fun failure(row: Synced_entity, enviado: String, error: DomainResult.Error, ctx: SendContext): SendOutcome<T> =
        if (error.isAccountChanged) {
            SendOutcome.OwnerChanged
        } else if (error.isRateLimited) {
            rateLimit.onRateLimited(ctx.titular, error)
            SendOutcome.RateLimited
        } else when (classifyRestFailure(error.code)) {
            RestFailureClass.Offline -> SendOutcome.Offline
            RestFailureClass.Retryable -> { ctx.mirror.bumpAttempt(row.local_id, error.message); SendOutcome.Retryable }
            RestFailureClass.Terminal, RestFailureClass.Quota -> refuse(ctx, row, enviado, error.code, error.message, error)
        }

    /**
     * Recusa terminal/402. Se a pessoa gravou de novo durante o envio, a recusa era da versão ANTIGA:
     * a nova substitui a intenção (como qualquer escrita nova limpa a falha) e vai no próximo envio —
     * marcar a versão nova como recusada esconderia uma escrita que o servidor nunca viu.
     */
    private fun refuse(
        ctx: SendContext,
        row: Synced_entity,
        enviado: String,
        code: Int,
        message: String?,
        result: DomainResult<Nothing>,
    ): SendOutcome<T> =
        if (aindaIgual(ctx, row, enviado)) {
            ctx.mirror.markFailed(row.local_id, code, message)
            SendOutcome.Refused(result)
        } else {
            ctx.mirror.bumpAttempt(row.local_id, message)
            SendOutcome.Retryable
        }

    /**
     * Interrompe o push porque o espelho **mudou de dono** no meio dele.
     *
     * A resposta que já veio foi gravada na fila de quem a pediu; nada mais sai. Gravar sob o titular novo colocaria o dado de quem
     * saiu dentro da conta de quem entrou — o vazamento que este escopo existe para impedir. A
     * outbox de quem saiu fica **intacta** e sobe quando ele voltar.
     */
    private fun abortarPush(added: Map<String, String>): Map<String, String> {
        AppLogger.w(TAG, "Push de '${descriptor.name}' interrompido: o titular do espelho mudou.")
        return added
    }

    protected fun decodeOrNull(body: String): T? =
        runCatching { descriptor.decodeModel(body) }.getOrNull()

    // -- Integridade do titular (2.94.0) -----------------------------------

    /** Conta dona do espelho **neste instante**. */
    private fun accountNow(): String = store.accountScope.value

    /**
     * `true` se o espelho ainda pertence a quem pertencia quando esta operação começou. Um `false`
     * significa que houve login/logout no meio do caminho — e que continuar misturaria as contas.
     */
    private fun aindaTitular(esperado: String): Boolean = store.stillOwnedBy(esperado)

    /** Com a conta conferida, fila sem dono declarado não tem em nome de quem sair (2.404.0). */
    private fun filaSemDono(titular: String): Boolean = api.queueLacksOwner(titular)

    private suspend fun contaMudou() = DomainResult.Error(ACCOUNT_CHANGED_CODE, textos().sessionExpired)

    @OptIn(KmpLibCoreInternalApi::class)
    private suspend fun textos(): DomainApiTexts = api.textsForScreen()

    companion object {
        private const val TAG = "OfflineFirstRest"

        /** Tamanho de página default do [refresh] paginado = teto do contrato REST-CRUD (`?size` 1..100). */
        const val DEFAULT_REFRESH_PAGE_SIZE: Int = 100

        /** Salvaguarda anti-loop: máximo de páginas que um único [refresh] percorre. */
        const val MAX_REFRESH_PAGES: Int = 10_000

        /**
         * Sentinela: o servidor aceitou a escrita mas devolveu um corpo que não decodifica.
         * Classificado como **terminal** de propósito — repetir o POST duplicaria o registro.
         */
        const val INVALID_RESPONSE_CODE: Int = -2
        const val INVALID_RESPONSE_MESSAGE: String = "Resposta inválida do servidor."

        /** Sentinela: o payload local não decodifica (schema mudou sob a linha). Terminal. */
        const val INVALID_PAYLOAD_CODE: Int = -3
        const val INVALID_PAYLOAD_MESSAGE: String = "Registro local ilegível (formato antigo)."

        /**
         * Sentinela: a conta dona do espelho mudou no meio da operação (login/logout). Nada foi
         * escrito — o dado lido pertence a quem saiu, e gravá-lo agora o colocaria na conta errada.
         */
        const val ACCOUNT_CHANGED_CODE: Int = DomainResult.ACCOUNT_CHANGED_CODE

        /** Só para log. O erro que chega à tela leva `DomainApiTexts.sessionExpired`, no idioma dela (2.404.0). */
        const val ACCOUNT_CHANGED_MESSAGE: String = "A conta mudou durante a sincronização."
    }
}

/**
 * Gerador de id de cliente para entidades criadas **offline** — o **handle estável** do registro:
 * o app pode carregá-lo na navegação e continuar consultando por ele depois de o id migrar para o do
 * servidor (ver [OfflineFirstRestRepository.observeById]/[OfflineFirstRestRepository.canonicalId]).
 *
 * Precisa ser **único no aparelho**, porque virou chave do remap durável `clientId → serverId`: o
 * contador reinicia com o processo, então o sufixo aleatório é o que impede colisão entre duas
 * execuções que gerem um id no mesmo milissegundo.
 */
fun newRestClientId(): String =
    "local-${currentTimeMillis()}-${restClientIdCounter++}-${Random.nextInt(0, 0xFFFF).toString(16)}"

private var restClientIdCounter: Long = 0L

/** O cliente em nome do dono do espelho; sem escopo de conta (app de uma conta só), o próprio cliente. */
internal fun DomainApiClient.forOwner(account: String): DomainApiClient = if (account.isBlank()) this else boundTo(account)

/**
 * O cliente de quem vai GRAVAR a resposta. Com a conta conferida e o espelho sem dono, o pedido com credencial é
 * recusado ([DomainResult.ACCOUNT_CHANGED_CODE]): a linha nasceria sem dono, invisível para a pessoa e sem subir.
 */
internal fun DomainApiClient.writingAs(account: String): DomainApiClient = if (queueLacksOwner(account)) boundTo("") else forOwner(account)

/** Quem confere a conta da sessão não envia fila de espelho sem dono; app sem `sessionAccount` segue como antes. */
internal fun DomainApiClient.queueLacksOwner(account: String): Boolean = account.isBlank() && checksSessionAccount

/** Desfecho do envio de UMA linha da outbox (2.328.0). */
private sealed class SendOutcome<out M> {
    /** Aceito. [model] = a versão do servidor (`null` numa exclusão). */
    data class Sent<M>(val model: M?) : SendOutcome<M>()

    /** Nada a enviar (já enviada, limpa, recusada ou resolvida local). */
    data object Skipped : SendOutcome<Nothing>()

    /** Segurada: aponta para um pai ainda não criado no servidor. */
    data object Held : SendOutcome<Nothing>()

    /** Sem rede ou sem credencial: a drenagem para (o resto também não iria). */
    data object Offline : SendOutcome<Nothing>()

    /** O servidor pediu para esperar (429): a fila para, sem contar tentativa. */
    data object RateLimited : SendOutcome<Nothing>()

    /** Falha retentável (5xx/408/401): fica na outbox, com a tentativa contada. */
    data object Retryable : SendOutcome<Nothing>()

    /** O titular do espelho mudou durante o envio, ou a sessão já é de outra conta: nada é escrito. */
    data object OwnerChanged : SendOutcome<Nothing>()

    /** Recusa terminal ou 402 da versão enviada (a linha virou `Failed`). */
    data class Refused(val result: DomainResult<Nothing>) : SendOutcome<Nothing>()
}
