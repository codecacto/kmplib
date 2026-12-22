package br.com.codecacto.kmplib.auth

import br.com.codecacto.kmplib.core.locale.FactoryLocales
import br.com.codecacto.kmplib.core.locale.KmpLibLocales
import br.com.codecacto.kmplib.firebase.auth.AuthException
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 2.404.0 — o `code` do servidor chega à tela e escolhe a frase, no idioma dela. */
class OwnAuthServerCodeTest {

    private fun corpo(code: String, message: String, details: String = "") =
        """{"message":"$message","code":"$code"${if (details.isEmpty()) "" else ""","details":{$details}"""}}"""

    private fun api(
        status: HttpStatusCode,
        body: String,
        idioma: String = "en",
        codeMessage: (suspend (String) -> String?)? = null,
    ) = mockOwnAuthApi(languageTag = idioma, codeMessage = codeMessage) { _, _ -> status to body }.first

    private suspend fun OwnAuthApi.cadastro() = register("Ana", "a@x.com", "s3nha123", true).exceptionOrNull()

    // ---------------------------------------------------------------- 409

    @Test
    fun `409 separa email em uso de cadastro indisponivel`() = runTest {
        val email = api(HttpStatusCode.Conflict, corpo("EMAIL_TAKEN", "E-mail já cadastrado", "\"email\":\"x\"")).cadastro()
        assertIs<OwnAuthException.EmailAlreadyInUse>(email)
        assertEquals(OwnAuthErrorCodes.EMAIL_TAKEN, email.serverCode)
        assertEquals(loadOwnAuthTexts().emailAlreadyInUse, email.message)
        assertTrue(email.isEmailConflict)

        val indisponivel = api(
            HttpStatusCode.Conflict,
            corpo("CADASTRO_INDISPONIVEL", "Não foi possível concluir o cadastro; tente de novo"),
        ).cadastro()
        assertIs<OwnAuthException.EmailAlreadyInUse>(indisponivel)
        assertEquals("Couldn't complete the sign-up. Try again.", indisponivel.message)
        assertFalse(indisponivel.isEmailConflict)
    }

    @Test
    fun `USERNAME_TAKEN no cadastro distingue nome em uso de corrida`() = runTest {
        val emUso = api(HttpStatusCode.Conflict, corpo("USERNAME_TAKEN", "Este nome de usuário já está em uso")).cadastro()
        assertEquals("This username is already in use", emUso?.message)

        val corrida = api(HttpStatusCode.Conflict, corpo("USERNAME_TAKEN", "Não foi possível concluir o cadastro. Tente de novo.")).cadastro()
        assertEquals("Couldn't complete the sign-up. Try again.", corrida?.message)
        assertEquals(OwnAuthErrorCodes.USERNAME_TAKEN, assertIs<OwnAuthException>(corrida).serverCode)
    }

    @Test
    fun `USERNAME_UNAVAILABLE no cadastro so fala do nome quando ele foi digitado`() = runTest {
        val frase = "Este nome de usuário não está disponível"
        val derivado = api(HttpStatusCode.Conflict, corpo("USERNAME_UNAVAILABLE", frase)).cadastro()
        assertEquals("Couldn't complete the sign-up. Try again.", derivado?.message)
        assertEquals(OwnAuthErrorCodes.USERNAME_UNAVAILABLE, assertIs<OwnAuthException>(derivado).serverCode)

        val digitado = api(HttpStatusCode.Conflict, corpo("USERNAME_UNAVAILABLE", frase, "\"username\":\"$frase\"")).cadastro()
        assertEquals("This username isn't available", digitado?.message)
    }

    @Test
    fun `idioma sem traducao segue a reserva do app`() {
        KmpLibLocales.configure(FactoryLocales.ALL, fallback = FactoryLocales.EN)
        try {
            assertEquals(ownAuthServerText("USERNAME_TAKEN", "en"), ownAuthServerText("USERNAME_TAKEN", "fr-FR"))
        } finally {
            KmpLibLocales.reset()
        }
        assertEquals(ownAuthServerText("USERNAME_TAKEN", "pt-BR"), ownAuthServerText("USERNAME_TAKEN", "fr-FR"))
    }

