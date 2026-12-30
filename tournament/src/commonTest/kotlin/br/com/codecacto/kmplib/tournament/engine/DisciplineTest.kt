package br.com.codecacto.kmplib.tournament.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DisciplineTest {
    private val ana = 10L

    private fun card(yellow: Int = 0, red: Int = 0, goals: Int = 0, ban: Int? = null, athlete: Long = ana, team: Long = 1) =
        PlayerSheet(athlete, team, goals, yellow, red, ban)

    /** Jogo da equipe 1 contra a 2. */
    private fun match(id: Int, vararg players: PlayerSheet, phase: Int = 1, ending: MatchEnding? = MatchEnding.NORMAL, absent: Set<Long> = emptySet()) =
        MatchSheet("J$id", phase, listOf(1, 2), ending, players.toList(), absent)

    private fun DisciplineReport.ids() = suspensions.map { it.matchId }

    @Test
    fun redCardSuspendsTheNextMatch() {
        val report = Discipline.compute(listOf(match(1, card(red = 1)), match(2), match(3)))
        assertEquals(listOf(Suspension("J2", ana, 1, BanReason.RED_CARD, listOf("J1"), 1, 1, served = true, fielded = false)), report.suspensions)
        assertEquals(CardStatus(ana, 1, 0, 1, 0, oneFromBan = false, matchesOwed = 0), report.athletes.single())
        assertEquals(1, report.suspendedIn("J2").size)
        assertTrue(report.suspendedIn("J1").isEmpty())
    }

    @Test
    fun yellowsAccumulateAcrossMatches() {
        val games = listOf(match(1, card(1)), match(2, card(1)), match(3, card(1)), match(4), match(5))
        val report = Discipline.compute(games)
        assertEquals(listOf("J4"), report.ids())
        assertEquals(BanReason.YELLOW_ACCUMULATION to listOf("J1", "J2", "J3"), report.suspensions.single().let { it.reason to it.causes })
        assertTrue(Discipline.compute(games.take(2)).athletes.single().oneFromBan)
        assertEquals(listOf("J3"), Discipline.compute(games.filter { it.matchId != "J3" } .let { it.take(2) + match(3) }, DisciplineRules(yellowsForBan = 2)).ids())
        assertTrue(Discipline.compute(games, DisciplineRules(yellowsForBan = null)).ids().isEmpty())
    }

    @Test
    fun newPhaseResetsYellowsButNotBans() {
        val games = listOf(match(1, card(1)), match(2, card(1)), match(3, card(1), phase = 2), match(4, phase = 2))
        assertEquals(emptyList(), Discipline.compute(games).ids())
        assertEquals(1, Discipline.compute(games).athletes.single().yellowsInSeries)
        assertEquals(listOf("J4"), Discipline.compute(games, DisciplineRules(resetYellowsBetweenPhases = false)).ids())
        assertEquals(listOf("J2"), Discipline.compute(listOf(match(1, card(red = 1)), match(2, phase = 2))).ids())
    }

    @Test
    fun secondYellowIsOneSendingOff() {
        val games = listOf(match(1, card(1)), match(2, card(2)), match(3), match(4, card(1)), match(5))
        val report = Discipline.compute(games)
        assertEquals(listOf("J3" to BanReason.SECOND_YELLOW), report.suspensions.map { it.matchId to it.reason })
        assertEquals(2, report.athletes.single().yellowsInSeries)
        // Desligado, os dois amarelos contam na série.
        assertEquals(listOf("J3"), Discipline.compute(games, DisciplineRules(secondYellowSendsOff = false)).ids())
        // Amarelo e depois vermelho direto: o amarelo também conta.
        assertEquals(1, Discipline.compute(listOf(match(1, card(1, 1)))).athletes.single().yellowsInSeries)
    }

    @Test
    fun servedOnlyInAPlayedMatch() {
        val games = listOf(
            match(1, card(red = 1)), match(2, ending = MatchEnding.CANCELLED),
            match(3, ending = MatchEnding.WALKOVER, absent = setOf(2)), match(4), match(5),
        )
        fun served(rule: WalkoverServing, list: List<MatchSheet> = games) =
            Discipline.compute(list, DisciplineRules(walkover = rule)).suspensions.filter { it.served }.map { it.matchId }
        assertEquals(listOf("J4"), served(WalkoverServing.NEVER))
        assertEquals(listOf("J3"), served(WalkoverServing.PRESENT_TEAM))
        assertEquals(listOf("J3"), served(WalkoverServing.ALWAYS))
        val mine = games.map { if (it.matchId == "J3") it.copy(absentTeams = setOf(1)) else it }
        assertEquals(listOf("J4"), served(WalkoverServing.PRESENT_TEAM, mine))
        assertEquals(listOf("J3", "J4"), Discipline.compute(games).ids())
    }

    @Test
    fun longBansQueueAndCoverFutureMatches() {
        val games = listOf(
            match(1, card(1)), match(2, card(1)), match(3, card(1, 1, ban = 2)), match(4), match(5, ending = null), match(6, ending = null), match(7, ending = null),
            MatchSheet("X", 1, listOf(2, 3), null),
        )
        val report = Discipline.compute(games)
        assertEquals(listOf("J4", "J5", "J6"), report.ids())
        assertEquals(listOf(1 to 2, 2 to 2, 1 to 1), report.suspensions.map { it.number to it.of })
        assertEquals(listOf(true, false, false), report.suspensions.map { it.served })
        assertEquals(1, Discipline.compute(games.take(5)).athletes.single().matchesOwed)
        assertTrue(Discipline.compute(listOf(match(1, card(red = 1, ban = 0)), match(2))).ids().isEmpty())
    }

    @Test
    fun playingWhileSuspendedDoesNotServe() {
        val report = Discipline.compute(listOf(match(1, card(red = 1)), match(2, card()), match(3)))
        assertEquals(listOf(true to false, false to true), report.suspensions.map { it.fielded to it.served })
    }

    @Test
    fun offForSportsWithoutCards() {
        val report = Discipline.compute(listOf(match(1, card(red = 1)), match(2)), DisciplineRules.NONE)
        assertTrue(report.suspensions.isEmpty() && report.athletes.isEmpty())
        assertFailsWith<IllegalArgumentException> { DisciplineRules(yellowsForBan = 0) }
        assertFailsWith<IllegalArgumentException> { card(yellow = -1) }
        assertFailsWith<IllegalArgumentException> { match(1, card(), card()) }
        assertFailsWith<IllegalArgumentException> { match(1, card(team = 9)) }
        assertFailsWith<IllegalArgumentException> { Discipline.compute(listOf(match(1), match(1))) }
    }

    // ---- Artilharia ---------------------------------------------------------------------------

    private fun goals(id: Int, vararg players: PlayerSheet, attendance: Boolean = true) = match(id, *players).copy(attendance = attendance)

    @Test
    fun topScorers() {
        val games = listOf(
            goals(1, card(goals = 2, athlete = 1), card(goals = 1, athlete = 2), card(goals = 1, athlete = 3, yellow = 1), card(athlete = 4)),
            goals(2, card(athlete = 1), card(goals = 1, athlete = 3), card(goals = 1, athlete = 2, red = 1)),
            goals(3, card(goals = 2, athlete = 5, team = 2)),
            match(4, card(goals = 9, athlete = 4), ending = MatchEnding.CANCELLED),
        )
        val rows = TopScorers.rank(games)
        // Todos com 2 gols: 5 em 1 jogo; 1 sem cartão; 3 com amarelo; 2 com vermelho.
        assertEquals(listOf(5L, 1, 3, 2), rows.map { it.athleteId })
        assertEquals(listOf(1, 2, 3, 4), rows.map { it.position })
        assertEquals(listOf(1, 2, 2, 2), rows.map { it.matches })
        // Sem presença marcada, "menos jogos" não é confiável e não separa.
        val unmarked = games.map { it.copy(attendance = false) }
        assertEquals(listOf(1L to 1, 5L to 1, 3L to 3, 2L to 4), TopScorers.rank(unmarked).map { it.athleteId to it.position })
        val byTeam = TopScorers.rank(unmarked, listOf(ScorerCriterion.GOALS, ScorerCriterion.TEAM_POSITION), mapOf(2L to 1, 1L to 2))
        assertEquals(listOf(5L to 1, 1L to 2, 2L to 2, 3L to 2), byTeam.map { it.athleteId to it.position })
        assertTrue(TopScorers.rank(emptyList()).isEmpty())
    }
}
