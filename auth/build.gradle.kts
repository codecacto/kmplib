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
            api(project(":kmplib-ui"))
            // As telas de login/cadastro pedem permissão e abrem o navegador do sistema.
            api(project(":kmplib-platform"))
            // SEM kmplib-firebase (2.291.0): o own-auth só usa os contratos NEUTROS
            // (`IAuthRepository`, `User`, `AuthException`), que moram no kmplib-core no mesmo
            // pacote `firebase.auth`. A dependência antiga levava Firebase Auth/Storage/Remote Config
            // (e, até a 2.290.0, `firebase-analytics` + AD_ID) a todo app com login. Quem usa
            // Firebase Auth (os projetos que já têm projeto Firebase) declara `kmplib-firebase`.

            api(libs.ktor.client.core)
            api(libs.kotlinx.serialization.json)

            // AccountDeletionGate (2.301.0): `viewModel { }` na composição e o voltar do sistema
            // segurado enquanto a conta com exclusão programada cobre a área logada.
            implementation(libs.androidx.lifecycle.viewmodel.compose)
            implementation(libs.compose.ui.backhandler)
            // Lixeira do "Começar do zero" (2.391.0): recarrega no ON_RESUME (`LifecycleResumeEffect`).
            implementation(libs.androidx.lifecycle.runtime.compose)
        }

        commonTest.dependencies {
            implementation(libs.ktor.client.mock)
            implementation(libs.ktor.client.content.negotiation)
            implementation(libs.ktor.serialization.kotlinx.json)
        }

        // Teste de TELA com o Android de verdade (Robolectric): o aviso da renovação na exclusão da conta.
        androidUnitTest.dependencies {
            @OptIn(org.jetbrains.compose.ExperimentalComposeLibrary::class)
            implementation(compose.uiTest)
            implementation(libs.androidx.activity.compose)
            implementation(libs.robolectric)
        }

        androidMain.dependencies {
            // Credential Manager — o caminho oficial do Google Sign-In nativo no Android.
            implementation(libs.androidx.credentials)
            implementation(libs.androidx.credentials.play.services)
            implementation(libs.google.googleid)
            // Custom Tabs oficial — o navegador do sistema do login social pelo backend (RFC 8252).
            implementation(libs.androidx.browser)
            // Cofre cifrado no Android Keystore para o refresh token do own-auth.
            implementation(libs.androidx.security.crypto)
        }

        matching { it.name == "jvmMain" }.configureEach { dependencies {
            // Desktop (2.353.0): o cofre de tokens protege a chave pela DPAPI do Windows
            // (`Crypt32Util`), a API oficial do SO para segredo por usuário.
            implementation(libs.jna.platform)
        } }
    }
}

android {
    // O Robolectric lê o manifesto e os textos.
    testOptions.unitTests.isIncludeAndroidResources = true
}
