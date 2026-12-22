package br.com.codecacto.kmplib.sync.rest

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlin.io.encoding.Base64

/**
 * **De quem é a credencial que está saindo** (2.404.0) — a peça que liga a conferência do dono da fila no
 * [DomainApiClient] (ver [DomainApiClient.boundTo]).
 *
 * O id devolvido tem de ser o MESMO que o app passa em `setAccountScope`: é contra ele que a fila compara. Se o app
 * usa como escopo outra coisa que não o id da conta (empresa, perfil), traduza aqui.
 *
 * - [fromToken] — o recomendado quando o escopo é o id da conta: lê o `sub` do próprio token que vai no pedido
 *   (own-auth e Firebase). Não há intervalo entre conferir e enviar, porque a conta sai da credencial capturada.
 * - Outro caminho (token opaco): `DomainSessionAccount { sessao.value?.accountId }`. É chamado **depois** de o token
 *   ser obtido; se a sessão trocou entre as duas leituras, a comparação falha e o pedido não sai.
 */
fun interface DomainSessionAccount {
    /** A conta dona de [token]; `null` = ninguém logado, ou não dá para saber (o pedido da fila não sai). */
    suspend fun accountIdOf(token: String?): String?

    companion object {
        /** A conta é o `sub` do JWT que está saindo. Token que não é JWT devolve `null`. */
        val fromToken: DomainSessionAccount = DomainSessionAccount { token -> jwtSubject(token) }
    }
}

private val claimsJson = Json { ignoreUnknownKeys = true; isLenient = true }
private val base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL)

/** `sub` de um JWT, sem validar assinatura (quem valida é o servidor; aqui só se compara com o dono da fila). */
internal fun jwtSubject(token: String?): String? = runCatching {
    val partes = token.orEmpty().split('.')
    if (partes.size != 3) return@runCatching null
    val claims = claimsJson.parseToJsonElement(base64Url.decode(partes[1]).decodeToString()) as? JsonObject
    (claims?.get("sub") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
}.getOrNull()
