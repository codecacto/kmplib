package br.com.codecacto.kmplib.platform

/**
 * Abre URLs e realiza ações de sistema.
 *
 * Uso:
 * ```kotlin
 * val urlLauncher = getUrlLauncher()
 *
 * // Abrir URL no navegador
 * urlLauncher.openUrl("https://exemplo.com")
 *
 * // Abrir email
 * urlLauncher.openEmail(
 *     to = "contato@exemplo.com",
 *     subject = "Assunto",
 *     body = "Corpo do email"
 * )
 *
 * // Abrir telefone
 * urlLauncher.openPhone("11987654321")
 *
 * // Abrir WhatsApp
 * urlLauncher.openWhatsApp("5511987654321", "Olá!")
 * ```
 */
interface UrlLauncher {
    /**
     * Abre uma URL no navegador padrão.
     */
    fun openUrl(url: String)

    /**
     * Abre o app de email com dados pré-preenchidos.
     */
    fun openEmail(to: String, subject: String = "", body: String = "")

    /**
     * Abre o discador de telefone.
     */
    fun openPhone(phoneNumber: String)

    /**
     * Abre o WhatsApp com uma mensagem.
     * @param phone Número com código do país (ex: 5511987654321)
     * @param message Mensagem a ser enviada
     */
    fun openWhatsApp(phone: String, message: String = "")

    /**
     * Abre a página do app na loja (Play Store / App Store).
     * @param androidPackage Package name do app no Android (opcional)
     * @param iosAppId ID do app na App Store (opcional)
     */
    fun openStorePage(androidPackage: String? = null, iosAppId: String? = null)

    /**
     * Abre um mapa com um endereço ou coordenadas.
     * @param query Endereço ou "latitude,longitude"
     */
    fun openMap(query: String)

    /**
     * Abre a página de gerenciamento de assinaturas na loja (Play Store / App Store).
     */
    fun openSubscriptionManagement()

    /**
     * Abre a tela de **Configurações do próprio app** no sistema — onde o usuário reativa uma
     * permissão que negou em definitivo.
     *
     * É o único caminho de saída quando uma permissão fica em
     * [br.com.codecacto.kmplib.platform.permission.PermissionStatus.PERMANENTLY_DENIED]: pedir de
     * novo não abre diálogo nenhum, e sem esta ação a tela vira um beco sem saída. Usado pelo
     * [br.com.codecacto.kmplib.platform.permission.PermissionState.openAppSettings].
     *
     * - **Android:** `Intent(ACTION_APPLICATION_DETAILS_SETTINGS, package:<id>)`.
     * - **iOS:** `UIApplication.openSettingsURLString` (Apple não permite abrir uma sub-tela
     *   específica; cai na página do app).
     *
     * O corpo default apenas registra um aviso — existe para não quebrar implementações de
     * `UrlLauncher` mantidas por apps (fakes de teste). As implementações da lib sobrescrevem.
     */
    fun openAppSettings() {
        br.com.codecacto.kmplib.core.util.AppLogger.w(
            "UrlLauncher",
            "openAppSettings() não implementado nesta implementação de UrlLauncher",
        )
    }

    /**
     * Abre a tela de **notificações do próprio app** nas Configurações do sistema — o caminho de
     * volta de quem desligou as notificações.
     *
     * - **Android (API 26+):** `Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)` com
     *   `EXTRA_APP_PACKAGE` — cai direto no interruptor. Se o fabricante não resolver a intent,
     *   cai em [openAppSettings].
     * - **iOS 15.4+:** `UIApplication.openNotificationSettingsURLString`; antes disso,
     *   `openSettingsURLString` (a página do app, onde "Notificações" é uma linha).
     *
     * O corpo default delega a [openAppSettings], para não quebrar implementações mantidas por apps.
     */
    fun openNotificationSettings() {
        openAppSettings()
    }

    /**
     * [openUrl] **dizendo se abriu**, para a tela avisar em vez de o toque não fazer nada:
     *
     * ```kotlin
     * getUrlLauncher().openUrlForResult(link) { resultado ->
     *     if (resultado.couldNotOpen) mostrarAviso("Não foi possível abrir o link.")
     * }
     * ```
     *
     * **Nunca lança.** [onResult] vem uma vez, na thread principal (chame dela). No Android vem antes de
     * a função voltar; no iPhone, depois, quando o sistema responde. No modo infantil, só depois do
     * portão de pais: se o adulto não passar, chega [OpenLinkResult.CANCELLED].
     *
     * Default desta e das outras `…ForResult` (dublê, implementação do app): chama a função sem resultado
     * e responde [OpenLinkResult.UNKNOWN].
     */
    fun openUrlForResult(url: String, onResult: (OpenLinkResult) -> Unit) =
        openWithoutKnowing(onResult) { openUrl(url) }

    /** [openEmail] dizendo se abriu; ver [openUrlForResult]. */
    fun openEmailForResult(
        to: String,
        subject: String = "",
        body: String = "",
        onResult: (OpenLinkResult) -> Unit,
    ) = openWithoutKnowing(onResult) { openEmail(to, subject, body) }

    /** [openPhone] dizendo se abriu (tablet sem telefone: [OpenLinkResult.NO_APP]); ver [openUrlForResult]. */
    fun openPhoneForResult(phoneNumber: String, onResult: (OpenLinkResult) -> Unit) =
        openWithoutKnowing(onResult) { openPhone(phoneNumber) }

    /**
     * [openWhatsApp] dizendo se abriu; ver [openUrlForResult]. Sem o WhatsApp instalado abre o navegador,
     * e isso é [OpenLinkResult.OPENED].
     */
    fun openWhatsAppForResult(phone: String, message: String = "", onResult: (OpenLinkResult) -> Unit) =
        openWithoutKnowing(onResult) { openWhatsApp(phone, message) }

    /** [openMap] dizendo se abriu, contando a alternativa pelo navegador; ver [openUrlForResult]. */
    fun openMapForResult(query: String, onResult: (OpenLinkResult) -> Unit) =
        openWithoutKnowing(onResult) { openMap(query) }
}

private inline fun openWithoutKnowing(onResult: (OpenLinkResult) -> Unit, open: () -> Unit) {
    val result = try {
        open()
        OpenLinkResult.UNKNOWN
    } catch (_: Exception) {
        OpenLinkResult.FAILED
    }
    onResult(result)
}

/**
 * Obtém a implementação do UrlLauncher para a plataforma atual.
 */
expect fun getUrlLauncher(): UrlLauncher

/**
 * Abre um mapa a partir de coordenadas (e label opcional).
 */
fun UrlLauncher.openMap(latitude: Double, longitude: Double, label: String? = null) {
    val query = if (label.isNullOrBlank()) {
        "$latitude,$longitude"
    } else {
        "$latitude,$longitude ($label)"
    }
    openMap(query)
}

/**
 * Abre um mapa a partir de um endereco.
 */
fun UrlLauncher.openMapByAddress(address: String) {
    openMap(address)
}
