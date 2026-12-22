package br.com.codecacto.kmplib.core.util

/**
 * Logger multiplataforma para Android e iOS.
 *
 * Uso:
 * ```kotlin
 * AppLogger.d("MinhaTag", "Mensagem de debug")
 * AppLogger.e("MinhaTag", "Erro", exception)
 * ```
 *
 * **O texto do erro só sai em build de depuração** (2.403.0). Mensagem de exceção é escrita por terceiro (a
 * loja, o servidor, o sistema) e pode trazer id de conta, endereço ou dado digitado; em release saem o tipo do
 * erro, o das causas e, no Android e no desktop, as linhas de código. Isso vale para o `throwable`: quem escreve
 * a `message` continua responsável por não pôr `e.message` nela.
 */
enum class Level {
    DEBUG,
    INFO,
    WARN,
    ERROR
}

/** `RemoteException <- IOException`: os tipos da cadeia, sem nenhuma mensagem. */
internal fun errorTypes(throwable: Throwable): String {
    val types = mutableListOf<String>()
    var current: Throwable? = throwable
    // O limite protege de causa circular.
    while (current != null && types.size < 5) {
        types += current::class.simpleName ?: "Throwable"
        current = current.cause
    }
    return types.joinToString(" <- ")
}

expect object AppLogger {
    fun d(tag: String, message: String)
    fun e(tag: String, message: String, throwable: Throwable? = null)
    fun i(tag: String, message: String)
    fun w(tag: String, message: String, throwable: Throwable? = null)
    fun setMinLevel(level: Level)
    fun getMinLevel(): Level
}
