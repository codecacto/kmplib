package br.com.codecacto.kmplib.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue

/**
 * De onde a foto pode vir.
 *
 * Existe pelo mesmo motivo do [VideoPickerSource]: **publicar uma foto não é a mesma coisa que
 * registrar um momento**. Num produto em que a imagem é conteúdo — feed, anúncio, portfólio —, ela
 * quase sempre já está no rolo da câmera, e oferecer "Tirar foto" ali é oferecer um caminho que
 * ninguém usa e que ainda exige `android.permission.CAMERA` no manifesto do app.
 */
enum class ImagePickerSource {
    /** Só a galeria. Sem folha de escolha: o toque abre o seletor do sistema direto. */
    GALLERY_ONLY,

    /** Galeria **ou** câmera, com uma folha para escolher. É o comportamento histórico. */
    GALLERY_AND_CAMERA,
}

/** O disparo do seletor. Guarde-o e chame [launch] no `onClick`. */
expect class ImagePickerLauncher {
    fun launch()
}

/**
 * A foto escolhida: os bytes **e a medida deles**.
 *
 * ### Por que a medida vem junto (e por que a falta dela era um bug ao vivo)
 * Quem publica uma foto precisa gravar a proporção dela. Sem [widthPx]/[heightPx], o app manda a
 * imagem sem `mediaWidth`/`mediaHeight`, o feed cai no padrão (4:5 com corte central) e **a mesma
 * foto publicada pelo site aparece inteira, enquanto a publicada pelo aplicativo aparece cortada** —
 * porque o navegador lê a medida sozinho e o app não tinha como. Foi o que aconteceu no Cidade
 * Conectada (11/set/2026).
 *
 * ### A medida é a da imagem que SAI, não a do original
 * O seletor reduz a foto (JPEG, no máximo `maxDimension` px no maior lado — default
 * [PICKED_IMAGE_MAX_DIMENSION] — com qualidade `jpegQuality`, default [PICKED_IMAGE_JPEG_QUALITY])
 * — então devolver a medida do arquivo original erraria a proporção de outro jeito. [widthPx] e
 * [heightPx] descrevem exatamente os [bytes] que vêm nesta mesma instância.
 *
 * ### Orientação já aplicada
 * Foto de celular chega deitada no arquivo, com a orientação num campo EXIF à parte. Quem lê a
 * medida crua conclui que **todo retrato é paisagem**. A lib aplica a rotação antes de medir e
 * **grava os bytes já girados**, sem tag de orientação sobrando: a medida daqui é a mesma que
 * qualquer decodificador vai encontrar nos [bytes], inclusive o do backend e o do navegador.
 *
 * ### Sempre JPEG — inclusive a câmera do iPhone (que grava HEIC)
 * A câmera do iOS grava **HEIC** por padrão, e os servidores da fábrica recusam HEIC com `422
 * IMAGE_METADATA_NOT_REMOVABLE` (backlib ≥ 0.131.0 — a limpeza de metadados não sabe reescrever o
 * contêiner HEIF, e subir a foto com GPS dentro não é opção). **Nada disso chega até aqui:** os
 * três caminhos — galeria, câmera e seleção múltipla, nas duas plataformas — decodificam a imagem e
 * **recodificam em JPEG** (`UIImageJPEGRepresentation` no iOS, `Bitmap.compress(JPEG)` no Android).
 * O HEIC nunca sai do seletor, e não existe opção para desligar isso de propósito.
 *
 * Como efeito da recodificação, **o EXIF do original não viaja** (sem GPS, sem modelo do aparelho):
 * o JPEG sai só com os pixels, já na orientação certa.
 *
 * ⚠️ Isso vale para o seletor de IMAGEM. O `FilePicker` (`platform`) entrega o arquivo **como está**
 * — uma foto escolhida por ele pode ser HEIC e ser recusada. Para foto, use sempre este seletor.
 *
 * @param bytes o JPEG pronto para subir.
 * @param widthPx largura, em pixels, da imagem contida em [bytes].
 * @param heightPx altura, idem.
 * ### A data em que a foto foi tirada (2.383.0) — [takenAt]
 * O EXIF não viaja nos [bytes], mas a **data da captura** é lida da fonte ANTES da recodificação e
 * vem aqui, à parte: Android pelo `ExifInterface` do arquivo original (`DateTimeOriginal` +
 * `OffsetTimeOriginal`, depois `DateTimeDigitized`, depois `DateTime`); iOS pelo ImageIO
 * (`CGImageSourceCopyPropertiesAtIndex`, mesmos campos) e, na galeria, pelo `PHAsset.creationDate`
 * quando a foto não tem `DateTimeOriginal` e o app JÁ tem acesso de leitura à fototeca (a lib não pede
 * essa permissão); câmera aberta pelo app: o instante da captura. `null` = a fonte não tinha data
 * (print de tela, imagem baixada, arquivo sem EXIF) — peça a data à pessoa só nesse caso.
 *
 * @param mimeType sempre `image/jpeg` — o seletor recodifica o que escolhem (ver acima).
 * @param takenAt quando a foto foi tirada, se a fonte informou (ver acima).
 */
