package br.com.codecacto.kmplib.account

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.sync.rest.DomainApiClient
import br.com.codecacto.kmplib.sync.rest.DomainResult
import br.com.codecacto.kmplib.ui.components.typedConfirmationMatches
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

// =====================================================================================================
// "Começar do zero" com lixeira de 30 dias (2.391.0) — padrão da fábrica de 06/dez/2026.
// Contrato: docs/tarefas/2026-12-06-zerar-dados-e-codigo-por-email.md (o do `backlib-data-reset`).
// =====================================================================================================

/** A palavra que se digita para zerar — a mesma que o servidor confere. */
const val DATA_RESET_CONFIRMATION_WORD: String = "ZERAR"

/** Os dias em que o zeramento pode ser desfeito (política da fábrica; quem conta é o servidor). */
const val DATA_RESET_RESTORE_DAYS: Int = 30

/** O que apagar. O projeto declara o que cada um leva (o servidor decide). */
enum class DataResetScope(val wire: String) {
    /** Só o movimento — o que se lança no dia a dia (jogos, locações, vendas, financeiro). */
    MOVEMENT("MOVIMENTO"),

    /** Tudo, cadastros inclusive (clientes, produtos, equipamentos, elenco). */
    ALL("TUDO"),
    ;

    companion object {
        /** Pelo valor do fio; `null` = escopo que esta versão não conhece. Puro. */
        fun fromWire(value: String?): DataResetScope? =
            value?.trim()?.let { v -> entries.firstOrNull { it.wire.equals(v, ignoreCase = true) } }
    }
}

/**
 * Uma opção do "Começar do zero", com o texto que o PROJETO passa (o que aquela opção apaga no
 * produto dele — "Jogos, cotas e financeiro").
 */
data class DataResetOption(
    val scope: DataResetScope,
    val title: String,
    val description: String,
)

/** O zeramento feito (200 do `POST {base}`). Datas em ISO-8601 como o servidor mandou. */
data class DataResetResult(
    val id: String,
    val scopeWire: String,
    val doneAt: String,
    val restorableUntil: String,
) {
    val scope: DataResetScope? get() = DataResetScope.fromWire(scopeWire)
}

/** Situação de um item da lixeira. */
enum class DataResetRecordStatus {
    /** Dentro do prazo: dá para desfazer. */
    RESTORABLE,

    /** Já desfeito. */
    RESTORED,

    /** Passou do prazo: saiu de vez. */
    EXPIRED,
}

/**
 * Um item da lixeira ("Dados apagados") — `GET {base}`.
 *
 * @property doneBy o NOME de quem zerou (o servidor manda o nome, não o e-mail).
 */
data class DataResetRecord(
    val id: String,
    val scopeWire: String,
    val doneBy: String?,
    val doneAt: String,
    val restorableUntil: String,
    val restoredAt: String? = null,
) {
    val scope: DataResetScope? get() = DataResetScope.fromWire(scopeWire)

    /** A situação no instante [nowMillis]. Data ilegível no prazo = já não dá para desfazer. Puro. */
    @OptIn(ExperimentalTime::class)
    fun statusAt(nowMillis: Long): DataResetRecordStatus = when {
        !restoredAt.isNullOrBlank() -> DataResetRecordStatus.RESTORED
        (parseIsoMillis(restorableUntil) ?: Long.MIN_VALUE) > nowMillis -> DataResetRecordStatus.RESTORABLE
        else -> DataResetRecordStatus.EXPIRED
    }
}

/** ISO-8601 → epoch ms; `null` se ilegível. Puro. */
@OptIn(ExperimentalTime::class)
fun parseIsoMillis(iso: String?): Long? =
    iso?.trim()?.takeIf(String::isNotEmpty)?.let { runCatching { Instant.parse(it).toEpochMilliseconds() }.getOrNull() }

/**
 * Falha de uma chamada do "Começar do zero". [message] = a frase para a tela (a do servidor em recusa
 * 4xx exceto 401/429; senão a local). Código do e-mail recusado: `serverCode` `EMAIL_CODE_*`
 * (`SensitiveCodeController.handleFailure`). 409 na restauração = já desfeito ou já apagado de vez.
 */
