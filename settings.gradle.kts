pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.9.0"
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

// O nome do BUILD precisa ser DIFERENTE do nome do subprojeto `:kmplib` abaixo.
// Se ambos se chamarem "kmplib", um consumidor que use este projeto via `includeBuild`
// COM acessores tipados (`enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")`) quebra na
// geração do `RootProjectAccessor` com "method getKmplib() is already defined" — o build
// e o subprojeto colidem no mesmo acessor. Manter o build como "kmplib-build" elimina a
// colisão sem afetar artefatos (que derivam do NOME DO SUBPROJETO `:kmplib`, não do build).
rootProject.name = "kmplib-build"

// =============================================================================
// Convention plugins — build separado, para não repetir 400 linhas por módulo
// =============================================================================
includeBuild("build-logic")

// O plugin Gradle que o APP aplica (`br.com.codecacto.kmplib.store-double`, 2.233.0). Build próprio
// (ver gradle-plugin/settings.gradle.kts); incluído aqui só para o `publishToMavenLocal`/Central da
// lib publicá-lo junto, na MESMA versão — ver o build.gradle.kts raiz.
includeBuild("gradle-plugin")

// =============================================================================
// Módulos da lib
// =============================================================================
//
// Cada módulo é um artefato Maven próprio, e o app importa só os que usa. O motivo é o link
// Release do iOS: com a lib inteira exportada para o framework, o DevirtualizationAnalysis do
// Kotlin/Native monta o CallGraph dos 422 arquivos de commonMain e estoura a memória de um Mac
// de 16GB — mesmo num app que usa 10% da lib.
//
// O nome Gradle precisa ser o nome do ARTEFATO (`kmplib-core`, não `core`): o KMP deriva o
// artifactId dos artefatos por-target do nome do projeto, e com `:core` os artefatos iOS sairiam
// como `core-iosarm64`. Mesmo motivo do mapeamento `:kmplib` -> `library/` abaixo.
include(":kmplib-core")
project(":kmplib-core").projectDir = file("core")

include(":kmplib-mask")
project(":kmplib-mask").projectDir = file("mask")

include(":kmplib-astro")
project(":kmplib-astro").projectDir = file("astro")

// 2.248.0 — motor de torneio (chaveamento), domínio puro. Promovido do TorneioDePenalti.
include(":kmplib-tournament")
project(":kmplib-tournament").projectDir = file("tournament")

include(":kmplib-brdata")
project(":kmplib-brdata").projectDir = file("brdata")

include(":kmplib-observability")
project(":kmplib-observability").projectDir = file("observability")

include(":kmplib-firebase")
project(":kmplib-firebase").projectDir = file("firebase")

include(":kmplib-push")
project(":kmplib-push").projectDir = file("push")

include(":kmplib-platform")
project(":kmplib-platform").projectDir = file("platform")

include(":kmplib-location")
project(":kmplib-location").projectDir = file("location")

include(":kmplib-ui")
project(":kmplib-ui").projectDir = file("ui")

include(":kmplib-auth")
project(":kmplib-auth").projectDir = file("auth")

include(":kmplib-monetization")
project(":kmplib-monetization").projectDir = file("monetization")

include(":kmplib-sync")
project(":kmplib-sync").projectDir = file("sync")

include(":kmplib-central")
project(":kmplib-central").projectDir = file("central")

include(":kmplib-licenses")
project(":kmplib-licenses").projectDir = file("licenses")

include(":kmplib-qr")
project(":kmplib-qr").projectDir = file("qr")

include(":kmplib-map")
project(":kmplib-map").projectDir = file("map")

include(":kmplib-camera")
project(":kmplib-camera").projectDir = file("camera")

// 2.385.0 — editor de foto (riscar, círculo, seta, texto; JPEG achatado na resolução original).
include(":kmplib-image-editor")
project(":kmplib-image-editor").projectDir = file("image-editor")

include(":kmplib-pdf")
project(":kmplib-pdf").projectDir = file("pdf")

include(":kmplib-media")
project(":kmplib-media").projectDir = file("media")

