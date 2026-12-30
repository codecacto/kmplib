package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side

/** Um jogo do sobe e desce. [court] 1 é a quadra do rei. */
data class LadderGame(val court: Int, val sideA: List<Long>, val sideB: List<Long>)

data class LadderResult(val game: LadderGame, val winner: Side, val unitsA: Int = 0, val unitsB: Int = 0)

/**
 * @property finalCourt quadra em que terminou, já contando a última subida ou descida.
 * @property winsOnTopCourt vitórias na quadra 1.
 */
data class LadderRow(val position: Int, val participantId: Long, val finalCourt: Int, val winsOnTopCourt: Int, val difference: Int)

/**
 * Rei da quadra no modo SOBE E DESCE: quem vence sobe uma quadra, quem perde desce; na quadra 1 o
 * vencedor fica, na última o perdedor fica. (O modo por rali é outro produto e não está aqui.)
 */
object CourtLadder {

    /** Primeira rodada: os dois (ou quatro, se [individual]) primeiros começam na quadra 1. */
    fun firstRound(ranked: List<Long>, individual: Boolean = false): List<LadderGame> {
        val perCourt = if (individual) 4 else 2
        require(ranked.size >= perCourt && ranked.size % perCourt == 0) { "entrants must fill the courts" }
        require(ranked.toSet().size == ranked.size) { "participants must not repeat" }
        return ranked.chunked(perCourt).mapIndexed { index, group -> gameOf(index + 1, group) }
    }

    /**
     * Rodada seguinte. No individual, os parceiros se separam: cada um joga com quem chegou da outra
     * quadra.
     */
    fun nextRound(results: List<LadderResult>): List<LadderGame> =
        arrivals(results).map { (court, groups) ->
            val (up, down) = groups
            if (up.size == 1) LadderGame(court, up, down) else LadderGame(court, listOf(up[0], down[0]), listOf(up[1], down[1]))
        }

    /** Quadra final, depois vitórias na quadra 1, depois saldo; persistindo, a ordem da quadra. */
    fun ranking(rounds: List<List<LadderResult>>): List<LadderRow> {
        require(rounds.isNotEmpty()) { "there is no round to rank" }
        val finalOrder = arrivals(rounds.last()).flatMap { (court, groups) -> groups.toList().flatten().map { it to court } }
        val all = rounds.flatten()
        return finalOrder.map { (id, court) ->
            val own = all.mapNotNull { r -> if (id in r.game.sideA) r to Side.A else if (id in r.game.sideB) r to Side.B else null }
            LadderRow(
                position = 0,
                participantId = id,
                finalCourt = court,
                winsOnTopCourt = own.count { (r, side) -> r.game.court == 1 && r.winner == side },
                difference = own.sumOf { (r, side) -> if (side == Side.A) r.unitsA - r.unitsB else r.unitsB - r.unitsA },
            )
        }.sortedWith(compareBy<LadderRow> { it.finalCourt }.thenByDescending { it.winsOnTopCourt }.thenByDescending { it.difference })
            .mapIndexed { index, row -> row.copy(position = index + 1) }
    }

    /** Por quadra: os vencedores que chegam e os perdedores que chegam. */
    private fun arrivals(results: List<LadderResult>): List<Pair<Int, Pair<List<Long>, List<Long>>>> {
        val sorted = results.sortedBy { it.game.court }
        require(sorted.isNotEmpty() && sorted.map { it.game.court } == (1..sorted.size).toList()) { "one result per court" }
        val winners = sorted.map { if (it.winner == Side.A) it.game.sideA else it.game.sideB }
        val losers = sorted.map { if (it.winner == Side.A) it.game.sideB else it.game.sideA }
        val last = sorted.lastIndex
        if (last == 0) return listOf(1 to (winners[0] to losers[0]))
        return sorted.indices.map { court ->
            val fromAbove = if (court == 0) winners[0] else losers[court - 1]
            val fromBelow = if (court == last) losers[last] else winners[court + 1]
            court + 1 to (fromAbove to fromBelow)
        }
    }

    private fun gameOf(court: Int, group: List<Long>) =
        if (group.size == 2) LadderGame(court, group.take(1), group.drop(1))
        else LadderGame(court, listOf(group[0], group[3]), listOf(group[1], group[2]))
}
