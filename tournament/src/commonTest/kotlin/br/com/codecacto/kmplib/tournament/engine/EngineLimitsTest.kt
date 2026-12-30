package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private const val MAX = Int.MAX_VALUE
private const val MIN = Int.MIN_VALUE

/** Números absurdos são recusados pela validação, antes de reservar memória ou girar sem fim. */
class EngineLimitsTest {

    private fun refused(vararg values: Int, block: (Int) -> Unit) {
        for (value in values) assertFailsWith<IllegalArgumentException>("value=$value") { block(value) }
    }

    @Test
    fun entrants() {
        for (policy in listOf(GroupSizePolicy.ThreesAndFours, GroupSizePolicy.TwosAndThrees, GroupSizePolicy.FixedCount(1))) {
            refused(MIN, -1, 0, 1, EngineLimits.MAX_ENTRANTS + 1, MAX) { GroupStage.sizes(it, policy) }
            assertEquals(EngineLimits.MAX_ENTRANTS, GroupStage.sizes(EngineLimits.MAX_ENTRANTS, policy).sum())
        }
        refused(MIN, -1, 0, 1, EngineLimits.MAX_ENTRANTS + 1, 1 shl 30, (1 shl 30) + 1, MAX) { Brackets.bracketSize(it) }
        assertEquals(EngineLimits.MAX_ENTRANTS, Brackets.bracketSize(EngineLimits.MAX_ENTRANTS))
        refused(MIN, -1, 0, 1, 3, 1 shl 30, MAX) { Brackets.foldOrder(it) }
        refused(MIN, -1, 0, 3, 1 shl 30, MAX) { GroupCrossing.arrange(listOf(Qualifier(0, 1)), it, CrossingRule.FREE) }
        refused(2) { GroupCrossing.arrange(List(3) { g -> Qualifier(g, 1) }, it, CrossingRule.FREE) }
        refused(MIN, -1, 0, 3, EngineLimits.MAX_ROUND_ROBIN + 2, MAX - 1, MAX) { Berger.table(it) }
        refused(0, 1, EngineLimits.MAX_ROUND_ROBIN + 1) { Berger.schedule(range(it)) }
        refused(MIN, -1, 0, EngineLimits.MAX_ENTRANTS + 1, MAX) { Swiss.defaultRounds(it) }
        assertEquals(listOf(1, 1, 2, 16), listOf(1, 2, 3, EngineLimits.MAX_ENTRANTS).map(Swiss::defaultRounds))
    }

    @Test
    fun groups() {
        // 2^30 e 2^31 - 1: `groups * 2` dava a volta no inteiro.
        refused(MIN, -1, 0, 5, 1 shl 30, (1 shl 30) + 1, MAX) { GroupStage.sizes(8, GroupSizePolicy.FixedCount(it)) }
        assertEquals(listOf(2, 2, 2, 2), GroupStage.sizes(8, GroupSizePolicy.FixedCount(4)))
        assertEquals(listOf(2, 3), GroupStage.sizes(5, GroupSizePolicy.FixedCount(2)))
        refused(MIN, -1, 0, MAX) { GroupStage.snake(range(6), listOf(it, 6 - it)) }
        // A soma destes tamanhos, em Int, dá 6.
        refused(0) { GroupStage.snake(range(6), listOf(MAX, MAX, 8)) }
        refused(0) { GroupStage.pots(range(6), emptyList(), 1) }
    }

    @Test
    fun qualifiers() {
        val groups = GroupStage.snake(range(12), GroupStage.sizes(12))
        refused(MIN, -1, 0, 4, MAX) { GroupStage.withKnockout(groups, GroupStageOptions(qualifiersPerGroup = it)) }
        refused(MIN, -1, 5, MAX) { GroupStage.withKnockout(groups, GroupStageOptions(bestOfNextPlace = it)) }
        refused(MIN, -1) { BracketDraw.draw(range(8).map(::Entrant), DrawOptions(seedCount = it), 1) }
        val seeded = range(8).map { Entrant(it, it.toInt()) }
        assertEquals(8, BracketDraw.draw(seeded, DrawOptions(seedCount = MAX), 1).positions.size)
        for (extreme in listOf(MIN, 0, MAX)) assertEquals(7, Berger.schedule(range(8), decisiveLast = extreme).size)
        refused(MIN, -1, 0, MAX) { Crossing(0, it, 2, null, CrossingRule.FREE, 4) }
        refused(MIN, -1, 0, MAX) { Crossing(0, 1, it, null, CrossingRule.FREE, 4) }
        refused(MIN, -1) { Crossing(0, 1, 2, it, CrossingRule.FREE, 4) }
        refused(MIN, -1, 0, 1, MAX) { Crossing(0, 1, 2, null, CrossingRule.FREE, it) }
        refused(MIN, -1, 0) {
            CrossGroupRanking.rank(emptyList(), it, RankingPresets.BEACH_TENNIS_CBT, CrossGroupRules.RACKET)
        }
        assertEquals(emptyList(), CrossGroupRanking.rank(emptyList(), MAX, RankingPresets.BEACH_TENNIS_CBT, CrossGroupRules.RACKET))
    }

