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
        var undeletable = false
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
            if (undeletable) return false
            text = null
            return true
        }
    }

    private class FakePreferences(
        override var legacyItems: String? = null,
        override var unreadable: Boolean = false,
        override var pendingCancelled: Set<Int> = emptySet(),
        override var pendingChanged: Set<Int> = emptySet(),
        override var pendingDiscard: Boolean = false,
    ) : ScheduleRegistryPreferences

    private object SemTrava : ScheduleRegistryLock {
        override fun <T> withLock(block: () -> T): T = block()
    }

    private val file = FakeFile()
    private val prefs = FakePreferences()
    private var memory = ScheduleRegistryMemory()
    private fun store() = FileNotificationScheduleStore(file, prefs, SemTrava, memory)

    private fun reabrirApp() {
        memory = ScheduleRegistryMemory()
    }

    /** O que o iPhone tem agendado, mexido na mesma ordem do `IosNotificationScheduler`. */
    private val sistema = mutableMapOf<Int, ScheduledNotification>()

    private fun refresh() {
        val r = store().reconcile(AGORA) ?: return
        (r.expiredIds + r.deferredIds).forEach { sistema.remove(it) }
        r.register.forEach { sistema[it.id] = it }
    }

    private fun agendar(item: ScheduledNotification): Boolean {
        sistema[item.id] = item
        return store().save(item)
    }

    private fun cancelar(id: Int): Boolean {
        sistema.remove(id)
        return store().delete(id).also { refresh() }
    }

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
    fun `cancelar com disco cheio nao volta no refresh nem ao reabrir`() {
        assertTrue(agendar(item(1)))
        assertTrue(agendar(item(2)))
        file.full = true

        assertFalse(cancelar(1))
        assertEquals(setOf(2), sistema.keys)
        assertEquals(setOf(2), store().ids())

        reabrirApp()
        refresh()
        assertEquals(setOf(2), sistema.keys)
        assertEquals(setOf(1), prefs.pendingCancelled, "em disco, só o id")

        file.full = false
        assertEquals(setOf(2), store().ids())
        assertTrue(prefs.pendingCancelled.isEmpty())
        reabrirApp()
        refresh()
        assertEquals(setOf(2), sistema.keys)
    }

    @Test
    fun `alterar com disco cheio nao volta ao antigo no refresh nem ao reabrir`() {
        agendar(item(1))
        agendar(item(2))
        file.full = true
        val novo = item(1, at = 9_000L)

        assertFalse(agendar(novo))
        refresh()
        assertEquals(novo, sistema[1])
        assertEquals(novo, store().get(1))
        assertNull(prefs.legacyItems, "título e hora não voltam para a cópia de segurança")

        reabrirApp()
        refresh()
        assertEquals(novo, sistema[1], "quem tem a versão certa é o sistema")
        assertNull(store().get(1))
        assertEquals(setOf(1), store().onlyInSystem)
        assertNull(store().armedIds())

        file.full = false
        refresh()
        assertEquals(novo, sistema[1])
        assertEquals(setOf(1), store().onlyInSystem)
        assertTrue(agendar(novo))
        assertTrue(store().onlyInSystem.isEmpty())
        assertEquals(setOf(1, 2), store().ids())
    }

    @Test
    fun `cancelar o que so o sistema conhece nao traz a versao antiga`() {
        agendar(item(1))
        file.full = true
        agendar(item(1, at = 9_000L))
        reabrirApp()
        assertFalse(cancelar(1))
        assertTrue(sistema.isEmpty())
        assertTrue(store().ids().isEmpty())
        file.full = false
        refresh()
        assertTrue(sistema.isEmpty())
    }

    @Test
    fun `alteracao pendente entra no arquivo assim que da para gravar`() {
        agendar(item(1))
        file.full = true
        agendar(item(1, at = 9_000L))
        file.full = false
        refresh()
        reabrirApp()
        assertEquals(item(1, at = 9_000L), store().get(1))
        assertTrue(prefs.pendingChanged.isEmpty())
    }

    @Test
    fun `cancelar e alterar com o arquivo trancado valem depois do desbloqueio`() {
        listOf(1, 2, 3).forEach { agendar(item(it)) }
        file.locked = true
        val novo = item(2, at = 9_000L)

        assertFalse(cancelar(1))
        assertFalse(agendar(novo))
        refresh()
        assertEquals(mapOf(2 to novo, 3 to item(3)), sistema.toMap(), "trancado, o sistema fica como está")
        assertEquals(listOf(novo), store().all())

        file.locked = false
        refresh()
        assertEquals(mapOf(2 to novo, 3 to item(3)), sistema.toMap())
        assertEquals(setOf(2, 3), store().ids())
        reabrirApp()
        assertEquals(novo, store().get(2))
        assertEquals(setOf(2, 3), store().ids())
    }

    @Test
    fun `trancado e fechado antes do desbloqueio nao volta ao antigo`() {
        listOf(1, 2, 3).forEach { agendar(item(it)) }
        file.locked = true
        val novo = item(2, at = 9_000L)
        cancelar(1)
        agendar(novo)

        reabrirApp()
        file.locked = false
        refresh()
        assertEquals(mapOf(2 to novo, 3 to item(3)), sistema.toMap())
    }

    @Test
    fun `trancado nao e ilegivel nem vazio`() {
        file.text = json(1, 2)
        file.locked = true
        assertTrue(store().isLocked)
        assertFalse(store().wasUnreadable)
        assertNull(store().armedIds())
        assertNull(store().reconcile(AGORA))

        file.locked = false
        assertFalse(store().isLocked)
        assertEquals(setOf(1, 2), store().ids())
    }

    @Test
    fun `a ultima ordem para o mesmo lembrete e a que vale`() {
        agendar(item(1))
        file.full = true
        cancelar(1)
        agendar(item(1, at = 9_000L))
        assertEquals(setOf(1), store().ids())
        cancelar(1)
        assertTrue(store().ids().isEmpty())
        reabrirApp()
        assertTrue(store().ids().isEmpty())
    }

    @Test
    fun `cancelar tudo sem poder apagar nao traz nada de volta`() {
        listOf(1, 2).forEach { agendar(item(it)) }
        file.full = true
        file.undeletable = true
        sistema.clear()
        store().clear()
        reabrirApp()
        refresh()
        assertTrue(sistema.isEmpty())

        file.full = false
        assertTrue(store().save(item(3)))
        reabrirApp()
        assertEquals(setOf(3), store().ids())
        assertFalse(prefs.pendingDiscard)
    }

    @Test
    fun `cancelar tudo apaga o antigo antes do arquivo`() {
        file.text = json(1)
        file.undeletable = true
        prefs.legacyItems = json(1)
        var antigo: String? = "não gravou"
        file.onWrite = { antigo = prefs.legacyItems }
        store().clear()
        assertNull(antigo)
    }

    @Test
    fun `refresh com disco cheio nao cria pendencia`() {
        file.text = json(1, 2)
        file.full = true
        val r = store().reconcile(1_500L)!!
        assertEquals(listOf(1), r.expiredIds)
        assertEquals(listOf(2), r.register.map { it.id })
        assertTrue(prefs.pendingCancelled.isEmpty() && prefs.pendingChanged.isEmpty())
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

    private companion object {
        const val AGORA = 0L
    }
}
