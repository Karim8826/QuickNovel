package com.lagradost.quicknovel.util.translation.ai

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** Local encrypted credentials; never written to ordinary preferences or logs. */
object AiTranslationSettings {
    private const val PREFS_NAME = "quicknovel_ai_secrets"
    private val preferencesLock = Any()
    @Volatile private var cachedPreferences: SharedPreferences? = null
    private const val KEYS = "gemini_keys"
    private const val ACTIVE_KEY = "active_gemini_key"
    private const val COHERE_KEYS = "cohere_keys"
    private const val ACTIVE_COHERE_KEY = "active_cohere_key"
    private const val GROQ_KEYS = "groq_keys"
    private const val ACTIVE_GROQ_KEY = "active_groq_key"
    private const val CLOUDFLARE_KEYS = "cloudflare_keys"
    private const val ACTIVE_CLOUDFLARE_KEY = "active_cloudflare_key"
    private const val CLOUDFLARE_ACCOUNT_ID = "cloudflare_account_id"
    private const val CLOUDFLARE_ACCOUNT_IDS = "cloudflare_account_ids"
    private const val PROVIDER = "provider"
    private const val AUTO_ROTATION_PREFIX = "auto_key_rotation_"

    const val PROVIDER_GEMINI = "gemini"
    const val PROVIDER_COHERE = "cohere"
    const val PROVIDER_GROQ = "groq"
    const val PROVIDER_CLOUDFLARE = "cloudflare"

    const val COHERE_MODEL = "north-small-translate-1.0"
    const val GROQ_MODEL = "qwen/qwen3.8-27b"
    const val CLOUDFLARE_MODEL = "@cf/zai-org/glm-4.7-flash"
    const val DEFAULT_MODEL = "gemini-3.5-flash-lite"

    private val supportedProviders = setOf(
        PROVIDER_GEMINI, PROVIDER_COHERE, PROVIDER_GROQ, PROVIDER_CLOUDFLARE
    )

    fun normalizeKeys(keys: List<String>): List<String> =
        keys.asSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()

    fun getProvider(context: Context): String =
        preferences(context).getString(PROVIDER, PROVIDER_GEMINI)
            ?.takeIf { it in supportedProviders } ?: PROVIDER_GEMINI

    fun setProvider(context: Context, provider: String) {
        require(provider in supportedProviders)
        preferences(context).edit().putString(PROVIDER, provider).apply()
    }

    private fun keyNames(provider: String): Pair<String, String> = when (provider) {
        PROVIDER_COHERE -> COHERE_KEYS to ACTIVE_COHERE_KEY
        PROVIDER_GROQ -> GROQ_KEYS to ACTIVE_GROQ_KEY
        PROVIDER_CLOUDFLARE -> CLOUDFLARE_KEYS to ACTIVE_CLOUDFLARE_KEY
        else -> KEYS to ACTIVE_KEY
    }

    fun getProviderKeys(context: Context, provider: String): List<String> {
        val (keyName, _) = keyNames(provider)
        return preferences(context).getString(keyName, "").orEmpty()
            .lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
    }

