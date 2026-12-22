package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.core.prefs.InMemoryAppPreferences
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

/** Por que a loja não respondeu, e a leitura obrigatória antes de vender (2.405.0). */
class StoreReadReasonTest {

    private val ativa = SubscriptionInfo(isActive = true, productId = "premium_mensal_teste")

    private class Diagnosed(val read: suspend () -> StoreSubscriptionRead) :
        PurchaseRepository by FakePurchaseRepository(), DiagnosedStoreSubscriptionReader {
        override suspend fun readSubscriptionWithReason() = read()
    }

    @Test
    fun `cada falha da loja tem o seu motivo`() {
        assertEquals(StoreReadFailure.NO_NETWORK, storeReadOf(null, PurchaseErrorCode.NETWORK_ERROR, false).failure)
        for (code in listOf(PurchaseErrorCode.STORE_ERROR, PurchaseErrorCode.CONFIGURATION_ERROR, PurchaseErrorCode.UNKNOWN, null)) {
            assertEquals(StoreReadFailure.STORE_UNAVAILABLE, storeReadOf(null, code, false).failure, "$code")
        }
        val outra = storeReadOf(ativa, null, applied = false)
        assertEquals(StoreReadFailure.ACCOUNT_CHANGED, outra.failure)
        assertEquals(StoreSubscriptionAnswer.NoAnswer, outra.answer, "ativa, mas de outra conta")
        assertEquals(StoreSubscriptionRead(StoreSubscriptionAnswer.Active(ativa)), storeReadOf(ativa, null, true))
        assertEquals(
            StoreSubscriptionRead(StoreSubscriptionAnswer.Inactive),
            storeReadOf(SubscriptionInfo(isActive = false), null, true),
        )
    }

    @Test
    fun `quem usa o repositorio recebe o motivo e a API antiga continua igual`() = runTest {
        val repo = Diagnosed { StoreSubscriptionRead(StoreSubscriptionAnswer.NoAnswer, StoreReadFailure.NO_NETWORK) }
        assertEquals(StoreReadFailure.NO_NETWORK, repo.readSubscriptionAtStore().failure)
        assertEquals<StoreSubscriptionAnswer>(StoreSubscriptionAnswer.NoAnswer, repo.checkSubscriptionAtStore())
        assertNull(repo.readSubscriptionFromStore())
        assertEquals(ativa, Diagnosed { StoreSubscriptionRead(StoreSubscriptionAnswer.Active(ativa)) }.readSubscriptionFromStore())
        assertEquals(
            false,
            Diagnosed { StoreSubscriptionRead(StoreSubscriptionAnswer.Inactive) }.readSubscriptionFromStore()?.isActive,
        )
    }

    @Test
    fun `loja muda vira prazo vencido em 15 segundos e excecao fica sem motivo`() = runTest {
        assertEquals(StoreReadFailure.TIMEOUT, Diagnosed { awaitCancellation() }.readSubscriptionAtStore().failure)
        assertEquals(15_000L, testScheduler.currentTime)
        assertEquals(
            StoreSubscriptionRead(StoreSubscriptionAnswer.NoAnswer),
            Diagnosed { error("sdk") }.readSubscriptionAtStore(),
        )
    }

    @Test
    fun `antes de vender a loja e sempre relida`() = runTest {
        var answer: StoreSubscriptionAnswer = StoreSubscriptionAnswer.Inactive
        var reads = 0
        val memory = PreferencesPurchaseDoubtMemory { prefs }
        val guard = PurchaseGuard(memory, { reads++; answer }, { 1L })
        assertEquals(PurchaseGuardCheck.ALLOWED, guard.checkBeforeBuying())
        answer = StoreSubscriptionAnswer.NoAnswer
        assertEquals(PurchaseGuardCheck.NO_ANSWER, guard.checkBeforeBuying())
        assertNull(guard.state.value.doubt, "nada foi à loja")
        answer = StoreSubscriptionAnswer.Active(ativa)
        assertEquals(PurchaseGuardCheck.ALREADY_ACTIVE, guard.checkBeforeBuying())
        assertEquals(3, reads)
        assertNull(memory.load())
    }

    @Test
    fun `leitura com a loja em outra conta nao libera a venda`() = runTest {
        val guard = PurchaseGuard(
            PreferencesPurchaseDoubtMemory { prefs }, { StoreSubscriptionAnswer.Inactive }, { 1L },
            { "conta-a" }, { null }, backgroundScope, accepts = { it == "conta-b" },
        )
        assertEquals(PurchaseGuardCheck.NO_ANSWER, guard.checkBeforeBuying())
    }

    @Test
    fun `a conta fica no registro e nunca no texto da duvida`() = runTest {
        val memory = PreferencesPurchaseDoubtMemory { prefs }
        val doubt = PurchaseDoubt("m", PurchaseErrorCode.PAYMENT_PENDING, 1L, accountId = "conta-secreta")
        memory.save(doubt)
        assertEquals(doubt, memory.load())
        assertFalse("conta-secreta" in doubt.toString())
    }

    private val prefs = InMemoryAppPreferences()
}
