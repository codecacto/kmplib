package br.com.codecacto.kmplib.imageeditor

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import br.com.codecacto.kmplib.ui.share.renderDrawingToImageBitmap
import kotlin.math.max
import kotlin.math.roundToInt

/** Teto padrão do maior lado da foto salva: a resolução original até isto (foto de 48 MP não vira JPEG de 48 MP). */
const val PHOTO_EDITOR_DEFAULT_MAX_OUTPUT_DIMENSION: Int = 4096

/** Qualidade padrão do JPEG salvo. */
const val PHOTO_EDITOR_DEFAULT_JPEG_QUALITY: Int = 90

/** De onde vem a foto do [PhotoEditor]. */
sealed interface PhotoEditorSource {
    /** Bytes de uma imagem (JPEG, PNG, HEIC no iOS…) — ex.: `PickedImage.bytes` da câmera guiada. */
    class Bytes(val bytes: ByteArray) : PhotoEditorSource {
        override fun toString(): String = "PhotoEditorSource.Bytes(${bytes.size} bytes)"
    }

    /** Caminho ABSOLUTO de um arquivo de imagem no aparelho. */
    class File(val path: String) : PhotoEditorSource {
        override fun toString(): String = "PhotoEditorSource.File"
    }
}

/** Por que o editor não abriu a foto. */
enum class PhotoEditorError {
    /** Os bytes/arquivo não são uma imagem legível. */
    IMAGE_UNREADABLE,

    /** Não foi possível gerar o JPEG editado (a pessoa pode Pular e guardar a original). */
    EXPORT_FAILED,
}

/** Os bytes da fonte (lê o arquivo quando é [PhotoEditorSource.File]); `null` = não leu. */
internal fun PhotoEditorSource.readBytesOrNull(): ByteArray? = when (this) {
    is PhotoEditorSource.Bytes -> bytes
    is PhotoEditorSource.File -> runCatching { readImageFileBytes(path) }.getOrNull()
}

/**
 * A medida da foto salva: a original, reduzida proporcionalmente só se o maior lado passar de [maxDimension].
 */
internal fun photoEditorOutputSize(width: Int, height: Int, maxDimension: Int): IntSize {
    val maior = max(width, height)
    if (maior <= maxDimension || maior <= 0) return IntSize(width, height)
    val escala = maxDimension.toFloat() / maior
    return IntSize((width * escala).roundToInt().coerceAtLeast(1), (height * escala).roundToInt().coerceAtLeast(1))
}

/**
 * A foto com as marcas GRAVADAS nela ("achatada"), em JPEG, na resolução original (até [maxDimension]).
 *
 * Desenha a foto e as [marks] com a mesma [drawPhotoMarks] da tela, num `ImageBitmap` fora da tela
 * ([renderDrawingToImageBitmap], API oficial `CanvasDrawScope` do Compose), e codifica em JPEG pela plataforma.
 * Densidade 1: aqui 1 px = 1 sp, e a letra sai com a fração exata do menor lado.
 *
 * @param textMeasurer criado com densidade 1 (`TextMeasurer(fontFamilyResolver, Density(1f), LayoutDirection.Ltr)`).
 */
fun renderEditedPhotoJpeg(
    image: ImageBitmap,
    marks: List<PhotoMark>,
    textMeasurer: TextMeasurer,
    maxDimension: Int = PHOTO_EDITOR_DEFAULT_MAX_OUTPUT_DIMENSION,
    jpegQuality: Int = PHOTO_EDITOR_DEFAULT_JPEG_QUALITY,
): ByteArray {
    val medida = photoEditorOutputSize(image.width, image.height, maxDimension)
    val bitmap = renderDrawingToImageBitmap(
        widthPx = medida.width,
        heightPx = medida.height,
        density = Density(1f, 1f),
        layoutDirection = LayoutDirection.Ltr,
    ) {
        drawImage(
            image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(image.width, image.height),
            dstOffset = IntOffset.Zero,
            dstSize = medida,
            filterQuality = FilterQuality.High,
        )
        drawPhotoMarks(marks, Rect(0f, 0f, medida.width.toFloat(), medida.height.toFloat()), textMeasurer)
    }
    return encodeImageBitmapToJpeg(bitmap, jpegQuality.coerceIn(1, 100))
}

/**
 * Decodifica a imagem EM PÉ (orientação EXIF aplicada), reduzindo na decodificação quando o maior lado passa muito de
 * [maxDimension] (a foto não precisa de mais pixels do que vai ser salva). `null` = não é imagem legível.
 */
internal expect fun decodeImageForEditing(bytes: ByteArray, maxDimension: Int): ImageBitmap?

/** JPEG do bitmap, qualidade 1..100. */
internal expect fun encodeImageBitmapToJpeg(bitmap: ImageBitmap, quality: Int): ByteArray

/** Lê o arquivo do caminho absoluto. */
internal expect fun readImageFileBytes(path: String): ByteArray
