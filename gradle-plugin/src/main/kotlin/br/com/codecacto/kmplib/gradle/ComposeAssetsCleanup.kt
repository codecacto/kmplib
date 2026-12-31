package br.com.codecacto.kmplib.gradle

import org.gradle.api.Action
import org.gradle.api.Project
import org.gradle.api.Task
import org.gradle.api.file.FileSystemOperations
import javax.inject.Inject

/**
 * Recurso removido do app não vai mais no pacote do Android (2.426.1).
 *
 * A `copy<Variante>ComposeResourcesToAndroidAssets` do Compose Multiplatform copia por cima da saída anterior e não
 * apaga o que saiu do `composeResources`: imagem trocada de `.png` para `.webp` ia nas DUAS versões no `.aab` da
 * máquina que já tinha compilado antes (FotuNex, 31/dez/2026: 1,2 MB a mais). Aqui a saída é esvaziada antes da
 * cópia. A tarefa copia tudo de uma vez (não é incremental por arquivo) e, sem mudança, continua `UP-TO-DATE`.
 */
internal object ComposeAssetsCleanup {
    private val TASK = Regex("copy\\w*ComposeResourcesToAndroidAssets")
    private const val APPLIED = "kmplib.composeAssetsCleanup"

    fun matches(taskName: String): Boolean = TASK.matches(taskName)

    /** Os plugins da kmplib chamam todos; vale uma vez por projeto. */
    fun apply(project: Project) {
        val extra = project.extensions.extraProperties
        if (extra.has(APPLIED)) return
        extra.set(APPLIED, true)
        val action = project.objects.newInstance(EmptyOutputs::class.java)
        project.tasks.configureEach { task -> if (matches(task.name)) task.doFirst(action) }
    }
}

/** Apaga o conteúdo da saída da tarefa e deixa a pasta de pé (o AGP a lê mesmo vazia). */
internal abstract class EmptyOutputs : Action<Task> {
    @get:Inject
    abstract val files: FileSystemOperations

    override fun execute(task: Task) {
        task.outputs.files.forEach { output ->
            files.delete { it.delete(output) }
            output.mkdirs()
        }
    }
}
