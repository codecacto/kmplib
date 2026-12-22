package br.com.codecacto.kmplib.monetization.entitlement

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.monetization.MonetizationConfig
import br.com.codecacto.kmplib.monetization.MonetizationManager
import br.com.codecacto.kmplib.monetization.purchase.PurchaseConfig
import br.com.codecacto.kmplib.monetization.purchase.PurchaseErrorCode
import br.com.codecacto.kmplib.monetization.purchase.PurchaseManager
import br.com.codecacto.kmplib.monetization.purchase.PurchasePackage
import br.com.codecacto.kmplib.monetization.purchase.PurchaseResult
import br.com.codecacto.kmplib.monetization.purchase.RestoreResult
import br.com.codecacto.kmplib.monetization.purchase.StoreSubscriptionReader
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionChange
import br.com.codecacto.kmplib.monetization.purchase.SubscriptionInfo
import br.com.codecacto.kmplib.monetization.purchase.confirmSubscription
import br.com.codecacto.kmplib.monetization.purchase.hasStoreApiKey
import br.com.codecacto.kmplib.monetization.purchase.rereadSubscription
import br.com.codecacto.kmplib.monetization.purchase.withRestoreDeadline
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Fachada de **assinatura offline** — fonte do estado **premium/Free** do app (mapeia RevenueCat →
 * `isPremium`) e fachada de compra na camada **Offerings/Packages** (gold-standard RevenueCat,
 * kmplib 2.57+). Promovida por ser idêntica em ≥2 apps (ChamadaFacil + CallRecorder).
 *
 * **Enforcement local:** o app avalia o gate freemium localmente usando este `isPremium` (lido
 * **direto do RevenueCat**, validado pela loja — memória `premium-gate-revenuecat-direct`). Apps com
 * quota central combinam com o `EntitlementRepository`/admin-api; apps 100% offline usam só isto.
 *
 * **Compra por `packageId`** (nunca por ID cru de produto): o app lê o offering configurado via
 * [offerings] e compra via [purchasePackage]; os IDs divergentes por loja ficam absorvidos no
 * `Package`. O preço exibido é sempre o [PurchasePackage.priceLabel] já formatado pela loja.
 *
 * **Fail-closed:** sem credenciais RevenueCat, use o [StubEntitlementProvider] (via
 * [createEntitlementProvider] com `purchaseConfig = null`): reporta **sempre Free**, devolve offerings
 * vazio ("em breve", [OfferingsOutcome.Indisponivel]) e recusa compra/restauração — nunca abre premium
 * grátis nem fabrica preço.
 *
 * **Leitura do catálogo: use [EntitlementProvider.loadOfferings]** (2.141.0) sempre que o resultado
 * puder virar alerta. [EntitlementProvider.offerings] devolve lista, e lista vazia não diz se a loja
 * está vazia ou se a leitura falhou.
 */
interface EntitlementProvider {
    /** Estado atual: `true` = premium vigente (loja). */
    val isPremium: StateFlow<Boolean>

    /** Re-sincroniza o estado com a loja (chamar no launch/ao retomar). */
    suspend fun refresh()

    /**
     * Relê a loja **sem cache** — para depois de uma compra ou restauração duvidosa, quando a leitura
     * de [refresh] (que aceita cache) tende a devolver o estado de antes da compra. Custa uma ida à
     * rede: não use na abertura nem ao retomar o app.
     *
     * Default: [refresh], para o provider escrito à mão (dublê, recorte) seguir compilando. Provider
     * próprio que envolve outro deve delegar a este também.
     */
    suspend fun refreshFromStore() = refresh()

    /**
     * Pacotes de assinatura da camada uniforme (Offering configurado → Packages). Stub/sem
     * credenciais ⇒ lista vazia (o paywall mostra "planos em breve", sem preços fabricados).
     *
     * ⚠️ **Lista vazia aqui não tem causa.** "A loja não tem plano" e "não consegui falar com a
     * loja" chegam idênticas — então **nunca decida alerta de pagamento por este retorno**. Use
     * [loadOfferings], que devolve [OfferingsOutcome] e separa os dois casos (2.141.0). Este método
     * continua sendo o caminho certo para quem só **desenha a lista**.
     */
    suspend fun offerings(): List<PurchasePackage>

