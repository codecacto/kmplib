package br.com.codecacto.kmplib.core.text

/*
 * Texto de usuário com EMOJI — cortar sem partir (2.397.0).
 *
 * Toda `String` do Kotlin é UTF-16: um emoji como 📸 (U+1F4F8) ocupa DOIS `Char` (um par de
 * surrogates), e emojis compostos ocupam muito mais — 👨‍👩‍👧 são 5 code points e 8 `Char`
 * (homem + ZWJ + mulher + ZWJ + menina), 🇧🇷 são 2 code points (indicadores regionais), 👍🏽 são
 * o emoji + o modificador de tom de pele. `take(n)`, `substring`, `first()` e `[0]` contam `Char`:
 * cortar no meio de um par deixa um SURROGATE SOLTO, que não é texto válido — vira "�" na tela, é
 * recusado por banco/JSON estrito no servidor, e derrubou o FotuNex por 8 h em 15/dez/2026 (as
 * iniciais de "Seba Junior 📸" cortaram o emoji ao meio).
 *
 * Aqui mora o corte SEGURO, em `commonMain` (sem API só-JVM): por code point no mínimo, e por
 * **agrupamento de grafemas** — o "caractere que a pessoa vê" — segundo uma versão enxuta do
 * UAX #29 (Unicode Text Segmentation): marcas combinantes, seletores de variação, ZWJ + emoji,
 * modificador de tom de pele, pares de bandeira, tags (bandeiras de subdivisão), keycap e jamo do
 * hangul. Não cobre "Prepend" (raro: alguns sinais índicos), e um surrogate solto que já veio no
 * texto vira um agrupamento próprio — cortar ao redor dele é sempre seguro.
 *
 * Regra prática: limite de tamanho de campo/servidor (que conta `Char`) → [takeSafe]/[truncateSafe];
 * limite "visual" (N caracteres que a pessoa vê) → [takeGraphemes]; inicial de nome → [firstLetterOrDigit]
 * (ou `initialsOf`, do `core.format`).
 */

private const val ZWJ = 0x200D
private const val ZWNJ = 0x200C

/** Code point que começa em [index]; surrogate solto devolve o próprio `Char` (U+D800..U+DFFF). */
internal fun String.codePointAtSafe(index: Int): Int {
    val high = this[index]
    if (high.isHighSurrogate() && index + 1 < length) {
        val low = this[index + 1]
        if (low.isLowSurrogate()) {
            return ((high.code - 0xD800) shl 10) + (low.code - 0xDC00) + 0x10000
        }
    }
    return high.code
}

/** Quantos `Char` o code point [cp] ocupa em UTF-16. */
internal fun charCountOf(cp: Int): Int = if (cp >= 0x10000) 2 else 1

private fun isSurrogateCode(cp: Int): Boolean = cp in 0xD800..0xDFFF

private fun isControl(cp: Int): Boolean =
    cp < 0x20 || cp in 0x7F..0x9F || cp == 0x2028 || cp == 0x2029 || isSurrogateCode(cp)

private fun isRegionalIndicator(cp: Int): Boolean = cp in 0x1F1E6..0x1F1FF

private fun isExtend(cp: Int): Boolean {
    if (cp == ZWNJ) return true
    if (cp in 0xFE00..0xFE0F) return true // seletores de variação (FE0F = "apresentação emoji")
    if (cp in 0x1F3FB..0x1F3FF) return true // tom de pele (Fitzpatrick)
    if (cp in 0xE0020..0xE007F) return true // tags (bandeira da Inglaterra, Escócia…)
    if (cp in 0xE0100..0xE01EF) return true // seletores de variação suplementares
    if (cp == 0xFF9E || cp == 0xFF9F) return true // marcas de sonorização do katakana de meia largura
    if (cp in 0x1D165..0x1D169 || cp in 0x1D16D..0x1D172) return true
    if (cp < 0x10000 && !isSurrogateCode(cp)) {
        val cat = cp.toChar().category
        return cat == CharCategory.NON_SPACING_MARK ||
            cat == CharCategory.ENCLOSING_MARK || // 20E3 = keycap (1️⃣)
            cat == CharCategory.COMBINING_SPACING_MARK
    }
    return false
}

/** Pictográfico estendido (aproximação por blocos) — o que um ZWJ pode emendar. */
private fun isPictographic(cp: Int): Boolean =
    cp == 0x00A9 || cp == 0x00AE || cp == 0x203C || cp == 0x2049 ||
        cp in 0x2100..0x2BFF || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299 ||
        cp in 0x1F000..0x1FAFF || cp in 0x1FC00..0x1FFFD

