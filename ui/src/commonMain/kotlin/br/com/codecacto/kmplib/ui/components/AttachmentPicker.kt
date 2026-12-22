package br.com.codecacto.kmplib.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_attachment_file
import br.com.codecacto.kmplib.generated.resources.kmplib_attachment_gallery
import br.com.codecacto.kmplib.generated.resources.kmplib_attachment_take_photo
import br.com.codecacto.kmplib.generated.resources.kmplib_attachment_title_attachment
import br.com.codecacto.kmplib.generated.resources.kmplib_attachment_title_photo
import br.com.codecacto.kmplib.platform.DEFAULT_MAX_FILE_BYTES
import br.com.codecacto.kmplib.platform.FileData
import br.com.codecacto.kmplib.platform.FilePickFailure
import br.com.codecacto.kmplib.platform.FilePickResult
import br.com.codecacto.kmplib.platform.PickedFile
import br.com.codecacto.kmplib.platform.KmpLibPlatformInternalApi
import br.com.codecacto.kmplib.platform.rememberMultiFilePickerDelivering
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.number
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

// =================================================================================================
// Seletor de ANEXO — o jeito único de escolher anexo/foto numa tela (2.332.0).
//
// Regra da fábrica (fundador, 27/out/2026): todo lugar do app em que o usuário escolhe um anexo ou
// uma foto abre do MESMO jeito.
//   - o lugar aceita foto  → SEMPRE a folha com as 3 origens: Tirar foto · Galeria · Arquivo;
//   - o lugar NÃO aceita foto (só documento) → nenhuma folha: o seletor de arquivos abre direto.
// Origem: no LocAki, "Anexos do cliente" abria só Arquivos e "Fotos da entrega" só Galeria/Câmera —
// o cliente reclamou que cada lugar abria diferente.
// =================================================================================================

/** O que o lugar aceita, em três formas — decide a folha (ver [AttachmentAccept]). */
enum class AttachmentAcceptKind {
    /** Só foto (ex.: fotos da entrega). Folha com as 3 origens; TODAS devolvem [PickedAttachment.Photo]. */
    IMAGES_ONLY,

    /**
     * Foto **e** outros arquivos (ex.: anexos do cliente). Folha com as 3 origens; câmera e galeria
     * devolvem [PickedAttachment.Photo], "Arquivo" devolve [PickedAttachment.File] (como está).
     */
    IMAGES_AND_FILES,

    /** Só documento, sem foto (ex.: só PDF). Sem folha: o seletor de arquivos abre direto. */
    FILES_ONLY,
}

/** As origens que a folha oferece, na ordem em que aparecem. */
enum class AttachmentSource { CAMERA, GALLERY, FILE }

/**
 * O que o lugar aceita. **A forma é derivada dos tipos MIME, não escolhida à parte** — é isso que
 * garante a regra: se o lugar aceita imagem, a folha com câmera e galeria aparece; não há como
 * declarar "aceito `image/` + `*` mas só pelo seletor de arquivos".
 *
 * ```kotlin
 * AttachmentAccept.ImagesOnly                               // fotos da entrega
 * AttachmentAccept.AnyFile                                  // anexos do cliente (qualquer tipo)
 * AttachmentAccept.forMimeTypes(listOf("application/pdf"))  // só PDF → abre o seletor direto
 * AttachmentAccept.forMimeTypes(listOf("application/pdf", "image/png")) // PDF ou foto → folha
 * ```
 *
 * @property kind a forma derivada (ver [forMimeTypes]).
 * @property fileMimeTypes o filtro do seletor de arquivos ("Arquivo"), já normalizado.
 */
@Immutable
class AttachmentAccept private constructor(
    val kind: AttachmentAcceptKind,
    val fileMimeTypes: List<String>,
) {
    /** `true` quando o lugar aceita foto — e, por isso, abre a folha. */
    val acceptsPhotos: Boolean get() = kind != AttachmentAcceptKind.FILES_ONLY

    override fun equals(other: Any?): Boolean =
        other is AttachmentAccept && other.kind == kind && other.fileMimeTypes == fileMimeTypes

    override fun hashCode(): Int = 31 * kind.hashCode() + fileMimeTypes.hashCode()

    override fun toString(): String = "AttachmentAccept(kind=$kind, fileMimeTypes=$fileMimeTypes)"

    companion object {
        /** Só foto. "Arquivo" abre o seletor filtrado para imagem, e o resultado vira [PickedImage]. */
        val ImagesOnly: AttachmentAccept = AttachmentAccept(AttachmentAcceptKind.IMAGES_ONLY, listOf("image/*"))

        /** Qualquer arquivo — e, portanto, foto também. */
        val AnyFile: AttachmentAccept = AttachmentAccept(AttachmentAcceptKind.IMAGES_AND_FILES, listOf("*/*"))

        /**
         * A forma pelos tipos MIME aceitos (minúsculas, espaços e vazios descartados; lista vazia =
         * qualquer arquivo):
         * - todos `image/…` → [AttachmentAcceptKind.IMAGES_ONLY] (a saída é sempre JPEG — ver [PickedImage]);
         * - algum `image/…` ou `*` + `/` + `*` → [AttachmentAcceptKind.IMAGES_AND_FILES];
         * - nenhum que aceite imagem → [AttachmentAcceptKind.FILES_ONLY].
         */
        fun forMimeTypes(mimeTypes: List<String>): AttachmentAccept {
            val tipos = mimeTypes.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
            if (tipos.isEmpty() || ANY_MIME in tipos) return AnyFile
            val imagens = tipos.count { it.startsWith("image/") }
            val kind = when {
                imagens == tipos.size -> AttachmentAcceptKind.IMAGES_ONLY
                imagens > 0 -> AttachmentAcceptKind.IMAGES_AND_FILES
                else -> AttachmentAcceptKind.FILES_ONLY
            }
            return AttachmentAccept(kind, tipos)
        }
    }
}

