plugins {
    id("kmplib.module")
    // O atualizador só existe no desktop: o código de verdade mora no `jvmMain`. O `commonMain` é puro
    // (contrato, mensagem assinada, política do momento, backoff, parser de argumentos) para ser testado
    // em qualquer alvo e para não exigir `actual` Android/iOS de ninguém.
    id("kmplib.module.jvm")
    alias(libs.plugins.kotlinSerialization)
}

// `kmplib-desktop-update` (2.386.0) — atualização automática de app desktop Windows instalado por MSI
// (jpackage do Compose Desktop), por *major upgrade* silencioso. Contrato com a central e a esteira:
// `docs/estudos/atualizacao-automatica-desktop-2026-11-30/contrato.md` (monorepo).
//
// OPT-IN, fora do umbrella `:kmplib`: só app desktop declara. No Android/iOS o módulo compila (o
// `commonMain` é puro), mas não há atualizador — loja é loja.
kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":kmplib-core"))
            // `AppUpdateStatus`/`AppServiceStatus` aparecem na API (`DesktopUpdateCheck.toAppUpdateStatus`,
            // `DesktopUpdater.appServiceStatus`): a política e as telas do `appupdate` são as mesmas.
            api(project(":kmplib-platform"))
            api(libs.kotlinx.serialization.json)
            api(libs.kotlinx.coroutines.core)
        }

        matching { it.name == "jvmTest" }.configureEach { dependencies {
            implementation(libs.ktor.client.mock)
            implementation(libs.kotlinx.coroutines.test)
        } }
    }
}
