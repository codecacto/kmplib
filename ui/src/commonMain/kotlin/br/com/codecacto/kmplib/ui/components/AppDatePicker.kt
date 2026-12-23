package br.com.codecacto.kmplib.ui.components

import br.com.codecacto.kmplib.platform.automation.exposeTestTagsAsResourceId
import br.com.codecacto.kmplib.platform.automation.DialogTestTags
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.CalendarLocale
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import br.com.codecacto.kmplib.core.locale.RegionalFormat
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_cancel
import br.com.codecacto.kmplib.generated.resources.kmplib_date_clear
import br.com.codecacto.kmplib.generated.resources.kmplib_ok
import br.com.codecacto.kmplib.ui.locale.rememberDatePlaceholder
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime
import br.com.codecacto.kmplib.ui.locale.kmpStringResource

/**
 * Campo de data com seletor em modal ([DatePickerDialog] do Material3).
 *
 * **Tocar em QUALQUER PONTO do campo abre o calendário** — padrão do ecossistema: campo de data
 * nunca é digitado, é escolhido. Isso exige interceptar o toque pelo [MutableInteractionSource]:
 * um `Modifier.clickable` no `OutlinedTextField` habilitado **não funciona**, porque o próprio campo
 * de texto consome o gesto (era o bug até 2.79.0 — só o ícone parecia clicável, e nem ele era).
 *
 * O valor é exibido em **dd/MM/yyyy** (padrão BR da UI); o ISO fica na fronteira da API. Use
 * [formatDate] para mudar a apresentação sem tocar no valor de domínio.
 *
 * @param selectedDate Data atualmente selecionada, ou null
 * @param onDateSelected Callback com a nova data escolhida
 * @param label Rótulo do campo
 * @param modifier Modificador do campo
 * @param isEnabled Se o campo está habilitado
 * @param placeholder Texto exibido quando não há data escolhida
 * @param formatDate Como a data aparece no campo. Default dd/MM/yyyy
 * @param confirmText Texto do botão de confirmação
 * @param dismissText Texto do botão de cancelamento
 * @param errorMessage Mensagem de erro (null = sem erro). Ver a nota abaixo.
 *
 * ## Erro de campo fica NO campo (2.181.0)
 *
 * A regra é da casa (constituição, 19/ago/2026) e o [AppTextField], o `AppTextArea`, o `NumberField`
 * e o [AppPickerField] já a cumpriam — **só o campo de data ficava de fora**, e "a data de fim não
 * pode ser antes da de início" é erro de campo como qualquer outro. Sem o parâmetro, cada app
 * escrevia um `Text` vermelho solto embaixo do campo: sem borda, sem a frase ligada ao campo para o
 * leitor de tela, e sem o foco chegar nela depois de um envio recusado.
 *
 * Passando [errorMessage] o campo se comporta como os irmãos: **borda e rótulo em
 * `colorScheme.error`** (via `isError` do Material), **a frase embaixo** (o mesmo `supportingText`
 * dos demais) e **`error()` na semântica** do campo — é isso que faz o leitor de tela anunciar
 * "entrada inválida" com a frase, e o `focusFirstInvalidField` da tela ter onde parar.
 *
 * ### Idioma e região (2.219.0)
 * Sem `placeholder`/`formatDate`, a data sai no formato da REGIÃO do aparelho (`27/09/2026` no BR,
 * `09/27/2026` nos EUA — `RegionalFormat.formatDate`), o placeholder mostra esse mesmo formato com a
 * letra de "ano" do idioma (`dd/mm/aaaa`, `mm/dd/yyyy`) e os botões vêm no idioma do aparelho. Num
 * aparelho brasileiro nada muda. Quem precisa do `dd/MM/yyyy` fixo passa `formatDate = ::formatDateBr`.
 *
 * ### Limites e "limpar" (2.268.0)
 * [minDate]/[maxDate] (inclusivos) desligam no calendário os dias fora da faixa — o `SelectableDates`
 * oficial do Material, em vez de deixar escolher e acusar depois ("data da última menstruação" não
 * pode ser amanhã). Com [onClear], aparece o "x" de limpar enquanto há data escolhida (campo
 * OPCIONAL: sem ele, uma data escolhida por engano não tinha como sair).
 *
 * ### Dado sensível: `ephemeral = true` (2.271.0)
 * Repassado ao [AppDatePickerDialog] — a data marcada no calendário aberto não vai para o estado
 * salvo da Activity. Ver lá quando usar e o que se perde.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDatePicker(
    selectedDate: LocalDate?,
    onDateSelected: (LocalDate) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    isEnabled: Boolean = true,
    placeholder: String = rememberDatePlaceholder(),
    formatDate: (LocalDate) -> String = { RegionalFormat.formatDate(it) },
    confirmText: String = kmpStringResource(Res.string.kmplib_ok),
    dismissText: String = kmpStringResource(Res.string.kmplib_cancel),
    errorMessage: String? = null,
    minDate: LocalDate? = null,
    maxDate: LocalDate? = null,
    onClear: (() -> Unit)? = null,
    clearText: String = kmpStringResource(Res.string.kmplib_date_clear),
    ephemeral: Boolean = false,
) {
    var showDialog by remember { mutableStateOf(false) }
    val clearable = onClear != null && selectedDate != null

    // Interceptar o toque pelo interactionSource é o caminho oficial para um campo "readOnly que
    // abre um seletor": o OutlinedTextField consome o gesto, então um clickable por fora nunca dispara.
    val interactionSource = remember { MutableInteractionSource() }
    LaunchedEffect(interactionSource, isEnabled) {
        interactionSource.interactions.collect { interaction ->
            if (isEnabled && interaction is PressInteraction.Release) showDialog = true
        }
    }

    // ⚠️ **Box + overlay para iOS** (2.164.0). No Compose Multiplatform iOS, o TextField com
    // `readOnly = true` não produz `PressInteraction` (Issue #4087 no GitHub), então o
    // `interactionSource` acima não dispara. O overlay transparente captura o toque diretamente.
    // No Android funciona das duas formas (interactionSource E overlay), então não há conflito.
    Box(
        modifier = modifier.then(
            // A frase específica vai na semântica do campo. O Material já marca o campo como
            // inválido (mensagem genérica) quando `isError` é true; o que ele não tem como saber é
            // O QUE está errado — e é isso que o leitor de tela precisa dizer.
            if (errorMessage != null) Modifier.semantics { error(errorMessage) } else Modifier,
        ),
    ) {
        OutlinedTextField(
            value = selectedDate?.let(formatDate) ?: "",
            onValueChange = {},
            readOnly = true,
            enabled = isEnabled,
            singleLine = true,
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            isError = errorMessage != null,
            supportingText = errorMessage?.let { { Text(it) } },
            interactionSource = interactionSource,
            trailingIcon = {
                Row {
                    if (clearable) {
                        IconButton(
                            onClick = { onClear() },
                            enabled = isEnabled,
                            modifier = Modifier.testTag(DatePickerTestTags.CLEAR),
                        ) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = clearText)
                        }
                    }
                    IconButton(onClick = { showDialog = true }, enabled = isEnabled) {
                        Icon(imageVector = Icons.Default.DateRange, contentDescription = label)
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        // Overlay de toque para iOS — mesmo padrão do AppDropdownField. Não cobre os ícones do fim:
        // o "x" de limpar precisa do próprio toque (o do calendário abre o seletor de qualquer jeito).
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(end = if (clearable) 96.dp else 48.dp)
                .clickable(enabled = isEnabled) { showDialog = true },
        )
    }

    if (showDialog) {
        AppDatePickerDialog(
            selectedDate = selectedDate,
            onDateSelected = onDateSelected,
            onDismiss = { showDialog = false },
            confirmText = confirmText,
            dismissText = dismissText,
            minDate = minDate,
            maxDate = maxDate,
            ephemeral = ephemeral,
        )
    }
}

/** Ids do [AppDatePicker] para o Maestro. */
object DatePickerTestTags {
    /** O "x" que limpa a data (com `onClear`). */
    const val CLEAR: String = "data-btn-limpar"
}