private const val ANY_MIME = "*/*"

/**
 * O que a tela vai fazer para uma configuração — regra pura, testada no `commonTest`.
 *
 * @property showsSheet folha com as origens (lugar aceita foto) ou seletor de arquivos direto.
 * @property options as origens da folha, na ordem; vazio quando não há folha.
 * @property fileDeliversPhoto `true` = o "Arquivo" passa pelo tratamento de foto (sai [PickedImage]).
 */
internal data class AttachmentPickerPlan(
    val showsSheet: Boolean,
    val options: List<AttachmentSource>,
    val fileMimeTypes: List<String>,
    val fileDeliversPhoto: Boolean,
)

/**
 * Para onde vai um pedido de origem direta ([AttachmentPickerLauncher.launch] com origem): a origem
 * pedida, se o lugar a oferece; senão o seletor de arquivos, a única saída de quem não aceita foto.
 * É o que impede a câmera de abrir num lugar só de documento. Pura e testada.
 */
internal fun attachmentDirectTarget(plan: AttachmentPickerPlan, source: AttachmentSource): AttachmentSource =
    if (source in plan.options) source else AttachmentSource.FILE

/** Prende o resultado ao pedido de AGORA: quem chamar [deliver] depois não vê o pedido seguinte (2.403.0). */
internal fun <T> deliveryTo(requestId: String?, deliver: (T, String?) -> Unit): (T) -> Unit = { deliver(it, requestId) }

internal fun attachmentPickerPlan(accept: AttachmentAccept): AttachmentPickerPlan = when (accept.kind) {
    AttachmentAcceptKind.FILES_ONLY -> AttachmentPickerPlan(
        showsSheet = false,
        options = emptyList(),
        fileMimeTypes = accept.fileMimeTypes,
        fileDeliversPhoto = false,
    )
    AttachmentAcceptKind.IMAGES_ONLY, AttachmentAcceptKind.IMAGES_AND_FILES -> AttachmentPickerPlan(
        showsSheet = true,
        options = listOf(AttachmentSource.CAMERA, AttachmentSource.GALLERY, AttachmentSource.FILE),
        fileMimeTypes = accept.fileMimeTypes,
        fileDeliversPhoto = accept.kind == AttachmentAcceptKind.IMAGES_ONLY,
    )
}

/**
 * Um anexo escolhido. Duas formas, e o tipo diz qual:
 * - [Photo] — foto já tratada ([PickedImage]: JPEG, em pé, sem EXIF/GPS, HEIC→JPEG, teto), com nome
 *   de arquivo pronto para enviar;
 * - [File] — arquivo **como está**, por referência ([PickedFile]: lido sob demanda, um por vez).
 *
 * Para enviar sem tratar os dois casos à parte: [readForUpload].
 */
sealed interface PickedAttachment {
    /** De onde veio. */
    val origin: AttachmentSource

    /** Nome para o anexo (`foto-AAAAMMDD-HHMMSS.jpg` na foto da câmera/galeria). Pode conter dado pessoal. */
    val fileName: String

    /** Tipo do conteúdo: `image/jpeg` na foto; o informado pelo sistema no arquivo. */
    val mimeType: String

    /**
     * A abertura que originou este anexo (2.403.0): o que foi passado a
     * [AttachmentPickerLauncher.launch]`(requestId)`; `null` se a abertura não foi identificada.
     */
    val requestId: String?

    /**
     * Uma foto tratada. Veio da câmera, da galeria ou — em [AttachmentAcceptKind.IMAGES_ONLY] — do
     * seletor de arquivos, e nos três casos passou pela MESMA codificação do
     * [rememberImagePickerLauncher].
     */
    class Photo(
        val image: PickedImage,
        override val origin: AttachmentSource,
        override val fileName: String,
        override val requestId: String? = null,
    ) : PickedAttachment {
        override val mimeType: String get() = image.mimeType

        /**
         * Quando a foto foi tirada (2.383.0) — o mesmo [PickedImage.takenAt]: câmera = o instante da
         * captura; galeria e "Arquivo" = o EXIF do original (e, no iOS, a fototeca). `null` = a fonte
         * não tinha data: só então peça à pessoa.
         */
        val takenAt: PhotoTakenAt? get() = image.takenAt

        override fun equals(other: Any?): Boolean =
            other is Photo && other.image == image && other.origin == origin && other.fileName == fileName

        override fun hashCode(): Int = (image.hashCode() * 31 + origin.hashCode()) * 31 + fileName.hashCode()

        /** Sem nome e sem bytes: o nome de arquivo escolhido pode conter dado pessoal. */
        override fun toString(): String =
            "PickedAttachment.Photo(origin=$origin, ${image.widthPx}x${image.heightPx}, bytes=${image.bytes.size})"
    }

