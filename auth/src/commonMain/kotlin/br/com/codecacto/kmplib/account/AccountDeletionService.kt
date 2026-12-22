package br.com.codecacto.kmplib.account

import br.com.codecacto.kmplib.core.network.ReauthRequiredException
import br.com.codecacto.kmplib.core.storage.AccountLocalDataPurger
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.firebase.auth.AuthException
import br.com.codecacto.kmplib.firebase.auth.IAuthRepository
import br.com.codecacto.kmplib.platform.clearCameraCaptureFiles
import br.com.codecacto.kmplib.platform.clearKmpLibTemporaryFiles
import br.com.codecacto.kmplib.sync.rest.DomainApiClient
import br.com.codecacto.kmplib.sync.rest.DomainResult
import br.com.codecacto.kmplib.ui.components.clearPrivatePhotoMemoryCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Serviço de **direito ao esquecimento + portabilidade (LGPD/GDPR)** — exclusão de todos os dados
 * do usuário e da conta de autenticação, e exportação dos dados.
 *
 * Padrão canônico da Onda 3 (migração Firestore → backend central): o wipe é **atômico
 * server-side** via `DELETE {dataPath}` (o backend deriva o `tenant = uid` do Firebase ID token e
 * apaga tudo — entidades + blobs — numa transação). O cliente **não** apaga documento por documento
 * nem depende de Rules. Promovido para a kmplib por ser praticamente idêntico em ≥3 apps
 * (MinhaAgenda / MinhaOS / QuemMeDeve / Meu Plantão / MinhasHoras) — só mudavam os textos de log.
 *
 * **Ordem inegociável (segurança):**
 * 1. (**autenticado**) `DELETE {dataPath}` — apaga os dados; exige o Bearer válido, por isso vem antes.
 * 2. por **ÚLTIMO**, a **conta** de autenticação via [IAuthRepository.deleteAccount] (Firebase Auth).
 *
 * Se o wipe de **dados** falhar (rede/servidor), **aborta sem excluir a conta** — o usuário segue
 * logado e pode repetir. Se o wipe teve êxito mas `deleteAccount()` exigir re-login recente, falhar ou não
 * responder em 30 s, os dados pessoais já foram removidos (LGPD satisfeita) → [AccountDeletionResult.DataWipedAccountPending]
 * (resíduo benigno: só o registro de login vazio permanece).
 *
 * @param api cliente do backend de domínio `/v1` (Bearer = Firebase ID token).
 * @param auth repositório de autenticação (para a exclusão da conta por último).
 * @param dataPath rota do wipe atômico. Default `"/v1/me/data"`.
 * @param exportPath rota de exportação. Default `"/v1/me/export"`.
 * @param texts mensagens amigáveis (i18n; defaults pt-BR).
 * @param credencialSaiNoWipe **`true` em projeto own-auth** — ver o KDoc do parâmetro.
 * @param localData limpeza do que a conta deixou **no aparelho** — ver o KDoc do parâmetro.
 * @param clearSharedFiles apaga as cópias de compartilhamento e os temporários de PDF e impressão
 *   (`clearKmpLibTemporaryFiles`, 2.280.0) — ver o KDoc do parâmetro.
 *
 * ### Exclusão com carência de 30 dias (2.301.0)
 * Com [deletionRepository], a tela chama [scheduleAccountDeletion]: `DELETE {me}` PROGRAMA a exclusão
 * (conta bloqueada, dados guardados no servidor), a sessão local sai e o aparelho é limpo — a
 * credencial fica, porque é entrando de novo que a pessoa restaura (`AccountDeletionGate`).
 * [deleteAccountAndData] continua sendo o wipe imediato, para quem o usa.
 *
 * ### 3. O aparelho (2.217.0)
 * Dado o wipe no servidor, a conta ainda existia **no aparelho**: espelho do sync, outbox, fotos da
 * fila de upload e as cópias exportadas para compartilhar. Agora, depois do passo 2 — **qualquer**
 * que seja o resultado dele, porque os dados do servidor já saíram —, o serviço apaga as cópias de
 * compartilhamento e chama [AccountLocalDataPurger.purgeAccount]. Falha local **não** muda o
 * resultado (a exclusão no servidor aconteceu e não se desfaz); fica no log.
 *
 * ### Reautenticação recente (2.261.0)
 * Se o backend protege o wipe com `requireRecentAuth()` (backlib ≥ 0.151.0), a resposta 401
 * `REAUTH_REQUIRED` vira `Result.failure(ReauthRequiredException)` — **nada foi apagado e a sessão
 * continua**. Chame pelo `RecentAuthCoordinator.withRecentAuth { deleteAccountAndData(…) }` (ou pelo
 * `RecentAuthHost` na tela), que pede a senha, confere a conta e repete uma vez.
 *
 * ### Conta nomeada e motor segurado (2.218.0)
 * - A conta a limpar é capturada ([AccountLocalDataPurger.activeAccountId]) **antes** do wipe e
 *   passada explicitamente. Até a 2.217.0 a limpeza lia o escopo do espelho **depois** do
 *   `signOut` — e o app que liga o escopo à sessão já o tinha trocado para "sem conta": apagava o
 *   bucket errado e reportava `failures = 0`.
 * - Tudo, do `DELETE` no servidor ao fim da limpeza local, roda dentro de
 *   [AccountLocalDataPurger.withSyncPaused]. Sem isso, um ciclo de sync entre o wipe e a limpeza
 *   subia a outbox e **recriava no servidor** dado da conta recém-apagada (o access token ainda
 *   vale). Wipe que falha solta o motor sem ter apagado nada.
 */
