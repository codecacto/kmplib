package br.com.codecacto.kmplib.face

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Ponto em pixels do quadro em pé (origem no alto, à esquerda), sem espelho. */
data class FacePoint(val x: Float, val y: Float)

/** Caixa do rosto em pixels do quadro em pé. Pode passar da borda. */
data class FaceBox(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

/**
 * Os pontos do rosto, nomeados pelo lado da IMAGEM, não da pessoa: o Google diz "o olho esquerdo da pessoa" e a
 * Apple não documenta de quem é o esquerdo. Pelo lado da imagem, as duas plataformas dão o mesmo resultado.
 */
class FaceLandmarks internal constructor(
    val imageLeftEye: FacePoint,
    val imageRightEye: FacePoint,
    val nose: FacePoint,
    val imageLeftMouth: FacePoint,
    val imageRightMouth: FacePoint,
) {
    /**
     * Quanto o nariz saiu do meio dos olhos, em distâncias entre os olhos, ao longo da linha deles. Negativo = para a
     * esquerda da imagem. Num rosto de verdade, muda quando a cabeça vira; numa foto plana inclinada, quase não muda.
     */
    internal val noseOffset: Float
        get() {
            val dx = imageRightEye.x - imageLeftEye.x
            val dy = imageRightEye.y - imageLeftEye.y
            val squared = dx * dx + dy * dy
            if (squared <= 0f) return 0f
            val nx = nose.x - (imageLeftEye.x + imageRightEye.x) / 2f
            val ny = nose.y - (imageLeftEye.y + imageRightEye.y) / 2f
            return (nx * dx + ny * dy) / squared
        }

    override fun toString(): String = "FaceLandmarks(***)"

    companion object {
        /** Monta os pontos sem depender de quem chamou qual olho de esquerdo. */
        fun of(eyeA: FacePoint, eyeB: FacePoint, nose: FacePoint, mouthA: FacePoint, mouthB: FacePoint): FaceLandmarks {
            val eyes = if (eyeA.x <= eyeB.x) eyeA to eyeB else eyeB to eyeA
            val mouth = if (mouthA.x <= mouthB.x) mouthA to mouthB else mouthB to mouthA
            return FaceLandmarks(eyes.first, eyes.second, nose, mouth.first, mouth.second)
        }
    }
}

/**
 * O que se viu em um quadro. Com [faceCount] diferente de 1, os outros campos do rosto são do maior ou vêm nulos.
 *
 * @property yawDegrees giro da cabeça para o lado. O SINAL não é comparável entre plataformas; use o módulo.
 * @property eyeOpenness 0 (fechado) a 1 (aberto), o menor dos dois olhos. A escala vem de fontes diferentes em cada
 *   plataforma, por isso a prova de vida compara a pessoa com ela mesma. `null` = não deu para medir.
 * @property brightness média de luz dentro do rosto, 0 a 1.
 * @property sharpness variância do laplaciano dentro do rosto; maior = mais nítido.
 */
class FaceObservation(
    val frameWidth: Int,
    val frameHeight: Int,
    val faceCount: Int,
    val box: FaceBox? = null,
    val yawDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val eyeOpenness: Float? = null,
    val landmarks: FaceLandmarks? = null,
    val trackingId: Int? = null,
    val brightness: Float = 0f,
    val sharpness: Float = 0f,
) {
    /** Sem coordenadas: medida do rosto não vai para log. */
    override fun toString(): String = "FaceObservation(faceCount=$faceCount)"
}

/** O que falta para o quadro servir. A frase é do app. */
enum class FaceQualityIssue {
    NO_FACE,
    MANY_FACES,
    TOO_FAR,
    TOO_CLOSE,
    OFF_CENTER,

    /** Cabeça virada para o lado, para cima ou para baixo. */
    TURNED,

    /** Cabeça tombada para o ombro. */
    TILTED,

    /** Olhos fechados, ou que não deu para medir (óculos escuros, cabelo). */
    EYES_CLOSED,
    TOO_DARK,
    TOO_BRIGHT,
    BLURRED,

    /** O rosto apareceu, mas faltou achar olhos, nariz ou boca (máscara, mão na frente). */
    FACE_COVERED,
}

/**
 * Os limites do quadro bom. **Nenhum foi medido em aparelho**: são pontos de partida, e o README diz como medir.
 *
 * @property minFaceWidth largura do rosto sobre o menor lado do quadro.
 * @property maxCenterOffset distância do centro do rosto ao centro do quadro, sobre a largura (ou a altura) do quadro.
 */
data class FaceQualityPolicy(
    val minFaceWidth: Float = 0.28f,
    val maxFaceWidth: Float = 0.85f,
    val maxCenterOffset: Float = 0.18f,
    val maxYawDegrees: Float = 12f,
    val maxPitchDegrees: Float = 18f,
    val maxRollDegrees: Float = 15f,
    val minEyeOpenness: Float = 0.35f,
    val minBrightness: Float = 0.22f,
    val maxBrightness: Float = 0.88f,
    val minSharpness: Float = 18f,
) {
    /** Vazio = o quadro serve. A ordem é a de prioridade para mostrar uma orientação só. */
    fun evaluate(observation: FaceObservation): List<FaceQualityIssue> {
        val box = observation.box
        if (observation.faceCount <= 0 || (observation.faceCount == 1 && box == null)) return listOf(FaceQualityIssue.NO_FACE)
        if (observation.faceCount > 1 || box == null) return listOf(FaceQualityIssue.MANY_FACES)

        val shorterSide = min(observation.frameWidth, observation.frameHeight).coerceAtLeast(1)
        val width = box.width / shorterSide
        val offsetX = abs(box.centerX / observation.frameWidth.coerceAtLeast(1) - 0.5f)
        val offsetY = abs(box.centerY / observation.frameHeight.coerceAtLeast(1) - 0.5f)
        return buildList {
            if (width < minFaceWidth) add(FaceQualityIssue.TOO_FAR)
            if (width > maxFaceWidth) add(FaceQualityIssue.TOO_CLOSE)
            if (max(offsetX, offsetY) > maxCenterOffset) add(FaceQualityIssue.OFF_CENTER)
            if (observation.brightness < minBrightness) add(FaceQualityIssue.TOO_DARK)
            if (observation.brightness > maxBrightness) add(FaceQualityIssue.TOO_BRIGHT)
            if (observation.landmarks == null) add(FaceQualityIssue.FACE_COVERED)
            if (abs(observation.yawDegrees) > maxYawDegrees || abs(observation.pitchDegrees) > maxPitchDegrees) {
                add(FaceQualityIssue.TURNED)
            }
            if (abs(observation.rollDegrees) > maxRollDegrees) add(FaceQualityIssue.TILTED)
            if ((observation.eyeOpenness ?: 0f) < minEyeOpenness) add(FaceQualityIssue.EYES_CLOSED)
            if (observation.sharpness < minSharpness) add(FaceQualityIssue.BLURRED)
        }
    }
}