    /** Um arquivo como está, por referência (só em [AttachmentAcceptKind.IMAGES_AND_FILES]/[AttachmentAcceptKind.FILES_ONLY]). */
    class File(val file: PickedFile, override val requestId: String? = null) : PickedAttachment {
        override val origin: AttachmentSource get() = AttachmentSource.FILE
        override val fileName: String get() = file.name
        override val mimeType: String get() = file.mimeType

        override fun toString(): String = "PickedAttachment.File($file)"
    }
}

/**
 * Os bytes para enviar, com o mesmo desfecho tipado do seletor de arquivos — [FilePickResult.Picked]
 * (nome, tipo e conteúdo), [FilePickResult.TooLarge] ou [FilePickResult.Failed]; nunca lança.
 *
 * Foto: os bytes já estão em memória (JPEG reduzido) e só se confere o teto. Arquivo: lido agora,
 * com teto ([PickedFile.read]) — chame um por vez, logo antes de enviar.
 */
suspend fun PickedAttachment.readForUpload(maxBytes: Long = DEFAULT_MAX_FILE_BYTES): FilePickResult =
    when (this) {
        is PickedAttachment.Photo -> photoUploadResult(this, maxBytes)
        is PickedAttachment.File -> file.read(maxBytes)
    }

internal fun photoUploadResult(photo: PickedAttachment.Photo, maxBytes: Long): FilePickResult {
    val tamanho = photo.image.bytes.size.toLong()
    return if (maxBytes > 0 && tamanho > maxBytes) {
        FilePickResult.TooLarge(photo.fileName, tamanho, maxBytes)
    } else {
        FilePickResult.Picked(FileData(photo.fileName, photo.mimeType, photo.image.bytes, tamanho))
    }
}

/** Só as fotos (útil em [AttachmentAcceptKind.IMAGES_ONLY], onde toda entrega é foto). */
fun List<PickedAttachment>.photos(): List<PickedImage> = filterIsInstance<PickedAttachment.Photo>().map { it.image }

/**
 * Nome padrão da foto: `foto-AAAAMMDD-HHMMSS.jpg` na hora local; [sequence] > 1 acrescenta `-N`
 * (várias fotos da galeria no mesmo segundo não repetem nome).
 */
fun photoAttachmentFileName(at: LocalDateTime, sequence: Int = 1): String {
    fun Int.dois() = toString().padStart(2, '0')
    val data = "${at.year.toString().padStart(4, '0')}${at.month.number.dois()}${at.day.dois()}"
    val hora = "${at.hour.dois()}${at.minute.dois()}${at.second.dois()}"
    val sufixo = if (sequence > 1) "-$sequence" else ""
    return "foto-$data-$hora$sufixo.jpg"
}

/**
 * Nome de arquivo para a foto que veio do seletor de arquivos e foi recodificada: a base do nome
 * original com `.jpg` (`IMG_0042.HEIC` → `IMG_0042.jpg`). Base vazia → [fallback].
 */
internal fun jpegFileNameFor(originalName: String, fallback: String): String {
    val base = originalName.trim().let { if ('.' in it) it.substringBeforeLast('.') else it }.trim()
    return if (base.isEmpty()) fallback else "$base.jpg"
}

/** Por que um anexo NÃO veio. Desistir (fechar a folha ou o seletor) não é erro e não chega aqui. */
enum class AttachmentPickerError {
    /** Câmera negada pela pessoa — ou `CAMERA` não declarada no manifest do app. */
    CAMERA_PERMISSION_DENIED,

    /** A câmera não abriu (aparelho sem câmera, sem app de câmera, falha do sistema). */
    CAMERA_UNAVAILABLE,

    /** A foto escolhida não pôde ser lida ou não é imagem (inclusive o "Arquivo" de [AttachmentAcceptKind.IMAGES_ONLY]). */
    IMAGE_UNREADABLE,

    /** Em [AttachmentAcceptKind.IMAGES_ONLY], o arquivo passou do teto `maxImageFileBytes`. */
    FILE_TOO_LARGE,

    /** Em [AttachmentAcceptKind.IMAGES_ONLY], o arquivo não pôde ser lido do provedor. */
    FILE_UNREADABLE,
}

internal fun ImagePickerError.toAttachmentError(): AttachmentPickerError = when (this) {
    ImagePickerError.CAMERA_PERMISSION_DENIED -> AttachmentPickerError.CAMERA_PERMISSION_DENIED
    ImagePickerError.CAMERA_UNAVAILABLE -> AttachmentPickerError.CAMERA_UNAVAILABLE
    ImagePickerError.IMAGE_UNREADABLE -> AttachmentPickerError.IMAGE_UNREADABLE
}

