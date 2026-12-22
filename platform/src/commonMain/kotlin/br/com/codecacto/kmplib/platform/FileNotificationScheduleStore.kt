package br.com.codecacto.kmplib.platform

import br.com.codecacto.kmplib.core.util.AppLogger

/** O que se achou ao abrir o arquivo do registro. */
internal sealed interface ScheduleFileContent {
    /** Não há arquivo. */
    data object Missing : ScheduleFileContent

    /** O arquivo existe e não abre agora (aparelho ligado e ainda não desbloqueado). Não é "vazio". */
    data object Locked : ScheduleFileContent

    data class Text(val value: String) : ScheduleFileContent
}

/** O arquivo do registro, fora da cópia de segurança do aparelho. */
internal interface ScheduleRegistryFile {
    fun read(): ScheduleFileContent

    /** Troca o conteúdo de uma vez (nunca pela metade). `false` = nada mudou. */
    fun write(text: String): Boolean

    fun delete(): Boolean
}

/** O lugar antigo do registro (até a 2.403.0, dentro da cópia de segurança) e a marca de registro ilegível. */
internal interface ScheduleRegistryPreferences {
    var legacyItems: String?
    var unreadable: Boolean
}

/** Exclusão mútua reentrante: há um agendador por chamada, e todos dividem o mesmo registro. */
internal interface ScheduleRegistryLock {
    fun <T> withLock(block: () -> T): T
}

/**
 * Registro de lembretes em **arquivo** (2.404.0). Título e hora de lembrete podem ser dado de saúde e não
 * vão para a cópia de segurança.
 *
 * ### Migração
 * Na primeira leitura sem arquivo, o conteúdo antigo é copiado para ele e **só então** apagado de lá: fechar
 * o app no meio repete a cópia, nunca perde lembrete. Se o arquivo não puder ser gravado (disco cheio), o
 * lugar antigo continua valendo até dar certo. Havendo arquivo, ele manda, e a sobra antiga é apagada.
 */
internal class FileNotificationScheduleStore(
    private val file: ScheduleRegistryFile,
    private val preferences: ScheduleRegistryPreferences,
    private val lock: ScheduleRegistryLock,
) : NotificationScheduleStore {

    /** A última leitura achou o arquivo trancado. */
    private var locked = false

    override fun all(): List<ScheduledNotification> = lock.withLock { read().orEmpty().values.toList() }

    override fun get(id: Int): ScheduledNotification? = lock.withLock { read()?.get(id) }

    override fun put(notification: ScheduledNotification) = change { it[notification.id] = notification }

    override fun remove(id: Int) = change { it.remove(id) }

    override fun clear() = lock.withLock<Unit> {
        if (!file.delete()) file.write(EMPTY)
        preferences.legacyItems = null
        preferences.unreadable = false
        locked = false
    }

    override val wasUnreadable: Boolean get() = lock.withLock { locked || preferences.unreadable }

    override fun acknowledgeUnreadable() = lock.withLock<Unit> { preferences.unreadable = false }

    private fun change(block: (MutableMap<Int, ScheduledNotification>) -> Unit) = lock.withLock<Unit> {
        val before = read()
        if (before == null) {
            // Gravar agora trocaria os lembretes que não deu para ler por uma lista só com este.
            AppLogger.e(TAG, "Registro de notificações trancado — alteração não gravada")
        } else {
            val after = before.toMutableMap().also(block)
            if (after != before) write(after)
        }
    }

    /** `null` = o arquivo existe e não abre agora. */
    private fun read(): Map<Int, ScheduledNotification>? {
        val content = file.read()
        locked = content is ScheduleFileContent.Locked
        val raw = when (content) {
            ScheduleFileContent.Locked -> return null
            ScheduleFileContent.Missing -> migrate() ?: return emptyMap()
            is ScheduleFileContent.Text -> {
                if (preferences.legacyItems != null) preferences.legacyItems = null
                content.value
            }
        }
        decodeScheduleRegistry(raw)?.let { return it }
        AppLogger.e(TAG, "Registro de notificações ilegível — descartando")
        // A marca ANTES da remoção: fechar o app no meio deixa o registro para reler, nunca some calado.
        preferences.unreadable = true
        preferences.legacyItems = null
        if (!file.delete()) file.write(EMPTY)
        return emptyMap()
    }

    private fun migrate(): String? {
        val legacy = preferences.legacyItems ?: return null
        if (file.write(legacy)) {
            preferences.legacyItems = null
        } else {
            AppLogger.e(TAG, "Registro de notificações ainda no lugar antigo — o arquivo não pôde ser gravado")
        }
        return legacy
    }

    private fun write(items: Map<Int, ScheduledNotification>) {
        val raw = notificationScheduleJson.encodeToString(items.values.sortedBy { it.triggerAtMillis })
        if (file.write(raw)) {
            preferences.legacyItems = null
            return
        }
        AppLogger.e(TAG, "Registro de notificações não pôde ser gravado em arquivo")
        // Sem arquivo ainda, o lugar antigo segura o lembrete, e a próxima leitura migra de novo. Com
        // arquivo, é ele que se lê: gravar no antigo seria perder o lembrete achando que guardou.
        if (file.read() is ScheduleFileContent.Missing) preferences.legacyItems = raw
    }

    private companion object {
        const val TAG = "NotificationStore"
        const val EMPTY = "[]"
    }
}
