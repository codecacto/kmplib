package br.com.codecacto.kmplib.imageeditor

import androidx.compose.runtime.Composable
import br.com.codecacto.kmplib.generated.resources.Res
import br.com.codecacto.kmplib.generated.resources.kmplib_cancel
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_canvas
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_clear
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_clear_confirm
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_clear_message
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_clear_title
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_color_black
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_color_group
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_color_red
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_color_white
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_color_yellow
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_discard_confirm
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_discard_message
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_discard_title
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_export_failed
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_keep_editing
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_redo
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_save
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_saving
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_skip
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_text_confirm
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_text_label
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_text_title
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_tool_arrow
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_tool_circle
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_tool_draw
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_tool_text
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_undo
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_unreadable
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_width_thick
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_width_thin
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_delete_mark
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_edit_text
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_trash
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_select_next
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_select_previous
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_mark_selected
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_done
import br.com.codecacto.kmplib.generated.resources.kmplib_photo_editor_text_done
import br.com.codecacto.kmplib.ui.locale.kmpStringResource

/** Textos do [PhotoEditor]. Default no idioma da tela ([rememberPhotoEditorTexts]: pt-BR, en, es, pt-PT). */
data class PhotoEditorTexts(
    val save: String,
    val skip: String,
    val undo: String,
    val redo: String,
    val clear: String,
    val clearTitle: String,
    val clearMessage: String,
    val clearConfirm: String,
    val cancel: String,
    val toolDraw: String,
    val toolCircle: String,
    val toolArrow: String,
    val toolText: String,
    val colorGroup: String,
    val colorRed: String,
    val colorYellow: String,
    val colorWhite: String,
    val colorBlack: String,
    val widthThin: String,
    val widthThick: String,
    val textTitle: String,
    val textLabel: String,
    val textConfirm: String,
    val canvasDescription: String,
    val saving: String,
    val unreadable: String,
    val exportFailed: String,
    val discardTitle: String,
    val discardMessage: String,
    val discardConfirm: String,
    val keepEditing: String,
    // 2.390.0 — mexer nas marcas já colocadas. Default em pt-BR para quem monta os textos à mão continuar compilando;
    // o [rememberPhotoEditorTexts] traz os 4 idiomas.
    val deleteMark: String = "Excluir marca",
    val editText: String = "Editar texto",
    val trash: String = "Solte aqui para excluir",
    val selectNextMark: String = "Selecionar próxima marca",
    val selectPreviousMark: String = "Selecionar marca anterior",
    val markSelected: String = "Marca selecionada. Arraste para mover; com dois dedos, gire e mude o tamanho.",
    val done: String = "Pronto",
    // 2.392.0 — texto digitado direto sobre a foto.
    val textDone: String = "Concluir",
) {
    fun tool(tool: PhotoEditorTool): String = when (tool) {
        PhotoEditorTool.DRAW -> toolDraw
        PhotoEditorTool.CIRCLE -> toolCircle
        PhotoEditorTool.ARROW -> toolArrow
        PhotoEditorTool.TEXT -> toolText
    }

    fun color(color: PhotoEditorColor): String = when (color) {
        PhotoEditorColor.RED -> colorRed
        PhotoEditorColor.YELLOW -> colorYellow
        PhotoEditorColor.WHITE -> colorWhite
        PhotoEditorColor.BLACK -> colorBlack
    }

    fun width(width: PhotoEditorStrokeWidth): String = when (width) {
        PhotoEditorStrokeWidth.THIN -> widthThin
        PhotoEditorStrokeWidth.THICK -> widthThick
    }
}