    /**
     * **Lê o catálogo dizendo o que aconteceu** — [OfferingsOutcome]: `Disponivel` · `Vazio` (a
     * loja respondeu sem pacote) · `Falha` (não deu para ler, com motivo tipado) · `Indisponivel`
     * (build sem billing). É o caminho recomendado desde a 2.141.0 para qualquer app que **alerte**
     * paywall vazio; ver a tabela de decisão em [OfferingsOutcome].
     *
     * **Implementação default (compatibilidade):** delega a [offerings] e mapeia lista vazia →
     * [OfferingsOutcome.Vazio]. Ou seja, um provider próprio do app que só implementa [offerings]
     * segue compilando e **mantém exatamente o comportamento que já tinha** — mas continua sem
     * distinguir falha de catálogo vazio. Para ganhar a distinção, sobrescreva ESTE método
     * (os dois providers da lib sobrescrevem) e faça [offerings] devolver `loadOfferings().pacotes`.
     */
    suspend fun loadOfferings(): OfferingsOutcome = OfferingsOutcome.dePacotes(offerings())

    /** Info da assinatura ativa (data de expiração/renovação) — `null`/inativa sem billing. */
    suspend fun subscriptionInfo(): SubscriptionInfo?

    /** Compra o pacote de assinatura [packageId]. Stub/sem pacote ⇒ [PurchaseOutcome.Indisponivel]. */
    suspend fun purchasePackage(packageId: String): PurchaseOutcome

    /**
     * Lê um offering ESPECÍFICO (2.231.0) — o offering "sem trial" da opção B do iOS (docs/43 §6).
     * Default: o catálogo normal ([loadOfferings]).
     */
    suspend fun loadOfferings(offeringId: String): OfferingsOutcome = loadOfferings()

    /**
     * Compra dizendo se a pessoa pode levar o período grátis (2.231.0). `withoutFreeTrial = true` =
     * trial já usado na outra ponta: no Play compra o plano base sem a fase grátis. Default: compra
     * normal ([purchasePackage]).
     */
    suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean): PurchaseOutcome =
        purchasePackage(packageId)

    /**
     * **Troca de plano de quem já assina** (2.316.0) — subir/descer de degrau ou trocar o ciclo pela
     * loja, sem criar uma segunda assinatura. Ver [SubscriptionChange] para o fluxo de cada plataforma.
     *
     * Default: [purchasePackage] — para provider de teste/recorte (ex.: o que filtra a offering por
     * degrau) seguir compilando. ⚠️ Provider próprio que fala com o Play de verdade precisa sobrescrever
     * (ou delegar a este método do provider da lib), senão a troca vira uma segunda assinatura.
     */
    suspend fun changeSubscription(packageId: String, change: SubscriptionChange): PurchaseOutcome =
        purchasePackage(packageId)

    /** Restaura compras anteriores (novo device/reinstalação). */
    suspend fun restore(): PurchaseOutcome
}

/** Resultado simplificado de compra/restauração para a camada de UI. */
sealed interface PurchaseOutcome {
    /** Premium liberado. */
    data object Ativado : PurchaseOutcome

    /** Usuário cancelou o fluxo da loja. */
    data object Cancelado : PurchaseOutcome

    /** Nada para restaurar. */
    data object NadaParaRestaurar : PurchaseOutcome

    /**
     * Falha real da compra/restauração.
     *
     * @param mensagem texto TÉCNICO do SDK (log). **Não exiba**: use `code.userMessage()`, que diz
     *   ao usuário o que fazer ("revise a forma de pagamento" ≠ "verifique sua internet").
     * @param code motivo TIPADO (2.90.0; default [PurchaseErrorCode.UNKNOWN] para não quebrar quem
     *   já construía `Falha(mensagem)`). Também decide o alerta:
     *   [br.com.codecacto.kmplib.monetization.purchase.isPaymentIncident].
     */
    data class Falha(
        val mensagem: String,
        val code: PurchaseErrorCode = PurchaseErrorCode.UNKNOWN,
    ) : PurchaseOutcome