// `kmplib-video` é SEPARADO do `kmplib-media` (áudio) e do `kmplib-ui` (que tem o embed de
// YouTube) porque o Media3/ExoPlayer é uma dependência pesada: dentro do `kmplib-ui` ela cairia
// em todo app do portfólio, inclusive nos que nunca tocam um vídeo — exatamente o que a
// modularização da 2.163.0 existe para evitar.
include(":kmplib-video")
project(":kmplib-video").projectDir = file("video")

// `kmplib-help` (2.352.0) — Biblioteca de vídeos e tela de ajuda, servidas pelo apps-api central. Fora do
// `kmplib-central` porque depende do `kmplib-video` (Media3).
include(":kmplib-help")
project(":kmplib-help").projectDir = file("help")

// `kmplib-analytics` (2.361.0) — telas e eventos-chave do app no Umami da fábrica
// (`metricas.codecacto.com.br`), com fila em disco e envio em lote. Módulo próprio: não é o apps-api
// (o `kmplib-central`) e traz o `navigation-runtime` para o rastreio automático de tela.
include(":kmplib-analytics")
project(":kmplib-analytics").projectDir = file("analytics")

// `kmplib-chat` (2.287.0) — conversa 1:1 sem WebSocket (envio otimista com id do cliente, fila
// durável, não lidas, consulta periódica `after=`). Fora do umbrella: só app com conversa declara.
include(":kmplib-chat")
project(":kmplib-chat").projectDir = file("chat")

// `kmplib-inspection` (2.318.0) — a UI do Laudo Kit (motor de vistoria: cômodos, itens, folha do item,
// saída lado a lado, câmera com sobreposição, revisão, laudo, editor de modelo, assinatura no aparelho).
// Fora do umbrella: traz câmera, PDF e QR — só app de vistoria declara.
include(":kmplib-inspection")
project(":kmplib-inspection").projectDir = file("inspection")

// `kmplib-fiscal` (2.380.0) — NFS-e no app: cliente das rotas do PRODUTO da `backlib-fiscal`
// (`/<produto>/v2/fiscal`), ViewModels e telas (cadastro fiscal, notas, detalhe, emitir). OPT-IN, fora do
// umbrella: só produto com o módulo fiscal declara.
include(":kmplib-fiscal")
project(":kmplib-fiscal").projectDir = file("fiscal")

// `kmplib-docsigning` (2.393.0) — assinatura de documento pelo cliente por link, LADO DA EQUIPE: resumo, selo de
// situação, cartão do detalhe e abrir o PDF assinado/original. OPT-IN, fora do umbrella.
include(":kmplib-docsigning")
project(":kmplib-docsigning").projectDir = file("docsigning")

// 2.354.0 — família cristã (Onda 0), todos OPT-IN (fora do umbrella).
include(":kmplib-bible")
project(":kmplib-bible").projectDir = file("bible")
include(":kmplib-familia")
project(":kmplib-familia").projectDir = file("familia")
include(":kmplib-widget")
project(":kmplib-widget").projectDir = file("widget")
include(":kmplib-backup")
project(":kmplib-backup").projectDir = file("backup")

// `kmplib-video-download` (2.212.0) — o DOWNLOAD saiu do player porque traz um foreground service
// `dataSync` no manifesto, e a Play barra o bundle de quem herda o serviço sem usá-lo. Opt-in: só
// o app que baixa declara; o umbrella `:kmplib` NÃO o inclui.
include(":kmplib-video-download")
project(":kmplib-video-download").projectDir = file("video-download")

include(":kmplib-ads")
project(":kmplib-ads").projectDir = file("ads")

// `kmplib-navigation` (2.243.0) — helpers da navegação type-safe (`NavType` de enum). Separado porque
// nenhum outro módulo da lib depende de `androidx.navigation`, e dependência de navegação dentro do
// `kmplib-ui` cairia até em quem só usa um componente.
include(":kmplib-navigation")
project(":kmplib-navigation").projectDir = file("navigation")

