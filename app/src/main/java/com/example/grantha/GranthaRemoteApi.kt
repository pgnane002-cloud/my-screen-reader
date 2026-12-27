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
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLDecoder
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

    private fun contentKindLabelFor(result: GranthaSearchResult): String {
        return when {
            result.isCommentary || result.matchGroup == GranthaMatchGroup.COMMENTARIES -> "Commentary"
            result.matchGroup == GranthaMatchGroup.EXACT_BOOK -> "Original text"
            else -> "Related book"
        }
    }

    private fun friendlySectionName(fullTitle: String, baseTitle: String): String {
        val cleaned = fullTitle.removePrefix("$baseTitle/").trim()
        return cleaned.ifBlank { fullTitle }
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
                val kindLabel = contentKindLabelFor(result)
                // Handle multi-page Wikisource books cleanly (Gita, Raghuvamsham, Siddhanta Kaumudi, Chandraloka, etc.)
                if (result.source == GranthaSource.WIKISOURCE_SA || result.source == GranthaSource.WIKISOURCE_TE) {
                    val domain = if (result.source == GranthaSource.WIKISOURCE_TE) "te.wikisource.org" else "sa.wikisource.org"
                    val indexPage = fetchWikisourcePageWithHtml(domain, result.remoteKey)
                    val subpages = discoverWikisourceSubpages(domain, result.remoteKey, indexPage.rawHtml)
                    if (subpages.size >= 2) {
                        val sectionTitles = subpages.map { friendlySectionName(it, result.remoteKey) }
                        if (subpages.size <= 4) {
                            val sections = mutableListOf<Pair<String, String>>()
                            val failed = mutableListOf<String>()
                            for ((idx, subTitle) in subpages.withIndex()) {
                                if (idx > 0) delay(150L)
                                val fetched = runCatching { fetchWikisourcePage(domain, subTitle) }.getOrNull()
                                if (fetched == null || fetched.text.isBlank()) {
                                    failed.add(sectionTitles[idx])
                                } else {
                                    sections.add(sectionTitles[idx] to fetched.text)
                                }
                            }
                            val parsed = GranthaDocumentParser.parseMultiSectionGrantha(sections, result.title, failed)
                            val previewShlokas = parsed.shlokas.take(3)
                            val completenessMsg = if (parsed.isComplete) {
                                "Complete book: ${parsed.shlokas.size} shlokas across ${subpages.size} sections in order."
                            } else {
                                parsed.warning.ifBlank { "${parsed.shlokas.size} shlokas found across ${subpages.size} sections, with warnings." }
                            }
                            val details = buildString {
                                append(result.title)
                                if (result.author.isNotBlank()) append(" • Author: ").append(result.author)
                                append("\nType: ").append(kindLabel)
                                append(" • Source: ").append(result.source.displayName)
                                append(" • Language: ").append(parsed.detectedLanguage.displayName)
                                if (parsed.hasMeaning) append(" • Includes meaning/commentary")
                                append("\nTotal: ${parsed.shlokas.size} shlokas across ${subpages.size} sections")
                            }
                            return@runCatching GranthaPreviewState.Ready(
                                result = result.copy(language = parsed.detectedLanguage, hasMeaning = parsed.hasMeaning),
                                detailsText = details,
                                previewShlokas = previewShlokas,
                                warning = parsed.warning,
                                totalSections = subpages.size,
                                totalShlokas = parsed.shlokas.size,
                                sectionTitles = sectionTitles,
                                isComplete = parsed.isComplete,
                                completenessMessage = completenessMsg,
                                contentKindLabel = kindLabel
                            )
                        } else {
                            // For large books (e.g., Gita 18 chapters, Raghuvamsham 19 sargas, Siddhanta Kaumudi 7 prakaranas),
                            // show exact ordered section count immediately and sample section 1 without rate-limiting.
                            delay(150L)
                            val firstSub = runCatching { fetchWikisourcePage(domain, subpages.first()) }.getOrNull()
                            val firstParsed = firstSub?.text?.takeIf { it.isNotBlank() }?.let {
                                runCatching { GranthaDocumentParser.parseIntoGrantha(it, sectionTitles.first()) }.getOrNull()
                            }
                            val firstCount = firstParsed?.shlokas?.size ?: 0
                            val previewShlokas = firstParsed?.shlokas?.take(3).orEmpty()
                            val lang = firstParsed?.detectedLanguage ?: result.language
                            val hasMeaning = firstParsed?.hasMeaning ?: result.hasMeaning
                            val completenessMsg = buildString {
                                append("${subpages.size} sections found in order. ")
                                if (firstCount > 0) {
                                    append("Preview shows first ${previewShlokas.size} shlokas from section 1 (${sectionTitles.first()}, $firstCount shlokas). ")
                                }
                                append("Download will fetch and combine all ${subpages.size} sections into one book.")
                            }
                            val warningMsg = if (firstSub == null || firstSub.text.isBlank()) {
                                "Section 1 could not be previewed right now, but Download will still try all ${subpages.size} sections."
                            } else {
                                firstParsed?.warning.orEmpty()
                            }
                            val details = buildString {
                                append(result.title)
                                if (result.author.isNotBlank()) append(" • Author: ").append(result.author)
                                append("\nType: ").append(kindLabel)
                                append(" • Source: ").append(result.source.displayName)
                                append(" • Language: ").append(lang.displayName)
                                if (hasMeaning) append(" • Includes meaning/commentary")
                                append("\nSections found: ${subpages.size} (download combines all in order)")
                                if (firstCount > 0) append("\nSection 1 count: $firstCount shlokas")
                            }
                            return@runCatching GranthaPreviewState.Ready(
                                result = result.copy(language = lang, hasMeaning = hasMeaning),
                                detailsText = details,
                                previewShlokas = previewShlokas,
                                warning = warningMsg,
                                totalSections = subpages.size,
                                totalShlokas = firstCount,
                                sectionTitles = sectionTitles,
                                isComplete = firstParsed?.isComplete ?: true,
                                completenessMessage = completenessMsg,
                                contentKindLabel = kindLabel
                            )
                        }
                    }

                    // Single-page Wikisource book
                    val cleanText = indexPage.text
                    if (cleanText.isBlank()) {
                        return@runCatching GranthaPreviewState.Error(
                            result,
                            "Preview failed, please try another source."
                        )
                    }
                    return@runCatching buildSinglePagePreview(
                        result = result,
                        cleanText = cleanText,
                        usedRawFallback = indexPage.usedRawFallback,
                        formatHint = indexPage.formatHint,
                        kindLabel = kindLabel,
                        totalVolumes = 1,
                        volumeTitles = emptyList()
                    )
                }

                // Multi-volume Archive.org discovery
                if (result.source == GranthaSource.ARCHIVE_ORG) {
                    val files = discoverArchiveOrgTextFiles(result.remoteKey)
                    if (files.size >= 2) {
                        val firstText = fetchArchiveSingleFile(result.remoteKey, files.first())
                        val firstParsed = runCatching {
                            GranthaDocumentParser.parseIntoGrantha(firstText.text, files.first())
                        }.getOrNull()
                        val firstCount = firstParsed?.shlokas?.size ?: 0
                        val previewShlokas = firstParsed?.shlokas?.take(3).orEmpty()
                        val lang = firstParsed?.detectedLanguage ?: result.language
                        val completenessMsg = "${files.size} text volume(s) found in order. Preview shows volume 1 ($firstCount items). Download will combine all ${files.size} volumes into one book."
                        val details = buildString {
                            append(result.title)
                            if (result.author.isNotBlank()) append(" • Author: ").append(result.author)
                            append("\nType: ").append(kindLabel)
                            append(" • Source: ").append(result.source.displayName)
                            append(" • Language: ").append(lang.displayName)
                            append("\nVolumes found: ${files.size} • Format: ${firstText.formatHint}")
                        }
                        return@runCatching GranthaPreviewState.Ready(
                            result = result.copy(language = lang, hasMeaning = firstParsed?.hasMeaning ?: result.hasMeaning),
                            detailsText = details,
                            previewShlokas = previewShlokas,
                            warning = firstParsed?.warning.orEmpty(),
                            totalSections = files.size,
                            totalShlokas = firstCount,
                            sectionTitles = files.map { it.substringBeforeLast('.') },
                            isComplete = firstParsed?.isComplete ?: true,
                            completenessMessage = completenessMsg,
                            contentKindLabel = kindLabel
                        )
                    }
                }

                val fetched = fetchRawTextForResult(result)
                val cleanText = fetched.text
                if (cleanText.isBlank()) {
                    return@runCatching GranthaPreviewState.Error(
                        result,
                        "Preview failed, please try another source."
                    )
                }
                buildSinglePagePreview(
                    result = result,
                    cleanText = cleanText,
                    usedRawFallback = fetched.usedRawFallback,
                    formatHint = fetched.formatHint,
                    kindLabel = kindLabel,
                    totalVolumes = 1,
                    volumeTitles = emptyList()
                )
            }.getOrElse { err ->
                GranthaPreviewState.Error(
                    result,
                    toFriendlyError(err, "Preview failed, please try another source.")
                )
            }
        }
    }

    private fun buildSinglePagePreview(
        result: GranthaSearchResult,
        cleanText: String,
        usedRawFallback: Boolean,
        formatHint: String,
        kindLabel: String,
        totalVolumes: Int,
        volumeTitles: List<String>
    ): GranthaPreviewState.Ready {
        val parsed = try {
            GranthaDocumentParser.parseIntoGrantha(cleanText, result.title)
        } catch (_: Throwable) {
            null
        }
        val usedFallback = usedRawFallback || parsed == null || parsed.shlokas.isEmpty()
        val previewShlokas = if (parsed != null && parsed.shlokas.isNotEmpty()) {
            parsed.shlokas.take(3)
        } else {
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
        val totalCount = parsed?.shlokas?.size ?: previewShlokas.size
        val sectionCount = (parsed?.chapters?.size ?: totalVolumes).coerceAtLeast(1)
        val sectionTitles = volumeTitles.ifEmpty {
            parsed?.chapters?.map { it.title }.orEmpty()
        }
        val isComplete = !usedFallback && (parsed?.isComplete ?: true)
        val warningMsg = when {
            usedFallback -> "Preview could not be cleaned, showing book as it is."
            parsed?.warning?.isNotBlank() == true -> parsed.warning
            else -> ""
        }
        val completenessMsg = when {
            usedFallback -> "Text could not be split into numbered shlokas. Download will still save the readable text."
            !isComplete && warningMsg.isNotBlank() -> "$totalCount shlokas found across $sectionCount section(s). Warning: $warningMsg"
            else -> "Exact count: $totalCount shlokas across $sectionCount section(s)."
        }
        val details = buildString {
            append(result.title)
            if (result.author.isNotBlank()) append(" • Author: ").append(result.author)
            append("\nType: ").append(kindLabel)
            append(" • Source: ").append(result.source.displayName)
            append(" • Language: ").append(detectedLang.displayName)
            if (hasMeaning) append(" • Includes meaning/commentary")
            append("\nTotal: $totalCount shlokas across $sectionCount section(s)")
            if (formatHint.isNotBlank()) append("\nFormat: ").append(formatHint)
        }
        return GranthaPreviewState.Ready(
            result = result.copy(language = detectedLang, hasMeaning = hasMeaning),
            detailsText = details,
            previewShlokas = previewShlokas,
            warning = warningMsg,
            totalSections = sectionCount,
            totalShlokas = totalCount,
            sectionTitles = sectionTitles,
            isComplete = isComplete,
            completenessMessage = completenessMsg,
            contentKindLabel = kindLabel
        )
    }

    suspend fun downloadBook(
        result: GranthaSearchResult,
        onProgress: (percent: Int, stage: String) -> Unit
    ): Result<GranthaBookContent> = withContext(Dispatchers.IO) {
        try {
            if (!hasInternetConnection()) {
                return@withContext Result.failure(IllegalStateException("No internet connection. Download cancelled."))
            }
            onProgress(5, "Checking all sections in ${result.source.displayName}...")

            // Path A: Multi-page Wikisource download (combines ALL subpages/chapters/sargas/prakaranas in exact order)
            if (result.source == GranthaSource.WIKISOURCE_SA || result.source == GranthaSource.WIKISOURCE_TE) {
                val domain = if (result.source == GranthaSource.WIKISOURCE_TE) "te.wikisource.org" else "sa.wikisource.org"
                val indexPage = fetchWikisourcePageWithHtml(domain, result.remoteKey)
                val subpages = discoverWikisourceSubpages(domain, result.remoteKey, indexPage.rawHtml)
                if (subpages.size >= 2) {
                    val sections = mutableListOf<Pair<String, String>>()
                    val failedSections = mutableListOf<String>()
                    var shlokasSoFar = 0
                    for ((idx, subTitle) in subpages.withIndex()) {
                        val friendlyName = friendlySectionName(subTitle, result.remoteKey)
                        val pct = 10 + ((idx * 80) / subpages.size)
                        onProgress(pct, "Section ${idx + 1} of ${subpages.size}: $friendlyName ($shlokasSoFar shlokas so far)")
                        if (idx > 0) delay(150L)
                        val fetched = runCatching { fetchWikisourcePage(domain, subTitle) }.getOrNull()
                        if (fetched == null || fetched.text.isBlank()) {
                            failedSections.add(friendlyName)
                        } else {
                            sections.add(friendlyName to fetched.text)
                            val quickCount = runCatching {
                                GranthaDocumentParser.parseIntoGrantha(fetched.text, friendlyName).shlokas.size
                            }.getOrDefault(0)
                            shlokasSoFar += quickCount
                        }
                    }
                    onProgress(92, "Combining all sections and checking verse numbering...")
                    val parsed = GranthaDocumentParser.parseMultiSectionGrantha(sections, result.title, failedSections)
                    if (parsed.shlokas.isEmpty()) {
                        return@withContext Result.failure(
                            IllegalStateException("Could not download readable verses from the sections of ${result.title}. Please try another source.")
                        )
                    }
                    val bookId = "bk_${result.source.id}_${sha1Short(result.remoteKey)}"
                    val meta = GranthaBookMeta(
                        id = bookId,
                        title = result.title,
                        author = result.author.ifBlank { "Unknown" },
                        sourceId = result.source.id,
                        sourceUrl = result.sourceUrl,
                        languageId = parsed.detectedLanguage.id,
                        hasMeaning = parsed.hasMeaning || result.hasMeaning,
                        isCommentary = result.isCommentary,
                        categoryId = result.category.id.takeIf { it != GranthaCategory.ALL.id }
                            ?: GranthaDocumentParser.inferCategory(result.title, parsed.shlokas.first().text).id,
                        totalShlokas = parsed.shlokas.size,
                        totalChapters = parsed.chapters.size,
                        fileFormat = "HTML",
                        isComplete = parsed.isComplete,
                        completenessWarning = parsed.warning
                    )
                    onProgress(100, "Download complete! ${parsed.shlokas.size} shlokas across ${parsed.chapters.size} sections.")
                    return@withContext Result.success(
                        GranthaBookContent(meta = meta, chapters = parsed.chapters, shlokas = parsed.shlokas)
                    )
                }
                // Single-page Wikisource fallback uses the index HTML we already fetched
                val cleanText = indexPage.text
                if (cleanText.isBlank()) {
                    return@withContext Result.failure(
                        IllegalStateException("No readable text could be downloaded from ${result.source.displayName}. Please try another source.")
                    )
                }
                return@withContext finalizeSingleTextDownload(result, cleanText, "HTML", onProgress)
            }

            // Path B: Multi-volume Archive.org download (combines ALL _djvu.txt / .txt volumes in natural order)
            if (result.source == GranthaSource.ARCHIVE_ORG) {
                val textFiles = discoverArchiveOrgTextFiles(result.remoteKey)
                if (textFiles.size >= 2) {
                    val sections = mutableListOf<Pair<String, String>>()
                    val failedSections = mutableListOf<String>()
                    var itemsSoFar = 0
                    for ((idx, fileName) in textFiles.withIndex()) {
                        val label = fileName.substringBeforeLast('.')
                        val pct = 10 + ((idx * 80) / textFiles.size)
                        onProgress(pct, "Volume ${idx + 1} of ${textFiles.size}: $label ($itemsSoFar items so far)")
                        val fetched = runCatching { fetchArchiveSingleFile(result.remoteKey, fileName) }.getOrNull()
                        if (fetched == null || fetched.text.isBlank()) {
                            failedSections.add(label)
                        } else {
                            sections.add(label to fetched.text)
                            itemsSoFar += runCatching {
                                GranthaDocumentParser.parseIntoGrantha(fetched.text, label).shlokas.size
                            }.getOrDefault(0)
                        }
                    }
                    onProgress(92, "Combining all volumes and checking verse numbering...")
                    val parsed = GranthaDocumentParser.parseMultiSectionGrantha(sections, result.title, failedSections)
                    if (parsed.shlokas.isEmpty()) {
                        return@withContext Result.failure(
                            IllegalStateException("No readable text could be combined from Archive.org volumes. Please try another source.")
                        )
                    }
                    val bookId = "bk_${result.source.id}_${sha1Short(result.remoteKey)}"
                    val meta = GranthaBookMeta(
                        id = bookId,
                        title = result.title,
                        author = result.author.ifBlank { "Unknown" },
                        sourceId = result.source.id,
                        sourceUrl = result.sourceUrl,
                        languageId = parsed.detectedLanguage.id,
                        hasMeaning = parsed.hasMeaning || result.hasMeaning,
                        isCommentary = result.isCommentary,
                        categoryId = result.category.id.takeIf { it != GranthaCategory.ALL.id }
                            ?: GranthaDocumentParser.inferCategory(result.title, parsed.shlokas.first().text).id,
                        totalShlokas = parsed.shlokas.size,
                        totalChapters = parsed.chapters.size,
                        fileFormat = "TXT",
                        isComplete = parsed.isComplete,
                        completenessWarning = parsed.warning
                    )
                    onProgress(100, "Download complete! ${parsed.shlokas.size} items across ${parsed.chapters.size} sections.")
                    return@withContext Result.success(
                        GranthaBookContent(meta = meta, chapters = parsed.chapters, shlokas = parsed.shlokas)
                    )
                }
            }

            // Path C: Single-page / single-file download (Archive.org single, Sanskrit Documents, GRETIL)
            onProgress(25, "Connecting to ${result.source.displayName}...")
            val fetched = fetchRawTextForResult(result)
            val cleanText = fetched.text
            if (cleanText.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("No readable text could be downloaded from ${result.source.displayName}. Please try another source.")
                )
            }
            finalizeSingleTextDownload(result, cleanText, fetched.formatHint.ifBlank { "TEXT" }, onProgress)
        } catch (err: Throwable) {
            Result.failure(
                IllegalStateException(toFriendlyError(err, "Download failed, please try another source."))
            )
        }
    }

    private fun finalizeSingleTextDownload(
        result: GranthaSearchResult,
        cleanText: String,
        formatHint: String,
        onProgress: (percent: Int, stage: String) -> Unit
    ): Result<GranthaBookContent> {
        onProgress(55, "Cleaning HTML, tags, and formatting...")
        val parsed = try {
            GranthaDocumentParser.parseIntoGrantha(cleanText, result.title)
        } catch (_: Throwable) {
            null
        }
        val finalShlokas = if (parsed != null && parsed.shlokas.isNotEmpty()) {
            parsed.shlokas
        } else {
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
            return Result.failure(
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
        onProgress(80, "Splitting into chapters and shlokas...")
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
            fileFormat = formatHint,
            isComplete = parsed?.isComplete ?: false,
            completenessWarning = parsed?.warning.orEmpty()
        )
        onProgress(100, "Download complete! ${finalShlokas.size} shlokas across ${finalChapters.size} section(s).")
        return Result.success(
            GranthaBookContent(
                meta = meta,
                chapters = finalChapters,
                shlokas = finalShlokas
            )
        )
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
        val usedRawFallback: Boolean = false,
        val rawHtml: String = ""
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

    private fun fetchWikisourcePageWithHtml(domain: String, pageTitle: String): FetchedBookText {
        val enc = URLEncoder.encode(pageTitle, "UTF-8")
        val apiUrl = "https://$domain/w/api.php?action=parse&page=$enc&prop=text&disablelimitreport=1&format=json"
        val body = httpGetText(apiUrl, timeoutMs = 18_000)
            ?: error("Could not fetch page from $domain.")
        val json = JSONObject(body)
        val html = json.optJSONObject("parse")?.optJSONObject("text")?.optString("*", "").orEmpty()
        if (html.isBlank()) {
            val extUrl = "https://$domain/w/api.php?action=query&titles=$enc&prop=extracts&explaintext=1&format=json"
            val extBody = httpGetText(extUrl, timeoutMs = 15_000).orEmpty()
            val pages = JSONObject(extBody).optJSONObject("query")?.optJSONObject("pages")
            if (pages != null) {
                val firstKey = pages.keys().asSequence().firstOrNull()
                val extract = if (firstKey != null) pages.optJSONObject(firstKey)?.optString("extract", "").orEmpty() else ""
                if (extract.isNotBlank()) {
                    val cleaned = GranthaDocumentParser.parsePlainTextSafe(extract)
                    return FetchedBookText(cleaned.text, "TEXT", cleaned.usedRawFallback, "")
                }
            }
            return FetchedBookText("", "HTML", false, "")
        }
        val cleaned = GranthaDocumentParser.parseHtmlToCleanTextSafe(html)
        return FetchedBookText(cleaned.text, "HTML", cleaned.usedRawFallback, html)
    }

    private fun fetchWikisourcePage(domain: String, pageTitle: String): FetchedBookText {
        return fetchWikisourcePageWithHtml(domain, pageTitle)
    }

    /**
     * Discovers all child subpages of a Wikisource index page in exact DOM reading order.
     * Falls back to prop=links and finally allpages prefix query when the index HTML has no child links.
     */
    fun discoverWikisourceSubpages(domain: String, pageTitle: String, indexHtml: String): List<String> {
        val baseClean = pageTitle.trim().trimEnd('/')
        if (baseClean.isBlank()) return emptyList()
        val prefixSlash = "$baseClean/"

        // 1) Parse child <a href="/wiki/..."> links in exact reading order from the index page HTML
        val ordered = LinkedHashSet<String>()
        if (indexHtml.isNotBlank()) {
            val linkRegex = GranthaDocumentParser.safeRegex(
                "<a([^>]+)>",
                setOf(RegexOption.IGNORE_CASE)
            )
            val hrefRegex = GranthaDocumentParser.safeRegex(
                "href=[\"']/wiki/([^\"'#]+)[\"']",
                setOf(RegexOption.IGNORE_CASE)
            )
            if (linkRegex != null && hrefRegex != null) {
                runCatching {
                    for (m in linkRegex.findAll(indexHtml)) {
                        val attrs = m.groupValues[1]
                        if (attrs.contains("class=\"new\"", ignoreCase = true) ||
                            attrs.contains("class='new'", ignoreCase = true)
                        ) continue
                        val hrefMatch = hrefRegex.find(attrs) ?: continue
                        val decoded = runCatching {
                            URLDecoder.decode(hrefMatch.groupValues[1], "UTF-8").replace('_', ' ')
                        }.getOrDefault("")
                        if (decoded.startsWith(prefixSlash) && !decoded.contains(":")) {
                            ordered.add(decoded)
                        }
                    }
                }
            }
        }
        if (ordered.isNotEmpty()) return ordered.toList()

        // 2) Fallback: MediaWiki prop=links API
        val enc = URLEncoder.encode(baseClean, "UTF-8")
        val linksUrl = "https://$domain/w/api.php?action=query&titles=$enc&prop=links&pllimit=max&plnamespace=0&format=json"
        val linksBody = runCatching { httpGetText(linksUrl, timeoutMs = 12_000) }.getOrNull()
        if (!linksBody.isNullOrBlank()) {
            runCatching {
                val pages = JSONObject(linksBody).optJSONObject("query")?.optJSONObject("pages")
                val firstKey = pages?.keys()?.asSequence()?.firstOrNull()
                val arr = if (firstKey != null) pages.optJSONObject(firstKey)?.optJSONArray("links") else null
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i)?.optString("title", "").orEmpty().trim()
                        if (t.startsWith(prefixSlash)) ordered.add(t)
                    }
                }
            }
        }
        if (ordered.isNotEmpty()) return ordered.toList()

        // 3) Fallback: allpages prefix API
        val encPrefix = URLEncoder.encode(prefixSlash, "UTF-8")
        val apUrl = "https://$domain/w/api.php?action=query&list=allpages&apprefix=$encPrefix&aplimit=200&format=json"
        val apBody = runCatching { httpGetText(apUrl, timeoutMs = 12_000) }.getOrNull()
        if (!apBody.isNullOrBlank()) {
            runCatching {
                val arr = JSONObject(apBody).optJSONObject("query")?.optJSONArray("allpages")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i)?.optString("title", "").orEmpty().trim()
                        if (t.startsWith(prefixSlash)) ordered.add(t)
                    }
                }
            }
        }
        return ordered.toList()
    }

    private fun discoverArchiveOrgTextFiles(identifier: String): List<String> {
        val metaBody = httpGetText("https://archive.org/metadata/$identifier", timeoutMs = 15_000) ?: return emptyList()
        val files = runCatching { JSONObject(metaBody).optJSONArray("files") }.getOrNull() ?: return emptyList()
        val djvuFiles = mutableListOf<String>()
        val plainTxtFiles = mutableListOf<String>()

        for (i in 0 until files.length()) {
            val name = files.optJSONObject(i)?.optString("name", "").orEmpty().trim()
            val lower = name.lowercase()
            if (lower.contains("meta") || lower.contains("files") || lower.contains("scandata")) continue
            if (lower.endsWith("_djvu.txt")) {
                djvuFiles.add(name)
            } else if (lower.endsWith(".txt")) {
                plainTxtFiles.add(name)
            }
        }
        val chosen = if (djvuFiles.isNotEmpty()) djvuFiles else plainTxtFiles
        return chosen.sortedWith(naturalFileComparator)
    }

    private val naturalFileComparator = Comparator<String> { a, b ->
        val numRx = GranthaDocumentParser.safeRegex("\\d+")
        if (numRx == null) return@Comparator a.compareTo(b, ignoreCase = true)
        val aNums = runCatching { numRx.findAll(a).mapNotNull { it.value.toLongOrNull() }.toList() }.getOrDefault(emptyList())
        val bNums = runCatching { numRx.findAll(b).mapNotNull { it.value.toLongOrNull() }.toList() }.getOrDefault(emptyList())
        val common = minOf(aNums.size, bNums.size)
        for (i in 0 until common) {
            val cmp = aNums[i].compareTo(bNums[i])
            if (cmp != 0) return@Comparator cmp
        }
        a.compareTo(b, ignoreCase = true)
    }

    private fun fetchArchiveSingleFile(identifier: String, chosen: String): FetchedBookText {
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

    private fun fetchArchiveOrgText(identifier: String): FetchedBookText {
        val metaBody = httpGetText("https://archive.org/metadata/$identifier", timeoutMs = 15_000)
            ?: error("Could not load file list from Archive.org.")
        val files = JSONObject(metaBody).optJSONArray("files")
            ?: error("No downloadable files found for this Archive.org item.")

        val textFiles = discoverArchiveOrgTextFiles(identifier)
        var anyHtml: String? = null
        var anyPdf: String? = null

        for (i in 0 until files.length()) {
            val f = files.optJSONObject(i) ?: continue
            val name = f.optString("name", "")
            val lower = name.lowercase()
            if ((lower.endsWith(".html") || lower.endsWith(".htm")) && anyHtml == null) anyHtml = name
            else if (lower.endsWith(".pdf") && anyPdf == null) anyPdf = name
        }

        val chosen = textFiles.firstOrNull() ?: anyHtml ?: anyPdf
            ?: error("This Archive.org item has no TXT, HTML, or PDF file.")

        return fetchArchiveSingleFile(identifier, chosen)
    }

    private fun httpGetText(urlString: String, timeoutMs: Int = 12_000): String? {
        val bytes = httpGetBytes(urlString, timeoutMs) ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    private fun httpGetBytes(urlString: String, timeoutMs: Int = 12_000): ByteArray? {
        var current = urlString
        var redirects = 0
        var rateLimitRetried = false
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
                if ((code == 429 || code == 503) && !rateLimitRetried) {
                    rateLimitRetried = true
                    runCatching { Thread.sleep(1200L) }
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
