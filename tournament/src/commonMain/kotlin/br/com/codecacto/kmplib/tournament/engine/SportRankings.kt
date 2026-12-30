package br.com.codecacto.kmplib.tournament.engine

/**
 * Regra de classificação por esporte para TORNEIO NOVO (edição [RankingEdition.REVISED]).
 *
 * Fontes: estudos de 30/12/2026, com 54 grupos resolvidos à mão que são testes permanentes desta lib. **NÃO CONFERIDO** =
 * não há norma lida da modalidade. O placar do W.O. é o do formato mais comum; com outro formato, use
 * [RankingRules.withAbsence] com [ScoringRules.walkoverSheet].
 *
 * Comparação entre grupos: a [CrossGroupRules] do esporte. Grupo de tamanho diferente já vem resolvido nela.
 */
object SportRankings {
    private fun all(vararg metrics: Metric) = metrics.map { Criterion(it) }
    private fun tied(vararg metrics: Metric) = metrics.map { Criterion(it, Scope.AMONG_TIED) }
    private fun once(vararg metrics: Metric) = metrics.map { Criterion(it, restarts = false) }
    private val DIRECT = Criterion(Metric.HEAD_TO_HEAD, Scope.AMONG_TIED, onlyForTwo = true)
    private val WINS_ONLY = PointsTable()
    private val SIX_LOVE = ScoreSheet.sets(6 to 0, 6 to 0)

    // ---- Raquete: dois empatados, confronto direto; W.O. anula todos os jogos do ausente ------------

    private fun racket(tieBreakers: List<Criterion>, superTieBreakUnits: Int = 0) = RankingRules(
        points = WINS_ONLY,
        criteria = all(Metric.WINS) + DIRECT + tieBreakers,
        absence = AbsencePolicy.ANNUL_ALL,
        superTieBreakUnits = superTieBreakUnits,
        edition = RankingEdition.REVISED,
    )

    /**
     * Vitórias, direto (dois), saldo de sets, saldo de games, aproveitamento de games, sorteio; restando dois, direto.
     * CBT-BT 2026, item 16. A CBT só escreve "três"; para quatro ou mais, a mesma lista é convenção. Quantos games vale o
     * super tie-break ela não diz: 1 set e 0 game é FCT, FPT-PR e Vita.
     */
    val BEACH_TENNIS = racket(all(Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE, Metric.UNIT_RATIO))

    /** ITF Beach Tennis Tour 2026: % de sets, % de games, em todos os jogos do grupo. */
    val BEACH_TENNIS_ITF = racket(all(Metric.SET_RATIO, Metric.UNIT_RATIO))

    /** Só o saldo de games: FCT (SC) 2026, art. 50; FPT (SP) 2025, 10.2.2; Circuito Vita. */
    val BEACH_TENNIS_GAME_DIFFERENCE = racket(all(Metric.UNIT_DIFFERENCE))

    /** FPT-PR 2022, art. 8: saldo de games e soma dos aproveitamentos de cada jogo. */
    val BEACH_TENNIS_PARANA = racket(all(Metric.UNIT_DIFFERENCE, Metric.UNIT_RATIO_SUM))

    /** ABTERJ (RJ) 2026, 2.11: % de sets, % de games, ranking antes do sorteio. */
    val BEACH_TENNIS_ABTERJ = racket(all(Metric.SET_RATIO, Metric.UNIT_RATIO, Metric.EXTERNAL_RANK))

    /** Ordem da CBT com o super tie-break valendo 1 set e 1 game (ITF Juniors, FPT e LTA). */
    val TENNIS = racket(all(Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE, Metric.UNIT_RATIO), superTieBreakUnits = 1)

    /** ITF Juniors 2026, reg. 57: % de sets, % de games, ranking. */
    val TENNIS_ITF = racket(all(Metric.SET_RATIO, Metric.UNIT_RATIO, Metric.EXTERNAL_RANK), superTieBreakUnits = 1)

    /** CBT infantojuvenil 2026, 13.8: games ganhos ÷ perdidos. */
    val TENNIS_YOUTH = racket(all(Metric.UNIT_RATIO_BY_LOST), superTieBreakUnits = 1)

    /** CBT Kids 2026, 7.6 a 7.10: ganhos ÷ perdidos, zero vale 1; W.O. mantém o que foi jogado e o resto vira 6/0 6/0. */
    val TENNIS_KIDS = racket(all(Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST), superTieBreakUnits = 1)
        .copy(absence = AbsencePolicy.STANDARD_SCORE, walkoverSheet = SIX_LOVE, zeroAsOne = true)

