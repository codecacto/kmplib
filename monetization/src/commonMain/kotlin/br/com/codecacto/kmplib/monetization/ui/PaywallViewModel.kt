package br.com.codecacto.kmplib.ui.screens.paywall

import androidx.lifecycle.viewModelScope
import br.com.codecacto.kmplib.core.time.MonotonicClock
import br.com.codecacto.kmplib.core.time.MonotonicTimeSource
import br.com.codecacto.kmplib.core.time.millisSince
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.monetization.MonetizationManager
import br.com.codecacto.kmplib.monetization.alert.PaymentAlertKind
import br.com.codecacto.kmplib.monetization.alert.PaymentAlertReporter
import br.com.codecacto.kmplib.monetization.entitlement.EntitlementProvider
import br.com.codecacto.kmplib.monetization.entitlement.OfferingsOutcome
import br.com.codecacto.kmplib.monetization.entitlement.PlansResult
import br.com.codecacto.kmplib.monetization.entitlement.PurchaseManagerEntitlementProvider
import br.com.codecacto.kmplib.monetization.entitlement.PurchaseOutcome
import br.com.codecacto.kmplib.monetization.entitlement.RevenueCatEntitlementProvider
import br.com.codecacto.kmplib.monetization.purchase.PurchaseDoubt
import br.com.codecacto.kmplib.monetization.purchase.PurchaseErrorCode
import br.com.codecacto.kmplib.monetization.purchase.PurchaseGuard
import br.com.codecacto.kmplib.monetization.purchase.PurchaseGuardCheck
import br.com.codecacto.kmplib.monetization.purchase.PurchaseGuardState
import br.com.codecacto.kmplib.monetization.purchase.PurchaseManager
import br.com.codecacto.kmplib.monetization.purchase.PurchasePackage
import br.com.codecacto.kmplib.monetization.purchase.PurchaseStore
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionChange
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionChangeDirection
import br.com.codecacto.kmplib.monetization.purchase.normalizeStoreProductId
import br.com.codecacto.kmplib.monetization.purchase.platformPurchaseStore
import br.com.codecacto.kmplib.monetization.purchase.StoreDeadlines
import br.com.codecacto.kmplib.monetization.purchase.PurchaseIdentity
import br.com.codecacto.kmplib.monetization.purchase.StoreIdentityStatus
import br.com.codecacto.kmplib.monetization.purchase.StoreReadFailure
import br.com.codecacto.kmplib.monetization.purchase.StoreSubscriptionRead
import br.com.codecacto.kmplib.monetization.purchase.StoreSubscriptionAnswer
import br.com.codecacto.kmplib.monetization.purchase.StoreSubscriptionReader
import br.com.codecacto.kmplib.monetization.purchase.DiagnosedStoreSubscriptionReader
import br.com.codecacto.kmplib.monetization.purchase.readSubscriptionAtStore
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionInfo
import br.com.codecacto.kmplib.monetization.purchase.TrialEligibility
import br.com.codecacto.kmplib.monetization.purchase.isPaymentIncident
import br.com.codecacto.kmplib.monetization.purchase.mayHaveCompletedAtStore
import br.com.codecacto.kmplib.monetization.purchase.retryAtStore
import br.com.codecacto.kmplib.monetization.purchase.userMessage
import br.com.codecacto.kmplib.monetization.purchase.withRestoreDeadline
import br.com.codecacto.kmplib.ui.mvi.BaseViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * **O ViewModel do paywall canônico** (2.224.0) — a lógica em volta da [PaywallScreen] que estava
 * copiada à mão em ~15 apps: ler a oferta, montar os planos, cair para a loja quando a oferta central
 * não vem, comprar, restaurar, abrir a gestão de assinatura, reler ao voltar ao primeiro plano e
 * decidir **quando** alertar o fundador.
 *
 * O app só configura ([PaywallConfig]) e injeta; a tela é o [PaywallHost]:
 * ```kotlin
 * // Koin
 * viewModel {
 *     PaywallViewModel(
 *         entitlementProvider = get(),
 *         config = PaywallConfig(termsUrl = AppConfig.termsUrl, privacyUrl = AppConfig.privacyUrl),
 *         paymentAlerts = PaymentAlertReporter(get(), projeto = "meu-app"),
 *     )
 * }
 * // NavHost
 * composable<Route.Premium> {
 *     PaywallHost(koinViewModel(), onClose = nav::popBackStack, onOpenDeveloper = { nav.navigate(Route.Developer) })
 * }
 * ```
 *
 * ## As regras que moram aqui (e não no app)
 *
 * - **Ordem Mensal → Semestral → Anual e selo no de maior duração** — por [toPaywallPlans] /
 *   [toPaywallPlansFromStore] (fonte única, [withDerivedHighlight]). Nada é decidido aqui.
 * - **Oferta central ilegível ≠ vazia** — ver [PaywallOfferSource.CentralWithStoreFallback].
 * - **Releitura que falha não apaga a vitrine** já desenhada; sem nada na tela, a falha vira a
 *   mensagem da lib ("sem conexão…") e dispensá-la tenta de novo.
 * - **Premium = loja**: `isPremium` do provider **ou** a assinatura ativa lida agora (o `StateFlow`
 *   pode chegar um instante atrasado depois do `refresh`). Quem assina vê "assinatura ativa" +
 *   "Gerenciar assinatura" na mesma tela.
 * - **Compra cancelada não é erro**; restaurar sem compra é mensagem, não erro.
 * - **Antes de toda compra a loja é relida, sem cache** (2.405.0): já ativa, a tela mostra a assinatura em vez
 *   de vender; sem resposta, não vende, diz por quê e não deixa nada em dúvida. A decisão é dessa leitura, e não
 *   do que a tela mostrava: assinatura que acabou vira compra normal.
 * - **A conta não pode mudar no meio** (2.405.0): mudou antes da folha, não abre; mudou com ela aberta, o
 *   resultado não aparece para quem entrou.
 * - **Resposta perdida não é recusa** (2.389.0): compra que volta com falha de rede/loja/desconhecida
 *   ([mayHaveCompletedAtStore]) relê a loja antes do erro — quem já foi cobrado vê a assinatura ativa,
 *   não a oferta de novo. Recusa explícita (cartão, permissão, outra conta) mostra o erro direto.
 * - **Compra em dúvida não vira segunda cobrança** (2.403.0): a regra inteira é a do [PurchaseGuard], a mesma
 *   peça que o paywall próprio usa. A orientação deriva da dúvida gravada: volta ao reabrir a tela e não some
 *   ao dispensar o cartão, comprar ou restaurar. Sem espera a cumprir, o toque em comprar pergunta "Você
 *   concluiu o pagamento anterior?" ([PaywallState.asksPreviousPurchase]); só o "não" vende. Tela sem
 *   [PreviousPurchaseQuestionHost] recebe a pergunta em [PaywallState.error]
 *   ([PaywallMessages.previousPurchaseUnconfirmed]), e o "não" é tocar de novo no mesmo plano, de 2 s a 5 min
 *   depois.
 * - **Nada fica travado**: toda leitura que segura os botões tem prazo, e qualquer saída (exceção
 *   inclusive) destrava. Só a folha de compra não tem prazo — a pessoa pode estar pagando.
 * - **Um toque = uma compra**: `isPurchasing` é ligado de forma síncrona antes do `launch`; o segundo
 *   toque (no mesmo plano ou em outro) e o "Restaurar" no meio são ignorados.
 *
 * ## Régua de alertas (GlitchTip → Discord) — nem falso, nem perdido
 *
 * | Situação | Alerta |
 * |---|---|
 * | Oferta central ilegível (e não é o usuário sem rede) | `OfertaCentralIndisponivel` |
 * | Loja respondeu SEM pacote, ou nenhum plano vendável sobrou | `PaywallSemPlano` |
 * | Leitura da loja falhou por incidente (config, loja, desconhecido) | `LojaIndisponivel` |
 * | Compra / restauração falhou por incidente | `CompraFalhou` / `RestauracaoFalhou` |
 * | Loja com teste grátis em produto sem trial (`PaywallTrialPolicy.NoTrial`, 2.357.0) | `TrialForaDaRegra` |
 * | Leitura da assinatura falhou por erro da loja (2.405.0) | `LojaSemResposta` |
 * | Sem rede · demora · conta trocada · cancelamento · cartão recusado · build sem chave (`Indisponivel`) | **nenhum** |
 *
 * O `detalhe` do alerta é técnico (contagens, código), nunca texto do SDK nem dado pessoal.
 *
 * ## Degraus e troca de plano (2.316.0, `PaywallConfig.tiers`)
 *
 * Com uma [PaywallTierConfig], a mesma tela vende uma **escada** (N degraus × Mensal/Semestral/Anual):
 * - os pacotes são separados por degrau pela convenção do provisionador ([PaywallTierKeys]) e cada
 *   degrau tem a sua ordem e o seu selo ([toPaywallTierPlansFromStore]/[toPaywallTierPlans]);
 * - chips de degrau acima dos planos ([PaywallState.tiers]); abre no degrau de
 *   [PaywallTierConfig.initialTier] a partir do **degrau atual vindo de fora**
 *   ([PaywallTierConfig.currentTierId]) ou, sem ele, do produto ativo na loja;
 * - **quem já assina** vê a assinatura ativa E os planos para trocar ([PaywallState.canChangePlan]):
 *   o card do produto ativo diz "Plano atual", e o toque nos outros é a TROCA pela loja
 *   ([EntitlementProvider.changeSubscription]) — Play com o produto antigo e o modo de substituição
 *   ([PaywallTierChangeModes]); App Store no mesmo grupo. Troca que só vale na renovação avisa
 *   ([PaywallMessages.tierChangeScheduled]). Assinatura feita na loja da OUTRA plataforma não troca
 *   aqui ([PaywallMessages.tierChangeOtherStore]) — comprar criaria uma segunda assinatura;
 * - degrau declarado sem nenhum plano vendável na loja some da tela e alerta `PaywallSemPlano`.
 *
 * @param entitlementProvider a loja. App que inicializa o `MonetizationManager` sozinho (depois do
 *   login) usa `PurchaseManagerEntitlementProvider()`; os demais, `createEntitlementProvider(config)`.
 * @param loadMessages textos fora da composição; o default lê o idioma da tela. Teste passa um fixo.
 * @param identityGate a porta da compra (2.233.0): só segue para a loja se a loja está com a conta
 *   logada. O default é `MonetizationManager.ensureIdentityForPurchase()` — que só recusa quando o app
 *   declarou a identidade (`MonetizationManager.bindIdentity`); app sem conta compra como sempre.
 * @param platformStore a loja desta plataforma (2.316.0) — a troca de plano só existe dentro dela.
 *   Default: a do aparelho. Teste passa uma fixa.
 * @param purchaseGuard a trava contra a segunda cobrança; `null` = a do app ([PurchaseGuard.shared]).
 * @param clock mede o intervalo entre a pergunta em mensagem e o toque que a responde. Teste passa um fixo.
 */
