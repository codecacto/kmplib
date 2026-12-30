package br.com.codecacto.kmplib.tournament.engine

/** Intervalo em minutos desde um instante que o servidor escolhe (a meia-noite do 1º dia, por exemplo). */
data class TimeWindow(val start: Int, val end: Int) {
    init {
        require(end > start) { "a window must end after it starts" }
    }

    internal val length: Long get() = end.toLong() - start
}

data class CourtSlots(val id: Long, val windows: List<TimeWindow>)

/**
 * Um jogo a agendar.
 *
 * @property athletes quem joga ou PODE jogar: **atletas, nunca inscrições**. É o que pega quem está em
 *   duas categorias, mesmo com parceiros diferentes.
 * @property conditions para cada atleta incerto, os caminhos que o trazem até aqui. Dois jogos que ele
 *   só alcança por caminhos opostos (vencendo e perdendo o mesmo jogo) não conflitam. Preenchido por
 *   [Scheduler.tasksOf]; vazio = presença certa.
 * @property restAfter descanso de cada atleta depois deste jogo.
 * @property allowedCourts vazio = qualquer quadra.
 * @property preferredCourts desempate entre quadras livres na mesma hora (final na central).
 */
data class ScheduleTask(
    val id: String,
    val minutes: Int,
    val athletes: Set<Long>,
    val dependsOn: Set<String> = emptySet(),
    val restAfter: Int = 0,
    val notBefore: Int = 0,
    val allowedCourts: Set<Long> = emptySet(),
    val preferredCourts: Set<Long> = emptySet(),
    val conditions: Map<Long, List<Map<String, PlanOutcome>>> = emptyMap(),
) {
    init {
        requireIn("minutes", minutes, 1..EngineLimits.MAX_MINUTES)
        requireIn("restAfter", restAfter, 0..EngineLimits.MAX_MINUTES)
    }
}

/** Como o atleta chega a um jogo: o que ele fez no jogo, no grupo ou no cruzamento de onde veio. */
sealed interface PlanOutcome {
    data object Won : PlanOutcome
    data object Lost : PlanOutcome

    /** Colocação no grupo, ou linha que ocupa no cruzamento. */
    data class Placed(val place: Int) : PlanOutcome
}

data class ScheduledMatch(val id: String, val courtId: Long, val start: Int, val end: Int)

/** A regra que impediu o jogo de entrar. */
enum class ScheduleRefusal {
    /** Nenhuma quadra permitida existe. */
    NO_COURT,

    /** Não há janela de quadra do tamanho do jogo. */
    COURT_WINDOW_TOO_SHORT,

    /** As quadras acabam antes. */
    COURTS_FULL,

    /** Só não entra por causa do descanso mínimo. */
    REST,

    /** Um atleta está noutro jogo, ou não sobra hora comum. */
    ATHLETE_BUSY,

    /** Bate com a indisponibilidade de um atleta. */
    ATHLETE_UNAVAILABLE,

    /** Depende de um jogo que também não coube. */
    DEPENDENCY,

    /** Os jogos dependem uns dos outros em círculo, ou de um id que não existe. */
    BROKEN_DEPENDENCY,
}

data class RefusedMatch(val id: String, val reason: ScheduleRefusal)

data class Schedule(val matches: List<ScheduledMatch>, val refused: List<RefusedMatch>) {
    val end: Int? get() = matches.maxOfOrNull { it.end }
}

/**
 * @property unavailable janelas em que o atleta NÃO pode jogar.
 * @property fixed jogos que não se mexem: encerrados, em andamento ou travados pelo organizador.
 * @property now ninguém é marcado antes deste minuto (replanejamento no meio do dia).
 */
data class ScheduleRequest(
    val tasks: List<ScheduleTask>,
    val courts: List<CourtSlots>,
    val unavailable: Map<Long, List<TimeWindow>> = emptyMap(),
    val fixed: List<ScheduledMatch> = emptyList(),
    val now: Int = 0,
)

