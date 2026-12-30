package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ScheduleTest {
    private val day = TimeWindow(8 * 60, 22 * 60)
    private fun courts(n: Int, vararg windows: TimeWindow) = List(n) { CourtSlots(it + 1L, windows.toList().ifEmpty { listOf(day) }) }
    private fun task(id: String, athletes: Set<Long>, minutes: Int = 30, rest: Int = 0, after: Set<String> = emptySet(), notBefore: Int = 0) =
        ScheduleTask(id, minutes, athletes, after, rest, notBefore)

    private fun hhmm(minutes: Int) = "${minutes / 60}h${(minutes % 60).toString().padStart(2, '0')}"
    private fun pairOf(entry: Long) = setOf(entry * 10 + 1, entry * 10 + 2)

    /** Exemplo conferido da especificação: 8 duplas, 2 quadras, das 8h às 13h35. */
    @Test
    fun eightPairsOnTwoCourts() {
        val plan = GroupStage.withKnockout(GroupStage.snake(range(8), listOf(4, 4)))
        val rest = RestPolicy.BeachTennisCbt()
        val group = ScoringPresets.BEACH_TENNIS_GROUP
        val knockout = ScoringPresets.BEACH_TENNIS_SHORT_SETS
        fun rules(m: PlanMatch) = if (m.stage == PlanStage.GROUP) group else knockout
        val tasks = Scheduler.tasksOf(
            plan, ::pairOf,
            minutesOf = { PlannedMinutes.of(rules(it)) },
            restOf = { rest.after(PlannedMinutes.lengthOf(rules(it)), PlannedMinutes.of(rules(it))) },
        )
        val schedule = Scheduler.plan(ScheduleRequest(tasks, courts(2)))
        assertEquals(15, schedule.matches.size)
        assertEquals("11h30", hhmm(schedule.matches.filter { it.id.startsWith("G") }.maxOf { it.end }))
        assertEquals(listOf("11h35", "11h35"), schedule.matches.filter { it.id.startsWith("M1") }.map { hhmm(it.start) })
        assertEquals("12h45", hhmm(schedule.matches.last().start))
        assertEquals("13h35", hhmm(schedule.end!!))
        assertValid(tasks, schedule, courts(2))
    }

    /** O mesmo atleta em duas categorias, com parceiros diferentes, nunca joga em duas quadras. */
    @Test
    fun conflictIsByAthleteNotByEntry() {
        val tasks = listOf(task("A", setOf(1, 2), rest = 20), task("B", setOf(1, 3), rest = 20), task("C", setOf(4, 5)))
        val schedule = Scheduler.plan(ScheduleRequest(tasks, courts(3)))
        val start = schedule.matches.associate { it.id to it.start }
        assertEquals(480, start["A"])
        assertEquals(480, start["C"])
        assertEquals(530, start["B"])
    }

    @Test
    fun twoCategoriesTogether() {
        val male = Brackets.singleElimination(Draw.ofIds(range(8)))
        val mixed = Brackets.doubleElimination(Draw.ofIds(range(6)))
        val tasks = Scheduler.tasksOf(male, ::pairOf, { 35 }, { 15 }, { "m:$it" }) +
            Scheduler.tasksOf(mixed, { setOf(it * 10 + 1, it * 10 + 5) }, { 35 }, { 15 }, { "x:$it" })
        val schedule = Scheduler.plan(ScheduleRequest(tasks, courts(3)))
        assertTrue(schedule.refused.isEmpty())
        assertValid(tasks, schedule, courts(3))
    }

    /** Vencedor e perdedor do mesmo jogo não são a mesma pessoa: as duas chaves andam juntas. */
    @Test
    fun oppositePathsDoNotConflict() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(8)), consolation = ConsolationMode.FIRST_MATCH_LOSERS)
        val tasks = Scheduler.tasksOf(plan, ::pairOf, { 30 }, { 10 })
        val schedule = Scheduler.plan(ScheduleRequest(tasks, courts(4)))
        val start = schedule.matches.associate { it.id to it.start }
        assertEquals(start["M2-1"], start["C1-1"])
        val certain = Scheduler.plan(ScheduleRequest(tasks.map { it.copy(conditions = emptyMap()) }, courts(4)))
        assertTrue(certain.end!! > schedule.end!!)
    }

    /** Antes de o grupo acabar ninguém sabe quem passa, mas cada um passa numa vaga só: as semifinais são juntas. */
    @Test
    fun knockoutAfterGroupsRunsInParallel() {
        val groups = GroupStage.snake(range(12), List(4) { 3 })
        for (order in CrossingOrder.entries) {
            val plan = GroupStage.withKnockout(groups, GroupStageOptions(order = order, silverBracket = true))
            val start = Scheduler.plan(ScheduleRequest(Scheduler.tasksOf(plan, ::pairOf, { 30 }), courts(6))).matches.associate { it.id to it.start }
            assertEquals(1, listOf("M1-1", "M1-2", "M1-3", "M1-4", "Mb1-1-1", "Mb1-1-2").map { start.getValue(it) }.toSet().size, "$order $start")
        }
        val thirds = GroupStage.withKnockout(groups.take(3), GroupStageOptions(qualifiersPerGroup = 2, bestOfNextPlace = 2, order = CrossingOrder.FIXED))
        val start = Scheduler.plan(ScheduleRequest(Scheduler.tasksOf(thirds, ::pairOf, { 30 }), courts(6))).matches.associate { it.id to it.start }
        assertEquals(1, (1..4).map { start.getValue("M1-$it") }.toSet().size)
    }

    @Test
    fun courtAndAthleteWindows() {
        val open = courts(1, TimeWindow(480, 520), TimeWindow(600, 700))
        val schedule = Scheduler.plan(
            ScheduleRequest(listOf(task("A", setOf(1)), task("B", setOf(2)), task("C", setOf(3))), open, mapOf(1L to listOf(TimeWindow(470, 640)))),
        )
        assertEquals(mapOf("B" to 480, "C" to 600, "A" to 640), schedule.matches.associate { it.id to it.start })
        assertEquals(700, Scheduler.plan(ScheduleRequest(listOf(task("A", setOf(1), notBefore = 700)), courts(1))).matches.single().start)
        assertFailsWith<IllegalArgumentException> { TimeWindow(10, 10) }
        assertFailsWith<IllegalArgumentException> { task("A", emptySet(), 0) }
    }

    @Test
    fun preferredAndAllowedCourts() {
        val tasks = listOf(task("A", setOf(1)).copy(preferredCourts = setOf(3)), task("B", setOf(2)).copy(allowedCourts = setOf(2)), task("C", setOf(3)))
        val schedule = Scheduler.plan(ScheduleRequest(tasks, courts(3)))
        assertEquals(mapOf("A" to 3L, "B" to 2L, "C" to 1L), schedule.matches.associate { it.id to it.courtId })
    }

    @Test
    fun whatDoesNotFitSaysWhy() {
        fun reason(request: ScheduleRequest, id: String = "X") = Scheduler.plan(request).refused.first { it.id == id }.reason
        val short = courts(1, TimeWindow(480, 545))
        val x = task("X", setOf(1))
        assertEquals(ScheduleRefusal.NO_COURT, reason(ScheduleRequest(listOf(x.copy(allowedCourts = setOf(9))), courts(1))))
        assertEquals(ScheduleRefusal.COURT_WINDOW_TOO_SHORT, reason(ScheduleRequest(listOf(x.copy(minutes = 90)), short)))
        assertEquals(ScheduleRefusal.COURTS_FULL, reason(ScheduleRequest(listOf(task("A", setOf(2)), task("B", setOf(3)), x), short)))
        assertEquals(ScheduleRefusal.REST, reason(ScheduleRequest(listOf(task("A", setOf(1), rest = 20), x), short)))
        assertEquals(ScheduleRefusal.ATHLETE_UNAVAILABLE, reason(ScheduleRequest(listOf(x), short, mapOf(1L to listOf(day)))))
        val busy = ScheduleRequest(listOf(task("A", setOf(1), 60), x), courts(2, TimeWindow(480, 545)))
        assertEquals(ScheduleRefusal.ATHLETE_BUSY, reason(busy))
        val both = busy.copy(unavailable = mapOf(1L to listOf(TimeWindow(540, 545))))
        assertEquals(ScheduleRefusal.ATHLETE_BUSY, reason(both))
        val chain = listOf(x.copy(minutes = 90), task("Y", setOf(2), after = setOf("X")), task("Z", setOf(3), after = setOf("Y")))
        val schedule = Scheduler.plan(ScheduleRequest(chain, short))
        assertEquals(listOf(ScheduleRefusal.COURT_WINDOW_TOO_SHORT, ScheduleRefusal.DEPENDENCY, ScheduleRefusal.DEPENDENCY), schedule.refused.map { it.reason })
        assertNull(schedule.end)
        assertEquals(ScheduleRefusal.BROKEN_DEPENDENCY, reason(ScheduleRequest(listOf(task("X", setOf(1), after = setOf("X"))), short)))
        assertEquals(ScheduleRefusal.BROKEN_DEPENDENCY, reason(ScheduleRequest(listOf(task("X", setOf(1), after = setOf("nada"))), short)))
        assertFailsWith<IllegalArgumentException> { Scheduler.plan(ScheduleRequest(listOf(x, x), short)) }
        assertFailsWith<IllegalArgumentException> { Scheduler.plan(ScheduleRequest(listOf(x), short + short)) }
    }

    /** Atraso no meio do dia: o que já foi jogado fica, o resto vai para a frente. */
    @Test
    fun replanKeepsWhatWasPlayed() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(8)))
        fun tasks(resolution: Resolution? = null) = Scheduler.tasksOf(plan, ::pairOf, { 30 }, { 10 }, resolution = resolution)
        val original = Scheduler.plan(ScheduleRequest(tasks(), courts(2)))
        val done = original.matches.filter { it.id.startsWith("M1") }.map { it.copy(start = it.start + 45, end = it.end + 45) }
        val results = done.map { MatchReport(it.id, Side.A) }
        val now = done.maxOf { it.end }
        val again = Scheduler.plan(ScheduleRequest(tasks(plan.resolve(results)), courts(2), fixed = done, now = now))
        for (match in done) assertTrue(match in again.matches)
        assertTrue(again.matches.filter { it !in done }.all { it.start >= now })
        assertEquals(7, again.matches.size)
        assertValid(tasks(plan.resolve(results)), again, courts(2))
        assertEquals(pairOf(1) + pairOf(5), tasks(plan.resolve(results)).first { it.id == "M2-1" }.athletes)
        // Jogo travado que nem está na lista ocupa a quadra do mesmo jeito.
        val blocked = Scheduler.plan(ScheduleRequest(listOf(task("A", setOf(1))), courts(1), fixed = listOf(ScheduledMatch("fora", 1, 480, 600))))
        assertEquals(600, blocked.matches.last().start)
    }

    @Test
    fun unneededExtraMatchLeavesTheSchedule() {
        val plan = Brackets.doubleElimination(Draw.ofIds(range(4)))
        val resolution = plan.resolve(plan.playAll())
        val tasks = Scheduler.tasksOf(plan, ::pairOf, { 30 }, resolution = resolution)
        assertTrue(tasks.none { it.id == "F2" })
        assertTrue(Scheduler.tasksOf(plan, ::pairOf, { 30 }).any { it.id == "F2" })
    }

    /** Torneios aleatórios: nenhuma regra dura é violada, e a mesma entrada dá a mesma agenda. */
    @Test
    fun randomTournamentsBreakNoRule() {
        val random = Random(20)
        for (n in 4..64 step 3) {
            val plans = listOf(
                Brackets.singleElimination(Draw.ofIds(range(n)), thirdPlace = true, consolation = ConsolationMode.FIRST_MATCH_LOSERS),
                Brackets.doubleElimination(Draw.ofIds(range(n))),
                GroupStage.withKnockout(GroupStage.snake(range(n), GroupStage.sizes(n)), GroupStageOptions(silverBracket = true)),
            )
            val tasks = Scheduler.tasksOf(plans[random.nextInt(3)], ::pairOf, { 20 + random.nextInt(4) * 5 }, { 5 * random.nextInt(4) })
            val open = courts(1 + random.nextInt(4), TimeWindow(480, 720), TimeWindow(780, 1320), TimeWindow(1920, 2760))
            val away = List(3) { (random.nextInt(n) + 1) * 10L + 1 }.associateWith { listOf(TimeWindow(500, 600)) }
            val request = ScheduleRequest(tasks, open, away)
            val schedule = Scheduler.plan(request)
            assertEquals(schedule, Scheduler.plan(request))
            assertEquals(tasks.size, schedule.matches.size + schedule.refused.size)
            assertValid(tasks, schedule, open, away)
        }
    }

    private fun assertValid(tasks: List<ScheduleTask>, schedule: Schedule, courts: List<CourtSlots>, away: Map<Long, List<TimeWindow>> = emptyMap()) {
        val byId = tasks.associateBy { it.id }
        val at = schedule.matches.associateBy { it.id }
        for (match in schedule.matches) {
            val task = byId.getValue(match.id)
            assertTrue(courts.first { it.id == match.courtId }.windows.any { it.start <= match.start && it.end >= match.end }, "fora da janela: ${match.id}")
            for (previous in task.dependsOn) assertTrue(at.getValue(previous).end <= match.start, "${match.id} antes de $previous")
            for (athlete in task.athletes) for (window in away[athlete].orEmpty()) assertFalse(window.start < match.end && window.end > match.start)
        }
        for (x in schedule.matches) for (y in schedule.matches) if (x.id < y.id) {
            val overlap = x.start < y.end && y.start < x.end
            assertFalse(overlap && x.courtId == y.courtId, "mesma quadra: ${x.id} ${y.id}")
            val (first, second) = if (x.start <= y.start) x to y else y to x
            val a = byId.getValue(first.id)
            val b = byId.getValue(second.id)
            val shared = a.athletes.filter { it in b.athletes && it !in a.conditions && it !in b.conditions }
            if (shared.isNotEmpty()) assertTrue(second.start - first.end >= a.restAfter, "descanso: ${first.id} ${second.id}")
        }
    }

    // ---- Descanso, duração e estimativa -------------------------------------------------------

    @Test
    fun restPolicies() {
        val cbt = RestPolicy.BeachTennisCbt()
        assertEquals(listOf(5, 20, 60, 90), listOf(cbt.after(MatchLength.SINGLE_SET, 35), cbt.after(MatchLength.SHORT_SETS, 50), cbt.after(MatchLength.FULL_MATCH, 80), cbt.after(MatchLength.SINGLE_SET, 95)))
        assertEquals(15, RestPolicy.BeachTennisCbt(floor = 15).after(MatchLength.SINGLE_SET, 30))
        assertEquals(listOf(30, 60, 90), listOf(60, 90, 91).map { RestPolicy.ByDuration.after(MatchLength.FULL_MATCH, it) })
        assertEquals(12, RestPolicy.Fixed(12).after(MatchLength.FULL_MATCH, 200))
    }

    @Test
    fun plannedMinutes() {
        val expected = mapOf(
            ScoringPresets.BEACH_TENNIS_GROUP to 35, ScoringPresets.BEACH_TENNIS_SHORT_SETS to 50, ScoringPresets.BEACH_TENNIS_PRO to 75,
            ScoringPresets.PADEL to 100, ScoringPresets.BEACH_TENNIS_PRO_SET to 50, ScoringRules.GameSets(gamesPerSet = 4) to 25,
            ScoringPresets.BEACH_VOLLEYBALL to 50, ScoringPresets.VOLLEYBALL to 100, ScoringPresets.FOOTVOLLEY_GROUP to 30,
            ScoringPresets.PICKLEBALL to 40, ScoringPresets.society() to 60, ScoringPresets.FUTSAL to 50, ScoringPresets.football() to 105,
            ScoringPresets.AMERICANO to 15, ScoringPresets.CHESS to 60, ScoringPresets.beachVolleyballSingleSet() to 30,
            ScoringPresets.pickleballSingleGame() to 30,
        )
        for ((rules, minutes) in expected) assertEquals(minutes, PlannedMinutes.of(rules), "$rules")
        assertEquals(MatchLength.SHORT_SETS, PlannedMinutes.lengthOf(ScoringPresets.BEACH_TENNIS_SHORT_SETS))
        assertEquals(MatchLength.FULL_MATCH, PlannedMinutes.lengthOf(ScoringPresets.PADEL))
        assertEquals(MatchLength.SHORT_SETS, PlannedMinutes.lengthOf(ScoringPresets.PICKLEBALL))
        assertEquals(MatchLength.FULL_MATCH, PlannedMinutes.lengthOf(ScoringPresets.FUTSAL))
        assertEquals(MatchLength.SINGLE_SET, PlannedMinutes.lengthOf(ScoringPresets.AMERICANO))
    }

    @Test
    fun loadComesFromTheRealTable() {
        assertEquals(FormatLoad(7, 3), FormatLoad.of(Brackets.singleElimination(Draw.ofIds(range(8)))))
        assertEquals(FormatLoad(15, 5), FormatLoad.of(GroupStage.withKnockout(GroupStage.snake(range(8), listOf(4, 4)))))
        assertEquals(FormatLoad(28, 7), FormatLoad.of(GroupStage.roundRobin(range(8))))
        assertEquals(FormatLoad(14, 7), FormatLoad.of(Rotation.perfect(range(8))))
        assertEquals(FormatLoad(5, 3), FormatLoad.of(Brackets.singleElimination(Draw.ofIds(range(6)))))
    }

    @Test
    fun doesItFitInMyDay() {
        val load = { n: Int -> if (n < 6) null else FormatLoad.of(GroupStage.withKnockout(GroupStage.snake(range(n), GroupStage.sizes(n)))) }
        val two = courts(2, TimeWindow(480, 840))
        val estimate = DayEstimate.of(8, 40, 5, two, minimum = 6, limit = 32, loadOf = load)
        assertTrue(estimate.fits)
        assertEquals(15, estimate.load.matches)
        assertEquals(8 * 40, estimate.neededMinutes)
        assertEquals(360, estimate.availableMinutes)
        assertEquals(83, estimate.usage)
        assertFalse(estimate.tight)
        assertEquals(10, estimate.maxEntrants)
        val tight = DayEstimate.of(8, 42, 5, two, minimum = 6, limit = 32, loadOf = load)
        assertTrue(tight.fits && tight.tight)
        val none = DayEstimate.of(8, 40, 5, courts(1, TimeWindow(480, 600)), minimum = 6, limit = 32, loadOf = load)
        assertTrue(!none.fits && !none.tight && none.maxEntrants == 0)
        val closed = DayEstimate.of(8, 40, 5, emptyList(), minimum = 6, limit = 10, loadOf = load)
        assertEquals(listOf(0, 0, 0), listOf(closed.availableMinutes, closed.usage, closed.maxEntrants))
        // Muitas quadras não encurtam o caminho do campeão.
        val path = DayEstimate.of(8, 60, 60, courts(20, TimeWindow(480, 720), TimeWindow(500, 700)), minimum = 6, limit = 8, loadOf = load)
        assertFalse(path.fits)
        assertFailsWith<IllegalArgumentException> { DayEstimate.of(3, 40, 5, two, loadOf = load) }
    }

    // ---- Circuito -----------------------------------------------------------------------------

    private fun result(athlete: Long, event: Long, day: Int, finish: Finish) = CircuitResult(athlete, event, day, CircuitPoints.FCT_400.of(finish), finish)

    @Test
    fun seasonWithTwoBestResults() {
        val results = listOf(result(1, 1, 0, Finish.CHAMPION), result(1, 2, 100, Finish.THIRD), result(1, 3, 200, Finish.FINALIST))
        val season = CircuitRanking.compute(results, CircuitWindow.Season(0, 364), 300, best = 2).single()
        assertEquals(640, season.points)
        assertEquals(784, season.totalWithoutDiscard)
        assertEquals(listOf(1L, 3L), season.counted.map { it.eventId })
        assertEquals(640, CircuitRanking.compute(results, CircuitWindow.Rolling52Weeks, 364, 2).single().points)
        assertEquals(384, CircuitRanking.compute(results, CircuitWindow.Rolling52Weeks, 365, 2).single().points)
        assertEquals(240, CircuitRanking.compute(results, CircuitWindow.LastEvents(1), 300).single().points)
        assertEquals(400, CircuitRanking.compute(results, CircuitWindow.Rolling52Weeks, 50).single().points)
        assertFailsWith<IllegalArgumentException> { CircuitRanking.compute(results + results, CircuitWindow.Rolling52Weeks, 300) }
        assertFailsWith<IllegalArgumentException> { CircuitRanking.compute(results, CircuitWindow.Rolling52Weeks, 300, 0) }
    }

    @Test
    fun circuitTieBreaks() {
        fun r(athlete: Long, event: Long, points: Int, finish: Finish, day: Int = event.toInt()) = CircuitResult(athlete, event, day, points, finish)
        val results = listOf(
            r(1, 1, 100, Finish.FINALIST), r(2, 2, 100, Finish.CHAMPION), r(3, 3, 60, Finish.THIRD), r(3, 4, 40, Finish.THIRD),
            r(4, 5, 50, Finish.THIRD), r(5, 5, 50, Finish.THIRD),
        )
        val rows = CircuitRanking.compute(results, CircuitWindow.Rolling52Weeks, 10)
        assertEquals(listOf(2L, 3, 1, 4, 5), rows.map { it.athleteId })
        assertEquals(listOf(1, 2, 3, 4, 4), rows.map { it.position })
        assertEquals(150, CircuitRanking.pairStrength(mapOf(1L to 150), listOf(1, 2)))
        assertEquals(600, CircuitPoints.FCT_400.weighted(150).champion)
        assertEquals(Finish.entries.map { CircuitPoints.ITF_1000.of(it) }, listOf(1000, 720, 576, 432, 216, 108, 54, 54))
        assertEquals(1, CircuitPoints.CBT_G1.groupStage)
    }

    @Test
    fun finishesComeFromTheBracket() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(6)))
        // O cabeça 1 folga e perde o primeiro jogo que disputa: paga a fase anterior.
        val results = listOf(
            MatchReport("M1-2", Side.A), MatchReport("M1-3", Side.B, MatchEnding.WALKOVER), MatchReport("M2-1", Side.B), MatchReport("M2-2", Side.B), MatchReport("M3-1", Side.B),
        )
        val finishes = CircuitRanking.finishes(plan, plan.resolve(results))
        assertEquals(mapOf(2L to Finish.CHAMPION, 5L to Finish.FINALIST, 1L to Finish.QUARTERFINAL, 6L to Finish.QUARTERFINAL, 4L to Finish.QUARTERFINAL), finishes)
        for (n in 2..64) {
            val big = Brackets.singleElimination(Draw.ofIds(range(n)), thirdPlace = true)
            val all = CircuitRanking.finishes(big, big.resolve(big.playAll()))
            assertEquals(range(n), all.keys.sorted())
            assertEquals(1, all.values.count { it == Finish.CHAMPION })
        }
    }

    @Test
    fun finishesOfGroupsAndLeague() {
        val plan = GroupStage.withKnockout(GroupStage.snake(range(8), listOf(4, 4)))
        val finishes = CircuitRanking.finishes(plan, plan.resolve(plan.playAll()))
        assertEquals(8, finishes.size)
        // Quem não entrou na chave é fase de grupos, mesmo com vitória.
        assertEquals(4, finishes.values.count { it == Finish.GROUP_STAGE })
        // Só um por grupo: a chave é a final, e ninguém dos grupos vira semifinalista.
        val small = GroupStage.withKnockout(GroupStage.snake(range(8), listOf(4, 4)), GroupStageOptions(qualifiersPerGroup = 1))
        val state = small.resolve(small.playAll())
        assertEquals(6, CircuitRanking.finishes(small, state).values.count { it == Finish.GROUP_STAGE })
        assertEquals(listOf(400, 240) + List(6) { 5 }, CircuitRanking.points(small, state, CircuitPoints.FCT_400).values.sortedDescending())
        val generous = CircuitPoints.FCT_400.copy(groupStage = 300)
        assertEquals(listOf(400) + List(7) { 240 }, CircuitRanking.points(small, state, generous).values.sortedDescending())
        // Terceiros e quartos comparados entre os grupos, com a explicação.
        assertEquals(setOf(1, 2, 3, 4), state.crossGroups.keys)
        assertTrue(state.crossGroups.getValue(3).rows.let { it.size == 2 && it[0].below?.participantId == it[1].participantId })
        val league = GroupStage.roundRobin(range(10))
        val all = CircuitRanking.finishes(league, league.resolve(league.playAll()))
        assertEquals(listOf(Finish.CHAMPION, Finish.FINALIST, Finish.THIRD, Finish.FOURTH) + List(6) { Finish.QUARTERFINAL }, range(10).map { all[it] })
    }

    /** Todo cabeça que perde na estreia depois do bye cai uma fase. */
    @Test
    fun byeIsNotAWonRound() {
        for (n in listOf(3, 5, 9, 17, 33)) {
            val plan = Brackets.singleElimination(Draw.ofIds(range(n)))
            val state = plan.resolve(plan.playAll { m -> MatchReport(m.match.id, if (m.home.participantId == 1L) Side.B else if (m.away.participantId == 1L) Side.A else lowerWins(m).winner) })
            val expected = mapOf(3 to Finish.FOURTH, 5 to Finish.QUARTERFINAL, 9 to Finish.ROUND_OF_16, 17 to Finish.ROUND_OF_32, 33 to Finish.ROUND_OF_32)
            assertEquals(expected[n], CircuitRanking.finishes(plan, state)[1], "n=$n")
        }
    }
}
