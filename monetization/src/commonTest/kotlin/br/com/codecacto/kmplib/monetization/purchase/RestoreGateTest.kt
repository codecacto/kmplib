package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.platform.audience.AppAudience
import br.com.codecacto.kmplib.platform.audience.KmpLibAudience
import br.com.codecacto.kmplib.platform.audience.ParentalGate
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Restauração x portão de pais: recusa não é erro, e o prazo da loja só conta depois da resposta. */
@OptIn(ExperimentalCoroutinesApi::class)
class RestoreGateTest {

    private val host = Any()
    private var calls = 0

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

    private suspend fun restoreNothing(): RestoreResult {
        calls++
        return RestoreResult.NoPurchasesToRestore
    }

    /** A sequência inteira num teste só: a passagem recente vive no processo e atravessaria os testes. */
    @Test
    fun `app infantil pergunta, a recusa nao e erro e o tempo do adulto nao conta`() = runTest {
        kids()
        val refused = async { withRestoreDeadline { restoreBehindParentalGate(::restoreNothing) } }
        runCurrent()
        ParentalGate.resolve(assertNotNull(ParentalGate.pending.value), passed = false)
        val error = refused.await() as RestoreResult.Error
        assertEquals(PurchaseErrorCode.USER_CANCELLED, error.code)
        assertEquals(0, calls)

        val slow = async { withRestoreDeadline { restoreBehindParentalGate { awaitCancellation() } } }
        runCurrent()
        advanceTimeBy(600_000)
        runCurrent()
        val request = assertNotNull(ParentalGate.pending.value, "o prazo não fecha o portão")
        assertFalse(slow.isCompleted)
        ParentalGate.resolve(request, passed = true)
        advanceTimeBy(59_999)
        runCurrent()
        assertFalse(slow.isCompleted)
        advanceTimeBy(2)
        runCurrent()
        assertTrue(slow.isCompleted)

        // Passou agora há pouco: não pergunta de novo.
        assertEquals<RestoreResult>(RestoreResult.NoPurchasesToRestore, restoreBehindParentalGate(::restoreNothing))
        assertNull(ParentalGate.pending.value)
    }

    @Test
    fun `publico geral restaura direto`() = runTest {
        assertEquals<RestoreResult>(RestoreResult.NoPurchasesToRestore, restoreBehindParentalGate(::restoreNothing))
        assertEquals(1, calls)
    }
}