/**
 * Monta a agenda das quadras. Determinística: a mesma entrada dá a mesma agenda.
 *
 * A cada passo entra o jogo que pode começar mais cedo; no empate, o que tem o caminho mais longo até a
 * final. Regras duras: uma quadra, um jogo; um atleta, um jogo; dependências; descanso; janelas. Não
 * há etapa de melhoria por trocas: a agenda é boa e explicável, não ótima.
 */
object Scheduler {

    fun plan(request: ScheduleRequest): Schedule = SchedulerRun(request).run()

    /**
     * Transforma a tabela em jogos agendáveis, com dependências e possíveis atletas.
     *
     * @param athletesOf atletas da inscrição (os dois da dupla).
     * @param minutesOf duração prevista de cada jogo.
     * @param idOf id na agenda; use um prefixo por categoria para juntar várias numa só.
     * @param resolution se já há resultados, quem está definido entra no lugar dos possíveis, e o que não
     *   será jogado sai.
     */
    fun tasksOf(
        plan: CompetitionPlan,
        athletesOf: (Long) -> Set<Long>,
        minutesOf: (PlanMatch) -> Int,
        restOf: (PlanMatch) -> Int = { 0 },
        idOf: (String) -> String = { it },
        resolution: Resolution? = null,
    ): List<ScheduleTask> = TaskBuilder(plan, athletesOf, resolution).build(minutesOf, restOf, idOf)
}

private typealias Paths = Map<Long, List<Map<String, PlanOutcome>>>

