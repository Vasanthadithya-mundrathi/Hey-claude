package com.heyclaude.agent.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Stores the Anthropic API key in EncryptedSharedPreferences. The key is never logged
 * and never hardcoded. Falls back to plain prefs only if the keystore is unavailable
 * (should not happen on a real device), so the app stays usable during testing.
 */
class ApiKeyStore(context: Context) {

    private val prefs: SharedPreferences = try {
        val masterKey = MasterKey.Builder(context.applicationContext)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context.applicationContext,
            "hey_claude_secrets",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (t: Throwable) {
        context.applicationContext.getSharedPreferences("hey_claude_secrets_fallback", Context.MODE_PRIVATE)
    }

    fun hasKey(): Boolean = !getKeyOrNull().isNullOrBlank()

    fun getKeyOrNull(): String? = prefs.getString(KEY, null)

    fun saveKey(value: String) {
        require(value.isNotBlank()) { "API key must not be blank" }
        prefs.edit().putString(KEY, value.trim()).apply()
    }

    fun clearKey() {
        prefs.edit().remove(KEY).apply()
    }

    companion object {
        private const val KEY = "anthropic_api_key"
    }
}
