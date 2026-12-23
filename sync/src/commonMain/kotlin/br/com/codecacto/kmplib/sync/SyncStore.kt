package br.com.codecacto.kmplib.sync

import app.cash.sqldelight.coroutines.asFlow
import app.cash.sqldelight.coroutines.mapToList
import app.cash.sqldelight.coroutines.mapToOneOrNull
import br.com.codecacto.kmplib.core.identity.SignedInAccount
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.sync.db.SyncDatabase
import br.com.codecacto.kmplib.sync.db.Synced_entity
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update

/**
 * Espelho local do sync (outbox + estado por registro). Abstração fina sobre a
 * persistência: a impl default ([SqlDelightSyncStore]) usa SQLDelight, mas o contrato
 * é uma interface para permitir fakes em `commonTest` (o módulo não tem driver de banco
 * em teste comum) e exercitar o [DefaultSyncEngine] pelo caminho real.
 *
 * **Compatibilidade:** construir com `SyncStore(db)` continua válido — o `operator fun
 * invoke` no companion devolve a impl SQLDelight (call-site idêntico ao anterior, quando
 * `SyncStore` era a classe concreta).
 *
 * ### Escopo de conta (2.91.0 — GAP-KL-M-SYNC-ACCOUNTSCOPE)
 * Toda leitura/escrita é **filtrada pela conta corrente** ([accountScope]). Sem isso, trocar de
 * usuário no mesmo aparelho (van que passa ao motorista substituto, tablet de equipe, celular de
 * loja) vazava dado entre contas na LEITURA e — pior — na ESCRITA: o ciclo faz PUSH antes do PULL,
 * então a outbox do usuário A subia inteira **para a conta de B** no servidor, de forma permanente.
 *
 * O isolamento é por **bucket**, não por apagamento: cada conta tem o seu espelho e a sua outbox, e
 * **trocar de conta e voltar preserva a fila pendente de cada uma**. O app declara o titular no
 * bootstrap/login — **antes** de qualquer tela coletar e antes do motor de sync arrancar:
 *
 * ```kotlin
 * store.setAccountScope(session.accountId)   // isola; NÃO apaga nada
 * engine.start()
 * ```
 *
 * ### Handle estável + remap durável (2.93.0 — GAP-KL-M-RESTCRUD-IDMIGRATION)
 * `client_id` é a **âncora permanente** da linha: ele nunca é sobrescrito pelo id do servidor, e
 * [getByHandle]/[observeVisibleByHandle] reencontram o registro por `local_id` **ou** `client_id`
 * **ou** `server_id` — o id que o app carregou na navegação continua valendo depois de o id migrar.
 * Em paralelo, [rememberServerId]/[resolveServerId] persistem a tradução `clientId → serverId`, que
 * antes só existia dentro de um ciclo de sync (e por isso se perdia entre pai e filho).
 *
 * Todas as APIs abaixo têm **implementação default** (no-op/compat) para não quebrar os `SyncStore`
 * falsos que os apps já mantêm em `commonTest`.
 */
interface SyncStore {

    // -- Escopo de conta ----------------------------------------------------

    /**
     * Conta dona do escopo corrente ([NO_ACCOUNT] = "sem escopo", bucket legado). Reativo: as
     * leituras por `Flow` acompanham a troca de titular automaticamente.
     */
    val accountScope: StateFlow<String> get() = NO_ACCOUNT_SCOPE

    /**
     * Define a conta dona do espelho a partir de agora. Não apaga nada da conta anterior — o dado
     * dela apenas deixa de ser visível/drenável até ela voltar.
     *
     * **Solte o dono (`null`) só na saída que a pessoa pediu.** Sessão que caiu sozinha (renovação recusada, prazo) não
     * solta: com o dono declarado, o que se grava ainda é dela e volta quando ela entrar; sem dono, a linha não é
     * de ninguém ([unownedWrites]) e não aparece mais. Se outra pessoa entrar, o espelho se fecha sozinho.
     *
     * @param accountId id **opaco** da conta (nunca e-mail/CPF — o valor é persistido em claro no
     *   SQLite do aparelho). `null`/vazio volta ao bucket sem escopo.
     * @param legacy o que fazer com as linhas gravadas **antes** desta versão da lib
     *   (`account_id = ''`) — ver [LegacyRowsPolicy]. [LegacyRowsPolicy.Adopt] só vale para a primeira
     *   conta deste aparelho.
     */
    fun setAccountScope(accountId: String?, legacy: LegacyRowsPolicy = LegacyRowsPolicy.Adopt) {
        AppLogger.w(
            "SyncStore",
            "setAccountScope ignorado: impl sem escopo de conta (${this::class.simpleName}).",
        )
    }

