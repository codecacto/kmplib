plugins {
    // Domínio puro: Android + iOS + `jvm()` (o backend Ktor usa o MESMO motor que o app).
    id("kmplib.module.pure")
    alias(libs.plugins.kotlinSerialization)
    alias(libs.plugins.kover)
}

// Motor de torneio PURO: grupos, chaves, rodízios, placar, desempate, agenda e ranking. Só a stdlib e o
// kotlinx.serialization (o teclado de placar vai em JSON), sem Compose, sem banco e sem string de interface. Quem consome mapeia as próprias entidades.
//
// Consumo no servidor: `br.com.codecacto:kmplib-tournament` (o Gradle resolve a variante `-jvm`).

kotlin {
    sourceSets {
        commonMain.dependencies {
            api(libs.kotlinx.serialization.json)
        }
    }
}

kover {
    reports {
        verify {
            rule { minBound(95) }
        }
    }
}
