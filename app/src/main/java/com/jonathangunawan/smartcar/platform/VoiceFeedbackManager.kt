package com.jonathangunawan.smartcar.platform

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

class VoiceFeedbackManager(context: Context) {
    private val appContext = context.applicationContext
    private val utteranceCounter = AtomicLong(0L)
    private val pendingUtterances = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val idLocale = Locale.forLanguageTag("id-ID")
                val result = tts?.setLanguage(idLocale)
                if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
                    tts?.language = Locale.getDefault()
                }
                tts?.setSpeechRate(1.05f)
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) {
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) {
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        utteranceId?.let { pendingUtterances.remove(it)?.complete(Unit) }
                    }
                })
                ready = true
            }
        }
    }

    fun speak(
        text: String,
        enabled: Boolean = true,
        flushQueue: Boolean = true
    ) {
        if (!enabled || !ready || text.isBlank()) return
        val id = "smartcar_tts_${utteranceCounter.incrementAndGet()}"
        val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        tts?.speak(text, queueMode, null, id)
    }

    suspend fun speakAndAwait(
        text: String,
        enabled: Boolean = true,
        flushQueue: Boolean = true,
        maxWaitMs: Long = 3200L
    ) {
        if (!enabled || !ready || text.isBlank()) return
        val id = "smartcar_tts_${utteranceCounter.incrementAndGet()}"
        val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val deferred = CompletableDeferred<Unit>()
        pendingUtterances[id] = deferred
        try {
            val status = tts?.speak(text, queueMode, null, id)
            if (status == TextToSpeech.SUCCESS) {
                withTimeoutOrNull(maxWaitMs) {
                    deferred.await()
                }
            }
        } finally {
            pendingUtterances.remove(id)
        }
    }

    fun stop() {
        pendingUtterances.values.forEach { it.complete(Unit) }
        pendingUtterances.clear()
        runCatching { tts?.stop() }
    }

    fun shutdown() {
        ready = false
        stop()
        runCatching { tts?.shutdown() }
        tts = null
    }
}
