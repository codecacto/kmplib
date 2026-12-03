package br.com.codecacto.kmplib.imageeditor

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Mexer nas marcas já colocadas (2.390.0): toque, mover, pinça, editar texto, excluir, desfazer e render. */
class PhotoMarkEditingTest {

    private fun p(x: Float, y: Float) = MarkPoint(x, y)
    private fun perto(esperado: Float, real: Float, tol: Float = 0.001f) =
        assertTrue(abs(esperado - real) <= tol, "esperado $esperado, veio $real")

    private val tela = MarkFrame(400f, 300f)
    private val exportada = MarkFrame(4000f, 3000f)

    private val seta = PhotoMark.Arrow(p(0.2f, 0.5f), p(0.6f, 0.5f), PhotoEditorColor.RED, PhotoEditorStrokeWidth.THICK)
    private val circulo = PhotoMark.Circle(p(0.4f, 0.2f), p(0.8f, 0.8f), PhotoEditorColor.YELLOW, PhotoEditorStrokeWidth.THIN)
    private val traco = PhotoMark.Freehand(listOf(p(0.1f, 0.1f), p(0.3f, 0.1f)), PhotoEditorColor.WHITE, PhotoEditorStrokeWidth.THIN)
    private val texto = PhotoMark.Text(p(0.5f, 0.9f), "lagarta", PhotoEditorColor.BLACK, PhotoEditorStrokeWidth.THICK)

    private fun comMarcas(vararg m: PhotoMark, tool: PhotoEditorTool = PhotoEditorTool.DRAW) =
        PhotoEditorModel(marks = m.toList(), tool = tool)

    // ---------- hit-test ----------

    @Test
    fun setaSePegaPelaLinhaComFolga() {
        assertTrue(seta.isHitAt(p(0.4f, 0.5f), tela, 4f))
        assertTrue(seta.isHitAt(p(0.4f, 0.52f), tela, 4f)) // 6 px abaixo: meia espessura (2,7) + folga
        assertFalse(seta.isHitAt(p(0.4f, 0.6f), tela, 4f))
    }

    @Test
    fun circuloSePegaPeloContornoEOMioloFicaLivre() {
        // Contorno: o ponto mais à esquerda da elipse.
        assertTrue(circulo.isHitAt(p(0.4f, 0.5f), tela, 6f))
        // Miolo: livre para desenhar dentro do círculo.
        assertFalse(circulo.isHitAt(p(0.6f, 0.5f), tela, 6f))
    }

    @Test
    fun tracoLivreSePegaPelosSegmentos() {
        assertTrue(traco.isHitAt(p(0.2f, 0.1f), tela, 4f))
        assertFalse(traco.isHitAt(p(0.2f, 0.3f), tela, 4f))
    }

    @Test
    fun textoSePegaPeloBalaoInteiro() {
        assertTrue(texto.isHitAt(p(0.5f, 0.9f), tela, 0f))
        assertFalse(texto.isHitAt(p(0.5f, 0.4f), tela, 0f))
    }

    @Test
    fun hitTestDevolveAMarcaDeCima() {
        val baixo = seta
        val cima = seta.copy(color = PhotoEditorColor.BLACK)
        assertEquals(1, hitTestMarks(listOf(baixo, cima), p(0.4f, 0.5f), tela, 4f))
        assertNull(hitTestMarks(listOf(baixo, cima), p(0.4f, 0.1f), tela, 4f))
    }

    @Test
    fun hitTestSegueAMarcaGiradaEAmpliada() {
        // Seta horizontal girada 90°: passa a ser vertical, em torno do centro (0,4; 0,5).
        val girada = seta.withTransform(MarkTransform(rotationDegrees = 90f))
        assertFalse(girada.isHitAt(p(0.25f, 0.5f), tela, 3f))
        // Em pixels: centro (160,150); a meia-seta tem 80 px e vira vertical → (160, 150+60) está sobre ela.
        assertTrue(girada.isHitAt(p(0.4f, 0.7f), tela, 3f))
        // Ampliada 2×: a ponta antiga passa a ficar no meio do caminho; o novo fim está mais longe.
        val ampliada = seta.withTransform(MarkTransform(scale = 2f))
        assertTrue(ampliada.isHitAt(p(0.78f, 0.5f), tela, 3f))
        assertFalse(seta.isHitAt(p(0.78f, 0.5f), tela, 3f))
    }

    // ---------- regra de toque ----------

    @Test
    fun foraDeMarcaUsaAFerramenta() {
        assertEquals(PhotoEditorPress.USE_TOOL, comMarcas(seta).pressAction(null))
    }

