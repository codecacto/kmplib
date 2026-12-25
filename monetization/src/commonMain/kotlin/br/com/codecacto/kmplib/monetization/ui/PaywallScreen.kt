package br.com.codecacto.kmplib.ui.screens.paywall

import br.com.codecacto.kmplib.ui.theme.LocalAppTopBarColors
import br.com.codecacto.kmplib.ui.theme.TopBarSystemBars
import androidx.compose.ui.graphics.Color
import br.com.codecacto.kmplib.core.locale.DateSkeletons
import br.com.codecacto.kmplib.core.locale.RegionalFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import br.com.codecacto.kmplib.monetization.purchase.PurchaseGuard
import br.com.codecacto.kmplib.ui.components.AppButton
import br.com.codecacto.kmplib.ui.components.AppDialog
import br.com.codecacto.kmplib.ui.components.ChoiceChipGroup
import br.com.codecacto.kmplib.ui.components.NeedHelpSection
import br.com.codecacto.kmplib.ui.components.UsageMeter
import br.com.codecacto.kmplib.platform.automation.TopBarTestTags

/**
 * Paywall **canonico** da kmplib — stateless, parametrizavel por [PaywallTexts] e tematizado 100%
 * por tokens ([MaterialTheme]). Sem `koinViewModel()`, sem rede, sem calculo de negocio: o ViewModel
 * do app coleta planos/usage/assinatura e aplica as [PaywallAction].
 *
 * Wrapper completo de tela: [Scaffold] + top bar (voltar dispara [PaywallAction.Back]) + slot de
 * snackbar opcional. O conteudo em si vive em [PaywallContent] (embutivel, ex.: bottom sheet de
 * limite de uso).
 *
 * @param state Estado da tela.
 * @param onAction Despacha acoes para o ViewModel do app.
 * @param texts Textos (i18n); defaults em pt-BR.
 * @param snackbarHostState Host de snackbar opcional (o app coleta effects e mostra mensagens).
 * @param modifier Modificador externo.
 * @param headerIcon Icone premium opcional do topo (ex.: logo/icone do app). `null` usa um default
 *   tasteful ([Icons.Filled.WorkspacePremium]). Tematizado pelo `colorScheme.primary`.
 * @param beforePlansContent Slot acima dos cards de plano (ex.: oferta de teste gratis). So renderiza
 *   no estado nao-premium. Ver o KDoc de [PaywallContent].
 * @param afterPlansContent Slot abaixo dos cards e acima do bloco legal (ex.: "assinar por Pix no
 *   portal"). So renderiza no estado nao-premium.
 * @param onSelectTier toque num chip de degrau (2.316.0) — so existe com `state.tiers`. O [PaywallHost]
 *   liga em `PaywallHostAction.SelectTier`; `null` desenha os chips desligados.
 * @param onRetryPlans "Tentar de novo" quando não há plano na tela (2.403.0); `null` = sem o botão. O
 *   [PaywallHost] liga na releitura da oferta.
 * @param onAnswerPreviousPurchase resposta à pergunta de [PaywallState.asksPreviousPurchase] (2.403.0), para quem
 *   tem ViewModel próprio; `null` = a pergunta não é desenhada. Sobre o [PaywallViewModel], deixe `null` e use
 *   [PreviousPurchaseQuestionHost].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaywallScreen(
    state: PaywallState,
    onAction: (PaywallAction) -> Unit,
    texts: PaywallTexts = rememberPaywallTexts(),
    snackbarHostState: SnackbarHostState? = null,
    modifier: Modifier = Modifier,
    headerIcon: ImageVector? = null,
    onSelectTier: ((String) -> Unit)? = null,
    beforePlansContent: (@Composable () -> Unit)? = null,
    afterPlansContent: (@Composable () -> Unit)? = null,
    onRetryPlans: (() -> Unit)? = null,
    onAnswerPreviousPurchase: ((completed: Boolean) -> Unit)? = null,
) {
    Scaffold(
        modifier = modifier,
        topBar = {
            val topBar = LocalAppTopBarColors.current
            TopBarSystemBars(topBar)
            CenterAlignedTopAppBar(
                title = {
                    Text(text = texts.screenTitle, fontWeight = FontWeight.SemiBold)
                },
                navigationIcon = {
                    IconButton(
                        onClick = { onAction(PaywallAction.Back) },
                        modifier = Modifier.testTag(TopBarTestTags.VOLTAR),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = texts.backContentDescription,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = topBar?.container ?: MaterialTheme.colorScheme.surface,
                    titleContentColor = topBar?.title ?: Color.Unspecified,
                    navigationIconContentColor = topBar?.icons ?: Color.Unspecified,
                ),
            )
        },
        snackbarHost = { snackbarHostState?.let { SnackbarHost(it) } },
    ) { paddingValues ->
        PaywallContent(
            state = state,
            onAction = onAction,
            texts = texts,
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
            headerIcon = headerIcon,
            beforePlansContent = beforePlansContent,
            afterPlansContent = afterPlansContent,
            onSelectTier = onSelectTier,
            onRetryPlans = onRetryPlans,
            onAnswerPreviousPurchase = onAnswerPreviousPurchase,
        )
    }
}

/**
 * Conteudo do paywall **sem chrome de tela** — embutivel em qualquer container (tela cheia, bottom
 * sheet de limite de uso, dialog). Renderiza, de cima para baixo:
 *
 * header → [UsageMeter] (se `usage != null`) → bloco "assinatura ativa" (se `isPremium`) OU cards de
 * plano + disclosure legal de auto-renovacao + botao restaurar → [NeedHelpSection]. O card de erro fica
 * FORA da rolagem, preso embaixo: está sempre à vista.
 *
 * Tema 100% via [MaterialTheme] (zero cor hardcoded); preco SEMPRE [PaywallPlan.priceLabel] (string
 * da loja). Responsivo via [BoxWithConstraints] (limita a largura do conteudo em telas largas).
 *
 * ## Os dois slots (2.113.0) — o que a tela canônica NÃO sabe
 *
 * `beforePlansContent` e `afterPlansContent` renderizam **só no estado não-premium**, em volta dos
 * cards de plano, e existem para duas coisas que a lib não tem como conhecer:
 *
 * - **antes:** a oferta de **teste grátis**, que não é produto de loja — quem concede é o admin-api
 *   central (um por conta, para sempre). Ela precisa aparecer ANTES dos preços; depois deles, quem
 *   já decidiu não pagar hoje nunca mais rola até lá.
 * - **depois:** o **caminho alternativo de pagamento** (o Pix do portal web nos produtos own-auth).
 *   Vem depois dos cards porque a loja é o caminho principal no app, e antes do bloco legal para
 *   não ficar embaixo do texto de renovação automática, que ninguém lê.
 *
 * Sem eles, cada app reimplementava a tela inteira para acrescentar um botão — e a primeira coisa
 * que se perde nessa cópia é o disclosure legal que a Apple e o Google exigem.
 *
 * @param headerIcon Icone premium opcional do topo; `null` usa o default ([Icons.Filled.WorkspacePremium]).
 * @param onSelectTier toque num chip de degrau (2.316.0). Com degraus (`state.tiers`), os chips vem acima
 *   dos planos; para quem ja assina ([PaywallState.canChangePlan]) a tela mostra a assinatura ativa E a
 *   secao "Trocar de plano" (chips, planos com "Plano atual" no ativo e o aviso de como a troca vale).
 */
