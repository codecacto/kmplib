package br.com.codecacto.kmplib.ui.screens.paywall

import androidx.compose.runtime.Composable
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_screen_title
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_header_title
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_header_subtitle
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_choose_plan
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_subscribe
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_recommended
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_restore
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_restoring
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_usage
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_empty
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_active_title
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_active_description
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_granted_description
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_granted_title
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_renews_at
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_expires_at
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_manage
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_legal_title
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_auto_renewal
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_disclosure
import br.com.codecacto.kmplib.generated.resources.kmplib_privacy_policy
import br.com.codecacto.kmplib.generated.resources.kmplib_terms_of_use
import br.com.codecacto.kmplib.generated.resources.kmplib_try_again_short
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_help_title
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_help_description
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_help_button
import br.com.codecacto.kmplib.generated.resources.kmplib_back
import br.com.codecacto.kmplib.generated.resources.kmplib_ok
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_price_per_month
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_price_per_months
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_choose_tier
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_current_tier
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_change_plan_title
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_change_plan_cta
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_current_plan
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_tier_change_notice
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_price_per_semester
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_price_per_year
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_start_trial
import br.com.codecacto.kmplib.generated.resources.kmplib_previous_purchase_title
import br.com.codecacto.kmplib.generated.resources.kmplib_previous_purchase_message
import br.com.codecacto.kmplib.generated.resources.kmplib_previous_purchase_not_paid
import br.com.codecacto.kmplib.generated.resources.kmplib_previous_purchase_paid
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_trial_terms
import br.com.codecacto.kmplib.monetization.entitlement.UsageSnapshot
import br.com.codecacto.kmplib.monetization.purchase.FreeTrialPeriod
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionInfo

/**
 * Plano exibido no paywall canonico.
 *
 * O preco e SEMPRE a string ja formatada e localizada pela loja ([priceLabel]) — gold-standard:
 * a lib NUNCA calcula preco a partir de `Double`/centavos. O app obtem o preco do produto via
 * RevenueCat/StoreKit/Play Billing e injeta aqui.
 *
 * @property id Chave de selecao do plano = `storeProductId` (ou id interno do plano).
 * @property name Nome localizado do plano (o app provê).
 * @property description Descricao curta opcional (ex.: "Acesso completo por 6 meses").
 * @property priceLabel Preco formatado da loja, ja localizado (ex.: "R$ 29,90"). Fonte de verdade do preco.
 * @property pricePerMonthLabel Preco/mes formatado opcional (ex.: "R$ 4,98/mes"), para planos longos.
 * @property durationLabel Rotulo de duracao opcional (ex.: "6 meses").
 * @property badgeLabel Selo opcional (ex.: "Recomendado" / "Economize 30%").
 * @property highlights Beneficios/destaques listados no card.
 * @property isRecommended Destaca visualmente o plano (borda + cor de tema + selo). **Nunca preencha
 *   isto na mao:** derive com [withDerivedHighlight] — o selo e SEMPRE calculado (maior duracao
 *   elegivel), nunca configurado. Desligar o anual no admin migra o selo sozinho.
 * @property durationMonths Duracao do plano em meses. Canonicos: 1 (Mensal), 6 (Semestral), 12
 *   (Anual). Qualquer outra coisa (`3`, `1200` de um `lifetime` residual, `null` = desconhecido) e
 *   **nao-canonica**: o plano continua visivel/assinavel, mas ordena por ULTIMO e e **inelegivel ao
 *   selo**. Nunca substitua desconhecido por um numero grande para "mandar pro fim".
 * @property isFree Plano gratuito — exibivel, mas **jamais** recebe o selo (nem empatando em duracao
 *   com o mensal).
 * @property trial Teste gratis que a LOJA confirmou para esta pessoa neste plano (2.231.0). `null` =
 *   sem trial: a tela diz "Assinar" e nao promete nada. **Nunca preencha a mao** — vem de
 *   `PurchasePackage.offerableFreeTrial` pelos mapeadores ([toPaywallPlans]/[toPaywallPlansFromStore]).
 *   Botao "X dias gratis" que cobra na hora e recusa 3.1.2 da Apple (docs/43).
 * @property tierId degrau do plano (2.316.0) — preenchido pelos mapeadores de degrau
 *   ([toPaywallTierPlansFromStore]/[toPaywallTierPlans]); `null` na vitrine de um degrau só.
 * @property isCurrent e o produto ATIVO de quem ja assina (2.316.0): o card mostra "Plano atual" e o
 *   botao fica desligado. So o [PaywallViewModel] marca (pelo produto ativo na loja).
 */
