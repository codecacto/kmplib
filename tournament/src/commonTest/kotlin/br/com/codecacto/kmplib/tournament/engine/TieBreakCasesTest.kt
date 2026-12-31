package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Os 54 grupos resolvidos à mão, as outras regras sobre os mesmos jogos e os exemplos oficiais da FIBA. */
class TieBreakCasesTest {
    private fun all(vararg metrics: Metric) = metrics.map { Criterion(it) }
    private fun tied(vararg metrics: Metric) = metrics.map { Criterion(it, Scope.AMONG_TIED) }
    private val direct = Criterion(Metric.HEAD_TO_HEAD, Scope.AMONG_TIED, onlyForTwo = true)

    /** Londrina futsal 2026: 3, 2 nos pênaltis, 0; direto primeiro e depois só entre eles. */
    private val londrina = SportRankings.FOOTBALL.copy(
        points = PointsTable(win = Ratio.of(3), penaltyWin = Ratio.of(2)),
        criteria = all(Metric.POINTS) + direct + tied(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) + all(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR),
    )

    private val rules: Map<String, RankingRules> = mapOf(
        "PADRAO" to SportRankings.BEACH_TENNIS,
        "PADRAO_WO" to SportRankings.BEACH_TENNIS.withAbsence(AbsencePolicy.STANDARD_SCORE, ScoreSheet.sets(6 to 0)),
        "SO_GAMES" to SportRankings.BEACH_TENNIS_GAME_DIFFERENCE,
        "SO_GAMES_1" to SportRankings.BEACH_TENNIS_GAME_DIFFERENCE.copy(superTieBreakUnits = 1),
        "INFANTO" to SportRankings.TENNIS_YOUTH,
        "PARANA" to SportRankings.BEACH_TENNIS_PARANA,
        "FPT_TENIS" to SportRankings.TENNIS_FPT,
        "FIP" to SportRankings.PADEL_FIP,
        "ITTF" to SportRankings.TABLE_TENNIS,
        "BWF" to SportRankings.BADMINTON,
        "USAP" to SportRankings.PICKLEBALL,
        "SEGUNDOS" to SportRankings.BEACH_TENNIS.copy(criteria = all(Metric.SET_RATIO, Metric.UNIT_RATIO)),
        "CBF" to SportRankings.FOOTBALL,
        "FIFA" to SportRankings.FOOTBALL_FIFA_2026,
        "LONDRINA" to londrina,
        "FIBA" to SportRankings.BASKETBALL,
        "IHF" to SportRankings.HANDBALL,
        "CBV" to SportRankings.VOLLEYBALL,
        "FENAE" to SportRankings.VOLLEYBALL_BEST_OF_THREE,
        "PRAIA_FIVB" to SportRankings.BEACH_VOLLEYBALL_FIVB,
        "TERCEIROS" to SportRankings.FOOTBALL.copy(criteria = CrossGroupRules.FOOTBALL_FIFA_2026.equalGroups.map { Criterion(it) }),
        "SUPER" to SportRankings.SUPER_INDIVIDUAL,
        "AMERICANO" to SportRankings.AMERICANO,
        "SUICO" to SportRankings.SWISS,
    )

    private val codes: Map<String, Set<Metric>> = mapOf(
        "vitorias" to setOf(Metric.WINS, Metric.POINTS), "saldoSets" to setOf(Metric.SET_DIFFERENCE), "saldoGames" to setOf(Metric.UNIT_DIFFERENCE),
        "aprovGames" to setOf(Metric.UNIT_RATIO), "razaoGames" to setOf(Metric.UNIT_RATIO_BY_LOST), "razaoSets" to setOf(Metric.SET_RATIO_BY_LOST),
        "somaDasRazoes" to setOf(Metric.UNIT_RATIO_SUM), "aprovSets" to setOf(Metric.SET_RATIO), "sorteio" to setOf(Metric.DRAW),
        "direto" to setOf(Metric.HEAD_TO_HEAD), "pontos" to setOf(Metric.POINTS), "media" to setOf(Metric.POINTS),
        "saldo" to setOf(Metric.UNIT_DIFFERENCE), "pro" to setOf(Metric.UNITS_FOR), "verm" to setOf(Metric.RED_CARDS),
        "amar" to setOf(Metric.YELLOW_CARDS), "setsavg" to setOf(Metric.SET_RATIO_BY_LOST), "ptsavg" to setOf(Metric.UNIT_RATIO_BY_LOST),
        "buchC1" to setOf(Metric.BUCHHOLZ_CUT1),
    )

    private class Built(val case: TieBreakCase) {
        val names: List<String> = (case.people + case.games.flatMap { it.split("|").take(2) }.flatMap { it.split("+") }).distinct()
        fun id(name: String) = names.indexOf(name) + 1L
        fun name(id: Long) = names[(id - 1).toInt()]

        private val cards = case.cards.map { it.split("|") }.associate { id(it[0]) to Cards(yellow = it[2].toInt(), red = it[1].toInt()) }
        private val carded = mutableSetOf<Long>()

        /** Os cartões do caso são do grupo: entram no primeiro jogo de cada um. */
        private fun cardsOf(side: List<Long>): Cards = side.singleOrNull()?.takeIf { it in cards && carded.add(it) }?.let(cards::getValue) ?: Cards.NONE

        val games: List<Encounter> = case.games.map { text ->
            val (a, b, score, mark) = text.split("|")
            val sideA = a.split("+").map(::id)
            val sideB = b.split("+").map(::id)
            val pairs = score.drop(1).split(" ").map { set -> set.removePrefix("*").split("-").map { it.toInt() } to set.startsWith("*") }
            val (x, y) = pairs.first().first
            val sheet = when {
                score[0] == 's' -> ScoreSheet.Sets(pairs.map { (p, superSet) -> SheetSet(p[0], p[1], superTieBreak = superSet) })
                mark == "Pa" -> ScoreSheet.Goals(x, y, penaltiesA = 4, penaltiesB = 3)
                mark == "Pb" -> ScoreSheet.Goals(x, y, penaltiesA = 3, penaltiesB = 4)
                else -> ScoreSheet.Goals(x, y)
            }
            val difference = if (sheet is ScoreSheet.Goals) x - y + (sheet.penaltiesA ?: 0) - (sheet.penaltiesB ?: 0) else sheet.totals().let { it.setsWon - it.setsLost }
            val winner = if (difference > 0) Side.A else if (difference < 0) Side.B else null
            Encounter(
                sideA, sideB, winner, sheet, if (mark == "W") MatchEnding.WALKOVER else MatchEnding.NORMAL, cardsOf(sideA), cardsOf(sideB),
            )
        } + case.rests.map { Encounter.rest(id(it)) }

        val input = RankingInput(
            case.people.map(::id), games, manualOrder = case.draw.map(::id),
            discarded = case.games.indices.filter { case.games[it].endsWith("|X") }.toSet(),
        )

        fun order(rules: RankingRules) = Ranking.compute(input, rules).map { name(it.participantId) }
    }

    private fun built(id: String) = Built(TIE_BREAK_CASES.first { it.id == id })

    private fun number(value: Ratio): String = if (value.den == 1L) "${value.num}" else {
        val thousandths = (value.toDouble() * 1000 + 0.5).toLong()
        "${thousandths / 1000}.${(thousandths % 1000).toString().padStart(3, '0')}".trimEnd('0')
    }

    @Test
    fun everyHandSolvedGroup() {
        assertEquals(52, TIE_BREAK_CASES.size)
        val problems = mutableListOf<String>()
        for (case in TIE_BREAK_CASES) {
            val built = Built(case)
            val rows = Ranking.compute(built.input, rules.getValue(case.rule))
            fun check(what: String, expected: Any?, actual: Any?) {
                if (expected != actual) problems += "${case.id} $what: expected $expected, was $actual"
            }
            check("order", case.order, rows.map { built.name(it.participantId) })
            for (line in case.table) {
                val cells = line.split("|")
                val row = rows.first { built.name(it.participantId) == cells[0] }
                if (cells[1].isNotEmpty()) check("record of ${cells[0]}", cells.subList(1, 4).map { it.toInt() }, listOf(row.wins, row.draws, row.losses))
                if (cells[5].isNotEmpty()) check("points of ${cells[0]}", cells[5], number(row.points))
                if (cells[6].isNotEmpty()) check("sets of ${cells[0]}", cells[6], "${row.totals.setsWon}-${row.totals.setsLost}")
                if (cells[7].any { it.isDigit() }) check("units of ${cells[0]}", cells[7], "${row.totals.unitsWon}-${row.totals.unitsLost}")
            }
            case.decidedBy.forEachIndexed { index, code ->
                val row = rows[index]
                if (code == "wo") check("excluded", true, row.excluded) else {
                    val last = row.explanation.last()
                    check("criterion of ${index + 1} ($code, was ${last.metric})", true, last.metric in codes.getValue(code) && (code != "vitorias" || last.opening))
                }
            }
            case.decisions.forEachIndexed { index, decision ->
                val (code, scope, size, own, other) = decision.split("|")
                val below = rows[index].below ?: return@forEachIndexed Unit.also { problems += "${case.id}: no neighbour" }
                check("criterion ${index + 1}", true, below.metric in codes.getValue(code))
                if (code != "direto" && code != "sorteio") {
                    check("numbers ${index + 1}", listOf(own, other), listOf(number(below.own), number(below.other)))
                    check("scope ${index + 1}", if (scope == "g") Scope.ALL else Scope.AMONG_TIED, below.scope)
                }
                check("tied ${index + 1}", size.toInt(), rows[index].explanation[below.step].tied.size)
                check("average ${index + 1}", code == "media", below.perMatch)
            }
            assertConsistent(built.input, rules.getValue(case.rule), rows)
        }
        assertEquals(emptyList(), problems, problems.joinToString("\n"))
    }

    /** Os mesmos jogos com outro regulamento: a ordem muda como o estudo previu. */
    @Test
    fun sameGamesOtherRules() {
        val football = SportRankings.FOOTBALL
        fun expect(id: String, rules: RankingRules, vararg order: String) = assertEquals(order.toList(), built(id).order(rules), id)
        expect("C02", football.withTieBreakers(listOf(Metric.WINS, Metric.HEAD_TO_HEAD, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR)), "Bandeirante", "Araras", "Diamante", "Canoa")
        val weighted = football.copy(criteria = all(Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE) + direct + all(Metric.UNITS_FOR, Metric.CARD_POINTS))
        expect("C09", weighted, "Araras", "Bandeirante", "Canoa", "Diamante")
        expect("C09", weighted.copy(redWeight = 10), "Bandeirante", "Araras", "Canoa", "Diamante")
        expect("C09", weighted.copy(redWeight = 4, criteria = all(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.CARD_POINTS)), "Araras", "Bandeirante", "Canoa", "Diamante")
        expect("C10", football.withAbsence(AbsencePolicy.STANDARD_SCORE, ScoreSheet.Goals(1, 0)), "Bandeirante", "Araras", "Canoa", "Diamante")
        expect("C13", football, "Canoa", "Araras", "Bandeirante", "Diamante")
        expect("C14", RankingPresets.FOOTBALL_FIFA, "Araras", "Bandeirante", "Canoa", "Diamante")
        expect("C17", SportRankings.HANDBALL.copy(criteria = all(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR)), "Canoa", "Araras", "Bandeirante", "Diamante")
        expect("C18", SportRankings.VOLLEYBALL_FIVB, "Araras", "Bandeirante", "Canoa", "Diamante")
        expect("C20", SportRankings.BEACH_VOLLEYBALL, "Araras", "Canoa", "Bandeirante", "Diamante")
        expect("C21", SportRankings.BEACH_VOLLEYBALL, "Bandeirante", "Araras", "Canoa", "Diamante")
        expect("C26", SportRankings.AMERICANO.copy(averageWhenUneven = false), "Duda", "Bia", "Cris", "Eva", "Ana")
        expect("C27", RankingPresets.SWISS, "Guto", "Fábio", "Beto", "Edu", "Davi", "Alê", "Caio")
    }

