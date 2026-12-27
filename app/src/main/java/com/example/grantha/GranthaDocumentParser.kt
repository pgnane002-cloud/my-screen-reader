package com.example.grantha

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.GranthaBookContent
import com.example.data.model.GranthaBookMeta
import com.example.data.model.GranthaCategory
import com.example.data.model.GranthaChapter
import com.example.data.model.GranthaLanguage
import com.example.data.model.GranthaShloka
import com.example.data.model.GranthaSource
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.UUID
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream

/**
 * Cleans real downloaded HTML/Wikisource/TXT/PDF/DOCX files and splits them into
 * chapters (sarga/mayukha/prakarana/adhyaya) and shlokas/namams.
 * NEVER invents shlokas or meanings — meaning is attached ONLY if present in the source file.
 */
object GranthaDocumentParser {

    data class ParseOutcome(
        val chapters: List<GranthaChapter>,
        val shlokas: List<GranthaShloka>,
        val detectedLanguage: GranthaLanguage,
        val hasMeaning: Boolean,
        val warning: String = "",
        val isComplete: Boolean = true,
        val missingNotes: List<String> = emptyList()
    )

    data class CleanTextResult(
        val text: String,
        val usedRawFallback: Boolean = false
    )

    private val dotAll = setOf(RegexOption.DOT_MATCHES_ALL)
    private val ignoreCaseDotAll = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    private val ignoreCase = setOf(RegexOption.IGNORE_CASE)

    /**
     * Compiles a regex safely so an unexpected ICU/JVM pattern error can never crash preview or download.
     */
    fun safeRegex(pattern: String, options: Set<RegexOption> = emptySet()): Regex? {
        return try {
            Regex(pattern, options)
        } catch (_: Throwable) {
            null
        }
    }

    private fun String.safeReplace(regex: Regex?, replacement: String): String {
        if (regex == null) return this
        return try {
            regex.replace(this, replacement)
        } catch (_: Throwable) {
            this
        }
    }

    private fun String.safeReplaceLambda(regex: Regex?, transform: (MatchResult) -> CharSequence): String {
        if (regex == null) return this
        return try {
            regex.replace(this, transform)
        } catch (_: Throwable) {
            this
        }
    }

    // Precompiled Android-ICU-safe regexes (every {, }, [, ], (, ) properly escaped)
    private val htmlNoiseBlockRegex = safeRegex(
        "<(script|style|noscript|iframe|svg|nav|footer|header|form|button)[^>]*>.*?</\\1>",
        ignoreCaseDotAll
    )
    private val htmlNoiseDivRegex = safeRegex(
        "<div[^>]*class=\"[^\"]*(mw-editsection|toc|navbox|metadata|catlinks|printfooter|noprint|infobox|sidebar|reflist|references|advertisement|ad-)[^\"]*\"[^>]*>.*?</div>",
        ignoreCaseDotAll
    )
    private val htmlNoiseSpanRegex = safeRegex(
        "<span[^>]*class=\"[^\"]*(mw-editsection|reference|sup)[^\"]*\"[^>]*>.*?</span>",
        ignoreCaseDotAll
    )
    private val htmlNoiseTableRegex = safeRegex(
        "<table[^>]*class=\"[^\"]*(navbox|metadata|infobox|toc|ambox)[^\"]*\"[^>]*>.*?</table>",
        ignoreCaseDotAll
    )
    private val htmlBrRegex = safeRegex("<br\\s*/?>", ignoreCase)
    private val htmlBlockEndRegex = safeRegex("</(p|div|li|tr|h1|h2|h3|h4|h5|h6|blockquote|pre|dd|dt)>", ignoreCase)
    private val htmlHeadingStartRegex = safeRegex("<h[1-6][^>]*>", ignoreCase)
    private val htmlTagRegex = safeRegex("<[^>]+>")

    private val wikiTemplateRegex = safeRegex("\\{\\{[^{}]*\\}\\}", dotAll)
    private val wikiCategoryRegex = safeRegex("\\[\\[Category:[^\\]]*\\]\\]", ignoreCase)
    private val wikiPipedLinkRegex = safeRegex("\\[\\[[^\\]|]*\\|([^\\]]*)\\]\\]")
    private val wikiLinkRegex = safeRegex("\\[\\[([^\\]]*)\\]\\]")
    private val wikiHeadingRegex = safeRegex("={2,}\\s*([^=]+?)\\s*={2,}")
    private val wikiEditTagRegex = safeRegex("\\[edit\\]", ignoreCase)

