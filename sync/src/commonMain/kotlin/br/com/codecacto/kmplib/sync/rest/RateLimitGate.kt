package br.com.codecacto.kmplib.sync.rest

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * O servidor pediu para esperar (429): nada desta fila sai por [waitMillis] (2.404.0). Cada pausa é um objeto novo —
 * a igualdade é por identidade, para quem observa receber também a segunda de mesma duração.
 */
class RestSyncPause internal constructor(
    /** Quanto esperar, contado do momento em que o servidor respondeu. */
    val waitMillis: Long,
    internal val untilMillis: Long,
    internal val account: String,
    internal val consecutive: Int,
)

/**
 * **Pausa por limite de requisições (429)** de uma fila (2.404.0).
 *
 * Um 429 não é falha do item: é o servidor dizendo "devagar". Seguir para o próximo gastaria outra recusa por item, e
 * contar tentativa fazia um lote grande desistir sozinho. A fila para inteira, sem contar tentativa, e só volta depois
 * do `Retry-After` — entre [MIN_WAIT_MILLIS] e [MAX_WAIT_MILLIS]. Sem o cabeçalho, [BASE_WAIT_MILLIS] dobrando a cada
 * 429 seguido. O piso impede laço apertado com `Retry-After: 0`; o teto, que um valor absurdo prenda a fila o dia todo.
 *
 * Vale para a conta que recebeu o 429; trocou a conta, a pausa não segura a outra.
 */
internal class RateLimitGate(private val nowMillis: () -> Long) {

    private val _pause = MutableStateFlow<RestSyncPause?>(null)
    val pause: StateFlow<RestSyncPause?> = _pause.asStateFlow()

    fun isPaused(account: String): Boolean {
        val atual = _pause.value ?: return false
        val falta = atual.untilMillis - nowMillis()
        // Falta maior que a pausa inteira = o relógio do aparelho voltou no tempo: não prende a fila.
        return atual.account == account && falta > 0L && falta <= atual.waitMillis
    }

    fun onRateLimited(account: String, error: DomainResult.Error) {
        _pause.update { anterior ->
            val seguidas = if (anterior?.account == account) anterior.consecutive + 1 else 1
            val espera = waitFor(error.retryAfterSeconds, seguidas)
            RestSyncPause(espera, nowMillis() + espera, account, seguidas)
        }
    }

    /** O servidor aceitou um envio: a contagem de 429 seguidos recomeça. */
    fun onAccepted() {
        if (_pause.value != null) _pause.value = null
    }

    companion object {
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