    /** Billing indisponível (stub sem credenciais/pacote) — a UI mostra "em breve". */
    data object Indisponivel : PurchaseOutcome
}

private const val TAG = "EntitlementProvider"

/**
 * Provider real (RevenueCat via kmplib). Inicializa o [MonetizationManager] — se ainda ninguém o
 * inicializou — na camada Offerings/Packages a partir do [purchaseConfig] fornecido pelo app
 * (chaves/entitlement/offering), e reflete o estado da assinatura.
 *
 * O modo default é [MonetizationConfig.FreemiumQuota] (tier gratuito limitado + paywall, **sem
 * publicidade**), que é a postura real de quem usa esta fachada: ela nasceu para ser o gate de
 * premium de apps freemium com limite de uso (ChamadaFacil, CallRecorder, MundoBandeiras), sempre
 * pareada com `OfflineQuotaGate`. Até a 2.86.0 ela inicializava em `PremiumOnly`, que produz o mesmo
 * comportamento (`shouldShowAds = false`, assinatura ligada) mas **declara que não existe plano
 * gratuito** — mentira para todos esses apps. App realmente pay-to-use passa
 * [MonetizationConfig.PremiumOnly] explicitamente em [monetizationConfig].
 */
class RevenueCatEntitlementProvider(
    purchaseConfig: PurchaseConfig,
    monetizationConfig: MonetizationConfig = MonetizationConfig.FreemiumQuota(purchase = purchaseConfig),
) : EntitlementProvider by PurchaseManagerEntitlementProvider(),
    StoreSubscriptionReader by PurchaseManagerEntitlementProvider() {

    init {
        if (!MonetizationManager.hasPurchase) {
            MonetizationManager.initialize(monetizationConfig)
        }
    }
}

/**
 * Provider sobre o [PurchaseManager] **que o app já inicializou** (2.224.0) — o mesmo comportamento do
 * [RevenueCatEntitlementProvider], **sem inicializar nada**.
 *
 * Existe para o app que inicializa o [MonetizationManager] **ele mesmo, e com o usuário**
 * (`MonetizationManager.initialize(config, userId)` depois do login — LocAki, Super 8). Construir o
 * [RevenueCatEntitlementProvider] ali seria arriscado: se o Koin o criasse antes do login, ele
 * inicializaria a loja com um app user **anônimo**, e a compra feita nessa sessão não voltaria para a
 * conta. Com este, a ordem é do app: antes da inicialização o repositório é `null` e tudo responde
 * "sem billing" ([OfferingsOutcome.Indisponivel] / [PurchaseOutcome.Indisponivel]) — nunca premium
 * grátis, nunca preço fabricado.
 */
class PurchaseManagerEntitlementProvider : EntitlementProvider, StoreSubscriptionReader {

    /** Reflete o `isPremium` do MonetizationManager (atualizado pelo estado da assinatura). */
    override val isPremium: StateFlow<Boolean> get() = MonetizationManager.isPremium

    override suspend fun refresh() {
        try {
            PurchaseManager.repository?.syncSubscriptionState()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Falha ao sincronizar assinatura (${e::class.simpleName})")
        }
    }

    /** Com prazo: quem chama segura botões enquanto espera. */
    override suspend fun refreshFromStore() {
        readSubscriptionFromStore()
    }

    override suspend fun readSubscriptionFromStore(): SubscriptionInfo? =
        PurchaseManager.repository?.rereadSubscription()

    override suspend fun offerings(): List<PurchasePackage> = loadOfferings().pacotes

    /**
     * Até a 2.140.0 este caminho era `repo.getOfferings().getOrDefault(emptyList())`: a falha do
     * `Result` era **engolida** e chegava ao app como catálogo vazio. Agora ela chega como
     * [OfferingsOutcome.Falha], com o motivo tipado do SDK — e repositório ausente (build sem
     * billing) vira [OfferingsOutcome.Indisponivel], não "a loja não tem plano".
     */
    override suspend fun loadOfferings(): OfferingsOutcome {
        val repo = PurchaseManager.repository ?: return OfferingsOutcome.Indisponivel
        val outcome = OfferingsOutcome.deResultado(repo.getOfferings())
        if (outcome is OfferingsOutcome.Falha) {
            AppLogger.w(TAG, "Falha ao ler offerings (${outcome.code.name})")
        }
        return outcome
    }