    private val pdfNoiseCharRegex = safeRegex("[^\\p{L}\\p{N}\\p{M}\\p{P}\\s]")
    private val multiSpaceRegex = safeRegex("\\s{2,}")
    private val pdfParenRegex = safeRegex("\\(([^()\\\\]*(?:\\\\.[^()\\\\]*)*)\\)")
    private val dandaSplitRegex = safeRegex("[।|]+")
    private val whitespaceSplitRegex = safeRegex("\\s+")
    private val numberedShlokaRegex = safeRegex("^([0-9०-९౦-౯]{1,4})[.)\\s]+\\S")
    private val leadingNumberExtractRegex = safeRegex("^([0-9०-९౦-౯]+(?:\\.[0-9०-९౦-౯]+)?)[.)।\\s]")
    private val shlokaEndNumberRegex = safeRegex("॥\\s*([0-9०-९౦-౯]+(?:[.-][0-9०-९౦-౯]+)?)\\s*॥")
    private val hexEntityRegex = safeRegex("&#x([0-9a-fA-F]+);")
    private val decEntityRegex = safeRegex("&#([0-9]+);")
    private val twoOrMoreSpacesRegex = safeRegex(" {2,}")

    fun parseHtmlToCleanTextSafe(rawHtml: String): CleanTextResult {
        return try {
            CleanTextResult(text = parseHtmlToCleanTextInternal(rawHtml), usedRawFallback = false)
        } catch (_: Throwable) {
            CleanTextResult(text = rawHtml.take(250_000).trim(), usedRawFallback = true)
        }
    }

    fun parsePlainTextSafe(rawText: String): CleanTextResult {
        return try {
            CleanTextResult(text = parsePlainTextInternal(rawText), usedRawFallback = false)
        } catch (_: Throwable) {
            CleanTextResult(text = rawText.take(250_000).trim(), usedRawFallback = true)
        }
    }

    fun parseHtmlToCleanText(rawHtml: String): String = parseHtmlToCleanTextSafe(rawHtml).text

    fun parsePlainText(rawText: String): String = parsePlainTextSafe(rawText).text

    private fun parseHtmlToCleanTextInternal(rawHtml: String): String {
        var text = rawHtml
            .safeReplace(htmlNoiseBlockRegex, "\n")
            .safeReplace(htmlNoiseDivRegex, "\n")
            .safeReplace(htmlNoiseSpanRegex, "")
            .safeReplace(htmlNoiseTableRegex, "\n")
            .safeReplace(htmlBrRegex, "\n")
            .safeReplace(htmlBlockEndRegex, "\n")
            .safeReplace(htmlHeadingStartRegex, "\n## ")
            .safeReplace(htmlTagRegex, " ")

        text = decodeHtmlEntities(text)
        return normalizeWhitespace(text)
    }

    private fun parsePlainTextInternal(rawText: String): String {
        var cleaned = stripDoubleBraceTemplates(rawText)
            .safeReplace(wikiTemplateRegex, "")
            .safeReplace(wikiCategoryRegex, "")
            .safeReplace(wikiPipedLinkRegex, "$1")
            .safeReplace(wikiLinkRegex, "$1")
            .safeReplace(wikiHeadingRegex, "\n## $1\n")
            .safeReplace(wikiEditTagRegex, "")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
        cleaned = decodeHtmlEntities(cleaned)
        return normalizeWhitespace(cleaned)
    }

    /**
     * Removes nested {{ ... }} wiki templates in linear O(n) time without relying on regex backtracking.
     */
    private fun stripDoubleBraceTemplates(input: String): String {
        if (!input.contains("{{")) return input
        val out = StringBuilder(input.length)
        var i = 0
        var depth = 0
        while (i < input.length) {
            if (i + 1 < input.length && input[i] == '{' && input[i + 1] == '{') {
                depth++
                i += 2
            } else if (depth > 0 && i + 1 < input.length && input[i] == '}' && input[i + 1] == '}') {
                depth--
                i += 2
            } else {
                if (depth == 0) out.append(input[i])
                i++
            }
        }
        // If input had an unclosed {{ (e.g. accidental OCR text in Archive.org), return original text safely
        return if (depth > 0) input else out.toString()
    }

    fun parseIntoGrantha(
        cleanText: String,
        fallbackTitle: String
    ): ParseOutcome {
        val rawLines = cleanText.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !isBoilerplateNoiseLine(it) }

        if (rawLines.isEmpty()) {
            return ParseOutcome(
                chapters = emptyList(),
                shlokas = emptyList(),
                detectedLanguage = GranthaLanguage.UNKNOWN,
                hasMeaning = false,
                warning = "No readable text found in this document."
            )
        }

        val chapters = mutableListOf<GranthaChapter>()
        val shlokas = mutableListOf<GranthaShloka>()

        var currentChapterTitle = fallbackTitle.ifBlank { "Main Text" }
        var currentChapterIndex = 0
        var chapterStartShlokaIdx = 0

        val isNamavaliBook = rawLines.count { isNamamLine(it) } >= 5