class DataResetException(
    val httpCode: Int,
    message: String,
    val serverCode: String? = null,
    val serverMessage: String? = null,
) : Exception(accountDeletionUserMessage(httpCode, message, serverMessage, serverCode)) {
    val isOffline: Boolean get() = httpCode == DomainResult.OFFLINE_CODE

    /** A palavra digitada não conferiu no servidor (400 `CONFIRMATION_REQUIRED`). */
    val isConfirmationRequired: Boolean get() = serverCode == CONFIRMATION_REQUIRED

    /** 409: já desfeito ou já apagado de vez. */
    val isConflict: Boolean get() = httpCode == 409

    companion object {
        const val CONFIRMATION_REQUIRED: String = "CONFIRMATION_REQUIRED"
    }
}

/** As três rotas do "Começar do zero". Nunca lançam: tudo em [Result] ([DataResetException]). */
interface DataResetRepository {
    /** `POST {base}` — zera. Só administrador; exige [confirmation] = "ZERAR" e o [code] por e-mail. */
    suspend fun reset(scope: DataResetScope, confirmation: String, code: String): Result<DataResetResult>

    /** `GET {base}` — a lixeira do tenant, mais recente primeiro. */
    suspend fun list(): Result<List<DataResetRecord>>

    /** `POST {base}/{id}/restaurar` — desfaz (sem código: não é destrutivo). */
    suspend fun restore(id: String): Result<Unit>
}

/**
 * [DataResetRepository] sobre o [DomainApiClient]. [basePath] = a rota que o PROJETO montou no caminho
 * do tenant (Rachão: `"/rachao/v1/grupos/$grupoId/zerar"`).
 */
class RestDataResetRepository(
    private val api: DomainApiClient,
    basePath: String,
) : DataResetRepository {

    private val base = basePath.trimEnd('/')

    override suspend fun reset(scope: DataResetScope, confirmation: String, code: String): Result<DataResetResult> =
        when (val r = api.postJson(base, dataResetRequestBody(scope, confirmation, code))) {
            is DomainResult.Success -> parseDataResetResult(r.data)?.let { Result.success(it) }
                ?: run {
                    AppLogger.e(TAG, "Resposta ilegível ao zerar")
                    Result.failure(DataResetException(200, ""))
                }
            else -> Result.failure(r.toFailure("zerar"))
        }

    override suspend fun list(): Result<List<DataResetRecord>> = when (val r = api.getJson(base)) {
        is DomainResult.Success -> parseDataResetRecords(r.data)?.let { Result.success(it) }
            ?: Result.failure(DataResetException(200, ""))
        else -> Result.failure(r.toFailure("lixeira"))
    }

    override suspend fun restore(id: String): Result<Unit> =
        when (val r = api.postJson("$base/${encodePathSegment(id)}/restaurar", "{}")) {
            is DomainResult.Success -> Result.success(Unit)
            else -> Result.failure(r.toFailure("restaurar"))
        }

    private fun DomainResult<String>.toFailure(etapa: String): Throwable = when (this) {
        is DomainResult.Error -> {
            AppLogger.w(TAG, "Falha em $etapa: HTTP $code ${serverCode.orEmpty()}")
            if (isReauthRequired) toReauthRequiredException()
            else DataResetException(code, message, serverCode, serverMessage)
        }
        is DomainResult.Quota -> DataResetException(402, "")
        is DomainResult.Success -> DataResetException(200, "")
    }

    private companion object {
        const val TAG = "DataReset"
    }
}

/** `{"escopo", "confirmacao", "codigo"}`. Puro. */
internal fun dataResetRequestBody(scope: DataResetScope, confirmation: String, code: String): String =
    JsonObject(
        mapOf(
            "escopo" to JsonPrimitive(scope.wire),
            "confirmacao" to JsonPrimitive(confirmation.trim()),
            ACCOUNT_DELETION_CODE_FIELD to JsonPrimitive(code.filter { it in '0'..'9' }),
        ),
    ).toString()

private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

/** 200 do zerar; `null` se ilegível. Puro. */
internal fun parseDataResetResult(body: String): DataResetResult? = runCatching {
    val o = Json.parseToJsonElement(body).jsonObject
    DataResetResult(
        id = o.text("id") ?: return null,
        scopeWire = o.text("escopo").orEmpty(),
        doneAt = o.text("feitoEm").orEmpty(),
        restorableUntil = o.text("restauravelAte").orEmpty(),
    )
}.getOrNull()

