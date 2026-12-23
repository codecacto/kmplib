package br.com.codecacto.kmplib.face

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class LivenessTest {
    private val policy = LivenessPolicy()

    private fun tracker(vararg actions: LivenessAction) =
        LivenessTracker(LivenessChallenge(actions.toList()), policy, observation(face()), startedAt = 0)

    private fun doing(action: LivenessAction, returning: Boolean, index: Int = 0) = LivenessStep.Doing(action, returning, index)

    @Test
    fun sorteioTrazAcoesDiferentesETodasSaemAlgumaVez() {
        val drawn = (0 until 200).map { LivenessChallenge.random(steps = 2, random = Random(it)) }
        assertEquals(true, drawn.all { it.actions.distinct().size == 2 })
        assertEquals(LivenessAction.entries.toSet(), drawn.map { it.actions.first() }.toSet())
        assertFailsWith<IllegalArgumentException> { LivenessChallenge.random(steps = 4) }
    }

    @Test
    fun piscarExigeFecharEAbrir() {
        val tracker = tracker(LivenessAction.BLINK)
        assertEquals(doing(LivenessAction.BLINK, false), tracker.onFrame(observation(face()), 100))
        assertEquals(doing(LivenessAction.BLINK, true), tracker.onFrame(observation(face(eyes = 0.1f)), 200))
        assertEquals(doing(LivenessAction.BLINK, true), tracker.onFrame(observation(face(eyes = 0.1f)), 300))
        assertEquals(LivenessStep.Passed, tracker.onFrame(observation(face()), 400))
    }

    @Test
    fun olhoQueNaoFoiMedidoNaoContaComoPiscada() {
        val tracker = tracker(LivenessAction.BLINK)
        assertEquals(doing(LivenessAction.BLINK, false), tracker.onFrame(observation(face(eyes = null)), 100))
        assertEquals(doing(LivenessAction.BLINK, false), tracker.onFrame(observation(face(yaw = 30f, eyes = 0.1f)), 200))
    }

    @Test
    fun virarParaOLadoErradoNaoConta() {
        // Sem espelho, a esquerda da pessoa é a direita da imagem.
        val tracker = tracker(LivenessAction.TURN_LEFT)
        assertEquals(doing(LivenessAction.TURN_LEFT, false), tracker.onFrame(observation(face(yaw = 30f, noseShift = -0.2f)), 100))
        assertEquals(doing(LivenessAction.TURN_LEFT, true), tracker.onFrame(observation(face(yaw = 30f, noseShift = 0.2f)), 200))
        assertEquals(LivenessStep.Passed, tracker.onFrame(observation(face()), 300))
    }

    @Test
    fun sinalDoAnguloDaPlataformaNaoImporta() {
        for (yaw in listOf(-30f, 30f)) {
            val tracker = tracker(LivenessAction.TURN_RIGHT)
            assertEquals(doing(LivenessAction.TURN_RIGHT, true), tracker.onFrame(observation(face(yaw = yaw, noseShift = -0.2f)), 100))
        }
    }

    @Test
    fun fotoPlanaInclinadaNaoPassaPorCabecaVirada() {
        val tracker = tracker(LivenessAction.TURN_LEFT)
        assertEquals(doing(LivenessAction.TURN_LEFT, false), tracker.onFrame(observation(face(yaw = 30f, noseShift = 0.01f)), 100))
    }

    @Test
    fun cadaAcaoTemOSeuTempo() {
        val tracker = tracker(LivenessAction.BLINK, LivenessAction.TURN_RIGHT)
        tracker.onFrame(observation(face(eyes = 0.1f)), 7_000)
        assertEquals(doing(LivenessAction.TURN_RIGHT, false, 1), tracker.onFrame(observation(face()), 7_500))
        assertEquals(doing(LivenessAction.TURN_RIGHT, false, 1), tracker.onFrame(observation(face()), 15_000))
        assertEquals(LivenessStep.Failed(LivenessFailure.TIMEOUT), tracker.onFrame(observation(face()), 15_600))
    }

    @Test
    fun umQuadroSemRostoEToleradoESumicoNao() {
        val watcher = FaceContinuity(policy, observation(face()), 0)
        assertNull(watcher.check(observation(face(count = 0)), 300))
        assertNull(watcher.check(observation(face()), 600))
        assertNull(watcher.check(observation(face(count = 0)), 900))
        assertEquals(LivenessFailure.FACE_LOST, watcher.check(observation(face(count = 0)), 1_400))
    }

    @Test
    fun rostoQueVoltaDepoisDoSumicoNaoContinua() {
        val watcher = FaceContinuity(policy, observation(face()), 0)
        assertEquals(LivenessFailure.FACE_LOST, watcher.check(observation(face()), 5_000))
    }

    @Test
    fun trocaDeRostoEPercebida() {
        fun watcher() = FaceContinuity(policy, observation(face()), 0)
        assertEquals(LivenessFailure.FACE_CHANGED, watcher().check(observation(face(trackingId = 8)), 100))
        assertEquals(LivenessFailure.FACE_CHANGED, watcher().check(observation(face(centerX = 400f, trackingId = null)), 100))
        assertEquals(LivenessFailure.MANY_FACES, watcher().check(observation(face(count = 2)), 100))
        assertNull(watcher().check(observation(face(centerX = 260f, trackingId = null)), 100))
    }
}
