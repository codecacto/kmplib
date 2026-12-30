package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.RandomSource
import br.com.codecacto.kmplib.tournament.Side
import br.com.codecacto.kmplib.tournament.shuffledBy

/**
 * Um jogo do ponto de vista da classificação. Cada lado é uma LISTA, porque no Super 8 e no
 * americano quem pontua é o atleta, e a dupla muda a cada jogo. Lado B vazio = folga do suíço.
 *
 * @property rubbersA partidas vencidas no confronto por equipes.
 * @property absent atletas que faltaram (ou foram desclassificados, ou saíram com atestado). **Informe sempre em jogo de
 *   duplas do rodízio:** sem isso não há como saber qual dos dois faltou, e com [AbsencePolicy.ANNUL_MATCH] o jogo é
 *   anulado para os quatro. Com um só no lado, não precisa.
 */
data class Encounter(
    val sideA: List<Long>,
    val sideB: List<Long>,
    val winner: Side?,
    val sheet: ScoreSheet? = null,
    val ending: MatchEnding = MatchEnding.NORMAL,
    val cardsA: Cards = Cards.NONE,
    val cardsB: Cards = Cards.NONE,
    val rubbersA: Int = 0,
    val rubbersB: Int = 0,
    val absent: Set<Long> = emptySet(),
) {
    init {
        val atFault = (if (winner == Side.A) emptyList() else sideA) + (if (winner == Side.B) emptyList() else sideB)
        require(absent.isEmpty() || (ending.removesLoser && atFault.containsAll(absent))) { "absent athletes must be on the losing side" }
    }

    constructor(a: Long, b: Long, winner: Side?, sheet: ScoreSheet? = null) : this(listOf(a), listOf(b), winner, sheet)

    companion object {
        /** Folga do suíço: vale vitória, contra um adversário fictício. */
        fun rest(id: Long): Encounter = Encounter(listOf(id), emptyList(), Side.A)

        /** Vencedor deduzido do placar. */
        fun of(sideA: List<Long>, sideB: List<Long>, a: Int, b: Int): Encounter {
            val winner = if (a > b) Side.A else if (b > a) Side.B else null
            return Encounter(sideA, sideB, winner, ScoreSheet.Goals(a, b))
        }
    }
}

/**
 * @property pointsAdjustment punição ou bônus, por participante.
 * @property externalRank posição num ranking de fora (1 = melhor).
 * @property manualOrder ordem decidida pelo organizador, no lugar do sorteio.
 * @property rests folgas de cada atleta no americano.
 * @property restTotal total de pontos do jogo, para [RestCompensation.HALF_OF_TOTAL].
 */
data class RankingInput(
    val participants: List<Long>,
    val encounters: List<Encounter>,
    val seed: Long = 0,
    val pointsAdjustment: Map<Long, Int> = emptyMap(),
    val externalRank: Map<Long, Int> = emptyMap(),
    val manualOrder: List<Long> = emptyList(),
    val rests: Map<Long, Int> = emptyMap(),
    val restTotal: Int = 0,
)

/**
 * Um passo da explicação: neste critério, estes participantes estavam empatados e estes foram os
 * valores. A tela escreve a frase; o motor só entrega os dados.
 *
 * @property perMatch os valores são média por jogo.
 */
data class TieStep(val metric: Metric, val scope: Scope, val values: Map<Long, Ratio>, val perMatch: Boolean = false) {
    val tied: Set<Long> get() = values.keys
}

/**
 * @property explanation caminho que levou a esta posição, na ordem. O último passo é o que decidiu.
 * @property excluded saiu do grupo e não disputa vaga.
 */
data class RankingRow(
    val position: Int,
    val participantId: Long,
    val played: Int,
    val wins: Int,
    val draws: Int,
    val losses: Int,
    val points: Ratio,
    val totals: SheetTotals,
    val cards: Cards,
    val rubbersWon: Int,
    val rubbersLost: Int,
    val excluded: Boolean,
    val explanation: List<TieStep>,
)

