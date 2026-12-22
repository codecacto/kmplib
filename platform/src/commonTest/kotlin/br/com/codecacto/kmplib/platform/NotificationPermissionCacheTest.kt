package br.com.codecacto.kmplib.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NotificationPermissionCacheTest {

    private var saved: Boolean? = null
    private val writes = mutableListOf<Boolean>()
    private fun cache() = NotificationPermissionCache({ saved }, { saved = it; writes += it })

    @Test
    fun `sem resposta nenhuma do sistema e falso`() {
        assertFalse(cache().lastKnown())
    }

    @Test
    fun `a primeira pergunta da proxima abertura usa a ultima resposta`() {
        cache().update(true)
        assertTrue(cache().lastKnown())
    }

    @Test
    fun `permissao tirada nos Ajustes vale depois da releitura`() {
        val c = cache()
        c.update(true)
        c.update(false)
        assertFalse(c.lastKnown())
        assertFalse(cache().lastKnown())
    }

    @Test
    fun `so grava quando a resposta muda`() {
        val c = cache()
        repeat(3) { c.update(true) }
        assertEquals(listOf(true), writes)
    }
}
