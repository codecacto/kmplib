package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScoreKeypadTest {

    private fun NextPartial?.pairs() = this!!.options.map { it.a to it.b }
    private fun both(vararg wins: Pair<Int, Int>) = wins.toList() + wins.map { it.second to it.first }

    @Test
    fun setOfSixListsEveryScore() {
        val next = ScoringPresets.BEACH_TENNIS_PRO.progress(null).next!!
        assertEquals(PartialKind.GAMES_SET, next.kind)
        assertFalse(next.free)
        assertEquals(both(6 to 0, 6 to 1, 6 to 2, 6 to 3, 6 to 4, 7 to 5, 7 to 6), next.pairs())
        assertEquals(listOf(7 to 6, 6 to 7), next.options.filter { it.tieBreak }.map { it.a to it.b })
        assertEquals(PartialLimits(7, 2, null, null, false), next.tieBreakLimits)
    }

    @Test
    fun shortSetsFollowWhereTheTieBreakIsPlayed() {
        assertEquals(both(4 to 0, 4 to 1, 4 to 2, 4 to 3), ScoringRules.GameSets(gamesPerSet = 4, tieBreakAt = 3).keypad().regular.pairs())
        assertEquals(both(4 to 0, 4 to 1, 4 to 2, 5 to 3, 5 to 4), ScoringPresets.TENNIS_SHORT.keypad().regular.pairs())
        assertEquals(both(8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 6, 9 to 7, 9 to 8), ScoringPresets.BEACH_TENNIS_PRO_SET.keypad().regular.pairs())
    }

    @Test
    fun oneSetEachLeadsToTheDecidingTieBreak() {
        val rules = ScoringPresets.BEACH_TENNIS_PRO
        val leading = rules.progress(ScoreSheet.sets(6 to 4))
        assertEquals(listOf(1, 0), listOf(leading.setsA, leading.setsB))
        assertEquals(rules.keypad().regular, leading.next)
        val tied = rules.progress(ScoreSheet.sets(6 to 4, 3 to 6))
        assertFalse(tied.decided)
        assertEquals(PartialKind.SUPER_TIE_BREAK, tied.next!!.kind)
        assertTrue(tied.next!!.free)
        assertEquals(PartialLimits(10, 2, null, null, false), tied.next!!.limits)
        val done = rules.progress(ScoreSheet.Sets(listOf(SheetSet(6, 4), SheetSet(3, 6), SheetSet(8, 10, superTieBreak = true))))
        assertEquals(ScoreProgress(true, Side.B, 1, 2, null, null, null), done)
        // Padel sem super tie-break: o terceiro set é um set comum.
        assertEquals(PartialKind.GAMES_SET, ScoringPresets.PADEL.progress(ScoreSheet.sets(6 to 4, 3 to 6)).next!!.kind)
    }

    @Test
    fun invalidPartialSaysWhereItFailed() {
        val wrong = ScoringPresets.BEACH_TENNIS_PRO.progress(ScoreSheet.sets(6 to 4, 6 to 5))
        assertEquals(SheetError.INVALID_SET to 1, wrong.error to wrong.errorSet)
        assertNull(wrong.next)
        assertEquals(SheetError.TOO_MANY_SETS, ScoringPresets.BEACH_TENNIS_PRO.progress(ScoreSheet.sets(6 to 4, 6 to 4, 6 to 4)).error)
        assertEquals(SheetError.WRONG_KIND, ScoringPresets.PADEL.progress(ScoreSheet.Goals(1, 0)).error)
        assertEquals(PartialKind.GAMES_SET, ScoringPresets.PADEL.progress(ScoreSheet.Sets(emptyList())).next!!.kind)
    }

    @Test
    fun pointSetsAreFree() {
        val rules = ScoringPresets.BEACH_VOLLEYBALL
        assertEquals(NextPartial(PartialKind.POINTS_SET, true, emptyList(), PartialLimits(21, 2, null, null, false), null), rules.progress(null).next)
        assertEquals(15, rules.progress(ScoreSheet.sets(21 to 10, 19 to 21)).next!!.limits!!.target)
        assertEquals(21, rules.progress(ScoreSheet.sets(21 to 10)).next!!.limits!!.target)
        assertNull(ScoringPresets.FOOTVOLLEY_GROUP.keypad().deciding)
    }

    @Test
    fun goalsFollowTheDrawRule() {
        val full = ScoringPresets.FUTSAL
        assertEquals(PartialKind.GOALS, full.progress(null, requiresWinner = true).next!!.kind)
        assertEquals(PartialKind.EXTRA_TIME, full.progress(ScoreSheet.Goals(1, 1), requiresWinner = true).next!!.kind)
        assertEquals(PartialKind.PENALTIES, full.progress(ScoreSheet.Goals(1, 1, 0, 0), requiresWinner = true).next!!.kind)
        assertEquals(Side.B, full.progress(ScoreSheet.Goals(1, 1, 0, 0, 3, 4), requiresWinner = true).winner)
        val draw = full.progress(ScoreSheet.Goals(1, 1))
        assertTrue(draw.decided && draw.winner == null)
        assertNull(full.keypad().extraTime)

        val straight = ScoringRules.Goals(2, 25)
        assertEquals(PartialKind.PENALTIES, straight.progress(ScoreSheet.Goals(2, 2), requiresWinner = true).next!!.kind)
        val overtime = ScoringPresets.BASKETBALL
        assertEquals(1, overtime.keypad().extraTime!!.limits!!.lead)
        assertEquals(PartialKind.EXTRA_TIME, overtime.progress(ScoreSheet.Goals(70, 70)).next!!.kind)
        assertEquals(SheetError.DRAW_NOT_ALLOWED, overtime.progress(ScoreSheet.Goals(70, 70, 5, 5)).error)

        val campaign = ScoringRules.Goals(2, 25, drawResolution = DrawResolution.BETTER_CAMPAIGN)
        assertEquals(SheetError.DRAW_NOT_ALLOWED, campaign.progress(ScoreSheet.Goals(0, 0), requiresWinner = true).error)
        assertEquals(Side.B, campaign.progress(ScoreSheet.Goals(0, 0), true, Side.B).winner)
    }

    @Test
    fun totalsAndResults() {
        assertEquals(24, ScoringPresets.AMERICANO.keypad().regular.limits!!.total)
        assertEquals(Side.A, ScoringPresets.AMERICANO.progress(ScoreSheet.Goals(14, 10)).winner)
        assertEquals(listOf(1 to 0, 0 to 0, 0 to 1), ScoringPresets.CHESS.keypad().regular.pairs())
        assertEquals(listOf(1 to 0, 0 to 1), ScoringPresets.E_SPORTS.keypad().regular.pairs())
        assertEquals(Side.B, ScoringPresets.CHESS.progress(ScoreSheet.Totals(0, 1, 0, 0)).winner)
    }

    /** O que o teclado aceita é exatamente o que [ScoringRules.check] aceita, em toda regra e em todo passo. */
    @Test
    fun keypadAndCheckNeverDisagree() {
        fun NextPartial.accepts(a: Int, b: Int) = if (free) limits!!.accepts(a, b) else options.any { it.a == a && it.b == b }
        val sets = listOf(
            ScoringPresets.BEACH_TENNIS_GROUP, ScoringPresets.BEACH_TENNIS_PRO, ScoringPresets.BEACH_TENNIS_PRO_SET, ScoringPresets.TENNIS_SHORT,
            ScoringPresets.PADEL, ScoringRules.GameSets(setsToWin = 2, gamesPerSet = 4, tieBreakAt = 3, superTieBreakPoints = 7),
            ScoringPresets.VOLLEYBALL, ScoringPresets.BEACH_VOLLEYBALL, ScoringPresets.TABLE_TENNIS, ScoringRules.PointSets(2, 11, 15, cap = 17),
        )
        for (rules in sets) {
            val keypad = rules.keypad()
            val win = keypad.regular.let { next -> if (next.free) next.limits!!.target!! to 0 else next.pairs().first() }
            val before = List(keypad.setsToWin!! - 1) { listOf(win, win.second to win.first) }.flatten()
            for ((played, next) in listOf(emptyList<Pair<Int, Int>>() to keypad.regular, before to (keypad.deciding ?: keypad.regular))) {
                for (a in -1..30) for (b in -1..30) {
                    val last = SheetSet(a, b, superTieBreak = next.kind == PartialKind.SUPER_TIE_BREAK)
                    val check = rules.check(ScoreSheet.Sets(played.map { SheetSet(it.first, it.second) } + last))
                    val valid = check is SheetCheck.Valid || (check as SheetCheck.Invalid).error == SheetError.MATCH_NOT_FINISHED
                    assertEquals(valid, next.accepts(a, b), "$rules $played $a-$b")
                }
            }
        }
        val goals = ScoringPresets.FUTSAL
        val penalties = goals.keypad(requiresWinner = true).penalties!!
        for (a in -1..12) for (b in -1..12) {
            val valid = goals.check(ScoreSheet.Goals(0, 0, 0, 0, a, b), requiresWinner = true) is SheetCheck.Valid
            assertEquals(valid, penalties.accepts(a, b), "$a-$b")
            assertEquals(goals.check(ScoreSheet.Goals(a, b)) is SheetCheck.Valid, goals.keypad().regular.accepts(a, b))
            assertEquals(ScoringRules.FixedTotal(12).check(ScoreSheet.Goals(a, b)) is SheetCheck.Valid, ScoringRules.FixedTotal(12).keypad().regular.accepts(a, b))
        }
        // Pontos do tie-break do 7 a 6.
        val inside = ScoringPresets.PADEL.keypad().regular.tieBreakLimits!!
        for (a in 0..15) for (b in 0..15) {
            val check = ScoringRules.GameSets().check(ScoreSheet.Sets(listOf(SheetSet(7, 6, a, b))))
            assertEquals(check is SheetCheck.Valid, a > b && inside.accepts(a, b), "$a-$b")
        }
    }

    @Test
    fun goesThroughJsonComplete() {
        val keypad = ScoringPresets.BEACH_TENNIS_PRO.keypad()
        val text = Json.encodeToString(keypad)
        assertEquals(keypad, Json.decodeFromString<ScoreKeypad>(text))
        assertTrue(text.startsWith("""{"setsToWin":2,"regular":{"kind":"GAMES_SET","free":false,"options":[{"a":6,"b":0,"tieBreak":false}"""), text)
        assertTrue(text.endsWith(""""extraTime":null,"penalties":null}"""), text)
        val progress = ScoringPresets.PADEL.progress(ScoreSheet.sets(6 to 0, 6 to 0))
        assertEquals("""{"decided":true,"winner":"A","setsA":2,"setsB":0,"next":null,"error":null,"errorSet":null}""", Json.encodeToString(progress))
        assertEquals(progress, Json.decodeFromString<ScoreProgress>(Json.encodeToString(progress)))
    }
}
