package br.com.codecacto.kmplib.familia.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.codecacto.kmplib.ads.router.ManagedBannerAd
import br.com.codecacto.kmplib.familia.familiaString
import br.com.codecacto.kmplib.familia.generated.resources.*
import br.com.codecacto.kmplib.familia.icons.FamilyIcons
import br.com.codecacto.kmplib.familia.theme.FamilyAppIdentity
import br.com.codecacto.kmplib.familia.theme.FamilyTheme
import br.com.codecacto.kmplib.monetization.MonetizationManager
import br.com.codecacto.kmplib.monetization.PremiumStatus

/** `true` só com o Premium CONFIRMADO pela loja (`Unknown` não libera nada nem esconde anúncio de vez). */
@Composable
fun rememberIsPremium(): Boolean {
    val status by MonetizationManager.premiumStatus.collectAsState()
    return status == PremiumStatus.Premium
}

/**
 * Se a casca reserva o banner (2.359.0): o app mostra anúncio ([FamilyAppIdentity.showsAds]) **e** o
 * Premium não está confirmado. App sem anúncio (`FamilyAppIdentity(…, showsAds = false)`) = sempre `false`,
 * sem depender de o `AdRouter` não ter sido inicializado. É o default de `FamilyScaffold(showBanner)`.
 */
@Composable
fun rememberShowFamilyBanner(): Boolean {
    val premium = rememberIsPremium()
    return familyShowsBanner(FamilyTheme.identity.showsAds, premium)
}

/** A regra do [rememberShowFamilyBanner]: anúncio ligado no app e sem Premium. Pura. */
fun familyShowsBanner(appShowsAds: Boolean, isPremium: Boolean): Boolean = appShowsAds && !isPremium

/**
 * Selo "Premium" do topo (`.seal`): altura 34, raio 999, borda 1,5 `ln`, texto `acd`; ativo = pílula
 * cheia `acs` sem borda. Abre a tela Premium. Id `topo-selo-premium`. [compact] = só a estrela (o leitor de tela
 * continua dizendo "Premium"): é o que a [FamilyTopBar] usa quando o nome do app não caberia (2.405.2).
 */
@Composable
fun PremiumSeal(isPremium: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    val c = FamilyTheme.colors
    val shape = RoundedCornerShape(999.dp)
    val label = familiaString(Res.string.familia_premium)
    Row(
        modifier
            .heightIn(min = 34.dp)
            .clip(shape)
            .background(if (isPremium) c.acs else Color.Transparent)
            .let { if (!isPremium) it.border(1.5.dp, c.ln, shape) else it }
            .selectable(selected = isPremium, role = Role.Button, onClick = onClick)
            .testTag("topo-selo-premium")
            .then(if (compact) Modifier.semantics { contentDescription = label } else Modifier)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(if (isPremium) FamilyIcons.StarFilled else FamilyIcons.Star, null, tint = c.acd, modifier = Modifier.size(18.dp))
        if (!compact) Text(label, style = FamilyTheme.type.xs.copy(fontWeight = FontWeight.Bold), color = c.acd)
    }
}

/**
 * Topo de aba (`.hd`): altura mín. 68 (cresce com a letra), padding 12 8 0 20 — ícone do app 34 · título Fraunces ·
 * selo Premium · ☰ (abre "Mais"). Pinta o fundo `bg` por trás da barra de status antes do inset.
 * [showPremiumSeal] = `false` em app sem Premium. O nome do app cabe inteiro (2.405.2): encolhe até 16 sp em uma
 * linha, depois usa duas, e só então o selo vira a estrela. Nome curto não muda. Ids `topo-titulo`, `topo-selo-premium`, `topo-menu`.
 */
