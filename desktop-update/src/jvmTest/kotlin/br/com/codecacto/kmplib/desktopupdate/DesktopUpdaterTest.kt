package br.com.codecacto.kmplib.desktopupdate

import br.com.codecacto.kmplib.appupdate.AppUpdateStatus
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopUpdaterTest {

    private val keys = TestKeys()
    private val conteudo = "MSI".repeat(1000).toByteArray()
    private val dir: Path = Files.createTempDirectory("updater")
    private val paths = UpdatePaths(dir)
    private val posts = mutableListOf<String>()
    private val json = Json { encodeDefaults = true }

    private fun respostaSoft(release: DesktopRelease) =
        """{"action":"soft","release":${json.encodeToString(DesktopRelease.serializer(), release)}}"""

    private fun updater(
        scope: CoroutineScope,
        resposta: String,
        os: String = "Windows 11",
        launcher: ProcessLauncher = ProcessLauncher { ProcessoQueEspera() },
        saidas: AtomicInteger = AtomicInteger(),
        agora: Long = 1_000_000_000L,
        minuto: Int = 12 * 60,
        policy: UpdateMomentPolicy = UpdateMomentPolicy(),
    ): DesktopUpdater {
        val engine = MockEngine { req ->
            if (req.method == HttpMethod.Post) {
                synchronized(posts) { posts.add(req.url.encodedPath) }
                respond("", HttpStatusCode.NoContent)
            } else {
                respond(resposta, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
            }
        }
        val config = DesktopUpdateConfig(
            projectSlug = "statushub",
            currentVersionCode = 36,
            publicKeysBase64 = listOf(keys.publicBase64),
            appDataDirectory = dir,
            executablePath = dir.resolve("StatusHub.exe"),
            httpClient = HttpClient(engine),
            relaunchArgs = listOf("--bandeja"),
        )
        return DesktopUpdater(
            config = config,
            onExitRequired = { saidas.incrementAndGet() },
            policy = policy,
            scope = scope,
            service = DesktopUpdateService(config),
            verifier = UpdateVerifier(config.publicKeysBase64),
            downloader = MsiDownloader(paths),
            installer = MsiInstaller(dir, launcher, os, 1),
            clock = { agora },
            minuteOfDay = { minuto },
            osName = os,
        )
    }

    /** Espera em tempo REAL (o MockEngine e o `Dispatchers.IO` não andam com o relógio virtual do `runTest`). */
    private suspend fun aguardar(condicao: () -> Boolean) = withContext(Dispatchers.Default) {
        withTimeout(10_000) { while (!condicao()) delay(10) }
    }

    /** O MSI já está no disco (o download em si é coberto pelo [MsiDownloaderTest]). */
    private fun msiNoDisco(release: DesktopRelease) {
        Files.createDirectories(paths.directory)
        Files.write(paths.msi(release.versionCode), conteudo)
    }

    @Test
    fun `fora do Windows fica indisponivel e nao faz nada`() = runTest {
        val u = updater(this, """{"action":"hard"}""", os = "Mac OS X")
        assertEquals(DesktopUpdateState.Unavailable, u.state.value)
        assertEquals(DesktopUpdateCheck.NONE, u.checkNow())
        u.start()
        u.applyNow()
        assertFalse(u.onQuitting())
        assertEquals(AppUpdateStatus.None, u.appServiceStatus().update)
        val l = u.handleLaunchArgs(arrayOf("--bandeja", "--atualizado", "0"))
        assertEquals(listOf("--bandeja"), l.args)
        assertNull(l.outcome)
        assertEquals(DesktopUpdateState.Unavailable, u.state.value)
    }

    @Test
    fun `consulta, confere, fica pronta e aplica quando ocioso`() = runTest {
        val release = signedRelease(keys, conteudo)
        msiNoDisco(release)
        val saidas = AtomicInteger()
        val u = updater(this, respostaSoft(release), saidas = saidas)
        val check = u.checkNow()
        assertEquals(DesktopUpdateAction.SOFT, check.action)
        val pronta = u.state.first { it is DesktopUpdateState.Ready } as DesktopUpdateState.Ready
        assertEquals(DesktopUpdateUrgency.SOFT, pronta.urgency)
        assertIs<AppUpdateStatus.Soft>(u.appServiceStatus().update)

        u.onIdle(queueBusy = true)
        advanceUntilIdle()
        assertIs<DesktopUpdateState.Ready>(u.state.value)

        u.onIdle()
        u.state.first { it is DesktopUpdateState.Applying }
        aguardar { saidas.get() == 1 }
        assertEquals(37, UpdateStateStore(paths).pendingInstallVersionCode())
    }

    @Test
    fun `manifesto adulterado nao chega a ficar pronto`() = runTest {
        val release = signedRelease(keys, conteudo).let { it.copy(url = it.url + "?x=1") }
        msiNoDisco(release)
        val u = updater(this, respostaSoft(release))
        u.checkNow()
        val f = u.state.first { it is DesktopUpdateState.Failed } as DesktopUpdateState.Failed
        assertEquals(DesktopUpdateFailureKind.MANIFEST_REJECTED, f.failure.kind)
        assertEquals("BAD_SIGNATURE", f.failure.detail)
    }

    @Test
    fun `MSI trocado no disco e recusado pelo hash`() = runTest {
        val release = signedRelease(keys, conteudo)
        Files.createDirectories(paths.directory)
        Files.write(paths.msi(37), conteudo.copyOf().also { it[0] = 0 })
        val u = updater(this, respostaSoft(release))
        u.checkNow()
        val f = u.state.first { it is DesktopUpdateState.Failed } as DesktopUpdateState.Failed
        assertEquals(DesktopUpdateFailureKind.HASH_MISMATCH, f.failure.kind)
        assertFalse(Files.exists(paths.msi(37)))
    }

    @Test
    fun `ao sair aplica sem reabrir e sem pedir para sair`() = runTest {
        val release = signedRelease(keys, conteudo)
        msiNoDisco(release)
        val saidas = AtomicInteger()
        val u = updater(this, respostaSoft(release), saidas = saidas)
        u.checkNow()
        u.state.first { it is DesktopUpdateState.Ready }
        assertTrue(u.onQuitting())
        assertIs<DesktopUpdateState.Applying>(u.state.value)
        assertEquals(0, saidas.get())
    }

    @Test
    fun `totem fora da janela noturna nao aplica`() = runTest {
        val release = signedRelease(keys, conteudo)
        msiNoDisco(release)
        val u = updater(this, respostaSoft(release), minuto = 14 * 60, policy = UpdateMomentPolicy(NightWindow.hours(2, 5)))
        u.checkNow()
        u.state.first { it is DesktopUpdateState.Ready }
        u.onIdle()
        advanceUntilIdle()
        assertIs<DesktopUpdateState.Ready>(u.state.value)
    }

    @Test
    fun `PowerShell e cmd barrados - falha e espera 6 h`() = runTest {
        val release = signedRelease(keys, conteudo)
        msiNoDisco(release)
        val u = updater(this, respostaSoft(release), launcher = ProcessLauncher { null })
        u.checkNow()
        u.state.first { it is DesktopUpdateState.Ready }
        assertFalse(u.onQuitting())
        val f = u.state.value as DesktopUpdateState.Failed
        assertEquals(DesktopUpdateFailureKind.INSTALLER_NOT_STARTED, f.failure.kind)
        assertEquals(1_000_000_000L + UpdateBackoff.FAILURE_BACKOFF_MILLIS, f.retryAtMillis)
        assertNull(UpdateStateStore(paths).pendingInstallVersionCode())
    }

    @Test
    fun `volta com sucesso apaga o MSI, limpa os args e relata`() = runTest {
        msiNoDisco(signedRelease(keys, conteudo))
        UpdateStateStore(paths).setPendingInstall(37)
        val u = updater(this, """{"action":"none"}""")
        val l = u.handleLaunchArgs(arrayOf("--bandeja", "--atualizado", "3010"))
        assertEquals(listOf("--bandeja"), l.args)
        assertEquals(InstallOutcome(3010), l.outcome)
        assertFalse(l.exitBecauseInstalling)
        assertFalse(Files.exists(paths.msi(37)))
        aguardar { synchronized(posts) { posts.isNotEmpty() } }
        assertEquals(listOf("/public/desktop-update/instalado"), posts)
    }

    @Test
    fun `volta com falha manda o fim do log sem o usuario e espera 6 h`() = runTest {
        UpdateStateStore(paths).setPendingInstall(37)
        Files.createDirectories(paths.directory)
        val log = "MSI (s): Note: C:\\Users\\joao\\AppData\\x\r\n" +
            "Property(C): LogonUser = joao\r\nProperty(S): ComputerName = PC-RECEPCAO\r\n" +
            "MSI (s): falha de ACME\\joao em PC-RECEPCAO\r\nProduct: StatusHub -- Installation failed.\r\n"
        Files.write(paths.log(37), byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + log.toByteArray(Charsets.UTF_16LE))
        val falhas = mutableListOf<DesktopUpdateFailure>()
        val engine = MockEngine { respond("", HttpStatusCode.NoContent) }
        val config = DesktopUpdateConfig(
            projectSlug = "statushub",
            currentVersionCode = 36,
            publicKeysBase64 = listOf(keys.publicBase64),
            appDataDirectory = dir,
            executablePath = null,
            httpClient = HttpClient(engine),
            onFailure = { falhas.add(it) },
        )
        val u = DesktopUpdater(
            config, {}, UpdateMomentPolicy(), this, DesktopUpdateService(config), UpdateVerifier(config.publicKeysBase64),
            MsiDownloader(paths), MsiInstaller(dir, { null }, "Windows 11", 1), { 5L }, { 0 }, "Windows 11",
        )
        val l = u.handleLaunchArgs(arrayOf("--atualizado", "1603"))
        assertEquals(InstallOutcome(1603), l.outcome)
        val f = falhas.single()
        assertEquals(DesktopUpdateFailureKind.INSTALL_FAILED, f.kind)
        assertEquals(1603, f.exitCode)
        assertEquals(37, f.versionCode)
        assertTrue(f.detail!!.contains("Installation failed"))
        assertFalse(f.detail!!.contains("joao"))
        assertFalse(f.detail!!.contains("Property("))
        assertFalse(f.detail!!.contains("ACME"))
        assertIs<DesktopUpdateState.Failed>(u.state.value)
        advanceUntilIdle()
    }

    @Test
    fun `cauda do log mascara o computador vindo do ambiente`() {
        Files.createDirectories(paths.directory)
        Files.write(paths.log(37), "Erro no PC-RECEPCAO\nProperty(S): ComputerName = PC-RECEPCAO\n".toByteArray())
        val cauda = DesktopUpdater.readLogTail(paths.log(37), DesktopUpdater.environmentIdentity { if (it == "COMPUTERNAME") "PC-RECEPCAO" else null })
        assertEquals("Erro no …", cauda)
    }

    @Test
    fun `resultado gravado pela troca do Sair e lido na proxima abertura`() = runTest {
        Files.createDirectories(paths.directory)
        Files.write(paths.result, "0".toByteArray())
        val u = updater(this, """{"action":"none"}""")
        val l = u.handleLaunchArgs(arrayOf())
        assertEquals(InstallOutcome(0), l.outcome)
        assertFalse(Files.exists(paths.result))
        advanceUntilIdle()
    }

    @Test
    fun `instalacao em andamento manda o main sair`() = runTest {
        InstallLock(dir) { 1_000_000_000L }.acquire(37)
        val u = updater(TestScope(), """{"action":"none"}""")
        assertTrue(u.handleLaunchArgs(arrayOf("--bandeja")).exitBecauseInstalling)
        // Com o --atualizado, é a volta da própria troca: segue.
        assertFalse(u.handleLaunchArgs(arrayOf("--atualizado", "0")).exitBecauseInstalling)
    }
}