internal fun FilePickResult.toAttachmentError(): AttachmentPickerError? = when (this) {
    is FilePickResult.Picked, FilePickResult.Cancelled -> null
    is FilePickResult.TooLarge -> AttachmentPickerError.FILE_TOO_LARGE
    is FilePickResult.Failed -> if (reason == FilePickFailure.OutOfMemory) {
        AttachmentPickerError.FILE_TOO_LARGE
    } else {
        AttachmentPickerError.FILE_UNREADABLE
    }
}

/**
 * O motivo de recusar, ANTES de ler, um arquivo que deveria virar foto: tipo fora de
 * [ImageRules.acceptedMimeTypes] (ou que nem é imagem) e tamanho informado acima de [maxReadBytes].
 * `null` = pode ler. Pura e testada.
 */
internal fun imageFileRejectionBeforeRead(
    mimeType: String?,
    sizeBytes: Long,
    rules: ImageRules,
    maxReadBytes: Long,
): ImageRejection? {
    val tipo = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    val conhecido = tipo.isNotEmpty() && tipo != "application/octet-stream"
    if (conhecido && (!tipo.startsWith("image/") || !mimeTypeAccepted(tipo, rules.acceptedMimeTypes))) {
        return ImageRejection.UnsupportedType(tipo, rules.acceptedMimeTypes)
    }
    if (maxReadBytes > 0 && sizeBytes > maxReadBytes) return ImageRejection.TooLarge(sizeBytes, maxReadBytes)
    return null
}

/**
 * O arquivo foi lido e não decodificou: se o tipo não diz "imagem", o motivo é TIPO (ex.: um PDF
 * com nome de foto); se diz, a imagem está ilegível. Pura e testada.
 */
internal fun undecodableImageRejection(mimeType: String?, rules: ImageRules): ImageRejection {
    val tipo = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    return if (tipo.startsWith("image/")) ImageRejection.Unreadable else ImageRejection.UnsupportedType(tipo.ifEmpty { null }, rules.acceptedMimeTypes)
}

/**
 * O motivo de recusar um arquivo entregue como está: tipo fora dos aceitos ou tamanho informado
 * acima de [maxBytes] (tamanho desconhecido passa — o [readForUpload] lê com teto). Pura e testada.
 */
internal fun fileAttachmentRejection(
    mimeType: String?,
    sizeBytes: Long,
    acceptedMimeTypes: List<String>,
    maxBytes: Long,
): ImageRejection? {
    if (!mimeTypeAccepted(mimeType, acceptedMimeTypes)) return ImageRejection.UnsupportedType(mimeType, acceptedMimeTypes)
    val teto = if (maxBytes <= 0) DEFAULT_MAX_FILE_BYTES else maxBytes
    if (sizeBytes > teto) return ImageRejection.TooLarge(sizeBytes, teto)
    return null
}

/**
 * Teto de leitura do arquivo de IMAGEM em [AttachmentAcceptKind.IMAGES_ONLY] (40 MiB): uma foto
 * HEIC/JPEG de 48 MP fica bem abaixo disso; acima, é outra coisa que não uma foto de celular.
 */
const val ATTACHMENT_IMAGE_FILE_MAX_BYTES: Long = 40L * 1024L * 1024L

/** Textos da folha. Default nos 4 idiomas da lib: [rememberAttachmentPickerTexts]. */
@Immutable
data class AttachmentPickerTexts(
    val title: String,
    val takePhoto: String,
    val gallery: String,
    val file: String,
)

/** Os textos da folha no idioma da tela; o título diz "foto" ou "anexo" conforme [accept]. */
@Composable
fun rememberAttachmentPickerTexts(accept: AttachmentAccept): AttachmentPickerTexts = AttachmentPickerTexts(
    title = kmpStringResource(
        if (accept.kind == AttachmentAcceptKind.IMAGES_ONLY) {
            Res.string.kmplib_attachment_title_photo
        } else {
            Res.string.kmplib_attachment_title_attachment
        },
    ),
    takePhoto = kmpStringResource(Res.string.kmplib_attachment_take_photo),
    gallery = kmpStringResource(Res.string.kmplib_attachment_gallery),
    file = kmpStringResource(Res.string.kmplib_attachment_file),
)

/** Ids estáveis da folha, para o Maestro (visíveis como `resource-id` também no Android). */
object AttachmentPickerTestTags {
    const val FOLHA: String = "anexo-folha"
    const val TITULO: String = "anexo-titulo"
    const val CAMERA: String = "anexo-opcao-camera"
    const val GALERIA: String = "anexo-opcao-galeria"
    const val ARQUIVO: String = "anexo-opcao-arquivo"

    fun of(source: AttachmentSource): String = when (source) {
        AttachmentSource.CAMERA -> CAMERA
        AttachmentSource.GALLERY -> GALERIA
        AttachmentSource.FILE -> ARQUIVO
    }
}

