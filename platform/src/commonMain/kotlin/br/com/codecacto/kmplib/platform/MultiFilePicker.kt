package br.com.codecacto.kmplib.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import br.com.codecacto.kmplib.sync.rest.StreamingMultipartPart

/**
 * Um arquivo escolhido no seletor de **vários** arquivos ([rememberMultiFilePicker], 2.311.0).
 *
 * É uma **referência**, não os bytes: a lista chega com nome, tipo e tamanho, e o conteúdo só é lido
 * quando o app chama [read] — um por vez, de preferência logo antes de enviar. Ler os 30 arquivos de
 * uma seleção para a memória de uma vez (o que um `List<FileData>` obrigaria) é `OutOfMemoryError`
 * garantido num aparelho de entrada, e `OutOfMemoryError` não é `Exception`: o `try/catch` da tela não
 * pega.
 *
 * A referência vale **enquanto o app está aberto** (Android: a permissão temporária do
 * `ACTION_OPEN_DOCUMENT`; iOS: a URL com escopo de segurança do seletor). Não a guarde para ler
 * depois de o processo morrer — para isso, leia e grave numa fila durável.
 *
 * O construtor é público para o app montar um dublê em teste de ViewModel.
 *
 * @property name nome de exibição do arquivo (pode conter dado pessoal — ver [toString]).
 * @property mimeType tipo informado pelo sistema; `application/octet-stream` quando ele não sabe.
 * @property sizeBytes tamanho informado pelo provedor; `-1` quando ele não informa (a leitura com teto
 *   decide nesse caso).
 */
class PickedFile internal constructor(
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    private val reader: suspend (maxBytes: Long) -> FilePickResult,
    private val stream: PickedFileStream?,
) {
    /** Construtor do dublê de teste: sem leitura em fluxo ([toMultipartPart] devolve `null`). */
    constructor(
        name: String,
        mimeType: String,
        sizeBytes: Long,
        reader: suspend (maxBytes: Long) -> FilePickResult,
    ) : this(name, mimeType, sizeBytes, reader, null)

    /** Extensão do nome, sem o ponto (`""` quando não há). */
    val extension: String get() = name.substringAfterLast('.', "")

    /**
     * `true` quando o tamanho **conhecido** passa de [maxBytes] — dá para recusar antes de ler.
     * Tamanho desconhecido (`-1`) responde `false`: quem decide é o [read], que lê com teto.
     */
    fun exceeds(maxBytes: Long): Boolean = exceedsFilePickLimit(sizeBytes, resolveMaxFileBytes(maxBytes))

    /**
     * Lê o conteúdo, **com teto**, fora da thread principal.
     *
     * Devolve [FilePickResult.Picked], [FilePickResult.TooLarge] ou [FilePickResult.Failed] — nunca
     * [FilePickResult.Cancelled] (a desistência já aconteceu no seletor). Nunca lança, salvo
     * cancelamento da corrotina. `maxBytes <= 0` cai em [DEFAULT_MAX_FILE_BYTES].
     */
    suspend fun read(maxBytes: Long = DEFAULT_MAX_FILE_BYTES): FilePickResult =
        reader(resolveMaxFileBytes(maxBytes))

    /** `true` quando o arquivo pode subir em fluxo por [toMultipartPart] (todo arquivo vindo do seletor). */
    val canStream: Boolean get() = stream != null

    /**
     * Parte multipart **em fluxo** (2.356.0) para [br.com.codecacto.kmplib.sync.rest.DomainApiClient.postMultipartStreaming]:
     * o arquivo é lido em pedaços enquanto sobe, sem passar inteiro pela memória — o caminho para vídeo e
     * PDF grande. Confira o tamanho antes ([exceeds]); o servidor continua sendo quem recusa.
     *
     * - **Android:** lê a URI do seletor pelo `ContentResolver` (a permissão vale enquanto o app está aberto).
     * - **iOS:** abre o escopo de segurança da URL e lê de forma coordenada (`NSFileCoordinator` — arquivo do
     *   iCloud ainda não baixado é baixado ao abrir); o escopo fecha junto com a fonte.
     *
     * Devolve `null` só no [PickedFile] montado à mão (dublê de teste), que não tem arquivo por trás.
     *
     * @param fileName nome no `Content-Disposition`; default = o nome do arquivo escolhido.
     */
    fun toMultipartPart(fieldName: String = "file", fileName: String = name): StreamingMultipartPart? {
        val s = stream ?: return null
        return s.toPart(fieldName, fileName, mimeType)
    }

    /** Sem o nome: "cnh-joao-silva.pdf" é dado pessoal e não pode ir para log/GlitchTip. */
    override fun toString(): String = "PickedFile(mimeType=$mimeType, sizeBytes=$sizeBytes)"
}

