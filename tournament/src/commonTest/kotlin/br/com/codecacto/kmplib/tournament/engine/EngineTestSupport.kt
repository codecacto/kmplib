package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlin.random.Random

internal fun range(n: Int): List<Long> = (1L..n).toList()

/** Joga tudo o que está pronto, até acabar. [homeWins] decide cada jogo. */
internal fun CompetitionPlan.playAll(
    context: StandingsContext = StandingsContext(),
    start: List<MatchReport> = emptyList(),
    report: (ResolvedMatch) -> MatchReport = { lowerWins(it) },
): List<MatchReport> {
    val results = start.toMutableList()
    while (true) {
        val ready = resolve(results, context).matches.filter { it.state == MatchState.READY }
        if (ready.isEmpty()) return results
        results += ready.map(report)
    }
}

internal fun lowerWins(m: ResolvedMatch): MatchReport {
    val home = m.home.participantId!! < m.away.participantId!!
    return MatchReport(m.match.id, if (home) Side.A else Side.B, sheet = if (home) ScoreSheet.sets(6 to 3) else ScoreSheet.sets(3 to 6))
}

internal fun randomWins(random: Random): (ResolvedMatch) -> MatchReport = { m ->
    val home = random.nextBoolean()
    val low = random.nextInt(5)
    MatchReport(m.match.id, if (home) Side.A else Side.B, sheet = if (home) ScoreSheet.sets(6 to low) else ScoreSheet.sets(low to 6))
}

internal fun ResolvedMatch.pair() = home.participantId to away.participantId
internal fun List<RankingRow>.ids() = map { it.participantId }

/** `game("A", "B", 6, 4)` com letras: A = 1, B = 2… */
internal fun units(a: Int, b: Int, x: Int, y: Int) = Encounter.of(listOf(a.toLong()), listOf(b.toLong()), x, y)
internal fun set(a: Int, b: Int, vararg sets: Pair<Int, Int>): Encounter {
    val sheet = ScoreSheet.sets(*sets)
    val totals = sheet.totals()
    val winner = if (totals.setsWon > totals.setsLost) Side.A else if (totals.setsLost > totals.setsWon) Side.B else null
    return Encounter(a.toLong(), b.toLong(), winner, sheet)
}
