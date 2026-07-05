package com.heyclaude.agent

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

class HeyClaudeApp : Application() {

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            LISTENING_CHANNEL_ID,
            "Hey Claude listening",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows that Hey Claude is active and listening for the wake phrase."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        const val LISTENING_CHANNEL_ID = "hey_claude_listening"
    }
}
