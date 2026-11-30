package br.com.codecacto.kmplib.desktopupdate

import br.com.codecacto.kmplib.core.util.AppLogger
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Por que uma conferência recusou. */
enum class VerificationFailure {
    /** Nenhuma chave pública utilizável na configuração. */
    NO_TRUSTED_KEY,

    /** A JVM não tem Ed25519 (no JDK ≤ 21: faltou `jdk.crypto.ec` no jlink do app). */
    CRYPTO_UNAVAILABLE,

    /** Release sem forma (ver [DesktopRelease.formatIssues]) ou assinatura que não é Base64 de 64 bytes. */
    MALFORMED,

    /** A assinatura não confere com nenhuma das chaves aceitas. */
    BAD_SIGNATURE,

    /** O arquivo não existe. */
    FILE_MISSING,

    /** Tamanho do arquivo diferente do manifesto. */
    SIZE_MISMATCH,

    /** SHA-256 do arquivo diferente do manifesto. */
    HASH_MISMATCH,

    /** `Get-AuthenticodeSignature` não respondeu (PowerShell barrado). */
    AUTHENTICODE_UNAVAILABLE,

    /** Status diferente de `Valid`. */
    AUTHENTICODE_INVALID,

    /** Assinado, mas por outro emissor. */
    AUTHENTICODE_SUBJECT_MISMATCH,
}

/** Resultado de uma conferência. */
sealed interface VerificationResult {
    data object Valid : VerificationResult
    data class Invalid(val failure: VerificationFailure) : VerificationResult
}

/** Executa um comando e devolve saída/código, ou `null` se nem começou. Costura para teste. */
internal fun interface CommandRunner {
    fun run(command: List<String>, timeoutMillis: Long): CommandResult?
}

internal data class CommandResult(val exitCode: Int, val stdout: String)

internal object SystemCommandRunner : CommandRunner {
    override fun run(command: List<String>, timeoutMillis: Long): CommandResult? = try {
        val p = ProcessBuilder(command).redirectErrorStream(true).start()
        p.outputStream.close()
        val saida = StringBuilder()
        val leitor = Thread {
            runCatching { saida.append(p.inputStream.readBytes().toString(StandardCharsets.UTF_8)) }
        }.apply { isDaemon = true; start() }
        if (!p.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
            p.destroyForcibly()
            null
        } else {
            leitor.join(2_000)
            CommandResult(p.exitValue(), synchronized(saida) { saida.toString() })
        }
    } catch (e: Exception) {
        null
    }
}

/**
 * As conferências que acontecem ANTES de qualquer coisa rodar (contrato v1, §1):
 * 1. [verifySignature] — assinatura Ed25519 da mensagem canônica com qualquer das chaves aceitas, antes de baixar;
 * 2. [verifyFile] — tamanho e SHA-256 do MSI baixado (de novo logo antes de instalar);
 * 3. [verifyAuthenticode] — opcional, quando o MSI é assinado com certificado de código.
 *
 * É o que impede quem tomar o servidor de arquivos de mandar um executável a todos os PCs dos clientes: sem a
 * chave privada (que só existe no servidor da fábrica), não há manifesto que passe.
 */
