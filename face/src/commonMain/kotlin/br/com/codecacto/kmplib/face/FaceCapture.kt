package br.com.codecacto.kmplib.face

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import br.com.codecacto.kmplib.core.time.MonotonicClock
import br.com.codecacto.kmplib.core.time.MonotonicTimeSource
import kotlin.concurrent.Volatile
import kotlin.random.Random
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Para que serve a captura. */
enum class FaceCaptureMode(internal val photosBefore: Int, internal val photosAfter: Int) {
    /** Cadastro: 3 fotos, uma antes do desafio e duas depois. */
    ENROLL(photosBefore = 1, photosAfter = 2),

    /** Conferência: uma foto antes e uma depois do desafio. */
    VERIFY(photosBefore = 1, photosAfter = 1),
}

/**
 * @property challengeSteps quantas ações sortear. Duas seguram um pouco melhor e cansam mais.
 * @property guidingTimeoutMillis tempo para conseguir um quadro bom, antes e depois do desafio. `null` = sem limite.
 */
data class FaceCaptureConfig(
    val quality: FaceQualityPolicy = FaceQualityPolicy(),
    val liveness: LivenessPolicy = LivenessPolicy(),
    val challengeSteps: Int = 1,
    val allowedActions: Set<LivenessAction> = LivenessAction.entries.toSet(),
    val guidingTimeoutMillis: Long? = 25_000,
) {
    init {
        require(challengeSteps in 1..allowedActions.size) { "Peça de 1 a ${allowedActions.size} ações" }
    }
}

/** Por que a captura terminou sem assinatura. Nenhum destes quer dizer "não é a pessoa". */
enum class FaceCaptureFailure {
    /** Não saiu um quadro bom no tempo. */
    NO_GOOD_FRAME,

    /** A ação do desafio não foi feita no tempo. */
    CHALLENGE_TIMEOUT,

    /** O rosto sumiu no meio. */
    FACE_LOST,
    MANY_FACES,

    /** O rosto mudou no meio, ou a assinatura do começo não bate com a do fim. */
    FACE_CHANGED,

    /** O modelo não gerou a assinatura. */
    ENGINE_FAILED,
}

/** O que a tela mostra. As frases são do app. */
sealed interface FaceCaptureState {
    data object Preparing : FaceCaptureState

    /** A câmera não abriu; o app segue sem a conferência. */
    data class Unavailable(val reason: FaceUnavailableReason) : FaceCaptureState

    /** Enquadrando. [issues] vem em ordem de prioridade; vazio = "fique assim". */
    data class Guiding(val issues: List<FaceQualityIssue>) : FaceCaptureState

    /** Peça a [action]. Com [returning], a ação já valeu e falta olhar para a frente (ou abrir os olhos). */
    data class Challenge(val action: LivenessAction, val returning: Boolean, val step: Int, val totalSteps: Int) : FaceCaptureState

    data object Processing : FaceCaptureState

    /** A prova de vida passou. [signature] e [photo] são do app: apague os dois depois de usar. */
    class Completed(val signature: FaceSignature, val photo: FacePhoto) : FaceCaptureState

    /** [photo] é a melhor que houver, para a revisão por gente. `null` = nem chegou a haver rosto. */
    class Failed(val reason: FaceCaptureFailure, val photo: FacePhoto?) : FaceCaptureState
}

/** Uma captura. Crie com [rememberFaceCaptureController] e desenhe com [FaceCameraPreview]. */
class FaceCaptureController internal constructor(internal val machine: FaceCaptureMachine) {
    val state: StateFlow<FaceCaptureState> get() = machine.state

    /** Recomeça com outro sorteio. A assinatura e a foto já entregues continuam sendo do app. */
    fun restart() = machine.requestRestart()
}

@Composable
fun rememberFaceCaptureController(
    engine: FaceEngine,
    mode: FaceCaptureMode,
    config: FaceCaptureConfig = FaceCaptureConfig(),
): FaceCaptureController = remember(engine, mode, config) {
    FaceCaptureController(FaceCaptureMachine(engine, mode, config))
}

