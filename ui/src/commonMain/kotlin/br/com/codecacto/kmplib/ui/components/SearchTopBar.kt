package br.com.codecacto.kmplib.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import br.com.codecacto.kmplib.ui.theme.LocalAppTopBarColors
import br.com.codecacto.kmplib.ui.theme.TopBarSystemBars
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_back
import br.com.codecacto.kmplib.generated.resources.kmplib_filters
import br.com.codecacto.kmplib.generated.resources.kmplib_menu
import br.com.codecacto.kmplib.generated.resources.kmplib_search
import br.com.codecacto.kmplib.generated.resources.kmplib_search_clear
import br.com.codecacto.kmplib.generated.resources.kmplib_search_close
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import androidx.compose.ui.platform.testTag
import br.com.codecacto.kmplib.platform.automation.TopBarTestTags

/**
 * Textos do [SearchTopBar]. Sem `texts`, o componente usa [rememberSearchTopBarTexts] (idioma do
 * aparelho: pt-BR, en, es, pt-PT); os defaults literais são pt-BR, para uso fora da composição.
 */
data class SearchTopBarTexts(
    val searchPlaceholder: String = "Buscar",
    val openSearchDescription: String = "Buscar",
    val closeSearchDescription: String = "Fechar busca",
    val clearQueryDescription: String = "Limpar busca",
    val filterDescription: String = "Filtros",
    /** Leitor de tela do ícone de voltar ([NavigationType.BACK]) — 2.219.0; era "Voltar" fixo. */
    val backDescription: String = "Voltar",
    /** Leitor de tela do ícone de menu ([NavigationType.MENU]) — 2.219.0; era "Menu" fixo. */
    val menuDescription: String = "Menu",
)

/** [SearchTopBarTexts] no idioma do aparelho (2.219.0). */
@Composable
fun rememberSearchTopBarTexts(): SearchTopBarTexts = SearchTopBarTexts(
    searchPlaceholder = kmpStringResource(Res.string.kmplib_search),
    openSearchDescription = kmpStringResource(Res.string.kmplib_search),
    closeSearchDescription = kmpStringResource(Res.string.kmplib_search_close),
    clearQueryDescription = kmpStringResource(Res.string.kmplib_search_clear),
    filterDescription = kmpStringResource(Res.string.kmplib_filters),
    backDescription = kmpStringResource(Res.string.kmplib_back),
    menuDescription = kmpStringResource(Res.string.kmplib_menu),
)

/**
 * Estado hoisted do [SearchTopBar]: se a busca está aberta e o texto digitado.
 *
 * Fica no `remember` da tela (não no ViewModel) — é estado de **UI**; o `query` é propagado para o
 * ViewModel via `onQueryChange`.
 */
@Stable
class SearchTopBarState(initialQuery: String = "", initialActive: Boolean = false) {
    /** `true` quando o campo de busca substituiu o título na barra. */
    var active: Boolean by mutableStateOf(initialActive)
        private set

    /** Texto corrente da busca. */
    var query: String by mutableStateOf(initialQuery)
        private set

    /** Abre a busca (revela o campo). Idempotente. */
    fun open() {
        active = true
    }

    /** Fecha a busca e **limpa** a consulta (o app deve reagir ao `query` vazio recarregando a lista). */
    fun close() {
        active = false
        query = ""
    }

    /** Alterna aberto/fechado. Fechar limpa a consulta. */
    fun toggle() {
        if (active) close() else open()
    }

    /** Atualiza o texto (chamado pelo campo). */
    fun onQueryChange(value: String) {
        query = value
    }

    /** Limpa só o texto, mantendo a busca aberta (o "x" dentro do campo). */
    fun clearQuery() {
        query = ""
    }
}

/** Lembra um [SearchTopBarState] ao longo das recomposições. */
@Composable
fun rememberSearchTopBarState(
    initialQuery: String = "",
    initialActive: Boolean = false,
): SearchTopBarState = remember { SearchTopBarState(initialQuery, initialActive) }

/**
 * Especificação do **ícone de filtros** da top bar (funil + badge quando há filtro ativo).
 *
 * @param activeCount quantos filtros estão ativos (`0` = sem badge).
 * @param onClick abre a folha/diálogo de filtros (hospedado pela tela).
 */
