package br.com.codecacto.kmplib.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinkUrisTest {

    @Test
    fun soOsNaoReservadosDaRfc3986Passam() {
        val unreserved = "ABCXYZabcxyz0189-._~"
        assertEquals(unreserved, encodeUrlComponent(unreserved))
        assertEquals(
            "%21%2A%27%28%29%3B%3A%40%26%3D%2B%24%2C%2F%3F%23%5B%5D%25%20",
            encodeUrlComponent("!*'();:@&=+$,/?#[]% "),
        )
    }

    @Test
    fun acentoEmojiEQuebraDeLinhaSaemEmUtf8() {
        assertEquals("Jo%C3%A3o", encodeUrlComponent("João"))
        assertEquals("%F0%9F%93%B8", encodeUrlComponent("📸"))
        assertEquals("a%0Ab", encodeUrlComponent("a\nb"))
        assertEquals("", encodeUrlComponent(""))
        // Emoji partido ao meio não estraga o link.
        assertEquals("a%EF%BF%BD", encodeUrlComponent("a\uD83D"))
    }

    @Test
    fun nomeComEComercialNaoCortaAMensagemDoWhatsApp() {
        assertEquals(
            "https://api.whatsapp.com/send?phone=5565999990000&text=Ol%C3%A1%2C%20Silva%20%26%20Filhos%20%231%3F%201%2B1%3D2",
            whatsAppUri("+55 (65) 99999-0000", "Olá, Silva & Filhos #1? 1+1=2"),
        )
    }

    @Test
    fun emailCodificaAssuntoCorpoEDestinatario() {
        assertEquals("mailto:a@b.com", mailtoUri("a@b.com", "", ""))
        assertEquals("mailto:a@b.com?body=x", mailtoUri("a@b.com", "", "x"))
        assertEquals(
            "mailto:joao%2Bnota@b.com,c@d.com?subject=P%26D&body=um%0Adois%20%26%20tr%C3%AAs",
            mailtoUri("joao+nota@b.com, c@d.com", "P&D", "um\ndois & três"),
        )
        // O destinatário não consegue acrescentar campo ao e-mail.
        assertEquals("mailto:a@b.com%3Fbcc%3Dx@y.com", mailtoUri("a@b.com?bcc=x@y.com", "", ""))
    }

    @Test
    fun mapaETelefone() {
        assertEquals("maps://?q=Rua%20A%20%26%20B%2C%2010", appleMapsUri("Rua A & B, 10"))
        assertEquals(
            "https://www.google.com/maps/search/?api=1&query=Rua%20A%20%26%20B%2C%2010",
            googleMapsUri("Rua A & B, 10"),
        )
        assertEquals("tel:+5565999990000", telUri("+55 (65) 99999-0000"))
    }

    @Test
    fun semQuemAbraSeparaFaltaDeAppDeEnderecoInvalido() {
        assertEquals(OpenLinkResult.NO_APP, unresolvedLinkResult("tel:65"))
        assertEquals(OpenLinkResult.INVALID_LINK, unresolvedLinkResult("www.exemplo.com"))
        assertEquals(OpenLinkResult.INVALID_LINK, unresolvedLinkResult(""))
    }

    @Test
    fun soFalhaPedeAviso() {
        val warn = OpenLinkResult.entries.filter { it.couldNotOpen }.toSet()
        assertEquals(setOf(OpenLinkResult.NO_APP, OpenLinkResult.INVALID_LINK, OpenLinkResult.FAILED), warn)
    }

    @Test
    fun dubleAntigoContinuaServindoENuncaLancaNoResultado() {
        val calls = mutableListOf<String>()
        var fail = false
        val old = object : UrlLauncher {
            override fun openUrl(url: String) { if (fail) error("x"); calls += url }
            override fun openEmail(to: String, subject: String, body: String) { calls += "email" }
            override fun openPhone(phoneNumber: String) { calls += "phone" }
            override fun openWhatsApp(phone: String, message: String) { calls += "whatsapp" }
            override fun openStorePage(androidPackage: String?, iosAppId: String?) = Unit
            override fun openMap(query: String) { calls += "map" }
            override fun openSubscriptionManagement() = Unit
        }
        val results = mutableListOf<OpenLinkResult>()
        old.openUrlForResult("u") { results += it }
        old.openEmailForResult("a") { results += it }
        old.openPhoneForResult("1") { results += it }
        old.openWhatsAppForResult("1") { results += it }
        old.openMapForResult("q") { results += it }
        assertEquals(listOf("u", "email", "phone", "whatsapp", "map"), calls)
        assertTrue(results.all { it == OpenLinkResult.UNKNOWN } && results.size == 5)
        assertFalse(results.any { it.couldNotOpen })
        fail = true
        old.openUrlForResult("u") { results += it }
        assertEquals(OpenLinkResult.FAILED, results.last())
    }
}
