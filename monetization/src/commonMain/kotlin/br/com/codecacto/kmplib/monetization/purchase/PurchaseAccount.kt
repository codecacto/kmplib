package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.core.util.AppLogger

/**
 * Prepara a compra e só abre a folha se a conta na loja ainda é a de quem pediu (2.405.0): o portão de pais e a
 * busca do produto levam segundos, e a cobrança iria para quem entrou no lugar.
 *
 * @param prepare o que vem antes da folha. Pode sair do chamador com `return`: a folha não abre.
 * @param open abre a folha. Recebe a conta que pediu e o que [prepare] trouxe.
 * @return [cancelled] se a conta mudou.
 */
internal inline fun <P, R> buyForSameAccount(
    account: () -> String?,
    cancelled: R,
    prepare: () -> P,
    open: (buyer: String?, ready: P) -> R,
): R {
    val buyer = account()
    val ready = prepare()
    if (account() != buyer) {
        AppLogger.w("PurchaseAccount", "Compra nao aberta: a conta na loja mudou antes da folha")
        return cancelled
    }
    return open(buyer, ready)
}
