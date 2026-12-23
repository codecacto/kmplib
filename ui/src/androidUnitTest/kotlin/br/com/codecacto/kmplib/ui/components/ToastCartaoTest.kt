package br.com.codecacto.kmplib.ui.components

import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runAndroidComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import br.com.codecacto.kmplib.ui.theme.AppColorPalettes
import br.com.codecacto.kmplib.ui.theme.AppTheme
import br.com.codecacto.kmplib.ui.theme.ColorContrast
import br.com.codecacto.kmplib.platform.automation.TopBarTestTags
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * O toast em cartão com a tela de verdade atrás: opaco, legível nos dois temas e abaixo da seta de voltar (no Torneio
 * de Pênalti, no iPhone, o texto se misturava ao título e à seta). Grava os prints em `ui/build/prints-toast`.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-mdpi")
class ToastCartaoTest {

    class Tela : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            // Sem a barra de título do tema de teste: ela empurrava o conteúdo 56 px (o pixel do print não era o do nó
            // medido) e consumia a área segura antes de chegar ao Compose.
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            super.onCreate(savedInstanceState)
            // Como os apps (Android 15 obriga): sem isto a decoração da janela fica com a barra de status.
            WindowCompat.setDecorFitsSystemWindows(window, false)
            setContent {
                AppTheme(darkTheme = escuro, colorPalette = AppColorPalettes.Green) {
                    Box(Modifier.fillMaxSize().background(fundo ?: MaterialTheme.colorScheme.background).testTag("tela")) {
                        if (fundo == null) {
                            Column {
                                BackTopBar(title = "Copa do Bairro", onBackClick = { voltou++ })
                                repeat(8) { Text("Linha $it do conteúdo da tela", Modifier.padding(16.dp)) }
                            }
                        }
                        ToastHost(aviso, style = ToastStyle.BANNER)
                    }
                }
            }
        }
    }

    @BeforeTest
    fun preparar() {
        escuro = false; fundo = null; voltou = 0; aviso = ToastState()
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Tela::class.java))
    }

    private fun naTela(bloco: AndroidComposeUiTest<Tela>.() -> Unit) = runAndroidComposeUiTest(Tela::class.java) { bloco() }

    private fun AndroidComposeUiTest<Tela>.mostrar(tipo: ToastType, noEscuro: Boolean = false, cor: Color? = null) {
        runOnUiThread {
            escuro = noEscuro
            fundo = cor
            aviso.showToast(ToastData(MENSAGEM, tipo, duration = 3_600_000, title = "Placar"))
        }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<Tela>.barraDeStatus(altura: Int) {
        runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, altura, 0, 0)).build()
            ViewCompat.dispatchApplyWindowInsets(activity!!.findViewById(android.R.id.content), insets)
        }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<Tela>.cartao(): Rect = onNodeWithText(MENSAGEM).fetchSemanticsNode().boundsInRoot

    private fun AndroidComposeUiTest<Tela>.print(): Bitmap {
        lateinit var bitmap: Bitmap
        runOnUiThread {
            val v = activity!!.window.decorView
            bitmap = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(bitmap))
        }
        return bitmap
    }

    @Test
    fun `fica abaixo da seta de voltar e ela responde com o aviso na tela`() = naTela {
        for (tipo in ToastType.entries) {
            mostrar(tipo)
            val seta = onNodeWithTag(TopBarTestTags.VOLTAR).fetchSemanticsNode().boundsInRoot
            assertTrue(cartao().top >= seta.bottom, "$tipo: cartão em ${cartao().top}, seta até ${seta.bottom}")
        }
        onNodeWithTag(TopBarTestTags.VOLTAR).performClick()
        assertEquals(1, runOnUiThread { voltou })
    }

    @Test
    fun `respeita a area segura junto com a barra`() = naTela {
        mostrar(ToastType.SUCCESS)
        barraDeStatus(0)
        val antes = cartao().top
        barraDeStatus(59)
        val seta = onNodeWithTag(TopBarTestTags.VOLTAR).fetchSemanticsNode().boundsInRoot
        assertEquals(antes + 59f, cartao().top, 1f)
        assertTrue(cartao().top >= seta.bottom, "cartão em ${cartao().top}, seta até ${seta.bottom}")
    }

    @Test
    fun `nada do que esta atras aparece dentro do cartao nos dois temas`() = naTela {
        for (noEscuro in listOf(false, true)) for (tipo in ToastType.entries) {
            mostrar(tipo, noEscuro, Color.Red)
            val a = print()
            val r = cartao()
            mostrar(tipo, noEscuro, Color.Blue)
            val b = print()
            // Miolo do cartão, sem a borda arredondada.
            for (y in r.top.toInt() + 8 until r.bottom.toInt() - 8) for (x in 24 until 336) {
                assertEquals(a.getPixel(x, y), b.getPixel(x, y), "$tipo escuro=$noEscuro vaza o fundo em $x,$y")
            }
            assertTrue(a.getPixel(4, r.top.toInt()) != b.getPixel(4, r.top.toInt()), "o fundo de prova não mudou")
        }
    }

    @Test
    fun `titulo e mensagem legiveis em toda paleta da lib e com superficie translucida`() = naTela {
        val superficies = listOf(Color.White, Color(0xFFFFFDF5), Color(0xFF141414), Color.Black, Color(0x80FFFFFF))
        val tons = listOf(0xFF10B981, 0xFFF59E0B, 0xFF3B82F6, 0xFFDC2626, 0xFFEAB308, 0xFFFFFFFF, 0xFF000000).map { Color(it) }
        for (s in superficies) for (cor in tons) for (tom in StatusTone.entries) for (cinza in listOf(Color(0xFF9CA3AF), Color(0xFF49454F))) {
            val c = floatingBannerColors(tom, cor, s, Color(0xFFF5F5F5), cinza)
            assertEquals(1f, c.container.alpha)
            for (texto in listOf(c.accent, c.message)) {
                val razao = ColorContrast.contrastRatio(texto, c.container)
                assertTrue(razao >= ColorContrast.AA_TEXT, "$tom $cor sobre $s: $razao")
            }
        }
    }

    @Test
    fun `distancia informada pelo app continua valendo e a pilula nao muda`() {
        assertEquals(16.dp, toastTopPadding(Dp.Unspecified, ToastStyle.PILL, true))
        assertEquals(72.dp, toastTopPadding(Dp.Unspecified, ToastStyle.BANNER, true))
        assertEquals(16.dp, toastTopPadding(Dp.Unspecified, ToastStyle.BANNER, false))
        for (estilo in ToastStyle.entries) assertEquals(4.dp, toastTopPadding(4.dp, estilo, true))
    }

    @Test
    fun `prints nos dois temas`() = naTela {
        val pasta = File("build/prints-toast").apply { mkdirs() }
        for (noEscuro in listOf(false, true)) for (tipo in ToastType.entries) {
            mostrar(tipo, noEscuro)
            val arquivo = File(pasta, "${tipo.name.lowercase()}-${if (noEscuro) "escuro" else "claro"}.png")
            arquivo.outputStream().use { print().compress(Bitmap.CompressFormat.PNG, 100, it) }
            assertTrue(arquivo.length() > 0)
        }
    }

    private companion object {
        const val MENSAGEM = "Resultado salvo. A próxima partida já aparece na tabela do torneio."
        var escuro by mutableStateOf(false)
        var fundo by mutableStateOf<Color?>(null)
        var aviso by mutableStateOf(ToastState())
        var voltou = 0
    }
}
