package br.com.codecacto.kmplib.ui.security

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.codecacto.kmplib.platform.BiometricAuth
import br.com.codecacto.kmplib.platform.BiometricType
import br.com.codecacto.kmplib.platform.DeviceLockState
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** As decisões do portão com a janela da cobertura no lugar de um dublê (o que é comum às plataformas). */
@OptIn(ExperimentalTestApi::class)
class AppLockGateShieldTest {

    /** O sistema que recusa abrir o diálogo e não avisa ninguém. */
    private class Mudo : BiometricAuth {
        var pedidos = 0
        override fun isAvailable() = true
        override fun getBiometricType() = BiometricType.FINGERPRINT
        override fun deviceLockState() = DeviceLockState.SECURED
        override fun authenticate(
            title: String, subtitle: String, onSuccess: () -> Unit, onError: (String) -> Unit, onCancel: () -> Unit,
        ) { pedidos++ }
    }

    private class Digital(var trava: DeviceLockState = DeviceLockState.SECURED, var responde: Boolean = true) : BiometricAuth {
        var pedidos = 0
        override fun isAvailable() = false
        override fun getBiometricType() = BiometricType.NONE
        override fun deviceLockState() = trava
        override fun authenticate(
            title: String, subtitle: String, onSuccess: () -> Unit, onError: (String) -> Unit, onCancel: () -> Unit,
        ) {
            pedidos++
            if (responde) onSuccess() else onError("não deu")
        }
    }

    private class Janela(var abre: Boolean = true) : AppLockShield {
        val passos = mutableListOf<String>()
        override var isLeavingApp = true
        override fun arm() { passos += "arma" }
        override fun lock(screen: AppLockScreen): Boolean { passos += "tranca"; return abre }
        override fun clear() { if (passos.lastOrNull() != "tira") passos += "tira" }
    }

    private class Tela : LifecycleOwner {
        override val lifecycle = LifecycleRegistry.createUnsafe(this)
        fun sair() { lifecycle.currentState = Lifecycle.State.CREATED }
        fun pausar() { lifecycle.currentState = Lifecycle.State.STARTED }
        fun voltar() { lifecycle.currentState = Lifecycle.State.RESUMED }
        init { voltar() }
    }

    private val digital = Digital()
    private val janela = Janela()
    private val tela = Tela()
    private var montagens = 0

    @BeforeTest
    fun trancado() = AppLockSession.lock()

    private fun ComposeUiTest.montar(folga: Long = 0L, enabled: Boolean = true) {
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppLockShieldOverride provides janela, LocalLifecycleOwner provides tela) {
                    AppLockGate(enabled = enabled, biometric = digital, graceMillis = folga) {
                        val vez = remember { ++montagens }
                        var texto by remember { mutableStateOf("rascunho") }
                        Column { Text(texto); Text("montagem $vez") }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.sairEVoltar() {
        tela.sair(); waitForIdle(); tela.voltar(); waitForIdle()
    }

    @Test
    fun `trancado com janela propria o app continua montado e o texto fica`() = runComposeUiTest {
        montar()
        assertFalse(AppLockSession.isLocked)
        sairEVoltar()
        assertTrue(AppLockSession.isLocked)
        assertEquals(listOf("arma", "tranca"), janela.passos.takeLast(2))
        assertEquals(1, montagens)
        AppLockSession.unlock(); waitForIdle()
        assertEquals("tira", janela.passos.last())
        onNodeWithText("montagem 1").assertIsDisplayed()
    }

    @Test
    fun `se a janela nao abrir o conteudo sai da tela`() = runComposeUiTest {
        montar()
        digital.responde = false
        janela.abre = false
        sairEVoltar()
        onNodeWithText("rascunho").assertDoesNotExist()
        assertEquals("tira", janela.passos.last())
    }

    @Test
    fun `nao saber se ha trava nao destranca`() = runComposeUiTest {
        digital.trava = DeviceLockState.UNKNOWN
        digital.responde = false
        montar()
        assertTrue(AppLockSession.isLocked)
        assertEquals(0, montagens)
    }

    @Test
    fun `aparelho sem trava abre sozinho sem perguntar`() = runComposeUiTest {
        digital.trava = DeviceLockState.NOT_SECURED
        montar()
        sairEVoltar()
        assertFalse(AppLockSession.isLocked)
        assertEquals(0, digital.pedidos)
        assertFalse("tranca" in janela.passos)
    }

    @Test
    fun `dentro da folga a cobertura de saida sai e nada tranca`() = runComposeUiTest {
        montar(folga = 60_000L)
        sairEVoltar()
        assertFalse(AppLockSession.isLocked)
        assertEquals(listOf("arma", "tira"), janela.passos.takeLast(2))
    }

    @Test
    fun `giro da tela e outra tela do app nao trancam com folga zero`() = runComposeUiTest {
        montar()
        janela.isLeavingApp = false
        sairEVoltar()
        assertFalse(AppLockSession.isLocked)
    }

    @Test
    fun `destrancar com folga zero nao tranca de novo na volta da tela de bloqueio`() = runComposeUiTest {
        montar()
        sairEVoltar()
        tela.sair(); waitForIdle() // Android: a tela de bloqueio cobriu e parou a do app
        AppLockSession.unlock()
        tela.voltar(); waitForIdle()
        assertFalse(AppLockSession.isLocked)
        assertEquals("tira", janela.passos.last())
    }

    @Test
    fun `autenticador que nao responde nao prende o botao depois de voltar a frente`() = runComposeUiTest {
        val mudo = Mudo()
        setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalAppLockShieldOverride provides janela, LocalLifecycleOwner provides tela) {
                    AppLockGate(enabled = true, biometric = mudo, texts = AppLockTexts()) { Text("app") }
                }
            }
        }
        waitForIdle()
        onNodeWithText("Desbloquear").performClick(); waitForIdle()
        assertEquals(1, mudo.pedidos, "com o diálogo aberto não se abre outro")
        tela.pausar(); tela.voltar(); waitForIdle()
        onNodeWithText("Desbloquear").performClick(); waitForIdle()
        assertEquals(2, mudo.pedidos)
    }

    @Test
    fun `desligado nao tranca nem cobre`() = runComposeUiTest {
        montar(enabled = false)
        sairEVoltar()
        assertFalse(AppLockSession.isLocked)
        assertFalse("arma" in janela.passos || "tranca" in janela.passos)
    }
}