    /** FPT (SP) abertos 2026, item 11: os saldos vêm ANTES do confronto direto, mesmo com dois empatados. */
    val TENNIS_FPT = racket(emptyList(), superTieBreakUnits = 1)
        .copy(criteria = all(Metric.WINS, Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE) + DIRECT)

    /** Saldos em todos os jogos do grupo, como no beach tennis. **NÃO CONFERIDO** na COBRAPA. */
    val PADEL = BEACH_TENNIS

    /** FIP Promises Tour 2026, 4.2.1: saldos só dos jogos entre os empatados; ausência vale 6/0 6/0. */
    val PADEL_FIP = racket(tied(Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE))
        .copy(absence = AbsencePolicy.STANDARD_SCORE, walkoverSheet = SIX_LOVE)

    /**
     * USA Pickleball 2026, 15.B.4: retrospecto entre os empatados, saldo geral, saldo entre eles, saldo contra o próximo
     * acima e total de pontos. Desistência ou W.O. anula tudo. Aqui "sets" são os games e "unidades", os pontos.
     */
    val PICKLEBALL = racket(emptyList()).copy(
        criteria = all(Metric.WINS) + tied(Metric.WINS) + all(Metric.UNIT_DIFFERENCE) + tied(Metric.UNIT_DIFFERENCE) +
            all(Metric.DIFFERENCE_AGAINST_NEXT_ABOVE, Metric.UNITS_FOR),
    )

    /** ITTF 2026, 3.7.5: 2/1/0 e razões só entre os empatados; definido alguém, a conta recomeça sem ele. */
    val TABLE_TENNIS = RankingRules(
        points = PointsTable(win = Ratio.of(2), loss = Ratio.ONE, unfinished = Ratio.ZERO),
        criteria = all(Metric.POINTS) + tied(Metric.POINTS, Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST),
        afterSplit = AfterSplit.RESTART,
        walkoverSheet = ScoreSheet.sets(11 to 0, 11 to 0, 11 to 0),
        edition = RankingEdition.REVISED,
    )

    /** BWF 16.2 (texto de 2020; o de 2026 não foi lido): saldo de games e saldo de pontos. */
    val BADMINTON = racket(all(Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE))

    /** WSF V10.3.1, P9 (regra de equipes, sem as partidas). */
    val SQUASH = BADMINTON

    // ---- Esportes de gol ----------------------------------------------------------------------

    private fun team(points: PointsTable, criteria: List<Criterion>, walkover: ScoreSheet, afterSplit: AfterSplit = AfterSplit.CONTINUE) =
        RankingRules(
            points = points,
            criteria = criteria,
            afterSplit = afterSplit,
            absence = AbsencePolicy.STANDARD_SCORE,
            withdrawal = AbsencePolicy.ANNUL_ALL,
            walkoverSheet = walkover,
            keepsAnnulledCards = true,
            edition = RankingEdition.REVISED,
        )

    /**
     * Pontos, vitórias, saldo, gols, direto (só dois), vermelhos, amarelos, sorteio. CBF 2027, art. 15: não recomeça, e o
     * confronto direto não volta depois dos cartões (§ 2º, leitura literal). W.O. 3 a 0; quem SAI tem todos os jogos
     * anulados (RGC 2024, art. 73).
     */
    val FOOTBALL = team(
        PointsTable.of(3, 1, 0),
        all(Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) + DIRECT + all(Metric.RED_CARDS, Metric.YELLOW_CARDS),
        ScoreSheet.Goals(3, 0),
    )

    /** A ordem da CBF. Manaus 2026 não prevê o confronto direto. */
    val SOCIETY = FOOTBALL

    /** A ordem da CBF. **NÃO CONFERIDO** na CBFS; a LNF 2025 acaba em gols sofridos e cartões. */
    val FUTSAL = FOOTBALL

    private val FIFA_ORDER = all(Metric.POINTS) + tied(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) +
        once(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.CARD_POINTS, Metric.EXTERNAL_RANK)

