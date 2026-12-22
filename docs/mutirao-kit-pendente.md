# `mutirao-kit`: textos prontos para aplicar depois de compilar

O catálogo e o mapa moram no repo do studio e só mudam com a versão publicada. Número provisório: 2.403.0. Trocar em
todos os pontos se sair outra versão. Este arquivo sai quando os textos forem aplicados.

## 1. Compilar e testar (nada disto foi executado)

```bash
./gradlew compileKotlinIosArm64 compileDebugKotlinAndroid -Pkmplib.forceAppleTargets=true   # conferir SKIPPED
./gradlew :kmplib-platform:testDebugUnitTest :kmplib-monetization:testDebugUnitTest :kmplib-core:testDebugUnitTest \
          :kmplib-mask:testDebugUnitTest :kmplib-widget:testDebugUnitTest :kmplib-familia:testDebugUnitTest
```

Conferir o nome do módulo de `mask` e `central`. Depois: revisão de segurança do diff de `monetization/`, bump em
`gradle.properties`, pisos, catálogo, mapa e casca-mobile.

## 2. `docs/pisos.yaml` (no topo da lista)

```yaml
  - versao: 2.403.0
    motivo: "compra concluída sem o acesso aparecer era mostrada como assinatura ativada"
    simbolos: [PaywallHost, PaywallViewModel, FamilyPremiumScreen]

  - versao: 2.403.0
    motivo: "iOS: 1ª leitura da permissão de notificação voltava negada e o lembrete não era agendado (use currentPermission())"
    padrao: 'hasPermission\(\)'
    rotulo: "lembrete que confere hasPermission()"

  - versao: 2.403.0
    motivo: "kit da família: boas-vindas, folhas e diálogos cortavam os botões com letra grande; Outros apps ficava em branco sem internet"
    simbolos: [FamilyOnboarding, FamilyShareSheet, FamilyConfirmDialog, FamilyOtherAppsScreen]
```

## 3. Catálogo, `SKILL.md` (índice)

Versão **2.403.0** no cabeçalho, e acrescentar no início da linha de cada módulo:

- **platform:** 2.403.0: `NotificationScheduler.currentPermission()` (use no lugar do `hasPermission()` antes de agendar),
  `cancelNotifications(ids)`, `scheduleRegistryState()`/`acknowledgeUnreadableRegistry()`, ícone pelo meta-data
  `br.com.codecacto.kmplib.notification_icon`; `ShareHandler.shareImageWithText`, `cleanUpSharedFiles()`;
  `TtsController.lastFailure`.
- **monetization:** 2.403.0: `PurchaseErrorCode.PAID_WITHOUT_ACCESS` e `EntitlementProvider.refreshFromStore()`.
- **core:** 2.403.0: `AppPreferences.removeConfirmed(key)`/`clearConfirmed()`.
- **mask:** 2.403.0: `InternationalPhoneOutputTransformation(defaultRegion)`.
- **widget:** 2.403.0: `Widgets.scheduleDailyRefresh(enabled, extraTimes)`.
- **central/developer:** 2.403.0: `DeveloperInfoService.fetchAppsOrNull()`.
- **familia:** 2.403.0: `FamilySheet`/`FamilyDialog(footer)`, `FamilySettingsScreen(notificationsBlocked)`,
  `rememberFamilyNotificationsBlocked()`, `FamilyShareSheet(onCopied)`, `FamilySharePayload.shareText`,
  `FamilyToastKind`, `FamilyTranslationScreen(state, onRetry)`, `loadFamilyOtherAppsOrNull`, `familyReminderTimeLabel`,
  `premiumSubtitle`, `note`, `FamilyBackupMessages.saveFailed`.

## 4. Catálogo, `references/familia.md` (seção nova)

### O que o app precisa passar (2.403.0)

```kotlin
FamilySettingsScreen(
    …,
    notificationsBlocked = rememberFamilyNotificationsBlocked(),
    premiumSubtitle = textoDoPremium,          // o mesmo na FamilyMoreScreen
)

FamilyShareSheet(
    payload = FamilySharePayload(png, "versiculo.png", copyText = texto, shareText = legenda),
    onDismiss = ::fechar,
    onResult = { it?.let { m -> toast.show(m) } },
    onCopied = {},                             // copiar não conta como compartilhar
    onShared = { anuncios.depoisDeCompartilhar() },
)

FamilyDialog(onDismiss = ::fechar, footer = { Botoes() }) { Campos() }   // miolo sem rolagem própria

toast.show(mensagens.saveFailed, FamilyToastKind.ERROR)
toast.show("Apagado.", FamilyToastKind.INFO, actionLabel = "Desfazer") { desfazer() }
```

`FamilySheet`/`FamilyDialog` sem `footer` seguem sem rolagem: quem tem formulário deve passar os botões nele. Sem
`onCopied`, o "Copiar" continua chamando `onShared(COPY)`.

## 5. Catálogo, `references/platform.md`

```kotlin
if (scheduler.currentPermission()) scheduler.scheduleDailyNotification(…)
scheduler.cancelNotifications(ids)
if (scheduler.scheduleRegistryState() == ScheduleRegistryState.UNREADABLE) {
    reagendarTudo(); scheduler.acknowledgeUnreadableRegistry()
}
val limpeza = getShareHandler().cleanUpSharedFiles(olderThanMillis = 0L)   // limpeza.isComplete
```

```xml
<meta-data android:name="br.com.codecacto.kmplib.notification_icon" android:resource="@drawable/ic_notificacao" />
```

## 6. Catálogo, `references/monetization.md`

`PurchaseOutcome.Ativado` passou a garantir assinatura ativa. Compra concluída sem acesso devolve
`Falha(code = PAID_WITHOUT_ACCESS)`: mostre como espera e ofereça "Restaurar compras", nunca como recusa. Quem compra
direto pelo `PurchaseManager.repository` não tem essa conferência.

## 7. Mapa, `docs/47-mapa-das-bibliotecas.md`

Versão 2.403.0 na linha da kmplib. No índice "Preciso de…":

| Preciso de | kmplib | weblib | backlib |
|---|---|---|---|
| Saber se o aparelho deixa notificar, certo já na 1ª leitura | platform · `NotificationScheduler.currentPermission()` | — | — |
| Ícone próprio na notificação local | platform · meta-data `br.com.codecacto.kmplib.notification_icon` | — | — |
| Confirmar que o dado apagado saiu mesmo do aparelho | core · `AppPreferences.removeConfirmed`/`clearConfirmed`; platform · `cleanUpSharedFiles` | — | — |
| Mandar imagem com texto junto | platform · `ShareHandler.shareImageWithText` | — | — |
| Aviso com "Desfazer" no kit da família | familia · `FamilyToastState.show(message, kind, actionLabel, onAction)` | — | — |
| Tela de lembretes que avisa que a notificação está bloqueada | familia · `FamilySettingsScreen(notificationsBlocked)` | — | — |

Em "O que NÃO tem": gravação de áudio que sobrevive a uma ligação e passa de 1 hora (`AudioRecorder`, ver backlog).