    /**
     * **O espelho já é da conta que está na sessão?** (2.406.0) `false` entre o login (ou a troca) e o `setAccountScope`:
     * nesse intervalo as leituras saem vazias, e lista vazia ali **não** é "nenhum registro". Sem ninguém na sessão, `true`.
     * Só serve ao app que declara dono; a tela pronta é o `AccountReadyGate`. Fake de teste: sempre `true`.
     */
    val accountReady: StateFlow<Boolean> get() = ALWAYS_READY

    /** Espera [accountReady]. Sem prazo: envolva em `withTimeout` se a tela não puder esperar. */
    suspend fun awaitAccountReady() { accountReady.first { it } }

    /**
     * Quantas gravações da PESSOA foram recusadas pela troca de conta e ainda não foram avisadas (2.406.0). Conta mesmo
     * que o app engula a [AccountChangedException]. O `AccountReadyGate` já mostra o aviso; sem ele, observe este número,
     * diga "Não foi salvo. Tente de novo" e chame [acknowledgeRefusedWrites]. Resposta do servidor descartada não conta,
     * nem a recusa que o repositório REST já devolveu como `DomainResult.Error`.
     */
    val refusedWrites: StateFlow<Int> get() = NO_REFUSALS

    /** A pessoa foi avisada: zera [refusedWrites]. */
    fun acknowledgeRefusedWrites() = Unit

    /**
     * Quantos registros foram gravados com **ninguém na sessão** num aparelho que já teve conta (2.406.0). Foram gravados,
     * mas sem dono: não aparecem nem sobem para ninguém, **nem para a própria pessoa quando ela entrar**, porque não dá
     * para saber de quem são. Cada um sai também no log (tag `SyncOwner`). Diferente de zero = o app grava antes de
     * restaurar a sessão, ou deixou usar uma tela logada depois da saída: declare o dono ([setAccountScope]) antes de
     * gravar. Zera com [acknowledgeUnownedWrites]; o total que ficou no banco é [countLegacyRows].
     */
    val unownedWrites: StateFlow<Int> get() = NO_REFUSALS

    /** O app já tratou o aviso: zera [unownedWrites]. As linhas continuam no aparelho. */
    fun acknowledgeUnownedWrites() = Unit

    /** Quantas linhas ainda estão no bucket legado (sem escopo). Diagnóstico de migração. */
    fun countLegacyRows(): Long = 0L

    /**
     * Apaga o espelho + outbox de **uma** conta (exclusão de conta/LGPD), preservando as demais.
     * Distinto de [deleteAll], que zera o aparelho inteiro.
     *
     * **Default (2.218.0): recusa.** Até a 2.217.0 o default era um no-op silencioso, e a limpeza
     * da exclusão de conta reportava sucesso sem ter apagado nada num store que não sabe apagar.
     * Agora registra aviso e lança [UnsupportedOperationException] — a etapa conta como falha no
     * relatório. Fake de teste que precise dela sobrescreve.
     */
    fun deleteAccountData(accountId: String) {
        AppLogger.w(
            "SyncStore",
            "deleteAccountData recusado: impl sem suporte (${this::class.simpleName}); nada foi apagado.",
        )
        throw UnsupportedOperationException("${this::class.simpleName} não implementa deleteAccountData")
    }

    /**
     * Apaga, da **conta corrente**, as linhas **já sincronizadas** (`dirty = 0`) — o espelho que o
     * próximo `refresh()` traz de volta —, preservando toda a outbox (pendentes e recusadas) e as
     * linhas para as quais [keep] responder `true`. Zera também os **cursores** da conta: sem isso o
     * próximo pull seria incremental e não devolveria o que foi apagado. O remap de ids fica (é dele
     * que um filho pendente precisa para achar o pai).
     *
     * É a limpeza de **logout mantendo pendências** (2.217.0). Para apagar tudo, [deleteAccountData].
     *
     * @return quantas linhas saíram. Default (compat, fakes de app): não apaga nada e devolve `0`.
     */
    fun deleteSyncedRows(keep: (Synced_entity) -> Boolean = { false }): Int {
        AppLogger.w(
            "SyncStore",
            "deleteSyncedRows ignorado: impl sem suporte (${this::class.simpleName}).",
        )
        return 0
    }