data class PaywallPlan(
    val id: String,
    val name: String,
    val description: String? = null,
    val priceLabel: String,
    val pricePerMonthLabel: String? = null,
    val durationLabel: String? = null,
    val badgeLabel: String? = null,
    val highlights: List<String> = emptyList(),
    val isRecommended: Boolean = false,
    val durationMonths: Int? = null,
    val isFree: Boolean = false,
    val trial: PaywallTrial? = null,
    val tierId: String? = null,
    val isCurrent: Boolean = false,
)

/**
 * Teste gratis oferecido no card (2.231.0).
 *
 * @property period a duracao como a loja a descreve.
 * @property periodLabel a duracao ja escrita no idioma da tela ("7 dias").
 */
data class PaywallTrial(
    val period: FreeTrialPeriod,
    val periodLabel: String,
)

/**
 * Estado do paywall canonico (MVI). Imutavel; o estado real (compra/restauracao/planos) vive no app.
 *
 * @property plans Planos disponiveis para upgrade.
 * @property selectedPlanId Id do plano selecionado/destacado (resolvido pelo app).
 * @property usage Snapshot de uso opcional que motivou o paywall (alimenta o [UsageMeter] no topo).
 * @property isPremium Usuario ja e premium — mostra o bloco "assinatura ativa" em vez dos planos.
 * @property subscription Detalhes da assinatura ativa (data de expiracao/renovacao), quando premium.
 * @property isLoadingPlans Carregando os planos da loja.
 * @property isPurchasing Compra/restauracao em andamento (desabilita CTAs).
 * @property purchasingPlanId Id do plano cujo CTA esta em loading; `null` durante o restore.
 * @property error Mensagem de erro a exibir (opcional).
 * @property tiers os chips de degrau (2.316.0), na ordem crescente — vazio sem `PaywallConfig.tiers`.
 *   Com degraus, [plans] sao os do degrau [selectedTierId].
 * @property selectedTierId o degrau cujos planos estao na tela.
 * @property currentTierId o degrau em que a pessoa esta (de fora ou da loja); `null` = nenhum.
 * @property canChangePlan quem ja assina pode TROCAR de plano nesta tela (2.316.0): ha degraus e a
 *   assinatura ativa e desta loja. Com ele, a tela mostra a assinatura ativa E os planos para troca.
 */
data class PaywallState(
    val plans: List<PaywallPlan> = emptyList(),
    val selectedPlanId: String? = null,
    val usage: UsageSnapshot? = null,
    val isPremium: Boolean = false,
    val subscription: SubscriptionInfo? = null,
    val isLoadingPlans: Boolean = false,
    val isPurchasing: Boolean = false,
    val purchasingPlanId: String? = null,
    val error: String? = null,
    val tiers: List<PaywallTierOption> = emptyList(),
    val selectedTierId: String? = null,
    val currentTierId: String? = null,
    val canChangePlan: Boolean = false,
    /**
     * A loja respondeu "pagamento pendente" para este plano (2.355.0) — Pix/boleto da Play, aprovação
     * familiar na Apple. O Premium libera sozinho quando a loja aprovar; a tela mostra o estado
     * "Compra pendente" com "Verificar agora" (= `PaywallHostAction.Refresh`). `null` = nada pendente.
     * Aditivo: [error] continua trazendo a frase de sempre para quem não lê este campo.
     */
    val pendingPurchasePlanId: String? = null,
    /**
     * O premium vem do ADMIN GLOBAL, não da loja (2.374.1): isenção, cortesia, vitalício, contrato
     * (`MonetizationManager.enableCentralAccess`). A tela diz "Acesso liberado" — não há assinatura a
     * gerenciar nem plano a trocar ([canChangePlan] fica `false`).
     */
    val grantedByCentral: Boolean = false,
    /**
     * Mostre a pergunta "Você concluiu o pagamento anterior?" (2.403.0). Só liga no toque em comprar, nunca ao
     * carregar. O [PaywallHost] já a desenha; tela própria sobre o [PaywallViewModel] põe
     * [PreviousPurchaseQuestionHost]. Sem ele este campo não liga, e a pergunta sai em [error]
     * ([PaywallMessages.previousPurchaseUnconfirmed]).
     */
    val asksPreviousPurchase: Boolean = false,
)

