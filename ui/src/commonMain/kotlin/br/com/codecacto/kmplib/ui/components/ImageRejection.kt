package br.com.codecacto.kmplib.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import br.com.codecacto.kmplib.core.locale.RegionalFormat
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_got_it
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_camera_denied
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_camera_unavailable
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_list_or
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_title
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_too_large
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_too_large_limit
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_too_large_size_limit
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_too_small
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_unreadable
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_unsupported
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_unsupported_types
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_upload_failed
import br.com.codecacto.kmplib.generated.resources.kmplib_image_rejection_upload_failed_retry
import br.com.codecacto.kmplib.platform.FilePickFailure
import br.com.codecacto.kmplib.platform.FilePickResult
import br.com.codecacto.kmplib.sync.rest.DomainResult
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import kotlin.math.roundToLong

// =================================================================================================
// Imagem NÃO aceita — o motivo, a frase e onde ela aparece (2.387.0).
//
// Regra da fábrica (fundador, 30/nov/2026): todo campo de imagem (logo, capa, foto de perfil, anexo
// de imagem) AVISA quando a imagem não é aceita — grande demais (dizendo o limite), tipo não aceito,
// dimensão mínima, câmera negada, falha no envio — com a frase visível no próprio campo/folha. Nunca
// falhar calado. Caso: no FotuNex uma logo grande foi recusada e a tela não disse nada.
// =================================================================================================

/**
 * Por que uma imagem não foi aceita — o motivo **com os números** que a frase precisa ("o limite é
 * 10 MB", "o mínimo é 512 × 512 px").
 *
 * Os seletores da lib entregam este tipo em `onRejected` (aditivo; os enums antigos
 * [ImagePickerError]/[AttachmentPickerError] continuam chegando em `onError`). A frase pronta, no
 * idioma do aparelho: [imageRejectionMessage] / [rememberImageRejectionTexts]; o lugar dela na
 * tela: [ImageFieldMessage].
 */
sealed interface ImageRejection {
    /**
     * Grande demais.
     * @property sizeBytes o tamanho da imagem, quando se sabe.
     * @property maxBytes o limite, quando se sabe — a frase diz o limite sempre que ele existir.
     */
    data class TooLarge(val sizeBytes: Long? = null, val maxBytes: Long? = null) : ImageRejection

    /**
     * Tipo de arquivo não aceito.
     * @property mimeType o tipo que veio (pode ser `null`, o provedor nem sempre diz).
     * @property acceptedMimeTypes os aceitos — a frase lista os formatos ("JPG, PNG ou HEIC").
     */
    data class UnsupportedType(
        val mimeType: String? = null,
        val acceptedMimeTypes: List<String> = emptyList(),
    ) : ImageRejection

    /** Menor que a medida mínima do lugar (ex.: logo com no mínimo 512 × 512 px). */
    data class TooSmall(
        val widthPx: Int,
        val heightPx: Int,
        val minWidthPx: Int,
        val minHeightPx: Int,
    ) : ImageRejection

    /** O arquivo não é uma imagem legível (corrompido, formato que o aparelho não abre). */
    data object Unreadable : ImageRejection

    /** Câmera negada pela pessoa — ou `CAMERA` não declarada no manifest do app. */
    data object CameraPermissionDenied : ImageRejection

    /** A câmera não abriu (aparelho sem câmera, falha do sistema). */
    data object CameraUnavailable : ImageRejection

    /**
     * O ENVIO falhou depois da escolha (rede, servidor). [serverMessage] é a frase do servidor
     * quando ele mandou uma — ela vence a da lib.
     */
    data class UploadFailed(val serverMessage: String? = null) : ImageRejection
}

/** Teto padrão da imagem que SAI do seletor (10 MiB) — ver [ImageRules.maxFileBytes]. */
const val IMAGE_DEFAULT_MAX_FILE_BYTES: Long = 10L * 1024L * 1024L

