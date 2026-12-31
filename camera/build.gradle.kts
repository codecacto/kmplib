plugins {
    id("kmplib.module.compose")
}

/** Leitores pela câmera: código de barras e placa (ML Kit no Android). Foto e vídeo moram no `kmplib-camera-capture`. */
kotlin {
    sourceSets {
        commonMain.dependencies {
            // `camera.guided`, `camera.video` e `camera.analysis`: quem já declarava este módulo não muda nada.
            api(project(":kmplib-camera-capture"))
            api(project(":kmplib-core"))
            api(project(":kmplib-ui"))
            api(project(":kmplib-mask"))
            // Câmera exige permissão em runtime.
            api(project(":kmplib-platform"))
            implementation(libs.androidx.lifecycle.runtime.compose)
        }

        androidMain.dependencies {
            implementation(libs.androidx.camera.camera2)
            implementation(libs.androidx.camera.lifecycle)
            implementation(libs.androidx.camera.view)
            // OCR de placa e leitura de código de barras — modelo embarcado, funciona offline.
            implementation(libs.mlkit.text.recognition)
            implementation(libs.mlkit.barcode.scanning)
        }
    }
}
