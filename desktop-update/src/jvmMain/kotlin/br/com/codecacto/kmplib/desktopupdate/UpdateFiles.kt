package br.com.codecacto.kmplib.desktopupdate

import br.com.codecacto.kmplib.core.storage.deleteFileDurably
import br.com.codecacto.kmplib.core.storage.writeFileDurably
import br.com.codecacto.kmplib.core.util.AppLogger
import java.io.IOException
import java.io.StringReader
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.Properties
import java.util.UUID

private const val TAG = "DesktopUpdate"

/** Os arquivos do atualizador, todos em `<appDataDirectory>/atualizacao/` (contrato v1, §4). */
internal class UpdatePaths(appDataDirectory: Path) {
    val directory: Path = appDataDirectory.resolve("atualizacao")
    val machineId: Path = directory.resolve("maquina.id")
    val lock: Path = directory.resolve("instalando.lock")
    val state: Path = directory.resolve("estado.properties")
    val result: Path = directory.resolve("resultado.txt")

    fun msi(versionCode: Int): Path = directory.resolve("$versionCode.msi")
    fun partial(versionCode: Int): Path = directory.resolve("$versionCode.msi.parcial")
    fun log(versionCode: Int): Path = directory.resolve("msiexec-$versionCode.log")
    fun fallbackScript(versionCode: Int): Path = directory.resolve("trocar-$versionCode.cmd")

    /** Apaga os MSI baixados (inteiros e parciais) e os scripts de reserva; os logs ficam. */
    fun deleteDownloads(keepVersionCode: Int? = null) {
        if (!Files.isDirectory(directory)) return
        runCatching {
            Files.list(directory).use { stream ->
                stream.filter { p ->
                    val n = p.fileName.toString()
                    (n.endsWith(".msi") || n.endsWith(".msi.parcial") || (n.startsWith("trocar-") && n.endsWith(".cmd"))) &&
                        (keepVersionCode == null || !n.startsWith("$keepVersionCode."))
                }.toList()
            }.forEach { runCatching { Files.deleteIfExists(it) } }
        }.onFailure { AppLogger.w(TAG, "Não consegui limpar os downloads: ${it.javaClass.simpleName}") }
    }
}

/**
 * Identificador aleatório desta instalação (contrato v1, §4): UUID v4 gerado no 1º uso e guardado em
 * `<appDataDirectory>/atualizacao/maquina.id`. Não é dado do Windows nem da pessoa — serve só à liberação
 * gradual (`balde = hash(projeto:maquina) % 100`) e à contagem por versão no Nexus.
 */
class MachineId(appDataDirectory: Path) {
    private val file: Path = UpdatePaths(appDataDirectory).machineId

    @Volatile
    private var cached: String? = null

    /** O id (cria e grava no 1º uso). Se não der para gravar, devolve um id da sessão — melhor que nenhum. */
    fun get(): String {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val lido = runCatching { String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim() }
                .getOrNull()
                ?.takeIf { isUuid(it) }
            val id = lido ?: UUID.randomUUID().toString().also { novo ->
                runCatching { writeFileDurably(file, novo.toByteArray(StandardCharsets.UTF_8)) }
                    .onFailure { AppLogger.w(TAG, "Não consegui gravar o id da máquina: ${it.javaClass.simpleName}") }
            }
            cached = id
            return id
        }
    }

    companion object {
        fun isUuid(value: String): Boolean = runCatching { UUID.fromString(value).toString() == value.lowercase() }
            .getOrDefault(false)
    }
}

/**
 * A trava de "atualização em andamento" (contrato v1, §4): `<appDataDirectory>/atualizacao/instalando.lock`, com
 * o PID e a versão alvo, válida por 15 minutos.
 *
 * Se o Windows reabrir o app no meio do `msiexec` (Shell Launcher do totem reabre o shell que fechou; "Iniciar
 * com o Windows" num logon), o app vê a trava no `main()`, não segura arquivo nenhum e sai — o próprio script da
 * troca o reabre no fim (e apaga a trava antes).
 */