/** Tipos aceitos por padrão: qualquer imagem que o aparelho saiba abrir (a saída é sempre JPEG). */
val IMAGE_DEFAULT_ACCEPTED_MIME_TYPES: List<String> = listOf("image/*")

/**
 * O que o campo de imagem aceita. **Os defaults já validam** — tamanho e tipo — sem o app passar
 * nada; dimensão mínima é do lugar (logo, capa) e começa desligada.
 *
 * - [maxFileBytes]: teto da imagem **entregue** (o JPEG reduzido que vai ser enviado). Com o
 *   `maxDimension` padrão (1024 px) uma foto fica em centenas de KB, então o default só pega o
 *   que de fato não cabe; ponha aqui o limite do SEU servidor, e a frase diz esse número.
 * - [acceptedMimeTypes]: tipos de ORIGEM aceitos (curinga de imagem, `image/png`…), conferidos onde a origem
 *   informa o tipo (o "Arquivo" do seletor de anexo). Câmera e galeria do sistema só oferecem
 *   imagem, e a saída é sempre JPEG — o servidor nunca recebe outro tipo.
 * - [minWidthPx]/[minHeightPx]: medida mínima, em px, da imagem entregue (0 = sem mínimo). A lib
 *   nunca amplia; a máxima é garantida reduzindo (`maxDimension` do seletor), não recusando.
 */
@Immutable
data class ImageRules(
    val maxFileBytes: Long = IMAGE_DEFAULT_MAX_FILE_BYTES,
    val acceptedMimeTypes: List<String> = IMAGE_DEFAULT_ACCEPTED_MIME_TYPES,
    val minWidthPx: Int = 0,
    val minHeightPx: Int = 0,
)

/**
 * Confere uma imagem já tratada contra [rules]. `null` = aceita. Pura e testada.
 *
 * O mínimo efetivo nunca passa de [maxDimension] (a lib reduz até ele; exigir mais seria recusar
 * toda foto). Ordem: medida mínima, depois tamanho — a frase que resolve primeiro.
 */
fun validatePickedImage(
    image: PickedImage,
    rules: ImageRules = ImageRules(),
    maxDimension: Int = PICKED_IMAGE_MAX_DIMENSION,
): ImageRejection? {
    val teto = coercePickedImageMaxDimension(maxDimension)
    val minW = rules.minWidthPx.coerceIn(0, teto)
    val minH = rules.minHeightPx.coerceIn(0, teto)
    if ((minW > 0 && image.widthPx < minW) || (minH > 0 && image.heightPx < minH)) {
        return ImageRejection.TooSmall(image.widthPx, image.heightPx, minW, minH)
    }
    val tamanho = image.bytes.size.toLong()
    if (rules.maxFileBytes > 0 && tamanho > rules.maxFileBytes) {
        return ImageRejection.TooLarge(tamanho, rules.maxFileBytes)
    }
    return null
}

/**
 * Um tipo MIME casa com a lista de aceitos? Aceita curinga (`image/` + `*`, e `*` + `/` + `*`) e ignora
 * caixa e parâmetros (`; charset=`). Tipo desconhecido (`null`, vazio, `application/octet-stream`)
 * **passa**: provedor que não informa o tipo não pode virar recusa falsa — o decodificador decide.
 */
fun mimeTypeAccepted(mimeType: String?, accepted: List<String>): Boolean {
    val aceitos = accepted.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    if (aceitos.isEmpty() || "*/*" in aceitos) return true
    val tipo = mimeType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
    if (tipo.isEmpty() || tipo == "application/octet-stream") return true
    return aceitos.any { aceito ->
        if (aceito.endsWith("/*")) tipo.startsWith(aceito.removeSuffix("*")) else tipo == aceito
    }
}

/** Motivo equivalente ao erro antigo do seletor de imagem. */
fun ImagePickerError.toImageRejection(): ImageRejection = when (this) {
    ImagePickerError.CAMERA_PERMISSION_DENIED -> ImageRejection.CameraPermissionDenied
    ImagePickerError.CAMERA_UNAVAILABLE -> ImageRejection.CameraUnavailable
    ImagePickerError.IMAGE_UNREADABLE -> ImageRejection.Unreadable
}

