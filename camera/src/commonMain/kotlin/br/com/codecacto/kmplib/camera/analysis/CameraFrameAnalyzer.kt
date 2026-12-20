package br.com.codecacto.kmplib.camera.analysis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * **O cálculo dos sinais de um quadro**, em código comum e puro — as plataformas só entregam a
 * luma ([LumaSource]); a conta é a mesma no Android e no iOS e é testada sem aparelho.
 *
 * Guarda estado entre quadros (o quadro anterior, para movimento e estabilidade): uma instância por
 * sessão de câmera, chamada sempre da MESMA thread (a fila de análise da plataforma). [reset] ao
 * religar a câmera.
 *
 * Custo por quadro, com os padrões: ~12 mil leituras da grade (brilho, sombra, movimento,
 * retângulo) + ~37 mil do recorte de nitidez — décimos de milissegundo, fora da thread da prévia.
 */
class CameraFrameAnalyzer(val config: CameraFrameAnalysisConfig = CameraFrameAnalysisConfig()) {

    private var previousGrid: IntArray? = null
    private var previousSharpness: Float? = null
    private var stableCount = 0

    /** Esquece o quadro anterior (estabilidade recomeça do zero). */
    fun reset() {
        previousGrid = null
        previousSharpness = null
        stableCount = 0
    }

    /**
     * Mede um quadro.
     *
     * @param guide a moldura do guia em coordenadas normalizadas do quadro em pé; `null` = quadro inteiro.
     * @param deviceShaking o acelerômetro acusou movimento brusco agora há pouco.
     */
    fun analyze(
        frame: LumaSource,
        timestampMillis: Long,
        guide: NormalizedRect? = null,
        deviceShaking: Boolean = false,
    ): CameraFrameSignals {
        val w = frame.width
        val h = frame.height
        require(w > 0 && h > 0) { "quadro vazio" }
        val moldura = guide?.clampedToFrame() ?: NormalizedRect.FULL

        // 1. Grade de amostragem (pixels quase quadrados).
        val escala = min(1f, config.gridLongSide.toFloat() / max(w, h))
        val gw = max(1, (w * escala).roundToInt())
        val gh = max(1, (h * escala).roundToInt())
        val grade = IntArray(gw * gh)
        for (gy in 0 until gh) {
            val y = (((gy + 0.5f) * h) / gh).toInt().coerceIn(0, h - 1)
            for (gx in 0 until gw) {
                val x = (((gx + 0.5f) * w) / gw).toInt().coerceIn(0, w - 1)
                grade[gy * gw + gx] = frame.luma(x, y)
            }
        }

        // 2. O papel (retângulo claro), se pedido.
        val achado = if (config.detectRectangle) detectRectangle(grade, gw, gh, moldura) else null
        val retangulo = achado?.takeIf {
            it.result.confidence >= config.rectangleMinConfidence &&
                it.pixelCount >= config.rectangleMinAreaFraction * gw * gh
        }

        // 3. Brilho e sombra: no papel, senão na moldura, senão no quadro.
        val regiao = when {
            retangulo != null -> FrameRegion.RECTANGLE
            guide != null -> FrameRegion.GUIDE
            else -> FrameRegion.WHOLE_FRAME
        }
        val (brilho, sombra) = if (retangulo != null) {
            brightnessAndShadow(grade, gw, gh, retangulo.result.bounds, retangulo.mask)
        } else {
            brightnessAndShadow(grade, gw, gh, moldura, null)
        }

        // 4. Nitidez no centro do papel (ou da moldura), numa escala fixa de resolução.
        val variancia = laplacianVariance(frame, retangulo?.result?.bounds ?: moldura)
        val nitidez = variancia / (variancia + config.sharpnessHalfScale)

        // 5. Movimento e estabilidade.
        val anterior = previousGrid
        val movimento = if (anterior != null && anterior.size == grade.size) {
            var soma = 0L
            for (i in grade.indices) soma += abs(grade[i] - anterior[i])
            soma.toFloat() / grade.size / 255f
        } else {
            null
        }
        val nitidezAnterior = previousSharpness
        val parado = movimento != null && movimento <= config.motionTolerance && !deviceShaking &&
            nitidezAnterior != null && abs(nitidez - nitidezAnterior) <= config.sharpnessTolerance
        stableCount = if (parado) stableCount + 1 else 0
        previousGrid = grade
        previousSharpness = nitidez

        return CameraFrameSignals(
            timestampMillis = timestampMillis,
            brightness = brilho,
            uniformity = 1f - sombra,
            shadow = sombra,
            sharpness = nitidez,
            laplacianVariance = variancia,
            motion = movimento ?: 0f,
            deviceShaking = deviceShaking,
            stableFrames = stableCount,
            isStable = stableCount >= config.stableFrames,
            rectangle = retangulo?.result,
            region = regiao,
            frameWidth = w,
            frameHeight = h,
        )
    }

