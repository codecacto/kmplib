package br.com.codecacto.kmplib.desktopupdate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption

/** Resultado de um download. */
internal sealed interface DownloadResult {
    data class Done(val file: Path) : DownloadResult

    /** Falhou; [retainPartial] = o `.parcial` ficou para a retomada. */
    data class Failed(val reason: String, val retainPartial: Boolean) : DownloadResult
}

/**
 * Baixa o MSI para `<versão>.msi.parcial` com retomada por `Range`, confere o tamanho e troca para `<versão>.msi`
 * com movimento atômico (o arquivo inteiro aparece de uma vez, ou não aparece).
 *
 * Usa `HttpURLConnection` (só `java.base`) e não o `HttpClient` do app: o teto de tempo do `createHttpClient` vale
 * para a chamada INTEIRA, e um MSI de 200 MB numa rede fraca passa dele. Aqui os tetos são de conexão e de
 * leitura parada (sem dado por [readTimeoutMillis]), não de duração. Proxy: o da JVM (`-Djava.net.useSystemProxies=true`
 * no lançador do jpackage, ver a referência).
 *
 * O SHA-256 NÃO é conferido aqui — é do [UpdateVerifier], que roda depois e de novo antes de instalar.
 */
internal class MsiDownloader(
    private val paths: UpdatePaths,
    private val requireHttps: Boolean = true,
    private val maxBytesPerSecond: Long? = null,
    private val connectTimeoutMillis: Int = 30_000,
    private val readTimeoutMillis: Int = 60_000,
) {

    suspend fun download(release: DesktopRelease, onProgress: (downloaded: Long, total: Long) -> Unit): DownloadResult =
        withContext(Dispatchers.IO) {
            if (requireHttps && !release.url.startsWith("https://")) {
                return@withContext DownloadResult.Failed("url não é https", retainPartial = false)
            }
            Files.createDirectories(paths.directory)
            val final = paths.msi(release.versionCode)
            val parcial = paths.partial(release.versionCode)
            val total = release.sizeBytes

            // Já baixado inteiro numa rodada anterior (o hash é conferido por quem chama).
            if (Files.isRegularFile(final) && Files.size(final) == total) {
                onProgress(total, total)
                return@withContext DownloadResult.Done(final)
            }
            Files.deleteIfExists(final)

            var existente = if (Files.isRegularFile(parcial)) Files.size(parcial) else 0L
            if (existente > total) {
                Files.deleteIfExists(parcial)
                existente = 0L
            }
            if (existente == total) return@withContext finish(parcial, final)

            val conn = (URI(release.url).toURL().openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMillis
                readTimeout = readTimeoutMillis
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("Accept-Encoding", "identity")
                if (existente > 0) setRequestProperty("Range", "bytes=$existente-")
            }
            try {
                val codigo = conn.responseCode
                val inicio: Long = when (codigo) {
                    HttpURLConnection.HTTP_PARTIAL -> {
                        val inicioDoServidor = parseContentRangeStart(conn.getHeaderField("Content-Range"))
                        if (inicioDoServidor != existente) {
                            // Servidor respondeu outro pedaço: recomeçar do zero é o único jeito seguro.
                            Files.deleteIfExists(parcial)
                            return@withContext DownloadResult.Failed("Content-Range inesperado", retainPartial = false)
                        }
                        existente
                    }
                    HttpURLConnection.HTTP_OK -> 0L
                    416 -> {
                        // "Range não satisfatório": o parcial não bate com o arquivo do servidor.
                        Files.deleteIfExists(parcial)
                        return@withContext DownloadResult.Failed("HTTP 416", retainPartial = false)
                    }
                    else -> return@withContext DownloadResult.Failed("HTTP $codigo", retainPartial = true)
                }
                if (requireHttps && conn.url.protocol != "https") {
                    return@withContext DownloadResult.Failed("redirecionado para fora do https", retainPartial = true)
                }

                val opcoes = if (inicio == 0L) {
                    arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)
                } else {
                    arrayOf(StandardOpenOption.CREATE, StandardOpenOption.WRITE, StandardOpenOption.APPEND)
                }
                var baixado = inicio
                onProgress(baixado, total)
                val comecoDoTrecho = System.nanoTime()
                var bytesDoTrecho = 0L
                FileChannel.open(parcial, *opcoes).use { canal ->
                    conn.inputStream.use { entrada ->
                        val buffer = ByteArray(BUFFER_BYTES)
                        while (true) {
                            ensureActive()
                            val n = entrada.read(buffer)
                            if (n < 0) break
                            if (n == 0) continue
                            if (baixado + n > total) {
                                canal.close()
                                Files.deleteIfExists(parcial)
                                return@withContext DownloadResult.Failed("arquivo maior que o manifesto", retainPartial = false)
                            }
                            val bb = ByteBuffer.wrap(buffer, 0, n)
                            while (bb.hasRemaining()) canal.write(bb)
                            baixado += n
                            bytesDoTrecho += n
                            onProgress(baixado, total)
                            throttle(bytesDoTrecho, comecoDoTrecho)
                        }
                        canal.force(true)
                    }
                }
                if (baixado != total) {
                    return@withContext DownloadResult.Failed("download incompleto", retainPartial = true)
                }
                finish(parcial, final)
            } catch (e: IOException) {
                DownloadResult.Failed(e.javaClass.simpleName, retainPartial = true)
            } finally {
                conn.disconnect()
            }
        }

    private suspend fun throttle(bytes: Long, startNanos: Long) {
        val teto = maxBytesPerSecond ?: return
        if (teto <= 0) return
        val esperadoMillis = bytes * 1000 / teto
        val decorridoMillis = (System.nanoTime() - startNanos) / 1_000_000
        if (esperadoMillis > decorridoMillis) delay(esperadoMillis - decorridoMillis)
    }

    private fun finish(parcial: Path, final: Path): DownloadResult = try {
        try {
            Files.move(parcial, final, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(parcial, final, StandardCopyOption.REPLACE_EXISTING)
        }
        DownloadResult.Done(final)
    } catch (e: IOException) {
        DownloadResult.Failed(e.javaClass.simpleName, retainPartial = true)
    }

    companion object {
        private const val BUFFER_BYTES = 1 shl 16

        /** `bytes 100-199/200` → 100. `null` se ausente ou sem forma. */
        fun parseContentRangeStart(header: String?): Long? {
            val h = header?.trim() ?: return null
            if (!h.startsWith("bytes ", ignoreCase = true)) return null
            return h.substring(6).substringBefore('-').trim().toLongOrNull()
        }
    }
}