class PaywallViewModel(
    private val entitlementProvider: EntitlementProvider,
    private val config: PaywallConfig,
    private val paymentAlerts: PaymentAlertReporter,
    private val loadMessages: suspend () -> PaywallMessages = ::loadPaywallMessages,
    private val identityGate: suspend () -> StoreIdentityStatus = defaultIdentityGate,
    private val platformStore: () -> PurchaseStore = ::platformPurchaseStore,
    private val purchaseGuard: PurchaseGuard? = null,
    private val clock: MonotonicTimeSource = MonotonicClock,
) : BaseViewModel<PaywallHostState, PaywallHostAction, PaywallHostEffect>(PaywallHostState()) {

    private var cachedMessages: PaywallMessages? = null

    /** Muda a cada compra/restauração: a leitura da oferta que começou antes não sobrescreve o resultado. */
    private var storeTurn = 0
    private var loadJob: Job? = null

    /** A conta já usou o trial na outra ponta: compra sem a fase grátis onde a loja deixa. */
    private var withoutFreeTrial: Boolean = false

    /** Planos por degrau da última leitura bem-sucedida (só com `config.tiers`). */
    private var tierPlans: Map<String, List<PaywallPlan>> = emptyMap()

    /** Pacotes da última leitura, por `packageId` — o produto de cada card na troca de plano. */
    private var lastPackages: Map<String, PurchasePackage> = emptyMap()

    /** A pessoa trocou de degrau nos chips: a releitura não a devolve ao degrau inicial. */
    private var tierPickedByUser: Boolean = false

    /**
     * `SelectTier` que chegou antes de a vitrine carregar (2.317.0): guardado e aplicado quando os
     * degraus chegam. Antes era descartado e a tela abria no degrau da regra.
     */
    private var pendingTierId: String? = null

    /** Provider sem repositório (dublê) tem a trava dele, para um não contaminar o outro. */
    private val doubleGuard by lazy { PurchaseGuard.forDouble(entitlementProvider) }
    private val guard: PurchaseGuard
        get() = purchaseGuard ?: if (PurchaseManager.repository != null) PurchaseGuard.shared else doubleGuard

    private var observedGuard: PurchaseGuard? = null
    private var guardJob: Job? = null

    /** A folha aberta agora é de uma compra que começou em outra tela (fechada, ou destruída pelo sistema). */
    private var purchaseFromOtherScreen: Boolean = false
    private var consultJob: Job? = null

    /** A pergunta na tela: o plano que a pessoa quis comprar e a dúvida que ela está vendo. */
    private data class Question(val packageId: String, val doubt: PurchaseDoubt)
    private var question: Question? = null

    /** Quantos [PreviousPurchaseQuestionHost] estão na composição. Contador: na troca de tela, dois convivem. */
    private var questionHosts = 0

    /** A pergunta que saiu como mensagem, por não haver quem a mostrasse. */
    private data class AskedInMessage(val packageId: String, val doubt: PurchaseDoubt, val atMillis: Long)
    private var askedInMessage: AskedInMessage? = null

    internal fun questionHostEntered() {
        questionHosts++
    }

    internal fun questionHostLeft() {
        questionHosts--
    }

    /** A conta na loja agora; `null` = o repositório não sabe dizer. */
    private fun storeAccount(): String? = PurchaseManager.currentAppUserId()

    /** Quem comprou não é mais quem está na loja. Compra anônima segue com quem entrou: a loja a transfere. */
    private fun accountLeft(buyer: String?): Boolean {
        val now = storeAccount()
        return buyer != null && now != null && buyer != now && !PurchaseIdentity.isAnonymous(buyer)
    }

    /** A porta da identidade para mostrar ou encerrar algo, sem compra: não alerta compra recusada. */
    private suspend fun quietIdentity(): StoreIdentityStatus = try {
        withTimeoutOrNull(StoreDeadlines.READ_MS) {
            if (identityGate === defaultIdentityGate) MonetizationManager.ensureIdentityQuietly() else identityGate()
        } ?: StoreIdentityStatus.MISMATCH
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "porta da identidade falhou (${e::class.simpleName})")
        StoreIdentityStatus.MISMATCH
    }

    private suspend fun messages(): PaywallMessages =
        cachedMessages ?: loadMessages().also { cachedMessages = it }

    override fun onAction(action: PaywallHostAction) {
        when (action) {
            PaywallHostAction.Load -> load(forceReload = false, fromGesture = false)
            PaywallHostAction.Refresh -> load(forceReload = true, fromGesture = true)
            is PaywallHostAction.ShowUsage -> setState { copy(paywall = paywall.copy(usage = action.usage)) }
            is PaywallHostAction.Paywall -> handlePaywall(action.action)
            is PaywallHostAction.SelectTier -> selectTier(action.tierId)
            is PaywallHostAction.AnswerPreviousPurchase -> answerPreviousPurchase(action.completed)
        }
    }

    private fun selectTier(tierId: String) {
        if (currentState.paywall.isPurchasing) return
        if (tierPlans.isEmpty()) {
            // Vitrine ainda não chegou: guarda a escolha para quando os degraus vierem.
            pendingTierId = tierId.trim().takeIf { it.isNotEmpty() }
            return
        }
        val key = tierPlans.keys.firstOrNull { it.equals(tierId, ignoreCase = true) } ?: return
        val plans = tierPlans.getValue(key)
        tierPickedByUser = true
        setState {
            copy(
                paywall = paywall.copy(
                    selectedTierId = key,
                    plans = plans,
                    selectedPlanId = selectedPlanFor(plans, null),
                ),
            )
        }
    }

    // ---------------------------------------------------------------- leitura da oferta

    private fun load(forceReload: Boolean, fromGesture: Boolean) {
        observeGuard()
        if (currentState.paywall.isPurchasing) {
            // Voltar da folha de compra da loja também é um ON_RESUME: reler a oferta no meio da compra
            // atropelaria o resultado dela. Só a consulta à loja anda, e os botões continuam presos.
            consultStoreWhilePurchasing()
            if (!purchaseFromOtherScreen || currentState.paywall.plans.isNotEmpty()) return
        }
        loadJob?.cancel()
        setState {
            copy(
                isRefreshing = fromGesture,
                // Esqueleto só quando não há nada na tela e não é o gesto (que tem indicador próprio).
                paywall = paywall.copy(
                    isLoadingPlans = !fromGesture && paywall.plans.isEmpty() && !paywall.isPremium,
                ),
            )
        }
        val turn = storeTurn
        loadJob = viewModelScope.launch {
            try {
                readOffer(forceReload, turn)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w(TAG, "leitura do paywall falhou (${e::class.simpleName})")
                val m = messages()
                setState {
                    val error = when {
                        storeTurn != turn -> paywall.error
                        paywall.plans.isEmpty() -> guidance(m) ?: PurchaseErrorCode.UNKNOWN.userMessage(m.purchaseErrors)
                        else -> guidance(m) ?: paywall.openQuestionMessage(m)
                    }
                    copy(isRefreshing = false, paywall = paywall.copy(isLoadingPlans = false, error = error))
                }
            }
        }
    }

    /** @param turn o [storeTurn] de quando a leitura começou. */
    private suspend fun readOffer(forceReload: Boolean, turn: Int) {
        val m = messages()
        guard.restore()

        val central = config.offerSource as? PaywallOfferSource.CentralWithStoreFallback
        val tierConfig = config.tiers
        val noTrialByRule = !config.trialPolicy.offersTrial
        // Tudo em paralelo e cada leitura com o seu prazo: nenhuma segura a tela além de 15 s, e a que não
        // respondeu cai na reserva dela.
        val read = coroutineScope {
            val refresh = async { refreshAccess() }
            val c = async {
                central?.let { withTimeoutOrNull(StoreDeadlines.READ_MS) { it.readPlans(forceReload) } ?: PlansResult.Unavailable(null) }
            }
            val t = async { withTimeoutOrNull(StoreDeadlines.READ_MS) { readTrialUsed() } ?: false }
            val s = async { readStoreOffer(noTrialByRule) { t.await() } }
            val d = async { withTimeoutOrNull(StoreDeadlines.READ_MS) { tierConfig?.let { readCurrentTier(it) } } }
            refresh.await()
            val (storeRead, shelf) = s.await()
            OfferRead(c.await(), storeRead, shelf, t.await(), d.await())
        }
        val centralResult = read.central
        val storeRead = read.store
        val trialUsed = read.trialUsed
        val outsideTier = read.outsideTier
        // Produto sem trial por regra (2.357.0): a oferta introdutória que a loja trouxer é tratada
        // como trial já usado — e a fábrica é avisada para corrigir o produto.
        if (noTrialByRule) reportUnexpectedTrial(storeRead)
        val skipTrial = trialUsed || noTrialByRule
        withoutFreeTrial = skipTrial
        val store = read.shelf

        if (tierConfig != null) {
            applyTierOffer(tierConfig, central != null, centralResult, store, skipTrial, outsideTier, m, turn)
            return
        }

        val packages = packagesFor(store.pacotes, skipTrial)
        if (store !is OfferingsOutcome.Falha) lastPackages = packages.associateBy { it.packageId }
        val plans = buildPlans(centralResult, packages, m)
        reportOffer(central != null, centralResult, store, plans)

        val subscription = readOwnSubscription()
        val isPremium = entitlementProvider.isPremium.value || subscription?.isActive == true

        setState {
            // Releitura que FALHOU não apaga a vitrine que já estava na tela.
            val shown = if (store is OfferingsOutcome.Falha && paywall.plans.isNotEmpty()) paywall.plans else plans
            val shelf = paywall.copy(
                plans = shown,
                isLoadingPlans = false,
                selectedPlanId = selectedPlanFor(shown, paywall.selectedPlanId),
            )
            copy(
                isRefreshing = false,
                paywall = shelf.withAccessRead(turn, isPremium, subscription, offerError(store, shown, m), m),
            )
        }
    }

    /**
     * A assinatura para mostrar, e que encerra a compra em dúvida. Ativa com a loja em outra conta, não é de quem
     * está na tela: conta como não lida.
     */
    private suspend fun readOwnSubscription(): SubscriptionInfo? {
        val read = readSubscription() ?: return null
        if (!read.isActive) return read
        val identity = quietIdentity()
        if (identity.allowsPurchase) guard.onSubscriptionRead(read)
        return read.takeIf { identity != StoreIdentityStatus.MISMATCH }
    }

    /** Leitura da loja que falhou sem nada na tela vira a mensagem da lib. */
    private fun offerError(store: OfferingsOutcome, shown: List<PaywallPlan>, m: PaywallMessages): String? =
        if (store is OfferingsOutcome.Falha && shown.isEmpty()) store.code.userMessage(m.purchaseErrors) else null

    /**
     * O acesso lido junto com a oferta. Leitura que começou antes de uma compra ou restauração traz só a
     * vitrine: o acesso, a espera e a mensagem são do resultado da compra, que é mais novo.
     */
    private fun PaywallState.withAccessRead(
        turn: Int,
        premium: Boolean,
        read: SubscriptionInfo?,
        offerError: String?,
        m: PaywallMessages,
    ): PaywallState {
        if (turn != storeTurn) return this
        return copy(
            isPremium = premium,
            pendingPurchasePlanId = waitingPlanId(premium),
            subscription = if (premium) read else null,
            grantedByCentral = premium && isGrantedByCentral(read),
            error = guidance(m, premium) ?: offerError ?: openQuestionMessage(m).takeIf { !premium },
        )
    }

    /** A pergunta em mensagem que ainda está na tela e ainda aceita resposta: reler a oferta não a apaga. */
    private fun PaywallState.openQuestionMessage(m: PaywallMessages): String? =
        error?.takeIf { it == m.previousPurchaseUnconfirmed && (askedInMessage?.ageMillis() ?: Long.MAX_VALUE) <= RETAP_MAX_MS }

    /** `null` = o aparelho reiniciou. */
    private fun AskedInMessage.ageMillis(): Long? = clock.millisSince(atMillis)

    // ---------------------------------------------------------------- compra em dúvida (2.403.0)

    private fun doubt(premium: Boolean): PurchaseDoubt? = guard.state.value.let { s ->
        // Com acesso já liberado, só a troca de plano ainda tem o que esperar. Vencidas as 72 h, a vitrine
        // volta: é o toque no plano que leva à pergunta.
        s.doubt?.takeIf { s.guidance != null && (!premium || it.previousStoreProductId != null) }
    }

    /** O plano que a tela mostra como "em espera". */
    private fun waitingPlanId(premium: Boolean = currentState.paywall.isPremium): String? = doubt(premium)?.productId

    /** A orientação de não pagar de novo, enquanto houver compra em espera. */
    private fun guidance(m: PaywallMessages, premium: Boolean = currentState.paywall.isPremium): String? =
        doubt(premium)?.code?.userMessage(m.purchaseErrors)

    /** Acompanha a trava: compra vinda de outra tela e confirmação que chega depois. */
    private fun observeGuard() {
        val current = guard
        current.publish()
        if (observedGuard !== current) {
            observedGuard = current
            guardJob?.cancel()
            var hadDoubt = current.state.value.doubt != null
            guardJob = viewModelScope.launch {
                current.state.collect { s ->
                    val confirmed = hadDoubt && s.doubt == null && s.isConfirmed
                    hadDoubt = s.doubt != null
                    // A dúvida acabou por outro caminho: não há mais o que perguntar.
                    if (s.doubt == null) {
                        closeQuestion()
                        dropQuestionMessage()
                    }
                    followOtherScreen(s)
                    if (confirmed) launch { showLateConfirmation() }
                }
            }
        }
        followOtherScreen(current.state.value)
    }

    /** A loja respondeu tarde: a tela aberta vira "assinatura ativa" sozinha, se a loja está com esta conta. */
    private suspend fun showLateConfirmation() {
        fun alreadyHandled() = currentState.paywall.let { it.isPurchasing || it.isPremium }
        if (alreadyHandled() || !quietIdentity().allowsPurchase || alreadyHandled()) return
        storeTurn++
        finish(PurchaseOutcome.Ativado, PaymentAlertKind.CompraFalhou)
    }

    /** Folha aberta por uma tela que já não existe: os botões ficam presos até ela terminar. */
    private fun followOtherScreen(s: PurchaseGuardState) {
        val plan = s.purchasingProductId
        if (plan != null && !currentState.paywall.isPurchasing) {
            purchaseFromOtherScreen = true
            setState { copy(paywall = paywall.copy(isPurchasing = true, purchasingPlanId = plan)) }
        } else if (plan == null && purchaseFromOtherScreen) {
            purchaseFromOtherScreen = false
            unlock()
            load(forceReload = false, fromGesture = false)
        }
    }

    /** Com a folha aberta, a loja pode já ter concluído: ativa, libera; senão, nada muda. */
    private fun consultStoreWhilePurchasing() {
        val s = guard.state.value
        // Restauração também liga `isPurchasing`, e não há compra a conferir.
        if (s.purchasingProductId == null && !s.isConfirmed) return
        // Com assinatura antes da folha, "ativa" pode ser a antiga.
        if (s.doubt?.previousStoreProductId != null || currentState.paywall.isPremium) return
        if (consultJob?.isActive == true) return
        consultJob = viewModelScope.launch {
            // Sem corrigir a loja: trocar a conta dela com a folha aberta mexeria na compra em curso.
            fun ownStore() = identityGate !== defaultIdentityGate || MonetizationManager.currentIdentityStatus.allowsPurchase
            if (!ownStore()) return@launch
            val buyer = storeAccount()
            val answer = readStore().answer as? StoreSubscriptionAnswer.Active ?: return@launch
            if (!ownStore() || accountLeft(buyer)) return@launch
            if (!currentState.paywall.isPurchasing) return@launch
            storeTurn++
            purchaseFromOtherScreen = false
            finish(PurchaseOutcome.Ativado, PaymentAlertKind.CompraFalhou, confirmed = answer.info)
        }
    }

    /** O estado do acesso, com prazo: desatualizado, não impede mostrar a oferta. */
    private suspend fun refreshAccess() {
        withTimeoutOrNull(StoreDeadlines.READ_MS) {
            try {
                val s = guard.state.value
                // Com compra em dúvida, o cache é justamente o de antes da aprovação.
                if (s.doubt != null && s.purchasingProductId == null && quietIdentity().allowsPurchase) {
                    guard.check { readStore().also { reportSilentStore(it, "abertura") }.answer }
                }
                entitlementProvider.refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w(TAG, "refresh da loja falhou (${e::class.simpleName})")
            }
        }
    }

    /**
     * A oferta da loja como ela veio e a que vai para a tela (sem trial, quando já usado), num prazo só.
     * Loja muda = [PurchaseErrorCode.NETWORK_ERROR].
     */
    private suspend fun readStoreOffer(
        noTrialByRule: Boolean,
        trialUsed: suspend () -> Boolean,
    ): Pair<OfferingsOutcome, OfferingsOutcome> {
        var read: OfferingsOutcome? = null
        val shelf = withTimeoutOrNull(StoreDeadlines.READ_MS) {
            val offer = entitlementProvider.loadOfferings()
            read = offer
            if (noTrialByRule || trialUsed()) offeringForUsedTrial(offer) else offer
        }
        val base = read ?: OfferingsOutcome.Falha("a loja não respondeu no prazo", PurchaseErrorCode.NETWORK_ERROR)
        return base to (shelf ?: base)
    }

    /** A assinatura, com prazo. Falha ou demora = `null`. */
    private suspend fun readSubscription(): SubscriptionInfo? = withTimeoutOrNull(StoreDeadlines.READ_MS) {
        try {
            entitlementProvider.subscriptionInfo()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "leitura da assinatura falhou (${e::class.simpleName})")
            null
        }
    }

    // ---------------------------------------------------------------- degraus (2.316.0)

    private data class OfferRead(
        val central: PlansResult?,
        val store: OfferingsOutcome,
        /** A que vai para a tela: [store], ou a oferta sem trial. */
        val shelf: OfferingsOutcome,
        val trialUsed: Boolean,
        val outsideTier: String?,
    )

    /** Degrau atual vindo de fora (backend). Falha de leitura = `null`: vale o da loja. */
    private suspend fun readCurrentTier(tiers: PaywallTierConfig): String? = try {
        tiers.currentTierId()?.trim()?.takeIf { it.isNotEmpty() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "leitura do degrau atual falhou (${e::class.simpleName}) — vale o da loja")
        null
    }

    /**
     * A vitrine por degrau: planos de cada degrau, chips, degrau selecionado, plano atual marcado e, para
     * quem já assina, a troca. Leitura da loja que FALHOU não apaga o que já estava na tela.
     */
    private suspend fun applyTierOffer(
        tierConfig: PaywallTierConfig,
        usesCentral: Boolean,
        centralResult: PlansResult?,
        store: OfferingsOutcome,
        trialUsed: Boolean,
        outsideTier: String?,
        m: PaywallMessages,
        turn: Int,
    ) {
        val packages = packagesFor(store.pacotes, trialUsed)
        val byTier = buildTierPlans(tierConfig, centralResult, packages, m)
        val allPlans = byTier.flatMap { it.plans }
        reportOffer(usesCentral, centralResult, store, allPlans)
        reportEmptyTiers(store, byTier, allPlans)

        val subscription = readOwnSubscription()
        val isPremium = entitlementProvider.isPremium.value || subscription?.isActive == true
        val activeProduct = subscription?.takeIf { isPremium }?.productId?.takeIf { it.isNotBlank() }
        val ids = tierConfig.tiers.map { it.id }
        val currentTierId = outsideTier
            ?.let { id -> tierConfig.tiers.firstOrNull { it.id.equals(id, ignoreCase = true) }?.id }
            ?: activeProduct?.let { PaywallTierKeys.fromProductId(it, ids)?.tierId }
        val byPackage = packages.associateBy { it.packageId }

        val failedWithShelf = store is OfferingsOutcome.Falha && tierPlans.isNotEmpty()
        if (!failedWithShelf) {
            lastPackages = byPackage
            tierPlans = byTier.filter { it.plans.isNotEmpty() }.associate { tp ->
                tp.tier.id to tp.plans.map { plan ->
                    val current = activeProduct != null && byPackage[plan.id]?.storeProductId
                        ?.let { normalizeStoreProductId(it).equals(normalizeStoreProductId(activeProduct), ignoreCase = true) } == true
                    // Quem já assina TROCA de plano: período grátis não se oferece na troca.
                    plan.copy(isCurrent = current, trial = if (isPremium) null else plan.trial)
                }
            }
        }
        val visible = tierConfig.tiers.filter { t -> tierPlans.containsKey(t.id) }.sortedBy { it.order }
        val pending = pendingTierId?.let { id -> tierPlans.keys.firstOrNull { it.equals(id, ignoreCase = true) } }
        if (tierPlans.isNotEmpty()) pendingTierId = null
        if (pending != null) tierPickedByUser = true
        val previous = pending
            ?: currentState.paywall.selectedTierId?.takeIf { tierPickedByUser && tierPlans.containsKey(it) }
        val selected = previous ?: initialPaywallTier(
            available = visible,
            currentTierId = currentTierId,
            rule = tierConfig.initialTier,
            allTiers = tierConfig.tiers,
            preferredTierId = tierConfig.initialTierId,
        )
        val shown = selected?.let { tierPlans[it] }.orEmpty()
        val options = visible.map { t ->
            PaywallTierOption(id = t.id, name = t.name, description = t.description, isCurrent = t.id == currentTierId)
        }

        setState {
            val shelf = paywall.copy(
                plans = shown,
                isLoadingPlans = false,
                selectedPlanId = selectedPlanFor(shown, paywall.selectedPlanId),
                tiers = options,
                selectedTierId = selected,
                currentTierId = currentTierId,
                // Troca de plano só para assinatura DA LOJA — liberação da central não tem o que trocar.
                canChangePlan = if (turn == storeTurn) {
                    subscription?.isActive == true && shown.isNotEmpty()
                } else {
                    paywall.canChangePlan
                },
            )
            copy(
                isRefreshing = false,
                paywall = shelf.withAccessRead(turn, isPremium, subscription, offerError(store, shown, m), m),
            )
        }
    }

    private fun buildTierPlans(
        tierConfig: PaywallTierConfig,
        central: PlansResult?,
        packages: List<PurchasePackage>,
        m: PaywallMessages,
    ): List<PaywallTierPlans> {
        val byTier = if (central is PlansResult.Available) {
            central.plans.toPaywallTierPlans(
                packages = packages,
                tiers = tierConfig.tiers,
                recommendedDurationMonths = config.recommendedDurationMonths,
                durationLabel = m.planLabels::durationLabel,
                trialLabel = m.planLabels::trialLabel,
            )
        } else {
            packages.toPaywallTierPlansFromStore(
                tiers = tierConfig.tiers,
                recommendedDurationMonths = config.recommendedDurationMonths,
                planName = m.planLabels::planName,
                durationLabel = m.planLabels::durationLabel,
                highlights = config.storeHighlights,
                trialLabel = m.planLabels::trialLabel,
            )
        }
        val savings = config.savings ?: return byTier
        return byTier.map { tp ->
            val tierPackages = packages.filter { pkg -> tp.plans.any { it.id == pkg.packageId } }
            tp.copy(
                plans = tp.plans.withStoreSavings(
                    packages = tierPackages,
                    badgeLabel = if (savings.badge) (savings.badgeLabel ?: m::savingsLabel) else null,
                    pricePerMonthLabel = savings.pricePerMonthLabel,
                ),
            )
        }
    }

    /**
     * Degrau declarado sem plano vendável, com a loja respondendo e os OUTROS degraus à venda: o catálogo
     * da loja está fora do manifesto (package ausente). Todos vazios já é o `PaywallSemPlano` geral.
     */
    private fun reportEmptyTiers(store: OfferingsOutcome, byTier: List<PaywallTierPlans>, allPlans: List<PaywallPlan>) {
        if (store !is OfferingsOutcome.Disponivel || allPlans.isEmpty()) return
        val empty = byTier.filter { it.plans.isEmpty() }.map { it.tier.id }
        if (empty.isEmpty()) return
        paymentAlerts.report(
            PaymentAlertKind.PaywallSemPlano,
            detalhe = "degraus-sem-plano=${empty.joinToString(",").take(MAX_DETAIL)} pacotes=${store.pacotes.size}",
        )
    }

    /** O que um toque num plano faz, com degraus: compra normal, troca pela loja, ou nada (outra loja). */
    private sealed interface TierPurchase {
        data object Normal : TierPurchase
        data object OtherStore : TierPurchase
        data class Change(val change: SubscriptionChange, val direction: SubscriptionChangeDirection?) : TierPurchase
    }

    /** @param sub a assinatura ativa que a loja acabou de mostrar; `null` = nenhuma. */
    private fun tierPurchaseFor(packageId: String, sub: SubscriptionInfo?): TierPurchase {
        val tiers = config.tiers ?: return TierPurchase.Normal
        if (sub == null) return TierPurchase.Normal
        val active = sub.productId?.takeIf { it.isNotBlank() } ?: return TierPurchase.Normal
        when (sub.store) {
            // Promocional, Stripe, Test Store: não há assinatura NESTA loja para substituir.
            PurchaseStore.UNKNOWN -> return TierPurchase.Normal
            null -> Unit
            else -> if (sub.store != platformStore()) return TierPurchase.OtherStore
        }
        val target = lastPackages[packageId]
            ?: return TierPurchase.Change(SubscriptionChange(active, tiers.changeModes.unknownCurrent), null)
        val ids = tiers.tiers.map { it.id }
        val targetRef = PaywallTierKeys.of(target, ids)
            ?: return TierPurchase.Change(SubscriptionChange(active, tiers.changeModes.unknownCurrent), null)
        val currentPackage = lastPackages.values.firstOrNull {
            normalizeStoreProductId(it.storeProductId).equals(normalizeStoreProductId(active), ignoreCase = true)
        }
        val currentRef = currentPackage?.let { PaywallTierKeys.of(it, ids) } ?: PaywallTierKeys.fromProductId(active, ids)
        val decision = decidePaywallTierChange(currentRef, targetRef, tiers.tiers, tiers.changeModes, currentPackage, target)
        return TierPurchase.Change(SubscriptionChange(active, decision.replacementMode), decision.direction)
    }

    // ---------------------------------------------------------------- uma conta = um trial

    /** Trial já usado na outra ponta (backend). Falha de leitura = `false`: a loja decide. */
    private suspend fun readTrialUsed(): Boolean = try {
        config.trialPolicy.alreadyUsed()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        // Só o tipo: a mensagem de uma falha de rede pode trazer URL/corpo.
        AppLogger.w(TAG, "leitura do trial usado falhou (${e::class.simpleName}) — a loja decide")
        false
    }

    /**
     * Produto sem trial por regra ([PaywallTrialPolicy.offersTrial] `false`) com oferta grátis na loja:
     * alerta `TrialForaDaRegra` (uma vez por sessão). O detalhe é só contagem — nunca id de produto.
     */
    private fun reportUnexpectedTrial(store: OfferingsOutcome) {
        val withTrial = store.pacotes.filter { it.freeTrial != null }
        if (withTrial.isEmpty()) return
        val unskippable = withTrial.count { !it.canSkipFreeTrial }
        AppLogger.w(TAG, "loja trouxe teste grátis em produto sem trial (${withTrial.size} pacote(s))")
        paymentAlerts.report(
            PaymentAlertKind.TrialForaDaRegra,
            detalhe = "pacotes-com-trial=${withTrial.size} sem-como-pular=$unskippable pacotes=${store.pacotes.size}",
        )
    }

    /**
     * Opção B do iOS (docs/43 §6): se há pacote com trial que a loja NÃO deixa pular e o app
     * configurou o offering sem trial, a vitrine vem dele. Offering sem trial vazio ou ilegível volta
     * ao catálogo normal — com o card dizendo a verdade (a Apple dará o trial), nunca com tela vazia.
     */
    private suspend fun offeringForUsedTrial(store: OfferingsOutcome): OfferingsOutcome {
        val alternative = config.trialPolicy.offeringWithoutTrial ?: return store
        val needs = store.pacotes.any { it.offerableFreeTrial != null && !it.canSkipFreeTrial }
        if (!needs) return store
        val other = entitlementProvider.loadOfferings(alternative)
        return if (other is OfferingsOutcome.Disponivel && other.pacotes.isNotEmpty()) {
            other
        } else {
            AppLogger.w(TAG, "offering sem trial '$alternative' indisponível — catálogo normal")
            store
        }
    }

    /**
     * Com o trial já usado, o pacote que a loja deixa comprar SEM a fase grátis (Play) deixa de
     * mostrá-la — a compra vai pelo plano base ([withoutFreeTrial]). O que a loja não deixa pular
     * (iOS sem offering alternativo) fica como a loja disse: é o que vai acontecer na compra.
     */
    private fun packagesFor(packages: List<PurchasePackage>, trialUsed: Boolean): List<PurchasePackage> =
        if (!trialUsed) {
            packages
        } else {
            packages.map { if (it.canSkipFreeTrial) it.copy(trialEligibility = TrialEligibility.INELIGIBLE) else it }
        }

    private fun buildPlans(central: PlansResult?, packages: List<PurchasePackage>, m: PaywallMessages): List<PaywallPlan> {
        val plans = if (central is PlansResult.Available) {
            central.plans.toPaywallPlans(
                packages = packages,
                recommendedDurationMonths = config.recommendedDurationMonths,
                durationLabel = m.planLabels::durationLabel,
                trialLabel = m.planLabels::trialLabel,
            )
        } else {
            // Só loja (configurado) ou FALLBACK (central ilegível): mesma função, mais restritiva.
            packages.toPaywallPlansFromStore(
                recommendedDurationMonths = config.recommendedDurationMonths,
                planName = m.planLabels::planName,
                durationLabel = m.planLabels::durationLabel,
                highlights = config.storeHighlights,
                trialLabel = m.planLabels::trialLabel,
            )
        }
        val savings = config.savings ?: return plans
        return plans.withStoreSavings(
            packages = packages,
            badgeLabel = if (savings.badge) (savings.badgeLabel ?: m::savingsLabel) else null,
            pricePerMonthLabel = savings.pricePerMonthLabel,
        )
    }

    private fun reportOffer(
        usesCentral: Boolean,
        central: PlansResult?,
        store: OfferingsOutcome,
        plans: List<PaywallPlan>,
    ) {
        // Sem rede, a oferta central também não vem — e isso é o usuário, não um incidente.
        val userOffline = store is OfferingsOutcome.Falha && !store.incidente
        if (central is PlansResult.Unavailable && !userOffline) {
            AppLogger.w(TAG, "oferta central indisponível — paywall pela loja")
            paymentAlerts.report(
                PaymentAlertKind.OfertaCentralIndisponivel,
                detalhe = "pacotes=${store.pacotes.size}",
            )
        }
        val origin = when {
            central is PlansResult.Available -> "central"
            usesCentral -> "loja-fallback"
            else -> "loja"
        }
        when (store) {
            OfferingsOutcome.Vazio ->
                paymentAlerts.report(PaymentAlertKind.PaywallSemPlano, detalhe = "oferta=$origin pacotes=0")
            is OfferingsOutcome.Disponivel -> if (plans.isEmpty()) {
                // Há pacote, mas nada vendável: nenhum de duração canônica com preço, ou a oferta
                // central (lida com sucesso) não tem plano ativo que case com a loja.
                paymentAlerts.report(
                    PaymentAlertKind.PaywallSemPlano,
                    detalhe = "oferta=$origin pacotes=${store.pacotes.size} vendaveis=0",
                )
            }
            is OfferingsOutcome.Falha -> if (store.incidente) {
                paymentAlerts.report(PaymentAlertKind.LojaIndisponivel, detalhe = "code=${store.code}")
            }
            // Build sem chave da loja: defeito de build, pego no release — não é alerta de runtime.
            OfferingsOutcome.Indisponivel -> Unit
        }
    }

    // ---------------------------------------------------------------- ações da tela

    private fun handlePaywall(action: PaywallAction) {
        when (action) {
            is PaywallAction.SelectPlan -> purchase(action.planId)
            PaywallAction.Restore -> restore()
            PaywallAction.Privacy -> sendEffect(PaywallHostEffect.OpenUrl(config.privacyUrl))
            PaywallAction.Terms -> sendEffect(PaywallHostEffect.OpenUrl(config.termsUrl))
            PaywallAction.OpenDeveloper -> sendEffect(PaywallHostEffect.OpenDeveloper)
            PaywallAction.ManageSubscription -> sendEffect(PaywallHostEffect.OpenSubscriptionManagement)
            PaywallAction.Back -> {
                askedInMessage = null
                sendEffect(PaywallHostEffect.Close)
            }
            PaywallAction.DismissError -> {
                // A orientação de compra em espera não se dispensa. A pergunta em mensagem sim, e o toque seguinte
                // ainda a responde: há tela que dispensa o erro sozinha logo depois de mostrar.
                val waiting = cachedMessages?.let { guidance(it) }
                setState { copy(paywall = paywall.copy(error = waiting)) }
                // Sem plano na tela (abriu sem rede), dispensar o aviso é tentar de novo.
                if (currentState.paywall.plans.isEmpty() && !currentState.paywall.isPremium) {
                    load(forceReload = false, fromGesture = false)
                }
            }
        }
    }

    /**
     * Corpo comum da compra e da restauração, com `isPurchasing` já ligado. Exceção inesperada vira
     * mensagem; o cancelamento é relançado; e a saída, qualquer que seja, destrava os botões — só os
     * DESTA vez, porque depois do resultado a pessoa já pode ter começado outra.
     */
    private fun launchAtStore(block: suspend (turn: Int) -> Unit) {
        val turn = ++storeTurn
        viewModelScope.launch {
            try {
                guard.restore()
                block(turn)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w(TAG, "compra/restauração interrompida (${e::class.simpleName})")
                val m = cachedMessages ?: PaywallMessages()
                if (storeTurn == turn) {
                    val text = guidance(m) ?: PurchaseErrorCode.UNKNOWN.userMessage(m.purchaseErrors)
                    setState { copy(paywall = paywall.copy(error = text)) }
                }
            } finally {
                if (storeTurn == turn && currentState.paywall.isPurchasing && !purchaseFromOtherScreen) unlock()
            }
        }
    }

    private fun unlock() = setState { copy(paywall = paywall.copy(isPurchasing = false, purchasingPlanId = null)) }

    /** Chamada à loja em que exceção vira falha desconhecida — que relê a loja antes do erro. */
    private suspend fun storeCall(call: suspend () -> PurchaseOutcome): PurchaseOutcome = try {
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "chamada à loja falhou (${e::class.simpleName})")
        PurchaseOutcome.Falha("exceção na chamada à loja", PurchaseErrorCode.UNKNOWN)
    }

    /** Já há assinatura ativa DA LOJA: relê-la não provaria nada sobre uma compra nova. */
    private val hasStoreSubscription: Boolean get() = currentState.paywall.subscription?.isActive == true

    /**
     * Premium antes da compra, pela loja ou por origem desconhecida (a leitura da assinatura falhou). Só a
     * liberação da central não conta: ali a loja ainda não tem assinatura, e a releitura prova a compra.
     */
    private val hadAccessBeforePurchase: Boolean
        get() = hasStoreSubscription || currentState.paywall.let { it.isPremium && !it.grantedByCentral }

    /** Premium na tela sem a central nem a assinatura da loja explicarem: a leitura dela falhou na abertura. */
    private val hasAccessOfUnknownOrigin: Boolean
        get() = currentState.paywall.let { it.isPremium && !it.grantedByCentral && it.subscription?.isActive != true }

    /**
     * O que a loja disse na leitura feita agora, antes de vender.
     *
     * @property active a assinatura ativa, que este toque vai trocar; `null` = nenhuma.
     * @property activeProduct o produto que já estava ativo. Sem ele, a assinatura antiga passaria por prova da
     *   compra nova.
     */
    private class BeforeBuying(val active: SubscriptionInfo?, val activeProduct: String?)

    /** [packageId] = `PaywallPlan.id` (compra pela camada Offerings/Packages, nunca por id cru). */
    private fun purchase(packageId: String) {
        observeGuard()
        // Trava SÍNCRONA (antes do launch): o duplo toque não abre duas compras.
        if (currentState.paywall.isPurchasing) return
        // O card do plano ativo não compra (o botão já vem desligado; isto cobre a tela própria do app).
        if (currentState.paywall.plans.any { it.id == packageId && it.isCurrent }) return
        val saidUnpaid = answeredByTap(packageId)
        closeQuestion()
        setState {
            copy(
                paywall = paywall.copy(
                    selectedPlanId = packageId,
                    isPurchasing = true,
                    purchasingPlanId = packageId,
                    error = cachedMessages?.let { guidance(it) },
                    pendingPurchasePlanId = waitingPlanId(),
                ),
            )
        }
        launchAtStore { turn ->
            if (!identityAllowsPurchase()) return@launchAtStore
            val buyer = storeAccount()
            val before = readBeforeBuying(packageId, saidUnpaid, buyer) ?: return@launchAtStore
            // A consulta feita enquanto isso já liberou o acesso.
            if (storeTurn != turn) return@launchAtStore
            // De novo: a leitura pode ter levado segundos, e a conta pode ser outra.
            if (!identityAllowsPurchase()) return@launchAtStore
            if (accountLeft(buyer)) return@launchAtStore refuseByIdentity()
            val kind = tierPurchaseFor(packageId, before.active)
            if (kind == TierPurchase.OtherStore) {
                val m = messages()
                setState {
                    copy(paywall = paywall.copy(isPurchasing = false, purchasingPlanId = null, error = m.tierChangeOtherStore))
                }
                return@launchAtStore
            }
            val change = kind as? TierPurchase.Change
            val scheduled = change?.direction == SubscriptionChangeDirection.DOWNGRADE ||
                change?.direction == SubscriptionChangeDirection.CROSSGRADE
            val result = guard.purchase(
                productId = packageId,
                storeProductId = lastPackages[packageId]?.storeProductId,
                activeStoreProductId = before.activeProduct,
                takesEffectOnRenewal = scheduled,
            ) {
                storeCall {
                    if (change == null) {
                        entitlementProvider.purchasePackage(packageId, withoutFreeTrial)
                    } else {
                        entitlementProvider.changeSubscription(packageId, change.change)
                    }
                }
            }
            // A consulta feita com a folha aberta já liberou o acesso.
            if (storeTurn != turn) return@launchAtStore
            if (result == null) {
                if (accountLeft(buyer)) return@launchAtStore refuseByIdentity()
                // Uma dúvida entrou depois da conferência.
                val s = guard.state.value
                if (s.asksToConfirm) askPreviousPurchase(packageId, s.doubt) else showWaiting()
                return@launchAtStore
            }
            finish(
                result,
                PaymentAlertKind.CompraFalhou,
                isPurchase = true,
                scheduled = scheduled,
                // Com assinatura antes da folha, a loja "ativa" é a antiga, e não esta compra.
                reconcileLostResult = before.activeProduct == null,
                buyer = buyer,
            )
        }
    }

    /**
     * Relê a loja antes de abrir a folha ([PurchaseGuard.checkBeforeBuying]) e decide pelo que ela disser.
     *
     * @param saidUnpaid a dúvida que este toque respondeu ([answeredByTap]). Só vale depois de a loja, relida
     *   agora, continuar sem a compra.
     * @return `null` = não venda; a tela já diz por quê.
     */
    private suspend fun readBeforeBuying(packageId: String, saidUnpaid: PurchaseDoubt?, buyer: String?): BeforeBuying? {
        val inDoubt = guard.state.value.doubt != null
        var read = StoreSubscriptionRead(StoreSubscriptionAnswer.NoAnswer)
        val check = guard.checkBeforeBuying {
            // Build sem a loja: não há o que cobrar, e a compra responde "indisponível".
            read = if (hasNoStore() && !inDoubt) StoreSubscriptionRead(StoreSubscriptionAnswer.Inactive) else readStore()
            read.answer
        }
        val active = (read.answer as? StoreSubscriptionAnswer.Active)?.info
        when (check) {
            PurchaseGuardCheck.ALLOWED, PurchaseGuardCheck.ALREADY_ACTIVE -> Unit
            PurchaseGuardCheck.WAIT, PurchaseGuardCheck.IN_PROGRESS -> return showWaiting().let { null }
            PurchaseGuardCheck.NO_ANSWER -> {
                reportSilentStore(read, "antes-da-compra")
                val changed = read.answer != StoreSubscriptionAnswer.NoAnswer // respondeu, mas por outra conta
                showWaiting { m -> if (changed) m.identityUnconfirmed else unansweredText(m, read.failure, inDoubt) }
                return null
            }
            PurchaseGuardCheck.UNREADABLE -> return showWaiting { it.purchaseErrors.purchaseRecordUnreadable }.let { null }
            PurchaseGuardCheck.CONFIRM_PREVIOUS -> if (saidUnpaid == null || !guard.confirmUnpaid(saidUnpaid)) {
                askPreviousPurchase(packageId, guard.state.value.doubt)
                return null
            }
        }
        val previousConfirmed = inDoubt && check == PurchaseGuardCheck.ALREADY_ACTIVE && guard.state.value.isConfirmed
        if (previousConfirmed || (active != null && !mayChangeFrom(active, packageId))) {
            finish(PurchaseOutcome.Ativado, PaymentAlertKind.CompraFalhou, confirmed = active, buyer = buyer)
            return null
        }
        if (active != null) return BeforeBuying(active, active.productId)
        if (hasStoreSubscription) {
            // Reembolso ou fim do período com a tela aberta: não há mais o que trocar.
            setState { copy(paywall = paywall.copy(isPremium = paywall.grantedByCentral, subscription = null, canChangePlan = false)) }
            return BeforeBuying(null, null)
        }
        return BeforeBuying(null, UNKNOWN_PRODUCT.takeIf { hasAccessOfUnknownOrigin })
    }

    /**
     * Quem já assina só compra para **trocar** de plano: tela com degraus, que já mostrava o acesso, e um produto
     * diferente do ativo. Fora disso seria uma segunda assinatura.
     */
    private fun mayChangeFrom(active: SubscriptionInfo, packageId: String): Boolean {
        if (config.tiers == null || !hadAccessBeforePurchase) return false
        val current = active.productId?.let(::normalizeStoreProductId)?.takeIf { it.isNotEmpty() } ?: return false
        val target = lastPackages[packageId]?.storeProductId ?: return true
        return !current.equals(normalizeStoreProductId(target), ignoreCase = true)
    }

    private fun hasNoStore(): Boolean = PurchaseManager.repository == null &&
        (entitlementProvider is PurchaseManagerEntitlementProvider || entitlementProvider is RevenueCatEntitlementProvider)

    /** Por que a compra não abriu. Com uma compra em dúvida, a orientação é não pagar de novo. */
    private fun unansweredText(m: PaywallMessages, failure: StoreReadFailure?, inDoubt: Boolean): String = when {
        failure == StoreReadFailure.ACCOUNT_CHANGED -> m.identityUnconfirmed
        inDoubt -> m.purchaseErrors.storeUnanswered
        failure == StoreReadFailure.NO_NETWORK -> m.purchaseErrors.networkError
        else -> m.purchaseErrors.storeError
    }

    /** Erro da loja na leitura é incidente; falta de rede, demora e troca de conta não. */
    private fun reportSilentStore(read: StoreSubscriptionRead, moment: String) {
        if (read.failure == StoreReadFailure.STORE_UNAVAILABLE) {
            paymentAlerts.report(PaymentAlertKind.LojaSemResposta, detalhe = "momento=$moment")
        }
    }

    /** Solta os botões e pergunta. Nada é vendido até a pessoa dizer que não pagou. */
    private suspend fun askPreviousPurchase(packageId: String, doubt: PurchaseDoubt?) {
        if (doubt != null && questionHosts == 0) {
            askInMessage(packageId, doubt)
            return
        }
        question = doubt?.let { Question(packageId, it) }
        setState {
            copy(
                paywall = paywall.copy(
                    isPurchasing = false,
                    purchasingPlanId = null,
                    pendingPurchasePlanId = waitingPlanId(),
                    error = null,
                    asksPreviousPurchase = question != null,
                ),
            )
        }
    }

    /** Ninguém na tela mostra a pergunta: ela sai pelo canal de erro, que toda tela já mostra. */
    private suspend fun askInMessage(packageId: String, doubt: PurchaseDoubt) {
        val text = messages().previousPurchaseUnconfirmed
        setState {
            copy(
                paywall = paywall.copy(
                    isPurchasing = false,
                    purchasingPlanId = null,
                    pendingPurchasePlanId = waitingPlanId(),
                    error = text,
                ),
            )
        }
        askedInMessage = AskedInMessage(packageId, doubt, clock.elapsedMillis())
    }

    /**
     * Este toque responde "não concluí" à pergunta em mensagem? Só no mesmo plano, e nem cedo demais (toque
     * repetido, sem ler) nem tarde demais. Qualquer toque em comprar gasta a pergunta: o que não respondeu
     * pergunta de novo, e a contagem recomeça.
     */
    private fun answeredByTap(packageId: String): PurchaseDoubt? {
        val asked = askedInMessage ?: return null
        askedInMessage = null
        val age = asked.ageMillis() ?: return null
        return asked.doubt.takeIf { asked.packageId == packageId && age in RETAP_MIN_MS..RETAP_MAX_MS }
    }

    private fun dropQuestionMessage() {
        askedInMessage = null
        val text = cachedMessages?.previousPurchaseUnconfirmed ?: return
        if (currentState.paywall.error == text) setState { copy(paywall = paywall.copy(error = null)) }
    }

    private fun closeQuestion() {
        question = null
        if (currentState.paywall.asksPreviousPurchase) {
            setState { copy(paywall = paywall.copy(asksPreviousPurchase = false)) }
        }
    }

    private fun answerPreviousPurchase(completed: Boolean) {
        val asked = question ?: return
        closeQuestion()
        viewModelScope.launch {
            if (completed) {
                val m = messages()
                val text = guidance(m) ?: PurchaseErrorCode.PAID_WITHOUT_ACCESS.userMessage(m.purchaseErrors)
                if (!currentState.paywall.isPremium) showError(text)
                return@launch
            }
            // Recusada porque a dúvida mudou: a compra refaz a conferência e, se for o caso, pergunta de novo.
            // Recusada porque ela acabou (a loja confirmou agora): não há o que vender.
            if (guard.confirmUnpaid(asked.doubt) || guard.state.value.doubt != null) purchase(asked.packageId)
        }
    }

    /** Não abriu a folha: solta os botões e mostra a orientação da compra em espera. */
    private suspend fun showWaiting(orElse: ((PaywallMessages) -> String)? = null) {
        val m = messages()
        setState {
            copy(
                paywall = paywall.copy(
                    isPurchasing = false,
                    purchasingPlanId = null,
                    pendingPurchasePlanId = waitingPlanId(),
                    error = guidance(m) ?: orElse?.invoke(m),
                ),
            )
        }
    }

    private fun restore() {
        observeGuard()
        if (currentState.paywall.isPurchasing) return
        // Quem restaura está dizendo que talvez tenha pago.
        askedInMessage = null
        val reconcile = !hadAccessBeforePurchase
        val waiting = cachedMessages?.let { guidance(it) }
        setState {
            copy(paywall = paywall.copy(isPurchasing = true, purchasingPlanId = null, error = waiting))
        }
        launchAtStore {
            if (!identityAllowsPurchase()) return@launchAtStore
            val buyer = storeAccount()
            // Com prazo, porque restaurar não cobra.
            val result = withRestoreDeadline { storeCall { entitlementProvider.restore() } }
                ?: PurchaseOutcome.Falha("restauração sem resposta da loja", PurchaseErrorCode.NETWORK_ERROR)
            finish(result, PaymentAlertKind.RestauracaoFalhou, reconcileLostResult = reconcile, buyer = buyer)
        }
    }

    /**
     * A porta da identidade antes de compra e restauração: com a loja anônima ou na conta anterior do
     * aparelho, a assinatura iria para outra pessoa (ou para ninguém). Recusa com mensagem na tela; o
     * alerta (`CompraSemIdentidade`) já saiu da porta. Falha inesperada ou demora da porta também recusa — na
     * dúvida sobre de quem é a compra, não se vende.
     */
    private suspend fun identityAllowsPurchase(): Boolean {
        val status = try {
            withTimeoutOrNull(StoreDeadlines.READ_MS) { identityGate() } ?: StoreIdentityStatus.MISMATCH
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "porta da identidade falhou (${e::class.simpleName})")
            StoreIdentityStatus.MISMATCH
        }
        if (status.allowsPurchase) return true
        refuseByIdentity()
        return false
    }

    private suspend fun refuseByIdentity() {
        val m = messages()
        setState {
            val text = guidance(m) ?: m.identityUnconfirmed
            copy(paywall = paywall.copy(isPurchasing = false, purchasingPlanId = null, error = text))
        }
    }

    /**
     * O resultado é da conta que comprou, e outra entrou no lugar: ela não vê "comprado" nem o erro do outro. A
     * dúvida, se houver, ficou guardada para quem comprou.
     */
    private fun discardForNewAccount(result: PurchaseOutcome, failureKind: PaymentAlertKind) {
        AppLogger.w(TAG, "a conta na loja mudou durante a compra/restauração: resultado não mostrado")
        if (result is PurchaseOutcome.Falha && result.code.isPaymentIncident) {
            paymentAlerts.report(failureKind, detalhe = "code=${result.code}")
        }
        setState { copy(paywall = paywall.copy(isPurchasing = false, purchasingPlanId = null, error = null)) }
        load(forceReload = false, fromGesture = false)
    }

    /** A loja confirmou a compra de [buyer], seja quem for a conta de agora. Anônima, vale a que a recebeu. */
    private fun confirmAtGuard(info: SubscriptionInfo, buyer: String?) {
        if (PurchaseIdentity.isAnonymous(buyer)) guard.onSubscriptionRead(info) else guard.onSubscriptionRead(info, buyer)
    }

    /**
     * @param scheduled troca que só vale na renovação (descer de degrau, trocar o ciclo): a loja conclui
     *   com sucesso e a assinatura ativa continua a antiga até a data — a tela avisa, não comemora.
     * @param isPurchase `false` = restauração, que não cobra.
     * @param confirmed a assinatura ativa que a consulta à loja já trouxe.
     * @param reconcileLostResult falha que pode ter passado na loja ([mayHaveCompletedAtStore]) relê a
     *   loja e, ativa, vira [PurchaseOutcome.Ativado]. Só quem não tinha assinatura da loja antes (senão a
     *   loja ativa é a assinatura antiga, não esta compra).
     * @param buyer a conta na loja quando a operação começou; mudou, o resultado não é mostrado.
     */
    private suspend fun finish(
        result: PurchaseOutcome,
        failureKind: PaymentAlertKind,
        isPurchase: Boolean = false,
        scheduled: Boolean = false,
        reconcileLostResult: Boolean = false,
        confirmed: SubscriptionInfo? = null,
        buyer: String? = null,
    ) {
        if (accountLeft(buyer)) return discardForNewAccount(result, failureKind)
        val m = messages()
        // A releitura roda com `isPurchasing` ainda ligado: segura o 2º toque e o ON_RESUME.
        // Pago sem acesso já é o fim da insistência do provider: reler aqui só faria a pessoa esperar em dobro.
        val lostCode = (result as? PurchaseOutcome.Falha)?.code?.takeIf {
            reconcileLostResult && it.mayHaveCompletedAtStore && it != PurchaseErrorCode.PAID_WITHOUT_ACCESS
        }
        val check = lostCode?.let { checkStore(it) }
        if (accountLeft(buyer)) return discardForNewAccount(result, failureKind)
        val active = (check as? StoreSubscriptionAnswer.Active)?.info ?: confirmed
        if (check is StoreSubscriptionAnswer.Active) {
            AppLogger.i(TAG, "compra voltou com falha ($lostCode) mas a loja está ativa — tratada como concluída")
        }
        val outcome = if (check is StoreSubscriptionAnswer.Active) PurchaseOutcome.Ativado else result
        unlock()
        when (outcome) {
            PurchaseOutcome.Ativado -> {
                val turn = storeTurn
                setState {
                    copy(paywall = paywall.copy(isPremium = true, pendingPurchasePlanId = null, grantedByCentral = false, error = null))
                }
                active?.let { confirmAtGuard(it, buyer) }
                val subscription = active ?: readSubscription()
                // A leitura leva segundos: a conta pode ter mudado com o acesso já na tela.
                if (accountLeft(buyer)) {
                    if (storeTurn != turn) return load(forceReload = false, fromGesture = false)
                    setState { copy(paywall = paywall.copy(isPremium = false, subscription = null)) }
                    return discardForNewAccount(result, failureKind)
                }
                confirmAtGuard(subscription?.takeIf { it.isActive } ?: SubscriptionInfo(isActive = true), buyer)
                if (storeTurn == turn) {
                    setState {
                        copy(
                            paywall = paywall.copy(
                                subscription = subscription ?: paywall.subscription,
                                // Restaurar com uma troca de plano em espera: a assinatura antiga não a prova.
                                pendingPurchasePlanId = waitingPlanId(premium = true),
                                error = guidance(m, premium = true),
                            ),
                        )
                    }
                }
                if (scheduled) sendEffect(PaywallHostEffect.ShowMessage(m.tierChangeScheduled))
                try {
                    config.onPremiumActivated()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // A compra já aconteceu na loja; um cache que não invalidou não a desfaz.
                    AppLogger.w(TAG, "onPremiumActivated falhou (${e::class.simpleName})")
                }
                if (config.afterActivation == PaywallAfterActivation.Close) {
                    sendEffect(PaywallHostEffect.Close)
                } else if (config.tiers != null) {
                    // Com degraus, a vitrine muda com a compra: o card do plano ativo e a seção de troca.
                    load(forceReload = false, fromGesture = false)
                }
            }
            PurchaseOutcome.NadaParaRestaurar -> {
                // Com pagamento em espera, "nada para restaurar" é o esperado: a orientação continua.
                val waiting = guidance(m)
                if (waiting == null) sendEffect(PaywallHostEffect.ShowMessage(m.nothingToRestore)) else showError(waiting)
            }
            PurchaseOutcome.Cancelado -> guidance(m)?.let { showError(it) }
            PurchaseOutcome.Indisponivel -> showError(guidance(m) ?: m.unavailable)
            is PurchaseOutcome.Falha -> {
                if (outcome.code.isPaymentIncident) {
                    paymentAlerts.report(failureKind, detalhe = "code=${outcome.code}")
                }
                // A loja nem respondeu à conferência: a pessoa pode ter pago, e vale a orientação de esperar.
                // Sem rede, a mensagem da rede é a certa; a próxima compra confere a loja do mesmo jeito.
                val unanswered = check == StoreSubscriptionAnswer.NoAnswer && outcome.code != PurchaseErrorCode.NETWORK_ERROR
                // Só a mensagem: na trava fica o código que a loja deu.
                val shown = if (unanswered && isPurchase) {
                    m.purchaseErrors.storeUnanswered
                } else {
                    outcome.code.userMessage(m.purchaseErrors)
                }
                setState {
                    copy(
                        paywall = paywall.copy(
                            error = guidance(m) ?: shown,
                            pendingPurchasePlanId = waitingPlanId(),
                        ),
                    )
                }
            }
        }
    }

    private fun showError(text: String) = setState { copy(paywall = paywall.copy(error = text)) }

    /**
     * A resposta da compra se perdeu: a loja diz que há assinatura ativa? Insiste até ela responder, dentro
     * de 20 s. Sem rede não insiste, para a mensagem certa não demorar; a próxima compra confere de novo.
     */
    private suspend fun checkStore(code: PurchaseErrorCode): StoreSubscriptionAnswer =
        if (code == PurchaseErrorCode.NETWORK_ERROR) {
            readStore().also { reportSilentStore(it, "depois-da-compra") }.answer
        } else {
            var last: StoreSubscriptionRead? = null
            val answered = retryAtStore(isFinal = { true }) {
                readStore().also { last = it }.answer.takeIf { it != StoreSubscriptionAnswer.NoAnswer }
            }
            if (answered == null) last?.let { reportSilentStore(it, "depois-da-compra") }
            answered ?: StoreSubscriptionAnswer.NoAnswer
        }

    /**
     * A assinatura na loja, lida AGORA e sem cache. Só ela prova a compra: o `isPremium` pode vir da central.
     * Vale a leitura do repositório corrente, que sabe dizer "não respondi" mesmo quando o app embrulha o
     * provider; o caminho do provider é o de dublê sem repositório.
     */
    private suspend fun readStore(): StoreSubscriptionRead {
        val noAnswer = StoreSubscriptionRead(StoreSubscriptionAnswer.NoAnswer)
        return withTimeoutOrNull(StoreDeadlines.READ_MS) {
            try {
                val repository = PurchaseManager.repository
                val provider = entitlementProvider
                when {
                    repository is StoreSubscriptionReader -> repository.readSubscriptionAtStore()
                    provider is DiagnosedStoreSubscriptionReader -> provider.readSubscriptionWithReason()
                    provider is StoreSubscriptionReader ->
                        provider.readSubscriptionFromStore()?.let { StoreSubscriptionRead(answerOf(it)) } ?: noAnswer
                    else -> {
                        provider.refreshFromStore()
                        StoreSubscriptionRead(answerOf(provider.subscriptionInfo()))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLogger.w(TAG, "releitura da loja falhou (${e::class.simpleName})")
                noAnswer
            }
        } ?: noAnswer.copy(failure = StoreReadFailure.TIMEOUT)
    }

    private fun answerOf(info: SubscriptionInfo?): StoreSubscriptionAnswer =
        if (info?.isActive == true) StoreSubscriptionAnswer.Active(info) else StoreSubscriptionAnswer.Inactive

    private companion object {
        const val TAG = "PaywallViewModel"
        const val MAX_DETAIL = 120

        /** Entre a pergunta em mensagem e o toque que a responde. */
        const val RETAP_MIN_MS = 2_000L
        const val RETAP_MAX_MS = 5 * 60_000L

        /** Havia acesso antes da compra, mas a loja não disse de qual produto. */
        const val UNKNOWN_PRODUCT = "desconhecido"

        /** Mantém a escolha se o plano ainda existe; senão, o de destaque; senão, o primeiro. */
        fun selectedPlanFor(plans: List<PaywallPlan>, current: String?): String? =
            current?.takeIf { id -> plans.any { it.id == id } }
                ?: plans.firstOrNull { it.isRecommended }?.id
                ?: plans.firstOrNull()?.id
    }
}

/** A porta padrão da compra. Um valor só, para o ViewModel saber quando o app trocou a dele. */
internal val defaultIdentityGate: suspend () -> StoreIdentityStatus = { MonetizationManager.ensureIdentityForPurchase() }

/**
 * Premium vindo da central (admin global) e não da loja (2.374.1): a central liberou e a loja não tem
 * assinatura ativa. Regra pura do paywall.
 */
internal fun isGrantedByCentral(
    subscription: br.com.codecacto.kmplib.monetization.purchase.SubscriptionInfo?,
    central: br.com.codecacto.kmplib.monetization.entitlement.CentralAccessState =
        br.com.codecacto.kmplib.monetization.MonetizationManager.centralAccess.value,
): Boolean = central.isGranted && subscription?.isActive != true
