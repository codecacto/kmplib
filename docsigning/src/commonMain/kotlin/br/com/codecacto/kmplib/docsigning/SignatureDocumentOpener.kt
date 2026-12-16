package br.com.codecacto.kmplib.docsigning

import br.com.codecacto.kmplib.core.text.takeSafe
import br.com.codecacto.kmplib.platform.FileOpenResult
import br.com.codecacto.kmplib.platform.FileOpener
import br.com.codecacto.kmplib.platform.ShareHandler
import br.com.codecacto.kmplib.platform.getFileOpener
import br.com.codecacto.kmplib.platform.getShareHandler

/** Qual PDF da assinatura se abre. */
enum class SignatureDocumentKind {
    /** O PDF com a assinatura carimbada e a página de registro (`signedSha256`). */
    SIGNED,

    /** O PDF original congelado, o que o cliente recebeu (`originalSha256`). */
    ORIGINAL,
}

/** Desfecho de [openSignatureDocument]. */
enum class SignatureDocumentOpenResult {
    /** Abriu no visualizador do sistema. */
    OPENED,

    /** Nenhum visualizador no aparelho: foi para a folha de compartilhar (a pessoa escolhe onde abrir/salvar). */
    SHARED,

    /** Os bytes não são um PDF (ex.: a página de erro de um proxy) — nada foi aberto. */
    NOT_A_PDF,

    /** Não deu para gravar o temporário ou apresentar. */
    FAILED,
}

/**
 * Abre o PDF da assinatura (bytes que o app baixou da rota DELE, com o token da sessão) no **visualizador do sistema**
 * — o caminho oficial de cada plataforma, pelo [FileOpener] do `kmplib-platform`:
 * - **Android:** `ACTION_VIEW` com URI do FileProvider da lib e leitura temporária (`cacheDir/shared_files`, varrido
 *   pelo `clearKmpLibTemporaryFiles`);
 * - **iOS:** `QLPreviewController` (Quick Look), com o compartilhar/salvar em Arquivos do sistema; o temporário sai
 *   quando a pré-visualização fecha.
 *
 * Sem visualizador no aparelho, cai na folha de compartilhar ([SignatureDocumentOpenResult.SHARED]). Antes de tudo,
 * confere a assinatura `%PDF-` dos bytes: um HTML de erro gravado como `.pdf` abriria um visualizador vazio.
 *
 * Quem quer o PDF DENTRO da tela usa o `PdfViewer` do `kmplib-pdf` com `PdfSource.Bytes(bytes)`.
 *
 * Chame na thread principal (o clique do botão): a gravação é pequena e a apresentação é de UI.
 *
 * @param documentTitle título do documento ("Contrato de locação nº 123"); vira o nome do arquivo — não vai para log.
 * @param texts para o sufixo do assinado no idioma da tela ("… - assinado.pdf").
 */
fun openSignatureDocument(
    bytes: ByteArray,
    documentTitle: String,
    kind: SignatureDocumentKind,
    texts: SignatureTexts = SignatureTexts(),
    opener: FileOpener = getFileOpener(),
    shareHandler: () -> ShareHandler = { getShareHandler() },
): SignatureDocumentOpenResult {
    if (!looksLikePdf(bytes)) return SignatureDocumentOpenResult.NOT_A_PDF
    val nome = signatureDocumentFileName(documentTitle, kind, texts.signedFileSuffix)
    return when (opener.open(bytes, nome, PDF_MIME_TYPE)) {
        FileOpenResult.Opened -> SignatureDocumentOpenResult.OPENED
        FileOpenResult.NoAppAvailable -> try {
            shareHandler().shareFile(bytes, nome, PDF_MIME_TYPE, documentTitle)
            SignatureDocumentOpenResult.SHARED
        } catch (_: Exception) {
            SignatureDocumentOpenResult.FAILED
        }
        FileOpenResult.Failed -> SignatureDocumentOpenResult.FAILED
    }
}

/** `application/pdf`. */
const val PDF_MIME_TYPE: String = "application/pdf"

/**
 * Nome de arquivo do PDF: o título sem caracteres proibidos em sistema de arquivos (`/ \ : * ? " < > |` e controle),
 * espaços colapsados, até 80 caracteres; branco vira `documento`. O assinado ganha ` - <sufixo>`; termina em `.pdf`.
 */
fun signatureDocumentFileName(
    documentTitle: String,
    kind: SignatureDocumentKind,
    signedSuffix: String = SignatureTexts().signedFileSuffix,
): String {
    val base = limpar(documentTitle).removeSuffix(".pdf").removeSuffix(".PDF").trim().takeSafe(MAX_NAME).trim()
        .ifEmpty { "documento" }
    val sufixo = limpar(signedSuffix)
    val nome = if (kind == SignatureDocumentKind.SIGNED && sufixo.isNotEmpty()) "$base - $sufixo" else base
    return "$nome.pdf"
}

/** (Par do `looksLikePdf` do `kmplib-pdf`, sem arrastar o módulo de PDF.) Os bytes trazem a assinatura `%PDF-` (pode haver BOM/espaço antes, como o leitor de PDF tolera). */
internal fun looksLikePdf(bytes: ByteArray): Boolean {
    val limite = minOf(bytes.size, 1024)
    val cabeca = PDF_MAGIC
    var i = 0
    while (i + cabeca.size <= limite) {
        var casa = true
        for (j in cabeca.indices) {
            if (bytes[i + j] != cabeca[j]) {
                casa = false
                break
            }
        }
        if (casa) return true
        i++
    }
    return false
}

private val PDF_MAGIC = "%PDF-".encodeToByteArray()
private const val MAX_NAME = 80
private val PROIBIDOS = setOf('/', '\\', ':', '*', '?', '"', '<', '>', '|')

private fun limpar(texto: String): String = buildString {
    for (c in texto) {
        if (c in PROIBIDOS || c.isISOControl()) append(' ') else append(c)
    }
}.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