private class TaskBuilder(
    private val plan: CompetitionPlan,
    private val athletesOf: (Long) -> Set<Long>,
    private val resolution: Resolution?,
) {
    private val matches = plan.matches.associateBy { it.id }
    private val groupMatchIds = plan.matches.filter { it.stage == PlanStage.GROUP }.groupBy({ it.group }, { it.id })
    private val paths = HashMap<String, Paths>()
    private val dependencies = HashMap<String, Set<String>>()

    fun build(minutesOf: (PlanMatch) -> Int, restOf: (PlanMatch) -> Int, idOf: (String) -> String): List<ScheduleTask> =
        plan.matches.filter(::isPlayed).map { match ->
            val own = pathsOf(match.id)
            ScheduleTask(
                id = idOf(match.id),
                minutes = minutesOf(match),
                athletes = own.keys,
                dependsOn = dependenciesOf(match.id).map(idOf).toSet(),
                restAfter = restOf(match),
                conditions = own.filterValues { list -> list.none { it.isEmpty() } }
                    .mapValues { (_, list) -> list.map { path -> path.mapKeys { idOf(it.key) } } },
            )
        }

    private fun isPlayed(match: PlanMatch): Boolean {
        val state = resolution?.get(match.id)?.state ?: return !match.isBye
        return state == MatchState.DONE || !state.isSettled
    }

    private fun dependenciesOf(id: String): Set<String> = dependencies.getOrPut(id) {
        val match = matches.getValue(id)
        val previous = (sources(match.home) + sources(match.away) + listOfNotNull(match.playIf?.matchId)).toSet()
        // Jogo que não acontece (bye) não segura ninguém: valem as dependências dele.
        previous.flatMap { if (isPlayed(matches.getValue(it))) listOf(it) else dependenciesOf(it) }.toSet()
    }

    private fun sources(slot: Slot): List<String> = when (slot) {
        is Slot.Participant, Slot.Bye -> emptyList()
        is Slot.WinnerOf -> listOf(slot.matchId)
        is Slot.LoserOf -> listOf(slot.matchId)
        is Slot.GroupPlace -> groupMatchIds[slot.group].orEmpty()
        is Slot.BestPlaced, is Slot.CrossingLine -> groupMatchIds.values.flatten()
    }

    private fun pathsOf(id: String): Paths = paths.getOrPut(id) {
        val match = matches.getValue(id)
        val resolved = resolution?.get(id)
        merge(listOf(slotPaths(match.home, resolved?.home), slotPaths(match.away, resolved?.away)))
    }

    private fun merge(parts: List<Paths>): Paths = parts.flatMap { it.keys }.toSet().associateWith { athlete ->
        val all = parts.flatMap { it[athlete].orEmpty() }.distinct()
        // Caminhos demais: trata como presença certa, que é o lado seguro.
        if (all.size > MAX_PATHS) listOf(emptyMap()) else all
    }

    private fun certain(participants: Collection<Long>): Paths =
        participants.flatMap(athletesOf).associateWith { listOf(emptyMap()) }

    private fun slotPaths(slot: Slot, state: SlotState?): Paths {
        if (state is SlotState.Known) return certain(listOf(state.id))
        if (state == SlotState.Empty) return emptyMap()
        return when (slot) {
            Slot.Bye -> emptyMap()
            is Slot.Participant -> certain(listOf(slot.id))
            is Slot.WinnerOf -> after(slot.matchId, PlanOutcome.Won)
            is Slot.LoserOf -> after(slot.matchId, PlanOutcome.Lost)
            is Slot.GroupPlace -> fromGroup(slot.group, mapOf(groupKey(slot.group) to PlanOutcome.Placed(slot.place)))
            is Slot.BestPlaced -> merge(
                plan.groups.map { fromGroup(it.index, mapOf(groupKey(it.index) to PlanOutcome.Placed(slot.place), BEST to PlanOutcome.Placed(slot.order))) },
            )
            // Cada um ocupa uma linha só, e só de um dos cruzamentos (ouro ou prata).
            is Slot.CrossingLine -> {
                val line = PlanOutcome.Placed(slot.crossing * LINES_PER_CROSSING + slot.line)
                merge(plan.groups.map { fromGroup(it.index, mapOf(CROSSING to line)) })
            }
        }
    }

    private fun groupKey(group: Int) = "group:$group"

    /** Qualquer um do grupo pode chegar por esta vaga, mas cada um tem uma colocação só. */
    private fun fromGroup(group: Int, path: Map<String, PlanOutcome>): Paths =
        plan.groups.first { it.index == group }.participants.flatMap(athletesOf).associateWith { listOf(path) }

    private fun after(matchId: String, outcome: PlanOutcome): Paths {
        val source = matches.getValue(matchId)
        if (!isPlayed(source)) return if (outcome == PlanOutcome.Won) pathsOf(matchId) else emptyMap()
        return pathsOf(matchId).mapValues { (_, list) -> list.map { it + (matchId to outcome) } }
    }

    private companion object {
        const val MAX_PATHS = 32
        const val LINES_PER_CROSSING = 1_000
        const val BEST = "best"
        const val CROSSING = "crossing"
    }
}

private class SchedulerRun(private val request: ScheduleRequest) {
    private class Placed(val task: ScheduleTask?, val match: ScheduledMatch)

    private val tasks = request.tasks.associateBy { it.id }
    private val order = request.tasks.withIndex().associate { it.value.id to it.index }
    private val courts = request.courts.map { court -> CourtSlots(court.id, court.windows.sortedBy { it.start }) }
    private val byCourt = HashMap<Long, MutableList<ScheduledMatch>>()
    private val placed = LinkedHashMap<String, Placed>()
    private val refused = LinkedHashMap<String, ScheduleRefusal>()

    /** Para cada jogo a marcar, os já marcados com que ele pode dividir um atleta. */
    private val rivals = HashMap<String, MutableList<Placed>>()
    private val dependents = request.tasks.flatMap { task -> task.dependsOn.map { it to task.id } }.groupBy({ it.first }, { it.second })
    private val urgency = HashMap<String, Long>()
    private val spots = HashMap<String, ScheduledMatch?>()

    init {
        require(tasks.size == request.tasks.size) { "task ids must be unique" }
        require(request.courts.map { it.id }.toSet().size == request.courts.size) { "court ids must be unique" }
    }

