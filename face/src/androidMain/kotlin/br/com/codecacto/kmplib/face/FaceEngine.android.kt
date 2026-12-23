package br.com.codecacto.kmplib.face

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import br.com.codecacto.kmplib.core.util.AppLogger
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "KmpLibFace"

internal actual val facePlatform: FacePlatform = FacePlatform.ANDROID

internal actual fun faceSystemSupported(): Boolean = true

/** ONNX Runtime com o arquivo oficial, sem conversão e só na CPU: o mesmo resultado em qualquer aparelho. */
internal actual suspend fun createFaceEmbedder(model: ByteArray): FaceEmbedder? {
    val environment = OrtEnvironment.getEnvironment()
    val session = OrtSession.SessionOptions().use { options -> environment.createSession(model, options) }
    val input = session.inputNames.singleOrNull()
    if (input == null) {
        session.close()
        return null
    }
    return OnnxFaceEmbedder(environment, session, input)
}

private class OnnxFaceEmbedder(
    private val environment: OrtEnvironment,
    private val session: OrtSession,
    private val inputName: String,
) : FaceEmbedder {
    private val lock = Any()
    private var closed = false

    override fun embed(input: FloatArray): FloatArray? = synchronized(lock) {
        if (closed) return@synchronized null
        val buffer = ByteBuffer.allocateDirect(input.size * Float.SIZE_BYTES).order(ByteOrder.nativeOrder()).asFloatBuffer()
        buffer.put(input)
        buffer.rewind()
        try {
            OnnxTensor.createTensor(environment, buffer, INPUT_SHAPE).use { tensor ->
                session.run(mapOf(inputName to tensor)).use { result ->
                    val output = (result.get(0) as? OnnxTensor)?.floatBuffer
                    output?.let { values -> FloatArray(values.remaining()).also { values.get(it) } }
                }
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Assinatura do rosto não gerada (${e::class.simpleName}).")
            null
        } finally {
            for (i in 0 until buffer.capacity()) buffer.put(i, 0f)
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            // O `OrtEnvironment` é um só no processo e não é nosso: só a sessão se fecha.
            session.close()
        }
    }

    private companion object {
        val INPUT_SHAPE = longArrayOf(1, 3, FaceAligner.SIZE.toLong(), FaceAligner.SIZE.toLong())
    }
}

internal actual fun encodeFaceJpeg(image: RgbImage, quality: Int): ByteArray? {
    val colors = IntArray(image.width * image.height) { i ->
        val r = image.bytes[i * 3].toInt() and 0xFF
        val g = image.bytes[i * 3 + 1].toInt() and 0xFF
        val b = image.bytes[i * 3 + 2].toInt() and 0xFF
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
    val bitmap = Bitmap.createBitmap(colors, image.width, image.height, Bitmap.Config.ARGB_8888)
    colors.fill(0)
    return try {
        val output = ByteArrayOutputStream()
        if (bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output)) output.toByteArray() else null
    } finally {
        bitmap.recycle()
    }
}
