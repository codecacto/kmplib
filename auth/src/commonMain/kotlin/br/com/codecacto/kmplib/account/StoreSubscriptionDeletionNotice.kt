package br.com.codecacto.kmplib.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_account_deletion_store_notice
import br.com.codecacto.kmplib.generated.resources.kmplib_paywall_manage
import br.com.codecacto.kmplib.platform.getUrlLauncher
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import org.jetbrains.compose.resources.StringResource

/** O passo a passo do cancelamento NESTE aparelho; `null` = plataforma sem loja (computador). */
internal expect val storeCancellationSteps: StringResource?

/**
 * **Excluir a conta não cancela a assinatura da loja** (2.408.0; padrão da fábrica, fundador, 23/dez/2026): o aviso, o passo a
 * passo e o botão que abre as assinaturas da loja do aparelho. Nas duas lojas quem cancela é a pessoa: nada aqui cancela por
 * ela, e nada impede nem atrasa a exclusão.
 *
 * Vai na tela em que a exclusão é CONFIRMADA, em todo app com conta que vende assinatura pela loja. Com o
 * [AccountDeletionDialog], basta `storeSubscriptionNotice = true`; com diálogo próprio, ponha este bloco acima do campo.
 * Não cita o nome de loja nenhuma (regra das duas lojas).
 */
@Composable
fun StoreSubscriptionDeletionNotice(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    textColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    textAlign: TextAlign = TextAlign.Center,
) {
    val passos = storeCancellationSteps
    Column(
        modifier = modifier.fillMaxWidth().testTag(STORE_SUBSCRIPTION_NOTICE_TAG),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        (listOf(Res.string.kmplib_account_deletion_store_notice) + listOfNotNull(passos)).forEach {
            Text(
                text = kmpStringResource(it),
                style = MaterialTheme.typography.bodyMedium,
                color = textColor,
                textAlign = textAlign,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (passos != null) {
            TextButton(
                onClick = { getUrlLauncher().openSubscriptionManagement() },
                enabled = enabled,
                modifier = Modifier.heightIn(min = 48.dp).testTag(STORE_SUBSCRIPTION_NOTICE_BUTTON_TAG),
            ) { Text(kmpStringResource(Res.string.kmplib_paywall_manage)) }
        }
    }
}

/** Ids para o Maestro. */
const val STORE_SUBSCRIPTION_NOTICE_TAG: String = "conta-exclusao-aviso-loja"
const val STORE_SUBSCRIPTION_NOTICE_BUTTON_TAG: String = "conta-exclusao-aviso-loja-btn-gerenciar"