/** Um participante cuja linha mudou. [group] é 0 quando a classificação não é de grupo. */
data class StandingChange(val group: Int, val participantId: Long, val before: RankingRow, val after: RankingRow)

/**
 * O que muda entre duas situações da mesma tabela. Nada é gravado.
 *
 * @property lostResults índices, em `after.encounters`, dos jogos cujo resultado valia e deixou de valer (ou virou).
 */
data class RankingImpact(val lostResults: List<Int>, val standings: List<StandingChange>, val after: List<RankingRow>)

/** Classificação com desempate configurável e explicado. */
object Ranking {

    fun compute(input: RankingInput, rules: RankingRules): List<RankingRow> = RankingEngine(input, rules).run()

    /**
     * Efeito de um W.O., desistência ou desclassificação ANTES de aplicar, nos formatos sem tabela inteira (suíço e
     * rodízios). [after] é [before] com o jogo novo. Nos outros, use [CompetitionPlan.previewCorrection].
     */
    fun preview(before: RankingInput, after: RankingInput, rules: RankingRules): RankingImpact {
        val old = RankingEngine(before, rules)
        val new = RankingEngine(after, rules)
        val known = before.encounters.toSet()
        val lost = after.encounters.indices.filter { index ->
            val encounter = after.encounters[index]
            encounter in known && old.effective(encounter) != new.effective(encounter)
        }
        val rows = new.run()
        return RankingImpact(lost, standingChanges(0, old.run(), rows), rows)
    }
}

internal fun standingChanges(group: Int, before: List<RankingRow>, after: List<RankingRow>): List<StandingChange> {
    val old = before.associateBy { it.participantId }
    return after.mapNotNull { row ->
        val previous = old[row.participantId] ?: return@mapNotNull null
        // A explicação muda à toa quando muda a linha de um vizinho.
        StandingChange(group, row.participantId, previous, row)
            .takeIf { previous.copy(explanation = emptyList()) != row.copy(explanation = emptyList()) }
    }
}

internal class RankingEngine(private val input: RankingInput, private val rules: RankingRules) {

    private class Line(
        val opponents: List<Long>,
        val result: Int,
        val points: Ratio,
        val possible: Ratio,
        val totals: SheetTotals,
        val cards: Cards,
        val rubbersWon: Int,
        val rubbersLost: Int,
    )

    private class Sum(lines: List<Line>) {
        val played = lines.size
        val wins = lines.count { it.result > 0 }
        val draws = lines.count { it.result == 0 }
        val losses = lines.count { it.result < 0 }
        val points = lines.fold(Ratio.ZERO) { acc, line -> acc + line.points }
        val possible = lines.fold(Ratio.ZERO) { acc, line -> acc + line.possible }
        val totals = lines.fold(SheetTotals.ZERO) { acc, line -> acc + line.totals }
        val cards = lines.fold(Cards.NONE) { acc, line -> acc + line.cards }
        val rubbersWon = lines.sumOf { it.rubbersWon }
        val rubbersLost = lines.sumOf { it.rubbersLost }
    }

    private val ids = input.participants
    private val removed: Set<Long> = buildSet {
        for (encounter in input.encounters) {
            if (!encounter.ending.removesLoser) continue
            if (encounter.absent.isNotEmpty()) {
                addAll(encounter.absent)
                continue
            }
            if (encounter.winner != Side.A) addAll(encounter.sideA)
            if (encounter.winner != Side.B) addAll(encounter.sideB)
        }
    }

    /** Quem saiu só fica fora da disputa quando a política tira os jogos dele da conta. */
    private val excluded: Set<Long> = when (rules.absence) {
        AbsencePolicy.STANDARD_SCORE -> emptySet()
        AbsencePolicy.ANNUL_ALL, AbsencePolicy.REVERT_ALL -> removed
        AbsencePolicy.ANNUL_MATCH ->
            input.encounters.filter { it.ending == MatchEnding.DISQUALIFICATION }.flatMap(::absentIn).toSet()
    }

