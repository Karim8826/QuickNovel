package com.lagradost.quicknovel.providers

import android.util.Log
import org.json.JSONObject
import com.fasterxml.jackson.databind.JsonNode
import com.lagradost.quicknovel.ErrorLoadingException
import com.lagradost.quicknovel.BaseApplication
import com.lagradost.quicknovel.MainActivity
import com.lagradost.quicknovel.fixUrl
import com.lagradost.quicknovel.HeadMainPageResponse
import com.lagradost.quicknovel.LoadResponse
import com.lagradost.quicknovel.MainAPI
import com.lagradost.quicknovel.SearchResponse
import com.lagradost.quicknovel.newChapterData
import com.lagradost.quicknovel.newSearchResponse
import com.lagradost.quicknovel.newStreamResponse
import com.lagradost.quicknovel.setStatus
import com.lagradost.quicknovel.util.AppUtils.parseJson
import com.lagradost.quicknovel.util.translation.GoogleTranslateOnline
import com.lagradost.quicknovel.util.translation.TranslationManager
import com.lagradost.quicknovel.util.translation.models.TranslatorAgents
import com.lagradost.quicknovel.network.WebViewResolver
import org.jsoup.Jsoup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder


data class AliceSWExportChapter(val title: String, val url: String)
data class AliceSWExportBook(
    val title: String,
    val author: String?,
    val description: String?,
    val chapters: List<AliceSWExportChapter>,
    val language: String = "zh",
    val posterUrl: String? = null
)

/**
 * AliceSW's current Next.js API provider.
 *
 * AliceSW's catalogue is Chinese. All user-facing catalogue metadata is translated
 * to English before it is handed to QuickNovel. Chapter body text is intentionally
 * left untouched so QuickNovel's existing reader translation controls remain usable.
 */
object AliceSWProvider : MainAPI() {
    override val name = "AliceSW"
    override val mainUrl = "https://alicesw5.homes"
    override val lang = "en"
    override val hasMainPage = true
    override val rateLimitTime = 350L

    private val requestHeaders = mapOf(
        "User-Agent" to "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
        "Accept" to "application/json, text/plain, */*",
        "Accept-Language" to "zh-CN,zh;q=0.9"
    )

    private val translationMutex = Mutex()
    private val metadataOfflineTranslator = TranslationManager()
    private val translationCache = LinkedHashMap<String, String>(512, 0.75f, true)
    private val searchTranslationMutex = Mutex()
    private val searchTranslationCache = LinkedHashMap<String, String>(64, 0.75f, true)
    private val catalogueCache = LinkedHashMap<String, Pair<Long, List<SearchResponse>>>(16, 0.75f, true)
    private val catalogueCacheTtlMs = 3 * 60 * 1000L

    private suspend fun authHeaders(): Map<String, String> {
        val headers = requestHeaders.toMutableMap()
        val context = MainActivity.appContext() ?: BaseApplication.context
        val token = context?.let { AliceSWAuth.freshAuthorization(it) }
        if (!token.isNullOrBlank()) headers["Authorization"] = "Bearer $token"
        return headers
    }

    override val orderBys = listOf(
        "Recently updated" to "last_chapter_at",
        "Most popular" to "hot",
        "Most viewed" to "view_count",
        "Most favorited" to "favorite_count",
        "Most words" to "word_count",
        "Newest" to "created_at"
    )

    private fun JsonNode.field(vararg names: String): JsonNode? {
        for (name in names) {
            val node = get(name)
            if (node != null && !node.isNull) return node
        }
        return null
    }

    private fun JsonNode.string(vararg names: String): String? =
        field(*names)?.asText()?.takeIf { it.isNotBlank() && it != "null" }

    internal fun JsonNode.listFromResponse(): List<JsonNode> {
        val root = field("data", "result") ?: this
        if (root.isArray) return root.toList()
        val list = root.field("items", "books", "results", "records", "list")
        return list?.takeIf { it.isArray }?.toList().orEmpty()
    }

    private fun JsonNode.bookRecord(): JsonNode = field("book") ?: this

    internal fun bookId(item: JsonNode): String? =
        item.string("book_id") ?: item.bookRecord().string("id", "book_id", "book_no", "no")

    internal fun bookNumber(item: JsonNode): String? =
        item.string("book_no", "book_number", "no")
            ?: item.bookRecord().string("book_no", "book_number", "no")

    internal fun catalogueTitle(item: JsonNode, translations: Map<String, String>): String? {
        val sourceTitle = item.string("book_title") ?: item.bookRecord().string("title", "name")
        return sourceTitle?.let { translated(it, translations) ?: it }
    }

    /** AliceSW's current public route is /books/{book_no}; the API still uses its internal id. */
    fun publicBookUrl(apiOrBookUrl: String): String? {
        val bookNo = Regex("[?&]website_book_no=(\\d+)").find(apiOrBookUrl)?.groupValues?.get(1)
            ?: Regex("/books/(?:id/)?(\\d+)").find(apiOrBookUrl)?.groupValues?.get(1)
            ?: return null
        return "$mainUrl/books/$bookNo"
    }