class InstallLock(appDataDirectory: Path, private val clock: () -> Long = System::currentTimeMillis) {
    private val file: Path = UpdatePaths(appDataDirectory).lock

    /** `true` se há uma instalação em andamento: trava com menos de 15 min e o processo da troca ainda vivo. */
    fun isActive(): Boolean {
        val props = read() ?: return false
        val criada = props.getProperty("criadaEm")?.toLongOrNull() ?: return false.also { release() }
        val idade = clock() - criada
        if (idade < 0 || idade >= VALIDITY_MILLIS) {
            release()
            return false
        }
        val pidDaTroca = props.getProperty("pidDaTroca")?.toLongOrNull()
        if (pidDaTroca != null && !ProcessHandle.of(pidDaTroca).map { it.isAlive }.orElse(false)) {
            release()
            return false
        }
        return true
    }

    /** Grava a trava ANTES de disparar a troca. */
    @Throws(IOException::class)
    fun acquire(targetVersionCode: Int, installerPid: Long? = null) {
        val props = Properties()
        props.setProperty("pid", ProcessHandle.current().pid().toString())
        props.setProperty("versao", targetVersionCode.toString())
        props.setProperty("criadaEm", clock().toString())
        installerPid?.let { props.setProperty("pidDaTroca", it.toString()) }
        val out = StringWriter()
        props.store(out, null)
        writeFileDurably(file, out.toString().toByteArray(StandardCharsets.ISO_8859_1))
    }

    /** Apaga a trava (best-effort). */
    fun release() {
        runCatching { deleteFileDurably(file) }
    }

    private fun read(): Properties? {
        if (!Files.isRegularFile(file)) return null
        return runCatching {
            Properties().apply { load(StringReader(String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1))) }
        }.getOrNull()
    }

    companion object {
        const val VALIDITY_MILLIS: Long = 15L * 60 * 1000
    }
}

/** Estado que precisa sobreviver ao reinício do app: a última falha (para a espera de 6 h). */
internal class UpdateStateStore(private val paths: UpdatePaths) {

    fun lastFailureAtMillis(): Long? = read().getProperty("ultimaFalhaEm")?.toLongOrNull()

    fun recordFailure(atMillis: Long, versionCode: Int?) {
        val props = read()
        props.setProperty("ultimaFalhaEm", atMillis.toString())
        if (versionCode != null) props.setProperty("versaoQueFalhou", versionCode.toString())
        write(props)
    }

    /** A versão cuja instalação foi disparada (para achar o log quando o app volta). */
    fun pendingInstallVersionCode(): Int? = read().getProperty("instalando")?.toIntOrNull()

    fun setPendingInstall(versionCode: Int?) {
        val props = read()
        if (versionCode == null) props.remove("instalando") else props.setProperty("instalando", versionCode.toString())
        write(props)
    }

    fun clearFailure() {
        val props = read()
        val tinhaFalha = props.remove("ultimaFalhaEm") != null
        val tinhaVersao = props.remove("versaoQueFalhou") != null
        if (tinhaFalha || tinhaVersao) write(props)
    }

    private fun read(): Properties = runCatching {
        Properties().apply {
            if (Files.isRegularFile(paths.state)) {
                load(StringReader(String(Files.readAllBytes(paths.state), StandardCharsets.ISO_8859_1)))
            }
        }
    }.getOrElse { Properties() }

    private fun write(props: Properties) {
        runCatching {
            val out = StringWriter()
            props.store(out, null)
            writeFileDurably(paths.state, out.toString().toByteArray(StandardCharsets.ISO_8859_1))
        }.onFailure { AppLogger.w(TAG, "Não consegui gravar o estado da atualização: ${it.javaClass.simpleName}") }
    }
}
