plugins {
    id("kmplib.module.compose")
}

/**
 * `kmplib-camera-capture` (2.426.0) — tirar foto e gravar vídeo, SEM os leitores.
 *
 * Saiu de dentro do `kmplib-camera` pelo tamanho do app: os modelos do ML Kit (texto e código de barras) são
 * arquivos nativos, que o R8 não tira, e iam para o aparelho de todo app que só tira selfie. O `kmplib-camera`
 * continua o mesmo para quem lê código de barras ou placa: ele inclui este módulo, com os mesmos pacotes.
 */
kotlin {
    sourceSets {
        // A câmera guiada (2.278.0) codifica a foto pelo MESMO encoder do seletor de imagem do
        // `kmplib-ui` (JPEG em pé, sem EXIF, com teto) — API interna entre módulos da lib.
        all { languageSettings.optIn("br.com.codecacto.kmplib.ui.KmpLibUiInternalApi") }

        commonMain.dependencies {
            api(project(":kmplib-core"))
            api(project(":kmplib-ui"))
            // Câmera exige permissão em runtime.
            api(project(":kmplib-platform"))
            // LifecycleResumeEffect da câmera guiada: reconsulta a permissão ao voltar das
            // Configurações.
            implementation(libs.androidx.lifecycle.runtime.compose)
        }

        androidMain.dependencies {
            implementation(libs.androidx.camera.camera2)
            implementation(libs.androidx.camera.lifecycle)
            implementation(libs.androidx.camera.view)
            // Gravação de vídeo (2.286.0, `camera.video`): `VideoCapture<Recorder>`. Já chegava por
            // transitividade do `camera-view`; declarado porque o código NOMEIA os tipos dele.
            implementation(libs.androidx.camera.video)
        }
    }
}
