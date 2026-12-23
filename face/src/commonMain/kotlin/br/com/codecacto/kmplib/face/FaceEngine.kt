package br.com.codecacto.kmplib.face

import br.com.codecacto.kmplib.core.crypto.isSha256Hex
import br.com.codecacto.kmplib.core.crypto.sha256Hex
import br.com.codecacto.kmplib.core.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "KmpLibFace"

/** O arquivo do modelo de uma plataforma. O SHA-256 é conferido antes de carregar. */
class FaceModelFile(val sha256: String, val sizeBytes: Long)

/**
 * Qual modelo é, e com que números.
 *
 * @property version vai junto da assinatura e ao servidor. **Mudou o arquivo, a conversão ou o recorte? Mude a versão:**
 *   assinaturas de versões diferentes não se comparam.
 * @property androidFile arquivo `.onnx`. `null` = sem modelo no Android.
 * @property iosFile arquivo `.mlmodel` (rede neural, um arquivo só). `null` = sem modelo no iPhone.
 * @property cutoffMeasured `false` enquanto o corte for o publicado por quem fez o modelo, e não o medido por nós.
 */
class FaceModelDescriptor(
    val version: String,
    val androidFile: FaceModelFile?,
    val iosFile: FaceModelFile?,
    val cosineCutoff: Double,
    val cutoffMeasured: Boolean = false,
    val signatureSize: Int = 128,
) {
    val scale: FaceSimilarityScale = FaceSimilarityScale(cosineCutoff)
}

/** Modelos conhecidos. A lib NÃO traz nenhum arquivo: ver o README, "O modelo". */
object FaceModels {
    /**
     * SFace do OpenCV Zoo, 128 números, precisão cheia (38,7 MB). Tamanho e SHA-256 do `.onnx` são os do repositório
     * oficial. O corte 0,363 é o do tutorial do OpenCV para o LFW, **não medido por nós**.
     *
     * @param iosFile o `.mlmodel` que VOCÊ converteu. Só passe depois de provar que ele dá a mesma assinatura do
     *   Android; se não der, use outra [FaceModelDescriptor.version] no iPhone.
     */
    fun sFace(iosFile: FaceModelFile? = null): FaceModelDescriptor = FaceModelDescriptor(
        version = "sface-2021dec-fp32-r1",
        androidFile = FaceModelFile("0ba9fbfa01b5270c96627c4ef784da859931e02f04419c829e83484087c34e79", 38_696_353),
        iosFile = iosFile,
        cosineCutoff = 0.363,
    )
}

/** O modelo e de onde o app lê os bytes (`Res.readBytes("files/…")`, arquivo do app). A lib não baixa nada. */
class FaceModel(val descriptor: FaceModelDescriptor, val readBytes: suspend () -> ByteArray)

/** Por que o rosto não está disponível neste aparelho. O app segue sem a conferência; nada é simulado. */
enum class FaceUnavailableReason {
    /** O app não traz o arquivo do modelo para esta plataforma. */
    MODEL_MISSING,

    /** O arquivo não é o esperado (tamanho ou SHA-256). */
    MODEL_CORRUPTED,

    /** Versão do sistema sem o recurso (iPhone abaixo do iOS 16). */
    SYSTEM_TOO_OLD,

    /** O motor recusou o modelo ou faltou memória. */
    ENGINE_FAILED,
    NO_CAMERA,

    /** Quem pede a permissão é o app, antes de mostrar a câmera. */
    CAMERA_PERMISSION_MISSING,
    CAMERA_FAILED,
}

/** Resposta de [FaceEngine.load]. */
sealed interface FaceAvailability {
    class Available(val engine: FaceEngine) : FaceAvailability
    data class Unavailable(val reason: FaceUnavailableReason) : FaceAvailability
}

internal enum class FacePlatform { ANDROID, IOS }

/** O motor da plataforma. As chamadas podem vir de threads diferentes: quem implementa serializa. */
internal interface FaceEmbedder {
    /** [input] = saída do [FaceAligner]. `null` = falhou ou já foi fechado. */
    fun embed(input: FloatArray): FloatArray?
    fun close()
}

internal expect val facePlatform: FacePlatform
internal expect fun faceSystemSupported(): Boolean
internal expect suspend fun createFaceEmbedder(model: ByteArray): FaceEmbedder?
internal expect fun encodeFaceJpeg(image: RgbImage, quality: Int): ByteArray?

/**
 * O modelo carregado. Carregue uma vez (custa tempo e dezenas de MB), use em quantas telas quiser e chame [close] quando
 * o recurso sair de uso.
 */
class FaceEngine internal constructor(
    val descriptor: FaceModelDescriptor,
    private val embedder: FaceEmbedder,
) {
    val modelVersion: String get() = descriptor.version

    /** Compara na escala do produto, com o corte deste modelo. */
    val matcher: FaceMatcher = FaceMatcher(descriptor.scale)

    internal fun signatureOf(image: RgbImage, landmarks: FaceLandmarks): FaceSignature? {
        val input = FaceAligner.align(image, landmarks) ?: return null
        val raw = try {
            embedder.embed(input)
        } finally {
            input.fill(0f)
        } ?: return null
        val signature = if (raw.size == descriptor.signatureSize) FaceSignature.of(raw, modelVersion) else null
        raw.fill(0f)
        return signature
    }

    /** Espera a conta em andamento terminar. Depois disso, a captura falha com [FaceCaptureFailure.ENGINE_FAILED]. */
    fun close() = embedder.close()

    companion object {
        /** Lê, confere e carrega o modelo. Nunca lança por falta do arquivo: responde o motivo. */
        suspend fun load(model: FaceModel): FaceAvailability =
            loadFaceEngine(model, facePlatform, faceSystemSupported(), ::createFaceEmbedder)
    }
}

internal suspend fun loadFaceEngine(
    model: FaceModel,
    platform: FacePlatform,
    systemSupported: Boolean,
    create: suspend (ByteArray) -> FaceEmbedder?,
): FaceAvailability {
    val expected = when (platform) {
        FacePlatform.ANDROID -> model.descriptor.androidFile
        FacePlatform.IOS -> model.descriptor.iosFile
    } ?: return FaceAvailability.Unavailable(FaceUnavailableReason.MODEL_MISSING)
    if (!systemSupported) return FaceAvailability.Unavailable(FaceUnavailableReason.SYSTEM_TOO_OLD)

    val bytes = try {
        model.readBytes()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        AppLogger.w(TAG, "Modelo de rosto não lido (${e::class.simpleName}).")
        return FaceAvailability.Unavailable(FaceUnavailableReason.MODEL_MISSING)
    }
    return withContext(Dispatchers.Default) {
        val intact = isSha256Hex(expected.sha256) &&
            bytes.size.toLong() == expected.sizeBytes &&
            sha256Hex(bytes).equals(expected.sha256, ignoreCase = true)
        if (!intact) return@withContext FaceAvailability.Unavailable(FaceUnavailableReason.MODEL_CORRUPTED)
        val embedder = try {
            create(bytes)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            AppLogger.w(TAG, "Motor de rosto não carregou (${e::class.simpleName}).")
            null
        }
        if (embedder == null) {
            FaceAvailability.Unavailable(FaceUnavailableReason.ENGINE_FAILED)
        } else {
            FaceAvailability.Available(FaceEngine(model.descriptor, embedder))
        }
    }
}
