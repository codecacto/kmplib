package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.core.prefs.AppPreferences
import br.com.codecacto.kmplib.core.prefs.appPreferences
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.core.util.currentTimeMillis
import br.com.codecacto.kmplib.monetization.MonetizationManager
import br.com.codecacto.kmplib.monetization.entitlement.EntitlementProvider
import br.com.codecacto.kmplib.monetization.entitlement.PurchaseOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Compra que pode ter sido cobrada sem a assinatura aparecer ativa (2.403.0). Nenhum dado pessoal.
 *
 * @property productId o plano comprado, como a tela o conhece (`PaywallPlan.id`).
 * @property code por que há dúvida. [PurchaseErrorCode.UNKNOWN] é também o app encerrado com a folha aberta.
 * @property storeProductId o produto pedido na loja; `null` = não se sabe.
 * @property previousStoreProductId o produto que já estava ativo antes da folha; `null` = não havia
 *   assinatura. Com ele, a loja "ativa" só prova esta compra quando o produto ativo é o pedido.
 * @property takesEffectOnRenewal troca que só vale na renovação: o produto antigo segue ativo por semanas,
 *   e qualquer leitura ativa encerra a dúvida.
 * @property accountId a conta na loja que comprou (id interno, 2.405.0). Só a leitura feita por ela encerra a
 *   dúvida. `null` = não se sabe (gravada por versão anterior): vale para qualquer conta. Fica no aparelho.
 */
data class PurchaseDoubt(
    val productId: String,
    val code: PurchaseErrorCode,
    val recordedAtEpochMillis: Long,
    val storeProductId: String? = null,
    val previousStoreProductId: String? = null,
    val takesEffectOnRenewal: Boolean = false,
    val accountId: String? = null,
) {
    /** Sem a conta: este texto acaba em log. */
    override fun toString(): String = "PurchaseDoubt(productId=$productId, code=$code, at=$recordedAtEpochMillis)"

    /** A loja recebeu o pagamento ou ainda o analisa: "sem assinatura" não libera outra compra. */
    val asksToWait: Boolean get() = code.asksToWait
}

/** Pagamento em análise, ou pago sem o acesso aparecer: a orientação é esperar, não comprar de novo. */
internal val PurchaseErrorCode.asksToWait: Boolean
    get() = this == PurchaseErrorCode.PAYMENT_PENDING || this == PurchaseErrorCode.PAID_WITHOUT_ACCESS

/**
 * Onde a dúvida fica guardada no aparelho. Guarda **uma**: a da conta de agora. Só a
 * [PreferencesPurchaseDoubtMemory] guarda as de várias contas (2.405.0).
 */
interface PurchaseDoubtMemory {
    suspend fun load(): PurchaseDoubt?
    suspend fun save(doubt: PurchaseDoubt)
    suspend fun clear()
}

/** [PurchaseDoubtMemory] nas [AppPreferences], numa chave só ([PurchaseGuard.STORAGE_KEY]). */
class PreferencesPurchaseDoubtMemory(private val preferences: () -> AppPreferences) : PurchaseDoubtMemory {
    override suspend fun load(): PurchaseDoubt? = loadAll().firstOrNull()

    override suspend fun save(doubt: PurchaseDoubt) = saveAll(listOf(doubt))

    internal suspend fun loadAll(): List<PurchaseDoubt> {
        val text = preferences().getString(PurchaseGuard.STORAGE_KEY, "")
        if (text.isEmpty()) return emptyList()
        val first = json.decodeFromString(StoredDoubt.serializer(), text)
        return (listOf(first) + first.others).map { it.toDoubt() }
    }

    /** A primeira fica no lugar de sempre, onde a versão anterior da lib a lê. */
    internal suspend fun saveAll(doubts: List<PurchaseDoubt>) {
        val stored = doubts.map { it.toStored() }
        val first = stored.firstOrNull() ?: return clear()
        val text = json.encodeToString(StoredDoubt.serializer(), first.copy(others = stored.drop(1)))
        preferences().setString(PurchaseGuard.STORAGE_KEY, text)
    }

