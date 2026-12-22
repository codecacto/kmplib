package br.com.codecacto.kmplib.sync.rest

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.io.encoding.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DomainSessionAccountTest {

    private fun jwt(sub: String): String {
        val corpo = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode("""{"sub":"$sub"}""".encodeToByteArray())
        return "h.$corpo.s"
    }

    private val saidas = mutableListOf<String?>()
    private var primeiraResposta = HttpStatusCode.OK

    private fun api(conta: DomainSessionAccount?, token: DomainTokenProvider) = DomainApiClient(
        HttpClient(
            MockEngine { req ->
                saidas += req.headers[HttpHeaders.Authorization]
                val status = if (saidas.size == 1) primeiraResposta else HttpStatusCode.OK
                if (status.value >= 400) respondError(status) else respond("{}", status)
            },
        ),
        token,
        "https://api.example.com",
        sessionAccount = conta,
    )

    @Test
    fun `o sub do token diz a conta e token que nao e JWT nao diz nada`() = runTest {
        assertEquals("conta-A", DomainSessionAccount.fromToken.accountIdOf(jwt("conta-A")))
        assertNull(DomainSessionAccount.fromToken.accountIdOf("opaco"))
        assertNull(DomainSessionAccount.fromToken.accountIdOf(null))
        assertNull(DomainSessionAccount.fromToken.accountIdOf("a.@@.c"))
    }

    @Test
    fun `pedido em nome de A nao sai com a credencial de B`() = runTest {
        val api = api(DomainSessionAccount.fromToken) { jwt("conta-B") }
        val r = api.boundTo("conta-A").postJson("/v1/itens", "{}")
        assertTrue(assertIs<DomainResult.Error>(r).isAccountChanged)
        assertTrue(saidas.isEmpty())
        assertTrue(api.boundTo("conta-B").postJson("/v1/itens", "{}").isSuccess)
        assertTrue(api.postJson("/v1/itens", "{}").isSuccess, "o cliente original segue sem conferir")
    }

    @Test
    fun `a repeticao depois do 401 nao sai com a conta que entrou no meio`() = runTest {
        primeiraResposta = HttpStatusCode.Unauthorized
        val api = api(DomainSessionAccount.fromToken) { forcado -> jwt(if (forcado) "conta-B" else "conta-A") }
        val r = api.boundTo("conta-A").putJson("/v1/itens/1", "{}")
        assertTrue(assertIs<DomainResult.Error>(r).isAccountChanged)
        assertEquals(listOf<String?>("Bearer ${jwt("conta-A")}"), saidas)
    }

    @Test
    fun `sem ninguem logado o pedido da fila nao sai`() = runTest {
        val r = api(DomainSessionAccount.fromToken) { null }.boundTo("conta-A").getJson("/v1/itens")
        assertTrue(assertIs<DomainResult.Error>(r).isAccountChanged)
        assertTrue(saidas.isEmpty())
    }

    @Test
    fun `app que nao informa a conta segue como antes`() = runTest {
        val api = api(null) { "opaco" }
        assertTrue(api.boundTo("conta-A").getJson("/v1/itens").isSuccess)
        assertEquals(1, saidas.size)
    }
}
