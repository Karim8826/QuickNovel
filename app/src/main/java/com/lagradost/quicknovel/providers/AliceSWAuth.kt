package com.lagradost.quicknovel.providers

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * AliceSW authenticates API requests with JWT Bearer tokens stored in localStorage
 * by its website. Cookies alone do not authenticate API requests.
 */
object AliceSWAuth {
    data class Captcha(val id: String, val image: ByteArray, val sessionCookie: String?)
    data class LoginResult(val success: Boolean, val message: String)

    private const val PREFS = "alicesw_secure_auth"
    private const val ACCESS = "access_token"
    private const val REFRESH = "refresh_token"
    private const val JSON_TYPE = "application/json; charset=utf-8"
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()

    private fun prefs(context: Context) =
        EncryptedSharedPreferences.create(
            context.applicationContext,
            PREFS,
            MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

    private fun request(url: String, body: String, cookie: String? = null): okhttp3.Response {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .header("Origin", BASE_URL)
            .header("Referer", "$BASE_URL/")
            .apply { if (!cookie.isNullOrBlank()) header("Cookie", cookie) }
            .post(body.toRequestBody(JSON_TYPE.toMediaType()))
            .build()
        return client.newCall(request).execute()
    }

    suspend fun fetchCaptcha(): Captcha = withContext(Dispatchers.IO) {
        request("$BASE_URL/api/v1/auth/captcha", "{}").use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("Could not load AliceSW captcha (HTTP ${response.code}).")
            val data = JSONObject(text).optJSONObject("data")
                ?: error("AliceSW returned invalid captcha data.")
            val id = data.optString("captcha_id")
            val rawImage = data.optString("image")
            val encoded = rawImage.substringAfter("base64,", rawImage)
            val image = android.util.Base64.decode(encoded, android.util.Base64.DEFAULT)
            if (id.isBlank() || image.isEmpty()) error("AliceSW returned an empty captcha.")
            val cookie = response.headers("Set-Cookie")
                .map { it.substringBefore(';').trim() }
                .filter { it.contains('=') }
                .joinToString("; ")
                .ifBlank { null }
            Captcha(id, image, cookie)
        }
    }

    suspend fun login(
        context: Context,
        email: String,
        password: String,
        captcha: Captcha,
        answer: String
    ): LoginResult = withContext(Dispatchers.IO) {
        if (email.isBlank() || password.isBlank() || answer.isBlank()) {
            return@withContext LoginResult(false, "Enter your email, password and captcha.")
        }
        try {
            val payload = JSONObject()
                .put("email", email.trim())
                .put("password", password)
                .put("captcha_id", captcha.id)
                .put("captcha_answer", answer.trim().uppercase())
                .toString()
            request("$BASE_URL/api/v1/auth/login", payload, captcha.sessionCookie).use { response ->
                val text = response.body?.string().orEmpty()
                val json = runCatching { JSONObject(text) }.getOrNull()
                if (!response.isSuccessful) {
                    val message = json?.optString("error")?.ifBlank {
                        json.optString("message")
                    }.orEmpty()
                    return@withContext LoginResult(
                        false,
                        message.ifBlank { "AliceSW login failed (HTTP ${response.code})." }
                    )
                }
                val data = json?.optJSONObject("data")
                val tokens = data?.optJSONObject("tokens") ?: data
                val access = tokens?.optString("access_token").orEmpty()
                val refresh = tokens?.optString("refresh_token").orEmpty()
                if (access.isBlank()) {
                    return@withContext LoginResult(false, "AliceSW did not return an access token.")
                }
                val store = prefs(context)
                store.edit().putString(ACCESS, access).apply()
                if (refresh.isNotBlank()) store.edit().putString(REFRESH, refresh).apply()
                LoginResult(true, "Signed in to AliceSW.")
            }
        } catch (e: Exception) {
            LoginResult(false, e.message ?: "AliceSW login failed.")
        }
    }

    fun authorization(context: Context): String? =
        runCatching { prefs(context).getString(ACCESS, null) }.getOrNull()

    suspend fun freshAuthorization(context: Context): String? {
        val token = authorization(context)
        if (token == null) return refresh(context)
        val parts = token.split('.')
        val expiry = runCatching {
            val payload = android.util.Base64.decode(
                parts[1],
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING
            ).toString(Charsets.UTF_8)
            JSONObject(payload).optLong("exp", 0L)
        }.getOrDefault(0L)
        if (expiry > 0L && expiry * 1000L <= System.currentTimeMillis() + 30_000L) {
            return refresh(context)
        }
        return token
    }

    fun logout(context: Context) {
        runCatching { prefs(context).edit().remove(ACCESS).remove(REFRESH).apply() }
    }

    suspend fun refresh(context: Context): String? = withContext(Dispatchers.IO) {
        val store = runCatching { prefs(context) }.getOrNull() ?: return@withContext null
        val refresh = store.getString(REFRESH, null) ?: return@withContext null
        try {
            request(
                "$BASE_URL/api/v1/auth/refresh",
                JSONObject().put("refresh_token", refresh).toString()
            ).use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    if (response.code == 400 || response.code == 401 || response.code == 403) {
                        logout(context)
                    }
                    return@withContext null
                }
                val data = JSONObject(text).optJSONObject("data") ?: return@withContext null
                val tokens = data.optJSONObject("tokens") ?: data
                val access = tokens.optString("access_token")
                if (access.isBlank()) return@withContext null
                store.edit().putString(ACCESS, access).apply()
                tokens.optString("refresh_token").takeIf { it.isNotBlank() }?.let {
                    store.edit().putString(REFRESH, it).apply()
                }
                access
            }
        } catch (_: Exception) {
            null
        }
    }

    private const val BASE_URL = "https://alicesw5.homes"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
}