        val currentVerseLines = mutableListOf<String>()
        val currentMeaningLines = mutableListOf<String>()
        var readingMeaning = false
        var attachingToLastShloka = false
        var anyMeaningFound = false

        fun flushMeaningToLastShloka() {
            val meaningBody = currentMeaningLines.joinToString("\n").trim()
            if (meaningBody.isNotBlank() && shlokas.isNotEmpty()) {
                anyMeaningFound = true
                val lastIdx = shlokas.lastIndex
                val prev = shlokas[lastIdx]
                val merged = if (prev.meaning.isBlank()) meaningBody else "${prev.meaning}\n$meaningBody"
                shlokas[lastIdx] = prev.copy(meaning = merged)
            }
            currentMeaningLines.clear()
            readingMeaning = false
            attachingToLastShloka = false
        }

        fun flushShloka() {
            if (attachingToLastShloka) {
                flushMeaningToLastShloka()
                return
            }
            val verseBody = currentVerseLines.joinToString("\n").trim()
            if (verseBody.isBlank()) {
                currentVerseLines.clear()
                currentMeaningLines.clear()
                readingMeaning = false
                return
            }
            val meaningBody = currentMeaningLines.joinToString("\n").trim()
            if (meaningBody.isNotBlank()) anyMeaningFound = true
            val number = shlokas.size + 1
            val origNum = extractOriginalShlokaNumber(verseBody)
            val labelPrefix = if (isNamavaliBook && isNamamLine(verseBody)) "Namam" else "Shloka"
            val labelNum = origNum.ifBlank { number.toString() }
            val padas = extractPadas(verseBody)

            shlokas.add(
                GranthaShloka(
                    number = number,
                    label = "$labelPrefix $labelNum",
                    chapterIndex = currentChapterIndex,
                    chapterTitle = currentChapterTitle,
                    text = verseBody,
                    padas = padas,
                    meaning = meaningBody,
                    originalNumber = origNum
                )
            )
            currentVerseLines.clear()
            currentMeaningLines.clear()
            readingMeaning = false
            attachingToLastShloka = false
        }

        fun startChapter(newTitle: String) {
            flushShloka()
            if (shlokas.size > chapterStartShlokaIdx) {
                chapters.add(
                    GranthaChapter(
                        index = currentChapterIndex,
                        title = currentChapterTitle,
                        startShlokaIndex = chapterStartShlokaIdx,
                        shlokaCount = shlokas.size - chapterStartShlokaIdx
                    )
                )
                currentChapterIndex++
                chapterStartShlokaIdx = shlokas.size
            }
            currentChapterTitle = newTitle.removePrefix("##").trim().ifBlank { currentChapterTitle }
        }

        for (line in rawLines) {
            val strippedHeading = line.removePrefix("##").trim()
            if (isChapterHeading(line, strippedHeading)) {
                startChapter(strippedHeading)
                continue
            }

            if (isMeaningMarkerLine(line)) {
                if (readingMeaning && attachingToLastShloka) {
                    flushMeaningToLastShloka()
                }
                readingMeaning = true
                attachingToLastShloka = currentVerseLines.isEmpty() && shlokas.isNotEmpty()
                val cleanedMeaning = stripMeaningPrefix(line)
                if (cleanedMeaning.isNotBlank()) {
                    currentMeaningLines.add(cleanedMeaning)
                }
                continue
            }

            if (isNamavaliBook && isNamamLine(line)) {
                flushShloka()
                currentVerseLines.add(line)
                flushShloka()
                continue
            }

            if (readingMeaning) {
                // If a brand new numbered shloka appears, start a new shloka
                if (startsNewNumberedShloka(line) && (currentVerseLines.isNotEmpty() || attachingToLastShloka)) {
                    flushShloka()
                    currentVerseLines.add(line)
                    if (endsShloka(line)) flushShloka()
                } else {
                    currentMeaningLines.add(line)
                    if (currentMeaningLines.size >= 8) {
                        flushShloka()
                    }
                }
                continue
            }

            // Detect inline meaning after verse end if line has clear delimiter
            if (startsNewNumberedShloka(line) && currentVerseLines.isNotEmpty()) {
                flushShloka()
            }

            currentVerseLines.add(line)

            if (endsShloka(line) || currentVerseLines.size >= 4) {
                // Keep short 2-line shlokas together unless explicitly ended with double danda / verse number
                if (endsShloka(line) || currentVerseLines.size >= 5) {
                    flushShloka()
                }
            }
        }
        flushShloka()

        if (shlokas.size > chapterStartShlokaIdx) {
            chapters.add(
                GranthaChapter(
                    index = currentChapterIndex,
                    title = currentChapterTitle,
                    startShlokaIndex = chapterStartShlokaIdx,
                    shlokaCount = shlokas.size - chapterStartShlokaIdx
                )
            )
        }

