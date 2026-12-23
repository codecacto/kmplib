package br.com.codecacto.kmplib.face

import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FaceSignatureTest {

    @Test
    fun exportaFloat32LittleEndianEm512Bytes() {
        val raw = FloatArray(128).also { it[0] = 5f }
        val bytes = Base64.Default.decode(assertNotNull(FaceSignature.of(raw, VERSION)).toBase64())
        assertEquals(512, bytes.size)
        // 1.0f = 0x3F800000, com o byte menos significativo primeiro.
        assertEquals(listOf<Byte>(0, 0, 0x80.toByte(), 0x3F), bytes.take(4))
    }

    @Test
    fun idaEVoltaPeloTextoDaAMesmaAssinatura() {
        val original = signature(0.6)
        val back = assertNotNull(FaceSignature.fromBase64(original.toBase64(), VERSION))
        assertEquals(1.0, assertNotNull(original.cosine(back)), 1e-5)
    }

    @Test
    fun recusaTextoQueNaoEAssinatura() {
        assertNull(FaceSignature.fromBase64("nao-e-vetor", VERSION))
        assertNull(FaceSignature.fromBase64("", VERSION))
        assertNull(FaceSignature.fromBase64(Base64.Default.encode(ByteArray(510) { 1 }), VERSION))
        assertNull(FaceSignature.fromBase64("A".repeat(20_000), VERSION))
    }

    @Test
    fun recusaVetorNuloOuComNumeroInvalido() {
        assertNull(FaceSignature.of(FloatArray(128), VERSION))
        assertNull(FaceSignature.of(FloatArray(128) { Float.NaN }, VERSION))
        assertNull(FaceSignature.of(FloatArray(128).also { it[3] = Float.POSITIVE_INFINITY }, VERSION))
        assertNull(FaceSignature.of(FloatArray(4) { 1f }, VERSION))
    }

    @Test
    fun textoDaAssinaturaNaoMostraNumeros() {
        assertEquals("FaceSignature(***)", signature(0.6).toString())
    }

    @Test
    fun depoisDeApagadaNaoCompara() {
        val first = signature(1.0)
        first.clear()
        assertNull(first.cosine(signature(1.0)))
    }

    @Test
    fun cadastroJuntaTresFotosDaMesmaPessoa() {
        val scale = FaceSimilarityScale(0.4)
        val photos = listOf(signature(0.95, 1), signature(0.95, 2), signature(0.95, 3))
        val composed = assertIs<FaceEnrollment.Composed>(FaceEnrollment.compose(photos, scale))
        assertEquals(0.9025, composed.weakestCosine, 1e-4)
        // A média fica mais perto do rosto "de verdade" do que cada foto sozinha.
        assertTrue(assertNotNull(composed.signature.cosine(signature(1.0))) > 0.95)
    }

    @Test
    fun cadastroRecusaPessoaDiferenteNoMeioDasFotos() {
        val photos = listOf(signature(1.0), signature(0.95), signature(0.1))
        assertEquals(FaceEnrollment.DifferentPeople, FaceEnrollment.compose(photos, FaceSimilarityScale(0.4)))
    }

    @Test
    fun cadastroRecusaPoucasFotosEModelosMisturados() {
        val scale = FaceSimilarityScale(0.4)
        assertEquals(FaceEnrollment.NotEnough, FaceEnrollment.compose(listOf(signature(1.0)), scale))
        assertEquals(FaceEnrollment.NotEnough, FaceEnrollment.compose(emptyList(), scale, minPhotos = 0))
        val mixed = listOf(signature(1.0), signature(1.0), signature(1.0, version = "outra"))
        assertEquals(FaceEnrollment.DifferentModels, FaceEnrollment.compose(mixed, scale))
    }

    @Test
    fun observacaoNaoMostraMedidasNoTexto() {
        assertFalse(observation(face()).toString().contains("290"))
    }
}
