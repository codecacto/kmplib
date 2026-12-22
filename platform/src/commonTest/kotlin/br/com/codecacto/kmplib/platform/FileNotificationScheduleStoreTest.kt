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
        override var generation: Int = 0,
        override var lost: Set<Int> = emptySet(),
    ) : ScheduleRegistryPreferences {
        fun copia() = FakePreferences(legacyItems, unreadable, pendingCancelled, pendingChanged, generation, lost)
        fun restaurar(de: FakePreferences) {
            legacyItems = de.legacyItems
            unreadable = de.unreadable
            pendingCancelled = de.pendingCancelled
            pendingChanged = de.pendingChanged
            generation = de.generation
            lost = de.lost
        }
    }

    private object SemTrava : ScheduleRegistryLock {
        override fun <T> withLock(block: () -> T): T = block()
    }

    /** A pasta de verdade por cima do arquivo falso: só grava se a marca de fora do backup pegar. */
    private class FileInFolder(private val inner: FakeFile) : ScheduleRegistryFile {
        var existe = false
        var marca = true
        var tentativas = 0
        private val pasta = ScheduleRegistryFolder({ existe }, { existe = true; true }, { tentativas++; marca })
        override fun read() = inner.read().also { if (it !is ScheduleFileContent.Missing) pasta.keepOutOfBackup() }
        override fun write(text: String) = pasta.prepareForWriting() && inner.write(text)
        override fun delete() = inner.delete()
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
    fun `sem a marca de fora do backup nenhum texto e gravado e o lembrete fica`() {
        val naPasta = FileInFolder(file)
        fun store() = FileNotificationScheduleStore(naPasta, prefs, SemTrava, memory)
        naPasta.marca = false
        assertFalse(store().save(item(1)))
        assertNull(file.text)
        assertEquals(setOf(1), store().ids(), "segue valendo neste processo")
        assertTrue(naPasta.tentativas >= 2, "tenta marcar de novo")

        naPasta.marca = true
        assertEquals(setOf(1), store().ids())
        assertTrue("Remédio 1" in file.text.orEmpty(), "a pendencia entra assim que a marca pega")
        val depoisDeMarcar = naPasta.tentativas
        store().save(item(2))
        assertEquals(depoisDeMarcar, naPasta.tentativas)

        naPasta.existe = false // a pasta foi apagada e nasce outra, sem a marca
        naPasta.marca = false
        assertFalse(store().save(item(3)))
        assertFalse("Remédio 3" in file.text.orEmpty())
        assertEquals(setOf(1, 2, 3), store().ids())
    }

    @Test
    fun `lembrete novo nao vai para o lugar antigo quando o arquivo nao grava`() {
        prefs.legacyItems = json(1)
        file.full = true
        assertFalse(agendar(item(2)))
        assertFalse("Remédio 2" in prefs.legacyItems.orEmpty(), "o lugar antigo entra na copia de seguranca")
        assertEquals(setOf(1, 2), store().ids())
        file.full = false
        assertEquals(setOf(1, 2), store().ids())
        assertNull(prefs.legacyItems)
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
    }

    @Test
    fun `fechar logo depois de gravar nao perde o novo nem traz o antigo`() {
        listOf(1, 2).forEach { agendar(item(it)) }
        file.undeletable = true
        file.full = true
        store().clear()
        file.full = false
        // Nada do que viria depois da gravação acontece: só o arquivo e o que já estava nas preferências ficam.
        var retrato: FakePreferences? = null
        file.onWrite = { retrato = prefs.copia() }
        store().save(item(3))
        reabrirApp()
        prefs.restaurar(retrato!!)
        assertEquals(setOf(3), store().ids())
    }

    @Test
    fun `fechar logo antes de gravar nao traz o antigo`() {
        listOf(1, 2).forEach { agendar(item(it)) }
        file.undeletable = true
        file.full = true
        store().clear()
        assertFalse(store().save(item(3)))
        reabrirApp()
        assertTrue(store().ids().isEmpty())
        file.full = false
        refresh()
        assertTrue(store().ids().isEmpty())
    }

    @Test
    fun `cancelar tudo trancado vale depois do desbloqueio`() {
        listOf(1, 2).forEach { agendar(item(it)) }
        file.locked = true
        file.undeletable = true
        sistema.clear()
        store().clear()
        assertFalse(agendar(item(3)))
        file.locked = false
        refresh()
        assertEquals(setOf(3), store().ids())
        assertEquals(setOf(3), sistema.keys)
    }

    @Test
    fun `preferencias apagadas nao deixam o cancelar tudo sem efeito`() {
        repeat(3) { store().clear() }
        agendar(item(1))
        prefs.restaurar(FakePreferences())
        assertEquals(setOf(1), store().ids())
        file.undeletable = true
        file.full = true
        store().clear()
        assertTrue(store().ids().isEmpty())
    }

    @Test
    fun `backup restaurado com ids velhos nas marcas nao atinge lembrete novo`() {
        // O aparelho novo tem as marcas da cópia e nenhum arquivo.
        prefs.restaurar(FakePreferences(pendingCancelled = setOf(1, 2), pendingChanged = setOf(3, 4), generation = 7))
        refresh()
        assertTrue(store().onlyInSystem.isEmpty())
        assertEquals(emptySet(), store().armedIds())
        listOf(1, 3, 5).forEach { assertTrue(agendar(item(it))) }
        reabrirApp()
        refresh()
        assertEquals(setOf(1, 3, 5), store().ids())
        assertEquals(setOf(1, 3, 5), sistema.keys)
        assertTrue(prefs.pendingCancelled.isEmpty() && prefs.pendingChanged.isEmpty())
    }

    @Test
    fun `enquanto nao da para gravar o app sabe que o registro esta incompleto mesmo reaberto`() {
        val adiar = listOf(NotificationAction(id = "adiar", title = "Adiar"))
        assertFalse(store().hasUnsaved)
        file.full = true
        agendar(item(1).copy(actions = adiar))
        assertTrue(store().hasUnsaved)

        reabrirApp()
        refresh()
        assertEquals(setOf(1), sistema.keys)
        assertTrue(store().hasUnsaved, "o lembrete toca e nao esta na lista")
        assertTrue(store().keepsRegisteredCategories, "os botoes dele ficam")

        assertFalse(agendar(item(2)))
        assertEquals(setOf(2), store().ids())
        file.full = false
        assertTrue(agendar(item(1)))
        assertFalse(store().hasUnsaved)
        reabrirApp()
        assertEquals(setOf(1, 2), store().ids())
    }

    @Test
    fun `aviso de lembrete perdido sai ao refazer ou cancelar ou reconhecer`() {
        prefs.restaurar(FakePreferences(pendingChanged = setOf(1, 2, 3)))
        assertTrue(store().hasUnsaved)
        assertTrue(agendar(item(1)))
        assertTrue(cancelar(2))
        reabrirApp()
        assertTrue(store().hasUnsaved, "falta o 3")
        store().acknowledgeUnreadable()
        assertFalse(store().hasUnsaved)
        assertEquals(setOf(1), store().ids())
    }

    /** Alterado com o disco cheio e o app fechado depois: só o sistema tem a versão nova; o arquivo tem a antiga. */
    private fun deixarSoNoSistema(id: Int) {
        listOf(id, 9).forEach { agendar(item(it)) }
        file.full = true
        assertFalse(agendar(item(id, at = 500L)))
        reabrirApp()
    }

    @Test
    fun `reconhecer com arquivo existente encerra o aviso do lembrete unico ja vencido`() {
        deixarSoNoSistema(1)
        file.full = false
        assertTrue(store().hasUnsaved)
        // O disparo único já passou: ninguém vai regravar nem cancelar este id.
        store().reconcile(2_000L)
        assertTrue(store().hasUnsaved)
        store().acknowledgeUnreadable()
        assertFalse(store().hasUnsaved, "o aviso nunca sairia")
        assertTrue(store().onlyInSystem.isEmpty())
        assertFalse(store().keepsRegisteredCategories)
        assertEquals(setOf(9), store().armedIds())
        reabrirApp()
        assertFalse(store().hasUnsaved)
        assertEquals(setOf(9), store().ids())
        assertFalse("Remédio 1" in file.text.orEmpty())
        assertTrue(agendar(item(1)), "o id volta a servir")
        assertEquals(setOf(1, 9), store().ids())
    }

    @Test
    fun `reconhecer com o disco cheio ou trancado nao traz a versao antiga de volta`() {
        for (trancado in listOf(false, true)) {
            store().clear()
            file.full = false
            deixarSoNoSistema(1)
            file.locked = trancado
            store().acknowledgeUnreadable()
            assertFalse(store().hasUnsaved, "trancado=$trancado")
            reabrirApp()
            file.locked = false
            assertEquals(setOf(9), store().ids(), "trancado=$trancado")
            file.full = false
            assertEquals(setOf(9), store().ids())
            reabrirApp()
            assertEquals(setOf(9), store().ids())
            assertFalse("Remédio 1" in file.text.orEmpty())
        }
    }

    @Test
    fun `reconhecer nao mexe no que este processo ainda vai gravar`() {
        agendar(item(9))
        file.full = true
        assertFalse(agendar(item(2)))
        store().acknowledgeUnreadable()
        assertTrue(store().hasUnsaved, "continua por gravar")
        assertEquals(setOf(2, 9), store().ids())
        file.full = false
        assertEquals(setOf(2, 9), store().ids())
        assertFalse(store().hasUnsaved)
    }

    @Test
    fun `backup restaurado com a primeira gravacao falhando guarda so o que e deste processo`() {
        prefs.restaurar(FakePreferences(pendingCancelled = setOf(1), pendingChanged = setOf(3), generation = 7))
        file.full = true
        assertFalse(agendar(item(1)))
        assertFalse(agendar(item(5)))
        assertEquals(setOf(1, 5), store().ids())
        file.full = false
        refresh()
        reabrirApp()
        assertEquals(setOf(1, 5), store().ids())
        assertTrue(store().onlyInSystem.isEmpty())
    }

    @Test
    fun `a janela desconta os que so o sistema conhece`() {
        val limite = NotificationRescheduling.IOS_PENDING_LIMIT
        (1..limite).forEach { agendar(item(it)) }
        file.full = true
        agendar(item(1, at = 9_000L))
        agendar(item(2, at = 9_500L))
        reabrirApp()
        file.full = false
        assertEquals(setOf(1, 2), store().onlyInSystem)
        assertEquals(limite - 2, store().reconcile(AGORA)!!.register.size)
        store().save(item(limite + 1))
        assertEquals(listOf(limite + 1), store().deferredIds(AGORA))
        assertFalse(store().fitsInWindow(limite + 1, AGORA))
        assertTrue(store().fitsInWindow(limite, AGORA))
    }

    @Test
    fun `lembrete com botoes criado com o registro trancado soma os botoes aos do sistema`() {
        val adiar = listOf(NotificationAction(id = "adiar", title = "Adiar"))
        val tomar = listOf(NotificationAction(id = "tomar", title = "Tomei"))
        agendar(item(1).copy(actions = adiar))
        assertFalse(store().keepsRegisteredCategories, "o espelho sabe de todos e troca o conjunto")
        assertEquals(listOf(adiar), store().actionSets())

        file.locked = true
        agendar(item(2).copy(actions = tomar))
        assertEquals(listOf(tomar), store().actionSets(), "o do lembrete novo é registrado")
        assertTrue(store().keepsRegisteredCategories, "e o do antigo não sai do sistema")

        file.locked = false
        assertFalse(store().keepsRegisteredCategories)
        assertEquals(setOf(adiar, tomar), store().actionSets().toSet())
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