        val sample = shlokas.take(15).joinToString(" ") { it.text + " " + it.meaning }
        val hasTe = GranthaTransliterator.containsTelugu(sample)
        val hasDeva = GranthaTransliterator.containsDevanagari(sample)
        val detectedLang = when {
            hasTe && hasDeva -> GranthaLanguage.BILINGUAL
            hasTe -> GranthaLanguage.TELUGU
            hasDeva -> GranthaLanguage.SANSKRIT
            else -> GranthaLanguage.SANSKRIT
        }

        val missingNotes = chapters.flatMap { ch ->
            val slice = shlokas.subList(
                ch.startShlokaIndex.coerceIn(0, shlokas.size),
                (ch.startShlokaIndex + ch.shlokaCount).coerceIn(0, shlokas.size)
            )
            checkNumberingGaps(ch.title, slice)
        }
        val warningMsg = if (missingNotes.isNotEmpty()) {
            "Some verses may be missing in source: ${missingNotes.take(3).joinToString("; ")}."
        } else {
            ""
        }

        return ParseOutcome(
            chapters = chapters,
            shlokas = shlokas,
            detectedLanguage = detectedLang,
            hasMeaning = anyMeaningFound,
            warning = warningMsg,
            isComplete = missingNotes.isEmpty(),
            missingNotes = missingNotes
        )
    }

    /**
     * Combines multiple ordered subpages/chapters/volumes into ONE complete book,
     * preserving original verse numbers, reporting any missing gaps or failed sections honestly,
     * and NEVER inventing a shloka.
     */
    fun parseMultiSectionGrantha(
        sections: List<Pair<String, String>>,
        bookTitle: String,
        failedSections: List<String> = emptyList()
    ): ParseOutcome {
        val combinedChapters = mutableListOf<GranthaChapter>()
        val combinedShlokas = mutableListOf<GranthaShloka>()
        val allMissingNotes = mutableListOf<String>()
        var anyMeaning = false
        var hasTe = false
        var hasDeva = false

        for ((rawSectionTitle, sectionText) in sections) {
            val sectionTitle = rawSectionTitle.trim().ifBlank { bookTitle.ifBlank { "Section ${combinedChapters.size + 1}" } }
            val trimmed = sectionText.trim()
            if (trimmed.isBlank()) {
                allMissingNotes.add("$sectionTitle: empty text in source")
                continue
            }
            val parsed = parseIntoGrantha(trimmed, sectionTitle)
            if (parsed.shlokas.isEmpty()) {
                allMissingNotes.add("$sectionTitle: no readable verses found")
                continue
            }
            if (parsed.hasMeaning) anyMeaning = true
            when (parsed.detectedLanguage) {
                GranthaLanguage.BILINGUAL -> {
                    hasTe = true
                    hasDeva = true
                }
                GranthaLanguage.TELUGU -> hasTe = true
                GranthaLanguage.SANSKRIT -> hasDeva = true
                GranthaLanguage.UNKNOWN -> Unit
            }

            val baseChapterIdx = combinedChapters.size
            if (parsed.chapters.size <= 1) {
                val startIdx = combinedShlokas.size
                parsed.shlokas.forEach { s ->
                    combinedShlokas.add(
                        s.copy(
                            number = combinedShlokas.size + 1,
                            chapterIndex = baseChapterIdx,
                            chapterTitle = sectionTitle
                        )
                    )
                }
                combinedChapters.add(
                    GranthaChapter(
                        index = baseChapterIdx,
                        title = sectionTitle,
                        startShlokaIndex = startIdx,
                        shlokaCount = combinedShlokas.size - startIdx
                    )
                )
            } else {
                val baseShlokaIdx = combinedShlokas.size
                parsed.chapters.forEachIndexed { localIdx, ch ->
                    val globalChIdx = baseChapterIdx + localIdx
                    combinedChapters.add(
                        ch.copy(
                            index = globalChIdx,
                            title = if (ch.title.equals(sectionTitle, ignoreCase = true)) sectionTitle else "$sectionTitle — ${ch.title}",
                            startShlokaIndex = baseShlokaIdx + ch.startShlokaIndex
                        )
                    )
                }
                parsed.shlokas.forEach { s ->
                    val mappedChapterIdx = (baseChapterIdx + s.chapterIndex).coerceIn(0, combinedChapters.lastIndex)
                    combinedShlokas.add(
                        s.copy(
                            number = combinedShlokas.size + 1,
                            chapterIndex = mappedChapterIdx,
                            chapterTitle = combinedChapters[mappedChapterIdx].title
                        )
                    )
                }
            }
            allMissingNotes.addAll(parsed.missingNotes)
        }

        if (failedSections.isNotEmpty()) {
            val previewNames = failedSections.take(3).joinToString(", ")
            val moreSuffix = if (failedSections.size > 3) " and ${failedSections.size - 3} more" else ""
            allMissingNotes.add("Could not download ${failedSections.size} section(s): $previewNames$moreSuffix")
        }

        val detectedLang = when {
            hasTe && hasDeva -> GranthaLanguage.BILINGUAL
            hasTe -> GranthaLanguage.TELUGU
            hasDeva -> GranthaLanguage.SANSKRIT
            else -> GranthaLanguage.SANSKRIT
        }
        val isComplete = failedSections.isEmpty() && allMissingNotes.isEmpty()
        val warningMsg = if (!isComplete) {
            buildString {
                if (failedSections.isNotEmpty()) {
                    append("Incomplete book: ${failedSections.size} section(s) could not be downloaded. ")
                } else {
                    append("Incomplete source warning: ")
                }
                append(allMissingNotes.take(3).joinToString("; "))
                if (allMissingNotes.size > 3) append(" (and ${allMissingNotes.size - 3} more note(s))")
                append(". Missing verses were not invented.")
            }
        } else {
            ""
        }

        return ParseOutcome(
            chapters = combinedChapters,
            shlokas = combinedShlokas,
            detectedLanguage = detectedLang,
            hasMeaning = anyMeaning,
            warning = warningMsg,
            isComplete = isComplete,
            missingNotes = allMissingNotes
        )
    }

    /**
     * Extracts the original printed verse number (supporting ASCII, Devanagari ०-९, Telugu ౦-౯),
     * normalized to ASCII digits (or dotted form like "1.2"). Returns empty string if unnumbered.
     */
    fun extractOriginalShlokaNumber(verseText: String): String {
        val text = verseText.trim()
        if (text.isBlank()) return ""
        val endRx = shlokaEndNumberRegex
        if (endRx != null) {
            val lastMatch = runCatching { endRx.findAll(text).lastOrNull() }.getOrNull()
            if (lastMatch != null && lastMatch.groupValues.size > 1) {
                val norm = normalizeIndicDigits(lastMatch.groupValues[1])
                if (norm.isNotBlank()) return norm
            }
        }
        val leadRx = leadingNumberExtractRegex
        if (leadRx != null) {
            val firstMatch = runCatching { leadRx.find(text) }.getOrNull()
            if (firstMatch != null && firstMatch.groupValues.size > 1) {
                val norm = normalizeIndicDigits(firstMatch.groupValues[1])
                if (norm.isNotBlank()) return norm
            }
        }
        return ""
    }

    /**
     * Checks sequential integer shloka numbers within a chapter and reports missing gaps honestly.
     */
    fun checkNumberingGaps(chapterTitle: String, shlokas: List<GranthaShloka>): List<String> {
        val nums = shlokas.mapNotNull { it.originalNumber.toIntOrNull() }
            .filter { it in 1..2000 }
            .distinct()
            .sorted()
        if (nums.size < 4) return emptyList()
        val notes = mutableListOf<String>()
        val missingNums = mutableListOf<Int>()
        for (i in 1 until nums.size) {
            val prev = nums[i - 1]
            val curr = nums[i]
            val diff = curr - prev
            // Only flag plausible gaps in sequential verse numbering (skip huge OCR glitches)
            if (diff in 2..15) {
                for (m in (prev + 1) until curr) {
                    missingNums.add(m)
                }
            }
        }
        // Only treat as genuine numbering gap if most verses are numbered sequentially
        if (missingNums.isNotEmpty() && nums.size >= missingNums.size) {
            val sample = missingNums.take(5).joinToString(", ")
            val more = if (missingNums.size > 5) "…" else ""
            val label = chapterTitle.ifBlank { "This section" }
            notes.add("$label appears to be missing number(s) $sample$more")
        }
        return notes
    }

    private fun normalizeIndicDigits(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (c in raw) {
            when (c.code) {
                in 0x0966..0x096F -> sb.append(('0'.code + (c.code - 0x0966)).toChar()) // Devanagari ०-९
                in 0x0C66..0x0C6F -> sb.append(('0'.code + (c.code - 0x0C66)).toChar()) // Telugu ౦-౯
                in '0'.code..'9'.code, '.'.code, '-'.code -> sb.append(c)
            }
        }
        return sb.toString().trim('.', '-')
    }

    /**
     * Imports user's own TXT, HTML/HTM, DOCX, or PDF file via Android Storage Access Framework (zero storage permissions).
     */
    fun importLocalFile(context: Context, uri: Uri): Result<GranthaBookContent> = runCatching {
        val resolver = context.contentResolver
        val displayName = queryDisplayName(context, uri) ?: "Imported Grantha"
        val lowerName = displayName.lowercase()
        val mime = resolver.getType(uri)?.lowercase().orEmpty()
        val rawBytes = resolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Could not open the selected file.")

        if (rawBytes.isEmpty()) {
            error("The selected file is empty.")
        }

        val formatLabel: String
        val cleanText: String
        var extraWarning = ""

        when {
            lowerName.endsWith(".html") || lowerName.endsWith(".htm") || mime.contains("html") -> {
                formatLabel = "HTML"
                val html = decodeBytesSmart(rawBytes)
                cleanText = parseHtmlToCleanText(html)
            }
            lowerName.endsWith(".docx") || mime.contains("wordprocessingml") -> {
                formatLabel = "DOCX"
                cleanText = extractTextFromDocx(ByteArrayInputStream(rawBytes))
            }
            lowerName.endsWith(".pdf") || mime.contains("pdf") -> {
                formatLabel = "PDF"
                val extracted = extractTextFromPdfBestEffort(rawBytes)
                if (extracted.isBlank()) {
                    error("This PDF appears to be scanned images instead of selectable text. Please import a text PDF, TXT, HTML, or DOCX file, or download a text edition from Grantha Library.")
                }
                cleanText = parsePlainText(extracted)
                extraWarning = "PDF text was extracted directly. Double-check complex Sanskrit conjuncts if needed."
            }
            else -> {
                formatLabel = "TXT"
                cleanText = parsePlainText(decodeBytesSmart(rawBytes))
            }
        }

        val baseTitle = displayName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
            .trim()
            .ifBlank { "Imported Grantha" }

        val parsed = parseIntoGrantha(cleanText, baseTitle)
        if (parsed.shlokas.isEmpty()) {
            error(parsed.warning.ifBlank { "Could not find readable verses or paragraphs in this file." })
        }

        val category = inferCategory(baseTitle, cleanText.take(600))
        val meta = GranthaBookMeta(
            id = "local_${UUID.randomUUID().toString().take(10)}",
            title = baseTitle,
            author = "Imported by user",
            sourceId = GranthaSource.LOCAL_IMPORT.id,
            sourceUrl = displayName,
            languageId = parsed.detectedLanguage.id,
            hasMeaning = parsed.hasMeaning,
            isCommentary = baseTitle.lowercase().let { it.contains("vyakhya") || it.contains("bhashya") || it.contains("tika") },
            categoryId = category.id,
            totalShlokas = parsed.shlokas.size,
            totalChapters = parsed.chapters.size,
            fileFormat = formatLabel,
            isComplete = parsed.isComplete,
            completenessWarning = listOf(extraWarning, parsed.warning).filter { it.isNotBlank() }.joinToString(" ")
        )
        GranthaBookContent(
            meta = meta,
            chapters = parsed.chapters,
            shlokas = parsed.shlokas
        ).also {
            if (extraWarning.isNotBlank()) Unit
        }
    }

    fun extractTextFromDocx(input: InputStream): String {
        val sb = StringBuilder()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name.equals("word/document.xml", ignoreCase = true)) {
                    val xmlBytes = zip.readBytes()
                    val parser = XmlPullParserFactory.newInstance().newPullParser()
                    parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
                    var inTextTag = false
                    var event = parser.eventType
                    while (event != XmlPullParser.END_DOCUMENT) {
                        when (event) {
                            XmlPullParser.START_TAG -> {
                                val name = parser.name?.substringAfter(':') ?: ""
                                if (name == "t") inTextTag = true
                                else if (name == "br") sb.append('\n')
                            }
                            XmlPullParser.TEXT -> {
                                if (inTextTag) sb.append(parser.text)
                            }
                            XmlPullParser.END_TAG -> {
                                val name = parser.name?.substringAfter(':') ?: ""
                                if (name == "t") inTextTag = false
                                else if (name == "p") sb.append('\n')
                            }
                        }
                        event = parser.next()
                    }
                    break
                }
                entry = zip.nextEntry
            }
        }
        return normalizeWhitespace(sb.toString())
    }

    /**
     * Pure-Kotlin best-effort PDF text extractor (supports uncompressed & FlateDecode text streams).
     * Returns empty string for scanned/image-only PDFs so the app reports honestly instead of guessing.
     */
    fun extractTextFromPdfBestEffort(pdfBytes: ByteArray): String {
        val rawLatin1 = String(pdfBytes, Charsets.ISO_8859_1)
        val out = StringBuilder()
        val streamStartMarker = "stream"
        val streamEndMarker = "endstream"

        var cursor = 0
        var chunksScanned = 0
        while (cursor < rawLatin1.length && chunksScanned < 220) {
            val sIdx = rawLatin1.indexOf(streamStartMarker, cursor)
            if (sIdx < 0) break
            val eIdx = rawLatin1.indexOf(streamEndMarker, sIdx + 6)
            if (eIdx < 0) break

            var dataStart = sIdx + 6
            if (dataStart < pdfBytes.size && pdfBytes[dataStart] == '\r'.code.toByte()) dataStart++
            if (dataStart < pdfBytes.size && pdfBytes[dataStart] == '\n'.code.toByte()) dataStart++
            val dataEnd = eIdx.coerceAtLeast(dataStart)

            val dictHeaderStart = (sIdx - 280).coerceAtLeast(0)
            val dictHeader = rawLatin1.substring(dictHeaderStart, sIdx)
            val rawSlice = pdfBytes.copyOfRange(dataStart, dataEnd)

            val decodedBytes = if (dictHeader.contains("FlateDecode", ignoreCase = true)) {
                runCatching {
                    InflaterInputStream(ByteArrayInputStream(rawSlice)).use { inf ->
                        val baos = ByteArrayOutputStream()
                        val buf = ByteArray(4096)
                        var n: Int
                        var total = 0
                        while (inf.read(buf).also { n = it } != -1 && total < 2_000_000) {
                            baos.write(buf, 0, n)
                            total += n
                        }
                        baos.toByteArray()
                    }
                }.getOrNull()
            } else {
                rawSlice
            }

            if (decodedBytes != null) {
                val streamText = String(decodedBytes, Charsets.ISO_8859_1)
                if (streamText.contains("BT") && (streamText.contains("Tj") || streamText.contains("TJ"))) {
                    extractTextOperators(streamText, out)
                }
            }
            cursor = eIdx + 9
            chunksScanned++
        }

        val result = out.toString()
            .safeReplace(pdfNoiseCharRegex, " ")
            .safeReplace(multiSpaceRegex, " ")
            .trim()
        // Reject tiny/garbage output characteristic of image-only or custom-CID PDFs
        val readableLetters = result.count { it.isLetter() }
        return if (readableLetters >= 40) result else ""
    }

    private fun extractTextOperators(stream: String, out: StringBuilder) {
        val regex = pdfParenRegex ?: return
        var idx = 0
        while (idx < stream.length) {
            val bt = stream.indexOf("BT", idx)
            if (bt < 0) break
            val et = stream.indexOf("ET", bt + 2)
            if (et < 0) break
            val block = stream.substring(bt + 2, et)
            runCatching {
                regex.findAll(block).forEach { m ->
                val raw = m.groupValues[1]
                    .replace("\\n", "\n")
                    .replace("\\r", "\n")
                    .replace("\\t", " ")
                    .replace("\\(", "(")
                    .replace("\\)", ")")
                    .replace("\\\\", "\\")
                if (raw.isNotBlank()) {
                    out.append(raw)
                }
            }
            }
            out.append('\n')
            idx = et + 2
        }
    }

    private fun decodeBytesSmart(bytes: ByteArray): String {
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charset.forName("UTF-16LE"))
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charset.forName("UTF-16BE"))
        }
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    fun inferCategory(title: String, sample: String): GranthaCategory {
        val hay = "$title $sample".lowercase()
        return when {
            hay.contains("sahasranam") || hay.contains("సహస్రనామ") || hay.contains("सहस्रनाम") -> GranthaCategory.SAHASRANAMAM
            hay.contains("ashtottar") || hay.contains("astottar") || hay.contains("అష్టోత్తర") || hay.contains("अष्टोत्तर") -> GranthaCategory.ASHTOTTARAM
            hay.contains("stotr") || hay.contains("స్తోత్ర") || hay.contains("स्तोत्र") -> GranthaCategory.STOTRAM
            hay.contains("chandralok") || hay.contains("alankar") || hay.contains("kavyaprakash") || hay.contains("అలంకార") || hay.contains("अलंकार") -> GranthaCategory.ALANKARA
            hay.contains("vyakaran") || hay.contains("ashtadhyay") || hay.contains("panini") || hay.contains("వ్యాకరణ") || hay.contains("व्याकरण") -> GranthaCategory.VYAKARANA
            hay.contains("gita") || hay.contains("upanishad") || hay.contains("vedanta") || hay.contains("गीता") || hay.contains("గీత") -> GranthaCategory.GITA_TATTVA
            hay.contains("ramayan") || hay.contains("mahabharat") || hay.contains("రామాయణ") || hay.contains("रामायण") -> GranthaCategory.ITIHASA
            hay.contains("arthashastr") || hay.contains("arthasastr") || hay.contains("kautilya") || hay.contains("అర్థశాస్త్ర") || hay.contains("अर्थशास्त्र") -> GranthaCategory.ARTHA_SHASTRA
            hay.contains("kavya") || hay.contains("raghuvamsh") || hay.contains("meghadut") || hay.contains("काव्य") || hay.contains("కావ్య") -> GranthaCategory.KAVYA
            else -> GranthaCategory.OTHER_SHASTRA
        }
    }

    private fun extractPadas(verse: String): List<String> {
        val byLines = verse.lines()
            .flatMap { line ->
                val dandaRx = dandaSplitRegex
                if ((line.contains('।') || line.contains('|')) && dandaRx != null) {
                    runCatching { line.split(dandaRx) }.getOrDefault(listOf(line))
                } else {
                    listOf(line)
                }
            }
            .map { it.trim().trim('॥', '।', '|', ' ', '-') }
            .filter { it.isNotBlank() && !it.all { c -> c.isDigit() || c.code in 0x0966..0x096F || c.code in 0x0C66..0x0C6F } }
        if (byLines.size >= 2) return byLines
        // Fallback: split single long verse line cleanly in two halves by word boundary for slow study
        val words = whitespaceSplitRegex?.let { runCatching { verse.split(it) }.getOrNull() }
            ?.filter { it.isNotBlank() }
            ?: verse.split(' ').filter { it.isNotBlank() }
        return if (words.size >= 4) {
            words.chunked((words.size + 1) / 2).map { it.joinToString(" ") }
        } else {
            listOf(verse)
        }
    }

    private fun isChapterHeading(rawLine: String, clean: String): Boolean {
        if (rawLine.startsWith("##") && clean.length in 2..90) return true
        if (clean.length > 80) return false
        val lower = clean.lowercase()
        val keywords = listOf(
            "chapter ", "sarga ", "mayukha ", "mayūkha", "prakarana", "prakaraṇa",
            "adhyaya", "adhyāya", "kanda", "skandha", "ullasa", "pariccheda",
            "అధ్యాయం", "సర్గ", "మయూఖ", "ప్రకరణం", "కాండ", "స్కంధ",
            "अध्याय", "सर्ग", "मयूख", "प्रकरण", "उल्लास", "परिच्छेद", "काण्ड", "स्कन्ध"
        )
        return keywords.any { lower.contains(it) }
    }

    private fun isMeaningMarkerLine(line: String): Boolean {
        val lower = line.lowercase()
        val markers = listOf(
            "meaning:", "translation:", "english meaning:", "telugu meaning:",
            "bhavam:", "ardham:", "artha:", "tatparyam:", "commentary:",
            "భావం:", "అర్థం:", "తాత్పర్యం:", "తెలుగు అర్థం:", "వ్యాఖ్య:", "టీక:",
            "भावार्थ:", "अर्थ:", "टीका:", "व्याख्या:"
        )
        return markers.any { lower.startsWith(it) }
    }

    private fun stripMeaningPrefix(line: String): String {
        return line.substringAfter(':', line).trim()
    }

    private fun isNamamLine(line: String): Boolean {
        val lower = line.lowercase()
        return (lower.startsWith("ॐ") || lower.startsWith("ఓం") || lower.startsWith("om ")) &&
            (lower.contains("नमः") || lower.contains("నమః") || lower.contains("namah") || lower.contains("namaḥ"))
    }

    private fun startsNewNumberedShloka(line: String): Boolean {
        val rx = numberedShlokaRegex ?: return false
        return runCatching { rx.containsMatchIn(line) }.getOrDefault(false)
    }

    private fun endsShloka(line: String): Boolean {
        val endMatch = shlokaEndNumberRegex?.let { runCatching { it.containsMatchIn(line) }.getOrDefault(false) } ?: false
        return line.contains("॥") || line.contains("||") || endMatch
    }

    private fun isBoilerplateNoiseLine(line: String): Boolean {
        val lower = line.lowercase()
        if (line.length <= 1) return true
        return lower.startsWith("retrieved from ") ||
            lower.startsWith("jump to navigation") ||
            lower.startsWith("jump to search") ||
            lower.startsWith("from wikisource") ||
            lower.contains("creative commons attribution") ||
            lower == "contents" ||
            lower == "edit" ||
            lower == "table of contents" ||
            lower.startsWith("encoded by ") ||
            lower.startsWith("proofread by ")
    }

    private fun decodeHtmlEntities(input: String): String {
        var s = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
        s = s.safeReplaceLambda(hexEntityRegex) { m ->
            val cp = m.groupValues[1].toIntOrNull(16) ?: return@safeReplaceLambda m.value
            if (cp in 1..0x10FFFF) String(Character.toChars(cp)) else ""
        }
        s = s.safeReplaceLambda(decEntityRegex) { m ->
            val cp = m.groupValues[1].toIntOrNull(10) ?: return@safeReplaceLambda m.value
            if (cp in 1..0x10FFFF) String(Character.toChars(cp)) else ""
        }
        return s
    }

    private fun normalizeWhitespace(input: String): String {
        return input
            .replace("||", "॥")
            .replace("\t", " ")
            .lines()
            .map { it.safeReplace(twoOrMoreSpacesRegex, " ").trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")
    }
}
