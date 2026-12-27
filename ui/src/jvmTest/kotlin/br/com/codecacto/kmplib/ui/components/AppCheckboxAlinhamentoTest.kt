package br.com.codecacto.kmplib.ui.components

import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/** O centro da caixa fica no centro da PRIMEIRA linha do rótulo: uma linha, várias linhas e letra ampliada. */
@OptIn(ExperimentalTestApi::class)
class AppCheckboxAlinhamentoTest {
    private fun conferir(rotulo: String, escalaDaLetra: Float) = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, escalaDaLetra)) {
                MaterialTheme { AppCheckbox(checked = true, onCheckedChange = {}, label = rotulo, modifier = Modifier.width(280.dp)) }
            }
        }
        val caixa: Rect = onNodeWithTag(APP_CHECKBOX_BOX_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val texto = onNodeWithText(rotulo, useUnmergedTree = true).fetchSemanticsNode()
        val medidas = mutableListOf<TextLayoutResult>()
        texto.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(medidas)
        val linha = texto.boundsInRoot.top + (medidas.first().getLineTop(0) + medidas.first().getLineBottom(0)) / 2
        assertTrue(abs(caixa.center.y - linha) <= 1f, "caixa em ${caixa.center.y}, primeira linha em $linha")
    }

    @Test fun `rotulo de uma linha`() = conferir("Aceito", 1f)
    @Test fun `aceite dos termos em duas linhas`() = conferir("Li e aceito os Termos de Uso e a Política de Privacidade", 1f)
    @Test fun `letra ampliada no aparelho`() = conferir("Li e aceito os Termos de Uso e a Política de Privacidade", 1.6f)
}
