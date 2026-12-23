package br.com.codecacto.kmplib.sync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_account_ready_loading
import br.com.codecacto.kmplib.generated.resources.kmplib_account_ready_sign_out
import br.com.codecacto.kmplib.generated.resources.kmplib_account_ready_sign_out_failed
import br.com.codecacto.kmplib.generated.resources.kmplib_account_ready_slow
import br.com.codecacto.kmplib.generated.resources.kmplib_account_ready_write_refused
import br.com.codecacto.kmplib.generated.resources.kmplib_account_ready_write_refused_ok
import br.com.codecacto.kmplib.sync.AccountChangedException
import br.com.codecacto.kmplib.sync.SyncStore
import br.com.codecacto.kmplib.ui.KmpLibUiInternalApi
import br.com.codecacto.kmplib.ui.components.LocalAccountChanging
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Ids de teste do [AccountReadyGate]. */
object AccountReadyGateTestTags {
    const val COVER = "account_ready_cover"
    const val SIGN_OUT = "account_ready_sign_out"
    const val WRITE_REFUSED = "account_ready_write_refused"
    const val WRITE_REFUSED_OK = "account_ready_write_refused_ok"
}

/**
 * **Cobre o app enquanto o espelho não é da conta que está na sessão** (2.406.0). Entre o login e o `setAccountScope` as
 * telas leriam a conta anterior, ou nada. Envolva a área logada (ou o app inteiro) uma vez, na raiz:
 *
 * ```kotlin
 * AccountReadyGate(
 *     store = store,
 *     signOut = { auth.signOut(); auth.currentUserSync == null },
 *     onSignedOut = { nav.irParaEntrar() }, // só volta quando a tela anterior saiu
 * ) { AreaLogada() } // a navegação da área logada nasce aqui dentro
 * ```
 *
 * - Fundo opaco, sem toque, sem teclado e fora do leitor de tela. **Nunca libera por prazo**: depois de alguns segundos
 *   explica e oferece "Sair", e segue coberta até [onSignedOut] terminar.
 * - **Recria o [content] quando abre para outra conta**: campo preenchido, rolagem e pilha de telas criados dentro dele
 *   não passam de uma pessoa para a outra. O primeiro login, a volta da mesma conta e o giro da tela não recriam. O que
 *   nasce FORA dele não é alcançado: `NavController` da raiz, `ViewModel` da `Activity`, `single` do Koin. Crie a
 *   navegação da área logada aqui dentro ou volte ao início com a pilha limpa. Envolvendo o app inteiro com a
 *   navegação dentro, a tela inicial tem de sair da sessão: quem acabou de entrar recomeça por ela.
 * - Mostra "Não foi salvo. Tente de novo." a cada gravação da pessoa recusada ([SyncStore.refusedWrites]).
 * - Diálogo, folha, menu e visor de foto da `kmplib-ui` abertos dentro do [content] (`AppAlertDialog`, `AppBottomSheet`,
 *   `ConfirmationDialog`…) se fecham sozinhos, chamando o `onDismiss` deles. Janela aberta direto pelo Compose
 *   (`AlertDialog`, `Dialog`, `ModalBottomSheet`) não é alcançada: troque pela da lib ou feche-a na troca.
 * - Só para app que chama `setAccountScope`. No que não declara dono, a cobertura não sairia com alguém logado.
 *
 * @param signOut encerra a sessão, com a limpeza do produto. `false` ou exceção = a sessão continua aberta: a tela segue
 *   coberta e a pessoa pode tentar de novo.
 * @param onSignedOut leva à tela de entrar e só retorna quando ela estiver na frente.
 */
