package br.com.codecacto.kmplib.tournament.engine

/**
 * O que um jogador fez num jogo. Entra aqui quem esteve em campo, mesmo sem gol nem cartão.
 *
 * @property goals gols a favor. Gol contra não entra.
 * @property yellow dois amarelos no mesmo jogo são a expulsão pelo segundo amarelo; não some outro vermelho.
 * @property banMatches jogos de suspensão decididos para esta expulsão. Nulo = [DisciplineRules.redBanMatches].
 */
data class PlayerSheet(
    val athleteId: Long,
    val teamId: Long,
    val goals: Int = 0,
    val yellow: Int = 0,
    val red: Int = 0,
    val banMatches: Int? = null,
) {
    init {
        require(goals >= 0 && yellow >= 0 && red >= 0 && (banMatches ?: 0) >= 0) { "player sheet must not be negative" }
    }
}

/**
 * Súmula de um jogo.
 *
 * @property phase muda quando os amarelos devem zerar (1 = grupos, 2 = mata-mata, por exemplo).
 * @property ending nulo = ainda não terminou.
 * @property absentTeams equipes que não compareceram, para [WalkoverServing.PRESENT_TEAM].
 * @property attendance a presença foi marcada: [players] tem todos os que jogaram, não só quem tem evento.
 */
data class MatchSheet(
    val matchId: String,
    val phase: Int,
    val teamIds: List<Long>,
    val ending: MatchEnding?,
    val players: List<PlayerSheet> = emptyList(),
    val absentTeams: Set<Long> = emptySet(),
    val attendance: Boolean = false,
) {
    init {
        require(players.map { it.athleteId }.toSet().size == players.size) { "an athlete must not repeat in $matchId" }
        require(players.all { it.teamId in teamIds }) { "a player's team is not in $matchId" }
    }

    /** Houve jogo em campo. */
    val isPlayed: Boolean get() = ending == MatchEnding.NORMAL || ending == MatchEnding.RETIREMENT
}

/** O jogo que terminou em W.O. (ou desclassificação) conta para cumprir a suspensão? */
enum class WalkoverServing {
    /** Não: só se cumpre em jogo realizado. */
    NEVER,

    /** Só para a equipe que compareceu ([MatchSheet.absentTeams]). */
    PRESENT_TEAM,
    ALWAYS,
}

/**
 * Suspensão automática por cartão. **NÃO CONFERIDO** em regulamento de confederação: três amarelos e um jogo são o
 * costume do futebol brasileiro, e tudo aqui é configurável.
 *
 * @property yellowsForBan amarelos, em jogos diferentes, que suspendem. Nulo = amarelo não suspende.
 * @property yellowBanMatches jogos fora por completar a série de amarelos.
 * @property redBanMatches jogos fora por expulsão. Zero = vermelho não suspende.
 * @property resetYellowsBetweenPhases ao mudar de [MatchSheet.phase], a contagem volta a zero. Suspensão já
 *   recebida continua valendo.
 * @property secondYellowSendsOff dois amarelos no jogo são uma expulsão, e não entram na contagem de amarelos.
 */
data class DisciplineRules(
    val yellowsForBan: Int? = 3,
    val yellowBanMatches: Int = 1,
    val redBanMatches: Int = 1,
    val resetYellowsBetweenPhases: Boolean = true,
    val secondYellowSendsOff: Boolean = true,
    val walkover: WalkoverServing = WalkoverServing.NEVER,
) {
    init {
        yellowsForBan?.let { requireIn("yellowsForBan", it, 1..EngineLimits.MAX_ROUNDS) }
        requireIn("yellowBanMatches", yellowBanMatches, 1..EngineLimits.MAX_ROUNDS)
        requireIn("redBanMatches", redBanMatches, 0..EngineLimits.MAX_ROUNDS)
    }

    val isOff: Boolean get() = yellowsForBan == null && redBanMatches == 0

    companion object {
        /** Esporte sem cartão: ninguém é suspenso, nem com cartão lançado por engano. */
        val NONE = DisciplineRules(yellowsForBan = null, redBanMatches = 0)
    }
}

enum class BanReason { RED_CARD, SECOND_YELLOW, YELLOW_ACCUMULATION }

