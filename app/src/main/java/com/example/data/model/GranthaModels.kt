package com.example.data.model

import com.squareup.moshi.JsonClass

enum class GranthaSource(val id: String, val displayName: String, val shortName: String) {
    WIKISOURCE_SA("wikisource_sa", "Sanskrit Wikisource", "Wikisource SA"),
    WIKISOURCE_TE("wikisource_te", "Telugu Wikisource", "Wikisource TE"),
    ARCHIVE_ORG("archive_org", "Archive.org", "Archive.org"),
    SANSKRIT_DOCS("sanskrit_docs", "Sanskrit Documents", "SanskritDocs"),
    GRETIL("gretil", "GRETIL", "GRETIL"),
    LOCAL_IMPORT("local_import", "Imported File", "My File");

    companion object {
        fun fromId(id: String): GranthaSource = entries.find { it.id == id } ?: ARCHIVE_ORG
    }
}

enum class GranthaCategory(
    val id: String,
    val displayName: String,
    val teluguLabel: String,
    val searchTerms: List<String>
) {
    ALL("all", "All Granthas", "అన్నీ", emptyList()),
    STOTRAM("stotram", "Stotram", "స్తోత్రం", listOf("stotram", "stotra", "स्तोत्रम्", "స్తోత్రం")),
    ASHTOTTARAM("ashtottaram", "Ashtottaram", "అష్టోత్తరం", listOf("ashtottara", "ashtottaram", "अष्टोत्तर", "అష్టోత్తర")),
    SAHASRANAMAM("sahasranamam", "Sahasranamam", "సహస్రనామం", listOf("sahasranama", "sahasranamam", "सहस्रनाम", "సహస్రనామ")),
    KAVYA("kavya", "Kavya", "కావ్యం", listOf("kavya", "kavyam", "mahakavya", "काव्यम्", "కావ్యం")),
    ALANKARA("alankara", "Alankara Shastra", "అలంకార శాస్త్రం", listOf("alankara", "alamkara", "kavyaprakasha", "chandraloka", "अलंकार", "అలంకార")),
    VYAKARANA("vyakarana", "Vyakarana", "వ్యాకరణం", listOf("vyakarana", "ashtadhyayi", "panini", "siddhanta kaumudi", "व्याकरण", "వ్యాకరణం")),
    GITA_TATTVA("gita_tattva", "Gita / Tattva", "గీత / తత్త్వం", listOf("bhagavad gita", "gita", "upanishad", "vedanta", "गीता", "గీత", "ఉపనిషత్")),
    ITIHASA("itihasa", "Itihasa", "ఇతిహాసం", listOf("ramayana", "mahabharata", "itihasa", "रामायण", "महाभारत", "రామాయణం", "మహాభారతం")),
    ARTHA_SHASTRA("artha_shastra", "Artha Shastra", "అర్థశాస్త్రం", listOf("arthashastra", "arthasastra", "kautilya", "chanakya", "अर्थशास्त्र", "అర్థశాస్త్రం")),
    OTHER_SHASTRA("other_shastra", "Other Shastra", "ఇతర శాస్త్రాలు", listOf("nyaya", "mimamsa", "dharma shastra", "yoga sutra", "jyotisha", "ayurveda", "शास्त्र", "శాస్త్రం"));

    companion object {
        fun fromId(id: String): GranthaCategory = entries.find { it.id == id } ?: OTHER_SHASTRA
        val browsable: List<GranthaCategory> = entries.filter { it != ALL }
    }
}

enum class GranthaMatchGroup(val displayName: String, val sortOrder: Int) {
    EXACT_BOOK("Original Book", 0),
    COMMENTARIES("Commentaries", 1),
    SAME_AUTHOR("Same Author", 2),
    SAME_SUBJECT("Related Books", 3),
    SIMILAR_NAMES("Similar Names", 4)
}

enum class GranthaFilter(val id: String, val displayName: String) {
    ALL("all", "All"),
    ONLY_EXACT("exact", "Only exact"),
    ONLY_COMMENTARIES("commentaries", "Only commentaries"),
    ONLY_TELUGU_MEANING("telugu_meaning", "Only Telugu meaning"),
    ONLY_SANSKRIT("sanskrit", "Only Sanskrit")
}

enum class GranthaLanguage(val id: String, val displayName: String) {
    SANSKRIT("sa", "Sanskrit"),
    TELUGU("te", "Telugu"),
    BILINGUAL("sa-te", "Sanskrit + Telugu"),
    UNKNOWN("unknown", "Unknown");

    companion object {
        fun fromId(id: String): GranthaLanguage = entries.find { it.id == id } ?: UNKNOWN
    }
}

enum class GranthaVoiceChoice(val id: String, val displayName: String, val localeTag: String) {
    AUTO("auto", "Auto (Telugu / Sanskrit)", ""),
    TELUGU("telugu", "Telugu Voice (తెలుగు)", "te-IN"),
    SANSKRIT("sanskrit", "Sanskrit / Hindi Voice (संस्कृतम्)", "sa-IN"),
    SYSTEM_DEFAULT("default", "Use Screen Reader Voice", "");

