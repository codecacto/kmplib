package br.com.codecacto.kmplib.firebase.auth

import br.com.codecacto.kmplib.core.locale.FactoryLocales
import br.com.codecacto.kmplib.core.locale.KmpLibLocales
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AuthExceptionTextTest {

    private val tipos = listOf(
        AuthException.InvalidEmail,
        AuthException.InvalidCredentials,
        AuthException.UserNotFound,
        AuthException.EmailAlreadyInUse,
        AuthException.WeakPassword,
        AuthException.TooManyRequests,
        AuthException.NetworkError,
        AuthException.RequiresRecentLogin,
        AuthException.NotAuthenticated,
    )

    @Test
    fun `cada tipo tem uma frase propria em cada idioma`() {
        for (idioma in listOf("pt-BR", "en-US", "es-MX", "pt-PT")) {
            val frases = tipos.map { authExceptionText(it, idioma) }
            assertTrue(frases.all { it.isNotBlank() }, idioma)
            assertEquals(tipos.size, frases.toSet().size, idioma)
        }
        for (tipo in tipos) {
            val frases = listOf("pt-BR", "en", "es").map { authExceptionText(tipo, it) }
            assertEquals(3, frases.toSet().size, tipo.toString())
        }
    }

    @Test
    fun `em pt-BR as frases sao as de sempre e idioma sem traducao cai nelas`() {
        assertEquals("Email ou senha incorretos", authExceptionText(AuthException.InvalidCredentials, "pt-BR"))
        assertEquals("Muitas tentativas. Tente novamente mais tarde", authExceptionText(AuthException.TooManyRequests, "pt-BR"))
        assertEquals("Erro de conexão. Verifique sua internet", authExceptionText(AuthException.NetworkError, "fr-FR"))
    }

    @Test
    fun `idioma sem traducao segue a reserva do app`() {
        KmpLibLocales.configure(FactoryLocales.ALL, fallback = FactoryLocales.EN)
        try {
            assertEquals("This email is already in use", authExceptionText(AuthException.EmailAlreadyInUse, "fr-FR"))
            assertEquals(authUnknownErrorText("en"), authUnknownErrorText("de-DE"))
        } finally {
            KmpLibLocales.reset()
        }
    }

    @Test
    fun `quem so mostra message ve a frase do idioma da tela`() {
        for (tipo in tipos) assertEquals(authExceptionText(tipo), tipo.message)
        val comoExcecao: Throwable = AuthException.InvalidCredentials
        assertEquals(authExceptionText(AuthException.InvalidCredentials), comoExcecao.message)
    }

    @Test
    fun `UnknownError guarda o texto de quem o criou`() {
        val erro: AuthException = AuthException.UnknownError("do app")
        assertEquals("do app", erro.message)
        assertEquals("do app", authExceptionText(erro, "en"))
        assertEquals(AuthException.UnknownError("do app"), erro)
        assertTrue(authUnknownErrorText("en") != authUnknownErrorText("pt-BR"))
    }

    private fun nomeDe(erro: AuthException): String = when (erro) {
        AuthException.WeakPassword -> "senha"
        is AuthException.InvalidCredentials -> "credencial"
        is AuthException.UnknownError -> "outro"
        else -> "resto"
    }

    @Test
    fun `when e igualdade sobre os tipos continuam valendo`() {
        assertEquals(
            listOf("senha", "credencial", "outro", "resto"),
            listOf(
                AuthException.WeakPassword,
                AuthException.InvalidCredentials,
                AuthException.UnknownError("x"),
                AuthException.NetworkError,
            ).map { nomeDe(it) },
        )
    }
}
