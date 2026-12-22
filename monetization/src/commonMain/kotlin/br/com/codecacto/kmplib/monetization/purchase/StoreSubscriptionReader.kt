package br.com.codecacto.kmplib.monetization.purchase

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.platform.audience.ParentalGate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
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

/** O que a loja disse agora sobre a assinatura (2.403.0). */
sealed interface StoreSubscriptionAnswer {
    data class Active(val info: SubscriptionInfo) : StoreSubscriptionAnswer

    /** A loja respondeu: não há assinatura ativa. */
    data object Inactive : StoreSubscriptionAnswer

    /** Falha, demora ou repositório que não sabe dizer. Não é prova de que não há assinatura. */
    data object NoAnswer : StoreSubscriptionAnswer
}

/** Por que a leitura da loja não respondeu (2.405.0). */
enum class StoreReadFailure {
    /** O aparelho está sem conexão. */
    NO_NETWORK,

    /** A loja, ou a RevenueCat, respondeu com erro: é incidente, não a rede da pessoa. */
    STORE_UNAVAILABLE,

    /** Passou do prazo. Não se sabe se foi a rede ou a loja. */
    TIMEOUT,

    /** A loja respondeu, mas a conta mudou no meio: a resposta é de outra pessoa. */
    ACCOUNT_CHANGED,
}

/**
 * A resposta da loja com o motivo quando ela não veio (2.405.0).
 *
 * @property failure só com [StoreSubscriptionAnswer.NoAnswer]; `null` nele = o repositório não sabe dizer.
 */
data class StoreSubscriptionRead(
    val answer: StoreSubscriptionAnswer,
    val failure: StoreReadFailure? = null,
)

/** [StoreSubscriptionReader] que também diz por que a loja não respondeu (2.405.0). */
interface DiagnosedStoreSubscriptionReader : StoreSubscriptionReader {
    suspend fun readSubscriptionWithReason(): StoreSubscriptionRead

    override suspend fun readSubscriptionFromStore(): SubscriptionInfo? =
        when (val answer = readSubscriptionWithReason().answer) {
            is StoreSubscriptionAnswer.Active -> answer.info
            StoreSubscriptionAnswer.Inactive -> SubscriptionInfo(isActive = false)
            StoreSubscriptionAnswer.NoAnswer -> null
        }
}

/**
 * Classifica uma leitura da RevenueCat.
 *
 * @param info o que veio; `null` = falhou com [error].
 * @param applied `false` = a conta mudou enquanto a resposta vinha.
 */
internal fun storeReadOf(info: SubscriptionInfo?, error: PurchaseErrorCode?, applied: Boolean): StoreSubscriptionRead = when {
    info == null -> StoreSubscriptionRead(
        StoreSubscriptionAnswer.NoAnswer,
        if (error == PurchaseErrorCode.NETWORK_ERROR) StoreReadFailure.NO_NETWORK else StoreReadFailure.STORE_UNAVAILABLE,
    )
    !applied -> StoreSubscriptionRead(StoreSubscriptionAnswer.NoAnswer, StoreReadFailure.ACCOUNT_CHANGED)
    info.isActive -> StoreSubscriptionRead(StoreSubscriptionAnswer.Active(info))
    else -> StoreSubscriptionRead(StoreSubscriptionAnswer.Inactive)
}

/**
 * Pergunta à loja, sem cache e com prazo de 15 s, separando "não há assinatura" de "não consegui ler"
 * (2.403.0), para quem usa o repositório direto. Repositório sem [StoreSubscriptionReader] nunca responde
 * [StoreSubscriptionAnswer.Inactive]: ele não tem como garantir.
 */
suspend fun PurchaseRepository.checkSubscriptionAtStore(): StoreSubscriptionAnswer = readSubscriptionAtStore().answer

/** Como [checkSubscriptionAtStore], dizendo por que a loja não respondeu (2.405.0). */
suspend fun PurchaseRepository.readSubscriptionAtStore(): StoreSubscriptionRead {
    val repo = this
    return withTimeoutOrNull(StoreDeadlines.READ_MS) {
        try {
            if (repo is DiagnosedStoreSubscriptionReader) {
                repo.readSubscriptionWithReason()
            } else {
                val info = repo.readUncached()
                StoreSubscriptionRead(
                    when {
                        info == null -> StoreSubscriptionAnswer.NoAnswer
                        info.isActive -> StoreSubscriptionAnswer.Active(info)
                        repo is StoreSubscriptionReader -> StoreSubscriptionAnswer.Inactive
                        else -> StoreSubscriptionAnswer.NoAnswer
                    },
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("StoreSubscriptionReader", "releitura da assinatura falhou (${e::class.simpleName})")
            StoreSubscriptionRead(StoreSubscriptionAnswer.NoAnswer)
        }
    } ?: StoreSubscriptionRead(StoreSubscriptionAnswer.NoAnswer, StoreReadFailure.TIMEOUT)
}

private suspend fun PurchaseRepository.readUncached(): SubscriptionInfo? =
    if (this is StoreSubscriptionReader) {
        readSubscriptionFromStore()
    } else {
        refreshSubscriptionState()
        getSubscriptionInfo()
    }

/** Prazos das conversas com a loja que seguram os botões. A folha de compra não tem prazo. */
internal object StoreDeadlines {
    const val READ_MS = 15_000L

    /** Confirmação de uma compra, somadas todas as tentativas. */
    const val CONFIRM_MS = 20_000L

    /** Uma tentativa dentro da confirmação: a que trava dá lugar à seguinte. */
    const val ATTEMPT_MS = 8_000L

    const val RETRY_GAP_MS = 2_000L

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
            repo.readUncached()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w("StoreSubscriptionReader", "releitura da assinatura falhou (${e::class.simpleName})")
            null
        }
    }
}