    @Test
    fun comRiscarArrastarSobreUmTracoDesenhaPorCima() {
        val m = comMarcas(seta, tool = PhotoEditorTool.DRAW)
        assertEquals(PhotoEditorPress.DRAW_OR_SELECT, m.pressAction(0))
    }

    @Test
    fun marcaJaSelecionadaSePegaAteComRiscar() {
        val m = comMarcas(seta, tool = PhotoEditorTool.DRAW).select(0)
        assertEquals(PhotoEditorPress.MOVE_MARK, m.pressAction(0))
    }

    @Test
    fun textoSePegaSempreEFormasComAsOutrasFerramentas() {
        assertEquals(PhotoEditorPress.MOVE_MARK, comMarcas(texto, tool = PhotoEditorTool.DRAW).pressAction(0))
        assertEquals(PhotoEditorPress.MOVE_MARK, comMarcas(seta, tool = PhotoEditorTool.ARROW).pressAction(0))
        assertEquals(PhotoEditorPress.MOVE_MARK, comMarcas(circulo, tool = PhotoEditorTool.TEXT).pressAction(0))
    }

    @Test
    fun toqueForaComSelecaoSoTiraASelecaoSemAbrirTexto() {
        val m = comMarcas(seta, tool = PhotoEditorTool.TEXT).select(0).tapAt(p(0.1f, 0.9f))
        assertNull(m.selectedIndex)
        assertNull(m.pendingTextAt)
        assertNotNull(m.tapAt(p(0.1f, 0.9f)).pendingTextAt) // sem seleção, o toque abre o texto
    }

    @Test
    fun comecarATracarTiraASelecao() {
        val m = comMarcas(seta).select(0).beginStroke(p(0.1f, 0.1f))
        assertNull(m.selectedIndex)
    }

    // ---------- mover ----------

    @Test
    fun arrastarMoveAMarcaEOGestoInteiroEUmDesfazer() {
        var m = comMarcas(seta).beginManipulation(0)
        repeat(10) { m = m.translateSelected(0.01f, 0.02f) }
        m = m.endManipulation()
        val movida = assertIs<PhotoMark.Arrow>(m.marks.single())
        perto(0.3f, movida.start.x)
        perto(0.7f, movida.start.y)
        perto(0.7f, movida.end.x)
        assertEquals(1, m.undoStack.size)
        assertEquals(0, m.selectedIndex) // continua selecionada
        val desfeito = m.undo()
        assertEquals(seta, desfeito.marks.single())
        assertEquals(movida, desfeito.redo().marks.single())
    }

    @Test
    fun moverNaoTiraOCentroDaFoto() {
        val m = comMarcas(texto).beginManipulation(0).translateSelected(0.5f, 0.5f).endManipulation()
        val t = assertIs<PhotoMark.Text>(m.marks.single())
        perto(1f, t.center.x)
        perto(1f, t.center.y)
    }

    @Test
    fun toqueSemMudarNaoEntraNoHistorico() {
        val m = comMarcas(seta).beginManipulation(0).endManipulation()
        assertFalse(m.canUndo)
        assertFalse(m.isManipulating)
    }

    @Test
    fun gestoCanceladoDevolveAMarca() {
        val m = comMarcas(seta).beginManipulation(0).translateSelected(0.2f, 0f).cancelManipulation()
        assertEquals(seta, m.marks.single())
        assertFalse(m.canUndo)
    }

    @Test
    fun tracoLivreTambemSeMove() {
        val m = comMarcas(traco).beginManipulation(0).translateSelected(0f, 0.5f).endManipulation()
        val t = assertIs<PhotoMark.Freehand>(m.marks.single())
        perto(0.6f, t.points.first().y)
        perto(0.6f, t.points.last().y)
    }

    // ---------- pinça na marca ----------

    @Test
    fun pincaMudaTamanhoEGiraEEUmDesfazer() {
        var m = comMarcas(circulo, tool = PhotoEditorTool.CIRCLE).beginManipulation(0)
        m = m.transformSelected(zoomChange = 1.5f, rotationChange = 30f)
        m = m.transformSelected(zoomChange = 2f, rotationChange = 20f, panDx = 0.05f)
        m = m.endManipulation()
        val c = assertIs<PhotoMark.Circle>(m.marks.single())
        perto(3f, c.transform.scale)
        perto(50f, c.transform.rotationDegrees)
        perto(0.45f, c.start.x)
        assertEquals(1, m.undoStack.size)
        assertEquals(circulo, m.undo().marks.single())
    }

