package br.com.codecacto.kmplib.tournament.engine

/** Uma rodada do todos contra todos: quem joga (o primeiro é o mandante) e quem folga. */
data class RoundRobinRound(val number: Int, val games: List<Pair<Long, Long>>, val resting: Long? = null)

/** Todos contra todos pelas tabelas de Berger, as mesmas da FIDE (C.05, anexo 1). */
object Berger {

    /** Tabela de números 1..[count] (par). O primeiro de cada par é o mandante. */
    fun table(count: Int): List<List<Pair<Int, Int>>> {
        requireIn("count", count, 2..EngineLimits.MAX_ROUND_ROBIN)
        require(count % 2 == 0) { "Berger tables need an even count" }
        val ring = count - 1
        return List(ring) { round ->
            List(count / 2) { game ->
                fun shift(number: Int) = (number - 1 + round * (count / 2)) % ring + 1
                val first = shift(game + 1)
                when {
                    game > 0 -> first to shift(count - game)
                    round % 2 == 0 -> first to count
                    else -> count to first
                }
            }
        }
    }

    /** Quantas rodadas tem o todos contra todos completo. Com número ímpar, cada um folga uma vez por turno. */
    fun roundCount(participants: Int, doubleRound: Boolean = false): Int {
        requireIn("participants", participants, 2..EngineLimits.MAX_ROUND_ROBIN)
        return (participants + participants % 2 - 1) * if (doubleRound) 2 else 1
    }

    /**
     * @param doubleRound turno e returno, com o mando trocado no returno.
     * @param decisiveLast quantos classificam. Com 1, a última rodada tem 1º × 2º; com 2, tem 2º × 3º
     *   (ITTF 3.7.5.5): o jogo que decide fica por último. Nulo = a tabela pura.
     */
    fun schedule(ids: List<Long>, doubleRound: Boolean = false, decisiveLast: Int? = null): List<RoundRobinRound> {
        requireIn("participants", ids.size, 2..EngineLimits.MAX_ROUND_ROBIN)
        require(ids.toSet().size == ids.size) { "participants must not repeat" }
        val count = ids.size + ids.size % 2
        val numbers = (1..ids.size).toMutableList<Int>()
        val table = table(count)
        if (decisiveLast != null && decisiveLast in 1 until ids.size) {
            placeInLastRound(numbers, table.last(), decisiveLast, decisiveLast + 1)
        }
        // numbers[i] = qual participante ocupa o número i + 1 da tabela.
        val at = { number: Int -> numbers.getOrNull(number - 1)?.let { ids[it - 1] } }
        val first = table.mapIndexed { index, pairs ->
            val games = pairs.mapNotNull { (home, away) -> at(home)?.let { h -> at(away)?.let { a -> h to a } } }
            val rest = pairs.firstOrNull { at(it.first) == null || at(it.second) == null }
            RoundRobinRound(index + 1, games, rest?.let { at(it.first) ?: at(it.second) })
        }
        if (!doubleRound) return first
        return first + first.map { round ->
            RoundRobinRound(round.number + first.size, round.games.map { it.second to it.first }, round.resting)
        }
    }

    private fun placeInLastRound(numbers: MutableList<Int>, last: List<Pair<Int, Int>>, a: Int, b: Int) {
        val real = last.filter { it.first <= numbers.size && it.second <= numbers.size }
        if (real.any { setOf(it.first, it.second) == setOf(a, b) }) return
        val target = real.firstOrNull { a in it.toList() } ?: real.first()
        val seatA = if (target.second == a) target.second else target.first
        val seatB = if (seatA == target.first) target.second else target.first
        fun move(participant: Int, seat: Int) {
            val from = numbers.indexOf(participant)
            numbers[from] = numbers[seat - 1]
            numbers[seat - 1] = participant
        }
        move(a, seatA)
        move(b, seatB)
    }
}
