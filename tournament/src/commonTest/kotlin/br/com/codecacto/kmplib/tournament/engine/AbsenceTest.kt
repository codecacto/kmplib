package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AbsenceTest {
    private val scoring = ScoringPresets.BEACH_TENNIS_GROUP
    private val rules = RankingPresets.SUPER_INDIVIDUAL
    private val table = Rotation.perfect(range(8)).flatMap { it.games }

    /** A dupla de menor soma vence por 6 a 3. */
    private fun played(game: PairGame): Encounter =
        if (game.sideA.sum() < game.sideB.sum()) Rotation.encounter(game, 6, 3) else Rotation.encounter(game, 3, 6)

    private fun rank(games: List<Encounter>, by: RankingRules = rules) = Ranking.compute(RankingInput(range(8), games), by)

    // ---- Rodízio individual -------------------------------------------------------------------

    @Test
    fun oneWalkoverAnnulsOnlyThatMatch() {
        val index = table.indices.last { 1L in table[it].players }
        val before = table.map(::played)
        val after = before.toMutableList().also { it[index] = Rotation.walkover(table[index], setOf(1), scoring) }
        val old = rank(before).associateBy { it.participantId }
        val new = rank(after)
        val partner = (if (1L in table[index].sideA) table[index].sideA else table[index].sideB).single { it != 1L }

        for (row in new) {
            val expected = if (row.participantId == 1L || row.participantId !in table[index].players) 7 else 6
            assertEquals(expected, row.played, "atleta ${row.participantId}")
            assertFalse(row.excluded)
        }
        // Quem faltou guarda o que ganhou e perde só aquele jogo; o parceiro não leva derrota por ele.
        val absent = new.single { it.participantId == 1L }
        val hadWon = before[index].winner == (if (1L in table[index].sideA) Side.A else Side.B)
        assertEquals(old.getValue(1).wins - (if (hadWon) 1 else 0), absent.wins)
        assertEquals(7, absent.wins + absent.losses)
        val left = new.single { it.participantId == partner }
        assertEquals(old.getValue(partner).losses - (if (old.getValue(partner).wins == left.wins) 1 else 0), left.losses)
        assertTrue(new.first().explanation.first().perMatch)
        assertFalse(rank(before).first().explanation.first().perMatch)

        val preview = Ranking.preview(RankingInput(range(8), before.filterIndexed { i, _ -> i != index }), RankingInput(range(8), after), rules)
        assertEquals(emptyList(), preview.lostResults)
        assertEquals(listOf(1L), preview.standings.filter { it.before.played != it.after.played }.map { it.participantId })
        assertEquals(new.ids(), preview.after.ids())
    }

    /** Com a política antiga, um W.O. tirava dos outros quase tudo o que jogaram; a prévia conta quais jogos. */
    @Test
    fun previewShowsWhatTheStrictPolicyWouldTake() {
        val strict = rules.copy(absence = AbsencePolicy.ANNUL_ALL)
        val index = table.indices.last { 1L in table[it].players }
        val before = table.map(::played).filterIndexed { i, _ -> i != index }
        val after = before + Rotation.walkover(table[index], setOf(1))
        val preview = Ranking.preview(RankingInput(range(8), before), RankingInput(range(8), after), strict)
        assertEquals(before.indices.filter { 1L in before[it].sideA + before[it].sideB }, preview.lostResults)
        assertTrue(preview.standings.size > 1)
    }

    @Test
    fun leavingEarlyWithAPerfectRecordDoesNotWin() {
        val mine = table.indices.filter { 1L in table[it].players }
        val left = table.mapIndexed { i, game ->
            when (i) {
                mine.first() -> if (1L in game.sideA) Rotation.encounter(game, 6, 3) else Rotation.encounter(game, 3, 6)
                in mine -> Rotation.walkover(game, setOf(1), scoring)
                else -> played(game)
            }
        }
        val rows = rank(left)
        assertTrue(1L !in rows.ids().take(4))
        assertEquals(1 to 6, rows.single { it.participantId == 1L }.let { it.wins to it.losses })
        assertTrue(rows.filter { it.participantId != 1L }.all { it.played in 4..5 })

        // Com atestado: derrota sem custo de games. Desclassificado: fora da disputa, mas o que jogou vale.
        val excused = rank(left.map { if (it.ending == MatchEnding.WALKOVER) it.copy(ending = MatchEnding.EXCUSED_WITHDRAWAL) else it })
        assertEquals(3, excused.single { it.participantId == 1L }.totals.unitsLost)
        val out = rank(left.map { if (it.ending == MatchEnding.WALKOVER) it.copy(ending = MatchEnding.DISQUALIFICATION) else it })
        assertTrue(out.last().excluded && out.last().wins == 1)
        assertEquals(1L, out.last().participantId)
        assertEquals(rows.filter { it.participantId != 1L }.ids(), out.dropLast(1).ids())
    }

    @Test
    fun unknownAbsenteeAndCancelledMatchCountForNobody() {
        val game = table[0]
        fun row(encounter: Encounter) = rank(listOf(encounter) + table.drop(1).map(::played)).filter { it.participantId in game.players }.map { it.played }
        val unknown = Encounter(game.sideA, game.sideB, Side.A, ending = MatchEnding.WALKOVER)
        assertEquals(listOf(6, 6, 6, 6), row(unknown))
        assertEquals(listOf(6, 6, 6, 6), row(unknown.copy(winner = null, ending = MatchEnding.CANCELLED)))
        val both = Rotation.walkover(game, setOf(game.a1, game.b1))
        assertEquals(MatchEnding.DOUBLE_WALKOVER, both.ending)
        assertEquals(listOf(6, 6, 7, 7), row(both).sorted())
        assertFailsWith<IllegalArgumentException> { Rotation.walkover(game, emptySet()) }
        assertFailsWith<IllegalArgumentException> { unknown.copy(absent = setOf(game.a1)) }
        assertFailsWith<IllegalArgumentException> { played(game).copy(absent = setOf(game.a1)) }
    }

    @Test
    fun americanoAveragesWithRests() {
        val games = listOf(
            Encounter.of(listOf(1, 2), listOf(3, 4), 16, 8),
            Encounter(listOf(1, 3), listOf(2, 5), Side.A, ending = MatchEnding.WALKOVER, absent = setOf(5)),
        )
        val rows = Ranking.compute(RankingInput(range(5), games, rests = mapOf(1L to 1)), RankingPresets.AMERICANO)
        val values = rows.first().explanation.first()
        assertEquals(Metric.POINTS to true, values.metric to values.perMatch)
        // 1 e 2 fizeram a mesma média: a folga compensada do 1 não o empurra.
        assertEquals(values.values[1L], values.values[2L])
        assertEquals(5L, rows.last().participantId)
    }

    @Test
    fun substituteTakesTheSeat() {
        val rounds = Rotation.perfect(range(9))
        val changed = Rotation.substitute(rounds, leaving = 4, entering = 99)
        assertEquals(rounds.flatMap { r -> r.games.flatMap { it.players } + r.resting }.map { if (it == 4L) 99 else it },
            changed.flatMap { r -> r.games.flatMap { it.players } + r.resting })
        assertFailsWith<IllegalArgumentException> { Rotation.substitute(rounds, 50, 99) }
        assertFailsWith<IllegalArgumentException> { Rotation.substitute(rounds, 1, 2) }
    }

    // ---- Placar do W.O. no formato do jogo -----------------------------------------------------

    /** Torneio real: perdeu um jogo por 14-18 14-18 e venceu o outro por W.O. O saldo é +28, não +10. */
    @Test
    fun walkoverCountsEverySetNeededToWin() {
        val bestOfThree = SportRankings.FOOTVOLLEY.withScoring(ScoringPresets.FOOTVOLLEY_FINALS)
        fun balance(rules: RankingRules, lost: Encounter) = Ranking.compute(
            RankingInput(range(3), listOf(lost, Encounter(listOf(1), listOf(3), Side.A, null, MatchEnding.WALKOVER))), rules,
        ).first { it.participantId == 1L }.totals
        assertEquals(SheetTotals(2, 2, 64, 36), balance(bestOfThree, set(1, 2, 14 to 18, 14 to 18)))
        assertEquals(SheetTotals(1, 1, 32, 18), balance(SportRankings.FOOTVOLLEY.withScoring(ScoringPresets.FOOTVOLLEY_GROUP), set(1, 2, 14 to 18)))

        // Em cascata: 3 já tinha vencido 2 e perdido de 1; ao faltar com 4, os três viram o placar cheio.
        val played = listOf(set(3, 2, 18 to 10, 18 to 10), set(1, 3, 18 to 16, 18 to 16), Encounter(listOf(4), listOf(3), Side.A, null, MatchEnding.WALKOVER))
        for ((target, sets) in listOf(18 to 2, 18 to 1, 15 to 2, 21 to 2, 21 to 1)) {
            val scoring = ScoringRules.PointSets(sets, target, decidingSetPoints = minOf(target, 15))
            for (base in listOf(SportRankings.FOOTVOLLEY, RankingPresets.FOOTVOLLEY)) {
                val rows = Ranking.compute(RankingInput(range(4), played), base.withScoring(scoring)).associateBy { it.participantId }
                for (id in listOf(1L, 2L, 4L)) assertEquals(SheetTotals(sets, 0, sets * target, 0), rows.getValue(id).totals, "$target x $sets")
                assertEquals(SheetTotals(0, 3 * sets, 0, 3 * sets * target), rows.getValue(3).totals)
            }
        }
    }

    /** Todo esporte de sets: o W.O. e a desclassificação valem o alvo do set em cada set necessário para vencer. */
    @Test
    fun walkoverFollowsTheFormatInEverySetSport() {
        val gameSets = listOf(SportRankings.TENNIS, SportRankings.TENNIS_KIDS, SportRankings.BEACH_TENNIS, SportRankings.PADEL, SportRankings.PADEL_FIP)
        val pointSets = listOf(
            SportRankings.PICKLEBALL, SportRankings.TABLE_TENNIS, SportRankings.BADMINTON, SportRankings.SQUASH, SportRankings.FOOTVOLLEY,
            SportRankings.VOLLEYBALL, SportRankings.VOLLEYBALL_CBV, SportRankings.VOLLEYBALL_BEST_OF_THREE, SportRankings.OTHER,
        )
        val cases = listOf(
            gameSets to listOf(
                ScoringPresets.BEACH_TENNIS_GROUP to (1 to 6), ScoringPresets.BEACH_TENNIS_PRO_SET to (1 to 8),
                ScoringPresets.BEACH_TENNIS_SHORT_SETS to (2 to 8), ScoringPresets.TENNIS to (2 to 12), ScoringPresets.PADEL to (2 to 12),
            ),
            pointSets to listOf(
                ScoringPresets.pickleballSingleGame(15) to (1 to 15), ScoringPresets.PICKLEBALL to (2 to 22), ScoringPresets.TABLE_TENNIS to (3 to 33),
                ScoringPresets.TABLE_TENNIS_BEST_OF_SEVEN to (4 to 44), ScoringRules.PointSets(2, 11) to (2 to 22), ScoringPresets.BADMINTON to (2 to 42),
                ScoringPresets.VOLLEYBALL to (3 to 75), ScoringPresets.VOLLEYBALL_AMATEUR to (2 to 50), ScoringRules.PointSets(1, 25) to (1 to 25),
            ),
        )
        fun totals(rules: RankingRules, ending: MatchEnding) =
            Ranking.compute(RankingInput(range(2), listOf(Encounter(listOf(1), listOf(2), Side.A, null, ending))), rules).associate { it.participantId to it.totals }
        for ((sports, formats) in cases) for (sport in sports) for ((scoring, expected) in formats) {
            val (sets, units) = expected
            // Onde a norma anula os jogos do ausente, vale quando o organizador escolhe manter o jogado.
            val kept = sport.copy(withdrawal = null).withAbsence(AbsencePolicy.STANDARD_SCORE).withScoring(scoring)
            for (ending in listOf(MatchEnding.WALKOVER, MatchEnding.DISQUALIFICATION)) {
                assertEquals(mapOf(1L to SheetTotals(sets, 0, units, 0), 2L to SheetTotals(0, sets, 0, units)), totals(kept, ending), "$scoring")
            }
        }
        // Vôlei de praia: o vencedor leva os sets sem pontos; o ausente, o máximo contra ele.
        for ((scoring, sets, units) in listOf(Triple(ScoringPresets.BEACH_VOLLEYBALL, 2, 42), Triple(ScoringPresets.beachVolleyballSingleSet(18), 1, 18))) {
            val rules = SportRankings.BEACH_VOLLEYBALL.withScoring(scoring)
            assertEquals(mapOf(1L to SheetTotals(sets, 0, 0, 0), 2L to SheetTotals(0, sets, 0, units)), totals(rules, MatchEnding.WALKOVER))
        }
        // Gols: o placar do W.O. é o do esporte. E a ordem das chamadas não importa.
        for (rules in listOf(SportRankings.FOOTBALL, SportRankings.HANDBALL, SportRankings.BASKETBALL)) assertEquals(rules, rules.withScoring(ScoringPresets.football()))
        val order = listOf(Metric.UNIT_DIFFERENCE, Metric.HEAD_TO_HEAD)
        val scoring = ScoringPresets.FOOTVOLLEY_FINALS
        assertEquals(SportRankings.FOOTVOLLEY.withScoring(scoring).withTieBreakers(order), SportRankings.FOOTVOLLEY.withTieBreakers(order).withScoring(scoring))
    }

    // ---- Desempate escolhido ------------------------------------------------------------------

    @Test
    fun chosenTieBreakOrderIsFollowed() {
        // 1 e 2 com uma vitória cada: 1 tem mais saldo (6-0, 0-1 → +5), 2 tem mais games pró (7-5, 6-7 → +1).
        val games = listOf(units(1, 3, 6, 0), units(4, 1, 1, 0), units(2, 5, 7, 5), units(6, 2, 7, 6))
        fun first(order: List<Metric>) =
            Ranking.compute(RankingInput(range(6), games), rules.withTieBreakers(order)).ids().first { it <= 2 }
        assertEquals(1L, first(listOf(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR)))
        assertEquals(2L, first(listOf(Metric.UNITS_FOR, Metric.UNIT_DIFFERENCE)))

        val racket = RankingPresets.BEACH_TENNIS_CBT.withTieBreakers(listOf(Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.HEAD_TO_HEAD))
        assertEquals(
            listOf(Criterion(Metric.WINS), Criterion(Metric.UNIT_DIFFERENCE), Criterion(Metric.HEAD_TO_HEAD, Scope.AMONG_TIED, true)),
            racket.criteria,
        )
        assertFalse(racket.directWhenTwoRemain)
        for (order in listOf(emptyList(), listOf(Metric.WINS))) assertEquals(listOf(Criterion(Metric.WINS)), rules.withTieBreakers(order).criteria)
    }

    // ---- Prévia em grupo, liga e chave ----------------------------------------------------------

    /** O caso da revisão: o W.O. do último jogo tira uma vitória que OUTRO já tinha. */
    @Test
    fun previewListsTheWinTakenFromAThirdPlayer() {
        val plan = GroupStage.roundRobin(range(4))
        val all = plan.playAll { m ->
            // O 4 vence só o 1, e perde do 2 e do 3.
            val ids = m.pair().toList().filterNotNull()
            val winner = if (ids.toSet() == setOf(1L, 4L)) 4L else if (4L in ids) ids.first { it != 4L } else ids.min()
            MatchReport(m.match.id, if (m.home.participantId == winner) Side.A else Side.B, sheet = ScoreSheet.sets(if (m.home.participantId == winner) 6 to 3 else 3 to 6))
        }
        val last = plan.matches.last { Slot.Participant(4) in listOf(it.home, it.away) }
        val before = all.filter { it.matchId != last.id }
        val winner = if (last.home == Slot.Participant(4)) Side.B else Side.A
        val report = scoring.walkover(last.id, winner)
        val impact = plan.previewCorrection(before, last.id, report)
        assertTrue(impact.undone.isEmpty() && impact.changed.isEmpty())
        assertEquals(2, impact.lostResults.size)
        assertTrue(impact.lostResults.all { 4L in listOf(it.home, it.away) && it.winnerAfter == null && it.winnerBefore != null })
        val lostWin = impact.lostResults.first { it.winnerBefore != 4L }.winnerBefore!!
        assertEquals(1, impact.standings.single { it.participantId == lostWin }.let { it.before.wins - it.after.wins })
        assertTrue(impact.standings.single { it.participantId == 4L }.after.excluded)
        assertEquals(3, impact.after.annulled.size)

        // As outras políticas não tiram nada de ninguém, ou viram o resultado.
        for (absence in listOf(AbsencePolicy.STANDARD_SCORE, AbsencePolicy.ANNUL_MATCH)) {
            val context = StandingsContext(RankingPresets.BEACH_TENNIS_CBT.copy(absence = absence))
            val soft = plan.previewCorrection(before, last.id, report, context)
            assertTrue(soft.lostResults.isEmpty(), "$absence")
            assertTrue(soft.after.isFinished, "$absence")
        }
        val reverted = plan.previewCorrection(before, last.id, report, StandingsContext(RankingPresets.FOOTVOLLEY))
        assertTrue(reverted.lostResults.any { it.winnerBefore == 4L && it.winnerAfter != 4L && it.winnerAfter != null })
        assertFailsWith<IllegalArgumentException> { plan.previewCorrection(before, "X", null) }
    }

    @Test
    fun unplayedMatchesStopBeingNeeded() {
        val plan = GroupStage.roundRobin(range(4))
        val first = plan.matches.first { Slot.Participant(1) in listOf(it.home, it.away) }
        val impact = plan.previewCorrection(emptyList(), first.id, scoring.walkover(first.id, if (first.home == Slot.Participant(1)) Side.B else Side.A))
        assertEquals(2, impact.annulled.size)
        assertTrue(impact.annulled.all { id -> plan.matches.single { it.id == id }.let { Slot.Participant(1) in listOf(it.home, it.away) } })
    }

    @Test
    fun withdrawalCoversEveryRemainingMatch() {
        val plan = GroupStage.roundRobin(range(5))
        val football = StandingsContext(RankingPresets.FOOTBALL_CBF)
        val some = plan.playAll(football).filter { r -> plan.matches.single { it.id == r.matchId }.round <= 2 }
        val out = plan.previewWithdrawal(some, 1, scoring = ScoringPresets.football(), context = football)
        val own = plan.matches.filter { Slot.Participant(1) in listOf(it.home, it.away) }.map { it.id }
        assertEquals(own.toSet() - some.map { it.matchId }.toSet(), out.reports.map { it.matchId }.toSet())
        assertTrue(out.reports.all { it.ending == MatchEnding.WALKOVER && it.standingSheet != null })
        assertEquals(some.size + out.reports.size, out.impact.results.size)
        assertTrue(out.impact.lostResults.isEmpty())
        // Anulando tudo, um W.O. basta: os outros jogos dele deixam de ser precisos.
        val strict = plan.previewWithdrawal(some, 1, MatchEnding.DISQUALIFICATION)
        assertEquals(1, strict.reports.size)
        assertEquals(MatchEnding.DISQUALIFICATION, strict.reports.single().ending)
        assertTrue(strict.impact.lostResults.isNotEmpty() && strict.impact.annulled.isNotEmpty())

        val abandoned = League.abandon(plan, some, 1, LeagueAbandonment.ANNUL)
        val league = plan.previewResults(some, abandoned, football)
        assertEquals(abandoned.toSet(), league.results.toSet())
        assertTrue(league.standings.isNotEmpty())
        assertFailsWith<IllegalArgumentException> { plan.previewWithdrawal(some, 99) }
        assertFailsWith<IllegalArgumentException> { plan.previewWithdrawal(some, 1, MatchEnding.RETIREMENT) }
    }

    @Test
    fun withdrawalFollowsTheBracket() {
        val double = Brackets.doubleElimination(Draw.ordered(range(4).map { Slot.Participant(it) }))
        val out = double.previewWithdrawal(emptyList(), 1)
        assertEquals(1, out.reports.size)
        val results = double.playAll()
        val state = double.resolve(results)
        val final = state.matches.last { it.state == MatchState.DONE }
        val impact = double.previewWithdrawal(results.filter { it.matchId != final.match.id }, final.home.participantId!!).impact
        assertNotEquals(state.placements(), impact.after.placements())
        val single = Brackets.singleElimination(Draw.ordered(range(4).map { Slot.Participant(it) }))
        val half = listOf(lowerWins(single.resolve(emptyList()).matches.first()))
        val finalist = single.resolve(half).matches.first().winner!!
        assertEquals(listOf(single.matches.last().id), single.previewWithdrawal(half, finalist).waiting)
    }

    // ---- Colocação final ------------------------------------------------------------------------

    @Test
    fun everyoneHasAFinalPlace() {
        for (n in 6..20) for (options in listOf(GroupStageOptions(), GroupStageOptions(thirdPlace = true), GroupStageOptions(silverBracket = true, qualifiersPerGroup = 1),
            GroupStageOptions(modifiedGroupsOfFour = true), GroupStageOptions(consolation = ConsolationMode.FIRST_MATCH_LOSERS))) {
            val plan = GroupStage.withKnockout(GroupStage.snake(range(n), GroupStage.sizes(n)), options)
            val final = plan.resolve(plan.playAll()).finalPlacements()
            assertEquals(range(n), final.flatMap { it.participants }.sorted(), "n=$n $options")
            var next = 1
            for (placement in final) {
                assertEquals(next, placement.from, "n=$n $options")
                assertEquals(placement.participants.size, placement.to - placement.from + 1)
                next = placement.to + 1
            }
        }
    }

    @Test
    fun groupLeaversAreOrderedByPlaceAndCampaign() {
        val plan = GroupStage.withKnockout(listOf(listOf(1, 4, 5), listOf(2, 3, 6)), GroupStageOptions(qualifiersPerGroup = 2))
        // O 6 perde por menos que o 5.
        val results = plan.playAll { m ->
            val (home, away) = m.pair()
            val score = if (6L in listOf(home, away)) 6 to 5 else 6 to 2
            val homeWins = home!! < away!!
            MatchReport(m.match.id, if (homeWins) Side.A else Side.B, sheet = ScoreSheet.sets(if (homeWins) score else score.second to score.first))
        }
        val final = plan.resolve(results).finalPlacements()
        assertEquals(listOf(Placement(5, 5, listOf(6)), Placement(6, 6, listOf(5))), final.takeLast(2))
        // Empatados até o sorteio dividem a posição; antes de os grupos acabarem, ninguém de fora aparece.
        val even = plan.playAll()
        assertEquals(Placement(5, 6, listOf(5, 6)), plan.resolve(even).finalPlacements().last().let { it.copy(participants = it.participants.sorted()) })
        assertEquals(emptyList(), plan.resolve(even.take(3)).finalPlacements())
        // Excluído fecha a lista, e a liga também tem colocação.
        val league = GroupStage.roundRobin(range(4))
        val first = league.matches.first { it.home == Slot.Participant(1) || it.away == Slot.Participant(1) }
        val out = scoring.walkover(first.id, if (first.home == Slot.Participant(1)) Side.B else Side.A)
        val state = league.resolve(league.playAll(start = listOf(out)))
        assertEquals(Placement(4, 4, listOf(1)), state.finalPlacements().last())
        assertEquals(4, state.finalPlacements().size)
    }
}
