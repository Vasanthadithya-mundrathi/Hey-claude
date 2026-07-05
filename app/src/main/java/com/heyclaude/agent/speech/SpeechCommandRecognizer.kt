package com.heyclaude.agent.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Google STT command capture with app-side endpointing. Android's recognizer often ends a session on
 * its own short pause (ignoring the silence-length hints), so we keep re-listening and accumulate the
 * pieces, and only finalize after the user has actually been silent for [IDLE_MS] (~3s) — so a
 * mid-sentence pause never cuts them off. Must be driven on the main thread.
 */
class SpeechCommandRecognizer(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false

    private val segments = mutableListOf<String>()
    private var lastPartial = ""
    private var startedAt = 0L

    private var onPartial: (String) -> Unit = {}
    private var onFinal: (String) -> Unit = {}
    private var onError: (String) -> Unit = {}

    private val finalizeRunnable = Runnable { finalize() }

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun start(
        onPartial: (String) -> Unit,
        onFinal: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isAvailable()) {
            onError("Speech recognition is unavailable — type your command.")
            return
        }
        this.onPartial = onPartial
        this.onFinal = onFinal
        this.onError = onError
        active = true
        segments.clear()
        lastPartial = ""
        startedAt = SystemClock.elapsedRealtime()
        armIdle(FIRST_IDLE_MS) // give a little longer to start speaking
        listenSession()
    }

    fun stop() {
        active = false
        main.removeCallbacks(finalizeRunnable)
        recognizer?.run {
            runCatching { cancel() }
            runCatching { destroy() }
        }
        recognizer = null
    }

    private fun listenSession() {
        if (!active) return
        recognizer?.run { runCatching { destroy() } }
        val sr = SpeechRecognizer.createSpeechRecognizer(context)
        recognizer = sr
        sr.setRecognitionListener(listener)
        runCatching { sr.startListening(buildIntent()) }
    }

    private fun armIdle(delay: Long) {
        main.removeCallbacks(finalizeRunnable)
        main.postDelayed(finalizeRunnable, delay)
    }

    private fun preview(): String =
        (segments + lastPartial).filter { it.isNotBlank() }.joinToString(" ").trim()

    private fun finalize() {
        if (!active) return
        active = false
        main.removeCallbacks(finalizeRunnable)
        recognizer?.run { runCatching { cancel() }; runCatching { destroy() } }
        recognizer = null
        val text = preview()
        if (text.isBlank()) onError("Didn't catch that — say the wake word again or type it.")
        else onFinal(text)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() { main.removeCallbacks(finalizeRunnable) }
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onPartialResults(partialResults: Bundle?) {
            firstResult(partialResults)?.takeIf { it.isNotBlank() }?.let {
                lastPartial = it
                onPartial(preview())
                armIdle(IDLE_MS)
            }
        }

        override fun onResults(results: Bundle?) {
            firstResult(results)?.takeIf { it.isNotBlank() }?.let {
                segments.add(it)
                lastPartial = ""
                onPartial(preview())
            }
            // Google ended this session; keep listening for more unless the user has gone quiet.
            if (active) {
                armIdle(IDLE_MS)
                listenSession()
            }
        }

        override fun onError(error: Int) {
            if (!active) return
            val recoverable = error == SpeechRecognizer.ERROR_NO_MATCH ||
                error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT ||
                error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                error == SpeechRecognizer.ERROR_CLIENT
            val elapsed = SystemClock.elapsedRealtime() - startedAt
            if (recoverable && elapsed < MAX_TOTAL_MS) {
                // Silence/timeout: keep the mic open; the idle timer decides when we're really done.
                main.postDelayed({ listenSession() }, 150)
            } else {
                Log.w(TAG, "speech error $error; finalizing")
                finalize()
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun buildIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }

    private fun firstResult(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    companion object {
        private const val TAG = "HeyClaudeSpeech"
        private const val IDLE_MS = 3000L        // finalize after ~3s of real silence
        private const val FIRST_IDLE_MS = 6000L  // grace period to start speaking
        private const val MAX_TOTAL_MS = 25_000L // hard safety cap
    }
}
