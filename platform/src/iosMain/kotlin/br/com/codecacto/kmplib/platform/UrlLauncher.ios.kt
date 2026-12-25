package br.com.codecacto.kmplib.platform

import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIApplicationOpenNotificationSettingsURLString
import platform.Foundation.NSProcessInfo
import platform.Foundation.NSOperatingSystemVersion
import kotlinx.cinterop.cValue
import kotlinx.cinterop.ExperimentalForeignApi
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.platform.audience.withParentalGate

class IosUrlLauncher : UrlLauncher {

    companion object {
        private const val TAG = "UrlLauncher"
    }

    override fun openUrl(url: String) = openUrlForResult(url) {}

    override fun openEmail(to: String, subject: String, body: String) = openEmailForResult(to, subject, body) {}

    override fun openPhone(phoneNumber: String) = openPhoneForResult(phoneNumber) {}

    override fun openWhatsApp(phone: String, message: String) = openWhatsAppForResult(phone, message) {}

    override fun openMap(query: String) = openMapForResult(query) {}

    override fun openUrlForResult(url: String, onResult: (OpenLinkResult) -> Unit) {
        val nsUrl = NSURL.URLWithString(url)
        if (nsUrl == null) {
            AppLogger.w(TAG, "Endereço inválido, nada foi aberto: ${urlForLog(url)}")
            onResult(OpenLinkResult.INVALID_LINK)
            return
        }
        open(nsUrl) { opened ->
            // No log, só esquema + host: a URL pode levar token, telefone ou a mensagem.
            if (!opened) AppLogger.w(TAG, "Nenhum app abriu ${urlForLog(url)}")
            onResult(if (opened) OpenLinkResult.OPENED else unresolvedLinkResult(url))
        }
    }

    override fun openEmailForResult(to: String, subject: String, body: String, onResult: (OpenLinkResult) -> Unit) =
        openUrlForResult(mailtoUri(to, subject, body), onResult)

    override fun openPhoneForResult(phoneNumber: String, onResult: (OpenLinkResult) -> Unit) =
        openUrlForResult(telUri(phoneNumber), onResult)

    override fun openWhatsAppForResult(phone: String, message: String, onResult: (OpenLinkResult) -> Unit) =
        openUrlForResult(whatsAppUri(phone, message), onResult)

    override fun openMapForResult(query: String, onResult: (OpenLinkResult) -> Unit) {
        val onWeb = { openUrlForResult(googleMapsUri(query), onResult) }
        // Apple Maps primeiro; sem ele, o Google Maps no navegador.
        val nsUrl = NSURL.URLWithString(appleMapsUri(query))
        if (nsUrl != null && UIApplication.sharedApplication.canOpenURL(nsUrl)) {
            open(nsUrl) { opened -> if (opened) onResult(OpenLinkResult.OPENED) else onWeb() }
        } else {
            onWeb()
        }
    }

    /** O `completionHandler` chega na thread principal, com `false` quando nenhum app abre o esquema. */
    private fun open(url: NSURL, onOpened: (Boolean) -> Unit) =
        UIApplication.sharedApplication.openURL(
            url,
            options = emptyMap<Any?, Any>(),
            completionHandler = onOpened,
        )

    override fun openStorePage(androidPackage: String?, iosAppId: String?) {
        try {
            if (iosAppId != null) {
                openUrl("itms-apps://itunes.apple.com/app/id$iosAppId")
            } else {
                AppLogger.w(TAG, "iosAppId não fornecido para openStorePage(). Forneça o ID do app na App Store.")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao abrir loja: ${e::class.simpleName}")
        }
    }

    override fun openSubscriptionManagement() {
        openUrl("https://apps.apple.com/account/subscriptions")
    }

    override fun openAppSettings() {
        // A Apple só permite abrir a página do próprio app nos Ajustes (não uma sub-tela).
        openUrl(UIApplicationOpenSettingsURLString)
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun openNotificationSettings() {
        // A constante nasceu no iOS 15.4 (a lib declara iOS 14 no Package.swift): só é lida depois
        // de conferir a versão, e abaixo dela a página do app é o melhor que a Apple permite.
        val atLeast154 = NSProcessInfo.processInfo.isOperatingSystemAtLeastVersion(
            cValue<NSOperatingSystemVersion> {
                majorVersion = 15
                minorVersion = 4
                patchVersion = 0
            }
        )
        if (atLeast154) openUrl(UIApplicationOpenNotificationSettingsURLString)
        else openAppSettings()
    }
}

// Portão de pais em app infantil (2.259.0) — fora dele, chamada direta.
actual fun getUrlLauncher(): UrlLauncher = IosUrlLauncher().withParentalGate()
