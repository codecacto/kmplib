package br.com.codecacto.kmplib.imageeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Gesture
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.Constraints
import br.com.codecacto.kmplib.core.text.takeSafe
import kotlin.math.min
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.ui.components.ConfirmationDialog
import br.com.codecacto.kmplib.ui.components.UnsavedChangesGuard
import br.com.codecacto.kmplib.ui.components.UnsavedChangesTexts
import br.com.codecacto.kmplib.ui.components.rememberUnsavedChangesGuard
import br.com.codecacto.kmplib.ui.theme.readableContentColorFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val TAG = "PhotoEditor"

/** Fundo do editor: preto, como todo editor de foto — a foto é a única cor da tela. */
private val Fundo = Color.Black
private val TextoClaro = Color.White
private val BotaoNeutro = Color.White.copy(alpha = 0.12f)

private sealed interface Carga {
    data object Carregando : Carga
    class Pronta(val bytes: ByteArray, val imagem: ImageBitmap) : Carga
    data object Falhou : Carga
}

/** Atalho de [PhotoEditor] para bytes em memória (ex.: `PickedImage.bytes` da câmera guiada). */
@Composable
fun PhotoEditor(
    imageBytes: ByteArray,
    onSave: (ByteArray) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    state: PhotoEditorState = rememberPhotoEditorState(),
    texts: PhotoEditorTexts = rememberPhotoEditorTexts(),
    maxOutputDimension: Int = PHOTO_EDITOR_DEFAULT_MAX_OUTPUT_DIMENSION,
    jpegQuality: Int = PHOTO_EDITOR_DEFAULT_JPEG_QUALITY,
    onError: (PhotoEditorError) -> Unit = {},
) {
    val fonte = remember(imageBytes) { PhotoEditorSource.Bytes(imageBytes) }
    PhotoEditor(fonte, onSave, onSkip, modifier, state, texts, maxOutputDimension, jpegQuality, onError)
}

/**
 * **Editor de foto** em tela cheia (2.385.0): a foto encaixada no meio, marcas por cima e as ferramentas numa barra
 * embaixo, com botões grandes (uso no sol e com luva).
 *
 * - **Riscar** (traço livre), **Círculo** e **Seta** (arrasta e solta), **Texto** (2.392.0, como no Instagram: o
 *   botão já abre uma caixa no meio da foto com o teclado, e tocar na foto com Texto escolhido abre a caixa naquele
 *   ponto; digita-se DIRETO sobre a foto, com a cor e o fundo de contraste finais, a foto escurecida por trás e
 *   "Concluir" no topo; tocar fora ou "Concluir" confirma, vazio descarta; a cor e a espessura trocam durante a
 *   digitação, pela paleta acima do teclado);
 * - **4 cores** (vermelho, amarelo, branco, preto) e **2 espessuras** (valem para o texto também);
 * - **Desfazer / Refazer**, **Limpar tudo** com confirmação (e o limpar também se desfaz);
 * - **pinça** com dois dedos para ampliar e arrastar (um dedo desenha).
 *
 * **Mexer nas marcas já colocadas (2.390.0, como no Instagram):**
 * - **Arrastar** uma marca a reposiciona. Texto se pega sempre; com Círculo/Seta/Texto escolhidos, qualquer marca se
 *   pega direto. Com **Riscar**, arrastar começando sobre um traço/círculo/seta DESENHA por cima (riscar sobre o que
 *   já foi riscado nunca é bloqueado) — para mexer nela, **toque** primeiro (seleciona) e depois arraste. O toque
 *   pega a LINHA da marca (com folga de 16 dp) e o balão inteiro do texto; o miolo do círculo segue livre.
 * - **Pinça com dois dedos** muda o tamanho e gira a marca quando ela está sendo arrastada ou quando um dos dedos
 *   está sobre a marca selecionada; em qualquer outro lugar, a pinça amplia a FOTO, como antes. A escala também
 *   engrossa o traço e a letra, com o mesmo peso visual na tela e na foto salva.
 * - **Tocar num texto** abre a edição dele NO LUGAR, na mesma caixa (concluir em branco tira o texto). Tocar em outra marca a seleciona
 *   (contorno tracejado); tocar fora tira a seleção. Com uma marca selecionada, a cor e a espessura escolhidas
 *   passam a valer para ela.
 * - **Excluir**: arrastar a marca até a **lixeira** que aparece embaixo durante o arrasto (cresce e fica vermelha
 *   quando a marca está sobre ela) ou, com a marca selecionada, o botão **Excluir marca** da barra que aparece
 *   embaixo — o caminho sem gesto, para leitor de tela (que escolhe a marca pelas ações "Selecionar próxima/anterior
 *   marca" da foto).
 * - Mover, girar, redimensionar, editar e excluir entram no **Desfazer/Refazer**, um gesto inteiro por vez.
 *
 * **Salvar** desenha a foto de novo na resolução original (até [maxOutputDimension]) com as marcas GRAVADAS nela e
 * entrega o JPEG a [onSave]; sem nenhuma marca, entrega os bytes originais sem recomprimir. **Pular** chama [onSkip]
 * (quem chama guarda a foto como foi tirada). Voltar do sistema = Pular, perguntando antes se há marcas.
 *
 * Componha em tela cheia (ex.: dentro de um `AppDialog` com `usePlatformDefaultWidth = false`). O editor aplica os
 * insets da área segura nas barras. Ids de automação em [PhotoEditorTestTags].
 *
 * ```kotlin
 * PhotoEditor(
 *     imageBytes = foto.bytes,
 *     onSave = { editada -> fila.guardar(editada) },
 *     onSkip = { fila.guardar(foto.bytes) },
 * )
 * ```
 *
 * @param source a foto (bytes ou caminho de arquivo).
 * @param onError a foto não abriu ([PhotoEditorError.IMAGE_UNREADABLE]) ou o JPEG não saiu
 *   ([PhotoEditorError.EXPORT_FAILED]). O editor já mostra o aviso e mantém o Pular.
 */
