package br.com.codecacto.kmplib

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.view.WindowCompat
import br.com.codecacto.kmplib.help.HelpTestTags
import br.com.codecacto.kmplib.platform.automation.TopBarTestTags
import br.com.codecacto.kmplib.ui.theme.AppColorPalette
import br.com.codecacto.kmplib.ui.theme.AppTheme
import br.com.codecacto.kmplib.ui.theme.AppTopBarColors
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** `AppTheme(topBarColors)` pinta o topo de toda tela da lib. Prints em `library/build/prints-topo/tema`. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "pt-rBR-w360dp-h640dp-mdpi")
class TopoDoTemaTest {

    @BeforeTest
    fun preparar() = prepararTelas()

    private fun tema(escuro: Boolean, cores: AppTopBarColors?): @Composable (@Composable () -> Unit) -> Unit = { tela ->
        AppTheme(darkTheme = escuro, colorPalette = PALETA, topBarColors = cores) { tela() }
    }

    private fun AndroidComposeUiTest<TelaDeProva>.abrir(nome: String, escuro: Boolean, cores: AppTopBarColors?) {
        runOnUiThread { TelaDeProva.tema = tema(escuro, cores); TelaDeProva.nome = nome }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<TelaDeProva>.relogioEscuro(): Boolean = runOnUiThread {
        val w = activity!!.window
        WindowCompat.getInsetsController(w, w.decorView).isAppearanceLightStatusBars
    }

    private fun Bitmap.tem(cor: Color, r: Rect): Boolean =
        (r.top.toInt() until r.bottom.toInt()).any { y -> (r.left.toInt() until r.right.toInt()).any { x -> getPixel(x, y) == cor.toArgb() } }

    @Test
    fun `fundo, titulo e seta do tema em todas as telas, e o relogio claro`() = naTelaDeProva {
        for (escuro in listOf(false, true)) for (nome in TELAS.keys - "barra-com-cor-propria") {
            abrir(nome, escuro, CORES)
            val b = print("tema/$nome-${if (escuro) "escuro" else "claro"}")
            assertEquals(MARINHO.toArgb(), b.getPixel(2, 2), "$nome escuro=$escuro: fundo")
            val seta = onNodeWithTag(TopBarTestTags.VOLTAR).fetchSemanticsNode().boundsInRoot
            assertTrue(b.tem(ICONES, seta), "$nome escuro=$escuro: seta")
            val titulo = Rect(seta.right, seta.top, 340f, seta.bottom)
            assertTrue(b.tem(TITULO, titulo), "$nome escuro=$escuro: título")
            assertEquals(false, relogioEscuro(), "$nome escuro=$escuro: relógio")
        }
    }

    @Test
    fun `a cor passada na chamada vence a do tema e o texto continua legivel`() = naTelaDeProva {
        abrir("barra-com-cor-propria", false, CORES)
        val b = print("tema/barra-com-cor-propria")
        assertEquals(Color(0xFFFFE0B2).toArgb(), b.getPixel(2, 2))
        val barra = Rect(0f, 0f, 360f, 60f)
        assertTrue(!b.tem(TITULO, barra) && !b.tem(ICONES, barra), "barra clara com o texto claro do tema")
        assertEquals(true, relogioEscuro())
    }

    @Test
    fun `sair da tela ou tirar a cor devolve o relogio do tema`() = naTelaDeProva {
        abrir("sobre", false, null)
        assertEquals(true, relogioEscuro())
        abrir("sobre", false, CORES)
        assertEquals(false, relogioEscuro())
        abrir("sobre", false, null)
        assertEquals(true, relogioEscuro())
    }

    @Test
    fun `texto digitado na busca aparece sobre o fundo`() = naTelaDeProva {
        abrir("busca", false, CORES)
        onNodeWithTag(TopBarTestTags.BUSCAR).performClick()
        onNodeWithTag(TopBarTestTags.BUSCA_CAMPO).performTextInput("Mariana")
        waitForIdle()
        val campo = onNodeWithTag(TopBarTestTags.BUSCA_CAMPO).fetchSemanticsNode().boundsInRoot
        assertTrue(print("tema/busca-digitada").tem(TITULO, campo.copy(right = campo.left + 120f)))
    }

    @Test
    fun `Nova conversa da Ajuda usa a cor dos icones do topo`() = naTelaDeProva {
        abrir("ajuda", false, CORES)
        onNodeWithTag(HelpTestTags.QUESTION_INPUT).performTextInput("Como emito?")
        onNodeWithTag(HelpTestTags.ASK_BUTTON).performClick()
        waitForIdle()
        val botao = onNodeWithTag(HelpTestTags.NEW_CONVERSATION_BUTTON).fetchSemanticsNode().boundsInRoot
        assertTrue(print("tema/ajuda-conversa").tem(ICONES, botao))
    }

    @Test
    fun `titulo e icones saem legiveis quando so o fundo e informado`() {
        assertEquals(Color.White, AppTopBarColors(MARINHO).title)
        assertEquals(Color.White, AppTopBarColors(MARINHO).icons)
        assertTrue(AppTopBarColors(Color(0xFFFFE0B2)).title != Color.White)
        assertEquals(TITULO, AppTopBarColors(MARINHO, title = TITULO).icons)
    }

    private companion object {
        val MARINHO = Color(0xFF0F1B33)
        val TITULO = Color(0xFFFFFF00)
        val ICONES = Color(0xFF00FFFF)
        val CORES = AppTopBarColors(MARINHO, TITULO, ICONES)
        val PALETA = AppColorPalette(primary = MARINHO)
    }
}
