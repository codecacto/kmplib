package br.com.codecacto.kmplib.tournament.engine

/** Tamanho do jogo, para o descanso. */
enum class MatchLength { SINGLE_SET, SHORT_SETS, FULL_MATCH }

/** Descanso mínimo depois de um jogo, em minutos. */
sealed interface RestPolicy {
    fun after(length: MatchLength, durationMinutes: Int): Int

    /**
     * CBT-BT 2026, item 22: 5 após set único, 20 após sets curtos, 60 após melhor de 3, 90 se passou de
     * 1h30. [floor] é o piso da arena.
     */
    data class BeachTennisCbt(val floor: Int = 0) : RestPolicy {
        init {
            requireIn("floor", floor, 0..EngineLimits.MAX_MINUTES)
        }

        override fun after(length: MatchLength, durationMinutes: Int): Int = maxOf(
            floor,
            when {
                durationMinutes > 90 -> 90
                length == MatchLength.SINGLE_SET -> 5
                length == MatchLength.SHORT_SETS -> 20
                else -> 60
            },
        )
    }

    /** ITF e tênis (CBT infantojuvenil, FPT): 30 até 1 h, 60 até 1h30, 90 acima. */
    data object ByDuration : RestPolicy {
        override fun after(length: MatchLength, durationMinutes: Int): Int =
            if (durationMinutes <= 60) 30 else if (durationMinutes <= 90) 60 else 90
    }

    data class Fixed(val minutes: Int) : RestPolicy {
        init {
            requireIn("minutes", minutes, 0..EngineLimits.MAX_MINUTES)
        }

        override fun after(length: MatchLength, durationMinutes: Int): Int = minutes
    }
}

/**
 * Janela sugerida por jogo, com aquecimento e troca de quadra. São **estimativas nossas**: calibre com
 * a duração real dos jogos da plataforma.
 */
object PlannedMinutes {
    fun of(rules: ScoringRules): Int = when (rules) {
        is ScoringRules.GameSets -> gameSets(rules)
        is ScoringRules.PointSets -> when {
            rules.setsToWin == 1 -> 30
            rules.pointsPerSet <= 11 -> 40
            rules.setsToWin == 2 -> 50
            else -> 100
        }
        is ScoringRules.Goals -> rules.periods * rules.minutesPerPeriod + if (rules.minutesPerPeriod >= 30) 25 else 10
        is ScoringRules.FixedTotal -> rules.total / 2 + 3
        is ScoringRules.Outcome -> 60
    }

    fun lengthOf(rules: ScoringRules): MatchLength = when {
        rules is ScoringRules.GameSets && rules.setsToWin > 1 ->
            if (rules.gamesPerSet <= 4) MatchLength.SHORT_SETS else MatchLength.FULL_MATCH
        rules is ScoringRules.PointSets && rules.setsToWin > 1 -> MatchLength.SHORT_SETS
        rules is ScoringRules.Goals -> MatchLength.FULL_MATCH
        else -> MatchLength.SINGLE_SET
    }

    private fun gameSets(rules: ScoringRules.GameSets): Int = when {
        rules.setsToWin == 1 -> if (rules.gamesPerSet <= 4) 25 else if (rules.gamesPerSet <= 6) 35 else 50
        rules.superTieBreakPoints == null -> 100
        rules.gamesPerSet <= 4 -> 50
        else -> 75
    }
}
