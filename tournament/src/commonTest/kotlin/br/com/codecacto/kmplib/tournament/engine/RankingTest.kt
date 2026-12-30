package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class RankingTest {
    private val a = 1L; private val b = 2L; private val c = 3L; private val d = 4L
    private fun rank(games: List<Encounter>, rules: RankingRules, n: Int = 4, seed: Long = 0) =
        Ranking.compute(RankingInput(range(n), games, seed), rules)

    private val t1 = listOf(set(1, 2, 6 to 4), set(2, 3, 6 to 3), set(3, 1, 6 to 2), set(1, 4, 6 to 1), set(2, 4, 6 to 0), set(3, 4, 6 to 4))

    /** T1: o mesmo grupo, três regulamentos. */
    @Test
    fun beachTennisSameGroupThreeRules() {
        val cbt = rank(t1, RankingPresets.BEACH_TENNIS_CBT)
        assertEquals(listOf(b, c, a, d), cbt.ids())
        assertEquals(listOf(b, c, a, d), rank(t1, RankingPresets.BEACH_TENNIS_GAME_DIFFERENCE).ids())
        assertEquals(listOf(b, a, c, d), rank(t1, RankingPresets.TENNIS_YOUTH).ids())
        assertEquals(SheetTotals(2, 1, 14, 11), cbt.first { it.participantId == a }.totals)
    }

    @Test
    fun eachPositionIsExplained() {
        val rows = rank(t1, RankingPresets.BEACH_TENNIS_CBT)
        val steps = rows.first { it.participantId == c }.explanation
        assertEquals(listOf(Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.HEAD_TO_HEAD), steps.map { it.metric })
        assertEquals(mapOf(a to Ratio.of(3), b to Ratio.of(7), c to Ratio.of(3)), steps[1].values)
        assertEquals(mapOf(a to Ratio.ZERO, c to Ratio.ONE), steps[2].values)
        assertEquals(setOf(a, c), steps[2].tied)
        assertEquals(listOf(Metric.WINS), rows.last().explanation.map { it.metric })
    }

    @Test
    fun absentPairAnnulledChangesTheOthers() {
        val games = t1.dropLast(1) + Encounter(listOf(c), listOf(d), Side.A, null, MatchEnding.WALKOVER)
        val rows = rank(games, RankingPresets.BEACH_TENNIS_CBT)
        assertEquals(listOf(b, c, a, d), rows.ids())
        assertEquals(listOf(-2, 1, 1), listOf(a, b, c).map { id -> rows.first { it.participantId == id }.totals.let { it.unitsWon - it.unitsLost } })
        assertTrue(rows.last().excluded && rows.last().played == 0)
    }

    private val t2 = listOf(units(1, 2, 1, 0), units(2, 3, 1, 0), units(3, 1, 2, 1), units(1, 4, 1, 0), units(2, 4, 5, 0), units(3, 4, 2, 0))

    /** T2. */
    @Test
    fun footballCbfAndFifaDisagree() {
        assertEquals(listOf(b, c, a, d), rank(t2, RankingPresets.FOOTBALL_CBF).ids())
        assertEquals(listOf(b, c, a, d), rank(t2, RankingPresets.SOCIETY).ids())
        assertEquals(listOf(b, c, a, d), rank(t2, RankingPresets.FUTSAL_LNF).ids())
        assertEquals(listOf(b, c, a, d), rank(t2, RankingPresets.FOOTBALL_FENAE).ids())
        val fifa = rank(t2, RankingPresets.FOOTBALL_FIFA)
        assertEquals(listOf(c, a, b, d), fifa.ids())
        assertEquals(
            listOf(Metric.POINTS, Metric.UNITS_FOR, Metric.POINTS), fifa.first().explanation.map { it.metric },
        )
    }

    /** Na CBF, separado um, os outros SEGUEM a lista; recomeçar daria outra ordem. */
    @Test
    fun restartAndContinueAreDifferent() {
        val fifaLike = RankingPresets.FOOTBALL_FIFA
        val continuing = fifaLike.copy(afterSplit = AfterSplit.CONTINUE)
        assertEquals(listOf(c, a, b, d), rank(t2, fifaLike).ids())
        // Sem recomeçar, A e C empatados em gols seguem para o saldo geral: C +2, A +1.
        assertEquals(Metric.UNIT_DIFFERENCE, rank(t2, continuing).first().explanation.last().metric)
    }

    /** T3, exemplos oficiais da FIBA. */
    @Test
    fun fibaExamples() {
        val two = listOf(units(1, 2, 100, 55), units(2, 3, 100, 85), units(1, 3, 90, 85), units(2, 4, 75, 80), units(1, 4, 120, 75), units(3, 4, 65, 55))
        assertEquals(listOf(a, b, c, d), rank(two, RankingPresets.BASKETBALL_FIBA).ids())
        val three = listOf(units(1, 2, 85, 90), units(2, 3, 100, 95), units(1, 3, 55, 100), units(2, 4, 75, 85), units(1, 4, 75, 120), units(3, 4, 65, 55))
        assertEquals(listOf(c, d, b, a), rank(three, RankingPresets.BASKETBALL_FIBA).ids())
    }

    /** T4, exemplo da federação inglesa. */
    @Test
    fun tableTennisRemovesWhoIsDefined() {
        fun g(x: Int, y: Int, w: Int, l: Int): Encounter {
            val sets = List(w) { 11 to 5 } + List(l) { 5 to 11 }
            return set(x, y, *sets.toTypedArray())
        }
        val games = listOf(g(1, 2, 2, 3), g(1, 3, 0, 3), g(1, 4, 1, 3), g(2, 3, 3, 2), g(2, 4, 2, 3), g(3, 4, 3, 1))
        val rows = rank(games, RankingPresets.TABLE_TENNIS_ITTF)
        assertEquals(listOf(c, b, d, a), rows.ids())
        assertEquals(mapOf(b to Ratio.of(1), c to Ratio.of(5, 4), d to Ratio.of(4, 5)), rows[0].explanation[1].values)
    }

    @Test
    fun volleyballPointsAndAbsence() {
        val five = arrayOf(25 to 20, 20 to 25, 25 to 20, 20 to 25, 15 to 10)
        val games = listOf(
            set(1, 2, *five), set(1, 3, 25 to 0, 25 to 0, 25 to 0),
            Encounter(listOf(b), listOf(c), Side.A, null, MatchEnding.WALKOVER),
        )
        val rows = rank(games, RankingPresets.VOLLEYBALL_CBV, 3)
        assertEquals(listOf(a to 5, b to 4, c to -2), rows.map { it.participantId to it.points.num.toInt() })
        assertEquals(3, rows[1].totals.setsWon - 2)
        val both = listOf(Encounter(listOf(a), listOf(b), null, null, MatchEnding.DOUBLE_WALKOVER))
        assertTrue(rank(both, RankingPresets.VOLLEYBALL_CBV, 2).all { it.points == Ratio.ZERO && it.losses == 1 })
        // CBV e FIVB invertem pontos e vitórias.
        assertEquals(Metric.WINS, RankingPresets.VOLLEYBALL_FIVB.criteria.first().metric)
        val amateur = rank(listOf(set(1, 2, 25 to 1, 1 to 25, 15 to 1)), RankingPresets.VOLLEYBALL_AMATEUR, 2)
        assertEquals(listOf(Ratio.of(2), Ratio.ONE), amateur.map { it.points })
    }

    @Test
    fun beachVolleyballWalkoverIsAsymmetric() {
        val games = listOf(Encounter(listOf(a), listOf(b), Side.A, null, MatchEnding.WALKOVER))
        val (winner, loser) = rank(games, RankingPresets.BEACH_VOLLEYBALL, 2)
        assertEquals(SheetTotals(2, 0, 0, 0), winner.totals)
        assertEquals(SheetTotals(0, 2, 0, 42), loser.totals)
        assertEquals(Ratio.ZERO, loser.points)
    }

    @Test
    fun footvolleyRevertsEverything() {
        val games = listOf(set(3, 1, 18 to 10), Encounter(listOf(c), listOf(b), Side.B, null, MatchEnding.WALKOVER))
        val rows = rank(games, RankingPresets.FOOTVOLLEY, 3)
        assertEquals(SheetTotals(1, 0, 18, 0), rows.first { it.participantId == a }.totals)
        assertTrue(rows.last().participantId == c && rows.last().excluded && rows.last().losses == 2)
        val both = listOf(Encounter(listOf(a), listOf(b), null, null, MatchEnding.DOUBLE_WALKOVER))
        assertTrue(rank(both, RankingPresets.FOOTVOLLEY, 2).all { it.excluded && it.losses == 1 })
    }

    @Test
    fun retirementAndPenaltiesHaveTheirOwnPoints() {
        val stopped = Encounter(listOf(a), listOf(b), Side.A, ScoreSheet.sets(11 to 5, 11 to 0, 11 to 0), MatchEnding.RETIREMENT)
        assertEquals(Ratio.ZERO, rank(listOf(stopped), RankingPresets.TABLE_TENNIS_ITTF, 2)[1].points)
        val londrina = RankingPresets.FOOTBALL_CBF.copy(points = PointsTable.of(3, 1, 0).copy(penaltyWin = Ratio.of(2), penaltyLoss = Ratio.ONE))
        val shootout = Encounter(a, b, Side.B, ScoreSheet.Goals(1, 1, penaltiesA = 2, penaltiesB = 3))
        assertEquals(listOf(b to Ratio.of(2), a to Ratio.ONE), rank(listOf(shootout), londrina, 2).map { it.participantId to it.points })
    }

    @Test
    fun cardsAdjustmentsAndManualOrder() {
        val games = listOf(
            Encounter(listOf(a), listOf(b), null, ScoreSheet.Goals(1, 1), cardsA = Cards(yellow = 1), cardsB = Cards(red = 1)),
        )
        assertEquals(listOf(a, b), rank(games, RankingPresets.FOOTBALL_CBF, 2).ids())
        assertEquals(listOf(a, b), rank(games, RankingPresets.FOOTBALL_FENAE, 2).ids())
        val yellow = listOf(Encounter(listOf(a), listOf(b), null, null, cardsA = Cards(yellow = 1)))
        assertEquals(listOf(b, a), rank(yellow, RankingPresets.FOOTBALL_CBF, 2).ids())
        val punished = RankingInput(range(2), games, pointsAdjustment = mapOf(a to -1))
        assertEquals(listOf(b, a), Ranking.compute(punished, RankingPresets.FOOTBALL_CBF).ids())
        val manual = RankingInput(range(3), emptyList(), manualOrder = listOf(c, 99))
        assertEquals(c, Ranking.compute(manual, RankingPresets.FOOTBALL_CBF).first().participantId)
        val external = RankingInput(range(3), emptyList(), externalRank = mapOf(b to 1, c to 2))
        assertEquals(listOf(b, c, a), Ranking.compute(external, RankingPresets.BEACH_VOLLEYBALL).ids())
        assertFailsWith<IllegalArgumentException> { rank(emptyList(), RankingPresets.PADEL.copy(criteria = emptyList())) }
        assertFailsWith<IllegalArgumentException> { Ranking.compute(RankingInput(listOf(1, 1), emptyList()), RankingPresets.PADEL) }
    }

    @Test
    fun drawIsReproducibleAndExplained() {
        val first = rank(emptyList(), RankingPresets.PADEL, 8, seed = 5)
        assertEquals(first, rank(emptyList(), RankingPresets.PADEL, 8, seed = 5))
        assertTrue((1L..20).any { rank(emptyList(), RankingPresets.PADEL, 8, seed = it).ids() != first.ids() })
        assertEquals(Metric.DRAW, first.first().explanation.single().metric)
    }

    @Test
    fun pickleballLooksAtTheNextAbove() {
        val rules = RankingPresets.PICKLEBALL_USAP
        // A e B sem jogo entre si, mesmos saldos; contra C (acima dos dois), A perdeu de menos.
        val games = listOf(
            units(3, 1, 11, 9), units(3, 2, 11, 5), units(3, 4, 11, 0), units(1, 4, 11, 7), units(2, 4, 11, 3),
        )
        val rows = rank(games, rules)
        assertEquals(listOf(c, a, b, d), rows.ids())
        assertEquals(Metric.DIFFERENCE_AGAINST_NEXT_ABOVE, rows[1].explanation.last().metric)
    }

    @Test
    fun chessRoundRobinUsesKoya() {
        val half = { x: Int, y: Int -> Encounter(x.toLong(), y.toLong(), null) }
        val win = { x: Int, y: Int -> Encounter(x.toLong(), y.toLong(), Side.A) }
        val rows = rank(listOf(win(1, 2), half(1, 3), half(2, 3), win(3, 4), win(2, 4), half(1, 4)), RankingPresets.CHESS_ROUND_ROBIN)
        assertEquals(setOf(a, c), rows.take(2).ids().toSet())
        val koya = RankingPresets.CHESS_ROUND_ROBIN.copy(criteria = listOf(Criterion(Metric.POINTS), Criterion(Metric.KOYA)))
        // Contra quem fez metade dos pontos (1, 2 e 3): o 1 fez 1,5 e o 3 fez 1.
        val top = rank(listOf(win(1, 2), half(1, 3), half(2, 3), win(3, 4), win(2, 4), half(1, 4)), koya).take(2)
        assertEquals(listOf(a, c), top.ids())
        assertEquals(mapOf(a to Ratio.of(3, 2), c to Ratio.ONE), top[0].explanation.last { it.metric == Metric.KOYA }.values)
    }

    /** Conta todos os critérios num mesmo grupo: nenhum pode quebrar com placar vazio. */
    @Test
    fun everyMetricWorksAlone() {
        for (metric in Metric.entries) for (scope in Scope.entries) for (average in listOf(false, true)) {
            val rules = RankingRules(PointsTable.of(3, 1, 0), listOf(Criterion(metric, scope)), perMatchAverage = average)
            assertEquals(range(4), rank(t2, rules).ids().sorted(), "$metric $scope")
            assertEquals(range(4), rank(emptyList(), rules).ids().sorted())
        }
    }

    /** T12: soma dos saldos zero, vitórias = derrotas, posições completas, em grupos aleatórios. */
    @Test
    fun randomGroupsKeepTheInvariants() {
        val random = Random(12)
        val presets = listOf(
            RankingPresets.BEACH_TENNIS_CBT, RankingPresets.BEACH_TENNIS_ITF, RankingPresets.TENNIS_FPT, RankingPresets.TENNIS_KIDS,
            RankingPresets.FOOTBALL_CBF, RankingPresets.FOOTBALL_FIFA, RankingPresets.BASKETBALL_FIBA, RankingPresets.HANDBALL_IHF,
            RankingPresets.TABLE_TENNIS_ITTF, RankingPresets.PICKLEBALL_USAP, RankingPresets.SWISS, RankingPresets.TEAM_TIES,
        )
        for (n in 2..12) for (rules in presets) {
            val games = Berger.schedule(range(n)).flatMap { it.games }.map { (x, y) -> Encounter.of(listOf(x), listOf(y), random.nextInt(3), random.nextInt(3)) }
            val rows = rank(games, rules, n)
            assertEquals(range(n), rows.ids().sorted())
            assertEquals((1..n).toList(), rows.map { it.position })
            assertEquals(0, rows.sumOf { it.totals.unitsWon - it.totals.unitsLost })
            assertEquals(rows.sumOf { it.wins }, rows.sumOf { it.losses })
            assertEquals(rows.map { it.figures() }, rank(games.shuffled(random), rules, n).map { it.figures() }, "a ordem dos jogos não importa")
        }
    }

    // ---- Grupos diferentes --------------------------------------------------------------------

    private fun group(ids: List<Long>, games: List<Encounter>, rules: RankingRules) =
        RankedGroup(Ranking.compute(RankingInput(ids, games), rules), games)

    @Test
    fun unequalGroupsCompareByRatio() {
        val rules = RankingPresets.FOOTBALL_CBF
        fun e(x: Long, y: Long, p: Int, q: Int) = Encounter.of(listOf(x), listOf(y), p, q)
        val three = group(listOf(1, 2, 3), listOf(e(1, 2, 1, 0), e(1, 3, 1, 0), e(2, 3, 1, 0)), rules)
        val four = group(listOf(4, 5, 6, 7), listOf(e(4, 5, 1, 1), e(4, 6, 2, 0), e(4, 7, 9, 0), e(5, 6, 1, 0), e(5, 7, 1, 0), e(6, 7, 1, 0)), rules)
        val groups = listOf(three, four)
        // 1: 6 de 6 pontos; 4: 7 de 9.
        assertEquals(listOf(1L, 4L), CrossGroupRanking.rank(groups, 1, rules, CrossGroupRules.TEAM).ids())
        val discard = CrossGroupRules.TEAM.copy(discardAgainstLast = true)
        val seconds = CrossGroupRanking.rank(groups, 2, rules, discard)
        assertEquals(listOf(5L, 2L), seconds.ids())
        assertEquals(2, seconds.first().played)
        assertEquals(listOf(7L), CrossGroupRanking.rank(groups, 4, rules, discard).ids())
        assertEquals(emptyList(), CrossGroupRanking.rank(groups, 5, rules, discard).ids())
    }
}
