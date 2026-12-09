package br.com.codecacto.kmplib.imageeditor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Texto digitado direto sobre a foto (2.392.0, como no Instagram): abrir, cor durante a digitação, concluir. */
class PhotoTextInPlaceTest {

    private fun p(x: Float, y: Float) = MarkPoint(x, y)
    private val seta = PhotoMark.Arrow(p(0.2f, 0.5f), p(0.6f, 0.5f), PhotoEditorColor.RED, PhotoEditorStrokeWidth.THICK)
    private val texto = PhotoMark.Text(p(0.5f, 0.9f), "lagarta", PhotoEditorColor.BLACK, PhotoEditorStrokeWidth.THICK)

    @Test
    fun botaoTextoAbreACaixaNoMeioComAFerramentaTexto() {
        val m = PhotoEditorModel(marks = listOf(seta)).select(0).openNewText()
        assertEquals(p(0.5f, 0.5f), m.pendingTextAt)
        assertEquals(PhotoEditorTool.TEXT, m.tool)
        assertTrue(m.isEditingText)
        assertNull(m.selectedIndex)
    }

    @Test
    fun caixaAbrePresaAFoto() {
        assertEquals(p(1f, 0f), PhotoEditorModel().openNewText(p(1.4f, -0.2f)).pendingTextAt)
    }

    @Test
    fun corTrocadaNaDigitacaoValeParaOTextoNovo() {
        val m = PhotoEditorModel().openNewText(p(0.3f, 0.4f)).selectColor(PhotoEditorColor.YELLOW).confirmText("ferrugem")
        val t = assertIs<PhotoMark.Text>(m.marks.single())
        assertEquals(PhotoEditorColor.YELLOW, t.color)
        assertEquals(p(0.3f, 0.4f), t.center)
        assertEquals(1, m.undoStack.size)
        assertFalse(m.isEditingText)
    }

    @Test
    fun textoNovoVazioDescartaSemHistorico() {
        val m = PhotoEditorModel().openNewText().confirmText("  ")
        assertFalse(m.hasMarks)
        assertFalse(m.canUndo)
        assertFalse(m.isEditingText)
    }

    @Test
    fun edicaoAssumeACorDoTextoEATrocaEntraJuntoComOTextoNumaEntradaSo() {
        val aberto = PhotoEditorModel(marks = listOf(seta, texto), color = PhotoEditorColor.RED).startTextEdit(1)
        assertEquals(PhotoEditorColor.BLACK, aberto.color) // a paleta mostra a cor dele
        val trocada = aberto.selectColor(PhotoEditorColor.WHITE)
        assertFalse(trocada.canUndo) // nada entra no histórico enquanto digita
        assertEquals(texto, trocada.marks[1])
        val m = trocada.confirmText("lagarta")
        assertEquals(PhotoEditorColor.WHITE, (m.marks[1] as PhotoMark.Text).color)
        assertEquals(1, m.undoStack.size)
        assertEquals(texto, m.undo().marks[1])
    }

    @Test
    fun edicaoSemMudarNadaNaoEntraNoHistorico() {
        val m = PhotoEditorModel(marks = listOf(texto)).startTextEdit(0).confirmText("lagarta")
        assertFalse(m.canUndo)
    }

    @Test
    fun textoEmEdicaoNaoEDesenhadoDuasVezes() {
        val m = PhotoEditorModel(marks = listOf(seta, texto)).startTextEdit(1)
        assertEquals(listOf<PhotoMark>(seta), m.marksOnCanvas)
        assertEquals(listOf(seta, texto), PhotoEditorModel(marks = listOf(seta, texto)).marksOnCanvas)
    }

    @Test
    fun corSemTextoEmEdicaoContinuaMudandoAMarcaSelecionada() {
        val m = PhotoEditorModel(marks = listOf(seta)).select(0).selectColor(PhotoEditorColor.WHITE)
        assertEquals(PhotoEditorColor.WHITE, m.marks.single().color)
        assertTrue(m.canUndo)
    }

    @Test
    fun estadoAbreNoMeioDaAreaVisivel() {
        val s = PhotoEditorState()
        s.onLayout(400f, 400f, 1000f, 1000f)
        s.openNewText()
        assertEquals(p(0.5f, 0.5f), s.model.pendingTextAt)
        s.confirmText("praga")
        assertEquals("praga", (s.model.marks.single() as PhotoMark.Text).text)
    }
}
