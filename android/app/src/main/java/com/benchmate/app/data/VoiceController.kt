package com.benchmate.app.data

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.benchmate.app.domain.VoiceTextNormalizer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import java.util.UUID

data class VoiceUiState(
    val isListening: Boolean = false,
    val isSpeaking: Boolean = false,
    val isTtsReady: Boolean = false,
    val isSpeechAvailable: Boolean = false,
    val partialTranscript: String = "",
    val finalTranscript: String = "",
    val errorMessage: String? = null
)

class VoiceController(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(
        VoiceUiState(
            isSpeechAvailable = SpeechRecognizer.isRecognitionAvailable(appContext)
        )
    )
    val state: StateFlow<VoiceUiState> = _state.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var textToSpeech: TextToSpeech? = null
    private var onResultCallback: ((String) -> Unit)? = null

    init {
        initTextToSpeech()
    }

    private fun initTextToSpeech() {
        textToSpeech = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val tts = textToSpeech
                val langResult = tts?.setLanguage(Locale.ITALIAN)
                val ready = langResult != TextToSpeech.LANG_MISSING_DATA &&
                        langResult != TextToSpeech.LANG_NOT_SUPPORTED

                if (!ready) {
                    tts?.setLanguage(Locale.getDefault())
                }

                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _state.update { it.copy(isSpeaking = true) }
                    }

                    override fun onDone(utteranceId: String?) {
                        _state.update { it.copy(isSpeaking = false) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        _state.update { it.copy(isSpeaking = false) }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        _state.update { it.copy(isSpeaking = false) }
                    }
                })

                _state.update { it.copy(isTtsReady = true) }
                Log.d(TAG, "TTS initialized (Italian available=$ready)")
            } else {
                Log.e(TAG, "TTS initialization failed with status=$status")
                _state.update { it.copy(isTtsReady = false) }
            }
        }
    }

    fun startListening(onFinalTranscript: (String) -> Unit = {}) {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
                _state.update {
                    it.copy(
                        isSpeechAvailable = false,
                        errorMessage = "Riconoscimento vocale non disponibile su questo dispositivo."
                    )
                }
                return@post
            }

            stopSpeaking()
            onResultCallback = onFinalTranscript

            val recognizer = ensureSpeechRecognizer()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }

            _state.update {
                it.copy(
                    isListening = true,
                    partialTranscript = "",
                    errorMessage = null
                )
            }

            try {
                recognizer.startListening(intent)
            } catch (e: Exception) {
                Log.e(TAG, "startListening failed", e)
                _state.update {
                    it.copy(
                        isListening = false,
                        errorMessage = "Impossibile avviare il microfono: ${e.message}"
                    )
                }
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            try {
                speechRecognizer?.stopListening()
            } catch (_: Exception) {
            }
            _state.update { it.copy(isListening = false) }
        }
    }

    fun speak(text: String) {
        val cleanText = VoiceTextNormalizer.sanitizeForTts(text)
        if (cleanText.isBlank()) return

        val tts = textToSpeech ?: return
        if (!_state.value.isTtsReady) {
            Log.w(TAG, "TTS not ready yet")
            return
        }

        val utteranceId = UUID.randomUUID().toString()
        tts.speak(cleanText, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stopSpeaking() {
        try {
            textToSpeech?.stop()
        } catch (_: Exception) {
        }
        _state.update { it.copy(isSpeaking = false) }
    }

    fun clearError() {
        _state.update { it.copy(errorMessage = null) }
    }

    fun release() {
        mainHandler.post {
            try {
                speechRecognizer?.cancel()
                speechRecognizer?.destroy()
            } catch (_: Exception) {
            }
            speechRecognizer = null
        }
        try {
            textToSpeech?.stop()
            textToSpeech?.shutdown()
        } catch (_: Exception) {
        }
        textToSpeech = null
    }

    private fun ensureSpeechRecognizer(): SpeechRecognizer {
        speechRecognizer?.let { return it }

        return SpeechRecognizer.createSpeechRecognizer(appContext).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.update { it.copy(isListening = true, errorMessage = null) }
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit

                override fun onEndOfSpeech() {
                    _state.update { it.copy(isListening = false) }
                }

                override fun onError(error: Int) {
                    val message = VoiceTextNormalizer.mapSpeechErrorCode(error)
                    Log.w(TAG, "SpeechRecognizer error=$error ($message)")
                    _state.update {
                        it.copy(
                            isListening = false,
                            errorMessage = message
                        )
                    }
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val normalized = VoiceTextNormalizer.normalizeQuestion(
                        matches?.firstOrNull().orEmpty()
                    )
                    _state.update {
                        it.copy(
                            isListening = false,
                            partialTranscript = "",
                            finalTranscript = normalized,
                            errorMessage = if (normalized.isBlank()) {
                                "Nessun testo riconosciuto."
                            } else {
                                null
                            }
                        )
                    }
                    if (normalized.isNotBlank()) {
                        onResultCallback?.invoke(normalized)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val matches = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val partial = matches?.firstOrNull().orEmpty()
                    if (partial.isNotBlank()) {
                        _state.update { it.copy(partialTranscript = partial) }
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
        }.also { speechRecognizer = it }
    }

    companion object {
        private const val TAG = "BenchMateVoice"
    }
}