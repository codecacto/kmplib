package br.com.codecacto.kmplib.core.config

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class CodeCactoContactTest {

    @Test
    fun `dois whatsapps com DDI e DDD`() {
        assertEquals("5565992311302", CodeCactoContact.SALES_WHATSAPP_PHONE)
        assertEquals("5565998030240", CodeCactoContact.SUPPORT_WHATSAPP_PHONE)
        assertNotEquals(CodeCactoContact.SALES_WHATSAPP_PHONE, CodeCactoContact.SUPPORT_WHATSAPP_PHONE)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `alias antigo continua sendo o de suporte`() {
        assertEquals(CodeCactoContact.SUPPORT_WHATSAPP_PHONE, CodeCactoContact.WHATSAPP_PHONE)
    }
}