data class PickedImage(
    val bytes: ByteArray,
    val widthPx: Int,
    val heightPx: Int,
    val mimeType: String = "image/jpeg",
    val takenAt: PhotoTakenAt? = null,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PickedImage) return false
        if (!bytes.contentEquals(other.bytes)) return false
        if (widthPx != other.widthPx) return false
        if (heightPx != other.heightPx) return false
        if (mimeType != other.mimeType) return false
        if (takenAt != other.takenAt) return false
        return true
    }

    override fun hashCode(): Int {
        var result = bytes.contentHashCode()
        result = 31 * result + widthPx
        result = 31 * result + heightPx
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + (takenAt?.hashCode() ?: 0)
        return result
    }
}

/**
 * O maior lado que a foto pode ter depois de reduzida **quando o app não diz outro número**
 * (parâmetro `maxDimension` do seletor, 2.278.0). Mora aqui, e não em cada plataforma, porque é ele
 * que amarra a promessa do [PickedImage]: a medida devolvida é a da imagem reduzida.
 *
 * 1024 px serve avatar, capa e foto de feed. Foto que vai ser **examinada** depois (avaliação
 * física, laudo, vistoria) pede mais — passe `maxDimension` até [PICKED_IMAGE_MAX_DIMENSION_LIMIT].
 */
const val PICKED_IMAGE_MAX_DIMENSION: Int = 1024

/**
 * O teto do teto (2.278.0): `maxDimension` acima disto é preso aqui. 4096 px no maior lado já é
 * uma foto de 12 MP inteira; passar disso só aumenta upload e memória sem ninguém enxergar a
 * diferença numa tela de celular — e uma foto de 48 MP decodificada inteira são ~190 MB de RAM.
 */
const val PICKED_IMAGE_MAX_DIMENSION_LIMIT: Int = 4096

/**
 * O menor `maxDimension` aceito (2.278.0). Abaixo disso a foto deixa de ser foto (vira ícone), e
 * um zero ou negativo vindo de configuração quebraria o encoder — então é preso aqui, com aviso no
 * log, em vez de derrubar o app.
 */
const val PICKED_IMAGE_MIN_DIMENSION: Int = 64

/**
 * A qualidade JPEG (1..100) quando o app não diz outra (parâmetro `jpegQuality`, 2.278.0). 85 é o
 * ponto em que o artefato de compressão some a olho nu e o arquivo ainda fica pequeno.
 */
const val PICKED_IMAGE_JPEG_QUALITY: Int = 85

/**
 * Prende `maxDimension` em [PICKED_IMAGE_MIN_DIMENSION]..[PICKED_IMAGE_MAX_DIMENSION_LIMIT].
 *
 * Prender (e não lançar) é de propósito: o valor costuma vir de configuração, e um número fora da
 * faixa não pode virar um seletor que fecha o app no toque. O log da plataforma nomeia o ajuste.
 */
