package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.core.prefs.InMemoryAppPreferences
import br.com.codecacto.kmplib.monetization.entitlement.PurchaseOutcome
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A trava contra a segunda cobrança, usada como um paywall próprio usa: só pela API pública. */
@OptIn(ExperimentalCoroutinesApi::class)
class PurchaseGuardTest {

    private val prefs = InMemoryAppPreferences()
    private val memory = PreferencesPurchaseDoubtMemory { prefs }
    private var now = 1_800_000_000_000L
    private var answer: StoreSubscriptionAnswer = StoreSubscriptionAnswer.Inactive
    private var reads = 0
    private val hour = 3_600_000L

    private val active = SubscriptionInfo(isActive = true, productId = "premium_mensal_teste")
    private val annual = SubscriptionInfo(isActive = true, productId = "premium_anual_teste:anual")

    /** Cada chamada = o app aberto de novo: só o que está no aparelho sobrevive. */
    private fun open() = PurchaseGuard(memory, { reads++; answer }, { now })

    private fun guardWith(background: CoroutineScope, account: () -> String? = { null }) =
        PurchaseGuard(memory, { answer }, { now }, account, { null }, background)

    private fun lost(code: PurchaseErrorCode) = PurchaseOutcome.Falha("sdk", code)

    private suspend fun saved() = memory.load()

    @Test
    fun `sem duvida compra direto sem ir a loja`() = runTest {
        assertEquals(PurchaseGuardCheck.ALLOWED, open().check())
        assertEquals(0, reads)
    }

    @Test
    fun `a duvida e gravada antes de a folha abrir e a compra ativada a apaga`() = runTest {
        val guard = open()
        val result = guard.purchase("m") {
            assertEquals(PurchaseErrorCode.UNKNOWN, saved()?.code)
            assertEquals("m", guard.state.value.purchasingProductId)
            PurchaseOutcome.Ativado
        }
        assertEquals<PurchaseOutcome?>(PurchaseOutcome.Ativado, result)
        assertNull(saved())
        assertNull(guard.state.value.purchasingProductId)
        assertTrue(guard.state.value.isConfirmed)
    }

    @Test
    fun `app encerrado com a folha aberta conta como resposta perdida`() = runTest {
        assertTrue(open().begin("m"))
        val reopened = open()
        reopened.restore()
        assertEquals(PurchaseErrorCode.UNKNOWN, reopened.state.value.doubt?.code)
        assertNull(reopened.state.value.guidance)
        assertNull(reopened.state.value.purchasingProductId)

        answer = StoreSubscriptionAnswer.NoAnswer
        assertEquals(PurchaseGuardCheck.NO_ANSWER, reopened.check())
        answer = StoreSubscriptionAnswer.Active(active)
        assertEquals(PurchaseGuardCheck.ALREADY_ACTIVE, reopened.check())
        assertNull(saved())
    }

    @Test
    fun `resposta perdida com a loja inativa pergunta e so o nao da pessoa libera`() = runTest {
        for (code in listOf(PurchaseErrorCode.NETWORK_ERROR, PurchaseErrorCode.STORE_ERROR, PurchaseErrorCode.UNKNOWN)) {
            val guard = open()
            guard.purchase("m") { lost(code) }
            assertEquals(code, saved()?.code)
            assertEquals(PurchaseGuardCheck.CONFIRM_PREVIOUS, guard.check(), "code=$code")
            assertTrue(guard.state.value.asksToConfirm)
            assertNull(guard.purchase("anual") { error("não devia abrir") }, "code=$code")
            assertEquals(code, saved()?.code, "perguntar não apaga")

            assertTrue(guard.confirmUnpaid(assertNotNull(guard.state.value.doubt)))
            assertNull(saved())
            assertEquals(PurchaseGuardCheck.ALLOWED, guard.check(), "code=$code")
        }
    }

    @Test
    fun `a resposta so vale para a duvida vista`() = runTest {
        val guard = open()
        guard.purchase("m") { lost(PurchaseErrorCode.NETWORK_ERROR) }
        val seen = assertNotNull(guard.state.value.doubt)

        // Durante a pergunta, a dúvida saiu e entrou outra, de pagamento em análise.
        assertTrue(guard.confirmUnpaid(seen))
        guard.purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        assertFalse(guard.confirmUnpaid(seen))
        assertEquals(PurchaseErrorCode.PAYMENT_PENDING, saved()?.code)
        assertEquals(PurchaseGuardCheck.WAIT, guard.check())
    }

