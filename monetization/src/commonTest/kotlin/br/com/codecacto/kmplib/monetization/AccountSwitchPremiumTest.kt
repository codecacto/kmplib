package br.com.codecacto.kmplib.monetization

import br.com.codecacto.kmplib.monetization.PremiumStatus.FreeReason
import br.com.codecacto.kmplib.monetization.purchase.FakePurchaseRepository
import br.com.codecacto.kmplib.monetization.purchase.PurchaseConfig
import br.com.codecacto.kmplib.monetization.purchase.PurchaseIdentity
import br.com.codecacto.kmplib.monetization.purchase.PurchaseManager
import br.com.codecacto.kmplib.monetization.purchase.PurchaseRepository
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionInfo
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionReadState
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionReading
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionStateHolder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * O premium publicado é sempre o da conta da sessão (2.403.0): na troca e na saída volta a "ainda não lido",
 * sem anúncio, até a loja responder pela conta certa. Em tempo real, como o [PremiumStatusTest].
 */
class AccountSwitchPremiumTest {

    private val watchers = CoroutineScope(Job() + Dispatchers.Unconfined)

    @BeforeTest
    fun setUp() = MonetizationManager.reset()

    @AfterTest
    fun tearDown() {
        watchers.cancel()
        MonetizationManager.reset()
    }

    private fun start(store: AccountStore, timeout: Duration = 30.seconds) {
        PurchaseManager.initializeWith(store)
        MonetizationManager.initialize(
            MonetizationConfig.Freemium(PurchaseConfig(androidApiKey = "goog_x", iosApiKey = "appl_x")),
            premiumResolutionTimeout = timeout,
        )
    }

    private suspend fun startWithPremium(store: AccountStore, timeout: Duration = 30.seconds) {
        PurchaseManager.initializeWith(store)
        MonetizationManager.syncIdentity("A")
        start(store, timeout)
        assertTrue(eventually { MonetizationManager.premiumStatus.value == PremiumStatus.Premium })
    }

    /** Tudo o que [flow] mostrou daqui em diante. */
    private fun record(flow: StateFlow<Boolean>): StateFlow<List<Boolean>> {
        val seen = MutableStateFlow(emptyList<Boolean>())
        flow.onEach { value -> seen.update { it + value } }.launchIn(watchers)
        return seen
    }

    @Test
    fun `resposta tardia de A com B atual nunca vira premium`() = runBlocking<Unit> {
        val store = AccountStore(premium = setOf("A"))
        PurchaseManager.initializeWith(store)
        MonetizationManager.syncIdentity("B")
        start(store)
        assertTrue(eventually { MonetizationManager.premiumStatus.value == PremiumStatus.Free(FreeReason.STORE) })
        val premium = record(MonetizationManager.isPremium)

        store.answerAs("A")

        assertTrue(eventually { MonetizationManager.premiumStatus.value == PremiumStatus.Unknown })
        delay(100)
        assertFalse(MonetizationManager.isPremiumForSubject("B"))
        MonetizationManager.reconcileIdentity()
        assertTrue(eventually { MonetizationManager.premiumStatus.value == PremiumStatus.Free(FreeReason.STORE) })
        assertFalse(true in premium.value)
    }

    @Test
    fun `sair com o logOut lento espera sem premium e sem anuncio`() = runBlocking<Unit> {
        val store = AccountStore(premium = setOf("A"))
        startWithPremium(store)
        val gate = CompletableDeferred<Unit>()
        store.resetGate = gate
        val ads = record(MonetizationManager.shouldShowAds)

        val logout = launch(Dispatchers.Default) { MonetizationManager.syncIdentity(null as String?) }
        assertTrue(eventually { !MonetizationManager.isPremium.value })
        assertEquals(PremiumStatus.Unknown, MonetizationManager.premiumStatus.value)
        val premium = record(MonetizationManager.isPremium)

        store.answerAs("A")
        delay(100)
        assertEquals(PremiumStatus.Unknown, MonetizationManager.premiumStatus.value)
        assertFalse(true in ads.value, "anúncio antes da resposta")

        gate.complete(Unit)
        logout.join()
        assertTrue(eventually { MonetizationManager.premiumStatus.value == PremiumStatus.Free(FreeReason.STORE) })
        assertTrue(eventually { MonetizationManager.shouldShowAds.value })
        assertFalse(true in premium.value)
    }