@Composable
fun PhotoEditor(
    source: PhotoEditorSource,
    onSave: (ByteArray) -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
    state: PhotoEditorState = rememberPhotoEditorState(),
    texts: PhotoEditorTexts = rememberPhotoEditorTexts(),
    maxOutputDimension: Int = PHOTO_EDITOR_DEFAULT_MAX_OUTPUT_DIMENSION,
    jpegQuality: Int = PHOTO_EDITOR_DEFAULT_JPEG_QUALITY,
    onError: (PhotoEditorError) -> Unit = {},
) {
    val onErrorAtual by rememberUpdatedState(onError)
    val teto = maxOutputDimension.coerceIn(64, PHOTO_EDITOR_DEFAULT_MAX_OUTPUT_DIMENSION * 2)
    val carga by produceState<Carga>(Carga.Carregando, source, teto) {
        value = withContext(Dispatchers.Default) {
            val bytes = source.readBytesOrNull()
            val imagem = bytes?.let { runCatching { decodeImageForEditing(it, teto) }.getOrNull() }
            if (bytes != null && imagem != null) Carga.Pronta(bytes, imagem) else Carga.Falhou
        }
        if (value is Carga.Falhou) {
            AppLogger.w(TAG, "Foto ilegível para edição.")
            onErrorAtual(PhotoEditorError.IMAGE_UNREADABLE)
        }
    }

    val escopo = rememberCoroutineScope()
    val resolvedorDeFonte = LocalFontFamilyResolver.current
    var salvando by remember { mutableStateOf(false) }
    var erroAoSalvar by remember { mutableStateOf(false) }
    var confirmarLimpar by remember { mutableStateOf(false) }
    val model = state.model
    // Onde a área de desenho está na tela (para a caixa de texto abrir sobre o ponto certo da foto).
    var origemDaArea by remember { mutableStateOf(Offset.Zero) }

    val guarda = rememberUnsavedChangesGuard(dirty = model.hasMarks && !salvando)
    UnsavedChangesGuard(
        state = guarda,
        onBack = onSkip,
        // Com a caixa de texto aberta, o voltar do sistema CONCLUI o texto (a caixa tem o seu BackHandler).
        interceptSystemBack = !model.isEditingText,
        texts = UnsavedChangesTexts(
            title = texts.discardTitle,
            message = texts.discardMessage,
            keepEditing = texts.keepEditing,
            discard = texts.discardConfirm,
        ),
    )

    val salvar: () -> Unit = salvar@{
        val pronta = carga as? Carga.Pronta ?: return@salvar
        if (salvando) return@salvar
        salvando = true
        erroAoSalvar = false
        val marcas = state.model.marks
        escopo.launch {
            val resultado = runCatching {
                if (marcas.isEmpty()) {
                    pronta.bytes
                } else {
                    withContext(Dispatchers.Default) {
                        // Medidor próprio, densidade 1 (1 px = 1 sp): a letra sai na fração exata do menor lado.
                        val medidor = TextMeasurer(resolvedorDeFonte, Density(1f, 1f), LayoutDirection.Ltr)
                        renderEditedPhotoJpeg(pronta.imagem, marcas, medidor, teto, jpegQuality)
                    }
                }
            }
            resultado.onSuccess { bytes ->
                guarda.markSaved()
                salvando = false
                onSave(bytes)
            }.onFailure { e ->
                AppLogger.w(TAG, "Foto editada não exportada: ${e::class.simpleName}")
                salvando = false
                erroAoSalvar = true
                onErrorAtual(PhotoEditorError.EXPORT_FAILED)
            }
        }
    }

    Box(modifier.fillMaxSize().background(Fundo).testTag(PhotoEditorTestTags.ROOT)) {
        Column(Modifier.fillMaxSize()) {
            BarraDoTopo(
                texts = texts,
                podeSalvar = carga is Carga.Pronta && !salvando,
                podeDesfazer = model.canUndo && !salvando,
                podeRefazer = model.canRedo && !salvando,
                podeLimpar = model.hasMarks && !salvando,
                onPular = { guarda.requestExit(onSkip) },
                onDesfazer = state::undo,
                onRefazer = state::redo,
                onLimpar = { confirmarLimpar = true },
                onSalvar = salvar,
            )
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                when (val c = carga) {
                    Carga.Carregando -> CircularProgressIndicator(color = TextoClaro)
                    Carga.Falhou -> Text(
                        texts.unreadable,
                        color = TextoClaro,
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(24.dp).testTag(PhotoEditorTestTags.ERROR),
                    )
                    is Carga.Pronta -> AreaDeDesenho(
                        c.imagem,
                        state,
                        texts,
                        habilitada = !salvando && !model.isEditingText,
                        onPosicionada = { origemDaArea = it },
                    )
                }
                if (salvando) {
                    Box(
                        Modifier.fillMaxSize().background(Fundo.copy(alpha = 0.55f)).testTag(PhotoEditorTestTags.SAVING),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            CircularProgressIndicator(color = TextoClaro)
                            Text(texts.saving, color = TextoClaro, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                if (erroAoSalvar) {
                    Text(
                        texts.exportFailed,
                        color = TextoClaro,
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.9f))
                            .padding(12.dp)
                            .testTag(PhotoEditorTestTags.ERROR),
                    )
                }
            }
            if (carga is Carga.Pronta) BarraDeFerramentas(state, texts, habilitada = !salvando)
        }
        // Texto digitado direto sobre a foto (2.392.0): por cima de TUDO, com a paleta acima do teclado.
        if (carga is Carga.Pronta && model.isEditingText && !salvando) {
            CaixaDeTexto(state, texts, origemDaArea)
        }
    }

    ConfirmationDialog(
        show = confirmarLimpar,
        title = texts.clearTitle,
        message = texts.clearMessage,
        confirmText = texts.clearConfirm,
        cancelText = texts.cancel,
        onConfirm = { confirmarLimpar = false; state.clear() },
        onDismiss = { confirmarLimpar = false },
        primaryColor = MaterialTheme.colorScheme.error,
    )
}