/**
 * Como o arquivo escolhido vira parte em fluxo (interno à lib): cada plataforma sabe abrir a sua
 * referência (URI do `ContentResolver`, URL com escopo de segurança, caminho do desktop).
 */
internal fun interface PickedFileStream {
    fun toPart(fieldName: String, fileName: String, mimeType: String): StreamingMultipartPart
}

/**
 * Seletor de arquivos do sistema com **múltipla escolha** (2.311.0) — qualquer tipo por default.
 *
 * - **Android:** `ActivityResultContracts.OpenMultipleDocuments` (o seletor de documentos do sistema,
 *   o mesmo do [rememberFilePicker], com seleção múltipla). Nome, tipo e tamanho são lidos do
 *   provedor fora da thread principal.
 * - **iOS:** `UIDocumentPickerViewController(forOpeningContentTypes:)` com
 *   `allowsMultipleSelection = true`, apresentado do controlador no topo da janela; a leitura usa o
 *   escopo de segurança e `NSFileCoordinator` (arquivo do iCloud ainda não baixado é baixado na
 *   leitura, como a Apple recomenda).
 *
 * ```kotlin
 * val escolher = rememberMultiFilePicker { arquivos ->
 *     if (arquivos.isNotEmpty()) vm.dispatch(Action.Enviar(arquivos)) // vazio = desistiu: silêncio
 * }
 * // no ViewModel, um por vez:
 * when (val r = arquivo.read(maxBytes = 20L * 1024 * 1024)) {
 *     is FilePickResult.Picked -> api.enviar(r.file)
 *     is FilePickResult.TooLarge -> avisar(arquivo.name)
 *     is FilePickResult.Failed -> avisar(arquivo.name)
 *     FilePickResult.Cancelled -> Unit
 * }
 * ```
 *
 * ## Escolher anexo em TELA? O padrão é o `rememberAttachmentPicker` (`kmplib-ui`, 2.332.0)
 * Regra da fábrica (fundador, 27/out/2026): todo lugar do app em que o usuário escolhe um anexo abre
 * do MESMO jeito — aceita foto → folha "Tirar foto · Galeria · Arquivo"; não aceita foto → este
 * seletor direto. O `rememberAttachmentPicker` aplica a regra e usa este seletor por baixo; chame
 * este aqui direto só para escolha que não é anexo de tela (importar backup, por exemplo).
 *
 * @param mimeTypes filtro de tipos. Android: MIME, como o sistema entende. iOS (desde 2.332.0): cada
 *   MIME vira o `UTType` correspondente (`image/` + `*` → `UTTypeImage`, `application/pdf` →
 *   `UTTypePDF`, …); tipo que o sistema não conhece é ignorado, e se nada sobrar abre qualquer item.
 *   Vazio ou `*` + `/` + `*` = qualquer arquivo.
 * @param allowMultiple `true` (default) = vários de uma vez; `false` (2.332.0) = um só — a lista
 *   chega com no máximo um item (Android `OpenDocument`, iOS `allowsMultipleSelection = false`).
 * @param onResult a lista na ordem escolhida. **Lista vazia = o usuário fechou o seletor** — não é
 *   erro, não mostre mensagem.
 * @return a função que abre o seletor.
 */
@OptIn(KmpLibPlatformInternalApi::class)
@Composable
fun rememberMultiFilePicker(
    mimeTypes: List<String> = listOf("*/*"),
    allowMultiple: Boolean = true,
    onResult: (List<PickedFile>) -> Unit,
): () -> Unit {
    val entregar by rememberUpdatedState(onResult)
    return rememberMultiFilePickerDelivering(mimeTypes, allowMultiple) { { arquivos -> entregar(arquivos) } }
}

/**
 * O [rememberMultiFilePicker] com o destino decidido **no instante em que o seletor devolve** (2.403.0).
 *
 * No Android, nome e tamanho são consultados depois disso, fora da thread principal; nesse meio-tempo a
 * pessoa pode abrir o seletor para outro registro. Quem precisa saber de qual abertura veio o resultado
 * lê isso em [deliveryFor] e devolve quem recebe a lista.
 */
@KmpLibPlatformInternalApi
@Composable
expect fun rememberMultiFilePickerDelivering(
    mimeTypes: List<String>,
    allowMultiple: Boolean,
    deliveryFor: () -> ((List<PickedFile>) -> Unit),
): () -> Unit
