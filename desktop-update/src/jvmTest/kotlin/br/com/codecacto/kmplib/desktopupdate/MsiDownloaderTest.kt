package br.com.codecacto.kmplib.desktopupdate

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.test.runTest
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Servidor HTTP local de verdade (o da JDK), com `Range` — o download usa `HttpURLConnection`, não o Ktor. */
class MsiDownloaderTest {

    private val conteudo = ByteArray(300_000) { (it % 251).toByte() }
    private val ranges = mutableListOf<String?>()
    private var ignorarRange = false
    private val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/x.msi") { ex ->
            val range = ex.requestHeaders.getFirst("Range")
            synchronized(ranges) { ranges.add(range) }
            val inicio = range?.removePrefix("bytes=")?.substringBefore('-')?.toLongOrNull()
            if (inicio != null && !ignorarRange) {
                val parte = conteudo.copyOfRange(inicio.toInt(), conteudo.size)
                ex.responseHeaders.add("Content-Range", "bytes $inicio-${conteudo.size - 1}/${conteudo.size}")
                ex.sendResponseHeaders(206, parte.size.toLong())
                ex.responseBody.use { it.write(parte) }
            } else {
                ex.sendResponseHeaders(200, conteudo.size.toLong())
                ex.responseBody.use { it.write(conteudo) }
            }
        }
        start()
    }
    private val url = "http://127.0.0.1:${server.address.port}/x.msi"
    private val dir = Files.createTempDirectory("dl")
    private val paths = UpdatePaths(dir)
    private val release = DesktopRelease(37, "1.0.37", url, sha256Hex(conteudo), conteudo.size.toLong(), "x")

    @AfterTest
    fun parar() = server.stop(0)

    private fun downloader() = MsiDownloader(paths, requireHttps = false)

    @Test
    fun `baixa inteiro e troca o parcial pelo final`() = runTest {
        val r = downloader().download(release) { _, _ -> }
        assertIs<DownloadResult.Done>(r)
        assertTrue(conteudo.contentEquals(Files.readAllBytes(paths.msi(37))))
        assertFalse(Files.exists(paths.partial(37)))
        assertNull(ranges.single())
    }

    @Test
    fun `retoma do parcial com Range`() = runTest {
        Files.createDirectories(paths.directory)
        Files.write(paths.partial(37), conteudo.copyOfRange(0, 100_000))
        var ultimo = 0L
        val r = downloader().download(release) { baixado, _ -> ultimo = baixado }
        assertIs<DownloadResult.Done>(r)
        assertEquals("bytes=100000-", ranges.single())
        assertEquals(conteudo.size.toLong(), ultimo)
        assertTrue(conteudo.contentEquals(Files.readAllBytes(paths.msi(37))))
    }

    @Test
    fun `servidor que ignora Range recomeca do zero sem duplicar`() = runTest {
        ignorarRange = true
        Files.createDirectories(paths.directory)
        Files.write(paths.partial(37), conteudo.copyOfRange(0, 100_000))
        val r = downloader().download(release) { _, _ -> }
        assertIs<DownloadResult.Done>(r)
        assertTrue(conteudo.contentEquals(Files.readAllBytes(paths.msi(37))))
    }

    @Test
    fun `arquivo maior que o manifesto e recusado`() = runTest {
        val r = downloader().download(release.copy(sizeBytes = 1000)) { _, _ -> }
        assertIs<DownloadResult.Failed>(r)
        assertFalse(Files.exists(paths.msi(37)))
        assertFalse(Files.exists(paths.partial(37)))
    }

    @Test
    fun `ja baixado nao baixa de novo`() = runTest {
        Files.createDirectories(paths.directory)
        Files.write(paths.msi(37), conteudo)
        assertIs<DownloadResult.Done>(downloader().download(release) { _, _ -> })
        assertTrue(ranges.isEmpty())
    }

    @Test
    fun `exige https em producao`() = runTest {
        val r = MsiDownloader(paths).download(release) { _, _ -> }
        assertIs<DownloadResult.Failed>(r)
        assertTrue(ranges.isEmpty())
    }

    @Test
    fun `cabecalho Content-Range`() {
        assertEquals(100L, MsiDownloader.parseContentRangeStart("bytes 100-199/200"))
        assertNull(MsiDownloader.parseContentRangeStart(null))
        assertNull(MsiDownloader.parseContentRangeStart("items 1-2/3"))
    }
}
