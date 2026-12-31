package br.com.codecacto.kmplib.tournament.engine

/**
 * Placares prontos por esporte. **NÃO CONFERIDO** no KDoc = não lemos o regulamento oficial da
 * modalidade: não anuncie como "regra oficial" antes de confirmar com a confederação.
 */
object ScoringPresets {
    // ---- Beach tennis -------------------------------------------------------------------------

    /** Grupo amador: 1 set até 6, tie-break 7 em 6 a 6, sem vantagem. CBT-BT 2026, item 13. */
    val BEACH_TENNIS_GROUP = ScoringRules.GameSets(noAd = true)

    /** Eliminatória amadora: 2 sets até 4 com tie-break em **3 a 3**, super tie-break 10. CBT-BT 2026, item 13. */
    val BEACH_TENNIS_SHORT_SETS =
        ScoringRules.GameSets(setsToWin = 2, gamesPerSet = 4, tieBreakAt = 3, superTieBreakPoints = 10, noAd = true)

    /** Profissional: melhor de 3 até 6, super tie-break 10. CBT-BT 2026, item 13; ITF. */
    val BEACH_TENNIS_PRO = ScoringRules.GameSets(setsToWin = 2, superTieBreakPoints = 10, noAd = true)

    /** Set profissional até 8, tie-break em 8 a 8. FPT-BT 2025, 10.1. */
    val BEACH_TENNIS_PRO_SET = ScoringRules.GameSets(gamesPerSet = 8, noAd = true)

    // ---- Tênis --------------------------------------------------------------------------------

    /** 2 sets e super tie-break 10. CBT infantojuvenil 2026, 14; FPT 2026, 10.2. */
    val TENNIS = ScoringRules.GameSets(setsToWin = 2, superTieBreakPoints = 10)

    /** Sets até 4 com tie-break em **4 a 4** e super tie-break 10. FPT 2026, 10.3. */
    val TENNIS_SHORT = ScoringRules.GameSets(setsToWin = 2, gamesPerSet = 4, superTieBreakPoints = 10)

    // ---- Padel --------------------------------------------------------------------------------

    /** Melhor de 3 até 6. **NÃO CONFERIDO**: é a convenção do esporte; o texto da FIP não foi obtido. */
    val PADEL = ScoringRules.GameSets(setsToWin = 2)

    /** Sets até 4, tie-break em 3 a 3, super tie-break 10. **NÃO CONFERIDO**: vem do regulamento de um evento. */
    val PADEL_SHORT =
        ScoringRules.GameSets(setsToWin = 2, gamesPerSet = 4, tieBreakAt = 3, superTieBreakPoints = 10, noAd = true)

    // ---- Vôlei, praia e futevôlei -------------------------------------------------------------

    /** Melhor de 5, 25 pontos, 5º a 15. **NÃO CONFERIDO** nas regras da FIVB/CBV: vem da Superliga C 2026. */
    val VOLLEYBALL = ScoringRules.PointSets(setsToWin = 3, pointsPerSet = 25, decidingSetPoints = 15)

    /** Melhor de 3, 25 pontos, 3º a 15. Jogos da Fenae 2026. */
    val VOLLEYBALL_AMATEUR = ScoringRules.PointSets(setsToWin = 2, pointsPerSet = 25, decidingSetPoints = 15)

    /** Melhor de 3, 21 pontos, 3º a 15. CBV e Fenae 2026. */
    val BEACH_VOLLEYBALL = ScoringRules.PointSets(setsToWin = 2, pointsPerSet = 21, decidingSetPoints = 15)

    /** Set único (28, 25, 21 ou 18 pontos). CBV vôlei de praia 2026, 2.2. */
    fun beachVolleyballSingleSet(points: Int = 21) = ScoringRules.PointSets(setsToWin = 1, pointsPerSet = points)

    /** Set único de 18. **NÃO CONFERIDO** na confederação: vem de um campeonato municipal (Arapiraca 2025). */
    val FOOTVOLLEY_GROUP = ScoringRules.PointSets(setsToWin = 1, pointsPerSet = 18)

    /** Melhor de 3 de 18, 3º a 15. **NÃO CONFERIDO** na confederação: mesma fonte municipal. */
    val FOOTVOLLEY_FINALS = ScoringRules.PointSets(setsToWin = 2, pointsPerSet = 18, decidingSetPoints = 15)

