package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side

/** Jogo já feito no suíço. [away] nulo = folga (vale vitória). [winner] nulo = empate. */
data class SwissGame(val home: Long, val away: Long?, val winner: Side?)

data class SwissRound(
    val number: Int,
    val games: List<Pair<Long, Long>>,
    val resting: Long? = null,
    /** Pares que já tinham se enfrentado: só acontece quando não havia outra saída. */
    val repeated: List<Pair<Long, Long>> = emptyList(),
)

/** @property deciding o jogo classifica ou elimina alguém: no e-sports, é melhor de 3. */
data class CutGame(val home: Long, val away: Long, val deciding: Boolean)

data class CutRound(val games: List<CutGame>, val qualified: List<Long>, val eliminated: List<Long>)

/**
 * Sistema suíço: joga-se contra quem tem a mesma pontuação, sem repetir adversário. **Não é** o sistema
 * holandês completo do FIDE (sem cor de peças): não vale para torneio com rating.
 */
object Swiss {

    /** ⌈log2 n⌉: o bastante para sobrar um só invicto. */
    fun defaultRounds(entrants: Int): Int {
        requireIn("entrants", entrants, 1..EngineLimits.MAX_ENTRANTS)
        return maxOf(1, Int.SIZE_BITS - (entrants - 1).countLeadingZeroBits())
    }

    /**
     * Emparceira a rodada seguinte.
     *
     * @param ranked todos os inscritos, do cabeça 1 ao último.
     * @param history rodadas anteriores, com as folgas.
     * @param withdrawn quem saiu e não é mais emparceirado.
     */
    fun nextRound(ranked: List<Long>, history: List<SwissGame>, withdrawn: Set<Long> = emptySet()): SwissRound {
        require(ranked.toSet().size == ranked.size) { "participants must not repeat" }
        val records = Records(history)
        val number = (ranked.maxOfOrNull { records.played(it) } ?: 0) + 1
        val active = ranked.filter { it !in withdrawn }
            .sortedByDescending { records.halfPoints(it) }
        require(active.size >= 2) { "a round needs at least 2 participants" }

        val restCandidates: List<Long?> = if (active.size % 2 == 0) listOf(null) else {
            active.reversed().sortedWith(compareBy({ records.rests(it) }, { records.halfPoints(it) }))
        }
        for (rest in restCandidates) {
            val pairs = pair(active.filter { it != rest }, records) ?: continue
            return SwissRound(number, pairs, rest)
        }
        // Já se enfrentaram demais para o número de rodadas: repete o mínimo e avisa.
        val rest = restCandidates.first()
        val forced = pairAllowingRepeats(active.filter { it != rest }, records)
        return SwissRound(number, forced, rest, forced.filter { records.met(it.first, it.second) })
    }

    /** Converte o histórico em jogos da classificação, para usar com [RankingPresets.SWISS]. */
    fun encounters(history: List<SwissGame>): List<Encounter> = history.map { game ->
        if (game.away == null) Encounter.rest(game.home) else Encounter(game.home, game.away, game.winner)
    }

    /**
     * Suíço com corte (Valve): classifica com [winsToQualify] vitórias, sai com [lossesToLeave] derrotas.
     * Na 1ª rodada, metade de cima contra metade de baixo; depois, dentro da mesma campanha, o melhor
     * cabeça pega o pior disponível sem repetir. Com 16, são 33 jogos.
     */
    fun nextCutRound(
        ranked: List<Long>,
        history: List<SwissGame>,
        winsToQualify: Int = 3,
        lossesToLeave: Int = 3,
    ): CutRound {
        require(winsToQualify >= 1 && lossesToLeave >= 1) { "winsToQualify and lossesToLeave must be positive" }
        require(ranked.size >= 2 && ranked.size % 2 == 0) { "the cut format needs an even number of participants" }
        val records = Records(history)
        val qualified = ranked.filter { records.wins(it) >= winsToQualify }
        val eliminated = ranked.filter { records.losses(it) >= lossesToLeave }
        val active = ranked - qualified.toSet() - eliminated.toSet()
        if (history.isEmpty()) {
            val half = ranked.size / 2
            return CutRound(List(half) { CutGame(ranked[it], ranked[it + half], false) }, qualified, eliminated)
        }
        val strength = { id: Long -> records.opponents(id).sumOf { records.wins(it) - records.losses(it) } }
        val late = records.played(active.firstOrNull() ?: ranked.first()) >= 3
        val games = active.groupBy { records.wins(it) to records.losses(it) }
            .entries.sortedByDescending { it.key.first - it.key.second }
            .flatMap { (record, members) ->
                val order = if (late) members.sortedByDescending(strength) else members
                val deciding = record.first == winsToQualify - 1 || record.second == lossesToLeave - 1
                val pairs = highAgainstLow(order, records) ?: order.zip(order.reversed()).take(order.size / 2)
                pairs.map { CutGame(it.first, it.second, deciding) }
            }
        return CutRound(games, qualified, eliminated)
    }

