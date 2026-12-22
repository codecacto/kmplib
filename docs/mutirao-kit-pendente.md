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

## 2.404.0: tudo por provar

Escrita sem nenhuma compilação. Antes de publicar:

- [ ] Compilar Android e `iosArm64` de core, auth, firebase e platform, conferindo que nada saiu `SKIPPED`.
- [ ] `testDebugUnitTest` de core, auth, firebase e platform; compilar os testes do iPhone.
- [ ] Nova passada da segurança sobre as correções da revisão (pendências do registro de lembretes, 503).
- [ ] No Mac: `IosNotificationScheduleStoreTest` (migração e pasta fora do backup, com arquivo de verdade).
- [ ] iPhone com lembretes agendados na 2.403.0: atualizar por cima e conferir que nenhum sumiu e que os de repetição tocam.
- [ ] iPhone: cancelar e alterar lembrete com o disco cheio, reabrir o app e conferir que o antigo não voltou.
- [ ] iPhone reiniciado e ainda trancado: abrir pelo toque num lembrete não apaga os botões nem a fila.
- [ ] App em inglês: login errado, cadastro com e-mail em uso, senha curta e link de senha vencido, sem português na tela.

### Adoção da 2.404.0 nos apps

- [ ] Quem usa `registerWithPassword`: conferir `isEmailConflict` antes de marcar o campo de e-mail num
      `OwnAuthException.EmailAlreadyInUse`.
- [ ] App com lembrete e "apagar meus dados" por `AppPreferences.clear()`: chamar também `cancelAllNotifications()`.

Fora do mutirão, para quando forem tocados:

- [ ] RaqueteAlta, `RegisterViewModel.kt:99-101`: decide "e-mail em uso" pelo texto da mensagem e quebra fora do pt-BR.
      Trocar pelo tipo do erro.
- [ ] A conferir: FotuNex `RegisterViewModel.kt:165`, Combinado `RegisterViewModel.kt:119` e AppDoPersonal
      `ConviteViewModel.kt:221` testam `OwnAuthException` depois de `register()`, que devolve `AuthException`. O ramo
      não casaria; o caminho com o erro tipado é `registerWithPassword`.

A migração dos apps com paywall próprio está no catálogo (`kmplib-catalog`, `references/monetization.md`).