    /** Jogo anulado deixa contagens desiguais: a comparação passa a ser por jogo. */
    private val averages = rules.perMatchAverage || (
        rules.absence == AbsencePolicy.ANNUL_MATCH &&
            input.encounters.any { it.ending.removesLoser || it.ending == MatchEnding.CANCELLED }
        )

    private val lines: Map<Long, List<Line>> = buildLines()
    private val overall: Map<Long, Sum> = ids.associateWith { Sum(lines.getValue(it)) }
    private val fullPoints: Map<Long, Ratio> = ids.associateWith { id ->
        overall.getValue(id).points + compensation(id) + Ratio.of(input.pointsAdjustment[id] ?: 0)
    }
    private val rounds = lines.values.maxOfOrNull { it.size } ?: 0
    private val steps = HashMap<Long, MutableList<TieStep>>()
    private val drawOrder: Map<Long, Int> by lazy {
        val source: RandomSource = SeededRandom(input.seed)
        val drawn = ids.sorted().shuffledBy(source)
        val manual = input.manualOrder.filter { it in ids }
        (manual + drawn.filter { it !in manual }).withIndex().associate { it.value to it.index + 1 }
    }

    init {
        require(ids.toSet().size == ids.size) { "participants must not repeat" }
    }

    fun run(): List<RankingRow> {
        val competing = ids.filter { it !in excluded }
        val order = resolve(competing, 0, null) + ids.filter { it in excluded }
        return order.mapIndexed { index, id ->
            val sum = overall.getValue(id)
            RankingRow(
                position = index + 1,
                participantId = id,
                played = sum.played,
                wins = sum.wins,
                draws = sum.draws,
                losses = sum.losses,
                points = fullPoints.getValue(id),
                totals = sum.totals,
                cards = sum.cards,
                rubbersWon = sum.rubbersWon,
                rubbersLost = sum.rubbersLost,
                excluded = id in excluded,
                explanation = steps[id].orEmpty(),
            )
        }
    }

    // ---- Linhas -------------------------------------------------------------------------------

    private fun buildLines(): Map<Long, List<Line>> {
        val result = ids.associateWith { mutableListOf<Line>() }
        for (encounter in input.encounters) {
            if (rules.absence == AbsencePolicy.ANNUL_MATCH && encounter.ending.removesLoser) {
                addAbsence(encounter, result)
                continue
            }
            val effective = effective(encounter) ?: continue
            for (side in Side.entries) {
                val own = if (side == Side.A) effective.sideA else effective.sideB
                val others = if (side == Side.A) effective.sideB else effective.sideA
                val line = lineOf(effective, side, others)
                own.forEach { result[it]?.add(line) }
            }
        }
        return result
    }

    /** O jogo como a classificação o vê; nulo = não conta. */
    fun effective(encounter: Encounter): Encounter? = when {
        encounter.ending == MatchEnding.CANCELLED -> null
        rules.absence == AbsencePolicy.ANNUL_MATCH -> encounter.takeIf { !it.ending.removesLoser }
        (encounter.sideA + encounter.sideB).none { it in excluded } -> encounter
        rules.absence == AbsencePolicy.ANNUL_ALL -> null
        else -> reverted(encounter)
    }

    /** Quem faltou neste jogo, quando dá para saber. */
    private fun absentIn(encounter: Encounter): Set<Long> = encounter.absent.ifEmpty {
        Side.entries.filter { it != encounter.winner }
            .mapNotNull { (if (it == Side.A) encounter.sideA else encounter.sideB).singleOrNull() }.toSet()
    }

    /** `ANNUL_MATCH`: derrota só para quem faltou. A saída com atestado não custa games. */
    private fun addAbsence(encounter: Encounter, result: Map<Long, MutableList<Line>>) {
        val absent = absentIn(encounter)
        val counted = if (encounter.ending == MatchEnding.EXCUSED_WITHDRAWAL) encounter.copy(sheet = null) else encounter
        for (side in Side.entries) {
            val own = (if (side == Side.A) encounter.sideA else encounter.sideB).filter { it in absent }
            val others = if (side == Side.A) encounter.sideB else encounter.sideA
            own.forEach { result[it]?.add(lineOf(counted, side, others)) }
        }
    }