    // ----- brilho e sombra -------------------------------------------------------------------

    private fun brightnessAndShadow(
        grade: IntArray,
        gw: Int,
        gh: Int,
        area: NormalizedRect,
        mask: BooleanArray?,
    ): Pair<Float, Float> {
        val x0 = (area.left * gw).toInt().coerceIn(0, gw - 1)
        val x1 = ceil(area.right * gw).toInt().coerceIn(x0 + 1, gw)
        val y0 = (area.top * gh).toInt().coerceIn(0, gh - 1)
        val y1 = ceil(area.bottom * gh).toInt().coerceIn(y0 + 1, gh)
        val n = config.uniformityGrid
        val histogramas = Array(n * n) { IntArray(256) }
        val contagens = IntArray(n * n)
        var soma = 0L
        var total = 0
        for (gy in y0 until y1) {
            val cy = ((gy - y0) * n / (y1 - y0)).coerceIn(0, n - 1)
            for (gx in x0 until x1) {
                val i = gy * gw + gx
                if (mask != null && !mask[i]) continue
                val cx = ((gx - x0) * n / (x1 - x0)).coerceIn(0, n - 1)
                val v = grade[i]
                histogramas[cy * n + cx][v]++
                contagens[cy * n + cx]++
                soma += v
                total++
            }
        }
        if (total == 0) return 0f to 0f
        val brilho = soma.toFloat() / total / 255f
        // Percentil 80 de cada célula = a "cor do papel" ali; gota e mancha pequena não puxam.
        val minimoPorCelula = max(3, total / (n * n * 4))
        var maior = -1
        var menor = 256
        for (c in 0 until n * n) {
            if (contagens[c] < minimoPorCelula) continue
            val p = percentile(histogramas[c], contagens[c], 0.8f)
            maior = max(maior, p)
            menor = min(menor, p)
        }
        val sombra = if (maior <= 0 || menor > maior) 0f else ((maior - menor).toFloat() / maior).coerceIn(0f, 1f)
        return brilho to sombra
    }

    // ----- nitidez ---------------------------------------------------------------------------

    private fun laplacianVariance(frame: LumaSource, area: NormalizedRect): Float {
        val w = frame.width
        val h = frame.height
        val passo = max(1, ceil(max(w, h).toFloat() / config.analysisLongSide).toInt())
        val larguraArea = max(3, (area.width * w / passo).toInt())
        val alturaArea = max(3, (area.height * h / passo).toInt())
        val pw = min(config.sharpnessPatch, larguraArea).coerceAtMost(w / passo).coerceAtLeast(3)
        val ph = min(config.sharpnessPatch, alturaArea).coerceAtMost(h / passo).coerceAtLeast(3)
        val cx = (area.centerX * w).toInt()
        val cy = (area.centerY * h).toInt()
        val x0 = (cx - pw * passo / 2).coerceIn(0, max(0, w - pw * passo))
        val y0 = (cy - ph * passo / 2).coerceIn(0, max(0, h - ph * passo))
        val recorte = IntArray(pw * ph)
        for (py in 0 until ph) {
            val y = (y0 + py * passo).coerceAtMost(h - 1)
            for (px in 0 until pw) {
                recorte[py * pw + px] = frame.luma((x0 + px * passo).coerceAtMost(w - 1), y)
            }
        }
        var soma = 0.0
        var somaQuadrados = 0.0
        var n = 0
        for (py in 1 until ph - 1) {
            for (px in 1 until pw - 1) {
                val i = py * pw + px
                val l = (recorte[i - 1] + recorte[i + 1] + recorte[i - pw] + recorte[i + pw] - 4 * recorte[i]).toDouble()
                soma += l
                somaQuadrados += l * l
                n++
            }
        }
        if (n == 0) return 0f
        val media = soma / n
        return (somaQuadrados / n - media * media).coerceAtLeast(0.0).toFloat()
    }