/** Folga mínima entre a caixa de texto e a borda da tela. */
private const val TEXTO_FOLGA_DP = 16f

/**
 * A caixa de texto SOBRE a foto (2.392.0), como no Instagram: a foto escurece por trás, a caixa abre no ponto do texto
 * (preso à área visível acima do teclado), com a letra, a cor e o fundo que o [PhotoMark.Text] terá na foto — o que se
 * digita é o que fica. Em cima, "Concluir"; acima do teclado, a paleta (cor e espessura valem na hora). Tocar fora da
 * caixa, "Concluir", a tecla de ação do teclado e o voltar do sistema concluem; vazio descarta (texto novo) ou tira o
 * texto (edição) — regra em [PhotoEditorModel.confirmText].
 */
@Composable
private fun CaixaDeTexto(state: PhotoEditorState, texts: PhotoEditorTexts, origemDaArea: Offset) {
    val model = state.model
    val emEdicao = model.editingText
    // Uma sessão por texto aberto: novo (no ponto) ou edição (pelo índice). O texto não vai a estado salvo.
    val sessao = model.editingTextIndex?.let { "edicao-$it" } ?: "novo-${model.pendingTextAt}"
    val campo = remember(sessao) { TextFieldState(emEdicao?.text.orEmpty()) }
    val foco = remember { FocusRequester() }
    val teclado = LocalSoftwareKeyboardController.current
    val concluir: () -> Unit = {
        teclado?.hide()
        state.confirmText(campo.text.toString())
    }
    VoltarConcluiTexto(concluir)
    LaunchedEffect(sessao) {
        foco.requestFocus()
        teclado?.show()
    }

    val densidade = LocalDensity.current
    val v = state.viewport
    val ponto = emEdicao?.center ?: model.pendingTextAt ?: MarkPoint(0.5f, 0.5f)
    val (pontoX, pontoY) = v.toScreen(ponto)
    // A mesma conta do desenho (textMarkLayout), na escala em que a foto está na tela.
    val escala = emEdicao?.transform?.scale ?: 1f
    val ladoNaTela = min(v.fittedWidth, v.fittedHeight) * v.zoom
    val letraPx = (model.width.textFraction * ladoNaTela * escala).coerceAtLeast(1f)
    val margemPx = letraPx * 0.35f
    val larguraMaxDoBalaoPx = (v.fittedWidth * v.zoom * 0.9f * escala).coerceAtLeast(letraPx * 2f)
    val cor = model.color
    var origemDoMeio by remember { mutableStateOf(Offset.Zero) }
    var origemDoVeu by remember { mutableStateOf(Offset.Zero) }
    var caixaNaTela by remember { mutableStateOf(Rect.Zero) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Fundo.copy(alpha = 0.5f))
            .onGloballyPositioned { origemDoVeu = it.positionInRoot() }
            // Toque fora da caixa conclui (a paleta e o "Concluir" consomem o próprio toque).
            .pointerInput(Unit) {
                detectTapGestures { toque ->
                    if (!caixaNaTela.contains(toque + origemDoVeu)) concluir()
                }
            }
            .semantics { paneTitle = texts.textTitle }
            .testTag(PhotoEditorTestTags.TEXT_EDITOR),
    ) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                TextButton(onClick = concluir, modifier = Modifier.heightIn(min = 56.dp).testTag(PhotoEditorTestTags.TEXT_DONE)) {
                    Text(texts.textDone, color = TextoClaro, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
            Layout(
                content = {
                    BasicTextField(
                        state = campo,
                        modifier = Modifier
                            .focusRequester(foco)
                            .onGloballyPositioned { caixaNaTela = it.boundsInRoot() }
                            .semantics { contentDescription = texts.textLabel }
                            .testTag(PhotoEditorTestTags.TEXT_FIELD),
                        inputTransformation = EtiquetaDaFoto,
                        textStyle = TextStyle(
                            color = cor.composeColor,
                            fontSize = with(densidade) { letraPx.toSp() },
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                        ),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        onKeyboardAction = { concluir() },
                        lineLimits = TextFieldLineLimits.MultiLine(),
                        cursorBrush = SolidColor(cor.composeColor),
                        // OBJETO com o `@Composable` explícito, nunca a lambda SAM `decorator = { … }` (2.392.1): o compilador
                        // do Compose no Kotlin 2.3.0 gerava, para a lambda dentro de lambdas, a sobrescrita SEM o Composer
                        // (`Decoration(Function2)`), que o foundation não tem — no iPhone o link falha em tempo de execução
                        // (IrLinkageError) e o app fecha ao tocar em Texto. O Android não sofre (JVM não liga por assinatura).
                        decorator = object : TextFieldDecorator {
                            @Composable
                            override fun Decoration(innerTextField: @Composable () -> Unit) {
                                val raio = with(densidade) { (margemPx * 1.2f).toDp() }
                                Box(
                                    Modifier
                                        .background(cor.textBackground(), RoundedCornerShape(raio))
                                        .padding(with(densidade) { margemPx.toDp() })
                                        .widthIn(min = with(densidade) { (letraPx * 0.6f).toDp() }),
                                    contentAlignment = Alignment.Center,
                                ) { innerTextField() }
                            }
                        },
                    )
                },
                modifier = Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { origemDoMeio = it.positionInRoot() },
            ) { medidos, limites ->
                val folga = (TEXTO_FOLGA_DP * density).roundToInt()
                val larguraMax = min(larguraMaxDoBalaoPx, (limites.maxWidth - 2 * folga).toFloat()).roundToInt().coerceAtLeast(1)
                val caixa = medidos.first().measure(Constraints(maxWidth = larguraMax, maxHeight = limites.maxHeight))
                layout(limites.maxWidth, limites.maxHeight) {
                    // Centro da caixa = o ponto do texto na foto; presa à área acima do teclado (sobe junto com ele).
                    val cx = origemDaArea.x + pontoX - origemDoMeio.x
                    val cy = origemDaArea.y + pontoY - origemDoMeio.y
                    val maxX = (limites.maxWidth - caixa.width).coerceAtLeast(0)
                    val x = (cx - caixa.width / 2f).roundToInt().coerceIn(folga.coerceAtMost(maxX), (maxX - folga).coerceAtLeast(folga.coerceAtMost(maxX)))
                    val y = (cy - caixa.height / 2f).roundToInt().coerceIn(0, (limites.maxHeight - caixa.height).coerceAtLeast(0))
                    caixa.place(x, y)
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SeletorDeCor(state, texts, habilitada = true)
                SeletorDeEspessura(state, texts, habilitada = true)
            }
        }
    }
}