    /** `REVERT_ALL`: o jogo vira derrota de quem saiu, pelo placar padrão. */
    private fun reverted(encounter: Encounter): Encounter {
        val aOut = encounter.sideA.any { it in excluded }
        val bOut = encounter.sideB.any { it in excluded }
        val winner = if (aOut && bOut) null else if (aOut) Side.B else Side.A
        val ending = if (winner == null) MatchEnding.DOUBLE_WALKOVER else MatchEnding.WALKOVER
        return encounter.copy(winner = winner, ending = ending)
    }

    private fun lineOf(encounter: Encounter, side: Side, opponents: List<Long>): Line {
        val won = encounter.winner == side
        val bothOut = encounter.ending == MatchEnding.DOUBLE_WALKOVER
        val result = if (won) 1 else if (encounter.winner != null || bothOut) -1 else 0
        val sheet = sheetFor(encounter, side)
        val totals = sheet?.totals(rules.superTieBreakUnits) ?: SheetTotals.ZERO
        return Line(
            opponents = opponents,
            result = result,
            points = pointsFor(encounter, result, totals, sheet),
            possible = if (rules.points.unitsAsPoints) Ratio.of(totals.unitsWon + totals.unitsLost) else rules.points.win,
            totals = totals,
            cards = if (side == Side.A) encounter.cardsA else encounter.cardsB,
            rubbersWon = if (side == Side.A) encounter.rubbersA else encounter.rubbersB,
            rubbersLost = if (side == Side.A) encounter.rubbersB else encounter.rubbersA,
        )
    }

    private fun sheetFor(encounter: Encounter, side: Side): ScoreSheet? {
        val absent = encounter.ending == MatchEnding.WALKOVER || encounter.ending == MatchEnding.DOUBLE_WALKOVER
        if (!absent) return encounter.sheet?.from(side)
        val standard = rules.walkoverSheet
        return if (encounter.winner == side) {
            standard ?: encounter.sheet?.from(side)
        } else {
            rules.walkoverLoserSheet ?: standard?.mirrored() ?: encounter.sheet?.from(side)
        }
    }

    private fun pointsFor(encounter: Encounter, result: Int, totals: SheetTotals, sheet: ScoreSheet?): Ratio {
        val table = rules.points
        if (table.unitsAsPoints) return Ratio.of(totals.unitsWon)
        val tight = totals.setsWon + totals.setsLost > 1 && kotlin.math.abs(totals.setsWon - totals.setsLost) == 1
        val penalties = (sheet as? ScoreSheet.Goals)?.penaltiesA != null
        return when {
            result > 0 && penalties -> table.penaltyWin ?: table.win
            result > 0 && tight -> table.tightWin ?: table.win
            result > 0 -> table.win
            result == 0 -> table.draw
            encounter.ending == MatchEnding.DOUBLE_WALKOVER -> table.bothAbsent
            encounter.ending.removesLoser -> table.absence
            encounter.ending == MatchEnding.RETIREMENT -> table.unfinished ?: table.loss
            penalties -> table.penaltyLoss ?: table.loss
            tight -> table.tightLoss ?: table.loss
            else -> table.loss
        }
    }

    private fun compensation(id: Long): Ratio {
        val rests = input.rests[id] ?: 0
        val sum = overall.getValue(id)
        return when (rules.restCompensation) {
            RestCompensation.NONE -> Ratio.ZERO
            RestCompensation.HALF_OF_TOTAL -> Ratio.of(rests.toLong() * input.restTotal, 2)
            RestCompensation.OWN_AVERAGE -> if (sum.played == 0) Ratio.ZERO else sum.points * Ratio.of(rests) / sum.played.toLong()
        }
    }

    // ---- Desempate ----------------------------------------------------------------------------

