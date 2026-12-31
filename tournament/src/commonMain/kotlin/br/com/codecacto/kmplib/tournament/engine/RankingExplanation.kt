package br.com.codecacto.kmplib.tournament.engine

/** De onde vem uma parcela. */
enum class ParcelKind {
    GAME,

    /** Punição ou bônus ([RankingInput.pointsAdjustment]). */
    ADJUSTMENT,

    /** Compensação da folga no americano. */
    REST,
}

/**
 * Um pedaço do número mostrado: saldo +2 = 6-2 e 4-6. A soma das [value] dá o total; quando há [base], o total é a soma
 * das [value] dividida pela soma das [base] (razões e médias por jogo). Só entram as com [counted].
 *
 * @property game índice em [RankingInput.encounters]; nulo quando não é de jogo.
 * @property won e [lost] sets, games, pontos ou partidas do jogo, conforme o critério. Zero quando ele não os usa.
 * @property sheet placar que a classificação usou, visto por este participante.
 * @property ending como o jogo terminou.
 * @property assigned o placar foi atribuído pela regra (W.O. ou jogo revertido), não jogado.
 * @property counted falso = descartada (o pior adversário do Buchholz).
 */
data class Parcel(
    val game: Int?,
    val value: Ratio,
    val base: Ratio? = null,
    val won: Int = 0,
    val lost: Int = 0,
    val sheet: ScoreSheet? = null,
    val ending: MatchEnding = MatchEnding.NORMAL,
    val assigned: Boolean = false,
    val counted: Boolean = true,
    val kind: ParcelKind = ParcelKind.GAME,
)

/**
 * A conta de um participante NESTE critério, só com os jogos que ele considera: em [Scope.AMONG_TIED], os jogos entre os
 * empatados. "3 pontos em 1 jogo". Não use os totais de [RankingRow] ao lado de um critério: são de todos os jogos.
 *
 * @property sum soma do critério (pontos, vitórias, saldo…), com ajuste e folga quando entram.
 * @property games quantos jogos entraram.
 * @property divisor por quanto a soma foi dividida; nulo = o valor é a própria soma. O valor do critério já é a média ou razão.
 */
data class Tally(val sum: Ratio, val games: Int, val divisor: Ratio? = null)

/**
 * Critério olhado e que não separou ninguém: "iguais em pontos, vitórias e saldo". NÃO decidiu nada.
 *
 * @property index posição em [RankingRules.criteria]. O mesmo [metric] pode aparecer duas vezes na regra, com [scope]
 *   diferente: ordene as linhas por aqui, nunca pelo nome.
 * @property tallies a conta de cada um; na média, valores iguais podem vir de somas diferentes.
 */
data class EqualCriterion(
    val metric: Metric,
    val scope: Scope,
    val value: Ratio,
    val perMatch: Boolean = false,
    val index: Int = 0,
    val tallies: Map<Long, Tally> = emptyMap(),
)

enum class SkipReason {
    /** O confronto direto só vale entre dois; aqui são três ou mais. */
    ONLY_FOR_TWO,

    /** O critério é de outra quantidade de empatados ([Criterion.tiedCount]). */
    OTHER_TIE_SIZE,

    /** Os dois não se enfrentaram (ou só jogaram como parceiros). */
    NOT_PLAYED,

    /** Ninguém do bloco está no ranking de fora. */
    NO_RANKING,
}

/** @property index posição em [RankingRules.criteria]: junte com [TieStep.equal] e ordene por aqui. */
data class SkippedCriterion(val metric: Metric, val scope: Scope, val reason: SkipReason, val index: Int = 0)

/** Por que os valores são média por jogo. */
enum class AverageReason {
    /** O regulamento sempre compara por média. */
    RULE,

    /** Um jogo foi cancelado e alguém ficou com jogos a menos. */
    CANCELLED_GAME,

    /** Alguém faltou no rodízio, e o jogo foi anulado para os outros. */
    ABSENCE,

    /** Alguém jogou menos que os outros (folgas). */
    UNEVEN_GAMES,
}

/**
 * Um passo que SEPAROU alguém: neste critério, estes participantes estavam empatados e estes foram os valores. A tela
 * escreve a frase; o motor só entrega os dados.
 *
 * @property values o valor de todos os que estavam empatados ([tied]). Em razão pode vir [Ratio.NONE] (`isNone`): nada
 *   ganho nem perdido, sempre o último.
 * @property perMatch os valores são média por jogo; [averageReason] diz por quê.
 * @property opening é o critério que abre a tabela (pontos ou vitórias): **não é desempate**, não o cite como tal.
 * @property groups como o bloco ficou, do melhor para o pior; grupo com mais de um segue empatado.
 * @property parcels os jogos que formam o número de cada um. Vazio no sorteio e no ranking de fora.
 * @property equal critérios olhados desde o passo anterior sem separar ninguém. Não repete o critério (mesmo [metric] e [scope])
 *   que já apareceu num passo anterior, separando alguém ou não, e que entre os que sobraram dá a mesma conta.
 * @property skipped critérios pulados desde o passo anterior, e por quê.
 * @property directBy no confronto direto, o que decidiu: `WINS`, `SET_DIFFERENCE` ou `UNIT_DIFFERENCE` dos jogos entre os dois.
 * @property partnerGames no confronto direto do rodízio, os jogos em que os dois foram parceiros: não contam.
 * @property manual a ordem veio do organizador ([RankingInput.manualOrder]), não do sorteio da semente.
 * @property index posição em [RankingRules.criteria]; o sorteio vem depois do último.
 * @property tallies soma, jogos e divisor de cada um neste critério. Vazio no sorteio e no ranking de fora.
 */