internal fun coercePickedImageMaxDimension(maxDimension: Int): Int =
    maxDimension.coerceIn(PICKED_IMAGE_MIN_DIMENSION, PICKED_IMAGE_MAX_DIMENSION_LIMIT)

/** Prende `jpegQuality` em 1..100, pelo mesmo motivo de [coercePickedImageMaxDimension]. */
internal fun coercePickedImageJpegQuality(jpegQuality: Int): Int = jpegQuality.coerceIn(1, 100)

/**
 * Quantos pixels a decodificação aceita alocar de uma vez (≈ 64 MB em ARGB_8888) — o orçamento que
 * impede uma foto de 48 MP de ser decodificada inteira só para virar 4096 px depois.
 */
internal const val PICKED_IMAGE_DECODE_PIXEL_BUDGET: Long = 4096L * 4096L

/**
 * O `inSampleSize` (potência de 2) para decodificar uma imagem de [widthPx]×[heightPx] já perto de
 * [maxDimension] — a técnica oficial do Android ("Loading large bitmaps efficiently"), escrita aqui
 * em código comum para ser testada.
 *
 * Duas regras, nesta ordem:
 * 1. a maior potência de 2 que ainda deixa o maior lado **≥ [maxDimension]** — a redução exata
 *    para o teto vem depois, sem perder nitidez;
 * 2. se mesmo assim a imagem amostrada passar de [pixelBudget] pixels, dobra até caber. É por isso
 *    que uma foto de 48 MP (8000×6000) com teto 4096 sai com 4000 px: **`maxDimension` é teto, não
 *    alvo**, e decodificá-la inteira custaria ~190 MB de memória.
 */
internal fun decodeSampleSize(
    widthPx: Int,
    heightPx: Int,
    maxDimension: Int,
    pixelBudget: Long = PICKED_IMAGE_DECODE_PIXEL_BUDGET,
): Int {
    if (widthPx <= 0 || heightPx <= 0 || maxDimension <= 0) return 1
    val maior = maxOf(widthPx, heightPx)
    var amostra = 1
    while (maior / (amostra * 2) >= maxDimension) amostra *= 2
    while ((widthPx / amostra).toLong() * (heightPx / amostra).toLong() > pixelBudget) amostra *= 2
    return amostra
}

/**
 * A medida que a foto **vai ter** depois da redução — a conta que Android e iOS fazem, escrita uma
 * vez só para as duas darem o mesmo resultado.
 *
 * Reduz proporcionalmente até o maior lado caber em [maxDimension] e **nunca amplia**: imagem menor
 * que o teto sai como está. Medida inválida (zero ou negativa) volta intacta — não há o que reduzir,
 * e inventar um valor aqui esconderia o problema do decodificador.
 */
internal fun scaledImageSize(
    widthPx: Int,
    heightPx: Int,
    maxDimension: Int = PICKED_IMAGE_MAX_DIMENSION,
): Pair<Int, Int> {
    if (widthPx <= 0 || heightPx <= 0 || maxDimension <= 0) return widthPx to heightPx
    if (widthPx <= maxDimension && heightPx <= maxDimension) return widthPx to heightPx

    val ratio = minOf(
        maxDimension.toDouble() / widthPx.toDouble(),
        maxDimension.toDouble() / heightPx.toDouble(),
    )
    // `coerceAtLeast(1)`: o truncamento pode zerar o lado curto de uma imagem muito alongada
    // (panorama de 8000x300 vira 1024x38 — mas 8000x7 viraria 1024x0, que nenhum encoder aceita).
    val novaLargura = (widthPx * ratio).toInt().coerceAtLeast(1)
    val novaAltura = (heightPx * ratio).toInt().coerceAtLeast(1)
    return novaLargura to novaAltura
}

/**
 * Por que a foto NAO veio — o que o app precisa dizer na tela.
 *
 * Sem isto, cada motivo terminava num `printStackTrace()` ou num `if (granted)` sem `else`: o toque
 * em "Tirar foto" nao produzia efeito NENHUM, e a leitura de quem usa e "o botao esta quebrado".
 * Foi o que aconteceu no NeuroCoreX (21/ago/2026), onde o app nao declarava `CAMERA` no manifest —
 * permissao nao declarada e negada pelo sistema na hora, sem nem mostrar o dialogo.
 */
