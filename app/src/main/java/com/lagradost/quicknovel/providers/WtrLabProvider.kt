package com.lagradost.quicknovel.providers

import android.content.Context
import android.net.Uri
import android.util.Log
import android.util.Base64
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.JsonNode
import com.lagradost.quicknovel.ChapterData
import com.lagradost.quicknovel.ErrorLoadingException
import com.lagradost.quicknovel.HeadMainPageResponse
import com.lagradost.quicknovel.LoadResponse
import com.lagradost.quicknovel.MainAPI
import com.lagradost.quicknovel.MainActivity
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.Score
import com.lagradost.quicknovel.SearchResponse
import com.lagradost.quicknovel.UserReview
import com.lagradost.quicknovel.fixUrlNull
import com.lagradost.quicknovel.network.WebViewResolver
import com.lagradost.quicknovel.newChapterData
import com.lagradost.quicknovel.newReview
import com.lagradost.quicknovel.newSearchResponse
import com.lagradost.quicknovel.newStreamResponse
import com.lagradost.quicknovel.setStatus
import com.lagradost.quicknovel.util.AppUtils.parseJson
import com.lagradost.quicknovel.util.CommonHeaders
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import java.net.URLEncoder
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec


object WtrLabProvider : MainAPI() {
    override val mainUrl = "https://wtr-lab.com"
    override val name = "WTR-LAB"
    override val lang = "en"
    override val iconId = R.drawable.icon_wtrlab
    override val hasMainPage = true
    override val usesCloudFlareKiller = true
    override val hasReviews = true
    override val mainCategories = listOf(
        "All" to "all",
        "Ongoing" to "ongoing",
        "Completed" to "completed"
    )

    //&orderBy=
    override val orderBys = listOf(
        "Date" to "date",
        "Name" to "name",
        "View" to "view",
        "Reader" to "reader",
        "Chapter" to "chapter"
    )
    override val tags = listOf(
        "All" to "",
        "Action" to "1",
        "Adult" to "2",
        "Adventure" to "3",
        "Anime" to "4",
        "Arts" to "5",
        "Comedy" to "6",
        "Drama" to "7",
        "Eastern" to "8",
        "Ecchi" to "ecchi",
        "Fan-fiction" to "9",
        "Fantasy" to "10",
        "Game" to "11",
        "Gender-bender" to "12",
        "Harem" to "13",
        "Historical" to "14",
        "Horror" to "15",
        "Isekai" to "16",
        "Josei" to "17",
        "Lgbt" to "18",
        "Magic" to "19",
        "Magical-realism" to "20",
        "Manhua" to "21",
        "Martial-arts" to "22",
        "Mature" to "23",
        "Mecha" to "24",
        "Military" to "25",
        "Modern-life" to "26",
        "Movies" to "27",
        "Mystery" to "28",
        "Other" to "29",
        "Psychological" to "30",
        "Realistic-fiction" to "31",
        "Reincarnation" to "32",
        "Romance" to "33",
        "School-life" to "34",
        "Sci-fi" to "35",
        "Seinen" to "36",
        "Shoujo" to "37",
        "Shoujo-ai" to "38",
        "Shounen" to "39",
        "Shounen-ai" to "40",
        "Slice-of-life" to "41",
        "Smut" to "42",
        "Sports" to "43",
        "Supernatural" to "44",
        "System" to "45",
        "Tragedy" to "46",
        "Urban" to "47",
        "Urban-life" to "48",
        "Video-games" to "49",
        "War" to "50",
        "Wuxia" to "51",
        "Xianxia" to "52",
        "Xuanhuan" to "53",
        "Yaoi" to "54",
        "Yuri" to "55"
    )


    internal fun imageUrlFromElement(element: org.jsoup.nodes.Element?): String? {
        if (element == null) return null
        fun usable(value: String): String? = value.trim().takeIf {
            it.isNotBlank() && !it.startsWith("data:", ignoreCase = true) &&
                !it.contains("placeholder", ignoreCase = true)
        }
        val candidate = listOf("data-src", "data-lazy-src", "data-original", "data-image", "src")
            .firstNotNullOfOrNull { key -> usable(element.attr(key)) }
            ?: element.attr("srcset").split(',')
                .firstNotNullOfOrNull { item -> usable(item.trim().substringBefore(' ')) }
            ?: Regex("""url\(['"]?(.*?)['"]?\)""")
                .find(element.attr("style"))?.groupValues?.getOrNull(1)?.let(::usable)
        return candidate?.let { fixUrlNull(it) }
    }

    private fun imageUrlFromJson(node: JsonNode): String? {
        if (node.isObject) {
            val fields = node.fields()
            while (fields.hasNext()) {
                val field = fields.next()
                val key = field.key.lowercase()
                val value = field.value
                if ((key.contains("image") || key.contains("cover") || key.contains("poster")) &&
                    value.isTextual && value.asText().isNotBlank()
                ) {
                    return fixUrlNull(value.asText())
                }
                imageUrlFromJson(value)?.let { return it }
            }
        } else if (node.isArray) {
            node.forEach { child -> imageUrlFromJson(child)?.let { return it } }
        }
        return null
    }

