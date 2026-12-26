package com.example.grantha

import com.example.core.EarconSoundEngine
import com.example.core.TtsManager
import com.example.data.model.EarconType
import com.example.data.model.GranthaLanguage
import com.example.data.model.GranthaReaderMode
import com.example.data.model.GranthaSettings
import com.example.data.model.GranthaShloka
import com.example.data.model.GranthaVoiceChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Audio playback controller for Grantha Library Reading Mode:
 * - Normal single-shloka & continuous Play All / Pause / Stop
 * - Slow pada-by-pada reading on double tap
 * - Vallaveyu / Memorise mode (speak -> silent gap 2..10s -> repeat 1/3/5/11 times -> auto next)
 * - Pooja mode (tap anywhere or press volume key -> next namam only, zero extra words)
 */
class GranthaPlayerController(
    private val ttsManager: TtsManager,
    private val earconSoundEngine: EarconSoundEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var playJob: Job? = null

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    private val _statusLine = MutableStateFlow("")
    val statusLine: StateFlow<String> = _statusLine.asStateFlow()

    private val _currentRepeatNum = MutableStateFlow(0)
    val currentRepeatNum: StateFlow<Int> = _currentRepeatNum.asStateFlow()

    private var activeShlokas: List<GranthaShloka> = emptyList()
    private var activeLanguage: GranthaLanguage = GranthaLanguage.SANSKRIT
    private var activeSettings: GranthaSettings = GranthaSettings()
    private var onIndexAdvanced: (Int) -> Unit = {}

    fun configure(
        shlokas: List<GranthaShloka>,
        language: GranthaLanguage,
        settings: GranthaSettings,
        onIndexChanged: (Int) -> Unit
    ) {
        activeShlokas = shlokas
        activeLanguage = language
        activeSettings = settings
        onIndexAdvanced = onIndexChanged
    }

    fun speakShloka(
        shloka: GranthaShloka,
        mode: GranthaReaderMode,
        settings: GranthaSettings = activeSettings,
        includeMeaning: Boolean = false
    ) {
        stopPlayback(restoreVoice = false)
        activeSettings = settings

        val textToRead = when {
            mode == GranthaReaderMode.POOJA -> shloka.text
            includeMeaning && shloka.meaning.isNotBlank() -> shloka.meaning
            else -> "${shloka.label}. ${shloka.text}"
        }
        _statusLine.value = if (mode == GranthaReaderMode.POOJA) {
            shloka.label
        } else if (includeMeaning) {
            "Reading meaning for ${shloka.label}"
        } else {
            "Reading ${shloka.label}"
        }
        ttsManager.speakForBook(
            text = textToRead,
            rate = settings.speechRate,
            preferredLocaleTag = resolveLocaleTag(settings, includeMeaning),
            preferredVoiceName = settings.customVoiceName,
            flushQueue = true
        )
    }

    fun speakPadaByPadaSlow(
        shloka: GranthaShloka,
        settings: GranthaSettings = activeSettings
    ) {
        stopPlayback(restoreVoice = false)
        activeSettings = settings
        val padas = shloka.padas.ifEmpty { listOf(shloka.text) }
        val slowRate = (settings.speechRate * 0.62f).coerceIn(0.4f, 0.9f)
        val localeTag = resolveLocaleTag(settings, isMeaning = false)

        _isPlaying.value = true
        _isPaused.value = false
        playJob = scope.launch {
            for ((idx, pada) in padas.withIndex()) {
                _statusLine.value = "Slow pada ${idx + 1} of ${padas.size}"
                speakAndWait(
                    text = pada,
                    rate = slowRate,
                    localeTag = localeTag,
                    voiceName = settings.customVoiceName
                )
                if (idx < padas.lastIndex) {
                    delay(850L)
                }
            }
            _isPlaying.value = false
            _statusLine.value = "Finished slow reading"
        }
    }

    fun startPlayAll(
        startIndex: Int,
        mode: GranthaReaderMode,
        settings: GranthaSettings = activeSettings
    ) {
        if (activeShlokas.isEmpty()) return
        stopPlayback(restoreVoice = false)
        activeSettings = settings
        _isPlaying.value = true
        _isPaused.value = false

        val localeTag = resolveLocaleTag(settings, isMeaning = false)
        val totalRepeats = if (mode == GranthaReaderMode.MEMORISE) settings.memoriseRepeats.coerceIn(1, 11) else 1
        val gapMs = if (mode == GranthaReaderMode.MEMORISE) settings.memoriseGapSeconds.coerceIn(2, 10) * 1000L else 600L

        playJob = scope.launch {
            var idx = startIndex.coerceIn(0, activeShlokas.lastIndex)
            while (idx in activeShlokas.indices) {
                val shloka = activeShlokas[idx]
                onIndexAdvanced(idx)

                for (rep in 1..totalRepeats) {
                    _currentRepeatNum.value = rep
                    _statusLine.value = if (mode == GranthaReaderMode.MEMORISE) {
                        "${shloka.label} • Repeat $rep of $totalRepeats"
                    } else {
                        "Playing ${shloka.label} of ${activeShlokas.size}"
                    }
                    val spoken = if (mode == GranthaReaderMode.POOJA) {
                        shloka.text
                    } else {
                        "${shloka.label}. ${shloka.text}"
                    }
                    speakAndWait(
                        text = spoken,
                        rate = settings.speechRate,
                        localeTag = localeTag,
                        voiceName = settings.customVoiceName
                    )

                    if (mode == GranthaReaderMode.MEMORISE) {
                        _statusLine.value = "Your turn — repeat aloud (${settings.memoriseGapSeconds}s)"
                        delay(gapMs)
                        earconSoundEngine.play(EarconType.FOCUS_NEXT)
                    } else {
                        delay(gapMs)
                    }
                }
                idx++
            }
            _currentRepeatNum.value = 0
            _isPlaying.value = false
            _isPaused.value = false
            _statusLine.value = "Finished reading book"
            earconSoundEngine.play(EarconType.BOUNDARY)
        }
    }

    fun pause() {
        playJob?.cancel()
        playJob = null
        ttsManager.stop()
        _isPlaying.value = false
        _isPaused.value = true
        _statusLine.value = "Paused"
    }

    fun stopPlayback(restoreVoice: Boolean = true) {
        playJob?.cancel()
        playJob = null
        ttsManager.stop()
        _isPlaying.value = false
        _isPaused.value = false
        _currentRepeatNum.value = 0
        if (restoreVoice) {
            _statusLine.value = ""
            ttsManager.restoreGlobalSpeechSettings()
        }
    }

    private suspend fun speakAndWait(
        text: String,
        rate: Float,
        localeTag: String,
        voiceName: String
    ) {
        val done = kotlinx.coroutines.CompletableDeferred<Unit>()
        ttsManager.speakForBook(
            text = text,
            rate = rate,
            preferredLocaleTag = localeTag,
            preferredVoiceName = voiceName,
            flushQueue = true,
            onDone = { if (!done.isCompleted) done.complete(Unit) }
        )
        done.await()
    }

    private fun resolveLocaleTag(settings: GranthaSettings, isMeaning: Boolean): String {
        val choice = GranthaVoiceChoice.fromId(settings.voiceChoiceId)
        return when (choice) {
            GranthaVoiceChoice.TELUGU -> "te-IN"
            GranthaVoiceChoice.SANSKRIT -> "sa-IN"
            GranthaVoiceChoice.SYSTEM_DEFAULT -> ""
            GranthaVoiceChoice.AUTO -> when {
                isMeaning && activeLanguage == GranthaLanguage.BILINGUAL -> "te-IN"
                activeLanguage == GranthaLanguage.TELUGU -> "te-IN"
                else -> "sa-IN"
            }
        }
    }
}
