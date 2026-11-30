package br.com.codecacto.kmplib.desktopupdate

/** Códigos de saída do `msiexec` que importam ao atualizador. */
object MsiExitCodes {
    const val SUCCESS: Int = 0
    const val SUCCESS_REBOOT_REQUIRED: Int = 3010
    const val INSTALL_FAILURE: Int = 1603
    const val ANOTHER_INSTALL_IN_PROGRESS: Int = 1618
    const val ANOTHER_VERSION_INSTALLED: Int = 1638

    /** O script de troca não conseguiu nem iniciar o `msiexec` (código próprio da lib). */
    const val INSTALLER_NOT_STARTED: Int = -2

    /** Volta sem código legível (código próprio da lib). */
    const val UNKNOWN: Int = -1

    /** 0 e 3010 são sucesso (3010 = instalou, o Windows pede reinício que a lib nunca força). */
    fun isSuccess(code: Int): Boolean = code == SUCCESS || code == SUCCESS_REBOOT_REQUIRED
}

/** O app foi reaberto depois de uma instalação, com o código do `msiexec`. */
data class InstallOutcome(val exitCode: Int) {
    val success: Boolean get() = MsiExitCodes.isSuccess(exitCode)
}

/**
 * O argumento `--atualizado <código>` com que o script de troca reabre o app (contrato v1, §4).
 *
 * Aceita `--atualizado 0` e `--atualizado=0`. Código ilegível ou ausente vira [MsiExitCodes.UNKNOWN] (falha:
 * melhor relatar do que fingir sucesso).
 */
object DesktopUpdateLaunchArgs {

    const val FLAG: String = "--atualizado"

    /** O resultado da instalação, se o app foi reaberto pelo atualizador; `null` = abertura comum. */
    fun parse(args: List<String>): InstallOutcome? {
        val i = args.indexOfFirst { it == FLAG || it.startsWith("$FLAG=") }
        if (i < 0) return null
        val arg = args[i]
        val valor = if (arg == FLAG) args.getOrNull(i + 1) else arg.substringAfter('=')
        return InstallOutcome(valor?.trim()?.toIntOrNull() ?: MsiExitCodes.UNKNOWN)
    }

    /** [args] sem o `--atualizado` (e o código que o segue), para o app ler os argumentos dele como sempre. */
    fun strip(args: List<String>): List<String> {
        val out = ArrayList<String>(args.size)
        var pular = false
        for (a in args) {
            when {
                pular -> {
                    pular = false
                    // Só engole o próximo se for o código (número ou sinal); outro argumento fica.
                    if (a.trim().toIntOrNull() == null) out.add(a)
                }
                a == FLAG -> pular = true
                a.startsWith("$FLAG=") -> Unit
                else -> out.add(a)
            }
        }
        return out
    }
}

/** De que etapa veio a falha. Nada disto carrega caminho, usuário ou máquina. */
enum class DesktopUpdateFailureKind {
    /** Assinatura Ed25519 do manifesto inválida, ou release sem forma. */
    MANIFEST_REJECTED,

    /** Download falhou (rede, servidor, tamanho diferente, disco). */
    DOWNLOAD,

    /** SHA-256 do MSI diferente do manifesto. */
    HASH_MISMATCH,

    /** Authenticode inválido ou de outro emissor. */
    AUTHENTICODE_REJECTED,

    /** Nem o PowerShell nem o `cmd` conseguiram iniciar a troca. */
    INSTALLER_NOT_STARTED,

    /** O `msiexec` terminou com código ≠ 0/3010. */
    INSTALL_FAILED,
}

/**
 * Falha do atualizador, pronta para ir ao relatório de erros do app (GlitchTip) — sem PII.
 *
 * @property detail texto curto e técnico (sem caminho). Em [DesktopUpdateFailureKind.INSTALL_FAILED], o fim
 *   do log do `msiexec` com os caminhos de usuário mascarados ([redactUserPaths]).
 */
data class DesktopUpdateFailure(
    val kind: DesktopUpdateFailureKind,
    val versionCode: Int? = null,
    val exitCode: Int? = null,
    val detail: String? = null,
) {
    /** Mensagem de uma linha para `captureMessage`/log. */
    fun summary(): String = buildString {
        append("Atualização desktop falhou: ").append(kind.name)
        versionCode?.let { append(" versão=").append(it) }
        exitCode?.let { append(" msiexec=").append(it) }
    }
}

/**
 * Mascara o nome do usuário em caminhos do Windows (`C:\Users\joao.silva\…` → `C:\Users\…\…`) e em perfis
 * de rede (`\\servidor\perfis\joao`). O log do `msiexec` cita a pasta do perfil em toda linha.
 */
fun redactUserPaths(text: String): String =
    text
        .replace(Regex("""(?i)([a-z]:\\users\\)[^\\\r\n"]+"""), "$1…")
        .replace(Regex("""(?i)([a-z]:/users/)[^/\r\n"]+"""), "$1…")
        .replace(Regex("""(?i)(\\\\[^\\\r\n]+\\)[^\r\n"]+"""), "$1…")

/** Estado do atualizador, observável pela UI (bandeja, tela de atualização obrigatória). */
sealed interface DesktopUpdateState {

    /** Fora do Windows (macOS/Linux): não há atualizador. Nunca finge. */
    data object Unavailable : DesktopUpdateState

    /** Nada a fazer agora. */
    data object Idle : DesktopUpdateState

    /** Consultando a central. */
    data object Checking : DesktopUpdateState

    /** Baixando o MSI. [progress] em 0..1. */
    data class Downloading(
        val release: DesktopRelease,
        val downloadedBytes: Long,
        val totalBytes: Long,
    ) : DesktopUpdateState {
        val progress: Float
            get() = if (totalBytes <= 0) 0f else (downloadedBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
    }

    /** Baixada e conferida; espera o momento ([UpdateMomentPolicy]). Na bandeja: "Atualização pronta". */
    data class Ready(val release: DesktopRelease, val urgency: DesktopUpdateUrgency) : DesktopUpdateState

    /** A troca foi disparada; o app está saindo. */
    data class Applying(val release: DesktopRelease) : DesktopUpdateState

    /** Falhou; a próxima tentativa automática só a partir de [retryAtMillis]. */
    data class Failed(val failure: DesktopUpdateFailure, val retryAtMillis: Long?) : DesktopUpdateState
}
