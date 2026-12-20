package br.com.codecacto.kmplib.camera.analysis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CameraFrameAnalyzerTest {

    private val w = 480
    private val h = 640

    /** Quadro em pé `w`×`h` com a luma dada por pixel. */
    private fun frame(width: Int = w, height: Int = h, luma: (Int, Int) -> Int): LumaFrame {
        val data = ByteArray(width * height)
        for (y in 0 until height) for (x in 0 until width) data[y * width + x] = luma(x, y).coerceIn(0, 255).toByte()
        return LumaFrame(data, width, height)
    }

    /** Ruído determinístico (textura fina, para nitidez). */
    private fun noise(x: Int, y: Int): Int = ((x * 73856093) xor (y * 19349663)).let { ((it ushr 3) and 0x3F) - 32 }

    private val guide = NormalizedRect(0.1f, 0.25f, 0.9f, 0.75f)

    // ----- rotação -------------------------------------------------------------------------

    @Test
    fun lumaFrameRotatesToUpright() {
        // Buffer 3×2: 0 1 2 / 3 4 5
        val data = byteArrayOf(0, 1, 2, 3, 4, 5)
        val r0 = LumaFrame(data, 3, 2, rotationDegrees = 0)
        assertEquals(3, r0.width); assertEquals(2, r0.height); assertEquals(5, r0.luma(2, 1))
        // 90° horário: em pé fica 2×3: 3 0 / 4 1 / 5 2
        val r90 = LumaFrame(data, 3, 2, rotationDegrees = 90)
        assertEquals(2, r90.width); assertEquals(3, r90.height)
        assertEquals(listOf(3, 0, 4, 1, 5, 2), (0 until 3).flatMap { y -> (0 until 2).map { x -> r90.luma(x, y) } })
        val r180 = LumaFrame(data, 3, 2, rotationDegrees = 180)
        assertEquals(listOf(5, 4, 3, 2, 1, 0), (0 until 2).flatMap { y -> (0 until 3).map { x -> r180.luma(x, y) } })
        // 270°: 2 5 / 1 4 / 0 3
        val r270 = LumaFrame(data, 3, 2, rotationDegrees = -90)
        assertEquals(270, r270.rotationDegrees)
        assertEquals(listOf(2, 5, 1, 4, 0, 3), (0 until 3).flatMap { y -> (0 until 2).map { x -> r270.luma(x, y) } })
    }

    @Test
    fun lumaFrameHonorsStridesAndOffset() {
        // pixelStride 2, rowStride 7, offset 1: plano 3×2 intercalado.
        val data = ByteArray(1 + 7 + 6) { 0 }
        data[1] = 10; data[3] = 20; data[5] = 30
        data[8] = 40; data[10] = 50; data[12] = (200).toByte()
        val f = LumaFrame(data, 3, 2, rowStride = 7, pixelStride = 2, offset = 1)
        assertEquals(listOf(10, 20, 30, 40, 50, 200), (0 until 2).flatMap { y -> (0 until 3).map { x -> f.luma(x, y) } })
        assertFailsWith<IllegalArgumentException> { LumaFrame(ByteArray(5), 3, 2) }
        assertFailsWith<IllegalArgumentException> { LumaFrame(ByteArray(6), 0, 2) }
    }

    @Test
    fun rotationFromIosOrientations() {
        // Buffer em paisagem à direita (3), tela em retrato (1) → 90.
        assertEquals(90, rotationForOrientations(3, 1))
        assertEquals(0, rotationForOrientations(3, 3))
        assertEquals(180, rotationForOrientations(3, 4))
        assertEquals(270, rotationForOrientations(3, 2))
        assertEquals(0, rotationForOrientations(1, 99))
        assertEquals(0, normalizeRotation(45))
        assertEquals(90, normalizeRotation(450))
    }

    // ----- brilho e sombra ---------------------------------------------------------------

    @Test
    fun uniformMidGreyIsHalfBrightAndNoShadow() {
        val s = CameraFrameAnalyzer().analyze(frame { _, _ -> 128 }, 0L)
        assertEquals(128f / 255f, s.brightness, 0.01f)
        assertEquals(0f, s.shadow, 0.001f)
        assertEquals(1f, s.uniformity, 0.001f)
        assertEquals(FrameRegion.WHOLE_FRAME, s.region)
        assertNull(s.rectangle)
        assertEquals(w, s.frameWidth); assertEquals(h, s.frameHeight)
    }

    @Test
    fun darkAndBrightFrames() {
        assertTrue(CameraFrameAnalyzer().analyze(frame { _, _ -> 15 }, 0L).brightness < 0.1f)
        assertTrue(CameraFrameAnalyzer().analyze(frame { _, _ -> 250 }, 0L).brightness > 0.95f)
    }

    @Test
    fun halfShadowedGuideShowsShadow() {
        val semRetangulo = CameraFrameAnalysisConfig(detectRectangle = false)
        val s = CameraFrameAnalyzer(semRetangulo).analyze(frame { x, _ -> if (x < w / 2) 200 else 100 }, 0L, guide)
        assertEquals(FrameRegion.GUIDE, s.region)
        assertEquals(0.5f, s.shadow, 0.05f)
        assertEquals(150f / 255f, s.brightness, 0.03f)
    }

    @Test
    fun smallDarkDropletsAreNotShadow() {
        // Papel claro com gotas escuras espalhadas (≈ 10% da área): a sombra ignora.
        val semRetangulo = CameraFrameAnalysisConfig(detectRectangle = false)
        val s = CameraFrameAnalyzer(semRetangulo).analyze(
            frame { x, y -> if ((x / 6 + y / 6) % 10 == 0 && (x % 6) < 4 && (y % 6) < 4) 60 else 210 },
            0L,
            guide,
        )
        assertTrue(s.shadow < 0.1f, "sombra = ${s.shadow}")
    }

    // ----- nitidez -----------------------------------------------------------------------

    @Test
    fun texturedIsSharpFlatAndSmoothAreNot() {
        val nitido = CameraFrameAnalyzer().analyze(frame { x, y -> 128 + noise(x, y) }, 0L)
        val liso = CameraFrameAnalyzer().analyze(frame { _, _ -> 128 }, 0L)
        val borrado = CameraFrameAnalyzer().analyze(frame { x, y -> 128 + (40 * sin(x / 40.0) * cos(y / 40.0)).toInt() }, 0L)
        assertTrue(nitido.sharpness > 0.7f, "nítido = ${nitido.sharpness}")
        assertEquals(0f, liso.sharpness, 0.001f)
        assertTrue(borrado.sharpness < 0.1f, "borrado = ${borrado.sharpness}")
        assertTrue(nitido.laplacianVariance > borrado.laplacianVariance)
    }

    @Test
    fun sharpnessDoesNotDependOnResolution() {
        // A mesma textura (em blocos de 2 px na resolução dobrada) mede parecido.
        val pequeno = CameraFrameAnalyzer().analyze(frame(320, 240) { x, y -> 128 + noise(x, y) }, 0L)
        val grande = CameraFrameAnalyzer().analyze(frame(640, 480) { x, y -> 128 + noise(x / 2, y / 2) }, 0L)
        assertTrue(abs(pequeno.sharpness - grande.sharpness) < 0.15f, "${pequeno.sharpness} × ${grande.sharpness}")
    }

    // ----- movimento e estabilidade ------------------------------------------------------

    @Test
    fun stableAfterNSteadyFrames() {
        val a = CameraFrameAnalyzer(CameraFrameAnalysisConfig(stableFrames = 3))
        val f = frame { x, y -> 128 + noise(x, y) }
        val primeiro = a.analyze(f, 0L)
        assertEquals(0, primeiro.stableFrames); assertFalse(primeiro.isStable); assertEquals(0f, primeiro.motion)
        a.analyze(f, 100L); a.analyze(f, 200L)
        val quarto = a.analyze(f, 300L)
        assertEquals(3, quarto.stableFrames); assertTrue(quarto.isStable)
    }

    @Test
    fun movementAndShakeResetStability() {
        val a = CameraFrameAnalyzer(CameraFrameAnalysisConfig(stableFrames = 2))
        val f = frame { x, y -> 128 + noise(x, y) }
        repeat(3) { a.analyze(f, it * 100L) }
        val mexeu = a.analyze(frame { x, y -> 60 + noise(x + 7, y) }, 400L)
        assertTrue(mexeu.motion > 0.1f); assertEquals(0, mexeu.stableFrames); assertFalse(mexeu.isStable)
        repeat(3) { a.analyze(f, 500L + it * 100L) }
        val chacoalhou = a.analyze(f, 900L, deviceShaking = true)
        assertTrue(chacoalhou.deviceShaking); assertEquals(0, chacoalhou.stableFrames)
        a.reset()
        assertEquals(0, a.analyze(f, 1000L).stableFrames)
    }

    // ----- retângulo ---------------------------------------------------------------------

    /** Papel claro (com gotas) num retângulo girado de [angle] graus sobre fundo escuro. */
    private fun paper(cx: Float, cy: Float, pw: Float, ph: Float, angle: Double = 0.0, background: Int = 50): LumaFrame {
        val c = cos(angle * PI / 180)
        val s = sin(angle * PI / 180)
        return frame { x, y ->
            val dx = x - cx
            val dy = y - cy
            val u = dx * c + dy * s
            val v = -dx * s + dy * c
            if (abs(u) <= pw / 2 && abs(v) <= ph / 2) {
                // Gotas: manchas escuras de ~10 px espalhadas (como no papel hidrossensível).
                if (x % 37 < 10 && y % 29 < 10) 70 else 215
            } else {
                background + noise(x, y) / 4
            }
        }
    }

    @Test
    fun detectsPaperFillingTheGuide() {
        // Moldura 0,1..0,9 × 0,25..0,75 = 384 × 320 px; papel 365 × 304 (≈ 95%).
        val s = CameraFrameAnalyzer().analyze(paper(240f, 320f, 365f, 304f), 0L, guide)
        val r = assertNotNull(s.rectangle)
        assertEquals(FrameRegion.RECTANGLE, s.region)
        assertEquals(0.95f, r.fill, 0.04f)
        assertTrue(r.insideGuide)
        assertFalse(r.touchesFrameEdge)
        assertTrue(r.rectangularity > 0.9f)
        assertTrue(r.confidence >= 0.6f)
        assertEquals(4, r.corners.size)
        assertTrue(abs(r.angleDegrees) < 3f || abs(r.angleDegrees - 180f) < 3f || abs(r.angleDegrees - 90f) < 3f)
        assertTrue(s.brightness > 0.75f, "brilho do papel = ${s.brightness}")
    }

    @Test
    fun paperFarAwayHasLowFillAndBeyondHasHighFill() {
        val longe = assertNotNull(CameraFrameAnalyzer().analyze(paper(240f, 320f, 192f, 160f), 0L, guide).rectangle)
        assertEquals(0.5f, longe.fill, 0.05f)
        val perto = assertNotNull(CameraFrameAnalyzer().analyze(paper(240f, 320f, 440f, 380f), 0L, guide).rectangle)
        assertTrue(perto.fill > 1.1f, "fill = ${perto.fill}")
        assertFalse(perto.insideGuide)
    }

    @Test
    fun rotatedPaperIsStillARectangle() {
        val r = assertNotNull(CameraFrameAnalyzer().analyze(paper(240f, 320f, 300f, 120f, angle = 25.0), 0L).rectangle)
        assertTrue(r.rectangularity > 0.85f, "retangularidade = ${r.rectangularity}")
        assertEquals(25f, r.angleDegrees, 4f)
    }

    @Test
    fun noRectangleOnUniformOrRoundShapesOrLowContrast() {
        assertNull(CameraFrameAnalyzer().analyze(frame { _, _ -> 200 }, 0L, guide).rectangle)
        val circulo = frame { x, y -> if ((x - 240) * (x - 240) + (y - 320) * (y - 320) < 150 * 150) 220 else 40 }
        assertNull(CameraFrameAnalyzer().analyze(circulo, 0L, guide).rectangle)
        // Papel claro sobre mesa clara: não separa → null, nunca palpite.
        assertNull(CameraFrameAnalyzer().analyze(paper(240f, 320f, 365f, 304f, background = 205), 0L, guide).rectangle)
        // Detecção desligada.
        assertNull(CameraFrameAnalyzer(CameraFrameAnalysisConfig(detectRectangle = false)).analyze(paper(240f, 320f, 365f, 304f), 0L, guide).rectangle)
    }

    @Test
    fun paperOutsideTheGuideIsIgnored() {
        // Papel pequeno no canto, longe da moldura central.
        val f = frame { x, y -> if (x < 60 && y < 60) 220 else 40 }
        assertNull(CameraFrameAnalyzer().analyze(f, 0L, guide).rectangle)
    }

    // ----- utilitários e configuração ----------------------------------------------------

    @Test
    fun otsuSplitsBimodal() {
        val t = otsuThreshold(IntArray(1000) { if (it % 2 == 0) 40 else 210 })
        assertTrue(t in 40 until 210)
    }

    @Test
    fun degenerateGuideFallsBackToWholeFrame() {
        assertEquals(NormalizedRect.FULL, NormalizedRect(0.5f, 0.5f, 0.5f, 0.9f).clampedToFrame())
        assertEquals(NormalizedRect(0f, 0f, 1f, 0.5f), NormalizedRect(-1f, -1f, 2f, 0.5f).clampedToFrame())
        val r = NormalizedRect(0.2f, 0.2f, 0.6f, 0.8f)
        assertEquals(0.24f, r.area, 0.0001f)
        assertTrue(r.contains(NormalizedPoint(0.61f, 0.5f), margin = 0.02f))
        assertFalse(r.contains(NormalizedPoint(0.7f, 0.5f)))
    }

    @Test
    fun configRejectsNonsense() {
        assertFailsWith<IllegalArgumentException> { CameraFrameAnalysisConfig(minIntervalMillis = -1) }
        assertFailsWith<IllegalArgumentException> { CameraFrameAnalysisConfig(gridLongSide = 4) }
        assertFailsWith<IllegalArgumentException> { CameraFrameAnalysisConfig(stableFrames = 0) }
        assertFailsWith<IllegalArgumentException> { CameraFrameAnalysisConfig(rectangleMinConfidence = 2f) }
        assertFailsWith<IllegalArgumentException> { CameraFrameAnalysisConfig(sharpnessHalfScale = 0f) }
    }
}

class CameraFrameMaskTest {
    @Test
    fun fillHolesKeepsOutsideAndFillsInside() {
        // 5×5 com anel em volta de um furo central.
        val m = BooleanArray(25) { i -> val x = i % 5; val y = i / 5; x in 1..3 && y in 1..3 && !(x == 2 && y == 2) }
        val f = fillHoles(m, 5, 5)
        assertTrue(f[12])
        assertFalse(f[0])
        assertEquals(9, f.count { it })
    }

    @Test
    fun closingBridgesOnePixelGap() {
        // Duas barras 5×3 separadas por uma coluna vazia.
        val m = BooleanArray(7 * 3) { i -> i % 7 != 3 }
        val c = closeMask(m, 7, 3)
        assertTrue(c.all { it })
    }
}
