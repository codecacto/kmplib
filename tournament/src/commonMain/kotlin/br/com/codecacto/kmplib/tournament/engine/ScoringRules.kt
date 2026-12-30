package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side

enum class SheetError {
    /** O tipo do placar não é o do esporte (gols num jogo de sets, por exemplo). */
    WRONG_KIND,
    NEGATIVE,
    NO_SETS,
    TOO_MANY_SETS,
    MATCH_NOT_FINISHED,
    INVALID_SET,
    MISSING_TIE_BREAK_SET,
    INVALID_TIE_BREAK,
    DRAW_NOT_ALLOWED,

    /** Empate num jogo que precisa de vencedor: falta lançar a prorrogação. */
    EXTRA_TIME_REQUIRED,

    /** Empate num jogo que precisa de vencedor: faltam os pênaltis. */
    PENALTIES_REQUIRED,

    /** Empate no mata-mata, num esporte cuja regra não tem como desempatar. */
    WINNER_REQUIRED,
    EXTRA_TIME_NOT_ALLOWED,
    PENALTIES_NOT_ALLOWED,

    /** Prorrogação ou pênaltis num jogo que já estava decidido. */
    NOT_NEEDED,
    INVALID_PENALTIES,
    WRONG_TOTAL,
}

sealed interface SheetCheck {
    /** [winner] nulo é empate permitido. */
    data class Valid(val winner: Side?) : SheetCheck

    /** [setIndex] começa em 0. */
    data class Invalid(val error: SheetError, val setIndex: Int? = null) : SheetCheck
}

/** O que acontece quando o mata-mata termina empatado. */
enum class DrawResolution { EXTRA_TIME_AND_PENALTIES, STRAIGHT_PENALTIES, EXTRA_TIME_ONLY, BETTER_CAMPAIGN }

/** Regra de placar do jogo. A mesma categoria pode usar uma regra por fase. */
sealed interface ScoringRules {

    /**
     * Tênis, beach tennis e padel.
     *
     * @param tieBreakAt placar em que o tie-break é jogado: igual a [gamesPerSet] (6 a 6, fecha 7 a 6)
     *   ou um antes (3 a 3 no set até 4 da CBT, fecha 4 a 3). **A CBT joga em 3 a 3; a FPT de tênis,
     *   em 4 a 4.**
     * @param superTieBreakPoints se não for nulo, o set decisivo é um super tie-break até esse número.
     */
    data class GameSets(
        val setsToWin: Int = 1,
        val gamesPerSet: Int = 6,
        val tieBreakAt: Int = gamesPerSet,
        val tieBreakPoints: Int = 7,
        val superTieBreakPoints: Int? = null,
        val noAd: Boolean = false,
    ) : ScoringRules {
        init {
            requireIn("setsToWin", setsToWin, 1..EngineLimits.MAX_SETS)
            requireIn("gamesPerSet", gamesPerSet, 2..EngineLimits.MAX_GAMES_PER_SET)
            requireIn("tieBreakPoints", tieBreakPoints, 2..EngineLimits.MAX_POINTS)
            require(tieBreakAt == gamesPerSet || tieBreakAt == gamesPerSet - 1) { "tieBreakAt must be G or G-1" }
            superTieBreakPoints?.let { requireIn("superTieBreakPoints", it, 2..EngineLimits.MAX_POINTS) }
        }
    }

    /** Vôlei, vôlei de praia, futevôlei, tênis de mesa e pickleball. [cap] = teto que aceita diferença 1. */
    data class PointSets(
        val setsToWin: Int,
        val pointsPerSet: Int,
        val decidingSetPoints: Int = pointsPerSet,
        val cap: Int? = null,
    ) : ScoringRules {
        init {
            requireIn("setsToWin", setsToWin, 1..EngineLimits.MAX_SETS)
            requireIn("pointsPerSet", pointsPerSet, 2..EngineLimits.MAX_POINTS)
            requireIn("decidingSetPoints", decidingSetPoints, 2..EngineLimits.MAX_POINTS)
            require(cap == null || cap >= pointsPerSet)
        }
    }

