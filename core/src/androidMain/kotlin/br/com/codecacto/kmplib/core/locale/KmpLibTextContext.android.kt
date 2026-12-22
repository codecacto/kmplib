package br.com.codecacto.kmplib.core.locale

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * O contexto de onde sai o texto `R.string` da lib (nome de canal, notificação) no idioma que o APP mostra
 * (2.404.0): app só pt-BR num aparelho em inglês, ou app com reserva em inglês num aparelho em francês. É o
 * próprio contexto quando a pasta do aparelho já serve. Uso dos módulos da lib; o app não precisa dele.
 */
fun Context.kmplibTextContext(): Context {
    val tag = KmpLibLocales.overrideLanguageTag() ?: return this
    // O pt-BR mora em `values`, sem idioma. Pedir "pt-BR" daria `values-pt-rPT`: desde o Android 7 um português
    // serve ao outro antes do padrão. "zxx" (sem conteúdo linguístico) não casa com pasta nenhuma e cai em `values`.
    val locale = Locale.forLanguageTag(if (tag == FactoryLocales.PT_BR) "zxx" else tag)
    return createConfigurationContext(Configuration(resources.configuration).apply { setLocale(locale) })
}
