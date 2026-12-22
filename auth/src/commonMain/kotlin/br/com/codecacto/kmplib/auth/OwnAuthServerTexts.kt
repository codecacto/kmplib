package br.com.codecacto.kmplib.auth

import br.com.codecacto.kmplib.core.locale.FactoryLocales
import br.com.codecacto.kmplib.core.locale.appLanguageTag

// O texto dos `code` padrão da backlib-auth-local nos 4 idiomas da fábrica (2.404.0). O servidor
// responde só em português: quem traduz é o app, pelo código. Fica em Kotlin, e não nos recursos,
// porque as exceções montam a frase no construtor, fora de corrotina.

/** Uma frase nos 4 idiomas. */
private class ServerText(val ptBr: String, val en: String, val es: String, val ptPt: String) {
    fun forTag(languageTag: String): String = when (FactoryLocales.match(languageTag)) {
        FactoryLocales.EN -> en
        FactoryLocales.ES -> es
        FactoryLocales.PT_PT -> ptPt
        else -> ptBr
    }
}

/**
 * A frase da lib para o [code] do servidor, no idioma [languageTag] (default: o da tela) — `null` se o
 * código não é um dos padrão da backlib-auth-local (aí vale a frase do servidor). Compara sem caixa.
 *
 * Código do SEU backend: traduza no app e passe em [OwnAuthConfig.codeMessage] (login, cadastro,
 * perfil) ou em `AccountPendingDeletionTexts.codeMessage` (conta com exclusão pendente).
 */
fun ownAuthServerText(code: String?, languageTag: String = appLanguageTag()): String? =
    code?.trim()?.uppercase()?.let { serverTextsByCode[it] }?.forTag(languageTag)

/**
 * A frase para [phrase], que o servidor mandou SEM código próprio (`VALIDATION_ERROR` da backlib): em
 * pt-BR é ela mesma; nos outros idiomas, a tradução das frases conhecidas, preservando o mínimo de
 * caracteres da senha. Frase desconhecida volta como veio.
 */
internal fun translateServerPhrase(phrase: String, languageTag: String): String {
    val language = FactoryLocales.match(languageTag)
    if (language == FactoryLocales.PT_BR) return phrase
    val limpa = phrase.trim()
    passwordMinimum.matchEntire(limpa)?.let { achado ->
        val minimo = achado.groupValues[1]
        return when (language) {
            FactoryLocales.EN -> "The password must have at least $minimo characters."
            FactoryLocales.ES -> "La contraseña debe tener al menos $minimo caracteres."
            else -> "A palavra-passe deve ter pelo menos $minimo caracteres."
        }
    }
    return phrasesWithoutCode.firstOrNull { (inicio, _) -> limpa.startsWith(inicio, ignoreCase = true) }
        ?.second?.forTag(language) ?: phrase
}

/** Códigos de 503 que não dizem nada além do status: a frase deles não vai para a tela. */
private val genericServerCodes: Set<String> = setOf("SERVICE_UNAVAILABLE", "INTERNAL_ERROR", "INTERNAL", "ERROR")

/**
 * `true` quando [code] num **503** é uma recusa escrita para a pessoa (ex.: `EMAIL_SEND_FAILED`: nada foi
 * gravado). Sem código próprio, ou em qualquer outro 5xx, a mensagem pode ser vazamento interno.
 */
internal fun isExplained503(httpCode: Int, code: String?): Boolean =
    httpCode == 503 && !code.isNullOrBlank() && code.trim().uppercase() !in genericServerCodes

private val passwordMinimum = Regex("A senha deve ter ao menos (\\d{1,3}) caracteres\\.?", RegexOption.IGNORE_CASE)

private val signupFailed = ServerText(
    ptBr = "Não foi possível concluir o cadastro. Tente de novo.",
    en = "Couldn't complete the sign-up. Try again.",
    es = "No se pudo completar el registro. Inténtelo de nuevo.",
    ptPt = "Não foi possível concluir o registo. Tente novamente.",
)

private val emailTaken = ServerText(
    ptBr = "Este e-mail já está em uso.",
    en = "This email is already in use.",
    es = "Este correo electrónico ya está en uso.",
    ptPt = "Este e-mail já está a ser utilizado.",
)

private val emailInvalid = ServerText(
    ptBr = "E-mail inválido.",
    en = "Invalid email.",
    es = "Correo electrónico no válido.",
    ptPt = "E-mail inválido.",
)

private val samePassword = ServerText(
    ptBr = "A nova senha deve ser diferente da atual.",
    en = "The new password must be different from the current one.",
    es = "La nueva contraseña debe ser distinta de la actual.",
    ptPt = "A nova palavra-passe deve ser diferente da atual.",
)

