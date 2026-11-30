package br.com.codecacto.kmplib.imageeditor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class PhotoEditorViewportAndStateTest {

    private fun perto(esperado: Float, real: Float, tol: Float = 0.001f) =
        assertTrue(abs(esperado - real) <= tol, "esperado $esperado, veio $real")

    // Foto 4:3 (2000×1500) numa área 1000×1000: encaixa em 1000×750, com 125 de folga em cima e embaixo.
    private val base = PhotoEditorViewport(1000f, 1000f, 2000f, 1500f)

    @Test
    fun fotoEncaixaInteiraECentrada() {
        perto(1000f, base.fittedWidth)
        perto(750f, base.fittedHeight)
        perto(0f, base.fittedLeft)
        perto(125f, base.fittedTop)
    }

    @Test
    fun toqueViraPontoNormalizado() {
        val c = base.toImage(500f, 500f)
        perto(0.5f, c.x)
        perto(0.5f, c.y)
        val canto = base.toImage(0f, 125f)
        perto(0f, canto.x)
        perto(0f, canto.y)
        assertTrue(base.toImage(500f, 50f).y < 0f) // na faixa preta acima da foto
    }

    @Test
    fun toScreenEOInversoDeToImageComZoomEPan() {
        val v = base.transformed(2f, 300f, 400f, 30f, -20f)
        val p = MarkPoint(0.37f, 0.61f)
        val (x, y) = v.toScreen(p)
        val volta = v.toImage(x, y)
        perto(p.x, volta.x)
        perto(p.y, volta.y)
    }

    @Test
    fun pincaMantemOPontoSobOsDedos() {
        val antes = base.toImage(300f, 400f)
        val v = base.transformed(2f, 300f, 400f, 0f, 0f)
        perto(2f, v.zoom)
        val depois = v.toImage(300f, 400f)
        perto(antes.x, depois.x)
        perto(antes.y, depois.y)
    }

    @Test
    fun zoomFicaEntreUmECinco() {
        perto(1f, base.transformed(0.2f, 500f, 500f, 0f, 0f).zoom)
        perto(PHOTO_EDITOR_MAX_ZOOM, base.transformed(50f, 500f, 500f, 0f, 0f).zoom)
    }

    @Test
    fun semZoomNaoArrasta() {
        val v = base.transformed(1f, 500f, 500f, 300f, 300f)
        perto(0f, v.panX)
        perto(0f, v.panY)
    }

    @Test
    fun arrastoAmpliadoParaNaBordaDaFoto() {
        val v = base.transformed(2f, 500f, 500f, 0f, 0f).transformed(1f, 500f, 500f, 5000f, 5000f)
        perto(500f, v.panX) // (1000*2 - 1000)/2
        perto(250f, v.panY) // (750*2 - 1000)/2
        val zerado = v.reset()
        perto(1f, zerado.zoom)
        perto(0f, zerado.panX)
    }

    @Test
    fun areaVaziaNaoQuebra() {
        val v = PhotoEditorViewport(0f, 0f, 0f, 0f)
        assertEquals(MarkPoint(0f, 0f), v.toImage(10f, 10f))
    }

    @Test
    fun estadoDelegaAoModeloEAoViewport() {
        val s = PhotoEditorState()
        s.onLayout(1000f, 1000f, 2000f, 1500f)
        s.selectTool(PhotoEditorTool.ARROW)
        s.selectColor(PhotoEditorColor.BLACK)
        s.selectWidth(PhotoEditorStrokeWidth.THIN)
        s.beginStroke(MarkPoint(0.1f, 0.1f))
        s.extendStroke(MarkPoint(0.5f, 0.5f))
        s.endStroke()
        assertTrue(s.hasMarks)
        s.undo()
        assertFalse(s.hasMarks)
        s.redo()
        assertTrue(s.hasMarks)
        s.selectTool(PhotoEditorTool.TEXT)
        s.tapAt(MarkPoint(0.5f, 0.5f))
        s.confirmText("ferrugem")
        assertEquals(2, s.model.marks.size)
        s.tapAt(MarkPoint(0.2f, 0.2f))
        s.cancelText()
        s.beginStroke(MarkPoint(0.2f, 0.2f))
        s.cancelStroke()
        s.clear()
        assertFalse(s.hasMarks)

        s.transform(3f, 500f, 500f, 0f, 0f)
        perto(3f, s.viewport.zoom)
        s.onLayout(800f, 1200f, 2000f, 1500f) // girou: mesma foto, outra área
        perto(3f, s.viewport.zoom)
        perto(800f, s.viewport.canvasWidth)
        s.onLayout(800f, 1200f, 1000f, 1000f) // outra foto: enquadramento zera
        perto(1f, s.viewport.zoom)
        s.transform(2f, 400f, 600f, 0f, 0f)
        s.resetZoom()
        perto(1f, s.viewport.zoom)
    }

    @Test
    fun marcasSobrevivemAoFormatoSalvavel() {
        val marcas = listOf(
            PhotoMark.Freehand(listOf(MarkPoint(0.1f, 0.2f), MarkPoint(0.3f, 0.4f)), PhotoEditorColor.RED, PhotoEditorStrokeWidth.THICK),
            PhotoMark.Circle(MarkPoint(0.1f, 0.1f), MarkPoint(0.5f, 0.5f), PhotoEditorColor.YELLOW, PhotoEditorStrokeWidth.THIN),
            PhotoMark.Arrow(MarkPoint(0.9f, 0.9f), MarkPoint(0.6f, 0.4f), PhotoEditorColor.WHITE, PhotoEditorStrokeWidth.THICK),
            PhotoMark.Text(MarkPoint(0.5f, 0.8f), "lagarta", PhotoEditorColor.BLACK, PhotoEditorStrokeWidth.THIN),
        )
        assertEquals(marcas, decodeMarks(encodeMarks(marcas)))
    }

    @Test
    fun formatoSalvavelIgnoraLixo() {
        val lixo = listOf("x", listOf(9, 0, 0), listOf(0, 99, 0, 0.1f, 0.1f), listOf(1, 0, 0, 0.1f), listOf(3, 0, 0, 0.1f, 0.1f), listOf(0, 0, 0))
        assertTrue(decodeMarks(lixo).isEmpty())
    }

    @Test
    fun saverRestauraFerramentaCorEMarcas() {
        val s = PhotoEditorState(PhotoEditorModel(tool = PhotoEditorTool.CIRCLE, color = PhotoEditorColor.YELLOW, width = PhotoEditorStrokeWidth.THIN))
        s.beginStroke(MarkPoint(0.1f, 0.1f))
        s.extendStroke(MarkPoint(0.4f, 0.4f))
        s.endStroke()
        val salvo = with(PhotoEditorState.Saver) { androidx.compose.runtime.saveable.SaverScope { true }.save(s) }!!
        val volta = PhotoEditorState.Saver.restore(salvo)!!
        assertEquals(PhotoEditorTool.CIRCLE, volta.model.tool)
        assertEquals(PhotoEditorColor.YELLOW, volta.model.color)
        assertEquals(PhotoEditorStrokeWidth.THIN, volta.model.width)
        assertIs<PhotoMark.Circle>(volta.model.marks.single())
    }

    @Test
    fun medidaDeSaidaMantemOriginalAteOTeto() {
        assertEquals(IntSize(2048, 1536), photoEditorOutputSize(2048, 1536, 4096))
        assertEquals(IntSize(4096, 3072), photoEditorOutputSize(8000, 6000, 4096))
        assertEquals(IntSize(1536, 2048), photoEditorOutputSize(3072, 4096, 2048))
    }

    @Test
    fun pontaDaSetaTemAsDuasPernasAtrasDaPonta() {
        val (a, b) = arrowHead(Offset(0f, 0f), Offset(100f, 0f), headLength = 20f)
        assertTrue(a.x < 100f && b.x < 100f)
        assertTrue(a.y * b.y < 0f) // uma de cada lado
        perto(20f, hypot(100f - a.x, a.y), 0.01f)
        // Seta curta: a ponta não passa de 45% da haste.
        val (c, _) = arrowHead(Offset(0f, 0f), Offset(10f, 0f), headLength = 20f)
        perto(4.5f, hypot(10f - c.x, c.y), 0.01f)
    }

    @Test
    fun fonteDeBytesLeOsBytes() {
        val b = byteArrayOf(1, 2, 3)
        assertEquals(b.toList(), PhotoEditorSource.Bytes(b).readBytesOrNull()!!.toList())
        assertFalse(PhotoEditorSource.Bytes(b).toString().contains("[1"))
        assertFalse(PhotoEditorSource.File("/x/segredo.jpg").toString().contains("segredo"))
    }

    @Test
    fun tagsEstaveis() {
        assertEquals("editor-foto-ferramenta-riscar", PhotoEditorTestTags.tool(PhotoEditorTool.DRAW))
        assertEquals("editor-foto-ferramenta-circulo", PhotoEditorTestTags.tool(PhotoEditorTool.CIRCLE))
        assertEquals("editor-foto-ferramenta-seta", PhotoEditorTestTags.tool(PhotoEditorTool.ARROW))
        assertEquals("editor-foto-ferramenta-texto", PhotoEditorTestTags.tool(PhotoEditorTool.TEXT))
        assertEquals(
            listOf("editor-foto-cor-vermelho", "editor-foto-cor-amarelo", "editor-foto-cor-branco", "editor-foto-cor-preto"),
            PhotoEditorColor.entries.map(PhotoEditorTestTags::color),
        )
        assertEquals("editor-foto-espessura-fina", PhotoEditorTestTags.width(PhotoEditorStrokeWidth.THIN))
        assertEquals("editor-foto-espessura-grossa", PhotoEditorTestTags.width(PhotoEditorStrokeWidth.THICK))
    }
}