    override suspend fun clear() = preferences().remove(PurchaseGuard.STORAGE_KEY)

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
private data class StoredDoubt(
    val product: String,
    val code: String,
    val at: Long,
    val requested: String? = null,
    val previous: String? = null,
    val onRenewal: Boolean = false,
    val account: String? = null,
    /** As das outras contas. */
    val others: List<StoredDoubt> = emptyList(),
)

private fun StoredDoubt.toDoubt() = PurchaseDoubt(
    productId = product,
    // Código de uma versão mais nova da lib: ainda é dúvida, sem se saber qual.
    code = PurchaseErrorCode.entries.firstOrNull { it.name == code } ?: PurchaseErrorCode.UNKNOWN,
    recordedAtEpochMillis = at,
    storeProductId = requested,
    previousStoreProductId = previous,
    takesEffectOnRenewal = onRenewal,
    accountId = account,
)

private fun PurchaseDoubt.toStored() = StoredDoubt(
    product = productId,
    code = code.name,
    at = recordedAtEpochMillis,
    requested = storeProductId,
    previous = previousStoreProductId,
    onRenewal = takesEffectOnRenewal,
    account = accountId,
)

/**
 * O que a tela de venda mostra.
 *
 * @property doubt a compra em dúvida, inclusive a que está com a folha aberta agora.
 * @property purchasingProductId o plano com a folha da loja aberta; `null` = nenhuma.
 * @property isConfirmed a última dúvida **desta conta** terminou com a loja mostrando a assinatura.
 */
data class PurchaseGuardState(
    val doubt: PurchaseDoubt? = null,
    val purchasingProductId: String? = null,
    val isConfirmed: Boolean = false,
    /**
     * A espera não se aplica (resposta perdida) ou já venceu (72 h): a próxima compra pergunta à pessoa antes
     * ([PurchaseGuardCheck.CONFIRM_PREVIOUS]).
     */
    val asksToConfirm: Boolean = false,
) {
    /** O motivo da orientação de não pagar de novo; `null` = nada a mostrar. */
    val guidance: PurchaseErrorCode? get() = doubt?.code?.takeIf { it.asksToWait && !asksToConfirm }

    /** A orientação pronta para a tela. Mostre enquanto não for `null`; não a dispense no toque. */
    fun guidanceMessage(texts: PurchaseErrorTexts): String? = guidance?.userMessage(texts)
}

/** Resposta de [PurchaseGuard.check]. */
enum class PurchaseGuardCheck {
    /** Pode abrir a loja. */
    ALLOWED,

    /**
     * A loja mostra a assinatura ativa: a da compra anterior ou, em [PurchaseGuard.checkBeforeBuying], qualquer
     * uma. Libere o acesso em vez de vender.
     */
    ALREADY_ACTIVE,

    /** Pagamento em análise ou já feito: mostre a orientação. */
    WAIT,

    /** A loja não respondeu: não abra a compra; oriente a tentar de novo. */
    NO_ANSWER,

    /** Há uma folha de compra aberta. */
    IN_PROGRESS,

    /**
     * A loja não mostra a compra anterior, e ela pode ter sido paga: pergunte "Você concluiu o pagamento
     * anterior?". Só o "não" da pessoa libera ([PurchaseGuard.confirmUnpaid]).
     */
    CONFIRM_PREVIOUS,

