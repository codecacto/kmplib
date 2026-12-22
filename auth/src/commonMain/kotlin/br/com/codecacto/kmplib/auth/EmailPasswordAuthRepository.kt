package br.com.codecacto.kmplib.auth

import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.firebase.auth.AuthException
import br.com.codecacto.kmplib.firebase.auth.authUnknownErrorText
import br.com.codecacto.kmplib.firebase.auth.IAuthRepository
import br.com.codecacto.kmplib.firebase.auth.User
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Implementação own-auth do [IAuthRepository] — e-mail + senha contra o backend REST próprio (sem
 * Firebase). É **aditiva**: um `IAuthRepository` a mais ao lado do `AuthRepository` (Firebase); o app
 * escolhe qual bindar no Koin (ver [AuthProvider]/[ownAuth]). Nenhum app Firebase é afetado.
 *
 * Também implementa [OwnAuthService] (registro com termos + reset por token do convite) e
 * [OwnAuthSocialService] (Google/Apple via `POST /auth/social`, desde a 2.98.0).
 *
 * ### currentUser a partir do `sub` + `GET /me`
 * O JWT próprio carrega só `sub` (id da conta) e o login devolve só tokens. O [User] é remontado da
 * [OwnAuthSession]: `id = accountId` (o `sub` decodificado), `email`/`displayName` capturados no
 * login/registro e `providerId` da origem do login. **Desde a 2.229.0**, logo depois de cada login a
 * lib lê o `GET {authBasePath}/me` (o mesmo que a `createTokenStrategy` da weblib lê) e completa
 * nome, e-mail e **`username`** com o que o servidor tem — best-effort: se a leitura falhar, o login
 * segue valendo com o que já se sabia. Editar o próprio nome: [updateOwnProfile] (`PATCH /me`), que
 * também atende o `IAuthRepository.updateProfile(displayName)`.
 *
 * ### Operações não suportadas pelo backend (falham explicitamente, nunca em silêncio)
 * `deleteAccount`/`sendEmailVerification` e a foto do `updateProfile` não têm endpoint no
 * contrato own-auth atual → `Result.failure(AuthException.UnknownError)`. `changePassword` deixou
 * esta lista na 2.216.0 — ver [changeOwnPassword]. `signUpWithEmail` também
 * falha de propósito: registre por [OwnAuthService.register] (que exige `acceptedTerms`).
 *
 * ### Login social (2.98.0)
 * `signInWithGoogle`/`signInWithApple` **deixaram de falhar** — agora falam com `POST
 * {authBasePath}/social`. A API pública não mudou; mudou o corpo. Ver [OwnAuthSocialService] para o
 * fluxo completo (nonce do servidor → provider nativo → troca).
 */
