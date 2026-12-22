package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.core.util.AppLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Leitura da assinatura **direto na loja, sem cache, dizendo se a loja respondeu** (2.403.0).
 *
 * `PurchaseRepository.refreshSubscriptionState()` preserva o último estado quando a leitura falha, e
 * quem chama não distingue "a loja disse que não há assinatura" de "a loja não respondeu". Antes de
 * abrir uma segunda compra essa diferença decide: sem resposta, não se cobra de novo.
 *
 * Interface à parte, e não método novo do repositório/provider, porque um dublê que delega
 * (`PurchaseRepository by outro`) levaria a versão do delegado e pularia o que ele sobrescreve.
 */
interface StoreSubscriptionReader {
    /** A assinatura lida agora na loja; `null` = a loja não respondeu. */
    suspend fun readSubscriptionFromStore(): SubscriptionInfo?
}

/** Prazos das conversas com a loja que seguram os botões. A folha de compra não tem prazo. */
internal object StoreDeadlines {
    const val READ_MS = 15_000L

    /** Maior que o da leitura: na restauração a loja pode pedir a senha, e a pessoa precisa digitar. */
    const val RESTORE_MS = 60_000L
}

/**
 * Relê a assinatura sem cache, com prazo. `null` = a loja não respondeu (prazo, falha ou exceção).
 * O cancelamento de quem chamou é relançado.
 */
internal suspend fun PurchaseRepository.rereadSubscription(): SubscriptionInfo? {
    val repo = this
    return withTimeoutOrNull(StoreDeadlines.READ_MS) {
        try {
            if (repo is StoreSubscriptionReader) {
                repo.readSubscriptionFromStore()
            } else {
                repo.refreshSubscriptionState()
                repo.getSubscriptionInfo()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("StoreSubscriptionReader", "releitura da assinatura falhou (${e::class.simpleName})")
            null
        }
    }
}

/**
 * Compra que a loja concluiu com a assinatura ainda INATIVA na resposta: relê ([reread], sem cache e com
 * prazo) e devolve o mesmo `Success` com o que a loja diz agora. Continua `Success` mesmo inativa: a loja
 * concluiu a compra, e quem libera acesso confere `subscriptionInfo.isActive`.
 */
internal suspend fun PurchaseResult.withStoreConfirmation(reread: suspend () -> SubscriptionInfo?): PurchaseResult {
    if (this !is PurchaseResult.Success || subscriptionInfo.isActive) return this
    return PurchaseResult.Success(reread() ?: subscriptionInfo)
}
