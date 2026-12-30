package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RotationTest {
    private fun table(vararg rows: String) = rows.map { row ->
        row.split("|").map { game -> game.split("x").flatMap { side -> side.split("+").map { it.trim().toLong() } }.let { PairGame(it[0], it[1], it[2], it[3]) } }
    }

    /** T9: cada parceiro exatamente 1 vez, cada adversário exatamente 2, uma folga por rodada no ímpar. */
    @Test
    fun perfectTablesAreBalanced() {
        for (n in Rotation.PERFECT_SIZES) {
            val rounds = Rotation.perfect(range(n))
            val count = PairingCount.of(rounds)
            for (a in range(n)) for (b in range(n)) if (a != b) {
                assertEquals(1, count.partners(a, b), "n=$n parceiros $a $b")
                assertEquals(2, count.opponents(a, b), "n=$n adversários $a $b")
            }
            for (round in rounds) assertEquals(range(n), (round.games.flatMap { it.players } + round.resting).sorted())
            assertEquals(n * (n - 1) / 4, rounds.sumOf { it.games.size })
            if (n % 2 == 1) assertEquals(range(n), rounds.flatMap { it.resting }.sorted())
        }
        assertFailsWith<IllegalArgumentException> { Rotation.perfect(range(10)) }
        assertFailsWith<IllegalArgumentException> { Rotation.perfect(listOf(1, 2, 3, 3)) }
    }

    @Test
    fun superEightTable() {
        val expected = table(
            "8+1 x 2+4 | 7+3 x 5+6", "8+2 x 3+5 | 1+4 x 6+7", "8+3 x 4+6 | 2+5 x 7+1", "8+4 x 5+7 | 3+6 x 1+2",
            "8+5 x 6+1 | 4+7 x 2+3", "8+6 x 7+2 | 5+1 x 3+4", "8+7 x 1+3 | 6+2 x 4+5",
        )
        assertEquals(expected, Rotation.perfect(range(8)).map { it.games })
        assertEquals(table("12+1 x 2+4 | 11+5 x 6+9 | 10+3 x 7+8"), Rotation.perfect(range(12)).take(1).map { it.games })
    }

    /** O torneio inteiro da especificação: a ordem vitórias → saldo importa. */
    @Test
    fun superEightWithScores() {
        val scores = listOf(3 to 6, 6 to 5, 4 to 6, 6 to 0, 5 to 6, 6 to 5, 7 to 6, 0 to 6, 0 to 6, 0 to 6, 1 to 6, 6 to 5, 0 to 6, 6 to 5)
        val games = Rotation.perfect(range(8)).flatMap { it.games }.zip(scores) { game, (a, b) -> Rotation.encounter(game, a, b) }
        val rows = Ranking.compute(RankingInput(range(8), games), RankingPresets.SUPER_INDIVIDUAL)
        assertEquals(listOf(2L, 1, 3, 4, 5, 6, 7, 8), rows.ids())
        assertEquals(listOf(6, 5, 4, 4, 3, 3, 2, 1), rows.map { it.wins })
        assertEquals(listOf(20, 21, 7, 3, -5, -10, -14, -22), rows.map { it.totals.unitsWon - it.totals.unitsLost })
        assertEquals(28, rows.sumOf { it.wins })
        assertEquals(PairGame(2, 4, 1, 3), Rotation.finalGame(rows.ids()))
        assertFailsWith<IllegalArgumentException> { Rotation.finalGame(listOf(1, 2)) }
    }

    /** Os dois confrontos podem dar 1 a 1; aí vale o saldo deles. */
    @Test
    fun directBetweenIndividualsUsesBothMatches() {
        val games = listOf(
            Encounter.of(listOf(1, 3), listOf(2, 4), 6, 2), Encounter.of(listOf(2, 3), listOf(1, 4), 6, 4),
            Encounter.of(listOf(2, 5), listOf(6, 7), 6, 4), Encounter.of(listOf(1, 5), listOf(6, 7), 6, 6),
        )
        val rules = RankingPresets.SUPER_INDIVIDUAL.copy(criteria = listOf(Criterion(Metric.HEAD_TO_HEAD)))
        val rows = Ranking.compute(RankingInput(listOf(2, 1), games), rules)
        assertEquals(listOf(1L, 2L), rows.ids())
        assertEquals(mapOf(1L to Ratio.of(2), 2L to Ratio.of(-2)), rows[0].explanation.single().values)
    }

    @Test
    fun mixedEight() {
        val men = range(4)
        val women = (5L..8).toList()
        val rounds = Rotation.mixedEight(men, women)
        val count = PairingCount.of(rounds)
        for (m in men) for (w in women) {
            assertEquals(1, count.partners(m, w))
            assertEquals(1, count.opponents(m, w))
        }
        for (a in men) for (b in men) if (a != b) assertEquals(0, count.partners(a, b))
        assertTrue(rounds.all { r -> r.games.flatMap { it.players }.toSet().size == 8 })
        assertFailsWith<IllegalArgumentException> { Rotation.mixedEight(men, range(3)) }
    }

    // ---- Americano ----------------------------------------------------------------------------

    @Test
    fun americanoForEverySize() {
        for (n in 4..64) for (courts in listOf(null, 1, 3)) {
            val rounds = Rotation.balanced(range(n), 7, seed = 3, courts = courts)
            assertEquals(rounds, Rotation.balanced(range(n), 7, seed = 3, courts = courts))
            val expected = minOf(n / 4, courts ?: n)
            for (round in rounds) {
                assertEquals(expected, round.games.size)
                assertEquals(range(n), (round.games.flatMap { it.players } + round.resting).sorted())
            }
            val rests = range(n).map { id -> rounds.count { id in it.resting } }
            assertTrue(rests.max() - rests.min() <= 1, "n=$n courts=$courts $rests")
        }
    }

    @Test
    fun americanoSpreadsPartners() {
        for (n in listOf(6, 7, 10, 11, 14, 15)) for (seed in 0L..9L) {
            val count = PairingCount.of(Rotation.balanced(range(n), n - 1, seed))
            val worst = range(n).flatMap { a -> range(n).filter { it > a }.map { count.partners(a, it) } }.max()
            assertTrue(worst <= 2, "n=$n seed=$seed: parceria repetida $worst vezes")
        }
        assertEquals(9, Rotation.balanced(range(8), 9, 1).size)
        assertFailsWith<IllegalArgumentException> { Rotation.balanced(range(3), 1, 1) }
        assertFailsWith<IllegalArgumentException> { Rotation.balanced(range(4), 0, 1) }
    }

    @Test
    fun americanoOfFourMatchesTheExample() {
        val games = Rotation.perfect(range(4)).flatMap { it.games }.zip(listOf(14 to 10, 11 to 13, 9 to 15)) { g, (a, b) -> Rotation.encounter(g, a, b) }
        val rows = Ranking.compute(RankingInput(range(4), games), RankingPresets.AMERICANO)
        assertEquals(listOf(1L to 42, 2L to 36, 4L to 34, 3L to 32), rows.map { it.participantId to it.points.num.toInt() })
        assertEquals(144, rows.sumOf { it.points.num.toInt() })
    }

    @Test
    fun restIsCompensated() {
        val games = listOf(Encounter.of(listOf(1, 2), listOf(3, 4), 15, 9), Encounter.of(listOf(1, 5), listOf(2, 3), 12, 12))
        fun points(rules: RankingRules) = Ranking.compute(RankingInput(range(6), games, rests = mapOf(4L to 1, 5L to 1, 6L to 2), restTotal = 24), rules)
            .associate { it.participantId to it.points }
        val average = points(RankingPresets.AMERICANO)
        assertEquals(listOf(Ratio.of(27), Ratio.of(18), Ratio.of(24), Ratio.ZERO), listOf(1L, 4L, 5L, 6L).map { average[it] })
        val half = points(RankingPresets.AMERICANO.copy(restCompensation = RestCompensation.HALF_OF_TOTAL))
        assertEquals(listOf(Ratio.of(21), Ratio.of(24)), listOf(4L, 6L).map { half[it] })
        // Empate vale meia vitória.
        val rules = RankingPresets.AMERICANO.copy(criteria = listOf(Criterion(Metric.WINS)))
        val wins = Ranking.compute(RankingInput(range(5), games), rules).first { it.participantId == 1L }.explanation.first().values
        assertEquals(Ratio.of(3, 2), wins[1])
    }

    // ---- Mexicano -----------------------------------------------------------------------------

    @Test
    fun mexicanMatchesTheExample() {
        val order = listOf(3L, 7, 1, 5, 2, 8, 4, 6)
        val first = Rotation.balanced(range(8), 1, 1)
        assertEquals(listOf(PairGame(3, 5, 7, 1), PairGame(2, 6, 8, 4)), Mexican.nextRound(order, first).games)
        assertEquals(PairGame(3, 1, 7, 5), Mexican.nextRound(order, first, MexicanPairing.FIRST_WITH_THIRD).games.first())
        val last = listOf(RotationRound(1, listOf(PairGame(3, 5, 9, 10))))
        assertEquals(PairGame(3, 1, 7, 5), Mexican.nextRound(order, last, avoidSamePartner = true).games.first())
        assertEquals(PairGame(3, 5, 7, 1), Mexican.nextRound(order, last).games.first())
        assertFailsWith<IllegalArgumentException> { Mexican.nextRound(range(3), emptyList()) }
    }

    @Test
    fun mexicanRestsWhoRestedLess() {
        var history = emptyList<RotationRound>()
        repeat(10) { history = history + Mexican.nextRound(range(10), history) }
        assertTrue(range(10).all { id -> history.count { id in it.resting } == 2 })
        assertEquals(listOf(9L, 10L), history.first().resting)
        assertEquals((1..10).toList(), history.map { it.number })
        assertEquals(1, Mexican.nextRound(range(10), emptyList(), courts = 1).games.size)
    }

    // ---- Sobe e desce -------------------------------------------------------------------------

    @Test
    fun winnersGoUpAndLosersGoDown() {
        val first = CourtLadder.firstRound(range(6))
        assertEquals(listOf(listOf(1L, 2L), listOf(3L, 4L), listOf(5L, 6L)), first.map { it.sideA + it.sideB })
        val results = first.map { LadderResult(it, Side.A, 6, 2) }
        val next = CourtLadder.nextRound(results)
        assertEquals(listOf(listOf(1L, 3L), listOf(2L, 5L), listOf(4L, 6L)), next.map { it.sideA + it.sideB })
        val ranking = CourtLadder.ranking(listOf(results, next.map { LadderResult(it, Side.B, 1, 6) }))
        assertEquals(listOf(3L, 5L, 1L, 6L, 2L, 4L), ranking.map { it.participantId })
        assertEquals(listOf(1, 1, 2, 2, 3, 3), ranking.map { it.finalCourt })
        assertEquals((1..6).toList(), ranking.map { it.position })
        assertEquals(1, ranking.first().winsOnTopCourt)
    }

    @Test
    fun individualLadderSplitsThePartners() {
        val first = CourtLadder.firstRound(range(8), individual = true)
        assertEquals(LadderGame(1, listOf(1, 4), listOf(2, 3)), first.first())
        val next = CourtLadder.nextRound(first.map { LadderResult(it, Side.A) })
        assertEquals(LadderGame(1, listOf(1, 5), listOf(4, 8)), next.first())
        assertEquals(range(8), next.flatMap { it.sideA + it.sideB }.sorted())
        val alone = CourtLadder.firstRound(range(2)).map { LadderResult(it, Side.B) }
        assertEquals(listOf(LadderGame(1, listOf(2), listOf(1))), CourtLadder.nextRound(alone))
        assertFailsWith<IllegalArgumentException> { CourtLadder.firstRound(range(5)) }
        assertFailsWith<IllegalArgumentException> { CourtLadder.nextRound(emptyList()) }
        assertFailsWith<IllegalArgumentException> { CourtLadder.ranking(emptyList()) }
    }

    // ---- Equipes ------------------------------------------------------------------------------

    @Test
    fun swaythlingStopsWhenDecided() {
        val results = listOf(RubberResult("S1", Side.A), RubberResult("S2", Side.B), RubberResult("S3", Side.A), RubberResult("S4", Side.A))
        assertEquals(TeamTieState(3, 1, Side.A, true, emptyList(), listOf("S5")), TeamTie.evaluate(TeamTieSystem.SWAYTHLING, results))
        val open = TeamTie.evaluate(TeamTieSystem.CORBILLON, listOf(RubberResult("D", Side.B)))
        assertEquals(listOf("S1", "S2", "S3", "S4"), open.pending)
        assertTrue(!open.finished && open.winner == null)
        assertEquals(5, TeamTieSystem.DOUBLES_FIRST.rubbers.size)
        assertFailsWith<IllegalArgumentException> { TeamTie.evaluate(TeamTieSystem.SWAYTHLING, listOf(RubberResult("X", Side.A))) }
        assertFailsWith<IllegalArgumentException> { TeamTie.evaluate(TeamTieSystem.SWAYTHLING, List(2) { RubberResult("S1", Side.A) }) }
    }

    @Test
    fun clubTiePlaysEverythingAndRanks() {
        val system = TeamTieSystem.club(listOf("MA", "FB", "MX"))
        val partial = TeamTie.evaluate(system, listOf(RubberResult("MA", Side.A), RubberResult("FB", Side.A)))
        assertTrue(!partial.finished && partial.winner == Side.A && partial.pending == listOf("MX"))
        val results = listOf(
            RubberResult("MA", Side.A, ScoreSheet.sets(6 to 4)), RubberResult("FB", Side.B, ScoreSheet.sets(3 to 6)), RubberResult("MX", Side.B),
        )
        assertEquals(Side.B, TeamTie.evaluate(system, results).winner)
        val rows = Ranking.compute(RankingInput(range(2), listOf(TeamTie.encounter(1, 2, results))), RankingPresets.TEAM_TIES)
        assertEquals(listOf(2L, 1L), rows.ids())
        assertEquals(2 to 1, rows.first().rubbersWon to rows.first().rubbersLost)
        assertEquals(SheetTotals(1, 1, 10, 9), rows.first().totals)
        assertEquals(setOf(7L), TeamTie.overused(system, mapOf("MA" to listOf(7L, 8L), "MX" to listOf(7L, 9L))))
        assertFailsWith<IllegalArgumentException> { TeamTie.overused(system, mapOf("Z" to listOf(1L))) }
        val even = TeamTieSystem.club(listOf("A", "B"))
        assertEquals(null, TeamTie.evaluate(even, listOf(RubberResult("A", Side.A), RubberResult("B", Side.B))).winner)
        assertEquals(null, TeamTie.encounter(1, 2, listOf(RubberResult("A", Side.A), RubberResult("B", Side.B))).winner)
    }

    // ---- Suíço (T10) --------------------------------------------------------------------------

    @Test
    fun swissOfEightMatchesTheExample() {
        val history = mutableListOf<SwissGame>()
        val expected = listOf(
            listOf(1L to 5L, 2L to 6L, 3L to 7L, 4L to 8L), listOf(1L to 4L, 3L to 6L, 2L to 7L, 5L to 8L), listOf(1L to 3L, 2L to 5L, 4L to 6L, 7L to 8L),
        )
        for (round in expected) {
            val next = Swiss.nextRound(range(8), history)
            assertEquals(round.map { setOf(it.first, it.second) }.toSet(), next.games.map { setOf(it.first, it.second) }.toSet())
            history += next.games.map { (x, y) -> SwissGame(x, y, if ((x < y) != (setOf(x, y) == setOf(2L, 6L))) Side.A else Side.B) }
        }
        val rules = RankingPresets.SWISS.copy(criteria = listOf(Criterion(Metric.POINTS), Criterion(Metric.BUCHHOLZ)))
        val rows = Ranking.compute(RankingInput(range(8), Swiss.encounters(history)), rules)
        assertEquals(listOf(1L, 3, 4, 2, 6, 5, 7, 8), rows.ids())
        assertEquals(Ratio.of(6), rows.first { it.participantId == 6L }.explanation[1].values[6])
    }

    /** Todo n de 3 a 64: ninguém repete adversário, uma folga no máximo, no número padrão de rodadas. */
    @Test
    fun swissNeverRepeats() {
        val random = Random(10)
        for (n in 3..64) {
            val history = mutableListOf<SwissGame>()
            repeat(Swiss.defaultRounds(n)) { index ->
                val round = Swiss.nextRound(range(n), history)
                assertEquals(index + 1, round.number)
                assertTrue(round.repeated.isEmpty(), "n=$n")
                assertEquals(range(n), (round.games.flatMap { it.toList() } + listOfNotNull(round.resting)).sorted())
                history += round.games.map { (x, y) -> SwissGame(x, y, listOf(Side.A, Side.B, null)[random.nextInt(3)]) }
                round.resting?.let { history += SwissGame(it, null, Side.A) }
            }
            assertTrue(history.filter { it.away == null }.groupingBy { it.home }.eachCount().values.all { it == 1 })
            assertEquals(range(n), Ranking.compute(RankingInput(range(n), Swiss.encounters(history)), RankingPresets.SWISS).ids().sorted())
        }
        assertEquals(listOf(1, 2, 3, 4, 6), listOf(2, 4, 8, 9, 64).map(Swiss::defaultRounds))
    }

    @Test
    fun swissRepeatsOnlyWhenThereIsNoWayOut() {
        val met = listOf(SwissGame(1, 2, Side.A))
        val round = Swiss.nextRound(range(2), met)
        assertEquals(listOf(1L to 2L), round.repeated)
        assertEquals(3L, Swiss.nextRound(range(4), emptyList(), withdrawn = setOf(4)).resting)
        assertFailsWith<IllegalArgumentException> { Swiss.nextRound(range(2), emptyList(), withdrawn = setOf(1)) }
        assertFailsWith<IllegalArgumentException> { Swiss.nextRound(listOf(1, 1), emptyList()) }
    }

    @Test
    fun swissWithCutHasThirtyThreeMatches() {
        for (seed in 0..20) {
            val random = Random(seed)
            val history = mutableListOf<SwissGame>()
            val sizes = mutableListOf<Int>()
            while (true) {
                val round = Swiss.nextCutRound(range(16), history)
                if (round.games.isEmpty()) {
                    assertEquals(8 to 8, round.qualified.size to round.eliminated.size)
                    break
                }
                if (history.isEmpty()) assertEquals(CutGame(1, 9, false), round.games.first())
                sizes += round.games.size
                history += round.games.map { SwissGame(it.home, it.away, if (random.nextBoolean()) Side.A else Side.B) }
            }
            assertEquals(listOf(8, 8, 8, 6, 3), sizes)
            assertEquals(33, history.map { setOf(it.home, it.away) }.size)
            val rows = Ranking.compute(RankingInput(range(16), Swiss.encounters(history), externalRank = range(16).associateWith { it.toInt() }), RankingPresets.SWISS_WITH_CUT)
            assertEquals(3, rows.first().wins)
        }
        assertFailsWith<IllegalArgumentException> { Swiss.nextCutRound(range(3), emptyList()) }
    }
}
