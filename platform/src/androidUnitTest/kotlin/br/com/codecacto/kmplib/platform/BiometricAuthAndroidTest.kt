package br.com.codecacto.kmplib.platform

import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import kotlin.test.Test
import kotlin.test.assertEquals

class BiometricAuthAndroidTest {

    /** O androidx recusa BIOMETRIC_STRONG + DEVICE_CREDENTIAL na 28 e na 29. */
    @Test
    fun `android 9 e 10 usam a combinacao que o sistema aceita`() {
        listOf(28, 29).forEach { assertEquals(BIOMETRIC_WEAK or DEVICE_CREDENTIAL, allowedAuthenticators(true, it), "API $it") }
        listOf(24, 27, 30, 35).forEach { assertEquals(BIOMETRIC_STRONG or DEVICE_CREDENTIAL, allowedAuthenticators(true, it), "API $it") }
        listOf(28, 29, 34).forEach { assertEquals(BIOMETRIC_STRONG, allowedAuthenticators(false, it)) }
    }

    @Test
    fun `sem resposta do sistema e nao sei`() {
        assertEquals(DeviceLockState.SECURED, deviceLockState { true })
        assertEquals(DeviceLockState.NOT_SECURED, deviceLockState { false })
        assertEquals(DeviceLockState.UNKNOWN, deviceLockState { null })
        assertEquals(DeviceLockState.UNKNOWN, deviceLockState { error("serviço caiu") })
    }
}
