package br.com.codecacto.kmplib.ui.components

import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_close
import br.com.codecacto.kmplib.generated.resources.kmplib_search
import br.com.codecacto.kmplib.generated.resources.kmplib_search_no_results
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/**
 * Uma opção do [AppPickerField]. [value] é o que volta ao servidor; [label] é o que se lê.
 *
 * Os demais (2.407.0) são opcionais e só mudam o desenho do cartão: [supportingText] é a 2ª linha; à esquerda
 * entra UM destaque, nesta ordem de preferência: [swatch] (cor que é dado, ex. a ISO da ponta), [icon] ou
 * [badge] (sigla curta, ex. "MT"). O destaque não é lido pelo leitor de tela nem pelo Maestro: o texto do
 * cartão continua sendo o [label].
 */
data class PickerOption(
    val value: String,
    val label: String,
    val supportingText: String? = null,
    val badge: String? = null,
    val icon: ImageVector? = null,
    val swatch: Color? = null,
)

/**
 * Campo de escolha ÚNICA a partir de uma lista **longa** — estado, categoria, país.
 *
 * ## Por que ele existe (⟦gap fechado em 2.129.0⟧)
 *
 * A lib tinha três formas de escolher e nenhuma servia a uma lista de 27+ itens num formulário:
 * `FilterChipRow` é escolha única mas em `LazyRow`, que **rola de lado** e esconde o que não coube —
 * a pessoa escolhe entre as três opções que enxerga sem saber que havia outras; `AppMultiSelect` e
 * `MultiSelectList` são múltipla escolha. O resultado é que cada app resolvia com um campo de texto
 * de duas letras e uma validação própria — foi o que o NeuroCoreX teve de fazer com a UF.
 *
 * ## Sheet, não menu suspenso
 *
 * Num celular, menu suspenso cobre o campo que está sendo preenchido e some com um toque fora. O
 * sheet é rolável e o item escolhido vem marcado, que é como a pessoa confere sem fechar e reabrir.
 *
 * ## O desenho da folha é padrão da fábrica (2.407.0, fundador, 23/dez/2026)
 *
 * A folha abre ALTA mesmo com poucas opções, com título grande e botão de fechar; cada opção é um cartão com
 * borda e o círculo de escolha à direita (vazio ou marcado), para se ver que é tocável. Lista de texto solto
 * não volta. O campo tem cara de campo ativo, não de desabilitado.
 *
 * O campo em si é **somente leitura**: quem edita é o sheet. Deixar digitar aqui traria de volta o
 * problema que este componente resolve — valor livre que o servidor recusa.
 */
