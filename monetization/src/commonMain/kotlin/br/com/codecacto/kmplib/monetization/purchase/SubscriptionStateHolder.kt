package br.com.codecacto.kmplib.monetization.purchase

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update

/**
 * O estado da assinatura de um adaptador de loja **e as regras de quando ele muda** (2.250.0) — sem
 * SDK nenhum, para ser testado. O `RevenueCatPurchaseRepository` só traduz `CustomerInfo` e chama
 * isto.
 *
 * Duas regras moram aqui:
 *
 * 1. **Transição da leitura** ([nextReadState]): leitura boa → [SubscriptionReadState.READ]; leitura
 *    que falha → [SubscriptionReadState.FAILED] só se nada foi lido ainda; falha depois de `READ`
 *    **preserva** o estado (não rebaixa o assinante).
 * 2. **Geração de identidade**: toda troca de sujeito ([identityChanged] — `logIn`/`logOut`) avança a
 *    geração, e uma leitura **iniciada antes** da troca ([beginRead]) é **descartada** ao chegar
 *    ([completeRead]). Sem isto, a leitura de boot que respondesse depois de um `logIn` publicaria o
 *    `CustomerInfo` do sujeito ANTERIOR — o premium de quem saiu na conta de quem entrou.
 * 3. **A conta da resposta** (2.403.0): toda resposta entra com a conta na loja a que pertence, no mesmo
 *    estado. A de uma conta que não é a última confirmada é recusada ([publish]).
 *
 * Tudo num único `MutableStateFlow` atualizado por `update {}`: conferir a geração e publicar é UMA
 * operação atômica, então uma troca de identidade em outra thread não entra no meio.
 */
internal class SubscriptionStateHolder(
    /**
     * Toda leitura ATIVA aplicada (abertura, releitura, compra, aviso do SDK) passa por aqui (2.403.0), com a
     * conta na loja a que pertence (2.405.0).
     */
    private val onActive: (info: SubscriptionInfo, account: String?) -> Unit = { _, _ -> },
) {

    internal data class Snapshot(
        val info: SubscriptionInfo = SubscriptionInfo(isActive = false),
        val readState: SubscriptionReadState = SubscriptionReadState.PENDING,
        val generation: Long = 0,
        /** A conta na loja a que [info] pertence; `null` = ainda não se sabe. */
        val account: String? = null,
    )

    /** Início de uma leitura: a geração e a conta que a pediu. */
    internal data class ReadToken(val generation: Long, val account: String?)

    private val snapshot = MutableStateFlow(Snapshot())

    /** O estado corrente (`isActive = false` inicial é marcador — ver [readState]). */
    val info: SubscriptionInfo get() = snapshot.value.info

    val readStateValue: SubscriptionReadState get() = snapshot.value.readState

    val subscriptionState: Flow<SubscriptionInfo> = snapshot.map { it.info }.distinctUntilChanged()

    val readState: Flow<SubscriptionReadState> = snapshot.map { it.readState }.distinctUntilChanged()

    val reading: Flow<SubscriptionReading> =
        snapshot.map { SubscriptionReading(it.info, it.readState, it.account) }

    /**
     * Publica uma resposta de compra, de restauração ou do listener do SDK.
     *
     * @param account a conta na loja a que [info] pertence.
     * @return `false` = recusada: a última conta confirmada é outra.
     */
    fun publish(info: SubscriptionInfo, account: String? = null): Boolean {
        var applied = false
        snapshot.update { current ->
            applied = account == null || current.account == null || current.account == account
            if (!applied) return@update current
            current.copy(
                info = info,
                readState = nextReadState(current.readState, succeeded = true),
                account = account ?: current.account,
            )
        }
        if (applied) notifyActive(info, account)
        return applied
    }

    /** O sujeito mudou (`logIn`/`logOut`): leituras em voo ficam velhas, e [info] é o do novo sujeito. */
    fun identityChanged(info: SubscriptionInfo, account: String? = null) {
        snapshot.update {
            it.copy(
                info = info,
                readState = nextReadState(it.readState, succeeded = true),
                generation = it.generation + 1,
                account = account,
            )
        }
        notifyActive(info, account)
    }

    /** Marca o início de uma leitura; devolva o token a [completeRead]. */
    fun beginRead(account: String? = null): ReadToken = ReadToken(snapshot.value.generation, account)

    /**
     * Conclui a leitura iniciada em [token]: [info] `null` = a leitura falhou.
     *
     * @param account a conta na loja agora; diferente da que pediu, a resposta é descartada.
     * @return `true` se a leitura foi aplicada; `false` se foi descartada por ser de antes da última
     *   troca de identidade, ou se falhou.
     */
    fun completeRead(token: ReadToken, info: SubscriptionInfo?, account: String? = token.account): Boolean {
        var applied = false
        snapshot.update { current ->
            applied = false
            when {
                current.generation != token.generation || account != token.account -> current
                info == null -> current.copy(readState = nextReadState(current.readState, succeeded = false))
                else -> {
                    applied = true
                    current.copy(
                        info = info,
                        readState = nextReadState(current.readState, succeeded = true),
                        account = account ?: current.account,
                    )
                }
            }
        }
        if (applied && info != null) notifyActive(info, account)
        return applied
    }

    private fun notifyActive(info: SubscriptionInfo, account: String?) {
        if (info.isActive) onActive(info, account)
    }
}

/**
 * Transição do sinal de leitura (regra pura): sucesso é sempre [SubscriptionReadState.READ]; falha só
 * move [SubscriptionReadState.PENDING] para [SubscriptionReadState.FAILED] — depois de lido, uma falha
 * não desfaz a leitura.
 */
internal fun nextReadState(current: SubscriptionReadState, succeeded: Boolean): SubscriptionReadState = when {
    succeeded -> SubscriptionReadState.READ
    current == SubscriptionReadState.PENDING -> SubscriptionReadState.FAILED
    else -> current
}
