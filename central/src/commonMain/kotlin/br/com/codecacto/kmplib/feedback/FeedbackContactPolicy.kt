package br.com.codecacto.kmplib.feedback

import br.com.codecacto.kmplib.core.locale.FactoryLocales
import br.com.codecacto.kmplib.core.locale.appLanguageTag

/**
 * Por qual canal a [br.com.codecacto.kmplib.ui.screens.feedback.FeedbackScreen] garante o retorno à
 * pessoa (2.349.0) — o contato OBRIGATÓRIO do formulário.
 *
 * Segue o ALCANCE do app nas lojas (`nexus.projects.store_reach`, espelhado no `loja.yaml` como
 * `alcance_loja:`): no Brasil quase todo mundo tem WhatsApp, fora dele não — lá o canal que todo mundo
 * tem é o e-mail. Declarado UMA vez, na inicialização ([FeedbackConfig.contactPolicy] ou
 * `CentralServicesConfig.feedbackContactPolicy`); a tela lê de lá.
 *
 * - [WHATSAPP_REQUIRED] — app `BR` (o comportamento de sempre): WhatsApp obrigatório, e-mail opcional.
 * - [EMAIL_REQUIRED] — app `GLOBAL`: e-mail obrigatório e PRIMEIRO no bloco de contato, WhatsApp
 *   opcional (se preenchido, precisa estar completo). Textos da tela e da confirmação falam em e-mail.
 *
 * **App que não declara** (2.403.0): vale [forLanguage] com o idioma da tela. O idioma não substitui o
 * alcance: app GLOBAL aberto em pt-BR continua pedindo WhatsApp enquanto não declarar `forStoreReach("GLOBAL")`.
 *
 * App que não pode pedir WhatsApp nem nome (infantil) usa o "só e-mail": [FeedbackConfig.emailOnly].
 */
enum class FeedbackContactPolicy {
    WHATSAPP_REQUIRED,
    EMAIL_REQUIRED;

    companion object {
        /**
         * A política de quem não declarou (2.403.0), pelo idioma em que a tela aparece: pt-BR →
         * [WHATSAPP_REQUIRED]; qualquer outro → [EMAIL_REQUIRED]. App só pt-BR que declarou
         * `KmpLibLocales.configure` antes de iniciar os serviços fica com WhatsApp em qualquer aparelho.
         */
        fun forLanguage(languageTag: String = appLanguageTag()): FeedbackContactPolicy =
            if (languageTag.equals(FactoryLocales.PT_BR, ignoreCase = true)) WHATSAPP_REQUIRED else EMAIL_REQUIRED

        /**
         * A política do alcance cadastrado: `"GLOBAL"` (sem diferenciar caixa) → [EMAIL_REQUIRED];
         * qualquer outra coisa — `"BR"`, vazio, `null` — → [WHATSAPP_REQUIRED], o comportamento que
         * todo app já tinha.
         */
        fun forStoreReach(storeReach: String?): FeedbackContactPolicy =
            if (storeReach?.trim().equals("GLOBAL", ignoreCase = true)) EMAIL_REQUIRED else WHATSAPP_REQUIRED
    }
}
