package br.com.codecacto.kmplib.platform.audience

import br.com.codecacto.kmplib.platform.ShareImageOptions
import br.com.codecacto.kmplib.platform.ShareTarget
import br.com.codecacto.kmplib.platform.ShareTargetResult
import br.com.codecacto.kmplib.platform.SharedFilesCleanup
import br.com.codecacto.kmplib.platform.WhatsAppFileShareResult

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.platform.FileOpenResult
import br.com.codecacto.kmplib.platform.FileOpener
import br.com.codecacto.kmplib.platform.OpenLinkResult
import br.com.codecacto.kmplib.platform.ShareFileResult
import br.com.codecacto.kmplib.platform.ShareHandler
import br.com.codecacto.kmplib.platform.UrlLauncher

/**
 * [UrlLauncher] que passa cada saída pelo [ParentalGate] (2.259.0). É o que `getUrlLauncher()`
 * devolve desde então — fora do modo infantil o portão não existe e a chamada vai direto.
 *
 * Para um `UrlLauncher` próprio do app, [withParentalGate].
 */
internal class ParentalGatedUrlLauncher(private val delegate: UrlLauncher) : UrlLauncher {
    override fun openUrl(url: String) = ParentalGate.guard { delegate.openUrl(url) }
    override fun openEmail(to: String, subject: String, body: String) =
        ParentalGate.guard { delegate.openEmail(to, subject, body) }
    override fun openPhone(phoneNumber: String) = ParentalGate.guard { delegate.openPhone(phoneNumber) }
    override fun openWhatsApp(phone: String, message: String) =
        ParentalGate.guard { delegate.openWhatsApp(phone, message) }
    override fun openStorePage(androidPackage: String?, iosAppId: String?) =
        ParentalGate.guard { delegate.openStorePage(androidPackage, iosAppId) }
    override fun openMap(query: String) = ParentalGate.guard { delegate.openMap(query) }
    override fun openSubscriptionManagement() = ParentalGate.guard { delegate.openSubscriptionManagement() }
    override fun openAppSettings() = ParentalGate.guard { delegate.openAppSettings() }
    override fun openNotificationSettings() = ParentalGate.guard { delegate.openNotificationSettings() }

    override fun openUrlForResult(url: String, onResult: (OpenLinkResult) -> Unit) =
        gated(onResult) { delegate.openUrlForResult(url, onResult) }
    override fun openEmailForResult(to: String, subject: String, body: String, onResult: (OpenLinkResult) -> Unit) =
        gated(onResult) { delegate.openEmailForResult(to, subject, body, onResult) }
    override fun openPhoneForResult(phoneNumber: String, onResult: (OpenLinkResult) -> Unit) =
        gated(onResult) { delegate.openPhoneForResult(phoneNumber, onResult) }
    override fun openWhatsAppForResult(phone: String, message: String, onResult: (OpenLinkResult) -> Unit) =
        gated(onResult) { delegate.openWhatsAppForResult(phone, message, onResult) }
    override fun openMapForResult(query: String, onResult: (OpenLinkResult) -> Unit) =
        gated(onResult) { delegate.openMapForResult(query, onResult) }

    private fun gated(onResult: (OpenLinkResult) -> Unit, open: () -> Unit) =
        ParentalGate.request { passed -> if (passed) open() else onResult(OpenLinkResult.CANCELLED) }
}

/**
 * [ShareHandler] que passa cada compartilhamento pelo [ParentalGate] (2.259.0). A folha de
 * compartilhar manda conteúdo para fora do app — em app infantil, só depois do adulto.
 *
 * Fora do modo infantil, idêntico ao original (inclusive a exceção síncrona do contrato de erro).
 * No modo infantil a ação roda depois do portão, longe de quem chamou: falha vira log, não exceção.
 * [ShareHandler.clearSharedFiles] não é saída e vai direto.
 */
