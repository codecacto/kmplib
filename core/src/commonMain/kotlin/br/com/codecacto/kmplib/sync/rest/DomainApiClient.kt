package br.com.codecacto.kmplib.sync.rest

import br.com.codecacto.kmplib.core.network.ReauthRequiredException
import br.com.codecacto.kmplib.core.network.RecentAuthChallenge
import br.com.codecacto.kmplib.core.network.redactHttpLogMessage
import br.com.codecacto.kmplib.core.network.redactUrlQueries
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.core.util.KmpLibCoreInternalApi
import br.com.codecacto.kmplib.firebase.auth.IAuthRepository
import br.com.codecacto.kmplib.monetization.access.SUBSCRIPTION_BLOCK_STATUS
import br.com.codecacto.kmplib.monetization.access.SubscriptionBlockReason
import br.com.codecacto.kmplib.monetization.entitlement.QuotaExceeded
import br.com.codecacto.kmplib.monetization.entitlement.parseQuotaExceeded
import br.com.codecacto.kmplib.core.network.parseRetryAfterSeconds
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.pluginOrNull
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.forms.InputProvider
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import br.com.codecacto.kmplib.core.network.idempotent
import kotlinx.coroutines.CancellationException
import io.ktor.client.statement.readRawBytes
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.contentType
import kotlinx.io.buffered
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Cliente HTTP do **backend REST-CRUD de domínio** de um app (`/v1/...`) — a base de rede da camada
 * offline-first REST-CRUD ([OfflineFirstRestRepository]/[RestCrudSyncEngine]/[RestUploadQueue]).
 *
 * Promovido do padrão que a Onda 3 do onboarding replicava app a app (piloto MinhasHoras): a
 * [SyncEngine][br.com.codecacto.kmplib.sync.SyncEngine] `/pull`+`/push` (que continua para backends
 * com esse protocolo) **não encaixa** num backend REST-CRUD comum (`GET/POST/PUT/PATCH/DELETE` por
 * recurso). Este cliente é a peça de transporte desse cenário.
 *
 * ### Padrão-ouro (idêntico aos demais serviços REST da lib — `AdminApiEntitlementRepository`/`RestSyncPort`)
 * - **`ktor-client-core` puro** (SEM `ContentNegotiation`): os repositórios (de)serializam o payload
 *   com kotlinx-json. Use o [createHttpClient][br.com.codecacto.kmplib.core.network.createHttpClient]
 *   da lib (`expectSuccess=false`, para 4xx/5xx virarem resposta classificável aqui).
 * - **Bearer Firebase** (`Authorization: Bearer <ID token>`) via [DomainTokenProvider].
 *
 * ### Resiliência (memória `app-baseline-resilience-ux`)
 *  - **401 → refresh de token** (`token(forceRefresh = true)`) e **1 retry** automático — **exceto
 *    o 401 `REAUTH_REQUIRED`** (2.261.0), que volta direto como [DomainResult.Error.isReauthRequired]:
 *    renovar não muda o `auth_time`, e quem resolve é a pessoa provar a credencial de novo.
 *  - **402 → [DomainResult.Quota]** (paywall) — extrai o [QuotaExceeded] do corpo (`error.details`).
 *  - **429 → [DomainResult.Error]** amigável de rate-limit (semântica distinta da cota do plano).
 *  - Erros de rede/transporte **nunca lançam** para a UI: viram [DomainResult.Error] com
 *    `code == `[DomainResult.OFFLINE_CODE].
 *
 * ### Escopo de host (lição MeuFrete — nunca vazar token para outro host)
 * O token só é anexado às requisições **deste** cliente, cujo destino é sempre `baseUrl + path`
 * (host fixado na construção). O cliente **não instala** um `Authorization` default no [HttpClient],
 * então um `HttpClient` compartilhado com outros hosts nunca recebe o Bearer de domínio. Passe sempre
 * caminhos **relativos** ([getJson]/[postJson]/...); um caminho absoluto para outro host é rejeitado
 * ([DomainResult.Error] sem token anexado).
 *
 * ### Idioma das mensagens locais (2.219.0)
 * [texts] traz os defaults em pt-BR (este módulo não carrega Compose, e os recursos traduzidos moram
 * no `kmplib-ui`). App com mais de um idioma passa [textsProvider] — `{ loadDomainApiTexts() }` do
 * `kmplib-ui` lê os 4 idiomas da fábrica no idioma da tela, **a cada erro** (troca de idioma com o
 * processo vivo não deixa mensagem velha). Com [textsProvider], [texts] é ignorado.
 *
 * ### Dono do pedido (2.404.0)
 * O token é lido da sessão ATUAL a cada pedido. Se uma conta sai e outra entra com a sincronização em curso, o que
 * era da primeira subiria com a credencial da segunda. [sessionAccount] diz de quem é cada token, e [boundTo] devolve
 * a visão deste cliente que só fala em nome de uma conta. Sem [sessionAccount], tudo segue como antes, com aviso no
 * log na primeira vez que a fila pedir a conferência.
 *
 * @param sessionAccount de quem é o token que está saindo. O padrão recomendado é [DomainSessionAccount.fromToken]
 *   (own-auth e Firebase, com o id da conta como escopo do espelho).
 */