/** Acoes do paywall disparadas pela UI stateless para o ViewModel do app. */
sealed interface PaywallAction {
    /** Usuario tocou no CTA de um plano (dispara a compra). */
    data class SelectPlan(val planId: String) : PaywallAction

    /** Usuario pediu para restaurar compras. */
    data object Restore : PaywallAction

    /** Abrir a Politica de Privacidade (disclosure legal). */
    data object Privacy : PaywallAction

    /** Abrir os Termos de Uso (disclosure legal). */
    data object Terms : PaywallAction

    /** "Precisa de ajuda?" → abrir a tela "Desenvolvido por CodeCacto" / contato. */
    data object OpenDeveloper : PaywallAction

    /** Gerenciar a assinatura ativa (loja). */
    data object ManageSubscription : PaywallAction

    /** Voltar (top bar). */
    data object Back : PaywallAction

    /** Dispensar o card de erro. */
    data object DismissError : PaywallAction
}

/**
 * Textos do paywall. Sem `texts`, a tela usa [rememberPaywallTexts] — os recursos da lib no idioma
 * do aparelho (pt-BR, en, es, pt-PT, 2.219.0). O app troca o que é dele (nome do produto, pitch)
 * mantendo o resto traduzido: `rememberPaywallTexts().copy(headerTitle = stringResource(…))`.
 * Os defaults literais desta classe são pt-BR, para uso fora da composição.
 */
