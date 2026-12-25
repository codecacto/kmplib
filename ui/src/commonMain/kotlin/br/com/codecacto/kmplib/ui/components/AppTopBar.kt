package br.com.codecacto.kmplib.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.codecacto.kmplib.platform.automation.TopBarTestTags
import br.com.codecacto.kmplib.ui.theme.LocalAppTopBarColors
import br.com.codecacto.kmplib.ui.theme.TopBarSystemBars

/**
 * Tipo de navegação na TopBar
 */
enum class NavigationType {
    NONE,       // Sem botão de navegação
    BACK,       // Botão voltar
    MENU        // Botão de menu (hambúrguer)
}

/**
 * Barra superior de navegação customizável
 *
 * @param title Título da tela
 * @param modifier Modificador customizado
 * @param navigationType Tipo de botão de navegação
 * @param navigationIcon Ícone customizado de navegação (sobrescreve navigationType)
 * @param onNavigationClick Callback do botão de navegação
 * @param actions Ações à direita (ícones, botões)
 * @param centerTitle Se o título deve ser centralizado
 * @param backgroundColor Cor de fundo. Sem ela, a do tema (`AppTheme(topBarColors)`, 2.410.0) ou a superfície
 * @param contentColor Cor do conteúdo (texto e ícones). Sem ela, segue a mesma ordem do fundo
 * @param elevation Elevação da barra
 * @param titleSize Tamanho da fonte do título
 * O texto do título leva a `testTag` [TopBarTestTags.TITULO] (`topbar-titulo`, 2.237.0): é o alvo
 * NÃO interativo que os flows do Maestro tocam para baixar o teclado no iOS (ver [TopBarTestTags]).
 * O ícone de navegação leva `topbar-voltar` / `topbar-menu` (2.244.0) — o voltar portável do flow.
 *
 * @param subtitle Segunda linha da barra, abaixo do título (2.181.0). `null` = barra de uma linha,
 *   como sempre foi.
 *
 * ## Para que serve a segunda linha
 *
 * É o **contexto do que está aberto**, não uma explicação: o período da viagem sob "Tarefas", o
 * nome da casa sob "Histórico", a placa sob "Vistoria". Sem ela, esse dado descia para o topo do
 * conteúdo — onde some ao rolar, justamente quando a pessoa precisa lembrar de qual registro está
 * vendo. Uma linha, elipse no fim: quem não couber ali não pertence à barra.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppTopBar(
    title: String,
    modifier: Modifier = Modifier,
    navigationType: NavigationType = NavigationType.NONE,
    navigationIcon: ImageVector? = null,
    onNavigationClick: () -> Unit = {},
    actions: @Composable RowScope.() -> Unit = {},
    centerTitle: Boolean = false,
    backgroundColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    elevation: Dp = 0.dp,
    titleSize: TextUnit = 20.sp,
    subtitle: String? = null
) {
    val navIcon: ImageVector? = navigationIcon ?: when (navigationType) {
        NavigationType.BACK -> Icons.AutoMirrored.Filled.ArrowBack
        NavigationType.MENU -> Icons.Default.Menu
        NavigationType.NONE -> null
    }

    // Cor própria da chamada vence; sem ela, a do tema; sem nenhuma, a superfície de sempre.
    val themed = LocalAppTopBarColors.current.takeIf { backgroundColor == Color.Unspecified }
    TopBarSystemBars(themed)
    val container = themed?.container ?: backgroundColor.takeOrElse { MaterialTheme.colorScheme.surface }
    val titleColor = contentColor.takeOrElse { themed?.title ?: MaterialTheme.colorScheme.onSurface }
    val iconColor = contentColor.takeOrElse { themed?.icons ?: MaterialTheme.colorScheme.onSurface }

    TopAppBar(
        title = {
            if (centerTitle) {
                // Título centralizado
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    TopBarTitle(
                        title = title,
                        subtitle = subtitle,
                        titleSize = titleSize,
                        centered = true
                    )
                }
            } else {
                // Título à esquerda
                TopBarTitle(
                    title = title,
                    subtitle = subtitle,
                    titleSize = titleSize,
                    centered = false
                )
            }
        },
        modifier = modifier,
        navigationIcon = {
            navIcon?.let {
                // Id para o flow Maestro voltar nas DUAS plataformas: o `- back` não existe no iOS.
                val navTag = when (navigationType) {
                    NavigationType.BACK -> TopBarTestTags.VOLTAR
                    NavigationType.MENU -> TopBarTestTags.MENU
                    NavigationType.NONE -> null
                }
                IconButton(
                    onClick = onNavigationClick,
                    modifier = if (navTag != null) Modifier.testTag(navTag) else Modifier,
                ) {
                    Icon(
                        imageVector = it,
                        contentDescription = when (navigationType) {
                            NavigationType.BACK -> "Voltar"
                            NavigationType.MENU -> "Menu"
                            NavigationType.NONE -> null
                        }
                    )
                }
            }
        },
        actions = actions,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = container,
            titleContentColor = titleColor,
            navigationIconContentColor = iconColor,
            actionIconContentColor = iconColor
        )
    )
}

/**
 * O bloco de texto da barra: título e, quando houver, a linha de contexto embaixo dele.
 *
 * A cor da segunda linha sai do **conteúdo da própria barra** ([LocalContentColor], que o
 * `TopAppBar` já preenche com o `contentColor` recebido) com opacidade reduzida — e não de um token
 * fixo como `onSurfaceVariant`, que ficaria ilegível numa barra colorida.
 */
@Composable
private fun TopBarTitle(
    title: String,
    subtitle: String?,
    titleSize: TextUnit,
    centered: Boolean
) {
    if (subtitle == null) {
        Text(
            text = title,
            modifier = Modifier.testTag(TopBarTestTags.TITULO),
            fontSize = titleSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        return
    }
    Column(
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Text(
            text = title,
            modifier = Modifier.testTag(TopBarTestTags.TITULO),
            fontSize = titleSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            fontSize = 12.sp,
            fontWeight = FontWeight.Normal,
            color = LocalContentColor.current.copy(alpha = 0.75f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start
        )
    }
}

/**
 * TopBar simples apenas com título
 */
@Composable
fun SimpleTopBar(
    title: String,
    modifier: Modifier = Modifier,
    backgroundColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified
) {
    AppTopBar(
        title = title,
        modifier = modifier,
        navigationType = NavigationType.NONE,
        backgroundColor = backgroundColor,
        contentColor = contentColor
    )
}

/**
 * TopBar com botão voltar
 */
@Composable
fun BackTopBar(
    title: String,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    backgroundColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified
) {
    AppTopBar(
        title = title,
        modifier = modifier,
        navigationType = NavigationType.BACK,
        onNavigationClick = onBackClick,
        actions = actions,
        backgroundColor = backgroundColor,
        contentColor = contentColor
    )
}

/**
 * TopBar com menu (hambúrguer)
 */
@Composable
fun MenuTopBar(
    title: String,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
    backgroundColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified
) {
    AppTopBar(
        title = title,
        modifier = modifier,
        navigationType = NavigationType.MENU,
        onNavigationClick = onMenuClick,
        actions = actions,
        backgroundColor = backgroundColor,
        contentColor = contentColor
    )
}