class DomainApiClient(
    private val httpClient: HttpClient,
    private val tokenProvider: DomainTokenProvider,
    private val baseUrl: String,
    private val texts: DomainApiTexts = DomainApiTexts(),
    private val textsProvider: (suspend () -> DomainApiTexts)? = null,
    private val sessionAccount: DomainSessionAccount? = null,
) {
    /** A única conta em nome de quem esta visão fala; `null` = a da sessão, qualquer que seja. */
    private var boundAccount: String? = null
    private var unguardedLogged = false

    /** Para onde vão os avisos deste cliente; trocável só no teste. */
    internal var warn: (String) -> Unit = { AppLogger.w(TAG, it) }

    private val root: String = baseUrl.trimEnd('/')
    private val host: String = runCatching { Url(root).host }.getOrDefault("")

    /** Conveniência: constrói sobre o [IAuthRepository] da lib (Bearer = Firebase ID token). */
    constructor(
        httpClient: HttpClient,
        auth: IAuthRepository,
        baseUrl: String,
        texts: DomainApiTexts = DomainApiTexts(),
        textsProvider: (suspend () -> DomainApiTexts)? = null,
        sessionAccount: DomainSessionAccount? = null,
    ) : this(httpClient, auth.asDomainTokenProvider(), baseUrl, texts, textsProvider, sessionAccount)

    /** `true` se este cliente sabe de quem é cada token — sem isso [boundTo] não tem o que conferir. */
    val checksSessionAccount: Boolean get() = sessionAccount != null

    /**
     * Este cliente falando **só em nome de [accountId]** (2.404.0): antes de cada pedido, e de novo na repetição
     * depois de um 401, confere que a credencial que vai sair é dessa conta. Não sendo, o pedido **não sai**:
     * - credencial de outra conta, ou token que não diz de quem é: [DomainResult.Error.isAccountChanged];
     * - sem credencial agora (ninguém logado, ou a renovação não devolveu token): [DomainResult.Error.isNoCredential].
     *   A conta não mudou; guarde e tente depois.
     *
     * As filas da lib já o usam com o dono do espelho. Use também no endpoint próprio que envia dado guardado:
     * `api.boundTo(store.accountScope.value).patchJson(...)`. Sem `sessionAccount` no construtor, devolve um cliente
     * que se comporta como este.
     */
    fun boundTo(accountId: String): DomainApiClient {
        if (sessionAccount == null && !unguardedLogged) {
            unguardedLogged = true
            AppLogger.w(TAG, "DomainApiClient sem sessionAccount: a fila não confere de quem é a credencial do envio.")
        }
        return DomainApiClient(httpClient, tokenProvider, baseUrl, texts, textsProvider, sessionAccount)
            .also { it.boundAccount = accountId; it.warn = warn }
    }

    /**
     * O servidor deste cliente (`https://host:porta`), sem o caminho da base: é por ele que as filas dividem a espera
     * do 429.
     */
    @KmpLibCoreInternalApi
    val serverOrigin: String
        get() = runCatching { Url(root).let { "${it.protocol.name}://${it.host}:${it.port}" } }.getOrDefault(root)

    /** Por que a credencial [token] não pode sair nesta visão; `null` = pode. */
    private suspend fun refusalFor(token: String?): DomainResult.Error? {
        val dono = boundAccount ?: return null
        val quem = sessionAccount ?: return null
        val conta = quem.accountIdOf(token)
        if (conta == dono) return null
        val semCredencial = token == null && conta == null
        warn(
            if (semCredencial) "Pedido não enviado: sem credencial agora."
            else "Pedido não enviado: a conta da sessão não é a dona do que seria enviado.",
        )
        return DomainResult.Error(
            code = if (semCredencial) DomainResult.NO_CREDENTIAL_CODE else DomainResult.ACCOUNT_CHANGED_CODE,
            message = currentTexts().sessionExpired,
        )
    }

    /** [currentTexts] para os outros módulos da lib: a recusa que nem chegou a este cliente sai no mesmo idioma. */
    @KmpLibCoreInternalApi
    suspend fun textsForScreen(): DomainApiTexts = currentTexts()

    /** Os textos da vez: o do provedor (idioma da tela) ou os fixos. Provedor que falha cai nos fixos. */
    private suspend fun currentTexts(): DomainApiTexts =
        textsProvider?.let { provedor ->
            try {
                provedor()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warn("textsProvider falhou; usando os textos fixos: ${redactHttpLogMessage(e.message.orEmpty())}")
                texts
            }
        } ?: texts

    private fun url(path: String): String = root + "/" + path.trimStart('/')

    /** Garante que o path é do mesmo host (nunca vaza o Bearer). */
    private fun sameHost(path: String): Boolean {
        val p = path.trim()
        if (!p.startsWith("http://", true) && !p.startsWith("https://", true)) return true
        return runCatching { Url(p).host == host }.getOrDefault(false)
    }

    // ---- JSON ------------------------------------------------------------

    /**
     * `GET` que devolve o corpo como texto.
     *
     * @param headers cabeçalhos extras desta chamada (2.185.0). Existe para a **capacidade de
     *   leitura sobre UM recurso** — o token que um produto sem conta entrega ao criar um registro
     *   e que autoriza consultar aquele registro depois. Ele não pode viajar na URL: credencial em
     *   query entra no log de acesso de todo intermediário, no histórico do navegador e no
     *   `Referer`. E não é `Authorization`: não há sessão nem portador de identidade, então usar
     *   aquele header faria clientes e proxies tratarem-no como credencial de sessão.
     *   Desde a 2.313.0 passa pela mesma regra dos demais verbos: cabeçalho de [RESERVED_HEADERS]
     *   (entre eles `Authorization`) ou malformado é **ignorado**, com aviso no log.
     */
    suspend fun getJson(
        path: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.get(url(path)) { bearer(token); extras(this); callTimeout(timeoutMillis) }
        }.texto()
    }

    /**
     * `GET` **condicional** por ETag (2.272.0) — RFC 9110 §8.8.3 / §13.1.2 / §15.4.5.
     *
     * Com [etag] não nulo, envia `If-None-Match: <etag>` (o valor **exatamente** como o servidor o
     * mandou: aspas e `W/` incluídos — ETag é opaco, não se monta nem se interpreta). A resposta vira:
     * - **304** → [EtagResult.NotModified] — o que o aparelho guardou continua valendo; o `etag` é o
     *   da resposta (o servidor deve repeti-lo) ou, se não veio, o que foi enviado;
     * - **2xx** → [EtagResult.Modified] com o corpo e o `ETag` da resposta (`null` se o servidor não
     *   mandou — aí não há o que guardar, e a próxima chamada vai sem condição). Se o `ETag` do 2xx
     *   **casa** com o enviado (comparação fraca, §8.8.3.2 — o caso de um intermediário que
     *   revalidou e devolveu 200 do próprio cache), vira [EtagResult.NotModified] também: é a mesma
     *   representação, e a tela não deve reprocessar nada;
     * - o resto → [DomainResult.Error]/[DomainResult.Quota], com o mesmo tratamento do [getJson]
     *   (401 → refresh + 1 retry levando o MESMO `If-None-Match`, 402 → cota, transporte nunca lança).
     *
     * Sem [etag] (primeira carga), é um `GET` comum que devolve o `ETag` para guardar; um 304 sem
     * condição enviada não tem significado e vira erro.
     *
     * ### Por que existe
     * O [getJson] devolve só o corpo: o `ETag` (cabeçalho) se perdia, então o app não tinha o valor
     * opaco para reenviar — e o 304 caía no ramo de erro ("Erro do servidor (304)"). Esta variante é
     * a forma oficial de economizar a carga de um snapshot grande (o programa de treino do aluno)
     * sem cache HTTP escondido no cliente.
     *
     * @param headers cabeçalhos extras, como no [getJson]. Um `If-None-Match` passado aqui é ignorado
     *   (é reservado — [RESERVED_HEADERS]) — quem decide a condição é [etag].
     */
    suspend fun getJsonWithEtag(
        path: String,
        etag: String?,
        headers: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
    ): DomainResult<EtagResult<String>> {
        val condicao = etag?.trim()?.takeIf { it.isNotEmpty() }
        val extras = extraHeaders(headers)
        return execute(path, notModifiedIsSuccess = condicao != null) { token ->
            httpClient.get(url(path)) {
                bearer(token)
                extras(this)
                condicao?.let { header(HttpHeaders.IfNoneMatch, it) }
                callTimeout(timeoutMillis)
            }
        }.corpo { response ->
            val recebido = response.headers[HttpHeaders.ETag]?.trim()?.takeIf { it.isNotEmpty() }
            when {
                response.status.value == 304 -> EtagResult.NotModified(recebido ?: condicao!!)
                condicao != null && recebido != null && etagWeakMatch(condicao, recebido) ->
                    EtagResult.NotModified(recebido)
                else -> EtagResult.Modified(response.bodyAsText(), recebido)
            }
        }
    }

    /**
     * `POST` com corpo JSON.
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     * @param timeoutMillis teto de tempo SÓ desta chamada (2.337.0) — requisição inteira **e**
     *   silêncio do socket, pelo `timeout { }` oficial do Ktor (plugin `HttpTimeout`). Para a rota
     *   que legitimamente demora mais que os 30 s do `createHttpClient` (ex.: recálculo com IA de
     *   ~60 s), sem baixar o teto do app inteiro. `null` (default) = os tetos do cliente; `<= 0` ou
     *   cliente sem `HttpTimeout` = ignorado. Vale igual em `getJson`, `getJsonWithEtag`, `putJson`,
     *   `patchJson`, `delete`, `deleteJson` e `postJsonForBytes`.
     * @param idempotent `true` SÓ em POST que consulta sem gravar (simulação, prévia — 2.381.0): ganha nova tentativa
     *   em falha de transporte, como o GET. Ver [br.com.codecacto.kmplib.core.network.idempotent].
     */
    suspend fun postJson(
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
        idempotent: Boolean = false,
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.post(url(path)) {
                bearer(token); extras(this); callTimeout(timeoutMillis)
                if (idempotent) idempotent()
                contentType(ContentType.Application.Json); setBody(body)
            }
        }.texto()
    }

    /**
     * `PUT` com corpo JSON.
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun putJson(
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.put(url(path)) {
                bearer(token); extras(this); callTimeout(timeoutMillis)
                contentType(ContentType.Application.Json); setBody(body)
            }
        }.texto()
    }

    /**
     * `PATCH` com corpo JSON.
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun patchJson(
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.patch(url(path)) {
                bearer(token); extras(this); callTimeout(timeoutMillis)
                contentType(ContentType.Application.Json); setBody(body)
            }
        }.texto()
    }

    /**
     * `DELETE` que descarta o corpo (204).
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun delete(
        path: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
    ): DomainResult<Unit> {
        val extras = extraHeaders(headers)
        return execute(path) { token -> httpClient.delete(url(path)) { bearer(token); extras(this); callTimeout(timeoutMillis) } }.map { }
    }

    /**
     * `DELETE` que **devolve o corpo** — para a API que responde com o estado depois de apagar.
     *
     * O [delete] acima descarta a resposta, e é o certo quando o servidor responde 204. Mas um
     * `DELETE` que devolve a lista já sem o item apagado é padrão comum, e com ele a tela não precisa
     * de uma segunda chamada para se atualizar — nem do intervalo em que o item sumiu da tela e os
     * contadores ainda não sabem disso. Sem esta variante, quem precisa do corpo escreve o `execute`
     * à mão no projeto e perde o tratamento de token, quota e erro que mora aqui.
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun deleteJson(
        path: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token -> httpClient.delete(url(path)) { bearer(token); extras(this); callTimeout(timeoutMillis) } }.texto()
    }

    /**
     * `DELETE` que **leva corpo** — para a rota que identifica o que apagar por um valor que não
     * pode viajar na URL.
     *
     * O caso que a trouxe: desregistrar o aparelho no logout (`DELETE /dispositivos` com
     * `{"token": "..."}`). O token de push é a identidade do aparelho, e pôr um segredo desses num
     * segmento de caminho o entrega ao log de acesso de todo intermediário — a regra da fábrica é
     * que **toda** requisição registra método e URL. O corpo não vai para o log.
     *
     * A alternativa que este método evita é pior: sem ele, o projeto monta o `HttpClient` na mão
     * para uma chamada só, e perde de uma vez o 401→refresh, o 402→[DomainResult.Quota] e o
     * transporte que nunca lança.
     *
     * `DELETE` com corpo é permitido pela RFC 9110 §9.3.5 (sem semântica definida, e é por isso que
     * ela mora numa variante explícita, não no [delete] de sempre).
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun deleteJson(
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.delete(url(path)) {
                bearer(token); extras(this); callTimeout(timeoutMillis)
                contentType(ContentType.Application.Json); setBody(body)
            }
        }.texto()
    }

    // ---- Binário (anexos) ------------------------------------------------

    /** Upload multipart (campo `file`) de um binário autenticado — ex.: `POST /v1/.../anexos`. */
    suspend fun postMultipart(
        path: String,
        fileBytes: ByteArray,
        fileName: String,
        mimeType: String,
        fieldName: String = "file",
    ): DomainResult<String> =
        postMultipartParts(path, listOf(MultipartPart(fieldName, fileName, fileBytes, mimeType)))

    /**
     * Upload multipart de **múltiplas partes nomeadas** num único request autenticado — ex.: uma
     * foto-prova enviando `full` + `thumb` (JPEG) juntas (`POST /v1/inspections/{id}/photos`). O
     * [postMultipart] de parte única delega a este. Mesma resiliência (401→refresh, host-scoped, 402→
     * quota, transporte nunca lança).
     */
    suspend fun postMultipartParts(
        path: String,
        parts: List<MultipartPart>,
    ): DomainResult<String> = postMultipartParts(path, parts, emptyMap())

    /**
     * Upload multipart via **PUT** — para recursos que já existem e cujo binário é *substituído*
     * (ex.: `PUT /v1/me/professionals/{id}/photo` troca a foto do profissional). Mesmo corpo e mesma
     * resiliência do [postMultipart]; muda só o verbo, porque a semântica é substituir, não criar.
     */
    suspend fun putMultipart(
        path: String,
        fileBytes: ByteArray,
        fileName: String,
        mimeType: String,
        fieldName: String = "file",
    ): DomainResult<String> =
        putMultipartParts(path, listOf(MultipartPart(fieldName, fileName, fileBytes, mimeType)))

    /** Versão PUT do [postMultipartParts] (múltiplas partes nomeadas). */
    suspend fun putMultipartParts(
        path: String,
        parts: List<MultipartPart>,
    ): DomainResult<String> = putMultipartParts(path, parts, emptyMap())

    /**
     * Upload multipart com **campos de texto junto do arquivo** (2.216.0) — ex.: a foto de uma
     * lesão que precisa chegar com `"regiao" = "antebraco"` e `"capturadaEm" = "2026-09-26T10:12"`
     * no MESMO request.
     *
     * ### Por que no mesmo request, e não num `PATCH` depois
     * Dois requests são dois pontos de falha: a foto sobe, o `PATCH` cai na fila, e durante esse
     * intervalo — que offline pode durar dias — o servidor guarda uma foto **sem o dado que a
     * classifica**. Pior: se o campo é obrigatório no servidor, ele recusa a foto inteira, e a única
     * saída que sobrava ao app era montar o `HttpClient` na mão e perder o 401→refresh e o 402→quota
     * que moram aqui.
     *
     * ### Ordem no corpo
     * Os campos de texto vão **antes** das partes binárias. O `receiveMultipart` do Ktor (e todo
     * servidor que lê em fluxo) consegue validar o formulário antes de começar a gravar o arquivo —
     * recusar um upload de 5 MB depois de lê-lo inteiro, por causa de um campo que chegou depois
     * dele, é desperdício de banda de quem está no 3G.
     *
     * @param formFields `nome → valor`, na ordem do mapa. Nome em branco é ignorado. ⚠️ Os valores
     *   viajam no CORPO (não vão para o log de requisição), mas não coloque segredo aqui.
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS]. As variantes
     *   curtas de multipart (sem `formFields`) não o têm: passe `emptyMap()` em `formFields` e use esta.
     */
    suspend fun postMultipartParts(
        path: String,
        parts: List<MultipartPart>,
        formFields: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.post(url(path)) {
                bearer(token)
                extras(this)
                setBody(multipartBody(parts, formFields))
            }
        }.texto()
    }

    /**
     * [postMultipartParts] com **teto de tempo próprio** para a transferência (2.311.0) — o upload de
     * um documento de 20 MB no 4G não cabe nos 30 s de `requestTimeoutMillis` que servem a um GET de
     * JSON, e baixar o teto do cliente inteiro para caber o upload deixaria toda tela esperando
     * minutos por um servidor parado. [timeoutMillis] vale para a requisição inteira **e** para o
     * silêncio do socket desta chamada só; o resto do app continua com os tetos do
     * `createHttpClient`. Sem o plugin `HttpTimeout` no cliente, o parâmetro é ignorado (não há teto
     * para estender).
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun postMultipartParts(
        path: String,
        parts: List<MultipartPart>,
        formFields: Map<String, String>,
        timeoutMillis: Long,
        headers: Map<String, String> = emptyMap(),
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.post(url(path)) {
                bearer(token)
                extras(this)
                transferTimeout(timeoutMillis)
                setBody(multipartBody(parts, formFields))
            }
        }.texto()
    }

    /**
     * [getBytes] com teto de tempo próprio para o download (2.311.0) — o par de leitura do
     * [postMultipartParts] com `timeoutMillis`.
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun getBytes(
        path: String,
        timeoutMillis: Long,
        headers: Map<String, String> = emptyMap(),
    ): DomainResult<ByteArray> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.get(url(path)) {
                bearer(token)
                extras(this)
                transferTimeout(timeoutMillis)
            }
        }.bytes()
    }

    /** Teto opcional por chamada (2.337.0): `null` mantém os tetos do cliente. */
    private fun HttpRequestBuilder.callTimeout(timeoutMillis: Long?) {
        if (timeoutMillis != null) transferTimeout(timeoutMillis)
    }

    private fun HttpRequestBuilder.transferTimeout(timeoutMillis: Long) {
        if (timeoutMillis <= 0L || httpClient.pluginOrNull(HttpTimeout) == null) return
        timeout {
            requestTimeoutMillis = timeoutMillis
            socketTimeoutMillis = timeoutMillis
        }
    }

    /**
     * Versão PUT do [postMultipartParts] com campos de texto (2.216.0).
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun putMultipartParts(
        path: String,
        parts: List<MultipartPart>,
        formFields: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.put(url(path)) {
                bearer(token)
                extras(this)
                setBody(multipartBody(parts, formFields))
            }
        }.texto()
    }

    /** [postMultipart] de parte única com campos de texto junto (2.216.0). */
    suspend fun postMultipart(
        path: String,
        fileBytes: ByteArray,
        fileName: String,
        mimeType: String,
        fieldName: String,
        formFields: Map<String, String>,
    ): DomainResult<String> =
        postMultipartParts(path, listOf(MultipartPart(fieldName, fileName, fileBytes, mimeType)), formFields)

    private fun multipartBody(
        parts: List<MultipartBodyPart>,
        formFields: Map<String, String> = emptyMap(),
    ) = MultiPartFormDataContent(
        formData {
            formFields.forEach { (nome, valor) ->
                if (nome.isNotBlank()) append(nome, valor)
            }
            parts.forEach { part ->
                val partHeaders = Headers.build {
                    append(HttpHeaders.ContentType, part.mimeType)
                    append(
                        HttpHeaders.ContentDisposition,
                        "filename=\"${multipartFileNameValue(part.fileName.ifBlank { part.fieldName.ifBlank { "anexo" } })}\"",
                    )
                }
                when (part) {
                    is MultipartPart -> append(key = part.fieldName, value = part.bytes, headers = partHeaders)
                    // InputProvider = corpo em fluxo oficial do Ktor 3 (kotlinx-io `Source`); o bloco roda a
                    // cada escrita do corpo, então a repetição pós-401 reabre o arquivo do começo.
                    is StreamingMultipartPart -> append(
                        key = part.fieldName,
                        value = InputProvider(part.sizeBytes) { part.openSource().buffered() },
                        headers = partHeaders,
                    )
                }
            }
        },
    )

    // ---- Multipart em fluxo (2.356.0) -------------------------------------

    /**
     * Upload multipart com partes **em fluxo** (2.356.0): cada [StreamingMultipartPart] é lida em
     * pedaços enquanto sobe — um vídeo de 40 MB não passa inteiro pela memória. Aceita também
     * [MultipartPart] (bytes) no mesmo request, para misturar (ex.: vídeo em fluxo + capa JPEG).
     *
     * Mesma resiliência das demais chamadas: Bearer, refresh + 1 repetição no 401 (o arquivo é
     * reaberto e reenviado do início), 402 → [DomainResult.Quota], envelope de erro da backlib, e
     * falha de leitura do arquivo ou de rede vira [DomainResult.Error] com `code = -1` — nunca lança.
     * Campos de texto vão **antes** das partes binárias (ver [postMultipartParts] com `formFields`).
     *
     * @param timeoutMillis teto desta chamada só (requisição inteira e silêncio do socket) — vídeo no
     *   4G passa dos 30 s do cliente. `null` mantém os tetos do `createHttpClient`.
     * @param headers cabeçalhos extras desta chamada — ver [RESERVED_HEADERS].
     */
    suspend fun postMultipartStreaming(
        path: String,
        parts: List<MultipartBodyPart>,
        formFields: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
        headers: Map<String, String> = emptyMap(),
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.post(url(path)) {
                bearer(token)
                extras(this)
                callTimeout(timeoutMillis)
                setBody(multipartBody(parts, formFields))
            }
        }.texto()
    }

    /** Versão PUT do [postMultipartStreaming] (2.356.0) — substituir o binário de um recurso. */
    suspend fun putMultipartStreaming(
        path: String,
        parts: List<MultipartBodyPart>,
        formFields: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
        headers: Map<String, String> = emptyMap(),
    ): DomainResult<String> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.put(url(path)) {
                bearer(token)
                extras(this)
                callTimeout(timeoutMillis)
                setBody(multipartBody(parts, formFields))
            }
        }.texto()
    }

    /**
     * Stream autenticado dos bytes de um binário — ex.: `GET /v1/anexos/{id}/bytes`.
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun getBytes(
        path: String,
        headers: Map<String, String> = emptyMap(),
    ): DomainResult<ByteArray> {
        val extras = extraHeaders(headers)
        return execute(path) { token -> httpClient.get(url(path)) { bearer(token); extras(this) } }.bytes()
    }

    /**
     * `POST` com corpo JSON cuja resposta é BINÁRIA (2.222.0) — ex.: `POST /v1/etiquetas/pdf` com
     * `{"ids":[…]}`, que devolve `application/pdf`.
     *
     * Existe porque documento gerado a partir de uma LISTA não cabe em `GET ?ids=`: com algumas
     * centenas de UUIDs a query estoura a linha inicial que o servidor aceita, e ele responde 400
     * antes de a aplicação ver o pedido (no ExtinRota isso acontecia a partir de ~110 ids). Mesmo
     * tratamento das demais chamadas: Bearer, refresh + 1 retry no 401, 402 vira [DomainResult.Quota],
     * envelope de erro da backlib em [DomainResult.Error], e o corpo lido sob a mesma proteção de
     * [getBytes] (conexão caída no meio do download vira erro, não corrotina morta).
     *
     * @param headers cabeçalhos extras desta chamada (2.313.0) — ver [RESERVED_HEADERS] para a regra.
     */
    suspend fun postJsonForBytes(
        path: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        timeoutMillis: Long? = null,
    ): DomainResult<ByteArray> {
        val extras = extraHeaders(headers)
        return execute(path) { token ->
            httpClient.post(url(path)) {
                bearer(token); extras(this); callTimeout(timeoutMillis)
                contentType(ContentType.Application.Json); setBody(body)
            }
        }.bytes()
    }

    // ---- Núcleo ----------------------------------------------------------

    private fun HttpRequestBuilder.bearer(token: String?) {
        token?.let { header(HttpHeaders.Authorization, "Bearer $it") }
    }

    /**
     * Separa os cabeçalhos extras aceitos UMA vez por chamada (o retry do 401 reaproveita o resultado
     * e não repete o aviso) e devolve quem os aplica no request. Os ignorados vão ao log só pelo
     * NOME — valor de cabeçalho pode ser credencial.
     */
    private fun extraHeaders(headers: Map<String, String>): (HttpRequestBuilder) -> Unit {
        if (headers.isEmpty()) return {}
        val triagem = screenExtraHeaders(headers)
        if (triagem.ignored.isNotEmpty()) {
            AppLogger.w(
                TAG,
                "Cabeçalhos extras ignorados (reservados pela lib ou malformados): " +
                    triagem.ignored.joinToString(),
            )
        }
        val aceitos = triagem.accepted
        return { builder -> aceitos.forEach { (nome, valor) -> builder.headers[nome] = valor } }
    }

    /**
     * Lê o CORPO da resposta sob a mesma proteção do [execute].
     *
     * ## O furo que isto fecha
     *
     * O `try/catch` do [execute] cobre a requisição — mas o corpo só é lido **depois** que ele
     * retornou. Escrito como `execute(...).map { it.bodyAsText() }`, o download acontecia FORA de
     * qualquer proteção: uma conexão derrubada no meio da leitura (o caso comum num payload grande
     * e demorado) lançava, a exceção subia pelo repositório e caía no `launch` do `BaseViewModel`,
     * que não captura nada. A corrotina morria em silêncio — sem log, sem erro na tela, com o
     * `carregando` aceso. **A tela girava para sempre.**
     *
     * Diagnosticado em 26/ago/2026 no relatório de 10 páginas do NeuroCoreX, gerado sob demanda: o
     * defeito só aparecia na PRIMEIRA abertura, que é a mais lenta. Todo consumidor de
     * `getJson`/`postJson`/`getBytes` da fábrica estava exposto ao mesmo travamento mudo.
     */
    private suspend fun DomainResult<HttpResponse>.texto(): DomainResult<String> =
        corpo { it.bodyAsText() }

    /** Par de [texto] para binário — mesma proteção, ver o KDoc acima. */
    private suspend fun DomainResult<HttpResponse>.bytes(): DomainResult<ByteArray> =
        corpo { it.readRawBytes() }

    private suspend fun <T> DomainResult<HttpResponse>.corpo(
        ler: suspend (HttpResponse) -> T,
    ): DomainResult<T> = when (this) {
        is DomainResult.Success -> try {
            DomainResult.Success(ler(data))
        } catch (e: CancellationException) {
            // Encerramento normal do escopo (a pessoa saiu da tela). Engolir isto pintaria erro de
            // rede toda vez que uma tela fosse fechada no meio de uma chamada.
            throw e
        } catch (e: Exception) {
            warn("Falha ao ler o corpo da resposta: ${redactHttpLogMessage(e.message.orEmpty())}")
            DomainResult.Error(code = DomainResult.OFFLINE_CODE, message = currentTexts().offline)
        }
        // `Error` e `Quota` não têm corpo a ler — atravessam intactos. O `Quota` é o 402 do
        // paywall, cujo contexto já foi extraído em `classify`; relê-lo aqui consumiria um corpo
        // que já acabou.
        is DomainResult.Error -> this
        is DomainResult.Quota -> this
    }

    /**
     * Executa a requisição com o ID token corrente; em **401**, força refresh e tenta 1 vez de novo.
     * Classifica o status em [DomainResult]. Toda exceção de transporte vira [DomainResult.Error].
     */
    private suspend fun execute(
        path: String,
        notModifiedIsSuccess: Boolean = false,
        block: suspend (token: String?) -> HttpResponse,
    ): DomainResult<HttpResponse> {
        if (!sameHost(path)) {
            warn("Requisição bloqueada: path de outro host (${redactHttpLogMessage(path)}) — token não anexado.")
            return DomainResult.Error(DomainResult.OFFLINE_CODE, currentTexts().offline)
        }
        return try {
            val token = tokenProvider.token(forceRefresh = false)
            refusalFor(token)?.let { return it }
            val response = block(token)
            when {
                response.status.value != 401 -> classify(response, notModifiedIsSuccess)
                // 2.261.0: o 401 de REAUTENTICAÇÃO não renova nem repete. O refresh preserva o
                // `auth_time`, então a repetição voltaria o mesmo 401 (gastando uma rotação de
                // refresh) — e quem resolve é a pessoa provar a credencial (`withRecentAuth`).
                isReauthChallenge(response) -> classify(response, notModifiedIsSuccess)
                else -> {
                    val fresh = tokenProvider.token(forceRefresh = true)
                    refusalFor(fresh)?.let { return it }
                    classify(block(fresh), notModifiedIsSuccess)
                }
            }
        } catch (e: CancellationException) {
            // Sair da tela cancela o escopo, e o `catch (Exception)` abaixo capturaria isso como se
            // fosse falha de rede — a tela seguinte nasceria com "sem conexão" sem nunca ter feito
            // uma chamada.
            throw e
        } catch (e: Exception) {
            AppLogger.w(
                TAG,
                "Falha de transporte em requisição de domínio (${e::class.simpleName}): " +
                    redactUrlQueries(e.message.orEmpty()),
            )
            DomainResult.Error(code = DomainResult.OFFLINE_CODE, message = currentTexts().offline)
        }
    }

    private suspend fun classify(
        response: HttpResponse,
        notModifiedIsSuccess: Boolean = false,
    ): DomainResult<HttpResponse> {
        val status = response.status.value
        return when {
            status in 200..299 -> DomainResult.Success(response)
            // 304 só é resposta válida a um GET condicional ([getJsonWithEtag]); fora dele é erro.
            status == 304 && notModifiedIsSuccess -> DomainResult.Success(response)
            status == 402 -> {
                val body = runCatching { response.bodyAsText() }.getOrNull()
                val quota = parseQuotaExceeded(body)
                if (quota != null) {
                    // 2.316.0: o 402 chega inteiro (código, frase e `details`), não só o contexto mínimo.
                    val envelope = parseServerErrorEnvelope(body)
                    val payloadDireto = if (envelope?.detailsJson.isNullOrEmpty()) quotaDetailsAtRoot(body) else null
                    DomainResult.Quota(
                        quota = quota,
                        serverCode = envelope?.code,
                        serverMessage = envelope?.message,
                        message = currentTexts().quotaReached,
                        details = envelope?.details?.takeIf { it.isNotEmpty() } ?: payloadDireto?.first.orEmpty(),
                        detailsJson = envelope?.detailsJson?.takeIf { it.isNotEmpty() }
                            ?: payloadDireto?.second ?: ServerErrorDetails.EMPTY,
                    )
                } else {
                    // 402 sem cota = bloqueio da conta (TRIAL_EXPIRED/SUBSCRIPTION_REQUIRED, 2.300.0):
                    // o `serverCode` é o que deixa a tela distinguir — ver `isSubscriptionBlocked`.
                    val envelope = parseServerErrorEnvelope(body)
                    DomainResult.Error(
                        code = status,
                        message = currentTexts().quotaReached,
                        serverCode = envelope?.code,
                        serverMessage = envelope?.message,
                    )
                }
            }
            else -> {
                val envelope = envelopeDeErro(response)
                val wwwAuthenticate = response.headers[HttpHeaders.WWWAuthenticate]
                val reauth = RecentAuthChallenge.matches(status, envelope?.code, wwwAuthenticate)
                val mensagemLocal = when {
                    reauth -> currentTexts().reauthRequired
                    status == 429 -> currentTexts().rateLimited
                    status == 401 -> currentTexts().sessionExpired
                    else -> currentTexts().serverError(status)
                }
                // 2.321.0: o `Retry-After` (segundos, RFC 9110 §10.2.3) do 429/503 chega em
                // `details.retryAfterSeconds` — a backlib escreve o recuo SÓ no cabeçalho, e o erro não
                // carrega cabeçalhos. O valor do corpo, quando vier, vence. Desde 2.366.0 a forma de
                // data HTTP também vale (`parseRetryAfterSeconds`).
                val recuo = parseRetryAfterSeconds(response.headers[HttpHeaders.RetryAfter])
                val detalhes = envelope?.details.orEmpty().let { d ->
                    if (recuo != null && (status == 429 || status == 503) && !d.containsKey(DomainResult.RETRY_AFTER_DETAIL)) {
                        d + (DomainResult.RETRY_AFTER_DETAIL to recuo.toString())
                    } else {
                        d
                    }
                }
                DomainResult.Error(
                    code = status,
                    message = mensagemLocal,
                    // Só o cabeçalho veio (corpo vazio de um proxy): o código é o do desafio.
                    serverCode = if (reauth) RecentAuthChallenge.CODE else envelope?.code,
                    serverMessage = envelope?.message,
                    details = if (reauth && !detalhes.containsKey(RecentAuthChallenge.DETAIL_MAX_AGE)) {
                        RecentAuthChallenge.maxAgeSeconds(detalhes, wwwAuthenticate)
                            ?.let { detalhes + (RecentAuthChallenge.DETAIL_MAX_AGE to it.toString()) }
                            ?: detalhes
                    } else {
                        detalhes
                    },
                    detailsJson = envelope?.detailsJson ?: ServerErrorDetails.EMPTY,
                )
            }
        }
    }

    /** `true` se o 401 é o desafio de step-up (RFC 9470), não sessão inválida. */
    private suspend fun isReauthChallenge(response: HttpResponse): Boolean =
        RecentAuthChallenge.matches(
            response.status.value,
            envelopeDeErro(response)?.code,
            response.headers[HttpHeaders.WWWAuthenticate],
        )

    private suspend fun envelopeDeErro(response: HttpResponse): ServerErrorEnvelope? =
        parseServerErrorEnvelope(runCatching { response.bodyAsText() }.getOrNull())

    companion object {
        private const val TAG = "DomainApi"

        /**
         * Cabeçalhos que **não** se passam em `headers` (2.313.0), em minúsculas. Um nome desta lista
         * (comparação sem caixa) é **ignorado** — a chamada segue sem ele, e o log avisa o nome (nunca
         * o valor). Ignorar, e não falhar a chamada, é a mesma regra que o [getJsonWithEtag] já usava
         * para o `If-None-Match`: o pedido do app não pode deixar de acontecer por um cabeçalho que a
         * lib de qualquer forma decide.
         *
         * - **Credencial que a lib gerencia:** `Authorization` (o Bearer do [DomainTokenProvider],
         *   renovado no 401 — um valor fixo do app sobreviveria ao refresh e repetiria o 401) e
         *   `Proxy-Authorization`.
         * - **Corpo e enquadramento**, decididos pelo verbo: `Content-Type`, `Content-Length`,
         *   `Content-Encoding`, `Transfer-Encoding`.
         * - **Condição de cache**: `If-None-Match` (é o parâmetro `etag` do [getJsonWithEtag]).
         * - **Negociação do cliente**: `Accept-Encoding` (o gzip do `createHttpClient`).
         * - **Conexão** (RFC 9110 §7.6.1 e §7.2): `Host`, `Connection`, `Keep-Alive`, `TE`, `Trailer`,
         *   `Upgrade`, `Expect`.
         *
         * `Accept-Language` e `X-Time-Zone` **não** são reservados: o `DeviceLocaleHeaders` só os põe
         * quando a chamada não trouxe o seu. Nome fora do `token` da RFC 9110 §5.6.2 ou valor com
         * CR/LF/NUL também é ignorado (iria virar falha de transporte, com "sem conexão" na tela).
         */
        val RESERVED_HEADERS: Set<String> = setOf(
            "authorization",
            "proxy-authorization",
            "content-type",
            "content-length",
            "content-encoding",
            "transfer-encoding",
            "if-none-match",
            "accept-encoding",
            "host",
            "connection",
            "keep-alive",
            "te",
            "trailer",
            "upgrade",
            "expect",
        )
    }
}

