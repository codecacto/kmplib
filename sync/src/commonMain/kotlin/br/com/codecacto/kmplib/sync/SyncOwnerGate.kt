package br.com.codecacto.kmplib.sync

import br.com.codecacto.kmplib.core.identity.SignedInAccount
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.core.util.KmpLibCoreInternalApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalForInheritanceCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A gravação foi **recusada porque a conta mudou** (2.406.0): o espelho ainda não é, ou deixou de ser, da conta de quem
 * gravava. Nada foi gravado. Os repositórios REST da lib a traduzem para `DomainResult.ACCOUNT_CHANGED_CODE`; quem grava
 * direto ([LocalRepository], `RestEntityMirror`, [SyncStore], `SyncEngine.enqueue`) a recebe.
 *
 * É um **cancelamento** (que já é `IllegalStateException`): dentro de um `launch`, sem captura, encerra só aquela
 * corrotina em vez de fechar o app, a transação em volta se desfaz e nada depois da gravação diz "salvo".
 *
 * **Por ser cancelamento, há quem a engula.** `runCatching { }`, `catch (e: Exception)` sem conferir e o `await()` de um
 * `async` escondem a recusa; e FORA de corrotina (toque que chama função comum) ela fecha o app. Nesses casos use
 * `tryPut`/`tryPutDirty`, que devolvem `false`. Toda recusa sai no log e a do que a pessoa escreveu conta em
 * [SyncStore.refusedWrites], com ou sem captura.
 *
 * **Para tratá-la, capture-a ANTES de `CancellationException`:** na ordem contrária ela é relançada como cancelamento
 * comum, a mensagem não aparece e a tela fica presa em "salvando".
 *
 * ```kotlin
 * try { notas.put(nota); mostrar(salvo) }
 * catch (e: AccountChangedException) { salvando = false; mostrar(naoFoiSalvo) }
 * catch (e: CancellationException) { throw e }
 * ```
 */
class AccountChangedException internal constructor() :
    CancellationException("O espelho não é da conta que está gravando: nada foi gravado (setAccountScope).")

/**
 * **De quem o espelho aceita gravação agora.** Fechado enquanto o dono do espelho não é quem está na sessão:
 *
 * - alguém pediu a troca ([announce]) e ela ainda não foi aplicada (o motor espera o pedido em curso);
 * - a sessão já é de outra conta ([SignedInAccount]) e o app ainda não chamou `setAccountScope`;
 * - há alguém na sessão e o espelho, que neste aparelho já teve dono, está sem dono.
 *
 * Não fecha para o app que não declara dono, nem para o que usa como dono outra coisa que não o id da sessão (um dono
 * que nunca foi conta da sessão neste processo não se compara com ela). Sem ninguém na sessão, também não: até a
 * troca, o que se grava ainda é de quem saiu.
 */
@OptIn(KmpLibCoreInternalApi::class)
internal class SyncOwnerGate(
    private val scope: StateFlow<String>,
    private val hadOwnerBefore: () -> Boolean,
) {
    /** Uma troca pedida e ainda não encerrada. Identidade própria: duas para a mesma conta são duas. */
    internal class Announcement(val target: String)

    private val announced = MutableStateFlow<List<Announcement>>(emptyList())
    private val declared = MutableStateFlow(false)

    /** Fecha já, antes de qualquer espera. Vale a última troca pedida. Encerrar com [release], sempre. */
    fun announce(accountId: String?): Announcement {
        val aviso = Announcement(accountId?.trim().orEmpty())
        if (aviso.target.isNotEmpty()) declared.value = true
        announced.update { it + aviso }
        return aviso
    }

    fun release(announcement: Announcement) = announced.update { atuais -> atuais.filterNot { it === announcement } }

    val isClosed: Boolean get() = closed(scope.value, announced.value, SignedInAccount.id.value)

    /** Emite a cada mudança do que decide [isClosed]. */
    val changes: Flow<Unit> = combine(scope, announced, SignedInAccount.id) { _, _, _ -> }

    /** O espelho já é da conta da sessão? Mais exigente que [isClosed]: alguém logado sem dono declarado ainda não é. */
    val ready: StateFlow<Boolean> = DerivedStateFlow(changes) { !isClosed && (SignedInAccount.id.value == null || scope.value.isNotEmpty()) }

    /** O dono cujas linhas a tela pode ver; `null` = nenhum, por enquanto. */
    val visibleOwner: Flow<String?> =
        combine(scope, announced, SignedInAccount.id) { dono, avisos, sessao ->
            if (closed(dono, avisos, sessao)) null else dono
        }.distinctUntilChanged()

    private fun closed(owner: String, announcements: List<Announcement>, signedIn: String?): Boolean {
        announcements.lastOrNull()?.let { if (it.target != owner) return true }
        if (signedIn == null || signedIn == owner) return false
        if (owner.isNotEmpty()) return SignedInAccount.wasSignedIn(owner)
        if (!declared.value && hadOwnerBefore()) declared.value = true
        return declared.value
    }
}

