package br.com.codecacto.kmplib.platform

/**
 * Handler para compartilhamento de conteúdo.
 *
 * Uso:
 * ```kotlin
 * val shareHandler = getShareHandler()
 *
 * // Compartilhar texto
 * shareHandler.shareText("Texto para compartilhar", "Título")
 *
 * // Compartilhar imagem
 * shareHandler.shareImage(imageBytes, "imagem.png", "Título")
 *
 * // Compartilhar arquivo
 * shareHandler.shareFile(fileBytes, "documento.pdf", "application/pdf", "Título")
 * ```
 *
 * **Contrato de erro (desde 2.31.0):** se o compartilhamento falhar (ex.: no
 * Android o FileProvider não conseguir resolver a URI, ou nenhum app puder abrir
 * o chooser), a exceção é **propagada** ao chamador — não mais engolida com log.
 * Envolva a chamada em try/catch (ou propague) para refletir `Falha` na UI.
 */
interface ShareHandler {
    /**
     * Compartilha texto.
     * @param text Texto a ser compartilhado
     * @param title Título do compartilhamento (usado no chooser)
     * @throws Exception se o compartilhamento não puder ser iniciado.
     */
    fun shareText(text: String, title: String = "")

    /**
     * Compartilha uma imagem.
     * @param imageBytes Bytes da imagem
     * @param fileName Nome do arquivo
     * @param title Título do compartilhamento
     * @throws Exception se o compartilhamento não puder ser iniciado.
     */
    fun shareImage(imageBytes: ByteArray, fileName: String, title: String = "")

    /**
     * Compartilha a imagem **com um texto** pela folha do sistema. O app que recebe decide o que usa
     * (o WhatsApp põe como legenda; outros ficam só com a imagem). Texto em branco = [shareImage].
     * Default (handler escrito à mão): só a imagem.
     * @throws Exception se o compartilhamento não puder ser iniciado.
     */
    fun shareImageWithText(imageBytes: ByteArray, fileName: String, text: String, title: String = "") =
        shareImage(imageBytes, fileName, title)

    /**
     * Compartilha um arquivo.
     * @param fileBytes Bytes do arquivo
     * @param fileName Nome do arquivo
     * @param mimeType Tipo MIME do arquivo
     * @param title Título do compartilhamento
     * @throws Exception se o compartilhamento não puder ser iniciado (ex.:
     *   FileProvider indisponível). Antes da 2.31.0 essa falha era engolida e o
     *   chamador recebia sucesso indevidamente.
     */
    fun shareFile(fileBytes: ByteArray, fileName: String, mimeType: String, title: String = "")

    /**
     * [shareFile] **dizendo como terminou** — para a tela só se fechar, e só largar os bytes, depois.
     * Fechar no mesmo toque pode derrubar a folha do sistema no iPhone, que é apresentada por cima.
     *
     * ```kotlin
     * share.shareFileForResult(pdf, "relatorio.pdf", "application/pdf") { resultado ->
     *     if (resultado == ShareFileResult.FAILED) mostrarFalha() else fecharFolha()
     * }
     * ```
     *
     * **Nunca lança**: a falha chega como [ShareFileResult.FAILED]. [onResult] vem uma vez, na thread
     * principal. O que cada plataforma sabe informar está em [ShareFileResult]. No Android, se o
     * sistema matar o app com o destino aberto, [onResult] não chega (não há mais tela para fechar).
     * No modo infantil, se o adulto não passar pelo portão de pais, chega [ShareFileResult.CANCELLED].
     *
     * Default (handler escrito à mão, dublê): chama [shareFile] e responde [ShareFileResult.UNKNOWN].
     */
    fun shareFileForResult(
        fileBytes: ByteArray,
        fileName: String,
        mimeType: String,
        title: String = "",
        onResult: (ShareFileResult) -> Unit,
    ) {
        val result = try {
            shareFile(fileBytes, fileName, mimeType, title)
            ShareFileResult.UNKNOWN
        } catch (_: Exception) {
            ShareFileResult.FAILED
        }
        onResult(result)
    }