    /**
     * O aparelho não deixou ler se há uma compra em dúvida, mesmo tentando de novo: não abra a compra; mostre
     * [PurchaseErrorTexts.purchaseRecordUnreadable]. A próxima conferência lê outra vez.
     */
    UNREADABLE,
}

/**
 * **Trava contra a segunda cobrança** (2.403.0), a mesma do `PaywallViewModel`, para o paywall próprio.
 *
 * ```kotlin
 * val guard = PurchaseGuard.shared
 *
 * // Ao abrir e ao voltar para a tela
 * guard.restore()
 * guard.state.collect { s -> mostrar(orientacao = s.guidanceMessage(textos), comprando = s.purchasingProductId) }
 *
 * // No toque em "Assinar"
 * when (guard.checkBeforeBuying()) {
 *     PurchaseGuardCheck.ALLOWED -> {
 *         val outcome = guard.purchase(plano.id, storeProductId = plano.produto) { provider.purchasePackage(plano.id) }
 *         // null = outra compra começou antes, ou a conta mudou; o resto, como sempre
 *     }
 *     PurchaseGuardCheck.ALREADY_ACTIVE -> liberar()
 *     PurchaseGuardCheck.WAIT, PurchaseGuardCheck.IN_PROGRESS -> Unit   // o state já mostra
 *     PurchaseGuardCheck.NO_ANSWER -> erro(textos.storeUnanswered)
 *     PurchaseGuardCheck.UNREADABLE -> erro(textos.purchaseRecordUnreadable)
 *     PurchaseGuardCheck.CONFIRM_PREVIOUS -> perguntar(vista = guard.state.value.doubt)   // PreviousPurchaseDialog
 * }
 *
 * // Na pergunta, "Não concluí o pagamento"; depois, o toque em "Assinar" de novo, desde o começo
 * guard.confirmUnpaid(vista)
 * ```
 *
 * ## Regras
 *
 * - Antes de **toda** compra a loja é relida sem cache ([checkBeforeBuying], 2.405.0): ativa, não vende; sem
 *   resposta, também não, e nada fica em dúvida.
 * - A dúvida é **da conta que comprou** (2.405.0): só a leitura feita por ela a encerra, e a compra de outra
 *   conta não a apaga. Compra feita anônima passa a ser da primeira conta que entra.
 * - A dúvida é gravada **antes** de a folha abrir. App encerrado com ela aberta = resposta perdida.
 * - Resposta perdida: a próxima compra confere a loja e, sem assinatura lá, pergunta à pessoa
 *   ([PurchaseGuardCheck.CONFIRM_PREVIOUS]).
 * - `PAYMENT_PENDING` e `PAID_WITHOUT_ACCESS`: "sem assinatura" não libera **nenhum** plano por 72 h
 *   ([PurchaseGuardCheck.WAIT]). Depois, com a loja respondendo, pergunta.
 * - O tempo nunca apaga a dúvida. Ela sai com a loja mostrando a assinatura ou com [confirmUnpaid].
 *   Restaurar sem resultado também não a apaga.
 * - Registro gravado que não dá para ler vale como `PAYMENT_PENDING` a partir de agora.
 * - Falha do aparelho ao ler (e não um registro estragado) não vira "sem dúvida": a leitura é repetida e,
 *   persistindo, a compra não abre ([PurchaseGuardCheck.UNREADABLE]). Falha ao gravar não impede a compra.
 * - Qualquer leitura da loja com a assinatura ativa encerra a dúvida, dentro ou fora do paywall. Exceção: na
 *   troca de plano, só quando o produto ativo é o pedido ([PurchaseDoubt.previousStoreProductId]).
 * - Cancelar ou ser recusado desfaz só a marca daquela tentativa.
 * - A folha aberta sobrevive à tela: fechar e reabrir não solta o botão.
 *
 * ## "Apagar meus dados"
 *
 * A dúvida não é dado da pessoa e não deve sair junto, ou ela pode pagar duas vezes. Apague chave a chave
 * sem [STORAGE_KEY], ou envolva a limpeza geral em [preserveDuring].
 */
class PurchaseGuard internal constructor(
    private val memory: PurchaseDoubtMemory,
    private val readStore: suspend () -> StoreSubscriptionAnswer,
    private val nowEpochMillis: () -> Long,
    private val account: () -> String?,
    /** Loja trocada no meio do processo (dublê de teste) = outra memória. */
    private val storeKey: () -> Any?,
    private val background: CoroutineScope,
    /** A conta da loja é a da sessão? Leitura de outra não prova nem libera nada. */
    private val accepts: (String?) -> Boolean = { true },
) {
    /**
     * Instância própria, para teste. No app use [shared]: é a que a leitura da loja encerra sozinha.
     */
    constructor(
        memory: PurchaseDoubtMemory,
        readStore: suspend () -> StoreSubscriptionAnswer = ::readCurrentStore,
        nowEpochMillis: () -> Long = { currentTimeMillis() },
    ) : this(memory, readStore, nowEpochMillis, ::currentStoreAccount, { null }, newBackgroundScope())

    private data class Held(
        val store: Any?,
        val loaded: Boolean = false,
        /** De todas as contas, sem a da folha aberta. */
        val doubts: List<PurchaseDoubt> = emptyList(),
        /** A compra com a folha da loja aberta agora. */
        val open: PurchaseDoubt? = null,
        val attempt: Long = 0,
        val confirmed: Boolean = false,
        val confirmedAccount: String? = null,
    )

    private val stored = MutableStateFlow(Held(storeKey()))
    private val disk = Mutex()

    private val _state = MutableStateFlow(PurchaseGuardState())

    /** O que a tela mostra. Chame [restore] ao abrir, para a dúvida gravada entrar. */
    val state: StateFlow<PurchaseGuardState> = _state.asStateFlow()

    private fun held(): Held = stored.value.current()

    private fun Held.current(): Held = storeKey().let { key -> if (store === key) this else Held(key) }

    /**
     * A dúvida que esta conta vê. Conta que a loja não sabe dizer vê todas: melhor perguntar do que cobrar duas
     * vezes. Entre várias, a que ainda manda esperar, e a mais nova.
     */
    private fun Held.visibleDoubt(): PurchaseDoubt? {
        val now = account()
        fun PurchaseDoubt.isVisible() = now == null || provableBy(now)
        return open?.takeIf { it.isVisible() }
            ?: doubts.filter { it.isVisible() }
                .maxWithOrNull(compareBy<PurchaseDoubt> { it.mustWait() }.thenBy { it.recordedAtEpochMillis })
    }

    /** Uma leitura feita por [owner] diz algo sobre esta compra? */
    private fun PurchaseDoubt.provableBy(owner: String?): Boolean =
        accountId == null || accountId == owner || PurchaseIdentity.isAnonymous(accountId)

    private fun mutate(change: (Held) -> Held) {
        stored.update { change(it.current()) }
        publish()
    }

    /** Refaz [state] com a loja e a conta de agora. */
    internal fun publish() = _state.update {
        val h = held()
        val doubt = h.visibleDoubt()
        PurchaseGuardState(
            doubt = doubt,
            purchasingProductId = h.open?.productId,
            isConfirmed = h.confirmed && sameAccount(h.confirmedAccount, account()),
            asksToConfirm = doubt != null && h.open == null && !doubt.mustWait(),
        )
    }

    /** Em análise ou paga sem acesso, dentro das 72 h: nem a pessoa libera. */
    private fun PurchaseDoubt.mustWait(): Boolean =
        asksToWait && nowEpochMillis() - recordedAtEpochMillis < WAIT_LIMIT_MS

    /**
     * Traz a dúvida gravada no aparelho. Barato: lê o aparelho uma vez por processo. Se a leitura falhar, a
     * próxima chamada tenta de novo.
     */
    suspend fun restore() {
        if (!held().loaded) {
            var damaged = false
            disk.withLock {
                if (held().loaded) return@withLock
                val read = readMemory() ?: return@withLock
                damaged = read.damaged
                mutate { h -> if (h.loaded) h else h.copy(loaded = true, doubts = h.doubts.ifEmpty { read.doubts }) }
            }
            // Na hora: sem gravar, cada abertura do app recomeçaria a espera.
            if (damaged) sync()
        }
        adoptAnonymous()
        publish()
    }

    /** Compra feita sem conta: a primeira que entra a recebe, e a loja a transfere para ela. */
    private suspend fun adoptAnonymous() {
        val owner = account()?.takeUnless { PurchaseIdentity.isAnonymous(it) }?.takeIf(accepts) ?: return
        var adopted = false
        mutate { h ->
            adopted = h.doubts.any { it.accountId != null && PurchaseIdentity.isAnonymous(it.accountId) }
            if (!adopted) return@mutate h
            h.copy(
                doubts = h.doubts.map {
                    if (it.accountId != null && PurchaseIdentity.isAnonymous(it.accountId)) it.copy(accountId = owner) else it
                },
            )
        }
        if (adopted) sync()
    }

    private class MemoryRead(val doubts: List<PurchaseDoubt>, val damaged: Boolean = false)

    /** `null` = o aparelho não respondeu em nenhuma tentativa: não se sabe se há dúvida. */
    private suspend fun readMemory(): MemoryRead? {
        repeat(READ_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(READ_RETRY_MS)
            try {
                return MemoryRead(memory.loadEvery())
            } catch (e: CancellationException) {
                throw e
            } catch (e: IllegalArgumentException) {
                // Havia uma compra em dúvida e não se sabe qual (a falha do JSON é deste tipo).
                AppLogger.w(TAG, "registro da compra em dúvida ilegível (${e::class.simpleName})")
                val doubt = PurchaseDoubt(UNKNOWN_PRODUCT, PurchaseErrorCode.PAYMENT_PENDING, nowEpochMillis())
                return MemoryRead(listOf(doubt), damaged = true)
            } catch (e: Exception) {
                AppLogger.w(TAG, "leitura da compra em dúvida falhou (${e::class.simpleName})")
            }
        }
        return null
    }

    /**
     * Confere a loja antes de abrir uma compra. Sem dúvida guardada, responde na hora, sem ir à loja. Não
     * libera por tempo nem por "sem assinatura": sobrando dúvida, a resposta é esperar ou perguntar.
     *
     * @param read a leitura da loja; troque só se o app não usa o `PurchaseManager`.
     */
    suspend fun check(read: suspend () -> StoreSubscriptionAnswer = readStore): PurchaseGuardCheck =
        ask(read, always = false)

    /**
     * O que chamar no toque em "Assinar" (2.405.0): como [check], mas relê a loja **mesmo sem dúvida guardada**.
     * Quem assinou em outro aparelho, ou depois de a tela abrir, recebe [PurchaseGuardCheck.ALREADY_ACTIVE] em vez
     * de pagar de novo. Loja sem resposta é [PurchaseGuardCheck.NO_ANSWER]: não venda, e nada fica em dúvida.
     *
     * Paywall com **troca de plano**: `ALREADY_ACTIVE` é o esperado para quem já assina. Compare o produto ativo
     * com o tocado e siga com [purchase], informando `activeStoreProductId`.
     */
    suspend fun checkBeforeBuying(read: suspend () -> StoreSubscriptionAnswer = readStore): PurchaseGuardCheck =
        ask(read, always = true)

    /** A leitura padrão, para quem precisa ver a resposta além do veredito. */
    internal suspend fun readStoreNow(): StoreSubscriptionAnswer = readStore()

    private suspend fun ask(read: suspend () -> StoreSubscriptionAnswer, always: Boolean): PurchaseGuardCheck {
        restore()
        val before = held()
        if (!before.loaded) return PurchaseGuardCheck.UNREADABLE
        if (before.open != null) return PurchaseGuardCheck.IN_PROGRESS
        val inDoubt = before.visibleDoubt() != null
        if (!inDoubt && !always) return PurchaseGuardCheck.ALLOWED
        if (inDoubt) rebaseFutureDoubt()
        val asking = account()
        val answer = read()
        if (!sameAccount(asking, account()) || !accepts(asking)) {
            // A resposta é de uma conta, e quem está na tela é outra.
            publish()
            return PurchaseGuardCheck.NO_ANSWER
        }
        if (answer is StoreSubscriptionAnswer.Active) {
            val proof = held().visibleDoubt()?.provenBy(answer.info)
            if (applyRead(answer.info, asking)) sync()
            if (proof == Proof.CONFIRMED) return PurchaseGuardCheck.ALREADY_ACTIVE
        }
        val now = held()
        if (now.open != null) return PurchaseGuardCheck.IN_PROGRESS
        val doubt = now.visibleDoubt()
        return when {
            answer == StoreSubscriptionAnswer.NoAnswer && (doubt != null || always) -> PurchaseGuardCheck.NO_ANSWER
            doubt != null -> if (doubt.mustWait()) PurchaseGuardCheck.WAIT else PurchaseGuardCheck.CONFIRM_PREVIOUS
            always && answer is StoreSubscriptionAnswer.Active -> PurchaseGuardCheck.ALREADY_ACTIVE
            // Confirmada por outra leitura enquanto esta estava no ar.
            inDoubt && _state.value.isConfirmed -> PurchaseGuardCheck.ALREADY_ACTIVE
            else -> PurchaseGuardCheck.ALLOWED
        }.also { publish() }
    }

    /**
     * A pessoa respondeu que **não** concluiu o pagamento anterior: apaga a dúvida. Depois, refaça a compra
     * desde o começo ([check] e [purchase]); esta chamada não abre a loja.
     *
     * @param seen a dúvida que estava em [state] quando a pergunta apareceu.
     * @return `false` = nada mudou: a dúvida já não é a que a pessoa viu, há uma folha aberta, ou o pagamento
     *   ainda está dentro da espera de 72 h.
     */
    suspend fun confirmUnpaid(seen: PurchaseDoubt): Boolean {
        restore()
        var cleared = false
        mutate { h ->
            cleared = h.open == null && h.visibleDoubt() == seen && !seen.mustWait()
            if (cleared) h.copy(doubts = h.doubts - seen, confirmed = false) else h
        }
        if (cleared) sync()
        return cleared
    }

    /**
     * Marca a compra, no aparelho inclusive, **antes** de abrir a folha. `false` = não abra: há outra em curso,
     * uma em dúvida, qualquer que seja, ou não deu para ler se há ([check] diz o que fazer). Prefira
     * [purchase], que marca, compra e encerra.
     *
     * @param activeStoreProductId o produto que já está ativo (troca de plano); `null` = não há assinatura.
     * @param takesEffectOnRenewal a troca só vale na renovação.
     */
    suspend fun begin(
        productId: String,
        storeProductId: String? = null,
        activeStoreProductId: String? = null,
        takesEffectOnRenewal: Boolean = false,
    ): Boolean {
        restore()
        val mark = PurchaseDoubt(
            productId = productId,
            code = PurchaseErrorCode.UNKNOWN,
            recordedAtEpochMillis = nowEpochMillis(),
            storeProductId = storeProductId,
            previousStoreProductId = activeStoreProductId,
            takesEffectOnRenewal = takesEffectOnRenewal,
            accountId = account(),
        )
        var started = false
        mutate { h ->
            started = h.loaded && h.open == null && h.visibleDoubt() == null
            if (!started) h else h.copy(open = mark, attempt = h.attempt + 1, confirmed = false)
        }
        if (started) sync()
        return started
    }

    /** Encerra a compra aberta por [begin] com a resposta da loja. */
    suspend fun finish(outcome: PurchaseOutcome) = end(outcome, held().attempt)

    /**
     * Marca, compra e encerra. A compra **não** é cancelada com a tela: fechada no meio, o resultado ainda é
     * aplicado aqui, e a tela reaberta o vê em [state].
     *
     * @return `null` = a folha não abriu (ver [begin]), ou a conta na loja mudou antes de ela abrir.
     */
    suspend fun purchase(
        productId: String,
        storeProductId: String? = null,
        activeStoreProductId: String? = null,
        takesEffectOnRenewal: Boolean = false,
        buy: suspend () -> PurchaseOutcome,
    ): PurchaseOutcome? {
        if (!begin(productId, storeProductId, activeStoreProductId, takesEffectOnRenewal)) return null
        val marked = held()
        val attempt = marked.attempt
        if (!sameAccount(marked.open?.accountId, account())) {
            // A cobrança iria para quem acabou de entrar.
            withContext(NonCancellable) { end(PurchaseOutcome.Cancelado, attempt) }
            return null
        }
        val context = currentCoroutineContext()
        if (context[Job]?.isActive == false) {
            // A tela fechou antes de a folha abrir: nada foi comprado.
            withContext(NonCancellable) { end(PurchaseOutcome.Cancelado, attempt) }
            context.ensureActive()
        }
        val call = CoroutineScope(context.minusKey(Job) + SupervisorJob()).async {
            try {
                buy().also { end(it, attempt) }
            } finally {
                // Exceção: a trava solta e a marca fica, como resposta perdida.
                mutate { h -> if (h.attempt == attempt) h.copy(open = null, doubts = h.doubts + listOfNotNull(h.open)) else h }
            }
        }
        return call.await()
    }

    /**
     * Informa uma leitura da loja. A da RevenueCat já chega aqui sozinha em [shared] (abertura, releitura e
     * aviso do SDK).
     */
    fun onSubscriptionRead(info: SubscriptionInfo) = onSubscriptionRead(info, account())

    /** @param owner a conta na loja que fez a leitura. */
    internal fun onSubscriptionRead(info: SubscriptionInfo, owner: String?) {
        if (!info.isActive || !accepts(owner)) return
        if (held().loaded) {
            if (applyRead(info, owner)) background.launch { sync() }
        } else {
            background.launch {
                restore()
                if (applyRead(info, owner)) sync()
            }
        }
    }

    /**
     * Roda [wipe] (ex.: `AppPreferences.clear()`) e regrava a dúvida depois. Se não deu para ler o registro
     * antes de ele ser apagado, fica uma dúvida sem plano: a próxima compra pergunta pela anterior.
     */
    suspend fun <T> preserveDuring(wipe: suspend () -> T): T {
        restore()
        return try {
            wipe().also { markErasedUnread() }
        } finally {
            sync()
        }
    }

    private fun markErasedUnread() = mutate { h ->
        if (h.loaded) {
            h
        } else {
            val unknown = PurchaseDoubt(UNKNOWN_PRODUCT, PurchaseErrorCode.UNKNOWN, nowEpochMillis())
            h.copy(loaded = true, doubts = h.doubts.ifEmpty { listOf(unknown) })
        }
    }

    private suspend fun end(outcome: PurchaseOutcome, attempt: Long) {
        var ended = false
        mutate { h ->
            val open = h.open
            ended = open != null && h.attempt == attempt
            if (!ended || open == null) return@mutate h
            val code = (outcome as? PurchaseOutcome.Falha)?.code
            val closed = h.copy(open = null, confirmed = false)
            when {
                outcome == PurchaseOutcome.Ativado -> closed.copy(confirmed = true, confirmedAccount = open.accountId)
                code != null && code.asksToWait ->
                    closed.copy(doubts = h.doubts + open.copy(code = code, recordedAtEpochMillis = nowEpochMillis()))
                code != null && code.mayHaveCompletedAtStore -> closed.copy(doubts = h.doubts + open.copy(code = code))
                // Cancelou ou foi recusada: só a marca desta tentativa sai.
                else -> closed
            }
        }
        if (ended) sync()
    }

    private enum class Proof { CONFIRMED, DISMISSED, NONE }

    /** O que uma leitura ATIVA diz sobre esta dúvida. */
    private fun PurchaseDoubt.provenBy(info: SubscriptionInfo): Proof {
        val before = previousStoreProductId ?: return Proof.CONFIRMED
        if (takesEffectOnRenewal) return Proof.DISMISSED
        val active = info.productId?.let(::normalizeStoreProductId)?.takeIf { it.isNotEmpty() } ?: return Proof.NONE
        if (active.equals(normalizeStoreProductId(before), ignoreCase = true)) return Proof.NONE
        val requested = storeProductId ?: productId
        return if (active.equals(normalizeStoreProductId(requested), ignoreCase = true)) Proof.CONFIRMED else Proof.NONE
    }

    /** @return `true` = alguma dúvida de [owner] acabou. */
    private fun applyRead(info: SubscriptionInfo, owner: String?): Boolean {
        var ended = false
        mutate { h ->
            fun PurchaseDoubt.proof() = if (provableBy(owner)) provenBy(info) else Proof.NONE
            // Troca para a renovação com a folha aberta: "ativa" é o plano de hoje, e a marca fica.
            val openEnded = h.open?.proof() == Proof.CONFIRMED
            val gone = h.doubts.filter { it.proof() != Proof.NONE }
            ended = openEnded || gone.isNotEmpty()
            if (!ended) return@mutate h
            val confirmed = openEnded || gone.any { it.proof() == Proof.CONFIRMED }
            h.copy(
                open = if (openEnded) null else h.open,
                doubts = h.doubts - gone.toSet(),
                confirmed = h.confirmed || confirmed,
                confirmedAccount = if (confirmed) owner else h.confirmedAccount,
            )
        }
        return ended
    }

    /** Relógio do aparelho atrasado depois da compra: a espera recomeça agora, em vez de nunca vencer. */
    private suspend fun rebaseFutureDoubt() {
        val now = nowEpochMillis()
        var moved = false
        mutate { h ->
            moved = h.doubts.any { it.recordedAtEpochMillis > now }
            if (!moved) return@mutate h
            h.copy(doubts = h.doubts.map { if (it.recordedAtEpochMillis > now) it.copy(recordedAtEpochMillis = now) else it })
        }
        if (moved) sync()
    }

    /** Grava o estado corrente, seja qual for; por isso gravações fora de ordem não deixam sobra. */
    private suspend fun sync() = withContext(NonCancellable) {
        disk.withLock {
            val h = held()
            // Primeiro a que esta conta vê: é a única que uma memória de uma dúvida só guarda.
            val first = h.visibleDoubt()
            val all = (listOfNotNull(first, h.open) + h.doubts).distinct()
            if (h.loaded) writing { memory.saveEvery(all) }
        }
        Unit
    }

    /** Falha ao gravar não impede a compra: a trava segue valendo neste processo. */
    private suspend fun writing(block: suspend () -> Unit) = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "gravação da compra em dúvida falhou (${e::class.simpleName})")
    }

    companion object {
        private const val TAG = "PurchaseGuard"

        /** Havia um registro, e não deu para ler de qual plano. */
        private const val UNKNOWN_PRODUCT = "desconhecido"

        private const val READ_ATTEMPTS = 3
        private const val READ_RETRY_MS = 200L

        /** Depois deste prazo, a loja respondendo sem a compra leva à pergunta, e a pessoa pode liberar outra. */
        const val WAIT_LIMIT_MS: Long = 72L * 60 * 60 * 1000

        /** A única chave gravada nas `AppPreferences`. Preserve-a em "apagar meus dados". */
        const val STORAGE_KEY: String = "kmplib.purchase_doubt"

        /** A trava do app, uma por processo. Sem a loja real (dublê, build de QA) nada vai ao aparelho. */
        val shared: PurchaseGuard by lazy {
            PurchaseGuard(
                memory = RealStoreOnly(PreferencesPurchaseDoubtMemory { appPreferences() }),
                readStore = ::readCurrentStore,
                nowEpochMillis = { currentTimeMillis() },
                account = ::currentStoreAccount,
                storeKey = { PurchaseManager.repository },
                background = newBackgroundScope(),
                accepts = { MonetizationManager.storeIdentity.expected.value.accepts(it) },
            )
        }

        private var doubleOwner: EntitlementProvider? = null
        private var doubleGuard: PurchaseGuard? = null

        /** Provider sem repositório (dublê): a trava vive com ele, só em memória. */
        internal fun forDouble(provider: EntitlementProvider): PurchaseGuard {
            doubleGuard?.let { if (doubleOwner === provider) return it }
            return PurchaseGuard(memory = ProcessOnly).also {
                doubleOwner = provider
                doubleGuard = it
            }
        }
    }
}

