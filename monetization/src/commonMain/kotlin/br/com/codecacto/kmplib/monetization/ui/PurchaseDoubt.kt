package br.com.codecacto.kmplib.ui.screens.paywall

import br.com.codecacto.kmplib.monetization.entitlement.EntitlementProvider
import br.com.codecacto.kmplib.monetization.purchase.PurchaseErrorCode
import br.com.codecacto.kmplib.monetization.purchase.PurchaseIdentity
import br.com.codecacto.kmplib.monetization.purchase.mayHaveCompletedAtStore

/** Compra que pode ter sido cobrada sem a assinatura aparecer ativa. */
internal data class PurchaseDoubt(val planId: String, val code: PurchaseErrorCode) {
    /** A tela orienta a não pagar de novo enquanto durar. Os demais códigos só obrigam a conferir a loja. */
    val showsGuidance: Boolean get() = code.asksToWait
}

/** A loja recebeu o pagamento, ou ainda o analisa: a orientação é esperar, não comprar de novo. */
internal val PurchaseErrorCode.asksToWait: Boolean
    get() = this == PurchaseErrorCode.PAYMENT_PENDING || this == PurchaseErrorCode.PAID_WITHOUT_ACCESS

/** Falha de compra que deixa dúvida sobre a cobrança. */
internal val PurchaseErrorCode.leavesDoubt: Boolean
    get() = asksToWait || mayHaveCompletedAtStore

/**
 * A dúvida vive no processo, fora do ViewModel, para valer também ao fechar e reabrir o paywall. É presa
 * ao provider e à conta da loja em que nasceu: trocar de conta não leva a espera para outra pessoa.
 */
internal object PurchaseDoubts {
    private var owner: EntitlementProvider? = null
    private var account: String? = null
    private var current: PurchaseDoubt? = null

    fun of(provider: EntitlementProvider, account: String?): PurchaseDoubt? =
        current.takeIf { owner === provider && sameAccount(account) }

    /** Uma dúvida que orienta a esperar não é trocada por outra que só pede conferência. */
    fun record(provider: EntitlementProvider, account: String?, doubt: PurchaseDoubt) {
        val previous = of(provider, account)
        if (previous?.showsGuidance == true && !doubt.showsGuidance) return
        owner = provider
        this.account = account
        current = doubt
    }

    fun clear(provider: EntitlementProvider) {
        if (owner !== provider) return
        owner = null
        account = null
        current = null
    }

    /** Compra feita anônima continua valendo depois do login: a loja junta as duas identidades. */
    private fun sameAccount(now: String?): Boolean {
        val then = account
        return then == now || then == null || PurchaseIdentity.isAnonymous(then)
    }
}
