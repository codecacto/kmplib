package br.com.codecacto.kmplib.face

import kotlin.test.Test
import kotlin.test.assertEquals

class FaceQualityPolicyTest {
    private val policy = FaceQualityPolicy()

    private fun observation(
        box: FaceBox = FaceBox(140f, 220f, 340f, 420f),
        yaw: Float = 0f,
        roll: Float = 0f,
        eyes: Float? = 0.9f,
        withLandmarks: Boolean = true,
        light: Float = 0.5f,
        sharpness: Float = 100f,
    ) = FaceObservation(
        frameWidth = 480,
        frameHeight = 640,
        faceCount = 1,
        box = box,
        yawDegrees = yaw,
        rollDegrees = roll,
        eyeOpenness = eyes,
        landmarks = if (withLandmarks) face().landmarks else null,
        brightness = light,
        sharpness = sharpness,
    )

    @Test
    fun quadroBomNaoTemProblema() = assertEquals(emptyList(), policy.evaluate(observation()))

    @Test
    fun semRostoEComVariosRostos() {
        assertEquals(listOf(FaceQualityIssue.NO_FACE), policy.evaluate(FaceObservation(480, 640, faceCount = 0)))
        assertEquals(listOf(FaceQualityIssue.MANY_FACES), policy.evaluate(observation(face(count = 2))))
    }

    @Test
    fun cadaDefeitoApontaOSeuProblema() {
        assertEquals(listOf(FaceQualityIssue.TOO_FAR), policy.evaluate(observation(box = FaceBox(200f, 280f, 280f, 360f))))
        assertEquals(listOf(FaceQualityIssue.TOO_CLOSE), policy.evaluate(observation(box = FaceBox(10f, 90f, 470f, 550f))))
        assertEquals(listOf(FaceQualityIssue.OFF_CENTER), policy.evaluate(observation(box = FaceBox(0f, 220f, 200f, 420f))))
        assertEquals(listOf(FaceQualityIssue.TOO_DARK), policy.evaluate(observation(light = 0.1f)))
        assertEquals(listOf(FaceQualityIssue.TOO_BRIGHT), policy.evaluate(observation(light = 0.95f)))
        assertEquals(listOf(FaceQualityIssue.TURNED), policy.evaluate(observation(yaw = -25f)))
        assertEquals(listOf(FaceQualityIssue.TILTED), policy.evaluate(observation(roll = 30f)))
        assertEquals(listOf(FaceQualityIssue.EYES_CLOSED), policy.evaluate(observation(eyes = null)))
        assertEquals(listOf(FaceQualityIssue.FACE_COVERED), policy.evaluate(observation(withLandmarks = false)))
        assertEquals(listOf(FaceQualityIssue.BLURRED), policy.evaluate(observation(sharpness = 1f)))
    }
}
