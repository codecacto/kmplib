package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side

enum class PlanStage { GROUP, MAIN, LOSERS, GRAND_FINAL, THIRD_PLACE, CONSOLATION, PLACEMENT }

/** O jogo só acontece se [winner] vencer [matchId] (jogo extra da dupla eliminação). */
data class PlayIf(val matchId: String, val winner: Side)

/**
 * Um jogo da tabela. Não muda: o que muda é o que a [CompetitionPlan.resolve] descobre sobre ele.
 *
 * @property id estável e legível (`M2-1` = chave principal, 2ª rodada, 1º jogo). Único na competição.
 * @property round começa em 1, dentro da própria fase.
 * @property bracket índice em [CompetitionPlan.brackets]; -1 na fase de grupos.
 * @property advantage lado que começa com um set de vantagem na final única da dupla eliminação.
 */
data class PlanMatch(
    val id: String,
    val stage: PlanStage,
    val round: Int,
    val position: Int,
    val home: Slot,
    val away: Slot,
    val group: Int = -1,
    val bracket: Int = -1,
    val playIf: PlayIf? = null,
    val advantage: Side? = null,
) {
    /** Um lado é bye desde a montagem: não é jogo de quadra. */
    val isBye: Boolean get() = home == Slot.Bye || away == Slot.Bye
}

/**
 * @property places de onde sai cada colocado quando o grupo NÃO é todos contra todos (grupo de 4
 *   modificado). Nulo = classificação por [Ranking].
 */
data class PlanGroup(val index: Int, val participants: List<Long>, val places: List<Slot>? = null)

enum class BracketKind { MAIN, SILVER, CONSOLATION }

/**
 * @property entries vagas da primeira rodada, na ordem das linhas.
 * @property tiers colocações, da melhor para a pior. Quem está na mesma faixa divide a posição.
 */
data class PlanBracket(
    val index: Int,
    val kind: BracketKind,
    val entries: List<Slot>,
    val tiers: List<List<Slot>>,
)

enum class PlanNote {
    /** O cruzamento dos grupos não pôde cumprir a regra pedida e foi afrouxado. */
    CROSSING_RELAXED,

    /** Há participantes da mesma associação na 1ª rodada, mesmo com a separação ligada. */
    ASSOCIATION_CLASH,
}

/**
 * Regras que a classificação dos grupos usa.
 *
 * @property seed semente do sorteio de desempate; grave junto da categoria.
 */
data class StandingsContext(
    val rules: RankingRules = RankingPresets.BEACH_TENNIS_CBT,
    val cross: CrossGroupRules = CrossGroupRules.RACKET,
    val seed: Long = 0,
    val externalRank: Map<Long, Int> = emptyMap(),
    val pointsAdjustment: Map<Long, Int> = emptyMap(),
    val manualOrder: List<Long> = emptyList(),
)

sealed interface SlotState {
    data class Known(val id: Long) : SlotState

    /** Ainda depende de outro jogo. */
    data object Pending : SlotState

    /** Não virá ninguém. */
    data object Empty : SlotState

    val participantId: Long? get() = (this as? Known)?.id
}

enum class MatchState {
    /** Falta saber quem joga. */
    WAITING,
    READY,

    /** Mata-mata terminado sem vencedor: falta o desempate. */
    NEEDS_WINNER,
    DONE,

    /** Um lado vazio: o outro passou sem jogar. */
    WALKED_THROUGH,

    /** Os dois lados vazios. */
    VOID,

    /** O jogo extra não foi preciso. */
    NOT_NEEDED,
    ;

    val isSettled: Boolean get() = this != WAITING && this != READY && this != NEEDS_WINNER
}

data class ResolvedMatch(
    val match: PlanMatch,
    val home: SlotState,
    val away: SlotState,
    val state: MatchState,
    val winner: Long? = null,
    val loser: Long? = null,
    val report: MatchReport? = null,
)

data class ResolvedGroup(val index: Int, val rows: List<RankingRow>, val complete: Boolean)

/**
 * [from] a [to] divididos por [participants]. Final sem ninguém (ausência dupla): os dois ficam com `from = 2`,
 * `to = 2` e não há 1º.
 */
