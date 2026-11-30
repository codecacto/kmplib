package br.com.codecacto.kmplib.desktopupdate

import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Par Ed25519 gerado no próprio teste; a pública vai no formato do contrato (32 bytes crus em Base64). */
internal class TestKeys {
    val pair: KeyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    /** O X.509 de uma Ed25519 é o prefixo DER de 12 bytes + os 32 bytes da chave. */
    val publicBase64: String = Base64.getEncoder().encodeToString(pair.public.encoded.takeLast(32).toByteArray())

    fun sign(project: String, platform: String, release: DesktopRelease): String {
        val s = Signature.getInstance("Ed25519")
        s.initSign(pair.private)
        s.update(DesktopUpdateSignedPayload.canonicalBytes(project, platform, release))
        return Base64.getEncoder().encodeToString(s.sign())
    }
}

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xFF) }

internal fun signedRelease(
    keys: TestKeys,
    content: ByteArray,
    versionCode: Int = 37,
    url: String = "https://downloads.codecacto.com.br/statushub/1.0.37/StatusHub-1.0.37.msi",
    project: String = "statushub",
): DesktopRelease {
    val semAssinatura = DesktopRelease(versionCode, "1.0.$versionCode", url, sha256Hex(content), content.size.toLong(), "x")
    return semAssinatura.copy(signature = keys.sign(project, "windows", semAssinatura))
}

class UpdateVerifierTest {

    private val keys = TestKeys()
    private val conteudo = "MSI de mentira".repeat(100).toByteArray()

    @Test
    fun `assinatura certa com a chave certa e valida`() {
        val r = signedRelease(keys, conteudo)
        assertEquals(VerificationResult.Valid, UpdateVerifier(listOf(keys.publicBase64)).verifySignature("statushub", "windows", r))
    }

    @Test
    fun `qualquer das chaves da lista serve (rotacao)`() {
        val outra = TestKeys()
        val r = signedRelease(keys, conteudo)
        assertEquals(
            VerificationResult.Valid,
            UpdateVerifier(listOf(outra.publicBase64, keys.publicBase64)).verifySignature("statushub", "windows", r),
        )
    }

    @Test
    fun `manifesto adulterado e recusado`() {
        val r = signedRelease(keys, conteudo)
        val v = UpdateVerifier(listOf(keys.publicBase64))
        val bad = VerificationResult.Invalid(VerificationFailure.BAD_SIGNATURE)
        assertEquals(bad, v.verifySignature("statushub", "windows", r.copy(url = "https://evil.example/x.msi")))
        assertEquals(bad, v.verifySignature("statushub", "windows", r.copy(sha256 = "b".repeat(64))))
        assertEquals(bad, v.verifySignature("statushub", "windows", r.copy(sizeBytes = r.sizeBytes + 1)))
        assertEquals(bad, v.verifySignature("outro-projeto", "windows", r))
    }

    @Test
    fun `chave errada e recusada`() {
        val r = signedRelease(keys, conteudo)
        assertEquals(
            VerificationResult.Invalid(VerificationFailure.BAD_SIGNATURE),
            UpdateVerifier(listOf(TestKeys().publicBase64)).verifySignature("statushub", "windows", r),
        )
    }

    @Test
    fun `assinatura sem forma e chave invalida`() {
        val r = signedRelease(keys, conteudo)
        val v = UpdateVerifier(listOf(keys.publicBase64))
        assertEquals(
            VerificationResult.Invalid(VerificationFailure.MALFORMED),
            v.verifySignature("statushub", "windows", r.copy(signature = "não é base64")),
        )
        assertEquals(
            VerificationResult.Invalid(VerificationFailure.MALFORMED),
            v.verifySignature("statushub", "windows", r.copy(signature = Base64.getEncoder().encodeToString(ByteArray(10)))),
        )
        assertEquals(
            VerificationResult.Invalid(VerificationFailure.NO_TRUSTED_KEY),
            UpdateVerifier(listOf("curta")).verifySignature("statushub", "windows", r),
        )
        assertNull(UpdateVerifier.decodePublicKey("AAAA"))
        assertNotNull(UpdateVerifier.decodePublicKey(keys.publicBase64))
    }

