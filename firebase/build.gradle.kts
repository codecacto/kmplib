plugins {
    id("kmplib.module")
    alias(libs.plugins.kotlinSerialization)
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":kmplib-core"))
            api(libs.kotlinx.serialization.json)

            // GitLive Firebase — Auth, Storage e Remote Config. SEM Firestore, por decisão de
            // arquitetura: dado vem do apps-api, Firebase fica em login e push.
            // `implementation` está auditado e correto: FirebaseAuth/FirebaseUser/FirebaseStorage
            // são internal aqui, e a API pública é toda em tipos próprios (IAuthRepository, User,
            // StorageService). É isso que deixa um projeto own-auth consumir a lib sem falar
            // Firebase.
            implementation(libs.firebase.auth)
            implementation(libs.firebase.storage)
        }

        androidMain.dependencies {
            // api() no Android: o SDK do Firebase precisa chegar ao app (Gradle não resolve o
            // google-services sem ele no classpath do consumidor).
            api(libs.firebase.auth.android)
            api(libs.firebase.storage.android)
            api(libs.firebase.common.android)
            // SEM firebase-analytics (2.291.0): Google Analytics for Firebase NUNCA existe em app da
            // fábrica (fundador, 11/out/2026). Ele levava `play-services-measurement` e a permissão
            // AD_ID ao manifesto de todo app com login. Auth/Storage não precisam dele.
            // SEM Remote Config (2.398.0): nenhum código da lib o usava, e o `dev.gitlive:firebase-config`
            // 2.1.0 referencia o `kotlinx.datetime.Instant` antigo (removido no kotlinx-datetime 0.7) —
            // o R8 do release do app quebrava com "Missing class kotlinx.datetime.Instant" (Meu Fisio, 16/dez).
        }
    }
}
