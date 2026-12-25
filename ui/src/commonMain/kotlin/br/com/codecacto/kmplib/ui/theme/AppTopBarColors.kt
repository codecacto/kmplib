package br.com.codecacto.kmplib.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/**
 * Cores da barra do topo das telas da lib, para o app cujo topo não é da cor da superfície (2.410.0).
 *
 * Passe uma vez em `AppTheme(topBarColors = …)` e valem em toda tela da lib com a barra padrão (Sobre, Feedback,
 * Ajuda, Biblioteca, Licenças, Desenvolvido por, Contato, Premium, notas fiscais, lixeira) e em todo
 * `AppTopBar`/`BackTopBar`/`MenuTopBar`/`SimpleTopBar`/`SearchTopBar` do app que não receba cor própria. A barra
 * também acerta os ícones da barra de status do Android ([SystemBarsAppearance]).
 *
 * Não muda as barras com identidade própria: `kmplib-familia` e `kmplib-inspection`.
 *
 * @param container fundo da barra, opaco.
 * @param title cor do título e do subtítulo. Padrão: branco ou escuro, o que for legível sobre [container].
 * @param icons cor da seta de voltar e das ações. Padrão: a do [title].
 */
@Immutable
data class AppTopBarColors(
    val container: Color,
    val title: Color = ColorContrast.readableOn(container),
    val icons: Color = title,
)

/**
 * As cores que o tema definiu para a barra do topo; `null` (padrão) = a barra na cor de superfície de sempre.
 *
 * Para mudar só um trecho do app: `CompositionLocalProvider(LocalAppTopBarColors provides AppTopBarColors(…)) { … }`.
 */
val LocalAppTopBarColors = staticCompositionLocalOf<AppTopBarColors?> { null }

/**
 * Ícones da barra de status legíveis sobre a barra do topo do tema. Toda barra da lib que usa
 * [LocalAppTopBarColors] chama; sem cor definida, o pedido do `AppTheme` continua valendo.
 */
@Composable
fun TopBarSystemBars(colors: AppTopBarColors?) {
    if (colors != null) {
        SystemBarsAppearance(
            statusBarBackground = colors.container,
            navigationBarBackground = MaterialTheme.colorScheme.background,
        )
    }
}
