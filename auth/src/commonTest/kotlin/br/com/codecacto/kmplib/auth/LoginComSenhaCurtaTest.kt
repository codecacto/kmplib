package br.com.codecacto.kmplib.auth

import br.com.codecacto.kmplib.ui.screens.login.LoginAction
import br.com.codecacto.kmplib.ui.screens.login.LoginState
import br.com.codecacto.kmplib.ui.screens.login.loginImeDoneAction
import br.com.codecacto.kmplib.ui.screens.login.loginSubmitEnabled
import br.com.codecacto.kmplib.validation.PasswordValidator
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * O mínimo de 8 é do cadastro e da senha nova. O login nunca barra quem já tem senha de 6 ou 7:
 * nem o botão, nem o teclado, nem o cliente da API; quem julga a senha é o servidor.
 */
class LoginComSenhaCurtaTest {

    private val curtas = listOf(TEMPORARY_PASSWORD, "senha1", "senha12")

    @Test
    fun `botao e teclado do login aceitam senha de 6 e de 7`() {
        curtas.forEach { senha ->
            assertFalse(PasswordValidator.isValid(senha), "o cadastro deveria recusar $senha")
            val estado = LoginState(email = "ana@x.com", password = senha)
            assertTrue(loginSubmitEnabled(estado))
            assertEquals(LoginAction.Click.Login, loginImeDoneAction(estado))
        }
    }

    @Test
    fun `login com senha de 6 e de 7 chega ao servidor e entra`() = runTest {
        curtas.forEach { senha ->
            val (api, cap) = mockOwnAuthApi { _, _ -> HttpStatusCode.OK to tokensJson(fakeJwt("a"), "r") }
            assertTrue(api.login("ana@x.com", senha).isSuccess)
            assertTrue("\"password\":\"$senha\"" in cap.single().body)
        }
    }
}
