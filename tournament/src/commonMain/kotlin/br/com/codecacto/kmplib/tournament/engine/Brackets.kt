package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.Side

enum class ConsolationMode {
    NONE,

    /** Perdedor do primeiro jogo; quem teve bye entra se perder na 2ª rodada. Garante 2 jogos. */
    FIRST_MATCH_LOSERS,

    /** Perdedores de todas as rodadas, valendo o 3º lugar. */
    ALL_ROUNDS,
}

/** Como a dupla eliminação termina quando o campeão da chave de perdedores vence a final. */
enum class GrandFinal {
    /** Joga-se mais uma: cada um tem uma derrota. */
    EXTRA_MATCH,
    SINGLE,

    /** Final única; o invicto começa com um set de vantagem ([PlanMatch.advantage]). */
    ADVANTAGE,
}

/** Monta chaves a partir de um [Draw]. */
object Brackets {

    /** Menor potência de 2 que comporta [entrants]. */
    fun bracketSize(entrants: Int): Int {
        requireIn("entrants", entrants, 2..EngineLimits.MAX_ENTRANTS)
        var size = 2
        while (size < entrants) size *= 2
        return size
    }

    internal fun roundsOf(size: Int): Int = size.countTrailingZeroBits()

    /** Rodada em que as linhas [a] e [b] (de 0) se encontram, se as duas vencerem tudo. */
    internal fun meetingRound(a: Int, b: Int): Int = Int.SIZE_BITS - (a xor b).countLeadingZeroBits()

    /**
     * Cabeças de cima para baixo da chave, pela dobra: 8 = `1 8 5 4 3 6 7 2`. O 1 fica no topo, o 2 na
     * última linha, e todo jogo da 1ª rodada soma `size + 1`. (`Knockout.seedOrder` é outra ordem,
     * mantida para os apps que a usam.)
     */
    fun foldOrder(size: Int): List<Int> {
        requireIn("size", size, 2..EngineLimits.MAX_ENTRANTS)
        require(size and (size - 1) == 0) { "size must be a power of 2" }
        var order = listOf(1)
        while (order.size < size) {
            val sum = 2 * order.size + 1
            order = order.flatMapIndexed { index, seed ->
                if (index % 2 == 0) listOf(seed, sum - seed) else listOf(sum - seed, seed)
            }
        }
        return order
    }

    /** @param thirdPlace disputa de 3º. Sem ela, os dois semifinalistas dividem a posição. */
    fun singleElimination(
        draw: Draw,
        thirdPlace: Boolean = false,
        consolation: ConsolationMode = ConsolationMode.NONE,
    ): CompetitionPlan {
        require(!(thirdPlace && consolation == ConsolationMode.ALL_ROUNDS)) { "ALL_ROUNDS already plays for third place" }
        val builder = BracketBuilder()
        builder.single(lines(draw), BracketKind.MAIN, thirdPlace, consolation)
        return builder.build(notes = notesOf(draw))
    }

    /** Dupla eliminação: 2n − 2 jogos, mais um se houver jogo extra. Mínimo de 3 participantes. */
    fun doubleElimination(draw: Draw, grandFinal: GrandFinal = GrandFinal.EXTRA_MATCH): CompetitionPlan {
        require(draw.positions.count { it != Slot.Bye } >= 3) { "double elimination needs at least 3 entrants" }
        val builder = BracketBuilder()
        builder.double(lines(draw), grandFinal)
        return builder.build(notes = notesOf(draw))
    }

    /** Todos jogam até definir a própria colocação: ninguém é eliminado. */
    fun allPlaces(draw: Draw): CompetitionPlan {
        val builder = BracketBuilder()
        builder.allPlaces(lines(draw))
        return builder.build(notes = notesOf(draw))
    }

    internal fun lines(draw: Draw): List<Slot> = foldOrder(draw.positions.size).map { draw.positions[it - 1] }

    private fun notesOf(draw: Draw): Set<PlanNote> =
        if (draw.clashes.isEmpty()) emptySet() else setOf(PlanNote.ASSOCIATION_CLASH)
}

