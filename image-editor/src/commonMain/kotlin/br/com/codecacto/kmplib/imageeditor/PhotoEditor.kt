package br.com.codecacto.kmplib.imageeditor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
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
import androidx.compose.material.icons.rounded.DeleteSweep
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
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.ui.components.AppInputDialog
import br.com.codecacto.kmplib.ui.components.ConfirmationDialog
import br.com.codecacto.kmplib.ui.components.UnsavedChangesGuard
import br.com.codecacto.kmplib.ui.components.UnsavedChangesTexts
import br.com.codecacto.kmplib.ui.components.rememberUnsavedChangesGuard
import br.com.codecacto.kmplib.ui.theme.readableContentColorFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
 * - **Riscar** (traço livre), **Círculo** e **Seta** (arrasta e solta), **Texto** (toca no ponto, digita; o texto sai
 *   com fundo que contrasta com a cor);
 * - **4 cores** (vermelho, amarelo, branco, preto) e **2 espessuras** (valem para o texto também);
 * - **Desfazer / Refazer**, **Limpar tudo** com confirmação (e o limpar também se desfaz);
 * - **pinça** com dois dedos para ampliar e arrastar (um dedo desenha).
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
    var textoDigitado by remember { mutableStateOf("") }
    val model = state.model

    val guarda = rememberUnsavedChangesGuard(dirty = model.hasMarks && !salvando)
    UnsavedChangesGuard(
        state = guarda,
        onBack = onSkip,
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

    Column(modifier.fillMaxSize().background(Fundo).testTag(PhotoEditorTestTags.ROOT)) {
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
                is Carga.Pronta -> AreaDeDesenho(c.imagem, state, texts.canvasDescription, habilitada = !salvando)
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

    LaunchedEffect(model.pendingTextAt) { if (model.pendingTextAt != null) textoDigitado = "" }
    AppInputDialog(
        show = model.pendingTextAt != null,
        onDismiss = state::cancelText,
        title = texts.textTitle,
        textFieldValue = textoDigitado,
        onTextFieldValueChange = { textoDigitado = it.take(PHOTO_EDITOR_MAX_TEXT_LENGTH) },
        textFieldLabel = texts.textLabel,
        confirmText = texts.textConfirm,
        dismissText = texts.cancel,
        onConfirm = { state.confirmText(textoDigitado) },
        confirmEnabled = textoDigitado.isNotBlank(),
    )
}

@Composable
private fun AreaDeDesenho(imagem: ImageBitmap, state: PhotoEditorState, descricao: String, habilitada: Boolean) {
    val medidor = rememberTextMeasurer()
    val habilitadaAtual by rememberUpdatedState(habilitada)
    Canvas(
        Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { state.onLayout(it.width.toFloat(), it.height.toFloat(), imagem.width.toFloat(), imagem.height.toFloat()) }
            .semantics { contentDescription = descricao }
            .testTag(PhotoEditorTestTags.CANVAS)
            .pointerInput(state) {
                awaitEachGesture {
                    val primeiro = awaitFirstDown(requireUnconsumed = false)
                    if (!habilitadaAtual) return@awaitEachGesture
                    val inicio = primeiro.position
                    val pontoInicial = state.viewport.toImage(inicio.x, inicio.y)
                    val dentro = pontoInicial.x in -0.02f..1.02f && pontoInicial.y in -0.02f..1.02f
                    var pinca = false
                    var moveu = false
                    var desenhando = false
                    if (dentro && state.model.tool != PhotoEditorTool.TEXT) {
                        state.beginStroke(pontoInicial)
                        desenhando = true
                    }
                    primeiro.consume()
                    while (true) {
                        val evento = awaitPointerEvent()
                        val tocando = evento.changes.filter { it.pressed }
                        if (tocando.isEmpty()) break
                        if (tocando.size >= 2) {
                            // Segundo dedo = pinça: a marca começada some (não era desenho).
                            if (!pinca) {
                                pinca = true
                                if (desenhando) state.cancelStroke()
                                desenhando = false
                            }
                            val centro = evento.calculateCentroid(useCurrent = true)
                            val pan = evento.calculatePan()
                            state.transform(evento.calculateZoom(), centro.x, centro.y, pan.x, pan.y)
                            evento.changes.forEach { it.consume() }
                        } else if (!pinca) {
                            val dedo = tocando.first()
                            if ((dedo.position - inicio).getDistance() > viewConfiguration.touchSlop) moveu = true
                            if (desenhando) state.extendStroke(state.viewport.toImage(dedo.position.x, dedo.position.y))
                            dedo.consume()
                        } else {
                            evento.changes.forEach { it.consume() }
                        }
                    }
                    if (desenhando) state.endStroke()
                    if (!pinca && !moveu && dentro && state.model.tool == PhotoEditorTool.TEXT) state.tapAt(pontoInicial)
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
            drawPhotoMarks(state.model.visibleMarks, Rect(esquerda, topo, esquerda + v.fittedWidth, topo + v.fittedHeight), medidor)
        }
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
                        .selectable(selected = selecionada, enabled = habilitada, role = Role.RadioButton) { state.selectTool(ferramenta) }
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
    }
}

private fun iconeDa(ferramenta: PhotoEditorTool): ImageVector = when (ferramenta) {
    PhotoEditorTool.DRAW -> Icons.Rounded.Gesture
    PhotoEditorTool.CIRCLE -> Icons.Rounded.RadioButtonUnchecked
    PhotoEditorTool.ARROW -> Icons.Rounded.NorthEast
    PhotoEditorTool.TEXT -> Icons.Rounded.TextFields
}
