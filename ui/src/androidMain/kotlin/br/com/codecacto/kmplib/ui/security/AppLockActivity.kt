package br.com.codecacto.kmplib.ui.security

import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.addCallback
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCompositionContext
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.ComposeView
import androidx.fragment.app.FragmentActivity
import br.com.codecacto.kmplib.platform.kmpLibPlatformOnPause
import br.com.codecacto.kmplib.platform.kmpLibPlatformOnResume

/**
 * A tela de bloqueio do [AppLockGate]: acima de toda janela do app (ver [AppLockShield]). Declarada no
 * manifesto da lib, `exported = false`; o app não a chama nem a declara.
 *
 * Fecha sozinha quando a trava sai. "Voltar" manda o app para trás, sem destrancar.
 */
internal class AppLockActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val screen = AppLockWindow.screen
        if (screen == null || !AppLockSession.isLocked) {
            // Processo novo: o sistema recriou esta tela sem o app por baixo, que já nasce trancado.
            finish()
            return
        }
        enableEdgeToEdge()
        window.decorView.setBackgroundColor(screen.background.value.toArgb())
        onBackPressedDispatcher.addCallback(this) { moveTaskToBack(true) }

        // O tema vem do app; contexto, ciclo de vida e densidade são os DESTA janela. A `source` só leva
        // o tema (não desenha nada); a `cover` herda dela e recebe os locais da própria janela.
        val source = ComposeView(this)
        val cover = ComposeView(this)
        source.setContent {
            LaunchedEffect(Unit) {
                snapshotFlow { AppLockSession.isLocked && AppLockWindow.screen != null }.collect { if (!it) finish() }
            }
            CompositionLocalProvider(screen.locals.value) {
                val parent = rememberCompositionContext()
                SideEffect { cover.setParentCompositionContext(parent) }
            }
        }
        cover.setContent { screen.Content() }
        val full = ViewGroup.LayoutParams.MATCH_PARENT
        setContentView(
            FrameLayout(this).apply {
                addView(source, FrameLayout.LayoutParams(0, 0))
                addView(cover, FrameLayout.LayoutParams(full, full))
            },
        )
    }

    override fun onResume() {
        super.onResume()
        // A digital abre NESTA tela.
        kmpLibPlatformOnResume(this)
    }

    override fun onPause() {
        kmpLibPlatformOnPause()
        // App que registra a `Activity` só no onCreate continua com ela registrada depois do bloqueio.
        if (isFinishing) (AppLockWindow.host?.get() as? FragmentActivity)?.takeUnless { it.isDestroyed }?.let(::kmpLibPlatformOnResume)
        super.onPause()
    }
}