    override suspend fun subscriptionInfo(): SubscriptionInfo? {
        val repo = PurchaseManager.repository ?: return null
        return try {
            repo.getSubscriptionInfo()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Falha ao ler a assinatura (${e::class.simpleName})")
            null
        }
    }

    override suspend fun loadOfferings(offeringId: String): OfferingsOutcome {
        val repo = PurchaseManager.repository ?: return OfferingsOutcome.Indisponivel
        val outcome = OfferingsOutcome.deResultado(repo.getOfferings(offeringId))
        if (outcome is OfferingsOutcome.Falha) {
            AppLogger.w(TAG, "Falha ao ler offering '$offeringId' (${outcome.code.name})")
        }
        return outcome
    }

    override suspend fun purchasePackage(packageId: String): PurchaseOutcome =
        purchasePackage(packageId, withoutFreeTrial = false)

    override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean): PurchaseOutcome {
        val repo = PurchaseManager.repository ?: return PurchaseOutcome.Indisponivel
        return outcomeOf(repo.purchasePackage(packageId, withoutFreeTrial))
    }

    /**
     * Compra concluída só vira [PurchaseOutcome.Ativado] com a assinatura ATIVA. O `CustomerInfo` que
     * volta com a compra pode vir sem o entitlement (backend atrasado, produto fora do entitlement):
     * nesse caso relê a loja sem cache (até 20 s) e, ainda inativa, devolve
     * [PurchaseErrorCode.PAID_WITHOUT_ACCESS]. Só assinatura passa por aqui — item avulso e consumível
     * têm o caminho deles (`purchaseItem`/`purchaseConsumableItem`), onde não há entitlement.
     */
    private suspend fun outcomeOf(result: PurchaseResult): PurchaseOutcome = when (result) {
        is PurchaseResult.Success ->
            if (result.subscriptionInfo.isActive || confirmedByReread()) {
                PurchaseOutcome.Ativado
            } else {
                AppLogger.w(TAG, "compra concluída sem assinatura ativa, mesmo relendo a loja")
                PurchaseOutcome.Falha(
                    "compra concluída sem assinatura ativa",
                    PurchaseErrorCode.PAID_WITHOUT_ACCESS,
                )
            }
        is PurchaseResult.Cancelled -> PurchaseOutcome.Cancelado
        is PurchaseResult.Error -> PurchaseOutcome.Falha(result.message, result.code)
    }

    /** O repositório que sabe ler a loja já insistiu antes de responder: não se espera duas vezes. */
    private suspend fun confirmedByReread(): Boolean {
        val repo = PurchaseManager.repository ?: return false
        return repo !is StoreSubscriptionReader && repo.confirmSubscription()?.isActive == true
    }

    override suspend fun changeSubscription(packageId: String, change: SubscriptionChange): PurchaseOutcome {
        val repo = PurchaseManager.repository ?: return PurchaseOutcome.Indisponivel
        return outcomeOf(repo.changeSubscription(packageId, change))
    }

    /**
     * Só responde [PurchaseOutcome.Ativado] com a assinatura ativa. Tem prazo (restaurar não cobra): loja
     * que não responde vira falha de rede, que não alerta ninguém.
     */
    override suspend fun restore(): PurchaseOutcome {
        val repo = PurchaseManager.repository ?: return PurchaseOutcome.Indisponivel
        val result = withRestoreDeadline { repo.restorePurchases() }
            ?: return PurchaseOutcome.Falha("restauração sem resposta da loja", PurchaseErrorCode.NETWORK_ERROR)
        return when (val r = result) {
            is RestoreResult.Success ->
                if (r.subscriptionInfo.isActive) PurchaseOutcome.Ativado else PurchaseOutcome.NadaParaRestaurar
            is RestoreResult.NoPurchasesToRestore -> PurchaseOutcome.NadaParaRestaurar
            // Desistir do fluxo da loja não é falha de restauração — vira `Cancelado`, para a UI não
            // mostrar erro e o app não alertar quem só mudou de ideia.
            is RestoreResult.Error ->
                if (r.code == PurchaseErrorCode.USER_CANCELLED) PurchaseOutcome.Cancelado
                else PurchaseOutcome.Falha(r.message, r.code)
        }
    }
}

