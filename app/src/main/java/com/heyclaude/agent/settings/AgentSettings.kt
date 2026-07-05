package com.heyclaude.agent.settings

import android.content.Context

/** Non-secret app settings. The API key lives separately in [com.heyclaude.agent.security.ApiKeyStore]. */
class AgentSettings(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("hey_claude_settings", Context.MODE_PRIVATE)

    var model: String
        get() = prefs.getString(KEY_MODEL, DEFAULT_MODEL) ?: DEFAULT_MODEL
        set(value) = prefs.edit().putString(KEY_MODEL, value.trim().ifEmpty { DEFAULT_MODEL }).apply()

    var useScreenshots: Boolean
        get() = prefs.getBoolean(KEY_USE_SCREENSHOTS, true)
        set(value) = prefs.edit().putBoolean(KEY_USE_SCREENSHOTS, value).apply()

    companion object {
        // Claude Sonnet 5 — vision-capable, good speed/cost balance for a tight agent loop.
        const val DEFAULT_MODEL = "claude-sonnet-5"
        const val MAX_STEPS = 15
        const val MAX_DURATION_MS = 90_000L

        private const val KEY_MODEL = "model"
        private const val KEY_USE_SCREENSHOTS = "use_screenshots"
    }
}
