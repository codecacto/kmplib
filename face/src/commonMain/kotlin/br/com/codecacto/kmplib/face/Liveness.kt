package br.com.codecacto.kmplib.face

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.random.Random

/** O que se pede à pessoa. Direita e esquerda são as DELA. */
enum class LivenessAction { BLINK, TURN_LEFT, TURN_RIGHT }

/**
 * As ações sorteadas de uma conferência. Segura foto impressa e foto na tela; **não segura vídeo bem feito** nem quem
 * mexeu no aplicativo.
 */
data class LivenessChallenge(val actions: List<LivenessAction>) {
    init {
        require(actions.isNotEmpty()) { "O desafio precisa de ao menos uma ação" }
    }

    companion object {
        /** Sorteia [steps] ações diferentes entre si, em ordem também sorteada. */
        fun random(
            steps: Int = 1,
            allowed: Set<LivenessAction> = LivenessAction.entries.toSet(),
            random: Random = Random.Default,
        ): LivenessChallenge {
            require(steps in 1..allowed.size) { "Peça de 1 a ${allowed.size} ações" }
            return LivenessChallenge(allowed.toList().shuffled(random).take(steps))
        }
    }
}

/** Limites da prova de vida. **Nenhum foi medido em aparelho.** */
data class LivenessPolicy(
    /** Tempo para fazer UMA ação e voltar a olhar para a frente. */
    val stepTimeoutMillis: Long = 8_000,
    /** Sumiço do rosto tolerado (um quadro perdido). */
    val lostToleranceMillis: Long = 700,
    /** Giro mínimo da cabeça, em graus. */
    val minTurnDegrees: Float = 20f,
    /** Quanto o nariz tem de sair do lugar, em distâncias entre os olhos. É o que uma foto plana não faz. */
    val minNoseShift: Float = 0.08f,
    /** Até aqui conta como "de frente". */
    val frontalDegrees: Float = 12f,
    /** Olho fechado = até esta fração do olho aberto DESTA pessoa. */
    val closedEyeRatio: Float = 0.5f,
    /** Olho aberto de novo = a partir desta fração. */
    val openEyeRatio: Float = 0.8f,
    /** Salto máximo do centro do rosto entre dois quadros, em larguras do rosto. */
    val maxJump: Float = 0.6f,
    /** Mudança máxima do tamanho do rosto entre dois quadros. */
    val maxResize: Float = 1.6f,
)

internal enum class LivenessFailure { TIMEOUT, FACE_LOST, MANY_FACES, FACE_CHANGED }

/** Vigia que o rosto do começo ao fim é um só, sem corte no meio. */
internal class FaceContinuity(private val policy: LivenessPolicy, first: FaceObservation, now: Long) {
    private var last = first
    private var lastSeenAt = now

    /** O tempo gasto pela própria lib (gerar assinatura) não conta como rosto perdido. */
    fun resumeAt(now: Long) {
        lastSeenAt = now
    }

    fun check(observation: FaceObservation, now: Long): LivenessFailure? {
        if (observation.faceCount > 1) return LivenessFailure.MANY_FACES
        if (now - lastSeenAt > policy.lostToleranceMillis) return LivenessFailure.FACE_LOST
        val box = observation.box
        val previous = last.box
        if (observation.faceCount == 0 || box == null) return null
        val changed = trackingChanged(observation) || (previous != null && jumped(previous, box))
        if (changed) return LivenessFailure.FACE_CHANGED
        last = observation
        lastSeenAt = now
        return null
    }

    private fun trackingChanged(observation: FaceObservation): Boolean {
        val before = last.trackingId ?: return false
        val after = observation.trackingId ?: return false
        return before != after
    }

    private fun jumped(before: FaceBox, after: FaceBox): Boolean {
        val reference = maxOf(before.width, after.width).coerceAtLeast(1f)
        val distance = hypot(after.centerX - before.centerX, after.centerY - before.centerY)
        val smaller = minOf(before.width, after.width).coerceAtLeast(1f)
        return distance / reference > policy.maxJump || reference / smaller > policy.maxResize
    }
}

internal sealed interface LivenessStep {
    data class Doing(val action: LivenessAction, val returning: Boolean, val index: Int) : LivenessStep
    data object Passed : LivenessStep
    data class Failed(val reason: LivenessFailure) : LivenessStep
}

/** A sequência "de frente, ação, de frente", quadro a quadro. Conta pura; quem vigia a troca de rosto é [FaceContinuity]. */
internal class LivenessTracker(
    private val challenge: LivenessChallenge,
    private val policy: LivenessPolicy,
    baseline: FaceObservation,
    startedAt: Long,
) {
    private val baseOpenness = baseline.eyeOpenness ?: 0f
    private val baseNose = baseline.landmarks?.noseOffset ?: 0f
    private var index = 0
    private var returning = false
    private var stepStartedAt = startedAt

    val current: LivenessStep get() = LivenessStep.Doing(challenge.actions[index], returning, index)

    fun onFrame(observation: FaceObservation, now: Long): LivenessStep {
        if (now - stepStartedAt > policy.stepTimeoutMillis) return LivenessStep.Failed(LivenessFailure.TIMEOUT)
        if (observation.faceCount != 1) return current
        val action = challenge.actions[index]
        if (!returning) {
            returning = if (action == LivenessAction.BLINK) eyesClosed(observation) else turned(observation, action)
        } else if (backToFront(observation, action)) {
            returning = false
            index++
            stepStartedAt = now
            if (index == challenge.actions.size) {
                index = challenge.actions.lastIndex
                return LivenessStep.Passed
            }
        }
        return current
    }

    private fun frontal(o: FaceObservation) = abs(o.yawDegrees) <= policy.frontalDegrees

    /** Piscar só conta de frente: de lado, o olho parece fechado. */
    private fun eyesClosed(o: FaceObservation): Boolean {
        val openness = o.eyeOpenness ?: return false
        return baseOpenness > 0f && frontal(o) && openness <= baseOpenness * policy.closedEyeRatio
    }

    private fun turned(o: FaceObservation, action: LivenessAction): Boolean {
        val shift = (o.landmarks ?: return false).noseOffset - baseNose
        // Imagem sem espelho: a esquerda da pessoa é a direita da imagem.
        val towardAction = if (action == LivenessAction.TURN_LEFT) shift else -shift
        return abs(o.yawDegrees) >= policy.minTurnDegrees && towardAction >= policy.minNoseShift
    }

    private fun backToFront(o: FaceObservation, action: LivenessAction): Boolean {
        if (!frontal(o)) return false
        if (action != LivenessAction.BLINK) return true
        return (o.eyeOpenness ?: return false) >= baseOpenness * policy.openEyeRatio
    }
}
