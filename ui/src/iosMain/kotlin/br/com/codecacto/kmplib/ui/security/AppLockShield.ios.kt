@file:OptIn(ExperimentalForeignApi::class)

package br.com.codecacto.kmplib.ui.security

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.uikit.LocalUIViewController
import androidx.compose.ui.window.ComposeUIViewController
import androidx.lifecycle.compose.LocalLifecycleOwner
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.platform.KmpLibPlatformInternalApi
import br.com.codecacto.kmplib.platform.kmplibAppLockWindow
import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.UIKit.UIApplication
import platform.UIKit.UIColor
import platform.UIKit.UIKeyboardWillShowNotification
import platform.UIKit.UISceneActivationStateForegroundActive
import platform.UIKit.UISceneActivationStateForegroundInactive
import platform.UIKit.UIViewController
import platform.UIKit.UIWindow
import platform.UIKit.UIWindowDidBecomeKeyNotification
import platform.UIKit.UIWindowDidBecomeVisibleNotification
import platform.UIKit.UIWindowLevelAlert
import platform.UIKit.UIWindowScene
import platform.UIKit.accessibilityElementsHidden
import platform.UIKit.accessibilityViewIsModal
import platform.UIKit.endEditing
import platform.darwin.NSObjectProtocol

@Composable
internal actual fun rememberAppLockShield(events: AppLockEvents, screen: AppLockScreen): AppLockShield? {
    val host = LocalUIViewController.current
    val shield = remember(host) { IosAppLockShield(host, screen) }
    DisposableEffect(shield) { onDispose { shield.clear() } }
    return shield
}

/**
 * Uma `UIWindow` acima do nível de alerta. O que o app apresenta (folha, alerta, seletor de arquivo, folha
 * de compartilhar) vive nas janelas dele, abaixo. O teclado é a exceção — tem janela própria, mais alta —,
 * por isso a edição é encerrada, e de novo se algo por baixo pedir o teclado.
 */
@OptIn(KmpLibPlatformInternalApi::class)
private class IosAppLockShield(
    private val host: UIViewController,
    private val screen: AppLockScreen,
) : AppLockShield {

    private var window: UIWindow? = null
    private var locked = false
    private var previousKey: UIWindow? = null
    private var hiddenFromReader: List<UIWindow> = emptyList()
    private var observers: List<NSObjectProtocol> = emptyList()

    override val isLeavingApp: Boolean = true

    override fun arm() {
        if (window != null) return
        val scene = scene() ?: return
        val blank = UIViewController()
        // Fora do `apply`: lá dentro, `screen` seria a tela da UIWindow.
        val color = screen.background.value.toUIColor()
        blank.view.backgroundColor = color
        window = UIWindow(windowScene = scene).apply {
            windowLevel = UIWindowLevelAlert + 1_000.0
            backgroundColor = color
            rootViewController = blank
            setHidden(false)
        }
        kmplibAppLockWindow = window
    }

    override fun lock(screen: AppLockScreen): Boolean {
        if (locked) return true
        arm()
        val top = window
        if (top == null) {
            AppLogger.e(TAG, "sem cena ativa para a tela de bloqueio")
            return false
        }
        locked = true
        previousKey = others().firstOrNull { it.isKeyWindow() }
        top.rootViewController = ComposeUIViewController(configure = { enforceStrictPlistSanityCheck = false }) {
            LockContent(screen)
        }
        top.accessibilityViewIsModal = true
        silenceOthers()
        top.makeKeyAndVisible()
        observe()
        return true
    }

    override fun clear() {
        val center = NSNotificationCenter.defaultCenter
        observers.forEach { center.removeObserver(it) }
        observers = emptyList()
        hiddenFromReader.forEach { it.accessibilityElementsHidden = false }
        hiddenFromReader = emptyList()
        window?.let {
            it.setHidden(true)
            it.rootViewController = null
            it.windowScene = null
        }
        if (kmplibAppLockWindow == window) kmplibAppLockWindow = null
        window = null
        if (locked) previousKey?.makeKeyWindow()
        previousKey = null
        locked = false
    }

    /** Janela que abrir DEPOIS de trancar também sai do leitor de tela, do teclado e do foco. */
    private fun observe() {
        observers = listOf(
            UIWindowDidBecomeVisibleNotification,
            UIWindowDidBecomeKeyNotification,
            UIKeyboardWillShowNotification,
        ).map { name ->
            NSNotificationCenter.defaultCenter.addObserverForName(
                name = name,
                `object` = null,
                queue = NSOperationQueue.mainQueue,
            ) { _ ->
                if (locked) {
                    silenceOthers()
                    window?.takeUnless { it.isKeyWindow() }?.makeKeyWindow()
                }
            }
        }
    }

    private fun silenceOthers() {
        others().forEach { other ->
            other.endEditing(true)
            if (!other.accessibilityElementsHidden) {
                other.accessibilityElementsHidden = true
                hiddenFromReader = hiddenFromReader + other
            }
        }
    }

    private fun others(): List<UIWindow> =
        window?.windowScene?.windows?.filterIsInstance<UIWindow>()?.filter { it != window }.orEmpty()

    private fun scene(): UIWindowScene? {
        host.view.window?.windowScene?.let { return it }
        val scenes = UIApplication.sharedApplication.connectedScenes.filterIsInstance<UIWindowScene>()
        return scenes.firstOrNull { it.activationState == UISceneActivationStateForegroundActive }
            ?: scenes.firstOrNull { it.activationState == UISceneActivationStateForegroundInactive }
            ?: scenes.firstOrNull()
    }

    private companion object {
        const val TAG = "AppLock"
    }
}

/** O tema vem do app; o que é da janela (toque, foco, densidade, ciclo de vida) continua o desta. */
@Composable
private fun LockContent(screen: AppLockScreen) {
    val controller = LocalUIViewController.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val lifecycle = LocalLifecycleOwner.current
    val focus = LocalFocusManager.current
    val haptic = LocalHapticFeedback.current
    val inputMode = LocalInputModeManager.current
    val viewConfiguration = LocalViewConfiguration.current
    val windowInfo = LocalWindowInfo.current
    val graphics = LocalGraphicsContext.current
    val accessibility = LocalAccessibilityManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    CompositionLocalProvider(screen.locals.value) {
        CompositionLocalProvider(
            LocalUIViewController provides controller,
            LocalDensity provides density,
            LocalLayoutDirection provides direction,
            LocalLifecycleOwner provides lifecycle,
            LocalFocusManager provides focus,
            LocalHapticFeedback provides haptic,
            LocalInputModeManager provides inputMode,
            LocalViewConfiguration provides viewConfiguration,
            LocalWindowInfo provides windowInfo,
            LocalGraphicsContext provides graphics,
            LocalAccessibilityManager provides accessibility,
            LocalSoftwareKeyboardController provides keyboard,
        ) { screen.Content() }
    }
}

private fun Color.toUIColor(): UIColor =
    UIColor(red = red.toDouble(), green = green.toDouble(), blue = blue.toDouble(), alpha = 1.0)
