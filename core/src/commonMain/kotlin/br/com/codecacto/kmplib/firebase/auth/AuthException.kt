package br.com.codecacto.kmplib.firebase.auth

import br.com.codecacto.kmplib.validation.PasswordValidator
import br.com.codecacto.kmplib.core.locale.FactoryLocales
import br.com.codecacto.kmplib.core.locale.appLanguageTag

// Erro NEUTRO de autenticação (2.291.0). Morava no `kmplib-firebase`, junto do `AuthRepository`
// do Firebase, e era só por ele (mais `IAuthRepository`/`User`, que já moravam aqui) que o
// `kmplib-auth` — o own-auth — dependia do módulo Firebase inteiro. Essa dependência levava
// Firebase Auth/Storage/Remote Config a todo app com login, inclusive os que nunca configuram
// Firebase. O PACOTE ficou o mesmo para nenhum import quebrar (`kmplib-firebase` continua
// expondo-o via `api(kmplib-core)`), e o `AuthRepository` do Firebase segue lançando estes tipos.

/**
 * Exceções de autenticação — comuns ao own-auth (`EmailPasswordAuthRepository`) e ao Firebase
 * (`AuthRepository`).
 *
 * A [message] sai no **idioma da tela** (2.404.0; pt-BR, en, es, pt-PT) e é resolvida a cada leitura:
 * os tipos são objetos únicos do processo, e a pessoa pode trocar o idioma do aparelho com o app aberto.
 * O app que mostra `e.message` não muda nada. [UnknownError] continua com o texto de quem o criou.
 *
 * Compare pelo **tipo** (`is AuthException.InvalidCredentials`), nunca pelo texto.
 */
sealed class AuthException(message: String) : Exception(message) {
    override val message: String? get() = authExceptionText(this)

    data object InvalidEmail : AuthException("InvalidEmail")
    data object InvalidCredentials : AuthException("InvalidCredentials")
    data object UserNotFound : AuthException("UserNotFound")
    data object EmailAlreadyInUse : AuthException("EmailAlreadyInUse")
    data object WeakPassword : AuthException("WeakPassword")
    data object TooManyRequests : AuthException("TooManyRequests")
    data object NetworkError : AuthException("NetworkError")
    data object RequiresRecentLogin : AuthException("RequiresRecentLogin")
    data object NotAuthenticated : AuthException("NotAuthenticated")
    data class UnknownError(override val message: String) : AuthException(message)
}

/**
 * A frase de [error] para a tela (2.404.0), no idioma [languageTag] (default: o da tela). É a mesma da
 * `error.message`; sirva-se dela quando precisar de um idioma específico. [AuthException.UnknownError]
 * devolve o texto que carrega.
 */
fun authExceptionText(error: AuthException, languageTag: String = appLanguageTag()): String {
    val language = FactoryLocales.match(languageTag)
    fun pick(ptBr: String, en: String, es: String, ptPt: String): String = when (language) {
        FactoryLocales.EN -> en
        FactoryLocales.ES -> es
        FactoryLocales.PT_PT -> ptPt
        else -> ptBr
    }
    return when (error) {
        AuthException.InvalidEmail -> pick(
            "Email inválido",
            "Invalid email",
            "Correo electrónico no válido",
            "E-mail inválido",
        )
        AuthException.InvalidCredentials -> pick(
            "Email ou senha incorretos",
            "Incorrect email or password",
            "Correo electrónico o contraseña incorrectos",
            "E-mail ou palavra-passe incorretos",
        )
        AuthException.UserNotFound -> pick(
            "Usuário não encontrado",
            "User not found",
            "Usuario no encontrado",
            "Utilizador não encontrado",
        )
        AuthException.EmailAlreadyInUse -> pick(
            "Este email já está em uso",
            "This email is already in use",
            "Este correo electrónico ya está en uso",
            "Este e-mail já está a ser utilizado",
        )
        AuthException.WeakPassword -> pick(
            "Senha muito fraca. Use pelo menos ${PasswordValidator.DEFAULT_MIN_LENGTH} caracteres",
            "Password is too weak. Use at least ${PasswordValidator.DEFAULT_MIN_LENGTH} characters",
            "La contraseña es muy débil. Use al menos ${PasswordValidator.DEFAULT_MIN_LENGTH} caracteres",
            "Palavra-passe demasiado fraca. Use pelo menos ${PasswordValidator.DEFAULT_MIN_LENGTH} caracteres",
        )
        AuthException.TooManyRequests -> pick(
            "Muitas tentativas. Tente novamente mais tarde",
            "Too many attempts. Try again later",
            "Demasiados intentos. Inténtelo de nuevo más tarde",
            "Demasiadas tentativas. Tente novamente mais tarde",
        )
        AuthException.NetworkError -> pick(
            "Erro de conexão. Verifique sua internet",
            "Connection error. Check your internet",
            "Error de conexión. Verifique su internet",
            "Erro de ligação. Verifique a sua internet",
        )
        AuthException.RequiresRecentLogin -> pick(
            "Por segurança, faça login novamente",
            "For your security, sign in again",
            "Por seguridad, inicie sesión de nuevo",
            "Por segurança, inicie sessão novamente",
        )
        AuthException.NotAuthenticated -> pick(
            "Usuário não autenticado",
            "You are not signed in",
            "No ha iniciado sesión",
            "Não tem sessão iniciada",
        )
        is AuthException.UnknownError -> error.message
    }
}

/** O texto da falha sem explicação, no idioma [languageTag] (2.404.0) — para montar um [AuthException.UnknownError]. */
fun authUnknownErrorText(languageTag: String = appLanguageTag()): String =
    when (FactoryLocales.match(languageTag)) {
        FactoryLocales.EN -> "Something went wrong. Try again."
        FactoryLocales.ES -> "Algo salió mal. Inténtelo de nuevo."
        FactoryLocales.PT_PT -> "Algo correu mal. Tente novamente."
        else -> "Algo deu errado. Tente novamente."
    }