/**
 * Os dias escolhíveis entre [minDate] e [maxDate] (inclusivos; qualquer um pode faltar) — o
 * `SelectableDates` do Material, na mesma conversão UTC do resto do seletor.
 */
@OptIn(ExperimentalMaterial3Api::class)
internal class DateRangeSelectableDates(private val minDate: LocalDate?, private val maxDate: LocalDate?) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean {
        val date = millisDoCalendarioParaData(utcTimeMillis)
        return (minDate == null || date >= minDate) && (maxDate == null || date <= maxDate)
    }

    override fun isSelectableYear(year: Int): Boolean =
        (minDate == null || year >= minDate.year) && (maxDate == null || year <= maxDate.year)
}

/**
 * **Só o modal** do seletor de data — o calendário do Material, sem campo nenhum em volta.
 *
 * Existe porque o [AppDatePicker] traz um `OutlinedTextField` embutido, e **projeto com protótipo
 * tem campo próprio**: no Cidade Conectada o formulário inteiro usa a caixa lisa de 50dp do
 * `CityDesign`, e o campo de data do Material nascia mais alto que o campo ao lado — o desenho
 * aprovado tem os dois do mesmo tamanho. Antes disto, a única saída era o projeto montar o
 * `DatePickerDialog` na mão, e com ele **a conversão de fuso**, que é onde mora a armadilha:
 * o `DatePickerState` trabalha em UTC, e converter no fuso do aparelho abre o calendário no dia
 * ANTERIOR ao escolhido para quem está a oeste de Greenwich (ver [dataParaMillisDoCalendario]).
 *
 * Quem quer o campo pronto continua usando o [AppDatePicker]; quem tem desenho próprio chama isto.
 *
 * @param selectedDate a data que o calendário abre marcada, ou `null` para nenhuma.
 * @param onDateSelected a data escolhida, ao confirmar. Cancelar não dispara.
 * @param onDismiss fechar sem escolher — e também o que roda depois de confirmar.
 * @param minDate/[maxDate] dias fora da faixa (inclusiva) ficam desligados no calendário (2.268.0).
 * @param ephemeral `true` = o estado do calendário **não é salvável** (2.271.0) — ver abaixo.
 *
 * ## Dado sensível: `ephemeral = true` (2.271.0)
 * Por padrão o calendário usa o `rememberDatePickerState` do Material, que é `rememberSaveable`: a
 * data marcada (ainda não confirmada) entra no `Bundle` do estado salvo da Activity (Android) e no
 * estado restaurado da cena (iOS) — e sobrevive a rotação e à morte do processo. Para data que é
 * **dado de saúde** ou outro dado pessoal sensível (data da última menstruação, de um diagnóstico,
 * de uma cirurgia na anamnese), esse caminho grava o dado fora do controle do app.
 *
 * Com `ephemeral = true` o estado é `remember { DatePickerState(…) }`: só memória, nada vai ao
 * estado salvo. O resto é idêntico — [minDate]/[maxDate], fuso UTC, botões, ids.
 *
 * **A contrapartida:** se o sistema matar o processo com o calendário aberto, ao voltar a marcação
 * em andamento se perde (o calendário reabre na data já confirmada, ou vazio). Rotação continua
 * preservando só se a Activity não for recriada. Mudar [minDate]/[maxDate] com o calendário aberto
 * recomeça a marcação. Não alterne o valor de `ephemeral` com o diálogo aberto.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppDatePickerDialog(
    selectedDate: LocalDate?,
    onDateSelected: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    confirmText: String = kmpStringResource(Res.string.kmplib_ok),
    dismissText: String = kmpStringResource(Res.string.kmplib_cancel),
    minDate: LocalDate? = null,
    maxDate: LocalDate? = null,
    ephemeral: Boolean = false,
) {
    if (closedByAccountChange(onDismiss)) return
    val initialMillis = selectedDate?.let(::dataParaMillisDoCalendario)
    val selectableDates = remember(minDate, maxDate) {
        if (minDate == null && maxDate == null) DatePickerDefaults.AllDates else DateRangeSelectableDates(minDate, maxDate)
    }
    val datePickerState = if (ephemeral) {
        // Estado só em memória (sem Saver): a data marcada não vai ao estado salvo (dado sensível).
        val locale = currentCalendarLocale()
        remember(locale, selectableDates) { ephemeralDatePickerState(locale, selectedDate, selectableDates) }
    } else {
        rememberDatePickerState(
            initialSelectedDateMillis = initialMillis,
            selectableDates = selectableDates,
        )
    }

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                onClick = {
                    datePickerState.selectedDateMillis?.let { millis ->
                        onDateSelected(millisDoCalendarioParaData(millis))
                    }
                    onDismiss()
                },
                modifier = Modifier.testTag(DialogTestTags.BTN_CONFIRMAR),
            ) {
                Text(confirmText)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.testTag(DialogTestTags.BTN_CANCELAR)) {
                Text(dismissText)
            }
        },
        // Outra janela: religa o `testTagsAsResourceId` da raiz (ver `DialogTestTags`).
        modifier = Modifier.exposeTestTagsAsResourceId().testTag(DialogTestTags.CONTAINER),
    ) {
        DatePicker(state = datePickerState)
    }
}

/**
 * O `DatePickerState` do caminho efêmero do [AppDatePickerDialog] (2.271.0): o construtor público do
 * Material, sem `Saver` — nada dele vai ao estado salvo. A data inicial passa pela mesma conversão
 * UTC do caminho salvável ([dataParaMillisDoCalendario]).
 */
