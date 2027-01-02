package br.com.codecacto.kmplib.observability

import io.sentry.kotlin.multiplatform.Sentry
import io.sentry.kotlin.multiplatform.SentryLevel
import io.sentry.kotlin.multiplatform.SentryOptions
import io.sentry.kotlin.multiplatform.protocol.Breadcrumb
import io.sentry.kotlin.multiplatform.protocol.User

/**
 * Implementação de [CrashReporter] sobre o `sentry-kotlin-multiplatform` (padrão-ouro).
 *
 * **Thin wrapper:** delega direto à API oficial do Sentry KMP — a única lógica própria é
 * mapear a [CrashReporterConfig] para as `SentryOptions` e travar a política de privacidade/
 * compatibilidade com o GlitchTip (sem PII, sem tracing, sem session/replay/attachments).
 *
 * A API do Sentry KMP é 100% `commonMain`: no Android delega ao Sentry Android SDK e no iOS ao
 * Sentry Cocoa SDK (via cinterop do próprio artefato) — por isso NÃO há `expect/actual` aqui.
 * O `Sentry.init { }` sem `Context` no Android obtém o contexto via `ContentProvider` do SDK.
 */
internal class SentryCrashReporter : CrashReporter {

    /** Guarda se o SDK foi inicializado de fato — quando `false`, tudo é no-op. */
    private var active: Boolean = false

    /** Usuário do escopo: só id opaco, guardado antes do `init` e seguindo a sessão (2.364.0). */
    private val user = CrashUserBinding { id ->
        if (id == null) {
            Sentry.setUser(null)
        } else {
            // SÓ id opaco — jamais e-mail/username/nome/CPF (LGPD).
            val sentryUser = User()
            sentryUser.id = id
            Sentry.setUser(sentryUser)
        }
    }

    override val isActive: Boolean get() = active

    override fun init(config: CrashReporterConfig) {
        // Antes de tudo, e mesmo sem DSN: a exceção não tratada vai ao log do aparelho no iOS (2.290.0,
        // GAP-IOS-UNCAUGHT-LOG-01). Instalado ANTES do `Sentry.init`, que encadeia o gancho dele por cima.
        ensureUncaughtExceptionLoggerInstalled()

        // enabled=false OU DSN em branco => no-op (debug local sem DSN configurado).
        if (!config.enabled || config.dsn.isBlank()) {
            active = false
            user.deactivate()
            return
        }

        Sentry.init { options ->
            options.applyCrashReporterPolicy(config)

            /*
             * Traduz a tag reservada `_fingerprint` no fingerprint DE VERDADE do evento.
             *
             * Por que passar por uma tag em vez de setar direto no `captureMessage`: o `Scope` do
             * `sentry-kotlin-multiplatform` (conferido até a 0.27.0) expõe tag, contexto, user,
             * level e breadcrumb — e NÃO expõe fingerprint. Quem expõe é o `SentryEvent`, e o único
             * ponto comum (Android + iOS) em que se alcança o evento antes do envio é o
             * `beforeSend`. É a via oficial do próprio Sentry para agrupar; não é contorno.
             *
             * Guardar o valor numa variável do reporter em vez da tag seria mais direto e ERRADO: o
             * `beforeSend` roda fora da chamada, e dois alertas simultâneos leriam o valor um do
             * outro. Na tag, o dado viaja DENTRO do evento — não há corrida possível.
             *
             * A tag é removida depois de traduzida: ela é transporte, não informação para quem lê o
             * painel.
             */
            options.beforeSend = { event ->
                event.getTag(TAG_FINGERPRINT)?.let { bruto ->
                    val partes = bruto.split(SEPARADOR_FINGERPRINT).filter { it.isNotBlank() }
                    if (partes.isNotEmpty()) event.fingerprint = partes.toMutableList()
                    event.removeTag(TAG_FINGERPRINT)
                }
                // `null` = o SDK não envia (robô do Google Play; ver StoreRobotNoise.kt).
                if (isStoreRobotNoise(event.exceptions.mapNotNull { it.value })) null else event
            }
        }
        active = true
        // Depois do `Sentry.init`: aplica o `setUser` pedido antes dele e passa a seguir a conta
        // logada publicada pela sessão (own-auth / Firebase) — regra de 14/nov/2026.
        user.activate(follow = config.followSignedInAccount)
    }

    override fun captureException(throwable: Throwable, tags: Map<String, String>) {
        if (!active) return
        if (tags.isEmpty()) {
            Sentry.captureException(throwable)
        } else {
            Sentry.captureException(throwable) { scope ->
                tags.forEach { (key, value) -> scope.setTag(key, value) }
            }
        }
    }