@Composable
fun AppPickerField(
    value: String,
    onValueChange: (String) -> Unit,
    options: List<PickerOption>,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    helperText: String? = null,
    errorMessage: String? = null,
    enabled: Boolean = true,
    /** Título do sheet. Em branco, repete o [label]. */
    sheetTitle: String? = null,
    /**
     * Campo de busca no topo do sheet, filtrando por [PickerOption.label] — **acento e caixa não
     * contam**, e o pedaço basta ("mar" acha "Marabá" e "Santa Maria").
     *
     * Ligue quando a lista puder passar de 5 opções (padrão da fábrica para listagem): rolar 850 municípios
     * atrás de um nome é conferência, não escolha.
     */
    searchable: Boolean = false,
    /** Placeholder do campo de busca. */
    searchPlaceholder: String = kmpStringResource(Res.string.kmplib_search),
    /** Frase da lista filtrada vazia; recebe o termo buscado (2.219.0 — antes, pt-BR fixo). */
    noResultsText: (query: String) -> String = rememberNoResultsText(),
    /**
     * "Nova máquina", "Novo cliente"… (2.407.0): botão destacado no topo da folha, fora da lista e da busca.
     * Aparece quando [onCreate] também vem; o toque fecha a folha e chama [onCreate].
     */
    createLabel: String? = null,
    onCreate: (() -> Unit)? = null,
) {
    var aberto by remember { mutableStateOf(false) }
    val selecionada = options.firstOrNull { it.value == value }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = listOfNotNull(label, selecionada?.label).joinToString(": ")
            },
    ) {
        AppTextField(
            value = selecionada?.label.orEmpty(),
            onValueChange = {},
            label = label,
            placeholder = placeholder,
            helperText = helperText,
            errorMessage = errorMessage,
            // Só de leitura e sem foco: não abre teclado nem aceita digitação livre, e continua com cara de
            // campo ATIVO (até a 2.406.0 era `enabled = false`, e todo seletor parecia desligado).
            enabled = enabled,
            readOnly = true,
            modifier = Modifier.focusProperties { canFocus = false },
            trailingIcon = PickerFieldArrow,
            trailingIconTint = pickerFieldArrowTint(enabled),
        )
        // ⚠️ **Overlay de toque para iOS** (2.164.0). No Compose Multiplatform iOS, o TextField
        // (mesmo com `enabled = false`) pode interceptar os toques e não deixar o `Box.clickable()`
        // pai receber o evento. Este Box transparente fica POR CIMA e captura o toque diretamente.
        Box(
            modifier = Modifier
                .matchParentSize()
                .clickable(enabled = enabled, role = Role.Button) { aberto = true },
        )
    }

    AppBottomSheet(isVisible = aberto, onDismiss = { aberto = false }, skipPartiallyExpanded = true) {
        PickerSheetContent(
            title = sheetTitle ?: label.orEmpty(),
            options = options,
            selectedValue = value,
            onSelect = { aberto = false; onValueChange(it) },
            onClose = { aberto = false },
            searchable = searchable,
            searchPlaceholder = searchPlaceholder,
            noResultsText = noResultsText,
            createLabel = createLabel,
            onCreate = onCreate?.let { criar -> { aberto = false; criar() } },
        )
    }
}

/**
 * O miolo da folha do [AppPickerField]: título, "Novo …", busca e os cartões. Stateless para fora; a busca mora
 * aqui e por isso recomeça a cada abertura (filtro antigo escondendo a lista faz a pessoa concluir que "a
 * cidade dela não está aí").
 */
@Composable
internal fun PickerSheetContent(
    title: String,
    options: List<PickerOption>,
    selectedValue: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
    searchable: Boolean,
    searchPlaceholder: String,
    noResultsText: (query: String) -> String,
    createLabel: String?,
    onCreate: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    var busca by remember { mutableStateOf("") }
    val visiveis = remember(options, busca, searchable) {
        if (!searchable || busca.isBlank()) {
            options
        } else {
            val alvo = busca.semAcento()
            options.filter { it.label.semAcento().contains(alvo) || it.badge?.semAcento() == alvo }
        }
    }
    // Abre com a escolhida à vista, e não no topo de 853 cidades.
    val lista = rememberLazyListState((options.indexOfFirst { it.value == selectedValue } - 1).coerceAtLeast(0))
    LaunchedEffect(busca) { if (busca.isNotBlank()) lista.scrollToItem(0) }

    // Altura FIXA, decidida pelo total de opções e não pelas filtradas: a folha não pula enquanto se digita.
    val fracao = if (searchable || options.size > POUCAS_OPCOES) FOLHA_ALTA else FOLHA_MEDIA
    Column(modifier.fillMaxWidth().fillMaxHeight(fracao).imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(onClick = onClose, modifier = Modifier.testTag("picker-fechar")) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = kmpStringResource(Res.string.kmplib_close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (searchable) {
            AppTextField(
                value = busca,
                onValueChange = { busca = it },
                placeholder = searchPlaceholder,
                leadingIcon = Icons.Default.Search,
                imeAction = ImeAction.Search,
                modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp).testTag("picker-busca"),
            )
        }
        if (createLabel != null && onCreate != null) {
            CartaoDeCriar(createLabel, onCreate, Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp))
        }
        if (visiveis.isEmpty() && busca.isNotBlank()) {
            // Lista vazia depois de filtrar diz o que houve. Sem isto, a leitura é "quebrou".
            Text(
                text = noResultsText(busca),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 32.dp),
            )
        }
        LazyColumn(
            state = lista,
            modifier = Modifier.weight(1f).selectableGroup(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(visiveis, key = { it.value }) { opcao ->
                CartaoDeOpcao(opcao, marcada = opcao.value == selectedValue, onClick = { onSelect(opcao.value) })
            }
        }
    }
}