/**
 * O erro antigo que corresponde a um motivo — para quem só ouve `onError`. `null` = o motivo não
 * tem par no enum antigo (tamanho, tipo, medida, envio): aí a lib mostra a frase ela mesma.
 */
internal fun ImageRejection.toImagePickerErrorOrNull(): ImagePickerError? = when (this) {
    ImageRejection.CameraPermissionDenied -> ImagePickerError.CAMERA_PERMISSION_DENIED
    ImageRejection.CameraUnavailable -> ImagePickerError.CAMERA_UNAVAILABLE
    ImageRejection.Unreadable -> ImagePickerError.IMAGE_UNREADABLE
    else -> null
}

/** Motivo equivalente ao erro antigo do seletor de anexo. [maxBytes] = o teto que foi aplicado. */
fun AttachmentPickerError.toImageRejection(maxBytes: Long? = null): ImageRejection = when (this) {
    AttachmentPickerError.CAMERA_PERMISSION_DENIED -> ImageRejection.CameraPermissionDenied
    AttachmentPickerError.CAMERA_UNAVAILABLE -> ImageRejection.CameraUnavailable
    AttachmentPickerError.IMAGE_UNREADABLE -> ImageRejection.Unreadable
    AttachmentPickerError.FILE_TOO_LARGE -> ImageRejection.TooLarge(maxBytes = maxBytes)
    AttachmentPickerError.FILE_UNREADABLE -> ImageRejection.Unreadable
}

/** O erro antigo do seletor de anexo que corresponde a um motivo; `null` = sem par. */
internal fun ImageRejection.toAttachmentErrorOrNull(): AttachmentPickerError? = when (this) {
    ImageRejection.CameraPermissionDenied -> AttachmentPickerError.CAMERA_PERMISSION_DENIED
    ImageRejection.CameraUnavailable -> AttachmentPickerError.CAMERA_UNAVAILABLE
    ImageRejection.Unreadable -> AttachmentPickerError.IMAGE_UNREADABLE
    is ImageRejection.TooLarge -> AttachmentPickerError.FILE_TOO_LARGE
    // Compatível com o que já se entregava: "não é imagem" chegava como IMAGE_UNREADABLE.
    is ImageRejection.UnsupportedType -> AttachmentPickerError.IMAGE_UNREADABLE
    else -> null
}

/** Motivo de uma leitura de arquivo que não deu certo; `null` = deu certo ou a pessoa desistiu. */
fun FilePickResult.toImageRejection(): ImageRejection? = when (this) {
    is FilePickResult.Picked, FilePickResult.Cancelled -> null
    is FilePickResult.TooLarge -> ImageRejection.TooLarge(sizeBytes, maxBytes)
    is FilePickResult.Failed ->
        if (reason == FilePickFailure.OutOfMemory) ImageRejection.TooLarge() else ImageRejection.Unreadable
}

/**
 * O motivo de um ENVIO de imagem recusado, pelo status e pelo código do servidor — pura e testada.
 *
 * - 413, ou código com `TOO_LARGE` → [ImageRejection.TooLarge] (com [maxBytes] quando conhecido);
 * - 415, ou código com `TYPE` / `UNSUPPORTED` → [ImageRejection.UnsupportedType];
 * - o resto → [ImageRejection.UploadFailed] com a frase do servidor, se veio.
 */
fun imageUploadRejection(
    httpStatus: Int,
    serverCode: String? = null,
    serverMessage: String? = null,
    maxBytes: Long? = null,
    acceptedMimeTypes: List<String> = emptyList(),
): ImageRejection {
    val codigo = serverCode?.uppercase().orEmpty()
    return when {
        httpStatus == 413 || "TOO_LARGE" in codigo -> ImageRejection.TooLarge(maxBytes = maxBytes)
        httpStatus == 415 || "UNSUPPORTED" in codigo || codigo.endsWith("TYPE_INVALID") ->
            ImageRejection.UnsupportedType(acceptedMimeTypes = acceptedMimeTypes)
        else -> ImageRejection.UploadFailed(serverMessage?.takeIf { it.isNotBlank() })
    }
}