    @Test
    fun rounds() {
        refused(MIN, -1, 0, EngineLimits.MAX_ROUNDS + 1, MAX) { Rotation.balanced(range(6), it, 1) }
        assertEquals(EngineLimits.MAX_ROUNDS, Rotation.balanced(range(6), EngineLimits.MAX_ROUNDS, 1).size)
        refused(MIN, -1, 0) { Swiss.nextCutRound(range(8), emptyList(), winsToQualify = it) }
        refused(MIN, -1, 0) { Swiss.nextCutRound(range(8), emptyList(), lossesToLeave = it) }
        assertEquals(4, Swiss.nextCutRound(range(8), emptyList(), MAX, MAX).games.size)
        refused(0) { Swiss.nextCutRound(emptyList(), emptyList()) }
    }

    @Test
    fun courts() {
        refused(MIN, -1, 0) { Rotation.balanced(range(8), 3, 1, courts = it) }
        assertEquals(2, Rotation.balanced(range(8), 3, 1, courts = MAX).first().games.size)
        refused(MIN, -1, 0) { Mexican.nextRound(range(8), emptyList(), courts = it) }
        assertEquals(2, Mexican.nextRound(range(8), emptyList(), courts = MAX).games.size)
    }

    @Test
    fun bestOf() {
        refused(MIN, -1, 0, 2, EngineLimits.MAX_ROUNDS + 1, MAX) { Series.bestOf(it, listOf(Side.A)) }
        refused(MIN, -1, 0, EngineLimits.MAX_SETS + 1, MAX) { ScoringRules.GameSets(setsToWin = it) }
        refused(MIN, -1, 0, 1, EngineLimits.MAX_GAMES_PER_SET + 1, MAX) { ScoringRules.GameSets(gamesPerSet = it) }
        refused(MIN, 0, MAX) { ScoringRules.GameSets(tieBreakAt = it) }
        refused(MIN, 0, 1, MAX) { ScoringRules.GameSets(tieBreakPoints = it) }
        refused(MIN, 0, 1, MAX) { ScoringRules.GameSets(superTieBreakPoints = it) }
        refused(MIN, -1, 0, MAX) { ScoringRules.PointSets(it, 21) }
        refused(MIN, 0, 1, MAX) { ScoringRules.PointSets(2, it) }
        refused(MIN, 0, 1, MAX) { ScoringRules.PointSets(2, 21, decidingSetPoints = it) }
        refused(MIN, 0, 20) { ScoringRules.PointSets(2, 21, cap = it) }
        refused(MIN, -1, 0, MAX) { ScoringRules.FixedTotal(it) }
        val widest = ScoringRules.GameSets(EngineLimits.MAX_SETS, EngineLimits.MAX_GAMES_PER_SET)
        assertEquals(EngineLimits.MAX_SETS, (widest.walkoverSheet() as ScoreSheet.Sets).sets.size)
        // 100-0 a 100-98, 101-99 e 101-100, e os inversos.
        assertEquals(202, widest.keypad().regular.options.size)
    }

    /** Parcial absurda numa desistência não passa o set para quem desistiu. */
    @Test
    fun hugePartialKeepsTheWinner() {
        for (rules in listOf(ScoringPresets.BEACH_VOLLEYBALL, ScoringPresets.BEACH_TENNIS_PRO)) {
            val sheet = rules.completeFor(Side.A, ScoreSheet.Sets(listOf(SheetSet(1, MAX)))) as ScoreSheet.Sets
            assertTrue(sheet.sets.all { it.winner == Side.A }, "$sheet")
        }
    }

    @Test
    fun matchMinutes() {
        refused(MIN, -1, 0, MAX) { ScoringRules.Goals(it, 20) }
        refused(MIN, -1, MAX) { ScoringRules.Goals(2, it) }
        refused(MIN, -1, MAX) { ScoringRules.Goals(2, 20, penaltySeries = it) }
        refused(MIN, -1, MAX) { ScoringRules.Goals(2, 20, extraPeriods = it) }
        refused(MIN, -1, MAX) { ScoringRules.Goals(2, 20, extraMinutes = it) }
        assertTrue(PlannedMinutes.of(ScoringRules.Goals(EngineLimits.MAX_PERIODS, 24 * 60)) in 1..EngineLimits.MAX_MINUTES)
        refused(MIN, -1, MAX) { RestPolicy.Fixed(it) }
        refused(MIN, -1, MAX) { RestPolicy.BeachTennisCbt(floor = it) }
        assertEquals(0, RestPolicy.Fixed(0).after(MatchLength.SINGLE_SET, 0))
        refused(MIN, -1, 0, MAX) { ScheduleTask("A", it, setOf(1)) }
        refused(MIN, -1, MAX) { ScheduleTask("A", 30, setOf(1), restAfter = it) }
    }