    // -- Leitura reativa (Flow) --------------------------------------------
    // Contrato (2.335.2): os `observe*` emitem SÓ quando o resultado da consulta MUDA. O SQLDelight
    // notifica por TABELA, e a `synced_entity` é uma só para todas as entidades — sem o filtro, toda
    // gravação em QUALQUER entidade re-emitia a mesma lista em todo observador, e quem reage a uma
    // emissão gravando algo fechava um laço infinito (OnMore/App do Personal: ~600 req/min).
    fun observeVisible(entity: String): Flow<List<Synced_entity>>
    fun observeVisibleById(entity: String, localId: String): Flow<Synced_entity?>
    fun observeAllDirty(): Flow<List<Synced_entity>>

    /**
     * Observa a linha visível por **handle estável** (2.93.0): casa por `local_id` **OU**
     * `client_id` **OU** `server_id`, e por isso **continua emitindo a mesma linha depois de o id
     * migrar** de local para servidor.
     *
     * É o que permite a UI carregar na navegação o id que recebeu no `create` offline e seguir
     * consultando por ele para sempre. Antes, o drain apagava a linha do id local e reinseria sob o
     * id do servidor: a tela aberta com o id local ficava **vazia** no meio do uso.
     *
     * Default (compat): [observeVisibleById] — segue funcionando, sem acompanhar a migração.
     */
    fun observeVisibleByHandle(entity: String, handle: String): Flow<Synced_entity?> =
        observeVisibleById(entity, handle)

    // -- Leitura pontual ----------------------------------------------------
    /** Lista (síncrona) todos os registros visíveis (não-deletados) de uma entidade. */
    fun getVisible(entity: String): List<Synced_entity>
    fun getByLocalId(entity: String, localId: String): Synced_entity?
    fun getByServerId(entity: String, serverId: String): Synced_entity?
    fun getByClientId(entity: String, clientId: String): Synced_entity?

    /**
     * Busca a linha por **handle estável** (2.93.0): `local_id` **OU** `client_id` **OU**
     * `server_id`. Versão síncrona da [observeVisibleByHandle] (inclui linhas em tombstone).
     *
     * Default (compat): a composição das três buscas — correta em qualquer impl, inclusive nos
     * `SyncStore` falsos que os apps mantêm em `commonTest`.
     */
    fun getByHandle(entity: String, handle: String): Synced_entity? =
        getByLocalId(entity, handle) ?: getByServerId(entity, handle) ?: getByClientId(entity, handle)

    fun getDirty(entity: String): List<Synced_entity>
    fun getAllDirty(): List<Synced_entity>
    fun countDirty(): Long

    /**
     * Outbox **drenável**: sujos que ainda NÃO foram recusados de forma terminal pelo servidor
     * (`failed = 0`). É o que o push consome; uma linha recusada só volta por retry explícito do app
     * ([clearFailed]) — retentar 4xx de validação em loop nunca converge.
     *
     * Default (compat): [getDirty] filtrado por `failed == 0L`.
     */
    fun getDrainable(entity: String): List<Synced_entity> = getDirty(entity).filter { it.failed == 0L }

    /** Linhas recusadas pelo servidor (4xx terminal) — a UI exibe e oferece nova tentativa. */
    fun getFailed(entity: String): List<Synced_entity> = getDirty(entity).filter { it.failed != 0L }

    /**
     * Linhas de uma entidade em **TODAS as contas** — a única leitura que ignora o [accountScope],
     * de propósito e para um caso só: varrer **binários órfãos** no disco
     * ([BlobStore][br.com.codecacto.kmplib.core.storage.BlobStore]).
     *
     * Um arquivo de upload pendente pertence à conta que o enfileirou, mas vive num diretório único
     * do app. Decidir "este arquivo ainda é referenciado?" olhando apenas a conta corrente apagaria
     * as fotos ainda não enviadas de quem trocou de usuário no aparelho — exatamente a perda de dado
     * que o escopo de conta existe para evitar.
     *
     * **`null` = a implementação não sabe responder** (fake de app, store customizado). Quem varre
     * DEVE tratar `null` como "não varra nada": presumir "nenhuma referência" apagaria tudo.
     */
    fun getRowsAcrossAccounts(entity: String): List<Synced_entity>? = null

    // -- Escrita ------------------------------------------------------------
    fun upsert(row: Synced_entity)
    fun markClean(entity: String, localId: String, serverId: String?, updatedAt: String?, baseUpdatedAt: String?)
    fun setError(entity: String, localId: String, error: String?)
    fun deleteHard(entity: String, localId: String)