internal class BracketBuilder {
    private val matches = mutableListOf<PlanMatch>()
    private val brackets = mutableListOf<PlanBracket>()

    fun build(
        groups: List<PlanGroup> = emptyList(),
        groupMatches: List<PlanMatch> = emptyList(),
        crossings: List<Crossing> = emptyList(),
        notes: Set<PlanNote> = emptySet(),
    ) = CompetitionPlan(groupMatches + matches, groups, brackets, crossings, notes)

    private fun prefix(letter: String) = if (brackets.isEmpty()) letter else "${letter}b${brackets.size}-"

    /** A consolação é a segunda chave, mas a letra já a distingue: só numera a partir da segunda consolação. */
    private fun consolationPrefix() = if (brackets.none { it.kind == BracketKind.CONSOLATION }) "C" else prefix("C")

    /** Joga as [slots] duas a duas e devolve os jogos da rodada. */
    private fun round(slots: List<Slot>, letter: String, stage: PlanStage, round: Int): List<PlanMatch> =
        slots.chunked(2).mapIndexed { index, pair ->
            PlanMatch(
                id = "$letter$round-${index + 1}",
                stage = stage,
                round = round,
                position = index + 1,
                home = pair[0],
                away = pair[1],
                bracket = brackets.size,
            )
        }.also { matches += it }

    private fun elimination(lines: List<Slot>, letter: String, stage: PlanStage): List<List<PlanMatch>> {
        val rounds = mutableListOf<List<PlanMatch>>()
        var slots = lines
        while (slots.size > 1) {
            val games = round(slots, letter, stage, rounds.size + 1)
            rounds += games
            slots = games.map { it.won() }
        }
        return rounds
    }

    private fun PlanMatch.won(): Slot = Slot.WinnerOf(id)
    private fun PlanMatch.lost(): Slot = Slot.LoserOf(id)

    private fun List<List<PlanMatch>>.tiers(): List<List<Slot>> =
        listOf(listOf(last().single().won())) + reversed().map { round -> round.map { it.lost() } }

    fun single(lines: List<Slot>, kind: BracketKind, thirdPlace: Boolean, consolation: ConsolationMode) {
        val main = elimination(lines, prefix("M"), PlanStage.MAIN)
        val tiers = main.tiers().toMutableList()
        val hasSemifinal = main.size > 1
        if (thirdPlace && hasSemifinal) {
            val semifinals = main[main.size - 2]
            val match = PlanMatch(
                id = prefix("T") + "1",
                stage = PlanStage.THIRD_PLACE,
                round = 1,
                position = 1,
                home = semifinals[0].lost(),
                away = semifinals[1].lost(),
                bracket = brackets.size,
            )
            matches += match
            tiers[2] = listOf(match.won())
            tiers.add(3, listOf(match.lost()))
        }
        if (consolation == ConsolationMode.ALL_ROUNDS && hasSemifinal) {
            val rounds = losersRounds(main.dropLast(1), PlanStage.CONSOLATION, consolationPrefix())
            val replaced = tiers.take(2) + rounds.tiers()
            brackets += PlanBracket(brackets.size, kind, lines, replaced)
            return
        }
        brackets += PlanBracket(brackets.size, kind, lines, tiers)
        if (consolation == ConsolationMode.FIRST_MATCH_LOSERS && hasSemifinal) firstMatchLosers(main)
    }

    private fun firstMatchLosers(main: List<List<PlanMatch>>) {
        val entries = main[0].chunked(2).flatMapIndexed { index, pair ->
            val direct = pair.filter { !it.isBye }.map { Slot.LoserOf(it.id, playedOnly = true) }
            val afterBye = Slot.LoserOf(main[1][index].id, firstMatchOnly = true, playedOnly = true)
            if (pair.any { it.isBye }) direct + afterBye else direct
        }
        if (entries.size < 2) return
        val size = Brackets.bracketSize(entries.size)
        val source = entries.iterator()
        // Na ordem da chave principal, deixando os byes nas linhas em que a dobra os poria.
        val lines = Brackets.foldOrder(size).map { if (it <= entries.size) source.next() else Slot.Bye }
        val rounds = elimination(lines, consolationPrefix(), PlanStage.CONSOLATION)
        brackets += PlanBracket(brackets.size, BracketKind.CONSOLATION, lines, rounds.tiers())
    }

