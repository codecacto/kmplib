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

## Próxima versão: bloqueio do app, envio e limpeza do banco

- [ ] iPhone: folha, diálogo, teclado, VoiceOver e Face ID com a janela de bloqueio; destrancar devolve o foco à tela.
- [ ] iPhone: `SyncStore.eraseDeletedContent()` devolve `true` e o texto apagado some do arquivo do banco (`VACUUM` e checkpoint).
- [ ] iPhone: cancelar dentro de uma opção da folha de compartilhar e depois fechá-la entrega o resultado (`ShareHandler.ios.kt`).
- [ ] Android 9 e 10: senha do aparelho em tela cheia a partir da `AppLockActivity`, ida e volta, com `graceMillis = 0`.
- [ ] Android 10 ou mais novo: escolher um arquivo que abre diálogo na volta, trancado; o diálogo não pisca antes da tela de bloqueio
      e aparece ao destrancar.

A migração dos apps com paywall próprio está no catálogo (`kmplib-catalog`, `references/monetization.md`).