private fun isHangulL(cp: Int) = cp in 0x1100..0x115F || cp in 0xA960..0xA97C
private fun isHangulV(cp: Int) = cp in 0x1160..0x11A7 || cp in 0xD7B0..0xD7C6
private fun isHangulT(cp: Int) = cp in 0x11A8..0x11FF || cp in 0xD7CB..0xD7FB
private fun isHangulSyllable(cp: Int) = cp in 0xAC00..0xD7A3
private fun isHangulLV(cp: Int) = isHangulSyllable(cp) && (cp - 0xAC00) % 28 == 0
private fun isHangulLVT(cp: Int) = isHangulSyllable(cp) && (cp - 0xAC00) % 28 != 0

/**
 * Fim (exclusivo) do agrupamento de grafemas que começa em [start] — `graphemeEnd(0)` é o tamanho, em
 * `Char`, do primeiro caractere visível. [start] deve ser uma fronteira (0 ou um fim anterior).
 */
fun String.graphemeEnd(start: Int): Int {
    val n = length
    if (start >= n) return n
    var i = start
    val cp0 = codePointAtSafe(i)
    i += charCountOf(cp0)
    if (cp0 == '\r'.code && i < n && this[i] == '\n') return i + 1
    if (isControl(cp0)) return i
    var prev = cp0
    var regional = if (isRegionalIndicator(cp0)) 1 else 0
    while (i < n) {
        val cp = codePointAtSafe(i)
        val join = when {
            isControl(cp) -> false
            cp == ZWJ || isExtend(cp) -> true
            prev == ZWJ -> isPictographic(cp)
            isRegionalIndicator(prev) && isRegionalIndicator(cp) -> regional % 2 == 1
            isHangulL(prev) -> isHangulL(cp) || isHangulV(cp) || isHangulSyllable(cp)
            isHangulV(prev) || isHangulLV(prev) -> isHangulV(cp) || isHangulT(cp)
            isHangulT(prev) || isHangulLVT(prev) -> isHangulT(cp)
            else -> false
        }
        if (!join) break
        if (isRegionalIndicator(cp)) regional++
        prev = cp
        i += charCountOf(cp)
    }
    return i
}

/**
 * Todas as fronteiras de grafema do texto, em índices de `Char`, de `0` até `length` inclusive
 * ("ab" → `[0, 1, 2]`; "a📸" → `[0, 1, 3]`). Use quando for cortar várias vezes o mesmo texto
 * (laço de medir e encolher), em vez de recalcular a cada passo.
 */
fun String.graphemeBoundaries(): IntArray {
    val out = ArrayList<Int>(length + 1)
    var pos = 0
    out.add(0)
    while (pos < length) {
        pos = graphemeEnd(pos)
        out.add(pos)
    }
    return out.toIntArray()
}

/**
 * Maior fronteira de grafema `<= index` — o ponto mais à direita onde dá para cortar sem partir
 * emoji, acento combinante ou bandeira. `index <= 0` → 0; `index >= length` → `length`.
 */
fun String.graphemeBoundaryAtOrBefore(index: Int): Int {
    if (index <= 0) return 0
    if (index >= length) return length
    var pos = 0
    while (true) {
        val end = graphemeEnd(pos)
        if (end > index) return pos
        pos = end
    }
}

/** O texto quebrado em grafemas (o que a pessoa vê como um caractere): "Oi 👨‍👩‍👧" → `["O","i"," ","👨‍👩‍👧"]`. */
fun String.graphemes(): List<String> {
    val out = ArrayList<String>()
    var pos = 0
    while (pos < length) {
        val end = graphemeEnd(pos)
        out.add(substring(pos, end))
        pos = end
    }
    return out
}

/** Quantos caracteres a pessoa vê (🇧🇷 = 1, 👍🏽 = 1, "é" decomposto = 1). */
fun String.graphemeCount(): Int {
    var count = 0
    var pos = 0
    while (pos < length) {
        pos = graphemeEnd(pos)
        count++
    }
    return count
}

/** Os primeiros [count] grafemas — limite VISUAL ("mostrar 20 caracteres"). */
fun String.takeGraphemes(count: Int): String {
    if (count <= 0) return ""
    var pos = 0
    var taken = 0
    while (pos < length && taken < count) {
        pos = graphemeEnd(pos)
        taken++
    }
    return substring(0, pos)
}

/**
 * Até [maxChars] `Char` (UTF-16) sem partir nenhum grafema — o `take(n)` seguro para limite de
 * campo/servidor, que conta em `Char`. O resultado tem `length <= maxChars` SEMPRE; se o primeiro
 * grafema sozinho não couber (família 👨‍👩‍👧 tem 8 `Char`), devolve menos, nunca metade dele.
 */
