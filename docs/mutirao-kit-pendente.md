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

**Validar no Mac (só com aparelho ou simulador):**

- compra promovida da App Store: trava, portão de pais e resultado, com o app aberto e com o app fechado;
- compra promovida: que `category` a RevenueCat devolve para assinatura e para item avulso (`UNKNOWN` conta como
  assinatura; ver `docs/backlog.md`);
- troca e saída de conta com assinante (Android e iOS): premium da conta anterior some, sem anúncio piscar.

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
    motivo: "paywall podia travar em 'comprando' e abrir segunda cobrança com a primeira em dúvida"
    simbolos: [PaywallHost, PaywallViewModel, FamilyPremiumScreen]

  - versao: 2.403.0
    motivo: "na troca ou saída de conta, resposta atrasada da loja podia mostrar o premium da conta anterior"
    simbolos: [bindIdentity, bindStoreSubject, syncIdentity]

  - versao: 2.403.0
    motivo: "kit da família: boas-vindas, folhas e diálogos cortavam os botões com letra grande; Outros apps ficava em branco sem internet"
    simbolos: [FamilyOnboarding, FamilyShareSheet, FamilyConfirmDialog, FamilyOtherAppsScreen]
```

## 3. Catálogo, `SKILL.md` (índice)

Versão **2.403.0** no cabeçalho, e acrescentar no início da linha de cada módulo:

- **platform:** 2.403.0: `ParentalGate.awaitPassOrRecent()`; `NotificationScheduler.currentPermission()` (use no lugar do `hasPermission()` antes de agendar),
  `cancelNotifications(ids)`, `scheduleRegistryState()`/`acknowledgeUnreadableRegistry()`, ícone pelo meta-data
  `br.com.codecacto.kmplib.notification_icon`; `ShareHandler.shareImageWithText`, `cleanUpSharedFiles()`;
  `TtsController.lastFailure`.
- **monetization:** 2.403.0: `PurchaseErrorCode.PAID_WITHOUT_ACCESS` e `EntitlementProvider.refreshFromStore()`;
  `StoreSubscriptionReader.readSubscriptionFromStore()` (`null` = a loja não respondeu); `PurchaseGuard` (trava pública
  contra a segunda cobrança); `checkSubscriptionAtStore()`; `DailyQuotaStore` só zera quando a data avança.
- **core:** 2.403.0: `AppPreferences.removeConfirmed(key)`/`clearConfirmed()` (implementação escrita à mão devolve `false`
  até sobrescrever).
- **mask:** 2.403.0: `InternationalPhoneOutputTransformation(defaultRegion)`.
- **widget:** 2.403.0: `Widgets.scheduleDailyRefresh(enabled, extraTimes)`.
- **ui:** 2.403.0: `AttachmentPickerLauncher.launch(requestId)` e `PickedAttachment.requestId` (um seletor para vários
  registros; não guarde "o item tocado" na tela).
- **sync:** 2.403.0: `UnreadableLocalData.onFound`, `LocalRepository.unreadableIds()`/`observeUnreadableCount()`.
- **central/feedback:** 2.403.0: `emailOnly` (ligado no modo infantil); sem política declarada, segue o idioma da tela. App
  GLOBAL continua declarando `FeedbackContactPolicy.forStoreReach("GLOBAL")`.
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

`cancelAllNotifications()` no Android com registro ilegível cancela pelos ids guardados à parte. Se eles também não
existirem (registro gravado antes da 2.403.0), o estado continua `UNREADABLE`: cancele pelos ids que o app conhece.
`ShareHandler` escrito à mão responde limpeza incompleta até sobrescrever `cleanUpSharedFiles`.

```xml
<meta-data android:name="br.com.codecacto.kmplib.notification_icon" android:resource="@drawable/ic_notificacao" />
```

## 6. Catálogo, `references/monetization.md`

`PurchaseOutcome.Ativado` passou a garantir assinatura ativa. Compra concluída sem acesso devolve
`Falha(code = PAID_WITHOUT_ACCESS)`: mostre como espera e ofereça "Restaurar compras", nunca como recusa.

- **Compra direta** (`PurchaseManager.repository.purchasePackage`/`changeSubscription`): continua `Success`, agora com o
  `subscriptionInfo` relido sem cache. Libere só com `subscriptionInfo.isActive`. `purchase(productId)` não mudou.
- **Compra em dúvida** (pendente, paga sem acesso, resposta perdida): regra única na `PurchaseGuard`, gravada no aparelho.
  Pendente e pago sem acesso não liberam nenhum plano por 72 h, salvo a loja mostrar a assinatura. Resposta perdida, ou
  72 h vencidas: o toque em comprar pergunta "Você concluiu o pagamento anterior?", e só o "não" libera. O tempo e o
  "Restaurar" sem resultado não apagam a dúvida. **Compra avulsa e consumível ficam fora da trava.**
- **Tela própria sobre o `PaywallViewModel`** (sem `PaywallHost` nem `FamilyPremiumScreen`): ponha
  `PreviousPurchaseQuestionHost(viewModel)` na tela e a pergunta aparece em diálogo. Sem ele, a pergunta sai em
  `state.error`, e tocar de novo em assinar o mesmo plano (de 2 s a 5 min depois) vale como "não concluí". Por isso a
  tela própria **precisa** mostrar `state.error` com o botão de assinar disponível.
  Conferido por leitura nos 10 apps nesse caso em 22/dez/2026: super8, super8-nova, Todos a Bordo, AppDoPersonal,
  Combinado, MinhaBoleia, MinhaVistoria, PontoDeOuro, ProSolari e Vitalis. Todos mostram. Na **MinhaVistoria** o erro
  fica no fim da rolagem e o botão no rodapé fixo: em tela baixa a mensagem pode ficar fora da vista. Ao tocar nela,
  use o `PreviousPurchaseQuestionHost` ou suba o erro para junto do botão.
- **Conta:** com `bindIdentity`/`bindStoreSubject`, `premiumStatus` volta a `Unknown` na troca e na saída, até a loja
  responder pela conta certa; `isPremium` e `shouldShowAds` ficam `false` nessa espera. Decida por `premiumStatus` ou
  `awaitPremiumResolved()`. Dublê ou repositório próprio só participa se sobrescrever `subscriptionReading`.
- **Compra promovida da App Store:** mesma trava; com dúvida ou folha aberta, é descartada.
- **Prazos:** 15 s em cada leitura e na identidade, 20 s para confirmar a compra, 60 s na restauração (contados depois do
  portão de pais), nenhum na folha de compra.
- **Restaurar** só responde `Ativado` com a assinatura ativa.
- **Repositório direto:** `PurchaseManager.repository?.checkSubscriptionAtStore()` separa "sem assinatura" de "sem resposta".
- **Portão de pais:** rota que já o exige e depois restaura não pergunta duas vezes em 2 minutos. A passagem recente
  (`ParentalGate.awaitPassOrRecent()`) serve só para restaurar ou para a continuação imediata da mesma tela. Compra, link
  externo, conta e exclusão de dados usam sempre `awaitPass()`.

### Migração de paywall próprio

**A. Para o da lib (preferido).** Apague o ViewModel e a tela, declare `PaywallViewModel(provider, config, alerts)` e abra
`PaywallHost(viewModel, onClose, onOpenDeveloper)`. O resto (trava, orientação, prazos, textos) vem junto.

**B. Só a trava**, quando a tela é do protótipo. Apague a cópia local da regra e use:

```kotlin
val guard = PurchaseGuard.shared

