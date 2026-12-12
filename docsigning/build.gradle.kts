plugins {
    id("kmplib.module.compose")
    alias(libs.plugins.kotlinSerialization)
}

// `kmplib-docsigning` (2.393.0) — o LADO DA EQUIPE da assinatura de documento pelo cliente por link (o operador no
// app): o resumo `SignatureSummary` (o MESMO JSON do `backlib-document-signing` e do `/document-signing` da weblib),
// o selo de situação, o cartão de situação da tela de detalhe e a abertura do PDF (assinado ou original) no
// visualizador do sistema. O CLIENTE assina numa página web (weblib), nunca no app da equipe.
//
// Não fala com rota nenhuma: as rotas da equipe são do projeto (LocaSys: dentro da locação), e o app busca o
// resumo/os bytes com o `DomainApiClient` dele. Os textos moram no `kmplib-ui` (como os do editor de foto), para
// seguirem o `KmpLibLocales`.
//
// NÃO está no umbrella: só produto com assinatura de documento declara (critério do `kmplib-fiscal`/`kmplib-chat`).
kotlin {
    sourceSets {
        commonMain.dependencies {
            api(project(":kmplib-core"))
            api(project(":kmplib-ui"))
            // Abrir o PDF: `FileOpener` (ACTION_VIEW + FileProvider / Quick Look) e o `ShareHandler` de reserva.
            api(project(":kmplib-platform"))
            api(libs.kotlinx.serialization.json)
            api(libs.kotlinx.datetime)
            implementation(libs.compose.components.resources)
        }
    }
}
