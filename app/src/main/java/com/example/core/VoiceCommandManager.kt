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
    private val onDictationText: (String) -> Unit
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
        this.wakeWord = wakeWord.trim().lowercase(Locale.getDefault())
    }

    fun startListening(language: SpeechLanguage, dictationMode: Boolean = false) {
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            _statusMessage.value = "Speech recognition is not available on this phone."
            return
        }
        isDictationMode = dictationMode
        stopListening()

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
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission is required."
                    SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                        "Offline speech pack may be needed for this language."
                    else -> "Voice listener stopped."
                }
            }

            override fun onResults(results: Bundle?) {
                _isListening.value = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                val heard = matches.firstOrNull().orEmpty().trim()
                if (heard.isEmpty()) return
                _lastHeardText.value = heard
                if (isDictationMode) {
                    _statusMessage.value = "Typed: $heard"
                    onDictationText(heard)
                } else {
                    handleVoiceCommand(heard)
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
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        sr.startListening(intent)
    }

    private fun handleVoiceCommand(rawHeard: String) {
        val normalized = rawHeard.lowercase(Locale.getDefault())
        val cleaned = if (wakeWord.isNotBlank() && normalized.startsWith(wakeWord)) {
            normalized.removePrefix(wakeWord).trim(' ', ',', '.')
        } else {
            normalized
        }
        val matched = activeCommands.firstOrNull { cmd ->
            val phrase = cmd.phrase.trim().lowercase(Locale.getDefault())
            phrase.isNotEmpty() && (cleaned.contains(phrase) || normalized.contains(phrase))
        }
        if (matched != null) {
            _statusMessage.value = "Running voice command: \"${matched.phrase}\""
            onCommandMatched(matched, rawHeard)
        } else {
            _statusMessage.value = "Heard \"$rawHeard\", no matching command found."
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
}
