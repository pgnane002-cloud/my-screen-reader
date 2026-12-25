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
import com.example.data.model.GestureBinding
import com.example.data.model.GestureType
import com.example.data.model.InstalledAppItem
import com.example.data.model.RecordedTouchEvent
import com.example.data.model.RoutineStep
import com.example.data.model.SpeechLanguage
import com.example.data.model.SpeechSettings
import com.example.data.model.TouchRecordAction
import com.example.data.model.VoiceCommandBinding
import com.example.core.UpdateUiState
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
    val gestureBindings: StateFlow<Map<String, GestureBinding>> = container.currentGestureBindings
    val voiceCommands: StateFlow<List<VoiceCommandBinding>> = container.currentVoiceCommands
    val routines: StateFlow<List<AutomationRoutine>> = container.currentRoutines
    val isServiceRunning: StateFlow<Boolean> = ScreenReaderAccessibilityService.isRunning
    val lastSpokenText: StateFlow<String> = container.ttsManager.lastSpokenText
    val isSpeaking: StateFlow<Boolean> = container.ttsManager.isSpeaking
    val ttsEngineStatus: StateFlow<String> = container.ttsManager.engineStatus
    val teluguAvailable: StateFlow<Boolean> = container.ttsManager.teluguAvailable
    val isListeningVoice: StateFlow<Boolean> = container.voiceCommandManager.isListening
    val voiceStatusMessage: StateFlow<String> = container.voiceCommandManager.statusMessage
    val lastHeardVoice: StateFlow<String> = container.voiceCommandManager.lastHeardText
    val isRecordingRoutine: StateFlow<Boolean> = container.automationRecorder.isRecording
    val recordedEvents: StateFlow<List<RecordedTouchEvent>> = container.automationRecorder.recordedEvents
    val windowBrightness: StateFlow<Float> = container.windowBrightness
    val openCameraModeEvents: SharedFlow<CameraExploreMode> = container.actionExecutor.openCameraModeEvents

    val hapticAudioEngine = container.hapticAudioEngine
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

    fun saveVoiceCommand(command: VoiceCommandBinding) {
        viewModelScope.launch {
            container.preferencesRepository.saveVoiceCommand(command)
            _feedbackMessage.tryEmit("Saved voice command: \"${command.phrase}\"")
            container.ttsManager.speak("Saved voice command ${command.phrase}")
        }
    }

    fun deleteVoiceCommand(commandId: String) {
        viewModelScope.launch {
            container.preferencesRepository.deleteVoiceCommand(commandId)
            _feedbackMessage.tryEmit("Voice command removed.")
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

    fun saveStepRoutine(name: String, steps: List<RoutineStep>) {
        if (steps.isEmpty()) {
            _feedbackMessage.tryEmit("Add at least one step before saving.")
            return
        }
        val routine = AutomationRoutine(
            id = "rt_${System.currentTimeMillis()}",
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
}
