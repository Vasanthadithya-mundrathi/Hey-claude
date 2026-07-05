package com.heyclaude.agent.wake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.heyclaude.agent.AgentIntents
import com.heyclaude.agent.BuildConfig
import com.heyclaude.agent.accessibility.ClaudeAgentAccessibilityService
import com.heyclaude.agent.apps.AppInventory
import com.heyclaude.agent.security.ApiKeyStore

/**
 * Exported entry point so a wake trigger can arrive from the notification action or, during testing,
 * from adb:
 *   adb shell am broadcast -n com.heyclaude.agent/.wake.WakeTriggerReceiver -a com.heyclaude.agent.action.WAKE
 *   adb shell am broadcast -n com.heyclaude.agent/.wake.WakeTriggerReceiver \
 *       -a com.heyclaude.agent.action.RUN_COMMAND --es command "open the settings app"
 */
class WakeTriggerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: AgentIntents.ACTION_WAKE
        if (action == AgentIntents.ACTION_SET_API_KEY && BuildConfig.DEBUG) {
            intent.getStringExtra(AgentIntents.EXTRA_API_KEY)?.takeIf { it.isNotBlank() }?.let {
                ApiKeyStore(context).saveKey(it)
            }
            return
        }
        if (action == AgentIntents.ACTION_DUMP_APPS && BuildConfig.DEBUG) {
            val inv = AppInventory(context)
            val installed = inv.launchableApps()
            val running = runCatching { inv.recentApps(System.currentTimeMillis()) }.getOrDefault(emptyList())
            Log.i(TAG, "installed launchable apps: ${installed.size}")
            installed.take(40).forEach { Log.i(TAG, "  app: ${it.label} => ${it.packageName}") }
            Log.i(TAG, "usage access: ${inv.hasUsageAccess()}; recently running: ${running.size}")
            running.forEach { Log.i(TAG, "  running: ${it.label} => ${it.packageName}") }
            Log.i(TAG, "foreground app: ${ClaudeAgentAccessibilityService.current()?.foregroundPackage()}")
            return
        }
        val forward = Intent(context, HeyClaudeService::class.java).apply {
            this.action = action
            if (intent.hasExtra(AgentIntents.EXTRA_COMMAND)) {
                putExtra(AgentIntents.EXTRA_COMMAND, intent.getStringExtra(AgentIntents.EXTRA_COMMAND))
            }
        }
        ContextCompat.startForegroundService(context, forward)
    }

    companion object {
        private const val TAG = "HeyClaudeApps"
    }
}
