package br.com.codecacto.kmplib.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.codecacto.kmplib.platform.automation.DialogTestTags
import br.com.codecacto.kmplib.ui.components.AppButton
import br.com.codecacto.kmplib.ui.components.AppOutlinedButton
import br.com.codecacto.kmplib.ui.components.AppTextField

// Peças comuns dos diálogos destrutivos em passos (exclusão com código, Começar do zero) — o mesmo
// desenho e os mesmos ids do `AppInputDialog` (`dialogo-*`).

@Composable
internal fun DialogMessage(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.testTag(DialogTestTags.MENSAGEM),
    )
}

@Composable
internal fun DialogWordField(
    typed: String,
    onTyped: (String) -> Unit,
    label: String,
    placeholder: String,
    error: String?,
    enabled: Boolean,
) {
    AppTextField(
        value = typed,
        onValueChange = onTyped,
        label = label,
        placeholder = placeholder,
        errorMessage = error,
        enabled = enabled,
        modifier = Modifier.testTag(DialogTestTags.INPUT),
        // O texto mora no campo: no iPhone a digitação rápida trocava letras (2.353.2).
        keepTextLocally = true,
    )
}

/** Recusa que não é de campo: junto dos botões, região viva. Em branco = nada. */
@Composable
internal fun DialogError(message: String?) {
    message?.takeIf { it.isNotBlank() }?.let {
        Text(
            text = it,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(DialogTestTags.ERRO)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

/** Secundário com contorno à esquerda, ação à direita (vermelha quando [destructive]). */
@Composable
internal fun DialogButtons(
    dismissText: String,
    onDismiss: () -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    confirmEnabled: Boolean,
    isLoading: Boolean,
    destructive: Boolean,
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AppOutlinedButton(
            text = dismissText,
            onClick = onDismiss,
            enabled = !isLoading,
            borderColor = MaterialTheme.colorScheme.outline,
            contentColor = MaterialTheme.colorScheme.onSurface,
            height = 48.dp,
            modifier = Modifier.weight(1f).testTag(DialogTestTags.BTN_CANCELAR),
        )
        AppButton(
            text = confirmText,
            onClick = onConfirm,
            enabled = confirmEnabled,
            isLoading = isLoading,
            primaryColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            height = 48.dp,
            modifier = Modifier.weight(1f).testTag(DialogTestTags.BTN_CONFIRMAR),
        )
    }
}
