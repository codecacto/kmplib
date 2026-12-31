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
 * @property rules em jogo de sets, já com [RankingRules.withScoring].
 * @property cross como comparar colocados de grupos diferentes. O padrão é o da raquete: [CrossGroupRules.RACKET_PERCENTAGE] com as
 *   regras de [SportRankings]; torneio criado antes fica em [CrossGroupRules.RACKET]. Nos outros esportes, informe.
 * @property seed semente do sorteio de desempate; grave junto da categoria.
 * @property out quem saiu ou foi desclassificado ([RankingInput.out]): não ocupa posição no grupo, vaga nem lugar na comparação
 *   entre grupos. Os jogos dele que faltam continuam precisando de resultado, conforme a regra.
 * @property placeOnlyWhoPlayed [RankingInput.placeOnlyWhoPlayed] nos grupos ainda incompletos.
 */
data class StandingsContext(
    val rules: RankingRules = RankingPresets.BEACH_TENNIS_CBT,
    val cross: CrossGroupRules =
        if (rules.edition == RankingEdition.REVISED) CrossGroupRules.RACKET_PERCENTAGE else CrossGroupRules.RACKET,
    val seed: Long = 0,
    val externalRank: Map<Long, Int> = emptyMap(),
    val pointsAdjustment: Map<Long, Int> = emptyMap(),
    val manualOrder: List<Long> = emptyList(),
    val out: Set<Long> = emptySet(),
    val placeOnlyWhoPlayed: Boolean = false,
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

/**
 * @property vacated o jogo seria disputado, mas um resultado anterior deixou vazia a vaga de um lado
 *   (`WALKED_THROUGH`) ou dos dois (`VOID`): ausência dupla, jogo cancelado, perdedor ausente que não segue na
 *   chave. Mostre-o: "passou sem jogo". Com `false`, não haveria jogo ali: é bye.
 */
data class ResolvedMatch(
    val match: PlanMatch,
    val home: SlotState,
    val away: SlotState,
    val state: MatchState,
    val winner: Long? = null,
    val loser: Long? = null,
    val report: MatchReport? = null,
    val vacated: Boolean = false,
)

/**
 * @property matchIds o jogo de cada índice citado na explicação das [rows] ([Parcel.game], [IgnoredGame.game]).
 */
data class ResolvedGroup(val index: Int, val rows: List<RankingRow>, val complete: Boolean, val matchIds: List<String> = emptyList())

/**
 * Os colocados em [place] de todos os grupos, comparados entre si (os melhores segundos, por exemplo).
 *
 * @property rows na ordem da comparação, com a explicação DELA. A posição de cada um no grupo não muda.
 * @property matchIds o jogo de cada índice citado na explicação.
 */
data class CrossGroupTable(val place: Int, val rows: List<RankingRow>, val matchIds: List<String>)

/**
 * [from] a [to] divididos por [participants]. Entre os que caíram na mesma altura, quem jogou fica à frente de
 * quem não compareceu a um jogo de ausência dupla. Sem campeão (final ou as duas semifinais com ausência dupla),
 * ninguém tem `from = 1`: os primeiros começam em 2, e na final os dois ficam com `from = 2`, `to = 2`.
 */
data class Placement(val from: Int, val to: Int, val participants: List<Long>)

/**
 * Fotografia da competição com os resultados aplicados.
 *
 * @property notes inclui o que só se descobre quando os grupos terminam.
 * @property annulled jogos de grupo que não contam para ninguém: os que a ausência de alguém anulou (com ou sem
 *   resultado lançado) e os cancelados. Os que ainda não tinham resultado não precisam ser jogados.
 */
class Resolution internal constructor(
    val matches: List<ResolvedMatch>,
    val groups: List<ResolvedGroup>,
    private val placementsByBracket: List<List<Placement>>,
    /** Última posição da faixa em que cada um caiu: diz a FASE a que chegou, sem separar quem faltou. */
    internal val phaseEnds: Map<Long, Int>,
    val notes: Set<PlanNote>,
    val annulled: Set<String>,
    /** O jogo de grupo como a classificação o vê; nulo = não conta. Só dos que têm resultado. */
    internal val effective: Map<String, Encounter?>,
    private val overall: List<Placement>,
    /** Comparação entre grupos, por colocação (2 = os segundos). Vazio até os grupos terminarem. */
    val crossGroups: Map<Int, CrossGroupTable> = emptyMap(),
) {
    private val byId = matches.associateBy { it.match.id }

    operator fun get(matchId: String): ResolvedMatch =
        byId[matchId] ?: throw IllegalArgumentException("Unknown match: $matchId")

    /** Colocações já definidas da chave, da melhor para a pior. Cresce de baixo para cima. */
    fun placements(bracket: Int = 0): List<Placement> = placementsByBracket[bracket]

    /**
     * Colocação de TODOS, inclusive de quem saiu nos grupos: primeiro a chave principal, depois a prata, depois quem
     * não passou, do melhor para o pior colocado no grupo (os 3ºs antes dos 4ºs) e, entre os de mesma posição, pela
     * campanha ([StandingsContext.cross]). Empatados até o sorteio dividem a posição. Quem foi excluído fecha a lista.
     * Quem saiu nos grupos só aparece quando TODOS os grupos terminam; a chave, conforme se define.
     */
    fun finalPlacements(): List<Placement> = overall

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
 * Resultado de grupo que valia e deixou de valer.
 *
 * @property winnerAfter com [AbsencePolicy.REVERT_ALL], quem passa a vencer. Nulo = anulado.
 */
data class LostResult(val matchId: String, val home: Long?, val away: Long?, val winnerBefore: Long?, val winnerAfter: Long?)

/**
 * O que a correção de um resultado provoca, como dado. Nada é gravado.
 *
 * @property undone jogos JÁ encerrados cujos participantes mudam: o resultado deles deixa de valer.
 * @property inProgress jogos em andamento cujos participantes mudam. Resolva antes de aplicar.
 * @property changed jogos ainda sem resultado que passam a ter outros participantes.
 * @property after a competição depois de corrigir e desfazer.
 * @property results resultados que sobram; é o que o servidor grava se a pessoa confirmar.
 * @property lostResults jogos de grupo que CONTINUAM gravados mas deixam de contar (ou viram): é aqui que se vê quem
 *   perde uma vitória porque OUTRO faltou.
 * @property annulled jogos de grupo ainda sem resultado que não precisam mais ser jogados.
 * @property standings participantes cuja linha na classificação muda.
 */
data class CorrectionImpact(
    val undone: List<UndoneMatch>,
    val inProgress: List<UndoneMatch>,
    val changed: List<UndoneMatch>,
    val after: Resolution,
    val results: List<MatchReport>,
    val lostResults: List<LostResult> = emptyList(),
    val annulled: List<String> = emptyList(),
    val standings: List<StandingChange> = emptyList(),
)

/**
 * @property reports W.O. (ou o desfecho pedido) de cada jogo que falta ao participante. Já estão em `impact.results`.
 * @property waiting jogos dele que ainda esperam adversário: lance o W.O. quando o adversário aparecer.
 */
data class WithdrawalImpact(val reports: List<MatchReport>, val waiting: List<String>, val impact: CorrectionImpact)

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
     * Mostra o que muda se o resultado de [matchId] passar a ser [correction] (nulo = apagar). Serve igual para lançar
     * um W.O. ou uma desclassificação: olhe `lostResults`, `annulled` e `standings` além dos jogos desfeitos.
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
        require(matches.any { it.id == matchId }) { "Unknown match: $matchId" }
        return impactOf(results, results.filter { it.matchId != matchId } + listOfNotNull(correction), setOf(matchId), context, started)
    }

    /** O mesmo de [previewCorrection] para vários resultados de uma vez ([League.abandon], por exemplo). */
    fun previewResults(
        results: List<MatchReport>,
        proposed: List<MatchReport>,
        context: StandingsContext = StandingsContext(),
        started: Set<String> = emptySet(),
    ): CorrectionImpact {
        val old = results.associateBy { it.matchId }
        val new = proposed.associateBy { it.matchId }
        return impactOf(results, proposed, (old.keys + new.keys).filter { old[it] != new[it] }.toSet(), context, started)
    }

    /**
     * Efeito de um participante DEIXAR a competição: todos os jogos dele que faltam recebem [ending], inclusive os
     * que surgem por causa disso (repescagem). O que já jogou segue [RankingRules.absence].
     *
     * @param scoring regra da categoria, para o placar padrão do W.O.
     */
    fun previewWithdrawal(
        results: List<MatchReport>,
        participant: Long,
        ending: MatchEnding = MatchEnding.WALKOVER,
        scoring: ScoringRules? = null,
        context: StandingsContext = StandingsContext(),
        started: Set<String> = emptySet(),
    ): WithdrawalImpact {
        require(ending.removesLoser && ending != MatchEnding.DOUBLE_WALKOVER) { "$ending is not a withdrawal" }
        require(groups.any { participant in it.participants } || matches.any { Slot.Participant(participant) in listOf(it.home, it.away) }) {
            "unknown participant: $participant"
        }
        var current = results
        val reports = mutableListOf<MatchReport>()
        var state = resolve(current, context)
        while (true) {
            val next = state.matches.firstOrNull {
                (it.state == MatchState.READY || it.state == MatchState.NEEDS_WINNER) && it.match.id !in state.annulled &&
                    (it.home.participantId == participant || it.away.participantId == participant)
            } ?: break
            val winner = if (next.home.participantId == participant) Side.B else Side.A
            val id = next.match.id
            val report = (scoring?.walkover(id, winner) ?: MatchReport(id, winner, MatchEnding.WALKOVER)).copy(ending = ending)
            reports += report
            current = current.filter { it.matchId != id } + report
            state = resolve(current, context)
        }
        val waiting = state.matches.filter {
            it.state == MatchState.WAITING && (it.home.participantId == participant || it.away.participantId == participant)
        }.map { it.match.id }
        return WithdrawalImpact(reports, waiting, impactOf(results, current, reports.map { it.matchId }.toSet(), context, started))
    }

    private fun impactOf(
        results: List<MatchReport>,
        proposed: List<MatchReport>,
        touched: Set<String>,
        context: StandingsContext,
        started: Set<String>,
    ): CorrectionImpact {
        val before = resolve(results, context)
        var current = proposed
        var after = resolve(current, context)
        // Desfazer um jogo pode desfazer o seguinte: repete até estabilizar.
        while (true) {
            val stale = current.filter { it.matchId !in touched && differs(before[it.matchId], after[it.matchId]) }
                .map { it.matchId }.toSet()
            if (stale.isEmpty()) break
            current = current.filter { it.matchId !in stale }
            after = resolve(current, context)
        }
        val kept = current.map { it.matchId }.toSet()
        val reported = results.map { it.matchId }.toSet()
        val different = matches.filter { it.id !in touched && it.id !in kept && differs(before[it.id], after[it.id]) }
            .map { undone(before[it.id], after[it.id]) }
        return CorrectionImpact(
            undone = different.filter { it.matchId in reported },
            inProgress = different.filter { it.matchId !in reported && it.matchId in started },
            changed = different.filter { it.matchId !in reported && it.matchId !in started },
            after = after,
            results = current,
            lostResults = lostResults(before, after, touched),
            annulled = (after.annulled - before.annulled).filter { it !in kept }.sortedBy { id -> matches.indexOfFirst { it.id == id } },
            standings = before.groups.zip(after.groups).flatMap { (old, new) -> standingChanges(new.index, old.rows, new.rows) },
        )
    }

    private fun lostResults(before: Resolution, after: Resolution, touched: Set<String>): List<LostResult> =
        matches.filter { it.id !in touched && it.id in after.effective }.mapNotNull { match ->
            val old = before.effective[match.id] ?: return@mapNotNull null
            val new = after.effective[match.id]
            if (old == new) null else LostResult(match.id, old.sideA.single(), old.sideB.single(), old.winnerId(), new?.winnerId())
        }

    private fun Encounter.winnerId(): Long? = winner?.let { (if (it == Side.A) sideA else sideB).single() }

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

    private class GroupData(
        val group: ResolvedGroup,
        val ranked: RankedGroup,
        val annulled: Set<String>,
        val effective: Map<String, Encounter?>,
    )

    private val groups: List<GroupData> by lazy { plan.groups.map(::resolveGroup) }
    private val crossings: Map<Int, List<Slot>?> by lazy { plan.crossings.associate { it.index to resolveCrossing(it) } }
    private val bestPlaced = HashMap<Int, CrossGroupTable>()
    private val phaseEnds = HashMap<Long, Int>()

    fun run(): Resolution {
        val resolved = plan.matches.map { resolve(it.id) }
        val placements = plan.brackets.map(::placementsOf)
        val overall = overallPlacements(placements)
        return Resolution(
            resolved, groups.map { it.group }, placements, phaseEnds, notes,
            annulled = groups.flatMap { it.annulled }.toSet(),
            effective = groups.fold(emptyMap()) { acc, group -> acc + group.effective },
            overall = overall,
            crossGroups = bestPlaced.toMap(),
        )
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
            home == SlotState.Empty && away == SlotState.Empty ->
                ResolvedMatch(match, home, away, MatchState.VOID, vacated = isVacated(match.home) && isVacated(match.away))
            home == SlotState.Pending || away == SlotState.Pending -> ResolvedMatch(match, home, away, MatchState.WAITING)
            homeId == null || awayId == null ->
                ResolvedMatch(match, home, away, MatchState.WALKED_THROUGH, winner = homeId ?: awayId,
                    vacated = isVacated(if (homeId == null) match.home else match.away))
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
        if (slot.firstMatchOnly && !lostFirstMatch(source)) return SlotState.Empty
        return SlotState.Known(loser)
    }

    private fun lostFirstMatch(source: ResolvedMatch): Boolean {
        val origin = if (source.home.participantId == source.loser) source.match.home else source.match.away
        val before = (origin as? Slot.WinnerOf)?.let { resolve(it.matchId) }
        return before == null || before.state == MatchState.WALKED_THROUGH
    }

    /** Para uma vaga VAZIA: viria alguém, se um resultado não a tivesse esvaziado? Bye não conta. */
    private fun isVacated(slot: Slot): Boolean = when (slot) {
        Slot.Bye, is Slot.Participant -> false
        is Slot.WinnerOf -> resolve(slot.matchId).let { source ->
            source.state == MatchState.DONE || isVacated(source.match.home) || isVacated(source.match.away)
        }
        is Slot.LoserOf -> resolve(slot.matchId).let { source ->
            when {
                source.state != MatchState.DONE -> source.vacated
                source.loser == null -> true
                slot.firstMatchOnly && !lostFirstMatch(source) -> false
                else -> slot.playedOnly && source.report?.ending?.removesLoser == true
            }
        }
        is Slot.GroupPlace -> plan.groups.first { it.index == slot.group }.let { group ->
            group.participants.any { it in context.out } || group.places?.getOrNull(slot.place - 1)?.let(::isVacated) ?: true
        }
        // Byes de montagem são `Slot.Bye`: linha vazia aqui é classificado que faltou.
        is Slot.BestPlaced, is Slot.CrossingLine -> true
    }

    // ---- Grupos -------------------------------------------------------------------------------

    private fun resolveGroup(group: PlanGroup): GroupData {
        val games = groupMatches[group.index].orEmpty()
        val rules = context.rules
        fun removedBy(policy: AbsencePolicy): Set<Long> = games
            .mapNotNull { reports[it.id]?.takeIf { r -> r.ending.removesLoser && rules.policyFor(r.ending) == policy }?.let { r -> it to r } }
            .flatMap { (match, report) ->
                val (home, away) = resolve(match.id).let { it.home.participantId to it.away.participantId }
                listOfNotNull(home.takeIf { report.winner != Side.A }, away.takeIf { report.winner != Side.B })
            }.toSet()
        val annulled = removedBy(AbsencePolicy.ANNUL_ALL)
        val turned = removedBy(AbsencePolicy.REVERT_ALL)
        var complete = true
        val dropped = mutableSetOf<String>()
        val reported = HashMap<String, Encounter>()
        val counted = mutableListOf<String>()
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
                report != null -> encounterOf(home, away, report).also { reported[game.id] = it }
                home in annulled || away in annulled -> null.also { dropped += game.id }
                home in turned || away in turned ->
                    Encounter(listOf(home), listOf(away), if (home in turned) Side.B else Side.A, ending = MatchEnding.WALKOVER)
                        .also { dropped += game.id }
                else -> null.also { complete = false }
            }?.also { counted += game.id }
        }
        val engine = RankingEngine(
            RankingInput(
                participants = group.participants,
                encounters = encounters,
                seed = SeededRandom.derive(context.seed, group.index + 1),
                pointsAdjustment = context.pointsAdjustment,
                externalRank = context.externalRank,
                manualOrder = context.manualOrder,
                out = context.out,
                placeOnlyWhoPlayed = context.placeOnlyWhoPlayed && !complete,
            ),
            rules,
        )
        val rows = engine.run()
        val effective = reported.mapValues { engine.effective(it.value) }
        return GroupData(
            ResolvedGroup(group.index, rows, complete, counted), RankedGroup(rows, encounters),
            annulled = dropped + effective.filterValues { it == null }.keys, effective = effective,
        )
    }

    private fun encounterOf(home: Long, away: Long, report: MatchReport) = Encounter(
        sideA = listOf(home),
        sideB = listOf(away),
        winner = report.winner,
        sheet = report.countedSheet,
        ending = report.ending,
        cardsA = report.cardsA,
        cardsB = report.cardsB,
        partial = report.sheet.takeIf { report.ending == MatchEnding.RETIREMENT && report.standingSheet != null },
    )

    private fun groupPlace(slot: Slot.GroupPlace): SlotState {
        val position = plan.groups.indexOfFirst { it.index == slot.group }
        require(position >= 0) { "Unknown group: ${slot.group}" }
        plan.groups[position].places?.let { places -> return placeByMatches(places, slot.place) }
        val group = groups[position].group
        if (!group.complete) return SlotState.Pending
        return known(group.rows.filter { !it.excluded }.getOrNull(slot.place - 1)?.participantId)
    }

    /** Grupo decidido pelos próprios jogos: quem saiu não ocupa o lugar, e os de baixo sobem. */
    private fun placeByMatches(places: List<Slot>, place: Int): SlotState {
        if (context.out.isEmpty()) return stateOf(places.getOrElse(place - 1) { Slot.Bye })
        val states = places.map(::stateOf).filter { it.participantId !in context.out }
        return if (SlotState.Pending in states.take(place)) SlotState.Pending else states.getOrElse(place - 1) { SlotState.Empty }
    }

    private fun bestPlaced(place: Int): List<Long> = bestPlaced.getOrPut(place) {
        CrossGroupTable(place, compareAcross(groups.map { it.ranked }, place), groups.flatMap { it.group.matchIds })
    }.rows.map { it.participantId }

    private fun compareAcross(ranked: List<RankedGroup>, place: Int): List<RankingRow> = CrossGroupRanking.rank(
        ranked, place, context.rules, context.cross, SeededRandom.derive(context.seed, -place), context.externalRank,
        context.pointsAdjustment, context.manualOrder,
    )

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

    private fun overallPlacements(byBracket: List<List<Placement>>): List<Placement> {
        val result = mutableListOf<Placement>()
        val placed = mutableSetOf<Long>()
        plan.brackets.forEachIndexed { position, bracket ->
            if (bracket.kind == BracketKind.CONSOLATION) return@forEachIndexed
            val entries = bracket.entries.map(::stateOf)
            val offset = placed.size
            result += byBracket[position].map { it.copy(from = it.from + offset, to = it.to + offset) }
            if (SlotState.Pending in entries) return result
            placed += entries.mapNotNull { it.participantId }
        }
        if (groups.any { !it.group.complete }) return result
        fun add(people: List<Long>) {
            if (people.isEmpty()) return
            result += Placement(placed.size + 1, placed.size + people.size, people)
            placed += people
        }
        val ordered = groups.mapIndexed { index, data ->
            // No grupo de 4 modificado, a posição vem dos jogos, não da tabela.
            val places = plan.groups[index].places?.mapNotNull { stateOf(it).participantId }.orEmpty()
            RankedGroup(data.group.rows.sortedBy { row -> places.indexOf(row.participantId).let { if (it < 0) places.size else it } }, data.ranked.encounters)
        }
        for (place in 1..(ordered.maxOfOrNull { it.rows.size } ?: 0)) {
            val compared = compareAcross(ordered, place)
            bestPlaced.getOrPut(place) { CrossGroupTable(place, compared, groups.flatMap { it.group.matchIds }) }
            val rows = compared.filter { it.participantId !in placed }
            // Quem só o sorteio separaria divide a posição.
            rows.groupBy { row -> row.explanation.lastOrNull()?.takeIf { it.metric == Metric.DRAW }?.tied ?: row.participantId }
                .values.forEach { tied -> add(tied.map { it.participantId }) }
        }
        add(groups.flatMap { it.group.rows }.map { it.participantId }.filter { it !in placed })
        return result
    }

    private fun placementsOf(bracket: PlanBracket): List<Placement> {
        val entries = bracket.entries.map(::stateOf)
        val total = entries.count { it is SlotState.Known }.takeIf { entries.none { it == SlotState.Pending } }
        val stopped = stoppedByTier(bracket)
        val tiers = bracket.tiers.mapIndexed { index, tier ->
            val arrived = tier.map(::finishers)
            if (arrived.any { it == null }) null else splitTier(tier.zip(arrived.map { it!! }), stopped[index].orEmpty())
        }
        val sizes = tiers.map { tier -> tier?.sumOf { it.size } }
        val placements = mutableListOf<Placement>()
        // Ninguém chegou ao título: as posições começam em 2 e o primeiro grupo de dois ou mais absorve a vaga.
        var vacantTitle = false
        // De cima: o campeão sai antes de a consolação acabar. De baixo: quem já caiu tem posição.
        tiers.forEachIndexed { index, tier ->
            val size = sizes[index] ?: return@forEachIndexed
            val above = sizes.take(index)
            val below = sizes.drop(index + 1)
            val first = when {
                above.none { it == null } -> 1 + above.sumOf { it!! }
                total != null && below.none { it == null } -> total - below.sumOf { it!! } - size + 1
                else -> return@forEachIndexed
            }
            var from = first
            for (people in tier!!) {
                val to = from + people.size - 1
                if (index > 0 && from == 1) vacantTitle = true
                val start = if (vacantTitle) from + 1 else from
                placements += Placement(start, maxOf(start, to), people)
                if (people.size > 1) vacantTitle = false
                if (bracket.index == 0) people.forEach { phaseEnds[it] = maxOf(if (index > 0) 2 else 1, first + size - 1) }
                from = to + 1
            }
        }
        return placements
    }

    /**
     * Quem jogou à frente de quem faltou, dentro da faixa. Só separa quando houve ausência dupla nela; aí o
     * perdedor por W.O. simples também conta como ausente.
     */
    private fun splitTier(arrived: List<Pair<Slot, List<Long>>>, stopped: List<Pair<ResolvedMatch, List<Long>>>): List<List<Long>> {
        val (missed, cancelled) = stopped.partition { (match, _) -> match.report?.ending == MatchEnding.DOUBLE_WALKOVER }
        val (absent, present) = arrived.partition { (slot, _) ->
            missed.isNotEmpty() && loserOf(slot)?.let { resolve(it).report?.ending } == MatchEnding.WALKOVER
        }
        return listOf(
            present.flatMap { it.second } + cancelled.flatMap { it.second },
            absent.flatMap { it.second } + missed.flatMap { it.second },
        ).filter { it.isNotEmpty() }
    }

    /**
     * Ausência dupla e jogo cancelado: os dois param ali e ficam na faixa de quem perde aquele jogo. Se o
     * perdedor ainda jogaria (chave de perdedores, disputa de colocação), vale a faixa de quem perde também os
     * seguintes.
     */
    private fun stoppedByTier(bracket: PlanBracket): Map<Int, List<Pair<ResolvedMatch, List<Long>>>> {
        val tierOf = bracket.tiers.flatMapIndexed { index, tier -> tier.filterIsInstance<Slot.LoserOf>().map { it.matchId to index } }.toMap()
        val own = plan.matches.filter { it.bracket == bracket.index }
        fun exitOf(id: String): Int? = tierOf[id]
            ?: own.firstOrNull { loserOf(it.home) == id || loserOf(it.away) == id || it.playIf?.matchId == id }?.let { exitOf(it.id) }
        val result = HashMap<Int, List<Pair<ResolvedMatch, List<Long>>>>()
        for (match in own) {
            val resolved = resolve(match.id)
            if (resolved.state != MatchState.DONE || resolved.winner != null) continue
            val tier = exitOf(match.id) ?: continue
            result[tier] = result[tier].orEmpty() + (resolved to listOfNotNull(resolved.home.participantId, resolved.away.participantId))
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
