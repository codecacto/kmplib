package br.com.codecacto.kmplib.familia.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip as androidxClip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import br.com.codecacto.kmplib.ads.router.ManagedBannerAd
import br.com.codecacto.kmplib.core.locale.RegionalFormat
import br.com.codecacto.kmplib.developer.DeveloperApp
import br.com.codecacto.kmplib.developer.DeveloperInfoService
import br.com.codecacto.kmplib.developer.resolveStoreUrl
import br.com.codecacto.kmplib.ui.screens.developer.DeveloperScreen
import br.com.codecacto.kmplib.familia.components.FamilyBadge
import br.com.codecacto.kmplib.familia.components.FamilyButton
import br.com.codecacto.kmplib.familia.components.FamilyButtonVariant
import br.com.codecacto.kmplib.familia.components.FamilyCard
import br.com.codecacto.kmplib.familia.components.FamilyCardStyle
import br.com.codecacto.kmplib.familia.components.FamilyChip
import br.com.codecacto.kmplib.familia.components.FamilyChipRow
import br.com.codecacto.kmplib.familia.components.FamilyEmptyState
import br.com.codecacto.kmplib.familia.components.FamilyErrorState
import br.com.codecacto.kmplib.familia.components.FamilyEyebrow
import br.com.codecacto.kmplib.familia.components.FamilyIconButton
import br.com.codecacto.kmplib.familia.components.FamilyList
import br.com.codecacto.kmplib.familia.components.FamilyListScope
import br.com.codecacto.kmplib.familia.components.FamilyPill
import br.com.codecacto.kmplib.familia.components.FamilyProgress
import br.com.codecacto.kmplib.familia.components.FamilyRadio
import br.com.codecacto.kmplib.familia.components.FamilyRowBadge
import br.com.codecacto.kmplib.familia.components.FamilyRowChevron
import br.com.codecacto.kmplib.familia.components.FamilyScaffold
import br.com.codecacto.kmplib.familia.components.FamilySheet
import br.com.codecacto.kmplib.familia.components.FamilySkeleton
import br.com.codecacto.kmplib.familia.components.FamilySubTopBar
import br.com.codecacto.kmplib.familia.components.FamilySwitch
import br.com.codecacto.kmplib.familia.components.FamilyToastState
import br.com.codecacto.kmplib.familia.components.FamilyAppIcon
import br.com.codecacto.kmplib.familia.components.rememberIsPremium
import br.com.codecacto.kmplib.familia.components.rememberShowFamilyBanner
import br.com.codecacto.kmplib.familia.familiaString
import br.com.codecacto.kmplib.familia.generated.resources.*
import br.com.codecacto.kmplib.familia.icons.FamilyIcons
import br.com.codecacto.kmplib.familia.theme.FamilyApp
import br.com.codecacto.kmplib.familia.theme.FamilyAppIdentity
import br.com.codecacto.kmplib.familia.theme.familyOtherAppsCatalogFor
import br.com.codecacto.kmplib.core.text.foldForSearch
import br.com.codecacto.kmplib.familia.theme.FamilyTheme
import br.com.codecacto.kmplib.ui.screens.feedback.FeedbackScreen
import br.com.codecacto.kmplib.platform.getUrlLauncher
import br.com.codecacto.kmplib.platform.permission.AppPermission
import br.com.codecacto.kmplib.platform.permission.PermissionStatus
import br.com.codecacto.kmplib.platform.permission.rememberPermissionState
import br.com.codecacto.kmplib.ui.screens.about.AboutExtraLink
import br.com.codecacto.kmplib.ui.screens.about.AboutScreen
import br.com.codecacto.kmplib.ui.theme.TextScale
import br.com.codecacto.kmplib.ui.theme.TextScaleController
import br.com.codecacto.kmplib.ui.theme.ThemeMode
import br.com.codecacto.kmplib.ui.theme.ThemeModeController
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.datetime.TimeZone

/** Banner padrão das subtelas (rodapé, com o inset da barra de gestos). Some em app sem anúncio (2.359.0). */
@Composable
private fun SubscreenBanner() {
    if (rememberShowFamilyBanner()) ManagedBannerAd()
}

/**
 * Subtítulo da linha Premium do menu e de Configurações. Sem Premium: "Sem anúncios e com extras"; em
 * app sem anúncio ([adsRemoved] `false`, default = `FamilyAppIdentity.showsAds`), "Libere todos os
 * recursos" (2.359.0).
 */
@Composable
fun familyPremiumSubtitle(
    isPremium: Boolean,
    planName: String?,
    adsRemoved: Boolean = FamilyTheme.identity.showsAds,
): String = when {
    !isPremium -> familiaString(if (adsRemoved) Res.string.familia_premium_sub_off else Res.string.familia_premium_sub_off_neutral)
    planName != null -> familiaString(Res.string.familia_premium_sub_on, planName)
    else -> familiaString(Res.string.familia_premium_sub_on_noplan)
}