/** O disparo do seletor de anexo. Guarde-o e chame [launch] no `onClick`. */
class AttachmentPickerLauncher internal constructor(
    private val onLaunch: (requestId: String?) -> Unit,
    private val onLaunchSource: (source: AttachmentSource, requestId: String?) -> Unit,
) {
    /** O caminho padrão: a folha com as 3 origens, ou o seletor de arquivos direto (lugar sem foto). */
    fun launch() = onLaunch(null)

    /**
     * O mesmo, dizendo PARA QUAL registro é (2.403.0). O id volta em [PickedAttachment.requestId], mesmo que
     * a pessoa já tenha tocado em outro registro enquanto a foto era preparada, e sobrevive ao sistema
     * destruir a tela com a câmera aberta. Use onde um seletor só atende vários registros.
     */
    fun launch(requestId: String) = onLaunch(requestId)

    /**
     * Abre uma origem **sem a folha da lib**, com a mesma entrega e o mesmo tratamento dela (2.339.0).
     * Para quem desenha a própria folha com as 3 origens porque o "Tirar foto" é uma CÂMERA PRÓPRIA
     * (câmera guiada com silhueta) ou porque há protótipo: chame `launch(AttachmentSource.GALLERY)` e
     * `launch(AttachmentSource.FILE)`, e a câmera é do app. Em [AttachmentAccept.ImagesOnly], "Arquivo"
     * devolve o MESMO [PickedAttachment.Photo] da galeria.
     *
     * Origem que o lugar não oferece (câmera/galeria onde não se aceita foto) abre o seletor de arquivos.
     */
    fun launch(source: AttachmentSource) = onLaunchSource(source, null)

    /** Origem direta com o registro de destino (2.403.0). Ver [launch] com `requestId`. */
    fun launch(source: AttachmentSource, requestId: String) = onLaunchSource(source, requestId)
}