/** Resultado da triagem dos cabeçalhos extras de uma chamada do [DomainApiClient]. */
internal data class ExtraHeadersScreening(
    val accepted: List<Pair<String, String>>,
    /** Só os NOMES (seguros para log) — reservados ou malformados. */
    val ignored: List<String>,
)

/** Triagem pura de [DomainApiClient.RESERVED_HEADERS] + forma (RFC 9110 §5.1, §5.5, §5.6.2). */
internal fun screenExtraHeaders(headers: Map<String, String>): ExtraHeadersScreening {
    val aceitos = mutableListOf<Pair<String, String>>()
    val ignorados = mutableListOf<String>()
    headers.forEach { (nomeBruto, valorBruto) ->
        val nome = nomeBruto.trim()
        val valor = valorBruto.trim()
        when {
            nome.isEmpty() -> ignorados += "(vazio)"
            !isHttpToken(nome) -> ignorados += nome.filter { isTokenChar(it) }.ifEmpty { "(inválido)" }
            nome.lowercase() in DomainApiClient.RESERVED_HEADERS -> ignorados += nome
            valor.any { it == '\r' || it == '\n' || it == '\u0000' } -> ignorados += nome
            else -> aceitos += nome to valor
        }
    }
    return ExtraHeadersScreening(aceitos, ignorados)
}

