package br.com.codecacto.kmplib.account

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import br.com.codecacto.kmplib.core.locale.DateSkeletons
import br.com.codecacto.kmplib.core.locale.RegionalFormat
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_cancel
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_all_description
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_all_title
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_choose
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_confirm
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_done
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_failed
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_field_error
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_field_label
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_kept
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_kept_default
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_movement_description
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_movement_title
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_title
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_trash_done_at
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_trash_done_by
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_trash_empty
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_trash_expired
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_trash_load_failed
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_trash_restored
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_trash_title
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_trash_undo
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_trash_until
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_undo_failed
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_undo_message
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_undo_title
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_undone
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_word_instruction
import br.com.codecacto.kmplib.generated.resources.kmplib_data_reset_word_message
import br.com.codecacto.kmplib.ui.components.AppDialog
import br.com.codecacto.kmplib.ui.components.AppOutlinedButton
import br.com.codecacto.kmplib.ui.components.AppTopBar
import br.com.codecacto.kmplib.ui.components.EmptyState
import br.com.codecacto.kmplib.ui.components.ErrorState
import br.com.codecacto.kmplib.ui.components.NavigationType
import br.com.codecacto.kmplib.ui.components.RefreshableBox
import br.com.codecacto.kmplib.ui.locale.kmpStringResource
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** Ids estáveis do "Começar do zero" (Maestro). Botões e campo do diálogo: os `dialogo-*`. */
object DataResetTestTags {
    /** Cartão da opção: `zerar-opcao-movimento` / `zerar-opcao-tudo`. */
    fun option(scope: DataResetScope): String = "zerar-opcao-${scope.wire.lowercase()}"
    const val FICAM: String = "zerar-ficam"
    const val LIXEIRA: String = "zerar-lixeira"
    const val LIXEIRA_VAZIA: String = "zerar-lixeira-vazia"

    /** Item da lixeira: `zerar-lixeira-item-<id>`. */
    fun item(id: String): String = "zerar-lixeira-item-$id"

    /** "Desfazer" do item: `zerar-lixeira-btn-desfazer-<id>`. */
    fun undo(id: String): String = "zerar-lixeira-btn-desfazer-$id"
}

/** Textos do "Começar do zero" e da lixeira. Default: [rememberDataResetTexts] (4 idiomas). */
data class DataResetTexts(
    val title: String,
    val choose: String,
    val kept: (String) -> String,
    val keptDefault: String,
    val movementTitle: String,
    val movementDescription: String,
    val allTitle: String,
    val allDescription: String,
    val wordMessage: String,
    val fieldLabel: String,
    val fieldError: String,
    val confirm: String,
    val cancel: String,
    val failed: String,
    val done: (String) -> String,
    val trashTitle: String,
    val trashEmpty: String,
    val trashLoadFailed: String,
    val trashDoneBy: (String, String) -> String,
    val trashDoneAt: (String) -> String,
    val trashUntil: (String) -> String,
    val trashRestored: (String) -> String,
    val trashExpired: String,
    val undo: String,
    val undoTitle: String,
    val undoMessage: (String) -> String,
    val undoFailed: String,
    val undone: String,
) {
    /** O título padrão de um escopo (quando o projeto não passou o dele). */
    fun defaultTitle(scope: DataResetScope?): String? = when (scope) {
        DataResetScope.MOVEMENT -> movementTitle
        DataResetScope.ALL -> allTitle
        null -> null
    }

    /** "Dados apagados. Dá para desfazer até DD/MM." — para o aviso do app depois do zerar. */
    fun doneMessage(result: DataResetResult): String = done(formatResetDay(result.restorableUntil))
}

