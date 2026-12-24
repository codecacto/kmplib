package br.com.codecacto.kmplib.ui.components

import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_confirm
import br.com.codecacto.kmplib.generated.resources.kmplib_cancel
import br.com.codecacto.kmplib.generated.resources.kmplib_ok
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import br.com.codecacto.kmplib.ui.theme.readableContentColorFor
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import br.com.codecacto.kmplib.platform.automation.DialogTestTags
import br.com.codecacto.kmplib.platform.automation.exposeTestTagsAsResourceId
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Dialog genérico customizável
 *
 * @param show Se o dialog está visível
 * @param onDismiss Callback ao fechar o dialog
 * @param modifier Modificador customizado
 * @param title Título do dialog (opcional)
 * @param icon Ícone do dialog (opcional)
 * @param dismissOnClickOutside Se permite fechar ao clicar fora
 * @param dismissOnBackPress Se permite fechar com botão voltar
 * @param content Conteúdo principal do dialog
 */
@Composable
fun AppDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    icon: ImageVector? = null,
    dismissOnClickOutside: Boolean = true,
    dismissOnBackPress: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    if (show && !closedByAccountChange(onDismiss)) {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(
                dismissOnClickOutside = dismissOnClickOutside,
                dismissOnBackPress = dismissOnBackPress
            )
        ) {
            Surface(
                // O diálogo é outra janela: nem o `dismissKeyboardOnTapOutside` nem o
                // `testTagsAsResourceId` da raiz do app o alcançam (este último deixava todo nó do
                // diálogo com `resource-id=""` para o Maestro até a 2.233.0). Os dois se religam aqui.
                modifier = modifier
                    .fillMaxWidth()
                    .dismissKeyboardOnTapOutside()
                    .exposeTestTagsAsResourceId(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 6.dp
            ) {
                Column(
                    // O id do contêiner fica num nó NOSSO, não no `modifier` do app — um `testTag`
                    // que o app passe lá continua valendo.
                    modifier = Modifier.testTag(DialogTestTags.CONTAINER).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Ícone (opcional)
                    icon?.let {
                        Icon(
                            imageVector = it,
                            contentDescription = null,
                            modifier = Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }

                    // Título (opcional)
                    title?.let {
                        Text(
                            text = it,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag(DialogTestTags.TITULO)
                        )
                    }

                    // Conteúdo customizado
                    content()
                }
            }
        }
    }
}

/**
 * Dialog com botões de ação
 *
 * @param show Se o dialog está visível
 * @param onDismiss Callback ao fechar o dialog
 * @param title Título do dialog
 * @param message Mensagem do dialog
 * @param modifier Modificador customizado
 * @param icon Ícone do dialog (opcional)
 * @param confirmText Texto do botão de confirmar
 * @param dismissText Texto do botão de cancelar (null = sem botão)
 * @param onConfirm Callback ao confirmar
 * @param isLoading Se está em estado de loading
 * @param confirmButtonColor Cor do botão de confirmar. Ação destrutiva (Sair, Excluir): passe
 *   `MaterialTheme.colorScheme.error` — o texto sai em `onError` (branco no vermelho).
 * @param dismissOnClickOutside Se permite fechar ao clicar fora
 * @param confirmContentColor Texto/indicador do botão de confirmar (2.333.0). Default: calculado
 *   pela cor EFETIVA do botão ([readableContentColorFor] de [confirmButtonColor]) — o `on*` do tema
 *   quando a cor é do tema, senão branco ou preto pelo contraste AA (≥ 4,5:1). Até a 2.332.0 era o
 *   `onPrimary` do tema qualquer que fosse a cor do botão: com primária clara, "Sair" saía PRETO
 *   sobre o vermelho. Passe uma cor só para fugir da regra.
 *
 * O cancelar é um botão com CONTORNO (`outline`) e texto em `onSurface` — legível em qualquer marca
 * e tema; até a 2.332.0 era `Color.Gray` fixo (apagado no claro, sumido no escuro).
 */