private fun isHttpToken(nome: String): Boolean = nome.all { isTokenChar(it) }

/** `tchar` da RFC 9110 §5.6.2. */
private fun isTokenChar(c: Char): Boolean =
    c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "!#$%&'*+-.^_`|~"

/**
 * Resultado de um `GET` condicional por ETag ([DomainApiClient.getJsonWithEtag]).
 *
 * O `toString` não imprime o corpo (pode ser dado de saúde, de cadastro…): só se mudou e o ETag, que
 * é um identificador opaco de versão.
 */
sealed class EtagResult<out T> {
    /** O ETag que o aparelho deve guardar e mandar no próximo `If-None-Match` (`null` = não veio). */
    abstract val etag: String?

    /** A representação mudou (ou é a primeira carga): [body] novo e o [etag] dele. */
    data class Modified<T>(val body: T, override val etag: String?) : EtagResult<T>() {
        override fun toString(): String = "EtagResult.Modified(etag=$etag)"
    }

    /** 304 — o que o aparelho já tem continua valendo. */
    data class NotModified(override val etag: String) : EtagResult<Nothing>()
}

/**
 * Comparação **fraca** de entity-tags (RFC 9110 §8.8.3.2), a que vale para `If-None-Match`: iguais
 * depois de tirar o prefixo `W/` dos dois lados. `"abc"` casa com `W/"abc"`; `"abc"` não casa com
 * `"ABC"`.
 */
