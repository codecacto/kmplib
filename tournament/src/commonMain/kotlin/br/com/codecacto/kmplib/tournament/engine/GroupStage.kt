package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.shuffledBy

sealed interface GroupSizePolicy {
    /** ⌊n/3⌋ grupos; a sobra vira grupo de 4. De 3 a 5, grupo único. CBT-BT 2026, item 14; FPT-BT 10. */
    data object ThreesAndFours : GroupSizePolicy

    /** ⌈n/3⌉ grupos; o que faltar vira grupo de 2 (padel). Quem cai no grupo de 2 pode jogar uma vez só. */
    data object TwosAndThrees : GroupSizePolicy

    /** Quantidade escolhida; a sobra é distribuída. */
    data class FixedCount(val groups: Int) : GroupSizePolicy
}

enum class CrossingRule {
    /** O 2º fica na metade oposta à do 1º do seu grupo: só se reencontram na final. CBT-BT 2026, item 15. */
    OPPOSITE_HALF,

    /** Só não repete na 1ª rodada. */
    FIRST_ROUND,
    FREE,
}

enum class CrossingOrder {
    /** Os cabeças são os melhores primeiros, conhecidos quando os grupos terminam. */
    BY_CAMPAIGN,

    /** Chave publicada antes de começar: o grupo A é o cabeça 1, o B é o 2, e assim por diante. */
    FIXED,
}

/** Colocado [place] (relativo ao cruzamento, começa em 1) do grupo [group]. */
data class Qualifier(val group: Int, val place: Int)

/**
 * Cruzamento definido pela campanha quando os grupos terminam.
 *
 * @property limitOfLast quantos do colocado [lastPlace] entram (melhores terceiros). Nulo = todos.
 * @property entrants quantos entram, para o tamanho da chave.
 */
data class Crossing(
    val index: Int,
    val firstPlace: Int,
    val lastPlace: Int,
    val limitOfLast: Int?,
    val rule: CrossingRule,
    val entrants: Int,
) {
    init {
        requireIn("firstPlace", firstPlace, 1..EngineLimits.MAX_ENTRANTS)
        requireIn("lastPlace", lastPlace, firstPlace..EngineLimits.MAX_ENTRANTS)
        requireIn("entrants", entrants, 2..EngineLimits.MAX_ENTRANTS)
        require(limitOfLast == null || limitOfLast >= 0) { "limitOfLast must not be negative" }
    }
}

object GroupCrossing {
    /** [order] = índice do classificado em cada posição de cabeça. */
    class Result(val order: List<Int>, val relaxed: Boolean)

    /**
     * Distribui os classificados (já em ordem de campanha, primeiro todos os 1º, depois todos os 2º…)
     * pelas posições de cabeça, sem reencontro. Determinístico: cada um pega a melhor posição que
     * ainda deixa solução para os demais.
     */
    fun arrange(entrants: List<Qualifier>, size: Int, rule: CrossingRule): Result {
        val fold = Brackets.foldOrder(size)
        require(entrants.size <= size) { "more entrants than lines in the bracket" }
        val lineOf = IntArray(size)
        fold.forEachIndexed { line, position -> lineOf[position - 1] = line }
        val rounds = Brackets.roundsOf(size)
        val placed = arrayOfNulls<Int>(entrants.size)
        val positionOf = HashMap<Qualifier, Int>()

        fun meet(a: Int, b: Int) = Brackets.meetingRound(lineOf[a], lineOf[b])

        fun allowed(entrant: Qualifier, position: Int, level: Int): Boolean {
            if (level >= 2 || rule == CrossingRule.FREE) return true
            val mates = positionOf.filterKeys { it.group == entrant.group }
            return mates.all { (mate, at) ->
                val round = meet(at, position)
                when {
                    rule == CrossingRule.FIRST_ROUND -> round > 1
                    // 1º e 2º do grupo: só na final. É a regra dura.
                    entrant.place == 2 && mate.place == 1 -> round == rounds
                    level == 0 -> round > maxOf(1, rounds - 2)
                    else -> round > 1
                }
            }
        }

        var start = 0
        while (start < entrants.size) {
            val end = entrants.indices.firstOrNull { it > start && entrants[it].place != entrants[start].place } ?: entrants.size
            val block = (start until end).toList()
            for (level in 0..2) {
                val options = block.map { i -> block.filter { allowed(entrants[i], it, level) } }
                val chosen = lexicographicMatching(options) ?: continue
                chosen.forEachIndexed { index, position ->
                    placed[position] = block[index]
                    positionOf[entrants[block[index]]] = position
                }
                break
            }
            start = end
        }
        val order = placed.map { it!! }.toMutableList()
        if (rule == CrossingRule.FREE) return Result(order, relaxed = false)
        repair(order, entrants, rule, rounds, ::meet)
        return Result(order, relaxed = pairsOfSameGroup(order, entrants).any { (x, y) ->
            val round = meet(x, y)
            when {
                rule == CrossingRule.FIRST_ROUND -> round == 1
                setOf(entrants[order[x]].place, entrants[order[y]].place) == setOf(1, 2) -> round < rounds
                else -> round <= maxOf(1, rounds - 2)
            }
        })
    }

