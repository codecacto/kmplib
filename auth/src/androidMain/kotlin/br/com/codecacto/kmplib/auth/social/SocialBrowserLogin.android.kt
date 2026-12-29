package br.com.codecacto.kmplib.auth.social

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabsIntent
import kotlinx.coroutines.CompletableDeferred
import java.security.MessageDigest
import java.security.SecureRandom

/** O login em andamento. Um por vez, por construção — ver [SocialBrowserLogin.authenticate]. */
internal object SocialBrowserLoginState {
    // Escrito pela corrotina do login e lido na thread principal (redirect, vigia de retorno).
    @Volatile
    var pendente: CompletableDeferred<String>? = null

    /**
     * O esquema do *deep link* que o login em andamento espera (2.304.0). Outro aplicativo pode
     * abrir a Activity de callback com qualquer URI que ela aceite; só a do esquema pedido completa
     * o login.
     */
    @Volatile
    var esquemaEsperado: String? = null

    /** Traz o aplicativo de volta à frente, por cima do navegador, quando o login termina (2.414.0). */
    @Volatile
    var voltarAoApp: (() -> Unit)? = null
}

/**
 * Reabre a tela que pediu o login, fechando a Custom Tab que ficou por cima dela.
 *
 * A Custom Tab mora na MESMA pilha do aplicativo, entre a tela de login e a Activity de callback. O
 * `finish()` da callback só descobre o que está logo abaixo: a aba, ainda carregando a página do
 * provedor. É `CLEAR_TOP` que a encerra (a regra do AppAuth-Android). `SINGLE_TOP` reaproveita a tela
 * viva: sem ele, uma Activity `standard` seria recriada e o login em andamento se perderia.
 * `NEW_TASK` atende o navegador comum, que abre em pilha própria.
 *
 * Chamado de dentro da Activity de callback, que está à frente: é o que o Android exige para abrir tela.
 */
private fun voltarParaATela(context: Context, tela: ComponentName) {
    // Falhar aqui não pode derrubar um login que já deu certo: no pior caso a pessoa fecha a aba.
    runCatching {
        context.startActivity(
            Intent().setComponent(tela).addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP,
            ),
        )
    }
}

/**
 * Login social pelo navegador do sistema, no Android.
 *
 * ## O que o aplicativo precisa declarar
 * Uma Activity que receba o *deep link* de volta e entregue a URI a
 * [SocialBrowserRedirect.handleRedirect]:
 *
 * ```xml
 * <activity android:name=".AuthCallbackActivity"
 *           android:exported="true"
 *           android:launchMode="singleTask"
 *           android:noHistory="true">
 *     <intent-filter>
 *         <action android:name="android.intent.action.VIEW" />
 *         <category android:name="android.intent.category.DEFAULT" />
 *         <category android:name="android.intent.category.BROWSABLE" />
 *         <data android:scheme="brcodecacto.inssnegou" android:host="auth" />
 *     </intent-filter>
 * </activity>
 * ```
 *
 * ```kotlin
 * class AuthCallbackActivity : Activity() {
 *     override fun onCreate(savedInstanceState: Bundle?) {
 *         super.onCreate(savedInstanceState)
 *         intent?.data?.let { SocialBrowserRedirect.handleRedirect(it.toString()) }
 *         finish()
 *     }
 * }
 * ```
 *
 * `launchMode="singleTask"` e `noHistory="true"` não são enfeite: sem eles a volta do navegador
 * empilha uma segunda instância da tela, e o gesto de voltar joga a pessoa de novo para dentro do
 * login que ela acabou de concluir.
 *
 * ## Por que o navegador, e não uma WebView
 * A WebView é do aplicativo: ela enxerga o que a pessoa digita, não compartilha a sessão do
 * navegador (obrigando a digitar a senha do Google toda vez) e é recusada pelos provedores. A RFC
 * 8252 pede o navegador do sistema — no Android, uma Custom Tab, que o usa sem tirar a pessoa do
 * aplicativo. Sem navegador com suporte a Custom Tabs, o mesmo `Intent` abre o navegador comum e o
 * fluxo funciona igual.
 *
 * ## Fechar a aba sem concluir = cancelado
 * O navegador não avisa quando a pessoa desiste. Quem percebe é o próprio aplicativo: uma tela dele
 * voltar à frente com o pedido ainda sem resposta encerra o login como **cancelado**
 * ([SocialBrowserException] com `reason = "cancelado"`), depois de uma folga curta para o *deep link*
 * que chega junto com a volta ([BrowserReturnWatch] — a regra do AppAuth-Android). Não depende de o
 * aplicativo chamar nada. O *deep link* que chegar DEPOIS do cancelamento é ignorado: não há mais
 * pedido para ele completar, e o código que ele traz não vale sem o `verifier` que foi descartado.
 * A exceção é a tela dividida, onde o navegador pode estar vivo ao lado: ali vale só o
 * [SocialBrowserRedirect.cancel].
 */