    /**
     * Chave de perdedores alimentada pelas rodadas [winners]. A partir da 2ª, quem cai entra na posição
     * de [crossOrder], para não reencontrar logo quem o derrubou.
     */
    private fun losersRounds(winners: List<List<PlanMatch>>, stage: PlanStage, letter: String): List<List<PlanMatch>> {
        val rounds = mutableListOf<List<PlanMatch>>()
        fun play(slots: List<Slot>) = round(slots, letter, stage, rounds.size + 1).also { rounds += it }.map { it.won() }

        var alive = play(winners[0].map { it.lost() })
        for (index in 1 until winners.size) {
            val falling = winners[index].map { it.lost() }
            val order = crossOrder(winners[0].size * 2, index + 1, falling.size)
            alive = play(alive.flatMapIndexed { i, slot -> listOf(slot, falling[order[i]]) })
            if (alive.size > 1) alive = play(alive)
        }
        return rounds
    }

    /**
     * Permutações escolhidas por simulação: média de revanches antes da final dos perdedores de 0,26 na
     * chave de 8 (1,00 sem permutar), 0,41 na de 16 (2,75), 0,41 na de 32 (6,18) e 0,35 na de 64.
     */
    private fun crossOrder(size: Int, round: Int, count: Int): List<Int> {
        val natural = List(count) { it }
        val step = when {
            size <= 16 -> if (round == 2) Cross.REVERSE else Cross.KEEP
            size == 32 -> listOf(Cross.REVERSE_HALVES, Cross.REVERSE).getOrElse(round - 2) { Cross.KEEP }
            else -> listOf(Cross.REVERSE, Cross.SWAP_HALVES, Cross.REVERSE_HALVES, Cross.REVERSE)
                .getOrElse(round - 2) { Cross.KEEP }
        }
        if (count < 2) return natural
        val halves = natural.chunked(count / 2)
        return when (step) {
            Cross.KEEP -> natural
            Cross.REVERSE -> natural.reversed()
            Cross.REVERSE_HALVES -> halves.flatMap { it.reversed() }
            Cross.SWAP_HALVES -> halves.reversed().flatten()
        }
    }

    private enum class Cross { KEEP, REVERSE, REVERSE_HALVES, SWAP_HALVES }

    fun double(lines: List<Slot>, grandFinal: GrandFinal) {
        val main = elimination(lines, prefix("M"), PlanStage.MAIN)
        val losers = losersRounds(main, PlanStage.LOSERS, prefix("L"))
        val unbeaten = main.last().single().won()
        val survivor = losers.last().single().won()
        val final = PlanMatch(
            id = "F1",
            stage = PlanStage.GRAND_FINAL,
            round = 1,
            position = 1,
            home = unbeaten,
            away = survivor,
            bracket = brackets.size,
            advantage = Side.A.takeIf { grandFinal == GrandFinal.ADVANTAGE },
        )
        matches += final
        var last = final
        if (grandFinal == GrandFinal.EXTRA_MATCH) {
            last = final.copy(id = "F2", round = 2, playIf = PlayIf(final.id, Side.B))
            matches += last
        }
        val tiers = listOf(listOf(last.won()), listOf(last.lost())) + losers.tiers().drop(1)
        brackets += PlanBracket(brackets.size, BracketKind.MAIN, lines, tiers)
    }

    fun allPlaces(lines: List<Slot>) {
        val tiers = mutableListOf<List<Slot>>()
        fun play(slots: List<Slot>, first: Int, round: Int) {
            if (slots.size == 1) {
                tiers += slots
                return
            }
            val main = first == 1
            val letter = if (main) "M" else "P$first-"
            val games = round(slots, letter, if (main) PlanStage.MAIN else PlanStage.PLACEMENT, round)
            play(games.map { it.won() }, first, round + 1)
            play(games.map { it.lost() }, first + slots.size / 2, round + 1)
        }
        play(lines, 1, 1)
        brackets += PlanBracket(brackets.size, BracketKind.MAIN, lines, tiers)
    }
}
