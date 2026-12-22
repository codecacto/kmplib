package br.com.codecacto.kmplib.platform

import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Última resposta do sistema sobre a permissão de notificação — para plataforma em que a leitura é
 * só assíncrona (iOS). [load]/[save] guardam a resposta entre execuções: sem isso, a primeira
 * pergunta de cada abertura do app não teria o que responder.
 */
internal class NotificationPermissionCache(
    private val load: () -> Boolean?,
    private val save: (Boolean) -> Unit,
) {
    private val answer = MutableStateFlow<Boolean?>(null)

    /** A última resposta conhecida; `false` quando o sistema nunca respondeu neste aparelho. */
    fun lastKnown(): Boolean = answer.value ?: load() ?: false

    /** Guarda a resposta que o sistema acabou de dar (só grava quando muda). */
    fun update(granted: Boolean) {
        val previous = answer.value ?: load()
        answer.value = granted
        if (previous != granted) save(granted)
    }
}
