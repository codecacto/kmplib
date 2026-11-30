package br.com.codecacto.kmplib.desktopupdate

import br.com.codecacto.kmplib.core.storage.writeFileDurably
import br.com.codecacto.kmplib.core.util.AppLogger
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Resultado de disparar a troca. */
sealed interface ApplyResult {
    /** O processo destacado está esperando o app sair. O app deve encerrar AGORA. */
    data class Started(val viaFallback: Boolean) : ApplyResult

    /** Nada foi disparado (fora do Windows, PowerShell e `cmd` barrados, hash sem forma). O app segue aberto. */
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
 * As ferramentas do Windows por CAMINHO ABSOLUTO em `%SystemRoot%\System32` — nunca pelo `PATH` nem pela pasta atual
 * (um `msiexec.exe` plantado na pasta de trabalho não pode ser o que roda). `SystemRoot` vem do ambiente; ausente ou sem
 * forma de pasta absoluta (`X:\…`, sem aspa nem `%`), vale `C:\Windows`.
 */
internal class WindowsTools(env: (String) -> String? = System::getenv) {
    val systemRoot: String = env("SystemRoot")?.trim()?.trimEnd('\\')?.takeIf { isAbsoluteWindowsDir(it) } ?: DEFAULT_SYSTEM_ROOT
    val system32: String = "$systemRoot\\System32"
    val powerShell: String = "$system32\\WindowsPowerShell\\v1.0\\powershell.exe"
    val cmd: String = "$system32\\cmd.exe"
    val msiexec: String = "$system32\\msiexec.exe"
    val tasklist: String = "$system32\\tasklist.exe"
    val find: String = "$system32\\find.exe"
    val ping: String = "$system32\\PING.EXE"
    val certutil: String = "$system32\\certutil.exe"