/** [DataResetTexts] no idioma da tela. */
@Composable
fun rememberDataResetTexts(
    confirmationWord: String = DATA_RESET_CONFIRMATION_WORD,
    restoreDays: Int = DATA_RESET_RESTORE_DAYS,
): DataResetTexts {
    val kept = kmpStringResource(Res.string.kmplib_data_reset_kept)
    val done = kmpStringResource(Res.string.kmplib_data_reset_done)
    val doneBy = kmpStringResource(Res.string.kmplib_data_reset_trash_done_by)
    val doneAt = kmpStringResource(Res.string.kmplib_data_reset_trash_done_at)
    val until = kmpStringResource(Res.string.kmplib_data_reset_trash_until)
    val restored = kmpStringResource(Res.string.kmplib_data_reset_trash_restored)
    val undoMessage = kmpStringResource(Res.string.kmplib_data_reset_undo_message)
    val corpo = kmpStringResource(Res.string.kmplib_data_reset_word_message, restoreDays)
    val instrucao = kmpStringResource(Res.string.kmplib_data_reset_word_instruction, confirmationWord)
    return DataResetTexts(
        title = kmpStringResource(Res.string.kmplib_data_reset_title),
        choose = kmpStringResource(Res.string.kmplib_data_reset_choose),
        kept = { fillTemplate(kept, it) },
        keptDefault = kmpStringResource(Res.string.kmplib_data_reset_kept_default),
        movementTitle = kmpStringResource(Res.string.kmplib_data_reset_movement_title),
        movementDescription = kmpStringResource(Res.string.kmplib_data_reset_movement_description),
        allTitle = kmpStringResource(Res.string.kmplib_data_reset_all_title),
        allDescription = kmpStringResource(Res.string.kmplib_data_reset_all_description),
        wordMessage = "$corpo\n\n$instrucao",
        fieldLabel = kmpStringResource(Res.string.kmplib_data_reset_field_label, confirmationWord),
        fieldError = kmpStringResource(Res.string.kmplib_data_reset_field_error, confirmationWord),
        confirm = kmpStringResource(Res.string.kmplib_data_reset_confirm),
        cancel = kmpStringResource(Res.string.kmplib_cancel),
        failed = kmpStringResource(Res.string.kmplib_data_reset_failed),
        done = { fillTemplate(done, it) },
        trashTitle = kmpStringResource(Res.string.kmplib_data_reset_trash_title),
        trashEmpty = kmpStringResource(Res.string.kmplib_data_reset_trash_empty),
        trashLoadFailed = kmpStringResource(Res.string.kmplib_data_reset_trash_load_failed),
        trashDoneBy = { quando, quem -> fillTemplate2(doneBy, quando, quem) },
        trashDoneAt = { fillTemplate(doneAt, it) },
        trashUntil = { fillTemplate(until, it) },
        trashRestored = { fillTemplate(restored, it) },
        trashExpired = kmpStringResource(Res.string.kmplib_data_reset_trash_expired),
        undo = kmpStringResource(Res.string.kmplib_data_reset_trash_undo),
        undoTitle = kmpStringResource(Res.string.kmplib_data_reset_undo_title),
        undoMessage = { fillTemplate(undoMessage, it) },
        undoFailed = kmpStringResource(Res.string.kmplib_data_reset_undo_failed),
        undone = kmpStringResource(Res.string.kmplib_data_reset_undone),
    )
}

/**
 * As duas opções com o texto PADRÃO da lib. O projeto quase sempre passa as dele, dizendo o que cada
 * uma apaga no produto: `DataResetOption(DataResetScope.MOVEMENT, "Só os jogos", "Jogos, cotas e …")`.
 */
@Composable
fun rememberDefaultDataResetOptions(texts: DataResetTexts = rememberDataResetTexts()): List<DataResetOption> =
    remember(texts) {
        listOf(
            DataResetOption(DataResetScope.MOVEMENT, texts.movementTitle, texts.movementDescription),
            DataResetOption(DataResetScope.ALL, texts.allTitle, texts.allDescription),
        )
    }

/** Dia e mês na região ("06/01"); ISO ilegível volta como veio. */
internal fun formatResetDay(iso: String): String =
    parseIsoMillis(iso)?.let { RegionalFormat.formatDateTime(it, DateSkeletons.DAY_MONTH) } ?: iso

/** Data e hora na região ("06/12/2026 14:05"); ISO ilegível volta como veio. */
internal fun formatResetDateTime(iso: String): String =
    parseIsoMillis(iso)?.let { RegionalFormat.formatDateTime(it) } ?: iso

/** O [DataResetFlow] da composição (um por diálogo). */
@Composable
fun rememberDataResetFlow(
    repository: DataResetRepository,
    codeRepository: SensitiveCodeRepository,
    confirmationWord: String = DATA_RESET_CONFIRMATION_WORD,
): DataResetFlow {
    val scope = rememberCoroutineScope()
    return remember(repository, codeRepository, confirmationWord) {
        DataResetFlow(
            repository = repository,
            code = SensitiveCodeController(codeRepository, SensitiveAction.RESET_DATA, scope),
            scope = scope,
            confirmationWord = confirmationWord,
        )
    }
}