enum class ImagePickerError {
    /**
     * A pessoa negou a camera — ou o app **nao declarou** `android.permission.CAMERA` no manifest,
     * caso em que o sistema nega sem perguntar. Os dois chegam aqui iguais, de proposito: para quem
     * esta na tela a diferenca nao existe, e para quem desenvolve o log da lib nomeia o caso.
     */
    CAMERA_PERMISSION_DENIED,

    /** A camera nao abriu (sem app de camera, `FileProvider` ausente, falha do sistema). */
    CAMERA_UNAVAILABLE,

    /** A imagem escolhida nao pode ser lida ou decodificada. */
    IMAGE_UNREADABLE,
}

/**
 * Cria e lembra um seletor de foto que devolve os bytes **e a medida** ([PickedImage]).
 *
 * > **Escolher foto/anexo numa TELA? O padrão é o [rememberAttachmentPicker] (2.332.0).** Regra da
 * > fábrica (fundador, 27/out/2026): todo lugar que aceita foto abre a MESMA folha — Tirar foto ·
 * > Galeria · Arquivo — e o que não aceita foto abre o seletor de arquivos direto. Este seletor
 * > continua valendo (e é o motor da folha), mas sozinho ele não oferece "Arquivo".
 *
 * ```kotlin
 * val seletor = rememberImagePickerLauncher(
 *     source = ImagePickerSource.GALLERY_ONLY,   // publicar foto: sem câmera
 *     onImagePicked = { foto ->
 *         publicar(foto.bytes, largura = foto.widthPx, altura = foto.heightPx)
 *     },
 *     onError = { motivo -> avisar(motivo) },    // NUNCA silêncio
 * )
 *
 * AppButton("Adicionar foto") { seletor.launch() }
 * ```
 *
 * ## Tamanho e qualidade (2.278.0)
 *
 * [maxDimension] é o **teto** do maior lado, em pixels (default [PICKED_IMAGE_MAX_DIMENSION] =
 * 1024; preso em [PICKED_IMAGE_MIN_DIMENSION]..[PICKED_IMAGE_MAX_DIMENSION_LIMIT]); a foto nunca é
 * ampliada. [jpegQuality] é a qualidade do JPEG (1..100, default [PICKED_IMAGE_JPEG_QUALITY]).
 * Foto que alguém vai examinar depois (avaliação física, vistoria) pede algo como
 * `maxDimension = 2048, jpegQuality = 90`. Nada muda no resto do contrato: continua JPEG, em pé,
 * sem EXIF/GPS, e HEIC continua virando JPEG.
 *
 * ⚠️ Em foto muito grande o resultado pode sair **abaixo** do teto: a decodificação reduz em
 * potência de 2 para caber em memória (uma de 48 MP com teto 4096 sai com 4000 px). Use sempre
 * [PickedImage.widthPx]/[PickedImage.heightPx], nunca o valor que pediu.
 *
 * ## Requisito de manifest (Android)
 *
 * [ImagePickerSource.GALLERY_AND_CAMERA] exige
 * `<uses-permission android:name="android.permission.CAMERA" />` no manifest do **APP**. O
 * `FileProvider` (authority `${applicationId}.fileprovider`) já vem do `kmplib-platform` — **não
 * redeclarar**, dois `FILE_PROVIDER_PATHS` na mesma authority param o merge. Com
 * [ImagePickerSource.GALLERY_ONLY] não é preciso nada.
 *
 * ## Imagem não aceita — nunca calado (2.387.0)
 * [rules] confere a foto entregue (default: até [IMAGE_DEFAULT_MAX_FILE_BYTES]; medida mínima só
 * se o lugar pedir — ver [ImageRules]). Cada recusa vai para **um** lugar:
 * [onRejected] (o motivo com os números — ponha em [ImageFieldMessage] embaixo do campo) →
 * senão [onError] (só os motivos que têm par em [ImagePickerError]) → senão **a lib mostra a frase
 * num diálogo** (id `imagem-recusada`). Antes, sem `onError`, a recusa era silêncio.
 * ```kotlin
 * val aviso = rememberImageFieldFeedback()
 * val capa = rememberImagePickerLauncher(
 *     source = ImagePickerSource.GALLERY_ONLY,
 *     onImagePicked = { aviso.clear(); vm.enviarCapa(it) },
 *     rules = ImageRules(minWidthPx = 800, minHeightPx = 400),
 *     onRejected = aviso::show,
 * )
 * ImageFieldMessage(aviso.rejection)
 * ```
 */
