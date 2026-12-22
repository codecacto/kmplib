package br.com.codecacto.kmplib.ui.screens.paywall

import br.com.codecacto.kmplib.core.time.MonotonicTimeSource
import br.com.codecacto.kmplib.monetization.alert.PaymentAlertKind
import br.com.codecacto.kmplib.monetization.alert.PaymentAlertReporter
import br.com.codecacto.kmplib.monetization.entitlement.EntitlementProvider
import br.com.codecacto.kmplib.monetization.entitlement.OfferingsOutcome
import br.com.codecacto.kmplib.monetization.entitlement.Plan
import br.com.codecacto.kmplib.monetization.entitlement.PlansResult
import br.com.codecacto.kmplib.monetization.entitlement.PurchaseOutcome
import br.com.codecacto.kmplib.monetization.entitlement.UsageSnapshot
import br.com.codecacto.kmplib.monetization.purchase.FakePurchaseRepository
import br.com.codecacto.kmplib.monetization.purchase.FreeTrialPeriod
import br.com.codecacto.kmplib.monetization.purchase.FreeTrialUnit
import br.com.codecacto.kmplib.monetization.purchase.PurchaseDoubt
import br.com.codecacto.kmplib.monetization.purchase.PurchaseDoubtMemory
import br.com.codecacto.kmplib.monetization.purchase.PurchaseErrorCode
import br.com.codecacto.kmplib.monetization.purchase.PurchaseGuard
import br.com.codecacto.kmplib.monetization.purchase.PurchaseManager
import br.com.codecacto.kmplib.monetization.purchase.PurchasePackage
import br.com.codecacto.kmplib.monetization.purchase.PurchasePackageType
import br.com.codecacto.kmplib.monetization.purchase.PurchaseRepository
import br.com.codecacto.kmplib.monetization.purchase.StoreIdentityStatus
import br.com.codecacto.kmplib.monetization.purchase.StoreSubscriptionAnswer
import br.com.codecacto.kmplib.monetization.purchase.DiagnosedStoreSubscriptionReader
import br.com.codecacto.kmplib.monetization.purchase.StoreReadFailure
import br.com.codecacto.kmplib.monetization.purchase.StoreSubscriptionRead
import br.com.codecacto.kmplib.monetization.purchase.StoreSubscriptionReader
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionInfo
import br.com.codecacto.kmplib.monetization.purchase.TrialEligibility
import br.com.codecacto.kmplib.monetization.purchase.userMessage
import br.com.codecacto.kmplib.observability.CrashLevel
import br.com.codecacto.kmplib.observability.CrashReporter
import br.com.codecacto.kmplib.observability.CrashReporterConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Loja de mentira: devolve o que o teste manda e conta as chamadas. */
private class FakeStore(
    var offerings: OfferingsOutcome = OfferingsOutcome.Indisponivel,
    premium: Boolean = false,
    var purchaseResult: PurchaseOutcome = PurchaseOutcome.Ativado,
    var restoreResult: PurchaseOutcome = PurchaseOutcome.NadaParaRestaurar,
    var subscription: SubscriptionInfo? = null,
) : EntitlementProvider {
    private val _isPremium = MutableStateFlow(premium)
    override val isPremium: StateFlow<Boolean> = _isPremium
    var purchasedPackageId: String? = null
    var loadCount = 0
    /** Segura a leitura da loja até o teste soltar — para observar o estado no meio dela. */
    var gate: CompletableDeferred<Unit>? = null
    /** Roda no meio da compra (a folha da loja fechando dispara um ON_RESUME). */
    var duringPurchase: (() -> Unit)? = null

    var refreshCount = 0
    var purchaseCount = 0
    /** Segura a compra até o teste soltar — para tocar de novo no meio dela. */
    var purchaseGate: CompletableDeferred<Unit>? = null
    /** A loja passa a dizer "ativo" (a compra passou lá, a resposta se perdeu no caminho). */
    fun chargeAtStore(viaFlow: Boolean) {
        if (viaFlow) _isPremium.value = true
        subscription = SubscriptionInfo(isActive = true, productId = "premium_mensal_teste")
    }

    override suspend fun refresh() {
        refreshCount++
    }
    override suspend fun offerings(): List<PurchasePackage> = offerings.pacotes
    override suspend fun loadOfferings(): OfferingsOutcome {
        loadCount++
        gate?.await()
        return offerings
    }
    override suspend fun subscriptionInfo(): SubscriptionInfo? = subscription
    override suspend fun purchasePackage(packageId: String): PurchaseOutcome {
        purchasedPackageId = packageId
        purchaseCount++
        purchaseGate?.await()
        duringPurchase?.invoke()
        if (purchaseResult == PurchaseOutcome.Ativado) _isPremium.value = true
        return purchaseResult
    }
    var restoreCount = 0
    override suspend fun restore(): PurchaseOutcome {
        restoreCount++
        return restoreResult
    }

    /** Offerings por id — o "sem trial" da opção B do iOS. */
    var offeringsById: Map<String, OfferingsOutcome> = emptyMap()
    val requestedOfferings = mutableListOf<String>()
    var purchasedWithoutFreeTrial: Boolean? = null

    override suspend fun loadOfferings(offeringId: String): OfferingsOutcome {
        requestedOfferings += offeringId
        return offeringsById[offeringId] ?: OfferingsOutcome.Vazio
    }

    override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean): PurchaseOutcome {
        purchasedWithoutFreeTrial = withoutFreeTrial
        return purchasePackage(packageId)
    }
}

/** Oferta central de mentira: registra o `forceReload` de cada leitura. */
private class FakeCentral(var result: PlansResult) {
    val forceReloads = mutableListOf<Boolean>()
    val source = PaywallOfferSource.CentralWithStoreFallback { force ->
        forceReloads += force
        result
    }
}

/** Reporter ativo que guarda o `tipo` de cada alerta enviado. */
private class RecordingCrashReporter : CrashReporter {
    val alertTypes = mutableListOf<String>()
    override val isActive: Boolean = true
    override fun init(config: CrashReporterConfig) = Unit
    override fun captureException(throwable: Throwable, tags: Map<String, String>) = Unit
    override fun captureMessage(
        message: String,
        level: CrashLevel,
        tags: Map<String, String>,
        fingerprint: List<String>,
    ) {
        tags["tipo"]?.let(alertTypes::add)
    }
    override fun addBreadcrumb(message: String, category: String?, level: CrashLevel) = Unit
    override fun setUser(id: String?) = Unit
    override fun clearUser() = Unit
    override fun setTag(key: String, value: String) = Unit
}

private fun pkg(
    id: String,
    months: Int?,
    type: PurchasePackageType,
    micros: Long,
    currency: String = "BRL",
) = PurchasePackage(
    packageId = id,
    packageType = type,
    storeProductId = "premium_${id}_teste",
    priceLabel = "R$ ${micros / 1_000_000}",
    priceAmountMicros = micros,
    currencyCode = currency,
    durationMonths = months,
)

private val MENSAL = pkg("\$rc_monthly", 1, PurchasePackageType.MONTHLY, 10_000_000L)
private val SEMESTRAL = pkg("\$rc_six_month", 6, PurchasePackageType.SIX_MONTH, 50_000_000L)
private val ANUAL = pkg("\$rc_annual", 12, PurchasePackageType.ANNUAL, 90_000_000L)

private fun centralPlan(nome: String, months: Int, ativo: Boolean = true, destaques: List<String> = emptyList()) =
    Plan(
        plano = nome.lowercase(),
        nome = nome,
        preco = null,
        storeProductId = "premium_${nome.lowercase()}_teste",
        durationMonths = months,
        tipo = null,
        ativo = ativo,
        destaques = destaques,
    )