    fun run(): Schedule {
        request.fixed.forEach { place(tasks[it.id], it) }
        val waiting = request.tasks.filter { it.id !in placed }.toMutableList()
        refuseBroken(waiting)
        waiting.forEach { urgencyOf(it.id) }
        while (waiting.isNotEmpty()) {
            val ready = waiting.filter { task -> task.dependsOn.all { it in placed || it in refused } }
            var best: ScheduleTask? = null
            var bestSpot: ScheduledMatch? = null
            for (task in ready) {
                if (task.dependsOn.any { it in refused }) {
                    refused[task.id] = ScheduleRefusal.DEPENDENCY
                    continue
                }
                val spot = spots.getOrPut(task.id) { spotFor(task) }
                if (spot == null) {
                    refused[task.id] = reasonOf(task)
                    continue
                }
                if (best == null || precedes(task, spot, best, bestSpot!!)) {
                    best = task
                    bestSpot = spot
                }
            }
            if (best != null) {
                place(best, bestSpot!!)
                forgetAffected(waiting, best, bestSpot)
            }
            waiting.removeAll { it.id in placed || it.id in refused }
        }
        return Schedule(
            matches = placed.values.map { it.match }.sortedWith(compareBy({ it.start }, { courtOrder(it.courtId) }, { it.id })),
            refused = request.tasks.mapNotNull { task -> refused[task.id]?.let { RefusedMatch(task.id, it) } },
        )
    }

    /** Um encaixe só atrasa os outros: vale o horário já achado de quem não divide a quadra nem atleta. */
    private fun forgetAffected(waiting: List<ScheduleTask>, task: ScheduleTask, match: ScheduledMatch) {
        for (other in waiting) {
            val spot = spots[other.id] ?: continue
            val sameCourt = spot.courtId == match.courtId && spot.start < match.end && spot.end > match.start
            if (sameCourt || rivals[other.id]?.last()?.task === task) spots -= other.id
        }
    }

    private fun courtOrder(id: Long): Int = courts.indexOfFirst { it.id == id }

    private fun precedes(a: ScheduleTask, spotA: ScheduledMatch, b: ScheduleTask, spotB: ScheduledMatch): Boolean =
        compareValuesBy(
            a to spotA, b to spotB,
            { it.second.start }, { -urgency.getValue(it.first.id) }, { order.getValue(it.first.id) },
        ) < 0

    /** Quem está num círculo de dependências nunca ficaria pronto. */
    private fun refuseBroken(waiting: MutableList<ScheduleTask>) {
        val reachable = placed.keys.toMutableSet()
        var progress = true
        while (progress) {
            progress = waiting.filter { it.id !in reachable && reachable.containsAll(it.dependsOn) }
                .onEach { reachable += it.id }.isNotEmpty()
        }
        waiting.filter { it.id !in reachable }.forEach { refused[it.id] = ScheduleRefusal.BROKEN_DEPENDENCY }
        waiting.removeAll { it.id in refused }
    }

    /** Minutos do caminho mais longo a partir deste jogo. */
    private fun urgencyOf(id: String): Long = urgency.getOrPut(id) {
        val task = tasks.getValue(id)
        val next = dependents[id].orEmpty().filter { it !in refused && it !in placed }.maxOfOrNull { urgencyOf(it) } ?: 0L
        next + task.minutes + task.restAfter
    }

    private fun place(task: ScheduleTask?, match: ScheduledMatch) {
        val entry = Placed(task, match)
        placed[match.id] = entry
        byCourt.getOrPut(match.courtId) { mutableListOf() } += match
        if (task == null) return
        for (other in request.tasks) {
            if (other.id !in placed && other.id !in refused && conflict(other, task)) {
                rivals.getOrPut(other.id) { mutableListOf() } += entry
            }
        }
    }

    // ---- Busca do horário ---------------------------------------------------------------------