data class TieStep(
    val metric: Metric,
    val scope: Scope,
    val values: Map<Long, Ratio>,
    val perMatch: Boolean = false,
    val opening: Boolean = false,
    val groups: List<List<Long>> = emptyList(),
    val parcels: Map<Long, List<Parcel>> = emptyMap(),
    val equal: List<EqualCriterion> = emptyList(),
    val skipped: List<SkippedCriterion> = emptyList(),
    val directBy: Metric? = null,
    val partnerGames: List<Int> = emptyList(),
    val manual: Boolean = false,
    val averageReason: AverageReason? = null,
    val index: Int = 0,
    val tallies: Map<Long, Tally> = emptyMap(),
) {
    val tied: Set<Long> get() = values.keys

    /** Quem continuou empatado com [id] depois deste passo. */
    fun stillTiedWith(id: Long): List<Long> = groups.firstOrNull { id in it }.orEmpty() - id

    /** Quem este passo separou de [id]. */
    fun separatedFrom(id: Long): List<Long> = groups.filter { id !in it }.flatten()
}

/**
 * O colocado imediatamente acima ou abaixo, e o que separou os dois.
 *
 * @property step índice em [RankingRow.explanation].
 * @property opening não houve empate entre eles: um tem mais pontos (ou vitórias) que o outro.
 * @property games os jogos entre os dois que contaram para OS DOIS, vistos pelo dono da linha: os mesmos nas duas linhas. No
 *   rodízio, o jogo a que um deles faltou não está aqui (está em [RankingRow.ignored] do outro). Vazio se não sobrou nenhum.
 * @property directWinner quem levou a melhor nesses jogos. Em [RankingRow.above], igual ao dono da linha = **venceu quem
 *   ficou acima dele**. Nulo = não se enfrentaram ou ficou tudo igual.
 */
data class Neighbour(
    val participantId: Long,
    val step: Int,
    val metric: Metric,
    val scope: Scope,
    val own: Ratio,
    val other: Ratio,
    val perMatch: Boolean,
    val opening: Boolean,
    val games: List<Parcel> = emptyList(),
    val directWinner: Long? = null,
)

enum class UnusedDirectReason {
    /** Eram três ou mais empatados: o confronto direto só vale entre dois. */
    MORE_THAN_TWO_TIED,

    /** Um critério que vem antes no regulamento já separou os dois. */
    LATER_IN_RULE,

    /** Restaram só os dois, mas o regulamento não volta ao confronto direto. */
    NOT_REVISITED,
    NOT_IN_RULE,
}

/**
 * [winner] levou a melhor nos jogos entre os dois e mesmo assim ficou ABAIXO de [loser], com quem empatou no critério que
 * abre a tabela. É a reclamação mais provável: a frase precisa dizer.
 *
 * @property games os jogos entre eles, vistos por [winner].
 * @property directBy o que lhe deu a vantagem: vitórias, saldo de sets ou de games desses jogos.
 * @property decidedBy critério que separou os dois.
 * @property equalAmong a regra olhou os jogos entre estes empatados (os dois incluídos), ali eles terminaram iguais nos
 *   critérios dela, e o que separou foi um critério GERAL: "nos jogos entre os três ficaram iguais; o que separou foi
 *   [decidedBy]". Vazio = não foi isso. Se o [TieStep.scope] do passo que os separou é [Scope.AMONG_TIED], foram os próprios
 *   jogos entre os empatados que decidiram ("nos jogos entre os três, fulano teve saldo melhor"); senão, vale [reason].
 */
data class UnusedDirect(
    val winner: Long,
    val loser: Long,
    val games: List<Parcel>,
    val directBy: Metric,
    val reason: UnusedDirectReason,
    val decidedBy: Metric,
    val equalAmong: Set<Long> = emptySet(),
)

enum class IgnoredReason {
    /** O jogo foi cancelado. */
    CANCELLED,

    /** Alguém do jogo saiu, e a regra anula os jogos dele. */
    PARTICIPANT_OUT,

    /** Alguém faltou a este jogo, e só ele é anulado. */
    ABSENCE,

    /** Descartado para igualar grupos de tamanhos diferentes: era contra o último do grupo maior. */
    AGAINST_LAST,
}

/** Jogo que não contou para este participante. [because] = quem saiu ou faltou. */
data class IgnoredGame(val game: Int, val reason: IgnoredReason, val because: Set<Long> = emptySet())
