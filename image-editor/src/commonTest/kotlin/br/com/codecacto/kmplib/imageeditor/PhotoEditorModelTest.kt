package br.com.codecacto.kmplib.imageeditor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PhotoEditorModelTest {

    private fun p(x: Float, y: Float) = MarkPoint(x, y)

    private fun PhotoEditorModel.traco(vararg pontos: MarkPoint): PhotoEditorModel {
        var m = beginStroke(pontos.first())
        pontos.drop(1).forEach { m = m.extendStroke(it) }
        return m.endStroke()
    }

    @Test
    fun comecaVazioComRiscarVermelhoGrosso() {
        val m = PhotoEditorModel()
        assertEquals(PhotoEditorTool.DRAW, m.tool)
        assertEquals(PhotoEditorColor.RED, m.color)
        assertEquals(PhotoEditorStrokeWidth.THICK, m.width)
        assertFalse(m.hasMarks)
        assertFalse(m.canUndo)
        assertFalse(m.canRedo)
    }

    @Test
    fun tracoLivreEntraComACorEEspessuraEscolhidas() {
        val m = PhotoEditorModel()
            .selectColor(PhotoEditorColor.YELLOW)
            .selectWidth(PhotoEditorStrokeWidth.THIN)
            .traco(p(0.1f, 0.1f), p(0.2f, 0.2f), p(0.3f, 0.25f))
        val marca = assertIs<PhotoMark.Freehand>(m.marks.single())
        assertEquals(3, marca.points.size)
        assertEquals(PhotoEditorColor.YELLOW, marca.color)
        assertEquals(PhotoEditorStrokeWidth.THIN, marca.width)
        assertTrue(m.canUndo)
        assertNull(m.draft)
    }

    @Test
    fun marcaEmAndamentoApareceAntesDeSoltar() {
        val m = PhotoEditorModel().beginStroke(p(0.5f, 0.5f)).extendStroke(p(0.6f, 0.6f))
        assertFalse(m.hasMarks)
        assertEquals(1, m.visibleMarks.size)
    }

    @Test
    fun pontoColadoNoAnteriorNaoEntraNoTraco() {
        val m = PhotoEditorModel().beginStroke(p(0.5f, 0.5f)).extendStroke(p(0.5005f, 0.5f))
        assertEquals(1, (m.draft as PhotoMark.Freehand).points.size)
    }

    @Test
    fun toqueSemArrastarNoRiscarViraPingo() {
        val m = PhotoEditorModel().traco(p(0.4f, 0.4f))
        assertEquals(1, (m.marks.single() as PhotoMark.Freehand).points.size)
    }

    @Test
    fun pontoForaDaFotoEPresoNaBorda() {
        val m = PhotoEditorModel().traco(p(-0.3f, 0.5f), p(1.4f, 2f))
        val pts = (m.marks.single() as PhotoMark.Freehand).points
        assertEquals(p(0f, 0.5f), pts.first())
        assertEquals(p(1f, 1f), pts.last())
    }

    @Test
    fun circuloESetaUsamInicioEFimDoArrasto() {
        val circulo = PhotoEditorModel().selectTool(PhotoEditorTool.CIRCLE).traco(p(0.2f, 0.2f), p(0.3f, 0.3f), p(0.5f, 0.6f))
        val c = assertIs<PhotoMark.Circle>(circulo.marks.single())
        assertEquals(p(0.2f, 0.2f), c.start)
        assertEquals(p(0.5f, 0.6f), c.end)

        val seta = PhotoEditorModel().selectTool(PhotoEditorTool.ARROW).traco(p(0.1f, 0.9f), p(0.6f, 0.4f))
        val s = assertIs<PhotoMark.Arrow>(seta.marks.single())
        assertEquals(p(0.1f, 0.9f), s.start)
        assertEquals(p(0.6f, 0.4f), s.end)
    }

    @Test
    fun circuloOuSetaCurtosDemaisSaoDescartados() {
        val circulo = PhotoEditorModel().selectTool(PhotoEditorTool.CIRCLE).traco(p(0.5f, 0.5f), p(0.505f, 0.505f))
        assertFalse(circulo.hasMarks)
        assertFalse(circulo.canUndo)
        val seta = PhotoEditorModel().selectTool(PhotoEditorTool.ARROW).traco(p(0.5f, 0.5f))
        assertFalse(seta.hasMarks)
    }

    @Test
    fun segundoDedoCancelaAMarcaComecada() {
        val m = PhotoEditorModel().beginStroke(p(0.2f, 0.2f)).extendStroke(p(0.3f, 0.3f)).cancelStroke().endStroke()
        assertFalse(m.hasMarks)
        assertNull(m.draft)
    }

    @Test
    fun ferramentaDeTextoNaoDesenhaComArrasto() {
        val m = PhotoEditorModel().selectTool(PhotoEditorTool.TEXT).traco(p(0.2f, 0.2f), p(0.6f, 0.6f))
        assertFalse(m.hasMarks)
    }

    @Test
    fun textoEntraNoPontoTocadoSemEspacosDasPontas() {
        val aberto = PhotoEditorModel().selectTool(PhotoEditorTool.TEXT).selectColor(PhotoEditorColor.WHITE).tapAt(p(0.3f, 0.7f))
        assertEquals(p(0.3f, 0.7f), aberto.pendingTextAt)
        val m = aberto.confirmText("  lagarta  ")
        val t = assertIs<PhotoMark.Text>(m.marks.single())
        assertEquals("lagarta", t.text)
        assertEquals(p(0.3f, 0.7f), t.center)
        assertEquals(PhotoEditorColor.WHITE, t.color)
        assertNull(m.pendingTextAt)
    }

    @Test
    fun textoEmBrancoOuCanceladoNaoEntra() {
        val aberto = PhotoEditorModel().selectTool(PhotoEditorTool.TEXT).tapAt(p(0.5f, 0.5f))
        assertFalse(aberto.confirmText("   ").hasMarks)
        assertNull(aberto.confirmText("   ").pendingTextAt)
        assertNull(aberto.cancelText().pendingTextAt)
        assertFalse(aberto.cancelText().hasMarks)
    }

    @Test
    fun textoLongoECortado() {
        val m = PhotoEditorModel().selectTool(PhotoEditorTool.TEXT).tapAt(p(0.5f, 0.5f)).confirmText("x".repeat(200))
        assertEquals(PHOTO_EDITOR_MAX_TEXT_LENGTH, (m.marks.single() as PhotoMark.Text).text.length)
    }

    @Test
    fun confirmarTextoSemPontoNaoFazNada() {
        val m = PhotoEditorModel()
        assertEquals(m, m.confirmText("oi"))
    }

    @Test
    fun toqueComOutraFerramentaNaoAbreTexto() {
        assertNull(PhotoEditorModel().tapAt(p(0.5f, 0.5f)).pendingTextAt)
    }

    @Test
    fun trocarDeFerramentaFechaTextoEMarcaPendentes() {
        val m = PhotoEditorModel().selectTool(PhotoEditorTool.TEXT).tapAt(p(0.5f, 0.5f)).selectTool(PhotoEditorTool.DRAW)
        assertNull(m.pendingTextAt)
        val d = PhotoEditorModel().beginStroke(p(0.1f, 0.1f)).selectTool(PhotoEditorTool.ARROW)
        assertNull(d.draft)
    }

    @Test
    fun desfazerERefazerAndamUmaMarcaPorVez() {
        val dois = PhotoEditorModel().traco(p(0.1f, 0.1f)).traco(p(0.2f, 0.2f))
        assertEquals(2, dois.marks.size)
        val um = dois.undo()
        assertEquals(1, um.marks.size)
        assertTrue(um.canRedo)
        val zero = um.undo()
        assertFalse(zero.hasMarks)
        assertFalse(zero.canUndo)
        assertEquals(zero, zero.undo())
        val volta = zero.redo().redo()
        assertEquals(dois.marks, volta.marks)
        assertFalse(volta.canRedo)
        assertEquals(volta, volta.redo())
    }

    @Test
    fun marcaNovaDepoisDeDesfazerApagaORefazer() {
        val m = PhotoEditorModel().traco(p(0.1f, 0.1f)).traco(p(0.2f, 0.2f)).undo().traco(p(0.9f, 0.9f))
        assertFalse(m.canRedo)
        assertEquals(2, m.marks.size)
    }

    @Test
    fun limparTudoTambemSeDesfaz() {
        val dois = PhotoEditorModel().traco(p(0.1f, 0.1f)).traco(p(0.2f, 0.2f))
        val limpo = dois.clear()
        assertFalse(limpo.hasMarks)
        assertTrue(limpo.canUndo)
        assertEquals(dois.marks, limpo.undo().marks)
    }

    @Test
    fun limparSemMarcasNaoEntraNoHistorico() {
        val m = PhotoEditorModel().clear()
        assertFalse(m.canUndo)
    }

    @Test
    fun coresClarasPedemFundoEscuroNoTexto() {
        assertTrue(PhotoEditorColor.YELLOW.isLight)
        assertTrue(PhotoEditorColor.WHITE.isLight)
        assertFalse(PhotoEditorColor.RED.isLight)
        assertFalse(PhotoEditorColor.BLACK.isLight)
        assertTrue(PhotoEditorColor.WHITE.textBackground().red < 0.5f)
        assertTrue(PhotoEditorColor.BLACK.textBackground().red > 0.5f)
    }

    @Test
    fun espessuraGrossaEMaiorQueFina() {
        assertTrue(PhotoEditorStrokeWidth.THICK.strokeFraction > PhotoEditorStrokeWidth.THIN.strokeFraction)
        assertTrue(PhotoEditorStrokeWidth.THICK.textFraction > PhotoEditorStrokeWidth.THIN.textFraction)
    }

    @Test
    fun textoNaoVazaNoToString() {
        val t = PhotoMark.Text(p(0.1f, 0.1f), "Fulano 999", PhotoEditorColor.RED, PhotoEditorStrokeWidth.THIN)
        assertFalse(t.toString().contains("Fulano"))
    }
}