    /**
     * Compartilha um **link** com uma mensagem, pelo share sheet nativo (Android `ACTION_SEND` +
     * chooser do sistema; iOS `UIActivityViewController`). Desde 2.195.0.
     *
     * Mensagem e link vão num **texto único** ([composeShareText]) — ver lá o porquê. Para o link do
     * próprio app, com UTM, monte [url] com [AppShareLink]; a tela pronta é o `ShareAppMenuItem`
     * (`kmplib-ui`).
     *
     * @param url link absoluto (idealmente já com UTM).
     * @param message texto que antecede o link. Em branco = só o link.
     * @param title título do compartilhamento: no Android vira o `EXTRA_TITLE` (a prévia no topo da
     *   folha do Android 10+) e o `EXTRA_SUBJECT` (assunto, quando o destino é e-mail); no iOS não
     *   tem onde aparecer, igual ao [shareText].
     * @throws Exception se o compartilhamento não puder ser iniciado.
     */
    fun shareLink(url: String, message: String = "", title: String = "") {
        shareText(composeShareText(message, url), title)
    }

    /**
     * Apaga os arquivos que este handler criou para compartilhar e que já passaram de
     * [olderThanMillis] (default [DEFAULT_SHARED_FILE_TTL_MILLIS]).
     *
     * **Chame no bootstrap do app.** `shareImage`/`shareFile` precisam materializar um arquivo, e até
     * a 2.104.0 essa cópia **nunca era apagada** — o app exportava o dado, o usuário depois apagava o
     * registro dentro do app, e a cópia em texto claro continuava no armazenamento, invisível e sem
     * nenhuma ação do app capaz de removê-la. A partir da 2.105.0 a lib purga sozinha antes de cada
     * novo share e, no iOS, ao fim da folha de compartilhamento; este método é o complemento para o
     * caso em que o app nunca mais compartilha nada.
     *
     * ```kotlin
     * // bootstrap (Application / MainViewController)
     * getShareHandler().clearSharedFiles()
     * ```
     *
     * @param olderThanMillis idade mínima do arquivo para ser apagado. **`0` apaga tudo** — reserve
     *   para ação explícita do usuário ("limpar dados"), porque um share disparado e ainda em leitura
     *   pelo app receptor seria interrompido.
     * @return quantos arquivos foram apagados (`0` também quando não havia nada a apagar).
     */
    fun clearSharedFiles(olderThanMillis: Long = DEFAULT_SHARED_FILE_TTL_MILLIS): Int = 0

    /**
     * O mesmo que [clearSharedFiles], dizendo também **o que sobrou** — para a tela de "apagar dados",
     * que não pode afirmar que apagou quando o sistema recusou.
     *
     * ```kotlin
     * val limpeza = getShareHandler().cleanUpSharedFiles(olderThanMillis = 0L)
     * if (!limpeza.isComplete) mostrarFalha()
     * ```
     *
     * Default (handler escrito à mão): chama [clearSharedFiles] e responde **incompleto** — sem saber o
     * que sobrou, não afirma que apagou tudo.
     */
    fun cleanUpSharedFiles(olderThanMillis: Long = DEFAULT_SHARED_FILE_TTL_MILLIS): SharedFilesCleanup =
        SharedFilesCleanup(deleted = clearSharedFiles(olderThanMillis), remaining = 1)

    /**
     * O destino de envio direto está disponível neste aparelho? (2.354.0)
     *
     * `false` quando o app não está instalado, quando a plataforma não oferece o destino de forma
     * oficial ([ShareTarget.WHATSAPP_STATUS]) ou quando falta configuração (Instagram sem
     * [ShareImageOptions.metaAppId] válido). Use para **esconder** o botão. Ver [ShareTarget].
     *
     * O corpo default (`false`) existe para `ShareHandler` escrito à mão (dublê de teste) continuar
     * compilando; as implementações de Android e iOS sobrescrevem.
     */
    fun isInstalled(target: ShareTarget, options: ShareImageOptions = ShareImageOptions()): Boolean = false

