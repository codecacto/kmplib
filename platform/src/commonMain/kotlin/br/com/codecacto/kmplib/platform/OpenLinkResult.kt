package br.com.codecacto.kmplib.platform

/**
 * O que aconteceu com um link entregue ao sistema pelas variantes `…ForResult` do [UrlLauncher].
 *
 * Fala só da ENTREGA: [OPENED] quer dizer que algum app aceitou o link, não que a mensagem foi enviada
 * nem que a ligação foi feita. No WhatsApp o link é `https`: sem o aplicativo instalado quem abre é o
 * navegador, e o resultado também é [OPENED].
 *
 * Para decidir se a tela avisa, use [couldNotOpen]: só ele separa a falha de quem desistiu.
 */
enum class OpenLinkResult {
    /** Um app (ou o navegador) aceitou o link. */
    OPENED,

    /** Nenhum app do aparelho abre esse tipo de link (sem e-mail configurado, sem discador, sem navegador). */
    NO_APP,

    /** O texto não é um endereço que dê para abrir (sem `https://`, malformado). */
    INVALID_LINK,

    /** App infantil: o adulto não passou pelo portão de pais. Não é erro, não avise. */
    CANCELLED,

    /** O sistema recusou por outro motivo. O tipo do erro está no log, sem o link. */
    FAILED,

    /** Implementação escrita à mão (dublê) que não sabe dizer. Não avise. */
    UNKNOWN,
    ;

    /** Nada abriu e a pessoa está esperando: é a hora de a tela avisar. */
    val couldNotOpen: Boolean get() = this == NO_APP || this == INVALID_LINK || this == FAILED
}

/** O sistema não achou quem abrisse [url]: por falta de app ou porque nem endereço é. */
internal fun unresolvedLinkResult(url: String): OpenLinkResult =
    if (urlForLog(url) == INVALID_URL_FOR_LOG) OpenLinkResult.INVALID_LINK else OpenLinkResult.NO_APP
