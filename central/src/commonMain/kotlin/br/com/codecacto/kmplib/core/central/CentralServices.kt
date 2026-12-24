package br.com.codecacto.kmplib.core.central

import br.com.codecacto.kmplib.announcement.AnnouncementConfig
import br.com.codecacto.kmplib.announcement.AnnouncementService
import br.com.codecacto.kmplib.contact.ContactConfig
import br.com.codecacto.kmplib.contact.ContactService
import br.com.codecacto.kmplib.developer.DeveloperConfig
import br.com.codecacto.kmplib.developer.DeveloperInfoService
import br.com.codecacto.kmplib.feedback.FeedbackConfig
import br.com.codecacto.kmplib.feedback.FeedbackContactPolicy
import br.com.codecacto.kmplib.feedback.AppReviewService
import br.com.codecacto.kmplib.feedback.AppReviewServiceConfig
import br.com.codecacto.kmplib.feedback.FeedbackService
import br.com.codecacto.kmplib.modalevents.ModalEvents
import br.com.codecacto.kmplib.modalevents.ModalEventsConfig
import br.com.codecacto.kmplib.presence.AppPresence
import br.com.codecacto.kmplib.presence.AppPresenceConfig
import io.ktor.client.HttpClient
import kotlin.concurrent.Volatile

/**
 * Amarração ÚNICA dos **serviços online centrais** que todo app do ecossistema reusa (GAP-NS-M-04;
 * promovido do `NetworkBootstrap` local do Números da Sorte, confirmado em ≥2 apps do arquétipo A).
 *
 * Inicializa de uma vez os três toques públicos do **apps-api central** — sem login, sem Firestore:
 * - [FeedbackService] — envio de feedback (`POST /feedback/v1`);
 * - [ContactService] — "Entrar em contato" (`POST /contact/v1`), MESMO lead do site;
 * - [DeveloperInfoService] — grade "Desenvolvido por CodeCacto" (`GET /public/developer`);
 * - [AnnouncementService] — avisos do app do Nexus (`GET /public/announcements`, 2.295.0), que o
 *   `RemoteAnnouncementHost` mostra;
 * - [AppPresence] — sinal de presença diário (`POST /public/presence`, 2.326.0): no máximo uma vez por
 *   dia por instalação, ao vir para o primeiro plano, SEM identificador nem localização — o servidor
 *   conta usuários ativos por cidade estimada pelo IP. Desligue com `enablePresence = false`.
 * - [ModalEvents] — estatística dos modais (`POST /public/modal-events`, 2.335.0): exibição, clique e
 *   fechamento do comunicado e do pedido de avaliação, em lote, com o identificador anônimo da
 *   instalação. Desligue com `enableModalEvents = false`.
 * - [AppReviewService] — a regra do pedido de avaliação do Nexus (`GET /public/review-config`,
 *   2.335.0), usada pelo `rememberAppReviewPrompt`. Desligue com `enableReviewConfig = false`.
 *
 * Nenhum dado de domínio trafega aqui — apps offline-first (arquétipo A) guardam local e usam o
 * central só nestes toques; apps com backend próprio também reusam esta amarração para os 3 públicos.
 * Tudo é **best-effort** (falha de rede nunca derruba a UI). Um único [HttpClient] (idealmente o
 * [createHttpClient] da lib) serve os três.
 *
 * O pacote é `core.central`, mas o artefato é o **`kmplib-central`** — pasta e pacote divergem de
 * propósito. O pacote não pode mudar: `br.com.codecacto.kmplib.core.central.CentralServices` está
 * escrito em 105 arquivos do portfólio. E o `kmplib-core` não pode hospedá-lo, porque ele amarra
 * `contact`, `developer` e `feedback`, que ficam acima da base — era esse o ciclo que impedia a
 * lib de virar módulos.
 *
 * Uso no bootstrap do app:
 * ```kotlin
 * CentralServices.initialize(
 *     CentralServicesConfig(
 *         projectSlug = AppConfig.projectSlug,
 *         httpClient = koinInject(),
 *         appVersion = AppConfig.appVersion,
 *     ),
 * )
 * ```
 * Quando o usuário logar/atualizar contato:
 * ```kotlin
 * CentralServices.updateUser(userId = uid, userEmail = email)
 * ```
 */
object CentralServices {

    @Volatile
    private var initialized = false

    /** `true` após a primeira [initialize] bem-sucedida no processo. */
    val isInitialized: Boolean get() = initialized

    /**
     * Inicializa (idempotente) os serviços centrais habilitados em [config]. Chamadas subsequentes
     * são no-op — chame uma vez por processo, no bootstrap do app.
     */
    fun initialize(config: CentralServicesConfig) {
        if (initialized) return
        initialized = true

        if (config.enableFeedback) {
            FeedbackService.initialize(
                FeedbackConfig(
                    projectSlug = config.projectSlug,
                    httpClient = config.httpClient,
                    appsApiBaseUrl = config.appsApiBaseUrl,
                    appVersion = config.appVersion,
                    userId = config.userId,
                    userEmail = config.userEmail,
                    contactPolicy = config.feedbackContactPolicy,
                    emailOnly = config.feedbackEmailOnly,
                ),
            )
        }

        if (config.enableContact) {
            ContactService.initialize(
                ContactConfig(
                    projectSlug = config.projectSlug,
                    httpClient = config.httpClient,
                    appsApiBaseUrl = config.appsApiBaseUrl,
                    source = config.contactSource ?: "${config.projectSlug}-app",
                    userEmail = config.userEmail,
                ),
            )
        }

        if (config.enableDeveloper) {
            DeveloperInfoService.initialize(
                DeveloperConfig(
                    httpClient = config.httpClient,
                    appsApiBaseUrl = config.appsApiBaseUrl,
                    projectSlug = config.projectSlug,
                ),
            )
        }

        if (config.enableAnnouncements) {
            AnnouncementService.initialize(
                AnnouncementConfig(
                    projectSlug = config.projectSlug,
                    httpClient = config.httpClient,
                    appsApiBaseUrl = config.appsApiBaseUrl,
                ),
            )
        }

        if (config.enablePresence) {
            AppPresence.initialize(
                AppPresenceConfig(
                    projectSlug = config.projectSlug,
                    httpClient = config.httpClient,
                    appsApiBaseUrl = config.appsApiBaseUrl,
                    payingProvider = config.presencePayingProvider,
                ),
                listenToForeground = listenToForegroundForPresence,
            )
        }

        initModalAndReview(config)
    }

