package br.com.codecacto.kmplib.account

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.sync.rest.DomainApiClient
import br.com.codecacto.kmplib.sync.rest.DomainResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

// =====================================================================================================
// Código de 6 dígitos por e-mail para ação destrutiva (2.391.0) — padrão da fábrica de 06/dez/2026.
// Contrato: docs/tarefas/2026-12-06-zerar-dados-e-codigo-por-email.md (o mesmo da backlib e da weblib).
// =====================================================================================================

/** Quantos dígitos tem o código (contrato da fábrica). */
const val SENSITIVE_CODE_LENGTH: Int = 6

/**
 * A ação que o código autoriza — vai no corpo do `POST {me}/sensitive-code` (`{"acao": …}`). Um código
 * pedido para uma ação não vale para a outra.
 */
enum class SensitiveAction(val wire: String) {
    /** Excluir a conta (`EXCLUIR_CONTA`). */
    DELETE_ACCOUNT("EXCLUIR_CONTA"),

    /** Começar do zero (`ZERAR_DADOS`). */
    RESET_DATA("ZERAR_DADOS"),
}

/**
 * O código foi enviado (202).
 *
 * @property sentTo o e-mail mascarado que o servidor devolveu (`lo***@gmail.com`) — mostre como veio.
 * @property expiresInSeconds a validade do código (600 = 10 min).
 * @property resendInSeconds quanto esperar até poder pedir outro (60).
 */
data class SensitiveCodeSent(
    val sentTo: String,
    val expiresInSeconds: Int = DEFAULT_EXPIRES_SECONDS,
    val resendInSeconds: Int = DEFAULT_RESEND_SECONDS,
) {
    companion object {
        const val DEFAULT_EXPIRES_SECONDS: Int = 600
        const val DEFAULT_RESEND_SECONDS: Int = 60
    }
}

/** Os códigos de negócio do contrato (`{"code": …}` do envelope de erro da backlib). */
object SensitiveCodeErrorCodes {
    const val REQUIRED: String = "EMAIL_CODE_REQUIRED"
    const val INVALID: String = "EMAIL_CODE_INVALID"
    const val EXPIRED: String = "EMAIL_CODE_EXPIRED"
    const val LOCKED: String = "EMAIL_CODE_LOCKED"
    const val RATE_LIMITED: String = "EMAIL_CODE_RATE_LIMITED"
    const val EMAIL_REQUIRED: String = "EMAIL_REQUIRED"

    /** O campo de `details` com a espera do reenvio. */
    const val RESEND_DETAIL: String = "reenviarEmSegundos"
}

/**
 * O que deu errado com o código. Os quatro primeiros são **erro do campo** ([isFieldError]): vêm do
 * servidor ao USAR o código (400, `details.codigo`) e aparecem embaixo das caixas.
 */
enum class SensitiveCodeErrorKind(val serverCode: String) {
    /** Faltou o código. */
    REQUIRED(SensitiveCodeErrorCodes.REQUIRED),

    /** Código errado (conta tentativa). */
    INVALID(SensitiveCodeErrorCodes.INVALID),

    /** Venceu (10 min): peça outro. */
    EXPIRED(SensitiveCodeErrorCodes.EXPIRED),

    /** 5 erros: o código morreu, peça outro. */
    LOCKED(SensitiveCodeErrorCodes.LOCKED),

    /** Pediu códigos demais (429): espere o reenvio. */
    RATE_LIMITED(SensitiveCodeErrorCodes.RATE_LIMITED),

    /** A conta não tem e-mail que receba (409). */
    EMAIL_REQUIRED(SensitiveCodeErrorCodes.EMAIL_REQUIRED),
    ;

    /** `true` = a frase vai no campo do código. */
    val isFieldError: Boolean get() = this == REQUIRED || this == INVALID || this == EXPIRED || this == LOCKED

    /** `true` = o código atual não serve mais: só um código novo resolve (digitar de novo não). */
    val needsNewCode: Boolean get() = this == EXPIRED || this == LOCKED

    companion object {
        /** O tipo pelo código de negócio do servidor; `null` = não é erro de código. Puro. */
        fun fromServerCode(code: String?): SensitiveCodeErrorKind? =
            code?.trim()?.let { c -> entries.firstOrNull { it.serverCode.equals(c, ignoreCase = true) } }
    }
}

/**
 * Falha ao PEDIR o código (`POST {me}/sensitive-code`).
 *
 * @property kind [SensitiveCodeErrorKind.RATE_LIMITED], [SensitiveCodeErrorKind.EMAIL_REQUIRED] ou
 *   `null` (outra recusa — sessão de suporte 403, rede, servidor).
 * @property retryAfterSeconds a espera do 429 (`details.reenviarEmSegundos` ou `Retry-After`).
 * @property message a frase para a tela: a do código (conhecido, ou traduzido pelo app) no idioma da tela; numa
 *   recusa 4xx de código desconhecido, a do servidor; senão a local. No 503 a frase crua nunca aparece.
 */