    /** C11: o Estrela saiu. Anular tudo e manter com W.O. dão campeões diferentes. */
    @Test
    fun whoLeavesHasEverythingAnnulled() {
        val built = built("C11")
        val star = 9L
        val a = built.id("Araras"); val b = built.id("Bandeirante"); val c = built.id("Canoa"); val d = built.id("Diamante")
        fun g(x: Long, y: Long, p: Int, q: Int) = Encounter.of(listOf(x), listOf(y), p, q)
        val left = Encounter(listOf(c), listOf(star), Side.A, null, MatchEnding.EXCUSED_WITHDRAWAL)
        val played = built.games + g(a, star, 5, 0).copy(cardsA = Cards(yellow = 2)) + g(b, star, 1, 1)
        val input = built.input.copy(participants = built.input.participants + star, encounters = played + left)
        val rows = Ranking.compute(input, SportRankings.FOOTBALL)
        assertEquals(listOf(b, d, a, c, star), rows.ids())
        assertEquals(MatchEnding.EXCUSED_WITHDRAWAL, rows.last().excludedBy)
        val araras = rows.first { it.participantId == a }
        assertEquals(listOf(IgnoredGame(6, IgnoredReason.PARTICIPANT_OUT, setOf(star))), araras.ignored)
        // Os cartões do jogo anulado continuam.
        assertEquals(2, araras.cards.yellow)
        assertEquals(0, Ranking.compute(input, SportRankings.FOOTBALL.copy(keepsAnnulledCards = false)).first { it.participantId == a }.cards.yellow)
        assertConsistent(input, SportRankings.FOOTBALL, rows)

        val walkovers = played + listOf(c, d).map { Encounter(listOf(it), listOf(star), Side.A, null, MatchEnding.WALKOVER) }
        val kept = Ranking.compute(input.copy(encounters = walkovers), SportRankings.FOOTBALL)
        assertEquals(listOf(d, a, b, c, star), kept.ids())
    }

    /** C23: descarta o jogo contra o último do grupo de 4; a posição no grupo não muda. */
    @Test
    fun bestSecondOfUnequalGroups() {
        val names = listOf("Andorinha", "Beija-flor", "Curió", "Dourado", "Garça", "Harpia", "Irerê")
        fun g(a: Int, b: Int, x: Int, y: Int) = units(a, b, x, y)
        val first = listOf(g(1, 2, 1, 0), g(1, 3, 2, 0), g(2, 3, 1, 0), g(1, 4, 3, 0), g(2, 4, 5, 0), g(3, 4, 1, 0))
        val second = listOf(g(5, 6, 1, 0), g(5, 7, 2, 0), g(6, 7, 2, 0))
        val football = SportRankings.FOOTBALL
        val groups = listOf(listOf(1L, 2L, 3L, 4L) to first, listOf(5L, 6L, 7L) to second)
            .map { (ids, games) -> RankedGroup(Ranking.compute(RankingInput(ids, games), football), games) }
        val rows = CrossGroupRanking.rank(groups, 2, football, CrossGroupRules.TEAM_DISCARDING_LAST)
        assertEquals(listOf("Harpia", "Beija-flor"), rows.map { names[it.participantId.toInt() - 1] })
        val below = assertNotNull(rows[0].below)
        assertEquals(Triple(Metric.UNIT_DIFFERENCE, Ratio.ONE, Ratio.ZERO), Triple(below.metric, below.own, below.other))
        assertEquals(listOf(IgnoredGame(4, IgnoredReason.AGAINST_LAST)), rows[1].ignored)
        assertEquals(listOf(2L, 6L), CrossGroupRanking.rank(groups, 2, football, CrossGroupRules.TEAM_DISCARDING_LAST.copy(discardAgainstLast = false)).ids())
        // Punição de pontos vale também na comparação entre grupos.
        val punished = CrossGroupRanking.rank(groups, 2, football, CrossGroupRules.TEAM_DISCARDING_LAST, pointsAdjustment = mapOf(6L to -1))
        assertEquals(listOf(2L, 6L), punished.ids())
    }

    /** C28: circuito de 4 etapas com descarte da pior. */
    @Test
    fun circuitWithDiscard() {
        val stages = mapOf(1L to listOf(10, 8, 7, 0), 2L to listOf(8, 10, 6, 7), 3L to listOf(7, 7, 10, 8), 4L to listOf(6, 6, 8, 10))
        val finish = mapOf(10 to Finish.CHAMPION, 8 to Finish.FINALIST, 7 to Finish.THIRD, 6 to Finish.FOURTH)
        val results = stages.flatMap { (id, points) ->
            points.mapIndexedNotNull { index, p -> if (p == 0) null else CircuitResult(id, index.toLong(), index, p, finish.getValue(p)) }
        }
        val rows = CircuitRanking.rank(results, CircuitWindow.Season(0, 9), 9, best = 3)
        assertEquals(listOf(3L, 2L, 1L, 4L), rows.map { it.athleteId })
        assertEquals(listOf(25, 25, 25, 24), rows.map { it.points })
        assertEquals(listOf(32, 31, 25, 30), rows.map { it.totalWithoutDiscard })
        val decided = rows[0].explanation.last()
        assertEquals(CircuitCriterion.POINTS_WITHOUT_DISCARD, decided.criterion)
        assertEquals(mapOf(1L to 25, 2L to 31, 3L to 32), decided.values)
        assertEquals(listOf(CircuitCriterion.POINTS, CircuitCriterion.POINTS_WITHOUT_DISCARD), rows[0].explanation.map { it.criterion })
        assertEquals(listOf(7), rows[0].discarded.map { it.points })

        // Iguais até a soma sem descarte: decide a última etapa; sem ela, o sorteio, que o organizador pode ordenar.
        val even = listOf(
            CircuitResult(1, 1, 1, 10, Finish.CHAMPION), CircuitResult(2, 1, 1, 8, Finish.FINALIST),
            CircuitResult(1, 2, 2, 8, Finish.FINALIST), CircuitResult(2, 2, 2, 10, Finish.CHAMPION),
        )
        val last = CircuitRanking.rank(even, CircuitWindow.LastEvents(9), 9)
        assertEquals(listOf(2L, 1L), last.map { it.athleteId })
        assertEquals(CircuitStep(CircuitCriterion.LAST_EVENT, mapOf(1L to 7, 2L to 8), listOf(listOf(2L), listOf(1L)), events = mapOf(1L to 2L, 2L to 2L)), last[0].explanation.single())
        for (manual in listOf(listOf(1L, 2L), listOf(2L, 1L))) {
            val drawn = CircuitRanking.rank(even, CircuitWindow.LastEvents(9), 9, tieBreakers = emptyList(), manualOrder = manual)
            assertEquals(manual, drawn.map { it.athleteId })
            assertTrue(drawn[0].explanation.single().let { it.criterion == CircuitCriterion.DRAW && it.manual })
        }
        assertEquals(emptyList(), CircuitRanking.rank(emptyList(), CircuitWindow.LastEvents(1), 9))
    }

    /** Categoria encerrada antes do último dia: conta já, mas a etapa mantém a data dela na ordem, com qualquer id de evento. */
    @Test
    fun lastStageOfTheCircuit() {
        fun rank(first: Long, second: Long, vararg order: Int) = CircuitRanking.rank(
            listOf(
                CircuitResult(1, first, 10, 100, Finish.CHAMPION, order[0]), CircuitResult(2, first, 10, 60, Finish.THIRD, order[0]),
                CircuitResult(1, second, 10, 60, Finish.THIRD, order[1]), CircuitResult(2, second, 10, 100, Finish.CHAMPION, order[1]),
            ),
            CircuitWindow.Rolling52Weeks, 10, best = 1,
        )
        for ((first, second) in listOf(1L to 2L, 2L to 1L)) {
            val rows = rank(first, second, 19, 26)
            assertEquals(listOf(2L, 1L), rows.map { it.athleteId })
            val step = rows[0].explanation.single()
            assertEquals(CircuitCriterion.LAST_EVENT to mapOf(1L to second, 2L to second), step.criterion to step.events)
            assertEquals(listOf(1L, 2L), rank(first, second, 26, 19).map { it.athleteId })
            // No mesmo dia contam juntas: os dois foram campeões, e só o sorteio separa.
            assertEquals(CircuitCriterion.DRAW, rank(first, second, 19, 19)[0].explanation.single().criterion)
        }

        // Duas etapas no último dia: vale a melhor de cada um, e a explicação diz em qual foi. O 3 não jogou nenhuma.
        val shared = listOf(
            CircuitResult(1, 7, 10, 50, Finish.FOURTH, 30), CircuitResult(1, 8, 10, 50, Finish.FINALIST, 30),
            CircuitResult(2, 7, 10, 50, Finish.THIRD, 30), CircuitResult(2, 5, 9, 50, Finish.FOURTH),
            CircuitResult(3, 5, 9, 50, Finish.FINALIST), CircuitResult(3, 4, 8, 50, Finish.FINALIST),
        )
        val rows = CircuitRanking.rank(shared, CircuitWindow.Rolling52Weeks, 10)
        assertEquals(listOf(1L, 2L, 3L), rows.map { it.athleteId })
        val step = rows[0].explanation.single()
        assertEquals(mapOf(1L to 7, 2L to 6, 3L to 0), step.values)
        assertEquals(mapOf(1L to 8L, 2L to 7L), step.events)

        // A janela segue o dia em que o resultado conta; "os últimos N", a ordem das etapas.
        val season = CircuitRanking.rank(shared, CircuitWindow.Season(0, 10), 10)
        assertEquals(rows, season)
        val latest = CircuitRanking.rank(shared, CircuitWindow.LastEvents(2), 10)
        assertEquals(setOf(1L, 2L), latest.map { it.athleteId }.toSet())
        assertEquals(emptyList(), CircuitRanking.rank(shared, CircuitWindow.Rolling52Weeks, 7))
    }

    /** Em cada critério, a conta é a dos jogos que ele considera, e as linhas saem na ordem da regra. */
    @Test
    fun tallyAndOrderOfEachCriterion() {
        // Os três se vencem por 1 a 0 e ganham do 4 pelo mesmo saldo: só os gols em todos os jogos separam.
        val games = listOf(units(1, 2, 1, 0), units(2, 3, 1, 0), units(3, 1, 1, 0), units(1, 4, 3, 0), units(2, 4, 5, 2), units(3, 4, 4, 1))
        for (rules in listOf(SportRankings.BASKETBALL, SportRankings.HANDBALL, SportRankings.BEACH_SOCCER)) {
            val rows = Ranking.compute(RankingInput(range(4), games), rules)
            assertEquals(listOf(2L, 3L, 1L, 4L), rows.ids())
            val step = rows[0].explanation.last()
            assertEquals(Triple(Metric.UNITS_FOR, Scope.ALL, 5), Triple(step.metric, step.scope, step.index))
            val among = Scope.AMONG_TIED
            assertEquals(
                listOf(Metric.POINTS to among, Metric.UNIT_DIFFERENCE to among, Metric.UNITS_FOR to among, Metric.UNIT_DIFFERENCE to Scope.ALL),
                step.equal.sortedBy { it.index }.map { it.metric to it.scope },
            )
            assertEquals(listOf(2, 2, 2, 3), step.equal.map { it.tallies.getValue(1L).games })
            assertEquals(Tally(Ratio.of(6), 3), step.tallies.getValue(2L))
        }

        // Jogo não realizado: 4 pontos em 3 jogos no geral, mas 3 em 1 contra 0 em 1 entre os dois.
        val off = Encounter(listOf(3L), listOf(4L), null, null, MatchEnding.CANCELLED)
        val beach = listOf(units(1, 2, 2, 0), units(3, 1, 1, 0), units(2, 3, 4, 0), units(1, 4, 1, 0), units(2, 4, 1, 0), off)
        val input = RankingInput(range(4), beach)
        val rows = Ranking.compute(input, SportRankings.BEACH_SOCCER)
        assertEquals(listOf(1L, 2L), rows.ids().take(2))
        val step = rows[0].explanation.last()
        assertEquals(Metric.POINTS to Scope.AMONG_TIED, step.metric to step.scope)
        assertEquals(listOf(Ratio.of(3) to 1, Ratio.ZERO to 1), listOf(1L, 2L).map { step.tallies.getValue(it).let { t -> t.sum to t.games } })
        assertEquals(listOf(Ratio.of(6) to 3, Ratio.of(6) to 3), rows.take(2).map { it.points to it.played })
        assertConsistent(input, SportRankings.BEACH_SOCCER, rows)
    }

