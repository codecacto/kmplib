package br.com.codecacto.kmplib.ui.security

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import br.com.codecacto.kmplib.platform.BiometricAuth
import br.com.codecacto.kmplib.platform.BiometricType
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AppLockGateTest {

    private class Digital : BiometricAuth {
        var pedidos = 0
        var responde = false
        override fun isAvailable() = true
        override fun getBiometricType() = BiometricType.FINGERPRINT
        override fun authenticate(
            title: String, subtitle: String, onSuccess: () -> Unit, onError: (String) -> Unit, onCancel: () -> Unit,
        ) {
            pedidos++
            if (responde) onSuccess() else onCancel()
        }
    }

    @BeforeTest
    fun trancado() = AppLockSession.lock()

    @Test
    fun `quem cancelou a digital destranca pelo botao`() = runComposeUiTest {
        val digital = Digital()
        setContent {
            MaterialTheme {
                AppLockGate(enabled = true, biometric = digital, texts = AppLockTexts(unlockButton = "Desbloquear")) { Text("diário") }
            }
        }
        waitForIdle()
        assertEquals(1, digital.pedidos)
        digital.responde = true
        onNodeWithText("Desbloquear").performClick()
        waitForIdle()
        assertEquals(2, digital.pedidos)
        onNodeWithText("diário").assertIsDisplayed()
    }

    @Test
    fun `trancado o conteudo nao aparece nem para o leitor de tela`() = runComposeUiTest {
        setContent {
            MaterialTheme { AppLockGate(enabled = true, biometric = Digital()) { Text("diário") } }
        }
        waitForIdle()
        onNodeWithText("diário").assertDoesNotExist()
    }
}
