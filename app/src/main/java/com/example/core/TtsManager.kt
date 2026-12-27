package com.example.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import com.example.data.model.SpeechLanguage
import com.example.data.model.SpeechSettings
import com.example.data.model.TtsEngineOption
import com.example.data.model.TtsVoiceOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

class TtsManager(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + SafeErrorHandler.coroutineHandler("speech voice")
    )
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var currentSettings = SpeechSettings()
    private var activeEnginePackage: String = ""
    private val utteranceCallbacks = mutableMapOf<String, () -> Unit>()

    private val _lastSpokenText = MutableStateFlow("Ready to speak")
    val lastSpokenText: StateFlow<String> = _lastSpokenText.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _teluguAvailable = MutableStateFlow(false)
    val teluguAvailable: StateFlow<Boolean> = _teluguAvailable.asStateFlow()

    private val _engineStatus = MutableStateFlow("Starting speech voice...")
    val engineStatus: StateFlow<String> = _engineStatus.asStateFlow()

    private val _availableEngines = MutableStateFlow<List<TtsEngineOption>>(emptyList())
    val availableEngines: StateFlow<List<TtsEngineOption>> = _availableEngines.asStateFlow()

    private val _availableVoices = MutableStateFlow<List<TtsVoiceOption>>(emptyList())
    val availableVoices: StateFlow<List<TtsVoiceOption>> = _availableVoices.asStateFlow()

    private val _currentEngineLabel = MutableStateFlow("System Default")
    val currentEngineLabel: StateFlow<String> = _currentEngineLabel.asStateFlow()

    init {
        initEngine("")
    }

    private fun initEngine(enginePackage: String) {
        val prev = tts
        tts = null
        isReady = false
        runCatching {
            prev?.stop()
            prev?.shutdown()
        }
        activeEnginePackage = enginePackage
        _engineStatus.value = if (enginePackage.isBlank()) {
            "Starting default speech engine..."
        } else {
            "Switching speech engine..."
        }
        try {
            tts = if (enginePackage.isBlank()) {
                TextToSpeech(appContext, this)
            } else {
                TextToSpeech(appContext, this, enginePackage)
            }
        } catch (t: Throwable) {
            tts = null
            isReady = false
            _engineStatus.value = "Speech engine unavailable right now."
            SafeErrorHandler.reportError(appContext, "speech voice", t, speak = false)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isReady = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    _isSpeaking.value = true
                }

                override fun onDone(utteranceId: String?) {
                    _isSpeaking.value = false
                    dispatchUtteranceDone(utteranceId)
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                    dispatchUtteranceDone(utteranceId)
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    _isSpeaking.value = false
                    dispatchUtteranceDone(utteranceId)
                }
            })
            refreshEnginesAndVoices()
            checkLanguageSupport()
            applySettingsInternal(currentSettings)
        } else {
            isReady = false
            // If a custom engine failed to start, fall back cleanly to system default
            if (activeEnginePackage.isNotBlank()) {
                _engineStatus.value = "Selected engine failed to start. Returning to default engine."
                initEngine("")
            } else {
                _engineStatus.value = "No speech voice installed on this device"
            }
        }
    }

    fun refreshEnginesAndVoices() {
        val engine = tts
        val discovered = linkedMapOf<String, TtsEngineOption>()
        runCatching {
            engine?.engines?.forEach { info ->
                if (!info.name.isNullOrBlank()) {
                    discovered[info.name] = TtsEngineOption(
                        packageName = info.name,
                        label = info.label?.takeIf { it.isNotBlank() } ?: info.name
                    )
                }
            }
        }
        runCatching {
            val intent = Intent(TextToSpeech.Engine.INTENT_ACTION_TTS_SERVICE)
            val resolved = appContext.packageManager.queryIntentServices(intent, PackageManager.MATCH_ALL)
            resolved.forEach { ri ->
                val pkg = ri.serviceInfo?.packageName.orEmpty()
                if (pkg.isNotBlank() && !discovered.containsKey(pkg)) {
                    val label = ri.loadLabel(appContext.packageManager).toString().ifBlank { pkg }
                    discovered[pkg] = TtsEngineOption(pkg, label)
                }
            }
        }
        _availableEngines.value = discovered.values.sortedBy { it.label.lowercase() }

        val effectivePkg = activeEnginePackage.ifBlank { engine?.defaultEngine.orEmpty() }
        _currentEngineLabel.value = discovered[effectivePkg]?.label
            ?: if (effectivePkg.isBlank()) "System Default" else effectivePkg

        val voiceList = mutableListOf<TtsVoiceOption>()
        runCatching {
            engine?.voices?.forEach { v: Voice ->
                val loc = v.locale ?: return@forEach
                val tag = loc.toLanguageTag()
                val lang = loc.language.lowercase()
                val isTe = lang == "te"
                val isEn = lang == "en"
                if (isTe || isEn || voiceList.size < 40) {
                    val offline = !v.isNetworkConnectionRequired
                    val region = loc.displayCountry.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                    val label = "${loc.displayLanguage}$region • ${v.name.substringAfterLast('-')}"
                    voiceList.add(
                        TtsVoiceOption(
                            name = v.name,
                            localeTag = tag,
                            displayName = label,
                            isTelugu = isTe,
                            isEnglish = isEn,
                            isOffline = offline
                        )
                    )
                }
            }
        }
        _availableVoices.value = voiceList.sortedWith(
            compareByDescending<TtsVoiceOption> { it.isTelugu }
                .thenByDescending { it.isEnglish }
                .thenByDescending { it.isOffline }
                .thenBy { it.displayName.lowercase() }
        )
    }

    private fun checkLanguageSupport() {
        val teResult = tts?.isLanguageAvailable(Locale("te", "IN")) ?: TextToSpeech.LANG_MISSING_DATA
        val hasTeluguVoice = _availableVoices.value.any { it.isTelugu }
        _teluguAvailable.value = teResult >= TextToSpeech.LANG_AVAILABLE || hasTeluguVoice
    }

    fun applySettings(settings: SpeechSettings) {
        val previousEngine = currentSettings.ttsEnginePackage
        currentSettings = settings
        if (settings.ttsEnginePackage != previousEngine) {
            initEngine(settings.ttsEnginePackage)
            return
        }
        applySettingsInternal(settings)
    }

    private fun applySettingsInternal(settings: SpeechSettings) {
        val engine = tts ?: return
        if (!isReady) return

        // Prefer explicitly picked voice if it exists on this engine
        var appliedCustomVoice = false
        if (settings.ttsVoiceName.isNotBlank()) {
            val match = runCatching {
                engine.voices?.firstOrNull { it.name == settings.ttsVoiceName }
            }.getOrNull()
            if (match != null) {
                val res = runCatching { engine.voice = match }.isSuccess
                if (res) {
                    appliedCustomVoice = true
                    _engineStatus.value = "${_currentEngineLabel.value} • ${match.locale.displayLanguage}"
                }
            }
        }

        if (!appliedCustomVoice) {
            val locale = when (SpeechLanguage.fromCode(settings.languageCode)) {
                SpeechLanguage.TELUGU -> Locale("te", "IN")
                SpeechLanguage.ENGLISH -> Locale.US
            }
            val langResult = engine.setLanguage(locale)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                if (locale.language == "te") {
                    _teluguAvailable.value = false
                    _engineStatus.value = "${_currentEngineLabel.value} • Telugu pack missing, using English"
                } else {
                    _engineStatus.value = "${_currentEngineLabel.value} • Ready"
                }
                engine.setLanguage(Locale.US)
            } else {
                _engineStatus.value = if (locale.language == "te") {
                    "${_currentEngineLabel.value} • Telugu (తెలుగు)"
                } else {
                    "${_currentEngineLabel.value} • English"
                }
            }
        }

        runCatching { engine.setSpeechRate(settings.speechRate.coerceIn(0.4f, 2.5f)) }
        runCatching { engine.setPitch(settings.speechPitch.coerceIn(0.5f, 2.0f)) }
    }

    fun speak(
        text: String,
        flushQueue: Boolean = true,
        recordAsLast: Boolean = true,
        delayMs: Long = 0L
    ) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        if (recordAsLast) _lastSpokenText.value = cleaned
        if (delayMs > 0L) {
            scope.launch {
                delay(delayMs)
                speakNow(cleaned, flushQueue)
            }
        } else {
            speakNow(cleaned, flushQueue)
        }
    }

    private fun speakNow(cleaned: String, flushQueue: Boolean, onDone: (() -> Unit)? = null) {
        val engine = tts
        if (engine == null || !isReady) {
            onDone?.invoke()
            return
        }
        val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val params = Bundle()
        val id = UUID.randomUUID().toString()
        if (onDone != null) {
            synchronized(utteranceCallbacks) {
                utteranceCallbacks[id] = onDone
            }
        }
        try {
            engine.speak(cleaned, queueMode, params, id)
        } catch (t: Throwable) {
            _isSpeaking.value = false
            if (onDone != null) {
                synchronized(utteranceCallbacks) { utteranceCallbacks.remove(id) }
                onDone()
            }
            SafeErrorHandler.reportError(appContext, "speech voice", t, speak = false)
        }
    }

    private fun dispatchUtteranceDone(utteranceId: String?) {
        utteranceId ?: return
        val cb = synchronized(utteranceCallbacks) {
            utteranceCallbacks.remove(utteranceId)
        } ?: return
        scope.launch { cb() }
    }

    /**
     * Speaks a Grantha shloka or pada using an isolated speech rate and preferred language/voice
     * without changing the screen reader's global settings.
     */
    fun speakForBook(
        text: String,
        rate: Float,
        preferredLocaleTag: String,
        preferredVoiceName: String = "",
        flushQueue: Boolean = true,
        onDone: (() -> Unit)? = null
    ) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) {
            onDone?.invoke()
            return
        }
        val engine = tts
        if (engine == null || !isReady) {
            onDone?.invoke()
            return
        }
        _lastSpokenText.value = cleaned
        val clampedRate = rate.coerceIn(0.35f, 2.2f)
        engine.setSpeechRate(clampedRate)

        var voiceApplied = false
        if (preferredVoiceName.isNotBlank()) {
            val match = runCatching {
                engine.voices?.firstOrNull { it.name == preferredVoiceName }
            }.getOrNull()
            if (match != null) {
                voiceApplied = runCatching { engine.voice = match }.isSuccess
            }
        }
        if (!voiceApplied && preferredLocaleTag.isNotBlank()) {
            val locale = Locale.forLanguageTag(preferredLocaleTag)
            val avail = runCatching { engine.isLanguageAvailable(locale) }.getOrDefault(TextToSpeech.LANG_MISSING_DATA)
            if (avail >= TextToSpeech.LANG_AVAILABLE) {
                runCatching { engine.setLanguage(locale) }
            } else if (preferredLocaleTag.startsWith("sa", ignoreCase = true)) {
                // Fallback order for Sanskrit: Hindi voice (best Devanagari pronunciation) -> Telugu -> default
                val hiAvail = runCatching { engine.isLanguageAvailable(Locale("hi", "IN")) }.getOrDefault(TextToSpeech.LANG_MISSING_DATA)
                val teAvail = runCatching { engine.isLanguageAvailable(Locale("te", "IN")) }.getOrDefault(TextToSpeech.LANG_MISSING_DATA)
                when {
                    hiAvail >= TextToSpeech.LANG_AVAILABLE -> runCatching { engine.setLanguage(Locale("hi", "IN")) }
                    teAvail >= TextToSpeech.LANG_AVAILABLE -> runCatching { engine.setLanguage(Locale("te", "IN")) }
                }
            } else if (preferredLocaleTag.startsWith("te", ignoreCase = true)) {
                val teAvail = runCatching { engine.isLanguageAvailable(Locale("te", "IN")) }.getOrDefault(TextToSpeech.LANG_MISSING_DATA)
                if (teAvail >= TextToSpeech.LANG_AVAILABLE) {
                    runCatching { engine.setLanguage(Locale("te", "IN")) }
                }
            }
        }
        speakNow(cleaned, flushQueue = flushQueue, onDone = onDone)
    }

    fun restoreGlobalSpeechSettings() {
        applySettingsInternal(currentSettings)
    }

    /**
     * Speaks both a Telugu sentence and an English sentence so the user can test
     * the chosen TTS engine & voice immediately.
     */
    fun speakBilingualTest() {
        val engine = tts
        if (engine == null || !isReady) return
        val savedVoice = engine.voice
        val savedLang = engine.language
        val englishText = "Hello! MyScreenReader is testing this speech voice in English."
        val teluguText = "నమస్కారం! మై స్క్రీన్ రీడర్ తెలుగు భాషను పరీక్షిస్తోంది."

        // Speak English first
        engine.setLanguage(Locale.US)
        speakNow(englishText, flushQueue = true)

        // Attempt Telugu sentence cleanly after English
        val teResult = engine.isLanguageAvailable(Locale("te", "IN"))
        if (teResult >= TextToSpeech.LANG_AVAILABLE) {
            scope.launch {
                delay(2400L)
                engine.setLanguage(Locale("te", "IN"))
                speakNow(teluguText, flushQueue = false)
                delay(2600L)
                // Restore configured voice/language
                if (savedVoice != null) {
                    runCatching { engine.voice = savedVoice }
                } else if (savedLang != null) {
                    runCatching { engine.setLanguage(savedLang) }
                }
                applySettingsInternal(currentSettings)
            }
        } else {
            scope.launch {
                delay(2200L)
                speakNow("Telugu voice is not installed on this engine. Please install Telugu voice data or choose another engine.", flushQueue = false)
                applySettingsInternal(currentSettings)
            }
        }
        _lastSpokenText.value = "$englishText / $teluguText"
    }

    fun speakSequence(items: List<String>) {
        if (items.isEmpty()) return
        stop()
        items.forEachIndexed { index, item ->
            speak(item, flushQueue = (index == 0), recordAsLast = (index == items.lastIndex))
        }
    }

    fun repeatLast() {
        val last = _lastSpokenText.value
        if (last.isNotBlank()) speak(last, flushQueue = true, recordAsLast = false)
    }

    fun spellLast() {
        val word = _lastSpokenText.value.split(Regex("\\s+")).firstOrNull().orEmpty()
        if (word.isEmpty()) {
            speak("Nothing to spell yet.", recordAsLast = false)
            return
        }
        val spelled = word.toCharArray().joinToString(separator = ", ") { ch ->
            when {
                ch == ' ' -> "space"
                ch == '.' -> "period"
                ch == ',' -> "comma"
                ch == '?' -> "question mark"
                ch == '!' -> "exclamation mark"
                ch.isUpperCase() -> "capital $ch"
                else -> ch.toString()
            }
        }
        speak("Spelling $word: $spelled", flushQueue = true, recordAsLast = false)
    }

    fun stop() {
        synchronized(utteranceCallbacks) {
            utteranceCallbacks.clear()
        }
        runCatching { tts?.stop() }
        _isSpeaking.value = false
    }

    fun shutdown() {
        synchronized(utteranceCallbacks) {
            utteranceCallbacks.clear()
        }
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
        tts = null
        isReady = false
    }
}