/**
 * A lista da lixeira: array na raiz ou dentro de `itens`/`items`/`data`. Item sem `id` é pulado.
 * `null` se ilegível. Puro.
 */
internal fun parseDataResetRecords(body: String): List<DataResetRecord>? = runCatching {
    val raiz: JsonElement = Json.parseToJsonElement(body)
    val lista = (raiz as? JsonArray)
        ?: (raiz as? JsonObject)?.let { o -> listOf("itens", "items", "data").firstNotNullOfOrNull { o[it] as? JsonArray } }
        ?: return null
    lista.mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        DataResetRecord(
            id = o.text("id") ?: return@mapNotNull null,
            scopeWire = o.text("escopo").orEmpty(),
            doneBy = o.text("feitoPor")?.takeIf(String::isNotBlank),
            doneAt = o.text("feitoEm").orEmpty(),
            restorableUntil = o.text("restauravelAte").orEmpty(),
            restoredAt = o.text("restauradoEm")?.takeIf(String::isNotBlank),
        )
    }
}.getOrNull()

/** Escapa um id para segmento de caminho (só o que não é seguro). Puro. */
internal fun encodePathSegment(value: String): String = buildString {
    value.encodeToByteArray().forEach { b ->
        val c = (b.toInt() and 0xFF).toChar()
        if (c.isLetterOrDigit() && c.code < 128 || c in "-._~") append(c)
        else append('%').append(((b.toInt() and 0xFF)).toString(16).uppercase().padStart(2, '0'))
    }
}

// ------------------------------------------------------------------------------- fluxo do diálogo

/** Os passos do `DataResetDialog`. */
enum class DataResetStep { CHOOSE, CONFIRM_WORD, CODE }

/**
 * Estado do fluxo do "Começar do zero".
 *
 * @property errorMessage recusa que não é do campo (junto dos botões).
 * @property wordRejected o servidor recusou a palavra (volta ao passo da palavra com o erro no campo).
 * @property result o zeramento feito — o diálogo fecha e avisa o app.
 */
data class DataResetFlowState(
    val step: DataResetStep = DataResetStep.CHOOSE,
    val scope: DataResetScope? = null,
    val typed: String = "",
    val wordRejected: Boolean = false,
    val isSubmitting: Boolean = false,
    val errorMessage: String? = null,
    val result: DataResetResult? = null,
)

/**
 * **O fluxo do "Começar do zero"**: escolher a opção → digitar ZERAR → pedir e digitar o código →
 * confirmar. Lógica pura sobre [StateFlow]; o `DataResetDialog` é a tela dele.
 */
