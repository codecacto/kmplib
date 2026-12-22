package br.com.codecacto.kmplib.platform

import android.content.Context
import android.content.SharedPreferences
import br.com.codecacto.kmplib.core.util.AppLogger

/**
 * Registro persistente dos agendamentos, em `SharedPreferences`.
 *
 * **Por que SharedPreferences e não DataStore/SQLDelight:** este store é lido de dentro de um
 * `BroadcastReceiver` de `BOOT_COMPLETED`, que roda **fora de qualquer escopo de corrotina** e tem
 * poucos segundos de vida. `SharedPreferences` é a única das três com leitura síncrona confiável
 * nesse contexto — e o volume é minúsculo (dezenas de linhas de texto). Usar DataStore aqui
 * obrigaria a um `runBlocking` no receiver, que é exatamente o que a documentação do Android manda
 * não fazer.
 *
 * A escrita usa `apply()` (assíncrona, mas durável): o custo de um `commit()` síncrono a cada
 * agendamento não se justifica, e o pior caso é perder o registro de um alarme agendado nos
 * milissegundos anteriores a um crash.
 */
internal class AndroidNotificationScheduleStore(
    context: Context,
) : NotificationScheduleStore {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun all(): List<ScheduledNotification> = read().values.toList()

    override fun get(id: Int): ScheduledNotification? = read()[id]

    override fun put(notification: ScheduledNotification) {
        val current = read().toMutableMap()
        val armed = armedIds()?.plus(notification.id)
        current[notification.id] = notification
        write(current, armed)
    }

    override fun remove(id: Int) {
        val current = read().toMutableMap()
        val armed = armedIds()
        val wasRegistered = current.remove(id) != null
        if (wasRegistered || (armed != null && id in armed)) write(current, armed?.minus(id))
    }

    override fun clear() {
        prefs.edit().remove(KEY_ITEMS).remove(KEY_ARMED).remove(KEY_UNREADABLE).apply()
    }

    override val wasUnreadable: Boolean get() = prefs.getBoolean(KEY_UNREADABLE, false)

    override fun acknowledgeUnreadable() {
        prefs.edit().remove(KEY_UNREADABLE).apply()
    }

    override fun armedIds(): Set<Int>? {
        val registered = read().keys // antes da marca: a leitura é que descobre o registro ilegível
        return knownArmedIds(decodeArmedIds(prefs.getString(KEY_ARMED, null)), registered, wasUnreadable)
    }

    private fun read(): Map<Int, ScheduledNotification> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyMap()
        decodeScheduleRegistry(raw)?.let { return it }
        // Registro corrompido (formato antigo, escrita interrompida): melhor recomeçar vazio do que
        // derrubar o boot do app inteiro por causa de um JSON quebrado. A marca fica, para o app
        // saber que os lembretes se perderam em vez de ler "não há lembrete".
        AppLogger.e(TAG, "Registro de notificações ilegível — descartando")
        prefs.edit().remove(KEY_ITEMS).putBoolean(KEY_UNREADABLE, true).apply()
        return emptyMap()
    }

    /** [armed] `null` = não se sabe o que está armado: não grava uma lista parcial como se fosse inteira. */
    private fun write(items: Map<Int, ScheduledNotification>, armed: Set<Int>?) {
        val raw = json.encodeToString(items.values.sortedBy { it.triggerAtMillis })
        val editor = prefs.edit().putString(KEY_ITEMS, raw)
        if (armed != null) editor.putString(KEY_ARMED, encodeArmedIds(armed))
        editor.apply()
    }

    companion object {
        private const val TAG = "NotificationStore"
        private const val PREFS_NAME = "kmplib_scheduled_notifications"
        private const val KEY_ITEMS = "items"
        private const val KEY_ARMED = "armed_ids"
        private const val KEY_UNREADABLE = "items_unreadable"

        /**
         * Tolerante a campo novo/desconhecido: um registro gravado por versão anterior é lido sem
         * perder tudo (campo novo assume o default). Fonte única em `notificationScheduleJson`, a
         * mesma usada pelo payload que viaja no `Intent` do alarme.
         */
        private val json = notificationScheduleJson
    }
}