    // ----- retângulo -------------------------------------------------------------------------

    private class Detection(val result: FrameRectangle, val mask: BooleanArray, val pixelCount: Int)

    private fun detectRectangle(grade: IntArray, gw: Int, gh: Int, moldura: NormalizedRect): Detection? {
        val total = gw * gh
        val limiar = otsuThreshold(grade)
        // Fechamento 3×3 (dilata e erode): costura falhas finas no papel (risco, borda de gota).
        val claro = closeMask(BooleanArray(total) { grade[it] > limiar }, gw, gh)

        // Componentes conexos (vizinhança 4) dos pixels claros; fica o maior que toca a moldura.
        val rotulo = IntArray(total) { -1 }
        val pilha = IntArray(total)
        var melhorRotulo = -1
        var melhorTamanho = 0
        var proximo = 0
        val mx0 = (moldura.left * gw).toInt()
        val mx1 = ceil(moldura.right * gw).toInt()
        val my0 = (moldura.top * gh).toInt()
        val my1 = ceil(moldura.bottom * gh).toInt()
        for (inicio in 0 until total) {
            if (!claro[inicio] || rotulo[inicio] >= 0) continue
            val atual = proximo++
            var topo = 0
            var tamanho = 0
            var tocaMoldura = false
            pilha[topo++] = inicio
            rotulo[inicio] = atual
            while (topo > 0) {
                val p = pilha[--topo]
                tamanho++
                val x = p % gw
                val y = p / gw
                if (x in mx0 until mx1 && y in my0 until my1) tocaMoldura = true
                if (x > 0) { val q = p - 1; if (claro[q] && rotulo[q] < 0) { rotulo[q] = atual; pilha[topo++] = q } }
                if (x < gw - 1) { val q = p + 1; if (claro[q] && rotulo[q] < 0) { rotulo[q] = atual; pilha[topo++] = q } }
                if (y > 0) { val q = p - gw; if (claro[q] && rotulo[q] < 0) { rotulo[q] = atual; pilha[topo++] = q } }
                if (y < gh - 1) { val q = p + gw; if (claro[q] && rotulo[q] < 0) { rotulo[q] = atual; pilha[topo++] = q } }
            }
            if (tocaMoldura && tamanho > melhorTamanho) {
                melhorTamanho = tamanho
                melhorRotulo = atual
            }
        }
        if (melhorRotulo < 0 || melhorTamanho < 4) return null
        // Ocupando quase tudo não é um papel na cena: é a cena clara.
        if (melhorTamanho > total * 0.95f) return null

        // Furos (as gotas escuras no papel) fazem parte do papel: preenche o que não alcança a borda.
        val mascara = fillHoles(BooleanArray(total) { rotulo[it] == melhorRotulo }, gw, gh)
        val pixelsDoPapel = mascara.count { it }
        if (pixelsDoPapel > total * 0.95f) return null

        // Momentos: centro, orientação e a caixa orientada.
        var sx = 0.0
        var sy = 0.0
        var somaDentro = 0L
        var somaFora = 0L
        var minX = gw
        var maxX = -1
        var minY = gh
        var maxY = -1
        for (i in 0 until total) {
            if (mascara[i]) {
                val x = i % gw
                val y = i / gw
                sx += x
                sy += y
                somaDentro += grade[i]
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            } else {
                somaFora += grade[i]
            }
        }
        val n = pixelsDoPapel.toDouble()
        val mxc = sx / n
        val myc = sy / n
        var cxx = 0.0
        var cyy = 0.0
        var cxy = 0.0
        for (i in 0 until total) {
            if (!mascara[i]) continue
            val dx = i % gw - mxc
            val dy = i / gw - myc
            cxx += dx * dx
            cyy += dy * dy
            cxy += dx * dy
        }
        val theta = 0.5 * atan2(2 * cxy, cxx - cyy)
        val ux = cos(theta)
        val uy = sin(theta)
        var minU = Double.MAX_VALUE
        var maxU = -Double.MAX_VALUE
        var minV = Double.MAX_VALUE
        var maxV = -Double.MAX_VALUE
        for (i in 0 until total) {
            if (!mascara[i]) continue
            val dx = i % gw - mxc
            val dy = i / gw - myc
            val u = dx * ux + dy * uy
            val v = -dx * uy + dy * ux
            if (u < minU) minU = u
            if (u > maxU) maxU = u
            if (v < minV) minV = v
            if (v > maxV) maxV = v
        }
        val ladoU = maxU - minU + 1
        val ladoV = maxV - minV + 1
        val retangularidade = (n / (ladoU * ladoV)).toFloat().coerceIn(0f, 1f)
        val fora = total - pixelsDoPapel
        val contraste = if (fora == 0) 0f else
            ((somaDentro.toFloat() / pixelsDoPapel - somaFora.toFloat() / fora) / 255f).coerceIn(0f, 1f)

        // Confiança: forma de retângulo (0,6 → 0, 0,95 → 1) × separação do fundo (0 → 0, 0,25 → 1).
        val notaForma = ((retangularidade - 0.6f) / 0.35f).coerceIn(0f, 1f)
        val notaContraste = (contraste / 0.25f).coerceIn(0f, 1f)
        val confianca = notaForma * notaContraste

        // Cantos da caixa orientada, normalizados (centro do pixel da grade → coordenada do quadro).
        val cantos = listOf(minU to minV, maxU + 1 to minV, maxU + 1 to maxV + 1, minU to maxV + 1).map { (u, v) ->
            val u0 = u - 0.5
            val v0 = v - 0.5
            val x = mxc + u0 * ux - v0 * uy + 0.5
            val y = myc + u0 * uy + v0 * ux + 0.5
            NormalizedPoint((x / gw).toFloat().coerceIn(0f, 1f), (y / gh).toFloat().coerceIn(0f, 1f))
        }

        // Lados do papel e da moldura, na mesma unidade (pixels da grade, quase quadrados).
        val ladoMaior = max(ladoU, ladoV)
        val ladoMenor = min(ladoU, ladoV)
        val molduraW = moldura.width * gw
        val molduraH = moldura.height * gh
        val molduraMaior = max(molduraW, molduraH).toDouble()
        val molduraMenor = min(molduraW, molduraH).toDouble()
        val preenchimento = if (molduraMenor <= 0.0) 0f else
            max(ladoMaior / molduraMaior, ladoMenor / molduraMenor).toFloat()
        val areaMoldura = moldura.area * total

        var angulo = (theta * 180.0 / PI).toFloat()
        if (ladoV > ladoU) angulo += 90f
        angulo = ((angulo % 180f) + 180f) % 180f

        val bounds = NormalizedRect(minX.toFloat() / gw, minY.toFloat() / gh, (maxX + 1).toFloat() / gw, (maxY + 1).toFloat() / gh)
        return Detection(
            result = FrameRectangle(
                bounds = bounds,
                corners = cantos,
                angleDegrees = angulo,
                fill = preenchimento,
                areaFraction = if (areaMoldura <= 0f) 0f else (n / areaMoldura).toFloat(),
                rectangularity = retangularidade,
                contrast = contraste,
                confidence = confianca,
                insideGuide = cantos.all { moldura.contains(it, margin = 0.02f) },
                touchesFrameEdge = minX == 0 || minY == 0 || maxX == gw - 1 || maxY == gh - 1,
            ),
            mask = mascara,
            pixelCount = pixelsDoPapel,
        )
    }
}