    /**
     * Envia a imagem **direto** ao [target], sem a folha do sistema (2.354.0). Ver [ShareTarget] para
     * o caminho oficial de cada plataforma.
     *
     * Nunca lança: destino ausente = [ShareTargetResult.NotAvailable] (ofereça o "Mais", a folha do
     * sistema, com [shareImage]); falha = [ShareTargetResult.Failed] (o motivo é técnico, para log).
     *
     * @param imageBytes PNG ou JPEG.
     * @param fileName nome do arquivo (a extensão define o tipo; sanitizado).
     */
    fun shareImageTo(
        target: ShareTarget,
        imageBytes: ByteArray,
        fileName: String,
        options: ShareImageOptions = ShareImageOptions(),
    ): ShareTargetResult = ShareTargetResult.NotAvailable

    /**
     * Envia um **arquivo** (o PDF do laudo, do recibo) **direto ao WhatsApp** — 2.401.0. O botão
     * "Enviar pelo WhatsApp" chama isto, não o [shareFile] (que abre a escolha de app).
     *
     * - **Android:** `ACTION_SEND` com o arquivo (FileProvider da lib), [mimeType], [text] no
     *   `EXTRA_TEXT` e `setPackage("com.whatsapp")` — ou `com.whatsapp.w4b` se só o Business estiver
     *   instalado. O WhatsApp abre na escolha da conversa. Sem WhatsApp (ou se abrir direto falhar),
     *   cai na **folha de compartilhar** comum com o mesmo arquivo e texto: nunca falha calado.
     * - **iOS:** `UIActivityViewController` (folha do sistema) com o arquivo e o texto. A Apple não
     *   permite entregar um arquivo a um app de terceiros escolhido; o `whatsapp://send` só leva texto
     *   e a UTI exclusiva do WhatsApp existe só para imagem/vídeo. Detalhe em [WhatsAppFileShareResult].
     *
     * ```kotlin
     * // num Composable
     * val share = remember { getShareHandler() }
     * AppButton(text = "Enviar pelo WhatsApp", onClick = {
     *     scope.launch {
     *         val pdf = gerarLaudoPdf()
     *         try {
     *             share.shareFileToWhatsApp(pdf, "laudo-vazao.pdf", text = "Segue o laudo.")
     *         } catch (e: Exception) { mostrarErro() } // nem a folha do sistema abriu
     *     }
     * })
     * ```
     *
     * O corpo default (`ShareHandler` escrito à mão, dublê) chama [shareFile] — sem o texto — e
     * responde [WhatsAppShareSheetReason.HANDLER_WITHOUT_DIRECT_SHARE].
     *
     * @param fileBytes bytes do arquivo.
     * @param fileName nome do arquivo (sanitizado; é o nome que o destinatário vê).
     * @param mimeType tipo MIME; default `application/pdf`.
     * @param text mensagem opcional que vai junto (em branco = nenhuma).
     * @param title título da folha do sistema, quando ela abrir (Android).
     * @return como o arquivo saiu ([WhatsAppFileShareResult]).
     * @throws Exception só quando **nem** a folha do sistema pôde ser aberta (o mesmo contrato do [shareFile]).
     */
    fun shareFileToWhatsApp(
        fileBytes: ByteArray,
        fileName: String,
        mimeType: String = "application/pdf",
        text: String = "",
        title: String = "",
    ): WhatsAppFileShareResult {
        shareFile(fileBytes, fileName, mimeType, title)
        return WhatsAppFileShareResult.OpenedShareSheet(WhatsAppShareSheetReason.HANDLER_WITHOUT_DIRECT_SHARE)
    }
}

/**
 * Obtém a implementação do ShareHandler para a plataforma atual.
 */
expect fun getShareHandler(): ShareHandler
