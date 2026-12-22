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
 * **Use [fromToken]**, e passe o id da conta em `setAccountScope`: a conta sai do `sub` do próprio token que vai no
 * pedido (own-auth e Firebase), então o que se confere é exatamente o que sai.
 *
 * O id devolvido tem de ser o MESMO que o app passa em `setAccountScope`. Só quando o escopo é outra coisa (empresa,
 * perfil) ou o token é opaco é que se escreve a própria tradução, a partir do [token] recebido sempre que der. Uma
 * que olhe a sessão do momento (`DomainSessionAccount { sessao.value?.accountId }`) roda depois de o token ser obtido
 * e **não prova** de quem ele é: se a sessão for de A para B e voltar a A entre as duas leituras, ela não percebe.
 *
 * O que esta conferência não faz: não valida o token (quem valida é o servidor), não vale para pedido fora de
 * [DomainApiClient.boundTo] e não alcança a `RestUploadQueue` nem a `DirectUploadOutbox`, que têm a própria regra.
 */
fun interface DomainSessionAccount {
    /** A conta dona de [token]; `null` = ninguém logado (token `null`), ou não dá para saber. O pedido da fila não sai. */
    suspend fun accountIdOf(token: String?): String?

    companion object {
        /** O padrão: a conta é o `sub` do JWT que está saindo. Token que não é JWT devolve `null`. */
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
