plugins {
    id("kmplib.module.compose")
    // Alvo desktop (2.353.0, opt-in): own-auth + login no Compose Desktop.
    id("kmplib.module.jvm")
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":kmplib-core"))

            // Notificação agendada, biometria, permissões, áudio, TTS, lanterna, assinatura e
            // checagem de versão. Tudo isso tem superfície Compose (o host de permissão, o pad de
            // assinatura, o diálogo de atualização), daí o convention plugin com Compose.

            api(libs.kotlinx.datetime)
            api(libs.kotlinx.serialization.json)

            // `AppServiceGate(recheckOnForeground = true)` reconsulta ao voltar do 2º plano
            // (ON_STOP → ON_START) — o ciclo de vida multiplataforma oficial do Compose.
            implementation(libs.androidx.lifecycle.runtime.compose)
            // BackHandler multiplataforma: a tela de manutenção/atualização obrigatória segura o
            // voltar do sistema. Artefato separado do `compose.ui` (mesma escolha do `kmplib-ui`);
            // NÃO trocar pelo `navigationevent-compose`, que não tem variante iOS.
            implementation(libs.compose.ui.backhandler)
        }

        commonTest.dependencies {
            // AppUpdateService consulta o admin-api; o teste sobe um MockEngine no lugar da rede.
            implementation(libs.ktor.client.mock)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
        }

        androidMain.dependencies {
            implementation(libs.kotlinx.coroutines.android)
            // FileProvider do ShareHandler.shareFile — declarado explicitamente porque o
            // <provider> do manifesto da lib referencia a classe em runtime, e não dá para contar
            // com qual AndroidX o app mantém.
            implementation(libs.androidx.core)
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.biometric)
            // Play Install Referrer: o link que a pessoa abriu ANTES de instalar (deferred deep
            // link). É a API oficial do Google Play para isso — ver `readInstallReferrerLinkOnce`.
            implementation(libs.android.installreferrer)
            // FragmentActivity está na API pública do androidMain (KmpLib.setActivity), exigida
            // por Credential Manager, permissões e biometria. Até a 2.100.0 a classe só chegava ao
            // consumidor por acaso, transitivamente pelo Firebase.
            api(libs.androidx.fragment)
        }

        matching { it.name == "jvmMain" }.configureEach { dependencies {
            // Desktop (2.353.0): `SetThreadExecutionState` do Windows (o `KeepScreenOn`), pela API
            // oficial do SO via JNA — a JVM não tem como impedir o descanso de tela.
            implementation(libs.jna.platform)
        } }

        // Compartilhar, modo discreto e trava do aparelho contra o Android de verdade — só em teste.
        androidUnitTest.dependencies {
            implementation(libs.robolectric)
        }
    }
}

android {
    // O Robolectric lê o manifesto da lib (FileProvider, Activities).
    testOptions.unitTests.isIncludeAndroidResources = true
}