    private fun pairsOfSameGroup(order: List<Int>, entrants: List<Qualifier>): List<Pair<Int, Int>> =
        order.indices.groupBy { entrants[order[it]].group }.values
            .flatMap { same -> same.flatMapIndexed { i, x -> same.drop(i + 1).map { x to it } } }

    /**
     * Os colocados entram bloco a bloco, então os terceiros podem herdar uma vaga contra o próprio grupo.
     * Desfaz com a menor troca possível: primeiro entre colocados iguais, depois a mais curta. Os
     * primeiros nunca saem do lugar.
     */
    private fun repair(order: MutableList<Int>, entrants: List<Qualifier>, rule: CrossingRule, rounds: Int, meet: (Int, Int) -> Int) {
        fun penalty(): Int = pairsOfSameGroup(order, entrants).sumOf { (x, y) ->
            val round = meet(x, y)
            val firstAndSecond = setOf(entrants[order[x]].place, entrants[order[y]].place) == setOf(1, 2)
            (if (round == 1) 1 else 0) + if (rule == CrossingRule.OPPOSITE_HALF && firstAndSecond && round < rounds) HARD else 0
        }
        fun swap(x: Int, y: Int) { order[x] = order[y].also { order[y] = order[x] } }

        val movable = order.indices.filter { entrants[order[it]].place > 1 }
        val swaps = movable.flatMap { x -> movable.filter { it > x }.map { x to it } }
        while (true) {
            val current = penalty()
            if (current == 0) return
            val best = swaps
                .sortedWith(compareBy({ (x, y) -> if (entrants[order[x]].place == entrants[order[y]].place) 0 else 1 }, { (x, y) -> y - x }))
                .firstOrNull { (x, y) ->
                    swap(x, y)
                    (penalty() < current).also { swap(x, y) }
                } ?: return
            swap(best.first, best.second)
        }
    }

    private const val HARD = 1_000

    /** Para cada item, na ordem, a primeira opção que ainda permite encaixar todos os outros. */
    private fun lexicographicMatching(options: List<List<Int>>): List<Int>? {
        val fixed = mutableListOf<Int>()
        for (index in options.indices) {
            val choice = options[index].firstOrNull { option ->
                option !in fixed && canMatch(options.drop(index + 1), (fixed + option).toSet())
            } ?: return null
            fixed += choice
        }
        return fixed
    }

    private fun canMatch(options: List<List<Int>>, taken: Set<Int>): Boolean {
        val owner = HashMap<Int, Int>()
        fun assign(item: Int, seen: MutableSet<Int>): Boolean {
            for (option in options[item]) {
                if (option in taken || !seen.add(option)) continue
                val current = owner[option]
                if (current == null || assign(current, seen)) {
                    owner[option] = item
                    return true
                }
            }
            return false
        }
        return options.indices.all { assign(it, HashSet()) }
    }
}

/**
 * @property qualifiersPerGroup nulo = o número da CBT-BT ([GroupStage.defaultQualifiers]).
 * @property bestOfNextPlace quantos melhores colocados seguintes entram (os 4 melhores terceiros, por exemplo).
 * @property silverBracket quem não classificou joga a chave prata.
 * @property modifiedGroupsOfFour grupo de 4 com 4 jogos (vencedor × vencedor, perdedor × perdedor), sem
 *   tabela de desempate. CBV vôlei de praia. Só com um turno.
 * @property decisiveMatchLast deixa por último o jogo que costuma decidir a vaga (ITTF).
 */
data class GroupStageOptions(
    val doubleRound: Boolean = false,
    val qualifiersPerGroup: Int? = null,
    val bestOfNextPlace: Int = 0,
    val crossing: CrossingRule = CrossingRule.OPPOSITE_HALF,
    val order: CrossingOrder = CrossingOrder.BY_CAMPAIGN,
    val thirdPlace: Boolean = false,
    val consolation: ConsolationMode = ConsolationMode.NONE,
    val silverBracket: Boolean = false,
    val modifiedGroupsOfFour: Boolean = false,
    val decisiveMatchLast: Boolean = false,
)

object GroupStage {

