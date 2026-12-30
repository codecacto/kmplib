package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GroupStageTest {
    private fun groups(n: Int, policy: GroupSizePolicy = GroupSizePolicy.ThreesAndFours) =
        GroupStage.snake(range(n), GroupStage.sizes(n, policy))

    // ---- Berger (T7) --------------------------------------------------------------------------

    @Test
    fun bergerTablesOfFide() {
        assertEquals(listOf(listOf(1 to 4, 2 to 3), listOf(4 to 3, 1 to 2), listOf(2 to 4, 3 to 1)), Berger.table(4))
        assertEquals(
            listOf(
                listOf(1 to 6, 2 to 5, 3 to 4), listOf(6 to 4, 5 to 3, 1 to 2), listOf(2 to 6, 3 to 1, 4 to 5),
                listOf(6 to 5, 1 to 4, 2 to 3), listOf(3 to 6, 4 to 2, 5 to 1),
            ),
            Berger.table(6),
        )
        assertEquals(listOf(1 to 8, 2 to 7, 3 to 6, 4 to 5), Berger.table(8).first())
        assertEquals(listOf(8 to 5, 6 to 4, 7 to 3, 1 to 2), Berger.table(8)[1])
        assertFailsWith<IllegalArgumentException> { Berger.table(5) }
    }

    @Test
    fun oddCountRests() {
        val rounds = Berger.schedule(range(5))
        assertEquals(listOf(1L, 4L, 2L, 5L, 3L), rounds.map { it.resting })
        assertEquals(listOf(2L to 5L, 3L to 4L), rounds[0].games)
        assertEquals(listOf(4L to 2L, 5L to 1L), rounds[4].games)
    }

    @Test
    fun everyPairOnceForEverySize() {
        for (n in 2..64) for (decisive in listOf(null, 1, 2, 3)) {
            val rounds = Berger.schedule(range(n), decisiveLast = decisive)
            val pairs = rounds.flatMap { it.games }.map { setOf(it.first, it.second) }
            assertEquals(n * (n - 1) / 2, pairs.toSet().size)
            assertEquals(pairs.size, pairs.toSet().size)
            for (round in rounds) {
                val players = round.games.flatMap { it.toList() } + listOfNotNull(round.resting)
                assertEquals(range(n), players.sorted(), "n=$n round=${round.number}")
            }
            if (decisive != null && decisive < n) {
                assertTrue(setOf(decisive.toLong(), decisive + 1L) in rounds.last().games.map { setOf(it.first, it.second) }, "n=$n q=$decisive")
            }
        }
    }

    @Test
    fun secondLegSwapsHome() {
        val rounds = Berger.schedule(range(6), doubleRound = true)
        assertEquals((1..10).toList(), rounds.map { it.number })
        val home = rounds.flatMap { it.games }.groupingBy { it.first }.eachCount()
        assertTrue(home.values.all { it == 5 })
        assertEquals(30, rounds.flatMap { it.games }.toSet().size)
        assertFailsWith<IllegalArgumentException> { Berger.schedule(listOf(1)) }
        assertFailsWith<IllegalArgumentException> { Berger.schedule(listOf(1, 1)) }
    }

    // ---- Tamanhos e distribuição (T8) ----------------------------------------------------------

    @Test
    fun groupSizesOfTheThreePolicies() {
        val cbt = mapOf(3 to listOf(3), 4 to listOf(4), 5 to listOf(5), 6 to listOf(3, 3), 7 to listOf(3, 4), 8 to listOf(4, 4), 10 to listOf(3, 3, 4), 11 to listOf(3, 4, 4), 16 to listOf(3, 3, 3, 3, 4))
        for ((n, sizes) in cbt) assertEquals(sizes, GroupStage.sizes(n))
        val padel = mapOf(7 to listOf(2, 2, 3), 8 to listOf(2, 3, 3), 10 to listOf(2, 2, 3, 3), 11 to listOf(2, 3, 3, 3), 16 to listOf(2, 2, 3, 3, 3, 3))
        for ((n, sizes) in padel) assertEquals(sizes, GroupStage.sizes(n, GroupSizePolicy.TwosAndThrees))
        assertEquals(listOf(5, 5, 6), GroupStage.sizes(16, GroupSizePolicy.FixedCount(3)))
        for (n in 6..72) assertTrue(GroupStage.sizes(n).all { it in 3..4 } && GroupStage.sizes(n).sum() == n)
        assertEquals(listOf(1, 2, 2, 1), listOf(5, 6, 47, 48).map(GroupStage::defaultQualifiers))
        assertFailsWith<IllegalArgumentException> { GroupStage.sizes(5, GroupSizePolicy.FixedCount(3)) }
        assertFailsWith<IllegalArgumentException> { GroupStage.sizes(1) }
    }

    @Test
    fun snakeAndPots() {
        assertEquals(listOf(listOf(1L, 6, 7), listOf(2L, 5, 8, 11), listOf(3L, 4, 9, 10)), groups(11))
        for (seed in 0L..10) {
            val pots = GroupStage.pots(range(12), listOf(4, 4, 4), seed)
            assertEquals(listOf(1L, 2L, 3L), pots.map { it.first() })
            for (pot in listOf(4L..6L, 7L..9L, 10L..12L)) assertTrue(pots.all { g -> g.count { it in pot } == 1 })
            assertEquals(pots, GroupStage.pots(range(12), listOf(4, 4, 4), seed))
        }
        assertFailsWith<IllegalArgumentException> { GroupStage.snake(range(5), listOf(3, 3)) }
    }

    /** Tabela de jogos do regulamento da CBT-BT. */
    @Test
    fun totalOfMatchesFollowsTheCbtTable() {
        val expected = mapOf(6 to 9, 7 to 12, 8 to 15, 9 to 14, 11 to 20, 12 to 19, 16 to 27, 24 to 39, 32 to 55, 48 to 63)
        for ((n, total) in expected) assertEquals(total, GroupStage.withKnockout(groups(n)).playableMatches.size, "n=$n")
        for ((n, total) in mapOf(3 to 3, 4 to 6, 5 to 10)) {
            val plan = GroupStage.withKnockout(groups(n))
            assertEquals(total, plan.playableMatches.size)
            assertTrue(plan.brackets.isEmpty())
        }
    }

    // ---- Cruzamento ---------------------------------------------------------------------------

    /** 11 duplas: A2 vai para baixo; B2 × C2 em cima. */
    @Test
    fun crossingOfElevenMatchesTheExample() {
        val plan = GroupStage.withKnockout(groups(11))
        // Força: grupo A imbatível, depois B, depois C; dentro do grupo, a ordem da lista.
        val state = plan.resolve(plan.playAll(StandingsContext()) { m ->
            if (m.match.stage != PlanStage.GROUP) return@playAll lowerWins(m)
            val group = plan.groups[m.match.group]
            val home = group.participants.indexOf(m.home.participantId!!) < group.participants.indexOf(m.away.participantId!!)
            val low = m.match.group
            MatchReport(m.match.id, if (home) Side.A else Side.B, sheet = if (home) ScoreSheet.sets(6 to low) else ScoreSheet.sets(low to 6))
        })
        assertEquals(listOf(1L to null, 4L to 5L, 3L to 6L, null to 2L), state.matches.filter { it.match.id.startsWith("M1") }.map { it.pair() })
        assertTrue(state.notes.isEmpty())
    }

    /** De 2 a 24 grupos com dois classificados: 1º e 2º do mesmo grupo só se veem na final. */
    @Test
    fun noReencounterBeforeTheFinal() {
        val random = Random(8)
        for (count in 2..24) repeat(5) {
            val firsts = (0 until count).shuffled(random).map { Qualifier(it, 1) }
            val seconds = (0 until count).shuffled(random).map { Qualifier(it, 2) }
            val entrants = firsts + seconds
            val size = Brackets.bracketSize(entrants.size)
            val result = GroupCrossing.arrange(entrants, size, CrossingRule.OPPOSITE_HALF)
            assertEquals(false, result.relaxed, "groups=$count")
            assertEquals(entrants.indices.toList(), result.order.sorted())
            assertEquals((0 until count).toList(), result.order.take(count))
            val line = Brackets.foldOrder(size).withIndex().associate { it.value to it.index }
            val half = result.order.mapIndexed { position, index -> entrants[index] to line.getValue(position + 1) * 2 / size }.toMap()
            for (g in 0 until count) assertTrue(half[Qualifier(g, 1)] != half[Qualifier(g, 2)])
        }
    }

    /** Só com 2 grupos e 1 terceiro não há saída: ele cai contra o 2º do próprio grupo, e o motor avisa. */
    @Test
    fun thirdsDoNotMeetTheirGroupEarly() {
        val random = Random(9)
        for (count in 2..16) for (extra in 1..count) repeat(3) {
            val thirds = (0 until count).shuffled(random).take(extra).map { Qualifier(it, 3) }
            val entrants = (1..2).flatMap { p -> (0 until count).shuffled(random).map { Qualifier(it, p) } } + thirds
            val size = Brackets.bracketSize(entrants.size)
            val result = GroupCrossing.arrange(entrants, size, CrossingRule.OPPOSITE_HALF)
            val board = result.order.map { entrants[it] }
            for (position in 0 until size / 2) {
                val x = board.getOrNull(position)
                val y = board.getOrNull(size - 1 - position)
                if (x != null && y != null) assertTrue(
                    x.group != y.group || (count == 2 && extra == 1 && result.relaxed), "groups=$count extra=$extra",
                )
            }
        }
    }

    @Test
    fun looserRulesAndImpossibleCases() {
        val entrants = listOf(Qualifier(0, 1), Qualifier(1, 1), Qualifier(1, 2), Qualifier(0, 2))
        assertEquals(listOf(0, 1, 2, 3), GroupCrossing.arrange(entrants, 4, CrossingRule.FREE).order)
        assertEquals(listOf(0, 1, 3, 2), GroupCrossing.arrange(entrants, 4, CrossingRule.FIRST_ROUND).order)
        val single = List(4) { Qualifier(0, it + 1) }
        assertTrue(GroupCrossing.arrange(single, 4, CrossingRule.OPPOSITE_HALF).relaxed)
        val playoffs = GroupStage.withKnockout(listOf(range(6)), GroupStageOptions(qualifiersPerGroup = 4))
        assertEquals(setOf(PlanNote.CROSSING_RELAXED), playoffs.resolve(playoffs.playAll()).notes)
        val fixed = GroupStage.withKnockout(listOf(range(6)), GroupStageOptions(qualifiersPerGroup = 4, order = CrossingOrder.FIXED))
        assertEquals(setOf(PlanNote.CROSSING_RELAXED), fixed.notes)
    }

    // ---- Fase de grupos completa --------------------------------------------------------------

    @Test
    fun wholeTournamentForEverySize() {
        val random = Random(11)
        for (n in 6..64) for (order in CrossingOrder.entries) {
            val plan = GroupStage.withKnockout(groups(n), GroupStageOptions(order = order, thirdPlace = true, silverBracket = true))
            val results = plan.playAll(report = randomWins(random))
            val state = plan.resolve(results)
            assertTrue(state.isFinished, "n=$n $order")
            assertEquals(range(n), (state.placements(0) + state.placements(1)).flatMap { it.participants }.sorted(), "n=$n $order")
            assertEquals(results.size, plan.playableMatches.size, "n=$n $order")
        }
    }

    @Test
    fun fixedCrossingIsPublishedBefore() {
        val plan = GroupStage.withKnockout(groups(8), GroupStageOptions(order = CrossingOrder.FIXED))
        val first = plan.matches.filter { it.stage == PlanStage.MAIN && it.round == 1 }
        assertEquals(listOf<Pair<Slot, Slot>>(Slot.GroupPlace(0, 1) to Slot.GroupPlace(1, 2), Slot.GroupPlace(0, 2) to Slot.GroupPlace(1, 1)), first.map { it.home to it.away })
        assertEquals(SlotState.Pending, plan.resolve(emptyList())["M1-1"].home)
    }

    /** Chave publicada antes: 2, 3, 4 e 8 grupos, um e dois classificados, com e sem os melhores do colocado seguinte. */
    @Test
    fun fixedCrossingForEveryOfferedSetup() {
        fun name(slot: Slot) = when (slot) {
            is Slot.GroupPlace -> "${'A' + slot.group}${slot.place}"
            is Slot.BestPlaced -> "melhor${slot.order}"
            Slot.Bye -> "-"
            else -> error("$slot is not known before the groups")
        }
        fun firstRound(plan: CompetitionPlan) = plan.matches.filter { it.stage == PlanStage.MAIN && it.round == 1 }
        val published = mapOf(
            (2 to 1) to setOf("A1 B1"), (3 to 1) to setOf("A1 -", "B1 C1"), (4 to 1) to setOf("A1 D1", "B1 C1"),
            (8 to 1) to setOf("A1 H1", "B1 G1", "C1 F1", "D1 E1"),
            (2 to 2) to setOf("A1 B2", "A2 B1"), (3 to 2) to setOf("A1 -", "B2 C2", "B1 -", "A2 C1"),
            (4 to 2) to setOf("A1 C2", "B2 D1", "B1 D2", "A2 C1"),
        ).mapValues { (_, games) -> games.map { it.split(" ").toSet() }.toSet() }
        val random = Random(2421)
        for (count in listOf(2, 3, 4, 8)) for (qualifiers in 1..2) for (extra in 0..count) {
            val label = "groups=$count qualifiers=$qualifiers extra=$extra"
            val groups = GroupStage.snake(range(count * 4), List(count) { 4 })
            val options = GroupStageOptions(qualifiersPerGroup = qualifiers, bestOfNextPlace = extra, order = CrossingOrder.FIXED, thirdPlace = true)
            val plan = GroupStage.withKnockout(groups, options)
            val first = firstRound(plan)
            val slots = first.flatMap { listOf(it.home, it.away) }.filter { it != Slot.Bye }
            val expected = (0 until count).flatMap { g -> (1..qualifiers).map { Slot.GroupPlace(g, it) } } + (1..extra).map { Slot.BestPlaced(qualifiers + 1, it) }
            assertEquals(expected.toSet<Slot>(), slots.toSet(), label)
            assertEquals(expected.size, slots.size, label)
            if (extra == 0) published[count to qualifiers]?.let { assertEquals(it, first.map { m -> setOf(name(m.home), name(m.away)) }.toSet(), label) }
            for (m in first) {
                val known = listOf(m.home, m.away).filterIsInstance<Slot.GroupPlace>()
                assertTrue(known.size < 2 || known[0].group != known[1].group, label)
            }
            // 1º e 2º do mesmo grupo em metades opostas.
            if (qualifiers == 2) for (g in 0 until count) {
                val halves = (1..2).map { place -> first.first { Slot.GroupPlace(g, place) in listOf(it.home, it.away) }.position * 2 > first.size }
                assertTrue(halves[0] != halves[1], label)
            }
            assertTrue(plan.notes.isEmpty(), label)
            repeat(5) {
                val state = plan.resolve(plan.playAll(report = randomWins(random)))
                assertTrue(state.isFinished, label)
                val placed = state.placements().flatMap { it.participants }
                assertEquals(expected.size, placed.toSet().size, label)
                assertEquals(expected.size, placed.size, label)
                // Cada vaga publicada recebe exatamente o colocado que ela diz.
                for (m in first) for ((slot, side) in listOf(m.home to state[m.id].home, m.away to state[m.id].away)) {
                    if (slot is Slot.GroupPlace) assertEquals(state.groups[slot.group].rows[slot.place - 1].participantId, side.participantId, label)
                }
            }
        }
    }

    @Test
    fun bestThirdsQualify() {
        val groups = GroupStage.snake(range(24), List(6) { 4 })
        for (order in CrossingOrder.entries) {
            val plan = GroupStage.withKnockout(groups, GroupStageOptions(qualifiersPerGroup = 2, bestOfNextPlace = 4, order = order))
            val state = plan.resolve(plan.playAll())
            assertEquals(16, state.placements().flatMap { it.participants }.size)
            assertTrue(state.isFinished)
        }
        assertFailsWith<IllegalArgumentException> { GroupStage.withKnockout(groups, GroupStageOptions(qualifiersPerGroup = 2, bestOfNextPlace = 7)) }
        assertFailsWith<IllegalArgumentException> { GroupStage.withKnockout(groups, GroupStageOptions(qualifiersPerGroup = 5)) }
        assertFailsWith<IllegalArgumentException> { GroupStage.withKnockout(groups, GroupStageOptions(qualifiersPerGroup = 2, bestOfNextPlace = 2, silverBracket = true)) }
        assertFailsWith<IllegalArgumentException> { GroupStage.withKnockout(listOf(listOf(1, 2), listOf(2, 3))) }
        assertFailsWith<IllegalArgumentException> { GroupStage.withKnockout(listOf(listOf(1))) }
    }

    @Test
    fun modifiedGroupOfFour() {
        val plan = GroupStage.withKnockout(groups(8), GroupStageOptions(modifiedGroupsOfFour = true))
        assertEquals(8 + 3, plan.playableMatches.size)
        val state = plan.resolve(plan.playAll())
        assertTrue(state.isFinished)
        assertEquals(1L to 4L, state["G1-1-1"].home.participantId to state["G1-2-1"].away.participantId)
        val fixed = GroupStage.withKnockout(groups(8), GroupStageOptions(modifiedGroupsOfFour = true, order = CrossingOrder.FIXED))
        assertTrue(fixed.resolve(fixed.playAll()).isFinished)
        assertEquals(SlotState.Pending, fixed.resolve(emptyList())["M1-1"].home)
    }

    @Test
    fun absenceInTheGroupFreesTheRemainingMatches() {
        val plan = GroupStage.withKnockout(groups(8))
        val group = plan.matches.filter { it.group == 0 && it.home != it.away }
        val out = plan.groups[0].participants.last()
        val target = group.first { it.home == Slot.Participant(out) || it.away == Slot.Participant(out) }
        val start = listOf(MatchReport(target.id, if (target.home == Slot.Participant(out)) Side.B else Side.A, MatchEnding.WALKOVER))
        val reports = start + group.filter { it.id != target.id && it.home != Slot.Participant(out) && it.away != Slot.Participant(out) }.map { MatchReport(it.id, Side.A) }
        assertTrue(plan.resolve(reports).groups[0].complete)
        val reverted = StandingsContext(RankingPresets.FOOTVOLLEY)
        val rows = plan.resolve(reports, reverted).groups[0]
        assertTrue(rows.complete && rows.rows.last().losses == 3)
        // Em equipe, o ausente ainda pode jogar as próximas: o grupo segue aberto.
        assertTrue(!plan.resolve(reports, StandingsContext(RankingPresets.FOOTBALL_CBF, CrossGroupRules.TEAM)).groups[0].complete)
    }

    /** Classificado que faltou ao grupo deixa a vaga vazia: o jogo do mata-mata continua na chave, sem adversário. */
    @Test
    fun absenceInTheGroupsReachesTheKnockout() {
        for (order in CrossingOrder.entries) {
            val plan = GroupStage.withKnockout(listOf(listOf(1, 2, 3), listOf(4, 5, 6)), GroupStageOptions(qualifiersPerGroup = 2, thirdPlace = true, order = order))
            assertTrue(plan.resolve(plan.playAll()).matches.none { it.vacated })
            val pair = plan.matches.first { it.group == 0 && setOf(it.home, it.away) == setOf<Slot>(Slot.Participant(2), Slot.Participant(3)) }
            val absent = MatchReport(pair.id, null, MatchEnding.DOUBLE_WALKOVER)
            val state = plan.resolve(plan.playAll(start = listOf(absent)))
            assertTrue(state.isFinished)
            assertEquals(1, state.matches.count { it.match.stage == PlanStage.MAIN && it.match.round == 1 && it.vacated }, "$order")
            assertEquals(listOf(1L, 4L, 5L), state.placements().flatMap { it.participants }.sorted())

            // Ausência dupla já na semifinal vinda dos grupos.
            val games = plan.playAll().filter { it.matchId[0] == 'G' }
            val semi = plan.resolve(plan.playAll(start = games + MatchReport("M1-1", null, MatchEnding.DOUBLE_WALKOVER)))
            assertEquals(listOf(1 to 1, 2 to 2, 3 to 4), semi.placements().map { it.from to it.to })
            assertTrue(semi["M2-1"].vacated && semi["T1"].vacated)
            // Corrigir o jogo do grupo devolve o adversário.
            val fixed = plan.previewCorrection(plan.playAll(start = listOf(absent)), pair.id, MatchReport(pair.id, Side.A)).after
            assertTrue(fixed.matches.none { it.vacated })
        }
    }

    /** Corrigir um jogo do GRUPO muda quem classifica, e o motor diz o que cai no mata-mata. */
    @Test
    fun correctingAGroupMatchReachesTheKnockout() {
        val plan = GroupStage.withKnockout(groups(8))
        val results = plan.playAll()
        val state = plan.resolve(results)
        val second = state.groups[0].rows[1].participantId
        val third = state.groups[0].rows[2].participantId
        val match = plan.matches.first { it.group == 0 && setOf(it.home, it.away) == setOf<Slot>(Slot.Participant(second), Slot.Participant(third)) }
        val winner = if (match.home == Slot.Participant(third)) Side.A else Side.B
        val fixed = MatchReport(match.id, winner, sheet = ScoreSheet.sets(6 to 0).from(winner))
        val impact = plan.previewCorrection(results, match.id, fixed)
        assertTrue(impact.undone.isNotEmpty() && impact.undone.all { it.matchId.startsWith("M") })
        assertTrue(impact.undone.any { second in listOf(it.homeBefore, it.awayBefore) })
        // Apagar um jogo do grupo reabre o mata-mata inteiro.
        assertEquals(3, plan.previewCorrection(results, match.id, null).undone.size)
    }

    @Test
    fun singleGroupLeague() {
        val plan = GroupStage.roundRobin(range(8), doubleRound = true, decisiveMatchLast = true)
        assertEquals(56, plan.matches.size)
        val state = plan.resolve(plan.playAll())
        assertTrue(state.isFinished)
        assertEquals(range(8), state.groups.single().rows.ids())
        // Super 8 de duplas fixas: 28 jogos em 7 rodadas.
        assertEquals(28 to 7, GroupStage.roundRobin(range(8)).let { p -> p.matches.size to p.matches.maxOf { it.round } })
    }

    // ---- Liga ---------------------------------------------------------------------------------

    @Test
    fun leagueAbandonment() {
        val plan = GroupStage.roundRobin(range(5))
        val all = plan.playAll()
        val own = plan.matches.filter { it.home == Slot.Participant(5) || it.away == Slot.Participant(5) }.map { it.id }
        val one = all.filter { it.matchId !in own.drop(1) }
        val annulled = League.abandon(plan, one, 5)
        assertEquals(4, annulled.count { it.ending == MatchEnding.CANCELLED })
        assertTrue(plan.resolve(annulled, StandingsContext(RankingPresets.FOOTBALL_CBF)).isFinished)
        val three = all.filter { it.matchId !in own.drop(3) }
        val kept = League.abandon(plan, three, 5, scoring = ScoringPresets.football())
        assertEquals(1, kept.count { it.ending == MatchEnding.WALKOVER })
        assertEquals(10, kept.size)
        assertEquals(3, League.abandon(plan, one, 5, LeagueAbandonment.KEEP_AND_WALKOVER).count { it.ending == MatchEnding.WALKOVER })
        assertEquals(4, League.abandon(plan, three, 5, LeagueAbandonment.ANNUL).count { it.ending == MatchEnding.CANCELLED })
        assertFailsWith<IllegalArgumentException> { League.abandon(plan, all, 99) }
        val zones = listOf(LeagueZone("up", 1..2), LeagueZone("down", 5..5))
        assertEquals("up", League.zoneOf(2, zones)?.key)
        assertNull(League.zoneOf(3, zones))
    }

    @Test
    fun seriesAndAggregate() {
        assertEquals(SeriesState(2, 1, Side.A, 0), Series.bestOf(3, listOf(Side.A, Side.B, Side.A, Side.B)))
        assertEquals(SeriesState(1, 0, null, 4), Series.bestOf(5, listOf(Side.A)))
        assertEquals(Side.B, Series.bestOf(1, listOf(Side.B)).winner)
        assertFailsWith<IllegalArgumentException> { Series.bestOf(2, emptyList()) }
        fun g(a: Int, b: Int) = ScoreSheet.Goals(a, b)
        assertEquals(AggregateResult(3, 2, Side.A, AggregateDecision.AGGREGATE), Series.aggregate(listOf(g(3, 0), g(0, 2))))
        assertEquals(Side.B, Series.aggregate(listOf(g(0, 1), g(0, 0))).winner)
        assertEquals(AggregateDecision.PENALTIES, Series.aggregate(listOf(g(1, 0), ScoreSheet.Goals(0, 1, penaltiesA = 4, penaltiesB = 5))).decision)
        assertEquals(Side.A, Series.aggregate(listOf(g(0, 0), ScoreSheet.Goals(0, 0, penaltiesA = 4, penaltiesB = 2))).winner)
        assertEquals(AggregateDecision.BETTER_CAMPAIGN, Series.aggregate(listOf(g(1, 1)), Side.B).decision)
        assertEquals(AggregateDecision.UNDECIDED, Series.aggregate(listOf(g(1, 1))).decision)
        assertFailsWith<IllegalArgumentException> { Series.aggregate(emptyList()) }
    }
}