/**
 * **O seletor de anexo/foto padrão da fábrica** (2.332.0). Toda tela que escolhe anexo ou foto usa
 * este — e assim todo lugar abre do mesmo jeito:
 * - **aceita foto** ([AttachmentAccept.acceptsPhotos]) → folha com **Tirar foto · Galeria · Arquivo**;
 * - **não aceita foto** → o seletor de arquivos do sistema abre **direto**, sem folha.
 *
 * ### (a) Só foto — `AttachmentAccept.ImagesOnly`
 * As três origens devolvem [PickedAttachment.Photo] — inclusive "Arquivo", que abre o seletor de
 * arquivos filtrado para imagem e passa o escolhido pela MESMA codificação da galeria: quem grava foto
 * nunca recebe HEIC, bytes crus ou GPS. Arquivo que não é imagem legível → `onError`
 * ([AttachmentPickerError.IMAGE_UNREADABLE]); acima de [maxImageFileBytes] → [AttachmentPickerError.FILE_TOO_LARGE].
 * ```kotlin
 * val fotos = rememberAttachmentPicker(
 *     accept = AttachmentAccept.ImagesOnly,
 *     onPicked = { anexos -> vm.dispatch(Action.FotosEscolhidas(anexos.photos())) },
 *     onError = { motivo -> vm.dispatch(Action.FalhaNoAnexo(motivo)) },
 *     maxDimension = 2048, jpegQuality = 90,      // foto que vai ser examinada (vistoria)
 * )
 * PhotoStrip(…, onAdd = { fotos.launch() })
 * ```
 *
 * ### (b) Foto e arquivo — `AttachmentAccept.AnyFile` (ou `forMimeTypes` com imagem + documento)
 * Câmera/Galeria devolvem [PickedAttachment.Photo] (`fileName` = `foto-AAAAMMDD-HHMMSS.jpg`,
 * `mimeType` = `image/jpeg`); "Arquivo" devolve [PickedAttachment.File], **como está**, vários de
 * uma vez. Para enviar os dois do mesmo jeito: [readForUpload].
 * ```kotlin
 * val anexar = rememberAttachmentPicker(
 *     accept = AttachmentAccept.AnyFile,
 *     onPicked = { anexos -> vm.dispatch(Action.Anexar(anexos)) },
 *     onError = { motivo -> vm.dispatch(Action.FalhaNoAnexo(motivo)) },
 * )
 * // no ViewModel, um por vez:
 * when (val r = anexo.readForUpload(maxBytes = 20L * 1024 * 1024)) {
 *     is FilePickResult.Picked -> api.enviar(r.file.name, r.file.mimeType, r.file.data)
 *     is FilePickResult.TooLarge, is FilePickResult.Failed -> avisar()
 *     FilePickResult.Cancelled -> Unit
 * }
 * ```
 *
 * ### (c) Só documento — `AttachmentAccept.forMimeTypes(listOf("application/pdf"))`
 * Sem folha: `launch()` abre o seletor de arquivos direto; tudo chega como [PickedAttachment.File].
 *
 * ### (d) Um seletor para vários registros (2.403.0)
 * Não guarde "o item tocado" numa variável da tela: a foto leva um tempo para ser preparada, e se a
 * pessoa tocar em outro item antes disso ela cai no registro errado. Passe o id na abertura e leia-o
 * no resultado:
 * ```kotlin
 * val fotos = rememberAttachmentPicker(
 *     accept = AttachmentAccept.ImagesOnly,
 *     onPicked = { anexos ->
 *         val itemId = anexos.first().requestId ?: return@rememberAttachmentPicker
 *         vm.dispatch(Action.FotosDoItem(itemId, anexos.photos()))
 *     },
 *     onError = { motivo -> vm.dispatch(Action.FalhaNoAnexo(motivo)) },
 * )
 * itens.forEach { item -> LinhaDoItem(item, onAdicionarFoto = { fotos.launch(requestId = item.id) }) }
 * ```
 * Todos os anexos de uma entrega são da mesma abertura.
 *
 * ### Contrato
 * - [onPicked] **nunca recebe lista vazia**; desistir (fechar folha, câmera, galeria ou seletor) é
 *   silêncio — nem [onPicked] nem [onError].
 * - [onError] vem **uma vez** por escolha, mesmo que vários itens falhem; o que deu certo é entregue.
 * - [allowMultiple] = `false` → no máximo um item. A câmera dá sempre uma foto.
 * - [selectionLimit] limita a galeria múltipla (o seletor de arquivos do sistema não tem limite).
 * - Câmera própria ou folha do protótipo: [AttachmentPickerLauncher.launch] com a origem (2.339.0).
 *
 * ### Requisitos do app consumidor
 * - **Android:** `<uses-permission android:name="android.permission.CAMERA" />` no manifest do APP
 *   (sem ela o sistema nega na hora e chega [AttachmentPickerError.CAMERA_PERMISSION_DENIED]). O
 *   `FileProvider` vem do `kmplib-platform` — não redeclarar. Galeria (Photo Picker) e arquivos
 *   (Storage Access Framework) não pedem permissão.
 * - **iOS:** `NSCameraUsageDescription` no `Info.plist` (sem ela o app FECHA ao abrir a câmera). A
 *   galeria (`PHPicker`) e os arquivos (`UIDocumentPicker`) rodam fora do processo e não pedem
 *   `NSPhotoLibraryUsageDescription`.
 *
 * @param accept o que o lugar aceita — decide se há folha e o que "Arquivo" devolve.
 * @param maxDimension/jpegQuality o tratamento da foto, como no [rememberImagePickerLauncher].
 * @param maxImageFileBytes teto de leitura do "Arquivo" em [AttachmentAcceptKind.IMAGES_ONLY].
 * @param texts textos da folha; default nos 4 idiomas.
 * @param imageRules (2.387.0) o que a FOTO entregue precisa cumprir — tamanho (default 10 MiB),
 *   tipo de origem (default qualquer imagem) e medida mínima (default nenhuma). Ver [ImageRules].
 * @param maxFileBytes (2.387.0) teto do arquivo entregue COMO ESTÁ ([PickedAttachment.File]),
 *   conferido na escolha pelo tamanho que o provedor informa (default [DEFAULT_MAX_FILE_BYTES], o
 *   mesmo do [readForUpload]); acima dele o arquivo não é entregue e a pessoa é avisada.
 * @param onRejected (2.387.0) o motivo completo de cada recusa ([ImageRejection], com o limite) —
 *   ponha em [ImageFieldMessage] embaixo do campo (ver [rememberImageFieldFeedback]). Com ele,
 *   [onError] NÃO é chamado (um motivo, um aviso). Sem ele, [onError] recebe o que tem par em
 *   [AttachmentPickerError] e **a lib mostra o resto num diálogo** (imagem pequena, tipo não aceito
 *   fora de "só foto"): nenhuma recusa fica calada.
 *
 * ### Nunca calado (2.387.0, regra do fundador de 30/nov/2026)
 * Toda recusa chega a alguém: [onRejected], [onError] ou o diálogo da lib (id `imagem-recusada`).
 * Arquivo de tipo fora de [accept] (o provedor às vezes ignora o filtro) é recusado com
 * [ImageRejection.UnsupportedType]; foto acima de [ImageRules.maxFileBytes] ou abaixo da medida
 * mínima, com [ImageRejection.TooLarge]/[ImageRejection.TooSmall] — sempre com o número na frase.
 */