    override suspend fun loadMainPage(
        page: Int,
        mainCategory: String?,
        orderBy: String?,
        tag: String?
    ): HeadMainPageResponse {
        val url =
            "$mainUrl/en/novel-list?page=$page&status=$mainCategory&orderBy=$orderBy&genre=$tag"
        val doc = app.get(url).document
        val cards = doc.select(".series-list>div").ifEmpty {
            doc.select("a[href*='/novel/']").mapNotNull { it.parent() }.distinct()
        }
        val returnValue = cards.mapNotNull { select ->
            val titleHolder = select.selectFirst("a[href*='/novel/']") ?: select.selectFirst("a")
                ?: return@mapNotNull null
            val href = titleHolder.attr("href")
            val name = titleHolder.attr("title").ifBlank {
                titleHolder.selectFirst("img")?.attr("alt").orEmpty().ifBlank { titleHolder.text().trim() }
            }
            if (name.isBlank() || href.isBlank()) return@mapNotNull null
            newSearchResponse(name, href) {
                posterUrl = imageUrlFromElement(titleHolder.selectFirst("img"))
                    ?: imageUrlFromElement(select.selectFirst("img"))
                    ?: imageUrlFromElement(titleHolder)
                    ?: imageUrlFromElement(select)
                posterHeaders = mapOf(CommonHeaders.useCloudflareKillerHeader to "false")
            }
        }
        return HeadMainPageResponse(url, returnValue)
    }

    internal fun searchPageUrl(query: String, page: Int): String {
        val encodedQuery = URLEncoder.encode(query, "UTF-8")
        return "$mainUrl/en/novel-finder?text=$encodedQuery&page=$page"
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isBlank()) return emptyList()

