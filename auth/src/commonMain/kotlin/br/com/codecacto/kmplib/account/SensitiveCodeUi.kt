package br.com.codecacto.kmplib.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_back
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_continue
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_error_email_required
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_error_expired
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_error_invalid
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_error_locked
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_error_rate_limited
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_error_required
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_error_send_failed
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_label
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_resend
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_resend_in
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_sending
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_sent_generic
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_sent_to
import br.com.codecacto.kmplib.generated.resources.kmplib_sensitive_code_validity
import br.com.codecacto.kmplib.ui.components.DigitBoxField
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import kotlinx.coroutines.delay

/** Ids estáveis do passo do código (Maestro). */
object SensitiveCodeTestTags {
    const val PASSO: String = "codigo-email"
    const val ENVIADO_PARA: String = "codigo-email-enviado-para"
    const val CAMPO: String = "codigo-email-campo"
    const val BTN_REENVIAR: String = "codigo-email-btn-reenviar"
    const val ERRO_ENVIO: String = "codigo-email-erro-envio"
}

/**
 * Textos do passo do código. Default: [rememberSensitiveCodeTexts] (4 idiomas). Os que recebem número
 * são modelos com `%1$s`/`%1$d`, preenchidos na hora.
 */
data class SensitiveCodeTexts(
    val sentTo: (String) -> String,
    val sentGeneric: String,
    val sending: String,
    val label: String,
    val validity: (Int) -> String,
    val resend: String,
    val resendIn: (Int) -> String,
    val errorRequired: String,
    val errorInvalid: String,
    val errorExpired: String,
    val errorLocked: String,
    val errorEmailRequired: String,
    val errorRateLimited: String,
    val errorSendFailed: String,
    val back: String,
    val continueLabel: String,
) {
    /** A frase do erro do CAMPO. */
    fun fieldError(kind: SensitiveCodeErrorKind?): String? = when (kind) {
        SensitiveCodeErrorKind.REQUIRED -> errorRequired
        SensitiveCodeErrorKind.INVALID -> errorInvalid
        SensitiveCodeErrorKind.EXPIRED -> errorExpired
        SensitiveCodeErrorKind.LOCKED -> errorLocked
        else -> null
    }

    /** A frase da falha do PEDIDO. Sem e-mail e limite têm frase própria; o resto, a do servidor. */
    fun requestError(error: SensitiveCodeRequestError?): String? = when {
        error == null -> null
        error.kind == SensitiveCodeErrorKind.EMAIL_REQUIRED -> errorEmailRequired
        error.kind == SensitiveCodeErrorKind.RATE_LIMITED -> errorRateLimited
        else -> error.message ?: errorSendFailed
    }
}

/** [SensitiveCodeTexts] no idioma da tela. */
@Composable
fun rememberSensitiveCodeTexts(): SensitiveCodeTexts {
    val sentTo = kmpStringResource(Res.string.kmplib_sensitive_code_sent_to)
    val validity = kmpStringResource(Res.string.kmplib_sensitive_code_validity)
    val resendIn = kmpStringResource(Res.string.kmplib_sensitive_code_resend_in)
    return SensitiveCodeTexts(
        sentTo = { fillTemplate(sentTo, it) },
        sentGeneric = kmpStringResource(Res.string.kmplib_sensitive_code_sent_generic),
        sending = kmpStringResource(Res.string.kmplib_sensitive_code_sending),
        label = kmpStringResource(Res.string.kmplib_sensitive_code_label),
        validity = { fillTemplate(validity, it.toString()) },
        resend = kmpStringResource(Res.string.kmplib_sensitive_code_resend),
        resendIn = { fillTemplate(resendIn, it.toString()) },
        errorRequired = kmpStringResource(Res.string.kmplib_sensitive_code_error_required),
        errorInvalid = kmpStringResource(Res.string.kmplib_sensitive_code_error_invalid),
        errorExpired = kmpStringResource(Res.string.kmplib_sensitive_code_error_expired),
        errorLocked = kmpStringResource(Res.string.kmplib_sensitive_code_error_locked),
        errorEmailRequired = kmpStringResource(Res.string.kmplib_sensitive_code_error_email_required),
        errorRateLimited = kmpStringResource(Res.string.kmplib_sensitive_code_error_rate_limited),
        errorSendFailed = kmpStringResource(Res.string.kmplib_sensitive_code_error_send_failed),
        back = kmpStringResource(Res.string.kmplib_sensitive_code_back),
        continueLabel = kmpStringResource(Res.string.kmplib_sensitive_code_continue),
    )
}