class AccountDeletionService(
    private val api: DomainApiClient,
    private val auth: IAuthRepository,
    private val dataPath: String = DEFAULT_DATA_PATH,
    private val exportPath: String = DEFAULT_EXPORT_PATH,
    private val texts: AccountDeletionTexts = AccountDeletionTexts(),
    /**
     * **A credencial de login já sai no próprio wipe?** `true` em projeto **own-auth**
     * (`backlib-auth-local`), onde a senha mora na MESMA base que o `DELETE {dataPath}` apaga —
     * então não há segundo passo a dar: o serviço só encerra a sessão local e devolve
     * [AccountDeletionResult.Completed].
     *
     * Existe porque o default (`false`, Firebase) **mente em own-auth**: o
     * [IAuthRepository.deleteAccount] do `EmailPasswordAuthRepository` responde
     * `UnsupportedOperation` — de propósito, já que não há IdP externo a chamar —, e o serviço
     * traduzia essa recusa em [AccountDeletionResult.DataWipedAccountPending], fazendo o app dizer
     * *"entre novamente para remover o login"* de um login que **já não existe**. A pessoa
     * apagava a conta e saía achando que sobrou alguma coisa.
     */
    private val credencialSaiNoWipe: Boolean = false,
    /**
     * **Quem apaga o que a conta deixou no aparelho** (2.217.0). Em app com sync, passe o
     * `SyncAccountDataPurger` (kmplib-sync) com as filas de upload: sem ele o espelho, a outbox e as
     * fotos pendentes da conta excluída **ficam no disco**. `null` = app sem dado local da conta.
     *
     * A conta é capturada antes do wipe (não importa se o app troca o escopo no `signOut`); sem
     * titular declarado no espelho, a limpeza local é **recusada** e registrada como erro — o wipe
     * no servidor segue normalmente.
     */
    private val localData: AccountLocalDataPurger? = null,
    /**
     * Apaga, depois do wipe, **todas** as cópias que o `ShareHandler` materializou para compartilhar
     * (PDF/imagem exportados da conta). Default `true`.
     */
    private val clearSharedFiles: Boolean = true,
    /**
     * Nome do campo do corpo que leva a confirmação digitada (2.221.0). Default `"confirmacao"` —
     * o contrato `{"confirmacao": "EXCLUIR"}` dos backends que conferem, no SERVIDOR, a palavra
     * que a tela exige digitar. Só é usado quando [deleteAccountAndData] recebe `confirmation`.
     */
    private val confirmationField: String = DEFAULT_CONFIRMATION_FIELD,
    /**
     * **Exclusão com carência de 30 dias** (2.301.0) — as rotas `DELETE {me}` /
     * `GET {me}/deletion` / `POST {me}/deletion/restore`. Com ele, a tela chama
     * [scheduleAccountDeletion] em vez de [deleteAccountAndData]. `null` = só o wipe imediato.
     */
    private val deletionRepository: AccountDeletionRepository? = null,
    /** O estado que o `AccountDeletionGate` lê — limpo ao sair depois do pedido. */
    private val deletionState: AccountDeletionState = AccountDeletionState.Shared,
) {

    /**
     * **Programa a exclusão da conta** com carência de 30 dias (2.301.0) e encerra a sessão.
     *
     * 1. (**autenticado**) `DELETE {me}` com a [confirmation] digitada no corpo → 202: a conta fica
     *    bloqueada e os dados guardados no servidor; entrando de novo dentro do prazo, o
     *    `AccountDeletionGate` oferece restaurar. Falhou ⇒ nada muda e a sessão continua (repita).
     *    401 `REAUTH_REQUIRED` ⇒ `ReauthRequiredException` (passe pelo `RecentAuthState.run`).
     * 2. Encerra a sessão local (`signOut`) — **nunca** `deleteAccount()`: a credencial tem de existir
     *    para a pessoa poder entrar e restaurar.
     * 3. Limpa o que a conta deixou no aparelho (o mesmo passo do [deleteAccountAndData]): espelho,
     *    fila, temporários. Os dados continuam no servidor, e voltam com a restauração.
     *
     * Devolve [AccountDeletionScheduled]: o que o servidor respondeu e se a sessão local saiu. Se o
     * `signOut` FALHAR depois do 202, a sessão continua no aparelho com a conta já bloqueada no
     * servidor: o [AccountDeletionState] é marcado como pendente (o `AccountDeletionGate` cobre a área
     * logada com Restaurar/Sair) e o resultado volta com `signedOut = false` — a tela não deve fingir
     * que voltou ao login. Nunca lança. Sem [deletionRepository] configurado ⇒ falha (erro de
     * montagem, não do usuário).
     */
    suspend fun scheduleAccountDeletion(confirmation: String?): Result<AccountDeletionScheduled> =
        scheduleAccountDeletion(confirmation, code = null)

    /**
     * [scheduleAccountDeletion] com o **código de 6 dígitos por e-mail** (2.391.0) — para backend com
     * `AccountDeletionConfig(emailCode = true)`. O código válido satisfaz a reautenticação recente no
     * servidor (não pede a senha). Código recusado volta como [AccountDeletionRequestException] com
     * `serverCode` `EMAIL_CODE_*`: passe a falha ao `SensitiveCodeController.handleFailure`.
     */
    suspend fun scheduleAccountDeletion(confirmation: String?, code: String?): Result<AccountDeletionScheduled> {
        val repo = deletionRepository ?: return Result.failure(
            IllegalStateException("AccountDeletionService sem deletionRepository: exclusão com carência não configurada"),
        )
        auth.currentUserSync?.id ?: return Result.failure(AuthException.NotAuthenticated)

        val purger = localData ?: return programar(repo, contaLocal = null, confirmation = confirmation, code = code)
        val conta = purger.activeAccountId()
        return purger.withSyncPaused { programar(repo, contaLocal = conta, confirmation = confirmation, code = code) }
    }

    private suspend fun programar(
        repo: AccountDeletionRepository,
        contaLocal: String?,
        confirmation: String?,
        code: String?,
    ): Result<AccountDeletionScheduled> {
        val pedido = repo.requestDeletion(confirmation, code)
        val status = pedido.getOrElse { falha ->
            if (falha !is ReauthRequiredException) {
                AppLogger.e(TAG, "Pedido de exclusão recusado; sessão preservada")
            }
            return Result.failure(
                if (falha is AccountDeletionRequestException && falha.message.isNullOrBlank()) {
                    IllegalStateException(texts.deleteFailed)
                } else {
                    falha
                },
            )
        }
        return finishOnDevice {
            val saiu = try {
                auth.signOut()
                true
            } catch (e: Throwable) {
                AppLogger.w(TAG, "Exclusão programada; signOut local falhou", e)
                false
            }
            if (saiu) {
                deletionState.clear()
            } else {
                // A conta já está bloqueada no servidor e a sessão ficou: o portão cobre a área logada
                // (Restaurar/Sair) em vez de a tela seguir como se nada tivesse acontecido.
                deletionState.report(status.copy(pending = true))
            }
            purgeLocalData(contaLocal)
            Result.success(AccountDeletionScheduled(status = status, signedOut = saiu))
        }
    }

    /**
     * O que vem depois do aceite do servidor vai até o fim mesmo com a tela fechada (2.404.0): sair da sessão
     * costuma desmontar a tela que pediu, e cancelar ali deixaria no aparelho os dados da conta excluída. Aqui
     * dentro, `CancellationException` só pode vir do que foi chamado: conta como falha dele.
     */
    private suspend fun <R> finishOnDevice(block: suspend () -> R): R = withContext(NonCancellable) { block() }

    /**
     * Exclui **todos os dados** do usuário (wipe server-side) e, por último, a **conta** de
     * autenticação. Nunca lança — devolve [Result].
     */
    suspend fun deleteAccountAndData(): Result<AccountDeletionResult> = deleteAccountAndData(confirmation = null)

    /**
     * Igual a [deleteAccountAndData], levando no corpo do `DELETE` a **confirmação digitada** pela
     * pessoa (2.221.0): `{"<confirmationField>": "<confirmation aparado>"}`.
     *
     * Use quando o backend confere a palavra do lado dele (ex.: o ExtinRota responde
     * `400 CONFIRMATION_REQUIRED` a um `DELETE` sem corpo). Passe exatamente o que foi digitado no
     * `AppInputDialog` — a comparação (caixa, espaços) é do servidor. `null` = `DELETE` sem corpo,
     * o comportamento de sempre; backend que não lê o corpo o ignora, então mandar não quebra.
     */
    suspend fun deleteAccountAndData(confirmation: String?): Result<AccountDeletionResult> {
        auth.currentUserSync?.id ?: return Result.failure(AuthException.NotAuthenticated)

        val purger = localData ?: return excluir(contaLocal = null, confirmation = confirmation)
        // Capturada ANTES do wipe e do signOut: depois deles o app pode já ter trocado o escopo.
        val conta = purger.activeAccountId()
        // O motor fica segurado do DELETE até o fim da limpeza: nenhum push recria no servidor o
        // que acabou de ser apagado. Falha no wipe devolve dentro do bloco — nada local é tocado.
        return purger.withSyncPaused { excluir(contaLocal = conta, confirmation = confirmation) }
    }

    private suspend fun wipe(confirmation: String?): DomainResult<Unit> =
        if (confirmation == null) {
            api.delete(dataPath)
        } else {
            val body = accountDeletionConfirmationBody(confirmationField, confirmation)
            when (val r = api.deleteJson(dataPath, body)) {
                is DomainResult.Success -> DomainResult.Success(Unit)
                is DomainResult.Quota -> r
                is DomainResult.Error -> r
            }
        }

    private suspend fun excluir(contaLocal: String?, confirmation: String?): Result<AccountDeletionResult> {
        // 1. Wipe atômico server-side (entidades + blobs), ainda autenticado.
        when (val r = wipe(confirmation)) {
            is DomainResult.Success -> Unit
            is DomainResult.Quota -> {
                AppLogger.e(TAG, "Resposta inesperada (quota) no wipe LGPD; conta preservada")
                return Result.failure(IllegalStateException(texts.deleteFailed))
            }
            is DomainResult.Error -> {
                // 2.261.0: a rota exige autenticação RECENTE (backlib `requireRecentAuth`). Nada foi
                // apagado e a sessão vale: o erro tipado sobe para o `withRecentAuth`/`RecentAuthHost`
                // pedir a senha e repetir — nunca vira "sessão expirada".
                if (r.isReauthRequired) {
                    AppLogger.i(TAG, "Wipe LGPD pede reautenticação recente; nada foi apagado")
                    return Result.failure(r.toReauthRequiredException())
                }
                AppLogger.e(TAG, "Falha no wipe server-side LGPD (conta preservada): ${r.message}")
                return Result.failure(IllegalStateException(r.message.ifBlank { texts.deleteFailed }))
            }
        }

        return finishOnDevice { encerrarConta(contaLocal) }
    }

    /** Passos 2 e 3 de [excluir], com os dados do servidor já apagados. */
    private suspend fun encerrarConta(contaLocal: String?): Result<AccountDeletionResult> {
        // 2. Conta de autenticação por ÚLTIMO — dados pessoais já removidos neste ponto.
        //    Em own-auth a credencial saiu junto no passo 1: resta encerrar a sessão local, e o
        //    resultado é COMPLETO (nada ficou pendente).
        val resultado = if (credencialSaiNoWipe) {
            // Falhar aqui não desfaz a exclusão nem pula o passo 3: a credencial já não existe no servidor.
            try {
                auth.signOut()
            } catch (e: Throwable) {
                AppLogger.w(TAG, "Conta excluída; signOut local falhou", e)
            }
            AccountDeletionResult.Completed
        } else {
            val falha = excluirLogin()
            when {
                falha == null -> AccountDeletionResult.Completed
                falha is AuthException.RequiresRecentLogin -> {
                    AppLogger.w(TAG, "Dados removidos; exclusão da conta exige re-login recente (resíduo benigno)")
                    AccountDeletionResult.DataWipedAccountPending
                }
                else -> {
                    AppLogger.w(TAG, "Dados removidos; exclusão da conta falhou (resíduo benigno: login vazio)", falha)
                    AccountDeletionResult.DataWipedAccountPending
                }
            }
        }

        // 3. O aparelho — ainda com o motor segurado, e com a conta capturada antes do passo 1.
        purgeLocalData(contaLocal)
        return Result.success(resultado)
    }

    /**
     * Exclui a conta no provedor de login, com prazo de [PRAZO_DO_LOGIN_MS]: aqui já se está fora de cancelamento, e
     * sem prazo um provedor mudo prenderia a tela com o aparelho por limpar. Vencido, a chamada é cancelada, mas não
     * se espera por ela: há SDK que ignora o cancelamento. `null` = excluída.
     */
    private suspend fun excluirLogin(): Throwable? {
        val pedido = CoroutineScope(currentCoroutineContext().minusKey(Job) + SupervisorJob()).async {
            try {
                auth.deleteAccount().exceptionOrNull()
            } catch (e: Throwable) {
                e
            }
        }
        val respondeu = withTimeoutOrNull(PRAZO_DO_LOGIN_MS) { pedido.join(); true }
        if (respondeu != null) return pedido.await()
        pedido.cancel()
        return IllegalStateException("provedor de login sem resposta")
    }

    /** Passo 3: nunca lança e nunca muda o resultado — a exclusão no servidor já aconteceu. */
    private suspend fun purgeLocalData(conta: String?) {
        val etapas = deletionLocalFileSteps(
            clearSharedFiles = clearSharedFiles,
            purgerRuns = localData != null && conta != null,
        )
        if (DeletionLocalFileStep.SHARED_FILES in etapas) {
            // 2.280.0: todos os temporários da lib (compartilhamento + PDF aberto + impressão).
            runCatching { clearKmpLibTemporaryFiles(0L) }
                .onFailure { AppLogger.w(TAG, "Exclusão de conta: temporários não apagados", it) }
        }
        if (DeletionLocalFileStep.CAMERA_ORIGINALS in etapas) {
            runCatching { clearCameraCaptureFiles(0L) }
                .onFailure { AppLogger.w(TAG, "Exclusão de conta: originais da câmera não apagados", it) }
        }
        if (DeletionLocalFileStep.PRIVATE_PHOTO_CACHE in etapas) {
            runCatching { clearPrivatePhotoMemoryCache() }
                .onFailure { AppLogger.w(TAG, "Exclusão de conta: cache de fotos privadas não limpo", it) }
        }
        val purger = localData ?: return
        if (conta == null) {
            AppLogger.e(TAG, "Exclusão de conta: espelho sem titular declarado; limpeza local recusada")
            return
        }
        try {
            val relatorio = purger.purgeAccount(conta)
            if (!relatorio.isComplete) {
                AppLogger.e(TAG, "Exclusão de conta: limpeza local incompleta (${relatorio.failures} etapa(s))")
            }
        } catch (e: Throwable) {
            AppLogger.e(TAG, "Exclusão de conta: limpeza local falhou", e)
        }
    }

    /**
     * Exporta **todos os dados do usuário** (LGPD/portabilidade) via `GET {exportPath}`. Retorna o
     * corpo bruto (JSON) para a camada de UI compartilhar/salvar. Nunca lança.
     */
    suspend fun exportData(): Result<String> {
        auth.currentUserSync?.id ?: return Result.failure(AuthException.NotAuthenticated)

        return when (val r = api.getJson(exportPath)) {
            is DomainResult.Success -> Result.success(r.data)
            is DomainResult.Quota -> {
                AppLogger.e(TAG, "Resposta inesperada (quota) na exportação LGPD")
                Result.failure(IllegalStateException(texts.exportFailed))
            }
            is DomainResult.Error -> {
                if (r.isReauthRequired) return Result.failure(r.toReauthRequiredException())
                AppLogger.e(TAG, "Falha na exportação de dados LGPD: ${r.message}")
                Result.failure(IllegalStateException(r.message.ifBlank { texts.exportFailed }))
            }
        }
    }

    companion object {
        private const val TAG = "AccountDeletion"

        /** Quanto o provedor de login tem para excluir a conta, com os dados já apagados no servidor. */
        private const val PRAZO_DO_LOGIN_MS = 30_000L
        const val DEFAULT_DATA_PATH = "/v1/me/data"
        const val DEFAULT_EXPORT_PATH = "/v1/me/export"
        const val DEFAULT_CONFIRMATION_FIELD = "confirmacao"
    }
}