class UpdateVerifier internal constructor(
    publicKeysBase64: List<String>,
    private val requireHttps: Boolean,
    private val commandRunner: CommandRunner,
    private val tools: WindowsTools = WindowsTools(),
) {
    constructor(publicKeysBase64: List<String>) : this(publicKeysBase64, true, SystemCommandRunner)

    /** `null` = provedor Ed25519 ausente na JVM; lista vazia = nenhuma chave válida. */
    private val keys: List<PublicKey>? = parseKeys(publicKeysBase64)

    fun verifySignature(project: String, platform: String, release: DesktopRelease): VerificationResult {
        if (release.formatIssues(requireHttps).isNotEmpty()) return VerificationResult.Invalid(VerificationFailure.MALFORMED)
        val chaves = keys ?: return VerificationResult.Invalid(VerificationFailure.CRYPTO_UNAVAILABLE)
        if (chaves.isEmpty()) return VerificationResult.Invalid(VerificationFailure.NO_TRUSTED_KEY)
        val assinatura = runCatching { Base64.getDecoder().decode(release.signature.trim()) }.getOrNull()
        if (assinatura == null || assinatura.size != ED25519_SIGNATURE_BYTES) {
            return VerificationResult.Invalid(VerificationFailure.MALFORMED)
        }
        val mensagem = runCatching { DesktopUpdateSignedPayload.canonicalBytes(project, platform, release) }.getOrNull()
            ?: return VerificationResult.Invalid(VerificationFailure.MALFORMED)
        for (chave in chaves) {
            val ok = try {
                Signature.getInstance(ED25519).run {
                    initVerify(chave)
                    update(mensagem)
                    verify(assinatura)
                }
            } catch (e: GeneralSecurityException) {
                false
            }
            if (ok) return VerificationResult.Valid
        }
        return VerificationResult.Invalid(VerificationFailure.BAD_SIGNATURE)
    }

    /** Tamanho + SHA-256 do arquivo contra o manifesto. Bloqueante (lê o arquivo): chame fora da thread de UI. */
    fun verifyFile(file: Path, release: DesktopRelease): VerificationResult {
        if (!Files.isRegularFile(file)) return VerificationResult.Invalid(VerificationFailure.FILE_MISSING)
        val tamanho = runCatching { Files.size(file) }.getOrNull()
            ?: return VerificationResult.Invalid(VerificationFailure.FILE_MISSING)
        if (tamanho != release.sizeBytes) return VerificationResult.Invalid(VerificationFailure.SIZE_MISMATCH)
        val hash = runCatching { Files.newInputStream(file).use { sha256Hex(it) } }.getOrNull()
            ?: return VerificationResult.Invalid(VerificationFailure.FILE_MISSING)
        return if (MessageDigest.isEqual(
                hash.toByteArray(StandardCharsets.US_ASCII),
                release.sha256.toByteArray(StandardCharsets.US_ASCII),
            )
        ) VerificationResult.Valid else VerificationResult.Invalid(VerificationFailure.HASH_MISMATCH)
    }

    /**
     * Authenticode pelo `Get-AuthenticodeSignature` do PowerShell (a API oficial do Windows por trás é a
     * `WinVerifyTrust`): exige `Status = Valid` e o emissor esperado. [expectedSubject] casa com o *subject*
     * inteiro (`CN=…, O=…, C=BR`) ou só com o valor do `CN`. Comando por `-EncodedCommand` (sem problema de
     * aspas no caminho).
     */
    fun verifyAuthenticode(file: Path, expectedSubject: String): VerificationResult {
        val script = buildString {
            append("[Console]::OutputEncoding = [System.Text.Encoding]::UTF8\n")
            append("\$s = Get-AuthenticodeSignature -LiteralPath ").append(psQuote(file.toAbsolutePath().toString())).append('\n')
            append("'STATUS=' + \$s.Status\n")
            append("'SUBJECT=' + \$s.SignerCertificate.Subject\n")
        }
        val r = commandRunner.run(powerShellCommand(script, tools.powerShell), AUTHENTICODE_TIMEOUT_MILLIS)
            ?: return VerificationResult.Invalid(VerificationFailure.AUTHENTICODE_UNAVAILABLE)
        val linhas = r.stdout.lines().map { it.trim() }
        val status = linhas.firstOrNull { it.startsWith("STATUS=") }?.removePrefix("STATUS=")
            ?: return VerificationResult.Invalid(VerificationFailure.AUTHENTICODE_UNAVAILABLE)
        if (!status.equals("Valid", ignoreCase = true)) {
            return VerificationResult.Invalid(VerificationFailure.AUTHENTICODE_INVALID)
        }
        val subject = linhas.firstOrNull { it.startsWith("SUBJECT=") }?.removePrefix("SUBJECT=").orEmpty()
        return if (authenticodeSubjectMatches(subject, expectedSubject)) VerificationResult.Valid
        else VerificationResult.Invalid(VerificationFailure.AUTHENTICODE_SUBJECT_MISMATCH)
    }

    companion object {
        const val ED25519: String = "Ed25519"
        const val ED25519_SIGNATURE_BYTES: Int = 64
        const val ED25519_PUBLIC_KEY_BYTES: Int = 32
        private const val AUTHENTICODE_TIMEOUT_MILLIS = 30_000L
        private const val TAG = "DesktopUpdate"

        /** Prefixo DER do `SubjectPublicKeyInfo` de uma chave Ed25519 (RFC 8410): basta concatenar os 32 bytes. */
        private val X509_ED25519_PREFIX = byteArrayOf(
            0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00,
        )

        /** Chave pública Ed25519 a partir dos 32 bytes crus em Base64. `null` se não for uma. */
        fun decodePublicKey(base64: String): PublicKey? {
            val raw = runCatching { Base64.getDecoder().decode(base64.trim()) }.getOrNull() ?: return null
            if (raw.size != ED25519_PUBLIC_KEY_BYTES) return null
            return runCatching {
                KeyFactory.getInstance(ED25519).generatePublic(X509EncodedKeySpec(X509_ED25519_PREFIX + raw))
            }.getOrNull()
        }

        private fun parseKeys(base64s: List<String>): List<PublicKey>? {
            val disponivel = runCatching { KeyFactory.getInstance(ED25519); Signature.getInstance(ED25519) }.isSuccess
            if (!disponivel) {
                AppLogger.e(TAG, "A JVM não tem Ed25519 — inclua o módulo jdk.crypto.ec no jlink do app.")
                return null
            }
            return base64s.mapNotNull { decodePublicKey(it) }
        }

        internal fun sha256Hex(input: InputStream): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                if (n > 0) md.update(buffer, 0, n)
            }
            return md.digest().joinToString("") { "%02x".format(it.toInt() and 0xFF) }
        }

        internal fun authenticodeSubjectMatches(subject: String, expected: String): Boolean {
            val s = subject.trim()
            val e = expected.trim()
            if (s.isEmpty() || e.isEmpty()) return false
            if (s.equals(e, ignoreCase = true)) return true
            val cn = s.split(',').map { it.trim() }.firstOrNull { it.startsWith("CN=", ignoreCase = true) }
                ?.substring(3)?.trim()?.removeSurrounding("\"")
            return cn != null && cn.equals(e.removePrefix("CN=").trim(), ignoreCase = true)
        }
    }
}

