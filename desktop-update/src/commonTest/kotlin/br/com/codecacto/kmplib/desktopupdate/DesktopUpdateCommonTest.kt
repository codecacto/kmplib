package br.com.codecacto.kmplib.desktopupdate

import br.com.codecacto.kmplib.appupdate.AppUpdateStatus
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val SHA = "a".repeat(64)

private fun release(
    versionCode: Int = 37,
    url: String = "https://downloads.codecacto.com.br/statushub/1.0.37/StatusHub-1.0.37.msi",
    sha256: String = SHA,
    size: Long = 123_456_789,
) = DesktopRelease(versionCode, "1.0.37", url, sha256, size, "c2ln", null)

class DesktopUpdateSignedPayloadTest {

    @Test
    fun `mensagem canonica tem as 8 linhas na ordem do contrato e sem quebra no fim`() {
        val msg = DesktopUpdateSignedPayload.canonical("statushub", "windows", release())
        assertEquals(
            "codecacto-desktop-update-v1\n" +
                "statushub\n" +
                "windows\n" +
                "37\n" +
                "1.0.37\n" +
                "https://downloads.codecacto.com.br/statushub/1.0.37/StatusHub-1.0.37.msi\n" +
                SHA + "\n" +
                "123456789",
            msg,
        )
        assertEquals(8, msg.split('\n').size)
        assertFalse(msg.endsWith("\n"))
    }

    @Test
    fun `canal e notas nao entram na mensagem`() {
        val a = DesktopUpdateSignedPayload.canonical("p", "windows", release().copy(notes = "x"))
        val b = DesktopUpdateSignedPayload.canonical("p", "windows", release().copy(notes = "y"))
        assertEquals(a, b)
    }

    @Test
    fun `campo com quebra de linha e recusado`() {
        assertFailsWith<IllegalArgumentException> {
            DesktopUpdateSignedPayload.canonical("p", "windows", release().copy(versionName = "1.0\n37"))
        }
        assertFailsWith<IllegalArgumentException> {
            DesktopUpdateSignedPayload.canonical("", "windows", release())
        }
    }

    @Test
    fun `bytes sao UTF-8 da mensagem`() {
        val r = release()
        assertTrue(
            DesktopUpdateSignedPayload.canonicalBytes("p", "windows", r)
                .contentEquals(DesktopUpdateSignedPayload.canonical("p", "windows", r).encodeToByteArray()),
        )
    }
}

class DesktopUpdateModelsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `json do contrato decodifica com os nomes em portugues`() {
        val body = """
            {"action":"soft","message":null,"minVersionCode":12,
             "release":{"versionCode":37,"versionName":"1.0.37","url":"https://x/y.msi","sha256":"$SHA",
                        "tamanho":10,"assinatura":"abc","notas":"novidades"}}
        """.trimIndent()
        val r = json.decodeFromString(DesktopUpdateResponse.serializer(), body)
        assertEquals("soft", r.action)
        assertEquals(10L, r.release!!.sizeBytes)
        assertEquals("abc", r.release!!.signature)
        assertEquals("novidades", r.release!!.notes)
    }

    @Test
    fun `soft com release maior vira SOFT`() {
        val c = DesktopUpdateResponse("soft", release = release(versionCode = 37)).toCheck(currentVersionCode = 36)
        assertEquals(DesktopUpdateAction.SOFT, c.action)
        assertEquals(37, c.release?.versionCode)
    }

    @Test
    fun `release igual ou menor que a instalada e descartada`() {
        assertEquals(DesktopUpdateCheck.NONE, DesktopUpdateResponse("soft", release = release(37)).toCheck(37))
        assertEquals(DesktopUpdateCheck.NONE, DesktopUpdateResponse("soft", release = release(30)).toCheck(37))
    }

    @Test
    fun `release sem forma e descartada`() {
        assertEquals(DesktopUpdateCheck.NONE, DesktopUpdateResponse("soft", release = release(url = "http://x")).toCheck(1))
        assertEquals(DesktopUpdateCheck.NONE, DesktopUpdateResponse("soft", release = release(sha256 = "ABC")).toCheck(1))
        assertEquals(DesktopUpdateCheck.NONE, DesktopUpdateResponse("soft", release = release(size = 0)).toCheck(1))
        assertEquals(DesktopUpdateCheck.NONE, DesktopUpdateResponse("soft", release = release(versionCode = 70000)).toCheck(1))
    }

    @Test
    fun `hard continua hard mesmo sem release`() {
        val c = DesktopUpdateResponse("hard", message = "atualize").toCheck(5)
        assertEquals(DesktopUpdateAction.HARD, c.action)
        assertNull(c.release)
        assertEquals(AppUpdateStatus.Hard(storeUrl = null, message = "atualize"), c.toAppUpdateStatus())
    }

    @Test
    fun `acao desconhecida vira none`() {
        assertEquals(DesktopUpdateCheck.NONE, DesktopUpdateResponse("talvez", release = release()).toCheck(1))
        assertEquals(DesktopUpdateAction.NONE, DesktopUpdateAction.parse(null))
        assertEquals(DesktopUpdateAction.HARD, DesktopUpdateAction.parse(" HARD "))
    }

    @Test
    fun `soft mapeia para o Soft do appupdate com o nome da versao`() {
        val c = DesktopUpdateResponse("soft", message = "m", release = release()).toCheck(1)
        assertEquals(AppUpdateStatus.Soft(null, "m", "1.0.37"), c.toAppUpdateStatus())
        assertEquals(AppUpdateStatus.None, DesktopUpdateCheck.NONE.toAppUpdateStatus())
    }

    @Test
    fun `toString nao mostra a query da url`() {
        val r = release(url = "https://x/y.msi?token=segredo")
        assertFalse(r.toString().contains("segredo"))
    }

    @Test
    fun `progresso do download fica entre 0 e 1`() {
        assertEquals(0.5f, DesktopUpdateState.Downloading(release(), 50, 100).progress)
        assertEquals(0f, DesktopUpdateState.Downloading(release(), 50, 0).progress)
        assertEquals(1f, DesktopUpdateState.Downloading(release(), 150, 100).progress)
    }
}

class UpdateMomentPolicyTest {

    private fun input(
        urgency: DesktopUpdateUrgency = DesktopUpdateUrgency.SOFT,
        idle: Boolean = true,
        quitting: Boolean = false,
        busy: Boolean = false,
        minute: Int = 12 * 60,
    ) = UpdateMomentInput(urgency, idle, quitting, busy, minute)

    @Test
    fun `fila ocupada sempre espera, ate no hard e ao sair`() {
        val p = UpdateMomentPolicy()
        assertEquals(UpdateMoment.WAIT, p.decide(input(busy = true)))
        assertEquals(UpdateMoment.WAIT, p.decide(input(urgency = DesktopUpdateUrgency.HARD, busy = true)))
        assertEquals(UpdateMoment.WAIT, p.decide(input(quitting = true, busy = true)))
    }

    @Test
    fun `ao sair aplica, a nao ser que o app desligue isso`() {
        assertEquals(UpdateMoment.APPLY_NOW, UpdateMomentPolicy().decide(input(idle = false, quitting = true)))
        assertEquals(UpdateMoment.WAIT, UpdateMomentPolicy(applyOnQuit = false).decide(input(quitting = true)))
    }

    @Test
    fun `hard aplica na hora`() {
        val p = UpdateMomentPolicy(nightWindow = NightWindow.hours(2, 5))
        assertEquals(UpdateMoment.APPLY_NOW, p.decide(input(urgency = DesktopUpdateUrgency.HARD, idle = false)))
    }

    @Test
    fun `colaborador - ocioso aplica, em uso fica para o sair`() {
        val p = UpdateMomentPolicy()
        assertEquals(UpdateMoment.APPLY_NOW, p.decide(input(idle = true)))
        assertEquals(UpdateMoment.ON_QUIT, p.decide(input(idle = false)))
        assertEquals(UpdateMoment.ON_QUIT, UpdateMomentPolicy(applyWhenIdle = false).decide(input(idle = true)))
    }

