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
import br.com.codecacto.kmplib.core.initKmpLibCore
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
import java.util.Locale
import kotlin.test.AfterTest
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

    private val idiomaDoProcesso = Locale.getDefault()

    @AfterTest
    fun restaurar() = Locale.setDefault(idiomaDoProcesso)

    @BeforeTest
    fun preparar() {
        reembolso = null
        val app = RuntimeEnvironment.getApplication()
        // O UrlLauncher lê o contexto do módulo core; sem ele o toque só registra a falha no log.
        initKmpLibCore(app)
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
            "pt-BR" to "Política de reembolso", "pt-PT" to "Política de reembolso",
            "en-US" to "Refund policy", "es-ES" to "Política de reembolso",
        )
        for ((idioma, rotulo) in rotulos) {
            // O compose-resources escolhe a pasta pelo idioma do processo, que setQualifiers não troca.
            Locale.setDefault(Locale.forLanguageTag(idioma))
            naTela { onNodeWithTag(AboutTestTags.BTN_REEMBOLSO).assertTextContains(rotulo) }
        }
    }

    private companion object {
        const val URL = "https://exemplo.test/reembolso"
        var reembolso: String? = null
    }
}