internal class ParentalGatedShareHandler(private val delegate: ShareHandler) : ShareHandler {
    override fun shareText(text: String, title: String) = gated { delegate.shareText(text, title) }
    override fun shareImage(imageBytes: ByteArray, fileName: String, title: String) =
        gated { delegate.shareImage(imageBytes, fileName, title) }
    override fun shareImageWithText(imageBytes: ByteArray, fileName: String, text: String, title: String) =
        gated { delegate.shareImageWithText(imageBytes, fileName, text, title) }
    override fun shareFile(fileBytes: ByteArray, fileName: String, mimeType: String, title: String) =
        gated { delegate.shareFile(fileBytes, fileName, mimeType, title) }
    override fun shareFileForResult(
        fileBytes: ByteArray,
        fileName: String,
        mimeType: String,
        title: String,
        onResult: (ShareFileResult) -> Unit,
    ) = ParentalGate.request { passed ->
        if (passed) delegate.shareFileForResult(fileBytes, fileName, mimeType, title, onResult)
        else onResult(ShareFileResult.CANCELLED)
    }
    override fun shareLink(url: String, message: String, title: String) =
        gated { delegate.shareLink(url, message, title) }
    override fun clearSharedFiles(olderThanMillis: Long): Int = delegate.clearSharedFiles(olderThanMillis)

    override fun cleanUpSharedFiles(olderThanMillis: Long): SharedFilesCleanup =
        delegate.cleanUpSharedFiles(olderThanMillis)

    override fun isInstalled(target: ShareTarget, options: ShareImageOptions): Boolean =
        delegate.isInstalled(target, options)

    override fun shareImageTo(
        target: ShareTarget,
        imageBytes: ByteArray,
        fileName: String,
        options: ShareImageOptions,
    ): ShareTargetResult {
        if (!ParentalGate.isRequired) return delegate.shareImageTo(target, imageBytes, fileName, options)
        ParentalGate.guard {
            val r = delegate.shareImageTo(target, imageBytes, fileName, options)
            if (r != ShareTargetResult.Opened) AppLogger.w("ShareHandler", "Envio direto depois do portão de pais: $r")
        }
        return ShareTargetResult.Opened
    }

    override fun shareFileToWhatsApp(
        fileBytes: ByteArray,
        fileName: String,
        mimeType: String,
        text: String,
        title: String,
    ): WhatsAppFileShareResult {
        if (!ParentalGate.isRequired) return delegate.shareFileToWhatsApp(fileBytes, fileName, mimeType, text, title)
        gated { delegate.shareFileToWhatsApp(fileBytes, fileName, mimeType, text, title) }
        return WhatsAppFileShareResult.DeferredByParentalGate
    }

    private fun gated(action: () -> Unit) {
        if (!ParentalGate.isRequired) {
            action()
            return
        }
        ParentalGate.guard {
            try {
                action()
            } catch (e: Exception) {
                AppLogger.e("ShareHandler", "Falha ao compartilhar depois do portão de pais", e)
            }
        }
    }
}

/** Embrulha um [UrlLauncher] próprio do app no [ParentalGate]. Idempotente. */
fun UrlLauncher.withParentalGate(): UrlLauncher =
    if (this is ParentalGatedUrlLauncher) this else ParentalGatedUrlLauncher(this)

/** Embrulha um [ShareHandler] próprio do app no [ParentalGate]. Idempotente. */
fun ShareHandler.withParentalGate(): ShareHandler =
    if (this is ParentalGatedShareHandler) this else ParentalGatedShareHandler(this)

/**
 * [FileOpener] que passa a abertura pelo [ParentalGate] (2.311.0): abrir o arquivo leva a outro app
 * (Android) ou a uma folha com "compartilhar" (iOS) — em app infantil, só depois do adulto. No modo
 * infantil devolve [FileOpenResult.Opened] na hora e abre depois do portão (falha vira log).
 */
internal class ParentalGatedFileOpener(private val delegate: FileOpener) : FileOpener {
    override fun open(fileBytes: ByteArray, fileName: String, mimeType: String): FileOpenResult {
        if (!ParentalGate.isRequired) return delegate.open(fileBytes, fileName, mimeType)
        ParentalGate.guard {
            val resultado = delegate.open(fileBytes, fileName, mimeType)
            if (resultado != FileOpenResult.Opened) {
                AppLogger.w("FileOpener", "Abertura depois do portão de pais não aconteceu: $resultado")
            }
        }
        return FileOpenResult.Opened
    }
}

/** Embrulha um [FileOpener] no [ParentalGate]. Idempotente. */
fun FileOpener.withParentalGate(): FileOpener =
    if (this is ParentalGatedFileOpener) this else ParentalGatedFileOpener(this)
