package br.com.codecacto.kmplib.auth

import br.com.codecacto.kmplib.core.network.retryAfterMinutesForDisplay
import br.com.codecacto.kmplib.core.network.DefaultHttpClientJson
import io.ktor.client.HttpClient
import kotlinx.serialization.json.Json

/**
 * Configuração do cliente de **autenticação própria (own-auth)** — e-mail + senha contra um backend
 * REST que É o próprio IdP (sem Firebase). O `authBasePath` é configurável para o cliente servir
 * qualquer projeto CodeCacto (o piloto Meu Barbeiro usa `/v1/staff/auth`).
 *
 * @param httpClient cliente Ktor do app. **Não** precisa de `ContentNegotiation` — a (de)serialização
 *   é feita internamente com kotlinx-json a partir do texto cru (mesmo padrão de `RestConfig`/
 *   `DomainApiClient`). Use o `createHttpClient()` da lib (`expectSuccess=false`).
 * @param baseUrl base do backend, SEM barra final (ex.: `"https://meubarbeiro-api.codecacto.com.br"`).
 * @param authBasePath prefixo das rotas de auth, com barra inicial e SEM barra final
 *   (default `"/v1/staff/auth"`). As rotas finais são `$authBasePath/register`, `/login`, `/refresh`,
 *   `/logout`, `/password/forgot`, `/password/reset`.
 * @param refreshSkewSeconds margem (segundos) para o **refresh proativo**: o token é renovado quando
 *   falta menos que isto para expirar (default 60s), evitando enviar um access token quase-morto.
 * @param json instância kotlinx [Json] usada na (de)serialização (default tolerante da lib).
 * @param texts mensagens de erro. **Sem passar (ou `null`), a lib usa os próprios recursos no
 *   idioma da tela** (pt-BR, en, es, pt-PT — `loadOwnAuthTexts()`, 2.219.0), lidos a cada erro.
 *   Passando um objeto, é ele que vale, como antes.
 * @param diagnostics liga o **rastro de diagnóstico** do login no [AppLogger] (tag `OwnAuthApi`):
 *   rota chamada, status HTTP e o e-mail EXATO que o app enviou, com comprimento e os pontos de
 *   código dos caracteres não-ASCII — é assim que se enxerga espaço invisível, acento ou palavra
 *   trocada pelo corretor do teclado. **Nunca loga a senha** (só o comprimento).
 *   **Default `false`: isto imprime dado pessoal no log do aparelho.** Ligue apenas em build de
 *   debug (ex.: `diagnostics = isDebugBuild`), jamais em release.
 * @param codeMessage a frase do APP para um `code` do servidor, em maiúsculas (2.404.0), lida a cada erro —
 *   logo no idioma da tela. Vence a tradução da lib e a frase do servidor; `null` = segue o padrão. É onde
 *   entram os códigos do seu backend:
 *   `codeMessage = { if (it == "CPF_JA_CADASTRADO") getString(Res.string.cpf_em_uso) else null }`
 */
