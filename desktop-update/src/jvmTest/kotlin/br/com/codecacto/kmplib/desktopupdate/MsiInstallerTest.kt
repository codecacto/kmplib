package br.com.codecacto.kmplib.desktopupdate

import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class MsiInstallerTest {

    private val msi = Paths.get("C:\\Users\\João D'Ávila\\AppData\\Local\\statushub-desktop\\atualizacao\\37.msi")
    private val log = Paths.get("C:\\Users\\João D'Ávila\\AppData\\Local\\statushub-desktop\\atualizacao\\msiexec-37.log")
    private val res = Paths.get("C:\\dados\\resultado.txt")
    private val lock = Paths.get("C:\\dados\\instalando.lock")
    private val exe = Paths.get("C:\\Users\\João D'Ávila\\AppData\\Local\\Programs\\StatusHub\\StatusHub.exe")

    @Test
    fun `script do PowerShell espera o app, roda msiexec silencioso e reabre com o codigo`() {
        val s = MsiInstaller.buildPowerShellScript(4242, msi, log, res, lock, exe, listOf("--bandeja"))
        assertTrue(s.contains("Wait-Process -Id 4242 -Timeout 60"))
        assertTrue(s.contains("-FilePath 'msiexec.exe'"))
        // Aspa simples do caminho dobrada; aspas duplas por dentro para o espaço.
        assertTrue(s.contains("'\"${msi.toAbsolutePath().toString().replace("'", "''")}\"'"))
        assertTrue(s.contains("'/qn'"))
        assertTrue(s.contains("'/norestart'"))
        assertTrue(s.contains("'/l*v'"))
        assertFalse(s.contains("/qb"))
        assertFalse(s.contains("/passive"))
        assertTrue(s.contains("-Wait -PassThru"))
        assertTrue(s.contains("Set-Content -LiteralPath"))
        assertTrue(s.contains("Remove-Item -LiteralPath"))
        assertTrue(s.contains("'\"--bandeja\"', '\"--atualizado\"', (\"\" + \$code)"))
        // A ordem importa: grava o resultado e solta a trava ANTES de reabrir.
        assertTrue(s.indexOf("Set-Content") < s.indexOf("Remove-Item"))
        assertTrue(s.indexOf("Remove-Item") < s.lastIndexOf("Start-Process"))
    }

    @Test
    fun `sem reabrir nao ha Start-Process do exe`() {
        val s = MsiInstaller.buildPowerShellScript(1, msi, log, res, lock, null, listOf("--bandeja"))
        assertEquals(1, Regex("Start-Process").findAll(s).count())
        assertFalse(s.contains("--atualizado"))
    }

    @Test
    fun `reserva em cmd espera pelo tasklist, escapa percentual e reabre`() {
        val comPercent = Paths.get("C:\\Users\\a%b\\x.msi")
        val s = MsiInstaller.buildCmdScript(4242, comPercent, log, res, lock, exe, listOf("--bandeja"))
        assertTrue(s.startsWith("@echo off\r\nchcp 65001 >nul\r\n"))
        assertTrue(s.contains("tasklist /fi \"PID eq 4242\""))
        assertTrue(s.contains("start \"\" /wait msiexec.exe /i \""))
        assertTrue(s.contains("a%%b"))
        assertFalse(s.contains("a%b"))
        assertTrue(s.contains("\" /qn /norestart /l*v \""))
        assertTrue(s.contains("--atualizado %codigo%"))
        assertTrue(s.contains("\"--bandeja\""))
        assertFalse(s.contains("timeout "))
    }

    @Test
    fun `fora do Windows nao roda nada`() {
        val dir = Files.createTempDirectory("inst")
        var chamadas = 0
        val i = MsiInstaller(dir, { chamadas++; null }, "Linux", 1)
        val r = i.applyAndRestart(dir.resolve("37.msi"), 37, null, emptyList())
        assertIs<ApplyResult.Failed>(r)
        assertEquals(0, chamadas)
    }

    @Test
    fun `PowerShell e cmd barrados - falha e solta a trava`() {
        val dir = Files.createTempDirectory("inst")
        val comandos = mutableListOf<List<String>>()
        val i = MsiInstaller(dir, { cmd -> comandos.add(cmd); null }, "Windows 11", 1)
        val r = i.applyAndRestart(dir.resolve("37.msi"), 37, null, emptyList())
        assertIs<ApplyResult.Failed>(r)
        assertEquals("powershell.exe", comandos[0][0])
        assertEquals("cmd.exe", comandos[1][0])
        assertFalse(InstallLock(dir).isActive())
        assertTrue(Files.exists(UpdatePaths(dir).fallbackScript(37)))
    }

    @Test
    fun `processo que fica vivo conta como disparado e a trava fica`() {
        val dir = Files.createTempDirectory("inst")
        val i = MsiInstaller(dir, { _ -> ProcessoQueEspera() }, "Windows 11", 1)
        val r = i.applyAndRestart(dir.resolve("37.msi"), 37, null, emptyList())
        assertEquals(ApplyResult.Started(viaFallback = false), r)
        assertTrue(InstallLock(dir).isActive())
    }

    @Test
    fun `script vai inteiro no EncodedCommand`() {
        val s = MsiInstaller.buildPowerShellScript(1, msi, log, res, lock, exe, emptyList())
        val enc = powerShellCommand(s).last()
        assertEquals(s, String(Base64.getDecoder().decode(enc), Charsets.UTF_16LE))
        assertNotEquals(-1, s.indexOf("João"))
    }
}

/** Dublê de um processo que continua vivo (o script de troca esperando o app sair). O PID é o deste teste. */
internal class ProcessoQueEspera : Process() {
    override fun getOutputStream(): OutputStream = OutputStream.nullOutputStream()
    override fun getInputStream(): InputStream = InputStream.nullInputStream()
    override fun getErrorStream(): InputStream = InputStream.nullInputStream()
    override fun waitFor(): Int = 0
    override fun waitFor(timeout: Long, unit: TimeUnit): Boolean = false
    override fun exitValue(): Int = throw IllegalThreadStateException("vivo")
    override fun destroy() = Unit
    override fun pid(): Long = ProcessHandle.current().pid()
}

class InstallLockAndMachineIdTest {

    @Test
    fun `trava vale por 15 minutos`() {
        val dir = Files.createTempDirectory("lock")
        var agora = 1_000_000L
        val lock = InstallLock(dir) { agora }
        assertFalse(lock.isActive())
        lock.acquire(37)
        assertTrue(lock.isActive())
        agora += InstallLock.VALIDITY_MILLIS - 1
        assertTrue(lock.isActive())
        agora += 1
        assertFalse(lock.isActive())
        // Vencida, ela é apagada.
        assertFalse(Files.exists(UpdatePaths(dir).lock))
    }

    @Test
    fun `trava com processo da troca morto nao vale`() {
        val dir = Files.createTempDirectory("lock")
        val lock = InstallLock(dir)
        val morto = ProcessBuilder(Paths.get(System.getProperty("java.home"), "bin", "java").toString(), "-version")
            .start().also { it.waitFor() }
        lock.acquire(37, installerPid = morto.pid())
        assertFalse(lock.isActive())
    }

    @Test
    fun `id da maquina e UUID e persiste`() {
        val dir = Files.createTempDirectory("mid")
        val a = MachineId(dir).get()
        val b = MachineId(dir).get()
        assertTrue(MachineId.isUuid(a))
        assertEquals(a, b)
    }

    @Test
    fun `id corrompido e refeito`() {
        val dir = Files.createTempDirectory("mid")
        val f = UpdatePaths(dir).machineId
        Files.createDirectories(f.parent)
        Files.write(f, "não é uuid".toByteArray())
        assertTrue(MachineId.isUuid(MachineId(dir).get()))
    }
}
