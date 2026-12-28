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
import com.example.data.model.CustomExtension
import com.example.data.model.DefaultBindings
import com.example.data.model.DirectTouchSettings
import com.example.data.model.EarconType
import com.example.data.model.ExtensionApiKeys
import com.example.data.model.FocusSettings
import com.example.data.model.GestureBinding
import com.example.data.model.GestureSensitivity
import com.example.data.model.GestureType
import com.example.data.model.SoundFeedbackSettings
import com.example.data.model.SpeechLanguage
import com.example.data.model.SpeechSettings
import com.example.data.model.VerbositySettings
import com.example.data.model.VoiceCommandBinding
import com.example.grantha.GranthaPlayerController
import com.example.grantha.GranthaRemoteApi
import com.example.grantha.GranthaRepository
import com.example.service.ScreenReaderAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class TestGestureReport(
    val headline: String,
    val detail: String,
    val recognized: Boolean,
    val timestampMs: Long = System.currentTimeMillis()
)

class AppContainer(context: Context) {

    private val appContext = context.applicationContext
    val appScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + com.example.core.SafeErrorHandler.coroutineHandler("app tasks")
    )

    val preferencesRepository = PreferencesRepository(appContext)
    val deviceInfoProvider = DeviceInfoProvider(appContext)
    val ttsManager = TtsManager(appContext)
    val hapticAudioEngine = HapticAudioEngine(appContext)
    val earconSoundEngine = EarconSoundEngine(appContext, hapticAudioEngine)
    val gestureRecognitionEngine = GestureRecognitionEngine()
    val automationRecorder = AutomationRecorder()
    val appUpdater = AppUpdater(appContext, ttsManager)
    val granthaRepository = GranthaRepository(appContext)
    val granthaRemoteApi = GranthaRemoteApi(appContext)
    val granthaPlayerController = GranthaPlayerController(ttsManager, earconSoundEngine)

    @Volatile
    var poojaVolumeKeyHandler: (() -> Unit)? = null

    private val _currentSpeechSettings = MutableStateFlow(SpeechSettings())
    val currentSpeechSettings: StateFlow<SpeechSettings> = _currentSpeechSettings.asStateFlow()

    private val _speechSettingsLoaded = MutableStateFlow(false)
    val speechSettingsLoaded: StateFlow<Boolean> = _speechSettingsLoaded.asStateFlow()

    private val _currentSoundFeedbackSettings = MutableStateFlow(SoundFeedbackSettings())
    val currentSoundFeedbackSettings: StateFlow<SoundFeedbackSettings> = _currentSoundFeedbackSettings.asStateFlow()

    private val _currentFocusSettings = MutableStateFlow(FocusSettings())
    val currentFocusSettings: StateFlow<FocusSettings> = _currentFocusSettings.asStateFlow()

    private val _currentVerbositySettings = MutableStateFlow(VerbositySettings())
    val currentVerbositySettings: StateFlow<VerbositySettings> = _currentVerbositySettings.asStateFlow()

    private val _currentDirectTouchSettings = MutableStateFlow(DirectTouchSettings())
    val currentDirectTouchSettings: StateFlow<DirectTouchSettings> = _currentDirectTouchSettings.asStateFlow()

    private val _currentExtensions = MutableStateFlow<List<CustomExtension>>(emptyList())
    val currentExtensions: StateFlow<List<CustomExtension>> = _currentExtensions.asStateFlow()

    private val _currentExtensionApiKeys = MutableStateFlow(ExtensionApiKeys())
    val currentExtensionApiKeys: StateFlow<ExtensionApiKeys> = _currentExtensionApiKeys.asStateFlow()

    private val _currentGestureBindings = MutableStateFlow(DefaultBindings.gestures())
    val currentGestureBindings: StateFlow<Map<String, GestureBinding>> = _currentGestureBindings.asStateFlow()

    private val _currentVoiceCommands = MutableStateFlow(DefaultBindings.voiceCommands())
    val currentVoiceCommands: StateFlow<List<VoiceCommandBinding>> = _currentVoiceCommands.asStateFlow()

    private val _currentRoutines = MutableStateFlow<List<AutomationRoutine>>(emptyList())
    val currentRoutines: StateFlow<List<AutomationRoutine>> = _currentRoutines.asStateFlow()

    private val _windowBrightness = MutableStateFlow(0.8f)
    val windowBrightness: StateFlow<Float> = _windowBrightness.asStateFlow()

    fun setWindowBrightness(value: Float) {
        _windowBrightness.value = value.coerceIn(0.03f, 1.0f)
    }

    private val activePracticeScreens = mutableSetOf<String>()

    @Volatile
    private var pendingScrollMotion: com.example.service.ScrollMotionSample? = null

    private val _isGestureTestMode = MutableStateFlow(false)
    val isGestureTestMode: StateFlow<Boolean> = _isGestureTestMode.asStateFlow()

    private val _lastTestGestureReport = MutableStateFlow(
        TestGestureReport(
            headline = "Ready to test",
            detail = "Perform any 1, 2, 3, or 4-finger tap or swipe on the screen. No real action will run.",
            recognized = true
        )
    )
    val lastTestGestureReport: StateFlow<TestGestureReport> = _lastTestGestureReport.asStateFlow()

    val voiceCommandManager: VoiceCommandManager = VoiceCommandManager(
        context = appContext,
        onCommandMatched = { cmd, _ ->
            appScope.launch {
                try {
                    when {
                        cmd.isGesture -> {
                            val gesture = GestureType.fromId(cmd.targetValue)
                            if (gesture != null) {
                                val effective = resolveEffectiveBinding(gesture)
                                val label = formatBindingLabel(effective)
                                ttsManager.speak("Running ${gesture.displayName}: $label")
                                actionExecutor.executeBinding(effective, _currentRoutines.value)
                            } else {
                                ttsManager.speak("Saved gesture for ${cmd.phrase} was not found.")
                            }
                        }
                        else -> {
                            val builtIn = BuiltInAction.fromId(cmd.actionId)
                            val label = when {
                                cmd.isCustomRoutine -> "Routine: ${cmd.targetLabel}"
                                cmd.targetLabel.isNotBlank() -> cmd.targetLabel
                                else -> builtIn?.displayName ?: "action"
                            }
                            if (builtIn != BuiltInAction.STOP_SPEAKING) {
                                ttsManager.speak("Running $label")
                            }
                            val binding = GestureBinding(
                                gestureId = GestureType.VOICE_COMMAND.id,
                                actionId = cmd.actionId,
                                targetLabel = cmd.targetLabel,
                                targetValue = cmd.targetValue,
                                isCustomRoutine = cmd.isCustomRoutine
                            )
                            actionExecutor.executeBinding(binding, _currentRoutines.value)
                        }
                    }
                } catch (t: Throwable) {
                    com.example.core.SafeErrorHandler.reportError(
                        appContext,
                        "voice command",
                        t,
                        "Sorry, that voice command could not run."
                    )
                }
            }
        },
        onDictationText = { text ->
            val inserted = ScreenReaderAccessibilityService.activeService.value?.insertText(text) == true
            ttsManager.speak(if (inserted) "Typed: $text" else "Heard: $text")
        },
        onNoMatch = { heard ->
            ttsManager.speak("I heard $heard, no saved command matches.")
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
        },
        apiKeysProvider = { _currentExtensionApiKeys.value },
        routinesProvider = { _currentRoutines.value }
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
                _speechSettingsLoaded.value = true
                ttsManager.applySettings(settings)
                hapticAudioEngine.hapticsEnabled = settings.hapticEnabled
                hapticAudioEngine.soundEnabled = settings.soundFeedbackEnabled
                earconSoundEngine.masterSoundAllowed = settings.soundFeedbackEnabled
                gestureRecognitionEngine.sensitivity = GestureSensitivity.fromId(settings.gestureSensitivityId)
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
            preferencesRepository.verbositySettings.collect { verbosity ->
                _currentVerbositySettings.value = verbosity
                ttsManager.currentVerbositySettings = verbosity
                ScreenReaderAccessibilityService.activeService.value?.applyVerbositySettings(verbosity)
            }
        }
        appScope.launch {
            preferencesRepository.directTouchSettings.collect { dt ->
                _currentDirectTouchSettings.value = dt
                ScreenReaderAccessibilityService.activeService.value?.applyDirectTouchSettings(dt)
            }
        }
        appScope.launch {
            preferencesRepository.extensions.collect { list ->
                _currentExtensions.value = list
            }
        }
        appScope.launch {
            preferencesRepository.extensionApiKeys.collect { keys ->
                _currentExtensionApiKeys.value = keys
            }
        }
        appScope.launch {
            preferencesRepository.migrateGestureDefaultsIfNeeded()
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

    fun enterPracticeMode(screenId: String) {
        val wasEmpty = activePracticeScreens.isEmpty()
        activePracticeScreens.add(screenId)
        _isGestureTestMode.value = true
        gestureRecognitionEngine.clearPendingTap()
        gestureRecognitionEngine.resetActiveTracking()
        if (wasEmpty) {
            ScreenReaderAccessibilityService.activeService.value?.setPracticeRawTouchBypass(true)
        }
    }

    fun exitPracticeMode(screenId: String) {
        activePracticeScreens.remove(screenId)
        val stillActive = activePracticeScreens.isNotEmpty()
        _isGestureTestMode.value = stillActive
        if (!stillActive) {
            ScreenReaderAccessibilityService.activeService.value?.setPracticeRawTouchBypass(false)
        }
    }

    fun setGestureTestMode(enabled: Boolean) {
        if (enabled) enterPracticeMode("gesture_test") else exitPracticeMode("gesture_test")
    }

    fun resolveEffectiveBinding(gestureType: GestureType): GestureBinding {
        val direct = _currentGestureBindings.value[gestureType.id]
            ?: GestureBinding(gestureType.id, BuiltInAction.NONE.id)
        if (!direct.isCustomRoutine && direct.actionId == BuiltInAction.NONE.id) {
            if (gestureType == GestureType.FOUR_FINGER_SWIPE_UP ||
                gestureType == GestureType.FOUR_FINGER_SWIPE_DOWN ||
                gestureType == GestureType.FOUR_FINGER_SWIPE_LEFT ||
                gestureType == GestureType.FOUR_FINGER_SWIPE_RIGHT
            ) {
                val fallback = _currentGestureBindings.value[GestureType.FOUR_FINGER_SWIPE.id]
                if (fallback != null && (fallback.isCustomRoutine || fallback.actionId != BuiltInAction.NONE.id)) {
                    return fallback
                }
            }
        }
        return direct
    }

    fun formatBindingLabel(binding: GestureBinding?): String {
        if (binding == null) return "no action assigned"
        if (binding.isCustomRoutine) return "Routine: ${binding.targetLabel}"
        val builtIn = BuiltInAction.fromId(binding.actionId) ?: BuiltInAction.NONE
        if (builtIn == BuiltInAction.NONE) return "no action assigned"
        return if (binding.targetLabel.isNotBlank()) "${builtIn.displayName}: ${binding.targetLabel}" else builtIn.displayName
    }

    fun reportRecognizedTestGesture(gestureType: GestureType, detailSuffix: String = "") {
        val binding = resolveEffectiveBinding(gestureType)
        val assigned = formatBindingLabel(binding)
        val diagnosticSpeech = com.example.service.ScrollExecutionDiagnostic(
            gestureName = gestureType.displayName,
            methodUsed = com.example.service.ScrollMethod.PRACTICE_PAD,
            outcome = com.example.service.DispatchOutcome.COMPLETED,
            screenChanged = false,
            isDirectSwipe = false
        ).toDiagnosticSpeech()
        val spoken = if (assigned == "no action assigned") {
            "$diagnosticSpeech No action assigned."
        } else {
            "$diagnosticSpeech Assigned to: $assigned."
        }
        val baseDetail = "Assigned to: $assigned • Method: practice raw touch • Status: completed • Screen changed: No"
        val detail = if (detailSuffix.isNotBlank()) "$baseDetail • $detailSuffix" else baseDetail
        _lastTestGestureReport.value = TestGestureReport(
            headline = gestureType.displayName,
            detail = detail,
            recognized = true
        )
        earconSoundEngine.play(EarconType.ACTIVATE)
        ttsManager.speak(spoken, flushQueue = true)
    }

    fun reportUnrecognizedTestGesture(fingerCount: Int, directionLabel: String, distancePx: Float) {
        val fingersText = if (fingerCount > 0) fingerCount.toString() else "unknown"
        val spoken = "Not recognised, fingers counted: $fingersText, direction: $directionLabel"
        val detail = "Fingers counted: $fingersText • Direction: $directionLabel" +
            if (distancePx > 0f) " • Distance: ${distancePx.toInt()} px" else ""
        _lastTestGestureReport.value = TestGestureReport(
            headline = "Not recognised",
            detail = detail,
            recognized = false
        )
        earconSoundEngine.play(EarconType.CANNOT_MOVE)
        ttsManager.speak(spoken, flushQueue = true)
    }

    fun handleGesture(
        gestureType: GestureType,
        motionSample: com.example.service.ScrollMotionSample? = null
    ) {
        try {
            if (_isGestureTestMode.value) {
                return
            }
            val binding = resolveEffectiveBinding(gestureType)
            if (!binding.isCustomRoutine && binding.actionId == BuiltInAction.NONE.id) {
                return
            }
            pendingScrollMotion = motionSample
            appScope.launch {
                try {
                    val sample = pendingScrollMotion
                    pendingScrollMotion = null
                    actionExecutor.executeBinding(binding, _currentRoutines.value, sample)
                } catch (t: Throwable) {
                    com.example.core.SafeErrorHandler.reportError(
                        appContext,
                        "gesture action",
                        t,
                        "Sorry, that gesture action failed, but MyScreenReader is still running."
                    )
                }
            }
        } catch (t: Throwable) {
            com.example.core.SafeErrorHandler.reportError(
                appContext,
                "gesture handling",
                t,
                "Sorry, could not handle that gesture."
            )
        }
    }
}
