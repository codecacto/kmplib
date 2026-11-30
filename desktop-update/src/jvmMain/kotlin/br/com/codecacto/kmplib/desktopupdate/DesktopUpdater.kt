package br.com.codecacto.kmplib.desktopupdate

import br.com.codecacto.kmplib.appupdate.AppServiceStatus
import br.com.codecacto.kmplib.core.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalTime
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.cancellation.CancellationException

/**
 * O que o `main()` precisa saber logo na abertura ([DesktopUpdater.handleLaunchArgs]).
 *
 * @property args os argumentos do app SEM o `--atualizado <código>`.
 * @property outcome o resultado da instalação, se esta abertura é a volta de uma (ou se a troca ao "Sair" deixou
 *   o resultado gravado); `null` = abertura comum.
 * @property exitBecauseInstalling há uma instalação em andamento (o Windows reabriu o app no meio do `msiexec`):
 *   o `main()` tem de **retornar já**, sem abrir janela nem arquivo — o script reabre o app no fim.
 */
data class DesktopLaunch(
    val args: List<String>,
    val outcome: InstallOutcome?,
    val exitBecauseInstalling: Boolean,
)

/**
 * O atualizador do app desktop Windows: consulta a central na abertura e a cada 6 h, baixa o MSI em segundo plano
 * (com retomada), confere assinatura Ed25519 do manifesto + SHA-256 (+ Authenticode, se configurado) e instala
 * por *major upgrade* silencioso no momento que a [UpdateMomentPolicy] escolher, reabrindo o app.
 *
 * Fora do Windows (macOS/Linux) o estado é [DesktopUpdateState.Unavailable] e nada roda — nunca finge.
 *
 * ```kotlin
 * fun main(args: Array<String>) {
 *     initKmpLibCore(DesktopAppInfo(appId = "statushub-desktop", ...))
 *     val updater = DesktopUpdater(config, onExitRequired = { SwingUtilities.invokeLater { sair() } })
 *     val launch = updater.handleLaunchArgs(args)
 *     if (launch.exitBecauseInstalling) return
 *     updater.start()
 *     application { ... }
 * }
 * ```
 * E no app: `updater.onIdle(queueBusy = fila.enviando)` quando ficar ocioso (e periodicamente enquanto ocioso, para
 * a janela noturna do totem), `updater.onQuitting(queueBusy)` no "Sair", e o gate:
 * `AppServiceGate(check = { updater.appServiceStatus() }, onUpdate = { updater.applyNow() }) { ... }`.
 *
 * @param onExitRequired chamado quando a troca foi disparada e o app tem de sair JÁ (o script espera até 60 s).
 *   Pode vir de uma thread de fundo: leve à thread da UI (`SwingUtilities.invokeLater { exitApplication() }`).
 *   Não é chamado no [onQuitting] (lá o app já está saindo).
 */
