package br.com.codecacto.kmplib.platform

import kotlinx.cinterop.BetaInteropApi
import br.com.codecacto.kmplib.platform.audience.withParentalGate
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import kotlinx.cinterop.useContents
import platform.CoreGraphics.CGRectMake
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIImage
import platform.UIKit.popoverPresentationController
import br.com.codecacto.kmplib.core.util.AppLogger

class IosShareHandler : ShareHandler {

    companion object {
        private const val TAG = "ShareHandler"
    }

    override fun shareText(text: String, title: String) {
        try {
            val activityController = UIActivityViewController(
                activityItems = listOf(text),
                applicationActivities = null
            )
            presentActivityController(activityController)
        } catch (e: Exception) {
            // Loga E RELANÇA (paridade com Android): falha de share deve propagar
            // para o chamador refletir erro, não reportar sucesso silencioso.
            AppLogger.e(TAG, "Erro ao compartilhar texto: ${e::class.simpleName}")
            throw e
        }
    }

    override fun shareImage(imageBytes: ByteArray, fileName: String, title: String) = sendImage(imageBytes, text = null)

    override fun shareImageWithText(imageBytes: ByteArray, fileName: String, text: String, title: String) =
        sendImage(imageBytes, text)

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    private fun sendImage(imageBytes: ByteArray, text: String?) {
        try {
            val nsData = imageBytes.usePinned { pinned ->
                NSData.create(bytes = pinned.addressOf(0), length = imageBytes.size.toULong())
            }

            // Bytes que não decodificam como imagem LANÇAM (contrato do ShareHandler, paridade com o
            // Android): antes o método voltava calado, e o chamador registrava um share que não houve.
            val image = UIImage.imageWithData(nsData)
                ?: throw IllegalArgumentException("os bytes não são uma imagem decodificável")
            val activityController = UIActivityViewController(
                activityItems = listOfNotNull(image, whatsAppFileShareText(text)),
                applicationActivities = null
            )
            presentActivityController(activityController)
        } catch (e: Exception) {
            // Loga E RELANÇA (paridade com Android).
            AppLogger.e(TAG, "Erro ao compartilhar imagem: ${e::class.simpleName}")
            throw e
        }
    }

    /**
     * Grava o arquivo num diretório dedicado dentro do `NSTemporaryDirectory()` e o **apaga quando a
     * folha de compartilhamento termina** (`completionWithItemsHandler` — o sinal oficial da Apple de
     * que o fluxo acabou, inclusive quando o usuário cancela).
     *
     * Apagar antes disso quebraria o share: o app receptor lê a `file://` depois. E confiar na purga
     * "eventual" do diretório temporário pelo sistema não serve para um app cuja política afirma que
     * o dado não sobra em lugar nenhum — daí o handler + a purga por idade como rede de segurança.
     */
    override fun shareFile(fileBytes: ByteArray, fileName: String, mimeType: String, title: String) =
        sendFile(fileBytes, fileName) {}