internal fun etagWeakMatch(a: String, b: String): Boolean {
    fun opaca(tag: String): String = tag.trim().let { if (it.startsWith("W/")) it.substring(2) else it }
    return opaca(a) == opaca(b)
}

/**
 * Uma parte nomeada de um upload multipart ([DomainApiClient.postMultipartParts]). Ex.: a foto-prova
 * de uma vistoria envia duas partes (`full` e `thumb`) num único request.
 *
 * Os bytes ficam INTEIROS na memória. Para vídeo e arquivo grande, use [StreamingMultipartPart]
 * com [DomainApiClient.postMultipartStreaming] (2.356.0), que lê em pedaços durante o envio.
 */
class MultipartPart(
    override val fieldName: String,
    override val fileName: String,
    val bytes: ByteArray,
    override val mimeType: String,
) : MultipartBodyPart {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is MultipartPart) return false
        return fieldName == other.fieldName &&
            fileName == other.fileName &&
            mimeType == other.mimeType &&
            bytes.contentEquals(other.bytes)
    }

    override fun hashCode(): Int {
        var result = fieldName.hashCode()
        result = 31 * result + fileName.hashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + bytes.contentHashCode()
        return result
    }
}

/**
 * Fornece o **Firebase ID token** para o [DomainApiClient]. `forceRefresh = true` no retry pós-401.
 * `null` = sem header (usuário deslogado — o backend responde 401 e a UI reage).
 */
