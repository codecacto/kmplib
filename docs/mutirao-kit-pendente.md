# 2.403.0: o que falta provar

O código compila e os testes de unidade passam no servidor (ver `CHANGELOG.md`). O que segue só se prova no Mac. Achou
defeito: corrige numa versão nova. Este arquivo sai quando a lista fechar.

- [ ] `linkDebugFrameworkIosArm64` e `linkDebugFrameworkIosSimulatorArm64` de um app sobre a 2.403.0.
- [ ] Compra na sandbox das duas lojas: aprovada, cancelada, pendente e interrompida no meio. A pergunta "Você concluiu o
      pagamento anterior?" aparece no toque seguinte, e só o "não" libera.
- [ ] Compra promovida da App Store, com o app aberto e com o app fechado: trava, portão de pais e resultado.
- [ ] Compra promovida: que `category` a RevenueCat devolve para assinatura e para item avulso (`UNKNOWN` conta como
      assinatura; ver `docs/backlog.md`).
- [ ] Troca e saída de conta com assinante (Android e iOS): o premium da conta anterior some, sem anúncio piscar.
- [ ] iPhone: a 1ª leitura de `NotificationScheduler.currentPermission()` num processo novo, com a permissão já dada.

## 2.404.0: o que falta provar

- [x] Segunda conferência de segurança (22/12, conforme). Os cinco ajustes que ela pediu entraram depois, com teste.
- [ ] iPhone sem espaço: criar lembrete, reabrir o app e conferir que `scheduleRegistryState()` responde `NOT_SAVED`.
- [ ] Dois aparelhos ou duas contas de teste, num app com fila: sair de A e entrar em B com envio em curso; nada de A em B.
- [ ] No Mac: `IosNotificationScheduleStoreTest` (migração e pasta fora do backup, com arquivo de verdade).
- [ ] iPhone com lembretes agendados na 2.403.0: atualizar por cima e conferir que nenhum sumiu e que os de repetição tocam.
- [ ] iPhone: cancelar e alterar lembrete com o disco cheio, reabrir o app e conferir que o antigo não voltou.
- [ ] iPhone reiniciado e ainda trancado: abrir pelo toque num lembrete não apaga os botões nem a fila.
- [ ] App em inglês: login errado, cadastro com e-mail em uso, senha curta e link de senha vencido, sem português na tela.

### Bloqueio do app, envio e limpeza do banco

- [ ] iPhone: folha, diálogo, teclado, VoiceOver e Face ID com a janela de bloqueio; destrancar devolve o foco à tela.
- [ ] iPhone: `SyncStore.eraseDeletedContent()` devolve `true` e o texto apagado some do arquivo do banco (`VACUUM` e checkpoint).
- [ ] iPhone: cancelar dentro de uma opção da folha de compartilhar e depois fechá-la entrega o resultado (`ShareHandler.ios.kt`).
- [ ] Android 9 e 10: senha do aparelho em tela cheia a partir da `AppLockActivity`, ida e volta, com `graceMillis = 0`.
- [ ] Android 10 ou mais novo: escolher um arquivo que abre diálogo na volta, trancado; o diálogo não pisca antes da tela de bloqueio
      e aparece ao destrancar.

### Adoção da 2.404.0 nos apps

- [ ] Quem usa `registerWithPassword`: conferir `isEmailConflict` antes de marcar o campo de e-mail num
      `OwnAuthException.EmailAlreadyInUse`.
- [ ] **Todo app com fila offline e login:** `DomainApiClient(..., sessionAccount = DomainSessionAccount.fromToken)` quando
      `setAccountScope` recebe o id da conta; escopo diferente pede a própria tradução. Sem isso, a fila não confere de
      quem é a credencial. Primeiro o Acervo, onde o defeito foi achado.
- [ ] Endpoint próprio que envia dado guardado: `api.boundTo(store.accountScope.value)`.
- [ ] Quem baixa a lista por conta própria e chama `mirror.reconcile`: envolver em `mirror.readingList`.
- [ ] App com lembrete e "apagar meus dados" por `AppPreferences.clear()`: chamar também `cancelAllNotifications()`.

### 2.405.0: compra (`PaywallViewModel`, `PurchaseGuard`), os cinco juntos

- [x] Reler a loja sem cache antes de **toda** compra: ativa não compra e aparece ativa; sem resposta não vende, com motivo
      próprio, sem deixar compra em dúvida. Retira o contorno de Backhand, Todos a Bordo, MinhaAgenda, MinhaDespensa,
      ControleDeValidade e Acervo.
- [x] Dúvida encerrada na abertura ou por confirmação tardia (`refreshAccess`, `observeGuard`): passar antes pelo
      `identityGate`. A loja pode estar com a conta de quem usou antes.
- [x] Releitura sem resposta: evento próprio no `PaymentAlertReporter`, sem dado pessoal, separado de falta de rede. Pede
      que a leitura da loja diga o motivo; hoje ela devolve só `null`.
- [x] `PurchaseGuard.end`: `Ativado` não apaga a dúvida de outra conta, e a anterior volta quando nada foi à loja.
- [x] Dúvida gravada sem a conta: reaberto o app com outra conta já assinante, ela é confirmada como compra dessa conta.
      Gravar o id interno da conta junto e confirmar só para a mesma; dúvida antiga, sem conta, continua sendo lida.

Falta provar no Mac ou num aparelho, na sandbox das duas lojas:

- [ ] Assinar no aparelho 1 com o paywall aberto no 2: tocar em "Assinar" no 2 mostra a assinatura, sem cobrar.
- [ ] Modo avião e loja fora do ar no toque em "Assinar": mensagem certa, botão solto e a tentativa seguinte passa.
- [ ] Pagamento pendente na conta A, sair e entrar na B que já assina: B vê a dela, A volta e ainda vê a espera.
- [ ] Trocar de conta com o portão de pais aberto: a folha da loja não abre.
- [ ] Reembolso com o app aberto: o premium sai e "Assinar" vira compra normal.

### Candidato à versão seguinte

- [ ] **Compra promovida da App Store** (`guardPromoPurchase`): ler a conta no início e descartar se mudou antes de `start()`, na
      assinatura e no ramo de item avulso e consumível.
- [ ] `DirectUploadOutbox`: conferir também a credencial que sai (`boundTo(job.accountId)`). Pede antes garantir que
      `accountId` do app e `sessionAccount` devolvem o mesmo id; diferentes, o vídeo nunca subiria.
- [ ] `PlanoConferido.kt`, copiado em Esquecido, Call Recorder e Chamada Fácil: "não consegui conferir a sua assinatura",
      com "Tentar de novo", quando a loja não responde para quem está no limite do plano grátis.

Fora do mutirão, para quando forem tocados:

- [ ] RaqueteAlta, `RegisterViewModel.kt:99-101`: decide "e-mail em uso" pelo texto da mensagem e quebra fora do pt-BR.
      Trocar pelo tipo do erro.
- [ ] A conferir: FotuNex `RegisterViewModel.kt:165`, Combinado `RegisterViewModel.kt:119` e AppDoPersonal
      `ConviteViewModel.kt:221` testam `OwnAuthException` depois de `register()`, que devolve `AuthException`. O ramo
      não casaria; o caminho com o erro tipado é `registerWithPassword`.

A migração dos apps com paywall próprio está no catálogo (`kmplib-catalog`, `references/monetization.md`).
