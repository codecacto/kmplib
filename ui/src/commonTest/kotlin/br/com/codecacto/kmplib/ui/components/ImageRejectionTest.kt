package br.com.codecacto.kmplib.ui.components

import br.com.codecacto.kmplib.platform.DEFAULT_MAX_FILE_BYTES
import br.com.codecacto.kmplib.platform.FileData
import br.com.codecacto.kmplib.platform.FilePickFailure
import br.com.codecacto.kmplib.platform.FilePickResult
import br.com.codecacto.kmplib.sync.rest.DomainResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ImageRejectionTest {

    private val mb = 1024L * 1024L

    private fun foto(w: Int, h: Int, bytes: Int = 100) = PickedImage(ByteArray(bytes), w, h)

    /** Formatação fixa (ponto decimal) para o teste não depender da região da máquina. */
    private val fmt: (Double, Int) -> String = { v, casas ->
        if (casas == 0) v.toLong().toString() else ((v * 10).toLong() / 10.0).toString()
    }

    private val textos = ImageRejectionTexts(
        title = "Imagem não aceita",
        dismiss = "Entendi",
        tooLarge = { tamanho, limite ->
            when {
                tamanho != null && limite != null -> "grande ($tamanho), limite $limite"
                limite != null -> "grande, limite $limite"
                else -> "grande"
            }
        },
        unsupported = { formatos -> if (formatos == null) "tipo" else "tipo: $formatos" },
        tooSmall = { tamanho, minimo -> "pequena $tamanho, mínimo $minimo" },
        unreadable = "ilegível",
        cameraDenied = "câmera negada",
        cameraUnavailable = "câmera indisponível",
        uploadFailed = "envio falhou",
        uploadFailedRetry = "envio falhou, toque",
        formatBytes = { formatImageBytes(it, fmt) },
        joinFormats = { joinWithOr(it, "%1\$s ou %2\$s") },
    )

    // ---- regras da foto entregue -------------------------------------------------------------

    @Test
    fun `defaults aceitam foto comum`() {
        assertNull(validatePickedImage(foto(1024, 768)))
    }

    @Test
    fun `default recusa acima de 10 MiB dizendo o limite`() {
        val r = validatePickedImage(PickedImage(ByteArray((10 * mb + 1).toInt()), 4000, 3000), maxDimension = 4096)
        assertEquals(ImageRejection.TooLarge(10 * mb + 1, IMAGE_DEFAULT_MAX_FILE_BYTES), r)
    }

    @Test
    fun `limite proprio do lugar`() {
        val r = validatePickedImage(foto(100, 100, bytes = 2048), ImageRules(maxFileBytes = 1024))
        assertEquals(ImageRejection.TooLarge(2048, 1024), r)
    }

    @Test
    fun `medida minima recusa a pequena`() {
        val r = validatePickedImage(foto(300, 200), ImageRules(minWidthPx = 512, minHeightPx = 512))
        assertEquals(ImageRejection.TooSmall(300, 200, 512, 512), r)
    }

    @Test
    fun `medida minima nunca passa do teto de reducao`() {
        // Pedir 2000 com teto 1024 recusaria toda foto: o mínimo efetivo vira 1024.
        assertNull(validatePickedImage(foto(1024, 1024), ImageRules(minWidthPx = 2000, minHeightPx = 2000), 1024))
    }

    @Test
    fun `medida minima tem prioridade sobre tamanho`() {
        val r = validatePickedImage(foto(10, 10, bytes = 4096), ImageRules(maxFileBytes = 1, minWidthPx = 64))
        assertIs<ImageRejection.TooSmall>(r)
    }

    // ---- tipo -------------------------------------------------------------------------------

    @Test
    fun `curinga e tipo exato`() {
        assertTrue(mimeTypeAccepted("image/png", listOf("image/*")))
        assertTrue(mimeTypeAccepted("IMAGE/PNG; q=1", listOf("image/png")))
        assertFalse(mimeTypeAccepted("application/pdf", listOf("image/*")))
        assertFalse(mimeTypeAccepted("image/gif", listOf("image/png", "image/jpeg")))
        assertTrue(mimeTypeAccepted("application/zip", listOf("*/*")))
        assertTrue(mimeTypeAccepted("application/zip", emptyList()))
    }

    @Test
    fun `tipo desconhecido passa para o decodificador decidir`() {
        assertTrue(mimeTypeAccepted(null, listOf("image/png")))
        assertTrue(mimeTypeAccepted("", listOf("image/png")))
        assertTrue(mimeTypeAccepted("application/octet-stream", listOf("image/png")))
    }

    @Test
    fun `arquivo para virar foto - tipo e tamanho antes de ler`() {
        val regras = ImageRules()
        assertEquals(
            ImageRejection.UnsupportedType("application/pdf", listOf("image/*")),
            imageFileRejectionBeforeRead("application/pdf", 10, regras, 100),
        )
        assertEquals(ImageRejection.TooLarge(200, 100), imageFileRejectionBeforeRead("image/heic", 200, regras, 100))
        assertNull(imageFileRejectionBeforeRead("image/heic", -1, regras, 100))
        assertNull(imageFileRejectionBeforeRead("application/octet-stream", 50, regras, 100))
        assertIs<ImageRejection.UnsupportedType>(
            imageFileRejectionBeforeRead("image/gif", 50, ImageRules(acceptedMimeTypes = listOf("image/png")), 100),
        )
    }

    @Test
    fun `nao decodificou - tipo ou ilegivel`() {
        assertEquals(ImageRejection.Unreadable, undecodableImageRejection("image/png", ImageRules()))
        assertIs<ImageRejection.UnsupportedType>(undecodableImageRejection("application/octet-stream", ImageRules()))
        assertIs<ImageRejection.UnsupportedType>(undecodableImageRejection(null, ImageRules()))
    }

    @Test
    fun `arquivo como esta - tipo fora e tamanho informado`() {
        assertIs<ImageRejection.UnsupportedType>(fileAttachmentRejection("text/plain", 10, listOf("application/pdf"), 100))
        assertEquals(ImageRejection.TooLarge(300, 100), fileAttachmentRejection("application/pdf", 300, listOf("application/pdf"), 100))
        assertNull(fileAttachmentRejection("application/pdf", -1, listOf("application/pdf"), 100))
        assertEquals(
            ImageRejection.TooLarge(DEFAULT_MAX_FILE_BYTES + 1, DEFAULT_MAX_FILE_BYTES),
            fileAttachmentRejection("application/pdf", DEFAULT_MAX_FILE_BYTES + 1, listOf("*/*"), 0),
        )
    }

    // ---- mapeamentos ------------------------------------------------------------------------

    @Test
    fun `erros antigos viram motivos e voltam`() {
        ImagePickerError.entries.forEach { e -> assertEquals(e, e.toImageRejection().toImagePickerErrorOrNull()) }
        assertNull(ImageRejection.TooSmall(1, 1, 2, 2).toImagePickerErrorOrNull())
        assertNull(ImageRejection.TooLarge().toImagePickerErrorOrNull())
        assertEquals(AttachmentPickerError.FILE_TOO_LARGE, ImageRejection.TooLarge(1, 2).toAttachmentErrorOrNull())
        assertEquals(AttachmentPickerError.IMAGE_UNREADABLE, ImageRejection.UnsupportedType().toAttachmentErrorOrNull())
        assertNull(ImageRejection.TooSmall(1, 1, 2, 2).toAttachmentErrorOrNull())
        assertEquals(ImageRejection.TooLarge(maxBytes = 5), AttachmentPickerError.FILE_TOO_LARGE.toImageRejection(5))
    }

    @Test
    fun `leitura de arquivo vira motivo com os numeros`() {
        assertEquals(ImageRejection.TooLarge(30, 20), FilePickResult.TooLarge("a.png", 30, 20).toImageRejection())
        assertEquals(ImageRejection.TooLarge(), FilePickResult.Failed("a", FilePickFailure.OutOfMemory).toImageRejection())
        assertEquals(ImageRejection.Unreadable, FilePickResult.Failed("a", FilePickFailure.Unreadable).toImageRejection())
        assertNull(FilePickResult.Cancelled.toImageRejection())
        assertNull(FilePickResult.Picked(FileData("a", "image/png", ByteArray(1), 1)).toImageRejection())
    }

    @Test
    fun `envio recusado pelo servidor`() {
        assertEquals(ImageRejection.TooLarge(maxBytes = 5 * mb), imageUploadRejection(413, maxBytes = 5 * mb))
        assertIs<ImageRejection.TooLarge>(imageUploadRejection(422, serverCode = "MEDIA_TOO_LARGE"))
        assertIs<ImageRejection.UnsupportedType>(imageUploadRejection(415))
        assertIs<ImageRejection.UnsupportedType>(imageUploadRejection(422, serverCode = "MEDIA_TYPE_INVALID"))
        assertEquals(ImageRejection.UploadFailed("Sem espaço"), imageUploadRejection(500, serverMessage = "Sem espaço"))
        assertEquals(ImageRejection.UploadFailed(null), imageUploadRejection(-1, serverMessage = " "))
    }

    @Test
    fun `envio recusado lido do DomainResult com o limite dos detalhes`() {
        val erro = DomainResult.Error(413, "grande", serverCode = "FILE_TOO_LARGE", details = mapOf("maxBytes" to "2097152"))
        assertEquals(ImageRejection.TooLarge(maxBytes = 2 * mb), erro.toImageUploadRejection())
        val semLimite = DomainResult.Error(413, "grande")
        assertEquals(ImageRejection.TooLarge(maxBytes = 9), semLimite.toImageUploadRejection(fallbackMaxBytes = 9))
    }

    // ---- frases -----------------------------------------------------------------------------

    @Test
    fun `bytes para a frase`() {
        assertEquals("512 B", formatImageBytes(512, fmt))
        assertEquals("1.5 KB", formatImageBytes(1536, fmt))
        assertEquals("10 MB", formatImageBytes(10 * mb, fmt))
        assertEquals("2 MB", formatImageBytes(2 * mb, fmt))
        assertEquals("12 MB", formatImageBytes(12 * mb + 300_000, fmt))
    }

    @Test
    fun `formatos em palavras`() {
        assertEquals(listOf("JPG", "PNG", "HEIC"), imageFormatLabels(listOf("image/jpeg", "image/png", "image/heic", "image/jpg")))
        assertEquals(listOf("SVG", "PDF"), imageFormatLabels(listOf("image/svg+xml", "application/pdf")))
        assertTrue(imageFormatLabels(listOf("image/*")).isEmpty())
        assertEquals("JPG, PNG ou HEIC", joinWithOr(listOf("JPG", "PNG", "HEIC"), "%1\$s ou %2\$s"))
        assertEquals("PNG", joinWithOr(listOf("PNG"), "%1\$s ou %2\$s"))
        assertEquals("", joinWithOr(emptyList(), "%1\$s ou %2\$s"))
    }

    @Test
    fun `toda recusa tem frase - e o limite aparece`() {
        assertEquals("grande (12 MB), limite 10 MB", imageRejectionMessage(ImageRejection.TooLarge(12 * mb, 10 * mb), textos))
        assertEquals("grande, limite 2 MB", imageRejectionMessage(ImageRejection.TooLarge(maxBytes = 2 * mb), textos))
        assertEquals("grande", imageRejectionMessage(ImageRejection.TooLarge(), textos))
        assertEquals("tipo: JPG ou PNG", imageRejectionMessage(ImageRejection.UnsupportedType("image/gif", listOf("image/jpeg", "image/png")), textos))
        assertEquals("tipo", imageRejectionMessage(ImageRejection.UnsupportedType(), textos))
        assertEquals(
            "pequena 300 × 200 px, mínimo 512 × 512 px",
            imageRejectionMessage(ImageRejection.TooSmall(300, 200, 512, 512), textos),
        )
        assertEquals("ilegível", imageRejectionMessage(ImageRejection.Unreadable, textos))
        assertEquals("câmera negada", imageRejectionMessage(ImageRejection.CameraPermissionDenied, textos))
        assertEquals("câmera indisponível", imageRejectionMessage(ImageRejection.CameraUnavailable, textos))
        assertEquals("envio falhou", imageRejectionMessage(ImageRejection.UploadFailed(), textos))
        assertEquals("do servidor", imageRejectionMessage(ImageRejection.UploadFailed("do servidor"), textos))
    }

    @Test
    fun `template preenche os argumentos`() {
        assertEquals("a e b", fillTemplate("%1\$s e %2\$s", "a", "b"))
    }

    @Test
    fun `feedback do campo guarda e limpa`() {
        val estado = ImageFieldFeedbackState()
        assertNull(estado.rejection)
        estado.show(ImageRejection.Unreadable)
        assertEquals(ImageRejection.Unreadable, estado.rejection)
        estado.clear()
        assertNull(estado.rejection)
    }

    @Test
    fun `roteador - onRejected recebe tudo, antigo so o que tem par, resto fica pendente`() {
        val r = ImageRejectionRouter()
        val recebidos = mutableListOf<ImageRejection>()
        r.onRejected = { recebidos += it }
        r.reject(ImageRejection.TooSmall(1, 1, 2, 2))
        assertEquals(1, recebidos.size)
        assertNull(r.pending)

        val antigos = mutableListOf<ImagePickerError>()
        val r2 = ImageRejectionRouter()
        r2.legacy = { rej -> rej.toImagePickerErrorOrNull()?.let { antigos += it; true } ?: false }
        r2.reject(ImageRejection.Unreadable)
        assertEquals(listOf(ImagePickerError.IMAGE_UNREADABLE), antigos)
        assertNull(r2.pending)
        r2.reject(ImageRejection.TooLarge(1, 2))
        assertEquals(ImageRejection.TooLarge(1, 2), r2.pending)

        val r3 = ImageRejectionRouter()
        r3.reject(ImageRejection.CameraUnavailable)
        assertEquals(ImageRejection.CameraUnavailable, r3.pending) // sem ouvinte: a lib mostra
    }
}
