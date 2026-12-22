package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.core.prefs.InMemoryAppPreferences
import br.com.codecacto.kmplib.monetization.entitlement.PurchaseOutcome
import br.com.codecacto.kmplib.platform.audience.AppAudience
import br.com.codecacto.kmplib.platform.audience.KmpLibAudience
import br.com.codecacto.kmplib.platform.audience.ParentalGate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** Compra promovida da App Store: portão de pais (2.259.1) e trava contra a segunda cobrança (2.403.0). */
@OptIn(ExperimentalCoroutinesApi::class)
class PromoPurchaseGateTest {

    private val host = Any()
    private val prefs = InMemoryAppPreferences()
    private val memory = PreferencesPurchaseDoubtMemory { prefs }
    private var answer: StoreSubscriptionAnswer = StoreSubscriptionAnswer.Inactive
    private val guard = PurchaseGuard(memory, { answer }, { 1_800_000_000_000L })
    private var started = 0
    private var outcome: PurchaseOutcome = PurchaseOutcome.Ativado

    /** @param active o produto ativo. 2.405.0: vem da leitura feita antes da folha, e não de um parâmetro à parte. */
    private suspend fun promo(isSubscription: Boolean = true, active: String? = null): PurchaseOutcome? {
        if (active != null) answer = StoreSubscriptionAnswer.Active(SubscriptionInfo(isActive = true, productId = active))
        return guardPromoPurchase(guard, "anual", isSubscription) {
            started++
            outcome
        }
    }

    @BeforeTest
    fun setUp() = clean()

    @AfterTest
    fun tearDown() = clean()

    private fun clean() {
        ParentalGate.pending.value?.let { ParentalGate.resolve(it, passed = false) }
        ParentalGate.detachHost(host)
        KmpLibAudience.configure(AppAudience.GENERAL)
    }

    private fun kids() {
        KmpLibAudience.configure(AppAudience.KIDS)
        ParentalGate.attachHost(host)
    }

    @Test
    fun semDuvidaCompraEFechaAMarca() = runTest {
        assertEquals<PurchaseOutcome?>(PurchaseOutcome.Ativado, promo())
        assertEquals(1, started)
        assertNull(memory.load())
        assertNull(ParentalGate.pending.value)
    }

    @Test
    fun compraEmDuvidaDescartaEmQualquerRespostaDaLoja() = runTest {
        for (code in listOf(PurchaseErrorCode.NETWORK_ERROR, PurchaseErrorCode.PAYMENT_PENDING)) {
            for (a in listOf(StoreSubscriptionAnswer.Inactive, StoreSubscriptionAnswer.NoAnswer)) {
                memory.save(PurchaseDoubt("mensal", code, 1_800_000_000_000L))
                answer = a
                val reopened = PurchaseGuard(memory, { answer }, { 1_800_000_000_000L })
                assertNull(guardPromoPurchase(reopened, "anual", true) { error("não devia abrir") }, "$code $a")
                assertEquals("mensal", memory.load()?.productId)
            }
        }
    }

    @Test
    fun resultadoPerdidoDaPromoSeguraAProximaCompra() = runTest {
        outcome = PurchaseOutcome.Falha("sdk", PurchaseErrorCode.NETWORK_ERROR)
        promo(active = "mensal")
        assertEquals("anual", memory.load()?.productId)
        assertEquals("mensal", memory.load()?.previousStoreProductId)
        assertEquals(PurchaseGuardCheck.CONFIRM_PREVIOUS, guard.check())
        assertNull(promo())
        assertEquals(1, started)
    }

    @Test
    fun comFolhaAbertaNaTelaAPromoEDescartada() = runTest {
        val sheet = CompletableDeferred<PurchaseOutcome>()
        launch { guard.purchase("mensal") { sheet.await() } }
        runCurrent()
        assertNull(promo())
        assertEquals(0, started)
        sheet.complete(PurchaseOutcome.Cancelado)
    }

    @Test
    fun itemAvulsoFicaForaDaTrava() = runTest {
        memory.save(PurchaseDoubt("mensal", PurchaseErrorCode.PAYMENT_PENDING, 1_800_000_000_000L))
        assertNotNull(promo(isSubscription = false))
        assertEquals("mensal", memory.load()?.productId)
    }

    @Test
    fun infantilSoCompraDepoisDoAdultoPassar() = runTest {
        kids()
        val purchase = async { promo() }
        runCurrent()
        assertEquals(0, started)
        ParentalGate.resolve(assertNotNull(ParentalGate.pending.value), passed = true)
        assertNotNull(purchase.await())
        assertEquals(1, started)
    }

    @Test
    fun infantilNegadoDescartaSemDeixarDuvida() = runTest {
        kids()
        val purchase = async { promo() }
        runCurrent()
        ParentalGate.resolve(assertNotNull(ParentalGate.pending.value), passed = false)
        assertNull(purchase.await())
        assertEquals(0, started)
        assertNull(memory.load())
    }

    @Test
    fun itemAvulsoNoInfantilTambemPassaPeloPortao() = runTest {
        kids()
        for (passed in listOf(false, true)) {
            started = 0
            val purchase = async { promo(isSubscription = false) }
            runCurrent()
            assertEquals(0, started, "a folha não abre antes do adulto")
            ParentalGate.resolve(assertNotNull(ParentalGate.pending.value), passed = passed)
            assertEquals(if (passed) PurchaseOutcome.Ativado else null, purchase.await())
            assertEquals(if (passed) 1 else 0, started)
        }
        assertNull(memory.load(), "item avulso não deixa marca")
    }

    @Test
    fun infantilSemHostNegaEDescarta() = runTest {
        KmpLibAudience.configure(AppAudience.KIDS)
        assertNull(promo())
        assertNull(ParentalGate.pending.value)
    }

    @Test
    fun compraDaTelaDuranteOPortaoVence() = runTest {
        kids()
        val purchase = async { promo() }
        runCurrent()
        guard.begin("mensal")
        ParentalGate.resolve(assertNotNull(ParentalGate.pending.value), passed = true)
        assertNull(purchase.await())
        assertEquals(0, started)
        assertEquals("mensal", memory.load()?.productId)
    }

    @Test
    fun assinaturaAtivaNoMesmoProdutoDescarta() = runTest {
        assertNull(promo(active = "ANUAL:base"))
        assertEquals(0, started)
        assertNull(memory.load())
    }

    @Test
    fun assinaturaDeOutraLojaOuDeProdutoDesconhecidoDescarta() = runTest {
        val outraLoja = PurchaseStore.entries.first { it != platformPurchaseStore() }
        for (info in listOf(
            SubscriptionInfo(isActive = true, productId = "mensal", store = outraLoja),
            SubscriptionInfo(isActive = true, productId = null),
        )) {
            answer = StoreSubscriptionAnswer.Active(info)
            assertNull(promo())
        }
        assertEquals(0, started, "seria uma segunda assinatura")
    }

    @Test
    fun lojaSemRespostaDescartaSemDeixarDuvida() = runTest {
        answer = StoreSubscriptionAnswer.NoAnswer
        assertNull(promo())
        assertEquals(0, started)
        assertNull(memory.load())
    }
}