    /** Exemplos 4, 5 e 7 do apêndice D da FIBA. */
    @Test
    fun officialFibaExamples() {
        fun order(text: String): String {
            val words = text.split(" ")
            val games = words.chunked(3).map { (pair, x, y) -> units(pair[0] - 'A' + 1, pair[2] - 'A' + 1, x.toInt(), y.toInt()) }
            val ids = games.flatMap { it.sideA + it.sideB }.distinct()
            val rows = Ranking.compute(RankingInput(ids, games), SportRankings.BASKETBALL)
            assertConsistent(RankingInput(ids, games), SportRankings.BASKETBALL, rows)
            return rows.joinToString("") { ('A' + it.participantId.toInt() - 1).toString() }
        }
        assertEquals("BCDA", order("A-B 85 90 A-C 55 100 A-D 75 120 B-C 100 90 B-D 75 85 C-D 65 55"))
        assertEquals("ABDCEF", order("A-B 100 55 A-C 85 90 A-D 120 75 A-E 80 100 A-F 85 80 B-C 100 95 B-D 80 75 B-E 75 80 B-F 110 90 C-D 55 60 C-E 90 75 C-F 105 75 D-E 70 45 D-F 65 60 E-F 75 80"))
        assertEquals("CBDEAF", order("A-B 73 71 A-C 85 86 A-D 77 75 A-E 90 96 A-F 85 80 B-C 88 87 B-D 80 79 B-E 79 80 B-F 95 90 C-D 95 96 C-E 82 75 C-F 105 75 D-E 68 67 D-F 80 75 E-F 80 75"))
    }

    // ---- O que a explicação diz ---------------------------------------------------------------

    /** C02: a Bandeirante venceu a Araras e ficou abaixo. */
    @Test
    fun directThatFavoursWhoIsBelow() {
        val built = built("C02")
        val rows = Ranking.compute(built.input, SportRankings.FOOTBALL)
        val araras = rows[0]
        val unused = araras.unusedDirects.single()
        assertEquals(rows[1].unusedDirects.single(), unused)
        assertEquals(rows[1].participantId, assertNotNull(rows[1].above).directWinner)
        assertEquals(ScoreSheet.Goals(1, 0), assertNotNull(rows[1].above).games.single().sheet)
        assertEquals(listOf("Bandeirante", "Araras"), listOf(unused.winner, unused.loser).map(built::name))
        assertEquals(UnusedDirectReason.LATER_IN_RULE, unused.reason)
        assertEquals(Metric.WINS to Metric.UNIT_DIFFERENCE, unused.directBy to unused.decidedBy)
        assertEquals(0 to ScoreSheet.Goals(1, 0), unused.games.single().let { it.game to it.sheet })
        val step = araras.explanation.last()
        assertEquals(listOf(Metric.WINS), step.equal.map { it.metric })
        assertEquals(listOf(-1, 4, 2), step.parcels.getValue(araras.participantId).map { it.value.num.toInt() })

        fun reason(id: String, rules: RankingRules) = Ranking.compute(built(id).input, rules).flatMap { it.unusedDirects }.map { it.reason }.toSet()
        assertEquals(setOf(UnusedDirectReason.NOT_REVISITED, UnusedDirectReason.MORE_THAN_TWO_TIED), reason("C06", SportRankings.FOOTBALL))
        assertEquals(setOf(UnusedDirectReason.NOT_REVISITED, UnusedDirectReason.MORE_THAN_TWO_TIED), reason("C14", SportRankings.FOOTBALL_FIFA_2026))
        assertEquals(setOf(UnusedDirectReason.NOT_IN_RULE), reason("C02", SportRankings.FOOTBALL.withTieBreakers(listOf(Metric.UNIT_DIFFERENCE))))
    }

    /** R03: o direto é pulado com três e decide quando sobram dois. */
    @Test
    fun skippedThenDecisive() {
        val rows = Ranking.compute(built("R03").input, SportRankings.BEACH_TENNIS)
        val (first, second) = rows[1].explanation.takeLast(2)
        assertEquals(listOf(SkippedCriterion(Metric.HEAD_TO_HEAD, Scope.AMONG_TIED, SkipReason.ONLY_FOR_TWO, index = 1)), first.skipped)
        assertEquals(listOf(Metric.WINS, Metric.SET_DIFFERENCE), first.equal.map { it.metric })
        assertEquals(listOf(listOf(1L), listOf(2L, 3L)), first.groups)
        assertEquals(listOf(3L), first.stillTiedWith(2))
        assertEquals(listOf(1L), first.separatedFrom(2))
        assertEquals(Metric.WINS, second.directBy)
        assertEquals(ScoreSheet.sets(6 to 3), second.parcels.getValue(2).single().sheet)
        // Todos com uma vitória: "vitórias" não separou ninguém e não aparece como passo.
        assertTrue(rows.all { row -> row.explanation.none { it.opening } })
        // C venceu A e ficou abaixo: com três empatadas o direto não vale.
        assertEquals(listOf(3L to 1L), rows[0].unusedDirects.map { it.winner to it.loser })
    }

    /** C24: Eva e Helô foram adversárias duas vezes e parceiras uma. */
    @Test
    fun partnersDoNotCountForTheDirect() {
        val built = built("C24")
        val eva = Ranking.compute(built.input, SportRankings.SUPER_INDIVIDUAL)[1]
        val step = eva.explanation.last()
        assertEquals("Eva", built.name(eva.participantId))
        assertEquals(2, step.parcels.getValue(eva.participantId).size)
        assertEquals(1, step.partnerGames.size)
        val partner = built.games[step.partnerGames.single()]
        assertTrue(listOf(partner.sideA, partner.sideB).any { it.containsAll(step.tied) })
    }

    @Test
    fun swissShowsTheOpponentThatWasDropped() {
        val built = built("C27")
        val rows = Ranking.compute(built.input, SportRankings.SWISS)
        val parcels = rows.last().explanation.last().parcels.getValue(built.id("Alê"))
        assertEquals(listOf(Ratio.ONE), parcels.filter { !it.counted }.map { it.value })
        assertEquals(Ratio.of(7), parcels.filter { it.counted }.fold(Ratio.ZERO) { acc, p -> acc + p.value })
    }

    // ---- Auditoria independente, 30/12/2026 ---------------------------------------------------

    /** D1: a lista manda. Direto por último ou fora dela não decide antes, venha a regra de onde vier. */
    @Test
    fun theOrganizersOrderRules() {
        // A=1 … E=5
        val games = listOf(
            set(4, 1, 6 to 7), set(3, 2, 6 to 7), set(1, 3, 4 to 6), set(5, 4, 7 to 6), set(3, 5, 0 to 6),
            set(2, 1, 6 to 0), set(5, 2, 0 to 6), set(4, 3, 6 to 0), set(2, 4, 7 to 6), set(1, 5, 6 to 4),
        )
        val input = RankingInput(range(5), games)
        for (base in listOf(RankingPresets.BEACH_TENNIS_CBT, SportRankings.BEACH_TENNIS)) {
            val byHand = base.copy(criteria = all(Metric.WINS, Metric.UNIT_DIFFERENCE))
            for (rules in listOf(byHand, byHand.copy(criteria = byHand.criteria + direct), base.withTieBreakers(listOf(Metric.UNIT_DIFFERENCE)))) {
                val rows = Ranking.compute(input, rules)
                assertTrue(!rules.directComesFirst)
                assertEquals(listOf(5L, 1L), rows.ids().subList(1, 3))
                assertTrue(rows.all { row -> row.explanation.none { it.metric == Metric.HEAD_TO_HEAD } })
            }
            // Na raquete, com o direto na frente, A passa E.
            assertTrue(base.directComesFirst)
            assertEquals(listOf(1L, 5L), Ranking.compute(input, base).ids().subList(1, 3))
        }
        // D9: num esporte de gol com o direto em 1º, ele volta quando sobram dois.
        val goals = listOf(units(1, 2, 1, 0), units(2, 3, 1, 0), units(3, 1, 1, 0), units(1, 4, 1, 0), units(2, 4, 3, 2), units(3, 4, 4, 0))
        val list = listOf(Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR)
        val football = SportRankings.FOOTBALL
        assertEquals(listOf(3L, 2L, 1L, 4L), Ranking.compute(RankingInput(range(4), goals), football.withTieBreakers(list)).ids())
        assertEquals(listOf(3L, 1L, 2L, 4L), Ranking.compute(RankingInput(range(4), goals), football.withTieBreakers(listOf(Metric.HEAD_TO_HEAD) + list)).ids())
    }

    /** D6: mantém o jogado; o resto vira 6/0 6/0; zero perdido vira 1. */
    @Test
    fun kidsKeepWhatWasPlayed() {
        val games = listOf(
            set(1, 2, 4 to 0, 4 to 0), set(1, 3, 4 to 2, 4 to 2),
            Encounter(listOf(2L), listOf(3L), Side.A, null, MatchEnding.WALKOVER),
        )
        val rows = Ranking.compute(RankingInput(range(3), games), SportRankings.TENNIS_KIDS)
        assertEquals(listOf(1L, 2L, 3L), rows.ids())
        assertEquals(SheetTotals(2, 2, 12, 8), rows[1].totals)
        assertTrue(rows.none { it.excluded })
        val ratios = SportRankings.TENNIS_KIDS.copy(criteria = all(Metric.SET_RATIO_BY_LOST))
        assertEquals(Ratio.of(4), Ranking.compute(RankingInput(range(3), games), ratios)[0].explanation[0].values.getValue(1))
        assertTrue(Ranking.compute(RankingInput(range(3), games), ratios.copy(zeroAsOne = false))[0].explanation[0].values.getValue(1).isInfinite)
    }

    /** D10: o W.O. do esporte. Quem venceu por W.O. no basquete leva 20 a 0, e o ausente não pontua. */
    @Test
    fun walkoverOfTheSport() {
        fun winner(rules: RankingRules) = Ranking.compute(
            RankingInput(range(2), listOf(Encounter(listOf(1L), listOf(2L), Side.A, null, MatchEnding.WALKOVER))), rules,
        )
        val expected = mapOf(
            SportRankings.BASKETBALL to listOf(2, 0, 20), SportRankings.HANDBALL to listOf(2, 0, 10), SportRankings.FOOTBALL to listOf(3, 0, 3),
            SportRankings.BEACH_SOCCER to listOf(3, 0, 10), SportRankings.VOLLEYBALL to listOf(3, 0, 75), SportRankings.VOLLEYBALL_CBV to listOf(3, -2, 75),
            SportRankings.VOLLEYBALL_BEST_OF_THREE to listOf(3, 0, 50), SportRankings.BEACH_VOLLEYBALL to listOf(2, 0, 0),
        )
        for ((rules, numbers) in expected) {
            val (won, lost) = winner(rules)
            assertEquals(numbers, listOf(won.points.num.toInt(), lost.points.num.toInt(), won.totals.unitsWon))
            assertTrue(won.explanation.single().parcels.getValue(1).single().assigned)
        }
        assertEquals(42, winner(SportRankings.BEACH_VOLLEYBALL)[1].totals.unitsLost)
        assertEquals(21, winner(SportRankings.beachVolleyball(setsToWin = 1))[1].totals.unitsLost)
    }