/**
 * O motivo de um envio que voltou [DomainResult.Error]: o limite vem de `details.maxBytes` (ou
 * `limitBytes`/`maxSizeBytes`) quando o servidor informa; senão de [fallbackMaxBytes].
 */
fun DomainResult.Error.toImageUploadRejection(
    fallbackMaxBytes: Long? = null,
    acceptedMimeTypes: List<String> = emptyList(),
): ImageRejection {
    val limite = listOf("maxBytes", "limitBytes", "maxSizeBytes")
        .firstNotNullOfOrNull { details[it]?.toLongOrNull() } ?: fallbackMaxBytes
    return imageUploadRejection(code, serverCode, serverMessage, limite, acceptedMimeTypes)
}

/**
 * Bytes para a frase: `1536` → "1,5 KB"; `10485760` → "10 MB" — base 1024, uma casa abaixo de 10,
 * separador decimal da região (via [formatNumber]).
 */
fun formatImageBytes(
    bytes: Long,
    formatNumber: (Double, Int) -> String = { v, casas -> RegionalFormat.formatNumber(v, 0, casas) },
): String {
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    val (valor, unidade) = when {
        bytes >= gb -> bytes / gb to "GB"
        bytes >= mb -> bytes / mb to "MB"
        bytes >= kb -> bytes / kb to "KB"
        else -> return "${bytes.coerceAtLeast(0)} B"
    }
    val casas = if (valor < 10.0 && (valor * 10).roundToLong() % 10L != 0L) 1 else 0
    return "${formatNumber(valor, casas)} $unidade"
}

/**
 * Os formatos aceitos em palavras: `image/jpeg, image/png` → `["JPG", "PNG"]`. Curinga de imagem ou
 * qualquer → lista vazia (a frase diz "escolha uma imagem"). Pura.
 */
fun imageFormatLabels(mimeTypes: List<String>): List<String> {
    val tipos = mimeTypes.map { it.trim().lowercase() }.filter { it.isNotEmpty() }
    if (tipos.any { it == "*/*" || it == "image/*" }) return emptyList()
    return tipos.map { tipo ->
        when (tipo) {
            "image/jpeg", "image/jpg", "image/pjpeg" -> "JPG"
            "image/svg+xml" -> "SVG"
            "application/pdf" -> "PDF"
            else -> tipo.substringAfter('/').substringBefore('+').uppercase()
        }
    }.distinct()
}

/** Junta "JPG, PNG ou HEIC" com o "ou" do idioma ([orTemplate] = "%1$s ou %2$s"). Pura. */
fun joinWithOr(items: List<String>, orTemplate: String): String = when (items.size) {
    0 -> ""
    1 -> items[0]
    else -> orTemplate
        .replace("%1\$s", items.dropLast(1).joinToString(", "))
        .replace("%2\$s", items.last())
}

/** As frases dos motivos. Default nos 4 idiomas da lib: [rememberImageRejectionTexts]. */
@Immutable
data class ImageRejectionTexts(
    val title: String,
    val dismiss: String,
    val tooLarge: (size: String?, limit: String?) -> String,
    val unsupported: (formats: String?) -> String,
    val tooSmall: (size: String, minimum: String) -> String,
    val unreadable: String,
    val cameraDenied: String,
    val cameraUnavailable: String,
    val uploadFailed: String,
    /** A frase da foto que falhou no envio quando dá para tocar nela e tentar de novo. */
    val uploadFailedRetry: String,
    val formatBytes: (Long) -> String = { formatImageBytes(it) },
    val joinFormats: (List<String>) -> String = { it.joinToString(", ") },
)

