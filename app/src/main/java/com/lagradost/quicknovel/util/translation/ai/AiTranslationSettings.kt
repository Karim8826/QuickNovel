package com.lagradost.quicknovel.util.translation.ai

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Local encrypted credentials; never written to ordinary preferences or logs. */
object AiTranslationSettings {
    private const val PREFS_NAME = "quicknovel_ai_secrets"
    private const val KEYS = "gemini_keys"
    private const val ACTIVE_KEY = "active_gemini_key"
    private const val COHERE_KEYS = "cohere_keys"
    private const val ACTIVE_COHERE_KEY = "active_cohere_key"
    private const val PROVIDER = "provider"
    const val PROVIDER_GEMINI = "gemini"
    const val PROVIDER_COHERE = "cohere"
    const val COHERE_MODEL = "north-small-translate-1.0"
    const val MAX_KEYS_PER_PROVIDER = 3

    /** Trims, removes blank entries and deduplicates without changing key case. */
    fun normalizeKeys(keys: List<String>): List<String> =
        keys.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()

    fun getProvider(context: Context): String =
        preferences(context).getString(PROVIDER, PROVIDER_GEMINI)
            ?.takeIf { it == PROVIDER_COHERE } ?: PROVIDER_GEMINI

    fun setProvider(context: Context, provider: String) {
        require(provider == PROVIDER_GEMINI || provider == PROVIDER_COHERE)
        preferences(context).edit().putString(PROVIDER, provider).apply()
    }

    fun getCohereKeys(context: Context): List<String> =
        preferences(context).getString(COHERE_KEYS, "").orEmpty()
            .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()

    fun saveCohereKeys(context: Context, keys: List<String>) {
        val cleaned = normalizeKeys(keys)
        require(cleaned.size <= MAX_KEYS_PER_PROVIDER) {
            "You can save at most $MAX_KEYS_PER_PROVIDER unique Cohere API keys."
        }
        val oldKeys = getCohereKeys(context)
        val oldIndex = getActiveProviderKeyIndex(context, PROVIDER_COHERE)
        val oldActive = oldKeys.getOrNull(oldIndex)
        val preservedIndex = oldActive?.let(cleaned::indexOf)?.takeIf { it >= 0 }
        val nextIndex = preservedIndex ?: if (cleaned.isEmpty()) 0 else oldIndex.coerceIn(0, cleaned.lastIndex)
        preferences(context).edit().putString(COHERE_KEYS, cleaned.joinToString("\n"))
            .putInt(ACTIVE_COHERE_KEY, nextIndex).apply()
    }

    fun getActiveCohereKey(context: Context): String? {
        val keys = getCohereKeys(context)
        val index = if (keys.isEmpty()) 0 else
            preferences(context).getInt(ACTIVE_COHERE_KEY, 0).coerceIn(keys.indices)
        return keys.getOrNull(index)
    }

    fun hasActiveProviderKey(context: Context): Boolean =
        if (getProvider(context) == PROVIDER_COHERE) !getActiveCohereKey(context).isNullOrBlank()
        else hasKey(context)
    /** Returns the configured credential pool for one provider. */
    fun getProviderKeys(context: Context, provider: String): List<String> =
        if (provider == PROVIDER_COHERE) getCohereKeys(context) else getKeys(context)

    fun getActiveProviderKey(context: Context, provider: String): String? =
        if (provider == PROVIDER_COHERE) getActiveCohereKey(context) else getActiveKey(context)

    fun getActiveProviderKeyIndex(context: Context, provider: String): Int {
        val prefs = preferences(context)
        val keys = getProviderKeys(context, provider)
        if (keys.isEmpty()) return 0
        val keyName = if (provider == PROVIDER_COHERE) ACTIVE_COHERE_KEY else ACTIVE_KEY
        return prefs.getInt(keyName, 0).coerceIn(keys.indices)
    }

    fun setActiveProviderKeyIndex(context: Context, provider: String, index: Int) {
        val keys = getProviderKeys(context, provider)
        if (keys.isEmpty()) return
        val keyName = if (provider == PROVIDER_COHERE) ACTIVE_COHERE_KEY else ACTIVE_KEY
        preferences(context).edit().putInt(keyName, index.coerceIn(keys.indices)).apply()
    }

    /**
     * Advances to another explicitly configured key for the same provider/model.
     * Returns null when every configured key has already been attempted.
     */
    fun nextProviderKey(context: Context, provider: String, attempted: Set<String>): String? {
        val keys = getProviderKeys(context, provider)
        if (keys.size < 2) return null
        val current = getActiveProviderKeyIndex(context, provider)
        for (offset in 1..keys.size) {
            val index = (current + offset) % keys.size
            val candidate = keys[index]
            if (candidate !in attempted) {
                setActiveProviderKeyIndex(context, provider, index)
                return candidate
            }
        }
        return null
    }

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
        val cleaned = normalizeKeys(keys)
        require(cleaned.size <= MAX_KEYS_PER_PROVIDER) {
            "You can save at most $MAX_KEYS_PER_PROVIDER unique Gemini API keys."
        }
        val oldKeys = getKeys(context)
        val oldIndex = getActiveKeyIndex(context)
        val oldActive = oldKeys.getOrNull(oldIndex)
        val preservedIndex = oldActive?.let(cleaned::indexOf)?.takeIf { it >= 0 }
        val nextIndex = preservedIndex ?: if (cleaned.isEmpty()) 0 else oldIndex.coerceIn(0, cleaned.lastIndex)
        preferences(context).edit().putString(KEYS, cleaned.joinToString("\n"))
            .putInt(ACTIVE_KEY, nextIndex).apply()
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
