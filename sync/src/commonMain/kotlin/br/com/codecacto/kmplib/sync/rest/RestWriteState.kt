package br.com.codecacto.kmplib.sync.rest

import br.com.codecacto.kmplib.sync.SyncOpType
import br.com.codecacto.kmplib.sync.db.Synced_entity

/**
 * **Como a escrita chega ao servidor** ([OfflineFirstRestRepository.create]/`update`/`delete`).
 *
 * Existe porque "offline-first" não é só "funciona sem rede": é *a escrita do usuário nunca some*.
 * A diferença entre os dois modos aparece exatamente quando **há rede e o servidor responde erro**.
 */
enum class RestWriteMode {

    /**
     * **Compatível (default).** Tenta a rede primeiro; só grava no espelho o que o servidor
     * confirmou. Sem rede (falha de transporte) cai na outbox.
     *
     * Desde a 2.91.0 a **falha retentável** (5xx/timeout/429/401) também cai na outbox — antes ela
     * fazia a escrita **desaparecer** sem rastro. Já o erro **terminal** (4xx de validação, 403)
     * continua devolvendo `DomainResult.Error` **sem** persistir nada: é o comportamento certo para
     * um formulário, onde o usuário corrige o campo e envia de novo.
     */
    OnlineFirst,

    /**
     * **Local-first de verdade.** A escrita grava no espelho e entra na outbox **antes** de tocar a
     * rede; o resultado do servidor reconcilia depois. Nenhum toque do usuário depende de a
     * requisição terminar — nem de o processo continuar vivo.
     *
     * - sucesso ⇒ a linha vira LIMPA com o modelo do servidor (id e derivados vêm de lá);
     * - falha **retentável** (rede/5xx/timeout/401) ⇒ a linha fica [RestRowState.Pending] e o
     *   [RestCrudSyncEngine] retenta — a chamada devolve `Success` com o modelo local, porque a
     *   escrita **foi aceita** (a UI mostra o estado pendente, não um erro);
     * - falha **terminal** (4xx/403) ou **402 de cota** ⇒ a linha fica [RestRowState.Failed] com o
     *   erro preservado e **visível**, e a chamada devolve `Error`/`Quota`. Nada é revertido em
     *   silêncio; o app decide entre [OfflineFirstRestRepository.requeueFailed] e
     *   [OfflineFirstRestRepository.discardFailed].
     *
     * Escolha para escrita que **é o registro** (marcação de embarque/desembarque, ponto, checklist
     * de campo), onde perder o toque é perder o fato.
     */
    LocalFirst,
}

/**
 * Classificação da falha de uma escrita — decide entre **retentar** e **parar e mostrar**.
 *
 * A distinção é o coração da correção: retentar 4xx de validação em loop nunca converge (e esconde
 * o problema do usuário), enquanto descartar 5xx/timeout **perde a escrita** de quem só pegou um
 * servidor instável.
 */
enum class RestFailureClass {
    /** O pedido não saiu: sem rede ([DomainResult.OFFLINE_CODE]) ou sem credencial agora — outbox, sem contar tentativa. */
    Offline,

    /** 5xx, 408, 429 e 401 pós-refresh — outbox, retenta no próximo ciclo (o 429 para a fila; ver [RestSyncPause]). */
    Retryable,

    /** 4xx de validação/permissão (400/403/404/409/422…) — para, preserva e mostra ao usuário. */
    Terminal,

    /** 402 — cota estourada: semântica própria (Paywall). Não retenta sozinho. */
    Quota,
    ;

    val isRetryable: Boolean get() = this == Offline || this == Retryable
}

/**
 * Classifica um código de erro do [DomainApiClient] (status HTTP ou sentinela).
 *
 * - **401** conta como retentável: o [DomainApiClient] já tentou renovar o token uma vez; se ainda
 *   falhou, a sessão expirou — o certo é preservar a escrita e retentar depois do novo login, não
 *   jogá-la fora.
 * - **429** é retentável (limite de taxa passa), mas **402 não** (cota do plano só passa com upgrade).
 * - [DomainResult.ACCOUNT_CHANGED_CODE] é retentável: o pedido nem saiu. As filas da lib param nele antes de chegar
 *   aqui (não conta tentativa); quem classifica à mão deve fazer o mesmo.
 * - [DomainResult.NO_CREDENTIAL_CODE] conta como [RestFailureClass.Offline]: o pedido não saiu e o dono é o mesmo.
 * - Outro código **negativo** (ex.: resposta ilegível) é
 *   **terminal**: a requisição pode ter sido aplicada no servidor, e repeti-la duplicaria o registro.
 */
fun classifyRestFailure(code: Int): RestFailureClass = when {
    code == DomainResult.OFFLINE_CODE || code == DomainResult.NO_CREDENTIAL_CODE -> RestFailureClass.Offline
    code == 402 -> RestFailureClass.Quota
    code == 401 || code == 408 || code == 429 -> RestFailureClass.Retryable
    code == DomainResult.ACCOUNT_CHANGED_CODE -> RestFailureClass.Retryable
    code in 500..599 -> RestFailureClass.Retryable
    else -> RestFailureClass.Terminal
}