    private fun initModalAndReview(config: CentralServicesConfig) {
        if (config.enableModalEvents) {
            ModalEvents.initialize(
                ModalEventsConfig(
                    projectSlug = config.projectSlug,
                    httpClient = config.httpClient,
                    appsApiBaseUrl = config.appsApiBaseUrl,
                    appVersion = config.appVersion.ifBlank { null },
                ),
            )
        }
        if (config.enableReviewConfig) {
            AppReviewService.initialize(
                AppReviewServiceConfig(
                    projectSlug = config.projectSlug,
                    httpClient = config.httpClient,
                    appsApiBaseUrl = config.appsApiBaseUrl,
                ),
            )
        }
    }

    /** Apenas para testes — `false` não registra o observador de primeiro plano da plataforma. */
    internal var listenToForegroundForPresence: Boolean = true

    /**
     * Propaga a identidade do usuário para os serviços que a usam como fallback de e-mail/uid
     * (feedback e contato). Seguro chamar antes ou depois de [initialize].
     */
    fun updateUser(userId: String = "", userEmail: String = "") {
        FeedbackService.updateUser(userId = userId, userEmail = userEmail)
        ContactService.updateUser(userEmail = userEmail)
    }

    /** Apenas para testes — reseta o estado de inicialização deste processo. */
    internal fun resetForTesting() {
        initialized = false
    }
}

/**
 * Configuração da [CentralServices.initialize].
 *
 * @property projectSlug slug do projeto no apps-api/admin (escopa feedback/contato).
 * @property httpClient cliente HTTP compartilhado (idealmente o `createHttpClient` da lib).
 * @property appVersion versão do app exibida junto do feedback (default vazio).
 * @property appsApiBaseUrl base pública do apps-api central (default oficial do ecossistema).
 * @property contactSource origem do lead de contato (default `"$projectSlug-app"` se `null`).
 * @property userId uid conhecido (fallback do feedback identificado; default vazio).
 * @property userEmail e-mail conhecido (fallback de feedback/contato; default vazio).
 * @property enableFeedback liga o [FeedbackService] (default `true`).
 * @property enableContact liga o [ContactService] (default `true`).
 * @property enableDeveloper liga o [DeveloperInfoService] (default `true`).
 * @property enableAnnouncements liga o [AnnouncementService] (default `true`; 2.295.0). Só faz
 *   requisição quando uma tela usa o `RemoteAnnouncementHost`/`rememberRemoteAnnouncements`.
 * @property enablePresence liga o [AppPresence] (default `true`; 2.326.0) — 1 POST por dia por
 *   instalação, sem dado pessoal nem identificador (vale também em app infantil).
 * @property presencePayingProvider "é pagante?" para o sinal de presença — `null` (default) manda
 *   `"pagante": null`. App que vende pela loja: `{ MonetizationManager.awaitPayingOrNull() }`.
 * @property enableModalEvents liga o [ModalEvents] (default `true`; 2.335.0) — estatística do
 *   comunicado e do pedido de avaliação; build de teste não envia, build de depuração vai `debug=true`.
 * @property enableReviewConfig liga o [AppReviewService] (default `true`; 2.335.0) — a regra do pedido
 *   de avaliação vem do Nexus.
 */
data class CentralServicesConfig(
    val projectSlug: String,
    val httpClient: HttpClient,
    val appVersion: String = "",
    val appsApiBaseUrl: String = DEFAULT_APPS_API_BASE_URL,
    val contactSource: String? = null,
    val userId: String = "",
    val userEmail: String = "",
    val enableFeedback: Boolean = true,
    val enableContact: Boolean = true,
    val enableDeveloper: Boolean = true,
    val enableAnnouncements: Boolean = true,
    val enablePresence: Boolean = true,
    val enableModalEvents: Boolean = true,
    val enableReviewConfig: Boolean = true,
    val presencePayingProvider: (suspend () -> Boolean?)? = null,
    /**
     * Canal obrigatório de retorno da `FeedbackScreen` pelo alcance do app (2.349.0):
     * `FeedbackContactPolicy.forStoreReach("GLOBAL")` = e-mail obrigatório. Sem declarar (2.403.0): pelo idioma
     * da tela, WhatsApp em pt-BR e e-mail nos outros.
     */
    val feedbackContactPolicy: FeedbackContactPolicy = FeedbackContactPolicy.forLanguage(),
    /**
     * Feedback só com e-mail, sem nome nem WhatsApp (2.403.0). `null` = ligado no modo infantil.
     * Ver `FeedbackConfig.emailOnly`.
     */
    val feedbackEmailOnly: Boolean? = null,
) {
    companion object {
        const val DEFAULT_APPS_API_BASE_URL: String = "https://apps-api.codecacto.com.br"
    }
}