/** Onde um item do APP entra na tela Mais (2.359.0). A ordem da casa nunca muda; o item entra no ponto pedido. */
enum class FamilyMoreSlot {
    /** No topo, antes de "Premium" (o default — atalhos do app: "Meus dados", "Exportar"). */
    BEFORE_PREMIUM,

    /** Entre "Premium" e "Configurações". */
    AFTER_PREMIUM,

    /** Depois de "Configurações" (antes de "Outros apps"). */
    AFTER_SETTINGS,

    /** Depois de "Outros apps" — antes de "Enviar feedback" (o ponto mais baixo permitido). */
    BEFORE_FEEDBACK,
}

/**
 * Um item do APP na tela Mais (2.359.0), desenhado como os da casa (selo do ícone + chevron). O id vira
 * o `testTag` `mais-<id>`. Nunca repita aqui Premium/Configurações/Feedback/Sobre — esses são da casa.
 */
class FamilyMoreItem(
    val id: String,
    val title: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val subtitle: String? = null,
    val slot: FamilyMoreSlot = FamilyMoreSlot.BEFORE_PREMIUM,
)

/** Uma linha da tela Mais, na ordem em que aparece ([familyMoreEntries]). */
sealed interface FamilyMoreEntry {
    data object Premium : FamilyMoreEntry
    data object Settings : FamilyMoreEntry
    data object OtherApps : FamilyMoreEntry
    data object Feedback : FamilyMoreEntry
    data object About : FamilyMoreEntry
    class Extra(val item: FamilyMoreItem) : FamilyMoreEntry
}

/**
 * A ordem da tela Mais (2.359.0): os itens do app nos seus [FamilyMoreSlot] (na ordem em que vieram) em
 * volta da ordem da casa — Premium · Configurações · (Outros apps) · Enviar feedback · Sobre. Item do
 * app com id repetido entra uma vez só. Puro.
 */
fun familyMoreEntries(showPremium: Boolean, showOtherApps: Boolean, extraItems: List<FamilyMoreItem>): List<FamilyMoreEntry> {
    val extras = extraItems.distinctBy { it.id }
    fun at(slot: FamilyMoreSlot) = extras.filter { it.slot == slot }.map { FamilyMoreEntry.Extra(it) }
    return buildList {
        addAll(at(FamilyMoreSlot.BEFORE_PREMIUM))
        if (showPremium) add(FamilyMoreEntry.Premium)
        addAll(at(FamilyMoreSlot.AFTER_PREMIUM))
        add(FamilyMoreEntry.Settings)
        addAll(at(FamilyMoreSlot.AFTER_SETTINGS))
        if (showOtherApps) add(FamilyMoreEntry.OtherApps)
        addAll(at(FamilyMoreSlot.BEFORE_FEEDBACK))
        add(FamilyMoreEntry.Feedback)
        add(FamilyMoreEntry.About)
    }
}

/**
 * Tela **Mais** (menu ☰, 02 §3) na ordem da fábrica (D3): Premium · Configurações · Outros apps ·
 * **Enviar feedback · Sobre**. [onOtherApps] `null` esconde "Outros apps" (nenhum irmão publicado).
 * [extraItems] (2.359.0) = linhas do app, cada uma no seu [FamilyMoreSlot] (default: antes de Premium);
 * nunca depois de "Enviar feedback". O banner some sozinho em app sem anúncio.
 * [premiumSubtitle] troca o subtítulo da linha Premium de quem ainda não assina (o que o Premium deste app
 * libera); `null` = o da casa ([familyPremiumSubtitle]).
 * Ids `mais-premium`, `mais-configuracoes`, `mais-outros-apps`, `mais-feedback`, `mais-sobre`, `mais-<id>`.
 */
