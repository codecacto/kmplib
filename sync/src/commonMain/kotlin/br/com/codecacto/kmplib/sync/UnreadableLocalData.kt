package br.com.codecacto.kmplib.sync

import br.com.codecacto.kmplib.core.util.AppLogger
import kotlin.concurrent.Volatile

/**
 * Aviso de **linha gravada no aparelho que não dá mais para ler** (2.403.0) — modelo que mudou sem valor
 * padrão, gravação corrompida. Antes ela sumia da lista sem ninguém saber.
 *
 * Ligue uma vez, na inicialização, ao relatório de erros. Chegam só o nome da entidade e o código: nunca o
 * conteúdo nem o id da linha, que são dado da pessoa.
 * ```kotlin
 * UnreadableLocalData.onFound = { entity, code ->
 *     crashReporter.captureMessage("$code: $entity", tags = mapOf("area" to "dados-locais"), fingerprint = listOf(code, entity))
 * }
 * ```
 * Vem uma vez por linha em cada abertura do app, na thread em que a leitura aconteceu.
 */
object UnreadableLocalData {
    const val CODE: String = "LOCAL_ROW_UNREADABLE"

    @Volatile
    var onFound: ((entity: String, code: String) -> Unit)? = null

    internal fun report(entity: String) {
        AppLogger.w("LocalRepository", "$CODE: $entity")
        // O aviso não pode derrubar a leitura que o encontrou.
        runCatching { onFound?.invoke(entity, CODE) }
    }
}
