package br.com.codecacto.kmplib.sync

import android.content.ComponentName
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.runAndroidComposeUiTest
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import br.com.codecacto.kmplib.core.identity.SignedInAccount
import br.com.codecacto.kmplib.sync.db.SyncDatabase
import br.com.codecacto.kmplib.sync.ui.AccountReadyGate
import br.com.codecacto.kmplib.sync.ui.AccountReadyGateTestTags
import br.com.codecacto.kmplib.ui.components.AppAlertDialog
import br.com.codecacto.kmplib.ui.components.AppBottomSheet
import br.com.codecacto.kmplib.ui.components.AppDialog
import br.com.codecacto.kmplib.ui.components.AppDropdownMenu
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CompletableDeferred
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A cobertura da troca de conta, com toque, em celular pequeno. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "pt-rBR-w320dp-h470dp")
class AccountReadyGateScreenTest {

    class Tela : ComponentActivity() {
        override fun onCreate(savedInstanceState: Bundle?) {
            super.onCreate(savedInstanceState)
            setContent { MaterialTheme { conteudo() } }
        }
    }

    init { Class.forName("org.sqlite.JDBC") }

    private val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY).also { SyncDatabase.Schema.create(it) }
    private val store = SqlDelightSyncStore(SyncDatabase(driver))
    private var toques = 0
    private var saida: suspend () -> Boolean = { true }
    private var aoSair: suspend () -> Unit = {}

    @BeforeTest
    fun preparar() {
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app.packageManager).addActivityIfNotPresent(ComponentName(app, Tela::class.java))
        SignedInAccount.publish("conta-a")
        store.setAccountScope("conta-a")
    }

    @AfterTest
    fun fechar() {
        SignedInAccount.publish(null)
        driver.close()
    }

    private fun naTela(bloco: AndroidComposeUiTest<Tela>.() -> Unit) {
        conteudo = {
            AccountReadyGate(store, signOut = { saida() }, onSignedOut = { aoSair() }) {
                Button(onClick = { toques++ }, modifier = Modifier.fillMaxSize()) { Text("segredo da conta A") }
            }
        }
        runAndroidComposeUiTest(Tela::class.java) { bloco() }
    }

    private fun AndroidComposeUiTest<Tela>.coberta() {
        onNodeWithTag(AccountReadyGateTestTags.COVER).assertIsDisplayed()
        onNodeWithText("segredo da conta A").assertDoesNotExist()
    }

    @Test
    fun `cobre no login de outra conta e so abre quando o espelho e dela`() = naTela {
        onNodeWithText("segredo da conta A").assertIsDisplayed()
        SignedInAccount.publish("conta-b")
        waitForIdle()
        coberta()
        onNodeWithTag(AccountReadyGateTestTags.COVER).performTouchInput { click() }
        assertEquals(0, toques, "o toque não passa para a tela de baixo")
        mainClock.advanceTimeBy(60_000)
        coberta()
        store.setAccountScope("conta-b")
        waitForIdle()
        onNodeWithTag(AccountReadyGateTestTags.COVER).assertDoesNotExist()
        onNodeWithText("segredo da conta A").assertIsDisplayed().performClick()
        assertEquals(1, toques)
    }

    @Test
    fun `demorando oferece sair e segue coberta ate a tela de entrar`() = naTela {
        val navegou = CompletableDeferred<Unit>()
        var tentativas = 0
        saida = { if (++tentativas == 1) error("sem rede") else { SignedInAccount.publish(null); true } }
        aoSair = { navegou.await() }
        SignedInAccount.publish("conta-b")
        waitForIdle()
        onNodeWithTag(AccountReadyGateTestTags.SIGN_OUT).assertDoesNotExist()
        mainClock.advanceTimeBy(6_500)
        waitForIdle()
        onNodeWithTag(AccountReadyGateTestTags.SIGN_OUT).performClick()
        waitForIdle()
        onNodeWithText("Não foi possível sair. Tente de novo.").assertIsDisplayed()
        coberta()
        onNodeWithTag(AccountReadyGateTestTags.SIGN_OUT).performClick()
        waitForIdle()
        assertEquals(2, tentativas)
        coberta() // a sessão já acabou, a tela de entrar ainda não chegou
        navegou.complete(Unit)
        waitForIdle()
        onNodeWithTag(AccountReadyGateTestTags.COVER).assertDoesNotExist()
    }

    @Test
    fun `gravacao recusada avisa e o aviso some ao confirmar`() = naTela {
        SignedInAccount.publish("conta-b")
        store.refuse("nota", madeHere = true)
        store.setAccountScope("conta-b")
        waitForIdle()
        onNodeWithText("Não foi salvo. Tente de novo.").assertIsDisplayed()
        onNodeWithTag(AccountReadyGateTestTags.WRITE_REFUSED_OK).performClick()
        waitForIdle()
        onNodeWithTag(AccountReadyGateTestTags.WRITE_REFUSED).assertDoesNotExist()
        assertEquals(0, store.refusedWrites.value)
    }

    @Test
    fun `janelas da lib se fecham na troca e nao voltam na conta nova`() {
        var dialogo by mutableStateOf(true)
        var folha by mutableStateOf(false)
        var menu by mutableStateOf(false)
        conteudo = {
            AccountReadyGate(store, signOut = { true }, onSignedOut = {}) {
                Text("tela")
                if (dialogo) AppAlertDialog(onDismissRequest = { dialogo = false }, confirmButton = {}, text = { Text("segredo no diálogo") })
                AppBottomSheet(isVisible = folha, onDismiss = { folha = false }) { Text("segredo na folha") }
                AppDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) { Text("segredo no menu") }
            }
        }
        runAndroidComposeUiTest(Tela::class.java) {
            onNodeWithText("segredo no diálogo").assertIsDisplayed()
            for ((nome, conta) in listOf("segredo no diálogo" to "conta-b", "segredo na folha" to "conta-c", "segredo no menu" to "conta-d")) {
                if (nome.endsWith("folha")) folha = true
                if (nome.endsWith("menu")) menu = true
                waitForIdle()
                onNodeWithText(nome).assertExists()
                SignedInAccount.publish(conta)
                waitForIdle()
                onNodeWithText(nome).assertDoesNotExist()
                store.setAccountScope(conta)
                waitForIdle()
                onNodeWithText("tela").assertIsDisplayed()
                onNodeWithText(nome).assertDoesNotExist()
            }
        }
        assertEquals(listOf(false, false, false), listOf(dialogo, folha, menu), "dispensadas de vez")
    }

    @Test
    fun `janela que nao aceita dispensa some na troca e volta depois`() {
        conteudo = {
            AccountReadyGate(store, signOut = { true }, onSignedOut = {}) {
                AppDialog(show = true, onDismiss = {}) { Text("crie sua senha") }
            }
        }
        runAndroidComposeUiTest(Tela::class.java) {
            onNodeWithText("crie sua senha").assertIsDisplayed()
            SignedInAccount.publish("conta-b")
            waitForIdle()
            onNodeWithText("crie sua senha").assertDoesNotExist()
            store.setAccountScope("conta-b")
            waitForIdle()
            onNodeWithText("crie sua senha").assertIsDisplayed()
        }
    }

    /** Uma área logada com o que a pessoa digitou: um campo comum e um que sobrevive ao giro. */
    private fun comFormulario(bloco: AndroidComposeUiTest<Tela>.() -> Unit) {
        conteudo = {
            AccountReadyGate(store, signOut = { true }, onSignedOut = {}) {
                var campo by remember { mutableStateOf("campo vazio") }
                var salvo by rememberSaveable { mutableStateOf("salvo vazio") }
                Column {
                    Button(onClick = { campo = "campo cheio"; salvo = "salvo cheio" }) { Text("preencher") }
                    Text(campo)
                    Text(salvo)
                }
            }
        }
        runAndroidComposeUiTest(Tela::class.java) { bloco() }
    }

    private fun AndroidComposeUiTest<Tela>.formulario(estado: String) {
        waitForIdle()
        onNodeWithText("campo $estado").assertIsDisplayed()
        onNodeWithText("salvo $estado").assertIsDisplayed()
    }

    private fun trocarPara(conta: String?) {
        SignedInAccount.publish(conta)
        store.setAccountScope(conta)
    }

    @Test
    fun `o que uma conta digitou nao aparece para a outra`() = comFormulario {
        onNodeWithText("preencher").performClick()
        formulario("cheio")
        SignedInAccount.publish("conta-b")
        waitForIdle()
        store.setAccountScope("conta-b")
        formulario("vazio")
        onNodeWithText("preencher").performClick()
        trocarPara("conta-c") // tão rápido que a cobertura nem chega a aparecer
        formulario("vazio")
        onNodeWithText("preencher").performClick()
        trocarPara(null)
        formulario("cheio") // a saída ainda leva à tela de entrar: nada recomeça antes disso
        trocarPara("conta-a")
        formulario("vazio")
    }

    @Test
    fun `primeiro login volta da mesma conta e giro nao recomecam a tela`() {
        trocarPara(null)
        comFormulario {
            onNodeWithText("preencher").performClick()
            trocarPara("conta-a")
            formulario("cheio")
            trocarPara(null)
            waitForIdle()
            trocarPara("conta-a")
            formulario("cheio")
            trocarPara("conta-b")
            formulario("vazio")
            onNodeWithText("preencher").performClick()
            waitForIdle()
            runOnUiThread { activity!!.recreate() }
            waitForIdle()
            onNodeWithText("salvo cheio").assertIsDisplayed()
            onNodeWithText("campo vazio").assertIsDisplayed()
        }
    }

    private companion object {
        var conteudo: @Composable () -> Unit = {}
    }
}
