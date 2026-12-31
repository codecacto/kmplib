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
 * @property partial na desistência, o placar real, quando [sheet] é o completado pela regra. Só o vôlei de praia usa.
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
    val partial: ScoreSheet? = null,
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
 * @property discarded índices de [encounters] que não contam para ninguém (comparação entre grupos).
 * @property restTotal total de pontos do jogo, para [RestCompensation.HALF_OF_TOTAL].
 * @property out quem saiu ou foi desclassificado, mesmo quando a regra do esporte mantém os jogos dele. Os totais dos outros
 *   não mudam, mas ele não entra em empate, confronto direto, sorteio nem vizinhança de ninguém: fecha a lista, com
 *   [RankingRow.excluded]. Quem não é participante é ignorado.
 * @property placeOnlyWhoPlayed tabela parcial: quem ainda não tem jogo que conte, ou só tem W.O. em que foi ele quem faltou,
 *   vem depois dos classificados, com [RankingRow.unplaced], e também não participa do empate dos outros. As faltas
 *   continuam nos totais dele, e quem venceu por W.O. tem posição. Na tabela final, não ligue.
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
    val discarded: Set<Int> = emptySet(),
    val out: Set<Long> = emptySet(),
    val placeOnlyWhoPlayed: Boolean = false,
)

/**
 * @property explanation caminho que levou a esta posição, na ordem. O último passo é o que decidiu. Sem empate, há um só
 *   passo, com [TieStep.opening]: não o apresente como desempate.
 * @property excluded saiu do grupo e não disputa vaga. [excludedBy] = por quê; nulo quando só [RankingInput.out] diz que saiu.
 * @property above e [below] o vizinho de cima e o de baixo, com o critério e os dois números que decidiram.
 * @property unusedDirects confrontos diretos de que participou e que não valeram, a favor de quem ficou abaixo.
 * @property ignored jogos que não contaram para ele, e por quê.
 * @property unplaced ainda sem jogo que conte, ou só com faltas dele ([RankingInput.placeOnlyWhoPlayed]): não mostre [position].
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
    val above: Neighbour? = null,
    val below: Neighbour? = null,
    val unusedDirects: List<UnusedDirect> = emptyList(),
    val ignored: List<IgnoredGame> = emptyList(),
    val excludedBy: MatchEnding? = null,
    val unplaced: Boolean = false,
) {
    /** Os números da linha, sem a explicação. */
    internal fun figures(): RankingRow =
        copy(explanation = emptyList(), above = null, below = null, unusedDirects = emptyList(), ignored = emptyList(), excludedBy = null)
}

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
            .takeIf { previous.figures() != row.figures() }
    }
}

internal class RankingEngine(private val input: RankingInput, private val rules: RankingRules) {

    private class Line(
        val game: Int,
        val partners: List<Long>,
        val opponents: List<Long>,
        val result: Int,
        val points: Ratio,
        val possible: Ratio,
        val totals: SheetTotals,
        val cards: Cards,
        val rubbersWon: Int,
        val rubbersLost: Int,
        val sheet: ScoreSheet?,
        val ending: MatchEnding,
        val assigned: Boolean,
    ) {
        fun faces(id: Long, others: Set<Long>): Boolean = opponents.any { it != id && it in others }

        fun parcel(value: Ratio, base: Ratio? = null, won: Int = 0, lost: Int = 0) =
            Parcel(game, value, base, won, lost, sheet, ending, assigned)
    }

    private class Sum(lines: List<Line>) {
        val played = lines.size
        val wins = lines.count { it.result > 0 }
        val draws = lines.count { it.result == 0 }
        val losses = lines.count { it.result < 0 }
        val points = lines.fold(Ratio.ZERO) { acc, line -> acc + line.points }
        val possible = lines.fold(Ratio.ZERO) { acc, line -> acc + line.possible }
        val totals = lines.fold(SheetTotals.ZERO) { acc, line -> acc + line.totals }
        val rubbersWon = lines.sumOf { it.rubbersWon }
        val rubbersLost = lines.sumOf { it.rubbersLost }
    }

    /** Um critério medido no bloco. [skip] preenchido = não se aplica. */
    private class Measure(
        val values: Map<Long, Ratio>,
        val parcels: Map<Long, List<Parcel>> = emptyMap(),
        val directBy: Metric? = null,
        val partnerGames: List<Int> = emptyList(),
        val skip: SkipReason? = null,

        /** Preenchido = os valores são média por jogo. */
        val averageReason: AverageReason? = null,
    ) {
        val separates: Boolean get() = values.values.toSet().size > 1
    }

    /**
     * @property index posição do critério na lista.
     * @property equalAmong antes deste passo, a regra olhou os jogos entre estes empatados e eles deram iguais. Não sai de
     *   [TieStep.equal], que omite o que já foi dito.
     */
    private data class Recorded(val step: TieStep, val index: Int, val equalAmong: Boolean)

