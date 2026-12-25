package br.com.codecacto.kmplib.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.net.Uri
import br.com.codecacto.kmplib.core.context.AndroidAppContext
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.platform.audience.withParentalGate
import java.net.URLEncoder

/**
 * Ponto de entrada HISTÓRICO do holder de contexto — hoje só delega para
 * [AndroidAppContext], que mora em `core`.
 *
 * O holder saiu daqui porque `core` precisava dele (preferências, rede, `BuildInfo`) e não pode
 * depender de `platform`: era o ciclo que travava a modularização da lib. Continua público para
 * não quebrar quem já chama `UrlLauncherHolder.init(context)` no `Application.onCreate()`.
 */
@Deprecated(
    message = "Use initKmpLib(context), que já inicializa o AndroidAppContext.",
    replaceWith = ReplaceWith(
        "AndroidAppContext.init(context)",
        "br.com.codecacto.kmplib.core.context.AndroidAppContext"
    )
)
object UrlLauncherHolder {
    fun init(context: Context) = AndroidAppContext.init(context)
}

class AndroidUrlLauncher(private val context: Context) : UrlLauncher {

    companion object {
        private const val TAG = "UrlLauncher"
    }

    override fun openUrl(url: String) = openUrlForResult(url) {}

    override fun openEmail(to: String, subject: String, body: String) = openEmailForResult(to, subject, body) {}

    override fun openPhone(phoneNumber: String) = openPhoneForResult(phoneNumber) {}

    override fun openWhatsApp(phone: String, message: String) = openWhatsAppForResult(phone, message) {}

    override fun openMap(query: String) = openMapForResult(query) {}

    override fun openUrlForResult(url: String, onResult: (OpenLinkResult) -> Unit) =
        onResult(start(Intent.ACTION_VIEW, url))

    override fun openEmailForResult(to: String, subject: String, body: String, onResult: (OpenLinkResult) -> Unit) {
        val params = buildList {
            if (subject.isNotEmpty()) add("subject=${Uri.encode(subject)}")
            if (body.isNotEmpty()) add("body=${Uri.encode(body)}")
        }
        val uri = "mailto:" + Uri.encode(to) + if (params.isEmpty()) "" else params.joinToString("&", prefix = "?")
        onResult(start(Intent.ACTION_SENDTO, uri))
    }

    override fun openPhoneForResult(phoneNumber: String, onResult: (OpenLinkResult) -> Unit) =
        onResult(start(Intent.ACTION_DIAL, "tel:" + phoneNumber.filter { it.isDigit() || it == '+' }))

    override fun openWhatsAppForResult(phone: String, message: String, onResult: (OpenLinkResult) -> Unit) {
        val cleanPhone = phone.filter { it.isDigit() }
        val encodedMessage = URLEncoder.encode(message, "UTF-8")
        onResult(start(Intent.ACTION_VIEW, "https://api.whatsapp.com/send?phone=$cleanPhone&text=$encodedMessage"))
    }

    override fun openMapForResult(query: String, onResult: (OpenLinkResult) -> Unit) {
        val encodedQuery = Uri.encode(query)
        val onMapsApp = start(Intent.ACTION_VIEW, "geo:0,0?q=$encodedQuery")
        onResult(
            // Sem app de mapas, o Google Maps no navegador.
            if (onMapsApp == OpenLinkResult.OPENED) onMapsApp
            else start(Intent.ACTION_VIEW, "https://www.google.com/maps/search/?api=1&query=$encodedQuery")
        )
    }

    /**
     * Abre e responde. Não consulta antes (`resolveActivity`): desde o Android 11 a visibilidade de pacotes
     * esconde apps que abririam o link; a recomendação oficial é tentar e tratar a exceção.
     */
    private fun start(action: String, uri: String): OpenLinkResult = try {
        context.startActivity(Intent(action, Uri.parse(uri)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        OpenLinkResult.OPENED
    } catch (e: ActivityNotFoundException) {
        // No log, só esquema + host: a URL (e a mensagem da exceção, que a repete) pode levar token ou telefone.
        AppLogger.w(TAG, "Nenhum app abre ${urlForLog(uri)}")
        unresolvedLinkResult(uri)
    } catch (e: Exception) {
        AppLogger.e(TAG, "Erro ao abrir ${urlForLog(uri)}: ${e::class.simpleName}")
        OpenLinkResult.FAILED
    }

    override fun openStorePage(androidPackage: String?, iosAppId: String?) {
        try {
            val packageName = androidPackage ?: context.packageName
            val intent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("market://details?id=$packageName")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            try {
                context.startActivity(intent)
            } catch (e: Exception) {
                // Se não tiver Play Store, abre no navegador
                openUrl("https://play.google.com/store/apps/details?id=$packageName")
            }
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao abrir loja: ${e::class.simpleName}")
        }
    }

    override fun openSubscriptionManagement() {
        val packageName = context.packageName
        openUrl("https://play.google.com/store/account/subscriptions?package=$packageName")
    }

    override fun openAppSettings() {
        try {
            val intent = Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null)
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Erro ao abrir as Configurações do app: ${e::class.simpleName}")
        }
    }

    override fun openNotificationSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            openAppSettings()
            return
        }
        val intent = Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            // Há fabricante que não resolve a tela de notificações do app: cai na página do app.
            AppLogger.w(TAG, "Tela de notificações do app indisponível; abrindo a página do app")
            openAppSettings()
        }
    }
}

actual fun getUrlLauncher(): UrlLauncher {
    val context = AndroidAppContext.get()
        ?: throw IllegalStateException("kmplib não foi inicializada. Chame initKmpLib(context) no Application.onCreate()")
    // Portão de pais em app infantil (2.259.0) — fora dele, chamada direta.
    return AndroidUrlLauncher(context).withParentalGate()
}
