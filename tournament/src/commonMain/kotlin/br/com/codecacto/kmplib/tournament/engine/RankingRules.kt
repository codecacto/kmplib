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

    /** Soma, jogo a jogo, de games ganhos ÷ jogados. Não é a razão das somas: as duas podem inverter a ordem (FPT-PR). */
    UNIT_RATIO_SUM,
}

enum class Scope {
    /** Todos os jogos do grupo. */
    ALL,

    /** Só os jogos entre quem está empatado agora. */
    AMONG_TIED,
}

/**
 * @property onlyForTwo pula o critério quando há três ou mais empatados. O confronto direto é sempre assim.
 * @property tiedCount o critério só vale com esta quantidade de empatados (praia da FIVB: razão entre eles com três).
 * @property restarts o que fazer depois que ESTE critério separa; nulo = [RankingRules.afterSplit]. Na Copa de 2026, os
 *   critérios entre os empatados recomeçam e os gerais não.
 * @property revisited só para o confronto direto como PRIMEIRO desempate: volta a valer quando um bloco maior se reduz a
 *   dois. Desligue quando o regulamento usa cada passo uma vez só.
 */
data class Criterion(
    val metric: Metric,
    val scope: Scope = Scope.ALL,
    val onlyForTwo: Boolean = false,
    val tiedCount: IntRange? = null,
    val restarts: Boolean? = null,
    val revisited: Boolean = true,
)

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
 * @property extraTimeWin e [extraTimeLoss] jogo decidido na prorrogação (futebol de areia).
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
    val extraTimeWin: Ratio? = null,
    val extraTimeLoss: Ratio? = null,
) {
    companion object {
        fun of(win: Int, draw: Int, loss: Int, absence: Int = 0): PointsTable =
            PointsTable(Ratio.of(win), Ratio.of(draw), Ratio.of(loss), absence = Ratio.of(absence))
    }
}

/** Quanto recebe o atleta do americano na rodada em que folga. */
enum class RestCompensation { NONE, OWN_AVERAGE, HALF_OF_TOTAL }

/**
 * Convenções de cálculo com que a regra nasceu. Torneio criado antes fica na [ORIGINAL]; toda regra de
 * [SportRankings] é [REVISED].
 */
enum class RankingEdition {
    ORIGINAL,

    /**
     * - Razão sem nada ganho nem perdido ([Ratio.NONE]) fica abaixo de qualquer outra. Decisão do produto, sem norma.
     * - Folga do suíço conforme FIDE C.07, 16.4: adversário com os pontos do próprio participante, até meio ponto por rodada.
     * - Jogo cancelado que deixa alguém com jogos a menos: a comparação passa a ser pela média por jogo.
     * - Desclassificação e saída com atestado usam o placar de W.O. da regra.
     * - O sorteio de cada um não depende de quem mais está na lista.
     */
    REVISED,
}