    private class Relax(val rest: Boolean = false, val unavailable: Boolean = false, val athletes: Boolean = false)

    private fun courtsFor(task: ScheduleTask) =
        courts.filter { task.allowedCourts.isEmpty() || it.id in task.allowedCourts }

    private fun spotFor(task: ScheduleTask, relax: Relax = Relax()): ScheduledMatch? {
        val candidates = courtsFor(task).mapNotNull { court ->
            earliest(task, court, relax)?.let { ScheduledMatch(task.id, court.id, it, it + task.minutes) }
        }
        return candidates.minWithOrNull(
            compareBy({ it.start }, { if (it.courtId in task.preferredCourts) 0 else 1 }, { courtOrder(it.courtId) }),
        )
    }

    /** Primeiro minuto em que nenhuma regra é violada nesta quadra; cada regra só empurra para a frente. */
    private fun earliest(task: ScheduleTask, court: CourtSlots, relax: Relax): Int? {
        var start = maxOf(task.notBefore, request.now, task.dependsOn.maxOfOrNull { placed.getValue(it).match.end } ?: 0)
        val blocks = blocksFor(task, relax)
        val taken = byCourt[court.id].orEmpty().map { TimeWindow(it.start, it.end) }
        while (true) {
            val window = court.windows.firstOrNull { it.end >= maxOf(start, it.start).toLong() + task.minutes } ?: return null
            val end = start + task.minutes
            val pushed = maxOf(
                window.start,
                (blocks + taken).filter { it.start < end && it.end > start }.maxOfOrNull { it.end } ?: start,
            )
            if (pushed <= start) return start
            start = pushed
        }
    }

    /** Intervalos em que o jogo não pode COMEÇAR nem estar acontecendo, por causa dos atletas. */
    private fun blocksFor(task: ScheduleTask, relax: Relax): List<TimeWindow> {
        val blocks = mutableListOf<TimeWindow>()
        if (!relax.unavailable) task.athletes.forEach { blocks += request.unavailable[it].orEmpty() }
        if (relax.athletes) return blocks
        for (rival in rivals[task.id].orEmpty()) {
            val restBefore = if (relax.rest) 0 else task.restAfter
            val restAfter = if (relax.rest) 0 else rival.task!!.restAfter
            blocks += TimeWindow((rival.match.start.toLong() - restBefore).saturated(), (rival.match.end.toLong() + restAfter).saturated())
        }
        return blocks
    }

    private fun conflict(a: ScheduleTask, b: ScheduleTask): Boolean =
        a.athletes.any { it in b.athletes && mayMeet(a, b, it) }

    /** O atleta pode estar nos dois jogos? Só não pode quando todo caminho de um exclui os do outro. */
    private fun mayMeet(a: ScheduleTask, b: ScheduleTask, athlete: Long): Boolean {
        val pathsA = a.conditions[athlete] ?: return true
        val pathsB = b.conditions[athlete] ?: return true
        return pathsA.any { x -> pathsB.any { y -> x.none { (match, outcome) -> y[match].let { it != null && it != outcome } } } }
    }

    private fun reasonOf(task: ScheduleTask): ScheduleRefusal {
        val allowed = courtsFor(task)
        return when {
            allowed.isEmpty() -> ScheduleRefusal.NO_COURT
            allowed.none { court -> court.windows.any { it.length >= task.minutes } } ->
                ScheduleRefusal.COURT_WINDOW_TOO_SHORT
            spotFor(task, Relax(rest = true)) != null -> ScheduleRefusal.REST
            spotFor(task, Relax(unavailable = true)) != null -> ScheduleRefusal.ATHLETE_UNAVAILABLE
            spotFor(task, Relax(athletes = true)) != null -> ScheduleRefusal.ATHLETE_BUSY
            spotFor(task, Relax(unavailable = true, athletes = true)) != null -> ScheduleRefusal.ATHLETE_UNAVAILABLE
            else -> ScheduleRefusal.COURTS_FULL
        }
    }
}