@Composable
fun AppAlertDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    confirmText: String = kmpStringResource(Res.string.kmplib_ok),
    dismissText: String? = kmpStringResource(Res.string.kmplib_cancel),
    onConfirm: () -> Unit = onDismiss,
    isLoading: Boolean = false,
    confirmButtonColor: Color = MaterialTheme.colorScheme.primary,
    dismissOnClickOutside: Boolean = true,
    confirmContentColor: Color = readableContentColorFor(confirmButtonColor),
) {
    AppDialog(
        show = show,
        onDismiss = onDismiss,
        title = title,
        icon = icon,
        dismissOnClickOutside = dismissOnClickOutside && !isLoading,
        dismissOnBackPress = !isLoading,
        modifier = modifier
    ) {
        // Mensagem
        Text(
            text = message,
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag(DialogTestTags.MENSAGEM)
        )

        // Botões de ação
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Botão cancelar (opcional)
            dismissText?.let {
                DialogDismissButton(
                    text = it,
                    onClick = onDismiss,
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f).testTag(DialogTestTags.BTN_CANCELAR),
                )
            }

            // Botão confirmar
            AppButton(
                text = confirmText,
                onClick = onConfirm,
                modifier = Modifier.weight(1f).testTag(DialogTestTags.BTN_CONFIRMAR),
                isLoading = isLoading,
                primaryColor = confirmButtonColor,
                contentColor = confirmContentColor,
                height = 48.dp
            )
        }
    }
}

/**
 * Dialog com input de texto
 *
 * @param show Se o dialog está visível
 * @param onDismiss Callback ao fechar o dialog
 * @param title Título do dialog
 * @param textFieldValue Valor do campo de texto
 * @param onTextFieldValueChange Callback quando o valor do texto muda
 * @param modifier Modificador customizado
 * @param message Mensagem do dialog (opcional)
 * @param textFieldLabel Label do campo de texto
 * @param textFieldPlaceholder Placeholder do campo de texto
 * @param textFieldError Erro do campo de texto (null = sem erro)
 * @param confirmText Texto do botão de confirmar
 * @param dismissText Texto do botão de cancelar
 * @param onConfirm Callback ao confirmar
 * @param isLoading Se está em estado de loading
 * @param confirmEnabled Se o botão de confirmar aceita toque (2.281.0). Default `true` = o
 *   comportamento de sempre. Com `false` o botão fica no estado desabilitado do tema e é anunciado
 *   como desabilitado pelo TalkBack/VoiceOver (semântica `disabled` do `Button` do Material3), e
 *   [onConfirm] não é chamado. É o "digite EXCLUIR" da exclusão de conta: passe
 *   `confirmEnabled = typedConfirmationMatches(digitado, "EXCLUIR")` — o confirmar só acende quando
 *   a palavra confere. O cancelar não é afetado.
 * @param errorMessage erro que **não é do campo** (2.302.0) — a recusa do servidor ("Transfira ou
 *   encerre o estabelecimento antes de excluir a conta"). Aparece logo acima dos botões, em vermelho,
 *   como região viva (o leitor de tela anuncia), com o id `dialogo-erro`. `null` = nada. Erro do
 *   próprio campo continua em [textFieldError].
 * @param confirmButtonColor Cor do botão de confirmar (2.333.0). Default = primária, como sempre foi;
 *   ação destrutiva (o "digite EXCLUIR") = `MaterialTheme.colorScheme.error`.
 * @param confirmContentColor Texto do botão de confirmar (2.333.0) — calculado pela cor do botão,
 *   como no [AppAlertDialog].
 *
 * @param keepTextLocally O texto **mora no campo** (2.353.2, default `true`) — o mesmo
 *   `keepTextLocally` do [AppTextField]. Até a 2.353.1 o campo era controlado só por
 *   [textFieldValue] e, no iPhone, a digitação rápida perdia ou trocava letras de lugar ("EXCLUIR"
 *   virava "EXCLURI", "XCLUIRE", "EXCLUR"): o "digite EXCLUIR" da exclusão de conta podia nunca
 *   conferir. [textFieldValue] continua sendo ouvido quando a tela muda o texto por outro motivo
 *   (limpar, preencher). Passe `false` só se [onTextFieldValueChange] RECUSA teclas (não muda o
 *   valor) — com o texto local, a tecla recusada ficaria na tela; filtrar/cortar funciona com `true`.
 *
 * O cancelar é um botão com CONTORNO (`outline`) e texto em `onSurface` (era `Color.Gray` até a 2.332.0).
 */
