package br.com.codecacto.kmplib.platform.tts

import br.com.codecacto.kmplib.core.util.AppLogger
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryPlayback
import platform.AVFAudio.AVSpeechBoundary
import platform.AVFAudio.AVSpeechSynthesisVoice
import platform.AVFAudio.AVSpeechSynthesisVoiceGender
import platform.AVFAudio.AVSpeechSynthesizer
import platform.AVFAudio.AVSpeechSynthesizerDelegateProtocol
import platform.AVFAudio.AVSpeechUtterance
import platform.AVFAudio.AVSpeechUtteranceDefaultSpeechRate
import platform.darwin.NSObject
import kotlinx.cinterop.ObjCSignatureOverride

/**
 * Implementação iOS do [TtsController] usando `AVSpeechSynthesizer` (AVFoundation).
 *
 * A disponibilidade de idioma é resolvida por `AVSpeechSynthesisVoice(language:)` (`nil` →
 * indisponível). O [state] é atualizado por um `AVSpeechSynthesizerDelegateProtocol`. Best-effort:
 * nada lança; voz ausente apenas não fala.
 *
 * Observação sobre a velocidade: a `rate` multiplataforma (`1f` = natural, [MIN_TTS_RATE]..
 * [MAX_TTS_RATE]) é convertida para a escala da `AVSpeechUtterance` ancorando `1f` em
 * `AVSpeechUtteranceDefaultSpeechRate` e clampando no intervalo válido `[Min, Max]` do sistema.
 */
@OptIn(ExperimentalForeignApi::class)
class IosTtsController : TtsController {

    private companion object {
        const val TAG = "TtsController"
    }

    private val _state = MutableStateFlow(TtsState.Idle)
    override val state: StateFlow<TtsState> = _state.asStateFlow()

    private val _lastFailure = MutableStateFlow<TtsFailureReason?>(null)
    override val lastFailure: StateFlow<TtsFailureReason?> = _lastFailure.asStateFlow()

    private var currentRate: Float = 1f
    private var voiceGender: TtsVoiceGender = TtsVoiceGender.Female
    /** Voz fixada por [setVoice] (`identifier`); `null` = automática pelo gênero. */
    private var voiceId: String? = null
    private var released = false

    private val synthesizer = AVSpeechSynthesizer()

    private val delegate = object : NSObject(), AVSpeechSynthesizerDelegateProtocol {
        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didStartSpeechUtterance: AVSpeechUtterance
        ) {
            _state.value = TtsState.Speaking
            queueUtterances.indexOfFirst { it === didStartSpeechUtterance }.takeIf { it >= 0 }?.let { i ->
                _queue.value = _queue.value?.copy(index = queueOffset + i, isPaused = false)
            }
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didFinishSpeechUtterance: AVSpeechUtterance
        ) {
            val i = queueUtterances.indexOfFirst { it === didFinishSpeechUtterance }
            if (i >= 0 && i < queueUtterances.lastIndex) return // a fila segue: continua "falando"
            if (i >= 0) _queue.value = _queue.value?.copy(isFinished = true)
            if (_state.value != TtsState.Error) _state.value = TtsState.Idle
        }

