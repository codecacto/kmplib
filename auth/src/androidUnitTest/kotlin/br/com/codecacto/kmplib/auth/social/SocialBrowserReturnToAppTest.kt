package br.com.codecacto.kmplib.auth.social

import android.app.Activity
import android.content.Intent
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * A volta do login pelo navegador traz o app à frente e fecha a aba (2.414.0). Até a 2.413.0 o código
 * chegava, o login terminava, e a Custom Tab continuava por cima, carregando (FotuNex, 29/dez/2026).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SocialBrowserReturnToAppTest {

    private val app = RuntimeEnvironment.getApplication()
    private lateinit var tela: Activity

    @Before
    fun abrir() {
        tela = Robolectric.buildActivity(Activity::class.java).setup().get()
        GoogleAuthHolder.setActivity(tela)
    }

    @After
    fun fechar() {
        GoogleAuthHolder.clearActivity()
        SocialBrowserRedirect.cancel()
    }

    private fun limparAbertos() {
        while (shadowOf(app).nextStartedActivity != null) Unit
    }

    private fun conferirVolta() {
        val volta = assertNotNull(shadowOf(app).nextStartedActivity, "ninguém trouxe o app à frente")
        assertEquals(tela.componentName, volta.component)
        val esperadas = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
        assertEquals(esperadas, volta.flags and esperadas)
    }

    @Test
    fun `login concluido entrega o codigo e traz o app por cima da aba`() = runTest {
        val login = async(start = CoroutineStart.UNDISPATCHED) { SocialBrowserLogin().authenticate("https://exemplo.com/start", "app.teste") }
        limparAbertos()

        SocialBrowserRedirect.handleRedirect("app.teste://auth?codigo=abc")

        conferirVolta()
        assertEquals("abc", login.await())
    }

    @Test
    fun `volta com erro tambem fecha a aba`() = runTest {
        val login = async(start = CoroutineStart.UNDISPATCHED) {
            assertFailsWith<SocialBrowserException> { SocialBrowserLogin().authenticate("https://exemplo.com/start", "app.teste") }
        }
        limparAbertos()

        SocialBrowserRedirect.handleRedirect("app.teste://auth?erro=falha")

        conferirVolta()
        assertEquals("falha", login.await().reason)
    }

    @Test
    fun `link sem login em andamento ou de outro esquema nao abre tela nenhuma`() = runTest {
        SocialBrowserRedirect.handleRedirect("app.teste://auth?codigo=abc")
        assertNull(shadowOf(app).nextStartedActivity)

        val login = async(start = CoroutineStart.UNDISPATCHED) { runCatching { SocialBrowserLogin().authenticate("https://exemplo.com/start", "app.teste") } }
        limparAbertos()
        SocialBrowserRedirect.handleRedirect("outro://auth?codigo=abc")
        assertNull(shadowOf(app).nextStartedActivity)

        SocialBrowserRedirect.cancel()
        login.await()
    }
}