private val serverTextsByCode: Map<String, ServerText> = mapOf(
    // ---- cadastro
    OwnAuthErrorCodes.EMAIL_TAKEN to emailTaken,
    OwnAuthErrorCodes.USERNAME_TAKEN to ServerText(
        ptBr = "Este nome de usuário já está em uso",
        en = "This username is already in use",
        es = "Este nombre de usuario ya está en uso",
        ptPt = "Este nome de utilizador já está a ser utilizado",
    ),
    OwnAuthErrorCodes.CADASTRO_INDISPONIVEL to signupFailed,
    // ---- perfil e sessão
    OwnAuthErrorCodes.NOTHING_TO_UPDATE to ServerText(
        ptBr = "Informe o que deseja alterar",
        en = "Enter what you want to change",
        es = "Indique qué desea cambiar",
        ptPt = "Indique o que pretende alterar",
    ),
    OwnAuthErrorCodes.USERNAME_CHANGE_DISABLED to ServerText(
        ptBr = "O nome de usuário não pode ser alterado",
        en = "The username can't be changed",
        es = "El nombre de usuario no se puede cambiar",
        ptPt = "O nome de utilizador não pode ser alterado",
    ),
    OwnAuthErrorCodes.PASSWORD_CHANGE_REQUIRED to ServerText(
        ptBr = "Defina uma nova senha para continuar.",
        en = "Set a new password to continue.",
        es = "Defina una nueva contraseña para continuar.",
        ptPt = "Defina uma nova palavra-passe para continuar.",
    ),
    OwnAuthErrorCodes.ACCOUNT_PROTECTED to ServerText(
        ptBr = "Esta conta não pode ser alterada.",
        en = "This account can't be changed.",
        es = "Esta cuenta no se puede modificar.",
        ptPt = "Esta conta não pode ser alterada.",
    ),
    OwnAuthErrorCodes.DELEGATED_SESSION_FORBIDDEN to ServerText(
        ptBr = "Esta ação não está disponível nesta sessão.",
        en = "This action isn't available in this session.",
        es = "Esta acción no está disponible en esta sesión.",
        ptPt = "Esta ação não está disponível nesta sessão.",
    ),
    "REAUTH_REQUIRED" to ServerText(
        ptBr = "Confirme sua identidade para continuar.",
        en = "Confirm your identity to continue.",
        es = "Confirme su identidad para continuar.",
        ptPt = "Confirme a sua identidade para continuar.",
    ),
    // ---- login social
    OwnAuthErrorCodes.SIGNUP_RACE to ServerText(
        ptBr = "Não foi possível concluir o login. Tente de novo.",
        en = "Couldn't complete the sign-in. Try again.",
        es = "No se pudo completar el inicio de sesión. Inténtelo de nuevo.",
        ptPt = "Não foi possível concluir o início de sessão. Tente novamente.",
    ),
    OwnAuthErrorCodes.EMAIL_ALREADY_REGISTERED to ServerText(
        ptBr = "Já existe uma conta com este e-mail. Entre com e-mail e senha para continuar.",
        en = "There is already an account with this email. Sign in with email and password to continue.",
        es = "Ya existe una cuenta con este correo electrónico. Inicie sesión con correo y contraseña para continuar.",
        ptPt = "Já existe uma conta com este e-mail. Inicie sessão com e-mail e palavra-passe para continuar.",
    ),
    OwnAuthErrorCodes.REGISTRATION_DISABLED to ServerText(
        ptBr = "Cadastro não disponível. Solicite acesso ao administrador do sistema.",
        en = "Sign-up isn't available. Ask the system administrator for access.",
        es = "El registro no está disponible. Solicite acceso al administrador del sistema.",
        ptPt = "Registo não disponível. Peça acesso ao administrador do sistema.",
    ),
    "SOCIAL_IDENTITY_NOT_LINKED" to ServerText(
        ptBr = "Esta conta não entra por este provedor. Confirme com a senha.",
        en = "This account doesn't sign in with this provider. Confirm with your password.",
        es = "Esta cuenta no inicia sesión con este proveedor. Confirme con la contraseña.",
        ptPt = "Esta conta não inicia sessão com este fornecedor. Confirme com a palavra-passe.",
    ),
    "SOCIAL_DIRECT_EXCHANGE_DISABLED" to ServerText(
        ptBr = "Este provedor entra só pelo login no navegador.",
        en = "This provider only works through browser sign-in.",
        es = "Este proveedor solo funciona con el inicio de sesión en el navegador.",
        ptPt = "Este fornecedor só funciona com o início de sessão no navegador.",
    ),
    // ---- segundo fator
    OwnAuthErrorCodes.MFA_REQUIRED to ServerText(
        ptBr = "Conclua a verificação em duas etapas para continuar.",
        en = "Complete two-step verification to continue.",
        es = "Complete la verificación en dos pasos para continuar.",
        ptPt = "Conclua a verificação em dois passos para continuar.",
    ),
    OwnAuthErrorCodes.MFA_INVALID to ServerText(
        ptBr = "Código inválido",
        en = "Invalid code",
        es = "Código no válido",
        ptPt = "Código inválido",
    ),
    OwnAuthErrorCodes.MFA_CHALLENGE_INVALID to ServerText(
        ptBr = "Sessão de verificação expirada. Entre novamente.",
        en = "Verification session expired. Sign in again.",
        es = "La sesión de verificación expiró. Inicie sesión de nuevo.",
        ptPt = "A sessão de verificação expirou. Inicie sessão novamente.",
    ),
    "MFA_NOT_ENROLLED" to ServerText(
        ptBr = "O segundo fator ainda não foi cadastrado nesta conta.",
        en = "Two-step verification isn't set up on this account yet.",
        es = "La verificación en dos pasos aún no está configurada en esta cuenta.",
        ptPt = "A verificação em dois passos ainda não está configurada nesta conta.",
    ),
    "MFA_ALREADY_ENROLLED" to ServerText(
        ptBr = "O segundo fator já está cadastrado nesta conta.",
        en = "Two-step verification is already set up on this account.",
        es = "La verificación en dos pasos ya está configurada en esta cuenta.",
        ptPt = "A verificação em dois passos já está configurada nesta conta.",
    ),
    "MFA_NOT_CONFIGURED" to ServerText(
        ptBr = "Segundo fator não configurado",
        en = "Two-step verification isn't available",
        es = "La verificación en dos pasos no está disponible",
        ptPt = "A verificação em dois passos não está disponível",
    ),
    "MFA_SESSION_REQUIRED" to ServerText(
        ptBr = "Entre com o segundo fator para gerar novos códigos.",
        en = "Sign in with two-step verification to generate new codes.",
        es = "Inicie sesión con la verificación en dos pasos para generar códigos nuevos.",
        ptPt = "Inicie sessão com a verificação em dois passos para gerar novos códigos.",
    ),
    // ---- exclusão de conta e código por e-mail
    // Neutra de propósito: a palavra é EXCLUIR na exclusão e ZERAR no "Começar do zero", com o mesmo código.
    OwnAuthErrorCodes.CONFIRMATION_REQUIRED to ServerText(
        ptBr = "Digite a palavra de confirmação para continuar.",
        en = "Type the confirmation word to continue.",
        es = "Escriba la palabra de confirmación para continuar.",
        ptPt = "Escreva a palavra de confirmação para continuar.",
    ),
    OwnAuthErrorCodes.ACCOUNT_PENDING_DELETION to ServerText(
        ptBr = "Esta conta tem exclusão agendada. Restaure a conta para continuar usando.",
        en = "This account is scheduled for deletion. Restore it to keep using it.",
        es = "Esta cuenta tiene la eliminación programada. Restáurela para seguir usándola.",
        ptPt = "Esta conta tem a eliminação agendada. Restaure-a para continuar a utilizá-la.",
    ),
    OwnAuthErrorCodes.ACCOUNT_DELETION_NOT_PENDING to ServerText(
        ptBr = "Esta conta não tem exclusão pendente.",
        en = "This account has no pending deletion.",
        es = "Esta cuenta no tiene una eliminación pendiente.",
        ptPt = "Esta conta não tem uma eliminação pendente.",
    ),
    "EMAIL_CODE_REQUIRED" to ServerText(
        ptBr = "Digite o código que enviamos por e-mail.",
        en = "Enter the code we sent by email.",
        es = "Escriba el código que enviamos por correo.",
        ptPt = "Introduza o código que enviámos por e-mail.",
    ),
    "EMAIL_CODE_INVALID" to ServerText(
        ptBr = "Código incorreto. Confira o e-mail e tente de novo.",
        en = "Wrong code. Check the email and try again.",
        es = "Código incorrecto. Revise el correo e inténtelo de nuevo.",
        ptPt = "Código incorreto. Verifique o e-mail e tente novamente.",
    ),
    "EMAIL_CODE_EXPIRED" to ServerText(
        ptBr = "O código expirou. Peça um novo.",
        en = "This code has expired. Request a new one.",
        es = "Este código venció. Pida otro.",
        ptPt = "Este código expirou. Peça outro.",
    ),
    "EMAIL_CODE_LOCKED" to ServerText(
        ptBr = "Muitas tentativas erradas. Peça um novo código.",
        en = "Too many wrong attempts. Request a new code.",
        es = "Demasiados intentos incorrectos. Pida un código nuevo.",
        ptPt = "Demasiadas tentativas erradas. Peça um novo código.",
    ),
    "EMAIL_CODE_RATE_LIMITED" to ServerText(
        ptBr = "Aguarde para pedir outro código.",
        en = "Wait before requesting another code.",
        es = "Espere para pedir otro código.",
        ptPt = "Aguarde para pedir outro código.",
    ),
    "EMAIL_REQUIRED" to ServerText(
        ptBr = "Cadastre um e-mail na sua conta para receber o código de confirmação.",
        en = "Add an email to your account to receive the confirmation code.",
        es = "Registre un correo electrónico en su cuenta para recibir el código de confirmación.",
        ptPt = "Registe um e-mail na sua conta para receber o código de confirmação.",
    ),
    OwnAuthErrorCodes.EMAIL_SEND_FAILED to ServerText(
        ptBr = "Não conseguimos enviar o e-mail agora. Tente de novo em instantes.",
        en = "We couldn't send the email right now. Try again in a moment.",
        es = "No pudimos enviar el correo ahora. Inténtelo de nuevo en unos instantes.",
        ptPt = "Não conseguimos enviar o e-mail agora. Tente novamente dentro de instantes.",
    ),
)