@Composable
fun FamilyTopBar(
    title: String,
    isPremium: Boolean,
    onPremiumClick: () -> Unit,
    onMenuClick: () -> Unit,
    modifier: Modifier = Modifier,
    showPremiumSeal: Boolean = true,
    appIcon: ImageVector = FamilyTheme.identity.icon,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = FamilyTheme.colors
    val density = LocalDensity.current
    var barWidth by remember { mutableStateOf(0) }
    // Volta ao selo inteiro quando muda o que decide: o título, a letra ou a largura.
    var compactSeal by remember(title, density, barWidth) { mutableStateOf(false) }
    Row(
        modifier
            .fillMaxWidth()
            .onSizeChanged { barWidth = it.width }
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .heightIn(min = 68.dp)
            .padding(start = 20.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FamilyAppIcon(appIcon, 34.dp)
        HGap(4.dp)
        FittedTitle(
            title = title,
            canAskForRoom = showPremiumSeal && !compactSeal,
            onNeedsRoom = { compactSeal = true },
            modifier = Modifier.weight(1f),
        )
        actions()
        if (showPremiumSeal) PremiumSeal(isPremium, onPremiumClick, compact = compactSeal)
        CompositionLocalProvider(LocalContentColor provides c.fg) {
            FamilyIconButton(FamilyIcons.Menu, familiaString(Res.string.familia_menu), onMenuClick, testTag = "topo-menu")
        }
    }
}

/** Como o título da [FamilyTopBar] fica: a letra, as linhas e se o nome coube inteiro. */
internal data class FamilyTitleFit(val fontSizeSp: Float, val lines: Int, val complete: Boolean)

/**
 * A régua do título (2.405.2), pura: uma linha de [maxSp] até [minSp]; não coube, duas linhas de [maxSp] até
 * [floorSp]. Nem assim: [floorSp] em duas linhas, com reticências. [fits] recebe a letra e o número de linhas.
 */
internal fun familyTitleFit(maxSp: Float, minSp: Float, floorSp: Float, fits: (sizeSp: Float, lines: Int) -> Boolean): FamilyTitleFit {
    fun largest(from: Float, to: Float, lines: Int): Float? {
        var size = from
        while (size > to) {
            if (fits(size, lines)) return size
            size -= 0.5f
        }
        return to.coerceAtMost(from).takeIf { fits(it, lines) }
    }
    largest(maxSp, minSp, 1)?.let { return FamilyTitleFit(it, 1, true) }
    largest(maxSp, floorSp, 2)?.let { return FamilyTitleFit(it, 2, true) }
    return FamilyTitleFit(floorSp.coerceAtMost(maxSp), 2, false)
}

/** Menor letra do título antes de pedir o espaço do selo. */
private const val TITLE_MIN_SP = 16f

/** Piso final, na medida da tela: com a letra do aparelho muito grande o nome ainda aparece inteiro. */
private val TitleFloor = 14.dp

/** O título inteiro, sem partir palavra. Sem espaço nem em [TITLE_MIN_SP], chama [onNeedsRoom] uma vez. */
@Composable
private fun FittedTitle(title: String, canAskForRoom: Boolean, onNeedsRoom: () -> Unit, modifier: Modifier = Modifier) {
    val style = FamilyTheme.type.hdT
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val width = constraints.maxWidth
        fun styleAt(sizeSp: Float) = style.copy(fontSize = sizeSp.sp, lineHeight = style.lineHeight * (sizeSp / style.fontSize.value))
        val fit = remember(title, style, density, width, canAskForRoom) {
            val floor = if (canAskForRoom) TITLE_MIN_SP else with(density) { TitleFloor.toSp().value }.coerceAtMost(TITLE_MIN_SP)
            val words = title.split(' ').filter { it.isNotEmpty() }
            familyTitleFit(style.fontSize.value, TITLE_MIN_SP, floor) { sizeSp, lines ->
                val at = styleAt(sizeSp)
                fun oneLine(text: String) = measurer.measure(text, at, softWrap = false, maxLines = 1).size.width <= width
                if (lines == 1) {
                    oneLine(title)
                } else {
                    words.all(::oneLine) &&
                        measurer.measure(title, at, constraints = Constraints(maxWidth = width)).lineCount <= lines
                }
            }
        }
        if (!fit.complete && canAskForRoom) LaunchedEffect(title, density, width) { onNeedsRoom() }
        Text(
            title,
            style = styleAt(fit.fontSizeSp),
            color = FamilyTheme.colors.fg,
            maxLines = fit.lines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().semantics { heading() }.testTag("topo-titulo"),
        )
    }
}

/** Topo de subtela (`.hd.sub`): voltar + título; sem selo e sem menu. Ids `topo-voltar`, `topo-titulo`. */
@Composable
fun FamilySubTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val c = FamilyTheme.colors
    Row(
        modifier
            .fillMaxWidth()
            .background(c.bg)
            .windowInsetsPadding(WindowInsets.statusBars)
            .heightIn(min = 68.dp)
            .padding(start = 8.dp, end = 8.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        CompositionLocalProvider(LocalContentColor provides c.fg) {
            FamilyIconButton(FamilyIcons.Back, familiaString(Res.string.familia_back), onBack, testTag = "topo-voltar")
        }
        Text(
            title,
            style = FamilyTheme.type.hdT,
            color = c.fg,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() }.testTag("topo-titulo"),
        )
        actions()
    }
}