    @Test
    fun escalaPresaEGiroNormalizado() {
        val t = MarkTransform().combined(100f, 200f)
        perto(PHOTO_EDITOR_MAX_MARK_SCALE, t.scale)
        perto(-160f, t.rotationDegrees)
        perto(PHOTO_EDITOR_MIN_MARK_SCALE, MarkTransform().combined(0.001f, 0f).scale)
        perto(180f, normalizeDegrees(-180f))
    }

    // ---------- editar texto ----------

    @Test
    fun tocarNoTextoAbreAEdicaoComOTextoDele() {
        val m = comMarcas(seta, texto).startTextEdit(1)
        assertEquals(texto, m.editingText)
        assertTrue(m.isTextDialogOpen)
        assertEquals(m, m.startTextEdit(0).copy(editingTextIndex = 1, selectedIndex = 1)) // seta não é texto: nada muda
    }

    @Test
    fun editarTextoTrocaMantendoLugarCorEGiro() {
        val girado = texto.copy(transform = MarkTransform(1.5f, 15f))
        val m = comMarcas(girado).startTextEdit(0).confirmText("  ferrugem  ")
        val t = assertIs<PhotoMark.Text>(m.marks.single())
        assertEquals("ferrugem", t.text)
        assertEquals(girado.center, t.center)
        assertEquals(girado.transform, t.transform)
        assertEquals(girado.color, t.color)
        assertNull(m.editingTextIndex)
        assertEquals("lagarta", (m.undo().marks.single() as PhotoMark.Text).text)
    }

    @Test
    fun editarSemMudarNaoEntraNoHistorico() {
        val m = comMarcas(texto).startTextEdit(0).confirmText("lagarta")
        assertFalse(m.canUndo)
        assertFalse(m.isTextDialogOpen)
    }

    @Test
    fun editarParaEmBrancoTiraOTextoESeDesfaz() {
        val m = comMarcas(seta, texto).startTextEdit(1).confirmText("   ")
        assertEquals(listOf<PhotoMark>(seta), m.marks)
        assertNull(m.selectedIndex)
        assertEquals(listOf(seta, texto), m.undo().marks)
    }

    @Test
    fun cancelarAEdicaoNaoMudaNada() {
        val m = comMarcas(texto).startTextEdit(0).cancelText()
        assertEquals(texto, m.marks.single())
        assertFalse(m.isTextDialogOpen)
    }

    // ---------- excluir ----------

    @Test
    fun soltarNaLixeiraExcluiESeDesfaz() {
        val m = comMarcas(seta, circulo).beginManipulation(0).translateSelected(0f, 0.3f).endManipulation(delete = true)
        assertEquals(listOf<PhotoMark>(circulo), m.marks)
        assertNull(m.selectedIndex)
        assertEquals(listOf(seta, circulo), m.undo().marks) // volta inclusive ao LUGAR de antes do arrasto
    }

    @Test
    fun botaoExcluirMarcaTiraASelecionada() {
        val m = comMarcas(seta, circulo).select(1).deleteSelected()
        assertEquals(listOf<PhotoMark>(seta), m.marks)
        assertEquals(listOf(seta, circulo), m.undo().marks)
        assertEquals(m, m.deleteSelected()) // sem seleção, nada
    }

    // ---------- seleção e paleta ----------

    @Test
    fun corEEspessuraValemParaAMarcaSelecionada() {
        val m = comMarcas(seta).select(0).selectColor(PhotoEditorColor.WHITE).selectWidth(PhotoEditorStrokeWidth.THIN)
        val s = m.marks.single()
        assertEquals(PhotoEditorColor.WHITE, s.color)
        assertEquals(PhotoEditorStrokeWidth.THIN, s.width)
        assertEquals(2, m.undoStack.size)
        // Sem seleção, a paleta só escolhe a próxima marca.
        assertEquals(seta, comMarcas(seta).selectColor(PhotoEditorColor.WHITE).marks.single())
    }

    @Test
    fun desfazerTiraASelecaoETrocarDeFerramentaTambem() {
        val m = comMarcas(seta).beginManipulation(0).translateSelected(0.1f, 0f).endManipulation()
        assertNull(m.undo().selectedIndex)
        assertNull(m.selectTool(PhotoEditorTool.ARROW).selectedIndex)
        assertNull(m.clear().selectedIndex)
    }

