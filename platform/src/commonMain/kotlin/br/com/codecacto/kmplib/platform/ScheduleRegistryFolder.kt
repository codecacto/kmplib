package br.com.codecacto.kmplib.platform

/**
 * A pasta do registro de lembretes (2.404.0). A marca de "fora da cópia de segurança" mora na pasta: a gravação
 * atômica troca o arquivo, e a marca posta nele se perderia.
 *
 * Sem a marca, nada se grava: título de lembrete pode ser dado de saúde. A marcação é tentada de novo a cada
 * leitura e gravação, e o lembrete, que já está no sistema, fica como pendência do [FileNotificationScheduleStore].
 */
internal class ScheduleRegistryFolder(
    private val exists: () -> Boolean,
    private val create: () -> Boolean,
    private val excludeFromBackup: () -> Boolean,
) {
    private var excluded = false

    /** `true` = a pasta existe e está fora da cópia de segurança. */
    fun prepareForWriting(): Boolean {
        if (!exists()) {
            excluded = false // pasta nova não herda a marca da que foi apagada
            if (!create()) return false
        }
        return keepOutOfBackup()
    }

    fun keepOutOfBackup(): Boolean {
        if (!excluded) excluded = excludeFromBackup()
        return excluded
    }
}
