package br.com.codecacto.kmplib.camera.analysis

import androidx.compose.runtime.Immutable

/**
 * Um retângulo em coordenadas **normalizadas** do quadro em pé (0..1 nos dois eixos; `x` da
 * esquerda para a direita, `y` de cima para baixo) — a mesma moldura do preview da câmera guiada,
 * que é a da foto.
 */
@Immutable
data class NormalizedRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val area: Float get() = (width * height).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    /** `true` se o ponto está dentro, com [margin] de folga para fora. */
    fun contains(point: NormalizedPoint, margin: Float = 0f): Boolean =
        point.x >= left - margin && point.x <= right + margin && point.y >= top - margin && point.y <= bottom + margin

    companion object {
        /** O quadro inteiro. */
        val FULL: NormalizedRect = NormalizedRect(0f, 0f, 1f, 1f)
    }
}

/** Um ponto em coordenadas normalizadas do quadro em pé (ver [NormalizedRect]). */
@Immutable
data class NormalizedPoint(val x: Float, val y: Float)

/** De onde saíram o brilho e a sombra de um quadro. */
enum class FrameRegion {
    /** O papel detectado ([CameraFrameSignals.rectangle]) — a medida mais fiel. */
    RECTANGLE,

    /** A moldura do guia ([br.com.codecacto.kmplib.camera.guided.CameraGuide]). */
    GUIDE,

    /** O quadro inteiro (sem guia e sem retângulo). */
    WHOLE_FRAME,
}

/**
 * O retângulo claro (o papel, o documento) achado no quadro — **sem ML**: limiar de Otsu sobre a
 * luma amostrada, maior região clara conexa que toca a moldura, e o quanto ela se parece com um
 * retângulo pela caixa orientada dos momentos de 2ª ordem (aceita o papel girado).
 *
 * Só vem preenchido quando a [confidence] passa de [CameraFrameAnalysisConfig.rectangleMinConfidence].
 * Funciona com papel CLARO sobre fundo mais escuro (folha, terra, mão, mesa escura); papel claro
 * sobre fundo claro (mesa branca) não separa — aí o campo fica `null`, nunca um palpite.
 *
 * @property bounds a caixa alinhada aos eixos que contém o papel.
 * @property corners os 4 cantos da caixa orientada (sentido horário a partir do canto de menor ângulo).
 * @property angleDegrees ângulo do lado maior com a horizontal, em [0, 180).
 * @property fill quanto o papel enche a moldura, por lado: `max(ladoMaior/ladoMaiorDaMoldura,
 *   ladoMenor/ladoMenorDaMoldura)`. `< 1` = longe (aproxime); `> 1` = passou da moldura (afaste).
 *   Sem guia, a moldura é o quadro inteiro.
 * @property areaFraction área do papel ÷ área da moldura.
 * @property rectangularity área ÷ área da caixa orientada (1 = retângulo perfeito).
 * @property contrast (luma média do papel − luma média do resto) ÷ 255.
 * @property confidence 0..1, combinação de [rectangularity] e [contrast].
 * @property insideGuide os 4 cantos dentro da moldura (com 2% de folga).
 * @property touchesFrameEdge o papel encosta na borda do quadro (está cortado).
 */
@Immutable
data class FrameRectangle(
    val bounds: NormalizedRect,
    val corners: List<NormalizedPoint>,
    val angleDegrees: Float,
    val fill: Float,
    val areaFraction: Float,
    val rectangularity: Float,
    val contrast: Float,
    val confidence: Float,
    val insideGuide: Boolean,
    val touchesFrameEdge: Boolean,
)

/**
 * Os sinais de **um quadro** da câmera, iguais nas duas plataformas — o que a tela precisa para
 * dar dica ao vivo ("pouca luz", "sombra", "segure firme", "aproxime") e para o disparo automático.
 *
 * Todos os números são **relativos ao quadro** e calibrados para 0..1; os limiares de decisão
 * (o que é "pouca luz") são do app. Medidos sobre a luma (o Y do YUV) amostrada, sem travar a
 * prévia: no máximo um quadro a cada [CameraFrameAnalysisConfig.minIntervalMillis].
 *
 * @property timestampMillis relógio monotônico do aparelho (não é data).
 * @property brightness luma média da [region], 0 (preto) … 1 (estourado).
 * @property uniformity 1 = luz por igual; perto de 0 = uma parte muito mais escura que outra.
 * @property shadow `1 − uniformity`: contraste de sombra, 0 (nenhuma) … 1 (sombra forte). Medido
 *   pelo percentil 80 da luma em cada célula de uma grade (3×3 por padrão), então gotas e manchas
 *   pequenas não contam como sombra — só a parte que escureceu inteira.
 * @property sharpness nitidez 0 (borrado) … 1 (nítido): variância do Laplaciano normalizada por
 *   `v / (v + sharpnessHalfScale)`, medida no centro da moldura numa escala fixa de resolução.
 * @property laplacianVariance a variância crua do Laplaciano (diagnóstico / calibração).
 * @property motion diferença média de luma em relação ao quadro anterior, 0..1 (mão mexendo,
 *   cena mudando). `0` no primeiro quadro.
 * @property deviceShaking o acelerômetro acusou movimento brusco há pouco
 *   ([CameraFrameAnalysisConfig.shakeHoldMillis]). Sempre `false` com o acelerômetro desligado.
 * @property stableFrames quantos quadros seguidos com imagem e nitidez estáveis (sem chacoalhar).
 * @property isStable `stableFrames >= CameraFrameAnalysisConfig.stableFrames`.
 * @property rectangle o papel detectado, ou `null` (não achou com confiança, ou detecção desligada).
 * @property region de onde saíram [brightness] e [shadow].
 * @property frameWidth largura do quadro analisado, em pé, em pixels.
 * @property frameHeight altura do quadro analisado, em pé, em pixels.
 */
