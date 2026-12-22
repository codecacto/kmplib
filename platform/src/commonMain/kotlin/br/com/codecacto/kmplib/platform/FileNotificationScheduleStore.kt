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

/**
 * O lugar antigo do registro (até a 2.403.0), as marcas e as pendências. Entra na cópia de segurança: daqui
 * para a frente só guarda **ids**, nunca título ou hora.
 */
internal interface ScheduleRegistryPreferences {
    var legacyItems: String?
    var unreadable: Boolean

    /** Cancelados que o arquivo ainda tem. */
    var pendingCancelled: Set<Int>

    /** Alterados que o arquivo não tem, ou tem na versão antiga. */
    var pendingChanged: Set<Int>

    /**
     * Pendentes de uma execução anterior, achados sem arquivo nenhum: o sistema pode tê-los, e o conteúdo se perdeu.
     * Também é o que volta numa cópia restaurada, e lá o lembrete se perdeu de fato.
     */
    var lost: Set<Int>

    /** Sobe a cada "cancelar tudo". Arquivo com número menor já foi descartado, mesmo que não dê para apagá-lo. */
    var generation: Int
}

/** As pendências deste processo, com o conteúdo que não vai para o `NSUserDefaults`. Uma só por registro. */
internal class ScheduleRegistryMemory {
    val changed = LinkedHashMap<Int, ScheduledNotification>()
    val cancelled = LinkedHashSet<Int>()
}

/** O que o sistema deve ter depois de reconciliar. */
internal class ScheduleRefresh(
    val expiredIds: List<Int>,
    val register: List<ScheduledNotification>,
    val deferredIds: List<Int>,
)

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
 *
 * ### Quando não grava (disco cheio, aparelho ainda não desbloqueado)
 * [save] e [delete] devolvem `false`, e a mudança vira **pendência**: vale em toda leitura e entra no arquivo na
 * primeira gravação que der certo. O conteúdo novo fica só na memória; em disco vão os ids. Se o app fechar
 * antes, o cancelado continua cancelado, e o alterado sai da lista ([onlyInSystem]): quem tem a versão certa é
 * o sistema, e a antiga, do arquivo, não volta.
 *
 * ### Cancelar tudo quando o arquivo não pode ser apagado
 * O arquivo leva na 1ª linha a geração em que foi gravado, e [clear] sobe a geração em vez de ligar uma marca. O
 * antigo fica vencido na hora, e o novo já nasce válido: não há passo entre gravar e desligar em que fechar o app
 * perca o novo ou traga o antigo de volta.
 *
 * ### Aparelho restaurado de cópia
 * As marcas voltam na cópia, o arquivo não. Sem arquivo, só valem as pendências deste processo: id velho não
 * cancela, não esconde e não ocupa a vaga de um lembrete novo. O alterado que ficou sem conteúdo vira [hasUnsaved],
 * até o app o refazer, cancelar ou encerrar o aviso.
 */
