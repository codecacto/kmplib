package br.com.codecacto.kmplib.desktopupdate

/** Urgência da atualização pronta: `HARD` = a central não aceita mais esta versão; `SOFT` = recomendada. */
enum class DesktopUpdateUrgency { SOFT, HARD }

/** O que fazer com uma atualização já baixada e conferida, neste instante. */
enum class UpdateMoment {
    /** Fechar o app e instalar agora. */
    APPLY_NOW,

    /** Não agora (fila enviando, fora da janela noturna, app ocupado): perguntar de novo depois. */
    WAIT,

    /** Pronta, mas o app está em uso: instala ao "Sair" (ou na próxima vez que ficar ocioso). */
    ON_QUIT,
}

/**
 * Janela do dia, em minutos desde a meia-noite LOCAL, que pode atravessar a meia-noite (22:00–02:00).
 * Início incluso, fim excluso. Início == fim = janela vazia.
 */
data class NightWindow(val startMinuteOfDay: Int, val endMinuteOfDay: Int) {
    init {
        require(startMinuteOfDay in 0 until MINUTES_PER_DAY && endMinuteOfDay in 0 until MINUTES_PER_DAY) {
            "minuto do dia fora de 0..1439"
        }
    }

    fun contains(minuteOfDay: Int): Boolean {
        val m = ((minuteOfDay % MINUTES_PER_DAY) + MINUTES_PER_DAY) % MINUTES_PER_DAY
        return when {
            startMinuteOfDay == endMinuteOfDay -> false
            startMinuteOfDay < endMinuteOfDay -> m >= startMinuteOfDay && m < endMinuteOfDay
            else -> m >= startMinuteOfDay || m < endMinuteOfDay
        }
    }

    companion object {
        const val MINUTES_PER_DAY: Int = 24 * 60

        /** Atalho: `NightWindow.hours(2, 5)` = 02:00–05:00. */
        fun hours(startHour: Int, endHour: Int): NightWindow = NightWindow(startHour * 60, endHour * 60)
    }
}

/**
 * Tudo o que a política precisa saber do app no instante da decisão.
 *
 * @property appIdle o app está ocioso (nenhuma janela de trabalho aberta, nenhuma captura em curso) — quem
 *   sabe é o app.
 * @property quitting a pessoa mandou "Sair".
 * @property queueBusy há envio em curso ou dado na fila que não pode ser interrompido (ex.: batida de ponto).
 * @property minuteOfDay minuto local desde a meia-noite (para a janela noturna).
 */
data class UpdateMomentInput(
    val urgency: DesktopUpdateUrgency,
    val appIdle: Boolean,
    val quitting: Boolean,
    val queueBusy: Boolean,
    val minuteOfDay: Int,
)

/**
 * "Quando atualizar" — a política do momento, declarada pelo app. Pura e testável.
 *
 * Ordem das regras (a primeira que casa decide):
 * 1. **Fila ocupada → [UpdateMoment.WAIT]**, sempre, até ao sair: nunca se fecha o app com envio em curso.
 * 2. **Saindo → [UpdateMoment.APPLY_NOW]** (se [applyOnQuit]): o app ia fechar de qualquer jeito.
 * 3. **HARD → [UpdateMoment.APPLY_NOW]**: a versão não é mais aceita; a tela bloqueante já tirou o app de uso.
 * 4. **Com [nightWindow] (totem):** dentro da janela e ocioso → `APPLY_NOW`; senão `WAIT`.
 * 5. **Sem janela (colaborador):** ocioso e [applyWhenIdle] → `APPLY_NOW`; senão `ON_QUIT`.
 */
class UpdateMomentPolicy(
    val nightWindow: NightWindow? = null,
    val applyWhenIdle: Boolean = true,
    val applyOnQuit: Boolean = true,
) {
    fun decide(input: UpdateMomentInput): UpdateMoment {
        if (input.queueBusy) return UpdateMoment.WAIT
        if (input.quitting) return if (applyOnQuit) UpdateMoment.APPLY_NOW else UpdateMoment.WAIT
        if (input.urgency == DesktopUpdateUrgency.HARD) return UpdateMoment.APPLY_NOW
        val janela = nightWindow
        if (janela != null) {
            return if (input.appIdle && janela.contains(input.minuteOfDay)) UpdateMoment.APPLY_NOW else UpdateMoment.WAIT
        }
        return if (input.appIdle && applyWhenIdle) UpdateMoment.APPLY_NOW else UpdateMoment.ON_QUIT
    }
}

/**
 * Espera entre tentativas automáticas. Depois de uma falha (download, conferência, `msiexec` ≠ 0/3010), a
 * próxima tentativa automática só sai depois de [FAILURE_BACKOFF_MILLIS] — sem laço de reinstalação. O
 * "Atualizar" tocado pela pessoa ignora a espera.
 */
object UpdateBackoff {
    /** 6 horas. */
    const val FAILURE_BACKOFF_MILLIS: Long = 6L * 60 * 60 * 1000

    /** Intervalo padrão entre consultas à central. 6 horas. */
    const val CHECK_INTERVAL_MILLIS: Long = 6L * 60 * 60 * 1000

    /** `true` se pode tentar agora. Relógio que voltou para trás (falha "no futuro") também libera. */
    fun canAttempt(lastFailureAtMillis: Long?, nowMillis: Long): Boolean {
        if (lastFailureAtMillis == null) return true
        if (nowMillis < lastFailureAtMillis) return true
        return nowMillis - lastFailureAtMillis >= FAILURE_BACKOFF_MILLIS
    }

    /** Instante a partir do qual pode tentar, ou `null` se já pode. */
    fun nextAttemptAt(lastFailureAtMillis: Long?, nowMillis: Long): Long? =
        if (canAttempt(lastFailureAtMillis, nowMillis)) null else lastFailureAtMillis!! + FAILURE_BACKOFF_MILLIS
}

/** `true` se o SO é Windows (`System.getProperty("os.name")`). O atualizador não roda em outro SO. */
fun isWindowsOs(osName: String?): Boolean = osName.orEmpty().trim().lowercase().startsWith("windows")
