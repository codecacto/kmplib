package br.com.codecacto.kmplib.platform

/**
 * Envio de **arquivo** (PDF de laudo, recibo, orçamento) direto ao WhatsApp — 2.401.0.
 * Ver [ShareHandler.shareFileToWhatsApp].
 *
 * | Plataforma | Caminho oficial | O que a pessoa vê |
 * |---|---|---|
 * | Android | `ACTION_SEND` com o arquivo no `EXTRA_STREAM` (o FileProvider da lib), o MIME do arquivo, `setPackage("com.whatsapp")` — ou `com.whatsapp.w4b` (Business) se só ele estiver instalado — e o texto opcional no `EXTRA_TEXT` (documentação do WhatsApp, "Android: share to WhatsApp") | o WhatsApp abre direto na escolha da conversa |
 * | Android sem WhatsApp | a folha de compartilhar do sistema, com o mesmo arquivo e texto | a folha comum — **nunca falha calado** |
 * | iOS | `UIActivityViewController` (a folha do sistema) com o arquivo e o texto | a folha, onde o WhatsApp aparece entre os destinos |
 *
 * **Por que o iOS não vai direto:** a Apple não oferece API pública para entregar um arquivo a um app
 * de terceiros específico. O esquema `whatsapp://send` leva **só texto**, e o truque da UTI exclusiva
 * do WhatsApp (`net.whatsapp.image`/`.wai`, usado em [ShareTarget.WHATSAPP]) é documentado pelo
 * WhatsApp **só para imagem** (e `net.whatsapp.movie` para vídeo) — não existe UTI de documento. Fingir
 * o caminho direto com PDF não abre nada ou abre o PDF como "imagem". O caminho oficial da Apple para
 * mandar um arquivo a outro app é o `UIActivityViewController`.
 */
sealed interface WhatsAppFileShareResult {
    /** O WhatsApp foi aberto direto com o arquivo (Android). [packageName] = `com.whatsapp` ou `com.whatsapp.w4b`. */
    data class OpenedWhatsApp(val packageName: String) : WhatsAppFileShareResult

    /** Abriu a folha de compartilhar do sistema com o arquivo. [reason] diz por quê (para log/métrica). */
    data class OpenedShareSheet(val reason: WhatsAppShareSheetReason) : WhatsAppFileShareResult

    /** App infantil: o envio ficou para depois do portão de pais (roda se o adulto passar). */
    data object DeferredByParentalGate : WhatsAppFileShareResult
}

/** Por que o envio ao WhatsApp caiu na folha de compartilhar do sistema. */
enum class WhatsAppShareSheetReason {
    /** Nenhum WhatsApp (nem o Business) instalado neste aparelho. */
    WHATSAPP_NOT_INSTALLED,

    /** A plataforma não permite mirar um app com arquivo (iOS) — a folha É o caminho oficial. */
    PLATFORM_REQUIRES_SHARE_SHEET,

    /** O WhatsApp estava instalado, mas abrir direto falhou; a folha foi aberta no lugar. */
    DIRECT_OPEN_FAILED,

    /** `ShareHandler` escrito à mão (dublê) sem envio direto: usou o [ShareHandler.shareFile]. */
    HANDLER_WITHOUT_DIRECT_SHARE,
}

/** O que fazer no envio de arquivo ao WhatsApp. Puro (decidido antes de tocar a plataforma). */
sealed interface WhatsAppFileSharePlan {
    /** Abrir direto no pacote [packageName]. */
    data class Direct(val packageName: String) : WhatsAppFileSharePlan

    /** Abrir a folha do sistema, pelo [reason]. */
    data class ShareSheet(val reason: WhatsAppShareSheetReason) : WhatsAppFileSharePlan
}

/**
 * Decide o caminho: com [platformAllowsDirect] e um WhatsApp instalado ([isInstalled] sobre
 * [WHATSAPP_ANDROID_PACKAGES], o pessoal antes do Business) → [WhatsAppFileSharePlan.Direct]; senão a
 * folha, com o motivo. Puro, testável.
 */
fun planWhatsAppFileShare(platformAllowsDirect: Boolean, isInstalled: (String) -> Boolean): WhatsAppFileSharePlan {
    if (!platformAllowsDirect) return WhatsAppFileSharePlan.ShareSheet(WhatsAppShareSheetReason.PLATFORM_REQUIRES_SHARE_SHEET)
    val pkg = WHATSAPP_ANDROID_PACKAGES.firstOrNull(isInstalled)
        ?: return WhatsAppFileSharePlan.ShareSheet(WhatsAppShareSheetReason.WHATSAPP_NOT_INSTALLED)
    return WhatsAppFileSharePlan.Direct(pkg)
}

/** Texto que acompanha o arquivo: aparado; em branco = nenhum (não manda `EXTRA_TEXT` vazio). Puro. */
fun whatsAppFileShareText(text: String?): String? = text?.trim()?.takeIf { it.isNotEmpty() }