    @Test
    fun `com a folha anterior sem resposta ninguem libera`() = runTest {
        val guard = open()
        val sheet = CompletableDeferred<PurchaseOutcome>()
        launch { guard.purchase("m") { sheet.await() } }
        runCurrent()
        assertFalse(guard.state.value.asksToConfirm)
        assertFalse(guard.confirmUnpaid(assertNotNull(guard.state.value.doubt)))
        assertEquals(PurchaseGuardCheck.IN_PROGRESS, guard.check())
        assertNotNull(saved())
        sheet.complete(PurchaseOutcome.Ativado)
    }

    @Test
    fun `pendente e pago sem acesso nao liberam nenhum plano nem com o app reaberto`() = runTest {
        for (code in listOf(PurchaseErrorCode.PAYMENT_PENDING, PurchaseErrorCode.PAID_WITHOUT_ACCESS)) {
            open().purchase("m") { lost(code) }
            val reopened = open()
            assertEquals(PurchaseGuardCheck.WAIT, reopened.check(), "code=$code")
            assertEquals(code, reopened.state.value.guidance)
            assertNotNull(reopened.state.value.guidanceMessage(PurchaseErrorTexts()))
            var opened = false
            assertNull(reopened.purchase("anual") { opened = true; PurchaseOutcome.Ativado }, "code=$code")
            assertFalse(opened)
            memory.clear()
        }
    }

    @Test
    fun `com 71 h espera com 72 h pergunta e sem resposta da loja nao`() = runTest {
        open().purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        now += 71 * hour
        open().let { guard ->
            assertEquals(PurchaseGuardCheck.WAIT, guard.check())
            assertFalse(guard.confirmUnpaid(assertNotNull(guard.state.value.doubt)), "dentro da espera nem a pessoa libera")
        }
        now += 1 * hour
        answer = StoreSubscriptionAnswer.NoAnswer
        assertEquals(PurchaseGuardCheck.NO_ANSWER, open().check())
        answer = StoreSubscriptionAnswer.Inactive
        val guard = open()
        assertEquals(PurchaseGuardCheck.CONFIRM_PREVIOUS, guard.check())
        assertNull(guard.state.value.guidance)
        assertEquals(PurchaseErrorCode.PAYMENT_PENDING, saved()?.code, "o tempo não apaga")
        assertTrue(guard.confirmUnpaid(assertNotNull(guard.state.value.doubt)))
        assertNull(saved())
    }

    @Test
    fun `momento no futuro conta como agora`() = runTest {
        open().purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        now -= 1000 * hour
        assertEquals(PurchaseGuardCheck.WAIT, open().check())
        assertEquals(now, saved()?.recordedAtEpochMillis)
        now += 72 * hour
        assertEquals(PurchaseGuardCheck.CONFIRM_PREVIOUS, open().check())
    }

    @Test
    fun `cancelar ou ser recusado apaga so a marca da propria tentativa`() = runTest {
        for (outcome in listOf(
            PurchaseOutcome.Cancelado,
            PurchaseOutcome.Indisponivel,
            lost(PurchaseErrorCode.PAYMENT_DECLINED),
        )) {
            open().purchase("m") { outcome }
            assertNull(saved(), "$outcome")
        }
    }

    @Test
    fun `qualquer leitura ativa apaga a duvida inclusive antes de a tela abrir`() = runTest {
        open().purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        val guard = guardWith(backgroundScope)
        guard.onSubscriptionRead(SubscriptionInfo(isActive = false))
        runCurrent()
        assertNotNull(saved())
        guard.onSubscriptionRead(active)
        runCurrent()
        assertNull(saved())
        assertTrue(guard.state.value.isConfirmed)
    }

    // ------------------------------------------------------------ troca de plano

    private suspend fun TestScope.lostChange(onRenewal: Boolean = false): PurchaseGuard {
        val guard = guardWith(backgroundScope)
        guard.purchase("anual", "premium_anual_teste", "premium_mensal_teste", onRenewal) {
            lost(PurchaseErrorCode.PAYMENT_PENDING)
        }
        return guard
    }

