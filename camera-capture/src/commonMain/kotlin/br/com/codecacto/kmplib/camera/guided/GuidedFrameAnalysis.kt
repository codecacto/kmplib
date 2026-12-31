package br.com.codecacto.kmplib.camera.guided

import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import br.com.codecacto.kmplib.camera.analysis.CameraFrameAnalysisConfig
import br.com.codecacto.kmplib.camera.analysis.CameraFrameAnalyzer
import br.com.codecacto.kmplib.camera.analysis.CameraFrameSignals
import br.com.codecacto.kmplib.camera.analysis.LumaSource
import br.com.codecacto.kmplib.camera.analysis.NormalizedRect
import br.com.codecacto.kmplib.core.time.MonotonicClock
import br.com.codecacto.kmplib.core.time.MonotonicTimeSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.Volatile

/**
 * A ponte entre a fila de análise da plataforma e o [GuidedCameraController]: decide se o quadro
 * da vez é lido (intervalo mínimo), roda o [CameraFrameAnalyzer] e publica no [signals].
 *
 * [wantsFrame] e [submit] são chamados SÓ da fila de análise (uma thread serial); [guide] e o
 * chacoalhão vêm da main thread — por isso `@Volatile`. O [StateFlow] é seguro entre threads.
 */
internal class GuidedFrameAnalysis(
    val config: CameraFrameAnalysisConfig,
    private val clock: MonotonicTimeSource = MonotonicClock,
) {
    private val analyzer = CameraFrameAnalyzer(config)
    private val state = MutableStateFlow<CameraFrameSignals?>(null)
    val signals: StateFlow<CameraFrameSignals?> = state.asStateFlow()

    /** A moldura do guia no quadro em pé; `null` = quadro inteiro. */
    @Volatile
    var guide: NormalizedRect? = null

    @Volatile
    private var lastShakeAt: Long = Long.MIN_VALUE

    @Volatile
    private var resetPending = false

    private var lastFrameAt: Long = Long.MIN_VALUE

    /** O acelerômetro acusou um chacoalhão agora. */
    fun markShake() {
        lastShakeAt = clock.elapsedMillis()
    }

    /** Câmera fora do ar (ou sessão nova): sinais somem e a estabilidade recomeça. */
    fun clear() {
        resetPending = true
        state.value = null
    }

    /** `true` se já passou o intervalo mínimo desde o último quadro analisado. */
    fun wantsFrame(): Boolean {
        val agora = clock.elapsedMillis()
        return lastFrameAt == Long.MIN_VALUE || agora - lastFrameAt >= config.minIntervalMillis
    }

    /** Mede o quadro (já em pé, pelo [LumaSource]) e publica. Nunca lança: quadro ruim é pulado. */
    fun submit(frame: LumaSource) {
        val agora = clock.elapsedMillis()
        lastFrameAt = agora
        if (resetPending) {
            resetPending = false
            analyzer.reset()
        }
        val chacoalhando = config.useAccelerometer && lastShakeAt != Long.MIN_VALUE &&
            agora - lastShakeAt <= config.shakeHoldMillis
        val sinais = runCatching { analyzer.analyze(frame, agora, guide, chacoalhando) }.getOrNull() ?: return
        // Um `clear()` no meio da conta (câmera saiu do ar) vence o quadro que estava em voo.
        if (!resetPending) state.value = sinais
    }
}

/**
 * A moldura de um [CameraGuide] em coordenadas normalizadas do preview (que é a foto e o quadro
 * analisado): a mesma conta do `Modifier.align(alignment).fillMaxWidth(w).fillMaxHeight(h)`.
 */
internal fun guideNormalizedRect(
    alignment: Alignment,
    widthFraction: Float,
    heightFraction: Float,
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
): NormalizedRect {
    val escala = 10_000
    val tamanho = IntSize((widthFraction * escala).toInt(), (heightFraction * escala).toInt())
    val posicao = alignment.align(tamanho, IntSize(escala, escala), layoutDirection)
    val e = escala.toFloat()
    return NormalizedRect(
        left = posicao.x / e,
        top = posicao.y / e,
        right = (posicao.x + tamanho.width) / e,
        bottom = (posicao.y + tamanho.height) / e,
    )
}