    /** Jogo cancelado: quem jogou menos é comparado pela média. A 1ª geração compara o saldo bruto. */
    @Test
    fun cancelledGameComparesByAverage() {
        val cancelled = Encounter(listOf(1L), listOf(2L), null, null, MatchEnding.CANCELLED)
        val games = listOf(units(1, 3, 1, 0), units(1, 4, 1, 1), units(2, 3, 1, 0), units(2, 4, 1, 1), units(3, 4, 2, 0), cancelled)
        val rows = Ranking.compute(RankingInput(range(4), games), SportRankings.FOOTBALL)
        // 1 e 2: 4 pontos em 2 jogos = 2; 3: 3 em 3 = 1.
        assertEquals(setOf(1L, 2L), rows.take(2).ids().toSet())
        assertTrue(rows[1].explanation.first().perMatch)
        assertEquals(Ratio.of(2), rows[0].explanation.first().values.getValue(1))
        assertEquals(listOf(IgnoredGame(5, IgnoredReason.CANCELLED)), rows[0].ignored)
        assertTrue(Ranking.compute(RankingInput(range(4), games), RankingPresets.FOOTBALL_CBF).none { row -> row.explanation.any { it.perMatch } })
        // Todos com um jogo a menos: não precisa de média.
        val even = games + Encounter(listOf(3L), listOf(4L), null, null, MatchEnding.CANCELLED)
        val withoutLast = even.filterNot { it.sideA == listOf(3L) && it.ending == MatchEnding.NORMAL }
        assertTrue(Ranking.compute(RankingInput(range(4), withoutLast), SportRankings.FOOTBALL).none { row -> row.explanation.any { it.perMatch } })
    }

    /** Decisões do produto de 30/12/2026, sem norma. */
    @Test
    fun houseDecisions() {
        // Cancelado: 3 fez 3 pontos em 1 jogo; 1, 3 em 2.
        val games = listOf(units(1, 2, 2, 0), units(1, 3, 1, 2), Encounter(listOf(2L), listOf(3L), null, null, MatchEnding.CANCELLED))
        val rows = Ranking.compute(RankingInput(range(3), games), SportRankings.FOOTBALL)
        assertEquals(listOf(3L, 1L, 2L), rows.ids())
        assertEquals(AverageReason.CANCELLED_GAME, rows[0].explanation[0].averageReason)
        assertTrue(rows[1].above.let { it != null && it.perMatch && it.own == Ratio.of(3, 2) && it.other == Ratio.of(3) && it.directWinner == 3L })
        assertTrue(Ranking.compute(RankingInput(range(3), games), SportRankings.SWISS).none { row -> row.explanation.any { it.perMatch } })

        // Praia: parou em 21-19, 4-6. O vencedor leva 19-21 e 6-4; quem parou, 21-19, 4-21 e 0-15.
        val scoring = ScoringRules.PointSets(setsToWin = 2, pointsPerSet = 21, decidingSetPoints = 15)
        val plan = GroupStage.roundRobin(range(2))
        val home = plan.matches.single().home == Slot.Participant(1)
        val partial = ScoreSheet.sets(21 to 19, 4 to 6).let { if (home) it else it.from(Side.B) }
        val report = scoring.retirement(plan.matches.single().id, if (home) Side.B else Side.A, partial)
        val beach = plan.resolve(listOf(report), StandingsContext(SportRankings.BEACH_VOLLEYBALL)).groups[0].rows
        assertEquals(listOf(SheetTotals(2, 1, 25, 25), SheetTotals(1, 2, 25, 55)), beach.map { it.totals })
        assertEquals(listOf(2, 1), beach.map { it.points.num.toInt() })
        assertEquals(ScoreSheet.sets(19 to 21, 6 to 4), beach[0].explanation[0].parcels.getValue(2).single().sheet)

        // Quem SAI pode ter os jogos mantidos: contam para os outros, e ele não disputa vaga.
        val left = listOf(units(1, 2, 0, 3), units(1, 3, 1, 0), Encounter(listOf(2L), listOf(3L), Side.B, null, MatchEnding.EXCUSED_WITHDRAWAL))
        val annulled = Ranking.compute(RankingInput(range(3), left), SportRankings.FOOTBALL)
        assertEquals(listOf(1L, 3L, 2L), annulled.ids())
        assertEquals(1, annulled[0].played)
        val kept = Ranking.compute(RankingInput(range(3), left), SportRankings.FOOTBALL.copy(withdrawal = AbsencePolicy.STANDARD_SCORE))
        assertEquals(listOf(3L, 1L, 2L), kept.ids())
        assertEquals(listOf(2, 2), kept.take(2).map { it.played })
        assertTrue(kept[2].excluded && kept[2].excludedBy == MatchEnding.EXCUSED_WITHDRAWAL)
        // Parar UM jogo não anula os outros.
        val stopped = listOf(units(1, 2, 0, 3), Encounter(listOf(2L), listOf(3L), Side.B, ScoreSheet.Goals(0, 1), MatchEnding.RETIREMENT))
        assertTrue(Ranking.compute(RankingInput(range(3), stopped), SportRankings.FOOTBALL).none { it.excluded || it.ignored.isNotEmpty() })
    }

    @Test
    fun conductHasFourWeights() {
        fun g(b: Int, cards: Cards) = Encounter(listOf(1L), listOf(b.toLong()), null, ScoreSheet.Goals(0, 0), cardsB = cards)
        val games = listOf(g(2, Cards(yellow = 1)), g(3, Cards(secondYellow = 1)), g(4, Cards(red = 1)), g(5, Cards(yellowThenRed = 1)))
        val rules = SportRankings.FOOTBALL_FIFA_2026.copy(criteria = listOf(Criterion(Metric.CARD_POINTS)))
        val rows = Ranking.compute(RankingInput(range(5), games), rules)
        assertEquals(range(5), rows.ids())
        assertEquals(listOf(0, 1, 3, 4, 5), rows[0].explanation[0].values.values.map { it.num.toInt() })
        assertEquals(3 to 2, Cards(1, 1, 1, 1).let { it.sentOff to it.cautions })
    }

    /** Quem fez e não sofreu lidera; quem não fez nem sofreu (só venceu por W.O. na praia) fica por último. */
    @Test
    fun nothingPlayedIsLast() {
        val games = listOf(
            Encounter(listOf(1L), listOf(3L), Side.A, null, MatchEnding.WALKOVER),
            set(4, 2, 21 to 19, 21 to 19), set(5, 2, 21 to 19, 21 to 19),
        )
        val rows = Ranking.compute(RankingInput(range(5), games), SportRankings.BEACH_VOLLEYBALL_FIVB)
        // 1, 2, 4 e 5 têm 2 pontos; 1 não jogou ponto nenhum.
        assertEquals(listOf(2L, 1L), rows.ids().subList(2, 4))
        val last = assertNotNull(rows[3].above)
        assertTrue(last.own.isNone && !last.own.isInfinite && last.own.toDouble().isNaN())
        assertEquals("none", "${last.own}")
        assertTrue(listOf(Ratio.of(-3), Ratio.ZERO, Ratio.of(1, 0)).all { it > Ratio.NONE && Ratio.NONE < it })
        // Entre grupos: três 0 a 0 não passam quem fez 5 e sofreu 2.
        val groups = listOf(
            listOf(units(1, 2, 0, 0), units(1, 3, 0, 0), units(1, 4, 0, 0)), listOf(units(5, 6, 5, 0), units(5, 7, 0, 1), units(5, 8, 0, 1)),
        ).mapIndexed { index, played ->
            val people = List(4) { index * 4L + it + 1 }
            RankedGroup(Ranking.compute(RankingInput(people, played), SportRankings.OTHER.copy(points = PointsTable())), played)
        }
        val across = SportRankings.OTHER.copy(points = PointsTable())
        val ratio = listOf(Metric.UNIT_RATIO_BY_LOST).let { CrossGroupRules(it, it) }
        val compared = (1..4).flatMap { CrossGroupRanking.rank(groups, it, across, ratio) }
        assertTrue(compared.mapNotNull { it.above }.none { it.other.isNone && !it.own.isNone })
        assertTrue(compared.any { row -> row.explanation.any { step -> step.values.values.any { it.isNone } } })
        // Aproveitamento não é razão de sets: quem não jogou tem 0. E em cada razão 0 ÷ 0 é NONE.
        for (metric in listOf(Metric.POINTS_PERCENTAGE, Metric.SET_RATIO, Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO, Metric.UNIT_RATIO_BY_LOST, Metric.RUBBER_RATIO)) {
            val table = Ranking.compute(RankingInput(range(3), listOf(units(1, 2, 0, 0))), across.copy(criteria = all(metric)))
            assertEquals(if (metric == Metric.POINTS_PERCENTAGE) Ratio.ZERO else Ratio.NONE, table[0].explanation.single().equal.single().value, "$metric")
        }
        // A 1ª geração não muda.
        val old = RankingPresets.FOOTBALL_CBF.copy(criteria = all(Metric.UNIT_RATIO_BY_LOST, Metric.SET_RATIO))
        assertEquals(Ratio.ZERO, Ranking.compute(RankingInput(range(4), listOf(units(1, 2, 0, 0), units(3, 4, 1, 1))), old)[0].explanation[0].values.getValue(1))
        val clean = listOf(units(1, 3, 6, 0), units(2, 4, 7, 0), units(5, 6, 9, 1))
        val average = SportRankings.OTHER.copy(criteria = all(Metric.POINTS, Metric.UNIT_RATIO_BY_LOST))
        assertEquals(listOf(2L, 1L, 5L), Ranking.compute(RankingInput(range(6), clean), average).ids().take(3))
    }

    @Test
    fun extraTimeAndAverageOfPoints() {
        val extra = Encounter(listOf(1L), listOf(2L), Side.A, ScoreSheet.Goals(2, 2, 1, 0))
        assertEquals(listOf(2, 0), Ranking.compute(RankingInput(range(2), listOf(extra)), SportRankings.BEACH_SOCCER).map { it.points.num.toInt() })
        // 3x3: o W.O. fica fora da média de quem venceu.
        val games = listOf(
            units(1, 2, 21, 10), units(2, 3, 12, 10), units(3, 1, 15, 14),
            units(1, 4, 20, 5), units(2, 4, 21, 5), Encounter(listOf(3L), listOf(4L), Side.A, null, MatchEnding.WALKOVER),
        )
        val rows = Ranking.compute(RankingInput(range(4), games), SportRankings.BASKETBALL_3X3)
        assertEquals(listOf(1L, 2L, 3L, 4L), rows.ids())
        assertEquals(Ratio.of(25, 2), assertNotNull(rows[2].above).own)
    }

    // ---- Auditoria da 2.418.0 ------------------------------------------------------------------

    /** FIBA 3x3 2026: 20.2.1 (W.O.), D-1-2 (teto de 21) e o direto só por vitória. */
    @Test
    fun threeOnThree() {
        fun rows(people: Int, vararg games: Encounter) = Ranking.compute(RankingInput(range(people), games.toList()), SportRankings.BASKETBALL_3X3)
        val walkover = rows(
            4, Encounter(listOf(1L), listOf(2L), Side.A, null, MatchEnding.WALKOVER),
            units(2, 3, 21, 20), units(3, 1, 21, 12), units(1, 4, 11, 15), units(2, 4, 5, 15), units(3, 4, 5, 15),
        )
        assertEquals(listOf(4L, 3L, 1L, 2L), walkover.ids())
        val averages = walkover[1].explanation.last()
        assertEquals(listOf(Ratio.of(23, 2), Ratio.of(26, 3), Ratio.of(46, 3)), listOf(1L, 2L, 3L).map(averages.values::getValue))
        assertEquals(listOf(2, 3), listOf(1L, 2L).map { averages.parcels.getValue(it).size })
        assertTrue(averages.parcels.getValue(2).first().let { it.assigned && it.value == Ratio.ZERO })

        val capped = rows(3, units(1, 2, 22, 20), units(2, 3, 21, 20), units(3, 1, 21, 20))
        val draw = capped[0].explanation.single()
        assertEquals(Metric.DRAW, draw.metric)
        val equal = draw.equal.last()
        assertEquals(EqualCriterion(Metric.UNITS_FOR, Scope.ALL, Ratio.of(41, 2), perMatch = true, index = 2, tallies = equal.tallies), equal)
        assertEquals(Tally(Ratio.of(41), 2, Ratio.of(2)), equal.tallies.getValue(1L))
        assertEquals(42, capped.first { it.participantId == 1L }.totals.unitsWon)

        val twice = rows(3, units(1, 2, 15, 10), units(2, 1, 15, 14), units(1, 3, 11, 5), units(3, 1, 5, 11), units(2, 3, 21, 5), units(3, 2, 5, 21))
        assertEquals(listOf(2L, 1L, 3L), twice.ids())
        val below = assertNotNull(twice[0].below)
        assertEquals(listOf(Metric.UNITS_FOR, Ratio.of(67, 4), Ratio.of(51, 4), null), listOf(below.metric, below.own, below.other, below.directWinner))
        assertEquals(2, below.games.size)
        assertTrue(Metric.HEAD_TO_HEAD in twice[0].explanation.last().equal.map { it.metric } && twice.all { it.unusedDirects.isEmpty() })
    }

