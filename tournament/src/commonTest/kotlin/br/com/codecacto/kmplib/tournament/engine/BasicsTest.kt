package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.shuffledBy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class BasicsTest {
    @Test
    fun ratioIsExactAndReduced() {
        assertEquals(Ratio.of(2, 3), Ratio.of(4, 6))
        assertEquals(Ratio.of(2, 3).hashCode(), Ratio.of(4, 6).hashCode())
        assertEquals(Ratio.of(-1, 2), Ratio.of(1, -2))
        assertEquals("5/6", (Ratio.HALF + Ratio.of(1, 3)).toString())
        assertEquals("1/6", (Ratio.HALF - Ratio.of(1, 3)).toString())
        assertEquals("2", (Ratio.of(4) * Ratio.HALF).toString())
        assertEquals(Ratio.of(1, 4), Ratio.HALF / 2)
        assertEquals(0.5, Ratio.HALF.toDouble())
        assertTrue(Ratio.of(1, 3) < Ratio.HALF)
        assertNotEquals<Any>(Ratio.ONE, 1)
    }

    @Test
    fun nothingLostIsInfiniteAndMoreWonIsBetter() {
        val six = Ratio.of(6, 0)
        val seven = Ratio.of(7, 0)
        assertTrue(six > Ratio.of(1000) && Ratio.of(1000) < six && seven > six)
        assertEquals(Double.POSITIVE_INFINITY, six.toDouble())
        assertEquals(Ratio.ZERO, Ratio.of(0, 0))
    }

    /** Valores publicados do SplitMix64. Se este teste quebrar, chaves já sorteadas mudaram. */
    @Test
    fun seededRandomNeverChanges() {
        val random = SeededRandom(0)
        assertEquals(0xE220A8397B1DCDAFuL.toLong(), random.nextLong())
        assertEquals(0x6E789E6AA1B965F4uL.toLong(), random.nextLong())
        assertEquals(range(8).shuffledBy(SeededRandom(2026)), range(8).shuffledBy(SeededRandom(2026)))
        assertNotEquals(range(30).shuffledBy(SeededRandom(1)), range(30).shuffledBy(SeededRandom(2)))
        assertNotEquals(SeededRandom.derive(1, 1), SeededRandom.derive(1, 2))
        assertFailsWith<IllegalArgumentException> { random.nextInt(0) }
    }

    @Test
    fun seededRandomIsUniform() {
        val random = SeededRandom(7)
        val counts = IntArray(6)
        repeat(60_000) { counts[random.nextInt(6)]++ }
        assertTrue(counts.all { it in 9_600..10_400 }, counts.toList().toString())
    }

    @Test
    fun slotsSurviveTheDatabase() {
        val slots = listOf(
            Slot.Participant(42), Slot.WinnerOf("M1-2"), Slot.LoserOf("Mb1-2-1", firstMatchOnly = true),
            Slot.LoserOf("L1-1", playedOnly = true), Slot.GroupPlace(3, 2), Slot.BestPlaced(3, 1), Slot.CrossingLine(1, 8), Slot.Bye,
        )
        for (slot in slots) assertEquals(slot, Slot.decode(slot.encode()))
        for (bad in listOf("", "Z:1", "P:x", "G:1", "L:a")) assertFailsWith<IllegalArgumentException> { Slot.decode(bad) }
    }
}
