package br.com.codecacto.kmplib.desktopupdate

import io.ktor.client.HttpClient
import java.nio.file.Path
import java.nio.file.Paths

/**
 * Configuração do atualizador desktop (contrato v1). Montada no `main()` do app, depois do
 * `initKmpLibCore(DesktopAppInfo(...))`.
 *
 * ```kotlin
 * val config = DesktopUpdateConfig(
 *     projectSlug = "statushub",
 *     currentVersionCode = DesktopBuildConfig.DESKTOP_BUILD,          // o 3º campo da versão do MSI
 *     publicKeysBase64 = listOf("ja9XAipJtPNKlpDPhKSBn1NcVXE5+qBtCwkmj/58oNk="),
 *     appDataDirectory = DesktopAppContext.appDataDirectory(),
 *     executablePath = DesktopUpdateConfig.currentExecutablePath(),
 *     httpClient = createHttpClient(),
 *     relaunchArgs = listOf("--bandeja"),
 * )
 * ```
 *
 * @param projectSlug slug do projeto na central (`?project=`).
 * @param currentVersionCode a versão instalada = o 3º campo da versão do MSI (`DESKTOP_BUILD`), ≤ 65535.
 * @param publicKeysBase64 chaves públicas Ed25519 aceitas, 32 bytes crus em Base64. É uma LISTA para a
 *   rotação: publica-se o app com a nova e a velha, e só depois a esteira passa a assinar com a nova.
 * @param appDataDirectory a pasta de dados do app (`DesktopAppContext.appDataDirectory()`); a lib usa
 *   `<appDataDirectory>/atualizacao/`. Nunca a pasta do programa (o *upgrade* apaga).
 * @param executablePath o `.exe` do app, reaberto depois da troca. `null` = não reabre (o resultado fica
 *   gravado e é lido na próxima abertura). [currentExecutablePath] descobre o do jpackage.
 * @param httpClient cliente da consulta e do relatório (`createHttpClient()` do core). O MSI é baixado por
 *   `HttpURLConnection`, fora dele, porque o teto de tempo do cliente vale para a chamada inteira.
 * @param channel canal (`estavel`/`beta`).
 * @param platform `windows` (único com instalador hoje).
 * @param relaunchArgs argumentos da reabertura (ex.: `--bandeja`); a lib acrescenta `--atualizado <código>`. Só
 *   `A-Z a-z 0-9 . _ = : / -` ([MsiInstaller.isSafeRelaunchArg]) — outro caractere é recusado no `init`.
 * @param adminApiBaseUrl base da central.
 * @param expectedAuthenticodeSubject quando o MSI for assinado com certificado de código, o *subject* (ou só
 *   o CN) esperado; a lib exige `Get-AuthenticodeSignature` = `Valid` e esse emissor. `null` = não confere.
 * @param maxBytesPerSecond teto de banda do download (totem em rede fraca); `null` = sem teto.
 * @param checkIntervalMillis intervalo entre consultas. Padrão 6 h.
 * @param onFailure recebe cada falha (sem PII) para o relatório de erros do app (GlitchTip). A lib também
 *   loga pelo `AppLogger`.
 */
data class DesktopUpdateConfig(
    val projectSlug: String,
    val currentVersionCode: Int,
    val publicKeysBase64: List<String>,
    val appDataDirectory: Path,
    val executablePath: Path?,
    val httpClient: HttpClient,
    val channel: DesktopUpdateChannel = DesktopUpdateChannel.STABLE,
    val platform: String = PLATFORM_WINDOWS,
    val relaunchArgs: List<String> = emptyList(),
    val adminApiBaseUrl: String = DEFAULT_ADMIN_API_BASE_URL,
    val expectedAuthenticodeSubject: String? = null,
    val maxBytesPerSecond: Long? = null,
    val checkIntervalMillis: Long = UpdateBackoff.CHECK_INTERVAL_MILLIS,
    val onFailure: ((DesktopUpdateFailure) -> Unit)? = null,
) {
    init {
        require(projectSlug.isNotBlank()) { "projectSlug vazio" }
        require(currentVersionCode in 0..DesktopRelease.MAX_MSI_BUILD) { "currentVersionCode fora de 0..65535" }
        require(publicKeysBase64.isNotEmpty()) { "sem chave pública: o atualizador não instala nada sem conferir" }
        require(checkIntervalMillis >= 60_000) { "checkIntervalMillis menor que 1 minuto" }
        // Vão para dentro do script de troca (inclusive o `.cmd`, onde aspa, `&`, `|`, `%` mudariam a linha).
        require(relaunchArgs.all { MsiInstaller.isSafeRelaunchArg(it) }) {
            "relaunchArgs só com A-Z a-z 0-9 . _ = : / -"
        }
    }

    companion object {
        const val DEFAULT_ADMIN_API_BASE_URL: String = "https://admin-api.codecacto.com.br"
        const val PLATFORM_WINDOWS: String = "windows"

        /**
         * O `.exe` do app instalado pelo jpackage: a propriedade `jpackage.app-path` que o lançador põe na JVM
         * e, na falta dela, o comando do processo atual. `null` quando roda fora do pacote (`gradlew run`
         * devolve o `java.exe`, que não serve para reabrir — aí também é `null`).
         */
        fun currentExecutablePath(): Path? {
            System.getProperty("jpackage.app-path")?.takeIf { it.isNotBlank() }?.let { return Paths.get(it) }
            val cmd = ProcessHandle.current().info().command().orElse(null) ?: return null
            val nome = Paths.get(cmd).fileName?.toString()?.lowercase().orEmpty()
            if (nome == "java.exe" || nome == "javaw.exe" || nome == "java") return null
            return Paths.get(cmd)
        }
    }
}