class DesktopUpdater internal constructor(
    val config: DesktopUpdateConfig,
    private val onExitRequired: () -> Unit,
    private val policy: UpdateMomentPolicy,
    private val scope: CoroutineScope,
    private val service: DesktopUpdateService,
    private val verifier: UpdateVerifier,
    private val downloader: MsiDownloader,
    private val installer: MsiInstaller,
    private val clock: () -> Long,
    private val minuteOfDay: () -> Int,
    osName: String?,
) {
    constructor(
        config: DesktopUpdateConfig,
        onExitRequired: () -> Unit,
        policy: UpdateMomentPolicy = UpdateMomentPolicy(),
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    ) : this(
        config = config,
        onExitRequired = onExitRequired,
        policy = policy,
        scope = scope,
        service = DesktopUpdateService(config),
        verifier = UpdateVerifier(config.publicKeysBase64),
        downloader = MsiDownloader(UpdatePaths(config.appDataDirectory), maxBytesPerSecond = config.maxBytesPerSecond),
        installer = MsiInstaller(config.appDataDirectory),
        clock = System::currentTimeMillis,
        minuteOfDay = { LocalTime.now().let { it.hour * 60 + it.minute } },
        osName = System.getProperty("os.name"),
    )

    /** `false` fora do Windows: nenhum método faz nada. */
    val isAvailable: Boolean = isWindowsOs(osName)

    private val paths = UpdatePaths(config.appDataDirectory)
    private val store = UpdateStateStore(paths)
    private val installLock = InstallLock(config.appDataDirectory, clock)

    private val _state = MutableStateFlow<DesktopUpdateState>(
        if (isAvailable) DesktopUpdateState.Idle else DesktopUpdateState.Unavailable,
    )

    /** Estado observável (bandeja: "Atualização pronta · Reiniciar agora" em [DesktopUpdateState.Ready]). */
    val state: StateFlow<DesktopUpdateState> = _state.asStateFlow()

    private val _lastCheck = MutableStateFlow(DesktopUpdateCheck.NONE)

    /** A última resposta da central (já com a régua da lib). */
    val lastCheck: StateFlow<DesktopUpdateCheck> = _lastCheck.asStateFlow()

    private val checkMutex = Mutex()
    private val prepareLock = Any()
    private val applying = AtomicBoolean(false)

    @Volatile
    private var prepareJob: Job? = null

    @Volatile
    private var loopJob: Job? = null

    @Volatile
    private var lastCheckAtMillis: Long = 0

    /** Consulta na abertura e a cada [DesktopUpdateConfig.checkIntervalMillis]. Idempotente. */
    fun start() {
        if (!isAvailable) return
        if (loopJob?.isActive == true) return
        loopJob = scope.launch {
            while (isActive) {
                try {
                    checkAndSchedule(userInitiated = false)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    AppLogger.w(TAG, "Rodada de atualização falhou: ${e.javaClass.simpleName}")
                }
                delay(config.checkIntervalMillis)
            }
        }
    }

    /** Para as consultas periódicas (o download em curso também). */
    fun stop() {
        loopJob?.cancel()
        loopJob = null
        prepareJob?.cancel()
    }

    /**
     * Consulta agora (e, se houver versão nova, começa a baixar em segundo plano — não espera o download).
     * Nunca lança; falhou → [DesktopUpdateCheck.NONE].
     */
    suspend fun checkNow(): DesktopUpdateCheck = checkAndSchedule(userInitiated = false).first

    /**
     * O status para o `AppServiceGate`/`AppUpdateGate`: `HARD` = tela bloqueante, `SOFT` = diálogo. Reaproveita a
     * consulta feita há menos de um minuto (a abertura já consultou pelo [start]). Fora do Windows: vazio.
     */
    suspend fun appServiceStatus(): AppServiceStatus {
        if (!isAvailable) return AppServiceStatus()
        val recente = lastCheckAtMillis > 0 && clock() - lastCheckAtMillis in 0 until RECENT_CHECK_MILLIS
        val check = if (recente) _lastCheck.value else checkNow()
        return AppServiceStatus(update = check.toAppUpdateStatus())
    }

    /**
     * O app ficou ocioso (nenhuma janela de trabalho aberta, nenhuma captura em curso). Se houver atualização
     * pronta e a política deixar ([UpdateMomentPolicy]), instala e reabre. Chame também periodicamente enquanto
     * ocioso (ex.: a cada 5 min) se usar a janela noturna. Respeita a espera de 6 h depois de uma falha.
     */
    fun onIdle(queueBusy: Boolean = false) {
        val pronta = _state.value as? DesktopUpdateState.Ready ?: return
        if (!canAttemptNow()) return
        val momento = policy.decide(
            UpdateMomentInput(pronta.urgency, appIdle = true, quitting = false, queueBusy = queueBusy, minuteOfDay = minuteOfDay()),
        )
        if (momento == UpdateMoment.APPLY_NOW) {
            scope.launch { withContext(Dispatchers.IO) { apply(pronta.release, relaunch = true) } }
        }
    }

    /**
     * O app está saindo ("Sair"). Se houver atualização pronta e a política deixar, dispara a troca SEM reabrir o
     * app (a pessoa quis fechar) e devolve `true`; o app continua saindo normalmente. Síncrono (confere o SHA-256,
     * ~1 s): chame antes de fechar as janelas.
     */
    fun onQuitting(queueBusy: Boolean = false): Boolean {
        val pronta = _state.value as? DesktopUpdateState.Ready ?: return false
        if (!canAttemptNow()) return false
        val momento = policy.decide(
            UpdateMomentInput(pronta.urgency, appIdle = true, quitting = true, queueBusy = queueBusy, minuteOfDay = minuteOfDay()),
        )
        if (momento != UpdateMoment.APPLY_NOW) return false
        return apply(pronta.release, relaunch = false)
    }

    /**
     * A pessoa tocou "Atualizar" (tela obrigatória, diálogo, "Reiniciar agora" da bandeja): instala já, ignorando a
     * espera de 6 h. Se ainda não baixou, consulta, baixa e instala. Não espera — acompanhe pelo [state].
     */
    fun applyNow() {
        if (!isAvailable) return
        scope.launch {
            val jaPronta = _state.value as? DesktopUpdateState.Ready
            val alvo = jaPronta ?: run {
                val (_, job) = checkAndSchedule(userInitiated = true)
                job?.join()
                _state.value as? DesktopUpdateState.Ready
            } ?: return@launch
            withContext(Dispatchers.IO) { apply(alvo.release, relaunch = true) }
        }
    }

    /**
     * A primeira coisa do `main()`, antes de abrir janela: trata a volta de uma instalação (`--atualizado <código>`
     * ou o resultado gravado pela troca do "Sair"), apaga o MSI baixado, relata à central e manda a falha ao
     * [DesktopUpdateConfig.onFailure] (com o fim do log do `msiexec`, sem caminho de usuário). Se há instalação em
     * andamento, devolve [DesktopLaunch.exitBecauseInstalling] = `true`: o `main()` retorna sem fazer nada.
     */
    fun handleLaunchArgs(args: Array<String>): DesktopLaunch {
        val lista = args.toList()
        val limpos = DesktopUpdateLaunchArgs.strip(lista)
        if (!isAvailable) return DesktopLaunch(limpos, outcome = null, exitBecauseInstalling = false)

        val doArgumento = DesktopUpdateLaunchArgs.parse(lista)
        if (doArgumento == null && installLock.isActive()) {
            return DesktopLaunch(limpos, outcome = null, exitBecauseInstalling = true)
        }
        val resultado = doArgumento ?: readResultFile()
        runCatching { Files.deleteIfExists(paths.result) }
        if (resultado == null) return DesktopLaunch(limpos, outcome = null, exitBecauseInstalling = false)

        val versao = store.pendingInstallVersionCode()
        store.setPendingInstall(null)
        installLock.release()
        val cauda = versao?.let { readLogTail(paths.log(it)) }
        paths.deleteDownloads()
        if (resultado.success) {
            store.clearFailure()
            AppLogger.i(TAG, "Atualização instalada (msiexec=${resultado.exitCode}).")
        } else {
            fail(DesktopUpdateFailure(DesktopUpdateFailureKind.INSTALL_FAILED, versao, resultado.exitCode, cauda))
        }
        scope.launch { service.reportInstalled(resultado.exitCode) }
        return DesktopLaunch(limpos, resultado, exitBecauseInstalling = false)
    }

    // ------------------------------------------------------------------------------------------ interno

    private fun canAttemptNow(): Boolean = UpdateBackoff.canAttempt(store.lastFailureAtMillis(), clock())

    /** Consulta e agenda o preparo. Devolve a consulta e o job do preparo (se houver um em curso/novo). */
    private suspend fun checkAndSchedule(userInitiated: Boolean): Pair<DesktopUpdateCheck, Job?> {
        if (!isAvailable) return DesktopUpdateCheck.NONE to null
        val check = checkMutex.withLock {
            val antes = _state.value
            if (antes is DesktopUpdateState.Idle || antes is DesktopUpdateState.Failed) {
                _state.value = DesktopUpdateState.Checking
            }
            val c = service.check()
            _lastCheck.value = c
            lastCheckAtMillis = clock()
            if (_state.value == DesktopUpdateState.Checking) {
                _state.value = if (antes is DesktopUpdateState.Failed && !canAttemptNow()) antes else DesktopUpdateState.Idle
            }
            c
        }
        return check to schedulePrepare(check, userInitiated)
    }

    private fun schedulePrepare(check: DesktopUpdateCheck, userInitiated: Boolean): Job? {
        return synchronized(prepareLock) {
            val atual = _state.value
            if (atual is DesktopUpdateState.Applying) return null
            val release = check.release
            if (release == null) {
                // A versão foi retirada (ou nada a fazer): o que estava pronto sai.
                if (atual is DesktopUpdateState.Ready || atual is DesktopUpdateState.Downloading) {
                    prepareJob?.cancel()
                    _state.value = DesktopUpdateState.Idle
                    paths.deleteDownloads()
                }
                return null
            }
            val urgencia = if (check.action == DesktopUpdateAction.HARD) DesktopUpdateUrgency.HARD else DesktopUpdateUrgency.SOFT
            if (atual is DesktopUpdateState.Ready && atual.release == release) {
                if (atual.urgency != urgencia) _state.value = atual.copy(urgency = urgencia)
                return null
            }
            val emCurso = prepareJob
            if (emCurso != null && emCurso.isActive) return emCurso
            if (!userInitiated && !canAttemptNow()) return null
            val job = scope.launch { prepare(release, urgencia) }
            prepareJob = job
            job
        }
    }

    private suspend fun prepare(release: DesktopRelease, urgency: DesktopUpdateUrgency) = withContext(Dispatchers.IO) {
        val assinatura = verifier.verifySignature(config.projectSlug, config.platform, release)
        if (assinatura is VerificationResult.Invalid) {
            fail(DesktopUpdateFailure(DesktopUpdateFailureKind.MANIFEST_REJECTED, release.versionCode, detail = assinatura.failure.name))
            return@withContext
        }
        paths.deleteDownloads(keepVersionCode = release.versionCode)
        _state.value = DesktopUpdateState.Downloading(release, 0, release.sizeBytes)
        var ultimoPercentual = -1
        val resultado = try {
            downloader.download(release) { baixado, total ->
                val pct = if (total <= 0) 0 else (baixado * 100 / total).toInt()
                if (pct != ultimoPercentual) {
                    ultimoPercentual = pct
                    _state.value = DesktopUpdateState.Downloading(release, baixado, total)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            DownloadResult.Failed(e.javaClass.simpleName, retainPartial = true)
        }
        val arquivo = when (resultado) {
            is DownloadResult.Failed -> {
                fail(DesktopUpdateFailure(DesktopUpdateFailureKind.DOWNLOAD, release.versionCode, detail = resultado.reason))
                return@withContext
            }
            is DownloadResult.Done -> resultado.file
        }
        val conferido = verifier.verifyFile(arquivo, release)
        if (conferido is VerificationResult.Invalid) {
            runCatching { Files.deleteIfExists(arquivo) }
            fail(DesktopUpdateFailure(DesktopUpdateFailureKind.HASH_MISMATCH, release.versionCode, detail = conferido.failure.name))
            return@withContext
        }
        val emissor = config.expectedAuthenticodeSubject?.takeIf { it.isNotBlank() }
        if (emissor != null) {
            val authenticode = verifier.verifyAuthenticode(arquivo, emissor)
            if (authenticode is VerificationResult.Invalid) {
                runCatching { Files.deleteIfExists(arquivo) }
                fail(DesktopUpdateFailure(DesktopUpdateFailureKind.AUTHENTICODE_REJECTED, release.versionCode, detail = authenticode.failure.name))
                return@withContext
            }
        }
        _state.value = DesktopUpdateState.Ready(release, urgency)
    }

    /** Confere de novo o MSI e dispara a troca. Bloqueante. `true` se disparou. */
    private fun apply(release: DesktopRelease, relaunch: Boolean): Boolean {
        if (!isAvailable) return false
        if (!applying.compareAndSet(false, true)) return false
        var disparou = false
        try {
            val msi = paths.msi(release.versionCode)
            // De novo: o arquivo mora na pasta do usuário, e entre o download e agora pode ter sido trocado.
            val conferido = verifier.verifyFile(msi, release)
            if (conferido is VerificationResult.Invalid) {
                runCatching { Files.deleteIfExists(msi) }
                _state.value = DesktopUpdateState.Idle
                fail(DesktopUpdateFailure(DesktopUpdateFailureKind.HASH_MISMATCH, release.versionCode, detail = conferido.failure.name))
                return false
            }
            store.setPendingInstall(release.versionCode)
            when (val r = installer.applyAndRestart(msi, release.versionCode, release.sha256, config.executablePath, config.relaunchArgs, relaunch)) {
                is ApplyResult.Started -> {
                    disparou = true
                    _state.value = DesktopUpdateState.Applying(release)
                    AppLogger.i(TAG, "Troca disparada para a versão ${release.versionCode} (reserva=${r.viaFallback}).")
                    if (relaunch) {
                        try {
                            onExitRequired()
                        } catch (e: Exception) {
                            AppLogger.e(TAG, "onExitRequired falhou: ${e.javaClass.simpleName}", e)
                        }
                    }
                    return true
                }
                is ApplyResult.Failed -> {
                    store.setPendingInstall(null)
                    fail(DesktopUpdateFailure(DesktopUpdateFailureKind.INSTALLER_NOT_STARTED, release.versionCode, detail = r.reason))
                    return false
                }
            }
        } finally {
            if (!disparou) applying.set(false)
        }
    }

    private fun fail(failure: DesktopUpdateFailure) {
        val agora = clock()
        store.recordFailure(agora, failure.versionCode)
        _state.value = DesktopUpdateState.Failed(failure, agora + UpdateBackoff.FAILURE_BACKOFF_MILLIS)
        AppLogger.w(TAG, failure.summary())
        try {
            config.onFailure?.invoke(failure)
        } catch (e: Exception) {
            AppLogger.w(TAG, "onFailure lançou: ${e.javaClass.simpleName}")
        }
    }

    private fun readResultFile(): InstallOutcome? {
        if (!Files.isRegularFile(paths.result)) return null
        val texto = runCatching { String(Files.readAllBytes(paths.result), StandardCharsets.US_ASCII).trim() }.getOrNull()
        return InstallOutcome(texto?.toIntOrNull() ?: MsiExitCodes.UNKNOWN)
    }

    companion object {
        private const val TAG = "DesktopUpdate"
        private const val RECENT_CHECK_MILLIS = 60_000L
        private const val LOG_TAIL_BYTES = 64 * 1024
        private const val LOG_TAIL_LINES = 40

        /**
         * As últimas linhas do log do `msiexec` (`/l*v` grava em UTF-16LE com BOM) SEM dado pessoal: sem as linhas de
         * propriedade (`Property(…)`/`PROPERTY CHANGE`) e com usuário, domínio, nome do computador, SIDs, e-mails e
         * caminhos de perfil mascarados ([redactInstallerLog]). `null` se não houver log.
         *
         * @param knownValues valores a mascarar onde aparecerem: por padrão `USERNAME`, `USERDOMAIN` e `COMPUTERNAME`
         *   do ambiente (o que o log repete fora das linhas de propriedade).
         */
        internal fun readLogTail(log: Path, knownValues: Collection<String> = environmentIdentity()): String? {
            if (!Files.isRegularFile(log)) return null
            return try {
                RandomAccessFile(log.toFile(), "r").use { f ->
                    val tamanho = f.length()
                    if (tamanho == 0L) return null
                    val bom = ByteArray(2)
                    f.readFully(bom, 0, minOf(2L, tamanho).toInt())
                    val utf16 = bom[0] == 0xFF.toByte() && bom[1] == 0xFE.toByte()
                    var inicio = maxOf(if (utf16) 2L else 0L, tamanho - LOG_TAIL_BYTES)
                    if (utf16 && inicio % 2 != 0L) inicio += 1
                    val bytes = ByteArray((tamanho - inicio).toInt())
                    f.seek(inicio)
                    f.readFully(bytes)
                    val charset: Charset = if (utf16) StandardCharsets.UTF_16LE else StandardCharsets.UTF_8
                    // Filtra ANTES de cortar as 40: as linhas de propriedade não ocupam a cauda.
                    val linhas = String(bytes, charset).lines()
                        .map { it.trimEnd() }
                        .filter { it.isNotEmpty() && !isInstallerPropertyLine(it) }
                    redactInstallerLog(linhas.takeLast(LOG_TAIL_LINES).joinToString("\n"), knownValues)
                }
            } catch (e: Exception) {
                null
            }
        }

        /** Usuário, domínio e computador do Windows — mascarados no relato de falha. */
        internal fun environmentIdentity(env: (String) -> String? = System::getenv): List<String> =
            listOf("USERNAME", "USERDOMAIN", "COMPUTERNAME").mapNotNull { env(it)?.trim()?.takeIf { v -> v.length >= 2 } }

        /**
         * Atalho para o `main()` sem montar o atualizador: há instalação em andamento nesta pasta de dados? Se sim,
         * o app sai sem abrir nada (o script o reabre no fim).
         */
        fun isInstallInProgress(appDataDirectory: Path): Boolean =
            isWindowsOs(System.getProperty("os.name")) && InstallLock(appDataDirectory).isActive()
    }
}
