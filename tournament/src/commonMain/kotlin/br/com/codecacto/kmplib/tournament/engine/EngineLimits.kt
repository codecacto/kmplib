package br.com.codecacto.kmplib.tournament.engine

/**
 * Faixas que o motor aceita. Fora delas, toda função pública recusa com [IllegalArgumentException] antes de
 * reservar memória. São tetos de segurança, muito acima do uso real: o limite do produto é do app, e o servidor
 * pode conferir a entrada com estes mesmos números.
 */
object EngineLimits {
    /** Inscritos numa categoria, linhas de uma chave ou quantidade de grupos. */
    const val MAX_ENTRANTS: Int = 65_536

    /** Participantes de um mesmo todos contra todos (a tabela cresce com o quadrado). */
    const val MAX_ROUND_ROBIN: Int = 1_024

    /** Rodadas de um rodízio, ou jogos de um "melhor de N". */
    const val MAX_ROUNDS: Int = 1_024

    /** Sets para vencer e games por set. */
    const val MAX_SETS: Int = 100
    const val MAX_GAMES_PER_SET: Int = 100

    /** Pontos que fecham um set ou um jogo de pontos corridos. */
    const val MAX_POINTS: Int = 100_000

    /** Tempos de jogo, prorrogação inclusive. */
    const val MAX_PERIODS: Int = 100

    /** Duração de um jogo ou de um descanso: um ano. Os horários ([TimeWindow]) não têm teto. */
    const val MAX_MINUTES: Int = 525_600
}

internal fun requireIn(name: String, value: Int, range: IntRange) =
    require(value in range) { "$name must be between ${range.first} and ${range.last}: $value" }

/** Conta feita em `Long`, de volta a `Int` sem dar a volta. */
internal fun Long.saturated(): Int = coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()
