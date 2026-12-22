package br.com.codecacto.kmplib.ui.security

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * A cobertura do app em **janela própria, acima de todas as outras**.
 *
 * Folha, diálogo e menu do Compose abrem em janela própria, acima do conteúdo; cobrir o conteúdo não
 * cobre nenhum deles. A cobertura tem de ser mais uma janela, e uma que as outras não consigam passar —
 * nem as que abrirem depois:
 *
 * - **Android:** a tela de bloqueio é uma `Activity` ([AppLockActivity] no androidMain). Toda janela da
 *   `Activity` do app (diálogo, folha, popup, teclado) pertence a ela e fica, por construção do sistema,
 *   abaixo da `Activity` de cima; parada, ela não recebe toque, foco nem leitor de tela. Um diálogo-cobertura
 *   não serviria: entre janelas da mesma `Activity`, a última aberta fica por cima.
 * - **iPhone:** uma `UIWindow` com `windowLevel` acima do de alerta. Folha, seletor de arquivo e folha de
 *   compartilhar são apresentados nas janelas do app, abaixo dela.
 *
 * O conteúdo continua composto por baixo: o que a pessoa escrevia não se perde.
 */
internal interface AppLockShield {
    /**
     * `false` = esta parada da tela não é o app saindo da frente: a tela está sendo recriada (giro) ou
     * abriu outra tela do próprio app.
     */
    val isLeavingApp: Boolean

    /** Põe uma janela opaca e muda por cima, ao sair do app: na volta, nada aparece antes da decisão. */
    fun arm()

    /** Abre a tela de bloqueio por cima de tudo. `false` = não abriu (quem chama tira o conteúdo da tela). */
    fun lock(screen: AppLockScreen): Boolean

    /** Tira as duas. */
    fun clear()
}

/** O que a janela da cobertura desenha, com os locais (tema, cores, fonte) do app. */
internal class AppLockScreen(
    val locals: State<CompositionLocalContext>,
    val fontScale: State<Float>,
    val background: State<Color>,
    val content: @Composable () -> Unit,
) {
    /** O conteúdo com a letra do app (A− A+), na densidade da janela em que está. */
    @Composable
    fun Content() {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale.value), content = content)
    }
}

/**
 * O que o ciclo de vida da tela do portão não vê: saídas e voltas com outra `Activity` do app na frente, e
 * a tela de bloqueio que não chegou ([onLost]: a cobertura passa para dentro da tela, com o botão).
 */
internal class AppLockEvents(val onLeave: () -> Unit, val onReturn: () -> Unit, val onLost: () -> Unit)

/** `null` = a plataforma não tem janela acima das outras (desktop): trancado, o conteúdo sai da tela. */
@Composable
internal expect fun rememberAppLockShield(events: AppLockEvents, screen: AppLockScreen): AppLockShield?

/** Dublê para teste. */
internal val LocalAppLockShieldOverride = staticCompositionLocalOf<AppLockShield?> { null }
