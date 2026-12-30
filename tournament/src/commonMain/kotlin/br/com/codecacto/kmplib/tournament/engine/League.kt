package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side

enum class LeagueAbandonment {
    /** Nenhum jogo de quem saiu conta (CBF, RGC 2024, art. 73). */
    ANNUL,

    /** Vale o que jogou; o que falta vira W.O. (Registro/SP). */
    KEEP_AND_WALKOVER,

    /** Anula se jogou menos da metade; senão, mantém. */
    BY_HALF_PLAYED,
}

/** Zona da tabela (acesso, rebaixamento), por posição. O nome é do app. */
data class LeagueZone(val key: String, val positions: IntRange)

object League {

    /**
     * Resultados da liga depois que [participant] abandona. Devolve a lista INTEIRA, pronta para gravar;
     * jogo anulado volta como [MatchEnding.CANCELLED].
     */
    fun abandon(
        plan: CompetitionPlan,
        results: List<MatchReport>,
        participant: Long,
        policy: LeagueAbandonment = LeagueAbandonment.BY_HALF_PLAYED,
        scoring: ScoringRules? = null,
    ): List<MatchReport> {
        val own = plan.matches.filter { it.home == Slot.Participant(participant) || it.away == Slot.Participant(participant) }
        require(own.isNotEmpty()) { "unknown participant: $participant" }
        val byId = results.associateBy { it.matchId }
        val played = own.count { it.id in byId }
        val annul = policy == LeagueAbandonment.ANNUL ||
            (policy == LeagueAbandonment.BY_HALF_PLAYED && played * 2 < own.size)
        val changed = own.associate { match ->
            val winner = if (match.home == Slot.Participant(participant)) Side.B else Side.A
            match.id to when {
                annul -> MatchReport(match.id, null, MatchEnding.CANCELLED)
                else -> byId[match.id] ?: scoring?.walkover(match.id, winner) ?: MatchReport(match.id, winner, MatchEnding.WALKOVER)
            }
        }
        return results.filter { it.matchId !in changed } + changed.values
    }

    fun zoneOf(position: Int, zones: List<LeagueZone>): LeagueZone? = zones.firstOrNull { position in it.positions }
}

/** Situação de um confronto de mais de um jogo. [remaining] = no máximo quantos ainda faltam. */
data class SeriesState(val winsA: Int, val winsB: Int, val winner: Side?, val remaining: Int)

enum class AggregateDecision { AGGREGATE, PENALTIES, BETTER_CAMPAIGN, UNDECIDED }

data class AggregateResult(val unitsA: Int, val unitsB: Int, val winner: Side?, val decision: AggregateDecision)

/** Confronto eliminatório em mais de um jogo. */
object Series {

    /** Melhor de [games] (ímpar). [winners] em ordem; para de contar quando decide. */
    fun bestOf(games: Int, winners: List<Side>): SeriesState {
        requireIn("games", games, 1..EngineLimits.MAX_ROUNDS)
        require(games % 2 == 1) { "a series needs an odd number of games" }
        val target = games / 2 + 1
        var a = 0
        var b = 0
        for (winner in winners) {
            if (a == target || b == target) break
            if (winner == Side.A) a++ else b++
        }
        val winner = if (a == target) Side.A else if (b == target) Side.B else null
        return SeriesState(a, b, winner, if (winner != null) 0 else games - a - b)
    }

    /**
     * Ida e volta pelo saldo agregado. [legs] sempre com o time A à esquerda, mesmo jogando fora.
     * Pênaltis valem os do último jogo. Sem eles, a melhor campanha decide, se informada (LNF 2025, art. 7).
     */
    fun aggregate(legs: List<ScoreSheet.Goals>, betterCampaign: Side? = null): AggregateResult {
        require(legs.isNotEmpty()) { "at least one leg is needed" }
        val total = legs.fold(SheetTotals.ZERO) { acc, leg -> acc + leg.totals() }
        val a = total.unitsWon
        val b = total.unitsLost
        val penaltiesA = legs.last().penaltiesA ?: 0
        val penaltiesB = legs.last().penaltiesB ?: 0
        return when {
            a != b -> AggregateResult(a, b, if (a > b) Side.A else Side.B, AggregateDecision.AGGREGATE)
            penaltiesA != penaltiesB ->
                AggregateResult(a, b, if (penaltiesA > penaltiesB) Side.A else Side.B, AggregateDecision.PENALTIES)
            betterCampaign != null -> AggregateResult(a, b, betterCampaign, AggregateDecision.BETTER_CAMPAIGN)
            else -> AggregateResult(a, b, null, AggregateDecision.UNDECIDED)
        }
    }
}