    fun saveProviderKeys(context: Context, provider: String, keys: List<String>) {
        require(provider in supportedProviders)
        val cleaned = normalizeKeys(keys)
        val (keyName, activeName) = keyNames(provider)
        val prefs = preferences(context)
        val oldKeys = getProviderKeys(context, provider)
        val oldIndex = getActiveProviderKeyIndex(context, provider)
        val oldActive = oldKeys.getOrNull(oldIndex)
        if (provider == PROVIDER_CLOUDFLARE) {
            // Migrate the former global Account ID to the token it belonged to before
            // replacing the token list. If no old token exists, discard the ambiguous
            // legacy pairing rather than silently assigning it to a newly added token.
            val legacyAccountId = prefs.getString(CLOUDFLARE_ACCOUNT_ID, "").orEmpty().trim()
            if (legacyAccountId.isNotBlank()) {
                val mappings = prefs.getString(CLOUDFLARE_ACCOUNT_IDS, "").orEmpty()
                    .lineSequence().mapNotNull { line ->
                        val split = line.indexOf('=')
                        if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
                    }.toMap().toMutableMap()
                if (!oldActive.isNullOrBlank()) {
                    val fingerprint = keyFingerprint(oldActive)
                if (!mappings.containsKey(fingerprint)) mappings[fingerprint] = legacyAccountId
                }
                prefs.edit()
                    .putString(CLOUDFLARE_ACCOUNT_IDS, mappings.entries.joinToString("\n") { "${it.key}=${it.value}" })
                    .remove(CLOUDFLARE_ACCOUNT_ID)
                    .apply()
            }
        }
        val preservedIndex = oldActive?.let(cleaned::indexOf)?.takeIf { it >= 0 }
        val nextIndex = preservedIndex ?: if (cleaned.isEmpty()) 0 else oldIndex.coerceIn(0, cleaned.lastIndex)
        val retained = cleaned.map(::keyFingerprint).toSet()
        val editor = prefs.edit().putString(keyName, cleaned.joinToString("\n"))
            .putInt(activeName, nextIndex)
        // Drop status records for keys the user removed; keep state for retained keys.
        prefs.getString(statusPreferenceName(provider), "").orEmpty().lineSequence()
            .filter { it.substringBefore('=') in retained }
            .joinToString("\n").let { editor.putString(statusPreferenceName(provider), it) }
        editor.apply()
    }

    private fun statusPreferenceName(provider: String) = "key_status_$provider"
    private fun keyFingerprint(key: String): String {
        val bytes = java.security.MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }

    /** Statuses are encrypted alongside API keys; raw credentials are never used as identifiers. */
    fun getProviderKeyStatuses(context: Context, provider: String): Map<String, String> {
        val raw = preferences(context).getString(statusPreferenceName(provider), "").orEmpty()
        return raw.lineSequence().mapNotNull { line ->
            val split = line.indexOf('=')
            if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
        }.toMap()
    }

    fun getProviderKeyStatus(context: Context, provider: String, key: String): String =
        getProviderKeyStatuses(context, provider)[keyFingerprint(key)] ?: "Not checked"

    private val keyStatusLock = Any()

    fun setProviderKeyStatus(context: Context, provider: String, key: String, status: String) {
        require(provider in supportedProviders)
        require(status in setOf("Active", "Quota exhausted", "Rate limited", "Capacity unavailable", "Invalid key", "Access denied", "Not checked"))
        val keysToUpdate = if (provider == PROVIDER_CLOUDFLARE && status == "Quota exhausted") {
            val accountId = getCloudflareAccountId(context, key)
            val keys = getProviderKeys(context, provider)
            val accountIds = keys.associateWith { getCloudflareAccountId(context, it) }
            cloudflareKeysForAccount(keys, accountIds, accountId).ifEmpty { listOf(key) }
        } else listOf(key)
        synchronized(keyStatusLock) {
            val statuses = getProviderKeyStatuses(context, provider).toMutableMap()
            // Cloudflare daily quota status is account-scoped, so all tokens paired with
            // the exhausted account are updated together.
            val terminal = setOf("Quota exhausted", "Invalid key", "Access denied")
            keysToUpdate.forEach { statusKey ->
                val fingerprint = keyFingerprint(statusKey)
                val current = statuses[fingerprint]
                if (!(status == "Active" && current in terminal)) statuses[fingerprint] = status
            }
            preferences(context).edit().putString(
                statusPreferenceName(provider),
                statuses.entries.joinToString("\n") { "${it.key}=${it.value}" }
            ).apply()
        }
    }

    fun resetProviderKeyStatus(context: Context, provider: String, key: String) {
        require(provider in supportedProviders)
        val keysToReset = if (provider == PROVIDER_CLOUDFLARE) {
            val accountId = getCloudflareAccountId(context, key)
            val keys = getProviderKeys(context, provider)
            val accountIds = keys.associateWith { getCloudflareAccountId(context, it) }
            cloudflareKeysForAccount(keys, accountIds, accountId).ifEmpty { listOf(key) }
        } else listOf(key)
        synchronized(keyStatusLock) {
            val statuses = getProviderKeyStatuses(context, provider).toMutableMap()
            keysToReset.forEach { statuses.remove(keyFingerprint(it)) }
            preferences(context).edit().putString(
                statusPreferenceName(provider),
                statuses.entries.joinToString("\n") { "${it.key}=${it.value}" }
            ).apply()
        }
    }

