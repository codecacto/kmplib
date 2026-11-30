package br.com.codecacto.kmplib.appupdate

import br.com.codecacto.kmplib.platform.automation.exposeTestTagsAsResourceId
import br.com.codecacto.kmplib.platform.automation.DialogTestTags
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Wrapper de entry point que aplica a política de Force Update sobre o [content] do app.
 *
 * Faz o [AppUpdateService.check] uma vez (via [LaunchedEffect] na chave de identidade da config) e:
 * - **Hard** → tela bloqueante full-screen ([HardUpdateScreen]) POR CIMA do [content], sem toque,
 *   sem voltar e sem como dispensar.
 * - **Soft** → o [content] normalmente + um diálogo dispensável ([SoftUpdateDialog])
 *   ("Atualizar" / "Agora não"); a dispensa vale para aquela versão.
 * - **None** ou ainda checando → apenas o [content].
 *
 * Desde a 2.204.0 o [content] fica num lugar fixo da árvore: até lá ele era chamado em ramos
 * diferentes do `when`, e a chegada de um `Soft` na abertura **remontava o app inteiro**.
 *
 * Best-effort: como [AppUpdateService.check] nunca lança nem bloqueia em falha, qualquer erro de
 * rede simplesmente deixa o [content] passar.
 *
 * Deve envolver a raiz da navegação, tipicamente dentro do `AppTheme`:
 * ```kotlin
 * AppTheme(colorPalette = ...) {
 *     ProvideIsCompact {
 *         AppUpdateGate(config = appUpdateConfig) {
 *             AppNavHost()
 *         }
 *     }
 * }
 * ```
 *
 * @param config Configuração da checagem. Mudanças de identidade re-disparam o `check()`.
 * @param texts Textos da UI (defaults pt-BR).
 * @param onUpdate (2.386.0) O que o botão "Atualizar" faz. `null` (padrão) = abrir a loja, como sempre.
 * @param content Conteúdo real do app.
 */
@Composable
fun AppUpdateGate(
    config: AppUpdateConfig,
    texts: AppUpdateTexts = AppUpdateTexts(),
    onUpdate: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val service = remember(config) { AppUpdateService(config) }
    val state = remember { AppServiceGateState() }

    LaunchedEffect(config) {
        // `check()` é best-effort e nunca lança; trocar a config cancela a consulta da anterior.
        state.publish(AppServiceStatus(update = service.check()))
    }

    ServiceGateHost(
        state = state,
        texts = AppServiceTexts(),
        updateTexts = texts,
        formatUntil = null,
        // Este gate não conhece manutenção, então a tela que teria "tentar de novo" nunca aparece.
        onRetry = {},
        onUpdate = onUpdate,
        content = content,
    )
}

/**
 * Tela bloqueante de atualização obrigatória. Sem botão de fechar/voltar — só "Atualizar".
 * Ocupa toda a tela com um [Surface] opaco, impedindo interação com o conteúdo por baixo.
 */
@Composable
fun HardUpdateScreen(
    texts: AppUpdateTexts = AppUpdateTexts(),
    serverMessage: String? = null,
    onUpdate: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Tela cheia por cima do app: com edge-to-edge (Android 15 / iOS) o conteúdo
                // respeita status bar, barra de gestos e recorte; o fundo do Surface vai até a borda.
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = texts.updateIconContentDescription,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp),
                )
                Text(
                    text = texts.hardTitle,
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                    textAlign = TextAlign.Center,
                )
                Text(
                    text = serverMessage?.takeIf { it.isNotBlank() } ?: texts.hardMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                Button(
                    onClick = onUpdate,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(texts.hardUpdateButton)
                }
            }
        }
    }
}

/**
 * Diálogo dispensável de atualização opcional ("Atualizar" / "Agora não").
 */
@Composable
fun SoftUpdateDialog(
    texts: AppUpdateTexts = AppUpdateTexts(),
    serverMessage: String? = null,
    latestVersionName: String? = null,
    onUpdate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val baseMessage = serverMessage?.takeIf { it.isNotBlank() } ?: texts.softMessage
    val message = latestVersionName?.takeIf { it.isNotBlank() }
        ?.let { "$baseMessage (v$it)" }
        ?: baseMessage

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = texts.updateIconContentDescription,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = { Text(texts.softTitle, modifier = Modifier.testTag(DialogTestTags.TITULO)) },
        text = { Text(message, modifier = Modifier.testTag(DialogTestTags.MENSAGEM)) },
        confirmButton = {
            Button(onClick = onUpdate, modifier = Modifier.testTag(DialogTestTags.BTN_CONFIRMAR)) {
                Text(texts.softUpdateButton)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag(DialogTestTags.BTN_CANCELAR)) {
                Text(texts.softDismissButton)
            }
        },
        // `AlertDialog` é outra janela; o `modifier` cai na superfície de dentro dela.
        modifier = Modifier.exposeTestTagsAsResourceId().testTag(DialogTestTags.CONTAINER),
    )
}
