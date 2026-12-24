package com.example.core

import android.content.Context
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.data.model.SpeechLanguage
import com.example.data.model.SpeechSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.UUID

class TtsManager(context: Context) : TextToSpeech.OnInitListener {

    private val appContext = context.applicationContext
    private var tts: TextToSpeech? = null
    private var isReady = false
    private var currentSettings = SpeechSettings()

    private val _lastSpokenText = MutableStateFlow("Ready to speak")
    val lastSpokenText: StateFlow<String> = _lastSpokenText.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _teluguAvailable = MutableStateFlow(false)
    val teluguAvailable: StateFlow<Boolean> = _teluguAvailable.asStateFlow()

    private val _engineStatus = MutableStateFlow("Starting speech voice...")
    val engineStatus: StateFlow<String> = _engineStatus.asStateFlow()

    init {
        tts = TextToSpeech(appContext, this)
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
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    _isSpeaking.value = false
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    _isSpeaking.value = false
                }
            })
            checkLanguageSupport()
            applySettings(currentSettings)
            _engineStatus.value = "Speech voice ready"
        } else {
            isReady = false
            _engineStatus.value = "No speech voice installed on this device"
        }
    }

    private fun checkLanguageSupport() {
        val teResult = tts?.isLanguageAvailable(Locale("te", "IN")) ?: TextToSpeech.LANG_MISSING_DATA
        _teluguAvailable.value = teResult >= TextToSpeech.LANG_AVAILABLE
    }

    fun applySettings(settings: SpeechSettings) {
        currentSettings = settings
        val engine = tts ?: return
        if (!isReady) return
        val locale = when (SpeechLanguage.fromCode(settings.languageCode)) {
            SpeechLanguage.TELUGU -> Locale("te", "IN")
            SpeechLanguage.ENGLISH -> Locale.US
        }
        val langResult = engine.setLanguage(locale)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            // Fall back safely to English while informing UI status
            if (locale.language == "te") {
                _teluguAvailable.value = false
                _engineStatus.value = "Telugu voice pack missing; using English. Install Telugu in Phone TTS Settings."
            }
            engine.setLanguage(Locale.US)
        } else {
            _engineStatus.value = if (locale.language == "te") {
                "Speaking in Telugu (తెలుగు)"
            } else {
                "Speaking in English"
            }
        }
        engine.setSpeechRate(settings.speechRate.coerceIn(0.4f, 2.5f))
        engine.setPitch(settings.speechPitch.coerceIn(0.5f, 2.0f))
    }

    fun speak(text: String, flushQueue: Boolean = true, recordAsLast: Boolean = true) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        if (recordAsLast) _lastSpokenText.value = cleaned
        val engine = tts
        if (engine == null || !isReady) return
        val queueMode = if (flushQueue) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
        val params = Bundle()
        engine.speak(cleaned, queueMode, params, UUID.randomUUID().toString())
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
        tts?.stop()
        _isSpeaking.value = false
    }

    fun shutdown() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        isReady = false
    }
}
