package br.com.codecacto.kmplib.account

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.sync.rest.DomainApiClient
import br.com.codecacto.kmplib.sync.rest.DomainResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

// A renovação da assinatura na exclusão da conta: contrato da backlib-billing (`RenewalStop`), o mesmo da weblib.

/** [NONE] = não há renovação no cartão. [UNKNOWN] = não deu para saber, e nunca se lê como "não há". */
enum class AccountRenewalSituation { NONE, RENEWING, STOPPING, STOPPED, UNKNOWN }

/**
 * Uma assinatura da conta com exclusão pedida (ou a pedir).
 *
 * @property id qual é, para o servidor conferir no cancelamento. Interno, não se mostra. `null` = o servidor não disse.
 * @property store feita na loja do aparelho: só quem assinou cancela, lá. `null` = não deu para saber.
 * @property accessUntil até quando vai o período pago (ISO-8601).
 * @property stopsWithAccount excluir a conta para a renovação no cartão. `false` = outra pessoa ainda responde por ela.
 */
data class AccountRenewal(
    val id: String?,
    val situation: AccountRenewalSituation,
    val store: Boolean?,
    val accessUntil: String? = null,
    val stopsWithAccount: Boolean? = null,
)

/** Lê `{"assinaturas":[…]}`. `null` = corpo que não é o do contrato ("não deu para saber"). Puro. */
internal fun parseAccountRenewals(body: String): List<AccountRenewal>? {
    val raiz = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject ?: return null
    val lista = raiz["assinaturas"] as? JsonArray ?: return null
    return lista.map { item ->
        val o = item as? JsonObject
        AccountRenewal(
            id = o.texto("id"),
            situation = when (o.texto("situacao")) {
                "sem_renovacao" -> AccountRenewalSituation.NONE
                "renovando" -> AccountRenewalSituation.RENEWING
                "parando" -> AccountRenewalSituation.STOPPING
                "parada" -> AccountRenewalSituation.STOPPED
                else -> AccountRenewalSituation.UNKNOWN
            },
            store = o.logico("naLoja"),
            accessUntil = o.texto("acessoAte"),
            stopsWithAccount = o.logico("paraComAExclusao"),
        )
    }
}