    /** Futebol, society, futsal, handebol e basquete. */
    data class Goals(
        val periods: Int,
        val minutesPerPeriod: Int,
        val allowsDraw: Boolean = true,
        val drawResolution: DrawResolution = DrawResolution.STRAIGHT_PENALTIES,
        val penaltySeries: Int = 5,
        val extraPeriods: Int = 2,
        val extraMinutes: Int = 5,
    ) : ScoringRules {
        init {
            requireIn("periods", periods, 1..EngineLimits.MAX_PERIODS)
            requireIn("minutesPerPeriod", minutesPerPeriod, 0..MINUTES_IN_DAY)
            requireIn("penaltySeries", penaltySeries, 0..EngineLimits.MAX_POINTS)
            requireIn("extraPeriods", extraPeriods, 0..EngineLimits.MAX_PERIODS)
            requireIn("extraMinutes", extraMinutes, 0..MINUTES_IN_DAY)
        }
    }

    /** Americano e mexicano: a soma dos dois lados é sempre [total]. */
    data class FixedTotal(val total: Int = 24) : ScoringRules {
        init {
            requireIn("total", total, 1..EngineLimits.MAX_POINTS)
        }
    }

    /** Vitória, empate ou derrota. O placar é opcional: [ScoreSheet.Totals], com os mapas vencidos em `sets`. */
    data class Outcome(val allowsDraw: Boolean = false) : ScoringRules

    /**
     * Confere o placar.
     *
     * @param requiresWinner mata-mata: empate só passa se [DrawResolution] resolver. Sem isso, o erro diz o que
     *   falta: [SheetError.EXTRA_TIME_REQUIRED], [SheetError.PENALTIES_REQUIRED] ou [SheetError.WINNER_REQUIRED].
     * @param betterCampaign quem tem a melhor campanha, para [DrawResolution.BETTER_CAMPAIGN].
     */
    fun check(sheet: ScoreSheet?, requiresWinner: Boolean = false, betterCampaign: Side? = null): SheetCheck =
        when (this) {
            is GameSets -> checkSets(sheet, setsToWin) { set, deciding -> gameSetError(set, deciding) }
            is PointSets -> checkSets(sheet, setsToWin) { set, deciding -> pointSetError(set, deciding) }
            is Goals -> checkGoals(sheet, requiresWinner, betterCampaign)
            is FixedTotal -> checkTotal(sheet, requiresWinner)
            is Outcome -> checkOutcome(sheet, requiresWinner)
        }

    /**
     * Teclado de placar da regra, antes de qualquer lançamento: basta para a tela montar os botões sem rodar o
     * motor. É serializável; mande-o junto da regra da categoria.
     *
     * @param requiresWinner mata-mata: inclui prorrogação e pênaltis quando a regra os prevê.
     */
    fun keypad(requiresWinner: Boolean = false): ScoreKeypad = keypadOf(this, requiresWinner)

    /**
     * Situação de um placar pela metade: se já está decidido, quem venceu e o que pode vir a seguir. Em sets,
     * [partial] traz só sets fechados; em gols, o placar final do tempo normal.
     */
    fun progress(partial: ScoreSheet?, requiresWinner: Boolean = false, betterCampaign: Side? = null): ScoreProgress =
        progressOf(this, partial, requiresWinner, betterCampaign)

    /** O que a classificação credita ao vencedor quando o adversário não aparece, visto pelo lado A. */
    fun walkoverSheet(): ScoreSheet? = when (this) {
        is GameSets -> ScoreSheet.Sets(List(setsToWin) { SheetSet(gamesPerSet, 0) })
        is PointSets -> ScoreSheet.Sets(List(setsToWin) { SheetSet(pointsPerSet, 0) })
        is Goals -> ScoreSheet.Goals(3, 0)
        is FixedTotal -> ScoreSheet.Goals(total, 0)
        is Outcome -> null
    }

