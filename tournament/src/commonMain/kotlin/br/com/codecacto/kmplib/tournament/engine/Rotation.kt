package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import br.com.codecacto.kmplib.tournament.shuffledBy

/** Dupla [a1]+[a2] contra [b1]+[b2]. */
data class PairGame(val a1: Long, val a2: Long, val b1: Long, val b2: Long) {
    val sideA: List<Long> get() = listOf(a1, a2)
    val sideB: List<Long> get() = listOf(b1, b2)
    val players: List<Long> get() = listOf(a1, a2, b1, b2)
}

/** [games] na ordem das quadras. */
data class RotationRound(val number: Int, val games: List<PairGame>, val resting: List<Long> = emptyList())

/** Quantas vezes cada par de atletas jogou junto e contra. */
class PairingCount private constructor(
    private val partners: Map<Pair<Long, Long>, Int>,
    private val opponents: Map<Pair<Long, Long>, Int>,
) {
    fun partners(a: Long, b: Long): Int = partners[key(a, b)] ?: 0
    fun opponents(a: Long, b: Long): Int = opponents[key(a, b)] ?: 0

    companion object {
        private fun key(a: Long, b: Long) = if (a < b) a to b else b to a

        fun of(rounds: List<RotationRound>): PairingCount {
            val partners = HashMap<Pair<Long, Long>, Int>()
            val opponents = HashMap<Pair<Long, Long>, Int>()
            for (game in rounds.flatMap { it.games }) {
                for ((x, y) in listOf(game.a1 to game.a2, game.b1 to game.b2)) {
                    partners[key(x, y)] = (partners[key(x, y)] ?: 0) + 1
                }
                for (x in game.sideA) for (y in game.sideB) opponents[key(x, y)] = (opponents[key(x, y)] ?: 0) + 1
            }
            return PairingCount(partners, opponents)
        }
    }
}

/**
 * Rodízio de parceiros: Super 8, 12 e 16 individuais, americano e mexicano.
 *
 * Com 4, 5, 8, 9, 12, 13 e 16 atletas a tabela é PERFEITA: cada um joga com cada parceiro 1 vez e
 * contra cada adversário 2 vezes. Com 6, 7, 10, 11, 14 ou 15 isso não existe; use [balanced].
 */
object Rotation {
    val PERFECT_SIZES: Set<Int> = setOf(4, 5, 8, 9, 12, 13, 16)

    /** Primeira rodada das tabelas cíclicas. As outras somam 1 a cada número; o último (quando par) não gira. */
    private val CYCLIC = mapOf(
        4 to listOf(4, 1, 2, 3),
        5 to listOf(5, 2, 3, 4),
        8 to listOf(8, 1, 2, 4, 7, 3, 5, 6),
        12 to listOf(12, 1, 2, 4, 11, 5, 6, 9, 10, 3, 7, 8),
        13 to listOf(13, 2, 6, 9, 12, 3, 4, 11, 10, 5, 7, 8),
        16 to listOf(16, 1, 2, 3, 15, 6, 7, 10, 14, 9, 5, 12, 13, 11, 4, 8),
    )

    /** 9 atletas não tem tabela cíclica: vai inteira. A folga da rodada r é o atleta r. */
    private val NINE = listOf(
        listOf(2, 3, 4, 7, 5, 9, 6, 8), listOf(3, 1, 5, 8, 6, 7, 4, 9), listOf(1, 2, 6, 9, 4, 8, 5, 7),
        listOf(5, 6, 7, 1, 8, 3, 9, 2), listOf(6, 4, 8, 2, 9, 1, 7, 3), listOf(4, 5, 9, 3, 7, 2, 8, 1),
        listOf(8, 9, 1, 4, 2, 6, 3, 5), listOf(9, 7, 2, 5, 3, 4, 1, 6), listOf(7, 8, 3, 6, 1, 5, 2, 4),
    )

    /** Tabela perfeita. [players] na ordem do sorteio: o primeiro é o número 1. */
    fun perfect(players: List<Long>): List<RotationRound> {
        require(players.size in PERFECT_SIZES) { "no perfect rotation for ${players.size} players" }
        requireDistinct(players)
        val tables = if (players.size == 9) NINE else {
            val first = CYCLIC.getValue(players.size)
            val ring = if (players.size % 2 == 0) players.size - 1 else players.size
            List(ring) { round -> first.map { if (it > ring) it else (it - 1 + round) % ring + 1 } }
        }
        return tables.mapIndexed { index, table ->
            val games = table.chunked(4).map { (a, b, c, d) -> PairGame(players[a - 1], players[b - 1], players[c - 1], players[d - 1]) }
            RotationRound(index + 1, games, players - games.flatMap { it.players }.toSet())
        }
    }

