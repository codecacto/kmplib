package br.com.codecacto.kmplib.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class ShareHandlerDefaultCleanupTest {

    private class HandWritten : ShareHandler {
        override fun shareText(text: String, title: String) = Unit
        override fun shareImage(imageBytes: ByteArray, fileName: String, title: String) = Unit
        override fun shareFile(fileBytes: ByteArray, fileName: String, mimeType: String, title: String) = Unit
        override fun clearSharedFiles(olderThanMillis: Long): Int = 3
    }

    @Test
    fun handlerQueNaoSabeOQueSobrouRespondeIncompleto() {
        val cleanup = HandWritten().cleanUpSharedFiles(0L)
        assertEquals(3, cleanup.deleted)
        assertFalse(cleanup.isComplete)
    }
}
