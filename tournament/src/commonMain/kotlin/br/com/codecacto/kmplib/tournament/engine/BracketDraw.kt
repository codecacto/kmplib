package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.shuffledBy

/** @property seed número de cabeça de chave (1 = melhor). Nulo = sem cabeça. */
data class Entrant(val id: Long, val seed: Int? = null, val association: String? = null)

enum class DrawMode {
    /** Todos entram pela ordem do ranking, sem sorteio. */
    FULL_RANKING,

    /** 1 e 2 fixos; 3–4, 5–8, 9–16 sorteados dentro do bloco; o resto, sorteado. */
    SEEDS_FIXED_REST_DRAWN,
    PURE_DRAW,
}

/**
 * @property seedCount quantos cabeças; nulo = o número oficial da ITF (2 na chave de 8, 4 na de 16, 8
 *   na de 32). Nunca passa de quem tem [Entrant.seed].
 * @property separateAssociations afasta gente da mesma academia. É preferência: o que não der para
 *   separar volta em [Draw.clashes].
 */
data class DrawOptions(
    val mode: DrawMode = DrawMode.SEEDS_FIXED_REST_DRAWN,
    val seedCount: Int? = null,
    val separateAssociations: Boolean = false,
)

/**
 * @property positions vagas por POSIÇÃO de cabeça: o índice 0 é onde entra o cabeça 1. O tamanho é
 *   potência de 2 e sobra é [Slot.Bye].
 * @property clashes pares da mesma associação que se enfrentam na 1ª rodada.
 */
data class Draw(val positions: List<Slot>, val clashes: List<Pair<Long, Long>> = emptyList()) {
    init {
        require(positions.size >= 2 && positions.size and (positions.size - 1) == 0) { "size must be a power of 2" }
    }

    companion object {
        /** Sem sorteio: a ordem da lista é a dos cabeças. Aceita qualquer [Slot], como colocados de grupo. */
        fun ordered(slots: List<Slot>): Draw {
            val size = Brackets.bracketSize(slots.size)
            return Draw(slots + List(size - slots.size) { Slot.Bye })
        }

        fun ofIds(ids: List<Long>): Draw = ordered(ids.map { Slot.Participant(it) })
    }
}

object BracketDraw {

    /** Sorteia a chave. A mesma [seed], os mesmos inscritos na mesma ordem = a mesma chave, sempre. */
    fun draw(entrants: List<Entrant>, options: DrawOptions = DrawOptions(), seed: Long): Draw {
        require(entrants.size >= 2) { "a bracket needs at least 2 entrants" }
        require(options.seedCount == null || options.seedCount >= 0) { "seedCount must not be negative" }
        require(entrants.map { it.id }.toSet().size == entrants.size) { "entrants must not repeat" }
        val size = Brackets.bracketSize(entrants.size)
        val ranked = entrants.sortedBy { it.seed ?: Int.MAX_VALUE }
        val seeded = when (options.mode) {
            DrawMode.FULL_RANKING -> entrants.size
            DrawMode.PURE_DRAW -> 0
            DrawMode.SEEDS_FIXED_REST_DRAWN ->
                minOf(options.seedCount ?: officialSeedCount(size), entrants.count { it.seed != null }, size / 2)
        }
        val random = SeededRandom(seed)
        val fixed = options.mode == DrawMode.FULL_RANKING
        val board = arrayOfNulls<Entrant>(size)
        val blockOf = IntArray(size)
        val positionOfSeed = seedPositions(seeded, if (fixed) null else random)
        positionOfSeed.forEachIndexed { rank, position ->
            board[position] = ranked[rank]
            blockOf[position] = blockStart(rank + 1)
        }
        // O bye é de quem tem direito a ele (os melhores cabeças), onde quer que o sorteio o tenha posto.
        val byes = size - entrants.size
        val byePositions = List(byes) { rank -> size - 1 - (positionOfSeed.getOrNull(rank) ?: rank) }.toSet()
        val rest = ranked.drop(seeded).let { if (fixed) it else it.shuffledBy(random) }.iterator()
        for (position in 0 until size) {
            if (board[position] == null && position !in byePositions) board[position] = rest.next()
        }
        if (options.separateAssociations && !fixed) separate(board, blockOf, byePositions)
        return Draw(board.map { if (it == null) Slot.Bye else Slot.Participant(it.id) }, clashes(board))
    }

    /** ITF Beach Tennis: 2, 4, 8, 16, 32 para chaves de 8, 16, 32, 64, 128. */
    fun officialSeedCount(bracketSize: Int): Int = maxOf(2, bracketSize / 4)

    private fun blockStart(seed: Int): Int {
        if (seed <= 2) return seed
        var end = 4
        while (seed > end) end *= 2
        return end / 2 + 1
    }

    private fun seedPositions(count: Int, random: SeededRandom?): List<Int> {
        if (random == null) return List(count) { it }
        return (1..count).groupBy(::blockStart).values.flatMap { block -> block.map { it - 1 }.shuffledBy(random) }
    }

    private fun clashes(board: Array<Entrant?>): List<Pair<Long, Long>> =
        (0 until board.size / 2).mapNotNull { position ->
            val a = board[position]
            val b = board[board.size - 1 - position]
            if (a?.association != null && a.association == b?.association) a.id to b.id else null
        }

    /** Troca pares do mesmo bloco enquanto isso adiar encontros da mesma associação. */
    private fun separate(board: Array<Entrant?>, blockOf: IntArray, byePositions: Set<Int>) {
        val size = board.size
        val lineOf = IntArray(size)
        Brackets.foldOrder(size).forEachIndexed { line, position -> lineOf[position - 1] = line }
        val rounds = Brackets.roundsOf(size)

        fun cost(position: Int, entrant: Entrant?): Long {
            val association = entrant?.association ?: return 0
            var total = 0L
            for (other in 0 until size) {
                if (other == position || board[other]?.association != association) continue
                total += 1L shl (2 * (rounds - Brackets.meetingRound(lineOf[position], lineOf[other])))
            }
            return total
        }

        fun swap(a: Int, b: Int) {
            val held = board[a]
            board[a] = board[b]
            board[b] = held
        }

        val movable = (0 until size).filter { board[it] != null }
        var improved = true
        while (improved) {
            improved = false
            for (a in movable) for (b in movable) {
                if (b <= a || blockOf[a] != blockOf[b]) continue
                val seeded = blockOf[a] != 0
                if (seeded && (size - 1 - a in byePositions) != (size - 1 - b in byePositions)) continue
                if (board[a]!!.association == board[b]!!.association) continue
                val before = cost(a, board[a]) + cost(b, board[b])
                swap(a, b)
                if (cost(a, board[a]) + cost(b, board[b]) < before) improved = true else swap(a, b)
            }
        }
    }
}