class SensitiveCodeException(
    val httpCode: Int,
    message: String,
    val kind: SensitiveCodeErrorKind? = null,
    val serverCode: String? = null,
    val serverMessage: String? = null,
    val retryAfterSeconds: Long? = null,
) : Exception(accountDeletionUserMessage(httpCode, message, serverMessage, serverCode)) {
    /** `true` quando nem chegou ao servidor. */
    val isOffline: Boolean get() = httpCode == DomainResult.OFFLINE_CODE
}

/**
 * O erro de código que veio numa falha da AÇÃO (exclusão, zerar) ou do pedido do código — `null` se a
 * falha não é sobre o código. Lê o `serverCode` de [AccountDeletionRequestException],
 * [DataResetException] e [SensitiveCodeException]. Puro.
 */
fun Throwable.sensitiveCodeErrorKind(): SensitiveCodeErrorKind? = SensitiveCodeErrorKind.fromServerCode(
    when (this) {
        is SensitiveCodeException -> kind?.serverCode ?: serverCode
        is AccountDeletionRequestException -> serverCode
        is DataResetException -> serverCode
        else -> null
    },
)

/** Pede o código por e-mail. Nunca lança: tudo volta em [Result] ([SensitiveCodeException] na falha). */
fun interface SensitiveCodeRepository {
    suspend fun requestCode(action: SensitiveAction): Result<SensitiveCodeSent>
}

/**
 * [SensitiveCodeRepository] sobre o [DomainApiClient]: `POST {me}/sensitive-code` com
 * `{"acao": "EXCLUIR_CONTA"|"ZERAR_DADOS"}`. [mePath] = o mesmo `{me}` da exclusão de conta
 * (`/v1/me/data`; na casca-mobile, `/<slug>/v1/me/data`).
 */
class RestSensitiveCodeRepository(
    private val api: DomainApiClient,
    mePath: String = AccountDeletionPaths.DEFAULT_ME,
) : SensitiveCodeRepository {

    /** A rota completa do pedido. */
    val path: String = sensitiveCodePath(mePath)

    override suspend fun requestCode(action: SensitiveAction): Result<SensitiveCodeSent> =
        when (val r = api.postJson(path, sensitiveCodeRequestBody(action))) {
            is DomainResult.Success -> Result.success(parseSensitiveCodeSent(r.data) ?: SensitiveCodeSent(sentTo = ""))
            is DomainResult.Quota -> Result.failure(SensitiveCodeException(402, ""))
            is DomainResult.Error -> {
                // Só status e código de negócio no log: a frase pode citar o e-mail.
                AppLogger.w(TAG, "Pedido de código recusado: HTTP ${r.code} ${r.serverCode.orEmpty()}")
                val kind = SensitiveCodeErrorKind.fromServerCode(r.serverCode)
                Result.failure(
                    SensitiveCodeException(
                        httpCode = r.code,
                        message = r.message,
                        kind = kind,
                        serverCode = r.serverCode,
                        serverMessage = r.serverMessage,
                        retryAfterSeconds = r.details[SensitiveCodeErrorCodes.RESEND_DETAIL]?.trim()?.toLongOrNull()
                            ?: r.retryAfterSeconds,
                    ),
                )
            }
        }

    private companion object {
        const val TAG = "SensitiveCode"
    }
}

/** `{me}/sensitive-code`. Puro. */
internal fun sensitiveCodePath(mePath: String): String = "${mePath.trimEnd('/')}/sensitive-code"

/** `{"acao": "…"}`. Puro. */
internal fun sensitiveCodeRequestBody(action: SensitiveAction): String =
    JsonObject(mapOf("acao" to JsonPrimitive(action.wire))).toString()

/** Lê o 202 `{"enviadoPara", "expiraEmSegundos", "reenviarEmSegundos"}`; `null` se ilegível. Puro. */
internal fun parseSensitiveCodeSent(body: String): SensitiveCodeSent? = runCatching {
    val o = Json.parseToJsonElement(body).jsonObject
    SensitiveCodeSent(
        sentTo = o["enviadoPara"]?.jsonPrimitive?.contentOrNull.orEmpty(),
        expiresInSeconds = o["expiraEmSegundos"]?.jsonPrimitive?.intOrNull ?: SensitiveCodeSent.DEFAULT_EXPIRES_SECONDS,
        resendInSeconds = o["reenviarEmSegundos"]?.jsonPrimitive?.intOrNull ?: SensitiveCodeSent.DEFAULT_RESEND_SECONDS,
    )
}.getOrNull()

/** Só os algarismos, até [SENSITIVE_CODE_LENGTH] (colar "Seu código: 123456" funciona). Puro. */
fun sanitizeSensitiveCode(raw: String): String = raw.filter { it in '0'..'9' }.take(SENSITIVE_CODE_LENGTH)

// ------------------------------------------------------------------------------- estado do passo

/** Falha do PEDIDO do código (não do campo). */
data class SensitiveCodeRequestError(
    val kind: SensitiveCodeErrorKind? = null,
    val message: String? = null,
    val isOffline: Boolean = false,
)