    @Test
    fun leitorDeTelaPercorreAsMarcas() {
        val m = comMarcas(seta, circulo, texto)
        assertEquals(2, m.cycleSelection(true).selectedIndex)
        assertEquals(0, m.cycleSelection(true).cycleSelection(true).selectedIndex)
        assertEquals(1, m.select(2).cycleSelection(false).selectedIndex)
        assertEquals(PhotoEditorModel(), PhotoEditorModel().cycleSelection(true))
    }

    // ---------- render com transformação: mesma marca, mesmo lugar e peso na tela e na foto salva ----------

    @Test
    fun transformacaoDaOMesmoResultadoNaTelaENaExportacao() {
        val marca = seta.withTransform(MarkTransform(scale = 1.7f, rotationDegrees = 37f))
        listOf(seta.start, seta.end, p(0.4f, 0.5f)).forEach { ponto ->
            val (tx, ty) = marca.toTransformed(tela.x(ponto), tela.y(ponto), tela, estimateTextMarkBox)
            val (ex, ey) = marca.toTransformed(exportada.x(ponto), exportada.y(ponto), exportada, estimateTextMarkBox)
            // Normalizado pela foto, o ponto girado/ampliado cai no mesmo lugar nas duas resoluções.
            perto(tx / tela.width, ex / exportada.width)
            perto(ty / tela.height, ey / exportada.height)
            // E o caminho inverso (o do toque) devolve o ponto original.
            val (ux, uy) = marca.toUntransformed(tx, ty, tela, estimateTextMarkBox)
            perto(tela.x(ponto), ux, 0.01f)
            perto(tela.y(ponto), uy, 0.01f)
        }
        // O giro é em PIXELS (foto 4:3): a seta girada 90° fica vertical na foto, não deformada.
        val vertical = seta.withTransform(MarkTransform(rotationDegrees = 90f))
        val (x1, y1) = vertical.toTransformed(tela.x(seta.start), tela.y(seta.start), tela, estimateTextMarkBox)
        val (x2, y2) = vertical.toTransformed(tela.x(seta.end), tela.y(seta.end), tela, estimateTextMarkBox)
        perto(x1, x2, 0.01f)
        perto(160f, kotlin.math.abs(y2 - y1), 0.01f) // mesmo comprimento em pixels que tinha deitada
    }

    @Test
    fun transformacaoSobreviveAoFormatoSalvavel() {
        val marcas = listOf(
            seta.withTransform(MarkTransform(2f, -45f)),
            circulo.withTransform(MarkTransform(0.5f, 90f)),
            traco.withTransform(MarkTransform(1.2f, 10f)),
            texto.withTransform(MarkTransform(3f, 180f)),
        )
        assertEquals(marcas, decodeMarks(encodeMarks(marcas)))
        // O formato de antes (sem escala/giro) continua sendo lido.
        val antigo = listOf(listOf(2, 0, 1, 0.1f, 0.2f, 0.3f, 0.4f), listOf(3, 3, 0, 0.5f, 0.5f, "oi"))
        val lidas = decodeMarks(antigo)
        assertEquals(PhotoMark.Arrow(p(0.1f, 0.2f), p(0.3f, 0.4f), PhotoEditorColor.RED, PhotoEditorStrokeWidth.THICK), lidas[0])
        assertEquals(MarkTransform.Identity, lidas[1].transform)
    }

    @Test
    fun construtoresAntigosContinuamValendo() {
        // Quem já cria marcas sem a transformação não muda nada.
        assertTrue(PhotoMark.Circle(p(0f, 0f), p(1f, 1f), PhotoEditorColor.RED, PhotoEditorStrokeWidth.THIN).transform.isIdentity)
        assertTrue(texto.transform.isIdentity)
    }

    @Test
    fun estadoDelegaAsOperacoesDeMarca() {
        val s = PhotoEditorState(comMarcas(seta, texto))
        s.beginManipulation(0)
        s.translateSelected(0.1f, 0f)
        s.transformSelected(2f, 10f)
        s.endManipulation()
        assertEquals(1, s.model.undoStack.size)
        s.startTextEdit(1)
        s.confirmText("praga")
        assertEquals("praga", (s.model.marks[1] as PhotoMark.Text).text)
        s.select(0)
        s.deleteSelected()
        assertEquals(1, s.model.marks.size)
        s.cycleSelection(true)
        assertEquals(0, s.model.selectedIndex)
        s.clearSelection()
        assertNull(s.model.selectedIndex)
        s.select(0)
        s.beginManipulation(0)
        s.translateSelected(0.1f, 0f)
        s.cancelManipulation()
        s.endManipulation(delete = false)
        assertEquals(3, s.model.undoStack.size)
    }
}
