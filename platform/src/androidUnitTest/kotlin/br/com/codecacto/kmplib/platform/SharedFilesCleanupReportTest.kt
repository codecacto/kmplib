package br.com.codecacto.kmplib.platform

import android.content.ContextWrapper
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `cleanUpSharedFiles` diz ao app o que NÃO saiu; `clearSharedFiles` segue devolvendo só a conta. */
class SharedFilesCleanupReportTest {

    private lateinit var cache: File

    private inner class FakeContext : ContextWrapper(null) {
        override fun getCacheDir(): File = cache
    }

    @BeforeTest
    fun setUp() {
        cache = Files.createTempDirectory("kmplib-share-test").toFile()
    }

    @AfterTest
    fun tearDown() {
        cache.deleteRecursively()
    }

    @Test
    fun `sem pasta nao ha nada a apagar nem sobra`() {
        assertEquals(SharedFilesCleanup(0, 0), AndroidShareHandler(FakeContext()).cleanUpSharedFiles(0L))
    }

    @Test
    fun `apagou tudo e completo`() {
        val dir = File(cache, SHARED_FILES_DIRECTORY).apply { mkdirs() }
        dir.resolve("a.pdf").writeText("a")
        dir.resolve("b.pdf").writeText("b")
        val limpeza = AndroidShareHandler(FakeContext()).cleanUpSharedFiles(0L)
        assertEquals(SharedFilesCleanup(deleted = 2, remaining = 0), limpeza)
        assertTrue(limpeza.isComplete)
    }

    @Test
    fun `pasta que nao pode ser lida conta como sobra`() {
        // Um ARQUIVO no lugar da pasta: `listFiles` devolve null e o caminho existe.
        File(cache, SHARED_FILES_DIRECTORY).writeText("x")
        val handler = AndroidShareHandler(FakeContext())
        val limpeza = handler.cleanUpSharedFiles(0L)
        assertFalse(limpeza.isComplete)
        assertEquals(0, handler.clearSharedFiles(0L))
    }
}
