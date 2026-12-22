package br.com.codecacto.kmplib.ui.security

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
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
    private val guards = mutableMapOf<Activity, Dialog>()

    fun start() = host.application.registerActivityLifecycleCallbacks(this)

    fun dispose() {
        host.application.unregisterActivityLifecycleCallbacks(this)
        clear()
    }

    override val isLeavingApp: Boolean get() = !host.isChangingConfigurations && others.isEmpty()

    override fun arm() = guard(host)

    override fun lock(screen: AppLockScreen): Boolean {
        val from = others.lastOrNull() ?: host
        AppLockWindow.screen = screen
        AppLockWindow.host = WeakReference(host)
        guard(from)
        return try {
            from.startActivity(Intent(from, AppLockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION))
            true
        } catch (e: Exception) {
            AppLogger.e(TAG, "a tela de bloqueio não abriu: ${e::class.simpleName}")
            AppLockWindow.screen = null
            false
        }
    }

    override fun clear() {
        if (AppLockWindow.host?.get() === host) {
            AppLockWindow.screen = null
            AppLockWindow.host = null
        }
        guards.values.forEach { runCatching { it.dismiss() } }
        guards.clear()
    }

    /**
     * Janela opaca posta com a tela JÁ parada (ninguém a vê entrar): quando o app volta, o primeiro
     * quadro é ela, e não a folha que estava aberta, até a [AppLockActivity] chegar.
     */
    private fun guard(activity: Activity) {
        if (activity in guards || activity.isFinishing || activity.isDestroyed) return
        val color = screen.background.value.toArgb()
        runCatching {
            Dialog(activity, android.R.style.Theme_Black_NoTitleBar).apply {
                setCancelable(false)
                setContentView(View(activity).apply { setBackgroundColor(color) })
                window?.apply {
                    setBackgroundDrawable(ColorDrawable(color))
                    setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
                    addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
                    setWindowAnimations(0)
                }
                show()
            }
        }.onSuccess { guards[activity] = it }
            .onFailure { AppLogger.w(TAG, "cobertura de saída não abriu: ${it::class.simpleName}") }
    }

    override fun onActivityStarted(activity: Activity) {
        if (activity === host || activity is AppLockActivity) return
        val appWasAway = others.isEmpty()
        others += activity
        if (appWasAway) events.onReturn()
    }

    override fun onActivityStopped(activity: Activity) {
        if (activity === host || !others.remove(activity)) return
        if (others.isEmpty() && !activity.isChangingConfigurations && !activity.isFinishing) {
            events.onLeave()
            guard(activity)
        }
    }

    override fun onActivityDestroyed(activity: Activity) {
        others -= activity
        guards.remove(activity)?.let { runCatching { it.dismiss() } }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    private companion object {
        const val TAG = "AppLock"
    }
}
