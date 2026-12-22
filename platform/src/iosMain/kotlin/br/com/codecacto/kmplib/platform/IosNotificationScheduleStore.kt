package br.com.codecacto.kmplib.platform

import br.com.codecacto.kmplib.core.util.AppLogger
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSNumber
import platform.Foundation.NSRecursiveLock
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.memcpy

/**
 * Registro persistente dos agendamentos no iOS, em arquivo no `Application Support`, **fora da cópia de
 * segurança** (2.404.0). Até a 2.403.0 ficava no `NSUserDefaults`, que o iCloud e o Finder copiam: a
 * migração e as regras estão em [FileNotificationScheduleStore].
 *
 * ### Por que o iOS também precisa de registro, se o sistema já persiste
 * O `UNUserNotificationCenter` **de fato** guarda as notificações agendadas e as mantém através de
 * reboot — nesse ponto o iOS não tem o problema do Android. O registro existe por outro motivo: o
 * **teto de 64 notificações pendentes por app**. Passando disso, o iOS simplesmente **descarta os
 * pedidos excedentes, sem erro**. Um protocolo de 26 dias com dose de 12/12h pede 52 disparos só de
 * dose, mais os avisos de aproximação — encosta no teto com facilidade.
 *
 * Com o espelho, a lib registra no sistema só a janela dos próximos disparos
 * ([NotificationRescheduling.IOS_PENDING_LIMIT]) e reabastece a fila quando o app abre.
 *
 * Aparelho restaurado de cópia volta sem lembretes: o app os refaz a partir dos dados dele.
 */
internal fun iosNotificationScheduleStore(): NotificationScheduleStore = FileNotificationScheduleStore(
    file = IosScheduleRegistryFile(),
    preferences = IosScheduleRegistryPreferences(),
    lock = IosScheduleRegistryLock,
)

/** Um para o processo: cada `getNotificationScheduler()` cria um registro novo sobre o mesmo arquivo. */
internal object IosScheduleRegistryLock : ScheduleRegistryLock {
    private val nsLock = NSRecursiveLock()

    override fun <T> withLock(block: () -> T): T {
        nsLock.lock()
        try {
            return block()
        } finally {
            nsLock.unlock()
        }
    }
}

/** As chaves de sempre no `NSUserDefaults`: os lembretes (só para migrar) e a marca de ilegível. */
internal class IosScheduleRegistryPreferences(
    private val defaults: NSUserDefaults = NSUserDefaults.standardUserDefaults,
) : ScheduleRegistryPreferences {

    override var legacyItems: String?
        get() = defaults.stringForKey(KEY_ITEMS)
        set(value) {
            if (value == null) defaults.removeObjectForKey(KEY_ITEMS) else defaults.setObject(value, KEY_ITEMS)
        }

    override var unreadable: Boolean
        get() = defaults.boolForKey(KEY_UNREADABLE)
        set(value) {
            if (value) defaults.setBool(true, KEY_UNREADABLE) else defaults.removeObjectForKey(KEY_UNREADABLE)
        }

    internal companion object {
        const val KEY_ITEMS = "kmplib_scheduled_notifications"
        const val KEY_UNREADABLE = "kmplib_scheduled_notifications_unreadable"
    }
}

/**
 * `<Application Support>/kmplib-notifications/schedule.json`. A exclusão do backup é marcada no
 * **diretório**: a gravação atômica troca o arquivo, e a marca posta nele se perderia.
 *
 * A proteção é a padrão do iOS para arquivo de app (abre depois do primeiro desbloqueio).
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class IosScheduleRegistryFile(private val directory: String? = defaultDirectory()) : ScheduleRegistryFile {

    private val fileManager = NSFileManager.defaultManager
    private val path: String? = directory?.let { "$it/schedule.json" }
    private var excludedFromBackup = false

    override fun read(): ScheduleFileContent {
        val path = path ?: return ScheduleFileContent.Missing
        if (!fileManager.fileExistsAtPath(path)) return ScheduleFileContent.Missing
        excludeFromBackup()
        val data = NSData.dataWithContentsOfFile(path) ?: return ScheduleFileContent.Locked
        val bytes = ByteArray(data.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        return ScheduleFileContent.Text(bytes.decodeToString())
    }

    override fun write(text: String): Boolean {
        val path = path ?: return false
        if (!ensureDirectory()) return false
        val bytes = text.encodeToByteArray()
        if (bytes.isEmpty()) return false
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        // `atomically = true` grava num temporário e renomeia: processo morto no meio não trunca o registro.
        return data.writeToFile(path, atomically = true)
    }

    override fun delete(): Boolean {
        val path = path ?: return true
        return !fileManager.fileExistsAtPath(path) || fileManager.removeItemAtPath(path, null)
    }

    private fun ensureDirectory(): Boolean {
        val dir = directory ?: return false
        val pronto = fileManager.fileExistsAtPath(dir) || fileManager.createDirectoryAtPath(
            path = dir,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        if (pronto) excludeFromBackup()
        return pronto
    }

    /** Uma vez por instância, e de novo se falhar. */
    private fun excludeFromBackup() {
        val dir = directory ?: return
        if (excludedFromBackup) return
        excludedFromBackup = NSURL.fileURLWithPath(dir, isDirectory = true)
            .setResourceValue(NSNumber(bool = true), NSURLIsExcludedFromBackupKey, null)
        if (!excludedFromBackup) AppLogger.e(TAG, "não foi possível tirar os lembretes da cópia de segurança")
    }

    private companion object {
        const val TAG = "NotificationStore"

        fun defaultDirectory(): String? =
            (NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
                .firstOrNull() as? String)?.let { "$it/kmplib-notifications" }
    }
}
