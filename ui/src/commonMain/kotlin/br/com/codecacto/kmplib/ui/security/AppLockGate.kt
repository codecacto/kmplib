package br.com.codecacto.kmplib.ui.security

import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_unlock
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import br.com.codecacto.kmplib.platform.BiometricAuth
import br.com.codecacto.kmplib.platform.DeviceLockState
import br.com.codecacto.kmplib.platform.getBiometricAuth
import br.com.codecacto.kmplib.platform.privacy.HideFromRecents
import br.com.codecacto.kmplib.ui.components.AppButton
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/**
 * Textos do portão de bloqueio (i18n; defaults pt-BR).
 *
 * ⚠️ **A tela de bloqueio não explica nada.** Nada de "seus dados estão protegidos", nada de nome
 * de módulo, nada de recado ao usuário: quem está com o aparelho na mão pode não ser o dono, e a
 * própria frase entrega do que o app trata. Por isso só existe rótulo de botão e o texto que o
 * SISTEMA exige no diálogo de biometria — nenhum título na tela.
 */
data class AppLockTexts(
    /** Rótulo do único botão da tela de bloqueio. */
    val unlockButton: String = "Desbloquear",
    /** Título do diálogo do sistema (Android exige um; iOS usa como motivo). */
    val promptTitle: String = "Desbloquear",
    /** Subtítulo do diálogo do sistema. Vazio = o sistema mostra só o título. */
    val promptSubtitle: String = "",
)