class EmailPasswordAuthRepository(
    private val api: OwnAuthApi,
    private val tokenManager: OwnAuthTokenManager,
    /** Mensagens do app; `null` (default) = as da lib no idioma da tela (2.219.0). */
    private val texts: OwnAuthTexts? = null,
) : IAuthRepository, OwnAuthService, OwnAuthSocialService {

    private suspend fun t(): OwnAuthTexts = texts ?: loadOwnAuthTexts()

    override val currentUser: Flow<User?> = tokenManager.session.map { it?.toUser() }

    /** Ver a nota em `AuthRepository.isLoggedIn`: é estado, não evento — repetir `true` faz cada
     *  observador recarregar a tela de novo. */
    override val isLoggedIn: Flow<Boolean> =
        tokenManager.session.map { it != null }.distinctUntilChanged()

    override val currentUserSync: User? get() = tokenManager.session.value?.toUser()

    override val isLoggedInSync: Boolean get() = tokenManager.session.value != null

    // ---- Login / sessão --------------------------------------------------

    override suspend fun signInWithEmail(email: String, password: String): Result<User> =
        api.login(email, password).mapAndAdopt(email)

    override suspend fun signInWithPassword(identifier: String, password: String): Result<User> =
        api.login(identifier, password).mapAndAdopt(identifier, keepOwnAuthErrors = true)

    override suspend fun getIdToken(forceRefresh: Boolean): Result<String> {
        val token = tokenManager.accessToken(forceRefresh)
            ?: return Result.failure(AuthException.NotAuthenticated)
        return Result.success(token)
    }

    /**
     * Sai da conta: **primeiro o aparelho, depois o servidor** (2.304.1).
     *
     * 1. Numa só passada, sob a trava do estado e em `NonCancellable`, tira a sessão do cofre,
     *    publica o estado deslogado ([currentUser] emite `null`) e guarda o refresh token que estava
     *    valendo ([OwnAuthTokenManager.clearAndTake]). Nada aqui depende de rede.
     * 2. Só então revoga a família desse refresh no servidor — **best-effort**, com teto de
     *    [LOGOUT_REVOCATION_TIMEOUT_MILLIS] (5 s): rede fora, servidor lento ou erro não viram falha
     *    do "Sair", e o retorno nunca espera mais que isso.
     *
     * Até a 2.304.0 a ordem era a inversa: a limpeza esperava o `POST /logout`, e sem rede o "Sair"
     * ficava até 60 s girando (timeout de conexão + leitura) com a pessoa ainda "logada".
     *
     * ### Por que `withTimeoutOrNull` e não um escopo de aplicação
     * A lib não tem um escopo que viva mais que a tela e que seja do app — `GlobalScope` é
     * desaconselhado pela própria documentação do kotlinx.coroutines (sem dono, sem cancelamento,
     * sem tratamento de erro), e exigir um `CoroutineScope` injetado mudaria o construtor de todo app.
     * Com o teto curto, a revogação continua dentro da concorrência estruturada de quem chamou, e o
     * custo é no máximo 5 s de retorno — sem afetar a UI, que já reagiu ao `null` do passo 1. Se a
     * tela for cancelada durante a revogação, só a revogação se perde: o aparelho já está limpo, e o
     * refresh que ficou vivo no servidor expira sozinho e não existe mais em lugar nenhum do aparelho.
     */
    override suspend fun signOut() {
        val previous = tokenManager.clearAndTake()
        val refreshToken = previous?.refreshToken?.takeIf { it.isNotBlank() } ?: return
        revokeQuietly(refreshToken)
    }

    /** `POST {auth}/logout` com teto curto; nunca lança (exceto o cancelamento de quem chamou). */
    private suspend fun revokeQuietly(refreshToken: String) {
        try {
            val result = withTimeoutOrNull(LOGOUT_REVOCATION_TIMEOUT_MILLIS) { api.logout(refreshToken) }
            when {
                result == null -> AppLogger.w(TAG, "Revogação no servidor passou do teto; sessão local já encerrada.")
                result.isFailure -> AppLogger.w(
                    TAG,
                    "Revogação no servidor falhou (${result.exceptionOrNull()?.let { it::class.simpleName }}); " +
                        "sessão local já encerrada.",
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLogger.w(TAG, "Revogação no servidor falhou (${e::class.simpleName}); sessão local já encerrada.")
        }
    }

    // ---- OwnAuthService --------------------------------------------------

    override suspend fun register(
        name: String,
        email: String,
        password: String,
        acceptedTerms: Boolean,
        phone: String?,
    ): Result<User> = register(name, email, password, acceptedTerms, phone, locale = null)

    override suspend fun register(
        name: String,
        email: String,
        password: String,
        acceptedTerms: Boolean,
        phone: String?,
        locale: String?,
    ): Result<User> = register(name, email, password, acceptedTerms, phone, locale, idioma = null)

    override suspend fun register(
        name: String,
        email: String,
        password: String,
        acceptedTerms: Boolean,
        phone: String?,
        locale: String?,
        idioma: String?,
    ): Result<User> = api.register(name, email, password, acceptedTerms, phone, locale, idioma).mapAndAdopt(email, name)

    override suspend fun registerWithPassword(
        name: String,
        email: String,
        password: String,
        acceptedTerms: Boolean,
        phone: String?,
        locale: String?,
        idioma: String?,
    ): Result<User> =
        api.register(name, email, password, acceptedTerms, phone, locale, idioma)
            .mapAndAdopt(email, name, keepOwnAuthErrors = true)

    override suspend fun requestPasswordReset(email: String): Result<Unit> =
        api.requestPasswordReset(email).mapAuthError()

    override suspend fun confirmPasswordReset(token: String, newPassword: String): Result<Unit> =
        api.confirmPasswordReset(token, newPassword).mapAuthError()

    override suspend fun changeOwnPassword(
        currentPassword: String,
        newPassword: String,
    ): Result<PasswordChangeOutcome> {
        val sessao = tokenManager.session.value ?: tokenManager.restore()
            ?: return Result.failure(OwnAuthException.NotAuthenticated(t().sessionExpired))
        if (sessao.passwordChangeRequired) {
            // Senha temporária: o servidor só aceita a rota de primeiro acesso.
            return completeFirstAccess(newPassword).map { PasswordChangeOutcome.SessionRenewed(it) }
        }
        val token = tokenManager.accessToken()
            ?: return Result.failure(OwnAuthException.NotAuthenticated(t().sessionExpired))

        api.changePassword(currentPassword, newPassword, token).onFailure { erro ->
            if (!erro.isAmbiguousTransportFailure()) return Result.failure(erro)
            // Rede/5xx: o pedido pode ter chegado e a troca ter sido APLICADA — a resposta é que se
            // perdeu. Se foi, o servidor revogou o refresh desta sessão, e o app seguiria "logado"
            // num par morto. O refresh forçado responde a pergunta: rotacionou → a sessão está viva
            // e a troca não aconteceu (devolve o erro original); qualquer outra coisa → não dá para
            // afirmar que a sessão vale, e ela é encerrada (a pessoa entra de novo).
            val renovado = tokenManager.accessToken(forceRefresh = true)
            val atual = tokenManager.session.value
            when {
                // Rotacionou: a sessão está viva, logo a troca NÃO aconteceu.
                renovado != null && atual != null && atual.refreshToken != sessao.refreshToken ->
                    return Result.failure(erro)
                // Refresh recusado (o gerenciador já derrubou a sessão): a troca FOI aplicada —
                // segue o caminho da troca aceita, que tenta entrar de novo com a senha nova.
                atual == null -> return entrarDeNovo(sessao, newPassword)
                // Não deu para saber (rede ainda fora): a sessão não é confiável — encerra.
                else -> {
                    tokenManager.clear()
                    return Result.success(PasswordChangeOutcome.SignInRequired)
                }
            }
        }
        return entrarDeNovo(sessao, newPassword)
    }

    /**
     * Troca aceita: o servidor acabou de revogar o refresh desta sessão. Entrar de novo com a senha
     * nova é o que mantém a pessoa dentro do app.
     */
    private suspend fun entrarDeNovo(sessao: OwnAuthSession, newPassword: String): Result<PasswordChangeOutcome> {
        val identificador = sessao.email.trim()
        if (identificador.isNotEmpty()) {
            val renovada = api.login(identificador, newPassword).getOrNull()
            if (renovada != null) {
                tokenManager.adopt(
                    renovada, email = sessao.email, name = sessao.name,
                    providerId = sessao.providerId, username = sessao.username, createdAt = sessao.createdAt,
                )
                val usuario = tokenManager.session.value?.toUser()
                    ?: fallbackUser(sessao.email, sessao.name, sessao.providerId)
                return Result.success(PasswordChangeOutcome.SessionRenewed(usuario))
            }
        }
        // Sem como renovar: o par guardado já está morto no servidor. Encerrar agora evita que o
        // app siga "logado" até o próximo refresh e caia no login no meio de outra tarefa.
        tokenManager.clear()
        return Result.success(PasswordChangeOutcome.SignInRequired)
    }

    /** Falha em que o servidor pode ter aplicado a troca sem a resposta chegar: rede ou 5xx. */
    private fun Throwable.isAmbiguousTransportFailure(): Boolean =
        this is OwnAuthException.Network || (this is OwnAuthException.Server && code >= 500)

    override suspend fun completeFirstAccess(newPassword: String): Result<User> {
        val sessao = tokenManager.session.value ?: tokenManager.restore()
            ?: return Result.failure(OwnAuthException.NotAuthenticated(t().sessionExpired))
        val token = tokenManager.accessToken()
            ?: return Result.failure(OwnAuthException.NotAuthenticated(t().sessionExpired))
        val tokens = api.firstAccessPasswordChange(newPassword, token).getOrElse { return Result.failure(it) }
        tokenManager.adopt(
            tokens, email = sessao.email, name = sessao.name,
            providerId = sessao.providerId, username = sessao.username, createdAt = sessao.createdAt,
        )
        // Na sessão restrita o `/me` omitia e-mail e usuário; agora, com a senha própria, vêm.
        syncProfileQuietly()
        return Result.success(
            tokenManager.session.value?.toUser() ?: fallbackUser(sessao.email, sessao.name, sessao.providerId),
        )
    }

    // ---- Perfil (2.229.0) ------------------------------------------------

    override suspend fun updateOwnProfile(name: String?, username: String?): Result<User> {
        if (name == null && username == null) {
            // Sem ida ao servidor: o `{}` só voltaria o mesmo 400.
            return Result.failure(
                OwnAuthException.ProfileRejected(
                    message = t().profileRejected,
                    code = 400,
                    serverCode = OwnAuthErrorCodes.NOTHING_TO_UPDATE,
                ),
            )
        }
        val token = tokenManager.accessToken()
            ?: return Result.failure(OwnAuthException.NotAuthenticated(t().sessionExpired))
        val perfil = api.updateMe(token, name = name, username = username).getOrElse { return Result.failure(it) }
        return adoptProfile(perfil)
    }

    override suspend fun refreshOwnProfile(): Result<User> {
        val token = tokenManager.accessToken()
            ?: return Result.failure(OwnAuthException.NotAuthenticated(t().sessionExpired))
        val perfil = api.me(token).getOrElse { return Result.failure(it) }
        return adoptProfile(perfil)
    }

    /** Grava o perfil do servidor na sessão e devolve o [User] resultante. */
    private suspend fun adoptProfile(perfil: OwnAuthProfile): Result<User> {
        // `null` = a sessão acabou (ou virou outra conta) enquanto a chamada estava em voo.
        val sessao = tokenManager.applyProfile(perfil)
            ?: return Result.failure(OwnAuthException.NotAuthenticated(t().sessionExpired))
        return Result.success(sessao.toUser())
    }

    /**
     * Lê o `/me` e mescla na sessão, **sem nunca falhar o fluxo que chamou**: um login aceito não
     * pode virar erro porque a leitura do perfil caiu (rede, backend sem a rota). O que já se sabia
     * continua valendo, e [refreshOwnProfile] tenta de novo quando a tela pedir.
     */
    private suspend fun syncProfileQuietly() {
        val token = tokenManager.session.value?.accessToken ?: return
        api.me(token)
            .onSuccess { tokenManager.applyProfile(it) }
            .onFailure { AppLogger.d(TAG, "Leitura do perfil após o login falhou (${it::class.simpleName})") }
    }

    /** `IAuthRepository.sendPasswordResetEmail` mapeia para `password/forgot` (mesma mecânica). */
    override suspend fun sendPasswordResetEmail(email: String): Result<Unit> =
        requestPasswordReset(email)

    // ---- OwnAuthSocialService (login social) -----------------------------

    /**
     * Nonce "em voo": o último emitido por [socialNonce] e ainda não consumido.
     *
     * Existe porque a assinatura `signInWithGoogle(idToken, accessToken)` — herdada do contrato
     * Firebase, e que os apps já consomem — **não tem campo para o nonce**, enquanto no fluxo Google
     * o nonce vai embutido *dentro* do `idToken` e o servidor precisa saber contra qual valor
     * comparar. Guardar o valor aqui é o que permite implementar social sem quebrar a API pública.
     * Quem controla o fluxo por completo deve usar [signInWithSocial], que recebe o nonce explícito.
     */
    private var pendingNonce: String? = null

    override suspend fun socialNonce(): Result<SocialNonce> =
        api.socialNonce()
            .onSuccess { pendingNonce = it.nonce.takeIf { n -> n.isNotBlank() } }
            .mapAuthError()

    override suspend fun signInWithSocial(
        provider: SocialProvider,
        idToken: String,
        nonce: String,
        name: String?,
        email: String?,
    ): Result<User> = api.social(provider, idToken, nonce, name, email)
        .onSuccess {
            // O nonce é de uso único no servidor; consumi-lo aqui impede que uma segunda tentativa
            // reaproveite, em silêncio, um valor que já foi gasto.
            pendingNonce = null
        }
        .mapAndAdopt(
            email = email.orEmpty(),
            name = name.orEmpty(),
            providerId = provider.userProviderId,
        )

    /**
     * O par do [signInWithSocial] no fluxo conduzido pelo backend: o código do *deep link* vira
     * sessão adotada, exatamente como no nativo.
     *
     * O `providerId` fica no default porque, aqui, quem sabe qual provedor a pessoa usou é o
     * **servidor** — o app só carregou um código opaco. Ele chega na sessão devolvida pelo backend.
     */
    override suspend fun signInWithSocialCode(code: String, codeVerifier: String): Result<User> =
        api.socialExchange(code, codeVerifier).mapAndAdopt(email = "")

    /**
     * Login com Google. **O parâmetro [accessToken] é IGNORADO de propósito** — access token não é
     * prova de identidade (qualquer app obtém um para o próprio projeto e o apresenta a um servidor
     * terceiro); só o `idToken` viaja para o backend.
     *
     * Usa o nonce emitido por [socialNonce]; sem ele, **falha explícito** em vez de inventar um
     * valor que o servidor recusaria com uma mensagem enganosa de credencial inválida.
     */
    override suspend fun signInWithGoogle(idToken: String, accessToken: String?): Result<User> {
        val nonce = pendingNonce
            ?: return Result.failure(AuthException.UnknownError(t().socialNonceMissing))
        return signInWithSocial(SocialProvider.GOOGLE, idToken, nonce)
    }

    /**
     * Login com Apple. O [nonce] é o valor **cru** devolvido por `AppleAuthProvider.signIn(nonce)`
     * (a Apple recebeu o SHA-256 dele) e deve ter saído de [socialNonce] — o servidor recusa nonce
     * que ele não emitiu.
     */
    override suspend fun signInWithApple(idToken: String, nonce: String): Result<User> =
        signInWithSocial(SocialProvider.APPLE, idToken, nonce)

    // ---- Não suportadas pelo backend own-auth ----------------------------

    override suspend fun signUpWithEmail(email: String, password: String, displayName: String?): Result<User> =
        unsupported("Cadastro own-auth exige aceite de termos — use OwnAuthService.register(...).")

    /**
     * Contrato do [IAuthRepository] (2.229.0 — antes falhava como "não suportado"): o nome vai para o
     * [updateOwnProfile] (`PATCH /me`). **Foto não tem endpoint** no own-auth: com [photoUrl] a
     * chamada falha inteira, antes de gravar qualquer coisa — gravar só o nome e dizer "ok" esconderia
     * que a foto não foi salva.
     *
     * Os erros viram [AuthException] e perdem o campo; para marcar o campo certo, use
     * [updateOwnProfile].
     */
    override suspend fun updateProfile(displayName: String?, photoUrl: String?): Result<Unit> {
        if (photoUrl != null) return Result.failure(AuthException.UnknownError(t().unsupported))
        return updateOwnProfile(name = displayName).map { }.mapAuthError()
    }

    /**
     * Contrato do [IAuthRepository] (2.216.0 — antes falhava como "não suportado"): delega ao
     * [changeOwnPassword] e devolve `Unit`. Se a sessão não pôde ser renovada, ela é encerrada e o
     * [currentUser] emite `null` — o app vai ao login pelo caminho que já observa.
     *
     * Os erros viram [AuthException] (o vocabulário deste contrato), e com isso perdem a frase do
     * servidor. Para marcar o campo certo com o motivo real, use [changeOwnPassword].
     */
    override suspend fun changePassword(currentPassword: String, newPassword: String): Result<Unit> =
        changeOwnPassword(currentPassword, newPassword).map { }.mapAuthError()

    override suspend fun deleteAccount(password: String?): Result<Unit> =
        Result.failure(AuthException.UnknownError(t().unsupported))

    override suspend fun sendEmailVerification(): Result<Unit> =
        Result.failure(AuthException.UnknownError(t().unsupported))

    // ---- Helpers ---------------------------------------------------------

    private suspend fun Result<OwnAuthTokens>.mapAndAdopt(
        email: String,
        name: String = "",
        providerId: String = OwnAuthSession.DEFAULT_PROVIDER_ID,
        /** `true` = a falha sai como veio do [OwnAuthApi] ([OwnAuthException] tipada, 2.366.0). */
        keepOwnAuthErrors: Boolean = false,
    ): Result<User> =
        fold(
            onSuccess = { tokens ->
                tokenManager.adopt(tokens, email = email, name = name, providerId = providerId)
                // O login só devolve tokens; nome e usuário vêm do `/me` (best-effort).
                syncProfileQuietly()
                Result.success(
                    tokenManager.session.value?.toUser() ?: fallbackUser(email, name, providerId)
                )
            },
            onFailure = { Result.failure(if (keepOwnAuthErrors) it else it.toAuthException()) },
        )

    private fun <T> Result<T>.mapAuthError(): Result<T> =
        fold(onSuccess = { Result.success(it) }, onFailure = { Result.failure(it.toAuthException()) })

    private fun <T> unsupported(message: String): Result<T> =
        Result.failure(AuthException.UnknownError(message))

    private fun fallbackUser(
        email: String,
        name: String,
        providerId: String = OwnAuthSession.DEFAULT_PROVIDER_ID,
    ) = User(id = "", email = email, displayName = name.ifBlank { null }, providerId = providerId)

    private fun OwnAuthSession.toUser(): User = User(
        id = accountId,
        email = email,
        displayName = name.ifBlank { null },
        photoUrl = null,
        isEmailVerified = false,
        // A ORIGEM do login vem da sessão, não é mais fixa em "password" — é o que faz
        // `user.isGoogleProvider`/`isAppleProvider` responderem a verdade no own-auth.
        providerId = providerId,
        username = username,
        createdAt = createdAt,
    )

    /** Converte a [OwnAuthException] tipada para a [AuthException] canônica que os apps já tratam. */
    private fun Throwable.toAuthException(): AuthException = when (this) {
        is AuthException -> this
        is OwnAuthException -> when (this) {
            is OwnAuthException.InvalidCredentials, is OwnAuthException.NotAuthenticated ->
                AuthException.InvalidCredentials
            // 409 que não é do e-mail (usuário, corrida no cadastro) não pode dizer "e-mail em uso".
            is OwnAuthException.EmailAlreadyInUse ->
                if (isEmailConflict) AuthException.EmailAlreadyInUse else AuthException.UnknownError(message)
            is OwnAuthException.WeakPassword -> AuthException.WeakPassword
            is OwnAuthException.TooManyRequests -> AuthException.TooManyRequests
            is OwnAuthException.Network -> AuthException.NetworkError
            else -> AuthException.UnknownError(message)
        }
        else -> AuthException.UnknownError(message ?: authUnknownErrorText())
    }

    companion object {
        private const val TAG = "EmailPasswordAuthRepository"

        /** Teto da revogação no servidor durante o [signOut] (2.304.1). */
        const val LOGOUT_REVOCATION_TIMEOUT_MILLIS: Long = 5_000L
    }
}