class OwnAuthConfig(
    val httpClient: HttpClient,
    baseUrl: String,
    authBasePath: String = DEFAULT_AUTH_BASE_PATH,
    val refreshSkewSeconds: Long = DEFAULT_REFRESH_SKEW_SECONDS,
    val json: Json = DefaultHttpClientJson,
    texts: OwnAuthTexts? = null,
    val diagnostics: Boolean = false,
    socialSuffix: String = DEFAULT_SOCIAL_SUFFIX,
    socialNonceSuffix: String = DEFAULT_SOCIAL_NONCE_SUFFIX,
    socialStartSuffix: String = DEFAULT_SOCIAL_START_SUFFIX,
    socialExchangeSuffix: String = DEFAULT_SOCIAL_EXCHANGE_SUFFIX,
    socialReauthStartSuffix: String = DEFAULT_SOCIAL_REAUTH_START_SUFFIX,
    socialReauthNonceSuffix: String = DEFAULT_SOCIAL_REAUTH_NONCE_SUFFIX,
    internal val codeMessage: (suspend (code: String) -> String?)? = null,
) {
    /**
     * As mensagens fixas: as que o app passou ou, sem elas, os defaults pt-BR. O fluxo em si usa
     * as do idioma da tela quando o app não passou nada — ver [customTexts].
     */
    val texts: OwnAuthTexts = texts ?: OwnAuthTexts()

    /** As mensagens que o APP passou, ou `null` — aí a lib lê as dela no idioma da tela. */
    internal val customTexts: OwnAuthTexts? = texts

    /** Base normalizada (sem barra final). */
    val baseUrl: String = baseUrl.trimEnd('/')

    /** Prefixo de auth normalizado (com barra inicial, sem barra final). */
    val authBasePath: String = "/" + authBasePath.trim('/')

    /** Sufixo de `POST .../social` (login social). Normalizado sem barras nas pontas. */
    val socialSuffix: String = socialSuffix.trim('/')

    /** Sufixo de `GET .../social/nonce` (emissão do nonce). Normalizado sem barras nas pontas. */
    val socialNonceSuffix: String = socialNonceSuffix.trim('/')

    /** Sufixo de `GET .../social/start` — abre o login social conduzido pelo backend. */
    val socialStartSuffix: String = socialStartSuffix.trim('/')

    /** Sufixo de `POST .../social/exchange` — troca o código do *deep link* pela sessão. */
    val socialExchangeSuffix: String = socialExchangeSuffix.trim('/')

    /** Sufixo de `POST .../social/reauth/start` (Bearer) — reautenticação pelo navegador (2.304.0). */
    val socialReauthStartSuffix: String = socialReauthStartSuffix.trim('/')

    /** Sufixo de `POST .../social/reauth/nonce` (Bearer) — nonce da reautenticação nativa (2.304.0). */
    val socialReauthNonceSuffix: String = socialReauthNonceSuffix.trim('/')

    init {
        // Sufixo em branco casaria com TODA rota no roteamento de erro (`"login".startsWith("")`),
        // e o 401 genérico do login por senha passaria a vazar a mensagem do servidor sob a regra do
        // social. Falha alto na construção, que é onde o erro é do programador e não do usuário.
        require(this.socialSuffix.isNotBlank()) { "socialSuffix não pode ser vazio" }
        require(this.socialNonceSuffix.isNotBlank()) { "socialNonceSuffix não pode ser vazio" }
    }

    internal fun url(suffix: String): String = baseUrl + authBasePath + "/" + suffix.trimStart('/')

    companion object {
        const val DEFAULT_AUTH_BASE_PATH: String = "/v1/staff/auth"
        const val DEFAULT_REFRESH_SKEW_SECONDS: Long = 60

        /** `POST {authBasePath}/social` — troca o `idToken` do provedor pelo par de tokens próprio. */
        const val DEFAULT_SOCIAL_SUFFIX: String = "social"

        /** `GET {authBasePath}/social/nonce` — nonce de uso único emitido pelo servidor. */
        const val DEFAULT_SOCIAL_NONCE_SUFFIX: String = "social/nonce"

        /**
         * `GET {authBasePath}/social/start` — o login social **conduzido pelo backend**.
         *
         * Esta URL não é chamada pelo cliente HTTP: ela é **aberta no navegador do sistema**, e o
         * backend responde com um redirecionamento para o provedor.
         */
        const val DEFAULT_SOCIAL_START_SUFFIX: String = "social/start"

        /** `POST {authBasePath}/social/exchange` — o código do *deep link* vira sessão. */
        const val DEFAULT_SOCIAL_EXCHANGE_SUFFIX: String = "social/exchange"

        /**
         * `POST {authBasePath}/social/reauth/start` (backlib ≥ 0.190.0) — com o Bearer da sessão,
         * devolve `{authorizationUrl}` da reautenticação pelo navegador. O `GET /social/start?reauth=1`
         * da 0.189.0 responde 400 (`REAUTH_START_REQUIRES_POST`): o navegador não manda `Authorization`
         * numa navegação de topo, e token na URL vazaria.
         */
        const val DEFAULT_SOCIAL_REAUTH_START_SUFFIX: String = "social/reauth/start"

        /** `POST {authBasePath}/social/reauth/nonce` (backlib ≥ 0.190.0) — nonce amarrado à conta. */
        const val DEFAULT_SOCIAL_REAUTH_NONCE_SUFFIX: String = "social/reauth/nonce"
    }
}