actual class SocialBrowserLogin actual constructor() {

    actual suspend fun authenticate(startUrl: String, redirectScheme: String): String {
        val activity = GoogleAuthHolder.getActivity()
        val context = activity ?: GoogleAuthHolder.getContext()
            ?: throw SocialBrowserException(
                "Contexto do Android indisponível: chame KmpLib.init/setActivity antes do login.",
            )

        val aguardando = CompletableDeferred<String>()
        // Um login por vez: um segundo toque no botão enquanto o navegador está aberto substituiria
        // o pedido e deixaria a primeira corrotina suspensa para sempre.
        SocialBrowserLoginState.pendente?.completeExceptionally(
            SocialBrowserException("Login substituído por outro.", reason = "cancelado"),
        )
        SocialBrowserLoginState.pendente = aguardando
        SocialBrowserLoginState.esquemaEsperado = redirectScheme
        val appContext = context.applicationContext
        val tela = activity?.componentName
            ?: appContext.packageManager.getLaunchIntentForPackage(appContext.packageName)?.component
        SocialBrowserLoginState.voltarAoApp = tela?.let { { voltarParaATela(appContext, it) } }

        // Custom Tabs pela biblioteca oficial (androidx.browser): o navegador que não as suporta abre
        // a URL normalmente, com o mesmo fluxo. Sem compartilhar: a URL leva o `state` do login.
        val customTab = CustomTabsIntent.Builder()
            .setShareState(CustomTabsIntent.SHARE_STATE_OFF)
            .build()
            .apply { if (activity == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

        // Registrado ANTES de abrir o navegador: é a pausa da tela, logo em seguida, que arma o vigia.
        val vigia = (context.applicationContext as? Application)?.let { app ->
            BrowserReturnWatchRegistration(
                application = app,
                isPending = { SocialBrowserLoginState.pendente === aguardando && !aguardando.isCompleted },
                onAbandoned = {
                    if (SocialBrowserLoginState.pendente === aguardando) SocialBrowserLoginState.pendente = null
                    aguardando.completeExceptionally(
                        SocialBrowserException("Login cancelado.", reason = "cancelado"),
                    )
                },
            ).also { it.register() }
        }

        try {
            customTab.launchUrl(context, Uri.parse(startUrl))
        } catch (e: Exception) {
            // Qualquer falha ao abrir (não só a falta de navegador) desfaz o pedido: sem isto o vigia
            // ficaria registrado e o próximo deep link completaria um login que nunca abriu.
            vigia?.unregister()
            if (SocialBrowserLoginState.pendente === aguardando) SocialBrowserLoginState.pendente = null
            if (e is ActivityNotFoundException) {
                throw SocialBrowserException("Nenhum navegador disponível para concluir o login.")
            }
            throw e
        }

        return try {
            aguardando.await()
        } finally {
            vigia?.unregister()
            if (SocialBrowserLoginState.pendente === aguardando) SocialBrowserLoginState.pendente = null
        }
    }
}

/**
 * Ponte entre a Activity de callback do aplicativo e o login suspenso.
 *
 * Existe só no Android: no iOS o `ASWebAuthenticationSession` devolve a URL de volta a quem o abriu,
 * sem precisar de Activity nenhuma.
 */
object SocialBrowserRedirect {

    /**
     * Entrega ao fluxo suspenso a URI do *deep link* de volta.
     *
     * Desde a 2.414.0 também fecha a aba do navegador e traz o aplicativo à frente, no sucesso e no
     * erro. Chame de dentro da Activity de callback, antes do `finish()`.
     *
     * Ignora URI quando não há login em andamento — o mesmo esquema pode ser aberto por outro
     * caminho, e completar um fluxo que ninguém pediu seria pior do que não fazer nada.
     */
    fun handleRedirect(uri: String) {
        val alvo = SocialBrowserLoginState.pendente ?: return
        // URI de outro esquema não é a volta deste login: ignorada, o pedido segue esperando.
        if (!isExpectedRedirect(uri, SocialBrowserLoginState.esquemaEsperado)) return
        val parsed = runCatching { Uri.parse(uri) }.getOrNull() ?: return
        val erro = parsed.getQueryParameter("erro")
        val codigo = parsed.getQueryParameter("codigo")
        when {
            erro != null -> alvo.completeExceptionally(SocialBrowserException(mensagemDe(erro), reason = erro))
            !codigo.isNullOrBlank() -> alvo.complete(codigo)
            else -> alvo.completeExceptionally(
                SocialBrowserException("Retorno do login sem código.", reason = "falha"),
            )
        }
        SocialBrowserLoginState.pendente = null
        // Só depois de responder ao pedido: a volta da tela não pode ser lida como desistência pelo vigia.
        SocialBrowserLoginState.voltarAoApp?.invoke()
        SocialBrowserLoginState.voltarAoApp = null
    }

    /**
     * Cancela um login em andamento.
     *
     * Desde a 2.241.1 **não é preciso chamar** para o caso comum: fechar a aba e voltar ao aplicativo
     * já encerra o login como cancelado, sozinho (ver [SocialBrowserLogin]). Continua útil para
     * cancelar por decisão do aplicativo — sair da tela de login com o navegador ainda aberto, ou em
     * tela dividida, onde o cancelamento automático não age.
     */
    fun cancel() {
        SocialBrowserLoginState.pendente?.completeExceptionally(
            SocialBrowserException("Login cancelado.", reason = "cancelado"),
        )
        SocialBrowserLoginState.pendente = null
    }
}

internal fun mensagemDe(erro: String): String = when (erro) {
    "cancelado" -> "Login cancelado."
    "sessao_expirada" -> "A sessão de login expirou. Tente novamente."
    // backlib ≥ 0.189.0: reautenticação recusada (o provedor não autenticou a pessoa agora). O
    // `RecentAuthCoordinator` troca isto por SocialReauthRejectedException e a tela usa o texto dela.
    "reautenticacao_necessaria" -> "O provedor não confirmou sua identidade agora."
    else -> "Não foi possível concluir o login. Tente novamente."
}

actual object PkceCrypto {
    private val rng = SecureRandom()

    actual fun randomBytes(size: Int): ByteArray = ByteArray(size).also { rng.nextBytes(it) }

    actual fun sha256(input: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(input)
}
