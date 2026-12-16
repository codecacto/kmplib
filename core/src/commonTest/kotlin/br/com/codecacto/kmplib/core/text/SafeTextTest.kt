package br.com.codecacto.kmplib.core.text

import br.com.codecacto.kmplib.core.format.initialsOf
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SafeTextTest {
    private val camera = "📸" // 📸
    private val family = "👨‍👩‍👧" // 👨‍👩‍👧 (8 Char)
    private val brazil = "🇧🇷" // 🇧🇷
    private val portugal = "🇵🇹" // 🇵🇹
    private val thumbsMedium = "👍🏽" // 👍🏽
    private val heartEmoji = "❤️" // ❤️
    private val keycapOne = "1️⃣" // 1️⃣
    private val england = "🏴󠁧󠁢󠁥󠁮󠁧󠁿"
    private val eAcuteDecomposed = "é"

    @Test
    fun initialsIgnoreEmojiAndNeverReturnHalfASurrogate() {
        assertEquals("SJ", initialsOf("Seba Junior $camera"))
        assertEquals("S", initialsOf("Seba $camera"))
        assertEquals("?", initialsOf(camera))
        assertEquals("?", initialsOf("$family $brazil"))
        assertEquals("AB", initialsOf("${thumbsMedium}Ana ${heartEmoji}Bia"))
        assertEquals("J", initialsOf("(José)"))
        assertEquals("É", initialsOf("${eAcuteDecomposed}rica"))
        assertEquals("MS", initialsOf("Maria\tda\nSilva $camera"))
        assertEquals("ÁB", initialsOf("álvaro bento"))
        assertEquals("12", initialsOf("123 2b"))
        for (name in listOf("Seba Junior $camera", camera, family, "$brazil Brasil", "Ana $thumbsMedium")) {
            assertFalse(initialsOf(name).hasLoneSurrogate(), name)
        }
    }

    @Test
    fun plainTextStaysIntact() {
        val text = "Maria da Silva, São Paulo"
        assertEquals(text.length, text.graphemeCount())
        assertEquals(text, text.takeSafe(100))
        assertEquals("Maria", text.takeSafe(5))
        assertEquals("Maria", text.takeGraphemes(5))
        assertEquals("Maria…", text.truncateSafe(6))
        assertEquals(text, text.truncateSafe(text.length))
        assertEquals("M", text.firstLetterOrDigit())
        assertContentEquals((0..3).toList().toIntArray(), "abc".graphemeBoundaries())
    }

    @Test
    fun simpleEmojiIsNeverSplit() {
        val text = "Oi$camera"
        assertEquals(4, text.length)
        assertEquals(3, text.graphemeCount())
        assertEquals("Oi", text.takeSafe(3))
        assertEquals(text, text.takeSafe(4))
        assertEquals(2, text.graphemeBoundaryAtOrBefore(3))
        assertEquals("Oi…", text.truncateSafe(3))
        assertEquals("Oi", text.dropLastGrapheme())
        assertContentEquals(intArrayOf(0, 1, 2, 4), text.graphemeBoundaries())
    }

    @Test
    fun zwjFamilyIsOneGrapheme() {
        val text = "a$family"
        assertEquals(2, text.graphemeCount())
        assertEquals(listOf("a", family), text.graphemes())
        for (cut in 1 until text.length) assertEquals("a", text.takeSafe(cut), "corte em $cut")
        assertEquals("", family.takeSafe(7))
        assertEquals(family, family.takeGraphemes(1))
    }

    @Test
    fun flagsPairUpRegionalIndicators() {
        val text = brazil + portugal
        assertEquals(2, text.graphemeCount())
        assertEquals(listOf(brazil, portugal), text.graphemes())
        assertEquals(brazil, text.takeSafe(5))
        assertEquals(brazil, text.takeSafe(7))
        assertEquals(text, text.takeSafe(8))
        assertEquals(1, england.graphemeCount())
    }

    @Test
    fun skinToneVariationAndKeycapStayAttached() {
        assertEquals(1, thumbsMedium.graphemeCount())
        assertEquals("", thumbsMedium.takeSafe(3))
        assertEquals(1, heartEmoji.graphemeCount())
        assertEquals(1, keycapOne.graphemeCount())
        assertEquals(1, eAcuteDecomposed.graphemeCount())
        assertEquals("ok", "ok$thumbsMedium".takeSafe(3))
        assertEquals("1", keycapOne.firstLetterOrDigit()?.take(1))
        assertEquals(keycapOne, keycapOne.firstLetterOrDigit())
    }

    @Test
    fun crlfAndControlsAreBoundaries() {
        assertEquals(listOf("a", "\r\n", "b"), "a\r\nb".graphemes())
        assertEquals(listOf("\n", "́"), "\ń".graphemes())
    }

    @Test
    fun loneSurrogatesAreDetectedAndReplaced() {
        val broken = "Seba \uD83D"
        assertTrue(broken.hasLoneSurrogate())
        assertTrue("\uDCF8x".hasLoneSurrogate())
        assertFalse("Seba $camera".hasLoneSurrogate())
        assertEquals("Seba �", broken.withoutLoneSurrogates())
        assertEquals("Seba $camera", "Seba $camera".withoutLoneSurrogates())
        // surrogate solto já presente vira agrupamento próprio — cortar ao redor dele é seguro
        assertEquals(listOf("S", "\uD83D", "x"), "S\uD83Dx".graphemes())
    }

    @Test
    fun letterDetectionByCodePoint() {
        assertTrue(isLetterOrDigitCodePoint('a'.code))
        assertTrue(isLetterOrDigitCodePoint('7'.code))
        assertTrue(isLetterOrDigitCodePoint(0x20000)) // ideograma da extensão B
        assertTrue(isLetterOrDigitCodePoint(0x1D400)) // letra matemática
        assertFalse(isLetterOrDigitCodePoint(0x1F4F8)) // 📸
        assertFalse(isLetterOrDigitCodePoint(0xD83D)) // surrogate solto
        assertFalse(isLetterOrDigitCodePoint(0xE0067)) // tag
        assertNull(camera.firstLetterOrDigit())
        assertEquals("𠀀", "${camera}𠀀".firstLetterOrDigit())
    }

    @Test
    fun edgeCases() {
        assertEquals("", "".takeSafe(3))
        assertEquals("", "abc".takeSafe(0))
        assertEquals("", "abc".takeGraphemes(-1))
        assertEquals("…", "abcdef".truncateSafe(1))
        assertEquals("", "".dropLastGrapheme())
        assertEquals(0, "".graphemeCount())
        assertEquals(3, "abc".graphemeBoundaryAtOrBefore(10))
        assertEquals(0, "abc".graphemeBoundaryAtOrBefore(-2))
    }
}