// `kmplib-workout` — domínio PURO do treino guiado (App do Personal, estudo `06-relogio-kmp-e-
// biblioteca.md`): modelo, máquina de estados, protocolo celular<->relógio, calorias, agregados.
// Usa `kmplib.module.pure` (não `kmplib.module`): compila também para `jvm` (o backend valida a
// MESMA regra) e para watchOS — por isso SEM Compose, Koin, Ktor ou persistência.
include(":kmplib-workout")
project(":kmplib-workout").projectDir = file("workout")

// `kmplib-workout-fixtures` — JAR SÓ DE TESTE com as tabelas de casos do workout em JSON
// (`workout/fixtures/`): o backend roda o `session-validation.json` com o JAR JVM do workout.
include(":kmplib-workout-fixtures")
project(":kmplib-workout-fixtures").projectDir = file("workout-fixtures")

// `kmplib-health` — Health Connect (Android) + HealthKit (iOS), SEM watchOS (a sessão ao vivo do
// relógio é nativa e fica no projeto). Usa `kmplib.module` normal; depende de `kmplib-workout`
// por `EnergySource`/`ExerciseCategory`.
include(":kmplib-health")
project(":kmplib-health").projectDir = file("health")

// `kmplib-location-session` (2.308.0) — localização CONTÍNUA durante uma sessão (ronda): foreground
// service `location` + Fused (Android), CLBackgroundActivitySession/CLServiceSession (iOS). OPT-IN, fora
// do umbrella: o manifesto traz ACCESS_BACKGROUND_LOCATION, que exige declaração na Play.
include(":kmplib-location-session")
project(":kmplib-location-session").projectDir = file("location-session")

// `kmplib-alarm` (2.308.0) — alarme que acorda o aparelho (setAlarmClock / AlarmKit / Time Sensitive).
// OPT-IN, fora do umbrella: SCHEDULE_EXACT_ALARM é permissão de uso restrito na Play.
include(":kmplib-alarm")
project(":kmplib-alarm").projectDir = file("alarm")

// `kmplib-face` — conferência do rosto no aparelho (detecção, prova de vida, assinatura, comparação). OPT-IN, fora do
// umbrella: ML Kit Face Detection e ONNX Runtime são dezenas de MB nativos, e o dado é biométrico. O modelo não vem junto.
include(":kmplib-face")
project(":kmplib-face").projectDir = file("face")

// `kmplib-desktop-update` (2.386.0) — atualização automática do app desktop Windows por MSI (major
// upgrade silencioso, manifesto assinado Ed25519 na central). OPT-IN, fora do umbrella: só app desktop
// declara; o código real é do alvo `jvm` (`kmplib.module.jvm`).
include(":kmplib-desktop-update")
project(":kmplib-desktop-update").projectDir = file("desktop-update")

// O módulo se mantém na pasta `library/` no disco, mas é exposto ao Gradle como
// `:kmplib`. Isso é necessário porque o Kotlin Multiplatform deriva o artifactId
// dos artefatos por-target (iosArm64/iosSimulatorArm64/iosX64) do NOME DO PROJETO
// Gradle. Com o módulo chamado `:library`, os artefatos iOS saíam como
// `library-iosarm64` etc., quebrando a resolução iOS dos consumidores (que esperam
// `kmplib-iosarm64`). Mapear `:kmplib` -> pasta `library/` restaura o naming correto
// (idêntico à 1.0.0) sem precisar mover arquivos no disco.
include(":kmplib")
project(":kmplib").projectDir = file("library")

// `br.com.codecacto:kmplib-testing` — dublês e ganchos de teste da lib, num artefato SEPARADO que
// nunca entra em build de produção (ver o KDoc de `PurchaseTestHooks` e o build.gradle.kts do
// módulo). Mesmo mapeamento nome-Gradle → pasta da `:kmplib`, pelo mesmo motivo: o KMP deriva o
// artifactId dos artefatos por-target do NOME DO PROJETO Gradle, então a pasta `library-testing/`
// precisa ser exposta como `:kmplib-testing` para os artefatos iOS saírem como
// `kmplib-testing-iosarm64`, e não `library-testing-iosarm64`.
include(":kmplib-testing")
project(":kmplib-testing").projectDir = file("library-testing")
