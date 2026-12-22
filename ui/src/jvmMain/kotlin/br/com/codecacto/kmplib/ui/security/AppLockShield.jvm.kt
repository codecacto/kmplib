package br.com.codecacto.kmplib.ui.security

import androidx.compose.runtime.Composable

/** Desktop: sem janela garantida acima das outras. Trancado, o conteúdo sai da composição. */
@Composable
internal actual fun rememberAppLockShield(events: AppLockEvents, screen: AppLockScreen): AppLockShield? = null
