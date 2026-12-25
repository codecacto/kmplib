package br.com.codecacto.kmplib.platform

import br.com.codecacto.kmplib.core.text.withoutLoneSurrogates

// Os links que o iPhone abre, montados em código comum para o teste rodar em qualquer máquina.

private const val HEX = "0123456789ABCDEF"

/**
 * Codifica um VALOR para dentro de um link: só os caracteres não reservados da RFC 3986 (§2.3) passam;
 * o resto vira `%XX` dos bytes UTF-8. Diferente do `URLQueryAllowedCharacterSet` da Apple, que serve para
 * a consulta inteira e por isso deixa `&`, `=`, `+` e `?` passarem: no meio de um valor eles o cortam.
 */
internal fun encodeUrlComponent(value: String): String = buildString(value.length) {
    for (byte in value.withoutLoneSurrogates().encodeToByteArray()) {
        val code = byte.toInt() and 0xFF
        val char = code.toChar()
        if (char in 'a'..'z' || char in 'A'..'Z' || char in '0'..'9' || char in "-._~") {
            append(char)
        } else {
            append('%').append(HEX[code shr 4]).append(HEX[code and 0x0F])
        }
    }
}

/** RFC 6068: `@` e a vírgula entre destinatários ficam literais; o resto de cada endereço é codificado. */
internal fun mailtoUri(to: String, subject: String, body: String): String {
    val recipients = to.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        .joinToString(",") { encodeUrlComponent(it).replace("%40", "@") }
    val params = buildList {
        if (subject.isNotEmpty()) add("subject=${encodeUrlComponent(subject)}")
        if (body.isNotEmpty()) add("body=${encodeUrlComponent(body)}")
    }
    return "mailto:$recipients" + if (params.isEmpty()) "" else params.joinToString("&", prefix = "?")
}

internal fun telUri(phoneNumber: String): String = "tel:" + phoneNumber.filter { it in '0'..'9' || it == '+' }

internal fun whatsAppUri(phone: String, message: String): String =
    "https://api.whatsapp.com/send?phone=${phone.filter { it in '0'..'9' }}&text=${encodeUrlComponent(message)}"

internal fun appleMapsUri(query: String): String = "maps://?q=${encodeUrlComponent(query)}"

internal fun googleMapsUri(query: String): String =
    "https://www.google.com/maps/search/?api=1&query=${encodeUrlComponent(query)}"
