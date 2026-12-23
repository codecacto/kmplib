package br.com.codecacto.kmplib.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.codecacto.kmplib.core.locale.DateSkeletons
import br.com.codecacto.kmplib.core.locale.RegionalFormat
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_cancel
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_cancel_failed
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_cancel_unconfirmed
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_canceling
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_confirm
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_confirm_no
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_confirm_yes
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_item
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_kept
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_not_confirmed
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_nothing_to_cancel
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_paid_until
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_retry
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_retrying
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_stopped
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_stopping
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_stops_with_request
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_store
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_store_maybe
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_unavailable
import br.com.codecacto.kmplib.generated.resources.kmplib_account_renewal_unread
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_manage
import br.com.codecacto.kmplib.platform.getUrlLauncher
import br.com.codecacto.kmplib.ui.locale.kmpStringResource

/** Ids estáveis do aviso da renovação (Maestro). Com mais de uma assinatura, valem para a primeira que os tiver. */
object AccountRenewalTestTags {
    const val AVISO: String = "conta-exclusao-renovacao"
    const val BTN_CANCELAR: String = "conta-exclusao-renovacao-btn-cancelar"
    const val BTN_CONFIRMAR: String = "conta-exclusao-renovacao-btn-confirmar"
    const val BTN_VOLTAR: String = "conta-exclusao-renovacao-btn-voltar"
    const val BTN_GERENCIAR: String = "conta-exclusao-renovacao-btn-gerenciar"
    const val BTN_CONSULTAR: String = "conta-exclusao-renovacao-btn-consultar"
}

/** Textos do aviso da renovação. Default: [rememberAccountRenewalTexts] (4 idiomas). Nunca cite o nome de uma loja. */
data class AccountRenewalTexts(
    val cancel: String,
    val confirm: String,
    val confirmYes: String,
    val confirmNo: String,
    val canceling: String,
    val stopping: String,
    val stopped: String,
    val stopsWithRequest: String,
    val nothingToCancel: String,
    val notConfirmed: String,
    val cancelFailed: String,
    /** A resposta do cancelamento não chegou: não se diz que cancelou nem que falhou. */
    val cancelUnconfirmed: String,
    /** Assinatura da loja: não para com a exclusão, e só quem assinou cancela. */
    val store: String,
    /** Não deu para saber se é da loja. */
    val storeMaybe: String,
    val manage: String,
    val kept: String,
    val unavailable: String,
    val unread: String,
    val retry: String,
    val retrying: String,
    /** Nome de cada uma quando há mais de uma. */
    val item: (Int) -> String,
    val paidUntil: (String) -> String,
)

/** [AccountRenewalTexts] no idioma da tela. */
@Composable
fun rememberAccountRenewalTexts(): AccountRenewalTexts {
    val item = kmpStringResource(Res.string.kmplib_account_renewal_item)
    val pagoAte = kmpStringResource(Res.string.kmplib_account_renewal_paid_until)
    return AccountRenewalTexts(
        cancel = kmpStringResource(Res.string.kmplib_account_renewal_cancel),
        confirm = kmpStringResource(Res.string.kmplib_account_renewal_confirm),
        confirmYes = kmpStringResource(Res.string.kmplib_account_renewal_confirm_yes),
        confirmNo = kmpStringResource(Res.string.kmplib_account_renewal_confirm_no),
        canceling = kmpStringResource(Res.string.kmplib_account_renewal_canceling),
        stopping = kmpStringResource(Res.string.kmplib_account_renewal_stopping),
        stopped = kmpStringResource(Res.string.kmplib_account_renewal_stopped),
        stopsWithRequest = kmpStringResource(Res.string.kmplib_account_renewal_stops_with_request),
        nothingToCancel = kmpStringResource(Res.string.kmplib_account_renewal_nothing_to_cancel),
        notConfirmed = kmpStringResource(Res.string.kmplib_account_renewal_not_confirmed),
        cancelFailed = kmpStringResource(Res.string.kmplib_account_renewal_cancel_failed),
        cancelUnconfirmed = kmpStringResource(Res.string.kmplib_account_renewal_cancel_unconfirmed),
        store = kmpStringResource(Res.string.kmplib_account_renewal_store),
        storeMaybe = kmpStringResource(Res.string.kmplib_account_renewal_store_maybe),
        manage = kmpStringResource(Res.string.kmplib_paywall_manage),
        kept = kmpStringResource(Res.string.kmplib_account_renewal_kept),
        unavailable = kmpStringResource(Res.string.kmplib_account_renewal_unavailable),
        unread = kmpStringResource(Res.string.kmplib_account_renewal_unread),
        retry = kmpStringResource(Res.string.kmplib_account_renewal_retry),
        retrying = kmpStringResource(Res.string.kmplib_account_renewal_retrying),
        item = { fillDaysTemplate(item, it) },
        paidUntil = { pagoAte.replace("%1\$s", it) },
    )
}

/** O [AccountRenewalController] da composição, para o diálogo do pedido. Um por diálogo. */
@Composable
fun rememberAccountRenewalController(repository: AccountRenewalRepository): AccountRenewalController {
    val scope = rememberCoroutineScope()
    return remember(repository) { AccountRenewalController(repository, scope) }
}