    /** Cancelado: média em toda regra de grupo, e também quando a falta só aparece na conta entre os empatados. */
    @Test
    fun cancelledGameAveragesEverywhere() {
        fun off(a: Long, b: Long) = Encounter(listOf(a), listOf(b), null, null, MatchEnding.CANCELLED)
        val beach = listOf(set(2, 4, 18 to 9), set(1, 2, 18 to 9), set(1, 3, 9 to 18), set(2, 3, 9 to 18), set(4, 1, 18 to 16), off(4, 3))
        val footvolley = Ranking.compute(RankingInput(range(4), beach), SportRankings.FOOTVOLLEY)
        assertEquals(listOf(3L, 4L, 1L, 2L), footvolley.ids())
        assertEquals(AverageReason.CANCELLED_GAME, footvolley[0].explanation[0].averageReason)
        assertTrue(everyRule.filter { it.edition == RankingEdition.REVISED && it.restCompensation == RestCompensation.NONE }
            .filter { it != SportRankings.SWISS && it != SportRankings.AMERICANO && it != rules["AMERICANO"] }.all { it.averageWhenCancelled || it.averageWhenUneven })
        val ties = listOf(1L to 2L, 1L to 3L, 2L to 3L).mapIndexed { i, (a, b) ->
            if (i == 2) off(a, b) else Encounter(listOf(a), listOf(b), if (i == 0) Side.A else Side.B, ScoreSheet.sets(if (i == 0) 6 to 0 else 0 to 6), rubbersA = if (i == 0) 3 else 1, rubbersB = if (i == 0) 0 else 2)
        }
        assertEquals(listOf(3L, 1L, 2L), Ranking.compute(RankingInput(range(3), ties), SportRankings.TEAM_TIES).ids())

        // Tênis de mesa: todos com 4 jogos. Entre 1, 2, 3 e 4, o 1 e o 2 têm um a menos (o jogo deles foi cancelado).
        fun w(a: Long, b: Long) = Encounter(a, b, Side.A, ScoreSheet.sets(11 to 5, 11 to 5, 11 to 5))
        val table = listOf(
            off(1, 2), off(3, 5), off(4, 6), w(1, 3), w(4, 1), w(1, 5), w(6, 1), w(2, 3), w(4, 2), w(2, 5), w(6, 2),
            w(3, 4), w(3, 6), w(5, 4), w(6, 5),
        )
        val rows = Ranking.compute(RankingInput(range(6), table), SportRankings.TABLE_TENNIS)
        assertTrue(rows.all { it.played == 4 })
        val among = rows.first { it.participantId == 1L }.explanation.first { !it.opening }
        assertEquals(setOf(1L, 2L, 3L, 4L), among.tied)
        assertEquals(Triple(Metric.POINTS, Scope.AMONG_TIED, AverageReason.CANCELLED_GAME), Triple(among.metric, among.scope, among.averageReason))
        assertEquals(listOf(Ratio.of(3, 2), Ratio.of(3, 2), Ratio.of(4, 3), Ratio.of(5, 3)), range(4).map(among.values::getValue))
        assertEquals(listOf(Tally(Ratio.of(3), 2, Ratio.of(2)), Tally(Ratio.of(5), 3, Ratio.of(3))), listOf(1L, 4L).map(among.tallies::getValue))
        assertTrue(rows[0].explanation.first { it.opening }.averageReason == null)
        assertConsistent(RankingInput(range(6), table), SportRankings.TABLE_TENNIS, rows)
    }

    /** Lista vazia ou só com o critério que abre: sorteio, sem voltar ao padrão do esporte. */
    @Test
    fun emptyListGoesToTheDraw() {
        val games = listOf(units(1, 2, 9, 0), units(3, 1, 1, 0), units(2, 3, 1, 0))
        for (base in listOf(SportRankings.FOOTBALL, SportRankings.BEACH_TENNIS, SportRankings.FOOTBALL_FIFA_2026, RankingPresets.BEACH_TENNIS_CBT)) {
            for (order in listOf(emptyList(), listOf(base.criteria[0].metric), listOf(Metric.DRAW, Metric.UNIT_DIFFERENCE))) {
                val rows = Ranking.compute(RankingInput(range(3), games, manualOrder = listOf(2, 3, 1)), base.withTieBreakers(order))
                assertEquals(listOf(2L, 3L, 1L), rows.ids())
                assertTrue(rows.all { row -> row.explanation.single().metric == Metric.DRAW })
            }
        }
    }

    /** Lista igual à do esporte = a regra dele, que recomeça; lista diferente = cada critério na sua vez, sem recomeçar. */
    @Test
    fun onlyTheSportsOwnListRestarts() {
        // 2-1, 1-0 e 2-1 em círculo: saldo zero para os três; 1 fez 3 gols, 2 e 3 fizeram 2, e 2 venceu 3.
        val input = RankingInput(range(3), listOf(units(1, 2, 2, 1), units(2, 3, 1, 0), units(3, 1, 2, 1)), manualOrder = listOf(3, 2))
        fun rows(rules: RankingRules) = Ranking.compute(input, rules)
        fun path(rules: RankingRules) = rows(rules).first { it.participantId == 2L }.explanation.map { it.metric to it.scope }
        val restarted = listOf(1L, 2L, 3L)
        val once = listOf(1L, 3L, 2L)
        for (sport in listOf(SportRankings.FOOTBALL_FIFA_2026, SportRankings.HANDBALL)) {
            val same = sport.withTieBreakers(sport.tieBreakers)
            assertEquals(restarted, rows(same).ids())
            assertEquals(listOf(Metric.UNITS_FOR to Scope.AMONG_TIED, Metric.POINTS to Scope.AMONG_TIED), path(same))
            assertEquals(once, rows(same.copy(afterSplit = AfterSplit.CONTINUE)).ids())

            val other = sport.withTieBreakers(listOf(Metric.UNIT_DIFFERENCE, Metric.HEAD_TO_HEAD, Metric.UNITS_FOR))
            assertEquals(once, rows(other).ids())
            assertEquals(listOf(Metric.UNITS_FOR to Scope.ALL, Metric.DRAW to Scope.ALL), path(other))
            assertEquals(restarted, rows(other.copy(afterSplit = AfterSplit.RESTART)).ids())
            val direct = rows(other)[2].unusedDirects.single()
            assertEquals(listOf(2L, 3L, UnusedDirectReason.NOT_REVISITED, Metric.DRAW), listOf(direct.winner, direct.loser, direct.reason, direct.decidedBy))

            // A única volta: o direto na frente da lista, com dois restantes.
            val first = sport.withTieBreakers(listOf(Metric.HEAD_TO_HEAD, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR))
            assertEquals(restarted, rows(first).ids())
            assertEquals(listOf(Metric.UNITS_FOR to Scope.ALL, Metric.HEAD_TO_HEAD to Scope.AMONG_TIED), path(first))
        }
    }

    @Test
    fun racketComparesGroupsByPercentage() {
        assertEquals(CrossGroupRules.RACKET_PERCENTAGE, StandingsContext(SportRankings.BEACH_TENNIS).cross)
        assertEquals(CrossGroupRules.RACKET, StandingsContext().cross)
        // Dois segundos com 2 vitórias e 4-2 em sets. 1: 32-21 (60,4%, +11); 5: 38-26 (59,4%, +12).
        fun group(first: Int, vararg own: Encounter): RankedGroup {
            val people = List(4) { first + it.toLong() }
            val rest = listOf(set(first + 1, first + 2, 6 to 0, 6 to 0), set(first + 1, first + 3, 6 to 0, 6 to 0), set(first + 2, first + 3, 6 to 0, 6 to 0))
            val games = own.toList() + rest
            return RankedGroup(Ranking.compute(RankingInput(people, games), SportRankings.BEACH_TENNIS), games)
        }
        val groups = listOf(
            group(1, set(2, 1, 6 to 4, 6 to 4), set(1, 3, 6 to 4, 6 to 4), set(1, 4, 6 to 0, 6 to 1)),
            group(5, set(6, 5, 7 to 5, 7 to 5), set(5, 7, 7 to 5, 7 to 5), set(5, 8, 7 to 1, 7 to 1)),
        )
        fun order(cross: CrossGroupRules) = CrossGroupRanking.rank(groups, 2, SportRankings.BEACH_TENNIS, cross)
        assertEquals(listOf(1L, 5L), order(CrossGroupRules.RACKET_PERCENTAGE).ids())
        assertEquals(Metric.UNIT_RATIO, assertNotNull(order(CrossGroupRules.RACKET_PERCENTAGE)[0].below).metric)
        assertEquals(listOf(5L, 1L), order(CrossGroupRules.RACKET).ids())
    }

    @Test
    fun partialLeagueUsesOpponentsPoints() {
        val rules = SportRankings.partialLeague()
        assertEquals(listOf(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.WINS, Metric.BUCHHOLZ), rules.criteria.map { it.metric })
        val games = listOf(units(1, 3, 1, 0), units(2, 4, 1, 0), units(3, 5, 2, 0), units(4, 6, 1, 1))
        val rows = Ranking.compute(RankingInput(range(6), games), rules)
        assertEquals(listOf(3, 1), assertNotNull(rows.first { it.participantId == 1L }.explanation.last { it.metric == Metric.BUCHHOLZ }).let { s -> listOf(1L, 2L).map { s.values.getValue(it).num.toInt() } })
    }

    // ---- Propriedades com grupos aleatórios ----------------------------------------------------

    private val everyRule: List<RankingRules> = (
        rules.values + listOf(
            SportRankings.BEACH_TENNIS_ITF, SportRankings.TENNIS_KIDS, SportRankings.BASKETBALL_3X3, SportRankings.BEACH_SOCCER,
            SportRankings.VOLLEYBALL_FIVB, SportRankings.BEACH_VOLLEYBALL, SportRankings.FOOTVOLLEY, SportRankings.OTHER, SportRankings.partialLeague(),
            SportRankings.TEAM_TIES, SportRankings.FOOTBALL.copy(withdrawal = AbsencePolicy.STANDARD_SCORE),
            RankingPresets.CHESS_ROUND_ROBIN, RankingPresets.FOOTBALL_CBF, RankingPresets.FOOTBALL_FIFA, RankingPresets.BEACH_TENNIS_CBT,
            RankingPresets.PICKLEBALL_USAP, RankingPresets.SWISS_WITH_CUT, RankingPresets.VOLLEYBALL_AMATEUR,
        )
        ).toList()

    private fun randomInput(random: Random): RankingInput {
        val ids = List(random.nextInt(2, 8)) { it * 7L + 3 }
        val games = ids.flatMapIndexed { index, a -> ids.drop(index + 1).map { a to it } }.filter { random.nextInt(12) > 0 }.map { (a, b) ->
            val sheet = if (random.nextBoolean()) ScoreSheet.Goals(random.nextInt(3), random.nextInt(3)) else {
                val sets = List(2) { if (random.nextBoolean()) SheetSet(6, random.nextInt(3, 5)) else SheetSet(random.nextInt(3, 5), 6) }
                val split = sets[0].winner != sets[1].winner
                ScoreSheet.Sets(if (split) sets + (if (random.nextBoolean()) SheetSet(10, 8, superTieBreak = true) else SheetSet(8, 10, superTieBreak = true)) else sets)
            }
            val difference = sheet.totals().let { if (sheet is ScoreSheet.Goals) it.unitsWon - it.unitsLost else it.setsWon - it.setsLost }
            val winner = if (difference > 0) Side.A else if (difference < 0) Side.B else null
            val ending = when (random.nextInt(24)) {
                0 -> MatchEnding.WALKOVER
                1 -> MatchEnding.EXCUSED_WITHDRAWAL
                2 -> MatchEnding.DISQUALIFICATION
                3 -> MatchEnding.CANCELLED
                4 -> MatchEnding.DOUBLE_WALKOVER
                5 -> MatchEnding.RETIREMENT
                else -> MatchEnding.NORMAL
            }
            val hasWinner = ending != MatchEnding.CANCELLED && ending != MatchEnding.DOUBLE_WALKOVER
            val side = if (hasWinner && ending != MatchEnding.NORMAL) winner ?: Side.A else winner.takeIf { hasWinner }
            Encounter(listOf(a), listOf(b), side, sheet, ending, Cards(random.nextInt(2)), Cards(red = random.nextInt(2)))
        }
        return RankingInput(ids, games, seed = random.nextLong(), pointsAdjustment = if (random.nextInt(5) == 0) mapOf(ids[0] to -1) else emptyMap())
    }

