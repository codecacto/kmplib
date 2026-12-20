package br.com.codecacto.kmplib.camera.guided

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.LayoutDirection
import br.com.codecacto.kmplib.camera.analysis.CameraFrameAnalysisConfig
import br.com.codecacto.kmplib.camera.analysis.LumaFrame
import br.com.codecacto.kmplib.camera.analysis.NormalizedRect
import br.com.codecacto.kmplib.core.time.MonotonicTimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuidedFrameAnalysisTest {

    private var agoraMs = 1_000L
    private val relogio = MonotonicTimeSource { agoraMs * 1_000_000L }
    private val quadro = LumaFrame(ByteArray(64 * 48) { 120 }, 64, 48)

    @Test
    fun throttlesByMinInterval() {
        val a = GuidedFrameAnalysis(CameraFrameAnalysisConfig(minIntervalMillis = 100), relogio)
        assertTrue(a.wantsFrame())
        a.submit(quadro)
        assertNotNull(a.signals.value)
        agoraMs += 50
        assertFalse(a.wantsFrame())
        agoraMs += 50
        assertTrue(a.wantsFrame())
    }

    @Test
    fun shakeCountsForHoldWindowOnly() {
        val a = GuidedFrameAnalysis(CameraFrameAnalysisConfig(shakeHoldMillis = 1_500), relogio)
        a.markShake()
        a.submit(quadro)
        assertTrue(a.signals.value!!.deviceShaking)
        agoraMs += 1_600
        a.submit(quadro)
        assertFalse(a.signals.value!!.deviceShaking)
    }

    @Test
    fun accelerometerOffIgnoresShake() {
        val a = GuidedFrameAnalysis(CameraFrameAnalysisConfig(useAccelerometer = false), relogio)
        a.markShake()
        a.submit(quadro)
        assertFalse(a.signals.value!!.deviceShaking)
    }

    @Test
    fun clearDropsSignalsAndRestartsStability() {
        val a = GuidedFrameAnalysis(CameraFrameAnalysisConfig(stableFrames = 1), relogio)
        repeat(3) { a.submit(quadro); agoraMs += 100 }
        assertTrue(a.signals.value!!.stableFrames >= 2)
        a.clear()
        assertNull(a.signals.value)
        a.submit(quadro)
        assertEquals(0, a.signals.value!!.stableFrames)
    }

    @Test
    fun usesTheGuideAsRegion() {
        val a = GuidedFrameAnalysis(CameraFrameAnalysisConfig(detectRectangle = false), relogio)
        a.guide = NormalizedRect(0.1f, 0.1f, 0.9f, 0.9f)
        a.submit(quadro)
        assertEquals(br.com.codecacto.kmplib.camera.analysis.FrameRegion.GUIDE, a.signals.value!!.region)
    }

    @Test
    fun guideRectFollowsAlignment() {
        assertEquals(NormalizedRect(0.1f, 0.25f, 0.9f, 0.75f), guideNormalizedRect(Alignment.Center, 0.8f, 0.5f))
        assertEquals(NormalizedRect(0f, 0f, 0.5f, 0.4f), guideNormalizedRect(Alignment.TopStart, 0.5f, 0.4f))
        assertEquals(
            NormalizedRect(0.5f, 0f, 1f, 0.4f),
            guideNormalizedRect(Alignment.TopStart, 0.5f, 0.4f, LayoutDirection.Rtl),
        )
    }
}