@Composable
fun AppInputDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    title: String,
    textFieldValue: String,
    onTextFieldValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    message: String? = null,
    textFieldLabel: String = "",
    textFieldPlaceholder: String = "",
    textFieldError: String? = null,
    confirmText: String = kmpStringResource(Res.string.kmplib_confirm),
    dismissText: String = kmpStringResource(Res.string.kmplib_cancel),
    onConfirm: () -> Unit,
    isLoading: Boolean = false,
    confirmEnabled: Boolean = true,
    errorMessage: String? = null,
    confirmButtonColor: Color = MaterialTheme.colorScheme.primary,
    confirmContentColor: Color = readableContentColorFor(confirmButtonColor),
    keepTextLocally: Boolean = true,
    // 2.408.0: bloco entre a mensagem e o campo (ex.: aviso com botão). Com ele, só o miolo rola.
    extraContent: (@Composable () -> Unit)? = null,
) {
    AppDialog(
        show = show,
        onDismiss = onDismiss,
        title = title,
        dismissOnClickOutside = !isLoading,
        dismissOnBackPress = !isLoading,
        modifier = modifier
    ) {
        val rolagem = rememberScrollState()
        Column(
            modifier = if (extraContent == null) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rolagem),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Mensagem (opcional)
            message?.let {
                Text(
                    text = it,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(DialogTestTags.MENSAGEM)
                )
            }

            extraContent?.invoke()

            // Campo de texto
            AppTextField(
                value = textFieldValue,
                onValueChange = onTextFieldValueChange,
                label = textFieldLabel,
                placeholder = textFieldPlaceholder,
                errorMessage = textFieldError,
                enabled = !isLoading,
                modifier = Modifier.testTag(DialogTestTags.INPUT),
                keepTextLocally = keepTextLocally,
            )
        }

        // Erro que não é do campo: junto dos botões, onde o olho está depois do toque.
        errorMessage?.takeIf { it.isNotBlank() }?.let {
            Text(
                text = it,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(DialogTestTags.ERRO)
                    .semantics { liveRegion = LiveRegionMode.Polite }
            )
        }

        // Botões de ação
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DialogDismissButton(
                text = dismissText,
                onClick = onDismiss,
                enabled = !isLoading,
                modifier = Modifier.weight(1f).testTag(DialogTestTags.BTN_CANCELAR),
            )

            AppButton(
                text = confirmText,
                onClick = onConfirm,
                modifier = Modifier.weight(1f).testTag(DialogTestTags.BTN_CONFIRMAR),
                isLoading = isLoading,
                // `enabled = false` no `Button` do Material3 = estado visual desabilitado do tema +
                // `SemanticsProperties.Disabled` (o leitor de tela anuncia "desativado") + clique
                // ignorado. O `isLoading` continua desligando o botão por conta própria.
                enabled = confirmEnabled,
                primaryColor = confirmButtonColor,
                contentColor = confirmContentColor,
                height = 48.dp
            )
        }
    }
}

/**
 * O "Cancelar" dos diálogos da lib (2.333.0): botão com CONTORNO do tema (`outline`) e texto em
 * `onSurface` com peso médio — o botão secundário do Material3, legível sobre a superfície em
 * qualquer marca e nos dois temas, sem competir com a ação principal. Substitui o `Color.Gray`
 * fixo, que no claro ficava apagado (~3,5:1 de texto) e no escuro quase sumia.
 */
@Composable
internal fun DialogDismissButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    AppOutlinedButton(
        text = text,
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        borderColor = MaterialTheme.colorScheme.outline,
        contentColor = MaterialTheme.colorScheme.onSurface,
        height = 48.dp,
    )
}

/**
 * `true` se [typed] é a palavra de confirmação [expected], **sem diferenciar caixa e ignorando
 * todo espaço** (2.281.0) — "excluir", " EXCLUIR " e "EX CLUIR" conferem. É a mesma régua do
 * `AccountDeletionConfirmation.matches` da backlib (o servidor que confere o `{"confirmacao": …}`):
 * a intenção é provar atenção, não testar digitação. [expected] em branco nunca confere.
 *
 * Uso típico, com o [AppInputDialog]:
 * ```kotlin
 * val confere = typedConfirmationMatches(digitado, "EXCLUIR")
 * AppInputDialog(…, textFieldValue = digitado, confirmEnabled = confere, onConfirm = { if (confere) excluir() })
 * ```
 */
fun typedConfirmationMatches(typed: String, expected: String): Boolean {
    val alvo = expected.filterNot(Char::isWhitespace)
    if (alvo.isEmpty()) return false
    return typed.filterNot(Char::isWhitespace).equals(alvo, ignoreCase = true)
}