fun String.takeSafe(maxChars: Int): String {
    if (maxChars <= 0) return ""
    if (length <= maxChars) return this
    return substring(0, graphemeBoundaryAtOrBefore(maxChars))
}

/**
 * Corta em [maxChars] `Char` com reticências, sem partir grafema: o resultado (reticências
 * incluídas) nunca passa de [maxChars]. Texto que já cabe volta igual, sem reticências.
 */
fun String.truncateSafe(maxChars: Int, ellipsis: String = "…"): String {
    if (length <= maxChars) return this
    val room = maxChars - ellipsis.length
    if (room <= 0) return ellipsis.takeSafe(maxChars)
    return takeSafe(room) + ellipsis
}

/**
 * O laço "medir e encolher" sem partir grafema (reticências em PDF, quebra de palavra longa):
 * percorre as fronteiras de grafema de [from] (ajustado para a fronteira `<=` ele) para trás e
 * devolve a primeira em que [fits] é verdadeiro; nunca devolve menos que [floor]. Substitui
 * `while (end > 0 && !cabe(text.substring(0, end))) end--`, que para no meio de um emoji.
 */
fun String.shrinkToFit(from: Int = length, floor: Int = 0, fits: (end: Int) -> Boolean): Int {
    val bounds = graphemeBoundaries()
    val start = graphemeBoundaryAtOrBefore(from)
    var i = bounds.indexOfLast { it <= start }
    while (i > 0 && bounds[i] > floor && !fits(bounds[i])) i--
    return maxOf(bounds[i], floor)
}

/** Tira o último grafema inteiro (o "apagar" de um caractere visível). */
fun String.dropLastGrapheme(): String {
    if (isEmpty()) return this
    val boundaries = graphemeBoundaries()
    return substring(0, boundaries[boundaries.size - 2])
}

/**
 * Letra ou dígito em qualquer escrita, por CODE POINT. Fora do plano básico não há `isLetter` em
 * `commonMain`: conta como letra o que está nos blocos de escritas (ideogramas da extensão B,
 * escritas históricas, letras matemáticas) e NÃO conta emoji, símbolos, tags e uso privado.
 */
fun isLetterOrDigitCodePoint(cp: Int): Boolean = when {
    cp < 0 -> false
    cp < 0x10000 -> !isSurrogateCode(cp) && cp.toChar().isLetterOrDigit()
    cp in 0x1D000..0x1D3FF -> false // símbolos musicais, Tai Xuan, contagem
    cp in 0x1F000..0x1FFFF -> false // emoji, pictogramas, enclosed alnum
    cp >= 0xE0000 -> false // tags, seletores, uso privado
    else -> cp <= 0x3FFFF
}

/**
 * O primeiro grafema que começa com letra ou dígito, inteiro (com o acento combinante que vier
 * junto), pulando emoji, símbolo e pontuação: "📸 Seba" → "S"; "(José)" → "J"; "📸" → `null`.
 * Não muda a caixa.
 */
fun String.firstLetterOrDigit(): String? {
    var pos = 0
    while (pos < length) {
        val end = graphemeEnd(pos)
        if (isLetterOrDigitCodePoint(codePointAtSafe(pos))) return substring(pos, end)
        pos = end
    }
    return null
}

/** `true` se há surrogate sem par — texto que banco/JSON estrito recusa. */
fun String.hasLoneSurrogate(): Boolean {
    var i = 0
    while (i < length) {
        val c = this[i]
        if (c.isHighSurrogate()) {
            if (i + 1 < length && this[i + 1].isLowSurrogate()) {
                i += 2
                continue
            }
            return true
        }
        if (c.isLowSurrogate()) return true
        i++
    }
    return false
}

/**
 * Troca todo surrogate solto por [replacement] (U+FFFD "�" por padrão) — a rede de segurança antes
 * de mandar texto vindo de fora (colado, de outro sistema) para o servidor. Texto íntegro volta igual.
 */
fun String.withoutLoneSurrogates(replacement: Char = '\uFFFD'): String {
    if (!hasLoneSurrogate()) return this
    val sb = StringBuilder(length)
    var i = 0
    while (i < length) {
        val c = this[i]
        if (c.isHighSurrogate() && i + 1 < length && this[i + 1].isLowSurrogate()) {
            sb.append(c).append(this[i + 1])
            i += 2
            continue
        }
        sb.append(if (c.isSurrogate()) replacement else c)
        i++
    }
    return sb.toString()
}
