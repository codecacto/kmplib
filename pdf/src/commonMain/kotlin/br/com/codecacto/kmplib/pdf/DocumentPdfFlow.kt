package br.com.codecacto.kmplib.pdf

/**
 * Régua de layout do PDF de documento ([DocumentPdfData]) compartilhada pelos dois renderizadores
 * (Android `PdfDocument` e iOS `UIGraphicsPDFRenderer`) — 2.394.0.
 *
 * Mora aqui o que as duas plataformas TÊM de fazer igual para o *keep-together* funcionar: a medida da
 * altura de cada seção (inclusive as folgas que o renderizador exige antes de começar um bloco), o
 * espaçamento entre seções, a quebra de parágrafo por palavra e a geometria da linha de assinatura.
 * O renderizador da plataforma só desenha; a medida de texto chega por [DocumentTextMeasure].
 *
 * Unidade: pontos (1/72 pol), y crescendo para baixo, como os dois renderizadores.
 */
internal object DocumentPdfFlow {
    /** Espaço padrão antes de cada seção do corpo. */
    const val SECTION_GAP = 14f

    const val ROW_H = 20f
    const val HEADER_ROW_H = 22f

    /** Título de seção: folga exigida antes dele e o avanço que ele ocupa. */
    const val TITLE_NEEDED = 28f
    const val TITLE_ADVANCE = 22f

    const val INFO_ROW_NEEDED = 18f
    const val INFO_ROW_ADVANCE = 16f

    const val CARD_H = 48f
    const val CARD_GAP = 8f
    const val CARDS_PER_ROW = 3

    const val PARAGRAPH_NEEDED = 40f
    const val PARAGRAPH_FIRST_BASELINE = 12f
    const val PARAGRAPH_LINE_HEIGHT = 14f
    const val PARAGRAPH_SIZE = 10.5f

    const val TOTAL_NEEDED = 38f

    /** Linha de assinatura: rótulo e nome (tamanhos e avanço das linhas de base). */
    const val SIGNATURE_LABEL_SIZE = 10f
    const val SIGNATURE_NAME_SIZE = 9.5f
    const val SIGNATURE_TEXT_STEP = 13f
    const val SIGNATURE_BOTTOM_PAD = 5f
    const val SIGNATURE_LINE_WIDTH = 0.8f

    /**
     * Espaço antes de [current], dado o que veio antes ([previous]; `null` = é a primeira do corpo ou do
     * grupo). Espaço explícito ([DocumentSection.Spacer]) substitui o padrão dos dois lados.
     */
    fun gapBefore(previous: DocumentSection?, current: DocumentSection, first: Float): Float = when {
        current is DocumentSection.Spacer -> 0f
        previous is DocumentSection.Spacer -> 0f
        previous == null -> first
        else -> SECTION_GAP
    }

    /**
     * O grupo que precisa de [required] pontos, começando em [y], abre página nova antes? Só quando ele
     * não cabe no que sobra E cabe numa página vazia (senão não há como mantê-lo junto).
     */
    fun keepTogetherBreaksPage(y: Float, required: Float, contentTop: Float, contentBottom: Float): Boolean {
        if (y + required <= contentBottom) return false
        if (y <= contentTop) return false
        return required <= contentBottom - contentTop
    }

    /** O espaço explícito à frente: [Spacer][DocumentSection.Spacer] que estoura a página só vira página nova. */
    fun spacerOverflows(y: Float, heightPt: Float, contentBottom: Float): Boolean = y + heightPt > contentBottom

    /**
     * Quebra [text] em linhas que cabem em [maxWidth]: `\n` força quebra, palavras separadas por espaço
     * em branco; linha vazia é descartada (comportamento histórico do [DocumentSection.Paragraph]).
     */
    fun wrapParagraph(text: String, maxWidth: Float, measure: (String) -> Float): List<String> {
        val lines = ArrayList<String>()
        text.split("\n").forEach { para ->
            var line = ""
            for (w in para.split(WHITESPACE).filter { it.isNotEmpty() }) {
                val candidate = if (line.isEmpty()) w else "$line $w"
                if (measure(candidate) > maxWidth && line.isNotEmpty()) {
                    lines += line
                    line = w
                } else {
                    line = candidate
                }
            }
            if (line.isNotEmpty()) lines += line
        }
        return lines
    }

    private val WHITESPACE = Regex("\\s+")
}

/** Medida da largura de um texto, em pontos, na fonte do renderizador (tamanho, negrito). */
internal fun interface DocumentTextMeasure {
    fun width(text: String, sizePt: Float, bold: Boolean): Float
}

/**
 * Geometria da [DocumentSection.SignatureLine] a partir de [top] (já depois do título, se houver).
 * Os dois renderizadores desenham exatamente isto.
 */
