package com.heyclaude.agent.permissions

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.text.TextUtils
import androidx.core.content.ContextCompat
import com.heyclaude.agent.accessibility.ClaudeAgentAccessibilityService
import com.heyclaude.agent.security.ApiKeyStore

enum class SetupPermission { Microphone, Notifications, Overlay, Accessibility, ApiKey }

/** Pure-ish checks for the setup screen. Each returns whether the requirement is satisfied. */
object PermissionChecklist {

    fun hasMicrophone(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, android.Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun hasNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun hasOverlay(context: Context): Boolean = Settings.canDrawOverlays(context)

    fun hasAccessibility(context: Context): Boolean {
        val expected = ComponentName(context, ClaudeAgentAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        for (component in splitter) {
            if (component.equals(expected, ignoreCase = true)) return true
        }
        return false
    }

    fun hasApiKey(context: Context): Boolean = ApiKeyStore(context).hasKey()

    fun isSatisfied(context: Context, permission: SetupPermission): Boolean = when (permission) {
        SetupPermission.Microphone -> hasMicrophone(context)
        SetupPermission.Notifications -> hasNotifications(context)
        SetupPermission.Overlay -> hasOverlay(context)
        SetupPermission.Accessibility -> hasAccessibility(context)
        SetupPermission.ApiKey -> hasApiKey(context)
    }

    /** Everything except the API key is a system-level grant; the key is entered in-app. */
    fun allReady(context: Context): Boolean =
        SetupPermission.entries.all { isSatisfied(context, it) }
}