    @Test
    fun `na troca a assinatura antiga ativa nao prova a compra nova`() = runTest {
        val guard = lostChange()
        guard.onSubscriptionRead(active)
        assertEquals(PurchaseErrorCode.PAYMENT_PENDING, guard.state.value.guidance)
        answer = StoreSubscriptionAnswer.Active(active)
        assertEquals(PurchaseGuardCheck.WAIT, guard.check())
        now += 72 * hour
        assertEquals(PurchaseGuardCheck.CONFIRM_PREVIOUS, guard.check())
    }

    @Test
    fun `na troca o produto pedido ativo encerra a duvida`() = runTest {
        val guard = lostChange()
        answer = StoreSubscriptionAnswer.Active(annual)
        assertEquals(PurchaseGuardCheck.ALREADY_ACTIVE, guard.check())
        assertNull(guard.state.value.doubt)
    }

    @Test
    fun `troca que so vale na renovacao nao fica presa com o produto antigo ativo`() = runTest {
        val guard = lostChange(onRenewal = true)
        answer = StoreSubscriptionAnswer.Active(active)
        assertEquals(PurchaseGuardCheck.ALLOWED, guard.check())
        assertNull(guard.state.value.doubt)
        assertFalse(guard.state.value.isConfirmed, "a troca não vira \"ativado\"")
    }

    // ------------------------------------------------------------ tela, conta e limpeza

    @Test
    fun `a trava e o resultado sobrevivem a tela destruida`() = runTest {
        val guard = open()
        val sheet = CompletableDeferred<PurchaseOutcome>()
        val screen = launch { guard.purchase("m") { sheet.await() } }
        runCurrent()
        screen.cancel()
        runCurrent()
        assertEquals("m", guard.state.value.purchasingProductId)
        assertEquals(PurchaseGuardCheck.IN_PROGRESS, guard.check())
        assertNull(guard.purchase("anual") { error("não devia abrir") })

        sheet.complete(lost(PurchaseErrorCode.PAYMENT_PENDING))
        runCurrent()
        assertNull(guard.state.value.purchasingProductId)
        assertEquals(PurchaseErrorCode.PAYMENT_PENDING, guard.state.value.guidance)
    }

    @Test
    fun `excecao na compra solta a trava e deixa resposta perdida`() = runTest {
        val guard = open()
        val failure = runCatching { guard.purchase("m") { throw IllegalStateException("sdk") } }
        assertTrue(failure.isFailure)
        assertNull(guard.state.value.purchasingProductId)
        assertEquals(PurchaseErrorCode.UNKNOWN, saved()?.code)
    }

    @Test
    fun `duvida de uma conta nao aparece em outra e a compra anonima segue depois do login`() = runTest {
        var account: String? = "conta-a"
        val guard = guardWith(backgroundScope) { account }
        guard.purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        account = "conta-b"
        guard.restore()
        assertNull(guard.state.value.doubt)
        assertEquals(PurchaseGuardCheck.ALLOWED, guard.check())
        // Quem entrou desistiu: a dúvida da primeira conta não se perde.
        guard.purchase("anual") { PurchaseOutcome.Cancelado }
        account = "conta-a"
        guard.restore()
        assertEquals("m", guard.state.value.doubt?.productId)

        memory.clear()
        account = PurchaseIdentity.ANONYMOUS_ID_PREFIX + "x"
        val anonymous = guardWith(backgroundScope) { account }
        anonymous.purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        account = "conta-a"
        anonymous.restore()
        assertNotNull(anonymous.state.value.guidance)
    }

    // ------------------------------------------------------------ duas contas no mesmo aparelho (2.405.0)

    private var logged: String? = "conta-a"

    /** O app aberto de novo com [logged]: só o que está no aparelho sobrevive. */
    private fun TestScope.reopen() = guardWith(backgroundScope) { logged }

    @Test
    fun `compra ativada de uma conta nao apaga a duvida da outra nem com o app reaberto`() = runTest {
        val guard = reopen()
        guard.purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        logged = "conta-b"
        assertEquals<PurchaseOutcome?>(PurchaseOutcome.Ativado, guard.purchase("anual") { PurchaseOutcome.Ativado })
        assertTrue(guard.state.value.isConfirmed)

        logged = "conta-a"
        assertEquals(PurchaseGuardCheck.WAIT, guard.check())
        assertEquals(PurchaseGuardCheck.WAIT, reopen().check(), "app reaberto")
        assertFalse(guard.state.value.isConfirmed, "a compra confirmada é da outra conta")
    }