@OptIn(ExperimentalMaterial3Api::class)
internal fun ephemeralDatePickerState(
    locale: CalendarLocale,
    selectedDate: LocalDate?,
    selectableDates: SelectableDates,
): DatePickerState = DatePickerState(
    locale = locale,
    initialSelectedDateMillis = selectedDate?.let(::dataParaMillisDoCalendario),
    selectableDates = selectableDates,
)

/** `LocalDate` → `dd/MM/yyyy` (padrão BR da UI; o ISO fica na fronteira da API). */
fun formatDateBr(date: LocalDate): String {
    val d = date.dayOfMonth.toString().padStart(2, '0')
    val m = date.monthNumber.toString().padStart(2, '0')
    return "$d/$m/${date.year}"
}

/**
 * `LocalDate` → o epoch millis que o [DatePicker] do Material entende.
 *
 * **É UTC de propósito, nos dois sentidos.** O `DatePickerState` trabalha em UTC: convertendo no
 * fuso do aparelho, quem está a oeste de Greenwich abre o calendário no dia ANTERIOR ao escolhido —
 * o clássico "salvei dia 5 e o app mostra 4". A data aqui é uma data de calendário (sem hora), e
 * ida e volta por este par é idempotente.
 */
fun dataParaMillisDoCalendario(date: LocalDate): Long =
    date.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()

/** O caminho de volta de [dataParaMillisDoCalendario]: o millis do seletor vira a data escolhida. */
fun millisDoCalendarioParaData(millis: Long): LocalDate =
    Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.UTC).date