    // ---- Mesa e pickleball --------------------------------------------------------------------

    /** Melhor de 5, 11 pontos. ITTF 2026. */
    val TABLE_TENNIS = ScoringRules.PointSets(setsToWin = 3, pointsPerSet = 11)

    /** Melhor de 7, 11 pontos. ITTF 2026. */
    val TABLE_TENNIS_BEST_OF_SEVEN = ScoringRules.PointSets(setsToWin = 4, pointsPerSet = 11)

    /**
     * Melhor de 3 a 21, diferença de 2 e teto em 30 (30 a 29 vale). Regras do badminton da BWF, lei 7. **NÃO
     * CONFERIDO**: o texto da BWF não foi lido.
     */
    val BADMINTON = ScoringRules.PointSets(setsToWin = 2, pointsPerSet = 21, cap = 30)

    /** Melhor de 3 a 11. USA Pickleball 2025, 12.B. */
    val PICKLEBALL = ScoringRules.PointSets(setsToWin = 2, pointsPerSet = 11)

    /** Um game a 15 (ou 21). USA Pickleball 2025, 12.B. */
    fun pickleballSingleGame(points: Int = 15) = ScoringRules.PointSets(setsToWin = 1, pointsPerSet = points)

    // ---- Gols e pontos por tempo --------------------------------------------------------------

    /** Campo amador, 2 tempos; no mata-mata, pênaltis direto. Registro/SP e Juiz de Fora 2026. */
    fun football(minutesPerHalf: Int = 40) =
        ScoringRules.Goals(periods = 2, minutesPerPeriod = minutesPerHalf, extraMinutes = 15)

    /** Society, 2 x 25. **NÃO CONFERIDO**: 2 x 15 é o de Manaus 2026; 2 x 25 é convenção. */
    fun society(minutesPerHalf: Int = 25) = ScoringRules.Goals(periods = 2, minutesPerPeriod = minutesPerHalf)

    /** 2 x 20, prorrogação e pênaltis. **NÃO CONFERIDO** na CBFS: LNF 2025 e regulamentos municipais. */
    val FUTSAL = ScoringRules.Goals(2, 20, drawResolution = DrawResolution.EXTRA_TIME_AND_PENALTIES)

    /** 4 x 10, prorrogações de 5 até alguém vencer. FIBA 2026, art. 8. */
    val BASKETBALL = ScoringRules.Goals(
        periods = 4,
        minutesPerPeriod = 10,
        allowsDraw = false,
        drawResolution = DrawResolution.EXTRA_TIME_ONLY,
        extraPeriods = 1,
    )

    /** 2 x 30, prorrogação 2 x 5 e tiros de 7 m. **NÃO CONFERIDO**: a duração do tempo não foi lida na IHF. */
    val HANDBALL = ScoringRules.Goals(2, 30, drawResolution = DrawResolution.EXTRA_TIME_AND_PENALTIES)

    // ---- Resultado ----------------------------------------------------------------------------

    val CHESS = ScoringRules.Outcome(allowsDraw = true)

    /** Melhor de 1, 3 ou 5 mapas; o placar opcional são os mapas vencidos. */
    val E_SPORTS = ScoringRules.Outcome()
    val AMERICANO = ScoringRules.FixedTotal(24)
}

/**
 * Classificações da 1ª geração: **para torneio que já nasceu com elas**. O efeito delas não muda, nem onde o estudo de
 * 30/12/2026 achou diferença da norma (`FOOTBALL_FIFA`, `SWISS`, `BEACH_VOLLEYBALL`, `TENNIS_KIDS`, `HANDBALL_IHF`).
 * **Torneio novo usa [SportRankings].**
 *
 * A ordem de cada uma é a do documento citado; **NÃO CONFERIDO** = sem fonte
 * oficial da modalidade.
 *
 * Todas são `data class`: `RankingPresets.BEACH_TENNIS_CBT.copy(superTieBreakUnits = 1)` troca só o que
 * o regulamento do torneio muda.
 */
object RankingPresets {
    private fun all(vararg metrics: Metric) = metrics.map { Criterion(it) }
    private fun tied(vararg metrics: Metric) = metrics.map { Criterion(it, Scope.AMONG_TIED) }
    private val DIRECT = Criterion(Metric.HEAD_TO_HEAD, Scope.AMONG_TIED, onlyForTwo = true)
    private val DIRECT_ONCE = DIRECT.copy(revisited = false)
    private val WINS_ONLY = PointsTable()
    private val THREE_ONE_ZERO = PointsTable.of(3, 1, 0)

