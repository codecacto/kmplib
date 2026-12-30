package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side
import kotlinx.serialization.Serializable

// Nenhuma propriedade tem valor padrão, de propósito: o JSON sai completo mesmo com `encodeDefaults = false`.

enum class PartialKind {
    /** Set de games. */
    GAMES_SET,

    /** Set decisivo em pontos corridos: vai em [SheetSet] com `superTieBreak = true`. */
    SUPER_TIE_BREAK,

    /** Set de pontos. */
    POINTS_SET,

    /** Gols ou pontos do tempo normal. */
    GOALS,

    /** O que se fez NA prorrogação. */
    EXTRA_TIME,
    PENALTIES,

    /** Os dois lados somam sempre [PartialLimits.total]. */
    FIXED_TOTAL,

    /** Só vitória, empate ou derrota. */
    RESULT,
}

/** Uma parcial pronta para virar botão. [tieBreak]: fechou no tie-break, então os pontos dele podem ser informados. */
@Serializable
data class PartialScore(val a: Int, val b: Int, val tieBreak: Boolean)

/**
 * O que vale num placar livre. Com `alto` e `baixo` sendo o maior e o menor número, é válido quando:
 * - [total] não nulo: `a + b == total`;
 * - [target] nulo: `alto - baixo >= lead`;
 * - `alto > cap`: nunca. `alto == cap` e diferença 1: sempre;
 * - `alto < target`: só se [mayEndBeforeTarget], com diferença de pelo menos [lead];
 * - `alto == target`: diferença de pelo menos [lead];
 * - `alto > target`: diferença de exatamente [lead].
 *
 * @property target número que fecha o set (21, 10) ou a série de pênaltis (5).
 * @property lead diferença mínima. Zero = pode empatar.
 * @property cap teto do set, que aceita diferença 1.
 */
@Serializable
data class PartialLimits(
    val target: Int?,
    val lead: Int,
    val cap: Int?,
    val total: Int?,
    val mayEndBeforeTarget: Boolean,
) {
    fun accepts(a: Int, b: Int): Boolean {
        val high = maxOf(a, b)
        val difference = high - minOf(a, b)
        return when {
            a < 0 || b < 0 -> false
            total != null -> a + b == total
            target == null -> difference >= lead
            cap != null && high > cap -> false
            cap != null && high == cap && difference == 1 -> true
            high < target -> mayEndBeforeTarget && difference >= lead
            high == target -> difference >= lead
            else -> difference == lead
        }
    }
}

/**
 * O que se lança a seguir.
 *
 * @property free verdadeiro = placar aberto: [options] vem vazia e valem os [limits]. Falso = só as [options].
 * @property options do lado A vencendo por mais ao lado B vencendo por mais: 6-0 … 7-6 e depois 0-6 … 6-7.
 * @property tieBreakLimits pontos do tie-break, nas opções com [PartialScore.tieBreak]. Informá-los é opcional.
 */
@Serializable
data class NextPartial(
    val kind: PartialKind,
    val free: Boolean,
    val options: List<PartialScore>,
    val limits: PartialLimits?,
    val tieBreakLimits: PartialLimits?,
)

/**
 * Teclado da regra inteira.
 *
 * Em sets: lance [regular] até alguém vencer [setsToWin]; se os dois chegarem a `setsToWin - 1`, o próximo é o
 * [deciding]. Nos outros esportes é um lançamento só; persistindo o empate, seguem [extraTime] e [penalties].
 *
 * @property setsToWin nulo quando o esporte não tem sets.
 * @property deciding nulo quando não há set decisivo (jogo de um set, ou sem sets).
 */
@Serializable
data class ScoreKeypad(
    val setsToWin: Int?,
    val regular: NextPartial,
    val deciding: NextPartial?,
    val extraTime: NextPartial?,
    val penalties: NextPartial?,
)

/**
 * @property winner nulo com [decided] = empate permitido.
 * @property next nulo quando está decidido ou quando há [error].
 * @property error o que já foi lançado não vale. [errorSet] começa em 0.
 */
@Serializable
data class ScoreProgress(
    val decided: Boolean,
    val winner: Side?,
    val setsA: Int,
    val setsB: Int,
    val next: NextPartial?,
    val error: SheetError?,
    val errorSet: Int?,
)

private fun free(kind: PartialKind, target: Int? = null, lead: Int, cap: Int? = null, total: Int? = null, early: Boolean = false) =
    NextPartial(kind, true, emptyList(), PartialLimits(target, lead, cap, total, early), null)

private fun closed(kind: PartialKind, options: List<PartialScore>, tieBreak: PartialLimits? = null) =
    NextPartial(kind, false, options, null, tieBreak)