data class Placement(val from: Int, val to: Int, val participants: List<Long>)

/**
 * Fotografia da competição com os resultados aplicados.
 *
 * @property notes inclui o que só se descobre quando os grupos terminam.
 */
class Resolution internal constructor(
    val matches: List<ResolvedMatch>,
    val groups: List<ResolvedGroup>,
    private val placementsByBracket: List<List<Placement>>,
    val notes: Set<PlanNote>,
) {
    private val byId = matches.associateBy { it.match.id }

    operator fun get(matchId: String): ResolvedMatch =
        byId[matchId] ?: throw IllegalArgumentException("Unknown match: $matchId")

    /** Colocações já definidas da chave, da melhor para a pior. Cresce de baixo para cima. */
    fun placements(bracket: Int = 0): List<Placement> = placementsByBracket[bracket]

    val isFinished: Boolean get() = matches.all { it.state.isSettled } && groups.all { it.complete }
}

data class UndoneMatch(
    val matchId: String,
    val homeBefore: Long?,
    val awayBefore: Long?,
    val homeAfter: Long?,
    val awayAfter: Long?,
)

/**
 * O que a correção de um resultado provoca, como dado. Nada é gravado.
 *
 * @property undone jogos JÁ encerrados cujos participantes mudam: o resultado deles deixa de valer.
 * @property inProgress jogos em andamento cujos participantes mudam. Resolva antes de aplicar.
 * @property changed jogos ainda sem resultado que passam a ter outros participantes.
 * @property after a competição depois de corrigir e desfazer.
 * @property results resultados que sobram; é o que o servidor grava se a pessoa confirmar.
 */
data class CorrectionImpact(
    val undone: List<UndoneMatch>,
    val inProgress: List<UndoneMatch>,
    val changed: List<UndoneMatch>,
    val after: Resolution,
    val results: List<MatchReport>,
)

/**
 * Uma competição inteira como DADO: jogos, vagas, grupos e chaves. Não guarda resultado nenhum; a
 * mesma tabela com os mesmos resultados dá sempre a mesma [Resolution].
 */
data class CompetitionPlan(
    val matches: List<PlanMatch>,
    val groups: List<PlanGroup> = emptyList(),
    val brackets: List<PlanBracket> = emptyList(),
    val crossings: List<Crossing> = emptyList(),
    val notes: Set<PlanNote> = emptySet(),
) {
    init {
        require(matches.map { it.id }.toSet().size == matches.size) { "match ids must be unique" }
    }

    /** Jogos de quadra. O jogo extra da final está na conta: é o máximo. */
    val playableMatches: List<PlanMatch> get() = matches.filter { !it.isBye }

    fun resolve(results: List<MatchReport>, context: StandingsContext = StandingsContext()): Resolution =
        PlanResolver(this, results, context).run()

    /**
     * Mostra o que muda se o resultado de [matchId] passar a ser [correction] (nulo = apagar).
     *
     * @param started jogos em andamento, sem resultado ainda.
     */
    fun previewCorrection(
        results: List<MatchReport>,
        matchId: String,
        correction: MatchReport?,
        context: StandingsContext = StandingsContext(),
        started: Set<String> = emptySet(),
    ): CorrectionImpact {
        require(correction == null || correction.matchId == matchId) { "correction must be for $matchId" }
        val before = resolve(results, context)
        before[matchId]
        var current = results.filter { it.matchId != matchId } + listOfNotNull(correction)
        var after = resolve(current, context)
        // Desfazer um jogo pode desfazer o seguinte: repete até estabilizar.
        while (true) {
            val stale = current.filter { it.matchId != matchId && differs(before[it.matchId], after[it.matchId]) }
                .map { it.matchId }.toSet()
            if (stale.isEmpty()) break
            current = current.filter { it.matchId !in stale }
            after = resolve(current, context)
        }
        val kept = current.map { it.matchId }.toSet()
        val reported = results.map { it.matchId }.toSet()
        val different = matches.filter { it.id != matchId && it.id !in kept && differs(before[it.id], after[it.id]) }
            .map { undone(before[it.id], after[it.id]) }
        return CorrectionImpact(
            undone = different.filter { it.matchId in reported },
            inProgress = different.filter { it.matchId !in reported && it.matchId in started },
            changed = different.filter { it.matchId !in reported && it.matchId !in started },
            after = after,
            results = current,
        )
    }

    private fun differs(a: ResolvedMatch, b: ResolvedMatch): Boolean =
        a.home != b.home || a.away != b.away || (a.state == MatchState.NOT_NEEDED) != (b.state == MatchState.NOT_NEEDED)

    private fun undone(a: ResolvedMatch, b: ResolvedMatch) = UndoneMatch(
        a.match.id, a.home.participantId, a.away.participantId, b.home.participantId, b.away.participantId,
    )
}