/** As frases no idioma da tela (pt-BR, en, es, pt-PT). */
@Composable
fun rememberImageRejectionTexts(): ImageRejectionTexts {
    val title = kmpStringResource(Res.string.kmplib_image_rejection_title)
    val dismiss = kmpStringResource(Res.string.kmplib_got_it)
    val grande = kmpStringResource(Res.string.kmplib_image_rejection_too_large)
    val grandeLimite = kmpStringResource(Res.string.kmplib_image_rejection_too_large_limit)
    val grandeTamanhoLimite = kmpStringResource(Res.string.kmplib_image_rejection_too_large_size_limit)
    val tipo = kmpStringResource(Res.string.kmplib_image_rejection_unsupported)
    val tipos = kmpStringResource(Res.string.kmplib_image_rejection_unsupported_types)
    val pequena = kmpStringResource(Res.string.kmplib_image_rejection_too_small)
    val ilegivel = kmpStringResource(Res.string.kmplib_image_rejection_unreadable)
    val camNegada = kmpStringResource(Res.string.kmplib_image_rejection_camera_denied)
    val camIndisp = kmpStringResource(Res.string.kmplib_image_rejection_camera_unavailable)
    val envio = kmpStringResource(Res.string.kmplib_image_rejection_upload_failed)
    val envioDeNovo = kmpStringResource(Res.string.kmplib_image_rejection_upload_failed_retry)
    val ou = kmpStringResource(Res.string.kmplib_image_rejection_list_or)
    return remember(title, dismiss, grande, grandeLimite, grandeTamanhoLimite, tipo, tipos, pequena, ilegivel, camNegada, camIndisp, envio, envioDeNovo, ou) {
        ImageRejectionTexts(
            title = title,
            dismiss = dismiss,
            tooLarge = { tamanho, limite ->
                when {
                    tamanho != null && limite != null -> fillTemplate(grandeTamanhoLimite, tamanho, limite)
                    limite != null -> fillTemplate(grandeLimite, limite)
                    else -> grande
                }
            },
            unsupported = { formatos -> if (formatos.isNullOrBlank()) tipo else fillTemplate(tipos, formatos) },
            tooSmall = { tamanho, minimo -> fillTemplate(pequena, tamanho, minimo) },
            unreadable = ilegivel,
            cameraDenied = camNegada,
            cameraUnavailable = camIndisp,
            uploadFailed = envio,
            uploadFailedRetry = envioDeNovo,
            joinFormats = { joinWithOr(it, ou) },
        )
    }
}

internal fun fillTemplate(template: String, vararg args: String): String =
    args.foldIndexed(template) { i, acc, valor -> acc.replace("%${i + 1}\$s", valor) }

/** "512 × 512 px" — a medida para a frase. */
internal fun formatImageSize(widthPx: Int, heightPx: Int): String = "$widthPx × $heightPx px"

/** A frase de um motivo. Pura sobre [texts] — testada com textos fixos. */
fun imageRejectionMessage(rejection: ImageRejection, texts: ImageRejectionTexts): String = when (rejection) {
    is ImageRejection.TooLarge -> texts.tooLarge(
        rejection.sizeBytes?.takeIf { it > 0 }?.let(texts.formatBytes),
        rejection.maxBytes?.takeIf { it > 0 }?.let(texts.formatBytes),
    )
    is ImageRejection.UnsupportedType -> texts.unsupported(
        imageFormatLabels(rejection.acceptedMimeTypes).takeIf { it.isNotEmpty() }?.let(texts.joinFormats),
    )
    is ImageRejection.TooSmall -> texts.tooSmall(
        formatImageSize(rejection.widthPx, rejection.heightPx),
        formatImageSize(rejection.minWidthPx, rejection.minHeightPx),
    )
    ImageRejection.Unreadable -> texts.unreadable
    ImageRejection.CameraPermissionDenied -> texts.cameraDenied
    ImageRejection.CameraUnavailable -> texts.cameraUnavailable
    is ImageRejection.UploadFailed -> rejection.serverMessage ?: texts.uploadFailed
}