@Composable
fun PaywallContent(
    state: PaywallState,
    onAction: (PaywallAction) -> Unit,
    texts: PaywallTexts = rememberPaywallTexts(),
    modifier: Modifier = Modifier,
    headerIcon: ImageVector? = null,
    onSelectTier: ((String) -> Unit)? = null,
    beforePlansContent: (@Composable () -> Unit)? = null,
    afterPlansContent: (@Composable () -> Unit)? = null,
    onRetryPlans: (() -> Unit)? = null,
    onAnswerPreviousPurchase: ((completed: Boolean) -> Unit)? = null,
) {
    if (state.asksPreviousPurchase && onAnswerPreviousPurchase != null) {
        PreviousPurchaseDialog(onAnswer = onAnswerPreviousPurchase, texts = texts)
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val wide = maxWidth >= 600.dp
        val contentModifier = if (wide) {
            Modifier.fillMaxWidth().widthIn(max = 560.dp)
        } else {
            Modifier.fillMaxWidth()
        }

        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (wide) 32.dp else 16.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    modifier = contentModifier,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PaywallHeader(texts = texts, headerIcon = headerIcon)

                    state.usage?.let { usage ->
                        UsageMeter(usage = usage, label = texts.usageLabel)
                    }

                    if (state.isPremium) {
                        ActiveSubscriptionCard(
                            subscription = state.subscription,
                            grantedByCentral = state.grantedByCentral,
                            texts = texts,
                            isPurchasing = state.isPurchasing,
                            onManage = { onAction(PaywallAction.ManageSubscription) },
                        )
                        if (state.canChangePlan) {
                            ChangePlanSection(state = state, onAction = onAction, texts = texts, onSelectTier = onSelectTier)
                        }
                    } else {
                        beforePlansContent?.invoke()
                        TierSelector(state = state, texts = texts, onSelectTier = onSelectTier)
                        PlansSection(state = state, onAction = onAction, texts = texts, onRetry = onRetryPlans)
                        afterPlansContent?.invoke()
                        LegalDisclosureSection(texts = texts, onAction = onAction)
                        RestoreButton(
                            isRestoring = state.isPurchasing && state.purchasingPlanId == null,
                            enabled = !state.isPurchasing,
                            texts = texts,
                            onRestore = { onAction(PaywallAction.Restore) },
                        )
                    }

                    NeedHelpSection(
                        title = texts.needHelpTitle,
                        description = texts.needHelpDescription,
                        buttonText = texts.needHelpButton,
                        onOpenDeveloper = { onAction(PaywallAction.OpenDeveloper) },
                    )
                }
            }
            // Fora da rolagem, sempre à vista: no fim da lista o erro ficava abaixo da dobra em tela
            // pequena, e o toque em "Assinar" parecia não ter feito nada.
            state.error?.let { err ->
                ErrorCard(
                    message = err,
                    dismissLabel = texts.errorDismiss,
                    onDismiss = { onAction(PaywallAction.DismissError) },
                    modifier = contentModifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/**
 * Mostra a pergunta da compra anterior numa tela sobre o [PaywallViewModel] (2.403.0). Uma linha, em qualquer
 * ponto da tela; o [PaywallHost] já a tem:
 * ```kotlin
 * PreviousPurchaseQuestionHost(viewModel)
 * ```
 * Enquanto está na composição, o ViewModel sabe que há quem pergunte e liga [PaywallState.asksPreviousPurchase].
 * Sem ela, a pergunta sai em [PaywallState.error].
 *
 * @param question o diálogo; o default é o [PreviousPurchaseDialog]. Fechar sem responder = `onAnswer(true)`.
 */
@Composable
fun PreviousPurchaseQuestionHost(
    viewModel: PaywallViewModel,
    question: @Composable (onAnswer: (completed: Boolean) -> Unit) -> Unit = { PreviousPurchaseDialog(onAnswer = it) },
) {
    DisposableEffect(viewModel) {
        viewModel.questionHostEntered()
        onDispose { viewModel.questionHostLeft() }
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    if (state.paywall.asksPreviousPurchase) {
        question { viewModel.dispatch(PaywallHostAction.AnswerPreviousPurchase(it)) }
    }
}

/**
 * "Você concluiu o pagamento anterior?" (2.403.0), só o diálogo. Sobre o [PaywallViewModel], use
 * [PreviousPurchaseQuestionHost]; com a trava direta, desenhe quando [PurchaseGuard.check] responder
 * `CONFIRM_PREVIOUS`.
 *
 * @param onAnswer `false` = não concluiu; `true` = concluiu, ou fechou sem responder.
 */
@Composable
fun PreviousPurchaseDialog(
    onAnswer: (completed: Boolean) -> Unit,
    texts: PaywallTexts = rememberPaywallTexts(),
) {
    AppDialog(
        show = true,
        onDismiss = { onAnswer(true) },
        title = texts.previousPurchaseTitle,
        // Toque fora sem querer não pode valer como resposta.
        dismissOnClickOutside = false,
        modifier = Modifier.testTag(PaywallTestTags.PERGUNTA_PAGAMENTO),
    ) {
        // Rola se a letra for grande; os botões ficam sempre à vista.
        Text(
            text = texts.previousPurchaseMessage,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        )
        // Empilhados: os dois rótulos são longos demais para caber lado a lado.
        AppButton(
            text = texts.previousPurchasePaid,
            onClick = { onAnswer(true) },
            modifier = Modifier.fillMaxWidth().testTag(PaywallTestTags.BOTAO_JA_PAGUEI),
        )
        OutlinedButton(
            onClick = { onAnswer(false) },
            modifier = Modifier.fillMaxWidth().testTag(PaywallTestTags.BOTAO_NAO_PAGUEI),
        ) {
            Text(texts.previousPurchaseNotPaid)
        }
    }
}

@Composable
private fun PaywallHeader(texts: PaywallTexts, headerIcon: ImageVector?) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Disco de fundo discreto (acento, NUNCA preenchido forte): primaria a 12% sobre o circulo.
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = headerIcon ?: Icons.Filled.WorkspacePremium,
                contentDescription = null,
                modifier = Modifier.size(44.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = texts.headerTitle,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = texts.headerSubtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * Para quem ja assina, com degraus (2.316.0): "Trocar de plano", os chips, os planos (o ativo com
 * "Plano atual", os outros com "Trocar para este plano") e como a troca vale nas lojas.
 */
@Composable
private fun ChangePlanSection(
    state: PaywallState,
    onAction: (PaywallAction) -> Unit,
    texts: PaywallTexts,
    onSelectTier: ((String) -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag(PaywallTestTags.TROCA_DE_PLANO),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            text = texts.changePlanTitle,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        )
        TierSelector(state = state, texts = texts, onSelectTier = onSelectTier)
        PlansSection(state = state, onAction = onAction, texts = texts, changing = true)
        Text(
            text = texts.tierChangeNotice,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().testTag(PaywallTestTags.AVISO_DE_TROCA),
        )
        LegalDisclosureSection(texts = texts, onAction = onAction)
    }
}

/**
 * Chips de degrau (2.316.0) — so com 2+ degraus a venda. `ChoiceChipGroup` quebra linha quando a largura
 * acaba (nenhum degrau some), e cada chip tem id `paywall-degrau-<id>`.
 */
@Composable
private fun TierSelector(
    state: PaywallState,
    texts: PaywallTexts,
    onSelectTier: ((String) -> Unit)?,
) {
    if (state.tiers.size < 2) return
    val selected = state.tiers.firstOrNull { it.id == state.selectedTierId }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = texts.chooseTierLabel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        )
        ChoiceChipGroup(
            options = state.tiers.map(texts::tierLabel),
            selectedIndex = state.tiers.indexOf(selected),
            onOptionSelected = { index -> state.tiers.getOrNull(index)?.let { onSelectTier?.invoke(it.id) } },
            enabled = onSelectTier != null && !state.isPurchasing,
            testTag = PaywallTestTags.SELETOR_DE_DEGRAU,
            optionTestKeys = state.tiers.map { it.id },
        )
        selected?.description?.let { description ->
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PlansSection(
    state: PaywallState,
    onAction: (PaywallAction) -> Unit,
    texts: PaywallTexts,
    changing: Boolean = false,
    onRetry: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = texts.choosePlanLabel,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth(),
        )

        when {
            state.isLoadingPlans -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    CircularProgressIndicator()
                }
            }

            state.plans.isEmpty() -> {
                Text(
                    text = texts.emptyPlans,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // Paywall vazio tem id próprio: a suíte precisa distinguir "não há o que comprar"
                    // (incidente) de "a tela não abriu" (outra falha, outro dono).
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(PaywallTestTags.SEM_PLANOS)
                        .padding(vertical = 16.dp),
                    textAlign = TextAlign.Center,
                )
                onRetry?.let { retry ->
                    AppButton(
                        text = texts.retryPlans,
                        onClick = retry,
                        enabled = !state.isPurchasing,
                        modifier = Modifier.fillMaxWidth().testTag(PaywallTestTags.TENTAR_DE_NOVO),
                    )
                }
            }

            else -> {
                state.plans.forEach { plan ->
                    PlanCard(
                        plan = plan,
                        selected = plan.id == state.selectedPlanId,
                        isPurchasing = state.isPurchasing,
                        isThisPurchasing = state.isPurchasing && state.purchasingPlanId == plan.id,
                        texts = texts,
                        changing = changing,
                        onSelect = { onAction(PaywallAction.SelectPlan(plan.id)) },
                    )
                }
            }
        }
    }
}

