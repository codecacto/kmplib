package br.com.codecacto.kmplib.platform

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UrlLauncherAndroidTest {

    /** Aparelho que só tem app para os esquemas em [supported]. */
    private class Device(var supported: Set<String>, var error: Exception? = null) :
        ContextWrapper(RuntimeEnvironment.getApplication() as Context) {
        val started = mutableListOf<Intent>()
        override fun startActivity(intent: Intent) {
            error?.let { throw it }
            if (intent.data?.scheme !in supported) throw ActivityNotFoundException("No Activity found for $intent")
            started += intent
        }
    }

    private val device = Device(setOf("https", "mailto", "tel", "geo"))
    private val launcher = AndroidUrlLauncher(device)
    private val results = mutableListOf<OpenLinkResult>()

    private val texts = listOf(
        "João e Conceição", "Seba Junior 📸 👨‍👩‍👧", "Silva & Filhos", "1+1=2", "#42", "um\ndois", "a?b=c&d;e/f:g@h",
        "100% (ok)!*'~", "  ",
    )

    @Test
    fun oValorChegaIgualNoAndroidENoIphone() {
        for (text in texts) {
            // Byte a byte igual ao Uri.encode, que só deixa a mais literais `!'()*` (reservados na RFC 3986).
            val android = Uri.encode(text).map { if (it in "!'()*") "%" + it.code.toString(16).uppercase() else "$it" }
            assertEquals(android.joinToString(""), encodeUrlComponent(text))

            launcher.openWhatsApp("5565999990000", text)
            assertEquals(text, device.started.last().data!!.getQueryParameter("text"))
            assertEquals(text, Uri.parse(whatsAppUri("5565999990000", text)).getQueryParameter("text"))

            launcher.openEmail("a@b.com", text, text)
            assertEquals(mail(device.started.last().dataString!!), mail(mailtoUri("a@b.com", text, text)))
            assertEquals(Triple("a@b.com", text, text), mail(mailtoUri("a@b.com", text, text)))

            launcher.openMap(text)
            assertEquals(text, Uri.decode(device.started.last().dataString!!.substringAfter("?q=")))
            assertEquals(text, Uri.parse(googleMapsUri(text)).getQueryParameter("query"))
            assertEquals(text, Uri.parse(appleMapsUri(text)).getQueryParameter("q"))
        }
    }

    private fun mail(uri: String): Triple<String, String, String> {
        val params = uri.substringAfter('?').split('&').associate { it.substringBefore('=') to Uri.decode(it.substringAfter('=')) }
        return Triple(Uri.decode(uri.removePrefix("mailto:").substringBefore('?')), params["subject"]!!, params["body"]!!)
    }

    private fun openAll() {
        launcher.openUrlForResult("https://exemplo.com/x?token=SEGREDO") { results += it }
        launcher.openEmailForResult("joana@exemplo.com", "SEGREDO") { results += it }
        launcher.openPhoneForResult("65999990000") { results += it }
        launcher.openWhatsAppForResult("5565999990000", "SEGREDO") { results += it }
        launcher.openMapForResult("Rua SEGREDO") { results += it }
    }

    @Test
    fun abriu() {
        openAll()
        assertEquals(List(5) { OpenLinkResult.OPENED }, results)
        assertEquals(
            listOf(Intent.ACTION_VIEW, Intent.ACTION_SENDTO, Intent.ACTION_DIAL, Intent.ACTION_VIEW, Intent.ACTION_VIEW),
            device.started.map { it.action },
        )
        assertTrue(device.started.all { it.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0 })
    }

    @Test
    fun semAppAvisaENaoVazaDadoNoLog() {
        device.supported = emptySet()
        ShadowLog.clear()
        openAll()
        assertEquals(List(5) { OpenLinkResult.NO_APP }, results)
        val log = ShadowLog.getLogs().joinToString("\n") { "${it.msg} ${it.throwable}" }
        assertTrue("tel:" in log)
        for (private in listOf("SEGREDO", "joana", "99999", "/x")) assertFalse(private in log, private)
        // As funções sem resultado continuam sem lançar.
        launcher.openUrl("https://exemplo.com")
        launcher.openMap("x")
    }

    @Test
    fun semAppDeMapasAbreNoNavegador() {
        device.supported = setOf("https")
        launcher.openMapForResult("Rua A & B") { results += it }
        assertEquals(listOf(OpenLinkResult.OPENED), results)
        assertEquals("Rua A & B", device.started.single().data!!.getQueryParameter("query"))
    }

    @Test
    fun enderecoSemEsquemaEInvalidoERecusaDoSistemaEFalha() {
        launcher.openUrlForResult("www.exemplo.com") { results += it }
        device.error = SecurityException("não")
        launcher.openUrlForResult("https://exemplo.com") { results += it }
        assertEquals(listOf(OpenLinkResult.INVALID_LINK, OpenLinkResult.FAILED), results)
    }
}