    /** Apaga TUDO, de TODAS as contas (wipe do aparelho). Para uma conta só, use [deleteAccountData]. */
    fun deleteAll()

    /**
     * Tira do ARQUIVO do banco o que já foi apagado — o passo final do "Apagar tudo".
     *
     * `DELETE` só marca as páginas como livres: o texto continua legível no arquivo (e no `-wal`). Aqui o
     * banco é reescrito sem elas (`VACUUM`) e o `-wal` é esvaziado (`wal_checkpoint(TRUNCATE)`), fora da
     * thread da tela. Chame **depois** de [deleteAll] ou [deleteAccountData], com o motor de sync parado
     * e sem transação aberta.
     *
     * @return `true` só quando as duas etapas terminaram; `false` = não prometa à pessoa que saiu tudo
     *   (banco em uso por outra leitura, disco sem espaço para o `VACUUM`, ou banco que não veio do
     *   [createSyncDatabase] — nesse caso use [eraseDeletedDatabaseContent] com o driver). Nunca lança.
     */
    suspend fun eraseDeletedContent(): Boolean {
        AppLogger.w("SyncStore", "eraseDeletedContent sem suporte (${this::class.simpleName}).")
        return false
    }

    fun transaction(body: () -> Unit)

    /**
     * Marca a linha como **recusada de forma terminal** pelo servidor (4xx de validação, 403…):
     * sai da outbox drenável, conta a tentativa e **preserva o erro** para o app exibir. Um delete
     * recusado volta a ficar visível (o registro continua existindo no servidor).
     *
     * Default (compat): grava só a mensagem via [setError].
     */
    fun markFailed(entity: String, localId: String, code: Int, error: String?) =
        setError(entity, localId, error)

    /** Retry explícito: devolve a linha à outbox drenável, preservando o payload local. */
    fun clearFailed(entity: String, localId: String) = setError(entity, localId, null)

    /** Falha **retentável** (5xx/timeout/rede): conta a tentativa e guarda o erro, sem sair da outbox. */
    fun bumpAttempt(entity: String, localId: String, error: String?) = setError(entity, localId, error)

    // -- Remap durável clientId → serverId (2.93.0) -------------------------

    /**
     * Registra que o id local [clientId] passou a ser conhecido no servidor como [serverId].
     * Gravado no **mesmo instante** em que a linha migra de id ([markClean]/`markSynced`).
     *
     * Existe porque o remap vivia numa variável do ciclo de sync: um registro **filho** que não
     * drenasse junto do pai perdia a tradução e subia com a FK apontando para o id local — o
     * backend recusava (`FOREIGN KEY`/UUID), a recusa era terminal e o dado ficava perdido para
     * sempre. Persistido, o mapeamento sobrevive a ciclos, a **reinício de processo** e a
     * drenagem parcial (queda de sinal no meio do drain).
     *
     * [clientId] é único no aparelho ([newRestClientId][br.com.codecacto.kmplib.sync.rest.newRestClientId]),
     * por isso a resolução é **cross-entity** — que é justamente o caso de uso (o filho resolve o
     * id do PAI, de outra entidade).
     */
    fun rememberServerId(entity: String, clientId: String, serverId: String) = Unit

    /** Id do servidor conhecido para um id local. `null` se ele nunca migrou (ou já é um id do servidor). */
    fun resolveServerId(clientId: String): String? = null

    /** Id local com que um registro do servidor nasceu neste aparelho, se foi criado aqui. */
    fun resolveClientId(serverId: String): String? = null

    /** Quantos mapeamentos duráveis existem na conta corrente (guarda barata: `0` ⇒ nada a remapear). */
    fun countIdRemap(): Long = 0L

    /**
     * Ids (`local_id` e `client_id`) das linhas **ainda pendentes de criação** na conta corrente —
     * sujas, sem `server_id`, não excluídas (inclusive as recusadas) — de TODAS as entidades
     * (2.328.0). É o que o push REST-CRUD consulta para **segurar o filho** cujo payload aponta para um
     * pai que ainda não existe no servidor: enviar antes seria `FOREIGN KEY` → recusa terminal.
     */
    fun pendingCreateIds(): Set<String> =
        getAllDirty()
            .filter { it.server_id == null && it.deleted == 0L }
            .flatMapTo(HashSet()) { listOf(it.local_id, it.client_id) }

    /** Esquece um mapeamento (o registro deixou de existir dos dois lados). */
    fun forgetServerId(clientId: String) = Unit

