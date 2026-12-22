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

A migração dos apps com paywall próprio está no catálogo (`kmplib-catalog`, `references/monetization.md`).
