package br.com.codecacto.kmplib.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals

/** Escolher um e escolher vários têm a mesma seta, no mesmo lugar. Prints em `ui/build/prints-seta`. */
class SetaDosCamposDeEscolhaTest {
    private val opcoes = listOf(PickerOption("1", "Corrida"), PickerOption("2", "Natação"))

    private fun print(nome: String, campo: @Composable () -> Unit): ByteArray {
        val cena = ImageComposeScene(720, 200, Density(2f)) {
            MaterialTheme { Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp)) { campo() } }
        }
        return try {
            cena.render()
            cena.render(1_000_000_000).encodeToData(EncodedImageFormat.PNG)!!.bytes.also {
                File("build/prints-seta/$nome.png").apply { parentFile.mkdirs() }.writeBytes(it)
            }
        } finally {
            cena.close()
        }
    }

    @Test
    fun `o campo fechado e identico nos tres seletores`() {
        for (ligado in listOf(true, false)) for (marcado in listOf(true, false)) {
            val valor = if (marcado) "1" else ""
            val caso = "ligado=$ligado-marcado=$marcado"
            val um = print("um-$caso") {
                AppPickerField(valor, {}, opcoes, label = "Modalidade", placeholder = "Selecione", enabled = ligado)
            }
            val menu = print("menu-$caso") {
                AppDropdownField(valor, {}, opcoes, label = "Modalidade", placeholder = "Selecione", enabled = ligado)
            }
            val varios = print("varios-$caso") {
                AppMultiDropdownField(
                    if (marcado) setOf("1") else emptySet(), {}, opcoes,
                    label = "Modalidade", placeholder = "Selecione", enabled = ligado,
                )
            }
            assertContentEquals(um, menu, "menu $caso")
            assertContentEquals(um, varios, "vários $caso")
        }
    }
}
