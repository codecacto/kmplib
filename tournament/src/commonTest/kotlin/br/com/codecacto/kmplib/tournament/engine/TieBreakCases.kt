package br.com.codecacto.kmplib.tournament.engine

/**
 * Grupos resolvidos À MÃO a partir das normas (estudo de desempate de 30/12/2026), independentes deste motor. **Não ajuste
 * um esperado para o teste passar.** C23 (grupos desiguais) e C28 (circuito) estão escritos em [TieBreakCasesTest].
 *
 * @property games `lado A|lado B|placar|marca`. Placar `s6-4 *10-7` = sets, com asterisco no super tie-break; `g2-1` = gols.
 *   Marca: `W` W.O. do lado B, `X` descartado, `Pa`/`Pb` pênaltis para A/B.
 * @property table `quem|vitórias|empates|derrotas||pontos|sets|games`. Campo vazio não é conferido.
 * @property decidedBy critério de cada posição (casos de raquete).
 * @property decisions entre cada posição e a seguinte: `critério|escopo|empatados|valor|valor do seguinte`.
 */
internal class TieBreakCase(
    val id: String,
    val rule: String,
    val people: List<String>,
    val games: List<String>,
    val table: List<String>,
    val order: List<String>,
    val decidedBy: List<String> = emptyList(),
    val decisions: List<String> = emptyList(),
    val draw: List<String> = emptyList(),
    val cards: List<String> = emptyList(),
    val rests: List<String> = emptyList(),
)