@Composable
fun rememberImagePickerLauncher(
    source: ImagePickerSource = ImagePickerSource.GALLERY_AND_CAMERA,
    onImagePicked: (PickedImage) -> Unit,
    onError: ((ImagePickerError) -> Unit)? = null,
    maxDimension: Int = PICKED_IMAGE_MAX_DIMENSION,
    jpegQuality: Int = PICKED_IMAGE_JPEG_QUALITY,
    rules: ImageRules = ImageRules(),
    onRejected: ((ImageRejection) -> Unit)? = null,
): ImagePickerLauncher {
    val entregar by rememberUpdatedState(onImagePicked)
    val recusa = rememberImageRejectionRouter(onRejected, onError?.let { erro -> { r: ImageRejection -> r.toImagePickerErrorOrNull()?.let(erro) } })
    val regras by rememberUpdatedState(rules)
    val teto by rememberUpdatedState(maxDimension)
    val aoEscolher: (PickedImage) -> Unit = remember {
        { foto -> validatePickedImage(foto, regras, teto)?.let(recusa::reject) ?: entregar(foto) }
    }
    val aoFalhar: (ImagePickerError) -> Unit = remember { { erro -> recusa.reject(erro.toImageRejection()) } }
    return rememberPlatformImagePickerLauncher(source, remember { { aoEscolher } }, aoFalhar, maxDimension, jpegQuality)
}

/**
 * @param deliveryFor chamado ANTES de a foto ser decodificada (Android: quando o sistema a devolve; iOS e
 *   desktop: ao abrir) e devolve quem a recebe (2.403.0). A decodificação roda fora da main, e nesse
 *   meio-tempo a pessoa pode abrir o seletor para outro registro: o destino não pode ser lido no fim.
 */
@Composable
internal expect fun rememberPlatformImagePickerLauncher(
    source: ImagePickerSource,
    deliveryFor: () -> ((PickedImage) -> Unit),
    onError: (ImagePickerError) -> Unit,
    maxDimension: Int,
    jpegQuality: Int,
): ImagePickerLauncher

/**
 * Para onde vai um motivo de recusa (2.387.0) — a regra do "nunca calado", num lugar só:
 * 1. [onRejected] dado → ele recebe tudo;
 * 2. senão, o ouvinte antigo ([legacy]) recebe o que tem par no enum dele;
 * 3. o que sobrou (sem ouvinte, ou motivo sem par) → o diálogo da lib ([ImageRejectionDialog]).
 */
@Stable
internal class ImageRejectionRouter internal constructor() {
    internal var onRejected: ((ImageRejection) -> Unit)? = null
    /** Devolve `true` se entregou ao ouvinte antigo. */
    internal var legacy: ((ImageRejection) -> Boolean)? = null
    internal var pending: ImageRejection? by mutableStateOf(null)

    fun reject(rejection: ImageRejection) {
        onRejected?.let { it(rejection); return }
        if (legacy?.invoke(rejection) == true) return
        pending = rejection
    }
}

/** Cria o roteador e desenha o diálogo da lib quando há motivo sem dono. */
@Composable
internal fun rememberImageRejectionRouter(
    onRejected: ((ImageRejection) -> Unit)?,
    legacy: ((ImageRejection) -> Any?)?,
): ImageRejectionRouter {
    val router = remember { ImageRejectionRouter() }
    router.onRejected = onRejected
    router.legacy = legacy?.let { ouvir -> { r: ImageRejection -> ouvir(r) != null } }
    ImageRejectionDialog(router.pending) { router.pending = null }
    return router
}