    /** Super 8 misto: cada homem joga com cada mulher 1 vez e contra cada mulher 1 vez. 4 rodadas. */
    fun mixedEight(men: List<Long>, women: List<Long>): List<RotationRound> {
        require(men.size == 4 && women.size == 4) { "mixed rotation needs 4 men and 4 women" }
        requireDistinct(men + women)
        val table = listOf(
            listOf(1, 1, 2, 2, 3, 3, 4, 4), listOf(1, 2, 3, 4, 2, 1, 4, 3),
            listOf(1, 3, 3, 1, 2, 4, 4, 2), listOf(1, 4, 2, 3, 3, 2, 4, 1),
        )
        return table.mapIndexed { index, row ->
            RotationRound(index + 1, row.chunked(4).map { (h1, m1, h2, m2) ->
                PairGame(men[h1 - 1], women[m1 - 1], men[h2 - 1], women[m2 - 1])
            })
        }
    }

    /**
     * Americano com qualquer número de atletas (mínimo 4) e de rodadas: evita repetir parceiro, depois
     * adversário, e a folga vai para quem folgou menos. Usa a tabela perfeita quando ela existe.
     *
     * @param courts quadras disponíveis; nulo = quantas couberem.
     */
    fun balanced(players: List<Long>, rounds: Int, seed: Long, courts: Int? = null): List<RotationRound> {
        require(players.size >= 4) { "a rotation needs at least 4 players" }
        requireIn("rounds", rounds, 1..EngineLimits.MAX_ROUNDS)
        require(courts == null || courts >= 1) { "courts must be positive" }
        requireDistinct(players)
        val games = minOf(players.size / 4, courts ?: Int.MAX_VALUE)
        if (players.size in PERFECT_SIZES && games == players.size / 4) {
            val table = perfect(players)
            if (rounds <= table.size) return table.take(rounds)
        }
        val random = SeededRandom(seed)
        val state = BalanceState(players)
        return List(rounds) { index ->
            val order = players.shuffledBy(random)
            // sortedBy é estável: entre quem folgou igual, vale o sorteio.
            val resting = order.sortedBy { state.rests(it) }.take(players.size - games * 4)
            val round = state.improve((order - resting.toSet()).chunked(4).map { (a, b, c, d) -> PairGame(a, b, c, d) })
            state.register(round, resting)
            RotationRound(index + 1, round, players.filter { it in resting })
        }
    }

    /**
     * Troca de atleta no meio do rodízio: [entering] fica com o lugar de [leaving] em TODOS os jogos e assume os
     * resultados dele. É a saída preferida quando alguém não pode continuar; sem substituto, lance W.O. com
     * [Encounter.absent]. Quem guarda o lugar por número só precisa trocar a pessoa daquele número.
     */
    fun substitute(rounds: List<RotationRound>, leaving: Long, entering: Long): List<RotationRound> {
        val players = rounds.flatMap { round -> round.games.flatMap { it.players } + round.resting }.toSet()
        require(leaving in players) { "$leaving is not in the rotation" }
        require(entering !in players) { "$entering is already in the rotation" }
        fun swap(id: Long) = if (id == leaving) entering else id
        return rounds.map { round ->
            round.copy(
                games = round.games.map { PairGame(swap(it.a1), swap(it.a2), swap(it.b1), swap(it.b2)) },
                resting = round.resting.map(::swap),
            )
        }
    }

    /** Jogo que não aconteceu porque [absent] faltou. Sem faltosos do outro lado, ele "vence", mas nada conta para ele. */
    fun walkover(game: PairGame, absent: Set<Long>, scoring: ScoringRules? = null): Encounter {
        require(absent.isNotEmpty() && game.players.containsAll(absent)) { "absent players must be in the game" }
        val a = game.sideA.any { it in absent }
        val winner = if (a && game.sideB.any { it in absent }) null else if (a) Side.B else Side.A
        return Encounter(
            game.sideA, game.sideB, winner, winner?.let { scoring?.walkoverSheet()?.from(it) },
            if (winner == null) MatchEnding.DOUBLE_WALKOVER else MatchEnding.WALKOVER, absent = absent,
        )
    }

    /** Resultado de um jogo do rodízio para [Ranking]. */
    fun encounter(game: PairGame, unitsA: Int, unitsB: Int): Encounter =
        Encounter.of(game.sideA, game.sideB, unitsA, unitsB)

    /** Final opcional do Super 8: 1º + 4º contra 2º + 3º. [ranking] do melhor para o pior. */
    fun finalGame(ranking: List<Long>): PairGame {
        require(ranking.size >= 4) { "the final needs 4 players" }
        return PairGame(ranking[0], ranking[3], ranking[1], ranking[2])
    }

    private fun requireDistinct(players: List<Long>) =
        require(players.toSet().size == players.size) { "players must not repeat" }

