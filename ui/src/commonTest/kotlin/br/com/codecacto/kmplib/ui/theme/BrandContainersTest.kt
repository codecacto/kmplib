package br.com.codecacto.kmplib.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import br.com.codecacto.kmplib.ui.calendar.bufferTailColor
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Container tonal da marca opaco (a sombra do botão flutuante aparecia por dentro dele) e `surfaceContainer*`
 * com a cor do app em vez do lilás do Material (opcional, desligado por padrão).
 */
class BrandContainersTest {

    private val brands = listOf(
        Color(0xFF10B981), Color(0xFFEAB308), Color(0xFF3B82F6), Color(0xFFDC2626), Color(0xFF6C63FF),
        Color(0xFF111827), Color.Black, Color.White,
    )

    private val lightSurfaces = AppSurfaceColors(background = Color(0xFFFFF8E1), surface = Color(0xFFFFFDF5))
    private val darkSurfaces = AppSurfaceColors(background = Color(0xFF0A0A0A), surface = Color(0xFF141414))

    private fun palette(brand: Color, own: Boolean = false, tinted: Boolean = false) = AppColorPalette(
        primary = brand,
        lightSurfaces = if (own) lightSurfaces else null,
        darkSurfaces = if (own) darkSurfaces else null,
        brandSurfaceContainers = tinted,
    )

    private fun containers(s: ColorScheme) = listOf(
        s.primaryContainer to s.onPrimaryContainer,
        s.secondaryContainer to s.onSecondaryContainer,
        s.tertiaryContainer to s.onTertiaryContainer,
        s.errorContainer to s.onErrorContainer,
    )

    private fun surfaceContainers(s: ColorScheme) = listOf(
        s.surfaceContainerLowest, s.surfaceContainerLow, s.surfaceContainer, s.surfaceContainerHigh,
        s.surfaceContainerHighest, s.surfaceDim, s.surfaceBright,
    )

    @Test
    fun `container da marca e opaco e legivel no claro e no escuro`() {
        for (brand in brands) for (own in listOf(false, true)) {
            val p = palette(brand, own)
            for (s in listOf(createLightColorScheme(p), createDarkColorScheme(p))) {
                for ((container, on) in containers(s)) {
                    assertEquals(1f, container.alpha, "translúcido: $brand")
                    val ratio = ColorContrast.contrastRatio(on, container)
                    assertTrue(ratio >= ColorContrast.AA_TEXT, "$brand: $ratio")
                }
            }
        }
    }

    @Test
    fun `sobre a superficie a cor e a mesma de quando era translucida`() {
        for (brand in brands) for (own in listOf(false, true)) {
            val light = createLightColorScheme(palette(brand, own))
            val dark = createDarkColorScheme(palette(brand, own))
            assertEquals(ColorContrast.compositeOver(brand, 0.1f, light.surface), light.primaryContainer)
            assertEquals(ColorContrast.compositeOver(brand, 0.2f, dark.surface), dark.primaryContainer)
        }
    }

    @Test
    fun `sem ligar a opcao os containers de superficie continuam os do Material`() {
        val p = palette(Color(0xFF10B981))
        assertEquals(surfaceContainers(lightColorScheme()), surfaceContainers(createLightColorScheme(p)))
        assertEquals(surfaceContainers(darkColorScheme()), surfaceContainers(createDarkColorScheme(p)))
    }

    @Test
    fun `verde com a opcao ligada nao tem cartao lilas`() {
        // O defeito: no Material o verde é o MENOR canal do cartão, qualquer que seja a marca.
        val material = lightColorScheme().surfaceContainerHighest
        assertTrue(material.green < material.red && material.green < material.blue)
        val p = palette(Color(0xFF10B981), tinted = true)
        for (s in listOf(createLightColorScheme(p), createDarkColorScheme(p))) {
            val card = s.surfaceContainerHighest
            assertTrue(card.green > card.red && card.green > card.blue, "$card")
        }
    }

    @Test
    fun `com a opcao ligada o texto continua legivel e o tom continua perto do Material`() {
        for (brand in brands) {
            val p = palette(brand, tinted = true)
            for ((s, m) in listOf(
                createLightColorScheme(p) to lightColorScheme(), createDarkColorScheme(p) to darkColorScheme(),
            )) {
                for (c in surfaceContainers(s)) {
                    assertEquals(1f, c.alpha)
                    assertTrue(ColorContrast.meetsTextContrast(s.onSurface, c), "onSurface $brand $c")
                }
                for (c in listOf(s.surfaceContainerLow, s.surfaceContainer, s.surfaceContainerHigh, s.surfaceContainerHighest)) {
                    val ratio = ColorContrast.contrastRatio(s.onSurfaceVariant, c)
                    assertTrue(ratio >= ColorContrast.AA_TEXT, "onSurfaceVariant $brand $c: $ratio")
                }
                val d = ColorContrast.relativeLuminance(s.surfaceContainerHighest) -
                    ColorContrast.relativeLuminance(m.surfaceContainerHighest)
                assertTrue(abs(d) < 0.09, "$brand: $d")
            }
        }
    }

    @Test
    fun `quem informa as superficies nao muda com a opcao`() {
        val brand = Color(0xFF10B981)
        assertEquals(
            surfaceContainers(createLightColorScheme(palette(brand, own = true))),
            surfaceContainers(createLightColorScheme(palette(brand, own = true, tinted = true))),
        )
    }

    @Test
    fun `rabo do evento na cor padrao continua a secundaria a 35 por cento`() {
        val brand = Color(0xFF10B981)
        val s = createLightColorScheme(palette(brand))
        assertEquals(brand.copy(alpha = 0.35f), bufferTailColor(s.secondaryContainer, s))
        assertEquals(Color.Red.copy(alpha = 0.35f), bufferTailColor(Color.Red, s))
    }
}