    @Test
    fun explanationAlwaysMatchesTheOrder() {
        val random = Random(20261230)
        repeat(400) {
            val input = randomInput(random)
            for (rules in everyRule) {
                val rows = Ranking.compute(input, rules)
                assertConsistent(input, rules, rows)
                assertEquals(rows, Ranking.compute(input, rules))
                val shuffled = input.copy(participants = input.participants.shuffled(random), encounters = input.encounters.shuffled(random))
                val again = Ranking.compute(shuffled, rules)
                assertEquals(rows.filter { !it.excluded }.map { it.figures() }, again.filter { !it.excluded }.map { it.figures() })
                if (rules.edition == RankingEdition.REVISED) assertEquals(rows.ids(), again.ids())
            }
        }
    }

    /** Abrir e salvar sem mexer nunca muda o resultado; outra ordem anda sempre para a frente na lista. */
    @Test
    fun chosenListProperties() {
        val random = Random(2420)
        val inputs = List(150) { randomInput(random) }
        var literal = 0
        for (rules in everyRule) {
            val list = rules.tieBreakers
            val saved = listOf(list, list + Metric.DRAW, listOf(rules.criteria[0].metric) + list, rules.criteria.map { it.metric }).map(rules::withTieBreakers)
            assertTrue(saved.all { it == rules })
            for (input in inputs) {
                assertEquals(Ranking.compute(input, rules), Ranking.compute(input, saved[0]))
                val order = (list + Metric.HEAD_TO_HEAD + Metric.UNITS_FOR).distinct().shuffled(random).let { it.take(random.nextInt(it.size + 1)) }
                val chosen = rules.withTieBreakers(order)
                if (order - rules.criteria[0].metric == list) continue
                literal++
                val rows = Ranking.compute(input, chosen)
                assertConsistent(input, chosen, rows)
                val turns = chosen.criteria.map { it.metric } + Metric.DRAW
                for (row in rows) {
                    val used = row.explanation.map { it.metric }
                    val forward = if (chosen.directComesFirst) used - Metric.HEAD_TO_HEAD else used
                    assertEquals(forward.map(turns::indexOf).sorted().distinct(), forward.map(turns::indexOf), "$order")
                    assertTrue(used.all { it in turns })
                }
            }
        }
        assertTrue(literal > 1000)
    }

    @Test
    fun correctionDoesNotRedraw() {
        val random = Random(7)
        var drawn = 0
        repeat(3000) {
            val input = randomInput(random)
            if (input.encounters.isEmpty()) return@repeat
            val game = random.nextInt(input.encounters.size)
            val games = input.encounters.toMutableList()
            games[game] = Encounter.of(games[game].sideA, games[game].sideB, random.nextInt(3), random.nextInt(3))
            for (rules in listOf(SportRankings.FOOTBALL, SportRankings.BEACH_TENNIS, RankingPresets.FOOTBALL_CBF)) {
                val before = Ranking.compute(input, rules)
                val after = Ranking.compute(input.copy(encounters = games), rules)
                val order = after.ids()
                for (row in before) {
                    val step = row.explanation.lastOrNull()?.takeIf { it.metric == Metric.DRAW } ?: continue
                    val still = after.first { it.participantId == row.participantId }.explanation.lastOrNull()?.takeIf { it.metric == Metric.DRAW } ?: continue
                    val both = step.tied.intersect(still.tied).toList()
                    if (both.size < 2) continue
                    drawn++
                    assertEquals(both.sortedBy { before.ids().indexOf(it) }, both.sortedBy { order.indexOf(it) })
                }
            }
        }
        assertTrue(drawn > 20, "$drawn")
        // Entre grupos muda QUEM está na lista; na edição revista isso não mexe no sorteio dos outros.
        fun order(ids: List<Long>) = Ranking.compute(RankingInput(ids, emptyList(), 99), SportRankings.OTHER).ids()
        val everyone = order(range(12))
        for (gone in 1L..12L) assertEquals(everyone - gone, order(range(12) - gone))
        assertEquals(12, (1L..200L).map { seed -> Ranking.compute(RankingInput(range(12), emptyList(), seed), SportRankings.OTHER).first().participantId }.toSet().size)
    }

    private fun assertConsistent(input: RankingInput, rules: RankingRules, rows: List<RankingRow>) {
        val competing = rows.filter { !it.excluded && !it.unplaced }
        val out = (rows - competing.toSet()).ids().toSet()
        assertEquals(rows.map { if (it.excluded) 2 else if (it.unplaced) 1 else 0 }.sorted(), rows.map { if (it.excluded) 2 else if (it.unplaced) 1 else 0 })
        val place = competing.withIndex().associate { it.value.participantId to it.index }
        assertEquals(input.participants.toSet(), rows.ids().toSet())
        for ((index, row) in competing.withIndex()) {
            val below = competing.getOrNull(index + 1)
            val said = row.explanation.flatMap { it.equal }.filter { it.scope == Scope.ALL && it.metric != Metric.DIFFERENCE_AGAINST_NEXT_ABOVE }.map { it.metric }
            assertEquals(said.distinct(), said)
            assertEquals(below?.participantId, row.below?.participantId)
            assertEquals(row.participantId.takeIf { below != null }, below?.above?.participantId)
            row.below?.let { neighbour ->
                val better = if (neighbour.metric.lowerIsBetter) neighbour.own < neighbour.other else neighbour.own > neighbour.other
                assertTrue(better, "$neighbour")
                val step = row.explanation[neighbour.step]
                assertEquals(listOf(neighbour.own, neighbour.other), listOf(row.participantId, neighbour.participantId).map(step.values::getValue))
                val mirror = assertNotNull(assertNotNull(below).above)
                assertEquals(listOf(neighbour.other, neighbour.own), listOf(mirror.own, mirror.other))
                assertEquals(neighbour.directWinner, mirror.directWinner)
                if (rules.edition == RankingEdition.REVISED) assertEquals(neighbour.games.map { it.game }, mirror.games.map { it.game })
                if (neighbour.metric == Metric.HEAD_TO_HEAD) assertEquals(row.participantId, neighbour.directWinner)
                if (neighbour.games.isEmpty()) assertNull(neighbour.directWinner)
            }
            for (step in row.explanation) {
                assertTrue(row.participantId in step.tied && step.tied.none { it in out })
                assertEquals(step.perMatch, step.averageReason != null)
                assertTrue(step.groups.size > 1 && step.groups.flatten().toSet() == step.tied)
                // Cada grupo tem um valor só, e a ordem dos valores é a da tabela.
                val values = step.groups.map { group -> group.map(step.values::getValue).toSet().single() }
                assertEquals(if (step.metric.lowerIsBetter) values.sorted() else values.sortedDescending(), values)
                assertEquals(values.size, values.toSet().size)
                assertEquals(step.groups.flatten().map { step.groups.indexOfFirst { g -> it in g } }, step.tied.sortedBy(place::getValue).map { step.groups.indexOfFirst { g -> it in g } })
                assertEquals(step.opening, step === row.explanation.first() && step.metric == rules.criteria[0].metric && step.scope == rules.criteria[0].scope && step.tied.size == competing.size)
                if (step.metric != Metric.DRAW && step.metric != Metric.EXTERNAL_RANK) step.tied.forEach { assertSum(step, it, rules) }
                assertRuleOrder(step, rules)
                assertTrue(step.skipped.all { it.reason != SkipReason.ONLY_FOR_TWO || step.tied.size > 2 })
            }
            assertTrue(row.unusedDirects.all { place.getValue(it.winner) > place.getValue(it.loser) && it.games.isNotEmpty() })
            val ignored = row.ignored.map { it.game }.toSet()
            val points = row.explanation.firstOrNull { it.metric == Metric.POINTS && it.scope == Scope.ALL }
            points?.parcels?.getValue(row.participantId)?.let { parcels -> assertTrue(parcels.none { it.game in ignored }) }
        }
        for (row in rows.filter { it.participantId in out }) {
            assertTrue(row.explanation.isEmpty() && row.above == null && row.below == null)
            assertTrue(row.unplaced || row.excludedBy != null || row.participantId in input.out)
        }
    }

    // ---- Quem saiu e quem ainda não jogou ------------------------------------------------------

    /** Mesa: 2 venceu 1, 1 venceu 3 e 3 venceu 2; 3 saiu e os jogos dele valem. */
    @Test
    fun whoLeftIsNotTiedWithTheOthers() {
        val far = arrayOf(11 to 2, 11 to 2, 11 to 2)
        val near = arrayOf(11 to 9, 11 to 9, 11 to 9)
        val games = listOf(set(4, 1, *near), set(4, 2, *near), set(4, 3, *near), set(2, 1, *near), set(1, 3, *far), set(3, 2, *near))
        val input = RankingInput(range(4), games)
        val rules = SportRankings.TABLE_TENNIS
        assertEquals(listOf(4L, 1L, 2L, 3L), Ranking.compute(input, rules).ids())

        val gone = input.copy(out = setOf(3, 99))
        val rows = Ranking.compute(gone, rules)
        assertConsistent(gone, rules, rows)
        assertEquals(listOf(4L, 2L, 1L, 3L), rows.ids())
        assertEquals(listOf(false, false, false, true), rows.map { it.excluded })
        // Os totais seguem com os três jogos; a conta do empate, só com o jogo entre os dois.
        assertEquals(listOf(6, 4, 4, 4), rows.map { it.points.num.toInt() })
        assertTrue(rows.all { it.played == 3 })
        val step = rows[1].explanation.last()
        assertEquals(setOf(1L, 2L), step.tied)
        assertEquals(listOf(1, 1), step.tallies.values.map { it.games })
        assertNull(rows[3].excludedBy)
        val disqualified = games.toMutableList().also { it[2] = it[2].copy(ending = MatchEnding.DISQUALIFICATION) }
        assertEquals(MatchEnding.DISQUALIFICATION, Ranking.compute(gone.copy(encounters = disqualified), rules).last().excludedBy)
    }

    @Test
    fun whoLeftTakesNoPlaceAcrossGroups() {
        val groups = listOf(range(4), (5L..8L).toList())
        fun ids(rows: List<RankingRow>?) = rows.orEmpty().ids().toSet()
        for (order in CrossingOrder.entries) {
            val plan = GroupStage.withKnockout(groups, GroupStageOptions(qualifiersPerGroup = 1, bestOfNextPlace = 1, order = order))
            // 3 e 6 vencem tudo no grupo e saem.
            val context = StandingsContext(SportRankings.TABLE_TENNIS, out = setOf(3, 6))
            val results = plan.playAll(context) { m ->
                val home = m.home.participantId!!
                val away = m.away.participantId!!
                fun key(id: Long) = if (id == 3L || id == 6L) 0L else id
                MatchReport(m.match.id, if (key(home) < key(away)) Side.A else Side.B, sheet = if (key(home) < key(away)) ScoreSheet.sets(11 to 3) else ScoreSheet.sets(3 to 11))
            }
            val done = plan.resolve(results, context)
            assertEquals(listOf(listOf(1L, 2L, 4L, 3L), listOf(5L, 7L, 8L, 6L)), done.groups.map { it.rows.ids() })
            assertEquals(listOf(setOf(1L, 5L), setOf(2L, 7L), setOf(4L, 8L), emptySet()), (1..4).map { ids(done.crossGroups[it]?.rows) })
            val inBracket = done.matches.filter { it.match.stage != PlanStage.GROUP }.flatMap { listOfNotNull(it.home.participantId, it.away.participantId) }.toSet()
            assertEquals(3, inBracket.size)
            assertTrue(inBracket.containsAll(listOf(1L, 5L)) && inBracket.none { it in context.out })
            assertEquals(context.out, done.finalPlacements().last().participants.toSet())
            // Sem informar quem saiu, ele ocupa o primeiro lugar.
            assertEquals(setOf(3L, 6L), ids(plan.resolve(results.filter { it.matchId.startsWith("G") }, context.copy(out = emptySet())).crossGroups[1]?.rows))
        }
    }