    @Test
    fun `409 que nao e do email nao vira EmailAlreadyInUse no contrato comum`() = runTest {
        suspend fun peloRepositorio(code: String): Throwable? {
            val a = api(HttpStatusCode.Conflict, corpo(code, "recusado"))
            val tm = OwnAuthTokenManager(a, AuthSessionStore(FakeSecureTokenStorage()), 60) { 1_700_000_000_000L }
            return EmailPasswordAuthRepository(a, tm).register("Ana", "a@x.com", "s3nha123", true).exceptionOrNull()
        }
        assertEquals(AuthException.EmailAlreadyInUse, peloRepositorio("EMAIL_TAKEN"))
        assertEquals(AuthException.EmailAlreadyInUse, peloRepositorio("CONFLICT"))
        for (code in listOf("USERNAME_TAKEN", "USERNAME_UNAVAILABLE", "SIGNUP_RACE")) {
            assertIs<AuthException.UnknownError>(peloRepositorio(code), code)
        }
        val outro = assertIs<AuthException.UnknownError>(peloRepositorio("CADASTRO_INDISPONIVEL"))
        assertEquals("Couldn't complete the sign-up. Try again.", outro.message)
    }

    // ---------------------------------------------------------------- senha e link

    @Test
    fun `senha recusada sem codigo proprio e traduzida e mantem o minimo`() = runTest {
        val body = corpo("VALIDATION_ERROR", "A senha deve ter ao menos 8 caracteres")
        val e = assertIs<OwnAuthException.WeakPassword>(api(HttpStatusCode.BadRequest, body).cadastro())
        assertEquals("The password must have at least 8 characters.", e.message)
        assertEquals(OwnAuthErrorCodes.VALIDATION_ERROR, e.serverCode)
        assertEquals("La contraseña debe tener al menos 8 caracteres.", api(HttpStatusCode.BadRequest, body, "es").cadastro()?.message)
        assertEquals("A senha deve ter ao menos 8 caracteres", api(HttpStatusCode.BadRequest, body, "pt-BR").cadastro()?.message)
    }

    @Test
    fun `link de senha vencido e traduzido`() = runTest {
        val body = corpo("VALIDATION_ERROR", "Link de redefinição inválido ou expirado. Solicite um novo.")
        val e = api(HttpStatusCode.BadRequest, body).confirmPasswordReset("t", "novaSenha1").exceptionOrNull()
        assertIs<OwnAuthException.InvalidResetToken>(e)
        assertEquals("Invalid or expired reset link. Request a new one.", e.message)
    }

    @Test
    fun `nova senha igual a atual e traduzida`() = runTest {
        val body = corpo("VALIDATION_ERROR", "A nova senha deve ser diferente da atual")
        val e = api(HttpStatusCode.BadRequest, body).changePassword("a", "a", "tok").exceptionOrNull()
        assertEquals("The new password must be different from the current one.", e?.message)
    }

    // ---------------------------------------------------------------- código desconhecido e código do app

    @Test
    fun `codigo desconhecido mostra a frase do servidor e expoe o codigo`() = runTest {
        val e = assertIs<OwnAuthException>(api(HttpStatusCode.Conflict, corpo("CPF_JA_CADASTRADO", "Este CPF já tem conta")).cadastro())
        assertEquals("Este CPF já tem conta", e.message)
        assertEquals("CPF_JA_CADASTRADO", e.serverCode)
    }