private fun SyncStore.gate(): SyncOwnerGate? = (this as? SqlDelightSyncStore)?.ownerGate

/** `true` = nada se grava agora em nome de quem chama (ver [SyncOwnerGate]). Espelho falso de teste: nunca. */
internal val SyncStore.isOwnerChanging: Boolean get() = gate()?.isClosed == true

/** O espelho ainda é de [account], e ninguém pediu nem começou a troca. */
internal fun SyncStore.stillOwnedBy(account: String): Boolean = accountScope.value == account && !isOwnerChanging

/** Roda [block] com a gravação fechada para quem não é [accountId], desde antes de qualquer espera. */
internal suspend fun <R> SyncStore.changingOwnerTo(accountId: String?, block: suspend () -> R): R {
    val porta = gate() ?: return block()
    val aviso = porta.announce(accountId)
    return try {
        block()
    } finally {
        porta.release(aviso)
    }
}

/**
 * O mesmo espelho, preso ao dono [account]: é por ele que a resposta de um pedido feito em nome de uma conta é gravada
 * na fila **dela**, mesmo que o espelho já seja de outra. Dono em branco ou espelho falso de teste: o próprio. O que já
 * está preso a [account] (o de [withAccount]) também: outro no lugar dele aceitaria de volta o que uma limpeza apagou.
 */
internal fun SyncStore.pinnedTo(account: String): SyncStore =
    if (account.isBlank()) this else (this as? SqlDelightSyncStore)?.let { if (it.isPinnedTo(account)) it else it.pinned(account) } ?: this

/** `true` se [pinnedTo] prende de verdade. */
internal fun SyncStore.canPin(account: String): Boolean = account.isNotBlank() && this is SqlDelightSyncStore

/**
 * A recusa: registra no log e, se era algo da pessoa ([madeHere]) e não cópia do servidor, conta em
 * [SyncStore.refusedWrites]. Devolve a exceção para quem chama lançar. O log nunca leva o id da conta.
 */
internal fun SyncStore.refuse(entity: String, madeHere: Boolean): AccountChangedException {
    logRefusal(entity)
    if (madeHere) (this as? SqlDelightSyncStore)?.countRefusal()
    return AccountChangedException()
}

private fun logRefusal(entity: String) =
    AppLogger.w("SyncOwner", "Gravação recusada em '$entity': o espelho não é da conta que está gravando. Nada foi gravado.")

/** [block] numa transação, só se o espelho ainda é de [owner]: a troca de dono espera a transação terminar. */
internal fun SyncStore.writeAs(owner: String, entity: String, block: () -> Unit) = transaction {
    if (!stillOwnedBy(owner)) throw refuse(entity, madeHere = true)
    block()
}

/** Lista do servidor numa transação: nem as exclusões dela entram num espelho que está trocando de conta. */
internal fun SyncStore.writeCopyAsOwner(entity: String, block: () -> Unit) = transaction {
    if (isOwnerChanging) throw refuse(entity, madeHere = false)
    block()
}

/**
 * Espera o espelho ter dono, por até [OWNER_WAIT_MILLIS]. `null` = não veio, ou a sessão deixou de ser [session] no
 * meio: a troca abriria para outra conta.
 */
