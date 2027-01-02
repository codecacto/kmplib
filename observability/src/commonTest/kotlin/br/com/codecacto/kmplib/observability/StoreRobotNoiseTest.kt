package br.com.codecacto.kmplib.observability

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StoreRobotNoiseTest {

    private val npe = "java.lang.NullPointerException: Attempt to invoke virtual method 'android.content.IntentSender " +
        "android.app.PendingIntent.getIntentSender()' on a null object reference"

    private fun abrir(tela: String, causa: String = npe) =
        "Unable to start activity ComponentInfo{br.com.codecacto.app/$tela}: $causa"

    @Test
    fun `tela de compra e de login do Google abertas sem dados sao do robo`() {
        assertTrue(isStoreRobotNoise(listOf(abrir("com.android.billingclient.api.ProxyBillingActivity"), npe)))
        assertTrue(isStoreRobotNoise(listOf(abrir("com.google.android.gms.auth.api.signin.internal.SignInHubActivity"))))
    }

    @Test
    fun `aviso da loja de testes da RevenueCat aberto sozinho e do robo`() {
        assertTrue(
            isStoreRobotNoise(
                listOf(
                    "Unable to pause activity {br.com.codecacto.app/com.revenuecat.purchases.SimulatedStoreErrorDialogActivity}: " +
                        "com.revenuecat.purchases.PurchasesException: Test Store API key used in release build",
                ),
            ),
        )
    }

    @Test
    fun `crash do app continua chegando`() {
        assertFalse(isStoreRobotNoise(listOf(abrir("br.com.codecacto.app.MainActivity"))))
        assertFalse(isStoreRobotNoise(listOf(npe)))
        assertFalse(isStoreRobotNoise(emptyList()))
    }

    @Test
    fun `outro erro na tela de compra continua chegando`() {
        val outro = abrir("com.android.billingclient.api.ProxyBillingActivity", "java.lang.IllegalStateException: x")
        assertFalse(isStoreRobotNoise(listOf(outro)))
    }
}