/**
 * **Portão de bloqueio do app** — a segunda metade do modo discreto: ao voltar do segundo plano
 * depois de [graceMillis], cobre o app e só descobre com **biometria ou a trava de tela**.
 *
 * Envolva o conteúdo do app no root, dentro do `AppTheme`:
 * ```kotlin
 * AppTheme {
 *     AppLockGate(enabled = ajustes.modoDiscreto) {
 *         AppNavHost()
 *     }
 * }
 * ```
 *
 * O que ele faz, e por que assim:
 * - **Nasce trancado**, e o app só é composto depois do primeiro destrancar. Processo novo = ninguém
 *   provou quem é. Rotação **não** tranca (ver [AppLockSession]).
 * - **Trancado, cobre TODAS as janelas do app** — folha, diálogo, menu, teclado, seletor de arquivo do
 *   iPhone, folha de compartilhar —, as que estavam abertas e as que abrirem depois. A cobertura é uma
 *   janela própria acima das outras (ver [AppLockShield]): no Android, uma `Activity` da lib, que o app
 *   **não** precisa declarar; no iPhone, uma `UIWindow`.
 * - **O conteúdo continua composto por baixo.** Quem destranca volta para onde estava, com a folha aberta
 *   e o texto que escrevia. (No desktop, que não tem essa janela, o conteúdo sai da tela e só o que é
 *   `rememberSaveable` volta.)
 * - **Esconde da multitarefa junto** ([hideFromRecents], ligado por default quando o portão está
 *   ligado): trancar sem esconder deixa a foto da última tela visível no seletor de apps.
 * - **Pede a digital sozinho** uma vez ao trancar, e o botão fica para quem cancelou ou errou.
 * - **Só abre sozinho no aparelho que o sistema diz não ter trava** ([DeviceLockState.NOT_SECURED]). Na
 *   dúvida ([DeviceLockState.UNKNOWN]) continua trancado, com o botão para tentar de novo.
 * - Ligar o modo no meio do uso **não tranca na hora** — quem acabou de ligar está com o app na
 *   mão; a trava passa a valer na próxima volta do segundo plano.
 *
 * ⚠️ **`enabled = false` destranca.** Se a preferência ainda está sendo lida, não chame com `false`
 * enquanto espera: desenhe um fundo vazio e só componha o portão com o valor na mão. Senão o app abre
 * destrancado a cada abertura.
 *
 * ⚠️ No Android, o que o SISTEMA ou outro app abriu por cima (o seletor de arquivo, o app que recebeu o
 * compartilhamento) é tela dele, não do app, e não é coberto; o app aparece trancado ao voltar dela.
 *
 * ⚠️ **O portão existe enquanto a tela que o desenha existe.** No Android, se o sistema recriar o app só com
 * OUTRA `Activity` dele na frente (um vídeo em tela cheia, por exemplo), sem a principal por baixo, essa
 * tela aparece sem pedir a digital até a pessoa voltar à principal: ali ninguém ainda disse à lib que o
 * bloqueio está ligado. App que mostra conteúdo sensível em outra `Activity` marca em memória que a
 * principal já abriu neste processo e, sem a marca, encerra essa tela no `onCreate` e abre a principal.
 *
 * ⚠️ **Quando a tela de bloqueio não abre, no Android** (raro: o sistema recusou duas vezes), a trava vai para
 * dentro da tela do portão, e as OUTRAS `Activity` do app e da lib que estiverem abertas são **encerradas**
 * (`finish()`): perde-se o que nelas não foi salvo (a posição do vídeo, um formulário), e quem as abriu à
 * espera de resultado recebe `RESULT_CANCELED`. `Activity` de SDK (compra da loja, login social) **não** é
 * encerrada e o resultado dela chega. "Do app" é a que tem os dois primeiros nomes do pacote iguais aos da
 * tela do portão ou do `applicationId`; tela de SDK que mostre conteúdo do app (editor ou recorte de foto)
 * continua à vista nesse caso. **Com pacote `br.com.*` a comparação usa só `br.com`**: a tela de um SDK
 * brasileiro (`br.com.outraempresa`) também conta como do app e é encerrada, sem entregar o resultado.
 *
 * ### Folga ([graceMillis]) e as idas curtas
 * O padrão é **60 segundos**: por até um minuto fora, o app volta aberto, para quem saiu a copiar um
 * código do SMS. **Quem pegar o aparelho nesse minuto entra.** App de texto íntimo ou dado sensível passa
 * `graceMillis = 0`, que tranca em qualquer saída. Com `0`:
 * - ida e volta do **seletor de arquivo, da câmera, da folha de compartilhar** (quando o app sai da
 *   frente) pede a digital na volta. O arquivo escolhido **não se perde**: o resultado chega ao app, e a
 *   tela que ele abrir fica embaixo da cobertura até destrancar;
 * - o **próprio diálogo de biometria** não tranca de novo — nem no Android antigo, em que a senha do
 *   aparelho é uma tela cheia do sistema;
 * - outra tela do próprio app (`Activity` de vídeo, por exemplo) e girar o aparelho **não** contam como saída.
 *
 * @param enabled o interruptor do modo discreto (normalmente vindo das preferências do usuário).
 *   `false` desenha só o conteúdo (e destranca; ver o aviso acima).
 * @param graceMillis folga desde que o app saiu da frente. Default 60 s; `0` tranca em qualquer saída.
 *   Ver "Folga" acima.
 * @param hideFromRecents também esconde o app da multitarefa (ver [HideFromRecents]).
 * @param blockScreenshots só com [hideFromRecents], no Android: `true` (padrão, como sempre foi) usa
 *   `FLAG_SECURE`, que **bloqueia também o print e a gravação de tela**; `false` esconde só a miniatura,
 *   do Android 13 em diante — **nos anteriores a miniatura continua aparecendo**. Ver [HideFromRecents].
 * @param texts textos (i18n; defaults pt-BR).
 * @param mark o que aparece na tela de bloqueio. Default: um cadeado. Pode receber a logo do app —
 *   **e nada além dela**.
 * @param onUnlockFailed erro do autenticador (não é chamado quando o usuário cancela). Serve para
 *   telemetria; a tela não muda.
 * @param content o app.
 */
