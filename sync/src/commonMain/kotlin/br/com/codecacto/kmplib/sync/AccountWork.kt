package br.com.codecacto.kmplib.sync

import br.com.codecacto.kmplib.sync.rest.DomainApiClient
import br.com.codecacto.kmplib.sync.rest.RestEntityMirror
import br.com.codecacto.kmplib.sync.rest.queueLacksOwner
import br.com.codecacto.kmplib.sync.rest.writingAs

/**
 * Um trabalho preso a UMA conta, entregue por [withAccount]: o que sai pela [api] sai com a credencial dela, e o que se
 * grava pela [store] cai no espelho dela, mesmo que outra pessoa entre no meio.
 */
class AccountWork internal constructor(
    /** O dono do espelho quando o trabalho começou; vazio no app que não declara dono. Id opaco: não leve ao log. */
    val accountId: String,
    /** A API que só fala em nome desta conta (`DomainApiClient.boundTo`). */
    val api: DomainApiClient,
    /** O espelho desta conta. */
    val store: SyncStore,
    private val original: SyncStore,
) {
    /** A conta ainda é a do aparelho? Confira antes de mexer na TELA; para gravar não precisa. */
    val isStillCurrent: Boolean get() = original.stillOwnedBy(accountId)

    /** [repository] gravando e lendo só nesta conta. */
    fun <T : Any> of(repository: LocalRepository<T>): LocalRepository<T> = repository.on(store)

    /** [mirror] gravando e lendo só nesta conta. */
    fun <T : Any> of(mirror: RestEntityMirror<T>): RestEntityMirror<T> = mirror.on(store)
}

/**
 * **Baixar e gravar, ou enviar e marcar enviado, preso à conta de agora** (2.406.0):
 *
 * ```kotlin
 * store.withAccount(api) { conta ->
 *     when (val r = conta.api.getJson("/v1/leituras")) {
 *         is DomainResult.Success -> conta.of(leituras).putAll(decodificar(r.data))
 *         else -> Unit
 *     }
 * }
 * ```
 *
 * Sem isto, entre o pedido e a gravação outra pessoa pode entrar, e `leituras.putAll` gravaria nela o que é da primeira.
 * É **obrigatório** na entidade cujo `serverIdOf` é sempre nulo, em que a lib não distingue o baixado do criado aqui.
 * Use SEMPRE [AccountWork.api] e [AccountWork.of] dentro do bloco: o repositório de fora segue a conta do momento.
 *
 * - **`sessionAccount` no `DomainApiClient` é obrigatório.** Sem ele a API não sabe de quem é a credencial: depois da troca,
 *   o pedido sairia em nome de quem entrou, e com o espelho sem dono o trabalho não fica preso a conta nenhuma.
 * - Espelho sem dono espera até 5 s; espelho ainda da conta anterior, ou sessão que mudou na espera, lança
 *   [AccountChangedException] sem chamar [block].
 * - Se a conta for limpa do aparelho durante o trabalho (exclusão de conta, saída), a linha apagada não volta, nem o cursor:
 *   a gravação lança a mesma exceção. Para limpar a cópia e baixar de novo, limpe por [AccountWork.store], não pelo de fora.
 * - `putClean`, `mergeClean` e `reconcile` devolvem `false` em vez de lançar: só avance o cursor se nenhum devolveu.
 */
suspend fun <R> SyncStore.withAccount(api: DomainApiClient, block: suspend (AccountWork) -> R): R {
    val dono = ownerForWrite("withAccount", emptyList(), mayWait = false, requiresOwner = api.queueLacksOwner(""))
        ?: throw AccountChangedException()
    val espelho = if (dono.isBlank()) this else (this as? SqlDelightSyncStore)?.pinned(dono, refusesErased = true) ?: this
    return block(AccountWork(dono, api.writingAs(dono), espelho, original = this))
}
