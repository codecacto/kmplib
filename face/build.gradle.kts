plugins {
    // Com Compose só pela prévia da câmera (`FaceCameraPreview`); a regra não desenha nada.
    id("kmplib.module.compose")
}

/**
 * `kmplib-face` — conferência do rosto NO APARELHO: detecção, qualidade do quadro, prova de vida
 * sorteada, assinatura numérica e comparação. Nenhuma foto sai daqui sozinha.
 *
 * OPT-IN, fora do umbrella `:kmplib`: traz o ML Kit Face Detection (modelo embutido) e o ONNX Runtime,
 * dezenas de MB de código nativo, e trata dado biométrico. Só o app que confere rosto declara.
 *
 * NÃO declara a permissão de câmera (é do app) e NÃO traz o modelo de reconhecimento: sem ele, o módulo
 * responde "indisponível". Ver `face/README.md`.
 */
android {
    defaultConfig {
        // O .aar do ONNX Runtime não traz regra de R8, e o código nativo dele procura as classes pelo nome.
        consumerProguardFiles("consumer-rules.pro")
    }
}

kotlin {
    sourceSets {
        commonMain.dependencies {
            // Só o core: `kmplib-camera` traria leitura de texto e de código de barras junto.
            api(project(":kmplib-core"))
        }
        androidMain.dependencies {
            implementation(libs.androidx.core)
            implementation(libs.androidx.camera.camera2)
            implementation(libs.androidx.camera.lifecycle)
            implementation(libs.androidx.camera.view)
            implementation(libs.androidx.lifecycle.runtime.compose)
            implementation(libs.mlkit.face.detection)
            implementation(libs.onnxruntime.android)
        }
    }
}
