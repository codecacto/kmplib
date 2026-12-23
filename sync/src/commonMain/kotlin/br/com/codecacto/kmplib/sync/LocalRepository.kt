package br.com.codecacto.kmplib.sync

import br.com.codecacto.kmplib.sync.db.Synced_entity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json

/**
 * Repositório de **persistência local pura** (arquétipo A — app 100% no dispositivo, SEM backend
 * e SEM sincronização). Ex.: Super 8, Calculadora BTU — dados que nascem e morrem no aparelho.
 *
 * **Reusa a MESMA infra SQLDelight do offline-first** ([SyncStore]/[createSyncDatabase] — tabela
 * `synced_entity`), mas, ao contrário do [SyncableRepository], **não usa [SyncEngine], outbox nem
 * rede**: cada escrita grava o registro já "limpo" (`dirty=0`, sem `pending_op`) e cada exclusão é
 * física (hard delete) — não há servidor para confirmar tombstone. Isso evita acumular fila de push
 * inútil num app que nunca sincroniza.
 *
 * Se o app precisar sincronizar com a API central, use [SyncableRepository] + [DefaultSyncEngine]
 * (e, como transporte, o [RestSyncPort]) — NÃO este.
 *
 * ### Padrão de uso (Koin)
 * ```kotlin
 * single { createSyncDatabase() }                 // 1 banco por app
 * single<SyncStore> { SyncStore(get()) }
 * // 1 por entidade, CADA UM com `named` — o qualificador escrito LITERAL, aqui dentro:
 * single<LocalRepository<Tournament>>(named("tournament")) { LocalRepository(TournamentLocal, get()) }
 * single<LocalRepository<Player>>(named("player")) { LocalRepository(PlayerLocal, get()) }
 * // quem usa: get<LocalRepository<Tournament>>(named("tournament"))
 * ```
 * onde `TournamentLocal : SyncableEntity<Tournament>` descreve nome/serializer/clientId da entidade.
 *
 * ⚠️ **Duas armadilhas do Koin, as duas compilam e só aparecem em runtime:**
 * 1. **Sem `named`, a segunda declaração SOBRESCREVE a primeira.** O Koin indexa pela classe
 *    APAGADA (`LocalRepository`, sem o genérico): `get<LocalRepository<Tournament>>()` devolve o
 *    repositório do ÚLTIMO `single`, de outra entidade — tela vazia, dado gravado na entidade errada
 *    ou `ClassCastException`.
 * 2. **Qualificador em `val` de topo declarada DEPOIS do `module { }` no mesmo arquivo chega `null`.**
 *    O `module { }` roda o bloco na hora, e as `val` de topo inicializam na ordem do arquivo: o
 *    `single(qualificador)` registra SEM qualificador, e o `get(qualificador)` — avaliado depois,
 *    já com o valor — não acha nada (`NoDefinitionFoundException … and qualifier '…'`, o app fecha
 *    ao abrir). Escreva `named("…")` literal no `single`, ou declare a `val` ANTES do módulo.
 * O par está travado em `LocalRepositoryKoinTest`.
 *
 * **Linha ilegível não some calada** (2.403.0): ela sai da lista, mas fica gravada, avisa em
 * [UnreadableLocalData] e aparece em [unreadableIds]/[observeUnreadableCount]. Cuidado ao regravar a lista
 * inteira (`clear()` + `putAll`): isso apaga também o que não foi lido — para restaurar uma cópia, [replaceAll].
 *
 * Leitura é SEMPRE reativa do banco ([observeAll]/[observeById]) — a UI reflete na hora.
 *
 * @param T modelo de domínio (`@Serializable`).
 * @param entity descritor da entidade ([SyncableEntity]) — reusa o mesmo contrato do sync.
 * @param store espelho local (SQLDelight).
 * @param json Json para (de)serializar o payload (default o do módulo sync).
 * @param now relógio injetável (ISO-8601) p/ `updated_at` provisório — testável.
 */