    private suspend fun resolveBookApiId(url: String, headers: Map<String, String>): Pair<String, String?> {
        val apiId = Regex("/api/v1/books/(\\d+)").find(url)?.groupValues?.get(1)
        val explicitBookNo = Regex("[?&]website_book_no=(\\d+)").find(url)?.groupValues?.get(1)
        if (apiId != null) return apiId to explicitBookNo

        val bookNo = Regex("/books/(?:id/)?(\\d+)").find(url)?.groupValues?.get(1)
            ?: throw ErrorLoadingException("Invalid AliceSW book URL")
        val lookupRoot = parseJson<JsonNode>(
            app.get("$mainUrl/api/v1/books/by-no/$bookNo", headers = headers, timeout = 25).text
        )
        val lookup = lookupRoot.field("data") ?: lookupRoot
        val id = lookup.string("id", "book_id")
            ?: lookup.field("book")?.string("id", "book_id")
            ?: throw ErrorLoadingException("AliceSW book-number lookup did not return an internal book ID")
        return id to bookNo
    }

    private fun tagStrings(item: JsonNode): List<String> =
        item.field("tags")?.takeIf { it.isArray }?.mapNotNull { tag ->
            if (tag.isTextual) tag.asText() else tag.string("name", "title", "label")
        }.orEmpty()

    private fun metadataStrings(item: JsonNode): List<String> = listOfNotNull(
        item.string("title", "name"),
        item.string("synopsis", "description", "intro"),
        item.string("last_chapter_title", "last_chapter")
    ) + tagStrings(item)