data class PaywallTexts(
    // Topo / cabecalho
    val screenTitle: String = "Premium",
    val headerTitle: String = "Desbloqueie tudo",
    val headerSubtitle: String = "Aproveite todos os recursos sem limites.",
    val choosePlanLabel: String = "Escolha seu plano",
    val ctaSubscribe: String = "Assinar",
    val recommendedBadge: String = "Recomendado",
    val restore: String = "Restaurar compras",
    val restoring: String = "Restaurando…",
    val usageLabel: String = "Seu uso",
    val emptyPlans: String = "Nenhum plano disponível no momento.",
    // Bloco de assinatura ativa
    val activeTitle: String = "Assinatura ativa",
    val activeDescription: String = "Você tem acesso a todos os recursos premium.",
    val renewsAtLabel: String = "Renova em",
    val expiresAtLabel: String = "Expira em",
    val manageSubscription: String = "Gerenciar assinatura",
    /** Premium liberado pela central, sem assinatura na loja (2.374.1). */
    val grantedTitle: String = "Acesso liberado",
    val grantedDescription: String = "Seu acesso a todos os recursos premium está liberado.",
    // Disclosure legal (exigencia Apple/Google)
    val legalInfoTitle: String = "Informações legais",
    val autoRenewalNotice: String = "A assinatura renova automaticamente, salvo cancelamento até 24 horas antes do fim do período.",
    val subscriptionDisclosure: String = "O pagamento será cobrado na conta da loja na confirmação. " +
        "A assinatura renova-se automaticamente pelo mesmo período e valor, a menos que cancelada. " +
        "Gerencie ou cancele a qualquer momento nas configurações da sua conta na loja.",
    val privacyPolicy: String = "Política de Privacidade",
    val termsOfUse: String = "Termos de Uso",
    // Ajuda
    val needHelpTitle: String = "Precisa de ajuda?",
    val needHelpDescription: String = "Fale com o desenvolvedor para tirar dúvidas sobre a assinatura.",
    val needHelpButton: String = "Falar com o desenvolvedor",
    // Acessibilidade / acoes
    val backContentDescription: String = "Voltar",
    val errorDismiss: String = "OK",
    // Teste gratis pela loja (2.231.0) — so aparecem em plano com [PaywallPlan.trial].
    /** CTA de plano com trial; `%1$s` = duracao ("7 dias"). */
    val ctaStartTrialTemplate: String = "Começar %1\$s grátis",
    /**
     * Termo de cobranca junto do botao (exigencia das duas lojas). `%1$s` = duracao do trial,
     * `%2$s` = preco por periodo da loja ("R$ 29,90/mês").
     */
    val trialTermsTemplate: String = "Grátis por %1\$s, depois %2\$s. Renova automaticamente; cancele quando quiser.",
    /** `%1$s` = preco da loja. */
    val pricePerMonthTemplate: String = "%1\$s/mês",
    val pricePerSemesterTemplate: String = "%1\$s/semestre",
    val pricePerYearTemplate: String = "%1\$s/ano",
    /** Duracao fora dos 3 tipos: `%1$s` = preco, `%2$d` = meses. */
    val pricePerMonthsTemplate: String = "%1\$s a cada %2\$d meses",
    // Degraus e troca de plano (2.316.0) — so aparecem com `PaywallConfig.tiers`.
    /** Rotulo acima dos chips de degrau. */
    val chooseTierLabel: String = "Escolha o nível",
    /** Selo do degrau em que a pessoa esta, no chip: "Até 3 vigias (atual)". `%1$s` = nome. */
    val currentTierTemplate: String = "%1\$s (atual)",
    /** Titulo da secao de troca, para quem ja assina. */
    val changePlanTitle: String = "Trocar de plano",
    /** CTA de um plano na troca. */
    val ctaChangePlan: String = "Trocar para este plano",
    /** Botao (desligado) do card do plano ativo. */
    val currentPlanLabel: String = "Plano atual",
    /** Como a troca vale — o que as duas lojas fazem com os modos default (`PaywallTierChangeModes`). */
    val tierChangeNotice: String = "Subir de nível vale na hora, com o valor ajustado pela loja. " +
        "Descer de nível ou trocar o período vale na próxima renovação.",
    /** Botão ao lado de [emptyPlans]: a loja não respondeu, ou não trouxe planos (2.403.0). */
    val retryPlans: String = "Tentar de novo",
    // Pergunta sobre a compra anterior em dúvida (2.403.0).
    val previousPurchaseTitle: String = "Você concluiu o pagamento anterior?",
    val previousPurchaseMessage: String =
        "A loja ainda não mostra a sua última compra. Se você concluiu o pagamento, não compre de novo.",
    val previousPurchaseNotPaid: String = "Não concluí o pagamento",
    val previousPurchasePaid: String = "Concluí o pagamento",
) {
    /**
     * Texto do botao de compra de [plan]: "Começar 7 dias grátis" quando a loja confirmou o trial,
     * senao "Assinar". Use tambem em tela propria (protótipo) — a regra e uma so.
     */
    fun ctaLabel(plan: PaywallPlan): String =
        plan.trial?.takeIf { plan.durationMonths != null }
            ?.let { ctaStartTrialTemplate.replace("%1\$s", it.periodLabel) }
            ?: ctaSubscribe

    /**
     * Termo de cobranca do trial ("Grátis por 7 dias, depois R$ 29,90/mês. Renova
     * automaticamente; cancele quando quiser.") — `null` sem trial. Fica **junto do botao**.
     */
    fun trialTerms(plan: PaywallPlan): String? {
        val trial = plan.trial ?: return null
        // O termo exige o período de cobrança; os mapeadores já não dão trial a plano sem duração.
        if (plan.durationMonths == null) return null
        return trialTermsTemplate
            .replace("%1\$s", trial.periodLabel)
            .replace("%2\$s", pricePerPeriod(plan))
    }

    /** "R$ 29,90/mês" — o preco da loja com o periodo de cobranca. */
    fun pricePerPeriod(plan: PaywallPlan): String {
        val template = when (plan.durationMonths) {
            1 -> pricePerMonthTemplate
            6 -> pricePerSemesterTemplate
            12 -> pricePerYearTemplate
            null -> return plan.priceLabel
            else -> pricePerMonthsTemplate.replace("%2\$d", plan.durationMonths.toString())
        }
        return template.replace("%1\$s", plan.priceLabel)
    }

    /** Rotulo do chip de degrau: o nome, com "(atual)" no degrau em que a pessoa esta (2.316.0). */
    fun tierLabel(option: PaywallTierOption): String =
        if (option.isCurrent) currentTierTemplate.replace("%1\$s", option.name) else option.name
}

