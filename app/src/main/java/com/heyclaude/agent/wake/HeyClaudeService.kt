package com.heyclaude.agent.wake

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.heyclaude.agent.AgentIntents
import com.heyclaude.agent.HeyClaudeApp
import com.heyclaude.agent.MainActivity
import com.heyclaude.agent.R
import com.heyclaude.agent.agent.AgentLoop
import com.heyclaude.agent.apps.AppInventory
import com.heyclaude.agent.claude.ClaudeAgentClient
import com.heyclaude.agent.overlay.OverlayController
import com.heyclaude.agent.overlay.OverlayState
import com.heyclaude.agent.security.ApiKeyStore
import com.heyclaude.agent.settings.AgentSettings
import com.heyclaude.agent.speech.SpeechCommandRecognizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the persistent "listening" notification, the overlay, command
 * capture, and the bounded agent loop. Wake detection is delivered via [AgentIntents.ACTION_WAKE]
 * (from the notification action or adb); a real Porcupine detector can be slotted in later.
 */
class HeyClaudeService : LifecycleService() {

    private lateinit var overlay: OverlayController
    private lateinit var settings: AgentSettings
    private lateinit var apiKeyStore: ApiKeyStore
    private lateinit var appInventory: AppInventory
    private lateinit var speech: SpeechCommandRecognizer
    private lateinit var wakeEngine: SherpaWakeWordEngine
    private val claudeClient = ClaudeAgentClient()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private var runJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        overlay = OverlayController(this)
        settings = AgentSettings(this)
        apiKeyStore = ApiKeyStore(this)
        appInventory = AppInventory(this)
        speech = SpeechCommandRecognizer(this)
        wakeEngine = SherpaWakeWordEngine(this) { onWake() }

        overlay.onStop = { stopCurrentRun() }
        overlay.onDismiss = { overlay.hide() }
        overlay.onCommand = { text -> handleCommand(text) }
        overlay.onBubbleTap = { onWake() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        startForegroundSafely()
        Log.i(TAG, "onStartCommand action=${intent?.action}")
        when (intent?.action) {
            AgentIntents.ACTION_START -> startWakeListening()
            AgentIntents.ACTION_WAKE -> onWake()
            AgentIntents.ACTION_RUN_COMMAND ->
                intent.getStringExtra(AgentIntents.EXTRA_COMMAND)?.let { handleCommand(it) }
            AgentIntents.ACTION_STOP -> {
                fullStop()
                stopSelf()
            }
        }
        return START_STICKY
    }

    /** Begin listening for the "Hey Claude" wake word + show the persistent floating bubble. */
    private fun startWakeListening() {
        overlay.showBubble()
        wakeEngine.start()
    }

    /** Called on wake: free the mic from the wake engine, reveal the overlay, capture a command. */
    private fun onWake() {
        runJob?.cancel()
        wakeEngine.stop()
        overlay.hideBubble()
        overlay.setState(OverlayState.Listening())
        // Small delay so the wake AudioRecord fully releases the mic before Google STT grabs it.
        mainHandler.postDelayed({
            if (speech.isAvailable()) {
                speech.start(
                    onPartial = { text -> overlay.setState(OverlayState.Listening(text)) },
                    onFinal = { text -> handleCommand(text) },
                    onError = { overlay.setState(OverlayState.Listening()) }
                )
            }
        }, 350)
    }

    private fun handleCommand(command: String) {
        Log.i(TAG, "handleCommand: \"$command\"")
        speech.stop()
        wakeEngine.stop()
        runJob?.cancel()
        runJob = lifecycleScope.launch {
            overlay.setState(OverlayState.Thinking("Starting…"))
            val apiKey = apiKeyStore.getKeyOrNull().orEmpty()
            val loop = AgentLoop(
                client = claudeClient,
                appInventory = appInventory,
                settings = settings,
                apiKey = apiKey,
                onState = { state -> overlay.setState(state) }
            )
            try {
                loop.run(command)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent loop failed", e)
                overlay.setState(OverlayState.Error(e.message ?: "Unexpected error"))
            } finally {
                startWakeListening() // resume wake listening after the run ends
            }
        }
    }

    private fun stopCurrentRun() {
        runJob?.cancel()
        runJob = null
        speech.stop()
        overlay.hide()
        startWakeListening() // cancel the task but keep the wake word armed
    }

    private fun fullStop() {
        runJob?.cancel()
        runJob = null
        speech.stop()
        wakeEngine.release()
        overlay.hide()
        overlay.hideBubble()
    }

    private fun startForegroundSafely() {
        try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), type)
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed (microphone permission not granted?)", e)
        }
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val wakeIntent = Intent(this, WakeTriggerReceiver::class.java).setAction(AgentIntents.ACTION_WAKE)
        val wakePending = PendingIntent.getBroadcast(
            this, 1, wakeIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = Intent(this, HeyClaudeService::class.java).setAction(AgentIntents.ACTION_STOP)
        val stopPending = PendingIntent.getService(
            this, 2, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, HeyClaudeApp.LISTENING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Hey Claude is active")
            .setContentText("Listening for \"Hey Claude\"")
            .setOngoing(true)
            .setContentIntent(openApp)
            .addAction(0, "Wake now", wakePending)
            .addAction(0, "Stop", stopPending)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    override fun onDestroy() {
        fullStop()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "HeyClaudeService"
        private const val NOTIF_ID = 42

        fun start(context: Context) {
            val intent = Intent(context, HeyClaudeService::class.java).setAction(AgentIntents.ACTION_START)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.startForegroundService(
                Intent(context, HeyClaudeService::class.java).setAction(AgentIntents.ACTION_STOP)
            )
        }
    }
}