        @ObjCSignatureOverride
        override fun speechSynthesizer(
            synthesizer: AVSpeechSynthesizer,
            didCancelSpeechUtterance: AVSpeechUtterance
        ) {
            if (_state.value != TtsState.Error) _state.value = TtsState.Idle
        }
    }

    init {
        synthesizer.delegate = delegate
        // Sessão de áudio em .playback: fala sai no volume de mídia e IGNORA o botão de silencioso
        // (essencial num app de acessibilidade). Best-effort — nunca lança.
        try {
            val session = AVAudioSession.sharedInstance()
            session.setCategory(AVAudioSessionCategoryPlayback, error = null)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Falha ao configurar AVAudioSession: ${e.message}")
        }
    }

    override suspend fun speak(text: String, langTag: String, rate: Float) {
        if (released) return
        _lastFailure.value = null
        val effectiveRate = resolveTtsSpeakRate(rate, currentRate)
        currentRate = effectiveRate
        try {
            val normalized = normalizeTtsLangTag(langTag)
            // Seleção por gênero (best-effort): tenta uma voz do idioma + gênero pedido; se não
            // houver, faz fallback para a voz padrão do idioma (comportamento anterior).
            val voice = pickIosVoice(normalized, voiceGender)
                ?: AVSpeechSynthesisVoice.voiceWithLanguage(normalized)
            if (voice == null) {
                // Voz indisponível NUNCA bloqueia: não fala, e diz por quê em [lastFailure].
                _lastFailure.value = TtsFailureReason.LanguageNotSupported
                if (_state.value == TtsState.Speaking) _state.value = TtsState.Idle
                return
            }
            if (synthesizer.speaking) {
                synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
            }
            val utterance = AVSpeechUtterance(string = text)
            utterance.voice = voice
            utterance.rate = iosRate(effectiveRate)
            utterance.volume = 1.0f  // volume máximo do utterance
            synthesizer.speakUtterance(utterance)
        } catch (e: Exception) {
            AppLogger.w(TAG, "Falha ao falar: ${e.message}")
            _lastFailure.value = TtsFailureReason.PlaybackFailed
            _state.value = TtsState.Error
        }
    }

    // ---- Fila (2.355.0) ----
    private val _queue = MutableStateFlow<TtsQueueProgress?>(null)
    override val queueProgress: StateFlow<TtsQueueProgress?> = _queue.asStateFlow()
    private var queueUtterances: List<AVSpeechUtterance> = emptyList()
    private var queueOffset = 0

    /** Fila inteira na fila do `AVSpeechSynthesizer` (segue em 2º plano com `UIBackgroundModes audio`). */
    override fun speakQueue(chunks: List<String>, langTag: String, rate: Float, startIndex: Int) {
        if (released || chunks.isEmpty()) return
        _lastFailure.value = null
        val effectiveRate = resolveTtsSpeakRate(rate, currentRate)
        currentRate = effectiveRate
        val normalized = normalizeTtsLangTag(langTag)
        val voice = pickIosVoice(normalized, voiceGender) ?: AVSpeechSynthesisVoice.voiceWithLanguage(normalized)
        if (voice == null) {
            _lastFailure.value = TtsFailureReason.LanguageNotSupported
            return
        }
        if (synthesizer.speaking) synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
        val from = startIndex.coerceIn(0, chunks.lastIndex)
        queueOffset = from
        queueUtterances = chunks.drop(from).map { text ->
            AVSpeechUtterance(string = text).also { it.voice = voice; it.rate = iosRate(effectiveRate); it.volume = 1.0f }
        }
        _queue.value = TtsQueueProgress(index = from, total = chunks.size)
        queueUtterances.forEach { synthesizer.speakUtterance(it) }
    }

    override fun pauseQueue() {
        val q = _queue.value ?: return
        if (q.isFinished || q.isPaused) return
        synthesizer.pauseSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryWord)
        _queue.value = q.copy(isPaused = true)
    }

    override fun resumeQueue() {
        val q = _queue.value ?: return
        if (!q.isPaused) return
        synthesizer.continueSpeaking()
        _queue.value = q.copy(isPaused = false)
    }

    override fun stop() {
        try {
            if (synthesizer.speaking) {
                synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Falha ao parar TTS: ${e.message}")
        }
        if (_state.value != TtsState.Error) _state.value = TtsState.Idle
    }

    override suspend fun isLanguageAvailable(langTag: String): TtsVoiceAvailability {
        return try {
            val normalized = normalizeTtsLangTag(langTag)
            if (AVSpeechSynthesisVoice.voiceWithLanguage(normalized) != null) {
                TtsVoiceAvailability.Available
            } else {
                // O iOS não distingue "dados ausentes" de "não suportado": reporta NotSupported.
                TtsVoiceAvailability.NotSupported
            }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Falha ao checar idioma: ${e.message}")
            TtsVoiceAvailability.NotSupported
        }
    }

    override fun setRate(rate: Float) {
        currentRate = clampTtsRate(rate)
    }

    override fun setVoiceGender(gender: TtsVoiceGender) {
        voiceGender = gender
    }

    /**
     * Best-effort: procura em `AVSpeechSynthesisVoice.speechVoices()` uma voz do idioma [langTag]
     * (prefixo do `language`, ex.: `pt` casa `pt-BR`/`pt-PT`) **e** do [gender] pedido
     * (`AVSpeechSynthesisVoiceGender.AVSpeechSynthesisVoiceGenderMale`/`Female`, iOS 13+). Prefere o match de idioma exato ao de
     * prefixo. Retorna `null` se nada casar (o chamador cai no `voiceWithLanguage`). Nunca lança.
     */
    override fun setVoice(id: String?) {
        voiceId = id
    }

    override suspend fun voices(langTag: String): List<TtsVoice> = try {
        val all = AVSpeechSynthesisVoice.speechVoices()
            .filterIsInstance<AVSpeechSynthesisVoice>()
            .map { v ->
                TtsVoice(
                    id = v.identifier,
                    name = v.name,
                    langTag = v.language,
                    gender = when (v.gender) {
                        AVSpeechSynthesisVoiceGender.AVSpeechSynthesisVoiceGenderMale -> TtsVoiceGender.Male
                        AVSpeechSynthesisVoiceGender.AVSpeechSynthesisVoiceGenderFemale -> TtsVoiceGender.Female
                        else -> null
                    },
                )
            }
        sortVoicesForLang(all, langTag)
    } catch (e: Exception) {
        AppLogger.w(TAG, "Falha ao listar vozes: ${e.message}")
        emptyList()
    }

    private fun pickIosVoice(langTag: String, gender: TtsVoiceGender): AVSpeechSynthesisVoice? {
        // A voz escolhida pela pessoa ([setVoice]) vence o gênero, se ainda existir e for do idioma.
        voiceId?.let { id ->
            val chosen = AVSpeechSynthesisVoice.voiceWithIdentifier(id)
            if (chosen != null && chosen.language.lowercase().substringBefore('-') == langTag.lowercase().substringBefore('-')) {
                return chosen
            }
        }
        return try {
            val target = when (gender) {
                TtsVoiceGender.Female -> AVSpeechSynthesisVoiceGender.AVSpeechSynthesisVoiceGenderFemale
                TtsVoiceGender.Male -> AVSpeechSynthesisVoiceGender.AVSpeechSynthesisVoiceGenderMale
            }
            val exact = langTag.lowercase()
            val languageOnly = exact.substringBefore('-')
            val voices = AVSpeechSynthesisVoice.speechVoices()
                .filterIsInstance<AVSpeechSynthesisVoice>()
                .filter { it.gender == target }
            voices.firstOrNull { it.language.lowercase() == exact }
                ?: voices.firstOrNull { it.language.lowercase().startsWith(languageOnly) }
        } catch (e: Exception) {
            AppLogger.w(TAG, "Falha ao selecionar voz por gênero: ${e.message}")
            null
        }
    }

    override fun release() {
        released = true
        try {
            if (synthesizer.speaking) {
                synthesizer.stopSpeakingAtBoundary(AVSpeechBoundary.AVSpeechBoundaryImmediate)
            }
            synthesizer.delegate = null
        } catch (e: Exception) {
            AppLogger.w(TAG, "Falha ao liberar TTS: ${e.message}")
        }
        _state.value = TtsState.Idle
    }

    /**
     * Converte a `rate` multiplataforma (1f = natural) para a escala da `AVSpeechUtterance`,
     * ancorando 1f no `AVSpeechUtteranceDefaultSpeechRate` e clampando no intervalo válido do sistema.
     */
    private fun iosRate(rate: Float): Float {
        val anchored = AVSpeechUtteranceDefaultSpeechRate * rate
        val min = platform.AVFAudio.AVSpeechUtteranceMinimumSpeechRate
        val max = platform.AVFAudio.AVSpeechUtteranceMaximumSpeechRate
        return anchored.coerceIn(min, max)
    }
}

actual fun createTtsController(): TtsController = IosTtsController()
