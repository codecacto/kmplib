package br.com.codecacto.kmplib.tournament.engine

/** Até onde o atleta chegou. */
enum class Finish { CHAMPION, FINALIST, THIRD, FOURTH, QUARTERFINAL, ROUND_OF_16, ROUND_OF_32, GROUP_STAGE }

/**
 * Pontos por colocação. [groupStage] é de quem parou no grupo sem vencer; quem venceu um jogo leva a
 * fase imediatamente abaixo da primeira eliminatória do evento.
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
 * @property day data do evento em dias corridos (epoch day, por exemplo).
 */
data class CircuitResult(val athleteId: Long, val eventId: Long, val day: Int, val points: Int, val finish: Finish)

sealed interface CircuitWindow {
    /** O resultado vence depois de 52 semanas. */
    data object Rolling52Weeks : CircuitWindow

    data class Season(val firstDay: Int, val lastDay: Int) : CircuitWindow

    /** Os últimos [count] eventos do CIRCUITO, tenha o atleta jogado ou não. */
    data class LastEvents(val count: Int) : CircuitWindow {
        init {
            require(count >= 0) { "count must not be negative" }
        }
    }
}

/** @property counted resultados que entraram na soma, do maior para o menor. */
data class CircuitRow(
    val position: Int,
    val athleteId: Long,
    val points: Int,
    val titles: Int,
    val totalWithoutDiscard: Int,
    val counted: List<CircuitResult>,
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
        require(best == null || best > 0) { "best must be positive" }
        require(results.map { it.athleteId to it.eventId }.toSet().size == results.size) { "one result per athlete and event" }
        val past = results.filter { it.day <= referenceDay }
        val valid = when (window) {
            CircuitWindow.Rolling52Weeks -> past.filter { referenceDay.toLong() - it.day <= 52 * 7 }
            is CircuitWindow.Season -> past.filter { it.day in window.firstDay..window.lastDay }
            is CircuitWindow.LastEvents -> {
                val events = past.map { it.eventId to it.day }.distinct()
                    .sortedWith(compareByDescending<Pair<Long, Int>> { it.second }.thenByDescending { it.first })
                    .take(window.count).map { it.first }.toSet()
                past.filter { it.eventId in events }
            }
        }
        val rows = valid.groupBy { it.athleteId }.map { (athlete, own) ->
            val sorted = own.sortedWith(compareByDescending<CircuitResult> { it.points }.thenByDescending { it.day })
            val counted = sorted.take(best ?: sorted.size)
            CircuitRow(0, athlete, counted.sumOf { it.points }, own.count { it.finish == Finish.CHAMPION }, own.sumOf { it.points }, counted)
        }
        val order = compareByDescending<CircuitRow> { it.points }.thenByDescending { it.titles }
            .thenByDescending { it.totalWithoutDiscard }.thenByDescending { it.counted.first().day }
        val sorted = rows.sortedWith(order.thenBy { it.athleteId })
        return sorted.map { row -> row.copy(position = sorted.indexOfFirst { order.compare(it, row) == 0 } + 1) }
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
        val firstPhase = Brackets.bracketSize(maxOf(2, plan.brackets.first().entries.count { it != Slot.Bye }))
        val outside = resolution.groups.filter { it.complete }.flatMap { it.rows }
            .filter { !it.excluded && it.participantId !in result }
        for (row in outside) {
            result[row.participantId] = if (row.wins > 0) byPosition(firstPhase * 2) else Finish.GROUP_STAGE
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
