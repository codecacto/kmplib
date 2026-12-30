package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side

/**
 * Uma partida do confronto. [home] e [away] são os LUGARES da escalação (de 0): 0 é o atleta A (ou X),
 * 1 é o B (ou Y), 2 é o C (ou Z).
 *
 * @property key identifica a partida para o app escolher o nome ("masculina A", "mista").
 */
data class Rubber(val key: String, val home: List<Int>, val away: List<Int>)

/**
 * @property stopsWhenDecided para quando a equipe já venceu; senão, joga todas.
 * @property maxPerPlayer em quantas partidas o mesmo atleta pode entrar.
 */
data class TeamTieSystem(
    val rubbers: List<Rubber>,
    val stopsWhenDecided: Boolean = true,
    val maxPerPlayer: Int = 2,
) {
    companion object {
        private fun singles(key: String, home: Int, away: Int) = Rubber(key, listOf(home), listOf(away))

        /** A-X, B-Y, C-Z, A-Y, B-X. ITTF 3.7.6. */
        val SWAYTHLING = TeamTieSystem(
            listOf(singles("S1", 0, 0), singles("S2", 1, 1), singles("S3", 2, 2), singles("S4", 0, 1), singles("S5", 1, 0)),
        )

        /** A-X, B-Y, dupla, A-Y, B-X. ITTF 3.7.6. A dupla é livre. */
        val CORBILLON = TeamTieSystem(
            listOf(
                singles("S1", 0, 0), singles("S2", 1, 1), Rubber("D", emptyList(), emptyList()),
                singles("S3", 0, 1), singles("S4", 1, 0),
            ),
            maxPerPlayer = 3,
        )

        /** Dupla (B e C × Y e Z), A-X, C-Z, A-Y, B-X. ITTF 3.7.6.3. */
        val DOUBLES_FIRST = TeamTieSystem(
            listOf(
                Rubber("D", listOf(1, 2), listOf(1, 2)), singles("S1", 0, 0), singles("S2", 2, 2),
                singles("S3", 0, 1), singles("S4", 1, 0),
            ),
        )

        /** Interclubes: lista livre de partidas, todas jogadas. */
        fun club(keys: List<String>, maxPerPlayer: Int = 1) =
            TeamTieSystem(keys.map { Rubber(it, emptyList(), emptyList()) }, stopsWhenDecided = false, maxPerPlayer = maxPerPlayer)
    }
}

data class RubberResult(val key: String, val winner: Side, val sheet: ScoreSheet? = null)

/**
 * @property winner nulo enquanto não decide, ou empate se todas foram jogadas.
 * @property pending partidas que ainda serão jogadas.
 * @property notNeeded partidas que não acontecem porque o confronto já acabou.
 */
data class TeamTieState(
    val rubbersA: Int,
    val rubbersB: Int,
    val winner: Side?,
    val finished: Boolean,
    val pending: List<String>,
    val notNeeded: List<String>,
)

object TeamTie {

    fun evaluate(system: TeamTieSystem, results: List<RubberResult>): TeamTieState {
        val byKey = results.associateBy { it.key }
        require(byKey.size == results.size) { "one result per rubber" }
        require(byKey.keys.all { key -> system.rubbers.any { it.key == key } }) { "unknown rubber" }
        val a = results.count { it.winner == Side.A }
        val b = results.count { it.winner == Side.B }
        val needed = system.rubbers.size / 2 + 1
        val missing = system.rubbers.map { it.key }.filter { it !in byKey }
        val decided = if (a >= needed) Side.A else if (b >= needed) Side.B else null
        val stopped = system.stopsWhenDecided && decided != null
        val finished = stopped || missing.isEmpty()
        val winner = decided ?: if (finished && a != b) (if (a > b) Side.A else Side.B) else null
        return TeamTieState(a, b, winner, finished, if (stopped) emptyList() else missing, if (stopped) missing else emptyList())
    }

    /** O confronto encerrado como jogo da classificação ([RankingPresets.TEAM_TIES]). */
    fun encounter(home: Long, away: Long, results: List<RubberResult>, superTieBreakUnits: Int = 0): Encounter {
        val totals = results.fold(SheetTotals.ZERO) { acc, r -> acc + (r.sheet?.totals(superTieBreakUnits) ?: SheetTotals.ZERO) }
        val a = results.count { it.winner == Side.A }
        val b = results.size - a
        return Encounter(
            sideA = listOf(home),
            sideB = listOf(away),
            winner = if (a > b) Side.A else if (b > a) Side.B else null,
            sheet = ScoreSheet.Totals(totals.setsWon, totals.setsLost, totals.unitsWon, totals.unitsLost),
            rubbersA = a,
            rubbersB = b,
        )
    }

    /** Lugares da escalação que passam do limite de partidas. Vazio = escalação válida. */
    fun overused(system: TeamTieSystem, lineup: Map<String, List<Long>>): Set<Long> {
        require(lineup.keys.all { key -> system.rubbers.any { it.key == key } }) { "unknown rubber" }
        return lineup.values.flatten().groupingBy { it }.eachCount().filterValues { it > system.maxPerPlayer }.keys
    }
}
