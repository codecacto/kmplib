package br.com.codecacto.kmplib.monetization.purchase

import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/** A folha da loja só abre para a conta que pediu a compra. */
class PurchaseAccountTest {

    private var conta: String? = "conta-a"
    private val abertas = mutableListOf<String?>()

    private suspend fun comprar(portao: suspend () -> Boolean = { true }, recarga: suspend () -> String = { "produto" }): String =
        buyForSameAccount({ conta }, "cancelada", {
            if (!portao()) return "negada"
            recarga()
        }) { quemPediu, produto ->
            abertas += quemPediu
            delay(1) // a folha é suspensa
            "comprou $produto"
        }

    @Test
    fun `conta trocada durante o portao de pais nao abre a folha`() = runTest {
        assertEquals("cancelada", comprar(portao = { delay(5_000); conta = "conta-b"; true }))
        assertEquals(emptyList(), abertas)
    }

    @Test
    fun `conta trocada durante a recarga do produto nao abre a folha`() = runTest {
        assertEquals("cancelada", comprar(recarga = { delay(5_000); conta = "conta-b"; "produto" }))
        assertEquals(emptyList(), abertas)
    }

    @Test
    fun `quem entra ou sai da conta no meio tambem nao abre a folha`() = runTest {
        assertEquals("cancelada", comprar(recarga = { conta = null; "produto" }))
        conta = null
        assertEquals("cancelada", comprar(recarga = { conta = "conta-a"; "produto" }))
        assertEquals(emptyList(), abertas)
    }

    @Test
    fun `a mesma conta abre a folha uma vez`() = runTest {
        assertEquals("comprou produto", comprar(portao = { delay(5_000); true }))
        assertEquals(listOf<String?>("conta-a"), abertas)
    }

    @Test
    fun `portao negado sai sem abrir a folha`() = runTest {
        assertEquals("negada", comprar(portao = { false }))
        assertEquals(emptyList(), abertas)
    }
}