/**
 * Aspas simples do PowerShell: nada dentro é interpretado (nem `$`, nem crase); a aspa simples se dobra. O
 * PowerShell também trata as aspas tipográficas (U+2018..U+201B) como aspa simples, então elas se dobram igual.
 */
internal fun psQuote(value: String): String {
    val sb = StringBuilder(value.length + 2).append('\'')
    for (c in value) {
        sb.append(c)
        if (c == '\'' || c in '\u2018'..'\u201B') sb.append(c)
    }
    return sb.append('\'').toString()
}

/**
 * `<%SystemRoot%>\System32\WindowsPowerShell\v1.0\powershell.exe … -EncodedCommand <UTF-16LE em Base64>` — caminho
 * absoluto (nunca pelo `PATH`) e um comando que não sofre com aspas nem espaços.
 */
internal fun powerShellCommand(
    script: String,
    powerShellPath: String = WindowsTools().powerShell,
    hidden: Boolean = true,
): List<String> = buildList {
    add(powerShellPath)
    add("-NoProfile")
    add("-NonInteractive")
    add("-ExecutionPolicy")
    add("Bypass")
    if (hidden) {
        add("-WindowStyle")
        add("Hidden")
    }
    add("-EncodedCommand")
    add(Base64.getEncoder().encodeToString(script.toByteArray(StandardCharsets.UTF_16LE)))
}
