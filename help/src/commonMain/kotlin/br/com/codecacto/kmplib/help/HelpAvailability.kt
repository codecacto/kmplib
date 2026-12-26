package br.com.codecacto.kmplib.help

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.LifecycleResumeEffect
import br.com.codecacto.kmplib.core.network.ApiResult
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** O que o último catálogo respondido diz do projeto. Sem resposta conhecida, tudo `false`. */
internal data class HelpAvailability(
    val enabled: Boolean = false,
    val hasLibrary: Boolean = false,
)

/**
 * Lembra, por processo, se a ajuda está ligada e se a Biblioteca tem conteúdo, para cada combinação de conteúdo:
 * o ícone e o menu aparecem em várias telas e cada uma consultar o servidor seria desperdício. As duas respostas
 * saem da MESMA requisição. Falha de rede mantém a resposta anterior até [maxStaleness] depois da última resposta
 * boa; passado isso, a resposta é esquecida e vale `false`.
 */
internal class HelpAvailabilityCache(
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val minInterval: Duration = 5.minutes,
    private val maxStaleness: Duration = 1.hours,
) {
    private val mutex = Mutex()
    private val marks = mutableMapOf<String, TimeMark>()
    private val attempts = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val _values = MutableStateFlow<Map<String, HelpAvailability>>(emptyMap())

    val values: StateFlow<Map<String, HelpAvailability>> = _values.asStateFlow()

    /**
     * Consulta o servidor se a última resposta boa passou de [minInterval]. Devolve o valor conhecido. Quem chega
     * com uma consulta da mesma chave no ar espera por ela e usa o resultado, inclusive quando ela falha.
     */
    suspend fun refresh(key: String, source: HelpSource): HelpAvailability {
        val attemptsOnArrival = attempts.value[key]
        return mutex.withLock {
            val last = marks[key]
            val isStale = last == null || last.elapsedNow() >= minInterval
            if (isStale && attempts.value[key] == attemptsOnArrival) {
                val result = source.loadCatalog()
                if (result is ApiResult.Success) {
                    val catalog = result.data
                    _values.update {
                        it + (key to HelpAvailability(enabled = catalog.active, hasLibrary = catalog.hasLibraryContent))
                    }
                    marks[key] = timeSource.markNow()
                } else if (last != null && last.elapsedNow() >= maxStaleness) {
                    _values.update { it - key }
                    marks.remove(key)
                }
                attempts.update { it + (key to (it[key] ?: 0) + 1) }
            }
            _values.value[key] ?: HelpAvailability()
        }
    }
}

private val processAvailability = HelpAvailabilityCache()

/**
 * `true` quando o projeto tem a ajuda ligada. Sem resposta do servidor, `false`, inclusive quando as falhas
 * se prolongam por mais de uma hora depois da última resposta boa: quem esconde o ícone não mostra um botão
 * que levaria a uma tela sem conteúdo.
 *
 * Não diz se a Biblioteca tem conteúdo: para a entrada "Biblioteca", use [hasHelpLibrary].
 */
suspend fun isHelpEnabled(config: HelpConfig): Boolean =
    processAvailability.refresh(config.contentKey(), RestHelpSource(config)).enabled

/**
 * `true` quando a Biblioteca tem o que mostrar: ajuda ligada E pelo menos um fluxo ou vídeo que a
 * [HelpLibraryScreen] exibiria para este perfil e idioma. Mesma requisição e mesmo cache de [isHelpEnabled]:
 * usar as duas não dobra a chamada. Sem resposta do servidor, `false`.
 */
suspend fun hasHelpLibrary(config: HelpConfig): Boolean =
    processAvailability.refresh(config.contentKey(), RestHelpSource(config)).hasLibrary

/**
 * [isHelpEnabled] como estado de tela, para esconder o [HelpTopBarAction]. Reconsulta ao voltar ao primeiro
 * plano, respeitando o intervalo mínimo do cache.
 */
@Composable
fun rememberIsHelpEnabled(config: HelpConfig): Boolean = rememberHelpAvailability(config).enabled

/**
 * [hasHelpLibrary] como estado de tela, para a entrada "Biblioteca" do menu: ela só aparece quando há alguma coisa
 * dentro (regra da fábrica, 26/dez/2026). Reconsulta ao voltar ao primeiro plano, como [rememberIsHelpEnabled].
 */
@Composable
fun rememberHasHelpLibrary(config: HelpConfig): Boolean = rememberHelpAvailability(config).hasLibrary

@Composable
private fun rememberHelpAvailability(config: HelpConfig): HelpAvailability {
    val key = config.contentKey()
    val scope = rememberCoroutineScope()
    val values by processAvailability.values.collectAsState()
    LifecycleResumeEffect(key) {
        val job = scope.launch { processAvailability.refresh(key, RestHelpSource(config)) }
        onPauseOrDispose { job.cancel() }
    }
    return values[key] ?: HelpAvailability()
}