    private fun racket(vararg metrics: Metric) = RankingRules(
        points = WINS_ONLY,
        criteria = all(Metric.WINS) + DIRECT + all(*metrics),
        absence = AbsencePolicy.ANNUL_ALL,
    )

    // ---- Raquete ------------------------------------------------------------------------------

    /** CBT-BT 2026, item 16. **Padrão de beach tennis.** */
    val BEACH_TENNIS_CBT = racket(Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE, Metric.UNIT_RATIO)

    /** ITF Beach Tennis 2026: percentuais no lugar dos saldos. */
    val BEACH_TENNIS_ITF = racket(Metric.SET_RATIO, Metric.UNIT_RATIO)

    /** FCT-BT 2026, art. 50, e FPT-BT 2025, 10.2.2: só o saldo de games. */
    val BEACH_TENNIS_GAME_DIFFERENCE = racket(Metric.UNIT_DIFFERENCE)

    /** CBT infantojuvenil 2026, 13.8: games average. */
    val TENNIS_YOUTH = racket(Metric.UNIT_RATIO_BY_LOST)

    /** CBT Kids 2026, 7.6. */
    val TENNIS_KIDS = racket(Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST)

    /** FPT tênis 2026, 11.1 e 11.6: saldos antes do confronto direto; o super tie-break vale 1 game. */
    val TENNIS_FPT = RankingRules(
        points = WINS_ONLY,
        criteria = all(Metric.WINS, Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE) + DIRECT,
        absence = AbsencePolicy.ANNUL_ALL,
        superTieBreakUnits = 1,
    )

    /**
     * Padel: confronto direto e saldos. **NÃO CONFERIDO**: não há texto da FIP nem da COBRAPA; segue o
     * regulamento de um clube e a ordem da federação madrilenha.
     */
    val PADEL = racket(Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE)

    // ---- Futebol ------------------------------------------------------------------------------

    /** CBF Série A 2027, art. 15. **Padrão de futebol.** */
    val FOOTBALL_CBF = RankingRules(
        points = THREE_ONE_ZERO,
        criteria = all(Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) + DIRECT +
            all(Metric.RED_CARDS, Metric.YELLOW_CARDS),
        walkoverSheet = ScoreSheet.Goals(3, 0),
    )

    /** Society: igual à CBF, sem confronto direto. Manaus 2026, art. 9. */
    val SOCIETY = FOOTBALL_CBF.copy(
        criteria = all(
            Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.RED_CARDS, Metric.YELLOW_CARDS,
        ),
    )

    /** Fenae 2026, art. 19: confronto direto antes dos gols pró, vermelho vale 3 amarelos, W.O. 1 a 0. */
    val FOOTBALL_FENAE = FOOTBALL_CBF.copy(
        criteria = all(Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE) + DIRECT +
            all(Metric.UNITS_FOR, Metric.CARD_POINTS),
        walkoverSheet = ScoreSheet.Goals(1, 0),
    )

    /** LNF 2025. **NÃO CONFERIDO** na CBFS: é o regulamento da liga, não o da confederação. */
    val FUTSAL_LNF = FOOTBALL_CBF.copy(
        criteria = all(
            Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR,
            Metric.UNITS_AGAINST, Metric.RED_CARDS, Metric.YELLOW_CARDS,
        ),
    )

    /**
     * Entre os empatados primeiro, recomeçando a cada separação (Copa 2026). **NÃO CONFERIDO**: lido na
     * imprensa, que diverge. A conduta usa só amarelo −1 e vermelho −4.
     */
    val FOOTBALL_FIFA = RankingRules(
        points = THREE_ONE_ZERO,
        criteria = all(Metric.POINTS) + tied(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) +
            all(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.CARD_POINTS, Metric.EXTERNAL_RANK),
        afterSplit = AfterSplit.RESTART,
        walkoverSheet = ScoreSheet.Goals(3, 0),
        redWeight = 4,
    )

    // ---- Vôlei --------------------------------------------------------------------------------

