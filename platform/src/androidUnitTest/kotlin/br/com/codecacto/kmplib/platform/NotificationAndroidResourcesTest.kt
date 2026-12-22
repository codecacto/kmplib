package br.com.codecacto.kmplib.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotificationAndroidResourcesTest {

    @Test
    fun `icone do app vence o do FCM e sem nenhum fica o do sistema`() {
        val doApp = NotificationSmallIcon.META_DATA to 11
        val doFcm = NotificationSmallIcon.FCM_META_DATA to 22
        fun pick(vararg declared: Pair<String, Int>) = NotificationSmallIcon.pick { declared.toMap()[it] ?: 0 }
        assertEquals(11, pick(doApp, doFcm))
        assertEquals(22, pick(doFcm))
        assertEquals(android.R.drawable.ic_dialog_info, pick())
    }

    @Test
    fun `permissao de alarme exato concedida rearma os lembretes`() {
        assertTrue("android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" in BootCompletedReceiver.HANDLED_ACTIONS)
    }
}