internal fun keypadOf(rules: ScoringRules, requiresWinner: Boolean): ScoreKeypad = when (rules) {
    is ScoringRules.GameSets -> ScoreKeypad(
        rules.setsToWin, rules.nextSet(false), if (rules.setsToWin > 1) rules.nextSet(true) else null, null, null,
    )
    is ScoringRules.PointSets -> ScoreKeypad(
        rules.setsToWin, rules.nextSet(false), if (rules.setsToWin > 1) rules.nextSet(true) else null, null, null,
    )
    is ScoringRules.Goals -> rules.goalsKeypad(requiresWinner)
    is ScoringRules.FixedTotal -> single(free(PartialKind.FIXED_TOTAL, lead = 0, total = rules.total))
    is ScoringRules.Outcome -> single(
        closed(PartialKind.RESULT, listOfNotNull(1 to 0, (0 to 0).takeIf { rules.allowsDraw }, 0 to 1).map { PartialScore(it.first, it.second, false) }),
    )
}

private fun single(next: NextPartial) = ScoreKeypad(null, next, null, null, null)

private fun ScoringRules.GameSets.nextSet(deciding: Boolean): NextPartial {
    val superPoints = superTieBreakPoints.takeIf { deciding && setsToWin > 1 }
    if (superPoints != null) return free(PartialKind.SUPER_TIE_BREAK, superPoints, lead = 2)
    // A própria conferência diz o que vale: teclado e servidor nunca discordam.
    val wins = (0..gamesPerSet + 1).flatMap { high -> (0 until high).map { low -> SheetSet(high, low) } }
        .filter { gameSetError(it, deciding) == null }
        .map { PartialScore(it.a, it.b, it.a == tieBreakAt + 1 && it.b == tieBreakAt) }
    return closed(
        PartialKind.GAMES_SET,
        wins + wins.map { PartialScore(it.b, it.a, it.tieBreak) },
        PartialLimits(tieBreakPoints, lead = 2, cap = null, total = null, mayEndBeforeTarget = false),
    )
}

private fun ScoringRules.PointSets.nextSet(deciding: Boolean): NextPartial =
    free(PartialKind.POINTS_SET, if (deciding && setsToWin > 1) decidingSetPoints else pointsPerSet, lead = 2, cap = cap)

private fun ScoringRules.Goals.goalsKeypad(requiresWinner: Boolean): ScoreKeypad {
    val mustDecide = requiresWinner || !allowsDraw
    val extra = mustDecide && (drawResolution == DrawResolution.EXTRA_TIME_AND_PENALTIES || drawResolution == DrawResolution.EXTRA_TIME_ONLY)
    val penalties = mustDecide && (drawResolution == DrawResolution.EXTRA_TIME_AND_PENALTIES || drawResolution == DrawResolution.STRAIGHT_PENALTIES)
    return ScoreKeypad(
        setsToWin = null,
        regular = free(PartialKind.GOALS, lead = 0),
        deciding = null,
        extraTime = if (extra) free(PartialKind.EXTRA_TIME, lead = if (penalties) 0 else 1) else null,
        penalties = if (penalties) free(PartialKind.PENALTIES, penaltySeries, lead = 1, early = true) else null,
    )
}

internal fun progressOf(rules: ScoringRules, partial: ScoreSheet?, requiresWinner: Boolean, campaign: Side?): ScoreProgress {
    val keypad = keypadOf(rules, requiresWinner)
    if (partial == null) return ScoreProgress(false, null, 0, 0, keypad.regular, null, null)
    val totals = partial.totals()
    fun result(decided: Boolean = false, winner: Side? = null, next: NextPartial? = null, invalid: SheetCheck.Invalid? = null) =
        ScoreProgress(decided, winner, totals.setsWon, totals.setsLost, next, invalid?.error, invalid?.setIndex)
    val check = rules.check(partial, requiresWinner, campaign)
    if (check !is SheetCheck.Invalid) return result(decided = true, winner = (check as SheetCheck.Valid).winner)
    val next = when (check.error) {
        SheetError.NO_SETS -> keypad.regular
        SheetError.MATCH_NOT_FINISHED -> {
            val last = keypad.setsToWin!! - 1
            if (totals.setsWon == last && totals.setsLost == last) keypad.deciding else keypad.regular
        }
        SheetError.DRAW_NOT_ALLOWED -> {
            val extraPlayed = partial is ScoreSheet.Goals && (partial.extraA != null || partial.extraB != null)
            if (extraPlayed) keypad.penalties else keypad.extraTime ?: keypad.penalties
        }
        else -> null
    }
    return if (next != null) result(next = next) else result(invalid = check)
}
