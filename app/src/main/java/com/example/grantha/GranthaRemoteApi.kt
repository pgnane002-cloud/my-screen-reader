package com.example.grantha

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.data.model.GranthaBookContent
import com.example.data.model.GranthaBookMeta
import com.example.data.model.GranthaCategory
import com.example.data.model.GranthaLanguage
import com.example.data.model.GranthaMatchGroup
import com.example.data.model.GranthaPreviewState
import com.example.data.model.GranthaSearchResult
import com.example.data.model.GranthaSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Fetches real granthas strictly from live public repositories inside the app:
 * 1) Sanskrit Wikisource (sa.wikisource.org MediaWiki API)
 * 2) Telugu Wikisource (te.wikisource.org MediaWiki API)
 * 3) Archive.org (advancedsearch + metadata + text/html/pdf download)
 * 4) Sanskrit Documents catalog (sanskritdocuments.org)
 * 5) GRETIL catalog (gretil.sub.uni-goettingen.de)
 *
 * ZERO invented verses, ZERO WebViews, ZERO external browser launches.
 */
class GranthaRemoteApi(private val context: Context) {

    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.cacheDir, "grantha_catalogs").apply { mkdirs() }

    data class RemoteSearchOutcome(
        val results: List<GranthaSearchResult>,
        val warnings: List<String>,
        val offline: Boolean
    )

    private data class CatalogItem(
        val title: String,
        val url: String,
        val source: GranthaSource
    )

    fun hasInternetConnection(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    suspend fun searchAllSources(
        parsed: GranthaTransliterator.ParsedQuery,
        categoryOverride: GranthaCategory? = null
    ): RemoteSearchOutcome {
        if (!hasInternetConnection()) {
            return RemoteSearchOutcome(
                results = emptyList(),
                warnings = listOf("No internet connection. Downloaded books still work offline."),
                offline = true
            )
        }

        val warnings = mutableListOf<String>()
        val results = coroutineScope {
            val saWikiDef = async(Dispatchers.IO) {
                runCatching { searchWikisource(parsed, isTelugu = false, categoryOverride) }
                    .onFailure { warnings.add("Sanskrit Wikisource unavailable right now.") }
                    .getOrDefault(emptyList())
            }
            val teWikiDef = async(Dispatchers.IO) {
                runCatching { searchWikisource(parsed, isTelugu = true, categoryOverride) }
                    .onFailure { warnings.add("Telugu Wikisource unavailable right now.") }
                    .getOrDefault(emptyList())
            }
            val archiveDef = async(Dispatchers.IO) {
                runCatching { searchArchiveOrg(parsed, categoryOverride) }
                    .onFailure { warnings.add("Archive.org unavailable right now.") }
                    .getOrDefault(emptyList())
            }
            val sansDocsDef = async(Dispatchers.IO) {
                runCatching { searchSanskritDocuments(parsed, categoryOverride) }
                    .onFailure { warnings.add("Sanskrit Documents index unavailable right now.") }
                    .getOrDefault(emptyList())
            }
            val gretilDef = async(Dispatchers.IO) {
                runCatching { searchGretil(parsed, categoryOverride) }
                    .onFailure { warnings.add("GRETIL index unavailable right now.") }
                    .getOrDefault(emptyList())
            }

            saWikiDef.await() + teWikiDef.await() + archiveDef.await() + sansDocsDef.await() + gretilDef.await()
        }

        // Deduplicate ONLY identical source + remoteKey (never merge different sources!)
        val unique = results.distinctBy { "${it.source.id}|${it.remoteKey.lowercase()}" }
        return RemoteSearchOutcome(
            results = GranthaTransliterator.sortResults(unique),
            warnings = warnings,
            offline = false
        )
    }

    suspend fun loadPreview(result: GranthaSearchResult): GranthaPreviewState {
        if (!hasInternetConnection()) {
            return GranthaPreviewState.Error(
                result,
                "No internet connection. Connect to Wi-Fi or mobile data to preview this book."
            )
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val fetched = fetchRawTextForResult(result)
                val cleanText = fetched.text
                if (cleanText.isBlank()) {
                    return@runCatching GranthaPreviewState.Error(
                        result,
                        "Preview failed, please try another source."
                    )
                }
                val parsed = try {
                    GranthaDocumentParser.parseIntoGrantha(cleanText, result.title)
                } catch (_: Throwable) {
                    null
                }

                val usedFallback = fetched.usedRawFallback || parsed == null || parsed.shlokas.isEmpty()
                val previewShlokas = if (parsed != null && parsed.shlokas.isNotEmpty()) {
                    parsed.shlokas.take(3)
                } else {
                    // Show raw text chunks instead of failing preview
                    cleanText.lines()
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .take(6)
                        .chunked(2)
                        .take(3)
                        .mapIndexed { idx, lines ->
                            com.example.data.model.GranthaShloka(
                                number = idx + 1,
                                label = "Excerpt ${idx + 1}",
                                chapterIndex = 0,
                                chapterTitle = result.title,
                                text = lines.joinToString("\n").take(320),
                                padas = lines,
                                meaning = ""
                            )
                        }
                }
                val detectedLang = parsed?.detectedLanguage ?: result.language
                val hasMeaning = parsed?.hasMeaning ?: result.hasMeaning
                val warningMsg = if (usedFallback) {
                    "Preview could not be cleaned, showing book as it is."
                } else {
                    parsed?.warning.orEmpty()
                }
                val details = buildString {
                    append(result.title)
                    if (result.author.isNotBlank()) append(" • Author: ").append(result.author)
                    append("\nSource: ").append(result.source.displayName)
                    append(" • Language: ").append(detectedLang.displayName)
                    if (hasMeaning) append(" • Includes meaning/commentary")
                    if (parsed != null && parsed.shlokas.isNotEmpty()) {
                        append("\nEstimated items: ${parsed.shlokas.size} across ${parsed.chapters.size} section(s)")
                    }
                    if (fetched.formatHint.isNotBlank()) append("\nFormat: ").append(fetched.formatHint)
                }
                GranthaPreviewState.Ready(
                    result = result.copy(
                        language = detectedLang,
                        hasMeaning = hasMeaning
                    ),
                    detailsText = details,
                    previewShlokas = previewShlokas,
                    warning = warningMsg
                )
            }.getOrElse { err ->
                GranthaPreviewState.Error(
                    result,
                    toFriendlyError(err, "Preview failed, please try another source.")
                )
            }
        }
    }

    suspend fun downloadBook(
        result: GranthaSearchResult,
        onProgress: (percent: Int, stage: String) -> Unit
    ): Result<GranthaBookContent> = withContext(Dispatchers.IO) {
        try {
            if (!hasInternetConnection()) {
                return@withContext Result.failure(IllegalStateException("No internet connection. Download cancelled."))
            }
            onProgress(25, "Connecting to ${result.source.displayName}...")
            val fetched = fetchRawTextForResult(result)
            val cleanText = fetched.text
            if (cleanText.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("No readable text could be downloaded from ${result.source.displayName}. Please try another source.")
                )
            }
            onProgress(50, "Cleaning HTML, tags, and formatting...")
            val parsed = try {
                GranthaDocumentParser.parseIntoGrantha(cleanText, result.title)
            } catch (_: Throwable) {
                null
            }
            val finalShlokas = if (parsed != null && parsed.shlokas.isNotEmpty()) {
                parsed.shlokas
            } else {
                // Fall back to saving raw readable paragraphs so download still succeeds
                cleanText.lines()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .chunked(3)
                    .mapIndexed { idx, lines ->
                        com.example.data.model.GranthaShloka(
                            number = idx + 1,
                            label = "Part ${idx + 1}",
                            chapterIndex = 0,
                            chapterTitle = result.title,
                            text = lines.joinToString("\n"),
                            padas = lines,
                            meaning = ""
                        )
                    }
            }
            if (finalShlokas.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("The downloaded book did not contain readable text. Please try another source.")
                )
            }
            val finalChapters = if (parsed != null && parsed.chapters.isNotEmpty()) {
                parsed.chapters
            } else {
                listOf(
                    com.example.data.model.GranthaChapter(
                        index = 0,
                        title = result.title,
                        startShlokaIndex = 0,
                        shlokaCount = finalShlokas.size
                    )
                )
            }
            onProgress(75, "Splitting into chapters and shlokas...")
            val bookId = "bk_${result.source.id}_${sha1Short(result.remoteKey)}"
            val meta = GranthaBookMeta(
                id = bookId,
                title = result.title,
                author = result.author.ifBlank { "Unknown" },
                sourceId = result.source.id,
                sourceUrl = result.sourceUrl,
                languageId = (parsed?.detectedLanguage ?: result.language).id,
                hasMeaning = (parsed?.hasMeaning ?: false) || result.hasMeaning,
                isCommentary = result.isCommentary,
                categoryId = result.category.id.takeIf { it != GranthaCategory.ALL.id }
                    ?: GranthaDocumentParser.inferCategory(result.title, cleanText.take(600)).id,
                totalShlokas = finalShlokas.size,
                totalChapters = finalChapters.size,
                fileFormat = fetched.formatHint.ifBlank { "TEXT" }
            )
            onProgress(100, "Download complete!")
            Result.success(
                GranthaBookContent(
                    meta = meta,
                    chapters = finalChapters,
                    shlokas = finalShlokas
                )
            )
        } catch (err: Throwable) {
            Result.failure(
                IllegalStateException(toFriendlyError(err, "Download failed, please try another source."))
            )
        }
    }

    private fun toFriendlyError(err: Throwable?, fallback: String): String {
        val msg = err?.message.orEmpty()
        val isTechnical = msg.isBlank() ||
            msg.contains("regexp", ignoreCase = true) ||
            msg.contains("regex", ignoreCase = true) ||
            msg.contains("PatternSyntax", ignoreCase = true) ||
            msg.contains("JSONException", ignoreCase = true) ||
            msg.contains("NullPointer", ignoreCase = true) ||
            msg.contains("Exception", ignoreCase = true) ||
            msg.contains("(?s)") ||
            msg.contains("index ", ignoreCase = true)
        return if (isTechnical) fallback else msg
    }

    // ---- Source 1 & 2: Wikisource MediaWiki API (sa & te) ----
    private fun searchWikisource(
        parsed: GranthaTransliterator.ParsedQuery,
        isTelugu: Boolean,
        categoryOverride: GranthaCategory?
    ): List<GranthaSearchResult> {
        val domain = if (isTelugu) "te.wikisource.org" else "sa.wikisource.org"
        val source = if (isTelugu) GranthaSource.WIKISOURCE_TE else GranthaSource.WIKISOURCE_SA
        val defaultLang = if (isTelugu) GranthaLanguage.TELUGU else GranthaLanguage.SANSKRIT

        val queriesToTry = buildList {
            if (isTelugu) {
                addAll(parsed.teluguVariants.take(2))
            } else {
                addAll(parsed.devanagariVariants.take(2))
            }
            add(parsed.original)
            if (categoryOverride != null && categoryOverride != GranthaCategory.ALL) {
                addAll(categoryOverride.searchTerms.take(2))
            }
        }.filter { it.isNotBlank() }.distinct().take(3)

        val collected = mutableListOf<GranthaSearchResult>()
        for (q in queriesToTry) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val apiUrl = "https://$domain/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=8&utf8=1&format=json"
            val body = httpGetText(apiUrl) ?: continue
            val root = JSONObject(body)
            val searchArr = root.optJSONObject("query")?.optJSONArray("search") ?: continue
            for (i in 0 until searchArr.length()) {
                val item = searchArr.optJSONObject(i) ?: continue
                val pageTitle = item.optString("title", "").trim()
                if (pageTitle.isBlank()) continue
                val snippet = GranthaDocumentParser.parseHtmlToCleanText(item.optString("snippet", ""))
                val (group, reason) = GranthaTransliterator.classifyResult(pageTitle, "", snippet, parsed)
                val isComm = group == GranthaMatchGroup.COMMENTARIES ||
                    pageTitle.lowercase().let { it.contains("व्याख्या") || it.contains("టీక") || it.contains("భాష్య") || it.contains("వ్యాఖ్య") || it.contains("टीका") }
                val hasMeaningFlag = isTelugu && (snippet.contains("అర్థం") || snippet.contains("భావం") || snippet.contains("తాత్పర్యం") || pageTitle.contains("వ్యాఖ్య") || pageTitle.contains("టీక"))

                collected.add(
                    GranthaSearchResult(
                        id = "${source.id}_${sha1Short(pageTitle)}",
                        title = pageTitle,
                        author = parsed.matchedEntry?.takeIf { group == GranthaMatchGroup.EXACT_BOOK }?.author.orEmpty(),
                        source = source,
                        matchGroup = group,
                        matchReason = reason,
                        language = if (hasMeaningFlag) GranthaLanguage.BILINGUAL else defaultLang,
                        hasMeaning = hasMeaningFlag,
                        isCommentary = isComm,
                        remoteKey = pageTitle,
                        sourceUrl = "https://$domain/wiki/${URLEncoder.encode(pageTitle, "UTF-8")}",
                        formatHint = "HTML",
                        category = parsed.detectedCategory ?: categoryOverride ?: GranthaDocumentParser.inferCategory(pageTitle, snippet),
                        extraDescription = snippet.take(180)
                    )
                )
            }
        }
        return collected
    }

    // ---- Source 3: Archive.org Advanced Search API ----
    private fun searchArchiveOrg(
        parsed: GranthaTransliterator.ParsedQuery,
        categoryOverride: GranthaCategory?
    ): List<GranthaSearchResult> {
        val mainTerms = buildList {
            if (parsed.matchedEntry != null) add(parsed.matchedEntry.canonicalTitle)
            if (parsed.normalizedLatin.isNotBlank()) add(parsed.normalizedLatin)
            if (categoryOverride != null && categoryOverride != GranthaCategory.ALL) {
                add(categoryOverride.searchTerms.firstOrNull().orEmpty())
            }
        }.filter { it.length >= 3 }.distinct().take(2)

        if (mainTerms.isEmpty()) return emptyList()
        val orExpr = mainTerms.joinToString(" OR ") { "\"$it\"" }
        val fullQuery = "($orExpr) AND mediatype:texts"
        val encoded = URLEncoder.encode(fullQuery, "UTF-8")
        val url = "https://archive.org/advancedsearch.php?q=$encoded" +
            "&fl[]=identifier,title,creator,language,description,subject" +
            "&rows=12&page=1&output=json"
        val body = httpGetText(url) ?: return emptyList()
        val docs = JSONObject(body).optJSONObject("response")?.optJSONArray("docs") ?: return emptyList()

        val out = mutableListOf<GranthaSearchResult>()
        for (i in 0 until docs.length()) {
            val d = docs.optJSONObject(i) ?: continue
            val id = d.optString("identifier", "").trim()
            val title = d.optString("title", id).trim()
            if (id.isBlank() || title.isBlank()) continue
            val creator = optArrayOrString(d, "creator")
            val desc = optArrayOrString(d, "description")
            val subject = optArrayOrString(d, "subject")
            val langRaw = optArrayOrString(d, "language").lowercase()

            val lang = when {
                langRaw.contains("telugu") && langRaw.contains("sanskrit") -> GranthaLanguage.BILINGUAL
                langRaw.contains("telugu") || GranthaTransliterator.containsTelugu(title) -> GranthaLanguage.TELUGU
                langRaw.contains("sanskrit") || langRaw.contains("san") || GranthaTransliterator.containsDevanagari(title) -> GranthaLanguage.SANSKRIT
                else -> GranthaLanguage.UNKNOWN
            }

            val combined = "$title $creator $desc $subject"
            val (group, reason) = GranthaTransliterator.classifyResult(title, creator, "$desc $subject", parsed)
            val isComm = group == GranthaMatchGroup.COMMENTARIES ||
                combined.lowercase().let { it.contains("commentary") || it.contains("vyakhya") || it.contains("bhashya") || it.contains("tika") }
            val hasMeaningFlag = combined.lowercase().let {
                it.contains("telugu meaning") || it.contains("translation") || it.contains("commentary") ||
                    it.contains("meaning") || it.contains("తెలుగు") || it.contains("అర్థం")
            }

            out.add(
                GranthaSearchResult(
                    id = "archive_$id",
                    title = title,
                    author = creator,
                    source = GranthaSource.ARCHIVE_ORG,
                    matchGroup = group,
                    matchReason = reason,
                    language = lang,
                    hasMeaning = hasMeaningFlag,
                    isCommentary = isComm,
                    remoteKey = id,
                    sourceUrl = "https://archive.org/details/$id",
                    formatHint = "TEXT",
                    category = parsed.detectedCategory ?: categoryOverride ?: GranthaDocumentParser.inferCategory(title, combined),
                    extraDescription = desc.take(200)
                )
            )
        }
        return out
    }

    // ---- Source 4: Sanskrit Documents Index ----
    private fun searchSanskritDocuments(
        parsed: GranthaTransliterator.ParsedQuery,
        categoryOverride: GranthaCategory?
    ): List<GranthaSearchResult> {
        val catalog = loadOrFetchCatalog(
            cacheName = "sanskritdocs_index.txt",
            url = "https://sanskritdocuments.org/doc_z_all_files.html",
            baseUrl = "https://sanskritdocuments.org/",
            source = GranthaSource.SANSKRIT_DOCS
        )
        return matchCatalogItems(catalog, parsed, categoryOverride, GranthaLanguage.SANSKRIT)
    }

    // ---- Source 5: GRETIL Index ----
    private fun searchGretil(
        parsed: GranthaTransliterator.ParsedQuery,
        categoryOverride: GranthaCategory?
    ): List<GranthaSearchResult> {
        val catalog = loadOrFetchCatalog(
            cacheName = "gretil_index.txt",
            url = "https://gretil.sub.uni-goettingen.de/gretil.html",
            baseUrl = "https://gretil.sub.uni-goettingen.de/",
            source = GranthaSource.GRETIL
        )
        return matchCatalogItems(catalog, parsed, categoryOverride, GranthaLanguage.SANSKRIT)
    }

    private fun loadOrFetchCatalog(
        cacheName: String,
        url: String,
        baseUrl: String,
        source: GranthaSource
    ): List<CatalogItem> {
        val cacheFile = File(cacheDir, cacheName)
        val freshEnough = cacheFile.exists() && (System.currentTimeMillis() - cacheFile.lastModified() < 3L * 24 * 60 * 60 * 1000)
        val html = if (freshEnough) {
            runCatching { cacheFile.readText() }.getOrNull()
        } else {
            httpGetText(url, timeoutMs = 15_000)?.also { text ->
                runCatching { cacheFile.writeText(text) }
            } ?: runCatching { cacheFile.readText() }.getOrNull()
        } ?: return emptyList()

        val anchorRegex = GranthaDocumentParser.safeRegex(
            "<a[^>]+href=[\"']([^\"']+)[\"'][^>]*>(.*?)</a>",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ) ?: return emptyList()
        val items = mutableListOf<CatalogItem>()
        for (m in anchorRegex.findAll(html)) {
            val href = m.groupValues[1].trim()
            if (href.startsWith("#") || href.startsWith("mailto:") || href.startsWith("javascript:")) continue
            val isTextFile = href.endsWith(".html", true) || href.endsWith(".htm", true) ||
                href.endsWith(".txt", true) || href.endsWith(".xml", true)
            if (!isTextFile) continue
            val title = GranthaDocumentParser.parseHtmlToCleanText(m.groupValues[2]).trim()
            if (title.length < 3 || title.length > 140) continue
            val absUrl = when {
                href.startsWith("http://", true) || href.startsWith("https://", true) -> href
                href.startsWith("/") -> baseUrl.trimEnd('/') + href
                else -> baseUrl + href
            }
            items.add(CatalogItem(title = title, url = absUrl, source = source))
            if (items.size >= 4000) break
        }
        return items
    }

    private fun matchCatalogItems(
        catalog: List<CatalogItem>,
        parsed: GranthaTransliterator.ParsedQuery,
        categoryOverride: GranthaCategory?,
        lang: GranthaLanguage
    ): List<GranthaSearchResult> {
        val keywords = buildList {
            if (parsed.matchedEntry != null) add(parsed.matchedEntry.canonicalTitle.lowercase())
            addAll(parsed.searchVariants.map { it.lowercase() })
            if (categoryOverride != null && categoryOverride != GranthaCategory.ALL) {
                addAll(categoryOverride.searchTerms.map { it.lowercase() })
            }
        }.filter { it.length >= 4 }.distinct()

        if (keywords.isEmpty()) return emptyList()
        val matches = catalog.filter { item ->
            val t = item.title.lowercase()
            keywords.any { kw -> t.contains(kw) }
        }.take(10)

        return matches.map { item ->
            val (group, reason) = GranthaTransliterator.classifyResult(item.title, "", item.url, parsed)
            GranthaSearchResult(
                id = "${item.source.id}_${sha1Short(item.url)}",
                title = item.title,
                author = parsed.matchedEntry?.takeIf { group == GranthaMatchGroup.EXACT_BOOK }?.author.orEmpty(),
                source = item.source,
                matchGroup = group,
                matchReason = reason,
                language = lang,
                hasMeaning = false,
                isCommentary = group == GranthaMatchGroup.COMMENTARIES,
                remoteKey = item.url,
                sourceUrl = item.url,
                formatHint = if (item.url.endsWith(".txt", true)) "TXT" else "HTML",
                category = parsed.detectedCategory ?: categoryOverride ?: GranthaDocumentParser.inferCategory(item.title, "")
            )
        }
    }

    private data class FetchedBookText(
        val text: String,
        val formatHint: String,
        val usedRawFallback: Boolean = false
    )

    // ---- Fetch full readable text per source ----
    private fun fetchRawTextForResult(result: GranthaSearchResult): FetchedBookText {
        return when (result.source) {
            GranthaSource.WIKISOURCE_SA -> fetchWikisourcePage("sa.wikisource.org", result.remoteKey)
            GranthaSource.WIKISOURCE_TE -> fetchWikisourcePage("te.wikisource.org", result.remoteKey)
            GranthaSource.ARCHIVE_ORG -> fetchArchiveOrgText(result.remoteKey)
            GranthaSource.SANSKRIT_DOCS, GranthaSource.GRETIL -> {
                val raw = httpGetText(result.remoteKey, timeoutMs = 20_000)
                    ?: error("Could not download from ${result.source.displayName}.")
                if (result.remoteKey.endsWith(".txt", true)) {
                    val cleaned = GranthaDocumentParser.parsePlainTextSafe(raw)
                    FetchedBookText(cleaned.text, "TXT", cleaned.usedRawFallback)
                } else {
                    val cleaned = GranthaDocumentParser.parseHtmlToCleanTextSafe(raw)
                    FetchedBookText(cleaned.text, "HTML", cleaned.usedRawFallback)
                }
            }
            GranthaSource.LOCAL_IMPORT -> FetchedBookText("", "LOCAL")
        }
    }

    private fun fetchWikisourcePage(domain: String, pageTitle: String): FetchedBookText {
        val enc = URLEncoder.encode(pageTitle, "UTF-8")
        val apiUrl = "https://$domain/w/api.php?action=parse&page=$enc&prop=text&disablelimitreport=1&format=json"
        val body = httpGetText(apiUrl, timeoutMs = 18_000)
            ?: error("Could not fetch page from $domain.")
        val json = JSONObject(body)
        val html = json.optJSONObject("parse")?.optJSONObject("text")?.optString("*", "").orEmpty()
        if (html.isBlank()) {
            // Fallback to plain extract API
            val extUrl = "https://$domain/w/api.php?action=query&titles=$enc&prop=extracts&explaintext=1&format=json"
            val extBody = httpGetText(extUrl, timeoutMs = 15_000).orEmpty()
            val pages = JSONObject(extBody).optJSONObject("query")?.optJSONObject("pages")
            if (pages != null) {
                val firstKey = pages.keys().asSequence().firstOrNull()
                val extract = if (firstKey != null) pages.optJSONObject(firstKey)?.optString("extract", "").orEmpty() else ""
                if (extract.isNotBlank()) {
                    val cleaned = GranthaDocumentParser.parsePlainTextSafe(extract)
                    return FetchedBookText(cleaned.text, "TEXT", cleaned.usedRawFallback)
                }
            }
            return FetchedBookText("", "HTML")
        }
        val cleaned = GranthaDocumentParser.parseHtmlToCleanTextSafe(html)
        return FetchedBookText(cleaned.text, "HTML", cleaned.usedRawFallback)
    }

    private fun fetchArchiveOrgText(identifier: String): FetchedBookText {
        val metaBody = httpGetText("https://archive.org/metadata/$identifier", timeoutMs = 15_000)
            ?: error("Could not load file list from Archive.org.")
        val files = JSONObject(metaBody).optJSONArray("files")
            ?: error("No downloadable files found for this Archive.org item.")

        var djvuTxt: String? = null
        var anyTxt: String? = null
        var anyHtml: String? = null
        var anyPdf: String? = null

        for (i in 0 until files.length()) {
            val f = files.optJSONObject(i) ?: continue
            val name = f.optString("name", "")
            val lower = name.lowercase()
            if (lower.endsWith("_djvu.txt")) djvuTxt = name
            else if (lower.endsWith(".txt") && anyTxt == null && !lower.contains("meta")) anyTxt = name
            else if ((lower.endsWith(".html") || lower.endsWith(".htm")) && anyHtml == null) anyHtml = name
            else if (lower.endsWith(".pdf") && anyPdf == null) anyPdf = name
        }

        val chosen = djvuTxt ?: anyTxt ?: anyHtml ?: anyPdf
            ?: error("This Archive.org item has no TXT, HTML, or PDF file.")

        val encName = URLEncoder.encode(chosen, "UTF-8").replace("+", "%20")
        val downloadUrl = "https://archive.org/download/$identifier/$encName"

        return when {
            chosen.endsWith(".pdf", true) -> {
                val bytes = httpGetBytes(downloadUrl, timeoutMs = 25_000)
                    ?: error("Could not download PDF from Archive.org.")
                val text = GranthaDocumentParser.extractTextFromPdfBestEffort(bytes)
                if (text.isBlank()) {
                    error("This Archive.org PDF is scanned images without selectable text. Please try a Wikisource or Sanskrit Documents copy instead.")
                }
                val cleaned = GranthaDocumentParser.parsePlainTextSafe(text)
                FetchedBookText(cleaned.text, "PDF", cleaned.usedRawFallback)
            }
            chosen.endsWith(".html", true) || chosen.endsWith(".htm", true) -> {
                val raw = httpGetText(downloadUrl, timeoutMs = 22_000)
                    ?: error("Could not download HTML from Archive.org.")
                val cleaned = GranthaDocumentParser.parseHtmlToCleanTextSafe(raw)
                FetchedBookText(cleaned.text, "HTML", cleaned.usedRawFallback)
            }
            else -> {
                val raw = httpGetText(downloadUrl, timeoutMs = 22_000)
                    ?: error("Could not download text from Archive.org.")
                val cleaned = GranthaDocumentParser.parsePlainTextSafe(raw)
                FetchedBookText(cleaned.text, "TXT", cleaned.usedRawFallback)
            }
        }
    }

    private fun httpGetText(urlString: String, timeoutMs: Int = 12_000): String? {
        val bytes = httpGetBytes(urlString, timeoutMs) ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    private fun httpGetBytes(urlString: String, timeoutMs: Int = 12_000): ByteArray? {
        var current = urlString
        var redirects = 0
        while (redirects < 4) {
            val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("User-Agent", "MyScreenReader-Android/1.6 (Grantha Library accessibility reader)")
                setRequestProperty("Accept", "application/json,text/html,text/plain,*/*")
            }
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    current = loc
                    redirects++
                    continue
                }
                if (code !in 200..299) return null
                return conn.inputStream.use { input ->
                    val maxBytes = 6 * 1024 * 1024 // 6 MB safety cap for responsive mobile parsing
                    val buf = ByteArray(8192)
                    val out = java.io.ByteArrayOutputStream()
                    var read: Int
                    var total = 0
                    while (input.read(buf).also { read = it } != -1 && total < maxBytes) {
                        out.write(buf, 0, read)
                        total += read
                    }
                    out.toByteArray()
                }
            } finally {
                conn.disconnect()
            }
        }
        return null
    }

    private fun optArrayOrString(obj: JSONObject, key: String): String {
        val arr = obj.optJSONArray(key)
        if (arr != null) {
            val parts = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val v = arr.optString(i, "").trim()
                if (v.isNotBlank()) parts.add(v)
            }
            return parts.joinToString(", ")
        }
        return obj.optString(key, "").trim()
    }

    private fun sha1Short(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(input.toByteArray())
        return digest.take(5).joinToString("") { "%02x".format(it) }
    }
}
