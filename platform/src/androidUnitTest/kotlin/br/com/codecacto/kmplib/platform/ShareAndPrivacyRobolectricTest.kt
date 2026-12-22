package br.com.codecacto.kmplib.platform

import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.os.Bundle
import android.os.Looper
import android.view.WindowManager
import androidx.core.content.FileProvider
import androidx.fragment.app.FragmentActivity
import br.com.codecacto.kmplib.platform.privacy.AndroidPrivacyScreen
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShareAndPrivacyRobolectricTest {

    class Tela : FragmentActivity() {
        /** O sistema não deixa ler a miniatura: guarda o último valor pedido. */
        var miniatura = true
        override fun setRecentsScreenshotEnabled(enabled: Boolean) {
            super.setRecentsScreenshotEnabled(enabled)
            miniatura = enabled
        }

        val printBloqueado get() = window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
    }

    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val resultados = mutableListOf<ShareFileResult>()

    private fun esperar() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))

    private fun enviar() = AndroidShareHandler(app)
        .shareFileForResult(byteArrayOf(1, 2), "copia.pdf", "application/pdf") { resultados += it }

    @AfterTest
    fun limpar() {
        AndroidPrivacyScreen.setHidden(false)
        AndroidPrivacyScreen.clearActivity()
        ShareHandlerHolder.clearActivity()
        BiometricAuthHolder.clearActivity()
        // O FileProvider guarda as pastas do processo; no Robolectric elas mudam a cada teste.
        val pastas = FileProvider::class.java.getDeclaredField("sCache").apply { isAccessible = true }.get(null)
        (pastas as MutableMap<*, *>).clear()
    }

    @Test
    fun `escolher um app entrega HANDED_OFF uma vez so`() {
        val c = Robolectric.buildActivity(Tela::class.java).setup()
        ShareHandlerHolder.setActivity(c.get())
        enviar()
        val chooser = shadowOf(c.get()).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertTrue(resultados.isEmpty(), "a folha está aberta: ainda não terminou")
        c.pause()
        @Suppress("DEPRECATION")
        chooser.getParcelableExtra<IntentSender>(Intent.EXTRA_CHOSEN_COMPONENT_INTENT_SENDER)!!.sendIntent(app, 0, null, null, null)
        esperar()
        c.resume()
        esperar()
        assertEquals(listOf(ShareFileResult.HANDED_OFF), resultados)
    }

    @Test
    fun `falha ao compartilhar texto ou link nao leva a excecao nem o texto ao log`() {
        val quebrado = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) = throw IllegalStateException("oração secreta")
            override fun startActivity(intent: Intent, options: Bundle?) = startActivity(intent)
        }
        ShadowLog.clear()
        val share = AndroidShareHandler(quebrado)
        assertFailsWith<IllegalStateException> { share.shareText("oração secreta", "t") }
        assertFailsWith<IllegalStateException> { share.shareLink("https://exemplo.com", "oração secreta", "t") }
        val logs = ShadowLog.getLogs()
        assertTrue(logs.any { "IllegalStateException" in it.msg.orEmpty() }, "a classe do erro é registrada")
        assertTrue(logs.none { it.throwable != null || "secreta" in it.msg.orEmpty() })
    }

    @Test
    fun `voltar sem escolher entrega UNKNOWN`() {
        val c = Robolectric.buildActivity(Tela::class.java).setup()
        ShareHandlerHolder.setActivity(c.get())
        enviar()
        c.pause()
        esperar()
        assertTrue(resultados.isEmpty())
        c.resume()
        esperar()
        assertEquals(listOf(ShareFileResult.UNKNOWN), resultados)
    }

    @Test
    fun `android 13 ou mais novo esconde so a miniatura`() {
        val c = Robolectric.buildActivity(Tela::class.java).setup()
        AndroidPrivacyScreen.setActivity(c.get())
        fun printBloqueado() = c.get().window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0
        AndroidPrivacyScreen.setHidden(hidden = true, blockScreenshots = false)
        assertTrue(AndroidPrivacyScreen.isHidden)
        assertFalse(printBloqueado())
        AndroidPrivacyScreen.setHidden(hidden = true, blockScreenshots = true)
        assertTrue(printBloqueado())
    }

    @Test
    fun `a protecao que o app ligou por conta propria continua depois do onResume`() {
        val tela = Robolectric.buildActivity(Tela::class.java).setup().get()
        tela.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        tela.setRecentsScreenshotEnabled(false)
        repeat(2) {
            kmpLibPlatformOnResume(tela)
            assertTrue(tela.printBloqueado, "FLAG_SECURE do app")
            assertFalse(tela.miniatura, "miniatura escondida pelo app")
            kmpLibPlatformOnPause()
        }
    }

    @Test
    fun `ligar e desligar na lib nao apaga o FLAG_SECURE do app`() {
        val tela = Robolectric.buildActivity(Tela::class.java).setup().get()
        tela.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        kmpLibPlatformOnResume(tela)
        AndroidPrivacyScreen.setHidden(true)
        AndroidPrivacyScreen.setHidden(false)
        assertTrue(tela.printBloqueado)
    }

    @Test
    fun `a protecao que a lib ligou ela desliga e cada tela tem a sua`() {
        val uma = Robolectric.buildActivity(Tela::class.java).setup().get()
        val outra = Robolectric.buildActivity(Tela::class.java).setup().get()
        kmpLibPlatformOnResume(uma)
        AndroidPrivacyScreen.setHidden(true)
        assertTrue(uma.printBloqueado && !uma.miniatura)
        kmpLibPlatformOnResume(outra)
        assertTrue(outra.printBloqueado && !outra.miniatura)
        AndroidPrivacyScreen.setHidden(false)
        assertTrue(!outra.printBloqueado && outra.miniatura)
        kmpLibPlatformOnResume(uma) // de volta à primeira, que tinha ficado protegida
        assertTrue(!uma.printBloqueado && uma.miniatura)
    }

    @Test
    @Config(sdk = [32])
    fun `antes do android 13 so a miniatura nao esconde e o app fica sabendo`() {
        assertFalse(AndroidPrivacyScreen.canHideWithoutBlockingScreenshots)
        AndroidPrivacyScreen.setHidden(hidden = true, blockScreenshots = false)
        assertFalse(AndroidPrivacyScreen.isHidden)
    }

    @Test
    fun `a trava do aparelho se le sem nenhuma tela aberta`() {
        BiometricAuthHolder.init(app)
        BiometricAuthHolder.clearActivity()
        val keyguard = shadowOf(app.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager)
        keyguard.setIsDeviceSecure(true)
        assertEquals(DeviceLockState.SECURED, AndroidBiometricAuth().deviceLockState())
        keyguard.setIsDeviceSecure(false)
        assertEquals(DeviceLockState.NOT_SECURED, AndroidBiometricAuth().deviceLockState())
    }
}