    /**
     * Copa de 2026, art. 13: entre os empatados, recomeçando com quem sobra; depois, em todos os jogos, SEM recomeçar.
     * Conduta: amarelo 1, segundo amarelo 3, vermelho direto 4, amarelo e vermelho direto 5 ([Cards]).
     */
    val FOOTBALL_FIFA_2026 = team(PointsTable.of(3, 1, 0), FIFA_ORDER, ScoreSheet.Goals(3, 0), AfterSplit.RESTART).copy(redWeight = 4)

    /** FIFA 2025, art. 14; 3 pontos, 2 na prorrogação ou nos pênaltis (SEEL-PA 2026). W.O. 10 a 0. */
    val BEACH_SOCCER = FOOTBALL_FIFA_2026.copy(
        points = PointsTable(win = Ratio.of(3), penaltyWin = Ratio.of(2), extraTimeWin = Ratio.of(2)),
        walkoverSheet = ScoreSheet.Goals(10, 0),
    )

    /**
     * IHF 2024: 2/1/0; entre os empatados e depois geral. A IHF não diz se recomeça: recomeça, como a FIBA. O 10 a 0 do
     * W.O. é prática da EHF, **NÃO CONFERIDO** no texto.
     */
    val HANDBALL = team(
        PointsTable.of(2, 1, 0),
        all(Metric.POINTS) + tied(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) + all(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR),
        ScoreSheet.Goals(10, 0),
        AfterSplit.RESTART,
    )

    /** FIBA 2026, apêndice D: 2/1, 0 ao ausente, W.O. 20 a 0; definido alguém, recomeça. */
    val BASKETBALL = HANDBALL.copy(points = PointsTable.of(2, 0, 1), walkoverSheet = ScoreSheet.Goals(20, 0))

    /**
     * FIBA 3x3 2026: vitórias, direto (só vitória e derrota), média de pontos feitos, cada passo uma vez. Na média, cada
     * jogo conta até 21 pontos (D-1-2) e o W.O. sai para quem venceu e vale 0 para quem perdeu (20.2.1).
     */
    val BASKETBALL_3X3 = team(
        WINS_ONLY,
        all(Metric.WINS) + DIRECT.copy(revisited = false) + all(Metric.UNITS_FOR, Metric.EXTERNAL_RANK),
        ScoreSheet.Goals(0, 0),
    ).copy(perMatchAverage = true, walkoverInAverage = false, unitsForCap = 21, directByWinsOnly = true)

    /** Esporte sem regra própria: a ordem da CBF sem cartões. Convenção. */
    val OTHER = FOOTBALL.copy(
        criteria = all(Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) + DIRECT,
        walkoverSheet = ScoreSheet.Goals(1, 0),
    )

    // ---- Vôlei, praia e futevôlei -------------------------------------------------------------

    private val THREE_TWO_ONE = PointsTable(win = Ratio.of(3), tightWin = Ratio.of(2), tightLoss = Ratio.ONE)

    /** Melhor de 5: pontos, vitórias, sets average, pontos average, direto. CBV Superliga C 2026, art. 26 a 29. */
    val VOLLEYBALL = team(
        THREE_TWO_ONE,
        all(Metric.POINTS, Metric.WINS, Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST) + DIRECT,
        ScoreSheet.sets(25 to 0, 25 to 0, 25 to 0),
    )

    /** A anterior com os 2 pontos que a CBV tira de quem não aparece (art. 70). */
    val VOLLEYBALL_CBV = VOLLEYBALL.copy(points = THREE_TWO_ONE.copy(absence = Ratio.of(-2)))

    /** FIVB 2026, art. 8: vitórias antes dos pontos. */
    val VOLLEYBALL_FIVB = VOLLEYBALL.copy(
        criteria = all(Metric.WINS, Metric.POINTS, Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST) + DIRECT + all(Metric.EXTERNAL_RANK),
    )

    /** Melhor de 3: direto (dois); average de sets e de pontos entre os empatados; saldo de sets e pontos feitos. Fenae 2026. */
    val VOLLEYBALL_BEST_OF_THREE = team(
        THREE_TWO_ONE,
        all(Metric.POINTS) + DIRECT + tied(Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST) + all(Metric.SET_DIFFERENCE, Metric.UNITS_FOR),
        ScoreSheet.sets(25 to 0, 25 to 0),
    )

