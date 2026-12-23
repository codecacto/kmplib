package br.com.codecacto.kmplib.familia

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import br.com.codecacto.kmplib.familia.components.FamilySubTopBar
import br.com.codecacto.kmplib.familia.components.FamilyTopBar
import br.com.codecacto.kmplib.familia.theme.FamilyApp
import br.com.codecacto.kmplib.familia.theme.FamilyTheme
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * O nome do app no topo cabe inteiro (2.405.2; antes "Daily Devotio…"). `NATIVE` = o texto é medido com a
 * fonte de verdade, não com a largura fixa do Robolectric antigo.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w320dp-h640dp-mdpi")
class FamilyTopBarScreenTest {

    class Tela : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, letra)) {
                    FamilyTheme(FamilyApp.entries.first(), darkTheme = false) {
                        if (subtela) {
                            FamilySubTopBar(nome, onBack = {})
                        } else {
                            FamilyTopBar(nome, isPremium = false, onPremiumClick = {}, onMenuClick = {})
                        }
                    }
                }
            }
        }
    }

    @BeforeTest
    fun preparar() {
        nome = "Jejuar"
        letra = 1f
        subtela = false
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Tela::class.java))
    }

    private fun naTela(bloco: AndroidComposeUiTest<Tela>.() -> Unit) = runAndroidComposeUiTest(Tela::class.java) { bloco() }

    private fun AndroidComposeUiTest<Tela>.medir(titulo: String, letraDoAparelho: Float): TextLayoutResult {
        runOnUiThread { nome = titulo; letra = letraDoAparelho }
        waitForIdle()
        if (subtela) {
            onNodeWithTag("topo-voltar").assertIsDisplayed().assertHasClickAction()
        } else {
            onNodeWithTag("topo-menu").assertIsDisplayed()
            onNodeWithTag("topo-selo-premium").assertIsDisplayed().assertHasClickAction()
        }
        val medidas = mutableListOf<TextLayoutResult>()
        onNodeWithTag("topo-titulo").fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(medidas)
        return medidas.single().also { assertEquals(titulo, it.layoutInput.text.text) }
    }

    private fun assertInteiro(m: TextLayoutResult) {
        val texto = m.layoutInput.text.text
        val como = "\"$texto\" com ${m.layoutInput.style.fontSize} em ${m.lineCount} linha(s) de ${m.size.width}"
        assertFalse(m.hasVisualOverflow, "não coube: $como")
        assertFalse(m.isLineEllipsized(m.lineCount - 1), "reticências: $como")
        assertTrue(m.lineCount <= 2, como)
        for (linha in 0 until m.lineCount - 1) assertEquals(' ', texto[m.getLineEnd(linha) - 1], "palavra partida: $como")
    }

    @Test
    fun `nome curto fica como antes em uma linha e com a letra cheia`() = naTela {
        val m = medir("Jejuar", 1f)
        assertInteiro(m)
        assertEquals(1, m.lineCount)
        assertEquals(22.1f, m.layoutInput.style.fontSize.value, 0.01f)
        onNodeWithText("Premium").assertIsDisplayed()
    }

    @Test
    fun `os nomes que cortavam cabem em 320`() = naTela {
        assertInteiro(medir("Daily Devotional", 1f))
        assertInteiro(medir("Devocional do Dia", 1f))
    }

    @Test
    fun `todos os nomes da familia cabem em 320 com a letra do aparelho grande`() = naTela {
        for (n in FamilyApp.entries.map { it.displayName } + "Daily Devotional") {
            for (l in listOf(1f, 1.3f, 2f)) assertInteiro(medir(n, l))
        }
    }

    @Test
    fun `com a letra no maximo o selo vira a estrela e volta inteiro quando cabe`() = naTela {
        assertInteiro(medir("Devocional do Dia", 2f))
        onNodeWithText("Premium").assertDoesNotExist()
        onNodeWithContentDescription("Premium").assertIsDisplayed()
        medir("Jejuar", 1f)
        onNodeWithText("Premium").assertIsDisplayed()
    }

    @Test
    fun `subtela com titulo curto fica como antes`() {
        subtela = true
        naTela {
            val m = medir("Configurações", 1f)
            assertInteiro(m)
            assertEquals(1, m.lineCount)
            assertEquals(22.1f, m.layoutInput.style.fontSize.value, 0.01f)
        }
    }

    @Test
    fun `subtela com titulo longo aparece inteira`() {
        subtela = true
        naTela {
            for (l in listOf(1f, 1.3f, 2f)) {
                for (n in listOf("Sobre a tradução da Bíblia", "Configurações de notificação")) assertInteiro(medir(n, l))
            }
        }
    }

    private companion object {
        var subtela by mutableStateOf(false)
        var nome by mutableStateOf("Jejuar")
        var letra by mutableStateOf(1f)
    }
}
