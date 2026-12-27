package com.example.core

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.example.data.model.SpeechLanguage
import com.example.data.model.VoiceCommandBinding
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Real Android SpeechRecognizer wrapper preferring offline recognition when available,
 * with configurable wake-word stripping and custom phrase matching.
 */
class VoiceCommandManager(
    context: Context,
    private val onCommandMatched: (VoiceCommandBinding, String) -> Unit,
    private val onDictationText: (String) -> Unit,
    private val onNoMatch: ((String) -> Unit)? = null
) {
    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null
    private var isDictationMode = false
    private var activeCommands: List<VoiceCommandBinding> = emptyList()
    private var wakeWord: String = "reader"

    private val _isListening = MutableStateFlow(false)
    val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

    private val _lastHeardText = MutableStateFlow("")
    val lastHeardText: StateFlow<String> = _lastHeardText.asStateFlow()

    private val _statusMessage = MutableStateFlow("Tap Listen to speak a command")
    val statusMessage: StateFlow<String> = _statusMessage.asStateFlow()

    fun updateConfig(commands: List<VoiceCommandBinding>, wakeWord: String) {
        activeCommands = commands
        this.wakeWord = normalizePhrase(wakeWord)
    }

    fun startListening(language: SpeechLanguage, dictationMode: Boolean = false) {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            _statusMessage.value = "Voice listening is not available on this phone."
            return
        }
        isDictationMode = dictationMode
        stopListening()

        runCatching {
            val sr = SpeechRecognizer.createSpeechRecognizer(appContext)
            recognizer = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _isListening.value = true
                    _statusMessage.value = if (dictationMode) "Listening for typing..." else "Listening for voice command..."
                }

                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    _isListening.value = false
                }

                override fun onError(error: Int) {
                    _isListening.value = false
                    _statusMessage.value = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH -> "Did not catch that. Please try again."
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "Stopped listening. Nothing heard."
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is needed."
                        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                            "Offline voice pack may be needed for this language."
                        else -> "Voice listener stopped."
                    }
                }

                override fun onResults(results: Bundle?) {
                    _isListening.value = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                        .map { it.trim() }
                        .filter { it.isNotEmpty() }
                    val heard = matches.firstOrNull().orEmpty()
                    if (heard.isEmpty()) return
                    _lastHeardText.value = heard
                    if (isDictationMode) {
                        _statusMessage.value = "Typed: $heard"
                        onDictationText(heard)
                    } else {
                        handleVoiceCommandCandidates(matches)
                    }
                }

                override fun onPartialResults(partialResults: Bundle?) {
                    val heard = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty()
                    if (heard.isNotBlank()) _lastHeardText.value = heard
                }

                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE,
                    if (language == SpeechLanguage.TELUGU) "te-IN" else "en-US"
                )
                // Prefer offline recognition pack when installed
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            }
            sr.startListening(intent)
        }.onFailure {
            _isListening.value = false
            _statusMessage.value = "Could not start microphone."
        }
    }

    private fun handleVoiceCommandCandidates(candidates: List<String>) {
        val primary = candidates.firstOrNull().orEmpty()
        val matched = findBestMatch(candidates, activeCommands, wakeWord)
        if (matched != null) {
            _statusMessage.value = "Running command: \"${matched.phrase}\""
            onCommandMatched(matched, primary)
        } else {
            _statusMessage.value = "Heard \"$primary\", no saved command matched."
            onNoMatch?.invoke(primary)
        }
    }

    fun stopListening() {
        runCatching {
            recognizer?.stopListening()
            recognizer?.cancel()
            recognizer?.destroy()
        }
        recognizer = null
        _isListening.value = false
    }

    companion object {
        private val stripPunctRegex = runCatching { Regex("[.,?!;:\"'`।॥—–\\-()\\[\\]{}]") }.getOrNull()
        private val spaceRegex = runCatching { Regex("\\s+") }.getOrNull()

        fun normalizePhrase(input: String): String {
            var s = input
                .replace("\u200C", "")
                .replace("\u200D", "")
                .lowercase(Locale.getDefault())
                .trim()
            val punctRx = stripPunctRegex
            if (punctRx != null) {
                s = runCatching { s.replace(punctRx, " ") }.getOrDefault(s)
            }
            val spRx = spaceRegex
            if (spRx != null) {
                s = runCatching { s.replace(spRx, " ") }.getOrDefault(s)
            }
            return s.trim()
        }

        fun findBestMatch(
            heardCandidates: List<String>,
            commands: List<VoiceCommandBinding>,
            wakeWord: String = ""
        ): VoiceCommandBinding? {
            if (heardCandidates.isEmpty() || commands.isEmpty()) return null
            val normWake = normalizePhrase(wakeWord)
            val normalizedCommands = commands
                .mapNotNull { cmd ->
                    val p = normalizePhrase(cmd.phrase)
                    if (p.isEmpty()) null else cmd to p
                }
                .sortedByDescending { it.second.length }

            val cleanedCandidates = heardCandidates.map { raw ->
                val n = normalizePhrase(raw)
                val stripped = if (normWake.isNotBlank() && n.startsWith(normWake)) {
                    n.removePrefix(normWake).trim()
                } else n
                n to stripped
            }

            // Priority 1: Exact match against any candidate
            for ((cmd, phrase) in normalizedCommands) {
                if (cleanedCandidates.any { (full, stripped) -> full == phrase || stripped == phrase }) {
                    return cmd
                }
            }
            // Priority 2: Contains match (longest saved phrase wins)
            for ((cmd, phrase) in normalizedCommands) {
                if (cleanedCandidates.any { (full, stripped) -> full.contains(phrase) || stripped.contains(phrase) }) {
                    return cmd
                }
            }
            return null
        }
    }
}