    @Test
    fun `totem - so na janela noturna e ocioso`() {
        val p = UpdateMomentPolicy(nightWindow = NightWindow.hours(2, 5))
        assertEquals(UpdateMoment.APPLY_NOW, p.decide(input(minute = 3 * 60)))
        assertEquals(UpdateMoment.WAIT, p.decide(input(minute = 3 * 60, idle = false)))
        assertEquals(UpdateMoment.WAIT, p.decide(input(minute = 5 * 60)))
        assertEquals(UpdateMoment.WAIT, p.decide(input(minute = 14 * 60)))
    }

    @Test
    fun `janela que atravessa a meia-noite`() {
        val j = NightWindow.hours(22, 2)
        assertTrue(j.contains(23 * 60))
        assertTrue(j.contains(0))
        assertTrue(j.contains(60))
        assertFalse(j.contains(2 * 60))
        assertFalse(j.contains(12 * 60))
        assertFalse(NightWindow(60, 60).contains(60))
        assertFailsWith<IllegalArgumentException> { NightWindow(-1, 10) }
    }
}

class UpdateBackoffTest {

    private val h = 60L * 60 * 1000

    @Test
    fun `sem falha pode tentar`() {
        assertTrue(UpdateBackoff.canAttempt(null, 0))
        assertNull(UpdateBackoff.nextAttemptAt(null, 0))
    }

    @Test
    fun `espera 6 horas depois de uma falha`() {
        val falha = 1_000_000L
        assertFalse(UpdateBackoff.canAttempt(falha, falha + 5 * h))
        assertEquals(falha + 6 * h, UpdateBackoff.nextAttemptAt(falha, falha + h))
        assertTrue(UpdateBackoff.canAttempt(falha, falha + 6 * h))
    }

    @Test
    fun `relogio que voltou libera`() {
        assertTrue(UpdateBackoff.canAttempt(10 * h, h))
    }

    @Test
    fun `so windows tem atualizador`() {
        assertTrue(isWindowsOs("Windows 11"))
        assertFalse(isWindowsOs("Mac OS X"))
        assertFalse(isWindowsOs("Linux"))
        assertFalse(isWindowsOs(null))
    }
}

class DesktopUpdateLaunchArgsTest {

    @Test
    fun `parse das duas formas`() {
        assertEquals(InstallOutcome(0), DesktopUpdateLaunchArgs.parse(listOf("--bandeja", "--atualizado", "0")))
        assertEquals(InstallOutcome(3010), DesktopUpdateLaunchArgs.parse(listOf("--atualizado=3010")))
        assertEquals(InstallOutcome(1603), DesktopUpdateLaunchArgs.parse(listOf("--atualizado", "1603", "--x")))
    }

    @Test
    fun `sem a flag e abertura comum`() {
        assertNull(DesktopUpdateLaunchArgs.parse(listOf("--bandeja")))
        assertNull(DesktopUpdateLaunchArgs.parse(emptyList()))
    }

    @Test
    fun `codigo ilegivel ou ausente e falha desconhecida`() {
        assertEquals(InstallOutcome(MsiExitCodes.UNKNOWN), DesktopUpdateLaunchArgs.parse(listOf("--atualizado")))
        assertEquals(InstallOutcome(MsiExitCodes.UNKNOWN), DesktopUpdateLaunchArgs.parse(listOf("--atualizado", "x")))
        assertFalse(InstallOutcome(MsiExitCodes.UNKNOWN).success)
    }

    @Test
    fun `sucesso so com 0 e 3010`() {
        assertTrue(InstallOutcome(0).success)
        assertTrue(InstallOutcome(3010).success)
        assertFalse(InstallOutcome(1603).success)
        assertFalse(InstallOutcome(1618).success)
    }

    @Test
    fun `strip tira a flag e o codigo e deixa o resto`() {
        assertEquals(listOf("--bandeja"), DesktopUpdateLaunchArgs.strip(listOf("--bandeja", "--atualizado", "0")))
        assertEquals(listOf("--bandeja"), DesktopUpdateLaunchArgs.strip(listOf("--atualizado=0", "--bandeja")))
        assertEquals(listOf("--bandeja"), DesktopUpdateLaunchArgs.strip(listOf("--atualizado", "--bandeja")))
    }