    private fun resolve(block: List<Long>, start: Int, above: Long?): List<Long> {
        if (block.size < 2) return block
        if (block.size == 2 && rules.directWhenTwoRemain && start > 0) {
            val direct = headToHead(block)
            if (direct.values.toSet().size > 1) {
                record(TieStep(Metric.HEAD_TO_HEAD, Scope.AMONG_TIED, direct))
                return block.sortedByDescending { direct.getValue(it) }
            }
        }
        for (index in start until rules.criteria.size) {
            val criterion = rules.criteria[index]
            if (criterion.onlyForTwo && block.size > 2) continue
            val values = valuesOf(criterion, block, above)
            if (values.values.toSet().size < 2) continue
            record(TieStep(criterion.metric, criterion.scope, values, averages && criterion.metric in AVERAGED))
            val groups = block.groupBy { values.getValue(it) }.entries
                .sortedWith { x, y -> if (criterion.metric.lowerIsBetter) x.key.compareTo(y.key) else y.key.compareTo(x.key) }
                .map { it.value }
            // Recomeçar do zero só faz sentido depois do critério que abre a tabela.
            val next = if (rules.afterSplit == AfterSplit.RESTART && index > 0) 1 else index + 1
            val ordered = mutableListOf<Long>()
            for (group in groups) ordered += resolve(group, next, ordered.lastOrNull() ?: above)
            return ordered
        }
        val drawn = block.associateWith { Ratio.of(drawOrder.getValue(it)) }
        record(TieStep(Metric.DRAW, Scope.ALL, drawn))
        return block.sortedBy { drawOrder.getValue(it) }
    }

    private fun record(step: TieStep) = step.values.keys.forEach { steps.getOrPut(it) { mutableListOf() } += step }

    private fun sumAgainst(id: Long, others: Set<Long>): Sum =
        Sum(lines.getValue(id).filter { line -> line.opponents.any { it != id && it in others } })

    private fun valuesOf(criterion: Criterion, block: List<Long>, above: Long?): Map<Long, Ratio> {
        if (criterion.metric == Metric.HEAD_TO_HEAD) return headToHead(block)
        val tied = block.toSet()
        return block.associateWith { id ->
            val among = criterion.scope == Scope.AMONG_TIED
            val sum = if (among) sumAgainst(id, tied) else overall.getValue(id)
            val points = if (among) sum.points else fullPoints.getValue(id)
            value(criterion.metric, id, sum, points, above)
        }
    }

    private fun value(metric: Metric, id: Long, sum: Sum, points: Ratio, above: Long?): Ratio = when (metric) {
        Metric.POINTS -> perMatch(points, sum, restsCounted(id))
        Metric.POINTS_PERCENTAGE -> if (sum.possible == Ratio.ZERO) Ratio.ZERO else points * Ratio.of(sum.possible.den, sum.possible.num)
        Metric.WINS -> perMatch(winsOf(sum), sum)
        Metric.HEAD_TO_HEAD -> Ratio.ZERO
        Metric.SET_DIFFERENCE -> perMatch(Ratio.of(sum.totals.setsWon - sum.totals.setsLost), sum)
        Metric.SETS_WON -> perMatch(Ratio.of(sum.totals.setsWon), sum)
        Metric.SET_RATIO -> ratio(sum.totals.setsWon, sum.totals.setsWon + sum.totals.setsLost)
        Metric.SET_RATIO_BY_LOST -> ratio(sum.totals.setsWon, sum.totals.setsLost)
        Metric.UNIT_DIFFERENCE -> perMatch(Ratio.of(sum.totals.unitsWon - sum.totals.unitsLost), sum)
        Metric.UNITS_FOR -> perMatch(Ratio.of(sum.totals.unitsWon), sum)
        Metric.UNITS_AGAINST -> perMatch(Ratio.of(sum.totals.unitsLost), sum)
        Metric.UNIT_RATIO -> ratio(sum.totals.unitsWon, sum.totals.unitsWon + sum.totals.unitsLost)
        Metric.UNIT_RATIO_BY_LOST -> ratio(sum.totals.unitsWon, sum.totals.unitsLost)
        Metric.RUBBER_DIFFERENCE -> Ratio.of(sum.rubbersWon - sum.rubbersLost)
        Metric.RUBBER_RATIO -> ratio(sum.rubbersWon, sum.rubbersWon + sum.rubbersLost)
        Metric.RUBBERS_WON -> Ratio.of(sum.rubbersWon)
        Metric.RED_CARDS -> Ratio.of(sum.cards.red)
        Metric.YELLOW_CARDS -> Ratio.of(sum.cards.yellow)
        Metric.CARD_POINTS -> Ratio.of(sum.cards.red * rules.redWeight + sum.cards.yellow * rules.yellowWeight)
        Metric.DIFFERENCE_AGAINST_NEXT_ABOVE -> if (above == null) Ratio.ZERO else
            sumAgainst(id, setOf(above)).totals.let { Ratio.of(it.unitsWon - it.unitsLost) }
        Metric.BUCHHOLZ -> opponentPoints(id).fold(Ratio.ZERO) { acc, p -> acc + p }
        Metric.BUCHHOLZ_CUT1 -> opponentPoints(id).sorted().drop(1).fold(Ratio.ZERO) { acc, p -> acc + p }
        Metric.BUCHHOLZ_DIFFERENCE -> Ratio.of(
            lines.getValue(id).flatMap { it.opponents }.sumOf { o -> overall[o]?.let { it.wins - it.losses } ?: 0 },
        )
        Metric.SONNEBORN_BERGER -> lines.getValue(id).fold(Ratio.ZERO) { acc, line ->
            val strength = strengthOf(line)
            if (line.result > 0) acc + strength else if (line.result == 0) acc + strength / 2 else acc
        }
        Metric.KOYA -> sumAgainst(id, ids.filterTo(HashSet()) { o ->
            fullPoints.getValue(o) * Ratio.of(2) >= overall.getValue(o).possible
        }).points
        Metric.EXTERNAL_RANK -> Ratio.of(input.externalRank[id] ?: Int.MAX_VALUE)
        Metric.DRAW -> Ratio.of(drawOrder.getValue(id))
    }

