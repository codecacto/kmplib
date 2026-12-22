package br.com.codecacto.kmplib.monetization.entitlement

import br.com.codecacto.kmplib.monetization.alert.PaymentAlertKind
import br.com.codecacto.kmplib.monetization.alert.PaymentAlertReporter
import br.com.codecacto.kmplib.monetization.purchase.FakePurchaseRepository
import br.com.codecacto.kmplib.monetization.purchase.PurchaseErrorCode
import br.com.codecacto.kmplib.monetization.purchase.PurchaseManager
import br.com.codecacto.kmplib.monetization.purchase.PurchaseRepository
import br.com.codecacto.kmplib.monetization.purchase.PurchaseResult
import br.com.codecacto.kmplib.monetization.purchase.StoreReplacementMode
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionChange
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionInfo
import br.com.codecacto.kmplib.observability.CrashLevel
import br.com.codecacto.kmplib.observability.CrashReporter
import br.com.codecacto.kmplib.observability.CrashReporterConfig
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Compra que a loja conclui sem a assinatura ativa: relê sem cache antes de dizer "ativado". */
class PurchaseWithoutAccessTest {

    private val inactive = SubscriptionInfo(isActive = false)
    private val active = SubscriptionInfo(isActive = true, productId = "premium_mensal_teste")

    /** Loja COM cache: só a releitura forçada traz o que está no servidor. */
    private class CachedStore(
        private val result: PurchaseResult,
        private val onServer: SubscriptionInfo,
        private var cached: SubscriptionInfo = SubscriptionInfo(isActive = false),
    ) : PurchaseRepository by FakePurchaseRepository() {
        var cachedReads = 0
        var forcedReads = 0
        override suspend fun purchasePackage(packageId: String) = result
        override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean) = result
        override suspend fun changeSubscription(packageId: String, change: SubscriptionChange) = result
        override suspend fun getSubscriptionInfo() = cached
        override suspend fun syncSubscriptionState() { cachedReads++ }
        override suspend fun refreshSubscriptionState() {
            forcedReads++
            cached = onServer
        }
    }

    private fun install(result: PurchaseResult, onServer: SubscriptionInfo): CachedStore {
        val store = CachedStore(result, onServer)
        PurchaseManager.initializeWith(store)
        return store
    }

    @AfterTest
    fun limpar() = PurchaseManager.reset()

    @Test
    fun `compra ja ativa vira Ativado sem reler a loja`() = runTest {
        val store = install(PurchaseResult.Success(active), onServer = active)
        assertEquals<PurchaseOutcome>(PurchaseOutcome.Ativado, PurchaseManagerEntitlementProvider().purchasePackage("m"))
        assertEquals(0, store.forcedReads)
    }

    @Test
    fun `compra inativa que a releitura sem cache mostra ativa vira Ativado`() = runTest {
        val store = install(PurchaseResult.Success(inactive), onServer = active)
        assertEquals<PurchaseOutcome>(PurchaseOutcome.Ativado, PurchaseManagerEntitlementProvider().purchasePackage("m"))
        assertEquals(1, store.forcedReads)
    }

    @Test
    fun `compra inativa mesmo depois da releitura nao vira Ativado`() = runTest {
        install(PurchaseResult.Success(inactive), onServer = inactive)
        val provider = PurchaseManagerEntitlementProvider()
        val compra = assertIs<PurchaseOutcome.Falha>(provider.purchasePackage("m"))
        assertEquals(PurchaseErrorCode.PAID_WITHOUT_ACCESS, compra.code)
        val troca = assertIs<PurchaseOutcome.Falha>(
            provider.changeSubscription("m", SubscriptionChange("antigo", StoreReplacementMode.entries.first())),
        )
        assertEquals(PurchaseErrorCode.PAID_WITHOUT_ACCESS, troca.code)
    }

    @Test
    fun `refresh normal continua usando o cache`() = runTest {
        val store = install(PurchaseResult.Cancelled, onServer = active)
        PurchaseManagerEntitlementProvider().refresh()
        assertEquals(1 to 0, store.cachedReads to store.forcedReads)
    }

    @Test
    fun `o alerta leva o codigo legivel e nada mais`() {
        var detalhe: String? = null
        val crash = object : CrashReporter {
            override val isActive = true
            override fun init(config: CrashReporterConfig) = Unit
            override fun captureException(throwable: Throwable, tags: Map<String, String>) = Unit
            override fun captureMessage(message: String, level: CrashLevel, tags: Map<String, String>, fingerprint: List<String>) {
                detalhe = tags["detalhe"]
            }
            override fun addBreadcrumb(message: String, category: String?, level: CrashLevel) = Unit
            override fun setUser(id: String?) = Unit
            override fun clearUser() = Unit
            override fun setTag(key: String, value: String) = Unit
        }
        PaymentAlertReporter(crash, projeto = "teste", automationSignal = { null })
            .report(PaymentAlertKind.CompraFalhou, detalhe = "code=${PurchaseErrorCode.PAID_WITHOUT_ACCESS}")
        assertEquals("code=PAID_WITHOUT_ACCESS", detalhe)
    }
}