/**
 * **"Começar do zero"** (2.391.0, padrão da fábrica de 06/dez/2026) — só para o ADMINISTRADOR (quem
 * mostra o item é o app). Três passos num diálogo só: escolher a opção (dois cartões: [options], com o
 * título e a descrição que o PROJETO passa, e a linha "Ficam: …" de [keptItems]) → digitar ZERAR →
 * pedir e digitar o código de 6 dígitos por e-mail → "Apagar dados". Feito, chama [onReset] e fecha
 * (mostre `texts.doneMessage(result)` num snackbar). Código errado fica no campo; palavra recusada
 * pelo servidor volta ao passo da palavra; o resto aparece junto dos botões.
 *
 * ```kotlin
 * DataResetDialog(
 *     show = aberto, onDismiss = { aberto = false },
 *     repository = remember { RestDataResetRepository(api, "/rachao/v1/grupos/$grupoId/zerar") },
 *     codeRepository = koinInject<SensitiveCodeRepository>(),
 *     options = listOf(
 *         DataResetOption(DataResetScope.MOVEMENT, "Só os jogos", "Apaga jogos, placares e cotas. O elenco fica."),
 *         DataResetOption(DataResetScope.ALL, "Tudo, elenco inclusive", "Apaga jogos, cotas, elenco e restrições."),
 *     ),
 *     keptItems = listOf("o grupo", "os administradores", "as configurações"),
 *     onReset = { r -> snackbar(texts.doneMessage(r)) },
 * )
 * ```
 */
@Composable
fun DataResetDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    repository: DataResetRepository,
    codeRepository: SensitiveCodeRepository,
    onReset: (DataResetResult) -> Unit,
    modifier: Modifier = Modifier,
    texts: DataResetTexts = rememberDataResetTexts(),
    options: List<DataResetOption> = rememberDefaultDataResetOptions(texts),
    keptItems: List<String> = listOf(texts.keptDefault),
    codeTexts: SensitiveCodeTexts = rememberSensitiveCodeTexts(),
) {
    DataResetDialog(
        show = show,
        onDismiss = onDismiss,
        flow = rememberDataResetFlow(repository, codeRepository),
        onReset = onReset,
        modifier = modifier,
        texts = texts,
        options = options,
        keptItems = keptItems,
        codeTexts = codeTexts,
    )
}

/** Variante com o [DataResetFlow] fornecido ([rememberDataResetFlow], ou teste). */
@Composable
fun DataResetDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    flow: DataResetFlow,
    onReset: (DataResetResult) -> Unit,
    modifier: Modifier = Modifier,
    texts: DataResetTexts = rememberDataResetTexts(flow.confirmationWord),
    options: List<DataResetOption> = rememberDefaultDataResetOptions(texts),
    keptItems: List<String> = listOf(texts.keptDefault),
    codeTexts: SensitiveCodeTexts = rememberSensitiveCodeTexts(),
) {
    val state by flow.state.collectAsState()
    val codigo by flow.code.state.collectAsState()
    val currentOnReset by rememberUpdatedState(onReset)
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    LaunchedEffect(show) { if (!show) flow.reset() }
    LaunchedEffect(state.result) {
        state.result?.let { r ->
            currentOnReset(r)
            currentOnDismiss()
        }
    }

    val ocupado = state.isSubmitting
    AppDialog(
        show = show,
        onDismiss = { if (!ocupado) onDismiss() },
        title = texts.title,
        dismissOnClickOutside = !ocupado,
        dismissOnBackPress = !ocupado,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (state.step) {
                DataResetStep.CHOOSE -> {
                    DialogMessage(texts.choose)
                    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        options.forEach { opcao ->
                            DataResetOptionCard(
                                option = opcao,
                                selected = state.scope == opcao.scope,
                                onClick = { flow.select(opcao.scope) },
                            )
                        }
                    }
                    keptItems.filter(String::isNotBlank).takeIf { it.isNotEmpty() }?.let { ficam ->
                        Text(
                            text = texts.kept(ficam.joinToString(", ")),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().testTag(DataResetTestTags.FICAM),
                        )
                    }
                }
                DataResetStep.CONFIRM_WORD -> {
                    DialogMessage(texts.wordMessage)
                    DialogWordField(
                        typed = state.typed,
                        onTyped = flow::updateTyped,
                        label = texts.fieldLabel,
                        placeholder = flow.confirmationWord,
                        error = texts.fieldError.takeIf {
                            state.wordRejected || (state.typed.isNotBlank() && !flow.wordMatches)
                        },
                        enabled = !ocupado,
                    )
                }
                DataResetStep.CODE -> {
                    SensitiveCodeStep(
                        controller = flow.code,
                        enabled = !ocupado,
                        texts = codeTexts,
                        onDone = { flow.submit() },
                    )
                }
            }
            DialogError(state.errorMessage?.ifBlank { texts.failed })
        }
        when (state.step) {
            DataResetStep.CHOOSE -> DialogButtons(
                dismissText = texts.cancel,
                onDismiss = onDismiss,
                confirmText = codeTexts.continueLabel,
                onConfirm = flow::next,
                confirmEnabled = state.scope != null,
                isLoading = false,
                destructive = false,
            )
            DataResetStep.CONFIRM_WORD -> DialogButtons(
                dismissText = codeTexts.back,
                onDismiss = flow::back,
                confirmText = codeTexts.continueLabel,
                onConfirm = flow::next,
                confirmEnabled = flow.wordMatches,
                isLoading = false,
                destructive = false,
            )
            DataResetStep.CODE -> DialogButtons(
                dismissText = codeTexts.back,
                onDismiss = flow::back,
                confirmText = texts.confirm,
                onConfirm = { flow.submit() },
                confirmEnabled = codigo.canSubmit,
                isLoading = ocupado,
                destructive = true,
            )
        }
    }
}

