package com.example.ui

import android.app.Application
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.MyScreenReaderApp
import com.example.data.model.AutomationRoutine
import com.example.data.model.BuiltInAction
import com.example.data.model.CameraExploreMode
import com.example.data.model.ContactPersonItem
import com.example.data.model.CustomExtension
import com.example.data.model.CustomSoundScheme
import com.example.data.model.EarconToneSpec
import com.example.data.model.DirectTouchSettings
import com.example.data.model.EarconType
import com.example.data.model.ExtensionApiKeys
import com.example.data.model.FocusSettings
import com.example.data.model.GestureBinding
import com.example.data.model.GestureType
import com.example.data.model.InstalledAppItem
import com.example.data.model.NavigationMode
import com.example.data.model.RecordedTouchEvent
import com.example.data.model.RoutineStep
import com.example.data.model.ScreenStopSummary
import com.example.data.model.SoundFeedbackSettings
import com.example.data.model.SpeechLanguage
import com.example.data.model.SpeechSettings
import com.example.data.model.TouchRecordAction
import com.example.data.model.TtsEngineOption
import com.example.data.model.TtsVoiceOption
import com.example.data.model.VerbositySettings
import com.example.data.model.VibrationStyle
import com.example.data.model.VoiceCommandBinding
import com.example.core.UpdateUiState
import com.example.di.TestGestureReport
import com.example.extensions.ExtensionStepResult
import com.example.service.ScreenReaderAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as MyScreenReaderApp).container

    val speechSettings: StateFlow<SpeechSettings> = container.currentSpeechSettings
    val speechSettingsLoaded: StateFlow<Boolean> = container.speechSettingsLoaded
    val dualControlState = ScreenReaderAccessibilityService.dualControlState
    val visionReadActive: StateFlow<Boolean> = ScreenReaderAccessibilityService.visionReadActive
    val soundFeedbackSettings: StateFlow<SoundFeedbackSettings> = container.currentSoundFeedbackSettings
    val focusSettings: StateFlow<FocusSettings> = container.currentFocusSettings
    val verbositySettings: StateFlow<VerbositySettings> = container.currentVerbositySettings
    val directTouchSettings: StateFlow<DirectTouchSettings> = container.currentDirectTouchSettings
    val directModeEnabled: StateFlow<Boolean> = ScreenReaderAccessibilityService.directModeEnabled
    val extensions: StateFlow<List<CustomExtension>> = container.currentExtensions
    val extensionApiKeys: StateFlow<ExtensionApiKeys> = container.currentExtensionApiKeys
    val gestureBindings: StateFlow<Map<String, GestureBinding>> = container.currentGestureBindings
    val voiceCommands: StateFlow<List<VoiceCommandBinding>> = container.currentVoiceCommands
    val routines: StateFlow<List<AutomationRoutine>> = container.currentRoutines
    val isServiceRunning: StateFlow<Boolean> = ScreenReaderAccessibilityService.isRunning
    val currentNavMode: StateFlow<NavigationMode> = ScreenReaderAccessibilityService.currentNavMode
    val screenOverviewStops: StateFlow<List<ScreenStopSummary>> = ScreenReaderAccessibilityService.screenOverviewStops
    val lastSpokenText: StateFlow<String> = container.ttsManager.lastSpokenText
    val isSpeaking: StateFlow<Boolean> = container.ttsManager.isSpeaking
    val ttsEngineStatus: StateFlow<String> = container.ttsManager.engineStatus
    val teluguAvailable: StateFlow<Boolean> = container.ttsManager.teluguAvailable
    val availableTtsEngines: StateFlow<List<TtsEngineOption>> = container.ttsManager.availableEngines
    val availableTtsVoices: StateFlow<List<TtsVoiceOption>> = container.ttsManager.availableVoices
    val currentTtsEngineLabel: StateFlow<String> = container.ttsManager.currentEngineLabel
    val isListeningVoice: StateFlow<Boolean> = container.voiceCommandManager.isListening
    val voiceStatusMessage: StateFlow<String> = container.voiceCommandManager.statusMessage
    val lastHeardVoice: StateFlow<String> = container.voiceCommandManager.lastHeardText
    val isRecordingRoutine: StateFlow<Boolean> = container.automationRecorder.isRecording
    val recordedEvents: StateFlow<List<RecordedTouchEvent>> = container.automationRecorder.recordedEvents
    val windowBrightness: StateFlow<Float> = container.windowBrightness
    val openCameraModeEvents: SharedFlow<CameraExploreMode> = container.actionExecutor.openCameraModeEvents
    val openScreenOverviewEvents: SharedFlow<Unit> = container.actionExecutor.openScreenOverviewEvents
    val isGestureTestMode: StateFlow<Boolean> = container.isGestureTestMode
    val lastTestGestureReport: StateFlow<TestGestureReport> = container.lastTestGestureReport

    val hapticAudioEngine = container.hapticAudioEngine
    val earconSoundEngine = container.earconSoundEngine
    val gestureRecognitionEngine = container.gestureRecognitionEngine
    val updateState: StateFlow<UpdateUiState> = container.appUpdater.state
    val currentVersionLabel: String = container.appUpdater.getCurrentVersionInfo().let { (code, name) ->
        "Version $name (Build $code)"
    }

    private val _installedApps = MutableStateFlow<List<InstalledAppItem>>(emptyList())
    val installedApps: StateFlow<List<InstalledAppItem>> = _installedApps.asStateFlow()

    private val _contacts = MutableStateFlow<List<ContactPersonItem>>(emptyList())
    val contacts: StateFlow<List<ContactPersonItem>> = _contacts.asStateFlow()

    private val _feedbackMessage = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val feedbackMessage: SharedFlow<String> = _feedbackMessage.asSharedFlow()

    private val _lastDetectedGestureLabel = MutableStateFlow("Draw or tap inside the test pad")
    val lastDetectedGestureLabel: StateFlow<String> = _lastDetectedGestureLabel.asStateFlow()

    private val _activeCameraMode = MutableStateFlow(CameraExploreMode.TACTILE_OBJECTS)
    val activeCameraMode: StateFlow<CameraExploreMode> = _activeCameraMode.asStateFlow()

    init {
        refreshInstalledApps()
    }

    fun setActiveCameraMode(mode: CameraExploreMode) {
        _activeCameraMode.value = mode
    }

    fun refreshInstalledApps() {
        viewModelScope.launch {
            _installedApps.value = container.deviceInfoProvider.getInstalledApps()
        }
    }

    fun refreshContacts(query: String = "") {
        viewModelScope.launch {
            _contacts.value = container.deviceInfoProvider.getContacts(query)
        }
    }

    fun speak(text: String) {
        container.ttsManager.speak(text)
    }

    fun speakTestPhrase() {
        val lang = SpeechLanguage.fromCode(speechSettings.value.languageCode)
        val phrase = if (lang == SpeechLanguage.TELUGU) {
            "నమస్కారం! మై స్క్రీన్ రీడర్ మీ ఫోన్‌ను చదవడానికి సిద్ధంగా ఉంది."
        } else {
            "Hello! MyScreenReader is ready to help you read and explore your phone."
        }
        container.ttsManager.speak(phrase)
    }

    fun stopSpeaking() {
        container.ttsManager.stop()
        container.hapticAudioEngine.stopAll()
    }

    fun repeatLast() {
        container.ttsManager.repeatLast()
    }

    fun startVoiceCommandListener() {
        val lang = SpeechLanguage.fromCode(speechSettings.value.languageCode)
        container.voiceCommandManager.startListening(lang, dictationMode = false)
    }

    fun stopVoiceCommandListener() {
        container.voiceCommandManager.stopListening()
    }

    fun triggerBuiltIn(action: BuiltInAction, targetValue: String = "", targetLabel: String = "") {
        viewModelScope.launch {
            container.actionExecutor.executeBuiltIn(action, targetValue, targetLabel)
        }
    }

    fun triggerDetectedGesture(gestureType: GestureType) {
        val binding = gestureBindings.value[gestureType.id]
        val actionLabel = bindingLabel(binding)
        _lastDetectedGestureLabel.value = "${gestureType.displayName} → $actionLabel"
        container.ttsManager.speak("${gestureType.displayName}: $actionLabel")
        container.hapticAudioEngine.vibrateGestureConfirmed()
        container.handleGesture(gestureType)
    }

    fun bindingLabel(binding: GestureBinding?): String {
        if (binding == null) return "Do Nothing"
        if (binding.isCustomRoutine) return "Routine: ${binding.targetLabel}"
        val builtIn = BuiltInAction.fromId(binding.actionId) ?: BuiltInAction.NONE
        return if (binding.targetLabel.isNotBlank()) {
            "${builtIn.displayName}: ${binding.targetLabel}"
        } else {
            builtIn.displayName
        }
    }

    fun updateSpeechSettings(transform: (SpeechSettings) -> SpeechSettings) {
        val next = transform(speechSettings.value)
        viewModelScope.launch {
            container.preferencesRepository.saveSpeechSettings(next)
        }
    }

    fun saveGestureBinding(binding: GestureBinding) {
        viewModelScope.launch {
            container.preferencesRepository.updateGestureBinding(binding)
            val gestureName = GestureType.fromId(binding.gestureId)?.displayName ?: "Gesture"
            val msg = "Saved: $gestureName runs ${bindingLabel(binding)}"
            _feedbackMessage.tryEmit(msg)
            container.ttsManager.speak(msg)
        }
    }

    fun resetGestures() {
        viewModelScope.launch {
            container.preferencesRepository.resetGestureBindings()
            _feedbackMessage.tryEmit("All gestures reset to default.")
            container.ttsManager.speak("All gestures reset to default.")
        }
    }

    fun voiceCommandActionLabel(vc: VoiceCommandBinding): String {
        return when {
            vc.isGesture -> {
                val gestureName = GestureType.fromId(vc.targetValue)?.displayName ?: vc.targetLabel.ifBlank { "Gesture" }
                "Gesture: $gestureName"
            }
            vc.isCustomRoutine -> "Routine: ${vc.targetLabel}"
            else -> {
                val builtIn = BuiltInAction.fromId(vc.actionId) ?: BuiltInAction.NONE
                when {
                    builtIn == BuiltInAction.OPEN_APP && vc.targetLabel.isNotBlank() -> {
                        val cleanApp = vc.targetLabel.removePrefix("${builtIn.displayName}:").trim()
                        "Open app: $cleanApp"
                    }
                    vc.targetLabel.isNotBlank() -> vc.targetLabel
                    else -> builtIn.displayName
                }
            }
        }
    }

    fun saveVoiceCommand(command: VoiceCommandBinding, isEdit: Boolean = false) {
        viewModelScope.launch {
            container.preferencesRepository.saveVoiceCommand(command)
            val actionLabel = voiceCommandActionLabel(command)
            val msg = if (isEdit) {
                "Updated voice command ${command.phrase}. Now runs $actionLabel."
            } else {
                "Saved voice command ${command.phrase}. It runs $actionLabel."
            }
            _feedbackMessage.tryEmit(msg)
            container.ttsManager.speak(msg, flushQueue = true)
        }
    }

    fun deleteVoiceCommand(commandId: String) {
        viewModelScope.launch {
            val phrase = voiceCommands.value.firstOrNull { it.id == commandId }?.phrase.orEmpty()
            container.preferencesRepository.deleteVoiceCommand(commandId)
            val msg = if (phrase.isNotBlank()) {
                "Deleted voice command $phrase."
            } else {
                "Voice command deleted."
            }
            _feedbackMessage.tryEmit(msg)
            container.ttsManager.speak(msg, flushQueue = true)
        }
    }

    // ---- Automation Recording & Builder ----
    fun startRecordingTouches() {
        container.automationRecorder.startRecording()
        container.ttsManager.speak("Recording started. Tap or swipe on the recording pad, or open any app.")
    }

    fun recordPadTouch(
        action: TouchRecordAction,
        startXPercent: Float,
        startYPercent: Float,
        endXPercent: Float = startXPercent,
        endYPercent: Float = startYPercent
    ) {
        container.automationRecorder.recordTouch(
            action = action,
            startXPercent = startXPercent,
            startYPercent = startYPercent,
            endXPercent = endXPercent,
            endYPercent = endYPercent,
            appPackage = getApplication<Application>().packageName,
            appLabel = "Record Pad"
        )
        container.hapticAudioEngine.vibrateTick()
    }

    fun saveRecordedRoutine(name: String) {
        val routine = container.automationRecorder.stopAndBuildRoutine(name)
        if (routine == null) {
            _feedbackMessage.tryEmit("No touches recorded yet. Tap the pad first.")
            return
        }
        viewModelScope.launch {
            container.preferencesRepository.saveRoutine(routine)
            val msg = "Saved routine ${routine.name} with ${routine.recordedTouches.size} touches."
            _feedbackMessage.tryEmit(msg)
            container.ttsManager.speak(msg)
        }
    }

    fun cancelRecording() {
        container.automationRecorder.cancel()
        container.ttsManager.speak("Recording cancelled.")
    }

    fun saveStepRoutine(
        name: String,
        steps: List<RoutineStep>,
        explicitId: String? = null
    ): String? {
        if (steps.isEmpty()) {
            _feedbackMessage.tryEmit("Add at least one step before saving.")
            return null
        }
        val finalId = explicitId ?: "rt_${System.currentTimeMillis()}"
        val routine = AutomationRoutine(
            id = finalId,
            name = name.trim().ifBlank { "My Step Routine" },
            isRecorded = false,
            steps = steps
        )
        viewModelScope.launch {
            container.preferencesRepository.saveRoutine(routine)
            val msg = "Saved routine ${routine.name}."
            _feedbackMessage.tryEmit(msg)
            container.ttsManager.speak(msg)
        }
        return finalId
    }

    fun deleteRoutine(routineId: String) {
        viewModelScope.launch {
            container.preferencesRepository.deleteRoutine(routineId)
            _feedbackMessage.tryEmit("Routine deleted.")
        }
    }

    fun runRoutine(routine: AutomationRoutine) {
        viewModelScope.launch {
            container.actionExecutor.executeRoutine(routine)
        }
    }

    // ---- JSON Export / Import ----
    suspend fun exportProfileJsonText(): String {
        return container.preferencesRepository.exportProfileJson()
    }

    fun shareExportedJson() {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val json = container.preferencesRepository.exportProfileJson()
            val file = withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
                File(dir, "myscreenreader_profile.json").apply { writeText(json) }
            }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "MyScreenReader Gesture Profile")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                ctx.startActivity(Intent.createChooser(shareIntent, "Export Gesture Profile").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure {
                _feedbackMessage.tryEmit("Could not open share menu.")
            }
        }
    }

    fun importProfileJson(json: String) {
        viewModelScope.launch {
            val result = container.preferencesRepository.importProfileJson(json)
            result.onSuccess {
                _feedbackMessage.tryEmit("Profile imported: ${it.gestureBindings.size} gestures loaded.")
                container.ttsManager.speak("Gesture profile imported successfully.")
            }.onFailure { err ->
                _feedbackMessage.tryEmit("Import failed: ${err.message}")
                container.ttsManager.speak("Could not import that file.")
            }
        }
    }

    // ---- In-App Updater ----
    fun checkForUpdate() {
        viewModelScope.launch {
            container.appUpdater.checkForUpdate()
        }
    }

    fun downloadAndInstallUpdate(update: UpdateUiState.UpdateAvailable) {
        viewModelScope.launch {
            container.appUpdater.downloadAndInstall(update)
        }
    }

    fun installDownloadedApk(apkFile: File) {
        container.appUpdater.launchInstaller(apkFile)
    }

    fun openInstallUnknownAppsSettings() {
        container.appUpdater.openInstallUnknownAppsSettings()
    }

    // ---- Sound Feedback (Earcons) ----
    fun updateSoundFeedbackSettings(transform: (SoundFeedbackSettings) -> SoundFeedbackSettings) {
        val next = transform(soundFeedbackSettings.value)
        viewModelScope.launch {
            container.preferencesRepository.saveSoundFeedbackSettings(next)
        }
    }

    fun playEarconPreview(type: EarconType, sliderValue: Float? = null) {
        container.earconSoundEngine.play(type, sliderValue = sliderValue, forcePlay = true)
    }

    fun previewToneSpec(spec: EarconToneSpec, vibrationStyle: VibrationStyle = VibrationStyle.NONE) {
        container.earconSoundEngine.previewSpec(spec, vibrationStyle)
    }

    fun previewCustomAudioUri(uriString: String) {
        container.earconSoundEngine.previewAudioUri(uriString)
    }

    fun saveCustomSoundScheme(scheme: CustomSoundScheme, makeActive: Boolean = true) {
        viewModelScope.launch {
            container.preferencesRepository.saveCustomSoundScheme(scheme, makeActive)
            _feedbackMessage.tryEmit("Saved sound scheme: ${scheme.name}")
            container.ttsManager.speak("Saved sound scheme ${scheme.name}")
        }
    }

    fun deleteCustomSoundScheme(schemeId: String) {
        viewModelScope.launch {
            container.preferencesRepository.deleteCustomSoundScheme(schemeId)
            _feedbackMessage.tryEmit("Sound scheme deleted.")
            container.ttsManager.speak("Sound scheme deleted.")
        }
    }

    fun shareSoundScheme(scheme: CustomSoundScheme) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val json = container.preferencesRepository.exportSoundSchemeJson(scheme)
            val safeName = scheme.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "custom" }
            val file = withContext(Dispatchers.IO) {
                val dir = File(ctx.cacheDir, "exports").apply { mkdirs() }
                File(dir, "sound_scheme_$safeName.json").apply { writeText(json) }
            }
            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "MyScreenReader Sound Scheme: ${scheme.name}")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching {
                ctx.startActivity(Intent.createChooser(shareIntent, "Export Sound Scheme").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure {
                _feedbackMessage.tryEmit("Could not open share menu.")
            }
        }
    }

    fun importSoundSchemeJson(json: String) {
        viewModelScope.launch {
            val result = container.preferencesRepository.importSoundSchemeJson(json)
            result.onSuccess { scheme ->
                _feedbackMessage.tryEmit("Imported sound scheme: ${scheme.name}")
                container.ttsManager.speak("Imported sound scheme ${scheme.name}")
            }.onFailure { err ->
                _feedbackMessage.tryEmit("Scheme import failed: ${err.message}")
                container.ttsManager.speak("Could not import that sound scheme file.")
            }
        }
    }

    // ---- Focus Detail & Navigation Modes ----
    fun updateFocusSettings(transform: (FocusSettings) -> FocusSettings) {
        val next = transform(focusSettings.value)
        viewModelScope.launch {
            container.preferencesRepository.saveFocusSettings(next)
            ScreenReaderAccessibilityService.activeService.value?.applyFocusSettings(next)
        }
    }

    fun setNavigationMode(mode: NavigationMode) {
        val svc = ScreenReaderAccessibilityService.activeService.value
        if (svc != null) {
            svc.setNavigationMode(mode)
        } else {
            container.ttsManager.speak("Mode selected: ${mode.displayName}. Turn on MyScreenReader to use it in other apps.")
        }
    }

    fun refreshScreenOverview() {
        val svc = ScreenReaderAccessibilityService.activeService.value
        if (svc != null) {
            svc.refreshScreenOverviewStops()
        } else {
            container.ttsManager.speak("Turn on MyScreenReader in Accessibility Settings to inspect screen items.")
        }
    }

    fun speakScreenOverview() {
        val svc = ScreenReaderAccessibilityService.activeService.value
        if (svc != null) {
            svc.speakScreenOverview()
        } else {
            container.ttsManager.speak("Turn on MyScreenReader in Accessibility Settings first.")
        }
    }

    fun speakWhereAmI() {
        val svc = ScreenReaderAccessibilityService.activeService.value
        if (svc != null) {
            svc.speakWhereAmI()
        } else {
            container.ttsManager.speak("Turn on MyScreenReader in Accessibility Settings first.")
        }
    }

    fun jumpToScreenStop(summary: ScreenStopSummary) {
        val svc = ScreenReaderAccessibilityService.activeService.value
        if (svc != null) {
            svc.jumpToStop(summary)
        } else {
            container.ttsManager.speak(summary.label)
        }
    }

    // ---- Voice & TTS Engine ----
    fun refreshTtsEngines() {
        container.ttsManager.refreshEnginesAndVoices()
    }

    fun speakBilingualTtsTest() {
        container.ttsManager.speakBilingualTest()
    }

    // ---- Gesture Test & Demo Practice Raw Touch Mode ----
    fun setGestureTestMode(enabled: Boolean) {
        container.setGestureTestMode(enabled)
    }

    fun enterPracticeMode(screenId: String) {
        container.enterPracticeMode(screenId)
    }

    fun exitPracticeMode(screenId: String) {
        container.exitPracticeMode(screenId)
    }

    val lastScrollDiagnostic: StateFlow<com.example.service.ScrollExecutionDiagnostic?> =
        ScreenReaderAccessibilityService.lastScrollDiagnostic

    fun reportTestGestureRecognized(gestureType: GestureType, detailSuffix: String = "") {
        container.reportRecognizedTestGesture(gestureType, detailSuffix)
    }

    fun reportTestGestureUnrecognized(fingerCount: Int, directionLabel: String, distancePx: Float) {
        container.reportUnrecognizedTestGesture(fingerCount, directionLabel, distancePx)
    }

    fun runScrollDiagnosticTest(forward: Boolean) {
        val svc = ScreenReaderAccessibilityService.activeService.value
        if (svc == null) {
            val name = if (forward) "Swipe Down (Scroll Down)" else "Swipe Up (Scroll Up)"
            container.ttsManager.speak(
                "Gesture recognised: $name. Method used: none. Status: cancelled (turn on MyScreenReader in Accessibility Settings first). Screen changed: no.",
                flushQueue = true
            )
            return
        }
        svc.scrollScreen(forward = forward, motionSample = null, speakFullDiagnostic = true)
    }

    fun runPageScrollDiagnosticTest(direction: com.example.service.DirectSwipeDirection) {
        val svc = ScreenReaderAccessibilityService.activeService.value
        if (svc == null) {
            container.ttsManager.speak(
                "Gesture recognised: Direct Swipe ${direction.displayName}. Method used: none. Status: cancelled (turn on MyScreenReader in Accessibility Settings first). Screen changed: no.",
                flushQueue = true
            )
            return
        }
        svc.performDirectSwipe(direction = direction, motion = null, speakFullDiagnostic = true)
    }

    // ---- Verbosity Settings ----
    fun updateVerbositySettings(transform: (VerbositySettings) -> VerbositySettings) {
        val next = transform(verbositySettings.value)
        viewModelScope.launch {
            container.preferencesRepository.saveVerbositySettings(next)
            container.ttsManager.currentVerbositySettings = next
            ScreenReaderAccessibilityService.activeService.value?.applyVerbositySettings(next)
        }
    }

    // ---- Chat Extension Builder ----
    fun saveExtensionApiKeys(keys: ExtensionApiKeys) {
        viewModelScope.launch {
            container.preferencesRepository.saveExtensionApiKeys(keys)
            val msg = "API keys saved safely on this phone."
            _feedbackMessage.tryEmit(msg)
            container.ttsManager.speak(msg)
        }
    }

    fun saveExtension(extension: CustomExtension) {
        viewModelScope.launch {
            container.preferencesRepository.saveExtension(extension)
            // Keep a linked AutomationRoutine so gestures and voice commands execute it directly
            val linkedRoutine = AutomationRoutine(
                id = extension.id,
                name = extension.name,
                isRecorded = false,
                steps = extension.steps,
                createdAtMs = extension.createdAtMs
            )
            container.preferencesRepository.saveRoutine(linkedRoutine)

            if (extension.assignedGestureId.isNotBlank()) {
                container.preferencesRepository.updateGestureBinding(
                    GestureBinding(
                        gestureId = extension.assignedGestureId,
                        actionId = BuiltInAction.NONE.id,
                        targetLabel = extension.name,
                        targetValue = extension.id,
                        isCustomRoutine = true
                    )
                )
            }
            if (extension.assignedVoicePhrase.isNotBlank()) {
                val cmdId = "vc_ext_${extension.id}"
                container.preferencesRepository.saveVoiceCommand(
                    VoiceCommandBinding(
                        id = cmdId,
                        phrase = extension.assignedVoicePhrase.trim(),
                        actionId = BuiltInAction.NONE.id,
                        targetLabel = extension.name,
                        targetValue = extension.id,
                        isCustomRoutine = true
                    )
                )
            }
            val msg = "Saved extension ${extension.name}."
            _feedbackMessage.tryEmit(msg)
            container.ttsManager.speak(msg)
        }
    }

    fun deleteExtension(extensionId: String) {
        viewModelScope.launch {
            val target = extensions.value.firstOrNull { it.id == extensionId }
            container.preferencesRepository.deleteExtension(extensionId)
            container.preferencesRepository.deleteRoutine(extensionId)
            container.preferencesRepository.deleteVoiceCommand("vc_ext_$extensionId")
            val msg = if (target != null) "Deleted extension ${target.name}." else "Extension deleted."
            _feedbackMessage.tryEmit(msg)
            container.ttsManager.speak(msg)
        }
    }

    fun runExtension(extension: CustomExtension) {
        val linkedRoutine = AutomationRoutine(
            id = extension.id,
            name = extension.name,
            isRecorded = false,
            steps = extension.steps,
            createdAtMs = extension.createdAtMs
        )
        viewModelScope.launch {
            container.actionExecutor.executeRoutine(linkedRoutine)
        }
    }

    suspend fun runSingleExtensionStep(step: RoutineStep): ExtensionStepResult {
        return container.actionExecutor.executeSingleStep(
            step = step,
            apiKeys = extensionApiKeys.value,
            allRoutines = routines.value
        )
    }

    fun startExtensionVoiceInput() {
        val lang = SpeechLanguage.fromCode(speechSettings.value.languageCode)
        container.voiceCommandManager.startListening(lang, dictationMode = true)
    }

    // ---- Direct Touch Mode ----
    fun updateDirectTouchSettings(transform: (DirectTouchSettings) -> DirectTouchSettings) {
        val next = transform(directTouchSettings.value).normalized()
        viewModelScope.launch {
            container.preferencesRepository.saveDirectTouchSettings(next)
            ScreenReaderAccessibilityService.activeService.value?.applyDirectTouchSettings(next)
        }
    }

    fun toggleDirectMode() {
        val svc = ScreenReaderAccessibilityService.activeService.value
        if (svc != null) {
            svc.toggleDirectMode(speakFeedback = true)
        } else {
            val msg = "Turn on MyScreenReader in Accessibility Settings to use Direct Touch Mode."
            _feedbackMessage.tryEmit(msg)
            container.ttsManager.speak(msg)
        }
    }

    fun testFirstDirectVibration() {
        container.hapticAudioEngine.playDirectModeFirstVibration(directTouchSettings.value)
        val secs = String.format("%.1f", directTouchSettings.value.firstVibrationDelayMs / 1000f)
        container.ttsManager.speak("First vibration at $secs seconds. Release here for normal long press only.", flushQueue = true)
    }

    fun testSecondDirectVibration() {
        container.hapticAudioEngine.playDirectModeSecondVibration(directTouchSettings.value)
        val secs = String.format("%.1f", directTouchSettings.value.secondVibrationDelayMs / 1000f)
        container.ttsManager.speak("Second vibration at $secs seconds. Release after this to turn Direct mode on or off.", flushQueue = true)
    }

    // ---- Guided Setup & Read Everything ----
    fun completeGuidedSetup() {
        updateSpeechSettings { it.copy(guidedSetupCompleted = true) }
    }

    fun readEverythingWithVision() {
        triggerBuiltIn(BuiltInAction.READ_EVERYTHING_OCR)
    }

    fun copyFocusedText() {
        triggerBuiltIn(BuiltInAction.COPY_TEXT)
    }

    fun appendCopyFocusedText() {
        triggerBuiltIn(BuiltInAction.APPEND_COPY_TEXT)
    }

    fun copyCurrentReadingUnit() {
        triggerBuiltIn(BuiltInAction.COPY_READING_UNIT)
    }

    fun appendCopyCurrentReadingUnit() {
        triggerBuiltIn(BuiltInAction.APPEND_COPY_READING_UNIT)
    }

    fun copySampleText(text: String, append: Boolean) {
        val ctx = getApplication<android.app.Application>()
        val clipboard = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val existing = clipboard.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(ctx)?.toString().orEmpty()
        val finalValue = if (append) {
            com.example.service.ClipboardTextHelper.mergeForAppend(existing, text)
        } else {
            text
        }
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("MyScreenReader", finalValue))
        container.ttsManager.speak(if (append) "Appended" else "Copied", flushQueue = true)
    }
}