data class FilterAction(
    val activeCount: Int,
    val onClick: () -> Unit,
    val icon: ImageVector = Icons.Default.FilterList,
)

/**
 * Rótulo do badge de filtros ativos. `<= 0` ⇒ `null` (sem badge); `> 9` ⇒ `"9+"` (não estoura o
 * círculo). Função pura, testável.
 */
fun filterBadgeLabel(activeCount: Int): String? = when {
    activeCount <= 0 -> null
    activeCount > 9 -> "9+"
    else -> activeCount.toString()
}

/**
 * **Busca no top bar** — padrão inegociável do ecossistema (memória `search-topbar-android`): no
 * mobile a busca é um **ícone de lupa na barra superior** que revela o campo em cima do título;
 * **nunca** um `TextField` inline logo abaixo da barra (rouba altura útil e some ao rolar).
 *
 * Complementa o padrão irmão (memória `filters-topbar-icon`): filtros que ocupam espaço viram um
 * **ícone de funil** na mesma barra, com **badge** quando há filtro ativo — ver [FilterAction] e
 * [FilterIconButton].
 *
 * Promovido porque quase todo app da onda improvisava um `AppTextField` solto abaixo da barra
 * (MinhaAgenda, Exiba, NúmerosDaSorte, MinhaDespensa).
 *
 * Comportamento: fechado mostra `title` + lupa (+ funil + `actions`); aberto substitui o título pelo
 * campo, foca automaticamente, oferece "x" para limpar e voltar/fechar para sair (limpando a busca).
 *
 * ```kotlin
 * val search = rememberSearchTopBarState()
 * Scaffold(topBar = {
 *     SearchTopBar(
 *         title = "Clientes",
 *         state = search,
 *         onQueryChange = { vm.dispatch(Action.Search(it)) },
 *         navigationType = NavigationType.MENU,
 *         onNavigationClick = { drawer.open() },
 *         filter = FilterAction(activeCount = state.filtrosAtivos) { vm.dispatch(Action.OpenFilters) },
 *     )
 * }) { ... }
 * ```
 *
 * **Automação de UI (2.351.0):** a lupa, o campo, o "x" e a seta de fechar têm ids fixos
 * ([TopBarTestTags.BUSCAR], [TopBarTestTags.BUSCA_CAMPO], [TopBarTestTags.BUSCA_LIMPAR],
 * [TopBarTestTags.BUSCA_FECHAR]) — o flow Maestro faz `tapOn: { id: "topbar-buscar" }` e
 * `tapOn: { id: "topbar-busca-campo" }` + `inputText`, sem depender do texto do idioma.
 *
 * @param onQueryChange espelha o texto para o ViewModel (aplique debounce lá, não aqui).
 * @param onSearchClosed opcional; disparado ao fechar (o `onQueryChange("")` já é emitido).
 * @param onSearch (2.388.0) o "buscar"/Enter do teclado, com o texto do campo. Padrão da fábrica (30/nov e
 *   01/dez/2026): a tela abre o PRIMEIRO resultado do termo atual, que ela mostra destacado — e não faz nada
 *   enquanto a lista ainda é do termo anterior. Default = nada (comportamento de antes).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchTopBar(
    title: String,
    state: SearchTopBarState,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    navigationType: NavigationType = NavigationType.NONE,
    onNavigationClick: () -> Unit = {},
    filter: FilterAction? = null,
    actions: @Composable RowScope.() -> Unit = {},
    texts: SearchTopBarTexts = rememberSearchTopBarTexts(),
    backgroundColor: Color = Color.Unspecified,
    contentColor: Color = Color.Unspecified,
    onSearchClosed: () -> Unit = {},
    onSearch: (String) -> Unit = {},
) {
    val focusRequester = remember { FocusRequester() }

    LaunchedEffect(state.active) {
        if (state.active) runCatching { focusRequester.requestFocus() }
    }

    // Cor própria da chamada vence; sem ela, a do tema; sem nenhuma, a superfície de sempre.
    val themed = LocalAppTopBarColors.current.takeIf { backgroundColor == Color.Unspecified }
    TopBarSystemBars(themed)
    val container = themed?.container ?: backgroundColor.takeOrElse { MaterialTheme.colorScheme.surface }
    val titleColor = contentColor.takeOrElse { themed?.title ?: MaterialTheme.colorScheme.onSurface }
    val iconColor = contentColor.takeOrElse { themed?.icons ?: MaterialTheme.colorScheme.onSurface }

    TopAppBar(
        modifier = modifier,
        title = {
            if (state.active) {
                TextField(
                    value = state.query,
                    onValueChange = {
                        state.onQueryChange(it)
                        onQueryChange(it)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .testTag(TopBarTestTags.BUSCA_CAMPO),
                    singleLine = true,
                    placeholder = { Text(texts.searchPlaceholder) },
                    trailingIcon = {
                        if (state.query.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    state.clearQuery()
                                    onQueryChange("")
                                },
                                modifier = Modifier.testTag(TopBarTestTags.BUSCA_LIMPAR),
                            ) {
                                Icon(Icons.Default.Clear, contentDescription = texts.clearQueryDescription)
                            }
                        }
                    },
                    // Busca: sem autocorreção — trocar "Hygor" por "Higor" no meio da digitação some com o resultado.
                    keyboardOptions = appKeyboardOptions(imeAction = ImeAction.Search, autoCorrect = false),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(state.query) }),
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        disabledContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                    ).let { base ->
                        // Sobre o topo colorido, o texto do campo segue a barra (`onSurface` sumiria no fundo).
                        if (themed == null) base else base.copy(
                            focusedTextColor = titleColor,
                            unfocusedTextColor = titleColor,
                            cursorColor = titleColor,
                            focusedPlaceholderColor = titleColor.copy(alpha = 0.75f),
                            unfocusedPlaceholderColor = titleColor.copy(alpha = 0.75f),
                            focusedTrailingIconColor = iconColor,
                            unfocusedTrailingIconColor = iconColor,
                        )
                    },
                )
            } else {
                Text(
                    text = title,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        navigationIcon = {
            when {
                state.active -> IconButton(
                    onClick = {
                        state.close()
                        onQueryChange("")
                        onSearchClosed()
                    },
                    modifier = Modifier.testTag(TopBarTestTags.BUSCA_FECHAR),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = texts.closeSearchDescription,
                    )
                }

                navigationType == NavigationType.BACK -> IconButton(
                    onClick = onNavigationClick,
                    modifier = Modifier.testTag(TopBarTestTags.VOLTAR),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = texts.backDescription)
                }

                navigationType == NavigationType.MENU -> IconButton(
                    onClick = onNavigationClick,
                    modifier = Modifier.testTag(TopBarTestTags.MENU),
                ) {
                    Icon(Icons.Default.Menu, contentDescription = texts.menuDescription)
                }

                else -> Unit
            }
        },
        actions = {
            if (!state.active) {
                IconButton(
                    onClick = { state.open() },
                    modifier = Modifier.testTag(TopBarTestTags.BUSCAR),
                ) {
                    Icon(Icons.Default.Search, contentDescription = texts.openSearchDescription)
                }
                filter?.let { FilterIconButton(it, texts.filterDescription) }
                actions()
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = container,
            titleContentColor = titleColor,
            navigationIconContentColor = iconColor,
            actionIconContentColor = iconColor,
        ),
    )
}

/**
 * **Ícone de funil** para filtros na top bar, com badge de contagem quando há filtro ativo (memória
 * `filters-topbar-icon`). Use solto (em qualquer `AppTopBar`) ou via [SearchTopBar]`(filter = ...)`.
 *
 * Cores por token do tema; badge usa `error` (o mesmo sinal de "atenção" do resto da lib).
 */
@Composable
fun FilterIconButton(
    filter: FilterAction,
    contentDescription: String = kmpStringResource(Res.string.kmplib_filters),
    modifier: Modifier = Modifier,
) {
    val badge = filterBadgeLabel(filter.activeCount)
    Box(modifier = modifier) {
        IconButton(onClick = filter.onClick) {
            Icon(filter.icon, contentDescription = contentDescription)
        }
        if (badge != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-4).dp, y = 4.dp),
            ) {
                Text(
                    text = badge,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
        }
    }
}