/** Fechamento morfológico 3×3 (dilatação seguida de erosão) de uma máscara `gw`×`gh`. */
internal fun closeMask(mask: BooleanArray, gw: Int, gh: Int): BooleanArray =
    morph(morph(mask, gw, gh, dilate = true), gw, gh, dilate = false)

private fun morph(mask: BooleanArray, gw: Int, gh: Int, dilate: Boolean): BooleanArray {
    val out = BooleanArray(mask.size)
    for (y in 0 until gh) {
        for (x in 0 until gw) {
            var resultado = !dilate
            loop@ for (dy in -1..1) {
                val yy = y + dy
                for (dx in -1..1) {
                    val xx = x + dx
                    // Fora do quadro conta como o próprio pixel (a borda não come nem cria papel).
                    val v = if (xx in 0 until gw && yy in 0 until gh) mask[yy * gw + xx] else mask[y * gw + x]
                    if (dilate && v) { resultado = true; break@loop }
                    if (!dilate && !v) { resultado = false; break@loop }
                }
            }
            out[y * gw + x] = resultado
        }
    }
    return out
}

/** Preenche os furos: o que não é máscara e não alcança a borda do quadro passa a ser máscara. */
internal fun fillHoles(mask: BooleanArray, gw: Int, gh: Int): BooleanArray {
    val fora = BooleanArray(mask.size)
    val pilha = IntArray(mask.size)
    var topo = 0
    fun semear(i: Int) {
        if (!mask[i] && !fora[i]) { fora[i] = true; pilha[topo++] = i }
    }
    for (x in 0 until gw) { semear(x); semear((gh - 1) * gw + x) }
    for (y in 0 until gh) { semear(y * gw); semear(y * gw + gw - 1) }
    while (topo > 0) {
        val p = pilha[--topo]
        val x = p % gw
        val y = p / gw
        if (x > 0) semear(p - 1)
        if (x < gw - 1) semear(p + 1)
        if (y > 0) semear(p - gw)
        if (y < gh - 1) semear(p + gw)
    }
    return BooleanArray(mask.size) { mask[it] || !fora[it] }
}

