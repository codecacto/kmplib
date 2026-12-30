# Backlog de evolução — kmplib

> Dono: lib-mobile. Itens para fazer a kmplib crescer. Priorizar o que serve a ≥2 apps.
> Processo: skill `lib-evolution`. Detecção em massa: comando `/lib-audit`.

### Registrado em 21/dez/2026 — origem: **mutirão de 51 apps** (`docs/tarefas/2026-12-21-mutirao-51-apps.md` e `2026-11-12-seis-apps-simples.md` no studio)

- [ ] **`AudioRecorder`: gravação interrompida é descartada e o teto é de 1 h.** iOS
      `media/src/iosMain/…/AudioRecorder.ios.kt:172` (ligação/Siri) e Android `AudioRecorder.android.kt:77-79` (erro do
      `MediaRecorder`) chamam `cancelarInterno(INTERRUPTED)`, que apaga o arquivo; `AudioRecorder.kt:28` recusa
      `maxDurationMillis` acima de 3.600.000. Está documentado (`AudioRecorder.kt:130`): mudar o padrão muda contrato.
      Proposta aditiva: `AudioRecorderConfig(keepOnInterruption = false)`; ligado, a interrupção encerra e guarda o
      trecho, entregue pelo `stop()` com `RecordedAudio.interrupted = true` (iOS fecha o arquivo; Android trata também a
      perda de foco de áudio). Antes de subir o teto: `levels` ganha uma amostra a cada intervalo e a lista inteira é
      copiada a cada uma (`ios:158`, `android:101`), custo quadrático em gravação longa; decimar a onda.
- [ ] **Compra direta pelo `PurchaseManager.repository`** (sem `EntitlementProvider`/`PaywallHost`): o
      `Success` traz a assinatura relida, mas pode vir inativa e não passa sozinho pela trava. Conferir
      `subscriptionInfo.isActive` e envolver a compra na `PurchaseGuard`, app a app.
- [ ] **Trava da compra, próxima versão** (2.403.0 saiu sem): gravação confirmada (`commit`) da dúvida em
      `AppPreferences`, para o processo morto logo depois de abrir a folha não perder a marca; maior data já vista na
      `DailyQuotaStore`, para data que volta e avança não devolver a cota; **dúvida guardada por
      conta** (`PurchaseGuard`, `Held.account` só vive no processo): resumo (hash) do id da conta no registro, para ela
      não valer para outra pessoa do aparelho depois de reabrir o app; `purchase(productId)` pela trava, ou removido.
- [ ] **Compra promovida com categoria desconhecida** (`RevenueCatPurchaseRepository.startPromoPurchase`): tudo o que não é
      `NON_SUBSCRIPTION` conta como assinatura. Se a loja devolver `UNKNOWN` para um item avulso, ele passa pela trava e
      pode terminar como pago sem acesso. Medir no Mac o que chega e tratar o caso.
- [ ] Linha ilegível no `SyncableRepository` e no `RestEntityMirror` ainda some calada: levar o `UnreadableLocalData`
      do `LocalRepository` (2.403.0).
- [ ] Trocar `${e.message}` por tipo ou código nas chamadas de `AppLogger` que sobraram (media, camera, pdf, ads, central,
      resto do platform e do core/rest): o `AppLogger` só tira o texto do `throwable`, não o que já vem na mensagem.
- [ ] `whatsAppPhoneNumber` supõe DDI 55 em número sem DDI; aceitar a região.
- [ ] Campo de escolha com busca e campo de data no desenho do `familia`; ícones de ofício em `FamilyIcons`.
- [ ] `pdf`: paginação automática sobre o `pdf.canvas`; bytes de fonte; PDF de várias páginas de imagem.
- [ ] `sync`: apagar de verdade no banco local (`secure_delete`/`VACUUM`); preferências do iOS fora do backup do iCloud.
- [ ] `LocalRepository.replaceAll`; `GallerySaver.save(bytes)`; ajuda para navegação por abas.
- [ ] `platform`: `shareFile` no Desktop engole a falha; `clearKmpLibTemporaryFiles` no iOS só devolve a contagem.

### Registrado em 14/dez/2026 — origem: **VazãoCerta + GotaScan** (design de campo: sol, luva, uma mão; `VazaoCerta/docs/design/05-especificacao-e-integracao.md` §3 e `GotaScan/docs/design/05-especificacao-e-integracao.md` §3). 3 consumidores: os dois apps + módulos no CampoRaiz → proposta de módulo **`kmplib-campo`**

- [ ] **`NumericKeypad`** — teclado numérico NA TELA (teclas 64–72 dp, vírgula/ponto pela região, apagar, toque longo apaga
      tudo, `maxInteiros`/`casas`, `keepTextLocally`): o do sistema é pequeno e some atrás da luva. Prioridade alta.
- [ ] **`AppButton` tamanho de campo** (`size = Field` 72 dp / `Primary` 88 dp, ícone 40 dp). Prioridade alta.
- [ ] **`CountdownDial`** — contagem regressiva grande (número + anel, relógio monotônico, região viva a cada 5 s e nos 3
      últimos, estados pronto/medindo/estourado, `rememberReduceMotion`). Prioridade média.
- [ ] **`parseSpokenNumber(text, locale): Double?`** — "cento e setenta e cinco vírgula cinco" → 175,5 (pt-BR/en/es/pt-PT),
      para a entrada por voz do `createSpeechRecognizer`. Prioridade média.
- [ ] **`BarChart` com `referenceLine` e `bands`** + `BarChartEntry(color, icon, contentDescription)` (vazão por bico com a
      vazão ideal e banda ±5/±10%). Hoje só o `LineChart(referenceBand)`. Prioridade média.
- [ ] **`GroupedBarChart`/comparação em pares** (série A × B por categoria, com padrão listrado além da cor, rótulo de
      diferença %). Prioridade média.
- [ ] **`LineChart` com intervalo sombreado no eixo X** (`highlightRangeX`) — "faixa efetiva" do perfil de deposição.
- [ ] **`DocumentDetectorCamera`** (camera) — detector de documento oficial (ML Kit Document Scanner no Android,
      VisionKit no iOS) com correção de perspectiva, e **`QuadCropEditor`** (4 alças de 56 dp + lupa 2×) como plano B.
      Prioridade alta (GotaScan).
- [x] **`GuidedCamera`: análise por quadro** — FEITO na 2.402.0: `rememberGuidedCameraController(frameAnalysis =
      CameraFrameAnalysisConfig())` + `controller.frameSignals: StateFlow<CameraFrameSignals?>` (brilho, sombra, nitidez,
      movimento, estabilidade, acelerômetro pelo `ShakeDetector`, retângulo claro sem ML). O disparo automático e os
      limiares de dica ficam no app (`DisparoAutomatico` do GotaScan). Fica aberto: inclinação por giroscópio (a lib não
      tem sensor de orientação fina) e um `autoCaptureWhenStableMillis` na própria lib, se um 2º app pedir.
- [ ] **`StatusBanner(level, title, detail)`** — veredito de cor cheia com contraste garantido. Prioridade baixa.
- [ ] **`SoundEffectPlayer.tone(freqHz, ms)`** — tom gerado, sem WAV por plataforma. Prioridade baixa.
- [ ] **Paleta de "Contraste reforçado"** no `AppTheme` (bordas 3 dp, tons médios removidos) para uso ao sol.

### Registrado em 12/dez/2026 — origem: **LocaSys** (assinatura do contrato por link; `LocaSys/docs/tarefas/2026-12-12-assinatura-do-contrato.md` T4)

- [x] **ENTREGUE na 2.393.0:** `kmplib-docsigning` — lado da equipe da assinatura de documento pelo cliente por link
      (`SignatureSummary`, `SignatureStatusChip`, `SignatureStatusCard`, `openSignatureDocument`), par do
      `backlib-document-signing` e do `/document-signing` da weblib. Opt-in.
- [x] **ENTREGUE na 2.394.0:** PDF de documento sem espaço reservável nem bloco que segura junto (o LocaSys reservava o
      espaço da assinatura com linhas de NBSP e o bloco podia quebrar entre páginas) → `DocumentSection.Spacer`,
      `DocumentSection.KeepTogether`, `DocumentSection.SignatureLine`.
- [ ] **`docsigning`: cliente REST das rotas da equipe** — hoje cada projeto chama as próprias rotas (status, PDFs,
      reenviar, revogar). Promover a um `SignatureTeamApi(basePath)` quando o 2º produto adotar e as rotas da equipe
      tiverem forma comum no `backlib-document-signing`.

### Registrado em 01/dez/2026 — origem: **Royal Doctor** (Biblioteca escondida pelo fundador; `Vitalis/docs/tarefas/2026-12-01-refatoracao-dos-fluxos.md` §0.2-3c)

- [ ] **`help`: `onOpenLibrary` opcional no `HelpScreen`** (`HelpScreen.kt:86` e `:156`, hoje `() -> Unit` obrigatório) —
      `onOpenLibrary: (() -> Unit)? = null`; nulo = o botão "Biblioteca" SOME (nunca cinza). Aditivo, não quebra quem passa a
      lambda. Hoje o Royal Doctor esconde a Biblioteca no portal e no app, mas o botão da Ajuda do app continua à vista porque
      a lib o exige. Ao entregar: o Royal Doctor passa `null` quando `RecursosOcultos.BIBLIOTECA == false`.
- [x] **`monetization`: compra com resposta perdida não relia a loja** (nível mínimo de testes do Royal Doctor, fluxo
      `assinatura.loja-no-app`, caminho "conexão caiu") — ✅ **2.389.0**: `PaywallViewModel` relê a loja nas falhas
      `PurchaseErrorCode.mayHaveCompletedAtStore` (rede/loja/desconhecido) e, ativa, trata como `Ativado`; recusa não relê;
      duplo toque coberto por teste. Piso em `docs/pisos.yaml`.

### Registrado em 29/nov/2026 — origem: **CampoRaiz** (foto do monitoramento: riscar, circular, escrever) — entregue na 2.385.0

- [x] **ENTREGUE na 2.385.0:** `kmplib-image-editor` — `PhotoEditor` (Riscar, Círculo, Seta, Texto com fundo, 4 cores, 2
      espessuras, desfazer/refazer, limpar com confirmação, pinça) com JPEG achatado na resolução original.
- [x] **ENTREGUE na 2.390.0 / 2.392.0:** marcas editáveis (arrastar, pinça, lixeira) e texto digitado direto sobre
      a foto, como no Instagram (CampoRaiz).
- [ ] Guardar a ORIGINAL junto da editada ("Ver original" na revisão) — decisão do fundador pendente (estudo §2).
- [ ] Editar de novo pela miniatura antes de enviar (exige guardar as marcas, não só o JPEG) — quando um app pedir.
- [x] **ENTREGUE na 2.390.0 (CampoRaiz, 02/dez):** mover, mudar o tamanho, girar, editar texto e excluir uma marca específica (lixeira no arrasto + "Excluir marca"), tudo no desfazer.
- [ ] Borracha — quando um app pedir.
- [ ] Par web (`@codecacto/weblib`) para o agrônomo marcar na revisão — só se pedirem.

### Registrado em 27/nov/2026 — origem: **Mais que atleta** (relatório mensal do professor, fotos datadas) — entregue na 2.383.0

- [x] **ENTREGUE na 2.383.0:** `PickedImage.takenAt: PhotoTakenAt?` (+ `PickedAttachment.Photo.takenAt`) — data da captura lida
      ANTES da recodificação: Android `ExifInterface` (`DateTimeOriginal`+`OffsetTimeOriginal` → `Digitized` → `DateTime`),
      iOS ImageIO + `PHAsset.creationDate` (só com acesso já concedido), câmera = instante da captura.
- [ ] Data também no `PickedAttachment.File` (imagem escolhida como arquivo em `AnyFile`) e na `OriginalPhoto` — quando um app pedir.
- [ ] Desktop (`jvm`): ler `DateTimeOriginal` do JPEG no `DesktopImageEncoding` — quando houver app desktop com foto datada.

### Registrado em 26/nov/2026 — origem: **CampoRaiz** (mapa da chuva; `Raiz/docs/design/telas/2026-11-26-clima.md` §8.1) — entregue na 2.382.0

- [x] **ENTREGUE na 2.382.0:** `NativeMap(groundOverlays = listOf(MapGroundOverlay(id, image = MapOverlayImage.Bytes|Url, bounds, opacity, zIndex, visible)))` (Android `GroundOverlay`; iOS `GMSGroundOverlay` pela interface opcional `IosNativeMapGroundOverlays`; MapKit de fallback) e `contentPadding` (logo/atribuição do Google fora da legenda; iOS `IosNativeMapPadding`). `onMapClick` já existia. Pedido original:
- [x] **`map`: `groundOverlays` no `NativeMap`** — `MapGroundOverlay(id, image: Url | Bytes, bounds, opacity, zIndex)`; Android `GroundOverlay` (maps-compose), iOS `GMSGroundOverlay` por interface OPCIONAL do `MapBridge.swift` (modelo: `IosNativeMapLayers`); aceitar bytes em cache (modo sem sinal); abaixo de polígonos e pinos; atualizar por id sem recriar. Sem WebView.
- [x] **`map`: `onMapClick((LatLng) -> Unit)`** no `NativeMap` (toque no mapa devolve a coordenada) — já existia desde a 2.220.0.

### Registrado em 25/nov/2026 — nível mínimo de testes, Fase 1 (entregue na 2.381.0)

- [x] **ENTREGUE na 2.381.0:** `kmplib-testing` com `ServidorDeTeste` + `FalhaDeRede` (dublê de rede sobre o
      `MockEngine`, cadeia real `createHttpClient`/`DomainApiClient`), kit `testing.vm` (`runViewModelTest`, `ateQue`,
      `duploToque`, `efeitos`, `MarcaDeFluxo`) e o plugin `br.com.codecacto.kmplib.test-level` (Kover 0.9.11 com o
      filtro da fábrica + `nivelDeTeste`). POST `idempotent()` com nova tentativa (LocAki 1.8.0).
- [ ] **`Idempotency-Key` na fundação** (proposta do plano, sem pedido): `DomainApiClient` mandando a chave nas rotas
      que gravam + `backlib-idempotency` devolvendo a resposta guardada — resolveria o "gravou e a resposta se perdeu"
      e o duplo toque na raiz. Só com pedido do fundador.
- [ ] `iosSimulatorArm64Test` do `kmplib-testing` no Mac, no release (o `commonTest` só roda Android aqui).

### Registrado em 22/nov/2026 — timbrado do emissor no PDF, Royal Doctor (entregue na 2.377.0)

- [x] **ENTREGUE na 2.377.0:** `PdfLetterhead` (imagem PNG/JPEG e/ou texto, `LEFT`/`CENTER`, `replacesDefaultHeader`)
      em toda página do `DocumentPdfData` e no export do resumo/DRE; alturas fixas, conteúdo entre as faixas.
- [ ] Timbrado nos 8 geradores legados de layout fixo (OS, recibo, tabela, financeiro…) e um helper para o
      `pdf.canvas` — quando um app pedir documento fixo timbrado.

### Registrado em 15/nov/2026 — minutos do bloqueio do login (`Retry-After`), FotuNex (entregue na 2.366.0)

- [x] **ENTREGUE na 2.366.0:** `OwnAuthException.TooManyRequests.retryAfterSeconds` (segundos ou data HTTP, pelo
      `parseRetryAfterSeconds` do core), a `message` já com "Tente de novo em N minutos" nos 4 idiomas
      (`OwnAuthTexts.tooManyRequestsRetryIn`/`tooManyRequestsMessage`) e `OwnAuthService.signInWithPassword` (o login
      com o erro tipado — o `signInWithEmail` do `IAuthRepository` segue devolvendo a `AuthException` constante).
      **`OwnAuthException.TooManyRequests` sem o `Retry-After`.** O 429 do `POST /auth/login` vira
      `TooManyRequests(texts.tooManyRequests)` (`auth/OwnAuthApi.kt:485/520/540`) e o cabeçalho se perde; o
      `DomainResult.Error.retryAfterSeconds` (2.321.0) existe, mas não chega ao own-auth. O portal mostra "Tente de novo
      em N minutos" (weblib `minutesUntilUnblock`); o app só pode dizer "em instantes". **Pedido:** `retryAfterSeconds:
      Long?` no `TooManyRequests` (lido do `Retry-After` em segundos ou data HTTP) e o texto padrão da `LoginScreen`/
      `loadOwnAuthTexts()` com os minutos no plural certo nos 4 idiomas. O app NÃO contorna (relê o cabeçalho na mão).

### Registrado em 15/nov/2026 — venda de itens avulsos pela loja, FotuNex (entregue na 2.365.0)

- [x] `MonetizationConfig.StoreItemsOnly`: loja configurada sem assinatura nem anúncio (antes, `NONE` → `CONFIGURATION_ERROR`).
- [x] `MonetizationManager.purchaseConsumableItem(productId)`: consumível buscado pelo id na hora (catálogo de ~250
      faixas), `transactionId` da loja ou da RevenueCat, `Pending` sem erro, recusa sem a loja ligada à conta.
- [ ] Depreciar o `purchaseConsumable` legado (lista em `PurchaseConfig.products`) quando os consumidores migrarem.

### Registrado em 12/nov/2026 — lacunas do 1º app de fora sem anúncio, Chegou Aqui (entregue na 2.359.0)

- [x] App sem anúncio explícito: `FamilyAppIdentity(showsAds = false)` → sem banner, sem intersticial, Premium sem
      "Sem anúncios" e com ativação neutra (`adsRemovedBenefit`).
- [x] Itens do app no "Mais": `FamilyMoreScreen(extraItems = listOf(FamilyMoreItem(…, slot)))`.
- [x] Máscara no `FamilyTextField` (`inputTransformation`/`outputTransformation`) + `FamilyPhoneField` ("WhatsApp").
- [x] `normalizeBrPhoneDigits` pública (kmplib-mask) + `InternationalPhoneInputTransformation`.

### Registrado em 12/nov/2026 — kit visual para app de FORA da família cristã (entregue na 2.358.0)

Origem: 6 apps simples de trabalho (`docs/estudos/apps-simples-2026-11-12/`) no mesmo design dos 12 cristãos.

- [x] `FamilyAppIdentity` (interface; `FamilyApp` implementa) + `FamilyTheme(identity, …)`; "Outros apps" sem a
      grade cristã para app de fora (catálogo próprio opcional). Nome do artefato `kmplib-familia` mantido.

### Registrado em 12/nov/2026 — lacunas dos 12 apps da família cristã (2.357.0)

Origem: os relatos de construção dos 12 apps (`1-Apps-Offline-Ads/<Pasta>/mobile/`) e o security-review do kit.

- [x] **`FamilyPremiumScreen` ignorava `PaywallPlan.trial`** (security-review, Baixo): agora `familyPremiumCta` —
  com trial confirmado pela loja o botão diz "Começar N grátis" e o termo de cobrança fica junto (App Store 3.1.2).
  E `PaywallTrialPolicy.NoTrial` (`offersTrial = false`): Android compra sem a fase grátis, iOS sem como pular mostra
  a verdade, e a fábrica recebe `PaymentAlertKind.TrialForaDaRegra` para corrigir o produto. Esconder o plano foi
  recusado: produto todo mal configurado deixaria o app sem vender nada.
- [x] **Toque no corpo da notificação local:** `NotificationTaps` (`pending`/`consume`/`deliver`) +
  `NotificationTapEffect`; Android pelo `initKmpLibPlatform` (`onCreate` + `OnNewIntentProvider`,
  `handleNotificationTapIntent`), iOS pelo delegate da lib ou `NotificationActionBridge.onNotificationResponse(…, userInfo)`.
- [x] `FamilySettingsScreen(extraSections = listOf(FamilySettingsSection(…)))` (`FamilySettingsSlot`).
- [x] `FamilyAboutScreen(extraLinks = listOf(AboutExtraLink(…)))`.
- [x] `FamilyShareSheet`: "Mais" chama `onResult(null)`; `onShared(FamilyShareDestination)` para o intersticial.
- [x] `FamilyOnboarding(firstPageNote = "…")`.
- [ ] **`LocalRepository.replaceAll(items)`** atômico (todos os apps contornaram com transação no app).
- [ ] **`GallerySaver.save(bytes, fileName, mimeType, album)`** — hoje só por caminho; os apps gravam um temporário antes.
- [ ] **`FamilyTextField` com estado externo e foco programático** (`TextFieldState` do app + `FocusRequester`).
- [ ] **`FamilySegmented` com conteúdo** (ícone/rótulo composto por segmento, não só `String`).
- [ ] **Fontes do kit públicas para PDF** (`PdfFontFamily.fromBytes` com Fraunces/Atkinson sem o app duplicar os `.ttf`).
- [ ] **`ScreenOrientationEffect` liberar paisagem em app só-retrato no iOS** (`supportedInterfaceOrientations` dinâmico
  pelo `UIViewController` raiz / `requestGeometryUpdate`).
- [ ] **`ExternalDisplayBridge` exportável ao Swift** (`@ObjCName`, sem o app escrever adaptador).
- [ ] **`BackHandler` depreciado → `NavigationEventHandler`** nos componentes do kit (folhas, tela cheia).
- [ ] **Esconder barras do sistema** (leitura imersiva): `SystemBarsVisibility`/`ImmersiveEffect` (WindowInsetsControllerCompat
  / `prefersStatusBarHidden`).
- [ ] **`ZoomableBox` com controle externo** (estado de escala/offset elevado: botões +/−, reset).
- [ ] **`FamilyDayCell` com ✓** (dia cumprido), além do estado atual.
- [ ] **`FolhaDeCompartilharTexto`** do Rosário → kit (folha de compartilhar só TEXTO, sem imagem).
- [ ] **`scheduleRollingDaily` com `data` por dia** (hoje o `data` é o mesmo para a janela + `kmplib.date`).
- [ ] **`kmplib-tts-background`** (já anotado na Onda 0): leitura em voz com o app fechado, OPT-IN.
- [ ] **Delegate de notificação no iOS instalado pela lib**: hoje cada app chama `installNotificationActionDelegate()` até o
  `didFinishLaunching` (os 12 apps ganharam `instalarToqueDeNotificacao()`), senão o toque que abre o app frio se perde.
  O `initKmpLibPlatform` do iOS poderia instalar sozinho (idempotente).
- [ ] **`FamilyBackupReadySheet` com título configurável** (o Diário usou folha própria para o PDF).

### Registrado em 12/nov/2026 — multipart em fluxo (Koinonia, L1; entregue na 2.356.0)

- [x] `StreamingMultipartPart` + `DomainApiClient.postMultipartStreaming`/`putMultipartStreaming` (Ktor `InputProvider`
  + `kotlinx.io.Source`); `PickedVideo`/`RecordedVideo`/`PickedFile.toMultipartPart`. Aberto: progresso do envio
  (`onUpload` do Ktor) não entrou — ninguém pediu ainda; prova em aparelho (Android `content://`, iOS iCloud) é do Mac.

### Registrado em 11/nov/2026 — família de 12 apps cristãos, Onda 0 (entregue na 2.355.0)

Estudo: `docs/estudos/igrejas-e-perfis-instagram-2026-11-11/familia-12-apps/00-LEIA-PRIMEIRO.md` §5.

- [x] `kmplib-familia` (kit), `kmplib-bible` (motor bíblico + calendário litúrgico), `kmplib-widget`, `kmplib-backup`.
- [x] `TextScaleController` (ui), `ShareHandler.shareImageTo` (platform), `scheduleRollingDaily`/`scheduleMonthly`,
  cromo do intersticial (`InterstitialChrome`), `ExternalDisplayContent` + `ScreenOrientationEffect`,
  `TtsController.speakQueue`.
- [ ] **Leitura em voz com o app morto no Android:** a fila vai inteira para o motor do sistema (segue com a tela
  apagada enquanto o processo vive), mas o caminho robusto para "tocar por 20 min com o app fechado" é um
  `MediaSessionService`/foreground service `mediaPlayback` com controles na notificação. Vai em módulo OPT-IN
  (`kmplib-tts-background`), pelo mesmo motivo do `kmplib-video-download`: a permissão de FGS no manifesto barra na
  Play quem não precisa. Pedir quando o Devocional/Bíblia Aberta for construído.
- [ ] **Widget de cópia pronta no app:** o Glance/WidgetKit ficam no app (receita em `references/widget.md`). Se dois
  apps repetirem a mesma UI de widget, promover um `FamilyWidget` (Glance) ao kit.
- [ ] **Validação visual no Mac** do kit (fontes variáveis Fraunces no iOS, `Presentation`/cena externa, Stories) —
  na 1ª publicação do Versículo Hoje.

### Registrado em 09/nov/2026 — alvo desktop (StatusHub Desktop, Windows)
- [x] **Alvo `jvm` opt-in em core/mask/platform/ui/auth — ENTREGUE na 2.353.0** (convenção `kmplib.module.jvm`,
      `initKmpLibCore(DesktopAppInfo)`, OkHttp, cofre AES-GCM + DPAPI, `LoginScreen` no Compose Desktop).
- [ ] **ABERTO (P2):** login social no desktop — redirect de loopback (RFC 8252) no `authLocalSocialFlowRoutes` da
      backlib + `SocialBrowserLogin` JVM com servidor local de uma requisição.
- [ ] **ABERTO (P3):** `DesktopKeyProtector` do macOS (Keychain via Security.framework) e do Linux (Secret Service);
      hoje falha fechada.
- [ ] **ABERTO (P3):** alvo `jvm` em `sync`/`central`/`monetization` quando um app desktop precisar (sync offline do PC).

### Registrado em 04/nov/2026 — refatoração do **Meu Plantão** pelo protótipo

- **GAP-MP-M02 — máscara de HORA no estado do campo** (`TimeInputTransformation`/`TimeOutputTransformation`,
  `HH:MM`, par dos de data/moeda). Hoje há uma cópia provisória em
  `8-Sistemas-Portal-App/Meu Plantão/mobile/.../core/ui/TimeMask.kt` (`4a47b92`). Promover e trocar o app para a lib.
- **Sincronização com o calendário do aparelho** (Google Agenda / Calendário do iPhone) e **widgets** (Glance/WidgetKit
  com "ocultar valores"): o protótipo do Meu Plantão pede os dois (pacote P10), e a lib não tem.

### Registrado em 03/nov/2026 — OnMore (App do Personal)
- [x] **`ReorderableColumn` — ENTREGUE na 2.339.0** (reordenar arrastando em lista curta dentro de um item de outra lista).
- [x] **`AttachmentPickerLauncher.launch(source)` — ENTREGUE na 2.339.0** (as 3 origens com câmera própria ou folha do protótipo).
- [ ] **ABERTO (P3):** a `ReorderableColumn` não rola a rolagem de fora durante o arrasto (o motor não tem isso). Só vale
      resolver se um item alto, maior que a tela, virar queixa real.

### Registrado em 27/out/2026 — seletor de anexo único (regra do fundador; origem LocAki)
- [x] **`rememberAttachmentPicker` — ENTREGUE na 2.332.0** (aceita foto → folha Tirar foto · Galeria · Arquivo; só
      documento → seletor direto; `PickedAttachment.Photo`/`File`, `readForUpload`). Junto: `rememberMultiFilePicker(allowMultiple)`,
      filtro MIME no iOS e câmera do iOS conferindo a permissão. Fica: migrar os consumidores quando forem tocados (LocAki
      primeiro: "Anexos do cliente" e "Fotos da entrega"); prova em aparelho (câmera negada no iOS, HEIC pelo "Arquivo").
- [ ] **ABERTO (de passagem, 2.332.0):** o `rememberImagePickerLauncher` do iOS ainda apresenta do
      `keyWindow.rootViewController` (obsoleto, e não abre nada se já houver algo por cima) — trocar por
      `kmplibTopViewController()` como a câmera da folha de anexo já faz. A folha antiga de câmera/galeria (Android Compose,
      iOS `UIAlertController`) tem textos fixos em pt-BR.

### Registrado em 27/out/2026 — repetições da lib (`docs/47` §5; levantamento `docs/analises/2026-10-27-levantamento-kmplib.md`)
> Decisão do fundador: ajustar tudo que não comprometa quem usa; app nenhum tocado agora.
- [x] **Máscaras de documento no campo com estado — ENTREGUE na 2.329.0** (`Cpf/Cnpj/Date/Plate/Crefito` `Input`/
      `OutputTransformation`; as `VisualTransformation` correspondentes `@Deprecated`). Fica: `PhoneVisualTransformation`/
      `CepVisualTransformation` (~30 apps) ainda sem `@Deprecated` — decidir numa rodada própria.
- [x] **Dinheiro em `Double` depreciado — 2.329.0** (+ `NaN`/"-R$ 0,00" corrigidos no `formatCurrencyBRL`, piso).
- [x] **`AppTimePicker` fachada do `AppTimePickerDialog`, rótulos traduzidos — 2.329.0.**
- [ ] **(DIREÇÃO, sem código agora) Um motor de sync de dados só.** O futuro **cliente kmplib do `backlib-sync`**
      (promovido do `MotorDeSync` do Raiz quando aparecer o 2º app) **SUBSTITUI o `DefaultSyncEngine`** (`/pull`+`/push`,
      hoje MeuFrete-legado-v1, Arroba Certa, MinhaBoleia) — não vira um terceiro motor. O `RestCrudSyncEngine` fica (é o
      da maioria). Motivo: na 2.328.0 o mesmo defeito de ordem foi corrigido duas vezes, com teste duplicado; toda regra
      nova (política de rede, pausa, titular da conta) é feita duas vezes. Ao promover: migração dos 3 consumidores do
      `DefaultSyncEngine` documentada, e só então `@Deprecated` nele.
- [ ] **(P2) Geradores de PDF legados sobre o `pdf.canvas`.** Não feito na 2.329.0: exige PROVAR que o PDF do Android sai
      igual (rasterizar antes/depois), e o servidor não tem como (sem Robolectric, sem aparelho). Caminho: um gerador por
      vez, quando o app dele for tocado, com a prova feita no Mac na esteira de publicação; ou montar Robolectric com
      gráficos nativos no `kmplib-pdf` (confirmar antes se ele desenha `PdfDocument`).
- [x] **`map/osm` e a política de tiles do OSM — DECIDIDO (fundador, 27/out/2026): só Google Maps na fábrica.** Na
      2.330.0 o pacote `map.osm` inteiro ficou `@Deprecated(WARNING)` com `ReplaceWith` para o mapa nativo do módulo.
- [ ] **(PRÓXIMA MAJOR) Remover `map.osm`** (`OsmMap`/`OsmSinglePinMap`/`OsmPickerMap`/`OsmLatLng`/`OsmMarker`/
      `OsmDefaults`, `OsmLeafletHtml`, as `actual` WebView/WKWebView e os testes `OsmLeafletHtmlTest`/`OsmTileUsageTest`).
      Pré-condição: nenhum consumidor (`grep -rn "map.osm" --include=*.kt` nos apps; hoje só CidadeConectada, migrando).
- [x] **iOS do mapa nativo — DECIDIDO (27/out/2026): Google Maps pela ponte `IosMapBridge`; MapKit só como fallback de
      app ainda não migrado.** 2.331.0: a `casca-mobile` traz a ponte PRONTA PARA LIGAR (modelo `MapBridge.swift` fora do
      target + roteiro de 5 passos no `MAP_SETUP.md`; app sem mapa não leva SDK do Google — fundador); sem ponte, `MapView`/`NativeMap` caem no MapKit e logam um aviso uma vez por processo.
      App existente troca quando for tocado (não é campanha).
- [x] **`NativeMap` no iOS sobre Google Maps — ENTREGUE na 2.331.0** (contrato aditivo `IosNativeRichMap`,
      `IosMapBridge.register(factory:)`; agrupamento/ícones/enquadramento na lib, Swift só desenha) + **mapa "só
      leitura"** (`interactive = false` em `MapView`/`SinglePinMap`/`NativeMap`; Android modo lite).
- [ ] **(validação no Mac) Ponte do Google — modelo `casca-mobile/iosApp/mapa-google/MapBridge.swift`.** Conferido linha
      a linha contra o contrato exportado, mas Swift e link só no Xcode: no 1º app que seguir o roteiro do `MAP_SETUP.md`,
      conferir pino colorido, grupo, rota, círculo, enquadrar e `interactive = false`.

### Registrado em 27/out/2026 — auditoria do offline (estudo `docs/analises/2026-10-27-offline-first-sincronizacao-e-midia.md`; origem Raiz)
- [x] **Rede tarifada × não tarifada — ENTREGUE na 2.328.0** (`NetworkType`, `ConnectivityObserver.networkType`).
- [x] **Política de rede de sync — ENTREGUE na 2.328.0** (`SyncNetworkPolicy`).
- [x] **Agendador de sync em 2º plano — ENTREGUE na 2.328.0** (`BackgroundSyncScheduler`, `BackgroundSyncWork`,
      `registerBackgroundSyncTask`). Fica: prova em aparelho (WorkManager com app morto; `BGProcessingTask` no iOS real).
- [x] **Lacuna 4 do estudo §11 — `RestUploadOutbox` "só no Wi-Fi" — ENTREGUE na 2.328.0** (`wifiOnly`, `setWifiOnly`).
- [x] **Espaço livre antes de gravar mídia — ENTREGUE na 2.328.0** (`availableStorageBytes`).
- [x] **Auditoria de ORDEM da fila de dados — CORRIGIDA na 2.328.0 (piso)**: filho antes do pai, confirmação antiga
      apagando edição nova (`OfflineFirstRestRepository`, `DefaultSyncEngine`), PUT de substituição fora de ordem
      (`RestUploadOutbox`).
- [ ] **(P2) `RestCrudSyncEngine` ciente da `SyncNetworkPolicy`** (hoje o auto-sync ao reconectar ignora "Só quando eu
      mandar"; o app controla não chamando `start()`). Só promover se um 2º app pedir.

### Registrado em 25/out/2026 — App do **Lumio** (marketplace de fotos de eventos; `Lumio/docs/perguntas-ao-fundador.md` §App)
- [x] **P-APP-01 — upload paralelo — ENTREGUE na 2.327.0**: `DirectUploadConcurrency(files, partsPerFile)` numa fila só
      (janela deslizante de partes, ETag por transformação), cabeçalho assinado por parte (`parts[].headers` →
      `partHeaders`), pausa da pessoa gravada (`pauseAll`/`resumeAll`, `pauseJob`/`resumeJob`). Fica: medir o ganho em
      aparelho contra R2; pausa no Android não corta a parte em voo (o transporte Ktor não tem cancelamento por envio).
- [x] **P-APP-02 — fotos ORIGINAIS e salvar na galeria — ENTREGUE na 2.327.0** (`platform.photos`:
      `rememberOriginalPhotoPicker`, `getGallerySaver`). Fica: prova em aparelho (HEIC/EXIF, Android 9); o GPS do EXIF sai
      no Photo Picker do Android por política do sistema.
- [x] **P-APP-04 — indicador próprio do puxar-para-atualizar — ENTREGUE na 2.327.0** (`RefreshableBox(indicator = …)`).
- [ ] **(P2) Lumio P-ARQ-02 — cliente SSE na kmplib** (conversa em tempo real; hoje o app faz polling). Aberto.

### Registrado em 22/out/2026 — tablet do Vitalis (ux-designer; origem `8-Sistemas-Portal-App/Vitalis/docs/design/tablet.md` §8)
> Layout próprio de tablet pedido pelo fundador ("não o celular esticado"). Nenhum item trava o app: cada um tem
> interino de projeto descrito na spec. Servem a qualquer app da fábrica com protótipo próprio de tablet.
- [x] **ENTREGUE na 2.322.0** (`railHeader`/`railFooter`, `AdaptiveRailStyle(expandedLayout = LABELED, …, item = AdaptiveRailItemStyle)`, `railItem`). **(P1) GAP-VIT-T01 — `AdaptiveScaffold` com trilho desenhável pelo projeto.** Trilho com rótulo também em
      EXPANDIDA (hoje vira rail largo), slots `railHeader` (marca + ação principal) e `railFooter` (Configurações/conta),
      e desenho do item injetável (forma, cores, indicador) — mantendo insets, ordem de foco, `badge` e ids
      `nav-item-<id>`. Sem isso, projeto com protótipo reescreve a navegação inteira e perde o que a lib já resolve.
- [x] **ENTREGUE na 2.322.0** (`SupportingPaneScaffold`, `rememberSupportingPaneState(persistKey)`, `SupportingPaneTab`). **(P1) GAP-VIT-T02 — `SupportingPaneScaffold`** (o *supporting pane* do Material 3 adaptativo, que não existe no
      KMP): conteúdo principal + painel de apoio lado a lado em EXPANDIDA; sobreposto com véu em MÉDIA (entra pela
      direita, fecha por véu/gesto/"×"); recolhível num trilho fino de ícones; aberto/fechado e aba preservados na
      rotação; foco e semântica de painel. Caso: consulta do Vitalis (editor + histórico/exames/pré-consulta/arquivos).
- [x] **ENTREGUE na 2.322.0** (`columnGroups = scheduleDayGroups(…)`, `ScheduleColumnGroup`, `parseGroupedColumnId`). **(P1) GAP-VIT-T03 — `AppTimeGridScheduler` com colunas AGRUPADAS** (grupo = dia, sub-coluna = recurso):
      cabeçalho de dois níveis, linha do "agora" só no grupo de hoje, `freeSlotHint` por sub-coluna. Semana de clínica
      com N profissionais (Vitalis; serve a Meu Barbeiro e afins).
- [x] **ENTREGUE na 2.322.0** (`larguraDaLista`, `listaRecolhida` + `onListaRecolhidaChange`). **(P2) GAP-VIT-T04 — `ListDetailScaffold` com lista em dp fixos** (`larguraDaLista`, além de `fracaoDaLista`) e
      **lista recolhível** em EXPANDIDA. Fração faz a lista variar entre tablets de 1024 e 1366.
- [x] **ENTREGUE na 2.322.0** (a lib desenhava UMA faixa: `secondaryBand` + `ReferenceBand.label` + `ReferencePoint.secondaryStatus`). **(P2) GAP-VIT-T05 — `ReferenceBandChart` com segunda faixa** (faixa do laboratório + faixa própria do
      profissional), legenda e leitura em texto das duas. Conferir na implementação: se já desenha duas, o gap cai.
- [ ] **(P2) Prova em aparelho (tablet do Vitalis)** — trilho LABELED na paisagem do iPad/Galaxy Tab; painel de apoio
      sobreposto no retrato (gesto de arrastar, voltar do sistema, TalkBack/VoiceOver anunciando o painel); semana
      agrupada com 5 dias × 2 médicos sem rolagem lateral em 1194 dp; leitura em texto das duas faixas no leitor de tela.

### Registrado em 20/out/2026 — origem: redesign do **Todos a Bordo** (`5-Apps-Online-Freemium-Cota/Todos a Bordo/docs/design/redesign-2026-10.md` §9)
- [x] **ENTREGUE na 2.309.0** (`AppColorPalette(lightBrand/darkBrand = AppBrandColors(primary, onPrimary, secondary, onSecondary, tertiary, onTertiary))`, `forTheme`, `brandContrastWarnings`). **(P2) GAP-TB-M-04 — `primary` por tema na `AppColorPalette`** (ex.: `primaryDark: Color? = null`,
      ou `brandLight`/`brandDark`). Marca amarela (`#FFC83D`) é ilegível como `primary` no tema claro
      (TextButton/foco/seleção a 1,5:1), e o azul-noite estrutural some no escuro; hoje o app precisa
      sobrescrever `MaterialTheme.colorScheme.primary/onPrimary` dentro do `AppTheme`. Aditivo, `null` =
      comportamento atual. Serve a toda marca de cor clara (amarelo, lima, ciano).
- [x] **ENTREGUE na 2.309.0** (`onOpenFullReport: (() -> Unit)?`, sem default; `null` esconde o botão). **(P2) GAP-TB-M-05 — `ReportSummaryContent(onOpenFullReport: (() -> Unit)? = …)`** nulável: app
      SEM portal web (Todos a Bordo, apps offline com financeiro) não tem "relatório completo" para
      oferecer; com o parâmetro obrigatório, o botão "Ver relatório completo" aparece sem destino.
      `null` = esconde o botão. Aditivo.

### Registrado em 21/out/2026 — entregue na 2.315.0 (RondAki)
- [x] **`HoldToConfirmButton`** — ação crítica por pressionar e segurar (progresso, háptico por degrau e de conclusão, cancelamento ao soltar, ação acessível alternativa com confirmação, variantes de cor). O RondAki tinha `BotaoDePanico` + `ConfirmacaoPorSegurar` próprios. (Não confundir com o G6 "segurar para desbloquear", que segue fora da lib.)
- [x] **`pdf.report` genérico** — `ReportSummary` (título, período, hero, até 4 destaques com `ReportChange`, seções de lista curta, notas), `ReportSummaryContent(ReportSummary)`, `ReportSummaryPdf`/`exportReportSummaryPdf`; o DRE virou caso (`DreSummary.toReportSummary`). O RondAki forçava as rondas no formato de DRE.
- [ ] **(P2) Prova em aparelho** — TalkBack/VoiceOver no `HoldToConfirmButton` (toque duplo sustentado, ação "Confirmar sem segurar"), háptico por degrau no iPhone; PDF genérico renderizado no iOS.

### Registrado em 21/out/2026 — entregue na 2.314.0 (RondAki)
- [x] **Push com vários ouvintes + toque a frio guardado** (`PushEvents`/`PushListenerHub`, `PushListenerRegistration`, `release()`, `attachKmpNotifier()`). O RondAki mantinha um ouvinte único global (`CaixaDePush` + `ServicoDePush`) porque o `ApplePushBridge` guardava um listener só e perdia o toque sem listener.
- [x] **`AdaptiveDestination.badge`** (`NavBadge.Count`/`Dot`, M3 `Badge`, descrição acessível com o número, `nav-badge-<id>`) nos três modos do `AdaptiveScaffold`.
- [ ] **(P2) Prova em aparelho** — toque a frio no iOS (app morto) e no Android com `attachKmpNotifier()` no `Application.onCreate`; TalkBack/VoiceOver lendo "Alertas, 3 notificações".

### Registrado em 20/out/2026 — entregue na 2.313.0 (RondAki)
- [x] **Cabeçalho extra por requisição em todos os verbos do `DomainApiClient`** (`headers = emptyMap()`, `RESERVED_HEADERS` ignorados). O RondAki mandava `X-Monotonico-Ms` por `createClientPlugin` global filtrando caminho.

### Registrado em 20/out/2026 — entregue na 2.312.0 (RondAki: app do vigia, Onda 3)
- [x] **Upload por PUT único pré-assinado** na `DirectUploadOutbox` (`RestSinglePutUploadBackend`, `DirectUploadSession.singlePut`, cabeçalhos assinados, `computeSha256`).
- [x] **SHA-256 de arquivo em streaming** (`core.crypto`: `Sha256Hasher`, `sha256OfFile`/`sha256HexOfFile`).
- [x] **Localização precisa** (`AppPermission.PRECISE_LOCATION`, `LocationAccuracy`, `PermissionManager.locationAccuracy()`).
- [x] **Círculos no `NativeMap`** (`MapCircle`, `NativeMap(circles = …)`).
- [x] **Relógio monotônico** (`core.time.MonotonicClock`, `MonotonicTimeSource`).
- [ ] **(P2) Prova em aparelho + R2 real** — PUT único com `x-amz-checksum-sha256` contra o R2 do RondAki (Android em WorkManager com o app fechado; iOS sessão de fundo com o app suspenso); temporária de precisão total no iOS 14+ com a chave no `Info.plist`; círculo atualizando ao vivo no MapKit.
- [ ] **(P3) `location-session` aceitar só precisão total no iOS** — hoje o `startPatrol` do iOS confere a autorização, não a `accuracyAuthorization`; o app pede `PRECISE_LOCATION` antes.

### Registrado em 20/out/2026 — entregue/aberto na 2.308.0 (RondAki: ronda em campo)
- [x] **`kmplib-location-session`** (opt-in) — sessão de localização contínua (FGS `location` + Fused; CLBackgroundActivitySession/CLServiceSession).
- [x] **`kmplib-alarm`** (opt-in) — `setAlarmClock`/`setExactAndAllowWhileIdle`/`setWindow`; AlarmKit por ponte Swift; Time Sensitive.
- [x] **`platform.battery`** — `needsBatteryOnboarding` + `BatteryOnboardingContent`.
- [ ] **(P2) Validação em aparelho (Mac/device)** — location-session com tela apagada e relançamento no iOS; AlarmKit real (iOS 26); `setAlarmClock` em Xiaomi/Samsung. Compila no servidor (`compileKotlinIosArm64` verde), sem prova em aparelho.
- [ ] **(P3) `location-session`: detectar localização DESLIGADA no meio da sessão no Android** (`PROVIDERS_CHANGED`) — hoje o enum `LOCATION_DISABLED` só é usado na partida; o Fused apenas para de entregar.
- [ ] **(P3) `kmplib-alarm`: fluxo `fired` em processo** (hoje o app sabe do disparo pelo toque — `ALARM_ID_EXTRA`/`userInfo`).

### Registrado em 19/out/2026 — origem: design **RondAki** (`8-Sistemas-Portal-App/RondAki/docs/design/wireframes.md` §GAP-M-01)

- [x] **ENTREGUE na 2.308.0** (`paywallEnabled = false` + `paywall` nulável; RondAki pode tirar o local). **(P2) `SubscriptionBlockGate` com `paywallEnabled = false`** — o componente atual (2.300.0)
      bloqueia o acesso e sempre exibe o paywall com botão "Assinar pela loja". No RondAki (e em
      todo sistema com papéis distintos), o vigia nunca pode ver opção de compra; quando a
      organização não tem plano ativo, ele deve ver apenas "Acesso suspenso — fale com o
      administrador" (sem preço, sem botão de assinatura). Proposta: parâmetro `paywallEnabled:
      Boolean = true`; quando `false`, exibe somente a mensagem de suspensão e botão de contato
      (e-mail/WhatsApp do admin). Alternativa: componente separado `AccessSuspendedGate`.
      Até existir: o RondAki implementa localmente com `AppDialog` + `EmptyState`.

### Registrado em 17/out/2026 — dinheiro em QUALQUER moeda (Backhand BHM1; fundador: solução de biblioteca p/ todo projeto global)
- [x] **(P1) `Money` + formatação ISO 4217 + `MoneyField` + `CurrencyPickerField`: ENTREGUE na 2.303.0** — contrato
      `{"amount": "2880.00", "currency": "BRL"}` (mesmo da weblib/backlib), casas pela ISO 4217, formatador oficial da
      plataforma (`NumberFormat`+`Currency` / `NSNumberFormatter`), `defaultCurrencyForRegion` (null → USD). Ver
      `references/money.md` no catálogo. Aberto: valor negativo no campo; cabeçalho "mais usadas" no seletor.

### Registrado em 13/out/2026 — design dos temas do **Suzy** (`8-Sistemas-Portal-App/Suzy/docs/temas/temas-suzy.md` §6–7)
- [ ] **(P2) `SelectableCardGrid`** — grade de escolha exclusiva em cartões de prévia (2 colunas em compacta, 4 em
      expandida; `selected` com anel + selo de check; semântica `Role.RadioButton`/`selectable`; id de teste por
      opção, ex. `tema-<id>`; slot `preview`). Não é o `ThemeModeSelector` (claro/escuro/sistema). Enquanto isso, o
      Suzy implementa local mínimo.

### Registrado em 13/out/2026 — origem: design de temas do **Meu Barbeiro/Suzy** (`Meu Barbeiro/docs/temas/temas-meu-barbeiro.md`)
- [ ] **(P2) `SelectableCardGrid` / `SelectableCard`** — par mobile do item homônimo da weblib: grade de 2 colunas de
      cartões de escolha única com miniatura (slot), rótulo, selecionado = borda 2 dp + selo ✓, `Role.RadioButton`,
      `selectableGroup`, alvo ≥ 48 dp, ids `<grupo>-<chave>` (padrão `OptionTestTags`). `ChoiceChipGroup`/`SegmentedControl`
      não comportam miniatura. Enquanto não existir, o app implementa local mínimo e marca o gap.
- [ ] **(P3) `AppTheme` com tema de MARCA escuro escolhido pelo dono** — hoje o app seleciona `darkTheme` por parâmetro;
      confirmar que `AppColorPalette(darkSurfaces = …)` + `darkTheme = true` fixo (sem seguir o sistema) é suportado e
      coberto por teste, já que o tema de marca escolhido na Personalização vence o modo do aparelho.

### Registrado em 12/out/2026 — Nexus/Comunicados (pedido do fundador) — design em `Lib/weblib/docs/design/comunicado-modal.md`
- [x] **(P1) `AnnouncementDialog` / `AnnouncementDialogHost`: ENTREGUE na 2.296.0** — comunicado como MODAL
      (AppBasicAlertDialog, 440 dp, retrato), foto opcional por Coil (`image: {url, alt, focus}` — objeto aninhado no
      lugar dos campos planos do design), `presentation` (default `modal`), fila "1 de N" com teto de 3 por sessão,
      não-fechável bloqueante só durante a janela, `AnnouncementHost`/`RemoteAnnouncementHost` escolhendo modal/banner.
      4 idiomas.

### Registrado em 12/out/2026 — avisos/anúncios do app entregues na 2.294.0 (lib-mobile)
- [x] **GAP-ANNOUNCEMENT-01 — componente de AVISO reutilizável: ENTREGUE na 2.294.0** (`ui.announcement`, artefato
      `kmplib-ui`). Pedido do fundador: manutenção ("tal dia, de tal hora a tal hora"), atualização, novidade, "também
      temos a versão web" — bonito e para todo app. `Announcement` (+ `AnnouncementKind`/`Window`/`Action`/`Frequency`),
      mesmo JSON do par da weblib; `AnnouncementStore` sobre `AppPreferences`; `rememberAnnouncementState` (prioridade
      MAINTENANCE > UPDATE > CROSS_PLATFORM > NEWS > INFO, janela de visibilidade, ONCE/UNTIL_DISMISSED/ALWAYS);
      `AnnouncementBanner`/`AnnouncementHost` (cor por tipo com contraste AA conferido, janela no fuso do aparelho, 4
      idiomas). Primeiro consumidor previsto: LocAki.
- [x] **GAP-ANNOUNCEMENT-02 (Médio) — busca dos avisos no `kmplib-central`: ENTREGUE na 2.295.0.**
      `AnnouncementService.fetch` / `AnnouncementClient` (`GET {appsApi}/public/announcements?project&platform&locale`),
      `rememberRemoteAnnouncements` (ON_RESUME, intervalo mínimo 5 min), `mergeAnnouncements` e `RemoteAnnouncementHost`;
      inicializado pelo `CentralServices`. Cache é de PROCESSO (memória): abrir o app sem rede ainda mostra só os avisos
      locais — cache em disco fica para quando um app pedir (GAP-ANNOUNCEMENT-03, não aberto).

### Registrado em 10/out/2026 — L-B08 (lado cliente) entregue na 2.289.0 (lib-mobile)
- [x] **L-B08 / GAP-PT-B08 — pergunta sim/não no `FormRunner`: ENTREGUE na 2.289.0.** `FormQuestionType.YES_NO`
      (`"yesNo"`, booleano, `false` é resposta) no motor (validação, visibilidade, descarte, condição) + controle Sim/Não
      acessível (`formulario-<id>-opcao-sim`/`-nao`, `FormRunnerTexts.yes`/`no` nos 4 idiomas); fixtures v2 do
      `backlib-forms` 0.176.0 passando. Consumidor previsto: App do Personal (MA9 anamnese no app do aluno, MP9 reenvio).

### Registrado em 10/out/2026 — GAP-PT-M31 entregue na 2.288.0 (lib-mobile)
- [x] **GAP-PT-M31 — idiomas declarados pelo app: ENTREGUE na 2.288.0.** `KmpLibLocales.configure(supported)` +
      resolvedor central `kmpStringResource`/`kmpGetString` (base pt-BR gerada do `values/strings.xml`); todo texto da
      lib — inclusive `load…Texts()` dos ViewModels, nomes de plano e o sufixo "/ano" do preço — segue o idioma que o
      APP mostra. Trava da chave da loja na fundação: `MonetizationManager.initializeWhenStoreAvailable` e
      `createEntitlementProvider` falando com o dublê de QA instalado.
- [ ] **GAP-REGIONALFORMAT-MONTH-01 (Baixo) — nome de MÊS do `RegionalFormat` segue a língua do aparelho.**
      `DateSkeletons.MEDIUM`/`LONG` (`dMMMy`/`dMMMMy`) formatam com `Locale.getDefault()`/`NSLocale.currentLocale`: app só
      pt-BR em aparelho em inglês mostra "Oct 10, 2026". Pedido: para esqueletos com texto, montar o locale com a LÍNGUA
      de `appLanguageTag()` e a REGIÃO do aparelho (Android `Locale.Builder`, iOS `NSLocale(localeIdentifier:)`), mantendo a
      ordem regional; testes por esqueleto. Numéricos (`SHORT`, `TIME`) não mudam.

### Registrado em 10/out/2026 — LM-AUD: áudio AUTENTICADO no `VoiceNotePlayer` (dev-mobile, Vitalis M2.4)
- [ ] **LM-AUD (Médio) — `VoiceNoteSource` para rota autenticada do produto.** O `VoiceNotePlayer` (2.287.0) baixa
      `Url`/`Remote` com um `HttpClient` SEM Bearer (o caso da conversa: URL assinada). O áudio do diário do paciente no
      Vitalis é `GET /v1/alerts/{id}/audio` — rota do produto, com Bearer own-auth e `X-Clinic-Id`, sem URL assinada.
      Pedido: fonte autenticada pelo `DomainApiClient`, par do `PhotoSource.authenticated(api, path, accountId)` — ex.:
      `VoiceNoteSource.authenticated(api, path, cacheKey)` (usa `getBytes`, que já faz Bearer + refresh no 401 + 1
      retentativa) ou `VoiceNoteSource.Loader(cacheKey) { bytes }`. Interino no app (Vitalis
      `features/alertas/AudioDosAlertas.kt`): cliente próprio com plugin que põe o Bearer do `IAuthRepository` SÓ no host do
      `vitalis-api` e SÓ no caminho exato `/v1/alerts/{uuid}/audio`; o 401 é tratado como "URL vencida" (`onRenewUrl` força
      o refresh do token). Sai quando a fonte autenticada existir.
- [ ] **LM-AUD-2 (Alto, iOS) — áudio `audio/webm` (Opus) não toca no iOS.** O relato do paciente é gravado no NAVEGADOR:
      Chrome/Android grava `audio/webm;codecs=opus`, Safari grava `audio/mp4`. O `AudioPlayer` do iOS (`AVAudioPlayer`) não
      abre contêiner WebM — o player fica em erro. Decidir a solução certa com o backend: transcodificar para AAC/m4a no
      servidor ao receber (o recomendado: um formato só para todos os clientes) ou a lib decodificar Opus no iOS. Android
      (Media3/MediaPlayer) toca os dois. Enquanto isso, no iOS o médico lê a transcrição (quando a IA está ligada).

### Registrado em 10/out/2026 — dev-mobile (Vitalis)
- [x] **GAP-TEXTSTATE-SAVER-01 (Alto, iOS) — `rememberSyncedTextFieldState(saveable = true)` derruba o app ao voltar à
      tela.** **ENTREGUE na 2.290.0:** `TextOnlyTextFieldStateSaver` + `rememberTextOnlyTextFieldState` (texto + seleção,
      sem o desfazer), usados por `rememberSyncedTextFieldState` e `ChatComposer`; defeito do Compose = CMP-9960 (corrigido
      na linha 1.11, CMP-10373 duplicado) — reportado lá, não precisa novo issue. Aviso publicado; piso 2.290.0. O `rememberTextFieldState` salva o `TextFieldState` COM o histórico de desfazer; no iOS (CMP 1.10.3), depois
      de digitar e APAGAR no campo, sair da tela e voltar, a restauração lança `ClassCastException: asList$1 cannot be cast
      to Int` em `TextUndoManager.Companion.Saver` (dentro do `MetalRedrawer.draw`) e o app cai — Android passa. Prova:
      suíte `funcionalidades` do Vitalis, passo `estoque`, rodada `ebf1f7f2` (ios-app.log). Pedido: o saveable da lib usa
      um `Saver` próprio que guarda só texto + seleção (sem o desfazer), em `rememberSyncedTextFieldState`,
      `AppSearchField`, `AppTextField(keepTextLocally)` e afins; e reportar ao JetBrains. Interino no Vitalis: `saveable =
      false` em todo campo (`CampoVitalis`, `cc2c3b9`).
- [x] **GAP-IOS-UNCAUGHT-LOG-01 (Médio) — exceção de Kotlin não tratada não deixa a mensagem em lugar nenhum no iOS.**
      **ENTREGUE na 2.290.0:** `installUncaughtExceptionLogger(includeStackTrace)` (observability; o `CrashReporter.init`
      instala sozinho); a casca liga `libbacktrace` no framework DEBUG e a pilha no debug. O
      `.ips` traz só a pilha do C++ (`terminateWithUnhandledException`); `stackTraceToString()` pelo CoreSymbolication
      padrão prende o app por minutos; `NSLog("%@", stringKotlin)` derruba com EXC_BAD_ACCESS. Pedido: o `CrashReporter`
      (observability) registrar tipo + mensagem + pilha no `NSLog` antes de encadear o Sentry, e a casca ligar
      `binaryOption("sourceInfoType", "libbacktrace")` no framework de DEBUG. Interino no Vitalis: `MainViewController`
      (`e9163bb`) e `build.gradle.kts`.
- [x] **GAP-NAVTYPE-EQUALS-01 (Alto) — `enumNavType`/`enumNullableNavType` sem `equals`/`hashCode`.** **ENTREGUE na
      2.290.0:** `EnumNavType`/`NullableEnumNavType` com igualdade pela classe do enum; piso 2.290.0. Os dois devolvem
      `object : NavType<T>`, igual só a si mesmo. O `NavHost(startDestination) { … }` refaz o grafo quando o lambda
      construtor muda de identidade, e o `NavController.setGraph` compara o novo com o anterior (destino → argumento →
      `NavType`): com `typeMap = enumTypeMap<T>()` escrito no construtor (a forma que o KDoc ensina), todo grafo refeito
      sai DIFERENTE e a pilha é esvaziada até o `startDestination`. No Vitalis virou um laço Entrada → Login → Entrada,
      com o login impossível nas duas plataformas (docs/42, 10/out). Pedido: classe nomeada por enum
      (`EnumNavType<T>(enumClass, nullable)`) com `equals`/`hashCode` pela classe do enum e pela nulabilidade — como o
      `NavType.EnumType` do androidx — e o KDoc dizendo para criar o `typeMap` uma vez. Interino no app: `private val`
      de nível de arquivo com o `enumTypeMap<T>()`.

### Registrado em 09/out/2026 — LM-K05b entregue + lacunas do bootstrap do Vitalis (lib-mobile)
- [x] **LM-K05b — `FormRunner` sobre o FormSchema v1: ENTREGUE na 2.268.0** (`ui/form`, catálogo
      `references/ui-form.md`). O par, no app, do `backlib-forms` 0.156.0 e do `FormRunner` da weblib 0.238.0, provado
      pelas MESMAS fixtures (130/130). D11: a extensão do questionário da 2.265.0 (`type`, `options` com `score`,
      `visibleIf`, `reserved`, `scores[]`, escore da avaliação) está DEPRECIADA; o `QuestionnaireRunner` Likert puro
      continua. Pré-requisito do M1.3b (triagem) e do M1.4 (pré-consulta pelo médico) do Vitalis.
- [ ] **GAP-MARKDOWN-01 (Médio) — renderização de Markdown em Compose.** O Vitalis guarda o termo de confidencialidade
      da recepcionista como `body_markdown` (o mesmo texto que o portal mostra), e o app não tem com o que desenhá-lo: a
      lib só tem o `HtmlDocumentView` (WebView nativa, para documento HTML inteiro). Pedido: `MarkdownText`/`MarkdownView`
      em `commonMain` sobre `AnnotatedString` (títulos, ênfase, listas, links pelo `UrlLauncher`), sem WebView, com a
      tipografia do `AppTheme` e acessível (títulos como `heading()`). Avaliar parser multiplataforma maduro antes de
      escrever um. Interino: o app converte para texto simples. 1º consumidor: Vitalis (AM termo/aceite).
- [ ] **GAP-INPUTDIALOG-LOCAL-01 (Médio) — `AppInputDialog` sem `keepTextLocally`.** O diálogo "digite EXCLUIR" (exclusão
      de conta, obrigatório em todo app com conta) recebe `textFieldValue` do ViewModel: no iOS, digitação rápida perde
      letra (o defeito que o `keepTextLocally` do `AppTextField` resolveu na 2.258.0) e o "EXCLUIR" não confere. Pedido:
      repassar `keepTextLocally` (default `true` aqui, onde o valor sempre vem de fora) ao campo interno — aditivo.
- [ ] **GAP-PASSWORD-FIELD-01 (Médio) — campo de senha que NÃO guarda o texto no estado salvo.** O caminho
      state-based da lib (`rememberSyncedTextFieldState`/`rememberTextFieldState`) é *saveable*: o texto vai para o
      `Bundle` do estado salvo — certo para busca, errado para senha (vai a disco na morte do processo). Pedido:
      `AppPasswordField` sobre o `OutlinedSecureTextField` oficial do Material 3 (state-based, sem copiar/recortar, com o
      olho), com o estado em `remember` comum, texto no campo (iOS não perde letra) e o ViewModel só recebendo. Serve ao
      `RecentAuthHost`, ao primeiro acesso e às telas de login com protótipo próprio.
> O **GAP-NUMBERFIELD-MIN-01**, também apontado no bootstrap do Vitalis, já está registrado logo abaixo — não duplicado.
> As três lacunas da `casca-mobile` (CASCA-M-07, -08, -09) estão na seção "DEFEITOS DA `casca-mobile`" deste arquivo.

### Registrado em 09/out/2026 — GAP-VIT-K05 entregue + defeito do `NumberField` achado de passagem (lib-mobile)
- [x] **GAP-VIT-K05 — runner de questionário/formulário configurável: ENTREGUE na 2.265.0** (`ui/questionnaire`,
      catálogo `references/ui-questionnaire.md`). O `QuestionnaireRunner` da weblib no app, sobre o MESMO JSON (documento
      da weblib roda sem mudança) + extensões opcionais: tipos (`choice`/`multi-choice`/`number`/`text`/`date`),
      `visibleIf` (resposta, contexto, escore), `scores[]` com faixas, `reserved`, "quem respondeu" (`filledBy`/
      `respondent`) e a fila `QuestionnaireAnswerQueue` (o `useAnswerQueue`). As 12 escalas do Vitalis viraram vetor de
      conformidade em `QuestionnaireScoringTest`. **Fora da kmplib:** as extensões na weblib (lacuna reportada ao
      `lib-web` pelo CTO) e a MESMA avaliação de condição/escore no servidor do Vitalis.
- [ ] **GAP-NUMBERFIELD-MIN-01 (Médio) — `NumberField(minValue = x)` recusa o PRIMEIRO dígito de número que começa abaixo
      de x.** O filtro (`filterNumberFieldInput`) confere a faixa a cada tecla: com `minValue = 5`, o "1" de "15" é
      recusado e 10–49 ficam impossíveis de digitar (o `NumberFieldInputTest` trava esse comportamento). O teto pode ser
      conferido na tecla (o número só cresce); o piso não — tem de ir para a validação no envio, com erro no campo (o
      padrão da fábrica). Achado ao portar o questionário, que por isso NÃO passa `minValue` ao campo. Correção: conferir
      só o máximo na tecla e deixar o mínimo para o `errorMessage` de quem chama; entra com piso (`simbolos: [NumberField]`
      restrito a quem passa `minValue`).

### Registrado em 08/out/2026 — origem: design do **Vitalis** (`Estudo-Sistema-Medico/docs/design/wireframes.md`)
> Sistema para médico autônomo/clínica pequena (prontuário, agenda, receita, estoque, financeiro).
> App do médico/secretária com paridade total ao portal web (sem videochamada). Par web em
> `Lib/weblib/docs/backlog.md` (mesma data). Protótipo real aprovado — "protótipo vence a
> biblioteca": os itens abaixo são o que o protótipo exige e NENHUMA das duas libs cobre hoje.

- [ ] **GAP-VIT-K01 (P1) — cabeçalho clínico COMPACTO fixo, com alerta por severidade e
      "pulse" ao bater com item de receita.** Barra fixa no topo da Consulta e da Receita (mesmo
      componente nas duas telas): identificação (nome·idade·peso·altura) + alergias (destaque
      vermelho se grave; "Nega alergias"/"Alergias não informadas" como estado neutro, não erro) +
      comorbidades + em uso + gestante. No app: **2 linhas compactas, expansíveis por toque**
      (RF-CON-02 do PRD do Vitalis). Ao incluir item de receita que bate com alergia/uso, o bloco
      correspondente pisca por ~2 ciclos (nunca contínuo). Não existe hoje nada parecido em
      `ui`/`ui.theme` — o mais próximo é `StatusChip`/`Badge`, que não cobre "contexto fixo
      multi-linha com estado de alerta e pulse". Par web: `GAP-VIT-W01`. Telas: PW-22/AM-09 (e
      onde ele aparece: PW-23/PW-29/AM-10/AM-12). Interino: componente do PRÓPRIO projeto
      (`core/ui/ClinicalHeader.kt`), usando `StatusChip`/tokens de severidade como peça interna.
- [ ] **GAP-VIT-K02 (P1) — comparador de fotos (lado a lado / controle deslizante / linha do
      tempo).** Já citado como lacuna no PRD do Vitalis (`§4`, "componente de comparação de fotos
      (weblib e kmplib)") e confirmado pelo protótipo (`App Médico v2` "Seção do prontuário" /
      fluxo de Fotos). Modo deslizante = duas imagens com `clip-path` controlado por slider; modo
      lado a lado = duas imagens 3:4; linha do tempo = tiras de sessão clicáveis. Não é
      `FullScreenGallery`/`ZoomableBox` (que são para UMA foto ou navegação sequencial, não
      comparação de DUAS). Par web: `GAP-VIT-W02`. Tela: AM-08 (sub-aba Fotos)/AM-17 (nova sessão).
      1º consumidor; promover quando houver 2º (QueiMap já tem o mesmo pedido registrado,
      `GAP-QUEIMAP-04` no backlog da weblib — **é o 2º consumidor real**, considerar promover já).
- [ ] **GAP-VIT-K03 (P1) — câmera com CONTORNO-GUIA da foto de referência (overlay semitransparente
      sobre o preview, posicionado como a foto anterior da mesma pose).** Diferencial #6 do produto
      (RF-FOT-02). `camera/` tem `PlateOcrAnalyzer`/preview de câmera, mas nenhum composable que
      desenhe uma silhueta/imagem de referência por cima do preview com alpha, para alinhar a pose.
      Tela: AM-17 ("Nova foto", contorno = recorte/silhueta da sessão anterior na mesma posição —
      frente/perfil D/E/costas). Sem par web (é câmera nativa — só mobile tira foto de progresso).
      Interino: `Canvas`/overlay desenhado no projeto sobre o preview da `camera`.
- [ ] **GAP-VIT-K04 (P1) — checklist de protocolo com itens "pendentes" para confirmar/desmarcar
      antes de aplicar, entrando como CÓPIA EDITÁVEL na lista principal (mudar a dose não altera o
      modelo).** É o coração do diferencial #2 (receita por protocolo, item a item — RF-REC-02):
      marcar "Multivitamínico" abre um painel com os itens PRÉ-marcados, o médico desmarca o que
      não quer, "Aplicar à receita" copia os itens restantes como entradas editáveis independentes
      do protocolo original. Não é um `Checkbox`/`ChoiceChipGroup` comum (eles não têm o estado
      intermediário "staged, aguardando confirmação em lote" nem a semântica de cópia). Par web:
      `GAP-VIT-W03`. Telas: AM-12 (Receita no app). Interino: painel próprio do projeto sobre
      `AppCheckbox` + lista.
- [x] **(Entregue na 2.265.0 — ver o registro de 09/out acima.)** **GAP-VIT-K05 (P2) — "runner" de formulário clínico CONFIGURÁVEL (modelo → seção → pergunta),
      com pergunta condicional, pontuação e flag "reservada" (a secretária não vê/pergunta).** A
      weblib já tem `QuestionnaireRunner` (`/ui`) para isso na web; a kmplib **não tem equivalente**
      — hoje quem roda um formulário de pré-consulta/anamnese/escala no app precisaria reescrever a
      lógica de seção→pergunta→condicional na tela. Usado pelo Vitalis em AM-13 (Triagem) e no
      "preencher pré-consulta pelo médico" dentro da consulta (AM-11). Escalas citadas no PRD:
      PHQ-2, GAD-2, Epworth, STOP-Bang, IPAQ curto, AUDIT-C, Bristol, ADAM, AMS, IIEF-5, IPSS, MRS —
      todas "modelo→seção→pergunta" com pontuação e exibição condicional por sexo/idade/resposta
      anterior. Par web: construtor fica só na weblib (admin), mas o RUNNER deveria ser o MESMO
      contrato de dados nas duas plataformas (o modelo é JSON vindo do backend, igual nos dois).
      Proposta: `FormRunner(template: FormTemplate, state, onAnswer)` em `ui` ou módulo novo,
      espelhando a API já pensada para `QuestionnaireRunner` da weblib.
- [ ] Não registrado como gap mobile: gravador de áudio com forma de onda (diário do paciente/
      "ditar consulta") — a kmplib **já tem** `voice`/`media` (`createSpeechRecognizer`,
      `AudioCapture` com `levels`/`frames`); é gap **só do lado web** (`GAP-VIT-W04`), onde o
      paciente usa a PÁGINA por link, sem app.

### Registrado em 08/out/2026 — manifesto do app herda superfície que ele não usa (security-review do Escuta)
- [ ] **GAP-MANIFESTO-TRANSITIVO-01 (Baixo) — `kmplib-firebase` e `kmplib-monetization` mesclam no manifesto de todo app
      o que só serve a quem usa Firebase Auth / venda na loja.** `kmplib-firebase` traz `firebase-auth` (GitLive + `firebase-auth-ktx`)
      e, com ele, `com.google.firebase.auth.internal.GenericIdpActivity` e `RecaptchaActivity` **exportadas** — app own-auth que
      só quer o FCM leva duas Activities expostas sem função. `kmplib-monetization` (purchases-kmp/Play Billing) traz
      `com.android.vending.BILLING` + `<queries>` de billing para app em `MonetizationMode.NONE`. Hoje o app corrige com
      `tools:node="remove"` (Escuta: `mobile/composeApp/src/androidMain/AndroidManifest.xml`). Pedido: separar o push do Firebase
      Auth (artefato/feature próprio, ou `firebase-auth` só para quem o declara) e o billing do resto da monetização (house ads
      e cota não precisam da loja); enquanto isso, documentar no catálogo o bloco de `tools:node="remove"` para app own-auth/sem loja.

### Registrado em 08/out/2026 — formulário espremido pelo teclado debaixo de Scaffold
- [x] **GAP-FORM-INSETS-01 — entregue na 2.262.5** (`FormContainer(contentPadding = innerPadding)`): o KDoc mandava
  `Modifier.padding(innerPadding)`, que não consome inset, e o `imePadding` interno somava teclado + banner + barra
  de gestos (10 apps corrigidos à mão em 08/out). Agora `padding(it).consumeWindowInsets(it)` na origem.

### Registrado em 07/out/2026 — modo automação para app sem dublê da loja
- [x] **GAP-AUTOMACAO-SEM-LOJA-01 — entregue na 2.262.0** (`AutomationSignal.QA_RUNNER`): ~46 apps só com anúncio
  ficavam sem `AutomationMode` e o "Está gostando…?" reprovava a suíte Maestro (Lua Certa). Marca do qa-runner no
  aparelho (`setprop`/`defaults write -g`), lida só em binário depurável. Pendente fora da lib: atualizar o runner
  no Mac; depois, os subflows `fechar-avaliacao.yaml` dos apps podem sair quando cada app for tocado.

### Registrado em 07/out/2026 — GAP-B-REAUTH-ADOCAO-01 (step-up), pendências do security-review da 2.261.0
> Entregue na 2.261.0: `RecentAuthCoordinator`/`RecentAuthHost` + 401 `REAUTH_REQUIRED` tipado no `DomainApiClient`/`RestRepository`.
- [x] **GAP-REAUTH-SOCIAL-PROVA-01 (Médio) — ATENDIDO na 2.304.0** (par da backlib 0.190.0: `/social/reauth/start` e `/social/reauth/nonce` com Bearer, `auth_time` do Google conferido, sessão social `amr fed`). Texto original: reautenticação SOCIAL não forçava nova prova no provedor. `SocialSignIn.reauthenticate`
      refaz o login normal: com a sessão do Google viva no aparelho, confirmar vira escolher a conta. Correção cruzada: no fluxo de
      reautenticação mandar `prompt=login` + `max_age=0` (Credential Manager/`GIDSignIn` no nativo; `/social/start?reauth=1` no BFF) **e**
      a backlib conferir o `auth_time` do id_token do provedor dentro da janela antes de emitir `auth_time` novo. Par em `Lib/backlib/docs/backlog.md`.
      Por senha não há lacuna; Apple nativa já pede biometria.
- [ ] **GAP-REAUTH-OUTBOX-01 (Baixo) — `kmplib-sync`: `classifyRestFailure` trata todo 401 como retentável.** Uma escrita da fila numa rota
      com `requireRecentAuth` seria repetida até expirar. Hoje nenhuma ação sensível passa pela outbox; quando passar, classificar
      `REAUTH_REQUIRED` como terminal (precisa do `serverCode` no `RestWriteState`).

### Registrado em 07/out/2026 — textos fixos em pt-BR achados na tradução dos apps GLOBAL (Call Recorder, Esquecido)
> Decisão do fundador (06/out): app GLOBAL sai com o app traduzido nos 4 idiomas. A tradução dos apps esbarrou em dois textos que
> moram na lib e não passam pelos recursos `kmplib_*` — o app não tem como trocá-los.
- [ ] **GAP-I18N-AUDIOBAR-01 (P1) — `kmplib-media`: `AudioPlayerBar` com `contentDescription` fixo em pt-BR** ("Reproduzir",
      "Pausar", "Reproduzir novamente", "Progresso da reprodução") e **sem `testTag`** no botão. Pedido: textos nos recursos da lib
      (4 idiomas, `rememberAudioPlayerBarTexts()`) + ids `audio-player-btn-play`/`audio-player-progresso`. Hoje o flow do Call Recorder
      toca o botão pela descrição com regex dos 4 idiomas (`.maestro/funcionalidades/03-reproduzir.yaml`) — trocar por id quando sair.
- [ ] **GAP-I18N-NOTIFCHANNEL-01 (P1) — `kmplib-platform`: canais de notificação do Android com nome fixo em pt-BR**
      (`NotificationScheduler.android.kt`: "Notificações", "Notificações gerais do aplicativo", "Notificações Importantes", …) — é o
      que aparece em Configurações → Apps → Notificações para quem usa o app em inglês/espanhol. Pedido: nome/descrição dos canais
      nos recursos nativos da lib (`res/values-*`) — e, ao trocar de idioma, `createNotificationChannel` de novo atualiza o nome.

### Registrado em 06/out/2026 — origem: design do **App do Personal** (`Estudo-App-Personal/docs/design/gaps-de-lib.md`)
> Plataforma de personal trainer (2 apps + portal + relógio), arquétipo D+B, protótipo aprovado (protótipo vence a lib: o desenho vira primitivo do
> projeto; aqui só **capacidade ausente** e o que ≥ 2 apps vão repetir). Par web em `Lib/weblib/docs/backlog.md` (GAP-PT-W*). Detalhe de cada item no arquivo de origem.
- [x] **GAP-PT-M03 (P0) — `kmplib-camera`: gravar vídeo com tela própria — ENTREGUE na 2.286.0** como `VideoRecorderCamera`
      (`camera.video`): CameraX `VideoCapture<Recorder>` + `AVCaptureMovieFileOutput`, teto que para sozinho pela plataforma, contagem
      regressiva, frontal/traseira, `CameraGuide`, `VideoRecorderError`. Fica: lanterna, pausar/retomar, zoom; prova em aparelho.
- [x] **GAP-PT-M04 (P0) — `kmplib-video`: preparar vídeo no aparelho — ENTREGUE na 2.286.0** (`video.transcode.VideoTranscoder`: H.264
      720p ~2 Mbps 30 fps, corte, sem áudio, miniatura). iOS em `AVAssetReader`+`AVAssetWriter`, NÃO `AVAssetExportSession` (só aceita
      preset; o 720p sai a 5–8 Mbps). Fica: prova de tamanho real em aparelho (1080p/4K, HDR).
- [x] **GAP-PT-M05 (P0) — `kmplib-sync`: upload retomável direto ao storage — ENTREGUE na 2.287.0 (L-K2)** (`DirectUploadOutbox`, `sync.direct`: multipart pré-assinado, ETag por parte, WorkManager / sessão de fundo do `URLSession`, só Wi-Fi, conta). Aberto: prova em aparelho e contra R2 real; serviço em 1º plano para upload contínuo > 10 min não entrou (o corte perde só a parte em voo).
- [x] **GAP-PT-M11 (P0) — `kmplib-workout` e `kmplib-health`: ENTREGUES** (08/out; motor por volta/estágio na 2.266.0; FC por
      BLE `HeartRateMonitor` + dublê `SimulatedHeartRateSensor`, regra do repositório em commonMain e as tabelas de casos
      `kmplib-workout-fixtures` na 2.269.0; duração informada `CompleteSet(durationSeconds)` e troca `SwapExercise` na 2.275.0, lote MA4a). **Pendente de APARELHO (spike 0.7, fundador):** FC por BLE com cinta/relógio
      reais, reconexão física, `bluetooth-central` em 2º plano, leitura/escrita real de HealthKit e Health Connect.
- [ ] **GAP-PT-M02 (P1) — `LoopVideo`**: vídeo isolado em laço, mudo, fonte local, toque pausa (hoje `FeedVideo` exige `FeedVideoHost`).
- [x] **GAP-PT-M06 + M12 (P1) — `AudioRecorder` (arquivo, segurar/tocar, onda) + kit de chat — ENTREGUE na 2.287.0 (L-K2)** (`AudioRecorder` + `media.voicenote`; artefato `kmplib-chat`; junta com `GAP-ME-02`). Aberto: validação em aparelho (gravação, onda extraída, leitor de tela).
- [x] **GAP-PT-M07 (P1) — player de revisão — ENTREGUE na 2.286.0**: `VideoPlayerState.stepFrame(±1)` + busca exata no iOS,
      `VideoTimeline(markers, onSeek, onAddAt)` e `VideoFrameStepControls`. Fica: textos do `kmplib-video` nos 4 idiomas (hoje pt-BR literal).
- [ ] **GAP-PT-M08 (P1) — `platform`: `Haptics.vibrate(pattern)` + `NotificationScheduler.scheduleOnce/cancel`** (fim do descanso com o app em 2º plano; `SoundEffectPlayer` não toca no Silencioso).
- [x] **GAP-PT-M09 (P1) — `monetization`: degrau × ciclo no paywall** — ✅ **2.316.0**: `PaywallConfig.tiers = PaywallTierConfig`, chips de degrau, selo por degrau, degrau atual de fora, troca de plano pela loja (Play `oldProductId` + `replacementMode`; Apple mesmo grupo). Origem: RondAki (`ProvedorDaFaixa` sai na migração).
- [x] **GAP-RONDAKI-QUOTA-DETAILS — `DomainResult.Quota` descartava `code`/`message`/`details` do 402** — ✅ **2.316.0**: `Quota(quota, serverCode, serverMessage, message, details, detailsJson)` + `recurso`/`limite`/`uso`/`degrauSugerido`/`faleConosco`/`decodeDetail`. Origem: RondAki (`degrauSugerido` abre o paywall no degrau certo).
- [ ] **GAP-PT-M17 (P1, verificação) — `AppTheme` com `colorScheme`/`displayFontFamily` trocados em runtime** (marca do personal depois do login).
- [ ] **GAP-PT-M01 (P1, nasce no projeto) — `MuscleMap`** frente/costas, 3 níveis, leitura e seleção; **candidato** a `kmplib-ui` no 2º consumidor (Meu Fisio).
- [ ] Candidatos P2/P3 (nascem no projeto): M13 cálculos de avaliação física · M14 `WeeklyBars`/`MonthCalendar`/`HeatGrid` · M15 `RestRing` · M16 `PhotoCompare` · M10 relógio Fase 1 (Live Activity + notificação contínua, molde na casca) · verificações M18 (`AppBottomNavBar` sem indicador) e M19 (botões sociais públicos).

### Registrado em 06/out/2026 — rótulo da barra de abas cortado (Meu Estacionamento, iPhone 17 Pro)
- [x] **GAP-UI-BOTTOMNAV-LABEL-01** — ✅ **2.255.0**: `AppBottomNavBar` mede o rótulo (`TextMeasurer`) e reduz a
      fonte até 10 sp antes de usar reticência; insets laterais com `displayCutout`. "Configurações" em 4 abas.

### Registrado em 06/out/2026 — banner que acompanha a lista (Piadaria, Favoritas vazias)
- [x] **GAP-ADS-LIST-01** — ✅ **2.254.0**: `ListFooterBannerAd` + `EmptyStateWithBannerAd` + `listAdStateOf` —
      lista vazia = banner grande (quadrado/3:1 pela altura medida) no estado vazio; com itens = `STANDARD` no
      rodapé; carregando = nenhum. Casca-mobile (`ItemListScreen`) e Piadaria (Favoritas) adotados.
- [x] **GAP-UI-TILE-WORDBREAK-01** — ✅ **2.254.0**: `CommunicationTile` não parte palavra ("Sentiment / os" no
      iPhone 17 Pro, Minha Voz): fonte teto pela palavra mais longa + `TextAutoSize.StepBased`, piso 12 sp.

### Registrado em 05/out/2026 — link iOS com Kotlin 2.3.20 (purchases-kmp 2.x)
- [ ] **Publicar a 2.253.0 no Maven Central — só do Mac** (os alvos iOS existem só em `HostManager.hostIsMac`;
      no servidor saiu só o mavenLocal). Piloto Chamada Fácil já linkou e abriu no simulador (05/out, 21:56).
- [ ] Migrar os apps com monetização no iOS (`spm_ios.py` + Kotlin 2.3.20) — aviso `f2ec305c` no Nexus, com a
      lista dos de produção com cliente (LocAki, LocaSys, Meu Barbeiro).
- [x] ✅ **2.253.0** (purchases-kmp 3.11.0; link a validar no Mac — piloto Chamada Fácil; demais apps migram o SPM depois) **GAP-MON-RCKMP3-01 (P0 para quem está em Kotlin 2.3.20)** — `Undefined symbols:
      _kniprot_cocoapods_PurchasesHybridCommon1_RCPurchasesDelegate` no link iOS de todo app em Kotlin 2.3.20 com
      a monetização (Chamada Fácil, Piadaria e a casca-mobile, que está em 2.3.20). Causa: defeito conhecido do
      purchases-kmp 2.x com K/N 2.3.20 (RevenueCat/purchases-kmp#759); exposto na kmplib 2.250.0 (listener de
      `CustomerInfo` = 1ª referência ao protocolo). LocAki (Kotlin 2.3.0) linka.
      Saída do fornecedor: purchases-kmp **3.x** (3.11.0 compilado com Kotlin 2.3.20). Viabilidade conferida em
      05/out: com `revenuecatKmp = "3.11.0"` a kmplib compila Android + `iosArm64` e a suíte (3.474) passa sem
      mudar código. Falta, e por isso não saiu como patch: (1) link no Mac; (2) casca-mobile e cada app tiram os
      produtos SPM `PurchasesHybridCommon` e `RevenueCat` (o SDK vem no klib — manter os dois linka o RevenueCat
      duas vezes, purchases-kmp#882); (3) `Nexus/fabrica/spm_ios.py` e `IOS_INTEGRATION.md` deixam de amarrar
      `revenuecatKmp`/`revenuecatIosSpm`; (4) sai como **2.253.0** com plano de migração (quebra o iOS de quem
      não tirar o SPM). Até lá: app com monetização fica em Kotlin 2.3.0.

### Registrado em 05/out/2026 — rede móvel que pisca (2.252.0, LocAki em produção)
- [x] **GAP-NET-RETRY-01** — ✅ **2.252.0**: `HttpClientOptions.retry` (`HttpRequestRetry` oficial, só
      GET/HEAD/OPTIONS, transporte + 502/503/504, 2 tentativas, jitter, teto total = `requestTimeoutMillis`).
- [x] **GAP-DATA-SINGLEFLIGHT-01** — ✅ **2.252.0**: `RestRepository.list`/`getById` idênticos em voo = 1 GET.
- [x] **GAP-NET-RETRY-BODY-01** — ✅ **2.252.4**: corpo cortado depois do `200` entra na nova tentativa
      (`ReadBodyInsideRetry`); `handleApiCall` registra a causa real (tag `ApiCall`).
- [x] **GAP-DATA-SINGLEFLIGHT-TESTABILITY-01** — ✅ **2.252.3**: `RestConfig.requestDispatcher` (o teste injeta o
      dispatcher do `runTest`); falha de leitura compartilhada nunca vai ao tratador de não tratadas.
- [x] **GAP-DATA-SINGLEFLIGHT-SCOPE-01** — ✅ **2.252.2**: a leitura compartilhada roda no escopo do repositório
      (cancelar o primeiro chamador não derruba quem pegou carona; contagem de referências; exceção original a todos).
- [x] **GAP-DATA-CACHE-GENERATION-01** — ✅ **2.252.1**: leitura em voo durante mutação não grava cache nem serve de
      carona (geração do cache). Era defeito antigo (cache gravado depois do `clearCache`), alargado pela 2.252.0.
- [ ] **GAP-DATA-MUTATION-ERROR-01 (P3)** — mutação que FALHA (ex.: timeout com o servidor tendo aplicado) não
      invalida o cache; o registro pode ficar até 30 s com o valor anterior. Avaliar invalidar em toda mutação
      concluída, sucesso ou erro (custo: um GET a mais depois de erro de validação).
- [ ] **GAP-DATA-CACHE-TOKEN-01 (P2)** — o cache de 30 s do `RestRepository` é chaveado SEM o token: logout +
      login de OUTRA conta em < 30 s pode servir a lista da conta anterior se o app não chamar `refresh()`.
      Correção: chavear o cache pelo token (como a coalescência já faz) ou limpar na troca de sessão.
- [ ] **Coalescência no `DomainApiClient` (sync/rest)** — só se um app com `DomainApiClient` mostrar o mesmo
      padrão de GET repetido na abertura (hoje o caso é só `RestRepository`).

### Registrado em 03/out/2026 — premium sem estado "não resolvido" (2.249.0, achado de revisão no Super 8)
- [x] **GAP-MON-PREMIUM-RESOLVED-01** — ✅ **2.249.0**: `PremiumStatus` (`Unknown`/`Premium`/`Free(reason)`),
      `MonetizationManager.premiumStatus`/`isPremiumResolved`/`awaitPremiumResolved`, teto configurável,
      `declareNotMonetized()`; `initialize` lê o `CustomerInfo` na abertura; sync que falha não rebaixa o assinante.
- [x] ✅ **2.250.0** (listener com encadeamento; compra promovida inicia na hora — validar no Mac) **GAP-MON-CUSTOMERINFO-LISTENER-01 (P2)** — escutar `CustomerInfo` em tempo real (`Purchases.delegate` /
      `onCustomerInfoUpdated`, o listener recomendado pela RevenueCat) para renovação/expiração com o app aberto
      e compra feita em outro aparelho. Hoje a atualização depende de compra/restauração/identify/sync. Cuidado
      ao ligar: o delegate também recebe `onPurchasePromoProduct` (compra promovida da App Store) e precisa
      chamar `startPurchase` para não travar essa compra — exige validação no Mac.
- [ ] **Validar no Mac a compra promovida da App Store com o delegate da 2.250.0 e a trava da 2.403.0** (StoreKit config no simulador:
      `xcrun simctl openurl booted "itms-services://?action=purchaseIntent&bundleId=<bundle>&productIdentifier=<produto>"`
      → a folha de compra abre e, concluída, `premiumStatus` vira `Premium`).
- [ ] **Migrar consumidores com gate premium** para `premiumStatus` quando forem tocados (Super 8 primeiro:
      `BracketAccessUseCase.canUse()`, `CanCreateTournamentUseCase` com `isPremium.first()`).

### Registrado em 03/out/2026 — motor de torneio (2.248.0)
- [x] **Chaveamento compartilhado** — ✅ **2.248.0**: módulo `kmplib-tournament` (promovido do TorneioDePenalti,
      generalizado para raquete: placar por sets, `MatchFormat`, `StandingsRules` com presets `BEACH_TENNIS`/`FOOTBALL`,
      3º lugar, W.O./desistência, semeadura por campanha). Consumidores: Super 8 (chaveamento premium), app novo de
      beach tennis, TorneioDePenalti (migra quando tocado).
- [ ] **GAP-TOURNAMENT-UI-01 (P3) — componentes de chave/tabela** (árvore do mata-mata, tabela de grupo). Só quando o
      Super 8 e o app novo mostrarem o MESMO desenho — sem dois desenhos iguais é abstração especulativa (estudo §3).
- [x] **GAP-TOURNAMENT-02** — ✅ **2.415.0** (`tournament.engine`: `GroupStageOptions.bestOfNextPlace`). Era: **"melhores 2ºs/3ºs" quando a conta de vagas não fecha potência de 2** como opção do
      `Qualifiers` (hoje o app monta com `Standings.rankAcrossGroups`). Promover quando o 1º app pedir.
- [ ] **GAP-TOURNAMENT-03 (P3) — rei da quadra por rali** (5 duplas, só o rei pontua, sai quem ficou menos tempo como rei): é marcação ao
      vivo por eventos, não tabela. 2ª versão do Torneia.
- [ ] **GAP-TOURNAMENT-04 (P3) — melhora da agenda por trocas** (menos espera entre jogos, última rodada do grupo ao mesmo tempo). A de hoje
      cumpre todas as regras duras, mas não otimiza conforto.

### Registrado em 03/out/2026 — id por opção (2.247.0)
- [x] **Id por segmento/chip de escolha única** — ✅ **2.247.0**: `OptionTestTags` + `testTag`/`optionTestKeys` em
      `SegmentedControl`, `ChoiceChipGroup` e `FilterChipRow` (Arroba Certa tocava "Kg" por posição).
- [ ] **GAP-A11Y-SELECIONADO-01 (P3) — sufixo ", selecionado" fixo em pt-BR na `contentDescription`** de
      `SegmentedControl`, `ChoiceChipGroup`, `FilterChipRow` e `ThemeChipGrid`. O nó já tem `selected` (M3
      `selectable`), então o leitor de tela anuncia o estado DUAS vezes, e em en/es/pt-PT uma delas sai em
      português. Correção: tirar o sufixo e só pôr `contentDescription` quando `optionContentDescriptions` vier.
      **Não é aditivo** — o flow do MinhasHoras (`04-status.yaml`) afirma `".*Pago, selecionado.*"`; migração:
      flows passam a tocar `<grupo>-<chave>` (2.247.0) e afirmar pelo efeito na tela (ou `checked: true` em
      `runFlow when platform Android` — o Compose publica `selected` como checked fora de `Role.Tab`); só então a lib troca.

### Registrado em 02/out/2026 — barras do sistema e login (achados da 2.241.0)
- [ ] **GAP-IOS-STATUSBAR-01 (P2) — cor da status bar POR TELA no iOS** (`ui/theme/SystemBars.ios.kt` é no-op de
      propósito). Num app Compose hospedado em SwiftUI, o `preferredStatusBarStyle` do controller do Compose não é
      consultado, e `overrideUserInterfaceStyle` na janela muda o trait que o `isSystemInDarkTheme()` lê (app que segue
      o sistema ficaria preso no modo forçado). Caminho a avaliar NO MAC: o controller do Compose como raiz da janela
      (ciclo de vida UIKit, sem `UIViewControllerRepresentable`) com `ComposeUIViewControllerDelegate`, na casca — e só
      então `SystemBarsAppearance` passa a valer no iOS. Até lá: tela segue o tema; app de tema fixo usa
      `UIUserInterfaceStyle` no `Info.plist`. Atinge quem pinta faixa de marca escura no topo de um app claro.
- [ ] **GAP-AUTH-LABEL-01 (P3) — a `backlib-auth-local` manda o rótulo default como se fosse configurado**
      (`GET /config` → `identifierLabel` nunca vazio). A kmplib 2.241.0 reconhece os defaults pelo TEXTO
      (`resolveIdentifierLabel`); o contrato certo é o servidor dizer se o rótulo é próprio (campo booleano, ou omitir
      o default). Pedido ao `lib-backend`; ao sair, a lista de textos em `LoginRules.kt` vira legado.
- [x] **GAP-CASCA-LOGIN-01 (P2) — a `LoginViewModel` da casca não consulta `OwnAuthApi.identifierConfig()`**: o campo
      nasce em modo `EMAIL` (rótulo "E-mail", teclado de e-mail) num produto cujo servidor está em `BOTH`. Apps mais
      novos (Meu Estacionamento) já copiam o `cfg.identifierMode`; a casca não. Achado de leitura, fora do escopo da 2.241.0.
      ✅ **casca-mobile, 02/out** — a `LoginViewModel` recebe `identifierConfig` (o DI passa `OwnAuth.api.identifierConfig()`)
      e o consulta no `init`; falha = o login de sempre. Na mesma rodada o `signIn()` passou a soltar o `isLoading` em
      qualquer saída menos o sucesso (repositório que lança não deixa mais a tela morta, e a mensagem é fixa — a da
      exceção pode trazer trecho da resposta, com token). Só casca: sem versão nova da lib.

### Registrado em 02/out/2026 — login social pelo navegador sem desfecho (achado no re-review da 2.240.1)
- [x] **GAP-AUTH-SOCIAL-01 (P1) — aba do navegador fechada sem concluir deixa o login social pendente** (`auth/social`,
      Android, modo `BACKEND`): `SocialBrowserLogin.authenticate` só terminava por `handleRedirect` ou `cancel()`, e
      nada chamava o `cancel()` quando a pessoa fechava a aba — `isGoogleLoading` preso até reabrir o app.
      ✅ **2.241.1** — `Application.ActivityLifecycleCallbacks` registrado no `authenticate` (`BrowserReturnWatch`): uma
      tela do app voltar à frente com o pedido pendente = cancelado, com folga de 750 ms para o redirect que chega
      junto e sem agir em tela dividida. `BrowserReturnWatchTest`. **Falta a prova em aparelho** (roteiro no CHANGELOG).
- [ ] **GAP-AUTH-SOCIAL-02 (P2) — o *deep link* de volta não é amarrado ao pedido que o originou, e a "Custom Tab"
      é aberta sem `androidx.browser`** (`auth/social`, Android). (a) O redirect traz só `codigo`; o cliente entrega
      ao pedido pendente do momento, seja qual for. Um redirect atrasado de uma tentativa anterior completa a tentativa
      nova com o código da antiga — o backend recusa na troca (PKCE: o `verifier` é outro), então o efeito é uma
      tentativa que falha, não uma sessão. Correção: o `start` devolver um identificador da tentativa que volta no
      *deep link*, e o cliente só completar o pedido que tem o mesmo (exige par na backlib). (b) O `Intent` leva só o
      extra `SHARE_STATE`; sem `EXTRA_SESSION` o Chrome tende a abrir aba comum em vez de Custom Tab (conferir em
      aparelho). O padrão é `CustomTabsIntent` do `androidx.browser` — e, com a aba dentro da tarefa do app, uma
      Activity de gestão com `CLEAR_TOP` para fechá-la na volta, como o AppAuth. Achado do review da 2.241.1.

### Registrado em 02/out/2026 — intersticial de abertura perdido (teste do agente, Piadaria Android)
- [x] **GAP-ADS-OPEN-01 (P0) — o intersticial pedido no 1º frame era descartado** (`ads`): lista do apps-api ainda
      vazia (e, no gerenciado, roteamento ainda no `defaults`) → `onDismiss` na hora, sessão sem abertura. ~30 apps de
      `1-Apps-Offline-Ads` pedem o intersticial na primeira tela. ✅ **2.236.0** — espera a primeira carga até 5 s
      (`AdLoadState`, `loadState`/`awaitFirstLoad` no `CustomAdManager` e no `AdRouter`, `onShown`, `firstLoadTimeout`).
- [ ] **GAP-MON-PREMIUM-01 (P2) — "é premium?" não tem estado de "ainda não sei"** (`monetization`): o
      `MonetizationManager.shouldShowAds` nasce `true` no Freemium (assinatura `isActive=false` até alguém chamar
      `syncSubscriptionState`, hoje só o `EntitlementProvider`). Um assinante Freemium pode ver o intersticial de
      abertura antes de a loja responder — o anúncio FECHA quando o premium chega (2.236.0), mas aparece. Correção
      certa: o repositório publicar a primeira leitura do `customerInfo` (sync no `initialize` + listener
      `UpdatedCustomerInfo` do SDK) e um `entitlementLoadState`, que o `decideInterstitial` passa a esperar junto.
      Não afeta `AdsOnly` (sem premium) — a categoria do defeito acima.

### Registrado em 02/out/2026 — prova de publicidade no Maestro
- [x] **GAP-ADS-QA-01 (P1) — ids de "o anúncio apareceu"** (`ads`): `ads-banner`/`ads-banner-carregado`,
      `ads-interstitial`/`ads-interstitial-carregado`. ✅ **2.232.0**.
- [x] **Regra para diálogo com `testTag`**: `Dialog`/`ModalBottomSheet` são outra janela no Android e NÃO herdam o
      `testTagsAsResourceId` da raiz — o conteúdo se embrulha em `WithTestTagsAsResourceId`. Em 02/out só o
      `CustomInterstitialAd` tinha tag dentro de diálogo (corrigido na 2.232.0); todo diálogo da lib que ganhar
      `testTag` daqui em diante segue a mesma regra.
- [x] **GAP-UI-QA-02 (P1) — TODA janela própria da lib visível ao Maestro** (`ui`/`platform`/`central`/`media`/`video`):
      a regra acima só valia para o intersticial; `AppDialog` (e `AppAlertDialog`, `AppInputDialog` — o "digite
      EXCLUIR"), `ConfirmationDialog`, folhas e menus saíam com `resource-id=""` (teste do Mac, Palpite Certo, 02/out).
      ✅ **2.234.0** — `Modifier.exposeTestTagsAsResourceId()` (`platform.automation`) no nó-raiz de cada janela,
      ids `DialogTestTags` (`dialogo`, `dialogo-titulo`, `dialogo-mensagem`, `dialogo-input`, `dialogo-btn-confirmar`,
      `dialogo-btn-cancelar`, `dialogo-btn-fechar`, `dialogo-folha`, `dialogo-menu`) e um teste que VARRE a lib e
      reprova janela nova sem a flag.
- [x] **GAP-UI-QA-03 (P1) — janela do Material3 chamada DIRETO pelo app** (Prospecta, Meu Fisio, LocAki — 06/out):
      ✅ **2.257.0** — invólucros `AppAlertDialog`/`AppBasicAlertDialog`/`AppDialog`/`AppDatePickerDialog`/
      `AppModalBottomSheet`/`AppDropdownMenu`/`AppExposedDropdownMenu`/`AppPopup`, mesma API, travados contra o
      bytecode do Material3 (`AppMaterialWindowsTest`). Migração dos apps: lote a lote (lista no handoff de 06/out).
      Sem invólucro: `TimePickerDialog`, `TooltipBox` (nenhum app usa).
- [x] **GAP-MON-IDENT-01 (P2) — amarrar a identidade da loja à sessão** (`monetization`): a cola "identify no login,
      resetIdentity no logout" estava escrita à mão em 5 apps (Backhand `IdentidadeNaLoja`, Acervo `BillingIdentity`,
      TaFeito, PalpiteCerto, Meu Fisio), nos repasses da 3ª leva (ChecklistVeicular, ControleDeValidade) e na casca.
      ✅ **2.233.0** — `MonetizationManager.bindIdentity(auth|Flow, alerts)` + porta `ensureIdentityForPurchase()`
      (igualdade com a conta logada), `PaywallViewModel` recusando sem ela. Junto: plugin
      `br.com.codecacto.kmplib.store-double` (trava do dublê pela variante) e `IOS_INTEGRATION.md` corrigido.
- [ ] **GAP-QA-DEMO-01 (P3) — o plugin `store-double` gerar o catálogo de demonstração** (`monetizacao.yaml` →
      `PlanosDeDemonstracao.kt`) e trocar o `srcDir` `*QaDemo`/`*QaNoop` sozinho. Hoje ~60 linhas disso seguem
      copiadas no `build.gradle.kts` de cada app (casca → apps). Só a trava subiu na 2.233.0.

### Registrado nesta rodada (29/set/2026) — origem: design do **Folha de Axé** (`8-Sistemas-Portal-App/FolhaDeAxe/docs/design/wireframes.md` §16)
> Nenhum bloqueia o projeto (contorno local mínimo em cada um). Par web em `Lib/weblib/docs/backlog.md`.
- [x] **GAP-FA-K01 (P1) — "reduzir movimento" do sistema** (`platform`): `isReduceMotionEnabled()` +
      `rememberReduceMotion()` reativo. Android: `Settings.Global.ANIMATOR_DURATION_SCALE`/`TRANSITION_ANIMATION_SCALE`
      = 0 ("Remover animações"); iOS: `UIAccessibility.isReduceMotionEnabled` + `UIAccessibilityReduceMotionStatusDidChangeNotification`.
      A web tem `prefers-reduced-motion`; o app não tem par, e cada app com animação precisa (acessibilidade).
      ✅ **2.228.0** — `platform.motion` (`rememberReduceMotion`, `LocalReduceMotion` provido pelo `AppTheme`).
- [x] **GAP-FA-K02 (P2) — `AppTheme` com duas famílias de fonte** (`ui/theme`): `displayFontFamily` (display/headline/
      titleLarge) + `fontFamily` (corpo/rótulo). Hoje `createAppTypography` recebe uma só e projeto editorial (serifa + sans)
      sobrepõe `MaterialTheme(typography)` à mão. ✅ **2.228.0** — `AppTheme(displayFontFamily)`.
- [x] **GAP-FA-K03 (P2) — render genérico de desenho → PNG** (`ui/share`): `renderDrawingToPng(widthPx, heightPx,
      textMeasurer) { DrawScope }` extraído de `renderShareCardToPng`/`renderGameShareCardToPng`, para card de story com
      layout próprio (projeto com protótipo) usar só o motor. ✅ **2.228.0** — `renderDrawingToPng { DrawScope }` (o
      `TextMeasurer` entra pelo lambda, não como parâmetro).
- [x] **GAP-FA-K04 (P2) — ambiente sonoro em laço** (`media`): `AmbientSoundPlayer` — asset em bytes, laço sem emenda,
      fade in/out, volume, pausa em `ON_STOP`, mistura com o áudio de outros apps. `AudioPlayer` (caminho, sem laço/fade)
      e `SoundEffectPlayer` (efeito curto) não cobrem. ✅ **2.228.0** — `AmbientSoundPlayer` (Media3 / `AVAudioPlayer` `.ambient`).
- [x] **GAP-FA-K05 (P2) — gerar `.ics`** (`core` + `platform`): `IcsCalendar.build(events)` (RFC 5545: `VEVENT`, TZID,
      `VALARM`, escape/dobra de linha) + atalho `shareIcs` via `ShareHandler.shareFile`. "Adicionar à agenda" recorrente.
      ✅ **2.228.0** — `core.ics.IcsCalendar` (paridade byte a byte com o `buildIcs` da weblib) + `ShareHandler.shareIcs`.
- [x] **GAP-FA-K06 (P1) — own-auth sem `username` e sem editar o próprio nome** (`auth`): o `User` não tinha
      `username` e não havia chamada para o `PATCH <auth>/me` da backlib 0.140.0. ✅ **2.229.0** — `User.username`
      (lido do `GET /me` após cada login, best-effort), `OwnAuthService.updateOwnProfile(name, username)`/`refreshOwnProfile()`,
      `OwnAuthException.ProfileRejected.fieldError(campo)` + `OwnAuthErrorCodes`.
- [ ] **(ideia, sem pedido) e-mail editável no own-auth** — depende do `GAP-B-AUTHLOCAL-EMAIL-CHANGE-01` da backlib
      (confirmar posse do endereço novo). Abrir quando a backlib tiver a rota.
- [ ] **Validação no Mac/device (2.228.0):** laço e fade do `AmbientSoundPlayer` (ouvir a emenda com `.m4a`), "Reduzir
      Movimento" alternado com o app aberto, e o `.ics` do `shareIcs` importado no Calendário do iOS.
- [ ] **(ideia, sem pedido) "Adicionar à agenda" NATIVO** — `EKEventEditViewController` (EventKitUI) no iOS e
      `Intent.ACTION_INSERT` em `CalendarContract.Events` no Android abrem o formulário do evento já preenchido, sem
      passar pelo share sheet. Abrir só se um produto pedir; o `shareIcs` cobre o caso multiagenda.
- [ ] **(ideia) componentes animados da lib respeitarem `LocalReduceMotion`** (ex.: `ProgressRing` com animação de
      entrada, shimmer de esqueleto) — auditar quando um app com a preferência ligada reclamar.

### Registrado nesta rodada (29/set/2026) — origem: design do **Rede de Ofertas** (`8-Sistemas-Portal-App/RedeDeOfertas/docs/design/gaps-de-lib.md`)
- [x] **G1 — `PriceHistoryChart`** (degrau, eixo Y real em BRL, menor preço, toque, acessível). ✅ **2.227.0**.
      Par web: `@codecacto/weblib/charts` `PriceHistoryChart` (lib-web).
- [x] **G10 — `AppSwitch`** — não era lacuna: existe desde a 2.12.0.
- [x] **G11 — `PermissionBanner`** + `UrlLauncher.openNotificationSettings`, `PermissionManager.currentStatus`,
      `PermissionState.openSettings/refreshNow`. ✅ **2.227.0**.
- [ ] **Validação visual no Mac/emulador** do `PriceHistoryChart` (balão no toque, legenda) e do `PermissionBanner`
      (voltar das Configurações e a faixa sumir) — via fila do Qualidade quando o Rede de Ofertas tiver a tela.

### Registrado nesta rodada (29/set/2026) — origem: design do **Colinha do Voto** (`1-Apps-Offline-Ads/Colinha do Voto/docs/design/wireframes.md` §5)
- [x] **GAP-CV-01 (P0) — PDF de layout livre.** ✅ **2.225.0** — `pdf.canvas` (`buildPdf`/`recordPdf`, `PdfPageSize`
      em mm, bobina `FitContent`, `text`/`textBlock`/`textInBox`/`line`/`rect`/`image`/`offset`, `PdfFontFamily.fromBytes`).
      **Pendente no Mac:** `./gradlew :kmplib-pdf:iosSimulatorArm64Test` (`PdfCanvasIosRenderTest`) + conferência visual.
- [x] **GAP-CV-02 (P0) — impressão.** ✅ **2.225.0** — `platform.print.PrintHandler` (`PrintPaper.THERMAL_58/80`,
      `MediaSize` customizado / `choosePaper`+`cutLengthFor`) + `FileSaver` (SAF / exportar para Arquivos).
      **Pendente no Mac:** abrir o diálogo num simulador com o *Printer Simulator* (bobina e corte).
- [x] **GAP-CV-03 (P1) — `DigitBoxField`.** ✅ **2.225.0** — `DigitBoxField` + `DigitBoxDisplay` + `DigitBoxTexts`.
- [x] **GAP-CV-05 (P1) — `ContactScreen` pré-preenchida.** ✅ **2.226.0** — `initialSubject`, `initialMessage`,
      `subjects: List<String>?` (seletor `AppDropdownField`; assunto inicial fora da lista entra no topo). O assunto vai
      no campo `subject` do `POST /contact/v1` (já existia no contrato do apps-api, `MAX_SUBJECT = 300`).
- [ ] **GAP-CV-04 (P2) — opção de escolha exclusiva com miniatura** (`ChoiceChipGroup`/`FilterChipRow` mudam a forma).

### Registrado nesta rodada (29/set/2026) — a suíte iOS da lib NÃO COMPILA em 13 módulos
- [x] **FECHADO na 2.226.1 — todos os módulos compilam a suíte iOS (`IosArm64` e `IosSimulatorArm64`).** **`compileTestKotlinIosArm64` falhava em 13 módulos** (medido com `./gradlew compileTestKotlinIosArm64
      -Pkmplib.forceAppleTargets=true --continue`): `ads, auth, brdata, camera, core, firebase, mask,
      monetization, qr, sync, ui, kmplib-testing` — 196 erros. **181 são nome de teste entre crases com caractere que
      o Kotlin/Native proíbe** (`,` `(` `)` `.` `:` …) — o JVM aceita, então a suíte Android nunca acusou; o resto:
      `@OptIn(ExperimentalNativeApi)` faltando (`BadgeTest`, `NavigationTest`), `Runnable` inexistente no Native e um
      dublê incompleto (`RestHandleCorrelationTest.DispatcherEspiao`). Consequência: **no Mac, `iosSimulatorArm64Test`
      desses módulos não roda** — a lógica comum só é provada no JVM. Na 2.225.0 foram corrigidos `pdf` e `platform`; na 2.226.0, `central`
      (regra: tirar do nome o caractere proibido — vírgula vira espaço, parênteses somem). Fazer o resto numa rodada própria e
      pôr `compileTestKotlinIosArm64` no gate da lib.

### Registrado nesta rodada (29/set/2026) — aviso do R8 no release Android
- [ ] **R8: "An error occurred when parsing kotlin metadata"** — aviso no `minifyReleaseEnabled` dos apps. Causa
      provável: o R8 embutido no AGP (`agp = "8.11.2"` em `gradle/libs.versions.toml`) é mais antigo que o metadata
      do Kotlin 2.3 e não o lê (aviso, não erro — mas regra de keep que dependa de metadata pode ser ignorada).
      **Na próxima rodada de dependências:** conferir a versão AGP/R8 compatível com Kotlin 2.3 (tabela de
      compatibilidade do R8) e subir o AGP — ou fixar o R8 mais novo — na lib e na `casca-mobile`. Sem mudar
      dependência agora.

### Registrado nesta rodada (29/set/2026) — ViewModel do paywall promovido (2.224.0)
- [x] **Lógica do paywall copiada em ~15 apps** — **fechado em 2.224.0**: `PaywallViewModel` + `PaywallHost`
      (`kmplib-monetization`), fonte da oferta configurável (`Store` | `CentralWithStoreFallback`). Migrados:
      `casca-mobile` e LocAki. **Migração pendente (quando cada um for tocado, sem campanha):** Super 8, Larguei,
      Torneio de Pênalti, Mundo Bandeiras, Minhas Vacinas, Minha Agenda, Minha Despensa, Esquecido, CallRecorder,
      ChamadaFacil, Números da Sorte, Acervo, Meu Fisio. Também copiam o padrão (achados na varredura): ExtinRota,
      QueiMap, MinhaEstadia.

### Registrado nesta rodada (29/set/2026) — origem: design **ExtinRota Onda 2 / 3.1**
> Origem: `8-Sistemas-Portal-App/ExtinRota/docs/design/wireframes-onda2.md` §D2. Par web em `Lib/weblib/docs/backlog.md`.

- [x] **GAP-ER-10 (P1) — folha de etiquetas com QR** — **fechado, NÃO é gap de lib (29/set/2026).** Resolvido no **backend do ExtinRota**: o PDF de etiquetas é gerado no servidor, e o app só baixa/compartilha o arquivo — sem `LabelSheetPdf` em Android + iOS. Reabrir só se um SEGUNDO produto precisar gerar etiqueta no aparelho (offline).
- [x] **GAP-ER-11 (P2) — `DocumentPdf` para orçamento** — **fechado, NÃO é gap de lib (29/set/2026).** Resolvido no **backend do ExtinRota**: o PDF do orçamento é gerado no servidor, e o app só baixa/compartilha. Nada a estender no `DocumentPdf` por ora.
- [x] **GAP-ER-12 (P1) — binário por `POST` com corpo JSON** — **fechado em 2.222.0 (29/set/2026)**: `DomainApiClient.postJsonForBytes(path, body)`. O ExtinRota passou a pedir a folha de etiquetas por `POST /v1/etiquetas/pdf` (lista de ids no corpo; na query, ~110 UUIDs estouravam a linha inicial do servidor), e o cliente de domínio só baixava binário por `GET`.

### Registrado nesta rodada (28/set/2026) — origem: design do **ExtinRota** (carteira de extintores, mapa + rota)
> Origem: `8-Sistemas-Portal-App/ExtinRota/docs/design/wireframes.md` §D "Gaps de lib" (ux-designer). Par web em `Lib/weblib/docs/backlog.md`.

- [x] **GAP-ER-01 (P0) — `map` sem pino colorido por status, cluster e polilinha; iOS placeholder.** **ATENDIDO na
      2.220.0** → `NativeMap` (+ `MapItem`/`MapMarkerStyle`/`MapPolyline`/`MapController.fitTo`), agrupamento pelo
      `ClusterManager` oficial no Android e `clusteringIdentifier` do MapKit no iOS; grupo na cor do membro mais grave.
      **Decisão:** iOS em **MapKit** (SDK oficial da Apple, sem chave nem SPM) em vez de Google Maps SDK via ponte
      Swift — mesma API comum, zero configuração no app. O `MapView` antigo também passou a usar MapKit sem ponte.
- [ ] **GAP-ER-03 (P1) — sem leitor CSV/XLSX no app** (par do `/import` da weblib): `parseCsv` (`;`, Windows-1252, BOM),
      `readXlsx`, mapeamento de colunas e relatório de erros.
- [ ] **GAP-ER-04 (P1) — rota multi-parada:** `RouteProvider` só faz origem→destino. Faltam `optimize(origin, stops)`,
      ~~lista reordenável por arrasto~~ (**entregue na 2.221.0: `ReorderableList`**) e helpers `openInMaps`/`openInWaze` (deep link).
- [x] **ExtinRota — exclusão de conta com corpo:** `AccountDeletionService` mandava `DELETE /v1/me/data` sem corpo e o
      backend do ExtinRota exige `{"confirmacao":"EXCLUIR"}`. **2.221.0:** `deleteAccountAndData(confirmation)`. Não é contrato da
      backlib (ela não implementa a rota); nenhum outro backend do monorepo exige o corpo hoje (varredura 29/set/2026).
- [x] **GAP-ER-06 (P2) — verificar** se `signature` tem composable de traço e se `OsPdf` aceita marca d'água + logo do vendedor.
      **Conferido na 2.220.0, já existia:** `SignaturePad(state)` + `toPngBytes()`; `OsPdfCompany.logoBytes` +
      `OsPdfData.watermark/watermarkText` (Android e iOS). Assinatura no PDF: `ReciboPdf`/`InspectionPdf` (o `OsPdf` não tem).
- [x] **GAP-ER-07 (P1) — semáforo de 5 níveis:** **ATENDIDO na 2.220.0** → `StatusLevel`/`StatusScale` (o app declara
      os degraus), `rememberStatusRamp(5)` do tema, `StatusChip(label, color|tone|level, icon)` com contraste AA
      garantido e `StatusBadge(text, color)`.
- [x] **GAP-ER-08 (P2) — sem barra proporcional/mini-gráfico e sem stepper/campo percentual** (painel do dono no app).
      **ATENDIDO na 2.220.0** → `ProportionalBar` + `AppStepper`. Mini-gráfico já existia (`BarChart`/`StackedBarChart`/
      `ScoreBarRow`); campo percentual = `NumberField(maxValue = 100.0)`.

### Registrado nesta rodada (27/set/2026) — origem: design do **Minha Estadia** (guia digital de temporada)
> Origem: `8-Sistemas-Portal-App/MinhaEstadia/docs/design/wireframes.md` §"Gaps de lib" (ux-designer).
> App full-stack (anfitrião + hóspede no mesmo app); par web em `Lib/weblib/docs/backlog.md`.

- [ ] **GAP-ME-01 (P1) — sem card de navegação "ícone + título + subtítulo + trailing".** Padrão
      central do produto (editor de seções do guia, lista de seções do hóspede) hoje montado à mão com
      `Card`+`Row`+`Icon`+texto. Proposta: `IconNavCard`/`SectionListItem` — ícone em círculo colorido,
      título, subtítulo, trailing (`chevron`/`Switch`/`StatusBadge`), `onClick`. Mesmo formato reaparece
      em telas de configurações e menus de outros produtos — candidato forte a virar item de lib
      (≥2 consumidores prováveis).
- [ ] **GAP-ME-02 (P2) — sem kit de chat/assistente** (bolha enviada/recebida, "digitando…", composer
      com envio, slot de CTA para escalar a um humano). 1º consumidor: assistente de IA do guia do
      hóspede (responde com base no conteúdo, escala pro WhatsApp quando não sabe). Cresce em
      relevância com a IA por fluxo já virando padrão da fábrica (memória `ia-por-fluxo-no-nexus`).
      Proposta: `ChatThread`/`MessageBubble`/`ChatComposer` em `ui` (ou módulo `ui/chat` próprio).
- [ ] **GAP-ME-03 (P2, módulo `pdf`) — sem gerador de "placa/pôster com QR" para impressão física**
      (múltiplos tamanhos em mm + 2+ estilos claro/escuro). Os geradores hoje cobrem documento/recibo/
      relatório/carteira de vacinação, não pôster físico. Proposta: `QrPosterPdf`. Reusável por
      qualquer produto que precise de placa física com QR (mesa de restaurante, guarda-volumes).

### 2.219.0 (27/set/2026) — app GLOBAL (origem: QueiMap, 4 idiomas + conselho por país)
- [x] **ATENDIDO na 2.219.0** → telas/componentes da lib com recursos próprios em pt-BR/en/es/pt-PT
      (Login, Cadastro, primeiro acesso, Feedback, Desenvolvido por, Contato, Paywall, PDF, ErrorState,
      AppDatePicker, SearchTopBar, AppPickerField, ConnectivityGate, MaintenanceGate, AppLockGate,
      diálogos, PhotoStrip, contentDescriptions) + mensagens do own-auth, do `DomainApiClient`
      (`textsProvider`) e de compra; `register(…, locale)`; `core.locale` (`appLanguageTag`,
      `RegionalFormat`, `Countries`, `DeviceLocaleHeaders`/`sendLocaleHeaders`); telefone
      internacional (`InternationalPhone`, `PhoneInputFormat`) — e o feedback deixou de recusar
      WhatsApp de fora do Brasil.
- [ ] **ABERTO (2.219.0, de passagem) — ainda com texto pt-BR fixo:** `AppReviewDialog` (13 strings),
      `AppWeeklyScheduleEditor`/`AppTimeGridScheduler` (contentDescriptions), `ModulePermissionMatrix`,
      `OnboardingPager`, `StepTimeline`, `LikertScale`, `ChecklistItem`, `MultiSelectList`,
      `LineChart`, `HtmlDocument`, `AuthLinks`/`AuthFields` (legado), `ShareCard*`. Mesmo tratamento
      (recurso `kmplib_*` + `remember…Texts()` como default) quando um app global usar um deles.
- [ ] **ABERTO (2.219.0) — validação fina de telefone por país** (móvel × fixo, prefixos válidos):
      exigiria o libphonenumber inteiro (~500 KB de metadado, sem versão oficial KMP). Hoje a lib valida
      E.164 + comprimento por país (dados do libphonenumber) + a regra completa do Brasil; a validação
      fina fica no servidor (libphonenumber no JVM). Reabrir só se um app precisar recusar, no cliente,
      número de estrutura válida.

### Registrado nesta rodada (26/set/2026) — origem: design do **QueiMap** (avaliação de queimaduras)
> Origem: `8-Sistemas-Portal-App/QueiMap/docs/design/wireframes.md` §"Gaps de lib" (ux-designer).

- [x] **ATENDIDO na 2.218.0** (security-review de 2.216/2.217) → limpeza local com **conta
      nomeada** (`purgeAccount(accountId)`, `purgeOnSignOut(accountId, …)`, `activeAccountId()`;
      em branco/fora do escopo = recusa contada como falha); `withSyncPaused {}` segura motor + filas
      do `DELETE` ao fim da limpeza; `SyncStore.deleteAccountData` default recusa; `BlobStore` com
      adoção pendente honesta; originais de câmera varridos no init e na limpeza; 5xx do own-auth sem
      mensagem do servidor; troca de senha com resposta perdida; cache de memória de foto privada
      por conta + `clearPrivatePhotoMemoryCache()`.
- [x] **ATENDIDO na 2.217.0** (QueiMap, security-review) → `BlobStore` fora do backup por default
      (Android `noBackupFilesDir` com migração; iOS `NSURLIsExcludedFromBackupKey`);
      `AccountLocalDataPurger`/`SyncAccountDataPurger` ligado ao `AccountDeletionService` (espelho,
      outbox, fila de upload, binários, cópias de share) + logout `Keep`/`Discard` com
      `pendingChanges()`; original da câmera apagado no Android; `data_extraction_rules.xml` na casca.
- [ ] **ABERTO (2.217.0, de passagem)** → `VideoPicker.android` grava em `cacheDir/videos` e o
      `PickedVideo` é referência (o app lê depois por `readChunks`), então a lib não sabe quando
      apagar. Falta um `PickedVideo.release()`/dono explícito do temporário — mesmo risco de EXIF/GPS
      e de sobra no disco que a foto tinha. Também: `DefaultSyncEngine` (legado) não tem o
      `runExclusive` do `RestCrudSyncEngine`.
- [x] **ATENDIDO na 2.216.0** (QueiMap, integração) → multipart com `formFields` (`DomainApiClient` +
      `RestUploadOutbox`, persistido na outbox); `DomainResult.Error.serverMessage/details` +
      `fieldError`/`userMessage` (erro de campo da backlib no campo); own-auth
      `changeOwnPassword`/`completeFirstAccess` (+ `IAuthRepository.changePassword` real);
      `PhotoSource` (foto privada por stream autenticado) no `PhotoStrip`; saída JPEG do seletor
      documentada (já recodificava — HEIC nunca sai).
- [x] **ATENDIDO na 2.215.0** → `AppTimeField` + `AppTimePickerDialog` (+ `maxTimeNotAfterNow`,
      `timeLimitViolation`) — hora 24h no `TimePickerDialog` oficial do M3, limite min/max inclusivo.
      Data+hora = `AppDatePicker` + `AppTimeField` lado a lado (sem `AppDateTimePicker` combinado:
      o M3 não tem, e dois campos com erro próprio cada um é o padrão do Material).
      GAP-QUEIMAP-03 (web) é da weblib/`lib-web`.
- [x] **GAP-QUEIMAP-02 (P1) — sem componente visual de HORA-DO-DIA (só `AppDatePicker`, que é data).**
      `ui/calendar` só expõe helpers puros (`CalendarTime.formatTimeOfDay`/`parseTimeOfDay`/
      `maskTime`), sem tela/campo. QueiMap precisa de "hora da queimadura" e "data/hora da avaliação"
      (AP9/AP10). Genérico o bastante para outros projetos (qualquer registro de evento/ocorrência
      com hora). Proposta: `AppTimePicker`/`AppDateTimePicker` reaproveitando `CalendarTime` para
      máscara/parse, com `errorMessage` no padrão dos demais campos (`AppDatePicker`,
      `AppMultiSelect`). Interino no QueiMap: `AppTextField` mascarado com `CalendarTime.maskTime` +
      `parseTimeOfDay`.
- [ ] **GAP-QUEIMAP-04 (P3, baixa, não bloqueia nada hoje) — comparador de imagem antes/depois.**
      Evolução seriada (Onda 3 do QueiMap, RF-15) precisa comparar duas avaliações do mesmo paciente
      (fotos por região e/ou diagrama 3D) num intervalo de 48–72h. Telas desenhadas em
      27/set/2026 (`docs/design/wireframes.md` AP20–AP22) resolvem SEM o componente: mobile alterna
      A/B (`ChoiceChipGroup`, uma foto por vez), sem slider. Continua marcador de atenção, não tarefa
      ativa — só 1 consumidor no portfólio hoje (potencial reuso: fisioterapia, estética, evolução de
      lesão em geral); reavaliar promoção só com 2º consumidor ou discovery de UX validando o slider.
- [ ] Não registrado como gap: o visualizador/pintor 3D anatômico (Filament) do QueiMap **fica no
      projeto** (`burn-core`) — é lógica de domínio de nicho clínico, sem 2º consumidor no
      portfólio hoje. Reavaliar promoção só se surgir um 2º produto de saúde com a mesma necessidade
      (regra `lib-evolution`, ≥2 consumidores).

### ATENDIDO na 2.214.0 (24/set/2026) — placeholder com dado real, paywall sem acento, Keychain
> Origem: montagem do Palpite Certo.

- [x] **`FormPlaceholders`** — defaults de login/cadastro/contato/feedback/endereço viraram
      instrução ou formato (saíram "João Silva", "seu@email.com", "(11) 98765-4321", "123", "••••••••").
- [x] **`PaywallTexts` acentuado** + `defaultDurationLabel(1)` = "1 mês".
- [x] **iOS `SecureTokenStorage`** em `AfterFirstUnlockThisDeviceOnly`, com migração in-place via
      `SecItemUpdate` (sem deslogar). Validação em device fica para o Mac.

### ATENDIDO na 2.212.0 (23/set/2026) — `kmplib-video` arrastava foreground service para quem só toca vídeo
> Origem: Mirassol Conectado, upload na Play barrado no formulário "Permissões de serviço em
> primeiro plano" (`CidadeConectada/docs/a-fazer/05-refatorar-kmplib-video.md`).

- [x] **`kmplib-video-download`** — artefato novo, opt-in, com `video.download`, o
      `KmplibDownloadService`, o JobService do agendador e as permissões `FOREGROUND_SERVICE`/
      `FOREGROUND_SERVICE_DATA_SYNC`/`RECEIVE_BOOT_COMPLETED`. O umbrella **não** o inclui.
- [x] **`Media3Cache`** no `kmplib-video` — o recorte foi dentro do antigo `Media3Downloads`, porque
      o player lê a cópia baixada e o feed reaproveita o banco. Dependência de mão única.
- [ ] Consumidores a migrar (cada um quando for tocado): **RaqueteAlta** (usa `video.download` →
      precisa declarar `kmplib-video-download` ao bumpar). Cidade Conectada migrado na mesma rodada.

### ATENDIDO na 2.199.0 (12/set/2026) — a escada do feed mirava o vídeo errado; delegate por requisição

- [x] **O pré-carregamento do feed respondia por um vídeo em nome de outro (2.197.0/2.198.0).**
      `MediaSourceHolder.rankingData` é **`public final`** (conferido com `javap` no
      `media3-exoplayer-1.11.1`), e estávamos passando o índice **da janela composta**, que muda a
      cada rolagem: o item somado na posição 3 perguntava por 3 para sempre, e a posição 3 já era de
      outro vídeo. O próximo vídeo podia abrir sem nada pré-carregado enquanto um já passado
      consumia os 3 s — **gasto de plano de dados no vizinho errado**, sem sintoma em tela. O mapa
      `posição → URL` também nunca era podado (crescia com a rolagem). Corrigido com
      `FeedPreloadPositions` (posição **estável** por URL, `commonMain`, 12 testes): a distância
      virou subtração e o mapa auxiliar deixou de existir. **Registrado para quem for mexer:** as
      duas saídas óbvias estão erradas — re-`add` a cada `update` substitui o holder **sem liberar**
      (vaza e descarta a fonte preparada), e chave estável que não seja posição embaralha a ordem,
      porque o `SimpleRankingDataComparator` lê o campo como `abs(rank − currentPlayingIndex)`.
- [x] **Delegate do iOS agora é POR REQUISIÇÃO, não por objeto/módulo.** A 2.198.0 prendeu os
      delegates de `CLLocationManager` a um campo do provider e a um `var` de módulo, limpos
      incondicionalmente: com duas chamadas ao mesmo tempo, a primeira a terminar anulava a
      referência da outra e o defeito voltava. Hoje a referência vive no quadro da corrotina
      (`finally`) ou na closure do `awaitClose` — sem estado compartilhado e sem contador.
- [ ] **Aberto — validação em aparelho.** O ganho do pré-carregamento (troca de post instantânea,
      consumo em rede móvel) e as duas correções de delegate **só se veem rodando**. Mac/aparelho do
      fundador.
- [ ] **Aberto — `VideoPicker.ios.kt` ainda usa referência de MÓDULO para o delegate.** Mesmo defeito
      que esta versão corrigiu em `LocationProvider.ios` e `PermissionManager.ios`: um
      `private var delegateEmUso` global, escrito em **dois** pontos (câmera e galeria). Dois
      seletores apresentados ao mesmo tempo — ou um recompose que reapresenta — fazem o segundo
      anular a referência do primeiro, e o ARC pode soltar o delegate de quem ainda está escolhendo:
      a foto/vídeo **não volta para a tela**, sem erro nenhum. Não foi corrigido junto porque ali não
      há quadro de corrotina nem `awaitClose` onde ancorar: a referência precisa viver enquanto o
      `UIImagePickerController` estiver apresentado, então o certo é o delegate soltar a si mesmo no
      próprio callback de conclusão/cancelamento. Fazer isso na mesma rodada da correção do feed
      misturaria dois assuntos num release que não dá para validar visualmente aqui.
- [ ] **Aberto — `./gradlew test --rerun-tasks --no-build-cache` (agregado) estoura a memória.**
      Recompilar os 22 módulos de uma vez com `--rerun-tasks` derruba o daemon do Kotlin com
      `OutOfMemoryError: GC overhead limit exceeded`, e o efeito colateral **engana**: o compilador
      passa a emitir erro de leitura de `.class` (`Could not read file: …material-icons-extended…`) e
      erros de referência não resolvida em módulos que estão perfeitamente sãos. Rodar módulo a
      módulo (`:kmplib-ui:test :kmplib-video:test`) passa. Conserto de verdade: subir
      `org.gradle.jvmargs`/`kotlin.daemon.jvmargs` no `gradle.properties` da lib, ou não usar
      `--rerun-tasks` no agregado. **Antes de acreditar num "unresolved reference" vindo do agregado,
      reproduza no módulo isolado.**
- [ ] **Aberto — `:kmplib-qr` não compila os testes para Kotlin/Native.** Descoberto de passagem:
      `./gradlew :kmplib-qr:compileTestKotlinIosArm64 -Pkmplib.forceAppleTargets=true` falha com
      `Name contains illegal characters: ","` em 6 arquivos de `qr/src/commonTest` — nomes de teste
      em crase com vírgula/parênteses são identificadores ilegais no K/N. **Não afeta a suíte que
      roda hoje** (`./gradlew test` = alvos Android, verde) nem o código de produção, mas significa
      que o `qr` não teria suíte num release feito do Mac. Conserto: renomear os métodos para
      camelCase, como o resto da lib já faz. Não foi feito aqui para não misturar com a correção do
      feed.

### ATENDIDO na 2.198.0 (11/set/2026) — medida da foto, varredura de delegates do iOS, capa de vídeo

- [x] **A foto voltava SEM MEDIDA — bug ao vivo no Cidade Conectada.** `rememberImagePickerLauncher`
      devolvia só `ByteArray`, então o app publicava sem `mediaWidth`/`mediaHeight` e o feed caía no
      4:5 com corte central: **a mesma foto saía inteira pelo site e cortada pelo app**. Agora devolve
      `PickedImage(bytes, widthPx, heightPx, mimeType)`, com a medida **da imagem reduzida** (1024 px
      no maior lado) e a **orientação já aplicada e gravada nos bytes** — a medida devolvida é a mesma
      que o backend lê do arquivo. Veio junto `ImagePickerSource.GALLERY_ONLY` (que é também o que
      mantém as chamadas antigas sem ambiguidade) e a conta da redução virou pura e testada
      (`scaledImageSize`). Aditivo: as sobrecargas de `ByteArray` seguem funcionando, `@Deprecated`.
- [x] **Varredura de delegate `weak` no `iosMain` inteiro — o defeito da 2.197.0 estava em mais 4.**
      `ImagePicker.ios.kt` (o item aberto abaixo), `LocationProvider.ios.kt` (manager e delegate eram
      locais que não sobrevivem ao `await` — a localização voltava `null` no fim do timeout),
      `PermissionManager.ios.kt` LOCATION (o `awaitClose` retinha o *manager*, nunca o delegate: a
      permissão era concedida e o fluxo nunca emitia) e
      `installNotificationActionDelegate()` (instância sem dono: tocar na notificação parava de abrir
      a tela). Todos com KDoc dizendo por que a referência não pode voltar a ser local. Auditados e
      corretos: `AppleAuthProvider`, `SocialBrowserLogin`, `FilePicker`, `HtmlDocumentView`,
      `AudioPlayer`, `TtsController`, `CameraView`, `BarcodeCameraPreview`, `MediaDownloadManager`.
- [x] **`PickedVideo.captureFrame(atMillis = 500)` — a capa sai do próprio vídeo.** Sem ela, todo app
      com post de vídeo repetia o plano B de pedir uma foto de capa à mão.
      `MediaMetadataRetriever` / `AVAssetImageGenerator` com a rotação aplicada; devolve `null` em vez
      de lançar (capa é acessório, não pode derrubar a publicação).
- [ ] **Aberto — validação em aparelho das quatro correções de delegate.** Compiladas em
      `iosArm64` aqui, mas o defeito que elas consertam **só se vê rodando** (escolher a foto e ela
      voltar; a localização responder; a permissão destravar a tela; a notificação abrir ao toque).
      É do Mac/aparelho do fundador. Idem a conferência visual da proporção publicada pelo app contra
      a publicada pelo site.

### ATENDIDO na 2.197.0 (11/set/2026) — cache + pré-carregamento do feed, e seletor de vídeo por REFERÊNCIA

- [x] **GAP-CC-M-06 — cache de disco e pré-carregamento do vídeo de feed (Android).** `FeedVideoCache`
      (`SimpleCache` singleton no `cacheDir`, `LeastRecentlyUsedCacheEvictor`, teto em
      `FeedVideoConfig.diskCacheBytes` = 128 MB, chave = URL **sem a query**) e `Media3FeedPreloader`
      (`DefaultPreloadManager`, Media3 **1.11.1**): escada 3 s no próximo · 1 s no 2º/3º · 5 s **em
      disco** até o 5º, **só para frente**, cancelada inteira quando o vídeo da vez passa fome
      (< 5 s de buffer ou `Buffering`). `bufferForPlaybackMs` 1000 → **500**. `ExoPlayer.setPriority`
      separa quem toca de quem adianta (é o que decide quem perde o decodificador). Rede medida e
      Data Saver cortam **o pré-carregamento**, nunca a reprodução.
- [x] **iOS: `AVPlayerLooper` saiu.** Ele **ignora** `preferredForwardBufferDuration` e
      `preferredMaximumResolution` (gerencia réplicas do item por dentro) e tem bug de seek em HLS —
      ou seja, ia anular a configuração de buffer exatamente quando o feed migrasse para HLS
      (Bunny Stream). Laço agora é `AVPlayerItemDidPlayToEndTime` + `seek(.zero)` com
      `actionAtItemEnd = .none`.
- [x] **iOS: `AVPlayerLayer` anexada ANTES de o item virar `currentItem`** (WWDC16-503). A camada
      passou a nascer dentro do engine; a superfície só a **adota**. Antes, o `load()` do `SideEffect`
      rodava antes de a superfície compor, e a AVFoundation montava o pipeline **só de áudio** para
      depois reconfigurar — em todo item do feed.
- [x] **GAP-LIB-M-04 — o `VideoPicker` carregava o vídeo INTEIRO num `ByteArray`.** Com o teto de
      100 MB de upload, isso é `OutOfMemoryError` em aparelho de entrada (e `OutOfMemoryError` não é
      `Exception`: o `try/catch` da tela não pega). Agora devolve `PickedVideo` (referência + nome +
      mime + tamanho + **duração** + medida já com a rotação aplicada) e transmite por `readChunks`.
      Ganhou `VideoPickerSource.GALLERY_ONLY` (publicar vídeo não é gravar vídeo — decisão do
      fundador, 11/set/2026) e `VideoPickerError` (antes, câmera negada era `printStackTrace()`).
- [x] **De passagem — o `VideoPicker` do iOS perdia o delegate.** `PHPickerViewController.delegate` é
      **weak**: o delegate criado dentro do bloco de lançamento era liberado, e escolher um vídeo não
      produzia efeito nenhum, sem erro. Agora há referência forte de módulo.
- [ ] **Aberto (mesmo defeito, outro arquivo) — `ImagePicker.ios.kt` também segura os delegates só
      pelo closure.** `cameraDelegate`/`galleryDelegate` nascem dentro do bloco e o `delegate` do
      UIKit é weak: a foto pode não voltar, sem erro. Não foi tocado nesta rodada (fora do escopo
      pedido); a correção é a mesma do `VideoPicker` — uma referência forte de módulo.
- [ ] **Aberto — validação em aparelho do cache/pré-carregamento.** Compilado nos dois alvos e com a
      lógica coberta por teste; o que só aparece rodando (o vídeo em laço **não** rebaixando na 2ª
      volta, a troca de post instantânea, o consumo de dados em rede móvel) é do fundador. Junta-se ao
      `GAP-CC-M-07`.

### ATENDIDO na 2.196.0 (11/set/2026) — vídeo de FEED (Mirassol Conectado, `docs/feed-moderno-spec.md`)

- [x] **GAP-CC-M-05 — não havia vídeo de feed.** O `VideoPlayer` é de aula (controles, velocidade,
      legenda). Entrou `FeedVideoHost` + `FeedVideo` + `FeedVideoController` (`kmplib-video`, pacote
      `video.feed`): toca mudo a ~60% visível, pausa ao sair, um por vez, laço, som global, capa até o
      1º quadro, pool de players (default 2). Serve a todo app com feed (Cidade Conectada, e os que
      vierem com posts de vídeo).
- [x] **GAP-CC-M-06 (P2) — cache de disco para o vídeo de feed no Android.** ATENDIDO na 2.197.0 (ver
      a seção acima). A dúvida registrada aqui — "misturar com o cache do `video.download` exige
      decidir teto e expurgo" — resolveu-se **não misturando**: são dois caches com políticas opostas
      (feed = `cacheDir` + LRU + escrita ligada; download = `filesDir` + `NoOpCacheEvictor` + leitura
      apenas), dividindo só o `DatabaseProvider`.
- [ ] **GAP-CC-M-07 (P1) — validação em aparelho do vídeo de feed.** Compilado nos dois alvos
      (`compileDebugKotlinAndroid`, `compileKotlinIosArm64`), lógica coberta por teste; a parte que só
      aparece na tela — capa→1º quadro sem piscar, corte do `TextureView` na rolagem, `UIKitView`
      dentro da `LazyColumn`, foco de áudio e sessão `.ambient`/`.playback` com música de outro app —
      é do fundador, no primeiro build do Mirassol com a 2.196.0.

### ATENDIDO na 2.195.0 (11/set/2026) — "Compartilhar app" com UTM (plano `docs/31`, Onda 0 item 5)

- [x] **GAP-LIB-M-03 — nenhum link que saía de dentro de um app levava origem.** `AppShareLink` +
      `appendShareUtm` (platform), `ShareHandler.shareLink`, `ShareAppMenuItem`/`rememberShareApp`
      (ui/share). Casca cablada no menu.
- [x] **De passagem — o `ShareHandler` do iOS não ancorava a folha no iPad** (UIKit lança exceção sem
      `sourceView`) e apresentava no `rootViewController` (morria com sheet aberta por cima).
      Corrigido para todo share.
- [ ] **Aberto (weblib/casca-site, lib-web)** — o site ainda não LÊ a UTM: nada na weblib guarda o
      `utm_*` da visita nem o repassa ao `POST /contact/v1` (o `central.contact` tem a coluna
      `source`, conferido em 11/set/2026). A metade "o lead chega com a origem" da invariante 6
      depende disso.
- [ ] **Aberto** — os ~40 apps universais (iPhone+iPad) que já compartilham algo só recebem o
      conserto do iPad ao bumpar; entram quando forem tocados (baseline).

### ATENDIDO na 2.326.0 (23/out/2026) — sinal de presença diário (`AppPresence`)

- [x] **Nexus T8d — usuários ativos por cidade.** `AppPresence` no `kmplib-central`: 1 POST por dia local por
  instalação em `/public/presence` (apps-api), no primeiro plano, sem identificador nem localização; ligado por
  default no `CentralServicesConfig` (`enablePresence`), "pagante" por `presencePayingProvider`
  (`MonetizationManager.awaitPayingOrNull()`). Casca-mobile liga com o pagante cablado.
- [ ] **Aberto** — apps recebem no bump de baseline (quem já chama `CentralServices.initialize` passa a enviar;
  o "pagante" só vai preenchido onde o app passar o provedor). Validação em aparelho (Android/iOS) é do Mac.

### ATENDIDO na 2.325.0 (23/out/2026) — friend modules saíram do `:kmplib-testing`

- [x] **GAP-LIB-M-03 — `compileIosMainKotlinMetadata` sem amizade quebrava o publish com alvos Apple.** A causa de
  fundo do GAP-LIB-M-02 (abaixo) era usar `-Xfriend-paths`/`-friend-modules` (flags não estáveis, uma por tipo de
  tarefa). Correção definitiva: a costura virou API marcada do dono — `PurchaseManager.installStoreDouble`/
  `clearStoreDouble` com `@KmpLibStoreDoubleApi` (`@RequiresOptIn` ERROR) — e o bloco de amizade saiu do build.
- [ ] **(P3) Consolidar `PurchaseTestHooks` em `commonMain`.** As cópias de `androidMain` e `iosMain` são idênticas e
  não precisam mais de amizade por plataforma. Mover para `commonMain` exige apagar as duas cópias (passo do
  fundador: `git -C /srv/CodeCacto/Lib/kmplib rm library-testing/src/iosMain/kotlin/br/com/codecacto/kmplib/testing/PurchaseTestHooks.kt`
  + `git mv` da de `androidMain` para `commonMain`). Mesmo FQN — nenhum consumidor muda.

### ATENDIDO na 2.193.0 (10/set/2026) — `:kmplib-testing` não compilava para iOS em árvore limpa

- [x] **GAP-LIB-M-02 — `-friend-modules` do Kotlin/Native não achava o klib amigo.**
  Com o alvo iOS passando a compilar no servidor (ver `CLAUDE.md` §"O `iosMain` COMPILA no servidor
  Linux"), `:kmplib-testing:compileKotlinIosArm64` reprova com
  `Cannot access 'fun initializeWith(...)': it is internal in PurchaseManager` — o
  `PurchaseTestHooks` do `iosMain` alcança o `internal` da `:kmplib-monetization` por amizade de
  módulo, e o caminho do klib amigo não resolve em cross-compilation. **É artefato só de teste**,
  não entra em app nenhum, e os 22 módulos de produção compilam. Enquanto não for arrumado, a
  varredura rodava com `-x :kmplib-testing:compileKotlinIosArm64`.
  **Causa real e correção:** o caminho do KLIB era PROCURADO com `listFiles()`, e a cache de
  configuração avalia esse provider ao gravar a entrada — antes de qualquer tarefa rodar. Em árvore
  limpa a pasta não existe ainda, a amizade não é passada, e o erro sobra como "visibilidade".
  Na 2ª execução o KLIB já está lá e tudo passa: o defeito só aparecia em CI/clone novo/`clean`.
  Agora o caminho é **calculado** (`…/klib/kmplib-monetization`). Provado com `clean` +
  `--no-build-cache`: 23 alvos `iosArm64`, zero `SKIPPED`.

### Achado de passagem (08/set/2026) — o gate de cobertura da lib mede um módulo VAZIO

- [x] *(06/nov/2026: `kover.merge` na raiz, `koverVerifyUnit` soma os módulos; 46% de linhas, CI verde em 358989f.)* **GAP-LIB-M-01 (P1) — `:kmplib:koverVerify` reprova com 0,0% e ninguém vê.** O Kover está
      aplicado **só no módulo umbrella** (`library/build.gradle.kts`), e desde a modularização da
      2.163.0 esse módulo tem **dois arquivos** (`KmpLib.kt` e `KmpLibInit.kt`) — todo o código da
      lib mora nos 21 módulos vizinhos. O resultado é que `./gradlew :kmplib:koverVerify` falha com
      *"lines covered percentage is 0.000000, but expected minimum is 40"* **independentemente da
      suíte**, que hoje tem 2.497 testes verdes. Não é regressão desta rodada (nada aqui tocou
      `library/`), e a tarefa é não-bloqueante em CI por comentário no próprio arquivo — o que
      significa que o **gate de cobertura da fundação está desligado na prática desde a 2.163.0**.
      A correção é aplicar o plugin em cada módulo e agregar (`kover(project(":kmplib-core"))` …)
      no umbrella, que é o desenho que o Kover documenta para projeto multi-módulo. Sem isso, o
      número que a constituição chama de "threshold de ~40%" não mede nada.

### Registrado nesta rodada (08/set/2026) — origem: design do **Raquete Alta**
> Origem: `8-Sistemas-Portal-App/RaqueteAlta/docs/design/wireframes.md` §7 (ux-designer). Plataforma
> de cursos em vídeo (curso avulso vitalício, app + portal + site + admin). **Nenhum destes é "quase
> isso"** — a lib não tem nada de vídeo, e o que existe de PDF é geração, não leitura. Os quatro
> primeiros já estão previstos como tarefa nominal na **Onda 3** do roadmap do projeto.

- [x] **GAP-RA-M-01 (P0) — `VideoPlayer` HLS. ATENDIDO na 2.190.0 (módulo `kmplib-video`).** Media3/ExoPlayer no Android, `AVPlayer` no iOS
      (**WebView é proibida** — padrão-ouro). Precisa de: URL assinada com **renovação transparente**
      (o token expira no meio da aula e o player não pode mostrar erro), overlay de marca d'água
      **composable** por cima do vídeo (nunca queimada no arquivo), velocidade, faixa de legenda,
      `onProgress` (para conclusão automática por %), retomada em ponto salvo, PiP. Hoje o módulo
      `media` só tem `AudioPlayer` (arquivo local) e `SoundEffectPlayer`.
- [x] **GAP-RA-M-02 (P0) — `PdfViewer` (LER pdf). ATENDIDO na 2.190.0 (`pdf.viewer`).** Páginas roláveis com pinça, `PdfRenderer` no
      Android e `PDFKit` no iOS, baixar/compartilhar. O módulo `pdf` **gera**; ler existe só como
      `PdfRasterizer.renderPdfPagesToImages`, que é primitiva de rasterização para embutir
      comprovante em relatório — não é tela.
- [x] **GAP-RA-M-03 (P0) — `MediaDownloadManager` (download offline de mídia). ATENDIDO na 2.191.0
      (`video.download`).** Fila, progresso por item, pausa/retoma, restrição a Wi-Fi, cota de
      espaço, listagem/remoção e **apagar em massa quando o direito de acesso cai**. Media3
      `DownloadManager` no Android, `AVAssetDownloadTask` no iOS.
- [x] **GAP-RA-M-04 (P1) — `ProgressRing`. ATENDIDO na 2.191.0 (`kmplib-ui`).** Anel de 44dp/traço
      4dp, animação do valor (nunca salto), marco de 100% com troca de cor e ✓, e
      `progress = null` indeterminado.
- [x] **GAP-RA-M-05 (P1) — compra de item NÃO-CONSUMÍVEL. ATENDIDO na 2.192.0 (`monetization`).**
      `getStoreItems(productIds)` por id de produto (fora do modelo de `Package`/plano),
      `purchaseItem(productId)` com os cinco desfechos tratados, `restoreItems()` devolvendo a
      **lista** de itens com recibo, e `ownedItems()` para conciliar sem prompt. A lib **não concede
      acesso**: devolve `StorePurchaseClaim` para o servidor conferir e conceder.

### ATENDIDO na 2.190.0 — vídeo e leitura de PDF (08/set/2026)
> `GAP-RA-M-01` e `GAP-RA-M-02` fechados. Detalhe no `CHANGELOG.md` (2.190.0) e na skill
> `kmplib-catalog` (`references/video.md`, `references/pdf.md`).

- [x] **`kmplib-video`** — módulo novo (22º artefato). Media3/ExoPlayer no Android, AVPlayer/
      AVFoundation no iOS. `VideoPlayer`, `rememberVideoPlayerState`, `VideoMedia`, `VideoStatus`,
      `VideoPlayerConfig`, `VideoPlayerTexts`, `VideoPlayerColors`, as seis velocidades, legenda
      (embutida pela plataforma, externa `.vtt`/`.srt` interpretada em `commonMain`), slot de marca
      d'água, retomada, callback de posição e **renovação silenciosa da URL assinada**
      (`onRenewUrl`).
- [x] **`pdf.viewer`** — `PdfViewer`, `rememberPdfViewerState`, `PdfSource`, `pdfCacheIdFor`,
      `createPdfCache`. `PdfRenderer` no Android, PDFKit no iOS.

### ATENDIDO na 2.191.0 — download offline e anel de progresso (08/set/2026)
> `GAP-RA-M-03` e `GAP-RA-M-04` fechados. Detalhe no `CHANGELOG.md` (2.191.0) e na skill
> `kmplib-catalog` (`references/video.md` §`video.download`, `references/ui.md`).

- [x] **`video.download`** — `MediaDownloadManager`, `createMediaDownloadManager`,
      `MediaDownloadRequest`/`MediaDownloadQuality`, `MediaDownload`/`MediaDownloadStatus`/
      `MediaDownloadErrorKind`, `MediaDownloadOutcome`, `MediaDownloadConfig`, `MediaStorageUsage`,
      `MediaDownloadStore`/`PreferencesMediaDownloadStore`/`InMemoryMediaDownloadStore`, as puras
      (`mediaDownloadStatusOf`, `mediaDownloadPercent`, `checkMediaDownloadSpace`,
      `availableStorageBytes`, `isMediaDownloadExpired`, `mediaDownloadsToResume`,
      `shouldRenewDownloadUrl`, `selectDownloadBitrate`) e **`VideoMedia.offlineId`**. Mora dentro
      do `kmplib-video` porque **tocar o baixado exige o mesmo cache de quem baixou**. O módulo
      passou a trazer `AndroidManifest.xml` (serviço de download + `JobService` do agendador +
      permissões de primeiro plano) — regra da 2.175.0.
- [x] **`ProgressRing`** (`kmplib-ui`) — + `ProgressRingScope`, `ProgressRingLabel`,
      `ProgressRingDefaults`, `progressRingSweep`, `progressRingPercentLabel`,
      `isProgressRingComplete`.

### ATENDIDO na 2.192.0 — venda de item avulso (09/set/2026)
> `GAP-RA-M-05` fechado. Detalhe no `CHANGELOG.md` (2.192.0) e na skill `kmplib-catalog`
> (`references/monetization.md` §"venda avulsa").

- [x] **`monetization/purchase` — item NÃO-CONSUMÍVEL** — `StoreItem`, `PurchaseStore`,
      `StoreItemsOutcome` (com `missingProductIds`/`incident`/`from`), `OwnedStoreItem`,
      `StoreVerification`, `StorePurchaseClaim`, `ItemPurchaseResult` (+`fromFailure`),
      `ItemRestoreResult`, e os quatro métodos em `PurchaseRepository`/`PurchaseManager`/
      `MonetizationManager`. Mais `PaymentAlertKind.ItemIndisponivelNaLoja` e
      `PaymentAlertKind.VerificacaoDeCompraFalhou`. Tudo aditivo (defaults na interface).
- [x] **`kmplib-testing`** — cenários de venda avulsa no `FakePurchaseRepository`
      (`compraDeItemQueDaCerto`, `compraDeItemQueTermina`, `itensJaComprados`,
      `catalogoDeItensQueFalha`, `itemDaLoja`, `itemComprado`, `itensComprados`).

### AINDA ABERTO do mesmo desenho — o que a 2.190.0/2.191.0/2.192.0 NÃO fecharam

- [ ] **GAP-RA-M-06 (P1) — notificação de mídia e reprodução em SEGUNDO PLANO no Android.** A
      `MediaSession` do Media3 já está criada e ativa (metadados, comandos de fone/Bluetooth/tela de
      bloqueio). O que falta é a **notificação persistente** e o segundo plano com o app fechado, que
      exigem um `MediaSessionService` em primeiro plano — o player passa a morar no serviço e a tela
      fala com ele por `MediaController`. É **outra arquitetura**, não um parâmetro, e por isso não
      entrou de carona. A API pública já está desenhada para recebê-la sem quebrar ninguém
      (`VideoBackgroundBehavior.ContinueAudio`, hoje documentado com a ressalva). O iOS está
      completo (`MPNowPlayingInfoCenter` + `MPRemoteCommandCenter` + `AVAudioSession .playback`).
- [ ] **GAP-RA-M-07 (P2) — Picture-in-Picture.** Não entrou em nenhuma das duas plataformas. Android:
      `Activity.enterPictureInPictureMode` + `PictureInPictureParams` — depende da Activity do APP,
      então a lib precisaria de um contrato para pedi-lo, não pode fazer sozinha. iOS:
      `AVPictureInPictureController` sobre a `AVPlayerLayer` que já existe, mais a capability de
      background audio no target. Segundo consumidor provável: qualquer produto de aula/palestra.
- [ ] **GAP-RA-M-08 (P2) — legenda EXTERNA renderizada pela plataforma no iOS.** Hoje o arquivo
      lateral (`.vtt`/`.srt`) é interpretado em `commonMain` e desenhado como texto sobre o vídeo,
      igual nas duas plataformas — que é a solução correta e testável. O caminho oficial da Apple
      para injetar a faixa no HLS remoto é um `AVAssetResourceLoaderDelegate` reescrevendo o
      manifesto; só vale se algum produto precisar do estilo de legenda que o usuário configurou no
      iOS (tamanho, contraste), que é acessibilidade que o nosso overlay não herda.
- [ ] **GAP-RA-M-09 (P2) — iOS: renovar a URL assinada de um HLS PARCIAL sem recomeçar o download.**
      A retomada de HLS na Apple é abrir o pacote `.movpkg` parcial como `AVURLAsset` local, e a URL
      remota vive **dentro** dele — não existe API pública para substituí-la. Enquanto o token vale,
      a retomada é literal; vencido, o item recomeça. **A saída correta é do lado do servidor**:
      assinar a URL de *download* com validade longa (24 h), que é o que as plataformas do mercado
      fazem — e por isso este item é P2, não P0. O caminho de lib seria um
      `AVAssetResourceLoaderDelegate` reescrevendo o manifesto (o mesmo subsistema do
      `GAP-RA-M-08`); se ele um dia entrar, resolve os dois de uma vez.
- [ ] **GAP-RA-M-10 (P2) — Google Play Billing 8 não consulta mais compra CONSUMIDA.** Vale de
      `purchases-kmp` 2.0.0 em diante, que é a versão que a lib usa. **Não afeta o não-consumível da
      2.192.0** (ele nunca é consumido). Sobre o `purchaseConsumable` legado — pay-per-action, hoje só
      o **Meu Advogado**, que inicializa a monetização **sem `userId` e nunca chama `identify`**,
      portanto com app user anônimo —, o impacto real é **menor do que parece, e por isso este item é
      P2**: naquele produto o que a compra libera é gravado **no nosso backend**, atrelado à conta do
      usuário, e não à conta de loja; não há restauração de consumível no fluxo. O que continua
      irrecuperável é a compra cujo `transactionId` **nunca chegou ao nosso servidor** (app morto no
      meio do fluxo) — e essa já era irrecuperável antes do Billing 8. Duas frentes, se algum produto
      novo passar a depender de recuperar consumível: **(a)** `identify` no comprador, que a lib
      oferece desde a 2.89.0; **(b)** o **Auto Backup do Android incluindo o arquivo de preferências
      do RevenueCat** (`RevenueCatBackupAgent.REVENUECAT_PREFS_FILE_NAME`) — configuração de app, e o
      lugar dela é a `casca-mobile`, não a lib.
- [ ] **GAP-RA-M-11 (P2) — `syncPurchases` não exposto.** Serve para migrar recibos anteriores à
      integração com o fornecedor, e a documentação dele registra risco de *aliasing* de usuário
      anônimo. Nenhum produto nosso precisa hoje: `ownedItems()` cobre a conciliação silenciosa e
      `restoreItems()` cobre a explícita. Entra se algum app migrar uma base que já vendia por fora.
- [ ] **GAP-RA-M-12 (P2) — `entitlementVerificationMode` não é configurável.** O SDK recente já vem
      com *Trusted Entitlements* ligado em modo informativo, que é o que a fábrica quer: a 2.192.0
      **expõe** o resultado (`StoreVerification`) e o alerta (`VerificacaoDeCompraFalhou`). Expor o
      modo hoje só permitiria **desligá-lo** — e não há caso de uso para isso. Só entra se algum
      produto precisar do modo `ENFORCED`, em que o próprio SDK recusa entitlement não verificado.

### ATENDIDO na 2.181.0 — sete gaps do **Tá Feito** (04/set/2026)
> Origem: `5-Apps-Online-Freemium-Cota/TaFeito/docs/gaps-de-kmplib.md`, escrito onda a onda contra a
> 2.179.0. Três dos sete faziam a **lib** violar a regra "erro de campo fica NO campo". Tudo aditivo.

- [x] `AppDatePicker.errorMessage` e `AppMultiSelect.errorMessage` — borda, frase e `error()` na
      semântica, como nos demais campos.
- [x] `ImageGallery.scrollable` — a grade lazy estourava dentro de coluna rolável; era o único
      componente de lista da lib sem o parâmetro que o `TimelineList` já tinha.
- [x] `TimelineItem.badgeTone: StatusTone?` — `badgeColor` é `Color` e só se resolve na composição;
      quem monta a lista é o ViewModel.
- [x] `core/format.formatTimeBrFromMillis(millis, timeZone)`.
- [x] `AppButton`/`AppOutlinedButton.icon: ImageVector?` e `AppTopBar.subtitle: String?`.

### Registrado nesta rodada (04/set/2026) — origem: **Tá Feito** (NÃO implementar sem 2º consumidor)
> Origem: mesmo documento acima. São escolhas de escopo, não conserto — entraram aqui de propósito
> para não virarem "gap imaginado" numa próxima varredura.

- [ ] **GAP-TF-M-01 (P2) — `AppDateRangePicker` (intervalo de datas).** Hoje: dois `AppDatePicker`
      lado a lado, com a validação "fim ≥ início" na tela. Vale a pena no **terceiro** consumidor —
      um seletor de intervalo bem-feito (mês contínuo, dois toques, atalhos "esta semana"/"este mês")
      é bem mais componente do que parece, e dois campos resolvem sem mentir.
- [x] **GAP-TF-M-02 (P2) — lista reordenável com alça de arrastar.** **(Entregue na 2.221.0 — `ReorderableList`, com ações de acessibilidade no lugar das setas.)** ⚠️ **Se entrar, as setas ↑↓
      ficam como alternativa acessível, não saem.** Arrastar dentro de uma lista que também rola é o
      gesto mais fácil de errar no celular, e a seta continua funcionando com leitor de tela.
- [ ] **GAP-TF-M-03 (P2) — `SectionedList` / `ListSectionHeader`** com `stickyHeader` opcional. Hoje
      cada tela põe um `Text` dentro da `LazyColumn`. Sem 2º consumidor declarado.
- [ ] **GAP-TF-M-04 (P3) — `ImagePickerSource(CAMERA | GALLERY | BOTH)` no
      `rememberImagePickerLauncher`.** Hoje a folha com câmera + galeria é sempre a mesma — o que na
      prática **foi melhor** que os dois botões do wireframe (duas portas para a mesma sala). Só
      promover se algum produto precisar mesmo travar a origem (ex.: comprovação que exige foto na
      hora, sem escolher da galeria).
- [ ] **GAP-TF-M-05 (P2) — `ImageGallery`: ações por item** (só expõe `onItemClick`). O app montou um
      `AppBottomSheet` com "Ver foto" / "Enviar de novo" / "Remover foto". Uma foto de referência
      precisa das duas coisas: olhar de perto e sair da lista. Promover com 2º consumidor.
- [ ] **GAP-TF-X-01 (P1, fora do `ui`) — `DomainApiClient` descarta a `message` do servidor.** O
      `classify` preserva o `serverCode` e joga fora a frase do envelope da backlib: um 409 chega à
      tela como "Erro do servidor (409)". Por isso cada app escreve um mapa de códigos → português,
      que diverge da frase do backend no primeiro ajuste. **Cuidado ao atacar:** mudar o texto que
      chega à tela **não é aditivo** — precisa de plano (campo novo com a frase do servidor, e a
      tela decidindo qual usar), não de troca silenciosa.

### Registrado nesta rodada (04/set/2026) — origem: design do **Ponto Firme**
> Origem: `8-Sistemas-Portal-App/PontoFirme/docs/design/gaps-de-lib.md` (ux-designer). Produto de
> gestão para terreiros/casas de axé (arquétipo D: app 3 papéis + portal + site). O **M-01 é P0 e de
> fundação** — se nascer dentro do app, nasce errado e não aproveita a ninguém.

- [ ] **GAP-PF-M-04 (P1) — `PixQrCard`, par mobile do `PixCheckoutCard` da weblib.** As três peças
      existem (`buildPixBrCode`, `QrCodeView`, `Clipboard`) e **nenhuma tela pronta**: QR quadrado
      com quiet zone, código em bloco com `[copiar]` + confirmação, valores sugeridos, nome do
      recebedor, compartilhar via `ShareHandler`. 3 consumidores só no Ponto Firme (contribuição do
      membro, doação do consulente, cadastro do Pix da casa) + Cidade Conectada, que hoje copia a
      chave da loja na mão.
- [ ] **GAP-PF-M-06 (P1) — leitura que se atualiza sozinha (`LiveResource`).** O `SyncEngine` é
      escrita offline-first; falta leitura viva: polling adaptativo (rápido em primeiro plano, lento
      em segundo, parado em background), `lastUpdatedAt`/`isStale` para a tela dizer "atualizado há
      1 min", respeitando o `ConnectivityObserver`. Sem isso cada projeto escreve o loop no
      ViewModel — e o erro clássico (loop que não pausa em background) já apareceu na fábrica.
      Par web: `GAP-MA-W-04`, que ganhou 2º consumidor com este design.
- [ ] **GAP-PF-M-02 (P2/P1) — `SlotAssignmentList`: N vagas de um grupo × pessoas.** "Função ×
      médium" aqui, "posto × colaborador" numa escala de trabalho, "quadra × horário" no Minha
      Arena. Vaga vazia como alvo, `trailing` por pessoa (contador de rodízio), limpar atribuição.
      **A lib não decide elegibilidade nem rodízio** (regra de negócio, fica no backend).
      Contorno hoje: `Card` + linhas montadas na tela.
- [ ] **GAP-PF-M-03 (P2) — `RollCallRow`: linha de chamada com 4 estados de um toque.**
      `SegmentedControl` resolve quase: falta alvo de 56 dp, ícone+letra por estado (contraste não
      pode depender de cor), realce de quem estava escalado e não veio, e badge de **pendente de
      envio** por linha (a chamada roda offline). Promover só com 2º consumidor.
- [ ] **GAP-PF-M-05 (P2) — `BigDisplayScreen` (modo TV/telão).** Número escalando pela **largura da
      janela** (nunca `sp` fixo), tema escuro forçado, `KeepScreenOn`, barras do sistema escondidas,
      transição curta e **degradação silenciosa sem rede** (mantém o último valor + marca discreta;
      nunca tela de erro no meio do salão). Par web: `GAP-PF-W-04`. Recorrente fora daqui: senha de
      atendimento, pedido pronto (Cardápio Digital), placar.

### ATENDIDO na 2.180.0 — modo discreto (04/set/2026)
> Origem: `GAP-PF-M-01` do design do Ponto Firme (P0 de fundação). Aditivo — nada a migrar.

- [x] **GAP-PF-M-01 (P0) — modo discreto: ocultar na multitarefa + trava ao abrir.** Entraram as
      duas metades, independentes: `platform.privacy` (**`PrivacyScreen`**, **`getPrivacyScreen()`**,
      **`HideFromRecents(enabled)`** com pedidos contados por referência) e `ui.security`
      (**`AppLockGate`**, **`AppLockTexts`**), mais **`isDeviceSecured()`** e
      **`authenticate(…, allowDeviceCredential, …)`** no `BiometricAuth` — com corpo default na
      interface, para não quebrar dublê de teste dos apps. Android = `FLAG_SECURE` reaplicado no
      `kmpLibPlatformOnResume` (sem isso, girar o aparelho derruba a proteção em silêncio); iOS =
      desfoque na janela em `applicationWillResignActive`. O portão usa `ON_STOP`/`ON_START` (com
      `ON_PAUSE` ele se trancaria por cima do próprio diálogo de biometria), guarda o estado no
      **processo** (rotação não tranca; processo novo tranca) e mantém o conteúdo composto por baixo
      de uma cobertura opaca — tirá-lo da composição perderia a pilha de navegação. ⚠️ `FLAG_SECURE`
      bloqueia print e gravação de tela: documentado no catálogo e no CHANGELOG, e o app precisa
      dizer isso na tela de ajustes. Detalhe: `references/platform-privacy.md` do `kmplib-catalog`.

### Registrado nesta rodada (04/set/2026) — origem: design do Tá Feito
> Origem: `5-Apps-Online-Freemium-Cota/TaFeito/docs/design/wireframes.md` §"Gaps de lib"
> (ux-designer). Nenhum bloqueia o MVP — os dois têm contorno funcional com os átomos já existentes;
> registrados para não se perder o padrão caso apareça um 2º/3º consumidor.

- [ ] **GAP-TF-M-01 — `AppDateRangePicker` (seletor de intervalo de datas, início+fim numa única
      interação).** A kmplib só tem `AppDatePicker` (data única); a weblib já tem `DateRangePicker`
      (`/ui`, ≥ 0.150.0). Contorno atual: dois `AppDatePicker` lado a lado + validação
      `fim > início` no ViewModel do app — funciona, mas é o mesmo par que qualquer tela de período
      (reserva, locação, viagem) reimplementa. 1 consumidor concreto hoje (Tá Feito, tela "Cadastro
      de lista/viagem") — **registrar, não promover** ainda (regra de ≥2 consumidores). Prioridade
      baixa.
- [ ] **GAP-TF-M-02 — editor de lista de horários do dia (recorrência "vários horários",
      adicionar/remover `AppTimePicker` numa lista).** Não existe componente pronto: `AppMultiSelect`
      é para opções finitas pré-definidas, não para valores de tempo escolhidos livremente. Contorno
      atual: composição manual (chips de horário + botão "+ Adicionar horário" abrindo um novo
      `AppTimePicker`) — pouco código, sem gambiarra. 1 consumidor concreto hoje (Tá Feito, tela
      "Cadastro de tarefa"), mas o padrão tende a se repetir em qualquer app de rotina/medicação com
      "várias vezes ao dia". **Registrar, não promover** ainda. Prioridade baixa.

### ATENDIDO na 2.173.0 — rodapé fixo (banner) na `FeedbackScreen` e na `DeveloperScreen` (01/set/2026)
> Origem: reforma de layout dos 56 apps de `1-Apps-Offline-Ads` (`docs/28`). Este era o único gap da
> lista **sem contorno local**: as duas telas montam `Scaffold` próprio, e do lado do app só restava
> `Scaffold` aninhado (o de dentro ignora o de fora) ou copiar a tela para o projeto.

- [x] **GAP-REF-M-06 — slot de `bottomBar` nas telas de Feedback e "Desenvolvido por".** As duas
      existem em praticamente todo app da fábrica (regra da constituição), e num app cujo único
      modelo de receita é house ad isso fechava **2 telas por app** — ~112 telas só na categoria
      AdsOnly, por limitação da fundação. Entrou `bottomBar: @Composable () -> Unit = {}` nas TRÊS
      telas (a `ContactScreen` junto, porque o "Entrar em contato" **substitui** a `DeveloperScreen`
      e o banner sumiria ali — a `DeveloperScreen` repassa o dela). Aditivo, default vazio, e o
      parâmetro entrou **antes** de `onFeedbackSent`/`onSent` para não roubar a posição de trailing
      lambda dos ~110 arquivos que já chamam essas telas. A folga do conteúdo passou para o
      **contêiner** (antes da rolagem) via `espacoAcimaDoRodape`, testada: o último item termina
      colado ao topo do banner.

### Aberto — a `casca-mobile` não traz house ad cablado em tela nenhuma
- [ ] **GAP-CASCA-M-01 — `casca-mobile` sem `kmplib-ads`.** Ela tem `MonetizationMode.ADS_ONLY`, mas
      não declara o módulo `kmplib-ads`, não inicializa o `AdRouter` e não desenha `ManagedBannerAd`
      em lugar nenhum — todo app AdsOnly nascido dela precisa descobrir o caminho sozinho (e foi o
      que aconteceu nos 56: cada um com o seu `HouseAdsBootstrap`/`HouseAdBar` copiado). Na 2.173.0
      as duas rotas da casca ganharam só a **nota** de como passar o `bottomBar`; cablar de verdade
      (dependência + bootstrap + banner nas telas) é decisão de arquitetura da casca, não desta
      rodada. Candidato natural: promover o `HouseAdsBootstrap` duplicado nos 56 apps.

### Registrado nesta rodada (01/set/2026) — origem: design da reforma de layout dos 56 apps de `1-Apps-Offline-Ads`
> Nenhum bloqueia a reforma — todos têm contorno local dentro de `core/ui/<App>Design.kt` de cada
> projeto. Origem: `docs/28-refor-layout-apps-adsonly-spec.md` (ux-designer) §"Gaps de lib".

- [ ] **GAP-REF-M-01 — `AppGaugeDial` (medidor circular por zonas, com preenchimento/ponteiro).**
      Hoje a lib tem `ProgressCounter` (linear "X de Y") e `RadarChart` (polígono) — nenhum dos dois
      é um medidor circular tipo velocímetro para "valor calculado contra uma escala com zonas
      coloridas". ≥3 consumidores identificados: Calculadora BTU (capacidade de BTU/h recomendada
      por zona sub/adequado/superdimensionado), Tanque Cheio (km/l), Meu Pace (pace).
- [ ] **GAP-REF-M-02 — `IconEmojiPickerField` (campo de escolha de emoji/ícone como identidade
      visual de um item).** ≥6 consumidores identificados: Contai (cor+emoji do card), Meu Bar
      (ícone do drink), Rega Certa (ícone/foto da planta), Minha Estante (capa do livro), Vou
      Assistir (pôster/emoji), Não Esqueci (emoji/foto da pessoa), Vou Ganhar, Minha Gestação
      (ilustração de fruta por semana — este último é conteúdo do projeto, não do picker). Candidato
      forte a promoção pelo nº de consumidores.
- [ ] **GAP-REF-M-03 — `MoonPhaseIcon` (ilustração da fase lunar).** A lib já calcula a fase via
      `astro.MoonCalculator` (`namedPhaseOf`, `illuminationPercent`) mas não desenha — cada app
      reimplementaria o círculo-com-sombra-proporcional-à-iluminação à mão. Par natural do módulo
      `astro`. 2 consumidores: Lua Certa, Desparasite-se.
- [ ] **GAP-REF-M-04 — `SwipeStack` (pilha de cards com swipe esquerda/direita, decisão binária por
      item).** 1 consumidor concreto hoje (Nome de Bebê, modo "sim/não" a dois) — **registrar, não
      promover** (regra de ≥2 consumidores). Contorno local: `Modifier.pointerInput` + `Animatable`
      dentro do próprio app.
- [ ] **GAP-REF-M-05 — `CelebrationOverlay`/`ConfettiBurst` (confete leve ao bater meta).** Par
      visual do `Toast(style = ToastStyle.BANNER)` que já existe, mas para celebração em vez de
      aviso. ≥4 consumidores: Minha Estante (meta anual de livros), Intervalado (treino concluído),
      Anota Ai (vencedor da partida), Passatempo/Role Games (recorde/vitória), Ponto a Ponto (meta de
      carreiras batida).

### ATENDIDO na 2.151.0 — os quatro gaps de TABLET (26/ago/2026)
> Origem: `docs/design/tablet-spec.md` §E do **NeuroCoreX** (ux-designer). Nenhum dos quatro é
> layout daquele produto: os quatro atingem **qualquer app da fábrica** num tablet, e os três
> primeiros **não tinham conserto do lado do app**.

- [x] **GAP-NCX-T-01 — `FormContainer` sem teto + painel de marca no login (P0).** Em 1280dp o campo
      de e-mail nascia com **1184dp**, em todo app. O app não corrigia de fora: o `modifier` da
      `LoginScreen` vai para o `Surface` de FUNDO, e limitar por lá deixaria uma faixa de 480dp de
      cor no meio de um fundo de outra cor. Entrou `FormDefaults.maxContentWidth(classe)`
      (`Unspecified` / **480dp**), o parâmetro `maxContentWidth` do `FormContainer` e o `brandPanel`
      de `LoginScreen`/`RegisterScreen` (37% da largura, **só** em EXPANDIDA). A `FeedbackScreen`,
      que não usa o container, ganhou o mesmo teto na mão.
- [x] **GAP-NCX-T-02 — `EmptyState(…, maxTextWidth = 420.dp)` (P1).** Título numa linha de ~820dp,
      centralizado, em 100% das telas de todo app — porque a correção por fora depende de lembrar.
- [x] **GAP-NCX-T-03 — `RadarChart(…, tamanhoMaximo = 420.dp)` (P1).** `fillMaxWidth().aspectRatio(1f)`
      num painel de 888dp = quadrado de 888dp, **mais alto que a tela do tablet em paisagem**.
      Conferido: `LineChart`/`BarChart` **não** têm o defeito (altura fixa, não proporção).
- [x] **GAP-NCX-T-04 — o `ListDetailScaffold` conta quem está em painel único (P2).** Entrou como
      **`ListDetailPaneScope.emPainelUnico`** (escopo de receptor nos slots `lista`/`detalhe`/`vazio`)
      e **não** como `(Boolean) -> Unit`: a sobrecarga com parâmetro de lambda foi escrita e o
      compilador a recusou — `Overload resolution ambiguity` com `lista = { … }` —, o que quebraria a
      compilação de todo app que já usa o componente.

### Registrado nesta rodada (26/ago/2026) — origem: design do Conversor de Temperatura

- [ ] **GAP-CT-M-01 — campo numérico assinado/decimal com toggle de sinal
      (`SignedDecimalField`).** Nem `AppTextField` nem `NumberField` documentam suporte a valor
      **negativo** com separador decimal **por locale** — o teclado numérico padrão de
      Android/iOS normalmente não expõe tecla de sinal de menos, e o separador decimal do
      teclado do sistema segue o locale do APARELHO. Todo app que precise de negativo
      (conversores, calculadoras científicas/financeiras) reimplementaria à mão o botão "±" e a
      normalização vírgula/ponto. Proposta de API:
      ```kotlin
      @Composable
      fun SignedDecimalField(
          value: String, onValueChange: (String) -> Unit, label: String,
          modifier: Modifier = Modifier, allowNegative: Boolean = true,
          decimalSeparator: Char = defaultDecimalSeparatorForLocale(),
          isError: Boolean = false, errorMessage: String? = null,
          trailing: (@Composable () -> Unit)? = null,
      )
      ```
      Internamente: `appKeyboardOptions(KeyboardType.Number, …)` + `leadingIcon` com toggle "±"
      (só quando `allowNegative`) + `VisualTransformation` que formata pelo `decimalSeparator` e
      devolve ao chamador em formato canônico (ponto). 1º consumidor real: **Conversor de
      Temperatura** (as 3 escalas do Conversor, Forno e Febre). Origem: `docs/design/wireframes.md`
      §5/§6 daquele projeto (ux-designer).

### Registrado nesta rodada (26/ago/2026) — origem: design do Contador de Voltas
> **Nenhum dos dois bloqueia o MVP** — ambos têm contorno funcional dentro do que a lib já oferece
> hoje; registrados para avaliação de promoção quando/se um segundo consumidor pedir o mesmo.
> Origem: `docs/design/flows.md` e `docs/design/wireframes.md` daquele projeto (ux-designer), tela
> "Sessão ativa".

- [ ] **GAP-CDV-M-01 — vibração/haptics sem padrão nem intensidade configuráveis.** Hoje só existe
      `LocalHapticFeedback` do Compose puro (não é símbolo da kmplib), com dois tipos fixos
      (`LongPress`, `TextHandleMove`) e sem controle de intensidade/duração/padrão. Suficiente para
      confirmar "volta registrada" (um pulso por toque válido), mas não permite diferenciar
      taticamente um evento de outro (ex.: "meta atingida" vs. "volta normal" usariam o mesmo
      pulso) — no Contador de Voltas isso é coberto por som+cor do flash, então não bloqueia.
      Módulo proposto: `platform/Haptics` (expect/actual — Android `VibrationEffect.createOneShot/
      createWaveform`; iOS `UIImpactFeedbackGenerator`/`CHHapticEngine`) com padrão e intensidade
      configuráveis. Reuso plausível em qualquer app de contagem/exercício/jogo, mas sem 2º
      consumidor concreto hoje — **não promover ainda**, só registrar.

> **GAP-CDV-M-02 foi ATENDIDO na 2.149.0** — ver a seção logo abaixo.

### ATENDIDO na 2.150.0 — captura de áudio + nível sonoro (`platform/audio`), Onda 1 do **Decibelímetro Simples** (26/ago/2026)
> Origem: `docs/prd.md` §10 e `docs/roadmap.md` (Onda 1) do Decibelímetro Simples — o gap
> **bloqueava o projeto inteiro**, não só uma tela.

- [x] **Captura de microfone com medição de nível.** A lib tinha `media` (reprodução) e `voice`
      (fala): **nenhum dos dois expõe buffer de áudio nem RMS/dB**. Sem isto, o app teria de
      escrever `expect/actual` dentro do projeto — exatamente o que a lib existe para concentrar.
      **Dois consumidores desde o primeiro dia**, e é o que decidiu a forma da API: o
      Decibelímetro quer o **nível em dB**; o **afinador por microfone do Tom Certo** (registrado
      no PRD dele como feature futura) vai querer as **amostras cruas** para detecção de
      frequência. Entregar só o dB faria o afinador reimplementar a captura do zero.
      Entrou: `AudioCapture` (`levels` + `frames` opt-in), `createAudioCapture`/
      `rememberAudioCapture`, `AudioLevel`/`AudioFrame`, `AudioCaptureState`/`AudioCaptureError`,
      `AudioWeighting`/`AudioTimeWeighting`/`AudioInputSource`, `AudioLevelAnalyzer`,
      `AWeightingFilter`, `TimeWeightingIntegrator`, `SplCalibration`.

**Decisões registradas (não reabrir sem consumidor novo):**
- **Curva C ficou FORA.** Z e A cobrem os dois consumidores; C só serve a pico impulsivo/ruído
  industrial e **não tem dono** — módulo novo não nasce com opção sem consumidor.
- **Sem FFT/detecção de pitch.** A lib entrega o buffer; o algoritmo do afinador é do produto.
- **Sem estéreo e sem gravação.** Nível sonoro não tem estéreo, e gravar em disco é justamente o
  que o produto promete não fazer (NFR-05 do PRD).
- **A lib não observa ciclo de vida do app** (quem pausa é o `enabled` do helper Compose), **mas
  trata interrupção e mudança de rota no iOS** — essas o app não tem como tratar.
- **A unidade é dBFS.** A conversão para SPL é `SplCalibration` (função pura na lib); **persistir
  o offset e desenhar a tela é do app**.

**Pendência conhecida:** o `actual` iOS (`AudioCapture.ios.kt`) **não compila no servidor Linux** —
alvos Apple só sob `HostManager.hostIsMac`. Entra como código pronto e revisado; a compilação e o
teste em dispositivo são do fundador, no Mac. Pontos de maior risco de compilação lá:
`setMode(AVAudioSessionModeMeasurement, error = null)`, `AVAudioApplication` (iOS 17+, com gate por
`NSProcessInfo`) e as constantes de interrupção (`AVAudioSessionInterruptionType`).

### ATENDIDO na 2.149.0 — efeito sonoro curto (`media/SoundEffect`), GAP-CDV-M-02 do **Contador de Voltas** (26/ago/2026)
> Origem: `docs/design/flows.md` do Contador de Voltas (ux-designer), tela "Sessão ativa".

- [x] **GAP-CDV-M-02 — som curto, empacotado e repetido.** Promovido **antes** de um segundo
      consumidor pedir, e por um motivo que muda a conta: **o contorno registrado aqui não
      existia**. `media/AudioPlayer` toca `play(filePath)` com caminho **absoluto** de arquivo
      local — no Android via `MediaPlayer.setDataSource(String)`, que **não abre**
      `file:///android_asset/...` (asset exige `AssetFileDescriptor`) —, e `core/storage/BlobStore`
      é chave → bytes e **não devolve caminho de arquivo** ("não é um sistema de arquivos", diz o
      KDoc dele). Ou seja: o "AudioPlayer pré-carregado com `seekTo(0)`" **não tocaria recurso
      empacotado de jeito nenhum**, e o app teria de escrever `expect/actual` dentro do projeto —
      o que a regra de escopo proíbe. Isto é infra de plataforma, não regra de negócio: cronômetro,
      app de exercício, contador, jogo e leitor de código de barras usam o mesmo recurso.
      **Entraram:** `SoundEffectPlayer` (`load(key, bytes)` suspenso, `play(key)` não bloqueante,
      `isLoaded`, `loadedKeys`, `unload`, `release`), `createSoundEffectPlayer(maxStreams)`,
      `rememberSoundEffectPlayer`, `SoundEffectOutcome`/`SoundEffectError`, `SoundEffectFormat` +
      `detectSoundEffectFormat`, `SoundEffectDefaults`.
      **Padrão-ouro:** Android = `SoundPool` (decodifica uma vez no `load`, 4 vozes simultâneas — o
      default `1` cortaria o bipe anterior) com `USAGE_ASSISTANCE_SONIFICATION`; iOS = *System Sound
      Services*, recusando o pool de `AVAudioPlayer` porque ele exigiria ativar uma categoria de
      `AVAudioSession` e **interromperia a música do usuário a cada bipe**.
      **Sem volume por disparo** de propósito (o iOS não tem como, e parâmetro ignorado em silêncio é
      pior que ausência); se um produto precisar, o caminho é `AVAudioEngine` + buffer PCM, troca
      interna. **`media/AudioPlayer` ficou intocado** — continua sendo o caminho de mídia.
      **Pendente:** validação dos alvos iOS no Mac.

### ATENDIDO na 2.148.0 — brilho da tela (`platform/ScreenBrightness`), G7 do **Minha Lanterna** (26/ago/2026)
> Origem: tech-lead do Minha Lanterna, bloqueando o modo "tela como luz".

- [x] **G7 — controle do brilho da tela do app.** A 2.147.0 entregou `KeepScreenOn`, e **manter a
      tela acesa não é aumentar a luz dela**: no "tela como luz", pintar branco no máximo só ilumina
      se o brilho **físico** subir — sem isso a tela *parece* certa e não funciona. Entraram
      `ScreenBrightness(level, enabled)` (declarativo, restaura no `onDispose`),
      `ScreenBrightnessController` (`current`/`setBrightness`/`restore`/`release`),
      `ScreenBrightnessState` e `ScreenBrightnessLevel`. Serve ≥2 apps: Minha Lanterna e qualquer
      tela de leitura/QR/cartão de embarque que precise subir o brilho por um instante.
      **Padrão-ouro:** Android = `WindowManager.LayoutParams.screenBrightness` na janela da Activity
      (+ `BRIGHTNESS_OVERRIDE_NONE` para devolver ao sistema); `Settings.System.SCREEN_BRIGHTNESS`
      só para **ler** — escrever ali mudaria o aparelho inteiro e exigiria `WRITE_SETTINGS`. iOS =
      `UIScreen.brightness`, com o valor anterior guardado e reposto (o iOS não devolve sozinho).
      **Nenhuma permissão nova no manifesto.**
      A regra de restauração mora em `commonMain` (`ScreenBrightnessSession`) e é coberta por
      22 testes — inclusive a invariante que mata o defeito clássico: o valor anterior é capturado
      **uma vez**, senão o segundo `setBrightness` guardaria o brilho já forçado e "restaurar"
      viraria "deixar no talo".

#### Pendências do G7
- [ ] **GAP-KL-M-BRIGHTNESS-IOS-VALIDATE — validar em host macOS o `actual` iOS de
      `platform/ScreenBrightness`.** Kotlin/Native iOS não compila em Linux (mesma situação do KVO
      de `torchActive` na 2.147.0). Dois pontos a conferir no Mac: (a) `UIScreen.mainScreen.brightness`
      como **var** no binding (a escrita é `UIScreen.mainScreen.brightness = valor`; se o binding só
      expuser `setBrightness(...)`, trocar a linha); (b) **multi-cena/iPad** — `UIScreen.mainScreen`
      está deprecado desde o iOS 16 em favor de `windowScene.screen`, e num app com duas cenas o
      brilho lido/escrito pode não ser o da cena ativa. Plano B, se aparecer: resolver a screen pela
      `UIWindowScene` ativa em `connectedScenes`, com fallback para `mainScreen`. Não foi feito já
      porque cada símbolo novo é risco de compilação que não dá para checar daqui.

### ATENDIDO na 2.147.0 — os 6 gaps do **Minha Lanterna** (25/ago/2026)
> Origem: wireframes do Minha Lanterna (ux-designer) + PRD do app. Cinco dos seis eram fundação e
> entraram na 2.147.0; o sexto fica no app, de propósito.

- [x] **G1 — lanterna (torch) autônoma.** Módulo novo `torch`: acender/apagar/alternar sem montar
      sessão de câmera, estado observável que reflete o hardware, intensidade real onde existe,
      capacidades consultáveis e erros tipados. Até aqui, o único flash da lib vivia **dentro** do
      `CameraView`/`BarcodeScannerView` — um app de lanterna teria de subir um leitor de código de
      barras para acender uma luz. Serve ≥2 apps: Minha Lanterna e qualquer tela que hoje só
      consegue lanterna junto do scanner.
- [x] **G2 — slider temático (`AppSlider`).** Faltava o par do `AppSwitch`/`AppCheckbox` para
      grandeza contínua; cada tela reescrevia as cores e o cabeçalho "rótulo à esquerda / valor à
      direita". `AppSliderDefaults.stepsFor` fecha o off-by-one clássico do `steps` do Material 3.
- [x] **G3 — leitura de bateria (`BatteryMonitor`).** Nível + carregando, observável, com a regra do
      corte crítico (`isCritical`) em código comum: no carregador, 4% não é emergência, e leitura
      indisponível nunca corta.
- [x] **G4 — gesto de chacoalhar (`ShakeDetector`/`ShakeAnalyzer`).** Sensibilidade ajustável,
      decisão em `commonMain` (mesmo gesto dispara igual nas duas plataformas) e capacidade
      reportada ausente no aparelho sem acelerômetro.
- [x] **G5 — manter a tela acesa (`KeepScreenOn`).** Composable com liberação garantida no
      `onDispose`; **sem** versão imperativa, de propósito — `acquire()`/`release()` soltos são como
      se esquece a tela acesa a viagem inteira.
- [ ] **G6 — overlay "segurar para desbloquear": NÃO vai para a lib (decisão registrada).** É regra
      de produto (quanto tempo segurar, o que a trava cobre, o que ela deixa passar), não capacidade
      de plataforma. Fica no Minha Lanterna. Reabrir só se ≥2 apps pedirem a MESMA trava.

#### Pendências que sobraram dos 5 atendidos
- [ ] **GAP-KL-M-TORCH-IOS-VALIDATE — validar em host macOS o `actual` iOS de `torch`, `platform/
      BatteryMonitor`, `platform/KeepScreenOn` e `platform/ShakeDetector`.** Escritos conforme as
      APIs oficiais (AVCaptureDevice + KVO de `torchActive`; UIDevice + notificações de bateria;
      `isIdleTimerDisabled`; CMMotionManager), mas Kotlin/Native iOS **não compila em Linux**. O
      ponto de maior risco é o **KVO**: o observador é uma subclasse de `NSObject` que sobrescreve
      `observeValueForKeyPath:` — se o binding recusar a sobrescrita, o plano B é reler
      `device.isTorchActive()` na volta do segundo plano (`UIApplicationDidBecomeActive`) + no
      `refresh()`, que já existe.
- [ ] **GAP-KL-M-TORCH-STROBE — estroboscópio/Morse NÃO entram na lib (decisão registrada).** O
      `TorchController` entrega o controle do hardware; o padrão de piscar é do produto. Só promover
      se ≥2 apps quiserem o mesmo padrão — e ainda assim como agendador puro em `commonMain`, nunca
      como simulação de intensidade por PWM (aquece e desgasta o LED).

### PENDENTE — 3 lacunas expostas pela i18n do **Torneio de Pênalti** (23/ago/2026)
> Origem: Onda 5 do Torneio de Pênalti (paywall + 4 idiomas). As três têm o mesmo formato: a lib
> entrega a tela pronta, mas com o TEXTO em pt-BR fixo em Kotlin — então todo app multi-idioma
> reescreve a mesma tradução.

- [x] **`DeveloperTexts` / `ContactTexts` / `FeedbackTexts` com defaults pt-BR hardcoded.** **ATENDIDO na 2.219.0** — `remember{Developer,Contact,Feedback}Texts()` lendo os recursos da lib (4 idiomas), default das telas. São as
      telas que a constituição **obriga** em todo produto ("Desenvolvido por CodeCacto" + contato +
      feedback): num app em 4 idiomas, elas são as únicas que respondem em português a quem lê o
      resto em inglês. ~57 strings reescritas **por app**, e já são ≥2 consumidores copiando a mesma
      tradução (Super 8 e Torneio de Pênalti) — gatilho de promoção da constituição. Certo: a
      kmplib trazer as próprias `composeResources` traduzidas nos 4 idiomas, e o app não passar nada.
- [x] **`PurchaseErrorTexts` — 13 strings de erro de compra por app.** **ATENDIDO na 2.219.0** — `loadPurchaseErrorTexts()`/`rememberPurchaseErrorTexts()`. Mesma classe do item acima, na
      tela em que se cobra: sem traduzir, o cartão recusado é explicado em português a um comprador
      espanhol.
- [ ] **`PurchasePackage` não expõe a oferta introdutória (free trial) do produto da loja.** Sem isso
      nenhum app consegue derivar "7 dias grátis" do que a loja realmente oferece — sobra flag manual
      no app (foi o que o Torneio de Pênalti fez, `trialDaLojaAtivo`), e flag manual erra: ou promete
      trial que não existe, ou esconde o que existe. O trial é padrão inegociável da fábrica (7 dias),
      então isso vale para todo projeto monetizado.
      **Fonte (padrão-ouro):** o dado já vem do SDK — o `StoreProduct` por trás do `Package` carrega a
      oferta introdutória (fase gratuita da opção de assinatura no Android, *introductory offer* no
      iOS). O item é **expor** isso em `PurchasePackage` (ex.: `trialDias: Int?` + elegibilidade,
      quando o SDK a informar) e alimentar `toPaywallPlans`, nunca declarar o trial no app.

### PENDENTE — `ToastHost` sem CompositionLocal (23/ago/2026)
> Origem: implementação das telas do **Torneio de Pênalti** (Onda 2). Não é gap de design: apareceu
> escrevendo o app.

- [ ] **`LocalToast` — CompositionLocal para o `ToastState`.** A lib entrega `ToastHost`/`ToastState`,
      mas não o `CompositionLocal` que dá acesso a ele de qualquer tela: sem isso **cada tela precisa
      do próprio host**, ou cada projeto escreve as mesmas ~5 linhas (foi o que o Torneio de Pênalti
      fez, em `core/ui/LocalToast.kt`). Confirmação curta é toast na tela onde a ação aconteceu
      (padrão da casa), então isso se repete em todo app. Baixo custo, consumidor imediato: ao
      promover, o `LocalToast` do projeto vira import.

### PENDENTE — 2 gaps do design do **Torneio de Pênalti** (23/ago/2026)
> Origem: `2-Apps-Offline-Freemium-Ads/TorneioDePenalti/docs/design/wireframes.md` §"Gaps de lib"
> (ux-designer). Projeto sem protótipo aprovado — telas montadas com componentes da kmplib onde
> existiam; os dois itens abaixo são o que faltou.

- [ ] **GAP-TP-M-01 — `AppOptionCard`/`SelectableOptionCard` (cartão de opção com descrição,
      selecionável).** Tela "Criar Torneio" precisa que o organizador escolha entre 2–4 sistemas de
      disputa **comparando** título + uma linha de explicação de cada, lado a lado na tela — nem
      `AppPickerField` (esconde as opções num bottom sheet, uma de cada vez) nem
      `SegmentedControl`/`FilterChipRow` (sem espaço pra descrição) servem. Proposta:
      `AppOptionCard(title, description, selected, onClick, modifier)` — alvo = cartão inteiro,
      indicador tipo rádio, acessibilidade nos moldes do `ChecklistItem` (nó semântico único,
      `Role.RadioButton`). Prioridade média — padrão de formulário genérico (escolher modo/plano/tipo
      de configuração com poucas opções), não específico de torneio.
- [ ] **GAP-TP-M-02 — tabela de classificação (leaderboard/standings) no mobile.** Não existe hoje
      nenhum componente de tabela/ranking no lado mobile da kmplib (o par já existe na weblib:
      `Table`/`DataTable`). Usado no Painel do Torneio para grupos e pontos corridos (posição, nome,
      pontos, V/D/E, saldo/cobranças). Proposta: `AppStandingsTable`/`LeaderboardTable(columns, rows,
      highlightTopN?)`. **Antes de implementar do zero:** conferir se o **Super 8** (app-molde deste
      projeto, também um torneio) já tem uma tabela de classificação local a promover — se sim, isso
      já configura duplicação em ≥2 projetos (gatilho da constituição), prioridade sobe para alta.

> **Não viraram gap:** os dois botões grandes "GOL"/"PERDEU" e o indicador de sequência de cobranças
> (✓/✗/⭘/—, incluindo morte súbita) da tela de Disputa ficam como componentes **do projeto**
> (`TorneioDePenalti`) — mecânica específica de pênalti sem 2º consumidor hoje. Reavaliar só se outro
> produto pedir o mesmo desenho. Também não há gap de "chave/bracket visual": a tela ao vivo foca só
> a fase corrente (`FilterChipRow` + `Card`/`StatusBadge`) e a chave "inteira" é resolvida como imagem
> de compartilhamento vista com `ZoomableBox`/`FullScreenImageViewer`, ambos já existentes.

### PENDENTE — `OnboardingPager` sem full-bleed nem bullets (20/ago/2026)
> Origem: redesign das telas de abertura do **Cidade Conectada / Mirassol Conectado**
> (`docs/design/wireframes.md` §1.0, ux-designer) — o fundador reprovou a versão anterior por dois
> motivos que batem direto no componente da lib (não é caso de tela feita à mão no projeto: é
> exatamente o componente "carrossel de introdução" que existe pra isso, usado/duplicado em 17 apps).

- [ ] **GAP-CC-M-03 — slide vizinho "espia" nas bordas.** `HorizontalPager` interno usa
      `contentPadding = PaddingValues(horizontal = 24.dp/64.dp)` (`OnboardingPager.kt:153`), o que
      deixa uma fatia do slide anterior/seguinte visível nas bordas — reprovado explicitamente
      ("as outras telas aparecendo nos cantos"). Proposta: `OnboardingPager(..., edgeToEdge: Boolean =
      false)` — `false` preserva o comportamento atual (apps que já consomem não mudam); `true` zera o
      `contentPadding` do pager e move o respiro horizontal para dentro do `OnboardingSlide`
      (`Modifier.padding(horizontal = 24.dp)`), eliminando o peek sem perder o espaçamento do
      conteúdo.
- [ ] **GAP-CC-M-04 — `OnboardingPage` sem espaço para detalhe (bullets).** Hoje só tem
      `title`/`description` (String única); o fundador pediu slides "mais detalhados, com alguns
      pontos". Proposta: `OnboardingPage.bullets: List<String> = emptyList()` (default vazio =
      comportamento atual, aditivo) — quando não-vazio, `OnboardingSlide` renderiza, abaixo da
      descrição, uma coluna de linhas `Icon(Check, 16dp, tint=accent) + Text(bodyMedium)`.
- [ ] Observação de bônus: `OnboardingTexts.back` existe e é aceito por `OnboardingPager`, mas
      **nunca é renderizado** (não há botão "Voltar" na UI — só Pular/Próximo/Começar). Não é bug
      novo desta rodada; se algum consumidor esperava um botão de voltar, é aí que falta a UI. Ao
      mexer no componente para os dois itens acima, considerar remover o parâmetro morto ou
      implementá-lo — decisão do `lib-mobile`.

### ENTREGUE — linha do tempo de andamento (18/ago/2026, 2.122.0)
> Origem: protótipo aprovado do **Cidade Conectada / Mirassol Conectado**
> (`docs/prototipo/prints/turno07-comunidade-so-confirmacao.png`, bloco "ANDAMENTO" do post em aberto;
> e `telas-17a19-...png` tela 19, "Status do pedido" do delivery). 3º e 4º usos do mesmo desenho já
> existiam à mão em **Cardápio Digital** e **Minha Arena**.

- [x] **GAP-CC-M-02 — sem componente de etapas com estado. ENTREGUE na 2.122.0.** `StepTimeline`
      (`TimelineStep`, `StepState` = Done/Current/Pending/Canceled, `StepTimelineTexts`,
      `StepTimelineDefaults`): marcadores ligados por fio, título + subtítulo + `timeLabel`, estado
      comunicado por forma **e** cor (WCAG 1.4.1), ícone do marcador escolhido por contraste
      (`ColorContrast.pickOnColor`), etapa clicável com 48dp e `stateDescription` i18n. 20 testes puros
      (`StepTimelineTest`).
- [x] **Defeito achado no caminho: o fio do `TimelineList` tinha altura FIXA (40dp)** e não
      acompanhava marco de 2-3 linhas — buraco visível na linha do tempo. Os dois componentes passaram
      a pintar o fio no `drawBehind` do item (`timelineConnector`, interno). Sem mudança de API.
- [ ] **A documentar quando houver 2º caso:** o `TimelineList` existia desde a 2.33.0 **fora do
      índice do catálogo** — foi por isso que ele quase virou um terceiro componente copiado.
      Componente sem linha no índice é componente invisível; conferir na próxima auditoria de catálogo.

### ENTREGUE — item em destaque na bottom nav (18/ago/2026, 2.121.0)
> Origem: design do **Cidade Conectada / Mirassol Conectado** (`docs/design/design-system.md` §4.7,
> ux-designer) — bottom nav de 5 itens com "Publicar" central em pill dourada, inline na barra.

- [x] **GAP-CC-M-01 — `AppBottomNavBar` sem item destacado. ENTREGUE na 2.121.0.** Aditivo:
      `BottomNavItem.emphasis: BottomNavEmphasis?` (pill preenchida no lugar do ícone, com o label
      embaixo como qualquer item; **não é FAB flutuante**), `BottomNavItem.enabled` (item desligado,
      alphas de desabilitado do M3), `BottomNavItem.contentDescription`, `BottomNavItemState` +
      `bottomNavItemState()` (desabilitado vence selecionado), `BottomNavDefaults` (tokens de forma e
      alvo de toque) e os parâmetros de cor de realce da barra. Cor vem do tema
      (`primaryContainer`/`onPrimaryContainer` por default), nunca hex. 16 testes puros
      (`BottomNavEmphasisTest`). Ver CHANGELOG 2.121.0.

### ENTREGUE — gaps P0 de design do **NeuroCoreX** (15/ago/2026, 2.111.0)
> Origem: `Parcerias/NeuroCoreX/docs/design/sistema-visual.md` §8.1 (ux-designer). Telas APP-17
> (avaliação) e APP-22 (relatório).

- [x] **GAP-NCX-M-01 — `LikertScaleField`. ENTREGUE na 2.111.0.** Escala de N pontos com âncoras,
      radiogroup de verdade, alvo ≥ 48dp com quebra em linhas equilibradas (o alvo nunca encolhe),
      estado "não respondida" audível e redundância não-cromática. Lógica de layout e de descrição
      100% pura e testada (`LikertScaleTest`, 23). Ver CHANGELOG 2.111.0.
- [x] **GAP-NCX-M-02 — `HtmlDocumentView`. ENTREGUE na 2.111.0.** `WebView`/`WKWebView` com JS
      desligado, navegação externa interceptada (âncoras internas preservadas), esquemas perigosos
      recusados, autenticação por URL assinada **ou** header, zoom acompanhando o `fontScale` e
      liberação do componente nativo com a tela. Política de navegação em função pura consultada
      pelos dois `actual` (`HtmlDocumentTest`, 19). Ver CHANGELOG 2.111.0.

- [ ] **GAP-KL-M-HTMLDOC-IOS-VALIDATE — validar o `HtmlDocumentView.ios` em host macOS.**
      O `actual` usa `WKWebView` + `WKNavigationDelegateProtocol`, `WKWebpagePreferences
      .allowsContentJavaScript` (iOS 14+), `pageZoom` (iOS 14+) e `WKWebsiteDataStore
      .nonPersistentDataStore()` — escrito conforme as APIs oficiais, mas **Kotlin/Native para iOS não
      compila em Linux**. Conferir no Mac: (a) que o `navigationType == .other` de fato marca a carga
      do próprio documento (senão o primeiro `loadHTMLString` seria tratado como link e cancelado);
      (b) `pageZoom` refletindo o `AppFontScale`; (c) que o delegate guardado em `remember` sobrevive
      (a referência do `WKWebView` é fraca); (d) `onRelease` sem crash ao sair da tela.
- [ ] **GAP-KL-M-HTMLDOC-IOS-PROGRESS — fração de progresso no iOS (baixa).**
      O Android informa o progresso real (`WebChromeClient.onProgressChanged`); o `WKWebView` só
      expõe `estimatedProgress` por **KVO**, e observador registrado sem remoção garantida derruba o
      app no `dealloc`. Hoje o iOS reporta `Loading(progress = null)` e o indicador padrão gira. Só
      vale mexer com o Mac à mão, e com `removeObserver` amarrado ao `onRelease`.
- [ ] **GAP-KL-M-HTMLDOC-PRINT — imprimir/compartilhar o documento exibido (só quando um produto
      pedir).** O par web imprime com `Ctrl+P` da própria folha. No mobile, o caminho do ecossistema
      hoje é `DomainApiClient.getBytes` + `ShareHandler.shareFile` com o **PDF** do backend, que é o
      que os apps já fazem — imprimir o HTML renderizado (`PrintManager` no Android,
      `UIPrintInteractionController` no iOS) só teria sentido se algum produto **não** tiver PDF
      equivalente. Registrar antes de implementar.

### ABERTO — gaps de design do **Minha Arena** (14/08/2026, kmplib 2.109.0)
> Origem: `8-Sistemas-Portal-App/MinhaArena/docs/design/wireframes.md` §12 (ux-designer, Fluxo A).
> A grade do produto tem **duas camadas**: a **destinação** da faixa (*o que esta quadra faz neste
> horário*: Aluguel · Clubinho · Social · Aula · Bloqueio) como **fundo**, e a **ocupação** por cima.
> Registro apenas — nada implementado.

- [x] **GAP-MA-M-01 — camada de DESTINAÇÃO no `AppTimeGridScheduler`. ENTREGUE na 2.110.0.**
      Ver §"ENTREGUE — GAP-MA-M-01" abaixo.
- [ ] **GAP-MA-M-02 — não há cliente de eventos em tempo real (SSE) em `commonMain`. (média)**
      O `sync/rest` resolve offline-first (outro problema); para "a fila mudou agora" não há nada, e
      cada app cairia em polling curto ou em `HttpClient` cru por plataforma. **Padrão-ouro:** plugin
      **`SSE` oficial do Ktor Client** (já é a dependência da casa), exposto como `Flow<T>` tipado com
      reconexão com recuo, pausa em background e desligamento no `onDispose`. **API sugerida:**
      `createEventStream<T>(url, serializer, tokenProvider): Flow<T>` + helper Compose
      `rememberEventStream(...)`. **Motivação:** RNF-07 do Minha Arena (fila e painel ao vivo, com
      dois atendentes operando ao mesmo tempo). **2º consumidor:** qualquer app de operação com estado
      compartilhado (Cardápio Digital, StatusHub).
- [ ] **GAP-MA-M-03 — `AppWeeklyScheduleEditor` não edita VALOR por faixa. (baixa)**
      Hoje liga/desliga o dia e define início/fim; não há como dizer *o que* a faixa é. Só vira
      prioridade se o app precisar editar a grade além da **exceção do dia** — no design do Minha Arena
      o planejamento semanal mora no portal, de propósito (pintar matriz no celular é pior em qualquer
      desenho).

### ENTREGUE — GAP-MA-M-01: a grade só sabia negar, não dizer o que a faixa é (14/ago/2026, 2.110.0)

`AppTimeGridScheduler` tinha **uma** camada de fundo, e ela só negava (`ScheduleBlockVariant =
{ OffHours, Block }`, duas variantes da mesma frase). Entrou a camada de **destinação**: `layers:
List<ScheduleLayer>` + `layerLegend: ScheduleLayerLegend` (últimos params, com default), o componente
`ScheduleLegend`, e a lógica pura `resolveLayerStyle`/`layerLegendEntries`/`layerAtMinute`/
`flattenLayers`/`layerRange`/`indistinguishableLayerKinds` (+ `clipToWindow` em `CalendarLayout`),
com os tipos `LayerTone`/`LayerPattern`/`ScheduleLayerStyle`/`ResolvedLayerStyle`. Detalhe e razões no
CHANGELOG 2.110.0 e na skill `kmplib-catalog`. `CalendarLayersTest` (33); controle negativo trocando
"a última vence" por "a primeira vence": 3 falham.

**Espelhamento com a weblib (`GAP-MA-W-01`): a API foi ACORDADA na mesma rodada**, contra o
`src/calendar/layers.ts` que o `lib-web` escreveu — nomes (`ScheduleLayer`, `ScheduleLayerStyle`,
`ScheduleLayerLegend`, `ResolvedLayerStyle`, `LayerTone`, `LayerPattern`, `resolveLayerStyle`,
`layerLegendEntries`, `layerAtMinute`, `layerRange`, `ScheduleLegend`), escada de resolução (faixa →
legenda → default), regra de sobreposição (a última vence), ordem da legenda (vocabulário declarado, e
não o que caiu na grade hoje) e as opacidades (fill 12 / ink 26; swatch 22 / 62) são os mesmos.
Diferenças, todas registradas na nota do backlog da weblib:

- **De plataforma (não é escolha):** `flattenLayers` existe só no mobile — no DOM a faixa de cima cobre
  a de baixo, no Compose duas superfícies translúcidas **somam** opacidade e o trecho comum sairia
  manchado. A **regra** é a mesma; muda o mecanismo. Idem `clipToWindow` (o `Box` do Compose não
  recorta o que transborda).
- **Extra do mobile, oferecido como paridade:** `indistinguishableLayerKinds` (acusa tom+textura
  iguais). Aditivo, não muda renderização.
- **Idioma:** `kind` antes de `resourceId` no construtor (obrigatório antes de opcional; construção é
  nomeada) e `layerToneColor` resolvendo por token do tema onde o web usa hex fixo — no mobile os
  tokens semânticos são o padrão-ouro e já existem.

Pendências abertas por este item (nenhuma bloqueia):

- [ ] **GAP-MA-M-01-EDIT — a lib EXIBE destinação, não edita.** Pintar a matriz recurso × faixa é o
      `GAP-MA-W-02` (portal) e o `GAP-MA-M-03` (app); o design do Minha Arena mantém o planejamento
      no portal de propósito.
- [ ] **GAP-MA-M-01-VISUAL — validação visual pendente.** A lib mobile não tem teste de UI (decisão
      jun/2026), então a aparência das 4 texturas e da legenda só se confirma rodando o app —
      `assembleDebug` é da máquina do fundador.

### ENTREGUE — GAP-KM-QUOTA-PARSE-01: o 402 do backend próprio não abria o paywall (11/ago/2026, 2.106.0)

`parseQuotaExceeded` cobria o envelope canônico do admin-api (`error.details`) e o payload direto (o
objeto raiz **é** o `details`), mas **não** o `details` no **topo** do corpo — que é o formato do
`ErrorResponse` da **backlib**, ou seja, o de **todo backend próprio do ecossistema**
(`ErrorHandlingPlugin` serializa `AppException.details` ali). Exposto pelo backend novo do **Acervo**.

O estrago não era barrar demais, era **deixar de vender**: o 402 virava `DomainResult.Error(402)` em
vez de `DomainResult.Quota`; o item seguia bloqueado (isso vem do código HTTP) e o payload de paywall
(`feature`/`limite`/`contagem`/`upgradeUrl`) se perdia — o app dizia "não pode" sem dizer "assine para
poder". **Correção aditiva:** os três formatos viraram candidatos com precedência documentada no KDoc
(envelope → topo → direto), vencendo o **primeiro completo**. `EntitlementModelTest` 17 → **21**
(controle negativo: 2 dos 4 novos falham sem a correção).

Pendências que este item deixa à vista (nenhuma bloqueia):

- [ ] **GAP-KM-QUOTA-CODE — o parse não olha o `code` do erro.** Hoje um 402/429 com
      `feature`/`limite`/`contagem` no corpo vira `QuotaExceeded` **independente** do `code`
      (`QUOTA_EXCEEDED`, `RATE_LIMITED`, outro). Na prática nenhum backend do ecossistema emite esse
      trio fora do paywall, e exigir o `code` reintroduziria o defeito acima em qualquer backend que
      o escreva diferente. Reabrir só se algum produto precisar distinguir **cota de plano** de
      **rate-limit** pelo corpo — a distinção segura hoje é o status (402 × 429), no chamador.
- [ ] **GAP-KM-QUOTA-CONTRACT — três formatos de 402 no ecossistema é dívida de contrato, não
      feature.** A lib os aceita para não perder receita, mas o certo é os backends convergirem para
      **um** (o `ErrorResponse` da backlib, já que é o que o plugin padrão emite). Enquanto isso, o
      parser tolerante fica; quando convergirem, os outros dois viram retrocompat declarada.

### GAPS — security-review do **Confere QR** (11/ago/2026; auditoria do MANIFESTO MESCLADO de um build real)

> Três achados foram **entregues na 2.105.0** (abaixo). O quarto — o mais caro — está **registrado e
> NÃO começado** por decisão explícita: mexe em todos os consumidores e merece rodada dedicada.

- [ ] **GAP-KL-M-FIREBASE-OPTIONAL-01 — Firebase/RevenueCat/biometria são `api()` para TODO consumidor;
      modularizar como opcionais. (P1 — NÃO COMEÇAR de carona em outra demanda.)**
      **Diagnóstico medido**, não suposto: o security-review leu o **manifesto mesclado** de um app
      "arquétipo A, 100% offline, sem Firebase" (Confere QR) e encontrou embarcados **Firebase
      Analytics (`AppMeasurement`)**, **Firebase Auth (com 2 Activities exportadas)**, **Storage**,
      **RemoteConfig**, **FCM**, **dois SDKs de billing**, **biometria** — e as permissões
      `com.google.android.gms.permission.AD_ID`, `com.android.vending.BILLING`,
      `POST_NOTIFICATIONS`, `WAKE_LOCK`, `c2dm.permission.RECEIVE`, `USE_BIOMETRIC`,
      `RECEIVE_BOOT_COMPLETED`.
      **Causa-raiz:** `library/build.gradle.kts:305` e vizinhos expõem esses SDKs como **`api()`** —
      o consumidor não escolhe. O caso mais indefensável é o **`firebase-analytics`**: **nenhum produto
      da casa usa Analytics** (a decisão de observabilidade é GlitchTip, `observability`/`CrashReporter`
      desde a 2.75.0); ele entrou como "base para Auth/Config" e ficou.
      **Impacto (por que não é cosmético):** (1) a **ficha de Data Safety da Play fica inconsistente** —
      o app declara "não coleta nada" com `AD_ID` e AppMeasurement no binário; (2) a coleta **liga
      sozinha** no dia em que alguém adicionar um `google-services.json` ao projeto, sem uma linha de
      código nova; (3) 2 Activities **exportadas** de Auth num app que não tem login; (4) tamanho e
      superfície de ataque em ~60 apps offline.
      **Escopo esperado da rodada dedicada:** submódulos opcionais (ou `compileOnly`/`implementation` +
      wiring por `expect/actual` de fábrica) para `firebase-auth`, `firebase-storage`,
      `firebase-config`, FCM, RevenueCat e biometria; **remoção** do `firebase-analytics`; plano de
      migração por consumidor (quem usa o quê está no `AppConfig` de cada app) e nota em
      `BREAKING_CHANGES.md`. **Precisa de autorização nominal do fundador** para propagar aos apps.

- [ ] **GAP-KL-M-CRASH-PII-REDACT-01 — `beforeSend` no `SentryCrashReporter` para redigir BR Code/chave
      Pix. (P3 — avaliado e DEIXADO DE FORA da 2.105.0, de propósito.)**
      A ideia: descartar/redigir evento cujo texto casa com padrão de BR Code ou chave Pix antes de sair
      do aparelho para o GlitchTip. **Por que não entrou agora:** (a) o `beforeSend` teria de varrer
      `message`, `exception.values[].value`, breadcrumbs, tags e extras — o modelo de evento do
      `sentry-kotlin-multiplatform` **difere entre Android e Cocoa**, e o lado iOS **não compila em
      Linux**, então entraria como código não validado no caminho de observabilidade de **todos** os
      apps; (b) cobertura parcial de um filtro de PII é **pior que nenhuma**, porque cria falsa
      garantia — a disciplina que funciona hoje é redigir **no ponto de chamada** (é o que o
      `PaymentAlertReporter` faz desde a 2.82.0, com redator próprio e testado); (c) o Confere QR não
      envia dado do cofre em nenhuma chamada de reporte — o risco é hipotético, vindo de
      `exception.message` de terceiros. **Quando fazer:** junto de uma rodada de `observability` (bump
      do SDK KMP), reusando o redator do `monetization/alert` como núcleo puro compartilhado.

- [x] **PRIVACIDADE DO DADO LOCAL — ENTREGUE na 2.105.0** (três achados do mesmo review):
      - **(1) [CRÍTICO] iOS: banco de sync ia para o backup do iCloud.**
        `createSyncDatabase(name, excludeFromBackup = false)`; no iOS o banco vive em
        `Library/Application Support/kmplib_databases/<name>/` e é o **diretório** que recebe
        `NSURLIsExcludedFromBackupKey` (cobre `-wal`/`-shm`, que é o que se esquece). Caminho **não**
        depende do flag ⇒ ligar/desligar não perde o banco; banco antigo é **adotado** e, se o
        movimento falhar, a lib abre no local antigo (nunca começa vazia). **Default `false`** —
        decisão de produto: a maioria dos apps quer restaurar no aparelho novo. No **Android** o flag
        não muda caminho (já é privado) mas a lib **avisa alto** quando o manifesto ainda permite Auto
        Backup, com o snippet de `dataExtractionRules` no KDoc.
      - **(2) [MÉDIO] arquivo compartilhado ficava no disco para sempre.**
        `ShareHandler.clearSharedFiles(olderThanMillis = 1 h)` (corpo default) + purga por idade antes
        de cada `shareFile` + `completionWithItemsHandler` no iOS. **Não** se apaga ao disparar o
        chooser: o `ACTION_SEND` é assíncrono e o receptor lê depois — isso quebraria o share.
      - **(3) [BAIXO] `FilePicker` lia o arquivo inteiro antes de qualquer teto.**
        `rememberFilePicker(mimeTypes, maxBytes, onResult: (FilePickResult) -> Unit)` com desfecho
        tipado; recusa pelo tamanho declarado e, sem essa informação, leitura **com teto** abortada ao
        estourar. `maxBytes <= 0` cai em 25 MiB — "sem limite" não é opção.
      **Pendente:** os `actual` iOS não compilam em Linux (validação no Mac). **Migrar:** Confere QR
      (`excludeFromBackup = true` + `clearSharedFiles()` no bootstrap + `allowBackup="false"`).

### GAPS — Onda 0 do "Diária Certa · Quintal Certo" (11/ago/2026 — app KMP, kmplib 2.103.0, 2 flavors)
> Fichas de origem (com API proposta e telas afetadas):
> `/srv/CodeCacto/8-Sistemas-Portal-App/DiariaCerta/docs/design/gaps-de-lib.md`.
> **Todos conferidos no fonte da lib** antes de entrar aqui — não são suposições. **Registro apenas:
> nada implementado, nada versionado, nada publicado nesta rodada.**

- [ ] **GAP-DC-M-01 — `buildBrCode` no módulo `pix` (MONTAR o payload, não só interpretar).
      Prioridade ALTA.** Verificado: o `pix` (2.102.0) tem `parseBrCode`, `PixIdentity`, `comparePix`
      e `PixCrc.sign(payloadWithoutCrc)`, mas **não tem construtor de BR Code** — o próprio KDoc do
      `PixCrc` descreve `sign` como "é como um app geraria BR Code", ou seja, hoje cada app monta os
      TLVs do EMV MPM à mão. É exatamente o código que produz QR que *parece* certo e **nenhum banco
      lê**: contador de caracteres por faixa de versão, GUI `br.gov.bcb.pix` com caixa errada, campo
      `26` aninhado malformado, CRC calculado sobre o recorte errado. Nada disso falha no build nem em
      lint — falha no balcão, na frente da cliente.
      **API proposta** (`br.com.codecacto.kmplib.pix`, commonMain puro): `data class BrCodeInput(key,
      merchantName, merchantCity, amount: String? = null, txid: String? = null, description: String?
      = null)` → `fun buildBrCode(input): BrCodeBuildResult` (+ `buildBrCodeOrNull`), com
      `sealed interface BrCodeBuildResult { Success(payload, brCode) | Invalid(field: BrCodeField,
      reason) }`.
      **Requisitos inegociáveis:**
      1. **Round-trip provado com o parser que já existe:** `parseBrCode(buildBrCode(x).payload)`
         devolve `Pix` com os mesmos campos. O teste é barato e fecha o ciclo dentro da própria lib.
      2. **Entrada inválida é ESTADO DE PRODUTO (`Invalid(field, reason)`), nunca exceção** — a
         profissional pode ter digitado a chave errada, e a tela precisa dizer **qual campo**.
      3. **`amount` como string decimal canônica** (`"250.00"`), nunca `Double` (regra da casa).
      4. Sanitização de `merchantName`/`merchantCity` (acento/tamanho) pela mesma regra do par web.
      5. **Funciona offline** (é aritmética).
      6. **PARIDADE BYTE-A-BYTE COM O MÓDULO `pix` DA WEBLIB** (que ainda será criado — GAP-DC-W-02),
         via **vetores de teste compartilhados**, como já se fez no módulo `qr` (2.103.0). Dois
         geradores independentes para o mesmo pagamento é a receita de "no Android o QR lê e na web
         não", e ninguém descobre pela suíte.
      **Consumo:** Onda 3 do Diária Certa. **Reuso:** qualquer app do portfólio que exiba Pix próprio.

- [ ] **GAP-DC-M-04 — canal de checkout alternativo no `PaywallScreen`. Prioridade ALTA.** Verificado
      no fonte: `PaywallAction` tem **exatamente 8** valores (`SelectPlan`, `Restore`, `Privacy`,
      `Terms`, `OpenDeveloper`, `ManageSubscription`, `Back`, `DismissError`) — **nenhum** abre canal
      externo — e o `PaywallScreen` **não expõe slot de conteúdo**. Consequência: todo app que vende
      por loja **e** por Pix no web improvisa um botão **fora** do paywall canônico, e ao sair de lá
      perde três coisas de uma vez: o layout, o **disclosure legal de auto-renovação** (exigência
      Apple/Google) e o `PaymentAlertReporter` (erro no caminho do dinheiro deixa de chegar ao
      Discord).
      **Proposta aditiva e retrocompatível:** valor novo `PaywallAction.AlternativeCheckout` + campo
      `alternativeCheckout: PaywallAlternativeCheckout? = null` no `PaywallState` (default `null` ⇒
      nada muda para quem já usa), com `PaywallAlternativeCheckout(label, description, icon:
      ImageVector? = null)` e os defaults correspondentes em `PaywallTexts`. Render: bloco logo abaixo
      do CTA principal e **antes** de "Restaurar compra" — é alternativa de pagamento, não item de
      rodapé.
      **O ponto que precisa nascer NA LIB, não em cada app:** a **regra de conformidade de loja**
      (ocultar no iOS por padrão — `showOnIos = false` — ou exibir sem link, conforme a política
      vigente). Deixar essa decisão a cargo de cada app é convite a **reprovação de review na App
      Store**, e é o tipo de risco que a fundação existe para carregar uma vez só.
      **Consumo:** Onda 4 do Diária Certa. **Reuso imediato:** Cardápio Digital, Meu Barbeiro,
      LocaSys, Influencer (todos vendem por loja **e** por Asaas/Pix no web).

- [ ] **GAP-DC-M-05 — `AppDateRangePicker` (intervalo de datas). Prioridade MÉDIA.** Verificado: a lib
      tem `AppDatePicker` (data única) e `AppDayTimePicker` (hora de faixa, com `DayTimeRole`/24:00),
      e **nenhum seletor de intervalo de datas**. É **assimetria pura** com a weblib, que tem
      `DateRangePicker` desde a 0.32.0 — não é feature nova, é paridade em falta. Precisa de todo app
      com filtro de período (padrão da casa: **Dia · Semana · Mês · Personalizado**) e de todo app que
      bloqueie um intervalo (folga/férias/manutenção).
      **API proposta:** `AppDateRangePicker(value: ClosedRange<LocalDate>?, onValueChange, modifier,
      label = null, minDate = null, maxDate = null, enabled = true, clearable = true, formatDate:
      (LocalDate) -> String = ::formatDateBr, texts = DateRangePickerTexts())`.
      **Requisitos:** exibe **dd/MM/yyyy**, nunca ISO (é a memória `date-format-br-padrao`, e o
      `AppDatePicker` já tropeçou nisso) · o 2º toque define o fim, com destaque visual do intervalo ·
      **fim < início TROCA os dois** em vez de dar erro (o usuário quis um intervalo, e obrigá-lo a
      recomeçar por causa da ordem é atrito puro) · alvos ≥48dp.

- [x] **GAP-DC-M-07 — `OwnAuthTexts` não é traduzível: mensagens de erro do servidor chegam em pt-BR
      fixo. Prioridade MÉDIA.** **ATENDIDO na 2.219.0 por uma terceira via:** a lib traz as próprias traduções (`loadOwnAuthTexts()`), e `OwnAuthConfig(texts = null)` (default) as lê no idioma da tela a cada erro — o app não passa nada. O tipo continua exposto em `OwnAuthException` para quem quiser mapear. Verificado em `auth/OwnAuthConfig.kt:76-104`: `OwnAuthTexts` é uma
      `data class` de `String` com defaults pt-BR (`invalidCredentials`, `emailAlreadyInUse`,
      `weakPassword`, `tooManyRequests`, `network`, `sessionExpired`, `socialRejected`, `server:
      (Int) -> String`…). Como **mobile segue o idioma do DISPOSITIVO** (regra da casa) e a casca
      nasce com 4 idiomas, um aparelho em espanhol recebe "E-mail ou senha incorretos." — no fluxo de
      **login**, que é a primeira tela do app. **Não é contornável no app** sem duplicar o mapeamento
      inteiro (o app teria de reimplementar a tradução de todo código HTTP para reescrever o texto).
      **É furo de i18n na fundação**, não no consumidor.
      **Duas saídas possíveis, a segunda é a preferida:**
      (a) aceitar `StringResource` (compose-resources) além de `String` — resolve, mas amarra a lib
          aos recursos do app e complica uso fora de composição;
      (b) **expor o erro TIPADO** e deixar o app traduzir: o `OwnAuthException` já é tipado
          internamente (`InvalidCredentials`/`EmailAlreadyInUse`/`WeakPassword`/`InvalidResetToken`/
          `TooManyRequests`/`Network`/`Server`), então o que falta é **não achatar o tipo em `String`**
          na fronteira pública — mesmo movimento que a 2.90.0 fez no `PurchaseErrorCode`
          (`userMessage(texts)` com texto injetável por código), e que já provou funcionar.
      **Ressalva a preservar:** onde o servidor manda `message`, ela tem prioridade hoje **de
      propósito** (o backend sabe o mínimo real da senha, p. ex.). Se o erro virar tipado, a mensagem
      do servidor precisa continuar acessível — traduzir por cima dela perderia informação.

- [ ] **GAP-DC-M-08 — `DomainApiClient` só preserva o corpo da resposta no 402: o `code` de negócio
      dos demais 4xx é descartado. Prioridade MÉDIA.** Verificado em
      `sync/rest/DomainApiClient.kt:221-233` (`classify`): **só o 402** lê `bodyAsText()` (para extrair
      `QuotaExceeded`); 401, 429 e todo o resto viram `DomainResult.Error(status, texts.<genérico>)` —
      o corpo é **descartado sem ser lido**. No Diária Certa o backend devolve **409** com o código
      `VERTICAL_IMMUTABLE` **no corpo**, e o app teve de ramificar pelo **status HTTP**, sem acesso ao
      código. Funciona hoje só porque aquele 409 tem causa única; **não escala** para qualquer rota
      com mais de um tipo de conflito (o app passaria a exibir a mesma mensagem genérica para causas
      diferentes, ou a adivinhar pelo texto — que é localizado).
      **Proposta:** preservar o corpo de erro (ou ao menos o `code`) para **toda a faixa 4xx** —
      p. ex. `DomainResult.Error(code, message, apiCode: String? = null, body: String? = null)`,
      **aditivo** (campos novos com default, ninguém quebra). O 402 mantém a semântica de Paywall
      intacta. Cuidado a registrar na implementação: corpo de erro pode ser grande ou não-JSON —
      leitura tolerante e truncada, `runCatching` como já se faz no 402, e **nada de logar o corpo
      cru** (pode carregar PII).

- [x] **GAP-DC-M-02 — DESCARTADA: badge no `AppBottomNavBar` JÁ EXISTE.** Verificado no fonte:
      `BottomNavItem(icon, label, route, badge: Int? = null)` e o componente renderiza via `BadgedBox`
      + `AppBadge`. Registrado aqui para **ninguém reabrir**. **Ressalva real, menor:** o badge é
      **numérico** (`Int?`) — não há badge-ponto sem número. Só vira item de backlog se aparecer
      consumidor pedindo o ponto; hoje não há.

- [x] **GAP-DC-M-03 — REBAIXADA a prioridade BAIXA (parcial, não bloqueante): recibo como PNG.**
      Verificado: `generateReciboPdf` + `PdfRasterizer.renderPdfPagesToImages` (real em Android **e**
      iOS) **já entregam PNG hoje** — o caminho existe, ainda que passando pelo PDF. O que de fato
      falta é um **card de compartilhamento dedicado ao recibo**: o `ShareCardSpec` atual
      (`ui/share`) é **devocional** (`quote`/`reference`/`brand`) e não comporta emitente/pagador/
      valor/assinatura. Continua desejável (o layout já está congelado em `ReciboPdfLayout.kt` e é
      compartilhável entre PDF e imagem), mas **não bloqueia** nenhum MVP.

### DEFEITOS DA `casca-mobile` — dono: **casca**, registrado aqui por não haver backlog na casca
> Achados ao fazer nascer o "Diária Certa · Quintal Certo" (11/ago/2026) e **confirmados no fonte da
> `/srv/CodeCacto/Cascas/casca-mobile`**. Estão neste arquivo apenas porque a casca não tem
> `docs/backlog.md` — a correção é lá, não na kmplib (salvo o item 6, que é dos dois lados).
> **Defeito na casca vira defeito em N apps**: cada um destes nasce de novo em todo projeto novo.

- [ ] **CASCA-M-01 — `ProvideIsCompact` NÃO está no `App.kt`: `LocalIsCompact` fica sempre `true`.
      Prioridade ALTA.** Confirmado por varredura: **nenhuma** ocorrência de `ProvideIsCompact` nem de
      `LocalIsCompact` em `composeApp/src`. Sem o provider, o `CompositionLocal` serve o default e o
      app **nunca** entra no ramo expandido — o layout de tablet/desktop simplesmente não acontece.
      **É o pior tipo de defeito de casca:** compila, passa em lint, passa em teste, e **mente que é
      responsivo**. Não há erro em lugar nenhum; só uma tela que nunca se adapta, invisível até
      alguém abrir num tablet. E como a skill `compose-mvi` manda decidir layout por `LocalIsCompact`,
      todo app novo escreve `if (isCompact)` que nunca é falso. **Correção:** envolver o conteúdo do
      `App.kt` com `ProvideIsCompact { ... }` dentro do `AppTheme`.

- [ ] **CASCA-M-02 — sem `composeResources`: todo app novo nasce sem i18n, com o mau exemplo à vista.**
      Confirmado: não existe `composeApp/src/commonMain/composeResources` (só artefatos em `build/`), e
      as strings do template estão **hardcoded em Kotlin** — apesar de o próprio `CLAUDE.md` da casca
      exigir `Res.string.*`. Casca que contradiz a própria regra ensina o contrário do padrão: o dev
      copia o que está na frente dele. **Correção:** trazer `composeResources/values/strings.xml` (+
      `values-en`, `values-es`, `values-pt-rPT`, os 4 idiomas da casa) com as strings do template já
      migradas — e **mobile segue o idioma do dispositivo**, sem seletor in-app.

- [ ] **CASCA-M-03 — sem modal de confirmação de saída.** O baseline da casa pede confirmação ao sair
      (memória `logout-confirm-modal-padrao`), e nem a casca nem a kmplib trazem o modal pronto — só o
      `ConfirmationDialog` genérico. **Correção (na casca):** cablar o `ConfirmationDialog` no fluxo de
      logout do template, com os textos no `composeResources` do CASCA-M-02.

- [ ] **CASCA-M-04 — sem `testOptions { unitTests { isReturnDefaultValues = true } }`.** Confirmado:
      `composeApp/build.gradle.kts` não tem `testOptions`. Qualquer teste que toque `AppLogger` →
      `android.util.Log` quebra com `RuntimeException: Method d in android.util.Log not mocked`.
      Vários projetos já adicionaram isso **à mão**, um a um — sinal claro de defeito de origem.
      **Correção:** o bloco entra no `android { }` da casca.

- [ ] **CASCA-M-05 — `LoginViewModel`/`RegisterViewModel` com pt-BR hardcoded, incluindo "Senha
      fraca".** Confirmado:
      `composeApp/src/commonMain/kotlin/br/com/codecacto/casca/features/auth/RegisterViewModel.kt:53`
      → `setState { copy(passwordError = "Senha fraca") }`. Duas violações no mesmo literal: (a) texto
      fixo em pt-BR num app que deve seguir o idioma do aparelho (CASCA-M-02); (b) **"Senha fraca" é
      mensagem que a própria kmplib documenta como proibida** — o KDoc de `OwnAuthTexts.weakPassword`
      diz, com todas as letras, que ela *"não diz a ninguém o que corrigir"*, e por isso o default da
      lib é "A senha não atende aos requisitos mínimos.". A casca contradiz a lib que ela consome.
      **Correção:** usar `PasswordValidator.errorMessage(password, rules)` (que diz o mínimo real) e
      as strings do `composeResources`.

- [x] **CASCA-M-06 (lado da kmplib feito: padrão 8 no ramo `proxima/subtopbar-titulo`; o login não muda) — divergência de senha mínima: kmplib valida 6, `backlib-auth-local` exige 8.**
      Confirmado nos dois lados: `PasswordValidator.DEFAULT_MIN_LENGTH = 6`
      (`validation/PasswordValidator.kt:62`) × `AuthLocalConfig.minPasswordLength: Int = 8`
      (default; `require(minPasswordLength >= 6)`, ou seja, é configurável mas ninguém configura).
      Resultado em **todo app own-auth nascido da casca**: a tela aceita 7 caracteres, o servidor
      responde **422**, o app mapeia para `WeakPassword` e exibe uma mensagem genérica — a pessoa
      **não descobre que o problema é o tamanho**, porque a tela acabou de dizer que estava bom. É
      falha de cadastro no primeiro contato com o produto.
      **Onde resolver:** ver a recomendação no handoff — resumo: **alinhar o default da kmplib a 8**
      (a fronteira mais restritiva ganha), manter a backlib como está, e a casca passar a exibir a
      mensagem do `PasswordValidator` com o mínimo real. Enquanto não for feito, documentar em
      destaque no KDoc do `PasswordValidator` que **o backend own-auth exige 8**.

> Registrados em 09/out/2026 a partir do bootstrap do Vitalis (só registro — correção é na casca):

- [ ] **CASCA-M-07 — o rename do bootstrap não troca o `APP_DISPLAY_NAME`.** `Cascas/scripts/rename-package.py` (o que o
      `bootstrap.sh` roda) ajusta `PRODUCT_NAME` e `PRODUCT_BUNDLE_IDENTIFIER` no `iosApp/Configuration/Config.xcconfig`,
      mas não o `APP_DISPLAY_NAME` — que é de onde o `Info.plist` lê o `CFBundleDisplayName`, o nome sob o ícone. O app
      novo nasce com o nome da casca na tela de início do iPhone. O `rename-package.ps1` e o `preparar-ios.mjs` já fazem;
      falta o `.py` (e um caso no `rename-package-test.py`).
- [ ] **CASCA-M-08 — `preparar-ios.mjs` recopia o `iosApp.xcodeproj` (e o scheme) a cada execução.** O passo 1 pula o
      que o projeto já tem, MENOS o `iosApp.xcodeproj` (`item !== 'iosApp.xcodeproj'`): rodar o script de novo num app
      já preparado sobrescreve o projeto Xcode e o scheme compartilhado — perde target, pacote SPM e assinatura que o
      projeto acrescentou. Correção: copiar o `.xcodeproj` só quando ele não existe (ou com `--force` explícito) e
      reaplicar apenas os campos que o script gerencia (nome do `.app` no `project.pbxproj`).
- [ ] **CASCA-M-09 — `wear-molde` entra em todo app que nasce da casca.** O `settings.gradle.kts` da casca faz
      `include(":wear-molde")` incondicional: todo projeto novo carrega um módulo Wear OS que só o app com relógio usa
      (mais um módulo para compilar, sincronizar e manter). Correção: o molde fica na casca, mas o `include` vira opt-in
      (propriedade `casca.wear=true` no `gradle.properties`, ou o bootstrap remove o `include` quando o projeto não tem
      relógio — e o `docs/MOLDE-RELOGIO.md` explica como ligar).

### GAPS — design do produto "Acervo" (ux-designer, 11/ago/2026, `/design` — arquétipo D, coleção
pessoal via product flavors `moedas`/`cards`)
> Levantado durante o design do MVP (`Acervo/docs/design/wireframes.md`) e revisado pelo tech-lead no
> plano técnico (`Acervo/docs/plano-tecnico.md`). Os **três primeiros** (UI) têm contorno viável com
> componentes existentes e não bloqueiam o dev-mobile. O **quarto** (`GAP-AC-M-PHOTOOUTBOX-01`,
> acrescentado pelo tech-lead) **é bloqueante**: não é falta de componente, é perda de dado do usuário.

- [ ] **GAP-KM-UI-RADIOCARD-01 — 3º consumidor real confirmado (cartão de opção selecionável).** O
      gap já registrado abaixo (Desparasite-se, 2º consumidor) é exatamente a peça que falta na tela
      mais crítica do Acervo: **escolha de variante de carta** (Normal/Reverse Holo/Holo/1st
      Edition/Shadowless/Promo — até 6 opções verticais com descrição, onde a UI precisa deixar
      inequívoco que trocar a seleção troca de ITEM DE COLEÇÃO, não só de rótulo — RF-C02 do PRD) e,
      secundariamente, escolha de serviço de encapsulamento/grading (PCGS/NGC, PSA/BGS/CGC). Hoje
      `SegmentedControl` (kmplib) não serve bem a >3-4 opções curtas nem a opção com descrição/badge, e
      `AppMultiSelect` é multisseleção — nenhum dos dois comunica "seleção única com consequência de
      domínio" com a força que a tela exige. **A weblib já tem o par exato** (`RadioGroup`
      `variant="card"`, `/menu` `OptionGroup`) — este é um gap de paridade mobile↔web, não invenção.
      Com 3 consumidores reais (Desparasite-se + Acervo × 2 telas), confirma o limiar de ≥2 da
      `lib-evolution`; recomendo priorizar. **Enquanto não é promovido:** dev-mobile compõe
      `Card`+`RadioButton`/toggle manual com `role=radiogroup`/roving focus à mão, replicando a a11y
      descrita no gap original. Ver `Acervo/docs/design/wireframes.md` §"Cadastro de item — cards"
      (escolha de variante) e §"Conservação — moedas" (encapsulamento).
- [ ] **GAP-AC-M-LABELEDPHOTO-01 — falta um campo de foto obrigatória ROTULADA (par fixo).** O
      `ImagePicker` da lib captura/seleciona 1 imagem, mas não tem uma variante para o padrão "duas (ou
      mais) fotos com rótulo semântico fixo + indicador de obrigatoriedade + estado de erro", que hoje
      cada tela compõe à mão (`Text` do rótulo + `ImagePicker` + helper de validação, repetido por
      slot). Caso motivador: cadastro de moeda exige **Anverso** e **Reverso** como campos distintos e
      nomeados (RF-M02 do PRD — nunca "foto 1/foto 2"), ambos obrigatórios para salvar; o mesmo padrão
      se repete em qualquer domínio de documento com frente/verso (RG, carteira, comprovante) ou
      antes/depois de serviço. **Proposta de API:** `LabeledPhotoField(label: String, value:
      ImageResult?, onPick: () -> Unit, required: Boolean = false, error: String? = null, modifier)` —
      ou, minimamente invasivo, um `label`/`required`/`error` opcional no `ImagePicker` existente.
      **Quem precisa:** Acervo (`moedas`, 2 slots por item — é o hard-requirement da tela mais crítica
      do MVP). **Enquanto não é promovido:** dev-mobile compõe `Text`+`ImagePicker`+validação local
      (2 instâncias lado a lado/empilhadas). Ver `Acervo/docs/design/wireframes.md`
      §"Fotos anverso/reverso — MOEDAS".
- [ ] **GAP-AC-M-GRIDCHECKLIST-01 — falta uma variante em GRADE do `ChecklistItem`.** O
      `ChecklistItem` (2.88.0) é *row-oriented* (lista vertical, 1 alvo de toque por linha) — ótimo
      para o checklist de série de moedas (peça sem foto no catálogo, só nome). Mas o checklist de set
      de cards (RF-C07/C08 do PRD) é uma **grade de imagens** (a carta tem capa visual, e cada célula
      pode ter mais de um sub-estado porque variante conta separado — normal "Tenho", reverse holo
      "Falta" na mesma carta) — não existe hoje um tile de grade que combine imagem + selo de
      status(es) com a mesma semântica de acessibilidade (`stateDescription`, alvo mínimo) do
      `ChecklistItem`. Padrão reusável além de cards: álbum de figurinhas, checklist de guarda-roupa
      por foto, inventário fotográfico com meta de conclusão. **Quem precisa:** Acervo (`cards`, tela
      "Detalhe do set / Checklist"). **Enquanto não é promovido:** dev-mobile compõe `DensityGrid` +
      `StatusBadge` por célula, sem a a11y unificada. Ver `Acervo/docs/design/wireframes.md`
      §"Detalhe do set / Checklist — CARDS".

- [x] **GAP-AC-M-PHOTOOUTBOX-01 — ENTREGUE na 2.104.0** (`RestUploadOutbox` + `core/storage/BlobStore`).
      Os 4 pontos do escopo, mais o que a implementação exigiu por honestidade:
      - **(1) bytes persistidos:** `BlobStore` (expect/actual) — Android `filesDir` (**não** `cacheDir`,
        que o sistema apaga), iOS `Application Support` (**não** `Caches` nem `Documents`), escrita
        atômica, id inválido **recusado** (sanitizar faria duas fotos virarem um arquivo só).
      - **(2) participante do ciclo:** `RestUploadOutbox : RestCrudSyncParticipant` — registre **depois**
        do repositório dono e o `parentRemap` do ciclo já resolve o id no mesmo ciclo.
      - **(3) migração de id:** o upload declara `ownerEntity`/`ownerHandle`, o caminho usa `{owner}` e a
        resolução consulta remap do ciclo + espelho do dono + **remap durável**. Dono ainda local ⇒
        `WaitingOwner` (**espera, não falha**); dono inexistente ⇒ falha visível com o binário preservado.
      - **(4) estado por foto:** o MESMO `RestRowState` — porque a fila é o MESMO `synced_entity` sob a
        entidade `kmplib_upload`, o que traz de graça escopo de conta, histórico de entrega e
        drenável×recusada. **Sem migração de schema.**
      - **Além do escopo pedido:** recuo exponencial determinístico com teto de tentativas (erro visível
        em vez de girar para sempre), `observePendingCount()` ("3 fotos aguardando envio"),
        `observeForOwner` por **conjunto de handles**, `sweepOrphanBlobs()` que enxerga **todas as
        contas** (varrer só a corrente apagaria fotos de quem trocou de usuário) e
        `RestRow<PendingUpload>.toUploadItem()` para os composables existentes renderizarem a fila nova.
      - **Compatibilidade:** `RestUploadQueue` ficou `@Deprecated` (WARNING) com antes/depois no KDoc —
        MinhasHoras não quebra. `firebase/storage/UploadQueue` **não** foi depreciada (não há
        substituto para o Firebase Storage), mas a limitação passou a estar escrita.
      - **Testes:** `RestUploadOutboxTest` (23), com controle negativo da amarração de ordem.
      - **Não migrei consumidor nenhum** (é tarefa própria). Registro original abaixo.

- [x] **GAP-AC-M-PHOTOOUTBOX-01 (registro original) — fila de upload de foto PERSISTENTE, integrada ao
      `RestCrudSyncEngine`. (BLOQUEANTE para o Acervo — risco de perda de dado do usuário.)**
      Hoje `sync/rest/RestUploadQueue` e `firebase/storage/UploadQueue` são **100% em memória**
      (`MutableStateFlow<List<UploadItem>>` + `mutableMapOf<String, UploadRequest>`), e a tabela
      `synced_entity` guarda apenas `payload_json` — nenhum binário. O `RestCrudSyncEngine` também não
      conhece uploads: seus participantes (`RestCrudSyncParticipant`) só expõem `drainOutbox`/`refresh`.
      Consequência: **foto tirada offline não sobrevive ao fechamento do app.** O item sincroniza
      depois; a foto, não. Cenário real do Acervo (`moedas`): o colecionador cadastra uma moeda numa
      feira sem sinal com **anverso e reverso obrigatórios** (RF-M02), fecha o app, volta para casa — o
      registro sobe sem as fotos, e um item de coleção sem foto é um registro sem valor. Quebra RF-01,
      RF-M02 e RNF-01 ao mesmo tempo. **Escopo:** (1) persistir os bytes (arquivo no diretório do app +
      linha de fila no SQLDelight), não em memória; (2) tornar o upload um participante do ciclo de
      sync, drenado **depois** do registro dono; (3) respeitar a migração de id — a foto só sobe quando
      o item tem `serverId`, resolvido por `RestIdResolver` (mesma lição do ADR-0006 do Todos a Bordo,
      "id local → id do servidor, nunca comparar FK com `==`"); (4) expor estado por foto no mesmo
      vocabulário de `RestRowState`. **Quem precisa:** Acervo (os dois flavors) — e qualquer app
      offline-first com foto, que hoje herdaria o mesmo defeito calado. Ver
      `Acervo/docs/adr/0004-semantica-item-nao-sincronizado.md` §"Débito de fundação".

### ENTREGUE — GAP-KL-M-APIDEPS: `api()` para tudo que vaza na API pública (10/ago/2026)
> Reportado pelo **Desparasite-se**, que teve de declarar `kotlinx-datetime` no próprio build para
> conseguir nomear `MoonPhaseEvent.instant`/`dateIn(TimeZone)` — tipos que a **API pública da kmplib
> exige**. `implementation` onde a regra do Gradle manda `api` faz cada app **adivinhar a versão**, e
> versão divergente de `kotlinx-datetime` (0.7.x tornou `Instant` typealias de `kotlin.time.Instant`)
> quebra o R8 **só no release** — o próprio build da lib já documentava esse sintoma no bloco do
> RevenueCat.

- [x] **Varredura completa da API pública + `api()` nos 10 artefatos que vazavam. ENTREGUE na 2.101.0.**
      - **Entregue (`build.gradle.kts`, zero `.kt` tocado):** `kotlinx-datetime`,
        `kotlinx-coroutines-core`, `kotlinx-serialization-json`, `ktor-client-core`,
        `lifecycle-viewmodel` (supertipo de `BaseViewModel`), `compose.ui`, `compose.foundation`,
        `compose.material3`, `compose.components.resources` → `api()`; e **`androidx.fragment`**
        declarada pela primeira vez (`FragmentActivity` em `KmpLib.setActivity` chegava só por acaso,
        transitivamente via `api(firebase-auth-android)` → `play-services-base` — um projeto own-auth
        sem Firebase não conseguia nomeá-lo).
      - **Decisão registrada:** as deps de uso **interno auditado** ficam `implementation` de
        propósito, com o motivo escrito no build — Firebase GitLive e RevenueCat (impls `internal`/
        `private`; é o que permite consumir a lib sem falar Firebase), Sentry KMP (`CrashReporter` é
        neutra ao fornecedor), `sqldelight-coroutines`, os plugins Ktor de logging/negotiation
        (`HttpLogLevel` é enum próprio), `uiToolingPreview` (os 28 `@Preview` são `private`) e
        `materialIconsExtended` (a lib usa **valores** `Icons.*`, nunca um **tipo** do artefato).
      - **Prova:** `metadataApiElements` do módulo publicado foi de **6 → 15** dependências; no POM do
        `kmplib-android` as coordenadas saíram de `runtime` para **`compile`**.
      - **Compatibilidade:** puramente **aditiva** — quem já declarava fica redundante e pode remover
        a linha (Desparasite-se: `kotlinx-datetime`). Nenhuma migração obrigatória, sem aviso crítico.

### ENTREGUE — GAP-HR-M-02 / GAP-HR-M-03 (Hora do Remédio) + RF-12 (Desparasite-se): ações na notificação (10/ago/2026)
> Dois consumidores no mesmo domínio (lembrete de dose) pedindo a mesma coisa por escrito: botão na
> própria notificação. A lib montava o `NotificationCompat.Builder` **sem nenhum `addAction`** e não
> tinha `UNNotificationCategory` no iOS — nenhum app do ecossistema conseguia oferecer isso.

- [x] **Botões de ação (adiar + ação de domínio) na notificação local. ENTREGUE na 2.100.0.**
      - **Entregue:** `NotificationAction`/`NotificationActionKind` (+ fábricas `app`, `snooze`,
        `snoozeOptions`), `NotificationActions.setHandler(...)` (registro no `Application`, fila de
        eventos pré-handler, timeout de 8 s), `NotificationActionEvent`/`NotificationActionHandler`,
        regras puras `NotificationActionRules`; `actions` **aditivo com default** em
        `scheduleNotification`/`scheduleDailyNotification`/`showNotificationNow`; método novo
        `snoozeNotification(id, minutes)` (corpo default). Android:
        `NotificationActionReceiver` declarado no manifesto da lib + `goAsync()`; iOS: categorias
        derivadas do conjunto de ações + `NotificationActionBridge`/`installNotificationActionDelegate()`.
      - **Decisão registrada:** adiar **não cria agendamento novo** — `snoozedUntilMillis` desloca o
        disparo do MESMO id, então adiar 2× é um lembrete só e adiar um diário não mata a recorrência.
        No iOS o disparo adiado ganha requisição própria (`"<id>#snooze"`) porque lá a chave é String e
        substituir a requisição `repeats = true` custaria o lembrete do dia seguinte.
      - **Compatibilidade:** campos novos com default ⇒ registro gravado pela 2.99.0 continua legível
        (teste com o JSON literal da versão anterior).
      - **Pendência de macOS:** categorias/ações e o bridge iOS não compilam em Linux.
      - **Migração (tarefa própria, NÃO feita nesta rodada):** `Hora do Remédio` — apagar
        `DoseReminderScheduler.snooze` + `snoozeNotificationId` locais e usar `snoozeNotification`;
        `Desparasite-se` já nasce sobre a API.

### ENTREGUE — GAP-HR-M-04 / RNF-01 (Desparasite-se): lembrete local que sobrevive ao reboot (10/ago/2026)
> Gap documentado no `Hora do Remédio` (`mobile/docs/DESIGN.md`, GAP-HR-M-04) e levantado como
> **bloqueante de MVP** no PRD do `Desparasite-se` (RNF-01). Atingia TODO app do ecossistema com
> lembrete local.

- [x] **BOOT_COMPLETED + persistência dos agendamentos. ENTREGUE na 2.99.0.**
      - **Entregue:** `BootCompletedReceiver` e `RECEIVE_BOOT_COMPLETED` **declarados no manifesto da
        lib** (todo consumidor herda só bumpando); `NotificationReceiver` também passou a ser declarado
        pela lib; registro persistente (`ScheduledNotification`/`NotificationScheduleStore`,
        SharedPreferences no Android e NSUserDefaults no iOS); regra pura `NotificationRescheduling`
        (próximo disparo diário com fuso, plano pós-boot, janela de graça de 1 h, janela do teto de 64
        do iOS); `refreshScheduledNotifications()`/`scheduledNotifications()`/`canScheduleExactAlarms()`/
        `requestExactAlarmPermission()`/`openBatteryOptimizationSettings()` na interface comum, todos
        com corpo default.
      - **Corrigido junto:** `cancelAllNotifications()` não cancelava os alarmes (só dispensava a
        bandeja), contrariando o próprio KDoc.
      - **Decisão registrada:** a lib **não** declara `SCHEDULE_EXACT_ALARM`/`USE_EXACT_ALARM` —
        permissões de uso restrito não podem ser impostas a apps que nem agendam nada. Degrada para
        alarme inexato com log, e expõe o pedido de permissão para quem precisa.
      - **Pendência de macOS:** os `actual` iOS (espelho + janela de 64) não compilam em Linux.
      - **Migração:** nenhuma obrigatória. Apps com lembrete local podem trocar o contorno "reagendar
        tudo na abertura" por `refreshScheduledNotifications()`.

### ENTREGUE — cálculo lunar promovido e corrigido: módulo `astro` (10/ago/2026)
> Detectado pelo PRD do `Desparasite-se` (2º consumidor do `MoonCalculator` do `Lua Certa`).

- [x] **Efemérides lunares na fundação. ENTREGUE na 2.99.0** — módulo novo `astro`
      (`MoonCalculator`/`MoonPhase`/`PrincipalMoonPhase`/`MoonPhaseInfo`/`MoonPhaseEvent`/
      `MoonPhaseTexts`), implementando **Meeus cap. 49/47/48 + ΔT**.
      - **Por que não foi cópia:** a origem usava idade lunar por módulo do sinódico médio (erro > meio
        dia). Padrão-ouro exige o algoritmo astronômico correto quando a precisão importa — e importa,
        porque o Desparasite-se ancora 26 dias no instante da lua nova.
      - **API além do que o Lua Certa usava:** instante exato da próxima/anterior ocorrência de uma fase
        principal, N próximas ocorrências, marcos de um intervalo, e fuso explícito em toda conversão
        para data civil.
      - **Migração:** Lua Certa migrado na mesma rodada (cópia local apagada).

### GAPS — design do produto "Confere QR" (ux-designer, 11/ago/2026, `/design` — arquétipo A, conferência de QR Pix)
> Levantado durante o design do MVP (`docs/design/wireframes.md` do projeto). Depende do módulo `pix`
> (parser BR Code + comparação tipada), que está sendo construído nesta mesma janela pelo `lib-mobile`
> — **não é gap**, é dependência declarada no handoff, sequenciando o início do dev-mobile.

- [x] **GAP-KL-M-QRGEN-01 — ENTREGUE na 2.103.0 (módulo `qr`).** Encoder ISO/IEC 18004 em `commonMain`
      puro (sem dependência, sem `expect/actual`): `encodeQr`/`QrCode`/`qrCodeFits`/`QrCodeView`/
      `renderQrCodeToPng`. Verificação externa: matriz idêntica ao `node-qrcode` em 8 vetores e **27/27**
      payloads decodificados pelo `jsQR`. 64 testes. Registro original abaixo.
- [x] **GAP-KL-M-QRGEN-01 (registro original)**
      O Confere QR precisa exibir um QR Code de transferência do cofre (tela "Exportar Cofre" — QR
      escaneado por outro aparelho, sem conta/nuvem) e a kmplib não tem o componente inverso ao
      `BarcodeScannerView`: renderizar uma string como imagem de QR. A weblib já tem o par
      (`ui/QRCode` — "SVG/PNG + logo"); no mobile esse par não existe. Geração de QR é matemática pura
      (encoding roda 100% em `commonMain`, sem `expect/actual`, sem depender de câmera/permissão) —
      custo de implementação baixo, componente sai pronto para Android e iOS ao mesmo tempo.
      - **Proposta de API** (padrão de `signature/SignaturePad` — canvas `commonMain` puro):
        `@Composable fun QrCodeView(value: String, modifier: Modifier = Modifier, size: Dp = 240.dp,
        foregroundColor: Color = MaterialTheme.colorScheme.onSurface, backgroundColor: Color =
        MaterialTheme.colorScheme.surface, errorCorrectionLevel: QrErrorCorrection = QrErrorCorrection.M)`
        + helper puro testável `fun qrCodeFitsPayload(value: String, errorCorrectionLevel:
        QrErrorCorrection = QrErrorCorrection.M): Boolean` (resolve "este payload cabe num QR
        escaneável com confiança?" sem cada app recalcular capacidade por versão/correção do padrão QR
        — necessário porque um cofre com muitas plaquinhas pode não caber num único QR; ver
        `docs/design/wireframes.md` §13 do Confere QR para o comportamento de fallback para arquivo).
      - **Quem precisa:** Confere QR (tela "Exportar Cofre"). Reusável por qualquer app futuro de
        pareamento/handshake local sem conta (compartilhar configuração, convite offline).
      - **Enquanto não é promovido:** dev-mobile implementa localmente (lib de geração de QR pura
        Kotlin) e marca como candidato a promoção — não bloqueia o MVP; reportar via `/lib-audit` ou
        ao aparecer o 2º consumidor.

### ABERTO — gaps de fundação (rodada de segurança do Influencer, 28/jul/2026 — sinalização, NÃO implementar agora)
> Levantados durante a 4ª rodada de auditoria de segurança do Influencer (28/07/2026) — ver
> `Influencer/STATUS.md` §Pendências, item "[28/jul] Gaps de fundação identificados na rodada de
> segurança". Registro para quando o `lib-mobile` avaliar via `/lib-audit` ou pedido direto do
> fundador — nenhum bloqueou a rodada (o app não usa hoje a capacidade que falta; nada foi contornado
> às pressas no projeto). Confirmar ≥2 consumidores reais antes de implementar (regra do
> `lib-evolution`); nenhum item abaixo tem prioridade declarada pelo fundador.

- [ ] **GAP-KM-AUTH-RELOADUSER-01 — `IAuthRepository.reloadUser()` ausente.** Depois de uma mudança de
      estado do usuário no provedor de auth (ex.: e-mail verificado em outra aba/dispositivo, claim
      customizado sincronizado no servidor), o app não tem como forçar a releitura do usuário corrente
      sem deslogar/logar de novo — falta na interface da lib o equivalente a `FirebaseUser.reload()`.
      Caso apontado pela rodada: conferir `emailVerified` depois da confirmação do e-mail.
- [ ] **GAP-KM-UI-RADIOCARD-01 — falta um cartão de opção selecionável (radio card).** Padrão de
      seleção única entre poucas opções ricas (ícone + título + descrição, cartão inteiro clicável,
      estado selecionado visível), hoje composto à mão com `Card` + `RadioButton` soltos em vez de um
      componente dedicado com a a11y certa (`role="radiogroup"`/roving tabindex) — o par web já tem
      `PermissionMatrix`/`OptionGroup` nessa linha.
      - **Consumidor adicional (10/ago/2026, design do Desparasite-se):** tela "Configurar Âncora"
        (`1-Apps-Offline-Ads/Desparasite-se`) — 4 opções de fase da lua (nova/cheia/crescente/
        minguante), cada uma com data calculada + "faltam N dias", seleção única, cartão inteiro
        clicável. Hoje resolvido com `Card` + `RadioButton` compostos à mão (sem bloqueio), mas é
        exatamente o caso de uso do gap. Ver `Desparasite-se/docs/design/wireframes.md` tela 4.
        Confirma 2º consumidor real (regra de ≥2 antes de implementar, skill `lib-evolution`).
- [ ] **GAP-KM-UI-EMPTYSTATE-COMPACT-01 — falta um preset compacto do `EmptyState`.** O `EmptyState` da
      lib é dimensionado para ocupar a tela inteira (ícone grande + título + mensagem + CTA); falta uma
      variante compacta para caber dentro de uma seção/card menor (ex.: lista vazia dentro de uma aba,
      não a tela toda) sem perder a estrutura ícone+título+mensagem do padrão atual.
      - **Consumidor adicional (10/ago/2026, design do Desparasite-se):** tela "Início" — sub-estado
        "nenhuma dose prevista para hoje" dentro do card do dia (não é a tela inteira vazia, é uma
        seção). Hoje resolvido com `Text` solto. Ver
        `Desparasite-se/docs/design/wireframes.md` tela 8.

### ENTREGUE — GAP-CV-M-01: leitor de código de barras (EAN) — módulo `camera/barcode` (04/ago/2026)
> Levantado pelo ux-designer no design de telas do projeto novo **Controle de Validade**
> (`5-Apps-Online-Freemium-Cota/ControleDeValidade`, app B2B de controle de validade de varejo). Ver
> `ControleDeValidade/docs/design/wireframes.md` §"Gap de lib" e §"Scanner de código de barras".

- [x] **GAP-CV-M-01 — `BarcodeScannerView`/analyzer para leitura de código de barras (EAN).**
      **ENTREGUE na 2.97.0** — módulo novo `camera/barcode`. Detalhe no `CHANGELOG.md` 2.97.0 e na
      skill `kmplib-catalog` §`camera/barcode`.
      - **Entregue:** `BarcodeScannerView` (componente pronto: preview + mira + lanterna + estados de
        permissão + anti-repetição + feedback + slot de overlay), `BarcodeCameraPreview`
        (expect/actual, preview cru), `BarcodeAnalyzer` (imagem parada), `ScannedBarcode`/
        `BarcodeFormat`/`BarcodeFormats`, `Gtin` (verificador + expansão UPC-E), `parseBarcode`,
        `parseTypedRetailBarcode` (entrada manual), `BarcodeScanDebounce`/`BarcodeScanDebouncer`,
        `BarcodeScanFeedback`, `BarcodeScannerState`/`BarcodeCameraStatus`, `BarcodeScannerTexts`
        (i18n em 4 idiomas via Compose Resources, idioma do aparelho), `BarcodeScannerHandle`.
      - **Padrão-ouro:** Android **ML Kit Barcode Scanning** (modelo embarcado) sobre **CameraX**;
        iOS **`AVCaptureMetadataOutput`** ao vivo + **Vision `VNDetectBarcodesRequest`** em imagem
        parada. Sem ZXing/WebView/wrapper.
      - **Nome:** o componente pronto ficou com o nome que o design já usava (`BarcodeScannerView`);
        o preview cru chama-se `BarcodeCameraPreview` (a proposta original tinha um nome só).
      - **Fora do escopo original, entregue junto:** infra Android de câmera fatorada
        (`CameraXPreview`, compartilhada com o OCR de placa) + 3 defeitos do `CameraView` corrigidos
        (sem `unbind` ao sair, permissão lida uma única vez, callback fora da main / provider
        bloqueando a main); `rememberPermissionState`/`rememberPermissionManager`;
        `UrlLauncher.openAppSettings()`.
      - **Pendência de macOS:** os `actual` iOS não compilam em Linux;
        `PlatformCapabilities.cameraCapture` continua `false` no iOS e agora gate também o scanner —
        o app **não vende** a leitura por câmera no iPhone até a validação no Mac (a digitação manual
        cobre, RF5).
      - **Migração:** nenhuma. Mudança aditiva; consumidores apenas bumpam quando quiserem.

### GAPs abertos por "Todos a Bordo" (correção de code/security review, 28/jul/2026)
> Reportados pelo **dev-mobile** ao corrigir os bloqueantes do app do motorista (dado de menor de
> idade). **Nada foi implementado na lib** — os três valem para todos os apps da migração REST-CRUD,
> e a decisão é do CTO/lib-mobile. No app, cada um está contornado com solução visível e reversível.

- [x] **GAP-KL-M-RESTCRUD-LOCALFIRST — escrita perdida em erro de servidor.** **ENTREGUE na 2.91.0.**
      `classifyRestFailure`/`RestFailureClass` (retentável × terminal × cota), falha **retentável** vai
      para a outbox **nos dois modos** (correção que os ~14 apps recebem sem migrar nada),
      `RestWriteMode.LocalFirst` opt-in (grava e enfileira **antes** da rede), estado por linha
      (`RestRowState` + `observeAllWithState`/`stateOf`/`failedRows`/`requeueFailed`/`discardFailed`) e
      drain que **para de retentar** o que o servidor recusou. 402/401 com semântica intacta. Detalhe
      no `CHANGELOG.md` 2.91.0.
      - **Decisão registrada:** o erro **terminal** só persiste a linha (como `Failed`) no modo
        `LocalFirst`. Em `OnlineFirst` continua devolvendo `Error` sem gravar — é o comportamento
        certo de formulário, e mudar isso faria aparecer "linha fantasma" na lista de 13 apps que não
        pediram nada. Quem quiser o comportamento novo troca 1 parâmetro.
      - **Migração:** "Todos a Bordo" passa `writeMode = RestWriteMode.LocalFirst` nos repositórios da
        execução e **apaga** `domain/OptimisticMarks.kt` + o overlay do `ExecutionManager` (o estado
        agora é persistido e sobrevive à morte do processo). Demais apps: nada a fazer.

- [x] **GAP-KL-M-SYNC-ACCOUNTSCOPE — espelho local sem escopo de conta.** **ENTREGUE na 2.91.0.**
      `account_id` entrou na PK de `synced_entity`/`sync_cursor`; todo o `SyncStore` filtra pelo
      titular corrente (`accountScope`/`setAccountScope`/`deleteAccountData`). **Isolar, não apagar:**
      trocar de conta e voltar preserva a fila pendente de cada uma. Migração v1→v2 automática
      (`1.sqm`) com `LegacyRowsPolicy` (`Adopt` default / `Isolate` / `Discard`) — nada é dropado nas
      bases em produção. `RestCrudSyncEngine(accountScope = …)` trava o ciclo enquanto não houver
      titular declarado.
      - **Migração:** "Todos a Bordo" chama `store.setAccountScope(session.accountId)` no bootstrap
        (antes de `engine.start()`) e **apaga** `core/session/MirrorOwnerGuard`; a exclusão de conta
        passa a usar `deleteAccountData(accountId)` em vez de `deleteAll()`. Demais apps com login:
        adotar o mesmo wiring (1 linha) — sem ele o comportamento é o de hoje.

- [x] **GAP-KL-M-RESTCRUD-PENDINGOP — a outbox trocava o `CREATE` pendente por `UPDATE`.**
      **ENTREGUE na 2.92.0.** Defeito **pré-existente** (não é regressão da 2.91.0 — em `OnlineFirst`
      o caminho era idêntico); o que a 2.91.0 mudou é que ele passou a **falhar alto** em vez de sumir
      calado. Criar offline e editar na mesma janela deixava a linha presa em `PUT /…/local-…` → 404 →
      `Failed`, para sempre: "iniciar a rota sem rede" nunca subia.
      - **Correção:** `resolveOutboxOp(requested, knownLocally, hasServerId)` — fonte **única** da
        operação pendente, com a invariante "`server_id == null` ⇒ ainda é criação". Corrigiu 4
        transições (update→CREATE preservado; delete de linha local-only = remoção local, sem 404;
        create sobre linha já existente = UPDATE, sem duplicar; linha desconhecida respeita o pedido)
        + `update()`/`delete()` do repositório curto-circuitam a rede em linha local-only
        (`mirror.isLocalOnly`) + `drainOutbox` **cura** linhas já corrompidas por versões anteriores.
      - **Sem breaking change** e sem migração de schema. Consumidores: apenas bumpar.

- [x] **GAP-KL-M-RESTCRUD-IDMIGRATION — a migração de id quebrava a UI e a FK dos filhos.**
      **ENTREGUE na 2.93.0.** Terceiro defeito da mesma família, também **pré-existente**; é a
      causa-raiz comum de dois achados do code review do "Todos a Bordo" (um bloqueante, um
      importante). Raiz única: a migração `local-… → serverId` apagava a linha do id local, reinseria
      sob o id do servidor **e sobrescrevia `client_id`** (matando a única âncora possível), enquanto
      a tradução `clientId → serverId` vivia numa **variável do ciclo** de sync.
      - **Estrago 1 (bloqueante):** a tela aberta com o id local esvaziava assim que o id migrava —
        conferência final sobre lista vazia = "Tudo certo!" com criança dentro do veículo.
      - **Estrago 2 (perda de dado):** filho que não drenasse no mesmo ciclo do pai subia a FK com o
        id local → 4xx de FK → recusa **terminal** → `Failed` para sempre.
      - **Correção:** `client_id` virou **âncora permanente** (ponto único de escrita limpa,
        `RestEntityMirror.writeClean`); **handle estável** (`getByHandle`/`observeVisibleByHandle` —
        todo id aceito pelo mirror/repo casa `local_id`|`client_id`|`server_id`); **remap durável**
        `sync_id_remap` (escopado por conta, gravado no instante da migração, sobrevive a ciclos, a
        drenagem parcial e a reinício de processo); resolução de FK em duas camadas (mapa
        materializado para o `remapRefs` + varredura genérica `RestPayloadRemap` do corpo, que faz a
        correção valer **mesmo para quem não implementa `remapRefs`**); e
        `canonicalId`/`observeCanonicalId`/`ids: RestIdResolver` para a UI correlacionar filhos.
      - **Migração v2→v3 (`2.sqm`) puramente ADITIVA** — nada é movido nem dropado nas bases em
        produção. **Sem breaking change**; consumidores só bumpam.
      - **Migração do "Todos a Bordo":** ver handoff — o app pode **apagar** qualquer contorno de id
        (guardar o id do servidor na navegação, recarregar tela após sync) e passar a usar
        `observeCanonicalId`/`ids.same` para correlacionar passageiros × rota.

- [x] **GAP-KL-M-RESTCRUD-REJECTHISTORY — o toque seguinte apagava a prova da recusa.**
      **ENTREGUE na 2.94.0.** Achado do code review que validou a 2.93.0 no consumidor real.
      `putDirty` montava a linha com `attempts = 0, failed = 0, last_error = null`: zerar `failed`
      está **certo** (a intenção nova do usuário substitui a recusa e devolve a linha à fila
      drenável), mas `attempts` é história de **entrega**, não do payload. Consequência: recusa (4xx)
      → toque **sem sinal** → `Pending(attempts = 0)`, indistinguível de pendência nova legítima → a
      conferência dava por bom um registro que o servidor **nunca aceitou**.
      - **Correção — duas camadas com tempos de vida diferentes.** Estado ATUAL da falha
        (`failed`/`fail_code`/`last_error`) segue sendo limpo pela escrita do usuário; **histórico de
        entrega** (`attempts` + as colunas novas `rejections`/`reject_code`/`reject_error`) só é
        zerado quando o servidor **aceita** (`markClean`/`writeClean` — ponto único). `clearFailed`
        (retry explícito) **não** apaga o histórico: pedir "tentar de novo" sem sinal não converte
        recusa em pendência confiável. A política de preservação ficou no Kotlin
        (`RestEntityMirror.row`/`DeliveryHistory`), não dividida entre a SQL e o chamador.
      - **API nova:** `RestRejection(count, code, message)`; `RestRowState.rejection` (`null` =
        **nunca** recusada); `wasRejected`, **`hasDeliveryTrouble`** (o critério de "não pode ser dado
        por bom") e `isUntriedPending` (a pendência legítima do offline-first).
      - **Migração v3→v4 (`3.sqm`) puramente ADITIVA** (`ALTER TABLE … ADD COLUMN`). **Sem breaking
        change**; consumidores só bumpam. "Todos a Bordo" troca o `isUnsaved` local (derivado de
        `attempts`) por `hasDeliveryTrouble`.

- [x] **GAP-KL-M-RESTCRUD-HANDLESET — a doc da lib induzia à correlação por igualdade de id.**
      **ENTREGUE na 2.94.0.** O exemplo `it.rotaId == rotaId` aparecia em três lugares e é incorreto
      sempre que o drain puder ser interrompido (o default: `Offline` aborta o drain) — filhos já
      migrados e filhos ainda locais convivem, e comparar por igualdade derruba metade da lista.
      - Exemplos corrigidos nos três lugares + catálogo; **`RestIdResolver.handlesOf(id)`** promovido
        a API de primeira classe (era helper escrito à mão no app), com `handlesOf(Iterable)`,
        **`indexByHandle`** (atributo do cadastro a partir de FK congelada) e **`groupByRef` →
        `RestRefGroups`** (filtrar/contar filhos por pai, aceitando qualquer handle).
      - **Dispatcher (nota do dev-mobile atendida):** `RestIdResolver(store, dispatcher = …)` +
        operador `Flow.resolvingIds(ids) { … }` resolvem **fora do contexto do coletor** (consultar o
        remap é leitura de banco). No repositório: `observeHandles(handle)` e
        **`observeChildren(handle, children, refOf)`** — o atalho correto por construção.
      - **Migração:** "Todos a Bordo" apaga `data/repository/IdHandles.kt`. Demais apps: adotar
        `observeChildren`/`handlesOf` no lugar de `==` (ver a tabela ERRADO/CERTO no KDoc).

- [x] **GAP-KL-M-SYNC-SCOPERACE — o ciclo de sync não reconferia o titular.**
      **ENTREGUE na 2.94.0.** `syncNow` conferia o escopo **uma vez, no início**: um ciclo em voo
      atravessava um `setAccountScope` e o PUSH subia a outbox do titular anterior com o Bearer de
      quem acabou de entrar — vazamento de dado entre contas.
      - **Correção:** reconferência antes de cada participante (push e pull), antes de cada linha da
        outbox e **antes de aplicar a resposta** de cada requisição (gravar depois da troca colocaria
        o dado de quem saiu na conta de quem entrou); `refresh`/`refreshPage` reconferem entre o GET e
        a reconciliação (sentinela `ACCOUNT_CHANGED_CODE = -4`). Abortar por troca de titular **não**
        é "falha de sincronização".
      - **`RestCrudSyncEngine.setAccountScope(...)`** (novo, `suspend`, habilitado pelo parâmetro de
        construtor `store: SyncStore?`) troca o titular **sob o mesmo mutex do ciclo** — é o único
        caminho que fecha **até a requisição em voo**, e o recomendado para todo app com login.
      - **Resíduo documentado:** quem trocar de conta direto no `SyncStore` durante um ciclo pode ter
        **uma** requisição já aceita pelo servidor sem confirmação local (ela é reenviada no próximo
        ciclo daquela conta; o corpo carrega o `client_id`, chave de idempotência do contrato).

- [ ] **GAP-KL-M-RESTCRUD-INFLIGHT — escrita durante requisição em voo pode ser sobrescrita.**
      Detectado ao corrigir o `GAP-KL-M-RESTCRUD-PENDINGOP`, **não corrigido** (classe diferente:
      concorrência, não máquina de estados). Se o usuário toca de novo no MESMO registro enquanto o
      `POST`/`PUT` daquele registro ainda está em voo, o `markSynced`/`confirm` da resposta grava a
      versão do **servidor** por cima da segunda escrita local — que some sem aviso. Janela real só
      com rede lenta + toque repetido no mesmo item (o caso comum, tocar em itens diferentes, não é
      afetado); a fila e o estado por linha continuam corretos.
      - **Correção proposta:** revisão local por linha (contador incrementado em toda escrita no
        espelho); ao reconciliar, só gravar LIMPO se a revisão for a mesma que foi enviada — senão
        migrar o id e **manter a linha suja** como `UPDATE` pendente. Exige tocar `Synced_entity`
        (coluna nova + migração) — por isso não entrou junto.
      - **Custo reavaliado após a 2.93.0 (para decisão do CTO — NÃO implementado):** caiu bastante,
        porque a 2.93.0 criou exatamente as duas peças que faltavam. (a) `RestEntityMirror.writeClean`
        virou o **ponto único** de escrita limpa — a checagem de revisão entra ali, não em 5 lugares;
        (b) "migrar o id **e** manter a linha suja" agora é expressável sem gambiarra (o id migra por
        `writeClean` + remap durável, e `resolveOutboxOp` decide a operação restante pelo estado da
        linha). Estimativa: **~40% do tamanho desta entrega** — `ALTER TABLE … ADD COLUMN revision`
        (migração v3→v4 aditiva, sem mover dado), `bumpRevision` no `.sq`, `revisionOf`/`writeCleanIf`
        no `SyncStore`+`FakeSyncStore`, captura da revisão nos 4 pontos de envio
        (`createLocalFirst`/`updateLocalFirst`/`update`/`drainOutbox`) e ~6 testes (toque duplo com
        resposta lenta, `CREATE` em voo + 2º toque, `UPDATE` em voo + 2º toque, revisão intacta =
        comportamento de hoje). **Não sai "de graça"** — é uma entrega própria, com migração de
        schema própria; mas é o momento mais barato para fazê-la, porque a área está fresca e a
        superfície de teste já existe. **(Atualizado após a 2.94.0:** a migração passa a ser
        **v4→v5**, e a 2.94.0 ainda reduziu o custo — `writeClean` segue sendo o ponto único e o
        `FakeSyncStore` já foi estendido duas vezes seguindo o mesmo padrão.**)**

- [ ] **GAP-KL-M-CARDOVERFLOW — menu "três-pontinhos" de card não existe na lib.** O padrão do
      estúdio (memória `card-overflow-menu-top-right`: overflow no topo direito do card, clique no
      card = detalhe) é reimplementado por app — no "Todos a Bordo" está em
      `core/ui/CardOverflowMenu.kt` (rotas, passageiros). A kmplib tem `AppTopBar`/`FilterIconButton`,
      mas nada para o overflow **de item de lista**.
      - **Correção proposta:** `CardOverflowMenu(items: List<OverflowAction>, contentDescription, …)`
        em `ui/components`, com `DropdownMenu` do Material 3, alvo ≥48dp, tom `DANGER` para a ação
        destrutiva e i18n injetável — o mesmo tratamento dado ao `ChecklistItem` (2.88.0).

### GAP — identidade de quem assina na loja (regularização, 28/jul/2026) — **ENTREGUE na 2.89.0**
> Detectado pelo **dev-mobile** na Onda 3 do **TattooStudio**: o `appUserId` só podia ser informado no
> bootstrap (`Purchases.configure`), mas quem assina é a **organização**, conhecida só depois do
> `GET /me`. Ele implementou na lib (commit `1c2abf6`) para não contornar por fora — decisão certa, na
> lane errada: sem bump, sem catálogo, sem publish. Regularizado aqui.

- [x] **GAP-KL-M-BILLING-IDENTITY — `identify`/`resetIdentity`/`currentAppUserId`.** **ENTREGUE na
      2.89.0** (`monetization/purchase/PurchaseIdentity.kt` + os 3 membros com default em
      `PurchaseRepository`, expostos por `PurchaseManager` e `MonetizationManager`). Detalhe no
      `CHANGELOG.md` 2.89.0.
      - **Nomes mantidos** (`identify`, não `logIn`): API pública neutra ao fornecedor, e `logOut()`
        numa fachada de monetização colidiria com o `signOut()` da autenticação — dois "logout" no
        mesmo app. O KDoc cita `Purchases.logIn/logOut` para quem procurar pelo nome do SDK.
      - **Acrescentado na revisão (padrão-ouro do fornecedor):** falha **tipada**
        (`PurchaseIdentityException`/`PurchaseIdentityError`, lida do `PurchasesErrorCode` e não da
        mensagem localizada) para o app distinguir alerta de pagamento × transitório; `resetIdentity`
        com app user **já anônimo** vira sucesso no-op (o SDK devolveria `LogOutWithAnonymousUserError`
        — falso incidente no logout de quem nunca foi identificado); **invalidação do catálogo em
        cache** a cada troca de sujeito (a oferta pode ser personalizada por app user e o `Package`
        carrega o contexto que atribui a compra); validação do id em **função pura** com os valores
        reservados do RevenueCat, e aviso (nunca bloqueio) para id que parece dado pessoal.
      - **Não exposto no `EntitlementProvider`**: fachada de app single-user offline; obrigaria o
        `StubEntitlementProvider` a fingir troca de sujeito. Sem consumidor ⇒ sem API especulativa.
      - **Migração:** nenhuma. Aditivo com defaults na interface; nenhum app implementa
        `PurchaseRepository` e a superfície usada pelos consumidores está intacta. TattooStudio
        (único consumidor) só precisa alinhar o `libs.versions.toml` para **2.89.0**.

### DÍVIDA — `mapErrorCode` classificava erro de compra por SUBSTRING (28/jul/2026) — **ENTREGUE na 2.90.0**
> Achado ao levar a identidade ao padrão-ouro: o `RevenueCatPurchaseRepository` traduzia erro de
> `purchase`/`purchasePackage`/`purchaseConsumable` procurando `"network"`/`"store"`/`"pending"`/
> `"declined"`/`"already owned"` **dentro da mensagem** do SDK. A mensagem do RevenueCat é
> **localizada** — no aparelho em pt-BR nada casava e todo erro de compra virava `UNKNOWN`, incluindo
> "pagamento recusado" e "já é assinante".

- [x] **GAP-KL-M-PURCHASE-ERRORCODE — `PurchasesErrorCode` tipado no fluxo de compra.** **ENTREGUE na
      2.90.0** (`monetization/purchase/PurchaseErrorMapper.kt` + `PurchaseError.kt`). Detalhe no
      `CHANGELOG.md` 2.90.0.
      - **Achado durante a implementação:** o mapeamento antigo estava errado **em qualquer idioma**,
        não só em pt-BR — o RevenueCat não tem código "declined" (recusa é `PurchaseInvalidError`) e
        "já possui" é *"This product is already active for the user"*. `PAYMENT_DECLINED` e
        `ALREADY_OWNED` eram inalcançáveis desde sempre.
      - **Além do pedido, no mesmo vício (perder o tipo):** `RestoreResult.Error` e
        `PurchaseOutcome.Falha` ganharam `code` (default `UNKNOWN`); `getOfferings()` falha com
        `PurchaseException` tipada; `purchaseConsumable` sem billing devolve `CONFIGURATION_ERROR`.
      - **`isPaymentIncident` + `userMessage`** entraram porque o código sozinho não resolve o
        problema relatado: sem eles cada app decide na mão o que alerta e o que escreve na tela — e
        três apps já divergiam (dois exibiam a mensagem crua do SDK, um exibia `code.name`).
      - **Migração:** só `when` exaustivo sobre o enum (Super 8, Prospecta) — ver `BREAKING_CHANGES.md`.

### GAPS — design do produto "Todos a Bordo" (ux-designer, 28/jul/2026) — **RESOLVIDOS na 2.88.0**
> Levantados no design de telas (`Todos a Bordo/docs/design/wireframes.md` §Gaps de lib), a partir do
> RNF crítico do PRD: marcar embarque/desembarque deve ser **1-2 toques, sem digitação** (motorista
> com atenção dividida na direção). Não bloqueavam o MVP (havia fallback local trivial), mas foram
> promovidos **antes** da implementação por decisão do CTO: são o componente mais crítico do produto,
> e deixar cada app compô-los à mão é como a duplicação nasce.

- [x] **GAP-TB-M-01 — `ChecklistItem`.** **ENTREGUE na 2.88.0** (`ui/components/ChecklistItem.kt`).
      Item inteiro como alvo (mín. 64dp), 1 toque alterna / 2º desfaz, sem diálogo, tom por estado,
      slots `leading`/`trailing`. Detalhe no `CHANGELOG.md` 2.88.0.
      - **Nome final: `ChecklistItem`** (só um). `CheckInRow` foi descartado como alias — dois nomes
        públicos para o mesmo componente é superfície duplicada e leva duas telas do mesmo app a
        parecerem componentes diferentes.
      - **Além do pedido:** `stateDescription` do domínio (o leitor de tela lê "Embarcado", não
        "marcado") e retorno háptico — o RNF é "atenção dividida com a direção", e confirmar o toque
        sem olhar a tela é parte de resolver isso.
      - `uncheckedTone = DANGER` cobre a lista "ainda a bordo" da Conferência (§4) com o MESMO
        componente, sem parâmetro novo: `NEUTRAL` significa "sem tingimento".
- [x] **GAP-TB-M-02 — `ProgressCounter` + `CounterBadge` + `CountProgress`.** **ENTREGUE na 2.88.0**
      (`ui/components/ProgressCounter.kt`). Contador operacional "X de Y" + barra fina + rótulo, e a
      versão pill para top bar. Detalhe no `CHANGELOG.md` 2.88.0.
      - **Separação de billing mantida e explícita:** modelo próprio `CountProgress` (não
        `UsageSnapshot`), sem "esgotado"/paywall/servidor. O KDoc diz **por que** são coisas
        diferentes, para ninguém "unificar" isso adiante.
      - Anúncio acessível é a frase inteira ("7 de 12 embarcados"), não o número solto.
- [x] **GAP-TB-M-03 — `AppBanner`.** **ENTREGUE na 2.88.0** (`ui/components/AppBanner.kt`), com
      `BannerStyle`, `defaultBannerStyle`, `bannerDefaultIcon`, `bannerLiveRegion`. Detalhe no
      `CHANGELOG.md` 2.88.0.
      - **Paridade com a weblib por default, não por convenção:** `DANGER` nasce `SOLID` e o resto
        `SOFT` (igual ao `Banner` desde a 0.67.0); `role="alert"`/`status` viram
        `LiveRegionMode.Assertive`/`Polite`. O app força `SOLID` quando o banner é o resultado da
        tela ("Tudo certo!").
      - **Tom reusa `StatusTone`** (vocabulário já existente no kmplib), com a tabela de equivalência
        `error ↔ DANGER` no KDoc — em vez de um terceiro enum de tons na lib.
      - **Achado durante a implementação (duplicação REAL, não hipotética):** o `SolidErrorBanner` da
        kmplib pintava `errorContainer` (vermelho **claro**), violando o padrão que o próprio nome
        anunciava — e o LocaSys mantinha uma cópia local *de verdade* sólida com um pedido de
        promoção embutido (`GAP-LS-M-BANNER-01`). Corrigido: `SolidErrorBanner` virou delegate
        `@Deprecated` do `AppBanner`, com defaults `error`/`onError`.
      - **Migração pendente (dev-mobile):** Meu Barbeiro (4 arquivos) e LocaSys (21 telas + deletar a
        cópia local).

### GAP — postura de monetização "freemium com limite de uso → paywall" (lib-mobile, 28/jul/2026)
> Detectado no bootstrap do **TattooStudio** e aprovado pelo CTO para resolver **na lib**. O
> `CLAUDE.md` lista esse modelo como o **default do ecossistema**, e ele não existia no
> `MonetizationConfig` — quem o queria configurava `PREMIUM_ONLY`, que se comporta certo e **descreve
> errado** (diz que não há plano gratuito).

- [x] **GAP-KL-M-MONET-FREEMIUMQUOTA — `MonetizationConfig.FreemiumQuota`.** **ENTREGUE na 2.87.0.**
      Modo novo (aditivo) + postura (`showsAds`/`sellsSubscription`/`hasFreeTier`/`purchaseConfig`/
      `modeName`/`shouldShowAds`) movida para dentro do `MonetizationConfig`, onde o compilador cobra
      quem acrescentar um modo. Espelhado na `casca-mobile` (`MonetizationMode.FREEMIUM_QUOTA` +
      `monetizationConfigFor`). Detalhe no `CHANGELOG.md` 2.87.0.
      - **Descartada a alternativa "três booleanos ortogonais"**: as dimensões não são ortogonais
        (ads pressupõe tier gratuito), e o produto cartesiano tornaria combinações ilegais
        representáveis, quebrando os 3 modos em uso em ~20 consumidores sem ganho.
      - **Migração pendente (o CTO agenda; ninguém migrado nesta entrega).** Candidatos = quem hoje
        declara `PREMIUM_ONLY`/`PremiumOnly` **e tem tier gratuito**:
        - **Confirmados** (têm limite grátis no código — `freeLimit`/`OfflineQuotaGate`):
          **TattooStudio** (o caso que originou o gap), **OlhoNoCPF**, **PapelStudio**, **MinhaOS**,
          **MeuFrete**, **MinhaFrota**, **QuemMeDeve**, **Emprestei**, **LocaFesta**.
        - **A confirmar com o PO** (usam `PremiumOnly` sem quota local visível; pode ser
          pague-para-usar legítimo): **Influencer**, **Prospecta**, **Esquecido**, **Minha Voz**.
        - **Pague-para-usar de verdade, NÃO migrar:** **Meu Advogado** (cobrança por ação).
        - **Fora do escopo** (`AdsOnly`/`Freemium` seguem corretos): os ~20 apps offline da
          Incubadora, Foco, Larguei, Salmos.
        - Migração é trocar uma linha (`PREMIUM_ONLY` → `FREEMIUM_QUOTA`, ou `PremiumOnly(...)` →
          `FreemiumQuota(...)`) e bumpar a kmplib; **zero mudança de comportamento**.

- [ ] **GAP-KL-M-MONET-ADSRACE — corrida do premium no `Freemium` (ads no cold start).** Em
      `MonetizationConfig.Freemium`, `shouldShowAds` nasce `true` antes do primeiro estado de
      assinatura chegar do RevenueCat — um assinante vê banner por uma fração de segundo no cold
      start. É o mesmo padrão que o `EntitlementPremiumSource` corrigiu para quota (2.68.0). Não foi
      tocado na 2.87.0 de propósito: mudar o valor inicial altera impressões de anúncio dos apps
      `Freemium` em produção (Foco, Larguei), e isso é decisão de receita, não de refatoração.
      Requer ok do fundador/CTO.

### GAPS — design do produto "TattooStudio" (ux-designer, 28/jul/2026, SaaS multi-tenant de gestão p/ tatuador — arquétipo D leve)
> Levantado no design de telas (`TattooStudio/docs/design/wireframes.md` §7), tela de **Equipe e
> permissões** (nova, revisão 2 do PRD — Organization/Membership/permissões granulares por módulo,
> molde de dados do Influencer). **Duplicação JÁ CONFIRMADA, não hipotética:** o Influencer implementou
> este exato padrão visual à mão em
> `Influencer/mobile/composeApp/.../presentation/team/PermissionsEditor.kt` (`Row`/`Box`/`clickable`
> customizados, sem componente de lib). Cruza o limiar de "≥2 projetos duplicando" — prioridade alta.

- [x] **GAP-TS-KM-PERMMATRIX-01 — `ModulePermissionMatrix` (matriz módulo × nível de permissão).**
      **ENTREGUE na 2.86.0.** Módulo novo `permissions` (modelo + normalização/validação/fronteira,
      commonMain puro) + `ui/components/ModulePermissionMatrix` (stateless, responsivo, `readOnly`,
      flags opcionais). Detalhe no `CHANGELOG.md` 2.86.0 e na skill `kmplib-catalog`.
      - **Além do pedido original, e por quê:** a auditoria do código do Influencer mostrou que as duas
        plataformas **divergiam de comportamento** — o web filtrava `NONE` antes de persistir e
        bloqueava salvar sem nenhum acesso; o mobile não fazia nenhum dos dois. Por isso a regra não
        virou "detalhe interno do componente": saiu como **função pura testável**
        (`normalized()`/`validate()`/`PermissionMatrixWire.parse`), que é o que permite mobile e web
        ficarem idênticos e o que a suíte cobre.
      - **Flags como slot genérico:** `PermissionFlagSpec(key, label, requiresModule, requiresLevel)` —
        o `contentsPost` do Influencer deixa de ser campo fixo dentro de um componente genérico. Lista
        vazia (caso do TattooStudio) não renderiza nada.
      - **API final** (difere um pouco da proposta): `onStateChange: (PermissionMatrixState) -> Unit`
        no lugar de `onLevelChange(moduleKey, level)` — estado imutável inteiro cobre nível **e** flag
        num só callback e casa com `setState { copy(...) }` do MVI. Níveis seguem fixos
        (`NONE`/`VIEW`/`EDIT`, ordinal) por decisão do CTO; só os **rótulos** são parametrizáveis.
      - **Migração pendente:** Influencer (mobile + web) — ver handoff
        `2026-07-28-permission-matrix-kmplib`. TattooStudio já nasce consumindo.

### 2.78.0 — Onda de manutenção da auditoria (jul/2026) — CONCLUÍDA
> Itens da kmplib do doc `docs/analises/2026-07-19-auditoria-libs-cascas-apps-estrutura.md`. Detalhe no
> `CHANGELOG.md`. Handoff em `docs/handoffs/2026-07-20-auditoria-onda-kmplib.md`.
- [x] **P1-11** Higiene git (`git rm --cached` de lixo + configs Firebase órfãs).
- [x] **P1-1 / P2-16 / P2-1** README (2.2.0→2.78.0), BREAKING_CHANGES, docs mortas → `docs/legacy/`,
      KDoc do mapa iOS CocoaPods→SPM, `docs/adr/` (ADR-001, ADR-0003).
- [x] **P1-5** `ui/components/OnboardingPager` (config-driven, 17 apps a migrar).
- [x] **P2-2** `CrashReporter.initFromBuildConfig` (fim do boilerplate de ~37 apps).
- [x] **P1-9** 7 geradores de PDF iOS portados (pendente validação macOS — ver item O0-2 abaixo).
- [x] **P1-10** `CameraView.ios` + `PlateOcrAnalyzer.ios` (AVFoundation + Apple Vision; pendente macOS).
- [x] **P2-11** Teste de `firebase/auth` (`FakeAuthRepository` + `AuthTest`).
- [ ] **PENDENTE (macOS):** compilar alvos iOS + validar visualmente os 9 PDFs e a câmera/OCR num
      device; então virar `PlatformCapabilities.pdfGeneration`/`cameraCapture` para `true`.
- [ ] **Migração (dev-mobile):** ~17 apps → `OnboardingPager`; apps de crash → `initFromBuildConfig`.

### GAPS — design do produto "ABC Divertido" (ux-designer/dev-mobile, 20/jul/2026, bootstrap por cópia do molde Na Sorte)
> Levantado no design de telas (`ABC Divertido/mobile/docs/DESIGN.md` §7), alfabetização infantil
> 100% offline (arquétipo A): letras, números, formas/cores e 3 joguinhos com acerto/erro. Tem
> **fallback local funcional** — não bloqueia a entrega.

- [ ] **GAP-ABC-M-01 — `CelebrationOverlay` (overlay de celebração/acerto reutilizável, "confete"/
      estrela + mensagem).** A kmplib não tem um componente de feedback visual de acerto para jogos
      infantis/gamificados (`ui/share/ShareCard` é outra coisa). Fallback local implementado em
      `ABC Divertido/mobile/composeApp/.../features/games/common/CelebrationOverlay.kt` (`Surface`
      com ícone `Celebration` + mensagem, `AnimatedVisibility` fade+scale, auto-dispensa após
      ~1.2s via callback `onDone`, 100% tokens do tema). Usado pelos 3 joguinhos (Ache a letra,
      Conte os objetos, Ligue). Candidato de alto reuso: qualquer app com jogos/recompensa
      (educação infantil, gamificação, hábitos).
- [ ] **GAP-ABC-M-02 — `AccentTile` (tile grande de conteúdo livre, "flashcard" colorido).**
      Observado durante a implementação: o `CommunicationTile` existente exige `ImageVector` (ícone +
      rótulo curto) e não comporta um GLIFO GRANDE (letra/número/emoji gigante como flashcard). Fallback
      local implementado em `ABC Divertido/mobile/composeApp/.../features/common/AccentTile.kt` —
      mesma filosofia de acessibilidade do `CommunicationTile` (alvo = tile inteiro, haptic, alto
      contraste via `LocalHighContrast`), mas com slot de conteúdo `@Composable` livre e rotação de
      tom pelos 4 tokens `primary/secondary/tertiary/error` (não só os 3 pares fixos do `TileTone`).
      Candidato de reuso: qualquer app de alfabetização/CAA/flashcard infantil.

### GAPS — design do produto "LocaSys" (ux-designer, 22/jul/2026, SaaS full-stack multi-tenant de locadoras)
> Levantado no design de telas (`LocaSys/docs/03-telas-wireframes.md` §4), arquétipo D (App+Backend+Web+Site).
> Sem fallback local ainda — projeto está em `Ideia`/pré-bootstrap; registrar para priorizar antes/durante
> as ondas 3 (kanban) e 5 (mapa) do roadmap sugerido no escopo.

- [ ] **GAP-LS-M-KANBAN-01 — `KanbanBoard` para Compose MP (mobile).** A weblib já tem `KanbanBoard`
      genérico (`@codecacto/weblib/kanban`, 0.44.0); a kmplib não tem equivalente. LocaSys precisa do
      MESMO quadro (Entregar/Recolher/Retirar/Concluído) no app do motorista — paridade App×Web é regra
      da casa (`CLAUDE.md`). Proposta: colunas configuráveis (`id`/`title`/`accentColor`/`emptyLabel`),
      cards via slot `@Composable` (render-prop), `onMoveItem(itemId, from, to)`, modo compacto nativo
      (chips de coluna, já que a tela mobile é menor que a web — sem DnD obrigatório, "mover" via botão
      de ação no card). Espelhar nomes/filosofia da API web onde fizer sentido. Candidato de alto reuso:
      qualquer app de operação/OS (delivery, assistência técnica, campo).
- [ ] **GAP-LS-KM-TIMELINE-01 — `TimelineList`/`AppTimeline` (linha do tempo de eventos, mobile).** Sem
      componente equivalente na kmplib hoje. Necessário no Detalhe do contrato (T4) para mostrar o
      histórico imutável (alocação, entregas, devoluções parciais, pagamentos, avarias, transferências) —
      lista vertical com ícone por tipo de evento + autor + timestamp, variante compacta ("últimos N +
      ver tudo"). Candidato de alto reuso: qualquer módulo com `backlib-audit` exposto na UI.
- [x] **GAP-LS-M-MAP-CLUSTER-01 — clustering de pins no `map/MapView` (Google Maps, mobile).** **ATENDIDO na 2.220.0**
      pelo `NativeMap` (`clustering = true`, `ClusterManager` oficial). Com muitas
      obras/caçambas próximas, pins sobrepostos ficam ilegíveis. Usar o clustering **oficial** do Google
      Maps Compose (`maps-compose` já é dependência da lib) — não reinventar algoritmo. Par com o gap
      web equivalente (weblib backlog).
- [ ] **GAP-LS-M-STOCKALLOC-01 — `StockAllocationPicker` (alocar quantidade entre múltiplas filiais).**
      Wizard de nova locação (T3) precisa: produto → saldo por filial → distribuir quantidade entre
      2-3 filiais numa única interação (soma ≤ saldo total, avisa "faltam N"). Hoje só há `NumberField`
      (1 valor) e `AppMultiSelect` (seleção, não quantidade por item). Reuso direto no fluxo de
      transferência manual entre filiais.
- [ ] **GAP-LS-M-PERIODFILTER-01 — `PeriodFilter` (Dia/Semana/Mês/Personalizado).** Padrão **repetido em
      ≥2 apps do portfólio** (memória `filtros-periodo-dashboard-relatorios`), ainda não é componente de
      lib — cada projeto monta na mão com `SegmentedControl`+`AppDatePicker`. LocaSys usa em 2 telas só
      neste projeto (Financeiro T14, Relatórios T15). Forte candidato de promoção imediata (regra de ouro
      do `CLAUDE.md`: código repetido em ≥2 lugares é candidato a lib). Proposta: componente sobre
      `SegmentedControl`+`AppDatePicker` que emite `{mode, from, to}` pronto para a query.
- [ ] **GAP-LS-M-OWNAUTH-SESSION-01 — own-auth "com sessão/tenancy" (descoberto na Onda 0, T2).** Hoje a
      kmplib tem own-auth **só-tokens** (`OwnAuthTokenManager`/`secureTokenStorage`/`AuthSessionStore` —
      ótimos e reusados). Faltou o nível acima: `login`/`register` devolvendo `AuthSession` **com
      memberships/empresas/filiais**, `reset` com **paths configuráveis**, e `GET /me`. LocaSys construiu
      esse delta no app (`core/auth/LocaSysAuthApi`/`Repository`). Candidato a promover um "own-auth de
      sessão" genérico (multi-tenant Conta→Empresa→Filial é padrão recorrente do portfólio). Origem:
      LocaSys jul/2026; par backend em `Lib/backlib/docs/backlog.md` (authz hierárquico).

### GAPS — design do produto "Meu Pace" (ux-designer/dev-mobile, 20/jul/2026, bootstrap por cópia do molde Na Sorte)
> Levantado no design de telas (`Meu Pace/docs/DESIGN.md` §7), calculadora de corrida 100% offline
> (arquétipo A). Tem **fallback local funcional** — não bloqueia a entrega.

- [ ] **GAP-MP-M-01 — `DurationField` (mm:ss e hh:mm:ss).** A kmplib não tem um campo de entrada de
      **duração de tempo** para esporte/cronômetro (tempo de corrida, pace por km). Hoje só existe
      `AppTimePicker` (relógio Material 0–23h, modela **instante**, não duração) e `NumberField`
      (número único). Nenhum cobre "digitar 00:50:00 / 05:00" com máscara e validação de faixa
      (minutos/segundos 0–59). Usado em 4 telas do Meu Pace (`PaceCalc`, `TimePredict`, `Splits`,
      `Converter`). Fallback local implementado em `Meu Pace/mobile/composeApp/.../core/ui/
      DurationFields.kt` (`HmsDurationField`/`MsDurationField`, compostos com `NumberField` + `Text`
      separador, tokens do tema, sem cor hardcoded). Candidato de alto reuso: qualquer app de
      treino/cronômetro/tempo (esporte, jejum, receitas com tempo de preparo).

### GAPS — design do produto "Barista de Casa" (ux-designer/dev-mobile, 19/jul/2026, bootstrap por cópia do molde Na Sorte)
> Levantados no design de telas (`Barista de Casa/docs/DESIGN.md` §7), app de métodos de preparo de
> café 100% offline (arquétipo A). Ambos com **fallback local funcional** nesta entrega.

- [ ] **GAP-BC-M-01 — `RatingBar`/`StarRating` (entrada + exibição de nota 1–5 por estrelas).** A
      kmplib (`ui/components`) não tem componente de estrelas. Usado no diário de degustação do
      Barista de Casa (input no `JournalEntry`, exibição na lista do `Journal`). Fallback local
      implementado em `Barista de Casa/mobile/composeApp/.../core/ui/StarRating.kt`
      (`StarRatingInput`/`StarRatingDisplay`, `Icon(Filled.Star/StarBorder)` clicáveis, tokens do
      tema). Candidato de alto reuso: qualquer app com avaliação/review (restaurantes, produtos,
      prestadores de serviço).
- [ ] **GAP-BC-M-02 — `CountdownTimer`/`StepTimer` (cronômetro regressivo multi-etapa, com
      pausa/skip/reset).** A kmplib tem `AppTimePicker`/`AudioPlayerBar` mas nenhum cronômetro de
      preparo guiado reativo. Usado no timer de preparo de café (pré-infusão → despejos →
      finalização). Fallback local implementado em `Barista de Casa/mobile/composeApp/.../features/
      timer/TimerViewModel.kt` (loop de tick de 1s via corrotina própria, controlado por flag
      `isRunning`, sem lib externa). Forte candidato a lib: serve qualquer app de timer guiado por
      etapas (receitas, treino intervalado, chá/infusões, Pomodoro).

### GAPS — design do produto "SOS Ajuda" (ux-designer/dev-mobile, 19-20/jul/2026, bootstrap por cópia do molde Na Sorte)
> Levantados no design de telas (`SOS Ajuda/docs/DESIGN.md` §7), guia offline de primeiros
> socorros 100% offline (arquétipo A). Ambos com **fallback local funcional** nesta entrega.

- [ ] **GAP-SOS-M-01 — Metrônomo visual/tátil (RCP 100–120/min).** Não existe na kmplib um
      componente de metrônomo (pulso animado + BPM + contador + tique sonoro/háptico opcional).
      Fallback local implementado via `rememberInfiniteTransition`/`animateFloat` +
      `Modifier.scale` em `SOS Ajuda/mobile/composeApp/.../features/cprmetronome/
      CprMetronomeContent.kt` (círculo que pulsa no ritmo do BPM corrente, `Slider` 100–120,
      contador incrementado por corrotina própria no ViewModel a cada `60_000/bpm` ms) — só tokens
      do tema, sem cor hardcoded. Candidato de alto reuso: qualquer app de ritmo/exercício/timer
      (pomodoro, respiração guiada, treino intervalado).
- [ ] **GAP-SOS-M-02 — Keep-screen-on (manter tela ligada).** A kmplib não tem um
      `KeepScreenOn`/`rememberKeepScreenOn()` (expect/actual: Android `FLAG_KEEP_SCREEN_ON`, iOS
      `isIdleTimerDisabled`). Essencial na tela `CprMetronome` (uma RCP real dura minutos; a tela
      apagar no meio é inaceitável) e útil em qualquer app de leitura ativa/timer longo. Fallback
      local mínimo implementado em `SOS Ajuda/mobile/composeApp/.../core/platform/KeepScreenOn.kt`
      (`expect @Composable fun KeepScreenOn(enabled: Boolean)` + `.android.kt`/`.ios.kt`), ligado
      em `CprMetronomeScreen` (`enabled = true` enquanto a tela está aberta). Candidato de alto
      reuso — promover para `platform/` da lib.

### GAPS — design do produto "Jejum Já" (ux-designer, 19/jul/2026, bootstrap `/novo-projeto`)
> Levantado no design de telas (`Jejum Já/mobile/docs/DESIGN.md` §7), app timer de jejum
> intermitente 100% offline (arquétipo A). Tem **fallback local funcional** — não bloqueia a
> entrega; registrado por potencial de reuso em ≥2 apps (qualquer timer visual: pomodoro,
> hidratação, meditação, cozimento).

- [ ] **GAP-JJ-M-01 — Anel de progresso circular (`CircularTimerRing`/`AppProgressRing`).** A
      kmplib só tem progresso **linear** (`UsageMeter`, `BarChart`, `LineChart/AreaChart`) — falta
      um anel circular com preenchimento proporcional (0–100%) e slot de conteúdo central
      customizável (tempo decorrido/restante, ícone, etc.), estilo "timer" (Pomodoro/countdown).
      Fallback local implementado via `Canvas` puro (`drawArc` com `Stroke` round-cap, trilha +
      progresso, início no topo/-90°) em `Jejum Já/mobile/composeApp/.../features/timer/
      FastProgressRing.kt` — só tokens do tema (`MaterialTheme.colorScheme`), sem cor hardcoded,
      já promovível quase sem alteração (`progress: Float`, `content: @Composable BoxScope.() ->
      Unit` como slot central). Candidato de alto reuso: qualquer app de timer visual do portfólio.

### GAPS — design do produto "Role Games" (ux-designer, 19/jul/2026, `/novo-projeto`)
> Levantados no design de telas (`Role Games/docs/DESIGN.md` §7), app de mini-jogos de festa
> offline (arquétipo A). Ambos têm **fallback local funcional** (`Role Games/mobile/composeApp/.../
> features/roleta/SpinWheel.kt` e a animação da Adedonha) — não bloqueiam a entrega; registrados
> por potencial de reuso em ≥2 apps (Na Sorte é candidato imediato).

- [ ] **GAP-RG-M-01 — Roleta girável (`SpinWheel`/`FortuneWheel`).** Roleta de N setores rotulados,
      coloridos por token de tema, com animação de giro + desaceleração e callback do setor
      sorteado + haptic no fim. Fallback local implementado via `Canvas` + `TextMeasurer`
      (`rememberTextMeasurer`/`drawText`, mesma técnica multiplataforma-segura do
      `ui/share/ShareCardRender`) em `features/roleta/SpinWheel.kt` do Role Games — inclui núcleo
      puro/testável (`sectorIndexAtPointer`/`targetRotationDegrees`) que já poderia ser promovido
      quase sem alteração. Reusável por qualquer app de sorteio/prenda (Na Sorte, futuros jogos).
- [ ] **GAP-RG-M-02 — Card de "revelar/rolar" (`RevealCard`/`SlotReveal`).** Card grande que "rola"
      opções antes de fixar o resultado (letra da Adedonha; padrão repetível para cartas/temas de
      outros jogos). Fallback local via `rememberInfiniteTransition`/`animateFloat` em
      `features/adedonha/AdedonhaContent.kt` (`RoundSection`) do Role Games. Animação/UI genérica de
      sorteio, sem regra de negócio — encaixa na regra-de-ouro de promoção à lib.

### GAPS — design do produto "Arroba Certa" (ux-designer, 18/jul/2026, `/design`)
> Levantados no design de telas (`Arroba Certa/docs/design/wireframes.md` §Gaps de lib), a partir do
> PRD/roadmap do projeto (arquétipo D, app de pesagem/compra-venda de gado). Os dois primeiros JÁ eram
> dependências conhecidas do projeto (Onda 0 do roadmap) — aqui só reforçam o requisito de UI/UX. Os
> dois últimos são novos, levantados neste design.

- [x] **GAP-AC-M-01 — STT/ditado por voz + composable de UI (`voice`).** ENTREGUE na **2.77.0**.
      Módulo `voice` (padrão-ouro on-device): `SpeechRecognizer` expect/actual (Android
      `android.speech.SpeechRecognizer`/`RecognitionListener`; iOS framework `Speech` `SFSpeechRecognizer`
      + `SFSpeechAudioBufferRecognitionRequest` + `AVAudioEngine`), `preferOffline` (curral sem sinal),
      `state`/`partialText`/`events`, best-effort (nada lança). UI empacotada: `VoiceCaptureButton`
      (mic ao lado do campo) + `DictationOverlay` (mic animado + parcial ao vivo + **confirmação
      obrigatória de 1 toque** + fallback ao teclado). Núcleo puro testável `SpokenNumberParser`
      (pt-BR: "quatrocentos e vinte"/"420 quilos"/"391,3"). 13 testes.
- [~] **GAP-AC-M-02 — PDF real no iOS (dívida `kmplib-ios-pdf-stub-debt`).** GATE ENTREGUE na **2.77.0**
      (ADR-0003 §Sequenciamento — recibo primeiro): geradores de recibo `OsPdfGenerator.ios`
      (`OsPdfData` — o do Arroba Certa) e `ReciboPdf.ios` implementados de verdade via
      `UIGraphicsPDFRenderer` + **CoreText** (helper compartilhado `IosPdfCanvas`), paridade Android=iOS.
      **Onda 1 do Arroba Certa destravada.** Os outros **7** geradores multi-página (relatórios) seguem
      stub — não bloqueiam a Onda 1 (ver item de dívida remanescente na seção 2.77.0). Validação visual
      em host macOS.
- [x] **GAP-AC-M-CHART-LINE — Gráfico de linha/área (peso × tempo), Compose MP.** ENTREGUE na **2.77.0**:
      `ui/components/LineChart`/`AreaChart` (Canvas puro, sem lib externa; espelha `BarChart`/
      `SimpleAreaChart`), 1..N séries, área com degradê, eixo X dd/MM/yyyy, tokens do tema,
      `LocalIsCompact`. Lógica pura testável (bounds/normalize/rótulos X). 11 testes.
- [ ] ~~**GAP-AC-M-CHART-LINE**~~ (linha original abaixo — mantida p/ histórico). A kmplib só tem
      `ui/components/BarChart`/`StackedBarChart` (barras verticais, "últimos N meses") — não serve a
      série temporal contínua de evolução (tela "GMD/Evolução do rebanho": peso × tempo por animal/
      lote/fazenda). A weblib já tem o equivalente (`SimpleAreaChart`, `@codecacto/weblib/charts`, via
      `recharts`); falta o par mobile. Sugestão: `ui/components/LineChart`/`AreaChart` puro (sem lib de
      gráfico externa, mesma filosofia do `BarChart` — "data + cor + altura + emptyMessage", tokens do
      tema, responsivo via `LocalIsCompact`), espelhando a API do `SimpleAreaChart`. Candidato de alto
      reuso (qualquer app com "evolução ao longo do tempo": financeiro, saúde, estoque).
- [ ] **GAP-AC-M-CHAT — `ChatMessageList`/`ChatBubble` (mobile), gap leve/não bloqueante.** A tela "IA
      do histórico" (perguntas em linguagem natural sobre o histórico do usuário) usa layout de
      conversa (bolhas usuário/resposta). Sem componente dedicado hoje — o MVP compõe com `Card`
      (Material3 nativo) + `LazyColumn` + `AppTextField`, sem bloqueio. Promover **só se** um 2º app do
      portfólio precisar do mesmo padrão (regra "reuso em ≥2 apps").

### GAPS — design do produto "Meus Links" (ux-designer, 18/jul/2026, Fluxo A `/novo-projeto`)
> Levantados no design de telas (`Meus Links/docs/design/wireframes.md` §Gaps), ANTES da
> implementação (Ondas 1-4 do roadmap do projeto). Nenhum bloqueia o MVP — o dev-mobile pode compor
> localmente com primitivos existentes enquanto o item não sobe pra lib; registrados aqui por
> potencial de reuso em ≥2 apps do estúdio (padrão "categoria→itens"/"favoritos"/menu lateral).

- [ ] **GAP-ML-01 — `ListSummaryCard`/`FolderCard`** (card de categoria: ícone + cor + nome +
      contagem de itens). Usado na Home de listas do Meus Links; padrão genérico de "organizar por
      categoria" (pastas/álbuns/coleções) reaproveitável por outros apps com hierarquia de 1 nível.
      Par com o **GAP-ML-01 da weblib** (mesmo nome/forma, ver `Lib/weblib/docs/backlog.md`).
- [ ] **GAP-ML-02 — `LinkCard`/`BookmarkCard`** (favicon/imagem + título + URL truncada + nota +
      ações editar/excluir, alça de reordenar). É o card central do Meus Links, mas o padrão "card
      de referência externa com favicon" serve qualquer app de favoritos/links/referências. Par com
      o mesmo GAP na weblib.
- [ ] **GAP-ML-03 — Seletor single-select de item genérico (mobile)**, equivalente ao `RadioGroup`
      (variant `card`) que a weblib já tem em `/menu` — a kmplib não tem nada parecido; hoje o
      dev-mobile monta radio buttons nativos na mão, sem o padrão visual/a11y da lib. Usado no
      fluxo "compartilhar-para-salvar" do Meus Links (escolher lista de destino), mas serve
      qualquer escolha única entre N itens (forma de pagamento, endereço, etc.).
- [ ] **GAP-ML-04 — Ícone/cor picker com preview de contraste (mobile).** A kmplib já tem
      `ThemeChipGrid`/`ChipItem` para selecionar ÍCONE (cobre bem), mas **não tem equivalente ao
      `AccentColorField` da weblib** (0.63.0 — cor com contraste medido/WCAG) para escolher COR.
      A matemática de contraste (`ColorContrast.kt`, `ui/theme`) já existe na kmplib — falta só o
      componente visual de picker que a reusa. Usado em "Nova/Editar lista" (ícone+cor da lista).
- [x] **GAP-ML-06 — Drag-to-reorder genérico (lista arrastável, mobile).** **(Entregue na 2.221.0 — `ReorderableList`, com ações de acessibilidade no lugar das setas.)** Nem `LazyColumn` nativo
      nem nenhum componente da kmplib oferecem hoje um wrapper padronizado de "lista reordenável
      por arrastar" (drag handle + swap + persistência de ordem). Usado para reordenar listas
      (Home) e links (dentro de uma lista) no Meus Links; provável candidato de alto reuso (todo
      app com listas ordenáveis pelo usuário precisa disso). Espelha a pendência já conhecida
      `SortableList` no backlog da weblib (`/menu`) — reforça a prioridade dos dois lados.
- [ ] **GAP-ML-07 — `AppSideMenu`/`DrawerScaffold` (mobile).** Wrapper padronizado sobre o
      `ModalNavigationDrawer` do Material3 (itens de menu + ação "Sair" já cabendo em
      `ConfirmationDialog`), análogo ao que `AppBottomNavBar` já faz para navegação inferior. Usado
      no "Menu lateral" do Meus Links (app com poucas seções, sem bottom nav). Prioridade moderada —
      funciona hoje compondo Compose nativo, não bloqueia o MVP.

### 2.77.0 — Onda 0 do Arroba Certa: STT/voz + LineChart + PDF iOS (recibo) (18/jul/2026)
> Fundação (Onda 0) do projeto **Arroba Certa** (arquétipo D, pesagem/compra-venda de gado). Três
> itens, effort max. Todo o trabalho commonMain/androidMain compila e testa em Linux; os `actual` iOS
> são escritos por inspeção (alvos Apple SKIPPED em Linux — validação visual em host macOS).

- [x] **[O0-1] Módulo novo `voice` — STT/ditado por voz (padrão-ouro on-device).**
      `SpeechRecognizer` (expect/actual): **Android** `android.speech.SpeechRecognizer` +
      `RecognitionListener`; **iOS** framework `Speech` (`SFSpeechRecognizer` +
      `SFSpeechAudioBufferRecognitionRequest` + `AVAudioEngine`). Sem WebView, sem terceiros.
      `SpeechRecognitionConfig(languageTag="pt-BR", partialResults, preferOffline=true)` — on-device
      por padrão (curral sem sinal). `state: StateFlow<SpeechRecognitionState{Idle,Listening,Processing,
      Error}>`, `partialText`, `lastError`, `events: Flow<SpeechEvent{ReadyForSpeech,EndOfSpeech,Partial,
      Result,Failed}>`; `startListening`/`stopListening`/`cancel`/`release`/`isRecognitionAvailable`/
      `hasMicrophonePermission`. Best-effort — **nada lança** (permissão/rede/idioma → `Failed`).
      `SpeechRecognizerHolder.init(context)` no `KmpLib.init` (Android).
- [x] **[O0-1] UI empacotada com o serviço (pedido do design GAP-AC-M-01):** `VoiceCaptureButton`
      (mic ao lado do campo numérico, alvo ≥48dp p/ luvas) + `DictationOverlay` (mic **animado** +
      texto parcial ao vivo + estados ouvindo/processando/reconhecido/erro). **Confirmação obrigatória
      de 1 toque** antes de aceitar (erro de reconhecimento tem custo financeiro → nunca auto-aceita) +
      **fallback imediato ao teclado numérico** + "Repetir". Pede a permissão de microfone via
      `PermissionManager`. Tokens do tema, i18n `DictationTexts`. `rememberSpeechRecognizer()` libera no
      `onDispose`.
- [x] **[O0-1] Núcleo puro testável `SpokenNumberParser`** (commonMain): extrai número pt-BR do texto
      reconhecido — dígitos (`"420"`, `"391,3"`, `"420 vírgula 5"`) e por extenso
      (`"quatrocentos e vinte"`, `"cento e vinte e três"`, "mil", "meia"), ignora unidades faladas
      ("quilos"/"arrobas"). `parse`/`parseToDisplay`. **13 testes** `SpokenNumberParserTest`.
- [x] **[O0-1c] `ui/components/LineChart`/`AreaChart` (Canvas puro, sem lib externa) — GAP-AC-M-CHART-LINE.**
      Par mobile do `SimpleAreaChart` da weblib; espelha a filosofia do `BarChart` ("data + cor + altura
      + emptyMessage", tokens, `LocalIsCompact`). 1..N séries (`LineSeries`), linha + **área** com
      degradê, pontos, grade tracejada, eixo Y (min/meio/max via `valueFormatter`) e **eixo X em
      dd/MM/yyyy** (rótulos distribuídos, `maxXLabels`). Lógica pura testável
      (`lineChartValueBounds`/`normalizeToFraction`/`xAxisLabelIndices`). **11 testes** `LineChartTest`.
- [x] **[O0-2] PDF real no iOS — GATE do recibo (ADR-0003, `kmplib-ios-pdf-stub-debt`).** Helper
      compartilhado **`IosPdfCanvas`** (`IosPdfRenderer.ios.kt`): desenha **texto via CoreText**
      (`CTLine` + `NSAttributedString` com `"NSFont"`/`"CTForegroundColor"`, receita de flip da baseline)
      e primitivas (linha/retângulo/round-rect/imagem) dentro de `UIGraphicsPDFRenderer` — abordagem
      **nativa/oficial** exportada no K/N, nunca workaround. `renderIosPdf(w,h){ }` + `PdfColor.argb(ARGB)`
      (paridade de cor com Android). **Geradores de recibo migrados de stub → real:** `OsPdfGenerator.ios`
      (`OsPdfData` — o do Arroba Certa: fazenda/comprador/discriminação) e `ReciboPdf.ios` (layout
      congelado + negrito inline via `reciboBodyWords`), com o MESMO layout/coordenadas/cores do Android.
- [x] **[O0-2 → 2.78.0/P1-9] Os 7 geradores de PDF iOS multi-página PORTADOS (pendente validação macOS).**
      `DocumentPdfGenerator`, `FinanceReportPdfGenerator`, `HoursReportPdfGenerator`, `InspectionPdfGenerator`,
      `TableReportPdfGenerator`, `VaccinationCardPdfGenerator`, `WorkReportPdfGenerator` saíram de stub →
      **reais**, espelhando fielmente o par Android. Enabler: **`renderIosPdfPaged` + `IosPageFlow`**
      (marca d'água por página) + primitivas novas no `IosPdfCanvas` (`strokeRect`/`strokeRoundRect`/
      `fillCircle`/`imageCrop`/`measureWrappedHeight`). Com o recibo (2.77.0), os **9 geradores** estão
      implementados em código. **`PlatformCapabilities.pdfGeneration` permanece `false`** — o build K/N
      iOS não roda em Linux; o flip para `true` é o passo final em **macOS** (compilar alvos iOS +
      validação visual). Nenhum gerador ficou como stub.
- [x] **Build:** `:kmplib:compileDebugKotlinAndroid` + `:kmplib:testDebugUnitTest` (suíte completa)
      verdes; `publishToMavenLocal` **2.77.0** OK (Android + metadata, Linux). iOS linka/valida em macOS.
- [ ] **Consumo (dev-mobile, Arroba Certa):** telas #7 (calculadora — `VoiceCaptureButton`+
      `DictationOverlay` no campo de peso), #20 (GMD/Evolução — `LineChart`/`AreaChart`), #13 (recibo —
      `OsPdfData`→`generateAndShareOsPdf`, já funciona iOS). Android: declarar `RECORD_AUDIO` +
      `KmpLib.init`. iOS: `NSMicrophoneUsageDescription` + `NSSpeechRecognitionUsageDescription`.

### 2.75.0 — Observabilidade de crashes com Sentry KMP + remoção do Crashlytics — módulo `observability` (17/jul/2026)
> Destrava o piloto Meu Barbeiro e os próximos apps: crashes reais em Android E iOS via
> `sentry-kotlin-multiplatform` 0.13.0 (padrão-ouro), reportando ao Sentry/GlitchTip self-host. Removido
> o antigo `firebase/crashlytics` (impl iOS era stub NSLog, zero consumidores por grep). Interface NEUTRA
> ao fornecedor; DSN injetado pelo app (lib agnóstica).

- [x] **`interface CrashReporter`** (pacote `observability`) — `init`/`captureException(tags)`/
      `captureMessage(level)`/`addBreadcrumb`/`setUser(id opaco)`/`clearUser`/`setTag`. Thin wrapper: delega
      direto à API oficial do Sentry KMP; única lógica própria = mapear config + travar LGPD/compat GlitchTip.
- [x] **`CrashReporterConfig`** (dsn/environment/release/`sendDefaultPii=false`/`tracesSampleRate=0.0`/
      `enabled=true`) + `enum CrashLevel`. `sendDefaultPii` NUNCA true; tracing OFF; sem session/replay/
      screenshot/anexos (GlitchTip só entende erro/msg/breadcrumb/tag/user/release/environment).
      `enabled=false`/DSN em branco ⇒ `init` no-op (debug local sem DSN).
- [x] **API 100% commonMain** (o artefato KMP embute Sentry Android + Sentry Cocoa via cinterop — SEM
      expect/actual). `createCrashReporter()` + `crashReporterModule` (Koin). Nova dep `koin-core` 4.1.1 `api()`
      (retrocompat — todo app já traz Koin).
- [x] **Removido** `CrashlyticsService`(+android/ios)/`CrashlyticsHolder`/`CrashlyticsExtensions`/
      `FakeCrashlyticsService`/`CrashlyticsExtensionsTest` e deps `firebase-crashlytics`(GitLive)+
      `firebase-crashlytics-android`. `KmpLib.init` não chama mais `CrashlyticsHolder`.
- [x] **Testes:** `CrashReporterTest` (8) via `FakeCrashReporter` (não inicializa Sentry real). Compilação
      Android + `testDebugUnitTest` + `publishToMavenLocal` (2.75.0) OK em Linux.
- [ ] **Consumo (dev-mobile):** apps incluem `crashReporterModule` e chamam `init(CrashReporterConfig(dsn=
      SENTRY_DSN,...))` no bootstrap; iOS adiciona Sentry Cocoa via SPM. iOS: linkagem final no host macOS.

### 2.76.0 — Push own-stack sem cerimônia Firebase por app — módulo `push` (17/jul/2026)
> SPIKE own-stack T2 (piloto Meu Barbeiro). Elimina `google-services.json`/`GoogleService-Info.plist`/
> plugin google-services/`processDebugGoogleServices`, MANTENDO o projeto central `code-cacto`. ADITIVO e
> reversível: `PushNotificationService`/`PushNotificationListener`/`KmpPushNotificationService` (KMPNotifier)
> INTACTOS; os 4 apps legados (influencer/locadora/meu-advogado/super8) NÃO mudam. Android = FCM com init
> MANUAL do FirebaseApp; iOS = APNs-direto (sem FCM/plist), onde o KMPNotifier sai do caminho.

- [x] **Ponto de extensão comum (commonMain, expect/actual):** `createPushNotificationService(listener)`
      (Android⇒`KmpPushNotificationService`/KMPNotifier; iOS⇒`ApplePushNotificationService`/bridge APNs) +
      `createLocalPushNotifier()` (foreground local: Android⇒`LocalNotifier` do KMPNotifier; iOS⇒
      `UNUserNotificationCenter`). Substitui o `NotifierManager.getLocalNotifier()` chamado direto (ausente no iOS).
- [x] **Android — init MANUAL (androidMain):** `initFirebaseForPush(context, AndroidFcmAppId)`
      (`FirebaseApp.initializeApp`+`FirebaseOptions`, idempotente) antes de `NotifierManager.initialize`.
      `AndroidFcmAppId.PerApp` (DEFAULT, App ID próprio no console `code-cacto` sem json) / `.Shared`
      (`projectId="code-cacto"`, `gcmSenderId="234743070333"`; atalho opt-in). `firebase-messaging` já é
      transitivo do KMPNotifier-android — sem plugin google-services.
- [x] **iOS — bridge APNs (iosMain, `@ObjCName("ApplePushBridge")`):** `onApnsToken`/`onApnsRegistrationFailed`/
      `onRemoteNotification(userInfo,wasTapped)`/`currentToken` alimentados pelo `AppDelegate` → mesmo
      `PushNotificationListener`. 3 casos cobertos (foreground/background-tap/cold-start-tap; deep link
      preservado). `subscribeToTopic`/`unsubscribeFromTopic` = no-op-sucede (tópico é do backend).
- [x] **Lógica pura testável (commonMain):** `PushEventRouter.dispatch` + `PushPayload.title/body`. Testes
      `PushEventRouterTest` (4) + `PushPayloadTest` (5) = 9 (`:kmplib:testDebugUnitTest` verde). iosMain
      (bridge + `UNUserNotificationCenter`) validado por inspeção (link real no Mac).
- [ ] **Migrar consumidor piloto:** Meu Barbeiro — Android: `initFirebaseForPush(...)`+`NotifierManager.initialize`
      no `Application`, remover plugin google-services/json; iOS: cablar o `AppDelegate` ao `ApplePushBridge`.
      Com o dev-mobile, quando o fundador liberar (plano no handoff). Demais apps: sem ação.

### 2.74.0 — Cliente de autenticação PRÓPRIA (own-auth, e-mail+senha REST) — módulo `auth` (10/jul/2026)
> A peça que faz os próximos apps CodeCacto nascerem **sem Firebase** (piloto Meu Barbeiro staff). ADITIVO
> e retrocompatível: um `IAuthRepository` a mais ao lado do `AuthRepository` (Firebase). O default e todos
> os apps existentes continuam Firebase — `IAuthRepository`/`User`/`AuthException` (`firebase.auth`) NÃO
> mudaram. Contrato do backend = `backlib-auth-local` (`/v1/staff/auth`, `authBasePath` configurável).

- [x] **`EmailPasswordAuthRepository : IAuthRepository, OwnAuthService`** (pacote `auth`) — 6 endpoints
      (register/login/refresh/logout/password.forgot/password.reset), Ktor core puro + kotlinx-json manual.
      `currentUser` remontado do `sub` do JWT + email/nome capturados (backend não tem `GET /me`; não inventa
      endpoint). Operações sem endpoint (Google/Apple/updateProfile/changePassword/deleteAccount/
      sendEmailVerification/signUpWithEmail) falham **explícito**, nunca em silêncio.
- [x] **`OwnAuthTokenManager` — cofre seguro + refresh proativo single-flight.** Renova antes de expirar
      (skew 60s), `Mutex` + detecção por refresh token rotacionado (nunca 2 refresh concorrentes). Rede =
      transitório (preserva sessão); 4xx no refresh = fail-closed (derruba sessão).
- [x] **`SecureTokenStorage` (expect/actual, padrão-ouro):** Android `EncryptedSharedPreferences`
      (Keystore/AES-256-GCM, nova dep `androidx.security:security-crypto`), iOS Keychain.
- [x] **Seleção via AppConfig/DI:** `enum AuthProvider { FIREBASE, OWN }` + fábrica `ownAuth(config)` (bundle
      Koin: repository→`IAuthRepository`, service→`OwnAuthService`; `restore()` no bootstrap). Token vai ao
      Ktor via `getIdToken()`/`asDomainTokenProvider()` já existentes.
- [x] **`OwnAuthService`** (registro c/ `acceptedTerms` + `requestPasswordReset`/`confirmPasswordReset` do
      convite). Testes: 28 (`OwnAuthApiTest` 8, `OwnAuthTokenManagerTest` 9, `EmailPasswordAuthRepositoryTest`
      7, `JwtDecoderTest` 4). iosMain (Keychain) compilado no Linux desde a 2.214.0 (link/device no Mac).
- [ ] **Migrar consumidor piloto:** Meu Barbeiro trocar `AuthRepository()` (Firebase) por `ownAuth(...)` no
      `AppModule`/`DataModule` quando o fundador liberar (plano no handoff). Demais apps: sem ação.

### 2.73.0 — Fim de dia "24:00" no time picker + `AppWeeklyScheduleEditor` (`ui/calendar`, 10/jul/2026)
> Dois gaps achados ao construir a paridade do Meu Barbeiro (expediente/jornada). O `AppTimePicker`
> (relógio Material 3, 0..23h) NÃO expressa "24:00", então a correção do produto (salão que fecha à
> meia-noite = minuto-do-dia 1440) não chegava à UI; o dev-mobile improvisou um `TimeOptionField` local.
> E não havia par mobile do `WeeklyScheduleEditor` da weblib (`@codecacto/weblib/calendar`). Promovidos.

- [x] **[ITEM 1] Fim de dia "24:00" — `DayBoundaryTime.kt` (lógica pura) + `AppDayTimePicker` (UI).**
      `kotlinx.datetime.LocalTime` NÃO representa 24:00 (só 00:00..23:59); usá-lo apagava o fim de dia e o
      slot das 23:30 nunca era oferecido (bug real, D-20). A fronteira do dia trafega como **minuto-do-dia**
      (`Int`, 0..1440, `1440`=fim de dia) ou **"HH:mm" String** com "24:00" válido — NUNCA `LocalTime`.
- [x] **"24:00 só como FIM" é da API, não do consumidor.** `enum DayTimeRole { Start, End }`;
      `parseDayMinute(value, role)` devolve 1440 só para `End` e `null` para `"24:00"` com `Start`;
      `dayTimeOptions(role, stepMin)` oferta "24:00" só em `End` (Start para em 23:xx); `formatDayMinute(1440)`
      = **"24:00"** (não espelha para "00:00"). `const END_OF_DAY_MINUTE = 1440`. Distinto de
      `parseTimeOfDay`/`formatTimeOfDay` (`CalendarTime.kt`), que espelham a weblib e rejeitam 24:00.
- [x] **`AppDayTimePicker` (UI, `ui/calendar`)** — irmão do `AppTimePicker`: campo clicável + dropdown de
      "HH:mm" por passo, `role: DayTimeRole` decide se "24:00" aparece; alvos ≥48dp, `contentDescription`,
      tema por tokens. O `AppTimePicker` (relógio, instante 0..23h p/ lembrete diário) fica **intacto** —
      só ganhou nota de doc apontando o irmão. Nenhum app quebra (API do `AppTimePicker` inalterada).
- [x] **[ITEM 2] `AppWeeklyScheduleEditor` (`ui/calendar`)** — par mobile do `WeeklyScheduleEditor` da
      weblib (nomes/semântica espelhados: `WeekdaySchedule`/`TimeRange`/`RangeIssue{Empty,Inverted,Overlap}`/
      `validateDayRanges`/`applyRangesToWeekdays`/`normalizeSchedule`/`ALL_WEEKDAYS`/`BUSINESS_WEEKDAYS`/
      `WEEKEND_WEEKDAYS`/`WeekdayCopyTarget`/`WeeklyScheduleEditorLabels`). Domínio-agnóstico (expediente do
      salão OU jornada do profissional). Múltiplas faixas/dia (almoço), toggle por dia, "copiar dia" com
      presets, validação (sobreposição fronteira **aberta** 09–12/12–19 não colide, fim ≤ início, vazia).
      Usa o `AppDayTimePicker` do item 1 (fim aceita 24:00). Constante renomeada p/
      `DEFAULT_SCHEDULE_WEEKDAY_LABELS` (evita clash com a curta do `AppMonthGrid`).
- [x] **Testes** `DayBoundaryTimeTest` (8) + `WeeklyScheduleTest` (10): minuto-do-dia ↔ "HH:mm" com 24:00,
      "24:00 só como fim", opções por papel, roundtrip; sobreposição/fronteira aberta/invertida/vazia,
      copiar dia (dias úteis / vazio fecha), normalize. `:kmplib:compileDebugKotlinAndroid` +
      `:kmplib:testDebugUnitTest` verdes (1231 testes, 0 falhas). `publishToMavenLocal` 2.73.0 ok.
- [ ] **Migração do consumidor** (Meu Barbeiro `mobile/`): trocar `WeeklyScheduleField.kt` +
      `TimeOptionField` locais pelo `AppWeeklyScheduleEditor`/`AppDayTimePicker` da lib e **deletar** a
      cópia. NÃO migrado nesta entrega (há agente ativo em `mobile/`) — plano no handoff. Mapear
      `ScheduleDayDto`/`TimeRangeDto` ↔ `WeekdaySchedule`/`TimeRange` no boundary.

### 2.72.0 — Eventos órfãos no `AppTimeGridScheduler` (não sumir calado) (`ui/calendar`, 10/jul/2026)
> Bug achado pelo QA do Meu Barbeiro no `TimeGridScheduler` da weblib; o `lib-web` confirmou o MESMO
> defeito no `AppTimeGridScheduler` da kmplib e reportou. Paridade com weblib 0.64.0.

- [x] **[BUG] Evento com recurso sem coluna era descartado em silêncio.** `AppTimeGridScheduler`
      distribuía eventos com `(if (key != null) map[key] else null)?.add(e)` — um `resourceId` sem coluna
      **sumia da agenda** sem log/aviso. Cenário real: profissional desativada (sai da lista de recursos),
      mas o agendamento dela persiste → o compromisso desaparece, ninguém avisa o cliente. **Errar aqui =
      compromisso invisível.**
- [x] **API (espelha weblib 0.64.0, adapta à plataforma):** `onOrphanEvents: ((List<ScheduleEvent>)->Unit)?`
      (consumidor decide a política — só ele tem o recurso removido), `showOrphanColumn: Boolean=false` +
      `orphanColumnLabel="Sem recurso"` (coluna de fallback visível/clicável), **aviso em debug** via
      `AppLogger.w` quando há órfãos e nem callback nem coluna tratam (release = silêncio). Aditivos/retrocompat.
- [x] **Órfão × fora-da-janela** via `getColumnId: ((ScheduleEvent)->String?)?`: `null` (modo recurso,
      colunas = profissionais) → `resourceId` concreto sem coluna = **órfão**; custom (modo dia, Semana) →
      chave concreta sem coluna = **fora-da-janela** (silêncio); `getColumnId` retornando `null` = silêncio.
      Órfãos detectados contra TODAS as colunas de recurso (subconjunto compacto não gera falso órfão).
      Núcleo puro `distributeEvents(events, columnIds, isSingle, singleColumnId, getColumnId):
      EventDistribution(byColumn, orphans)` em `CalendarLayout`.
- [x] **Testes** `CalendarLayoutTest` (5 novos): resourceId inexistente → órfão; resourceId nulo → não
      órfão; modo dia + evento fora do intervalo → NÃO dispara órfão; getColumnId→null silencioso; coluna
      única absorve tudo. `:kmplib:compileDebugKotlinAndroid` + `:kmplib:testDebugUnitTest` verdes.
- [ ] **Migração dos consumidores** (Meu Barbeiro + Influencer) — coordenada em passo único pelo CTO
      (há agentes ativos nos dois repos). Não migrado nesta entrega de propósito.

### 2.71.0 — Superfícies customizáveis do tema (preto de verdade) + contraste WCAG (`ui/theme`, 10/jul/2026)
> Origem: `Meu Barbeiro/docs/design/design-system.md` §2 (D-09, preto predominante). O `devops` reportou,
> ao bootstrapar o app, que o `AppTheme` não conseguia ser preto de verdade: `AppColorPalette` só abria as
> cores de **marca** (primary…info); TODAS as superfícies eram **hardcoded** em `createDarkColorScheme`/
> `createLightColorScheme` (dark preso em `#121212`/`#1E1E1E`), e os roles `surfaceContainer*`/`surfaceDim`/
> `surfaceBright` nem eram setados (ficavam no baseline roxo-acinzentado do Material). Serve ≥2 (Meu Barbeiro
> agora; qualquer app dark/branded no futuro).

- [x] **`AppSurfaceColors`** (`ui/theme/AppColorScheme.kt`): conjunto **completo** de superfícies do
      Material 3 — `background`/`surface`/`surfaceVariant`, escala de elevação (`surfaceContainerLowest..
      Highest`, `surfaceDim`/`surfaceBright`), `outline`/`outlineVariant` e as cores `on*`. Só `background`
      é obrigatório; o resto tem **derivação coesa**: a escala de elevação é interpolada (`lerpTo`) entre o
      fundo e a superfície mais alta — mantém a família de tons (um preto que sobe em degraus quase-pretos,
      nunca o cinza-roxo do Material que apareceria se esses roles ficassem sem setar).
- [x] **`AppColorPalette` abriu `darkSurfaces`/`lightSurfaces`** (nullable, default `null`, **aditivos**).
      `null` = superfícies neutras padrão do Material (retrocompat **byte-idêntico** — nenhum app existente
      muda; testes `dark/light sem superficies mantem o esquema neutro anterior`). Informado = superfícies
      aplicadas via `ColorScheme.copy(...)` sobre o esquema base de marca (marca intacta).
- [x] **Contraste é responsabilidade da lib** (`ui/theme/ColorContrast.kt`): matemática WCAG 2.x pura
      espelhando o par web (`status-contrast.ts`) — `relativeLuminance`/`contrastRatio`/`compositeOver`
      (composição de alpha) + `pickOnColor`. As cores `on*` **não informadas** são **derivadas por
      contraste** (`pickOnColor` escolhe claro/escuro pela maior legibilidade sobre CADA superfície) — um
      `background` claro nunca resulta em texto claro ilegível. **Validação em debug:** `surfaceContrastWarnings`
      checa os `on*` passados à mão e o `AppTheme` loga (`AppLogger.w`, uma vez por paleta via `remember`)
      quem cair < 4.5:1; contornos/divisórias NÃO são checados (decorativos — WCAG 1.4.11 não se aplica).
- [x] **Testes:** `ColorContrastTest` (6) + `AppSurfaceColorsTest` (10) — retrocompat, tokens exatos do
      Meu Barbeiro (`#0A0A0A`/`#141414`/`#1F1F1F`), escala de elevação na família preta, derivação com
      contraste garantido, validação de contraste. `:kmplib:testDebugUnitTest` verde; `compileDebugKotlinAndroid` ok.
- [x] **Consumidor migrado:** `Meu Barbeiro/mobile` (`AppConfig.colorPalette.darkSurfaces` com os tokens do
      design-system; comentário do gap removido). App agora preto de verdade. Bump do ref `kmplib=2.71.0`.

### 2.71.0 — Visão MÊS + `nowColumnId` na agenda (`ui/calendar`, dev-mobile + lib-mobile, 10/jul/2026)
> Migração da agenda do Influencer para o `ui/calendar` da lib trouxe 2 gaps. Empacotado junto do tema
> na 2.71.0 (sem entrelaçar o trabalho: arquivos por caminho explícito).

- [x] **`AppMonthGrid` + núcleo puro `CalendarMonth`** (dev-mobile): visão MÊS (par de `MonthGrid.tsx` da
      weblib) — `monthGridCells(cursor)` (42 células domingo→sábado, `inMonth` spill) + `groupEventsByDay`.
      Testes `CalendarMonthTest` (3). `defaultEventColors` passou `private`→`internal` (reuso). Consumido
      pelo Influencer (`AgendaTab` visão Mês).
- [x] **`nowColumnId: String? = null` no `AppTimeGridScheduler`** (lib-mobile — GAP achado na migração):
      distinção **recurso×dia** da linha do "agora". `null` (colunas = recursos do mesmo dia) → linha em
      todas as colunas (comportamento histórico); presente (colunas = dias, visão Semana) → só na coluna de
      hoje. Sem isso, a Semana pintava a linha nos 7 dias — o Influencer contornava com `now=null` (perdia a
      linha na semana). Aditivo/retrocompatível. Regra pura `nowLineColumnIds(columnIds, nowColumnId, hasNow)`
      em `CalendarLayout`; teste (4 casos em `CalendarLayoutTest`: todas/uma/inexistente/sem-agora). Paridade
      weblib 0.61.0. KDoc documenta a distinção recurso×dia (origem do bug).
- [x] **Consumidor restaurado:** `Influencer/mobile` (`AgendaTab.kt` visão Semana) — `now = nowDateTime()`
      + `nowColumnId = today().toString()`; linha do "agora" de volta, só na coluna de hoje.
      `:composeApp:compileDebugKotlinAndroid` verde.

### 2.70.0 — Calendário/agenda do Meu Barbeiro (`ui/calendar`, O0-1b, 10/jul/2026)
> Origem: `Meu Barbeiro/docs/design/wireframes.md` (§0) + `docs/arquitetura/plano-tecnico.md` §6 + G-02.
> **Par mobile de `@codecacto/weblib/calendar` (weblib 0.59.0)** — nomes/semântica espelhados
> (`ScheduleEvent`/`ScheduleResource`/`ScheduleBlock`/`BusinessWindow`/`CalendarViewMode`/`TimeSlot`/
> `WorkRange`/`MinuteRange`). Diferença de plataforma documentada: o mobile recebe `LocalDateTime`
> (parede local por construção, sem `Instant` — evita o incidente R8) em vez de `Date | ISO string`.

- [x] **G-02a-M — `AppTimeGridScheduler`** (`ui/calendar/AppTimeGridScheduler.kt`): grade com N colunas de
      recurso OU coluna única, blocos por **minuto real** (`top`/`height` ∝ duração — NÃO balde-de-hora do
      Influencer), **lanes** de sobreposição, off-hours (sombra), bloqueios (hachura via Canvas), buffer
      (rabo esmaecido), linha do "agora", **janela derivada** dos dados. Responsivo (`LocalIsCompact`):
      telefone = 1 recurso por vez (chips) / timeline única; tablet = colunas lado a lado + scroll-x com o
      eixo de hora rolando junto. Domínio-agnóstico (cor por `eventColors`/`renderEvent`), a11y
      (`contentDescription`, alvo ≥44dp), tema por tokens.
- [x] **G-02b-M — `AppSlotPicker`** (`ui/calendar/AppSlotPicker.kt`): grade de chips de horário livre/ocupado
      via `FlowRow`, mobile-first (alvo ≥48dp), a11y com motivo do indisponível. Renderiza `TimeSlot` do
      motor §8 OU de `generateTimeSlots` — não decide disponibilidade.
- [x] **Lógica pura testável (sem Compose)** em `commonMain`: `CalendarTime` (parede local,
      `toMinuteRange`/`durationMinutes`/`parseCalendarDateTime`), `CalendarLayout`
      (`computeTimeWindow`/`positionInWindow`/`packLanes`/`packEventLanes`/`offHoursRanges`/`hourTicks`),
      `CalendarSlots` (`generateTimeSlots`/`availableSlots`), `CalendarRange`
      (`addDays`/`startOfWeek`/`calendarRange`/`navigateCursor`). **35 testes** (`Calendar*Test`, JVM):
      posição por minuto, lanes, slots, janela derivada, navegação de datas.
- [ ] **Pendente (não bloqueia a Onda 2):** migrar o Influencer (`AgendaTab.kt`) para consumir o
      `AppTimeGridScheduler` em modo recurso-único (prova de genericidade, D-10) — depende do dev-mobile;
      deletar `AgendaMode`/`DayModeView`/`gridHourOf`. Visões Semana/Mês e o `MonthGrid` mobile ficaram
      **fora do escopo desta entrega** (a agenda Dia é o coração); avaliar port do `AgendaTab` quando o app
      do Meu Barbeiro pedir Semana/Mês.

### 2.69.0 — ConnectivityObserver idempotente + guarda de host + capacidades vendáveis (08/jul)
> Origem: uso real da 2.68.0 nos 5 apps que a consumiram no mesmo dia.

- [x] **[BUG] `ConnectivityObserver.start()`/`stop()` não eram idempotentes.** Achado pelo QuemMeDeve ao
      cablar o `ConnectivityGate` sobre o observer que o `RestCrudSyncEngine` já iniciara: o 2º `start()`
      **registrava um segundo `NetworkCallback`** (vazamento; no limite, `TooManyRequestsException` do
      Android) e o `onDispose` do gate chamava `stop()`, **matando o observer do auto-sync**. A API convidava
      ao erro — o app só escapava usando o overload sem observer (que cria o seu próprio, duplicando o
      monitor). **Desenho novo:** contagem de referência (`ActivationRefCounter`, commonMain puro) —
      `start()` liga o monitor nativo só na transição 0→1, `stop()` desliga só na 1→0, `stop()`
      desemparelhado é no-op. Política em commonMain; plataforma isolada no `internal expect class
      PlatformConnectivityMonitor` (Android `NetworkCallback`, iOS `NWPathMonitor`), cada `actual`
      idempotente por construção (defesa em profundidade). `refresh()` agora **preserva** o valor corrente
      quando a plataforma não sabe informar (nunca inventa "offline"); no iOS devolve o último estado
      empurrado pelo `NWPathMonitor` em vez de no-op. API pública inalterada (+ `isObserving`).
      Testes `ConnectivityObserverTest` (7).
- [x] **[BUILD] `publishToMavenLocal` produzia módulo Gradle incoerente no Linux.** Os alvos
      `iosX64/iosArm64/iosSimulatorArm64` eram declarados sempre; fora do macOS o KGP os desabilitava
      (`kotlin.native.ignoreDisabledTargets=true`), mas o `kmplib-<v>.module` ainda anunciava as variantes
      `iosArm64ApiElements-published` etc. com `available-at` para artefatos `kmplib-iosarm64`/`-iosx64`/
      `-iossimulatorarm64` **que nunca eram publicados** — o fallback `mavenLocal` de um clone isolado
      quebrava (reportado pelo MinhasVacinas). **Fix (padrão-ouro):** guarda de host com
      `HostManager.hostIsMac` (a mesma checagem do KGP) — alvos Apple **condicionais ao host**, nunca
      desativados; escape hatch `-Pkmplib.forceAppleTargets=true`. Fora do macOS o publish sai com
      `commonMain` + Android, módulo coerente (5 variantes, zero `available-at` órfão).
      - ⚠️ **Consequência conhecida:** com **um único alvo** o KGP não gera klib de metadata → o jar raiz
        publicado no Linux sai vazio (só `kotlin-project-structure-metadata.json`). Sem impacto prático
        (num host Linux o app consumidor também só tem Android habilitado, e resolve `kmplib-android`),
        mas **release oficial tem que sair de um Mac**: adicionada guarda que **falha** qualquer tarefa
        `*MavenCentral*` em host não-macOS.
- [x] **`platform/PlatformCapability` + `CapabilityFeature` + `ui/components/CapabilityGate`.** O
      `PlatformCapabilities` (2.68.0) já declarava a dívida iOS, mas o app ainda podia **vender** o que não
      tem — ChamadaFacil anuncia "Exportar PDF" como destaque do plano **Pro** e no iOS o gerador lança.
      Agora o destaque/menu se atrela à capacidade (`"Exportar PDF" requiring PdfGeneration`) e
      `availableValues()` o remove no alvo onde a feature não existe. Testes `PlatformCapabilityTest` (6).
- [x] **[BUG] Selo de plano do paywall era roubável — `toPaywallPlans`.** Auditoria disparada pela
      lib-web (weblib 0.58.0 achou 5 falhas na mesma família). Confirmadas no mobile, com nuances:
      1. **duração desconhecida** não virava `Int.MAX_VALUE` (a lib nunca teve `planDurationMonths`), mas
         era pior: o plano **sumia do paywall** (`durationMonths == null ⇒ omitido`) — o usuário não
         conseguia comprar. Agora: `null` ⇒ visível/assinável, **último**, **inelegível ao selo**.
      2. **Lógica duplicada** nos dois overloads de `toPaywallPlans` (e hardcoded em MinhaOS
         `features/paywall/PaywallScreen.kt:99`, `highlighted=false/true` literais). Extraída para a fonte
         única **`withDerivedHighlight(plans, forcedPlanId?)`**, pública — o app monta os `PaywallPlan` e
         a lib deriva ordem+selo. O `isRecommended` de entrada é **descartado**.
      3. **Rebaixar intervalo não-canônico para mensal** (mentira de preço "R$ 53,90/mês"): não existia,
         porque a lib ignora `Plan.intervalo` e usa `durationMonths`. Documentado para não regredir; o
         `durationLabel` de um trimestral diz "3 meses", nunca "mensal".
      4. **Selo indo para o Grátis** em empate de duração: `PaywallPlan.isFree` (novo) + `Plan.isPaidPlan`
         (free **ou preço zero**) ⇒ o grátis nunca é elegível. `preco` nulo/branco **não** é grátis (no
         gold-standard o preço vem da loja).
      5. **`lifetime` com `durationMonths = 1200` vencendo o anual**: real (dado cru do admin-api). Agora a
         **loja manda na duração** (`PurchasePackage.durationMonths`; `LIFETIME ⇒ null`) e do catálogo só
         se aceita duração **canônica**. Novo `enum PlanInterval { Monthly(1), SemiAnnual(6), Yearly(12) }`
         (`monetization/entitlement`) = whitelist da constituição; `isHighlightEligible` = ativo + pago +
         canônico. **Nenhum elegível ⇒ nenhum selo.** `forcedPlanId` só é honrado se elegível (senão cai no
         default — hardcode obsoleto não deixa o paywall sem selo). Correlação Plan×Package ganhou fallback
         por `storeProductId`, para o não-canônico ainda achar seu preço e aparecer.
      `PaywallPlan` ganhou `durationMonths: Int?` e `isFree: Boolean` (aditivos, com default).
      Testes `PaywallPlanMapperTest` (36 — as 4 combinações válidas, trimestral, lifetime residual,
      grátis empatado, preço branco, forçado inelegível, ordem estável dos não-canônicos).
      **Migrar:** MinhaOS (`PaywallScreen.kt:99` → `withDerivedHighlight`); Super 8 / LocAki podem largar
      o `recommendedStoreProductId` (o default já dá o selo à maior duração).
- [x] **Dívida iOS auditada e honesta:** os **9** geradores de PDF `iosMain/.../pdf/*.ios.kt` lançam
      `OsPdfNotSupportedException`/`ReciboPdfNotSupportedException` (verificado); `PdfRasterizer.ios` é real;
      as 2 sobrecargas de `CameraView.ios` desenham placeholder e **nunca** chamam o callback (não lançam,
      não silenciam — a UI diz que só existe em iOS nativo). Catálogo já marca ambos como stub.
      Permissão de câmera no iOS é real (`PermissionManager`), não stub.

**Aberto (precisa de host macOS):** implementar os 9 geradores de PDF iOS com **CoreText**
(`CTFramesetter`/`CTLine`) dentro de `UIGraphicsPDFRenderer`; implementar `CameraView.ios`
(`AVCaptureSession` + `AVCapturePhotoOutput` + Apple Vision). Ao pagar cada dívida, virar o flag
correspondente em `PlatformCapabilities.ios.kt` — nenhum app precisa mudar.

### 2.68.0 — Baseline de resiliência/UX + gate de cota offline + fronteira de tempo (08/jul)
> Origem: auditoria dos 28 apps do Onboarding. Todos os itens abaixo estavam duplicados em ≥2 apps.

- [x] **`ui/components/ErrorState` (rolável, com retry).** A lib só tinha `ErrorModal` (bloqueante, p/
      falha de **ação**) e `EmptyState` (sucesso com zero itens) — resultado: **falha de rede virava lista
      vazia silenciosa** em ~8 apps da onda (MinhaAgenda, Meu Plantão, MinhasVacinas, MinhaOS, QuemMeDeve,
      ChecklistVeicular, Esquecido, AmigoSecreto). Promovido de MinhaFrota (`ListStateComponents.kt`) +
      MeuFrete (`core/ui/ErrorState.kt`). **Rolável** (`ScrollableFillBox` — o gesto de pull-to-refresh só
      chega ao `PullToRefreshBox` se o filho rolar; e o conteúdo continua alcançável com teclado aberto).
      Também `OfflineErrorState` (atalho p/ falha de rede). Tokens do tema, `AppButton` reusado,
      `ErrorStateTexts` i18n.
- [x] **`ui/components/SearchTopBar` + `FilterIconButton`.** Padrão inegociável ([[search-topbar-android]],
      [[filters-topbar-icon]]): busca = **lupa no top bar** que revela o campo; filtros = **funil com badge**.
      Ninguém tinha — todos improvisavam `AppTextField` inline abaixo da barra (MinhaAgenda
      `ClientesListaContent.kt:73`, Exiba `OutdoorListContent.kt:64`, NúmerosDaSorte, MinhaDespensa
      `PantryScreen.kt:94`). `SearchTopBarState` hoisted (fechar limpa a query), foco automático,
      `filterBadgeLabel` cap "9+". Testes `SearchTopBarStateTest` (6).
- [x] **`ui/components/RefreshableBox` + `SyncRefreshBox` (pull-to-refresh).** Zero apps tinham wrapper;
      alguns usavam `PullToRefreshBox` cru. `RefreshableBox` = wrapper fino sobre o componente **oficial**
      do Material 3 (padrão-ouro; a lib não reimplementa gesto/indicador). `SyncRefreshBox` é a variante
      **offline-first**: o gesto dispara `RestCrudSyncEngine.syncNow()` (drena a outbox → depois reconcilia),
      não um mero refetch; sem rede, encerra o indicador na hora e chama `onOffline()` (a outbox fica
      intacta e o engine sincroniza sozinho ao reconectar). Decisão pura `resolveRefreshAction` testada
      (`RefreshableBoxTest`, 4).
- [x] **`monetization/quota/OfflineQuotaGate` + `DailyQuotaStore` + `QuotaRules` + `PremiumSource`.**
      O MESMO gate estava em 4 apps offline (Esquecido, ChamadaFacil, MundoBandeiras, NúmerosDaSorte
      `CotaDiariaLocal`). Promovido o denominador comum, cobrindo os **dois formatos** de limite:
      consumível diário (`tryConsume` + espelho dia-aware) e estrutural/lifetime (`assertStructural`,
      contagem do domínio). ADR-001 ponto a ponto: premium curto-circuita · servidor é a verdade quando
      existe (`assertUsage`; 402 sobrepõe o espelho e abre paywall) · **fail-open LIMITADO** (falha de rede
      libera só até o teto Free, depois bloqueia — nunca libera infinito, nunca autopromove) · `reconcile()`
      ao reconectar · app sem backend usa o espelho como gate.
      **Bug real corrigido de saída** (MundoBandeiras `core/di/AppModule.kt:90`): o gate lia `state.value`
      (snapshot do `StateFlow`) **antes** do 1º `refresh()` do RevenueCat → no cold start um assinante **Pro
      era tratado como Free e tinha a cota consumida**. Agora o sinal premium vem de `PremiumSource`;
      `EntitlementPremiumSource` **aguarda o primeiro refresh** (uma vez por processo, sob mutex) antes de
      ler o flow ([[premium-gate-revenuecat-direct]]). Testes `OfflineQuotaGateTest` (12).
- [x] **`core/time/BoundaryTime` + `EpochMillisSerializer`/`EpochMillisOrNullSerializer`.** O contrato da
      onda fixa **epoch millis (Long)**, mas backends emitem ISO-string e cada app remendou sozinho
      (`isoToMillis` no MinhasHoras, `DomainMappers.isoToEpoch` no MinhaOS, e o **pior**: PapelStudio
      `IaResultViewModel.kt:79` recarimbando com `currentTimeMillis()` — inventa instante). Conversão única:
      lê número/string-numérica/ISO (com e sem offset ⇒ UTC), escreve SEMPRE número. **Nunca inventa
      instante** (ausente/ilegível ⇒ `null`/`0`, jamais "agora"). Documenta e **impõe** a fronteira:
      `"2026-07-08"` (data de calendário — aniversário/vencimento) é **rejeitada**; use `LocalDate` com o
      serializer oficial do kotlinx-datetime. Testes `BoundaryTimeTest` (10).
- [x] **`platform/PlatformCapabilities` (dívidas iOS declaradas, não silenciosas).** `cameraCapture` e
      `pdfGeneration` = `false` no iOS. Motivo: `CameraView.ios` é placeholder (MeuEstacionamento herdou
      "foto de veículo não funciona no iPhone") e **os 9 geradores de PDF iOS lançam exceção** — o
      ChamadaFacil **vende export PDF como feature Pro** e ela não existe no iOS. Agora o app consulta o
      flag e **esconde/não vende** a feature enquanto a dívida não é paga. Mensagens dos stubs apontam para
      o flag.

#### Dívidas iOS — diagnóstico (NÃO implementável sem host macOS)
- **Correção de drift do catálogo:** a skill afirmava que `DocumentPdfGenerator` e
  `VaccinationCardPdfGenerator` eram "iOS FUNCIONAL". **São stubs.** Verificado: os 9 arquivos
  `pdf/*.ios.kt` lançam `OsPdfNotSupportedException`/`ReciboPdfNotSupportedException`. Apenas
  `PdfRasterizer.ios.kt` (renderPdfPagesToImages) é real. Catálogo corrigido.
- **Caminho gold-standard do PDF iOS:** o motivo registrado ("APIs de desenho de texto do UIKit não
  exportadas no K/N 2.x" — as categorias `NSString.drawAtPoint:withAttributes:`/`sizeWithAttributes:`)
  é real, mas **existe caminho oficial**: desenhar com **CoreText** (`CTFramesetterCreateWithAttributedString`,
  `CTFrameDraw`/`CTLineDraw`), que É exportado no Kotlin/Native, dentro de `UIGraphicsPDFRenderer` /
  `CGContext`. Layout lógico já está compartilhado (`pdf/ReciboPdfLayout.kt`, baselines em pt).
  **Não implementado aqui** porque Kotlin/Native iOS **não compila em Linux** — escrever ~9 renderers
  sem conseguir compilar nem ver o PDF seria código cego (pior que a dívida declarada). Requer host macOS.
- **`CameraView`/`rememberCameraPermission` iOS:** idem — `AVCaptureSession` + `AVCaptureVideoDataOutput`
  (OCR ao vivo via `VNRecognizeTextRequest`/Apple Vision) + `AVCapturePhotoOutput`
  (`fileDataRepresentation()` → JPEG). Núcleo de parsing (`extractPlate`) já é commonMain testado; falta só
  o pipeline nativo. Requer host macOS.

### 2.67.0 — Aviso global de "sem internet" + 2 promoções ≥2 (07/jul)
- [x] **PRIORIDADE FUNDADOR — `ui/components/ConnectivityGate` (aviso "sem internet").** App agora é
      **online-por-padrão** ([[default-online-not-offline-first]]) → todo app precisa avisar quando offline.
      Camada de UI sobre o `ConnectivityObserver` já existente (reusado, não duplicado). `ConnectivityGate`
      observa a conectividade e mostra/esconde **automaticamente** o aviso (some sozinho quando volta a
      rede). **Plugue de 1 linha** no root (dentro do `AppTheme`): `ConnectivityGate { AppNavHost() }`.
      Dois estilos: **`Modal`** (default, bloqueante — `NoInternetModal` com "Tentar novamente") e
      **`Banner`** (não-bloqueante, offline-first). Também `rememberIsOnline(observer): State<Boolean>`
      (estado p/ lógica) e `ConnectivityObserver.refresh()` novo (reavalia a rede na hora — Android
      re-consulta, iOS no-op). Textos i18n (`ConnectivityTexts`, defaults pt-BR); tokens do tema, sem
      hardcode; `AppButton` reusado. **Cablado no root da `casca-mobile` + `MinhaAgenda`** (ambos
      compilam Android). Testes `ConnectivityGateTest` (3). Catálogo atualizado.
- [x] **`monetization/entitlement/EntitlementProvider` (fachada de assinatura offline).** Idêntico em
      ChamadaFacil + CallRecorder (≥2). Promovido parametrizando `PurchaseConfig` (removida a dependência
      do `RevenueCatConfig` de cada app). `interface EntitlementProvider` + `RevenueCatEntitlementProvider`
      + `StubEntitlementProvider` (fail-closed) + `createEntitlementProvider(purchaseConfig?)`. Testes
      `EntitlementProviderTest` (4). **Migrar:** ChamadaFacil + CallRecorder (deletar cópia local, importar
      da lib — passar `if (RevenueCatConfig.temChave) purchaseConfig else null`).
- [x] **`account/AccountDeletionService` (LGPD — wipe + export + delete conta).** Idêntico em ≥3 apps
      (MinhaAgenda/MinhaOS/QuemMeDeve/Meu Plantão/MinhasHoras). Wipe atômico `DELETE /v1/me/data`, export
      `GET /v1/me/export`, delete Firebase por ÚLTIMO; `AccountDeletionResult { Completed,
      DataWipedAccountPending }`; reusa `DomainApiClient` + `IAuthRepository`; paths + textos configuráveis.
      Testes `AccountDeletionServiceTest` (5, MockEngine + fake auth). **Migrar:** os apps citados (deletar
      cópia local; MinhaAgenda usa `ContaRepository`/`me/data` próprio — adotar o serviço da lib).
- **Publicado:** `br.com.codecacto:kmplib:2.67.0` em mavenLocal (Android + metadata; iOS linka no Mac —
  expect/actual Darwin do `ConnectivityObserver.refresh()` corretos, no-op documentado).

### sync.rest — B1: perda de dados no `refresh()` sem paginação (2.66.0)
- [x] **2.66.0 — B1 (BLOQUEANTE, perda de dados) — `OfflineFirstRestRepository.refresh()` paginado.**
      **Achado:** code-review da migração do **QuemMeDeve** (Onda 3). `refresh()` fazia **1 único GET**
      (`GET {collection}`, sem `?page=&size=`) e tratava a resposta como o conjunto AUTORITATIVO:
      `descriptor.decodeList` desembrulhava só o `.data` da **página 1** (size padrão do servidor = 20) e
      `RestEntityMirror.reconcile()` fazia `deleteHard` de toda linha local **limpa** cujo `server_id` não
      viesse na resposta. **Consequência:** domínio com total de registros > size da página (ex.: devedores,
      ilimitados no plano Free) tinha **todo registro além dos 20 primeiros fisicamente apagado do espelho
      a cada `refresh()`** (chamado por list/observe/count); device novo nunca via além da página 1.
      **Correção (padrão-ouro offline-first — o espelho DEVE conter o dataset completo):**
      - `refresh()` agora **pagina o envelope `PageResponse{data,page,size,total}` até esgotar** (itera
        `page` com `?size=100` = teto do contrato, acumula TODOS os itens num mapa por id) e só então chama
        `reconcile()` sobre o **conjunto COMPLETO** — aí o `deleteHard` volta a ser seguro. Parada: página
        vazia/incompleta (`items.size<size`), `total` alcançado, ou nenhum id novo (anti-loop); `MAX_REFRESH_PAGES`.
        Erro em qualquer página **aborta sem reconciliar** (nunca deleta sobre conjunto parcial).
      - Contrato do descriptor estendido **de forma retrocompatível**: novo `fun decodePage(body):
        RestPage<T>` (itens + `page`/`size`/`total`) com **default derivado de `decodeList`** (metadados
        `null`) → descritores existentes (só `decodeList`) **compilam sem mudança** e já paginam pela parada
        por página incompleta; quem expõe o envelope sobrescreve `decodePage` p/ parada precisa por `total`.
        `data class RestPage<T>(items, page?, size?, total?)` com `hasNextPage`. Novo param de ctor
        `refreshPageSize=100` (aditivo).
      - **NÃO** adotado o paliativo "size grande num único GET" (teto 100 não resolve o caso geral e mantém
        o `deleteHard` inseguro) — a paginação real é a correção.
      - **Variante upsert-only** (candidato **C-02** ReciboFácil `refreshFirstPage(putClean)`): novo
        `refreshPage(page,size): DomainResult<RestPage<T>>` recarrega UMA página via `RestEntityMirror.mergeClean`
        (upsert, **sem** reconcile-delete) — para domínios de paginação/busca **server-side pura** (espelho =
        cache parcial). `mergeClean` = metade aditiva da `reconcile`, preserva linhas dirty.
      - **Testes** (`OfflineFirstRestRepositoryTest` 7→12, `:kmplib:testDebugUnitTest --tests "...sync.rest.*"`
        → 27/27 verdes): pagina N>size (25 itens/size 10/3 páginas) preservando TODOS; refresh só apaga o
        item genuinamente removido no servidor (não a página 2+); regressão total≤size (1 página); preserva
        dirty na reconciliação paginada; `refreshPage` upsert-only não apaga outras páginas.
      - **Publicado:** `br.com.codecacto:kmplib:2.66.0` em mavenLocal.
      - **Consumidores a revalidar (14 apps sync.rest da Onda 3):** foco **QuemMeDeve** (motivou o achado —
        re-bumpar p/ 2.66.0 e revalidar list/sync de devedores > 20). ReciboFácil pode adotar `refreshPage`
        (C-02) para as telas com paginação server-side. Demais apps: bump quando tocados (sem mudança de
        código — a correção é interna ao `refresh()` e o contrato do descriptor é retrocompatível).
- [ ] **PENDÊNCIA fora de escopo (não-B1):** `pdf.InspectionPdfDataTest` está VERMELHO no working tree
      (`defaultInspectionPdfFileName` gera `vistoria-.pdf` quando a placa é vazia; esperado `vistoria.pdf`).
      É da feature InspectionPdf (câmera 2.65, ainda não commitada), **não do fix B1** — bloqueia
      `:kmplib:koverVerify`/`test` agregado até ser corrigido pelo dono dessa feature.

### Câmera — captura de foto no OCR de placa (2.65.0)
- [x] **2.65.0 — GAP-ME-04 — `CameraView` com captura de FOTO (JPEG) no reconhecimento (motivado pelo
      MeuEstacionamento RF-15).** A `CameraView` só devolvia a placa (`onPlateCaptured`), então o app
      salvava `fotoBytes = null` e nunca guardava a foto do veículo. Padrão transversal (todo app que faz
      OCR de câmera também quer a foto do que leu). **Sobrecarga ADITIVA/retrocompatível**
      `@Composable CameraView(onCapture: (placa, jpegBytes) -> Unit, modifier)` — entrega placa
      normalizada + **JPEG** do frame (compat `image/jpeg` do Storage) de forma atômica; a antiga
      `onPlateCaptured` continua igual (sem ambiguidade — arity do lambda). **Android padrão-ouro
      CameraX:** `Preview`+`ImageAnalysis`(ML Kit)+`ImageCapture`; ao detectar a placa, `takePicture`
      (in-memory) → `imageProxyToUprightJpeg` (rotação aplicada aos pixels, q=85) → `onCapture`.
      **iOS:** placeholder honesto nas 2 sobrecargas (dívida `AVCaptureSession`+`AVCapturePhotoOutput`+
      Vision em host macOS, junto do `PlateOcrAnalyzer.ios`). Arquivos: `camera/CameraView.kt`,
      `camera/CameraView.android.kt` (refat. `CameraViewImpl`), `camera/JpegCapture.android.kt` (novo),
      `camera/CameraView.ios.kt`. Build Android + common + iOS SimulatorArm64 SUCCESSFUL; publicado
      `br.com.codecacto:kmplib:2.65.0`. Consumidor a migrar: MeuEstacionamento (`onPlateCaptured`→`onCapture`).

### Onboarding de legados — offline-first REST-CRUD (2.63.0 → multipart multi-parte 2.64.0)
- [x] **2.64.0 — GAP-CV-M-MULTIPART-01 — upload multipart de múltiplas partes nomeadas (motivado pela
      migração do ChecklistVeicular).** O endpoint de foto-prova de vistoria exige `full`+`thumb` num ÚNICO
      request multipart de partes nomeadas — o `postMultipart` (parte única, campo `file`) não atendia.
      Aditivo/não-breaking:
      - **`DomainApiClient.postMultipartParts(path, parts: List<MultipartPart>)`** + **`MultipartPart(fieldName,
        fileName, bytes, mimeType)`**. Padrão Ktor oficial (`MultiPartFormDataContent` + `formData{append}` →
        `Content-Disposition: form-data; name=<campo>; filename=<arquivo>` por parte — a forma documentada do
        Ktor, sem atalho). `postMultipart` (parte única) passou a **delegar** a `postMultipartParts` (mantém a
        assinatura antiga). Mesma resiliência do resto do cliente: host-scoped (não vaza Bearer), 401→refresh+
        retry (os bytes ficam em memória → o retry reconstrói o `MultiPartFormDataContent`, sem "stream
        consumido"), 402→Quota, 429/rede → Error.
      - **`RestUploadQueue.enqueueParts(MultipartUploadRequest)`** + **`MultipartUploadRequest(id, fileName,
        path, parts)`** — enfileira o upload multi-parte reusando a mesma fila/UI (`UploadItem`/`UploadStatus`/
        `UploadProgressItem`/`UploadQueueView`), processado por `process()`/`retry()`.
      - **Revisão (padrão-ouro):** o dev NÃO deixou atalho — a montagem multipart já era a documentada do
        Ktor e a delegação preserva compat. Nada a corrigir na implementação de rede.
      - **Testes:** `DomainApiClientTest` (7→9 — parte-única + multi-parte, ambos lendo o corpo real do
        request e conferindo que `name=full` **e** `name=thumb` viajam no mesmo request), `RestUploadQueueTest`
        (2→4 — `enqueueParts` sucesso + falha/retry). Rodado `:kmplib:testDebugUnitTest --tests
        "...sync.rest.*"` → 0 falhas. `compileKotlinMetadata` + `publishToMavenLocal` (2.64.0) OK.
      - **Consumidor:** `Onboarding/ChecklistVeicular/mobile` — re-bumpar para **2.64.0** e trocar o envio de
        foto-prova (2 partes) por `postMultipartParts`/`enqueueParts` (com dev-mobile).

- [~] **GAP-KL-M-UPLOAD-PERSIST — PARCIALMENTE ENTREGUE na 2.104.0; restou só o agendamento em
      background.** A metade que este item chamava de padrão-ouro — **persistir a referência de
      arquivo, não os bytes numa linha do SQLite** — é exatamente o que o `RestUploadOutbox` faz: o
      binário vai para o disco privado do app (`core/storage/BlobStore`) e o SQLite guarda só
      metadado. A fila sobrevive à morte do processo e é retomada no ciclo de sync (na abertura do
      app e ao reconectar).
      **O que continua ABERTO (e é o que resta deste item):** upload em **background**, com a API
      oficial de cada SO (**WorkManager** no Android, **`URLSession` background** no iOS), para a foto
      subir sem o app ser aberto. É `expect/actual` + integração com o ciclo de background do app, e
      segue como unidade de trabalho própria. **Não é correção de perda de dado** (essa foi paga na
      2.104.0) — é conveniência: hoje a foto sobe na próxima vez que o app abre com rede.
      **Ressalva registrada:** a fila do **Firebase Storage** (`firebase/storage/UploadQueue`) continua
      em memória; a divergência entre as duas irmãs, que este item queria evitar, existe hoje de
      propósito — o caminho REST-CRUD é o padrão do ecossistema e não podia esperar. Quando algum app
      exigir anexo offline **no Firebase Storage**, a saída é o mesmo `BlobStore` + um participante
      equivalente, não uma terceira fila.
      Registro original: **reportado na revisão do 2.64.0.** Hoje TANTO `firebase/storage/UploadQueue` QUANTO
      `sync/rest/RestUploadQueue` guardam requests+bytes SÓ em memória (`mutableMapOf` + `StateFlow`): se o
      app é morto no meio do upload, a fila é perdida (o usuário precisa reanexar). Decisão desta revisão:
      **NÃO é saneamento direto** desta demanda — (a) o comportamento é consistente com a irmã do Firebase
      (mudar só o REST criaria divergência), e (b) o padrão-ouro de upload resiliente NÃO é serializar bytes
      grandes numa linha do SQLite, e sim **persistir uma referência de arquivo (content URI / caminho de
      cache) + agendar upload em background com a API oficial de cada SO** (WorkManager no Android /
      `URLSession` background no iOS). Isso é uma feature transversal (expect/actual + integração com o ciclo
      de background dos apps), serve ≥2 filas/apps, e deve ser projetada como unidade — por isso backlog, não
      remendo. Escopo do item: fila de upload persistente única (Firebase Storage + REST-CRUD), retomada na
      abertura do app, e opcionalmente upload em background. Prioridade: **média** (nenhum app hoje faz upload
      de lote crítico em background; ChecklistVeicular fecha o fluxo em foreground). Registrar consumidores
      quando ≥1 app exigir retomada pós-kill.

### Onboarding de legados — offline-first REST-CRUD (2.63.0)
- [x] **2.63.0 — GAP-MH-M-SYNC-01 — bloco offline-first REST-CRUD promovido (piloto MinhasHoras da Onda 3;
      maior multiplicador do programa: repete em ~14 apps que migram Firestore→backend REST-CRUD central).**
      A `SyncEngine` `/pull`+`/push` baseada em cursor (módulo `sync`) **não encaixa** num backend REST-CRUD
      comum (`GET/POST/PUT/PATCH/DELETE` por recurso); o piloto tinha que reescrever à mão a camada
      offline-first. Promovido ao pacote **`br.com.codecacto.kmplib.sync.rest`** (coexiste com o engine
      `/pull`+`/push` — não o substitui). Itens:
      - **`DomainApiClient`** (+ `DomainResult`/`DomainTokenProvider`/`DomainApiTexts`) — cliente REST de
        domínio, Ktor core puro + Bearer Firebase, **401→refresh+retry**, **402→Quota (paywall)**, **429→
        Error** rate-limit, offline→`Error(OFFLINE_CODE)`. **Host-scoped** (lição MeuFrete: nunca vaza token
        p/ outro host). Multipart + getBytes p/ anexos.
      - **`RestEntityMirror<T>`** — espelho SQLDelight com semântica REST-CRUD (reconcile por GET, não cursor).
      - **`OfflineFirstRestRepository<T>`** (+ `RestCrudEntity<T>`) — repositório genérico offline-first:
        leitura do cache, escrita otimista online-first, outbox offline, reconcile por GET, **remap de FK**
        (id temporário local → serverId). Usado por composição.
      - **`RestCrudSyncEngine`** (+ `RestCrudSyncParticipant`) — coordenador REST-CRUD: push na ordem de
        dependência (pais→filhos com remap acumulado) + pull; auto-sync por conectividade + `syncNow()`.
      - **`RestUploadQueue`** — fila de upload multipart autenticado (reusa `UploadItem`/`UploadStatus`/UI).
      - **Decisão de design (padrão-ouro):** manter os DTOs de fio no app (o descritor `RestCrudEntity` faz
        o mapeamento domínio↔fio); Ktor core puro sem ContentNegotiation (igual aos demais serviços da lib);
        composição (não herança) nos repos de domínio p/ evitar clash de assinatura com as interfaces do app
        e permitir endpoints custom via `repo.mirror`+`api`. `RestCrudEntity.remapRefs` genérico resolve a FK
        de qualquer relação pai→filho (não acopla a empresa/lançamento).
      - **Testes:** `DomainApiClientTest` (7), `OfflineFirstRestRepositoryTest` (7), `RestCrudSyncEngineTest`
        (2), `RestUploadQueueTest` (2) = 18, todos verdes (MockEngine + `FakeSyncStore`). Suíte da lib: 1055
        testes, 0 falhas. `:kmplib:compileDebugKotlinAndroid` + `publishToMavenLocal` OK.
      - **Consumidor migrado (prova):** `Onboarding/MinhasHoras/mobile` — `EmpresaCrud`/`LancamentoCrud`
        (`RestCrudEntity`) + `HttpEmpresaRepository`/`HttpLancamentoRepository` por composição do
        `OfflineFirstRestRepository` + `HttpAnexoRepository` via `RestEntityMirror`+`postMultipart`; DI usa
        `RestCrudSyncEngine(listOf(empresa, lancamento), connectivity)`. Pontes locais `EntityMirror`/
        `SyncCoordinator`/`core.network.DomainApiClient` removidas (arquivos esvaziados — o fundador remove do
        git). `:composeApp:compileDebugKotlinAndroid` BUILD SUCCESSFUL.
      - **A migrar (mesmo padrão, na adequação de cada app com dev-mobile):** os ~14 apps 🔥 Firestore→central
        da Onda 3 (ChecklistVeicular, Exiba, MeuEstacionamento, Meu Plantão, MinhaAgenda, MinhaDespensa,
        MinhaObra, MinhaOS, MinhasVacinas, PapelStudio, QuemMeDeve, ReciboFacil, Emprestei, Salmos…): trocar a
        camada offline-first artesanal por `OfflineFirstRestRepository`/`RestCrudSyncEngine`/`DomainApiClient`.
        **Integrar ao AppConfig/DI da Casca** p/ app novo do arquétipo B/D já nascer com o bloco.
      - **Fica como ponte local (não é gap de lib):** os DTOs de fio (`*Response`/`Upsert*Request`) e os
        endpoints **custom** de cada app (ex.: `PATCH /arquivada`, `PATCH /status`, `GET /count`) — são
        contrato de domínio; a lib fornece as primitivas (`mirror`+`api`) para implementá-los sem duplicar a
        mecânica de sync.

### Onboarding de legados — gaps transversais do arquétipo A (2.62.0)
- [x] **2.62.0 — GAP-CF-M-05 — `DataLayer` canônico em `core/config` (confirmado em ≥4 apps da Onda 1:
      NumerosDaSorte, ChamadaFacil, Esquecido, DosesDeAlegria).** Cada app redefinia um `sealed interface
      DataLayer` local com variantes divergentes (`LocalOnly`/`None`/`KtorOnly(baseUrl)`/`Hybrid(baseUrl)`/
      `FirestoreOnly`) herdadas do clone da Casca. Promovido à kmplib como **`enum class DataLayer { None,
      LocalOnly, Central, @Deprecated Firestore }`** (`br.com.codecacto.kmplib.core.config`).
      - **Decisão de design (padrão-ouro):** enum (não sealed com `baseUrl`). No ecossistema atual a URL de
        dados NÃO é por-DataLayer — os endpoints centrais (apps-api/admin-api) são constantes padronizadas já
        no `AppConfig`. As variantes `KtorOnly(baseUrl)`/`Hybrid(baseUrl)` eram resíduo de casca e colapsam em
        **`Central`** (dados via backend central: `core/data`/`sync`). `None` = 100% local sem persistência de
        domínio (assets+prefs); `LocalOnly` = domínio no dispositivo (DataStore/SQLDelight). `Firestore` =
        `@Deprecated` (banido jun/2026), mantido só p/ classificar legado não migrado. Helpers `isLocal`/
        `usesCentralData`.
      - **Testes:** `DataLayerTest` (4 — isLocal/usesCentralData por valor + entries esperadas). `:kmplib:
        compileDebugKotlinAndroid` BUILD SUCCESSFUL; `testDebugUnitTest --tests *DataLayerTest*` verde.
      - **Consumidor migrado (prova):** NumerosDaSorte — removido o `sealed interface DataLayer` local do
        `AppConfig.kt`, importado o enum da kmplib; `val dataLayer = DataLayer.LocalOnly` inalterado.
        `:composeApp:compileDebugKotlinAndroid` BUILD SUCCESSFUL.
      - **A migrar (mesmo enum local → kmplib `core/config/DataLayer`):** ChamadaFacil, Esquecido,
        DosesDeAlegria (e demais apps do arquétipo A no onboarding). Atenção: DosesDeAlegria usa `None`;
        os que têm `KtorOnly(baseUrl)`/`Hybrid`/`FirestoreOnly` locais mapeiam p/ `Central` (ou `LocalOnly`).
        Fazer com dev-mobile na adequação de cada app. **Integrar ao AppConfig da Casca** (mobile) para novo
        app já nascer apontando ao enum da lib.
- [x] **2.62.0 — GAP-DA-M-08 (decisão: NÃO promover — a lib JÁ tem).** DosesDeAlegria reimplementou um
      `NotificacaoScheduler` local (expect/actual + BootReceiver) para lembrete diário recorrente, com
      comentário desatualizado ("a kmplib agenda apenas eventos únicos"). **Falso:** `platform/
      NotificationScheduler.scheduleDailyNotification(id, title, body, hour, minute, data, channelId,
      isCritical)` existe **desde a 2.17.0** (Android `AlarmManager` + reagendamento no receiver; iOS
      `UNCalendarNotificationTrigger repeats=true`). **Padrão = consumir `getNotificationScheduler()
      .scheduleDailyNotification(...)` da lib**, não reimplementar. Migração dos apps (DosesDeAlegria e
      afins) é feita na adequação de cada um, com dev-mobile — a lib não muda. Nenhum item novo de lib.

### Onboarding de legados — gaps transversais do arquétipo A (2.61.0)
- [x] **2.61.0 — GAP-NS-M-03 + GAP-NS-M-04 (piloto NumerosDaSorte, confirmados ≥2 apps offline do
      arquétipo A).** Padrão-ouro: engines oficiais (OkHttp/Darwin) + plugin oficial `Logging` do Ktor.
      - **GAP-NS-M-03 — `core/network/createHttpClient`**: factory multiplataforma de `HttpClient` Ktor
        (`expect/actual createPlatformHttpClientEngine()` — OkHttp no Android, Darwin no iOS). `HttpClientOptions`
        (timeouts 30/15/30s, `enableLogging`, `logLevel`, `installJsonContentNegotiation`, `json`) +
        `enum HttpLogLevel` + `val DefaultHttpClientJson`. ContentNegotiation OPT-IN (default OFF — serviços
        centrais usam Ktor core puro); logging opt-in delegando ao `AppLogger`. `expectSuccess=false`.
      - **GAP-NS-M-04 — `core/central/CentralServices.initialize`**: amarração única, idempotente e
        best-effort dos 3 toques públicos do apps-api (Feedback/Contact/Developer). `CentralServicesConfig`
        (projectSlug, httpClient, appVersion, appsApiBaseUrl, contactSource, userId/userEmail, gates por
        serviço) + `updateUser`.
      - **Deps novas:** `ktor-client-okhttp` (androidMain), `ktor-client-darwin` (iosMain),
        `ktor-client-logging` + `ktor-client-content-negotiation` + `ktor-serialization-kotlinx-json`
        (commonMain — negociação era só commonTest antes).
      - **Testes:** `HttpClientFactoryTest` (3) + `CentralServicesTest` (4). `:kmplib:compileDebugKotlinAndroid`
        BUILD SUCCESSFUL; `testDebugUnitTest` (novos) verde.
      - **Consumidor migrado (prova):** NumerosDaSorte — removidos `HttpClientFactory.{kt,android,ios}` e
        `NetworkBootstrap.kt` locais; `AppModule` usa `kmplib…createHttpClient`, `App.kt` usa
        `CentralServices.initialize`. App compila (`:composeApp:compileDebugKotlinAndroid` BUILD SUCCESSFUL).
      - **A migrar (mesma amarração local → CentralServices/createHttpClient):** demais apps do arquétipo A
        conforme forem onboardados (Super 8 e próximos legados offline). Fazer com dev-mobile no onboarding.

### Monetização — migração para Offerings/Packages do RevenueCat (2.56.0)
- [x] **2.56.0 — assinatura via Offerings/Packages (gold-standard RevenueCat), substitui compra por ID
      cru.** `PurchaseConfig.offeringId` (default `"default"`); `PurchaseRepository.getOfferings()` +
      `purchasePackage(packageId)`; DTO `PurchasePackage` + `enum PurchasePackageType`; `getProducts()`/
      `purchase(productId)` `@Deprecated` (mantidos p/ consumíveis); `SubscriptionPeriod` sem `QUARTERLY`.
      `PaywallPlanMapper` ganhou overload `toPaywallPlans(packages: List<PurchasePackage>, ...)` (correlação
      por `durationMonths`); overload legado por `storeProductId` `@Deprecated`. Fix no wire `PlanDto` do
      `AdminApiEntitlementRepository`: decodifica `tipo`/`durationMonths`. Android compila; testes verdes
      (novos: mapper por packages + decode tipo/durationMonths). **Consumidores a migrar (Super 8, LocAki,
      Influencer): próxima etapa, com dev-mobile.**
- [x] **2.57.0 — RESOLVIDO: reconciliação do `AdminApiEntitlementRepository` ao contrato ATUAL do
      admin-api (drift que quebrava leitura de plano/uso/entitlement via central em Super 8/LocAki/
      Influencer).** A kmplib agora bate nas rotas apps-facing `GET /v1/projects/{slug}/me/{entitlement,
      usage/{feature},plans}` (Firebase ID token Bearer; `tenant` derivado do `firebaseUid` no servidor —
      NUNCA no path/body/query), desserializa **DTO puro SEM envelope** com campos **pt**
      (`plano/features/validoAte/fonte/atualizadoEm/ativo`; `contagem/limite/restante/janelaFim`;
      `nome/preco/moeda/intervalo/ativo/tipo/durationMonths/storeProductId`). `feature` virou **segmento
      de path** (era query). Default free (200, `ativo=false`) tratado como não-premium sem erro; regra de
      SEGURANÇA "nunca autopromover" agora ancorada em `ativo` (inativo → Free). **Assinatura do construtor
      inalterada** (`httpClient/baseUrl/projectSlug/authToken/cacheTtlMillis`) → DI dos apps NÃO muda.
      **GAP de backend registrado:** não existe `POST /me/assert` (Firebase-authed); o único `assert`
      (`/v1/{slug}/{tenant}/assert`) exige service token, inviável no device. `assertUsage` NÃO inventa
      rota — degrada seguro para `AssertResult.Failed(501)` (nunca `Allowed`); o gate real de enforcement
      é o **402 na ação de domínio** (`ResponseException.quotaExceededOrNull()` → Paywall) e a UX "X de Y"
      usa `getUsage`. Testes reescritos (Ktor MockEngine): novo contrato de URLs, ausência de envelope,
      campos pt, free-default, tipo/durationMonths, degradação segura do assert. **→ dev-backend:** avaliar
      expor `POST /v1/projects/{slug}/me/assert` (Firebase-authed) se algum app precisar de pré-check de
      cota client-side; hoje não é bloqueante (enforcement server-side na ação cobre).

### Minha Voz (CAA) — TTS + grade acessível de densidade + acessibilidade de tema (origem: ux-designer 2026-07-02, `Minha Voz/docs/design/{flows,wireframes}.md`)
> App de CAA (prancha de comunicação) para quem lê/entende mas não fala (idosos/pós-AVC/afasia).
> **Acessibilidade é requisito de 1ª classe** e o app nasce da Casca (kmplib). 3 gaps de plataforma
> transversais (servem além do Minha Voz) + 1 gap menor. **NENHUM implementado ainda** — abertos para
> o lib-mobile. Ordem de prioridade: **a (TTS) → b (grade de densidade) → c (fonte/contraste) → d (idioma)**.
>
> **Status (2026-07-02 → 2.51.0):** gaps **a (TTS), b (grade de densidade) e c (fonte/contraste)
> ENTREGUES** pelo lib-mobile. Falta apenas o gap **d (GAP-MV-M-LOCALE-01, BAIXA)**, mantido em
> avaliação (regra do backlog: só com ≥2 consumidores).
>
> **Refino visual/acessibilidade (2026-07-02 → 2.52.0):** feedback do fundador sobre o Minha Voz —
> ENTREGUE pelo lib-mobile (ver item abaixo).

- [x] **REFINO-MV-2.52.0 — `CommunicationTile` colorido + alto contraste perceptível + paleta `Teal`**
      — **ENTREGUE na 2.52.0.** Dois problemas reportados pelo fundador:
      (1) tiles `Normal` usavam `surface`/`onSurface` → viravam uma "parede" branca (claro)/preta
      (escuro), sem cor. **Correção:** tons agora **PREENCHIDOS** — `Normal`→`primary`/`onPrimary`
      (sólido colorido, mudança-chave), `Quick`→`secondaryContainer`/`onSecondaryContainer` (tonal
      harmônico), `Alert`→`error`/`onError` (mantido). Extraídos helpers puros testáveis
      `enum TileColorRole`, `communicationTileRoles(tone)` e `communicationTileBorderWidth(highContrast)`.
      (2) alto contraste era imperceptível (tema claro já é quase branco/preto; HC só trocava por
      branco/preto puro). **Correção:** `AppTheme` agora provê **`LocalHighContrast`**
      (`ProvidableCompositionLocal<Boolean>`, default false); o `CommunicationTile` lê e, no HC, desenha
      **borda grossa 3.dp** (`outline`, preto no HC) em todos os tons. E o `createHighContrastLightColorScheme`
      ficou **dramático/legítimo (WCAG AAA)**: `primary` = quase-preto `#0A0A0A` (não a marca) + `onPrimary`
      branco → tile `Normal` vai de "teal" para "quase-preto + texto branco + borda preta grossa"; `outline`
      preto; `error` `#8A0000`; Quick = container cinza claro `#E6E6E6` + texto preto. HC dark coerente
      (`primary` branco). **Paleta nova `AppColorPalettes.Teal`** (CAA/Minha Voz): `primary` `#0F766E`
      (teal-700, texto branco AAA-large), `secondary` `#0D9488` (teal-600 p/ Quick), `error` `#DC2626`.
      Testes: `DensityGridTest` ampliado (11 — tom→token + borda HC) + novo `HighContrastColorSchemeTest`
      (7 — primary escuro/outline ink/Quick não some/Teal). `:kmplib:compileDebugKotlinAndroid` +
      `:kmplib:testDebugUnitTest` BUILD SUCCESSFUL; publicado em mavenLocal. commonMain (Android+iOS
      compartilham). **Consumidor a migrar:** app Minha Voz → `AppTheme(colorPalette =
      AppColorPalettes.Teal, darkTheme = false, highContrast = <pref>)`.

- [x] **GAP-MV-M-TTS-01 (ALTA — coração do app) — `TtsController` (síntese de voz nativa, expect/actual)**
      — **ENTREGUE na 2.51.0.** Novo módulo `platform/tts/`. `interface TtsController` (`state:
      StateFlow<TtsState>`, `suspend speak(text, langTag, rate=1f)`, `stop()`, `suspend
      isLanguageAvailable(langTag): TtsVoiceAvailability`, `setRate(rate)`, `release()`), enums
      `TtsState { Idle, Speaking, Error }` / `TtsVoiceAvailability { Available, MissingData,
      NotSupported }`, factory `createTtsController()` + helper Compose `rememberTtsController()`
      (release em `onDispose`). **Android:** `android.speech.tts.TextToSpeech` + `UtteranceProgressListener`
      (state), `isLanguageAvailable` mapeado por `ttsAvailabilityFromAndroidCode` (`LANG_MISSING_DATA`→
      MissingData, `LANG_NOT_SUPPORTED`→NotSupported); `TtsControllerHolder.init` no `KmpLib.init`.
      **iOS:** `AVSpeechSynthesizer` + `AVSpeechSynthesisVoice(language:)` (nil→indisponível), rate
      ancorado no `AVSpeechUtteranceDefaultSpeechRate` e clampado no intervalo do sistema. **Best-effort:
      NADA lança**; voz ausente nunca bloqueia (só reporta). Helpers puros `normalizeTtsLangTag`
      (BCP-47), `clampTtsRate` (0.5f..2f). NÃO abre tela de instalação de voz (host via
      `getUrlLauncher()`). **`speak` sem `rate` (default sentinela `Float.NaN`) usa a velocidade corrente
      de `setRate`** (helper puro `resolveTtsSpeakRate`; `rate` explícito sobrepõe só naquela fala — fix de
      code-review). Testes `platform/tts/TtsControllerTest` (14 — normalização/clamp/mapeamento/rate
      corrente vs explícita).
      `:kmplib:compileDebugKotlinAndroid`+`compileCommonMainKotlinMetadata` BUILD SUCCESSFUL; testes
      10/0/0. **actual iOS completo; klib/framework iOS pendente de host macOS (P-IOS).**
      **Seleção de voz por gênero — ENTREGUE na 2.59.0** (motivada pelo Minha Voz): `enum TtsVoiceGender
      { Female, Male }` + `fun setVoiceGender(gender)` no contrato (default `Female`; guarda estado, aplica
      nas próximas falas — mesmo padrão de `setRate`). **Best-effort:** depende das vozes instaladas; sem
      voz do gênero pedido mantém a voz padrão (não regride volume/amplificação/rate). **Android:** antes de
      sintetizar (amplificado + direto) escolhe `Voice` de `engine.voices` do locale via heurística pura
      `pickVoiceName(names, gender, langTag)`/`ttsVoiceGenderHint(name)` e faz `engine.voice = ...`.
      **iOS:** filtra `AVSpeechSynthesisVoice.speechVoices()` por idioma+`gender` (iOS 13+), senão fallback
      `voiceWithLanguage`. Testes `TtsControllerTest` 26/0/0 (12 novos p/ gênero). `:kmplib:
      compileDebugKotlinAndroid`+`testDebugUnitTest` BUILD SUCCESSFUL.

  <details><summary>Especificação original (entregue na 2.51.0)</summary>

  **GAP-MV-M-TTS-01 (ALTA — coração do app) — `TtsController` (síntese de voz nativa, expect/actual)**
      — o app precisa **falar qualquer frase** em qualquer dos 4 idiomas (pt-BR/pt-PT/en/es), sem gravar
      áudio. Padrão-ouro = API nativa do SO: **Android `TextToSpeech`**, **iOS `AVSpeechSynthesizer`**,
      via `expect/actual` (mesmo modelo dos demais `platform/*` da lib). **Transversal:** serve qualquer
      app do ecossistema que precise ler texto em voz alta (acessibilidade, leitura assistida).
      - **API commonMain sugerida** (`platform/tts/` ou `media/`): `interface TtsController {
        val state: StateFlow<TtsState>; suspend fun speak(text: String, langTag: String, rate: Float =
        1f); fun stop(); suspend fun isLanguageAvailable(langTag: String): TtsVoiceAvailability;
        fun setRate(rate: Float); fun release() }`. `enum TtsState { Idle, Speaking, Error }`.
        `enum TtsVoiceAvailability { Available, MissingData, NotSupported }`. Factory
        `createTtsController()` + helper Compose `rememberTtsController()` (release em `onDispose`).
        `langTag` BCP-47 (`pt-BR`,`pt-PT`,`en-US`,`es-ES`).
      - **Detecção de voz ausente (requisito, R-01):** `isLanguageAvailable` mapeia
        `TextToSpeech.isLanguageAvailable` (Android → `LANG_MISSING_DATA` = `MissingData`) e a
        disponibilidade de `AVSpeechSynthesisVoice(language:)` no iOS. **Best-effort:** nada lança;
        voz ausente NUNCA bloqueia (o Destaque exibe o texto de qualquer forma — fala é complemento).
        Expor também um caminho para abrir a instalação de voz do sistema no Android (Intent
        `ACTION_INSTALL_TTS_DATA`) — pode ser via `getUrlLauncher()`/callback do host, não dentro do controller.
      - **Reúso:** `AppLogger`, `StateFlow`/coroutines; NÃO recriar player (é síntese, não `AudioPlayer`).
      - **Consumo Minha Voz:** Destaque (`speak` ao abrir se "Falar em voz alta" ON, botão Repetir),
        Configurações (velocidade + "Testar voz" + status de voz), troca de idioma (revalida voz).
      - **Testes:** lógica pura de mapeamento de disponibilidade/normalização de `langTag`/clamp de rate
        (commonTest). Android/iOS actuals validados manualmente (fala) — iOS pende host macOS (P-IOS).

  </details>

- [x] **GAP-MV-M-GRID-01 (ALTA) — grade acessível de densidade variável 1/2/3 col + tile pictograma+texto**
      — **ENTREGUE na 2.51.0.** `ui/components/DensityGrid.kt` + `ui/components/CommunicationTile.kt`
      (commonMain puro). `enum GridDensity(val columns: Int) { One(1), Two(2), Three(3) }` +
      `fun <T> DensityGrid(items, density, key: (T)->Any, modifier, contentPadding=16dp,
      header: (@Composable ()->Unit)?, itemContent)` sobre `LazyVerticalGrid(GridCells.Fixed(
      density.columns))` — colunas = escolha do usuário (hoisted), NÃO do breakpoint; `header` ocupa
      todas as colunas (`GridItemSpan(maxLineSpan)`). `enum TileTone { Normal, Quick, Alert }` +
      `CommunicationTile(label, icon: ImageVector, onClick, modifier, tone=Normal, enabled=true)`:
      alvo = tile inteiro (`Modifier.clickable` + `Role.Button`), `contentDescription=label`
      (`clearAndSetSemantics`), **haptic** (`LocalHapticFeedback.performHapticFeedback(LongPress)`),
      pictograma **+** texto sempre visíveis, altura mínima generosa (≥96dp; +passo no compacto via
      `LocalIsCompact`). Tons por token (pares coesos — fix de code-review): `Alert`→`colorScheme.error`+`onError`;
      `Quick`→`secondaryContainer`+`onSecondaryContainer`; `Normal`→`surface`+`onSurface`+borda
      `outline`. **Zero cor hardcoded.** Testes `ui/components/DensityGridTest` (3 —
      `GridDensity`→colunas). Consumo Minha Voz: Home (grade + faixa urgente) e Categoria.

  <details><summary>Especificação original (entregue na 2.51.0)</summary>

  **GAP-MV-M-GRID-01 (ALTA) — grade acessível de densidade variável 1/2/3 col + tile pictograma+texto**
      — a prancha (Home/Categoria) é uma grade de **alvos enormes** (≥64dp, muito maiores no modo 1 col)
      com **pictograma + texto** e densidade **escolhida pelo usuário** (1 = um botão enorme por vez;
      2/3 = grade), **persistida**. Hoje a lib só tem `LazyVerticalGrid` cru + `gridColumns()` por
      breakpoint — **não cobre**: (1) densidade como *escolha explícita do usuário* (não só do
      `LocalIsCompact`), (2) tile acessível de comunicação com alvo garantido + haptic + rótulo p/ leitor
      de tela. **Candidato a preset acessível reutilizável** (qualquer app "board/launcher" acessível).
      - **API sugerida** (`ui/components/`): `enum GridDensity(val columns: Int) { One(1), Two(2),
        Three(3) }`; `fun <T> DensityGrid(items: List<T>, density: GridDensity, key: (T)->String,
        itemContent: @Composable (T)->Unit, modifier, contentPadding, header: @Composable (()->Unit)? )`
        — colunas = `density.columns` (independe do breakpoint; alvo mínimo grande garantido, aumenta no
        1 col). `CommunicationTile(label: String, icon: <pictograma>, onClick, modifier, tone:
        TileTone = Normal, enabled = true)` com `enum TileTone { Normal, Quick, Alert }` — `Alert` usa
        `AppColors.current.error` (faixa urgente); alvo de toque = tile inteiro (`Role.Button`),
        `contentDescription` = label (leitor de tela), **haptic** no toque, pictograma **+** texto
        sempre visíveis. Cores 100% por tokens (`MaterialTheme.colorScheme`/`AppColors.current`), zero
        hardcode. Toggle de densidade fora do componente (top bar/`SegmentedControl`), estado hoisted.
      - **Reúso:** `LazyVerticalGrid`/`LazyColumn` de foundation, `LocalIsCompact` (ajuste fino de padding/
        alvo), `AppColors`; espelha a filosofia data+slot dos componentes de lista existentes
        (`MultiSelectList`/`TimelineList`).
      - **Consumo Minha Voz:** Home (grade + faixa urgente + respostas rápidas), Categoria (subtemas).
      - **Testes:** `gridColumns`/mapeamento de `GridDensity` (pura, commonTest).

  </details>

- [x] **GAP-MV-M-A11Y-01 (MÉDIA) — escala de fonte global + tema de alto contraste no `AppTheme`**
      — **ENTREGUE na 2.51.0** (aditiva, retrocompatível). `AppTheme` ganhou `fontScale: Float = 1f`
      e `highContrast: Boolean = false` (últimos params antes do `content`; defaults = comportamento
      atual, nada quebra). `fontScale` multiplica toda a `AppTypography` via `scaleTypography(
      typography, fontScale)` (helper puro em `AppTypography.kt`, clampado) e é exposto em
      `LocalFontScale`. Novo `enum AppFontScale(val scale) { Small(0.9f), Medium(1f), Large(1.3f),
      ExtraLarge(1.6f) }` (+ `next/previous/fromScale`) + `clampFontScale` (0.8f..2f) em
      `ui/theme/AppFontScale.kt`. `highContrast=true` seleciona `createHighContrastLightColorScheme`/
      `createHighContrastDarkColorScheme` (AAA ≥7:1: superfícies branco/preto puro razão ~21:1,
      bordas fortes, primária da marca preservada como acento) em `AppColorScheme.kt`. Testes
      `ui/theme/AppFontScaleTest` (9 — degraus/next/previous/fromScale, clamp, `scaleTypography`
      multiplica/identidade em 1f/aplica clamp). Consumo Minha Voz: Configurações (fonte P/M/G/GG +
      Alto contraste on/off) → `AppTheme(fontScale=, highContrast=)` no root.

  <details><summary>Especificação original (entregue na 2.51.0)</summary>

  **GAP-MV-M-A11Y-01 (MÉDIA) — escala de fonte global + tema de alto contraste no `AppTheme`**
      — acessibilidade pede **tamanho de fonte ajustável (global)** e **alto contraste** como
      preferências, aplicáveis à árvore inteira. Hoje `AppTheme(darkTheme, colorPalette, fontFamily,
      content)` **não** tem `fontScale` nem paleta de alto contraste (existe só o precedente
      `ReaderFontSize` S/M/L/XL 0.85–1.6× no `ui/reader`, restrito ao leitor). **Padrão da casa**
      (útil além do Minha Voz — qualquer app com público de baixa visão).
      - **API sugerida (aditiva, retrocompatível):** `AppTheme(..., fontScale: Float = 1f,
        highContrast: Boolean = false, content)`. `fontScale` multiplica a `AppTypography`
        (reaproveitar a escala `ReaderFontSize` como base — ex.: `enum AppFontScale(val scale: Float) {
        Small(0.9f), Medium(1f), Large(1.3f), ExtraLarge(1.6f) }`) e/ou provê um `LocalFontScale`.
        `highContrast=true` seleciona um par de `ColorScheme` de **contraste máximo** (WCAG AAA:
        onSurface/surface com razão ≥7:1, bordas fortes) derivado da paleta — não uma cor nova hardcoded.
        Defaults preservam o comportamento atual (nenhum consumidor quebra).
      - **Reúso:** `createAppTypography`, `AppColorPalette`/`create*ColorScheme`, `ReaderFontSize` como
        referência de degraus. Persistência fica no app (prefs).
      - **Consumo Minha Voz:** Configurações (Tamanho da fonte P/M/G/GG + Alto contraste on/off) →
        alimentam `AppTheme(fontScale=, highContrast=)` no root; reflete em todas as telas na hora.
      - **Testes:** clamp/mapeamento de `AppFontScale` → typography (pura).

  </details>

- [ ] **GAP-MV-M-LOCALE-01 (BAIXA/menor) — seletor de idioma mobile com bandeira (paridade do `LocaleSwitcher` web)**
      — a weblib tem `LocaleSwitcher` (bandeira SVG), a kmplib **não** tem equivalente mobile. Minha Voz
      (e futuros apps i18n) precisa de um seletor de idioma com bandeira em Configurações/Menu.
      **Avaliar antes de implementar:** pode ser um componente enxuto (`LanguageSelector(current,
      options: List<AppLocale(tag, label, flag)>, onSelect)` sobre `AppBottomSheet`) **ou** ficar no app
      até ≥2 consumidores (regra do backlog — não implementar especulativamente). i18n em si segue o
      padrão-ouro Compose Resources (não é gap). Registrar como candidato; decisão lib-mobile/CTO.

### Padronização de planos de assinatura — oferta do admin-api → paywall (origem: fundador 2026-06-30 → 2.50.0)
- [x] **`Plan` ganhou `tipo`/`durationMonths` + `PaywallPlanMapper` (oferta padronizada → `PaywallPlan`)** —
      Fase 2 (mobile) da padronização de planos. O backend (Fase 1, já commitada) faz
      `EntitlementController.plans()` devolver a OFERTA do projeto (só planos ativos, ordenada) com campos
      ADITIVOS por plano: `tipo` ("MENSAL"|"SEMESTRAL"|"ANUAL"), `durationMonths` (1|6|12) e
      `storeProductId`. Esta fase consome isso na lib, **sem tocar backend/web**.
      - **`monetization/entitlement/Entitlement.kt` — modelo `Plan`:** campos novos **ADITIVOS, NULLABLE,
        `@Serializable` com defaults** (retrocompatíveis — não quebram consumidores nem payloads antigos):
        `@SerialName("tipo") val tipo: String? = null` e `@SerialName("durationMonths") val durationMonths:
        Int? = null` (`storeProductId` já existia). Regra do ecossistema: **só 3 tipos — MENSAL(1)/
        SEMESTRAL(6)/ANUAL(12), SEM "TRIMESTRAL"** em nenhum lugar do código novo. `durationMonths` é a
        chave de ordenação da oferta.
      - **Novo `ui/screens/paywall/PaywallPlanMapper.kt`** — extensão
        `List<Plan>.toPaywallPlans(priceLabelProvider: (storeProductId)->String?, recommendedStoreProductId:
        String? = null, durationLabel: (Int)->String? = ::defaultDurationLabel): List<PaywallPlan>`.
        Compartilhado porque ≥2 apps (Super 8, LocAki) fazem este mapeamento (skill `lib-evolution`).
        Regras INEGOCIÁVEIS implementadas:
        - **Ordem FIXA Mensal → Semestral → Anual** — `sortedBy(durationMonths)` ASC explícito.
        - **Preço SEMPRE da loja (gold-standard)** — a lib NUNCA calcula preço. `priceLabelProvider`
          resolve o preço já formatado por `storeProductId` (host lê de RevenueCat/StoreKit/Play Billing)
          e vira o `PaywallPlan.priceLabel`. Plano sem preço resolvido (`null`) é **OMITIDO** (nada de "—"
          persistente).
        - **`PaywallPlan.id = storeProductId`** (chave de seleção/compra).
        - **Recomendado = maior `durationMonths` exibido** (default; catálogo NÃO tem flag `isRecommended`).
          App pode forçar via `recommendedStoreProductId`.
        - **Filtra/omite** planos inativos, free, sem `storeProductId` ou sem `durationMonths`.
        - `defaultDurationLabel(1)="1 mes"`, `(6)="6 meses"`, `(12)="1 ano"` (pt-BR, sem "trimestral").
      - **`PaywallScreen`/`PaywallContract` (2.48.0/2.49.0) NÃO mudaram** — o `PaywallPlan` produzido pelo
        mapper já casa com a tela canônica theme-driven (`headerIcon` opcional).
      - **Testes:** `ui/screens/paywall/PaywallPlanMapperTest` (commonTest, 9 casos: ordem ASC, recomendado
        default/forçado, omissão sem-preço/inativo/free/sem-FK/sem-duração, priceLabel da loja +
        highlights/durationLabel propagados, entrada vazia, durationLabel nulo). `:kmplib:testDebugUnitTest
        --tests *PaywallPlanMapperTest*` 9/0/0; `:kmplib:compileCommonMainKotlinMetadata` BUILD SUCCESSFUL.
      - **Build/publish:** bump **2.49.0 → 2.50.0** (aditivo, retrocompatível); `:kmplib:publishToMavenLocal`
        → `br.com.codecacto:kmplib:2.50.0`. **klibs iOS** pendentes de host macOS (P-IOS) — tudo commonMain
        puro, compila em iOS sem mudança.
      - **Migração (dev-mobile, com CTO):** **Super 8** e **LocAki** trocam o mapeamento local
        `Plan → PaywallPlan` por `plans.toPaywallPlans(priceLabelProvider = { id ->
        state.getStorePrice(id) })`; remover ordenação/escolha de recomendado caseiras. Bump kmplib → 2.50.0.
      - **Follow-up (NÃO implementado — backend, fora do escopo desta fase):** se o produto quiser um plano
        recomendado que NÃO seja o de maior duração, adicionar uma flag `isRecommended` (ou `destaque`) por
        plano na tabela `plans` do admin-api + expor em `EntitlementController.plans()`; o mapper já aceita
        `recommendedStoreProductId` para honrar essa escolha sem nova mudança de API mobile. Reportar a
        lib-backend.

### Paywall canônico — repaginação visual / polish (origem: fundador 2026-06-30 → 2.49.0)
- [x] **PaywallScreen repaginada (tela de pagamento PADRÃO do ecossistema)** — ajuste só de **casca
      visual**, sem tocar lógica/contrato de negócio. Resolve o feedback do fundador, mantendo o
      gold-standard: stateless, parametrizável e **100% `MaterialTheme.colorScheme`** (ZERO `Color(...)`/
      gradiente com cor fixa) — adapta à primária de cada app (ex.: teal do Super 8).
      - **Card do plano = fundo `surface` SEMPRE** (recomendado e não): removido o `primaryContainer`
        cheio que deixava o card recomendado "tudo verde". Destaque do recomendado agora vem de
        **acentos**: borda primária 2dp + **elevação 6dp** + badge proeminente. Primária só como acento
        (badge, borda, preço, ícones de check, CTA). CTA: recomendado/selecionado em `AppButton` primária
        cheia (chamada principal); demais em `OutlinedButton` de borda primária.
      - **Badge "Recomendado" proeminente** (`RecommendedBadge`): pill `Surface` cor primária com
        `shadowElevation = 4dp`, ícone `Icons.Filled.Star` + label em **bold** (`onPrimary`).
      - **Header centralizado**: `Column(Modifier.fillMaxWidth(), horizontalAlignment = CenterHorizontally)`
        (antes faltava `fillMaxWidth()`, colava à esquerda).
      - **Ícone do topo premium**: default `Icons.Filled.WorkspacePremium` (coroa) num disco discreto
        `primary.copy(alpha = 0.12f)` (não mais disco `primaryContainer` cheio com `Star`). Checks dos
        highlights também ganharam disco discreto 12%.
      - **Param novo OPCIONAL `headerIcon: ImageVector? = null`** em `PaywallScreen` **e** `PaywallContent`
        (último parâmetro, após `modifier`) — o app pode passar seu próprio ícone/logo no topo; `null`
        usa o default. **Compatível** com o host atual do Super 8 (chama por args nomeados, sem `headerIcon`).
      - **Contrato `PaywallContract.kt` inalterado** (mesmos `PaywallPlan`/`PaywallState`/`PaywallAction`/
        `PaywallTexts`); `NeedHelpSection` preservada. `LegalDisclosureSection` ganhou leve fundo
        `surfaceVariant@40%` (era `surface`) para separar do card de plano.
      - `:kmplib:compileCommonMainKotlinMetadata` BUILD SUCCESSFUL; `:kmplib:publishToMavenLocal` →
        `br.com.codecacto:kmplib:2.49.0`. Tudo commonMain puro (`material-icons-extended` já no classpath
        — `WorkspacePremium`/`Star` confirmados). **klibs iOS** seguem pendentes de host macOS (P-IOS),
        sem mudança de código necessária.
      - **Migração:** NENHUMA obrigatória — Super 8 (único consumidor) continua compilando como está. Para
        usar o ícone próprio, passar `headerIcon = ...` no `PaywallScreen` do host (opcional).

### Paywall canônico rico — convergência da PremiumScreen do Super 8 (origem: tech-lead 2026-06-30 → 2.48.0)
- [x] **Paywall fino → tela canônica RICA, stateless, parametrizável** — **ENTREGUE na 2.48.0**. A
      `PaywallScreen` da kmplib era fina/genérica e **sem consumidor** (confirmado por grep). Reescrita
      como a tela canônica de assinatura, absorvendo a riqueza da `PremiumScreen` local do Super 8
      (preço localizado da loja, disclosure legal de auto-renovação Apple/Google, restore, bloco de
      assinatura ativa, e seção "Precisa de ajuda?"). Padrão de telas de lib (`DeveloperScreen`/
      `FeedbackScreen`/`LoginScreen`): stateless, `*Texts` com defaults pt-BR, tema 100% por tokens
      (`MaterialTheme` — ZERO `Color(...)`/gradiente hardcoded), callbacks; estado fica no app.
      - **Contrato reescrito** (`ui/screens/paywall/PaywallContract.kt`; breaking interno coberto pelo
        bump, sem consumidor antes): `PaywallPlan(id, name, description?, priceLabel, pricePerMonthLabel?,
        durationLabel?, badgeLabel?, highlights, isRecommended)` — **`priceLabel` = preço JÁ FORMATADO da
        loja (gold-standard; a lib NUNCA calcula preço de Double)**. `PaywallState(plans, selectedPlanId?,
        usage: UsageSnapshot?, isPremium, subscription: SubscriptionInfo?, isLoadingPlans, isPurchasing,
        purchasingPlanId?, error?)` — reúsa `UsageSnapshot` (entitlement) e `SubscriptionInfo`
        (monetization.purchase). `PaywallAction`: `SelectPlan(planId)`/`Restore`/`Privacy`/`Terms`/
        `OpenDeveloper`/`ManageSubscription`/`Back`/`DismissError`. `PaywallTexts` i18n completo.
      - **Dois composables** (`PaywallScreen.kt`): `PaywallContent(state, onAction, texts, modifier)`
        (só conteúdo, embutível — ex.: bottom sheet de limite de uso) e `PaywallScreen(state, onAction,
        texts, snackbarHostState? = null, modifier)` (wrapper `Scaffold` + top bar voltar + slot de
        snackbar). Render: header → `UsageMeter` (se usage) → `isPremium`? bloco "assinatura ativa"
        (data dd/MM/yyyy via `formatDateBrFromMillis` + gerenciar) : cards de plano → **disclosure legal
        de auto-renovação** → restaurar → `NeedHelpSection` → card de erro.
      - **Novo componente** `ui/components/NeedHelpSection.kt` (`NeedHelpSection(title, description,
        buttonText, onOpenDeveloper, modifier)`) — card "Precisa de ajuda?" + `OutlinedButton`; serve
        qualquer tela de pagamento/assinatura; usado no rodapé do paywall.
      - **NÃO tocou** `PurchaseManager`/`EntitlementController`/repositórios de compra (só UI/contrato).
      - `:kmplib:compileCommonMainKotlinMetadata` BUILD SUCCESSFUL; `:kmplib:publishToMavenLocal` →
        `br.com.codecacto:kmplib:2.48.0` (`kmplib` metadata + `kmplib-android.aar`). **klibs iOS
        pendentes de host macOS** (P-IOS) — tudo commonMain puro, compila em iOS sem mudança.
      - **Migração (dev-mobile, Super 8):** apontar o consumo para a `PaywallScreen` da kmplib e
        descontinuar a `PremiumScreen` local. O ViewModel mapeia `PremiumPlan` → `PaywallPlan` (preço
        via `state.getStorePrice(plan)` → `priceLabel`), `SubscriptionInfo` → `state.subscription`,
        `isPremium` → `state.isPremium`; ações `SelectPlan`→`onPurchase`, `Restore`→`onRestorePurchases`,
        `Privacy`/`Terms`→abrir links legais, `OpenDeveloper`→`DeveloperScreen`/contato,
        `ManageSubscription`→`onManageSubscription`, `Back`→nav, `DismissError`→`clearError`. Textos via
        `stringResource` nos `PaywallTexts`.

### Item 5 — Camada offline-first / persistência local (origem: decisão do fundador 2026-06-27 → 2.42.0)
- [x] **DB local = SQLDelight (decisão registrada)** — avaliado SQLDelight vs Room KMP. **Escolha:
      SQLDelight 2.0.2** (já era a tecnologia do módulo `sync`; mantida). Justificativa: KMP-native e
      maduro (drivers oficiais 1ª-classe Android `AndroidSqliteDriver` + iOS `NativeSqliteDriver`),
      SQL type-safe verificado em compile-time, `Flow` reativo via `coroutines-extensions` (integra com
      Compose), zero dependência de runtime AndroidX. Room-KMP ainda arrasta o toolchain KSP/AndroidX e
      tem suporte iOS/native mais novo e menos provado no ecossistema Compose MP. **Não reintroduzir
      nada de Firestore** (removido na mesma versão).
- [x] **`sync/LocalRepository<T>` — persistência LOCAL pura (arquétipo A)** — gap real: o
      `SyncableRepository` existente exige `SyncEngine`+outbox (faz sentido só p/ arquétipo B). Apps 100%
      locais (Super 8, Calculadora BTU) não tinham um caminho limpo. `LocalRepository` reusa o MESMO
      SQLDelight (`SyncStore`/`createSyncDatabase`/`synced_entity`) gravando sempre **limpo** (`dirty=0`,
      delete físico) — sem fila de push inútil. API DAO: `observeAll`/`observeById` (Flow), `getAll`/`get`,
      `put`/`putAll`/`delete`/`clear`. Adicionado `SyncStore.getVisible(entity)` (leitura síncrona, reusa
      `selectAllVisible`) — `FakeSyncStore` atualizado. Testes `LocalRepositoryTest` (6 casos).
- [x] **`sync/RestSyncPort` — transporte REST genérico de sync sobre Ktor (arquétipo B)** — o "helper
      opcional de sync com a API central reusando o Ktor client" pedido. Impl de `SyncPort` (`pull`/`push`
      em `POST {base}{pathPrefix}/pull|push` com os DTOs de `SyncWire`), padrão Ktor core puro + kotlinx-json
      (sem ContentNegotiation), Bearer Firebase ID token. **Propaga erro** (lança) — o `DefaultSyncEngine`
      já o envolve em try/catch → `SyncResultSummary.failure` e preserva a outbox p/ retry. Remove o
      boilerplate de cada app reimplementar o transporte. Testes `RestSyncPortTest` (4 casos, MockEngine).
- **Sem bump** (acumula na **2.42.0** não publicada). `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL;
  `:kmplib:testDebugUnitTest *LocalRepositoryTest*/*RestSyncPortTest*` 10/0/0. **iOS:** nada novo de
  `actual` — `LocalRepository`/`RestSyncPort` são commonMain puro sobre os drivers SQLDelight iOS que já
  existem (`NativeSqliteDriver`); klib iOS pende de host macOS (P-IOS). **Pendência backend:** o
  contrato de fio `/sync/v1/{slug}/pull|push` precisa ser implementado no backlib/apps-api (item p/
  lib-backend) para o arquétipo B fechar ponta-a-ponta; o RestSyncPort já fala o shape esperado.

### Remoção do Firestore morto + auditoria de gaps (origem: decisão do fundador 2026-06-27 → 2.42.0)
- [x] **Firestore removido da kmplib** — decisão DEFINITIVA: SEM Firestore como armazenamento em nenhum
      projeto; Firebase fica só em **Auth** e **Crashlytics**. `firebase/firestore/FirestoreService.kt`
      (`save/get/delete/observeDocument`, `batch`, `runTransaction`) era **código morto** — nenhum
      consumidor real (grep nos 4 apps + na própria lib: Meu Advogado só o citava num comentário; nada no
      Koin; `AppReviewDialog` já usa `FeedbackService`/REST). **Removido:** o arquivo + as deps GitLive
      `firebase-firestore` (commonMain) e `firebase-firestore-android` (api androidMain) do
      `library/build.gradle.kts` + os aliases órfãos no `gradle/libs.versions.toml`. Comentários obsoletos
      corrigidos em `KmpLib.kt` e `core/data/Repository.kt`. CRUD agora é só `core/data` (REST/apps-api).
      `:kmplib:compileDebugKotlinAndroid` **BUILD SUCCESSFUL**. Bump **2.41.0 → 2.42.0** (remoção de API
      pública legada não usada; sem impacto em consumidor). Catálogo `kmplib-catalog` atualizado.
      **Pendências:** publicar (`publishToMavenLocal`/Central — fundador) e, nos apps, remover a dep órfã
      `gitlive.firebase.firestore` dos `build.gradle.kts` de Meu Advogado e LocAki (não usada; opcional,
      com dev-mobile).
- [~] **Auditoria dos gaps i18n + deep-link router** — concluída: NENHUM justifica implementação agora
      (ver detalhe na seção "Prioridade média"). i18n = já coberto pelo Compose Resources oficial (Super 8
      em produção); deep-link router = sem consumidor real. Ambos mantidos como backlog/registro.

### Hardening docs/09 M2 — Paridade iOS dos geradores de PDF (origem: 2026-06-26)
- [x] **GAP-PDF-IOS-PARITY — portar todos os renderers iOS de PDF que eram placeholder para
      `UIGraphicsPDFRenderer` real** — fecha a divergência com "paridade web=Android=iOS" e o padrão-ouro
      (API nativa, nunca "não suportado"). Antes, vários `*.ios.kt` lançavam `OsPdfNotSupportedException`.
      Agora **funcionais** (não placeholder), espelhando o layout lógico do Android e reusando as
      primitivas já comprovadas em produção (`ReciboPdf.ios.kt`/`DocumentPdfGenerator.ios.kt`/
      `VaccinationCardPdfGenerator.ios.kt`: `NSString.drawAtPoint` com conversão baseline→topo via
      `ascender`, `CGContext*`, `UIImage.imageWithData`/`drawInRect`, marca d'água via `CGAffineTransform`):
      - `OsPdfGenerator.ios.kt` — gerador BASE de OS/orçamento/recibo (página única, igual ao Android).
      - `FinanceReportPdfGenerator.ios.kt` — relatório financeiro (2 tabelas + totais, paginação).
      - `TableReportPdfGenerator.ios.kt` — tabela genérica (colunas ponderadas, zebra, paginação, marca d'água).
      - `HoursReportPdfGenerator.ios.kt` — horas extras (tabela + totais com destaque + grade de comprovantes
        com center-crop via `CGContextClipToRect`).
      - `WorkReportPdfGenerator.ios.kt` — obra (barras de progresso, grade de fotos, diário).
      - `PdfRasterizer.ios.kt` — `renderPdfPagesToImages` via `CGPDFDocument` + contexto de imagem UIKit
        (`UIGraphicsBeginImageContextWithOptions`), espelhando o `PdfRenderer` do Android (150 DPI, fundo branco).
      - KDoc do commonMain atualizado (não dizem mais "iOS: placeholder").
      - **Compilação iOS:** NÃO validável neste servidor (Linux → `compileKotlinIosSimulatorArm64` SKIPPED;
        Kotlin/Native Apple só compila em macOS). commonMain compila (`compileCommonMainKotlinMetadata`
        SUCCESSFUL). **P-IOS:** validar build do klib/framework + render visual em host macOS/CI.
        Maior risco a checar primeiro = `PdfRasterizer.ios.kt` (único sem arquivo iOS de referência;
        usa `CGPDF*`/contexto de imagem UIKit). Sem bump de versão (mesma 2.41.0 até validar em macOS).

### Influencer — Paridade web↔mobile: Mapa OSM + PDF estruturado (origem: 2026-06-19)
- [x] **GAP-INF-M-MAP-01 — mapa OSM/Leaflet multiplataforma (Android + iOS, sem chave paga)** —
      **ENTREGUE na 2.40.0**. Novo subpacote `map/osm` (distinto do `map/MapView` Google Maps/GAP-02, que
      exige API key faturável e tem iOS placeholder). **Decisão técnica:** WebView + Leaflet + tiles
      `tile.openstreetmap.org` — espelha exatamente o stack da web do Influencer
      (`web/src/components/map/MapInner.tsx`: `react-leaflet` + OSM), **sem nenhuma chave de API**, e
      **iOS funcional desde já** (`WKWebView`, não placeholder). WebView via expect/actual
      (`OsmMapWebView`): Android `android.webkit.WebView`, iOS `WKWebView` (Compose `UIKitView`).
      - **API pública (`br.com.codecacto.kmplib.map.osm`):**
        `OsmMap(markers: List<OsmMarker>, modifier, center: OsmLatLng = OsmDefaults.BRAZIL_CENTER, zoom =
        12f, height = 360.dp, onMarkerClick: (markerId: String) -> Unit = {})` (N pins — espelha
        `ClientsMap`); `OsmSinglePinMap(point: OsmLatLng, modifier, label?, zoom = 15f, height = 220.dp,
        scrollEnabled = false)` (1 pin só-leitura — espelha `SinglePinMap`); `OsmPickerMap(value:
        OsmLatLng?, onPick: (OsmLatLng) -> Unit, modifier, height = 220.dp, zoomWithValue = 15f, zoomEmpty
        = 12f)` (escolher localização por clique — espelha `PickerMap`). Modelos `OsmLatLng(latitude,
        longitude)`, `OsmMarker(id, position, title = "")`; defaults `OsmDefaults.BRAZIL_CENTER` (São
        Paulo, igual ao web) / `CITY_ZOOM` / `STREET_ZOOM`.
      - **Bridge JS→Kotlin:** template Leaflet único em `OsmLeafletHtml` (commonMain puro, testável);
        clique em pin/mapa volta por `window.kmpBridge.postMessage(json)` (Android `@JavascriptInterface`;
        iOS `WKScriptMessageHandler` + shim webkit). Parser de mensagem leniente sem kotlinx-json.
      - **Testes:** `map/osm/OsmLeafletHtmlTest` (commonTest, 10 casos: Leaflet+OSM sem key, centro/zoom,
        pins id/título, picker on/off, gestos interactive on/off, shim só-iOS, escape JSON, parse
        marker/map/inválido). `:kmplib:compileDebugKotlinAndroid` + `compileCommonMainKotlinMetadata` BUILD
        SUCCESSFUL; testes 10/0/0. **klibs/framework iOS pendentes de host macOS** (P-IOS); o `actual` iOS
        está completo (WKWebView), validar render visual em macOS.
      - **Consumo no Influencer mobile:** tela "Mapa de clientes" → `OsmMap` (mapear `ClientDto` com
        lat/lng → `OsmMarker(id, OsmLatLng(lat,lng), name)`, `onMarkerClick` navega p/ ficha); ficha do
        cliente → `OsmSinglePinMap`; form de cliente → `OsmPickerMap` (clique define lat/lng). Sem chave,
        sem dependência nova no app. Bump kmplib → 2.40.0.

- [x] **GAP-INF-M-PDF-01 — gerador de PDF de documento estruturado (Android + iOS funcional)** —
      **ENTREGUE na 2.40.0**. Novo template `pdf/DocumentPdf*` para espelhar os PDFs `@react-pdf` da web
      do Influencer (contrato de parceria, relatório mensal do cliente) — documento **multi-seção**
      genérico, distinto do `OsPdfData` (financeiro fixo "TOTAL R$") e do `TableReportPdfData` (tabela
      pura). **iOS NÃO é placeholder** (ao contrário do `TableReportPdfGenerator.ios`, que ainda lança):
      render real via `UIGraphicsPDFRenderer`/Core Graphics, espelhando o layout do Android.
      - **Modelo (`DocumentPdfData`):** `company: DocumentPdfCompany(name, phone?, email?, address?,
        logoBytes?)`, `title`, `subtitle?`, `headerInfo: List<DocumentInfoRow>` (chave→valor),
        `sections: List<DocumentSection>`, `footer?`, `watermark`/`watermarkText`. `DocumentSection`
        (sealed): `Info(title?, rows, emptyText)` / `Table(title?, columns: List<DocumentColumn>, rows:
        List<DocumentRow>, emptyText)` / `Cards(title?, cards: List<DocumentCard>, emptyText)` /
        `Paragraph(title?, text)` / `Total(title?, label, value)`. Tudo **texto já formatado** pelo app
        (dinheiro como string "R$ ..."; a lib não conhece moeda).
      - **API:** `interface DocumentPdfGenerator { fun generate(data): ByteArray }`,
        `expect fun createDocumentPdfGenerator()`, `generateDocumentPdfBytes(data)`,
        `generateAndShareDocumentPdf(data, shareHandler = getShareHandler(), fileName, shareTitle)`
        (reusa `ShareHandler`), `defaultDocumentPdfFileName(title)`. Android `PdfDocument`; iOS
        `UIGraphicsPDFRenderer` — ambos com paginação, zebra, marca d'água -45°.
      - **Viabilidade do PDF KMP fiel:** CONFIRMADA — gerador KMP nativo (não server-side). Reaproveita o
        padrão já validado de Android `PdfDocument` + iOS `UIGraphicsPDFRenderer` (mesma técnica do
        `ReciboPdf.ios.kt`, que o fundador já valida em macOS). Layout legível com as MESMAS informações
        da web (não pixel-a-pixel).
      - **Testes:** `pdf/DocumentPdfDataTest` (commonTest, 6 casos: filename sanitiza/.pdf/fallback,
        `equals` com logoBytes, composição da shape de contrato, defaults de seção). Testes 6/0/0;
        `:kmplib:publishAndroidReleasePublicationToMavenLocal` + `publishKotlinMultiplatformPublication...`
        BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.40.0`. **klib iOS pendente de host macOS** (P-IOS);
        actual iOS completo.
      - **Consumo no Influencer mobile:** PDF do contrato → `DocumentPdfData(title="Contrato de Parceria",
        headerInfo=[org/cliente], sections=[Table("Termos", plano/vigência/qtds), Total("Valor mensal")])`;
        PDF do relatório mensal → `sections=[Cards("Entregas"), Table("Conteúdos postados"),
        Info("Financeiro"), Total]`. Chamar `generateAndShareDocumentPdf(data)`.

- [G10] **Removidos os `.bak` órfãos do FilePicker** — `FilePicker.android.kt.bak` e
      `FilePicker.ios.kt.bak` (gap G10 da auditoria) deletados na rodada da 2.40.0.

### Influencer — Fase 4 Fatia A / Dashboard (origem: 2026-06-19)
- [x] **GAP-INF-M-CHART-01 — componente `BarChart`/`StackedBarChart` Compose nativo (Android/iOS)** —
      **ENTREGUE na 2.39.0**. `ui/components/BarChart.kt` (commonMain puro, sem expect/actual, sem lib de
      gráfico externa). Promovido do contorno local `RevenueBarChart` do Influencer (Fase 4 Fatia A) — 3º
      consumidor do padrão (Influencer + MeuFrete G-MF-M-04 + Locador G-M1). Espelha a API
      "data + cor + altura + emptyMessage" do `SimpleBarChart` da weblib, em **barras verticais** (layout
      de dashboard mobile "últimos N meses"); cobre **1 série** e **≥2 séries empilhadas** + legenda.
      - **API (série única):** `BarChart(data: List<BarChartEntry>, modifier, barColor =
        colorScheme.primary, chartHeight = 128.dp, valueFormatter: ((Double)->String)? = null,
        emptyMessage = "Sem dados para exibir.")`; `data class BarChartEntry(label: String, value:
        Double)` (negativo → 0).
      - **API (empilhado, ≥2 séries):** `StackedBarChart(data: List<StackedBarEntry>, modifier,
        seriesColors = [primary, secondary, tertiary], chartHeight = 128.dp, valueFormatter?,
        emptyMessage)` — cobre "recebido + a receber" do dashboard. `data class StackedBarEntry(label,
        segments: List<BarSegment>)` + `data class BarSegment(value: Double, color: Color? = null)`
        (segmentos de baixo p/ cima na ordem da lista; cor própria ou de `seriesColors` por posição;
        `valueFormatter` recebe o TOTAL da barra).
      - **Legenda:** `ChartLegend(items: List<ChartLegendItem>, modifier)` + `data class
        ChartLegendItem(label, color)`.
      - **Padrões de plataforma:** estado vazio (sem dados / tudo zero) → `emptyMessage` centralizado;
        cores via tokens do tema (`MaterialTheme.colorScheme` — **sem hardcode**); responsivo via
        `LocalIsCompact` (compacto reduz altura ~25%, barras mais finas, oculta o valor no topo); valor
        formatado por **callback do chamador** (a lib NÃO conhece moeda/domínio — `valueFormatter`).
      - **Testes:** `ui/components/BarChartTest` (commonTest, 8 casos verdes: `barChartMax`/
        `stackedBarChartMax` — maior valor, lista vazia → 0, negativo tratado como 0, soma de segmentos,
        todos zero → 0). `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:testDebugUnitTest
        --tests *BarChartTest*` 8/0/0; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL →
        `br.com.codecacto:kmplib:2.39.0` (`kmplib` metadata + `kmplib-android`; **klibs iOS pendentes de
        host macOS — P-IOS**; commonMain puro, deve compilar em iOS sem mudança; validar render visual em
        macOS).
      - **Migração (NÃO feita nesta entrega — coordenar com CTO/dev-mobile):** **Influencer** — substituir
        `RevenueBarChart`/`RevenueChartLegend`/`RevenueBar`/`toBars`/`maxStacked`/`compactMoney` locais
        (`mobile/composeApp/.../presentation/main/tabs/HomeDashboard.kt`) por `StackedBarChart` +
        `ChartLegend` da kmplib: mapear `RevenueSeriesPointDto` → `StackedBarEntry(monthLabel,
        listOf(BarSegment(received), BarSegment(toReceive)))` (mantém `monthLabelOf`/`toBar` no app, que é
        específico de domínio), `valueFormatter = { compactMoney(it) }` (mover o helper de moeda compacta
        para o app), e `ChartLegend(listOf(ChartLegendItem(recebido, colorScheme.primary),
        ChartLegendItem(aReceber, colorScheme.secondary)))`. **MeuFrete (G-MF-M-04)** e **Locador (G-M1)**
        — usar `BarChart` (série única: lucro por caminhão / receita por mês). Bump kmplib → 2.39.0 nos
        consumidores.

- [x] **Ads simplificados: remover AdMob/Firebase Ads + custom por projeto+superfície** —
      **ENTREGUE na 2.38.0**. A publicidade da kmplib passa a ser **APENAS house ads** (anúncios
      próprios via apps-api). **AdMob/Firebase Ads removidos por completo:** pacote `firebase/ads`
      (`AdManager`/`AdConfig`/`AdRemoteConfig`/`BannerAd`/`InterstitialAdController`/`AppOpenAdController`
      + holders Android/iOS + `IosAdUtils`), dep `play-services-ads`, cinterop/framework iOS
      `GoogleMobileAds` (`linkerOpts -weak_framework` + `cinterops.create` + `.def`), e a linha de
      cobertura `firebase.ads.AdManagerHolder`. Fontes Firestore legadas de ads também removidas
      (`CustomAdRepository`/`AdRoutingRepository`/`FirestoreAdStatsRecorder`) — REST é a única fonte.
      - **`ads/custom` repontado para projeto + superfície:** `CustomAdConfig` trocou `appId`/
        `placementId`/`collection` por **`projectSlug`** + **`surface`** (default "app").
        `RestCustomAdSource` agora chama `GET /public/ads?project={slug}&surface={surface}` (era
        `/public/ads/app/{appId}`). `CustomAd` SIMPLIFICADO (só `id`/`imageUrl`/`targetUrl`/`format`/
        `title`/`ctaLabel`; removidos `placementId`/`active`/`priority`/`weight`/`startsAt`/`endsAt`/
        `appId`/`appIds`). `selectAd` simplificado (rotação simples/sorteio uniforme — sem priority/
        weight/placement/janela). `CustomBannerAd`/`CustomInterstitialAd` perderam `placementId`.
      - **`ads/router`:** `AdProvider` agora só `CUSTOM`/`OFF` (ADMOB removido); `AdRouting.ALL_ADMOB`
        removido. `ManagedBannerAd`/`ManagedInterstitialAd` viraram 2 branches (CUSTOM/OFF) — API pública
        mantida (sem `placementId`).
      - **`ads/stats`:** `AdProviderTag` só `CUSTOM` (ADMOB removido); `AdFormat` sem `APP_OPEN`;
        `RestAdStatsRecorder`/`POST /public/ad-stats` mantidos.
      - **`monetization` repontado:** `MonetizationConfig` não carrega mais `AdConfig` (`AdsOnly` virou
        `data object`; `Freemium(purchase)`); `MonetizationManager` não usa mais `AdManager`/Remote
        Config — `shouldShowAds` = !premium (gate dos house ads). `KmpLib.init/setActivity/clearActivity`
        não chamam mais `AdManagerHolder`.
      - Testes atualizados (custom/router/stats); `CustomAdFiltersTest` removido (helpers de filtro
        client-side deixaram de existir). **BREAKING — migração nos apps:** trocar
        `CustomAdConfig(appId=..., placementId=...)` por `CustomAdConfig(projectSlug=..., surface="app")`;
        remover `placementId` dos composables `Custom*`/`Managed*`; trocar `MonetizationConfig.AdsOnly(ads)`/
        `Freemium(ads, purchase)` por `AdsOnly`/`Freemium(purchase)`; remover qualquer uso de
        `firebase/ads`, `AdConfig`, `AdProvider.ADMOB`, `AdRouting.ALL_ADMOB`. **iOS: republicar de host
        macOS (P-IOS)** — commonMain puro compila; remoção do cinterop GoogleMobileAds simplifica o build
        iOS. Pendência (fora do escopo): a dep `firebase-config` ficou órfã (só `AdRemoteConfig` a usava) —
        candidata a remover. Origem: simplificação de plataforma (só anúncios internos).

- [x] **Ads (house ads + routing + stats) → apps-api central (REST)** — **ENTREGUE na 2.37.0**.
      Épico "Monitoramento → banco central": os 3 caminhos de ads do kmplib saíram do Firestore
      (`custom_ads`, `app_ad_configs`, `ad_stats`) e passaram a usar os endpoints públicos do apps-api
      — mesma migração do `DeveloperInfoService`/`FeedbackService`. Interfaces preservadas
      (`CustomAdSource`/`AdRoutingSource`/`AdStatsRecorder`); só a fonte mudou (API pública dos
      composables intacta). Padrão Ktor core puro + `handleApiCall`/`ApiResult` + kotlinx-json; tudo
      best-effort.
      - **Novas sources REST (default):** `RestCustomAdSource` (`GET /public/ads/app/{appId}?placement=`),
        `RestAdRoutingSource` (`GET /public/ad-config/{appId}`), `RestAdStatsRecorder`
        (`POST /public/ad-stats`). `CustomAdConfig` ganhou `httpClient`/`appsApiBaseUrl`;
        `AdRouter.initialize`/`AdStats.initialize` ganharam `httpClient`/`appsApiBaseUrl`. Fallbacks
        `EmptyCustomAdSource`/`EmptyAdRoutingSource`/`NoopAdStatsRecorder` quando falta `httpClient`.
      - **`selectAd`:** ad com `format` em branco (caso REST) casa com banner E interstitial (placement
        decide o slot); ads Firestore (format preenchido) seguem o filtro estrito.
      - **Legado Firestore mantido como opt-in** (`CustomAdRepository`/`AdRoutingRepository`/
        `FirestoreAdStatsRecorder`) — não é mais default, mas continua injetável via `source`/`recorder`.
      - Testes: `RestCustomAdSourceTest` (8), `RestAdRoutingSourceTest` (6), `RestAdStatsRecorderTest`
        (3) — Ktor MockEngine. Origem: transversal (todo app monetizado).

- [x] **Force Update (atualização obrigatória) — módulo `appupdate`** — **ENTREGUE na 2.34.0**.
      Lado mobile do Force Update, consumindo o endpoint PÚBLICO do admin-api
      `GET /public/app-version?project=&platform=&versionCode=`. Serve todo app do ecossistema (a
      capacidade de forçar atualização é transversal de plataforma). Modelado no padrão do `feedback`
      (config com `httpClient`+`baseUrl`+`projectSlug`, best-effort tolerante a falha).
      - **API:** `AppUpdateConfig(projectSlug, httpClient, currentVersionCode, adminApiBaseUrl=
        "https://admin-api.codecacto.com.br", platform=currentPlatform)`; `AppUpdateService(config)
        .check(): AppUpdateStatus`; `sealed AppUpdateStatus { None | Soft(storeUrl?, message?,
        latestVersionName?) | Hard(storeUrl?, message?) }`; `AppVersionCheckResponse` (DTO do fio);
        UI `AppUpdateGate(config, texts, content)` + `HardUpdateScreen`/`SoftUpdateDialog` +
        `AppUpdateTexts` (defaults pt-BR).
      - **Robustez:** `check()` NUNCA lança/bloqueia — rede/timeout/4xx/5xx/corpo inválido/`action`
        desconhecida → `None` (só `action=="hard"` legítimo bloqueia). Hard = tela full-screen sem
        fechar/voltar; Soft = diálogo dispensável; None/checando = passa o `content`.
      - **Reúso (não duplicou):** `handleApiCall`/`ApiResult` (core/network), `getUrlLauncher()`
        (platform, abre a loja), `currentPlatform` (expect/actual), tema via `MaterialTheme.colorScheme`.
      - Testes `AppUpdateServiceTest` (8 — GET/query params, mapeamento none/soft/hard, action
        desconhecida/maiúscula, corpo inválido, 500 best-effort). Origem: transversal (≥2 apps).

### MinhasVacinas — Onda 3/4 (origem: ux-designer 2026-06-14, `MinhasVacinas/docs/design/wireframes.md`)
> Gaps ALTA (componente-coração + template PDF) entregues na 2.32.0; **GAP-MV-M-06 (multi-seleção em
> massa, pré-requisito da "aplicação em lote" do Rebanho, Onda 4) entregue na 2.33.0.** App KMP de
> controle de vacinas, 4 flavors (infantil/adulto/pet/rebanho). Demais gaps (M-01..M-04) seguem abertos
> no design (não promovidos nesta entrega).
>
> **Dívida pré-existente rastreada (NÃO resolvida nesta entrega):** **MV-3-S-02** — `AndroidShareHandler`
> não limpa `cacheDir/shared_files` → PDFs sensíveis (carteira/comprovante) acumulam no cache. Avaliar
> uma rotina de limpeza (TTL / limpar no `shareFile` antes de gravar, ou `cleanSharedCache()` exposto) no
> `ShareHandler` da kmplib — serve todo app que compartilha arquivo. Origem: triagem CTO
> `2026-06-14-design-minhasvacinas.md`.

- [x] **GAP-MV-M-05 — Timeline / Calendário vacinal (componente genérico)** — **ENTREGUE na 2.32.0**.
      `ui/components/TimelineList.kt` (commonMain puro, sem expect/actual). Componente GENÉRICO (não
      acoplado a vacinas) de linha do tempo/cronograma vertical — serve o calendário vacinal dos 4
      flavors + qualquer timeline do ecossistema (status de cobrança, etapas, marcos).
      - **API:** `TimelineList(items: List<TimelineItem>, modifier, onItemClick: ((String)->Unit)?,
        scrollable=true|false, contentPadding, trailingContent)`; `TimelineItem(id, title, dateLabel?,
        subtitle?, status: TimelineStatus, badgeLabel?, badgeColor?, indicatorColor?, muted, enabled)`;
        `enum TimelineStatus(None|Done|Pending|Late|Scheduled)`.
      - **Reúso (não duplicou):** badge de status compõe o `StatusBadge` existente; cores via tokens do
        tema (`AppColors.current.success/info`, `colorScheme.primary/error/onSurfaceVariant`) — **sem
        hardcode**; responsividade via `LocalIsCompact`. App mapeia dose TOMADA/PENDENTE/ATRASADA/
        AGENDADA → `TimelineStatus`. `muted=true` = linha "legado/não-agendável" (Aftosa no Rebanho).
      - `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:publishToMavenLocal` →
        `br.com.codecacto:kmplib:2.32.0`. **Consumo dev-mobile:** telas Detalhe/Carteira (6) e
        Calendário (7).
- [x] **GAP-MV-M-06 — Lista multi-seleção com seleção em massa (componente genérico)** — **ENTREGUE
      na 2.33.0**. `ui/components/MultiSelectList.kt` (commonMain puro, sem expect/actual). Componente
      GENÉRICO (não acoplado a "animal/vacina") de lista selecionável com seleção em massa para a
      "aplicação em lote" do flavor Rebanho (uma vacinação aplicada a N animais) — e qualquer fluxo de
      ação em lote do ecossistema. `AppMultiSelect` é dropdown e NÃO cobre lista grande com checkbox por
      linha + seleção em massa.
      - **API:** `fun <T> MultiSelectList(items: List<T>, key: (T)->String, selectedIds: Set<String>,
        onToggleItem: (String)->Unit, itemContent: @Composable (T)->Unit, modifier, onToggleAll:
        (()->Unit)?, enabled: (T)->Boolean = { true }, showHeader=true, selectedLabel: (Int)->String,
        selectAllLabel, clearLabel, header: (@Composable (MultiSelectSummary)->Unit)?, contentPadding)`.
        Estado de selecionados **controlado/hoisted** (`Set<String>` no chamador — a lib não guarda
        seleção). Slot de conteúdo por item genérico (consumidor renderiza a linha). Header/topbar de
        seleção opcional (contagem "N selecionados" + ação **selecionar todos / limpar**); checkbox por
        linha com alvo de toque = linha inteira (acessível, `toggleable`+`Role.Checkbox`); slot `header`
        para `FilterChipRow` (faixa etária/lote).
      - **Helpers puros (sem Compose, testáveis):** `data class MultiSelectSummary(selectedCount,
        totalCount)` (`allSelected`/`noneSelected`); `multiSelectSummary(selectedIds, enabledIds)`
        (ignora ids "fantasma" fora da lista selecionável); `toggleSelection(current, id)`;
        `toggleAllSelection(current, enabledIds)` (todos selecionados → limpa; senão → seleciona todos,
        preservando ids alheios).
      - **Reúso (não duplicou):** `Checkbox` do Material 3 (mesmo do `AppCheckbox`), `TextButton`
        temático; cores via `MaterialTheme.colorScheme` (linha selecionada = `primary` a 8% alpha; header
        = `surfaceVariant`) — **sem hardcode**; responsividade via `LocalIsCompact` (padding de linha
        maior no expandido); item `enabled=false` aparece esmaecido (alpha) e fora da contagem/seleção em
        massa. `enabled` predicado por item (animais já vacinados não selecionáveis).
      - Testes: `ui/components/MultiSelectListTest` (commonTest, 14 casos verdes: summary none/all/partial/
        ghost-id/empty, toggle add/remove/round-trip, toggleAll select-all/clear/preserva-alheios).
      - `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:testDebugUnitTest --tests
        *MultiSelectListTest*` 14/0/0; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL →
        `br.com.codecacto:kmplib:2.33.0` (`kmplib` metadata + `kmplib-android.aar`; klibs iOS pendentes
        de host macOS — commonMain puro, compila em iOS sem mudança). **Consumo dev-mobile:** tela
        Aplicação em lote (8c) do Rebanho — `MultiSelectList` da lista de animais com "Selecionar todos",
        `FilterChipRow` no slot `header`, contador no header de seleção, e `Revisar e confirmar (N)`
        usando `MultiSelectSummary.selectedCount`. **Próximo passo: dev-mobile integra na Onda 4.**
- [x] **GAP-MV-M-07 — Template PDF "Carteira de Vacinação" + base p/ comprovante Rebanho** —
      **ENTREGUE na 2.32.0**. Módulo `pdf` estendido (reusa a infra dos demais geradores).
      - `pdf/VaccinationCardPdfData.kt` (commonMain) — `VaccinationCardPdfData(holder, title, subtitle?,
        logoBytes?, columns[], items[], emptyText, generatedAtLabel, notice?, footer?, watermark,
        watermarkText?)`; `VaccinationHolder(name, lines[])` + `VaccinationHolderLine(label, value)`;
        `VaccinationColumn(label, align, weight)`; `VaccinationItem(cells[], statusColorArgb?, muted)`.
        GENÉRICO: serve carteira humana/pet E **comprovante do Rebanho** via `notice` ("documento
        organizacional, não-oficial") — sem hardcode de domínio.
      - `pdf/VaccinationCardPdfGenerator.kt` (commonMain `expect` + helpers `generateVaccinationCardPdfBytes`,
        `generateAndShareVaccinationCardPdf`, `defaultVaccinationCardPdfFileName`). **Android:**
        `PdfDocument` nativo (cabeçalho, bloco do titular, caixa de aviso, tabela paginada com colunas
        ponderadas + ponto de status, marca d'água).
      - **iOS — DIFERENCIAL (não placeholder):** `VaccinationCardPdfGenerator.ios.kt` implementado com
        **`UIGraphicsPDFRenderer`/UIKit** (modelado no `ReciboPdf.ios.kt`), paridade de layout com o
        Android. **RISCO/pendência conhecida:** validação VISUAL no iOS só em host macOS — neste ambiente
        Windows os targets iOS são desabilitados (`compileKotlinIos* = SKIPPED`) e não há klib iOS no
        mavenLocal (item de prioridade alta "Publicar artefatos iOS a partir de host macOS"). Código
        escrito por construção; **NÃO foi validado visualmente** — pende de macOS/CI.
      - Testes: `VaccinationCardPdfDataTest` (commonTest, 8 casos verdes).
      - `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:testDebugUnitTest --tests
        *VaccinationCardPdfDataTest*` 8/0/0; `:kmplib:publishToMavenLocal` →
        `br.com.codecacto:kmplib:2.32.0` (`kmplib` metadata + `kmplib-android`). **Consumo dev-mobile:**
        tela Exportar/Compartilhar PDF (9); carteira humana/pet (sem `notice`) e comprovante Rebanho
        (com `notice` + `footer` de lote/lab/validade). iOS usa fallback de texto até validar em macOS.

### sync — fix de corretude: resolução de FKs por-clientId (origem: code-review MeuFrete Onda 3, 2026-06-14)

- [x] **BUG-SYNC-01 — `SyncOp.refs` sempre `null`; FK clientId→serverId nunca remapeada** —
      **CORRIGIDO na 2.31.1**.
      - **Causa:** `DefaultSyncEngine.toSyncOp()` enviava o payload como está e fixava `refs = null`
        (apesar do comentário "remapeia refs clientId→serverId"). No offline-first real, uma filha
        criada offline (ex.: frete) referencia o **clientId local** de um pai também criado offline
        (ex.: cliente); no push o servidor gera um `id` novo para o pai → a FK (clientId local) não
        resolvia no servidor → filho rejeitado (`not_found`). O backend já sabe resolver via
        `SyncOp.refs` em ordem topológica, mas o cliente nunca populava `refs`.
      - **Fix (desenho):** (1) **`SyncableEntity<T>.refsOf(model): Map<String,String> = emptyMap()`**
        (novo, default não-quebra implementadores) — declara `{campoFkNoWire → clientIdLocal do pai}`.
        (2) `SyncRefResolver` (novo, `internal`, puro/sem I/O) decide por FK: **backfill** no payload
        quando o pai já tem `serverId` no espelho (substitui clientId→serverId direto no payload) OU
        **`SyncOp.refs`** quando o pai ainda está pendente no mesmo lote (servidor resolve em ordem
        topológica). O engine injeta o resolvedor de serverId via `store.getByClientId(...)`. Valor que
        já seja serverId no payload é preservado. (3) **Ordem de push** já respeita dependência (ordem de
        `register` → `sortedBy registryIndex`) — confirmado.
      - **Refactor de apoio:** `SyncStore` virou **interface** (impl `SqlDelightSyncStore`); `SyncStore(db)`
        preservado via `operator invoke` no companion (call-site dos apps inalterado). Permite `FakeSyncStore`
        em teste e exercitar o engine pelo caminho REAL.
      - **Testes:** `SyncRefResolverTest` (7, lógica pura) + `DefaultSyncEngineRefsTest` (4, caminho real do
        engine via `FakeSyncStore` + `SyncPort` que captura o `SyncPushRequest`): (a) pai pendente no lote →
        `refs` do filho = `{clientRef→clientId do pai}`; (b) pai já com serverId → payload do filho sai com a
        FK = serverId (backfill), `refs=null`; + entidade sem refs e pai órfão. **Pacote `sync.*` verde:**
        `testDebugUnitTest --tests "...sync.*"` → DefaultSyncEngineRefsTest 4/4, SyncRefResolverTest 7/7,
        SyncWireTest 4/4, SyncModelsTest 6/6, 0 falhas.
      - **Build/publish:** `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.31.1`
        (`kmplib` metadata + `kmplib-android`). iOS klibs validam só em host macOS (commonMain puro compila).
      - **Migração (dev-mobile, MeuFrete):** implementar `refsOf` nas entidades — freight →
        `{"clientRef" to clientRef, "truckId" to truckId}`; expense → `{"freightId" to freightId}`;
        revenue → `{"freightId" to freightId}`; truck/client → sem refs (default). Bump kmplib → 2.31.1.

### ShareHandler — fix de segurança/infra (origem: security-review, 2026-06-14)

- [x] **BUG-SHARE-AND-01 — `ShareHandler.shareFile` quebrado no Android (FileProvider ausente) +
      exceção engolida** — **CORRIGIDO na 2.31.0**.
      - **Causa:** `ShareHandler.android.kt` grava em `cacheDir/shared_files` e chama
        `FileProvider.getUriForFile(context, "${packageName}.fileprovider", file)`, mas **nenhum
        `<provider>` FileProvider estava declarado** (nem na kmplib nem nos apps) → runtime lançava
        `IllegalArgumentException` ("Couldn't find meta-data for provider"). Pior: o `catch (e:
        Exception)` **engolia** a exceção e só logava → chamador (ex.: ExportService) recebia "sucesso"
        sem nada compartilhado. Quebrava TODO compartilhamento de arquivo no Android.
      - **Fix:** (1) `library/src/androidMain/AndroidManifest.xml` (novo) declara o `<provider>`
        `androidx.core.content.FileProvider` com authority `${applicationId}.fileprovider` (placeholder
        substituído no merge do app) + `library/src/androidMain/res/xml/kmplib_file_paths.xml`
        (`<cache-path name="shared_files" path="shared_files/"/>` — só o necessário, prefixo
        `kmplib_` p/ evitar colisão). (2) `androidx.core:core` declarado explicitamente no androidMain
        (garante a classe FileProvider em runtime). (3) `shareText`/`shareImage`/`shareFile` (Android +
        iOS) agora **logam E RELANÇAM** a exceção — não reportam mais sucesso silencioso. KDoc do
        contrato comum atualizado (`@throws`).
      - **Contrato:** assinatura pública INALTERADA (segue `Unit`), mas agora **pode lançar** —
        chamadores devem envolver em try/catch. Consumidores internos (`generateAndShare*`,
        `shareCard*`) propagam naturalmente (não tinham try/catch).
      - **Colisão conhecida:** app que já declare seu próprio FileProvider com a MESMA authority
        (`${applicationId}.fileprovider`) terá conflito de provider duplicado no merge → remover o
        provider próprio (passa a vir da kmplib) ou `tools:replace`.
      - **Build/publish:** `:kmplib:compileDebugKotlinAndroid` + `:kmplib:processDebugManifest` BUILD
        SUCCESSFUL; merged manifest confirma o provider c/ `${applicationId}`; AAR publicado
        (`kmplib-android-2.31.0.aar`) contém manifest + `res/xml/kmplib_file_paths.xml`;
        `publishToMavenLocal` → `br.com.codecacto:kmplib:2.31.0`. **Suíte `testDebugUnitTest` tem 51
        falhas PRÉ-EXISTENTES e alheias** (PasswordValidator/ads router+stats/HandleApiCall/AppPrefs/UI
        components Avatar/LoadingOverlay/OfflineBanner) — nenhuma toca ShareHandler. iOS klibs validam
        só em host macOS (commonMain/iosMain puros compilam).

### MinhasHoras — Onda 2 (origem: 2026-06-14)

- [x] **GAP-MH-M-02 — Template de PDF "Relatório de horas extras" + suporte** — **ENTREGUE na 2.29.0**.
      Dossiê de cobrança: tabela de lançamentos + totais (destaque do pendente) + **comprovantes
      embarcados como imagens**. Reusa EXATAMENTE o padrão do `WorkReportPdfGenerator` (cabeçalho,
      grade de imagens, marca d'água, helpers de escala/decode).
      - `pdf/HoursReportPdfData.kt` (commonMain) — shape **CONGELADO** com paridade exata com a weblib:
        `HoursReportPdfData(company, periodLabel, companyLabel, generatedAtLabel, entries[],
        totalHoursLabel, totalPendingLabel?, totalPaidLabel?, totalContestedLabel?, attachments[],
        watermark, watermarkText?)`; `HoursReportPdfCompany(name, phone?, logoBytes?)`;
        `HoursReportEntry(date, start, end, durationLabel, valueLabel?, statusLabel)`;
        `HoursReportAttachment(imageBytes, caption?)` (anexo SEMPRE imagem).
      - `pdf/HoursReportPdfGenerator.kt` (commonMain `expect` + helpers `generateHoursReportPdfBytes`,
        `generateAndShareHoursReportPdf`, `defaultHoursReportPdfFileName`). **Android:** `PdfDocument`
        nativo (paginação, tabela, totais com caixa de destaque do pendente, grade de comprovantes).
        **iOS:** placeholder (`OsPdfNotSupportedException` — dívida conhecida, host macOS).
      - `pdf/PdfRasterizer.kt` — `expect fun renderPdfPagesToImages(pdfBytes): List<ByteArray>`;
        **Android** via `android.graphics.pdf.PdfRenderer` (DPI 150, PNG, sem dep externa); **iOS**
        placeholder. Habilita anexar comprovante em PDF como páginas-imagem.
      - `firebase/storage/StorageService.downloadBytes(path, httpClient, maxSizeBytes = 25 MB):
        Result<ByteArray>` — download de bytes genérico (GitLive 2.1.0 não expõe em commonMain → GET
        via Ktor HttpClient injetado pelo app).
      - Testes: `HoursReportPdfDataTest` (commonTest, 7 casos verdes: fileName/sanitização/edge,
        equals+hashCode de company/attachment, defaults do shape congelado, value opcional).
      - `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:testDebugUnitTest` (filtro
        `*HoursReport*`) verde; `:kmplib:publishToMavenLocal` → `br.com.codecacto:kmplib:2.29.0`
        (klibs iOS pendentes de host macOS — commonMain puro). **Nota:** a suíte completa
        `testDebugUnitTest` tem falhas **pré-existentes e alheias** (PasswordValidator/ads/network/
        prefs/UI components — não tocadas neste PR). Consumo dev-mobile: gerar o dossiê na tela de
        cobrança do MinhasHoras; iOS usa fallback de texto até o render macOS.

### Pendências de testabilidade / API de prefs (origem: code-review ChamadaFacil T0.3, 2026-06-14)

- [ ] **GAP-PREFS-TEST-01 — promover `FakeAppPreferences` a source set publicável** — Média · serve
      todo app que persiste via `AppPreferences` (ChamadaFacil, Doses, Salmos, Call Recorder...).
      Hoje o `FakeAppPreferences` in-memory mora em `library/src/commonTest` e **não vem no artefato
      publicado** → cada app consumidor recria o fake no próprio `commonTest` (duplicação). Sugestão:
      expor um artefato de testes (`kmplib-test`) ou mover o fake para um `commonMain` de um módulo
      `core/prefs-testing` consumível com `testImplementation`. Origem concreta: ChamadaFacil teve de
      recriar `FakeAppPreferences` local para testar os repositórios de persistência.
- [ ] **GAP-PREFS-KEYS-01 — enumeração de chaves em `AppPreferences`** — Média · habilita saneamento
      de órfãos em storage local. A interface só tem `has/remove/clear`, sem `keys()`/`keysWithPrefix()`.
      Sem isso, apps que persistem coleções por chave-composta (ex.: `chamada_<turmaId>_<data>`) não
      conseguem varrer e descartar chaves órfãs após uma cascata de exclusão não-atômica (ficou como
      DÍVIDA Onda 0 no ChamadaFacil `TurmaPrefsRepository`). Sugestão: `suspend fun keys(): Set<String>`
      e/ou `keysWithPrefix(prefix): Set<String>` (Android: `SharedPreferences.all.keys`; iOS:
      `dictionaryRepresentation()`).

### Números da Sorte — design MVP (origem: ux-designer 2026-06-14, `NumerosDaSorte/docs/design/lib-gaps.md`)
> App KMP standalone (Arq. A, offline) de geração de jogos de loteria por "temas" (aleatório/horóscopo/
> sorte/numerologia), freemium, persona 55+. 5 gaps mobile + 1 web. Reusa amplamente a kmplib
> (AppTopBar/BackTopBar/AppButton/AppTextField/AppDatePicker/AppTimePicker/AppCheckbox/AppSwitch/
> ThemeChipGrid/SegmentedControl/FilterChipRow/Card/FormContainer/EmptyState/SkeletonBox/LoadingOverlay/
> ErrorModal/Toast/ConfirmationDialog/AppBottomSheet/StatusBadge/UsageMeter/UsageBadge/**PaywallScreen**+
> entitlement/ShareHandler/NotificationScheduler/UrlLauncher/LocalIsCompact/gridColumns).

- [x] **GAP-NS-M-05 — Esferas de dezenas + animação de revelar** — **ENTREGUE na 2.27.0** (coração do
      app, bloqueador da Onda 1/Resultado). `ui/components/LotteryBallRow.kt` (commonMain puro, sem
      expect/actual). `LotteryBallRow(numbers, columns=3, variant=Normal|Compact, tone: BallTone |
      accentColor, numberColor?, animateReveal=true, revealKey, revealTotalMillis=600, ballSize?,
      spacing?, contentDescriptionOverride?)`. Grid Column-de-Rows; esferas circulares grandes
      (Normal 56dp ≥ 48dp a11y persona 55+) ou compactas (36dp, Histórico). Animação de revelar em
      **stagger** scale+fade distribuído em `revealTotalMillis` (helper puro `ballRevealDelayMillis`);
      re-dispara ao mudar `revealKey`; `animateReveal=false` = movimento reduzido (instantâneo).
      Acento SEM hardcode (token via `BallTone` / `accentColor` derivado do `AppTheme`). A11y:
      `clearAndSetSemantics` com descrição agregada. Lógica pura testada em `LotteryBallRowTest`
      (10 casos, verdes). **Genérico** (qualquer app de loteria — Quina/Lotofácil futuros).
      `:kmplib:compileDebugKotlinAndroid` + `testDebugUnitTest` + `:kmplib:publishToMavenLocal` BUILD
      SUCCESSFUL → `br.com.codecacto:kmplib:2.27.0` (klibs iOS pendentes de host macOS — commonMain
      puro, deve compilar em iOS sem mudança; validar render visual em macOS). Consumo dev-mobile:
      tela de Resultado (Onda 1) + reuso compacto no Histórico (Onda 2) + base do card compartilhável
      (GAP-NS-M-06).
- [x] **GAP-NS-M-06 — Card de jogo compartilhável + render-to-PNG temático** — **ENTREGUE na 2.29.0**
      (Onda 2 / compartilhar jogo). Módulo `ui/share` estendido (não recriou o motor de captura), em
      `ui/share/GameShareCard.kt` + `ui/share/GameShareCardRender.kt` (commonMain puro, sem expect/actual).
      **Spec:** `GameShareCardSpec(numbers: List<Int>, columns=3, label="", icon="", narrative="",
      brand="", disclaimer="", format=ShareCardFormat.SQUARE)` — genérico p/ qualquer app de loteria;
      **nenhum texto de domínio hardcoded** (rótulo/narrativa/marca/**disclaimer** vêm do chamador →
      compliance "Apenas diversão / +18 / sem vínculo" é passada pelo app). **Estilo:**
      `GameShareCardStyle(background, accentColor, onAccentColor, titleColor, narrativeColor, brandColor,
      disclaimerColor)` + `GameShareCardStyle.fromColorScheme(scheme, accent=scheme.primary,
      onAccent=scheme.onPrimary)` — **acento (identidade do tema) SEM hardcode**, derivado do `AppTheme`/
      token pelo chamador (reaproveita `ShareCardBackground`/`ShareCardFormat` do card devocional).
      **Composable preview** `GameShareCard(spec, style, modifier, textFontFamily=SansSerif)` — **reusa
      `LotteryBallRow`** (2.27.0, `animateReveal=false`) nas esferas, fiel ao PNG. **Render off-screen:**
      `renderGameShareCardToPng(spec, style, textMeasurer, targetWidthPx=1080, textFontFamily): ByteArray`
      — desenha ícone/rótulo/esferas (círculos via Canvas)/narrativa/marca/disclaimer off-screen via
      `CanvasDrawScope` + `TextMeasurer` e codifica com `encodeBitmapToPng` (`platform/BitmapEncoder`),
      **sem host de UI** (Android + iOS). Atalhos `shareGameCardImage(...)` (render → `ShareHandler.shareImage`)
      e `shareGameCardText(...)` (fallback texto: rótulo + dezenas + marca + disclaimer). **Reusa (não
      recriou):** `renderShareCardToPng`/`encodeBitmapToPng`/`ShareHandler` (mesmo motor de viralização do
      Salmos GAP-SAL-03, novo skin) + `LotteryBallRow` (GAP-NS-M-05). Lógica/contrato do spec testados em
      `ui/share/GameShareCardTest` (8 casos commonTest, verdes). `:kmplib:compileDebugKotlinAndroid` +
      `:kmplib:compileKotlinIosSimulatorArm64` + `testDebugUnitTest` (GameShareCardTest 8/0/0) +
      `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.29.0` (`kmplib` metadata +
      `kmplib-android`; klibs iOS pendentes de host macOS — commonMain puro, deve compilar em iOS sem
      mudança; validar render visual em macOS). Consumo dev-mobile: tela Resultado + Histórico (Onda 2,
      botão "Compartilhar" → `shareGameCardImage` / `shareGameCardText`).
- [ ] **GAP-NS-M-02 — Card de seleção de tema (ícone+título+badge premium/cadeado)** — Média · Onda 0/1.
      Card grande clicável com estado bloqueado (cadeado/"Pro") e selecionável. `ThemeChipGrid` é chip
      pequeno (inadequado p/ 55+). Sugestão `FeatureCard`/`SelectableFeatureCard` + slot `StatusBadge`.
      Contorno: `Card` + `gridColumns` local. Candidato a reuso (grade de modos em apps lúdicos).
- [ ] **GAP-NS-M-03 — Bottom sheet "limite atingido" → Paywall** — Média · Onda 3. Sheet padrão
      "atingiu o limite" + CTA "Ver o Pro"/"Agora não", consumindo `QuotaExceeded`/`UsageSnapshot` e
      abrindo `PaywallScreen`. Complementa `monetization/entitlement`. Sugestão
      `LimitReachedSheet(usage, onUpgrade, onDismiss, texts)`. Contorno: `AppBottomSheet` local.
      Todo app freemium repete — promover.
- [ ] **GAP-NS-M-04 — NotificationScheduler: reboot + filtro de dias** — Média · Onda 3. (1) Sem
      `BOOT_COMPLETED` receiver no Android (limitação já documentada) → lembrete diário se perde após
      reboot; (2) `scheduleDailyNotification` agenda todo dia, mas o app precisa de dias específicos
      (ter/qui/sáb). Sugestão: `daysOfWeek: Set<DayOfWeek>` + receiver opcional de boot na lib.
      Mitigável (reagendar na abertura + filtrar no app) → não bloqueia.

> **Reuso confirmado (NÃO recriar) — citado no design do Números da Sorte:**
> `PaywallScreen`+entitlement (Paywall, só copy de loteria), `UsageMeter`/`UsageBadge` (cota na Home),
> `ShareHandler` (envio do compartilhamento), `ThemeChipGrid`+`ChipItem` selecionável (seleção de signo),
> `AppDatePicker`/`AppTimePicker`/`AppTextField`/`AppSwitch`/`AppCheckbox` (Perfil/Pessoais/Ajustes).
> **GAP-NS-W-01 (Footer landing)** → weblib, baixa, montar local.

### MeuFrete — design MVP (origem: ux-designer 2026-06-14, `RotaCerta/docs/04-design.md`)
> Gaps de UI do design das telas mobile do MeuFrete (gestão de fretes + financeiro; Arq. D full-stack,
> offline-first crítico). App reusa MUITO da kmplib: `LoginScreen`/`RegisterScreen` 2.0, `map/`
> (`MapView`/`MapMarker`/`LatLng`/`CameraPositionState`) + `location/` (`LocationProvider`), `mask`
> (`PlateVisualTransformation`/`CurrencyMask`/`CpfMask`/`CnpjMask`/`PhoneMask`), `core/money` (`Money`),
> `core/network` (`ConnectivityObserver`), `AppFab`/`AppBottomNavBar`/`AppTopBar`/`FilterChipRow`/
> `ThemeChipGrid`/`SegmentedControl`/`AppBottomSheet`/`AppDatePicker`, `ImagePicker` + `UploadQueue`/
> `UploadQueueView` (2.26.0), `monetization/entitlement` + `PaywallScreen`/`UsageMeter` (2.24.0),
> `FinanceReportPdfGenerator` (2.21.0, pós-MVP), `LocalIsCompact` (2.23.0).
> Bloqueadores reais são da **Onda 3** (G-MF-M-01, G-MF-M-02) — destravar antes dela (alinhado a R1/R2).
- [x] **G-MF-M-01 — Seletor de origem/destino (place picker)** — **ENTREGUE na 2.30.0** (T1c). Módulo
      `map/route`: `@Composable PlacePicker(geocoding, initial?, locationProvider?, onPicked, onDismiss, ...)`
      reusa `MapView`/`MapMarker`/`rememberCameraPositionState`/`LocationProvider` — busca com autocomplete
      (≥3 chars) + long-press p/ soltar pino + reverse geocode, retornando `GeocodeResult{label, position,
      secondaryLabel?}`. Provedores genéricos `RouteProvider`/`GeocodingProvider` + impl ORS
      (`OrsRouteProvider`/`OrsGeocodingProvider`) sobre `HttpClient` injetado, `apiKey` por construtor.
      **Offline degrada** p/ pino + rótulo manual (cobre G-MF-M-05). Testes `RouteModelsTest` (3, verdes).
      commonMain puro (iOS compila sem mudança; validar render/Map em macOS).
- [x] **G-MF-M-02 — `SyncQueueView` (visão da fila de sync offline)** — **ENTREGUE na 2.30.0** (T1b). Par
      do `UploadQueueView`: `ui/components/SyncQueueView(state, items, onRetry, onRetryAll, onDiscard)` +
      `SyncQueueItemRow` + `SyncStatusBadge` (pendente/sincronizando/conflito/erro via tokens do tema) e
      `SyncBanner(state)` ("Sincronizando N itens…"/offline/erro, par do `OfflineBanner`). Consome
      `SyncState`/`SyncQueueItem` do módulo `sync/`. Genérico p/ qualquer app offline-first com backend
      próprio.
- [ ] **G-MF-M-03 — Card/indicador financeiro de lucro** — Receita − Despesa = Lucro + margem % + R$/km,
      cor por sinal via tokens success/error. Recorrente: Detalhe frete, Detalhe caminhão, Relatório.
      Distinto de `UsageMeter` (cota). **Média · Onda 2.** Fallback: `Card` + `Text` tokenizados + `Money`.
- [x] **G-MF-M-04 — Chart simples (barras) para Compose MP** — lucro por caminhão / receita por mês.
      **COMPONENTE ENTREGUE na 2.39.0** via `GAP-INF-M-CHART-01` (`ui/components/BarChart` — use `BarChart`
      para série única). **Falta só integrar no MeuFrete** (Onda 2) — não recriar; mapear os dados para
      `List<BarChartEntry>` e bumpar kmplib → 2.39.0.
- [x] **G-MF-M-05 — Estado "rota indisponível offline" no `MapView`** — **ENTREGUE na 2.30.0** (T1c, junto
      do `PlacePicker`). Quando a busca/reverse do `GeocodingProvider` falha (sem rede), o `PlacePicker`
      exibe o aviso "Busca de rota indisponível offline. Solte o pino no mapa e informe o local." + campo de
      rótulo manual, mantendo o pino do mapa (cache). Cobre o cenário sem precisar de componente extra.

> **Reuso de gaps já no backlog (NÃO recriar) — citados no design do MeuFrete:**
> **GAP-CR-05 (`SettingsRow`/`ListItem`)** → Conta/Perfil — +1 consumidor (≥4 apps, reforça promoção);
> **GAP-SAL-05 / GAP-RF-M-04 (`OnboardingPager`)** → onboarding inicial (se virar carrossel);
> **GAP-CR-03 (`SwipeableListItem`)** → swipe p/ excluir despesa/frete (opcional).

### Locador — design MVP (origem: ux-designer 2026-06-13, `Locador/docs/design/wireframes.md`)
> Gaps de UI detectados no design das telas mobile do Locador. Complementam G5/G6 do roadmap do projeto.
> Vários servem a ≥2 apps (paridade com a weblib) — priorizar esses.
- [~] **G-M1 — Chart simples p/ Compose MP** — Dashboard mobile (receita 6 meses). **Barras
      ENTREGUES na 2.39.0** (`ui/components/BarChart`/`StackedBarChart`, via `GAP-INF-M-CHART-01`) — usar
      no dashboard do Locador (não recriar). **Falta a variante ÁREA/LINHA** (`SimpleAreaChart` da weblib),
      ainda não promovida — abrir item próprio se o Locador precisar de área e não bastar barras. Média.
- [ ] **G-M3 — Banner persistente (info/warning) no topo de tela** — hoje só há `OfflineBanner`/`Toast`.
      Usado no banner de trial, aviso de template de régua fora do aprovado e aviso "conecte sua conta".
      Espelhar o `Banner` (info/success/warning/error) da weblib. Média.
- [ ] **G-M5 — Timeline/Steps de status (vertical, themable)** — Detalhe da cobrança
      (gerada → enviada → paga). Par do gap web G-W4 (paridade mobile/web). Média.
- [ ] **G-M2 — Onboarding pager + indicador de páginas (dots)** — composable `OnboardingPager` reutilizável
      (todo app novo da Casca tem onboarding de 3 telas). Baixa.
- [ ] **G-M4 — Card de cobrança** (valor + encargos + status + ação rápida) e **G-M6 — Card de imóvel**
      (apelido + status alugado/vago + inquilino) — padrões recorrentes; refinam o G6 do roadmap.
      Confirmar duplicação via `/lib-audit` antes de promover. Baixa.

### Chamada Fácil — design MVP (origem: ux-designer 2026-06-14, `ChamadaFacil/docs/design/wireframes.md`)
> Gaps de UI do design do app de chamada (professor solo). Nenhum é bloqueante — todos têm fallback
> local com componentes existentes; o app pode nascer sem eles. Avaliar promoção via `/lib-audit`.
- [x] **GAP-CF-M-06 — Template de PDF de TABELA genérico (relatório não-financeiro)** — **ENTREGUE na
      2.30.0**. Os geradores de PDF da lib eram todos de domínio financeiro (`OsPdfData`/`OsPdfGenerator`
      imprime SEMPRE caixa "TOTAL R$"; `FinanceReportPdfData`; etc.) → forçar o `OsPdfData` para um
      relatório de frequência produzia uma caixa "TOTAL R$ 0,00" residual (layout de fatura enganoso).
      Novo template de **tabela puro** (cabeçalho + N colunas + M linhas, **SEM dinheiro/total**), genérico
      p/ qualquer relatório tabular do ecossistema. **Reusa EXATAMENTE** a infra existente (mesmo
      `expect/actual`, mesmo `PdfDocument` Android, mesmos helpers de paginação/decode/wrap/truncate do
      `WorkReportPdfGenerator`, mesma `OsPdfNotSupportedException` no iOS) — não criou pipeline paralelo.
      - `pdf/TableReportPdfData.kt` (commonMain) — `TableReportPdfData(company, title, subtitle?, columns[],
        rows[], emptyText, summary?, footer?, watermark, watermarkText)`; `TableReportPdfCompany(name,
        phone?, email?, address?, logoBytes?)` (mesmo mecanismo de logo do `OsPdfData`);
        `TableReportColumn(label, align: TableReportAlign = START|CENTER|END, weight: Float = 1f)`;
        `TableReportRow(cells: List<String>)` (células posicionais, texto já formatado pelo app — a lib não
        soma nada). `summary` é texto livre, **NUNCA "TOTAL R$"**.
      - `pdf/TableReportPdfGenerator.kt` (commonMain `expect` + helpers `generateTablePdfBytes`,
        `generateAndShareTablePdf` [integra `ShareHandler`], `defaultTablePdfFileName`). **Android**
        (`TableReportPdfGenerator.android.kt`): `PdfDocument` nativo — cabeçalho logo+empresa+título/
        subtítulo, linha de cabeçalho da tabela em **negrito** com fundo neutro, linhas com **zebra**/
        strokes leves usando **tokens neutros** (sem cor financeira), colunas ponderadas + alinhamento por
        coluna, **paginação automática** (repete o cabeçalho da tabela no topo de cada página), resumo +
        rodapé, marca d'água -45°. **Sem nenhum bloco monetário.** **iOS**
        (`TableReportPdfGenerator.ios.kt`): placeholder (`OsPdfNotSupportedException` — dívida conhecida,
        host macOS), igual aos demais geradores.
      - Testes: `TableReportPdfDataTest` (commonTest, 8 casos verdes: fileName/sanitização/extensão,
        equals+hashCode de company com/sem logoBytes, defaults seguros sem dinheiro, alinhamento/peso
        default da coluna, shape de relatório de frequência).
      - `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:compileDebugUnitTestKotlinAndroid`
        BUILD SUCCESSFUL; `:kmplib:testDebugUnitTest --tests *TableReportPdfDataTest*` → 8/0/0 (verde);
        `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.30.0` (`kmplib` metadata
        + `kmplib-android.aar`; klibs iOS pendentes de host macOS — commonMain puro, deve compilar em iOS
        sem mudança). **Nota de ambiente:** a build sofreu contenção com a entrega concorrente do
        offline-first (Onda 5/sync) — diretório renomeado mid-build, daemon morto e cache incremental
        corrompido; resolvido com `--no-configuration-cache` + `--gradlew --stop` + limpeza de
        `library/build/kotlin/compile*`. A suíte `testDebugUnitTest` completa tem falhas **pré-existentes
        e alheias** (não tocadas neste PR). **Consumo dev-mobile (ChamadaFacil):** substituir o
        `toOsPdfData()` por um `toTablePdfData()` no export do relatório de frequência (ver handoff).
- [ ] **GAP-CF-M-01 — `OnboardingPager` + indicador de páginas (dots) reutilizável** — Onboarding de
      1ª vez (proposta + aviso LGPD). **DUPLICA o gap G-M2 do Locador → 2 consumidores, promover.**
      Todo app novo da Casca tem onboarding de ~3 telas. Fallback: `HorizontalPager` + Row de dots local.
      Baixa (mas alta por reuso).
- [ ] **GAP-CF-M-02 — Header sticky de contagem (presentes/faltas), tokenizado** — tela Chamada
      (crítica): contador fixo no topo sempre visível, cor por estado (success/error via tokens).
      Fallback: Row fixada com `StatusBadge`/texto tokenizado. Média — avaliar se vira `CounterHeader`
      genérico ou fica local ao app.
- [ ] **GAP-CF-M-03 — `AttendanceRow` (linha de presença com toggle)** — tela Chamada: linha de aluno
      de alvo grande (≥56dp), toggle Presente↔Falta em 1 toque, estado distinto por **cor+ícone+texto**
      (acessível a daltônicos; falta = `errorContainer` + ✕ + "FALTOU"). Específico do padrão "chamada
      por inversão de default". Fallback: `Card`/Row clicável + `Avatar` + ícone + fundo por estado.
      Média. Sugestão: nascer LOCAL no app (Onda 1) e promover só se um 2º app pedir.

## Entregue (do origin/main — feedback/core/data)
- [x] **Feedback IDENTIFICADO + campos estruturados** — entregue na **2.25.0**. `FeedbackRequest`
      ganhou os campos ESTRUTURADOS `name?`/`whatsapp?`/`email?` (colunas dedicadas no banco central,
      contrato já aceito pelo `apps-api`); o `FeedbackService` parou de concatenar email/whatsapp dentro
      da `message` (que passa a ser só `[motivo] + descrição`) e os envia como campos próprios. `email`
      cai no `userEmail` da config se não informado. `sendFeedback(...)` ganhou o parâmetro `nome`.
      `FeedbackScreen` ganhou o campo **nome** (opcional) + params de prefill `defaultName`/
      `defaultEmail`/`defaultWhatsapp`; **WhatsApp obrigatório**, **nome opcional**, e-mail opcional
      (valida formato só se preenchido). 8 testes (`FeedbackServiceTest`). **Consumidores a adotar no
      próximo build:** Super 8 (e demais que usam `FeedbackScreen`) — opcionalmente passar os defaults
      do usuário logado; nenhum é obrigatório (params têm default nulo, mudança retrocompatível).
- [x] **`FeedbackService` → apps-api central** — entregue na **2.24.0** (Fase 4; última peça de
      "Firestore-como-banco" do feedback). `FeedbackService` deixou de gravar no Firestore `code-cacto`
      via REST e passou a fazer `POST {appsApiBaseUrl}/feedback/v1` no backend central **apps-api**
      (endpoint PÚBLICO sem Firebase token, rate-limited no servidor). Reusa `core/network`
      (`handleApiCall`/`ApiResult`) + Ktor `HttpClient` puro (sem ContentNegotiation); best-effort
      (nunca lança/derruba a UI — 400/429/rede viram `FeedbackSendException` com log leve).
      **BREAKING `FeedbackConfig`:** agora `(projectSlug, httpClient, appsApiBaseUrl?, appVersion?,
      userId?, userEmail?)` — removidos `appId`/`firebaseProjectId`/`firebaseApiKey`; removido o
      `expect/actual httpPost` (sobrou só `currentPlatform`). 7 testes (`FeedbackServiceTest`,
      MockEngine). **Consumidores a migrar:** Super 8, LocAki, Meu Advogado, Influencer (passar
      `projectSlug`+`httpClient`). Contrato casado com handoff `apps-api` 2026-06-14-fase-4-feedback.
- [x] **Camada de dados REST genérica (`core/data`)** — entregue na **2.23.0** (Fase 1b FUNDAÇÃO da
      centralização "sair do Firestore-como-banco"). Apps deixam de usar Firestore como BANCO e passam
      a falar com o backend REST central (`apps-api`) via `Repository<T, ID>` (contrato) +
      `RestRepository<T, ID>` (impl Ktor puro online-first, sem real-time/offline), `RestConfig`
      (httpClient/baseUrl/tokenProvider Firebase ID token/onUnauthorized/cacheTtl) e
      `RestRepositoryFactory` (cria repo por entidade, Koin-friendly). Reusa `ApiResult`/`handleApiCall`/
      `PaginatedResponse` de `core/network` (não duplicou). `FirestoreService` e `FeedbackService`
      mantidos intactos (legado). 17 testes (`RestRepositoryTest`, MockEngine). **Próximo:** Fase 2 —
      Meu Advogado consumir `RestRepository` para a entidade `Request`.
- [x] **`DeveloperInfoService` → apps-api central** — entregue na **2.36.0** (última peça
      "Firestore-como-banco" da tela "Sobre o desenvolvedor"). O `DeveloperInfoService` deixou de ler
      do Firestore REST do projeto `code-cacto` (coleção `developer_apps` + doc `developer_info/contact`,
      **API key web hardcoded REMOVIDA**) e passou a fazer um **único GET PÚBLICO**
      `GET {appsApiBaseUrl}/public/developer` → `{ contact:{whatsapp,email,site},
      apps:[{id,name,description,logoUrl,storeUrl,order}] }` no backend central **apps-api**. Reusa
      `core/network` (`handleApiCall`/`ApiResult`) + Ktor `HttpClient` puro (sem ContentNegotiation),
      mesmo padrão de `FeedbackService`/`AppUpdateService`; resposta cacheada em memória (1 request por
      sessão da tela). Best-effort: rede/4xx/5xx/corpo inválido/não-inicializado → fallback (contato
      padrão + lista vazia), nunca lança/quebra a `DeveloperScreen`. **Mudança de config:** novo
      `DeveloperConfig(httpClient, appsApiBaseUrl?)` + `DeveloperInfoService.initialize(config)` no
      bootstrap, substituindo o antigo `configure(projectId, apiKey)`; **removido** o `expect/actual
      httpGet` (actuals Android/iOS deletados). API pública da tela inalterada (`fetchContact()`/
      `fetchApps()`, modelos `DeveloperContact`/`DeveloperApp`). 8 testes (`DeveloperInfoServiceTest`,
      MockEngine). **Consumidores a adotar no próximo build:** todo app que usa `DeveloperScreen`
      (Super 8, LocAki, Meu Advogado, Influencer, ...) — chamar `DeveloperInfoService.initialize(...)`
      no mesmo ponto do `FeedbackService.initialize(...)`. Sem inicializar, a tela cai no fallback.

## Prioridade alta
- [ ] **`DefaultSyncEngine.pushInternal` manda a fila offline INTEIRA num POST só** (26/set/2026, achado na
      adoção da backlib 0.126.0 na Arroba Certa). Desde a backlib 0.121.0 o `standardModule` corta corpo
      > 256 KB com 413; quem acumula muita coisa offline fica preso para sempre (o reenvio manda o mesmo
      lote). O teto de 8 MB posto no `POST /v1/sync/push` da Arroba Certa só alivia o sintoma. Correção na
      lib: dividir o push em lotes por contagem e tamanho, confirmando cada lote antes do próximo.
- [ ] **Publicar artefatos iOS da kmplib a partir de host macOS** — o naming dos artefatos por-target
      iOS (`kmplib-iosarm64` / `kmplib-iossimulatorarm64` / `kmplib-iosx64`) foi corrigido na 2.3.1
      (módulo Gradle renomeado de `:library` para `:kmplib` no settings; antes saía `library-ios*`,
      quebrando a resolução iOS de TODOS os apps KMP). Porém os klibs/frameworks iOS **só existem
      quando publicados de um host macOS** — em Windows os targets iOS são desabilitados
      (`kotlin.native.ignoreDisabledTargets=true`) e `publishToMavenLocal` gera apenas
      `kmplib` (metadata) + `kmplib-android`. **Ação:** rodar `./gradlew :kmplib:publishToMavenLocal`
      (ou publish para Central) de um Mac/CI macOS para a versão 2.3.1+, completando os artefatos iOS.
      Até lá, apps KMP só resolvem a kmplib no target Android.
- [x] **SQLDelight / offline-first sync** — **ENTREGUE na 2.30.0** (T1a — MeuFrete Onda 3). Novo módulo
      **GENÉRICO** `br.com.codecacto.kmplib.sync` sobre SQLDelight 2.0.2 (dialeto SQLite 3.38 c/ UPSERT;
      driver Android `AndroidSqliteDriver` + iOS `NativeSqliteDriver`). Agnóstico de domínio (não acopla
      Firestore nem MeuFrete): o app registra `SyncableEntity<T>` e implementa `SyncPort` sobre o ApiClient
      dele.
      - Schema (`commonMain/sqldelight/.../SyncEntity.sq`): espelho único `synced_entity(entity, local_id,
        server_id?, client_id, payload_json, updated_at?, dirty, pending_op?, deleted, base_updated_at?,
        last_error?, PK(entity, local_id))` + `sync_cursor(entity PK, cursor)` → gera `SyncDatabase`.
      - API: `SyncableEntity<T>`, `SyncPort`, `SyncEngine`(+`DefaultSyncEngine`), `SyncableRepository<T>`,
        `SyncStore`, `createSyncDatabase(name)` (expect/actual; `SyncDatabaseHolder` p/ Context Android,
        ligado no `KmpLib.init`/`initSync`). Estados `SyncState`/`SyncOpType`/`SyncItemStatus`/
        `SyncQueueItem`/`SyncResultSummary`.
      - **Reconciliador:** `startAutoSync(connectivity)` observa `ConnectivityObserver.isOnline` → dispara
        `syncNow` no offline→online com **backoff exponencial**; `syncNow` = push (drena outbox na ordem de
        registro/dependência) → pull (deltas/tombstones + cursor paginado). **LWW server-side** (cliente
        aplica `applied|conflict|rejected`, nunca decide vencedor); remapeia clientId→serverId.
      - **DTOs de fio (`SyncWire.kt`) — paridade EXATA com o backend** (compartilhar com backlib):
        `SyncPullRequest/SyncDelta/SyncPullResponse/SyncOp/SyncPushRequest/SyncResult/SyncPushResponse`
        (`payload = JsonElement` p/ reusar DTOs por-papel sem união de tipos); `SyncOpStatus`.
      - UI (T1b): `ui/components/SyncQueueView` + `SyncBanner` (G-MF-M-02, abaixo).
      - Testes: `SyncWireTest` (4) + `SyncModelsTest` (6) commonTest, verdes.
      - `:kmplib:compileDebugKotlinAndroid` + `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL →
        `br.com.codecacto:kmplib:2.30.0` (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes de host
        macOS — driver nativo iOS escrito, valida em Mac). **Dívida conhecida (iOS):** validar o
        `NativeSqliteDriver` em host macOS. Serve a apps offline-first (MeuFrete, Meu Fisio, Prospecta) e
        marketplace.
- [x] **UI de upload com progresso** — **ATENDIDO na 2.26.0** (via GAP-MO-M-06/07 do MinhaObra; 3º
      consumidor). Componente reutilizável sobre `StorageService.uploadBytesWithProgress`:
      `firebase/storage/UploadQueue` (fila sequencial + retry, `items: StateFlow<List<UploadItem>>`) +
      `ui/components/UploadProgressItem`/`UploadQueueView` (barra + % / check / erro+retry). **(GAP-06 /
      Exiba)** — Exiba pode consumir o mesmo componente para o upload da Onda 2. Preview de imagem do item:
      compor com `ImageGallery`/`AsyncImage`.

### Exiba — Onda 1 (alvo: kmplib 2.4.0)
- [x] **GAP-02 — `MapView` / `MapMarker` (Google Maps wrapper expect/actual)** — entregue na 2.4.0.
      Módulo `map/`: `MapView`, `MapMarker`, `MapScope`, `LatLng`, `CameraPosition`,
      `MapMarkerStatus` (FREE/OCCUPIED/EXPIRING/EXPIRED/INSTALLING), `MapMarkerStatus.color()`
      (via `AppColors.current`), `rememberCameraPositionState`/`CameraPositionState.animateTo`.
      Android: `maps-compose` (pin colorido por hue do `BitmapDescriptorFactory`); long-click
      para posicionar pin de cadastro. **iOS: placeholder** (TODO `GMSMapView` via interop — requer
      macOS + SDK). Clustering segue fora de escopo (candidato 2.5.0).
- [x] **GAP-04 — `LocationProvider` (expect/actual)** — entregue na 2.4.0. Módulo `location/`:
      `LocationProvider.getCurrentLocation(): LatLng?` (suspend, timeout 10s) + `hasLocationPermission()`,
      factory `createLocationProvider()` e helper `@Composable rememberLocationProvider()`.
      Android: Fused Location Provider + pedido de `ACCESS_FINE_LOCATION` via launcher Compose.
      iOS: `CLLocationManager` (when-in-use), fix único. Reusa `map.LatLng`.

### Meu Estacionamento — Ondas 0/1 (origem: ux-designer, 2026-06-06)
- [x] **GAP-ME-01 — `CameraView` + OCR/LPR de placa** — entregue na 2.6.0 (Android; iOS placeholder).
      Decisão do CTO: **OCR on-device** (sem serviço externo) — ML Kit no Android, Apple Vision no iOS.
      Novo módulo `camera/`:
        - `PlateOcrAnalyzer` (expect/actual): `suspend analyzePlate(imageBytes): String?` → placa
          normalizada ou `null`. Android: ML Kit Text Recognition (`text-recognition:16.0.1`).
          iOS: **placeholder** (retorna `null`, TODO `VNRecognizeTextRequest` em host macOS).
        - `CameraView` (Composable expect/actual): `onPlateCaptured`. Android: CameraX
          (`camera-camera2/lifecycle/view:1.4.2`) + `ImageAnalysis` + ML Kit, throttle de 2s entre
          leituras, placeholder quando sem permissão `CAMERA`. iOS: **placeholder** estático
          (Box + ícone + "Câmera disponível apenas em iOS nativo", não chama `onPlateCaptured`).
        - `extractPlate(ocrText): String?` (commonMain, testável): extrai a 1ª placa válida do texto
          de OCR reusando `normalizePlate`/`isValidPlate` do módulo `mask`. Testes: `PlateTextExtractorTest`
          (7 casos). **Pendência iOS:** implementar com Apple Vision em host macOS.
        - **Config do app consumidor (Android):** declarar `android.permission.CAMERA` no manifest e
          solicitar a permissão em runtime antes de exibir o `CameraView`.
- [x] **GAP-ME-04 — `CameraView` com captura de FOTO (JPEG)** — entregue na 2.65.0 (Android; iOS
      placeholder honesto). Motivação: MeuEstacionamento RF-15 — o app precisava salvar a **foto do
      veículo** junto da placa lida, mas a `CameraView` só devolvia a placa (`onPlateCaptured`), então
      `fotoBytes` ficava sempre `null`. Padrão transversal (todo app que faz OCR de câmera também quer a
      foto do que leu). **Evolução ADITIVA/retrocompatível** (sobrecarga, não quebra `onPlateCaptured`):
        - Nova sobrecarga `@Composable expect fun CameraView(onCapture: (placa: String, jpegBytes:
          ByteArray) -> Unit, modifier = Modifier)` — no reconhecimento entrega placa **normalizada** +
          **JPEG** do frame (compat `image/jpeg` do `firebase/storage`/StorageProvider), de forma atômica.
          Sem ambiguidade com a antiga (resolução por arity do lambda: `(String)->Unit` vs
          `(String,ByteArray)->Unit`).
        - **Android (padrão-ouro CameraX):** pipeline compartilhado `Preview` + `ImageAnalysis` (OCR ML
          Kit, throttle 2s) + **`ImageCapture`**; ao detectar a placa, dispara
          `ImageCapture.takePicture` (CAPTURE_MODE_MINIMIZE_LATENCY, em memória), converte para **JPEG
          upright** (`imageProxyToUprightJpeg`: decode + `Matrix.postRotate(rotationDegrees)` + recompress
          q=85) e devolve via `onCapture`. A sobrecarga só-placa segue SEM bind de `ImageCapture` (nada
          muda). Best-effort: falha de captura → nenhuma foto, sem crash.
        - **iOS:** placeholder honesto para AMBAS as sobrecargas (Box + ícone, nunca chama o callback,
          nunca lança). **Pendência iOS:** `UIViewControllerRepresentable` com `AVCaptureSession`
          (`AVCaptureVideoDataOutput` p/ Vision + `AVCapturePhotoOutput` p/ o still →
          `fileDataRepresentation()`) em host macOS — mesma dívida do `PlateOcrAnalyzer.ios`.
        - **Arquivos:** `camera/CameraView.kt` (+overload), `camera/CameraView.android.kt` (refatorado
          p/ `CameraViewImpl` compartilhado), `camera/JpegCapture.android.kt` (novo helper),
          `camera/CameraView.ios.kt` (+overload placeholder).
        - **Migração do consumidor:** MeuEstacionamento troca `CameraView(onPlateCaptured = { placa ->
          FotoCapturada(placa, null) })` por `CameraView(onCapture = { placa, bytes ->
          FotoCapturada(placa, bytes) })`.
- [x] **GAP-ME-02 — `PlateMask` (placa BR Mercosul + antiga)** — entregue na 2.5.0. Módulo `mask`:
      `PlateVisualTransformation` (formata `AAA-0000` para antiga e `AAA0A00` para Mercosul, detectando
      o padrão pelo 5º caractere), `normalizePlate(raw)` (uppercase + remove separadores + máx. 7 chars),
      `isValidPlate(plate)` (valida os dois padrões). Testes em `PlateMaskTest`.
- [x] **GAP-ME-03 — `AppCheckbox`** — entregue na 2.5.0 em `ui/components/AppCheckbox.kt`. Linha
      clicável (`Modifier.toggleable` + `Role.Checkbox`) acessível, cores via `MaterialTheme.colorScheme`,
      com `@Preview`. Usado no aceite LGPD do onboarding (RNF-04).
- [x] **GAP-ME-04 — Geração de PDF (recibo/fechamento)** — **atendido pelo módulo `pdf/` da 2.14.0**
      (ver GAP-MOS-M-02). Montar `OsPdfData` (title="Recibo"/"Fechamento", itens/total) e chamar
      `generateAndShareOsPdf(...)`. iOS placeholder (herda host macOS).

> Já cobertos por gaps existentes do Exiba e reaproveitados pelo Meu Estacionamento:
> **GAP-01 `SegmentedControl`** — entregue na 2.5.0 (ver Concluído) e **GAP-03 `FilterChipRow`**
> — entregue na 2.7.0 (ver Concluído).

### Call Recorder — gaps reportados pelo ux-designer (2026-06-06)
- [x] **GAP-CR-01 — `AudioPlayer` (expect/actual) + `AudioPlayerBar`** — entregue na 2.8.0.
      Novo módulo `media/`: interface `AudioPlayer` (play/pause/seekTo/stop/release + StateFlows
      `currentPosition`/`duration`/`isPlaying`/`state`/`lastError`), enum `AudioPlayerState`
      (IDLE/LOADING/PLAYING/PAUSED/COMPLETED/ERROR), factory `createAudioPlayer()`. Android:
      `MediaPlayer` + `AudioPlayerHolder.init(context)` no Application; progresso via Handler (~250ms),
      sem novas deps. iOS: `AVAudioPlayer` (AVFAudio) + `NSTimer` no run loop principal. UI:
      `AudioPlayerBar(positionMs, durationMs, isPlaying, state, onPlayPause, onSeek)` (Slider de seek +
      play/pause/replay + tempos), cores via `MaterialTheme.colorScheme`, acessível. Helper público
      `formatPlayerTime(millis)` (testado, 4 casos verdes em `AudioPlayerBarTest`).
- [x] **GAP-CR-02 — `PermissionManager` (expect/actual)** — entregue na 2.8.0. Novo módulo
      `platform/permission/`: interface `PermissionManager` (`checkPermission`,
      `requestPermission: Flow<PermissionStatus>`), enums `PermissionStatus`
      (GRANTED/DENIED/PERMANENTLY_DENIED/NOT_REQUESTED) e `AppPermission`
      (MICROPHONE/PHONE_STATE/CALL_LOG/NOTIFICATIONS/CAMERA), factory `createPermissionManager()`.
      Android: `ActivityCompat.requestPermissions` + `shouldShowRequestPermissionRationale`
      (distingue DENIED de PERMANENTLY_DENIED) via `PermissionHostHolder` (setActivity no onResume +
      handlePermissionResult no onRequestPermissionsResult). iOS: `AVAudioSession` (microfone),
      `AVCaptureDevice` (câmera), `UNUserNotificationCenter` (notificações); PHONE_STATE/CALL_LOG
      sem equivalente iOS → GRANTED (no-op). **Config Android (consumidor):** declarar
      `RECORD_AUDIO`/`READ_PHONE_STATE`/`READ_CALL_LOG` no manifest. **iOS:** `NSMicrophoneUsageDescription`
      no Info.plist. **Pendência iOS:** klibs publicados de host macOS (herdam item de prioridade alta).
- [ ] **GAP-CR-03 — `SwipeableListItem` (swipe-to-delete)** — Média. Item de lista com swipe para
      revelar ação destrutiva (excluir gravação). Candidato sobre `SwipeToDismissBox` do Material 3.
- [x] **GAP-CR-04 — `PaywallScreen` reutilizável** — **entregue na 2.20.0** como parte do módulo
      `monetization/entitlement` (padrão freemium-com-limite). `PaywallScreen` stateless + `PaywallState`/
      `PaywallAction`/`PaywallTexts` (ui/screens/paywall) reusam `PurchaseManager`/RevenueCat via
      `EntitlementController.purchase(plan)`. Ver entrada na seção "Concluído".
- [ ] **GAP-CR-05 — `SettingsRow`/`ListItem`** — Baixa → **2º+3º consumidores confirmados**. Linha de
      configuração padrão (título + subtítulo + trailing). Candidato a `ui/components`.
      Pedido por Call Recorder, Salmos (#10) e agora **Doses de Alegria (GAP-DA-03)** — tela Configurações
      (linha "Notificação diária" com toggle trailing). Com ≥3 apps, **reforça promoção**. Contorno no MVP: `Row` local.
- [ ] **GAP-CR-06 — `RecordingIndicator`** — Baixa. Indicador visual animado de gravação em curso.

### Doses de Alegria — gaps reportados pelo ux-designer (2026-06-06)

> Origem: `DosesDeAlegria/docs/design/wireframes.md` (4 telas: Splash, Onboarding, Início, Configurações;
> app standalone offline-first, 100% grátis, sem login). App de baixíssima complexidade que reusa quase
> tudo da kmplib (AppTopBar/BackTopBar/AppButton/ShareHandler/NotificationScheduler/PermissionManager/
> AppPreferences/BuildInfo/DateFormatters/Toast). Apenas 1 gap **novo**; os outros 2 já existem no backlog.

- [x] **GAP-DA-02 — `AppSwitch` (toggle on/off estilizado pelo tema)** — entregue na 2.12.0 em
      `ui/components/AppSwitch.kt`. Wrapper fino sobre o `Switch` do Material 3, par do `AppCheckbox`:
      `AppSwitch(checked, onCheckedChange, modifier, enabled)` com cores de `MaterialTheme.colorScheme`
      (qualquer paleta do `AppTheme`, sem hardcode) e 2 previews. Para linha completa com rótulo,
      compor com `Row` ou futuro `SettingsRow` (GAP-CR-05). Serve a qualquer tela de ajustes (≥2 apps).

> **Reuso de gaps já no backlog (NÃO recriar) — citados no design de Doses de Alegria:**
> **GAP-SAL-06 (`AppTimePicker`)** → GAP-DA-01 — **entregue na 2.12.0** (Onboarding + Configurações);
> **GAP-CR-05 (`SettingsRow`/`ListItem`)** → GAP-DA-03, linha de Configurações.

### ReciboFacil — gaps reportados pelo ux-designer (2026-06-06)

> Origem: `ReciboFacil/docs/design/wireframes.md` (§ GAPS DE LIB) + `flows.md`. App KMP standalone
> (Arq. A) Android/iOS + web (paridade), Firebase/Firestore direto, freemium (5 recibos/mês + marca
> d'água; Premium R$ 12,90/mês). **3 bloqueadores da Onda 2 (núcleo do recibo).** Reusa amplamente a
> kmplib (LoginScreen/RegisterScreen 2.0, AuthRepository, FirestoreService, AppCheckbox, CpfMask/
> CnpjMask + validators, CurrencyMask, AppDatePicker, ShareHandler, BitmapEncoder, PurchaseManager/
> MonetizationManager, ReaderView p/ termos).

- [x] **GAP-RF-M-01 — `valorPorExtenso(centavos: Long): String`** — entregue na 2.15.0 em
      `core/format/ValorPorExtenso.kt` (commonMain puro). Implementa EXATAMENTE as 12 regras do contrato
      `ReciboFacil/docs/design/valor-por-extenso-casos.md`: real/reais + centavo/centavos, "cem"×"cento",
      conjunção interna (R7) e entre grupos (R8), escalas mil/milhão/bilhão/trilhão (R9), "de reais" (R10),
      zero (R11). Rejeita `centavos < 0` (`IllegalArgumentException`). Teste parametrizado
      `ValorPorExtensoTest` com **todos os ~80 casos** das tabelas §2/§3 + negativos — **100% verde**.
      **Nuance do contrato implementada:** singular "real" só quando a parte inteira é um único grupo
      (`reais < 1000 && reais % 100 == 1`), i.e. `1`→"um real" e `101`→"cento e um real"; `21`→"vinte e
      um reais" e `1.000.001`→"um milhão e um reais" ficam plural. **Paridade:** a weblib (GAP-RF-W-02)
      DEVE replicar a mesma string para todos os casos.
- [x] **GAP-RF-M-02 — `SignaturePad` (captura de assinatura por canvas)** — entregue na 2.15.0 em novo
      módulo `signature/SignaturePad.kt` (commonMain, Compose MP). `SignaturePadState`
      (`rememberSignaturePadState()`): `isEmpty` reativo, `clear()`, `undo()`, `toPngBytes(strokeColor,
      strokeWidth): ByteArray?` (PNG **transparente**; `null` se vazio ou área ainda não medida). O
      composable `SignaturePad(state, modifier, strokeColor, strokeWidth, backgroundColor, height)` captura
      o traço via `detectDragGestures` (toque/mouse), desenha paths suavizados (quadráticos) e mede a
      superfície p/ exportar. **Reusa `encodeBitmapToPng` (`platform/BitmapEncoder`)** — render off-screen
      via `ImageBitmap`+`Canvas` do Compose (commonMain, sem expect/actual extra). Testes
      `SignaturePadStateTest` (7 casos de estado, verdes). **Pendência iOS:** o encoding usa o actual
      Skia já existente; validar visualmente em build nativo macOS.
- [x] **GAP-RF-M-03 — Geração de PDF do recibo (layout congelado + marca d'água condicional)** — entregue
      na 2.15.0 em `pdf/ReciboPdfData.kt` (commonMain) + `pdf/ReciboPdf.android.kt` + `pdf/ReciboPdf.ios.kt`.
      API: `expect fun generateReciboPdf(data: ReciboPdfData, watermark: Boolean): ByteArray`,
      `data class ReciboPdfData` (emitente/pagador `ReciboParte`, valorFormatado, valorPorExtenso, descrição,
      localData, numeroRecibo, dataHoraEmissao, emitentePessoaJuridica, logo/assinaturas/Inter bytes opcionais,
      watermarkText), `ReciboPdfNotSupportedException`, `defaultReciboPdfFileName(data)`. **Android:**
      `android.graphics.pdf.PdfDocument`, layout EXATO de `recibo-layout-spec.md` (A4 retrato, margens 20mm,
      cores hex da spec §0, cabeçalho RECIBO/Nº + logo, colunas Emitente/Pagador 81mm, frase do corpo,
      valor 28pt ACCENT, local/data à direita, assinatura(s) ancoradas em y=244mm 1 ou 2 colunas, rodapé,
      marca d'água -45° 12% centralizada §9). **iOS:** `UIGraphicsPDFRenderer` escrito (mesmo layout/medidas) —
      compila/valida só em host macOS (fundador valida). **Distinto** do `OsPdfData`/`OsPdfGenerator` genérico
      (2.14.0, GAP-MOS-M-02): este é dedicado à spec congelada do recibo. Para compartilhar, passar os bytes ao
      `ShareHandler.shareFile(...)`. **Pendência:** fonte **Inter** não embutida (o render usa sans-serif;
      `ReciboPdfData.interRegularBytes/interBoldBytes` permitem injetar o TTF p/ paridade de métricas com a
      weblib). **Pendência iOS:** render nativo em host macOS.
      **2.18.0 — refinamento de paridade entregue:** (1) **negrito inline** na frase do corpo (§5) — os trechos
      `{pagador}`/`{valor}`/`{valor por extenso}`/`{descrição}` agora saem em Bold como na weblib (antes o
      Android desenhava tudo regular); (2) **baseline iOS↔Android unificado** num helper compartilhado
      `pdf/ReciboPdfLayout.kt` (commonMain). Nova API pública: `reciboBodySegments`/`reciboBodyWords`,
      `ReciboTextSegment`/`ReciboWord`, `mmToPt`/`MM_TO_PT`, `textTopFromBaseline`. Ambos renderers passam as
      MESMAS baselines da spec; o iOS converte para topo via ascent da `UIFont`. Compatível (aditivo, não quebra).
- [ ] **GAP-RF-M-04 — `OnboardingPager` (carrossel de onboarding)** — Baixa, contornável.
      **= GAP-SAL-05** já no backlog (carrossel com dots + Pular/Próximo). 2º consumidor confirmado
      (ReciboFacil Onda 1) — reforça promoção. Contorno no MVP: `HorizontalPager` local.

> **Reuso de gaps já no backlog (NÃO recriar) — citados no design do ReciboFacil:**
> **GAP-CR-04 (`PaywallScreen`)** → Paywall/Upsell (Onda 4) — 2º consumidor (modelo freemium definido:
> 5/mês + marca d'água, Premium R$ 12,90); **GAP-CR-05 (`SettingsRow`/`ListItem`)** → Configurações/
> Gestão de assinatura (Onda 5) — +1 consumidor; **GAP-SAL-07 (`LocalIsCompact`)** → responsividade
> compact/expanded (todas as telas).
> **Já disponíveis (usar direto):** `LoginScreen`/`RegisterScreen` 2.0, `AuthRepository` (+ `IAuthRepository`),
> `FirestoreService`/`StorageService`, `AppCheckbox`, `CpfMask`/`CnpjMask`/`CurrencyMask`/`PhoneMask` + validators,
> `AppDatePicker`, `AppTextField`/`AppTextArea`/`FormContainer`, `AppTopBar`/`BackTopBar`/`AppBottomNavBar`,
> `EmptyState`/`SkeletonBox`/`LoadingOverlay`/`OfflineBanner`/`StatusBadge`/`ConfirmationDialog`/`ErrorModal`/
> `NoInternetDialog`/`Toast`, `ShareHandler`/`BitmapEncoder`/`UrlLauncher`, `PurchaseManager`/`MonetizationManager`,
> `BrazilianStates`/`BrazilianCities`, `ReaderView` (termos), `BuildInfo`.

### Salmos — gaps reportados pelo ux-designer (2026-06-06)

> Origem: `Salmos/docs/handoffs/2026-06-06-design-salmos.md` (12 telas, flavors protestante + católico,
> app standalone offline-first sem login). Triagem confirmada pelo lib-mobile: **nenhum** destes
> componentes existe hoje na kmplib (verificado por grep no `library/src`). Ordenação de implementação:
> **GAP-SAL-01 antes da Onda 1** (tela-coração de leitura), **GAP-SAL-03 antes da Onda 3** (motor de
> viralização). Os demais são contornáveis localmente no MVP e devem ser promovidos quando servirem a ≥2 apps.

- [x] **GAP-SAL-01 — `ReaderView` (leitor com fonte ajustável + seleção de trecho)** — entregue na 2.10.0.
      Novo módulo `ui/reader/` (commonMain puro, sem expect/actual): `ReaderView` + tipos públicos
      `ReaderBlock(text, number?)`, enum `ReaderFontSize` (SMALL 0.85× / MEDIUM 1.0× / LARGE 1.3× /
      EXTRA_LARGE 1.6×, com `next()`/`previous()`/`fromScale()`) e helper `List<Pair<Int,String>>.toReaderBlocks()`.
      API genérica (NÃO acoplada a "Salmo"): recebe `List<ReaderBlock>` + `title/subtitle/footer` opcionais.
      `fontSize` escala apenas o corpo (não a UI); todo o conteúdo dentro de `SelectionContainer` (copiar trecho);
      numeração leading discreta (`onSurfaceVariant`) togglável por `showNumbers`; medida de linha limitada no
      modo largo via `maxContentWidth` (default 640dp, ~60–72 caracteres); altura de linha ~1.6; claro/escuro
      via `MaterialTheme.colorScheme` (qualquer paleta de flavor do `AppTheme`); família serifada injetável por
      `bodyFontFamily`/`titleFontFamily`. Persistência do `fontScale` fica no app (via `AppPreferences` —
      `ReaderFontSize.scale`/`fromScale`). Testes `ReaderViewTest` (8 casos: next/previous/saturação/fromScale/
      toReaderBlocks, verdes). `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; publicado em mavenLocal como
      `br.com.codecacto:kmplib:2.10.0` (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes de host macOS —
      é commonMain puro, deve compilar em iOS sem mudança). **Implementado antes da Onda 1 (bloqueador resolvido).**
- [x] **GAP-SAL-03 — `ShareCard` + captura para imagem (render → ByteArray)** — entregue na 2.16.0 em novo
      módulo `ui/share/` (`ShareCard.kt` + `ShareCardRender.kt`). **(a)** Composable de card estilizado
      `ShareCard(spec, style, modifier, quoteFontFamily=Serif, brandFontFamily=SansSerif)`: trecho serifado herói
      + referência com acento + marca discreta no rodapé, gradiente sutil; modelo `ShareCardSpec(quote, reference,
      brand="", format)` + enum `ShareCardFormat` (`STORIES` 9:16 / `SQUARE` 1:1) + `ShareCardStyle.fromColorScheme(
      MaterialTheme.colorScheme)` (deriva fundo/texto/acento do flavor — serve aos 2 flavors, sem hardcode) +
      `ShareCardBackground.solid/gradient`. Estética serena conforme `direcao-visual.md` §4. **(b)** Captura
      `renderShareCardToPng(spec, style, textMeasurer, targetWidthPx=1080): ByteArray` — **commonMain pura, SEM
      expect/actual**: desenha o MESMO layout off-screen via `CanvasDrawScope` + `TextMeasurer`
      (`rememberTextMeasurer()`, Compose MP 1.10) e codifica com `encodeBitmapToPng` (`platform/BitmapEncoder`).
      **Decisão de design:** dispensa o `captureToImageBytes` expect/actual previsto (graphicsLayer/Picture +
      UIGraphicsImageRenderer) — desenhar o card programaticamente (mesma filosofia do `SignaturePad`) funciona em
      Android E iOS sem host de UI ativo, evita o placeholder iOS e mantém o preview fiel ao PNG. **Reusa (não
      recriou):** `ShareHandler` (atalhos `shareCardImage` → `shareImage`, `shareCardText` → `shareText`) e
      `BitmapEncoder`. Testes `ShareCardTest` (7 casos JVM, verdes). `:kmplib:compileDebugKotlinAndroid` BUILD
      SUCCESSFUL; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.16.0` (`kmplib`
      metadata + `kmplib-android`; klibs iOS pendentes de host macOS — é commonMain puro, deve compilar em iOS sem
      mudança, validar render visual em macOS). **Motor de viralização da Onda 3 — bloqueador resolvido.**
- [x] **GAP-SAL-02 — `ThemeChipGrid` / `ChipGrid` (grade de chips clicáveis multi-linha)** — entregue na 2.13.0
      em `ui/components/ThemeChipGrid.kt` (commonMain puro, sem expect/actual). Tipo público
      `ChipItem(id, label, leadingIcon?)` (genérico, NÃO acoplado a "tema de salmo"). `ThemeChipGrid(items,
      onChipClick, modifier, selectedIds, maxItemsPerRowCompact=3, maxItemsPerRowWide=5, wideThreshold=600.dp,
      horizontalSpacing=8.dp, verticalSpacing=8.dp)`: `FlowRow` multi-linha responsivo (nº de colunas cresce no
      modo largo via `BoxWithConstraints`). **Dois modos:** (a) **ação** (default, `selectedIds` vazio) — chips
      `AssistChip`, toque dispara `onChipClick(id)` para navegar (caso da tela #6 Busca por Tema); (b)
      **selecionável** (`selectedIds` não-vazio) — chips `FilterChip` com estado, para reuso futuro multi-select
      (`onChipClick` é sinal de toggle). Cores via `MaterialTheme.colorScheme` (qualquer paleta do `AppTheme`,
      sem hardcode); `contentDescription` por chip; 2 previews. **Não substitui** `FilterChipRow` (2.7.0, LazyRow
      horizontal single-choice de filtro). Sem novas dependências (`FlowRow`/`ExperimentalLayoutApi` já usados no
      `AppMultiSelect`). Testes `ThemeChipGridTest` (4 casos JVM: contrato `ChipItem`/igualdade/semântica de
      seleção, verdes; render/clique via `runComposeUiTest` exige host de UI desktop/instrumentado, indisponível
      no alvo `testDebugUnitTest` em Windows — mesma limitação dos demais testes de UI da lib, ex.: `OfflineBannerTest`).
      `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL →
      `br.com.codecacto:kmplib:2.13.0` (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes de host macOS —
      é commonMain puro, deve compilar em iOS sem mudança). Tela #6 desbloqueada.
- [x] **GAP-SAL-06 / GAP-DA-01 — `AppTimePicker` (seletor de hora HH:mm)** — entregue na 2.12.0 em
      `ui/components/AppTimePicker.kt`. Par do `AppDatePicker`: `AppTimePicker(hour, minute, onTimeSelected,
      modifier, title, confirmLabel, dismissLabel, onDismiss)`. Envolve o `TimePicker` do Material 3
      (`rememberTimePickerState`, `is24Hour = true`, hora/minuto inicial com `coerceIn`) num `AlertDialog`
      estilizado por `MaterialTheme.colorScheme` (qualquer paleta do `AppTheme`, sem deps novas). Dialog
      controlado pelo chamador (exibir com `if (show) AppTimePicker(...)`); `onDismiss` default mantém a
      hora/minuto atuais. 1 preview. Atende Salmos (#2 onboarding opt-in, #10 Ajustes) e Doses de Alegria
      (Onboarding + Configurações). **2 consumidores confirmados — gap fechado.**
- [ ] **GAP-SAL-05 — `OnboardingPager` / `OnboardingSlide` (carrossel de onboarding)** — Baixa. Carrossel com
      dots de página, botão Pular/Próximo e slide final de opt-in. Tela #2. Reuso provável ≥2 apps. Contorno no
      MVP: `HorizontalPager` local. Candidato a `ui/components` (ou `ui/onboarding`).
- [x] **GAP-SAL-07 — Expor `LocalIsCompact` (CompositionLocal de breakpoint)** — **entregue na 2.23.0.**
      `ui/theme/Responsive.kt`: `LocalIsCompact` (`compositionLocalOf`, default `true`/compacto),
      `ProvideIsCompact(threshold = CompactWidthThreshold, content)` (mede largura via `BoxWithConstraints`
      puro de foundation — sem dependência `material3-window-size-class`, funciona em Android/iOS/Desktop),
      `CompactWidthThreshold = 600.dp` e helper puro `gridColumns(isCompact, compact, expanded)`. Promove os
      contornos locais de Salmos (`core/ui/Responsive.kt`), Emprestei e StatusHub (`core/util/ScreenSize.kt`).
      **3+ consumidores confirmados.** Migração: trocar imports locais por `br.com.codecacto.kmplib.ui.theme.*`
      e remover o arquivo local (próxima passada, com dev-mobile).

> **Reuso de gaps já no backlog (NÃO recriar) — citados no design de Salmos:**
> **GAP-CR-05 (`SettingsRow`/`ListItem`)** → linhas de Ajustes (#10); **GAP-CR-03 (`SwipeableListItem`)** →
> swipe-to-remove em Favoritos (#8, opcional); **GAP-CR-04 (`PaywallScreen`)** → Premium real no v2 (#12).
> **Já disponíveis (usar direto):** `SegmentedControl` e `AppCheckbox` (2.5.0), `SkeletonBox`/`AppDatePicker`/
> `AppBottomSheet` (2.3.0), `PermissionManager` c/ NOTIFICATIONS (2.8.0), `FilterChipRow` (2.7.0),
> `ShareHandler`/`BitmapEncoder`/`UrlLauncher`/`NotificationScheduler`/`BuildInfo`/`FeedbackScreen`/`EmptyState`/
> `Toast`/`LoadingOverlay`/`AppTopBar`/`BackTopBar`/`AppButton`/`AppTextField`.

### MinhaOS — gaps reportados pelo ux-designer (2026-06-06)

> Origem: `MinhaOS/docs/design/wireframes.md` (§ GAPS DE LIB) + `flows.md`. App KMP Android/iOS + web
> (painel + portal público), Arq. A standalone sobre Firestore (sem backend Ktor no MVP). Freemium:
> grátis 5 OS/mês + marca d'água no PDF; Pro R$24,90/mês · R$249/ano. Foco de campo (toques grandes,
> offline-first). Escopo do design: Onda 0 (auth/onboarding/perfil) + Onda 1 (criar OS → PDF/link →
> cobrar). Reusa amplamente a kmplib: `LoginScreen`/`RegisterScreen` 2.0, `AuthRepository`(+`IAuthRepository`),
> `FirestoreService`/`StorageService`, `AppTopBar`/`BackTopBar`/`AppBottomNavBar`, `AppTextField`/`AppTextArea`/
> `FormContainer`/`NumberField`, `Card`/`Avatar`/`StatusBadge`/`EmptyState`/`SkeletonBox`/`LoadingOverlay`/
> `OfflineBanner`/`ConfirmationDialog`/`ErrorModal`/`NoInternetDialog`/`Toast`, `ImagePicker`/`FullScreenImageViewer`/
> `ZoomableBox`, `AppBottomSheet`/`SegmentedControl`/`FilterChipRow`/`AppDatePicker`/`AppCheckbox`,
> `PhoneMask`/`CurrencyMask` + validators, `CurrencyFormatters`/`DateFormatters`, `ShareHandler`/`UrlLauncher`,
> `PurchaseManager`/`MonetizationManager`/`PurchaseState`, `ReaderView` (política/termos), `ConnectivityObserver`,
> `AppPreferences`, `BrazilianStates`/`BrazilianCities`.

- [x] **GAP-MOS-M-02 — Geração de PDF da OS (orçamento/OS, marca + marca d'água condicional)** —
      **entregue na 2.14.0 (Android; iOS placeholder).** Consolida e fecha também **GAP-ME-04** (PDF de
      recibo/fechamento) e **GAP-RF-M-03** (PDF do recibo) — 3 consumidores confirmados (MinhaOS, Meu
      Estacionamento, ReciboFacil), promovendo o "contorno por texto" para helper real de PDF. Novo módulo
      `pdf/`:
        - Modelo comum `OsPdfData` (kotlinx.serialization, genérico — NÃO acoplado ao MinhaOS) + tipos
          `OsPdfCompany` (name/phone/email/address/`logoBytes`), `OsPdfClient`, `OsPdfItem`
          (description/quantity/unitPrice/subtotal). Dinheiro = **string decimal** ("320.00"); campos
          `title` (default "Ordem de Serviço", permite "Orçamento"/"Recibo"), `status`, `description`,
          `discount`, `total`, `notes`, `footer`, `watermark` (bool, regra `plan==free`), `watermarkText`.
        - `interface OsPdfGenerator { generate(data): ByteArray }` + `expect fun createOsPdfGenerator()`.
          Android: `AndroidOsPdfGenerator` via `android.graphics.pdf.PdfDocument` (A4 72dpi, sem novas
          deps, sem `Context`) — cabeçalho com logo+nome+contato e título/nº/status à direita, bloco do
          cliente, descrição, tabela de itens (desc × qtd × unit = subtotal), desconto condicional, total
          em caixa escura destacada, observações, rodapé e marca d'água rotacionada ~8% quando
          `watermark=true`. iOS: **placeholder** que lança `OsPdfNotSupportedException` (TODO
          `UIGraphicsPDFRenderer` em host macOS).
        - Funções públicas: `generateOsPdfBytes(data)`, `generateAndShareOsPdf(data, fileName?,
          shareTitle?, shareHandler?)` (integra o `ShareHandler` existente — `shareFile` PDF) e
          `defaultOsPdfFileName(data)`. Exceção `OsPdfNotSupportedException` para fallback no iOS.
        - Reusa `formatCurrencyBRL` (core/format) via helper interno `OsPdfFormat` (parse string-decimal
          tolerante → BRL). Testes `OsPdfTest` (11 casos commonTest, verdes). Paridade visual com o PDF
          da weblib (GAP-MOS-W-04). **Pendência iOS:** render nativo em host macOS (herda item de
          prioridade alta). Telas: A9 (Detalhe), A10 (Pré-visualização/Compartilhar).
- [x] **GAP-MOS-M-01 / GAP-EMP-M-01 — `AppFab` (FloatingActionButton themável)** — **entregue na 2.23.0.**
      `ui/components/AppFab.kt`: FAB padronizado pelo tema (cores default `primary`/`onPrimary`, overrideáveis),
      `icon` + `contentDescription` (a11y), `label`/`extended` para a variante estendida (ícone+texto) e
      `enabled` (esmaece + suprime clique). Promove os contornos locais do Emprestei (`core/ui/AppFab.kt`) e do
      MinhaOS/MOS. **2+ consumidores confirmados.** Migração: trocar o `AppFab` local por
      `br.com.codecacto.kmplib.ui.components.AppFab` (próxima passada, com dev-mobile). Telas: A5 (Home), A6.

> **Reuso de gaps já no backlog (NÃO recriar) — citados no design do MinhaOS:**
> **GAP-CR-04 (`PaywallScreen`)** → A16 Paywall — modelo freemium **definido** (5 OS/mês + marca d'água;
> Pro R$24,90/mês · R$249/ano), **2º+ consumidor confirmado, reforça promoção**;
> **GAP-CR-05 (`SettingsRow`/`ListItem`)** → A15 Perfil/Configurações — +1 consumidor;
> **GAP-SAL-05 / GAP-RF-M-04 (`OnboardingPager`)** → A2 Onboarding — +1 consumidor (contorno: `HorizontalPager`);
> **GAP-09 (single-select em `AppMultiSelect`)** → A14 unidade do serviço (contorno: `SegmentedControl`);
> **GAP-11 (`ClipboardHandler`)** → A9 copiar link público (contorno: `ShareHandler`);
> **UI de upload com progresso** (prioridade alta/média) → A4/A6 upload do logo/fotos (contorno: `LoadingOverlay`).

### QuemMeDeve — gaps reportados no fechamento da Onda 3 (product-owner, 2026-06-13)

> Origem: `QuemMeDeve/docs/roadmap.md` (dívidas da Onda 3 — compartilhar resumo amigável + PDF).
> App KMP Android/iOS offline-first (Arq. B) sobre Firestore. A Onda 3 reusou o `FinanceReportPdfGenerator`
> da kmplib (2.21.0) via mapper para `FinanceReportPdfData` e o `ShareHandler`/`UrlLauncher` p/ compartilhar.
> Dois gaps detectados — ambos **Baixa**, contornados no app hoje.

- [ ] **GAP-QMD-M-04 — Template de PDF "resumo de cobrança / extrato do devedor" + render iOS do
      `FinanceReport`** — Baixa. (a) Hoje o QuemMeDeve **mapeia** o resumo do devedor para
      `FinanceReportPdfData` (relatório financeiro) por falta de um template dedicado de **"extrato do
      devedor / resumo de cobrança"** (devedor + parcelas em aberto + total a receber, tom não
      intimidatório). Candidato a template próprio de PDF na kmplib (par mobile/web). (b) O
      `FinanceReportPdfGenerator` **só tem render nativo no Android** (iOS = placeholder/fallback de texto,
      herda o item de prioridade alta "publicar artefatos iOS / render PDF iOS em host macOS") — por isso o
      app **cai em fallback de texto no iOS** ao gerar PDF. **Contorno atual no app:** mapear para
      `FinanceReportPdfData` + fallback iOS → compartilhar texto. Confirmar 2º consumidor antes de promover
      o template dedicado.
- [ ] **GAP-QMD-M-05 — `PhoneFormatters` normalizar p/ DDI/WhatsApp (E.164)** — Baixa. Hoje a kmplib formata
      telefone BR (`PhoneMask`/`PhoneFormatters`) mas **não normaliza para E.164** (DDI + DDD, sem
      separadores) exigido pelo deep link do WhatsApp. O QuemMeDeve implementou `normalizeBrPhone` **no app**
      (`ShareSummaryViewModel`) como contorno. Candidato a item de lib: helper puro
      `normalizeToE164(raw, defaultCountryCode = "55"): String?` em `core/format`. Serve a qualquer app que
      compartilhe via WhatsApp (≥2 apps prováveis). **Contorno atual:** função local no app.

### MinhaObra — gaps reportados pelo ux-designer (2026-06-13)

> Origem: `MinhaObra/docs/design/wireframes.md` (§ Gaps de lib) + `flows.md`. App KMP Android/iOS + web
> (paridade) sobre Firebase (Auth+Firestore+Storage), Arq. A standalone (sem backend Ktor no MVP).
> 2 papéis: GESTOR (cria/edita) × CLIENTE (read-only). 4 módulos: obras→etapas (% progresso), registro
> fotográfico datado, diário de obra, relatório PDF + link/portal do cliente. Freemium: Free 1 obra ativa
> + PDF com marca d'água; Pro destrava (entitlement server-side via admin-api). **Foco de canteiro:** toques
> grandes, alto contraste, upload resiliente a rede ruim. Reusa AMPLAMENTE a kmplib: `LoginScreen`/
> `RegisterScreen` 2.0, `AuthRepository`(+`IAuthRepository`), `FirestoreService` (+`runTransaction`),
> `StorageService` (+`deletePrefix` LGPD), `AppTopBar`/`BackTopBar`/`AppBottomNavBar`, `AppTextField`/
> `AppTextArea`/`FormContainer`/`NumberField`, `Card`/`Avatar`/`StatusBadge`/`EmptyState`/`SkeletonBox`/
> `LoadingOverlay`/`OfflineBanner`/`ConfirmationDialog`/`ErrorModal`/`Toast`, `ImagePicker`/`FilePicker`/
> `FullScreenImageViewer`/`ZoomableBox`, `AppDatePicker`/`SegmentedControl`/`FilterChipRow`/`AppMultiSelect`/
> `AppCheckbox`/`AppSwitch`/`AppBottomSheet`/`ThemeChipGrid`, `EmailValidator`/`PhoneMask`,
> `BrazilianStates`/`BrazilianCities`, `ShareHandler`/`UrlLauncher`/`BitmapEncoder`, `ReaderView` (termos),
> **`monetization/entitlement` + `PaywallScreen` + `UsageMeter`/`UsageBadge` (2.22.0 — Onda 5 SEM gaps)**.

- [x] **GAP-MO-M-09 — Template de PDF de ACOMPANHAMENTO DE OBRA (marca d'água Free condicional)** —
      **ENTREGUE (preparação adiantada Onda 2) na 2.26.0 (Android render; iOS placeholder).** Novo par no
      módulo `pdf/`: modelo comum serializável **`WorkReportPdfData`** (`pdf/WorkReportPdfData.kt`) +
      `interface WorkReportPdfGenerator`, `createWorkReportPdfGenerator()` (expect/actual),
      `generateWorkReportPdfBytes(data)`, `generateAndShareWorkReportPdf(...)` (reusa `ShareHandler`),
      `defaultWorkReportPdfFileName(workName)` (`pdf/WorkReportPdfGenerator.kt`). **Shape do C-5 (espelhar na
      weblib GAP-MO-W-09 — manter IDÊNTICO):** `company: WorkReportPdfCompany(name, phone?, logoBytes?)` (logo
      só Pro); `workName`; `address?`; `periodLabel?`; `generatedAtLabel`; `overallProgress: Float (0..1)`;
      `stages: List<WorkReportStage(name, statusLabel, progress: Float)>`; `photos: List<WorkReportPhoto(
      imageBytes: ByteArray, caption?, takenAtLabel?)>` (**bytes, não URL** — a lib não baixa; carimbo DP-7
      resolvido no app e passado como `takenAtLabel`); `diaryEntries: List<WorkReportDiary(dateLabel,
      weatherLabel?, crewLabel?, notes)>`; `watermark: Boolean` + `watermarkText?` (regra de plano decidida no
      app). **Android:** render nativo `PdfDocument` (A4, cabeçalho marca+período, bloco da obra com barra de
      progresso geral, seção Etapas com barra/%, grade 2-col de fotos com center-crop + legenda + carimbo,
      blocos de diário com wrap, paginação automática, marca d'água -45° por página quando `watermark=true`).
      **iOS:** placeholder (`OsPdfNotSupportedException`; TODO `UIGraphicsPDFRenderer` em host macOS). Testes
      `WorkReportPdfDataTest` (5 casos commonTest, verdes). **Decisão DP-1: PDF client-side no MVP.**
      **PENDENTE p/ Onda 4:** (1) fechar/validar o shape com o lib-web (C-5) — `WorkReportPhoto` usa
      `imageBytes`; se a weblib preferir URL, alinhar; (2) render iOS em host macOS; (3) o app monta o
      `WorkReportPdfData` a partir do domínio MinhaObra.
- [x] **GAP-MO-M-02 — `AppProgressBar` (barra de progresso linear themável)** — **ATENDIDO em 2.25.0.**
      `ui/components/AppProgressBar.kt` (commonMain). API: `AppProgressBar(progress: Float /* 0f..1f */, ...)`
      + overload `AppProgressBar(percent: Int /* 0..100 */, ...)`; `tone: ProgressTone`
      (Primary/Success/Warning/Error/Info → tokens do tema), `height: Dp = 8.dp`, `showLabel`, `label`,
      overrides `color`/`trackColor`. Cores via `MaterialTheme.colorScheme` + `AppColors.current` (sem
      hardcode); a11y via `ProgressBarRangeInfo`. Clamp defensivo (`normalizeProgress`/`percentToFraction`,
      testados em `AppProgressBarTest`). Usado no progresso geral da obra (dashboard 2.1), por etapa (2.2)
      e nas listas de obras (1.1/1.2).
- [x] **GAP-MO-M-05 — `ImageGallery` (grid de imagens com lazy load + estado por item)** —
      **ENTREGUE (preparação adiantada Onda 2) na 2.26.0.** `ui/components/ImageGallery.kt` (commonMain):
      `ImageGallery(items: List<GalleryItem>, onItemClick: (id) -> Unit, multiSelect: Boolean = false,
      selectedIds: Set<String> = emptySet(), columns: Int = 3, spacing, contentPadding)` — `LazyVerticalGrid`
      + `AsyncImage` (Coil, já dependência da lib) com center-crop. Tipo `GalleryItem(id, model: Any?, status)`
      e enum `GalleryItemStatus` (NONE/UPLOADING/FAILED/UPLOADED) → overlay por item (spinner / ícone de erro /
      check de sucesso). **Modo navegação** (default) dispara `onItemClick`; **modo seleção** (`multiSelect`)
      alterna seleção com overlay de acento + check (o app mantém o `Set` e atualiza no callback) — atende o
      seletor de fotos do relatório (3.2/5.1, fecha GAP-MO-M-08). Cores 100% via tema. **PENDENTE p/ Onda 3:**
      agrupamento por data (o app passa seções ou a lib ganha overload futuro); render visual iOS (commonMain
      puro + Coil, deve compilar sem mudança).
- [x] **GAP-MO-M-06/07 — UI de upload com progresso/fila + compressão de imagem no cliente** —
      **ENTREGUE (preparação adiantada Onda 2) na 2.26.0.** (a) **Fila de upload com progresso/retry:**
      `firebase/storage/UploadQueue.kt` (commonMain) — classe `UploadQueue(storageService)` que reusa
      `StorageService.uploadBytesWithProgress`, processa **sequencialmente** (resiliente a rede de canteiro,
      NFR do PRD), expõe `items: StateFlow<List<UploadItem>>` e oferece `enqueue`/`enqueueAll`/`process()`/
      `retry(id)`/`remove(id)`. Modelo `UploadItem(id, fileName, fraction, status, downloadUrl?, errorMessage?)`
      (derivados `percent`/`isTerminal`/`isFailed`/`isUploading`), enum `UploadStatus`
      (PENDING/UPLOADING/COMPLETED/FAILED) e `UploadRequest(id, fileName, path, bytes, mimeType?)`. UI:
      `ui/components/UploadProgressItem.kt` — `UploadProgressItem(item, onRetry?)` (barra + % / check verde /
      erro+retry) e `UploadQueueView(items, onRetry?)` (lista vertical). (b) **Compressão de imagem:**
      `platform/ImageCompressor.kt` (expect/actual) — `ImageCompressor.compress(bytes, maxDimension=1600,
      quality=80, format=JPEG): ByteArray` + `createImageCompressor()`, enum `ImageCompressFormat` (JPEG/PNG).
      **Android:** `Bitmap`/`BitmapFactory` (scale-down + recompress). **iOS:** **implementado de fato** via
      Skia (`org.jetbrains.skia`, mesmo motor do `BitmapEncoder` — decode → resize linear → encode), validar
      qualidade em host macOS. Best-effort: entrada indecodificável volta como veio (nunca lança). Testes
      `UploadItemTest` (4 casos commonTest, verdes). Fecha também a lacuna geral **"UI de upload com progresso"
      / GAP-06** (3º consumidor — promoção confirmada). **PENDENTE p/ Onda 3:** depende do contrato C-4
      (Storage/paths) para o app cablar `path`/`bytes`; cancelamento de upload em curso não exposto (limitação
      do GitLive 2.1.0 — `uploadBytesWithProgress` sem progresso intermediário real até GitLive evoluir).
- [ ] **GAP-MO-M-10 — `QRCode` no app (mostrar QR do portal do cliente)** — Baixa · Onda 4. A weblib já tem
      `QRCode`; a kmplib não. Útil para o gestor mostrar o QR do link do portal (5.3). Sugestão:
      `QRCode(content: String, size: Dp, logo: ImageBitmap? = null)` (commonMain via lib QR multiplataforma
      ou render próprio). Candidato a `ui/components`. Contorno no MVP: compartilhar só o link via `ShareHandler`.
- [x] **GAP-MO-M-03 — Lista reordenável (drag-to-reorder) para etapas** **(Entregue na 2.221.0 — `ReorderableList`, com ações de acessibilidade no lugar das setas.)** — Média · Onda 2.
      **= GAP-10 (Exiba)** já no backlog (Prioridade baixa) — 2º consumidor confirmado (reordenar etapas
      da obra, tela 2.2). Reforça promoção. Contorno no MVP: campo "ordem" (`NumberField`) + reordenar lógico.
- [ ] **GAP-MO-M-04 — `AppSlider` (0–100%) para % de progresso da etapa** — Baixa · Onda 2.
      Slider themável para a tela 2.3. Sugestão: `AppSlider(value, valueRange, onValueChange, steps?)` sobre
      o `Slider` do Material 3. Contorno no MVP: `NumberField` 0–100 (não trava a onda).

> **Reuso de gaps já no backlog (NÃO recriar) — citados no design do MinhaObra:**
> **Deep-link router** (Prioridade média) → GAP-MO-M-01: abrir convite `/convite/[token]` no app (telas 0.6/2.4);
> **UI de upload com progresso** (Prioridade alta / GAP-06) → GAP-MO-M-06: +1 consumidor;
> **GAP-10 (lista reordenável)** → GAP-MO-M-03: +1 consumidor;
> **GAP-CR-05 (`SettingsRow`/`ListItem`)** → Configurações (7.3) — +1 consumidor.
> **Onda 5 (monetização) SEM gaps:** `monetization/entitlement` + `PaywallScreen` + `UsageMeter`/`UsageBadge`
> (2.22.0) cobrem Paywall (6.1)/Status (6.3); `PurchaseManager`/RevenueCat cobre o checkout (6.2).

## Prioridade média
- [ ] **GAP-RF-M-05 — `RemoteConfigService` (wrapper genérico de Firebase Remote Config)** — reportado por
      lib-mobile durante a entrega da 2.15.0 (ReciboFacil). Hoje a kmplib só tem `AdRemoteConfig` (internal,
      acoplado a ads). ReciboFacil precisa de Remote Config para o **limite Free parametrizável** (DP-07:
      "Limite (5) parametrizável via Remote Config"). Candidato a `core/config` (ou `firebase/config`):
      wrapper suspend tipado sobre GitLive `Firebase.remoteConfig` (`getLong/getBoolean/getString` com
      defaults, `fetchAndActivate`, `minimumFetchInterval` configurável). A dependência GitLive
      `firebase-config` **já está no classpath** (ver `library/build.gradle.kts`). **Contorno no MVP do
      ReciboFacil:** usar o SDK Firebase Remote Config direto (GitLive `Firebase.remoteConfig`) no app, ou
      constante local até o wrapper existir. Serve a qualquer app freemium com parâmetros remotos (≥2 apps).
- [x] **GAP-SAL-08 — Agendamento de notificação local DIÁRIA RECORRENTE** — **entregue na 2.17.0**
      (Salmos Onda 3, lembrete diário das telas #2/#10; serve também Doses de Alegria e Call Recorder — ≥2 apps).
      Adicionado ao `NotificationScheduler` (`platform`, expect/actual) o método
      **`scheduleDailyNotification(id: Int, title, body, hour: Int, minute: Int, data, channelId?, isCritical)`**
      que dispara TODO dia no horário local `hour:minute`. `scheduleNotification` (disparo único por `Instant`)
      mantido intacto; `cancelNotification(id)` cancela tanto o único quanto o diário (cobre o toggle de desligar
      o lembrete). **Android:** `AlarmManager.setExactAndAllowWhileIdle` (fallback `setAndAllowWhileIdle` quando
      `canScheduleExactAlarms()==false` em API 31+) com **reagendamento do próximo dia dentro do
      `NotificationReceiver`** após cada disparo; helper público/testável `AndroidNotificationScheduler
      .nextDailyTriggerMillis(hour, minute, now)` calcula o próximo horário (hoje se ainda não passou, senão
      amanhã); extras de recorrência (`EXTRA_DAILY/HOUR/MINUTE/CRITICAL`) propagados no Intent; canais
      default/critical reaproveitados. **iOS:** `UNCalendarNotificationTrigger` com `DateComponents(hour, minute)`
      e `repeats=true` (compilável; valida em host macOS). **Limitação Android (documentada):** a lib NÃO registra
      `BOOT_COMPLETED` receiver — após reiniciar o aparelho o alarme é perdido e só é restaurado quando o app
      reabre; **recomendação ao dev-mobile:** reagendar o lembrete no `onCreate`/abertura do app (idempotente,
      mesmo `id`). Consumidor Android deve declarar `POST_NOTIFICATIONS` (API 33+),
      `SCHEDULE_EXACT_ALARM`/`USE_EXACT_ALARM` e registrar `NotificationReceiver` no manifest.
      `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL →
      `br.com.codecacto:kmplib:2.17.0` (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes de host macOS).
- [~] **i18n (strings parametrizadas)** — **NÃO É GAP DE LIB (auditoria 2026-06-27).** O mecanismo
      OFICIAL **Compose Multiplatform Resources** (`org.jetbrains.compose.resources` →
      `stringResource(Res.string.x, arg1, arg2)` + `composeResources/values-*/strings.xml`) já cobre i18n
      **com parametrização** e está EM PRODUÇÃO no Super 8 (pt/en/es: `values-en`, `values-es`,
      `LocalizedEnums.kt`, `ValidationError.kt` usa `stringResource(..., name)`). As telas da própria lib
      já recebem os textos via `*Texts` injetados pelo app (`PaywallTexts`/`FeedbackTexts`/`DeveloperTexts`/
      `ContactTexts`). Construir um módulo i18n próprio na kmplib **reinventaria o framework oficial** e
      violaria o padrão-ouro (além de não conseguir compartilhar o `Res` gerado por-módulo). Recomendação
      para apps multi-idioma: usar Compose Resources direto. Item mantido só p/ registro; **nada a
      implementar na lib**.
- [~] **Deep-link router** — **SEM CONSUMIDOR REAL (auditoria 2026-06-27); especulativo.** Grep nos 4
      apps ativos (Super 8 / Meu Advogado / LocAki / Influencer): nenhum tem handling de deep link — só os
      intent-filters padrão `MAIN`/`LAUNCHER` no manifest; o `ACTION_VIEW` do LocAki é apenas abrir URL no
      browser (equivalente a `UrlLauncher`). A demanda só aparece **antecipada** no design do MinhaObra
      (GAP-MO-M-01: abrir convite `/convite/[token]`), que não é app ativo. Pela regra "não inventar feature
      sem consumidor", NÃO implementar agora. Reabrir quando ≥1 app real precisar (aí projetar
      `DeepLinkRouter` parser commonMain + `onNewIntent`/`UIApplicationDelegate` expect/actual).
- [ ] **UI de upload com progresso (frontend visual)** — `UploadProgressBar`/`UploadCard` sobre o
      `UiResource` agora disponível; complementa o item de upload da prioridade alta (ver GAP-06).

## Prioridade baixa
### Exiba — contornáveis no MVP
- [x] **GAP-03 — `FilterChipRow` / `ChipGroup`** — entregue na 2.7.0 (ver Concluído). Chips de
      filtro single-choice scrolláveis para listas filtráveis.
- [x] **GAP-01 — `SegmentedControl` / Tabs inline** — entregue na 2.5.0 (ver Concluído).
- [x] **GAP-10 — Lista reordenável drag-to-reorder** **(Entregue na 2.221.0 — `ReorderableList`, com ações de acessibilidade no lugar das setas.)** — componente de lista com drag para reordenar
      itens (ex.: fila de próximos contratantes).
- [ ] **GAP-09 — Modo single-select em `AppMultiSelect`** — `AppMultiSelect` só faz multi por
      construção. Adicionar modo `singleSelect=true` ou criar `AppSingleSelect` com busca.
- [ ] **GAP-11 — `ClipboardHandler` expect/actual** — helper `copyToClipboard(text: String)` para
      copiar código de convite. Contorno atual: usar `ShareHandler`.

> **GAP-05 — descartado (não é gap):** `AppTopBar` e `BackTopBar` já expõem
> `actions: @Composable RowScope.()->Unit`. Não registrar.

## Candidatos (validar via /lib-audit, cruzar com KMPLIB_REUSE_ANALYSIS.md)
- [ ] [item] — onde aparece — esforço estimado

## Concluído
- [x] **2.141.0 — `EntitlementProvider.loadOfferings()`: falha de leitura deixou de virar "catálogo
      vazio".** Achado do security-review do **Torneio de Pênalti** (23/ago/2026): `offerings()` fazia
      `getOfferings().getOrDefault(emptyList())`, então "não falei com a loja" chegava ao app idêntico a
      "a loja não tem plano" — abrir o paywall **sem rede** disparava `PaymentAlertKind.PaywallSemPlano`
      (Fatal, "impossível vender") e, como o `PaymentAlertReporter` manda um alerta por tipo por sessão,
      o falso positivo **queimava o alerta verdadeiro**. Entregue: `OfferingsOutcome`
      (`Disponivel`/`Vazio`/`Falha(mensagem, code)`/`Indisponivel` + `pacotes`,
      `catalogoVazioConfirmado`, `Falha.incidente`, fábricas `dePacotes`/`deResultado`) e
      `EntitlementProvider.loadOfferings()`, sobrescrito nos dois providers da lib (repositório ausente
      ⇒ `Indisponivel`, nunca `Vazio`). **Aditivo:** `offerings()` intacto, `loadOfferings()` com default
      delegando a ele. 13 testes novos (`OfferingsOutcomeTest`). Migração dos apps que alertam: mover o
      alerta de `pacotes.isEmpty()` para o ramo `OfferingsOutcome.Vazio`.
- [x] **2.26.0 — Preparação adiantada das Ondas 3/4 do MinhaObra (galeria/upload/compressão + PDF de obra).**
      Entregue durante a Onda 2 (sem bloquear) para reduzir risco de cronograma. **(a) Par PDF de obra
      (GAP-MO-M-09, prioridade máxima):** novo template no módulo `pdf/` — `WorkReportPdfData` (shape do C-5,
      espelhado na weblib GAP-MO-W-09) + `WorkReportPdfGenerator` (expect/actual; Android render `PdfDocument`
      com barra de progresso/etapas/grade de fotos/diário/marca d'água; iOS placeholder), atalhos
      `generateWorkReportPdfBytes`/`generateAndShareWorkReportPdf`/`defaultWorkReportPdfFileName`. **(b)
      Galeria (GAP-MO-M-05):** `ui/components/ImageGallery` (`GalleryItem`/`GalleryItemStatus`, multiSelect,
      Coil). **(c) Upload (GAP-MO-M-06):** `firebase/storage/UploadQueue` (fila sequencial + retry,
      `UploadItem`/`UploadStatus`/`UploadRequest`) + `ui/components/UploadProgressItem`/`UploadQueueView` —
      fecha também GAP-06/Exiba "UI de upload". **(d) Compressão (GAP-MO-M-07):** `platform/ImageCompressor`
      (expect/actual; Android Bitmap, iOS Skia real). Tudo **aditivo** (não quebra API). Testes
      `WorkReportPdfDataTest` (5) + `UploadItemTest` (4) verdes; `:kmplib:compileDebugKotlinAndroid` e
      `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.26.0` (`kmplib` metadata +
      `kmplib-android`; klibs iOS pendentes de host macOS). **Pendências p/ Ondas 3/4:** fechar shape C-5
      (imageBytes vs URL) com lib-web; contrato C-4 Storage; render iOS dos PDFs; app monta os modelos.
- [x] **2.24.1 — Fix de seguranca: `EntitlementDto.toModel()` ignorava `active`/`status` (autopromocao).**
      Achado na verificacao cross-component da Onda 2R (Emprestei). O `toModel` derivava `planCode` so do
      `plan?.code`; como o admin-api devolve `plan` mesmo para entitlement EXPIRED/CANCELED, um direito
      inativo com `plan.code = premium_*` era mapeado como premium (`isFree=false`) => acesso ilimitado sem
      direito vigente. Correcao: o plano pago so vale quando `active || status == "ACTIVE"`; caso contrario
      rebaixa para `free` sem features (espelha a weblib `premium = active && !isFreePlan`). Modelo
      `Entitlement` ganhou `isPremium` (= nao-free) e `isFree` passou a tratar `plano` vazio como free.
      Testes novos em `EntitlementModelTest` cobrem activePremium→premium, inativo(EXPIRED/CANCELED)→Free,
      statusACTIVE→premium, sem plano→Free. Suite do modulo verde; Android compila; publicado em mavenLocal.
- [x] **2.24.0 — `monetization/entitlement` alinhado ao contrato canonico `/monet` do admin-api + `assertUsage`
      (GAP-EMP-M-02).** Correcao reportada pelo code-review do Emprestei: o modulo falava rotas `/v1/{slug}/...`
      e esperava payload direto em PT — quebrado contra o admin-api real. Agora fala o **contrato de fio
      canonico** (`AdminUnificado/admin-api/docs/03-monetizacao-contrato.md`):
        - **Rotas:** `AdminApiEntitlementRepository` migrou de `/v1/{slug}/entitlement|usage/{feature}|plans`
          para **`GET /monet/{slug}/{entitlement,usage?feature=,plans}`** + **`POST /monet/{slug}/assert`**.
        - **Envelope `{ ok, data }`:** desembrulha `data` antes de mapear (helper `unwrap`).
        - **Mapeamento EN→PT na camada de rede** (decisao: modelos PT mantidos, sem churn nos consumidores):
          DTOs de fio internos `EntitlementDto`/`UsageDto`/`PlanDto` (`active`/`plan`/`status`/`source`/
          `validUntil`; `count`/`limit`/`remaining`/`unlimited`; `code`/`name`/`price`/`limits`) mapeados para
          `Entitlement`/`UsageSnapshot`/`Plan`.
        - **Auth:** envia o **Firebase ID token do usuario** em `Authorization: Bearer <idToken>` (passar
          `authToken = { auth.getIdToken().getOrNull() }` — `IAuthRepository.getIdToken` ja existe). **Removido
          o `?tenant=`** (servidor deriva o tenant do uid; divergente → 403).
        - **`assertUsage(feature, currentCount, amount=1): AssertResult` (novo, GAP-EMP-M-02):** `POST .../assert`
          body `{feature, currentCount, amount}` → `AssertResult.Allowed` (200) | `Denied(QuotaExceeded)` (402, de
          `error.details`) | `Failed(code, message)` (rede/HTTP). Classifica por **status** (robusto a
          `expectSuccess` on/off). No `EntitlementController`: `assertUsage(...)` (cru) e
          `assertUsageInto(state, ...): Pair<EntitlementState, Boolean>` (abre paywall no Denied / seta error no
          Failed). **Centraliza o `QuotaAssertClient` que cada app freemium recriava.**
        - **`parseQuotaExceeded`/`quotaExceededOrNull` corrigidos:** leem de `error.details` do envelope e
          convertem `limite`/`contagem` **string→int** (BigDecimal serializado); mantem retrocompat com payload
          direto. Modelos `QuotaExceeded`/`Entitlement`/`UsageSnapshot`/`Plan` **inalterados** (compativel).
      Testes `monetization/entitlement/*`: +6 casos (`assertUsage`/`assertUsageInto` Allowed/Denied/Failed,
      envelope canonico com strings + numerico) — **verdes**. `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL;
      `:kmplib:testDebugUnitTest --tests "...entitlement.*"` SUCCESSFUL; `:kmplib:publishToMavenLocal` BUILD
      SUCCESSFUL → `br.com.codecacto:kmplib:2.24.0` (`kmplib` metadata + `kmplib-android`; targets iOS pendentes de
      host macOS — codigo e commonMain puro). **Migracao Emprestei:** remover o `QuotaAssertClient` local e usar
      `EntitlementRepository.assertUsage`/`EntitlementController.assertUsageInto`; conferir que o `authToken`
      injeta o Firebase ID token e que nao envia `tenantId`.
- [x] **2.22.0 — Padrao freemium-com-limite (doc 03 §4): `monetization/entitlement` + UsageMeter + PaywallScreen.**
      Materializa o Pilar 3 de Monetizacao no mobile, **reusando** `PurchaseManager`/RevenueCat (compra) e
      `core/network` (`ApiResult`/`handleApiCall`) — **NAO recriou billing**. Quota e **server-side** (fonte de
      verdade = `admin-api`/`backlib-quota`); o cliente so EXIBE "X de Y" e abre paywall, nunca decide/incrementa.
      Novo submodulo `monetization/entitlement` (commonMain puro):
        - **Modelos serializaveis** espelhando o contrato do admin-api: `Entitlement` (`plano`/`features:
          Set<String>`/`validoAte`/`fonte`; `hasFeature`/`isFree`/`FREE`), `UsageSnapshot` (`feature`/`contagem`/
          `limite` [-1=ilimitado]/`restante?`/`janelaFim?`; derivados `remaining`/`isExhausted`/`fraction`/
          `isUnlimited`), `Plan` (`plano`/`nome`/`preco: String?` decimal canonico — NUNCA Double/`moeda`/
          `intervalo`/`storeProductId?`/`destaques`).
        - **402 → Paywall:** `QuotaExceeded(feature, limite, contagem, upgradeUrl?)` +
          `ResponseException.quotaExceededOrNull()` (extrai do 402/429 do Ktor) + `parseQuotaExceeded(body)` (corpo
          bruto) + `toUsageSnapshot()`.
        - **Leitura (fonte de verdade):** `interface EntitlementRepository` (`getEntitlement`/`getUsage`/`getPlans`
          → `ApiResult`) + impl `AdminApiEntitlementRepository(httpClient, baseUrl, projectSlug, authToken)` (Ktor
          core puro + kotlinx-json, **sem ContentNegotiation** — nao forca config no HttpClient do app; rotas
          `/v1/{slug}/entitlement|usage/{feature}|plans`). So LE — cliente nunca se autopromove.
        - **MVI:** `EntitlementState` (embute no State da tela: `entitlement`+`isPremium`+`usage`+`paywall`;
          `hasFeature`=premium OU entitlement; `withUsage`/`showingPaywall`/`dismissingPaywall`) +
          `EntitlementController(repository)` (reducer: `refresh`/`refreshUsage`/`plans(cache)`/`purchase(plan)` via
          RevenueCat/`restore`).
        - **Offline/UX:** `LocalUsageCounter(prefs, projectSlug)` (contagem local via `AppPreferences` — so UX
          otimista, NUNCA gate de negocio).
        - **UI:** `ui/components/UsageMeter(usage, label?, warnThreshold)` + `UsageBadge(usage)` (tema via
          `MaterialTheme`/AppTheme, barra vira cor de erro perto do limite, sem hardcode) +
          `ui/screens/paywall/PaywallScreen(state, onAction, texts)` stateless (padrao telas 2.0) com
          `PaywallState`/`PaywallAction`(SelectPlan/Restore/Dismiss)/`PaywallTexts` — cards de plano (preco BRL,
          destaques) + CTA `AppButton` que dispara compra. Sem cores hardcoded.
      Testes `monetization/entitlement/*` (22 commonTest: `EntitlementModelTest` 12, `EntitlementStateTest` 5,
      `EntitlementControllerTest` 5 com fake repository) — **todos verdes**.
      `:kmplib:compileCommonMainKotlinMetadata` BUILD SUCCESSFUL; `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL;
      `:kmplib:testDebugUnitTest --tests "...entitlement.*"` **22/22 verdes**; `:kmplib:publishToMavenLocal` BUILD
      SUCCESSFUL → `br.com.codecacto:kmplib:2.22.0` (`kmplib` metadata + `kmplib-android`; targets iOS SKIPPED em
      Windows — todo o codigo novo e **commonMain puro**, compila em iOS sem mudanca; klibs iOS pendentes de host
      macOS, herdam item de prioridade alta). **Fecha GAP-CR-04 (`PaywallScreen`)** e atende os reusos previstos por
      ReciboFacil (Onda 4) e MinhaOS (A16). **Consumo nos apps:** injetar `AdminApiEntitlementRepository` +
      `EntitlementController` (Koin); ViewModel guarda `EntitlementState` no State; na rota consumivel, ao receber
      `402` chamar `quotaExceededOrNull()` → `state.copy(ent = ent.showingPaywall(quota))`; renderizar `PaywallScreen`
      quando `ent.isPaywallOpen`; `SelectPlan` → `controller.purchase(plan)` → apos webhook, `controller.refresh(ent)`.
- [x] **2.33.0 — RECONCILIAÇÃO de merge (origin/main ↔ local).** As duas pontas evoluíram o módulo
      `monetization/entitlement` em paralelo a partir da 2.22.0. Resolução (regra UNIÃO): adotado o
      **contrato canônico local** (envelope `{ok,data}`, DTOs EN→PT, `assertUsage`/`AssertResult`/
      `assertUsageInto`, `Entitlement.isPremium`, segurança `EntitlementDto.toModel()` rebaixa inativo →
      free, `UsageSnapshot`/`Plan` Int) por ser o mais completo e o documentado no `kmplib-catalog`. **Do
      origin/main foram preservados:** o **cache curto em memória (TTL 60s)** + `invalidateCache()` (portados
      para o `AdminApiEntitlementRepository` canônico) e, integralmente e sem conflito, **`core/data`
      (`RestRepository` online-first)** e o **feedback identificado 2.25.0** (campos `name/email/whatsapp`).
      **Não re-adicionado (dívida consciente p/ não causar churn de contrato):** o modo `/me`
      (`pathPrefix`/`forUserAuth`) do origin/main 2.22.0 e os testes do contrato antigo
      (`AdminApiEntitlementRepositoryTest`/`QuotaExceededTest`/`UsageSnapshotTest`, que assumiam o shape
      sem-envelope/Long) — removidos por incompatibilidade com o contrato canônico. Se algum consumidor
      depender do `forUserAuth`/`pathPrefix`, reabrir item para re-portar sobre o contrato canônico.
- [x] **2.22.0 — `AdminApiEntitlementRepository`: modo user-auth (`/me`) com Firebase ID token**
      (Migração assinatura Fase 1, origem Super 8 + LocAki). Até a 2.21.0 o repositório só montava o
      prefixo fixo `{base}/v1/{slug}` (rotas service-token). Apps que leem o **próprio** entitlement
      precisam da árvore Firebase-authed `{base}/v1/projects/{slug}/me/...`. Mudança **aditiva,
      retrocompatível**:
      - Novo parâmetro `pathPrefix: String? = null` no construtor. `null` → prefixo legado
        `"$base/v1/$projectSlug"` (service-token, inalterado). Informado → `"$base$pathPrefix"`
        (ex.: `"/v1/projects/super8/me"`).
      - Factory `AdminApiEntitlementRepository.forUserAuth(httpClient, baseUrl, projectSlug,
        tokenProvider, cacheTtlMillis)` que já monta `pathPrefix = "/v1/projects/$projectSlug/me"`;
        `tokenProvider` deve devolver o **Firebase ID token** do usuário logado.
      - As 3 leituras (`/entitlement`, `/usage/{feature}`, `/plans`), desserialização, cache 60s e a
        regra "nunca conceder offline" são idênticas nos dois modos. `EntitlementController` inalterado.
      - Testes em `commonTest` cobrindo `pathPrefix` e o factory `/me` + envio do Bearer.
      - **Próximo (Fase 2):** migrar Super 8 e LocAki para instanciar via `forUserAuth(...)`.
- [x] **2.21.0 — Compra CONSUMÍVEL / pay-per-action no módulo de purchase** (Onda 4c, origem Meu Advogado).
      Até a 2.20.0 o módulo `monetization/purchase` só suportava assinatura/entitlement (`purchase()` lê
      `entitlements.active`). Meu Advogado cobra **por AÇÃO** via loja (IAP não-renovável,
      `NON_RENEWING_PURCHASE`): após a compra precisa do **transactionId/productId** da transação da loja
      para enviar à admin-api, que libera AQUELA solicitação no Firestore — `entitlements.active` NÃO
      contém o produto. APIs novas (aditivas, **não quebram** `purchase()`/`subscriptionState`/`isPremium`):
      - **`ConsumablePurchaseResult`** (sealed, `monetization/purchase/PurchaseState.kt`):
        `Success(transactionId: String, productId: String, store: String)` (store="play_store"|"app_store"),
        `Error(message: String, code: PurchaseErrorCode)`, `Cancelled`.
      - **`PurchaseRepository.purchaseConsumable(productId): ConsumablePurchaseResult`** (interface) + impl
        `RevenueCatPurchaseRepository`: reusa o padrão de `purchase()` (resolve `cachedProducts`,
        `suspendCancellableCoroutine`, `mapErrorCode`, trata `userCancelled`); no `onSuccess = {
        storeTransaction, _ -> }` lê `storeTransaction.transactionId` (nullable) e
        `storeTransaction.productIds.firstOrNull()` (nomes reais confirmados no jar `purchases-kmp-models
        2.2.13+17.23.0`). NÃO altera `_subscriptionState`. transactionId nulo/branco →
        `Error("transacao sem id", UNKNOWN)`.
      - **`expect/actual fun currentStore(): String`** (novo, em `PurchaseInitializer.kt`/.android/.ios):
        Android="play_store", iOS="app_store" (a `StoreTransaction` do SDK não expõe a store; segue o
        padrão android/ios do `PurchaseInitializer`).
      - **`PurchaseManager.purchaseConsumable(productId)`** (internal, delega ao repository; null →
        `Error("purchase nao inicializado", UNKNOWN)`).
      - **`MonetizationManager.purchaseConsumable(productId): ConsumablePurchaseResult`** (público — ponto
        de entrada do app, mesmo estilo dos métodos existentes).
      - Testes: `monetization/purchase/ConsumablePurchaseResultTest` (4 casos de shape, commonTest). O
        `RevenueCatPurchaseRepository` é `internal` e depende do SDK RevenueCat (não testável em commonTest
        sem fake do SDK).
      - **NÃO publicado pelo agente** (sandbox não builda KMP); o loop principal roda `:kmplib:
        publishToMavenLocal`. iOS: criado o `actual currentStore()` no `.ios.kt` (sem `expect` órfão);
        klibs iOS pendentes de host macOS. **Fase 2 (dev-mobile):** consumir no Meu Advogado — chamar
        `MonetizationManager.purchaseConsumable(productId)` no fluxo de cobrança por solicitação e enviar
        `Success.transactionId`/`productId`/`store` à admin-api para validação e liberação.
- [x] **2.20.0 — `monetization/entitlement`: padrão freemium-com-limite (paywall + UsageMeter).**
      Implementa o doc `03-monetizacao-spec.md` §4. Quota é **server-side** (admin-api/backlib-quota é a
      fonte de verdade); o cliente só LÊ/EXIBE "X de Y" e abre paywall — NUNCA decide/incrementa limite.
      **Reusa** `PurchaseManager`/RevenueCat (compra) e `core/network` (`ApiResult`/`handleApiCall`);
      não recria billing. APIs novas (todas em `monetization/entitlement/`, exceto UI):
      - Modelos `@Serializable`: `Entitlement` (`hasFeature`/`isFree`/`FREE`), `UsageSnapshot`
        (`remaining`/`isExhausted`/`fraction`/`isUnlimited`, limite -1 = ilimitado), `Plan` (preço como
        string decimal canônica, nunca Double).
      - 402/429 → Paywall: `QuotaExceeded` + `ResponseException.quotaExceededOrNull()` +
        `parseQuotaExceeded(body)` (tolerante) + `toUsageSnapshot()`.
      - Leitura: `interface EntitlementRepository`, impl `AdminApiEntitlementRepository(httpClient,
        baseUrl, projectSlug, authToken?=null, tokenProvider?, cacheTtlMillis=60_000)` — Ktor core puro
        (`bodyAsText` + kotlinx-json, sem exigir ContentNegotiation no consumidor; `expectSuccess=true`
        por request para que 4xx/5xx virem `ApiResult.Error` com o status correto). Cache curto em
        memória só p/ leitura degradada — **nunca concede cota offline** (erro não é cacheado).
        Rotas: `GET {baseUrl}/v1/{slug}/entitlement|usage/{feature}|plans`; header `Bearer` quando token.
      - MVI: `EntitlementState` (embute no State da tela) + `EntitlementController(repository)` (reducer
        não-ViewModel: `refresh`/`refreshUsage`/`plans(cache)`/`purchase(plan)` via
        `PurchaseManager.repository?.purchase(storeProductId)`/`restore`; usa `MonetizationManager.isPremium`).
      - Offline/UX: `LocalUsageCounter(prefs, projectSlug)` via `AppPreferences` — só UX otimista.
      - UI: `ui/components/UsageMeter` + `UsageBadge` (cor warning/error perto do limite via `AppColors`,
        "Ilimitado" quando isUnlimited; sem cor hardcoded) e `ui/screens/paywall/PaywallScreen` stateless
        (`PaywallState`/`PaywallAction`/`PaywallTexts` pt-BR; cards com preço via `Money.formatBRL` p/ BRL;
        responsivo via `BoxWithConstraints`).
      - Testes (commonTest, **verdes** em Android — 28 casos): `QuotaExceededTest`, `UsageSnapshotTest`,
        `EntitlementStateTest`, `AdminApiEntitlementRepositoryTest` (MockEngine 200/402/500 + rota + header).
      - **Limitação de build:** publicado em mavenLocal apenas como `kmplib` (metadata) + `kmplib-android`.
        Targets iOS estão desabilitados no servidor Linux (`kotlin.native.ignoreDisabledTargets`); como o
        módulo é 100% commonMain (sem expect/actual), basta republicar de um host macOS p/ completar iOS.
      - 2º consumidor do `PaywallScreen` (GAP-CR-04): destrava Call Recorder + ReciboFacil + MinhaOS.
- [x] **2.19.0 — Onda 2 do MinhaOS: (L2-M1) `core/money/Money` + (L2-M2) `FirestoreService.runTransaction`.**
      - **L2-M1 — `Money` promovido para a kmplib** (novo módulo `core/money/Money.kt`, commonMain puro).
        Primitiva de **cálculo exato de dinheiro em centavos** (`Long`) com string decimal canônica
        `"123.45"` ponta a ponta — NUNCA `Double` (plano-técnico §5). Origem: `MinhaOS/composeApp/.../core/
        util/Money.kt` (conceito duplicado no web). API genérica, **sem regra de negócio** (o gate de limite
        grátis do app NÃO entrou): `Money.ZERO`, `toCents`/`fromCents`/`normalize`, `subtotal(unitPrice,qty)`,
        `sum(values)` (NOVO), `total(subtotals,discount)` (piso 0), `balance(base,deduction)` (NOVO, piso 0),
        `fromDigits`/`toDigits` (máscaras), `formatBRL`. Distinto de `core/format/formatCurrencyBRL` (`Double`,
        só exibição) — Money é a primitiva de CÁLCULO. Testes `core/money/MoneyTest` (27 casos commonTest,
        **verdes**: ida-e-volta centavos, truncamento da 3ª casa, piso 0, qtd×preço, soma, saldo, BRL/negativo).
        Serve ≥2 consumidores (MinhaOS + web com a mesma convenção).
      - **L2-M2 — `FirestoreService.runTransaction`** (transação atômica idiomática sobre GitLive
        `FirebaseFirestore.runTransaction`, sem expect/actual — a API GitLive é commonMain). Novo
        `suspend fun <R> runTransaction(block: suspend TransactionScope.(TransactionScope) -> R): Result<R>`
        + classe `TransactionScope` (espelha `BatchScope`): leituras `get<T>(coll,id,deserializer): T?` /
        `exists(coll,id): Boolean` (devem vir ANTES das escritas, regra do Firestore) e escritas
        `set<T>`/`set(map)`/`update(map, aceita dotted-paths)`/`delete`. Exceção lançada no bloco propaga como
        `Result.failure` (ex.: gate de limite). **Objetivo:** permitir ao app fazer `reserveNextOrderNumber`
        100% atômico (read da conta + gate de limite + incremento de `osSequence`/`usage.osCount` na MESMA
        transação) — hoje é read-modify-write não-atômico. **Contrato atual do `FirestoreService` intacto**
        (aditivo: `batch`, CRUD, queries inalterados).
      - `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:testDebugUnitTest --tests
        core.money.*` **27/27 verdes**; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL →
        `br.com.codecacto:kmplib:2.19.0` (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes de host
        macOS — **L2-M1 é commonMain puro** e **L2-M2 usa só API commonMain do GitLive**, devem compilar em
        iOS sem mudança). **Migração MinhaOS** (consumo via `includeBuild`, bump automático): (1) `Money.kt`
        do app passa a delegar para `br.com.codecacto.kmplib.core.money.Money` (ou ser removido, ajustando
        imports nos call-sites de `features/os`, `features/serviceitem`); (2) `FirestoreAccountRepository
        .reserveNextOrderNumber` reescrito com `firestore.runTransaction { tx -> ... }` (read da conta +
        gate `MonetizationConfig.freeOsPerMonth` + update de `osSequence`/`usage` atômico). Ver handoff.
- [x] **2.18.0 — Paridade do PDF do recibo: negrito inline na frase do corpo + baseline iOS↔Android
      unificado** (tarefa paralela da Onda 1 do ReciboFacil; paridade com a weblib `ReciboPdfDocument.tsx`).
      Novo arquivo compartilhado `pdf/ReciboPdfLayout.kt` (commonMain) centraliza duas regras antes divergentes:
      - **Composição da frase (§5) em trechos regular/bold** — `reciboBodySegments(data): List<ReciboTextSegment>`
        é a fonte única de verdade (espelha a weblib: `{pagador}`/`{valor}`/`{valor por extenso}`/`{descrição}`
        bold; parênteses regular; "Recebi"/"Recebemos" por PF/PJ). `reciboBodyWords(segments): List<ReciboWord>`
        achata em palavras preservando bold e **pontuação colada** (`(cento`, `reais)`, `violão.` sem espaço
        espúrio) para wrap por palavra. Ambos os renderers (Android `Canvas`, iOS `NSString`) desenham palavra a
        palavra com a fonte regular/bold do trecho — antes o Android desenhava a frase inteira em regular.
      - **Conversão baseline/coordenadas unificada** — `mmToPt`/`MM_TO_PT` (mm→pt) e `textTopFromBaseline(
        baselineY, ascent)`. A spec dá todas as posições como **baseline**; o Android `drawText` já usa baseline,
        mas o iOS `drawAtPoint` ancora o **topo**. Antes o iOS compensava com offsets *ad hoc* divergentes
        (ex.: "RECIBO" em y=24mm no iOS vs baseline 30mm no Android). Agora **ambos passam as MESMAS baselines da
        spec** e o iOS converte internamente via `ascender`/`capHeight` da `UIFont` — eliminando a divergência.
      API pública nova (aditiva, **não quebra consumidores**): `ReciboTextSegment(text, bold)`,
      `ReciboWord(text, bold, spaceBefore)`, `reciboBodySegments`, `reciboBodyWords`, `mmToPt`, `MM_TO_PT`,
      `textTopFromBaseline`. Testes `ReciboPdfLayoutTest` (8 casos commonTest, verdes — composição/bold/
      reconstrução/conversões). `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:testDebugUnitTest
      --tests pdf.*` verde (ReciboPdfLayoutTest 8 + ReciboPdfDataTest 4 + OsPdfTest); `:kmplib:publishToMavenLocal`
      BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.18.0` (`kmplib` metadata + `kmplib-android`; klibs iOS
      pendentes de host macOS — o iOS `ReciboPdf.ios.kt` foi atualizado para o helper compartilhado e valida em
      macOS). **Impacto ReciboFacil:** bumpar a dependência kmplib 2.15.0/2.17.0 → **2.18.0** quando for consumir
      o PDF do recibo (Onda 2); a API `generateReciboPdf(data, watermark)` é a mesma.
- [x] **2.17.0 — GAP-SAL-08 (notificação local DIÁRIA RECORRENTE)** para Salmos Onda 3 (lembrete diário
      #2/#10; serve também Doses de Alegria e Call Recorder — ≥2 apps). Adicionado ao `NotificationScheduler`
      (`platform`, expect/actual) o método `scheduleDailyNotification(id, title, body, hour, minute, data,
      channelId?, isCritical)` que dispara todo dia no horário local `hour:minute`. `scheduleNotification`
      (disparo único por `Instant`) mantido intacto; `cancelNotification(id)` cobre único e diário.
      **Android:** `AlarmManager.setExactAndAllowWhileIdle` + reagendamento do próximo dia no
      `NotificationReceiver` após cada disparo (helper `AndroidNotificationScheduler.nextDailyTriggerMillis`).
      **iOS:** `UNCalendarNotificationTrigger(DateComponents(hour,minute), repeats=true)` (compilável; valida
      em macOS). **Limitação:** sem `BOOT_COMPLETED` na lib → reagendar na abertura do app após reboot.
      `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL →
      `br.com.codecacto:kmplib:2.17.0` (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes de host macOS).
- [x] **2.16.0 — GAP-SAL-03 (`ShareCard` + captura para imagem)** para Salmos Onda 3 (tela #9, motor de
      viralização). Novo módulo `ui/share/`: composable `ShareCard` (preview do card devocional, estética
      serena por flavor via `ShareCardStyle.fromColorScheme`) + captura **commonMain pura**
      `renderShareCardToPng(spec, style, textMeasurer): ByteArray` (desenha o card off-screen via
      `CanvasDrawScope`+`TextMeasurer` e codifica com `encodeBitmapToPng` — sem expect/actual, funciona em
      Android e iOS). Modelo `ShareCardSpec` + `ShareCardFormat` (9:16/1:1) + `ShareCardBackground`. Atalhos
      `shareCardImage`/`shareCardText` reusando o `ShareHandler` existente. Testes `ShareCardTest` (7 casos
      JVM, verdes). `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; `:kmplib:publishToMavenLocal` BUILD
      SUCCESSFUL → `br.com.codecacto:kmplib:2.16.0` (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes
      de host macOS). **GAP-SAL-06 (`AppTimePicker`) reconfirmado como JÁ entregue na 2.12.0** — nenhuma ação.
      **Reportado ao dev-mobile:** o `NotificationScheduler` (`platform`, já na lib) agenda 1 disparo por
      `Instant`, mas **NÃO tem recorrência diária nativa** — o re-agendamento diário do lembrete (#2/#10) é
      wiring do app (Android-only). Ver "Lacunas conhecidas".
- [x] **2.15.0 — GAP-RF-M-01 (`valorPorExtenso`) + GAP-RF-M-02 (`SignaturePad`) + GAP-RF-M-03 (PDF do
      recibo via `generateReciboPdf`)** — os 3 bloqueadores da Onda 2 do ReciboFacil.
      - `core/format/ValorPorExtenso.kt`: `valorPorExtenso(centavos: Long): String` (commonMain puro),
        12 regras do contrato congelado, rejeita negativo. `ValorPorExtensoTest` com ~80 casos §2/§3 +
        negativos, **100% verde** (contrato de paridade com a weblib GAP-RF-W-02).
      - novo módulo `signature/SignaturePad.kt`: `SignaturePadState` (`rememberSignaturePadState()`,
        `isEmpty`/`clear()`/`undo()`/`toPngBytes(): ByteArray?` PNG transparente) + `SignaturePad(...)`
        composable de captura por canvas. Reusa `encodeBitmapToPng` (`platform`). `SignaturePadStateTest`
        (7 casos verdes).
      - `pdf/ReciboPdfData.kt` + `pdf/ReciboPdf.{android,ios}.kt`: `expect/actual generateReciboPdf(data,
        watermark)` seguindo `recibo-layout-spec.md` à risca (A4, mm→pt, cores hex, blocos, assinaturas
        ancoradas, marca d'água -45°/12%). Android valida; iOS (`UIGraphicsPDFRenderer`) escrito p/ host
        macOS. `ReciboPdfDataTest` (4 casos verdes). **Distinto** do `OsPdfData` genérico da 2.14.0.
      - Novo gap registrado: **GAP-RF-M-05 (`RemoteConfigService`)** para o limite Free parametrizável
        (DP-07) — contorno: SDK Firebase Remote Config direto.
      - `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; novos testes verdes; `:kmplib:publishToMavenLocal`
        BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.15.0` (`kmplib` metadata + `kmplib-android`; klibs iOS
        pendentes de host macOS). **Pendências:** fonte Inter não embutida (injetável via
        `ReciboPdfData.inter*Bytes`); negrito inline por trecho na frase do corpo (refinamento visual);
        validação iOS de `SignaturePad`/`generateReciboPdf` em build nativo macOS pelo fundador.
- [x] **2.14.0 — GAP-MOS-M-02 (Helper de PDF da OS) — fecha também GAP-ME-04 e GAP-RF-M-03**
      para MinhaOS Onda 1 (bloqueador A9/A10), Meu Estacionamento (recibo/fechamento) e ReciboFacil Onda 2.
      Novo módulo `pdf/`. commonMain: modelo serializável genérico `OsPdfData` (+ `OsPdfCompany` com
      `logoBytes`, `OsPdfClient`, `OsPdfItem`), `interface OsPdfGenerator`, `expect createOsPdfGenerator()`,
      funções públicas `generateOsPdfBytes` / `generateAndShareOsPdf` (integra `ShareHandler.shareFile`) /
      `defaultOsPdfFileName`, e `OsPdfNotSupportedException`. Helper interno `OsPdfFormat` (parse de
      string-decimal → BRL, reusa `formatCurrencyBRL`). Android: `AndroidOsPdfGenerator` via
      `android.graphics.pdf.PdfDocument` (A4 72dpi, sem novas dependências, sem `Context`) — cabeçalho
      logo+nome+contato, título/nº/status, cliente, descrição, tabela de itens, desconto condicional,
      total destacado em caixa, observações, rodapé e marca d'água rotacionada condicional. iOS:
      **placeholder** (`OsPdfNotSupportedException`; TODO `UIGraphicsPDFRenderer` em host macOS). Testes
      `OsPdfTest` (11 casos commonTest, verdes). `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL;
      `:kmplib:testDebugUnitTest` (OsPdfTest) verde; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL →
      `br.com.codecacto:kmplib:2.14.0` (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes de host
      macOS — herdam o item de prioridade alta).
- [x] **2.13.0 — GAP-SAL-02 (`ThemeChipGrid` + `ChipItem`)** para Salmos Onda 2 (tela #6 Busca por Tema).
      `ui/components/ThemeChipGrid.kt` (commonMain puro): grade `FlowRow` multi-linha de chips clicáveis,
      responsiva (3 col. compacto / 5 col. largo via `BoxWithConstraints`, `wideThreshold=600.dp`). Tipo
      público `ChipItem(id, label, leadingIcon?)`, genérico (não acoplado a domínio). Dois modos: ação
      (`AssistChip`, toque→`onChipClick(id)` para navegar — caso da #6) e selecionável (`FilterChip` com
      `selectedIds`, para reuso multi-select futuro). Cores do tema (sem hardcode), `contentDescription` por
      chip, 2 previews. **Não substitui** `FilterChipRow` (LazyRow single-choice de filtro). Sem novas
      dependências. Testes `ThemeChipGridTest` (4 casos JVM, verdes). `:kmplib:compileDebugKotlinAndroid`
      BUILD SUCCESSFUL; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.13.0`
      (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes de host macOS).
- [x] **2.12.0 — GAP-SAL-06/GAP-DA-01 (`AppTimePicker`) + GAP-DA-02 (`AppSwitch`)** para Salmos e
      Doses de Alegria (2 apps pedindo cada componente).
      - `ui/components/AppTimePicker.kt`: `AppTimePicker(hour, minute, onTimeSelected, modifier, title,
        confirmLabel, dismissLabel, onDismiss)` — par do `AppDatePicker`. `TimePicker` Material 3
        (`rememberTimePickerState`, 24h, `coerceIn` no init) num `AlertDialog` estilizado por
        `MaterialTheme.colorScheme`. Dialog controlado pelo chamador. 1 preview.
      - `ui/components/AppSwitch.kt`: `AppSwitch(checked, onCheckedChange, modifier, enabled)` — par do
        `AppCheckbox`. Wrapper fino sobre `Switch` Material 3 com cores do tema (sem hardcode), 2 previews.
      - Sem novas dependências (só Material 3, já no classpath). `:kmplib:compileDebugKotlinAndroid`
        BUILD SUCCESSFUL; `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.12.0`
        (`kmplib` metadata + `kmplib-android`; klibs iOS pendentes de host macOS — ambos componentes são
        commonMain puro, devem compilar em iOS sem mudança).
- [x] **2.11.0 — `IAuthRepository` (testabilidade de ViewModels sem Firebase)** — gap transversal a todos
      os apps (bloqueava `LgpdViewModelTest`/`SplashViewModelTest`/`OperadoresViewModelTest` no Meu
      Estacionamento, que tinham contornos por `AuthRepository` ser classe `final` concreta). Extraída a
      interface `IAuthRepository` em `firebase/auth/IAuthRepository.kt` (commonMain) com todos os membros
      públicos (`currentUser`/`isLoggedIn` Flows, `currentUserSync`/`isLoggedInSync`, `signInWithEmail/
      Google/Apple`, `signUpWithEmail`, `sendPasswordResetEmail`, `updateProfile`, `changePassword`,
      `deleteAccount`, `signOut`, `sendEmailVerification`, `getIdToken`). `AuthRepository : IAuthRepository`
      (impl Firebase inalterada; defaults movidos p/ a interface, `override` sem default). Sem novas
      dependências; sem quebra de API (a classe concreta continua válida). Consumo recomendado: ViewModels
      recebem `IAuthRepository`; Koin binda `single { AuthRepository() } bind IAuthRepository::class`.
      `:kmplib:publishToMavenLocal` BUILD SUCCESSFUL → `br.com.codecacto:kmplib:2.11.0`. **Migração feita
      no Meu Estacionamento:** 13 ViewModels + `App.kt` + `AcessoNegadoRoute` migrados p/ a interface;
      `assembleDebug` + `testDebugUnitTest` verdes. **Plano p/ demais apps:** trocar tipo de recepção de
      `AuthRepository`→`IAuthRepository` nos ViewModels e ajustar o bind do Koin (1 linha).
- [x] **2.10.0 — GAP-SAL-01 (`ReaderView`)** para Salmos Onda 1 (bloqueador da tela-coração de leitura, #4).
      Novo módulo `ui/reader/` (commonMain puro): `ReaderView(blocks, title?, subtitle?, footer?, fontSize,
      showNumbers, bodyFontFamily?, titleFontFamily?, maxContentWidth, contentPadding, listState)` + tipos
      públicos `ReaderBlock`, enum `ReaderFontSize` e helper `toReaderBlocks()`. Leitor de texto longo genérico
      (não acoplado a domínio) com fonte ajustável aplicada só ao corpo, seleção de trecho (`SelectionContainer`),
      numeração leading discreta togglável, medida de linha limitada no modo largo e família serifada injetável;
      tema claro/escuro via `MaterialTheme.colorScheme`. Sem novas dependências. Testes `ReaderViewTest` (8 casos,
      verdes). `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; publicado em mavenLocal como
      `br.com.codecacto:kmplib:2.10.0` (`kmplib` metadata + `kmplib-android`; iOS herda host macOS).
- [x] **2.8.0 — GAP-CR-01 (`AudioPlayer` + `AudioPlayerBar`) + GAP-CR-02 (`PermissionManager`)**
      para Call Recorder (bloqueadores do MVP — telas de reprodução e permissões).
      Novos módulos `media/` e `platform/permission/` (expect/actual). Android compila
      (`:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL) sem novas dependências (MediaPlayer +
      ActivityCompat já disponíveis). Testes `AudioPlayerBarTest` (4 casos de `formatPlayerTime`,
      verdes). Holders `AudioPlayerHolder` e `PermissionHostHolder` adicionados às exclusões do Kover.
      Publicado em mavenLocal como `br.com.codecacto:kmplib:2.8.0` (`kmplib` metadata + `kmplib-android`;
      klibs iOS pendentes de host macOS — herdam o item de prioridade alta). **Pendência iOS:** validar
      `AVAudioPlayer`/`AVAudioSession`/`AVCaptureDevice`/`UNUserNotificationCenter` em build nativo macOS.
- [x] **2.7.0 — GAP-03 (`FilterChipRow`)** para Meu Estacionamento Onda 2 (filtro de mensalistas por
      status: Todos / Ativo / A Vencer / Vencido / Inativo). Componente commonMain puro (sem
      expect/actual) em `ui/components/FilterChipRow.kt`:
      `FilterChipRow(options, selectedIndex, onOptionSelected, modifier)` — `LazyRow` scrollável de
      `FilterChip` (Material 3), seleção simples (`selected = index == selectedIndex`), `8.dp` de
      espaçamento, cores do tema (sem hardcode), `contentDescription` por chip e 2 previews. Sem
      novas dependências. `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL; publicado em
      mavenLocal como `br.com.codecacto:kmplib:2.7.0` (`kmplib` metadata + `kmplib-android`; klibs
      iOS pendentes de host macOS — herdam o item de prioridade alta).
- [x] **2.6.0 — GAP-ME-01 (`CameraView` + `PlateOcrAnalyzer`)** para Meu Estacionamento Onda 1.
      Novo módulo `camera/` (expect/actual): `PlateOcrAnalyzer.analyzePlate(imageBytes): String?`,
      `@Composable CameraView(onPlateCaptured, modifier)` e helper commonMain `extractPlate(ocrText)`.
      OCR on-device: ML Kit (`com.google.mlkit:text-recognition:16.0.1`) + CameraX
      (`androidx.camera:camera-{camera2,lifecycle,view}:1.4.2`) no Android; **iOS placeholder**
      (PlateOcrAnalyzer retorna `null`; CameraView mostra Box estático — nunca lança, não chama
      `onPlateCaptured`). Reusa `normalizePlate`/`isValidPlate` do módulo `mask`. Testes:
      `PlateTextExtractorTest` (7 casos, verde). `:kmplib:compileDebugKotlinAndroid` BUILD SUCCESSFUL;
      publicado em mavenLocal como `br.com.codecacto:kmplib:2.6.0` (`kmplib` metadata + `kmplib-android`;
      iOS klibs pendentes de host macOS). **Pendência iOS:** Apple Vision (`VNRecognizeTextRequest`) +
      `AVCaptureSession` em macOS.
- [x] **2.5.0 — GAP-ME-03 (`AppCheckbox`) + GAP-01 (`SegmentedControl`) + GAP-ME-02 (`PlateMask`)**
      para Meu Estacionamento Ondas 0/1.
      - `ui/components/AppCheckbox.kt`: `AppCheckbox(checked, onCheckedChange, label, modifier, enabled)`
        — linha clicável acessível (`Role.Checkbox`), cores de `MaterialTheme.colorScheme`, 2 previews.
      - `ui/components/SegmentedControl.kt`: `SegmentedControl(options, selectedIndex, onOptionSelected,
        modifier)` sobre `SingleChoiceSegmentedButtonRow` (Material 3), `contentDescription` por segmento,
        2 previews.
      - `mask/PlateMask.kt`: `PlateVisualTransformation`, `normalizePlate(raw): String`,
        `isValidPlate(plate): Boolean` (Mercosul `AAA0A00` + antiga `AAA0000`). Testes: `PlateMaskTest`
        (17 casos cobrindo normalização e validação).
      - Build: adicionada dependência do próprio Compose MP `compose.components.uiToolingPreview` para
        habilitar `@Preview` em commonMain (sem deps de terceiros). Android compila; `testDebugUnitTest`
        verde. Publicado em mavenLocal como `br.com.codecacto:kmplib:2.5.0`.
- [x] **2.4.0 — GAP-02 (MapView/MapMarker) + GAP-04 (LocationProvider)** para Exiba Onda 1.
      Novos módulos `map/` e `location/`. Deps Android adicionadas: `maps-compose:6.7.2`,
      `play-services-maps:19.2.0`, `play-services-location:21.3.0`. Android compila (BUILD SUCCESSFUL);
      iOS do `MapView` é placeholder (TODO Google Maps iOS SDK em macOS); iOS do `LocationProvider`
      implementado via `CLLocationManager` (compila em metadata; build final exige macOS).
      **Config do app consumidor (Android):** declarar `com.google.android.geo.API_KEY` no
      `AndroidManifest.xml` (meta-data) e a permissão `ACCESS_FINE_LOCATION`. iOS: pod `GoogleMaps`
      + `GMSServices.provideAPIKey` + `NSLocationWhenInUseUsageDescription`.
      Side-fix de teste: `FakeCrashlyticsService.userId` → `capturedUserId` (clash de assinatura JVM
      que impedia `:kmplib:testDebugUnitTest` de compilar).
- [x] **2.3.1 — fix de publicação iOS (naming dos artefatos por-target)**: módulo Gradle renomeado
      de `:library` para `:kmplib` (mapeado à pasta `library/` via `project(":kmplib").projectDir`).
      O Kotlin Multiplatform deriva o artifactId dos targets Native do nome do projeto Gradle; com
      `:library` os artefatos iOS saíam como `library-iosarm64` etc., quebrando a resolução iOS de
      qualquer consumidor (que espera `kmplib-iosarm64`). Agora o metadata referencia `kmplib-ios*`,
      restaurando o comportamento da 1.0.0. **Pendência:** publicar os klibs iOS de um host macOS
      (ver prioridade alta).
- [x] (histórico em KMPLIB_REUSE_ANALYSIS.md: formatters, file picker, MVI base, ApiResult+Connectivity, push, feedback)
- [x] **2.3.0 — paginação + recurso assíncrono de UI + componentes de UE**:
      `PaginatedResponse<T>` (core/network), `PaginatedState<T>` + `UiResource<T>` + `asyncLoad`
      (ui/mvi), e componentes `SkeletonBox`, `AppDatePicker`, `AppBottomSheet`, `AppMultiSelect`
      (ui/components). Cobertura nova: testes de máscara (CPF/CNPJ/telefone), `PaginatedResponse`,
      `UiResource`.

- [x] **2.98.0 — login social no own-auth (Onda 0 do Crédito na Mão, Gap (a))**
      `POST {authBasePath}/social` + `GET {authBasePath}/social/nonce` no `OwnAuthApi`;
      `EmailPasswordAuthRepository.signInWithGoogle/Apple` deixaram de lançar `unsupported(...)`;
      novo `OwnAuthSocialService` (`socialNonce` + `signInWithSocial`), `SocialProvider`,
      `SocialNonce`; `OwnAuthSession.providerId` (a origem do login sobrevive ao refresh e ao
      restore). Providers movidos de `firebase.auth` para **`auth.social`** com `typealias
      @Deprecated`. `GoogleSignInBridge` (iOS) tira o Google do stub. Nonce SEMPRE do servidor.
      28 testes novos; suíte 1592/0.
- [x] **2.102.0 — módulo `pix`: parser de BR Code (EMV MPM) + identidade de plaquinha**
      Gap confirmado por grep: nenhuma lib do monorepo (kmplib/backlib) interpretava payload de Pix.
      `commonMain` puro (zero `expect/actual`, zero dependência): `parseEmvTlv` (estrito no
      enquadramento, tolerante com ID desconhecido), `PixCrc` (CRC-16/CCITT-FALSE sobre UTF-8,
      incluindo `6304`), `BrCode`/`PixAccount`/`inferPixKeyType`, `parseBrCode` (ponto de entrada que
      nunca lança, com **CRC inválido separado de não-EMV**) e `PixIdentity`/`comparePix` (os dois
      regimes: estático = payload inteiro; dinâmico = host + prefixo + recebedor, o antídoto do erro
      clássico de comparar payload cru). 70 testes novos; suíte 1735/0. Motivador: Confere QR.

- [ ] **GAP-KL-M-PIX-DYNAMIC-JWS — conferir a cobrança dinâmica na fonte (só quando um produto pedir).**
      O módulo `pix` (2.102.0) valida o **payload** do BR Code e ancora a identidade da plaquinha
      dinâmica em host + prefixo + recebedor, o que é o máximo que se decide **offline**. O passo
      seguinte, quando algum produto precisar, é **resolver a URL da tag `25`** (`GET`) e verificar a
      **assinatura JWS do PSP** sobre os dados da cobrança — é o único jeito de provar que a cobrança
      apontada é do recebedor esperado, e não só que o host bate. Fora de escopo agora porque: (a) o
      motivador (Confere QR) é **offline/AdsOnly** e não deve depender de rede na ronda; (b) o módulo é
      `commonMain` puro e trazer HTTP+verificação de assinatura muda a natureza dele (entraria como
      peça separada, reusando `createHttpClient`); (c) verificar JWS exige a cadeia de chaves públicas
      dos PSPs, que ninguém do portfólio consome hoje.
- [ ] **GAP-KL-M-PIX-LENGTH-BYTES — tamanho TLV contado em caracteres, não em bytes (limitação declarada).**
      `parseEmvTlv` conta o campo de 2 dígitos em **caracteres**, que é como o padrão define e como todo
      emissor escreve. Um emissor fora do padrão que contasse **bytes** num payload com nome acentuado
      (UTF-8) produziria enquadramento que não fecha — hoje isso aparece como
      `EmvTlvError.LengthOverflow` (falha alta, nunca campo silenciosamente errado). Só vale tratar se
      aparecer QR real assim; a alternativa (tentar reinterpretar em bytes no fallback) abriria caminho
      para aceitar payload corrompido.

- [ ] **GAP-KL-M-QR-DEVICE-READ — validar leitura do QR gerado em APARELHO real (passo do fundador).**
      A 2.103.0 prova a estrutura (matriz idêntica a implementação independente) e a decodificação por
      **software** (27/27 no `jsQR`). O que nenhum teste daqui alcança é a leitura por **câmera**: brilho
      de tela, contraste, distância e densidade de módulos. Checar em device: (a) QR de versão alta
      (≥ 20) lido de tela a ~40 cm — é onde o módulo fica com menos de um pixel de câmera; (b) tema
      escuro (o default usa `onSurface` sobre `surface`; se o app inverter, muitos leitores recusam);
      (c) PNG do `renderQrCodeToPng` aberto no WhatsApp e lido de outro aparelho.
- [ ] **GAP-KL-M-QR-LOGO — QR com logo sobreposto (só quando um produto pedir).**
      O par web (`ui/QRCode` da weblib) suporta logo no centro; o mobile não. Não é desenhar por cima:
      exige nível `H`, limitar a área coberta (~a 25% que a EC recupera) e, idealmente, apagar os
      módulos sob o logo em vez de tapá-los. Fora de escopo agora porque o Confere QR não usa logo, e
      um logo grande demais gera QR que lê no aparelho de quem testou e falha no do usuário.
- [ ] **GAP-KL-M-QR-MIXEDMODE — modo misto no QR (economia marginal, deliberadamente fora).**
      Alternar Numeric/Alphanumeric/Byte dentro do mesmo símbolo economiza alguns bytes em payload
      heterogêneo. Multiplica os caminhos de codificação e torna `qrCodeFits` imprevisível para quem
      chama (a conta deixa de ser "um segmento"). Só vale se algum produto ficar preso na borda de
      capacidade.
- [ ] **GAP-KL-M-FLAKY-NOTIFACTION — `NotificationActionTest > acao que chega antes do handler nao se
      perde` é INTERMITENTE.** Falhou 1× numa execução da suíte completa em ago/2026 e passou em 3
      execuções isoladas seguidas; a suíte fechou 1799/0 na reexecução. É teste **pré-existente** da
      2.100.0 (fila de eventos + timeout de handler com corrotinas), não regressão do módulo `qr`.
      Suspeita: dependência de tempo real no `dispatch`/`HANDLER_TIMEOUT_MILLIS`. Consertar com tempo
      **injetado** em vez de aumentar timeout — teste flaky na fundação é pior que teste ausente,
      porque ensina o time a ignorar vermelho.

- [ ] **GAP-KL-M-SOCIAL-IOS-VALIDATE — validar o `GoogleSignInBridge` em host macOS.**
      O `actual` iOS do `GoogleAuthProvider` e o bridge foram escritos conforme o SDK oficial
      GoogleSignIn-iOS (SPM) mas **não compilam em Linux**. Pendente: compilar os alvos iOS no Mac
      do fundador, plugar o `setSignInStarter` num app real e validar o fluxo ponta a ponta
      (requer os 3 client IDs do Google Cloud, que também são pré-requisito do fundador).
- [ ] **GAP-KL-M-SOCIAL-DUPLIC — dois `GoogleSignInResult`/`AppleSignInResult` na lib.**
      Existe o par de `auth.social` (campos nulos, resultado do provider nativo) e o par de
      `ui.screens.login.LoginContract` (campos não-nulos, contrato da tela). Unificar hoje mudaria a
      nulidade de um campo público de tela — source-breaking em quem consome `LoginScreen`. Candidato
      a resolver numa major, quando houver plano de migração; até lá, os KDoc apontam um para o outro.
- [ ] **GAP-KL-M-SOCIAL-APPLE-ANDROID — Sign in with Apple no Android: NÃO fazer (decisão registrada).**
      Sem SDK oficial da Apple; só o fluxo web (Custom Tabs + Services ID + domínio verificado + deep
      link), que traz superfície de ataque própria para um caso que nenhum app do portfólio tem. Fica
      o erro explícito. Reabrir só se um produto exigir nominalmente.

- [ ] **GAP-KL-M-PREFS-OBSERVEFLOAT — `AppPreferences` não tem `observeFloat`.**
      A interface expõe `getFloat`/`setFloat` e os observadores de `String`/`Boolean`/`Int`/`Long`,
      mas **não** o de `Float` — então toda preferência decimal que precise chegar reativa a uma
      tela fica sem caminho direto. Encontrado no **Decibelímetro Simples** (offset de calibração em
      dB, passo de 0,5), que contornou guardando **décimos num `Int`** e dividindo na leitura
      (`core/prefs/AppSettings.kt` daquele app). O contorno é exato e barato; o problema é que ele
      precisa ser redescoberto por consumidor, e quem não notar a ausência tende a cair no
      `observeString` + `toFloat()`, que perde precisão na volta. Aditivo: acrescentar
      `observeFloat(key, default)` às três implementações (Android/iOS/fake) não quebra ninguém.

- **`kmplib-location`: posição de ALTA precisão e helper visível no código comum** (FX Investimentos,
  29/set/2026). (1) Pelo caminho de tela, o módulo pede só `ACCESS_COARSE_LOCATION` e lê em modo
  econômico — no Android a posição "aproximada" erra centenas de metros, inútil para gravar a
  coordenada de um ENDEREÇO. Falta uma opção de precisão (FINE + COARSE e leitura de alta
  precisão). (2) `rememberLocationProvider()` existe em Android e iOS mas não é visível no
  `commonMain`, e o `createLocationProvider()` comum no Android exige `initKmpLibCore` +
  `FragmentActivity` — num app com `ComponentActivity` o pedido de permissão fica mudo. O FX
  contornou com uma ponte própria (`mobile/.../core/location/`), que sai quando a lib resolver.

- **`kmplib-map`: opção de mapa NÃO interativo (`interactive`/`gesturesEnabled`)** (FX Investimentos,
  29/set/2026). Mapa de pré-visualização dentro de tela que rola (ficha do imóvel) não pode
  sequestrar o arrasto; hoje `NativeMap`/`MapView` não deixam desligar os gestos, e o FX pôs uma
  camada transparente por cima (toque abre a tela cheia, arrasto vertical segue para a lista).
  Android: `MapUiSettings` com gestos desligados (+ `liteMode`); iOS: `isScrollEnabled`/
  `isZoomEnabled`. Junto, um componente de TELA CHEIA com zoom +/- (o FX escreveu o seu).

- **`FullScreenGallery`: foto horizontal cortada no iPhone** (FX Investimentos, 29/set/2026). Com
  `ContentScale.Fit` + `fillMaxSize()` a foto em paisagem saía cortada no iOS (retrato ok); causa
  exata não isolada fora do aparelho. O FX contornou com um visualizador local que dimensiona a
  caixa de cada foto na PROPORÇÃO da imagem (largura÷altura do Coil) antes de desenhar
  (`product_details/ProductPhotoGallery.kt`) e respeita a área segura no X/contador. Promover.
- **`AppCheckbox` alinha a caixa pela 1ª linha do rótulo**, não pelo centro — em cabeçalho com
  altura maior o texto fica fora do centro vertical (FX, "Destacar na página inicial").

- **`ZoomableBox`/`FullScreenGallery`: zoom preso entre páginas e sempre no centro** (FX
  Investimentos, 29/set/2026 — continuação do item acima; o fundador seguiu vendo a foto "cortada e
  explodida"). (1) A escala mora num `remember` DENTRO do `ZoomableBox`, sem estado elevável: a
  galeria só zera a flag `ampliada` ao trocar de página, e a página vizinha (ainda composta pelo
  `beyondViewportPageCount`) volta ampliada e com o pager destravado — pan preso. (2) O zoom é em
  torno do centro da tela, não dos dedos (teto 5×, duplo toque 2,5×). (3) O pan é limitado pela
  caixa, não pela foto. (4) Sem `memoryCacheKey` própria, a tela cheia pode herdar o bitmap pequeno
  do carrossel. O FX escreveu zoom local com estado por página elevado, zoom pelo centróide, pan
  limitado à foto e pedido Coil próprio (`product_details/ProductPhotoGallery.kt`). Promover:
  `rememberZoomState()` + `ZoomableBox(state)` e a galeria usando-o.
- **`rememberImagePickerLauncher` (iOS): folha "Tirar foto / Escolher da galeria" ENCERRA o app no
  iPad** (FX Investimentos, 29/set/2026, por leitura de código). `UIAlertController` em
  `UIAlertControllerStyleActionSheet` é apresentado sem `popoverPresentationController.sourceView/
  sourceRect` — no iPad o UIKit lança `NSGenericException`. Mesma correção do `ShareHandler.ios.kt`
  (ancorar no centro da view raiz). O FX usa `GALLERY_ONLY` no iPad até a lib corrigir
  (`features/profile/presentation/profile/OrigemDaFotoDePerfil*.kt`).

## `AppColorPalette` sem `onPrimary` — texto branco fixo sobre primária clara (29/set/2026, Rede de Ofertas)

O esquema claro fixa `onPrimary = Color.White` (`AppColorScheme.kt`). Primária clara (amarelo `#E0A100`
do Obra em Conta) fica com botão/topo abaixo de AA. O app contorna na camada de tema
(`core/theme/BrandTheme.kt`: `colorScheme.copy(onPrimary = ColorContrast.pickOnColor(primary))`), mas
`AppColors`/componentes que leem da lib continuam brancos. Proposta: derivar `onPrimary` por
`ColorContrast.pickOnColor` (ou campo opcional `onPrimary` na paleta). 2º item: flavors/branding no KMP
(AppFlavor + paleta + ícone iOS por configuração) já tem 2 consumidores (Meu Advogado, Rede de Ofertas).

## Busca que perde letra no iOS — ENTREGUE 2.258.0 (06/out/2026, MinhaOS R8)

`AppSearchField` + `rememberSyncedTextFieldState` + `AppTextField(keepTextLocally)`: o texto da busca mora na UI e o
ViewModel só recebe (ver CHANGELOG 2.258.0). **Migração pendente nos apps** (não é campanha — cada onda de preparação
corrige o seu): varredura de 06/out achou 50 campos de busca controlados pelo ViewModel em 27 apps (ExtinRota 6;
Meu Fisio, PalpiteCerto, Exiba, LocaSys 3; Salmos, LocAki, Emprestei, FX Investimentos, LocaFesta, Meu Barbeiro,
MinhaArena, MinhaEstadia, PontoFirme, Suzy 2; Colinha do Voto, MeuEstacionamento, MinhaAgenda, MinhaDespensa,
PapelStudio, FolhaDeAxe, LiveCount, MeuFrete, MinhaObra, QueiMap, RedeDeOfertas, TattooStudio 1). Candidato a
auditor no `Nexus/fabrica` (padrão `value = <x>.<query>` + `onValueChange = { onAction(…) }`).

## GAP-KM-SOCIAL-LOGOS — logos oficiais do Google/Apple e botão social público (28/out/2026, App do Personal, redesenho da entrada)

`ic_google` existe só dentro de `kmplib-ui` (`Res` interno, usado no `AppButton.kt`); o glifo da Apple não existe. Projeto com
protótipo que desenha a própria tela de login (App do Personal) precisa dos dois **oficiais** (Google "G" 4 cores; Apple preto/branco)
e não consegue reaproveitar. Proposta: expor `SocialLogos.google()`/`apple(onDark)` (`Painter`/`ImageVector`) e, se fizer sentido,
um `SocialSignInButton(provider, loading, onClick, theme = LIGHT|DARK)` seguindo as diretrizes de marca dos dois provedores.
Enquanto isso o projeto embute os vetores oficiais no próprio `composeResources` (dívida declarada em
`AppDoPersonal/docs/design/redesenho-entrada-2026-10-28.md` §Gaps).

## GAP-KM-402-ENVELOPE — 402 que NÃO é cota chega sem `serverCode`/`details` (10/out/2026, Vitalis M1.8)

`DomainApiClient.classify` lê o corpo do 402 só para o `QuotaExceeded`; quando ele não casa, devolve
`DomainResult.Error(402, quotaReached)` **sem** `serverCode`, `serverMessage` nem `details` — o envelope da
backlib é descartado. O Vitalis devolve 402 `SUBSCRIPTION_REQUIRED` `{details.state}` (somente leitura por
assinatura vencida) e o app hoje decide pelo STATUS (`core/network/VitalisApi.kt`, único 402 daquele backend)
e põe frase própria no lugar do "limite atingido". Proposta (aditiva): no ramo "não é cota", preencher
`serverCode`/`serverMessage`/`details`/`detailsJson` com o mesmo `envelopeDeErro` dos outros status.

## Laudo Kit — `kmplib-inspection` (Minha Vistoria / Meus Aluguéis, 22/out/2026)
- [x] **LK-M01…M16 (UI)** — ENTREGUE na 2.319.0: tema temável (marca/neutros do host, semáforo fixo, fontes injetadas),
  ícones Material Symbols oficiais, átomos, cômodos, itens, folha do item, faixa de mídia, câmera de vistoria com
  gravação-antes-de-devolver (hash/GPS/modelo), saída lado a lado, revisão, laudo + prova, fila de envio, editor de
  modelo (pergunta própria → FormSchema v1), voz → item, assinar no aparelho. Dirigida por estado de tela + eventos.
  Evoluções aditivas: `AppTabRow`, `ProgressRing(completeFill)`, `ReorderableList(header, footer)`,
  `GuidedCameraController`/`GuidedCameraViewport`.
- [x] **(P1) Domínio + cliente HTTP do motor** — ENTREGUE na 2.320.0: contrato v1 espelhado (enum tolerante),
  `InspectionApi` (prefixo por produto), `InspectionError` tipado, `InspectionSession` (patch otimista durável),
  `InspectionMediaQueue` (DirectUploadOutbox: SINGLE/MULTIPART → complete), mapeadores por tela.
- [x] **(P1) `SignaturePort`** (OTP + traço) — ENTREGUE na 2.322.0, com os ajustes do security-review (tentativas `null` preservadas, assinado só com a resposta desta parte, `Retry-After`, 404 local, só `https` no alvo, sem redirecionamento no storage).
- [ ] **(P2) Lacunas do contrato do motor** (pedir à backlib): (a) o modelo não diz se o item pergunta "Funciona?"
  (`TemplateItemDto` sem o sinal; o mapeador infere pela resposta); (b) não há rota para REORDENAR os cômodos DA
  VISTORIA (só do modelo) — o `RoomListEvent.Move` não tem para onde ir; (c) o traço da assinatura aceita 300 KB, mas o
  corpo da rota é limitado a 256 KB (`maxBodyBytes`) e o base64 cresce 4/3 — o cliente limita a 190 KB.
- [ ] **(P3) Ids das perguntas-padrão do kit** (`cor`/`marca`/`quantidade`) divergem da weblib (`color`/`brand`/
  `quantity`); o mapeador lê os dois e escreve o da weblib. Unificar quando o editor for tocado.
- [ ] **(P2) Zoom no `GuidedCameraController`** (o "1×" do topo da câmera do kit).
- [ ] **(P3) LK-M17** — `PhotoMarkupEditor` (v2) e integridade do app (v3).

- [x] *(12/nov/2026, 2.360.0)* **Notificações pelo Nexus — lado do app:** `PushRegistration` (cadastro central
  `/push/v1/aparelhos`), `NotificationSettingsSection` ("Notificações de publicidade"), `PushTapHost` (roteador de
  `cc_acao`). Contrato: `docs/tarefas/2026-11-12-notificacoes-push-pelo-nexus.md` do monorepo.
- [ ] **GAP-PUSH-01 (P2) — comunicado por id.** O apps-api não expõe `GET /public/announcements/{id}`; o roteador do
  toque (`findAnnouncementById`) relê a lista pública e procura o id, então comunicado fora da janela/inativo não
  abre. Se o Nexus passar a permitir campanha com comunicado não listado, criar a rota por id (apps-api) e trocar a
  busca aqui.

- [x] *(12/nov/2026, 2.361.0)* **Analytics do app — `kmplib-analytics`:** telas e eventos-chave no Umami da fábrica
  (lote `/api/batch` com recuo `/api/m`, fila em disco, UA de navegador móvel, sem PII, `TrackNavigationScreens`).
  Campanha: `docs/tarefas/2026-11-12-umami-em-todos-os-projetos.md` (lote F) do monorepo.
- [x] **GAP-ANALYTICS-01 (P3) — abertura de push no analytics** — FEITO na 2.362.0 (`PushOpenings`: `POST /public/push/aberturas` uma vez por campanha por aparelho + `push_aberto` no Umami) (Fase 4 do estudo `analytics-gratuito-2026-11-12`):
  `PushTapHost` registrar `push_open` com o id da campanha, quando a sessão do push fechar.
- [ ] **GAP-ANALYTICS-02 (P3) — retenção no Umami:** o Umami não tem; cron de `DELETE` por idade no banco (estudo 02 §2.3)
  — é de infra, não da lib; anotado aqui porque o volume vem dos apps.

## GAP-KM-WHATSAPP-ROTULO — botão de WhatsApp de cliente ESCRITO "WhatsApp" (17/nov/2026, Escuta M3)
- [ ] A regra da fábrica (16/nov/2026) pede o botão com o rótulo "WhatsApp" + ícone oficial, nunca só o ícone; a weblib
  ≥ 0.325.0 (`WhatsAppButton`) já sai escrita, a kmplib só tem `WhatsAppIconButton` (ícone). O Escuta montou
  `core/ui/BotaoDoWhatsApp.kt` com as peças da lib (`WhatsAppGlyph`, `whatsAppIconTint`, `whatsAppPhoneNumber`,
  `openWhatsApp`). Proposta: `WhatsAppButton(phone, contactName, message, modifier, label = rememberWhatsAppLabel())`
  em `ui.components`, mesma régua do número e mesmo id `whatsapp-btn-conversar`; o app troca o primitivo pela lib.

## GAP-KM-CENTRAL-ACCESS — app respeitar a liberação do admin global (18/nov/2026, Super 8) — ✅ 2.374.0
- [x] `MonetizationManager.enableCentralAccess` (premium = loja OU central; isento/contrato/cortesia/vitalício).
- [ ] Paywall (`PaywallViewModel`/`PaywallScreen`) ainda não diz "acesso liberado" para quem é isento sem loja —
  mostra os planos. Proposta: estado `grantedByCentral` no `PaywallState` com cartão "Seu acesso está liberado".

## GAP-KM-PORTAO-DESAFIO: o desafio do portão de pais já é resolvido por quem sabe ler (22/dez/2026)
- [ ] (P2) Criança de 6 a 8 anos lê "sete, dois, nove" e passa. A espera de 30 s após 3 erros (2.403.0) só freia a
  tentativa ao acaso. Estudar outro desafio conforme a faixa etária do app; o tipo de desafio não mudou nesta versão.

## GAP-KM-SEGURANCA-2403: itens baixos da 5ª conferência da 2.403.0 (22/dez/2026)
- [ ] `PurchaseGuard.preserveDuring`: limpeza que lança erro depois de já ter apagado um registro não lido perde a dúvida.
  Não basta marcar na falha: se o registro ainda existir, a marca apagaria uma dúvida mais forte. Reler antes de marcar.
- [ ] `DefaultSyncEngine.kt:161,345` e `RestCrudSyncEngine.kt:195`: `SyncState.Error` leva o texto do erro à tela
  (`SyncBanner.kt:77`). Frase fixa no estado e só o tipo no log.
- [ ] `ContactService.send`: aplicar a regra do modo infantil dentro do envio, para cobrir tela própria.
- [ ] MinhaVistoria: usar `PreviousPurchaseQuestionHost` ao subir para a 2.403.0 (a mensagem pode ficar fora da vista).
- [ ] Apps que decidem só por `isPremium` (super8, super8-nova, Acervo, ControleDeValidade, MinhaAgenda): `premiumStatus` ou
  `awaitPremiumResolved()` na troca de conta.

## GAP-KM-SUBTOPBAR-TITULO: título longo cortado na barra das subtelas da família (23/dez/2026)
- [x] 2.406.0: a `FamilySubTopBar` usa a mesma régua da `FamilyTopBar`.

## GAP-KM-CARTAO-LILAS: cartão lilás em app sem superfícies próprias (23/dez/2026)
- [ ] **Decisão pendente do fundador:** ligar `brandSurfaceContainers` por padrão. O lilás é a cor padrão do Material
  (`surfaceContainerHighest` `#E6E0E9`), que o `AppTheme` herda quando o app não informa `lightSurfaces`. A opção existe desde a
  2.406.0, desligada. Ligar por padrão muda 46 apps e a casca; publicados numa loja: Meu Frete e Minha Voz.
  Mudam só no escuro: Colinha do Voto e Rede de Ofertas.
- [ ] Ao subir para a 2.406.0 (containers opacos), trocar `primaryContainer.copy(alpha = …)` por `primary.copy(alpha = …)`:
  Como To (`HomeContent.kt`), Cardápio Digital (`ProductUpsell.kt`) e LocaSys (`PricingPolicyScreen.kt`).
