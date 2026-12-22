package br.com.codecacto.kmplib.platform

import br.com.codecacto.kmplib.core.util.AppLogger
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path

internal const val OPEN_TEMP_DIRECTORY: String = "kmplib_open"
internal const val SHARE_TEMP_DIRECTORY: String = "kmplib_share"

/**
 * Arquivo novo em `<tmp>/kmplib-<appId>/<dir>/<uuid>/<nome>` — o nome que a pessoa verá no app que
 * abrir o arquivo é o original (sem prefixo), e a subpasta única evita colisão entre dois envios.
 */
internal fun desktopTempFile(dir: String, fileName: String): Path {
    val seguro = fileName.replace(Regex("""[\\/:*?"<>|\u0000-\u001f]"""), "_").ifBlank { "arquivo" }
    val pasta = DesktopFiles.tempDirectory(dir).resolve(java.util.UUID.randomUUID().toString())
    Files.createDirectories(pasta)
    return pasta.resolve(seguro)
}

/** Desktop: apaga, nas pastas temporárias da lib deste app, o que passou de [olderThanMillis]. */
internal actual fun clearPlatformTemporaryFiles(olderThanMillis: Long): Int =
    cleanUpDesktopTemporaryFiles(DesktopFiles.tempRoot(), olderThanMillis).deleted

/** A limpeza de [root], dizendo o que o sistema não deixou apagar. Pasta que não se lê conta como sobra. */
internal fun cleanUpDesktopTemporaryFiles(root: Path, olderThanMillis: Long): SharedFilesCleanup {
    if (!Files.isDirectory(root)) return SharedFilesCleanup(deleted = 0, remaining = if (Files.exists(root)) 1 else 0)
    val now = System.currentTimeMillis()
    var deleted = 0
    var remaining = 0
    try {
        val paths = Files.walk(root).use { stream -> stream.sorted(Comparator.reverseOrder()).toList() }
        paths.filter { it != root }.forEach { path ->
            val isDirectory = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
            try {
                if (isDirectory) {
                    val empty = Files.list(path).use { !it.findAny().isPresent }
                    if (empty) Files.deleteIfExists(path)
                } else {
                    val lastModified = Files.getLastModifiedTime(path, LinkOption.NOFOLLOW_LINKS).toMillis()
                    if (shouldPurgeSharedFile(lastModified, now, olderThanMillis) && Files.deleteIfExists(path)) deleted++
                }
            } catch (e: Exception) {
                // Pasta vazia que não sai não guarda dado nenhum; o que conta é o arquivo.
                if (!isDirectory) remaining++
                AppLogger.w("KmpLibTempFiles", "falha ao apagar temporário: ${e::class.simpleName}")
            }
        }
    } catch (e: Exception) {
        remaining++
        AppLogger.w("KmpLibTempFiles", "falha ao limpar temporários: ${e::class.simpleName}")
    }
    return SharedFilesCleanup(deleted, remaining)
}

/** Desktop: a lib não grava foto de câmera no desktop (sem câmera do sistema). */
actual fun clearCameraCaptureFiles(olderThanMillis: Long): Int = 0
