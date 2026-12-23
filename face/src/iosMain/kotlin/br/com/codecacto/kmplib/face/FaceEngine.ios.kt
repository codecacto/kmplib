@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)

package br.com.codecacto.kmplib.face

import br.com.codecacto.kmplib.core.util.AppLogger
import kotlin.coroutines.resume
import kotlinx.cinterop.DoubleVar
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.autoreleasepool
import kotlinx.cinterop.get
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRelease
import platform.CoreML.MLComputeUnitsCPUOnly
import platform.CoreML.MLDictionaryFeatureProvider
import platform.CoreML.MLFeatureValue
import platform.CoreML.MLModel
import platform.CoreML.MLModelAsset
import platform.CoreML.MLModelConfiguration
import platform.CoreML.MLMultiArray
import platform.CoreML.MLMultiArrayDataTypeDouble
import platform.CoreML.MLMultiArrayDataTypeFloat32
import platform.CoreML.create
import platform.CoreML.getBytesWithHandler
import platform.CoreML.getMutableBytesWithHandler
import platform.Foundation.NSData
import platform.Foundation.NSLock
import platform.Foundation.NSNumber
import platform.Foundation.create
import platform.UIKit.UIDevice
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.posix.memcpy

private const val TAG = "KmpLibFace"

internal actual val facePlatform: FacePlatform = FacePlatform.IOS

/** `MLModelAsset` (modelo direto da memória, sem arquivo temporário) existe desde o iOS 16. */
internal actual fun faceSystemSupported(): Boolean =
    (UIDevice.currentDevice.systemVersion.substringBefore('.').toIntOrNull() ?: 0) >= 16

/**
 * Core ML com o `.mlmodel` em memória. Só na CPU: a placa neural arredonda diferente em cada geração de aparelho, e a
 * assinatura precisa sair igual em todos.
 */
internal actual suspend fun createFaceEmbedder(model: ByteArray): FaceEmbedder? {
    if (model.isEmpty()) return null
    val data = model.usePinned { NSData.create(bytes = it.addressOf(0), length = model.size.toULong()) }
    val asset = MLModelAsset.modelAssetWithSpecificationData(data, error = null) ?: return null
    val configuration = MLModelConfiguration()
    configuration.setComputeUnits(MLComputeUnitsCPUOnly)
    val loaded = suspendCancellableCoroutine<MLModel?> { continuation ->
        MLModel.loadModelAsset(asset, configuration) { result, error ->
            if (error != null) AppLogger.w(TAG, "Core ML recusou o modelo de rosto (código ${error.code}).")
            continuation.resume(result)
        }
    } ?: return null
    val input = loaded.modelDescription.inputDescriptionsByName.keys.singleOrNull() as? String ?: return null
    val output = loaded.modelDescription.outputDescriptionsByName.keys.singleOrNull() as? String ?: return null
    return CoreMlFaceEmbedder(loaded, input, output)
}

/** O `MLModel` só aceita uma thread por vez (documentação da Apple): por isso a trava. */
private class CoreMlFaceEmbedder(
    model: MLModel,
    private val inputName: String,
    private val outputName: String,
) : FaceEmbedder {
    private val lock = NSLock()
    private var model: MLModel? = model

    override fun embed(input: FloatArray): FloatArray? {
        lock.lock()
        try {
            val current = model ?: return null
            return autoreleasepool { predict(current, input) }
        } finally {
            lock.unlock()
        }
    }

    override fun close() {
        lock.lock()
        model = null
        lock.unlock()
    }

    private fun predict(current: MLModel, input: FloatArray): FloatArray? {
        val size = FaceAligner.SIZE
        val array = MLMultiArray.create(
            shape = listOf(1, 3, size, size).map { NSNumber(int = it) },
            dataType = MLMultiArrayDataTypeFloat32,
            error = null,
        ) ?: return null
        write(array, input)
        val features = MLDictionaryFeatureProvider(
            dictionary = mapOf<Any?, Any?>(inputName to MLFeatureValue.featureValueWithMultiArray(array)),
            error = null,
        )
        val result = current.predictionFromFeatures(features, error = null)
        write(array, null)
        val values = result?.featureValueForName(outputName)?.multiArrayValue ?: return null
        return read(values)
    }

    /** A Apple não garante memória contínua: cada posição sai dos `strides`. [input] nulo = zera. */
    private fun write(array: MLMultiArray, input: FloatArray?) {
        val size = FaceAligner.SIZE
        array.getMutableBytesWithHandler { bytes, _, strides ->
            val target = bytes?.reinterpret<FloatVar>()
            val steps = strides.toInts()
            if (target != null && steps.size == 4) {
                var i = 0
                for (c in 0 until 3) {
                    for (y in 0 until size) {
                        for (x in 0 until size) {
                            target[c * steps[1] + y * steps[2] + x * steps[3]] = input?.get(i) ?: 0f
                            i++
                        }
                    }
                }
            }
        }
    }

    private fun read(array: MLMultiArray): FloatArray? {
        val shape = array.shape.toInts()
        val steps = array.strides.toInts()
        val count = shape.fold(1) { total, n -> total * n }
        // [1, 128] (ou [1, 128, 1, 1]): uma dimensão só tem tamanho, as outras valem 1.
        val axis = shape.indexOf(count)
        if (count <= 0 || axis < 0 || axis >= steps.size) return null
        val type = array.dataType
        var out: FloatArray? = null
        array.getBytesWithHandler { bytes, _ ->
            out = when {
                bytes == null -> null
                type == MLMultiArrayDataTypeFloat32 -> {
                    val source = bytes.reinterpret<FloatVar>()
                    FloatArray(count) { source[it * steps[axis]] }
                }
                type == MLMultiArrayDataTypeDouble -> {
                    val source = bytes.reinterpret<DoubleVar>()
                    FloatArray(count) { source[it * steps[axis]].toFloat() }
                }
                else -> null
            }
        }
        return out
    }
}

private fun List<*>?.toInts(): List<Int> = this?.mapNotNull { (it as? NSNumber)?.intValue }.orEmpty()

internal actual fun encodeFaceJpeg(image: RgbImage, quality: Int): ByteArray? = autoreleasepool {
    val rgba = ByteArray(image.width * image.height * 4)
    for (i in 0 until image.width * image.height) {
        rgba[i * 4] = image.bytes[i * 3]
        rgba[i * 4 + 1] = image.bytes[i * 3 + 1]
        rgba[i * 4 + 2] = image.bytes[i * 3 + 2]
        rgba[i * 4 + 3] = 0xFF.toByte()
    }
    val space = CGColorSpaceCreateDeviceRGB()
    val jpeg = rgba.usePinned { pinned ->
        val context = CGBitmapContextCreate(
            data = pinned.addressOf(0),
            width = image.width.toULong(),
            height = image.height.toULong(),
            bitsPerComponent = 8u,
            bytesPerRow = (image.width * 4).toULong(),
            space = space,
            bitmapInfo = CGImageAlphaInfo.kCGImageAlphaNoneSkipLast.value,
        )
        val picture = CGBitmapContextCreateImage(context)
        val encoded = picture?.let { UIImageJPEGRepresentation(UIImage.imageWithCGImage(it), quality / 100.0) }
        CGImageRelease(picture)
        CGContextRelease(context)
        encoded
    }
    CGColorSpaceRelease(space)
    rgba.fill(0)
    jpeg?.toByteArray()
}

private fun NSData.toByteArray(): ByteArray? {
    val size = length.toInt()
    if (size == 0) return null
    val out = ByteArray(size)
    out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}