/**
 * **Operação que a outbox deve DE FATO enviar** para uma linha, dada a operação [requested] pelo
 * caller e o estado atual daquela linha no espelho. Concentra num único ponto a **máquina de estados
 * da outbox** — antes, cada caminho de escrita gravava `pending_op` sem olhar o que já havia lá.
 *
 * A invariante é uma só: **`server_id == null` significa que a linha NUNCA existiu no servidor**,
 * então toda escrita subsequente sobre ela continua sendo uma **criação** (o payload muda, a operação
 * não). Sem isso, o primeiro `update()` sobre uma linha criada offline trocava `CREATE` por `UPDATE`,
 * o drain fazia `PUT /v1/…/local-…`, o servidor devolvia **404** — classificado como recusa terminal
 * — e **a execução offline inteira nunca subia**, repetindo para sempre o mesmo PUT impossível.
 *
 * @param requested operação que o caller pediu (create/update/delete).
 * @param knownLocally a linha existe no espelho? Se **não**, não há o que inferir: o id veio do app e
 *   presume-se do servidor (ex.: `update` de um item ainda não baixado) — respeita-se [requested],
 *   senão um `update` viraria `POST` e **duplicaria** o registro.
 * @param hasServerId a linha já tem `server_id` (foi confirmada pelo servidor ao menos uma vez).
 * @return a operação efetiva, ou **`null`** quando **não há nada a enviar**: apagar algo que nunca
 *   subiu se resolve **localmente** (um `DELETE /v1/…/local-…` só renderia um 404 previsível).
 */
fun resolveOutboxOp(
    requested: SyncOpType,
    knownLocally: Boolean,
    hasServerId: Boolean,
): SyncOpType? = when {
    !knownLocally -> requested
    // Já existe no servidor: repetir o POST duplicaria o registro — a escrita é uma atualização.
    hasServerId -> if (requested == SyncOpType.CREATE) SyncOpType.UPDATE else requested
    // Nunca existiu no servidor: não há o que apagar lá.
    requested == SyncOpType.DELETE -> null
    // Nunca existiu no servidor: qualquer escrita ainda é a criação (só o payload muda).
    else -> SyncOpType.CREATE
}

/**
 * **Histórico de recusa de uma linha** — o que o servidor JÁ disse sobre ela, ainda que o usuário a
 * tenha tocado depois (2.94.0 — GAP-KL-M-RESTCRUD-REJECTHISTORY).
 *
 * É **história de entrega**, não estado do payload, e por isso **não é apagado** por uma escrita
 * nova: só o servidor aceitar a linha a limpa. Um `null` aqui significa, com garantia, *"esta linha
 * nunca foi recusada"* — é essa garantia que permite ao app distinguir:
 *
 * | Situação | Estado | [RestRowState.rejection] | Como tratar |
 * |---|---|---|---|
 * | criada/editada sem sinal | `Pending` | `null` | **pendência legítima** do offline-first: vai subir |
 * | 5xx passageiro | `Pending`, `attempts > 0` | `null` | vai subir; a UI pode dizer "tentando enviar…" |
 * | recusada agora | `Failed` | preenchido | mostrar o erro; `requeue`/`discard` |
 * | recusada antes, **tocada de novo offline** | `Pending` | **preenchido** | **NÃO dar por boa** |
 *
 * A última linha é o motivo de tudo isto existir. Antes, o toque do passo 2 zerava `attempts`, a
 * linha virava indistinguível de uma pendência nova e o app a contava como boa — no "Todos a Bordo",
 * a conferência exibia **"Tudo certo!"** com o servidor sem registro nenhum daquela criança.
 *
 * @param count quantas vezes o servidor recusou esta linha (cumulativo).
 * @param code código da ÚLTIMA recusa (HTTP ou sentinela do [OfflineFirstRestRepository]).
 * @param message mensagem técnica da última recusa — diagnóstico, não texto de tela.
 */
data class RestRejection(
    val count: Int,
    val code: Int,
    val message: String? = null,
) {
    /** `true` se a última recusa foi por **cota** (402) — o caminho é o Paywall, não "tentar de novo". */
    val isQuota: Boolean get() = code == 402
}

/**
 * **Estado de sincronização de UMA linha do espelho** — o que a UI precisa saber para não inventar
 * o próprio overlay ("está indo", "o servidor recusou", "está gravado").
 *
 * Antes da 2.91.0 esse estado não existia na lib e cada app remendava por fora — no "Todos a Bordo"
 * era um overlay em memória que **morria com o processo**, levando junto a marcação recusada.
 *
 * ### Duas camadas, de propósito (2.94.0)
 * - **estado ATUAL da falha** ([Failed] com `code`/`message`) — é substituído por uma escrita nova do
 *   usuário: a intenção nova cancela a recusa anterior, e a linha volta à outbox drenável;
 * - **histórico de entrega** ([rejection] e `attempts`) — **sobrevive** a essa escrita, porque
 *   descreve a entrega e não o conteúdo. Só é zerado quando o servidor **aceita** a linha.
 */
