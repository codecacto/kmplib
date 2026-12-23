package br.com.codecacto.kmplib.account

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.runAndroidComposeUiTest
import br.com.codecacto.kmplib.platform.automation.DialogTestTags
import kotlinx.coroutines.CompletableDeferred
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** O aviso da renovação na tela, com toque, em celular pequeno. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-rBR-w320dp-h470dp")
class AccountRenewalScreenTest {

    class Tela : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent { MaterialTheme { conteudo() } }
        }
    }

    private val cartao = AccountRenewal("a", AccountRenewalSituation.RENEWING, store = false, stopsWithAccount = true)
    private val loja = AccountRenewal("l", AccountRenewalSituation.NONE, store = true, stopsWithAccount = true)

    private class Repo(val leituras: MutableList<List<AccountRenewal>>) : AccountRenewalRepository {
        var cancelamentos = 0
        var espera: CompletableDeferred<Unit>? = null
        override suspend fun renewals() = Result.success(if (leituras.size > 1) leituras.removeAt(0) else leituras.first())
        override suspend fun cancel(renewal: AccountRenewal): Result<Boolean> {
            cancelamentos++
            espera?.await()
            return Result.success(true)
        }
    }

    @BeforeTest
    fun preparar() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Tela::class.java))
    }

    private fun naTela(ui: @Composable () -> Unit, bloco: AndroidComposeUiTest<Tela>.() -> Unit) {
        conteudo = ui
        runAndroidComposeUiTest(Tela::class.java) { bloco() }
    }

    @Composable
    private fun Carencia(repo: AccountRenewalRepository?, aoGerenciar: () -> Unit = {}) {
        val controle = repo?.let { rememberAccountRenewalController(it) }
        LaunchedEffect(controle) { controle?.load() }
        AccountPendingDeletionScreen(
            status = AccountDeletionStatus(pending = true, daysRemaining = 12),
            onRestore = {},
            onSignOut = {},
            renewal = controle,
            onManageSubscription = aoGerenciar,
        )
    }

    @Test
    fun `desligado ou sem assinatura a tela dos 30 dias fica como era`() {
        naTela({ Carencia(null) }) { onNodeWithTag(AccountRenewalTestTags.AVISO).assertDoesNotExist() }
        val vazio = Repo(mutableListOf(emptyList()))
        naTela({ Carencia(vazio) }) { onNodeWithTag(AccountRenewalTestTags.AVISO).assertDoesNotExist() }
    }

    @Test
    fun `cartao pergunta antes cancela e segura o restaurar enquanto isso`() {
        val repo = Repo(mutableListOf(listOf(cartao), listOf(cartao.copy(situation = AccountRenewalSituation.STOPPED))))
        repo.espera = CompletableDeferred()
        naTela({ Carencia(repo) }) {
            onNodeWithTag(AccountRenewalTestTags.BTN_GERENCIAR).assertDoesNotExist()
            onNodeWithTag(AccountRenewalTestTags.BTN_CANCELAR).performScrollTo().performClick()
            waitForIdle()
            assertEquals(0, repo.cancelamentos)
            onNodeWithTag(AccountRenewalTestTags.BTN_CONFIRMAR).performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, repo.cancelamentos)
            onNodeWithTag(AccountDeletionTestTags.BTN_RESTAURAR).assertIsNotEnabled()
            runOnUiThread { repo.espera!!.complete(Unit) }
            waitForIdle()
            onNodeWithText("A renovação no cartão está cancelada.").performScrollTo().assertIsDisplayed()
            onNodeWithTag(AccountRenewalTestTags.BTN_CANCELAR).assertDoesNotExist()
        }
    }

    @Test
    fun `loja so avisa e abre as assinaturas do aparelho`() {
        var abriu = 0
        val repo = Repo(mutableListOf(listOf(loja)))
        naTela({ Carencia(repo) { abriu++ } }) {
            onNodeWithText("não para com a exclusão da conta", substring = true).performScrollTo().assertIsDisplayed()
            onNodeWithTag(AccountRenewalTestTags.BTN_CANCELAR).assertDoesNotExist()
            onNodeWithTag(AccountRenewalTestTags.BTN_GERENCIAR).performScrollTo().performClick()
            waitForIdle()
            assertEquals(1, abriu)
        }
    }

    @Test
    fun `no dialogo do pedido o aviso aparece e os botoes continuam a vista em tela pequena`() {
        val repo = Repo(mutableListOf(listOf(loja, cartao)))
        naTela({
            AccountDeletionDialog(
                show = true,
                onDismiss = {},
                emailCode = null,
                onConfirm = { _, _ -> },
                renewal = rememberAccountRenewalController(repo),
            )
        }) {
            waitForIdle()
            onNodeWithText("não para com a exclusão da conta", substring = true).performScrollTo().assertIsDisplayed()
            onNodeWithText("é cancelada junto com o pedido", substring = true).performScrollTo().assertIsDisplayed()
            onNodeWithTag(AccountRenewalTestTags.BTN_CANCELAR).assertDoesNotExist()
            onNodeWithTag(DialogTestTags.BTN_CONFIRMAR).assertIsDisplayed().assertIsNotEnabled()
            onNodeWithTag(DialogTestTags.BTN_CANCELAR).assertIsDisplayed()
        }
    }

    @Test
    fun `situacao desconhecida diz que nao deu para consultar e deixa tentar de novo`() {
        val desconhecida = AccountRenewal("a", AccountRenewalSituation.UNKNOWN, store = null, stopsWithAccount = false)
        val repo = Repo(mutableListOf(listOf(desconhecida), listOf(cartao)))
        naTela({
            AccountDeletionDialog(
                show = true,
                onDismiss = {},
                emailCode = null,
                onConfirm = { _, _ -> },
                renewal = rememberAccountRenewalController(repo),
            )
        }) {
            waitForIdle()
            onNodeWithText("Não foi possível consultar a sua assinatura agora.").performScrollTo().assertIsDisplayed()
            onNodeWithText("na loja do aparelho em que você assinou", substring = true).performScrollTo().assertIsDisplayed()
            onNodeWithText("continua ativa", substring = true).assertDoesNotExist()
            onNodeWithTag(AccountRenewalTestTags.BTN_CONSULTAR).performScrollTo().performClick()
            waitForIdle()
            onNodeWithText("é cancelada junto com o pedido", substring = true).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun `os textos da loja dizem em que aparelho nos quatro idiomas`() {
        for ((pasta, frase) in listOf(
            "values" to "loja do aparelho em que você assinou",
            "values-pt-rPT" to "loja do dispositivo em que subscreveu",
            "values-en" to "store on the device where you subscribed",
            "values-es" to "tienda del dispositivo en el que te suscribiste",
        )) {
            val xml = File("../ui/src/commonMain/composeResources/$pasta/strings.xml").readText()
            for (chave in listOf("store", "store_maybe")) {
                assertTrue(frase in xml.substringAfter("kmplib_account_renewal_$chave\">").substringBefore("</string>"), "$pasta/$chave")
            }
        }
    }

    @Test
    fun `nos quatro idiomas nenhum texto cita loja pelo nome nem promete data`() {
        for (pasta in listOf("values", "values-en", "values-es", "values-pt-rPT")) {
            val textos = Regex("""<string name="kmplib_account_renewal_([^"]+)">(.*?)</string>""")
                .findAll(File("../ui/src/commonMain/composeResources/$pasta/strings.xml").readText())
                .associate { it.groupValues[1] to it.groupValues[2] }
            assertTrue(textos.size >= 20, "$pasta: ${textos.size}")
            for ((chave, texto) in textos) {
                assertFalse(Regex("app store|google|play store|apple|\\d+ (dias|days|días)", RegexOption.IGNORE_CASE).containsMatchIn(texto), "$pasta/$chave")
            }
        }
    }

    private companion object {
        var conteudo: @Composable () -> Unit = {}
    }
}
