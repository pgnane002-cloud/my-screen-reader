package com.example.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.data.DeviceInfoProvider
import com.example.data.model.AutomationRoutine
import com.example.data.model.BuiltInAction
import com.example.data.model.CameraExploreMode
import com.example.data.model.ExtensionApiKeys
import com.example.data.model.GestureBinding
import com.example.data.model.ReadingGranularity
import com.example.data.model.RoutineStep
import com.example.data.model.StepKind
import com.example.data.model.TouchRecordAction
import com.example.extensions.ExtensionExecutor
import com.example.extensions.ExtensionStepResult
import com.example.service.DirectSwipeDirection
import com.example.service.ScreenReaderAccessibilityService
import com.example.service.ScrollMotionSample
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import java.net.URLEncoder

/**
 * Executes every BuiltInAction and custom AutomationRoutine in plain language.
 */
class AccessibilityActionExecutor(
    private val context: Context,
    private val ttsManager: TtsManager,
    private val hapticAudioEngine: HapticAudioEngine,
    private val deviceInfoProvider: DeviceInfoProvider,
    private val onStartVoiceTyping: () -> Unit,
    private val onBrightnessDelta: (Float) -> Unit,
    private val apiKeysProvider: () -> ExtensionApiKeys = { ExtensionApiKeys() },
    private val routinesProvider: () -> List<AutomationRoutine> = { emptyList() }
) {
    private val appContext = context.applicationContext
    private var torchEnabled = false

    private val _openCameraModeEvents = MutableSharedFlow<CameraExploreMode>(extraBufferCapacity = 4)
    val openCameraModeEvents: SharedFlow<CameraExploreMode> = _openCameraModeEvents.asSharedFlow()

    private val _openScreenOverviewEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val openScreenOverviewEvents: SharedFlow<Unit> = _openScreenOverviewEvents.asSharedFlow()

    suspend fun executeBinding(
        binding: GestureBinding,
        routines: List<AutomationRoutine>,
        scrollMotion: ScrollMotionSample? = null
    ) {
        if (binding.isCustomRoutine) {
            val routine = routines.find { it.id == binding.targetValue }
            if (routine != null) {
                executeRoutine(routine)
            } else {
                ttsManager.speak("Could not find the saved routine ${binding.targetLabel}.")
            }
            return
        }
        val action = BuiltInAction.fromId(binding.actionId) ?: BuiltInAction.NONE
        executeBuiltIn(action, binding.targetValue, binding.targetLabel, scrollMotion)
    }

    suspend fun executeBuiltIn(
        action: BuiltInAction,
        targetValue: String = "",
        targetLabel: String = "",
        scrollMotion: ScrollMotionSample? = null
    ) {
        val service = ScreenReaderAccessibilityService.activeService.value
        hapticAudioEngine.vibrateGestureConfirmed()

        when (action) {
            BuiltInAction.NONE -> Unit

            // Navigation
            BuiltInAction.GO_HOME -> requireService(service, "Going Home") { it.goHome() }
            BuiltInAction.GO_BACK -> requireService(service, "Going Back") { it.goBack() }
            BuiltInAction.OPEN_RECENTS -> requireService(service, "Recent Apps") { it.openRecents() }
            BuiltInAction.OPEN_NOTIFICATIONS -> requireService(service, "Notifications") { it.openNotifications() }
            BuiltInAction.OPEN_QUICK_SETTINGS -> requireService(service, "Quick Settings") { it.openQuickSettings() }
            BuiltInAction.NEXT_ITEM -> requireService(service, null) { it.performControlBAction(forward = true) }
            BuiltInAction.PREVIOUS_ITEM -> requireService(service, null) { it.performControlBAction(forward = false) }
            BuiltInAction.FIRST_ITEM -> requireService(service, null) { it.moveFocusFirst() }
            BuiltInAction.LAST_ITEM -> requireService(service, null) { it.moveFocusLast() }
            BuiltInAction.SCROLL_UP -> requireService(service, null) { it.performControlAAction(forward = false, motionSample = scrollMotion) }
            BuiltInAction.SCROLL_DOWN -> requireService(service, null) { it.performControlAAction(forward = true, motionSample = scrollMotion) }
            BuiltInAction.DIRECT_SWIPE_UP -> requireService(service, null) { it.performDirectSwipe(DirectSwipeDirection.UP, scrollMotion) }
            BuiltInAction.DIRECT_SWIPE_DOWN -> requireService(service, null) { it.performDirectSwipe(DirectSwipeDirection.DOWN, scrollMotion) }
            BuiltInAction.DIRECT_SWIPE_LEFT -> requireService(service, null) { it.performDirectSwipe(DirectSwipeDirection.LEFT, scrollMotion) }
            BuiltInAction.DIRECT_SWIPE_RIGHT -> requireService(service, null) { it.performDirectSwipe(DirectSwipeDirection.RIGHT, scrollMotion) }
            BuiltInAction.TOGGLE_DIRECT_MODE -> requireService(service, null) { it.toggleDirectMode(speakFeedback = true) }
            BuiltInAction.ACTIVATE_ITEM -> requireService(service, null) { it.activateFocused() }
            BuiltInAction.LONG_PRESS_ITEM -> requireService(service, null) { it.longPressFocused() }

            // Reading
            BuiltInAction.READ_FROM_TOP -> requireService(service, null) { it.readFromTop() }
            BuiltInAction.READ_FROM_HERE -> requireService(service, null) { it.readFromHere() }
            BuiltInAction.STOP_SPEAKING -> {
                ttsManager.stop()
                hapticAudioEngine.stopAll()
                service?.resetDualControls(announceIfChanged = true)
            }
            BuiltInAction.REPEAT_LAST -> ttsManager.repeatLast()
            BuiltInAction.SPELL_WORD -> ttsManager.spellLast()
            BuiltInAction.READ_BY_CHARACTER -> requireService(service, null) { it.setGranularity(ReadingGranularity.CHARACTER) }
            BuiltInAction.READ_BY_WORD -> requireService(service, null) { it.setGranularity(ReadingGranularity.WORD) }
            BuiltInAction.READ_BY_LINE -> requireService(service, null) { it.setGranularity(ReadingGranularity.LINE) }
            BuiltInAction.READ_BY_PARAGRAPH -> requireService(service, null) { it.setGranularity(ReadingGranularity.PARAGRAPH) }
            BuiltInAction.COPY_TEXT -> requireService(service, null) { it.copyFocusedText() }
            BuiltInAction.APPEND_COPY_TEXT -> requireService(service, null) { it.appendCopyFocusedText() }
            BuiltInAction.COPY_READING_UNIT -> requireService(service, null) { it.copyCurrentReadingUnit() }
            BuiltInAction.APPEND_COPY_READING_UNIT -> requireService(service, null) { it.appendCopyCurrentReadingUnit() }
            BuiltInAction.PASTE_TEXT -> requireService(service, null) { it.pasteText() }
            BuiltInAction.SELECT_ALL -> requireService(service, null) { it.selectAllText() }
            BuiltInAction.CUT_TEXT -> requireService(service, null) { it.cutText() }

            // System
            BuiltInAction.OPEN_APP -> launchAppByPackageOrName(targetValue.ifBlank { targetLabel })
            BuiltInAction.CALL_PERSON -> placeCall(targetValue)
            BuiltInAction.SEND_WHATSAPP -> sendWhatsAppMessage(targetValue, targetLabel)
            BuiltInAction.TOGGLE_TORCH -> toggleTorch()
            BuiltInAction.VOLUME_UP -> adjustVolume(AudioManager.ADJUST_RAISE)
            BuiltInAction.VOLUME_DOWN -> adjustVolume(AudioManager.ADJUST_LOWER)
            BuiltInAction.BRIGHTNESS_UP -> adjustBrightness(+0.15f)
            BuiltInAction.BRIGHTNESS_DOWN -> adjustBrightness(-0.15f)
            BuiltInAction.LOCK_SCREEN -> {
                if (service == null || !service.lockScreen()) {
                    ttsManager.speak("To lock the screen automatically, turn on MyScreenReader in Accessibility Settings (Android 9 or newer).")
                }
            }
            BuiltInAction.TAKE_SCREENSHOT -> {
                if (service == null || !service.takeScreenShot()) {
                    ttsManager.speak("To take a screenshot automatically, turn on MyScreenReader in Accessibility Settings (Android 9 or newer).")
                } else {
                    ttsManager.speak("Screenshot taken.")
                }
            }
            BuiltInAction.OPEN_CAMERA -> openSystemCamera()
            BuiltInAction.CURRENT_TIME -> ttsManager.speak(deviceInfoProvider.getCurrentTimeText())
            BuiltInAction.BATTERY_LEVEL -> ttsManager.speak(deviceInfoProvider.getBatteryStatusText())
            BuiltInAction.LOCATION_ADDRESS -> ttsManager.speak(deviceInfoProvider.getCurrentAddressSummary(false))
            BuiltInAction.NEARBY_PLACES -> ttsManager.speak(deviceInfoProvider.getCurrentAddressSummary(true))

            // Editing
            BuiltInAction.MOVE_CURSOR_LEFT -> requireService(service, "Cursor left") { it.moveCursor(-1) }
            BuiltInAction.MOVE_CURSOR_RIGHT -> requireService(service, "Cursor right") { it.moveCursor(1) }
            BuiltInAction.DELETE_CHARACTER -> requireService(service, "Deleted letter") { it.deleteCharacter() }
            BuiltInAction.DELETE_WORD -> requireService(service, "Deleted word") { it.deleteWord() }
            BuiltInAction.VOICE_TYPING -> onStartVoiceTyping()

            // Tactile camera & screen overview modes
            BuiltInAction.OPEN_TACTILE_OBJECTS -> _openCameraModeEvents.tryEmit(CameraExploreMode.TACTILE_OBJECTS)
            BuiltInAction.OPEN_OBSTACLE_GUIDE -> _openCameraModeEvents.tryEmit(CameraExploreMode.OBSTACLE_GUIDE)
            BuiltInAction.OPEN_BOOK_READER -> _openCameraModeEvents.tryEmit(CameraExploreMode.BOOK_READER)
            BuiltInAction.NEXT_NAV_MODE -> requireService(service, null) { it.cycleControlA(forward = true) }
            BuiltInAction.PREV_NAV_MODE -> requireService(service, null) { it.cycleControlA(forward = false) }
            BuiltInAction.NEXT_CONTROL_A -> requireService(service, null) { it.cycleControlA(forward = true) }
            BuiltInAction.PREV_CONTROL_A -> requireService(service, null) { it.cycleControlA(forward = false) }
            BuiltInAction.NEXT_CONTROL_B -> requireService(service, null) { it.cycleControlB(forward = true) }
            BuiltInAction.PREV_CONTROL_B -> requireService(service, null) { it.cycleControlB(forward = false) }
            BuiltInAction.RESET_READING_CONTROLS -> requireService(service, null) { it.resetDualControls(announceIfChanged = true) }
            BuiltInAction.READ_EVERYTHING_OCR -> requireService(service, null) { it.readEverythingWithVision() }
            BuiltInAction.SCREEN_OVERVIEW -> requireService(service, null) { it.speakScreenOverview() }
            BuiltInAction.OPEN_SCREEN_OVERVIEW_LIST -> {
                service?.refreshScreenOverviewStops()
                _openScreenOverviewEvents.tryEmit(Unit)
            }
            BuiltInAction.WHERE_AM_I -> requireService(service, null) { it.speakWhereAmI() }
        }
    }

    suspend fun executeRoutine(routine: AutomationRoutine) {
        val service = ScreenReaderAccessibilityService.activeService.value
        ttsManager.speak("Running ${routine.name}")

        if (routine.isRecorded) {
            if (service == null) {
                ttsManager.speak("Please turn on MyScreenReader in Phone Settings to replay recorded touches.")
                return
            }
            for (event in routine.recordedTouches) {
                delay(event.waitBeforeMs.coerceIn(150L, 6000L))
                if (event.appPackage.isNotBlank() &&
                    event.appPackage != appContext.packageName &&
                    event.appPackage != ScreenReaderAccessibilityService.currentAppPackage.value
                ) {
                    launchAppByPackageOrName(event.appPackage)
                    delay(900L)
                }
                when (event.action) {
                    TouchRecordAction.TAP -> service.dispatchTapPercent(event.startXPercent, event.startYPercent)
                    TouchRecordAction.LONG_PRESS -> service.dispatchTapPercent(event.startXPercent, event.startYPercent, 700L)
                    TouchRecordAction.SWIPE -> service.dispatchSwipePercent(
                        event.startXPercent, event.startYPercent,
                        event.endXPercent, event.endYPercent
                    )
                }
            }
            ttsManager.speak("Finished ${routine.name}")
            return
        }

        // Step-by-step plain-language routine / extension
        val apiKeys = apiKeysProvider()
        val allRoutines = routinesProvider()
        for (step in routine.steps) {
            val result = executeSingleStep(step, apiKeys, allRoutines, excludeRoutineId = routine.id)
            if (result.spokenMessage.isNotBlank() && StepKind.fromId(step.kindId) in setOf(
                    StepKind.WEB_SEARCH,
                    StepKind.YOUTUBE_SEARCH,
                    StepKind.GEMINI_ASK
                )
            ) {
                ttsManager.speak(result.spokenMessage)
            }
            delay(250L)
        }
        ttsManager.speak("Finished ${routine.name}")
    }

    /**
     * Runs one RoutineStep directly. Used both by normal execution and by the
     * Extension Builder's step-by-step test before saving.
     */
    suspend fun executeSingleStep(
        step: RoutineStep,
        apiKeys: ExtensionApiKeys = apiKeysProvider(),
        allRoutines: List<AutomationRoutine> = routinesProvider(),
        excludeRoutineId: String = ""
    ): ExtensionStepResult {
        val service = ScreenReaderAccessibilityService.activeService.value
        val kind = StepKind.fromId(step.kindId)
            ?: return ExtensionStepResult(false, "Unknown step type.")
        return when (kind) {
            StepKind.OPEN_APP -> {
                launchAppByPackageOrName(step.displayValue)
                delay(700L)
                ExtensionStepResult(true, "Opened app: ${step.displayValue}")
            }
            StepKind.WAIT_SECONDS -> {
                val secs = step.numericValue.coerceIn(1, 30)
                delay(secs * 1000L)
                ExtensionStepResult(true, "Waited $secs seconds.")
            }
            StepKind.TAP_CENTER -> {
                val ok = service?.dispatchTapPercent(50f, 50f) == true
                ExtensionStepResult(ok, if (ok) "Tapped center of screen." else "Turn on MyScreenReader in Accessibility Settings to tap the screen.")
            }
            StepKind.TAP_PERCENT -> {
                val ok = service?.dispatchTapPercent(step.xPercent, step.yPercent) == true
                ExtensionStepResult(ok, if (ok) "Tapped spot on screen." else "Turn on MyScreenReader in Accessibility Settings to tap the screen.")
            }
            StepKind.LONG_PRESS_PERCENT -> {
                val ok = service?.dispatchTapPercent(step.xPercent, step.yPercent, 750L) == true
                ExtensionStepResult(ok, if (ok) "Pressed and held spot." else "Turn on MyScreenReader in Accessibility Settings to hold the screen.")
            }
            StepKind.SWIPE_DIRECTION -> {
                val ok = when (step.displayValue.trim().lowercase()) {
                    "up" -> service?.dispatchSwipePercent(50f, 75f, 50f, 25f) == true
                    "left" -> service?.dispatchSwipePercent(80f, 50f, 20f, 50f) == true
                    "right" -> service?.dispatchSwipePercent(20f, 50f, 80f, 50f) == true
                    else -> service?.dispatchSwipePercent(50f, 25f, 50f, 75f) == true
                }
                ExtensionStepResult(ok, if (ok) "Swiped ${step.displayValue.ifBlank { "Down" }}." else "Turn on MyScreenReader in Accessibility Settings to swipe.")
            }
            StepKind.TYPE_TEXT -> {
                val ok = service?.insertText(step.displayValue) == true
                ExtensionStepResult(ok, if (ok) "Typed: ${step.displayValue}" else "No typing box focused to type into.")
            }
            StepKind.SPEAK_TEXT -> {
                ttsManager.speak(step.displayValue)
                ExtensionStepResult(true, "Spoke: ${step.displayValue}")
            }
            StepKind.CALL_NUMBER -> {
                placeCall(step.displayValue)
                ExtensionStepResult(true, "Opened phone call for ${step.displayValue}.")
            }
            StepKind.OPEN_LINK -> {
                openLink(step.displayValue)
                ExtensionStepResult(true, "Opened link: ${step.displayValue}.")
            }
            StepKind.IF_TEXT_FOUND_TAP -> {
                val found = service?.findAndClickByText(step.displayValue) == true
                val msg = if (found) "Found and tapped ${step.displayValue}." else "Could not find ${step.displayValue} on screen."
                if (!found) ttsManager.speak(msg)
                ExtensionStepResult(found, msg)
            }
            StepKind.GO_HOME -> {
                val ok = service?.goHome() == true
                ExtensionStepResult(ok, if (ok) "Went to Home screen." else "Turn on MyScreenReader in Accessibility Settings first.")
            }
            StepKind.GO_BACK -> {
                val ok = service?.goBack() == true
                ExtensionStepResult(ok, if (ok) "Went Back." else "Turn on MyScreenReader in Accessibility Settings first.")
            }
            StepKind.TOGGLE_TORCH -> {
                toggleTorch()
                ExtensionStepResult(true, if (torchEnabled) "Flashlight turned on." else "Flashlight turned off.")
            }
            StepKind.VOLUME_UP -> {
                adjustVolume(AudioManager.ADJUST_RAISE)
                ExtensionStepResult(true, "Turned volume up.")
            }
            StepKind.VOLUME_DOWN -> {
                adjustVolume(AudioManager.ADJUST_LOWER)
                ExtensionStepResult(true, "Turned volume down.")
            }
            StepKind.CURRENT_TIME -> {
                val time = deviceInfoProvider.getCurrentTimeText()
                ttsManager.speak(time)
                ExtensionStepResult(true, time)
            }
            StepKind.BATTERY_LEVEL -> {
                val battery = deviceInfoProvider.getBatteryStatusText()
                ttsManager.speak(battery)
                ExtensionStepResult(true, battery)
            }
            StepKind.WEB_SEARCH -> ExtensionExecutor.searchWeb(step.displayValue)
            StepKind.YOUTUBE_SEARCH -> ExtensionExecutor.searchYouTube(step.displayValue, apiKeys)
            StepKind.GEMINI_ASK -> ExtensionExecutor.askGemini(step.displayValue, apiKeys)
            StepKind.RUN_ROUTINE -> {
                val target = allRoutines.firstOrNull {
                    it.id != excludeRoutineId &&
                        (it.id == step.displayValue || it.name.equals(step.displayValue, ignoreCase = true))
                }
                if (target != null) {
                    executeRoutine(target)
                    ExtensionStepResult(true, "Ran saved routine: ${target.name}.")
                } else {
                    val msg = "Could not find saved routine named ${step.displayValue}."
                    ttsManager.speak(msg)
                    ExtensionStepResult(false, msg)
                }
            }
        }
    }

    private fun requireService(
        service: ScreenReaderAccessibilityService?,
        spokenAck: String?,
        block: (ScreenReaderAccessibilityService) -> Unit
    ) {
        if (service == null) {
            ttsManager.speak("Please turn on MyScreenReader in Phone Accessibility Settings first.")
            return
        }
        if (!spokenAck.isNullOrBlank()) ttsManager.speak(spokenAck)
        block(service)
    }

    private suspend fun launchAppByPackageOrName(query: String) {
        if (query.isBlank()) {
            ttsManager.speak("Choose an app first in Gesture Settings.")
            return
        }
        val pm = appContext.packageManager
        val directIntent = pm.getLaunchIntentForPackage(query)
        if (directIntent != null) {
            directIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            appContext.startActivity(directIntent)
            ttsManager.speak("Opening app.")
            return
        }
        val installed = deviceInfoProvider.getInstalledApps()
        val match = installed.firstOrNull { it.label.equals(query, ignoreCase = true) }
            ?: installed.firstOrNull { it.label.contains(query, ignoreCase = true) }
        if (match != null) {
            pm.getLaunchIntentForPackage(match.packageName)?.apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                appContext.startActivity(this)
            }
            ttsManager.speak("Opening ${match.label}.")
        } else {
            ttsManager.speak("Could not find an app named $query.")
        }
    }

    private fun placeCall(numberOrUri: String) {
        val clean = numberOrUri.filter { it.isDigit() || it == '+' }
        if (clean.isEmpty()) {
            val dial = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { appContext.startActivity(dial) }
            ttsManager.speak("Opening phone dialer.")
            return
        }
        val callPerm = ContextCompat.checkSelfPermission(
            appContext, Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
        val intent = Intent(if (callPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL).apply {
            data = Uri.parse("tel:$clean")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { appContext.startActivity(intent) }
        ttsManager.speak(if (callPerm) "Calling $clean" else "Opening dialer with $clean")
    }

    private fun sendWhatsAppMessage(phoneOrTarget: String, message: String) {
        val cleanPhone = phoneOrTarget.filter { it.isDigit() || it == '+' }
        val encodedMsg = URLEncoder.encode(message.ifBlank { "Hello" }, "UTF-8")
        val uri = if (cleanPhone.isNotEmpty()) {
            Uri.parse("https://api.whatsapp.com/send?phone=$cleanPhone&text=$encodedMsg")
        } else {
            Uri.parse("https://api.whatsapp.com/send?text=$encodedMsg")
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            appContext.startActivity(intent)
            ttsManager.speak("Opening WhatsApp message.")
        }.onFailure {
            ttsManager.speak("WhatsApp is not installed on this phone.")
        }
    }

    private fun openLink(rawUrl: String) {
        val url = if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
            rawUrl
        } else {
            "https://$rawUrl"
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            appContext.startActivity(intent)
            ttsManager.speak("Opening link.")
        }.onFailure {
            ttsManager.speak("Could not open that link.")
        }
    }

    private fun toggleTorch() {
        val cameraManager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val torchCamId = runCatching {
            cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        }.getOrNull()
        if (torchCamId == null) {
            ttsManager.speak("No flashlight found on this phone.")
            return
        }
        runCatching {
            torchEnabled = !torchEnabled
            cameraManager.setTorchMode(torchCamId, torchEnabled)
            ttsManager.speak(if (torchEnabled) "Flashlight turned on" else "Flashlight turned off")
        }.onFailure {
            ttsManager.speak("Could not change flashlight.")
        }
    }

    private fun adjustVolume(direction: Int) {
        val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audioManager.adjustStreamVolume(
            AudioManager.STREAM_ACCESSIBILITY,
            direction,
            AudioManager.FLAG_SHOW_UI
        )
        ttsManager.speak(if (direction == AudioManager.ADJUST_RAISE) "Volume louder" else "Volume quieter")
    }

    private fun adjustBrightness(delta: Float) {
        if (Settings.System.canWrite(appContext)) {
            runCatching {
                val resolver = appContext.contentResolver
                val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                val next = (current + (delta * 255).toInt()).coerceIn(15, 255)
                Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, next)
                ttsManager.speak(if (delta > 0) "Brightness increased" else "Brightness decreased")
                return
            }
        }
        // Fallback: adjust this app's window brightness cleanly without restricted permissions
        onBrightnessDelta(delta)
        ttsManager.speak(
            if (delta > 0) "App brightness increased. Allow Modify System Settings for all apps."
            else "App brightness decreased. Allow Modify System Settings for all apps."
        )
    }

    private fun openSystemCamera() {
        val intent = Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            appContext.startActivity(intent)
            ttsManager.speak("Opening Camera")
        }.onFailure {
            ttsManager.speak("Could not open camera app.")
        }
    }
}