    @Test
    fun `cada conta guarda a propria duvida e as duas voltam com o app reaberto`() = runTest {
        reopen().purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        logged = "conta-b"
        reopen().purchase("anual") { lost(PurchaseErrorCode.NETWORK_ERROR) }
        for ((conta, plano) in listOf("conta-a" to "m", "conta-b" to "anual")) {
            logged = conta
            val guard = reopen()
            guard.restore()
            assertEquals(plano, guard.state.value.doubt?.productId, conta)
        }
        assertEquals(PurchaseGuardCheck.CONFIRM_PREVIOUS, reopen().check())
    }

    @Test
    fun `assinatura da conta que entrou nao confirma a compra em duvida de quem saiu`() = runTest {
        reopen().purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        logged = "conta-b"
        answer = StoreSubscriptionAnswer.Active(active)
        val guard = reopen()
        guard.restore()
        guard.onSubscriptionRead(active)
        runCurrent()
        assertEquals(PurchaseGuardCheck.ALLOWED, guard.check(), "a dúvida não é desta conta")
        assertFalse(guard.state.value.isConfirmed)

        logged = "conta-a"
        answer = StoreSubscriptionAnswer.Inactive
        assertEquals(PurchaseGuardCheck.WAIT, reopen().check())
        answer = StoreSubscriptionAnswer.Active(active)
        assertEquals(PurchaseGuardCheck.ALREADY_ACTIVE, reopen().check())
        assertNull(saved())
    }

    @Test
    fun `conta trocada enquanto a loja responde nao confirma nem apaga`() = runTest {
        val guard = reopen()
        guard.purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        val result = guard.check {
            logged = "conta-b"
            StoreSubscriptionAnswer.Active(active)
        }
        assertEquals(PurchaseGuardCheck.NO_ANSWER, result)
        logged = "conta-a"
        assertEquals(PurchaseGuardCheck.WAIT, guard.check())
        assertNotNull(saved())
    }

    @Test
    fun `conta trocada antes de a folha abrir nao vende`() = runTest {
        val trocaAoGravar = object : PurchaseDoubtMemory {
            override suspend fun load(): PurchaseDoubt? = null
            override suspend fun save(doubt: PurchaseDoubt) { logged = "conta-b" }
            override suspend fun clear() = Unit
        }
        val guard = PurchaseGuard(trocaAoGravar, { answer }, { now }, { logged }, { null }, backgroundScope)
        assertNull(guard.purchase("m") { error("a cobrança iria para a conta errada") })
        logged = "conta-a"
        assertEquals(PurchaseGuardCheck.ALLOWED, guard.check(), "nada foi à loja")
    }

    @Test
    fun `compra feita sem conta passa a ser da primeira que entra`() = runTest {
        logged = PurchaseIdentity.ANONYMOUS_ID_PREFIX + "x"
        reopen().purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        logged = "conta-a"
        reopen().restore()
        logged = "conta-b"
        val outra = reopen()
        outra.restore()
        assertNull(outra.state.value.doubt)
        outra.onSubscriptionRead(active)
        runCurrent()
        logged = "conta-a"
        assertEquals(PurchaseGuardCheck.WAIT, reopen().check())
    }

    @Test
    fun `duvida gravada por versao anterior sem conta continua valendo`() = runTest {
        val antigo = """{"product":"m","code":"PAYMENT_PENDING","at":$now}"""
        prefs.setString(PurchaseGuard.STORAGE_KEY, antigo)
        val guard = reopen()
        assertEquals(PurchaseGuardCheck.WAIT, guard.check())
        guard.onSubscriptionRead(active)
        runCurrent()
        assertNull(saved())
        assertEquals(PurchaseGuardCheck.ALLOWED, guard.check())
    }

    @Test
    fun `plano antigo ativo com a folha da troca aberta nao apaga a marca`() = runTest {
        val guard = reopen()
        val sheet = CompletableDeferred<PurchaseOutcome>()
        launch { guard.purchase("anual", "premium_anual_teste", "premium_mensal_teste", true) { sheet.await() } }
        runCurrent()
        guard.onSubscriptionRead(active)
        runCurrent()
        assertEquals("anual", saved()?.productId, "fechado agora, o app tem de lembrar")
        sheet.complete(lost(PurchaseErrorCode.NETWORK_ERROR))
        runCurrent()
        assertNotNull(guard.state.value.doubt)
    }

