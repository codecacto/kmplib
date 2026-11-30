package br.com.codecacto.kmplib.imageeditor

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import br.com.codecacto.kmplib.ui.KmpLibUiInternalApi
import br.com.codecacto.kmplib.ui.components.toPickedImage
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import platform.Foundation.NSData
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile

/**
 * Põe a foto em pé pelo MESMO caminho do seletor de imagem da lib (ImageIO: `kCGImageSourceCreateThumbnailWithTransform`
 * aplica a orientação, HEIC é lido, a medida nunca aumenta) e decodifica o resultado com o Skia, que é o motor de
 * desenho do Compose no iOS. A recodificação intermediária é em qualidade 100, sem perda visível.
 */
@OptIn(KmpLibUiInternalApi::class)
internal actual fun decodeImageForEditing(bytes: ByteArray, maxDimension: Int): ImageBitmap? {
    if (bytes.isEmpty()) return null
    val emPe = bytes.toNSData().toPickedImage(maxDimension = maxDimension, jpegQuality = 100) ?: return null
    return runCatching { Image.makeFromEncoded(emPe.bytes).toComposeImageBitmap() }.getOrNull()
}

internal actual fun encodeImageBitmapToJpeg(bitmap: ImageBitmap, quality: Int): ByteArray {
    val imagem = Image.makeFromBitmap(bitmap.asSkiaBitmap())
    val dados = imagem.encodeToData(EncodedImageFormat.JPEG, quality) ?: error("JPEG não codificado.")
    return dados.bytes
}

@OptIn(ExperimentalForeignApi::class)
internal actual fun readImageFileBytes(path: String): ByteArray {
    val dados = NSData.dataWithContentsOfFile(path) ?: error("Arquivo não lido.")
    val tamanho = dados.length.toInt()
    if (tamanho == 0) return ByteArray(0)
    val saida = ByteArray(tamanho)
    dados.bytes?.let { origem -> saida.usePinned { platform.posix.memcpy(it.addressOf(0), origem, tamanho.toULong()) } }
    return saida
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData =
    usePinned { pinned -> NSData.create(bytes = pinned.addressOf(0), length = size.toULong()) }
