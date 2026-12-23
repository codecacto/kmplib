package br.com.codecacto.kmplib.familia

import android.content.ComponentName
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import br.com.codecacto.kmplib.familia.components.FamilyScaffold
import br.com.codecacto.kmplib.familia.components.FamilySearchField
import br.com.codecacto.kmplib.familia.components.FamilyTextField
import br.com.codecacto.kmplib.familia.components.FamilyToastState
import br.com.codecacto.kmplib.familia.theme.FamilyApp
import br.com.codecacto.kmplib.familia.theme.FamilyTheme
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Os campos da família e o aviso com o teclado aberto (2.405.2). A queda do iPhone em si não aparece no
 * Android: quem a barra é a tarefa `verificarAssinaturasIos`, sobre o klib. Aqui fica provado que a troca da
 * lambda pelo objeto não mudou o campo. Densidade 1: 1 px = 1 dp.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-mdpi")
class FamilyTextFieldScreenTest {

    class Tela : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                FamilyTheme(FamilyApp.entries.first(), darkTheme = false) {
                    FamilyScaffold(modifier = if (telaDescontaOTeclado) Modifier.imePadding() else Modifier, showBanner = false, toastState = aviso, tabs = if (comAbas) { { Spacer(Modifier.height(ABAS.dp)) } } else null) {
                        Column {
                            FamilyTextField(texto, { texto = it }, placeholder = "Escreva sua resposta", minLines = 3, testTag = "campo")
                            FamilySearchField(busca, { busca = it }, placeholder = "Buscar")
                        }
                    }
                }
            }
        }
    }

    @BeforeTest
    fun preparar() {
        texto = ""
        busca = ""
        telaDescontaOTeclado = false
        comAbas = false
        aviso = FamilyToastState()
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Tela::class.java))
    }

    private fun naTela(bloco: AndroidComposeUiTest<Tela>.() -> Unit) = runAndroidComposeUiTest(Tela::class.java) { bloco() }

    private fun AndroidComposeUiTest<Tela>.teclado(altura: Int) {
        runOnUiThread {
            val raiz = activity!!.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, altura))
                .setVisible(WindowInsetsCompat.Type.ime(), altura > 0).build()
            ViewCompat.dispatchApplyWindowInsets(raiz, insets)
        }
        waitForIdle()
    }

    /**
     * Distância entre a base do cartão do aviso e a base da tela. A raiz é menor que a janela (a barra de
     * título da Activity de teste), e a marca `aviso` fica dentro do respiro do cartão.
     */
    private fun AndroidComposeUiTest<Tela>.folgaDoAviso(): Float {
        mainClock.autoAdvance = false
        runOnUiThread { aviso.show("Anotação guardada") }
        mainClock.advanceTimeBy(600)
        val base = onNodeWithTag("aviso").assertIsDisplayed().getUnclippedBoundsInRoot().bottom
        val folga = onRoot().getUnclippedBoundsInRoot().bottom.value - base.value - RESPIRO_DO_CARTAO
        mainClock.autoAdvance = true
        return folga
    }

    @Test
    fun `o campo mostra a dica vazio e o texto digitado chega ao app`() = naTela {
        onNodeWithText("Escreva sua resposta").assertIsDisplayed()
        onNodeWithTag("campo").performTextInput("Gratidão")
        waitForIdle()
        assertEquals("Gratidão", texto)
        onNodeWithText("Escreva sua resposta").assertDoesNotExist()
    }

    @Test
    fun `a busca mostra a dica vazia e o termo digitado chega ao app`() = naTela {
        onNodeWithText("Buscar").assertIsDisplayed()
        onNodeWithTag("busca-campo").performTextInput("salmo")
        waitForIdle()
        assertEquals("salmo", busca)
        onNodeWithText("Buscar").assertDoesNotExist()
    }

    @Test
    fun `sem teclado o aviso fica 14 acima do rodape`() = naTela {
        assertEquals(14f, folgaDoAviso(), 1f)
    }

    @Test
    fun `com o teclado aberto o aviso fica logo acima dele`() = naTela {
        teclado(280)
        assertEquals(280f + 14f, folgaDoAviso(), 1f)
    }

    @Test
    fun `com abas o aviso fica acima delas`() {
        comAbas = true
        naTela { assertEquals(ABAS + 14f, folgaDoAviso(), 1f) }
    }

    @Test
    fun `com abas e teclado o aviso sobe so o que falta`() {
        comAbas = true
        naTela {
            teclado(280)
            assertEquals(280f + 14f, folgaDoAviso(), 1f)
        }
    }

    @Test
    fun `tela que ja desconta o teclado nao empurra o aviso duas vezes`() {
        telaDescontaOTeclado = true
        naTela {
            teclado(280)
            assertEquals(280f + 14f, folgaDoAviso(), 1f)
        }
    }

    private companion object {
        const val RESPIRO_DO_CARTAO = 14f
        const val ABAS = 78
        var comAbas = false
        var texto by mutableStateOf("")
        var busca by mutableStateOf("")
        var telaDescontaOTeclado = false
        var aviso = FamilyToastState()
    }
}