    /**
     * Placar da classificação quando o jogo para no meio: [winner] recebe o que faltava. 2/1 vira
     * 6/1; 6/4 3/6 1/2 vira 6/4 3/6 6/2; em pontos, 10-5 com quem tem 10 desistindo vira 12-10.
     */
    fun completeFor(winner: Side, partial: ScoreSheet?): ScoreSheet? = when (this) {
        is GameSets, is PointSets -> completeSets(winner, partial as? ScoreSheet.Sets)
        is Goals -> completeGoals(winner, partial as? ScoreSheet.Goals)
        is FixedTotal -> {
            val loserUnits = (partial?.from(winner) as? ScoreSheet.Goals)?.b ?: 0
            ScoreSheet.Goals(total - loserUnits.coerceIn(0, total), loserUnits.coerceIn(0, total)).from(winner)
        }
        is Outcome -> null
    }

    /** Monta o [MatchReport] da desistência, com o placar real e o da classificação. */
    fun retirement(matchId: String, winner: Side, partial: ScoreSheet?): MatchReport =
        MatchReport(matchId, winner, MatchEnding.RETIREMENT, partial, completeFor(winner, partial))

    fun walkover(matchId: String, winner: Side): MatchReport =
        MatchReport(matchId, winner, MatchEnding.WALKOVER, null, walkoverSheet()?.from(winner))
}

private const val MINUTES_IN_DAY = 24 * 60

private fun checkSets(
    sheet: ScoreSheet?,
    setsToWin: Int,
    errorOf: (SheetSet, Boolean) -> SheetError?,
): SheetCheck {
    val sets = (sheet as? ScoreSheet.Sets ?: return SheetCheck.Invalid(SheetError.WRONG_KIND)).sets
    if (sets.isEmpty()) return SheetCheck.Invalid(SheetError.NO_SETS)
    var a = 0
    var b = 0
    sets.forEachIndexed { index, set ->
        if (a == setsToWin || b == setsToWin) return SheetCheck.Invalid(SheetError.TOO_MANY_SETS, index)
        val negative = listOf(set.a, set.b, set.tieBreakA ?: 0, set.tieBreakB ?: 0).any { it < 0 }
        val deciding = a == setsToWin - 1 && b == setsToWin - 1
        val error = if (negative) SheetError.NEGATIVE else errorOf(set, deciding)
        if (error != null) return SheetCheck.Invalid(error, index)
        if (set.winner == Side.A) a++ else b++
    }
    return when (setsToWin) {
        a -> SheetCheck.Valid(Side.A)
        b -> SheetCheck.Valid(Side.B)
        else -> SheetCheck.Invalid(SheetError.MATCH_NOT_FINISHED)
    }
}

/** Contagem com diferença de 2 (e teto opcional). */
private fun closesByTwo(high: Int, low: Int, target: Int, cap: Int? = null): Boolean = when {
    cap != null && high > cap -> false
    cap != null && high == cap && high - low == 1 -> true
    high == target -> high - low >= 2
    else -> high > target && high - low == 2
}

internal fun ScoringRules.GameSets.gameSetError(set: SheetSet, deciding: Boolean): SheetError? {
    val high = maxOf(set.a, set.b)
    val low = minOf(set.a, set.b)
    val superPoints = superTieBreakPoints.takeIf { deciding && setsToWin > 1 }
    if (superPoints != null) {
        return when {
            !set.superTieBreak -> SheetError.MISSING_TIE_BREAK_SET
            closesByTwo(high, low, superPoints) -> null
            else -> SheetError.INVALID_SET
        }
    }
    if (set.superTieBreak) return SheetError.INVALID_SET
    val byTieBreak = high == tieBreakAt + 1 && low == tieBreakAt
    val byGames = (high == gamesPerSet && low <= gamesPerSet - 2) ||
        (tieBreakAt == gamesPerSet && high == gamesPerSet + 1 && low == gamesPerSet - 1)
    if (!byTieBreak && !byGames) return SheetError.INVALID_SET
    val points = set.tieBreakA to set.tieBreakB
    if (points.first == null && points.second == null) return null
    if (!byTieBreak || points.first == null || points.second == null) return SheetError.INVALID_TIE_BREAK
    val (winnerPoints, loserPoints) =
        if (set.winner == Side.A) points.first!! to points.second!! else points.second!! to points.first!!
    return if (closesByTwo(winnerPoints, loserPoints, tieBreakPoints)) null else SheetError.INVALID_TIE_BREAK
}

