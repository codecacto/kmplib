package br.com.codecacto.kmplib

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.core.view.WindowCompat
import br.com.codecacto.kmplib.ui.screens.developer.ContactScreen
import br.com.codecacto.kmplib.core.initKmpLibCore
import br.com.codecacto.kmplib.ui.screens.developer.DeveloperScreen
import br.com.codecacto.kmplib.ui.screens.feedback.FeedbackScreen
import br.com.codecacto.kmplib.help.HelpConfig
import br.com.codecacto.kmplib.help.HelpLibraryScreen
import br.com.codecacto.kmplib.help.HelpScreen
import br.com.codecacto.kmplib.licenses.OpenSourceLicensesScreen
import br.com.codecacto.kmplib.ui.screens.paywall.PaywallScreen
import br.com.codecacto.kmplib.ui.screens.paywall.PaywallState
import br.com.codecacto.kmplib.platform.initKmpLibPlatform
import br.com.codecacto.kmplib.ui.components.BackTopBar
import br.com.codecacto.kmplib.ui.components.SearchTopBar
import br.com.codecacto.kmplib.ui.components.NavigationType
import br.com.codecacto.kmplib.ui.components.rememberSearchTopBarState
import br.com.codecacto.kmplib.ui.screens.about.AboutScreen
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.File

/** Porta fechada: a Ajuda não pode falar com o servidor de verdade no teste. */
private val AJUDA = HelpConfig(projectSlug = "prova", appsApiBaseUrl = "http://127.0.0.1:1", language = "pt-BR")

/** As telas da lib com barra do topo, montadas como o app monta. */
internal val TELAS: Map<String, @Composable () -> Unit> = linkedMapOf(
    "sobre" to { AboutScreen({}, "https://exemplo.test/t", "https://exemplo.test/p", {}) },
    "feedback" to { FeedbackScreen(onBack = {}) },
    "ajuda" to { HelpScreen(AJUDA, {}, {}, {}) },
    "biblioteca" to { HelpLibraryScreen(AJUDA, {}) },
    "licencas" to { OpenSourceLicensesScreen({}, { "" }) },
    "desenvolvido-por" to { DeveloperScreen({}) },
    "contato" to { ContactScreen({}) },
    "premium" to { PaywallScreen(PaywallState(), {}) },
    "busca" to { SearchTopBar("Clientes", rememberSearchTopBarState(), {}, navigationType = NavigationType.BACK) },
    "barra-com-cor-propria" to { BackTopBar("Clientes", {}, backgroundColor = Color(0xFFFFE0B2)) },
)

/** A Activity das provas: edge-to-edge como os apps, com o tema que o teste escolher. */
class TelaDeProva : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        setContent { key(nome) { tema { TELAS.getValue(nome)() } } }
    }

    internal companion object {
        var nome by mutableStateOf("sobre")
        var tema by mutableStateOf<@Composable (@Composable () -> Unit) -> Unit>({ it() })
    }
}

internal fun prepararTelas() {
    val app = RuntimeEnvironment.getApplication()
    initKmpLibCore(app)
    initKmpLibPlatform(app)
    shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, TelaDeProva::class.java))
}

@OptIn(ExperimentalTestApi::class)
internal fun naTelaDeProva(bloco: AndroidComposeUiTest<TelaDeProva>.() -> Unit) =
    runAndroidComposeUiTest(TelaDeProva::class.java) { bloco() }

@OptIn(ExperimentalTestApi::class)
internal fun AndroidComposeUiTest<TelaDeProva>.print(arquivo: String): Bitmap {
    lateinit var bitmap: Bitmap
    runOnUiThread {
        val v = activity!!.window.decorView
        bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        v.draw(Canvas(bitmap))
    }
    File("build/prints-topo/$arquivo.png").apply { parentFile.mkdirs() }
        .outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return bitmap
}