internal class FileNotificationScheduleStore(
    private val file: ScheduleRegistryFile,
    private val preferences: ScheduleRegistryPreferences,
    private val lock: ScheduleRegistryLock,
    private val memory: ScheduleRegistryMemory,
) : NotificationScheduleStore {

    override fun all(): List<ScheduledNotification> = lock.withLock { known().values.toList() }

    override fun get(id: Int): ScheduledNotification? = lock.withLock { known()[id] }

    override fun put(notification: ScheduledNotification) {
        save(notification)
    }

    override fun remove(id: Int) {
        delete(id)
    }

    /** [put] que diz se gravou. `false` = ficou pendente. */
    fun save(notification: ScheduledNotification): Boolean = lock.withLock {
        val id = notification.id
        val before = read()
        val saved = when {
            before != null && before[id] == notification && id !in memory.changed -> true
            before != null && persist(before + (id to notification)) -> {
                settle()
                preferences.pendingChanged -= id
                true
            }
            else -> {
                memory.cancelled -= id
                memory.changed[id] = notification
                preferences.pendingChanged += id
                preferences.pendingCancelled -= id
                false
            }
        }
        if (saved) preferences.lost -= id
        saved
    }

    /** [remove] que diz se gravou. `false` = ficou pendente. */
    fun delete(id: Int): Boolean = lock.withLock {
        val before = read()
        preferences.lost -= id
        when {
            // Alterado e ainda por gravar, o arquivo pode ter a versão antiga: não basta não estar em `before`.
            before != null && id !in before && id !in cancelledIds() && id !in preferences.pendingChanged -> true
            before != null && persist(before - id) -> {
                settle()
                preferences.pendingChanged -= id
                true
            }
            else -> {
                memory.changed -= id
                memory.cancelled += id
                preferences.pendingCancelled += id
                preferences.pendingChanged -= id
                false
            }
        }
    }

    override fun clear() = lock.withLock<Unit> {
        // O conteúdo antigo primeiro: é o que está na cópia de segurança.
        preferences.legacyItems = null
        preferences.generation += 1
        memory.changed.clear()
        memory.cancelled.clear()
        preferences.pendingChanged = emptySet()
        preferences.pendingCancelled = emptySet()
        preferences.lost = emptySet()
        preferences.unreadable = false
        discardFile()
    }

    /** O arquivo existe e não abre agora: [all] só tem o que este processo mudou. Não mexa no sistema. */
    val isLocked: Boolean get() = lock.withLock { read() == null }

    /** Os conjuntos de botões em uso, um por categoria do iOS, com os de [extra]. */
    fun actionSets(extra: List<NotificationAction> = emptyList()): List<List<NotificationAction>> =
        (all().map { it.actions } + listOf(extra)).filter { it.isNotEmpty() }.distinct()

    /**
     * As categorias já no sistema ficam, e as de [actionSets] se somam a elas: com o arquivo trancado, ou com
     * lembrete que só o sistema conhece, [actionSets] não sabe de todos os botões.
     */
    val keepsRegisteredCategories: Boolean get() = lock.withLock { isLocked || hasUnsaved }

    /** Lembretes que só o sistema conhece: foram alterados sem gravar, e o app fechou depois. */
    val onlyInSystem: Set<Int>
        get() = lock.withLock { preferences.pendingChanged - memory.changed.keys - memory.cancelled }

    /** Há lembrete que toca e que o arquivo não tem: [all] pode não estar completa depois de reabrir o app. */
    val hasUnsaved: Boolean
        get() = lock.withLock {
            read()
            memory.changed.isNotEmpty() || onlyInSystem.isNotEmpty() || preferences.lost.isNotEmpty()
        }

    override val wasUnreadable: Boolean get() = lock.withLock { preferences.unreadable }

    /**
     * O app já refez o que tinha de refazer: os de [onlyInSystem] deixam de ser pendência, inclusive o único que já
     * venceu, que ninguém vai regravar nem cancelar. A versão antiga deles sai do arquivo; não dando para gravar,
     * fica como cancelada até dar. No sistema nada é tocado.
     */
    override fun acknowledgeUnreadable() = lock.withLock<Unit> {
        read() // a leitura é que descobre os que se perderam
        val forgotten = onlyInSystem
        if (forgotten.isNotEmpty()) {
            preferences.pendingCancelled += forgotten
            preferences.pendingChanged -= forgotten
            read() // grava sem eles
        }
        preferences.unreadable = false
        preferences.lost = emptySet()
    }

    override fun armedIds(): Set<Int>? = lock.withLock {
        read()?.keys?.toSet()?.takeUnless { preferences.unreadable || onlyInSystem.isNotEmpty() }
    }

    /**
     * Tira os vencidos, recalcula os recorrentes e diz o que o sistema deve ter. `null` = trancado, não mexa.
     * Falha ao gravar aqui não vira pendência: a próxima chamada refaz a mesma conta.
     */
    fun reconcile(nowMillis: Long): ScheduleRefresh? = lock.withLock {
        val before = read()
        if (before == null) {
            null
        } else {
            val plan = NotificationRescheduling.plan(stored = before.values.toList(), nowMillis = nowMillis)
            val after = before - plan.expiredIds.toSet() + plan.toSchedule.associateBy { it.id }
            if (after != before && persist(after)) settle()
            ScheduleRefresh(plan.expiredIds, window(after, nowMillis).register, deferred(after, nowMillis))
        }
    }

    /** O que passou do teto do sistema e está guardado no arquivo. O que não foi gravado fica no sistema. */
    fun deferredIds(nowMillis: Long): List<Int> = lock.withLock { read()?.let { deferred(it, nowMillis) }.orEmpty() }

    private fun deferred(items: Map<Int, ScheduledNotification>, nowMillis: Long): List<Int> =
        window(items, nowMillis).deferred.map { it.id }.filterNot { it in memory.changed }

    /** [id] cabe entre os pendentes que o iOS aceita? */
    fun fitsInWindow(id: Int, nowMillis: Long): Boolean =
        lock.withLock { window(known(), nowMillis).register.any { it.id == id } }

    /** Os que só o sistema conhece também ocupam vaga no teto dele. */
    private fun window(items: Map<Int, ScheduledNotification>, nowMillis: Long): NotificationWindow =
        NotificationRescheduling.selectWindow(
            items.values.toList(),
            nowMillis,
            limit = NotificationRescheduling.IOS_PENDING_LIMIT - onlyInSystem.size,
        )

    private fun known(): Map<Int, ScheduledNotification> = read() ?: memory.changed

    private fun cancelledIds(): Set<Int> = memory.cancelled + (preferences.pendingCancelled - memory.changed.keys)

    /** O registro com as pendências aplicadas; de passagem, tenta gravá-las. `null` = trancado. */
    private fun read(): Map<Int, ScheduledNotification>? {
        val stored = readStored() ?: return null
        val cancelled = cancelledIds()
        val changed = preferences.pendingChanged - memory.cancelled + memory.changed.keys
        if (cancelled.isEmpty() && changed.isEmpty()) return stored
        val current = stored - cancelled - changed + memory.changed
        if (current == stored || persist(current)) settle()
        return current
    }

    private fun readStored(): Map<Int, ScheduledNotification>? {
        val raw = when (val content = file.read()) {
            ScheduleFileContent.Locked -> return null
            ScheduleFileContent.Missing -> migrate() ?: run {
                forgetRestoredMarks()
                return emptyMap()
            }
            is ScheduleFileContent.Text -> {
                if (preferences.legacyItems != null) preferences.legacyItems = null
                val generation = generationOf(content.value)
                if (generation < preferences.generation) {
                    discardFile()
                    return emptyMap()
                }
                // O app limpou o NSUserDefaults: a geração volta do arquivo, senão o próximo clear não o venceria.
                if (generation > preferences.generation) preferences.generation = generation
                content.value.substringAfter(HEADER_END)
            }
        }
        decodeScheduleRegistry(raw)?.let { return it }
        AppLogger.e(TAG, "Registro de notificações ilegível — descartando")
        // A marca ANTES da remoção: fechar o app no meio deixa o registro para reler, nunca some calado.
        preferences.unreadable = true
        preferences.legacyItems = null
        preferences.generation += 1
        discardFile()
        return emptyMap()
    }

    /** Sem arquivo, só vale a pendência que este processo criou; o resto veio de uma cópia restaurada. */
    private fun forgetRestoredMarks() {
        val changed = preferences.pendingChanged
        if (!memory.changed.keys.containsAll(changed)) {
            preferences.lost += changed - memory.changed.keys
            preferences.pendingChanged = changed intersect memory.changed.keys
        }
        val cancelled = preferences.pendingCancelled
        if (!memory.cancelled.containsAll(cancelled)) preferences.pendingCancelled = cancelled intersect memory.cancelled
    }

    private fun migrate(): String? {
        val legacy = preferences.legacyItems ?: return null
        if (file.write(withGeneration(legacy))) {
            preferences.legacyItems = null
        } else {
            AppLogger.e(TAG, "Registro de notificações ainda no lugar antigo — o arquivo não pôde ser gravado")
        }
        return legacy
    }

    /** `true` = [items] está guardado. */
    private fun persist(items: Map<Int, ScheduledNotification>): Boolean {
        val raw = notificationScheduleJson.encodeToString(items.values.sortedBy { it.triggerAtMillis })
        if (file.write(withGeneration(raw))) {
            preferences.legacyItems = null
            return true
        }
        // Nem ainda sem migrar se escreve no lugar antigo: ele entra na cópia de segurança. A mudança vira pendência.
        AppLogger.e(TAG, "Registro de notificações não pôde ser gravado em arquivo")
        return false
    }

    /** As pendências entraram no registro. As de conteúdo desconhecido continuam: só o sistema as tem. */
    private fun settle() {
        preferences.pendingChanged = onlyInSystem
        preferences.pendingCancelled = emptySet()
        memory.changed.clear()
        memory.cancelled.clear()
    }

    /** Falhou? O arquivo já está vencido pela geração, e a próxima leitura tenta de novo. */
    private fun discardFile() {
        if (!file.delete()) file.write(withGeneration(EMPTY))
    }

    private fun withGeneration(items: String): String = "${preferences.generation}$HEADER_END$items"

    private fun generationOf(content: String): Int = content.substringBefore(HEADER_END, "").toIntOrNull() ?: 0

    private companion object {
        const val TAG = "NotificationStore"
        const val EMPTY = "[]"
        const val HEADER_END = '\n'
    }
}
