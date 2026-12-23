package br.com.codecacto.kmplib.face

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class FaceMatcherTest {
    private val scale = FaceSimilarityScale(0.4)
    private val matcher = FaceMatcher(scale)

    @Test
    fun corteDoModeloViraSetentaNaEscalaDoProduto() {
        assertEquals(0.70, scale.toScore(0.4), 1e-9)
        assertEquals(0.0, scale.toScore(-0.3))
        assertEquals(1.0, scale.toScore(1.0))
        assertEquals(0.35, scale.toScore(0.2), 1e-9)
        assertEquals(0.85, scale.toScore(0.7), 1e-9)
        assertEquals(0.0, scale.toScore(Double.NaN))
    }

    @Test
    fun conversaoNuncaDesceEVoltaAoMesmoCosseno() {
        var previous = -1.0
        for (i in 0..100) {
            val cosine = i / 100.0
            val score = scale.toScore(cosine)
            assertEquals(true, score >= previous)
            assertEquals(cosine, scale.toCosine(score), 1e-9)
            previous = score
        }
    }

    @Test
    fun versaoDiferenteNaoViraNotaZero() {
        assertEquals(FaceComparison.DifferentModel, matcher.compare(signature(1.0, version = "velha"), signature(1.0)))
    }

    @Test
    fun achaAPessoaEContaOsDeOutraVersao() {
        val found = matcher.bestMatch(
            signature(1.0),
            listOf(
                FaceCandidate("ana", signature(0.1)),
                FaceCandidate("bia", signature(0.9)),
                FaceCandidate("caio", signature(1.0, version = "velha")),
            ),
        )
        val match = assertIs<FaceSearch.Found<String>>(found)
        assertEquals("bia", match.value)
        assertEquals(1, match.skipped)
    }

    @Test
    fun doisParecidosDemaisNaoSaoEscolhidos() {
        val result = matcher.bestMatch(
            signature(1.0),
            listOf(FaceCandidate("ana", signature(0.90, 1)), FaceCandidate("bia", signature(0.89, 2))),
        )
        assertEquals("ana" to "bia", assertIs<FaceSearch.Ambiguous<String>>(result).let { it.first to it.second })
    }

    @Test
    fun ninguemAcimaDoCorteDevolveAMelhorNota() {
        val result = matcher.bestMatch(signature(1.0), listOf(FaceCandidate("ana", signature(0.2))))
        assertEquals(0.35, assertIs<FaceSearch.NotFound>(result).bestScore ?: -1.0, 1e-6)
    }

    @Test
    fun listaVaziaOuSoDeOutraVersaoNaoTemNota() {
        assertNull(assertIs<FaceSearch.NotFound>(matcher.bestMatch(signature(1.0), emptyList<FaceCandidate<String>>())).bestScore)
        val old = matcher.bestMatch(signature(1.0), listOf(FaceCandidate("ana", signature(1.0, version = "velha"))))
        assertEquals(FaceSearch.NotFound(null, 1), old)
    }
}
