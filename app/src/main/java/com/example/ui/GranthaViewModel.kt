package com.example.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MyScreenReaderApp
import com.example.data.model.EarconType
import com.example.data.model.GranthaBookContent
import com.example.data.model.GranthaBookMeta
import com.example.data.model.GranthaCategory
import com.example.data.model.GranthaDownloadState
import com.example.data.model.GranthaFilter
import com.example.data.model.GranthaLanguage
import com.example.data.model.GranthaMatchGroup
import com.example.data.model.GranthaPreviewState
import com.example.data.model.GranthaReaderMode
import com.example.data.model.GranthaSearchResult
import com.example.data.model.GranthaSearchUiState
import com.example.data.model.GranthaSettings
import com.example.data.model.GranthaShloka
import com.example.data.model.TtsVoiceOption
import com.example.grantha.GranthaDocumentParser
import com.example.grantha.GranthaTransliterator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GranthaViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MyScreenReaderApp).container
    private val repository = container.granthaRepository
    private val remoteApi = container.granthaRemoteApi
    private val player = container.granthaPlayerController
    private val tts = container.ttsManager
    private val earcons = container.earconSoundEngine

    val downloadedBooks: StateFlow<List<GranthaBookMeta>> = repository.books
    val granthaSettings: StateFlow<GranthaSettings> = repository.settings
    val availableVoices: StateFlow<List<TtsVoiceOption>> = tts.availableVoices

    val isPlaying: StateFlow<Boolean> = player.isPlaying
    val isPaused: StateFlow<Boolean> = player.isPaused
    val playerStatusLine: StateFlow<String> = player.statusLine
    val currentRepeatNum: StateFlow<Int> = player.currentRepeatNum

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _activeFilter = MutableStateFlow(GranthaFilter.ALL)
    val activeFilter: StateFlow<GranthaFilter> = _activeFilter.asStateFlow()

    private val _selectedCategory = MutableStateFlow(GranthaCategory.ALL)
    val selectedCategory: StateFlow<GranthaCategory> = _selectedCategory.asStateFlow()

    private val _searchState = MutableStateFlow<GranthaSearchUiState>(GranthaSearchUiState.Idle)
    val searchState: StateFlow<GranthaSearchUiState> = _searchState.asStateFlow()

    private val _isListeningSearch = MutableStateFlow(false)
    val isListeningSearch: StateFlow<Boolean> = _isListeningSearch.asStateFlow()

    private val _previewState = MutableStateFlow<GranthaPreviewState>(GranthaPreviewState.Idle)
    val previewState: StateFlow<GranthaPreviewState> = _previewState.asStateFlow()

    private val _downloadState = MutableStateFlow<GranthaDownloadState>(GranthaDownloadState.Idle)
    val downloadState: StateFlow<GranthaDownloadState> = _downloadState.asStateFlow()

    private val _activeBook = MutableStateFlow<GranthaBookContent?>(null)
    val activeBook: StateFlow<GranthaBookContent?> = _activeBook.asStateFlow()

    private val _currentShlokaIndex = MutableStateFlow(0)
    val currentShlokaIndex: StateFlow<Int> = _currentShlokaIndex.asStateFlow()

    private val _readerMode = MutableStateFlow(GranthaReaderMode.NORMAL)
    val readerMode: StateFlow<GranthaReaderMode> = _readerMode.asStateFlow()

    private val _inBookSearchResults = MutableStateFlow<List<GranthaShloka>>(emptyList())
    val inBookSearchResults: StateFlow<List<GranthaShloka>> = _inBookSearchResults.asStateFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 6)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var savedBrightnessBeforePooja: Float? = null

    init {
        viewModelScope.launch {
            repository.loadAll()
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setFilter(filter: GranthaFilter) {
        _activeFilter.value = filter
        tts.speak("Filter: ${filter.displayName}")
    }

    fun applyFilterToResults(results: List<GranthaSearchResult>, filter: GranthaFilter): List<GranthaSearchResult> {
        return when (filter) {
            GranthaFilter.ALL -> results
            GranthaFilter.ONLY_EXACT -> results.filter { it.matchGroup == GranthaMatchGroup.EXACT_BOOK }
            GranthaFilter.ONLY_COMMENTARIES -> results.filter { it.isCommentary || it.matchGroup == GranthaMatchGroup.COMMENTARIES }
            GranthaFilter.ONLY_TELUGU_MEANING -> results.filter { it.hasMeaning || it.language == GranthaLanguage.TELUGU || it.language == GranthaLanguage.BILINGUAL }
            GranthaFilter.ONLY_SANSKRIT -> results.filter { it.language == GranthaLanguage.SANSKRIT }
        }
    }

    fun performSearch(rawQuery: String = _searchQuery.value, categoryOverride: GranthaCategory? = null) {
        val clean = rawQuery.trim()
        val effectiveCategory = categoryOverride ?: _selectedCategory.value.takeIf { it != GranthaCategory.ALL }
        if (clean.isEmpty() && effectiveCategory == null) {
            tts.speak("Type or speak a book name, author, or pick a category.")
            return
        }
        _searchQuery.value = clean
        if (categoryOverride != null) _selectedCategory.value = categoryOverride
        _downloadState.value = GranthaDownloadState.Idle

        val queryText = if (clean.isNotBlank()) clean else effectiveCategory?.displayName.orEmpty()
        val parsed = GranthaTransliterator.parseQuery(queryText)

        _searchState.value = GranthaSearchUiState.Searching(parsed.understoodSummary)
        tts.speak(parsed.understoodSummary, flushQueue = true)

        viewModelScope.launch {
            val outcome = remoteApi.searchAllSources(parsed, effectiveCategory)
            if (outcome.offline) {
                val msg = "No internet connection. Downloaded books in your library still work offline."
                _searchState.value = GranthaSearchUiState.Empty(
                    query = queryText,
                    understoodSummary = parsed.understoodSummary,
                    message = msg,
                    clarification = parsed.clarification,
                    offline = true
                )
                tts.speak(msg)
                return@launch
            }

            if (outcome.results.isEmpty()) {
                val msg = "No real book found for \"$queryText\" across Wikisource, Archive.org, Sanskrit Documents, or GRETIL. I will never invent shlokas. Try another spelling or import your own file."
                _searchState.value = GranthaSearchUiState.Empty(
                    query = queryText,
                    understoodSummary = parsed.understoodSummary,
                    message = msg,
                    clarification = parsed.clarification,
                    offline = false
                )
                tts.speak(msg)
                return@launch
            }

            val groupCounts = outcome.results.groupingBy { it.matchGroup }.eachCount()
            val summarySpeech = buildString {
                append("Found ${outcome.results.size} results. ")
                if (parsed.clarification != null) {
                    append(parsed.clarification.question).append(" ")
                }
                GranthaMatchGroup.entries.sortedBy { it.sortOrder }.forEach { grp ->
                    val count = groupCounts[grp] ?: 0
                    if (count > 0) append("${grp.displayName}: $count. ")
                }
            }
            _searchState.value = GranthaSearchUiState.Results(
                query = queryText,
                understoodSummary = parsed.understoodSummary,
                results = outcome.results,
                clarification = parsed.clarification,
                sourceWarnings = outcome.warnings,
                offline = false
            )
            tts.speak(summarySpeech, flushQueue = true)
        }
    }

    fun browseCategory(category: GranthaCategory) {
        _selectedCategory.value = category
        if (category == GranthaCategory.ALL) {
            _searchState.value = GranthaSearchUiState.Idle
            return
        }
        val query = category.searchTerms.firstOrNull() ?: category.displayName
        performSearch(query, categoryOverride = category)
    }

    fun clearSearch() {
        _searchQuery.value = ""
        _selectedCategory.value = GranthaCategory.ALL
        _activeFilter.value = GranthaFilter.ALL
        _searchState.value = GranthaSearchUiState.Idle
    }

    // ---- Voice Search ----
    fun startVoiceSearch() {
        val ctx = getApplication<Application>()
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) {
            tts.speak("Voice search is not available on this phone. Please type your search.")
            return
        }
        stopVoiceSearch()
        val recognizer = SpeechRecognizer.createSpeechRecognizer(ctx)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                _isListeningSearch.value = true
                earcons.play(EarconType.WINDOW_OPENED)
            }
            override fun onBeginningOfSpeech() = Unit
            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit
            override fun onEndOfSpeech() {
                _isListeningSearch.value = false
            }
            override fun onError(error: Int) {
                _isListeningSearch.value = false
                tts.speak("Could not hear clearly. Please try voice search again or type.")
            }
            override fun onResults(results: Bundle?) {
                _isListeningSearch.value = false
                val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                if (spoken.isNotBlank()) {
                    performSearch(spoken)
                } else {
                    tts.speak("No words heard.")
                }
            }
            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })

        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, container.currentSpeechSettings.value.languageCode)
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak grantha name, author, or stotram")
        }
        runCatching {
            recognizer.startListening(intent)
        }.onFailure {
            _isListeningSearch.value = false
            tts.speak("Could not start microphone for voice search.")
        }
    }

    fun stopVoiceSearch() {
        runCatching {
            speechRecognizer?.stopListening()
            speechRecognizer?.destroy()
        }
        speechRecognizer = null
        _isListeningSearch.value = false
    }

    // ---- Preview & In-App Download ----
    fun openPreview(result: GranthaSearchResult) {
        _downloadState.value = GranthaDownloadState.Idle
        _previewState.value = GranthaPreviewState.Loading
        tts.speak("Loading preview for ${result.title} from ${result.source.displayName}.")

        viewModelScope.launch {
            val state = remoteApi.loadPreview(result)
            _previewState.value = state
            when (state) {
                is GranthaPreviewState.Ready -> {
                    val previewIntro = buildString {
                        append(state.result.title)
                        if (state.result.author.isNotBlank()) append(", by ${state.result.author}")
                        append(". ").append(state.contentKindLabel)
                        append(", from ${state.result.source.displayName}. ")
                        if (state.completenessMessage.isNotBlank()) {
                            append(state.completenessMessage).append(" ")
                        }
                        if (state.warning.isNotBlank() && !state.completenessMessage.contains(state.warning)) {
                            append(state.warning).append(" ")
                        }
                        if (state.previewShlokas.isNotEmpty()) {
                            append("Preview of first ${state.previewShlokas.size} shlokas: ")
                            state.previewShlokas.forEach { s ->
                                append(s.label).append(". ").append(s.text.take(180)).append(". ")
                            }
                        } else {
                            append("No preview verses available.")
                        }
                    }
                    tts.speak(previewIntro, flushQueue = true)
                }
                is GranthaPreviewState.Error -> {
                    tts.speak(state.message, flushQueue = true)
                }
                GranthaPreviewState.Idle, GranthaPreviewState.Loading -> Unit
            }
        }
    }

    fun downloadFromPreview(result: GranthaSearchResult) {
        _downloadState.value = GranthaDownloadState.Downloading(result.title, 0, "Starting download...")
        tts.speak("Downloading ${result.title}. Please wait.")

        viewModelScope.launch {
            var lastSpokenPct = 0
            val res = remoteApi.downloadBook(result) { pct, stage ->
                _downloadState.value = GranthaDownloadState.Downloading(result.title, pct, stage)
                if (pct in listOf(25, 50, 75) && pct > lastSpokenPct) {
                    lastSpokenPct = pct
                    tts.speak("Download $pct percent complete.")
                }
            }
            res.onSuccess { content ->
                val savedMeta = repository.saveBook(content)
                _downloadState.value = GranthaDownloadState.Completed(savedMeta)
                earcons.play(EarconType.ACTIVATE)
                val completeSpeech = buildString {
                    append("Saved ${savedMeta.title}. ")
                    append("${savedMeta.totalShlokas} shlokas across ${savedMeta.totalChapters} section")
                    if (savedMeta.totalChapters != 1) append("s")
                    append(". ")
                    if (!savedMeta.isComplete && savedMeta.completenessWarning.isNotBlank()) {
                        append("Note: ").append(savedMeta.completenessWarning).append(" ")
                    }
                    append("Tap Open Book to start listening.")
                }
                tts.speak(completeSpeech, flushQueue = true)
                _toastMessage.tryEmit("Saved offline: ${savedMeta.title}")
            }.onFailure { err ->
                val msg = sanitizeUserError(err.message, "Download failed, please try another source.")
                _downloadState.value = GranthaDownloadState.Error(msg)
                earcons.play(EarconType.CANNOT_MOVE)
                tts.speak(msg)
            }
        }
    }

    fun importLocalFile(uri: Uri) {
        val ctx = getApplication<Application>()
        _downloadState.value = GranthaDownloadState.Downloading("Importing file...", 25, "Reading selected file...")
        tts.speak("Importing your file. Please wait.")

        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                GranthaDocumentParser.importLocalFile(ctx, uri)
            }
            result.onSuccess { content ->
                val meta = repository.saveBook(content)
                _downloadState.value = GranthaDownloadState.Completed(meta)
                earcons.play(EarconType.ACTIVATE)
                val msg = "Imported ${meta.title}, ${meta.totalShlokas} items saved offline."
                _toastMessage.tryEmit(msg)
                tts.speak(msg)
            }.onFailure { err ->
                val msg = sanitizeUserError(err.message, "Could not import that file. Please try another file.")
                _downloadState.value = GranthaDownloadState.Error(msg)
                earcons.play(EarconType.CANNOT_MOVE)
                tts.speak(msg)
            }
        }
    }

    private fun sanitizeUserError(raw: String?, fallback: String): String {
        val msg = raw.orEmpty()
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

    fun deleteDownloadedBook(bookId: String, title: String) {
        viewModelScope.launch {
            if (_activeBook.value?.meta?.id == bookId) {
                closeReader()
            }
            repository.deleteBook(bookId)
            _toastMessage.tryEmit("Deleted $title")
            tts.speak("Deleted $title from your library.")
        }
    }

    // ---- Reader ----
    fun openBook(bookId: String, onOpened: () -> Unit) {
        viewModelScope.launch {
            val content = repository.loadBookContent(bookId)
            if (content == null || content.shlokas.isEmpty()) {
                tts.speak("Could not open this book file.")
                return@launch
            }
            val startIdx = content.meta.lastShlokaIndex.coerceIn(0, content.shlokas.lastIndex)
            _activeBook.value = content
            _currentShlokaIndex.value = startIdx
            _readerMode.value = GranthaReaderMode.NORMAL
            _inBookSearchResults.value = emptyList()

            player.configure(
                shlokas = content.shlokas,
                language = content.meta.language,
                settings = granthaSettings.value,
                onIndexChanged = { newIdx ->
                    _currentShlokaIndex.value = newIdx
                    viewModelScope.launch {
                        repository.updateLastShloka(content.meta.id, newIdx)
                    }
                }
            )
            onOpened()
            speakCurrentShloka()
        }
    }

    fun closeReader() {
        exitPoojaDimIfActive()
        container.poojaVolumeKeyHandler = null
        player.stopPlayback(restoreVoice = true)
        _readerMode.value = GranthaReaderMode.NORMAL
    }

    fun setReaderMode(mode: GranthaReaderMode) {
        val prev = _readerMode.value
        _readerMode.value = mode
        if (prev == GranthaReaderMode.POOJA && mode != GranthaReaderMode.POOJA) {
            exitPoojaDimIfActive()
            container.poojaVolumeKeyHandler = null
        }
        when (mode) {
            GranthaReaderMode.NORMAL -> {
                tts.speak("Normal reading mode.")
            }
            GranthaReaderMode.MEMORISE -> {
                val s = granthaSettings.value
                tts.speak("Vallaveyu memorise mode. Repeat ${s.memoriseRepeats} times with ${s.memoriseGapSeconds} second pause.")
            }
            GranthaReaderMode.POOJA -> {
                if (granthaSettings.value.poojaDimScreen) {
                    savedBrightnessBeforePooja = container.windowBrightness.value
                    container.setWindowBrightness(0.05f)
                }
                container.poojaVolumeKeyHandler = {
                    nextShloka()
                }
                val shloka = currentShloka()
                if (shloka != null) {
                    player.speakShloka(shloka, mode = GranthaReaderMode.POOJA, settings = granthaSettings.value)
                }
            }
        }
    }

    private fun exitPoojaDimIfActive() {
        savedBrightnessBeforePooja?.let { old ->
            container.setWindowBrightness(old)
            savedBrightnessBeforePooja = null
        }
    }

    fun currentShloka(): GranthaShloka? {
        val book = _activeBook.value ?: return null
        return book.shlokas.getOrNull(_currentShlokaIndex.value)
    }

    fun speakCurrentShloka(includeMeaning: Boolean = false) {
        val shloka = currentShloka() ?: return
        player.speakShloka(
            shloka = shloka,
            mode = _readerMode.value,
            settings = granthaSettings.value,
            includeMeaning = includeMeaning
        )
    }

    fun speakCurrentPadaByPadaSlow() {
        val shloka = currentShloka() ?: return
        player.speakPadaByPadaSlow(shloka, granthaSettings.value)
    }

    fun nextShloka() {
        val book = _activeBook.value ?: return
        val next = _currentShlokaIndex.value + 1
        if (next > book.shlokas.lastIndex) {
            earcons.play(EarconType.BOUNDARY)
            if (_readerMode.value != GranthaReaderMode.POOJA) {
                tts.speak("End of book")
            }
            return
        }
        jumpToShlokaIndex(next)
    }

    fun previousShloka() {
        val prev = _currentShlokaIndex.value - 1
        if (prev < 0) {
            earcons.play(EarconType.BOUNDARY)
            if (_readerMode.value != GranthaReaderMode.POOJA) {
                tts.speak("Start of book")
            }
            return
        }
        jumpToShlokaIndex(prev)
    }

    fun jumpToShlokaIndex(index: Int) {
        val book = _activeBook.value ?: return
        val safe = index.coerceIn(0, book.shlokas.lastIndex)
        _currentShlokaIndex.value = safe
        viewModelScope.launch {
            repository.updateLastShloka(book.meta.id, safe)
        }
        val target = book.shlokas[safe]
        player.speakShloka(target, mode = _readerMode.value, settings = granthaSettings.value)
    }

    fun jumpToShlokaNumber(number: Int) {
        val book = _activeBook.value ?: return
        val idx = (number - 1).coerceIn(0, book.shlokas.lastIndex)
        jumpToShlokaIndex(idx)
    }

    fun playAll() {
        player.startPlayAll(
            startIndex = _currentShlokaIndex.value,
            mode = _readerMode.value,
            settings = granthaSettings.value
        )
    }

    fun pausePlayback() {
        player.pause()
    }

    fun stopPlayback() {
        player.stopPlayback(restoreVoice = true)
    }

    fun toggleCurrentBookmark() {
        val book = _activeBook.value ?: return
        val idx = _currentShlokaIndex.value
        viewModelScope.launch {
            val nextBookmarks = repository.toggleBookmark(book.meta.id, idx)
            _activeBook.value = book.copy(meta = book.meta.copy(bookmarks = nextBookmarks))
            val added = idx in nextBookmarks
            val msg = if (added) "Bookmarked ${book.shlokas[idx].label}" else "Removed bookmark for ${book.shlokas[idx].label}"
            _toastMessage.tryEmit(msg)
            tts.speak(msg)
        }
    }

    fun searchInsideBook(query: String) {
        val book = _activeBook.value ?: return
        val q = query.trim().lowercase()
        if (q.isBlank()) {
            _inBookSearchResults.value = emptyList()
            return
        }
        val matches = book.shlokas.filter { s ->
            s.text.lowercase().contains(q) || s.meaning.lowercase().contains(q) || s.label.lowercase().contains(q)
        }.take(40)
        _inBookSearchResults.value = matches
        tts.speak("Found ${matches.size} matching shlokas.")
    }

    fun updateSettings(transform: (GranthaSettings) -> GranthaSettings) {
        val next = transform(granthaSettings.value)
        viewModelScope.launch {
            repository.saveSettings(next)
            val book = _activeBook.value
            if (book != null) {
                player.configure(book.shlokas, book.meta.language, next) { idx ->
                    _currentShlokaIndex.value = idx
                    viewModelScope.launch { repository.updateLastShloka(book.meta.id, idx) }
                }
            }
        }
    }

    fun speak(text: String) {
        tts.speak(text)
    }

    override fun onCleared() {
        super.onCleared()
        stopVoiceSearch()
        closeReader()
    }
}
