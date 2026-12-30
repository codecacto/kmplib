package br.com.codecacto.kmplib.tournament.engine

/** O que o critério mede. O maior valor fica na frente; nos "menos é melhor", o motor inverte. */
enum class Metric(val lowerIsBetter: Boolean = false) {
    POINTS,

    /** Pontos feitos ÷ pontos possíveis: compara quem jogou quantidades diferentes. */
    POINTS_PERCENTAGE,
    WINS,

    /** Só separa DOIS participantes. Empatado nos jogos entre eles, vale o saldo desses jogos. */
    HEAD_TO_HEAD,
    SET_DIFFERENCE,
    SETS_WON,

    /** Sets ganhos ÷ jogados. Dá a mesma ordem de ganhos ÷ perdidos; muda só o número exibido. */
    SET_RATIO,
    SET_RATIO_BY_LOST,

    /** Unidade = game, ponto ou gol. */
    UNIT_DIFFERENCE,
    UNITS_FOR,
    UNITS_AGAINST(lowerIsBetter = true),
    UNIT_RATIO,
    UNIT_RATIO_BY_LOST,

    /** Partidas dentro do confronto por equipes. */
    RUBBER_DIFFERENCE,
    RUBBER_RATIO,
    RUBBERS_WON,
    RED_CARDS(lowerIsBetter = true),
    YELLOW_CARDS(lowerIsBetter = true),

    /** Cartões com peso ([RankingRules.yellowWeight], [RankingRules.redWeight]). */
    CARD_POINTS(lowerIsBetter = true),

    /** Saldo contra o colocado imediatamente acima do bloco empatado (USA Pickleball). */
    DIFFERENCE_AGAINST_NEXT_ABOVE,

    /** Soma dos pontos dos adversários. */
    BUCHHOLZ,

    /** Buchholz sem o pior adversário. */
    BUCHHOLZ_CUT1,

    /** Soma de (vitórias − derrotas) dos adversários (suíço com corte). */
    BUCHHOLZ_DIFFERENCE,
    SONNEBORN_BERGER,

    /** Pontos contra quem fez pelo menos metade dos pontos possíveis. */
    KOYA,

    /** Posição num ranking de fora ([RankingInput.externalRank]). */
    EXTERNAL_RANK(lowerIsBetter = true),

    /** Sorteio com a semente gravada, ou [RankingInput.manualOrder]. Sempre o último, mesmo sem declarar. */
    DRAW(lowerIsBetter = true),
}

enum class Scope {
    /** Todos os jogos do grupo. */
    ALL,

    /** Só os jogos entre quem está empatado agora. */
    AMONG_TIED,
}

/** @property onlyForTwo pula o critério quando há três ou mais empatados. */
data class Criterion(val metric: Metric, val scope: Scope = Scope.ALL, val onlyForTwo: Boolean = false)

/** O que fazer com quem CONTINUA empatado depois que um critério separou o bloco. */
enum class AfterSplit {
    /** Volta ao primeiro critério, só com eles (FIBA, ITTF, FIFA). */
    RESTART,

    /** Segue para o próximo critério (CBF). */
    CONTINUE,
}

/** O que acontece na fase de grupos com quem não apareceu, foi desclassificado ou saiu. */
enum class AbsencePolicy {
    /** Nenhum jogo dele conta. Muda a classificação dos OUTROS depois do fato. */
    ANNUL_ALL,

    /** O que jogou vale; o W.O. entra com o placar padrão. */
    STANDARD_SCORE,

    /** Todos os jogos dele viram derrota pelo placar padrão. */
    REVERT_ALL,

    /**
     * Só o jogo que não aconteceu é anulado; tudo o que foi jogado vale. Para quem faltou ([Encounter.absent]) o jogo
     * vira derrota; para o parceiro e os adversários, não existe. Como alguém fica com jogos a menos, a classificação
     * passa a comparar a MÉDIA por jogo. Desclassificado fica fora da disputa. É o padrão dos rodízios individuais.
     */
    ANNUL_MATCH,
}