/**
 * Repete [read] até [isFinal], dentro de [StoreDeadlines.CONFIRM_MS] no total. `null` de [read] = sem
 * resposta. Devolve a última resposta recebida.
 */
internal suspend fun <T : Any> retryAtStore(isFinal: (T) -> Boolean, read: suspend () -> T?): T? {
    var last: T? = null
    withTimeoutOrNull(StoreDeadlines.CONFIRM_MS) {
        while (true) {
            val answer = withTimeoutOrNull(StoreDeadlines.ATTEMPT_MS) { read() }
            if (answer != null) {
                last = answer
                if (isFinal(answer)) break
            }
            delay(StoreDeadlines.RETRY_GAP_MS)
        }
    }
    return last
}

/** A assinatura depois de uma compra que a loja concluiu: insiste até ela aparecer ativa, ou até o prazo. */
internal suspend fun PurchaseRepository.confirmSubscription(): SubscriptionInfo? =
    retryAtStore(isFinal = { it.isActive }) { rereadSubscription() }

/**
 * Compra que a loja concluiu com a assinatura ainda INATIVA na resposta: relê ([reread], sem cache e com
 * prazo) e devolve o mesmo `Success` com o que a loja diz agora. Continua `Success` mesmo inativa: a loja
 * concluiu a compra, e quem libera acesso confere `subscriptionInfo.isActive`.
 */
internal suspend fun PurchaseResult.withStoreConfirmation(reread: suspend () -> SubscriptionInfo?): PurchaseResult {
    if (this !is PurchaseResult.Success || subscriptionInfo.isActive) return this
    return PurchaseResult.Success(reread() ?: subscriptionInfo)
}

/**
 * O item a comprar, do cache ou relido com prazo ANTES de a folha abrir: loja muda não pode segurar os
 * botões. Falha com [PurchaseErrorCode.NETWORK_ERROR] no prazo e [PurchaseErrorCode.PRODUCT_NOT_FOUND] se a
 * loja respondeu sem o item.
 */
internal suspend fun <T : Any> cachedOrReloaded(id: String, cached: () -> T?, reload: suspend () -> Unit): Result<T> {
    cached()?.let { return Result.success(it) }
    withTimeoutOrNull(StoreDeadlines.READ_MS) { reload(); true }
        ?: return Result.failure(PurchaseException(PurchaseErrorCode.NETWORK_ERROR, "loja sem resposta ao recarregar $id"))
    return cached()?.let { Result.success(it) }
        ?: Result.failure(PurchaseException(PurchaseErrorCode.PRODUCT_NOT_FOUND, "Pacote nao encontrado: $id"))
}

internal fun Throwable.toPurchaseError(): PurchaseResult.Error = PurchaseResult.Error(
    message = message.orEmpty(),
    code = (this as? PurchaseException)?.code ?: PurchaseErrorCode.UNKNOWN,
)

/**
 * [restore] com 60 s de prazo, contados com o portão de pais FECHADO: o tempo do adulto não conta, e o prazo
 * recomeça depois da resposta dele. `null` = a loja não respondeu.
 */
internal suspend fun <T : Any> withRestoreDeadline(restore: suspend () -> T): T? {
    if (!ParentalGate.isRequired) return withTimeoutOrNull(StoreDeadlines.RESTORE_MS) { restore() }
    return coroutineScope {
        val work = async { restore() }
        val deadline = async {
            do {
                ParentalGate.pending.first { it == null }
                val gateOpened = withTimeoutOrNull(StoreDeadlines.RESTORE_MS) { ParentalGate.pending.first { it != null } }
            } while (gateOpened != null)
        }
        val result = select<T?> {
            work.onAwait { it }
            deadline.onAwait { null }
        }
        work.cancel()
        deadline.cancel()
        result
    }
}

/**
 * App infantil: restaurar também abre a loja (e pode pedir a senha), então passa pelo portão de pais como a
 * compra. Recusa = desistência ([PurchaseErrorCode.USER_CANCELLED]), que não mostra erro nem alerta. Quem
 * acabou de passar pelo portão (tela que já o exige) não responde de novo.
 */
internal suspend fun restoreBehindParentalGate(restore: suspend () -> RestoreResult): RestoreResult {
    if (!ParentalGate.awaitPassOrRecent()) {
        return RestoreResult.Error("portao de pais nao passou", PurchaseErrorCode.USER_CANCELLED)
    }
    return withTimeoutOrNull(StoreDeadlines.RESTORE_MS) { restore() }
        ?: RestoreResult.Error("restauracao sem resposta da loja", PurchaseErrorCode.NETWORK_ERROR)
}
