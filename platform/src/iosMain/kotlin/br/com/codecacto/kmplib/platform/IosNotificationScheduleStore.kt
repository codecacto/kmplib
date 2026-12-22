package br.com.codecacto.kmplib.platform

import br.com.codecacto.kmplib.core.util.AppLogger
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSApplicationSupportDirectory
import platform.Foundation.NSData
import platform.Foundation.NSDataWritingAtomic
import platform.Foundation.NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication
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
 * Aparelho restaurado de cópia volta sem lembretes: o app os refaz a partir dos dados dele. E
 * `AppPreferences.clear()` não os apaga mais: "apagar meus dados" chama `cancelAllNotifications()`.
 */
internal fun iosNotificationScheduleStore(): FileNotificationScheduleStore = FileNotificationScheduleStore(
    file = IosScheduleRegistryFile(),
    preferences = IosScheduleRegistryPreferences(),
    lock = IosScheduleRegistryLock,
    memory = iosScheduleRegistryMemory,
)

/** Do processo, como a trava: a pendência de um agendador vale para o próximo. */
private val iosScheduleRegistryMemory = ScheduleRegistryMemory()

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

/** As chaves no `NSUserDefaults`: os lembretes antigos (só para migrar), as marcas e os ids pendentes. */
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
        set(value) = setFlag(KEY_UNREADABLE, value)

    override var pendingCancelled: Set<Int>
        get() = ids(KEY_CANCELLED)
        set(value) = setIds(KEY_CANCELLED, value)

    override var pendingChanged: Set<Int>
        get() = ids(KEY_CHANGED)
        set(value) = setIds(KEY_CHANGED, value)

    override var lost: Set<Int>
        get() = ids(KEY_LOST)
        set(value) = setIds(KEY_LOST, value)

    override var generation: Int
        get() = defaults.integerForKey(KEY_GENERATION).toInt()
        set(value) = defaults.setInteger(value.toLong(), KEY_GENERATION)

    private fun setFlag(key: String, value: Boolean) {
        if (value) defaults.setBool(true, key) else defaults.removeObjectForKey(key)
    }

    private fun ids(key: String): Set<Int> = decodeArmedIds(defaults.stringForKey(key)).orEmpty()

    private fun setIds(key: String, value: Set<Int>) {
        if (value.isEmpty()) defaults.removeObjectForKey(key) else defaults.setObject(encodeArmedIds(value), key)
    }

    internal companion object {
        const val KEY_ITEMS = "kmplib_scheduled_notifications"
        const val KEY_UNREADABLE = "kmplib_scheduled_notifications_unreadable"
        const val KEY_CANCELLED = "kmplib_scheduled_notifications_cancelled_ids"
        const val KEY_CHANGED = "kmplib_scheduled_notifications_changed_ids"
        const val KEY_LOST = "kmplib_scheduled_notifications_lost_ids"
        const val KEY_GENERATION = "kmplib_scheduled_notifications_generation"
    }
}

/**
 * `<Application Support>/kmplib-notifications/schedule.json`. A exclusão do backup é marcada no
 * **diretório**: a gravação atômica troca o arquivo, e a marca posta nele se perderia.
 *
 * A proteção vai declarada em cada gravação: abre depois do primeiro desbloqueio, mesmo com a tela apagada, e
 * não depende do padrão que o app escolheu nos entitlements.
 */
@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
internal class IosScheduleRegistryFile(private val directory: String? = defaultDirectory()) : ScheduleRegistryFile {

    private val fileManager = NSFileManager.defaultManager
    private val path: String? = directory?.let { "$it/schedule.json" }
    private val folder = ScheduleRegistryFolder(
        exists = { directory != null && fileManager.fileExistsAtPath(directory) },
        create = {
            directory != null && fileManager.createDirectoryAtPath(
                path = directory,
                withIntermediateDirectories = true,
                attributes = null,
                error = null,
            )
        },
        excludeFromBackup = ::markOutOfBackup,
    )

    override fun read(): ScheduleFileContent {
        val path = path ?: return ScheduleFileContent.Missing
        if (!fileManager.fileExistsAtPath(path)) return ScheduleFileContent.Missing
        folder.keepOutOfBackup()
        val data = NSData.dataWithContentsOfFile(path) ?: return ScheduleFileContent.Locked
        val bytes = ByteArray(data.length.toInt())
        if (bytes.isNotEmpty()) bytes.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        return ScheduleFileContent.Text(bytes.decodeToString())
    }

    override fun write(text: String): Boolean {
        val path = path ?: return false
        if (!folder.prepareForWriting()) return false
        val bytes = text.encodeToByteArray()
        if (bytes.isEmpty()) return false
        val data = bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        // Atômica: grava num temporário e renomeia, então processo morto no meio não trunca o registro.
        return data.writeToFile(
            path = path,
            options = NSDataWritingAtomic or NSDataWritingFileProtectionCompleteUntilFirstUserAuthentication,
            error = null,
        )
    }

    override fun delete(): Boolean {
        val path = path ?: return true
        return !fileManager.fileExistsAtPath(path) || fileManager.removeItemAtPath(path, null)
    }

    private fun markOutOfBackup(): Boolean {
        val dir = directory ?: return false
        val marcada = NSURL.fileURLWithPath(dir, isDirectory = true)
            .setResourceValue(NSNumber(bool = true), NSURLIsExcludedFromBackupKey, null)
        if (!marcada) AppLogger.e(TAG, "não foi possível tirar os lembretes da cópia de segurança")
        return marcada
    }

    private companion object {
        const val TAG = "NotificationStore"

        fun defaultDirectory(): String? =
            (NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true)
                .firstOrNull() as? String)?.let { "$it/kmplib-notifications" }
    }
}
