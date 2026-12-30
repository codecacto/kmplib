package br.com.codecacto.kmplib.tournament.engine

/** Até onde o atleta chegou. */
enum class Finish { CHAMPION, FINALIST, THIRD, FOURTH, QUARTERFINAL, ROUND_OF_16, ROUND_OF_32, GROUP_STAGE }

/**
 * Pontos por colocação. [groupStage] é de quem não entrou na chave, tenha vencido no grupo ou não.
 * [CircuitRanking.points] não o deixa passar do primeiro eliminado da chave.
 */
data class CircuitPoints(
    val champion: Int,
    val finalist: Int,
    val third: Int,
    val fourth: Int,
    val quarterfinal: Int,
    val roundOf16: Int,
    val roundOf32: Int,
    val groupStage: Int = 1,
) {
    fun of(finish: Finish): Int = when (finish) {
        Finish.CHAMPION -> champion
        Finish.FINALIST -> finalist
        Finish.THIRD -> third
        Finish.FOURTH -> fourth
        Finish.QUARTERFINAL -> quarterfinal
        Finish.ROUND_OF_16 -> roundOf16
        Finish.ROUND_OF_32 -> roundOf32
        Finish.GROUP_STAGE -> groupStage
    }

    /** Peso do evento, em centésimos (150 = uma vez e meia), arredondado para baixo. */
    fun weighted(percent: Int): CircuitPoints {
        require(percent >= 0) { "percent must not be negative" }
        fun w(points: Int) = (points.toLong() * percent / 100).saturated()
        return CircuitPoints(
            w(champion), w(finalist), w(third), w(fourth), w(quarterfinal), w(roundOf16), w(roundOf32), w(groupStage),
        )
    }

    companion object {
        /** FCT 400: boa curva padrão. FCT-BT 2026. */
        val FCT_400 = CircuitPoints(400, 240, 144, 144, 72, 36, 18, 5)

        /** ITF Beach Tennis 1000, 2026. */
        val ITF_1000 = CircuitPoints(1000, 720, 576, 432, 216, 108, 54, 54)

        /** CBT-BT G1, 2026. */
        val CBT_G1 = CircuitPoints(130, 100, 70, 70, 45, 30, 15, 1)
    }
}

/**
 * Resultado de um ATLETA num evento. Os pontos são dele, não da dupla: trocar de parceiro não perde nada.
 *
 * @property day dia em que o resultado passa a contar, em dias corridos (epoch day, por exemplo). É o da JANELA.
 * @property orderDay dia da etapa no calendário, que diz qual veio depois. Pode ser futuro: a categoria que encerra
 *   antes do último dia já conta ([day] = hoje) e mantém o seu lugar na ORDEM. O mesmo em todos os resultados do evento.
 */
data class CircuitResult(
    val athleteId: Long,
    val eventId: Long,
    val day: Int,
    val points: Int,
    val finish: Finish,
    val orderDay: Int = day,
)

sealed interface CircuitWindow {
    /** O resultado vence depois de 52 semanas. */
    data object Rolling52Weeks : CircuitWindow

    data class Season(val firstDay: Int, val lastDay: Int) : CircuitWindow

    /** Os últimos [count] eventos do CIRCUITO pelo [CircuitResult.orderDay], tenha o atleta jogado ou não. */
    data class LastEvents(val count: Int) : CircuitWindow {
        init {
            require(count >= 0) { "count must not be negative" }
        }
    }
}

enum class CircuitCriterion {
    /** Soma das melhores etapas. */
    POINTS,
    TITLES,
    POINTS_WITHOUT_DISCARD,

    /**
     * Colocação na última etapa da janela: 8 = campeão, 7 = finalista… 1 = grupo, 0 = não jogou. Eventos no mesmo
     * [CircuitResult.orderDay] contam juntos: vale a melhor colocação do atleta entre eles.
     */
    LAST_EVENT,

    /** Sorteio da semente ou ordem do organizador; menor é melhor. */
    DRAW,
}