@Composable
private fun DataResetOptionCard(option: DataResetOption, selected: Boolean, onClick: () -> Unit) {
    val cores = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) cores.primaryContainer else cores.surface,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) cores.primary else cores.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .testTag(DataResetTestTags.option(option.scope)),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.Top) {
            // Decorativo: o cartão inteiro é o rádio (selectable), o leitor de tela lê um nó só.
            RadioButton(selected = selected, onClick = null)
            Column(Modifier.padding(start = 8.dp, top = 2.dp)) {
                Text(
                    text = option.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (selected) cores.onPrimaryContainer else cores.onSurface,
                )
                if (option.description.isNotBlank()) {
                    Text(
                        text = option.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (selected) cores.onPrimaryContainer else cores.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------- lixeira

/** O [DataResetTrashController] da composição. */
@Composable
fun rememberDataResetTrashController(repository: DataResetRepository): DataResetTrashController {
    val scope = rememberCoroutineScope()
    return remember(repository) { DataResetTrashController(repository, scope) }
}

/**
 * **"Dados apagados"** — a lixeira do "Começar do zero" em tela cheia: quando, quem, qual opção,
 * "Pode desfazer até DD/MM" e **Desfazer** (com confirmação) enquanto dentro dos 30 dias. Puxa para
 * atualizar e recarrega ao voltar à tela. Só para o administrador (e o suporte) — quem abre é o app.
 *
 * @param options os mesmos do `DataResetDialog` (o título de cada escopo na lista).
 * @param onRestored desfeito com sucesso (recarregue o que depende dos dados).
 */
@Composable
fun DataResetTrashScreen(
    repository: DataResetRepository,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    texts: DataResetTexts = rememberDataResetTexts(),
    options: List<DataResetOption> = rememberDefaultDataResetOptions(texts),
    onRestored: (String) -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
) {
    val controller = rememberDataResetTrashController(repository)
    val state by controller.state.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val currentOnRestored by rememberUpdatedState(onRestored)

    LifecycleResumeEffect(controller) {
        controller.load()
        onPauseOrDispose { }
    }
    LaunchedEffect(state.restoredId, state.restoreError) {
        val restaurado = state.restoredId
        val erro = state.restoreError
        if (restaurado != null) {
            controller.consumeMessages()
            currentOnRestored(restaurado)
            snackbar.showSnackbar(texts.undone)
        } else if (erro != null) {
            controller.consumeMessages()
            snackbar.showSnackbar(erro.ifBlank { texts.undoFailed })
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = { AppTopBar(title = texts.trashTitle, navigationType = NavigationType.BACK, onNavigationClick = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = bottomBar,
    ) { padding ->
        DataResetTrashContent(
            state = state,
            onRefresh = { controller.load(byUser = true) },
            onRestore = { controller.restore(it) },
            texts = texts,
            options = options,
            contentPadding = padding,
        )
    }
}

/**
 * O miolo da lixeira (sem barra), para quem desenha a própria tela. Estados: carregando, erro (com
 * tentar de novo), vazia e a lista — todos dentro do puxar-para-atualizar.
 */
@OptIn(ExperimentalTime::class)
@Composable
fun DataResetTrashContent(
    state: DataResetTrashState,
    onRefresh: () -> Unit,
    onRestore: (String) -> Unit,
    modifier: Modifier = Modifier,
    texts: DataResetTexts = rememberDataResetTexts(),
    options: List<DataResetOption> = rememberDefaultDataResetOptions(texts),
    contentPadding: PaddingValues = PaddingValues(),
    nowMillis: Long = Clock.System.now().toEpochMilliseconds(),
) {
    var confirmar by remember { mutableStateOf<DataResetRecord?>(null) }

    RefreshableBox(
        isRefreshing = state.isRefreshing,
        onRefresh = onRefresh,
        modifier = modifier.fillMaxSize().padding(contentPadding).testTag(DataResetTestTags.LIXEIRA),
    ) {
        when {
            state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            state.loadError != null && state.items.isEmpty() -> ErrorState(
                message = state.loadError.ifBlank { texts.trashLoadFailed },
                onRetry = onRefresh,
            )
            state.items.isEmpty() -> LazyColumn(Modifier.fillMaxSize()) {
                item {
                    EmptyState(
                        icon = Icons.Outlined.DeleteOutline,
                        title = texts.trashEmpty,
                        modifier = Modifier.fillMaxWidth().padding(top = 48.dp).testTag(DataResetTestTags.LIXEIRA_VAZIA),
                    )
                }
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                items(state.items, key = { it.id }) { registro ->
                    DataResetRecordCard(
                        record = registro,
                        title = options.firstOrNull { it.scope == registro.scope }?.title
                            ?: texts.defaultTitle(registro.scope) ?: registro.scopeWire,
                        status = registro.statusAt(nowMillis),
                        isRestoring = state.restoringId == registro.id,
                        restoreEnabled = state.restoringId == null,
                        onRestore = { confirmar = registro },
                        texts = texts,
                    )
                }
            }
        }
    }

    val alvo = confirmar
    AppDialog(show = alvo != null, onDismiss = { confirmar = null }, title = texts.undoTitle) {
        if (alvo != null) {
            DialogMessage(texts.undoMessage(formatResetDateTime(alvo.doneAt)))
            DialogButtons(
                dismissText = texts.cancel,
                onDismiss = { confirmar = null },
                confirmText = texts.undo,
                onConfirm = {
                    confirmar = null
                    onRestore(alvo.id)
                },
                confirmEnabled = true,
                isLoading = false,
                destructive = false,
            )
        }
    }
}

@Composable
private fun DataResetRecordCard(
    record: DataResetRecord,
    title: String,
    status: DataResetRecordStatus,
    isRestoring: Boolean,
    restoreEnabled: Boolean,
    onRestore: () -> Unit,
    texts: DataResetTexts,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().testTag(DataResetTestTags.item(record.id)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val quando = formatResetDateTime(record.doneAt)
            Text(
                text = record.doneBy?.let { texts.trashDoneBy(quando, it) } ?: texts.trashDoneAt(quando),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = when (status) {
                    DataResetRecordStatus.RESTORABLE -> texts.trashUntil(formatResetDay(record.restorableUntil))
                    DataResetRecordStatus.RESTORED -> texts.trashRestored(formatResetDateTime(record.restoredAt.orEmpty()))
                    DataResetRecordStatus.EXPIRED -> texts.trashExpired
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            if (status == DataResetRecordStatus.RESTORABLE) {
                androidx.compose.foundation.layout.Spacer(Modifier.height(8.dp))
                AppOutlinedButton(
                    text = texts.undo,
                    onClick = onRestore,
                    isLoading = isRestoring,
                    enabled = restoreEnabled,
                    height = 48.dp,
                    modifier = Modifier.testTag(DataResetTestTags.undo(record.id)),
                )
            }
        }
    }
}
