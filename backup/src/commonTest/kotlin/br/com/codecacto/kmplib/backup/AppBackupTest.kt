@file:OptIn(kotlin.time.ExperimentalTime::class)

package br.com.codecacto.kmplib.backup

import kotlinx.coroutines.test.runTest
import kotlin.time.Clock
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AppBackupTest {

    private class Source(override val appSlug: String = "meu-dizimo", override val schemaVersion: Int = 3) : BackupSource {
        override val appVersion = "1.2.0"
        var stored = """{"lancamentos":[1,2]}"""
        var files = mapOf("comprovante-1.jpg" to byteArrayOf(1, 2, 3))
        var migratedFrom: Int? = null
        var failReplace = false
        override suspend fun exportData() = stored
        override suspend fun exportAttachments() = files
        override suspend fun migrate(data: String, fromSchema: Int): String { migratedFrom = fromSchema; return data.replace("lancamentos", "lancamentos_v3") }
        override suspend fun replaceAll(data: String, attachments: Map<String, ByteArray>) {
            if (failReplace) error("transação desfeita")
            stored = data; files = attachments
        }
    }

    private val clock = object : Clock { override fun now() = Instant.parse("2026-11-11T15:00:00Z") }

    @Test
    fun `zip e padrao e ida e volta`() {
        val entries = listOf("manifesto.json" to "{}".encodeToByteArray(), "anexos/ç.jpg" to ByteArray(1000) { it.toByte() })
        val zip = ZipStore.write(entries)
        // Assinaturas PK: local no início, fim do diretório no fim.
        assertEquals(0x50, zip[0].toInt()); assertEquals(0x4B, zip[1].toInt())
        val back = ZipStore.read(zip)
        assertEquals(entries.map { it.first }, back.keys.toList())
        assertContentEquals(entries[1].second, back["anexos/ç.jpg"])
        assertEquals(0xCBF43926.toInt(), ZipStore.crc32("123456789".encodeToByteArray()))
    }

    @Test
    fun `nomes inseguros sao recusados`() {
        assertFalse(ZipStore.isSafeName("../x"))
        assertFalse(ZipStore.isSafeName("/etc/x"))
        assertFalse(ZipStore.isSafeName("a\\b"))
        assertTrue(ZipStore.isSafeName("anexos/foto.jpg"))
        assertFailsWith<IllegalArgumentException> { ZipStore.write(listOf("../x" to byteArrayOf())) }
    }

    @Test
    fun `nome do arquivo`() {
        assertEquals("meu-dizimo-03-11-2026.copia", BackupArchive.fileName("meu-dizimo", LocalDate(2026, 11, 3)))
    }

    @Test
    fun `gera e restaura a copia`() = runTest {
        val src = Source()
        val manager = AppBackupManager(src, clock) { TimeZone.of("America/Cuiaba") }
        val file = manager.create()
        assertEquals("meu-dizimo-11-11-2026.copia", file.fileName)
        assertEquals(3, file.manifest.schema)
        src.stored = "{}"; src.files = emptyMap()
        val r = manager.restore(file.bytes)
        assertIs<BackupRestoreResult.Restored>(r)
        assertEquals("""{"lancamentos":[1,2]}""", src.stored)
        assertContentEquals(byteArrayOf(1, 2, 3), src.files["comprovante-1.jpg"])
    }

    @Test
    fun `copia de outro app e recusada sem tocar em nada`() = runTest {
        val other = AppBackupManager(Source(appSlug = "jejuar"), clock).create()
        val src = Source()
        val r = AppBackupManager(src, clock).restore(other.bytes)
        assertEquals(BackupRestoreResult.Failed(BackupRestoreError.WRONG_APP), r)
        assertEquals("""{"lancamentos":[1,2]}""", src.stored)
    }

    @Test
    fun `esquema antigo migra e mais novo e recusado`() = runTest {
        val old = AppBackupManager(Source(schemaVersion = 1), clock).create()
        val src = Source(schemaVersion = 3)
        assertIs<BackupRestoreResult.Restored>(AppBackupManager(src, clock).restore(old.bytes))
        assertEquals(1, src.migratedFrom)
        assertTrue("lancamentos_v3" in src.stored)
        val newer = AppBackupManager(Source(schemaVersion = 9), clock).create()
        assertEquals(BackupRestoreResult.Failed(BackupRestoreError.NEWER_SCHEMA), AppBackupManager(Source(), clock).restore(newer.bytes))
    }

    @Test
    fun `arquivo corrompido ou truncado vira erro claro`() = runTest {
        val good = AppBackupManager(Source(), clock).create().bytes
        val src = Source()
        val m = AppBackupManager(src, clock)
        assertEquals(BackupRestoreResult.Failed(BackupRestoreError.CORRUPT), m.restore(good.copyOf(good.size / 2)))
        val flipped = good.copyOf().also { it[60] = (it[60] + 1).toByte() }
        assertEquals(BackupRestoreResult.Failed(BackupRestoreError.CORRUPT), m.restore(flipped))
        assertEquals(BackupRestoreResult.Failed(BackupRestoreError.CORRUPT), m.restore("não é zip".encodeToByteArray()))
        assertEquals("""{"lancamentos":[1,2]}""", src.stored)
    }

    /** [zip] com o inteiro de 4 bytes em [em] trocado por [valor]. */
    private fun adulterado(zip: ByteArray, em: Int, valor: Int): ByteArray =
        zip.copyOf().also { z -> repeat(4) { z[em + it] = (valor ushr (8 * it)).toByte() } }

    private fun ByteArray.inteiro(em: Int): Int = (0..3).fold(0) { v, i -> v or ((this[em + i].toInt() and 0xFF) shl (8 * i)) }

    @Test
    fun `posicao e tamanho adulterados viram copia corrompida e nao erro de indice`() = runTest {
        val bom = AppBackupManager(Source(), clock).create().bytes
        val fim = bom.size - 22
        val central = bom.inteiro(fim + 16)
        val campos = mapOf(
            "tamanho do diretorio" to listOf(fim + 12),
            "posicao do diretorio" to listOf(fim + 16),
            "tamanho da entrada" to listOf(central + 20, central + 24),
            "posicao da entrada" to listOf(central + 42),
        )
        val valores = listOf(-1, Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE - 20, bom.size, bom.size - 1)
        val src = Source()
        val m = AppBackupManager(src, clock)
        for ((campo, posicoes) in campos) for (valor in valores) {
            val ruim = posicoes.fold(bom) { zip, em -> adulterado(zip, em, valor) }
            assertFailsWith<BackupFormatException>("$campo = $valor") { ZipStore.read(ruim) }
            assertEquals(BackupReadResult.Rejected(BackupRestoreError.CORRUPT), m.inspect(ruim), "$campo = $valor")
            assertEquals(BackupRestoreResult.Failed(BackupRestoreError.CORRUPT), m.restore(ruim), "$campo = $valor")
        }
        assertEquals("""{"lancamentos":[1,2]}""", src.stored)
    }

    @Test
    fun `arquivo cortado em qualquer ponto vira copia corrompida`() = runTest {
        val bom = AppBackupManager(Source(), clock).create().bytes
        val m = AppBackupManager(Source(), clock)
        for (tamanho in 0 until bom.size) {
            assertEquals(BackupReadResult.Rejected(BackupRestoreError.CORRUPT), m.inspect(bom.copyOf(tamanho)), "$tamanho bytes")
        }
        // Cortado no meio, com o fim do diretório ainda no lugar.
        val semMiolo = bom.copyOfRange(0, 40) + bom.copyOfRange(bom.size - 22, bom.size)
        assertEquals(BackupReadResult.Rejected(BackupRestoreError.CORRUPT), m.inspect(semMiolo))
    }

    @Test
    fun `entradas que apontam para o mesmo trecho nao multiplicam a memoria`() {
        val zip = ZipStore.write(listOf("a" to ByteArray(500), "b" to ByteArray(500)))
        val central = zip.inteiro(zip.size - 22 + 16)
        // A segunda entrada passa a ler o mesmo trecho da primeira.
        val ruim = adulterado(zip.copyOf(), central + 47 + 42, 0)
        assertEquals(2, ZipStore.read(ruim).size, "somando menos que o arquivo, ainda abre")
        val tres = ZipStore.write(List(3) { "e$it" to ByteArray(if (it == 0) 2_000 else 0) })
        val c = tres.inteiro(tres.size - 22 + 16)
        val bomba = (1..2).fold(tres) { z, i ->
            val e = c + 48 * i
            val crc = tres.inteiro(c + 16)
            adulterado(adulterado(adulterado(adulterado(z, e + 16, crc), e + 20, 2_000), e + 24, 2_000), e + 42, 0)
        }
        assertFailsWith<BackupFormatException> { ZipStore.read(bomba) }
    }

    @Test
    fun `a copia no limite de arquivos abre e acima dele nem e gravada`() = runTest {
        fun fotos(n: Int) = (1..n).associate { "f$it.jpg" to byteArrayOf(1) }
        val src = Source().apply { files = fotos(9_998) } // mais o manifesto e os dados: 10.000 entradas
        val m = AppBackupManager(src, clock)
        assertEquals(9_998, assertIs<BackupReadResult.Ready>(m.inspect(m.create().bytes)).content.attachments.size)

        src.files = fotos(9_999)
        // Antes a cópia era gravada e nunca mais abria.
        val erro = assertFailsWith<BackupTooManyFilesException> { m.create() }
        assertEquals(10_001, erro.entries)
        assertEquals(BackupArchive.MAX_ATTACHMENTS + 2, erro.limit)
    }

    @Test
    fun `falha na transacao do app nao conta como restaurado`() = runTest {
        val file = AppBackupManager(Source(), clock).create()
        val src = Source().apply { failReplace = true }
        assertEquals(BackupRestoreResult.Failed(BackupRestoreError.FAILED), AppBackupManager(src, clock).restore(file.bytes))
    }

    @Test
    fun `arquivo cortado em qualquer ponto e recusado com motivo e nunca lanca`() = runTest {
        val manager = AppBackupManager(Source(), clock) { TimeZone.UTC }
        val bytes = manager.create().bytes
        for (n in 0 until bytes.size) {
            val r = assertIs<BackupReadResult.Rejected>(manager.inspect(bytes.copyOf(n)), "cortado em $n")
            assertEquals(BackupRestoreError.CORRUPT, r.error)
            assertTrue(!r.reason.isNullOrBlank())
        }
        // Byte trocado em qualquer lugar: aceita ou recusa, mas não derruba o app.
        for (i in bytes.indices) manager.inspect(bytes.copyOf().also { it[i] = (it[i].toInt() xor 0xFF).toByte() })
    }

    @Test
    fun `a copia diz quantos registros ilegiveis ficaram de fora`() = runTest {
        val com = object : BackupSource by Source() { override suspend fun unreadableCount() = 2 }
        assertEquals(2, AppBackupManager(com, clock).create().leftOut)
    }

    @Test
    fun `quem restaura fica sabendo quantos registros ficaram de fora`() = runTest {
        val com = object : BackupSource by Source() { override suspend fun unreadableCount() = 2 }
        val manifesto = ZipStore.read(AppBackupManager(com, clock).create().bytes).getValue("manifesto.json").decodeToString()
        assertTrue("\"registros_de_fora\":2" in manifesto, manifesto)

        val outroAparelho = AppBackupManager(Source(), clock)
        val lida = assertIs<BackupReadResult.Ready>(outroAparelho.inspect(AppBackupManager(com, clock).create().bytes))
        assertEquals(2, lida.leftOut)
        val nenhum = object : BackupSource by Source() { override suspend fun unreadableCount() = 0 }
        assertEquals(0, assertIs<BackupReadResult.Ready>(outroAparelho.inspect(AppBackupManager(nenhum, clock).create().bytes)).leftOut)
        assertNull(outroAparelho.create().leftOut, "não informado não é zero")
    }

    @Test
    fun `copia feita antes do campo de registros de fora continua valendo`() = runTest {
        val antiga = ZipStore.write(
            listOf(
                "manifesto.json" to """{"app":"meu-dizimo","esquema":3,"gerado_em":"2026-11-11T15:00:00Z","versao_app":"1.2.0","formato":1}""".encodeToByteArray(),
                "dados.json" to "{}".encodeToByteArray(),
            ),
        )
        assertNull(assertIs<BackupReadResult.Ready>(AppBackupManager(Source(), clock).inspect(antiga)).leftOut)
        assertIs<BackupRestoreResult.Restored>(AppBackupManager(Source(), clock).restore(antiga))
    }
}