    /** 3/2/1/0 por set decisivo, ausência −2. CBV Superliga C 2026, art. 26, 29 e 70. */
    val VOLLEYBALL_CBV = RankingRules(
        points = PointsTable(
            win = Ratio.of(3), tightWin = Ratio.of(2), tightLoss = Ratio.ONE, absence = Ratio.of(-2),
        ),
        criteria = all(Metric.POINTS, Metric.WINS, Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST) + DIRECT,
        walkoverSheet = ScoreSheet.sets(25 to 0, 25 to 0, 25 to 0),
    )

    /** Vitórias antes dos pontos. **NÃO CONFERIDO** na FIVB: lido por busca. */
    val VOLLEYBALL_FIVB = VOLLEYBALL_CBV.copy(
        points = VOLLEYBALL_CBV.points.copy(absence = Ratio.ZERO),
        criteria = all(Metric.WINS, Metric.POINTS, Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST) + DIRECT,
    )

    /** Melhor de 3, 3/2/1/0. Fenae 2026. **Padrão de vôlei amador.** */
    val VOLLEYBALL_AMATEUR = RankingRules(
        points = PointsTable(win = Ratio.of(3), tightWin = Ratio.of(2), tightLoss = Ratio.ONE),
        criteria = all(Metric.POINTS) + DIRECT_ONCE + tied(Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST) +
            all(Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE),
        walkoverSheet = ScoreSheet.sets(25 to 0, 25 to 0),
    )

    /**
     * 2 vitória, 1 derrota, 0 ausência, W.O. assimétrico (os pontos não jogados não entram no average de
     * quem venceu). CBV vôlei de praia 2026, anexo III.
     */
    val BEACH_VOLLEYBALL = RankingRules(
        points = PointsTable.of(2, 0, 1),
        criteria = all(Metric.POINTS, Metric.UNIT_RATIO_BY_LOST, Metric.SET_RATIO_BY_LOST, Metric.EXTERNAL_RANK),
        walkoverSheet = ScoreSheet.Totals(2, 0, 0, 0),
        walkoverLoserSheet = ScoreSheet.Totals(0, 2, 0, 42),
    )

    /** W.O. vira 18 a 0 em todos os jogos. **NÃO CONFERIDO** na confederação: Arapiraca 2025. */
    val FOOTVOLLEY = RankingRules(
        points = WINS_ONLY,
        criteria = all(Metric.WINS) + DIRECT_ONCE + all(Metric.UNIT_DIFFERENCE, Metric.UNIT_RATIO_BY_LOST),
        absence = AbsencePolicy.REVERT_ALL,
        walkoverSheet = ScoreSheet.sets(18 to 0),
    )

    // ---- Quadra, mesa e pickleball ------------------------------------------------------------

    /** FIBA 2026, apêndice D: separou alguém, recomeça com os que sobraram. */
    val BASKETBALL_FIBA = RankingRules(
        points = PointsTable.of(2, 0, 1),
        criteria = all(Metric.POINTS) + tied(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) +
            all(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.EXTERNAL_RANK),
        afterSplit = AfterSplit.RESTART,
        walkoverSheet = ScoreSheet.Goals(20, 0),
    )

    /**
     * 2/1/0. IHF; o regulamento brasileiro **NÃO** foi **CONFERIDO** (eventos escolares usam 3/1/0 ou
     * 3/2/0), nem o placar do W.O. (10 a 0 é escolha nossa).
     */
    val HANDBALL_IHF = RankingRules(
        points = PointsTable.of(2, 1, 0),
        criteria = all(Metric.POINTS) + tied(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) +
            all(Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR),
        walkoverSheet = ScoreSheet.Goals(10, 0),
    )

    /** ITTF 2026, 3.7.5: tudo entre os empatados; quem é definido sai da conta. Jogo parado no meio vale 0. */
    val TABLE_TENNIS_ITTF = RankingRules(
        points = PointsTable(win = Ratio.of(2), loss = Ratio.ONE, unfinished = Ratio.ZERO),
        criteria = all(Metric.POINTS) + tied(
            Metric.POINTS, Metric.RUBBER_RATIO, Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST,
        ),
        afterSplit = AfterSplit.RESTART,
        walkoverSheet = ScoreSheet.sets(11 to 0, 11 to 0, 11 to 0),
    )

    /** USA Pickleball 2025, 12.C.4. Quem deu W.O. não avança. */
    val PICKLEBALL_USAP = RankingRules(
        points = WINS_ONLY,
        criteria = all(Metric.WINS) + tied(Metric.WINS) + all(Metric.UNIT_DIFFERENCE) + tied(Metric.UNIT_DIFFERENCE) +
            all(Metric.DIFFERENCE_AGAINST_NEXT_ABOVE),
        absence = AbsencePolicy.ANNUL_ALL,
    )