/** A frase de um motivo, no idioma da tela. */
@Composable
fun imageRejectionMessage(rejection: ImageRejection): String =
    imageRejectionMessage(rejection, rememberImageRejectionTexts())

/** Ids estáveis para o Maestro. */
object ImageRejectionTestTags {
    /** A frase embaixo do campo ([ImageFieldMessage]). */
    const val MENSAGEM: String = "imagem-erro"

    /** O diálogo que a lib abre quando o app não trata o motivo. */
    const val DIALOGO: String = "imagem-recusada"
}

/**
 * **A frase embaixo do campo de imagem** — o lugar padrão do aviso (logo, capa, foto de perfil,
 * faixa de fotos). Nada quando [rejection] é `null`. Cor de erro do tema, ícone, região viva (o
 * leitor de tela anuncia sem a pessoa procurar), id `imagem-erro`.
 *
 * ```kotlin
 * val aviso = rememberImageFieldFeedback()
 * val logo = rememberAttachmentPicker(
 *     accept = AttachmentAccept.ImagesOnly,
 *     onPicked = { vm.enviarLogo(it.photos().first()) },
 *     onError = {},                                     // o onRejected já cobre
 *     onRejected = aviso::show,
 *     imageRules = ImageRules(maxFileBytes = 2L * 1024 * 1024, minWidthPx = 256, minHeightPx = 256),
 * )
 * AppButton("Trocar logo") { aviso.clear(); logo.launch() }
 * ImageFieldMessage(aviso.rejection ?: state.erroDoEnvio)   // envio: imageUploadRejection(…)
 * ```
 */
@Composable
fun ImageFieldMessage(
    rejection: ImageRejection?,
    modifier: Modifier = Modifier,
    texts: ImageRejectionTexts = rememberImageRejectionTexts(),
) {
    if (rejection == null) return
    ImageFieldMessage(text = imageRejectionMessage(rejection, texts), modifier = modifier)
}

/** A mesma linha de [ImageFieldMessage], com uma frase já pronta (ex.: a do servidor). */
@Composable
fun ImageFieldMessage(text: String?, modifier: Modifier = Modifier) {
    if (text.isNullOrBlank()) return
    val cor = MaterialTheme.colorScheme.error
    Row(
        modifier = modifier
            .padding(top = 4.dp)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .testTag(ImageRejectionTestTags.MENSAGEM),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Decorativo: a frase diz tudo.
        Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = cor, modifier = Modifier.size(16.dp))
        Text(text = text, style = MaterialTheme.typography.bodySmall, color = cor)
    }
}

/**
 * O aviso de um campo de imagem: guarda o último motivo para o campo desenhar com
 * [ImageFieldMessage]. Some ao escolher de novo ([clear]) ou quando dá certo.
 */
@Stable
class ImageFieldFeedbackState internal constructor() {
    /** O motivo à mostra; `null` = nada a dizer. */
    var rejection: ImageRejection? by mutableStateOf(null)
        private set

    fun show(rejection: ImageRejection) {
        this.rejection = rejection
    }

    fun clear() {
        rejection = null
    }
}

/** Cria e lembra um [ImageFieldFeedbackState]. */
@Composable
fun rememberImageFieldFeedback(): ImageFieldFeedbackState = remember { ImageFieldFeedbackState() }

/**
 * O diálogo da lib para o motivo que o app NÃO tratou — é o que impede o "falhar calado" quando o
 * seletor é chamado sem `onRejected`/`onError`. Id `imagem-recusada`.
 */
@Composable
internal fun ImageRejectionDialog(rejection: ImageRejection?, onDismiss: () -> Unit) {
    if (rejection == null) return
    val texts = rememberImageRejectionTexts()
    AppAlertDialog(
        show = true,
        onDismiss = onDismiss,
        title = texts.title,
        message = imageRejectionMessage(rejection, texts),
        modifier = Modifier.testTag(ImageRejectionTestTags.DIALOGO),
        confirmText = texts.dismiss,
        dismissText = null,
    )
}