fun interface DomainTokenProvider {
    suspend fun token(forceRefresh: Boolean): String?
}

/** Adapta o [IAuthRepository] da lib a um [DomainTokenProvider] (Bearer = Firebase ID token). */
fun IAuthRepository.asDomainTokenProvider(): DomainTokenProvider =
    DomainTokenProvider { forceRefresh -> getIdToken(forceRefresh).getOrNull() }

/** Mensagens de erro do [DomainApiClient] (defaults pt-BR; injete traduções via `*Texts` do app). */
data class DomainApiTexts(
    val offline: String = "Sem conexão com o servidor.",
    val rateLimited: String = "Muitas requisições. Tente novamente em instantes.",
    val sessionExpired: String = "Sessão expirada. Entre novamente.",
    /** 401 `REAUTH_REQUIRED` (2.261.0): a sessão vale, a ação pede a credencial de novo. */
    val reauthRequired: String = ReauthRequiredException.DEFAULT_MESSAGE,
    val quotaReached: String = "Limite atingido.",
    val serverError: (Int) -> String = { code -> "Erro do servidor ($code)." },
)

/**
 * Resultado tipado de uma chamada ao backend de domínio. Distingue **cota estourada** (402 → paywall)
 * de erro comum — os repositórios propagam essa distinção para os ViewModels (abrir o Paywall vs. erro).
 */
sealed class DomainResult<out T> {
    data class Success<T>(val data: T) : DomainResult<T>()