private suspend fun PurchaseDoubtMemory.loadEvery(): List<PurchaseDoubt> = when (this) {
    is RealStoreOnly -> target.loadEvery()
    is PreferencesPurchaseDoubtMemory -> loadAll()
    else -> listOfNotNull(load())
}

private suspend fun PurchaseDoubtMemory.saveEvery(doubts: List<PurchaseDoubt>): Unit = when (this) {
    is RealStoreOnly -> target.saveEvery(doubts)
    is PreferencesPurchaseDoubtMemory -> saveAll(doubts)
    else -> doubts.firstOrNull()?.let { save(it) } ?: clear()
}

private object ProcessOnly : PurchaseDoubtMemory {
    override suspend fun load(): PurchaseDoubt? = null
    override suspend fun save(doubt: PurchaseDoubt) = Unit
    override suspend fun clear() = Unit
}

private class RealStoreOnly(private val real: PurchaseDoubtMemory) : PurchaseDoubtMemory {
    val target: PurchaseDoubtMemory
        get() = if (PurchaseManager.repository is RevenueCatPurchaseRepository) real else ProcessOnly

    override suspend fun load() = target.load()
    override suspend fun save(doubt: PurchaseDoubt) = target.save(doubt)
    override suspend fun clear() = target.clear()
}

private suspend fun readCurrentStore(): StoreSubscriptionAnswer =
    PurchaseManager.repository?.checkSubscriptionAtStore() ?: StoreSubscriptionAnswer.NoAnswer

/** Sem saber uma das duas, não se afirma que mudou. */
private fun sameAccount(a: String?, b: String?): Boolean = a == null || b == null || a == b

private fun currentStoreAccount(): String? = PurchaseManager.repository?.currentAppUserId()

private fun newBackgroundScope() = CoroutineScope(SupervisorJob() + Dispatchers.Default)
