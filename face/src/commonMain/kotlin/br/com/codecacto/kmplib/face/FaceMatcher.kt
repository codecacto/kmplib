package br.com.codecacto.kmplib.face

/**
 * Converte o cosseno do modelo para a escala do produto, em que [CUTOFF_SCORE] (0,70) é sempre "o corte recomendado",
 * seja qual for o modelo. O limiar da empresa vive nessa escala e não muda quando o modelo troca.
 *
 * Reta em dois trechos: cosseno 0 ou menos = 0; [cosineCutoff] = 0,70; cosseno 1 = 1. **Não é probabilidade**: 0,90
 * não quer dizer "90% de certeza".
 */
class FaceSimilarityScale(val cosineCutoff: Double) {
    init {
        require(cosineCutoff > 0.0 && cosineCutoff < 1.0) { "O corte precisa ficar entre 0 e 1" }
    }

    fun toScore(cosine: Double): Double = when {
        cosine.isNaN() || cosine <= 0.0 -> 0.0
        cosine >= 1.0 -> 1.0
        cosine < cosineCutoff -> cosine / cosineCutoff * CUTOFF_SCORE
        else -> CUTOFF_SCORE + (cosine - cosineCutoff) / (1.0 - cosineCutoff) * (1.0 - CUTOFF_SCORE)
    }

    fun toCosine(score: Double): Double = when {
        score.isNaN() || score <= 0.0 -> 0.0
        score >= 1.0 -> 1.0
        score < CUTOFF_SCORE -> score / CUTOFF_SCORE * cosineCutoff
        else -> cosineCutoff + (score - CUTOFF_SCORE) / (1.0 - CUTOFF_SCORE) * (1.0 - cosineCutoff)
    }

    companion object {
        const val CUTOFF_SCORE: Double = 0.70
    }
}

/** Comparação de duas assinaturas. */
sealed interface FaceComparison {
    /** @property score na escala do produto, 0 a 1: é o que o app manda ao servidor. */
    data class Compared(val score: Double, val cosine: Double) : FaceComparison

    /** Cadastro feito com outra versão do modelo: a pessoa cadastra o rosto de novo. Nunca vira nota zero. */
    data object DifferentModel : FaceComparison
}

/** Alguém da lista em que se procura; [value] é o que o app quiser de volta (o id da pessoa). */
class FaceCandidate<out T>(val value: T, val signature: FaceSignature)

/** Procura em uma lista. [skipped] = quantos ficaram de fora por serem de outra versão do modelo. */
sealed interface FaceSearch<out T> {
    val skipped: Int

    data class Found<T>(val value: T, val score: Double, override val skipped: Int) : FaceSearch<T>

    /** Dois parecidos demais entre si: peça a matrícula ou a senha, não escolha. */
    data class Ambiguous<T>(val first: T, val second: T, val score: Double, override val skipped: Int) : FaceSearch<T>

    /** @property bestScore a maior nota encontrada; `null` = não havia ninguém comparável. */
    data class NotFound(val bestScore: Double?, override val skipped: Int) : FaceSearch<Nothing>
}

/** Compara assinaturas. Conta pura: não guarda nada. */
class FaceMatcher(val scale: FaceSimilarityScale) {

    fun compare(enrolled: FaceSignature, live: FaceSignature): FaceComparison {
        val cosine = enrolled.cosine(live) ?: return FaceComparison.DifferentModel
        return FaceComparison.Compared(scale.toScore(cosine), cosine)
    }

    /**
     * A melhor correspondência de [live] na lista.
     *
     * **A chance de achar a pessoa errada cresce com o tamanho da lista.** O corte publicado do modelo vale para
     * comparar UM com UM; para procurar em centenas, suba [minScore] depois de medir.
     *
     * @param minMargin distância mínima, em nota, entre o primeiro e o segundo para não dar [FaceSearch.Ambiguous].
     */
    fun <T> bestMatch(
        live: FaceSignature,
        candidates: Iterable<FaceCandidate<T>>,
        minScore: Double = FaceSimilarityScale.CUTOFF_SCORE,
        minMargin: Double = 0.05,
    ): FaceSearch<T> {
        var skipped = 0
        var first: FaceCandidate<T>? = null
        var firstScore = -1.0
        var second: FaceCandidate<T>? = null
        var secondScore = -1.0
        for (candidate in candidates) {
            val compared = compare(candidate.signature, live)
            if (compared !is FaceComparison.Compared) {
                skipped++
                continue
            }
            if (compared.score > firstScore) {
                second = first
                secondScore = firstScore
                first = candidate
                firstScore = compared.score
            } else if (compared.score > secondScore) {
                second = candidate
                secondScore = compared.score
            }
        }
        val best = first ?: return FaceSearch.NotFound(null, skipped)
        val runnerUp = second
        return when {
            firstScore < minScore -> FaceSearch.NotFound(firstScore, skipped)
            runnerUp != null && firstScore - secondScore < minMargin ->
                FaceSearch.Ambiguous(best.value, runnerUp.value, firstScore, skipped)
            else -> FaceSearch.Found(best.value, firstScore, skipped)
        }
    }
}