internal data class DocumentSignatureLayout(
    val lineY: Float,
    val lineStartX: Float,
    val lineEndX: Float,
    /** Centro horizontal do rótulo e do nome (o centro da linha). */
    val centerX: Float,
    val label: String,
    val labelBaseline: Float,
    val name: String?,
    val nameBaseline: Float?,
    val bottom: Float,
) {
    companion object {
        fun compute(section: DocumentSection.SignatureLine, top: Float, left: Float, right: Float): DocumentSignatureLayout {
            val usable = right - left
            val width = section.lineWidthPt.coerceAtMost(usable)
            val start = when (section.align) {
                DocumentAlign.START -> left
                DocumentAlign.CENTER -> left + (usable - width) / 2f
                DocumentAlign.END -> right - width
            }
            val lineY = top + section.signingSpacePt
            val labelBaseline = lineY + DocumentPdfFlow.SIGNATURE_TEXT_STEP
            val name = section.name?.takeIf { it.isNotBlank() }
            val nameBaseline = name?.let { labelBaseline + DocumentPdfFlow.SIGNATURE_TEXT_STEP }
            return DocumentSignatureLayout(
                lineY = lineY,
                lineStartX = start,
                lineEndX = start + width,
                centerX = start + width / 2f,
                label = section.label,
                labelBaseline = labelBaseline,
                name = name,
                nameBaseline = nameBaseline,
                bottom = (nameBaseline ?: labelBaseline) + DocumentPdfFlow.SIGNATURE_BOTTOM_PAD,
            )
        }

        /**
         * X onde começa um texto de largura [textWidth] centralizado em [centerX], sem sair de
         * [left]..[right] (texto mais largo que a área encosta na margem esquerda).
         */
        fun centeredStart(textWidth: Float, centerX: Float, left: Float, right: Float): Float =
            (centerX - textWidth / 2f).coerceAtMost(right - textWidth).coerceAtLeast(left)
    }
}

/**
 * Mede quanto espaço livre (em pontos, a partir do y em que a seção começa, sem o espaço antes dela)
 * cada seção precisa para sair INTEIRA sem nenhuma virada de página — inclusive as folgas que o
 * renderizador confere antes de começar um bloco (ex.: o parágrafo exige 40 pt livres mesmo com uma
 * linha só). É o que decide o *keep-together*.
 */
internal class DocumentSectionMeasurer(
    private val left: Float,
    private val right: Float,
    private val measure: DocumentTextMeasure,
) {
    fun required(section: DocumentSection): Float {
        val r = Reach()
        advance(section, r)
        return maxOf(r.y, r.reach)
    }

    private class Reach {
        var y = 0f
        var reach = 0f
        fun need(n: Float) { reach = maxOf(reach, y + n) }
    }

    private fun title(title: String?, r: Reach) {
        if (title.isNullOrBlank()) return
        r.need(DocumentPdfFlow.TITLE_NEEDED)
        r.y += DocumentPdfFlow.TITLE_ADVANCE
    }

    private fun advance(section: DocumentSection, r: Reach) {
        when (section) {
            is DocumentSection.Spacer -> r.y += section.heightPt
            is DocumentSection.Info -> {
                title(section.title, r)
                if (section.rows.isEmpty()) {
                    r.need(DocumentPdfFlow.ROW_H); r.y += DocumentPdfFlow.ROW_H
                } else {
                    section.rows.forEach { _ ->
                        r.need(DocumentPdfFlow.INFO_ROW_NEEDED); r.y += DocumentPdfFlow.INFO_ROW_ADVANCE
                    }
                }
            }
            is DocumentSection.Table -> {
                title(section.title, r)
                r.need(DocumentPdfFlow.HEADER_ROW_H + DocumentPdfFlow.ROW_H)
                r.y += DocumentPdfFlow.HEADER_ROW_H
                if (section.rows.isEmpty()) {
                    r.y += DocumentPdfFlow.ROW_H
                } else {
                    section.rows.forEach { _ -> r.need(DocumentPdfFlow.ROW_H); r.y += DocumentPdfFlow.ROW_H }
                }
            }
            is DocumentSection.Cards -> {
                title(section.title, r)
                if (section.cards.isEmpty()) {
                    r.need(DocumentPdfFlow.ROW_H); r.y += DocumentPdfFlow.ROW_H
                } else {
                    val rows = (section.cards.size + DocumentPdfFlow.CARDS_PER_ROW - 1) / DocumentPdfFlow.CARDS_PER_ROW
                    repeat(rows) {
                        r.need(DocumentPdfFlow.CARD_H + DocumentPdfFlow.CARD_GAP)
                        r.y += DocumentPdfFlow.CARD_H + DocumentPdfFlow.CARD_GAP
                    }
                }
            }
            is DocumentSection.Paragraph -> {
                title(section.title, r)
                r.need(DocumentPdfFlow.PARAGRAPH_NEEDED)
                val lines = DocumentPdfFlow.wrapParagraph(section.text, right - left) {
                    measure.width(it, DocumentPdfFlow.PARAGRAPH_SIZE, false)
                }
                // A última linha de base tem de caber; o y final fica uma entrelinha abaixo dela.
                r.y += DocumentPdfFlow.PARAGRAPH_FIRST_BASELINE + lines.size * DocumentPdfFlow.PARAGRAPH_LINE_HEIGHT
            }
            is DocumentSection.Total -> {
                title(section.title, r)
                r.need(DocumentPdfFlow.TOTAL_NEEDED)
                r.y += DocumentPdfFlow.TOTAL_NEEDED
            }
            is DocumentSection.SignatureLine -> {
                title(section.title, r)
                val layout = DocumentSignatureLayout.compute(section, 0f, left, right)
                r.y += layout.bottom
            }
            is DocumentSection.KeepTogether -> {
                title(section.title, r)
                var previous: DocumentSection? = null
                section.sections.forEach { child ->
                    r.y += DocumentPdfFlow.gapBefore(previous, child, first = 0f)
                    advance(child, r)
                    previous = child
                }
            }
        }
    }
}