@OptIn(KmpLibUiInternalApi::class)
@Composable
fun AccountReadyGate(
    store: SyncStore,
    signOut: suspend () -> Boolean,
    onSignedOut: suspend () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val ready by store.accountReady.collectAsState()
    val refused by store.refusedWrites.collectAsState()
    val owner by store.accountScope.collectAsState()
    val shown = rememberSaveable(saver = ShownAccount.Saver) { ShownAccount() }
    // Sair zera a sessão, e sem sessão a tela estaria liberada: segue coberta até a tela de entrar aparecer.
    var leaving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val covered = !ready || leaving
    if (!covered) shown.show(owner)

    Box(modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (covered) Modifier.clearAndSetSemantics { } else Modifier)) {
            key(shown.generation) {
                CompositionLocalProvider(LocalAccountChanging provides covered, content = content)
            }
        }
        if (covered) {
            Cover(leaving = leaving, failed = failed) {
                if (leaving) return@Cover
                leaving = true
                failed = false
                scope.launch {
                    try {
                        if (endSession(signOut)) onSignedOut() else failed = true
                    } finally {
                        leaving = false
                    }
                }
            }
        }
        if (refused > 0) RefusedNotice(store::acknowledgeRefusedWrites, Modifier.align(Alignment.BottomCenter))
    }
}

/**
 * De quem é o conteúdo na tela. Guarda só o resumo do id: isto vai para o estado salvo da `Activity`, que não é lugar de
 * identidade. Sem dono não conta: entre a saída de uma conta e a entrada da outra, o conteúdo ainda é da primeira.
 */
private class ShownAccount(private var digest: Int = NOBODY, generation: Int = 0) {
    var generation: Int = generation
        private set

    fun show(owner: String) {
        if (owner.isEmpty()) return
        val novo = owner.hashCode()
        if (digest != NOBODY && digest != novo) generation++
        digest = novo
    }

    companion object {
        private const val NOBODY = 0
        val Saver = listSaver<ShownAccount, Int>({ listOf(it.digest, it.generation) }, { ShownAccount(it[0], it[1]) })
    }
}

private suspend fun endSession(signOut: suspend () -> Boolean): Boolean =
    try {
        signOut()
    } catch (e: AccountChangedException) {
        // É um cancelamento, mas só da gravação recusada na limpeza: a saída continua podendo ser tentada.
        AppLogger.w("AccountReadyGate", "A saída parou numa gravação recusada pela troca de conta.", e)
        false
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.e("AccountReadyGate", "A saída falhou durante a troca de conta.", e)
        false
    }

@Composable
private fun Cover(leaving: Boolean, failed: Boolean, onSignOut: () -> Unit) {
    val focus = LocalFocusManager.current
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Um campo em foco atrás da cobertura seguiria recebendo o teclado.
        focus.clearFocus(force = true)
        delay(EXPLAIN_AFTER_MILLIS)
        slow = true
    }
    val loading = kmpStringResource(Res.string.kmplib_account_ready_loading)
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxSize().testTag(AccountReadyGateTestTags.COVER),
    ) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        ) {
            CircularProgressIndicator(Modifier.semantics { contentDescription = loading })
            if (slow) {
                val text = if (failed) Res.string.kmplib_account_ready_sign_out_failed else Res.string.kmplib_account_ready_slow
                Text(
                    kmpStringResource(text),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 360.dp).semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onSignOut, Modifier.testTag(AccountReadyGateTestTags.SIGN_OUT), enabled = !leaving) {
                    Text(kmpStringResource(Res.string.kmplib_account_ready_sign_out))
                }
            }
        }
    }
}

@Composable
private fun RefusedNotice(onDismiss: () -> Unit, modifier: Modifier) {
    Surface(
        modifier = modifier.safeDrawingPadding().padding(16.dp).widthIn(max = 480.dp).fillMaxWidth()
            .testTag(AccountReadyGateTestTags.WRITE_REFUSED),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        shadowElevation = 6.dp,
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                kmpStringResource(Res.string.kmplib_account_ready_write_refused),
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f).padding(vertical = 14.dp).semantics { liveRegion = LiveRegionMode.Assertive },
            )
            TextButton(onDismiss, Modifier.testTag(AccountReadyGateTestTags.WRITE_REFUSED_OK)) {
                Text(
                    kmpStringResource(Res.string.kmplib_account_ready_write_refused_ok),
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

/** Troca normal leva menos que isto; passando, a tela explica. */
private const val EXPLAIN_AFTER_MILLIS = 6_000L
