package br.com.codecacto.kmplib.desktopupdate

import br.com.codecacto.kmplib.core.storage.writeFileDurably
import br.com.codecacto.kmplib.core.util.AppLogger
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Resultado de disparar a troca. */
sealed interface ApplyResult {
    /** O processo destacado está esperando o app sair. O app deve encerrar AGORA. */
    data class Started(val viaFallback: Boolean) : ApplyResult

    /** Nada foi disparado (fora do Windows, PowerShell e `cmd` barrados). O app segue aberto. */
    data class Failed(val reason: String) : ApplyResult
}

/** Inicia um processo destacado. Costura para teste. */
internal fun interface ProcessLauncher {
    fun start(command: List<String>): Process?
}

internal object SystemProcessLauncher : ProcessLauncher {
    override fun start(command: List<String>): Process? = try {
        // Sem pipes: entrada do NUL, saída descartada. A JDK cria o filho sem janela (CREATE_NO_WINDOW) e ele
        // sobrevive ao fim deste processo.
        ProcessBuilder(command)
            .redirectInput(ProcessBuilder.Redirect.from(File("NUL")))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .redirectError(ProcessBuilder.Redirect.DISCARD)
            .start()
    } catch (e: Exception) {
        null
    }
}

/**
 * Roda o MSI baixado por *major upgrade* silencioso e reabre o app (contrato v1, §4; estudo §3.1 e §4).
 *
 * O app não pode instalar a si mesmo com os arquivos abertos (o Restart Manager agendaria a troca para o próximo
 * reinício do PC). Então [applyAndRestart] dispara um processo DESTACADO que:
 * 1. espera este processo sair (`Wait-Process -Id <pid> -Timeout 60`);
 * 2. roda `msiexec /i <msi> /qn /norestart /l*v <log>` e espera;
 * 3. grava o código em `resultado.txt` e apaga a trava;
 * 4. reabre o `.exe` com `relaunchArgs` + `--atualizado <código>` (se [relaunch]).
 *
 * O script vai por `-EncodedCommand` (UTF-16LE em Base64): caminho com espaço, acento ou aspa simples não quebra
 * nada. Reserva para PC onde o PowerShell é barrado: um `.cmd` com laço de `tasklist`. Nunca `/qb` nem `/passive`
 * (no quiosque não há quem clique). Fora do Windows não roda nada.
 */
