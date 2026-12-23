package br.com.codecacto.kmplib.face

import br.com.codecacto.kmplib.core.time.MonotonicTimeSource
import kotlin.math.sqrt

internal const val VERSION = "teste-r1"

/** Vetor de 128 com o cosseno pedido em relação a `axis(0)`. */
internal fun vector(cosine: Double, otherAxis: Int = 1): FloatArray = FloatArray(128).also {
    it[0] = cosine.toFloat()
    it[otherAxis] = sqrt(1.0 - cosine * cosine).toFloat()
}

internal fun signature(cosine: Double, otherAxis: Int = 1, version: String = VERSION): FaceSignature =
    checkNotNull(FaceSignature.of(vector(cosine, otherAxis), version))

/** Rosto de frente, no centro de um quadro 480 x 640. [noseShift] em distâncias entre os olhos. */
internal fun face(
    yaw: Float = 0f,
    eyes: Float? = 0.95f,
    noseShift: Float = 0f,
    trackingId: Int? = 7,
    centerX: Float = 240f,
    count: Int = 1,
): DetectedFaces = if (count == 0) {
    DetectedFaces(0)
} else {
    DetectedFaces(
        count = count,
        box = FaceBox(centerX - 100f, 220f, centerX + 100f, 420f),
        yawDegrees = yaw,
        eyeOpenness = eyes,
        landmarks = FaceLandmarks.of(
            eyeA = FacePoint(centerX - 40f, 290f),
            eyeB = FacePoint(centerX + 40f, 290f),
            nose = FacePoint(centerX + noseShift * 80f, 335f),
            mouthA = FacePoint(centerX - 32f, 380f),
            mouthB = FacePoint(centerX + 32f, 380f),
        ),
        trackingId = trackingId,
    )
}

internal fun observation(faces: DetectedFaces, brightness: Float = 0.5f, sharpness: Float = 100f) = FaceObservation(
    frameWidth = 480,
    frameHeight = 640,
    faceCount = faces.count,
    box = faces.box,
    yawDegrees = faces.yawDegrees,
    pitchDegrees = faces.pitchDegrees,
    rollDegrees = faces.rollDegrees,
    eyeOpenness = faces.eyeOpenness,
    landmarks = faces.landmarks,
    trackingId = faces.trackingId,
    brightness = brightness,
    sharpness = sharpness,
)

/** Quadriculado: claro o bastante e cheio de borda, para passar na luz e na nitidez. */
internal class FakeFrame : FaceFrame {
    override val width = 480
    override val height = 640
    val copies = mutableListOf<RgbImage>()

    override fun luma(x: Int, y: Int): Int = if ((x / 5 + y / 5) % 2 == 0) 90 else 170

    override fun copyRgb(): RgbImage =
        RgbImage(width, height, ByteArray(width * height * 3) { 1 }).also { copies += it }
}

internal class FakeEmbedder(private val outputs: MutableList<FloatArray?>) : FaceEmbedder {
    var closed = false
    override fun embed(input: FloatArray): FloatArray? = if (outputs.isEmpty()) null else outputs.removeAt(0)?.copyOf()
    override fun close() {
        closed = true
    }
}

internal class FakeClock(var millis: Long = 1_000) : MonotonicTimeSource {
    override fun elapsedNanos(): Long = millis * 1_000_000
}

internal fun descriptor(android: FaceModelFile? = null, ios: FaceModelFile? = null) =
    FaceModelDescriptor(VERSION, android, ios, cosineCutoff = 0.4)
