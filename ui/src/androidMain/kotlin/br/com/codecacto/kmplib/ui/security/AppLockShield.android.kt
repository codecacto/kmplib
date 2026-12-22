package br.com.codecacto.kmplib.ui.security

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.inspector.WindowInspector
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.ObserverHandle
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import br.com.codecacto.kmplib.core.util.AppLogger
import java.lang.ref.WeakReference

@Composable
internal actual fun rememberAppLockShield(events: AppLockEvents, screen: AppLockScreen): AppLockShield? {
    val activity = LocalContext.current.findActivity() ?: return null
    val shield = remember(activity) { AndroidAppLockShield(activity, events, screen) }
    DisposableEffect(shield) {
        shield.start()
        onDispose { shield.dispose() }
    }
    return shield
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** O que a [AppLockActivity] desenha. Só em memória: processo novo não tem, e a tela se fecha sozinha. */
internal object AppLockWindow {
    var screen: AppLockScreen? by mutableStateOf(null)
    var host: WeakReference<Activity>? = null
}

private class AndroidAppLockShield(
    private val host: Activity,
    private val events: AppLockEvents,
    private val screen: AppLockScreen,
) : AppLockShield, Application.ActivityLifecycleCallbacks {

    /** As outras telas DO APP na frente (vídeo, câmera). A de bloqueio não conta. */
    private val others = mutableSetOf<Activity>()

    /** A última é a de cima. Só passa de uma por tela antes do Android 10 (ver [lock]). */
    private val guards = mutableMapOf<Activity, List<Dialog>>()

    /** Janelas do app abertas acima da cobertura, escondidas até destrancar. */
    private val hidden = mutableSetOf<View>()

    private val main = Handler(Looper.getMainLooper())
    private var retried = false

    /** A tela de bloqueio não veio: a trava está dentro da tela do portão, e só lá. */
    private var insideOnly = false
    private var windowWatch: ObserverHandle? = null

    fun start() = host.application.registerActivityLifecycleCallbacks(this)

    fun dispose() {
        host.application.unregisterActivityLifecycleCallbacks(this)
        clear()
        reveal(hidden.toList())
    }

    override val isLeavingApp: Boolean get() = !host.isChangingConfigurations && others.isEmpty()

    private val isCovering: Boolean
        get() = AppLockSession.isLocked && AppLockWindow.screen != null && AppLockWindow.host?.get() === host

    override fun arm() = guard(host)

    override fun lock(screen: AppLockScreen): Boolean {
        val from = others.lastOrNull() ?: host
        AppLockWindow.screen = screen
        AppLockWindow.host = WeakReference(host)
        retried = false
        insideOnly = false
        // Antes do Android 10 o sistema não deixa listar as janelas: cobre de novo o que abriu com o app parado.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && from in guards) addGuard(from) else guard(from)
        hideAbove(from)
        watchNewWindows()
        if (open(from)) return true
        AppLockWindow.screen = null
        lockInsideOnly()
        return false
    }

    /**
     * Toda janela do Compose nasce de uma mudança de estado, aplicada ANTES do quadro que a abre. Pedir ali
     * o layout da cobertura põe o pré-desenho dela na frente da fila daquele quadro: a janela nova é
     * escondida antes do primeiro desenho. Sem laço por quadro.
     */
    private fun watchNewWindows() {
        windowWatch?.dispose()
        windowWatch = Snapshot.registerApplyObserver { _, _ ->
            if (Looper.myLooper() == Looper.getMainLooper()) checkBeforeNextFrame() else main.post(::checkBeforeNextFrame)
        }
    }

    private fun checkBeforeNextFrame() = guards.values.forEach { it.last().window?.decorView?.requestLayout() }

    private fun open(from: Activity): Boolean = try {
        from.startActivity(
            Intent(from, AppLockActivity::class.java)
                // SINGLE_TOP: pedir de novo com ela já no topo não empilha outra.
                .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        true
    } catch (e: Exception) {
        AppLogger.e(TAG, "a tela de bloqueio não abriu: ${e::class.simpleName}")
        false
    }

    override fun clear() {
        main.removeCallbacksAndMessages(null)
        windowWatch?.dispose()
        windowWatch = null
        if (AppLockWindow.host?.get() === host) {
            AppLockWindow.screen = null
            AppLockWindow.host = null
        }
        // Sem a tela de bloqueio a cobertura sai com o app AINDA trancado: as janelas só voltam ao destrancar.
        if (AppLockSession.isLocked) {
            hide(host, windowsOf(host))
        } else {
            insideOnly = false
            reveal(hidden.toList())
        }
        guards.values.flatten().forEach { runCatching { it.dismiss() } }
        guards.clear()
    }

    /**
     * Janela opaca posta com a tela JÁ parada (ninguém a vê entrar): quando o app volta, o primeiro
     * quadro é ela, e não a folha que estava aberta, até a [AppLockActivity] chegar.
     */
    private fun guard(activity: Activity) {
        if (activity !in guards) addGuard(activity)
    }

    private fun addGuard(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return
        val color = screen.background.value.toArgb()
        runCatching {
            Dialog(activity, android.R.style.Theme_Black_NoTitleBar).apply {
                setCancelable(false)
                setContentView(GuardView(activity, color) { if (isCovering) hideAbove(activity) })
                window?.apply {
                    setBackgroundDrawable(ColorDrawable(color))
                    setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                    addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
                    setWindowAnimations(0)
                }
                show()
            }
        }.onSuccess { guards[activity] = guards[activity].orEmpty() + it }
            .onFailure { AppLogger.w(TAG, "cobertura de saída não abriu: ${it::class.simpleName}") }
    }

    /**
     * Entre janelas da mesma `Activity`, a mais nova fica por cima: o diálogo que abrir depois da cobertura
     * (o resultado do seletor de arquivo, um link) passaria na frente dela até a tela de bloqueio chegar.
     * Ele fica escondido e volta ao destrancar. Do Android 10 em diante; antes, ver [lock].
     */
    private fun hideAbove(activity: Activity) {
        val guard = guards[activity]?.lastOrNull()?.window?.decorView ?: return
        val windows = windowsOf(activity)
        val at = windows.indexOf(guard)
        if (at < 0) return // a cobertura já não está na tela: não há "acima dela"
        hide(activity, windows.drop(at + 1))
    }

    /** As janelas abertas pela [activity], da mais antiga à mais nova. Vazio antes do Android 10. */
    private fun windowsOf(activity: Activity): List<View> =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) emptyList()
        else WindowInspector.getGlobalWindowViews().filter { it.context.findActivity() === activity }

    private fun hide(activity: Activity, windows: List<View>) {
        val keep = guards[activity].orEmpty().mapNotNull { it.window?.decorView } + activity.window.decorView
        windows.filter { it.visibility == View.VISIBLE && it !in keep }.forEach {
            it.visibility = View.INVISIBLE
            hidden += it
        }
    }

    private fun reveal(windows: List<View>) {
        windows.forEach { it.visibility = View.VISIBLE }
        hidden -= windows.toSet()
    }

    /**
     * A cobertura não tem botão: sem a tela de bloqueio (o sistema pode recusar a abertura sem erro, ou
     * encerrá-la), a pessoa ficaria presa. Pede mais uma vez e, se não vier, tranca dentro da própria tela.
     */
    private fun onLockScreenMissing(activity: Activity) {
        if (!isCovering) return
        if (!retried) {
            retried = true
            if (open(activity)) return watch(activity)
        }
        AppLogger.w(TAG, "a tela de bloqueio não chegou: cobertura dentro da tela")
        lockInsideOnly()
        events.onLost()
    }

    private fun watch(activity: Activity) {
        main.removeCallbacksAndMessages(null)
        main.postDelayed({ onLockScreenMissing(activity) }, LOCK_SCREEN_WAIT_MILLIS)
    }

    /**
     * Só a tela do portão sabe se cobrir por dentro: sem a tela de bloqueio, as outras DO APP e da lib se
     * encerram. A que veio de um SDK (compra da loja, login social) fica: encerrá-la perderia o resultado, e
     * o que ela mostra não é do app. Dela sai a cobertura, que não tem botão e a deixaria presa.
     */
    private fun lockInsideOnly() {
        insideOnly = true
        val (own, foreign) = others.toList().partition(::isOwn)
        own.forEach { it.finish() }
        foreign.forEach { activity ->
            guards.remove(activity)?.forEach { runCatching { it.dismiss() } }
            reveal(hidden.filter { it.context.findActivity() === activity })
        }
    }

    /**
     * Do app = começa como a tela do portão ou como o `applicationId` (os dois primeiros nomes do pacote:
     * `com.empresa`). Na dúvida pende para "do app": encerrar custa menos que mostrar conteúdo trancado.
     * Em pacote `br.com.empresa` os dois primeiros são só `br.com`: SDK brasileiro também conta como do app.
     */
    private fun isOwn(activity: Activity): Boolean {
        val name = activity.javaClass.name
        return name.startsWith(LIB_PACKAGE) || packageRoot(name) in setOf(packageRoot(host.javaClass.name), packageRoot(host.packageName))
    }

    private fun packageRoot(name: String) = name.split('.').take(2)

    override fun onActivityStarted(activity: Activity) {
        if (activity === host || activity is AppLockActivity) return
        val appWasAway = others.isEmpty()
        others += activity
        when {
            appWasAway -> events.onReturn()
            // Estava embaixo da tela do SDK, parada, e reapareceu com o app ainda trancado.
            insideOnly && AppLockSession.isLocked && isOwn(activity) -> activity.finish()
        }
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity is AppLockActivity) main.removeCallbacksAndMessages(null) else if (isCovering) watch(activity)
    }

    override fun onActivityPaused(activity: Activity) {
        if (activity !is AppLockActivity) main.removeCallbacksAndMessages(null)
    }

    override fun onActivityStopped(activity: Activity) {
        if (activity === host || !others.remove(activity)) return
        // Com a tela do portão já de volta à frente (REORDER_TO_FRONT), ninguém saiu do app.
        if (others.isEmpty() && !activity.isChangingConfigurations && !activity.isFinishing && !isHostStarted) {
            events.onLeave()
            // Trancado só por dentro, ninguém tiraria a cobertura da tela de um SDK na volta (ver [lockInsideOnly]).
            if (!insideOnly || !AppLockSession.isLocked || isOwn(activity)) guard(activity)
        }
    }

    private val isHostStarted: Boolean
        get() = (host as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) == true

    override fun onActivityDestroyed(activity: Activity) {
        others -= activity
        guards.remove(activity)?.forEach { runCatching { it.dismiss() } }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    private companion object {
        const val TAG = "AppLock"
        const val LIB_PACKAGE = "br.com.codecacto.kmplib."

        /** Folga para a tela de bloqueio entrar num aparelho lento. */
        const val LOCK_SCREEN_WAIT_MILLIS = 1_500L
    }
}

/** A cobertura: uma cor só. [onCheck] roda antes de cada desenho dela e quando outra janela lhe tira o foco. */
@SuppressLint("ViewConstructor")
private class GuardView(context: Context, color: Int, private val onCheck: () -> Unit) : View(context) {
    private val beforeDraw = ViewTreeObserver.OnPreDrawListener {
        onCheck()
        true
    }

    init {
        setBackgroundColor(color)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(beforeDraw)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(beforeDraw)
        super.onDetachedFromWindow()
    }

    /** Diálogo que não é do Compose não passa pelo aviso de estado: sai assim que toma o foco. */
    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) onCheck()
    }
}