    // ---- Suíço --------------------------------------------------------------------------------

    /** Ordem sugerida com os critérios do FIDE C.07. Sem confronto direto: raramente todos se enfrentam. */
    val SWISS = RankingRules(
        points = PointsTable(draw = Ratio.HALF),
        criteria = all(
            Metric.POINTS, Metric.BUCHHOLZ_CUT1, Metric.BUCHHOLZ, Metric.WINS, Metric.SONNEBORN_BERGER,
        ),
    )

    /** Todos contra todos do xadrez. FIDE C.07. */
    val CHESS_ROUND_ROBIN = RankingRules(
        points = PointsTable(draw = Ratio.HALF),
        criteria = all(Metric.POINTS) + tied(Metric.POINTS) + all(Metric.WINS, Metric.SONNEBORN_BERGER, Metric.KOYA),
    )

    /** Suíço de 3 vitórias ou 3 derrotas (Valve). */
    val SWISS_WITH_CUT = RankingRules(
        points = WINS_ONLY,
        criteria = all(Metric.WINS, Metric.BUCHHOLZ_DIFFERENCE, Metric.EXTERNAL_RANK),
    )

    // ---- Rodízios individuais -----------------------------------------------------------------

    /**
     * Super 8, 12 e 16: vitórias, saldo, games pró e confronto direto; W.O. anula só aquele jogo. Convenção de
     * mercado, sem norma oficial. Outra ordem de desempate: [RankingRules.withTieBreakers].
     */
    val SUPER_INDIVIDUAL = RankingRules(
        points = WINS_ONLY,
        criteria = all(Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR) + DIRECT,
        absence = AbsencePolicy.ANNUL_MATCH,
    )

    /** Americano e mexicano: pontos somados pelo atleta; quem folga leva a própria média. Convenção. */
    val AMERICANO = RankingRules(
        points = PointsTable(unitsAsPoints = true),
        criteria = all(Metric.POINTS, Metric.WINS) + DIRECT + all(Metric.UNIT_DIFFERENCE),
        absence = AbsencePolicy.ANNUL_MATCH,
        drawAsHalfWin = true,
        restCompensation = RestCompensation.OWN_AVERAGE,
    )

    /** Interclubes: confrontos, partidas, sets, games e confronto direto. Convenção. */
    val TEAM_TIES = RankingRules(
        points = WINS_ONLY,
        criteria = all(Metric.WINS, Metric.RUBBER_DIFFERENCE, Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE) + DIRECT,
    )
}

/**
 * Como comparar colocados de grupos DIFERENTES. Com grupos do mesmo tamanho vale [equalGroups]; com
 * tamanhos desiguais, saldo favorece quem jogou mais, e entra [unequalGroups] (CBT-BT 2026, item 15).
 *
 * @property discardAgainstLast nos grupos maiores, tira da conta os jogos contra os últimos, até
 *   igualar os tamanhos; aí vale [equalGroups] (Londrina 2026, 10.1).
 */