/**
 * Um critério que separou alguém. [values] = o de todos os que estavam empatados; [groups] = como ficaram.
 *
 * @property events só em [CircuitCriterion.LAST_EVENT]: o evento que deu o valor de cada atleta. Quem não jogou não está aqui.
 */
data class CircuitStep(
    val criterion: CircuitCriterion,
    val values: Map<Long, Int>,
    val groups: List<List<Long>>,
    val manual: Boolean = false,
    val events: Map<Long, Long> = emptyMap(),
)

/**
 * @property counted resultados que entraram na soma, do maior para o menor.
 * @property discarded os que ficaram fora dela.
 * @property explanation só em [CircuitRanking.rank]; o último passo é o que decidiu a posição.
 */
data class CircuitRow(
    val position: Int,
    val athleteId: Long,
    val points: Int,
    val titles: Int,
    val totalWithoutDiscard: Int,
    val counted: List<CircuitResult>,
    val discarded: List<CircuitResult> = emptyList(),
    val explanation: List<CircuitStep> = emptyList(),
)

/**
 * Ranking de circuito, sempre recalculado dos resultados para uma data. Nunca some num campo. Os cabeças
 * de chave usam a FOTO do ranking na data de corte, gravada no torneio.
 */
object CircuitRanking {

    /**
     * @param best quantos resultados contam; nulo = todos.
     * @return empate em pontos: mais títulos, soma sem descarte, melhor resultado mais recente. Quem
     *   continua igual divide a posição.
     */
    fun compute(results: List<CircuitResult>, window: CircuitWindow, referenceDay: Int, best: Int? = null): List<CircuitRow> {
        val rows = summarize(results, window, referenceDay, best).second
        val order = compareByDescending<CircuitRow> { it.points }.thenByDescending { it.titles }
            .thenByDescending { it.totalWithoutDiscard }.thenByDescending { it.counted.first().orderDay }
        val sorted = rows.sortedWith(order.thenBy { it.athleteId })
        return sorted.map { row -> row.copy(position = sorted.indexOfFirst { order.compare(it, row) == 0 } + 1) }
    }

    /**
     * Classificação do circuito sem posição dividida e com a explicação de cada uma. Padrão: soma das melhores etapas,
     * títulos, soma sem descarte, colocação na última etapa, sorteio (CBV vôlei de praia 2026; a última etapa é a
     * nossa leitura do ranking de entrada). Quem faltou a uma etapa tem zero nela, e ela pode ser a descartada.
     *
     * @param best quantas etapas contam; com N etapas e 1 descarte, N - 1.
     * @param seed semente do sorteio; grave junto do circuito.
     */
    fun rank(
        results: List<CircuitResult>,
        window: CircuitWindow,
        referenceDay: Int,
        best: Int? = null,
        tieBreakers: List<CircuitCriterion> = listOf(
            CircuitCriterion.TITLES, CircuitCriterion.POINTS_WITHOUT_DISCARD, CircuitCriterion.LAST_EVENT,
        ),
        seed: Long = 0,
        manualOrder: List<Long> = emptyList(),
    ): List<CircuitRow> {
        val (valid, rows) = summarize(results, window, referenceDay, best)
        val lastDay = valid.maxOfOrNull { it.orderDay }
        val lastResults = valid.filter { it.orderDay == lastDay }.groupBy { it.athleteId }
            .mapValues { (_, own) -> own.minWith(compareBy({ it.finish.ordinal }, { it.eventId })) }
        val byId = rows.associateBy { it.athleteId }
        val drawn = byId.keys.sortedWith(compareBy({ SeededRandom(seed xor (it * -0x61c8864680b583ebL)).nextLong() }, { it }))
        val manual = manualOrder.filter { it in byId }
        val drawOrder = (manual + (drawn - manual.toSet())).withIndex().associate { it.value to it.index + 1 }
        val criteria = (listOf(CircuitCriterion.POINTS) + tieBreakers + CircuitCriterion.DRAW).distinct()
        val steps = byId.keys.associateWith { mutableListOf<CircuitStep>() }

        fun value(criterion: CircuitCriterion, id: Long): Int = when (criterion) {
            CircuitCriterion.POINTS -> byId.getValue(id).points
            CircuitCriterion.TITLES -> byId.getValue(id).titles
            CircuitCriterion.POINTS_WITHOUT_DISCARD -> byId.getValue(id).totalWithoutDiscard
            CircuitCriterion.LAST_EVENT -> lastResults[id]?.let { Finish.entries.size - it.finish.ordinal } ?: 0
            CircuitCriterion.DRAW -> drawOrder.getValue(id)
        }

        fun resolve(block: List<Long>, start: Int): List<Long> {
            if (block.size < 2) return block
            for (index in start until criteria.size) {
                val criterion = criteria[index]
                val values = block.associateWith { value(criterion, it) }
                val groups = block.groupBy { values.getValue(it) }.entries
                    .sortedByDescending { if (criterion == CircuitCriterion.DRAW) -it.key else it.key }.map { it.value }
                if (groups.size < 2) continue
                val step = CircuitStep(
                    criterion, values, groups,
                    manual = criterion == CircuitCriterion.DRAW && block.any { it in manual },
                    events = if (criterion != CircuitCriterion.LAST_EVENT) emptyMap() else lastResults.filterKeys { it in block }.mapValues { it.value.eventId },
                )
                block.forEach { steps.getValue(it) += step }
                return groups.flatMap { resolve(it, index + 1) }
            }
            return block
        }
        return resolve(byId.keys.toList(), 0).mapIndexed { index, id ->
            byId.getValue(id).copy(position = index + 1, explanation = steps.getValue(id))
        }
    }

