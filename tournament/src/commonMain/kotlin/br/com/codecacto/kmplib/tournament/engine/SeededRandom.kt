package br.com.codecacto.kmplib.tournament.engine

import br.com.codecacto.kmplib.tournament.RandomSource

/**
 * Sorteio reproduzível: a mesma [seed] dá a mesma sequência em qualquer plataforma e em qualquer
 * versão da lib. Grave a semente junto do torneio, e a chave pode ser conferida por qualquer pessoa.
 *
 * O algoritmo (SplitMix64) está escrito aqui, e não em `kotlin.random.Random`, porque a stdlib não
 * promete manter a sequência entre versões. **Mudar esta classe muda chaves já publicadas.**
 */
class SeededRandom(seed: Long) : RandomSource {
    private var state = seed

    fun nextLong(): Long {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    override fun nextInt(bound: Int): Int {
        require(bound > 0) { "bound must be positive" }
        // Rejeita a sobra do intervalo: com o resto puro, os primeiros números sairiam mais vezes.
        while (true) {
            val bits = nextLong() ushr 1
            val value = bits % bound
            if (bits - value + (bound - 1) >= 0) return value.toInt()
        }
    }

    companion object {
        /** Deriva a semente de uma etapa (categoria, rodada) sem correlação com a original. */
        fun derive(seed: Long, step: Int): Long = SeededRandom(seed xor (step.toLong() * 0x9E3779B1L)).nextLong()
    }
}