private const val POUCAS_OPCOES = 6
private const val FOLHA_ALTA = 0.92f
private const val FOLHA_MEDIA = 0.7f
private val FORMA_DO_CARTAO = RoundedCornerShape(16.dp)

@Composable
private fun CartaoDeOpcao(opcao: PickerOption, marcada: Boolean, onClick: () -> Unit) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = FORMA_DO_CARTAO,
        color = if (marcada) cores.primary.copy(alpha = 0.10f).compositeOver(cores.surface) else cores.surface,
        contentColor = cores.onSurface,
        border = BorderStroke(if (marcada) 2.dp else 1.dp, if (marcada) cores.primary else cores.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clip(FORMA_DO_CARTAO)
            .selectable(selected = marcada, role = Role.RadioButton, onClick = onClick)
            .testTag("picker-opcao-${opcao.value}"),
    ) {
        Row(
            Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            DestaqueDaOpcao(opcao)
            Column(Modifier.weight(1f)) {
                Text(
                    opcao.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (marcada) FontWeight.Bold else FontWeight.Medium,
                )
                opcao.supportingText?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = cores.onSurfaceVariant)
                }
            }
            Icon(
                imageVector = if (marcada) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                contentDescription = null,
                tint = if (marcada) cores.primary else cores.outline,
                modifier = Modifier.size(26.dp),
            )
        }
    }
}

@Composable
private fun DestaqueDaOpcao(opcao: PickerOption) {
    val cores = MaterialTheme.colorScheme
    val forma = RoundedCornerShape(12.dp)
    val fundo = opcao.swatch ?: cores.primary.copy(alpha = 0.12f)
    if (opcao.swatch == null && opcao.icon == null && opcao.badge == null) return
    Box(
        Modifier
            .size(40.dp)
            .background(fundo, forma)
            // Branco e amarelo somem no cartão sem a borda.
            .then(if (opcao.swatch != null) Modifier.border(1.dp, cores.outline, forma) else Modifier)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        when {
            opcao.swatch != null -> Unit
            opcao.icon != null -> Icon(opcao.icon, contentDescription = null, tint = cores.primary, modifier = Modifier.size(24.dp))
            else -> Text(
                opcao.badge.orEmpty(), color = cores.primary, maxLines = 1,
                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** "Novo …": preenchido na cor da marca, para não se confundir com uma opção da lista. */
@Composable
private fun CartaoDeCriar(texto: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        shape = FORMA_DO_CARTAO,
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = modifier.fillMaxWidth().testTag("picker-criar"),
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(8.dp))
            Text(texto, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Minúsculas e sem acento — a forma em que duas grafias da mesma palavra se encontram.
 *
 * "Sao" precisa achar "São" e "TAUBATE" precisa achar "Taubaté": quem digita num teclado de celular
 * não põe acento, e uma busca que exige o til é uma busca que não acha nada.
 */
private fun String.semAcento(): String {
    val comAcento = "áàâãäéèêëíìîïóòôõöúùûüçñÁÀÂÃÄÉÈÊËÍÌÎÏÓÒÔÕÖÚÙÛÜÇÑ"
    val sem = "aaaaaeeeeiiiiooooouuuucnAAAAAEEEEIIIIOOOOOUUUUCN"
    return buildString(length) {
        for (c in this@semAcento) {
            val i = comAcento.indexOf(c)
            append(if (i >= 0) sem[i] else c)
        }
    }.lowercase()
}

/** "Nada encontrado para “…”." no idioma do aparelho, para o [AppPickerField]. */
@Composable
private fun rememberNoResultsText(): (String) -> String {
    // Lido sem argumento (modelo cru, com `%1$s`) e preenchido no lambda: o termo muda a cada tecla.
    val modelo = kmpStringResource(Res.string.kmplib_search_no_results)
    return { termo -> modelo.replace("%1\$s", termo) }
}

/** A seta de todo campo de escolha da lib: `AppPickerField`, `AppDropdownField` e `AppMultiDropdownField`. */
internal val PickerFieldArrow: ImageVector get() = Icons.Default.KeyboardArrowDown

@Composable
internal fun pickerFieldArrowTint(enabled: Boolean): Color =
    if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