    private fun summarize(
        results: List<CircuitResult>,
        window: CircuitWindow,
        referenceDay: Int,
        best: Int?,
    ): Pair<List<CircuitResult>, List<CircuitRow>> {
        require(best == null || best > 0) { "best must be positive" }
        require(results.map { it.athleteId to it.eventId }.toSet().size == results.size) { "one result per athlete and event" }
        val past = results.filter { it.day <= referenceDay }
        val valid = when (window) {
            CircuitWindow.Rolling52Weeks -> past.filter { referenceDay.toLong() - it.day <= 52 * 7 }
            is CircuitWindow.Season -> past.filter { it.day in window.firstDay..window.lastDay }
            is CircuitWindow.LastEvents -> {
                val events = past.map { it.eventId to it.orderDay }.distinct()
                    .sortedWith(compareByDescending<Pair<Long, Int>> { it.second }.thenByDescending { it.first })
                    .take(window.count).map { it.first }.toSet()
                past.filter { it.eventId in events }
            }
        }
        val rows = valid.groupBy { it.athleteId }.map { (athlete, own) ->
            val sorted = own.sortedWith(compareByDescending<CircuitResult> { it.points }.thenByDescending { it.orderDay })
            val counted = sorted.take(best ?: sorted.size)
            CircuitRow(
                0, athlete, counted.sumOf { it.points }, own.count { it.finish == Finish.CHAMPION }, own.sumOf { it.points },
                counted, sorted.drop(counted.size),
            )
        }
        return valid to rows
    }

    /**
     * Força da dupla para os cabeças de chave: soma dos dois; sem ranking vale zero.
     * Recebe a foto gravada no torneio.
     */
    fun pairStrength(points: Map<Long, Int>, athletes: Collection<Long>): Int = athletes.sumOf { points[it] ?: 0 }

    /**
     * Até onde cada inscrito chegou, a partir da chave resolvida.
     *
     * Vale a FASE, não a colocação: o semifinalista que sobe a 2º porque a outra semifinal teve ausência dupla
     * continua semifinalista aqui. Semifinalistas sem disputa de 3º ficam com [Finish.FOURTH]. Regras (ITF): quem recebeu bye ou venceu por W.O. e perdeu o primeiro jogo que DISPUTOU fica com a
     * fase anterior. Quem perdeu por W.O. ou foi desclassificado não pontua e não aparece.
     */
    fun finishes(plan: CompetitionPlan, resolution: Resolution): Map<Long, Finish> {
        val result = if (plan.brackets.isEmpty()) singleGroup(resolution) else fromBracket(plan, resolution)
        return result - punished(resolution)
    }

