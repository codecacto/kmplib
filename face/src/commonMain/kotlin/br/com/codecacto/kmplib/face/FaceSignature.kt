package br.com.codecacto.kmplib.face

import kotlin.io.encoding.Base64
import kotlin.math.sqrt

/**
 * A assinatura do rosto: números, não imagem. **É dado biométrico mesmo assim**: não vai para log, relatório de erro
 * nem analytics, e só se guarda onde o app puder apagar.
 *
 * Só se compara com outra da MESMA [modelVersion].
 */
class FaceSignature private constructor(private val values: FloatArray, val modelVersion: String) {

    val size: Int get() = values.size

    private var cleared = false

    /** Cosseno entre as duas, de -1 a 1. `null` = versões ou tamanhos diferentes, ou assinatura já apagada. */
    internal fun cosine(other: FaceSignature): Double? {
        if (modelVersion != other.modelVersion || size != other.size || cleared || other.cleared) return null
        var sum = 0.0
        for (i in values.indices) sum += values[i].toDouble() * other.values[i]
        return sum.coerceIn(-1.0, 1.0)
    }

    internal fun addTo(target: DoubleArray) {
        for (i in values.indices) target[i] += values[i].toDouble()
    }

    /** float32 em ordem **little-endian**, em Base64 comum: 128 números = 512 bytes. */
    fun toBase64(): String {
        check(!cleared) { "Assinatura já apagada" }
        val bytes = ByteArray(values.size * 4)
        values.forEachIndexed { i, value ->
            val bits = value.toRawBits()
            for (b in 0 until 4) bytes[i * 4 + b] = (bits ushr (8 * b)).toByte()
        }
        return Base64.Default.encode(bytes).also { bytes.fill(0) }
    }

    /** Zera os números na memória. Depois disso ela não compara nem exporta. */
    fun clear() {
        cleared = true
        values.fill(0f)
    }

    override fun toString(): String = "FaceSignature(***)"

    companion object {
        private const val MIN_SIZE = 32
        private const val MAX_SIZE = 1024
        private const val MAX_BASE64_LENGTH = 8 * MAX_SIZE

        /** Normaliza [raw] (não o altera). `null` = tamanho fora da faixa, número inválido ou vetor nulo. */
        fun of(raw: FloatArray, modelVersion: String): FaceSignature? {
            if (raw.size !in MIN_SIZE..MAX_SIZE || modelVersion.isBlank()) return null
            return normalized(DoubleArray(raw.size) { raw[it].toDouble() }, modelVersion)
        }

        /** Lê o que [toBase64] escreveu. `null` = texto que não é uma assinatura. */
        fun fromBase64(text: String, modelVersion: String): FaceSignature? {
            if (text.length > MAX_BASE64_LENGTH) return null
            val bytes = try {
                Base64.Default.decode(text)
            } catch (_: IllegalArgumentException) {
                return null
            }
            if (bytes.size % 4 != 0) return null
            val raw = FloatArray(bytes.size / 4) { i ->
                var bits = 0
                for (b in 0 until 4) bits = bits or ((bytes[i * 4 + b].toInt() and 0xFF) shl (8 * b))
                Float.fromBits(bits)
            }
            bytes.fill(0)
            return of(raw, modelVersion).also { raw.fill(0f) }
        }

        internal fun normalized(sum: DoubleArray, modelVersion: String): FaceSignature? {
            var squared = 0.0
            for (value in sum) squared += value * value
            val norm = sqrt(squared)
            if (!norm.isFinite() || norm < 1e-9) return null
            return FaceSignature(FloatArray(sum.size) { (sum[it] / norm).toFloat() }, modelVersion)
        }
    }
}

/** O resultado de juntar as fotos do cadastro. */
sealed interface FaceEnrollment {
    /** @property weakestCosine a menor semelhança entre duas das fotos: perto do corte = cadastro fraco. */
    class Composed(val signature: FaceSignature, val weakestCosine: Double) : FaceEnrollment

    /** Veio menos foto que o pedido. */
    data object NotEnough : FaceEnrollment

    /** As fotos não são da mesma pessoa, ou uma delas saiu ruim demais. */
    data object DifferentPeople : FaceEnrollment

    /** Assinaturas de modelos diferentes não se juntam. */
    data object DifferentModels : FaceEnrollment

    companion object {
        /** Fotos do cadastro. */
        const val PHOTOS: Int = 3

        /**
         * Média normalizada das fotos, depois de conferir que TODOS os pares são da mesma pessoa pelo corte da [scale].
         * Não apaga as assinaturas recebidas.
         */
        fun compose(signatures: List<FaceSignature>, scale: FaceSimilarityScale, minPhotos: Int = PHOTOS): FaceEnrollment {
            if (signatures.isEmpty() || signatures.size < minPhotos) return NotEnough
            var weakest = 1.0
            for (i in signatures.indices) {
                for (j in i + 1 until signatures.size) {
                    val cosine = signatures[i].cosine(signatures[j]) ?: return DifferentModels
                    if (cosine < scale.cosineCutoff) return DifferentPeople
                    weakest = minOf(weakest, cosine)
                }
            }
            val sum = DoubleArray(signatures.first().size)
            signatures.forEach { it.addTo(sum) }
            val signature = FaceSignature.normalized(sum, signatures.first().modelVersion)
            sum.fill(0.0)
            return if (signature == null) DifferentPeople else Composed(signature, weakest)
        }
    }
}