    /** Tamanhos dos grupos, do menor para o maior: os melhores cabeças ficam nos menores. */
    fun sizes(entrants: Int, policy: GroupSizePolicy = GroupSizePolicy.ThreesAndFours): List<Int> {
        requireIn("entrants", entrants, 2..EngineLimits.MAX_ENTRANTS)
        val groups = when (policy) {
            GroupSizePolicy.ThreesAndFours -> if (entrants <= 5) 1 else entrants / 3
            GroupSizePolicy.TwosAndThrees -> (entrants + 2) / 3
            is GroupSizePolicy.FixedCount -> policy.groups
        }
        // Sem multiplicar: `groups * 2` dá a volta no inteiro e deixaria passar um número enorme.
        require(groups in 1..entrants / 2) { "each group needs at least 2 entrants" }
        val base = entrants / groups
        val larger = entrants % groups
        return List(groups) { if (it < groups - larger) base else base + 1 }
    }

    /** CBT-BT 2026, item 14: até 5, o 1º é campeão; de 6 a 47, dois por grupo; 48 ou mais, um. */
    fun defaultQualifiers(entrants: Int): Int = if (entrants in 6..47) 2 else 1

    /** Serpentina: 1º A, 2º B, 3º C, 4º C, 5º B… [ids] em ordem de cabeça. */
    fun snake(ids: List<Long>, sizes: List<Int>): List<List<Long>> = distribute(ids, sizes, null)

    /** Potes: cada linha da serpentina é um pote, e o grupo de cada um é sorteado. O 1º pote fica fixo. */
    fun pots(ids: List<Long>, sizes: List<Int>, seed: Long): List<List<Long>> = distribute(ids, sizes, SeededRandom(seed))

    private fun distribute(ids: List<Long>, sizes: List<Int>, random: SeededRandom?): List<List<Long>> {
        require(sizes.all { it in 1..ids.size }) { "each group needs at least 1 entrant and at most all of them" }
        require(sizes.isNotEmpty() && sizes.sumOf { it.toLong() } == ids.size.toLong()) { "sizes must add up to the number of entrants" }
        val groups = sizes.map { mutableListOf<Long>() }
        val source = ids.iterator()
        var row = 0
        while (source.hasNext()) {
            val open = groups.indices.filter { groups[it].size < sizes[it] }
            val pot = List(minOf(open.size, sizes.sum() - groups.sumOf { it.size })) { source.next() }
            val order = if (row % 2 == 0) open else open.reversed()
            val drawn = if (random == null || row == 0) pot else pot.shuffledBy(random)
            drawn.forEachIndexed { index, id -> groups[order[index]] += id }
            row++
        }
        return groups
    }

    /**
     * Todos contra todos, em grupo único. A classificação do grupo 0 é a final.
     *
     * @param rounds joga só as primeiras rodadas (liga curta): 3 rodadas com 6 inscritos são 9 jogos, 3 para cada um.
     *   Nulo = todas. No máximo [Berger.roundCount]. Com número ímpar de inscritos há folga, e a liga curta deixa
     *   alguém com um jogo a menos.
     */
    fun roundRobin(
        ids: List<Long>,
        doubleRound: Boolean = false,
        decisiveMatchLast: Boolean = false,
        rounds: Int? = null,
    ): CompetitionPlan {
        val group = PlanGroup(0, ids)
        val matches = roundRobinMatches(group, doubleRound, 1.takeIf { decisiveMatchLast })
        if (rounds == null) return CompetitionPlan(matches, listOf(group))
        requireIn("rounds", rounds, 1..Berger.roundCount(ids.size, doubleRound))
        require(!decisiveMatchLast) { "decisiveMatchLast needs every round" }
        return CompetitionPlan(matches.filter { it.round <= rounds }, listOf(group))
    }

