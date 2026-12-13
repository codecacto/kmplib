package br.com.codecacto.kmplib.core.config

/**
 * Os contatos públicos da CodeCacto, num lugar só (2.375.0) — antes o número do WhatsApp estava
 * repetido em `SubscriptionBlockDefaults` (monetization) e no `DeveloperContact` (central).
 *
 * Desde a 2.396.0 a empresa tem DOIS WhatsApps (fundador, 13/dez/2026), e cada tela usa o do seu papel:
 * - [SALES_WHATSAPP_PHONE] (COMERCIAL): contratar, assinar, subir ou descer de plano, preço, "Seu teste
 *   acabou" (bloqueio por teste vencido), "quero um plano maior", contato da tela "Desenvolvido por".
 * - [SUPPORT_WHATSAPP_PHONE] (SUPORTE): toda dúvida ou problema de uso — a Ajuda (`HelpSupportWhatsApp`).
 */
object CodeCactoContact {
    /** O WhatsApp COMERCIAL da CodeCacto (65 99231-1302), em E.164 sem o `+` (2.396.0). */
    const val SALES_WHATSAPP_PHONE: String = "5565992311302"

    /** O WhatsApp de SUPORTE da CodeCacto (65 99803-0240), em E.164 sem o `+` (2.396.0). */
    const val SUPPORT_WHATSAPP_PHONE: String = "5565998030240"

    /**
     * O número único de antes da 2.396.0 — o de SUPORTE. Escolha pelo papel da tela:
     * [SUPPORT_WHATSAPP_PHONE] para dúvida/problema, [SALES_WHATSAPP_PHONE] para venda/plano.
     */
    @Deprecated(
        "A CodeCacto tem dois WhatsApps desde a 2.396.0: use SUPPORT_WHATSAPP_PHONE (dúvida/problema) " +
            "ou SALES_WHATSAPP_PHONE (contratar, assinar, plano, teste vencido).",
        ReplaceWith("CodeCactoContact.SUPPORT_WHATSAPP_PHONE"),
    )
    const val WHATSAPP_PHONE: String = SUPPORT_WHATSAPP_PHONE
}