    /** Horário não tem teto: "aberta sempre" e "já passou" são escritos com os extremos. */
    @Test
    fun scheduleAtTheEdges() {
        val always = listOf(CourtSlots(1, listOf(TimeWindow(MIN, MAX))))
        val a = ScheduleTask("A", 30, setOf(1), restAfter = 10)
        val b = ScheduleTask("B", 30, setOf(1))
        assertEquals(listOf(0, 40), Scheduler.plan(ScheduleRequest(listOf(a, b), always)).matches.map { it.start })
        // Sem jogo anterior, a busca começa em 0: horário negativo só vale para janela e bloqueio.
        assertEquals(0, Scheduler.plan(ScheduleRequest(listOf(a.copy(notBefore = MIN)), always, now = MIN)).matches.single().start)
        for (late in listOf(MAX, MAX - 29)) {
            val plan = Scheduler.plan(ScheduleRequest(listOf(a), always, now = late))
            assertEquals(listOf(RefusedMatch("A", ScheduleRefusal.COURTS_FULL)), plan.refused)
        }
        val last = Scheduler.plan(ScheduleRequest(listOf(a, b), always, now = MAX - 30))
        assertEquals(listOf(ScheduledMatch("A", 1, MAX - 30, MAX)), last.matches)
        val before = ScheduledMatch("A", 1, MAX - 5, MAX)
        val pinned = Scheduler.plan(ScheduleRequest(listOf(a, b), always, fixed = listOf(before)))
        assertEquals(0, pinned.matches.first { it.id == "B" }.start)
    }

    @Test
    fun dayEstimate() {
        val courts = listOf(CourtSlots(1, listOf(TimeWindow(480, 1080))))
        fun of(entrants: Int = 8, minutes: Int = 30, rest: Int = 0, minimum: Int = 2, limit: Int = 16, slots: List<CourtSlots> = courts, load: FormatLoad = FormatLoad(7, 3)) =
            DayEstimate.of(entrants, minutes, rest, slots, minimum, limit) { load }
        refused(MIN, -1, 0, MAX) { of(entrants = it) }
        refused(MIN, -1, 0, MAX) { of(minutes = it) }
        refused(MIN, -1, MAX) { of(rest = it) }
        refused(MIN, -1, 0) { of(minimum = it) }
        refused(EngineLimits.MAX_ENTRANTS + 1, MAX) { of(limit = it) }
        for (nothing in listOf(MIN, 0)) assertEquals(0, of(limit = nothing).maxEntrants)
        refused(MIN, -1) { FormatLoad(it, 0) }
        refused(MIN, -1) { FormatLoad(0, it) }

        val huge = of(load = FormatLoad(MAX, MAX), minutes = EngineLimits.MAX_MINUTES)
        assertEquals(MAX, huge.neededMinutes)
        assertEquals(false, huge.fits)
        val crowded = of(load = FormatLoad(MAX, MAX))
        assertEquals(MAX, crowded.usage)
        assertEquals(false, crowded.fits)
        val open = of(slots = listOf(CourtSlots(1, listOf(TimeWindow(MIN, MAX)))))
        assertEquals(MAX, open.availableMinutes)
        assertEquals(true, open.fits)
        assertEquals(16, open.maxEntrants)
    }

    @Test
    fun circuit() {
        val results = listOf(CircuitResult(1, 1, 0, 100, Finish.CHAMPION))
        refused(MIN, -1, 0) { CircuitRanking.compute(results, CircuitWindow.Rolling52Weeks, 1, best = it) }
        assertEquals(1, CircuitRanking.compute(results, CircuitWindow.Rolling52Weeks, 1, best = MAX).size)
        refused(MIN, -1) { CircuitWindow.LastEvents(it) }
        assertEquals(emptyList(), CircuitRanking.compute(results, CircuitWindow.LastEvents(0), 1))
        assertEquals(1, CircuitRanking.compute(results, CircuitWindow.LastEvents(MAX), 1).size)
        val old = listOf(CircuitResult(1, 1, MIN, 100, Finish.CHAMPION))
        assertEquals(emptyList(), CircuitRanking.compute(old, CircuitWindow.Rolling52Weeks, MAX))
        refused(MIN, -1) { CircuitPoints.FCT_400.weighted(it) }
        assertEquals(0, CircuitPoints.FCT_400.weighted(0).champion)
        assertEquals(MAX, CircuitPoints.FCT_400.weighted(MAX).champion)
    }
}