guard.restore()                                                      // ao abrir e no ON_RESUME
guard.state.collect { s ->                                           // a tela inteira deriva daqui
    orientacao = s.guidanceMessage(textos)                           // não dispense no toque
    comprando = s.purchasingProductId
}

when (guard.check()) {                                               // no toque em "Assinar"
    PurchaseGuardCheck.ALLOWED -> guard.purchase(
        productId = plano.id,
        storeProductId = plano.storeProductId,
        activeStoreProductId = assinaturaAtual?.productId,           // null = não assina
        takesEffectOnRenewal = trocaSoNaRenovacao,
    ) { provider.purchasePackage(plano.id) }?.let(::mostrar)         // null = não abriu
    PurchaseGuardCheck.ALREADY_ACTIVE -> liberar()
    PurchaseGuardCheck.NO_ANSWER -> erro(textos.storeUnanswered)
    PurchaseGuardCheck.UNREADABLE -> erro(textos.purchaseRecordUnreadable)
    PurchaseGuardCheck.CONFIRM_PREVIOUS -> perguntar(vista = guard.state.value.doubt)  // PreviousPurchaseDialog
    PurchaseGuardCheck.WAIT, PurchaseGuardCheck.IN_PROGRESS -> Unit  // o state já mostra
}

// Na pergunta: "Não concluí" apaga a dúvida que a pessoa VIU e refaz o toque inteiro, desde o check().
// "Concluí" ou fechar: não apague nada; mostre textos.paidWithoutAccess.
guard.confirmUnpaid(vista)
```

A pergunta só abre no toque em comprar. Ao abrir a tela e no `ON_RESUME` basta `restore()`.

"Apagar meus dados": envolva a limpeza geral em `guard.preserveDuring { preferencias.clear() }`, ou pule a chave
`PurchaseGuard.STORAGE_KEY`. No ChamadaFacil é o `prefs.clear()` de `DataWipeService.kt:40`.

Números da Sorte e Minha Voz: a cópia local da regra (escrita em 22/12/2026) nunca foi publicada. Não há dúvida gravada a
converter: apague a cópia e use a da lib.

## 7. Mapa, `docs/47-mapa-das-bibliotecas.md`

Versão 2.403.0 na linha da kmplib. No índice "Preciso de…":

| Preciso de | kmplib | weblib | backlib |
|---|---|---|---|
| Saber se o aparelho deixa notificar, certo já na 1ª leitura | platform · `NotificationScheduler.currentPermission()` | — | — |
| Não cobrar duas vezes com a compra anterior em dúvida (paywall próprio) | monetization · `PurchaseGuard.shared` | — | — |
| Saber se a loja disse "sem assinatura" ou não respondeu | monetization · `PurchaseRepository.checkSubscriptionAtStore()` | — | — |
| Ícone próprio na notificação local | platform · meta-data `br.com.codecacto.kmplib.notification_icon` | — | — |
| Confirmar que o dado apagado saiu mesmo do aparelho | core · `AppPreferences.removeConfirmed`/`clearConfirmed`; platform · `cleanUpSharedFiles` | — | — |
| Mandar imagem com texto junto | platform · `ShareHandler.shareImageWithText` | — | — |
| Aviso com "Desfazer" no kit da família | familia · `FamilyToastState.show(message, kind, actionLabel, onAction)` | — | — |
| Tela de lembretes que avisa que a notificação está bloqueada | familia · `FamilySettingsScreen(notificationsBlocked)` | — | — |

Em "O que NÃO tem": gravação de áudio que sobrevive a uma ligação e passa de 1 hora (`AudioRecorder`, ver backlog).