    /** Grupo de 4 decidido nos jogos: quem venceu o grupo e saiu entrega o lugar ao seguinte. */
    @Test
    fun whoLeftTheModifiedGroupGivesThePlaceAway() {
        val plan = GroupStage.withKnockout(listOf(range(4), (5L..8L).toList()), GroupStageOptions(qualifiersPerGroup = 2, modifiedGroupsOfFour = true, order = CrossingOrder.FIXED))
        val results = plan.playAll().filter { r -> plan.matches.first { it.id == r.matchId }.stage == PlanStage.GROUP }
        fun entrants(out: Set<Long>) = plan.resolve(results, StandingsContext(out = out)).matches.filter { it.match.stage != PlanStage.GROUP }
            .flatMap { listOfNotNull(it.home.participantId, it.away.participantId) }.toSet()
        val full = entrants(emptySet())
        assertEquals(4, full.size)
        val winner = full.min()
        assertTrue(entrants(setOf(winner)).let { it.size == 4 && winner !in it })
        // Antes do fim, ninguém é dado como classificado por engano.
        val early = plan.resolve(results.take(2), StandingsContext(out = setOf(winner)))
        assertTrue(early.matches.filter { it.match.stage != PlanStage.GROUP }.all { it.state == MatchState.WAITING })
    }

    @Test
    fun swissWithSomeoneDisqualified() {
        val rules = SportRankings.SWISS.copy(points = SportRankings.OTHER.points, walkoverSheet = SportRankings.OTHER.walkoverSheet)
        val games = listOf(units(1, 2, 0, 0), units(3, 4, 0, 0), units(1, 3, 0, 0), units(2, 4, 0, 0))
        val input = RankingInput(range(4), games, out = setOf(2))
        val rows = Ranking.compute(input, rules)
        assertConsistent(input, rules, rows)
        assertEquals(2L, rows.last().participantId)
        assertEquals(3, rows.count { it.below != null || it.above != null })
        assertEquals(listOf(1, 2, 3), rows.flatMap { it.explanation }.filter { it.metric == Metric.DRAW }.distinct().single().values.values.map { it.num.toInt() }.sorted())
    }

    @Test
    fun partialPlacesOnlyWhoPlayed() {
        // 1 venceu 2 e 3 pelo mesmo placar; 4 ainda não jogou e tem as mesmas zero vitórias deles.
        val rules = SportRankings.BEACH_TENNIS
        val input = RankingInput(range(4), listOf(set(1, 2, 6 to 3), set(1, 3, 6 to 3)), placeOnlyWhoPlayed = true)
        val rows = Ranking.compute(input, rules)
        assertConsistent(input, rules, rows)
        assertEquals(1L to 4L, rows.first().participantId to rows.last().participantId)
        assertEquals(listOf(false, false, false, true), rows.map { it.unplaced })
        val step = rows[1].explanation.last()
        assertEquals(setOf(2L, 3L), step.tied)
        assertEquals(listOf(SkipReason.NOT_PLAYED), step.skipped.map { it.reason })
        val before = Ranking.compute(input.copy(placeOnlyWhoPlayed = false), rules).flatMap { it.explanation }.flatMap { it.skipped }
        assertTrue(before.any { it.reason == SkipReason.ONLY_FOR_TWO })

        val plan = GroupStage.roundRobin(range(4))
        val context = StandingsContext(rules, placeOnlyWhoPlayed = true, out = setOf(4))
        val all = plan.playAll(context)
        val first = plan.matches.first { it.home == Slot.Participant(1) && it.away != Slot.Participant(4) || it.away == Slot.Participant(1) && it.home != Slot.Participant(4) }
        val partial = plan.resolve(all.filter { it.matchId == first.id }, context).groups.single().rows
        assertEquals(listOf(false, false, true, false), partial.map { it.unplaced })
        assertEquals(listOf(false, false, false, true), partial.map { it.excluded })
        assertTrue(plan.resolve(all, context).groups.single().rows.none { it.unplaced })
    }

    /** Pickleball: o confronto entre os três foi olhado e empatou; no futebol, com três, ele nem é olhado. */
    @Test
    fun directAmongThreeThatEndedEqual() {
        val games = listOf(set(1, 2, 11 to 9), set(2, 3, 11 to 1), set(3, 1, 11 to 5), set(1, 4, 11 to 9), set(2, 4, 11 to 9), set(3, 4, 11 to 9))
        fun unused(rules: RankingRules) = Ranking.compute(RankingInput(range(4), games), rules).flatMap { it.unusedDirects }.distinct()
        val pickleball = unused(SportRankings.PICKLEBALL)
        assertTrue(pickleball.isNotEmpty())
        for (direct in pickleball) {
            assertEquals(UnusedDirectReason.MORE_THAN_TWO_TIED, direct.reason)
            assertEquals(Metric.UNIT_DIFFERENCE, direct.decidedBy)
            assertEquals(range(3).toSet(), direct.equalAmong)
        }
        assertTrue(unused(SportRankings.BEACH_TENNIS).let { it.isNotEmpty() && it.all { d -> d.equalAmong.isEmpty() } })
    }

    /** Vitórias separou o terceiro; olhada de novo só entre os dois, a linha não diria nada novo. */
    @Test
    fun separatedCriterionIsNotRepeated() {
        val games = listOf(
            units(1, 11, 3, 0), units(1, 12, 0, 1), units(1, 13, 0, 1), units(2, 11, 2, 0), units(2, 12, 0, 1), units(2, 13, 0, 1),
            units(3, 11, 0, 0), units(3, 12, 0, 0), units(3, 13, 0, 0),
        )
        val rows = Ranking.compute(RankingInput(range(3), games), SportRankings.BEACH_SOCCER.copy(points = PointsTable.of(3, 1, 0), criteria = all(Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE)))
        assertEquals(range(3), rows.ids())
        val (wins, difference) = rows[0].explanation
        assertEquals(listOf(Metric.WINS, Metric.UNIT_DIFFERENCE), listOf(wins.metric, difference.metric))
        assertEquals(listOf(Metric.POINTS), wins.equal.map { it.metric })
        assertTrue(difference.equal.isEmpty())
    }

    /** Fora ou sem jogo, quem não conta para ninguém não muda nada: é como se não estivesse na lista. */
    @Test
    fun whoDoesNotCountIsInvisible() {
        val random = Random(2423)
        var compared = 0
        var erased = 0
        repeat(500) {
            val base = randomInput(random)
            val gone = base.participants.random(random)
            for (rules in everyRule) {
                val plain = Ranking.compute(base, rules)
                for (input in listOf(base.copy(out = setOf(gone)), base.copy(placeOnlyWhoPlayed = true), base.copy(out = setOf(gone), placeOnlyWhoPlayed = true))) {
                    val rows = Ranking.compute(input, rules)
                    assertConsistent(input, rules, rows)
                    fun totals(all: List<RankingRow>) = all.associate { it.participantId to it.figures().copy(position = 0, excluded = false, unplaced = false) }
                    assertEquals(totals(plain), totals(rows))
                    val row = rows.first { it.participantId == gone }
                    if (rules.edition != RankingEdition.REVISED || row.played > 0 || !(row.excluded || row.unplaced)) continue
                    fun others(all: List<RankingRow>) = all.filter { it.participantId != gone }.map { it.copy(position = 0) }
                    compared++
                    assertEquals(others(rows), others(Ranking.compute(input.copy(participants = input.participants - gone), rules)))

                    val own = input.encounters.filter { gone in it.sideA + it.sideB }
                    val blameless = own.all { it.ending != MatchEnding.CANCELLED && it.winner != null && (!it.ending.removesLoser || gone !in if (it.winner == Side.A) it.sideA else it.sideB) }
                    if (!blameless || rules.keepsAnnulledCards || rules.absence == AbsencePolicy.ANNUL_MATCH) continue
                    erased++
                    val last = input.copy(encounters = input.encounters - own.toSet() + own)
                    val without = input.copy(participants = input.participants - gone, encounters = input.encounters - own.toSet())
                    fun quiet(all: List<RankingRow>) = others(all).map { it.copy(ignored = emptyList()) }
                    assertEquals(quiet(Ranking.compute(last, rules)), quiet(Ranking.compute(without, rules)))
                }
            }
        }
        assertTrue(compared > 500 && erased > 100, "$compared $erased")
    }

    /** Na parcial, quem só faltou não tem posição, de um lado ou dos dois; quem venceu por W.O. tem. Na final, nada muda. */
    @Test
    fun partialWithOnlyOwnAbsences() {
        fun wo(a: Long, b: Long, winner: Side?) = Encounter(a, b, winner).copy(ending = if (winner == null) MatchEnding.DOUBLE_WALKOVER else MatchEnding.WALKOVER)
        val cases = listOf(
            listOf(wo(1, 2, Side.A)) to setOf(2L),
            listOf(wo(1, 2, Side.B)) to setOf(1L),
            listOf(wo(1, 2, null)) to setOf(1L, 2L),
            listOf(wo(1, 2, Side.A), wo(3, 4, Side.B)) to setOf(2L, 3L),
            listOf(wo(1, 2, null), wo(3, 4, Side.A)) to setOf(1L, 2L, 4L),
            listOf(wo(1, 2, Side.A), wo(3, 2, Side.A), wo(2, 4, Side.B)) to setOf(2L),
        )
        val sports = listOf(
            SportRankings.FOOTBALL, SportRankings.BEACH_SOCCER, SportRankings.HANDBALL, SportRankings.BASKETBALL, SportRankings.VOLLEYBALL,
            SportRankings.BEACH_VOLLEYBALL, SportRankings.TABLE_TENNIS, SportRankings.SWISS,
        )
        for (rules in sports) for ((games, absent) in cases) {
            val input = RankingInput(range(6), games + units(5, 6, 1, 0), placeOnlyWhoPlayed = true)
            val rows = Ranking.compute(input, rules)
            assertConsistent(input, rules, rows)
            val present = games.flatMap { it.sideA + it.sideB }.toSet() - absent
            assertEquals(range(6).toSet() - present - absent - setOf(5L, 6L) + absent, rows.filter { it.unplaced }.ids().toSet())
            assertTrue(rows.filter { it.participantId in absent }.all { it.losses > 0 && it.explanation.isEmpty() && it.above == null && it.below == null })
            // Jogou um jogo, mesmo perdendo: entra, e a falta conta nos totais.
            val played = Ranking.compute(input.copy(encounters = input.encounters + units(absent.first().toInt(), 5, 0, 3)), rules).first { it.participantId == absent.first() }
            assertTrue(!played.unplaced && played.losses == games.count { absent.first() in it.sideA + it.sideB } + 1)
        }

        val plan = GroupStage.roundRobin(range(4))
        val context = StandingsContext(SportRankings.FOOTBALL, placeOnlyWhoPlayed = true)
        val missed = plan.matches.map { MatchReport(it.id, null, MatchEnding.DOUBLE_WALKOVER) }
        assertTrue(plan.resolve(missed.take(1), context).groups.single().rows.all { it.unplaced })
        assertEquals(plan.resolve(missed, context.copy(placeOnlyWhoPlayed = false)).groups, plan.resolve(missed, context).groups)
        assertTrue(plan.resolve(missed, context).groups.single().rows.none { it.unplaced })
    }

