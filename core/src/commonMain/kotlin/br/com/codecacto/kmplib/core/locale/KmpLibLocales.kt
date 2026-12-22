package br.com.codecacto.kmplib.core.locale

import kotlin.concurrent.Volatile

/**
 * # Os idiomas que o APP traduz — e o que a lib faz com isso (2.288.0, GAP-PT-M31)
 *
 * O `compose-resources` escolhe a pasta `values-*` **por biblioteca**: cada artefato com recursos
 * resolve o idioma do aparelho contra as pastas QUE ELE tem. A kmplib traz os 4 idiomas da fábrica
 * (`values` = pt-BR, `values-en`, `values-es`, `values-pt-rPT`); um app só pt-BR (`store_reach = BR`,
 * só `values/`) num aparelho em inglês mostrava o app em pt-BR e as telas da lib em inglês — o
 * paywall do App do Personal saiu com "No plans available", "Restore purchases", "Terms of Use" no
 * meio de uma tela em português.
 *
 * A correção: o app **declara** os idiomas que traduz, uma vez, na inicialização —
 * ```kotlin
 * KmpLibLocales.configure(supported = listOf(FactoryLocales.PT_BR))   // app BR
 * ```
 * — e todo texto da lib (composable ou não: `stringResource` das telas, `remember…Texts()`,
 * `load…Texts()` dos ViewModels, mensagens de erro de compra, nomes de plano) passa a sair no idioma
 * que **o app** mostra: quando o aparelho está num idioma que a lib traduz e o app não, a lib cai na
 * base pt-BR, igual ao app. O idioma continua sendo o do APARELHO — sem seletor, sem troca em tempo
 * de execução, sem forçar locale (constituição, "i18n mobile").
 *
 * **Default = [FactoryLocales.ALL]**: app GLOBAL não chama nada e nada muda.
 *
 * ### Reserva em inglês (2.404.0)
 * Num aparelho em francês o app sem francês mostra a reserva dele: o pt-BR da pasta `values`, na maioria.
 * App que ali abre em inglês declara isso, e a lib inteira acompanha (telas, erros, notificações):
 * ```kotlin
 * KmpLibLocales.configure(FactoryLocales.ALL, fallback = FactoryLocales.EN)
 * ```
 * A reserva declarada tem de ser a que o APP mostra; declarar não muda os textos do app.
 *
 * Quem lê isto:
 * - [appLanguageTag] (default de `supported` = [supported]) → `Accept-Language` do
 *   `DeviceLocaleHeaders`, `locale` do cadastro, nome de país do [Countries], textos do `SignaturePad`;
 * - o resolvedor de recursos do `kmplib-ui` (`kmpStringResource`/`kmpGetString`), por
 *   [overrideLanguageTag]; os textos das notificações do Android, por `Context.kmplibTextContext()`.
 */
object KmpLibLocales {

    private class Declared(val supported: List<String>, val fallback: String)

    private val default = Declared(FactoryLocales.ALL, FactoryLocales.PT_BR)

    // Os dois juntos: nenhuma leitura vê a lista nova com a reserva velha.
    @Volatile
    private var current: Declared = default

    /** Os idiomas declarados pelo app ([configure]); [FactoryLocales.ALL] até alguém declarar. */
    val supported: List<String> get() = current.supported

    /** O idioma que o app mostra quando não traduz o do aparelho (2.404.0): pt-BR até alguém declarar. */
    val fallback: String get() = current.fallback