@Composable
fun AppLockGate(
    enabled: Boolean,
    modifier: Modifier = Modifier,
    graceMillis: Long = 60_000L,
    hideFromRecents: Boolean = enabled,
    blockScreenshots: Boolean = true,
    texts: AppLockTexts = rememberAppLockTexts(),
    mark: @Composable () -> Unit = { DefaultLockMark() },
    onUnlockFailed: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val biometric: BiometricAuth = remember { getBiometricAuth() }
    AppLockGate(
        enabled = enabled,
        biometric = biometric,
        modifier = modifier,
        graceMillis = graceMillis,
        hideFromRecents = hideFromRecents,
        blockScreenshots = blockScreenshots,
        texts = texts,
        mark = mark,
        onUnlockFailed = onUnlockFailed,
        content = content,
    )
}

/**
 * Overload com [BiometricAuth] explícito — para o app que já tem um no Koin, e para dublê de teste.
 */
@Composable
fun AppLockGate(
    enabled: Boolean,
    biometric: BiometricAuth,
    modifier: Modifier = Modifier,
    graceMillis: Long = 60_000L,
    hideFromRecents: Boolean = enabled,
    blockScreenshots: Boolean = true,
    texts: AppLockTexts = rememberAppLockTexts(),
    mark: @Composable () -> Unit = { DefaultLockMark() },
    onUnlockFailed: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    if (hideFromRecents) HideFromRecents(blockScreenshots = blockScreenshots)

    val onFailed by rememberUpdatedState(onUnlockFailed)
    val cover by rememberUpdatedState<@Composable () -> Unit> {
        AppLockCover(texts = texts, mark = mark, biometric = biometric, onUnlockFailed = { onFailed?.invoke() })
    }
    val screen = AppLockScreen(
        locals = rememberUpdatedState(currentCompositionLocalContext),
        fontScale = rememberUpdatedState(LocalDensity.current.fontScale),
        background = rememberUpdatedState(MaterialTheme.colorScheme.background),
        content = remember { { cover() } },
    ).let { first -> remember { first } }
    val gate = remember { AppLockGateState(screen) }
    gate.enabled = enabled
    gate.graceMillis = graceMillis
    gate.biometric = biometric
    gate.shield = LocalAppLockShieldOverride.current ?: rememberAppLockShield(gate.events, screen)

    // A tela recriada na volta (o sistema a tinha descartado): decide ANTES de compor o app, senão o
    // primeiro quadro sairia com o conteúdo.
    remember { gate.onFirstComposition() }

    // Ligar o modo com o app na mão não tranca — quem acabou de ligar o interruptor está aqui.
    LaunchedEffect(enabled) { if (!enabled) AppLockSession.unlock() }

    // ON_STOP/ON_START, e não ON_PAUSE/ON_RESUME: o próprio diálogo do sistema, a barra de
    // notificações puxada e a caixa de permissão pausam a tela sem que o app tenha saído — com
    // ON_PAUSE o portão se trancaria sozinho no meio do uso, inclusive por cima da biometria.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { gate.onStop() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { gate.onReturn() }

    val locked = enabled && AppLockSession.isLocked
    val showContent = !locked || gate.isCovered
    SideEffect { if (showContent) gate.contentShown = true }
    LaunchedEffect(locked, gate.isCovered) { gate.settle(locked) }

    val saved = rememberSaveableStateHolder()
    Box(modifier.fillMaxSize()) {
        if (showContent) saved.SaveableStateProvider("app") { content() } else cover()
    }
}

/** As decisões do portão, chamadas pelo ciclo de vida da tela e, no Android, pelo das outras do app. */
internal class AppLockGateState(private val screen: AppLockScreen) {
    var enabled = false
    var graceMillis = 0L
    var biometric: BiometricAuth? = null
    var shield: AppLockShield? = null

    /** O app já apareceu nesta composição: há o que preservar (e o que cobrir). */
    var contentShown = false

    /** A cobertura está numa janela acima de todas: o conteúdo pode continuar composto por baixo. */
    var isCovered by mutableStateOf(false)
        private set