/**
 * Corpo JSON do `DELETE` com confirmação: `{"<field>": "<confirmation aparado>"}`. Montado pelo
 * serializador (aspas e barras escapadas), nunca por concatenação. Puro e testado.
 */
internal fun accountDeletionConfirmationBody(field: String, confirmation: String): String =
    JsonObject(mapOf(field to JsonPrimitive(confirmation.trim()))).toString()

/**
 * Corpo com a palavra e o código por e-mail (2.391.0): `{"confirmacao": "EXCLUIR", "codigo": "123456"}`.
 * Campo `null` não vai. O código sai só com os algarismos. Puro e testado.
 */
internal fun accountDeletionConfirmationBody(field: String, confirmation: String?, code: String?): String =
    JsonObject(
        buildMap {
            confirmation?.let { put(field, JsonPrimitive(it.trim())) }
            code?.let { put(ACCOUNT_DELETION_CODE_FIELD, JsonPrimitive(it.filter { c -> c in '0'..'9' })) }
        },
    ).toString()

/** O campo do código por e-mail no corpo das ações destrutivas (contrato da fábrica, 06/dez/2026). */
const val ACCOUNT_DELETION_CODE_FIELD: String = "codigo"

/**
 * Resultado (sucesso) da exclusão LGPD. Distingue exclusão total de exclusão com resíduo benigno
 * (login vazio pendente de re-login), para a UI dar a mensagem correta ao usuário.
 */