@Composable
fun FamilyMoreScreen(
    onBack: () -> Unit,
    onPremium: () -> Unit,
    onSettings: () -> Unit,
    onOtherApps: (() -> Unit)?,
    onFeedback: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier = Modifier,
    isPremium: Boolean = rememberIsPremium(),
    planName: String? = null,
    showPremium: Boolean = true,
    extraItems: List<FamilyMoreItem> = emptyList(),
    premiumSubtitle: String? = null,
) {
    FamilyScaffold(modifier.testTag("mais-tela"), topBar = { FamilySubTopBar(familiaString(Res.string.familia_more_title), onBack) }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp)) {
            val premiumSub = premiumSubtitle?.takeIf { !isPremium } ?: familyPremiumSubtitle(isPremium, planName)
            val t = listOf(
                familiaString(Res.string.familia_premium), familiaString(Res.string.familia_settings), familiaString(Res.string.familia_other_apps),
                familiaString(Res.string.familia_feedback), familiaString(Res.string.familia_about),
            )
            val entries = familyMoreEntries(showPremium, onOtherApps != null, extraItems)
            FamilyList {
                entries.forEach { e ->
                    when (e) {
                        FamilyMoreEntry.Premium -> row(t[0], premiumSub, leading = { FamilyRowBadge(FamilyIcons.Star) }, trailing = { FamilyRowChevron() }, onClick = onPremium, testTag = "mais-premium")
                        FamilyMoreEntry.Settings -> row(t[1], leading = { FamilyRowBadge(FamilyIcons.Sliders) }, trailing = { FamilyRowChevron() }, onClick = onSettings, testTag = "mais-configuracoes")
                        FamilyMoreEntry.OtherApps -> if (onOtherApps != null) row(t[2], leading = { FamilyRowBadge(FamilyIcons.Grid) }, trailing = { FamilyRowChevron() }, onClick = onOtherApps, testTag = "mais-outros-apps")
                        FamilyMoreEntry.Feedback -> row(t[3], leading = { FamilyRowBadge(FamilyIcons.Send) }, trailing = { FamilyRowChevron() }, onClick = onFeedback, testTag = "mais-feedback")
                        FamilyMoreEntry.About -> row(t[4], leading = { FamilyRowBadge(FamilyIcons.Info) }, trailing = { FamilyRowChevron() }, onClick = onAbout, testTag = "mais-sobre")
                        is FamilyMoreEntry.Extra -> {
                            val item = e.item
                            row(item.title, item.subtitle, leading = { FamilyRowBadge(item.icon) }, trailing = { FamilyRowChevron() }, onClick = item.onClick, testTag = "mais-${item.id}")
                        }
                    }
                }
            }
        }
    }
}

/** Os 9 horários do protótipo para o lembrete (minutos desde 00:00). */
val FamilyReminderTimes: List<Int> = listOf(5 * 60 + 30, 6 * 60, 6 * 60 + 30, 7 * 60, 8 * 60, 12 * 60, 18 * 60, 20 * 60, 21 * 60)

/**
 * "07:00" de [minutes] desde a meia-noite, sempre em 24 h — valor ESTÁVEL (id `horario-<HHMM>`, chave,
 * log). Para MOSTRAR à pessoa, [familyReminderTimeLabel]. Puro.
 */
fun formatReminderTime(minutes: Int): String {
    val m = ((minutes % 1440) + 1440) % 1440
    return "${(m / 60).toString().padStart(2, '0')}:${(m % 60).toString().padStart(2, '0')}"
}

/**
 * O horário como a pessoa lê, no relógio da região do aparelho: "07:00" (Brasil) · "7:00 AM" (Estados
 * Unidos). [minutes] desde a meia-noite.
 */
fun familyReminderTimeLabel(minutes: Int): String =
    RegionalFormat.formatTime((((minutes % 1440) + 1440) % 1440) * 60_000L, TimeZone.UTC)

/**
 * `true` quando o sistema está barrando as notificações do app (recusadas ou desligadas nos ajustes);
 * relido ao voltar para o app. Nunca pedida **não** é barrada. Só lê: não abre diálogo nenhum. Feito
 * para o `notificationsBlocked` da [FamilySettingsScreen].
 */
@Composable
fun rememberFamilyNotificationsBlocked(): Boolean {
    val state = rememberPermissionState(AppPermission.NOTIFICATIONS, requestOnFirstAppearance = false)
    LifecycleResumeEffect(state) {
        state.refresh()
        onPauseOrDispose { }
    }
    return familyNotificationsBlocked(state.status)
}

/** A regra do [rememberFamilyNotificationsBlocked]. Pura. */
fun familyNotificationsBlocked(status: PermissionStatus): Boolean =
    status == PermissionStatus.DENIED || status == PermissionStatus.PERMANENTLY_DENIED

/** Um lembrete da seção "Lembretes" de Configurações (o app acrescenta os seus). */
data class FamilyReminderSetting(
    val id: String,
    val title: String,
    val frequency: String,
    val enabled: Boolean,
    val timeMinutes: Int,
    val onEnabledChange: (Boolean) -> Unit,
    val onTimeChange: (Int) -> Unit,
    val times: List<Int> = FamilyReminderTimes,
)

/**
 * Onde uma seção extra do app entra em [FamilySettingsScreen] (2.357.0). As seções do kit ficam
 * sempre na ordem do protótipo; a do app entra logo DEPOIS da âncora escolhida (âncora ausente — sem
 * lembretes, sem cópia, sem Premium — não some com a seção: ela entra no mesmo ponto da ordem).
 */
enum class FamilySettingsSlot {
    /** Depois de "Aparência". */
    AFTER_APPEARANCE,

    /** Depois de "Tamanho da letra". */
    AFTER_TEXT_SIZE,

    /** Depois de "Lembretes". */
    AFTER_REMINDERS,