    val events = AppLockEvents(onLeave = ::onLeave, onReturn = ::onReturn, onLost = { isCovered = false })

    fun onStop() {
        if (shield?.isLeavingApp != false) onLeave()
    }

    fun onFirstComposition() {
        if (enabled) AppLockSession.onForeground(nowMillis(), graceMillis)
    }

    private fun onLeave() {
        if (!enabled) return
        AppLockSession.onBackground(nowMillis())
        if (contentShown) shield?.arm()
    }

    /** Síncrono, no próprio evento: antes de o app desenhar o primeiro quadro da volta. */
    fun onReturn() {
        if (!enabled) {
            shield?.clear()
            return
        }
        AppLockSession.onForeground(nowMillis(), graceMillis)
        if (AppLockSession.isLocked && biometric?.deviceLockState() == DeviceLockState.NOT_SECURED) AppLockSession.unlock()
        when {
            !AppLockSession.isLocked -> release()
            contentShown -> isCovered = shield?.lock(screen) == true
        }
    }

    /** Destrancado: tira a cobertura. Trancado sem janela: a cobertura já está no lugar do conteúdo. */
    fun settle(locked: Boolean) {
        if (!locked) release() else if (!isCovered) { contentShown = false; shield?.clear() }
    }

    private fun release() {
        isCovered = false
        shield?.clear()
    }

    @OptIn(ExperimentalTime::class)
    private fun nowMillis(): Long = Clock.System.now().toEpochMilliseconds()
}

/** A tela de bloqueio: a marca e o botão. Pede a digital uma vez, quando está de fato na frente. */
@Composable
internal fun AppLockCover(
    texts: AppLockTexts,
    mark: @Composable () -> Unit,
    biometric: BiometricAuth,
    onUnlockFailed: () -> Unit,
) {
    // Enquanto o diálogo do sistema está aberto, não adianta abrir outro: no Android o segundo
    // `authenticate` derruba o primeiro com ERROR_CANCELED, e o usuário vê o leitor sumir sozinho.
    var prompting by remember { mutableStateOf(false) }
    var asked by remember { mutableStateOf(false) }
    // O sistema pode recusar o diálogo sem avisar ninguém; de volta à frente, o botão tem de responder.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { prompting = false }
    val requestUnlock: () -> Unit = requestUnlock@{
        if (prompting) return@requestUnlock
        prompting = true
        biometric.authenticate(
            title = texts.promptTitle,
            subtitle = texts.promptSubtitle,
            allowDeviceCredential = true,
            onSuccess = {
                prompting = false
                AppLockSession.unlock()
            },
            onError = {
                prompting = false
                onUnlockFailed()
            },
            onCancel = { prompting = false },
        )
    }

    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val inFront = state.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(inFront) {
        when {
            // Sem trava no aparelho não existe o que conferir, e insistir só deixaria o dono para fora.
            // UNKNOWN não entra aqui: não saber não é não ter.
            biometric.deviceLockState() == DeviceLockState.NOT_SECURED -> AppLockSession.unlock()
            inFront && !asked -> {
                asked = true
                requestUnlock()
            }
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            // Rola: com letra grande em tela baixa, o botão é a única saída e não pode ficar cortado.
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            mark()
            AppButton(
                text = texts.unlockButton,
                onClick = requestUnlock,
                modifier = Modifier.padding(top = 32.dp).widthIn(max = 320.dp),
            )
        }
    }
}

/** Cadeado neutro — não diz nada sobre o app, que é o ponto. */
@Composable
private fun DefaultLockMark() {
    Icon(
        imageVector = Icons.Filled.Lock,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(64.dp),
    )
}

/** [AppLockTexts] no idioma do aparelho (2.219.0). */
@Composable
fun rememberAppLockTexts(): AppLockTexts {
    val desbloquear = kmpStringResource(Res.string.kmplib_unlock)
    return AppLockTexts(unlockButton = desbloquear, promptTitle = desbloquear)
}