    // Backward-compatible accessors preserve existing Gemini and Cohere credentials.
    fun getKeys(context: Context): List<String> = getProviderKeys(context, PROVIDER_GEMINI)
    fun saveKeys(context: Context, keys: List<String>) = saveProviderKeys(context, PROVIDER_GEMINI, keys)
    fun getCohereKeys(context: Context): List<String> = getProviderKeys(context, PROVIDER_COHERE)
    fun saveCohereKeys(context: Context, keys: List<String>) = saveProviderKeys(context, PROVIDER_COHERE, keys)

    /** Legacy single-account accessor retained for migration and older UI callers. */
    fun getCloudflareAccountId(context: Context): String =
        preferences(context).getString(CLOUDFLARE_ACCOUNT_ID, "").orEmpty().trim()

    /**
     * Each Cloudflare token is paired with its own account ID using a SHA-256 token
     * fingerprint as the encrypted preference key. The legacy account ID is used only
     * for the currently selected token until the user saves explicit pairs.
     */
    fun getCloudflareAccountId(context: Context, apiToken: String): String {
        val prefs = preferences(context)
        val tokenId = keyFingerprint(apiToken)
        val stored = prefs.getString(CLOUDFLARE_ACCOUNT_IDS, "").orEmpty()
        val mapped = stored.lineSequence().mapNotNull { line ->
            val split = line.indexOf('=')
            if (split <= 0) null else line.substring(0, split) to line.substring(split + 1)
        }.toMap()
        mapped[tokenId]?.let { return it }
        return if (getActiveProviderKey(context, PROVIDER_CLOUDFLARE) == apiToken) {
            getCloudflareAccountId(context)
        } else ""
    }

    fun getCloudflareAccountIds(context: Context): List<String> {
        return getProviderKeys(context, PROVIDER_CLOUDFLARE).map { token ->
            getCloudflareAccountId(context, token)
        }
    }

    internal fun cloudflareKeysForAccount(
        keys: List<String>,
        accountIdsByKey: Map<String, String>,
        accountId: String
    ): List<String> {
        if (accountId.isBlank()) return emptyList()
        return keys.filter { key ->
            accountIdsByKey[key]?.equals(accountId, ignoreCase = true) == true
        }
    }

    fun saveCloudflareAccountIds(context: Context, credentials: Map<String, String>) {
        val cleaned = credentials.mapNotNull { (token, accountId) ->
            val id = accountId.trim()
            if (token.isBlank() || id.isBlank()) null else {
                require(id.matches(Regex("[a-fA-F0-9]{32}"))) {
                    "Each Cloudflare Account ID must contain exactly 32 hexadecimal characters."
                }
                keyFingerprint(token) to id
            }
        }.toMap()
        preferences(context).edit().putString(
            CLOUDFLARE_ACCOUNT_IDS,
            cleaned.entries.joinToString("\n") { "${it.key}=${it.value}" }
        ).apply()
    }

    fun saveCloudflareAccountId(context: Context, accountId: String) {
        preferences(context).edit().putString(CLOUDFLARE_ACCOUNT_ID, accountId.trim()).apply()
        val active = getActiveProviderKey(context, PROVIDER_CLOUDFLARE)
        if (!active.isNullOrBlank() && accountId.isNotBlank()) {
            val existing = getCloudflareAccountIds(context).toMutableList()
            val keys = getProviderKeys(context, PROVIDER_CLOUDFLARE)
            val index = keys.indexOf(active)
            if (index >= 0) existing[index] = accountId.trim()
            saveCloudflareAccountIds(context, keys.zip(existing).toMap())
        }
    }