    /**
     * O fim vem do `completionWithItemsHandler`: concluiu, fechou sem concluir, ou a opção falhou.
     * Cancelar DENTRO de uma opção (o "Salvar em Arquivos", por exemplo) devolve a pessoa à folha, que
     * continua aberta: isso não é o fim, e o arquivo e o resultado esperam a folha fechar.
     */
    override fun shareFileForResult(
        fileBytes: ByteArray,
        fileName: String,
        mimeType: String,
        title: String,
        onResult: (ShareFileResult) -> Unit,
    ) {
        val once = ShareResultOnce(onResult)
        try {
            sendFile(fileBytes, fileName) { once.deliver(it) }
        } catch (_: Exception) {
            once.deliver(ShareFileResult.FAILED)
        }
    }

    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    private fun sendFile(fileBytes: ByteArray, fileName: String, onFinished: (ShareFileResult) -> Unit) {
        try {
            // Rede de segurança: recolhe o que sobrou de shares anteriores (processo morto antes do
            // completion handler, por exemplo). O arquivo deste share é gravado DEPOIS.
            clearSharedFiles()

            val nsData = fileBytes.usePinned { pinned ->
                NSData.create(bytes = pinned.addressOf(0), length = fileBytes.size.toULong())
            }

            val dir = sharedFilesDirectory()
            ensureDirectory(dir)
            val tempPath = "$dir/${sanitizeSharedFileName(fileName)}"
            // Disco cheio ou pasta sem permissão: sem isto a folha abria com um arquivo inexistente.
            if (!nsData.writeToFile(tempPath, atomically = true)) {
                throw IllegalStateException("não foi possível gravar o arquivo para compartilhar")
            }

            val fileUrl = NSURL.fileURLWithPath(tempPath)
            val activityController = UIActivityViewController(
                activityItems = listOf(fileUrl),
                applicationActivities = null
            )
            activityController.completionWithItemsHandler = handler@{ activityType, completed, _, error ->
                val stillOpen = activityType != null && !completed && error == null &&
                    activityController.presentingViewController != null && !activityController.isBeingDismissed()
                if (stillOpen) return@handler
                activityController.completionWithItemsHandler = null
                deleteFile(tempPath)
                onFinished(
                    when {
                        error != null -> ShareFileResult.FAILED
                        completed -> ShareFileResult.SENT
                        else -> ShareFileResult.CANCELLED
                    },
                )
            }
            presentActivityController(activityController)
        } catch (e: Exception) {
            // Loga E RELANÇA (paridade com Android).
            // Só o TIPO do erro (2.276.0): o nome do arquivo — e a mensagem da exceção, que traz o
            // caminho (FileProvider: "Failed to find configured root that contains …/<nome>") —
            // pode conter dado de saúde ou pessoal ("laudo-joao-silva.pdf") e ia para log/GlitchTip.
            AppLogger.e(TAG, "Erro ao compartilhar arquivo: ${e::class.simpleName}")
            throw e
        }
    }

    /**
     * Arquivo "ao WhatsApp" no iOS (2.401.0) = a folha do sistema (`UIActivityViewController`) com o
     * arquivo e o texto. **A Apple não permite mirar um app de terceiros com arquivo:** não há API
     * pública para isso; o `whatsapp://send` leva só texto, e a UTI exclusiva do WhatsApp
     * (`net.whatsapp.image`, usada em [ShareTarget.WHATSAPP]) existe só para imagem/vídeo — não para
     * PDF. A folha É o caminho oficial; o WhatsApp aparece nela entre os destinos.
     */
    @OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
    override fun shareFileToWhatsApp(
        fileBytes: ByteArray,
        fileName: String,
        mimeType: String,
        text: String,
        title: String,
    ): WhatsAppFileShareResult {
        val plan = planWhatsAppFileShare(platformAllowsDirect = false) { false }
        val reason = (plan as WhatsAppFileSharePlan.ShareSheet).reason
        try {
            clearSharedFiles()
            val nsData = fileBytes.usePinned { pinned ->
                NSData.create(bytes = pinned.addressOf(0), length = fileBytes.size.toULong())
            }
            val dir = sharedFilesDirectory()
            ensureDirectory(dir)
            val tempPath = "$dir/${sanitizeSharedFileName(fileName)}"
            if (!nsData.writeToFile(tempPath, atomically = true)) {
                throw IllegalStateException("não foi possível gravar o arquivo para compartilhar")
            }
            val items: List<Any> = listOfNotNull(whatsAppFileShareText(text), NSURL.fileURLWithPath(tempPath))
            val activityController = UIActivityViewController(activityItems = items, applicationActivities = null)
            activityController.completionWithItemsHandler = { _, _, _, _ -> deleteFile(tempPath) }
            presentActivityController(activityController)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao compartilhar arquivo: ${e::class.simpleName}")
            throw e
        }
        return WhatsAppFileShareResult.OpenedShareSheet(reason)
    }

    override fun clearSharedFiles(olderThanMillis: Long): Int = cleanUpSharedFiles(olderThanMillis).deleted