    @Test
    fun `log do msiexec perde o nome do usuario`() {
        val linha = """MSI (s) (1C:2C) [10:00:00]: Note: C:\Users\joao.silva\AppData\Local\statushub-desktop\atualizacao\37.msi"""
        val r = redactUserPaths(linha)
        assertFalse(r.contains("joao.silva"))
        assertTrue(r.contains("""C:\Users\…\AppData"""))
        assertFalse(redactUserPaths("c:/users/maria/x").contains("maria"))
    }

    @Test
    fun `log do msiexec sem PII - propriedades, dominio, SID, e-mail e nome do computador`() {
        val log = listOf(
            "MSI (c) (A8:5C) [10:00:01:001]: Product: StatusHub -- Installation failed.",
            "Property(C): LogonUser = joao.silva",
            "Property(S): USERNAME = Joao da Silva",
            "Property(S): UserSID = S-1-5-21-111-222-333-1001",
            "Property(C): ComputerName = PC-RECEPCAO",
            "Property(N): COMPANYNAME = Clinica Bela Vista",
            "MSI (s) (1C:2C) [10:00:00:000]: PROPERTY CHANGE: Adding USERDOMAIN property. Its value is 'ACME'.",
            "MSI (s) (1C:2C) [10:00:02:000]: Note: 1: 1708 user ACME\\joao.silva on PC-RECEPCAO",
            "MSI (s) (1C:2C) [10:00:03:000]: SID S-1-5-21-111-222-333-1001 contato joao@empresa.com.br",
            "MSI (s) (1C:2C) [10:00:04:000]: Path C:\\Users\\joao.silva\\AppData\\Local\\x\\37.msi",
            "MSI (s) (1C:2C) [10:00:05:000]: MainEngineThread is returning 1603",
        ).joinToString("\n")
        val r = redactInstallerLog(log, knownValues = listOf("PC-RECEPCAO", "x"))
        for (pii in listOf("joao", "Joao da Silva", "S-1-5-21", "PC-RECEPCAO", "Clinica Bela Vista", "ACME", "empresa.com.br")) {
            assertFalse(r.contains(pii, ignoreCase = true), "vazou: $pii\n$r")
        }
        assertFalse(r.contains("Property("))
        assertFalse(r.contains("PROPERTY CHANGE"))
        // O que diagnostica a falha fica.
        assertTrue(r.contains("Installation failed"))
        assertTrue(r.contains("returning 1603"))
        assertTrue(r.contains("Note: 1: 1708"))
        // Caminho não vira "domínio\\usuário": AppData\\Local segue legível.
        assertTrue(r.contains("""AppData\Local"""))
        // Valor conhecido curto (1 caractere) não é usado para mascarar.
        assertTrue(r.contains("x"))
    }

    @Test
    fun `linha de propriedade e reconhecida`() {
        assertTrue(isInstallerPropertyLine("Property(S): ProductCode = {X}"))
        assertTrue(isInstallerPropertyLine("MSI (c) (A8:5C) [10:00]: Property( C ): X = 1"))
        assertTrue(isInstallerPropertyLine("PROPERTY CHANGE: Modifying X property."))
        assertFalse(isInstallerPropertyLine("Product: StatusHub -- Installation failed."))
    }

    @Test
    fun `dominio barra usuario solto e mascarado, caminho nao`() {
        assertEquals("conta …\\… falhou", redactInstallerLog("conta ACME\\maria falhou"))
        assertEquals("""pasta x\y\z""", redactInstallerLog("""pasta x\y\z"""))
        assertEquals("""em C:\Windows""", redactInstallerLog("""em C:\Windows"""))
    }

    @Test
    fun `resumo da falha nao carrega detalhe`() {
        val f = DesktopUpdateFailure(DesktopUpdateFailureKind.INSTALL_FAILED, 37, 1603, detail = "log")
        assertEquals("Atualização desktop falhou: INSTALL_FAILED versão=37 msiexec=1603", f.summary())
    }
}