    companion object {
        const val DEFAULT_SYSTEM_ROOT: String = "C:\\Windows"

        fun isAbsoluteWindowsDir(value: String): Boolean =
            Regex("""^[A-Za-z]:\\[^"%'\r\n]*$""").matches(value) || Regex("""^[A-Za-z]:$""").matches(value)
    }
}

/**
 * Roda o MSI baixado por *major upgrade* silencioso e reabre o app (contrato v1, §4; estudo §3.1 e §4).
 *
 * O app não pode instalar a si mesmo com os arquivos abertos (o Restart Manager agendaria a troca para o próximo
 * reinício do PC). Então [applyAndRestart] dispara um processo DESTACADO (PowerShell por caminho absoluto) que:
 * 1. espera este processo sair (`Wait-Process -Id <pid> -Timeout 60`);
 * 2. **abre o MSI só para leitura** (`[System.IO.File]::Open(…, Open, Read, FileShare.Read)`), recalcula o SHA-256
 *    SOBRE ESSE HANDLE e compara com o do manifesto — divergiu ou não abriu: não instala e grava
 *    [MsiExitCodes.PACKAGE_REJECTED];
 * 3. com o handle ainda aberto (ninguém troca, renomeia nem apaga o arquivo: o compartilhamento só admite leitura),
 *    roda `%SystemRoot%\System32\msiexec.exe /i <msi> /qn /norestart /l*v <log>` e espera; só então fecha o handle;
 * 4. grava o código em `resultado.txt` e apaga a trava;
 * 5. reabre o `.exe` com `relaunchArgs` + `--atualizado <código>` (se `relaunch`).
 *
 * Isso fecha a janela entre a conferência do app e a execução. O script vai por `-EncodedCommand` (UTF-16LE em Base64):
 * caminho com espaço, acento ou aspa simples não quebra nada. Nunca `/qb` nem `/passive`.
 *
 * **Reserva `.cmd` (PC onde o PowerShell é barrado) — limitação conhecida:** o `cmd` não tem como manter o arquivo aberto
 * com compartilhamento só de leitura durante o `msiexec`. Ela confere o SHA-256 com `certutil -hashfile` logo antes de
 * instalar (reduz a janela, mas não a fecha: entre o `certutil` e o `msiexec` o arquivo ainda pode ser trocado por quem
 * tem escrita na pasta). Na instalação por usuário isso não muda privilégio nenhum (quem escreve na pasta já é o próprio
 * usuário); em instalação por máquina com o app elevado, o caminho do `.cmd` não é aceitável — ver a referência.
 *
 * Fora do Windows não roda nada.
 */
class MsiInstaller internal constructor(
    private val appDataDirectory: Path,
    private val launcher: ProcessLauncher,
    private val osName: String?,
    private val currentPid: Long,
    private val tools: WindowsTools = WindowsTools(),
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
     * @param expectedSha256 o SHA-256 do manifesto (64 hex minúsculos), reconferido pelo script sobre o arquivo aberto.
     * @param relaunch reabrir o app no fim. `false` no "Sair": a pessoa quis fechar; o resultado fica em
     *   `resultado.txt` e é lido na próxima abertura ([DesktopUpdater.handleLaunchArgs]).
     */
    fun applyAndRestart(
        msi: Path,
        versionCode: Int,
        expectedSha256: String,
        executable: Path?,
        relaunchArgs: List<String>,
        relaunch: Boolean = true,
    ): ApplyResult {
        if (!isWindowsOs(osName)) return ApplyResult.Failed("não é Windows")
        // Vai literal para dentro dos scripts: só o formato exato passa.
        if (!isLowerSha256Hex(expectedSha256)) return ApplyResult.Failed("sha256 sem forma")
        if (relaunchArgs.any { !isSafeRelaunchArg(it) }) return ApplyResult.Failed("relaunchArgs sem forma")
        val exe = executable.takeIf { relaunch }
        try {
            lock.acquire(versionCode)
        } catch (e: Exception) {
            return ApplyResult.Failed("trava: ${e.javaClass.simpleName}")
        }
        runCatching { Files.deleteIfExists(paths.result) }

        val script = buildPowerShellScript(
            pid = currentPid,
            msi = msi,
            expectedSha256 = expectedSha256,
            log = paths.log(versionCode),
            result = paths.result,
            lockFile = paths.lock,
            executable = exe,
            relaunchArgs = relaunchArgs,
            tools = tools,
        )
        val ps = launcher.start(powerShellCommand(script, tools.powerShell))
        if (ps != null && !exitedWithin(ps, POWERSHELL_GRACE_MILLIS)) {
            runCatching { lock.acquire(versionCode, installerPid = ps.pid()) }
            return ApplyResult.Started(viaFallback = false)
        }
        AppLogger.w(TAG, "PowerShell não abriu a troca; tentando pelo cmd.")

        val cmdFile = paths.fallbackScript(versionCode)
        val cmd = try {
            writeFileDurably(
                cmdFile,
                buildCmdScript(
                    currentPid, msi, expectedSha256, paths.log(versionCode), paths.result, paths.lock, exe,
                    relaunchArgs, tools,
                ).toByteArray(StandardCharsets.UTF_8),
            )
            launcher.start(listOf(tools.cmd, "/d", "/c", cmdFile.toAbsolutePath().toString()))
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

        /**
         * Argumento de reabertura aceito: só `A-Z a-z 0-9 . _ = : / -` (ex.: `--bandeja`). Vai para dentro do `.cmd`,
         * onde aspa, `&`, `|`, `^`, `%` mudariam o sentido da linha.
         */
        fun isSafeRelaunchArg(arg: String): Boolean = SAFE_ARG.matches(arg)

        private val SAFE_ARG = Regex("""^[A-Za-z0-9._=:/-]+$""")

        /** O script PowerShell da troca (texto puro; vai codificado no `-EncodedCommand`). */
        internal fun buildPowerShellScript(
            pid: Long,
            msi: Path,
            expectedSha256: String,
            log: Path,
            result: Path,
            lockFile: Path,
            executable: Path?,
            relaunchArgs: List<String>,
            tools: WindowsTools = WindowsTools(),
        ): String = buildString {
            require(isLowerSha256Hex(expectedSha256)) { "sha256 sem forma" }
            val msiPath = psQuote(msi.toAbsolutePath().toString())
            appendLine("\$ErrorActionPreference = 'Continue'")
            appendLine("Wait-Process -Id $pid -Timeout $WAIT_FOR_EXIT_SECONDS -ErrorAction SilentlyContinue")
            appendLine("\$code = ${MsiExitCodes.INSTALLER_NOT_STARTED}")
            appendLine("\$fs = \$null")
            // Só leitura, e os outros só podem LER: ninguém escreve, renomeia nem apaga enquanto o handle vive.
            appendLine("try { \$fs = [System.IO.File]::Open($msiPath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::Read) } catch { \$fs = \$null }")
            appendLine("if (\$null -eq \$fs) { \$code = ${MsiExitCodes.PACKAGE_REJECTED} } else {")
            appendLine("  try {")
            appendLine("    \$sha = [System.Security.Cryptography.SHA256]::Create()")
            appendLine("    \$hex = -join (\$sha.ComputeHash(\$fs) | ForEach-Object { \$_.ToString('x2') })")
            appendLine("    \$sha.Dispose()")
            appendLine("    if (\$hex -cne '$expectedSha256') {")
            appendLine("      \$code = ${MsiExitCodes.PACKAGE_REJECTED}")
            appendLine("    } else {")
            appendLine("      try {")
            // Start-Process junta os itens com espaço SEM pôr aspas (Windows PowerShell 5.1): o caminho vai com aspas
            // duplas dentro da aspa simples. Caminho do Windows não pode conter aspa dupla.
            append("        \$p = Start-Process -FilePath ").append(psQuote(tools.msiexec)).append(" -ArgumentList @(")
            append(listOf("/i", quoted(msi), "/qn", "/norestart", "/l*v", quoted(log)).joinToString(", ") { psQuote(it) })
            appendLine(") -Wait -PassThru -WindowStyle Hidden")
            appendLine("        if (\$null -ne \$p.ExitCode) { \$code = \$p.ExitCode } else { \$code = ${MsiExitCodes.UNKNOWN} }")
            appendLine("      } catch { \$code = ${MsiExitCodes.INSTALLER_NOT_STARTED} }")
            appendLine("    }")
            appendLine("  } catch { \$code = ${MsiExitCodes.PACKAGE_REJECTED} }")
            appendLine("  finally { \$fs.Dispose() }")
            appendLine("}")
            appendLine("try { Set-Content -LiteralPath ${psQuote(result.toAbsolutePath().toString())} -Value ([string]\$code) -Encoding ASCII } catch { }")
            appendLine("Remove-Item -LiteralPath ${psQuote(lockFile.toAbsolutePath().toString())} -Force -ErrorAction SilentlyContinue")
            if (executable != null) {
                val args = (relaunchArgs.map { psQuote(quotedArg(it)) } +
                    psQuote(quotedArg(DesktopUpdateLaunchArgs.FLAG)) + "(\"\" + \$code)")
                append("try { Start-Process -FilePath ").append(psQuote(executable.toAbsolutePath().toString()))
                append(" -ArgumentList @(").append(args.joinToString(", ")).appendLine(") } catch { }")
            }
        }

        /**
         * A reserva em `cmd` (gravada em arquivo `.cmd`, UTF-8 com `chcp 65001`). Confere o SHA-256 por `certutil`
         * antes do `msiexec`, mas NÃO segura o arquivo durante a instalação (ver o KDoc da classe).
         */
        internal fun buildCmdScript(
            pid: Long,
            msi: Path,
            expectedSha256: String,
            log: Path,
            result: Path,
            lockFile: Path,
            executable: Path?,
            relaunchArgs: List<String>,
            tools: WindowsTools = WindowsTools(),
        ): String = buildString {
            require(isLowerSha256Hex(expectedSha256)) { "sha256 sem forma" }
            require(relaunchArgs.all { isSafeRelaunchArg(it) }) { "relaunchArgs sem forma" }
            val nl = "\r\n"
            append("@echo off").append(nl)
            append("chcp 65001 >nul").append(nl)
            append("set /a n=0").append(nl)
            append(":espera").append(nl)
            append(cmdQuoteStr(tools.tasklist)).append(" /fi \"PID eq $pid\" /nh 2>nul | ")
                .append(cmdQuoteStr(tools.find)).append(" \" $pid \" >nul").append(nl)
            append("if errorlevel 1 goto conferir").append(nl)
            append("set /a n+=1").append(nl)
            append("if %n% geq $WAIT_FOR_EXIT_SECONDS goto conferir").append(nl)
            // `timeout` falha sem console; `ping` espera ~1 s em qualquer lugar.
            append(cmdQuoteStr(tools.ping)).append(" -n 2 127.0.0.1 >nul").append(nl)
            append("goto espera").append(nl)
            append(":conferir").append(nl)
            append("set codigo=${MsiExitCodes.PACKAGE_REJECTED}").append(nl)
            append(cmdQuoteStr(tools.certutil)).append(" -hashfile ").append(cmdQuote(msi)).append(" SHA256 | ")
                .append(cmdQuoteStr(tools.find)).append(" /i \"$expectedSha256\" >nul").append(nl)
            append("if errorlevel 1 goto fim").append(nl)
            append("start \"\" /wait ").append(cmdQuoteStr(tools.msiexec)).append(" /i ").append(cmdQuote(msi))
                .append(" /qn /norestart /l*v ").append(cmdQuote(log)).append(nl)
            append("set codigo=%errorlevel%").append(nl)
            append(":fim").append(nl)
            append(">").append(cmdQuote(result)).append(" echo %codigo%").append(nl)
            append("del /f /q ").append(cmdQuote(lockFile)).append(" >nul 2>&1").append(nl)
            if (executable != null) {
                append("start \"\" ").append(cmdQuote(executable))
                relaunchArgs.forEach { append(' ').append(it) }
                append(' ').append(DesktopUpdateLaunchArgs.FLAG).append(" %codigo%").append(nl)
            }
        }

        private fun quoted(p: Path): String = "\"" + p.toAbsolutePath().toString() + "\""

        /** Argumento entre aspas duplas (as aspas internas viram `\"`, regra do `CommandLineToArgvW`). */
        internal fun quotedArg(arg: String): String = "\"" + arg.replace("\"", "\\\"") + "\""

        private fun cmdQuote(p: Path): String = cmdQuoteStr(p.toAbsolutePath().toString())

        /** No `.cmd`: entre aspas e `%` vira `%%` (senão expande variável). */
        private fun cmdQuoteStr(s: String): String = "\"" + s.replace("%", "%%") + "\""
    }
}