/** Mensagens de erro do fluxo own-auth (defaults pt-BR). */
data class OwnAuthTexts(
    val invalidCredentials: String = "E-mail ou senha incorretos.",
    val emailAlreadyInUse: String = "Este e-mail já está em uso.",
    /**
     * Só entra em cena se o servidor NÃO explicar o motivo — o `OwnAuthApi` prefere a mensagem do
     * backend, que sabe o mínimo real ("A senha deve ter ao menos 8 caracteres"). "Senha fraca" não
     * diz a ninguém o que corrigir.
     */
    val weakPassword: String = "A senha não atende aos requisitos mínimos.",
    val invalidResetToken: String = "Link de definição de senha inválido ou expirado.",
    val tooManyRequests: String = "Muitas tentativas. Tente novamente em instantes.",
    val network: String = "Sem conexão com o servidor.",
    val sessionExpired: String = "Sessão expirada. Entre novamente.",
    /**
     * Fallback quando o servidor recusa o `idToken` social sem explicar (nonce vencido/reusado,
     * `aud` inesperado, e-mail não verificado pelo provedor). Se o backend mandar `message`, é ela
     * que aparece — ela sabe o motivo real.
     */
    val socialRejected: String = "Não foi possível concluir o login com esta conta. Tente novamente.",
    /**
     * Erro de PROGRAMAÇÃO do app, não do usuário: pediu `signInWithGoogle` sem antes buscar o nonce
     * no servidor. Aparece explícito em vez de mandar um nonce inventado (que o servidor recusaria
     * com uma mensagem enganosa de credencial inválida).
     */
    val socialNonceMissing: String =
        "Nonce do servidor ausente: chame socialNonce() antes do login social (ou use signInWithSocial).",
    val server: (Int) -> String = { code -> "Erro do servidor ($code)." },
    val unsupported: String = "Operação não disponível para login por e-mail e senha.",
    /** Troca de senha com a sessão aberta: a senha ATUAL não confere (2.216.0). */
    val currentPasswordIncorrect: String = "Senha atual incorreta.",
    /**
     * Edição do perfil recusada sem frase do servidor (2.229.0). Quase nunca aparece: a backlib
     * explica o motivo (nome vazio/longo, usuário em uso) e é a frase dela que vai para o campo.
     */
    val profileRejected: String = "Não foi possível salvar as alterações do perfil.",
    /**
     * 429 **com prazo** (2.366.0): o servidor mandou `Retry-After`, e a frase diz em quantos minutos
     * tentar de novo. Recebe os minutos já arredondados para cima (mínimo 1 —
     * `retryAfterMinutesForDisplay`). Sem `Retry-After`, vale [tooManyRequests].
     */
    val tooManyRequestsRetryIn: (minutes: Long) -> String = { minutes ->
        if (minutes == 1L) {
            "Muitas tentativas. Tente de novo em 1 minuto."
        } else {
            "Muitas tentativas. Tente de novo em $minutes minutos."
        }
    },
) {
    /**
     * A frase do 429: com [retryAfterSeconds] conhecido, "Tente de novo em N minutos"
     * ([tooManyRequestsRetryIn]); sem ele, a frase sem prazo ([tooManyRequests]).
     */
    fun tooManyRequestsMessage(retryAfterSeconds: Long?): String =
        retryAfterSeconds?.let { tooManyRequestsRetryIn(retryAfterMinutesForDisplay(it)) } ?: tooManyRequests
}

/**
 * Exceção tipada do fluxo own-auth. [code] carrega o status HTTP (ou [OFFLINE_CODE] para falha de
 * transporte), o que permite ao gerenciador de token distinguir **4xx (fail-closed: derruba a sessão)**
 * de **erro de rede (transitório: preserva a sessão)**.
 */