    fun getActiveProviderKeyIndex(context: Context, provider: String): Int {
        val (_, activeName) = keyNames(provider)
        val keys = getProviderKeys(context, provider)
        return if (keys.isEmpty()) 0 else preferences(context).getInt(activeName, 0).coerceIn(keys.indices)
    }

    /** Automatic same-provider key failover is opt-in and stored per model provider. */
    fun isAutomaticKeyRotationEnabled(context: Context, provider: String): Boolean {
        require(provider in supportedProviders)
        return preferences(context).getBoolean(AUTO_ROTATION_PREFIX + provider, false)
    }

    fun setAutomaticKeyRotationEnabled(context: Context, provider: String, enabled: Boolean) {
        require(provider in supportedProviders)
        preferences(context).edit().putBoolean(AUTO_ROTATION_PREFIX + provider, enabled).apply()
    }

    fun setActiveProviderKeyIndex(context: Context, provider: String, index: Int) {
        val (_, activeName) = keyNames(provider)
        val keys = getProviderKeys(context, provider)
        if (keys.isNotEmpty()) preferences(context).edit().putInt(activeName, index.coerceIn(keys.indices)).apply()
    }

    fun getActiveProviderKey(context: Context, provider: String): String? =
        getProviderKeys(context, provider).getOrNull(getActiveProviderKeyIndex(context, provider))

    fun getActiveKeyIndex(context: Context): Int = getActiveProviderKeyIndex(context, PROVIDER_GEMINI)
    fun setActiveKeyIndex(context: Context, index: Int) = setActiveProviderKeyIndex(context, PROVIDER_GEMINI, index)
    fun getActiveKey(context: Context): String? = getActiveProviderKey(context, PROVIDER_GEMINI)
    fun hasKey(context: Context): Boolean = !getActiveKey(context).isNullOrBlank()
    fun getActiveCohereKey(context: Context): String? = getActiveProviderKey(context, PROVIDER_COHERE)

    fun hasActiveProviderKey(context: Context): Boolean {
        val provider = getProvider(context)
        val activeKey = getActiveProviderKey(context, provider)
        if (activeKey.isNullOrBlank()) return false
        return provider != PROVIDER_CLOUDFLARE ||
            getCloudflareAccountId(context, activeKey).isNotBlank()
    }

    /** Advances only within the currently selected provider's own key pool. */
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

    fun getModel(context: Context): String =
        preferences(context).getString("gemini_model", DEFAULT_MODEL)?.takeIf { it.isNotBlank() } ?: DEFAULT_MODEL

    fun getModel(context: Context, provider: String): String = when (provider) {
        PROVIDER_COHERE -> COHERE_MODEL
        PROVIDER_GROQ -> GROQ_MODEL
        PROVIDER_CLOUDFLARE -> CLOUDFLARE_MODEL
        else -> getModel(context)
    }

    fun getProviderDisplayName(provider: String): String = when (provider) {
        PROVIDER_COHERE -> "Cohere"
        PROVIDER_GROQ -> "Groq"
        PROVIDER_CLOUDFLARE -> "Cloudflare Workers AI"
        else -> "Gemini"
    }

    fun getModelDisplayName(provider: String): String = when (provider) {
        PROVIDER_COHERE -> "North Small Translate"
        PROVIDER_GROQ -> "Qwen 3.8 27B"
        PROVIDER_CLOUDFLARE -> "GLM-4.7 Flash"
        else -> "Gemini 3.5 Flash-Lite"
    }

    fun setModel(context: Context, model: String) {
        preferences(context).edit().putString("gemini_model", model.trim()).apply()
    }

    private fun preferences(context: Context): SharedPreferences {
        cachedPreferences?.let { return it }
        return synchronized(preferencesLock) {
            cachedPreferences ?: EncryptedSharedPreferences.create(
                context.applicationContext,
                PREFS_NAME,
                MasterKey.Builder(context.applicationContext)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build(),
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            ).also { cachedPreferences = it }
        }
    }

    fun clear(context: Context) {
        preferences(context).edit().clear().apply()
    }
}
