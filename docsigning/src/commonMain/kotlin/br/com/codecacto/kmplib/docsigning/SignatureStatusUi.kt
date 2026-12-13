package br.com.codecacto.kmplib.docsigning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.EventBusy
import androidx.compose.material.icons.outlined.HighlightOff
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import br.com.codecacto.kmplib.core.locale.RegionalFormat
import br.com.codecacto.kmplib.ui.components.AppAlertDialog
import br.com.codecacto.kmplib.ui.components.AppButton
import br.com.codecacto.kmplib.ui.components.AppOutlinedButton
import br.com.codecacto.kmplib.ui.components.StatusChip
import br.com.codecacto.kmplib.ui.components.StatusTone
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

/** O tom do selo de cada situação (a cor sai do tema pelo `statusToneColor`, nunca de um hex). */
val SignatureStatus.tone: StatusTone
    get() = when (this) {
        SignatureStatus.PENDING -> StatusTone.WARNING
        SignatureStatus.SIGNED -> StatusTone.SUCCESS
        SignatureStatus.REFUSED -> StatusTone.DANGER
        SignatureStatus.EXPIRED, SignatureStatus.REVOKED, SignatureStatus.UNKNOWN -> StatusTone.NEUTRAL
    }

/** O ícone do selo de cada situação (a cor não é o único sinal: daltonismo e tela em preto e branco). */
val SignatureStatus.icon: ImageVector
    get() = when (this) {
        SignatureStatus.PENDING -> Icons.Outlined.Schedule
        SignatureStatus.SIGNED -> Icons.Outlined.CheckCircle
        SignatureStatus.REFUSED -> Icons.Outlined.HighlightOff
        SignatureStatus.EXPIRED -> Icons.Outlined.EventBusy
        SignatureStatus.REVOKED -> Icons.Outlined.LinkOff
        SignatureStatus.UNKNOWN -> Icons.AutoMirrored.Outlined.HelpOutline
    }

/** Ids de automação (Maestro) do selo e do cartão. */
object SignatureTestTags {
    /** O selo; o id leva a situação: `assinatura-selo-signed`. */
    const val CHIP_PREFIX = "assinatura-selo"
    const val CARD = "assinatura-cartao"
    const val VIEW_SIGNED = "assinatura-btn-ver-assinado"
    const val VIEW_ORIGINAL = "assinatura-btn-ver-original"
    const val RESEND = "assinatura-btn-reenviar"
    const val REVOKE = "assinatura-btn-cancelar-link"
    const val REFUSAL_REASON = "assinatura-motivo"

    fun chip(status: SignatureStatus): String = "$CHIP_PREFIX-${status.name.lowercase()}"

    fun action(action: SignatureAction): String = when (action) {
        SignatureAction.VIEW_SIGNED -> VIEW_SIGNED
        SignatureAction.VIEW_ORIGINAL -> VIEW_ORIGINAL
        SignatureAction.RESEND -> RESEND
        SignatureAction.REVOKE -> REVOKE
    }
}

/**
 * Selo da situação: Aguardando assinatura · Assinado · Recusado · Vencido · Cancelado — para a linha da lista e o
 * cabeçalho do detalhe. Sobre o `StatusChip` da lib (contraste AA, ícone + texto).
 *
 * Na lista, passe a situação EFETIVA (`summary.effectiveStatus(agora)`) ou use a sobrecarga com o [SignatureSummary],
 * para o link vencido não aparecer como "Aguardando".
 */
@Composable
fun SignatureStatusChip(
    status: SignatureStatus,
    modifier: Modifier = Modifier,
    texts: SignatureTexts = rememberSignatureTexts(),
) {
    StatusChip(
        label = texts.statusLabel(status),
        tone = status.tone,
        icon = status.icon,
        modifier = modifier.testTag(SignatureTestTags.chip(status)),
    )
}