    @OptIn(ExperimentalForeignApi::class)
    override fun cleanUpSharedFiles(olderThanMillis: Long): SharedFilesCleanup {
        val dir = sharedFilesDirectory()
        val fileManager = NSFileManager.defaultManager
        val nomes = fileManager.contentsOfDirectoryAtPath(dir, null)
            ?: return SharedFilesCleanup(deleted = 0, remaining = if (fileManager.fileExistsAtPath(dir)) 1 else 0)
        val agora = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
        var apagados = 0
        var restantes = 0
        nomes.filterIsInstance<String>().forEach { nome ->
            val path = "$dir/$nome"
            if (!shouldPurgeSharedFile(lastModifiedMillis(path), agora, olderThanMillis)) return@forEach
            if (fileManager.removeItemAtPath(path, null)) {
                apagados++
            } else {
                restantes++
                AppLogger.w(TAG, "não foi possível apagar um arquivo compartilhado")
            }
        }
        return SharedFilesCleanup(apagados, restantes)
    }

    override fun isInstalled(target: ShareTarget, options: ShareImageOptions): Boolean =
        IosShareTargets.isInstalled(target, options)

    override fun shareImageTo(
        target: ShareTarget,
        imageBytes: ByteArray,
        fileName: String,
        options: ShareImageOptions,
    ): ShareTargetResult = IosShareTargets.share(target, imageBytes, fileName, options)

    private fun sharedFilesDirectory(): String =
        NSTemporaryDirectory().trimEnd('/') + "/" + SHARED_FILES_DIRECTORY

    @OptIn(ExperimentalForeignApi::class)
    private fun ensureDirectory(path: String) {
        val fileManager = NSFileManager.defaultManager
        if (fileManager.fileExistsAtPath(path)) return
        fileManager.createDirectoryAtPath(
            path = path,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun deleteFile(path: String) {
        val fileManager = NSFileManager.defaultManager
        if (!fileManager.fileExistsAtPath(path)) return
        if (!fileManager.removeItemAtPath(path, null)) {
            AppLogger.w(TAG, "não foi possível apagar o arquivo compartilhado após o share")
        }
    }

    /** `0` quando o sistema não informa a data — a regra pura trata isso como resíduo antigo. */
    @OptIn(ExperimentalForeignApi::class)
    private fun lastModifiedMillis(path: String): Long {
        val attrs = NSFileManager.defaultManager.attributesOfItemAtPath(path, null) ?: return 0L
        val data = attrs[NSFileModificationDate] as? NSDate ?: return 0L
        return (data.timeIntervalSince1970 * 1000.0).toLong()
    }

    /**
     * Apresenta a folha de compartilhamento a partir do controlador **no topo** da janela-chave.
     *
     * Três correções de 2.195.0 sobre o que havia:
     * 1. **Janela** pelas `connectedScenes` (cena ativa em primeiro plano, `keyWindow` dela) — o
     *    `UIApplication.windows` está obsoleto desde o iOS 15, e o primeiro da lista nem sempre é a
     *    janela que o usuário vê.
     * 2. **Controlador do topo** (seguindo `presentedViewController`): apresentar a partir do
     *    `rootViewController` quando já há algo apresentado por cima (uma sheet, um diálogo) não
     *    abre nada — o UIKit só loga "already presenting" e o toque em "Compartilhar" morre.
     * 3. **Âncora de popover no iPad**: lá o `UIActivityViewController` é um popover, e sem
     *    `sourceView` o UIKit lança exceção na apresentação — app universal fechava ao compartilhar.
     *    Ancoramos no centro da tela, sem seta (não há botão nativo para apontar numa tela Compose).
     *
     * Sem janela ou controlador para apresentar, **lança** — é o contrato do [ShareHandler]: falha
     * de compartilhamento propaga, em vez de parecer sucesso.
     */
    @OptIn(ExperimentalForeignApi::class)
    private fun presentActivityController(controller: UIActivityViewController) {
        val presenter = topViewController()
            ?: throw IllegalStateException("nenhuma janela ativa para apresentar o compartilhamento")

        controller.popoverPresentationController?.let { popover ->
            val anchor = presenter.view
            popover.sourceView = anchor
            anchor.bounds.useContents {
                popover.sourceRect = CGRectMake(
                    origin.x + size.width / 2.0,
                    origin.y + size.height / 2.0,
                    0.0,
                    0.0,
                )
            }
            popover.permittedArrowDirections = 0uL
        }
        presenter.presentViewController(controller, animated = true, completion = null)
    }
}

// Portão de pais em app infantil (2.259.0) — fora dele, chamada direta.
actual fun getShareHandler(): ShareHandler = IosShareHandler().withParentalGate()
