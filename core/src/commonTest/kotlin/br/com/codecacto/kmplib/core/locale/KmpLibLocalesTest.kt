package br.com.codecacto.kmplib.core.locale

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KmpLibLocalesTest {

    private val soBr = listOf(FactoryLocales.PT_BR)

    @AfterTest
    fun limpar() = KmpLibLocales.reset()

    @Test
    fun `default sao os quatro da fabrica e app GLOBAL nao muda nada`() {
        assertEquals(FactoryLocales.ALL, KmpLibLocales.supported)
        listOf("en-US", "es-MX", "pt-PT", "pt-BR", "fr-FR", null).forEach { tag ->
            assertFalse(KmpLibLocales.shouldUseBaseTexts(tag), "GLOBAL não usa a base para $tag")
        }
    }

    @Test
    fun `app so pt-BR em aparelho em ingles espanhol ou pt-PT usa a base pt-BR`() {
        assertTrue(KmpLibLocales.shouldUseBaseTexts("en-US", soBr))
        assertTrue(KmpLibLocales.shouldUseBaseTexts("en-GB", soBr))
        assertTrue(KmpLibLocales.shouldUseBaseTexts("es-419", soBr))
        assertTrue(KmpLibLocales.shouldUseBaseTexts("pt-PT", soBr))
    }

    @Test
    fun `aparelho em idioma que a lib nao traduz ja esta na base e nao precisa`() {
        assertFalse(KmpLibLocales.shouldUseBaseTexts("fr-FR", soBr))
        assertFalse(KmpLibLocales.shouldUseBaseTexts("pt-AO", soBr))
        assertFalse(KmpLibLocales.shouldUseBaseTexts("pt-BR", soBr))
        assertFalse(KmpLibLocales.shouldUseBaseTexts(null, soBr))
    }

    @Test
    fun `app com pt-BR e en acompanha o ingles e cai na base so no espanhol`() {
        val brEn = listOf(FactoryLocales.PT_BR, FactoryLocales.EN)
        assertFalse(KmpLibLocales.shouldUseBaseTexts("en-US", brEn))
        assertTrue(KmpLibLocales.shouldUseBaseTexts("es-ES", brEn))
        assertTrue(KmpLibLocales.shouldUseBaseTexts("pt-PT", brEn))
    }

    @Test
    fun `idioma do app que a lib nao traduz nao liga a base`() {
        // App em pt-BR + fr num aparelho francês: o app mostra fr, a lib já cai em pt-BR — nada a fazer.
        assertFalse(KmpLibLocales.shouldUseBaseTexts("fr-FR", listOf(FactoryLocales.PT_BR, "fr")))
    }

    @Test
    fun `configure grava normaliza e o appLanguageTag passa a seguir a declaracao`() {
        KmpLibLocales.configure(soBr)
        assertEquals(soBr, KmpLibLocales.supported)
        // Seja qual for o idioma da JVM de teste, um app só pt-BR mostra pt-BR — e é isso que vai ao servidor.
        assertEquals(FactoryLocales.PT_BR, appLanguageTag())
        KmpLibLocales.reset()
        assertEquals(FactoryLocales.ALL, KmpLibLocales.supported)
    }

    @Test
    fun `normalize poe a base pt-BR na frente tira repeticao e aceita sublinhado`() {
        assertEquals(listOf("pt-BR", "en"), KmpLibLocales.normalize(listOf("en")))
        assertEquals(listOf("en", "pt-BR"), KmpLibLocales.normalize(listOf(" en ", "pt_BR", "en")))
        assertEquals(listOf("pt-BR"), KmpLibLocales.normalize(emptyList()))
    }

    // -- Reserva em inglês (2.404.0) ----------------------------------------------

    @Test
    fun `sem declarar a reserva e pt-BR como sempre`() {
        assertEquals(FactoryLocales.PT_BR, KmpLibLocales.fallback)
        KmpLibLocales.configure(FactoryLocales.ALL)
        assertEquals(FactoryLocales.PT_BR, KmpLibLocales.fallback)
        assertNull(KmpLibLocales.overrideLanguageTag("fr-FR"))
        assertEquals("pt-BR", FactoryLocales.match("fr-FR"))
    }

    @Test
    fun `app com reserva em ingles leva a lib ao ingles num aparelho frances`() {
        KmpLibLocales.configure(FactoryLocales.ALL, fallback = FactoryLocales.EN)
        assertEquals("en", KmpLibLocales.overrideLanguageTag("fr-FR"))
        assertEquals("en", KmpLibLocales.overrideLanguageTag(null))
        assertEquals("en", FactoryLocales.match("de-DE"))
        listOf("en-US", "es-MX", "pt-PT", "pt-BR").forEach { assertNull(KmpLibLocales.overrideLanguageTag(it), it) }
        assertFalse(KmpLibLocales.shouldUseBaseTexts("fr-FR"))
        KmpLibLocales.reset()
        assertEquals(FactoryLocales.PT_BR, KmpLibLocales.fallback)
    }

    @Test
    fun `reserva em ingles vale tambem para idioma que a lib traduz e o app nao`() {
        KmpLibLocales.configure(listOf(FactoryLocales.EN, FactoryLocales.PT_BR), fallback = FactoryLocales.EN)
        assertEquals("en", KmpLibLocales.overrideLanguageTag("es-ES"))
        assertEquals("pt-BR", KmpLibLocales.overrideLanguageTag("pt-PT"))
        assertNull(KmpLibLocales.overrideLanguageTag("pt-BR"))
    }

    @Test
    fun `portugues sem pasta propria fica em portugues`() {
        val global = FactoryLocales.ALL
        listOf("pt-AO", "pt-MZ", "pt").forEach { tag ->
            assertEquals("pt-BR", FactoryLocales.match(tag, global, FactoryLocales.PT_BR), tag)
            assertEquals("pt-BR", FactoryLocales.match(tag, global, FactoryLocales.EN), tag)
            assertNull(KmpLibLocales.overrideLanguageTag(tag, global, FactoryLocales.EN), tag)
        }
        // Sem pt-BR na lista, o pt-PT é o português que há; sem nenhum, a reserva.
        assertEquals("pt-PT", FactoryLocales.match("pt-AO", listOf("en", "pt-PT"), "en"))
        assertNull(KmpLibLocales.overrideLanguageTag("pt-AO", listOf("en", "pt-PT"), "en"))
        assertEquals("en", FactoryLocales.match("pt-AO", listOf("en"), "en"))
        assertEquals("en", KmpLibLocales.overrideLanguageTag("pt-AO", listOf("en"), "en"))
    }

    @Test
    fun `app que traduz idioma que a lib nao tem recebe a lib na reserva`() {
        assertEquals("en", KmpLibLocales.overrideLanguageTag("fr-FR", listOf("en", "fr"), "en"))
        assertNull(KmpLibLocales.overrideLanguageTag("fr-FR", listOf("pt-BR", "fr"), "pt-BR"))
    }

    @Test
    fun `reserva fora da lista ou sem tabela na lib falha e nao muda nada`() {
        val soPortugues = listOf(FactoryLocales.PT_BR, FactoryLocales.PT_PT)
        assertFailsWith<IllegalArgumentException> { KmpLibLocales.configure(soPortugues, fallback = "en") }
        assertFailsWith<IllegalArgumentException> { KmpLibLocales.configure(FactoryLocales.ALL, fallback = "es") }
        assertFailsWith<IllegalArgumentException> { KmpLibLocales.configure(FactoryLocales.ALL, fallback = "") }
        assertEquals(FactoryLocales.ALL, KmpLibLocales.supported)
        assertEquals(FactoryLocales.PT_BR, KmpLibLocales.fallback)
    }

    @Test
    fun `com reserva em ingles o pt-BR so entra se declarado`() {
        KmpLibLocales.configure(listOf(FactoryLocales.EN), fallback = FactoryLocales.EN)
        assertEquals(listOf("en"), KmpLibLocales.supported)
        assertEquals("en", KmpLibLocales.overrideLanguageTag("pt-BR"))
        assertEquals("en", appLanguageTag())
    }

    @Test
    fun `tag invalida e recusada na hora da declaracao`() {
        assertFailsWith<IllegalArgumentException> { KmpLibLocales.configure(listOf("")) }
        assertFailsWith<IllegalArgumentException> { KmpLibLocales.configure(listOf("1234")) }
        assertEquals(FactoryLocales.ALL, KmpLibLocales.supported)
    }

    @Test
    fun `idioma da lib e sempre um dos quatro`() {
        assertEquals("en", KmpLibLocales.libraryLanguageTag("en-AU"))
        assertEquals("pt-BR", KmpLibLocales.libraryLanguageTag("de-DE"))
        assertTrue(KmpLibLocales.libraryLanguageTag() in FactoryLocales.ALL)
    }
}