    /**
     * Declara os idiomas que o app traduz. Chamar **uma vez, antes da primeira tela** (no
     * `Application.onCreate` / no `MainViewController`, junto dos outros `configure` da lib).
     *
     * A base pt-BR ([FactoryLocales.PT_BR], a pasta `values` de todo app da fábrica) entra sempre,
     * mesmo que a lista não a traga — é para ela que o `compose-resources` cai quando o aparelho
     * está num idioma sem tradução, e é para ela que a lib cai também. Com [fallback] em inglês a lista vale
     * como veio: o pt-BR só entra se declarado.
     *
     * @param supported tags BCP 47 — use as constantes de [FactoryLocales] (`PT_BR`, `EN`, `ES`,
     *   `PT_PT`). Tag sem região (`en`) serve qualquer região, como a pasta `values-en`.
     * @param fallback (2.404.0) o que o app mostra num aparelho em idioma fora da lista: [FactoryLocales.PT_BR]
     *   (padrão) ou [FactoryLocales.EN], as duas reservas que a lib sabe escrever inteiras.
     * @throws IllegalArgumentException tag que não é BCP 47 (`""`, `"1234"`), reserva que não é uma das duas, ou
     *   reserva em inglês sem o inglês na lista. Falha no boot, e a declaração anterior continua valendo.
     */
    fun configure(supported: List<String>, fallback: String = FactoryLocales.PT_BR) {
        val reserva = OVERRIDABLE.firstOrNull { splitLanguageTag(it) == splitLanguageTag(fallback) }
        requireNotNull(reserva) { "Reserva '$fallback' não suportada em KmpLibLocales.configure: use pt-BR ou en" }
        val tags = if (reserva == FactoryLocales.PT_BR) normalize(supported) else validate(supported).distinct()
        require(tags.any { splitLanguageTag(it) == splitLanguageTag(reserva) }) {
            "A reserva '$reserva' não está nos idiomas declarados em KmpLibLocales.configure: $tags"
        }
        current = Declared(tags, reserva)
    }

    /** Volta ao default ([FactoryLocales.ALL]) — para teste. */
    fun reset() {
        current = default
    }

    /**
     * A lista que [configure] grava: tags validadas e sem espaço, pt-BR primeiro (se não veio),
     * sem repetição. Pura e pública para quem quiser conferir antes.
     */
    fun normalize(supported: List<String>): List<String> {
        val tags = validate(supported)
        val comBase = if (tags.any { splitLanguageTag(it) == ("pt" to "BR") }) {
            tags
        } else {
            listOf(FactoryLocales.PT_BR) + tags
        }
        return comBase.distinct()
    }

    private fun validate(supported: List<String>): List<String> = supported.map { tag ->
        val limpa = tag.trim()
        require(splitLanguageTag(limpa) != null) { "Idioma inválido em KmpLibLocales.configure: '$tag'" }
        limpa.replace('_', '-')
    }

    /**
     * O idioma que as pastas da LIB escolhem para [languageTag] — os 4 da fábrica, sempre (é o que o
     * `compose-resources` faz com os recursos dela, independentemente do app).
     */
    fun libraryLanguageTag(languageTag: String? = deviceLanguageTag()): String =
        FactoryLocales.match(languageTag, FactoryLocales.ALL, FactoryLocales.PT_BR)

    /**
     * O idioma em que a lib tem de escrever quando a pasta que o sistema escolheria para ela não serve (2.404.0):
     * [FactoryLocales.PT_BR] ou [FactoryLocales.EN]; `null` = a pasta já é a certa. App que traduz um idioma que a
     * lib não tem (francês) recebe a lib na reserva dele.
     *
     * Só os dois porque só eles têm tabela própria. O que sobra é um app com pt-PT e sem pt-BR num aparelho de
     * Angola: a lib fica no português dela.
     */
    fun overrideLanguageTag(
        languageTag: String? = deviceLanguageTag(),
        supported: List<String> = this.supported,
        fallback: String = this.fallback,
    ): String? {
        val doApp = FactoryLocales.match(languageTag, supported, fallback)
        val daLib = FactoryLocales.match(doApp, FactoryLocales.ALL, fallback)
        return daLib.takeIf { it != libraryLanguageTag(languageTag) && it in OVERRIDABLE }
    }

    /**
     * A lib deve ignorar a pasta que o `compose-resources` escolheu e usar a base pt-BR? Quem escreve texto usa
     * [overrideLanguageTag], que também cobre a reserva em inglês.
     *
     * `true` só quando as duas respostas divergem: a pasta da lib cairia num idioma diferente de
     * pt-BR **e** o app, com os idiomas que declarou, mostra outro (a base pt-BR). Ex.: app só pt-BR
     * num aparelho em inglês → `true`; app com pt-BR + en no mesmo aparelho → `false` (os dois em
     * inglês); aparelho em francês → `false` (a lib já está em pt-BR, igual ao app).
     *
     * @param languageTag idioma do aparelho (default: [deviceLanguageTag]).
     * @param supported idiomas do app (default: os declarados em [configure]).
     */
    fun shouldUseBaseTexts(
        languageTag: String? = deviceLanguageTag(),
        supported: List<String> = this.supported,
    ): Boolean = overrideLanguageTag(languageTag, supported) == FactoryLocales.PT_BR

    private val OVERRIDABLE: List<String> get() = listOf(FactoryLocales.PT_BR, FactoryLocales.EN)
}