// =================================================================================================
// Legado — a API que devolve só os bytes. Continua funcionando; não use em código novo.
//
// A assinatura nova começa por `source`, e é isto que mantém as chamadas antigas compilando mesmo
// sem nomear os argumentos: uma lambda posicional não casa com `ImagePickerSource`, então a
// resolução de sobrecarga nunca fica ambígua.
// =================================================================================================

/**
 * Seletor de foto que devolve **só os bytes**.
 *
 * @deprecated Sem a medida, quem publica não tem como gravar a proporção da imagem, e o feed cai no
 *   corte central — a mesma foto sai inteira pelo site e cortada pelo app. Use a sobrecarga com
 *   [PickedImage], que traz `widthPx`/`heightPx` da imagem já reduzida e já girada.
 */
@Deprecated(
    "Devolve os bytes sem a medida, e sem ela o app publica a foto sem proporção (o feed corta). " +
        "Use rememberImagePickerLauncher(source = …, onImagePicked = …, onError = …).",
    ReplaceWith("rememberImagePickerLauncher(onImagePicked = { }, onError = { })"),
)
@Composable
fun rememberImagePickerLauncher(
    onImageSelected: (ByteArray) -> Unit,
    onError: (ImagePickerError) -> Unit,
): ImagePickerLauncher = rememberImagePickerLauncher(
    source = ImagePickerSource.GALLERY_AND_CAMERA,
    onImagePicked = { foto -> onImageSelected(foto.bytes) },
    onError = onError,
)

/**
 * Sobrecarga sem tratamento de erro. **Prefira a de [PickedImage]**: aqui, câmera negada e imagem
 * ilegível são silêncio na tela — e a foto vai sem medida.
 */
@Deprecated(
    "Sem medida e sem tratamento de erro: câmera negada vira silêncio na tela. " +
        "Use rememberImagePickerLauncher(source = …, onImagePicked = …, onError = …).",
    ReplaceWith("rememberImagePickerLauncher(onImagePicked = { }, onError = { })"),
)
@Composable
fun rememberImagePickerLauncher(
    onImageSelected: (ByteArray) -> Unit,
): ImagePickerLauncher = rememberImagePickerLauncher(
    source = ImagePickerSource.GALLERY_AND_CAMERA,
    onImagePicked = { foto -> onImageSelected(foto.bytes) },
    // Sem ouvinte: a lib mostra o motivo (2.387.0) — antes era silêncio.
    onError = null,
)

// =================================================================================================
// Seletor MÚLTIPLO — escolher várias fotos numa passada só.
// =================================================================================================

/**
 * Quantas fotos o seletor múltiplo aceita de uma vez quando o app não diz outro número.
 *
 * Vinte é o que cabe numa sessão de anúncio sem virar espera: o gargalo não é escolher, é o upload
 * de cada uma. Quem precisar de mais chama o seletor de novo — não há teto acumulado.
 */
const val MULTI_IMAGE_PICKER_DEFAULT_LIMIT: Int = 20

/** O disparo do seletor múltiplo. Guarde-o e chame [launch] no `onClick`. */
expect class MultiImagePickerLauncher {
    fun launch()
}

