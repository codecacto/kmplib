package br.com.codecacto.kmplib.sync

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import br.com.codecacto.kmplib.sync.db.SyncDatabase
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.sql.DriverManager
import java.util.Properties
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Procura o TEXTO no arquivo do banco (e no `-wal`, `-shm`, `-journal`) depois de apagar. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EraseDeletedContentTest {

    @Serializable
    private data class Nota(val id: String, val texto: String)

    private object NotaEntity : SyncableEntity<Nota> {
        override val name = "nota"
        override val serializer = Nota.serializer()
        override fun clientIdOf(model: Nota) = model.id
        override fun serverIdOf(model: Nota): String? = null
        override fun updatedAtOf(model: Nota): String? = null
    }

    // Ver SqlDelightObserveDistinctTest: o DriverManager pode ter sido iniciado fora do Robolectric.
    init { Class.forName("org.sqlite.JDBC") }

    private val segredo = "SEGREDO-INTIMO-DO-DIARIO"

    private fun ondeAparece(banco: File): List<String> = listOf("", "-wal", "-shm", "-journal")
        .map { File(banco.path + it) }
        .filter { it.exists() && String(it.readBytes(), Charsets.ISO_8859_1).contains(segredo) }
        .map { it.name.removePrefix(banco.name).ifEmpty { "arquivo" } }

    private fun gravar(store: SyncStore) = runBlocking {
        val notas = LocalRepository(NotaEntity, store, now = { "2026-12-22T00:00:00Z" })
        repeat(60) { notas.put(Nota("n$it", "$segredo ".repeat(80))) }
    }

    private fun emWal(bloco: (SyncDatabase, JdbcSqliteDriver, File) -> Unit) {
        val banco = File.createTempFile("diario", ".db").apply { deleteOnExit() }
        val url = "jdbc:sqlite:${banco.path}"
        // Uma conexão aberta o tempo todo: sem ela, fechar a última já faria o checkpoint sozinho.
        DriverManager.getConnection(url).use { aberta ->
            aberta.createStatement().use { it.execute("PRAGMA journal_mode = WAL") }
            val driver = JdbcSqliteDriver(url, Properties())
            SyncDatabase.Schema.create(driver)
            bloco(SyncDatabase(driver), driver, banco)
            driver.close()
        }
    }

    @Test
    fun `em WAL apagar deixa o texto e a limpeza definitiva tira do arquivo e do wal`() = emWal { db, driver, banco ->
        val store = SqlDelightSyncStore(db)
        gravar(store)
        store.deleteAll()
        assertTrue(ondeAparece(banco).isNotEmpty(), "o defeito: apagado, mas legível no disco")

        assertTrue(runBlocking { eraseDeletedDatabaseContent(driver) })
        assertEquals(emptyList(), ondeAparece(banco))
    }

    @Test
    fun `banco ocupado por outra leitura responde que nao conseguiu`() = emWal { db, driver, banco ->
        val store = SqlDelightSyncStore(db)
        gravar(store)
        DriverManager.getConnection("jdbc:sqlite:${banco.path}").use { leitora ->
            leitora.autoCommit = false
            leitora.createStatement().use { st ->
                st.executeQuery("SELECT count(*) FROM synced_entity").use { it.next() }
                store.deleteAll()
                assertFalse(runBlocking { eraseDeletedDatabaseContent(driver) })
            }
            leitora.rollback()
        }
    }

    @Test
    fun `no driver do Android a limpeza pela store tira o texto do arquivo`() {
        SyncDatabaseHolder.init(RuntimeEnvironment.getApplication())
        val store = SqlDelightSyncStore(createSyncDatabase("diario.db"))
        gravar(store)
        store.deleteAll()
        val banco = RuntimeEnvironment.getApplication().getDatabasePath("diario.db")
        assertTrue(banco.exists())
        assertTrue(runBlocking { store.eraseDeletedContent() })
        assertEquals(emptyList(), ondeAparece(banco))
        assertEquals(0, store.getVisible("nota").size, "o banco continua de pé")
    }

    @Test
    fun `secureDelete liga o pragma na conexao do Android`() {
        SyncDatabaseHolder.init(RuntimeEnvironment.getApplication())
        fun pragma(db: SyncDatabase): Long = SyncDrivers.driverOf(db)!!.executeQuery(
            null, "PRAGMA secure_delete",
            { app.cash.sqldelight.db.QueryResult.Value(if (it.next().value) it.getLong(0)!! else -1L) }, 0,
        ).value
        assertEquals(1L, pragma(createSyncDatabase("com.db", secureDelete = true)))
    }

    @Test
    fun `banco que nao veio da lib responde falso`() = emWal { db, _, _ ->
        assertFalse(runBlocking { SqlDelightSyncStore(db).eraseDeletedContent() })
    }
}