    /** Rodízio: 1, 2 (na mesma dupla e uma em cada) e 3 faltas no primeiro jogo. O W.O. não conta para os outros três. */
    @Test
    fun partialRotationWithOnlyAbsences() {
        val rules = SportRankings.SUPER_INDIVIDUAL.withScoring(ScoringPresets.BEACH_TENNIS_GROUP)
        val first = PairGame(1, 2, 3, 4)
        for (absent in listOf(setOf(1L), setOf(3L), setOf(1L, 2L), setOf(3L, 4L), setOf(1L, 3L), setOf(1L, 2L, 3L), setOf(2L, 3L, 4L))) {
            val walkover = Rotation.walkover(first, absent, ScoringPresets.BEACH_TENNIS_GROUP)
            val input = RankingInput(range(8), listOf(walkover), placeOnlyWhoPlayed = true)
            assertTrue(Ranking.compute(input, rules).all { it.unplaced })
            // 7 e 8 perderam de 6 a 0, o mesmo número da falta: têm posição, e quem faltou não entra no empate deles.
            val next = input.copy(encounters = listOf(walkover, Rotation.encounter(PairGame(5, 6, 7, 8), 6, 0)))
            val rows = Ranking.compute(next, rules)
            assertConsistent(next, rules, rows)
            assertEquals(setOf(5L, 6L, 7L, 8L), rows.filter { !it.unplaced }.ids().toSet())
            assertTrue(rows.flatMap { it.explanation }.none { step -> step.tied.any { it in absent } })
            assertEquals(absent, rows.filter { it.unplaced && it.losses == 1 }.ids().toSet())
        }
        // Fora do rodízio que anula, o parceiro de quem faltou não faltou.
        val kept = Encounter(listOf(1, 2), listOf(3, 4), Side.B, ScoreSheet.sets(0 to 6), MatchEnding.WALKOVER, absent = setOf(1))
        val rows = Ranking.compute(RankingInput(range(4), listOf(kept), placeOnlyWhoPlayed = true), rules.copy(absence = AbsencePolicy.STANDARD_SCORE, withdrawal = AbsencePolicy.STANDARD_SCORE))
        assertEquals(listOf(1L), rows.filter { it.unplaced }.ids())
    }

    /** Basquete: iguais em pontos entre os três, mas o saldo ENTRE eles separou. Não terminaram iguais. */
    @Test
    fun directDecidedAmongTheTied() {
        val games = listOf(units(1, 2, 1, 0), units(2, 3, 5, 0), units(3, 1, 3, 0))
        val rows = Ranking.compute(RankingInput(range(3), games), SportRankings.BASKETBALL)
        assertEquals(2L, rows.first().participantId)
        val direct = rows.flatMap { it.unusedDirects }.distinct().first { it.winner == 1L && it.loser == 2L }
        assertEquals(Metric.UNIT_DIFFERENCE, direct.decidedBy)
        assertTrue(direct.equalAmong.isEmpty())
        val step = rows.first().explanation.first { 1L in it.separatedFrom(2) }
        assertEquals(Scope.AMONG_TIED to range(3).toSet(), step.scope to step.tied)

        var general = 0
        var among = 0
        val random = Random(2424)
        repeat(400) {
            val input = randomInput(random)
            for (rules in everyRule) for (row in Ranking.compute(input, rules)) for (d in row.unusedDirects.filter { it.loser == row.participantId }) {
                val split = row.explanation.first { d.winner in it.separatedFrom(d.loser) }
                if (split.scope == Scope.AMONG_TIED) { among++; assertTrue(d.equalAmong.isEmpty()) }
                if (d.equalAmong.isNotEmpty()) { general++; assertTrue(split.scope == Scope.ALL && d.equalAmong.containsAll(listOf(d.winner, d.loser))) }
            }
        }
        assertTrue(general > 20 && among > 20, "$general $among")
    }

    /** 1 faltou a um jogo contra 2 e venceu 2 no outro: só este é confronto, nas duas linhas. */
    @Test
    fun directCountsOnlyGamesValidForBoth() {
        for (scoring in listOf(ScoringPresets.BEACH_TENNIS_GROUP, ScoringPresets.PADEL, ScoringPresets.PICKLEBALL)) {
            val rules = SportRankings.SUPER_INDIVIDUAL.withScoring(scoring)
            fun won(game: PairGame) = Encounter(game.sideA, game.sideB, Side.A, scoring.walkoverSheet())
            // O faltoso dos dois lados da quadra; na segunda rodada, 4 perde (só 1 e 2 empatados) ou 5 perde (1, 2 e 5).
            for (first in listOf(PairGame(1, 3, 2, 4), PairGame(2, 4, 1, 3))) for (third in listOf(4L, 5L)) {
                val games = listOf(Rotation.walkover(first, setOf(1L), scoring), won(PairGame(1, 5, 2, 6)), won(PairGame(2, 3, third, 6)))
                // A ordem à mão prova que, com três empatados, a linha dos vizinhos também cita só o que valeu.
                val input = RankingInput(range(6), games, manualOrder = listOf(1L, 2L, 5L))
                val rows = Ranking.compute(input, rules)
                assertConsistent(input, rules, rows)
                val one = rows.first { it.participantId == 1L }
                val two = rows.first { it.participantId == 2L }
                val mine = assertNotNull(one.below)
                val theirs = assertNotNull(two.above)
                assertEquals(2L to 1L, mine.participantId to theirs.participantId)
                assertEquals(listOf<Int?>(1) to listOf<Int?>(1), mine.games.map { it.game } to theirs.games.map { it.game })
                assertEquals(Ratio.ONE to Ratio.ZERO, mine.games.single().value to theirs.games.single().value)
                assertTrue((mine.games + theirs.games).all { it.ending == MatchEnding.NORMAL })
                assertEquals(1L, mine.directWinner)
                assertEquals(if (third == 4L) Metric.HEAD_TO_HEAD else Metric.DRAW, mine.metric)
                assertEquals(if (third == 4L) setOf(1L, 2L) else setOf(1L, 2L, 5L), one.explanation[mine.step].tied)
                // A falta continua na conta de quem faltou, e só na dele.
                assertEquals(listOf(1, 0), listOf(one, two).map { row -> row.explanation.first().parcels.getValue(row.participantId).count { it.game == 0 } })
            }
        }
        // Super 8 inteiro, com faltas ao acaso: o esperado sai dos jogos lançados, sem o motor.
        val scoring = ScoringPresets.BEACH_TENNIS_GROUP
        val rules = SportRankings.SUPER_INDIVIDUAL.withScoring(scoring)
        val seen = mutableMapOf(2 to 0, 3 to 0)
        val random = Random(2425)
        repeat(4000) {
            val games = List(random.nextInt(6, 15)) {
                val (a, b, c, d) = range(8).shuffled(random)
                val game = PairGame(a, b, c, d)
                if (random.nextInt(4) == 0) Rotation.walkover(game, game.players.shuffled(random).take(random.nextInt(1, 3)).toSet(), scoring)
                else if (random.nextBoolean()) Rotation.encounter(game, 6, random.nextInt(2) * 4) else Rotation.encounter(game, random.nextInt(2) * 4, 6)
            }
            val input = RankingInput(range(8), games, seed = random.nextLong())
            val rows = Ranking.compute(input, rules)
            assertConsistent(input, rules, rows)
            for (row in rows) for (near in listOfNotNull(row.above, row.below)) {
                fun faced(match: Encounter) = listOf(match.sideA to match.sideB, match.sideB to match.sideA).any { (x, y) -> row.participantId in x && near.participantId in y }
                // Vale para os dois: jogado, ou os dois faltaram (derrota de ambos).
                fun forBoth(match: Encounter) = match.ending == MatchEnding.NORMAL || match.absent.containsAll(listOf(row.participantId, near.participantId))
                val expected = games.indices.filter { faced(games[it]) && forBoth(games[it]) }
                assertEquals(expected, near.games.map { it.game })
                val missedOne = games.any { faced(it) && row.participantId in it.absent && !forBoth(it) }
                if (missedOne && expected.isNotEmpty() && near.metric == Metric.HEAD_TO_HEAD) {
                    val size = if (row.explanation.any { !it.opening && near.participantId in it.tied && it.tied.size > 2 }) 3 else 2
                    seen[size] = seen.getValue(size) + 1
                }
            }
        }
        assertTrue(seen.values.all { it > 5 }, "$seen")
    }

    /** Areia, primeiros de cada grupo: vitórias não separou os três nem os dois que sobraram. Diz uma vez só. */
    @Test
    fun equalCriterionIsNotRepeatedAfterRestart() {
        val games = listOf(units(1, 11, 5, 0), units(2, 12, 3, 1), units(3, 13, 2, 0))
        val rules = SportRankings.BEACH_SOCCER.copy(criteria = all(Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR))
        val rows = Ranking.compute(RankingInput(range(3), games), rules)
        assertEquals(listOf(1L, 2L, 3L), rows.ids())
        val path = rows[1].explanation
        assertEquals(listOf(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR), path.takeLast(2).map { it.metric })
        assertEquals(1, path.flatMap { it.equal }.count { it.metric == Metric.WINS })
    }

    /** Cada linha aponta para o seu critério na regra, e as que não separaram já vêm nessa ordem. */
    private fun assertRuleOrder(step: TieStep, rules: RankingRules) {
        val equal = step.equal.map { Triple(it.index, it.metric, it.scope) }
        val skipped = step.skipped.map { Triple(it.index, it.metric, it.scope) }
        for (lines in listOf(equal, skipped)) assertEquals(lines.map { it.first }.distinct().sorted(), lines.map { it.first })
        for ((index, metric, scope) in equal + skipped + Triple(step.index, step.metric, step.scope)) {
            val criterion = rules.criteria.getOrElse(index) { Criterion(Metric.DRAW) }
            assertEquals(criterion.metric to if (metric == Metric.HEAD_TO_HEAD) Scope.AMONG_TIED else criterion.scope, metric to scope)
        }
        assertTrue((equal + skipped).all { it.first < step.index })
        assertEquals(step.parcels.keys, step.tallies.keys)
    }

    /** A soma das parcelas dá o número mostrado, refeita aqui sem o motor. */
    private fun assertSum(step: TieStep, id: Long, rules: RankingRules) {
        val shown = step.values.getValue(id)
        val parcels = step.parcels.getValue(id).filter { it.counted }
        val sum = parcels.fold(Ratio.ZERO) { acc, p -> acc + p.value }
        val tally = step.tallies.getValue(id)
        assertEquals(sum to parcels.count { it.game != null }, tally.sum to tally.games)
        tally.divisor?.let { if (it != Ratio.ZERO) assertEquals(shown, sum / it) }
        if (shown.isNone) return assertTrue(sum == Ratio.ZERO && parcels.all { it.base == null || it.base == Ratio.ZERO })
        if (parcels.all { it.base == null }) return assertEquals(sum, shown)
        val base = parcels.fold(Ratio.ZERO) { acc, p -> acc + (p.base ?: Ratio.ZERO) }
        when {
            base != Ratio.ZERO -> assertTrue(abs(sum.toDouble() / base.toDouble() - shown.toDouble()) < 1e-9)
            rules.zeroAsOne -> assertEquals(sum, shown)
            else -> assertTrue(shown.isInfinite || shown == Ratio.ZERO)
        }
    }

    @Test
    fun aloneInTheGroup() {
        val row = Ranking.compute(RankingInput(listOf(1L), emptyList()), SportRankings.FOOTBALL).single()
        assertTrue(row.explanation.isEmpty())
        assertNull(row.above)
        assertNull(row.below)
        val ranking = Ranking.compute(RankingInput(listOf(1L, 2L), emptyList(), externalRank = mapOf(2L to 5)), SportRankings.TENNIS_ITF)
        assertEquals(listOf(2L, 1L), ranking.ids())
        val skipped = Ranking.compute(RankingInput(listOf(1L, 2L), emptyList()), SportRankings.TENNIS_ITF)[0].explanation.single().skipped
        assertEquals(setOf(SkipReason.NOT_PLAYED, SkipReason.NO_RANKING), skipped.map { it.reason }.toSet())
    }
}