@OptIn(ExperimentalMaterial3Api::class, KmpLibPlatformInternalApi::class)
@Composable
fun rememberAttachmentPicker(
    accept: AttachmentAccept,
    onPicked: (List<PickedAttachment>) -> Unit,
    onError: (AttachmentPickerError) -> Unit,
    allowMultiple: Boolean = true,
    selectionLimit: Int = MULTI_IMAGE_PICKER_DEFAULT_LIMIT,
    maxDimension: Int = PICKED_IMAGE_MAX_DIMENSION,
    jpegQuality: Int = PICKED_IMAGE_JPEG_QUALITY,
    maxImageFileBytes: Long = ATTACHMENT_IMAGE_FILE_MAX_BYTES,
    texts: AttachmentPickerTexts = rememberAttachmentPickerTexts(accept),
    imageRules: ImageRules = ImageRules(),
    maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
    onRejected: ((ImageRejection) -> Unit)? = null,
): AttachmentPickerLauncher {
    val plan = remember(accept) { attachmentPickerPlan(accept) }
    val entregar by rememberUpdatedState(onPicked)
    val falharAntigo by rememberUpdatedState(onError)
    val recusa = rememberImageRejectionRouter(onRejected) { r -> r.toAttachmentErrorOrNull()?.let { falharAntigo(it) } }
    val regras by rememberUpdatedState(imageRules)
    val tetoDoArquivo by rememberUpdatedState(maxFileBytes)
    val tetoArquivo by rememberUpdatedState(maxImageFileBytes)
    val tetoFoto by rememberUpdatedState(maxDimension)
    val qualidade by rememberUpdatedState(jpegQuality)
    val escopo = rememberCoroutineScope()
    var folhaAberta by remember { mutableStateOf(false) }
    // Para qual registro é a abertura corrente (2.403.0). Salvo: a câmera costuma levar o sistema a destruir a
    // Activity. Lido pelos `deliveryFor` antes de a foto ser preparada, nunca na hora de entregar.
    var pedido by rememberSaveable { mutableStateOf<String?>(null) }
    // Origem escolhida na folha, à espera de a folha sair da composição (2.344.0).
    var origemPendente by remember { mutableStateOf<AttachmentSource?>(null) }

    fun agora(): LocalDateTime = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())

    // Foto aceita vai; a recusada é avisada UMA vez por escolha (a primeira), sem custar as outras.
    fun entregarFotos(fotos: List<PickedImage>, origem: AttachmentSource, requestId: String?) {
        if (fotos.isEmpty()) return
        val hora = agora()
        val motivos = fotos.map { validatePickedImage(it, regras, tetoFoto) }
        val aceitas = fotos.indices.filter { motivos[it] == null }
            .map { i -> PickedAttachment.Photo(fotos[i], origem, photoAttachmentFileName(hora, i + 1), requestId) }
        if (aceitas.isNotEmpty()) entregar(aceitas)
        motivos.firstOrNull { it != null }?.let(recusa::reject)
    }

    val camera = rememberCameraPhotoLauncher(
        deliveryFor = { deliveryTo(pedido) { foto, id -> entregarFotos(listOf(foto), AttachmentSource.CAMERA, id) } },
        onError = { recusa.reject(it.toImageRejection()) },
        maxDimension = maxDimension,
        jpegQuality = jpegQuality,
    )
    // As plataformas direto (e não o `rememberImagePickerLauncher` público): a regra e o aviso são
    // DESTE seletor, com um roteador só — senão cada motivo poderia aparecer duas vezes.
    val galeriaUma = rememberPlatformImagePickerLauncher(
        source = ImagePickerSource.GALLERY_ONLY,
        deliveryFor = { deliveryTo(pedido) { foto, id -> entregarFotos(listOf(foto), AttachmentSource.GALLERY, id) } },
        onError = { recusa.reject(it.toImageRejection()) },
        maxDimension = maxDimension,
        jpegQuality = jpegQuality,
    )
    val galeriaVarias = rememberPlatformMultiImagePickerLauncher(
        selectionLimit = selectionLimit,
        deliveryFor = { deliveryTo(pedido) { fotos, id -> entregarFotos(fotos, AttachmentSource.GALLERY, id) } },
        onError = { recusa.reject(it.toImageRejection()) },
        maxDimension = maxDimension,
        jpegQuality = jpegQuality,
    )

    // "Arquivo" que vira foto (IMAGES_ONLY): lê um por vez, com teto, e codifica fora da main.
    fun arquivosComoFotos(arquivos: List<PickedFile>, requestId: String?) {
        val teto = tetoArquivo
        val dimensao = tetoFoto
        val q = qualidade
        val regrasAgora = regras
        escopo.launch {
            val hora = agora()
            val fotos = ArrayList<PickedAttachment.Photo>(arquivos.size)
            var primeiroMotivo: ImageRejection? = null
            arquivos.forEachIndexed { i, arquivo ->
                val motivo: ImageRejection? = try {
                    imageFileRejectionBeforeRead(arquivo.mimeType, arquivo.sizeBytes, regrasAgora, teto)
                        ?: when (val lido = arquivo.read(teto)) {
                            is FilePickResult.Picked -> {
                                val foto = withContext(Dispatchers.Default) {
                                    encodePickedImageFromBytes(lido.file.data, dimensao, q)
                                }
                                when {
                                    foto == null -> undecodableImageRejection(arquivo.mimeType, regrasAgora)
                                    else -> validatePickedImage(foto, regrasAgora, dimensao) ?: run {
                                        val nome = jpegFileNameFor(arquivo.name, photoAttachmentFileName(hora, i + 1))
                                        fotos += PickedAttachment.Photo(foto, AttachmentSource.FILE, nome, requestId)
                                        null
                                    }
                                }
                            }
                            else -> lido.toImageRejection()
                        }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Arquivo de imagem não pôde ser tratado: ${e::class.simpleName}")
                    ImageRejection.Unreadable
                }
                if (motivo != null && primeiroMotivo == null) primeiroMotivo = motivo
            }
            if (fotos.isNotEmpty()) entregar(fotos)
            primeiroMotivo?.let(recusa::reject)
        }
    }

    fun entregarArquivos(escolhidos: List<PickedFile>, requestId: String?) {
        // Lista vazia = fechou o seletor: silêncio.
        if (escolhidos.isEmpty()) return
        if (plan.fileDeliversPhoto) {
            arquivosComoFotos(escolhidos, requestId)
        } else {
            // Arquivo como está: confere tipo (o provedor às vezes ignora o filtro) e tamanho informado.
            val motivos = escolhidos.map { fileAttachmentRejection(it.mimeType, it.sizeBytes, plan.fileMimeTypes, tetoDoArquivo) }
            val aceitos = escolhidos.filterIndexed { i, _ -> motivos[i] == null }
            if (aceitos.isNotEmpty()) entregar(aceitos.map { PickedAttachment.File(it, requestId) })
            motivos.firstOrNull { it != null }?.let(recusa::reject)
        }
    }

    val arquivos = rememberMultiFilePickerDelivering(
        mimeTypes = plan.fileMimeTypes,
        allowMultiple = allowMultiple,
        deliveryFor = { deliveryTo(pedido) { escolhidos, id -> entregarArquivos(escolhidos, id) } },
    )

    fun abrir(origem: AttachmentSource) {
        when (origem) {
            AttachmentSource.CAMERA -> camera.launch()
            AttachmentSource.GALLERY -> if (allowMultiple) galeriaVarias.launch() else galeriaUma.launch()
            AttachmentSource.FILE -> arquivos()
        }
    }

    // O seletor do sistema abre só DEPOIS de a folha sair da composição (2.344.0). No iOS (Compose 1.10) a
    // folha mora numa janela própria do Compose (`LayersWindow`), que é a janela-chave enquanto ela está na
    // tela: apresentar antes de ela sair punha o seletor NESSA janela, que some com a folha — e o seletor
    // sumia junto (a extensão de fotos chegava a subir, nada aparecia). Era o que a 2.343.0 ainda fazia ao
    // abrir no fim do `hide()`. Dois frames: a composição que tira a folha é aplicada, e a camada dela sai.
    LaunchedEffect(folhaAberta, origemPendente) {
        val origem = origemPendente ?: return@LaunchedEffect
        if (folhaAberta) return@LaunchedEffect
        withFrameNanos { }
        withFrameNanos { }
        origemPendente = null
        abrir(origem)
    }

    if (folhaAberta) {
        val estadoDaFolha = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        AppModalBottomSheet(
            onDismissRequest = { folhaAberta = false },
            modifier = Modifier.testTag(AttachmentPickerTestTags.FOLHA),
            sheetState = estadoDaFolha,
        ) {
            AttachmentSourceSheetContent(
                title = texts.title,
                options = plan.options,
                texts = texts,
                onSelect = { origem ->
                    // A folha FECHA (animação inteira) e SAI da composição; só então o seletor abre — o
                    // [LaunchedEffect] abaixo. Padrão do Material 3 (`hide()` e depois remover).
                    escopo.launch { estadoDaFolha.hide() }.invokeOnCompletion { causa ->
                        // Cancelado = a tela saiu no meio da animação: não abre seletor por cima de outra tela.
                        if (causa == null) origemPendente = origem
                        folhaAberta = false
                    }
                },
            )
        }
    }

    return remember(plan, allowMultiple, camera, galeriaUma, galeriaVarias, arquivos) {
        AttachmentPickerLauncher(
            onLaunch = { id ->
                pedido = id
                if (plan.showsSheet) folhaAberta = true else abrir(AttachmentSource.FILE)
            },
            onLaunchSource = { origem, id ->
                pedido = id
                abrir(attachmentDirectTarget(plan, origem))
            },
        )
    }
}

