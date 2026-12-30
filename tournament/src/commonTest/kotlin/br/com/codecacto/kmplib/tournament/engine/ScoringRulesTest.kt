package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScoringRulesTest {
    private fun ScoringRules.winner(vararg sets: Pair<Int, Int>) = (check(ScoreSheet.sets(*sets)) as? SheetCheck.Valid)?.winner
    private fun ScoringRules.error(sheet: ScoreSheet?, needs: Boolean = false) = (check(sheet, needs) as? SheetCheck.Invalid)?.error
    private fun ScoringRules.error(vararg sets: Pair<Int, Int>) = error(ScoreSheet.sets(*sets))
    private fun superTie(a: Int, b: Int) = SheetSet(a, b, superTieBreak = true)

    @Test
    fun setUpToSix() {
        val rules = ScoringPresets.BEACH_TENNIS_GROUP
        for (score in listOf(6 to 0, 6 to 4, 7 to 5, 7 to 6)) assertEquals(Side.A, rules.winner(score), "$score")
        for (score in listOf(6 to 5, 7 to 4, 8 to 6, 5 to 3, 6 to 6)) assertEquals(SheetError.INVALID_SET, rules.error(score), "$score")
    }

    /** A armadilha: a CBT fecha em 4 a 3; a FPT de tênis não. */
    @Test
    fun shortSetsOfCbtAndFptAreDifferent() {
        val cbt = ScoringPresets.BEACH_TENNIS_SHORT_SETS
        assertEquals(Side.A, cbt.winner(4 to 3, 4 to 2))
        assertEquals(SheetError.INVALID_SET, cbt.error(5 to 4, 4 to 0))
        assertEquals(SheetError.INVALID_SET, cbt.error(5 to 3, 4 to 0))
        val fpt = ScoringPresets.TENNIS_SHORT
        assertEquals(Side.A, fpt.winner(5 to 4, 5 to 3))
        assertEquals(SheetError.INVALID_SET, fpt.error(4 to 3, 4 to 0))
    }

    @Test
    fun proSetGoesToNine() {
        val rules = ScoringPresets.BEACH_TENNIS_PRO_SET
        for (score in listOf(8 to 6, 9 to 7, 9 to 8)) assertEquals(Side.A, rules.winner(score))
        assertEquals(SheetError.INVALID_SET, rules.error(8 to 7))
    }

    @Test
    fun superTieBreakDecides() {
        val rules = ScoringPresets.BEACH_TENNIS_PRO
        fun sheet(last: SheetSet) = ScoreSheet.Sets(listOf(SheetSet(6, 4), SheetSet(3, 6), last))
        assertEquals(SheetCheck.Valid(Side.A), rules.check(sheet(superTie(10, 8))))
        assertEquals(SheetCheck.Valid(Side.B), rules.check(sheet(superTie(11, 13))))
        assertEquals(SheetCheck.Invalid(SheetError.INVALID_SET, 2), rules.check(sheet(superTie(10, 9))))
        assertEquals(SheetError.MISSING_TIE_BREAK_SET, rules.error(sheet(SheetSet(6, 2))))
        assertEquals(SheetError.INVALID_SET, rules.error(ScoreSheet.Sets(listOf(superTie(10, 2), SheetSet(6, 1)))))
        // Vale 1 set e 0 games; o regulamento que conta 1 game liga o parâmetro.
        assertEquals(SheetTotals(2, 1, 9, 10), sheet(superTie(10, 8)).totals())
        assertEquals(SheetTotals(2, 1, 10, 10), sheet(superTie(10, 8)).totals(1))
    }

    @Test
    fun tieBreakPointsAreChecked() {
        val rules = ScoringPresets.BEACH_TENNIS_GROUP
        fun error(set: SheetSet) = rules.error(ScoreSheet.Sets(listOf(set)))
        assertNull(error(SheetSet(7, 6, 9, 7)))
        assertNull(error(SheetSet(6, 7, 3, 7)))
        assertEquals(SheetError.INVALID_TIE_BREAK, error(SheetSet(7, 6, 7, 6)))
        assertEquals(SheetError.INVALID_TIE_BREAK, error(SheetSet(7, 6, 5, 7)))
        assertEquals(SheetError.INVALID_TIE_BREAK, error(SheetSet(7, 6, 7, null)))
        assertEquals(SheetError.INVALID_TIE_BREAK, error(SheetSet(6, 4, 7, 2)))
        assertEquals(SheetError.NEGATIVE, error(SheetSet(6, -1)))
    }

    @Test
    fun pointSets() {
        val volley = ScoringPresets.VOLLEYBALL_AMATEUR
        assertEquals(Side.B, volley.winner(25 to 20, 24 to 26, 13 to 15))
        assertEquals(SheetError.INVALID_SET, volley.error(25 to 24, 25 to 0))
        assertEquals(SheetError.INVALID_SET, volley.error(27 to 24, 25 to 0))
        assertEquals(SheetError.INVALID_SET, volley.error(25 to 20, 20 to 25, 25 to 10))
        assertEquals(SheetError.TOO_MANY_SETS, volley.error(25 to 20, 25 to 20, 15 to 10))
        assertEquals(SheetError.MATCH_NOT_FINISHED, volley.error(25 to 20))
        assertEquals(SheetError.NO_SETS, volley.error(ScoreSheet.Sets(emptyList())))
        assertEquals(SheetError.INVALID_SET, volley.error(ScoreSheet.Sets(listOf(superTie(25, 1)))))
        assertEquals(SheetError.INVALID_TIE_BREAK, volley.error(ScoreSheet.Sets(listOf(SheetSet(25, 1, 7, 1)))))
        val capped = ScoringRules.PointSets(1, 15, cap = 17)
        assertEquals(Side.A, capped.winner(17 to 16))
        assertEquals(SheetError.INVALID_SET, capped.error(18 to 16))
        assertEquals(SheetError.INVALID_SET, capped.error(16 to 15))
    }

    /** Teto de 30: 30 a 29 fecha o game; 31 não existe. */
    @Test
    fun badminton() {
        val rules = ScoringPresets.BADMINTON
        for ((a, b) in listOf(21 to 19, 22 to 20, 29 to 27, 30 to 28, 30 to 29)) {
            assertEquals(SheetCheck.Valid(Side.A), rules.check(ScoreSheet.sets(a to b, a to b)), "$a a $b")
            assertTrue(rules.keypad().regular.limits!!.accepts(b, a), "$b a $a")
        }
        for (score in listOf(21 to 20, 29 to 28, 30 to 27, 31 to 29, 31 to 30)) assertEquals(SheetError.INVALID_SET, rules.error(score), "$score")
        assertEquals(SheetCheck.Valid(Side.B), rules.check(ScoreSheet.sets(30 to 29, 29 to 30, 29 to 30)))
    }

    @Test
    fun drawInTheKnockoutNeedsADecision() {
        val rules = ScoringPresets.football()
        val draw = ScoreSheet.Goals(1, 1)
        assertEquals(SheetCheck.Valid(null), rules.check(draw))
        assertEquals(SheetError.PENALTIES_REQUIRED, rules.error(draw, true))
        assertEquals(SheetCheck.Valid(Side.B), rules.check(draw.copy(penaltiesA = 3, penaltiesB = 4), true))
        assertEquals(SheetCheck.Valid(Side.A), rules.check(draw.copy(penaltiesA = 8, penaltiesB = 7), true))
        for ((a, b) in listOf(4 to 4, 8 to 6, 3 to null, null to 3)) {
            assertEquals(SheetError.INVALID_PENALTIES, rules.error(draw.copy(penaltiesA = a, penaltiesB = b), true))
        }
        assertEquals(SheetError.NOT_NEEDED, rules.error(ScoreSheet.Goals(2, 1, penaltiesA = 3, penaltiesB = 1), true))
        assertEquals(SheetError.EXTRA_TIME_NOT_ALLOWED, rules.error(draw.copy(extraA = 1, extraB = 0), true))
        assertEquals(SheetError.NEGATIVE, rules.error(ScoreSheet.Goals(-1, 0)))
        // Pênalti nunca entra no saldo.
        assertEquals(SheetTotals(0, 0, 1, 1), draw.copy(penaltiesA = 5, penaltiesB = 4).totals())
    }

    @Test
    fun extraTimeAndCampaign() {
        val futsal = ScoringPresets.FUTSAL
        val draw = ScoreSheet.Goals(2, 2)
        assertEquals(SheetCheck.Valid(Side.A), futsal.check(draw.copy(extraA = 1, extraB = 0), true))
        assertEquals(SheetError.NOT_NEEDED, futsal.error(ScoreSheet.Goals(3, 2, 1, 0), true))
        assertEquals(SheetError.EXTRA_TIME_NOT_ALLOWED, futsal.error(draw.copy(extraA = 1, extraB = 0)))
        val campaign = futsal.copy(drawResolution = DrawResolution.BETTER_CAMPAIGN)
        assertEquals(SheetCheck.Valid(Side.B), campaign.check(draw, true, Side.B))
        assertEquals(SheetError.DRAW_NOT_ALLOWED, campaign.error(draw, true))
        assertEquals(SheetError.PENALTIES_NOT_ALLOWED, campaign.error(draw.copy(penaltiesA = 1, penaltiesB = 0), true))
        assertEquals(SheetError.EXTRA_TIME_REQUIRED, ScoringPresets.BASKETBALL.error(ScoreSheet.Goals(80, 80)))
        assertEquals(SheetError.DRAW_NOT_ALLOWED, ScoringPresets.BASKETBALL.error(ScoreSheet.Goals(80, 80, 5, 5)))
        assertEquals(SheetError.EXTRA_TIME_REQUIRED, futsal.error(draw, true))
        assertEquals(SheetError.PENALTIES_REQUIRED, futsal.error(draw.copy(extraA = 1, extraB = 1), true))
        assertEquals(SheetCheck.Valid(Side.A), ScoringPresets.BASKETBALL.check(ScoreSheet.Goals(80, 80, 9, 5)))
    }

    @Test
    fun totalAndSimpleResult() {
        val americano = ScoringPresets.AMERICANO
        assertEquals(SheetCheck.Valid(Side.A), americano.check(ScoreSheet.Goals(15, 9)))
        assertEquals(SheetCheck.Valid(null), americano.check(ScoreSheet.Goals(12, 12)))
        assertEquals(SheetError.WINNER_REQUIRED, americano.error(ScoreSheet.Goals(12, 12), true))
        assertEquals(SheetError.WINNER_REQUIRED, ScoringPresets.CHESS.error(ScoreSheet.Totals(1, 1, 0, 0), true))
        assertEquals(SheetError.WRONG_TOTAL, americano.error(ScoreSheet.Goals(15, 10)))
        assertEquals(SheetError.NEGATIVE, americano.error(ScoreSheet.Goals(25, -1)))
        assertEquals(SheetError.WRONG_KIND, americano.error(ScoreSheet.sets(6 to 0)))
        assertEquals(SheetError.WRONG_KIND, ScoringPresets.FUTSAL.error(null))
        assertEquals(SheetError.WRONG_KIND, ScoringPresets.PADEL.error(null))
        assertEquals(SheetCheck.Valid(null), ScoringPresets.CHESS.check(null))
        assertEquals(SheetCheck.Valid(null), ScoringPresets.CHESS.check(ScoreSheet.Totals(1, 1, 0, 0)))
        assertEquals(SheetCheck.Valid(Side.A), ScoringPresets.E_SPORTS.check(ScoreSheet.Totals(2, 1, 0, 0)))
        assertEquals(SheetError.DRAW_NOT_ALLOWED, ScoringPresets.E_SPORTS.error(ScoreSheet.Totals(1, 1, 0, 0)))
        assertEquals(SheetError.NEGATIVE, ScoringPresets.E_SPORTS.error(ScoreSheet.Totals(1, -1, 0, 0)))
        assertEquals(SheetError.WRONG_KIND, ScoringPresets.E_SPORTS.error(ScoreSheet.Goals(1, 0)))
    }

    /** T11. */
    @Test
    fun retirementCompletesTheScore() {
        val single = ScoringPresets.BEACH_TENNIS_GROUP
        assertEquals(ScoreSheet.sets(6 to 1), single.completeFor(Side.A, ScoreSheet.sets(2 to 1)))
        assertEquals(ScoreSheet.sets(1 to 6), single.completeFor(Side.B, ScoreSheet.sets(1 to 2)))
        assertEquals(ScoreSheet.sets(7 to 5), single.completeFor(Side.A, ScoreSheet.sets(3 to 5)))
        assertEquals(ScoreSheet.sets(7 to 6), single.completeFor(Side.A, ScoreSheet.sets(6 to 6)))
        val three = ScoringPresets.PADEL
        assertEquals(ScoreSheet.sets(6 to 3, 6 to 1), three.completeFor(Side.A, ScoreSheet.sets(6 to 3, 2 to 1)))
        assertEquals(ScoreSheet.sets(6 to 4, 3 to 6, 6 to 2), three.completeFor(Side.A, ScoreSheet.sets(6 to 4, 3 to 6, 1 to 2)))
        assertEquals(ScoreSheet.sets(12 to 10), ScoringRules.PointSets(1, 11).completeFor(Side.A, ScoreSheet.sets(5 to 10)))
        assertEquals(ScoreSheet.sets(11 to 5), ScoringRules.PointSets(1, 11).completeFor(Side.A, ScoreSheet.sets(10 to 5)))
        assertEquals(ScoreSheet.sets(17 to 16), ScoringRules.PointSets(1, 15, cap = 17).completeFor(Side.A, ScoreSheet.sets(16 to 16)))
    }

    @Test
    fun retirementInTheSuperTieBreakAndInOtherSports() {
        val pro = ScoringPresets.BEACH_TENNIS_PRO
        val partial = ScoreSheet.Sets(listOf(SheetSet(6, 4), SheetSet(3, 6), superTie(4, 9)))
        val done = pro.completeFor(Side.A, partial) as ScoreSheet.Sets
        assertEquals(superTie(11, 9), done.sets.last())
        assertEquals(SheetCheck.Valid(Side.A), pro.check(done))
        assertEquals(ScoreSheet.Goals(3, 0), ScoringPresets.football().completeFor(Side.A, ScoreSheet.Goals(1, 2)))
        assertEquals(ScoreSheet.Goals(0, 5), ScoringPresets.football().completeFor(Side.B, ScoreSheet.Goals(0, 5)))
        assertEquals(ScoreSheet.Goals(15, 9), ScoringPresets.AMERICANO.completeFor(Side.A, ScoreSheet.Goals(3, 9)))
        assertEquals(ScoreSheet.Goals(24, 0), ScoringPresets.AMERICANO.completeFor(Side.A, null))
        assertNull(ScoringPresets.CHESS.completeFor(Side.A, null))
    }

    /** Desistência em qualquer momento dá sempre um placar que a própria regra aceita. */
    @Test
    fun completedScoreIsAlwaysValid() {
        val rules = listOf(
            ScoringPresets.BEACH_TENNIS_GROUP, ScoringPresets.BEACH_TENNIS_SHORT_SETS, ScoringPresets.TENNIS_SHORT,
            ScoringPresets.BEACH_TENNIS_PRO, ScoringPresets.VOLLEYBALL_AMATEUR, ScoringPresets.PICKLEBALL,
        )
        for (rule in rules) for (winner in Side.entries) for (a in 0..10) for (b in 0..10) {
            val first = ScoreSheet.sets(a to b)
            assertEquals(SheetCheck.Valid(winner), rule.check(rule.completeFor(winner, first)), "$rule $winner $a-$b")
        }
    }

    @Test
    fun reportsOfAbsenceAndRetirement() {
        val rules = ScoringPresets.BEACH_TENNIS_GROUP
        assertEquals(ScoreSheet.sets(0 to 6), rules.walkover("M1-1", Side.B).countedSheet)
        val report = rules.retirement("M1-1", Side.A, ScoreSheet.sets(2 to 1))
        assertEquals(ScoreSheet.sets(2 to 1), report.sheet)
        assertEquals(ScoreSheet.sets(6 to 1), report.countedSheet)
        assertEquals(Side.B, report.loser)
        assertNull(ScoringPresets.CHESS.walkoverSheet())
        assertEquals(ScoreSheet.Goals(24, 0), ScoringPresets.AMERICANO.walkoverSheet())
        assertEquals(ScoreSheet.sets(11 to 0, 11 to 0, 11 to 0), ScoringPresets.TABLE_TENNIS.walkoverSheet())
        assertFailsWith<IllegalArgumentException> { MatchReport("x", null, MatchEnding.WALKOVER) }
        assertFailsWith<IllegalArgumentException> { MatchReport("x", Side.A, MatchEnding.DOUBLE_WALKOVER) }
        assertFailsWith<IllegalArgumentException> { ScoringRules.GameSets(gamesPerSet = 6, tieBreakAt = 3) }
        assertEquals(ScoreSheet.Totals(0, 2, 1, 9), ScoreSheet.Totals(2, 0, 9, 1).mirrored())
    }
}