    /** Depois de "Cópia de segurança" — antes de "Assinatura". O default. */
    AFTER_BACKUP,

    /** Depois de "Assinatura" (fim da tela). */
    AFTER_SUBSCRIPTION,
}

/**
 * Uma seção do APP em Configurações, no desenho do kit (2.357.0): o rótulo ([FamilyEyebrow]) e a lista
 * ([FamilyList]) com as linhas que o app monta — `row(...)` (com `FamilySwitch` no `trailing` para
 * liga/desliga) ou `custom { }`.
 *
 * ```kotlin
 * FamilySettingsSection("privacidade", "Privacidade") {
 *     row("Bloquear o app", "Pede a digital ou o PIN ao abrir",
 *         leading = { FamilyRowBadge(FamilyIcons.Lock) },
 *         trailing = { FamilySwitch(bloqueio, onBloqueio) },
 *         onClick = { onBloqueio(!bloqueio) }, role = Role.Switch, testTag = "config-bloquear")
 * }
 * ```
 *
 * @param id estável; vira o id `config-secao-<id>` da seção.
 * @param slot onde a seção entra ([FamilySettingsSlot.AFTER_BACKUP] = antes de "Assinatura").
 */
class FamilySettingsSection(
    val id: String,
    val title: String,
    val slot: FamilySettingsSlot = FamilySettingsSlot.AFTER_BACKUP,
    val rows: FamilyListScope.() -> Unit,
)

/** As seções de [sections] que entram depois de [slot], na ordem em que o app as passou. Puro. */
fun familySettingsSectionsAt(sections: List<FamilySettingsSection>, slot: FamilySettingsSlot): List<FamilySettingsSection> =
    sections.filter { it.slot == slot }

@Composable
private fun ExtraSettingsSections(sections: List<FamilySettingsSection>, slot: FamilySettingsSlot) {
    familySettingsSectionsAt(sections, slot).forEach { section ->
        FamilyEyebrow(section.title)
        FamilyList(modifier = Modifier.testTag("config-secao-${section.id}"), content = section.rows)
    }
}

/** O que a seção "Cópia de segurança" faz (`null` em Configurações = app sem dado do usuário: some). */
data class FamilyBackupActions(val onMakeBackup: () -> Unit, val onRestoreBackup: () -> Unit)

/**
 * **Configurações** (02 §4): Aparência (Igual ao do aparelho / Claro / Escuro — o único lugar do tema),
 * Tamanho da letra (A− barra A+ com prévia em Fraunces), Lembretes ([reminders] + linhas do app em
 * [extraReminderRows]), Cópia de segurança ([backup] — some se `null`), Assinatura (linha Premium).
 *
 * @param textPreview a frase da prévia do tamanho de letra — da TRADUÇÃO embarcada, nunca do protótipo.
 * @param extraSections seções do APP no desenho do kit (2.357.0; ex.: "Privacidade → Bloquear o app"),
 *   cada uma no seu [FamilySettingsSlot]. Ver [FamilySettingsSection].
 * @param notificationsBlocked o sistema está barrando as notificações
 *   ([rememberFamilyNotificationsBlocked]): a seção Lembretes mostra o aviso com "Abrir configurações",
 *   os lembretes aparecem DESLIGADOS (é o que acontece de fato) e tocar neles abre os ajustes, sem mexer
 *   na escolha guardada — liberada a notificação, voltam ligados. Ids `config-notificacao-bloqueada`,
 *   `config-notificacao-abrir`. O app deve reagendar os lembretes ao voltar (`ON_RESUME`).
 * @param onOpenNotificationSettings default = a tela de notificações deste app nos ajustes do aparelho.
 * @param premiumSubtitle como na [FamilyMoreScreen]: passe o mesmo texto nas duas.
 * Ids `config-tema-<system|light|dark>`, `config-letra-menos`/`-mais`, `config-lembrete-<id>`,
 * `config-lembrete-<id>-horario`, `config-copia-fazer`, `config-copia-restaurar`, `config-premium`.
 */
