package br.com.codecacto.kmplib.desktopupdate

import br.com.codecacto.kmplib.appupdate.AppUpdateStatus
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Uma versão publicada do app desktop, como a central (`GET /public/desktop-update`) a entrega.
 *
 * Os nomes no fio são os do contrato v1 (`tamanho`, `assinatura`, `notas`); no Kotlin ficam em inglês como o
 * resto da lib. A [signature] é a Ed25519 da mensagem de [DesktopUpdateSignedPayload], em Base64 padrão.
 *
 * @property versionCode o 3º campo da versão do MSI (`DESKTOP_BUILD`), 1..65535 — o MSI só compara os três
 *   primeiros campos, então é este número que tem de subir.
 * @property versionName `MARKETING_VERSION.DESKTOP_BUILD` (ex.: `1.0.37`).
 * @property url URL https absoluta do MSI (imutável: versão publicada nunca é sobrescrita).
 * @property sha256 SHA-256 do MSI, 64 hex minúsculos.
 * @property sizeBytes tamanho do MSI em bytes.
 */
@Serializable
data class DesktopRelease(
    val versionCode: Int,
    val versionName: String,
    val url: String,
    val sha256: String,
    @SerialName("tamanho") val sizeBytes: Long,
    @SerialName("assinatura") val signature: String,
    @SerialName("notas") val notes: String? = null,
) {
    /**
     * Problemas de FORMA que impedem até de tentar (antes de olhar a assinatura): `versionCode` fora de
     * 1..65535, URL que não é `https://`, SHA-256 fora do formato, tamanho não positivo, campo com quebra de
     * linha (a mensagem assinada é por linhas) ou assinatura vazia. Lista vazia = forma válida.
     */
    fun formatIssues(requireHttps: Boolean = true): List<String> = buildList {
        if (versionCode !in 1..MAX_MSI_BUILD) add("versionCode fora de 1..$MAX_MSI_BUILD")
        if (versionName.isBlank()) add("versionName vazio")
        if (requireHttps && !url.startsWith("https://")) add("url não é https")
        if (!isLowerSha256Hex(sha256)) add("sha256 fora do formato (64 hex minúsculos)")
        if (sizeBytes <= 0) add("tamanho não positivo")
        if (signature.isBlank()) add("assinatura vazia")
        if (listOf(versionName, url, sha256).any { it.contains('\n') || it.contains('\r') }) {
            add("campo com quebra de linha")
        }
    }

    /** O MSI não é segredo, mas a query (se a central um dia assinar URL) é: só esquema · host · caminho. */
    override fun toString(): String =
        "DesktopRelease(versionCode=$versionCode, versionName=$versionName, url=${url.substringBefore('?')}, " +
            "sizeBytes=$sizeBytes)"

    companion object {
        /** O MSI compara o 3º campo da versão como 16 bits. */
        const val MAX_MSI_BUILD: Int = 65535
    }
}

/** Corpo 200 de `GET /public/desktop-update` (contrato v1). */
@Serializable
data class DesktopUpdateResponse(
    val action: String = "none",
    val message: String? = null,
    val minVersionCode: Int? = null,
    val release: DesktopRelease? = null,
)

/** A ação que a central pede. Valor desconhecido = [NONE] (contrato novo no servidor nunca trava o app). */
enum class DesktopUpdateAction(val wireValue: String) {
    NONE("none"),
    SOFT("soft"),
    HARD("hard");

    companion object {
        fun parse(value: String?): DesktopUpdateAction =
            entries.firstOrNull { it.wireValue == value?.trim()?.lowercase() } ?: NONE
    }
}

/** Canal de atualização. `BETA` vê as releases beta e as estáveis; `STABLE` só as estáveis. */
enum class DesktopUpdateChannel(val wireValue: String) {
    STABLE("estavel"),
    BETA("beta"),
}

/**
 * O resultado da consulta, já com a régua da lib aplicada (ver [DesktopUpdateResponse.toCheck]).
 *
 * @property release a versão a baixar, `null` quando não há (ou quando a resposta veio sem forma).
 */
data class DesktopUpdateCheck(
    val action: DesktopUpdateAction,
    val message: String? = null,
    val minVersionCode: Int? = null,
    val release: DesktopRelease? = null,
) {
    /**
     * A mesma decisão no vocabulário do `appupdate`, para o `AppServiceGate`/`AppUpdateGate`: `HARD` vira a
     * tela bloqueante, `SOFT` o diálogo dispensável. Não há loja: o `storeUrl` vai nulo e o app passa
     * `onUpdate = { updater.applyNow() }` ao gate.
     */
    fun toAppUpdateStatus(): AppUpdateStatus = when (action) {
        DesktopUpdateAction.HARD -> AppUpdateStatus.Hard(storeUrl = null, message = message)
        DesktopUpdateAction.SOFT -> AppUpdateStatus.Soft(
            storeUrl = null,
            message = message,
            latestVersionName = release?.versionName,
        )
        DesktopUpdateAction.NONE -> AppUpdateStatus.None
    }

    companion object {
        /** Nada a fazer — também é o que a consulta devolve quando falha (falhou, libera). */
        val NONE: DesktopUpdateCheck = DesktopUpdateCheck(DesktopUpdateAction.NONE)
    }
}

/**
 * Aplica a régua da lib à resposta da central:
 * - release com [DesktopRelease.formatIssues] ou que não é MAIOR que [currentVersionCode] é descartada (o
 *   MSI recusa *downgrade*, e reinstalar a mesma versão é laço);
 * - `soft` sem release válida vira `none`;
 * - `hard` continua `hard` mesmo sem release (o servidor deixou de aceitar esta versão; o app mostra a tela
 *   e o "Atualizar" tenta de novo).
 */
fun DesktopUpdateResponse.toCheck(currentVersionCode: Int, requireHttps: Boolean = true): DesktopUpdateCheck {
    val acao = DesktopUpdateAction.parse(action)
    val valida = release?.takeIf { it.versionCode > currentVersionCode && it.formatIssues(requireHttps).isEmpty() }
    val mensagem = message?.takeIf { it.isNotBlank() }
    return when (acao) {
        DesktopUpdateAction.HARD -> DesktopUpdateCheck(acao, mensagem, minVersionCode, valida)
        DesktopUpdateAction.SOFT ->
            if (valida == null) DesktopUpdateCheck.NONE else DesktopUpdateCheck(acao, mensagem, minVersionCode, valida)
        DesktopUpdateAction.NONE -> DesktopUpdateCheck.NONE
    }
}

internal fun isLowerSha256Hex(value: String): Boolean =
    value.length == 64 && value.all { it in '0'..'9' || it in 'a'..'f' }
