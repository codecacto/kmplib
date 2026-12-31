package br.com.codecacto.kmplib.gradle

import org.gradle.testkit.runner.GradleRunner
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Assume.assumeTrue
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ComposeAssetsCleanupTest {

    @Test
    fun `so a copia de recursos do Compose para o Android`() {
        assertTrue(ComposeAssetsCleanup.matches("copyReleaseComposeResourcesToAndroidAssets"))
        assertTrue(ComposeAssetsCleanup.matches("copyLojaReleaseComposeResourcesToAndroidAssets"))
        assertFalse(ComposeAssetsCleanup.matches("mergeReleaseAssets"))
        assertFalse(ComposeAssetsCleanup.matches("copyNonXmlValueResourcesForCommonMain"))
    }

    /** A tarefa daqui tem o nome e o comportamento da do Compose: copia por cima, sem apagar. Configuration cache ligado. */
    @Test
    fun `recurso que saiu do app sai da pasta dos assets`() {
        val sdk = System.getProperty("kmplib.androidSdk")
        assumeTrue("Android SDK ausente — teste funcional pulado", sdk != null && File(sdk).isDirectory)
        val dir = Files.createTempDirectory("compose-assets").toFile()
        dir.resolve("local.properties").writeText("sdk.dir=$sdk\n")
        dir.resolve("gradle.properties").writeText("android.useAndroidX=true\norg.gradle.configuration-cache=true\n")
        dir.resolve("settings.gradle.kts").writeText(
            """
            pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
            dependencyResolutionManagement { repositories { google(); mavenCentral() } }
            rootProject.name = "app"
            """.trimIndent(),
        )
        dir.resolve("build.gradle.kts").writeText(
            """
            import javax.inject.Inject
            plugins {
                id("org.jetbrains.kotlin.multiplatform")
                id("com.android.application")
                id("br.com.codecacto.kmplib.store-double")
                id("br.com.codecacto.kmplib.test-level")
            }
            kotlin { androidTarget() }
            android { namespace = "teste.app"; compileSdk = 36; defaultConfig { minSdk = 24 } }
            abstract class Copia : DefaultTask() {
                @get:Inject abstract val fs: FileSystemOperations
                @get:InputFiles abstract val from: Property<FileCollection>
                @get:OutputDirectory abstract val outputDirectory: DirectoryProperty
                @TaskAction fun action() { fs.copy { from(this@Copia.from); into(outputDirectory) } }
            }
            tasks.register<Copia>("copyReleaseComposeResourcesToAndroidAssets") {
                from.set(files("recursos"))
                outputDirectory.set(layout.buildDirectory.dir("assets"))
            }
            """.trimIndent(),
        )
        val recursos = dir.resolve("recursos").apply { mkdirs() }
        val task = "copyReleaseComposeResourcesToAndroidAssets"
        fun run() = GradleRunner.create().withProjectDir(dir).withPluginClasspath().withArguments(task).build().task(":$task")?.outcome
        fun saida() = dir.resolve("build/assets").list()!!.sorted()

        recursos.resolve("logo.png").writeText("png")
        recursos.resolve("outra.jpg").writeText("jpg")
        assertEquals(TaskOutcome.SUCCESS, run())
        assertEquals(listOf("logo.png", "outra.jpg"), saida())

        assertTrue(recursos.resolve("logo.png").renameTo(recursos.resolve("logo.webp")))
        assertEquals(TaskOutcome.SUCCESS, run())
        assertEquals(listOf("logo.webp", "outra.jpg"), saida(), "a imagem antiga foi junto")
        assertEquals(TaskOutcome.UP_TO_DATE, run(), "sem mudança, nada se refaz")
    }
}