/** Começo da frase (sem caixa) → texto. A ordem importa: a primeira que casa vence. */
private val phrasesWithoutCode: List<Pair<String, ServerText>> = listOf(
    "E-mail inválido" to emailInvalid,
    "E-mail muito longo" to emailInvalid,
    "É necessário aceitar os Termos" to ServerText(
        ptBr = "É necessário aceitar os Termos e a Privacidade.",
        en = "You must accept the Terms and the Privacy Policy.",
        es = "Debe aceptar los Términos y la Política de Privacidad.",
        ptPt = "É necessário aceitar os Termos e a Privacidade.",
    ),
    "Telefone muito longo" to ServerText(
        ptBr = "Telefone muito longo.",
        en = "The phone number is too long.",
        es = "El teléfono es demasiado largo.",
        ptPt = "O telefone é demasiado longo.",
    ),
    "Nome é obrigatório" to ServerText(
        ptBr = "Nome é obrigatório.",
        en = "Name is required.",
        es = "El nombre es obligatorio.",
        ptPt = "O nome é obrigatório.",
    ),
    "Nome muito longo" to ServerText(
        ptBr = "Nome muito longo.",
        en = "The name is too long.",
        es = "El nombre es demasiado largo.",
        ptPt = "O nome é demasiado longo.",
    ),
    "Usuário é obrigatório" to ServerText(
        ptBr = "Usuário é obrigatório.",
        en = "Username is required.",
        es = "El nombre de usuario es obligatorio.",
        ptPt = "O nome de utilizador é obrigatório.",
    ),
    "Usuário deve ter de 3 a 32 caracteres" to ServerText(
        ptBr = "Usuário deve ter de 3 a 32 caracteres, usando apenas letras, números, ponto, hífen ou sublinhado.",
        en = "The username must have 3 to 32 characters, using only letters, numbers, dots, hyphens or underscores.",
        es = "El nombre de usuario debe tener de 3 a 32 caracteres y usar solo letras, números, punto, guion o guion bajo.",
        ptPt = "O nome de utilizador deve ter de 3 a 32 caracteres, usando apenas letras, números, ponto, hífen ou sublinhado.",
    ),
    "A nova senha deve ser diferente da atual" to samePassword,
    "Escolha uma senha diferente da atual" to samePassword,
    "Escolha uma senha diferente da temporária" to ServerText(
        ptBr = "Escolha uma senha diferente da temporária.",
        en = "Choose a password different from the temporary one.",
        es = "Elija una contraseña distinta de la temporal.",
        ptPt = "Escolha uma palavra-passe diferente da temporária.",
    ),
    "Link de redefinição inválido ou expirado" to ServerText(
        ptBr = "Link de redefinição inválido ou expirado. Solicite um novo.",
        en = "Invalid or expired reset link. Request a new one.",
        es = "El enlace no es válido o ha caducado. Solicite uno nuevo.",
        ptPt = "Ligação inválida ou expirada. Peça uma nova.",
    ),
)