/** Preenche `%1$s`/`%1$d`/`%s`/`%d` com [value]. Puro. */
internal fun fillTemplate(template: String, value: String): String =
    template.replace("%1\$s", value).replace("%1\$d", value).replace("%s", value).replace("%d", value)

/** Preenche `%1$s` e `%2$s`. Puro. */
internal fun fillTemplate2(template: String, first: String, second: String): String =
    template.replace("%1\$s", first).replace("%2\$s", second)

/**
 * O [SensitiveCodeController] da composição, preso ao escopo da tela. Use um por diálogo.
 */
@Composable
fun rememberSensitiveCodeController(
    repository: SensitiveCodeRepository,
    action: SensitiveAction,
): SensitiveCodeController {
    val scope = rememberCoroutineScope()
    return remember(repository, action) { SensitiveCodeController(repository, action, scope) }
}

/**
 * **O passo do código por e-mail** — "Enviamos um código para lo***@gmail.com", as 6 caixas (teclado
 * numérico, colar o código inteiro funciona), "Reenviar código" com contagem regressiva e o erro NO
 * campo (`EMAIL_CODE_INVALID/EXPIRED/LOCKED/REQUIRED`). A falha do pedido (sem e-mail, limite, rede)
 * aparece no lugar do envio. Vai dentro de um diálogo ou tela; quem pede o 1º código é quem chama
 * ([SensitiveCodeController.request]) — o `AccountDeletionDialog`/`DataResetDialog` já pedem.
 *
 * @param onDone o "Concluído" do teclado com os 6 dígitos (confirmar a ação). Completar o código
 *   NÃO confirma sozinho: a ação é destrutiva e pede o toque.
 */
@Composable
fun SensitiveCodeStep(
    controller: SensitiveCodeController,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    autoFocus: Boolean = true,
    texts: SensitiveCodeTexts = rememberSensitiveCodeTexts(),
    onDone: (() -> Unit)? = null,
) {
    val state by controller.state.collectAsState()
    var agora by remember { mutableLongStateOf(controller.now()) }
    // A contagem do reenvio anda de segundo em segundo só enquanto falta tempo.
    LaunchedEffect(state.resendAvailableAtMillis) {
        agora = controller.now()
        while (state.resendSecondsLeft(agora) > 0) {
            delay(1_000)
            agora = controller.now()
        }
    }
    val faltam = state.resendSecondsLeft(agora)
    val sent = state.sent

    Column(
        modifier = modifier.fillMaxWidth().testTag(SensitiveCodeTestTags.PASSO),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            state.isRequesting && sent == null -> {
                CircularProgressIndicator()
                Text(
                    text = texts.sending,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            sent != null -> Text(
                text = if (sent.sentTo.isNotBlank()) texts.sentTo(sent.sentTo) else texts.sentGeneric,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag(SensitiveCodeTestTags.ENVIADO_PARA),
            )
        }

        texts.requestError(state.requestError)?.let { erro ->
            Text(
                text = erro,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(SensitiveCodeTestTags.ERRO_ENVIO)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        if (sent != null) {
            DigitBoxField(
                value = state.code,
                onValueChange = controller::updateCode,
                length = SENSITIVE_CODE_LENGTH,
                label = texts.label,
                errorMessage = texts.fieldError(state.codeError),
                helperText = texts.validity((sent.expiresInSeconds / 60).coerceAtLeast(1)),
                enabled = enabled,
                autoFocus = autoFocus,
                // Nunca confirma sozinho ao completar: ação destrutiva só com o toque (ou o Concluído).
                keyboardActions = KeyboardActions(onDone = { if (onDone != null && controller.state.value.canSubmit) onDone() }),
                modifier = Modifier.testTag(SensitiveCodeTestTags.CAMPO),
            )
        }

        // Reenviar: também é a saída quando o 1º envio falhou (rede) ou o código venceu/esgotou.
        val semEmail = state.requestError?.kind == SensitiveCodeErrorKind.EMAIL_REQUIRED
        if (!semEmail && (sent != null || state.requestError != null)) {
            TextButton(
                onClick = { controller.request() },
                enabled = enabled && state.canRequest(agora),
                modifier = Modifier.heightIn(min = 48.dp).testTag(SensitiveCodeTestTags.BTN_REENVIAR),
            ) {
                Text(if (faltam > 0) texts.resendIn(faltam) else texts.resend)
            }
        }
    }
}