/**
 * O aviso da renovação: a situação de cada assinatura, "Cancelar a renovação da assinatura" (cartão, com pergunta antes) e
 * "Gerenciar assinatura" (loja do aparelho). Enquanto consulta, e quando não há nada a dizer, não desenha nada.
 *
 * @param beforeRequest no diálogo do pedido: sem botão de cancelar, porque o pedido já para a renovação no cartão.
 * @param enabled `false` = outra ação da tela em andamento.
 * @param onManageSubscription abre as assinaturas da loja do aparelho. `null` = sem o botão (app de computador).
 */
@Composable
fun AccountRenewalNotice(
    controller: AccountRenewalController,
    modifier: Modifier = Modifier,
    beforeRequest: Boolean = false,
    enabled: Boolean = true,
    texts: AccountRenewalTexts = rememberAccountRenewalTexts(),
    onManageSubscription: (() -> Unit)? = { getUrlLauncher().openSubscriptionManagement() },
) {
    val state by controller.state.collectAsState()
    val linhas = accountRenewalRowsOf(state, beforeRequest)
    if (linhas.isEmpty() && !state.isUnread) return
    val varias = state.renewals.orEmpty().size > 1
    val livre = enabled && !state.isCanceling && !state.isReading

    Column(
        modifier = modifier.fillMaxWidth().testTag(AccountRenewalTestTags.AVISO),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HorizontalDivider()
        linhas.forEach { linha ->
            if (varias) Frase(texts.item(linha.number), titulo = true)
            linha.renewal.accessUntil?.takeIf { varias }?.let(::parseIsoMillis)?.let {
                Frase(texts.paidUntil(RegionalFormat.formatDateTime(it, DateSkeletons.SHORT)))
            }
            linha.status?.let { Frase(texts.statusOf(it), viva = true) }
            if (linha.store) Frase(texts.store)
            if (linha.kept) Frase(texts.kept)
            if (linha.unavailable) Frase(texts.unavailable)
            if (linha.storeMaybe) Frase(texts.storeMaybe)
            when (linha.error) {
                AccountRenewalCancelError.FAILED -> Frase(texts.cancelFailed, erro = true, viva = true)
                AccountRenewalCancelError.UNCONFIRMED -> Frase(texts.cancelUnconfirmed, erro = true, viva = true)
                AccountRenewalCancelError.KEPT_BY_OTHER -> if (!linha.kept) Frase(texts.kept, erro = true, viva = true)
                null -> Unit
            }
            if (linha.offersCancel && state.confirmingKey == linha.key) {
                Frase(texts.confirm)
                Botao(
                    texto = if (state.isCanceling) texts.canceling else texts.confirmYes,
                    onClick = controller::confirmCancel,
                    enabled = livre,
                    tag = AccountRenewalTestTags.BTN_CONFIRMAR,
                    cor = MaterialTheme.colorScheme.error,
                )
                TextButton(
                    onClick = controller::dismissCancel,
                    enabled = !state.isCanceling,
                    modifier = Modifier.heightIn(min = 48.dp).testTag(AccountRenewalTestTags.BTN_VOLTAR),
                ) { Text(texts.confirmNo) }
            } else if (linha.offersCancel) {
                Botao(texts.cancel, { controller.askCancel(linha.key) }, livre, AccountRenewalTestTags.BTN_CANCELAR)
            }
        }
        if (state.isUnread) {
            Frase(texts.unread, viva = true)
            Frase(texts.storeMaybe)
        }
        // Um botão só, mesmo com várias: a loja mostra todas as assinaturas da pessoa.
        if (onManageSubscription != null && (state.isUnread || linhas.any { it.store || it.storeMaybe })) {
            Botao(texts.manage, onManageSubscription, enabled, AccountRenewalTestTags.BTN_GERENCIAR)
        }
        if (state.isUnread || linhas.any { it.offersRetry }) {
            Botao(if (state.isReading) texts.retrying else texts.retry, controller::retry, livre, AccountRenewalTestTags.BTN_CONSULTAR)
        }
    }
}

private fun AccountRenewalTexts.statusOf(linha: AccountRenewalStatusLine): String = when (linha) {
    AccountRenewalStatusLine.STOPPING -> stopping
    AccountRenewalStatusLine.STOPPED -> stopped
    AccountRenewalStatusLine.NOTHING_TO_CANCEL -> nothingToCancel
    AccountRenewalStatusLine.NOT_CONFIRMED -> notConfirmed
    AccountRenewalStatusLine.STOPS_WITH_REQUEST -> stopsWithRequest
    AccountRenewalStatusLine.UNREAD -> unread
}

@Composable
private fun Frase(texto: String, titulo: Boolean = false, erro: Boolean = false, viva: Boolean = false) {
    Text(
        text = texto,
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = if (titulo) FontWeight.SemiBold else null,
        color = when {
            erro -> MaterialTheme.colorScheme.error
            titulo -> MaterialTheme.colorScheme.onSurface
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        textAlign = TextAlign.Center,
        modifier = Modifier.fillMaxWidth()
            .then(if (viva) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier),
    )
}

/** Contorno que cresce com o texto: "Cancelar a renovação da assinatura" passa de uma linha em tela estreita. */
@Composable
private fun Botao(
    texto: String,
    onClick: () -> Unit,
    enabled: Boolean,
    tag: String,
    cor: Color = MaterialTheme.colorScheme.primary,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.outlinedButtonColors(contentColor = cor),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag),
    ) {
        Text(texto, textAlign = TextAlign.Center)
    }
}
