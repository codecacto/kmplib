package br.com.codecacto.kmplib.tournament.engine

/**
 * A vaga de um lado do jogo: quem joga, ou DE ONDE vem quem joga.
 *
 * O jogo guarda a origem, não a pessoa. É isso que permite corrigir um resultado e saber exatamente
 * o que muda adiante ([CompetitionPlan.previewCorrection]).
 */
sealed interface Slot {
    data class Participant(val id: Long) : Slot

    data class WinnerOf(val matchId: String) : Slot

    /**
     * Perdedor do jogo.
     * @param firstMatchOnly só vale se foi o PRIMEIRO jogo dele (consolação de quem entrou de bye).
     * @param playedOnly quem perdeu por ausência ou desclassificação deixa a vaga vazia.
     */
    data class LoserOf(
        val matchId: String,
        val firstMatchOnly: Boolean = false,
        val playedOnly: Boolean = false,
    ) : Slot

    /** Colocado [place] (1 = primeiro) do grupo de índice [group]. */
    data class GroupPlace(val group: Int, val place: Int) : Slot

    /** O [order]-ésimo melhor entre os colocados [place] de todos os grupos. */
    data class BestPlaced(val place: Int, val order: Int) : Slot

    /** Posição [line] do cruzamento [crossing], definida quando a fase de grupos termina. */
    data class CrossingLine(val crossing: Int, val line: Int) : Slot

    /** Ninguém: o adversário passa. */
    data object Bye : Slot

    /** Texto estável para gravar no banco; volta por [decode]. */
    fun encode(): String = when (this) {
        is Participant -> "P:$id"
        is WinnerOf -> "W:$matchId"
        is LoserOf -> "L:$matchId:${if (firstMatchOnly) 1 else 0}${if (playedOnly) 1 else 0}"
        is GroupPlace -> "G:$group:$place"
        is BestPlaced -> "B:$place:$order"
        is CrossingLine -> "X:$crossing:$line"
        Bye -> "-"
    }

    companion object {
        fun decode(text: String): Slot {
            if (text == "-") return Bye
            val parts = text.split(':')
            return try {
                when (parts[0]) {
                    "P" -> Participant(parts[1].toLong())
                    "W" -> WinnerOf(parts[1])
                    "L" -> LoserOf(parts[1], parts[2][0] == '1', parts[2][1] == '1')
                    "G" -> GroupPlace(parts[1].toInt(), parts[2].toInt())
                    "B" -> BestPlaced(parts[1].toInt(), parts[2].toInt())
                    "X" -> CrossingLine(parts[1].toInt(), parts[2].toInt())
                    else -> null
                }
            } catch (_: IndexOutOfBoundsException) {
                null
            } catch (_: NumberFormatException) {
                null
            } ?: throw IllegalArgumentException("Invalid slot: $text")
        }
    }
}
