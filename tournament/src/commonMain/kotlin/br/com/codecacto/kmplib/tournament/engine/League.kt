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

/**
 * Uma rodada da liga. Dias corridos, na mesma contagem do `day` de [CircuitResult] (epoch day, por exemplo).
 *
 * @property lastDay prazo para jogar.
 * @property postponed jogos com prazo próprio: id do jogo → último dia.
 */
data class LeagueRound(
    val number: Int,
    val firstDay: Int,
    val lastDay: Int,
    val matchIds: List<String>,
    val resting: List<Long> = emptyList(),
    val postponed: Map<String, Int> = emptyMap(),
) {
    init {
        require(firstDay <= lastDay) { "a round must not end before it starts" }
        require(postponed.keys.all { it in matchIds }) { "a postponed match is not in round $number" }
    }

    fun deadlineOf(matchId: String): Int = postponed[matchId] ?: lastDay
}

enum class LeagueRoundState {
    /** Ainda não começou, e nenhum jogo foi lançado. */
    UPCOMING,
    OPEN,

    /** Passou o prazo de algum jogo sem resultado. */
    LATE,
    DONE,
}

/** @property missing jogos sem resultado. [late] são os que passaram do prazo. */
data class LeagueRoundStatus(val state: LeagueRoundState, val missing: List<String>, val late: List<String>)

object League {

    /**
     * Calendário das rodadas: a 1ª começa em [firstDay] e cada uma dura [daysPerRound]. O organizador muda o que
     * quiser com `copy`; grave o resultado, porque a tabela não guarda datas.
     */
    fun calendar(plan: CompetitionPlan, firstDay: Int, daysPerRound: Int = 7): List<LeagueRound> {
        requireIn("daysPerRound", daysPerRound, 1..366)
        val group = groupOf(plan)
        return plan.matches.groupBy { it.round }.toList().sortedBy { it.first }.map { (number, matches) ->
            val start = (firstDay + (number - 1L) * daysPerRound).saturated()
            val playing = matches.flatMap { listOf(it.home, it.away) }.toSet()
            LeagueRound(
                number, start, (start + daysPerRound - 1L).saturated(), matches.map { it.id },
                group.participants.filter { Slot.Participant(it) !in playing },
            )
        }
    }

    fun statusOf(round: LeagueRound, results: List<MatchReport>, today: Int): LeagueRoundStatus {
        val reported = results.map { it.matchId }.toSet()
        val missing = round.matchIds.filter { it !in reported }
        val late = missing.filter { today > round.deadlineOf(it) }
        val state = when {
            missing.isEmpty() -> LeagueRoundState.DONE
            late.isNotEmpty() -> LeagueRoundState.LATE
            today < round.firstDay && missing.size == round.matchIds.size -> LeagueRoundState.UPCOMING
            else -> LeagueRoundState.OPEN
        }
        return LeagueRoundStatus(state, missing, late)
    }

    /**
     * Tabela depois da rodada [round]: só entram os jogos dela e das anteriores. Um W.O. posterior não muda a
     * tabela de antes; jogo adiado entra na tabela da rodada DELE quando for lançado.
     */
    fun tableAfter(
        plan: CompetitionPlan,
        results: List<MatchReport>,
        round: Int,
        context: StandingsContext = StandingsContext(),
    ): List<RankingRow> {
        groupOf(plan)
        requireIn("round", round, 1..plan.matches.maxOf { it.round })
        val until = plan.matches.filter { it.round <= round }.map { it.id }.toSet()
        return plan.resolve(results.filter { it.matchId in until }, context).groups.single().rows
    }

    private fun groupOf(plan: CompetitionPlan): PlanGroup {
        require(plan.groups.size == 1 && plan.brackets.isEmpty()) { "a league is a single group without knockout" }
        return plan.groups.single()
    }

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