/**
 * Card de plano. **Fundo SEMPRE `surface`** (recomendado e nao-recomendado) para legibilidade — o
 * destaque do recomendado/selecionado vem de ACENTOS: borda primaria 2dp, leve elevacao e o badge
 * proeminente. A cor primaria nunca preenche grandes areas (so badge, borda, checks, preco e CTA).
 */
@Composable
private fun PlanCard(
    plan: PaywallPlan,
    selected: Boolean,
    isPurchasing: Boolean,
    isThisPurchasing: Boolean,
    texts: PaywallTexts,
    changing: Boolean,
    onSelect: () -> Unit,
) {
    val highlighted = plan.isRecommended || selected
    // O plano ativo não se compra de novo: card sem clique, botão desligado com "Plano atual".
    val canBuy = !isPurchasing && !plan.isCurrent
    val ctaText = when {
        plan.isCurrent -> texts.currentPlanLabel
        changing -> texts.ctaChangePlan
        else -> texts.ctaLabel(plan)
    }
    val border = if (highlighted) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            // Ancoragem para automação de UI (Maestro/Appium/Compose test). Ver `PaywallTestTags`.
            .testTag(PaywallTestTags.plano(plan))
            .clickable(enabled = canBuy) { onSelect() },
        shape = RoundedCornerShape(20.dp),
        border = border,
        // Fundo branco/surface SEMPRE — sem area preenchida de primaria.
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(
            defaultElevation = if (highlighted) 6.dp else 0.dp,
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp)) {
            if (plan.isRecommended) {
                RecommendedBadge(label = plan.badgeLabel ?: texts.recommendedBadge)
                Spacer(Modifier.height(14.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = plan.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    plan.description?.let { desc ->
                        Text(
                            text = desc,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = plan.priceLabel,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (highlighted) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                    )
                    plan.pricePerMonthLabel?.let { perMonth ->
                        Text(
                            text = perMonth,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            plan.durationLabel?.let { duration ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = duration,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (plan.highlights.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                plan.highlights.forEach { highlight ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // Check num disco discreto de primaria a 12% (acento, nao area cheia).
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = highlight,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            // CTA: recomendado/selecionado em primaria cheia (chamada principal); demais em outlined
            // (acento), preservando "primaria so como acento" no resto do card.
            if (highlighted) {
                AppButton(
                    text = ctaText,
                    onClick = onSelect,
                    enabled = canBuy,
                    isLoading = isThisPurchasing,
                    primaryColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(PaywallTestTags.botaoAssinar(plan)),
                )
            } else {
                OutlinedButton(
                    onClick = onSelect,
                    enabled = canBuy,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .testTag(PaywallTestTags.botaoAssinar(plan)),
                ) {
                    if (isThisPurchasing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(
                            text = ctaText,
                            fontWeight = FontWeight.Medium,
                            color = if (canBuy) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                            },
                        )
                    }
                }
            }

            // Termo de cobrança do trial JUNTO do botão (Apple 3.1.2 / política do Play): duração,
            // preço depois e renovação — com o preço e o período da loja.
            texts.trialTerms(plan)?.let { terms ->
                Spacer(Modifier.height(8.dp))
                Text(
                    text = terms,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(PaywallTestTags.termoDoTrial(plan)),
                )
            }
        }
    }
}

/**
 * Selo "Recomendado" proeminente: pill de cor primaria, leve sombra, icone de estrela e tipografia
 * em bold. Tematizado por `colorScheme.primary`/`onPrimary` (zero cor hardcoded).
 */
@Composable
private fun RecommendedBadge(label: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        shadowElevation = 4.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}

@Composable
private fun ActiveSubscriptionCard(
    subscription: SubscriptionInfo?,
    grantedByCentral: Boolean,
    texts: PaywallTexts,
    isPurchasing: Boolean,
    onManage: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth()
            .testTag(if (grantedByCentral) PaywallTestTags.ACESSO_LIBERADO else PaywallTestTags.ASSINATURA_ATIVA),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(48.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = if (grantedByCentral) texts.grantedTitle else texts.activeTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (grantedByCentral) texts.grantedDescription else texts.activeDescription,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                textAlign = TextAlign.Center,
            )

            // Liberação da central não tem validade de loja nem nada a gerenciar na loja.
            if (grantedByCentral) return@Column

            subscription?.expirationDate?.let { expiration ->
                // Data no formato da REGIAO do aparelho (27/09/2026 no BR, 09/27/2026 nos EUA).
                val formatted = RegionalFormat.formatDateTime(
                    expiration.toEpochMilliseconds(),
                    skeleton = DateSkeletons.SHORT,
                )
                val label = if (subscription.willRenew) texts.renewsAtLabel else texts.expiresAtLabel
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "$label $formatted",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }

            Spacer(Modifier.height(16.dp))
            OutlinedButton(
                onClick = onManage,
                enabled = !isPurchasing,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag(PaywallTestTags.BOTAO_GERENCIAR),
            ) {
                Text(texts.manageSubscription)
            }
        }
    }
}

@Composable
private fun LegalDisclosureSection(
    texts: PaywallTexts,
    onAction: (PaywallAction) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = texts.legalInfoTitle,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = texts.autoRenewalNotice,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = texts.subscriptionDisclosure,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextButton(onClick = { onAction(PaywallAction.Privacy) }) {
                    Text(
                        text = texts.privacyPolicy,
                        style = MaterialTheme.typography.bodySmall,
                        textDecoration = TextDecoration.Underline,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                TextButton(onClick = { onAction(PaywallAction.Terms) }) {
                    Text(
                        text = texts.termsOfUse,
                        style = MaterialTheme.typography.bodySmall,
                        textDecoration = TextDecoration.Underline,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun RestoreButton(
    isRestoring: Boolean,
    enabled: Boolean,
    texts: PaywallTexts,
    onRestore: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center,
    ) {
        TextButton(
            onClick = onRestore,
            enabled = enabled,
            modifier = Modifier.testTag(PaywallTestTags.BOTAO_RESTAURAR),
        ) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (isRestoring) texts.restoring else texts.restore,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ErrorCard(
    message: String,
    dismissLabel: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }.testTag(PaywallTestTags.ERRO),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text(dismissLabel, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}
