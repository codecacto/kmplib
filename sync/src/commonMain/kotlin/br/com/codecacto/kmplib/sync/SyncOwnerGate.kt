package br.com.codecacto.kmplib.sync

import br.com.codecacto.kmplib.core.identity.SignedInAccount
import br.com.codecacto.kmplib.core.util.KmpLibCoreInternalApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A gravação foi recusada porque o espelho ainda não é da conta que está na sessão. Nada foi gravado. Os
 * repositórios da lib a traduzem para `DomainResult.ACCOUNT_CHANGED_CODE`; quem grava direto no [SyncStore] a recebe.
 *
 * É um **cancelamento** (que já é `IllegalStateException`): sem captura, encerra só a corrotina que gravava em nome da
 * conta anterior, em vez de fechar o app. E continua sendo lançada, não engolida: a transação em volta se desfaz (quem
 * apaga o rascunho e enfileira o envio juntos não perde o rascunho) e nada depois da gravação diz "salvo".
 */
internal class SyncOwnerChangedException :
    CancellationException("O espelho ainda não é da conta que está na sessão: nada foi gravado (setAccountScope).")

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

    fun requireOpen() {
        if (isClosed) throw SyncOwnerChangedException()
    }

    suspend fun awaitOpen() {
        combine(scope, announced, SignedInAccount.id, ::closed).first { !it }
    }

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
 * na fila **dela**, mesmo que o espelho já seja de outra. Dono em branco ou espelho falso de teste: o próprio.
 */
internal fun SyncStore.pinnedTo(account: String): SyncStore =
    if (account.isBlank()) this else (this as? SqlDelightSyncStore)?.pinned(account) ?: this

/** `true` se [pinnedTo] prende de verdade. */
internal fun SyncStore.canPin(account: String): Boolean = account.isNotBlank() && this is SqlDelightSyncStore

/**
 * Em nome de quem gravar agora; `null` = recuse (a conta mudou, ou o espelho está sem dono).
 *
 * @param mayWait registro NOVO espera um pouco pela troca. O que altera um registro que estava na tela não espera se o
 *   espelho era de outra conta: o registro é dela.
 * @param requiresOwner espelho sem dono, com alguém na sessão, recusa (a API sabe de quem é a credencial).
 */
internal suspend fun SyncStore.ownerForWrite(mayWait: Boolean, requiresOwner: Boolean): String? {
    val dono = accountScope.value
    val semDono = { requiresOwner && accountScope.value.isBlank() && SignedInAccount.id.value != null }
    val porta = gate()
    val fechado = porta?.isClosed == true
    if (!fechado && !semDono()) return dono
    if (!mayWait && dono.isNotBlank()) return null
    // Quem pediu a gravação é quem está na sessão agora. Se ela mudar durante a espera, a troca abre para outra conta.
    val quemPediu = SignedInAccount.id.value
    withTimeoutOrNull(OWNER_WAIT_MILLIS) {
        porta?.awaitOpen()
        if (semDono()) accountScope.first { it.isNotBlank() }
    } ?: return null
    return accountScope.value.takeIf { it.isNotBlank() && !isOwnerChanging && SignedInAccount.id.value == quemPediu }
}

/** Quanto um registro novo espera a troca de conta antes de ser recusado. */
internal const val OWNER_WAIT_MILLIS: Long = 5_000L