    private fun perMatch(value: Ratio, sum: Sum, rests: Int = 0): Ratio =
        if (!averages) value else if (sum.played == 0) Ratio.ZERO else value / (sum.played + rests).toLong()

    /** A folga compensada soma pontos; então também entra no divisor. */
    private fun restsCounted(id: Long): Int =
        if (rules.restCompensation == RestCompensation.NONE) 0 else input.rests[id] ?: 0

    private fun winsOf(sum: Sum): Ratio =
        if (rules.drawAsHalfWin) Ratio.of(sum.wins * 2L + sum.draws, 2) else Ratio.of(sum.wins)

    private fun ratio(won: Int, over: Int): Ratio = Ratio.of(won.toLong(), over.toLong())

    /** Pontos de cada adversário. A folga conta como adversário que empatou todas (FIDE C.07, 16.4). */
    private fun opponentPoints(id: Long): List<Ratio> = lines.getValue(id).map(::strengthOf)

    private fun strengthOf(line: Line): Ratio =
        if (line.opponents.isEmpty()) rules.points.draw * Ratio.of(rounds)
        else line.opponents.fold(Ratio.ZERO) { acc, o -> acc + (fullPoints[o] ?: Ratio.ZERO) }

    private fun headToHead(block: List<Long>): Map<Long, Ratio> {
        val none = block.associateWith { Ratio.ZERO }
        if (block.size != 2) return none
        val sums = block.associateWith { id -> sumAgainst(id, block.toSet()) }
        val candidates = listOf<(Sum) -> Int>(
            { it.wins },
            { it.totals.setsWon - it.totals.setsLost },
            { it.totals.unitsWon - it.totals.unitsLost },
        )
        for (measure in candidates) {
            val values = sums.mapValues { Ratio.of(measure(it.value)) }
            if (values.values.toSet().size > 1) return values
        }
        return none
    }

    private companion object {
        val AVERAGED = setOf(
            Metric.POINTS, Metric.WINS, Metric.SET_DIFFERENCE, Metric.SETS_WON, Metric.UNIT_DIFFERENCE,
            Metric.UNITS_FOR, Metric.UNITS_AGAINST,
        )
    }
}