    /** Translate only Chinese strings; preserve English names and numeric metadata. */
    private suspend fun translateMetadata(values: List<String>): Map<String, String> {
        val chinese = values.distinct().filter { value ->
            value.any { it in '\u4E00'..'\u9FFF' }
        }
        if (chinese.isEmpty()) return emptyMap()

        return translationMutex.withLock {
            val missing = chinese.filterNot { translationCache.containsKey(it) }
            if (missing.isNotEmpty()) {
                // Keep translation requests small; very large chapter lists can exceed
                // translation-service URL/body limits when sent as one batch.
                missing.chunked(30).forEach { batch ->
                    val translated = try {
                        withTimeoutOrNull(25_000L) {
                            GoogleTranslateOnline.onlineTranslate(batch, "zh", "en") { _, _ -> }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }

                    val results = MutableList(batch.size) { index ->
                        translated?.getOrNull(index).orEmpty()
                    }
                    val unresolved = batch.indices.filter { index ->
                        results[index].isBlank() ||
                            results[index].any { it in '\u4E00'..'\u9FFF' }
                    }

                    // If Google blocks this network, use ML Kit's on-device Chinese
                    // to English model. Its first use may download the language pack.
                    if (unresolved.isNotEmpty()) {
                        val offline = try {
                            withTimeoutOrNull(90_000L) {
                                metadataOfflineTranslator.translate(
                                    unresolved.map { batch[it] },
                                    "zh",
                                    "en",
                                    TranslatorAgents.OFFLINE
                                )
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            null
                        }
                        unresolved.forEachIndexed { index, batchIndex ->
                            results[batchIndex] = offline?.getOrNull(index).orEmpty()
                        }
                    }

                    batch.forEachIndexed { index, original ->
                        val result = results[index].takeIf { translated ->
                            translated.isNotBlank() &&
                                translated.none { it in '\u4E00'..'\u9FFF' }
                        }
                        if (result != null) {
                            translationCache[original] = result
                            while (translationCache.size > 4096) {
                                translationCache.remove(translationCache.entries.iterator().next().key)
                            }
                        }
                    }
                }
            }
            chinese.mapNotNull { original ->
                translationCache[original]?.let { original to it }
            }.toMap()
        }
    }

    /** Translate metadata quickly without the slow offline-model fallback. */
    private suspend fun translateMetadataFast(values: List<String>): Map<String, String> {
        val chinese = values.distinct().filter { value -> value.any { it in '\u4E00'..'\u9FFF' } }
        if (chinese.isEmpty()) return emptyMap()

        return translationMutex.withLock {
            val missing = chinese.filterNot { translationCache.containsKey(it) }
            if (missing.isNotEmpty()) {
                val translated = try {
                    withTimeoutOrNull(8_000L) {
                        missing.chunked(30).flatMap { batch ->
                            GoogleTranslateOnline.onlineTranslate(batch, "zh", "en") { _, _ -> }.orEmpty()
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                missing.forEachIndexed { index, original ->
                    val result = translated?.getOrNull(index)?.takeIf { text ->
                        text.isNotBlank() && text.none { it in '\u4E00'..'\u9FFF' }
                    }
                    if (result != null) translationCache[original] = result
                }
            }
            chinese.mapNotNull { original -> translationCache[original]?.let { original to it } }.toMap()
        }
    }
    private fun translated(value: String?, translations: Map<String, String>): String? =
        value?.let { source ->
            (translations[source] ?: source).takeUnless { result ->
                result.any { it in '\u4E00'..'\u9FFF' }
            }
        }

    private fun toSearch(item: JsonNode, translations: Map<String, String>): SearchResponse? {
        val record = item.bookRecord()
        val id = bookId(item) ?: return null
        // A failed/blocked metadata translator must never erase the catalogue.
        // Keep the original Chinese title as a usable fallback.
        val title = catalogueTitle(item, translations) ?: return null
        val bookNo = bookNumber(item)
        val apiUrl = "$mainUrl/api/v1/books/$id" +
            (bookNo?.let { "?website_book_no=$it" } ?: "")
        val cover = item.string("book_cover_url") ?: record.string("cover_url", "cover", "coverUrl")
        val bookSynopsis = item.string("book_synopsis") ?: record.string("synopsis", "description", "intro")
        val latest = record.string("last_chapter_title", "last_chapter")
        return newSearchResponse(title, apiUrl) {
            posterUrl = cover?.let { fixUrl(it) }
            synopsis = translated(bookSynopsis, translations) ?: bookSynopsis
            latestChapter = translated(latest, translations) ?: latest
            tags = tagStrings(record).mapNotNull { translated(it, translations) ?: it }.takeIf { it.isNotEmpty() }
        }
    }

    private suspend fun getBooks(url: String): List<SearchResponse> {
        val now = System.currentTimeMillis()
        synchronized(catalogueCache) {
            catalogueCache[url]?.let { (savedAt, books) ->
                if (now - savedAt < catalogueCacheTtlMs) return books
            }
        }

        val stale = synchronized(catalogueCache) { catalogueCache[url]?.second }
        val json = try {
            val response = app.get(url, headers = authHeaders(), timeout = 25)
            Log.i("AliceSWProvider", "catalogue_response http=${response.code} path=${url.substringAfter(mainUrl)} chars=${response.text.length}")
            if (!response.isSuccessful) throw ErrorLoadingException("AliceSW catalogue returned HTTP ${response.code}")
            parseJson<JsonNode>(response.text)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("AliceSWProvider", "catalogue_request_failed path=${url.substringAfter(mainUrl)} reason=${error.javaClass.simpleName}")
            if (!stale.isNullOrEmpty()) return stale
            throw error
        }
        val items = json.listFromResponse()
        Log.i("AliceSWProvider", "catalogue_parsed items=${items.size}")
        // Catalogue cards should not wait for an offline model download. If online
        // metadata translation fails, toSearch keeps the original title instead.
        val translations = translateMetadataFast(items.mapNotNull { item ->
            item.string("book_title") ?: item.bookRecord().string("title", "name")
        })
        val books = items.mapNotNull { toSearch(it, translations) }
        synchronized(catalogueCache) {
            catalogueCache[url] = System.currentTimeMillis() to books
            while (catalogueCache.size > 32) {
                catalogueCache.remove(catalogueCache.entries.iterator().next().key)
            }
        }
        return books
    }

    /**
     * AliceSW indexes its catalogue primarily in Chinese. Search both the user's
     * original query and (for Latin-script input) a Chinese translation so English
     * searches can find Chinese-only titles. Requests run concurrently and results
     * are merged by book URL to avoid duplicates.
     */
    private suspend fun chineseSearchQuery(query: String): String? {
        val normalized = query.trim()
        if (normalized.isBlank() || normalized.any { it in '\u4E00'..'\u9FFF' }) return null
        if (normalized.none { it in 'A'..'Z' || it in 'a'..'z' }) return null

        return searchTranslationMutex.withLock {
            searchTranslationCache[normalized]?.let { return@withLock it }
            val translated = try {
                withTimeoutOrNull(5_000L) {
                    GoogleTranslateOnline.onlineTranslate(listOf(normalized), "en", "zh") { _, _ -> }
                        ?.firstOrNull()?.takeIf { it.isNotBlank() && it != normalized }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (translated != null) {
                searchTranslationCache[normalized] = translated
                while (searchTranslationCache.size > 256) {
                    searchTranslationCache.remove(searchTranslationCache.entries.iterator().next().key)
                }
            }
            translated
        }
    }

    private fun searchUrl(query: String): String {
        val encoded = URLEncoder.encode(query, "UTF-8")
        return "$mainUrl/api/v1/search/books?q=$encoded&page=1&page_size=20"
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val original = query.trim()
        if (original.isBlank()) return emptyList()

        val translated = chineseSearchQuery(original)
        val queries = listOfNotNull(original, translated).distinct()
        val resultSets = coroutineScope {
            queries.map { candidate ->
                async {
                    try {
                        getBooks(searchUrl(candidate))
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        emptyList()
                    }
                }
            }.map { it.await() }
        }

        val merged = LinkedHashMap<String, SearchResponse>()
        resultSets.flatten().forEach { result ->
            // The provider's API URLs contain the stable AliceSW book ID.
            if (!merged.containsKey(result.url)) merged[result.url] = result
        }
        return merged.values.toList()
    }

    override suspend fun loadMainPage(
        page: Int,
        mainCategory: String?,
        orderBy: String?,
        tag: String?
    ): HeadMainPageResponse {
        val sort = orderBy?.takeIf { it.isNotBlank() } ?: "last_chapter_at"
        val url = "$mainUrl/api/v1/books?page=$page&page_size=20&sort_by=$sort&sort_order=desc"
        return HeadMainPageResponse(url, getBooks(url))
    }

    override suspend fun load(url: String): LoadResponse {
        val headers = authHeaders()
        val (id, bookNo) = resolveBookApiId(url, headers)
        val apiUrl = "$mainUrl/api/v1/books/$id" + (bookNo?.let { "?website_book_no=$it" } ?: "")
        val root = parseJson<JsonNode>(app.get(apiUrl, headers = headers).text)
        val book = root.get("data")?.takeUnless { it.isNull } ?: root

        val originalTitle = book.string("title", "name")
            ?: throw ErrorLoadingException("AliceSW did not return a book title")

        val chaptersRoot = parseJson<JsonNode>(
            app.get("$mainUrl/api/v1/books/$id/chapters", headers = headers, timeout = 35).text
        )
        val chapterData = chaptersRoot.field("data") ?: chaptersRoot
        val chapterNodes = when {
            chapterData.isArray -> chapterData.toList()
            chapterData.isObject -> chapterData.field("items", "chapters")?.takeIf { it.isArray }?.toList()
                ?: emptyList()
            else -> emptyList()
        }

        val originalChapterTitles = chapterNodes.mapNotNull { chapter ->
            chapter.string("display_title", "title", "name")
        }
        val originalAuthor = book.string("original_author", "author_name", "pen_name", "author")
        val originalSynopsis = book.string("synopsis", "description")
        val originalCategory = book.field("category")?.string("name", "title")
        val originalTags = tagStrings(book)
        // Translate the novel metadata and chapter titles in one bounded online pass.
        // The previous offline fallback could hold the chapter catalogue for up to 90 seconds.
        val translations = translateMetadataFast(
            listOfNotNull(originalTitle, originalAuthor, originalSynopsis, originalCategory) +
                originalTags + originalChapterTitles
        )

        val title = translated(originalTitle, translations)
            ?: originalTitle
        val chapters = chapterNodes.mapNotNull { chapter ->
            val chapterNo = chapter.string("chapter_no", "chapter_number", "id") ?: return@mapNotNull null
            val sourceChapterTitle = chapter.string("display_title", "title", "name") ?: "Chapter $chapterNo"
            val chapterTitle = translated(sourceChapterTitle, translations) ?: sourceChapterTitle
            // chapter_no is the legacy API identifier; id is the current website reader route.
            val websiteChapterId = chapter.string("id", "chapter_id") ?: chapterNo
            newChapterData(chapterTitle, "$mainUrl/api/v1/chapters/$chapterNo?website_chapter_id=$websiteChapterId")
        }

        return newStreamResponse(title, apiUrl, chapters, fix = false) {
            author = translated(originalAuthor, translations)
            posterUrl = book.string("cover_url", "cover")?.let { fixUrl(it) }
            synopsis = buildString {
                translated(originalSynopsis, translations)?.let { append(it) }
                book.string("word_count")?.let {
                    if (isNotEmpty()) append("\n\n")
                    append("Word count: ").append(it)
                }
                book.string("chapter_count")?.let {
                    if (isNotEmpty()) append("\n")
                    append("Chapters: ").append(it)
                }
                book.string("last_chapter_at", "updated_at")?.let {
                    if (isNotEmpty()) append("\n")
                    append("Last updated: ").append(it.replace('T', ' ').take(16))
                }
                book.string("content_rating")?.let {
                    if (isNotEmpty()) append("\n")
                    append("Content rating: ").append(translations[it] ?: it)
                }
            }.ifBlank { null }
            val tagNames = originalTags.mapNotNull { translated(it, translations) }
            tags = (listOfNotNull(translated(originalCategory, translations)) + tagNames)
                .distinct().takeIf { it.isNotEmpty() }
            book.field("view_count")?.takeIf { it.canConvertToInt() }?.let { views = it.asInt() }
            book.string("publish_status", "status")?.let { setStatus(it) }
        }
    }


    /**
     * Load the current API metadata and full chapter list for an EPUB export.
     * This deliberately uses the live API, not the retired www.alicesw.com HTML routes.
     */
    suspend fun loadExportBook(bookUrl: String): AliceSWExportBook {
        val headers = authHeaders()
        val (id, _) = resolveBookApiId(bookUrl, headers)
        val root = parseJson<JsonNode>(
            app.get("$mainUrl/api/v1/books/$id", headers = headers).text
        )
        val book = root.get("data")?.takeUnless { it.isNull } ?: root
        val originalTitle = book.string("title", "name")
            ?: throw ErrorLoadingException("AliceSW did not return a book title")
        val chaptersRoot = parseJson<JsonNode>(
            app.get("$mainUrl/api/v1/books/$id/chapters", headers = authHeaders(), timeout = 240).text
        )
        val chapterData = chaptersRoot.field("data") ?: chaptersRoot
        val chapterNodes = when {
            chapterData.isArray -> chapterData.toList()
            chapterData.isObject -> chapterData.field("items", "chapters")?.takeIf { it.isArray }?.toList().orEmpty()
            else -> emptyList()
        }
        if (chapterNodes.isEmpty()) throw ErrorLoadingException("AliceSW returned an empty chapter catalogue")

        val originalAuthor = book.string("original_author", "author_name", "pen_name", "author")
        val originalDescription = book.string("synopsis", "description", "intro")
        val originalTitles = chapterNodes.mapNotNull { it.string("display_title", "title", "name") }
        val translations = translateMetadata(listOfNotNull(originalTitle, originalAuthor, originalDescription) + originalTitles)

        val chapters = chapterNodes.mapNotNull { chapter ->
            val chapterNo = chapter.string("chapter_no", "chapter_number", "id") ?: return@mapNotNull null
            val sourceTitle = chapter.string("display_title", "title", "name") ?: "Chapter $chapterNo"
            AliceSWExportChapter(
                title = translated(sourceTitle, translations) ?: "Chapter $chapterNo",
                url = "$mainUrl/api/v1/chapters/$chapterNo?website_chapter_id=${chapter.string("id", "chapter_id") ?: chapterNo}"
            )
        }
        if (chapters.isEmpty()) throw ErrorLoadingException("AliceSW chapter catalogue contained no usable chapter IDs")

        return AliceSWExportBook(
            title = translated(originalTitle, translations)
                ?: throw ErrorLoadingException("AliceSW title translation failed. Check your connection and retry."),
            author = translated(originalAuthor, translations),
            description = translated(originalDescription, translations),
            chapters = chapters,
            posterUrl = book.string("cover_url", "cover", "coverUrl")?.let { fixUrl(it) },
            language = epubLanguage(book.string("language_code", "language", "lang"))
        )
    }

    private fun epubLanguage(value: String?): String {
        val normalized = value?.trim()?.replace('_', '-')?.lowercase().orEmpty()
        return when (normalized) {
            "", "zh", "zh-cn", "zh-hans", "chinese", "中文" -> "zh"
            "zh-tw", "zh-hant" -> "zh-TW"
            "en", "en-us", "en-gb", "english" -> "en"
            else -> normalized.takeIf { it.matches(Regex("[a-z]{2,3}(-[a-z0-9]{2,8})*")) } ?: "zh"
        }
    }

    private val exportRequestMutex = Mutex()
    private var lastExportRequestAt = 0L

    /** Fetch chapter prose for EPUB export; locked/guest-limited chapters fail instead of exporting placeholders. */
    suspend fun loadExportChapter(chapterUrl: String): String {
        val chapterNo = Regex("^" + Regex.escape("$mainUrl/api/v1/chapters/") + "([A-Za-z0-9_-]+)(?:\\?.*)?$")
            .find(chapterUrl)?.groupValues?.get(1)
            ?: throw ErrorLoadingException("Invalid AliceSW chapter URL")

        // Reserve request start times under the mutex, but do not hold the lock
        // during network I/O. This preserves the API pacing while allowing the
        // exporter's two workers to overlap slow chapter responses.
        exportRequestMutex.withLock {
            val waitMs = 350L - (System.currentTimeMillis() - lastExportRequestAt)
            if (waitMs > 0L) delay(waitMs)
            lastExportRequestAt = System.currentTimeMillis()
        }
        // Reuse the provider's full chapter-loading path so export gets the same
        // refreshed session and rendered-reader fallback as normal reading.
        val content = loadHtml(chapterUrl)
        val plainText = Jsoup.parseBodyFragment(content).text()
        val normalized = plainText.lowercase()
        if (normalized.contains("locked or paid") ||
            normalized.contains("requires an account") ||
            normalized.contains("guest access is limited") ||
            isWebsiteAccessGate(plainText)
        ) {
            throw ErrorLoadingException(
                if (normalized.contains("locked or paid") || normalized.contains("unlock"))
                    "Chapter $chapterNo is locked or paid. Unlock it on AliceSW before exporting."
                else
                    "AliceSW denied chapter $chapterNo. Sign in again and retry."
            )
        }
        return content
    }

    /**
     * The legacy API host can deny chapter-body requests while the current public
     * reader page remains available. Use the public reader page as a fallback only
     * after an API access-denied response; the API remains the preferred path.
     */
    internal fun isGuestLoginRequired(httpCode: Int, errorCode: String): Boolean =
        httpCode == 401 && errorCode.contains("GUEST_LOGIN_REQUIRED", ignoreCase = true)
    internal fun shouldTryWebsiteFallback(
        httpCode: Int,
        authenticated: Boolean,
        loginRequired: Boolean,
        cannotRead: Boolean,
        hasContent: Boolean
    ): Boolean {
        if (httpCode == 403) return true
        if (authenticated && (httpCode == 401 || loginRequired || cannotRead)) return true
        return httpCode in 200..299 && !hasContent
    }
    internal fun isWebsiteAccessGate(text: String): Boolean {
        val normalized = text.lowercase()
        return listOf(
            "please log in to read",
            "please login to read",
            "sign in to read",
            "sign in to continue reading",
            "login required",
            "unlock this chapter",
            "chapter is locked",
            "请登录后阅读",
            "登录后阅读",
            "请先登录",
            "本章需要登录",
            "解锁本章",
            "章节已锁定"
        ).any { normalized.contains(it) }
    }

    /** Extract chapter prose without translating unrelated page chrome. */
    internal fun extractExportChapterParagraphs(html: String): List<String> {
        val document = Jsoup.parse(html)
        document.select("script,style,iframe,form,button,input,textarea,select,noscript,svg,canvas,video,audio,nav,header,footer,aside").remove()
        val selectors = listOf("[class*=chapter-content]", "[class*=chapter-body]", "[class*=reader-content]", "[class*=read-content]", "[class*=chapter-text]", "article", "main")
        val root = selectors.asSequence().mapNotNull { selector -> document.select(selector).maxByOrNull { it.text().length } }
            .firstOrNull { it.text().trim().length >= 20 } ?: document.body()
        val candidates = root.select("p, [data-line], .wtr-line, [class*=paragraph], [class*=line]")
        val leaves = candidates.filter { candidate -> candidate.text().isNotBlank() && candidates.none { other -> other !== candidate && other.parents().any { it === candidate } } }
        val blocks = leaves.map { it.text().trim() }.filter { it.isNotBlank() }
        val result = blocks.ifEmpty { root.children().map { it.text().trim() }.filter { it.isNotBlank() } }
        if (result.isEmpty() || result.sumOf { it.length } < 20) throw ErrorLoadingException("AliceSW chapter contained no readable chapter text.")
        if (isWebsiteAccessGate(result.joinToString("\\n"))) throw ErrorLoadingException("AliceSW denied this chapter. Sign in or unlock it before exporting.")
        return result
    }
    /**
     * Parse reader HTML after the page has been rendered. The current AliceSW
     * reader is a client-rendered Next.js page; a plain HTTP GET often returns
     * only the app shell, so extraction must happen in the shared WebView.
     */
    internal fun extractWebsiteChapterContent(html: String): String {
        val document = Jsoup.parse(html)
        val semanticSelectors = listOf(
            "[class*=chapter-content]",
            "[class*=chapter-body]",
            "[class*=reader-content]",
            "[class*=read-content]",
            "[class*=chapter-text]"
        )
        val semanticRoot = semanticSelectors
            .flatMap { selector -> document.select(selector).toList() }
            .distinct()
            .filter { it.text().length >= 20 }
            .maxByOrNull { it.text().length }
        val root = semanticRoot
            ?: document.selectFirst("article")
            ?: document.selectFirst("main")
            ?: document.body()

        val matching = root.select("p, [data-line], .wtr-line, [class*=paragraph], [class*=line]")
        val leafBlocks = matching.filter { candidate ->
            candidate.text().isNotBlank() &&
                matching.none { other -> other !== candidate && other.parents().any { parent -> parent === candidate } }
        }
        val blocks = leafBlocks
            .map { it.text().trim() to it }
            .filter { (text, _) -> text.isNotBlank() }
        val chapterText = blocks.joinToString("\n") { it.first }
            .ifBlank { root.text().trim() }

        if (chapterText.length < 400 && isWebsiteAccessGate(chapterText)) {
            throw ErrorLoadingException("AliceSW website reader indicates this chapter requires sign-in or unlocking.")
        }
        if (chapterText.length < 20) {
            throw ErrorLoadingException(
                "AliceSW reader rendered, but no chapter text was found (extracted ${chapterText.length} characters)."
            )
        }

        if (blocks.isNotEmpty()) {
            return blocks.joinToString("\n") { (_, element) ->
                if (element.tagName() == "p") element.outerHtml() else "<p>${element.html()}</p>"
            }
        }
        return chapterText.lines().filter { it.isNotBlank() }.joinToString("\n") { line ->
            "<p>${line.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")}</p>"
        }
    }

    internal fun websiteAuthBootstrapScript(accessToken: String?): String {
        if (accessToken.isNullOrBlank()) return ""
        val tokenLiteral = JSONObject.quote(accessToken)
        return """
            if (localStorage.getItem("access_token") !== $tokenLiteral) {
                localStorage.setItem("access_token", $tokenLiteral);
                window.location.reload();
                return;
            }
        """.trimIndent()
    }
    private suspend fun loadWebsiteChapter(chapterId: String, accessToken: String? = null): String {
        val websiteUrl = "$mainUrl/read/$chapterId"
        Log.i("AliceSWProvider", "website_fallback_start chapterId=$chapterId")
        val authBootstrap = websiteAuthBootstrapScript(accessToken)
        val authCleanup = if (accessToken.isNullOrBlank()) "" else """localStorage.removeItem("access_token");"""
        val script = """
            (function() {
                $authBootstrap
                var attempts = 0;
                var previousText = "";
                var stableCount = 0;
                var finished = false;
                var timer = setInterval(function() {
                    if (finished) return;
                    attempts++;
                    var selectors = [
                        "[class*=chapter-content]",
                        "[class*=chapter-body]",
                        "[class*=reader-content]",
                        "[class*=read-content]",
                        "[class*=chapter-text]",
                        "article",
                        "main"
                    ];
                    var candidates = [];
                    selectors.slice(0, 5).forEach(function(selector) {
                        document.querySelectorAll(selector).forEach(function(element) {
                            var text = (element.innerText || "").trim();
                            if (text.length >= 20 && !candidates.includes(element)) candidates.push(element);
                        });
                    });
                    candidates.sort(function(a, b) {
                        return (b.innerText || "").trim().length - (a.innerText || "").trim().length;
                    });
                    var target = candidates[0] || document.querySelector("article") || document.querySelector("main") || document.body;
                    var text = (target && target.innerText || "").trim();
                    if (text.length >= 100 && text === previousText) {
                        stableCount++;
                    } else {
                        stableCount = 0;
                    }
                    previousText = text;
                    if (text.length >= 100 && stableCount >= 2) {
                        finished = true;
                        clearInterval(timer);
                        $authCleanup
                        NativeAndroid.onElementFound(target.outerHTML);
                    } else if (attempts >= 60) {
                        finished = true;
                        clearInterval(timer);
                        var title = document.title || "";
                        $authCleanup
                        NativeAndroid.onElementError(
                            "AliceSW reader did not expose stable chapter content within 30 seconds (title: " + title + ")."
                        );
                    }
                }, 500);
            })();
        """.trimIndent()
        val renderedHtml = WebViewResolver(
            userAgent = requestHeaders["User-Agent"],
            scriptToFinish = script
        ).getHtml(
            url = websiteUrl,
            referer = mainUrl
        ) ?: throw ErrorLoadingException("AliceSW website reader did not return rendered HTML.")
        val content = extractWebsiteChapterContent(renderedHtml)
        Log.i("AliceSWProvider", "website_fallback_success chapterId=$chapterId chars=${content.length}")
        return content
    }

    override suspend fun loadHtml(url: String): String {
        val apiChapterId = url.substringBefore('?').substringAfterLast('/')
        val websiteChapterId = Regex("[?&]website_chapter_id=([^&]+)")
            .find(url)?.groupValues?.get(1) ?: apiChapterId
        Log.i("AliceSWProvider", "chapter_request apiChapterId=$apiChapterId websiteChapterId=$websiteChapterId")
        var authenticatedHeaders = authHeaders()
        var response = try {
            app.get(url, headers = authenticatedHeaders, timeout = 20)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            Log.w("AliceSWProvider", "chapter_api_network_failure chapterId=$apiChapterId message=${e.message}")
            val chapterId = websiteChapterId.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
                ?: throw ErrorLoadingException("Unable to reach AliceSW chapter API and the website chapter ID was invalid.")
            return try {
                loadWebsiteChapter(chapterId, authenticatedHeaders["Authorization"]?.removePrefix("Bearer "))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (fallbackError: Exception) {
                throw ErrorLoadingException(
                    "AliceSW chapter API request failed: ${e.message ?: "network error"}. Website fallback also failed: ${fallbackError.message ?: "unknown error"}"
                )
            }
        }
        // Refresh a rejected token once, then retry with Authorization intact.
        // Never retry as a guest: AliceSW requires login beyond its three-chapter preview.
        if (response.code == 401 && authenticatedHeaders.containsKey("Authorization")) {
            val context = MainActivity.appContext() ?: BaseApplication.context
            val refreshedToken = context?.let { AliceSWAuth.refresh(it) }
            if (!refreshedToken.isNullOrBlank()) {
                Log.i("AliceSWProvider", "chapter_token_refresh_retry chapterId=$apiChapterId")
                authenticatedHeaders = authenticatedHeaders + ("Authorization" to "Bearer $refreshedToken")
                response = try {
                    app.get(
                        url,
                        headers = authenticatedHeaders,
                        timeout = 20
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (retryError: Exception) {
                    Log.w("AliceSWProvider", "chapter_api_refresh_retry_network_failure chapterId=$apiChapterId message=${retryError.message}")
                    val chapterId = websiteChapterId.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
                        ?: throw ErrorLoadingException("AliceSW chapter API retry failed and the website chapter ID was invalid.")
                    return try {
                        loadWebsiteChapter(chapterId, refreshedToken)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (fallbackError: Exception) {
                        throw ErrorLoadingException(
                            "AliceSW chapter API retry failed: ${retryError.message ?: "network error"}. Website fallback also failed: ${fallbackError.message ?: "unknown error"}"
                        )
                    }
                }
            } else {
                Log.w("AliceSWProvider", "chapter_token_refresh_unavailable chapterId=$apiChapterId")
            }
        }
        val responseText = response.text
        Log.i("AliceSWProvider", "chapter_api_response chapterId=$apiChapterId http=${response.code} authenticated=${authenticatedHeaders.containsKey("Authorization")} chars=${responseText.length}")
        val root = runCatching { parseJson<JsonNode>(responseText) }.getOrNull()
        val errorCode = root?.string("code", "error_code").orEmpty()
        val serverMessage = root?.string("message", "error").orEmpty()
        val loginRequired = errorCode.contains("LOGIN", ignoreCase = true) ||
            errorCode.contains("UNAUTH", ignoreCase = true) ||
            errorCode.contains("GUEST", ignoreCase = true) ||
            errorCode == "401" || response.code == 401
        val data = root?.get("data")?.takeUnless { it.isNull } ?: root
        val cannotRead = data?.get("can_read")?.asBoolean() == false
        val paid = cannotRead &&
            data?.field("unlock_price", "price")?.takeIf { it.isNumber }?.asDouble()?.let { it > 0 } == true

        // A paid lock is authoritative. For ordinary 401/403 responses, however,
        // try the public reader first: the legacy API can reject a free chapter
        // even when the current website reader still serves it.
        if (paid) {
            return "<p>🔒 This AliceSW chapter is locked or paid. Unlock it on AliceSW before reading it here.</p>"
        }
        val hasAuthorization = !authenticatedHeaders["Authorization"].isNullOrBlank()
        val chapterContent = data?.string("content")?.takeIf { it.isNotBlank() }


        // An unauthenticated 401 is the site guest-preview gate. With a saved token,
        // give the browser reader a chance using the latest token before rejecting it.
        if ((loginRequired || isGuestLoginRequired(response.code, errorCode)) && !hasAuthorization) {
            throw ErrorLoadingException(
                "This AliceSW chapter is beyond the three-chapter guest preview. Sign in to AliceSW in QuickNovel Settings to read it."
            )
        }
        if (cannotRead && !hasAuthorization) {
            return "<p>🔒 AliceSW requires an account to read this chapter. Sign in on AliceSW first. Guest access is limited to the first three chapters per book.</p>"
        }

        if (response.isSuccessful && chapterContent == null) {
            Log.w("AliceSWProvider", "chapter_api_success_empty_content chapterId=$apiChapterId")
        }

        val shouldFallback = shouldTryWebsiteFallback(
            httpCode = response.code,
            authenticated = hasAuthorization,
            loginRequired = loginRequired,
            cannotRead = cannotRead,
            hasContent = chapterContent != null
        )
        if (shouldFallback) {
            val chapterId = websiteChapterId.takeIf { it.matches(Regex("[A-Za-z0-9_-]+")) }
                ?: throw ErrorLoadingException("AliceSW chapter API returned HTTP ${response.code}, but the website chapter ID was invalid.")
            return try {
                loadWebsiteChapter(chapterId, authenticatedHeaders["Authorization"]?.removePrefix("Bearer "))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (fallbackError: Exception) {
                val authHint = if (hasAuthorization) " Check that your AliceSW session is still valid." else ""
                throw ErrorLoadingException(
                    "AliceSW chapter API returned HTTP ${response.code} and website fallback failed: ${fallbackError.message ?: "unknown error"}.$authHint"
                )
            }
        }

        if (loginRequired || cannotRead) {
            throw ErrorLoadingException(
                if (hasAuthorization) "AliceSW rejected your saved login for this chapter. Sign in again in QuickNovel Settings."
                else "This AliceSW chapter requires an account. Sign in in QuickNovel Settings."
            )
        }
        if (!response.isSuccessful) {
            val detail = serverMessage.ifBlank { responseText.replace(Regex("<[^>]*>"), " ").trim().take(180) }
            throw ErrorLoadingException("AliceSW chapter API returned HTTP ${response.code}${if (detail.isBlank()) "" else ": $detail"}")
        }
        if (root == null || data == null) {
            throw ErrorLoadingException("AliceSW chapter API returned non-JSON content (HTTP ${response.code}).")
        }
        return chapterContent ?: throw ErrorLoadingException("AliceSW returned an empty chapter without a usable website fallback.")

    }
}
