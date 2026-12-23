package br.com.codecacto.kmplib.familia

import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runAndroidComposeUiTest
import br.com.codecacto.kmplib.familia.screens.FamilyAboutScreen
import br.com.codecacto.kmplib.familia.theme.FamilyApp
import br.com.codecacto.kmplib.familia.theme.FamilyTheme
import br.com.codecacto.kmplib.platform.initKmpLibPlatform
import br.com.codecacto.kmplib.ui.screens.about.AboutTestTags
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** "Política de reembolso" no Sobre da família: opcional, entre a Privacidade e o "Desenvolvido por". */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-rBR-w360dp-h640dp")
class FamilyAboutScreenTest {

    class Tela : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent {
                FamilyTheme(FamilyApp.entries.first(), darkTheme = false) {
                    val r = reembolso
                    if (r == null) {
                        FamilyAboutScreen({}, "https://exemplo.test/termos", "https://exemplo.test/privacidade", {}, onAboutTranslation = {})
                    } else {
                        FamilyAboutScreen(
                            {}, "https://exemplo.test/termos", "https://exemplo.test/privacidade", {},
                            onAboutTranslation = {}, refundPolicyUrl = r,
                        )
                    }
                }
            }
        }
    }

    @BeforeTest
    fun preparar() {
        reembolso = null
        val app = RuntimeEnvironment.getApplication()
        initKmpLibPlatform(app)
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Tela::class.java))
    }

    private fun naTela(bloco: AndroidComposeUiTest<Tela>.() -> Unit) = runAndroidComposeUiTest(Tela::class.java) { bloco() }

    private fun AndroidComposeUiTest<Tela>.ordem(vararg tags: String): List<String> =
        tags.toList().sortedBy { onNodeWithTag(it).fetchSemanticsNode().positionInRoot.y }

    @Test
    fun `sem o endereco ou em branco a tela fica como antes`() {
        for (valor in listOf(null, "", " ")) {
            reembolso = valor
            naTela {
                onNodeWithTag(AboutTestTags.BTN_REEMBOLSO).assertDoesNotExist()
                val linhas = arrayOf(AboutTestTags.BTN_TERMOS, AboutTestTags.BTN_PRIVACIDADE, AboutTestTags.BTN_DESENVOLVIDO_POR, "sobre-btn-traducao")
                assertEquals(linhas.toList(), ordem(*linhas.reversedArray()))
            }
        }
    }

    @Test
    fun `com o endereco o item vem depois da privacidade e antes do desenvolvido por`() {
        reembolso = URL
        naTela {
            val linhas = arrayOf(
                AboutTestTags.BTN_TERMOS, AboutTestTags.BTN_PRIVACIDADE, AboutTestTags.BTN_REEMBOLSO,
                AboutTestTags.BTN_DESENVOLVIDO_POR, "sobre-btn-traducao",
            )
            assertEquals(linhas.toList(), ordem(*linhas.reversedArray()))
        }
    }

    @Test
    fun `o toque abre o endereco informado`() {
        reembolso = URL
        naTela {
            onNodeWithTag(AboutTestTags.BTN_REEMBOLSO).performScrollTo().performClick()
            waitForIdle()
            val aberto = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
            assertEquals(Intent.ACTION_VIEW, aberto?.action)
            assertEquals(URL, aberto?.dataString)
        }
    }

    @Test
    fun `o rotulo sai nos quatro idiomas`() {
        reembolso = URL
        val rotulos = mapOf(
            "pt-rBR" to "Política de reembolso", "pt-rPT" to "Política de reembolso",
            "en-rUS" to "Refund policy", "es-rES" to "Política de reembolso",
        )
        for ((idioma, rotulo) in rotulos) {
            RuntimeEnvironment.setQualifiers("$idioma-w360dp-h640dp")
            naTela { onNodeWithTag(AboutTestTags.BTN_REEMBOLSO).assertTextContains(rotulo) }
        }
    }

    private companion object {
        const val URL = "https://exemplo.test/reembolso"
        var reembolso: String? = null
    }
}
