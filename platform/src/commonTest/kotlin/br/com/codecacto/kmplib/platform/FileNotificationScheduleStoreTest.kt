package br.com.codecacto.kmplib.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FileNotificationScheduleStoreTest {

    private class FakeFile(var text: String? = null) : ScheduleRegistryFile {
        var full = false
        var locked = false
        var onWrite: () -> Unit = {}
        override fun read(): ScheduleFileContent = when {
            text == null -> ScheduleFileContent.Missing
            locked -> ScheduleFileContent.Locked
            else -> ScheduleFileContent.Text(text!!)
        }
        override fun write(text: String): Boolean {
            if (full || locked) return false
            this.text = text
            onWrite()
            return true
        }
        override fun delete(): Boolean {
            text = null
            return true
        }
    }

    private class FakePreferences(
        override var legacyItems: String? = null,
        override var unreadable: Boolean = false,
    ) : ScheduleRegistryPreferences

    private object SemTrava : ScheduleRegistryLock {
        override fun <T> withLock(block: () -> T): T = block()
    }

    private val file = FakeFile()
    private val prefs = FakePreferences()
    private fun store() = FileNotificationScheduleStore(file, prefs, SemTrava)

    private fun item(id: Int, at: Long = id * 1_000L) = ScheduledNotification(
        id = id, title = "Remédio $id", body = "", kind = NotificationScheduleKind.ONE_SHOT, triggerAtMillis = at,
    )

    private fun json(vararg ids: Int) = notificationScheduleJson.encodeToString(ids.map { item(it) })
    private fun NotificationScheduleStore.ids() = all().map { it.id }.toSet()

    @Test
    fun `a primeira leitura migra tudo e limpa o lugar antigo`() {
        prefs.legacyItems = json(1, 2, 3)
        assertEquals(setOf(1, 2, 3), store().ids())
        assertNull(prefs.legacyItems)
        assertEquals(setOf(1, 2, 3), store().ids(), "agora lê do arquivo")
        assertFalse(store().wasUnreadable)
    }

    @Test
    fun `agendar antes de qualquer leitura preserva os antigos`() {
        prefs.legacyItems = json(1, 2)
        store().put(item(9))
        assertEquals(setOf(1, 2, 9), store().ids())
        assertNull(prefs.legacyItems)
    }

    @Test
    fun `o antigo so sai depois de o arquivo existir`() {
        prefs.legacyItems = json(1)
        var antigoDuranteAGravacao: String? = null
        file.onWrite = { antigoDuranteAGravacao = prefs.legacyItems }
        store().all()
        assertEquals(json(1), antigoDuranteAGravacao)
    }

    @Test
    fun `sem poder gravar o arquivo o antigo continua valendo e migra depois`() {
        prefs.legacyItems = json(1, 2)
        file.full = true
        assertEquals(setOf(1, 2), store().ids())
        store().put(item(3))
        store().remove(1)
        assertEquals(setOf(2, 3), store().ids())
        assertNull(file.text)

        file.full = false
        assertEquals(setOf(2, 3), store().ids())
        assertNull(prefs.legacyItems)
        assertEquals(setOf(2, 3), store().ids())
    }

    @Test
    fun `app fechado entre a copia e a limpeza fica com o arquivo`() {
        file.text = json(1, 2)
        prefs.legacyItems = json(1)
        assertEquals(setOf(1, 2), store().ids())
        assertNull(prefs.legacyItems)
    }

    @Test
    fun `arquivo trancado nao e vazio e nao e sobrescrito`() {
        file.text = json(1, 2)
        file.locked = true
        val s = store()
        assertTrue(s.all().isEmpty())
        assertTrue(s.wasUnreadable)
        assertNull(s.armedIds())
        s.put(item(3))
        s.remove(1)
        file.locked = false
        assertEquals(setOf(1, 2), s.ids())
        assertFalse(s.wasUnreadable)
    }

    @Test
    fun `falha ao gravar por cima mantem o que ja estava guardado`() {
        file.text = json(1)
        file.full = true
        store().put(item(2))
        assertEquals(setOf(1), store().ids())
        assertNull(prefs.legacyItems)
    }

    @Test
    fun `antigo ilegivel deixa a marca e nao sobra conteudo`() {
        prefs.legacyItems = "{quebrado"
        val s = store()
        assertTrue(s.all().isEmpty())
        assertTrue(s.wasUnreadable)
        assertNull(prefs.legacyItems)
        assertNull(file.text)
        s.put(item(1))
        assertTrue(store().wasUnreadable, "a marca fica até o app reconhecer")
        s.acknowledgeUnreadable()
        assertFalse(store().wasUnreadable)
        assertEquals(setOf(1), store().ids())
    }

    @Test
    fun `cancelar tudo limpa o arquivo o antigo e a marca`() {
        file.text = json(1)
        prefs.legacyItems = json(1)
        prefs.unreadable = true
        store().clear()
        assertNull(file.text)
        assertNull(prefs.legacyItems)
        assertFalse(store().wasUnreadable)
        assertTrue(store().all().isEmpty())
    }

    @Test
    fun `remover o que nao existe nao grava`() {
        file.text = json(1)
        var gravou = false
        file.onWrite = { gravou = true }
        store().remove(7)
        assertFalse(gravou)
        store().remove(1)
        assertTrue(gravou)
        assertTrue(store().all().isEmpty())
    }
}
