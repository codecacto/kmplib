package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.monetization.entitlement.PurchaseOutcome
import br.com.codecacto.kmplib.platform.audience.ParentalGate

/**
 * **Compra promovida da App Store** (`PurchasesDelegate.onPurchasePromoProduct`, só iOS, inclusive o
 * *purchase intent*) pelas mesmas portas da compra na tela (2.403.0): a trava contra a segunda cobrança, o
 * portão de pais no modo infantil (2.259.1) e a marca gravada antes de a folha abrir.
 *
 * A loja é relida sem cache depois do portão (2.405.0). Sem resposta, com o mesmo produto já ativo, com a
 * assinatura na loja da outra plataforma ou sem se saber qual produto está ativo, a compra é descartada.
 *
 * Aqui não há tela para perguntar nem orientar: qualquer resposta diferente de
 * [PurchaseGuardCheck.ALLOWED] descarta a compra. Descartar = [start] não roda, que é como a RevenueCat
 * documenta "não comprar agora"; a pessoa ainda compra pelo paywall, que sabe perguntar.
 *
 * @param isSubscription item avulso e consumível ficam fora da trava, como nas outras portas; o portão vale.
 * @param start abre a folha e espera o resultado.
 * @return `null` = descartada, a folha não abriu.
 */
internal suspend fun guardPromoPurchase(
    guard: PurchaseGuard,
    productId: String,
    isSubscription: Boolean,
    start: suspend () -> PurchaseOutcome,
): PurchaseOutcome? {
    if (isSubscription) {
        val check = guard.check()
        if (check != PurchaseGuardCheck.ALLOWED) return discarded(check.name)
    }
    if (!ParentalGate.awaitPass()) return discarded("portão de pais")
    if (!isSubscription) return start()
    var read: StoreSubscriptionAnswer = StoreSubscriptionAnswer.NoAnswer
    val check = guard.checkBeforeBuying { guard.readStoreNow().also { read = it } }
    val active = (read as? StoreSubscriptionAnswer.Active)?.info
    val isChange = check == PurchaseGuardCheck.ALREADY_ACTIVE && active?.canChangeHereTo(productId) == true
    if (check != PurchaseGuardCheck.ALLOWED && !isChange) return discarded(check.name)
    // Conferida de novo por dentro: outra compra pode ter começado nesse meio tempo.
    return guard.purchase(
        productId = productId,
        storeProductId = productId,
        activeStoreProductId = active?.productId,
        buy = start,
    ) ?: discarded(PurchaseGuardCheck.IN_PROGRESS.name)
}

/** Assinatura desta loja, em outro produto: a compra é a troca de plano, e não uma segunda assinatura. */
private fun SubscriptionInfo.canChangeHereTo(target: String): Boolean {
    val current = productId?.let(::normalizeStoreProductId)?.takeIf { it.isNotEmpty() } ?: return false
    if (store != null && store != platformPurchaseStore()) return false
    return !current.equals(normalizeStoreProductId(target), ignoreCase = true)
}

private fun discarded(why: String): PurchaseOutcome? {
    AppLogger.i("PromoPurchase", "compra promovida descartada: $why")
    return null
}