/**
 * Um atleta fora de um jogo.
 *
 * @property causes jogos em que levou os cartões.
 * @property number e [of] "1º de 2 jogos".
 * @property served o jogo aconteceu e a suspensão foi cumprida nele. Falso em jogo por vir, em W.O. que não conta e
 *   quando ele jogou.
 * @property fielded estava suspenso e jogou assim mesmo: a suspensão passa para o jogo seguinte.
 */
data class Suspension(
    val matchId: String,
    val athleteId: Long,
    val teamId: Long,
    val reason: BanReason,
    val causes: List<String>,
    val number: Int,
    val of: Int,
    val served: Boolean,
    val fielded: Boolean,
)

/**
 * @property yellowsInSeries amarelos que já contam para a próxima suspensão.
 * @property oneFromBan pendurado: mais um amarelo suspende.
 * @property matchesOwed jogos de suspensão que não couberam nos jogos informados.
 */
data class CardStatus(
    val athleteId: Long,
    val teamId: Long,
    val yellow: Int,
    val red: Int,
    val yellowsInSeries: Int,
    val oneFromBan: Boolean,
    val matchesOwed: Int,
)

data class DisciplineReport(val suspensions: List<Suspension>, val athletes: List<CardStatus>) {
    fun suspendedIn(matchId: String): List<Suspension> = suspensions.filter { it.matchId == matchId }
}

object Discipline {

    /**
     * Quem está suspenso em cada jogo, e por quê. Sempre recalculado das súmulas: corrigir um cartão corrige tudo.
     *
     * @param matches os jogos da categoria na ordem em que acontecem, com os que ainda não aconteceram. Jogo do
     *   mata-mata entra quando se sabe quem joga. A suspensão ocupa os próximos jogos da equipe, um a um.
     */
    fun compute(matches: List<MatchSheet>, rules: DisciplineRules = DisciplineRules()): DisciplineReport {
        require(matches.map { it.matchId }.toSet().size == matches.size) { "matches must not repeat" }
        if (rules.isOff) return DisciplineReport(emptyList(), emptyList())
        val order = matches.withIndex().associate { it.value.matchId to it.index }
        val records = matches.flatMap { it.players }.filter { it.yellow > 0 || it.red > 0 }
            .map { it.athleteId to it.teamId }.distinct()
            .map { (athlete, team) -> CardRecord(athlete, team, rules).apply { matches.forEach(::follow) } }
        return DisciplineReport(
            records.flatMap { it.suspensions }.sortedWith(compareBy<Suspension> { order.getValue(it.matchId) }.thenBy { it.athleteId }),
            records.map { it.status() }.sortedBy { it.athleteId },
        )
    }

    private class Ban(val reason: BanReason, val causes: List<String>, val total: Int) {
        var served = 0
    }

    private class CardRecord(private val athlete: Long, private val team: Long, private val rules: DisciplineRules) {
        val suspensions = mutableListOf<Suspension>()
        private val bans = ArrayDeque<Ban>()
        private val series = mutableListOf<String>()
        private var phase: Int? = null
        private var yellow = 0
        private var red = 0

        fun follow(match: MatchSheet) {
            if (team !in match.teamIds || match.ending == MatchEnding.CANCELLED) return
            if (rules.resetYellowsBetweenPhases && phase != null && phase != match.phase) series.clear()
            phase = match.phase
            val sheet = match.players.firstOrNull { it.athleteId == athlete && it.teamId == team }
            serve(match, sheet != null)
            if (sheet != null) book(match, sheet)
        }

        private fun serve(match: MatchSheet, fielded: Boolean) {
            val ban = bans.firstOrNull() ?: return
            val counts = !fielded && when {
                match.ending == null || match.isPlayed -> true
                rules.walkover == WalkoverServing.PRESENT_TEAM -> team !in match.absentTeams
                else -> rules.walkover == WalkoverServing.ALWAYS
            }
            suspensions += Suspension(
                match.matchId, athlete, team, ban.reason, ban.causes, ban.served + 1, ban.total,
                served = counts && match.ending != null, fielded = fielded,
            )
            if (counts && ++ban.served == ban.total) bans.removeFirst()
        }