sealed class OwnAuthException(
    /**
     * A frase para a tela (2.404.0): a do app ([OwnAuthConfig.codeMessage]) ou a da lib para o
     * [serverCode], no idioma da tela; código desconhecido, a do servidor; sem nada disso, a genérica.
     */
    override val message: String,
    val code: Int,
    /**
     * O `code` do envelope de erro (2.404.0) — compare com [OwnAuthErrorCodes]; `null` se o servidor não
     * mandou ou a falha nem chegou a ele.
     */
    open val serverCode: String? = null,
) : Exception(message) {
    class InvalidCredentials(message: String, serverCode: String? = null) :
        OwnAuthException(message, 401, serverCode)

    /**
     * 409. Quase sempre o e-mail; mas o servidor também responde 409 quando o conflito é outro (nome de
     * usuário, corrida no cadastro). Para marcar o campo de e-mail, confira [isEmailConflict].
     */
    class EmailAlreadyInUse(message: String, serverCode: String? = null) :
        OwnAuthException(message, 409, serverCode) {
        /** `false` quando o [serverCode] diz que o conflito não é do e-mail (2.404.0). */
        val isEmailConflict: Boolean get() = serverCode?.trim()?.uppercase() !in NOT_EMAIL_CONFLICTS

        private companion object {
            val NOT_EMAIL_CONFLICTS = setOf(
                OwnAuthErrorCodes.USERNAME_TAKEN,
                OwnAuthErrorCodes.CADASTRO_INDISPONIVEL,
                OwnAuthErrorCodes.SIGNUP_RACE,
                OwnAuthErrorCodes.USERNAME_UNAVAILABLE,
            )
        }
    }

    class WeakPassword(message: String, serverCode: String? = null) :
        OwnAuthException(message, 422, serverCode)
    class InvalidResetToken(message: String, serverCode: String? = null) :
        OwnAuthException(message, 400, serverCode)
    /**
     * 429 — excesso de tentativas.
     *
     * @property retryAfterSeconds quantos segundos o servidor mandou esperar, lido do cabeçalho
     *   `Retry-After` (segundos **ou** data HTTP, 2.366.0); `null` = o servidor não disse. Com ele, a
     *   [message] já vem com o prazo ("Tente de novo em 5 minutos"); para montar outra frase, use
     *   `retryAfterMinutesForDisplay(retryAfterSeconds)`.
     */
    class TooManyRequests(
        message: String,
        val retryAfterSeconds: Long? = null,
        serverCode: String? = null,
    ) : OwnAuthException(message, 429, serverCode)
    class Server(message: String, code: Int, serverCode: String? = null) :
        OwnAuthException(message, code, serverCode)
    class Network(message: String) : OwnAuthException(message, OFFLINE_CODE)
    class NotAuthenticated(message: String) : OwnAuthException(message, 401)
    class Unsupported(message: String) : OwnAuthException(message, -2)

    /**
     * **Edição do perfil recusada** pelo servidor (`PATCH {authBasePath}/me`, 2.229.0) — 400, 403,
     * 409 ou 422, com o envelope da backlib por inteiro.
     *
     * @property serverCode o `code` do envelope — compare com [OwnAuthErrorCodes]
     *   (`NOTHING_TO_UPDATE`, `PASSWORD_CHANGE_REQUIRED`, `USERNAME_CHANGE_DISABLED`,
     *   `USERNAME_TAKEN`); `null` se o servidor não mandou.
     * @property fieldErrors `details` do envelope: campo → frase. É o que põe o erro **no campo**
     *   (`fieldError("username")` = "Este nome de usuário já está em uso"), como manda a regra de
     *   formulário da fábrica, em vez de num banner solto.
     */
    class ProfileRejected(
        message: String,
        code: Int,
        override val serverCode: String? = null,
        val fieldErrors: Map<String, String> = emptyMap(),
    ) : OwnAuthException(message, code) {
        /** A frase do servidor para [field] (`"name"`, `"username"`), ou `null`. */
        fun fieldError(field: String): String? = fieldErrors[field]
    }

    /**
     * **Cadastro recusado por regra** (`POST {authBasePath}/register`, 2.376.0) — 400 ou 422 com
     * `code` próprio do servidor ou erro por campo, com o envelope da backlib por inteiro. Molde da
     * [ProfileRejected].
     *
     * Caso que motivou: "WhatsApp obrigatório no cadastro em pt-BR" — o app manda `idioma` e, sem
     * número, o backend responde `WHATSAPP_OBRIGATORIO` com `details.telefone`:
     * ```kotlin
     * service.registerWithPassword(nome, email, senha, aceitou, telefone, idioma = appLanguageTag())
     *     .onFailure { e ->
     *         val erroDoWhatsApp = (e as? OwnAuthException.RegisterRejected)?.fieldError("telefone")
     *     }
     * ```
     *
     * 400/422 **genérico** (sem `code` específico e sem `details` — a senha curta da backlib) continua
     * [WeakPassword], para não quebrar quem já trata esse caso.
     *
     * @property serverCode o `code` do envelope (ex.: [OwnAuthErrorCodes.WHATSAPP_OBRIGATORIO]), ou `null`.
     * @property fieldErrors `details` do envelope: campo → frase (`telefone`, `name`…).
     */
    class RegisterRejected(
        message: String,
        code: Int,
        override val serverCode: String? = null,
        val fieldErrors: Map<String, String> = emptyMap(),
    ) : OwnAuthException(message, code) {
        /** A frase do servidor para [field] (`"telefone"`, `"name"`), ou `null`. */
        fun fieldError(field: String): String? = fieldErrors[field]
    }

    /** `true` para 4xx (erro do cliente/credencial) — o refresh deve **fail-closed** (derrubar sessão). */
    val isClientError: Boolean get() = code in 400..499

    /** `true` para falha de transporte/sem-rede (transitório — nunca derruba a sessão). */
    val isNetwork: Boolean get() = code == OFFLINE_CODE

    companion object {
        /** Código sentinela de falha de transporte (não é status HTTP). */
        const val OFFLINE_CODE: Int = -1
    }
}

