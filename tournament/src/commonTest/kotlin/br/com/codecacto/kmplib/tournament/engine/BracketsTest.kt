package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BracketsTest {
    private fun Resolution.ranges(bracket: Int = 0) = placements(bracket).map { Triple(it.from, it.to, it.participants.sorted()) }
    private fun played(plan: CompetitionPlan, results: List<MatchReport>, stage: PlanStage) =
        plan.resolve(results).matches.filter { it.match.stage == stage && it.state == MatchState.DONE }

    /** T5. */
    @Test
    fun foldOrderMatchesTheOfficialPositions() {
        assertEquals(listOf(1, 4, 3, 2), Brackets.foldOrder(4))
        assertEquals(listOf(1, 8, 5, 4, 3, 6, 7, 2), Brackets.foldOrder(8))
        assertEquals(listOf(1, 16, 9, 8, 5, 12, 13, 4, 3, 14, 11, 6, 7, 10, 15, 2), Brackets.foldOrder(16))
        for (size in listOf(2, 4, 8, 16, 32, 64, 128)) {
            assertTrue(Brackets.foldOrder(size).chunked(2).all { it.sum() == size + 1 })
        }
        assertFailsWith<IllegalArgumentException> { Brackets.foldOrder(6) }
        assertFailsWith<IllegalArgumentException> { Brackets.bracketSize(1) }
    }

    @Test
    fun sixEntrantsHaveTwoByes() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(6)))
        val first = plan.matches.filter { it.round == 1 }
        assertEquals(
            listOf(1L to null, 5L to 4L, 3L to 6L, null to 2L), first.map { (it.home as? Slot.Participant)?.id to (it.away as? Slot.Participant)?.id },
        )
        assertEquals(5, plan.playableMatches.size)
        val done = plan.resolve(plan.playAll())
        assertTrue(done.isFinished)
        assertEquals(listOf(Triple(1, 1, listOf(1L)), Triple(2, 2, listOf(2L)), Triple(3, 4, listOf(3L, 4L)), Triple(5, 6, listOf(5L, 6L))), done.ranges())
        assertEquals(1L to 4L, done["M2-1"].pair())
        assertFailsWith<IllegalArgumentException> { done["X"] }
    }

    /** Todo n de 2 a 64: n − 1 jogos, um campeão, todos com posição, nenhum bye contra bye. */
    @Test
    fun singleEliminationForEverySize() {
        val random = Random(1)
        for (n in 2..64) for (third in listOf(false, true)) {
            val draw = BracketDraw.draw(range(n).map { Entrant(it, it.toInt()) }, seed = n.toLong())
            val plan = Brackets.singleElimination(draw, thirdPlace = third)
            assertTrue(plan.matches.none { it.home == Slot.Bye && it.away == Slot.Bye }, "n=$n")
            val results = plan.playAll(report = randomWins(random))
            assertEquals(n - 1 + if (third && n > 3) 1 else 0, results.size, "n=$n third=$third")
            val state = plan.resolve(results)
            assertTrue(state.isFinished)
            assertEquals(range(n), state.placements().flatMap { it.participants }.sorted())
            assertEquals(1, state.placements().first().participants.size)
            // As faixas emendam uma na outra.
            assertEquals(n, state.placements().fold(0) { end, p -> assertEquals(end + 1, p.from); p.to })
        }
    }

    @Test
    fun bestSeedsMeetLate() {
        for (n in 4..64) for (seed in 0L..5L) {
            val draw = BracketDraw.draw(range(n).map { Entrant(it, it.toInt()) }, seed = seed)
            val plan = Brackets.singleElimination(draw)
            val state = plan.resolve(plan.playAll())
            assertEquals(setOf(1L, 2L), state.placements().take(2).flatMap { it.participants }.toSet(), "final n=$n")
            // Os byes são dos melhores cabeças, mesmo com 3 e 4 sorteados.
            val byes = Brackets.bracketSize(n) - n
            val free = plan.matches.filter { it.isBye }.map { m -> (listOf(m.home, m.away).first { it != Slot.Bye } as Slot.Participant).id }
            val seeded = minOf(BracketDraw.officialSeedCount(Brackets.bracketSize(n)), byes).toLong()
            assertEquals(byes, free.size)
            assertTrue(free.containsAll((1L..seeded).toList()), "byes n=$n: $free")
        }
    }

    @Test
    fun drawModesAndReproducibility() {
        val entrants = range(16).map { Entrant(it, it.toInt()) }
        fun ids(draw: Draw) = draw.positions.map { (it as Slot.Participant).id }
        assertEquals(range(16), ids(BracketDraw.draw(entrants.shuffled(Random(1)), DrawOptions(DrawMode.FULL_RANKING), 9)))
        val drawn = BracketDraw.draw(entrants, seed = 9)
        assertEquals(drawn, BracketDraw.draw(entrants, seed = 9))
        assertEquals(listOf(1L, 2L), ids(drawn).take(2))
        assertEquals(setOf(3L, 4L), ids(drawn).subList(2, 4).toSet())
        assertTrue((0L..20).any { ids(BracketDraw.draw(entrants, seed = it)).subList(2, 4) == listOf(4L, 3L) })
        assertTrue((0L..20).any { ids(BracketDraw.draw(entrants, DrawOptions(DrawMode.PURE_DRAW), it)).first() != 1L })
        val eight = ids(BracketDraw.draw(entrants, DrawOptions(seedCount = 8), 3))
        assertEquals((5L..8).toSet(), eight.subList(4, 8).toSet())
        // Sem cabeça informada, ninguém é fixo.
        val none = BracketDraw.draw(range(5).map { Entrant(it) }, seed = 1)
        assertEquals(3, none.positions.count { it == Slot.Bye })
        assertEquals(listOf(2, 2, 4, 8, 16), listOf(4, 8, 16, 32, 64).map(BracketDraw::officialSeedCount))
        assertFailsWith<IllegalArgumentException> { BracketDraw.draw(listOf(Entrant(1)), seed = 0) }
        assertFailsWith<IllegalArgumentException> { BracketDraw.draw(listOf(Entrant(1), Entrant(1)), seed = 0) }
        assertFailsWith<IllegalArgumentException> { Draw(listOf(Slot.Bye, Slot.Bye, Slot.Bye)) }
    }

    @Test
    fun associationsAreKeptApartWhenPossible() {
        val options = DrawOptions(separateAssociations = true)
        for (seed in 0L..30L) {
            val entrants = range(16).map { Entrant(it, it.toInt().takeIf { s -> s <= 4 }, "club${it % 4}") }
            val draw = BracketDraw.draw(entrants, options, seed)
            assertEquals(emptyList(), draw.clashes)
            assertEquals(range(16), draw.positions.map { (it as Slot.Participant).id }.sorted())
        }
        val same = BracketDraw.draw(range(4).map { Entrant(it, association = "x") }, options, 1)
        assertEquals(2, same.clashes.size)
        assertEquals(setOf(PlanNote.ASSOCIATION_CLASH), Brackets.singleElimination(same).notes)
        assertTrue(BracketDraw.draw(range(4).map { Entrant(it) }, options, 1).clashes.isEmpty())
        // Com bye e cabeças: a troca não tira o bye de quem tem direito.
        val bye = BracketDraw.draw(range(13).map { Entrant(it, it.toInt(), "c${it % 3}") }, options, 4)
        val plan = Brackets.singleElimination(bye)
        val free = plan.matches.filter { it.isBye }.map { m -> (listOf(m.home, m.away).first { it != Slot.Bye } as Slot.Participant).id }
        assertEquals(setOf(1L, 2L, 3L), free.toSet())
    }

    // ---- Dupla eliminação ---------------------------------------------------------------------

    @Test
    fun doubleEliminationOfEightMatchesTheExample() {
        val plan = Brackets.doubleElimination(Draw.ofIds(range(8)))
        val results = plan.playAll()
        val state = plan.resolve(results)
        fun round(prefix: String) = state.matches.filter { it.match.id.startsWith(prefix) }.map { it.pair() }
        assertEquals(listOf(8L to 5L, 6L to 7L), round("L1"))
        assertEquals(listOf(5L to 3L, 6L to 4L), round("L2"))
        assertEquals(listOf(3L to 4L), round("L3"))
        assertEquals(listOf(3L to 2L), round("L4"))
        assertEquals(1L to 2L, state["F1"].pair())
        assertEquals(MatchState.NOT_NEEDED, state["F2"].state)
        assertEquals(14, results.size)
        assertEquals(
            listOf(listOf(1L), listOf(2L), listOf(3L), listOf(4L), listOf(5L, 6L), listOf(7L, 8L)), state.placements().map { it.participants.sorted() },
        )
        assertEquals(listOf(1, 2, 3, 4, 5, 7), state.placements().map { it.from })
    }

    @Test
    fun extraMatchOnlyWhenTheUnbeatenLoses() {
        val plan = Brackets.doubleElimination(Draw.ofIds(range(8)))
        val base = plan.playAll().filter { it.matchId != "F1" }
        val lost = base + MatchReport("F1", Side.B)
        assertEquals(MatchState.READY, plan.resolve(lost)["F2"].state)
        assertFalse(plan.resolve(lost).isFinished)
        assertEquals(listOf(2L), plan.resolve(lost + MatchReport("F2", Side.B)).placements().first().participants)
        assertEquals(listOf(1L), plan.resolve(lost + MatchReport("F2", Side.A)).placements().first().participants)
        // Quem não apareceu na final não ganha outra chance.
        val absent = plan.resolve(base + MatchReport("F1", Side.B, MatchEnding.WALKOVER))
        assertEquals(MatchState.NOT_NEEDED, absent["F2"].state)
        assertEquals(listOf(2L), absent.placements().first().participants)
        assertEquals(MatchState.WAITING, plan.resolve(emptyList())["F2"].state)
    }

    /** T6, ampliado: todo n de 3 a 64, com resultados aleatórios. */
    @Test
    fun doubleEliminationForEverySize() {
        val random = Random(6)
        for (n in 3..64) for (final in GrandFinal.entries) {
            val plan = Brackets.doubleElimination(Draw.ofIds(range(n)), final)
            val results = plan.playAll(report = randomWins(random))
            val state = plan.resolve(results)
            assertTrue(state.isFinished, "n=$n")
            assertTrue(results.size == 2 * n - 2 || (final == GrandFinal.EXTRA_MATCH && results.size == 2 * n - 1), "n=$n: ${results.size}")
            val losses = state.matches.mapNotNull { if (it.state == MatchState.DONE) it.loser else null }.groupingBy { it }.eachCount()
            val champion = state.placements().first().participants.single()
            for (id in range(n)) {
                if (id == champion) assertTrue((losses[id] ?: 0) <= 1) else assertTrue((losses[id] ?: 0) in 1..2, "n=$n id=$id")
            }
            assertEquals(range(n), state.placements().flatMap { it.participants }.sorted())
            assertEquals(n, state.placements().last().to)
        }
        assertFailsWith<IllegalArgumentException> { Brackets.doubleElimination(Draw.ofIds(range(2))) }
        assertEquals(Side.A, Brackets.doubleElimination(Draw.ofIds(range(4)), GrandFinal.ADVANTAGE).matches.last().advantage)
    }

    /** O cruzamento segura a revanche: sem permutar, a média seria 1,00 (8), 2,75 (16) e 6,18 (32). */
    @Test
    fun rematchesInTheLosersBracketAreRare() {
        val random = Random(3)
        for ((size, limit) in listOf(8 to 0.40, 16 to 0.60, 32 to 0.60, 64 to 0.60)) {
            val plan = Brackets.doubleElimination(Draw.ofIds(range(size)), GrandFinal.SINGLE)
            val runs = if (size == 64) 60 else 200
            var rematches = 0
            repeat(runs) {
                val state = plan.resolve(plan.playAll(report = randomWins(random)))
                val met = HashSet<Set<Long?>>()
                val beforeFinals = state.matches.filter { it.match.stage != PlanStage.GRAND_FINAL }.let { all ->
                    val lastLosers = all.last { it.match.stage == PlanStage.LOSERS }
                    all - lastLosers
                }
                for (match in beforeFinals) if (!met.add(setOf(match.home.participantId, match.away.participantId))) rematches++
            }
            assertTrue(rematches.toDouble() / runs < limit, "size=$size: ${rematches.toDouble() / runs}")
        }
    }

    // ---- Consolação ---------------------------------------------------------------------------

    @Test
    fun consolationOfEightMatchesTheExample() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(8)), consolation = ConsolationMode.FIRST_MATCH_LOSERS)
        val results = plan.playAll()
        assertEquals(10, results.size)
        val consolation = played(plan, results, PlanStage.CONSOLATION)
        assertEquals(listOf(8L to 5L, 6L to 7L, 5L to 6L), consolation.map { it.pair() })
        assertEquals(listOf(5L), plan.resolve(results).placements(1).first().participants)
        assertEquals(BracketKind.CONSOLATION, plan.brackets[1].kind)
    }

    /** Todo mundo joga pelo menos duas vezes, menos quem só teve bye e venceu, para todo n de 4 a 64. */
    @Test
    fun consolationGuaranteesTwoMatches() {
        val random = Random(8)
        for (n in 4..64) {
            val plan = Brackets.singleElimination(Draw.ofIds(range(n)), consolation = ConsolationMode.FIRST_MATCH_LOSERS)
            val state = plan.resolve(plan.playAll(report = randomWins(random)))
            assertTrue(state.isFinished)
            val games = state.matches.filter { it.state == MatchState.DONE }.flatMap { listOf(it.home.participantId, it.away.participantId) }
                .groupingBy { it }.eachCount()
            val walkedInConsolation = state.matches.filter { it.match.stage == PlanStage.CONSOLATION && it.state == MatchState.WALKED_THROUGH }.map { it.winner }
            for (id in range(n)) assertTrue((games[id] ?: 0) >= 2 || id in walkedInConsolation, "n=$n id=$id")
            // Ninguém entra na consolação depois de vencer um jogo.
            val entered = plan.brackets.getOrNull(1)?.entries.orEmpty().size
            assertTrue(entered >= 2 || n < 4)
        }
        assertEquals(1, Brackets.singleElimination(Draw.ofIds(range(2)), consolation = ConsolationMode.FIRST_MATCH_LOSERS).brackets.size)
    }

    @Test
    fun absentPairStaysOutOfTheConsolation() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(8)), consolation = ConsolationMode.FIRST_MATCH_LOSERS)
        val state = plan.resolve(listOf(MatchReport("M1-1", Side.A, MatchEnding.WALKOVER), MatchReport("M1-2", Side.B)))
        assertEquals(MatchState.WALKED_THROUGH, state["C1-1"].state)
        assertEquals(5L, state["C1-1"].winner)
    }

    @Test
    fun consolationOfAllRoundsPlaysForThirdPlace() {
        val random = Random(2)
        for (n in 4..64) {
            val plan = Brackets.singleElimination(Draw.ofIds(range(n)), consolation = ConsolationMode.ALL_ROUNDS)
            val results = plan.playAll(report = randomWins(random))
            assertEquals(n - 1 + n - 3, results.size, "n=$n")
            assertEquals(3, plan.resolve(results).placements()[2].let { if (it.participants.size == 1) it.from else -1 })
        }
        assertFailsWith<IllegalArgumentException> { Brackets.singleElimination(Draw.ofIds(range(4)), true, ConsolationMode.ALL_ROUNDS) }
    }

    @Test
    fun allPlacesGivesEachOneAPosition() {
        val random = Random(4)
        for (n in 2..64) {
            val plan = Brackets.allPlaces(Draw.ofIds(range(n)))
            val state = plan.resolve(plan.playAll(report = randomWins(random)))
            assertEquals((1..n).toList(), state.placements().map { it.from }, "n=$n")
            assertEquals(range(n), state.placements().map { it.participants.single() }.sorted())
        }
        assertEquals(12, Brackets.allPlaces(Draw.ofIds(range(8))).matches.size)
    }

    // ---- Desfechos e correção -----------------------------------------------------------------

    @Test
    fun doubleAbsenceLetsTheNextPass() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(4)))
        val state = plan.resolve(listOf(MatchReport("M1-1", null, MatchEnding.DOUBLE_WALKOVER), MatchReport("M1-2", Side.A)))
        assertEquals(MatchState.WALKED_THROUGH, state["M2-1"].state)
        assertEquals(listOf(3L), state.placements().first().participants)
        assertEquals(listOf(Placement(1, 1, listOf(3)), Placement(2, 2, listOf(2)), Placement(3, 4, listOf(1, 4))), state.placements())
        // A final continua na chave: passagem por ausência, não bye.
        assertTrue(state["M2-1"].vacated)
        val nobody = plan.resolve(listOf(nobody("M1-1"), nobody("M1-2")))
        assertEquals(MatchState.VOID, nobody["M2-1"].state)
        assertTrue(nobody["M2-1"].vacated)
        assertEquals(listOf(2 to 4), nobody.placements().map { it.from to it.to })
        // No circuito vale a fase: ela perdeu na semifinal.
        assertEquals(Finish.FOURTH, CircuitRanking.finishes(plan, state)[2L])
    }

    @Test
    fun whoPlayedComesBeforeWhoMissed() {
        val four = Draw.ofIds(range(4))
        val missed = listOf(nobody("M1-1"), MatchReport("M1-2", Side.A))
        for (plan in listOf(
            Brackets.singleElimination(four, thirdPlace = true),
            Brackets.singleElimination(four, consolation = ConsolationMode.ALL_ROUNDS),
            Brackets.singleElimination(four, consolation = ConsolationMode.FIRST_MATCH_LOSERS),
            Brackets.allPlaces(four),
        )) {
            val state = plan.resolve(plan.playAll(start = missed))
            assertTrue(state.isFinished)
            assertEquals(listOf(1 to 1, 2 to 2, 3 to 4), listOf(state.at(3), state.at(2), state.at(1)))
            // A final e o jogo dos perdedores ficam na chave.
            val open = state.matches.filter { it.state == MatchState.WALKED_THROUGH }
            assertEquals(2, open.size)
            assertTrue(open.all { it.vacated })
            val void = plan.resolve(listOf(nobody("M1-1"), nobody("M1-2")))
            assertTrue(void.placements().none { it.from == 1 } && void.matches.filter { it.state == MatchState.VOID }.all { it.vacated })
        }
        // Sem campeão, quem só venceu na consolação não vira 1º: 5 perdeu a 1ª rodada e abre em 2º.
        val five = Brackets.singleElimination(Draw.ofIds(range(5)), consolation = ConsolationMode.ALL_ROUNDS)
        val vacant = five.resolve(five.playAll { if (it.match.id.startsWith("M2")) nobody(it.match.id) else lowerWins(it) })
        assertEquals(listOf(Placement(2, 2, listOf(5)), Placement(3, 5, listOf(1, 4, 3, 2))), vacant.placements())
        // Quartas: os que perderam jogando vêm antes dos dois ausentes.
        val eight = Brackets.singleElimination(Draw.ofIds(range(8)))
        val quarters = eight.resolve(eight.playAll(start = listOf(nobody("M1-1"))))
        assertEquals(listOf(4 to 6, 7 to 8, 7 to 8), listOf(quarters.at(7), quarters.at(1), quarters.at(8)))
        assertTrue(quarters["M2-1"].vacated && !quarters["M3-1"].vacated)
        // Dupla eliminação: na chave de perdedores também.
        val double = Brackets.doubleElimination(Draw.ofIds(range(8)))
        val state = double.resolve(double.playAll(start = listOf(nobody("M1-1"))))
        assertEquals(listOf(6 to 6, 7 to 8, 7 to 8), listOf(state.placements().single { it.to == 6 }.let { it.from to it.to }, state.at(1), state.at(8)))
        assertEquals(setOf("M2-1", "L1-1", "L2-2"), state.matches.filter { it.vacated }.map { it.match.id }.toSet())
        val unbeaten = double.resolve(double.playAll().filter { it.matchId[0] == 'M' && it.matchId != "M3-1" }.let { double.playAll(start = it + nobody("M3-1")) })
        assertTrue(unbeaten["F1"].vacated && unbeaten["F1"].winner != null)
        assertEquals(MatchState.NOT_NEEDED, unbeaten["F2"].state)
    }

    /** Ausente por W.O. simples não passa à frente dos ausentes da outra semifinal; cancelado não é ausência. */
    @Test
    fun onlyAbsenceMovesBack() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(4)))
        val single = plan.resolve(listOf(nobody("M1-1"), MatchReport("M1-2", Side.A, MatchEnding.WALKOVER)))
        assertEquals(listOf(1 to 1, 2 to 4), single.placements().map { it.from to it.to })
        val cancelled = plan.resolve(listOf(MatchReport("M1-1", null, MatchEnding.CANCELLED), MatchReport("M1-2", Side.A)))
        assertEquals(listOf(1 to 1, 2 to 4), cancelled.placements().map { it.from to it.to })
        assertTrue(cancelled["M2-1"].vacated)
        // Sem ausência dupla, o W.O. simples divide a faixa como sempre.
        val normal = plan.resolve(listOf(MatchReport("M1-1", Side.A, MatchEnding.WALKOVER), MatchReport("M1-2", Side.A), MatchReport("M2-1", Side.A)))
        assertEquals(listOf(1 to 1, 2 to 2, 3 to 4), normal.placements().map { it.from to it.to })
    }

    @Test
    fun byesAreNeverVacated() {
        for (n in 3..33) for (plan in listOf(
            Brackets.singleElimination(Draw.ofIds(range(n)), thirdPlace = true),
            Brackets.singleElimination(Draw.ofIds(range(n)), consolation = ConsolationMode.ALL_ROUNDS),
            Brackets.singleElimination(Draw.ofIds(range(n)), consolation = ConsolationMode.FIRST_MATCH_LOSERS),
            Brackets.doubleElimination(Draw.ofIds(range(n))),
            Brackets.allPlaces(Draw.ofIds(range(n))),
        )) assertTrue(plan.resolve(plan.playAll()).matches.none { it.vacated }, "n=$n")
        // Consolação do primeiro jogo: quem já tinha vencido um jogo não iria para lá, nem perdendo por W.O.
        val six = Brackets.singleElimination(Draw.ofIds(range(6)), consolation = ConsolationMode.FIRST_MATCH_LOSERS)
        val absentLater = six.resolve(
            six.playAll { if (it.match.id.startsWith("M2")) lowerWins(it).copy(ending = MatchEnding.WALKOVER, sheet = null) else lowerWins(it) },
        )
        assertTrue(absentLater.matches.none { it.vacated })
        // Bye de um lado e ausência do outro: nunca houve jogo ali.
        val five = Brackets.doubleElimination(Draw.ofIds(range(5)))
        val real = five.matches.single { it.round == 1 && it.stage == PlanStage.MAIN && !it.isBye }
        val state = five.resolve(five.playAll(start = listOf(nobody(real.id))))
        assertTrue(state.matches.filter { it.match.id.startsWith("L1") }.none { it.vacated })
        assertTrue(state.matches.any { it.match.stage == PlanStage.LOSERS && it.vacated })
    }

    /** Trocar a ausência dupla pelo placar real reabre a final; o caminho de volta a fecha de novo. */
    @Test
    fun correctionReopensTheMatchWithoutOpponent() {
        for (plan in listOf(
            Brackets.singleElimination(Draw.ofIds(range(4))),
            Brackets.singleElimination(Draw.ofIds(range(4)), thirdPlace = true),
            Brackets.doubleElimination(Draw.ofIds(range(4))),
        )) {
            val missed = plan.playAll(start = listOf(nobody("M1-1"), MatchReport("M1-2", Side.A)))
            val fixed = plan.previewCorrection(missed, "M1-1", MatchReport("M1-1", Side.A))
            assertTrue("M2-1" in (fixed.changed + fixed.undone).map { it.matchId })
            assertEquals(MatchState.READY, fixed.after["M2-1"].state)
            assertTrue(fixed.after.matches.none { it.vacated })
            val played = plan.playAll(start = fixed.results)
            assertEquals(1 to 1, plan.resolve(played).at(1))
            val back = plan.previewCorrection(played, "M1-1", nobody("M1-1"))
            assertTrue("M2-1" in back.undone.map { it.matchId })
            assertTrue(back.after["M2-1"].vacated)
            assertEquals(plan.resolve(missed).placements(), plan.resolve(plan.playAll(start = back.results)).placements())
        }
        val single = Brackets.singleElimination(Draw.ofIds(range(4)))
        val both = listOf(nobody("M1-1"), nobody("M1-2"))
        val half = single.previewCorrection(both, "M1-2", MatchReport("M1-2", Side.A)).after
        assertEquals(1 to 1, half.at(3))
        assertEquals(MatchState.WAITING, single.previewCorrection(both, "M1-2", null).after["M2-1"].state)
    }

    private fun nobody(id: String) = MatchReport(id, null, MatchEnding.DOUBLE_WALKOVER)
    private fun Resolution.at(id: Long) = placements().single { id in it.participants }.let { it.from to it.to }

    @Test
    fun doubleAbsenceIsPlacedWhereTheLoserWouldEnd() {
        val double = Brackets.doubleElimination(Draw.ofIds(range(8)))
        // Na 1ª rodada, o perdedor que perde de novo divide a última faixa.
        val early = double.resolve(double.playAll(start = listOf(nobody("M1-1"))))
        assertEquals(early.at(1), early.at(8))
        assertEquals(8, early.at(1).second)
        // Na final dos invictos: a faixa de quem perde a final dos perdedores. O 2º lugar fica com ninguém.
        val before = double.playAll().filter { it.matchId.startsWith("M1") || it.matchId.startsWith("M2") }
        val late = double.resolve(double.playAll(start = before + nobody("M3-1")))
        assertTrue(late.isFinished)
        assertEquals(2 to 3, late.at(1))
        assertEquals(late.at(1), late.at(2))
        assertEquals(1, late.placements().first().to)

        val all = Brackets.allPlaces(Draw.ofIds(range(8)))
        val places = all.resolve(all.playAll(start = listOf(nobody("M1-1"))))
        assertEquals(listOf(7 to 8, 7 to 8), listOf(places.at(1), places.at(8)))

        val third = Brackets.singleElimination(Draw.ofIds(range(4)), thirdPlace = true)
        val semifinal = third.resolve(third.playAll(start = listOf(nobody("M1-1"))))
        assertEquals(semifinal.at(1), semifinal.at(4))
    }

    @Test
    fun emptyFinalLeavesTheTitleVacant() {
        for (plan in listOf(
            Brackets.singleElimination(Draw.ofIds(range(4))),
            Brackets.allPlaces(Draw.ofIds(range(4))),
        )) {
            val state = plan.resolve(plan.playAll().filter { it.matchId != "M2-1" } + nobody("M2-1"))
            assertEquals(listOf(2 to 2, 2 to 2), listOf(state.at(1), state.at(2)))
            assertEquals(3, state.placements()[1].from)
        }
        for (final in GrandFinal.entries) {
            val plan = Brackets.doubleElimination(Draw.ofIds(range(6)), final)
            val state = plan.resolve(plan.playAll().filter { it.matchId != "F1" } + nobody("F1"))
            assertTrue(state.isFinished)
            assertEquals(Placement(2, 2, listOf(1, 2)), state.placements().first())
        }
        val extra = Brackets.doubleElimination(Draw.ofIds(range(6)))
        val base = extra.playAll().filter { it.matchId != "F1" } + MatchReport("F1", Side.B) + nobody("F2")
        assertEquals(Placement(2, 2, listOf(1, 2)), extra.resolve(base).placements().first())
    }

    /** Com ausências duplas em qualquer jogo, todo inscrito termina com exatamente uma posição. */
    @Test
    fun everyoneIsPlacedWhateverIsMissed() {
        val random = Random(21)
        for (n in 3..64) repeat(4) { round ->
            val draw = Draw.ofIds(range(n))
            val plans = GrandFinal.entries.map { Brackets.doubleElimination(draw, it) } + Brackets.allPlaces(draw) +
                Brackets.singleElimination(draw, thirdPlace = true) + Brackets.singleElimination(draw, consolation = ConsolationMode.ALL_ROUNDS) +
                Brackets.singleElimination(draw, consolation = ConsolationMode.FIRST_MATCH_LOSERS)
            for ((index, plan) in plans.withIndex()) {
                val wins = randomWins(random)
                val state = plan.resolve(plan.playAll { if (random.nextInt(4) <= round / 2) nobody(it.match.id) else wins(it) })
                assertTrue(state.isFinished)
                val placements = state.placements()
                assertEquals(range(n), placements.flatMap { it.participants }.sorted(), "n=$n plan=$index")
                placements.zipWithNext { a, b -> assertEquals(a.to + 1, b.from, "n=$n plan=$index") }
                assertEquals(n, placements.last().to)
                val champion = plan.brackets.first().tiers.first().single().let { state[(it as Slot.WinnerOf).matchId].winner }
                assertEquals(listOfNotNull(champion), placements.filter { it.from == 1 }.flatMap { it.participants })
                // Quem não faltou nem perdeu por ausência sempre pontua no circuito.
                val missed = state.matches.filter { it.report?.ending == MatchEnding.DOUBLE_WALKOVER }
                    .flatMap { listOf(it.home.participantId, it.away.participantId) }.toSet()
                assertEquals(range(n).filter { it !in missed }.toSet(), CircuitRanking.finishes(plan, state).keys)
            }
        }
    }

    @Test
    fun drawnKnockoutWaitsForAWinner() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(2)))
        assertEquals(MatchState.NEEDS_WINNER, plan.resolve(listOf(MatchReport("M1-1", null)))["M1-1"].state)
        assertFailsWith<IllegalArgumentException> { plan.resolve(listOf(MatchReport("X", Side.A))) }
        assertFailsWith<IllegalArgumentException> { plan.resolve(List(2) { MatchReport("M1-1", Side.A) }) }
        assertFailsWith<IllegalArgumentException> { plan.copy(matches = plan.matches + plan.matches) }
    }

    @Test
    fun correctionListsWhatWouldBeUndone() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(8)), thirdPlace = true)
        val results = plan.playAll()
        val impact = plan.previewCorrection(results, "M1-1", MatchReport("M1-1", Side.B))
        assertEquals(listOf("M2-1", "M3-1", "T1"), impact.undone.map { it.matchId })
        assertEquals(UndoneMatch("M2-1", 1, 4, 8, 4), impact.undone.first())
        assertEquals(results.size - 3, impact.results.size)
        assertEquals(MatchState.READY, impact.after["M2-1"].state)
        assertTrue(impact.inProgress.isEmpty() && impact.changed.isEmpty())
        // Mudar só o placar, com o mesmo vencedor, não desfaz nada.
        assertTrue(plan.previewCorrection(results, "M1-1", MatchReport("M1-1", Side.A, sheet = ScoreSheet.sets(7 to 5))).undone.isEmpty())
        // Apagar o resultado também desfaz o que veio depois.
        assertEquals(listOf("M2-1", "M3-1", "T1"), plan.previewCorrection(results, "M1-1", null).undone.map { it.matchId })
        assertFailsWith<IllegalArgumentException> { plan.previewCorrection(results, "M1-1", MatchReport("M1-2", Side.B)) }
        assertFailsWith<IllegalArgumentException> { plan.previewCorrection(results, "X", null) }
    }

    @Test
    fun correctionSeparatesStartedFromWaiting() {
        val plan = Brackets.singleElimination(Draw.ofIds(range(8)))
        val first = plan.playAll().filter { it.matchId.startsWith("M1") }
        val started = plan.previewCorrection(first, "M1-1", MatchReport("M1-1", Side.B), started = setOf("M2-1"))
        assertEquals(listOf("M2-1"), started.inProgress.map { it.matchId })
        assertEquals(listOf("M2-1"), plan.previewCorrection(first, "M1-1", MatchReport("M1-1", Side.B)).changed.map { it.matchId })
    }

    /** Corrigir e depois jogar de novo dá o mesmo que ter jogado certo desde o início. */
    @Test
    fun correctionIsConsistentInEveryFormat() {
        val random = Random(10)
        for (n in 4..33) for (plan in listOf(
            Brackets.singleElimination(Draw.ofIds(range(n)), consolation = ConsolationMode.FIRST_MATCH_LOSERS),
            Brackets.doubleElimination(Draw.ofIds(range(n))),
            Brackets.allPlaces(Draw.ofIds(range(n))),
        )) {
            val results = plan.playAll(report = randomWins(random))
            val target = results[random.nextInt(results.size)]
            val fixed = MatchReport(target.matchId, target.winner!!.let { if (it == Side.A) Side.B else Side.A })
            val impact = plan.previewCorrection(results, target.matchId, fixed)
            // O que sobrou ainda é coerente: cada resultado tem os mesmos dois participantes de antes.
            val before = plan.resolve(results)
            for (report in impact.results) {
                assertEquals(before[report.matchId].pair(), impact.after[report.matchId].pair())
                assertEquals(MatchState.DONE, impact.after[report.matchId].state)
            }
            assertTrue(plan.resolve(plan.playAll(start = impact.results)).isFinished)
        }
    }
}