    @Test
    fun `a frase do app vence a da lib e a do servidor`() = runTest {
        val doApp: suspend (String) -> String? = {
            when (it) {
                "CPF_JA_CADASTRADO" -> "This tax ID already has an account"
                "EMAIL_TAKEN" -> "Use another email"
                else -> null
            }
        }
        val cpf = api(HttpStatusCode.Conflict, corpo("cpf_ja_cadastrado", "x"), codeMessage = doApp)
        assertEquals("This tax ID already has an account", cpf.cadastro()?.message)
        val email = api(HttpStatusCode.Conflict, corpo("EMAIL_TAKEN", "x"), codeMessage = doApp)
        assertEquals("Use another email", email.cadastro()?.message)
    }

    @Test
    fun `falha na traducao do app nao esconde a recusa`() = runTest {
        val a = api(HttpStatusCode.Conflict, corpo("OUTRO", "frase do servidor"), codeMessage = { error("recurso ausente") })
        assertEquals("frase do servidor", a.cadastro()?.message)
    }

    // ---------------------------------------------------------------- login, perfil, social

    @Test
    fun `login 401 generico nao repete a frase do servidor`() = runTest {
        val e = api(HttpStatusCode.Unauthorized, corpo("UNAUTHORIZED", "conta inexistente")).login("a@x.com", "p").exceptionOrNull()
        assertIs<OwnAuthException.InvalidCredentials>(e)
        assertEquals(loadOwnAuthTexts().invalidCredentials, e.message)
        assertEquals("UNAUTHORIZED", e.serverCode)
    }

    @Test
    fun `login que pede segundo fator diz isso e mantem o tipo`() = runTest {
        val e = api(HttpStatusCode.Unauthorized, corpo("MFA_REQUIRED", "Informe o código")).login("a@x.com", "p").exceptionOrNull()
        assertIs<OwnAuthException.InvalidCredentials>(e)
        assertEquals("Complete two-step verification to continue.", e.message)
    }

    @Test
    fun `429 mantem a frase com prazo e expoe o codigo`() = runTest {
        val e = api(HttpStatusCode.TooManyRequests, corpo("ACCOUNT_LOCKED", "Muitas tentativas")).login("a@x.com", "p").exceptionOrNull()
        assertIs<OwnAuthException.TooManyRequests>(e)
        assertEquals(OwnAuthErrorCodes.ACCOUNT_LOCKED, e.serverCode)
        assertEquals(loadOwnAuthTexts().tooManyRequests, e.message)
    }

    @Test
    fun `perfil traduz a frase e o erro do campo`() = runTest {
        val frase = "Este nome de usuário já está em uso"
        val e = api(HttpStatusCode.Conflict, corpo("USERNAME_TAKEN", frase, "\"username\":\"$frase\""))
            .updateMe("tok", username = "ana").exceptionOrNull()
        assertIs<OwnAuthException.ProfileRejected>(e)
        assertEquals("This username is already in use", e.message)
        assertEquals("This username is already in use", e.fieldError("username"))
        val base: OwnAuthException = e
        assertEquals(OwnAuthErrorCodes.USERNAME_TAKEN, base.serverCode, "visível pela classe base")
    }

    @Test
    fun `erro de campo sem codigo proprio tambem e traduzido`() = runTest {
        val e = api(HttpStatusCode.BadRequest, corpo("VALIDATION_ERROR", "Nome é obrigatório", "\"name\":\"Nome é obrigatório\"")).cadastro()
        assertIs<OwnAuthException.RegisterRejected>(e)
        assertEquals("Name is required.", e.fieldError("name"))
        assertEquals("Name is required.", e.message)
    }

    @Test
    fun `social com email ja cadastrado e traduzido`() = runTest {
        val e = api(HttpStatusCode.Conflict, corpo("EMAIL_ALREADY_REGISTERED", "Já existe uma conta com este e-mail."))
            .social(SocialProvider.GOOGLE, "t", "n").exceptionOrNull()
        assertIs<OwnAuthException.Server>(e)
        assertEquals(409, e.code)
        assertTrue(e.message.startsWith("There is already an account"))
    }

    // ---------------------------------------------------------------- 5xx