/**
 * Seletor de **várias** fotos da galeria, numa passada só.
 *
 * ```kotlin
 * val seletor = rememberMultiImagePickerLauncher(
 *     selectionLimit = 20,
 *     onImagesPicked = { fotos -> fotos.forEach(::enviar) },
 *     onError = { motivo -> avisar(motivo) },
 * )
 *
 * PhotoStrip(fotos = state.fotos, onAdd = { seletor.launch() }, …)
 * ```
 *
 * ## Por que existe, e por que NÃO tem câmera
 * Quem monta um anúncio de carro ou de imóvel já fotografou tudo antes de abrir o app: obrigá-lo a
 * entrar na galeria, escolher uma, esperar, e repetir oito vezes é o atrito que fazia o anúncio
 * nascer com duas fotos. E câmera não entra aqui de propósito — ela produz **uma** foto por vez, e
 * oferecer "tirar foto" num seletor múltiplo prometeria algo que o sistema não faz. Para o caminho
 * de uma foto só (avatar, capa, documento) continue em [rememberImagePickerLauncher].
 *
 * ## A ordem da escolha é a ordem entregue
 * A lista chega na ordem em que o sistema devolveu, e o índice 0 é o primeiro item — é o que permite
 * ao app tratar "a primeira é a capa" sem reordenar nada.
 *
 * ## Uma foto ilegível não derruba as outras
 * Cada item é decodificado por conta própria. O que falhar é descartado e reportado em [onError]
 * **uma vez**; o que deu certo é entregue em [onImagesPicked]. Uma imagem corrompida no meio da
 * seleção não pode custar as outras dezenove.
 *
 * ## Desistir não é erro
 * Fechar a galeria sem escolher nada **não** chama [onImagesPicked] nem [onError] — é exatamente o
 * mesmo contrato do seletor de uma foto.
 *
 * @param selectionLimit teto de itens por abertura; é preso à faixa aceita pelo sistema.
 * @param onImagesPicked as fotos já reduzidas, giradas e medidas (ver [PickedImage]). Nunca vazia.
 * @param onError por que ao menos uma foto não veio — NUNCA silêncio na tela.
 * @param maxDimension teto do maior lado (2.278.0) — mesmas regras do [rememberImagePickerLauncher].
 * @param jpegQuality qualidade do JPEG, 1..100 (2.278.0).
 * @param rules (2.387.0) o que cada foto precisa cumprir — a recusada sai da lista, as outras vão.
 * @param onRejected (2.387.0) o motivo da primeira recusada; sem ele e sem [onError], a lib mostra
 *   a frase num diálogo — mesma regra do [rememberImagePickerLauncher].
 */
@Composable
fun rememberMultiImagePickerLauncher(
    selectionLimit: Int = MULTI_IMAGE_PICKER_DEFAULT_LIMIT,
    onImagesPicked: (List<PickedImage>) -> Unit,
    onError: ((ImagePickerError) -> Unit)? = null,
    maxDimension: Int = PICKED_IMAGE_MAX_DIMENSION,
    jpegQuality: Int = PICKED_IMAGE_JPEG_QUALITY,
    rules: ImageRules = ImageRules(),
    onRejected: ((ImageRejection) -> Unit)? = null,
): MultiImagePickerLauncher {
    val entregar by rememberUpdatedState(onImagesPicked)
    val recusa = rememberImageRejectionRouter(onRejected, onError?.let { erro -> { r: ImageRejection -> r.toImagePickerErrorOrNull()?.let(erro) } })
    val regras by rememberUpdatedState(rules)
    val teto by rememberUpdatedState(maxDimension)
    val aoEscolher: (List<PickedImage>) -> Unit = remember {
        { fotos ->
            // Uma recusada não derruba as outras: entrega as aceitas e avisa UMA vez (a primeira).
            val motivos = fotos.map { validatePickedImage(it, regras, teto) }
            val aceitas = fotos.filterIndexed { i, _ -> motivos[i] == null }
            if (aceitas.isNotEmpty()) entregar(aceitas)
            motivos.firstOrNull { it != null }?.let(recusa::reject)
        }
    }
    val aoFalhar: (ImagePickerError) -> Unit = remember { { erro -> recusa.reject(erro.toImageRejection()) } }
    return rememberPlatformMultiImagePickerLauncher(selectionLimit, remember { { aoEscolher } }, aoFalhar, maxDimension, jpegQuality)
}

/** @param deliveryFor ver [rememberPlatformImagePickerLauncher]. */
@Composable
internal expect fun rememberPlatformMultiImagePickerLauncher(
    selectionLimit: Int,
    deliveryFor: () -> ((List<PickedImage>) -> Unit),
    onError: (ImagePickerError) -> Unit,
    maxDimension: Int,
    jpegQuality: Int,
): MultiImagePickerLauncher
