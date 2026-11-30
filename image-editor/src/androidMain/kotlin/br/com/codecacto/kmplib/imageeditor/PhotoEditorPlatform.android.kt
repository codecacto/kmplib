package br.com.codecacto.kmplib.imageeditor

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File

internal actual fun decodeImageForEditing(bytes: ByteArray, maxDimension: Int): ImageBitmap? {
    if (bytes.isEmpty()) return null
    val medidas = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, medidas)
    if (medidas.outWidth <= 0 || medidas.outHeight <= 0) return null

    // Reduz na decodificação (potência de 2) só enquanto o maior lado continua ≥ o teto: nunca fica abaixo dele.
    var amostra = 1
    val maior = maxOf(medidas.outWidth, medidas.outHeight)
    while (maior / (amostra * 2) >= maxDimension) amostra *= 2

    val opcoes = BitmapFactory.Options().apply {
        inSampleSize = amostra
        inPreferredConfig = Bitmap.Config.ARGB_8888
        inMutable = false
    }
    val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opcoes) ?: return null

    val orientacao = runCatching {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val matriz = Matrix()
    when (orientacao) {
        ExifInterface.ORIENTATION_ROTATE_90 -> matriz.postRotate(90f)
        ExifInterface.ORIENTATION_ROTATE_180 -> matriz.postRotate(180f)
        ExifInterface.ORIENTATION_ROTATE_270 -> matriz.postRotate(270f)
        ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matriz.postScale(-1f, 1f)
        ExifInterface.ORIENTATION_FLIP_VERTICAL -> matriz.postScale(1f, -1f)
        ExifInterface.ORIENTATION_TRANSPOSE -> { matriz.postRotate(90f); matriz.postScale(-1f, 1f) }
        ExifInterface.ORIENTATION_TRANSVERSE -> { matriz.postRotate(270f); matriz.postScale(-1f, 1f) }
        else -> return bitmap.asImageBitmap()
    }
    val emPe = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matriz, true)
    if (emPe !== bitmap) bitmap.recycle()
    return emPe.asImageBitmap()
}

internal actual fun encodeImageBitmapToJpeg(bitmap: ImageBitmap, quality: Int): ByteArray {
    val saida = ByteArrayOutputStream()
    check(bitmap.asAndroidBitmap().compress(Bitmap.CompressFormat.JPEG, quality, saida)) { "JPEG não codificado." }
    return saida.toByteArray()
}

internal actual fun readImageFileBytes(path: String): ByteArray = File(path).readBytes()
