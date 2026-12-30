package br.com.codecacto.kmplib.tournament.engine

/**
 * Fração exata. Todo critério de desempate é comparado por ela, nunca por `Double`: 2/3 e 4/6 são
 * iguais, e o resultado é o mesmo no servidor e no aparelho.
 *
 * [den] zero = infinito (ganhou tudo, não perdeu nada). Entre dois infinitos, vale o [num]: 7 a 0
 * fica à frente de 6 a 0. Nada ganho e nada perdido é [NONE], não zero.
 */
class Ratio private constructor(val num: Long, val den: Long) : Comparable<Ratio> {

    /** Ganhou alguma coisa e não perdeu nada. */
    val isInfinite: Boolean get() = den == 0L && num != 0L

    /** Não há razão a calcular: nada ganho nem perdido. A tela diz "sem sets jogados", nunca um número. */
    val isNone: Boolean get() = den == 0L && num == 0L

    operator fun plus(other: Ratio): Ratio = of(num * other.den + other.num * den, den * other.den)
    operator fun minus(other: Ratio): Ratio = of(num * other.den - other.num * den, den * other.den)
    operator fun times(other: Ratio): Ratio = of(num * other.num, den * other.den)
    operator fun div(value: Long): Ratio = of(num, den * value)
    operator fun div(other: Ratio): Ratio = of(num * other.den, den * other.num)

    override fun compareTo(other: Ratio): Int = when {
        isNone || other.isNone -> other.isNone.compareTo(isNone)
        isInfinite && other.isInfinite -> num.compareTo(other.num)
        isInfinite -> 1
        other.isInfinite -> -1
        else -> (num * other.den).compareTo(other.num * den)
    }

    override fun equals(other: Any?): Boolean = other is Ratio && num == other.num && den == other.den
    override fun hashCode(): Int = num.hashCode() * 31 + den.hashCode()
    override fun toString(): String = if (isNone) "none" else if (den == 1L) "$num" else "$num/$den"

    /** Só para exibir. Nunca comparar por aqui. [NONE] vira `NaN`: teste [isNone] antes. */
    fun toDouble(): Double = if (isNone) Double.NaN else if (isInfinite) Double.POSITIVE_INFINITY else num.toDouble() / den

    companion object {
        val ZERO = Ratio(0, 1)
        val ONE = Ratio(1, 1)
        val HALF = Ratio(1, 2)

        /** 0 ÷ 0: abaixo de qualquer outro valor. Só as regras [RankingEdition.REVISED] o produzem. */
        val NONE = Ratio(0, 0)

        fun of(value: Int): Ratio = Ratio(value.toLong(), 1)

        fun of(num: Long, den: Long): Ratio {
            if (den == 0L) return if (num == 0L) ZERO else Ratio(num, 0)
            val sign = if (den < 0) -1 else 1
            val divisor = gcd(if (num < 0) -num else num, den * sign)
            return Ratio(sign * num / divisor, sign * den / divisor)
        }

        private tailrec fun gcd(a: Long, b: Long): Long = if (b == 0L) a else gcd(b, a % b)
    }
}