/** [SignatureStatusChip] do resumo, já com a situação efetiva no instante [nowMillis]. */
@Composable
fun SignatureStatusChip(
    summary: SignatureSummary,
    modifier: Modifier = Modifier,
    texts: SignatureTexts = rememberSignatureTexts(),
    nowMillis: Long = Clock.System.now().toEpochMilliseconds(),
) = SignatureStatusChip(summary.effectiveStatus(nowMillis), modifier, texts)

/** Uma linha "rótulo: valor" do [SignatureStatusCard] (pura, para teste e para a tela própria do app). */
data class SignatureDetailLine(val label: String, val value: String, val testTag: String? = null)

/**
 * As linhas do cartão, na ordem: enviado em; vence em (aguardando) ou venceu em (vencido); aberto em / ainda não
 * aberto (aguardando); assinado em; recusado em + motivo. Instantes no fuso [timeZone], formato da região do aparelho
 * ([formatInstant] troca, para teste).
 */
fun signatureDetailLines(
    summary: SignatureSummary,
    texts: SignatureTexts,
    nowMillis: Long,
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    formatInstant: (Long) -> String = { RegionalFormat.formatDateTime(it, timeZone = timeZone) },
): List<SignatureDetailLine> = buildList {
    val status = summary.effectiveStatus(nowMillis)
    add(SignatureDetailLine(texts.sentAt, formatInstant(summary.sentAt)))
    when (status) {
        SignatureStatus.PENDING -> {
            add(SignatureDetailLine(texts.expiresAt, formatInstant(summary.expiresAt)))
        }
        SignatureStatus.EXPIRED -> add(SignatureDetailLine(texts.expiredAt, formatInstant(summary.expiresAt)))
        else -> Unit
    }
    val aberto = summary.openedAt
    if (aberto != null) {
        add(SignatureDetailLine(texts.openedAt, formatInstant(aberto)))
    } else if (status == SignatureStatus.PENDING) {
        add(SignatureDetailLine(texts.openedAt, texts.notOpened))
    }
    summary.signedAt?.let { add(SignatureDetailLine(texts.signedAt, formatInstant(it))) }
    summary.refusedAt?.let { add(SignatureDetailLine(texts.refusedAt, formatInstant(it))) }
    if (status == SignatureStatus.REFUSED) {
        val motivo = summary.refusalReason?.trim().orEmpty().ifEmpty { texts.noReason }
        add(SignatureDetailLine(texts.refusalReason, motivo, SignatureTestTags.REFUSAL_REASON))
    }
}

/**
 * As ações que o cartão mostra: as que fazem sentido na situação ([SignatureSummary.availableActions]) E que o app
 * ligou (callback não nulo), na ordem: ver assinado, ver original, reenviar, cancelar link.
 */
fun visibleSignatureActions(
    summary: SignatureSummary,
    nowMillis: Long,
    enabled: Set<SignatureAction>,
): List<SignatureAction> {
    val cabem = summary.availableActions(nowMillis)
    return SignatureAction.entries.filter { it in cabem && it in enabled }
}

