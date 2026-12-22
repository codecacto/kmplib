package br.com.codecacto.kmplib.sync.rest

import br.com.codecacto.kmplib.core.time.MonotonicClock
import br.com.codecacto.kmplib.core.util.KmpLibCoreInternalApi
import br.com.codecacto.kmplib.sync.SyncStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * O servidor pediu para esperar (429): nada da fila desta conta sai por [waitMillis] (2.404.0). Cada pausa é um objeto novo —
 * a igualdade é por identidade, para quem observa receber também a segunda de mesma duração.
 */
class RestSyncPause internal constructor(
    /** Quanto esperar, contado do momento em que o servidor respondeu. */
    val waitMillis: Long,
    internal val untilMillis: Long,
    internal val account: String,
    internal val consecutive: Int,
    private val clock: () -> Long,
) {
    /** Quanto ainda falta; 0 = acabou. */
    internal fun remainingMillis(): Long {
        val falta = untilMillis - clock()
        // Falta maior que a pausa inteira = o relógio voltou: não prende a fila.
        return if (falta in 1L..waitMillis) falta else 0L
    }
}

/**
 * **Pausa por limite de requisições (429)** (2.404.0), uma por servidor e conta: o 429 da foto segura também os
 * registros e o download da lista, que levariam o mesmo não ([of]).
 *
 * Um 429 não é falha do item: é o servidor dizendo "devagar". Seguir para o próximo gastaria outra recusa por item, e
 * contar tentativa fazia um lote grande desistir sozinho. A fila para inteira, sem contar tentativa, e só volta depois
 * do `Retry-After` — entre [MIN_WAIT_MILLIS] e [MAX_WAIT_MILLIS]. Sem o cabeçalho, [BASE_WAIT_MILLIS] dobrando a cada
 * 429 seguido. O piso impede laço apertado com `Retry-After: 0`.
 *
 * **O teto de 15 minutos é decisão, não descuido.** Um `Retry-After` maior (uma hora, uma data distante) não é seguido
 * à risca: a fila tenta de novo em 15 minutos. O custo é no máximo quatro pedidos recusados por hora; o que se evita é
 * um cabeçalho errado de um intermediário deixar o trabalho da pessoa parado no aparelho o dia todo, sem ela saber.
 *
 * Vale para a conta que recebeu o 429; trocou a conta, a pausa não segura a outra. A espera é medida no relógio
 * monotônico: acertar a hora do aparelho não a encurta nem a estica.
 */
internal class RateLimitGate(
    /** Trocável só no teste. */
    internal var clock: () -> Long = MonotonicClock::elapsedMillis,
) {

    private val _pause = MutableStateFlow<RestSyncPause?>(null)
    val pause: StateFlow<RestSyncPause?> = _pause.asStateFlow()

    fun isPaused(account: String): Boolean = _pause.value.holds(account)

    private fun RestSyncPause?.holds(conta: String): Boolean = this != null && account == conta && remainingMillis() > 0L

    fun onRateLimited(account: String, error: DomainResult.Error) {
        val agora = clock()
        _pause.update { anterior ->
            // Dois pedidos em voo que levam 429 juntos são o mesmo "devagar": não dobram a espera.
            val valendo = anterior?.takeIf { it.holds(account) }
            val seguidas = when {
                valendo != null -> valendo.consecutive
                anterior?.account == account -> anterior.consecutive + 1
                else -> 1
            }
            val ate = maxOf(agora + waitFor(error.retryAfterSeconds, seguidas), valendo?.untilMillis ?: 0L)
            RestSyncPause(ate - agora, ate, account, seguidas, clock)
        }
    }

    /**
     * O servidor aceitou um pedido da conta: a contagem de 429 seguidos recomeça. Não encerra uma espera em curso: a
     * resposta é de um pedido que já estava em voo quando o 429 chegou.
     */
    fun onAccepted(account: String) {
        _pause.update { if (it?.account != account || it.holds(account)) it else null }
    }

    private class Entry(val store: SyncStore, val server: String, val gate: RateLimitGate)

    companion object {
        /** Um app tem um espelho e poucos servidores; o limite só impede que testes acumulem espelhos. */
        private const val MAX_ENTRIES = 32
        private val entries = MutableStateFlow<List<Entry>>(emptyList())

        /** O portão do servidor de [api] para o espelho [store]: o mesmo para todos os participantes dos dois. */
        @OptIn(KmpLibCoreInternalApi::class)
        fun of(api: DomainApiClient, store: SyncStore): RateLimitGate {
            val servidor = api.serverOrigin
            while (true) {
                val atuais = entries.value
                atuais.firstOrNull { it.store === store && it.server == servidor }?.let { return it.gate }
                val nova = Entry(store, servidor, RateLimitGate())
                if (entries.compareAndSet(atuais, (atuais + nova).takeLast(MAX_ENTRIES))) return nova.gate
            }
        }

        const val BASE_WAIT_MILLIS: Long = 60_000L
        const val MIN_WAIT_MILLIS: Long = 5_000L
        const val MAX_WAIT_MILLIS: Long = 15L * 60_000L

        fun waitFor(retryAfterSeconds: Long?, consecutive: Int): Long {
            if (retryAfterSeconds != null) {
                return retryAfterSeconds.coerceIn(0L, MAX_WAIT_MILLIS / 1_000L).times(1_000L).coerceAtLeast(MIN_WAIT_MILLIS)
            }
            val dobras = (consecutive - 1).coerceIn(0, 10)
            return (BASE_WAIT_MILLIS shl dobras).coerceAtMost(MAX_WAIT_MILLIS)
        }
    }
}

internal val DomainResult.Error.isRateLimited: Boolean get() = code == 429