class DataResetFlow(
    private val repository: DataResetRepository,
    val code: SensitiveCodeController,
    private val scope: CoroutineScope,
    val confirmationWord: String = DATA_RESET_CONFIRMATION_WORD,
) {
    private val _state = MutableStateFlow(DataResetFlowState())
    val state: StateFlow<DataResetFlowState> = _state.asStateFlow()

    /** A palavra digitada confere (sem caixa nem espaços — régua do servidor). */
    val wordMatches: Boolean get() = typedConfirmationMatches(_state.value.typed, confirmationWord)

    fun select(option: DataResetScope) {
        if (_state.value.isSubmitting) return
        _state.update { it.copy(scope = option, errorMessage = null) }
    }

    fun updateTyped(text: String) {
        _state.update { it.copy(typed = text, wordRejected = false, errorMessage = null) }
    }

    /** Avança: escolha → palavra → código (pede o código na 1ª vez). Ignorado se faltar algo. */
    fun next() {
        val s = _state.value
        if (s.isSubmitting) return
        when (s.step) {
            DataResetStep.CHOOSE -> if (s.scope != null) {
                _state.update { it.copy(step = DataResetStep.CONFIRM_WORD, errorMessage = null) }
            }
            DataResetStep.CONFIRM_WORD -> if (wordMatches) {
                _state.update { it.copy(step = DataResetStep.CODE, errorMessage = null) }
                if (code.state.value.sent == null) code.request()
            }
            DataResetStep.CODE -> Unit
        }
    }

    /** Volta um passo. */
    fun back() {
        if (_state.value.isSubmitting) return
        _state.update {
            when (it.step) {
                DataResetStep.CHOOSE -> it
                DataResetStep.CONFIRM_WORD -> it.copy(step = DataResetStep.CHOOSE, errorMessage = null)
                DataResetStep.CODE -> it.copy(step = DataResetStep.CONFIRM_WORD, errorMessage = null)
            }
        }
    }

    /** Confirma (passo do código, código completo). Um envio por vez. */
    fun submit(): Job? {
        val s = _state.value
        val escolhido = s.scope ?: return null
        if (s.step != DataResetStep.CODE || s.isSubmitting || !code.state.value.canSubmit) return null
        _state.update { it.copy(isSubmitting = true, errorMessage = null) }
        val digitado = code.state.value.code
        return scope.launch {
            repository.reset(escolhido, s.typed, digitado)
                .onSuccess { r -> _state.update { it.copy(isSubmitting = false, result = r) } }
                .onFailure { e ->
                    when {
                        code.handleFailure(e) -> _state.update { it.copy(isSubmitting = false) }
                        e is DataResetException && e.isConfirmationRequired -> _state.update {
                            it.copy(isSubmitting = false, step = DataResetStep.CONFIRM_WORD, wordRejected = true)
                        }
                        else -> _state.update { it.copy(isSubmitting = false, errorMessage = e.message.orEmpty()) }
                    }
                }
        }
    }

    /** Volta ao começo (diálogo fechado). */
    fun reset() {
        _state.value = DataResetFlowState()
        code.reset()
    }
}

// ------------------------------------------------------------------------------- lixeira

/**
 * Estado da lixeira ("Dados apagados").
 *
 * @property loadError a carga falhou e não há lista para mostrar (frase; em branco = texto padrão).
 * @property restoreError a restauração falhou (frase; em branco = texto padrão).
 * @property restoredId o último desfeito com sucesso (o app mostra "Dados restaurados." e consome).
 */
data class DataResetTrashState(
    val items: List<DataResetRecord> = emptyList(),
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val loadError: String? = null,
    val restoringId: String? = null,
    val restoreError: String? = null,
    val restoredId: String? = null,
)

/**
 * A lixeira do "Começar do zero": carregar, puxar para atualizar e desfazer. Lógica pura sobre
 * [StateFlow]; a tela é o `DataResetTrashScreen`/`DataResetTrashContent`.
 */
class DataResetTrashController(
    private val repository: DataResetRepository,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(DataResetTrashState())
    val state: StateFlow<DataResetTrashState> = _state.asStateFlow()
    private var carga: Job? = null

    /** Carrega (1ª vez ou volta à tela). Lista que já existe fica à vista; só o puxar mostra o indicador. */
    fun load(byUser: Boolean = false) {
        if (carga?.isActive == true) return
        _state.update { it.copy(isLoading = it.items.isEmpty() && !byUser, isRefreshing = byUser) }
        carga = scope.launch {
            repository.list()
                .onSuccess { lista ->
                    _state.update { it.copy(items = lista, isLoading = false, isRefreshing = false, loadError = null) }
                }
                .onFailure { e ->
                    _state.update {
                        it.copy(isLoading = false, isRefreshing = false, loadError = if (it.items.isEmpty()) e.message.orEmpty() else null)
                    }
                }
        }
    }

    /** Desfaz o zeramento [id] (a confirmação é da tela). Depois recarrega a lista. */
    fun restore(id: String): Job? {
        if (_state.value.restoringId != null) return null
        _state.update { it.copy(restoringId = id, restoreError = null, restoredId = null) }
        return scope.launch {
            repository.restore(id)
                .onSuccess { _state.update { it.copy(restoringId = null, restoredId = id) } }
                .onFailure { e -> _state.update { it.copy(restoringId = null, restoreError = e.message.orEmpty()) } }
            // 409 (já desfeito/apagado de vez) também muda a lista: a verdade é a do servidor.
            carga?.join()
            load()
        }
    }

    /** O app já mostrou o aviso de restaurado / o erro. */
    fun consumeMessages() {
        _state.update { it.copy(restoredId = null, restoreError = null) }
    }
}