@Immutable
data class CameraFrameSignals(
    val timestampMillis: Long,
    val brightness: Float,
    val uniformity: Float,
    val shadow: Float,
    val sharpness: Float,
    val laplacianVariance: Float,
    val motion: Float,
    val deviceShaking: Boolean,
    val stableFrames: Int,
    val isStable: Boolean,
    val rectangle: FrameRectangle?,
    val region: FrameRegion,
    val frameWidth: Int,
    val frameHeight: Int,
)

/**
 * Os limiares e o custo da análise por quadro. Os padrões foram pensados para papel/documento na
 * moldura com a câmera traseira; o app ajusta o que precisar.
 *
 * @property minIntervalMillis intervalo mínimo entre dois quadros analisados (100 ms = até 10 por
 *   segundo). Os quadros no meio são descartados pela plataforma sem ler um pixel.
 * @property gridLongSide maior lado da grade de amostragem para brilho, sombra, movimento e
 *   retângulo (128 = ~12 mil amostras num quadro 4:3).
 * @property analysisLongSide escala de referência da nitidez: o Laplaciano é medido como se o
 *   quadro tivesse este maior lado, para o número não mudar com a resolução que a plataforma entrega.
 * @property sharpnessPatch lado (em amostras) do recorte central onde a nitidez é medida.
 * @property sharpnessHalfScale a variância do Laplaciano que vale 0,5 de [CameraFrameSignals.sharpness].
 * @property uniformityGrid células por lado na medida de sombra (3 = 3×3).
 * @property stableFrames quadros seguidos estáveis para [CameraFrameSignals.isStable].
 * @property motionTolerance [CameraFrameSignals.motion] máximo para o quadro contar como parado.
 * @property sharpnessTolerance variação máxima de nitidez (0..1) entre dois quadros parados.
 * @property useAccelerometer usar o acelerômetro (o `ShakeDetector` da lib) para zerar a estabilidade
 *   num movimento brusco.
 * @property shakeHoldMillis por quanto tempo um chacoalhão conta como [CameraFrameSignals.deviceShaking].
 * @property detectRectangle procurar o retângulo claro (o papel).
 * @property rectangleMinConfidence confiança mínima para [CameraFrameSignals.rectangle] sair preenchido.
 * @property rectangleMinAreaFraction área mínima do papel em relação ao quadro inteiro.
 */
@Immutable
data class CameraFrameAnalysisConfig(
    val minIntervalMillis: Long = 100L,
    val gridLongSide: Int = 128,
    val analysisLongSide: Int = 640,
    val sharpnessPatch: Int = 192,
    val sharpnessHalfScale: Float = 100f,
    val uniformityGrid: Int = 3,
    val stableFrames: Int = 5,
    val motionTolerance: Float = 0.025f,
    val sharpnessTolerance: Float = 0.15f,
    val useAccelerometer: Boolean = true,
    val shakeHoldMillis: Long = 1_500L,
    val detectRectangle: Boolean = true,
    val rectangleMinConfidence: Float = 0.6f,
    val rectangleMinAreaFraction: Float = 0.02f,
) {
    init {
        require(minIntervalMillis >= 0) { "minIntervalMillis não pode ser negativo" }
        require(gridLongSide in 16..512) { "gridLongSide fora de 16..512" }
        require(analysisLongSide in 64..4096) { "analysisLongSide fora de 64..4096" }
        require(sharpnessPatch in 16..512) { "sharpnessPatch fora de 16..512" }
        require(sharpnessHalfScale > 0f) { "sharpnessHalfScale deve ser positivo" }
        require(uniformityGrid in 1..8) { "uniformityGrid fora de 1..8" }
        require(stableFrames >= 1) { "stableFrames deve ser ao menos 1" }
        require(motionTolerance > 0f) { "motionTolerance deve ser positivo" }
        require(sharpnessTolerance > 0f) { "sharpnessTolerance deve ser positivo" }
        require(shakeHoldMillis >= 0) { "shakeHoldMillis não pode ser negativo" }
        require(rectangleMinConfidence in 0f..1f) { "rectangleMinConfidence fora de 0..1" }
        require(rectangleMinAreaFraction in 0f..1f) { "rectangleMinAreaFraction fora de 0..1" }
    }
}