/**
 * Provider stub (sem credenciais RevenueCat) — **fail-closed**: sempre Free; offerings vazio; compra/
 * restauração indisponíveis. Garante que o app nunca conceda premium grátis nem fabrique preço quando
 * não há billing real.
 */
class StubEntitlementProvider : EntitlementProvider {
    private val _isPremium = MutableStateFlow(false)
    override val isPremium: StateFlow<Boolean> = _isPremium.asStateFlow()

    override suspend fun refresh() {
        // Sem loja: permanece Free (fail-closed).
    }

    override suspend fun offerings(): List<PurchasePackage> = emptyList()

    /** Sem billing neste build — **nunca** [OfferingsOutcome.Vazio] (a loja não foi consultada). */
    override suspend fun loadOfferings(): OfferingsOutcome = OfferingsOutcome.Indisponivel

    override suspend fun subscriptionInfo(): SubscriptionInfo? = null

    override suspend fun purchasePackage(packageId: String): PurchaseOutcome =
        PurchaseOutcome.Indisponivel

    override suspend fun loadOfferings(offeringId: String): OfferingsOutcome = OfferingsOutcome.Indisponivel

    override suspend fun purchasePackage(packageId: String, withoutFreeTrial: Boolean): PurchaseOutcome =
        PurchaseOutcome.Indisponivel

    override suspend fun changeSubscription(packageId: String, change: SubscriptionChange): PurchaseOutcome =
        PurchaseOutcome.Indisponivel

    override suspend fun restore(): PurchaseOutcome = PurchaseOutcome.Indisponivel
}

/**
 * Seleciona o provider conforme haja loja com que falar:
 *
 * - [purchaseConfig] com chave **de verdade** nesta plataforma ([PurchaseConfig.hasStoreApiKey]) ⇒
 *   provider real ([RevenueCatEntitlementProvider]);
 * - sem chave (config `null`, em branco ou `PLACEHOLDER_*`) mas com **uma loja já instalada** no
 *   processo ([PurchaseManager.hasInstalledStore] — o dublê da `kmplib-testing` no build de QA,
 *   instalado no boot antes do Koin) ⇒ [PurchaseManagerEntitlementProvider], que fala com ela sem
 *   inicializar nada (2.288.0);
 * - nada disso ⇒ stub fail-closed ([StubEntitlementProvider]).
 *
 * Até a 2.287.0, a chave `PLACEHOLDER_*` do app recém-nascido mandava o build de QA com o dublê
 * carregado para o stub (catálogo `Indisponivel`, paywall vazio) — e uma config com chave
 * `PLACEHOLDER_*` **não nula** configurava o SDK com a chave de mentira. O App do Personal contornou
 * no projeto; a regra mora aqui agora.
 *
 * [monetizationConfig] declara a **postura** do app quando este provider for o primeiro a inicializar
 * o [MonetizationManager]; `null` (default) usa [MonetizationConfig.FreemiumQuota] — ver
 * [RevenueCatEntitlementProvider].
 */
fun createEntitlementProvider(
    purchaseConfig: PurchaseConfig?,
    monetizationConfig: MonetizationConfig? = null,
): EntitlementProvider = when {
    purchaseConfig != null && purchaseConfig.hasStoreApiKey -> RevenueCatEntitlementProvider(
        purchaseConfig = purchaseConfig,
        monetizationConfig = monetizationConfig
            ?: MonetizationConfig.FreemiumQuota(purchase = purchaseConfig),
    )
    PurchaseManager.hasInstalledStore -> PurchaseManagerEntitlementProvider()
    else -> StubEntitlementProvider()
}