private fun ScoringRules.PointSets.pointSetError(set: SheetSet, deciding: Boolean): SheetError? {
    if (set.superTieBreak) return SheetError.INVALID_SET
    if (set.tieBreakA != null || set.tieBreakB != null) return SheetError.INVALID_TIE_BREAK
    val target = if (deciding && setsToWin > 1) decidingSetPoints else pointsPerSet
    val ok = closesByTwo(maxOf(set.a, set.b), minOf(set.a, set.b), target, cap)
    return if (ok) null else SheetError.INVALID_SET
}

private fun sideOf(a: Int, b: Int): Side? = if (a > b) Side.A else if (b > a) Side.B else null

private fun ScoringRules.Goals.checkGoals(sheet: ScoreSheet?, requiresWinner: Boolean, campaign: Side?): SheetCheck {
    fun invalid(error: SheetError) = SheetCheck.Invalid(error)
    val goals = sheet as? ScoreSheet.Goals ?: return invalid(SheetError.WRONG_KIND)
    val numbers = listOf(goals.a, goals.b, goals.extraA, goals.extraB, goals.penaltiesA, goals.penaltiesB)
    if (numbers.any { (it ?: 0) < 0 }) return invalid(SheetError.NEGATIVE)

    val extraPlayed = goals.extraA != null || goals.extraB != null
    val penaltiesPlayed = goals.penaltiesA != null || goals.penaltiesB != null
    val mustDecide = requiresWinner || !allowsDraw
    val extraAllowed = mustDecide && drawResolution in
        setOf(DrawResolution.EXTRA_TIME_AND_PENALTIES, DrawResolution.EXTRA_TIME_ONLY)
    val penaltiesAllowed = drawResolution in
        setOf(DrawResolution.EXTRA_TIME_AND_PENALTIES, DrawResolution.STRAIGHT_PENALTIES)

    if (extraPlayed && !extraAllowed) return invalid(SheetError.EXTRA_TIME_NOT_ALLOWED)
    if (extraPlayed && goals.a != goals.b) return invalid(SheetError.NOT_NEEDED)
    val total = goals.totals()
    val winner = sideOf(total.unitsWon, total.unitsLost)
    if (penaltiesPlayed) {
        // Fase de grupos também pode ter pênaltis: há regulamento que dá ponto extra a quem vence.
        if (!penaltiesAllowed) return invalid(SheetError.PENALTIES_NOT_ALLOWED)
        if (winner != null) return invalid(SheetError.NOT_NEEDED)
        val a = goals.penaltiesA ?: return invalid(SheetError.INVALID_PENALTIES)
        val b = goals.penaltiesB ?: return invalid(SheetError.INVALID_PENALTIES)
        val sudden = maxOf(a, b) > penaltySeries
        val valid = a != b && (!sudden || maxOf(a, b) - minOf(a, b) == 1)
        return if (valid) SheetCheck.Valid(sideOf(a, b)) else invalid(SheetError.INVALID_PENALTIES)
    }
    return when {
        winner != null || !mustDecide -> SheetCheck.Valid(winner)
        drawResolution == DrawResolution.BETTER_CAMPAIGN && campaign != null -> SheetCheck.Valid(campaign)
        extraAllowed && !extraPlayed -> invalid(SheetError.EXTRA_TIME_REQUIRED)
        penaltiesAllowed -> invalid(SheetError.PENALTIES_REQUIRED)
        else -> invalid(SheetError.DRAW_NOT_ALLOWED)
    }
}