/** Uma aba da [FamilyBottomBar]. */
data class FamilyTab(val id: String, val label: String, val icon: ImageVector)

/**
 * Abas (`.tabs`): altura mín. 78 (cresce com a letra), fundo `sf`, borda-topo `ln`, padding 6 4 14; pílula do ícone 58×32 raio 16
 * (ativa `acs`/`acd`, rótulo `fg`; inativa `mu`). Pinta o fundo por trás da barra de gestos. Ids
 * `aba-<id>`.
 */
@Composable
fun FamilyBottomBar(tabs: List<FamilyTab>, selectedId: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    val c = FamilyTheme.colors
    Column(modifier.fillMaxWidth().background(c.sf)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.ln))
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).heightIn(min = 77.dp).height(IntrinsicSize.Min).padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 14.dp),
        ) {
            tabs.forEach { tab ->
                val on = tab.id == selectedId
                Column(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .selectable(selected = on, role = Role.Tab) { onSelect(tab.id) }
                        .testTag("aba-${tab.id}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                ) {
                    Box(
                        Modifier.size(58.dp, 32.dp).clip(RoundedCornerShape(16.dp)).background(if (on) c.acs else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) { Icon(tab.icon, null, tint = if (on) c.acd else c.mu, modifier = Modifier.size(24.dp)) }
                    Text(tab.label, style = FamilyTheme.type.tab, color = if (on) c.fg else c.mu, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/**
 * A casca de uma tela da família: `[topo] [conteúdo] → [ManagedBannerAd 60, só sem Premium] → [abas 78]`.
 *
 * O `PaddingValues` do [content] já inclui topo + banner + abas: **a lista termina colada no banner**
 * (regra da fábrica — o último item nunca passa por baixo do anúncio), e sem Premium… com Premium o
 * banner sai e a lista desce até as abas. O aviso ([toastState]) fica 14 acima do rodapé; o
 * [floatingAction] 18 da direita e 18 acima do rodapé.
 *
 * @param showBanner default = app com anúncio e sem Premium confirmado ([rememberShowFamilyBanner]; app com
 *   `FamilyAppIdentity(showsAds = false)` nunca reserva banner). Telas sem banner (oração, leitura em tela
 *   cheia, boas-vindas) passam `false`.
 * @param banner o anúncio — default `ManagedBannerAd` (STANDARD, sem inset: as abas já cuidam dele);
 *   `null` = esta casca não tem banner (2.359.0), qualquer que seja o [showBanner].
 */
@Composable
fun FamilyScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    tabs: (@Composable () -> Unit)? = null,
    showBanner: Boolean = rememberShowFamilyBanner(),
    banner: (@Composable () -> Unit)? = { ManagedBannerAd(windowInsets = if (tabs == null) WindowInsets.navigationBars else WindowInsets(0)) },
    toastState: FamilyToastState? = null,
    floatingAction: (@Composable () -> Unit)? = null,
    content: @Composable (PaddingValues) -> Unit,
) {
    val c = FamilyTheme.colors
    var bottomHeight by remember { mutableStateOf(0.dp) }
    val density = LocalDensity.current
    val bannerSlot = banner.takeIf { showBanner }
    Box(modifier.fillMaxSize().background(c.bg)) {
        Scaffold(
            topBar = topBar,
            bottomBar = {
                // O inset da barra de gestos é aplicado AQUI, uma vez, para o bloco inteiro (e consumido: abas e
                // banner não somam de novo). O fundo segue o último item, que é o que encosta na borda.
                Column(
                    Modifier
                        .onSizeChanged { bottomHeight = with(density) { it.height.toDp() } }
                        .background(if (tabs != null) c.sf else if (bannerSlot != null) c.sf2 else c.bg)
                        .windowInsetsPadding(WindowInsets.navigationBars),
                ) {
                    if (bannerSlot != null) Box(Modifier.fillMaxWidth().background(c.sf2)) { bannerSlot() }
                    tabs?.invoke()
                }
            },
            containerColor = c.bg,
            contentColor = c.fg,
            // Os insets são das barras (topo pinta a de status; abas/banner, a de gestos).
            contentWindowInsets = WindowInsets(0),
        ) { inner -> content(inner) }
        if (floatingAction != null) {
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = bottomHeight + 18.dp)) { floatingAction() }
        }
        if (toastState != null) FamilyToastHost(toastState, bottomOffset = bottomHeight + 14.dp)
    }
}

/** Distância do rodapé que o aviso usa numa tela sem barras inferiores. */
val FamilyToastBottomWithoutBars: Dp = 18.dp