    /**
     * Pontos de cada inscrito no evento, sem quem faltou ou foi desclassificado. Quem parou nos grupos leva
     * [CircuitPoints.groupStage], limitado aos pontos do primeiro eliminado da chave.
     */
    fun points(plan: CompetitionPlan, resolution: Resolution, table: CircuitPoints): Map<Long, Int> {
        val finishes = finishes(plan, resolution)
        val ceiling = finishes.values.filter { it != Finish.GROUP_STAGE }.minOfOrNull(table::of) ?: table.groupStage
        return finishes.mapValues { (_, finish) -> if (finish == Finish.GROUP_STAGE) minOf(table.groupStage, ceiling) else table.of(finish) }
    }

    private fun punished(resolution: Resolution): Set<Long> {
        val endings = setOf(MatchEnding.WALKOVER, MatchEnding.DOUBLE_WALKOVER, MatchEnding.DISQUALIFICATION)
        return resolution.matches.filter { it.report?.ending in endings }
            .flatMap { match -> listOfNotNull(match.home.participantId, match.away.participantId) - listOfNotNull(match.winner).toSet() }
            .toSet()
    }

    /** 1º campeão, 2º final, 3º e 4º semifinal, 5º em diante quartas (FCT-BT 2026, art. 39). */
    private fun singleGroup(resolution: Resolution): Map<Long, Finish> =
        resolution.groups.filter { it.complete }.flatMap { group ->
            group.rows.filter { !it.excluded }.mapIndexed { index, row -> row.participantId to byPosition(minOf(index + 1, 8)) }
        }.toMap()

    private fun fromBracket(plan: CompetitionPlan, resolution: Resolution): Map<Long, Finish> {
        val played = resolution.matches.filter { it.state == MatchState.DONE && it.report?.ending?.removesLoser == false }
        val winners = played.mapNotNull { it.winner }.toSet()
        val advanced = resolution.matches.filter { it.match.stage != PlanStage.GROUP }.mapNotNull { it.winner }.toSet()
        val result = HashMap<Long, Finish>()
        for (placement in resolution.placements()) for (id in placement.participants) {
            val finish = byPosition(resolution.phaseEnds.getValue(id))
            result[id] = if (id in advanced && id !in winners && placement.from > 1) phaseBefore(finish) else finish
        }
        // Quem não entrou na chave principal, a prata inclusive. Quem ainda joga nela não aparece.
        val inBracket = resolution.matches.filter { it.match.bracket == 0 && it.match.stage != PlanStage.GROUP }
            .flatMapTo(HashSet()) { listOfNotNull(it.home.participantId, it.away.participantId) }
        for (row in resolution.groups.filter { it.complete }.flatMap { it.rows }) {
            if (!row.excluded && row.participantId !in result && row.participantId !in inBracket) result[row.participantId] = Finish.GROUP_STAGE
        }
        return result
    }

    private fun phaseBefore(finish: Finish): Finish = when (finish) {
        Finish.CHAMPION, Finish.FINALIST -> Finish.FOURTH
        Finish.THIRD, Finish.FOURTH -> Finish.QUARTERFINAL
        Finish.QUARTERFINAL -> Finish.ROUND_OF_16
        else -> Finish.ROUND_OF_32
    }

    private fun byPosition(position: Int): Finish = when (position) {
        1 -> Finish.CHAMPION
        2 -> Finish.FINALIST
        3 -> Finish.THIRD
        4 -> Finish.FOURTH
        in 5..8 -> Finish.QUARTERFINAL
        in 9..16 -> Finish.ROUND_OF_16
        else -> Finish.ROUND_OF_32
    }
}
