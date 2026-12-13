package com.lagradost.quicknovel.util.translation.ai

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Local encrypted credentials; never written to ordinary preferences or logs. */
object AiTranslationSettings {
    private const val PREFS_NAME = "quicknovel_ai_secrets"
    private const val KEYS = "gemini_keys"
    private const val ACTIVE_KEY = "active_gemini_key"
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

    private fun preferences(context: Context) =
        EncryptedSharedPreferences.create(
            context.applicationContext,
            PREFS_NAME,
            MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

    fun getKeys(context: Context): List<String> =
        preferences(context).getString(KEYS, "").orEmpty()
            .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()

    fun saveKeys(context: Context, keys: List<String>) {
        val cleaned = keys.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        preferences(context).edit().putString(KEYS, cleaned.joinToString("\n"))
            .putInt(ACTIVE_KEY, 0).apply()
    }

    fun getActiveKeyIndex(context: Context): Int {
        val keys = getKeys(context)
        return if (keys.isEmpty()) 0 else preferences(context).getInt(ACTIVE_KEY, 0).coerceIn(keys.indices)
    }

    fun setActiveKeyIndex(context: Context, index: Int) {
        val keys = getKeys(context)
        if (keys.isNotEmpty()) preferences(context).edit().putInt(ACTIVE_KEY, index.coerceIn(keys.indices)).apply()
    }

    fun getActiveKey(context: Context): String? = getKeys(context).getOrNull(getActiveKeyIndex(context))
    fun hasKey(context: Context): Boolean = !getActiveKey(context).isNullOrBlank()

    fun getModel(context: Context): String =
        preferences(context).getString("gemini_model", DEFAULT_MODEL)?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL

    fun setModel(context: Context, model: String) {
        preferences(context).edit().putString("gemini_model", model.trim()).apply()
    }

    fun clear(context: Context) {
        preferences(context).edit().clear().apply()
    }
}