    @Test
    fun `a chave da fabrica do contrato e uma Ed25519 valida`() {
        assertNotNull(UpdateVerifier.decodePublicKey("ja9XAipJtPNKlpDPhKSBn1NcVXE5+qBtCwkmj/58oNk="))
    }

    @Test
    fun `hash certo, hash errado, tamanho errado e arquivo ausente`() {
        val dir = Files.createTempDirectory("verif")
        val arquivo = dir.resolve("37.msi")
        Files.write(arquivo, conteudo)
        val r = signedRelease(keys, conteudo)
        val v = UpdateVerifier(listOf(keys.publicBase64))
        assertEquals(VerificationResult.Valid, v.verifyFile(arquivo, r))

        val adulterado = conteudo.copyOf().also { it[0] = (it[0] + 1).toByte() }
        Files.write(arquivo, adulterado)
        assertEquals(VerificationResult.Invalid(VerificationFailure.HASH_MISMATCH), v.verifyFile(arquivo, r))

        Files.write(arquivo, conteudo + byteArrayOf(1))
        assertEquals(VerificationResult.Invalid(VerificationFailure.SIZE_MISMATCH), v.verifyFile(arquivo, r))

        assertEquals(VerificationResult.Invalid(VerificationFailure.FILE_MISSING), v.verifyFile(dir.resolve("nada.msi"), r))
    }

    @Test
    fun `authenticode - valido, de outro emissor, invalido e indisponivel`() {
        val arquivo: Path = Files.createTempFile("auth", ".msi")
        fun verifier(saida: String?) = UpdateVerifier(
            listOf(keys.publicBase64),
            requireHttps = true,
            commandRunner = { _, _ -> saida?.let { CommandResult(0, it) } },
        )
        val subject = "CN=CodeCacto Tecnologia LTDA, O=CodeCacto Tecnologia LTDA, C=BR"
        assertEquals(
            VerificationResult.Valid,
            verifier("STATUS=Valid\r\nSUBJECT=$subject\r\n").verifyAuthenticode(arquivo, "CodeCacto Tecnologia LTDA"),
        )
        assertEquals(
            VerificationResult.Valid,
            verifier("STATUS=Valid\nSUBJECT=$subject\n").verifyAuthenticode(arquivo, subject),
        )
        assertEquals(
            VerificationResult.Invalid(VerificationFailure.AUTHENTICODE_SUBJECT_MISMATCH),
            verifier("STATUS=Valid\nSUBJECT=CN=Outra Empresa\n").verifyAuthenticode(arquivo, "CodeCacto Tecnologia LTDA"),
        )
        assertEquals(
            VerificationResult.Invalid(VerificationFailure.AUTHENTICODE_INVALID),
            verifier("STATUS=NotSigned\nSUBJECT=\n").verifyAuthenticode(arquivo, "CodeCacto Tecnologia LTDA"),
        )
        assertEquals(
            VerificationResult.Invalid(VerificationFailure.AUTHENTICODE_UNAVAILABLE),
            verifier(null).verifyAuthenticode(arquivo, "CodeCacto Tecnologia LTDA"),
        )
    }

    @Test
    fun `comando do PowerShell vai codificado em UTF-16LE e aspas simples se dobram`() {
        val cmd = powerShellCommand("Write-Output 'á'")
        assertEquals("-EncodedCommand", cmd[cmd.size - 2])
        assertEquals("Write-Output 'á'", String(Base64.getDecoder().decode(cmd.last()), Charsets.UTF_16LE))
        assertEquals("'C:\\Users\\D''Ávila\\x.msi'", psQuote("C:\\Users\\D'Ávila\\x.msi"))
        assertEquals("'a\u2019\u2019b'", psQuote("a\u2019b"))
        assertTrue(UpdateVerifier.authenticodeSubjectMatches("CN=Acme, O=Acme", "Acme"))
        assertTrue(UpdateVerifier.authenticodeSubjectMatches("CN=Acme, O=Acme", "CN=Acme"))
        assertFalse(UpdateVerifier.authenticodeSubjectMatches("CN=Acme Falsa, O=Acme", "Acme"))
        assertFalse(UpdateVerifier.authenticodeSubjectMatches("", "Acme"))
    }
}