/**
 * Os `code` que a backlib-auth-local devolve no envelope de erro e que a tela precisa distinguir
 * (2.229.0). Constantes para o app não escrever a string na mão — é assim que um typo vira um `if`
 * que nunca casa.
 */
object OwnAuthErrorCodes {
    /** `PATCH /me` com corpo vazio (`{}`) — 400. */
    const val NOTHING_TO_UPDATE: String = "NOTHING_TO_UPDATE"

    /** Sessão ainda com a **senha temporária** — 403. Abra o `ForcePasswordChangeDialog`. */
    const val PASSWORD_CHANGE_REQUIRED: String = "PASSWORD_CHANGE_REQUIRED"

    /** O backend não deixa editar o nome de usuário (`usernameEditable = false`) — 403. */
    const val USERNAME_CHANGE_DISABLED: String = "USERNAME_CHANGE_DISABLED"

    /** Nome de usuário já em uso por outra conta — 409, com a frase em `details.username`. */
    const val USERNAME_TAKEN: String = "USERNAME_TAKEN"

    /** E-mail já cadastrado — 409 (2.404.0). */
    const val EMAIL_TAKEN: String = "EMAIL_TAKEN"

    /** Nome de usuário que não pode ser usado — 409 (2.404.0). */
    const val USERNAME_UNAVAILABLE: String = "USERNAME_UNAVAILABLE"

    /** O servidor não conseguiu concluir o cadastro agora; tentar de novo resolve — 409 (2.404.0). */
    const val CADASTRO_INDISPONIVEL: String = "CADASTRO_INDISPONIVEL"

    /** Duas entradas simultâneas criando a mesma conta social; tentar de novo resolve — 409 (2.404.0). */
    const val SIGNUP_RACE: String = "SIGNUP_RACE"

    /** Login social com e-mail que já tem conta por senha — 409 (2.404.0). */
    const val EMAIL_ALREADY_REGISTERED: String = "EMAIL_ALREADY_REGISTERED"

    /** O produto não aceita cadastro pelo app — 403 (2.404.0). */
    const val REGISTRATION_DISABLED: String = "REGISTRATION_DISABLED"

    /** Conta que ninguém altera pelo app (ex.: a de avaliação) — 403 (2.404.0). */
    const val ACCOUNT_PROTECTED: String = "ACCOUNT_PROTECTED"

    /** Sessão de suporte tentando o que é só da pessoa — 403 (2.404.0). */
    const val DELEGATED_SESSION_FORBIDDEN: String = "DELEGATED_SESSION_FORBIDDEN"

    /** Bloqueio por tentativas demais — 429 (2.404.0). Chega em [OwnAuthException.TooManyRequests]. */
    const val ACCOUNT_LOCKED: String = "ACCOUNT_LOCKED"

    /** Falta o segundo fator — 401 (2.404.0). */
    const val MFA_REQUIRED: String = "MFA_REQUIRED"

    /** Código do segundo fator recusado — 400 (2.404.0). */
    const val MFA_INVALID: String = "MFA_INVALID"

    /** A verificação do segundo fator venceu — 401 (2.404.0). */
    const val MFA_CHALLENGE_INVALID: String = "MFA_CHALLENGE_INVALID"

    /** Conta com exclusão pendente — 403 (2.404.0). */
    const val ACCOUNT_PENDING_DELETION: String = "ACCOUNT_PENDING_DELETION"

    /** Não há exclusão a desfazer — 404 (2.404.0). */
    const val ACCOUNT_DELETION_NOT_PENDING: String = "ACCOUNT_DELETION_NOT_PENDING"

    /** A palavra de confirmação não conferiu — 400 (2.404.0). */
    const val CONFIRMATION_REQUIRED: String = "CONFIRMATION_REQUIRED"

    /**
     * O e-mail com o código não saiu — 503 (2.404.0). Não quer dizer que nada mudou: o código pedido antes deixa
     * de valer. Ofereça pedir outro.
     */
    const val EMAIL_SEND_FAILED: String = "EMAIL_SEND_FAILED"

    /**
     * O `code` GENÉRICO da `ValidationException` da backlib (400). Sozinho, sem `details`, no
     * cadastro continua virando `WeakPassword` (2.376.0).
     */
    const val VALIDATION_ERROR: String = "VALIDATION_ERROR"

    /**
     * Cadastro em pt-BR sem WhatsApp (constituição, 16/nov/2026) — 400, com a frase em
     * `details.telefone`. Chega em `OwnAuthException.RegisterRejected` (2.376.0).
     */
    const val WHATSAPP_OBRIGATORIO: String = "WHATSAPP_OBRIGATORIO"
}
