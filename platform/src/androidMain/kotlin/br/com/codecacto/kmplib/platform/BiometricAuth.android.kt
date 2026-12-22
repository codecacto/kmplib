package br.com.codecacto.kmplib.platform

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import br.com.codecacto.kmplib.core.context.AndroidAppContext
import br.com.codecacto.kmplib.core.util.AppLogger
import java.lang.ref.WeakReference

/**
 * Holder para Activity necessária para BiometricPrompt.
 * Deve ser atualizado em Activity.onResume().
 */
object BiometricAuthHolder {
    private var activityRef: WeakReference<FragmentActivity>? = null
    private var appContext: Context? = null

    /** O contexto da aplicação: a pergunta "tem trava de tela?" não depende de haver tela aberta. */
    internal fun init(context: Context) {
        appContext = context.applicationContext ?: context
    }

    fun setActivity(activity: FragmentActivity) {
        activityRef = WeakReference(activity)
        if (appContext == null) appContext = activity.applicationContext
    }

    fun clearActivity() {
        activityRef = null
    }

    internal fun getActivity(): FragmentActivity? = activityRef?.get()
    internal fun getContext(): Context? = activityRef?.get() ?: applicationContext()
    internal fun applicationContext(): Context? = appContext ?: AndroidAppContext.get()
}

class AndroidBiometricAuth : BiometricAuth {

    companion object {
        private const val TAG = "BiometricAuth"
    }

    private val context: Context?
        get() = BiometricAuthHolder.getContext()

    private val activity: FragmentActivity?
        get() = BiometricAuthHolder.getActivity()

    override fun isAvailable(): Boolean {
        val ctx = context ?: return false
        val biometricManager = BiometricManager.from(ctx)
        return biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS
    }

    override fun getBiometricType(): BiometricType {
        val ctx = context ?: return BiometricType.NONE

        if (!isAvailable()) return BiometricType.NONE

        val packageManager = ctx.packageManager
        return when {
            packageManager.hasSystemFeature("android.hardware.fingerprint") -> BiometricType.FINGERPRINT
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    packageManager.hasSystemFeature("android.hardware.biometrics.face") -> BiometricType.FACE
            else -> BiometricType.UNKNOWN
        }
    }

    override fun isDeviceSecured(): Boolean = deviceLockState() == DeviceLockState.SECURED

    /**
     * `KeyguardManager.isDeviceSecure` — a pergunta oficial "há PIN, padrão ou senha?" (API 23+), com
     * o contexto da APLICAÇÃO. O `BiometricManager.canAuthenticate(… or DEVICE_CREDENTIAL)` não serve:
     * no Android 9 e 10 ele responde "não suportado" para a combinação, e isso virava "sem trava".
     * Biometria cadastrada exige trava de tela, então a pergunta cobre os dois.
     */
    override fun deviceLockState(): DeviceLockState = deviceLockState {
        (BiometricAuthHolder.applicationContext()?.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)
            ?.isDeviceSecure
    }

    override fun authenticate(
        title: String,
        subtitle: String,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        onCancel: () -> Unit
    ) = authenticate(title, subtitle, false, onSuccess, onError, onCancel)

    override fun authenticate(
        title: String,
        subtitle: String,
        allowDeviceCredential: Boolean,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        onCancel: () -> Unit
    ) {
        val act = activity
        if (act == null) {
            onError("Activity não disponível. Chame BiometricAuthHolder.setActivity() em onResume()")
            return
        }

        val secured = if (allowDeviceCredential) isDeviceSecured() else isAvailable()
        if (!secured) {
            onError(
                if (allowDeviceCredential) "Aparelho sem biometria e sem bloqueio de tela"
                else "Biometria não disponível"
            )
            return
        }

        val executor = ContextCompat.getMainExecutor(act)

        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                AppLogger.d(TAG, "Autenticação bem-sucedida")
                onSuccess()
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                AppLogger.e(TAG, "Erro na autenticação: $errorCode - $errString")
                when (errorCode) {
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON -> onCancel()
                    else -> onError(errString.toString())
                }
            }

            override fun onAuthenticationFailed() {
                AppLogger.w(TAG, "Autenticação falhou (biometria não reconhecida)")
                // Não chamamos callback aqui, o sistema permite novas tentativas
            }
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(allowedAuthenticators(allowDeviceCredential, Build.VERSION.SDK_INT))
            .apply {
                // `setNegativeButtonText` com DEVICE_CREDENTIAL nos autenticadores faz o `build()`
                // LANÇAR IllegalArgumentException: quem faz o papel do botão negativo, aí, é o
                // próprio "Usar PIN" do sistema.
                if (!allowDeviceCredential) setNegativeButtonText("Cancelar")
            }
            .build()

        val biometricPrompt = BiometricPrompt(act, executor, callback)
        biometricPrompt.authenticate(promptInfo)
    }
}

/** `null` = não deu para perguntar (sem contexto, ou o serviço falhou) — nunca vira "sem trava". */
internal inline fun deviceLockState(isDeviceSecure: () -> Boolean?): DeviceLockState =
    when (runCatching { isDeviceSecure() }.getOrNull()) {
        true -> DeviceLockState.SECURED
        false -> DeviceLockState.NOT_SECURED
        null -> DeviceLockState.UNKNOWN
    }

/**
 * Autenticadores permitidos no `BiometricPrompt`.
 *
 * `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` **não é suportada no Android 9 e 10 (API 28 e 29)** — a
 * documentação de `setAllowedAuthenticators` diz isso, e o `build()` lança. Ali a combinação
 * documentada é `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`, aceitável porque este uso **não assina nada
 * com `CryptoObject`**: é um portão de tela, e a alternativa (deixar o app sem trava) é pior. Fora
 * dessas duas versões, fica sempre a biometria forte.
 */
internal fun allowedAuthenticators(allowDeviceCredential: Boolean, sdkInt: Int): Int = when {
    !allowDeviceCredential -> BiometricManager.Authenticators.BIOMETRIC_STRONG
    sdkInt == Build.VERSION_CODES.P || sdkInt == Build.VERSION_CODES.Q ->
        BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    else ->
        BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
}

actual fun getBiometricAuth(): BiometricAuth = AndroidBiometricAuth()