enum class AccountDeletionResult {
    /** Dados E conta de autenticação removidos. */
    Completed,

    /**
     * **Dados removidos** (LGPD satisfeita), mas a conta de login pode ter ficado: o provedor exigiu re-login
     * recente, falhou ou não respondeu em 30 s (sem resposta, pode até ter excluído). Não diga à pessoa que a
     * causa foi o login antigo. Resta no máximo um registro de auth vazio; ela o elimina entrando de novo e
     * repetindo.
     */
    DataWipedAccountPending,
}

/** Mensagens amigáveis do serviço (i18n; defaults pt-BR). */
data class AccountDeletionTexts(
    val deleteFailed: String = "Não foi possível excluir seus dados. Tente novamente.",
    val exportFailed: String = "Não foi possível exportar seus dados. Tente novamente.",
)

/** Arquivos locais que a exclusão de conta limpa fora do [AccountLocalDataPurger]. */
internal enum class DeletionLocalFileStep { SHARED_FILES, CAMERA_ORIGINALS, PRIVATE_PHOTO_CACHE }

/**
 * Quais limpezas de arquivo o serviço roda por conta própria (2.218.1).
 *
 * - Cópias de compartilhamento: só com `clearSharedFiles` (é o que a flag controla).
 * - Cache de memória das fotos privadas: **sempre** — é imagem da conta excluída, não cópia exportada.
 * - Originais de câmera: **sempre que o purger não roda** (sem `localData`, ou espelho sem titular).
 *   Quando ele roda, é ele quem os apaga. Até a 2.218.0 esse caminho deixava a foto crua no disco.
 */
internal fun deletionLocalFileSteps(clearSharedFiles: Boolean, purgerRuns: Boolean): Set<DeletionLocalFileStep> =
    buildSet {
        if (clearSharedFiles) add(DeletionLocalFileStep.SHARED_FILES)
        if (!purgerRuns) add(DeletionLocalFileStep.CAMERA_ORIGINALS)
        add(DeletionLocalFileStep.PRIVATE_PHOTO_CACHE)
    }

/**
 * Resultado de [AccountDeletionService.scheduleAccountDeletion] (2.301.0).
 *
 * @property status o que o servidor respondeu ao `DELETE {me}` (202).
 * @property signedOut `true` = a sessão local saiu e a tela volta ao login. `false` = o `signOut`
 *   falhou depois do 202: a conta está bloqueada no servidor, a sessão continua no aparelho e o
 *   [AccountDeletionState] foi marcado como pendente — o `AccountDeletionGate` cobre a área logada
 *   (Restaurar conta / Sair). Não navegue para o login nesse caso.
 */
data class AccountDeletionScheduled(
    val status: AccountDeletionStatus,
    val signedOut: Boolean,
)
