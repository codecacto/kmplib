package br.com.codecacto.kmplib.tournament.engine

/** @property matches jogos de quadra. @property rounds jogos seguidos do caminho mais longo (o do campeão). */
data class FormatLoad(val matches: Int, val rounds: Int) {
    init {
        require(matches >= 0 && rounds >= 0) { "matches and rounds must not be negative" }
    }

    companion object {
        /** Conta direto da tabela: vale para qualquer formato montado como [CompetitionPlan]. */
        fun of(plan: CompetitionPlan): FormatLoad {
            val tasks = Scheduler.tasksOf(plan, { setOf(it) }, { 1 })
            val byId = tasks.associateBy { it.id }
            val depth = HashMap<String, Int>()
            // No grupo ninguém depende de ninguém, mas cada um joga uma por rodada.
            val roundOf = plan.matches.associate { it.id to if (it.stage == PlanStage.GROUP) it.round else 1 }
            fun depthOf(id: String): Int = depth.getOrPut(id) {
                maxOf(roundOf.getValue(id), 1 + (byId.getValue(id).dependsOn.maxOfOrNull { depthOf(it) } ?: 0))
            }
            return FormatLoad(tasks.size, tasks.maxOfOrNull { depthOf(it.id) } ?: 0)
        }

        fun of(rounds: List<RotationRound>): FormatLoad = FormatLoad(rounds.sumOf { it.games.size }, rounds.size)
    }
}

/**
 * @property neededMinutes o maior dos dois limites: o das quadras e o do caminho mais longo. Nenhuma
 *   agenda termina antes disso; a real costuma passar um pouco.
 * @property availableMinutes horas de quadra de uma quadra, na média.
 * @property usage percentual da capacidade das quadras que os jogos ocupam.
 * @property tight cabe, mas usa mais de 85%: qualquer atraso estoura.
 * @property maxEntrants quantos inscritos cabem, até o limite pesquisado. Zero = nem o mínimo cabe.
 */
data class DayEstimateResult(
    val load: FormatLoad,
    val neededMinutes: Int,
    val availableMinutes: Int,
    val usage: Int,
    val fits: Boolean,
    val tight: Boolean,
    val maxEntrants: Int,
)

/** "Cabe no meu dia": conta rápida para a tela de criação. A resposta exata é a do [Scheduler]. */
object DayEstimate {

    /**
     * @param loadOf carga do formato para n inscritos, ou nulo quando o formato não aceita esse número.
     * @param minimum e [limit] faixa pesquisada para [DayEstimateResult.maxEntrants].
     */
    fun of(
        entrants: Int,
        minutesPerMatch: Int,
        restMinutes: Int,
        courts: List<CourtSlots>,
        minimum: Int = 2,
        limit: Int = 128,
        loadOf: (Int) -> FormatLoad?,
    ): DayEstimateResult {
        requireIn("entrants", entrants, 1..EngineLimits.MAX_ENTRANTS)
        requireIn("minutesPerMatch", minutesPerMatch, 1..EngineLimits.MAX_MINUTES)
        requireIn("restMinutes", restMinutes, 0..EngineLimits.MAX_MINUTES)
        // `limit` abaixo de `minimum` continua valendo: nada a pesquisar.
        require(minimum >= 1 && limit <= EngineLimits.MAX_ENTRANTS) { "search range out of bounds: $minimum..$limit" }
        val load = requireNotNull(loadOf(entrants)) { "the format does not accept $entrants entrants" }
        // Janela quebrada não junta com a outra: conta só jogo inteiro.
        val capacity = courts.sumOf { court -> court.windows.sumOf { it.length / minutesPerMatch } }
        val span = longestDay(courts)
        fun path(l: FormatLoad): Long = l.rounds.toLong() * minutesPerMatch + maxOf(0, l.rounds - 1).toLong() * restMinutes
        fun needed(l: FormatLoad): Int {
            val byCourts = if (courts.isEmpty()) 0L else (l.matches.toLong() + courts.size - 1) / courts.size * minutesPerMatch
            return maxOf(byCourts, path(l)).saturated()
        }
        fun fits(l: FormatLoad) = l.matches <= capacity && path(l) <= span
        val usage = if (capacity == 0L) 0 else (load.matches * 100L / capacity).saturated()
        val max = (minimum..limit).lastOrNull { n -> loadOf(n)?.let(::fits) ?: false } ?: 0
        return DayEstimateResult(
            load = load,
            neededMinutes = needed(load),
            availableMinutes = if (courts.isEmpty()) 0 else (courts.sumOf { c -> c.windows.sumOf { it.length } } / courts.size).saturated(),
            usage = usage,
            fits = fits(load),
            tight = fits(load) && usage > TIGHT_PERCENT,
            maxEntrants = max,
        )
    }

    /** Minutos com pelo menos uma quadra aberta. */
    private fun longestDay(courts: List<CourtSlots>): Long {
        var total = 0L
        var reached = Long.MIN_VALUE
        for (window in courts.flatMap { it.windows }.sortedBy { it.start }) {
            if (window.end <= reached) continue
            total += window.end - maxOf(window.start.toLong(), reached)
            reached = window.end.toLong()
        }
        return total
    }

    private const val TIGHT_PERCENT = 85
}