class MsiInstaller internal constructor(
    private val appDataDirectory: Path,
    private val launcher: ProcessLauncher,
    private val osName: String?,
    private val currentPid: Long,
) {
    constructor(appDataDirectory: Path) : this(
        appDataDirectory,
        SystemProcessLauncher,
        System.getProperty("os.name"),
        ProcessHandle.current().pid(),
    )

    private val paths = UpdatePaths(appDataDirectory)
    private val lock = InstallLock(appDataDirectory)

    /**
     * Dispara a troca. Em [ApplyResult.Started], o app tem de encerrar logo (fechar janelas, terminar a fila e
     * sair) — o script espera até 60 s. Em [ApplyResult.Failed], nada foi disparado e a trava foi desfeita.
     *
     * @param relaunch reabrir o app no fim. `false` no "Sair": a pessoa quis fechar; o resultado fica em
     *   `resultado.txt` e é lido na próxima abertura ([DesktopUpdater.handleLaunchArgs]).
     */
    fun applyAndRestart(
        msi: Path,
        versionCode: Int,
        executable: Path?,
        relaunchArgs: List<String>,
        relaunch: Boolean = true,
    ): ApplyResult {
        if (!isWindowsOs(osName)) return ApplyResult.Failed("não é Windows")
        val exe = executable.takeIf { relaunch }
        try {
            lock.acquire(versionCode)
        } catch (e: Exception) {
            return ApplyResult.Failed("trava: ${e.javaClass.simpleName}")
        }
        runCatching { java.nio.file.Files.deleteIfExists(paths.result) }

        val script = buildPowerShellScript(
            pid = currentPid,
            msi = msi,
            log = paths.log(versionCode),
            result = paths.result,
            lockFile = paths.lock,
            executable = exe,
            relaunchArgs = relaunchArgs,
        )
        val ps = launcher.start(powerShellCommand(script))
        if (ps != null && !exitedWithin(ps, POWERSHELL_GRACE_MILLIS)) {
            runCatching { lock.acquire(versionCode, installerPid = ps.pid()) }
            return ApplyResult.Started(viaFallback = false)
        }
        AppLogger.w(TAG, "PowerShell não abriu a troca; tentando pelo cmd.")

        val cmdFile = paths.fallbackScript(versionCode)
        val cmd = try {
            writeFileDurably(
                cmdFile,
                buildCmdScript(currentPid, msi, paths.log(versionCode), paths.result, paths.lock, exe, relaunchArgs)
                    .toByteArray(StandardCharsets.UTF_8),
            )
            launcher.start(listOf("cmd.exe", "/d", "/c", cmdFile.toAbsolutePath().toString()))
        } catch (e: Exception) {
            null
        }
        if (cmd != null && !exitedWithin(cmd, POWERSHELL_GRACE_MILLIS)) {
            runCatching { lock.acquire(versionCode, installerPid = cmd.pid()) }
            return ApplyResult.Started(viaFallback = true)
        }
        lock.release()
        return ApplyResult.Failed("PowerShell e cmd não iniciaram")
    }

    private fun exitedWithin(p: Process, millis: Long): Boolean =
        try {
            p.waitFor(millis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }

    companion object {
        private const val TAG = "DesktopUpdate"

        /**
         * O script espera o app sair, então ainda está vivo depois deste tempo. Se já morreu, não abriu (PowerShell
         * barrado por AppLocker, política de execução de domínio…) e vale a reserva.
         */
        internal const val POWERSHELL_GRACE_MILLIS: Long = 1_500

        /** Segundos que o script espera o app sair antes de instalar assim mesmo. */
        internal const val WAIT_FOR_EXIT_SECONDS: Int = 60

        /** O script PowerShell da troca (texto puro; vai codificado no `-EncodedCommand`). */
        internal fun buildPowerShellScript(
            pid: Long,
            msi: Path,
            log: Path,
            result: Path,
            lockFile: Path,
            executable: Path?,
            relaunchArgs: List<String>,
        ): String = buildString {
            appendLine("\$ErrorActionPreference = 'Continue'")
            appendLine("Wait-Process -Id $pid -Timeout $WAIT_FOR_EXIT_SECONDS -ErrorAction SilentlyContinue")
            appendLine("\$code = ${MsiExitCodes.INSTALLER_NOT_STARTED}")
            appendLine("try {")
            // Start-Process junta os itens com espaço SEM pôr aspas (Windows PowerShell 5.1): o caminho vai com
            // aspas duplas dentro da aspa simples. Caminho do Windows não pode conter aspa dupla.
            append("  \$p = Start-Process -FilePath 'msiexec.exe' -ArgumentList @(")
            append(listOf("/i", quoted(msi), "/qn", "/norestart", "/l*v", quoted(log)).joinToString(", ") { psQuote(it) })
            appendLine(") -Wait -PassThru -WindowStyle Hidden")
            appendLine("  if (\$null -ne \$p.ExitCode) { \$code = \$p.ExitCode } else { \$code = ${MsiExitCodes.UNKNOWN} }")
            appendLine("} catch { \$code = ${MsiExitCodes.INSTALLER_NOT_STARTED} }")
            appendLine("try { Set-Content -LiteralPath ${psQuote(result.toAbsolutePath().toString())} -Value ([string]\$code) -Encoding ASCII } catch { }")
            appendLine("Remove-Item -LiteralPath ${psQuote(lockFile.toAbsolutePath().toString())} -Force -ErrorAction SilentlyContinue")
            if (executable != null) {
                val args = (relaunchArgs.map { psQuote(quotedArg(it)) } +
                    psQuote(quotedArg(DesktopUpdateLaunchArgs.FLAG)) + "(\"\" + \$code)")
                append("try { Start-Process -FilePath ").append(psQuote(executable.toAbsolutePath().toString()))
                append(" -ArgumentList @(").append(args.joinToString(", ")).appendLine(") } catch { }")
            }
        }

        /** A reserva em `cmd` (gravada em arquivo `.cmd`, UTF-8 com `chcp 65001`). */
        internal fun buildCmdScript(
            pid: Long,
            msi: Path,
            log: Path,
            result: Path,
            lockFile: Path,
            executable: Path?,
            relaunchArgs: List<String>,
        ): String = buildString {
            val nl = "\r\n"
            append("@echo off").append(nl)
            append("chcp 65001 >nul").append(nl)
            append("set /a n=0").append(nl)
            append(":espera").append(nl)
            append("tasklist /fi \"PID eq $pid\" /nh 2>nul | find \" $pid \" >nul").append(nl)
            append("if errorlevel 1 goto instalar").append(nl)
            append("set /a n+=1").append(nl)
            append("if %n% geq $WAIT_FOR_EXIT_SECONDS goto instalar").append(nl)
            // `timeout` falha sem console; `ping` espera ~1 s em qualquer lugar.
            append("ping -n 2 127.0.0.1 >nul").append(nl)
            append("goto espera").append(nl)
            append(":instalar").append(nl)
            append("start \"\" /wait msiexec.exe /i ").append(cmdQuote(msi)).append(" /qn /norestart /l*v ")
                .append(cmdQuote(log)).append(nl)
            append("set codigo=%errorlevel%").append(nl)
            append(">").append(cmdQuote(result)).append(" echo %codigo%").append(nl)
            append("del /f /q ").append(cmdQuote(lockFile)).append(" >nul 2>&1").append(nl)
            if (executable != null) {
                append("start \"\" ").append(cmdQuote(executable))
                relaunchArgs.forEach { append(' ').append(cmdEscape(quotedArg(it))) }
                append(' ').append(DesktopUpdateLaunchArgs.FLAG).append(" %codigo%").append(nl)
            }
        }

        private fun quoted(p: Path): String = "\"" + p.toAbsolutePath().toString() + "\""

        /** Argumento entre aspas duplas (as aspas internas viram `\"`, regra do `CommandLineToArgvW`). */
        internal fun quotedArg(arg: String): String = "\"" + arg.replace("\"", "\\\"") + "\""

        private fun cmdQuote(p: Path): String = "\"" + cmdEscape(p.toAbsolutePath().toString()) + "\""

        /** No `.cmd`, `%` vira `%%` (senão expande variável). */
        private fun cmdEscape(s: String): String = s.replace("%", "%%")
    }
}
