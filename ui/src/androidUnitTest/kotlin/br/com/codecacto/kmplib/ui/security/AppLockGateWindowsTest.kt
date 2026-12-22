package br.com.codecacto.kmplib.ui.security

import android.app.Activity
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import br.com.codecacto.kmplib.platform.BiometricAuth
import br.com.codecacto.kmplib.platform.BiometricType
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.Duration
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * O portão com FOLHA e DIÁLOGO abertos: cada um tem janela própria, então a cobertura precisa ficar
 * acima da janela, não só do conteúdo. Roda o Android de verdade (Robolectric), com janelas reais.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppLockGateWindowsTest {

    class Tela : FragmentActivity()

    private class Digital(var responde: Boolean = true) : BiometricAuth {
        var pedidos = 0
        override fun isAvailable() = true
        override fun getBiometricType() = BiometricType.FINGERPRINT
        override fun authenticate(
            title: String, subtitle: String, onSuccess: () -> Unit, onError: (String) -> Unit, onCancel: () -> Unit,
        ) {
            pedidos++
            if (responde) onSuccess() else onCancel()
        }
    }

    private val digital = Digital()
    private var folha by mutableStateOf(false)
    private var dialogo by mutableStateOf(false)
    private var rascunho = ""

    @BeforeTest
    fun trancado() = AppLockSession.lock()

    private val telas = mutableListOf<ActivityController<*>>()

    private fun <T : Activity> tela(tipo: Class<T>) = Robolectric.buildActivity(tipo).also { telas += it }

    /**
     * O Compose despacha por um objeto do PROCESSO: trabalho pendente no fim de um teste nunca roda (o
     * Robolectric troca o looper), e o teste seguinte não recompõe mais. Fecha tudo e esvazia a fila.
     */
    @AfterTest
    fun fecharTudo() {
        telas.reversed().filterNot { it.get().isDestroyed }.forEach { runCatching { it.close() } }
        esperar()
    }

    private fun abrir(folga: Long = 0L): ActivityController<Tela> {
        val controller = tela(Tela::class.java).create()
        controller.get().setContent {
            MaterialTheme {
                AppLockGate(enabled = true, biometric = digital, graceMillis = folga) {
                    var texto by remember { mutableStateOf("") }
                    if (texto.isEmpty()) texto = "o que eu estava escrevendo ${System.nanoTime()}"
                    rascunho = texto
                    Box(Modifier.fillMaxSize()) { Text(texto) }
                    if (folha) ModalBottomSheet(onDismissRequest = {}) { Text("segredo na folha") }
                    if (dialogo) Dialog(onDismissRequest = {}) { Text("segredo no diálogo") }
                }
            }
        }
        controller.start().resume().visible()
        esperar()
        return controller
    }

    private fun esperar(millis: Long = 800) {
        // O Compose avisa as mudanças de estado por uma corrotina do processo, presa ao looper do 1º teste.
        repeat(2) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis / 2))
        }
    }

    private fun sairEVoltar(c: ActivityController<Tela>) {
        digital.responde = false
        c.pause().stop()
        esperar()
        c.start().resume()
        esperar()
    }

    private fun aberta(): Intent? = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
    private fun janelas(): List<View> = WindowInspector.getGlobalWindowViews()

    /** A cobertura: janela cujo conteúdo é uma View lisa (o Compose é sempre um ViewGroup). */
    private fun ehCobertura(janela: View): Boolean {
        val dentro = janela.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)
        return dentro != null && dentro !is ViewGroup
    }

    private fun acimaDaCobertura(): List<View> {
        val todas = janelas()
        val cobertura = todas.indexOfLast(::ehCobertura)
        assertTrue(cobertura >= 0, "a cobertura está de pé")
        return todas.drop(cobertura + 1)
    }

    private val telaDeBloqueio = "br.com.codecacto.kmplib.ui.security.AppLockActivity"

    @Test
    fun `folha aberta ao trancar fica embaixo da tela de bloqueio`() {
        val c = abrir()
        folha = true
        esperar()
        assertTrue(janelas().size >= 2, "a folha abre em janela própria")
        sairEVoltar(c)
        assertTrue(AppLockSession.isLocked)
        assertEquals(telaDeBloqueio, aberta()?.component?.className)
    }

    @Test
    fun `dialogo aberto ao trancar fica embaixo da tela de bloqueio`() {
        val c = abrir()
        dialogo = true
        esperar()
        sairEVoltar(c)
        assertEquals(telaDeBloqueio, aberta()?.component?.className)
    }

    @Test
    fun `dialogo aberto com o app ja trancado pela volta do seletor de arquivo fica embaixo`() {
        val c = abrir()
        digital.responde = false
        c.pause().stop()
        esperar()
        c.start() // a volta: o resultado do seletor chega entre o start e o resume
        dialogo = true // "Restaurar esta cópia?"
        c.resume()
        esperar()
        assertEquals(telaDeBloqueio, aberta()?.component?.className)
    }

    @Test
    fun `o que a pessoa escrevia continua la depois de destrancar`() {
        val c = abrir()
        val antes = rascunho
        sairEVoltar(c)
        AppLockSession.unlock()
        esperar()
        assertEquals(antes, rascunho)
    }

    @Test
    fun `dentro da folga nada se abre`() {
        val c = abrir(folga = 60_000L)
        sairEVoltar(c)
        assertNull(aberta())
    }

    @Test
    fun `janela que abre depois da cobertura nao aparece acima dela`() {
        val c = abrir()
        digital.responde = false
        c.pause().stop()
        esperar()
        dialogo = true // abre com o app parado: a janela nasce depois da cobertura
        esperar()
        c.start()
        assertTrue(acimaDaCobertura().isNotEmpty(), "o diálogo é mais novo que a cobertura")
        assertTrue(acimaDaCobertura().none { it.visibility == View.VISIBLE }, "na volta, antes do primeiro quadro")
        folha = true // e esta, com o app já trancado
        c.resume()
        esperar()
        assertTrue(acimaDaCobertura().size >= 2)
        assertTrue(acimaDaCobertura().none { it.visibility == View.VISIBLE }, "aberta já trancado")

        AppLockSession.unlock()
        esperar()
        assertTrue(janelas().none(::ehCobertura))
        assertTrue(janelas().all { it.visibility == View.VISIBLE }, "destrancado, tudo volta")
    }

    @Test
    fun `se a tela de bloqueio nao chega ela e pedida de novo e depois a cobertura vem para dentro da tela`() {
        val c = abrir()
        sairEVoltar(c)
        assertEquals(telaDeBloqueio, aberta()?.component?.className)
        val montado = rascunho
        esperar(3_000)
        assertEquals(telaDeBloqueio, aberta()?.component?.className, "pede de novo")
        esperar(3_000)
        assertTrue(janelas().none(::ehCobertura), "a cobertura lisa, sem botão, não pode ficar")
        assertTrue(AppLockSession.isLocked)
        assertNull(aberta(), "não insiste para sempre")

        AppLockSession.unlock()
        esperar()
        assertTrue(rascunho != montado, "trancado sem janela, o conteúdo saiu da tela")
    }

    @Test
    fun `tela de bloqueio encerrada antes da hora e pedida de novo`() {
        val c = abrir()
        sairEVoltar(c)
        aberta()
        c.pause()
        val bloqueio = abrirBloqueio()
        bloqueio.pause()
        bloqueio.get().finish()
        c.resume()
        bloqueio.stop().destroy()
        esperar(3_000)
        assertTrue(AppLockSession.isLocked)
        assertEquals(telaDeBloqueio, aberta()?.component?.className)
    }

    @Test
    fun `a tela do portao trazida para a frente de outra tela do app nao fica coberta`() {
        val c = abrir()
        digital.responde = false
        c.pause()
        val video = tela(Tela::class.java).setup()
        c.stop()
        esperar()
        video.pause()
        c.restart().resume() // REORDER_TO_FRONT: a outra para sem encerrar, com esta já na frente
        video.stop()
        esperar()
        assertFalse(AppLockSession.isLocked)
        assertTrue(janelas().none(::ehCobertura))
        c.pause().stop() // e sair do app de verdade continua trancando
        c.restart().resume()
        esperar()
        assertTrue(AppLockSession.isLocked)
    }

    // ---- a tela de bloqueio não veio

    private fun dialogoComum(dona: Activity) =
        android.app.Dialog(dona).apply { setContentView(android.widget.FrameLayout(dona)); show() }.window!!.decorView

    @Test
    fun `sem a tela de bloqueio as janelas do app so voltam ao destrancar`() {
        val c = abrir()
        val antiga = dialogoComum(c.get()) // não é do Compose: não sai com o conteúdo
        digital.responde = false
        c.pause().stop()
        esperar()
        val nova = dialogoComum(c.get())
        c.start().resume()
        esperar(3_000)
        esperar(3_000)
        assertTrue(janelas().none(::ehCobertura), "a trava foi para dentro da tela")
        assertTrue(AppLockSession.isLocked)
        assertEquals(View.INVISIBLE, nova.visibility, "a que estava escondida")
        assertEquals(View.INVISIBLE, antiga.visibility, "a que a cobertura tapava")

        AppLockSession.unlock()
        esperar()
        assertEquals(View.VISIBLE, nova.visibility)
        assertEquals(View.VISIBLE, antiga.visibility)
    }

    /** O portão, com [outra] na frente, sai do app, volta e a tela de bloqueio nunca chega. */
    private fun <T : Activity> semBloqueioCom(outra: Class<T>, antes: () -> Unit = {}): Pair<ActivityController<Tela>, ActivityController<T>> {
        val c = abrir()
        digital.responde = false
        c.pause()
        antes()
        val frente = tela(outra).setup()
        c.stop()
        esperar()
        frente.pause().stop()
        esperar()
        frente.start().resume()
        esperar(3_000)
        esperar(3_000)
        assertTrue(AppLockSession.isLocked)
        return c to frente
    }

    @Test
    fun `sem a tela de bloqueio a outra tela do app se encerra`() {
        assertTrue(semBloqueioCom(Tela::class.java).second.get().isFinishing)
    }

    @Test
    fun `sem a tela de bloqueio a tela de um SDK continua e sem cobertura`() {
        val (c, compra) = semBloqueioCom(androidx.activity.ComponentActivity::class.java)
        assertFalse(compra.get().isFinishing, "encerrar perderia o resultado da compra")
        assertTrue(janelas().none(::ehCobertura), "a cobertura não tem botão: prenderia a pessoa")

        val montado = rascunho
        compra.pause()
        compra.get().finish()
        c.start().resume()
        compra.stop().destroy()
        esperar()
        assertTrue(AppLockSession.isLocked)
        AppLockSession.unlock()
        esperar()
        assertTrue(rascunho != montado, "na volta, a trava estava no lugar do conteúdo")
    }

    @Test
    fun `tela translucida de um SDK - sair e voltar duas vezes nao deixa cobertura sem saida`() {
        val c = abrir()
        digital.responde = false
        c.pause() // só pausa: a tela do portão continua à vista por baixo
        val compra = tela(androidx.activity.ComponentActivity::class.java).setup()
        esperar()
        repeat(2) { volta ->
            compra.pause()
            c.stop()
            compra.stop()
            for (tela in listOf(c.get(), compra.get())) assertEquals(Lifecycle.State.CREATED, tela.lifecycle.currentState, "o app saiu da frente")
            esperar()
            // `start()` as deixaria paradas para o sistema, e a volta seguinte não as pararia.
            c.restart()
            compra.restart().resume()
            esperar(3_000)
            esperar(3_000)
            assertTrue(AppLockSession.isLocked)
            assertFalse(compra.get().isFinishing, "volta ${volta + 1}: encerrar perderia o resultado da compra")
            assertTrue(janelas().none(::ehCobertura), "volta ${volta + 1}: cobertura sem botão prende a pessoa")
        }
    }

    @Test
    fun `a tela do app que estava embaixo da de um SDK se encerra ao reaparecer trancada`() {
        lateinit var video: ActivityController<Tela>
        val (_, compra) = semBloqueioCom(androidx.activity.ComponentActivity::class.java) {
            video = tela(Tela::class.java).setup().pause().stop()
        }
        compra.pause()
        compra.get().finish()
        video.restart()
        assertTrue(video.get().isFinishing)
    }

    @Test
    fun `cobertura que ja saiu da tela nao esconde as outras janelas`() {
        val c = abrir()
        val janela = dialogoComum(c.get())
        digital.responde = false
        c.pause().stop()
        esperar()
        org.robolectric.shadows.ShadowDialog.getLatestDialog().dismiss()
        c.start()
        assertEquals(View.VISIBLE, janela.visibility)
    }

    // ---- a tela de bloqueio em si

    private fun abrirBloqueio(): ActivityController<AppLockActivity> =
        tela(AppLockActivity::class.java).setup().also { esperar() }

    @Test
    fun `a tela de bloqueio fecha quando destranca e a cobertura de saida sai junto`() {
        val c = abrir()
        folha = true
        esperar()
        val antes = janelas().size
        sairEVoltar(c)
        assertEquals(antes + 1, janelas().size, "a cobertura de saída está de pé")
        c.pause().stop()
        val bloqueio = abrirBloqueio()
        assertFalse(bloqueio.get().isFinishing)
        assertTrue(digital.pedidos >= 2, "pede a digital sozinha")

        AppLockSession.unlock()
        esperar()
        assertTrue(bloqueio.get().isFinishing)
        bloqueio.pause()
        c.start().resume()
        bloqueio.stop().destroy()
        esperar()
        assertEquals(antes, janelas().size)
        assertNull(depoisDe(1), "com folga 0, voltar da tela de bloqueio não tranca de novo")
    }

    private fun depoisDe(n: Int): Intent? {
        repeat(n) { aberta() }
        return aberta()
    }

    @Test
    fun `a cobertura de saida fica acima da folha aberta antes`() {
        val c = abrir()
        folha = true
        esperar()
        c.pause().stop()
        esperar()
        assertTrue(ehCobertura(janelas().last()))
    }

    @Test
    fun `voltar na tela de bloqueio nao destranca nem fecha`() {
        val c = abrir()
        sairEVoltar(c)
        c.pause().stop()
        val bloqueio = abrirBloqueio()
        bloqueio.get().onBackPressedDispatcher.onBackPressed()
        esperar()
        assertFalse(bloqueio.get().isFinishing)
        assertTrue(AppLockSession.isLocked)
    }

    @Test
    fun `processo novo - a tela de bloqueio recriada sozinha se fecha`() {
        AppLockWindow.screen = null
        val bloqueio = tela(AppLockActivity::class.java).create()
        assertTrue(bloqueio.get().isFinishing)
    }

    @Test
    fun `girar com folga zero nao tranca`() {
        val c = abrir()
        c.recreate()
        esperar()
        assertFalse(AppLockSession.isLocked)
    }

    @Test
    fun `outra tela do proprio app nao conta como saida e sair dela tranca`() {
        val c = abrir()
        digital.responde = false
        c.pause()
        val video = tela(Tela::class.java).setup()
        c.stop()
        esperar()
        video.pause()
        video.stop() // Home com o vídeo na frente
        video.start().resume()
        esperar()
        assertTrue(AppLockSession.isLocked)
        assertEquals(telaDeBloqueio, aberta()?.component?.className)

        AppLockSession.unlock()
        video.pause()
        c.start().resume()
        video.get().finish()
        video.stop().destroy()
        esperar()
        assertFalse(AppLockSession.isLocked, "voltar do vídeo para a tela de baixo não é voltar ao app")
    }
}