/**
 * O texto da foto é uma etiqueta: sem quebra de linha digitada (a quebra é automática pela largura) e no máximo
 * [PHOTO_EDITOR_MAX_TEXT_LENGTH] caracteres — passou digitando, a tecla não entra; colado, corta no limite.
 */
private object EtiquetaDaFoto : InputTransformation {
    override fun TextFieldBuffer.transformInput() {
        val atual = asCharSequence().toString()
        val semQuebra = atual.replace('\n', ' ').replace('\r', ' ')
        if (semQuebra.length > PHOTO_EDITOR_MAX_TEXT_LENGTH && originalText.length >= PHOTO_EDITOR_MAX_TEXT_LENGTH) {
            revertAllChanges()
            return
        }
        val final = semQuebra.takeSafe(PHOTO_EDITOR_MAX_TEXT_LENGTH)
        if (final != atual) replace(0, length, final)
    }
}

/**
 * O voltar do sistema com a caixa aberta CONCLUI o texto. `@Suppress("DEPRECATION")`: o `BackHandler` multiplataforma
 * está marcado em favor do `NavigationEventHandler`, sem variante Kotlin/Native (mesmo motivo do `ProductTourHost`).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Suppress("DEPRECATION")
@Composable
private fun VoltarConcluiTexto(onBack: () -> Unit) {
    BackHandler(enabled = true, onBack = onBack)
}

/** O que o gesto em andamento está fazendo na área de desenho. */
private enum class Modo { NENHUM, DESENHAR, MOVER, TRANSFORMAR, ZOOM }