    // -- Cursor -------------------------------------------------------------
    fun getCursor(entity: String): String?
    fun setCursor(entity: String, cursor: String?)

    companion object {
        /** Escopo "sem conta" — bucket legado (base criada antes do escopo existir). */
        const val NO_ACCOUNT: String = ""

        /**
         * Cria o espelho default sobre SQLDelight. Mantém o call-site histórico
         * `SyncStore(createSyncDatabase())`.
         */
        operator fun invoke(
            db: SyncDatabase,
            ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
        ): SyncStore = SqlDelightSyncStore(db, ioDispatcher)
    }
}

/** Escopo imutável "sem conta" — default das impls que não implementam escopo. */
private val NO_ACCOUNT_SCOPE: StateFlow<String> = MutableStateFlow(SyncStore.NO_ACCOUNT).asStateFlow()

private val ALWAYS_READY: StateFlow<Boolean> = MutableStateFlow(true).asStateFlow()
private val NO_REFUSALS: StateFlow<Int> = MutableStateFlow(0).asStateFlow()

/**
 * O que fazer com as linhas gravadas **antes** de o espelho ter escopo de conta (`account_id = ''`),
 * quando a primeira conta reivindica o aparelho.
 *
 * Existe porque a migração não pode dropar a base dos apps em produção: o dado local é a única cópia
 * do que ainda não subiu.
 */
enum class LegacyRowsPolicy {
    /**
     * **Default.** A **primeira conta do aparelho** adota o bucket legado. Preserva o espelho e,
     * sobretudo, a **outbox** de quem estava usando o app quando ele foi atualizado — que é o dado
     * insubstituível. É o comportamento correto para o caso normal (o app foi atualizado embaixo do
     * mesmo usuário).
     *
     * **Se o banco já teve dono, vale [Isolate]** (2.406.0), mesmo que o dono seja a própria conta que entra:
     * o que está sem dono ali foi gravado com ninguém na sessão, e não dá para saber de quem é. As linhas ficam no
     * aparelho ([SyncStore.countLegacyRows]), com aviso no log.
     */
    Adopt,

    /**
     * Mantém o bucket legado **intacto e invisível**. Nada é apagado e nada é adotado: o espelho da
     * conta que entra nasce vazio e é repovoado pelo primeiro `refresh()`. Escolha para aparelho
     * **compartilhado** com dado sensível, em que adotar poderia atribuir o dado do usuário anterior
     * a quem entrou agora.
     */
    Isolate,

    /**
     * Apaga o bucket legado. Fail-closed: para quem prefere perder o cache local a correr o risco de
     * misturar contas (era o que o contorno `MirrorOwnerGuard` fazia no "Todos a Bordo").
     */
    Discard,
}

/**
 * Impl default do [SyncStore] sobre as queries do [SyncDatabase] — isola o SQLDelight do
 * [DefaultSyncEngine]/[SyncableRepository] e centraliza a conversão de tipos
 * (Long↔Boolean do espelho). Não contém regra de sync; só persistência local.
 */
