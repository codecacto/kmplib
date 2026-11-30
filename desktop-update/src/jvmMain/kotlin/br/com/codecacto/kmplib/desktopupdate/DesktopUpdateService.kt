package br.com.codecacto.kmplib.desktopupdate

import br.com.codecacto.kmplib.core.util.AppLogger
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.coroutines.cancellation.CancellationException

/**
 * Cliente da central (contrato v1, §2): consulta `GET /public/desktop-update` e relata a instalação em
 * `POST /public/desktop-update/instalado`.
 *
 * **Best-effort, a regra de ouro do `appupdate`:** [check] nunca lança — rede, timeout, 4xx/5xx, corpo inválido,
 * `action` desconhecida → [DesktopUpdateCheck.NONE]. Não conseguir perguntar LIBERA o app, nunca o bloqueia.
 */
class DesktopUpdateService(
    private val config: DesktopUpdateConfig,
    private val machineId: MachineId = MachineId(config.appDataDirectory),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        // `resultado: null` vai explícito no relato (o contrato fala em `int|null`).
        coerceInputValues = true
    }

    /** Consulta a central. Nunca lança (exceto cancelamento); falhou → [DesktopUpdateCheck.NONE]. */
    suspend fun check(): DesktopUpdateCheck = try {
        val raw = config.httpClient.get(config.adminApiBaseUrl.trimEnd('/') + CHECK_PATH) {
            expectSuccess = true
            parameter("project", config.projectSlug)
            parameter("platform", config.platform)
            parameter("canal", config.channel.wireValue)
            parameter("versionCode", config.currentVersionCode)
            parameter("maquina", machineId.get())
        }.bodyAsText()
        json.decodeFromString(DesktopUpdateResponse.serializer(), raw).toCheck(config.currentVersionCode)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "Consulta de atualização falhou (${e.javaClass.simpleName}); segue sem atualizar.")
        DesktopUpdateCheck.NONE
    }

    /**
     * Relata a versão que esta máquina está rodando e o resultado da última instalação (`null` = sem
     * instalação). Best-effort: `true` se a central aceitou (204/2xx), `false` em qualquer falha.
     */
    suspend fun reportInstalled(resultCode: Int?): Boolean = try {
        val body = json.encodeToString(
            InstalledReport.serializer(),
            InstalledReport(
                project = config.projectSlug,
                platform = config.platform,
                maquina = machineId.get(),
                canal = config.channel.wireValue,
                versionCode = config.currentVersionCode,
                resultado = resultCode,
            ),
        )
        config.httpClient.post(config.adminApiBaseUrl.trimEnd('/') + REPORT_PATH) {
            expectSuccess = true
            contentType(ContentType.Application.Json)
            setBody(body)
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppLogger.w(TAG, "Relato da instalação falhou (${e.javaClass.simpleName}).")
        false
    }

    @Serializable
    internal data class InstalledReport(
        val project: String,
        val platform: String,
        val maquina: String,
        val canal: String,
        val versionCode: Int,
        val resultado: Int?,
    )

    companion object {
        const val CHECK_PATH: String = "/public/desktop-update"
        const val REPORT_PATH: String = "/public/desktop-update/instalado"
        private const val TAG = "DesktopUpdate"
    }
}
