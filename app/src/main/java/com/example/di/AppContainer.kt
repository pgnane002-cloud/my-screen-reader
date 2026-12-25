package com.example.di

import android.content.Context
import com.example.core.AccessibilityActionExecutor
import com.example.core.AppUpdater
import com.example.core.AutomationRecorder
import com.example.core.EarconSoundEngine
import com.example.core.GestureRecognitionEngine
import com.example.core.HapticAudioEngine
import com.example.core.SensorGestureDetector
import com.example.core.TtsManager
import com.example.core.VoiceCommandManager
import com.example.data.DeviceInfoProvider
import com.example.data.PreferencesRepository
import com.example.data.model.AutomationRoutine
import com.example.data.model.BuiltInAction
import com.example.data.model.DefaultBindings
import com.example.data.model.FocusSettings
import com.example.data.model.GestureBinding
import com.example.data.model.GestureType
import com.example.data.model.SoundFeedbackSettings
import com.example.data.model.SpeechLanguage
import com.example.data.model.SpeechSettings
import com.example.data.model.VoiceCommandBinding
import com.example.service.ScreenReaderAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val preferencesRepository = PreferencesRepository(appContext)
    val deviceInfoProvider = DeviceInfoProvider(appContext)
    val ttsManager = TtsManager(appContext)
    val hapticAudioEngine = HapticAudioEngine(appContext)
    val earconSoundEngine = EarconSoundEngine(appContext, hapticAudioEngine)
    val gestureRecognitionEngine = GestureRecognitionEngine()
    val automationRecorder = AutomationRecorder()
    val appUpdater = AppUpdater(appContext, ttsManager)

    private val _currentSpeechSettings = MutableStateFlow(SpeechSettings())
    val currentSpeechSettings: StateFlow<SpeechSettings> = _currentSpeechSettings.asStateFlow()

    private val _currentSoundFeedbackSettings = MutableStateFlow(SoundFeedbackSettings())
    val currentSoundFeedbackSettings: StateFlow<SoundFeedbackSettings> = _currentSoundFeedbackSettings.asStateFlow()

    private val _currentFocusSettings = MutableStateFlow(FocusSettings())
    val currentFocusSettings: StateFlow<FocusSettings> = _currentFocusSettings.asStateFlow()

    private val _currentGestureBindings = MutableStateFlow(DefaultBindings.gestures())
    val currentGestureBindings: StateFlow<Map<String, GestureBinding>> = _currentGestureBindings.asStateFlow()

    private val _currentVoiceCommands = MutableStateFlow(DefaultBindings.voiceCommands())
    val currentVoiceCommands: StateFlow<List<VoiceCommandBinding>> = _currentVoiceCommands.asStateFlow()

    private val _currentRoutines = MutableStateFlow<List<AutomationRoutine>>(emptyList())
    val currentRoutines: StateFlow<List<AutomationRoutine>> = _currentRoutines.asStateFlow()

    private val _windowBrightness = MutableStateFlow(0.8f)
    val windowBrightness: StateFlow<Float> = _windowBrightness.asStateFlow()

    val voiceCommandManager: VoiceCommandManager = VoiceCommandManager(
        context = appContext,
        onCommandMatched = { cmd, _ ->
            appScope.launch {
                val binding = GestureBinding(
                    gestureId = GestureType.VOICE_COMMAND.id,
                    actionId = cmd.actionId,
                    targetLabel = cmd.targetLabel,
                    targetValue = cmd.targetValue,
                    isCustomRoutine = cmd.isCustomRoutine
                )
                actionExecutor.executeBinding(binding, _currentRoutines.value)
            }
        },
        onDictationText = { text ->
            val inserted = ScreenReaderAccessibilityService.activeService.value?.insertText(text) == true
            ttsManager.speak(if (inserted) "Typed: $text" else "Heard: $text")
        }
    )

    val actionExecutor: AccessibilityActionExecutor = AccessibilityActionExecutor(
        context = appContext,
        ttsManager = ttsManager,
        hapticAudioEngine = hapticAudioEngine,
        deviceInfoProvider = deviceInfoProvider,
        onStartVoiceTyping = {
            voiceCommandManager.startListening(
                language = SpeechLanguage.fromCode(_currentSpeechSettings.value.languageCode),
                dictationMode = true
            )
        },
        onBrightnessDelta = { delta ->
            _windowBrightness.value = (_windowBrightness.value + delta).coerceIn(0.15f, 1.0f)
        }
    )

    val sensorGestureDetector = SensorGestureDetector(appContext) { gestureType ->
        if (_currentSpeechSettings.value.motionGesturesEnabled) {
            handleGesture(gestureType)
        }
    }

    init {
        appScope.launch {
            preferencesRepository.speechSettings.collect { settings ->
                _currentSpeechSettings.value = settings
                ttsManager.applySettings(settings)
                hapticAudioEngine.hapticsEnabled = settings.hapticEnabled
                hapticAudioEngine.soundEnabled = settings.soundFeedbackEnabled
                earconSoundEngine.masterSoundAllowed = settings.soundFeedbackEnabled
                voiceCommandManager.updateConfig(_currentVoiceCommands.value, settings.wakeWord)
                ScreenReaderAccessibilityService.activeService.value?.applyExploreByTouchFlag(settings.exploreByTouchEnabled)
            }
        }
        appScope.launch {
            preferencesRepository.soundFeedbackSettings.collect { sound ->
                _currentSoundFeedbackSettings.value = sound
                earconSoundEngine.settings = sound
            }
        }
        appScope.launch {
            preferencesRepository.focusSettings.collect { focus ->
                _currentFocusSettings.value = focus
                ScreenReaderAccessibilityService.activeService.value?.applyFocusSettings(focus)
            }
        }
        appScope.launch {
            preferencesRepository.gestureBindings.collect { map ->
                _currentGestureBindings.value = map
            }
        }
        appScope.launch {
            preferencesRepository.voiceCommands.collect { cmds ->
                _currentVoiceCommands.value = cmds
                voiceCommandManager.updateConfig(cmds, _currentSpeechSettings.value.wakeWord)
            }
        }
        appScope.launch {
            preferencesRepository.routines.collect { list ->
                _currentRoutines.value = list
            }
        }
    }

    fun handleGesture(gestureType: GestureType) {
        val binding = _currentGestureBindings.value[gestureType.id]
            ?: GestureBinding(gestureType.id, BuiltInAction.NONE.id)
        if (!binding.isCustomRoutine && binding.actionId == BuiltInAction.NONE.id) {
            return
        }
        appScope.launch {
            actionExecutor.executeBinding(binding, _currentRoutines.value)
        }
    }
}
