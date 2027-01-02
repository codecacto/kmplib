package br.com.codecacto.kmplib.observability

/**
 * O robô que o Google Play usa para vasculhar o app abre as telas internas das bibliotecas direto, sem os dados que só
 * o fluxo normal entrega, e elas morrem na criação. O app não participa: a pessoa nunca chega ali desse jeito.
 *
 * São duas provas juntas, para não esconder defeito de verdade: a tela é uma das [ROBOT_ONLY_SCREENS] **e** o erro é o
 * da abertura sem dados (`NullPointerException` ao criar) ou o aviso da loja de testes da RevenueCat.
 */
private val ROBOT_ONLY_SCREENS = listOf(
    "com.android.billingclient.api.ProxyBillingActivity",
    "com.google.android.gms.auth.api.signin.internal.SignInHubActivity",
)

private const val TEST_STORE_SCREEN = "com.revenuecat.purchases.SimulatedStoreErrorDialogActivity"

/** `true` = crash do robô da loja, pode descartar. [messages] são as mensagens da exceção e das causas. */
internal fun isStoreRobotNoise(messages: List<String>): Boolean {
    val abertura = messages.firstOrNull { it.contains("ComponentInfo{") || it.contains("Unable to pause activity {") }
        ?: return false
    if (abertura.contains("/$TEST_STORE_SCREEN}")) return true
    return abertura.startsWith("Unable to start activity") &&
        ROBOT_ONLY_SCREENS.any { abertura.contains("/$it}") } &&
        abertura.contains("NullPointerException")
}
