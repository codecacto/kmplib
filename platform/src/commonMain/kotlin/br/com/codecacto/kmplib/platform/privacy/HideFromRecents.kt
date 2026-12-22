package br.com.codecacto.kmplib.platform.privacy

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember

/**
 * **Esconde esta parte do app do seletor de recentes enquanto ela estiver na tela.**
 *
 * ```kotlin
 * // a tela inteira do app (o caso comum do "modo discreto")
 * HideFromRecents(enabled = ajustes.modoDiscreto)
 *
 * // ou só a tela que mostra o dado sensível
 * @Composable fun ListaDeMembros() {
 *     HideFromRecents()
 *     ...
 * }
 * ```
 *
 * A proteção cai sozinha ao sair da composição, como em [br.com.codecacto.kmplib.platform.KeepScreenOn]
 * e pelo mesmo motivo: versão imperativa solta é como se esquece o app protegido — ou, pior,
 * **desprotegido** — para sempre.
 *
 * **Aninhar é seguro.** Duas telas pedindo ao mesmo tempo contam como duas: a proteção só cai
 * quando a última sair. Sem essa contagem, fechar a tela de detalhe desligaria o `FLAG_SECURE`
 * que a tela de lista, ainda viva atrás dela, tinha pedido.
 *
 * @param enabled `false` não protege nada e não desprotege o que outra tela pediu.
 * @param blockScreenshots `true` (padrão, o comportamento de sempre) usa `FLAG_SECURE` no Android, que
 *   também impede print e gravação de tela. `false` esconde **só a miniatura** e deixa o print livre,
 *   com `Activity.setRecentsScreenshotEnabled(false)`, que existe do **Android 13 (API 33)** em diante.
 *   **No Android 12L ou mais antigo, `false` não esconde nada**: não há API que separe as duas coisas.
 *   Para esconder sempre, peça `blockScreenshots = !getPrivacyScreen().canHideWithoutBlockingScreenshots`
 *   (nos antigos o print fica bloqueado). No iOS não muda nada: o print nunca é bloqueado.
 *   Com pedidos diferentes ao mesmo tempo vale o mais forte.
 */
@Composable
fun HideFromRecents(enabled: Boolean = true, blockScreenshots: Boolean = true) {
    val screen = remember { getPrivacyScreen() }
    DisposableEffect(screen, enabled, blockScreenshots) {
        if (enabled) hideFromRecentsRequests.acquire(screen, blockScreenshots)
        onDispose { if (enabled) hideFromRecentsRequests.release(screen, blockScreenshots) }
    }
}

/**
 * Contador de pedidos simultâneos de [HideFromRecents]. Único no app, porque a janela é uma só.
 */
internal val hideFromRecentsRequests = HideFromRecentsRequests()

/**
 * Contagem por referência dos pedidos de ocultação.
 *
 * A regra é a mesma do `start()`/`stop()` do `ConnectivityObserver`: quem sai não desliga o que
 * outro ainda está usando. `release()` a mais é ignorado (nunca fica negativo) — devolver o estado
 * "descoberto" por engano é o único erro que importa aqui.
 */
internal class HideFromRecentsRequests {

    private var blocking: Int = 0
    private var thumbnailOnly: Int = 0

    /** O último nível entregue à tela: `null` = descoberta; senão, se o print está bloqueado. */
    private var applied: Boolean? = null

    /** Quantos pedidos estão de pé. Visível para o teste. */
    val activeRequests: Int get() = blocking + thumbnailOnly

    fun acquire(screen: PrivacyScreen, blockScreenshots: Boolean = true) {
        if (blockScreenshots) blocking += 1 else thumbnailOnly += 1
        apply(screen)
    }

    fun release(screen: PrivacyScreen, blockScreenshots: Boolean = true) {
        if (blockScreenshots) {
            if (blocking == 0) return
            blocking -= 1
        } else {
            if (thumbnailOnly == 0) return
            thumbnailOnly -= 1
        }
        apply(screen)
    }

    private fun apply(screen: PrivacyScreen) {
        val wanted = if (activeRequests == 0) null else blocking > 0
        if (wanted == applied) return
        applied = wanted
        screen.setHidden(hidden = wanted != null, blockScreenshots = wanted ?: true)
    }
}