private fun JsonObject?.texto(campo: String): String? =
    (this?.get(campo) as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

private fun JsonObject?.logico(campo: String): Boolean? =
    (this?.get(campo) as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull

/**
 * O que a tela oferece de uma assinatura. [CANCEL] = o botão; [KEPT] = outra pessoa responde por ela, e ela continua;
 * [UNAVAILABLE] = renova (ou não deu para saber), mas cancelar daqui poderia atingir outra; [NONE] = nada a dizer.
 */
internal enum class AccountRenewalKind { CANCEL, KEPT, UNAVAILABLE, STOPPING, STOPPED, STORE, NONE }

/**
 * O que oferecer em cada uma, na ordem recebida. Com mais de uma, só se cancela a que tem `id` próprio: sem ele, o
 * servidor cancelaria a da sessão, que pode ser outra. Puro.
 */
internal fun accountRenewalKindsOf(renewals: List<AccountRenewal>): List<AccountRenewalKind> = renewals.map { r ->
    when {
        r.store == true -> AccountRenewalKind.STORE
        r.situation == AccountRenewalSituation.STOPPING -> AccountRenewalKind.STOPPING
        r.situation == AccountRenewalSituation.STOPPED -> AccountRenewalKind.STOPPED
        r.situation == AccountRenewalSituation.NONE -> AccountRenewalKind.NONE
        r.stopsWithAccount == false -> AccountRenewalKind.KEPT
        r.stopsWithAccount == true && (renewals.size == 1 || r.temIdProprio(renewals)) -> AccountRenewalKind.CANCEL
        else -> AccountRenewalKind.UNAVAILABLE
    }
}

private fun AccountRenewal.temIdProprio(todas: List<AccountRenewal>) = id != null && todas.count { it.id == id } == 1

/** O `id`, quando é só dela; senão, a posição. */
internal fun accountRenewalKeyOf(renewals: List<AccountRenewal>, index: Int): String =
    renewals[index].let { if (it.temIdProprio(renewals)) it.id.orEmpty() else "#$index" }

/** Falha do cancelamento da renovação. [httpCode] `-1` = sem conexão; [serverCode] = o código de negócio. */
class AccountRenewalException(val httpCode: Int, val serverCode: String? = null) :
    Exception("Falha na renovação da assinatura (HTTP $httpCode)") {

    /** Outro dono fica com a assinatura da empresa: ela não se cancela por aqui. */
    val isKeptByOther: Boolean get() = serverCode == KEPT_BY_OTHER_OWNER

    /** Sem resposta que decida (caiu a conexão, erro do servidor, corpo ilegível): o servidor pode ter cancelado. */
    internal val isInconclusive: Boolean get() = httpCode == -1 || httpCode == 200 || httpCode == 408 || httpCode >= 500

    companion object {
        const val KEPT_BY_OTHER_OWNER: String = "SUBSCRIPTION_KEPT_BY_OTHER_OWNER"
    }
}

/** De onde o aviso da renovação lê e como cancela. Nenhuma lança: tudo volta em [Result]. */
interface AccountRenewalRepository {
    /** As assinaturas da conta. Falha = não deu para saber. Lista vazia = nada a mostrar. */
    suspend fun renewals(): Result<List<AccountRenewal>>

    /** Cancela a renovação no cartão **desta** assinatura. `false` = não havia o que cancelar. */
    suspend fun cancel(renewal: AccountRenewal): Result<Boolean>
}

/**
 * [AccountRenewalRepository] sobre o [DomainApiClient]: `GET {me}/renewal` e `POST /v1/subscription/cancel` com
 * `{"assinatura": id}`.
 *
 * Servidor **sem a rota** (404, 405 ou 501) = lista vazia: a tela fica como era. Antes de ligar, o backend libera as duas
 * rotas para a conta na carência (`extraAllowedPaths`).
 *
 * ```kotlin
 * single<AccountRenewalRepository> { RestAccountRenewalRepository(get(), "/meu-app/v1/me/data/renewal", "/meu-app/v1/subscription/cancel") }
 * ```
 */
class RestAccountRenewalRepository(
    private val api: DomainApiClient,
    private val statusPath: String = "${AccountDeletionPaths.DEFAULT_ME}/renewal",
    private val cancelPath: String = "/v1/subscription/cancel",
) : AccountRenewalRepository {

    override suspend fun renewals(): Result<List<AccountRenewal>> = when (val r = api.getJson(statusPath)) {
        is DomainResult.Success -> parseAccountRenewals(r.data)?.let { Result.success(it) } ?: falha("consulta", 200, null)
        is DomainResult.Error -> if (r.code in SEM_ROTA) Result.success(emptyList()) else falha("consulta", r.code, r.serverCode)
        is DomainResult.Quota -> falha("consulta", 402, null)
    }

    override suspend fun cancel(renewal: AccountRenewal): Result<Boolean> {
        // Sem `id` só se chega aqui quando há uma única: o servidor cancela a da sessão.
        val corpo = JsonObject(renewal.id?.let { mapOf("assinatura" to JsonPrimitive(it)) } ?: emptyMap()).toString()
        return when (val r = api.postJson(cancelPath, corpo)) {
            is DomainResult.Success ->
                (runCatching { Json.parseToJsonElement(r.data) }.getOrNull() as? JsonObject).logico("canceled")
                    ?.let { Result.success(it) } ?: falha("cancelamento", 200, null)
            is DomainResult.Error -> falha("cancelamento", r.code, r.serverCode)
            is DomainResult.Quota -> falha("cancelamento", 402, null)
        }
    }

    private fun <T> falha(etapa: String, code: Int, serverCode: String?): Result<T> {
        // Só status e código de negócio no log, como na exclusão.
        AppLogger.w("AccountRenewal", "Falha na $etapa da renovação: HTTP $code ${serverCode.orEmpty()}")
        return Result.failure(AccountRenewalException(code, serverCode))
    }

    private companion object {
        val SEM_ROTA = setOf(404, 405, 501)
    }
}

/**
 * Por que o cancelamento não aconteceu. [UNCONFIRMED] = a resposta não chegou, e a nova consulta não disse que parou: não
 * se afirma nem que cancelou nem que falhou.
 */
enum class AccountRenewalCancelError { KEPT_BY_OTHER, FAILED, UNCONFIRMED }

/**
 * Estado do aviso da renovação.
 *
 * @property renewals o que o servidor disse por último; `null` = ainda não se leu nada.
 * @property isUnread a última consulta falhou. Enquanto for assim, nenhum botão de cancelar.
 * @property isReading consulta pedida pela pessoa em curso.
 * @property confirmingKey a assinatura com a pergunta aberta.
 * @property isCanceling cancelamento em curso.
 * @property outcomes o que o servidor respondeu ao cancelar (`true` = cancelou), por assinatura, até consultar de novo.
 * @property failure o cancelamento que falhou, e por quê.
 */
data class AccountRenewalState(
    val renewals: List<AccountRenewal>? = null,
    val isUnread: Boolean = false,
    val isReading: Boolean = false,
    val confirmingKey: String? = null,
    val isCanceling: Boolean = false,
    val outcomes: Map<String, Boolean> = emptyMap(),
    val failure: Pair<String, AccountRenewalCancelError>? = null,
)

/**
 * Lê as assinaturas, pergunta antes de cancelar, cancela **uma** e lê de novo: quem diz como ficou é o servidor, nunca a
 * tela. Um pedido por vez. Use no escopo que vive com a tela (o do ViewModel, ou [rememberAccountRenewalController]).
 */
class AccountRenewalController(
    private val repository: AccountRenewalRepository,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(AccountRenewalState())
    val state: StateFlow<AccountRenewalState> = _state.asStateFlow()

    private var job: Job? = null

    /** A primeira consulta. Já consultou (ou está consultando): não repete. */
    fun load() {
        val s = _state.value
        if (job?.isActive == true || s.renewals != null || s.isUnread) return
        job = scope.launch { read() }
    }

    /** "Tentar de novo". */
    fun retry() {
        if (job?.isActive == true) return
        _state.update { it.copy(isReading = true) }
        job = scope.launch {
            read()
            _state.update { it.copy(isReading = false, outcomes = emptyMap(), failure = null, confirmingKey = null) }
        }
    }

    /** Abre a pergunta da assinatura [key]. */
    fun askCancel(key: String) {
        if (job?.isActive == true || cancelable(key) == null) return
        _state.update { it.copy(confirmingKey = key, failure = null) }
    }

    /** Fecha a pergunta sem cancelar nada. */
    fun dismissCancel() {
        if (_state.value.isCanceling) return
        _state.update { it.copy(confirmingKey = null, failure = null) }
    }

    /** Cancela a assinatura da pergunta aberta. */
    fun confirmCancel() {
        val key = _state.value.confirmingKey ?: return
        if (job?.isActive == true) return
        val renewal = cancelable(key) ?: return
        _state.update { it.copy(isCanceling = true, failure = null) }
        job = scope.launch {
            val r = protegido { repository.cancel(renewal) }
            r.onSuccess { cancelou ->
                _state.update { it.copy(outcomes = it.outcomes + (key to cancelou), confirmingKey = null) }
                read(canceled = renewal)
            }.onFailure { e ->
                val falha = e as? AccountRenewalException
                if (falha == null || falha.isInconclusive) {
                    conferir(key, renewal)
                    return@onFailure
                }
                val motivo = if (falha?.isKeptByOther == true) AccountRenewalCancelError.KEPT_BY_OTHER else AccountRenewalCancelError.FAILED
                _state.update { it.copy(failure = key to motivo) }
                if (falha?.httpCode == 404 || falha?.httpCode == 409) {
                    _state.update { it.copy(confirmingKey = null) }
                    read()
                }
            }
            _state.update { it.copy(isCanceling = false) }
        }
    }

    /** Esquece tudo (trocou a conta, fechou a tela). O que estava em curso não escreve mais nada aqui. */
    fun reset() {
        job?.cancel()
        job = null
        _state.value = AccountRenewalState()
    }

    private fun cancelable(key: String): AccountRenewal? {
        val s = _state.value
        val lista = s.renewals ?: return null
        val i = lista.indices.firstOrNull { accountRenewalKeyOf(lista, it) == key } ?: return null
        return lista[i].takeIf { !s.isUnread && key !in s.outcomes && accountRenewalKindsOf(lista)[i] == AccountRenewalKind.CANCEL }
    }

    /** O pedido saiu e a resposta não veio: quem diz como ficou é o servidor. Não disse que parou: [AccountRenewalCancelError.UNCONFIRMED]. */
    private suspend fun conferir(key: String, renewal: AccountRenewal) {
        read(canceled = renewal)
        _state.update { s ->
            val lista = s.renewals.orEmpty()
            val i = lista.indexOfFirst { it.id == renewal.id }
            val situacao = lista.getOrNull(i)?.situation
            when {
                s.isUnread || situacao == AccountRenewalSituation.RENEWING || situacao == AccountRenewalSituation.UNKNOWN ->
                    s.copy(failure = key to AccountRenewalCancelError.UNCONFIRMED)
                // Saiu da resposta: não há mais renovação no cartão. Parando ou parada: a própria linha diz.
                situacao == AccountRenewalSituation.NONE ->
                    s.copy(confirmingKey = null, outcomes = s.outcomes + (accountRenewalKeyOf(lista, i) to false))
                else -> s.copy(confirmingKey = null)
            }
        }
    }

    private suspend fun read(canceled: AccountRenewal? = null) {
        val lista = protegido { repository.renewals() }.getOrNull()
        if (lista == null) {
            _state.update { it.copy(isUnread = true) }
            return
        }
        // A que acabou de ser cancelada pode sair da resposta: a linha dela fica, para dizer o que aconteceu.
        val sumiu = canceled?.takeIf { c -> lista.none { it.id == c.id } }?.copy(situation = AccountRenewalSituation.NONE, store = false)
        _state.update { it.copy(renewals = if (sumiu == null) lista else lista + sumiu, isUnread = false) }
    }

    /** Repositório do app que lance vira falha; e, depois de um [reset], a resposta atrasada não passa daqui. */
    private suspend fun <T> protegido(bloco: suspend () -> Result<T>): Result<T> {
        val r = try {
            bloco()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
        currentCoroutineContext().ensureActive()
        return r
    }
}

// ------------------------------------------------------------------------------------ o que a tela mostra

/** A frase de situação de uma linha. */
internal enum class AccountRenewalStatusLine { STOPPING, STOPPED, NOTHING_TO_CANCEL, NOT_CONFIRMED, STOPS_WITH_REQUEST, UNREAD }

/** Uma linha do aviso, já decidida. [number] = a posição (a partir de 1), para "Assinatura 2". */
internal data class AccountRenewalRow(
    val key: String,
    val number: Int,
    val renewal: AccountRenewal,
    val status: AccountRenewalStatusLine? = null,
    val offersCancel: Boolean = false,
    val kept: Boolean = false,
    val unavailable: Boolean = false,
    val store: Boolean = false,
    val storeMaybe: Boolean = false,
    val error: AccountRenewalCancelError? = null,
) {
    /** "Tentar de novo" (consultar): a situação não ficou clara. */
    val offersRetry: Boolean
        get() = status == AccountRenewalStatusLine.NOT_CONFIRMED || status == AccountRenewalStatusLine.UNREAD ||
            error == AccountRenewalCancelError.UNCONFIRMED

    val isEmpty: Boolean
        get() = status == null && !offersCancel && !kept && !unavailable && !store && !storeMaybe && error == null
}

/**
 * As linhas do aviso. [beforeRequest] = no diálogo "Excluir sua conta?": ali não há botão de cancelar, porque o próprio
 * pedido para a renovação no cartão; a da loja é a que precisa ser dita antes. Só se afirma que renova, que para com o
 * pedido ou que continua com outra pessoa quando o servidor disse `renovando`; desconhecida = "não foi possível consultar". Puro.
 */
internal fun accountRenewalRowsOf(state: AccountRenewalState, beforeRequest: Boolean = false): List<AccountRenewalRow> {
    val lista = state.renewals.orEmpty()
    val lido = !state.isUnread
    return accountRenewalKindsOf(lista).mapIndexed { i, kind ->
        val r = lista[i]
        val key = accountRenewalKeyOf(lista, i)
        val ligada = kind == AccountRenewalKind.CANCEL || kind == AccountRenewalKind.UNAVAILABLE || kind == AccountRenewalKind.KEPT
        val renovando = ligada && r.situation == AccountRenewalSituation.RENEWING
        val desfecho = state.outcomes[key]
        AccountRenewalRow(
            key = key,
            number = i + 1,
            renewal = r,
            status = when {
                desfecho != null && lido && renovando -> AccountRenewalStatusLine.NOT_CONFIRMED
                desfecho == true -> AccountRenewalStatusLine.STOPPED
                kind == AccountRenewalKind.STOPPING -> AccountRenewalStatusLine.STOPPING
                kind == AccountRenewalKind.STOPPED -> AccountRenewalStatusLine.STOPPED
                desfecho == false -> AccountRenewalStatusLine.NOTHING_TO_CANCEL
                beforeRequest && lido && renovando && r.stopsWithAccount == true -> AccountRenewalStatusLine.STOPS_WITH_REQUEST
                lido && ligada && !renovando -> AccountRenewalStatusLine.UNREAD
                else -> null
            },
            offersCancel = !beforeRequest && kind == AccountRenewalKind.CANCEL && desfecho == null && lido,
            kept = kind == AccountRenewalKind.KEPT && renovando && desfecho == null && lido,
            unavailable = !beforeRequest && kind == AccountRenewalKind.UNAVAILABLE && renovando && desfecho == null && lido,
            store = kind == AccountRenewalKind.STORE,
            storeMaybe = r.store == null && lido,
            error = state.failure?.takeIf { it.first == key }?.second,
        )
    }.filterNot { it.isEmpty }
}
