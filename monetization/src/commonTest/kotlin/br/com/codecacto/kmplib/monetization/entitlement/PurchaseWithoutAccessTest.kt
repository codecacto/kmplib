package br.com.codecacto.kmplib.monetization.entitlement

import br.com.codecacto.kmplib.monetization.alert.PaymentAlertKind
import br.com.codecacto.kmplib.monetization.alert.PaymentAlertReporter
import br.com.codecacto.kmplib.monetization.purchase.FakePurchaseRepository
import br.com.codecacto.kmplib.monetization.purchase.PurchaseErrorCode
import br.com.codecacto.kmplib.monetization.purchase.PurchaseManager
import br.com.codecacto.kmplib.monetization.purchase.PurchaseRepository
import br.com.codecacto.kmplib.monetization.purchase.PurchaseResult
import br.com.codecacto.kmplib.monetization.purchase.RestoreResult
import br.com.codecacto.kmplib.monetization.purchase.StoreReplacementMode
import br.com.codecacto.kmplib.monetization.purchase.StoreSubscriptionAnswer
import br.com.codecacto.kmplib.monetization.purchase.StoreSubscriptionReader
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionChange
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionInfo
import br.com.codecacto.kmplib.monetization.purchase.cachedOrReloaded
import br.com.codecacto.kmplib.monetization.purchase.checkSubscriptionAtStore
import br.com.codecacto.kmplib.monetization.purchase.toPurchaseError
import br.com.codecacto.kmplib.monetization.purchase.withStoreConfirmation
import br.com.codecacto.kmplib.observability.CrashLevel
import br.com.codecacto.kmplib.observability.CrashReporter
import br.com.codecacto.kmplib.observability.CrashReporterConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame

