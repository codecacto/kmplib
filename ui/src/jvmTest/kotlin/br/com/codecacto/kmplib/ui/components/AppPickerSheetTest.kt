package br.com.codecacto.kmplib.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class AppPickerSheetTest {
    private val estados = listOf("AC" to "Acre", "AL" to "Alagoas", "AP" to "Amapá", "AM" to "Amazonas", "BA" to "Bahia", "CE" to "Ceará",
        "GO" to "Goiás", "MA" to "Maranhão", "MT" to "Mato Grosso", "MS" to "Mato Grosso do Sul").map { PickerOption(it.first, it.second, badge = it.first) }
    private val maquinas = listOf(PickerOption("sem", "Sem cadastro", supportingText = "Informe os bicos e o espaçamento"), PickerOption("1", "Uniport 3030", supportingText = "56 bicos"))

    @Composable
    private fun Folha(
        titulo: String, opcoes: List<PickerOption>, valor: String, busca: Boolean = false, criar: String? = null,
        onSelect: (String) -> Unit = {}, onCreate: () -> Unit = {},
    ) = PickerSheetContent(titulo, opcoes, valor, onSelect, {}, busca, "Pesquisar", { "Nada para $it" }, criar, onCreate)

    @Test
    fun `a escolhida vem marcada, o toque escolhe e o Novo chama a criacao`() = runComposeUiTest {
        var escolhida = ""; var criou = 0
        setContent { MaterialTheme { Folha("Máquina", maquinas, "sem", criar = "Nova máquina", onSelect = { escolhida = it }, onCreate = { criou++ }) } }
        onNodeWithTag("picker-opcao-sem").assertIsSelected()
        onNodeWithTag("picker-opcao-1").performClick()
        onNodeWithText("Nova máquina").performClick()
        waitForIdle()
        assertEquals("1" to 1, escolhida to criou)
    }

    @Test
    fun `a sigla nao entra no texto do cartao e a busca acha sem acento e pela sigla`() = runComposeUiTest {
        setContent { MaterialTheme { Folha("Estado", estados, "", busca = true) } }
        onNodeWithTag("picker-busca").performTextInput("amapa")
        onNodeWithText("Amapá").assertExists()
        onNodeWithText("Acre").assertDoesNotExist()
        onNodeWithText("AP").assertDoesNotExist()
    }

    @Test
    fun `o campo abre a folha e devolve o valor`() = runComposeUiTest {
        var escolhido = ""
        setContent { MaterialTheme { AppPickerField(value = "", onValueChange = { escolhido = it }, options = estados, label = "Estado", modifier = Modifier.padding(8.dp)) } }
        onNodeWithText("Estado").performClick()
        waitForIdle()
        onNodeWithText("Alagoas").performClick()
        waitForIdle()
        assertEquals("AL", escolhido)
        onNodeWithTag("picker-fechar").assertDoesNotExist()
    }

    /** Imagens para olhar: só com `KMPLIB_PRINTS=<pasta>`. */
    @Test
    fun prints() {
        val pasta = System.getenv("KMPLIB_PRINTS")?.let(::File) ?: return
        val cores = lightColorScheme(primary = Color(0xFF0B6B3A), surface = Color.White, surfaceContainerLow = Color(0xFFF3F5F4), outlineVariant = Color(0xFFC9CFCB), outline = Color(0xFF6B756F))
        fun print(nome: String, conteudo: @Composable () -> Unit) {
            val cena = ImageComposeScene(780, 1688, Density(2f)) { MaterialTheme(colorScheme = cores) { conteudo() } }
            repeat(3) { cena.render(it * 300_000_000L) }
            File(pasta, "$nome.png").writeBytes(cena.render(2_000_000_000L).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            cena.close()
        }
        @Composable fun Fundo(c: @Composable () -> Unit) = Box(Modifier.fillMaxSize(), Alignment.BottomCenter) {
            Surface(Modifier.fillMaxSize(), color = Color(0xFF8A8F8C)) {}
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) { Column(Modifier.padding(top = 24.dp)) { c() } }
        }
        print("estado") { Fundo { Folha("Escolha o estado", estados, "MT", busca = true) } }
        print("maquina") { Fundo { Folha("Escolha a máquina", maquinas, "sem", criar = "Nova máquina") } }
        print("campo") {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    AppPickerField("MT", {}, estados, label = "Estado")
                    AppPickerField("", {}, estados, label = "Cidade")
                    AppPickerField("", {}, estados, label = "Cidade", enabled = false)
                    AppPickerField("", {}, estados, label = "Estado", errorMessage = "Escolha o estado")
                }
            }
        }
    }
}
