package br.com.codecacto.kmplib.platform

import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopSharedFilesCleanupTest {

    private val root = Files.createTempDirectory("kmplib-desktop-share")

    @AfterTest
    fun tearDown() {
        root.toFile().deleteRecursively()
    }

    @Test
    fun `apagou tudo e completo`() {
        val folder = Files.createDirectories(root.resolve("kmplib_share/uuid"))
        Files.write(folder.resolve("a.pdf"), byteArrayOf(1))
        assertEquals(SharedFilesCleanup(deleted = 1, remaining = 0), cleanUpDesktopTemporaryFiles(root, 0L))
        assertFalse(Files.exists(folder))
    }

    @Test
    fun `arquivo recente fica por regra e nao conta como sobra`() {
        Files.write(root.resolve("a.pdf"), byteArrayOf(1))
        val cleanup = cleanUpDesktopTemporaryFiles(root, 60_000L)
        assertEquals(SharedFilesCleanup(deleted = 0, remaining = 0), cleanup)
        assertTrue(Files.exists(root.resolve("a.pdf")))
    }

    @Test
    fun `sem pasta nao sobra nada, e pasta que nao se le conta como sobra`() {
        assertTrue(cleanUpDesktopTemporaryFiles(root.resolve("nao-existe"), 0L).isComplete)
        val file = Files.write(root.resolve("arquivo"), byteArrayOf(1))
        assertFalse(cleanUpDesktopTemporaryFiles(file, 0L).isComplete)
    }
}