/**
 * Pontos por jogo.
 *
 * @property tightWin vitória no set decisivo (3-2, 2-1). Nulo = igual a [win].
 * @property tightLoss derrota no set decisivo. Nulo = igual a [loss].
 * @property absence derrota de quem não apareceu.
 * @property bothAbsent para cada um, quando ninguém apareceu.
 * @property unfinished derrota de quem parou no meio. Nulo = igual a [loss].
 * @property penaltyWin e [penaltyLoss] empate decidido nos pênaltis na fase de grupos.
 * @property unitsAsPoints americano: cada ponto do jogo vai para os dois da dupla.
 */
data class PointsTable(
    val win: Ratio = Ratio.ONE,
    val draw: Ratio = Ratio.ZERO,
    val loss: Ratio = Ratio.ZERO,
    val tightWin: Ratio? = null,
    val tightLoss: Ratio? = null,
    val absence: Ratio = Ratio.ZERO,
    val bothAbsent: Ratio = Ratio.ZERO,
    val unfinished: Ratio? = null,
    val penaltyWin: Ratio? = null,
    val penaltyLoss: Ratio? = null,
    val unitsAsPoints: Boolean = false,
) {
    companion object {
        fun of(win: Int, draw: Int, loss: Int, absence: Int = 0): PointsTable =
            PointsTable(Ratio.of(win), Ratio.of(draw), Ratio.of(loss), absence = Ratio.of(absence))
    }
}

/** Quanto recebe o atleta do americano na rodada em que folga. */
enum class RestCompensation { NONE, OWN_AVERAGE, HALF_OF_TOTAL }

/**
 * Regra completa de classificação. Predefinições por esporte em [RankingPresets].
 *
 * @property criteria em ordem, começando pelo que abre a tabela (pontos ou vitórias).
 * @property directWhenTwoRemain assim que um bloco fica com dois, o confronto direto vem antes de tudo.
 * @property walkoverSheet placar padrão do W.O., visto pelo vencedor. Nulo = o do resultado.
 * @property walkoverLoserSheet placar do W.O. para QUEM PERDE, visto por ele, quando é assimétrico
 *   (vôlei de praia: o vencedor leva 2-0 com 0:0; o ausente, 0-2 com 0:42).
 * @property superTieBreakUnits games que o super tie-break vale. **As predefinições usam 0** (conta como
 *   set, não como game). O motor antigo (`Score.Sets`) conta 1 e não mudou.
 * @property drawAsHalfWin empate vale meia vitória na contagem de vitórias.
 * @property perMatchAverage divide pontos, vitórias e saldos pelos jogos feitos (rodízio em que alguém
 *   ficou com jogos a menos).
 */
data class RankingRules(
    val points: PointsTable,
    val criteria: List<Criterion>,
    val afterSplit: AfterSplit = AfterSplit.CONTINUE,
    val directWhenTwoRemain: Boolean = false,
    val absence: AbsencePolicy = AbsencePolicy.STANDARD_SCORE,
    val walkoverSheet: ScoreSheet? = null,
    val walkoverLoserSheet: ScoreSheet? = null,
    val superTieBreakUnits: Int = 0,
    val drawAsHalfWin: Boolean = false,
    val perMatchAverage: Boolean = false,
    val yellowWeight: Int = 1,
    val redWeight: Int = 3,
    val restCompensation: RestCompensation = RestCompensation.NONE,
) {
    init {
        require(criteria.isNotEmpty()) { "criteria must not be empty" }
        require(superTieBreakUnits in 0..1)
    }

    /**
     * Desempate na ordem escolhida pelo organizador, em qualquer formato. O critério que abre a tabela (pontos ou
     * vitórias) continua o primeiro; o confronto direto vale quando há só dois empatados. A ordem é seguida à risca:
     * [directWhenTwoRemain] é desligado. Lista vazia não muda nada.
     */
    fun withTieBreakers(order: List<Metric>): RankingRules {
        val opening = criteria.first()
        val chosen = order.distinct().filter { it != opening.metric }.map {
            if (it == Metric.HEAD_TO_HEAD) Criterion(it, Scope.AMONG_TIED, onlyForTwo = true) else Criterion(it)
        }
        return if (chosen.isEmpty()) this else copy(criteria = listOf(opening) + chosen, directWhenTwoRemain = false)
    }
}
