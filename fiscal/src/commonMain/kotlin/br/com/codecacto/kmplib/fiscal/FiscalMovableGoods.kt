package br.com.codecacto.kmplib.fiscal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import br.com.codecacto.kmplib.fiscal.generated.resources.*
import br.com.codecacto.kmplib.ui.components.AppOutlinedButton

/**
 * Bens locados da locação de bens móveis (`990401`): uma linha por bem — NCM (8 dígitos, só números), descrição e
 * quantidade — com "Adicionar bem" e remover. [prefix] é a chave dos erros do servidor (`bensMoveis` na nota,
 * `padroes.bensMoveis` no cadastro). (2.399.0)
 */
@Composable
internal fun FiscalMovableGoodsEditor(
    goods: List<FiscalMovableGoodDraft>,
    prefix: String,
    errors: FiscalFieldErrors,
    hint: String,
    onAdd: () -> Unit,
    onUpdate: (Int, (FiscalMovableGoodDraft) -> FiscalMovableGoodDraft) -> Unit,
    onRemove: (Int) -> Unit,
) {
    Column(Modifier.fillMaxWidth().testTag(FiscalTestTags.BENS), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(fiscalString(Res.string.fiscal_bens_titulo), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        errors.textOf(prefix)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        goods.forEachIndexed { i, g ->
            key(i) {
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                fiscalString(Res.string.fiscal_bem_n, i + 1),
                                style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { onRemove(i) }, modifier = Modifier.testTag("${FiscalTestTags.BEM_REMOVER}-$i")) {
                                Icon(Icons.Outlined.Delete, contentDescription = fiscalString(Res.string.fiscal_bem_remover, i + 1))
                            }
                        }
                        FiscalTextField(
                            value = g.ncm,
                            onValueChange = { v -> onUpdate(i) { it.copy(ncm = v.take(8)) } },
                            label = fiscalString(Res.string.fiscal_bem_ncm),
                            mask = FiscalMask.DIGITS,
                            error = errors.textOf("$prefix[$i].ncm"),
                            testTag = "${FiscalTestTags.BEM_NCM}-$i",
                        )
                        FiscalTextField(
                            value = g.descricao,
                            onValueChange = { v -> onUpdate(i) { it.copy(descricao = v.take(FISCAL_BEM_DESCRICAO_MAX)) } },
                            label = fiscalString(Res.string.fiscal_bem_descricao),
                            error = errors.textOf("$prefix[$i].descricao"),
                            testTag = "${FiscalTestTags.BEM_DESCRICAO}-$i",
                        )
                        FiscalTextField(
                            value = g.quantidade,
                            onValueChange = { v -> onUpdate(i) { it.copy(quantidade = v.take(3)) } },
                            label = fiscalString(Res.string.fiscal_bem_quantidade),
                            mask = FiscalMask.DIGITS,
                            keyboardType = KeyboardType.Number,
                            error = errors.textOf("$prefix[$i].quantidade"),
                            testTag = "${FiscalTestTags.BEM_QUANTIDADE}-$i",
                        )
                    }
                }
            }
        }
        if (goods.size < FISCAL_BENS_MOVEIS_MAX) {
            AppOutlinedButton(
                text = fiscalString(Res.string.fiscal_bem_adicionar),
                onClick = onAdd,
                modifier = Modifier.fillMaxWidth().testTag(FiscalTestTags.BEM_ADICIONAR),
            )
        }
    }
}