@Composable
private fun AreaDeDesenho(
    imagem: ImageBitmap,
    state: PhotoEditorState,
    texts: PhotoEditorTexts,
    habilitada: Boolean,
    onPosicionada: (Offset) -> Unit,
) {
    val medidor = rememberTextMeasurer()
    val densidade = LocalDensity.current
    val habilitadaAtual by rememberUpdatedState(habilitada)
    // Lixeira: aparece embaixo só enquanto uma marca é arrastada; soltar sobre ela exclui.
    var arrastando by remember { mutableStateOf(false) }
    var sobreLixeira by remember { mutableStateOf(false) }
    val model = state.model

    Box(Modifier.fillMaxSize()) {
        Canvas(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .onGloballyPositioned { onPosicionada(it.positionInRoot()) }
                .onSizeChanged { state.onLayout(it.width.toFloat(), it.height.toFloat(), imagem.width.toFloat(), imagem.height.toFloat()) }
                .semantics {
                    contentDescription = texts.canvasDescription
                    // Leitor de tela: escolhe a marca pelas ações; a barra embaixo exclui/edita.
                    if (model.hasMarks) {
                        customActions = listOf(
                            CustomAccessibilityAction(texts.selectNextMark) { state.cycleSelection(forward = true); true },
                            CustomAccessibilityAction(texts.selectPreviousMark) { state.cycleSelection(forward = false); true },
                        )
                    }
                }
                .testTag(PhotoEditorTestTags.CANVAS)
                .pointerInput(state, densidade) {
                    val folgaDoDedo = PHOTO_EDITOR_TOUCH_TOLERANCE_DP * densidade.density
                    val provedorDeTexto = textMarkBoxProvider(medidor, densidade)
                    fun marcaSob(x: Float, y: Float): Int? {
                        val v = state.viewport
                        if (v.fittedWidth <= 0f) return null
                        return hitTestMarks(
                            state.model.marks,
                            v.toImage(x, y),
                            MarkFrame(v.fittedWidth, v.fittedHeight),
                            folgaDoDedo / v.zoom,
                            provedorDeTexto,
                        )
                    }
                    fun tocaNaMarca(indice: Int, x: Float, y: Float): Boolean {
                        val v = state.viewport
                        val marca = state.model.marks.getOrNull(indice) ?: return false
                        if (v.fittedWidth <= 0f) return false
                        return marca.isHitAt(v.toImage(x, y), MarkFrame(v.fittedWidth, v.fittedHeight), folgaDoDedo / v.zoom, provedorDeTexto)
                    }
                    fun naLixeira(x: Float, y: Float): Boolean {
                        val cx = size.width / 2f
                        val cy = size.height - (LIXEIRA_MARGEM_DP + LIXEIRA_TAMANHO_DP / 2f) * densidade.density
                        return hypot(x - cx, y - cy) <= LIXEIRA_ALCANCE_DP * densidade.density
                    }
                    awaitEachGesture {
                        val primeiro = awaitFirstDown(requireUnconsumed = false)
                        if (!habilitadaAtual) return@awaitEachGesture
                        val inicio = primeiro.position
                        val pontoInicial = state.viewport.toImage(inicio.x, inicio.y)
                        val dentro = pontoInicial.x in -0.02f..1.02f && pontoInicial.y in -0.02f..1.02f
                        val selecionadaAntes = state.model.selectedIndex
                        val tocada = marcaSob(inicio.x, inicio.y)
                        val acao = state.model.pressAction(tocada)
                        var modo = Modo.NENHUM
                        when (acao) {
                            PhotoEditorPress.MOVE_MARK -> {
                                state.beginManipulation(tocada!!)
                                modo = Modo.MOVER
                            }
                            PhotoEditorPress.DRAW_OR_SELECT, PhotoEditorPress.USE_TOOL ->
                                if (dentro && state.model.tool != PhotoEditorTool.TEXT) {
                                    state.beginStroke(pontoInicial)
                                    modo = Modo.DESENHAR
                                }
                        }
                        primeiro.consume()
                        var moveu = false
                        try {
                            while (true) {
                                val evento = awaitPointerEvent()
                                val tocando = evento.changes.filter { it.pressed }
                                if (tocando.isEmpty()) break
                                val v = state.viewport
                                val larguraNaTela = (v.fittedWidth * v.zoom).coerceAtLeast(1f)
                                val alturaNaTela = (v.fittedHeight * v.zoom).coerceAtLeast(1f)
                                if (tocando.size >= 2) {
                                    moveu = true
                                    if (modo == Modo.MOVER) {
                                        modo = Modo.TRANSFORMAR
                                    } else if (modo == Modo.DESENHAR || modo == Modo.NENHUM) {
                                        // Segundo dedo: o desenho começado some. Se um dos dedos está sobre a marca
                                        // selecionada, a pinça é DELA; senão, é zoom da foto.
                                        if (modo == Modo.DESENHAR) state.cancelStroke()
                                        val alvo = selecionadaAntes?.takeIf { i -> tocando.any { tocaNaMarca(i, it.position.x, it.position.y) } }
                                        modo = if (alvo != null) {
                                            state.beginManipulation(alvo)
                                            Modo.TRANSFORMAR
                                        } else {
                                            Modo.ZOOM
                                        }
                                    }
                                    val pan = evento.calculatePan()
                                    if (modo == Modo.TRANSFORMAR) {
                                        sobreLixeira = false
                                        state.transformSelected(
                                            zoomChange = evento.calculateZoom(),
                                            rotationChange = evento.calculateRotation(),
                                            panDx = pan.x / larguraNaTela,
                                            panDy = pan.y / alturaNaTela,
                                        )
                                    } else if (modo == Modo.ZOOM) {
                                        val centro = evento.calculateCentroid(useCurrent = true)
                                        state.transform(evento.calculateZoom(), centro.x, centro.y, pan.x, pan.y)
                                    }
                                    evento.changes.forEach { it.consume() }
                                } else {
                                    val dedo = tocando.first()
                                    val passouDoLimite = (dedo.position - inicio).getDistance() > viewConfiguration.touchSlop
                                    when (modo) {
                                        Modo.DESENHAR -> {
                                            if (passouDoLimite) moveu = true
                                            state.extendStroke(state.viewport.toImage(dedo.position.x, dedo.position.y))
                                        }
                                        Modo.MOVER, Modo.TRANSFORMAR -> {
                                            // Só começa a andar depois do limite de toque (um toque não desloca a
                                            // marca); aí ela vem inteira para baixo do dedo.
                                            val delta = when {
                                                moveu -> dedo.position - dedo.previousPosition
                                                passouDoLimite -> dedo.position - inicio
                                                else -> null
                                            }
                                            if (delta != null) {
                                                moveu = true
                                                arrastando = true
                                                state.translateSelected(delta.x / larguraNaTela, delta.y / alturaNaTela)
                                                sobreLixeira = naLixeira(dedo.position.x, dedo.position.y)
                                            }
                                        }
                                        Modo.NENHUM -> if (passouDoLimite) moveu = true
                                        Modo.ZOOM -> Unit
                                    }
                                    dedo.consume()
                                }
                            }
                        } catch (e: CancellationException) {
                            // O sistema tirou o toque (tela recomposta, diálogo por cima): nada fica pela metade.
                            state.cancelStroke()
                            state.cancelManipulation()
                            arrastando = false
                            sobreLixeira = false
                            throw e
                        }

                        val excluir = sobreLixeira
                        arrastando = false
                        sobreLixeira = false
                        when (modo) {
                            Modo.DESENHAR -> when {
                                // Toque sem arrastar sobre traço/círculo/seta com Riscar: seleciona (não vira pingo).
                                !moveu && acao == PhotoEditorPress.DRAW_OR_SELECT && tocada != null -> {
                                    state.cancelStroke()
                                    state.select(tocada)
                                }
                                // Toque fora com uma marca selecionada: só tira a seleção.
                                !moveu && selecionadaAntes != null -> state.cancelStroke()
                                else -> state.endStroke()
                            }
                            Modo.MOVER -> if (!moveu) {
                                state.endManipulation()
                                val marca = tocada?.let { state.model.marks.getOrNull(it) }
                                when {
                                    marca is PhotoMark.Text -> state.startTextEdit(tocada)
                                    selecionadaAntes == tocada -> state.clearSelection()
                                }
                            } else {
                                state.endManipulation(delete = excluir)
                            }
                            Modo.TRANSFORMAR -> state.endManipulation(delete = excluir)
                            Modo.ZOOM -> Unit
                            Modo.NENHUM -> if (!moveu) {
                                if (dentro) state.tapAt(pontoInicial) else state.clearSelection()
                            }
                        }
                    }
                },
        ) {
            val v = state.viewport
            if (v.fittedWidth <= 0f) return@Canvas
            val esquerda = v.fittedLeft
            val topo = v.fittedTop
            withTransform({
                translate(v.panX, v.panY)
                scale(v.zoom, v.zoom, pivot = center)
            }) {
                drawImage(
                    imagem,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(imagem.width, imagem.height),
                    dstOffset = IntOffset(esquerda.roundToInt(), topo.roundToInt()),
                    dstSize = IntSize(v.fittedWidth.roundToInt(), v.fittedHeight.roundToInt()),
                    filterQuality = FilterQuality.Medium,
                )
                val area = Rect(esquerda, topo, esquerda + v.fittedWidth, topo + v.fittedHeight)
                drawPhotoMarks(state.model.marksOnCanvas, area, medidor)
                val selecionada = state.model.selectedMark
                if (selecionada != null && !sobreLixeira && !state.model.isTextDialogOpen) {
                    drawMarkSelection(selecionada, area, medidor, v.zoom)
                }
            }
        }

        if (arrastando) {
            Lixeira(texts.trash, ativa = sobreLixeira, modifier = Modifier.align(Alignment.BottomCenter))
        } else if (model.selectedMark != null && !model.isTextDialogOpen) {
            BarraDaMarca(
                texts = texts,
                eTexto = model.selectedMark is PhotoMark.Text,
                habilitada = habilitada,
                onEditar = { model.selectedIndex?.let(state::startTextEdit) },
                onExcluir = state::deleteSelected,
                onPronto = state::clearSelection,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/** Folga do dedo para pegar uma marca já colocada (sobre a linha dela ou o balão do texto). */
private const val PHOTO_EDITOR_TOUCH_TOLERANCE_DP = 16f
private const val LIXEIRA_TAMANHO_DP = 64f
private const val LIXEIRA_MARGEM_DP = 28f
private const val LIXEIRA_ALCANCE_DP = 56f

/** A lixeira do arrasto, no padrão do Instagram: cresce e fica vermelha quando a marca está sobre ela. */
@Composable
private fun Lixeira(rotulo: String, ativa: Boolean, modifier: Modifier) {
    val vermelho = MaterialTheme.colorScheme.error
    Column(
        modifier.padding(bottom = LIXEIRA_MARGEM_DP.dp).testTag(PhotoEditorTestTags.TRASH),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(LIXEIRA_TAMANHO_DP.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(if (ativa) LIXEIRA_TAMANHO_DP.dp else 52.dp)
                    .clip(CircleShape)
                    .background(if (ativa) vermelho else Fundo.copy(alpha = 0.6f))
                    .border(2.dp, TextoClaro, CircleShape)
                    .semantics { contentDescription = rotulo },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = null,
                    tint = if (ativa) readableContentColorFor(vermelho) else TextoClaro,
                    modifier = Modifier.size(if (ativa) 32.dp else 26.dp),
                )
            }
        }
    }
}

/**
 * As ações da marca selecionada, embaixo da foto: Editar texto (se for texto), Excluir marca e Pronto. É também o
 * caminho para quem não arrasta (leitor de tela, mão ocupada): a lixeira é atalho, não a única forma de excluir.
 */
@Composable
private fun BarraDaMarca(
    texts: PhotoEditorTexts,
    eTexto: Boolean,
    habilitada: Boolean,
    onEditar: () -> Unit,
    onExcluir: () -> Unit,
    onPronto: () -> Unit,
    modifier: Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Fundo.copy(alpha = 0.72f))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(PhotoEditorTestTags.SELECTION_BAR),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            texts.markSelected,
            color = TextoClaro,
            fontSize = 13.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (eTexto) {
                AcaoDaMarca(Icons.Rounded.Edit, texts.editText, habilitada, onEditar, PhotoEditorTestTags.EDIT_TEXT)
            }
            AcaoDaMarca(Icons.Rounded.Delete, texts.deleteMark, habilitada, onExcluir, PhotoEditorTestTags.DELETE_MARK)
            AcaoDaMarca(Icons.Rounded.Check, texts.done, habilitada, onPronto, PhotoEditorTestTags.DONE)
        }
    }
}

