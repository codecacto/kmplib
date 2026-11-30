package br.com.codecacto.kmplib.desktopupdate

/**
 * A mensagem que a esteira assina com a chave Ed25519 da fábrica e que o app confere (contrato v1, §1).
 *
 * São **8 linhas**, unidas por `\n`, **sem** `\n` no fim, em UTF-8:
 * ```
 * codecacto-desktop-update-v1
 * <project>
 * <platform>
 * <versionCode>      decimal, sem zeros à esquerda
 * <versionName>
 * <url>
 * <sha256>           64 hex minúsculos
 * <tamanho>          bytes, decimal
 * ```
 * O **canal não entra**: a promoção beta → estável não reassina. As notas também não (texto livre, editável).
 *
 * Mudar um byte aqui invalida todas as releases já publicadas — por isso o cabeçalho tem versão (`-v1`).
 */
object DesktopUpdateSignedPayload {

    const val HEADER: String = "codecacto-desktop-update-v1"

    /**
     * A mensagem canônica. Lança [IllegalArgumentException] se algum campo tiver quebra de linha (aí a
     * mensagem deixaria de ser inequívoca) ou se [project]/[platform] vierem vazios.
     */
    fun canonical(project: String, platform: String, release: DesktopRelease): String {
        require(project.isNotBlank() && platform.isNotBlank()) { "project/platform vazios" }
        val linhas = listOf(
            HEADER,
            project,
            platform,
            release.versionCode.toString(),
            release.versionName,
            release.url,
            release.sha256,
            release.sizeBytes.toString(),
        )
        require(linhas.none { it.contains('\n') || it.contains('\r') }) { "campo com quebra de linha" }
        return linhas.joinToString("\n")
    }

    /** [canonical] em bytes UTF-8 — o que de fato se assina. */
    fun canonicalBytes(project: String, platform: String, release: DesktopRelease): ByteArray =
        canonical(project, platform, release).encodeToByteArray()
}
