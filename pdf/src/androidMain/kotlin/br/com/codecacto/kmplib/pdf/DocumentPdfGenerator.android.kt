package br.com.codecacto.kmplib.pdf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import br.com.codecacto.kmplib.core.text.shrinkToFit
import java.io.ByteArrayOutputStream

/**
 * Render nativo do PDF de documento estruturado via `android.graphics.pdf.PdfDocument`.
 * Sem dependências externas e sem necessidade de `Context`. A4 a 72dpi (595 × 842 pt).
 *
 * Suporta cabeçalho (logo + empresa + título/subtítulo + metadados chave→valor) e as
 * variantes de [DocumentSection] (Info / Table / Cards / Paragraph / Total), com
 * paginação automática e marca d'água -45° opcional.
 */
class AndroidDocumentPdfGenerator internal constructor(
    private val newPageSink: () -> AndroidPdfPageSink,
) : DocumentPdfGenerator {

    constructor() : this(::PdfDocumentPageSink)

    private companion object {
        const val PAGE_WIDTH = 595
        const val PAGE_HEIGHT = 842
        const val MARGIN = 40f

        const val COLOR_TEXT = 0xFF1A1A1A.toInt()
        const val COLOR_MUTED = 0xFF6B6B6B.toInt()
        const val COLOR_ACCENT = 0xFF0F172A.toInt()
        const val COLOR_LINE = 0xFFDDDDDD.toInt()
        const val COLOR_HEADER_BG = 0xFFF2F4F7.toInt()
        const val COLOR_ZEBRA_BG = 0xFFFAFBFC.toInt()
        const val COLOR_CARD_BG = 0xFFF2F4F7.toInt()
        const val COLOR_TOTAL_BG = 0xFFEFF3F8.toInt()
        const val COLOR_WATERMARK = 0x1F1A1A1A

        const val ROW_H = 20f
        const val HEADER_ROW_H = 22f
        const val CELL_PAD = 6f
    }

    private val left get() = MARGIN
    private val right get() = PAGE_WIDTH - MARGIN

    override fun generate(data: DocumentPdfData): ByteArray {
        val doc = newPageSink()
        val letterhead = prepareAndroidLetterhead(
            data.letterhead, PAGE_WIDTH.toFloat(), PAGE_HEIGHT.toFloat(), MARGIN, COLOR_TEXT, COLOR_LINE,
        )
        val ctx = RenderCtx(doc, data.watermark, data.watermarkText, letterhead)

        ctx.y = drawHeader(ctx.canvas, data, ctx.contentTop, hideCompany = data.letterhead?.replacesDefaultHeader == true && letterhead?.frame?.header != null)

        drawSections(ctx, data.sections, firstGap = DocumentPdfFlow.SECTION_GAP)

        data.footer?.takeIf { it.isNotBlank() }?.let { footer ->
            // Com timbrado, o texto de rodapé do documento vai para dentro da margem inferior, sem a
            // linha: a área acima dela é do conteúdo e do rodapé do timbrado.
            if (letterhead != null) {
                ctx.canvas.drawText(footer, MARGIN, letterhead.frame.documentFooterBaseline, paint(COLOR_MUTED, 9f))
            } else {
                drawFooter(ctx.canvas, footer)
            }
        }

        ctx.finish()
        letterhead?.recycle()

        return doc.toByteArray()
    }

    private inner class RenderCtx(
        val doc: AndroidPdfPageSink,
        val watermark: Boolean,
        val watermarkText: String?,
        val letterhead: AndroidLetterhead?,
    ) {
        /** Primeiro y do conteúdo em toda página (abaixo do cabeçalho do timbrado, se houver). */
        val contentTop: Float = letterhead?.frame?.contentTop ?: MARGIN

        /** Último y do conteúdo em toda página (acima do rodapé do timbrado, se houver). */
        val contentBottom: Float = letterhead?.frame?.contentBottom ?: (PAGE_HEIGHT - MARGIN)

        var pageNum = 1
        var canvas: Canvas = doc.startPage(PAGE_WIDTH, PAGE_HEIGHT, pageNum).also { letterhead?.drawOn(it) }
        var y = contentTop

        /** Garante espaço para [needed] pt; abre nova página se necessário. */
        fun ensureSpace(needed: Float): Boolean {
            if (y <= contentBottom - needed) return false
            newPage()
            return true
        }

        fun newPage() {
            drawWatermarkIfNeeded()
            doc.finishPage()
            pageNum++
            canvas = doc.startPage(PAGE_WIDTH, PAGE_HEIGHT, pageNum)
            letterhead?.drawOn(canvas)
            y = contentTop
        }

        fun finish() {
            drawWatermarkIfNeeded()
            doc.finishPage()
        }

        private fun drawWatermarkIfNeeded() {
            if (watermark && !watermarkText.isNullOrBlank()) drawWatermark(canvas, watermarkText)
        }
    }

    // --- Paints --------------------------------------------------------------

    private fun paint(color: Int, size: Float, bold: Boolean = false) = Paint().apply {
        isAntiAlias = true
        this.color = color
        textSize = size
        typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
    }

    // --- Header --------------------------------------------------------------

    private fun drawHeader(canvas: Canvas, data: DocumentPdfData, top: Float, hideCompany: Boolean): Float {
        if (hideCompany) return drawTitleOnlyHeader(canvas, data, top)
        var textX = MARGIN
        var y = top

        val logo = data.company.logoBytes?.let { decodeScaled(it, maxSize = 64) }
        if (logo != null) {
            canvas.drawBitmap(logo, MARGIN, top, null)
            textX = MARGIN + logo.width + 14f
        }

        y += 16f
        canvas.drawText(data.company.name, textX, y, paint(COLOR_TEXT, 18f, bold = true))
        listOfNotNull(data.company.phone, data.company.email, data.company.address).forEach { line ->
            y += 14f
            canvas.drawText(line, textX, y, paint(COLOR_MUTED, 10f))
        }

        val titlePaint = paint(COLOR_ACCENT, 16f, bold = true).apply { textAlign = Paint.Align.RIGHT }
        val mutedRight = paint(COLOR_MUTED, 10f).apply { textAlign = Paint.Align.RIGHT }
        var ry = top + 16f
        canvas.drawText(data.title, right, ry, titlePaint)
        data.subtitle?.takeIf { it.isNotBlank() }?.let {
            ry += 14f
            canvas.drawText(it, right, ry, mutedRight)
        }

        var bottom = maxOf(y, ry) + 12f
        canvas.drawLine(MARGIN, bottom, right, bottom, linePaint(1f))
        bottom += 6f

        if (data.headerInfo.isNotEmpty()) {
            bottom += 8f
            data.headerInfo.forEach { row ->
                canvas.drawText(row.label, left, bottom + 11f, paint(COLOR_MUTED, 9f, bold = true))
                canvas.drawText(row.value, left + 130f, bottom + 11f, paint(COLOR_TEXT, 10f))
                bottom += 16f
            }
        }
        return bottom
    }

    /**
     * Cabeçalho quando o timbrado substitui o bloco da empresa: só título, subtítulo e metadados,
     * alinhados à esquerda.
     */
    private fun drawTitleOnlyHeader(canvas: Canvas, data: DocumentPdfData, top: Float): Float {
        var y = top + 16f
        canvas.drawText(data.title, MARGIN, y, paint(COLOR_ACCENT, 16f, bold = true))
        data.subtitle?.takeIf { it.isNotBlank() }?.let {
            y += 14f
            canvas.drawText(it, MARGIN, y, paint(COLOR_MUTED, 10f))
        }
        var bottom = y + 10f
        if (data.headerInfo.isNotEmpty()) {
            bottom += 4f
            data.headerInfo.forEach { row ->
                canvas.drawText(row.label, left, bottom + 11f, paint(COLOR_MUTED, 9f, bold = true))
                canvas.drawText(row.value, left + 130f, bottom + 11f, paint(COLOR_TEXT, 10f))
                bottom += 16f
            }
        }
        return bottom
    }

    // --- Sections ------------------------------------------------------------

    /** Mede as seções com a MESMA fonte do desenho — é o que decide o keep-together. */
    private val measurer = DocumentSectionMeasurer(MARGIN, PAGE_WIDTH - MARGIN) { text, size, bold ->
        paint(COLOR_TEXT, size, bold).measureText(text)
    }

    private fun drawSections(ctx: RenderCtx, sections: List<DocumentSection>, firstGap: Float) {
        var previous: DocumentSection? = null
        sections.forEach { section ->
            ctx.y += DocumentPdfFlow.gapBefore(previous, section, firstGap)
            when (section) {
                is DocumentSection.Info -> drawInfoSection(ctx, section)
                is DocumentSection.Table -> drawTableSection(ctx, section)
                is DocumentSection.Cards -> drawCardsSection(ctx, section)
                is DocumentSection.Paragraph -> drawParagraphSection(ctx, section)
                is DocumentSection.Total -> drawTotalSection(ctx, section)
                is DocumentSection.Spacer -> drawSpacer(ctx, section)
                is DocumentSection.KeepTogether -> drawKeepTogether(ctx, section)
                is DocumentSection.SignatureLine -> drawSignatureLine(ctx, section)
            }
            previous = section
        }
    }

    private fun keepTogether(ctx: RenderCtx, section: DocumentSection) {
        val required = measurer.required(section)
        if (DocumentPdfFlow.keepTogetherBreaksPage(ctx.y, required, ctx.contentTop, ctx.contentBottom)) ctx.newPage()
    }

    private fun drawSpacer(ctx: RenderCtx, section: DocumentSection.Spacer) {
        if (DocumentPdfFlow.spacerOverflows(ctx.y, section.heightPt, ctx.contentBottom)) ctx.newPage()
        else ctx.y += section.heightPt
    }

    private fun drawKeepTogether(ctx: RenderCtx, section: DocumentSection.KeepTogether) {
        keepTogether(ctx, section)
        drawSectionTitle(ctx, section.title)
        drawSections(ctx, section.sections, firstGap = 0f)
    }

    private fun drawSignatureLine(ctx: RenderCtx, section: DocumentSection.SignatureLine) {
        keepTogether(ctx, section)
        drawSectionTitle(ctx, section.title)
        val layout = DocumentSignatureLayout.compute(section, ctx.y, left, right)
        ctx.canvas.drawLine(
            layout.lineStartX, layout.lineY, layout.lineEndX, layout.lineY,
            Paint().apply { color = COLOR_TEXT; strokeWidth = DocumentPdfFlow.SIGNATURE_LINE_WIDTH },
        )
        // O rótulo é a âncora de quem carimba a assinatura: TEXTO inteiro, nunca cortado.
        val labelPaint = paint(COLOR_TEXT, DocumentPdfFlow.SIGNATURE_LABEL_SIZE)
        val labelX = DocumentSignatureLayout.centeredStart(labelPaint.measureText(layout.label), layout.centerX, left, right)
        ctx.canvas.drawText(layout.label, labelX, layout.labelBaseline, labelPaint)
        if (layout.name != null && layout.nameBaseline != null) {
            val namePaint = paint(COLOR_MUTED, DocumentPdfFlow.SIGNATURE_NAME_SIZE)
            val name = truncate(layout.name, right - left, namePaint)
            val nameX = DocumentSignatureLayout.centeredStart(namePaint.measureText(name), layout.centerX, left, right)
            ctx.canvas.drawText(name, nameX, layout.nameBaseline, namePaint)
        }
        ctx.y = layout.bottom
    }

    private fun drawSectionTitle(ctx: RenderCtx, title: String?) {
        title?.takeIf { it.isNotBlank() }?.let {
            ctx.ensureSpace(28f)
            ctx.y += 4f
            ctx.canvas.drawText(it.uppercase(), left, ctx.y + 10f, paint(COLOR_ACCENT, 11f, bold = true))
            ctx.y += 18f
        }
    }

    private fun drawInfoSection(ctx: RenderCtx, section: DocumentSection.Info) {
        drawSectionTitle(ctx, section.title)
        if (section.rows.isEmpty()) {
            ctx.ensureSpace(ROW_H)
            ctx.canvas.drawText(section.emptyText, left, ctx.y + 12f, paint(COLOR_MUTED, 10f))
            ctx.y += ROW_H
            return
        }
        section.rows.forEach { row ->
            ctx.ensureSpace(18f)
            ctx.canvas.drawText(row.label, left, ctx.y + 11f, paint(COLOR_MUTED, 9f, bold = true))
            ctx.canvas.drawText(row.value, left + 150f, ctx.y + 11f, paint(COLOR_TEXT, 10f))
            ctx.y += 16f
        }
    }

    private fun drawTableSection(ctx: RenderCtx, section: DocumentSection.Table) {
        drawSectionTitle(ctx, section.title)
        val bounds = columnBounds(section.columns)
        ctx.ensureSpace(HEADER_ROW_H + ROW_H)
        ctx.y = drawTableHeader(ctx.canvas, section.columns, bounds, ctx.y)

        if (section.rows.isEmpty()) {
            ctx.canvas.drawText(section.emptyText, left + CELL_PAD, ctx.y + 14f, paint(COLOR_MUTED, 10f))
            ctx.y += ROW_H
            return
        }
        section.rows.forEachIndexed { index, row ->
            if (ctx.ensureSpace(ROW_H)) {
                ctx.y = drawTableHeader(ctx.canvas, section.columns, bounds, ctx.y)
            }
            ctx.y = drawTableRow(ctx.canvas, section.columns, bounds, row, ctx.y, zebra = index % 2 == 1)
        }
    }

    private fun drawCardsSection(ctx: RenderCtx, section: DocumentSection.Cards) {
        drawSectionTitle(ctx, section.title)
        if (section.cards.isEmpty()) {
            ctx.ensureSpace(ROW_H)
            ctx.canvas.drawText(section.emptyText, left, ctx.y + 12f, paint(COLOR_MUTED, 10f))
            ctx.y += ROW_H
            return
        }
        val cardH = 48f
        val gap = 8f
        val perRow = 3
        var i = 0
        while (i < section.cards.size) {
            ctx.ensureSpace(cardH + gap)
            val rowCards = section.cards.subList(i, minOf(i + perRow, section.cards.size))
            val cardW = (right - left - gap * (perRow - 1)) / perRow
            rowCards.forEachIndexed { idx, card ->
                val x = left + idx * (cardW + gap)
                ctx.canvas.drawRect(x, ctx.y, x + cardW, ctx.y + cardH, Paint().apply { color = COLOR_CARD_BG })
                ctx.canvas.drawText(card.label, x + 8f, ctx.y + 16f, paint(COLOR_MUTED, 9f, bold = true))
                ctx.canvas.drawText(card.value, x + 8f, ctx.y + 38f, paint(COLOR_TEXT, 16f, bold = true))
            }
            ctx.y += cardH + gap
            i += perRow
        }
    }

    private fun drawParagraphSection(ctx: RenderCtx, section: DocumentSection.Paragraph) {
        drawSectionTitle(ctx, section.title)
        ctx.ensureSpace(DocumentPdfFlow.PARAGRAPH_NEEDED)
        ctx.y = drawWrappedText(
            ctx, section.text, left, ctx.y + DocumentPdfFlow.PARAGRAPH_FIRST_BASELINE, right,
            paint(COLOR_TEXT, DocumentPdfFlow.PARAGRAPH_SIZE), DocumentPdfFlow.PARAGRAPH_LINE_HEIGHT,
        )
    }

    private fun drawTotalSection(ctx: RenderCtx, section: DocumentSection.Total) {
        drawSectionTitle(ctx, section.title)
        ctx.ensureSpace(38f)
        val boxTop = ctx.y + 4f
        val boxH = 30f
        ctx.canvas.drawRect(left, boxTop, right, boxTop + boxH, Paint().apply { color = COLOR_TOTAL_BG })
        ctx.canvas.drawText(section.label.uppercase(), left + 10f, boxTop + 20f, paint(COLOR_MUTED, 10f, bold = true))
        val valuePaint = paint(COLOR_ACCENT, 16f, bold = true).apply { textAlign = Paint.Align.RIGHT }
        ctx.canvas.drawText(section.value, right - 10f, boxTop + 21f, valuePaint)
        ctx.y = boxTop + boxH + 4f
    }

    // --- Table primitives ----------------------------------------------------

    private data class ColBound(val xStart: Float, val xEnd: Float, val align: DocumentAlign)

    private fun columnBounds(columns: List<DocumentColumn>): List<ColBound> {
        if (columns.isEmpty()) return emptyList()
        val usable = right - left
        val totalWeight = columns.sumOf { it.weight.coerceAtLeast(0.0001f).toDouble() }.toFloat()
        val result = ArrayList<ColBound>(columns.size)
        var x = left
        for (col in columns) {
            val w = usable * (col.weight.coerceAtLeast(0.0001f) / totalWeight)
            result.add(ColBound(x, x + w, col.align))
            x += w
        }
        return result
    }

    private fun drawTableHeader(canvas: Canvas, columns: List<DocumentColumn>, bounds: List<ColBound>, top: Float): Float {
        canvas.drawRect(left, top, right, top + HEADER_ROW_H, Paint().apply { color = COLOR_HEADER_BG })
        val baseline = top + 15f
        columns.forEachIndexed { i, col ->
            drawAligned(canvas, col.label, bounds[i], baseline, paint(COLOR_MUTED, 9f, bold = true))
        }
        val y = top + HEADER_ROW_H
        canvas.drawLine(left, y, right, y, linePaint(1f))
        return y
    }

    private fun drawTableRow(
        canvas: Canvas,
        columns: List<DocumentColumn>,
        bounds: List<ColBound>,
        row: DocumentRow,
        top: Float,
        zebra: Boolean,
    ): Float {
        if (zebra) canvas.drawRect(left, top, right, top + ROW_H, Paint().apply { color = COLOR_ZEBRA_BG })
        val baseline = top + 14f
        val cellPaint = paint(COLOR_TEXT, 10f)
        columns.indices.forEach { i ->
            val cb = bounds[i]
            val raw = row.cells.getOrNull(i).orEmpty()
            val maxW = (cb.xEnd - cb.xStart) - 2 * CELL_PAD
            drawAligned(canvas, truncate(raw, maxW, cellPaint), cb, baseline, cellPaint)
        }
        val y = top + ROW_H
        canvas.drawLine(left, y, right, y, linePaint(0.5f))
        return y
    }

    private fun drawAligned(canvas: Canvas, text: String, cb: ColBound, baseline: Float, paint: Paint) {
        when (cb.align) {
            DocumentAlign.START -> {
                paint.textAlign = Paint.Align.LEFT
                canvas.drawText(text, cb.xStart + CELL_PAD, baseline, paint)
            }
            DocumentAlign.CENTER -> {
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(text, (cb.xStart + cb.xEnd) / 2f, baseline, paint)
            }
            DocumentAlign.END -> {
                paint.textAlign = Paint.Align.RIGHT
                canvas.drawText(text, cb.xEnd - CELL_PAD, baseline, paint)
            }
        }
    }

    // --- Footer / watermark / helpers ---------------------------------------

    private fun drawFooter(canvas: Canvas, footer: String) {
        val y = PAGE_HEIGHT - MARGIN + 8f
        canvas.drawLine(MARGIN, y - 16f, right, y - 16f, linePaint(1f))
        canvas.drawText(footer, MARGIN, y, paint(COLOR_MUTED, 9f))
    }

    private fun drawWatermark(canvas: Canvas, text: String) {
        val p = paint(COLOR_WATERMARK, 54f, bold = true).apply { textAlign = Paint.Align.CENTER }
        canvas.save()
        canvas.rotate(-45f, PAGE_WIDTH / 2f, PAGE_HEIGHT / 2f)
        canvas.drawText(text, PAGE_WIDTH / 2f, PAGE_HEIGHT / 2f, p)
        canvas.restore()
    }

    private fun linePaint(width: Float) = Paint().apply { color = COLOR_LINE; strokeWidth = width }

    private fun decodeScaled(bytes: ByteArray, maxSize: Int): Bitmap? {
        val src = try {
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (e: Exception) {
            null
        } ?: return null
        val ratio = maxSize.toFloat() / maxOf(src.width, src.height)
        if (ratio >= 1f) return src
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, w, h, true)
    }

    private fun truncate(text: String, maxWidth: Float, paint: Paint): String {
        if (maxWidth <= 0f) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val end = text.shrinkToFit { e -> paint.measureText(text.substring(0, e) + ellipsis) <= maxWidth }
        return text.substring(0, end).trimEnd() + ellipsis
    }

    /**
     * Parágrafo com quebra por palavra que PAGINA: linha que passaria do fim da área do conteúdo
     * abre página nova (até a 2.376.0 seguia desenhando por baixo do rodapé e fora da folha).
     */
    private fun drawWrappedText(ctx: RenderCtx, text: String, x: Float, top: Float, rightX: Float, paint: Paint, lineHeight: Float): Float {
        paint.textAlign = Paint.Align.LEFT
        val maxW = rightX - x
        var y = top
        fun drawLine(line: String) {
            if (y > ctx.contentBottom) {
                ctx.newPage()
                y = ctx.y + lineHeight - 2f
            }
            ctx.canvas.drawText(line, x, y, paint)
        }
        // A quebra é a régua comum (`DocumentPdfFlow.wrapParagraph`) — a mesma que mede o keep-together.
        DocumentPdfFlow.wrapParagraph(text, maxW) { paint.measureText(it) }.forEach { line ->
            drawLine(line)
            y += lineHeight
        }
        return y
    }
}