    @Test
    fun `503 so mostra codigo conhecido e nunca a frase crua`() = runTest {
        suspend fun falha(status: HttpStatusCode, body: String) =
            assertIs<OwnAuthException.Server>(api(status, body).requestPasswordReset("a@x.com").exceptionOrNull()).message

        val s503 = HttpStatusCode.ServiceUnavailable
        assertEquals("We couldn't send the email right now. Try again in a moment.", falha(s503, corpo("EMAIL_SEND_FAILED", "x")))
        assertEquals(loadOwnAuthTexts().server(503), falha(s503, corpo("FILA_CHEIA", "Fila cheia")))
        assertEquals(loadOwnAuthTexts().server(503), falha(s503, corpo("SERVICE_UNAVAILABLE", "pool exhausted")))
        assertEquals(loadOwnAuthTexts().server(503), falha(s503, """{"message":"pool exhausted"}"""))
        assertEquals(loadOwnAuthTexts().server(500), falha(HttpStatusCode.InternalServerError, corpo("EMAIL_SEND_FAILED", "SQL")))
    }

    @Test
    fun `503 com codigo do app mostra a frase do app`() = runTest {
        val a = api(HttpStatusCode.ServiceUnavailable, corpo("FILA_CHEIA", "x"), codeMessage = { if (it == "FILA_CHEIA") "Queue is full" else null })
        assertEquals("Queue is full", a.requestPasswordReset("a@x.com").exceptionOrNull()?.message)
    }

    // ---------------------------------------------------------------- a tabela

    @Test
    fun `todo codigo padrao tem frase nos quatro idiomas`() {
        val codigos = listOf(
            "EMAIL_TAKEN", "USERNAME_TAKEN", "USERNAME_UNAVAILABLE", "CADASTRO_INDISPONIVEL", "SIGNUP_RACE", "NOTHING_TO_UPDATE",
            "USERNAME_CHANGE_DISABLED", "PASSWORD_CHANGE_REQUIRED", "ACCOUNT_PROTECTED", "DELEGATED_SESSION_FORBIDDEN",
            "REAUTH_REQUIRED", "EMAIL_ALREADY_REGISTERED", "REGISTRATION_DISABLED", "SOCIAL_IDENTITY_NOT_LINKED",
            "SOCIAL_DIRECT_EXCHANGE_DISABLED", "MFA_REQUIRED", "MFA_INVALID", "MFA_CHALLENGE_INVALID", "MFA_NOT_ENROLLED",
            "MFA_ALREADY_ENROLLED", "MFA_NOT_CONFIGURED", "MFA_SESSION_REQUIRED", "CONFIRMATION_REQUIRED",
            "ACCOUNT_PENDING_DELETION", "ACCOUNT_DELETION_NOT_PENDING", "EMAIL_CODE_REQUIRED", "EMAIL_CODE_INVALID",
            "EMAIL_CODE_EXPIRED", "EMAIL_CODE_LOCKED", "EMAIL_CODE_RATE_LIMITED", "EMAIL_REQUIRED", "EMAIL_SEND_FAILED",
        )
        for (codigo in codigos) {
            val frases = listOf("pt-BR", "en", "es").map { assertNotNull(ownAuthServerText(codigo, it), codigo) }
            assertEquals(3, frases.toSet().size, codigo)
            assertNotNull(ownAuthServerText(codigo, "pt-PT"), codigo)
        }
        assertNull(ownAuthServerText("VALIDATION_ERROR", "en"))
        assertNull(ownAuthServerText("QUALQUER", "en"))
        assertNull(ownAuthServerText(null, "en"))
        assertEquals("Invalid code", ownAuthServerText(" mfa_invalid ", "en-GB"))
    }

    @Test
    fun `frase desconhecida volta como veio`() {
        assertEquals("Algo do produto", translateServerPhrase("Algo do produto", "en"))
        assertEquals("E-mail inválido", translateServerPhrase("E-mail inválido", "pt-BR"))
        assertEquals("Invalid email.", translateServerPhrase("E-mail inválido", "en"))
    }
}