    @Test
    fun `trocar de um pagante para outro nao pisca anuncio nem Free`() = runBlocking<Unit> {
        val store = AccountStore(premium = setOf("A", "B"))
        startWithPremium(store)
        val gate = CompletableDeferred<Unit>()
        store.identifyGate = gate
        val ads = record(MonetizationManager.shouldShowAds)
        val statuses = MutableStateFlow(emptyList<PremiumStatus>())
        MonetizationManager.premiumStatus.onEach { s -> statuses.update { it + s } }.launchIn(watchers)

        val login = launch(Dispatchers.Default) { MonetizationManager.syncIdentity("B") }
        assertTrue(eventually { MonetizationManager.premiumStatus.value == PremiumStatus.Unknown })
        gate.complete(Unit)
        login.join()

        assertTrue(eventually { MonetizationManager.premiumStatus.value == PremiumStatus.Premium })
        assertTrue(MonetizationManager.isPremiumForSubject("B"))
        assertFalse(true in ads.value)
        assertTrue(statuses.value.none { it is PremiumStatus.Free })
    }

    @Test
    fun `sem resposta da conta nova o teto resolve e a anterior nao o desfaz`() = runBlocking<Unit> {
        val store = AccountStore(premium = setOf("A"))
        startWithPremium(store, timeout = 200.milliseconds)
        store.resetGate = CompletableDeferred()
        val logout = launch(Dispatchers.Default) { MonetizationManager.syncIdentity(null as String?) }
        val timedOut = PremiumStatus.Free(FreeReason.TIMEOUT)
        assertTrue(eventually { MonetizationManager.premiumStatus.value == timedOut })

        store.answerAs("A")
        delay(100)
        assertEquals<PremiumStatus>(timedOut, MonetizationManager.premiumStatus.value)
        assertFalse(MonetizationManager.isPremium.value)
        store.resetGate?.complete(Unit)
        logout.join()
    }

    @Test
    fun `abrir sem sessao ainda nao descarta a resposta do aparelho`() = runBlocking<Unit> {
        val store = AccountStore(premium = setOf("A"), initial = "A")
        MonetizationManager.syncIdentity(null as String?)
        start(store)
        assertTrue(eventually { MonetizationManager.premiumStatus.value == PremiumStatus.Premium })
        MonetizationManager.syncIdentity("A")
        delay(100)
        assertEquals<PremiumStatus>(PremiumStatus.Premium, MonetizationManager.premiumStatus.value)
    }

    /** Teto folgado: o primeiro teste paga a partida da JVM, e a máquina pode estar cheia. */
    private suspend fun eventually(condition: () -> Boolean): Boolean = withContext(Dispatchers.Default) {
        withTimeoutOrNull(20_000) {
            while (!condition()) delay(10)
            true
        } ?: false
    }

    /** Loja que diz de que conta é cada resposta, pelo mesmo estado do adaptador da RevenueCat. */
    private class AccountStore(
        private val premium: Set<String>,
        initial: String = PurchaseIdentity.ANONYMOUS_ID_PREFIX + "a",
    ) : PurchaseRepository by FakePurchaseRepository() {
        private val holder = SubscriptionStateHolder()
        private val account = MutableStateFlow(initial)
        var identifyGate: CompletableDeferred<Unit>? = null
        var resetGate: CompletableDeferred<Unit>? = null

        override val subscriptionState: Flow<SubscriptionInfo> = holder.subscriptionState
        override val subscriptionReadState: Flow<SubscriptionReadState> = holder.readState
        override val subscriptionReading: Flow<SubscriptionReading> = holder.reading

        override fun currentAppUserId(): String = account.value

        /** O SDK concluiu uma troca para [id], pedida ou atrasada. */
        fun answerAs(id: String) {
            account.value = id
            holder.identityChanged(SubscriptionInfo(isActive = id in premium), id)
        }

        override suspend fun identify(appUserId: String): Result<Unit> {
            identifyGate?.await()
            answerAs(appUserId)
            return Result.success(Unit)
        }

        override suspend fun resetIdentity(): Result<Unit> {
            resetGate?.await()
            answerAs(PurchaseIdentity.ANONYMOUS_ID_PREFIX + "b")
            return Result.success(Unit)
        }

        override suspend fun syncSubscriptionState() {
            holder.publish(SubscriptionInfo(isActive = account.value in premium), account.value)
        }
    }
}