internal class PlanResolver(
    private val plan: CompetitionPlan,
    results: List<MatchReport>,
    private val context: StandingsContext,
) {
    private val matches = plan.matches.associateBy { it.id }
    private val reports = results.associateBy { it.matchId }
    private val memo = HashMap<String, ResolvedMatch>()
    private val groupMatches = plan.matches.filter { it.stage == PlanStage.GROUP }.groupBy { it.group }
    private val notes = plan.notes.toMutableSet()

    init {
        require(reports.size == results.size) { "a match must have a single result" }
        reports.keys.forEach { require(it in matches) { "Unknown match: $it" } }
    }

    private class GroupData(val group: ResolvedGroup, val ranked: RankedGroup)

    private val groups: List<GroupData> by lazy { plan.groups.map(::resolveGroup) }
    private val crossings: Map<Int, List<Slot>?> by lazy { plan.crossings.associate { it.index to resolveCrossing(it) } }
    private val bestPlaced = HashMap<Int, List<Long>>()

    fun run(): Resolution {
        val resolved = plan.matches.map { resolve(it.id) }
        val placements = plan.brackets.map(::placementsOf)
        return Resolution(resolved, groups.map { it.group }, placements, notes)
    }

    // ---- Jogos --------------------------------------------------------------------------------

    private fun resolve(id: String): ResolvedMatch = memo.getOrPut(id) {
        val match = matches[id] ?: throw IllegalArgumentException("Unknown match: $id")
        val home = stateOf(match.home)
        val away = stateOf(match.away)
        val condition = match.playIf
        if (condition != null) {
            val previous = resolve(condition.matchId)
            if (!previous.state.isSettled) return@getOrPut ResolvedMatch(match, home, away, MatchState.WAITING)
            val winnerSide = previous.report?.winner.takeIf { previous.state == MatchState.DONE }
            val lostPlaying = previous.report?.ending?.removesLoser == false
            if (winnerSide != condition.winner || !lostPlaying) {
                return@getOrPut ResolvedMatch(match, home, away, MatchState.NOT_NEEDED, previous.winner, previous.loser)
            }
        }
        settle(match, home, away)
    }

    private fun settle(match: PlanMatch, home: SlotState, away: SlotState): ResolvedMatch {
        val homeId = home.participantId
        val awayId = away.participantId
        val report = reports[match.id]
        return when {
            home == SlotState.Empty && away == SlotState.Empty -> ResolvedMatch(match, home, away, MatchState.VOID)
            home == SlotState.Pending || away == SlotState.Pending -> ResolvedMatch(match, home, away, MatchState.WAITING)
            homeId == null || awayId == null ->
                ResolvedMatch(match, home, away, MatchState.WALKED_THROUGH, winner = homeId ?: awayId)
            report == null -> ResolvedMatch(match, home, away, MatchState.READY)
            report.winner == null && report.ending == MatchEnding.NORMAL && match.stage != PlanStage.GROUP ->
                ResolvedMatch(match, home, away, MatchState.NEEDS_WINNER, report = report)
            else -> ResolvedMatch(
                match, home, away, MatchState.DONE,
                winner = report.winner?.let { if (it == Side.A) homeId else awayId },
                loser = report.winner?.let { if (it == Side.A) awayId else homeId },
                report = report,
            )
        }
    }

    private fun stateOf(slot: Slot): SlotState = when (slot) {
        Slot.Bye -> SlotState.Empty
        is Slot.Participant -> SlotState.Known(slot.id)
        is Slot.WinnerOf -> resolve(slot.matchId).let { if (it.state.isSettled) known(it.winner) else SlotState.Pending }
        is Slot.LoserOf -> loserState(slot)
        is Slot.GroupPlace -> groupPlace(slot)
        is Slot.BestPlaced ->
            if (groups.all { it.group.complete }) known(bestPlaced(slot.place).getOrNull(slot.order - 1)) else SlotState.Pending
        is Slot.CrossingLine -> crossings.getValue(slot.crossing)?.let { stateOf(it[slot.line - 1]) } ?: SlotState.Pending
    }

    private fun known(id: Long?): SlotState = if (id == null) SlotState.Empty else SlotState.Known(id)

    private fun loserState(slot: Slot.LoserOf): SlotState {
        val source = resolve(slot.matchId)
        if (!source.state.isSettled) return SlotState.Pending
        val loser = source.loser ?: return SlotState.Empty
        if (slot.playedOnly && source.report?.ending?.removesLoser == true) return SlotState.Empty
        if (slot.firstMatchOnly) {
            val origin = if (source.home.participantId == loser) source.match.home else source.match.away
            val before = (origin as? Slot.WinnerOf)?.let { resolve(it.matchId) }
            if (before != null && before.state != MatchState.WALKED_THROUGH) return SlotState.Empty
        }
        return SlotState.Known(loser)
    }

    // ---- Grupos -------------------------------------------------------------------------------

    private fun resolveGroup(group: PlanGroup): GroupData {
        val games = groupMatches[group.index].orEmpty()
        val rules = context.rules
        val removed = games.mapNotNull { reports[it.id]?.takeIf { r -> r.ending.removesLoser }?.let { r -> it to r } }
            .flatMap { (match, report) ->
                val (home, away) = resolve(match.id).let { it.home.participantId to it.away.participantId }
                listOfNotNull(home.takeIf { report.winner != Side.A }, away.takeIf { report.winner != Side.B })
            }.toSet()
        val dropsRemoved = rules.absence != AbsencePolicy.STANDARD_SCORE
        var complete = true
        val encounters = games.mapNotNull { game ->
            val resolved = resolve(game.id)
            val home = resolved.home.participantId
            val away = resolved.away.participantId
            if (home == null || away == null) {
                complete = complete && resolved.state.isSettled
                return@mapNotNull null
            }
            val report = reports[game.id]
            when {
                report != null -> encounterOf(home, away, report)
                dropsRemoved && (home in removed || away in removed) ->
                    Encounter(listOf(home), listOf(away), null, ending = MatchEnding.DOUBLE_WALKOVER)
                        .takeIf { rules.absence == AbsencePolicy.REVERT_ALL }
                        ?.copy(winner = if (home in removed) Side.B else Side.A, ending = MatchEnding.WALKOVER)
                else -> null.also { complete = false }
            }
        }
        val rows = Ranking.compute(
            RankingInput(
                participants = group.participants,
                encounters = encounters,
                seed = SeededRandom.derive(context.seed, group.index + 1),
                pointsAdjustment = context.pointsAdjustment,
                externalRank = context.externalRank,
                manualOrder = context.manualOrder,
            ),
            rules,
        )
        return GroupData(ResolvedGroup(group.index, rows, complete), RankedGroup(rows, encounters))
    }

    private fun encounterOf(home: Long, away: Long, report: MatchReport) = Encounter(
        sideA = listOf(home),
        sideB = listOf(away),
        winner = report.winner,
        sheet = report.countedSheet,
        ending = report.ending,
        cardsA = report.cardsA,
        cardsB = report.cardsB,
    )

    private fun groupPlace(slot: Slot.GroupPlace): SlotState {
        val position = plan.groups.indexOfFirst { it.index == slot.group }
        require(position >= 0) { "Unknown group: ${slot.group}" }
        plan.groups[position].places?.let { places -> return stateOf(places.getOrElse(slot.place - 1) { Slot.Bye }) }
        val group = groups[position].group
        if (!group.complete) return SlotState.Pending
        return known(group.rows.filter { !it.excluded }.getOrNull(slot.place - 1)?.participantId)
    }

    private fun bestPlaced(place: Int): List<Long> = bestPlaced.getOrPut(place) {
        CrossGroupRanking.rank(
            groups.map { it.ranked }, place, context.rules, context.cross,
            SeededRandom.derive(context.seed, -place), context.externalRank,
        ).map { it.participantId }
    }

    /** Linhas do cruzamento pela campanha; nulo enquanto houver grupo em aberto. */
    private fun resolveCrossing(crossing: Crossing): List<Slot>? {
        if (groups.any { !it.group.complete }) return null
        val groupOf = plan.groups.flatMap { g -> g.participants.map { it to g.index } }.toMap()
        val entrants = mutableListOf<Qualifier>()
        val ids = mutableListOf<Long>()
        for (place in crossing.firstPlace..crossing.lastPlace) {
            val limit = if (place == crossing.lastPlace) crossing.limitOfLast ?: Int.MAX_VALUE else Int.MAX_VALUE
            for (id in bestPlaced(place).take(limit)) {
                entrants += Qualifier(groupOf.getValue(id), place - crossing.firstPlace + 1)
                ids += id
            }
        }
        val size = Brackets.bracketSize(crossing.entrants)
        val result = GroupCrossing.arrange(entrants, size, crossing.rule)
        if (result.relaxed) notes += PlanNote.CROSSING_RELAXED
        return List(size) { line -> result.order.getOrNull(line)?.let { Slot.Participant(ids[it]) } ?: Slot.Bye }
    }

    // ---- Colocações ---------------------------------------------------------------------------

    private fun placementsOf(bracket: PlanBracket): List<Placement> {
        val entries = bracket.entries.map(::stateOf)
        val total = entries.count { it is SlotState.Known }.takeIf { entries.none { it == SlotState.Pending } }
        val stopped = stoppedByTier(bracket)
        val tiers = bracket.tiers.mapIndexed { index, tier ->
            val arrived = tier.map(::finishers)
            if (arrived.any { it == null }) null else arrived.flatMap { it!! } + stopped[index].orEmpty()
        }
        val placements = mutableListOf<Placement>()
        // De cima: o campeão sai antes de a consolação acabar. De baixo: quem já caiu tem posição.
        tiers.forEachIndexed { index, tier ->
            if (tier.isNullOrEmpty()) return@forEachIndexed
            val above = tiers.take(index)
            val below = tiers.drop(index + 1)
            val from = when {
                above.none { it == null } -> 1 + above.sumOf { it!!.size }
                total != null && below.none { it == null } -> total - below.sumOf { it!!.size } - tier.size + 1
                else -> return@forEachIndexed
            }
            val vacantTitle = index == 1 && from == 1
            placements += if (vacantTitle) Placement(2, 2, tier) else Placement(from, from + tier.size - 1, tier)
        }
        return placements
    }

    /**
     * Ausência dupla e jogo cancelado: os dois param ali e ficam na faixa de quem perde aquele jogo. Se o
     * perdedor ainda jogaria (chave de perdedores, disputa de colocação), vale a faixa de quem perde também os
     * seguintes.
     */
    private fun stoppedByTier(bracket: PlanBracket): Map<Int, List<Long>> {
        val tierOf = bracket.tiers.flatMapIndexed { index, tier -> tier.filterIsInstance<Slot.LoserOf>().map { it.matchId to index } }.toMap()
        val own = plan.matches.filter { it.bracket == bracket.index }
        fun exitOf(id: String): Int? = tierOf[id]
            ?: own.firstOrNull { loserOf(it.home) == id || loserOf(it.away) == id || it.playIf?.matchId == id }?.let { exitOf(it.id) }
        val result = HashMap<Int, List<Long>>()
        for (match in own) {
            val resolved = resolve(match.id)
            if (resolved.state != MatchState.DONE || resolved.winner != null) continue
            val tier = exitOf(match.id) ?: continue
            result[tier] = result[tier].orEmpty() + listOfNotNull(resolved.home.participantId, resolved.away.participantId)
        }
        return result
    }

    private fun loserOf(slot: Slot): String? = (slot as? Slot.LoserOf)?.matchId

    /** Quem chega à faixa por esta vaga; nulo se ainda não se sabe. */
    private fun finishers(slot: Slot): List<Long>? {
        val state = stateOf(slot)
        return if (state == SlotState.Pending) null else listOfNotNull(state.participantId)
    }
}
