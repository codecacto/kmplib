package br.com.codecacto.kmplib.familia

import br.com.codecacto.kmplib.familia.components.FamilyToastKind
import br.com.codecacto.kmplib.familia.components.FamilyToastState
import br.com.codecacto.kmplib.familia.screens.FamilyBackupMessages
import br.com.codecacto.kmplib.familia.screens.FamilySharePayload
import br.com.codecacto.kmplib.familia.screens.familyNotificationsBlocked
import br.com.codecacto.kmplib.familia.screens.familyReminderTimeLabel
import br.com.codecacto.kmplib.familia.screens.formatReminderTime
import br.com.codecacto.kmplib.familia.screens.loadFamilyOtherAppsOrNull
import br.com.codecacto.kmplib.familia.theme.FamilyApp
import br.com.codecacto.kmplib.platform.permission.PermissionStatus
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Os defeitos do kit achados no mutirão de dezembro de 2026. */
class FamilyMutiraoTest {

    @Test
    fun `aviso - o simples e de acerto, sem botao e com o tempo de sempre`() {
        val state = FamilyToastState()
        state.show("Salvo.")
        val toast = assertNotNull(state.current)
        assertEquals(FamilyToastKind.SUCCESS, toast.kind)
        assertNull(toast.action)
        assertEquals(FamilyToastState.DURATION_MILLIS, toast.durationMillis)
    }

    @Test
    fun `aviso - erro tem o proprio tipo e a acao fica mais tempo na tela`() {
        val state = FamilyToastState()
        var undone = 0
        state.show("Apagado.", FamilyToastKind.INFO, "Desfazer") { undone++ }
        val toast = assertNotNull(state.current)
        assertEquals("Desfazer", toast.action?.label)
        assertTrue(toast.durationMillis > FamilyToastState.DURATION_MILLIS)
        toast.action?.onClick?.invoke()
        assertEquals(1, undone)

        state.show("Falhou.", FamilyToastKind.ERROR)
        assertEquals(FamilyToastKind.ERROR, state.current?.kind)
    }

    @Test
    fun `aviso - rotulo sem acao nao desenha botao`() {
        val state = FamilyToastState()
        state.show("x", FamilyToastKind.INFO, actionLabel = "Desfazer")
        assertNull(state.current?.action)
    }

    @Test
    fun `aviso - o relogio do anterior nao apaga o novo, nem depois de limpar`() {
        val state = FamilyToastState()
        state.show("um")
        val first = assertNotNull(state.current).id
        state.show("dois")
        state.clear(first)
        val second = assertNotNull(state.current)
        assertEquals("dois", second.text)
        state.clear(second.id)
        assertNull(state.current)
        state.show("tres")
        assertTrue(assertNotNull(state.current).id !in listOf(first, second.id))
    }

    @Test
    fun `notificacao - so recusada conta como barrada, nunca pedida nao`() {
        assertTrue(familyNotificationsBlocked(PermissionStatus.DENIED))
        assertTrue(familyNotificationsBlocked(PermissionStatus.PERMANENTLY_DENIED))
        assertFalse(familyNotificationsBlocked(PermissionStatus.GRANTED))
        assertFalse(familyNotificationsBlocked(PermissionStatus.NOT_REQUESTED))
    }

    @Test
    fun `horario mostrado - mesma hora do valor estavel, com volta no dia`() {
        // A região da máquina de teste varia (7:05 AM x 07:05); os minutos, não.
        assertTrue("05" in familyReminderTimeLabel(7 * 60 + 5))
        assertEquals(familyReminderTimeLabel(5), familyReminderTimeLabel(1445))
        assertEquals("07:05", formatReminderTime(7 * 60 + 5))
    }

    @Test
    fun `compatibilidade - campos novos tem default`() {
        assertNull(FamilySharePayload(ByteArray(0), "a.png", "x").shareText)
        assertEquals("", FamilyBackupMessages("a", "b", "c", "d", "e").saveFailed)
    }

    @Test
    fun `outros apps - catalogo sem irmaos e vazio, nao falha`() = runTest {
        assertEquals(emptyList(), loadFamilyOtherAppsOrNull(FamilyApp.BibliaAberta, listOf(FamilyApp.BibliaAberta)))
    }

    @Test
    fun `textos novos estao na base pt-BR`() {
        assertEquals("Limpar", familiaBaseString("familia_clear"))
        listOf(
            "familia_backup_save_failed", "familia_notifications_blocked", "familia_open_settings",
            "familia_other_apps_empty_title", "familia_other_apps_empty_text",
        ).forEach { assertNotNull(familiaBaseString(it), it) }
    }
}