    @Test
    fun `apagar os dados do app nao apaga a duvida`() = runTest {
        val guard = open()
        guard.purchase("m") { lost(PurchaseErrorCode.PAYMENT_PENDING) }
        prefs.setString("outra", "x")
        guard.preserveDuring { prefs.clear() }
        assertFalse(prefs.has("outra"))
        assertEquals(PurchaseErrorCode.PAYMENT_PENDING, saved()?.code)
    }

    @Test
    fun `registro ilegivel conta como pagamento em analise a partir de agora`() = runTest {
        prefs.setString(PurchaseGuard.STORAGE_KEY, "{lixo")
        val opened = now
        val guard = open()
        guard.restore()
        assertEquals(PurchaseErrorCode.PAYMENT_PENDING, saved()?.code, "gravado na hora")
        assertEquals(opened, saved()?.recordedAtEpochMillis)
        assertEquals(PurchaseGuardCheck.WAIT, guard.check())
        assertNull(guard.purchase("m") { error("não devia abrir") })

        // Reabrir não recomeça a espera, e a assinatura ativa encerra a dúvida.
        now += 72 * hour
        assertEquals(PurchaseGuardCheck.CONFIRM_PREVIOUS, open().check())
        answer = StoreSubscriptionAnswer.Active(active)
        assertEquals(PurchaseGuardCheck.ALREADY_ACTIVE, open().check())
        assertNull(saved())
    }

    /** Aparelho que falha as [failures] primeiras leituras. */
    private class FailingDisk(private val real: PurchaseDoubtMemory, var failures: Int) : PurchaseDoubtMemory by real {
        var loads = 0
        override suspend fun load(): PurchaseDoubt? {
            loads++
            if (failures-- > 0) throw IllegalStateException("E/S")
            return real.load()
        }
    }

    @Test
    fun `falha passageira de leitura e refeita e a duvida gravada aparece`() = runTest {
        memory.save(PurchaseDoubt("m", PurchaseErrorCode.PAYMENT_PENDING, now))
        val disk = FailingDisk(memory, failures = 2)
        val guard = PurchaseGuard(disk, { answer }, { now })
        assertEquals(PurchaseGuardCheck.WAIT, guard.check())
        assertEquals(3, disk.loads)
    }

    @Test
    fun `leitura que segue falhando nao libera a compra e a proxima conferencia le de novo`() = runTest {
        memory.save(PurchaseDoubt("m", PurchaseErrorCode.PAYMENT_PENDING, now))
        val disk = FailingDisk(memory, failures = 6)
        val guard = PurchaseGuard(disk, { answer }, { now })
        assertEquals(PurchaseGuardCheck.UNREADABLE, guard.check())
        assertNull(guard.purchase("anual") { error("não devia abrir") })
        assertEquals("m", saved()?.productId, "a dúvida gravada não é sobrescrita")

        assertEquals(PurchaseGuardCheck.WAIT, guard.check())
        assertEquals("m", guard.state.value.doubt?.productId)
    }

    @Test
    fun `registro apagado sem ter sido lido vira pergunta e nao compra livre`() = runTest {
        memory.save(PurchaseDoubt("m", PurchaseErrorCode.PAYMENT_PENDING, now))
        val guard = PurchaseGuard(FailingDisk(memory, failures = 3), { answer }, { now })
        guard.preserveDuring { memory.clear() }
        assertNotNull(saved())
        assertEquals(PurchaseGuardCheck.CONFIRM_PREVIOUS, guard.check())
        assertTrue(guard.confirmUnpaid(assertNotNull(guard.state.value.doubt)))
        assertEquals(PurchaseGuardCheck.ALLOWED, guard.check())
    }

    @Test
    fun `falha ao gravar nao impede a compra`() = runTest {
        val guard = PurchaseGuard(
            object : PurchaseDoubtMemory {
                override suspend fun load(): PurchaseDoubt? = null
                override suspend fun save(doubt: PurchaseDoubt) = throw IllegalStateException("E/S")
                override suspend fun clear() = Unit
            },
            { answer },
            { now },
        )
        assertEquals(PurchaseGuardCheck.ALLOWED, guard.check())
        assertEquals<PurchaseOutcome?>(PurchaseOutcome.Ativado, guard.purchase("m") { PurchaseOutcome.Ativado })
    }
}