    private val ids = input.participants
    private val revised = rules.edition == RankingEdition.REVISED
    private val annulled = removedBy(AbsencePolicy.ANNUL_ALL)

    /** Quem tem TODOS os jogos convertidos em derrota pelo placar padrão. */
    private val turned = removedBy(AbsencePolicy.REVERT_ALL)

    private fun removedBy(policy: AbsencePolicy): Set<Long> = buildSet {
        for (encounter in input.encounters) {
            if (!encounter.ending.removesLoser || rules.policyFor(encounter.ending) != policy) continue
            if (encounter.absent.isNotEmpty()) {
                addAll(encounter.absent)
                continue
            }
            if (encounter.winner != Side.A) addAll(encounter.sideA)
            if (encounter.winner != Side.B) addAll(encounter.sideB)
        }
    }

    /** Quem os próprios jogos põem para fora, pela política da regra. */
    private val removed: Set<Long> = when (rules.absence) {
        AbsencePolicy.STANDARD_SCORE, AbsencePolicy.ANNUL_ALL, AbsencePolicy.REVERT_ALL -> annulled + turned + leftKeepingGames()
        AbsencePolicy.ANNUL_MATCH ->
            input.encounters.filter { it.ending == MatchEnding.DISQUALIFICATION }.flatMap(::absentIn).toSet()
    }

    /** Saiu da competição e o regulamento mantém os jogos dele: contam para os outros, mas ele não disputa vaga. */
    private fun leftKeepingGames(): Set<Long> = if (rules.withdrawal != AbsencePolicy.STANDARD_SCORE) emptySet() else {
        input.encounters.filter { it.ending == MatchEnding.DISQUALIFICATION || it.ending == MatchEnding.EXCUSED_WITHDRAWAL }
            .flatMap(::absentIn).toSet()
    }

    private val excluded: Set<Long> = removed + ids.filter { it in input.out }

    private val annulledCards = HashMap<Long, MutableList<Line>>()
    private val lines: Map<Long, List<Line>> = buildLines()
    private val unplaced: Set<Long> =
        if (input.placeOnlyWhoPlayed) ids.filterTo(LinkedHashSet()) { it !in excluded && lines.getValue(it).all { line -> missed(it, line) } } else emptySet()
    private val competing = ids.filter { it !in excluded && it !in unplaced }

    /** Com jogos a menos para alguém, a comparação passa a ser por jogo. Nulo = pelo total. */
    private val averageReason: AverageReason? = run {
        val uneven = competing.map { lines.getValue(it).size }.toSet().size > 1
        val cancelled = input.encounters.any { it.ending == MatchEnding.CANCELLED }
        val annulsMatch = rules.absence == AbsencePolicy.ANNUL_MATCH
        when {
            rules.perMatchAverage -> AverageReason.RULE
            cancelled && (annulsMatch || (rules.averageWhenCancelled && uneven)) -> AverageReason.CANCELLED_GAME
            annulsMatch && input.encounters.any { it.ending.removesLoser } -> AverageReason.ABSENCE
            rules.averageWhenUneven && uneven -> AverageReason.UNEVEN_GAMES
            else -> null
        }
    }
    private val averages: Boolean = averageReason != null
    private val averagedMetrics: Set<Metric> = if (revised) AVERAGED + ALSO_AVERAGED else AVERAGED
    private val overall: Map<Long, Sum> = ids.associateWith { Sum(lines.getValue(it)) }
    private val fullPoints: Map<Long, Ratio> = ids.associateWith { id ->
        overall.getValue(id).points + compensation(id) + Ratio.of(input.pointsAdjustment[id] ?: 0)
    }
    private val rounds = lines.values.maxOfOrNull { it.size } ?: 0
    private val steps = HashMap<Long, MutableList<Recorded>>()
    private val drawn: List<Long> by lazy {
        val drawn = if (revised) {
            ids.sortedWith(compareBy({ SeededRandom(input.seed xor (it * DRAW_SPREAD)).nextLong() }, { it }))
        } else {
            val source: RandomSource = SeededRandom(input.seed)
            ids.sorted().shuffledBy(source)
        }
        val manual = input.manualOrder.filter { it in ids }
        manual + drawn.filter { it !in manual }
    }
    private val drawOrder: Map<Long, Int> by lazy {
        val entrants = if (input.out.isEmpty() && !input.placeOnlyWhoPlayed) drawn else drawn.filter { it in competing }
        entrants.withIndex().associate { it.value to it.index + 1 }
    }

    init {
        require(ids.toSet().size == ids.size) { "participants must not repeat" }
    }