    /**
     * 402 — cota estourada; abre o Paywall com o contexto ([QuotaExceeded]).
     *
     * Desde a 2.316.0 o 402 chega **inteiro**: além do [quota] (recurso/limite/contagem/`upgradeUrl`),
     * o código e a frase do servidor e o `details` todo — até a 2.315.0 eles eram descartados, e a tela
     * não tinha como dizer "assine a faixa de 10 vigias" nem "fale conosco", que é o que o servidor
     * mandava. Aditivo: `Quota(quota)` e `r.quota` continuam como estavam.
     *
     * @param quota o contexto mínimo que todo 402 de cota traz.
     * @param serverCode o código de negócio (`QUOTA_EXCEEDED`); `null` se não veio.
     * @param serverMessage a frase do servidor ("Seu plano permite até 3 vigias ativos. Assine uma faixa
     *   maior…"); `null` se não veio. Para a tela, [userMessage].
     * @param message a frase LOCAL (`DomainApiTexts.quotaReached`), sempre presente.
     * @param details o `details` só com os valores primitivos, como texto (`"limite" to "3"`).
     * @param detailsJson o `details` inteiro, como veio (listas e objetos inclusive).
     *
     * Os campos comuns têm leitura pronta — [recurso], [limite], [uso], [upgradeUrl], [degrauSugerido],
     * [degrauSugeridoNome], [faleConosco] —, aceitando os dois vocabulários em uso (`feature`/`recurso`,
     * `contagem`/`uso`). O resto se lê com [detail], [detailString], [detailLong], [detailBoolean],
     * [detailList], [detailObject] e [decodeDetail], que nunca lançam.
     */
    data class Quota(
        val quota: QuotaExceeded,
        val serverCode: String? = null,
        val serverMessage: String? = null,
        val message: String = DEFAULT_QUOTA_MESSAGE,
        val details: Map<String, String> = emptyMap(),
        val detailsJson: JsonObject = ServerErrorDetails.EMPTY,
    ) : DomainResult<Nothing>() {

        /** O recurso que estourou (`vigias_ativos`): `details.recurso`, senão o `feature` do [quota]. */
        val recurso: String get() = detailString("recurso") ?: quota.feature

        /** O limite do plano: `details.limite`, senão o do [quota]. */
        val limite: Long get() = detailLong("limite") ?: quota.limite.toLong()

        /** Quanto já está em uso: `details.uso`, senão `details.contagem`/o do [quota]. */
        val uso: Long get() = detailLong("uso") ?: detailLong("contagem") ?: quota.contagem.toLong()

        /** Onde assinar mais, se o servidor mandou. */
        val upgradeUrl: String? get() = detailString("upgradeUrl") ?: quota.upgradeUrl

        /** O degrau que liberaria a ação (`v10`) — o paywall abre nele; `null` = nenhum à venda. */
        val degrauSugerido: String? get() = detailString("degrauSugerido")

        /** O nome do [degrauSugerido] para a tela ("Até 10 vigias"), se o servidor mandou. */
        val degrauSugeridoNome: String? get() = detailString("degrauSugeridoNome")

        /**
         * `true` quando nenhum plano à venda resolve e o caminho é falar com a empresa (plano sob
         * medida) — `details.faleConosco` como booleano ou `"true"`.
         */
        val faleConosco: Boolean get() = detailBoolean("faleConosco") == true

        /** A frase para a tela: a do servidor quando veio, senão a local ([message]). */
        val userMessage: String get() = serverMessage ?: message

        /** O valor CRU de `details[key]`; `null` se ausente. */
        fun detail(key: String): JsonElement? = ServerErrorDetails.element(detailsJson, key)

        /** `details[key]` como texto (primitivo, sem espaços nas pontas, nunca em branco). */
        fun detailString(key: String): String? =
            (detail(key) as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
                ?: details[key]?.trim()?.takeIf { it.isNotEmpty() }

        /** `details[key]` como número inteiro (aceita `3`, `"3"` e `"3.0"`); `null` se não for número. */
        fun detailLong(key: String): Long? {
            val texto = detailString(key) ?: return null
            return texto.toLongOrNull() ?: texto.toDoubleOrNull()?.takeIf { it.isFinite() }?.toLong()
        }

        /** `details[key]` como booleano (aceita `true` e `"true"`, sem caixa); `null` se não for. */
        fun detailBoolean(key: String): Boolean? = when (detailString(key)?.lowercase()) {
            "true" -> true
            "false" -> false
            else -> null
        }

        /** `details[key]` como lista de textos — mesma regra de [Error.detailList]. */
        fun detailList(key: String): List<String>? = ServerErrorDetails.list(detailsJson, key)

        /** `details[key]` como objeto JSON; `null` se não for objeto. */
        fun detailObject(key: String): JsonObject? = ServerErrorDetails.obj(detailsJson, key)

        /** `details[key]` decodificado como [T] (campos a mais ignorados); `null` se não casar. */
        inline fun <reified T> decodeDetail(key: String): T? = ServerErrorDetails.decode<T>(detailsJson, key)

        companion object {
            /** A frase local de quem constrói `Quota(quota)` sem texto (o default de [DomainApiTexts.quotaReached]). */
            const val DEFAULT_QUOTA_MESSAGE: String = "Limite atingido."
        }
    }

    /**
     * @param code o status HTTP, ou [OFFLINE_CODE] quando nem chegou a haver resposta.
     * @param serverCode o **código de negócio** que o backend mandou no corpo (`{"code": "..."}`).
     *
     * `serverCode` existe porque o status sozinho não distingue dois erros diferentes com o mesmo
     * número: um 409 pode ser "o resultado ainda está sendo preparado" e outro "esta resposta já
     * foi enviada", e a tela precisa dizer coisas opostas em cada caso. Sem ele, cada app ou
     * adivinhava pelo status — acertando por acaso enquanto houvesse um 409 só na rota — ou refazia
     * a chamada para ler o corpo que este cliente tinha acabado de descartar.
     *
     * É `null` quando o corpo não é JSON, não tem `code`, ou o erro é de transporte.
     *
     * @param message a frase **local** (dos [DomainApiTexts]) — genérica, sempre presente.
     * @param serverMessage a `message` que o backend mandou no corpo (2.216.0). É a frase que diz o
     *   motivo real ("A data não pode ser futura"); `null` quando não veio. Para mostrar ao usuário,
     *   prefira [userMessage], que escolhe entre as duas.
     * @param details os **erros por campo** do envelope da backlib (2.216.0) — `{nome do campo no
     *   DTO: frase}`, o que `ValidationException.forField`/`FieldErrors` do servidor produzem. Vazio
     *   quando o erro não é de campo. Ver [fieldError] e [fieldErrors]. Só valores **primitivos**.
     * @param detailsJson o objeto `details` **inteiro**, como o servidor mandou (2.279.0) — com as
     *   listas e os objetos que [details] descarta (`{"documentIds": ["…", "…"]}`). Vazio quando não
     *   veio. Leia com [detailList], [detailObject], [decodeDetail] ou [detail]. Ao contrário de
     *   [details], não recebe a janela do desafio de reautenticação vinda do `WWW-Authenticate`.
     *
     * ### Por que `details` chegou aqui
     * A constituição manda o erro de campo ficar **no campo** (borda vermelha + frase embaixo) e só o
     * resto ir para o banner junto do botão. O servidor já mandava `details`; o cliente o descartava
     * junto com o corpo, e a tela só tinha "Erro do servidor (400)" para pôr num banner — sem dizer
     * qual das sete linhas corrigir.
     */
    data class Error(
        val code: Int,
        val message: String,
        val serverCode: String? = null,
        val serverMessage: String? = null,
        val details: Map<String, String> = emptyMap(),
        val detailsJson: JsonObject = ServerErrorDetails.EMPTY,
    ) : DomainResult<Nothing>() {

        /** A frase do servidor para [field], ou `null` se aquele campo não foi recusado. */
        fun fieldError(field: String): String? = details[field]

        /**
         * O valor CRU de `details[key]` (2.279.0) — lista e objeto inclusive, que [details] descarta.
         * `null` se ausente. Ver [detailList] e [decodeDetail] para a leitura tipada.
         */
        fun detail(key: String): JsonElement? = ServerErrorDetails.element(detailsJson, key)

        /**
         * `details[key]` como lista de textos (2.279.0) — `503 PDF_RENDER_UNAVAILABLE` →
         * `detailList("documentIds")`. Lista de primitivos → os valores; um primitivo sozinho →
         * lista de um; objeto, lista de objetos, ausente → `null`. Texto com vírgula não é dividido.
         */
        fun detailList(key: String): List<String>? = ServerErrorDetails.list(detailsJson, key)

        /** `details[key]` como objeto JSON (2.279.0); `null` se não for objeto. */
        fun detailObject(key: String): JsonObject? = ServerErrorDetails.obj(detailsJson, key)

        /** `details[key]` decodificado como [T] (2.279.0, campos a mais ignorados); `null` se não casar. */
        inline fun <reified T> decodeDetail(key: String): T? = ServerErrorDetails.decode<T>(detailsJson, key)

        /**
         * Os erros de campo — o mesmo [details], com nome que diz o que é. Mapa na ordem em que o
         * servidor mandou: o primeiro é o campo que deve receber o foco.
         */
        val fieldErrors: Map<String, String> get() = details

        /**
         * `true` no 401 `REAUTH_REQUIRED` (2.261.0) — a ação sensível pede que a pessoa prove a
         * credencial de novo. **Não é logout**: não limpe a sessão; passe a ação pelo
         * `RecentAuthCoordinator.withRecentAuth`. Ver [RecentAuthChallenge].
         */
        val isReauthRequired: Boolean get() = code == 401 && serverCode == RecentAuthChallenge.CODE

        /** A janela exigida pelo servidor (segundos), quando [isReauthRequired]. */
        val reauthMaxAgeSeconds: Long? get() = RecentAuthChallenge.maxAgeSeconds(details, null)

        /** O erro tipado para atravessar um `Result` (`Result.failure(e.toReauthRequiredException())`). */
        fun toReauthRequiredException(): ReauthRequiredException =
            ReauthRequiredException(reauthMaxAgeSeconds, message)

        /** `true` se o servidor apontou ao menos um campo. */
        val hasFieldErrors: Boolean get() = details.isNotEmpty()

        /**
         * Quantos segundos esperar antes de repetir (2.321.0): `details.retryAfterSeconds` do corpo ou, no
         * 429/503, o cabeçalho `Retry-After` (segundos ou, desde 2.366.0, data HTTP). `null` = o servidor
         * não disse.
         */
        val retryAfterSeconds: Long?
            get() = (details[RETRY_AFTER_DETAIL] ?: (detail(RETRY_AFTER_DETAIL) as? JsonPrimitive)?.contentOrNull)
                ?.trim()?.toLongOrNull()?.takeIf { it >= 0 }

        /** `true` se o pedido **não saiu** porque a sessão já é de outra conta (2.404.0) — ver [DomainApiClient.boundTo]. */
        val isAccountChanged: Boolean get() = code == ACCOUNT_CHANGED_CODE

        /**
         * `true` se o pedido **não saiu** por não haver credencial agora (2.404.0): ninguém logado, ou a renovação não
         * devolveu token. Diferente de [isAccountChanged]: o dono é o mesmo, e a escrita se guarda para depois.
         */
        val isNoCredential: Boolean get() = code == NO_CREDENTIAL_CODE

        /**
         * `true` no 402 de **conta bloqueada por assinatura** (2.300.0) — `TRIAL_EXPIRED` ou
         * `SUBSCRIPTION_REQUIRED`. Não é erro da tela: o `SubscriptionBlockGate` já a cobriu (com o
         * detector ligado no `HttpClient`); o ViewModel não mostra banner por ele.
         */
        val isSubscriptionBlocked: Boolean
            get() = code == SUBSCRIPTION_BLOCK_STATUS && SubscriptionBlockReason.fromCode(serverCode) != null

        /**
         * `true` no 403 de **conta com exclusão programada** (2.301.0) — `ACCOUNT_PENDING_DELETION`.
         * Quem cobre a tela é o `AccountDeletionGate` (kmplib-auth).
         */
        val isAccountPendingDeletion: Boolean
            get() = br.com.codecacto.kmplib.account.isAccountPendingDeletion(code, serverCode)

        /**
         * A frase para a tela: a do **servidor** em recusa de negócio/validação (4xx, exceto 401 e
         * 429 — "sessão expirada" e "muitas requisições" são textos locais de propósito), e a
         * [message] local no resto. 5xx nunca mostra a frase do servidor: ela é para o log, não para
         * quem está usando o app.
         */
        val userMessage: String
            get() = serverMessage
                ?.takeIf { code in 400..499 && code != 401 && code != 429 }
                ?: message
    }

    inline fun <R> map(transform: (T) -> R): DomainResult<R> = when (this) {
        is Success -> Success(transform(data))
        is Quota -> this
        is Error -> this
    }

    fun getOrNull(): T? = (this as? Success)?.data
    val isSuccess: Boolean get() = this is Success

    /** `true` se é erro de transporte/sem-rede (código sentinela [OFFLINE_CODE]). */
    val isOffline: Boolean get() = this is Error && code == OFFLINE_CODE

    companion object {
        /** Código sentinela de "sem conexão / falha de transporte" (não é um status HTTP). */
        const val OFFLINE_CODE: Int = -1

        /** Código sentinela de "a sessão é de outra conta" — [Error.isAccountChanged]. */
        const val ACCOUNT_CHANGED_CODE: Int = -4

        /** Código sentinela de "sem credencial agora" — [Error.isNoCredential]. (-5 a -7 são da fila de upload.) */
        const val NO_CREDENTIAL_CODE: Int = -8

        /** Chave de `details` com o recuo em segundos ([Error.retryAfterSeconds]). */
        const val RETRY_AFTER_DETAIL: String = "retryAfterSeconds"
    }
}

/**
 * O envelope de erro que a backlib devolve (`backlib-errors` → `ErrorResponse`):
 * `{"message": ..., "code": ..., "details": {campo: frase}, "traceId": ...}`.
 *
 * Aceita também a forma aninhada `{"ok": false, "error": {...}}`, que é a do 402 de cota.
 */
data class ServerErrorEnvelope(
    val code: String? = null,
    val message: String? = null,
    val details: Map<String, String> = emptyMap(),
    /**
     * O objeto `details` inteiro (2.279.0), com listas e objetos aninhados — o que [details] descarta.
     * Vazio quando não veio ou não era objeto.
     */
    val detailsJson: JsonObject = ServerErrorDetails.EMPTY,
) {
    /** `details[key]` cru (2.279.0). */
    fun detail(key: String): JsonElement? = ServerErrorDetails.element(detailsJson, key)

    /** `details[key]` como lista de textos (2.279.0) — ver [DomainResult.Error.detailList]. */
    fun detailList(key: String): List<String>? = ServerErrorDetails.list(detailsJson, key)
}

/**
 * Lê o [ServerErrorEnvelope] de um corpo de erro. **Nunca lança**: corpo vazio, HTML de um proxy,
 * JSON sem os campos — tudo devolve `null` (ou um envelope com os campos nulos). Um erro de
 * transporte não pode virar um segundo erro dentro do tratamento do primeiro.
 *
 * Em `details`, só entram valores **primitivos** (a frase do campo); objeto ou lista aninhados ficam
 * fora dele em vez de virarem `toString()` de JSON numa legenda de formulário. Desde a 2.279.0 eles
 * não se perdem mais: o objeto inteiro vai em [ServerErrorEnvelope.detailsJson].
 */
fun parseServerErrorEnvelope(body: String?): ServerErrorEnvelope? = runCatching {
    val texto = body?.trim().orEmpty()
    if (!texto.startsWith("{")) return@runCatching null
    val raiz = errorEnvelopeJson.parseToJsonElement(texto).jsonObject
    val alvo = (raiz["error"] as? JsonObject) ?: raiz
    fun primitivo(nome: String): String? =
        (alvo[nome] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    // 2.380.0: o envelope do Fiscal Central (`backlib-fiscal`) traz o erro por campo em `error.fields`, e o
    // `ErrorResponse` da backlib o repete em `details` na RAIZ. Sem `details` dentro do `error`, vale um dos dois —
    // antes o campo recusado se perdia e a tela só mostrava a frase geral.
    val detalhesCrus = (alvo["details"] as? JsonObject)
        ?: (alvo["fields"] as? JsonObject)
        ?: (raiz["details"] as? JsonObject)?.takeIf { alvo !== raiz }
    val detalhes = detalhesCrus
        ?.mapNotNull { (campo, valor) ->
            val frase = (valor as? JsonPrimitive)?.contentOrNull?.trim()
            if (campo.isBlank() || frase.isNullOrEmpty()) null else campo to frase
        }
        ?.toMap()
        .orEmpty()
    ServerErrorEnvelope(
        code = primitivo("code"),
        message = primitivo("message"),
        details = detalhes,
        detailsJson = detalhesCrus ?: ServerErrorDetails.EMPTY,
    )
}.getOrNull()

private val errorEnvelopeJson = Json { ignoreUnknownKeys = true; isLenient = true }

/**
 * O formato retrocompatível do 402 (`{"feature": …, "limite": …, "contagem": …}` na raiz, sem `details`):
 * a própria raiz É o `details`. Devolve (primitivos como texto, objeto inteiro); `null` se não for objeto.
 */
private fun quotaDetailsAtRoot(body: String?): Pair<Map<String, String>, JsonObject>? = runCatching {
    val texto = body?.trim().orEmpty()
    if (!texto.startsWith("{")) return@runCatching null
    val raiz = errorEnvelopeJson.parseToJsonElement(texto).jsonObject
    val primitivos = raiz.mapNotNull { (campo, valor) ->
        val v = (valor as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull?.trim()
        if (campo.isBlank() || v.isNullOrEmpty()) null else campo to v
    }.toMap()
    primitivos to raiz
}.getOrNull()

/**
 * Nome de arquivo pronto para o `filename="…"` de uma parte multipart (2.311.0). Faz o que o
 * navegador faz (HTML, "multipart/form-data encoding algorithm"): `"` vira `%22` e quebra de linha
 * vira `%0D`/`%0A` — sem isso, um nome com aspas (`Contrato "assinado".pdf`) fechava o valor no meio
 * e o servidor lia outro nome, ou recusava a parte. Acento e espaço passam como estão (UTF-8), como
 * no navegador.
 */
internal fun multipartFileNameValue(fileName: String): String =
    fileName.replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A")