    /**
     * Dois: direto (Fenae e Londrina). Três ou mais: pontos average entre eles, depois geral. 2 pontos, 1, 0 ao ausente.
     * No W.O. o vencedor leva os sets com 0-0 e o ausente, o máximo contra ele (FIVB e CBV 2026). Na desistência o vencedor
     * leva os pontos que fez e, para quem parou, o set conta completo (informe [Encounter.partial]).
     *
     * @param setsToWin 2 no melhor de 3; 1 no set único.
     */
    fun beachVolleyball(setsToWin: Int = 2, pointsPerSet: Int = 21): RankingRules = team(
        PointsTable.of(2, 0, 1),
        all(Metric.POINTS) + DIRECT + tied(Metric.UNIT_RATIO_BY_LOST) + all(Metric.UNIT_RATIO_BY_LOST, Metric.EXTERNAL_RANK),
        ScoreSheet.Totals(setsToWin, 0, 0, 0),
    ).copy(
        walkoverLoserSheet = ScoreSheet.Totals(0, setsToWin, 0, setsToWin * pointsPerSet),
        retirementKeepsWinnerUnits = true,
    )

    val BEACH_VOLLEYBALL = beachVolleyball()

    /** FIVB Beach Pro Tour 2026: três empatados, razão ENTRE eles; dois, razão geral e só então o direto. */
    val BEACH_VOLLEYBALL_FIVB = BEACH_VOLLEYBALL.copy(
        criteria = all(Metric.POINTS) + Criterion(Metric.UNIT_RATIO_BY_LOST, Scope.AMONG_TIED, tiedCount = 3..3) +
            all(Metric.UNIT_RATIO_BY_LOST) + DIRECT + all(Metric.EXTERNAL_RANK),
    )

    /** Direto (dois), saldo, average. Com W.O. ou saída, todos os jogos do ausente viram 18 a 0 (Arapiraca 2025, de
     * set único, a única fonte; em melhor de três, [RankingRules.withScoring] dá 18 a 0 em cada set; para anular, `copy(withdrawal = AbsencePolicy.ANNUL_ALL)`). Confederação **NÃO CONFERIDA**. */
    val FOOTVOLLEY = RankingPresets.FOOTVOLLEY.copy(
        criteria = all(Metric.WINS) + DIRECT + all(Metric.UNIT_DIFFERENCE, Metric.UNIT_RATIO_BY_LOST),
        edition = RankingEdition.REVISED,
        averageWhenCancelled = true,
    )

    // ---- Rodízios, suíço e liga ---------------------------------------------------------------

    /**
     * Super 8, 12, 16 e rei da praia: vitórias, saldo, games feitos, direto (só jogos em lados OPOSTOS), sorteio. Quem sai
     * não tira vitória de ninguém: só o jogo que não aconteceu é anulado. Convenção; não há norma.
     */
    val SUPER_INDIVIDUAL = RankingPresets.SUPER_INDIVIDUAL.copy(averageWhenUneven = true, edition = RankingEdition.REVISED)

    /** Americano: pontos somados; média por jogo quando alguém jogou menos. Depois vitórias e direto. Convenção. */
    val AMERICANO = RankingPresets.AMERICANO.copy(
        criteria = all(Metric.POINTS, Metric.WINS) + DIRECT,
        restCompensation = RestCompensation.NONE,
        averageWhenUneven = true,
        averageWhenCancelled = false,
        edition = RankingEdition.REVISED,
    )

    /** Critérios do FIDE C.07 (2026), com a folga do art. 16.4. A ordem é nossa: a FIDE não recomenda nenhuma. */
    val SWISS = RankingPresets.SWISS.copy(edition = RankingEdition.REVISED, averageWhenCancelled = false)

    /** Interclubes: confrontos, partidas, sets, games e confronto direto. Quem sai tem tudo anulado. Convenção. */
    val TEAM_TIES = RankingPresets.TEAM_TIES.copy(
        withdrawal = AbsencePolicy.ANNUL_ALL,
        keepsAnnulledCards = true,
        edition = RankingEdition.REVISED,
        averageWhenCancelled = true,
    )

    /**
     * Liga em que nem todos se enfrentam: saldo, gols, vitórias e pontos dos adversários (UEFA). Pontos e W.O. são os de [sport].
     */
    fun partialLeague(sport: RankingRules = FOOTBALL): RankingRules = sport.copy(
        criteria = (
            listOf(sport.criteria.first()) + all(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.WINS, Metric.BUCHHOLZ)
            ).distinctBy { it.metric },
        afterSplit = AfterSplit.CONTINUE,
    )
}