/**
 * A câmera da frente, em tela cheia no espaço dado, sem moldura nem texto (são do app). A prévia aparece espelhada; a
 * análise, não.
 *
 * Peça a permissão de câmera ANTES de compor. Ao sair da composição, a câmera desliga e o que estava pela metade é
 * apagado.
 */
@Composable
fun FaceCameraPreview(controller: FaceCaptureController, modifier: Modifier = Modifier) {
    PlatformFaceCamera(controller.machine, modifier)
}

@Composable
internal expect fun PlatformFaceCamera(machine: FaceCaptureMachine, modifier: Modifier)

/** O que o detector da plataforma devolve; a luz e a nitidez são medidas aqui, iguais nas duas. */
internal class DetectedFaces(
    val count: Int,
    val box: FaceBox? = null,
    val yawDegrees: Float = 0f,
    val pitchDegrees: Float = 0f,
    val rollDegrees: Float = 0f,
    val eyeOpenness: Float? = null,
    val landmarks: FaceLandmarks? = null,
    val trackingId: Int? = null,
)

/**
 * A captura inteira, sem câmera: recebe quadros e publica estados. [onFrame] e [release] são SEMPRE da thread de
 * análise; [requestRestart] e a leitura de [state] podem vir de qualquer uma.
 */
internal class FaceCaptureMachine(
    private val engine: FaceEngine,
    private val mode: FaceCaptureMode,
    private val config: FaceCaptureConfig,
    private val random: Random = Random.Default,
    private val clock: MonotonicTimeSource = MonotonicClock,
) {
    private val mutableState = MutableStateFlow<FaceCaptureState>(FaceCaptureState.Preparing)
    val state: StateFlow<FaceCaptureState> = mutableState.asStateFlow()

    @Volatile
    private var restartRequested = false

    private val signatures = mutableListOf<FaceSignature>()
    private var bestImage: RgbImage? = null
    private var continuity: FaceContinuity? = null
    private var tracker: LivenessTracker? = null
    private var challengeSize = 0
    private var challengePassed = false
    private var goodFrames = 0
    private var guidingSince: Long? = null
    private var finished = false

    fun requestRestart() {
        restartRequested = true
    }

    fun unavailable(reason: FaceUnavailableReason) {
        mutableState.value = FaceCaptureState.Unavailable(reason)
    }

    fun onFrame(frame: FaceFrame, faces: DetectedFaces) {
        if (restartRequested) {
            restartRequested = false
            reset()
        }
        if (finished) return
        val now = clock.elapsedMillis()
        val observation = observe(frame, faces)

        continuity?.check(observation, now)?.let { return fail(it.toCaptureFailure(), frame, observation) }

        val pending = tracker
        if (pending != null && !challengePassed) {
            when (val step = pending.onFrame(observation, now)) {
                is LivenessStep.Doing -> publish(step)
                is LivenessStep.Failed -> fail(step.reason.toCaptureFailure(), frame, observation)
                LivenessStep.Passed -> {
                    challengePassed = true
                    goodFrames = 0
                    guidingSince = now
                    mutableState.value = FaceCaptureState.Guiding(emptyList())
                }
            }
            return
        }
        guide(frame, observation, now)
    }

    /** Apaga o que estava pela metade. O resultado já entregue é do app. */
    fun release() = reset()

    private fun guide(frame: FaceFrame, observation: FaceObservation, now: Long) {
        val since = guidingSince ?: now.also { guidingSince = it }
        val limit = config.guidingTimeoutMillis
        if (limit != null && now - since > limit) return fail(FaceCaptureFailure.NO_GOOD_FRAME, frame, observation)

        val issues = config.quality.evaluate(observation)
        mutableState.value = FaceCaptureState.Guiding(issues)
        goodFrames = if (issues.isEmpty()) goodFrames + 1 else 0
        if (goodFrames < GOOD_FRAMES_IN_A_ROW) return
        goodFrames = 0
        capture(frame, observation)
    }

    private fun capture(frame: FaceFrame, observation: FaceObservation) {
        val landmarks = observation.landmarks ?: return
        if (challengePassed) mutableState.value = FaceCaptureState.Processing
        val image = frame.copyRgb() ?: return fail(FaceCaptureFailure.ENGINE_FAILED, frame, observation)
        bestImage?.wipe()
        bestImage = image
        val signature = engine.signatureOf(image, landmarks) ?: return fail(FaceCaptureFailure.ENGINE_FAILED, frame, observation)
        signatures += signature

        val now = clock.elapsedMillis()
        val watcher = continuity ?: FaceContinuity(config.liveness, observation, now).also { continuity = it }
        watcher.resumeAt(now)
        when {
            !challengePassed && signatures.size >= mode.photosBefore -> startChallenge(observation, now)
            challengePassed && signatures.size >= mode.photosBefore + mode.photosAfter -> complete()
        }
    }

    private fun startChallenge(baseline: FaceObservation, now: Long) {
        val challenge = LivenessChallenge.random(config.challengeSteps, config.allowedActions, random)
        challengeSize = challenge.actions.size
        val started = LivenessTracker(challenge, config.liveness, baseline, now)
        tracker = started
        (started.current as? LivenessStep.Doing)?.let(::publish)
    }

    private fun complete() {
        val enrollment = FaceEnrollment.compose(signatures, engine.descriptor.scale, signatures.size)
        val image = bestImage
        if (enrollment !is FaceEnrollment.Composed || image == null) return finish(FaceCaptureFailure.FACE_CHANGED)
        bestImage = null
        end(FaceCaptureState.Completed(enrollment.signature, FacePhoto(image)))
    }

    /** Se ainda não há foto, guarda a deste quadro: é a que o app manda para revisão. */
    private fun fail(reason: FaceCaptureFailure, frame: FaceFrame, observation: FaceObservation) {
        if (bestImage == null && observation.faceCount > 0) bestImage = frame.copyRgb()
        finish(reason)
    }

    private fun finish(reason: FaceCaptureFailure) {
        val photo = bestImage?.let(::FacePhoto)
        bestImage = null
        end(FaceCaptureState.Failed(reason, photo))
    }

    private fun end(result: FaceCaptureState) {
        reset()
        finished = true
        mutableState.value = result
    }

    private fun reset() {
        signatures.forEach { it.clear() }
        signatures.clear()
        bestImage?.wipe()
        bestImage = null
        continuity = null
        tracker = null
        challengePassed = false
        goodFrames = 0
        guidingSince = null
        finished = false
    }

    private fun publish(step: LivenessStep.Doing) {
        mutableState.value = FaceCaptureState.Challenge(step.action, step.returning, step.index + 1, challengeSize)
    }

    private fun observe(frame: FaceFrame, faces: DetectedFaces): FaceObservation {
        val light = faces.box?.takeIf { faces.count == 1 }?.let { measureLight(frame, it) }
        return FaceObservation(
            frameWidth = frame.width,
            frameHeight = frame.height,
            faceCount = faces.count,
            box = faces.box,
            yawDegrees = faces.yawDegrees,
            pitchDegrees = faces.pitchDegrees,
            rollDegrees = faces.rollDegrees,
            eyeOpenness = faces.eyeOpenness,
            landmarks = faces.landmarks,
            trackingId = faces.trackingId,
            brightness = light?.brightness ?: 0f,
            sharpness = light?.sharpness ?: 0f,
        )
    }

    private fun LivenessFailure.toCaptureFailure(): FaceCaptureFailure = when (this) {
        LivenessFailure.TIMEOUT -> FaceCaptureFailure.CHALLENGE_TIMEOUT
        LivenessFailure.FACE_LOST -> FaceCaptureFailure.FACE_LOST
        LivenessFailure.MANY_FACES -> FaceCaptureFailure.MANY_FACES
        LivenessFailure.FACE_CHANGED -> FaceCaptureFailure.FACE_CHANGED
    }

    private companion object {
        /** Quadros bons seguidos antes de fotografar: evita pegar o rosto em movimento. */
        const val GOOD_FRAMES_IN_A_ROW = 3
    }
}