sealed interface RestRowState {

    /**
     * Histórico de recusa desta linha. `null` = o servidor **nunca** recusou esta linha.
     *
     * Sempre `null` em [Synced] (o servidor aceitou; o histórico cumpriu o seu papel).
     */
    val rejection: RestRejection? get() = null

    /** Gravado e confirmado pelo servidor. */
    data object Synced : RestRowState

    /**
     * Na outbox, aguardando o próximo ciclo de sync. [attempts] > 0 e [lastError] preenchido =
     * já houve tentativa que falhou de forma **retentável** (útil para "tentando enviar…").
     *
     * **[rejection] preenchido aqui NÃO é pendência confiável**: é uma linha que o servidor já
     * recusou e que o usuário tocou de novo (tipicamente offline). Ver [hasDeliveryTrouble].
     */
    data class Pending(
        val op: SyncOpType,
        val attempts: Int = 0,
        val lastError: String? = null,
        override val rejection: RestRejection? = null,
    ) : RestRowState

    /**
     * O servidor **recusou** (4xx terminal ou 402). A linha continua no espelho, visível, com o erro
     * preservado — nunca é revertida em silêncio. Só volta a ser enviada por retry explícito
     * ([OfflineFirstRestRepository.requeueFailed]).
     */
    data class Failed(
        val op: SyncOpType,
        val code: Int,
        val message: String?,
        val attempts: Int = 0,
        override val rejection: RestRejection? = null,
    ) : RestRowState {
        /** `true` se a recusa foi por **cota** (402) — o caminho é o Paywall, não "tentar de novo". */
        val isQuota: Boolean get() = code == 402
    }

    val isSynced: Boolean get() = this is Synced
    val isPending: Boolean get() = this is Pending
    val isFailed: Boolean get() = this is Failed
}

/**
 * `true` se o servidor **já recusou** esta linha alguma vez — mesmo que o usuário a tenha tocado
 * depois e ela esteja de volta à fila como [RestRowState.Pending].
 */
val RestRowState.wasRejected: Boolean get() = rejection != null

/**
 * **O sinal a usar para decidir se uma escrita pode ser dada por boa.** `true` quando a linha não
 * está confirmada no servidor **e já teve problema na entrega**: recusada agora, recusada antes
 * (ainda que tocada depois) ou pendente após uma tentativa que falhou.
 *
 * O complemento — [isUntriedPending] — é a pendência **legítima** do offline-first, que o app deve
 * tratar como normal: sinalizar toda pendência transformaria o trajeto sem sinal num alarme
 * contínuo, e alarme contínuo é alarme ignorado.
 */
val RestRowState.hasDeliveryTrouble: Boolean
    get() = when (this) {
        is RestRowState.Synced -> false
        is RestRowState.Failed -> true
        is RestRowState.Pending -> attempts > 0 || rejection != null
    }

/**
 * Pendência **limpa**: está na outbox, nunca foi tentada e nunca foi recusada. É o caso normal de um
 * app offline-first — o usuário marcou sem sinal e aquilo vai subir.
 */
val RestRowState.isUntriedPending: Boolean
    get() = this is RestRowState.Pending && !hasDeliveryTrouble

/** Uma linha do espelho com o seu [state] — o par que a lista da UI consome. */
data class RestRow<T>(val model: T, val state: RestRowState) {
    val isSynced: Boolean get() = state.isSynced
    val isPending: Boolean get() = state.isPending
    val isFailed: Boolean get() = state.isFailed

    /** Ver [RestRowState.hasDeliveryTrouble] — o que a UI sinaliza e a conferência não dá por bom. */
    val hasDeliveryTrouble: Boolean get() = state.hasDeliveryTrouble

    /** Ver [RestRowState.wasRejected]. */
    val wasRejected: Boolean get() = state.wasRejected
}

/** Deriva o [RestRowState] de uma linha crua do espelho. */
internal fun Synced_entity.toRestRowState(): RestRowState {
    if (dirty == 0L) return RestRowState.Synced
    val op = pending_op?.let { SyncOpType.fromWire(it) } ?: SyncOpType.UPDATE
    val tentativas = attempts.toInt()
    val historico = rejections.takeIf { it > 0L }?.let {
        RestRejection(count = it.toInt(), code = reject_code?.toInt() ?: 0, message = reject_error)
    }
    return if (failed != 0L) {
        RestRowState.Failed(
            op = op,
            code = fail_code?.toInt() ?: 0,
            message = last_error,
            attempts = tentativas,
            rejection = historico,
        )
    } else {
        RestRowState.Pending(
            op = op,
            attempts = tentativas,
            lastError = last_error,
            rejection = historico,
        )
    }
}