/**
 * Destino das páginas do [AndroidDocumentPdfGenerator] (2.395.0). Em produção é o `PdfDocument` do
 * sistema ([PdfDocumentPageSink]); o teste de JVM troca por um que grava cada chamada de desenho — o
 * backend PDF do Skia não existe fora do aparelho (nem no Robolectric), e é a sequência de desenho que
 * decide se o rótulo-âncora sai como um texto inteiro e na mesma página do espaço de assinatura.
 */
internal interface AndroidPdfPageSink {
    /** Abre a página [number] (1-based) e devolve o canvas dela, em pontos. */
    fun startPage(width: Int, height: Int, number: Int): Canvas

    /** Fecha a página aberta. */
    fun finishPage()

    /** Serializa o documento e libera os recursos. */
    fun toByteArray(): ByteArray
}

/** O caminho de produção: `android.graphics.pdf.PdfDocument`. */
internal class PdfDocumentPageSink : AndroidPdfPageSink {
    private val doc = PdfDocument()
    private var page: PdfDocument.Page? = null

    override fun startPage(width: Int, height: Int, number: Int): Canvas {
        val started = doc.startPage(PdfDocument.PageInfo.Builder(width, height, number).create())
        page = started
        return started.canvas
    }

    override fun finishPage() {
        page?.let { doc.finishPage(it) }
        page = null
    }

    override fun toByteArray(): ByteArray {
        val out = ByteArrayOutputStream()
        try {
            doc.writeTo(out)
        } finally {
            doc.close()
        }
        return out.toByteArray()
    }
}

actual fun createDocumentPdfGenerator(): DocumentPdfGenerator = AndroidDocumentPdfGenerator()