/**
 * O ViewModel do paywall é a lógica de venda de ~15 apps. Trava: ordem e selo, oferta central com
 * fallback (ilegível ≠ vazia), compra, restauração, a virada para "assinatura ativa", a economia e a
 * régua de alertas (nem alerta falso, nem alerta perdido).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PaywallViewModelTest {

    private val dispatcher = UnconfinedTestDispatcher()
    private lateinit var crash: RecordingCrashReporter

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        crash = RecordingCrashReporter()
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        store: EntitlementProvider,
        source: PaywallOfferSource = PaywallOfferSource.Store,
        savings: PaywallSavings? = null,
        afterActivation: PaywallAfterActivation = PaywallAfterActivation.ShowActive,
        storeHighlights: (Int) -> List<String> = { emptyList() },
        onActivated: suspend () -> Unit = {},
        trialPolicy: PaywallTrialPolicy = PaywallTrialPolicy(),
        identityGate: suspend () -> StoreIdentityStatus = { StoreIdentityStatus.UNMANAGED },
        guard: PurchaseGuard? = null,
        /** `false` = tela própria que não desenha a pergunta. */
        showsQuestion: Boolean = true,
    ) = PaywallViewModel(
        entitlementProvider = store,
        config = PaywallConfig(
            termsUrl = "https://exemplo.test/termos",
            privacyUrl = "https://exemplo.test/privacidade",
            offerSource = source,
            storeHighlights = storeHighlights,
            savings = savings,
            afterActivation = afterActivation,
            onPremiumActivated = onActivated,
            trialPolicy = trialPolicy,
        ),
        paymentAlerts = PaymentAlertReporter(crash, projeto = "teste", umaVezPorSessao = false),
        loadMessages = { PaywallMessages() },
        identityGate = identityGate,
        purchaseGuard = guard,
        clock = MonotonicTimeSource { tapMillis * 1_000_000L },
    ).also { if (showsQuestion) it.questionHostEntered() }

    /** O relógio entre um toque e outro. */
    private var tapMillis = 1_000_000L

    private val PaywallViewModel.paywall get() = state.value.paywall

    // ------------------------------------------------------------ a loja relida antes de vender (2.405.0)

    /** Loja que sabe dizer "não respondi" (`null`), como o repositório de verdade. */
    private class LojaLida(val base: FakeStore) : EntitlementProvider by base, StoreSubscriptionReader {
        var lida: SubscriptionInfo? = SubscriptionInfo(isActive = false)
        var leituras = 0
        var aoLer: () -> Unit = {}
        override suspend fun readSubscriptionFromStore(): SubscriptionInfo? {
            leituras++
            aoLer()
            return lida
        }
    }

    private fun lojaComPlanos() =
        LojaLida(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, SEMESTRAL, ANUAL))))

    @Test
    fun `quem assinou depois de a tela abrir nao compra de novo e ve a assinatura`() {
        val loja = lojaComPlanos()
        var liberou = 0
        val vm = viewModel(loja, onActivated = { liberou++ })
        vm.onAction(PaywallHostAction.Load)
        val outroAparelho = SubscriptionInfo(isActive = true, productId = "premium_outro_aparelho")
        loja.lida = outroAparelho
        vm.buy()
        assertEquals(0, loja.base.purchaseCount)
        assertTrue(vm.paywall.isPremium)
        assertEquals(outroAparelho, vm.paywall.subscription)
        assertNull(vm.paywall.error)
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(1, liberou)
    }

    @Test
    fun `loja sem resposta nao vende nem deixa compra em duvida e a tentativa seguinte passa`() {
        val loja = lojaComPlanos()
        val vm = viewModel(loja)
        vm.onAction(PaywallHostAction.Load)
        loja.lida = null
        vm.buy()
        assertEquals(0, loja.base.purchaseCount)
        assertEquals(PaywallMessages().purchaseErrors.storeError, vm.paywall.error)
        assertFalse(vm.paywall.isPurchasing)
        assertFalse(vm.paywall.isPremium)
        assertFalse(vm.paywall.asksPreviousPurchase)
        assertNull(vm.paywall.pendingPurchasePlanId)

        loja.lida = SubscriptionInfo(isActive = false)
        vm.buy()
        assertEquals(1, loja.base.purchaseCount, "vende sem perguntar por pagamento anterior")
        assertTrue(vm.paywall.isPremium)
        assertNull(vm.paywall.error)
    }

    @Test
    fun `loja muda antes da compra solta a tela em 15 s sem vender`() {
        val base = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(object : EntitlementProvider by base {
            override suspend fun refreshFromStore(): Unit = awaitCancellation()
        })
        vm.buy()
        dispatcher.scheduler.advanceTimeBy(14_999)
        assertTrue(vm.paywall.isPurchasing)
        dispatcher.scheduler.advanceTimeBy(2)
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(PaywallMessages().purchaseErrors.storeError, vm.paywall.error)
        assertEquals(0, base.purchaseCount)
    }

    @Test
    fun `cada compra rele a loja uma vez`() {
        val loja = lojaComPlanos()
        loja.base.purchaseResult = PurchaseOutcome.Cancelado
        val vm = viewModel(loja)
        vm.onAction(PaywallHostAction.Load)
        val aoAbrir = loja.leituras
        repeat(2) { vm.buy() }
        assertEquals(2, loja.base.purchaseCount)
        assertEquals(aoAbrir + 2, loja.leituras)
    }

    @Test
    fun `sem degraus quem ja assina nao abre uma segunda assinatura em outro plano`() {
        val store = FakeStore(
            offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL)),
            subscription = SubscriptionInfo(isActive = true, productId = "premium_mensal_teste"),
        )
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(ANUAL.packageId)))
        assertEquals(0, store.purchaseCount)
        assertTrue(vm.paywall.isPremium)
    }

    @Test
    fun `reembolso ou fim da assinatura tira o premium e a pessoa pode assinar de novo`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        store.chargeAtStore(viaFlow = false)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.isPremium)

        store.subscription = SubscriptionInfo(isActive = false)
        vm.onAction(PaywallHostAction.Load) // ON_RESUME
        assertFalse(vm.paywall.isPremium)
        assertNull(vm.paywall.subscription)
        store.duringPurchase = { store.chargeAtStore(viaFlow = false) }
        vm.buy()
        assertEquals(1, store.purchaseCount)
        assertTrue(vm.paywall.isPremium)
    }

    /** Loja que diz por que não respondeu. */
    private class LojaComMotivo(base: FakeStore, var motivo: StoreReadFailure? = null) :
        EntitlementProvider by base, DiagnosedStoreSubscriptionReader {
        override suspend fun readSubscriptionWithReason() = if (motivo == null) {
            StoreSubscriptionRead(StoreSubscriptionAnswer.Inactive)
        } else {
            StoreSubscriptionRead(StoreSubscriptionAnswer.NoAnswer, motivo)
        }
    }

    @Test
    fun `a tela diz por que nao vendeu e so o erro da loja vira alerta`() {
        val m = PaywallMessages()
        val esperado = mapOf(
            StoreReadFailure.NO_NETWORK to m.purchaseErrors.networkError,
            StoreReadFailure.TIMEOUT to m.purchaseErrors.storeError,
            StoreReadFailure.ACCOUNT_CHANGED to m.identityUnconfirmed,
            StoreReadFailure.STORE_UNAVAILABLE to m.purchaseErrors.storeError,
        )
        assertEquals(StoreReadFailure.entries.toSet(), esperado.keys)
        for ((motivo, texto) in esperado) {
            crash.alertTypes.clear()
            val base = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
            val loja = LojaComMotivo(base)
            val vm = viewModel(loja)
            vm.onAction(PaywallHostAction.Load)
            loja.motivo = motivo
            vm.buy()
            assertEquals(texto, vm.paywall.error, "$motivo")
            assertEquals(0, base.purchaseCount)
            val alertas = if (motivo == StoreReadFailure.STORE_UNAVAILABLE) listOf("loja_sem_resposta") else emptyList()
            assertEquals(alertas, crash.alertTypes, "$motivo")
        }
    }

    // ------------------------------------------------------------ troca de conta no meio (2.405.0)

    @Test
    fun `conta que muda enquanto a loja e relida nao compra`() {
        val loja = lojaComPlanos()
        var trocou = false
        val vm = viewModel(loja, identityGate = {
            if (trocou) StoreIdentityStatus.MISMATCH else StoreIdentityStatus.UNMANAGED
        })
        vm.onAction(PaywallHostAction.Load)
        loja.aoLer = { trocou = true }
        vm.buy()
        assertEquals(0, loja.base.purchaseCount)
        assertEquals(PaywallMessages().identityUnconfirmed, vm.paywall.error)
    }

    /** O repositório corrente, com a conta da loja na mão do teste. */
    private class RepositorioComConta(var conta: String?) : PurchaseRepository by FakePurchaseRepository(),
        StoreSubscriptionReader {
        var lida: SubscriptionInfo? = SubscriptionInfo(isActive = false)
        var aoLer: () -> Unit = {}
        override fun currentAppUserId(): String? = conta
        override suspend fun readSubscriptionFromStore(): SubscriptionInfo? { aoLer(); return lida }
    }

    private fun comConta(teste: (RepositorioComConta) -> Unit) {
        val repo = RepositorioComConta("conta-a")
        PurchaseManager.initializeWith(repo)
        try {
            teste(repo)
        } finally {
            PurchaseManager.reset()
        }
    }

    @Test
    fun `outra conta logada durante a releitura nao recebe a compra de quem tocou`() = comConta { repo ->
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        repo.aoLer = { repo.conta = "conta-b" }
        vm.buy()
        assertEquals(0, store.purchaseCount)
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(PaywallMessages().identityUnconfirmed, vm.paywall.error)
    }

    @Test
    fun `compra aprovada depois de trocar de conta nao libera quem entrou`() = comConta { repo ->
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        var liberou = 0
        val provider = object : EntitlementProvider by store {
            override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean): PurchaseOutcome {
                repo.conta = "conta-b"
                return PurchaseOutcome.Ativado
            }
        }
        val vm = viewModel(provider, onActivated = { liberou++ })
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        assertFalse(vm.paywall.isPremium, "quem pagou foi a outra conta")
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(0, liberou)
    }

    @Test
    fun `conta trocada durante a leitura final nao libera nem encerra a duvida de quem entrou`() = comConta { repo ->
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val quando = 1_800_000_000_000L
        val duvidaDeB = PurchaseDoubt(MENSAL.packageId, PurchaseErrorCode.PAYMENT_PENDING, quando, accountId = "conta-b")
        val guard = guardWithDoubt(store, { quando }, duvidaDeB)
        var restaurou = false
        var liberou = 0
        val provider = object : EntitlementProvider by store {
            override suspend fun restore(): PurchaseOutcome {
                restaurou = true
                return PurchaseOutcome.Ativado
            }

            override suspend fun subscriptionInfo(): SubscriptionInfo {
                val deQuemComprou = restaurou && repo.conta == "conta-a"
                if (deQuemComprou) repo.conta = "conta-b"
                return SubscriptionInfo(isActive = deQuemComprou, productId = "premium_mensal_teste")
            }
        }
        val vm = viewModel(provider, guard = guard, onActivated = { liberou++ })
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertTrue(restaurou)
        assertEquals("conta-b", repo.conta)
        assertEquals(duvidaDeB, guard.state.value.doubt, "a dúvida é de quem entrou, e esta compra não a prova")
        assertFalse(vm.paywall.isPremium)
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(0, liberou)
    }

    @Test
    fun `restauracao que termina em outra conta nao libera quem entrou`() = comConta { repo ->
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(object : EntitlementProvider by store {
            override suspend fun restore(): PurchaseOutcome {
                repo.conta = "conta-b"
                return PurchaseOutcome.Ativado
            }
        })
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertFalse(vm.paywall.isPremium)
        assertFalse(vm.paywall.isPurchasing)
    }

    @Test
    fun `loja na conta anterior do aparelho nao encerra a duvida nem mostra premium`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val bought = 1_800_000_000_000L
        // Gravada por versão antiga, sem a conta: só a porta da identidade separa de quem é.
        val guard = guardWithDoubt(store, { bought }, PurchaseDoubt(MENSAL.packageId, PurchaseErrorCode.PAYMENT_PENDING, bought))
        store.chargeAtStore(viaFlow = false)
        var status = StoreIdentityStatus.MISMATCH
        val vm = viewModel(store, guard = guard, identityGate = { status })
        vm.onAction(PaywallHostAction.Load)
        assertFalse(vm.paywall.isPremium)
        assertEquals(PurchaseErrorCode.PAYMENT_PENDING, guard.state.value.doubt?.code)
        assertEquals(PaywallMessages().purchaseErrors.paymentPending, vm.paywall.error)

        status = StoreIdentityStatus.BOUND
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.isPremium)
        assertNull(guard.state.value.doubt)
        assertNull(vm.paywall.error)
    }

    @Test
    fun `confirmacao que chega depois so libera com a loja na conta logada`() {
        for (status in listOf(StoreIdentityStatus.MISMATCH, StoreIdentityStatus.BOUND)) {
            val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
            val bought = 1_800_000_000_000L
            val guard = guardWithDoubt(store, { bought }, PurchaseDoubt(MENSAL.packageId, PurchaseErrorCode.PAYMENT_PENDING, bought))
            var liberou = 0
            val vm = viewModel(store, guard = guard, identityGate = { status }, onActivated = { liberou++ })
            vm.onAction(PaywallHostAction.Load)
            assertFalse(vm.paywall.isPremium)
            // A loja aprova com a tela aberta: o aviso chega pela trava, sem toque nenhum.
            store.chargeAtStore(viaFlow = false)
            guard.onSubscriptionRead(SubscriptionInfo(isActive = true, productId = "premium_mensal_teste"))
            dispatcher.scheduler.runCurrent()
            val esperado = status == StoreIdentityStatus.BOUND
            assertEquals(esperado, vm.paywall.isPremium, "$status")
            assertEquals(if (esperado) 1 else 0, liberou, "$status")
        }
    }

    // ------------------------------------------------------------ só loja

    @Test
    fun `nasce carregando sem plano`() {
        val p = viewModel(FakeStore()).paywall
        assertTrue(p.isLoadingPlans)
        assertTrue(p.plans.isEmpty())
    }

    @Test
    fun `planos saem Mensal Semestral Anual com selo no de maior duracao`() {
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(ANUAL, MENSAL, SEMESTRAL))))
        vm.onAction(PaywallHostAction.Load)

        val p = vm.paywall
        assertFalse(p.isLoadingPlans)
        assertEquals(listOf(1, 6, 12), p.plans.map { it.durationMonths })
        assertEquals(listOf("Mensal", "Semestral", "Anual"), p.plans.map { it.name })
        assertEquals(listOf(ANUAL.packageId), p.plans.filter { it.isRecommended }.map { it.id })
        assertEquals(ANUAL.packageId, p.selectedPlanId)
        assertNull(p.error)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `sem anual o selo migra para o semestral`() {
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, SEMESTRAL))))
        vm.onAction(PaywallHostAction.Load)
        assertEquals(listOf(SEMESTRAL.packageId), vm.paywall.plans.filter { it.isRecommended }.map { it.id })
    }

    @Test
    fun `beneficios do card vindo da loja saem da config`() {
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL))),
            storeHighlights = { listOf("Sem limite") },
        )
        vm.onAction(PaywallHostAction.Load)
        assertEquals(listOf("Sem limite"), vm.paywall.plans.single().highlights)
    }

    @Test
    fun `loja sem pacote alerta PaywallSemPlano`() {
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Vazio))
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.plans.isEmpty())
        assertEquals(listOf(PaymentAlertKind.PaywallSemPlano.slug), crash.alertTypes)
    }

    @Test
    fun `loja com pacote mas nada vendavel alerta PaywallSemPlano`() {
        val trimestral = pkg("\$rc_three_month", 3, PurchasePackageType.OTHER, 25_000_000L)
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(trimestral))))
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.plans.isEmpty())
        assertEquals(listOf(PaymentAlertKind.PaywallSemPlano.slug), crash.alertTypes)
    }

    @Test
    fun `build sem chave da loja nao alerta — e defeito de build nao de runtime`() {
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Indisponivel))
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.plans.isEmpty())
        assertFalse(vm.paywall.isLoadingPlans)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `sem rede mostra o erro ao usuario mas nao alerta a fabrica`() {
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Falha("offline", PurchaseErrorCode.NETWORK_ERROR)))
        vm.onAction(PaywallHostAction.Load)
        assertEquals(PaywallMessages().purchaseErrors.networkError, vm.paywall.error)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `falha de loja que e incidente alerta LojaIndisponivel`() {
        viewModel(FakeStore(offerings = OfferingsOutcome.Falha("config", PurchaseErrorCode.CONFIGURATION_ERROR)))
            .onAction(PaywallHostAction.Load)
        assertEquals(listOf(PaymentAlertKind.LojaIndisponivel.slug), crash.alertTypes)
    }

    @Test
    fun `releitura que falha nao apaga a vitrine ja desenhada`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL)))
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        store.offerings = OfferingsOutcome.Falha("offline", PurchaseErrorCode.NETWORK_ERROR)
        vm.onAction(PaywallHostAction.Load)

        assertEquals(2, vm.paywall.plans.size)
        assertNull(vm.paywall.error)
        assertFalse(vm.paywall.isLoadingPlans)
    }

    @Test
    fun `releitura com vitrine na tela nao volta ao esqueleto`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        store.gate = CompletableDeferred()
        store.offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL))
        vm.onAction(PaywallHostAction.Load)

        // No meio da releitura: a vitrine antiga continua, sem esqueleto.
        assertFalse(vm.paywall.isLoadingPlans)
        assertEquals(1, vm.paywall.plans.size)

        store.gate!!.complete(Unit)
        assertEquals(2, vm.paywall.plans.size)
    }

    @Test
    fun `puxar para atualizar liga o indicador so durante a leitura`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(store)
        store.gate = CompletableDeferred()
        vm.onAction(PaywallHostAction.Refresh)
        assertTrue(vm.state.value.isRefreshing)
        assertFalse(vm.paywall.isLoadingPlans)
        store.gate!!.complete(Unit)
        assertFalse(vm.state.value.isRefreshing)
    }

    // ------------------------------------------------------------ quem já assina

    @Test
    fun `quem ja assina ve a assinatura ativa com o bloco gerenciar`() {
        val sub = SubscriptionInfo(isActive = true, productId = "premium_mensal_teste", willRenew = true)
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)), premium = true, subscription = sub),
        )
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.isPremium)
        assertEquals(sub, vm.paywall.subscription)
    }

    @Test
    fun `assinatura ativa lida agora vence o StateFlow atrasado`() {
        val sub = SubscriptionInfo(isActive = true, productId = "premium_anual_teste", willRenew = true)
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)), premium = false, subscription = sub),
        )
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.isPremium)
    }

    @Test
    fun `assinatura inativa nao aparece no estado`() {
        val vm = viewModel(
            FakeStore(
                offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)),
                subscription = SubscriptionInfo(isActive = false),
            ),
        )
        vm.onAction(PaywallHostAction.Load)
        assertFalse(vm.paywall.isPremium)
        assertNull(vm.paywall.subscription)
    }

    // ------------------------------------------------------------ compra

    @Test
    fun `compra concluida vira assinatura ativa na mesma tela`() {
        val sub = SubscriptionInfo(isActive = true, productId = "premium_anual_teste", willRenew = true)
        // 2.405.0: a assinatura nasce com a compra. Já ativa antes dela, a loja relida não venderia.
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL)))
        store.duringPurchase = { store.subscription = sub }
        var activated = 0
        val vm = viewModel(store, onActivated = { activated++ })
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(ANUAL.packageId)))

        assertEquals(ANUAL.packageId, store.purchasedPackageId)
        val p = vm.paywall
        assertTrue(p.isPremium)
        assertEquals(sub, p.subscription)
        assertFalse(p.isPurchasing)
        assertNull(p.purchasingPlanId)
        assertEquals(1, activated)
    }

    @Test
    fun `com afterActivation Close a compra fecha a tela`() = runTest {
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL))),
            afterActivation = PaywallAfterActivation.Close,
        )
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(PaywallHostEffect.Close, vm.effect.first())
    }

    @Test
    fun `falha no onPremiumActivated nao desfaz a compra`() {
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL))),
            onActivated = { error("cache") },
        )
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertTrue(vm.paywall.isPremium)
        assertNull(vm.paywall.error)
    }

    @Test
    fun `compra cancelada nao vira erro`() {
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)), purchaseResult = PurchaseOutcome.Cancelado),
        )
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))

        val p = vm.paywall
        assertFalse(p.isPremium)
        assertFalse(p.isPurchasing)
        assertNull(p.error)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `cartao recusado mostra a mensagem da lib e nao alerta`() {
        val vm = viewModel(
            FakeStore(
                offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)),
                purchaseResult = PurchaseOutcome.Falha("sdk", PurchaseErrorCode.PAYMENT_DECLINED),
            ),
        )
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))

        assertEquals(PaywallMessages().purchaseErrors.paymentDeclined, vm.paywall.error)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `pagamento pendente marca o plano pendente e a frase continua`() {
        val vm = viewModel(
            FakeStore(
                offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)),
                purchaseResult = PurchaseOutcome.Falha("sdk", PurchaseErrorCode.PAYMENT_PENDING),
            ),
        )
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(MENSAL.packageId, vm.paywall.pendingPurchasePlanId)
        assertEquals(PaywallMessages().purchaseErrors.paymentPending, vm.paywall.error)
    }

    @Test
    fun `falha de compra que e incidente alerta CompraFalhou`() {
        val vm = viewModel(
            FakeStore(
                offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)),
                purchaseResult = PurchaseOutcome.Falha("sdk", PurchaseErrorCode.STORE_ERROR),
            ),
        )
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(listOf(PaymentAlertKind.CompraFalhou.slug), crash.alertTypes)
    }

    @Test
    fun `build sem billing responde assinatura indisponivel`() {
        val vm = viewModel(FakeStore(purchaseResult = PurchaseOutcome.Indisponivel))
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(PaywallMessages().unavailable, vm.paywall.error)
    }

    @Test
    fun `releitura durante a compra e ignorada`() {
        val store = FakeStore(purchaseResult = PurchaseOutcome.Cancelado)
        val vm = viewModel(store)
        store.duringPurchase = { vm.onAction(PaywallHostAction.Load) }
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(0, store.loadCount)
    }

    @Test
    fun `segundo toque durante a compra nao compra de novo`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL)))
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        store.duringPurchase = {
            store.duringPurchase = null
            vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(ANUAL.packageId)))
        }
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(MENSAL.packageId, store.purchasedPackageId)
    }

    // ------------------------------------------------------------ resposta perdida (2.389.0)

    private fun lostResultStore(code: PurchaseErrorCode) = FakeStore(
        offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)),
        purchaseResult = PurchaseOutcome.Falha("sdk", code),
    )

    @Test
    fun `fluxo assinatura_loja-no-app conexao-caiu - loja ativa vira Ativado sem erro nem alerta`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        var activated = 0
        val vm = viewModel(store, onActivated = { activated++ })
        vm.onAction(PaywallHostAction.Load)
        val refreshesBefore = store.refreshCount
        // A loja cobrou; o app só não recebeu a resposta.
        store.duringPurchase = { store.chargeAtStore(viaFlow = false) }
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))

        val p = vm.paywall
        assertTrue(p.isPremium)
        assertEquals(true, p.subscription?.isActive)
        assertNull(p.error)
        assertFalse(p.isPurchasing)
        assertEquals(1, activated)
        // 2.405.0: uma leitura antes de abrir a folha, para não vender a quem já assina, e outra depois da falha.
        assertEquals(refreshesBefore + 2, store.refreshCount)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `resposta perdida da loja STORE_ERROR com a assinatura ativa tambem vira Ativado`() {
        val store = lostResultStore(PurchaseErrorCode.STORE_ERROR)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        store.duringPurchase = { store.chargeAtStore(viaFlow = true) }
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))

        assertTrue(vm.paywall.isPremium)
        assertNull(vm.paywall.error)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `fluxo assinatura_loja-no-app conexao-caiu - loja inativa mostra o erro de rede`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        var activated = 0
        val vm = viewModel(store, onActivated = { activated++ })
        vm.onAction(PaywallHostAction.Load)
        val refreshesBefore = store.refreshCount
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))

        val p = vm.paywall
        assertFalse(p.isPremium)
        assertFalse(p.isPurchasing)
        assertEquals(PaywallMessages().purchaseErrors.networkError, p.error)
        assertEquals(0, activated)
        // Releu a loja antes de desistir. 2.405.0: e uma vez antes de abrir a folha.
        assertEquals(refreshesBefore + 2, store.refreshCount)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `incidente com loja inativa continua alertando CompraFalhou depois da releitura`() {
        val store = lostResultStore(PurchaseErrorCode.UNKNOWN)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(PaywallMessages().purchaseErrors.unknown, vm.paywall.error)
        assertEquals(listOf(PaymentAlertKind.CompraFalhou.slug), crash.alertTypes)
    }

    @Test
    fun `recusa do pagamento mostra o erro sem reler a loja`() {
        for (code in listOf(
            PurchaseErrorCode.PAYMENT_DECLINED,
            PurchaseErrorCode.PURCHASE_NOT_ALLOWED,
            PurchaseErrorCode.ALREADY_OWNED_BY_OTHER_USER,
            PurchaseErrorCode.PAYMENT_PENDING,
        )) {
            val store = lostResultStore(code)
            val vm = viewModel(store)
            vm.onAction(PaywallHostAction.Load)
            // 2.405.0: a loja é relida antes de abrir a folha. O que este teste trava é que, DEPOIS da recusa, não.
            var refreshesBefore = -1
            // Mesmo que algo na loja dissesse "ativo", a recusa explícita não vira sucesso.
            store.duringPurchase = {
                refreshesBefore = store.refreshCount
                store.chargeAtStore(viaFlow = false)
            }
            vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))

            assertFalse(vm.paywall.isPremium, "code=$code")
            assertEquals(code.userMessage(PaywallMessages().purchaseErrors), vm.paywall.error, "code=$code")
            assertEquals(refreshesBefore, store.refreshCount, "code=$code")
        }
    }

    @Test
    fun `a releitura depois da falha ignora o cache da loja`() {
        val real = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        // O refresh normal devolve o cache de antes da compra; só a releitura forçada vê a cobrança.
        // 2.405.0: a loja só cobra com a folha aberta; a releitura de antes dela ainda não vê nada.
        var charged = false
        real.duringPurchase = { charged = true }
        val store = object : EntitlementProvider by real {
            override suspend fun refresh() = Unit
            override suspend fun refreshFromStore() { if (charged) real.chargeAtStore(viaFlow = false) }
        }
        val vm = PaywallViewModel(
            entitlementProvider = store,
            config = PaywallConfig(termsUrl = "https://exemplo.test/t", privacyUrl = "https://exemplo.test/p"),
            paymentAlerts = PaymentAlertReporter(crash, projeto = "teste", umaVezPorSessao = false),
            loadMessages = { PaywallMessages() },
            identityGate = { StoreIdentityStatus.UNMANAGED },
        )
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertTrue(vm.paywall.isPremium)
        assertNull(vm.paywall.error)
    }

    @Test
    fun `compra concluida sem acesso nao diz ativado aponta restaurar e alerta`() {
        val store = lostResultStore(PurchaseErrorCode.PAID_WITHOUT_ACCESS)
        var activated = 0
        val vm = viewModel(store, onActivated = { activated++ })
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))

        assertFalse(vm.paywall.isPremium)
        assertEquals(0, activated)
        assertEquals(PaywallMessages().purchaseErrors.paidWithoutAccess, vm.paywall.error)
        assertEquals(MENSAL.packageId, vm.paywall.pendingPurchasePlanId)
        assertEquals(listOf(PaymentAlertKind.CompraFalhou.slug), crash.alertTypes)
    }

    @Test
    fun `cancelamento nao rele a loja`() {
        val store = FakeStore(
            offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)),
            purchaseResult = PurchaseOutcome.Cancelado,
        )
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        // 2.405.0: a loja é relida antes de abrir a folha. O que este teste trava é que, DEPOIS de cancelar, não.
        var refreshesBefore = -1
        store.duringPurchase = { refreshesBefore = store.refreshCount }
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(refreshesBefore, store.refreshCount)
        assertNull(vm.paywall.error)
    }

    @Test
    fun `releitura da loja que lanca excecao mantem o erro de sempre`() {
        val real = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        // 2.405.0: a loja responde antes da folha (senão nem venderia) e cai com ela aberta.
        var down = false
        real.duringPurchase = { down = true }
        val store = object : EntitlementProvider by real {
            override suspend fun refreshFromStore() { if (down) throw IllegalStateException("sem rede") }
        }
        val vm = PaywallViewModel(
            entitlementProvider = store,
            config = PaywallConfig(termsUrl = "https://exemplo.test/t", privacyUrl = "https://exemplo.test/p"),
            paymentAlerts = PaymentAlertReporter(crash, projeto = "teste", umaVezPorSessao = false),
            loadMessages = { PaywallMessages() },
            identityGate = { StoreIdentityStatus.UNMANAGED },
        )
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertFalse(vm.paywall.isPremium)
        assertEquals(PaywallMessages().purchaseErrors.networkError, vm.paywall.error)
    }

    @Test
    fun `fluxo assinatura_loja-no-app duplo-toque - dois toques antes da loja responder fazem uma compra`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL)))
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        val gate = CompletableDeferred<Unit>()
        store.purchaseGate = gate

        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertTrue(vm.paywall.isPurchasing)
        // Segundo toque no mesmo plano, em outro plano e no Restaurar, com a loja ainda aberta.
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(ANUAL.packageId)))
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        gate.complete(Unit)

        assertEquals(1, store.purchaseCount)
        assertEquals(0, store.restoreCount)
        assertEquals(MENSAL.packageId, store.purchasedPackageId)
        assertTrue(vm.paywall.isPremium)
        assertFalse(vm.paywall.isPurchasing)
    }

    @Test
    fun `quem ja era premium nao transforma falha em sucesso pela loja antiga`() {
        val store = FakeStore(
            offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)),
            restoreResult = PurchaseOutcome.Falha("sdk", PurchaseErrorCode.NETWORK_ERROR),
            subscription = SubscriptionInfo(isActive = true, productId = "premium_mensal_teste"),
        )
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.isPremium)
        val refreshesBefore = store.refreshCount
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertEquals(PaywallMessages().purchaseErrors.networkError, vm.paywall.error)
        assertEquals(refreshesBefore, store.refreshCount)
    }

    @Test
    fun `restauracao com resposta perdida e loja ativa vira premium`() {
        val store = FakeStore(restoreResult = PurchaseOutcome.Falha("sdk", PurchaseErrorCode.NETWORK_ERROR))
        val vm = viewModel(store)
        store.chargeAtStore(viaFlow = false)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertTrue(vm.paywall.isPremium)
        assertNull(vm.paywall.error)
    }

    // ------------------------------------------------------------ compra em dúvida (2.403.0)

    private fun PaywallViewModel.buy() =
        onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))

    @Test
    fun `excecao na compra destrava rele a loja e vira falha desconhecida`() {
        val real = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        var rereads = 0
        val vm = viewModel(object : EntitlementProvider by real {
            override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean): PurchaseOutcome =
                throw IllegalStateException("sdk")
            override suspend fun refreshFromStore() { rereads++ }
        })
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        assertFalse(vm.paywall.isPurchasing)
        assertNull(vm.paywall.purchasingPlanId)
        assertEquals(2, rereads, "2.405.0: uma antes de abrir a folha e uma depois da exceção")
        assertEquals(PaywallMessages().purchaseErrors.unknown, vm.paywall.error)
        assertEquals(listOf(PaymentAlertKind.CompraFalhou.slug), crash.alertTypes)
    }

    @Test
    fun `cancelamento da corrotina no meio da compra destrava sem mostrar erro`() {
        val vm = viewModel(object : EntitlementProvider by FakeStore(OfferingsOutcome.Disponivel(listOf(MENSAL))) {
            override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean): PurchaseOutcome =
                throw CancellationException("fim")
        })
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        assertFalse(vm.paywall.isPurchasing)
        assertNull(vm.paywall.error)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `excecao na restauracao tambem destrava`() {
        val vm = viewModel(object : EntitlementProvider by FakeStore() {
            override suspend fun restore(): PurchaseOutcome = throw IllegalStateException("sdk")
        })
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(PaywallMessages().purchaseErrors.unknown, vm.paywall.error)
    }

    @Test
    fun `releitura que nunca termina destrava em 20 s com a orientacao de esperar`() {
        val real = lostResultStore(PurchaseErrorCode.STORE_ERROR)
        // 2.405.0: a loja responde antes da folha (senão nem venderia) e emudece com ela aberta.
        var mute = false
        real.duringPurchase = { mute = true }
        val vm = viewModel(object : EntitlementProvider by real {
            override suspend fun refreshFromStore() { if (mute) awaitCancellation() }
        })
        vm.buy()
        dispatcher.scheduler.advanceTimeBy(19_999)
        assertTrue(vm.paywall.isPurchasing)
        dispatcher.scheduler.advanceTimeBy(2)
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(PaywallMessages().purchaseErrors.storeUnanswered, vm.paywall.error)
        assertNull(vm.paywall.pendingPurchasePlanId, "na trava fica o código da loja, que não prende o plano")
        assertEquals(listOf(PaymentAlertKind.CompraFalhou.slug), crash.alertTypes)
    }

    @Test
    fun `restauracao que nunca termina destrava em 60 s e a folha de compra nao tem prazo`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(object : EntitlementProvider by store {
            override suspend fun restore(): PurchaseOutcome = awaitCancellation()
        })
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        dispatcher.scheduler.advanceTimeBy(59_999)
        assertTrue(vm.paywall.isPurchasing)
        dispatcher.scheduler.advanceTimeBy(2)
        assertFalse(vm.paywall.isPurchasing)
        assertTrue(crash.alertTypes.isEmpty())

        store.purchaseGate = CompletableDeferred()
        vm.buy()
        dispatcher.scheduler.advanceTimeBy(600_000)
        assertTrue(vm.paywall.isPurchasing, "a pessoa pode estar pagando")
        store.purchaseGate?.complete(Unit)
        assertTrue(vm.paywall.isPremium)
    }

    @Test
    fun `orientacao de nao pagar de novo continua ao voltar ao app e ao reabrir a tela`() {
        for (code in listOf(PurchaseErrorCode.PAYMENT_PENDING, PurchaseErrorCode.PAID_WITHOUT_ACCESS)) {
            val store = lostResultStore(code)
            val vm = viewModel(store)
            vm.onAction(PaywallHostAction.Load)
            vm.buy()
            val guidance = code.userMessage(PaywallMessages().purchaseErrors)

            vm.onAction(PaywallHostAction.Load) // ON_RESUME
            assertEquals(guidance, vm.paywall.error, "code=$code")
            assertEquals(MENSAL.packageId, vm.paywall.pendingPurchasePlanId, "code=$code")

            val reopened = viewModel(store)
            reopened.onAction(PaywallHostAction.Load)
            assertEquals(guidance, reopened.paywall.error, "code=$code")
            assertEquals(MENSAL.packageId, reopened.paywall.pendingPurchasePlanId, "code=$code")

            // Aprovada na loja: a espera acaba.
            store.chargeAtStore(viaFlow = false)
            reopened.onAction(PaywallHostAction.Load)
            assertTrue(reopened.paywall.isPremium)
            assertNull(reopened.paywall.error)
            assertNull(reopened.paywall.pendingPurchasePlanId)
        }
    }

    @Test
    fun `nova compra com a anterior em duvida nao abre a loja quando ela ja esta ativa`() {
        for (code in listOf(PurchaseErrorCode.PAYMENT_PENDING, PurchaseErrorCode.NETWORK_ERROR)) {
            val store = lostResultStore(code)
            val vm = viewModel(store)
            vm.onAction(PaywallHostAction.Load)
            vm.buy()
            store.chargeAtStore(viaFlow = false)
            vm.buy()
            assertEquals(1, store.purchaseCount, "code=$code")
            assertTrue(vm.paywall.isPremium, "code=$code")
        }
    }

    @Test
    fun `nova compra com a anterior em duvida nao abre se a loja nao responde`() {
        val real = lostResultStore(PurchaseErrorCode.PAYMENT_PENDING)
        // 2.405.0: na primeira compra a loja responde (senão nem venderia); cai antes da segunda.
        var down = false
        real.duringPurchase = { down = true }
        val vm = viewModel(object : EntitlementProvider by real {
            override suspend fun refreshFromStore() { if (down) throw IllegalStateException("fora do ar") }
        })
        vm.buy()
        vm.buy()
        assertEquals(1, real.purchaseCount)
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(PaywallMessages().purchaseErrors.paymentPending, vm.paywall.error)
    }

    @Test
    fun `nova compra pergunta antes e o nao retoma o plano escolhido`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        assertFalse(vm.paywall.asksPreviousPurchase, "a falha em si não pergunta")
        vm.onAction(PaywallHostAction.Load) // ON_RESUME
        assertFalse(vm.paywall.asksPreviousPurchase, "carregar não pergunta")

        store.purchaseResult = PurchaseOutcome.Ativado
        vm.buy()
        assertEquals(1, store.purchaseCount)
        assertTrue(vm.paywall.asksPreviousPurchase)
        assertFalse(vm.paywall.isPurchasing)

        vm.answer(completed = false)
        assertFalse(vm.paywall.asksPreviousPurchase)
        assertEquals(2, store.purchaseCount)
        assertEquals(MENSAL.packageId, store.purchasedPackageId)
        assertTrue(vm.paywall.isPremium)
        vm.answer(completed = false) // toque repetido
        assertEquals(2, store.purchaseCount)
    }

    private fun PaywallViewModel.answer(completed: Boolean) =
        onAction(PaywallHostAction.AnswerPreviousPurchase(completed))

    @Test
    fun `quem diz que pagou ou fecha a pergunta ve a orientacao e nada e vendido`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        vm.buy()
        vm.answer(completed = true)
        assertFalse(vm.paywall.asksPreviousPurchase)
        assertEquals(PaywallMessages().purchaseErrors.paidWithoutAccess, vm.paywall.error)
        vm.buy()
        assertTrue(vm.paywall.asksPreviousPurchase, "a dúvida continua")
        assertEquals(1, store.purchaseCount)
    }

    @Test
    fun `restaurar sem resultado nao libera e o toque seguinte pergunta`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertFalse(vm.paywall.asksPreviousPurchase)
        vm.buy()
        assertTrue(vm.paywall.asksPreviousPurchase)
        assertEquals(1, store.purchaseCount)
    }

    /** A dúvida como outra abertura do app a deixou no aparelho. */
    private fun guardWithDoubt(store: FakeStore, clock: () -> Long, doubt: PurchaseDoubt): PurchaseGuard {
        val memory = object : PurchaseDoubtMemory {
            var saved: PurchaseDoubt? = doubt
            override suspend fun load() = saved
            override suspend fun save(doubt: PurchaseDoubt) { saved = doubt }
            override suspend fun clear() { saved = null }
        }
        return PurchaseGuard(memory, { store.answer() }, clock)
    }

    @Test
    fun `aparelho que nao le o registro mostra a saida e nao abre a folha`() {
        val memory = object : PurchaseDoubtMemory {
            override suspend fun load(): PurchaseDoubt? = throw IllegalStateException("E/S")
            override suspend fun save(doubt: PurchaseDoubt) = Unit
            override suspend fun clear() = Unit
        }
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = viewModel(store, guard = PurchaseGuard(memory, { store.answer() }, { 1_800_000_000_000L }))
        vm.onAction(PaywallHostAction.Load)
        dispatcher.scheduler.advanceTimeBy(5_000)
        vm.buy()
        dispatcher.scheduler.advanceTimeBy(5_000)
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(PaywallMessages().purchaseErrors.purchaseRecordUnreadable, vm.paywall.error)
        assertEquals(0, store.purchaseCount)
    }

    private fun FakeStore.answer(): StoreSubscriptionAnswer =
        subscription?.takeIf { it.isActive }?.let { StoreSubscriptionAnswer.Active(it) } ?: StoreSubscriptionAnswer.Inactive

    @Test
    fun `tela aberta depois das 72 h mostra os planos e so pergunta no toque`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val bought = 1_800_000_000_000L
        var now = bought + PurchaseGuard.WAIT_LIMIT_MS - 3_600_000L
        val doubt = PurchaseDoubt(MENSAL.packageId, PurchaseErrorCode.PAYMENT_PENDING, bought)
        val guard = guardWithDoubt(store, { now }, doubt)

        val waiting = viewModel(store, guard = guard)
        waiting.onAction(PaywallHostAction.Load)
        waiting.buy()
        assertFalse(waiting.paywall.asksPreviousPurchase, "71 h: espera")
        assertEquals(MENSAL.packageId, waiting.paywall.pendingPurchasePlanId)

        now = bought + PurchaseGuard.WAIT_LIMIT_MS
        val vm = viewModel(store, guard = guard)
        vm.onAction(PaywallHostAction.Load)
        assertNull(vm.paywall.pendingPurchasePlanId, "a vitrine volta")
        assertNull(vm.paywall.error)
        assertFalse(vm.paywall.asksPreviousPurchase)
        assertEquals(0, store.purchaseCount)
        vm.buy()
        assertTrue(vm.paywall.asksPreviousPurchase)
        vm.answer(completed = false)
        assertEquals(1, store.purchaseCount)
    }

    // ------------------------------------------------------------ tela que não desenha a pergunta

    private val asked = PaywallMessages().previousPurchaseUnconfirmed

    /** Tela própria, com a pergunta já em mensagem e a loja pronta para vender. */
    private fun askedInMessage(store: FakeStore, guard: PurchaseGuard? = null): PaywallViewModel {
        val vm = viewModel(store, guard = guard, showsQuestion = false)
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        if (guard == null) vm.buy()
        assertEquals(asked, vm.paywall.error)
        assertFalse(vm.paywall.asksPreviousPurchase, "ninguém desenharia")
        assertFalse(vm.paywall.isPurchasing, "o botão fica solto")
        store.purchaseResult = PurchaseOutcome.Ativado
        return vm
    }

    private fun PaywallViewModel.buyAfter(millis: Long, plan: PurchasePackage = MENSAL) {
        tapMillis += millis
        onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(plan.packageId)))
    }

    @Test
    fun `sem quem mostre a pergunta ela sai no erro e o toque depois de 2 s vende uma vez`() {
        for (wait in listOf(2_000L, 300_000L)) {
            val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
            val vm = askedInMessage(store)
            assertEquals(1, store.purchaseCount)
            vm.buyAfter(wait)
            assertEquals(2, store.purchaseCount, "espera=$wait")
            assertTrue(vm.paywall.isPremium)
            assertNull(vm.paywall.error)
        }
    }

    @Test
    fun `toques rapidos nunca confirmam e esperar sempre resolve`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = askedInMessage(store)
        // Cada toque cedo demais recomeça a contagem: 5 x 1,999 s não viram uma confirmação.
        repeat(5) {
            vm.buyAfter(1_999)
            assertEquals(1, store.purchaseCount)
            assertEquals(asked, vm.paywall.error)
        }
        vm.buyAfter(2_000)
        assertEquals(2, store.purchaseCount)
    }

    @Test
    fun `mais de 5 minutos depois pergunta de novo`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = askedInMessage(store)
        vm.buyAfter(300_001)
        assertEquals(1, store.purchaseCount)
        assertEquals(asked, vm.paywall.error)
        vm.buyAfter(2_000)
        assertEquals(2, store.purchaseCount)
    }

    @Test
    fun `outro plano restaurar e voltar descartam a confirmacao`() {
        val discards = listOf<Pair<String, (PaywallViewModel) -> Unit>>(
            "outro plano" to { it.buyAfter(3_000, ANUAL) },
            "restaurar" to { it.onAction(PaywallHostAction.Paywall(PaywallAction.Restore)) },
            "voltar" to { it.onAction(PaywallHostAction.Paywall(PaywallAction.Back)) },
        )
        for ((name, discard) in discards) {
            val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
            store.offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL))
            val vm = askedInMessage(store)
            discard(vm)
            vm.buyAfter(3_000)
            assertEquals(1, store.purchaseCount, name)
            assertEquals(asked, vm.paywall.error, name)
            vm.buyAfter(3_000)
            assertEquals(2, store.purchaseCount, name)
        }
    }

    @Test
    fun `tela nova pergunta de novo`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        askedInMessage(store)
        val reopened = viewModel(store, showsQuestion = false)
        reopened.onAction(PaywallHostAction.Load)
        reopened.buyAfter(3_000)
        assertEquals(1, store.purchaseCount)
        assertEquals(asked, reopened.paywall.error)
    }

    @Test
    fun `dispensar a mensagem ou reler a oferta nao tira a saida da pessoa`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = askedInMessage(store)
        vm.onAction(PaywallHostAction.Load) // ON_RESUME
        assertEquals(asked, vm.paywall.error, "a releitura não apaga a pergunta")
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.DismissError))
        assertNull(vm.paywall.error)
        vm.onAction(PaywallHostAction.Load)
        assertNull(vm.paywall.error, "dispensada, não volta sozinha")
        vm.buyAfter(2_000)
        assertEquals(2, store.purchaseCount)
    }

    @Test
    fun `assinatura que aparece antes do segundo toque libera sem vender`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = askedInMessage(store)
        store.chargeAtStore(viaFlow = false)
        vm.buyAfter(3_000)
        assertEquals(1, store.purchaseCount)
        assertTrue(vm.paywall.isPremium)
        assertNull(vm.paywall.error)
    }

    @Test
    fun `registro que mudou pergunta de novo`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL)))
        val bought = 1_800_000_000_000L
        val now = bought + 10_000L
        val old = PurchaseDoubt(MENSAL.packageId, PurchaseErrorCode.UNKNOWN, bought)
        val guard = guardWithDoubt(store, { now }, old)
        val vm = askedInMessage(store, guard)
        runTest(dispatcher) {
            assertTrue(guard.confirmUnpaid(old))
            guard.purchase(ANUAL.packageId) { PurchaseOutcome.Falha("sdk", PurchaseErrorCode.NETWORK_ERROR) }
        }
        vm.buyAfter(3_000)
        assertEquals(0, store.purchaseCount)
        assertEquals(asked, vm.paywall.error)
        vm.buyAfter(3_000)
        assertEquals(1, store.purchaseCount)
    }

    @Test
    fun `pendente ha menos de 72 h e recusado tambem sem quem mostre a pergunta`() {
        for (code in listOf(PurchaseErrorCode.PAYMENT_PENDING, PurchaseErrorCode.PAID_WITHOUT_ACCESS)) {
            val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
            val bought = 1_800_000_000_000L
            var now = bought + PurchaseGuard.WAIT_LIMIT_MS - 1
            val guard = guardWithDoubt(store, { now }, PurchaseDoubt(MENSAL.packageId, code, bought))
            val vm = viewModel(store, guard = guard, showsQuestion = false)
            vm.onAction(PaywallHostAction.Load)
            repeat(3) {
                vm.buyAfter(3_000)
                assertEquals(0, store.purchaseCount, "code=$code")
                assertEquals(code.userMessage(PaywallMessages().purchaseErrors), vm.paywall.error)
            }
            now = bought + PurchaseGuard.WAIT_LIMIT_MS
            vm.buyAfter(3_000)
            assertEquals(asked, vm.paywall.error, "vencida a espera, pergunta")
            assertEquals(0, store.purchaseCount)
            vm.buyAfter(3_000)
            assertEquals(1, store.purchaseCount)
        }
    }

    @Test
    fun `com quem mostre a pergunta tocar de novo nao vale como resposta`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = viewModel(store)
        vm.buy()
        repeat(3) {
            vm.buyAfter(3_000)
            assertTrue(vm.paywall.asksPreviousPurchase)
            assertNull(vm.paywall.error)
        }
        assertEquals(1, store.purchaseCount)

        // Um dos dois saiu (troca de tela): ainda há quem mostre. Saiu o último: vira mensagem.
        vm.questionHostEntered()
        vm.questionHostLeft()
        vm.buyAfter(3_000)
        assertTrue(vm.paywall.asksPreviousPurchase)
        vm.questionHostLeft()
        vm.buyAfter(3_000)
        assertFalse(vm.paywall.asksPreviousPurchase)
        assertEquals(asked, vm.paywall.error)
        assertEquals(1, store.purchaseCount)
    }

    @Test
    fun `assinatura que aparece durante a pergunta fecha a pergunta e nao vende`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        vm.buy()
        assertTrue(vm.paywall.asksPreviousPurchase)
        store.chargeAtStore(viaFlow = false)
        vm.onAction(PaywallHostAction.Load)
        assertFalse(vm.paywall.asksPreviousPurchase)
        assertTrue(vm.paywall.isPremium)
        vm.answer(completed = false)
        assertEquals(1, store.purchaseCount)
    }

    @Test
    fun `restaurar sem compra com pagamento pendente mantem a espera`() {
        val store = lostResultStore(PurchaseErrorCode.PAYMENT_PENDING)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertEquals(PaywallMessages().purchaseErrors.paymentPending, vm.paywall.error)
        assertEquals(MENSAL.packageId, vm.paywall.pendingPurchasePlanId)
    }

    @Test
    fun `leitura da oferta que comecou antes da compra nao sobrescreve o resultado`() {
        val store = lostResultStore(PurchaseErrorCode.PAYMENT_DECLINED)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        store.gate = CompletableDeferred()
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        val declined = PaywallMessages().purchaseErrors.paymentDeclined
        assertEquals(declined, vm.paywall.error)
        store.gate?.complete(Unit)
        assertEquals(declined, vm.paywall.error)
        assertEquals(listOf(MENSAL.packageId), vm.paywall.plans.map { it.id })
        assertFalse(vm.paywall.isLoadingPlans)
    }

    @Test
    fun `acesso liberado sem assinatura da loja nao prova a compra`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        var activated = 0
        val vm = viewModel(
            object : EntitlementProvider by store {
                // A central libera no meio da compra; a loja segue sem assinatura.
                override val isPremium: StateFlow<Boolean> = MutableStateFlow(true)
            },
            onActivated = { activated++ },
        )
        vm.buy()
        assertEquals(PaywallMessages().purchaseErrors.networkError, vm.paywall.error)
        assertEquals(0, activated)
    }

    @Test
    fun `pendente ou pago sem acesso nao vende de novo no mesmo plano nem em outro`() {
        for (code in listOf(PurchaseErrorCode.PAYMENT_PENDING, PurchaseErrorCode.PAID_WITHOUT_ACCESS)) {
            val store = lostResultStore(code)
            store.offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL))
            val vm = viewModel(store)
            vm.onAction(PaywallHostAction.Load)
            vm.buy()
            store.purchaseResult = PurchaseOutcome.Ativado
            for (plan in listOf(MENSAL, ANUAL)) {
                vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(plan.packageId)))
                assertEquals(1, store.purchaseCount, "code=$code plano=${plan.packageId}")
                assertFalse(vm.paywall.isPurchasing)
                assertEquals(code.userMessage(PaywallMessages().purchaseErrors), vm.paywall.error)
                assertEquals(MENSAL.packageId, vm.paywall.pendingPurchasePlanId)
            }
        }
    }

    @Test
    fun `a orientacao nao some ao dispensar nem ao restaurar`() {
        val store = lostResultStore(PurchaseErrorCode.PAYMENT_PENDING)
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        val pending = PaywallMessages().purchaseErrors.paymentPending
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.DismissError))
        assertEquals(pending, vm.paywall.error)
        for (result in listOf(
            PurchaseOutcome.NadaParaRestaurar,
            PurchaseOutcome.Cancelado,
            PurchaseOutcome.Falha("sdk", PurchaseErrorCode.NETWORK_ERROR),
        )) {
            store.restoreResult = result
            vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
            assertEquals(pending, vm.paywall.error, "$result")
        }
    }

    @Test
    fun `tela reaberta com a folha aberta mostra os planos presos e recebe o resultado`() {
        val store = lostResultStore(PurchaseErrorCode.PAYMENT_PENDING)
        val gate = CompletableDeferred<Unit>()
        store.purchaseGate = gate
        val first = viewModel(store)
        first.onAction(PaywallHostAction.Load)
        first.buy()

        val reopened = viewModel(store)
        reopened.onAction(PaywallHostAction.Load)
        assertTrue(reopened.paywall.isPurchasing)
        assertEquals(1, reopened.paywall.plans.size)
        reopened.buy()
        assertEquals(1, store.purchaseCount)

        gate.complete(Unit)
        assertFalse(reopened.paywall.isPurchasing)
        assertEquals(PaywallMessages().purchaseErrors.paymentPending, reopened.paywall.error)
    }

    @Test
    fun `voltar ao app com a folha aberta so consulta a loja e a assinatura ativa libera`() {
        val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
        val gate = CompletableDeferred<Unit>()
        store.purchaseGate = gate
        var activated = 0
        val vm = viewModel(store, onActivated = { activated++ })
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.isPurchasing, "a loja diz inativa: o botão continua preso")

        store.chargeAtStore(viaFlow = false)
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.isPremium)
        assertFalse(vm.paywall.isPurchasing)
        // O resultado atrasado da folha não desfaz nem repete.
        gate.complete(Unit)
        assertTrue(vm.paywall.isPremium)
        assertNull(vm.paywall.error)
        assertEquals(1, activated)
    }

    @Test
    fun `provider embrulhado pelo app nao engana a trava - vale a leitura do repositorio`() {
        val loja = object : PurchaseRepository by FakePurchaseRepository(), StoreSubscriptionReader {
            // 2.405.0: responde antes da primeira folha (senão nem venderia) e cai com ela aberta.
            var down = false
            override suspend fun readSubscriptionFromStore(): SubscriptionInfo? =
                if (down) null else SubscriptionInfo(isActive = false)
        }
        PurchaseManager.initializeWith(loja)
        try {
            val store = lostResultStore(PurchaseErrorCode.NETWORK_ERROR)
            store.duringPurchase = { loja.down = true }
            val vm = viewModel(object : EntitlementProvider by store {})
            vm.buy()
            vm.buy()
            assertEquals(1, store.purchaseCount, "a loja não respondeu, e o provider diria \"inativa\"")
            assertEquals(PaywallMessages().purchaseErrors.storeUnanswered, vm.paywall.error)
        } finally {
            PurchaseManager.reset()
        }
    }

    @Test
    fun `porta da identidade que nunca responde recusa em 15 s`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(store, identityGate = { awaitCancellation() })
        vm.buy()
        dispatcher.scheduler.advanceTimeBy(14_999)
        assertTrue(vm.paywall.isPurchasing)
        dispatcher.scheduler.advanceTimeBy(2)
        assertFalse(vm.paywall.isPurchasing)
        assertEquals(PaywallMessages().identityUnconfirmed, vm.paywall.error)
        assertEquals(0, store.purchaseCount)
    }

    @Test
    fun `premium de origem desconhecida nao transforma falha em compra concluida`() {
        val store = object : EntitlementProvider by FakeStore(
            offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)),
            premium = true,
            purchaseResult = PurchaseOutcome.Falha("sdk", PurchaseErrorCode.NETWORK_ERROR),
        ) {
            var forced = 0
            override suspend fun refreshFromStore() { forced++ }
        }
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        vm.buy()
        // 2.405.0: relida só antes da folha. Depois da falha não: a loja ativa poderia ser a assinatura antiga.
        assertEquals(1, store.forced)
        assertEquals(PaywallMessages().purchaseErrors.networkError, vm.paywall.error)
    }

    @Test
    fun `loja central e trial mudos liberam a tela em 15 s com o erro de rede`() {
        val store = object : EntitlementProvider by FakeStore() {
            override suspend fun refresh(): Unit = awaitCancellation()
            override suspend fun loadOfferings(): OfferingsOutcome = awaitCancellation()
        }
        val vm = viewModel(
            store,
            source = PaywallOfferSource.CentralWithStoreFallback { awaitCancellation() },
            trialPolicy = PaywallTrialPolicy(alreadyUsed = { awaitCancellation() }),
        )
        vm.onAction(PaywallHostAction.Load)
        dispatcher.scheduler.advanceTimeBy(14_999)
        assertTrue(vm.paywall.isLoadingPlans)
        dispatcher.scheduler.advanceTimeBy(2)
        assertFalse(vm.paywall.isLoadingPlans)
        assertEquals(PaywallMessages().purchaseErrors.networkError, vm.paywall.error)
        assertTrue(crash.alertTypes.isEmpty(), "loja sem resposta é rede, não incidente")
    }

    // ------------------------------------------------------------ restaurar

    @Test
    fun `restaurar sem compra avisa por mensagem`() = runTest {
        val vm = viewModel(FakeStore(restoreResult = PurchaseOutcome.NadaParaRestaurar))
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))

        assertEquals(PaywallHostEffect.ShowMessage(PaywallMessages().nothingToRestore), vm.effect.first())
        assertFalse(vm.paywall.isPurchasing)
        assertNull(vm.paywall.error)
    }

    @Test
    fun `restaurar com assinatura ativa vira premium`() {
        val vm = viewModel(FakeStore(restoreResult = PurchaseOutcome.Ativado))
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertTrue(vm.paywall.isPremium)
    }

    @Test
    fun `restauracao que falha por incidente alerta RestauracaoFalhou`() {
        val vm = viewModel(FakeStore(restoreResult = PurchaseOutcome.Falha("sdk", PurchaseErrorCode.UNKNOWN)))
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertEquals(listOf(PaymentAlertKind.RestauracaoFalhou.slug), crash.alertTypes)
        assertEquals(PaywallMessages().purchaseErrors.unknown, vm.paywall.error)
    }

    // ------------------------------------------------------------ navegação

    @Test
    fun `gerenciar assinatura abre a loja da plataforma`() = runTest {
        val vm = viewModel(FakeStore())
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.ManageSubscription))
        assertEquals(PaywallHostEffect.OpenSubscriptionManagement, vm.effect.first())
    }

    @Test
    fun `termos e privacidade abrem as URLs legais do app`() = runTest {
        val vm = viewModel(FakeStore())
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Terms))
        assertEquals(PaywallHostEffect.OpenUrl("https://exemplo.test/termos"), vm.effect.first())
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Privacy))
        assertEquals(PaywallHostEffect.OpenUrl("https://exemplo.test/privacidade"), vm.effect.first())
    }

    @Test
    fun `voltar e ajuda viram navegacao`() = runTest {
        val vm = viewModel(FakeStore())
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Back))
        assertEquals(PaywallHostEffect.Close, vm.effect.first())
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.OpenDeveloper))
        assertEquals(PaywallHostEffect.OpenDeveloper, vm.effect.first())
    }

    @Test
    fun `dispensar o erro sem plano na tela tenta a loja de novo`() {
        val store = FakeStore(offerings = OfferingsOutcome.Falha("offline", PurchaseErrorCode.NETWORK_ERROR))
        val vm = viewModel(store)
        vm.onAction(PaywallHostAction.Load)
        store.offerings = OfferingsOutcome.Disponivel(listOf(MENSAL))
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.DismissError))

        assertEquals(2, store.loadCount)
        assertEquals(1, vm.paywall.plans.size)
        assertNull(vm.paywall.error)
    }

    @Test
    fun `medidor de uso entra e sai do estado`() {
        val vm = viewModel(FakeStore())
        val usage = UsageSnapshot(feature = "locacoes", contagem = 5, limite = 5)
        vm.onAction(PaywallHostAction.ShowUsage(usage))
        assertEquals(usage, vm.paywall.usage)
        vm.onAction(PaywallHostAction.ShowUsage(null))
        assertNull(vm.paywall.usage)
    }

    @Test
    fun `puxar para atualizar desliga o indicador ao fim`() {
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL))))
        vm.onAction(PaywallHostAction.Refresh)
        assertFalse(vm.state.value.isRefreshing)
        assertEquals(1, vm.paywall.plans.size)
    }

    // ------------------------------------------------------------ oferta central + fallback

    @Test
    fun `oferta central correlaciona com a loja e mantem a ordem e o selo`() {
        val central = FakeCentral(
            PlansResult.Available(
                listOf(centralPlan("Anual", 12), centralPlan("Mensal", 1, destaques = listOf("Tudo"))),
                fromCache = false,
            ),
        )
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, SEMESTRAL, ANUAL))),
            source = central.source,
        )
        vm.onAction(PaywallHostAction.Load)

        val p = vm.paywall
        // O semestral está na loja mas DESLIGADO na central: não aparece.
        assertEquals(listOf(MENSAL.packageId, ANUAL.packageId), p.plans.map { it.id })
        assertEquals(listOf("Tudo"), p.plans.first().highlights)
        assertEquals(listOf(ANUAL.packageId), p.plans.filter { it.isRecommended }.map { it.id })
        assertTrue(crash.alertTypes.isEmpty())
        assertEquals(listOf(false), central.forceReloads)
    }

    @Test
    fun `oferta central ilegivel cai para a loja e alerta OfertaCentralIndisponivel`() {
        val central = FakeCentral(PlansResult.Unavailable("HTTP 401"))
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, SEMESTRAL))),
            source = central.source,
            storeHighlights = { listOf("Ilimitado") },
        )
        vm.onAction(PaywallHostAction.Load)

        val p = vm.paywall
        assertEquals(listOf(1, 6), p.plans.map { it.durationMonths })
        assertEquals(listOf("Mensal", "Semestral"), p.plans.map { it.name })
        assertEquals(listOf("Ilimitado"), p.plans.first().highlights)
        assertEquals(listOf(PaymentAlertKind.OfertaCentralIndisponivel.slug), crash.alertTypes)
    }

    @Test
    fun `oferta central VAZIA nao e fallback — paywall vazio e PaywallSemPlano`() {
        val central = FakeCentral(PlansResult.Available(emptyList(), fromCache = false))
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL))),
            source = central.source,
        )
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.plans.isEmpty())
        assertEquals(listOf(PaymentAlertKind.PaywallSemPlano.slug), crash.alertTypes)
    }

    @Test
    fun `sem rede nem a oferta central alerta — e o usuario offline`() {
        val central = FakeCentral(PlansResult.Unavailable("timeout"))
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Falha("offline", PurchaseErrorCode.NETWORK_ERROR)),
            source = central.source,
        )
        vm.onAction(PaywallHostAction.Load)
        assertTrue(crash.alertTypes.isEmpty())
        assertEquals(PaywallMessages().purchaseErrors.networkError, vm.paywall.error)
    }

    @Test
    fun `puxar para atualizar rele a oferta central sem cache`() {
        val central = FakeCentral(PlansResult.Available(listOf(centralPlan("Mensal", 1)), fromCache = false))
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL))), source = central.source)
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Refresh)
        assertEquals(listOf(false, true), central.forceReloads)
    }

    @Test
    fun `leitura central que lanca excecao nao trava a tela em carregando`() {
        val source = PaywallOfferSource.CentralWithStoreFallback { error("boom") }
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL))), source = source)
        vm.onAction(PaywallHostAction.Load)
        assertFalse(vm.paywall.isLoadingPlans)
        assertEquals(PaywallMessages().purchaseErrors.unknown, vm.paywall.error)
    }

    // ------------------------------------------------------------ economia

    @Test
    fun `economia sobre o mensal vai no selo do plano de destaque`() {
        val vm = viewModel(
            FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, SEMESTRAL, ANUAL))),
            savings = PaywallSavings(pricePerMonthLabel = { micros, cur -> "$cur ${micros / 10_000}/mês" }),
        )
        vm.onAction(PaywallHostAction.Load)

        val byId = vm.paywall.plans.associateBy { it.id }
        // Mensal 10,00/mês · Semestral 8,33/mês (16%) · Anual 7,50/mês (25%)
        assertNull(byId.getValue(MENSAL.packageId).badgeLabel)
        assertNull(byId.getValue(MENSAL.packageId).pricePerMonthLabel)
        assertEquals("Economize 16%", byId.getValue(SEMESTRAL.packageId).badgeLabel)
        assertEquals("Economize 25%", byId.getValue(ANUAL.packageId).badgeLabel)
        assertEquals("BRL 750/mês", byId.getValue(ANUAL.packageId).pricePerMonthLabel)
    }

    @Test
    fun `economia desligada nao mexe nos cards`() {
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL))))
        vm.onAction(PaywallHostAction.Load)
        assertTrue(vm.paywall.plans.all { it.badgeLabel == null && it.pricePerMonthLabel == null })
    }

    // ------------------------------------------------------------ teste grátis pela loja (2.231.0)

    private fun comTrial(p: PurchasePackage, eligibility: TrialEligibility, canSkip: Boolean = true) =
        p.copy(freeTrial = FreeTrialPeriod(1, FreeTrialUnit.WEEK), trialEligibility = eligibility, canSkipFreeTrial = canSkip)

    @Test
    fun `trial confirmado pela loja vira 7 dias gratis no card com o termo de cobranca`() {
        val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(comTrial(MENSAL, TrialEligibility.ELIGIBLE)))))
        vm.onAction(PaywallHostAction.Load)

        val plano = vm.paywall.plans.single()
        assertEquals("7 dias", plano.trial?.periodLabel)
        assertEquals("Começar 7 dias grátis", PaywallTexts().ctaLabel(plano))
        assertEquals(
            "Grátis por 7 dias, depois R$ 10/mês. Renova automaticamente; cancele quando quiser.",
            PaywallTexts().trialTerms(plano),
        )
    }

    @Test
    fun `elegibilidade desconhecida ou negada nunca promete trial`() {
        listOf(TrialEligibility.UNKNOWN, TrialEligibility.INELIGIBLE, TrialEligibility.NO_OFFER).forEach { e ->
            val vm = viewModel(FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(comTrial(MENSAL, e)))))
            vm.onAction(PaywallHostAction.Load)
            val plano = vm.paywall.plans.single()
            assertNull(plano.trial, "elegibilidade $e")
            assertEquals("Assinar", PaywallTexts().ctaLabel(plano))
            assertNull(PaywallTexts().trialTerms(plano))
        }
    }

    @Test
    fun `trial ja usado no backend - Android compra o plano base e mostra Assinar`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(comTrial(MENSAL, TrialEligibility.ELIGIBLE))))
        val vm = viewModel(store, trialPolicy = PaywallTrialPolicy(alreadyUsed = { true }))
        vm.onAction(PaywallHostAction.Load)

        assertNull(vm.paywall.plans.single().trial)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(true, store.purchasedWithoutFreeTrial)
    }

    @Test
    fun `trial ja usado - iOS sem offering alternativo - opcao A - mostra o que a Apple vai dar`() {
        val store = FakeStore(
            offerings = OfferingsOutcome.Disponivel(listOf(comTrial(MENSAL, TrialEligibility.ELIGIBLE, canSkip = false))),
        )
        val vm = viewModel(store, trialPolicy = PaywallTrialPolicy(alreadyUsed = { true }))
        vm.onAction(PaywallHostAction.Load)

        assertEquals("7 dias", vm.paywall.plans.single().trial?.periodLabel)
        assertTrue(store.requestedOfferings.isEmpty())
    }

    @Test
    fun `trial ja usado - iOS com offering sem trial - opcao B - vende o offering alternativo`() {
        val semTrial = MENSAL.copy(packageId = "\$rc_monthly", storeProductId = "premium_mensal_teste_sem_trial")
        val store = FakeStore(
            offerings = OfferingsOutcome.Disponivel(listOf(comTrial(MENSAL, TrialEligibility.ELIGIBLE, canSkip = false))),
        ).apply { offeringsById = mapOf("sem-trial" to OfferingsOutcome.Disponivel(listOf(semTrial))) }
        val vm = viewModel(store, trialPolicy = PaywallTrialPolicy(alreadyUsed = { true }, offeringWithoutTrial = "sem-trial"))
        vm.onAction(PaywallHostAction.Load)

        assertEquals(listOf("sem-trial"), store.requestedOfferings)
        assertNull(vm.paywall.plans.single().trial)
    }

    @Test
    fun `offering sem trial vazio volta ao catalogo normal - nunca tela vazia`() {
        val store = FakeStore(
            offerings = OfferingsOutcome.Disponivel(listOf(comTrial(MENSAL, TrialEligibility.ELIGIBLE, canSkip = false))),
        )
        val vm = viewModel(store, trialPolicy = PaywallTrialPolicy(alreadyUsed = { true }, offeringWithoutTrial = "sem-trial"))
        vm.onAction(PaywallHostAction.Load)

        assertEquals(1, vm.paywall.plans.size)
        assertEquals("7 dias", vm.paywall.plans.single().trial?.periodLabel)
    }

    @Test
    fun `falha ao ler o trial usado deixa a loja decidir`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(comTrial(MENSAL, TrialEligibility.ELIGIBLE))))
        val vm = viewModel(store, trialPolicy = PaywallTrialPolicy(alreadyUsed = { error("sem rede") }))
        vm.onAction(PaywallHostAction.Load)

        assertEquals("7 dias", vm.paywall.plans.single().trial?.periodLabel)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(false, store.purchasedWithoutFreeTrial)
    }

    // ------------------------------------------------------------ produto sem trial por regra (2.357.0)

    @Test
    fun `sem trial por regra - Android compra o plano base mostra Assinar e alerta TrialForaDaRegra`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(comTrial(MENSAL, TrialEligibility.ELIGIBLE))))
        val vm = viewModel(store, trialPolicy = PaywallTrialPolicy.NoTrial)
        vm.onAction(PaywallHostAction.Load)

        val plano = vm.paywall.plans.single()
        assertNull(plano.trial)
        assertEquals("Assinar", PaywallTexts().ctaLabel(plano))
        assertNull(PaywallTexts().trialTerms(plano))
        assertEquals(listOf("trial_fora_da_regra"), crash.alertTypes)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(true, store.purchasedWithoutFreeTrial)
    }

    @Test
    fun `sem trial por regra - iOS sem como pular mostra o trial com o termo de cobranca nunca esconde`() {
        val store = FakeStore(
            offerings = OfferingsOutcome.Disponivel(listOf(comTrial(MENSAL, TrialEligibility.ELIGIBLE, canSkip = false))),
        )
        val vm = viewModel(store, trialPolicy = PaywallTrialPolicy.NoTrial)
        vm.onAction(PaywallHostAction.Load)

        val plano = vm.paywall.plans.single()
        assertEquals("7 dias", plano.trial?.periodLabel)
        assertEquals("Começar 7 dias grátis", PaywallTexts().ctaLabel(plano))
        assertTrue(PaywallTexts().trialTerms(plano)!!.startsWith("Grátis por 7 dias"))
        assertEquals(listOf("trial_fora_da_regra"), crash.alertTypes)
    }

    @Test
    fun `sem trial por regra e loja sem oferta gratis - nada muda e nao alerta`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL, ANUAL)))
        val vm = viewModel(store, trialPolicy = PaywallTrialPolicy.NoTrial)
        vm.onAction(PaywallHostAction.Load)

        assertEquals(2, vm.paywall.plans.size)
        assertTrue(crash.alertTypes.isEmpty())
    }

    @Test
    fun `default oferece trial - a politica antiga nao muda`() {
        assertTrue(PaywallTrialPolicy().offersTrial)
        assertFalse(PaywallTrialPolicy.NoTrial.offersTrial)
    }

    // ------------------------------------------------------------ porta da identidade (2.233.0)

    @Test
    fun `loja fora da conta logada recusa a compra sem chamar a loja`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(store, identityGate = { StoreIdentityStatus.MISMATCH })
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))

        assertNull(store.purchasedPackageId)
        assertFalse(vm.paywall.isPurchasing)
        assertFalse(vm.paywall.isPremium)
        assertEquals(PaywallMessages().identityUnconfirmed, vm.paywall.error)
    }

    @Test
    fun `sem ninguem logado a restauracao e recusada`() {
        val store = FakeStore(restoreResult = PurchaseOutcome.Ativado)
        val vm = viewModel(store, identityGate = { StoreIdentityStatus.NO_SUBJECT })
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.Restore))
        assertEquals(0, store.restoreCount)
        assertEquals(PaywallMessages().identityUnconfirmed, vm.paywall.error)
        assertFalse(vm.paywall.isPremium)
    }

    @Test
    fun `loja identificada com a conta logada compra normalmente`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(store, identityGate = { StoreIdentityStatus.BOUND })
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(MENSAL.packageId, store.purchasedPackageId)
        assertTrue(vm.paywall.isPremium)
    }

    @Test
    fun `app sem conta - identidade nao declarada - compra como sempre`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(store, identityGate = { StoreIdentityStatus.UNMANAGED })
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertEquals(MENSAL.packageId, store.purchasedPackageId)
    }

    @Test
    fun `porta que falha por excecao recusa — na duvida de quem e a compra nao se vende`() {
        val store = FakeStore(offerings = OfferingsOutcome.Disponivel(listOf(MENSAL)))
        val vm = viewModel(store, identityGate = { error("boom") })
        vm.onAction(PaywallHostAction.Load)
        vm.onAction(PaywallHostAction.Paywall(PaywallAction.SelectPlan(MENSAL.packageId)))
        assertNull(store.purchasedPackageId)
        assertEquals(PaywallMessages().identityUnconfirmed, vm.paywall.error)
    }
}
