package br.com.codecacto.kmplib.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.codecacto.kmplib.ui.theme.AppTheme
import org.jetbrains.compose.ui.tooling.preview.Preview

/** Só para o teste de alinhamento achar a caixa dentro da linha. */
internal const val APP_CHECKBOX_BOX_TAG = "app-checkbox-caixa"

/** O que o `Checkbox` do Material ocupa sem clique próprio: quadrado de 20dp + 2dp de cada lado. */
private val AlturaDaCaixa = 24.dp

/**
 * Checkbox acessível com rótulo clicável.
 *
 * A linha inteira (checkbox + label) é clicável e exposta para acessibilidade
 * via [Modifier.toggleable] com [Role.Checkbox], garantindo que leitores de tela
 * anunciem o estado de marcação e o texto do rótulo de forma unificada.
 *
 * Cores derivam de [MaterialTheme.colorScheme] (sem cores hardcoded).
 *
 * ## A caixa alinha pela PRIMEIRA LINHA do rótulo, não pelo meio dele
 *
 * Rótulo de consentimento tem parágrafo, não três palavras — e com `CenterVertically` a caixa
 * descia para o meio de um bloco de seis linhas, longe do começo da frase que ela governa. O olho
 * lê de cima, e uma caixa solta no meio do texto parece pertencer à linha que está ao lado dela.
 *
 * A caixa mora num espaço da altura da **primeira linha** do rótulo e fica no centro dele, então os dois
 * centros coincidem com qualquer estilo de texto e com a letra do aparelho ampliada. Até a 2.412.0 a conta era
 * um número fixo (10dp), que supunha a caixa com 40dp de altura: sem clique próprio (`onCheckedChange = null`)
 * ela mede 24dp, e o texto saía 7dp ABAIXO da caixa (13dp com a letra ampliada). Provado em `AppCheckboxAlinhamentoTest`.
 *
 * Uso típico: aceite de termos LGPD no onboarding.
 *
 * ```kotlin
 * AppCheckbox(
 *     checked = aceitouTermos,
 *     onCheckedChange = { aceitouTermos = it },
 *     label = "Li e aceito os termos de uso e a política de privacidade"
 * )
 * ```
 *
 * @param checked Estado atual de marcação.
 * @param onCheckedChange Callback disparado ao alternar o estado.
 * @param label Texto descritivo exibido ao lado do checkbox.
 * @param modifier Modificador externo aplicado à linha.
 * @param enabled Se o controle está habilitado para interação.
 */
@Composable
fun AppCheckbox(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val estilo = MaterialTheme.typography.bodyMedium
    val linha = with(LocalDensity.current) { (if (estilo.lineHeight.isSp) estilo.lineHeight else 20.sp).toDp() }
    // A maior das duas alturas: em letra pequena quem manda é a caixa, em letra ampliada é a linha.
    val altura = maxOf(linha, AlturaDaCaixa)
    Row(
        modifier = modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = onCheckedChange
        ).padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // onCheckedChange = null: a interação é tratada pelo Row.toggleable acima,
        // evitando duplicidade de nós semânticos para o leitor de tela.
        Box(Modifier.height(altura), contentAlignment = Alignment.Center) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                enabled = enabled,
                modifier = Modifier.testTag(APP_CHECKBOX_BOX_TAG)
            )
        }
        Text(
            text = label,
            style = estilo,
            color = if (enabled) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
            },
            modifier = Modifier.padding(top = (altura - linha) / 2, end = 4.dp)
        )
    }
}

@Suppress("DEPRECATION")
@Preview
@Composable
private fun AppCheckboxPreview() {
    AppTheme {
        AppCheckbox(
            checked = true,
            onCheckedChange = {},
            label = "Li e aceito os termos de uso e a política de privacidade"
        )
    }
}

/** O caso que motivou o alinhamento no topo: rótulo de consentimento, com parágrafo. */
@Suppress("DEPRECATION")
@Preview
@Composable
private fun AppCheckboxRotuloLongoPreview() {
    AppTheme {
        AppCheckbox(
            checked = false,
            onCheckedChange = {},
            label = "Autorizo o contato de um especialista autorizado pelo telefone informado e " +
                "o compartilhamento dos meus dados com o parceiro responsável pelo atendimento, " +
                "para que ele possa apresentar as condições disponíveis para mim."
        )
    }
}

@Suppress("DEPRECATION")
@Preview
@Composable
private fun AppCheckboxUncheckedPreview() {
    AppTheme {
        AppCheckbox(
            checked = false,
            onCheckedChange = {},
            label = "Aceito receber comunicações por e-mail"
        )
    }
}