@Composable
fun FamilySettingsScreen(
    onBack: () -> Unit,
    themeController: ThemeModeController,
    textScaleController: TextScaleController,
    textPreview: String,
    onPremium: (() -> Unit)?,
    modifier: Modifier = Modifier,
    reminders: List<FamilyReminderSetting> = emptyList(),
    extraReminderRows: FamilyListScope.() -> Unit = {},
    backup: FamilyBackupActions? = null,
    isPremium: Boolean = rememberIsPremium(),
    planName: String? = null,
    toastState: FamilyToastState? = null,
    extraSections: List<FamilySettingsSection> = emptyList(),
    notificationsBlocked: Boolean = false,
    onOpenNotificationSettings: () -> Unit = { getUrlLauncher().openNotificationSettings() },
    premiumSubtitle: String? = null,
) {
    val c = FamilyTheme.colors
    val mode by themeController.mode.collectAsState()
    val scale by textScaleController.scale.collectAsState()
    var timeSheetFor by remember { mutableStateOf<String?>(null) }

    FamilyScaffold(modifier.testTag("config-tela"), topBar = { FamilySubTopBar(familiaString(Res.string.familia_settings), onBack) }, toastState = toastState) { inner ->
        Column(
            Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FamilyEyebrow(familiaString(Res.string.familia_appearance))
            val themes = listOf(
                Triple(ThemeMode.SYSTEM, familiaString(Res.string.familia_theme_system), FamilyIcons.Vibrate),
                Triple(ThemeMode.LIGHT, familiaString(Res.string.familia_theme_light), FamilyIcons.Sun),
                Triple(ThemeMode.DARK, familiaString(Res.string.familia_theme_dark), FamilyIcons.Moon),
            )
            FamilyList {
                themes.forEach { (m, label, icon) ->
                    row(
                        label,
                        leading = { Icon(icon, null, tint = c.mu, modifier = Modifier.size(24.dp)) },
                        trailing = { FamilyRadio(mode == m) },
                        onClick = { themeController.setMode(m) },
                        role = Role.RadioButton,
                        testTag = "config-tema-${m.storageValue}",
                        selected = mode == m,
                    )
                }
            }
            ExtraSettingsSections(extraSections, FamilySettingsSlot.AFTER_APPEARANCE)

            FamilyEyebrow(familiaString(Res.string.familia_text_size))
            FamilyCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TextSizeButton("A−", familiaString(Res.string.familia_text_smaller), scale.canDecrease, "config-letra-menos") { textScaleController.decrease() }
                    FamilyProgress(scale.step / TextScale.STEPS.toFloat(), Modifier.weight(1f), contentDescription = familiaString(Res.string.familia_text_size))
                    TextSizeButton("A+", familiaString(Res.string.familia_text_larger), scale.canIncrease, "config-letra-mais") { textScaleController.increase() }
                }
                Text(textPreview, style = FamilyTheme.type.h2.copy(fontWeight = FontWeight.Normal), color = c.fg)
            }
            ExtraSettingsSections(extraSections, FamilySettingsSlot.AFTER_TEXT_SIZE)

            if (reminders.isNotEmpty()) {
                FamilyEyebrow(familiaString(Res.string.familia_reminders))
                val timeLabel = familiaString(Res.string.familia_reminder_time)
                val toggleLabel = familiaString(Res.string.familia_toggle_reminder)
                if (notificationsBlocked) {
                    FamilyCard(style = FamilyCardStyle.TINT, gap = 12.dp, modifier = Modifier.testTag("config-notificacao-bloqueada")) {
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(FamilyIcons.Alert, null, tint = c.acd, modifier = Modifier.size(22.dp))
                            Text(familiaString(Res.string.familia_notifications_blocked), style = FamilyTheme.type.sm, color = c.fg)
                        }
                        FamilyButton(familiaString(Res.string.familia_open_settings), onOpenNotificationSettings, variant = FamilyButtonVariant.OUTLINE, small = true, testTag = "config-notificacao-abrir")
                    }
                }
                FamilyList {
                    reminders.forEach { r ->
                        val on = r.enabled && !notificationsBlocked
                        val toggle: () -> Unit = { if (notificationsBlocked) onOpenNotificationSettings() else r.onEnabledChange(!r.enabled) }
                        row(
                            r.title, r.frequency,
                            leading = { FamilyRowBadge(FamilyIcons.Bell) },
                            trailing = { FamilySwitch(on, { toggle() }, contentDescription = toggleLabel) },
                            onClick = toggle,
                            role = Role.Switch,
                            selected = on,
                            testTag = "config-lembrete-${r.id}",
                        )
                        row(
                            timeLabel,
                            leading = { FamilyRowBadge(FamilyIcons.Clock) },
                            trailing = { Text(familyReminderTimeLabel(r.timeMinutes), style = FamilyTheme.type.h2, color = c.acd) },
                            onClick = { timeSheetFor = r.id },
                            enabled = on,
                            testTag = "config-lembrete-${r.id}-horario",
                        )
                    }
                    extraReminderRows()
                }
            }
            ExtraSettingsSections(extraSections, FamilySettingsSlot.AFTER_REMINDERS)

            if (backup != null) {
                FamilyEyebrow(familiaString(Res.string.familia_backup))
                val makeT = familiaString(Res.string.familia_backup_make)
                val makeS = familiaString(Res.string.familia_backup_make_sub)
                val restT = familiaString(Res.string.familia_backup_restore)
                val restS = familiaString(Res.string.familia_backup_restore_sub)
                FamilyList {
                    row(makeT, makeS, leading = { FamilyRowBadge(FamilyIcons.Download) }, trailing = { FamilyRowChevron() }, onClick = backup.onMakeBackup, testTag = "config-copia-fazer")
                    row(restT, restS, leading = { FamilyRowBadge(FamilyIcons.Upload) }, trailing = { FamilyRowChevron() }, onClick = backup.onRestoreBackup, testTag = "config-copia-restaurar")
                }
            }
            ExtraSettingsSections(extraSections, FamilySettingsSlot.AFTER_BACKUP)

            if (onPremium != null) {
                FamilyEyebrow(familiaString(Res.string.familia_subscription))
                val sub = premiumSubtitle?.takeIf { !isPremium } ?: familyPremiumSubtitle(isPremium, planName)
                val premiumT = familiaString(Res.string.familia_premium)
                FamilyList {
                    row(premiumT, sub, leading = { FamilyRowBadge(FamilyIcons.Star) }, trailing = { FamilyRowChevron() }, onClick = onPremium, testTag = "config-premium")
                }
            }
            ExtraSettingsSections(extraSections, FamilySettingsSlot.AFTER_SUBSCRIPTION)
        }
    }

    reminders.firstOrNull { it.id == timeSheetFor }?.let { r ->
        FamilyTimeSheet(selected = r.timeMinutes, times = r.times, onSelect = r.onTimeChange, onDone = { timeSheetFor = null })
    }
}