    override fun captureMessage(
        message: String,
        level: CrashLevel,
        tags: Map<String, String>,
        fingerprint: List<String>,
    ) {
        if (!active) return
        Sentry.captureMessage(message) { scope ->
            scope.level = level.toSentryLevel()
            tags.forEach { (key, value) -> scope.setTag(key, value) }
            // Lista vazia NÃO é passada: `fingerprints = emptyList()` não é "sem fingerprint" para o
            // servidor — é um fingerprint vazio, e todo evento cairia na MESMA issue.
            // Vai como tag e o `beforeSend` a converte em fingerprint (ver o KDoc lá em cima).
            if (fingerprint.isNotEmpty()) {
                scope.setTag(TAG_FINGERPRINT, fingerprint.joinToString(SEPARADOR_FINGERPRINT))
            }
        }
    }

    override fun addBreadcrumb(message: String, category: String?, level: CrashLevel) {
        if (!active) return
        val crumb = Breadcrumb()
        crumb.message = message
        crumb.level = level.toSentryLevel()
        if (category != null) crumb.category = category
        Sentry.addBreadcrumb(crumb)
    }

    override fun setUser(id: String?) {
        // Guardado mesmo inativo: aplicado no `init` (até a 2.363.0 o pedido se perdia).
        user.set(id)
    }

    override fun clearUser() {
        user.set(null)
    }

    override fun setTag(key: String, value: String) {
        if (!active) return
        Sentry.configureScope { scope -> scope.setTag(key, value) }
    }

    private companion object {
        /**
         * Tag reservada que carrega o fingerprint do `Scope` até o `beforeSend`. O underscore marca
         * que é transporte interno da lib, não informação de produto — e o `beforeSend` a remove
         * antes do evento sair.
         */
        const val TAG_FINGERPRINT = "_fingerprint"

        /** `|` não aparece em slug de alerta (todos são `a-z_`), então nunca parte um termo ao meio. */
        const val SEPARADOR_FINGERPRINT = "|"
    }
}

/**
 * A política da casa sobre as `SentryOptions` — o que vale para TODO app, além do DSN/ambiente/release
 * que vêm da [config]. Separada do `Sentry.init` para ser provada em teste de unidade (o `init` toca o
 * SDK nativo; montar as opções, não).
 */
internal fun SentryOptions.applyCrashReporterPolicy(config: CrashReporterConfig) {
    dsn = config.dsn
    environment = config.environment
    release = config.release

    // LGPD — NUNCA enviar PII (IP, dados pessoais). Default false; travado na config.
    sendDefaultPii = config.sendDefaultPii

    // Performance/tracing OFF — o GlitchTip não suporta bem transações.
    tracesSampleRate = config.tracesSampleRate

    // GlitchTip ignora envelopes de sessão — desligar o auto session tracking.
    enableAutoSessionTracking = false

    // Sem session replay / screenshots / view hierarchy: o GlitchTip só entende
    // erros/mensagens/breadcrumbs/tags/user/release/environment.
    attachScreenshot = false
    attachViewHierarchy = false

    /*
     * iOS: exceção de Kotlin não tratada tem de chegar como EXCEÇÃO DE KOTLIN.
     *
     * O Kotlin/Native lança exceção por dentro como exceção de C++ (`ExceptionObjHolderImpl`). Num
     * app Compose, quase todo código roda dentro de um callback chamado pelo UIKit; quando a exceção
     * escapa dali, o monitor de C++ do Sentry Cocoa a vê primeiro e grava o crash como
     * `C++ Exception: N12_GLOBAL__N_122ExceptionObjHolderImplE` — sem tipo, sem mensagem, sem pilha
     * de Kotlin (issue 444 do projeto 25 no GlitchTip; a saída do app só trazia
     * `libc++abi: terminate_handler unexpectedly returned`). O gancho de exceção não tratada do
     * próprio sentry-kmp, que sabe transformar o `Throwable` em relatório com tipo, mensagem,
     * causas e pilha, nem chega a rodar.
     *
     * A recomendação do sentry-kotlin-multiplatform para Compose Multiplatform (CHANGELOG 0.27.0,
     * #554) é desligar esse monitor. NÃO se perde o crash nativo: Mach exception, sinal (o
     * `abort()` de um C++ de verdade chega como SIGABRT) e NSException continuam monitorados — só
     * deixa de existir o relatório que carimba "C++ Exception" em cima de exceção de Kotlin.
     * No Android a opção não tem efeito (lá a exceção de Kotlin é exceção da JVM).
     */
    enableUnhandledCppExceptionMonitoring = false
}

/** Mapeamento [CrashLevel] -> `SentryLevel` do Sentry KMP. */
internal fun CrashLevel.toSentryLevel(): SentryLevel = when (this) {
    CrashLevel.Debug -> SentryLevel.DEBUG
    CrashLevel.Info -> SentryLevel.INFO
    CrashLevel.Warning -> SentryLevel.WARNING
    CrashLevel.Error -> SentryLevel.ERROR
    CrashLevel.Fatal -> SentryLevel.FATAL
}

/**
 * Cria a implementação padrão do [CrashReporter] (Sentry/GlitchTip).
 * O app inicializa via [CrashReporter.init] passando a [CrashReporterConfig].
 */
fun createCrashReporter(): CrashReporter = SentryCrashReporter()