data class CrossGroupRules(
    val equalGroups: List<Metric>,
    val unequalGroups: List<Metric>,
    val discardAgainstLast: Boolean = false,
) {
    companion object {
        /** Raquete por SALDO com grupos iguais (ABTERJ). Opção do organizador: o padrão do produto é [RACKET_PERCENTAGE]. */
        val RACKET = CrossGroupRules(
            equalGroups = listOf(Metric.WINS, Metric.SET_DIFFERENCE, Metric.UNIT_DIFFERENCE),
            unequalGroups = listOf(Metric.POINTS_PERCENTAGE, Metric.SET_RATIO, Metric.UNIT_RATIO),
        )
        val TEAM = CrossGroupRules(
            equalGroups = listOf(
                Metric.POINTS, Metric.WINS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.RED_CARDS, Metric.YELLOW_CARDS,
            ),
            unequalGroups = listOf(Metric.POINTS_PERCENTAGE, Metric.UNIT_RATIO_BY_LOST),
        )

        private fun discarding(vararg metrics: Metric) = CrossGroupRules(metrics.toList(), metrics.toList(), discardAgainstLast = true)

        /** **Padrão da raquete em torneio novo:** % de vitórias, de sets e de games, com grupos iguais ou não. ABTERJ 2026 e LTA. */
        val RACKET_PERCENTAGE = listOf(Metric.POINTS_PERCENTAGE, Metric.SET_RATIO, Metric.UNIT_RATIO).let { CrossGroupRules(it, it) }

        /** Coletivos, torneio novo: nos grupos maiores saem os jogos contra o último. FIBA D.4.2, Londrina 10.1, SEEL-PA art. 16. */
        val TEAM_DISCARDING_LAST = TEAM.copy(discardAgainstLast = true)

        /** Melhores terceiros da Copa de 2026: pontos, saldo, gols, conduta e ranking. */
        val FOOTBALL_FIFA_2026 =
            discarding(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.CARD_POINTS, Metric.EXTERNAL_RANK)

        /** Basquete (FIBA D.4) e handebol (IHF): pontos, saldo e feitos. */
        val POINTS_AND_DIFFERENCE = discarding(Metric.POINTS, Metric.UNIT_DIFFERENCE, Metric.UNITS_FOR, Metric.EXTERNAL_RANK)

        /** FIBA 3x3: % de vitórias e média de pontos feitos. */
        val BASKETBALL_3X3 = listOf(Metric.POINTS_PERCENTAGE, Metric.UNITS_FOR, Metric.EXTERNAL_RANK).let { CrossGroupRules(it, it) }

        /** Pontos, vitórias, average de sets e de pontos. */
        val VOLLEYBALL = discarding(Metric.POINTS, Metric.WINS, Metric.SET_RATIO_BY_LOST, Metric.UNIT_RATIO_BY_LOST)

        /** CBV vôlei de praia 2026: pontos average, sets average e ranking de entrada. */
        val BEACH_VOLLEYBALL =
            discarding(Metric.POINTS, Metric.UNIT_RATIO_BY_LOST, Metric.SET_RATIO_BY_LOST, Metric.EXTERNAL_RANK)
    }
}

/** Um grupo já classificado, para comparar com os outros. */
data class RankedGroup(val rows: List<RankingRow>, val encounters: List<Encounter>)

object CrossGroupRanking {

    /**
     * Ordena os colocados [place] de cada grupo. Grupo com menos gente que [place] não entra. Quem saiu
     * ([RankingRow.excluded]) e quem está sem posição ([RankingRow.unplaced]) não ocupa lugar nem aparece.
     * O participante volta com a [RankingRow] recalculada para a comparação (e a explicação dela). Os índices de jogo da
     * explicação são da lista `groups.flatMap { it.encounters }`; os descartados aparecem em [RankingRow.ignored].
     *
     * @param manualOrder sorteio feito pelo organizador entre grupos.
     */
    fun rank(
        groups: List<RankedGroup>,
        place: Int,
        rules: RankingRules,
        cross: CrossGroupRules,
        seed: Long = 0,
        externalRank: Map<Long, Int> = emptyMap(),
        pointsAdjustment: Map<Long, Int> = emptyMap(),
        manualOrder: List<Long> = emptyList(),
    ): List<RankingRow> {
        require(place >= 1) { "place starts at 1" }
        val standing = groups.map { group -> group.rows.filter { !it.excluded && !it.unplaced } }
        val placed = standing.mapNotNull { it.getOrNull(place - 1)?.participantId }
        val sizes = standing.filter { it.size >= place }.map { it.size }
        val smallest = sizes.minOrNull() ?: 0
        val equal = sizes.toSet().size <= 1
        val encounters = groups.flatMap { it.encounters }
        val discarded = buildSet {
            var first = 0
            groups.forEachIndexed { index, group ->
                if (cross.discardAgainstLast && !equal) {
                    val dropped = standing[index].drop(maxOf(smallest, place)).map { it.participantId }.toSet()
                    group.encounters.forEachIndexed { game, e -> if ((e.sideA + e.sideB).any { it in dropped }) add(first + game) }
                }
                first += group.encounters.size
            }
        }
        val metrics = if (equal || cross.discardAgainstLast) cross.equalGroups else cross.unequalGroups
        return Ranking.compute(
            RankingInput(
                placed, encounters, seed, pointsAdjustment.filterKeys { it in placed }, externalRank, manualOrder, discarded = discarded,
            ),
            rules.copy(criteria = metrics.map { Criterion(it) }),
        )
    }
}