private fun ScoringRules.FixedTotal.checkTotal(sheet: ScoreSheet?, requiresWinner: Boolean): SheetCheck {
    val goals = sheet as? ScoreSheet.Goals ?: return SheetCheck.Invalid(SheetError.WRONG_KIND)
    return when {
        goals.a < 0 || goals.b < 0 -> SheetCheck.Invalid(SheetError.NEGATIVE)
        goals.a + goals.b != total -> SheetCheck.Invalid(SheetError.WRONG_TOTAL)
        goals.a == goals.b && requiresWinner -> SheetCheck.Invalid(SheetError.WINNER_REQUIRED)
        else -> SheetCheck.Valid(sideOf(goals.a, goals.b))
    }
}

private fun ScoringRules.Outcome.checkOutcome(sheet: ScoreSheet?, requiresWinner: Boolean): SheetCheck {
    if (sheet == null) return SheetCheck.Valid(null)
    val totals = sheet as? ScoreSheet.Totals ?: return SheetCheck.Invalid(SheetError.WRONG_KIND)
    val winner = sideOf(totals.setsA, totals.setsB)
    return when {
        totals.setsA < 0 || totals.setsB < 0 -> SheetCheck.Invalid(SheetError.NEGATIVE)
        winner == null && !allowsDraw -> SheetCheck.Invalid(SheetError.DRAW_NOT_ALLOWED)
        winner == null && requiresWinner -> SheetCheck.Invalid(SheetError.WINNER_REQUIRED)
        else -> SheetCheck.Valid(winner)
    }
}

private fun ScoringRules.completeSets(winner: Side, partial: ScoreSheet.Sets?): ScoreSheet {
    val setsToWin = if (this is ScoringRules.GameSets) setsToWin else (this as ScoringRules.PointSets).setsToWin
    val done = mutableListOf<SheetSet>()
    var won = 0
    var lost = 0
    // Tudo visto pelo vencedor; volta ao lado certo no fim.
    for (set in (partial?.from(winner) as? ScoreSheet.Sets)?.sets.orEmpty()) {
        if (won == setsToWin) break
        val deciding = won == setsToWin - 1 && lost == setsToWin - 1
        val finished = when (this) {
            is ScoringRules.GameSets -> gameSetError(set, deciding) == null
            else -> (this as ScoringRules.PointSets).pointSetError(set, deciding) == null
        }
        // O último set que o desistente venceria não existe: o jogo parou antes.
        val keeps = finished && (set.winner == Side.A || lost < setsToWin - 1)
        done += if (keeps) set else finishSet(set.b, deciding)
        if (done.last().winner == Side.A) won++ else lost++
    }
    while (won < setsToWin) {
        done += finishSet(0, won == setsToWin - 1 && lost == setsToWin - 1)
        won++
    }
    return ScoreSheet.Sets(done).from(winner)
}

private fun ScoringRules.finishSet(loserUnits: Int, deciding: Boolean): SheetSet {
    val low = loserUnits.coerceIn(0, EngineLimits.MAX_POINTS)
    if (this is ScoringRules.GameSets) {
        val superPoints = superTieBreakPoints.takeIf { deciding && setsToWin > 1 }
        if (superPoints != null) return SheetSet(maxOf(superPoints, low + 2), low, superTieBreak = true)
        val capped = minOf(low, tieBreakAt)
        return SheetSet(if (capped >= gamesPerSet - 1) minOf(capped + 2, tieBreakAt + 1) else gamesPerSet, capped)
    }
    val rules = this as ScoringRules.PointSets
    val target = if (deciding && rules.setsToWin > 1) rules.decidingSetPoints else rules.pointsPerSet
    val high = maxOf(target, low + 2)
    val cap = rules.cap ?: return SheetSet(high, low)
    return SheetSet(minOf(high, cap), minOf(low, cap - 1))
}

private fun ScoringRules.Goals.completeGoals(winner: Side, partial: ScoreSheet.Goals?): ScoreSheet {
    val totals = (partial ?: ScoreSheet.Goals(0, 0)).from(winner).totals()
    val standard = walkoverSheet() as ScoreSheet.Goals
    // Quem já ganhava por mais do que o W.O. daria fica com o placar que fez.
    val keeps = totals.unitsWon - totals.unitsLost >= standard.a - standard.b
    return (if (keeps) ScoreSheet.Goals(totals.unitsWon, totals.unitsLost) else standard).from(winner)
}
