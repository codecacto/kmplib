import org.gradle.accessors.dm.LibrariesForLibs
import org.jetbrains.kotlin.gradle.tasks.KotlinNativeCompile
import org.jetbrains.kotlin.konan.target.HostManager
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Trava de assinatura do iPhone (2.405.2): reprova função `@Composable` chamada ou sobrescrita com uma
 * assinatura que a dependência não tem.
 *
 * O compilador do Compose no Kotlin 2.3.0 gera, para a lambda de uma interface de outra biblioteca com
 * função `@Composable` (`decorator = { … }` → `TextFieldDecorator`), a sobrescrita SEM o Composer. O
 * Android não sofre; no iPhone o build passa, o link passa e o app fecha ao desenhar a tela
 * (`IrLinkageError`). Já aconteceu na 2.392.1 (editor de foto) e na 2.405.1 (campos da família).
 *
 * Como confere: `klib dump-ir-signatures` lista o que o klib do módulo usa. Reprova a assinatura cujo NOME
 * existe numa dependência com o Composer, mas que nenhuma dependência tem daquele jeito. Vale para qualquer
 * interface, não só o `TextFieldDecorator`. O conserto é `object : Interface { @Composable override … }`.
 *
 * Roda no `check` e antes de toda publicação, onde o alvo `iosArm64` existe (Mac, ou
 * `-Pkmplib.forceAppleTargets=true`). À mão: `./gradlew verificarAssinaturasIos -Pkmplib.forceAppleTargets=true`.
 */
val kotlinVersion: String = the<LibrariesForLibs>().versions.kotlin.get()

if (HostManager.hostIsMac || providers.gradleProperty("kmplib.forceAppleTargets").orNull == "true") {
    val compilacao = tasks.named<KotlinNativeCompile>("compileKotlinIosArm64")
    val doModulo = files(compilacao.flatMap { it.outputFile }).builtBy(compilacao)
    val dependencias = files(compilacao.map { it.libraries })
    val konan = providers.environmentVariable("KONAN_DATA_DIR").orElse(providers.systemProperty("user.home").map { "$it/.konan" })
    // As dependências são as mesmas em quase todo módulo: cada uma é listada uma vez só.
    val cache = rootProject.layout.buildDirectory.dir("assinaturas-klib").get().asFile
    val laudo = layout.buildDirectory.file("reports/assinaturas-ios.txt").get().asFile
    val modulo = path
    val versao = kotlinVersion

    val verificarAssinaturasIos = tasks.register("verificarAssinaturasIos") {
        group = "verification"
        description = "Reprova função @Composable com assinatura que a dependência não tem (fecha o app no iPhone)."
        inputs.files(doModulo).withPropertyName("klibDoModulo").withPathSensitivity(PathSensitivity.RELATIVE)
        inputs.files(dependencias).withPropertyName("dependencias").withPathSensitivity(PathSensitivity.NAME_ONLY)
        outputs.file(laudo)
        doLast {
            val klib = File(konan.get()).listFiles().orEmpty()
                .firstOrNull { it.name.startsWith("kotlin-native-prebuilt-") && it.name.endsWith("-$versao") }
                ?.resolve("bin/klib")?.takeIf { it.exists() }
                ?: throw GradleException("kmplib $modulo: ferramenta `klib` do Kotlin $versao não encontrada em ${konan.get()}")

            fun listar(arquivo: File, destino: File) {
                destino.parentFile.mkdirs()
                val parcial = Files.createTempFile(destino.parentFile.toPath(), "parcial", ".txt")
                val erro = Files.createTempFile(destino.parentFile.toPath(), "erro", ".txt")
                val codigo = ProcessBuilder(klib.path, "dump-ir-signatures", arquivo.path)
                    .redirectError(erro.toFile()).redirectOutput(parcial.toFile()).start().waitFor()
                val motivo = erro.toFile().readText().trim()
                Files.delete(erro)
                // Klib de cinterop não tem IR nem função @Composable: lista vazia. Qualquer outra falha
                // reprova, porque sem lista não há conferência.
                val semIr = "is an IR-less library" in motivo
                if (codigo != 0 && !semIr) {
                    throw GradleException("kmplib $modulo: `klib dump-ir-signatures` falhou ($codigo) em $arquivo\n$motivo")
                }
                Files.move(parcial, destino.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }

            val composer = "androidx.compose.runtime.Composer?"
            val proprias = laudo.resolveSibling("assinaturas-ios-proprias.txt")
            listar(doModulo.singleFile, proprias)
            val usadas = proprias.readLines().filter { '|' in it }.toSet()
            val nomes = usadas.mapTo(HashSet()) { it.substringBefore('|') }

            val conhecidas = HashSet<String>()
            val comComposer = HashSet<String>()
            val lidas = dependencias.files.filter { it.exists() && "/klib/platform/" !in it.invariantSeparatorsPath }
            lidas.forEach { dep ->
                val peso = if (dep.isDirectory) dep.walkTopDown().filter { it.isFile }.maxOf { it.lastModified() } else dep.length()
                val lista = cache.resolve("${dep.name}-${Integer.toHexString(dep.path.hashCode())}-$peso-$versao.txt")
                if (!lista.exists()) listar(dep, lista)
                lista.forEachLine { linha ->
                    val nome = linha.substringBefore('|')
                    if (nome in nomes) {
                        conhecidas += linha
                        if (composer in linha) comComposer += nome
                    }
                }
            }
            if (comComposer.isEmpty() && usadas.any { it.startsWith("androidx.compose.runtime/Composer.") }) {
                throw GradleException("kmplib $modulo: nenhuma função @Composable achada nas ${lidas.size} dependências; a conferência não vale")
            }
            val quebradas = usadas.filter { it !in conhecidas && it.substringBefore('|') in comComposer }.sorted()
            laudo.writeText("dependencias=${lidas.size} composables=${comComposer.size} quebradas=${quebradas.size}\n" + quebradas.joinToString("\n"))
            logger.lifecycle("assinaturas iOS $modulo: ${lidas.size} dependências, ${comComposer.size} funções @Composable usadas, ${quebradas.size} quebradas")
            if (quebradas.isNotEmpty()) {
                throw GradleException(
                    "kmplib $modulo: o app fecharia no iPhone (IrLinkageError). Função @Composable sem o Composer:\n" +
                        quebradas.joinToString("\n") { "  $it" } +
                        "\nTroque a lambda da interface por `object : Interface { @Composable override fun … }`.",
                )
            }
        }
    }
    tasks.matching { it.name == "check" }.configureEach { dependsOn(verificarAssinaturasIos) }
    tasks.matching { it.name.startsWith("publish") }.configureEach { dependsOn(verificarAssinaturasIos) }
}
