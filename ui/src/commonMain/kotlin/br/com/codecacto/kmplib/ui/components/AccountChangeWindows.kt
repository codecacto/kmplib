package br.com.codecacto.kmplib.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.compositionLocalOf
import br.com.codecacto.kmplib.ui.KmpLibUiInternalApi

/**
 * A conta da sessão está mudando (quem diz é o `AccountReadyGate` do `kmplib-sync`). Diálogo, folha e menu abrem em janela
 * própria, por cima da cobertura: cada um da lib pergunta aqui e se fecha.
 */
@KmpLibUiInternalApi
val LocalAccountChanging: ProvidableCompositionLocal<Boolean> = compositionLocalOf { false }

/**
 * `true` = não desenhe a janela. Também a dispensa pelo caminho de sempre ([onDismiss]), para ela não voltar com o dado da
 * conta anterior; a que não aceita dispensa (senha obrigatória) some e reaparece quando a troca termina.
 */
@OptIn(KmpLibUiInternalApi::class)
@Composable
internal fun closedByAccountChange(onDismiss: (() -> Unit)?): Boolean {
    val changing = LocalAccountChanging.current
    val dismiss by rememberUpdatedState(onDismiss)
    if (changing) LaunchedEffect(Unit) { dismiss?.invoke() }
    return changing
}