    companion object {
        fun fromId(id: String): GranthaVoiceChoice = entries.find { it.id == id } ?: AUTO
    }
}

enum class GranthaReaderMode(val id: String, val displayName: String) {
    NORMAL("normal", "Read"),
    MEMORISE("memorise", "Vallaveyu / Memorise"),
    POOJA("pooja", "Pooja Mode")
}

data class GranthaSearchResult(
    val id: String,
    val title: String,
    val author: String,
    val source: GranthaSource,
    val matchGroup: GranthaMatchGroup,
    val matchReason: String,
    val language: GranthaLanguage,
    val hasMeaning: Boolean,
    val isCommentary: Boolean,
    val remoteKey: String,        // Page title for Wikisource, identifier for Archive.org, full URL for SansDocs/GRETIL
    val sourceUrl: String,        // Canonical reference URL (never opened in browser; used only for in-app fetch & attribution)
    val formatHint: String = "",
    val category: GranthaCategory = GranthaCategory.OTHER_SHASTRA,
    val extraDescription: String = ""
) {
    fun spokenSummary(): String = buildString {
        append(title)
        if (author.isNotBlank() && !author.equals("Unknown", ignoreCase = true)) {
            append(", by ").append(author)
        }
        append(", ").append(matchReason)
        append(", from ").append(source.displayName)
        if (hasMeaning) append(", includes meaning")
    }
}

data class GranthaClarification(
    val question: String,
    val choices: List<String>
)

@JsonClass(generateAdapter = true)
data class GranthaChapter(
    val index: Int,
    val title: String,
    val startShlokaIndex: Int,
    val shlokaCount: Int
)

@JsonClass(generateAdapter = true)
data class GranthaShloka(
    val number: Int,
    val label: String,
    val chapterIndex: Int,
    val chapterTitle: String,
    val text: String,
    val padas: List<String> = emptyList(),
    val meaning: String = "",
    val originalNumber: String = ""
)

@JsonClass(generateAdapter = true)
data class GranthaBookMeta(
    val id: String,
    val title: String,
    val author: String,
    val sourceId: String,
    val sourceUrl: String,
    val languageId: String,
    val hasMeaning: Boolean,
    val isCommentary: Boolean = false,
    val categoryId: String,
    val totalShlokas: Int,
    val totalChapters: Int,
    val lastShlokaIndex: Int = 0,
    val bookmarks: List<Int> = emptyList(),
    val downloadedAtMs: Long = System.currentTimeMillis(),
    val fileFormat: String = "TEXT",
    val isComplete: Boolean = true,
    val completenessWarning: String = ""
) {
    val source: GranthaSource get() = GranthaSource.fromId(sourceId)
    val language: GranthaLanguage get() = GranthaLanguage.fromId(languageId)
    val category: GranthaCategory get() = GranthaCategory.fromId(categoryId)
}

@JsonClass(generateAdapter = true)
data class GranthaBookContent(
    val meta: GranthaBookMeta,
    val chapters: List<GranthaChapter>,
    val shlokas: List<GranthaShloka>
)

@JsonClass(generateAdapter = true)
data class GranthaSettings(
    val speechRate: Float = 0.85f,
    val voiceChoiceId: String = GranthaVoiceChoice.AUTO.id,
    val customVoiceName: String = "",
    val memoriseGapSeconds: Int = 5,
    val memoriseRepeats: Int = 3,
    val poojaDimScreen: Boolean = true
)

sealed class GranthaPreviewState {
    data object Idle : GranthaPreviewState()
    data object Loading : GranthaPreviewState()
    data class Ready(
        val result: GranthaSearchResult,
        val detailsText: String,
        val previewShlokas: List<GranthaShloka>,
        val warning: String = "",
        val totalSections: Int = 1,
        val totalShlokas: Int = 0,
        val sectionTitles: List<String> = emptyList(),
        val isComplete: Boolean = true,
        val completenessMessage: String = "",
        val contentKindLabel: String = "Original text"
    ) : GranthaPreviewState()
    data class Error(val result: GranthaSearchResult, val message: String) : GranthaPreviewState()
}

sealed class GranthaDownloadState {
    data object Idle : GranthaDownloadState()
    data class Downloading(val title: String, val percent: Int, val stage: String) : GranthaDownloadState()
    data class Completed(val meta: GranthaBookMeta) : GranthaDownloadState()
    data class Error(val message: String) : GranthaDownloadState()
}

sealed class GranthaSearchUiState {
    data object Idle : GranthaSearchUiState()
    data class Searching(val understoodSummary: String) : GranthaSearchUiState()
    data class Results(
        val query: String,
        val understoodSummary: String,
        val results: List<GranthaSearchResult>,
        val clarification: GranthaClarification? = null,
        val sourceWarnings: List<String> = emptyList(),
        val offline: Boolean = false
    ) : GranthaSearchUiState()
    data class Empty(
        val query: String,
        val understoodSummary: String,
        val message: String,
        val clarification: GranthaClarification? = null,
        val offline: Boolean = false
    ) : GranthaSearchUiState()
}
