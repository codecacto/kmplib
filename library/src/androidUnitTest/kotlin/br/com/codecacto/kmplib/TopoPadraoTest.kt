package br.com.codecacto.kmplib

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import br.com.codecacto.kmplib.ui.theme.AppTheme
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** Sem cor definida no tema, o topo é o de sempre. Os prints saem em `library/build/prints-topo/padrao`. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "pt-rBR-w360dp-h640dp-mdpi")
class TopoPadraoTest {

    @BeforeTest
    fun preparar() = prepararTelas()

    @Test
    fun `prints das telas sem cor no tema`() = naTelaDeProva {
        for (escuro in listOf(false, true)) {
            var superficie = Color.Unspecified
            runOnUiThread {
                TelaDeProva.tema = { tela ->
                    AppTheme(darkTheme = escuro) {
                        superficie = androidx.compose.material3.MaterialTheme.colorScheme.surface
                        tela()
                    }
                }
            }
            for (nome in TELAS.keys) {
                runOnUiThread { TelaDeProva.nome = nome }
                waitForIdle()
                val b = print("padrao/$nome-${if (escuro) "escuro" else "claro"}")
                if (nome in listOf("sobre", "ajuda", "biblioteca", "licencas", "desenvolvido-por", "premium", "busca")) {
                    assertEquals(superficie.toArgb(), b.getPixel(2, 2), nome)
                }
            }
        }
    }
}