class SqlDelightSyncStore private constructor(
    private val db: SyncDatabase,
    private val ioDispatcher: CoroutineDispatcher,
    /** Visão presa a uma conta (ver [pinned]); `null` = o espelho, que segue o dono corrente. */
    private val pinnedAccount: String?,
    private val shared: SharedState,
    /** Visão que não recria o que uma limpeza da conta apagou depois de ela nascer. */
    private val refusesErased: Boolean,
) : SyncStore {
    constructor(
        db: SyncDatabase,
        ioDispatcher: CoroutineDispatcher = Dispatchers.Default,
    ) : this(db, ioDispatcher, null, SharedState(), false)

    /** O que o espelho e as visões presas a uma conta dividem. */
    private class SharedState {
        val refused = MutableStateFlow(0)
        val unowned = MutableStateFlow(0)

        /** Já se sabe que o banco nunca teve dono. Evita consultar a cada gravação do app que não usa conta. */
        val neverOwned = MutableStateFlow(false)

        /** Quantas vezes cada conta teve o espelho limpo neste processo. */
        val erasures = MutableStateFlow<Map<String, Int>>(emptyMap())
    }

    private val q = db.syncEntityQueries

    override suspend fun eraseDeletedContent(): Boolean {
        val driver = SyncDrivers.driverOf(db)
        if (driver == null) {
            AppLogger.w("SyncStore", "eraseDeletedContent: o banco não veio do createSyncDatabase; nada foi feito.")
            return false
        }
        return eraseDeletedDatabaseContent(driver, ioDispatcher)
    }

    private val _accountScope = MutableStateFlow(pinnedAccount ?: SyncStore.NO_ACCOUNT)
    override val accountScope: StateFlow<String> = _accountScope.asStateFlow()

    private val account: String get() = _accountScope.value

    /** Quem pode gravar agora. A visão presa a uma conta não passa por aqui: ela já diz de quem é. */
    internal val ownerGate: SyncOwnerGate? =
        if (pinnedAccount != null) null else SyncOwnerGate(accountScope, ::hadOwner)

    internal fun isPinnedTo(account: String): Boolean = pinnedAccount == account

    /** O mesmo banco, com o dono fixo em [account]. */
    internal fun pinned(account: String, refusesErased: Boolean = false): SqlDelightSyncStore =
        SqlDelightSyncStore(db, ioDispatcher, account, shared, refusesErased)

    /** As limpezas da conta que esta visão conhece: as de antes de ela nascer e as que ela mesma fez. */
    private val knownErasures = MutableStateFlow(erasuresOf(pinnedAccount))

    private fun erasuresOf(conta: String?): Int = shared.erasures.value[conta] ?: 0

    private fun registrarLimpeza(conta: String) {
        shared.erasures.update { it + (conta to (it[conta] ?: 0) + 1) }
        // Soma, em vez de igualar: uma limpeza de fora que veio antes continua valendo.
        if (conta == pinnedAccount) knownErasures.update { it + 1 }
    }

    /** Alguém de fora limpou esta conta do aparelho durante o trabalho da visão. */
    private fun limpaPorFora(): Boolean = refusesErased && erasuresOf(pinnedAccount) != knownErasures.value

    override val accountReady: StateFlow<Boolean> get() = ownerGate?.ready ?: super.accountReady

    override val refusedWrites: StateFlow<Int> = shared.refused.asStateFlow()

    override fun acknowledgeRefusedWrites() { shared.refused.value = 0 }

    override val unownedWrites: StateFlow<Int> = shared.unowned.asStateFlow()

    override fun acknowledgeUnownedWrites() { shared.unowned.value = 0 }

    /** Ninguém na sessão, espelho sem dono e o banco já teve dono: o que se grava agora não será de ninguém. */
    private fun ficaSemDono(): Boolean {
        if (account.isNotEmpty() || SignedInAccount.id.value != null || shared.neverOwned.value) return false
        return hadOwner().also { teve -> if (!teve) shared.neverOwned.value = true }
    }

    private fun registrarSemDono(entity: String) {
        shared.unowned.update { it + 1 }
        AppLogger.w("SyncOwner", "Gravação sem dono em '$entity': ninguém na sessão e este aparelho já teve conta. Não aparecerá para quem entrar.")
    }

    internal fun countRefusal() = shared.refused.update { it + 1 }

    /** Este banco já teve espelho com dono? A marca sobrevive às limpezas, que levam as linhas. */
    private fun hadOwner(): Boolean =
        q.getCursor(OWNER_MARK, OWNER_MARK).executeAsOneOrNull() != null || q.hasOwnedRows().executeAsOne()

    private fun marcarDono() = q.setCursor(OWNER_MARK, OWNER_MARK, null)

    /** [limpar] numa transação, sem esquecer que o banco já teve dono. */
    private fun limpando(limpar: () -> Unit) = q.transaction {
        val teveDono = hadOwner()
        limpar()
        if (teveDono) marcarDono()
    }

    /** As linhas do dono corrente; nada durante a troca (o que há no espelho ainda é de quem saiu). */
    private val visibleOwner: Flow<String?> = ownerGate?.visibleOwner ?: accountScope

    override fun setAccountScope(accountId: String?, legacy: LegacyRowsPolicy) {
        val porta = checkNotNull(ownerGate) { "Visão presa a uma conta não troca de dono." }
        val titular = accountId?.trim().orEmpty()
        // Fecha a gravação ANTES de mexer no banco, e só reabre com o dono novo valendo.
        val aviso = porta.announce(titular)
        try {
            aplicarDono(titular, legacy)
        } finally {
            porta.release(aviso)
        }
    }

    private fun aplicarDono(titular: String, legacy: LegacyRowsPolicy) {
        // Espera a transação de quem já estava gravando: ela termina inteira no dono em que começou.
        q.transaction { q.countLegacy().executeAsOne() }
        if (titular.isEmpty()) {
            _accountScope.value = SyncStore.NO_ACCOUNT
            return
        }
        q.transaction {
            // Adotar é só da primeira conta do banco: depois dela, linha sem dono pode ser de qualquer pessoa.
            val teveDono = hadOwner()
            val politica = if (legacy == LegacyRowsPolicy.Adopt && teveDono) LegacyRowsPolicy.Isolate else legacy
            val legadas = q.countLegacy().executeAsOne()
            when (politica) {
                LegacyRowsPolicy.Adopt -> {
                    q.adoptLegacy(titular)
                    q.adoptLegacyCursors(titular)
                    q.adoptLegacyRemap(titular)
                }
                LegacyRowsPolicy.Discard -> if (legadas > 0L) {
                    q.deleteAccount(SyncStore.NO_ACCOUNT)
                    q.deleteAccountCursors(SyncStore.NO_ACCOUNT)
                    q.deleteAccountRemap(SyncStore.NO_ACCOUNT)
                }
                LegacyRowsPolicy.Isolate -> Unit
            }
            if (!teveDono) marcarDono()
            // Nunca logar o accountId (é identidade do usuário) — só o efeito.
            if (legadas > 0L) AppLogger.i(TAG, "escopo de conta aplicado ($politica) sobre $legadas linha(s) sem dono.")
            if (legadas > 0L && politica != legacy) {
                AppLogger.w(TAG, "$legadas linha(s) sem dono não foram adotadas: este aparelho já teve outra sessão.")
            }
        }
        shared.neverOwned.value = false
        _accountScope.value = titular
    }

    override fun countLegacyRows(): Long = q.countLegacy().executeAsOne()

    override fun deleteAccountData(accountId: String) {
        limpando {
            registrarLimpeza(accountId)
            q.deleteAccount(accountId)
            q.deleteAccountCursors(accountId)
            q.deleteAccountRemap(accountId)
        }
    }

    override fun deleteSyncedRows(keep: (Synced_entity) -> Boolean): Int {
        val conta = account
        var removidas = 0
        limpando {
            registrarLimpeza(conta)
            q.selectCleanInAccount(conta).executeAsList()
                .filterNot(keep)
                .forEach { linha ->
                    q.deleteHard(conta, linha.entity, linha.local_id)
                    removidas++
                }
            q.deleteAccountCursors(conta)
        }
        return removidas
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeVisible(entity: String): Flow<List<Synced_entity>> =
        visibleOwner.flatMapLatest { acc ->
            if (acc == null) flowOf(emptyList()) else q.selectAllVisible(acc, entity).asFlow().mapToList(ioDispatcher)
        }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeVisibleById(entity: String, localId: String): Flow<Synced_entity?> =
        visibleOwner.flatMapLatest { acc ->
            if (acc == null) flowOf(null) else q.selectVisibleById(acc, entity, localId).asFlow().mapToOneOrNull(ioDispatcher)
        }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeVisibleByHandle(entity: String, handle: String): Flow<Synced_entity?> =
        visibleOwner.flatMapLatest { acc ->
            if (acc == null) flowOf(null) else q.selectVisibleByHandle(acc, entity, handle).asFlow().mapToOneOrNull(ioDispatcher)
        }.distinctUntilChanged()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun observeAllDirty(): Flow<List<Synced_entity>> =
        visibleOwner.flatMapLatest { acc ->
            if (acc == null) flowOf(emptyList()) else q.selectAllDirty(acc).asFlow().mapToList(ioDispatcher)
        }.distinctUntilChanged()

    override fun getVisible(entity: String): List<Synced_entity> =
        q.selectAllVisible(account, entity).executeAsList()

    override fun getByLocalId(entity: String, localId: String): Synced_entity? =
        q.selectByLocalId(account, entity, localId).executeAsOneOrNull()

    override fun getByServerId(entity: String, serverId: String): Synced_entity? =
        q.selectByServerId(account, entity, serverId).executeAsOneOrNull()

    override fun getByClientId(entity: String, clientId: String): Synced_entity? =
        q.selectByClientId(account, entity, clientId).executeAsOneOrNull()

    override fun getByHandle(entity: String, handle: String): Synced_entity? =
        q.selectByHandle(account, entity, handle).executeAsOneOrNull()

    override fun getDirty(entity: String): List<Synced_entity> =
        q.selectDirty(account, entity).executeAsList()

    override fun getDrainable(entity: String): List<Synced_entity> =
        q.selectDrainable(account, entity).executeAsList()

    override fun getFailed(entity: String): List<Synced_entity> =
        q.selectFailed(account, entity).executeAsList()

    override fun getAllDirty(): List<Synced_entity> =
        q.selectAllDirty(account).executeAsList()

    override fun getRowsAcrossAccounts(entity: String): List<Synced_entity> =
        q.selectEntityAllAccounts(entity).executeAsList()

    override fun countDirty(): Long = q.countDirty(account).executeAsOne()

    override fun upsert(row: Synced_entity) = q.transaction {
        // Dentro da transação: a troca de dono espera por ela, então o dono conferido é o dono gravado.
        val daPessoa = row.dirty != 0L || row.server_id == null
        if (ownerGate?.isClosed == true || foiApagada(row)) throw refuse(row.entity, madeHere = daPessoa)
        // Só depois de gravada de fato: transação desfeita não deixou registro nenhum.
        if (daPessoa && ficaSemDono()) afterCommit { registrarSemDono(row.entity) }
        q.upsert(
            accountId = account,
            entity = row.entity,
            localId = row.local_id,
            serverId = row.server_id,
            clientId = row.client_id,
            payloadJson = row.payload_json,
            updatedAt = row.updated_at,
            dirty = row.dirty,
            pendingOp = row.pending_op,
            deleted = row.deleted,
            baseUpdatedAt = row.base_updated_at,
            lastError = row.last_error,
            failed = row.failed,
            failCode = row.fail_code,
            attempts = row.attempts,
            rejections = row.rejections,
            rejectCode = row.reject_code,
            rejectError = row.reject_error,
        )
    }

    private fun foiApagada(row: Synced_entity): Boolean =
        limpaPorFora() && getByLocalId(row.entity, row.local_id) == null && getByClientId(row.entity, row.client_id) == null

    override fun markClean(entity: String, localId: String, serverId: String?, updatedAt: String?, baseUpdatedAt: String?) {
        q.markClean(serverId, updatedAt, baseUpdatedAt, account, entity, localId)
    }

    override fun setError(entity: String, localId: String, error: String?) {
        q.setError(error, account, entity, localId)
    }

    override fun markFailed(entity: String, localId: String, code: Int, error: String?) {
        q.markFailed(code.toLong(), error, account, entity, localId)
    }

    override fun clearFailed(entity: String, localId: String) {
        q.clearFailed(account, entity, localId)
    }

    override fun bumpAttempt(entity: String, localId: String, error: String?) {
        q.bumpAttempt(error, account, entity, localId)
    }

    override fun deleteHard(entity: String, localId: String) {
        q.deleteHard(account, entity, localId)
    }

    override fun rememberServerId(entity: String, clientId: String, serverId: String) {
        if (clientId.isBlank() || serverId.isBlank() || clientId == serverId) return
        q.transaction {
            // A linha que ficou na limpeza ainda migra de id; a tradução da que foi apagada não volta.
            if (limpaPorFora() && getByClientId(entity, clientId) == null && getByServerId(entity, serverId) == null) {
                throw refuse(entity, madeHere = false)
            }
            q.rememberRemap(account, clientId, serverId, entity)
        }
    }

    override fun resolveServerId(clientId: String): String? =
        q.selectRemapByClientId(account, clientId).executeAsOneOrNull()

    override fun resolveClientId(serverId: String): String? =
        q.selectRemapByServerId(account, serverId).executeAsOneOrNull()

    override fun countIdRemap(): Long = q.countRemap(account).executeAsOne()

    override fun forgetServerId(clientId: String) {
        q.forgetRemap(account, clientId)
    }

    override fun deleteAll() = limpando {
        q.selectAccounts().executeAsList().forEach(::registrarLimpeza)
        q.deleteAll()
        q.clearCursors()
        q.clearRemap()
    }

    override fun transaction(body: () -> Unit) {
        q.transaction { body() }
    }

    override fun getCursor(entity: String): String? =
        q.getCursor(account, entity).executeAsOneOrNull()?.cursor

    override fun setCursor(entity: String, cursor: String?) = q.transaction {
        // Cursor sem as linhas que a limpeza levou: a próxima baixa não as traria de volta.
        if (cursor != null && limpaPorFora()) throw refuse(entity, madeHere = false)
        q.setCursor(account, entity, cursor)
    }

    private companion object {
        const val TAG = "SyncStore"

        /** Conta reservada da marca "este banco já teve dono" em `sync_cursor`; id de conta nunca é só isto. */
        const val OWNER_MARK = "*"
    }
}

/** Helpers de conversão Long↔Boolean do espelho. */
internal fun Boolean.toDbLong(): Long = if (this) 1L else 0L
internal fun Long.toDbBoolean(): Boolean = this != 0L