/** [PhotoEditorTexts] no idioma da tela (segue o `KmpLibLocales` do app). */
@Composable
fun rememberPhotoEditorTexts(): PhotoEditorTexts = PhotoEditorTexts(
    save = kmpStringResource(Res.string.kmplib_photo_editor_save),
    skip = kmpStringResource(Res.string.kmplib_photo_editor_skip),
    undo = kmpStringResource(Res.string.kmplib_photo_editor_undo),
    redo = kmpStringResource(Res.string.kmplib_photo_editor_redo),
    clear = kmpStringResource(Res.string.kmplib_photo_editor_clear),
    clearTitle = kmpStringResource(Res.string.kmplib_photo_editor_clear_title),
    clearMessage = kmpStringResource(Res.string.kmplib_photo_editor_clear_message),
    clearConfirm = kmpStringResource(Res.string.kmplib_photo_editor_clear_confirm),
    cancel = kmpStringResource(Res.string.kmplib_cancel),
    toolDraw = kmpStringResource(Res.string.kmplib_photo_editor_tool_draw),
    toolCircle = kmpStringResource(Res.string.kmplib_photo_editor_tool_circle),
    toolArrow = kmpStringResource(Res.string.kmplib_photo_editor_tool_arrow),
    toolText = kmpStringResource(Res.string.kmplib_photo_editor_tool_text),
    colorGroup = kmpStringResource(Res.string.kmplib_photo_editor_color_group),
    colorRed = kmpStringResource(Res.string.kmplib_photo_editor_color_red),
    colorYellow = kmpStringResource(Res.string.kmplib_photo_editor_color_yellow),
    colorWhite = kmpStringResource(Res.string.kmplib_photo_editor_color_white),
    colorBlack = kmpStringResource(Res.string.kmplib_photo_editor_color_black),
    widthThin = kmpStringResource(Res.string.kmplib_photo_editor_width_thin),
    widthThick = kmpStringResource(Res.string.kmplib_photo_editor_width_thick),
    textTitle = kmpStringResource(Res.string.kmplib_photo_editor_text_title),
    textLabel = kmpStringResource(Res.string.kmplib_photo_editor_text_label),
    textConfirm = kmpStringResource(Res.string.kmplib_photo_editor_text_confirm),
    canvasDescription = kmpStringResource(Res.string.kmplib_photo_editor_canvas),
    saving = kmpStringResource(Res.string.kmplib_photo_editor_saving),
    unreadable = kmpStringResource(Res.string.kmplib_photo_editor_unreadable),
    exportFailed = kmpStringResource(Res.string.kmplib_photo_editor_export_failed),
    discardTitle = kmpStringResource(Res.string.kmplib_photo_editor_discard_title),
    discardMessage = kmpStringResource(Res.string.kmplib_photo_editor_discard_message),
    discardConfirm = kmpStringResource(Res.string.kmplib_photo_editor_discard_confirm),
    keepEditing = kmpStringResource(Res.string.kmplib_photo_editor_keep_editing),
    deleteMark = kmpStringResource(Res.string.kmplib_photo_editor_delete_mark),
    editText = kmpStringResource(Res.string.kmplib_photo_editor_edit_text),
    trash = kmpStringResource(Res.string.kmplib_photo_editor_trash),
    selectNextMark = kmpStringResource(Res.string.kmplib_photo_editor_select_next),
    selectPreviousMark = kmpStringResource(Res.string.kmplib_photo_editor_select_previous),
    markSelected = kmpStringResource(Res.string.kmplib_photo_editor_mark_selected),
    done = kmpStringResource(Res.string.kmplib_photo_editor_done),
    textDone = kmpStringResource(Res.string.kmplib_photo_editor_text_done),
)

/** Ids de automação (Maestro) do [PhotoEditor]. */
object PhotoEditorTestTags {
    const val ROOT = "editor-foto"
    const val CANVAS = "editor-foto-tela"
    const val SAVE = "editor-foto-btn-salvar"
    const val SKIP = "editor-foto-btn-pular"
    const val UNDO = "editor-foto-btn-desfazer"
    const val REDO = "editor-foto-btn-refazer"
    const val CLEAR = "editor-foto-btn-limpar"
    const val SAVING = "editor-foto-salvando"
    const val ERROR = "editor-foto-erro"

    /** A lixeira que aparece embaixo enquanto uma marca é arrastada (2.390.0). */
    const val TRASH = "editor-foto-lixeira"

    /** A barra de ações da marca selecionada (2.390.0). */
    const val SELECTION_BAR = "editor-foto-selecao"
    const val DELETE_MARK = "editor-foto-btn-excluir-marca"
    const val EDIT_TEXT = "editor-foto-btn-editar-texto"
    const val DONE = "editor-foto-btn-pronto"

    /** A caixa de texto sobre a foto (2.392.0): o véu, o campo e o "Concluir". */
    const val TEXT_EDITOR = "editor-foto-texto"
    const val TEXT_FIELD = "editor-foto-texto-campo"
    const val TEXT_DONE = "editor-foto-btn-concluir-texto"

    fun tool(tool: PhotoEditorTool): String = "editor-foto-ferramenta-" + when (tool) {
        PhotoEditorTool.DRAW -> "riscar"
        PhotoEditorTool.CIRCLE -> "circulo"
        PhotoEditorTool.ARROW -> "seta"
        PhotoEditorTool.TEXT -> "texto"
    }

    fun color(color: PhotoEditorColor): String = "editor-foto-cor-" + when (color) {
        PhotoEditorColor.RED -> "vermelho"
        PhotoEditorColor.YELLOW -> "amarelo"
        PhotoEditorColor.WHITE -> "branco"
        PhotoEditorColor.BLACK -> "preto"
    }

    fun width(width: PhotoEditorStrokeWidth): String = "editor-foto-espessura-" + when (width) {
        PhotoEditorStrokeWidth.THIN -> "fina"
        PhotoEditorStrokeWidth.THICK -> "grossa"
    }
}
