package br.com.codecacto.kmplib.docsigning

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json

/**
 * Situação da assinatura de um documento enviado ao cliente por link.
 *
 * No fio, o nome do valor (`"PENDING"`, `"SIGNED"`…), o mesmo do `backlib-document-signing` e do `/document-signing`
 * da weblib. Valor que este app ainda não conhece (o servidor ganhou uma situação depois da versão instalada) vira
 * [UNKNOWN] em vez de derrubar a leitura do resumo inteiro — a API só cresce, e o app da loja não pode quebrar.
 */
@Serializable(with = SignatureStatusSerializer::class)
enum class SignatureStatus {
    /** Link enviado, ainda sem resposta. */
    PENDING,

    /** O cliente assinou; existe o PDF assinado. */
    SIGNED,

    /** O cliente recusou (com ou sem motivo). */
    REFUSED,

    /** O link venceu sem resposta. */
    EXPIRED,

    /** A equipe cancelou o link (ou o documento mudou e o link caiu). */
    REVOKED,

    /** Situação que esta versão do app não conhece. Nunca é enviada ao servidor. */
    UNKNOWN,
    ;

    /** A situação é final (o cliente respondeu ou o link deixou de abrir). */
    val isFinal: Boolean get() = this != PENDING

    companion object {
        /** `"SIGNED"` → [SIGNED]; desconhecido/branco → [UNKNOWN]. Ignora caixa e espaços. */
        fun fromWire(value: String?): SignatureStatus {
            val limpo = value?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it != UNKNOWN && it.name == limpo } ?: UNKNOWN
        }
    }
}

/** Serializador tolerante de [SignatureStatus]: escreve o nome, lê desconhecido como [SignatureStatus.UNKNOWN]. */
object SignatureStatusSerializer : KSerializer<SignatureStatus> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("br.com.codecacto.kmplib.docsigning.SignatureStatus", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: SignatureStatus) = encoder.encodeString(value.name)

    override fun deserialize(decoder: Decoder): SignatureStatus = SignatureStatus.fromWire(decoder.decodeString())
}

/**
 * Resumo da assinatura para a EQUIPE — o JSON que o projeto devolve nas rotas autenticadas dele (o mesmo em backlib,
 * weblib e kmplib; contrato em `LocaSys/docs/tarefas/2026-12-12-assinatura-do-contrato.md`).
 *
 * Instantes em **epoch millis UTC**; a tela formata no fuso do aparelho. Campo opcional ausente = `null`.
 *
 * ```json
 * {"id":"…","status":"SIGNED","sentAt":1765540800000,"expiresAt":1766145600000,"openedAt":1765541000000,
 *  "signedAt":1765541200000,"refusedAt":null,"refusalReason":null,
 *  "originalSha256":"9f…","signedSha256":"3a…"}
 * ```
 */
@Serializable
data class SignatureSummary(
    val id: String,
    val status: SignatureStatus,
    val sentAt: Long,
    val expiresAt: Long,
    val openedAt: Long? = null,
    val signedAt: Long? = null,
    val refusedAt: Long? = null,
    val refusalReason: String? = null,
    val originalSha256: String,
    val signedSha256: String? = null,
) {
    /**
     * A situação que a tela mostra no instante [nowMillis]: `PENDING` com o prazo vencido já é [SignatureStatus.EXPIRED]
     * (o servidor marca vencido quando alguém consulta; a tela não pode dizer "Aguardando" de um link que não abre
     * mais). As demais situações valem como vieram.
     */
    fun effectiveStatus(nowMillis: Long): SignatureStatus =
        if (status == SignatureStatus.PENDING && nowMillis >= expiresAt) SignatureStatus.EXPIRED else status

    /** Existe o PDF assinado para abrir. */
    val hasSignedDocument: Boolean get() = status == SignatureStatus.SIGNED

    /**
     * As ações que FAZEM SENTIDO nesta situação (o cartão ainda as cruza com os callbacks que o app passou):
     * - assinado: ver o assinado e o original;
     * - aguardando: ver o original, reenviar e cancelar o link;
     * - recusado, vencido, cancelado: ver o original e reenviar;
     * - desconhecido: só ver o original.
     */
    fun availableActions(nowMillis: Long): Set<SignatureAction> = when (effectiveStatus(nowMillis)) {
        SignatureStatus.SIGNED -> setOf(SignatureAction.VIEW_SIGNED, SignatureAction.VIEW_ORIGINAL)
        SignatureStatus.PENDING -> setOf(SignatureAction.VIEW_ORIGINAL, SignatureAction.RESEND, SignatureAction.REVOKE)
        SignatureStatus.REFUSED, SignatureStatus.EXPIRED, SignatureStatus.REVOKED ->
            setOf(SignatureAction.VIEW_ORIGINAL, SignatureAction.RESEND)
        SignatureStatus.UNKNOWN -> setOf(SignatureAction.VIEW_ORIGINAL)
    }

    /** Sem dado pessoal: o motivo da recusa e os hashes ficam fora do log. */
    override fun toString(): String =
        "SignatureSummary(id=$id, status=$status, sentAt=$sentAt, expiresAt=$expiresAt, " +
            "openedAt=$openedAt, signedAt=$signedAt, refusedAt=$refusedAt, hasRefusalReason=${refusalReason != null})"

    companion object {
        /** Json tolerante (campo novo do servidor é ignorado) para ler [SignatureSummary]. */
        val json: Json = Json {
            ignoreUnknownKeys = true
            explicitNulls = false
        }

        /** Lê um resumo do corpo da resposta. */
        fun decode(body: String): SignatureSummary = json.decodeFromString(serializer(), body)

        /** Lê a lista de resumos (ex.: histórico de envios). */
        fun decodeList(body: String): List<SignatureSummary> =
            json.decodeFromString(kotlinx.serialization.builtins.ListSerializer(serializer()), body)
    }
}

/** Ações do [SignatureStatusCard]. */
enum class SignatureAction {
    /** Abrir o PDF assinado. */
    VIEW_SIGNED,

    /** Abrir o PDF original congelado (o que o cliente recebeu). */
    VIEW_ORIGINAL,

    /** Mandar de novo (o projeto emite link novo). */
    RESEND,

    /** Cancelar o link enviado (pede confirmação no cartão). */
    REVOKE,
}