@Composable
private fun AcaoDaMarca(icone: ImageVector, rotulo: String, habilitada: Boolean, onClick: () -> Unit, tag: String) {
    TextButton(
        onClick = onClick,
        enabled = habilitada,
        modifier = Modifier.heightIn(min = 56.dp).testTag(tag),
    ) {
        Icon(icone, contentDescription = null, tint = TextoClaro, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(6.dp))
        Text(rotulo, color = TextoClaro, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun BarraDoTopo(
    texts: PhotoEditorTexts,
    podeSalvar: Boolean,
    podeDesfazer: Boolean,
    podeRefazer: Boolean,
    podeLimpar: Boolean,
    onPular: () -> Unit,
    onDesfazer: () -> Unit,
    onRefazer: () -> Unit,
    onLimpar: () -> Unit,
    onSalvar: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(
            onClick = onPular,
            modifier = Modifier.heightIn(min = 56.dp).testTag(PhotoEditorTestTags.SKIP),
        ) {
            Text(texts.skip, color = TextoClaro, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.weight(1f))
        AcaoDoTopo(Icons.AutoMirrored.Rounded.Undo, texts.undo, podeDesfazer, onDesfazer, PhotoEditorTestTags.UNDO)
        AcaoDoTopo(Icons.AutoMirrored.Rounded.Redo, texts.redo, podeRefazer, onRefazer, PhotoEditorTestTags.REDO)
        AcaoDoTopo(Icons.Rounded.DeleteSweep, texts.clear, podeLimpar, onLimpar, PhotoEditorTestTags.CLEAR)
        Spacer(Modifier.weight(1f))
        val primaria = MaterialTheme.colorScheme.primary
        Button(
            onClick = onSalvar,
            enabled = podeSalvar,
            colors = ButtonDefaults.buttonColors(containerColor = primaria, contentColor = readableContentColorFor(primaria)),
            modifier = Modifier.heightIn(min = 56.dp).testTag(PhotoEditorTestTags.SAVE),
        ) {
            Icon(Icons.Rounded.Check, contentDescription = null)
            Spacer(Modifier.width(6.dp))
            Text(texts.save, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** Ação de ícone do topo com o rótulo embaixo (alvo de 56 dp, legível no sol). */
@Composable
private fun AcaoDoTopo(icone: ImageVector, rotulo: String, habilitada: Boolean, onClick: () -> Unit, tag: String) {
    val cor = if (habilitada) TextoClaro else TextoClaro.copy(alpha = 0.35f)
    Column(
        Modifier
            .size(width = 64.dp, height = 56.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = habilitada, role = Role.Button, onClick = onClick)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icone, contentDescription = null, tint = cor, modifier = Modifier.size(26.dp))
        Text(rotulo, color = cor, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun BarraDeFerramentas(state: PhotoEditorState, texts: PhotoEditorTexts, habilitada: Boolean) {
    val model = state.model
    val primaria = MaterialTheme.colorScheme.primary
    val sobrePrimaria = readableContentColorFor(primaria)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Fundo)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PhotoEditorTool.entries.forEach { ferramenta ->
                val selecionada = model.tool == ferramenta
                Column(
                    Modifier
                        .weight(1f)
                        .height(64.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selecionada) primaria else BotaoNeutro)
                        .selectable(selected = selecionada, enabled = habilitada, role = Role.RadioButton) {
                            // Texto (2.392.0): o botão já abre a caixa no meio da foto à vista, com o teclado.
                            if (ferramenta == PhotoEditorTool.TEXT) state.openNewText() else state.selectTool(ferramenta)
                        }
                        .testTag(PhotoEditorTestTags.tool(ferramenta)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    val cor = if (selecionada) sobrePrimaria else TextoClaro
                    Icon(iconeDa(ferramenta), contentDescription = null, tint = cor, modifier = Modifier.size(28.dp))
                    Text(texts.tool(ferramenta), color = cor, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            SeletorDeCor(state, texts, habilitada)
            SeletorDeEspessura(state, texts, habilitada)
        }
    }
}

/** As 4 cores (rádios de 56 dp). Na barra de ferramentas e acima do teclado, na digitação do texto. */
@Composable
private fun SeletorDeCor(state: PhotoEditorState, texts: PhotoEditorTexts, habilitada: Boolean) {
    val model = state.model
    val primaria = MaterialTheme.colorScheme.primary
    Row(
        Modifier.selectableGroup().semantics { contentDescription = texts.colorGroup },
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PhotoEditorColor.entries.forEach { cor ->
            val selecionada = model.color == cor
            Box(
                Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .selectable(selected = selecionada, enabled = habilitada, role = Role.RadioButton) { state.selectColor(cor) }
                    .semantics { contentDescription = texts.color(cor) }
                    .testTag(PhotoEditorTestTags.color(cor)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(if (selecionada) 44.dp else 36.dp)
                        .clip(CircleShape)
                        .background(cor.composeColor)
                        .border(if (selecionada) 4.dp else 2.dp, if (selecionada) primaria else TextoClaro.copy(alpha = 0.6f), CircleShape),
                )
            }
        }
    }
}

/** As 2 espessuras (no texto, o tamanho da letra). */
@Composable
private fun SeletorDeEspessura(state: PhotoEditorState, texts: PhotoEditorTexts, habilitada: Boolean) {
    val model = state.model
    val primaria = MaterialTheme.colorScheme.primary
    val sobrePrimaria = readableContentColorFor(primaria)
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PhotoEditorStrokeWidth.entries.forEach { espessura ->
            val selecionada = model.width == espessura
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (selecionada) primaria else BotaoNeutro)
                    .selectable(selected = selecionada, enabled = habilitada, role = Role.RadioButton) { state.selectWidth(espessura) }
                    .semantics { contentDescription = texts.width(espessura) }
                    .testTag(PhotoEditorTestTags.width(espessura)),
                contentAlignment = Alignment.Center,
            ) {
                // A amostra da espessura é um traço da própria cor escolhida.
                Box(
                    Modifier
                        .size(width = 28.dp, height = if (espessura == PhotoEditorStrokeWidth.THIN) 4.dp else 10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (selecionada) sobrePrimaria else TextoClaro),
                )
            }
        }
    }
}

private fun iconeDa(ferramenta: PhotoEditorTool): ImageVector = when (ferramenta) {
    PhotoEditorTool.DRAW -> Icons.Rounded.Gesture
    PhotoEditorTool.CIRCLE -> Icons.Rounded.RadioButtonUnchecked
    PhotoEditorTool.ARROW -> Icons.Rounded.NorthEast
    PhotoEditorTool.TEXT -> Icons.Rounded.TextFields
}
