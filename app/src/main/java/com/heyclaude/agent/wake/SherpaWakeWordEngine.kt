package com.heyclaude.agent.wake

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

/**
 * Offline "Hey Claude" wake word via sherpa-onnx keyword spotting (Apache-2.0, no cloud, no access
 * key). Runs an AudioRecord loop on a background thread and calls [onWake] on the main thread when
 * the keyword fires. Best-effort: if the native library or model can't load, [start] returns false
 * and the app falls back to the notification/adb wake trigger.
 */
class SherpaWakeWordEngine(
    private val context: Context,
    private val onWake: () -> Unit
) {
    @Volatile private var running = false
    private var thread: Thread? = null
    private var spotter: KeywordSpotter? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun start(): Boolean {
        if (running) return true
        if (!ensureSpotter()) return false
        running = true
        thread = Thread({ loop() }, "hey-claude-kws").apply { isDaemon = true; start() }
        return true
    }

    fun stop() {
        running = false
        thread?.let { runCatching { it.join(600) } }
        thread = null
    }

    fun release() {
        stop()
        runCatching { spotter?.release() }
        spotter = null
    }

    private fun ensureSpotter(): Boolean {
        spotter?.let { return true }
        return try {
            val config = KeywordSpotterConfig(
                featConfig = FeatureConfig(sampleRate = SAMPLE_RATE, featureDim = 80),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = "kws/encoder.int8.onnx",
                        decoder = "kws/decoder.int8.onnx",
                        joiner = "kws/joiner.int8.onnx"
                    ),
                    tokens = "kws/tokens.txt",
                    numThreads = 2,
                    modelType = "zipformer2"
                ),
                keywordsFile = "kws/keywords.txt",
                keywordsScore = 2.5f,
                keywordsThreshold = 0.15f
            )
            spotter = KeywordSpotter(context.assets, config)
            Log.i(TAG, "Keyword spotter ready")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "KWS unavailable (${t.message}); using manual wake trigger")
            false
        }
    }

    private fun loop() {
        val spotter = this.spotter ?: return
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val chunk = SAMPLE_RATE / 10 // 100 ms
        val recorder = try {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, chunk * 2 * 2)
            )
        } catch (t: Throwable) {
            Log.w(TAG, "AudioRecord init failed: ${t.message}")
            return
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            recorder.release()
            return
        }

        val stream = spotter.createStream()
        val buffer = ShortArray(chunk)
        recorder.startRecording()
        try {
            while (running) {
                val n = recorder.read(buffer, 0, buffer.size)
                if (n <= 0) continue
                val samples = FloatArray(n) { buffer[it] / 32768.0f }
                stream.acceptWaveform(samples, SAMPLE_RATE)
                while (spotter.isReady(stream)) spotter.decode(stream)
                val keyword = spotter.getResult(stream).keyword
                if (keyword.isNotEmpty()) {
                    spotter.reset(stream)
                    Log.i(TAG, "Wake word detected: $keyword")
                    mainHandler.post(onWake)
                }
            }
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
            runCatching { stream.release() }
        }
    }

    companion object {
        private const val TAG = "HeyClaudeKWS"
        private const val SAMPLE_RATE = 16000
    }
}