@Composable
private fun TextSizeButton(label: String, description: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val c = FamilyTheme.colors
    val shape = androidx.compose.foundation.shape.CircleShape
    androidx.compose.foundation.layout.Box(
        Modifier
            .size(48.dp)
            .androidxClip(shape)
            .background(c.sf)
            .border(1.dp, c.ln, shape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        // "A−" 15 e "A+" 22 no protótipo — fixos (o botão não cresce com a letra que ele muda).
        Text(
            label,
            style = FamilyTheme.type.body.copy(fontWeight = FontWeight.Bold, fontSize = if (label == "A+") 22.sp else 15.sp),
            color = if (enabled) c.fg else c.mu,
        )
    }
}

/** Folha "Horário do lembrete": chips em 3 colunas + "Pronto". Ids `horario-<HHMM>`, `horario-pronto`. */
@Composable
fun FamilyTimeSheet(selected: Int, times: List<Int>, onSelect: (Int) -> Unit, onDone: () -> Unit) {
    FamilySheet(
        onDismiss = onDone,
        testTag = "horario-folha",
        footer = { FamilyButton(familiaString(Res.string.familia_done), onDone, testTag = "horario-pronto") },
    ) {
        Text(familiaString(Res.string.familia_reminder_time_title), style = FamilyTheme.type.h2, color = FamilyTheme.colors.fg)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            times.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { t ->
                        FamilyChip(familyReminderTimeLabel(t), selected = t == selected, onClick = { onSelect(t) }, modifier = Modifier.weight(1f), testTag = "horario-${formatReminderTime(t).replace(":", "")}")
                    }
                    repeat(3 - row.size) { androidx.compose.foundation.layout.Box(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * **Outros apps** (02 §6): os irmãos da família vindos do Nexus (`/public/developer`), sem o próprio
 * app; toque → página na loja do aparelho. Ids `outros-<slug>`.
 *
 * Só para os 12 apps cristãos (lê [FamilyTheme.app]). App com identidade própria usa a sobrecarga com
 * `catalog` — ou esconde a linha no "Mais" (`onOtherApps = null`).
 */
@Composable
fun FamilyOtherAppsScreen(onBack: () -> Unit, modifier: Modifier = Modifier, current: FamilyApp = FamilyTheme.app) =
    FamilyOtherAppsScreen(onBack = onBack, catalog = FamilyApp.entries, modifier = modifier, current = current)

/**
 * **Outros apps** de um [catalog] qualquer (2.358.0): os apps do catálogo publicados no Nexus
 * (casados pelo nome, sem acento e sem caixa), sem o [current], com o ícone de cada identidade.
 * Default de catálogo para o app em vigor: [familyOtherAppsCatalogFor] — os 12 cristãos para app da
 * família, **vazio** para app de fora (esconda a linha do menu com `onOtherApps = null` ou use
 * [loadFamilyOtherApps] para decidir). Falha de rede mostra o erro com "Tentar de novo" (id
 * `outros-erro`); nenhum publicado, o vazio (id `outros-vazio`). Ids `outros-<slug>`.
 */
@Composable
fun FamilyOtherAppsScreen(
    onBack: () -> Unit,
    catalog: List<FamilyAppIdentity>,
    modifier: Modifier = Modifier,
    current: FamilyAppIdentity = FamilyTheme.identity,
) {
    var apps by remember { mutableStateOf<List<Pair<FamilyAppIdentity, DeveloperApp>>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(current, catalog, attempt) {
        failed = false
        apps = null
        val loaded = loadFamilyOtherAppsOrNull(current, catalog)
        apps = loaded
        failed = loaded == null
    }
    FamilyScaffold(modifier.testTag("outros-tela"), topBar = { FamilySubTopBar(familiaString(Res.string.familia_other_apps), onBack) }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp)) {
            val list = apps
            if (failed) {
                FamilyErrorState(onRetry = { attempt++ }, testTag = "outros-erro")
            } else if (list != null && list.isEmpty()) {
                FamilyEmptyState(
                    icon = FamilyIcons.Grid,
                    title = familiaString(Res.string.familia_other_apps_empty_title),
                    message = familiaString(Res.string.familia_other_apps_empty_text),
                    testTag = "outros-vazio",
                )
            } else if (list == null) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { repeat(4) { FamilySkeleton(76.dp) } }
            } else {
                val see = familiaString(Res.string.familia_see)
                FamilyList {
                    list.forEach { (fam, dev) ->
                        row(
                            dev.name.ifBlank { fam.displayName },
                            dev.description.takeIf { it.isNotBlank() },
                            leading = { FamilyAppIcon(fam.icon, 52.dp) },
                            trailing = { FamilyPill(see) },
                            onClick = { dev.primaryStoreUrl()?.let { getUrlLauncher().openUrl(it) } },
                            testTag = "outros-${fam.slug}",
                        )
                    }
                }
            }
        }
    }
}

/**
 * Os outros apps da família publicados (com link de loja), na ordem do Nexus. Lista vazia = esconda
 * "Outros apps" do menu (`onOtherApps = null`).
 */
suspend fun loadFamilyOtherApps(current: FamilyApp): List<Pair<FamilyApp, DeveloperApp>> =
    loadFamilyOtherApps(current, FamilyApp.entries).map { (id, dev) -> (id as FamilyApp) to dev }

/**
 * Os apps de [catalog] publicados (com link de loja), sem [current], na ordem do Nexus (2.358.0).
 * Catálogo vazio não consulta a rede e devolve vazio. Lista vazia = esconda "Outros apps" do menu — e
 * falha de rede também volta vazia aqui; para separar as duas, [loadFamilyOtherAppsOrNull].
 */
suspend fun loadFamilyOtherApps(
    current: FamilyAppIdentity,
    catalog: List<FamilyAppIdentity> = familyOtherAppsCatalogFor(current),
): List<Pair<FamilyAppIdentity, DeveloperApp>> = loadFamilyOtherAppsOrNull(current, catalog).orEmpty()

/** Como [loadFamilyOtherApps], com `null` quando a leitura falhou (sem internet, servidor fora). */
suspend fun loadFamilyOtherAppsOrNull(
    current: FamilyAppIdentity,
    catalog: List<FamilyAppIdentity> = familyOtherAppsCatalogFor(current),
): List<Pair<FamilyAppIdentity, DeveloperApp>>? {
    if (catalog.none { it != current }) return emptyList()
    return DeveloperInfoService.fetchAppsOrNull()?.let { selectFamilyOtherApps(it, current, catalog) }
}

/**
 * A escolha de [loadFamilyOtherApps] sobre a lista do Nexus já baixada: casa cada item com o
 * [catalog] pelo nome (sem acento e sem caixa), tira o [current] e quem não tem link de loja, um por
 * identidade. Pura.
 */
fun selectFamilyOtherApps(
    published: List<DeveloperApp>,
    current: FamilyAppIdentity,
    catalog: List<FamilyAppIdentity>,
): List<Pair<FamilyAppIdentity, DeveloperApp>> {
    val byName = catalog.associateBy { foldForSearch(it.displayName) }
    return published
        .mapNotNull { dev -> byName[foldForSearch(dev.name)]?.let { it to dev } }
        .filter { (id, dev) -> id != current && dev.primaryStoreUrl() != null }
        .distinctBy { it.first.slug }
}

private fun DeveloperApp.primaryStoreUrl(): String? = resolveStoreUrl().takeIf { it.isNotBlank() }

/**
 * **Sobre** (02 §7): a `AboutScreen` da kmplib nas cores do app (ícone, nome, versão, Termos,
 * Privacidade, Desenvolvido por), com a 4ª linha "Sobre a tradução" só quando [onAboutTranslation]
 * existe (crédito exigido pela licença CC BY — D9). Banner no rodapé sem Premium.
 *
 * @param extraLinks linhas a mais do app, DEPOIS de "Sobre a tradução" (2.357.0) — ex.: "Fontes dos
 *   mapas" no Atlas: `listOf(AboutExtraLink("Fontes dos mapas", "sobre-btn-fontes", onClick = …))`.
 *   Crédito de dado/licença, nada de "Desenvolvido por"/Termos/Privacidade (já estão aqui).
 * @param refundPolicyUrl "Política de reembolso", entre a Privacidade e o "Desenvolvido por", para o app que vende.
 *   Em branco (padrão), a linha não aparece. Ao informar, tire a linha extra que fazia esse papel em [extraLinks].
 */
@Composable
fun FamilyAboutScreen(
    onBack: () -> Unit,
    termsUrl: String,
    privacyUrl: String,
    onDevelopedBy: () -> Unit,
    modifier: Modifier = Modifier,
    appName: String = FamilyTheme.identity.displayName,
    onAboutTranslation: (() -> Unit)? = null,
    extraLinks: List<AboutExtraLink> = emptyList(),
    refundPolicyUrl: String = "",
) {
    val label = familiaString(Res.string.familia_about_translation)
    AboutScreen(
        onBack = onBack,
        termsUrl = termsUrl,
        privacyUrl = privacyUrl,
        onDevelopedByClick = onDevelopedBy,
        modifier = modifier,
        appName = appName,
        appIcon = androidx.compose.ui.graphics.vector.rememberVectorPainter(FamilyTheme.identity.icon),
        bottomBar = { SubscreenBanner() },
        extraLinks = familyAboutLinks(onAboutTranslation?.let { AboutExtraLink(label, "sobre-btn-traducao", onClick = it) }, extraLinks),
        refundPolicyUrl = refundPolicyUrl,
    )
}

/** As linhas extras do Sobre: "Sobre a tradução" (quando há) e depois as do app, sem id repetido. Puro. */
fun familyAboutLinks(translation: AboutExtraLink?, extra: List<AboutExtraLink>): List<AboutExtraLink> =
    (listOfNotNull(translation) + extra).distinctBy { it.testTag }

/** Em que ponto está a leitura do crédito da tradução ([FamilyTranslationScreen]). */
enum class FamilyTranslationState { LOADING, READY, ERROR }

/**
 * "Sobre a tradução": nome, licença, crédito e link, lidos da tabela `meta` do banco embarcado (o
 * app passa os valores — este módulo não depende do `kmplib-bible`). Ids `traducao-*`.
 *
 * @param state enquanto o app lê o banco, `LOADING` (esqueleto; o topo com o voltar já está lá); se a
 *   leitura falhou, `ERROR` com "Tentar de novo" ([onRetry]). Nos dois, os textos são ignorados.
 */
@Composable
fun FamilyTranslationScreen(
    onBack: () -> Unit,
    name: String,
    license: String,
    credit: String,
    url: String?,
    modifier: Modifier = Modifier,
    state: FamilyTranslationState = FamilyTranslationState.READY,
    onRetry: () -> Unit = {},
) {
    val c = FamilyTheme.colors
    FamilyScaffold(modifier.testTag("traducao-tela"), topBar = { FamilySubTopBar(familiaString(Res.string.familia_about_translation), onBack) }) { inner ->
        Column(Modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state == FamilyTranslationState.LOADING) FamilySkeleton(220.dp)
            if (state == FamilyTranslationState.ERROR) FamilyErrorState(onRetry, testTag = "traducao-erro")
            if (state == FamilyTranslationState.READY) FamilyCard(large = true, gap = 14.dp) {
                Text(name, style = FamilyTheme.type.h1, color = c.fg)
                FamilyPill(license)
                Text(credit, style = FamilyTheme.type.body, color = c.fg)
                if (!url.isNullOrBlank()) {
                    FamilyButton(url, { getUrlLauncher().openUrl(url) }, variant = FamilyButtonVariant.OUTLINE, small = true, icon = FamilyIcons.Globe, testTag = "traducao-link")
                }
            }
        }
    }
}

/** **Enviar feedback** (D4): a `FeedbackScreen` da kmplib, nas cores do app, com o banner no rodapé. */
@Composable
fun FamilyFeedbackScreen(onBack: () -> Unit, onSent: (() -> Unit)? = null) {
    val c = FamilyTheme.colors
    FeedbackScreen(onBack = onBack, primaryColor = c.ac, backgroundColor = c.bg, cardColor = c.sf, bottomBar = { SubscreenBanner() }, onFeedbackSent = onSent)
}

/** **Desenvolvido por** + contato (D5): a `DeveloperScreen` da kmplib, nas cores do app, com o banner. */
@Composable
fun FamilyDeveloperScreen(onBack: () -> Unit) {
    val c = FamilyTheme.colors
    DeveloperScreen(onBack = onBack, primaryColor = c.ac, backgroundColor = c.bg, cardColor = c.sf, bottomBar = { SubscreenBanner() })
}

/** Conteúdo de tela com rolagem e o padding do `.ct` (8 18 24, gap 14). */
@Composable
fun FamilyScreenColumn(inner: androidx.compose.foundation.layout.PaddingValues, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxSize().padding(inner).verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        content = content,
    )
}
