package br.com.codecacto.kmplib.platform

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle

/**
 * Ícone da barra de status das notificações locais.
 *
 * O Android usa só o canal alfa do desenho: o ícone tem de ser branco sobre transparente, e o do
 * launcher (opaco) viraria um quadrado branco. Por isso a lib não o usa sozinha; o app declara o dele
 * no manifesto, do mesmo jeito que o FCM faz:
 *
 * ```xml
 * <meta-data
 *     android:name="br.com.codecacto.kmplib.notification_icon"
 *     android:resource="@drawable/ic_notificacao" />
 * ```
 *
 * Sem ela, vale a do FCM (`com.google.firebase.messaging.default_notification_icon`), para o push e o
 * lembrete saírem com o mesmo ícone; sem nenhuma, o genérico do sistema de antes.
 */
internal object NotificationSmallIcon {

    const val META_DATA = "br.com.codecacto.kmplib.notification_icon"
    const val FCM_META_DATA = "com.google.firebase.messaging.default_notification_icon"

    fun resolve(ctx: Context): Int {
        val metaData: Bundle? = runCatching {
            @Suppress("DEPRECATION")
            ctx.packageManager.getApplicationInfo(ctx.packageName, PackageManager.GET_META_DATA).metaData
        }.getOrNull()
        return pick { key -> metaData?.getInt(key, 0) ?: 0 }
    }

    /** A regra, sem o Android: 0 = não declarado. */
    fun pick(resourceOf: (String) -> Int): Int =
        listOf(META_DATA, FCM_META_DATA).map(resourceOf).firstOrNull { it != 0 }
            ?: android.R.drawable.ic_dialog_info
}
