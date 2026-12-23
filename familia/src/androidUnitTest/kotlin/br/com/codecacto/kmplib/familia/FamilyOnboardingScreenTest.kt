package br.com.codecacto.kmplib.familia

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runAndroidComposeUiTest
import br.com.codecacto.kmplib.familia.screens.FamilyOnboarding
import br.com.codecacto.kmplib.familia.screens.FamilyOnboardingReminder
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
 * As boas-vindas na tela, com toque (2.405.1): da 2.403.0 à 2.405.0 o "Continuar" fechava o app
 * (`ArrayIndexOutOfBoundsException` em `LayoutNode.insertAt`) em todo app com lembrete.
 * Tela baixa de propósito: o miolo rola, e a 2ª página tem de começar no topo.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w320dp-h470dp")
class FamilyOnboardingScreenTest {

    class Tela : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                FamilyTheme(FamilyApp.entries.first(), darkTheme = false) {
                    FamilyOnboarding(
                        promise = "Um versículo por dia para começar bem a manhã",
                        bullets = listOf("Texto do dia", "Oração curta", "Compartilhar", "Último item"),
                        reminder = lembrete,
                        onFinished = { terminou += it },
                        firstPageNote = nota,
                    )
                }
            }
        }
    }

    @BeforeTest
    fun preparar() {
        lembrete = FamilyOnboardingReminder("Quer um lembrete?", "Todo dia, às sete da manhã.")
        nota = null
        terminou.clear()
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Tela::class.java))
    }

    private fun naTela(bloco: AndroidComposeUiTest<Tela>.() -> Unit) = runAndroidComposeUiTest(Tela::class.java) { bloco() }

    private fun AndroidComposeUiTest<Tela>.tocar(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    private fun AndroidComposeUiTest<Tela>.voltar() {
        runOnUiThread { activity!!.onBackPressedDispatcher.onBackPressed() }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<Tela>.girar() {
        runOnUiThread { activity!!.recreate() }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<Tela>.rolagem(): Float =
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    @Test
    fun `com lembrete o continuar abre a segunda pagina e permitir termina`() = naTela {
        tocar("boas-vindas-continuar")
        onNodeWithText("Quer um lembrete?").assertExists()
        onNodeWithTag("boas-vindas-continuar").assertDoesNotExist()
        tocar("boas-vindas-permitir")
        assertEquals(listOf(true), terminou)
    }

    @Test
    fun `agora nao termina sem pedir notificacao`() = naTela {
        tocar("boas-vindas-continuar")
        tocar("boas-vindas-agora-nao")
        assertEquals(listOf(false), terminou)
    }

    @Test
    fun `sem lembrete o continuar termina direto`() {
        lembrete = null
        naTela {
            tocar("boas-vindas-continuar")
            assertEquals(listOf(false), terminou)
            onNodeWithTag("boas-vindas-agora-nao").assertDoesNotExist()
        }
    }

    @Test
    fun `ida e volta varias vezes com a nota na primeira pagina`() {
        nota = "Não substitui orientação médica."
        naTela {
            repeat(3) {
                onNodeWithTag("boas-vindas-nota").assertExists()
                tocar("boas-vindas-continuar")
                onNodeWithTag("boas-vindas-nota").assertDoesNotExist()
                onNodeWithTag("boas-vindas-agora-nao").assertExists()
                voltar()
            }
            onNodeWithTag("boas-vindas-continuar").assertExists()
            assertEquals(emptyList(), terminou)
        }
    }

    @Test
    fun `girar mantem a pagina e a tela segue respondendo`() = naTela {
        girar()
        tocar("boas-vindas-continuar")
        girar()
        onNodeWithText("Quer um lembrete?").assertExists()
        voltar()
        onNodeWithTag("boas-vindas-continuar").assertExists()
        tocar("boas-vindas-continuar")
        tocar("boas-vindas-agora-nao")
        assertEquals(listOf(false), terminou)
    }

    @Test
    fun `a segunda pagina comeca no topo mesmo com a primeira rolada ate o fim`() = naTela {
        onNodeWithText("Último item").performScrollTo()
        waitForIdle()
        check(rolagem() > 0f) { "a primeira página precisa rolar para o teste valer" }
        tocar("boas-vindas-continuar")
        assertEquals(0f, rolagem())
    }

    private companion object {
        var lembrete: FamilyOnboardingReminder? = null
        var nota: String? = null
        val terminou = mutableListOf<Boolean>()
    }
}
