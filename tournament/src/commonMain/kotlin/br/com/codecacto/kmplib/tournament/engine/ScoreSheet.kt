package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side

/** Um set. No super tie-break, [a] e [b] são os PONTOS dele e [superTieBreak] é verdadeiro. */
data class SheetSet(
    val a: Int,
    val b: Int,
    val tieBreakA: Int? = null,
    val tieBreakB: Int? = null,
    val superTieBreak: Boolean = false,
) {
    fun of(side: Side): Int = if (side == Side.A) a else b
    val winner: Side? get() = if (a > b) Side.A else if (b > a) Side.B else null
}

/** Placar de um jogo. Resultado simples (xadrez, e-sports sem mapas) não tem placar: use `null`. */
sealed interface ScoreSheet {
    data class Sets(val sets: List<SheetSet>) : ScoreSheet

    /**
     * Gols ou pontos. A prorrogação é o que se fez NELA, somada ao tempo normal; os pênaltis nunca
     * entram no saldo.
     */
    data class Goals(
        val a: Int,
        val b: Int,
        val extraA: Int? = null,
        val extraB: Int? = null,
        val penaltiesA: Int? = null,
        val penaltiesB: Int? = null,
    ) : ScoreSheet

    /** Soma já pronta: confronto por equipes, ou placar de W.O. que só existe na classificação. */
    data class Totals(val setsA: Int, val setsB: Int, val unitsA: Int, val unitsB: Int) : ScoreSheet

    fun mirrored(): ScoreSheet = when (this) {
        is Sets -> Sets(sets.map { SheetSet(it.b, it.a, it.tieBreakB, it.tieBreakA, it.superTieBreak) })
        is Goals -> Goals(b, a, extraB, extraA, penaltiesB, penaltiesA)
        is Totals -> Totals(setsB, setsA, unitsB, unitsA)
    }

    /** Placar visto pelo lado [side]: ele fica à esquerda. */
    fun from(side: Side): ScoreSheet = if (side == Side.A) this else mirrored()

    /**
     * Totais do lado A. Unidade = game, ponto ou gol, conforme o esporte.
     * @param superTieBreakUnits games que o super tie-break soma para quem o venceu (0 ou 1).
     * @param superTieBreakSets sets que ele soma (1 em todas as normas lidas).
     */
    fun totals(superTieBreakUnits: Int = 0, superTieBreakSets: Int = 1): SheetTotals = when (this) {
        is Goals -> SheetTotals(0, 0, a + (extraA ?: 0), b + (extraB ?: 0))
        is Totals -> SheetTotals(setsA, setsB, unitsA, unitsB)
        is Sets -> SheetTotals(
            setsWon = sets.sumOf { it.sets(Side.A, superTieBreakSets) },
            setsLost = sets.sumOf { it.sets(Side.B, superTieBreakSets) },
            unitsWon = sets.sumOf { it.units(Side.A, superTieBreakUnits) },
            unitsLost = sets.sumOf { it.units(Side.B, superTieBreakUnits) },
        )
    }

    private fun SheetSet.sets(side: Side, superTieBreakSets: Int): Int =
        if (winner != side) 0 else if (superTieBreak) superTieBreakSets else 1

    private fun SheetSet.units(side: Side, superTieBreakUnits: Int): Int = when {
        !superTieBreak -> of(side)
        winner == side -> superTieBreakUnits
        else -> 0
    }

    companion object {
        fun sets(vararg sets: Pair<Int, Int>): Sets = Sets(sets.map { SheetSet(it.first, it.second) })
    }
}

data class SheetTotals(val setsWon: Int, val setsLost: Int, val unitsWon: Int, val unitsLost: Int) {
    operator fun plus(o: SheetTotals) =
        SheetTotals(setsWon + o.setsWon, setsLost + o.setsLost, unitsWon + o.unitsWon, unitsLost + o.unitsLost)

    fun mirrored() = SheetTotals(setsLost, setsWon, unitsLost, unitsWon)

    companion object {
        val ZERO = SheetTotals(0, 0, 0, 0)
    }
}

/** Como o jogo terminou. O `null` (sem [MatchReport]) é o jogo que ainda não terminou. */
enum class MatchEnding {
    NORMAL,

    /** Começou e um lado parou. O outro vence. */
    RETIREMENT,

    /** Um lado não apareceu. */
    WALKOVER,

    /** Ninguém apareceu: ninguém avança e o próximo adversário passa. */
    DOUBLE_WALKOVER,
    DISQUALIFICATION,

    /** SAIU da competição (desistência do torneio ou atestado), sem punição. Faltar a UM jogo é [WALKOVER]. */
    EXCUSED_WITHDRAWAL,

    /** Não vai acontecer e não conta para ninguém. */
    CANCELLED,
    ;

    /** Quem perdeu assim está fora da fase de grupos. */
    val removesLoser: Boolean
        get() = this == WALKOVER || this == DOUBLE_WALKOVER || this == DISQUALIFICATION || this == EXCUSED_WITHDRAWAL
}

/**
 * Cartões de um lado no jogo. Cada advertência entra em UM campo só.
 *
 * @property yellow amarelos que não viraram expulsão.
 * @property red vermelhos diretos (ou todos os vermelhos, quando não se separa).
 * @property secondYellow expulsões por segundo amarelo.
 * @property yellowThenRed quem levou amarelo e depois vermelho direto.
 */
data class Cards(val yellow: Int = 0, val red: Int = 0, val secondYellow: Int = 0, val yellowThenRed: Int = 0) {
    operator fun plus(o: Cards) =
        Cards(yellow + o.yellow, red + o.red, secondYellow + o.secondYellow, yellowThenRed + o.yellowThenRed)

    /** Todas as expulsões. */
    val sentOff: Int get() = red + secondYellow + yellowThenRed

    /** Amarelos que valem como amarelo: o segundo já conta como vermelho. */
    val cautions: Int get() = yellow + yellowThenRed

    companion object {
        val NONE = Cards()
    }
}

/**
 * Resultado de um jogo da tabela.
 *
 * @property sheet o que aconteceu em quadra.
 * @property standingSheet o que a classificação usa, quando é diferente (desistência completa o
 *   placar). Ver [ScoringRules.retirement].
 */
data class MatchReport(
    val matchId: String,
    val winner: Side?,
    val ending: MatchEnding = MatchEnding.NORMAL,
    val sheet: ScoreSheet? = null,
    val standingSheet: ScoreSheet? = null,
    val cardsA: Cards = Cards.NONE,
    val cardsB: Cards = Cards.NONE,
) {
    init {
        val withoutWinner = ending == MatchEnding.DOUBLE_WALKOVER || ending == MatchEnding.CANCELLED
        require(!withoutWinner || winner == null) { "$ending has no winner" }
        require(withoutWinner || ending == MatchEnding.NORMAL || winner != null) { "$ending needs a winner" }
    }

    val countedSheet: ScoreSheet? get() = standingSheet ?: sheet
    val loser: Side? get() = winner?.opposite
}
