package br.com.codecacto.kmplib.desktopupdate

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopUpdateServiceTest {

    private val jsonHeader = headersOf("Content-Type", "application/json")
    private val dir: Path = Files.createTempDirectory("dupd")

    private class Captured {
        var url: String? = null
        var method: HttpMethod? = null
        var body: String? = null
    }

    private fun config(client: HttpClient) = DesktopUpdateConfig(
        projectSlug = "statushub",
        currentVersionCode = 36,
        publicKeysBase64 = listOf("ja9XAipJtPNKlpDPhKSBn1NcVXE5+qBtCwkmj/58oNk="),
        appDataDirectory = dir,
        executablePath = null,
        httpClient = client,
        channel = DesktopUpdateChannel.BETA,
    )

    private fun service(
        captured: Captured = Captured(),
        status: HttpStatusCode = HttpStatusCode.OK,
        body: String = """{"action":"none"}""",
        throwIo: Boolean = false,
    ): DesktopUpdateService {
        val engine = MockEngine { request ->
            captured.url = request.url.toString()
            captured.method = request.method
            captured.body = request.body.toByteArray().decodeToString()
            if (throwIo) throw IOException("sem rede")
            respond(content = body, status = status, headers = jsonHeader)
        }
        return DesktopUpdateService(config(HttpClient(engine)))
    }

    @Test
    fun `consulta manda os parametros do contrato`() = runTest {
        val cap = Captured()
        service(cap).check()
        assertEquals(HttpMethod.Get, cap.method)
        val url = cap.url!!
        assertTrue(url.startsWith("https://admin-api.codecacto.com.br/public/desktop-update?"))
        assertTrue(url.contains("project=statushub"))
        assertTrue(url.contains("platform=windows"))
        assertTrue(url.contains("canal=beta"))
        assertTrue(url.contains("versionCode=36"))
        val maquina = Regex("maquina=([0-9a-f-]+)").find(url)!!.groupValues[1]
        assertTrue(MachineId.isUuid(maquina))
    }

    @Test
    fun `a maquina e a mesma entre consultas e fica gravada`() = runTest {
        val a = Captured()
        val b = Captured()
        service(a).check()
        service(b).check()
        val ma = Regex("maquina=([0-9a-f-]+)").find(a.url!!)!!.groupValues[1]
        val mb = Regex("maquina=([0-9a-f-]+)").find(b.url!!)!!.groupValues[1]
        assertEquals(ma, mb)
        assertEquals(ma, String(Files.readAllBytes(dir.resolve("atualizacao").resolve("maquina.id"))).trim())
    }

    @Test
    fun `soft com release maior volta a release`() = runTest {
        val body = """{"action":"soft","message":"nova","minVersionCode":10,
            "release":{"versionCode":37,"versionName":"1.0.37","url":"https://d/x.msi","sha256":"${"c".repeat(64)}",
            "tamanho":99,"assinatura":"YQ==","notas":null},"campoNovo":1}"""
        val c = service(body = body).check()
        assertEquals(DesktopUpdateAction.SOFT, c.action)
        assertEquals("nova", c.message)
        assertEquals(37, c.release?.versionCode)
        assertEquals(99L, c.release?.sizeBytes)
    }

    @Test
    fun `falha libera - 500, corpo invalido e rede caida viram none`() = runTest {
        assertEquals(DesktopUpdateCheck.NONE, service(status = HttpStatusCode.InternalServerError).check())
        assertEquals(DesktopUpdateCheck.NONE, service(body = "<html>").check())
        assertEquals(DesktopUpdateCheck.NONE, service(throwIo = true).check())
        assertEquals(DesktopUpdateCheck.NONE, service(status = HttpStatusCode.BadRequest).check())
    }

    @Test
    fun `relato da instalacao e POST com o corpo do contrato`() = runTest {
        val cap = Captured()
        val ok = service(cap, status = HttpStatusCode.NoContent, body = "").reportInstalled(1603)
        assertTrue(ok)
        assertEquals(HttpMethod.Post, cap.method)
        assertTrue(cap.url!!.endsWith("/public/desktop-update/instalado"))
        val obj = Json.parseToJsonElement(cap.body!!).jsonObject
        assertEquals("statushub", obj["project"]!!.jsonPrimitive.content)
        assertEquals("windows", obj["platform"]!!.jsonPrimitive.content)
        assertEquals("beta", obj["canal"]!!.jsonPrimitive.content)
        assertEquals("36", obj["versionCode"]!!.jsonPrimitive.content)
        assertEquals("1603", obj["resultado"]!!.jsonPrimitive.content)
        assertTrue(MachineId.isUuid(obj["maquina"]!!.jsonPrimitive.content))
    }

    @Test
    fun `argumento de reabertura perigoso e recusado na config`() {
        assertFailsWith<IllegalArgumentException> {
            config(HttpClient(MockEngine { respond("") })).copy(relaunchArgs = listOf("--bandeja & calc"))
        }
    }

    @Test
    fun `relato sem resultado manda null e falha nao lanca`() = runTest {
        val cap = Captured()
        service(cap, status = HttpStatusCode.NoContent, body = "").reportInstalled(null)
        assertTrue(cap.body!!.contains("\"resultado\":null"))
        assertFalse(service(throwIo = true).reportInstalled(0))
    }
}