private suspend fun SyncStore.awaitOwner(session: String?): String? = withTimeoutOrNull(OWNER_WAIT_MILLIS) {
    combine(accountScope, gate()?.changes ?: flowOf(Unit), SignedInAccount.id) { _, _, _ ->
        val dono = accountScope.value
        when {
            SignedInAccount.id.value != session -> listOf(null)
            dono.isNotBlank() && !isOwnerChanging -> listOf(dono)
            else -> emptyList()
        }
    }.first { it.isNotEmpty() }.single()
}

/** Algum destes registros já é de outra conta neste aparelho? Quem o gravava estava na tela dela. */
private fun SyncStore.ownedByAnother(owner: String, entity: String, ids: Collection<String>): Boolean =
    getRowsAcrossAccounts(entity).orEmpty().any {
        it.account_id != owner && (it.local_id in ids || it.client_id in ids || it.server_id in ids)
    }

/**
 * Em nome de quem gravar agora; `null` = recuse (a conta mudou, ou o espelho está sem dono).
 *
 * @param entity a entidade e os [ids] do registro, para o log e para não passar à conta nova o que é de outra.
 * @param mayWait registro NOVO espera um pouco pela troca. O que altera um registro que estava na tela não espera se o
 *   espelho era de outra conta: o registro é dela.
 * @param requiresOwner espelho sem dono, com alguém na sessão, recusa (a API sabe de quem é a credencial).
 * @param parentEntity a entidade do registro a que este pertence (a foto de uma vistoria), e [parentIds] os ids dele:
 *   depois da espera, o que pertence a registro de outra conta também não passa à nova.
 */
internal suspend fun SyncStore.ownerForWrite(
    entity: String,
    ids: Collection<String>,
    mayWait: Boolean,
    requiresOwner: Boolean,
    parentEntity: String = "",
    parentIds: Collection<String> = emptyList(),
): String? {
    // Quem pediu a gravação é quem está na sessão agora, antes de qualquer espera.
    val quemPediu = SignedInAccount.id.value
    val dono = accountScope.value
    if (!isOwnerChanging && !(requiresOwner && dono.isBlank() && quemPediu != null)) return dono
    val novo = if (!mayWait && dono.isNotBlank()) null else awaitOwner(quemPediu)
    return novo?.takeIf { !ownedByAnother(it, entity, ids) && !ownedByAnother(it, parentEntity, parentIds) }
        ?: null.also { logRefusal(entity) }
}

/**
 * O dono para gravar direto no espelho um registro da pessoa; lança a recusa. Só espera o que nasceu no aparelho
 * ([createdHere]) com o espelho SEM dono e alguém na sessão: aí o registro é de quem está nela. Espelho ainda da conta
 * anterior recusa na hora (o registro pode ser dela), e dado baixado também (pode ser baixado de novo).
 */
internal suspend fun SyncStore.ownerForDirectWrite(entity: String, ids: Collection<String>, createdHere: Boolean): String {
    val quemPediu = SignedInAccount.id.value
    val dono = accountScope.value
    if (!isOwnerChanging) return dono
    val novo = if (createdHere && dono.isBlank() && quemPediu != null) awaitOwner(quemPediu) else null
    if (novo == null || ownedByAnother(novo, entity, ids)) throw refuse(entity, madeHere = createdHere)
    return novo
}

/** Quanto um registro novo espera a troca de conta antes de ser recusado. */
internal const val OWNER_WAIT_MILLIS: Long = 5_000L

/** Estado calculado na hora da leitura, que emite quando [changes] avisa: não precisa de escopo ligado. */
@OptIn(ExperimentalForInheritanceCoroutinesApi::class)
private class DerivedStateFlow(private val changes: Flow<Unit>, private val read: () -> Boolean) : StateFlow<Boolean> {
    override val value: Boolean get() = read()
    override val replayCache: List<Boolean> get() = listOf(value)
    override suspend fun collect(collector: FlowCollector<Boolean>): Nothing {
        changes.map { read() }.distinctUntilChanged().collect(collector)
        awaitCancellation()
    }
}