@Composable
internal fun AttachmentSourceSheetContent(
    title: String,
    options: List<AttachmentSource>,
    texts: AttachmentPickerTexts,
    onSelect: (AttachmentSource) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .padding(horizontal = 24.dp, vertical = 8.dp)
                .semantics { heading() }
                .testTag(AttachmentPickerTestTags.TITULO),
        )
        options.forEach { origem ->
            val (rotulo, icone) = when (origem) {
                AttachmentSource.CAMERA -> texts.takePhoto to Icons.Filled.CameraAlt
                AttachmentSource.GALLERY -> texts.gallery to Icons.Filled.PhotoLibrary
                AttachmentSource.FILE -> texts.file to Icons.Filled.AttachFile
            }
            AttachmentSourceRow(rotulo, icone, AttachmentPickerTestTags.of(origem)) { onSelect(origem) }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun AttachmentSourceRow(label: String, icon: ImageVector, tag: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(label) },
        // Decorativo: o rótulo já diz tudo ao leitor de tela.
        leadingContent = { Icon(icon, contentDescription = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag),
    )
}

/** Só a câmera — permissão, captura e a MESMA codificação do [rememberImagePickerLauncher]. */
@Composable
internal expect fun rememberCameraPhotoLauncher(
    deliveryFor: () -> ((PickedImage) -> Unit),
    onError: (ImagePickerError) -> Unit,
    maxDimension: Int,
    jpegQuality: Int,
): ImagePickerLauncher

/** Bytes de imagem (qualquer formato que o sistema leia, HEIC inclusive) → [PickedImage]; `null` = ilegível. */
internal expect fun encodePickedImageFromBytes(bytes: ByteArray, maxDimension: Int, jpegQuality: Int): PickedImage?

private const val TAG = "KmpLibAttachmentPicker"