/**
 * Regra completa de classificação. Predefinições por esporte em [RankingPresets].
 *
 * @property criteria em ordem, começando pelo que abre a tabela (pontos ou vitórias).
 * @property directWhenTwoRemain **ignorado desde a 2.418.0.** Quem decide é a lista: com o confronto direto como PRIMEIRO
 *   desempate ([directComesFirst]), ele volta a valer quando um bloco se reduz a dois; em qualquer outra posição, só na
 *   vez dele; fora da lista, nunca.
 * @property walkoverSheet placar padrão do W.O., visto pelo vencedor. Nulo = o do resultado. As predefinições trazem o do
 *   formato mais comum do esporte: em jogo de sets, chame [withScoring].
 * @property walkoverLoserSheet placar do W.O. para QUEM PERDE, visto por ele, quando é assimétrico
 *   (vôlei de praia: o vencedor leva 2-0 com 0:0; o ausente, 0-2 com 0:42).
 * @property superTieBreakUnits games que o super tie-break vale. **As predefinições usam 0** (conta como
 *   set, não como game). O motor antigo (`Score.Sets`) conta 1 e não mudou.
 * @property withdrawal o que fazer com quem SAI da competição (desclassificado ou com atestado), quando é diferente de
 *   [absence], que vale para quem só faltou a um jogo: no futebol, W.O. é 3 a 0 e quem abandona tem tudo anulado.
 *   Para manter os jogos feitos, `copy(withdrawal = AbsencePolicy.STANDARD_SCORE)`: quem saiu fica fora da disputa.
 * @property averageWhenCancelled jogo cancelado que deixa alguém com jogos a menos: tudo o que se soma (pontos, vitórias,
 *   saldos, cartões) passa a média por jogo; na conta entre os empatados, também quando só ali falta jogo. Decisão do
 *   produto, sem norma. Suíço e americano têm compensação própria.
 * @property retirementKeepsWinnerUnits na desistência, o vencedor leva só os pontos que fez ([Encounter.partial]); para quem
 *   parou, o set conta completo (vôlei de praia: FIVB 2026).
 * @property superTieBreakSets sets que o super tie-break vale (1 em todas as normas lidas).
 * @property averageWhenUneven usa a média por jogo quando alguém jogou menos que os outros.
 * @property walkoverInAverage falso = na média de pontos, o W.O. não conta para quem venceu e conta como 0 para quem perdeu
 *   (FIBA 3x3, 20.2.1).
 * @property unitsForCap máximo de pontos feitos que cada jogo soma em [Metric.UNITS_FOR] (FIBA 3x3: 21). O placar e
 *   [RankingRow.totals] não mudam: em [Parcel], `won` é o real e `value`, o contado.
 * @property directByWinsOnly o confronto direto olha só vitórias; uma para cada um, segue ao próximo critério (FIBA 3x3).
 * @property keepsAnnulledCards os cartões de jogo anulado pela saída do adversário continuam contando.
 * @property zeroAsOne no "ganhos ÷ perdidos", zero perdido vira 1 (CBT Kids). Sem isso, quem não perdeu nada fica à frente.
 * @property secondYellowWeight e [yellowThenRedWeight] pesos de [Cards.secondYellow] e [Cards.yellowThenRed].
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
    val edition: RankingEdition = RankingEdition.ORIGINAL,
    val superTieBreakSets: Int = 1,
    val averageWhenUneven: Boolean = false,
    val walkoverInAverage: Boolean = true,
    val keepsAnnulledCards: Boolean = false,
    val zeroAsOne: Boolean = false,
    val secondYellowWeight: Int = 3,
    val yellowThenRedWeight: Int = 5,
    val withdrawal: AbsencePolicy? = null,
    val averageWhenCancelled: Boolean = edition == RankingEdition.REVISED,
    val retirementKeepsWinnerUnits: Boolean = false,
    val unitsForCap: Int? = null,
    val directByWinsOnly: Boolean = false,
) {
    init {
        require(criteria.isNotEmpty()) { "criteria must not be empty" }
        require(superTieBreakUnits in 0..1)
        require(superTieBreakSets in 0..1)
        require(withdrawal == null || (withdrawal != AbsencePolicy.ANNUL_MATCH && absence != AbsencePolicy.ANNUL_MATCH)) {
            "withdrawal does not combine with ANNUL_MATCH"
        }
    }

    /** O que esta regra faz com os jogos de quem perdeu assim. */
    internal fun policyFor(ending: MatchEnding): AbsencePolicy =
        if (ending == MatchEnding.DISQUALIFICATION || ending == MatchEnding.EXCUSED_WITHDRAWAL) withdrawal ?: absence else absence

    /** O confronto direto é o primeiro desempate, e por isso volta a valer sempre que um bloco se reduz a dois. */
    val directComesFirst: Boolean get() = criteria.getOrNull(1)?.let { it.metric == Metric.HEAD_TO_HEAD && it.revisited } == true

    /**
     * O placar do W.O. no formato do jogo: o alvo do set a zero, em CADA set necessário para vencer (futevôlei de um set,
     * 18-0; melhor de três, 18-0 18-0). Vale para o W.O., para quem sai e para os jogos revertidos por isso. O set
     * decisivo menor não entra: quem vence por W.O. não chega a ele. No vôlei de praia continua assimétrico.
     *
     * Chame em toda categoria de sets, com a regra da fase de grupos. Em gols e pontos corridos nada muda: ali o placar
     * do W.O. é do esporte.
     */
    fun withScoring(scoring: ScoringRules): RankingRules {
        val sheet = scoring.walkoverSheet() as? ScoreSheet.Sets ?: return this
        if (walkoverLoserSheet == null) return copy(walkoverSheet = sheet)
        val sets = sheet.sets.size
        return copy(
            walkoverSheet = ScoreSheet.Totals(sets, 0, 0, 0),
            walkoverLoserSheet = ScoreSheet.Totals(0, sets, 0, sheet.sets.sumOf { it.a }),
        )
    }

    /**
     * O que acontece com quem não apareceu ou saiu, com o placar padrão do esporte.
     * @param sheet placar visto pelo vencedor; veja [ScoringRules.walkoverSheet].
     */
    fun withAbsence(policy: AbsencePolicy, sheet: ScoreSheet? = walkoverSheet): RankingRules =
        copy(absence = policy, walkoverSheet = sheet, walkoverLoserSheet = walkoverLoserSheet.takeIf { sheet == walkoverSheet })

    /**
     * Os desempates na ordem, cada um uma vez, sem o critério que abre a tabela nem o sorteio. É a lista a mostrar ao
     * organizador: [withTieBreakers] com ela devolve esta mesma regra.
     */
    val tieBreakers: List<Metric> get() = tieBreakersOf(criteria.map { it.metric })

    /**
     * Desempate na ordem escolhida pelo organizador, em qualquer formato. O critério que abre a tabela (pontos ou
     * vitórias) continua o primeiro.
     *
     * - **Lista igual a [tieBreakers]:** devolve esta regra inteira, com o recomeço e os critérios entre os empatados que a
     *   norma manda. O critério que abre a tabela e o sorteio no fim podem vir ou não na lista.
     * - **Lista diferente:** ao pé da letra. Cada critério, sobre todos os jogos, decide na sua vez e **nada recomeça**; por
     *   fim, o sorteio. Única volta: o confronto direto, sendo o primeiro da lista, vale de novo quando sobram dois. Em
     *   outra posição, só na vez dele e com dois empatados.
     * - **Lista vazia**, ou só com o critério que abre: empatou, sorteio.
     *
     * Chame sobre a regra do esporte, não sobre uma já alterada: a comparação é com a regra recebida.
     */
    fun withTieBreakers(order: List<Metric>): RankingRules {
        val chosen = tieBreakersOf(order)
        if (chosen == tieBreakers) return this
        val literal = chosen.map {
            if (it == Metric.HEAD_TO_HEAD) Criterion(it, Scope.AMONG_TIED, onlyForTwo = true) else Criterion(it)
        }
        return copy(criteria = listOf(criteria.first()) + literal, afterSplit = AfterSplit.CONTINUE)
    }

    private fun tieBreakersOf(metrics: List<Metric>) =
        metrics.takeWhile { it != Metric.DRAW }.distinct() - criteria.first().metric
}