open class LocalRepository<T : Any>(
    protected val entity: SyncableEntity<T>,
    protected val store: SyncStore,
    protected val json: Json = defaultSyncJson,
    private val now: () -> String = ::isoNow,
) {
    private val reported = MutableStateFlow(emptySet<String>())

    /**
     * Observa (reativo) todos os registros da entidade, mais recentes primeiro.
     *
     * Emite **só quando a lista decodificada muda** (por `equals` — modelo `data class`): gravar em
     * OUTRA entidade, ou regravar o mesmo conteúdo, não re-emite (2.335.2).
     */
    fun observeAll(): Flow<List<T>> =
        store.observeVisible(entity.name)
            .map { rows -> rows.mapNotNull { decode(it) } }
            .distinctUntilChanged()

    /** Observa (reativo) um registro por id local (== clientId). Mesma regra de [observeAll]. */
    fun observeById(localId: String): Flow<T?> =
        store.observeVisibleById(entity.name, localId)
            .map { row -> row?.let { decode(it) } }
            .distinctUntilChanged()

    /** Lê (síncrono) todos os registros da entidade. */
    fun getAll(): List<T> =
        if (store.isOwnerChanging) emptyList() else store.getVisible(entity.name).mapNotNull { decode(it) }

    /** Lê (síncrono) um registro por id local / clientId / serverId; `null` se não existir. */
    fun get(id: String): T? {
        if (store.isOwnerChanging) return null
        val row = store.getByLocalId(entity.name, id)
            ?: store.getByClientId(entity.name, id)
            ?: store.getByServerId(entity.name, id)
        return row?.let { decode(it) }
    }

    /**
     * Ids locais das linhas gravadas que não dá para ler (2.403.0). Vazio = está tudo legível. Serve para a
     * tela avisar que há registros que não puderam ser abertos, e para não apagar o que ainda dá para salvar.
     * A pessoa quis descartar (com confirmação, nunca sozinho): `unreadableIds().forEach { delete(it) }`.
     */
    fun unreadableIds(): List<String> =
        store.getVisible(entity.name).filter { decode(it) == null }.map { it.local_id }

    /** Quantas linhas estão ilegíveis, reativo (2.403.0). */
    fun observeUnreadableCount(): Flow<Int> =
        store.observeVisible(entity.name)
            .map { rows -> rows.count { decode(it) == null } }
            .distinctUntilChanged()

    /**
     * Insere/atualiza o registro localmente (gravação limpa, sem enfileirar push). O id local é o
     * [SyncableEntity.clientIdOf] do modelo — passe o mesmo clientId para atualizar.
     *
     * **Na troca de conta** (2.406.0): com alguém na sessão e o espelho ainda sem dono, o registro criado no aparelho
     * ([SyncableEntity.serverIdOf] nulo) espera até 5 s pelo `setAccountScope` e nasce na conta de quem estava na sessão
     * quando [put] foi chamado. Nos outros casos (espelho ainda da conta anterior, sessão que mudou na espera, registro
     * de outra conta, dado baixado, prazo) lança [AccountChangedException] e nada é gravado; leia lá como não perder a
     * recusa. Entidade cujo `serverIdOf` é sempre nulo faz o dado BAIXADO parecer criado aqui: grave a resposta do
     * servidor por [SyncStore.withAccount].
     */
    suspend fun put(model: T) = putAll(listOf(model))

    /** Insere/atualiza vários registros numa única transação. Na troca de conta, a regra de [put] vale para todos juntos. */
    suspend fun putAll(models: List<T>) {
        if (models.isEmpty()) return
        val dono = store.ownerForDirectWrite(
            entity.name,
            ids = models.map(entity::clientIdOf),
            createdHere = models.all { entity.serverIdOf(it) == null },
        )
        store.writeAs(dono, entity.name) { models.forEach(::upsert) }
    }

    /**
     * [put] para quem está FORA de corrotina, ou não quer exceção (2.406.0): não espera, e devolve `false` se a troca de
     * conta recusou — nada foi gravado, e a tela é quem diz "não foi salvo".
     */
    fun tryPut(model: T): Boolean {
        // Antes de abrir transação: recusa dentro dela desfaria também a transação de quem chamou.
        if (store.isOwnerChanging) {
            store.refuse(entity.name, madeHere = true)
            return false
        }
        return try {
            upsert(model)
            true
        } catch (_: AccountChangedException) {
            false
        }
    }

    /** Este repositório sobre outro espelho (ver [SyncStore.withAccount]). */
    internal fun on(outro: SyncStore): LocalRepository<T> = LocalRepository(entity, outro, json, now)

    /**
     * Troca os registros LEGÍVEIS por [models], numa transação — a restauração de uma cópia. O registro
     * ilegível ([unreadableIds]) **fica**: a cópia não o tem, e apagá-lo o perderia de vez (só sai se
     * [models] trouxer um com o mesmo id). Falhou no meio, nada muda.
     *
     * Várias entidades de uma vez: chame dentro de um `store.transaction { }`.
     *
     * Durante a troca de conta lança [AccountChangedException], sem esperar: trocaria os registros de outra pessoa.
     */
    fun replaceAll(models: List<T>) {
        store.writeAs(store.accountScope.value, entity.name) {
            val unreadable = unreadableIds().toSet()
            store.getVisible(entity.name).forEach { if (it.local_id !in unreadable) store.deleteHard(entity.name, it.local_id) }
            models.forEach(::upsert)
        }
    }

    /**
     * Remove (físico) o registro por id local. No-op se não existir.
     *
     * Durante a troca de conta lança [AccountChangedException], sem esperar (2.406.0): o que estava na tela é da conta
     * anterior, e quem pede para apagar já pode ser outra pessoa. Para confirmar um envio (`fila.delete(id)` depois do
     * sucesso), apague dentro do [SyncStore.withAccount] em que enviou; senão a operação fica na fila e sobe de novo.
     */
    suspend fun delete(localId: String) = deleteAsOwner(localId)

    /** [delete] para quem está FORA de corrotina, ou não quer exceção (2.406.0): `false` = nada foi apagado. */
    fun tryDelete(localId: String): Boolean {
        // Antes de abrir transação: recusa dentro dela desfaria também a transação de quem chamou.
        if (store.isOwnerChanging) {
            store.refuse(entity.name, madeHere = true)
            return false
        }
        return try {
            deleteAsOwner(localId)
            true
        } catch (_: AccountChangedException) {
            false
        }
    }

    /**
     * Remove TODOS os registros visíveis desta entidade (não toca outras entidades). Durante a troca de conta lança
     * [AccountChangedException] e nada é apagado (2.406.0). Limpeza de saída é do [SyncAccountDataPurger], que diz de quem.
     */
    suspend fun clear() = store.writeAs(store.accountScope.value, entity.name) {
        store.getVisible(entity.name).forEach { store.deleteHard(entity.name, it.local_id) }
    }

    private fun deleteAsOwner(localId: String) =
        store.writeAs(store.accountScope.value, entity.name) { store.deleteHard(entity.name, localId) }

    private fun upsert(model: T) {
        val clientId = entity.clientIdOf(model)
        store.upsert(
            Synced_entity(
                account_id = "",
                entity = entity.name,
                local_id = clientId,
                server_id = entity.serverIdOf(model),
                client_id = clientId,
                payload_json = json.encodeToString(entity.serializer, model),
                updated_at = entity.updatedAtOf(model) ?: now(),
                dirty = false.toDbLong(),
                pending_op = null,
                deleted = false.toDbLong(),
                base_updated_at = null,
                last_error = null,
                failed = 0L,
                fail_code = null,
                attempts = 0L,
                rejections = 0L,
                reject_code = null,
                reject_error = null,
            ),
        )
    }

    private fun decode(row: Synced_entity): T? =
        runCatching { json.decodeFromString(entity.serializer, row.payload_json) }.getOrElse {
            val id = row.local_id
            if (id !in reported.getAndUpdate { seen -> seen + id }) UnreadableLocalData.report(entity.name)
            null
        }
}