    fun run(): List<RankingRow> {
        val order = resolve(competing, 0, null)
        val unused = unusedDirects(order)
        val out = ids.filter { it in excluded }
        return (order + drawn.filter { it in unplaced } + if (revised) out.sorted() else out).mapIndexed { index, id ->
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
                cards = cardLines(id).fold(Cards.NONE) { acc, line -> acc + line.cards },
                rubbersWon = sum.rubbersWon,
                rubbersLost = sum.rubbersLost,
                excluded = id in excluded,
                explanation = steps[id].orEmpty().map { it.step },
                above = order.getOrNull(index - 1)?.takeIf { index < order.size }?.let { neighbour(id, it) },
                below = order.getOrNull(index + 1)?.let { neighbour(id, it) },
                unusedDirects = unused.filter { it.winner == id || it.loser == id },
                ignored = ignoredGames(id),
                excludedBy = if (id in removed) endingThatRemoved(id) else if (id in excluded) endingOfDeparture(id) else null,
                unplaced = id in unplaced,
            )
        }
    }

    /** W.O. em que foi [id] quem não compareceu. O parceiro de quem faltou, quando se sabe quem foi, não faltou. */
    private fun missed(id: Long, line: Line): Boolean {
        if (line.result >= 0 || (line.ending != MatchEnding.WALKOVER && line.ending != MatchEnding.DOUBLE_WALKOVER)) return false
        val absent = input.encounters[line.game].absent
        return absent.isEmpty() || id in absent
    }

    // ---- Linhas -------------------------------------------------------------------------------

    private fun buildLines(): Map<Long, List<Line>> {
        val result = ids.associateWith { mutableListOf<Line>() }
        input.encounters.forEachIndexed { game, encounter ->
            if (game in input.discarded) return@forEachIndexed
            if (rules.absence == AbsencePolicy.ANNUL_MATCH && encounter.ending.removesLoser) {
                addAbsence(game, encounter, result)
                return@forEachIndexed
            }
            val effective = effective(encounter)
            if (effective == null) {
                if (rules.keepsAnnulledCards && encounter.ending != MatchEnding.CANCELLED) {
                    forEachSide(game, encounter) { id, line -> annulledCards.getOrPut(id) { mutableListOf() } += line }
                }
                return@forEachIndexed
            }
            forEachSide(game, effective) { id, line -> result[id]?.add(line) }
        }
        return result
    }

    private inline fun forEachSide(game: Int, encounter: Encounter, add: (Long, Line) -> Unit) {
        for (side in Side.entries) {
            val line = lineOf(game, encounter, side)
            line.partners.forEach { add(it, line) }
        }
    }

    /** O jogo como a classificação o vê; nulo = não conta. */
    fun effective(encounter: Encounter): Encounter? = when {
        encounter.ending == MatchEnding.CANCELLED -> null
        rules.absence == AbsencePolicy.ANNUL_MATCH -> encounter.takeIf { !it.ending.removesLoser }
        (encounter.sideA + encounter.sideB).any { it in annulled } -> null
        (encounter.sideA + encounter.sideB).any { it in turned } -> reverted(encounter)
        else -> encounter
    }

    /** Quem faltou neste jogo, quando dá para saber. */
    private fun absentIn(encounter: Encounter): Set<Long> = encounter.absent.ifEmpty {
        Side.entries.filter { it != encounter.winner }
            .mapNotNull { (if (it == Side.A) encounter.sideA else encounter.sideB).singleOrNull() }.toSet()
    }

    /** `ANNUL_MATCH`: derrota só para quem faltou. A saída com atestado não custa games. */
    private fun addAbsence(game: Int, encounter: Encounter, result: Map<Long, MutableList<Line>>) {
        val absent = absentIn(encounter)
        val counted = if (encounter.ending == MatchEnding.EXCUSED_WITHDRAWAL) encounter.copy(sheet = null) else encounter
        forEachSide(game, counted) { id, line -> if (id in absent) result[id]?.add(line) }
    }

    /** `REVERT_ALL`: o jogo vira derrota de quem saiu, pelo placar padrão. */
    private fun reverted(encounter: Encounter): Encounter {
        val aOut = encounter.sideA.any { it in turned }
        val bOut = encounter.sideB.any { it in turned }
        val winner = if (aOut && bOut) null else if (aOut) Side.B else Side.A
        val ending = if (winner == null) MatchEnding.DOUBLE_WALKOVER else MatchEnding.WALKOVER
        return encounter.copy(winner = winner, ending = ending)
    }

    private fun ignoredGames(id: Long): List<IgnoredGame> = input.encounters.mapIndexedNotNull { game, encounter ->
        val people = encounter.sideA + encounter.sideB
        when {
            id !in people -> null
            game in input.discarded -> IgnoredGame(game, IgnoredReason.AGAINST_LAST)
            encounter.ending == MatchEnding.CANCELLED -> IgnoredGame(game, IgnoredReason.CANCELLED)
            lines.getValue(id).any { it.game == game } -> null
            rules.absence == AbsencePolicy.ANNUL_MATCH -> IgnoredGame(game, IgnoredReason.ABSENCE, absentIn(encounter))
            else -> IgnoredGame(game, IgnoredReason.PARTICIPANT_OUT, people.filterTo(LinkedHashSet()) { it in removed })
        }
    }

    private fun endingThatRemoved(id: Long): MatchEnding? = input.encounters.firstOrNull { encounter ->
        encounter.ending.removesLoser && if (encounter.absent.isNotEmpty()) id in encounter.absent else
            (id in encounter.sideA && encounter.winner != Side.A) || (id in encounter.sideB && encounter.winner != Side.B)
    }?.ending

    /** Quem saiu por [RankingInput.out]: um W.O. antigo não é o motivo da saída. */
    private fun endingOfDeparture(id: Long): MatchEnding? = input.encounters.map { it.ending to absentIn(it) }
        .firstOrNull { (ending, gone) -> (ending == MatchEnding.DISQUALIFICATION || ending == MatchEnding.EXCUSED_WITHDRAWAL) && id in gone }?.first

    private fun lineOf(game: Int, encounter: Encounter, side: Side): Line {
        val won = encounter.winner == side
        val bothOut = encounter.ending == MatchEnding.DOUBLE_WALKOVER
        val result = if (won) 1 else if (encounter.winner != null || bothOut) -1 else 0
        val assigned = usesWalkoverSheet(encounter)
        val full = if (assigned) walkoverSheetFor(encounter, side) else encounter.sheet?.from(side)
        val whole = full?.totals(rules.superTieBreakUnits, rules.superTieBreakSets) ?: SheetTotals.ZERO
        val made = encounter.partial?.from(side)
            ?.takeIf { won && rules.retirementKeepsWinnerUnits && encounter.ending == MatchEnding.RETIREMENT }
        val totals = made?.totals()?.let { whole.copy(unitsWon = it.unitsWon, unitsLost = it.unitsLost) } ?: whole
        return Line(
            game = game,
            partners = if (side == Side.A) encounter.sideA else encounter.sideB,
            opponents = if (side == Side.A) encounter.sideB else encounter.sideA,
            result = result,
            points = pointsFor(encounter, result, totals, full),
            possible = if (rules.points.unitsAsPoints) Ratio.of(totals.unitsWon + totals.unitsLost) else rules.points.win,
            totals = totals,
            cards = if (side == Side.A) encounter.cardsA else encounter.cardsB,
            rubbersWon = if (side == Side.A) encounter.rubbersA else encounter.rubbersB,
            rubbersLost = if (side == Side.A) encounter.rubbersB else encounter.rubbersA,
            sheet = made ?: full,
            ending = encounter.ending,
            assigned = assigned,
        )
    }

    private fun usesWalkoverSheet(encounter: Encounter): Boolean = when (encounter.ending) {
        MatchEnding.WALKOVER, MatchEnding.DOUBLE_WALKOVER -> true
        else -> revised && encounter.ending.removesLoser && rules.walkoverSheet != null && rules.absence != AbsencePolicy.ANNUL_MATCH
    }

    private fun walkoverSheetFor(encounter: Encounter, side: Side): ScoreSheet? {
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
        val tight = sheet != null && sheet.totals().let { it.setsWon + it.setsLost > 1 && kotlin.math.abs(it.setsWon - it.setsLost) == 1 }
        val goals = sheet as? ScoreSheet.Goals
        val penalties = goals?.penaltiesA != null
        val extraTime = !penalties && goals?.extraA != null
        return when {
            result > 0 && penalties -> table.penaltyWin ?: table.win
            result > 0 && extraTime -> table.extraTimeWin ?: table.win
            result > 0 && tight -> table.tightWin ?: table.win
            result > 0 -> table.win
            result == 0 -> table.draw
            encounter.ending == MatchEnding.DOUBLE_WALKOVER -> table.bothAbsent
            encounter.ending.removesLoser -> table.absence
            encounter.ending == MatchEnding.RETIREMENT -> table.unfinished ?: table.loss
            penalties -> table.penaltyLoss ?: table.loss
            extraTime -> table.extraTimeLoss ?: table.loss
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
        val equal = mutableListOf<EqualCriterion>()
        val skipped = mutableListOf<SkippedCriterion>()
        var equalAmong = false

        fun tryCriterion(index: Int, criterion: Criterion): List<Long>? {
            val scope = if (criterion.metric == Metric.HEAD_TO_HEAD) Scope.AMONG_TIED else criterion.scope
            val measure = measure(criterion, block, above)
            if (measure.skip != null) {
                skipped += SkippedCriterion(criterion.metric, scope, measure.skip, index)
                return null
            }
            val averaged = measure.averageReason != null
            val tallies = measure.parcels.mapValues { tally(it.value) }
            if (!measure.separates) {
                if (scope == Scope.AMONG_TIED) equalAmong = true
                if (!alreadySaid(criterion.metric, scope, block, measure.values, tallies)) equal += EqualCriterion(criterion.metric, scope, measure.values.values.first(), averaged, index, tallies)
                return null
            }
            val groups = block.groupBy { measure.values.getValue(it) }.entries
                .sortedWith { x, y -> if (criterion.metric.lowerIsBetter) x.key.compareTo(y.key) else y.key.compareTo(x.key) }
                .map { it.value }
            val step = TieStep(
                criterion.metric, scope, measure.values, averaged, opening = index == 0, groups = groups, parcels = measure.parcels,
                equal = equal.distinctBy { it.copy(index = 0) }, skipped = skipped.distinctBy { it.copy(index = 0) },
                directBy = measure.directBy, partnerGames = measure.partnerGames,
                manual = criterion.metric == Metric.DRAW && block.any { it in input.manualOrder },
                averageReason = measure.averageReason, index = index, tallies = tallies,
            )
            block.forEach { steps.getOrPut(it) { mutableListOf() } += Recorded(step, index, equalAmong) }
            // Recomeçar do zero só faz sentido depois do critério que abre a tabela.
            val restarts = criterion.restarts ?: (rules.afterSplit == AfterSplit.RESTART)
            val next = if (restarts && index > 0) 1 else index + 1
            val ordered = mutableListOf<Long>()
            for (group in groups) ordered += resolve(group, next, ordered.lastOrNull() ?: above)
            return ordered
        }

        if (start > 1 && rules.directComesFirst) tryCriterion(1, rules.criteria[1])?.let { return it }
        for (index in start until rules.criteria.size) tryCriterion(index, rules.criteria[index])?.let { return it }
        return checkNotNull(tryCriterion(rules.criteria.size, Criterion(Metric.DRAW)))
    }

    /** O critério já apareceu no caminho deste bloco, separando alguém ou não, e entre os que sobraram dá a mesma conta. */
    private fun alreadySaid(metric: Metric, scope: Scope, block: List<Long>, values: Map<Long, Ratio>, tallies: Map<Long, Tally>): Boolean =
        steps[block.first()].orEmpty().any { (step) ->
            (step.metric == metric && step.scope == scope && block.all { step.values[it] == values[it] && step.tallies[it] == tallies[it] }) ||
                step.equal.any { said ->
                    said.metric == metric && said.scope == scope && block.all { said.value == values[it] && said.tallies[it] == tallies[it] }
                }
        }

    private fun measure(criterion: Criterion, block: List<Long>, above: Long?): Measure {
        val metric = criterion.metric
        val size = block.size
        return when {
            metric == Metric.HEAD_TO_HEAD -> headToHead(block)
            criterion.onlyForTwo && size > 2 -> Measure(emptyMap(), skip = SkipReason.ONLY_FOR_TWO)
            criterion.tiedCount?.contains(size) == false -> Measure(emptyMap(), skip = SkipReason.OTHER_TIE_SIZE)
            metric == Metric.EXTERNAL_RANK && block.none { it in input.externalRank } -> Measure(emptyMap(), skip = SkipReason.NO_RANKING)
            metric == Metric.EXTERNAL_RANK -> Measure(block.associateWith { Ratio.of(input.externalRank[it] ?: Int.MAX_VALUE) })
            metric == Metric.DRAW -> Measure(block.associateWith { Ratio.of(drawOrder.getValue(it)) })
            else -> {
                val tied = block.toSet()
                val reason = averageReason ?: if (criterion.scope == Scope.AMONG_TIED) cancelledAmong(tied) else null
                val parcels = block.associateWith { id ->
                    if (criterion.scope == Scope.AMONG_TIED) {
                        parcels(metric, id, linesAgainst(id, tied), reason != null, above)
                    } else {
                        parcels(metric, id, if (metric in CARDS) cardLines(id) else lines.getValue(id), averages, above) + extras(metric, id)
                    }
                }
                Measure(parcels.mapValues { total(metric, it.value) }, parcels, averageReason = reason.takeIf { metric in averagedMetrics })
            }
        }
    }

    /** No grupo todos jogaram o mesmo, mas ENTRE os empatados um cancelamento deixou alguém com jogos a menos. */
    private fun cancelledAmong(tied: Set<Long>): AverageReason? = AverageReason.CANCELLED_GAME.takeIf {
        rules.averageWhenCancelled && tied.map { linesAgainst(it, tied).size }.toSet().size > 1 && input.encounters.any { encounter ->
            encounter.ending == MatchEnding.CANCELLED && encounter.sideA.any { it in tied } && encounter.sideB.any { it in tied }
        }
    }

    private fun linesAgainst(id: Long, others: Set<Long>): List<Line> = lines.getValue(id).filter { it.faces(id, others) }

    private fun cardLines(id: Long): List<Line> = lines.getValue(id) + annulledCards[id].orEmpty()

    /** Os jogos que formam o número. Todo valor do motor sai daqui: a explicação não tem como divergir da conta. */
    private fun parcels(metric: Metric, id: Long, source: List<Line>, averaged: Boolean, above: Long?): List<Parcel> {
        val perGame = if (averaged && metric in averagedMetrics) Ratio.ONE else null

        fun sets(value: (Int, Int) -> Int, base: ((Int, Int) -> Int)? = null) = source.map { line ->
            val (won, lost) = line.totals
            line.parcel(Ratio.of(value(won, lost)), base?.let { Ratio.of(it(won, lost)) } ?: perGame, won, lost)
        }

        fun units(from: List<Line> = source, value: (Int, Int) -> Int, base: ((Int, Int) -> Int)? = null) =
            from.filter { !averaged || rules.walkoverInAverage || !it.assigned || it.result < 0 }.map { line ->
                val won = line.totals.unitsWon
                val lost = line.totals.unitsLost
                line.parcel(Ratio.of(value(won, lost)), base?.let { Ratio.of(it(won, lost)) } ?: perGame, won, lost)
            }

        fun rubbers(value: (Int, Int) -> Int, base: ((Int, Int) -> Int)? = null) = source.map { line ->
            val won = line.rubbersWon
            val lost = line.rubbersLost
            line.parcel(Ratio.of(value(won, lost)), base?.let { Ratio.of(it(won, lost)) } ?: perGame, won, lost)
        }

        fun each(value: (Line) -> Ratio) = source.map { it.parcel(value(it), perGame) }

        return when (metric) {
            Metric.POINTS -> each { it.points }
            Metric.POINTS_PERCENTAGE -> source.map { it.parcel(it.points, it.possible) }
            Metric.WINS -> each { if (it.result > 0) Ratio.ONE else if (it.result == 0 && rules.drawAsHalfWin) Ratio.HALF else Ratio.ZERO }
            Metric.SET_DIFFERENCE -> sets({ won, lost -> won - lost })
            Metric.SETS_WON -> sets({ won, _ -> won })
            Metric.SET_RATIO -> sets({ won, _ -> won }, { won, lost -> won + lost })
            Metric.SET_RATIO_BY_LOST -> sets({ won, _ -> won }, { _, lost -> lost })
            Metric.UNIT_DIFFERENCE -> units(value = { won, lost -> won - lost })
            Metric.UNITS_FOR -> units(value = { won, _ -> minOf(won, rules.unitsForCap ?: won) })
            Metric.UNITS_AGAINST -> units(value = { _, lost -> lost })
            Metric.UNIT_RATIO -> units(value = { won, _ -> won }, base = { won, lost -> won + lost })
            Metric.UNIT_RATIO_BY_LOST -> units(value = { won, _ -> won }, base = { _, lost -> lost })
            Metric.UNIT_RATIO_SUM -> source.map { line ->
                val won = line.totals.unitsWon
                val lost = line.totals.unitsLost
                line.parcel(Ratio.of(won.toLong(), (won + lost).toLong()), perGame, won, lost)
            }
            Metric.RUBBER_DIFFERENCE -> rubbers({ won, lost -> won - lost })
            Metric.RUBBER_RATIO -> rubbers({ won, _ -> won }, { won, lost -> won + lost })
            Metric.RUBBERS_WON -> rubbers({ won, _ -> won })
            Metric.RED_CARDS -> each { Ratio.of(it.cards.sentOff) }
            Metric.YELLOW_CARDS -> each { Ratio.of(it.cards.cautions) }
            Metric.CARD_POINTS -> each {
                Ratio.of(
                    it.cards.red * rules.redWeight + it.cards.yellow * rules.yellowWeight +
                        it.cards.secondYellow * rules.secondYellowWeight + it.cards.yellowThenRed * rules.yellowThenRedWeight,
                )
            }
            Metric.DIFFERENCE_AGAINST_NEXT_ABOVE ->
                units(if (above == null) emptyList() else linesAgainst(id, setOf(above)), { won, lost -> won - lost })
            Metric.BUCHHOLZ -> each { strengthOf(id, it) }
            Metric.BUCHHOLZ_CUT1 -> each { strengthOf(id, it) }.let { all ->
                val worst = all.indices.minByOrNull { all[it].value }
                all.mapIndexed { index, parcel -> if (index == worst) parcel.copy(counted = false) else parcel }
            }
            Metric.BUCHHOLZ_DIFFERENCE -> each { line -> Ratio.of(line.opponents.sumOf { o -> overall[o]?.let { it.wins - it.losses } ?: 0 }) }
            Metric.SONNEBORN_BERGER -> each {
                if (it.result > 0) strengthOf(id, it) else if (it.result == 0) strengthOf(id, it) / 2 else Ratio.ZERO
            }
            Metric.KOYA -> {
                val strong = ids.filterTo(HashSet()) { fullPoints.getValue(it) * Ratio.of(2) >= overall.getValue(it).possible }
                source.filter { it.faces(id, strong) }.map { it.parcel(it.points) }
            }
            Metric.HEAD_TO_HEAD, Metric.EXTERNAL_RANK, Metric.DRAW -> emptyList()
        }
    }

    /** O que entra nos pontos sem ser jogo. */
    private fun extras(metric: Metric, id: Long): List<Parcel> {
        if (metric != Metric.POINTS && metric != Metric.POINTS_PERCENTAGE) return emptyList()
        val divided = averages || metric == Metric.POINTS_PERCENTAGE
        val adjustment = Ratio.of(input.pointsAdjustment[id] ?: 0)
        val rests = input.rests[id] ?: 0
        return buildList {
            if (adjustment != Ratio.ZERO) add(Parcel(null, adjustment, Ratio.ZERO.takeIf { divided }, kind = ParcelKind.ADJUSTMENT))
            // A folga compensada soma pontos; então também entra no divisor.
            if (rules.restCompensation != RestCompensation.NONE && rests > 0) {
                val base = if (metric == Metric.POINTS) Ratio.of(rests) else Ratio.ZERO
                add(Parcel(null, compensation(id), base.takeIf { divided }, kind = ParcelKind.REST))
            }
        }
    }

    private fun tally(parcels: List<Parcel>): Tally {
        val counted = parcels.filter { it.counted }
        return Tally(
            sum = counted.fold(Ratio.ZERO) { acc, parcel -> acc + parcel.value },
            games = counted.count { it.kind == ParcelKind.GAME },
            divisor = counted.mapNotNull { it.base }.reduceOrNull { acc, base -> acc + base },
        )
    }

    private fun total(metric: Metric, parcels: List<Parcel>): Ratio {
        val counted = parcels.filter { it.counted }
        val sum = counted.fold(Ratio.ZERO) { acc, parcel -> acc + parcel.value }
        val base = counted.fold(Ratio.ZERO) { acc, parcel -> acc + (parcel.base ?: Ratio.ZERO) }
        // Vale também para quem ainda não jogou. No "zero vale 1" da CBT Kids a razão existe: 0 ÷ 1.
        val undefined = sum == Ratio.ZERO && base == Ratio.ZERO && !(metric in BY_LOST && rules.zeroAsOne)
        if (revised && metric in RATIOS && undefined) return Ratio.NONE
        if (counted.all { it.base == null }) return sum
        return when {
            metric in averagedMetrics && counted.none { it.kind == ParcelKind.GAME } -> Ratio.ZERO
            base != Ratio.ZERO -> sum / base
            metric !in BY_LOST -> Ratio.ZERO
            rules.zeroAsOne -> sum
            sum != Ratio.ZERO -> Ratio.of(sum.num, 0)
            else -> Ratio.ZERO
        }
    }

    /** Pontos dos adversários daquele jogo. Folga: adversário que empatou todas; na edição revista, FIDE C.07, 16.4. */
    private fun strengthOf(id: Long, line: Line): Ratio {
        if (line.opponents.isNotEmpty()) return line.opponents.fold(Ratio.ZERO) { acc, o -> acc + (fullPoints[o] ?: Ratio.ZERO) }
        val ceiling = rules.points.draw * Ratio.of(rounds)
        return if (revised) minOf(ceiling, fullPoints.getValue(id)) else ceiling
    }

    /**
     * Os jogos do confronto entre os dois, vistos por cada um. Anulado para um deles (falta no rodízio) não é confronto
     * direto: a conta e a explicação dos dois lados citam os mesmos jogos.
     */
    private fun directGames(pair: List<Long>): Map<Long, List<Line>> {
        val tied = pair.toSet()
        val own = pair.associateWith { linesAgainst(it, tied) }
        if (!revised) return own
        val common = own.values.map { lines -> lines.mapTo(HashSet()) { it.game } }.reduce { x, y -> x.apply { retainAll(y) } }
        return own.mapValues { (_, lines) -> lines.filter { it.game in common } }
    }

    /** Vitórias nos jogos entre os dois; persistindo, saldo de sets e depois de games ([RankingRules.directByWinsOnly] para antes). */
    private fun headToHead(block: List<Long>): Measure {
        if (block.size != 2) return Measure(emptyMap(), skip = SkipReason.ONLY_FOR_TWO)
        val games = directGames(block)
        val partners = lines.getValue(block[0]).filter { block[1] in it.partners }.map { it.game }
        if (games.values.all { it.isEmpty() }) return Measure(emptyMap(), partnerGames = partners, skip = SkipReason.NOT_PLAYED)
        for (metric in if (rules.directByWinsOnly) DIRECT_MEASURES.take(1) else DIRECT_MEASURES) {
            val parcels = games.mapValues { (id, own) ->
                if (metric == Metric.WINS) own.map { it.parcel(if (it.result > 0) Ratio.ONE else Ratio.ZERO) }
                else parcels(metric, id, own, averaged = false, above = null)
            }
            val measure = Measure(parcels.mapValues { total(metric, it.value) }, parcels, metric, partners)
            if (measure.separates) return measure
        }
        return Measure(block.associateWith { Ratio.ZERO }, partnerGames = partners)
    }

    // ---- Explicação ---------------------------------------------------------------------------

    /** Posição, em `steps[id]`, do passo que separou os dois. */
    private fun splitOf(id: Long, other: Long): Int =
        steps.getValue(id).indexOfFirst { it.step.values[other].let { value -> value != null && value != it.step.values[id] } }

    private fun neighbour(id: Long, other: Long): Neighbour {
        val index = splitOf(id, other)
        val step = steps.getValue(id)[index].step
        val direct = headToHead(listOf(id, other))
        return Neighbour(
            other, index, step.metric, step.scope, step.values.getValue(id), step.values.getValue(other), step.perMatch, step.opening,
            games = directGames(listOf(id, other)).getValue(id).map { it.parcel(if (it.result > 0) Ratio.ONE else Ratio.ZERO) },
            directWinner = direct.directBy?.let { direct.values.maxByOrNull { (_, value) -> value }?.key },
        )
    }

    private fun unusedDirects(order: List<Long>): List<UnusedDirect> = buildList {
        val place = order.withIndex().associate { it.value to it.index }
        val games = order.associateWith { id -> lines.getValue(id).flatMapTo(LinkedHashSet()) { it.opponents } }
        val inRule = rules.criteria.indexOfFirst {
            it.metric == Metric.HEAD_TO_HEAD || (it.scope == Scope.AMONG_TIED && (it.metric == Metric.POINTS || it.metric == Metric.WINS))
        }
        for (loser in order) for (winner in games.getValue(loser)) {
            // `winner` aqui é quem venceu o confronto e ficou abaixo.
            if ((place[winner] ?: continue) <= place.getValue(loser)) continue
            val split = steps.getValue(loser)[splitOf(loser, winner)]
            if (split.step.opening || split.step.metric == Metric.HEAD_TO_HEAD) continue
            val direct = headToHead(listOf(winner, loser))
            val by = direct.directBy ?: continue
            if (direct.values.getValue(winner) < direct.values.getValue(loser)) continue
            val reason = when {
                inRule < 0 -> UnusedDirectReason.NOT_IN_RULE
                split.step.values.size > 2 -> UnusedDirectReason.MORE_THAN_TWO_TIED
                split.index < inRule -> UnusedDirectReason.LATER_IN_RULE
                else -> UnusedDirectReason.NOT_REVISITED
            }
            add(UnusedDirect(winner, loser, direct.parcels.getValue(winner), by, reason, split.step.metric, equalAmong(winner, loser)))
        }
    }

    /**
     * O último conjunto de empatados cujos jogos entre si a regra olhou sem separar estes dois. Vazio quando foram esses
     * mesmos jogos que os separaram: aí eles não terminaram iguais.
     */
    private fun equalAmong(id: Long, other: Long): Set<Long> {
        val split = splitOf(id, other)
        val path = steps.getValue(id).take(split + 1)
        if (path.last().step.scope == Scope.AMONG_TIED) return emptySet()
        return path.withIndex().lastOrNull { (index, recorded) ->
            recorded.equalAmong || (index < split && recorded.step.scope == Scope.AMONG_TIED && recorded.step.metric != Metric.HEAD_TO_HEAD)
        }?.value?.step?.tied.orEmpty()
    }

    private companion object {
        val AVERAGED = setOf(
            Metric.POINTS, Metric.WINS, Metric.SET_DIFFERENCE, Metric.SETS_WON, Metric.UNIT_DIFFERENCE,
            Metric.UNITS_FOR, Metric.UNITS_AGAINST,
        )

        /** Também se somam jogo a jogo; a 1ª geração não os dividia. */
        val ALSO_AVERAGED = setOf(
            Metric.RUBBER_DIFFERENCE, Metric.RUBBERS_WON, Metric.UNIT_RATIO_SUM, Metric.RED_CARDS, Metric.YELLOW_CARDS, Metric.CARD_POINTS,
        )
        val BY_LOST = setOf(Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST)
        val RATIOS = BY_LOST + setOf(Metric.SET_RATIO, Metric.UNIT_RATIO, Metric.RUBBER_RATIO)
        val CARDS = setOf(Metric.RED_CARDS, Metric.YELLOW_CARDS, Metric.CARD_POINTS)
        val DIRECT_MEASURES = listOf(Metric.WINS, Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE)

        /** Espalha identificadores vizinhos (1, 2, 3…) antes do sorteio. */
        const val DRAW_SPREAD = -0x61c8864680b583ebL
    }
}