        private fun book(match: MatchSheet, sheet: PlayerSheet) {
            yellow += sheet.yellow
            red += sheet.red
            val secondYellow = rules.secondYellowSendsOff && sheet.yellow >= 2
            if (secondYellow || sheet.red > 0) {
                val reason = if (secondYellow) BanReason.SECOND_YELLOW else BanReason.RED_CARD
                val total = sheet.banMatches ?: rules.redBanMatches
                if (total > 0) bans += Ban(reason, listOf(match.matchId), total)
            }
            if (secondYellow || rules.yellowsForBan == null) return
            repeat(sheet.yellow) {
                series += match.matchId
                if (series.size == rules.yellowsForBan) {
                    bans += Ban(BanReason.YELLOW_ACCUMULATION, series.toList(), rules.yellowBanMatches)
                    series.clear()
                }
            }
        }

        fun status() = CardStatus(
            athlete, team, yellow, red, series.size,
            oneFromBan = rules.yellowsForBan != null && series.size == rules.yellowsForBan - 1,
            matchesOwed = bans.sumOf { it.total - it.served },
        )
    }
}

enum class ScorerCriterion {
    GOALS,

    /** Menos jogos disputados. Só separa se TODOS os jogos das equipes empatadas tiverem a presença marcada. */
    FEWER_MATCHES,
    FEWER_REDS,
    FEWER_YELLOWS,

    /** Equipe mais bem colocada (`teamPositions`). */
    TEAM_POSITION,
}

/** @property position dividida por quem continua empatado depois de todos os critérios. */
data class ScorerRow(
    val position: Int,
    val athleteId: Long,
    val teamId: Long,
    val goals: Int,
    val matches: Int,
    val yellow: Int,
    val red: Int,
)

/** Artilharia. */
object TopScorers {
    /** Convenção, sem norma oficial: gols, menos jogos, menos vermelhos, menos amarelos. */
    val DEFAULT_CRITERIA = listOf(
        ScorerCriterion.GOALS, ScorerCriterion.FEWER_MATCHES, ScorerCriterion.FEWER_REDS, ScorerCriterion.FEWER_YELLOWS,
    )

    /**
     * Só quem fez gol. Jogo cancelado não conta; gol de jogo em andamento conta.
     *
     * @param teamPositions colocação de cada equipe (1 = melhor), para [ScorerCriterion.TEAM_POSITION].
     */
    fun rank(
        matches: List<MatchSheet>,
        criteria: List<ScorerCriterion> = DEFAULT_CRITERIA,
        teamPositions: Map<Long, Int> = emptyMap(),
    ): List<ScorerRow> {
        val valid = matches.filter { it.ending != MatchEnding.CANCELLED }
        val rows = valid.flatMap { it.players }.groupBy { it.athleteId to it.teamId }.map { (key, sheets) ->
            ScorerRow(
                0, key.first, key.second, sheets.sumOf { it.goals }, sheets.size, sheets.sumOf { it.yellow }, sheets.sumOf { it.red },
            )
        }.filter { it.goals > 0 }
        val untracked = valid.filter { it.isPlayed && !it.attendance }.flatMap { it.teamIds }.toSet()

        fun split(block: List<ScorerRow>, index: Int): List<List<ScorerRow>> {
            if (block.size < 2 || index == criteria.size) return listOf(block)
            val criterion = criteria[index]
            if (criterion == ScorerCriterion.FEWER_MATCHES && block.any { it.teamId in untracked }) return split(block, index + 1)
            val keyed = block.groupBy { row ->
                when (criterion) {
                    ScorerCriterion.GOALS -> -row.goals
                    ScorerCriterion.FEWER_MATCHES -> row.matches
                    ScorerCriterion.FEWER_REDS -> row.red
                    ScorerCriterion.FEWER_YELLOWS -> row.yellow
                    ScorerCriterion.TEAM_POSITION -> teamPositions[row.teamId] ?: Int.MAX_VALUE
                }
            }
            return keyed.keys.sorted().flatMap { split(keyed.getValue(it), index + 1) }
        }
        val result = mutableListOf<ScorerRow>()
        if (rows.isEmpty()) return result
        for (tied in split(rows, 0)) {
            val position = result.size + 1
            result += tied.sortedBy { it.athleteId }.map { it.copy(position = position) }
        }
        return result
    }
}