/** Moldura presa ao quadro; sem área (guia degenerado) vira o quadro inteiro. */
internal fun NormalizedRect.clampedToFrame(): NormalizedRect {
    val r = NormalizedRect(left.coerceIn(0f, 1f), top.coerceIn(0f, 1f), right.coerceIn(0f, 1f), bottom.coerceIn(0f, 1f))
    return if (r.width <= 0f || r.height <= 0f) NormalizedRect.FULL else r
}

/** Limiar de Otsu (0..255) sobre os valores dados: o corte que melhor separa claro de escuro. */
internal fun otsuThreshold(values: IntArray): Int {
    val hist = IntArray(256)
    for (v in values) hist[v.coerceIn(0, 255)]++
    val total = values.size.toDouble()
    var somaTotal = 0.0
    for (i in 0..255) somaTotal += i.toDouble() * hist[i]
    var somaFundo = 0.0
    var pesoFundo = 0.0
    var melhor = 0.0
    var limiar = 127
    for (t in 0..255) {
        pesoFundo += hist[t]
        if (pesoFundo == 0.0) continue
        val pesoFrente = total - pesoFundo
        if (pesoFrente == 0.0) break
        somaFundo += t.toDouble() * hist[t]
        val mediaFundo = somaFundo / pesoFundo
        val mediaFrente = (somaTotal - somaFundo) / pesoFrente
        val entre = pesoFundo * pesoFrente * (mediaFundo - mediaFrente) * (mediaFundo - mediaFrente)
        if (entre > melhor) {
            melhor = entre
            limiar = t
        }
    }
    return limiar
}

private fun percentile(hist: IntArray, count: Int, fraction: Float): Int {
    val alvo = (count * fraction).toInt().coerceIn(0, count - 1)
    var acumulado = 0
    for (v in 0..255) {
        acumulado += hist[v]
        if (acumulado > alvo) return v
    }
    return 255
}
