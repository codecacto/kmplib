package br.com.codecacto.kmplib.platform

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.NSURLIsExcludedFromBackupKey
import platform.Foundation.NSUUID
import platform.Foundation.NSUserDefaults
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalForeignApi::class)
class IosNotificationScheduleStoreTest {

    private val nome = "kmplib-teste-${NSUUID().UUIDString}"
    private val pasta = NSTemporaryDirectory().trimEnd('/') + "/" + nome
    private val defaults = NSUserDefaults(suiteName = nome)

    private val memory = ScheduleRegistryMemory()

    private fun store() = FileNotificationScheduleStore(
        IosScheduleRegistryFile(pasta),
        IosScheduleRegistryPreferences(defaults),
        IosScheduleRegistryLock,
        memory,
    )

    private fun item(id: Int) = ScheduledNotification(
        id = id, title = "Remédio às 8h", body = "", kind = NotificationScheduleKind.ONE_SHOT, triggerAtMillis = id * 1_000L,
    )

    @AfterTest
    fun limpar() {
        NSFileManager.defaultManager.removeItemAtPath(pasta, null)
        defaults.removePersistentDomainForName(nome)
    }

    @Test
    fun lembretesDoNSUserDefaults_vaoParaOArquivo_eSaemDeLa() {
        defaults.setObject(notificationScheduleJson.encodeToString(listOf(item(1), item(2))), "kmplib_scheduled_notifications")
        assertEquals(listOf(1, 2), store().all().map { it.id })
        assertNull(defaults.stringForKey("kmplib_scheduled_notifications"))
        store().put(item(3))
        assertEquals(listOf(item(1), item(2), item(3)), store().all())
    }

    @Test
    fun aPasta_ficaForaDaCopiaDeSeguranca() {
        store().put(item(1))
        val url = NSURL.fileURLWithPath(pasta, isDirectory = true)
        val valores = assertNotNull(url.resourceValuesForKeys(listOf(NSURLIsExcludedFromBackupKey), null))
        assertEquals(true, valores[NSURLIsExcludedFromBackupKey])
    }

    @Test
    fun pendencias_ficamSoComOsIds() {
        val prefs = IosScheduleRegistryPreferences(defaults)
        prefs.pendingCancelled = setOf(3, 1)
        prefs.pendingChanged = setOf(2)
        prefs.pendingDiscard = true
        val relidas = IosScheduleRegistryPreferences(defaults)
        assertEquals(setOf(1, 3), relidas.pendingCancelled)
        assertEquals(setOf(2), relidas.pendingChanged)
        assertTrue(relidas.pendingDiscard)
        prefs.pendingCancelled = emptySet()
        assertNull(defaults.stringForKey(IosScheduleRegistryPreferences.KEY_CANCELLED))
    }

    @Test
    fun limpar_apagaOArquivo() {
        val s = store()
        s.put(item(1))
        s.clear()
        assertTrue(s.all().isEmpty())
        assertEquals(false, NSFileManager.defaultManager.fileExistsAtPath("$pasta/schedule.json"))
    }
}
