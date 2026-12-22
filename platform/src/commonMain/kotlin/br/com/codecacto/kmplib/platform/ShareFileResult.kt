package br.com.codecacto.kmplib.platform

/**
 * Como terminou um envio de arquivo pedido com [ShareHandler.shareFileForResult].
 *
 * O que cada plataforma garante:
 *
 * | | iPhone | Android |
 * |---|---|---|
 * | [SENT] | a pessoa concluiu numa opção da folha | nunca: o sistema não informa |
 * | [HANDED_OFF] | nunca | a pessoa ESCOLHEU um app na folha; o que acontece dentro dele não se sabe |
 * | [CANCELLED] | fechou a folha sem concluir | nunca: não dá para separar de "copiou", por exemplo |
 * | [UNKNOWN] | nunca | voltou ao app sem o sistema dizer que um app foi escolhido (em geral, desistiu) |
 * | [FAILED] | a folha não abriu, ou a opção escolhida falhou | a folha não abriu |
 *
 * Em **todos** eles a folha do sistema já saiu da frente: é seguro fechar a tela que a abriu e
 * descartar os bytes.
 */
enum class ShareFileResult {
    SENT,
    HANDED_OFF,
    CANCELLED,
    UNKNOWN,
    FAILED,
    ;

    /** O arquivo saiu, até onde a plataforma sabe dizer. */
    val isDelivered: Boolean get() = this == SENT || this == HANDED_OFF
}

/** Entrega o resultado UMA vez: folha, volta ao app e tela destruída podem chegar em qualquer ordem. */
internal class ShareResultOnce(private val onResult: (ShareFileResult) -> Unit) {
    private var delivered = false

    fun deliver(result: ShareFileResult): Boolean {
        if (delivered) return false
        delivered = true
        onResult(result)
        return true
    }
}