/**
 * Cartão de situação da assinatura para a tela de DETALHE (ex.: a locação no LocaSys): selo, enviado em, vence em,
 * aberto em, assinado em / recusado em + motivo, e as ações.
 *
 * O app decide quais ações existem passando (ou não) cada callback; o cartão ainda esconde a que não cabe na
 * situação (não há "Ver assinado" sem assinatura, nem "Cancelar link" de link já respondido). "Cancelar link" pede
 * confirmação antes de chamar [onRevoke]. Em [busyAction] o botão gira e os outros esperam.
 *
 * Abrir o PDF: o app baixa os bytes da rota dele e chama [openSignatureDocument].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SignatureStatusCard(
    summary: SignatureSummary,
    modifier: Modifier = Modifier,
    onViewSigned: (() -> Unit)? = null,
    onViewOriginal: (() -> Unit)? = null,
    onResend: (() -> Unit)? = null,
    onRevoke: (() -> Unit)? = null,
    busyAction: SignatureAction? = null,
    title: String? = null,
    texts: SignatureTexts = rememberSignatureTexts(),
    timeZone: TimeZone = TimeZone.currentSystemDefault(),
    nowMillis: Long = Clock.System.now().toEpochMilliseconds(),
) {
    val status = summary.effectiveStatus(nowMillis)
    // O "agora" só muda as linhas pela situação EFETIVA (pendente → vencido): é ela a chave, não o instante —
    // com `nowMillis` na chave, o default `Clock.System.now()` refazia as linhas a cada recomposição (2.395.0).
    val linhas = remember(summary, texts, status, timeZone) {
        signatureDetailLines(summary, texts, nowMillis, timeZone)
    }
    val ligadas = buildSet {
        if (onViewSigned != null) add(SignatureAction.VIEW_SIGNED)
        if (onViewOriginal != null) add(SignatureAction.VIEW_ORIGINAL)
        if (onResend != null) add(SignatureAction.RESEND)
        if (onRevoke != null) add(SignatureAction.REVOKE)
    }
    val acoes = visibleSignatureActions(summary, nowMillis, ligadas)
    var confirmarCancelamento by rememberSaveable(summary.id) { mutableStateOf(false) }

    OutlinedCard(modifier = modifier.fillMaxWidth().testTag(SignatureTestTags.CARD)) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title ?: texts.cardTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                SignatureStatusChip(status = status, texts = texts)
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                linhas.forEach { linha ->
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .then(if (linha.testTag != null) Modifier.testTag(linha.testTag) else Modifier),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = linha.label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(0.4f),
                        )
                        Text(
                            text = linha.value,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(0.6f),
                        )
                    }
                }
            }

            if (acoes.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    acoes.forEach { acao ->
                        val ocupado = busyAction == acao
                        val livre = busyAction == null
                        val tag = Modifier.testTag(SignatureTestTags.action(acao))
                        when (acao) {
                            SignatureAction.VIEW_SIGNED -> AppButton(
                                text = texts.viewSigned,
                                onClick = { onViewSigned?.invoke() },
                                modifier = tag,
                                isLoading = ocupado,
                                enabled = livre,
                                height = 44.dp,
                                fontSize = MaterialTheme.typography.labelLarge.fontSize,
                                icon = Icons.Outlined.TaskAlt,
                            )
                            SignatureAction.VIEW_ORIGINAL -> AppOutlinedButton(
                                text = texts.viewOriginal,
                                onClick = { onViewOriginal?.invoke() },
                                modifier = tag,
                                isLoading = ocupado,
                                enabled = livre,
                                height = 44.dp,
                                fontSize = MaterialTheme.typography.labelLarge.fontSize,
                                icon = Icons.Outlined.Description,
                            )
                            SignatureAction.RESEND -> AppOutlinedButton(
                                text = texts.resend,
                                onClick = { onResend?.invoke() },
                                modifier = tag,
                                isLoading = ocupado,
                                enabled = livre,
                                height = 44.dp,
                                fontSize = MaterialTheme.typography.labelLarge.fontSize,
                                icon = Icons.AutoMirrored.Outlined.Send,
                            )
                            SignatureAction.REVOKE -> AppOutlinedButton(
                                text = texts.revoke,
                                onClick = { confirmarCancelamento = true },
                                modifier = tag,
                                isLoading = ocupado,
                                enabled = livre,
                                height = 44.dp,
                                fontSize = MaterialTheme.typography.labelLarge.fontSize,
                                icon = Icons.Outlined.Block,
                                primaryColor = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }

    AppAlertDialog(
        show = confirmarCancelamento,
        onDismiss = { confirmarCancelamento = false },
        title = texts.revokeTitle,
        message = texts.revokeMessage,
        confirmText = texts.revokeConfirm,
        dismissText = texts.back,
        onConfirm = {
            confirmarCancelamento = false
            onRevoke?.invoke()
        },
        confirmButtonColor = MaterialTheme.colorScheme.error,
    )
}