        // Novel Finder is server-paginated (10 cards per page). Fetch a bounded
        // number of pages while preserving the query; the old parser only read
        // page one and used the obsolete "text" parameter.
        val results = mutableListOf<SearchResponse>()
        val seenNovelIds = mutableSetOf<String>()
        for (page in 1..10) {
            val doc = app.get(searchPageUrl(normalizedQuery, page), timeout = 20).document
            val cards = doc.select("div[class*='group/card']").ifEmpty {
                doc.select(".series-list>div").ifEmpty {
                    doc.select("a[href*='/novel/']").mapNotNull { it.parent() }.distinct()
                }
            }
            var addedOnPage = 0
            cards.forEach { card ->
                val titleHolder = card.selectFirst("a[href*='/novel/']")
                    ?: card.selectFirst("a")
                    ?: return@forEach
                val href = titleHolder.attr("href")
                val name = titleHolder.attr("title").ifBlank {
                    card.selectFirst("img")?.attr("alt").orEmpty()
                        .ifBlank { titleHolder.text().trim() }
                }
                if (name.isBlank() || href.isBlank()) return@forEach

                val novelId = Regex("/novel/(\\d+)").find(href)?.groupValues?.getOrNull(1)
                    ?: href.substringBefore('?')
                if (!seenNovelIds.add(novelId)) return@forEach

                results += newSearchResponse(name, href) {
                    posterUrl = imageUrlFromElement(card.selectFirst("img"))
                        ?: imageUrlFromElement(titleHolder.selectFirst("img"))
                        ?: imageUrlFromElement(titleHolder)
                        ?: imageUrlFromElement(card)
                }
                addedOnPage++
            }
            Log.i("WtrLabProvider", "search_page page=$page cards=${cards.size} added=$addedOnPage")
            if (addedOnPage == 0) break
            if (page < 10) delay(400L)
        }
        return results
    }


    private suspend fun getChapterRange(
        url: String,
        chaptersJson: ResultJsonResponse.Root,
        start: Long,
        end: Long
    ): List<ChapterData> {
        val chapterDataUrl =
            "$mainUrl/api/chapters/${chaptersJson.props.pageProps.serie.serieData.rawId}?start=$start&end=$end"
        val chaptersDataJson =
            app.get(chapterDataUrl).text
        val chaptersData = parseJson<ResultChaptersJsonResponse.Root>(chaptersDataJson)
        return chaptersData.chapters.map { chapter ->
            newChapterData(
                "#${chapter.order} ${chapter.title}",
                "${url.trimEnd('/')}/chapter-${chapter.order}"
            ) {
                dateOfRelease = chapter.updatedAt
            }
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url).document
        val title = doc.selectFirst("h1")?.text() ?: throw ErrorLoadingException("No title")
        val jsonNode = doc.selectFirst("#__NEXT_DATA__")
        val json = jsonNode?.data() ?: throw ErrorLoadingException("no chapters")
        val chaptersJson = parseJson<ResultJsonResponse.Root>(json)

        val chapters = mutableListOf<ChapterData>()
        chapters.addAll(
            getChapterRange(
                url,
                chaptersJson,
                1,
                chaptersJson.props.pageProps.serie.serieData.rawChapterCount
            )
        )
        val id = chaptersJson.props.pageProps.serie.serieData.id.toString()
        return newStreamResponse(title, url, chapters) {
            synopsis = doc.selectFirst(".desc-wrap")?.text()
            posterUrl = imageUrlFromElement(
                doc.selectFirst(".image-wrap img, [class*=cover] img, [class*=poster] img, main img")
            ) ?: imageUrlFromJson(parseJson<JsonNode>(json).path("props").path("pageProps").path("serie").path("serie_data"))
            val details = doc.select("div.detail-buttons div")
            details.forEach { div ->
                if (div.text().contains("Views")) {
                    val text = div.ownText().split(" ")
                    this.views = text.getOrNull(2)?.trim()?.toIntOrNull()
                    setStatus(text.getOrNull(0)?.trim())
                }
            }
            val ratingElement = details.selectFirst("div.rating")
            val ratingText = ratingElement?.text()

            peopleVoted = ratingText?.let { text ->
                Regex("""\((\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
            }
            score = ratingText?.let { text ->
                Score.from5(Regex("""([\d.]+)""").find(text)?.groupValues?.get(1))
            }
            reviewData = id
            related = getRelated(url, id)
        }
    }

    suspend fun getRelated(url: String, id: String): List<SearchResponse> {
        val url = "$mainUrl/api/v2/novel/similar/$id"
        val response = app.get(url).parsedSafe<RelatedResponse>()

        return response?.data?.map { item ->
            val title = item.innerData.title
            val id = item.id
            val slug = item.slug

            val href = "$mainUrl/en/novel/$id/$slug"

            newSearchResponse(
                name = title,
                url = href
            ) {
                posterUrl = fixUrlNull(item.innerData.image)
            }
        } ?: emptyList()
    }

    override suspend fun loadReviews(url: String, page: Int, data: String?): List<UserReview> {
        val id = data ?: return emptyList()
        val realUrl =
            "$mainUrl/api/review/get?serie_id=$id&page=${page - 1}&sort=most_liked"
        val res = app.get(realUrl).parsedSafe<ReviewResponse>()
        return res?.data?.mapNotNull { item ->
            val reviewTxt = item.comment ?: return@mapNotNull null

            newReview(reviewTxt) {
                username = item.username
                date = item.createdAt
                score = Score.from5(item.rate)
            }
        } ?: emptyList()
    }

    private const val PREFS = "wtr_lab_settings"
    private const val COOKIE_PREFS = "wtr_lab_secure_cookies"
    @Volatile private var cookieJarInstalled = false

    private fun secureCookiePrefs(context: Context) =
        EncryptedSharedPreferences.create(
            context.applicationContext,
            COOKIE_PREFS,
            MasterKey.Builder(context.applicationContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )

    private fun isWtrLabHost(host: String): Boolean =
        host == "wtr-lab.com" || host.endsWith(".wtr-lab.com")

    private class WtrLabCookieJar(context: Context, private val delegate: CookieJar) : CookieJar {
        private val prefs = WtrLabProvider.secureCookiePrefs(context)
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            if (!WtrLabProvider.isWtrLabHost(url.host)) {
                delegate.saveFromResponse(url, cookies)
                return
            }
            val allowed = cookies.filter { WtrLabProvider.isWtrLabHost(it.domain) }
            val existing = readCookies().filterNot { old ->
                allowed.any { it.name == old.name && it.domain == old.domain && it.path == old.path }
            }.toMutableList()
            existing += allowed.filter { it.expiresAt > System.currentTimeMillis() }
            val array = JSONArray()
            existing.forEach { cookie ->
                array.put(JSONObject().put("name", cookie.name).put("value", cookie.value)
                    .put("domain", cookie.domain).put("path", cookie.path)
                    .put("expiresAt", cookie.expiresAt).put("secure", cookie.secure)
                    .put("httpOnly", cookie.httpOnly).put("hostOnly", cookie.hostOnly))
            }
            prefs.edit().putString("cookies", array.toString()).apply()
        }
        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            if (!WtrLabProvider.isWtrLabHost(url.host)) return delegate.loadForRequest(url)
            return readCookies().filter { it.expiresAt > System.currentTimeMillis() &&
                WtrLabProvider.isWtrLabHost(it.domain) && it.matches(url) }
        }
        fun clear() { prefs.edit().remove("cookies").apply() }
        fun replaceFromWebView(url: HttpUrl, cookies: List<Cookie>) {
            // WebView's current cookie set is authoritative for browser sign-in/sign-out.
            prefs.edit().remove("cookies").commit()
            saveFromResponse(url, cookies)
        }
        private fun readCookies(): List<Cookie> {
            val array = runCatching { JSONArray(prefs.getString("cookies", "[]")) }.getOrNull() ?: return emptyList()
            return (0 until array.length()).mapNotNull { index ->
                runCatching {
                    val item = array.getJSONObject(index)
                    val domain = item.getString("domain")
                    if (!WtrLabProvider.isWtrLabHost(domain)) return@runCatching null
                    val builder = Cookie.Builder().name(item.getString("name")).value(item.getString("value"))
                        .path(item.optString("path", "/")).expiresAt(item.optLong("expiresAt", Long.MAX_VALUE))
                    if (item.optBoolean("hostOnly", false)) builder.hostOnlyDomain(domain) else builder.domain(domain)
                    if (item.optBoolean("secure")) builder.secure()
                    if (item.optBoolean("httpOnly")) builder.httpOnly()
                    builder.build()
                }.getOrNull()
            }
        }
    }

    private fun ensureCookieJar(context: Context) {
        if (cookieJarInstalled) return
        synchronized(this) {
            if (cookieJarInstalled) return
            val requests = MainActivity.appWithInterceptor
            val existingJar = requests.baseClient.cookieJar
            requests.baseClient = requests.baseClient.newBuilder()
                .cookieJar(WtrLabCookieJar(context.applicationContext, existingJar)).build()
            cookieJarInstalled = true
        }
    }
    private const val KEY_MODE = "translation_mode"
    private const val KEY_FALLBACK = "fallback_to_web"
    private const val KEY_NOTICE = "show_translation_notice"
    private const val KEY_SIGNED_IN = "last_signed_in_label"

    internal fun bodyFrom(node: JsonNode): String {
        val bodyNode = node.path("body")
        return when {
            bodyNode.isArray -> bodyNode.map { it.asText() }.filter { it.isNotBlank() }.joinToString("\n\n")
            bodyNode.isTextual -> bodyNode.asText()
            else -> ""
        }
    }

    internal fun resolveGlossaryPlaceholders(text: String, payload: JsonNode): String {
        val terms = payload.path("glossary_data").path("terms")
        if (!terms.isArray || terms.size() == 0) return text
        val replacements = terms.mapIndexedNotNull { index, term ->
            val raw = term.get(0) ?: return@mapIndexedNotNull null
            val value = if (raw.isArray) raw.get(0) else raw
            if (value == null || !value.isTextual || value.asText().isBlank()) null
            else index to value.asText()
        }.toMap()
        return Regex("※(\\d+)[⛬〓]").replace(text) { match ->
            replacements[match.groupValues[1].toIntOrNull()] ?: match.value
        }
    }

    fun getTranslationMode(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, "ai")?.takeIf { it in setOf("ai", "webplus", "web") } ?: "ai"

    fun setTranslationMode(context: Context, mode: String) {
        require(mode in setOf("ai", "webplus", "web"))
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_MODE, mode).apply()
    }

    fun getFallbackToWeb(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_FALLBACK, true)

    fun setFallbackToWeb(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_FALLBACK, enabled).apply()
    }

    fun getShowTranslationNotice(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_NOTICE, true)

    fun setShowTranslationNotice(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_NOTICE, enabled).apply()
    }

    suspend fun redeemMagicLink(context: Context, rawLink: String): String {
        ensureCookieJar(context)
        val uri = runCatching { Uri.parse(rawLink.trim()) }.getOrNull()
            ?: throw ErrorLoadingException("Invalid sign-in link")
        if (uri.scheme != "https" || !(uri.host == "wtr-lab.com" || uri.host?.endsWith(".wtr-lab.com") == true)) {
            throw ErrorLoadingException("Only HTTPS links from wtr-lab.com are accepted")
        }
        val token = uri.getQueryParameter("token")?.takeIf { it.isNotBlank() }
            ?: throw ErrorLoadingException("The email link does not contain a sign-in token")
        val verifyUrl = "$mainUrl/api/auth/magic-link/verify?token=${java.net.URLEncoder.encode(token, "UTF-8")}&callbackURL=%2F"
        val verify = app.get(verifyUrl, headers = mapOf("Accept" to "application/json,text/html,*/*", "Referer" to mainUrl))
        if (!verify.isSuccessful) {
            throw ErrorLoadingException("WTR-LAB sign-in verification failed: HTTP ${verify.code}")
        }
        val verifyJson = runCatching { parseJson<JsonNode>(verify.text) }.getOrNull()
        if (verifyJson?.has("success") == true && !verifyJson.path("success").asBoolean()) {
            throw ErrorLoadingException(verifyJson.path("message").asText(
                verifyJson.path("error").asText("WTR-LAB rejected the one-time sign-in link")))
        }
        if (verifyJson?.hasNonNull("error") == true) {
            throw ErrorLoadingException(verifyJson.path("error").asText())
        }
        val status = refreshSessionStatus(context)
        if (!status.startsWith("Signed in")) throw ErrorLoadingException(status)
        return "WTR-LAB sign-in successful"
    }

    /**
     * Copies only WTR-LAB cookies from the embedded browser into the encrypted
     * WTR-LAB cookie jar used by the chapter HTTP client. Cookie values are
     * never logged or exposed to the UI.
     */
    fun importWebViewCookies(context: Context, cookieHeader: String?): Int {
        ensureCookieJar(context)
        val url = mainUrl.toHttpUrl()
        val jar = MainActivity.appWithInterceptor.baseClient.cookieJar as? WtrLabCookieJar
            ?: return 0
        if (cookieHeader.isNullOrBlank()) {
            jar.replaceFromWebView(url, emptyList())
            return 0
        }
        val imported = cookieHeader.split(';').mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            val name = part.substring(0, separator).trim()
            val value = part.substring(separator + 1).trim()
            if (name.isBlank() || value.isBlank()) return@mapNotNull null
            runCatching {
                Cookie.Builder()
                    .name(name)
                    .value(value)
                    .hostOnlyDomain(url.host)
                    .path("/")
                    .secure()
                    .httpOnly()
                    .expiresAt(253402300799999L)
                    .build()
            }.getOrNull()
        }
        jar.replaceFromWebView(url, imported)
        return imported.size
    }

    suspend fun refreshSessionStatus(context: Context): String {
        ensureCookieJar(context)
        val session = app.get("$mainUrl/api/auth/get-session", headers = mapOf("Accept" to "application/json"))
        if (!session.isSuccessful) {
            throw ErrorLoadingException("WTR-LAB session check failed: HTTP ${session.code}")
        }
        val sessionText = session.text
        val json = runCatching { parseJson<JsonNode>(sessionText) }.getOrNull()
            ?: throw ErrorLoadingException("WTR-LAB returned an invalid session response")
        val user = json?.get("user")?.takeUnless { it.isNull }
            ?: json?.get("session")?.get("user")?.takeUnless { it.isNull }
            ?: json?.get("data")?.get("user")?.takeUnless { it.isNull }
            ?: json?.get("session")?.get("session")?.get("user")?.takeUnless { it.isNull }
        val identity = if (user == null || user.isNull) null else
            listOf("name", "username", "email", "id").firstNotNullOfOrNull { key ->
                user.get(key)?.takeIf { it.isValueNode && it.asText().isNotBlank() }?.asText()
            }
        val label = if (user == null || user.isNull) "Not signed in" else
            if (identity.isNullOrBlank()) "Signed in — session verified" else "Signed in as $identity"
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SIGNED_IN, label).apply()
        return label
    }

    fun getSavedSignInLabel(context: Context): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_SIGNED_IN, "Not signed in") ?: "Not signed in"

    fun signOut(context: Context) {
        val requests = MainActivity.appWithInterceptor
        WtrLabCookieJar(context, requests.baseClient.cookieJar).clear()
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_SIGNED_IN).apply()
    }

    override suspend fun loadHtml(url: String): String? {
        val lastError = try {
            return withTimeout(45_000L) { getChapterText(url) }
        } catch (timeout: TimeoutCancellationException) {
            Log.w("WtrLabProvider", "chapter_api_path_timed_out; attempting website fallback", timeout)
            timeout
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            e
        }
        // Do not repeat the same AI request: after API mode fallback fails, use the website reader once.
        Log.i("WtrLabProvider", "chapter_website_fallback_start")
        val webHtml = withTimeout(40_000L) { WebViewResolver(scriptToFinish = """
            (function() {
                var checkInterval = setInterval(function() {
                    var element = document.querySelector(".chapter-body, [data-chapter-id]");
                    var firstLine = element ? element.querySelector(".wtr-line, [data-line], p") : null;
                    if (firstLine && (firstLine.innerText || firstLine.textContent || "").trim().length > 0) {
                        clearInterval(checkInterval);
                        clearTimeout(failureTimeout);
                        NativeAndroid.onElementFound(element.innerHTML);
                    }
                }, 500);
                var failureTimeout = setTimeout(function() {
                    clearInterval(checkInterval);
                    NativeAndroid.onElementError("WTR-LAB chapter body was not found after 30 seconds. The page may require verification or the reader layout may have changed.");
                }, 30000);
            })();
        """.trimIndent()).getHtml(url = url) } ?: throw (lastError ?: ErrorLoadingException("Could not load WTR-LAB chapter"))
        Log.i("WtrLabProvider", "chapter_website_fallback_success chars=${webHtml.length}")
        // Match LNReader's per-chapter status placement without guessing the website fallback mode.
        return formatWebsiteFallbackHtml(
            webHtml,
            getShowTranslationNotice(appContextForSettings())
        )
    }

    internal fun formatChapterHtml(
        paragraphs: List<String>,
        usedMode: String?,
        preferredMode: String?,
        showNotice: Boolean
    ): String {
        fun displayMode(mode: String?): String = when (mode) {
            "ai" -> "AI"
            "webplus" -> "Web+"
            "web" -> "Web"
            else -> "Unknown"
        }

        val actualLabel = displayMode(usedMode)
        val preferredLabel = displayMode(preferredMode)
        val label = if (usedMode != null && preferredMode != null && usedMode != preferredMode) {
            "$actualLabel (fallback from $preferredLabel)"
        } else {
            actualLabel
        }
        val chapterHtml = paragraphs.joinToString(separator = "") { "<p>$it</p>" }
        val notice = if (showNotice) {
            "<p><small>Translation: $label · WTR-LAB</small></p>"
        } else ""
        return notice + chapterHtml
    }

    internal fun formatWebsiteFallbackHtml(chapterHtml: String, showNotice: Boolean): String {
        val notice = if (showNotice) {
            "<p><small>WTR-LAB · Website fallback (translation mode not verified)</small></p>"
        } else ""
        return notice + chapterHtml
    }

    private suspend fun getChapterText(url: String): String {
        ensureCookieJar(appContextForSettings())
        Log.i("WtrLabProvider", "chapter_page_request")
        val pageResponse = app.get(url, timeout = 30)
        Log.i("WtrLabProvider", "chapter_page_response http=${pageResponse.code} chars=${pageResponse.text.length}")
        if (!pageResponse.isSuccessful) {
            throw ErrorLoadingException("WTR-LAB chapter page: HTTP ${pageResponse.code}")
        }
        val doc = pageResponse.document
        val jsonNode = doc.selectFirst("#__NEXT_DATA__")
        val json = jsonNode?.data() ?: throw ErrorLoadingException("No chapter metadata")
        Log.i("WtrLabProvider", "chapter_metadata_parsed")
        val chaptersJson = parseJson<LoadJsonResponse.Root>(json)
        val chapter = chaptersJson.props.pageProps.serie
        val context = appContextForSettings()
        val preferred = getTranslationMode(context)
        val modes = if (getFallbackToWeb(context) && preferred != "web") listOf(preferred, "web") else listOf(preferred)
        val errors = mutableListOf<String>()
        var paragraphs: List<String>? = null
        var usedMode: String? = null
        for (mode in modes) {
            try {
                Log.i("WtrLabProvider", "chapter_request mode=$mode rawId=${chapter.chapter.rawId} chapterOrder=${chapter.chapter.order}")
                val apiResponse = app.post(
                    url = "$mainUrl/api/reader/get",
                    headers = mapOf("Accept" to "application/json"),
                    referer = url,
                    timeout = 30,
                    json = WtrLabReaderRequest.create(
                        rawId = chapter.chapter.rawId,
                        chapterNo = chapter.chapter.order,
                        mode = mode
                    )
                )
                val rawResponse = apiResponse.text
                Log.i("WtrLabProvider", "chapter_response mode=$mode http=${apiResponse.code} chars=${rawResponse.length}")
                if (!apiResponse.isSuccessful) {
                    throw ErrorLoadingException("$mode: HTTP ${apiResponse.code} — ${rawResponse.take(160).replace(Regex("<[^>]*>"), " ").trim()}")
                }
                val responseJson = runCatching { parseJson<JsonNode>(rawResponse) }.getOrNull()
                    ?: throw ErrorLoadingException("$mode returned non-JSON content")
                if (responseJson.hasNonNull("error")) throw ErrorLoadingException(responseJson.path("error").asText())
                if (responseJson.has("success") && !responseJson.path("success").asBoolean()) {
                    throw ErrorLoadingException(responseJson.path("message").asText("$mode request was not successful"))
                }
                val inlineCandidates = listOf(
                    responseJson.path("data").path("data"),
                    responseJson.path("data"),
                    responseJson
                )
                val inlinePayload = inlineCandidates.firstOrNull { !it.isMissingNode && !it.isNull && bodyFrom(it).isNotBlank() }
                    ?: responseJson.path("data").path("data")
                var bodyPayload = inlinePayload
                var body = bodyFrom(bodyPayload)
                if (body.isBlank()) {
                    val contentUrl = responseJson.path("content_url").takeIf { it.isTextual }?.asText()?.takeIf { it.isNotBlank() }
                        ?: responseJson.path("data").path("content_url").takeIf { it.isTextual }?.asText()?.takeIf { it.isNotBlank() }
                        ?: throw ErrorLoadingException("$mode returned no chapter body or content URL")
                    val resolvedUrl = mainUrl.toHttpUrl().resolve(contentUrl)?.toString()
                        ?: throw ErrorLoadingException("$mode returned an invalid content URL")
                    val target = resolvedUrl.toHttpUrl()
                    if (target.scheme != "https" || !isWtrLabHost(target.host)) {
                        throw ErrorLoadingException("$mode content URL points outside WTR-LAB")
                    }
                    Log.i("WtrLabProvider", "chapter_content_url_request mode=$mode host=${target.host}")
                    val contentResponse = app.get(resolvedUrl, headers = mapOf("Accept" to "application/json"), referer = url, timeout = 30)
                    Log.i("WtrLabProvider", "chapter_content_url_response mode=$mode http=${contentResponse.code} chars=${contentResponse.text.length}")
                    if (!contentResponse.isSuccessful) {
                        throw ErrorLoadingException("$mode content URL: HTTP ${contentResponse.code}")
                    }
                    val contentJson = runCatching { parseJson<JsonNode>(contentResponse.text) }.getOrNull()
                        ?: throw ErrorLoadingException("$mode content URL returned non-JSON content")
                    if (contentJson.hasNonNull("error") || (contentJson.has("success") && !contentJson.path("success").asBoolean())) {
                        throw ErrorLoadingException(contentJson.path("message").asText(contentJson.path("error").asText("content request failed")))
                    }
                    val contentCandidates = listOf(
                        contentJson.path("data").path("data"),
                        contentJson.path("data"),
                        contentJson
                    )
                    val contentPayload = contentCandidates.firstOrNull { !it.isMissingNode && !it.isNull && bodyFrom(it).isNotBlank() }
                        ?: throw ErrorLoadingException("$mode content URL returned no body in the root or nested response")
                    bodyPayload = contentPayload
                    body = bodyFrom(bodyPayload)
                }
                // Current WTR-LAB API returns plain text paragraphs; older encrypted payloads remain supported.
                val decoded = if (body.startsWith("arr:") || body.startsWith("str:")) {
                    // Most current chapters use the stable site key. Avoid fetching
                    // every Next.js bundle (which can trigger Cloudflare WebView
                    // resolution and leave Stream Read apparently stuck). If WTR-LAB
                    // rotates the key, retain a short, bounded dynamic extraction fallback.
                    runCatching { decryptContent(body, WtrLabEncryptionKey.DEFAULT_KEY) }
                        .recoverCatching {
                            Log.w("WtrLabProvider", "default_chapter_key_rejected; trying current website bundle")
                            decryptContent(body, withTimeout(12_000L) { getEncryptionKey(doc) })
                        }.getOrThrow()
                } else {
                    body.split(Regex("\\r?\\n\\s*\\r?\\n")).map { it.trim() }.filter { it.isNotBlank() }
                }.map { resolveGlossaryPlaceholders(it, bodyPayload) }
                if (decoded.isEmpty()) throw ErrorLoadingException("$mode returned no readable chapter text")
                paragraphs = decoded
                usedMode = mode
                Log.i("WtrLabProvider", "chapter_success mode=$mode paragraphs=${decoded.size} chars=${body.length}")
                break
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Log.e("WtrLabProvider", "chapter_mode_failed mode=$mode type=${e::class.java.simpleName} message=${e.message}", e)
                errors += "$mode: ${e.message ?: "request failed"}"
            }
        }
        val chapterParagraphs = paragraphs ?: throw ErrorLoadingException(
            "WTR-LAB could not load this chapter: ${errors.joinToString("; ")}"
        )
        // Show the actual mode that succeeded, not just the user's preferred mode.
        return formatChapterHtml(
            chapterParagraphs,
            usedMode,
            preferred,
            getShowTranslationNotice(context)
        )
    }

    private suspend fun getEncryptionKey(doc: org.jsoup.nodes.Document): String {
        val scriptSources = doc.select("head script[src]").map { it.attr("src") }.distinct()
        for (source in scriptSources) {
            val scriptUrl = mainUrl.toHttpUrl().resolve(source) ?: continue
            if (scriptUrl.scheme != "https" || !isWtrLabHost(scriptUrl.host)) continue
            try {
                val response = app.get(scriptUrl.toString(), timeout = 30)
                if (!response.isSuccessful) continue
                WtrLabEncryptionKey.extract(response.text)?.let { return it }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed bundle request should not prevent checking the remaining page scripts.
            }
        }
        throw ErrorLoadingException("Could not find WTR-LAB's current chapter encryption key in its page scripts")
    }

    private fun appContextForSettings(): Context =
        MainActivity.appContext() ?: throw ErrorLoadingException("App context is unavailable")

    fun decryptContent(encryptedText: String, encryptionKey: String): List<String> {
        if (encryptedText.isEmpty()) return emptyList()

        var isArray = false
        var rawText = encryptedText

        if (encryptedText.startsWith("arr:")) {
            isArray = true
            rawText = encryptedText.removePrefix("arr:")
        } else if (encryptedText.startsWith("str:")) {
            rawText = encryptedText.removePrefix("str:")
        }

        val parts = rawText.split(":")
        if (parts.size != 3) throw IllegalArgumentException("Invalid format")

        val ivBytes = Base64.decode(parts[0], Base64.DEFAULT)
        val shortCipher = Base64.decode(parts[1], Base64.DEFAULT)
        val longCipher = Base64.decode(parts[2], Base64.DEFAULT)

        val cipherBytes = ByteArray(longCipher.size + shortCipher.size)
        System.arraycopy(longCipher, 0, cipherBytes, 0, longCipher.size)
        System.arraycopy(shortCipher, 0, cipherBytes, longCipher.size, shortCipher.size)

        require(encryptionKey.length == 32) { "Invalid WTR-LAB encryption key" }
        val keyBytes = encryptionKey.toByteArray(Charsets.UTF_8)
        val secretKey = SecretKeySpec(keyBytes, "AES")

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val gcmSpec = GCMParameterSpec(128, ivBytes)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, gcmSpec)

        val decryptedBytes = cipher.doFinal(cipherBytes)
        val decryptedText = decryptedBytes.toString(Charsets.UTF_8)

        return if (isArray) {
            parseJson<List<String>>(decryptedText)
        } else {
            listOf(decryptedText)
        }
    }

    data class RelatedResponse(
        @JsonProperty("success") val success: Boolean,
        @JsonProperty("data") val data: List<RelatedItem>? = null
    )

    data class RelatedItem(
        @JsonProperty("raw_id") val id: Long,
        @JsonProperty("slug") val slug: String,
        @JsonProperty("data") val innerData: RelatedInnerData,
    )

    data class RelatedInnerData(
        @JsonProperty("title") val title: String,
        @JsonProperty("image") val image: String? = null,
    )

    data class ReviewResponse(
        @JsonProperty("success") val success: Boolean? = null,
        @JsonProperty("data") val data: List<ReviewItem>? = null
    )

    data class ReviewItem(
        @JsonProperty("comment") val comment: String? = null,
        @JsonProperty("rate") val rate: Int? = null,
        @JsonProperty("username") val username: String? = null,
        @JsonProperty("created_at") val createdAt: String? = null,
        @JsonProperty("user_id") val userId: String? = null
    )

    object ResultChaptersJsonResponse {
        data class Root(
            val chapters: List<Chapter>,
        )

        data class Chapter(
            @JsonProperty("serie_id")
            val serieId: Long,
            val id: Long,
            val order: Long,
            val title: String,
            val name: String,
            @JsonProperty("updated_at")
            val updatedAt: String,
        )
    }

    object ResultJsonResponse {
        data class Root(
            val props: Props,
            /*val page: String,
            val query: Query,
            val buildId: String,
            val isFallback: Boolean,
            val isExperimentalCompile: Boolean,
            val gssp: Boolean,
            val locale: String,
            val locales: List<String>,
            val defaultLocale: String,
            val scriptLoader: List<Any?>,*/
        )

        data class Props(
            val pageProps: PageProps,
            // @JsonProperty("__N_SSP")
            /// val nSsp: Boolean,
        )

        data class PageProps(
            val serie: Serie,
            /*val tags: List<Tag>,
            @JsonProperty("server_time")
            val serverTime: String,
            @JsonProperty("disabe_ads")
            val disabeAds: Boolean,
            @JsonProperty("_sentryTraceData")
            val sentryTraceData: String,
            @JsonProperty("_sentryBaggage")
            val sentryBaggage: String,*/
        )

        data class Serie(
            @JsonProperty("serie_data")
            val serieData: SerieData,
            /*val ranks: Ranks,
            val recommendation: List<Recommendation>,
            val raws: List<Raw3>,
            val names: List<Name>,
            @JsonProperty("other_series")
            val otherSeries: List<Series>,
            @JsonProperty("last_chapters")
            val lastChapters: List<LastChapter>,*/
            /*@JsonProperty("raw_rank")
            val rawRank: Any?,
            @JsonProperty("released_user")
            val releasedUser: Any?,*/
        )

        data class SerieData(
            @JsonProperty("raw_id")
            val rawId: Long,
            @JsonProperty("id")
            val id: Long,
            /*
            @JsonProperty("search_text")
            val searchText: String,
            val status: Long,
            val data: Data,
            @JsonProperty("created_at")
            val createdAt: String,
            @JsonProperty("updated_at")
            val updatedAt: String,
            val view: Long,
            @JsonProperty("in_library")
            val inLibrary: Long,
            val rating: Any?,
            @JsonProperty("chapter_count")
            val chapterCount: Long,
            val power: Long,
            @JsonProperty("total_rate")
            val totalRate: Long,
            @JsonProperty("user_status")
            val userStatus: Long,
            val verified: Boolean,
            val from: String,
            val author: String,
            @JsonProperty("ai_enabled")
            val aiEnabled: Boolean,
            @JsonProperty("released_by")
            val releasedBy: Any?,
            @JsonProperty("raw_status")
            val rawStatus: Long,*/
            @JsonProperty("raw_chapter_count")
            val rawChapterCount: Long,
            /*
            val genres: List<Long>,
            @JsonProperty("raw_verified")
            val rawVerified: Boolean,
            @JsonProperty("requested_by")
            val requestedBy: String,
            @JsonProperty("requested_by_name")
            val requestedByName: String,
            @JsonProperty("requested_member")
            val requestedMember: String,
            @JsonProperty("requested_role")
            val requestedRole: Long,*/
        )

        /*data class Ranks(
            val week: Any?,
            val month: Any?,
            val all: String,
        )

        data class Recommendation(
            @JsonProperty("serie_id")
            val serieId: Long,
            @JsonProperty("recommendation_id")
            val recommendationId: Long,
            val score: Long,
            val id: Long,
            val slug: String,
            @JsonProperty("search_text")
            val searchText: String,
            val status: Long,
            val data: Data2,
            @JsonProperty("created_at")
            val createdAt: String,
            @JsonProperty("updated_at")
            val updatedAt: String,
            val view: Long,
            @JsonProperty("in_library")
            val inLibrary: Long,
            val rating: Double?,
            @JsonProperty("chapter_count")
            val chapterCount: Long,
            val power: Long,
            @JsonProperty("total_rate")
            val totalRate: Long,
            @JsonProperty("user_status")
            val userStatus: Long,
            val verified: Boolean,
            val from: String?,
            val author: String,
            @JsonProperty("raw_id")
            val rawId: Long,
            @JsonProperty("ai_enabled")
            val aiEnabled: Boolean,
        )

        data class Data2(
            val title: String,
            val author: String,
            val description: String,
            @JsonProperty("from_user")
            val fromUser: String?,
            val raw: Raw2,
            val image: String,
        )

        data class Raw2(
            val title: String,
            val author: String,
            val description: String,
        )

        data class Raw3(
            val id: Long,
            @JsonProperty("chapter_count")
            val chapterCount: Long,
            val view: Long,
            val slug: String,
            @JsonProperty("created_at")
            val createdAt: String,
            val default: Boolean,
            val verified: Boolean,
        )

        data class Name(
            val title: String,
            @JsonProperty("raw_title")
            val rawTitle: String,
        )

        data class Series(
            val id: Long,
            val slug: String,
            @JsonProperty("search_text")
            val searchText: String,
            val status: Long,
            val data: Data3,
            @JsonProperty("created_at")
            val createdAt: String,
            @JsonProperty("updated_at")
            val updatedAt: String,
            val view: Long,
            @JsonProperty("in_library")
            val inLibrary: Long,
            val rating: Double,
            @JsonProperty("chapter_count")
            val chapterCount: Long,
            val power: Long,
            @JsonProperty("total_rate")
            val totalRate: Long,
            @JsonProperty("user_status")
            val userStatus: Long,
            val verified: Boolean,
            val from: String,
            val author: String,
            @JsonProperty("raw_id")
            val rawId: Long,
        )

        data class Data3(
            val title: String,
            val author: String,
            val description: String,
            @JsonProperty("from_user")
            val fromUser: String,
            val raw: Raw4,
            val image: String,
        )

        data class Raw4(
            val title: String,
            val author: String,
            val description: String,
        )

        data class LastChapter(
            //@JsonProperty("serie_id")
            //val serieId: Long,
            //val id: Long,
            val order: Long,
            val title: String,
            //val name: String,
            @JsonProperty("updated_at")
            val updatedAt: String?,
        )

        data class Tag(
            val id: Long,
            val title: String,
            val slug: String,
        )

        data class Query(
            val sid: String,
            @JsonProperty("serie_slug")
            val serieSlug: String,
        )*/
    }

    object LoadJsonResponse2 {

        data class Root(
            val data: Data? = null,
            @JsonProperty("content_url")
            val contentUrl: String? = null,
            @JsonProperty("success") val success: Boolean? = null,
            @JsonProperty("error") val error: String? = null,
            @JsonProperty("message") val message: String? = null,
        )

        data class Chapter(
            val id: Long,
            @JsonProperty("raw_id")
            val rawId: Long,
            val order: Long,
            val title: String,
        )

        data class Data(
            /*@JsonProperty("raw_id")
            val rawId: Long,
            @JsonProperty("chapter_id")
            val chapterId: Long,
            val status: Long,
            */
            val data: Data2? = null,
            /*@JsonProperty("created_at")
            val createdAt: String,
            val language: String,*/
        )

        data class Data2(
            val body: String = "",
            /*val hans: String,
            val hash: String,
            val model: String,
            val patch: Any?,
            val title: String,
            val prompt: String,
            @JsonProperty("glossory_hash")
            val glossoryHash: String,
            @JsonProperty("glossary_build")
            val glossaryBuild: Long,*/
        )
    }

    object LoadJsonResponse {
        data class Root(
            val props: Props,
            val page: String,
            val query: Query,
            val buildId: String,
            val isFallback: Boolean,
            val isExperimentalCompile: Boolean,
            val gssp: Boolean,
            /*
                    val locale: String,
                    val locales: List<String>,
                    val defaultLocale: String,
                    val scriptLoader: List<Any?>,*/
        )

        data class Props(
            val pageProps: PageProps,
            /*@JsonProperty("__N_SSP")
            val nSsp: Boolean,
            */
        )

        data class PageProps(
            val serie: Serie,
            /*@JsonProperty("disabe_ads")
            val disabeAds: Boolean,
            @JsonProperty("server_time")
            val serverTime: String,
            @JsonProperty("active_service")
            val activeService: ActiveService,
            @JsonProperty("_sentryTraceData")
            val sentryTraceData: String,
            @JsonProperty("_sentryBaggage")
            val sentryBaggage: String,*/
        )

        data class Chapter(
            val id: Long,
            val slug: String?,
            @JsonProperty("raw_id")
            val rawId: Long,
            val order: Long,
            /*@JsonProperty("serie_id")
            val serieId: Long,
            val status: Long,
            val slug: String,
            val name: String,
            val order: Long,
            @JsonProperty("is_update")
            val isUpdate: Boolean,
            @JsonProperty("created_at")
            val createdAt: String,
            @JsonProperty("updated_at")
            val updatedAt: String,
            val title: String,
            val code: String,*/
        )

        data class Serie(
            @JsonProperty("serie_data")
            val serieData: SerieData,
            /*
            @JsonProperty("default_service")
            val defaultService: String,*/
            val chapter: Chapter,
        )

        data class SerieData(
            val id: Long,
            val slug: String,
            val data: Data,
            @JsonProperty("raw_id")
            val rawId: Long,
            @JsonProperty("user_status")
            val userStatus: Long,
            @JsonProperty("is_default")
            val isDefault: Boolean,
            @JsonProperty("chapter_count")
            val chapterCount: Long,
            @JsonProperty("ai_enabled")
            val aiEnabled: Boolean,
            @JsonProperty("raw_status")
            val rawStatus: Long,
        )

        data class Data(
            val title: String? = null,
            val author: String? = null,
            val description: String? = null,
            @JsonProperty("from_user")
            val fromUser: String? = null,
            val raw: Raw? = null,
            val image: String? = null,
        )

        data class Raw(
            val title: String? = null,
            val author: String? = null,
            val description: String? = null,
        )

        data class Query(
            val locale: String,
            @JsonProperty("serie_slug")
            val serieSlug: String,
            @JsonProperty("chapter_no")
            val chapterNo: String,
        )
    }
}
