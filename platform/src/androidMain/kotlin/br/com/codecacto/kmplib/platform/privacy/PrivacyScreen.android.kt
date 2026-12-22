package br.com.codecacto.kmplib.platform.privacy

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import br.com.codecacto.kmplib.core.util.AppLogger
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * **`FLAG_SECURE` na janela da `Activity`** — a API oficial do Android para tirar o app da
 * miniatura de recentes (e de print/gravação de tela).
 *
 * É um `object` porque o estado é da **janela do app**, não de quem pediu: duas telas pedindo
 * ocultação e uma instância por chamada dariam dois estados brigando pelo mesmo flag.
 *
 * A `Activity` chega pelo `kmpLibPlatformOnResume(activity)` e é guardada em [WeakReference] (o
 * mesmo padrão do `BiometricAuthHolder`). Ao trocar de instância — rotação, mudança de tema do
 * sistema, `recreate()` —, o flag é **reaplicado na janela nova**: sem isso, girar o aparelho
 * derrubaria a proteção sem nenhum sinal na tela.
 *
 * **Só desliga o que ela mesma ligou**, tela por tela. O app que põe o `FLAG_SECURE` (ou chama
 * `setRecentsScreenshotEnabled(false)`) por conta própria continua protegido. O sistema não deixa ler
 * a miniatura: quem a esconde por conta própria **e** usa [setHidden] deve ficar com um caminho só.
 */
object AndroidPrivacyScreen : PrivacyScreen {

    private const val TAG = "PrivacyScreen"

    private var activityRef: WeakReference<Activity>? = null
    private var hidden: Boolean = false
    private var blockScreenshots: Boolean = true

    /** As telas em que a proteção foi ligada AQUI. Mexido só na thread principal. */
    private val securedByLib: MutableSet<Activity> = Collections.newSetFromMap(WeakHashMap())
    private val thumbnailHiddenByLib: MutableSet<Activity> = Collections.newSetFromMap(WeakHashMap())

    override val isSupported: Boolean = true

    /** O que vale de fato: pedir "só a miniatura" num Android sem essa API não esconde nada. */
    override val isHidden: Boolean get() = hidden && (blockScreenshots || canHideWithoutBlockingScreenshots)

    override val canHideWithoutBlockingScreenshots: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    override fun setHidden(hidden: Boolean) = setHidden(hidden, blockScreenshots = true)

    override fun setHidden(hidden: Boolean, blockScreenshots: Boolean) {
        if (this.hidden == hidden && (!hidden || this.blockScreenshots == blockScreenshots)) return
        this.hidden = hidden
        this.blockScreenshots = blockScreenshots
        val activity = activityRef?.get()
        if (activity == null) {
            // Sem Activity o estado fica guardado e é aplicado no próximo onResume. Registrar
            // porque "pedi para esconder e nada aconteceu" precisa deixar rastro.
            AppLogger.w(TAG, "setHidden($hidden) sem Activity — aplicado no próximo onResume")
            return
        }
        apply(activity)
    }

    /** Chamado por `kmpLibPlatformOnResume`. Reaplica o estado na janela da instância atual. */
    fun setActivity(activity: Activity) {
        activityRef = WeakReference(activity)
        apply(activity)
    }

    /** Chamado por `kmpLibPlatformOnPause`. */
    fun clearActivity() {
        activityRef = null
    }

    private fun apply(activity: Activity) {
        activity.runOnUiThread {
            val window = activity.window
            if (hidden && blockScreenshots) {
                val alreadySecure = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
                if (!alreadySecure) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    securedByLib += activity
                }
            } else if (securedByLib.remove(activity)) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            // API 33+: some da miniatura sem mexer no print.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (hidden) {
                    activity.setRecentsScreenshotEnabled(false)
                    thumbnailHiddenByLib += activity
                } else if (thumbnailHiddenByLib.remove(activity)) {
                    activity.setRecentsScreenshotEnabled(true)
                }
            }
        }
    }
}

actual fun getPrivacyScreen(): PrivacyScreen = AndroidPrivacyScreen
