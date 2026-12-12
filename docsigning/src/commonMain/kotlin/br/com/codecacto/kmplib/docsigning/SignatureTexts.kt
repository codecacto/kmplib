package br.com.codecacto.kmplib.docsigning

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_back
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_status_pending
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_status_signed
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_status_refused
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_status_expired
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_status_revoked
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_status_unknown
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_card_title
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_sent_at
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_expires_at
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_expired_at
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_opened_at
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_not_opened
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_signed_at
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_refused_at
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_refusal_reason
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_no_reason
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_view_signed
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_view_original
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_resend
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_revoke
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_revoke_title
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_revoke_message
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_revoke_confirm
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_signed_suffix
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_open_failed
import br.com.codecacto.kmplib.generated.resources.kmplib_docsigning_not_pdf
import br.com.codecacto.kmplib.ui.locale.kmpStringResource

/**
 * Textos do selo e do cartão de assinatura. Os defaults do construtor são o pt-BR (quem monta à mão continua
 * compilando); [rememberSignatureTexts] traz o idioma da tela (pt-BR, en, es, pt-PT) e segue o `KmpLibLocales`.
 *
 * Produto que fala de um documento específico troca a frase com `copy` — ex.: o LocaSys,
 * `rememberSignatureTexts().copy(viewSigned = "Ver contrato assinado")`.
 */
data class SignatureTexts(
    val pending: String = "Aguardando assinatura",
    val signed: String = "Assinado",
    val refused: String = "Recusado",
    val expired: String = "Vencido",
    val revoked: String = "Cancelado",
    val unknown: String = "Situação indisponível",
    val cardTitle: String = "Assinatura",
    val sentAt: String = "Enviado em",
    val expiresAt: String = "Vence em",
    val expiredAt: String = "Venceu em",
    val openedAt: String = "Aberto em",
    val notOpened: String = "Ainda não aberto",
    val signedAt: String = "Assinado em",
    val refusedAt: String = "Recusado em",
    val refusalReason: String = "Motivo",
    val noReason: String = "Sem motivo informado",
    val viewSigned: String = "Ver documento assinado",
    val viewOriginal: String = "Ver original",
    val resend: String = "Reenviar",
    val revoke: String = "Cancelar link",
    val revokeTitle: String = "Cancelar o link?",
    val revokeMessage: String = "O link enviado deixa de abrir. Para assinar, será preciso reenviar.",
    val revokeConfirm: String = "Cancelar link",
    val signedFileSuffix: String = "assinado",
    val openFailed: String = "Não foi possível abrir o documento.",
    val notPdf: String = "O arquivo recebido não é um PDF.",
    val back: String = "Voltar",
) {
    /** O rótulo do selo para [status]. */
    fun statusLabel(status: SignatureStatus): String = when (status) {
        SignatureStatus.PENDING -> pending
        SignatureStatus.SIGNED -> signed
        SignatureStatus.REFUSED -> refused
        SignatureStatus.EXPIRED -> expired
        SignatureStatus.REVOKED -> revoked
        SignatureStatus.UNKNOWN -> unknown
    }

    /** O rótulo do botão de [action]. */
    fun actionLabel(action: SignatureAction): String = when (action) {
        SignatureAction.VIEW_SIGNED -> viewSigned
        SignatureAction.VIEW_ORIGINAL -> viewOriginal
        SignatureAction.RESEND -> resend
        SignatureAction.REVOKE -> revoke
    }

    /** A frase para um desfecho de [openSignatureDocument] que não abriu (`null` = abriu ou foi compartilhado). */
    fun openResultMessage(result: SignatureDocumentOpenResult): String? = when (result) {
        SignatureDocumentOpenResult.OPENED, SignatureDocumentOpenResult.SHARED -> null
        SignatureDocumentOpenResult.NOT_A_PDF -> notPdf
        SignatureDocumentOpenResult.FAILED -> openFailed
    }
}

/** [SignatureTexts] no idioma da tela. */
@Composable
fun rememberSignatureTexts(): SignatureTexts {
    val texts = SignatureTexts(
    pending = kmpStringResource(Res.string.kmplib_docsigning_status_pending),
    signed = kmpStringResource(Res.string.kmplib_docsigning_status_signed),
    refused = kmpStringResource(Res.string.kmplib_docsigning_status_refused),
    expired = kmpStringResource(Res.string.kmplib_docsigning_status_expired),
    revoked = kmpStringResource(Res.string.kmplib_docsigning_status_revoked),
    unknown = kmpStringResource(Res.string.kmplib_docsigning_status_unknown),
    cardTitle = kmpStringResource(Res.string.kmplib_docsigning_card_title),
    sentAt = kmpStringResource(Res.string.kmplib_docsigning_sent_at),
    expiresAt = kmpStringResource(Res.string.kmplib_docsigning_expires_at),
    expiredAt = kmpStringResource(Res.string.kmplib_docsigning_expired_at),
    openedAt = kmpStringResource(Res.string.kmplib_docsigning_opened_at),
    notOpened = kmpStringResource(Res.string.kmplib_docsigning_not_opened),
    signedAt = kmpStringResource(Res.string.kmplib_docsigning_signed_at),
    refusedAt = kmpStringResource(Res.string.kmplib_docsigning_refused_at),
    refusalReason = kmpStringResource(Res.string.kmplib_docsigning_refusal_reason),
    noReason = kmpStringResource(Res.string.kmplib_docsigning_no_reason),
    viewSigned = kmpStringResource(Res.string.kmplib_docsigning_view_signed),
    viewOriginal = kmpStringResource(Res.string.kmplib_docsigning_view_original),
    resend = kmpStringResource(Res.string.kmplib_docsigning_resend),
    revoke = kmpStringResource(Res.string.kmplib_docsigning_revoke),
    revokeTitle = kmpStringResource(Res.string.kmplib_docsigning_revoke_title),
    revokeMessage = kmpStringResource(Res.string.kmplib_docsigning_revoke_message),
    revokeConfirm = kmpStringResource(Res.string.kmplib_docsigning_revoke_confirm),
    signedFileSuffix = kmpStringResource(Res.string.kmplib_docsigning_signed_suffix),
    openFailed = kmpStringResource(Res.string.kmplib_docsigning_open_failed),
    notPdf = kmpStringResource(Res.string.kmplib_docsigning_not_pdf),
        back = kmpStringResource(Res.string.kmplib_back),
    )
    return remember(texts) { texts }
}