/** [PaywallTexts] no idioma do aparelho (2.219.0). O disclosure legal vem traduzido nos 4 idiomas. */
@Composable
fun rememberPaywallTexts(): PaywallTexts = PaywallTexts(
    screenTitle = kmpStringResource(Res.string.kmplib_paywall_screen_title),
    headerTitle = kmpStringResource(Res.string.kmplib_paywall_header_title),
    headerSubtitle = kmpStringResource(Res.string.kmplib_paywall_header_subtitle),
    choosePlanLabel = kmpStringResource(Res.string.kmplib_paywall_choose_plan),
    ctaSubscribe = kmpStringResource(Res.string.kmplib_paywall_subscribe),
    recommendedBadge = kmpStringResource(Res.string.kmplib_paywall_recommended),
    restore = kmpStringResource(Res.string.kmplib_paywall_restore),
    restoring = kmpStringResource(Res.string.kmplib_paywall_restoring),
    usageLabel = kmpStringResource(Res.string.kmplib_paywall_usage),
    emptyPlans = kmpStringResource(Res.string.kmplib_paywall_empty),
    activeTitle = kmpStringResource(Res.string.kmplib_paywall_active_title),
    activeDescription = kmpStringResource(Res.string.kmplib_paywall_active_description),
    renewsAtLabel = kmpStringResource(Res.string.kmplib_paywall_renews_at),
    expiresAtLabel = kmpStringResource(Res.string.kmplib_paywall_expires_at),
    manageSubscription = kmpStringResource(Res.string.kmplib_paywall_manage),
    grantedTitle = kmpStringResource(Res.string.kmplib_paywall_granted_title),
    grantedDescription = kmpStringResource(Res.string.kmplib_paywall_granted_description),
    legalInfoTitle = kmpStringResource(Res.string.kmplib_paywall_legal_title),
    autoRenewalNotice = kmpStringResource(Res.string.kmplib_paywall_auto_renewal),
    subscriptionDisclosure = kmpStringResource(Res.string.kmplib_paywall_disclosure),
    privacyPolicy = kmpStringResource(Res.string.kmplib_privacy_policy),
    termsOfUse = kmpStringResource(Res.string.kmplib_terms_of_use),
    needHelpTitle = kmpStringResource(Res.string.kmplib_paywall_help_title),
    needHelpDescription = kmpStringResource(Res.string.kmplib_paywall_help_description),
    needHelpButton = kmpStringResource(Res.string.kmplib_paywall_help_button),
    backContentDescription = kmpStringResource(Res.string.kmplib_back),
    errorDismiss = kmpStringResource(Res.string.kmplib_ok),
    ctaStartTrialTemplate = kmpStringResource(Res.string.kmplib_paywall_start_trial),
    trialTermsTemplate = kmpStringResource(Res.string.kmplib_paywall_trial_terms),
    pricePerMonthTemplate = kmpStringResource(Res.string.kmplib_paywall_price_per_month),
    pricePerSemesterTemplate = kmpStringResource(Res.string.kmplib_paywall_price_per_semester),
    pricePerYearTemplate = kmpStringResource(Res.string.kmplib_paywall_price_per_year),
    pricePerMonthsTemplate = kmpStringResource(Res.string.kmplib_paywall_price_per_months),
    chooseTierLabel = kmpStringResource(Res.string.kmplib_paywall_choose_tier),
    currentTierTemplate = kmpStringResource(Res.string.kmplib_paywall_current_tier),
    changePlanTitle = kmpStringResource(Res.string.kmplib_paywall_change_plan_title),
    ctaChangePlan = kmpStringResource(Res.string.kmplib_paywall_change_plan_cta),
    currentPlanLabel = kmpStringResource(Res.string.kmplib_paywall_current_plan),
    tierChangeNotice = kmpStringResource(Res.string.kmplib_paywall_tier_change_notice),
    retryPlans = kmpStringResource(Res.string.kmplib_try_again_short),
    previousPurchaseTitle = kmpStringResource(Res.string.kmplib_previous_purchase_title),
    previousPurchaseMessage = kmpStringResource(Res.string.kmplib_previous_purchase_message),
    previousPurchaseNotPaid = kmpStringResource(Res.string.kmplib_previous_purchase_not_paid),
    previousPurchasePaid = kmpStringResource(Res.string.kmplib_previous_purchase_paid),
)