    private class BalanceState(players: List<Long>) {
        private val partners = HashMap<Long, HashMap<Long, Int>>()
        private val opponents = HashMap<Long, HashMap<Long, Int>>()
        private val rests = HashMap<Long, Int>()

        init {
            for (player in players) {
                partners[player] = HashMap()
                opponents[player] = HashMap()
            }
        }

        fun rests(player: Long) = rests[player] ?: 0

        // Custo MARGINAL de mais um encontro: minimiza a soma dos quadrados ao longo do torneio.
        private fun partnerCost(a: Long, b: Long) = 10 * (2 * (partners.getValue(a)[b] ?: 0) + 1)
        private fun opponentCost(a: Long, b: Long) = 3 * (2 * (opponents.getValue(a)[b] ?: 0) + 1)

        private fun cost(g: PairGame): Int = partnerCost(g.a1, g.a2) + partnerCost(g.b1, g.b2) +
            opponentCost(g.a1, g.b1) + opponentCost(g.a1, g.b2) + opponentCost(g.a2, g.b1) + opponentCost(g.a2, g.b2)

        /** Troca atletas de lugar enquanto o custo cair. */
        fun improve(start: List<PairGame>): List<PairGame> {
            val seats = start.flatMap { it.players }.toMutableList()
            fun game(index: Int) = seats.subList(index * 4, index * 4 + 4).let { PairGame(it[0], it[1], it[2], it[3]) }
            fun costOf(i: Int, j: Int) = cost(game(i / 4)) + if (i / 4 == j / 4) 0 else cost(game(j / 4))
            var improved = true
            while (improved) {
                improved = false
                for (i in seats.indices) for (j in i + 1 until seats.size) {
                    val before = costOf(i, j)
                    val held = seats[i]
                    seats[i] = seats[j]
                    seats[j] = held
                    if (costOf(i, j) < before) {
                        improved = true
                    } else {
                        seats[j] = seats[i]
                        seats[i] = held
                    }
                }
            }
            return start.indices.map(::game)
        }

        fun register(round: List<PairGame>, resting: List<Long>) {
            fun add(map: HashMap<Long, HashMap<Long, Int>>, a: Long, b: Long) {
                map.getValue(a)[b] = (map.getValue(a)[b] ?: 0) + 1
                map.getValue(b)[a] = (map.getValue(b)[a] ?: 0) + 1
            }
            for (game in round) {
                add(partners, game.a1, game.a2)
                add(partners, game.b1, game.b2)
                for (a in game.sideA) for (b in game.sideB) add(opponents, a, b)
            }
            resting.forEach { rests[it] = rests(it) + 1 }
        }
    }
}

enum class MexicanPairing { FIRST_WITH_FOURTH, FIRST_WITH_THIRD }

/** Mexicano: a rodada seguinte sai da classificação. A 1ª é a de [Rotation.balanced]. */
object Mexican {

    /**
     * @param ranking atletas do melhor para o pior, com a última rodada fechada.
     * @param history rodadas anteriores (para folga e parceiro seguido).
     * @param avoidSamePartner usa a outra combinação da quadra quando alguém repetiria o último parceiro.
     */
    fun nextRound(
        ranking: List<Long>,
        history: List<RotationRound>,
        pairing: MexicanPairing = MexicanPairing.FIRST_WITH_FOURTH,
        avoidSamePartner: Boolean = false,
        courts: Int? = null,
    ): RotationRound {
        require(ranking.size >= 4) { "a round needs at least 4 players" }
        require(courts == null || courts >= 1) { "courts must be positive" }
        require(ranking.toSet().size == ranking.size) { "players must not repeat" }
        val games = minOf(ranking.size / 4, courts ?: Int.MAX_VALUE)
        val rests = history.flatMap { it.resting }.groupingBy { it }.eachCount()
        val resting = ranking.reversed().sortedBy { rests[it] ?: 0 }.take(ranking.size - games * 4).toSet()
        val last = history.lastOrNull()?.games.orEmpty().flatMap { listOf(setOf(it.a1, it.a2), setOf(it.b1, it.b2)) }.toSet()
        val round = ranking.filter { it !in resting }.chunked(4).map { (first, second, third, fourth) ->
            val outer = PairGame(first, fourth, second, third)
            val cross = PairGame(first, third, second, fourth)
            val (preferred, other) = if (pairing == MexicanPairing.FIRST_WITH_FOURTH) outer to cross else cross to outer
            fun repeats(game: PairGame) = setOf(game.a1, game.a2) in last || setOf(game.b1, game.b2) in last
            if (avoidSamePartner && repeats(preferred) && !repeats(other)) other else preferred
        }
        return RotationRound(history.size + 1, round, ranking.filter { it in resting })
    }
}
