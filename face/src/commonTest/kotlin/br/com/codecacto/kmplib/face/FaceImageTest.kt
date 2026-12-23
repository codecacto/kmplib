package br.com.codecacto.kmplib.face

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FaceImageTest {
    private val target = FaceLandmarks.of(
        FacePoint(38.2946f, 51.6963f),
        FacePoint(73.5318f, 51.5014f),
        FacePoint(56.0252f, 71.7366f),
        FacePoint(41.5493f, 92.3655f),
        FacePoint(70.7299f, 92.2041f),
    )

    @Test
    fun rostoJaNoLugarNaoEMexido() {
        val t = assertNotNull(FaceAligner.transformFor(target))
        assertEquals(1.0, t.a, 1e-5)
        assertEquals(0.0, t.b, 1e-5)
        assertEquals(0.0, t.tx, 1e-3)
        assertEquals(0.0, t.ty, 1e-3)
    }

    @Test
    fun rostoMaiorDeslocadoEGiradoVoltaAosAlvos() {
        // Gira 90 graus, dobra o tamanho e desloca.
        fun move(p: FacePoint) = FacePoint(-2f * p.y + 400f, 2f * p.x + 30f)
        val moved = FaceLandmarks(
            move(target.imageLeftEye), move(target.imageRightEye), move(target.nose),
            move(target.imageLeftMouth), move(target.imageRightMouth),
        )
        val t = assertNotNull(FaceAligner.transformFor(moved))
        val eye = moved.imageLeftEye
        assertEquals(38.2946, t.a * eye.x - t.b * eye.y + t.tx, 0.01)
        assertEquals(51.6963, t.b * eye.x + t.a * eye.y + t.ty, 0.01)
    }

    @Test
    fun recorteSeparaOsCanaisNaOrdemRgb() {
        val bytes = ByteArray(112 * 112 * 3) { if (it % 3 == 0) 200.toByte() else if (it % 3 == 1) 100 else 50 }
        val out = assertNotNull(FaceAligner.align(RgbImage(112, 112, bytes), target))
        val middle = 56 * 112 + 56
        assertEquals(listOf(200f, 100f, 50f), listOf(out[middle], out[112 * 112 + middle], out[2 * 112 * 112 + middle]))
    }

    @Test
    fun pontosCoincidentesNaoAlinham() {
        val p = FacePoint(10f, 10f)
        assertNull(FaceAligner.transformFor(FaceLandmarks.of(p, p, p, p, p)))
    }

    @Test
    fun ordemDosOlhosNaoDependeDeQuemChamouDeEsquerdo() {
        val swapped = FaceLandmarks.of(target.imageRightEye, target.imageLeftEye, target.nose, target.imageRightMouth, target.imageLeftMouth)
        assertEquals(target.imageLeftEye, swapped.imageLeftEye)
        assertEquals(target.imageRightMouth, swapped.imageRightMouth)
    }

    @Test
    fun rotacaoLevaCadaCantoAoLugarCerto() {
        // Buffer deitado de 4 x 3; em pé com 90 graus fica 3 x 4.
        assertEquals(0 to 2, uprightToBuffer(0, 0, 4, 3, 90))
        assertEquals(3 to 0, uprightToBuffer(2, 3, 4, 3, 90))
        assertEquals(3 to 0, uprightToBuffer(0, 0, 4, 3, 270))
        assertEquals(3 to 2, uprightToBuffer(0, 0, 4, 3, 180))
        assertEquals(1 to 2, uprightToBuffer(1, 2, 4, 3, 0))
    }

    @Test
    fun rotacaoNuncaRepetePontoNemSaiDoBuffer() {
        for (rotation in listOf(0, 90, 180, 270)) {
            val width = if (rotation % 180 == 0) 4 else 3
            val height = if (rotation % 180 == 0) 3 else 4
            val seen = buildSet { for (y in 0 until height) for (x in 0 until width) add(uprightToBuffer(x, y, 4, 3, rotation)) }
            assertEquals(12, seen.size)
            assertTrue(seen.all { (x, y) -> x in 0..3 && y in 0..2 })
        }
    }

    @Test
    fun olhoFechadoMedeMenosQueAbertoMesmoComACabecaTombada() {
        fun eye(half: Float) = listOf(FacePoint(0f, 0f), FacePoint(10f, -half), FacePoint(20f, 0f), FacePoint(10f, half))
        val open = assertNotNull(eyeOpennessFromContour(eye(3f), 1f, 0f))
        val closed = assertNotNull(eyeOpennessFromContour(eye(0.8f), 1f, 0f))
        assertTrue(open > 0.9f && closed < 0.1f)
        val tilted = eye(3f).map { FacePoint(-it.y, it.x) }
        assertTrue(abs(assertNotNull(eyeOpennessFromContour(tilted, 0f, 1f)) - open) < 1e-4)
    }

    @Test
    fun imagemLisaNaoTemNitidez() {
        val flat = object : FaceFrame {
            override val width = 200
            override val height = 200
            override fun luma(x: Int, y: Int) = 128
            override fun copyRgb(): RgbImage? = null
        }
        val light = measureLight(flat, FaceBox(20f, 20f, 180f, 180f))
        assertEquals(0f, light.sharpness)
        assertEquals(0.502f, light.brightness, 0.001f)
    }

    @Test
    fun caixaForaDoQuadroNaoQuebraAMedida() {
        assertTrue(measureLight(FakeFrame(), FaceBox(-50f, -50f, 900f, 900f)).sharpness > 0f)
        assertEquals(0f, measureLight(FakeFrame(), FaceBox(900f, 900f, 950f, 950f)).brightness)
    }

    @Test
    fun fotoFechadaZeraAImagem() {
        val image = RgbImage(2, 2, ByteArray(12) { 9 })
        val photo = FacePhoto(image)
        photo.close()
        assertTrue(image.bytes.all { it == 0.toByte() })
        assertNull(photo.toJpeg())
    }
}
