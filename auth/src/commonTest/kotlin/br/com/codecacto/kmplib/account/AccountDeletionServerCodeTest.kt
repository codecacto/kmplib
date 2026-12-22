package br.com.codecacto.kmplib.account

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 2.404.0 — a recusa da exclusão fala o idioma da tela, e o 503 de código conhecido não vira frase genérica. */
class AccountDeletionServerCodeTest {

    private fun frase(http: Int, code: String?, servidor: String?, idioma: String = "en") =
        accountDeletionUserMessage(http, "local", servidor, code, idioma)

    @Test
    fun `codigo conhecido sai no idioma da tela`() {
        assertEquals("This account has no pending deletion.", frase(404, "ACCOUNT_DELETION_NOT_PENDING", "Esta conta não tem exclusão pendente."))
        assertEquals("Esta cuenta no tiene una eliminación pendiente.", frase(404, "ACCOUNT_DELETION_NOT_PENDING", "x", "es"))
        assertEquals("Wait before requesting another code.", frase(429, "EMAIL_CODE_RATE_LIMITED", "Aguarde"))
    }

    @Test
    fun `codigo desconhecido fica com a frase do servidor`() {
        assertEquals("Transfira o estabelecimento.", frase(409, "OWNER_HAS_ACTIVE_ESTABLISHMENT", "Transfira o estabelecimento."))
        assertEquals("local", frase(429, "OUTRO", "rate limit"))
        assertEquals("local", frase(401, "ACCOUNT_PENDING_DELETION", "x"))
    }

    @Test
    fun `503 de codigo conhecido diz o que houve e o resto fica na frase local`() {
        assertEquals("We couldn't send the email right now. Try again in a moment.", frase(503, "EMAIL_SEND_FAILED", "x"))
        assertEquals("local", frase(503, "GATEWAY_FORA", "connection refused"))
        assertEquals("local", frase(503, null, "pool exhausted"))
        assertEquals("local", frase(503, "SERVICE_UNAVAILABLE", "pool exhausted"))
        assertEquals("local", frase(500, "EMAIL_SEND_FAILED", "SQL"))
    }

    @Test
    fun `restaurar com 503 leva o codigo ao portao sem a frase crua`() {
        val erro = restoreErrorOf(AccountDeletionRequestException(503, "local", "GATEWAY_FORA", "connection refused"))!!
        assertNull(erro.message)
        assertEquals("GATEWAY_FORA", erro.serverCode)
        assertFalse(erro.isOffline)
    }

    @Test
    fun `a frase do app para o codigo dele vence no portao`() {
        val textos = AccountPendingDeletionTexts(
            title = "", remainingDays = { "" }, remainingOneDay = "", remainingNone = "", message = "",
            restore = "", signOut = "", restoreFailed = "padrão", restoreNeedsSignIn = "entre",
        )
        val doApp = textos.copy(codeMessage = { if (it == "GATEWAY_FORA") "Payment service is down." else null })
        val erro = AccountDeletionGateError(message = "do servidor", serverCode = "GATEWAY_FORA")

        assertEquals("do servidor", textos.restoreErrorMessage(erro))
        assertEquals("Payment service is down.", doApp.restoreErrorMessage(erro))
        assertEquals("outra", doApp.restoreErrorMessage(AccountDeletionGateError(message = "outra", serverCode = "X")))
        assertEquals("padrão", doApp.restoreErrorMessage(AccountDeletionGateError()))
        assertEquals("entre", doApp.restoreErrorMessage(erro.copy(needsSignIn = true)))
        assertNull(doApp.restoreErrorMessage(null))
    }

    @Test
    fun `zerar dados e pedido do codigo seguem a mesma regra`() {
        assertEquals("local", DataResetException(503, "local", "FORA", "connection refused").message)
        assertEquals("local", SensitiveCodeException(500, "local", serverCode = "EMAIL_SEND_FAILED", serverMessage = "SQL").message)
        assertTrue(AccountDeletionRequestException(503, "local", "EMAIL_SEND_FAILED").hasServerMessage)
        assertFalse(AccountDeletionRequestException(500, "local", "EMAIL_SEND_FAILED", "SQL").hasServerMessage)
    }
}
