package br.com.codecacto.kmplib.tournament.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class LeagueRoundsTest {

    /** O caso da revisão: 3 rodadas com 6 inscritos geravam os 15 jogos do todos contra todos. */
    @Test
    fun roundsLimitTheTable() {
        val plan = GroupStage.roundRobin(range(6), rounds = 3)
        assertEquals(9, plan.matches.size)
        val games = plan.matches.flatMap { listOf(it.home, it.away) }.groupingBy { it }.eachCount()
        assertEquals(setOf(3), games.values.toSet())
        assertEquals(GroupStage.roundRobin(range(6)).matches.filter { it.round <= 3 }, plan.matches)
        assertEquals(true, plan.resolve(plan.playAll()).isFinished)
        for (n in 2..12) for (double in listOf(false, true)) {
            val total = Berger.roundCount(n, double)
            assertEquals(total, GroupStage.roundRobin(range(n), double).matches.maxOf { it.round })
            assertEquals(GroupStage.roundRobin(range(n), double), GroupStage.roundRobin(range(n), double, rounds = total))
            assertFailsWith<IllegalArgumentException> { GroupStage.roundRobin(range(n), double, rounds = total + 1) }
        }
        assertFailsWith<IllegalArgumentException> { GroupStage.roundRobin(range(6), rounds = 0) }
        assertFailsWith<IllegalArgumentException> { GroupStage.roundRobin(range(6), decisiveMatchLast = true, rounds = 3) }
    }

    @Test
    fun calendarAndDeadlines() {
        val plan = GroupStage.roundRobin(range(5))
        val calendar = League.calendar(plan, firstDay = 100, daysPerRound = 7)
        assertEquals(listOf(100 to 106, 107 to 113, 114 to 120, 121 to 127, 128 to 134), calendar.map { it.firstDay to it.lastDay })
        assertEquals(range(5), calendar.flatMap { it.resting }.sorted())
        assertEquals(plan.matches.map { it.id }, calendar.flatMap { it.matchIds })

        val round = calendar[1]
        val results = plan.playAll().filter { it.matchId in round.matchIds }
        fun state(count: Int, today: Int, r: LeagueRound = round) = League.statusOf(r, results.take(count), today)
        assertEquals(LeagueRoundState.UPCOMING, state(0, 106).state)
        assertEquals(LeagueRoundState.OPEN, state(1, 106).state)
        assertEquals(LeagueRoundState.OPEN, state(1, 113).state)
        assertEquals(LeagueRoundStatus(LeagueRoundState.LATE, listOf(results[1].matchId), listOf(results[1].matchId)), state(1, 114))
        assertEquals(LeagueRoundState.DONE, state(2, 300).state)
        val postponed = round.copy(postponed = mapOf(results[1].matchId to 130))
        assertEquals(LeagueRoundState.OPEN, state(1, 130, postponed).state)
        assertEquals(LeagueRoundState.LATE, state(1, 131, postponed).state)
        assertFailsWith<IllegalArgumentException> { round.copy(postponed = mapOf("X" to 1)) }
        assertFailsWith<IllegalArgumentException> { round.copy(lastDay = 1) }
        assertFailsWith<IllegalArgumentException> { League.calendar(plan, 0, 0) }
        assertFailsWith<IllegalArgumentException> {
            League.calendar(GroupStage.withKnockout(listOf(range(3), listOf(4L, 5, 6))), 0)
        }
    }

    @Test
    fun tableAfterEachRound() {
        val plan = GroupStage.roundRobin(range(6))
        val results = plan.playAll()
        val tables = (1..5).map { League.tableAfter(plan, results, it) }
        tables.forEachIndexed { index, rows -> assertEquals(setOf(index + 1), rows.map { it.played }.toSet()) }
        assertEquals(plan.resolve(results).groups.single().rows, tables.last())
        assertFailsWith<IllegalArgumentException> { League.tableAfter(plan, results, 6) }
    }
}