@OptIn(ExperimentalCoroutinesApi::class)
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

    /** Loja que nunca responde à releitura nem à restauração. */
    private class SilentStore(private val result: PurchaseResult) : PurchaseRepository by FakePurchaseRepository() {
        override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean) = result
        override suspend fun refreshSubscriptionState(): Unit = awaitCancellation()
        override suspend fun restorePurchases(): RestoreResult = awaitCancellation()
    }

    @Test
    fun `releitura que nunca termina desiste em 20 segundos`() = runTest {
        PurchaseManager.initializeWith(SilentStore(PurchaseResult.Success(inactive)))
        val compra = assertIs<PurchaseOutcome.Falha>(PurchaseManagerEntitlementProvider().purchasePackage("m"))
        assertEquals(PurchaseErrorCode.PAID_WITHOUT_ACCESS, compra.code)
        assertEquals(20_000L, currentTime)
    }

    @Test
    fun `restauracao que nunca termina desiste em 60 segundos sem virar incidente`() = runTest {
        PurchaseManager.initializeWith(SilentStore(PurchaseResult.Cancelled))
        val restauracao = assertIs<PurchaseOutcome.Falha>(PurchaseManagerEntitlementProvider().restore())
        assertEquals(PurchaseErrorCode.NETWORK_ERROR, restauracao.code)
        assertEquals(60_000L, currentTime)
    }

    @Test
    fun `restauracao concluida com a assinatura inativa nao libera`() = runTest {
        PurchaseManager.initializeWith(object : PurchaseRepository by FakePurchaseRepository() {
            override suspend fun restorePurchases(): RestoreResult = RestoreResult.Success(inactive)
        })
        assertEquals<PurchaseOutcome>(PurchaseOutcome.NadaParaRestaurar, PurchaseManagerEntitlementProvider().restore())
    }

    @Test
    fun `cancelamento de quem chamou nao e engolido na leitura`() = runTest {
        PurchaseManager.initializeWith(object : PurchaseRepository by FakePurchaseRepository() {
            override suspend fun syncSubscriptionState(): Unit = throw CancellationException("tela fechou")
            override suspend fun refreshSubscriptionState(): Unit = throw CancellationException("tela fechou")
            override suspend fun getSubscriptionInfo(): SubscriptionInfo = throw CancellationException("tela fechou")
        })
        val provider = PurchaseManagerEntitlementProvider()
        assertFailsWith<CancellationException> { provider.refresh() }
        assertFailsWith<CancellationException> { provider.refreshFromStore() }
        assertFailsWith<CancellationException> { provider.subscriptionInfo() }
    }

    @Test
    fun `loja que nao respondeu e diferente de loja sem assinatura`() = runTest {
        class Reader(val answer: SubscriptionInfo?) :
            PurchaseRepository by FakePurchaseRepository(), StoreSubscriptionReader {
            override suspend fun readSubscriptionFromStore() = answer
        }
        PurchaseManager.initializeWith(Reader(null))
        assertNull(PurchaseManagerEntitlementProvider().readSubscriptionFromStore())
        PurchaseManager.reset()
        PurchaseManager.initializeWith(Reader(inactive))
        assertEquals(inactive, PurchaseManagerEntitlementProvider().readSubscriptionFromStore())
    }

    @Test
    fun `repositorio que ja insistiu na loja nao e relido pelo provider`() = runTest {
        var reads = 0
        PurchaseManager.initializeWith(object : PurchaseRepository by FakePurchaseRepository(), StoreSubscriptionReader {
            override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean) = PurchaseResult.Success(inactive)
            override suspend fun readSubscriptionFromStore(): SubscriptionInfo { reads++; return inactive }
        })
        val compra = assertIs<PurchaseOutcome.Falha>(PurchaseManagerEntitlementProvider().purchasePackage("m"))
        assertEquals(PurchaseErrorCode.PAID_WITHOUT_ACCESS, compra.code)
        assertEquals(0, reads)
    }

    @Test
    fun `assinatura que aparece na segunda tentativa vira Ativado`() = runTest {
        var reads = 0
        PurchaseManager.initializeWith(object : PurchaseRepository by FakePurchaseRepository() {
            override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean) = PurchaseResult.Success(inactive)
            override suspend fun refreshSubscriptionState() { reads++ }
            override suspend fun getSubscriptionInfo() = if (reads >= 2) active else inactive
        })
        assertEquals<PurchaseOutcome>(PurchaseOutcome.Ativado, PurchaseManagerEntitlementProvider().purchasePackage("m"))
        assertEquals(2, reads)
    }

    @Test
    fun `quem usa o repositorio direto distingue inativa de sem resposta`() = runTest {
        class Reader(val answer: SubscriptionInfo?) :
            PurchaseRepository by FakePurchaseRepository(), StoreSubscriptionReader {
            override suspend fun readSubscriptionFromStore() = answer
        }
        assertEquals<StoreSubscriptionAnswer>(StoreSubscriptionAnswer.NoAnswer, Reader(null).checkSubscriptionAtStore())
        assertEquals<StoreSubscriptionAnswer>(StoreSubscriptionAnswer.Inactive, Reader(inactive).checkSubscriptionAtStore())
        assertEquals<StoreSubscriptionAnswer>(StoreSubscriptionAnswer.Active(active), Reader(active).checkSubscriptionAtStore())
        // Repositório que não sabe dizer: nunca "inativa".
        val plain = CachedStore(PurchaseResult.Cancelled, onServer = inactive)
        assertEquals<StoreSubscriptionAnswer>(StoreSubscriptionAnswer.NoAnswer, plain.checkSubscriptionAtStore())
    }

    @Test
    fun `item recarregado antes da folha tem prazo de 15 s`() = runTest {
        assertEquals("a", cachedOrReloaded("a", { "a" }) { error("não devia recarregar") }.getOrThrow())
        val silent = cachedOrReloaded<String>("a", { null }) { awaitCancellation() }
        assertEquals(15_000L, currentTime)
        assertEquals(PurchaseErrorCode.NETWORK_ERROR, silent.exceptionOrNull()?.toPurchaseError()?.code)
        val missing = cachedOrReloaded<String>("a", { null }) {}
        assertEquals(PurchaseErrorCode.PRODUCT_NOT_FOUND, missing.exceptionOrNull()?.toPurchaseError()?.code)
    }

    // ------------------------------------------ compra direta pelo repositório (RevenueCat)

    @Test
    fun `compra direta inativa devolve Success com a assinatura relida`() = runTest {
        val result = PurchaseResult.Success(inactive).withStoreConfirmation { active }
        assertEquals<PurchaseResult>(PurchaseResult.Success(active), result)
    }

    @Test
    fun `compra direta sem resposta na releitura continua Success inativo`() = runTest {
        val result = PurchaseResult.Success(inactive).withStoreConfirmation { null }
        assertEquals<PurchaseResult>(PurchaseResult.Success(inactive), result)
    }

    @Test
    fun `compra direta ativa, recusada ou cancelada nao rele a loja`() = runTest {
        for (result in listOf(
            PurchaseResult.Success(active),
            PurchaseResult.Error("sdk", PurchaseErrorCode.PAYMENT_DECLINED),
            PurchaseResult.Cancelled,
        )) {
            assertSame(result, result.withStoreConfirmation { error("não devia reler") })
        }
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
