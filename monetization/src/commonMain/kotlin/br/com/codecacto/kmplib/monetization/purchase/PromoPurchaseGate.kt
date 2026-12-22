package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.monetization.entitlement.PurchaseOutcome
import br.com.codecacto.kmplib.platform.audience.ParentalGate

/**
 * **Compra promovida da App Store** (`PurchasesDelegate.onPurchasePromoProduct`, só iOS, inclusive o
 * *purchase intent*) pelas mesmas portas da compra na tela (2.403.0): a trava contra a segunda cobrança, o
 * portão de pais no modo infantil (2.259.1) e a marca gravada antes de a folha abrir.
 *
 * Aqui não há tela para perguntar nem orientar: qualquer resposta diferente de
 * [PurchaseGuardCheck.ALLOWED] descarta a compra. Descartar = [start] não roda, que é como a RevenueCat
 * documenta "não comprar agora"; a pessoa ainda compra pelo paywall, que sabe perguntar.
 *
 * @param isSubscription item avulso e consumível ficam fora da trava, como nas outras portas; o portão vale.
 * @param activeProductId o produto da assinatura já ativa; `null` = não há.
 * @param start abre a folha e espera o resultado.
 * @return `null` = descartada, a folha não abriu.
 */
internal suspend fun guardPromoPurchase(
    guard: PurchaseGuard,
    productId: String,
    isSubscription: Boolean,
    activeProductId: suspend () -> String?,
    start: suspend () -> PurchaseOutcome,
): PurchaseOutcome? {
    if (isSubscription) {
        val check = guard.check()
        if (check != PurchaseGuardCheck.ALLOWED) return discarded(check.name)
    }
    if (!ParentalGate.awaitPass()) return discarded("portão de pais")
    if (!isSubscription) return start()
    // Conferida de novo por dentro: outra compra pode ter começado com o portão aberto.
    return guard.purchase(
        productId = productId,
        storeProductId = productId,
        activeStoreProductId = activeProductId(),
        buy = start,
    ) ?: discarded(PurchaseGuardCheck.IN_PROGRESS.name)
}

private fun discarded(why: String): PurchaseOutcome? {
    AppLogger.i("PromoPurchase", "compra promovida descartada: $why")
    return null
}
