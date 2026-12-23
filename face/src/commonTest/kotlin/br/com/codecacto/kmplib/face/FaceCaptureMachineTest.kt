package br.com.codecacto.kmplib.face

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FaceCaptureMachineTest {
    private val clock = FakeClock()
    private val frame = FakeFrame()

    private fun machine(
        mode: FaceCaptureMode = FaceCaptureMode.VERIFY,
        config: FaceCaptureConfig = FaceCaptureConfig(allowedActions = setOf(LivenessAction.BLINK)),
        vararg outputs: FloatArray?,
    ) = FaceCaptureMachine(FaceEngine(descriptor(), FakeEmbedder(outputs.toMutableList())), mode, config, clock = clock)

    private fun FaceCaptureMachine.show(faces: DetectedFaces, times: Int = 1): FaceCaptureState {
        repeat(times) {
            clock.millis += 100
            onFrame(frame, faces)
        }
        return state.value
    }

    private fun FaceCaptureMachine.blink() {
        show(face(eyes = 0.05f))
        show(face())
    }

    @Test
    fun conferenciaCompletaEntregaAssinaturaEFoto() {
        val machine = machine(outputs = arrayOf(vector(1.0), vector(0.9)))
        assertEquals(FaceCaptureState.Guiding(emptyList()), machine.show(face(), 2))
        assertEquals(FaceCaptureState.Challenge(LivenessAction.BLINK, false, 1, 1), machine.show(face()))
        assertEquals(FaceCaptureState.Challenge(LivenessAction.BLINK, true, 1, 1), machine.show(face(eyes = 0.05f)))
        assertEquals(FaceCaptureState.Guiding(emptyList()), machine.show(face()))
        val done = assertIs<FaceCaptureState.Completed>(machine.show(face(), 3))
        assertTrue(assertNotNull(done.signature.cosine(signature(1.0))) > 0.9)
        assertEquals(VERSION, done.signature.modelVersion)
        assertTrue(frame.copies.last().bytes.any { it != 0.toByte() })
        done.photo.close()
        // Nenhuma cópia do quadro sobra na memória.
        assertTrue(frame.copies.all { copy -> copy.bytes.all { it == 0.toByte() } })
    }

    @Test
    fun cadastroSoTerminaComTresFotos() {
        val machine = machine(FaceCaptureMode.ENROLL, outputs = arrayOf(vector(1.0), vector(0.95, 2), vector(0.95, 3)))
        machine.show(face(), 3)
        machine.blink()
        assertEquals(FaceCaptureState.Processing, machine.show(face(), 3))
        assertIs<FaceCaptureState.Completed>(machine.show(face(), 3))
        assertEquals(3, frame.copies.size)
    }

    @Test
    fun quadroRuimOrientaENaoFotografa() {
        val machine = machine(outputs = arrayOf(vector(1.0)))
        machine.show(face(), 2)
        assertEquals(FaceCaptureState.Guiding(listOf(FaceQualityIssue.TURNED)), machine.show(face(yaw = 25f)))
        assertEquals(FaceCaptureState.Guiding(emptyList()), machine.show(face(), 2))
        assertEquals(0, frame.copies.size)
    }

    @Test
    fun pessoaDiferenteDepoisDoDesafioNaoConfere() {
        val machine = machine(outputs = arrayOf(vector(1.0), vector(0.1)))
        machine.show(face(), 3)
        machine.blink()
        val failed = assertIs<FaceCaptureState.Failed>(machine.show(face(), 3))
        assertEquals(FaceCaptureFailure.FACE_CHANGED, failed.reason)
        assertNotNull(failed.photo)
    }

    @Test
    fun trocaDeRostoNoMeioFalhaComAFotoDoComeco() {
        val machine = machine(outputs = arrayOf(vector(1.0)))
        machine.show(face(), 3)
        val failed = assertIs<FaceCaptureState.Failed>(machine.show(face(trackingId = 99)))
        assertEquals(FaceCaptureFailure.FACE_CHANGED, failed.reason)
        assertNotNull(failed.photo)
    }

    @Test
    fun desafioNaoFeitoAcabaPorTempo() {
        val machine = machine(outputs = arrayOf(vector(1.0)))
        machine.show(face(), 3)
        val failed = assertIs<FaceCaptureState.Failed>(machine.show(face(), 90))
        assertEquals(FaceCaptureFailure.CHALLENGE_TIMEOUT, failed.reason)
    }

    @Test
    fun semQuadroBomAcabaPorTempoESemRostoNaoTemFoto() {
        val config = FaceCaptureConfig(guidingTimeoutMillis = 1_000)
        val withFace = assertIs<FaceCaptureState.Failed>(machine(config = config).show(face(yaw = 40f), 13))
        assertEquals(FaceCaptureFailure.NO_GOOD_FRAME, withFace.reason)
        assertNotNull(withFace.photo)
        assertNull(assertIs<FaceCaptureState.Failed>(machine(config = config).show(face(count = 0), 13)).photo)
    }

    @Test
    fun motorQueNaoRespondeViraFalhaENuncaAssinatura() {
        val machine = machine(outputs = arrayOf(null))
        assertEquals(FaceCaptureFailure.ENGINE_FAILED, assertIs<FaceCaptureState.Failed>(machine.show(face(), 3)).reason)
    }

    @Test
    fun assinaturaDeTamanhoErradoEFalhaDoMotor() {
        val machine = machine(outputs = arrayOf(FloatArray(512) { 1f }))
        assertEquals(FaceCaptureFailure.ENGINE_FAILED, assertIs<FaceCaptureState.Failed>(machine.show(face(), 3)).reason)
    }

    @Test
    fun depoisDoResultadoSoRecomecaQuandoPedem() {
        val machine = machine(outputs = arrayOf(null, vector(1.0)))
        val failed = machine.show(face(), 3)
        assertEquals(failed, machine.show(face(), 5))
        machine.requestRestart()
        assertEquals(FaceCaptureState.Guiding(emptyList()), machine.show(face()))
        // A foto entregue continua do app.
        assertTrue(frame.copies.first().bytes.any { it != 0.toByte() })
    }

    @Test
    fun sairNoMeioApagaAFoto() {
        val machine = machine(outputs = arrayOf(vector(1.0)))
        machine.show(face(), 3)
        machine.release()
        assertTrue(frame.copies.isNotEmpty() && frame.copies.all { copy -> copy.bytes.all { it == 0.toByte() } })
    }
}