    private fun highAgainstLow(order: List<Long>, records: Records): List<Pair<Long, Long>>? {
        if (order.isEmpty()) return emptyList()
        val first = order.first()
        for (other in order.drop(1).reversed()) {
            if (records.met(first, other)) continue
            val rest = highAgainstLow(order - first - other, records) ?: continue
            return listOf(first to other) + rest
        }
        return null
    }

    /** Busca com retrocesso. O limite de passos só é atingido quando a solução não existe ou é rara. */
    private fun pair(players: List<Long>, records: Records): List<Pair<Long, Long>>? {
        var budget = SEARCH_BUDGET

        fun search(left: List<Long>): List<Pair<Long, Long>>? {
            if (left.isEmpty()) return emptyList()
            if (budget-- <= 0) return null
            val first = left.first()
            for (other in candidates(left, records)) {
                if (records.met(first, other)) continue
                val rest = search(left - first - other) ?: continue
                return listOf(first to other) + rest
            }
            return null
        }
        return search(players)
    }

    /**
     * Adversários do primeiro, do preferido ao último recurso: o par da metade de baixo do seu grupo de
     * pontos, os vizinhos dele, e só depois os grupos seguintes.
     */
    private fun candidates(left: List<Long>, records: Records): List<Long> {
        val points = records.halfPoints(left.first())
        val group = left.takeWhile { records.halfPoints(it) == points }
        val ideal = maxOf(1, group.size / 2)
        val near = (1 until group.size).sortedWith(compareBy({ kotlin.math.abs(it - ideal) }, { -it })).map { group[it] }
        return near + left.drop(group.size)
    }

    private fun pairAllowingRepeats(players: List<Long>, records: Records): List<Pair<Long, Long>> {
        val left = players.toMutableList()
        val pairs = mutableListOf<Pair<Long, Long>>()
        while (left.isNotEmpty()) {
            val first = left.first()
            val options = candidates(left, records)
            val other = options.firstOrNull { !records.met(first, it) } ?: options.first()
            pairs += first to other
            left -= listOf(first, other)
        }
        return pairs
    }

    private const val SEARCH_BUDGET = 50_000

    private class Records(history: List<SwissGame>) {
        private class Entry {
            var half = 0
            var wins = 0
            var losses = 0
            var rests = 0
            var played = 0
            val opponents = mutableListOf<Long>()
        }

        private val entries = HashMap<Long, Entry>()
        private fun of(id: Long) = entries.getOrPut(id) { Entry() }

        init {
            for (game in history) {
                val home = of(game.home)
                home.played++
                if (game.away == null) {
                    home.rests++
                    home.wins++
                    home.half += 2
                    continue
                }
                val away = of(game.away)
                away.played++
                home.opponents += game.away
                away.opponents += game.home
                when (game.winner) {
                    Side.A -> { home.half += 2; home.wins++; away.losses++ }
                    Side.B -> { away.half += 2; away.wins++; home.losses++ }
                    null -> { home.half++; away.half++ }
                }
            }
        }

        fun halfPoints(id: Long) = of(id).half
        fun wins(id: Long) = of(id).wins
        fun losses(id: Long) = of(id).losses
        fun rests(id: Long) = of(id).rests
        fun played(id: Long) = of(id).played
        fun opponents(id: Long): List<Long> = of(id).opponents
        fun met(a: Long, b: Long) = b in of(a).opponents
    }
}
