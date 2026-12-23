package com.jonathangunawan.smartcar.platform

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class VoiceInputState(
    val isListening: Boolean = false,
    val partialTranscript: String = "",
    val errorMessage: String? = null
)

class VoiceRecognizerManager(
    private val context: Context,
    private val onFinalTranscript: (String) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow(VoiceInputState())
    val state: StateFlow<VoiceInputState> = _state.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null

    fun hasRecordAudioPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(appContext)

    fun startListening(languageTag: String = "id-ID") {
        val resolvedLang = languageTag.ifBlank { "id-ID" }
        mainHandler.post {
            if (!hasRecordAudioPermission()) {
                _state.value = VoiceInputState(
                    isListening = false,
                    errorMessage = "Izin mikrofon belum diberikan."
                )
                return@post
            }
            if (!isAvailable()) {
                _state.value = VoiceInputState(
                    isListening = false,
                    errorMessage = "Layanan Speech Recognition tidak tersedia di perangkat ini."
                )
                return@post
            }

            ensureRecognizer()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, resolvedLang)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, resolvedLang)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }

            _state.value = VoiceInputState(isListening = true, partialTranscript = "", errorMessage = null)
            runCatching {
                speechRecognizer?.startListening(intent)
            }.onFailure { err ->
                _state.value = VoiceInputState(
                    isListening = false,
                    errorMessage = err.message ?: "Gagal memulai mikrofon."
                )
            }
        }
    }

    fun stopListening() {
        mainHandler.post {
            runCatching { speechRecognizer?.stopListening() }
            _state.value = _state.value.copy(isListening = false)
        }
    }

    fun destroy() {
        mainHandler.post {
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
            _state.value = VoiceInputState()
        }
    }

    private fun ensureRecognizer() {
        if (speechRecognizer != null) return
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(appContext).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _state.value = _state.value.copy(isListening = true, errorMessage = null)
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    _state.value = _state.value.copy(isListening = false)
                }

                override fun onError(error: Int) {
                    val message = mapErrorMessage(error)
                    _state.value = VoiceInputState(
                        isListening = false,
                        partialTranscript = "",
                        errorMessage = message
                    )
                }

                override fun onResults(results: Bundle?) {
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val transcript = matches?.firstOrNull()?.trim().orEmpty()
                    _state.value = VoiceInputState(isListening = false, partialTranscript = "", errorMessage = null)
                    if (transcript.isNotEmpty()) {
                        onFinalTranscript(transcript)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        ?.trim()
                        .orEmpty()
                    if (partial.isNotEmpty()) {
                        _state.value = _state.value.copy(partialTranscript = partial)
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun mapErrorMessage(errorCode: Int): String = when (errorCode) {
        SpeechRecognizer.ERROR_AUDIO -> "Gagal merekam audio dari mikrofon."
        SpeechRecognizer.ERROR_CLIENT -> "Sesi suara dibatalkan."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Izin mikrofon diperlukan."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
            "Koneksi layanan suara bermasalah; coba ketik perintah atau unduh bahasa Indonesia offline."
        SpeechRecognizer.ERROR_NO_MATCH -> "Ucapan tidak dikenali, silakan coba lagi."
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Mikrofon sedang sibuk, tunggu sebentar."
        SpeechRecognizer.ERROR_SERVER -> "Server speech recognition bermasalah."
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Tidak ada suara yang terdeteksi."
        else -> "Error pengenalan suara (kode $errorCode)."
    }
}
