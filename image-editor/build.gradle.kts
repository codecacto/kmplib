plugins {
    id("kmplib.module.compose")
}

// `kmplib-image-editor` (2.385.0) — o EDITOR DE FOTO: tela cheia sobre a foto, marcas por cima (riscar, círculo,
// seta, texto com fundo), 4 cores, 2 espessuras, desfazer/refazer, limpar com confirmação e pinça para ampliar.
// Ao salvar, a foto é desenhada de novo na resolução original com as marcas gravadas e sai em JPEG.
//
// Compose Multiplatform puro (Canvas), igual no Android e no iOS, sem biblioteca de terceiros: as marcas são uma
// lista de formas em coordenadas NORMALIZADAS da imagem (0..1), por isso o desfazer não perde qualidade e a exportação
// sai em qualquer resolução. Só a decodificação e o JPEG são de plataforma (expect/actual): Android
// `BitmapFactory` + `ExifInterface` + `Bitmap.compress`; iOS Skia (o mesmo motor que o Compose usa lá).
//
// Módulo próprio, e não dentro do `kmplib-camera`: a foto pode vir da galeria ou de arquivo, e o editor não deve
// arrastar CameraX/ML Kit para quem só edita. Os textos moram no `kmplib-ui` (precedente: `kmplib-licenses`), para
// seguirem o `KmpLibLocales` como o resto da lib.
kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":kmplib-core"))
            api(project(":kmplib-ui"))
            implementation(libs.compose.components.resources)
            implementation(libs.kotlinx.coroutines.core)
            // Voltar do sistema com a caixa de texto aberta conclui o texto (2.392.0).
            implementation(libs.compose.ui.backhandler)
        }
        androidMain.dependencies {
            // Orientação da foto que chega com tag EXIF (galeria): a imagem é posta em pé antes de editar.
            implementation(libs.androidx.exifinterface)
        }
    }
}
