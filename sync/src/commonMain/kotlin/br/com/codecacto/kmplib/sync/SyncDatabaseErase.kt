package br.com.codecacto.kmplib.sync

import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlDriver
import br.com.codecacto.kmplib.core.util.AppLogger
import br.com.codecacto.kmplib.sync.db.SyncDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** O driver de cada banco aberto por [createSyncDatabase]: o `SyncDatabase` gerado não o expõe. */
internal object SyncDrivers {
    private var open: List<Pair<SyncDatabase, SqlDriver>> = emptyList()

    fun register(database: SyncDatabase, driver: SqlDriver) {
        open = open + (database to driver)
    }

    fun driverOf(database: SyncDatabase): SqlDriver? = open.lastOrNull { it.first === database }?.second
}

private const val TAG = "SyncDatabase"
private const val ATTEMPTS = 5
private const val RETRY_MILLIS = 100L

/**
 * [SyncStore.eraseDeletedContent] para o app que abre o PRÓPRIO banco SQLDelight: `VACUUM` e depois
 * `wal_checkpoint(TRUNCATE)` (o `VACUUM` em WAL escreve no `-wal`; sem o checkpoint, o texto apagado
 * continuaria no arquivo principal). Fora do WAL o checkpoint não faz nada e não atrapalha.
 *
 * @return `true` só se as duas etapas terminaram. Banco ocupado é tentado de novo por meio segundo.
 */
suspend fun eraseDeletedDatabaseContent(
    driver: SqlDriver,
    dispatcher: CoroutineDispatcher = Dispatchers.Default,
): Boolean = withContext(dispatcher) {
    repeat(ATTEMPTS) { attempt ->
        val done = try {
            driver.execute(null, "VACUUM", 0)
            checkpoint(driver)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Só o tipo: a mensagem do SQLite pode trazer o caminho do arquivo.
            AppLogger.w(TAG, "limpeza definitiva do banco falhou: ${e::class.simpleName}")
            false
        }
        if (done) return@withContext true
        if (attempt < ATTEMPTS - 1) delay(RETRY_MILLIS)
    }
    false
}

/** A 1ª coluna da resposta é "ocupado": 0 = o `-wal` foi todo gravado e esvaziado. */
private fun checkpoint(driver: SqlDriver): Boolean = driver.executeQuery(
    identifier = null,
    sql = "PRAGMA wal_checkpoint(TRUNCATE)",
    mapper = { cursor -> QueryResult.Value(cursor.next().value && cursor.getLong(0) == 0L) },
    parameters = 0,
).value
