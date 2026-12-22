package br.com.codecacto.kmplib.ads.custom

import br.com.codecacto.kmplib.core.locale.FactoryLocales
import br.com.codecacto.kmplib.core.locale.KmpLibLocales

/**
 * O idioma do anúncio: o da TELA do app, não o do aparelho sozinho (2.345.0).
 *
 * O app segue o idioma do aparelho, mas só quando tem aquela tradução: app só em português num aparelho
 * em inglês abre em português, e anúncio em inglês ali seria mentira. Por isso o idioma do aparelho só
 * vale se [supported] o declara. Qualquer outro caso é a reserva do app (`KmpLibLocales.configure`) quando ela tem
 * anúncio declarado, e senão pt-BR.
 *
 * Casa como o `compose-resources` ([FactoryLocales.match]): `en-US`→`en`, `es-MX`→`es`, `pt-PT`→`pt-PT`,
 * `pt-BR`/`pt`→`pt-BR`. A lista declarada passa pela mesma régua, então `en-US` nela vale como `en`.
 */
internal fun resolveAdLanguage(deviceLanguageTag: String?, supported: Set<String>): String {
    val declared = supported.map { FactoryLocales.match(it, fallback = FactoryLocales.PT_BR) }
    val fallback = KmpLibLocales.fallback.takeIf { it in declared } ?: FactoryLocales.PT_BR
    return FactoryLocales.match(deviceLanguageTag, declared, fallback)
}

/**
 * O valor de `?lang=` para [language]. Em pt-BR é `null`: a requisição fica idêntica à de um app sem
 * idioma, e é o contrato do `/public/ads` (sem `lang` = pt-BR).
 */
internal fun adLanguageQueryValue(language: String): String? =
    language.takeUnless { it == FactoryLocales.PT_BR }