    /** Fase de grupos seguida de mata-mata. Com um grupo e um classificado, não há mata-mata. */
    fun withKnockout(groups: List<List<Long>>, options: GroupStageOptions = GroupStageOptions()): CompetitionPlan {
        require(groups.isNotEmpty() && groups.all { it.size >= 2 }) { "each group needs at least 2 entrants" }
        require(groups.flatten().let { it.toSet().size == it.size }) { "participants must not repeat" }
        val total = groups.sumOf { it.size }
        val perGroup = options.qualifiersPerGroup ?: defaultQualifiers(total)
        val smallest = groups.minOf { it.size }
        require(perGroup in 1..smallest) { "a group has fewer entrants than qualifiers" }
        val extrasAvailable = groups.count { it.size > perGroup }
        require(options.bestOfNextPlace in 0..extrasAvailable) { "not enough entrants for bestOfNextPlace" }

        val modified = options.modifiedGroupsOfFour && !options.doubleRound
        val planGroups = groups.mapIndexed { index, ids ->
            PlanGroup(index, ids, if (modified && ids.size == 4) modifiedPlaces(index) else null)
        }
        val decisive = perGroup.takeIf { options.decisiveMatchLast }
        val games = planGroups.flatMap { group ->
            if (group.places != null) modifiedMatches(group) else roundRobinMatches(group, options.doubleRound, decisive)
        }

        val builder = BracketBuilder()
        val crossings = mutableListOf<Crossing>()
        val notes = mutableSetOf<PlanNote>()
        fun bracket(kind: BracketKind, firstPlace: Int, lastPlace: Int, limit: Int?, entrants: Int) {
            if (entrants < 2) return
            val slots = if (options.order == CrossingOrder.BY_CAMPAIGN) {
                val index = crossings.size
                crossings += Crossing(index, firstPlace, lastPlace, limit, options.crossing, entrants)
                val size = Brackets.bracketSize(entrants)
                List(size) { if (it < entrants) Slot.CrossingLine(index, it + 1) else Slot.Bye }
            } else {
                fixedSlots(groups, firstPlace, lastPlace, limit, options.crossing, notes)
            }
            val main = kind == BracketKind.MAIN
            builder.single(
                Brackets.lines(Draw.ordered(slots)), kind,
                thirdPlace = options.thirdPlace && main,
                consolation = if (main) options.consolation else ConsolationMode.NONE,
            )
        }

        val extra = options.bestOfNextPlace
        val gold = groups.size * perGroup + extra
        bracket(
            BracketKind.MAIN, 1, if (extra > 0) perGroup + 1 else perGroup, extra.takeIf { it > 0 }, gold,
        )
        if (options.silverBracket) {
            require(extra == 0) { "silverBracket does not combine with bestOfNextPlace" }
            bracket(BracketKind.SILVER, perGroup + 1, groups.maxOf { it.size }, null, total - gold)
        }
        return builder.build(planGroups, games, crossings, notes)
    }

    private fun fixedSlots(
        groups: List<List<Long>>,
        firstPlace: Int,
        lastPlace: Int,
        limit: Int?,
        rule: CrossingRule,
        notes: MutableSet<PlanNote>,
    ): List<Slot> {
        val fullPlaces = if (limit == null) firstPlace..lastPlace else firstPlace until lastPlace
        val entrants = fullPlaces.flatMap { place ->
            groups.indices.filter { groups[it].size >= place }.map { Qualifier(it, place - firstPlace + 1) }
        }
        // O grupo do "melhor terceiro" só se sabe depois: a vaga dele não entra na regra de reencontro.
        val size = Brackets.bracketSize(entrants.size + (limit ?: 0))
        val result = GroupCrossing.arrange(entrants, size, rule)
        if (result.relaxed) notes += PlanNote.CROSSING_RELAXED
        val slots = result.order.map { entrants[it] }.map { Slot.GroupPlace(it.group, it.place + firstPlace - 1) }
        return slots + List(limit ?: 0) { Slot.BestPlaced(lastPlace, it + 1) }
    }

    private fun roundRobinMatches(group: PlanGroup, doubleRound: Boolean, decisiveLast: Int?): List<PlanMatch> =
        Berger.schedule(group.participants, doubleRound, decisiveLast).flatMap { round ->
            round.games.mapIndexed { index, (home, away) ->
                groupMatch(group.index, round.number, index + 1, Slot.Participant(home), Slot.Participant(away))
            }
        }

    private fun groupMatch(group: Int, round: Int, position: Int, home: Slot, away: Slot) = PlanMatch(
        id = "G${group + 1}-$round-$position",
        stage = PlanStage.GROUP,
        round = round,
        position = position,
        home = home,
        away = away,
        group = group,
    )

    private fun modifiedPlaces(group: Int): List<Slot> {
        val id = "G${group + 1}-2-"
        return listOf(Slot.WinnerOf("${id}1"), Slot.LoserOf("${id}1"), Slot.WinnerOf("${id}2"), Slot.LoserOf("${id}2"))
    }

    private fun modifiedMatches(group: PlanGroup): List<PlanMatch> {
        val (a, b, c, d) = group.participants.map { Slot.Participant(it) }
        val first = groupMatch(group.index, 1, 1, a, d)
        val second = groupMatch(group.index, 1, 2, b, c)
        return listOf(
            first,
            second,
            groupMatch(group.index, 2, 1, Slot.WinnerOf(first.id), Slot.WinnerOf(second.id)),
            groupMatch(group.index, 2, 2, Slot.LoserOf(first.id), Slot.LoserOf(second.id)),
        )
    }
}