/**
 * O passo do código, imutável. Leia-o pelo [SensitiveCodeController.state].
 *
 * @property sent o que o servidor disse no último envio; `null` = ainda não foi enviado.
 * @property code os algarismos digitados (só algarismos, até 6).
 * @property resendAvailableAtMillis a partir de quando dá para pedir outro (relógio do controller).
 * @property codeError o erro do CAMPO (servidor recusou o código ao usar).
 * @property requestError a falha do pedido (sem e-mail, limite, rede).
 */
data class SensitiveCodeState(
    val sent: SensitiveCodeSent? = null,
    val code: String = "",
    val isRequesting: Boolean = false,
    val resendAvailableAtMillis: Long = 0L,
    val codeError: SensitiveCodeErrorKind? = null,
    val requestError: SensitiveCodeRequestError? = null,
) {
    /** Os 6 algarismos foram digitados. */
    val isComplete: Boolean get() = code.length == SENSITIVE_CODE_LENGTH

    /** Dá para confirmar a ação: código enviado, completo e ainda válido aos olhos do servidor. */
    val canSubmit: Boolean get() = sent != null && isComplete && codeError?.needsNewCode != true && !isRequesting

    /** Segundos até poder reenviar (0 = já pode). */
    fun resendSecondsLeft(nowMillis: Long): Int =
        if (resendAvailableAtMillis <= nowMillis) 0 else ((resendAvailableAtMillis - nowMillis + 999) / 1000).toInt()

    /** Pode pedir (outro) código agora. */
    fun canRequest(nowMillis: Long): Boolean = !isRequesting && resendSecondsLeft(nowMillis) == 0
}

/**
 * **O passo do código por e-mail** — pedir, reenviar com contagem, digitar e marcar o erro no campo.
 * Lógica pura sobre um [StateFlow]; a tela é o `SensitiveCodeStep` (ou o `AccountDeletionDialog` /
 * `DataResetDialog`, que já o usam). Na composição: `rememberSensitiveCodeController(repo, ação)`.
 *
 * Depois de chamar a ação com o [SensitiveCodeState.code], passe a falha a [handleFailure]: se for do
 * código (`EMAIL_CODE_*`), ela vai para o campo e a função devolve `true` — não mostre de novo.
 *
 * @param clock relógio em ms (substituível no teste).
 */
@OptIn(ExperimentalTime::class)
class SensitiveCodeController(
    private val repository: SensitiveCodeRepository,
    val action: SensitiveAction,
    private val scope: CoroutineScope,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) {
    private val _state = MutableStateFlow(SensitiveCodeState())
    val state: StateFlow<SensitiveCodeState> = _state.asStateFlow()

    /** O relógio do controller (a tela usa o mesmo para a contagem). */
    fun now(): Long = clock()

    /**
     * Pede (ou reenvia) o código. Ignorado enquanto um pedido está em voo ou a contagem do reenvio
     * não terminou. Um código novo invalida o anterior no servidor: o campo se limpa.
     */
    fun request(): Job? {
        if (!_state.value.canRequest(clock())) return null
        _state.update { it.copy(isRequesting = true, requestError = null) }
        return scope.launch {
            val r = repository.requestCode(action)
            val agora = clock()
            r.onSuccess { sent ->
                _state.update {
                    it.copy(
                        sent = sent,
                        code = "",
                        isRequesting = false,
                        codeError = null,
                        requestError = null,
                        resendAvailableAtMillis = agora + sent.resendInSeconds.coerceAtLeast(0) * 1000L,
                    )
                }
            }.onFailure { e ->
                val ex = e as? SensitiveCodeException
                val espera = ex?.retryAfterSeconds?.takeIf { ex.kind == SensitiveCodeErrorKind.RATE_LIMITED }
                _state.update {
                    it.copy(
                        isRequesting = false,
                        requestError = SensitiveCodeRequestError(
                            kind = ex?.kind,
                            message = e.message?.takeIf(String::isNotBlank),
                            isOffline = ex?.isOffline == true,
                        ),
                        resendAvailableAtMillis = if (espera != null) agora + espera * 1000L else it.resendAvailableAtMillis,
                    )
                }
            }
        }
    }

    /** A pessoa digitou/colou: só algarismos, até 6. Limpa o erro que digitar resolve. */
    fun updateCode(raw: String) {
        val limpo = sanitizeSensitiveCode(raw)
        _state.update {
            if (limpo == it.code) it else it.copy(code = limpo, codeError = it.codeError?.takeIf { e -> e.needsNewCode })
        }
    }

    /** `true` se [error] era do código (foi para o campo); `false` = mostre a frase você mesmo. */
    fun handleFailure(error: Throwable): Boolean {
        val kind = error.sensitiveCodeErrorKind() ?: return false
        if (kind.isFieldError) {
            _state.update { it.copy(codeError = kind) }
            return true
        }
        _state.update {
            it.copy(requestError = SensitiveCodeRequestError(kind = kind, message = error.message?.takeIf(String::isNotBlank)))
        }
        return true
    }

    /** Volta ao começo (diálogo fechado). Não cancela o código no servidor (ele vence sozinho). */
    fun reset() {
        _state.value = SensitiveCodeState()
    }
}