internal val TIE_BREAK_CASES: List<TieBreakCase> = listOf(
    TieBreakCase(
        "R01", "PADRAO", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s6-4|", "A|C|s6-3|", "D|A|s6-4|", "B|C|s6-1|",
            "B|D|s6-2|", "C|D|s6-3|",
        ),
        table = listOf(
            "A|2|0|1|||2-1|16-13", "B|2|0|1|||2-1|16-9", "C|1|0|2|||1-2|10-15", "D|1|0|2|||1-2|11-16",
        ),
        order = listOf("A", "B", "C", "D"),
        decidedBy = listOf("direto", "direto", "direto", "direto"),
    ),
    TieBreakCase(
        "R02", "PADRAO", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s6-2|", "B|C|s6-4|", "C|A|s6-4|",
        ),
        table = listOf(
            "A|1|0|1|||1-1|10-8", "B|1|0|1|||1-1|8-10", "C|1|0|1|||1-1|10-10",
        ),
        order = listOf("A", "C", "B"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames"),
    ),
    TieBreakCase(
        "R03", "PADRAO", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s6-2|", "B|C|s6-3|", "C|A|s6-4|",
        ),
        table = listOf(
            "A|1|0|1|||1-1|10-8", "B|1|0|1|||1-1|8-9", "C|1|0|1|||1-1|9-10",
        ),
        order = listOf("A", "B", "C"),
        decidedBy = listOf("saldoGames", "direto", "direto"),
    ),
    TieBreakCase(
        "R04", "PADRAO", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s6-4|", "B|C|s6-3|", "C|A|s6-2|",
        ),
        table = listOf(
            "A|1|0|1|||1-1|8-10", "B|1|0|1|||1-1|10-9", "C|1|0|1|||1-1|9-8",
        ),
        order = listOf("B", "C", "A"),
        decidedBy = listOf("direto", "direto", "saldoGames"),
    ),
    TieBreakCase(
        "R05", "PADRAO", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s6-4|", "B|C|s6-4|", "C|A|s6-4|",
        ),
        table = listOf(
            "A|1|0|1|||1-1|10-10", "B|1|0|1|||1-1|10-10", "C|1|0|1|||1-1|10-10",
        ),
        order = listOf("C", "A", "B"),
        decidedBy = listOf("sorteio", "sorteio", "sorteio"),
        draw = listOf("C", "A", "B"),
    ),
    TieBreakCase(
        "R06", "PARANA", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s6-4|", "B|C|s7-5|", "C|A|s6-4|",
        ),
        table = listOf(
            "A|1|0|1|||1-1|10-10", "B|1|0|1|||1-1|11-11", "C|1|0|1|||1-1|11-11",
        ),
        order = listOf("C", "A", "B"),
        decidedBy = listOf("somaDasRazoes", "somaDasRazoes", "somaDasRazoes"),
        draw = listOf("A", "B", "C"),
    ),
    TieBreakCase(
        "R07", "PADRAO", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s6-4|", "B|C|s6-4|", "C|A|s6-4|", "A|D|s6-4|",
            "B|D|s7-5|", "C|D|s7-5|",
        ),
        table = listOf(
            "A|2|0|1|||2-1|16-14", "B|2|0|1|||2-1|17-15", "C|2|0|1|||2-1|17-15", "D|0|0|3|||0-3|14-20",
        ),
        order = listOf("A", "B", "C", "D"),
        decidedBy = listOf("aprovGames", "direto", "direto", "vitorias"),
    ),
    TieBreakCase(
        "R08", "PADRAO", listOf("A", "B", "C", "D", "E"),
        games = listOf(
            "A|B|s6-1|", "A|C|s6-2|", "B|C|s6-4|", "B|D|s6-3|",
            "C|D|s6-3|", "C|E|s6-4|", "D|E|s6-4|", "D|A|s6-4|",
            "E|A|s6-4|", "E|B|s6-2|",
        ),
        table = listOf(
            "A|2|0|2|||2-2|20-15", "B|2|0|2|||2-2|15-19", "C|2|0|2|||2-2|18-19", "D|2|0|2|||2-2|18-20",
            "E|2|0|2|||2-2|20-18",
        ),
        order = listOf("A", "E", "C", "D", "B"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames", "saldoGames", "saldoGames"),
    ),
    TieBreakCase(
        "R09", "PADRAO", listOf("A", "B", "C", "D", "E", "F"),
        games = listOf(
            "A|B|s6-4|", "A|C|s6-3|", "D|A|s6-4|", "E|A|s6-4|",
            "A|F|s6-1|", "B|C|s6-4|", "B|D|s7-5|", "B|E|s6-3|",
            "F|B|s6-3|", "C|D|s6-4|", "C|E|s6-4|", "C|F|s6-3|",
            "D|E|s7-5|", "D|F|s6-4|", "E|F|s6-2|",
        ),
        table = listOf(
            "A|3|0|2|||3-2|26-20", "B|3|0|2|||3-2|26-24", "C|3|0|2|||3-2|25-23", "D|3|0|2|||3-2|28-26",
            "E|2|0|3|||2-3|24-25", "F|1|0|4|||1-4|16-27",
        ),
        order = listOf("A", "C", "B", "D", "E", "F"),
        decidedBy = listOf("saldoGames", "aprovGames", "aprovGames", "aprovGames", "vitorias", "vitorias"),
    ),
    TieBreakCase(
        "R10", "PADRAO", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s6-4|", "B|C|s6-3|", "C|A|s6-2|", "A|D|s6-1|",
            "B|D|s6-0|", "C|D|s6-4|",
        ),
        table = listOf(
            "A|2|0|1|||2-1|14-11", "B|2|0|1|||2-1|16-9", "C|2|0|1|||2-1|15-12", "D|0|0|3|||0-3|5-18",
        ),
        order = listOf("B", "C", "A", "D"),
        decidedBy = listOf("saldoGames", "direto", "direto", "vitorias"),
    ),
    TieBreakCase(
        "R11", "INFANTO", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s6-4|", "B|C|s6-3|", "C|A|s6-2|", "A|D|s6-1|",
            "B|D|s6-0|", "C|D|s6-4|",
        ),
        table = listOf(
            "A|2|0|1|||2-1|14-11", "B|2|0|1|||2-1|16-9", "C|2|0|1|||2-1|15-12", "D|0|0|3|||0-3|5-18",
        ),
        order = listOf("B", "A", "C", "D"),
        decidedBy = listOf("razaoGames", "razaoGames", "razaoGames", "vitorias"),
    ),
    TieBreakCase(
        "R12", "PADRAO", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s6-3|", "B|C|s6-3|", "C|A|s6-4|", "A|D|s6-4|",
            "B|D|s6-4|", "C|D|s6-0|W",
        ),
        table = listOf(
            "A|1|0|1|||1-1|10-9", "B|1|0|1|||1-1|9-9", "C|1|0|1|||1-1|9-10",
        ),
        order = listOf("A", "B", "C", "D"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames", "wo"),
    ),
    TieBreakCase(
        "R13", "PADRAO_WO", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s6-3|", "B|C|s6-3|", "C|A|s6-4|", "A|D|s6-4|",
            "B|D|s6-4|", "C|D|s6-0|W",
        ),
        table = listOf(
            "A|2|0|1|||2-1|16-13", "B|2|0|1|||2-1|15-13", "C|2|0|1|||2-1|15-10", "D|0|0|3|||0-3|8-18",
        ),
        order = listOf("C", "A", "B", "D"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames", "vitorias"),
    ),
    TieBreakCase(
        "R14", "PADRAO", listOf("A", "B", "C"),
        games = listOf(
            "C|A|s6-3|", "A|B|s6-4|", "B|C|s6-1|",
        ),
        table = listOf(
            "A|1|0|1|||1-1|9-10", "B|1|0|1|||1-1|10-7", "C|1|0|1|||1-1|7-9",
        ),
        order = listOf("B", "A", "C"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames"),
    ),
    TieBreakCase(
        "R15", "PADRAO", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s6-4 4-6 *10-7|", "B|C|s6-3 6-4|", "C|A|s7-5 3-6 *10-8|",
        ),
        table = listOf(
            "A|1|0|1|||3-3|21-20", "B|1|0|1|||3-2|22-17", "C|1|0|1|||2-3|17-23",
        ),
        order = listOf("B", "A", "C"),
        decidedBy = listOf("saldoSets", "saldoSets", "saldoSets"),
    ),
    TieBreakCase(
        "R16", "SO_GAMES", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s6-4 6-3|", "B|C|s6-0 4-6 *10-8|", "C|A|s6-4 6-4|",
        ),
        table = listOf(
            "A|1|0|1|||2-2|20-19", "B|1|0|1|||2-3|17-18", "C|1|0|1|||3-2|18-18",
        ),
        order = listOf("A", "C", "B"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames"),
    ),
    TieBreakCase(
        "R17", "SO_GAMES_1", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s6-4 6-3|", "B|C|s6-0 4-6 *10-8|", "C|A|s6-4 6-4|",
        ),
        table = listOf(
            "A|1|0|1|||2-2|20-19", "B|1|0|1|||2-3|18-18", "C|1|0|1|||3-2|18-19",
        ),
        order = listOf("A", "B", "C"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames"),
    ),
    TieBreakCase(
        "R18", "PADRAO", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s6-4 6-3|", "B|C|s6-0 4-6 *10-8|", "C|A|s6-4 6-4|",
        ),
        table = listOf(
            "A|1|0|1|||2-2|20-19", "B|1|0|1|||2-3|17-18", "C|1|0|1|||3-2|18-18",
        ),
        order = listOf("C", "A", "B"),
        decidedBy = listOf("saldoSets", "saldoSets", "saldoSets"),
    ),
    TieBreakCase(
        "R19", "SEGUNDOS", listOf("X", "Y", "Z"),
        games = listOf(
            "X|x1|s6-2|", "x2|X|s6-4|", "Z|z1|s6-4|", "z2|Z|s7-5|",
            "Y|y1|s6-1|", "Y|y2|s6-4|", "y3|Y|s6-3|",
        ),
        table = listOf(
            "X|1|0|1|||1-1|10-8", "Z|1|0|1|||1-1|11-11", "Y|2|0|1|||2-1|15-11",
        ),
        order = listOf("Y", "X", "Z"),
        decidedBy = listOf("aprovSets", "aprovGames", "aprovGames"),
        draw = listOf("X", "Y", "Z"),
    ),
    TieBreakCase(
        "R20", "SEGUNDOS", listOf("X", "Y", "Z"),
        games = listOf(
            "X|x1|s6-2|", "x2|X|s6-4|", "Z|z1|s6-4|", "z2|Z|s7-5|",
            "Y|y1|s6-1|X", "Y|y2|s6-4|", "y3|Y|s6-3|",
        ),
        table = listOf(
            "X|1|0|1|||1-1|10-8", "Z|1|0|1|||1-1|11-11", "Y|1|0|1|||1-1|9-10",
        ),
        order = listOf("X", "Z", "Y"),
        decidedBy = listOf("aprovGames", "aprovGames", "aprovGames"),
        draw = listOf("X", "Y", "Z"),
    ),
    TieBreakCase(
        "R21", "FIP", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s6-4 6-4|", "B|C|s6-4 6-4|", "C|A|s6-4 6-3|", "A|D|s6-0 6-0|",
            "B|D|s6-4 6-4|", "C|D|s6-4 6-4|",
        ),
        table = listOf(
            "A|2|0|1|||4-2|31-20", "B|2|0|1|||4-2|32-28", "C|2|0|1|||4-2|32-27", "D|0|0|3|||0-6|16-36",
        ),
        order = listOf("C", "B", "A", "D"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames", "vitorias"),
    ),
    TieBreakCase(
        "R22", "PADRAO", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s6-4 6-4|", "B|C|s6-4 6-4|", "C|A|s6-4 6-3|", "A|D|s6-0 6-0|",
            "B|D|s6-4 6-4|", "C|D|s6-4 6-4|",
        ),
        table = listOf(
            "A|2|0|1|||4-2|31-20", "B|2|0|1|||4-2|32-28", "C|2|0|1|||4-2|32-27", "D|0|0|3|||0-6|16-36",
        ),
        order = listOf("A", "C", "B", "D"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames", "vitorias"),
    ),
    TieBreakCase(
        "R23", "ITTF", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s1-0 1-0 0-1 0-1 0-1|", "A|C|s0-1 0-1 0-1|", "A|D|s1-0 0-1 0-1 0-1|", "B|C|s1-0 1-0 1-0 0-1 0-1|",
            "B|D|s1-0 1-0 0-1 0-1 0-1|", "C|D|s1-0 1-0 1-0 0-1|",
        ),
        table = listOf(
            "A|0|0|3|||3-9|3-9", "B|2|0|1|||8-7|8-7", "C|2|0|1|||8-4|8-4", "D|2|0|1|||7-6|7-6",
        ),
        order = listOf("C", "B", "D", "A"),
        decidedBy = listOf("razaoSets", "razaoSets", "razaoSets", "vitorias"),
    ),
    TieBreakCase(
        "R24", "BWF", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s21-15 21-18|", "B|C|s21-19 21-17|", "C|A|s21-16 21-19|",
        ),
        table = listOf(
            "A|1|0|1|||2-2|77-75", "B|1|0|1|||2-2|75-78", "C|1|0|1|||2-2|78-77",
        ),
        order = listOf("A", "C", "B"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames"),
    ),
    TieBreakCase(
        "R25", "USAP", listOf("A", "B", "C"),
        games = listOf(
            "A|B|s15-9|", "B|C|s15-12|", "C|A|s15-11|",
        ),
        table = listOf(
            "A|1|0|1|||1-1|26-24", "B|1|0|1|||1-1|24-27", "C|1|0|1|||1-1|27-26",
        ),
        order = listOf("A", "C", "B"),
        decidedBy = listOf("saldoGames", "saldoGames", "saldoGames"),
    ),
    TieBreakCase(
        "R26", "FPT_TENIS", listOf("A", "B", "C", "D"),
        games = listOf(
            "A|B|s6-4|", "A|C|s6-3|", "D|A|s6-4|", "B|C|s6-1|",
            "B|D|s6-2|", "C|D|s6-3|",
        ),
        table = listOf(
            "A|2|0|1|||2-1|16-13", "B|2|0|1|||2-1|16-9", "C|1|0|2|||1-2|10-15", "D|1|0|2|||1-2|11-16",
        ),
        order = listOf("B", "A", "C", "D"),
        decidedBy = listOf("saldoGames", "saldoGames", "direto", "direto"),
    ),
    TieBreakCase(
        "C01", "CBF", listOf("Ipê", "Aroeira", "Cedro", "Jatobá", "Angico"),
        games = listOf(
            "Ipê|Aroeira|g1-1|", "Ipê|Cedro|g2-1|", "Jatobá|Ipê|g2-0|", "Angico|Ipê|g1-0|",
            "Aroeira|Cedro|g0-0|", "Aroeira|Jatobá|g1-1|", "Aroeira|Angico|g2-2|", "Jatobá|Cedro|g1-0|",
            "Jatobá|Angico|g1-0|", "Angico|Cedro|g1-0|",
        ),
        table = listOf(
            "Jatobá|3|1|0||10||5-1", "Angico|2|1|1||7||4-3", "Ipê|1|1|2||4||3-5", "Aroeira|0|4|0||4||4-4",
            "Cedro|0|1|3||1||1-4",
        ),
        order = listOf("Jatobá", "Angico", "Ipê", "Aroeira", "Cedro"),
        decisions = listOf("pontos|g|5|10|7", "pontos|g|5|7|4", "vitorias|g|2|1|0", "pontos|g|5|4|1"),
    ),
    TieBreakCase(
        "C02", "CBF", listOf("Bandeirante", "Araras", "Canoa", "Diamante"),
        games = listOf(
            "Bandeirante|Araras|g1-0|", "Araras|Canoa|g4-0|", "Araras|Diamante|g2-0|", "Bandeirante|Canoa|g1-0|",
            "Diamante|Bandeirante|g2-1|", "Canoa|Diamante|g1-1|",
        ),
        table = listOf(
            "Araras|2|0|1||6||6-1", "Bandeirante|2|0|1||6||3-2", "Diamante|1|1|1||4||3-4", "Canoa|0|1|2||1||1-6",
        ),
        order = listOf("Araras", "Bandeirante", "Diamante", "Canoa"),
        decisions = listOf("saldo|g|2|5|1", "pontos|g|4|6|4", "pontos|g|4|4|1"),
    ),
    TieBreakCase(
        "C03", "CBF", listOf("Araras", "Bandeirante", "Diamante", "Canoa"),
        games = listOf(
            "Araras|Bandeirante|g2-1|", "Araras|Diamante|g2-0|", "Canoa|Araras|g1-0|", "Bandeirante|Canoa|g2-0|",
            "Bandeirante|Diamante|g1-0|", "Canoa|Diamante|g1-1|",
        ),
        table = listOf(
            "Araras|2|0|1||6||4-2", "Bandeirante|2|0|1||6||4-2", "Canoa|1|1|1||4||2-3", "Diamante|0|1|2||1||1-4",
        ),
        order = listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        decisions = listOf("direto|e|2||", "pontos|g|4|6|4", "pontos|g|4|4|1"),
    ),
    TieBreakCase(
        "C04", "CBF", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g3-0|", "Bandeirante|Canoa|g1-0|", "Canoa|Araras|g1-0|", "Araras|Diamante|g2-0|",
            "Bandeirante|Diamante|g2-0|", "Canoa|Diamante|g1-0|",
        ),
        table = listOf(
            "Araras|2|0|1||6||5-1", "Canoa|2|0|1||6||2-1", "Bandeirante|2|0|1||6||3-3", "Diamante|0|0|3||0||0-5",
        ),
        order = listOf("Araras", "Canoa", "Bandeirante", "Diamante"),
        decisions = listOf("saldo|g|3|4|1", "saldo|g|3|1|0", "pontos|g|4|6|0"),
    ),
    TieBreakCase(
        "C05", "CBF", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g1-0|", "Bandeirante|Canoa|g1-0|", "Canoa|Araras|g1-0|", "Araras|Diamante|g3-0|",
            "Bandeirante|Diamante|g1-0|", "Canoa|Diamante|g1-0|",
        ),
        table = listOf(
            "Araras|2|0|1||6||4-1", "Bandeirante|2|0|1||6||2-1", "Canoa|2|0|1||6||2-1", "Diamante|0|0|3||0||0-5",
        ),
        order = listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        decisions = listOf("saldo|g|3|3|1", "direto|e|2||", "pontos|g|4|6|0"),
    ),
    TieBreakCase(
        "C06", "CBF", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g1-0|", "Bandeirante|Canoa|g1-0|", "Canoa|Araras|g1-0|", "Araras|Diamante|g1-0|",
            "Bandeirante|Diamante|g1-0|", "Canoa|Diamante|g1-0|",
        ),
        table = listOf(
            "Canoa|2|0|1||6||2-1", "Bandeirante|2|0|1||6||2-1", "Araras|2|0|1||6||2-1", "Diamante|0|0|3||0||0-3",
        ),
        order = listOf("Canoa", "Bandeirante", "Araras", "Diamante"),
        decisions = listOf("amar|g|2|3|5", "verm|g|3|0|1", "pontos|g|4|6|0"),
        cards = listOf("Araras|1|2", "Bandeirante|0|5", "Canoa|0|3"),
    ),
    TieBreakCase(
        "C07", "CBF", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g2-2|", "Canoa|Diamante|g2-2|", "Araras|Canoa|g1-1|", "Bandeirante|Diamante|g0-0|",
            "Araras|Diamante|g0-0|", "Bandeirante|Canoa|g1-1|",
        ),
        table = listOf(
            "Canoa|0|3|0||3||4-4", "Araras|0|3|0||3||3-3", "Bandeirante|0|3|0||3||3-3", "Diamante|0|3|0||3||2-2",
        ),
        order = listOf("Canoa", "Araras", "Bandeirante", "Diamante"),
        decisions = listOf("pro|g|4|4|3", "amar|g|2|4|6", "pro|g|4|3|2"),
        cards = listOf("Araras|0|4", "Bandeirante|0|6"),
    ),
    TieBreakCase(
        "C08", "CBF", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g1-1|", "Araras|Canoa|g2-0|", "Bandeirante|Canoa|g2-0|", "Araras|Diamante|g0-0|",
            "Bandeirante|Diamante|g0-0|", "Canoa|Diamante|g1-0|",
        ),
        table = listOf(
            "Bandeirante|1|2|0||5||3-1", "Araras|1|2|0||5||3-1", "Canoa|1|0|2||3||1-4", "Diamante|0|2|1||2||0-1",
        ),
        order = listOf("Bandeirante", "Araras", "Canoa", "Diamante"),
        decisions = listOf("sorteio|g|2||", "pontos|g|4|5|3", "pontos|g|4|3|2"),
        draw = listOf("Bandeirante", "Araras"),
        cards = listOf("Araras|0|2", "Bandeirante|0|2"),
    ),
    TieBreakCase(
        "C09", "CBF", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g1-1|", "Araras|Canoa|g2-0|", "Bandeirante|Canoa|g2-0|", "Araras|Diamante|g0-0|",
            "Bandeirante|Diamante|g0-0|", "Canoa|Diamante|g1-0|",
        ),
        table = listOf(
            "Bandeirante|1|2|0||5||3-1", "Araras|1|2|0||5||3-1", "Canoa|1|0|2||3||1-4", "Diamante|0|2|1||2||0-1",
        ),
        order = listOf("Bandeirante", "Araras", "Canoa", "Diamante"),
        decisions = listOf("verm|g|2|0|1", "pontos|g|4|5|3", "pontos|g|4|3|2"),
        draw = listOf("Araras", "Bandeirante"),
        cards = listOf("Araras|1|0", "Bandeirante|0|4"),
    ),
    TieBreakCase(
        "C10", "CBF", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g0-0|", "Araras|Canoa|g1-0|", "Bandeirante|Canoa|g2-0|", "Araras|Diamante|g3-0|W",
            "Bandeirante|Diamante|g1-0|", "Canoa|Diamante|g2-1|",
        ),
        table = listOf(
            "Araras|2|1|0||7||4-0", "Bandeirante|2|1|0||7||3-0", "Canoa|1|0|2||3||2-4", "Diamante|0|0|3||0||1-6",
        ),
        order = listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        decisions = listOf("saldo|g|2|4|3", "pontos|g|4|7|3", "pontos|g|4|3|0"),
    ),
    TieBreakCase(
        "C11", "CBF", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g1-1|", "Araras|Canoa|g1-0|", "Diamante|Araras|g1-0|", "Bandeirante|Canoa|g1-0|",
            "Bandeirante|Diamante|g1-1|", "Canoa|Diamante|g0-0|",
        ),
        table = listOf(
            "Bandeirante|1|2|0||5||3-2", "Diamante|1|2|0||5||2-1", "Araras|1|1|1||4||2-2", "Canoa|0|1|2||1||0-2",
        ),
        order = listOf("Bandeirante", "Diamante", "Araras", "Canoa"),
        decisions = listOf("pro|g|2|3|2", "pontos|g|4|5|4", "pontos|g|4|4|1"),
    ),
    TieBreakCase(
        "C12", "CBF", listOf("Araras", "Bandeirante", "Canoa"),
        games = listOf(
            "Araras|Bandeirante|g1-0|", "Bandeirante|Araras|g2-0|", "Araras|Canoa|g3-0|", "Canoa|Araras|g0-1|",
            "Bandeirante|Canoa|g2-1|", "Canoa|Bandeirante|g0-1|",
        ),
        table = listOf(
            "Bandeirante|3|0|1||9||5-2", "Araras|3|0|1||9||5-2", "Canoa|0|0|4||0||1-7",
        ),
        order = listOf("Bandeirante", "Araras", "Canoa"),
        decisions = listOf("direto|e|2||", "pontos|g|3|9|0"),
    ),
    TieBreakCase(
        "C13", "FIFA", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g3-0|", "Bandeirante|Canoa|g2-0|", "Canoa|Araras|g2-1|", "Araras|Diamante|g1-0|",
            "Bandeirante|Diamante|g1-0|", "Canoa|Diamante|g9-0|",
        ),
        table = listOf(
            "Araras|2|0|1||6||5-2", "Bandeirante|2|0|1||6||3-3", "Canoa|2|0|1||6||11-3", "Diamante|0|0|3||0||0-11",
        ),
        order = listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        decisions = listOf("saldo|e|3|2|-1", "pontos|e|2|3|0", "pontos|g|4|6|0"),
    ),
    TieBreakCase(
        "C14", "FIFA", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g1-0|", "Bandeirante|Canoa|g1-0|", "Canoa|Araras|g1-0|", "Araras|Diamante|g2-0|",
            "Bandeirante|Diamante|g3-1|", "Canoa|Diamante|g1-0|",
        ),
        table = listOf(
            "Bandeirante|2|0|1||6||4-2", "Araras|2|0|1||6||3-1", "Canoa|2|0|1||6||2-1", "Diamante|0|0|3||0||1-6",
        ),
        order = listOf("Bandeirante", "Araras", "Canoa", "Diamante"),
        decisions = listOf("pro|g|2|4|3", "saldo|g|3|2|1", "pontos|g|4|6|0"),
    ),
    TieBreakCase(
        "C15", "LONDRINA", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g2-2|Pa", "Araras|Canoa|g1-0|", "Diamante|Araras|g1-0|", "Bandeirante|Canoa|g2-0|",
            "Bandeirante|Diamante|g1-1|Pa", "Canoa|Diamante|g1-0|",
        ),
        table = listOf(
            "Araras|2|0|1||5||-", "Bandeirante|2|0|1||5||-", "Canoa|1|0|2||3||-", "Diamante|1|0|2||3||-",
        ),
        order = listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        decisions = listOf("direto|e|2||", "pontos|g|4|5|3", "direto|e|2||"),
    ),
    TieBreakCase(
        "C16", "FIBA", listOf("A", "B", "C", "D", "E", "F"),
        games = listOf(
            "A|B|g71-65|", "A|C|g85-86|", "A|D|g77-75|", "A|E|g80-86|",
            "A|F|g85-80|", "B|C|g88-87|", "B|D|g80-75|", "B|E|g75-76|",
            "B|F|g95-90|", "C|D|g95-100|", "C|E|g82-75|", "C|F|g105-75|",
            "D|E|g68-67|", "D|F|g65-60|", "E|F|g80-75|",
        ),
        table = listOf(
            "C|3|0|2||8||455-423", "A|3|0|2||8||398-392", "B|3|0|2||8||403-399", "E|3|0|2||8||384-380",
            "D|3|0|2||8||383-379", "F|0|0|5||5||380-430",
        ),
        order = listOf("C", "A", "B", "E", "D", "F"),
        decisions = listOf("saldo|e|5|2|1", "saldo|e|5|1|-1", "saldo|e|3|4|0", "saldo|e|3|0|-4", "pontos|g|6|8|5"),
    ),
    TieBreakCase(
        "C17", "IHF", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|g25-24|", "Bandeirante|Canoa|g30-28|", "Canoa|Araras|g22-21|", "Araras|Diamante|g30-10|",
            "Bandeirante|Diamante|g20-19|", "Canoa|Diamante|g40-10|",
        ),
        table = listOf(
            "Bandeirante|2|0|1||4||74-72", "Araras|2|0|1||4||76-56", "Canoa|2|0|1||4||90-61", "Diamante|0|0|3||0||39-90",
        ),
        order = listOf("Bandeirante", "Araras", "Canoa", "Diamante"),
        decisions = listOf("saldo|e|3|1|0", "saldo|e|3|0|-1", "pontos|g|4|4|0"),
    ),
    TieBreakCase(
        "C18", "CBV", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|s25-20 20-25 25-20 20-25 15-10|", "Araras|Canoa|s25-22 22-25 25-22 22-25 15-12|", "Araras|Diamante|s25-20 20-25 25-20 20-25 15-11|", "Bandeirante|Canoa|s25-20 25-20 25-20|",
            "Bandeirante|Diamante|s25-18 25-18 25-18|", "Canoa|Diamante|s25-21 25-21 25-21|",
        ),
        table = listOf(
            "Bandeirante|2|0|1||7|8-3|250-219", "Araras|3|0|0||6|9-6|319-307", "Canoa|1|0|2||4|5-6|241-247", "Diamante|0|0|3||1|2-9|218-255",
        ),
        order = listOf("Bandeirante", "Araras", "Canoa", "Diamante"),
        decisions = listOf("pontos|g|4|7|6", "pontos|g|4|6|4", "pontos|g|4|4|1"),
    ),
    TieBreakCase(
        "C19", "FENAE", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|s25-15 25-15|", "Bandeirante|Canoa|s25-20 25-20|", "Canoa|Araras|s25-23 25-23|", "Araras|Diamante|s25-10 25-10|",
            "Bandeirante|Diamante|s25-10 25-10|", "Canoa|Diamante|s25-10 25-10|",
        ),
        table = listOf(
            "Araras|2|0|1||6|4-2|146-100", "Canoa|2|0|1||6|4-2|140-116", "Bandeirante|2|0|1||6|4-2|130-110", "Diamante|0|0|3||0|0-6|60-150",
        ),
        order = listOf("Araras", "Canoa", "Bandeirante", "Diamante"),
        decisions = listOf("ptsavg|e|3|1.2|0.938", "ptsavg|e|3|0.938|0.889", "pontos|g|4|6|0"),
    ),
    TieBreakCase(
        "C20", "PRAIA_FIVB", listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        games = listOf(
            "Araras|Bandeirante|s21-15 21-15|", "Bandeirante|Canoa|s21-19 19-21 15-13|", "Canoa|Araras|s21-18 21-18|", "Araras|Diamante|s21-12 21-12|",
            "Bandeirante|Diamante|s21-8 21-8|", "Canoa|Diamante|s21-17 21-17|",
        ),
        table = listOf(
            "Araras|2|0|1||5|4-2|120-96", "Canoa|2|0|1||5|5-2|137-125", "Bandeirante|2|0|1||5|4-3|127-111", "Diamante|0|0|3||3|0-6|74-126",
        ),
        order = listOf("Araras", "Canoa", "Bandeirante", "Diamante"),
        decisions = listOf("ptsavg|e|3|1.083|1.044", "ptsavg|e|3|1.044|0.895", "pontos|g|4|5|3"),
    ),
    TieBreakCase(
        "C21", "PRAIA_FIVB", listOf("Bandeirante", "Araras", "Canoa", "Diamante"),
        games = listOf(
            "Bandeirante|Araras|s19-21 21-19 15-13|", "Araras|Canoa|s21-10 21-10|", "Araras|Diamante|s21-10 21-10|", "Bandeirante|Canoa|s21-18 21-18|",
            "Diamante|Bandeirante|s21-15 21-15|", "Canoa|Diamante|s21-16 21-16|",
        ),
        table = listOf(
            "Araras|2|0|1||5|5-2|137-95", "Bandeirante|2|0|1||5|4-3|127-131", "Canoa|1|0|2||4|2-4|98-116", "Diamante|1|0|2||4|2-4|94-114",
        ),
        order = listOf("Araras", "Bandeirante", "Canoa", "Diamante"),
        decisions = listOf("ptsavg|g|2|1.442|0.969", "pontos|g|4|5|4", "ptsavg|g|2|0.845|0.825"),
    ),
    TieBreakCase(
        "C22", "TERCEIROS", listOf("3º do A", "3º do B", "3º do C", "3º do D"),
        games = listOf(
            "3º do A|A1|g1-0|", "3º do A|A2|g0-1|", "3º do A|A4|g0-2|", "3º do B|B1|g1-1|",
            "3º do B|B2|g1-1|", "3º do B|B4|g0-1|", "3º do C|C4|g2-1|", "3º do C|C1|g0-1|",
            "3º do C|C2|g0-1|", "3º do D|D4|g1-0|", "3º do D|D1|g0-1|", "3º do D|D2|g0-1|",
        ),
        table = listOf(
            "3º do C|1|0|2||3||2-3", "3º do D|1|0|2||3||1-2", "3º do A|1|0|2||3||1-3", "3º do B|0|2|1||2||2-3",
        ),
        order = listOf("3º do C", "3º do D", "3º do A", "3º do B"),
        decisions = listOf("pro|g|2|2|1", "saldo|g|3|-1|-2", "pontos|g|4|3|2"),
    ),
    TieBreakCase(
        "C24", "SUPER", listOf("Helô", "Ana", "Bia", "Duda", "Cris", "Gabi", "Eva", "Fabi"),
        games = listOf(
            "Helô+Ana|Bia+Duda|g4-0|", "Cris+Gabi|Eva+Fabi|g3-4|", "Helô+Bia|Cris+Eva|g1-4|", "Duda+Ana|Fabi+Gabi|g2-4|",
            "Helô+Cris|Duda+Fabi|g4-2|", "Eva+Bia|Gabi+Ana|g2-4|", "Helô+Duda|Eva+Gabi|g2-4|", "Fabi+Cris|Ana+Bia|g4-1|",
            "Helô+Eva|Fabi+Ana|g4-2|", "Gabi+Duda|Bia+Cris|g2-4|", "Helô+Fabi|Gabi+Bia|g4-3|", "Ana+Eva|Cris+Duda|g1-4|",
            "Helô+Gabi|Ana+Cris|g4-3|", "Bia+Fabi|Duda+Eva|g2-4|",
        ),
        table = listOf(
            "Cris|5|0|2||5||26-15", "Eva|5|0|2||5||23-18", "Helô|5|0|2||5||23-18", "Gabi|4|0|3||4||24-21",
            "Fabi|4|0|3||4||22-21", "Ana|2|0|5||2||17-22", "Duda|2|0|5||2||16-23", "Bia|1|0|6||1||13-26",
        ),
        order = listOf("Cris", "Eva", "Helô", "Gabi", "Fabi", "Ana", "Duda", "Bia"),
        decisions = listOf("saldo|g|3|11|5", "direto|e|2||", "vitorias|g|8|5|4", "saldo|g|2|3|1", "vitorias|g|8|4|2", "saldo|g|2|-5|-7", "vitorias|g|8|2|1"),
    ),
    TieBreakCase(
        "C25", "SUPER", listOf("Ana", "Bia", "Cris", "Duda"),
        games = listOf(
            "Ana+Bia|Cris+Duda|g6-4|", "Ana+Cris|Bia+Duda|g6-3|", "Ana+Duda|Bia+Cris|g2-6|",
        ),
        table = listOf(
            "Cris|2|0|1||2||16-11", "Bia|2|0|1||2||15-12", "Ana|2|0|1||2||14-13", "Duda|0|0|3||0||9-18",
        ),
        order = listOf("Cris", "Bia", "Ana", "Duda"),
        decisions = listOf("saldo|g|3|5|3", "saldo|g|3|3|1", "vitorias|g|4|2|0"),
    ),
    TieBreakCase(
        "C26", "AMERICANO", listOf("Bia", "Eva", "Cris", "Duda", "Ana"),
        games = listOf(
            "Bia+Eva|Cris+Duda|g14-10|", "Ana+Cris|Duda+Eva|g13-11|", "Bia+Duda|Ana+Eva|g12-12|", "Ana+Duda|Bia+Cris|g9-15|",
        ),
        table = listOf(
            "Bia|2|1|0||41||41-31", "Cris|2|0|1||38||38-34", "Eva|1|1|1||37||37-35", "Ana|1|1|1||34||34-38",
            "Duda|0|1|3||42||42-54",
        ),
        order = listOf("Bia", "Cris", "Eva", "Ana", "Duda"),
        decisions = listOf("media|g|5|13.667|12.667", "media|g|5|12.667|12.333", "media|g|5|12.333|11.333", "media|g|5|11.333|10.5"),
    ),
    TieBreakCase(
        "C27", "SUICO", listOf("Alê", "Beto", "Caio", "Davi", "Edu", "Fábio", "Guto"),
        games = listOf(
            "Alê|Beto|g0-1|", "Caio|Davi|g0-1|", "Edu|Fábio|g0-1|", "Beto|Davi|g1-0|",
            "Fábio|Guto|g0-1|", "Alê|Caio|g0-1|", "Beto|Guto|g0-1|", "Caio|Edu|g0-1|",
            "Davi|Fábio|g0-1|", "Guto|Edu|g1-1|", "Beto|Caio|g1-0|", "Fábio|Alê|g1-0|",
        ),
        table = listOf(
            "Guto|||||3.5||", "Fábio|||||3||", "Beto|||||3||", "Edu|||||2.5||",
            "Davi|||||2||", "Caio|||||1||", "Alê|||||1||",
        ),
        order = listOf("Guto", "Fábio", "Beto", "Edu", "Davi", "Caio", "Alê"),
        decisions = listOf("pontos|g|7|3.5|3", "buchC1|g|2|8|6.5", "pontos|g|7|3|2.5", "pontos|g|7|2.5|2", "pontos|g|7|2|1", "buchC1|g|2|7.5|7"),
        rests = listOf("Alê", "Davi", "Edu", "Guto"),
    ),
)
