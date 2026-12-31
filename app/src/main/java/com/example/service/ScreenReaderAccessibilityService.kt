package com.example.service

import android.accessibilityservice.AccessibilityGestureEvent
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.util.concurrent.atomic.AtomicBoolean
import com.example.MyScreenReaderApp
import com.example.core.SafeErrorHandler
import com.example.data.model.DirectTouchSettings
import com.example.data.model.EarconType
import com.example.data.model.FocusSettings
import com.example.data.model.GestureType
import com.example.data.model.NavigationMode
import com.example.data.model.ReadingGranularity
import com.example.data.model.ScreenStopSummary
import com.example.data.model.SoundTimingMode
import com.example.data.model.TouchRecordAction
import com.example.data.model.VerbositySettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs

class ScreenReaderAccessibilityService : AccessibilityService() {

    companion object {
        private val _activeService = MutableStateFlow<ScreenReaderAccessibilityService?>(null)
        val activeService: StateFlow<ScreenReaderAccessibilityService?> = _activeService.asStateFlow()

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _currentAppPackage = MutableStateFlow("")
        val currentAppPackage: StateFlow<String> = _currentAppPackage.asStateFlow()

        private val _currentNavMode = MutableStateFlow(NavigationMode.DEFAULT)
        val currentNavMode: StateFlow<NavigationMode> = _currentNavMode.asStateFlow()

        private val _screenOverviewStops = MutableStateFlow<List<ScreenStopSummary>>(emptyList())
        val screenOverviewStops: StateFlow<List<ScreenStopSummary>> = _screenOverviewStops.asStateFlow()

        private val _lastWindowTitle = MutableStateFlow("")
        val lastWindowTitle: StateFlow<String> = _lastWindowTitle.asStateFlow()

        private val _directModeEnabled = MutableStateFlow(false)
        val directModeEnabled: StateFlow<Boolean> = _directModeEnabled.asStateFlow()

        private val _dualControlState = MutableStateFlow(DualControlState())
        val dualControlState: StateFlow<DualControlState> = _dualControlState.asStateFlow()

        private val _visionReadActive = MutableStateFlow(false)
        val visionReadActive: StateFlow<Boolean> = _visionReadActive.asStateFlow()

        private val _lastScrollDiagnostic = MutableStateFlow<ScrollExecutionDiagnostic?>(null)
        val lastScrollDiagnostic: StateFlow<ScrollExecutionDiagnostic?> = _lastScrollDiagnostic.asStateFlow()
    }

    private var focusedIndex: Int = -1
    private var lastFocusedStop: FocusNodeTree.FocusStop? = null
    private var lastFocusedText: String = ""
    private var lastFocusedBounds: Rect = Rect()
    private var lastFocusedNode: AccessibilityNodeInfo? = null
    private var lastSpokenKey: String = ""
    private var lastSpokenAtMs: Long = 0L
    private var suppressNextFocusEventAtMs: Long = 0L
    private var lastHandledGestureId: Int = -1
    private var lastHandledGestureAtMs: Long = 0L
    private var textUnitIndex: Int = -1
    private val readingPositionTracker = ReadingPositionTracker()
    private var lastActiveTextControlIsA: Boolean? = null
    private var cachedStops: List<FocusNodeTree.FocusStop> = emptyList()
    private val screenVisionReader by lazy { ScreenVisionReader() }
    private var visionStops: List<ScreenVisionStop> = emptyList()
    private var visionIndex: Int = -1
    private var visionScanInProgress: Boolean = false
    private var cachedVisionSignature: String = ""
    private var cachedVisionStops: List<ScreenVisionStop> = emptyList()
    private val cachedItemOcrLabels = mutableMapOf<String, String>()
    private var pendingAutoVisionJob: Job? = null
    private var lastAutoScannedCanvasSig: String = ""
    private val serviceScope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate + SafeErrorHandler.coroutineHandler("screen reader")
    )
    private var activeScrollJob: Job? = null

    @Volatile
    private var currentFocusSettings: FocusSettings = FocusSettings()

    @Volatile
    private var currentVerbositySettings: VerbositySettings = VerbositySettings()

    @Volatile
    private var currentDirectTouchSettings: DirectTouchSettings = DirectTouchSettings()

    @Volatile
    private var practiceBypassActive: Boolean = false

    @Volatile
    private var directGestureDispatchInProgress: Boolean = false

    private var directTouchOverlayManager: DirectTouchOverlayManager? = null
    private var lastDirectFingerKey: String = ""
    private var lastDirectFingerSpokenAtMs: Long = 0L
    private var lastDirectChangeSpokenAtMs: Long = 0L
    private var lastDirectChangeText: String = ""

    @Volatile
    private var lastScrollEventAtMs: Long = 0L
    @Volatile
    private var lastScrollEventSeq: Long = 0L
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private val app: MyScreenReaderApp?
        get() = application as? MyScreenReaderApp

    override fun onServiceConnected() {
        super.onServiceConnected()
        SafeErrorHandler.install(this)
        _activeService.value = this
        _isRunning.value = true
        try {
            KeepAliveForegroundService.start(this)
            app?.container?.let { container ->
                currentFocusSettings = container.currentFocusSettings.value
                currentVerbositySettings = container.currentVerbositySettings.value
                currentDirectTouchSettings = container.currentDirectTouchSettings.value
                initDirectTouchOverlay(container.hapticAudioEngine)
                applyExploreByTouchFlag(container.currentSpeechSettings.value.exploreByTouchEnabled)
                runCatching { container.sensorGestureDetector.start() }
                runCatching { container.earconSoundEngine.play(EarconType.WINDOW_OPENED) }
                container.ttsManager.speak(
                    "MyScreenReader is now active and ready to read your screen.",
                    delayMs = beforeSpeechDelayMs()
                )
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(
                this,
                "screen reader startup",
                t,
                "MyScreenReader had a startup problem, but it is still running."
            )
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        try {
            KeepAliveForegroundService.start(this)
            KeepAliveForegroundService.scheduleRestart(this, delayMs = 1_000L)
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "task removal", t, speak = false)
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        try {
            if (KeepAliveForegroundService.isAccessibilityServiceEnabled(this)) {
                KeepAliveForegroundService.scheduleRestart(this, delayMs = 1_500L)
            } else {
                KeepAliveForegroundService.stop(this)
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "service unbind", t, speak = false)
        }
        return true
    }

    fun setPracticeRawTouchBypass(active: Boolean) {
        practiceBypassActive = active
        try {
            val info = serviceInfo ?: return
            if (active) {
                var newFlags = info.flags and AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE.inv()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    newFlags = newFlags and AccessibilityServiceInfo.FLAG_REQUEST_MULTI_FINGER_GESTURES.inv()
                }
                if (newFlags != info.flags) {
                    info.flags = newFlags
                    serviceInfo = info
                }
            } else {
                val restoreExplore = app?.container?.currentSpeechSettings?.value?.exploreByTouchEnabled ?: true
                applyExploreByTouchFlag(restoreExplore)
            }
            directTouchOverlayManager?.updateState(
                directModeOn = _directModeEnabled.value,
                newSettings = currentDirectTouchSettings,
                practiceBypass = active
            )
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "practice raw touch mode", t, speak = false)
        }
    }

    fun applyExploreByTouchFlag(enabled: Boolean) {
        if (practiceBypassActive || directGestureDispatchInProgress || _directModeEnabled.value) return
        try {
            val info = serviceInfo ?: return
            var newFlags = if (enabled) {
                info.flags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
            } else {
                info.flags and AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE.inv()
            }
            // CRITICAL: Required on Android 11+ (API 30) so the system delivers 2-, 3-, and 4-finger gestures
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                newFlags = newFlags or AccessibilityServiceInfo.FLAG_REQUEST_MULTI_FINGER_GESTURES
            }
            if (newFlags != info.flags) {
                info.flags = newFlags
                serviceInfo = info
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "touch settings", t, speak = false)
        }
    }

    private fun setTouchInterceptionBypassed(bypass: Boolean): Boolean {
        return try {
            val info = serviceInfo ?: return false
            val newFlags = if (bypass) {
                var cleared = info.flags and AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE.inv()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    cleared = cleared and AccessibilityServiceInfo.FLAG_REQUEST_MULTI_FINGER_GESTURES.inv()
                }
                cleared
            } else {
                val restoreExplore = app?.container?.currentSpeechSettings?.value?.exploreByTouchEnabled ?: true
                var restored = if (restoreExplore) {
                    info.flags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
                } else {
                    info.flags and AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE.inv()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    restored = restored or AccessibilityServiceInfo.FLAG_REQUEST_MULTI_FINGER_GESTURES
                }
                restored
            }
            if (newFlags != info.flags) {
                info.flags = newFlags
                serviceInfo = info
                true
            } else {
                false
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "touch bypass", t, speak = false)
            false
        }
    }

    fun applyFocusSettings(settings: FocusSettings) {
        runCatching {
            currentFocusSettings = settings
            refreshScreenOverviewStops()
        }
    }

    fun applyVerbositySettings(settings: VerbositySettings) {
        runCatching {
            currentVerbositySettings = settings
            refreshScreenOverviewStops()
        }
    }

    fun applyDirectTouchSettings(settings: DirectTouchSettings) {
        runCatching {
            currentDirectTouchSettings = settings.normalized()
            directTouchOverlayManager?.updateState(
                directModeOn = _directModeEnabled.value,
                newSettings = currentDirectTouchSettings,
                practiceBypass = practiceBypassActive
            )
        }
    }

    fun toggleDirectMode(speakFeedback: Boolean = true): Boolean {
        val next = !_directModeEnabled.value
        setDirectModeEnabled(next, speakFeedback)
        return next
    }

    fun setDirectModeEnabled(enabled: Boolean, speakFeedback: Boolean = true) {
        try {
            _directModeEnabled.value = enabled
            lastDirectFingerKey = ""
            lastDirectChangeText = ""
            // Step aside touch exploration while Direct Mode is active so every tap/swipe/drag is truly direct
            if (enabled) {
                setTouchInterceptionBypassed(true)
            } else if (!practiceBypassActive && !directGestureDispatchInProgress) {
                setTouchInterceptionBypassed(false)
            }
            directTouchOverlayManager?.updateState(
                directModeOn = enabled,
                newSettings = currentDirectTouchSettings,
                practiceBypass = practiceBypassActive
            )
            KeepAliveForegroundService.refreshNotification(this)
            if (speakFeedback) {
                app?.container?.earconSoundEngine?.play(
                    if (enabled) EarconType.ACTIVATE else EarconType.BACK_HOME
                )
                app?.container?.ttsManager?.speak(
                    if (enabled) "Direct mode on" else "Direct mode off",
                    flushQueue = true
                )
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "direct mode toggle", t, "Sorry, could not switch Direct mode.")
        }
    }

    private fun isPerformGesturesCapable(): Boolean {
        val info = serviceInfo ?: return false
        return (info.capabilities and AccessibilityServiceInfo.CAPABILITY_CAN_PERFORM_GESTURES) != 0
    }

    fun performDirectSwipe(
        direction: DirectSwipeDirection,
        motion: ScrollMotionSample? = null,
        speakFullDiagnostic: Boolean = false
    ): Boolean {
        if (activeScrollJob?.isActive == true && !speakFullDiagnostic) {
            return false
        }
        val gestureName = "Direct Swipe ${direction.displayName}"
        val dirWord = direction.displayName.lowercase()
        activeScrollJob = serviceScope.launch {
            try {
                if (!isPerformGesturesCapable()) {
                    val diag = ScrollExecutionDiagnostic(
                        gestureName = gestureName,
                        methodUsed = ScrollMethod.DIRECT_SWIPE,
                        outcome = DispatchOutcome.UNAVAILABLE,
                        reason = "gesture permission is off in Accessibility Settings",
                        screenChanged = false,
                        isDirectSwipe = true,
                        directionLabel = dirWord
                    )
                    _lastScrollDiagnostic.value = diag
                    app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
                    app?.container?.ttsManager?.speak(
                        if (speakFullDiagnostic) diag.toDiagnosticSpeech()
                        else ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(diag),
                        flushQueue = true
                    )
                    return@launch
                }

                val beforeStops = rebuildStops()
                val beforeKeys = beforeStops.map { stopIdentityKey(it) }.toSet()
                val beforePositionsY = beforeStops.associate { stopIdentityKey(it) to it.bounds.top }
                val beforePositionsX = beforeStops.associate { stopIdentityKey(it) to it.bounds.left }
                val beforeTitle = _lastWindowTitle.value
                val beforeScrollSeq = lastScrollEventSeq

                val metrics = resources.displayMetrics
                val spec = DirectTouchPathPlanner.buildDirectionalSwipe(
                    screenWidthPx = metrics.widthPixels.toFloat(),
                    screenHeightPx = metrics.heightPixels.toFloat(),
                    direction = direction,
                    motion = motion
                )
                directTouchOverlayManager?.temporarilySetPassThrough(true, safetyRestoreMs = spec.durationMs + 900L)
                val primaryResult = try {
                    dispatchDirectGestureSpecWithResult(spec)
                } finally {
                    directTouchOverlayManager?.temporarilySetPassThrough(false)
                }

                val screenBounds = Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
                var afterStops = beforeStops
                var changed = false

                if (primaryResult.succeeded) {
                    afterStops = waitForScrollToSettle(beforeStops)
                    changed = hasAnyScreenChange(
                        beforeStops = beforeStops,
                        afterStops = afterStops,
                        beforeKeys = beforeKeys,
                        beforePositionsY = beforePositionsY,
                        beforePositionsX = beforePositionsX,
                        beforeTitle = beforeTitle,
                        beforeScrollSeq = beforeScrollSeq,
                        scrollBounds = screenBounds,
                        direction = direction
                    )
                }

                var fallbackUsed: ScrollMethod? = null
                var finalOutcome = primaryResult.outcome
                var finalReason = primaryResult.reason
                var hadScrollableNode = false

                // If horizontal page swipe didn't change the screen, automatically try a scrollable pager node!
                val isHorizontal = direction == DirectSwipeDirection.LEFT || direction == DirectSwipeDirection.RIGHT
                if (isHorizontal && ScrollDiagnosticFormatter.shouldTryAlternateMethod(changed, alternateAvailable = true)) {
                    val forwardPage = direction == DirectSwipeDirection.LEFT
                    val pagerNode = findBestHorizontalScrollableNode(findCurrentNode(), forwardPage)
                    if (pagerNode != null) {
                        hadScrollableNode = true
                        fallbackUsed = ScrollMethod.ACCESSIBILITY_NODE
                        val nodeOk = performHorizontalNodeScrollAction(pagerNode, forwardPage)
                        if (nodeOk) {
                            afterStops = waitForScrollToSettle(beforeStops)
                            changed = hasAnyScreenChange(
                                beforeStops = beforeStops,
                                afterStops = afterStops,
                                beforeKeys = beforeKeys,
                                beforePositionsY = beforePositionsY,
                                beforePositionsX = beforePositionsX,
                                beforeTitle = beforeTitle,
                                beforeScrollSeq = beforeScrollSeq,
                                scrollBounds = screenBounds,
                                direction = direction
                            )
                            finalOutcome = DispatchOutcome.COMPLETED
                            finalReason = ""
                        } else if (!primaryResult.succeeded) {
                            finalReason = primaryResult.reason.ifBlank { "page container rejected scroll action" }
                        }
                    }
                } else if (!isHorizontal && ScrollDiagnosticFormatter.shouldTryAlternateMethod(changed, alternateAvailable = true)) {
                    val forwardVert = direction == DirectSwipeDirection.UP
                    val vertNode = findBestScrollableNode(findCurrentNode(), forwardVert)
                    if (vertNode != null) {
                        hadScrollableNode = true
                        if (!primaryResult.succeeded) {
                            fallbackUsed = ScrollMethod.ACCESSIBILITY_NODE
                            val nodeOk = performNodeScrollAction(vertNode, forwardVert)
                            if (nodeOk) {
                                afterStops = waitForScrollToSettle(beforeStops)
                                changed = hasAnyScreenChange(
                                    beforeStops = beforeStops,
                                    afterStops = afterStops,
                                    beforeKeys = beforeKeys,
                                    beforePositionsY = beforePositionsY,
                                    beforePositionsX = beforePositionsX,
                                    beforeTitle = beforeTitle,
                                    beforeScrollSeq = beforeScrollSeq,
                                    scrollBounds = screenBounds,
                                    direction = direction
                                )
                                finalOutcome = DispatchOutcome.COMPLETED
                                finalReason = ""
                            }
                        }
                    }
                }

                val diag = ScrollExecutionDiagnostic(
                    gestureName = gestureName,
                    methodUsed = ScrollMethod.DIRECT_SWIPE,
                    fallbackMethodUsed = fallbackUsed,
                    outcome = finalOutcome,
                    reason = finalReason,
                    screenChanged = changed,
                    isDirectSwipe = true,
                    directionLabel = dirWord
                )
                _lastScrollDiagnostic.value = diag

                if (changed) {
                    app?.container?.earconSoundEngine?.play(
                        if (direction == DirectSwipeDirection.LEFT || direction == DirectSwipeDirection.UP) {
                            EarconType.FOCUS_NEXT
                        } else {
                            EarconType.FOCUS_PREV
                        }
                    )
                } else {
                    app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
                }
                val speech = if (speakFullDiagnostic) {
                    diag.toDiagnosticSpeech()
                } else {
                    ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(diag, hadScrollableNode = hadScrollableNode || isHorizontal)
                }
                app?.container?.ttsManager?.speak(speech, flushQueue = true, delayMs = beforeSpeechDelayMs())
            } catch (t: Throwable) {
                val diag = ScrollExecutionDiagnostic(
                    gestureName = gestureName,
                    methodUsed = ScrollMethod.DIRECT_SWIPE,
                    outcome = DispatchOutcome.CANCELLED,
                    reason = t.message?.take(60).orEmpty().ifBlank { "unexpected error" },
                    screenChanged = false,
                    isDirectSwipe = true,
                    directionLabel = dirWord
                )
                _lastScrollDiagnostic.value = diag
                SafeErrorHandler.reportError(this@ScreenReaderAccessibilityService, "direct swipe", t, diag.toDiagnosticSpeech())
            }
        }
        return true
    }

    private suspend fun dispatchDirectGestureSpecWithResult(spec: DirectGestureSpec): DispatchResult =
        suspendCancellableCoroutine { cont ->
            val resumed = AtomicBoolean(false)
            fun finish(result: DispatchResult) {
                if (resumed.compareAndSet(false, true) && cont.isActive) {
                    cont.resume(result)
                }
            }
            dispatchDirectGestureSpec(spec) { result ->
                finish(result)
            }
        }

    private fun dispatchDirectGestureSpec(
        spec: DirectGestureSpec,
        onDone: (DispatchResult) -> Unit
    ) {
        if (spec.points.isEmpty()) {
            onDone(DispatchResult(DispatchOutcome.CANCELLED, "empty gesture path"))
            return
        }
        if (!isPerformGesturesCapable()) {
            onDone(DispatchResult(DispatchOutcome.UNAVAILABLE, "gesture permission is off in Accessibility Settings"))
            return
        }
        serviceScope.launch {
            directGestureDispatchInProgress = true
            val steppedAside = setTouchInterceptionBypassed(true)
            val finishOnce = AtomicBoolean(false)
            val restoreAndFinish: (DispatchResult) -> Unit = { result ->
                if (finishOnce.compareAndSet(false, true)) {
                    directGestureDispatchInProgress = false
                    if (!_directModeEnabled.value && !practiceBypassActive) {
                        setTouchInterceptionBypassed(false)
                    }
                    onDone(result)
                }
            }
            try {
                // Allow InputDispatcher a brief instant to release touch exploration so the gesture feels native
                if (steppedAside) {
                    delay(45L)
                }

                // Safety guard in case system never calls GestureResultCallback
                val safetyJob = serviceScope.launch {
                    delay((spec.durationMs + 1400L).coerceIn(1500L, 6500L))
                    restoreAndFinish(DispatchResult(DispatchOutcome.TIMEOUT, "system did not confirm gesture completion"))
                }

                val callback = object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        safetyJob.cancel()
                        restoreAndFinish(DispatchResult(DispatchOutcome.COMPLETED))
                        if (_directModeEnabled.value && currentDirectTouchSettings.speakScreenChangesInDirectMode) {
                            serviceScope.launch {
                                delay(240L)
                                refreshScreenOverviewStops()
                            }
                        }
                    }
                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        safetyJob.cancel()
                        restoreAndFinish(DispatchResult(DispatchOutcome.CANCELLED, "interrupted by touch or system"))
                    }
                }

                if (spec.isDrag && spec.holdBeforeDragMs >= 220L && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    // Two-phase real icon drag: Phase 1 holds still so the launcher picks up the icon,
                    // Phase 2 continues the exact same finger stroke along the recorded drag path.
                    val startPt = spec.points.first()
                    val holdPath = Path().apply {
                        moveTo(startPt.x.coerceAtLeast(1f), startPt.y.coerceAtLeast(1f))
                    }
                    val holdStroke = GestureDescription.StrokeDescription(
                        holdPath,
                        0L,
                        spec.holdBeforeDragMs.coerceIn(250L, 1950L),
                        true
                    )
                    val holdDesc = GestureDescription.Builder().addStroke(holdStroke).build()
                    val dragPath = Path().apply {
                        moveTo(startPt.x.coerceAtLeast(1f), startPt.y.coerceAtLeast(1f))
                        for (i in 1 until spec.points.size) {
                            val pt = spec.points[i]
                            lineTo(pt.x.coerceAtLeast(1f), pt.y.coerceAtLeast(1f))
                        }
                    }
                    val acceptedHold = dispatchGesture(holdDesc, object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) {
                            val dragStroke = holdStroke.continueStroke(
                                dragPath,
                                0L,
                                spec.dragDurationMs.coerceIn(120L, 3500L),
                                false
                            )
                            val dragDesc = GestureDescription.Builder().addStroke(dragStroke).build()
                            val acceptedDrag = dispatchGesture(dragDesc, callback, mainHandler)
                            if (!acceptedDrag) {
                                safetyJob.cancel()
                                restoreAndFinish(DispatchResult(DispatchOutcome.REJECTED, "system rejected drag continuation"))
                            }
                        }
                        override fun onCancelled(gestureDescription: GestureDescription?) {
                            safetyJob.cancel()
                            restoreAndFinish(DispatchResult(DispatchOutcome.CANCELLED, "hold before drag was interrupted"))
                        }
                    }, mainHandler)
                    if (!acceptedHold) {
                        safetyJob.cancel()
                        restoreAndFinish(DispatchResult(DispatchOutcome.REJECTED, "system rejected hold gesture"))
                    }
                } else {
                    val path = Path().apply {
                        val first = spec.points.first()
                        moveTo(first.x.coerceAtLeast(1f), first.y.coerceAtLeast(1f))
                        for (i in 1 until spec.points.size) {
                            val pt = spec.points[i]
                            lineTo(pt.x.coerceAtLeast(1f), pt.y.coerceAtLeast(1f))
                        }
                    }
                    val stroke = GestureDescription.StrokeDescription(
                        path,
                        0L,
                        spec.durationMs.coerceIn(40L, 4000L)
                    )
                    val desc = GestureDescription.Builder().addStroke(stroke).build()
                    val accepted = dispatchGesture(desc, callback, mainHandler)
                    if (!accepted) {
                        safetyJob.cancel()
                        restoreAndFinish(DispatchResult(DispatchOutcome.REJECTED, "system rejected gesture dispatch"))
                    }
                }
            } catch (t: Throwable) {
                restoreAndFinish(DispatchResult(DispatchOutcome.CANCELLED, t.message?.take(60).orEmpty().ifBlank { "gesture dispatch error" }))
                SafeErrorHandler.reportError(this@ScreenReaderAccessibilityService, "direct gesture", t, speak = false)
            }
        }
    }

    private fun initDirectTouchOverlay(hapticEngine: com.example.core.HapticAudioEngine) {
        directTouchOverlayManager?.destroy()
        directTouchOverlayManager = DirectTouchOverlayManager(
            service = this,
            hapticAudioEngine = hapticEngine,
            onToggleDirectMode = { toggleDirectMode(speakFeedback = true) },
            onReplayDirectGesture = { spec, done -> dispatchDirectGestureSpec(spec) { _ -> done() } },
            onFingerAtPoint = { rawX, rawY -> announceItemUnderPoint(rawX, rawY) },
            onHandleShortTap = {
                val msg = if (_directModeEnabled.value) {
                    "Direct mode is on. Hold 2 seconds for long press, or hold 4 seconds to turn direct mode off."
                } else {
                    "Hold 2 seconds for long press, or hold 4 seconds to turn direct mode on."
                }
                app?.container?.ttsManager?.speak(msg, flushQueue = true)
            },
            onHandleLongPress = {
                app?.container?.ttsManager?.speak("Long press only. Direct mode unchanged.", flushQueue = true)
                longPressFocused()
            }
        ).also { mgr ->
            mgr.updateState(
                directModeOn = _directModeEnabled.value,
                newSettings = currentDirectTouchSettings,
                practiceBypass = practiceBypassActive
            )
        }
    }

    private fun announceItemUnderPoint(rawX: Float, rawY: Float) {
        val now = System.currentTimeMillis()
        if (now - lastDirectFingerSpokenAtMs < 240L) return
        // Step C: if virtual canvas/region/grid stops are active for this screen, announce the region under the finger.
        if (_visionReadActive.value && visionStops.isNotEmpty()) {
            val vIdx = visionStops.indexOfFirst { it.containsPoint(rawX, rawY) }
            if (vIdx >= 0) {
                val vStop = visionStops[vIdx]
                val vKey = "v|${vStop.left},${vStop.top},${vStop.right},${vStop.bottom}|${vStop.label}"
                if (vKey == lastDirectFingerKey && (now - lastDirectFingerSpokenAtMs) < 1200L) return
                lastDirectFingerKey = vKey
                lastDirectFingerSpokenAtMs = now
                visionIndex = vIdx
                lastFocusedText = vStop.label
                lastFocusedBounds = Rect(vStop.left, vStop.top, vStop.right, vStop.bottom)
                app?.container?.ttsManager?.speak(
                    vStop.spokenText,
                    flushQueue = true,
                    recordAsLast = true
                )
                return
            }
        }
        val stops = if (cachedStops.isNotEmpty()) cachedStops else rebuildStops()
        if (stops.isEmpty()) return
        val candidates = stops.map { stop ->
            NodeBoundsCandidate(
                left = stop.bounds.left,
                top = stop.bounds.top,
                right = stop.bounds.right,
                bottom = stop.bounds.bottom,
                isInteractive = stop.isButton || stop.isLink || stop.isControl || stop.isEditable
            )
        }
        val idx = DirectTouchPathPlanner.selectBestNodeIndex(candidates, rawX, rawY)
        if (idx !in stops.indices) return
        val stop = stops[idx]
        val key = "${stop.bounds.toShortString()}|${stop.label}"
        if (key == lastDirectFingerKey && (now - lastDirectFingerSpokenAtMs) < 1200L) return
        lastDirectFingerKey = key
        lastDirectFingerSpokenAtMs = now
        lastFocusedNode = stop.node
        lastFocusedStop = stop
        lastFocusedBounds = Rect(stop.bounds)
        lastFocusedText = stop.label
        app?.container?.ttsManager?.speak(
            stop.spokenText.ifBlank { stop.label },
            flushQueue = true,
            recordAsLast = true
        )
    }

    override fun onDestroy() {
        try {
            val stillEnabled = KeepAliveForegroundService.isAccessibilityServiceEnabled(this)
            directTouchOverlayManager?.destroy()
            directTouchOverlayManager = null
            _directModeEnabled.value = false
            pendingAutoVisionJob?.cancel()
            activeScrollJob?.cancel()
            serviceScope.cancel()
            _activeService.value = null
            _isRunning.value = false
            runCatching { app?.container?.sensorGestureDetector?.stop() }
            lastFocusedNode = null
            lastFocusedStop = null
            lastFocusedBounds.setEmpty()
            if (stillEnabled) {
                KeepAliveForegroundService.scheduleRestart(this, delayMs = 1_500L)
                SafeErrorHandler.speakSafely(this, "MyScreenReader stopped and is restarting.")
            } else {
                KeepAliveForegroundService.stop(this)
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "service stop", t, speak = false)
        } finally {
            super.onDestroy()
        }
    }

    override fun onInterrupt() {
        runCatching { app?.container?.ttsManager?.stop() }
        resetDualControls(announceIfChanged = false)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        try {
            handleAccessibilityEventInternal(event)
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(
                this,
                "screen reading",
                t,
                "Sorry, could not read that item, but MyScreenReader is still running."
            )
        }
    }

    private fun handleAccessibilityEventInternal(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString().orEmpty()
        if (pkg.isNotEmpty()) {
            _currentAppPackage.value = pkg
        }

        // Capture clicks/long-clicks during Record Mode across any app
        val recorder = app?.container?.automationRecorder
        if (recorder?.isRecording?.value == true) {
            when (event.eventType) {
                AccessibilityEvent.TYPE_VIEW_CLICKED,
                AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                    val source = event.source
                    if (source != null) {
                        val rect = Rect()
                        source.getBoundsInScreen(rect)
                        val metrics = resources.displayMetrics
                        if (metrics.widthPixels > 0 && metrics.heightPixels > 0) {
                            val cxPct = (rect.exactCenterX() / metrics.widthPixels) * 100f
                            val cyPct = (rect.exactCenterY() / metrics.heightPixels) * 100f
                            val action = if (event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
                                TouchRecordAction.LONG_PRESS
                            } else {
                                TouchRecordAction.TAP
                            }
                            recorder.recordTouch(
                                action = action,
                                startXPercent = cxPct,
                                startYPercent = cyPct,
                                appPackage = pkg,
                                appLabel = resolveAppLabel(pkg)
                            )
                        }
                    }
                }
                else -> Unit
            }
        }

        val container = app?.container ?: return
        // Inside Gesture Practice or Demo Phone, never intercept or speak hover/focus events — the practice screen handles raw touch itself
        if ((practiceBypassActive || container.isGestureTestMode.value) && pkg == packageName) {
            return
        }
        val settings = container.currentSpeechSettings.value
        if (!settings.exploreByTouchEnabled &&
            (event.eventType == AccessibilityEvent.TYPE_VIEW_HOVER_ENTER ||
                event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED)
        ) {
            return
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_HOVER_ENTER,
            AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED -> {
                val rawNode = event.source
                val bounds = Rect()
                rawNode?.getBoundsInScreen(bounds)
                val fallbackText = event.contentDescription?.toString()?.trim().orEmpty()
                    .ifBlank { event.text.joinToString(" ").trim() }

                // Unified tree: match the finger against the exact same stop list used by Swipe!
                val stops = rebuildStops()
                val matchIdx = FocusNodeTree.findStopIndexForTouch(stops, bounds, fallbackText)
                val matchedStop = if (matchIdx in stops.indices) stops[matchIdx] else null

                val targetNode = matchedStop?.node ?: resolveFocusableNode(rawNode)
                val targetBounds = matchedStop?.bounds ?: Rect().also { targetNode?.getBoundsInScreen(it) }

                // Step C: if virtual region/canvas stops are cached for this screen and touch lands on a region,
                // speak the virtual region under the finger instead of a silent/generic canvas node.
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_HOVER_ENTER &&
                    _visionReadActive.value && visionStops.isNotEmpty() && !bounds.isEmpty &&
                    (matchedStop == null || ScreenVisionMerger.isGenericOrUnknownLabel(matchedStop.label) ||
                        isLargeCanvasBounds(targetBounds))
                ) {
                    val vIdx = visionStops.indexOfFirst { it.containsPoint(bounds.exactCenterX(), bounds.exactCenterY()) }
                    if (vIdx >= 0) {
                        val vStop = visionStops[vIdx]
                        val now = System.currentTimeMillis()
                        val vKey = "v|${vStop.left},${vStop.top},${vStop.right},${vStop.bottom}|${vStop.label}"
                        if (vKey != lastSpokenKey || (now - lastSpokenAtMs) >= 550L) {
                            lastSpokenKey = vKey
                            lastSpokenAtMs = now
                            visionIndex = vIdx
                            lastFocusedText = vStop.label
                            lastFocusedBounds = Rect(vStop.left, vStop.top, vStop.right, vStop.bottom)
                            announceStop(vStop.spokenText, EarconType.BUTTON, null, false, null)
                        }
                        return
                    }
                }

                val cachedOcr = if (!targetBounds.isEmpty) {
                    cachedItemOcrLabels["${_currentAppPackage.value}|${targetBounds.toShortString()}"]
                } else null
                val rawSpokenText = matchedStop?.spokenText ?: describeNodeFallback(targetNode, fallbackText)
                val rawLabelText = matchedStop?.label ?: fallbackText.ifBlank { rawSpokenText }
                val spokenText = if (!cachedOcr.isNullOrBlank() && ScreenVisionMerger.isGenericOrUnknownLabel(rawLabelText)) {
                    cachedOcr
                } else {
                    rawSpokenText
                }
                val labelText = if (!cachedOcr.isNullOrBlank() && ScreenVisionMerger.isGenericOrUnknownLabel(rawLabelText)) {
                    cachedOcr
                } else {
                    rawLabelText
                }
                val earconType = matchedStop?.earconType ?: EarconType.LIST_ITEM

                if (spokenText.isNotBlank()) {
                    val now = System.currentTimeMillis()
                    val eventKey = "${targetBounds.toShortString()}|$spokenText"

                    if (event.eventType == AccessibilityEvent.TYPE_VIEW_HOVER_ENTER &&
                        targetNode != null &&
                        !targetNode.isAccessibilityFocused
                    ) {
                        runCatching { targetNode.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) }
                    }

                    lastFocusedNode = targetNode
                    lastFocusedStop = matchedStop
                    lastFocusedText = labelText
                    lastFocusedBounds = Rect(targetBounds)
                    textUnitIndex = -1
                    // NOTE: Do NOT reset readingPositionTracker here! Part 1 requires remembering position across focus changes.
                    if (matchIdx >= 0) focusedIndex = matchIdx

                    val suppressedBySwipe = event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED &&
                        (now - suppressNextFocusEventAtMs) < 380L
                    val isDuplicate = eventKey == lastSpokenKey && (now - lastSpokenAtMs) < 550L
                    if (!suppressedBySwipe && !isDuplicate) {
                        lastSpokenKey = eventKey
                        lastSpokenAtMs = now
                        announceStop(
                            spokenText = spokenText,
                            earconType = earconType,
                            sliderFraction = matchedStop?.sliderFraction,
                            boundary = false,
                            directionEarcon = null
                        )
                        maybeAutoReadInaccessibleFocus(
                            stop = matchedStop,
                            bounds = targetBounds,
                            label = labelText,
                            isImageNode = matchedStop?.isImage == true ||
                                targetNode?.className?.toString()?.contains("Image", ignoreCase = true) == true,
                            isInteractive = matchedStop?.let { it.isButton || it.isLink || it.isControl }
                                ?: (targetNode?.isClickable == true)
                        )
                    }
                }
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                val label = event.contentDescription?.toString()
                    ?: event.text.joinToString(" ").trim()
                container.earconSoundEngine.play(EarconType.ACTIVATE)
                if (label.isNotBlank() && !container.earconSoundEngine.shouldMuteItemLabels()) {
                    container.ttsManager.speak(
                        "Opened $label",
                        flushQueue = true,
                        recordAsLast = true,
                        delayMs = beforeSpeechDelayMs()
                    )
                }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                focusedIndex = -1
                textUnitIndex = -1
                clearVisionStops(invalidateCache = true)
                resetDualControls(announceIfChanged = false)
                lastFocusedNode = null
                lastFocusedStop = null
                lastFocusedBounds.setEmpty()
                lastSpokenKey = ""
                val title = event.text.joinToString(" ").trim()
                if (title.isNotBlank()) {
                    _lastWindowTitle.value = title
                }
                refreshScreenOverviewStops()
                if (title.isNotBlank() && pkg != packageName) {
                    container.earconSoundEngine.play(EarconType.WINDOW_OPENED)
                    container.ttsManager.speak(
                        title,
                        flushQueue = true,
                        delayMs = beforeSpeechDelayMs()
                    )
                }
            }
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED -> {
                val msg = event.text.joinToString(" ").trim()
                container.earconSoundEngine.play(EarconType.NOTIFICATION)
                if (msg.isNotBlank()) {
                    container.ttsManager.speak(msg, flushQueue = false, delayMs = beforeSpeechDelayMs())
                }
            }
            AccessibilityEvent.TYPE_ANNOUNCEMENT -> {
                val msg = event.text.joinToString(" ").trim()
                if (msg.isNotBlank()) {
                    container.ttsManager.speak(msg, flushQueue = false)
                }
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                    lastScrollEventAtMs = System.currentTimeMillis()
                    lastScrollEventSeq += 1L
                    clearVisionStops(invalidateCache = true)
                }
                if (_directModeEnabled.value && currentDirectTouchSettings.speakScreenChangesInDirectMode) {
                    val now = System.currentTimeMillis()
                    if (now - lastDirectChangeSpokenAtMs > 650L) {
                        val candidateText = event.text.joinToString(" ").trim()
                            .ifBlank { event.contentDescription?.toString()?.trim().orEmpty() }
                            .ifBlank {
                                if (event.eventType == AccessibilityEvent.TYPE_VIEW_SCROLLED && event.itemCount > 0 && event.fromIndex >= 0) {
                                    "Moved to item ${event.fromIndex + 1} of ${event.itemCount}"
                                } else {
                                    ""
                                }
                            }
                        if (candidateText.isNotBlank() && candidateText != lastDirectChangeText) {
                            lastDirectChangeText = candidateText
                            lastDirectChangeSpokenAtMs = now
                            container.ttsManager.speak(candidateText, flushQueue = false)
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onGesture(gestureId: Int): Boolean {
        return try {
            handleSystemGesture(gestureId, motionSample = null)
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "gesture", t, "Sorry, that gesture failed.")
            false
        }
    }

    override fun onGesture(gestureEvent: AccessibilityGestureEvent): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val motion = extractMotionSample(gestureEvent)
                if (handleSystemGesture(gestureEvent.gestureId, motionSample = motion)) {
                    return true
                }
            }
            super.onGesture(gestureEvent)
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "gesture", t, "Sorry, that gesture failed.")
            false
        }
    }

    private fun extractMotionSample(gestureEvent: AccessibilityGestureEvent): ScrollMotionSample? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        // For compound back-and-forth gestures (up-down, down-up, left-right, right-left),
        // total start-to-end duration includes both legs and would make the direct swipe feel sluggish.
        val id = gestureEvent.gestureId
        if (id == GESTURE_SWIPE_UP_AND_DOWN ||
            id == GESTURE_SWIPE_DOWN_AND_UP ||
            id == GESTURE_SWIPE_LEFT_AND_RIGHT ||
            id == GESTURE_SWIPE_RIGHT_AND_LEFT
        ) {
            return null
        }
        return runCatching {
            val events = gestureEvent.motionEvents
            if (events.size < 2) return null
            val first = events.first()
            val last = events.last()
            val deltaY = last.y - first.y
            val duration = (last.eventTime - first.eventTime).coerceAtLeast(16L)
            ScrollMotionSample(deltaYPx = deltaY, durationMs = duration)
        }.getOrNull()
    }

    private fun handleSystemGesture(
        gestureId: Int,
        motionSample: ScrollMotionSample?
    ): Boolean {
        val container = app?.container ?: return false
        // Bypass system gesture conversion completely while user is inside Gesture Practice or Demo Phone
        if (practiceBypassActive || container.isGestureTestMode.value) {
            return false
        }
        val now = System.currentTimeMillis()
        // Prevent double-triggering if both onGesture overloads fire for the same gesture
        if (gestureId == lastHandledGestureId && (now - lastHandledGestureAtMs) < 260L) {
            return true
        }
        lastHandledGestureId = gestureId
        lastHandledGestureAtMs = now

        val gestureType = mapSystemGestureId(gestureId) ?: return false
        container.handleGesture(gestureType, motionSample)
        return true
    }

    private fun mapSystemGestureId(gestureId: Int): GestureType? {
        return when (gestureId) {
            GESTURE_SWIPE_RIGHT -> GestureType.SWIPE_RIGHT
            GESTURE_SWIPE_LEFT -> GestureType.SWIPE_LEFT
            GESTURE_SWIPE_UP -> GestureType.SWIPE_UP
            GESTURE_SWIPE_DOWN -> GestureType.SWIPE_DOWN
            GESTURE_SWIPE_UP_AND_DOWN -> GestureType.SWIPE_UP_DOWN
            GESTURE_SWIPE_DOWN_AND_UP -> GestureType.SWIPE_DOWN_UP
            GESTURE_SWIPE_LEFT_AND_RIGHT -> GestureType.SWIPE_LEFT_RIGHT
            GESTURE_SWIPE_RIGHT_AND_LEFT -> GestureType.SWIPE_RIGHT_LEFT
            GESTURE_SWIPE_DOWN_AND_RIGHT -> GestureType.L_SHAPE
            GESTURE_SWIPE_DOWN_AND_LEFT -> GestureType.REVERSE_L_SHAPE
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    when (gestureId) {
                        GESTURE_DOUBLE_TAP -> GestureType.DOUBLE_TAP
                        GESTURE_DOUBLE_TAP_AND_HOLD -> GestureType.DOUBLE_TAP_HOLD
                        GESTURE_2_FINGER_SINGLE_TAP -> GestureType.TWO_FINGER_TAP
                        GESTURE_2_FINGER_DOUBLE_TAP -> GestureType.TWO_FINGER_DOUBLE_TAP
                        GESTURE_2_FINGER_TRIPLE_TAP -> GestureType.TWO_FINGER_TRIPLE_TAP
                        GESTURE_2_FINGER_SWIPE_UP -> GestureType.TWO_FINGER_SWIPE_UP
                        GESTURE_2_FINGER_SWIPE_DOWN -> GestureType.TWO_FINGER_SWIPE_DOWN
                        GESTURE_2_FINGER_SWIPE_LEFT -> GestureType.TWO_FINGER_SWIPE_LEFT
                        GESTURE_2_FINGER_SWIPE_RIGHT -> GestureType.TWO_FINGER_SWIPE_RIGHT
                        GESTURE_3_FINGER_SINGLE_TAP -> GestureType.THREE_FINGER_TAP
                        GESTURE_3_FINGER_DOUBLE_TAP -> GestureType.THREE_FINGER_DOUBLE_TAP
                        GESTURE_3_FINGER_TRIPLE_TAP -> GestureType.THREE_FINGER_TRIPLE_TAP
                        GESTURE_3_FINGER_SWIPE_UP -> GestureType.THREE_FINGER_SWIPE_UP
                        GESTURE_3_FINGER_SWIPE_DOWN -> GestureType.THREE_FINGER_SWIPE_DOWN
                        GESTURE_3_FINGER_SWIPE_LEFT -> GestureType.THREE_FINGER_SWIPE_LEFT
                        GESTURE_3_FINGER_SWIPE_RIGHT -> GestureType.THREE_FINGER_SWIPE_RIGHT
                        GESTURE_4_FINGER_SINGLE_TAP -> GestureType.FOUR_FINGER_TAP
                        GESTURE_4_FINGER_DOUBLE_TAP -> GestureType.FOUR_FINGER_DOUBLE_TAP
                        GESTURE_4_FINGER_TRIPLE_TAP -> GestureType.FOUR_FINGER_TRIPLE_TAP
                        GESTURE_4_FINGER_SWIPE_UP -> GestureType.FOUR_FINGER_SWIPE_UP
                        GESTURE_4_FINGER_SWIPE_DOWN -> GestureType.FOUR_FINGER_SWIPE_DOWN
                        GESTURE_4_FINGER_SWIPE_LEFT -> GestureType.FOUR_FINGER_SWIPE_LEFT
                        GESTURE_4_FINGER_SWIPE_RIGHT -> GestureType.FOUR_FINGER_SWIPE_RIGHT
                        else -> null
                    }
                } else null
            }
        }
    }

    // ---- Dual Reading Controls (Control A = Up/Down, Control B = Left/Right) ----
    private fun currentReadingSourceText(): String =
        lastFocusedText.ifBlank { rebuildStops().getOrNull(focusedIndex)?.label.orEmpty() }

    private fun currentReadingItemKey(sourceText: String): String {
        val pkg = _currentAppPackage.value
        return if (pkg.isNotBlank()) "$pkg|$sourceText" else sourceText
    }

    fun cycleControlA(forward: Boolean) {
        val prev = _dualControlState.value.controlA
        val next = DualReadingControlsEngine.cycleControlA(_dualControlState.value, forward)
        val sourceText = currentReadingSourceText()
        readingPositionTracker.onControlChanged(
            isControlA = true,
            previous = prev,
            next = next.controlA,
            itemKey = currentReadingItemKey(sourceText),
            sourceText = sourceText
        )
        _dualControlState.value = next
        _currentNavMode.value = toLegacyNavMode(next.controlA)
        app?.container?.earconSoundEngine?.play(EarconType.FOCUS_NEXT)
        app?.container?.ttsManager?.speak(
            DualReadingControlsEngine.announceControlA(next),
            flushQueue = true,
            delayMs = beforeSpeechDelayMs()
        )
    }

    fun cycleControlB(forward: Boolean) {
        val prev = _dualControlState.value.controlB
        val next = DualReadingControlsEngine.cycleControlB(_dualControlState.value, forward)
        val sourceText = currentReadingSourceText()
        readingPositionTracker.onControlChanged(
            isControlA = false,
            previous = prev,
            next = next.controlB,
            itemKey = currentReadingItemKey(sourceText),
            sourceText = sourceText
        )
        _dualControlState.value = next
        app?.container?.earconSoundEngine?.play(EarconType.FOCUS_NEXT)
        app?.container?.ttsManager?.speak(
            DualReadingControlsEngine.announceControlB(next),
            flushQueue = true,
            delayMs = beforeSpeechDelayMs()
        )
    }

    fun resetDualControls(announceIfChanged: Boolean = false) {
        val wasCustom = !_dualControlState.value.isDefault
        _dualControlState.value = DualReadingControlsEngine.resetToDefault()
        _currentNavMode.value = NavigationMode.DEFAULT
        textUnitIndex = -1
        lastActiveTextControlIsA = null
        readingPositionTracker.resetAll()
        if (announceIfChanged && wasCustom) {
            app?.container?.ttsManager?.speak(
                "Reading controls reset. Left and right: Items. Up and down: Scrolling.",
                flushQueue = false
            )
        }
    }

    fun performControlAAction(forward: Boolean, motionSample: ScrollMotionSample? = null) {
        val option = _dualControlState.value.controlA
        if (option == ReadingControlOption.SCROLL) {
            scrollScreen(forward, motionSample)
            return
        }
        performOptionStep(option = option, forward = forward, isControlA = true)
    }

    fun performControlBAction(forward: Boolean) {
        val option = _dualControlState.value.controlB
        if (_visionReadActive.value && visionStops.isNotEmpty() && option == ReadingControlOption.ITEMS) {
            stepVisionStop(forward)
            return
        }
        if (option == ReadingControlOption.SCROLL) {
            scrollScreen(forward, null)
            return
        }
        performOptionStep(option = option, forward = forward, isControlA = false)
    }

    private fun performOptionStep(option: ReadingControlOption, forward: Boolean, isControlA: Boolean) {
        if (option.isTextGranularity) {
            moveDualTextUnit(forward = forward, option = option, isControlA = isControlA)
            return
        }
        val mode = toLegacyNavMode(option)
        if (forward) moveFocusNextInMode(mode) else moveFocusPreviousInMode(mode)
    }

    private fun moveDualTextUnit(forward: Boolean, option: ReadingControlOption, isControlA: Boolean) {
        val sourceText = currentReadingSourceText()
        if (sourceText.isBlank()) {
            resetDualControls(announceIfChanged = false)
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            app?.container?.ttsManager?.speak("Nothing focused. Controls reset to Items and Scrolling.")
            return
        }
        val itemKey = currentReadingItemKey(sourceText)
        lastActiveTextControlIsA = isControlA
        when (val step = readingPositionTracker.step(isControlA, itemKey, sourceText, option, forward)) {
            ReadingPositionTracker.StepResult.Empty -> {
                app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            }
            is ReadingPositionTracker.StepResult.Boundary -> {
                app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
                app?.container?.ttsManager?.speak(
                    if (step.atEnd) "End of ${option.displayName.lowercase()}" else "Start of ${option.displayName.lowercase()}",
                    delayMs = beforeSpeechDelayMs()
                )
            }
            is ReadingPositionTracker.StepResult.Moved -> {
                app?.container?.earconSoundEngine?.play(if (forward) EarconType.FOCUS_NEXT else EarconType.FOCUS_PREV)
                app?.container?.ttsManager?.speak(step.unit.spoken, flushQueue = true, delayMs = beforeSpeechDelayMs())
            }
        }
    }

    private fun toLegacyNavMode(option: ReadingControlOption): NavigationMode = when (option) {
        ReadingControlOption.SCROLL, ReadingControlOption.ITEMS -> NavigationMode.DEFAULT
        ReadingControlOption.WORDS -> NavigationMode.WORDS
        ReadingControlOption.CHARACTERS -> NavigationMode.CHARACTERS
        ReadingControlOption.LINES -> NavigationMode.LINES
        ReadingControlOption.PARAGRAPHS -> NavigationMode.PARAGRAPHS
        ReadingControlOption.HEADINGS -> NavigationMode.HEADINGS
        ReadingControlOption.BUTTONS -> NavigationMode.BUTTONS
        ReadingControlOption.LINKS -> NavigationMode.LINKS
        ReadingControlOption.CONTROLS -> NavigationMode.CONTROLS
        ReadingControlOption.EDIT_BOXES -> NavigationMode.EDIT_BOXES
    }

    // ---- Read Everything (Accessibility Tree + On-Device OCR / Icon Shapes / Canvas Regions) ----
    private fun clearVisionStops(invalidateCache: Boolean = false) {
        visionStops = emptyList()
        visionIndex = -1
        _visionReadActive.value = false
        if (invalidateCache) {
            cachedVisionSignature = ""
            cachedVisionStops = emptyList()
            lastAutoScannedCanvasSig = ""
            pendingAutoVisionJob?.cancel()
            pendingAutoVisionJob = null
        }
    }

    private fun isLargeCanvasBounds(bounds: Rect): Boolean {
        val metrics = resources.displayMetrics
        val screenArea = metrics.widthPixels.toLong().coerceAtLeast(1L) * metrics.heightPixels.toLong().coerceAtLeast(1L)
        val area = bounds.width().toLong().coerceAtLeast(0L) * bounds.height().toLong().coerceAtLeast(0L)
        return area >= (screenArea * 0.28f)
    }

    private fun findLargeInaccessibleCanvasRect(
        treeStops: List<FocusNodeTree.FocusStop>,
        screenW: Int,
        screenH: Int
    ): LabelTransformer.BoundsBox? {
        if (treeStops.isEmpty()) {
            return LabelTransformer.BoundsBox(0, 0, screenW, screenH)
        }
        val meaningfulCount = treeStops.count {
            !ScreenVisionMerger.isGenericOrUnknownLabel(it.label) && !isLargeCanvasBounds(it.bounds)
        }
        val giant = treeStops.firstOrNull { isLargeCanvasBounds(it.bounds) && !it.isEditable }
        if (giant != null && meaningfulCount <= 1) {
            return LabelTransformer.BoundsBox(giant.bounds.left, giant.bounds.top, giant.bounds.right, giant.bounds.bottom)
        }
        return if (meaningfulCount == 0 && treeStops.size <= 2) {
            LabelTransformer.BoundsBox(0, 0, screenW, screenH)
        } else {
            null
        }
    }

    private fun maybeAutoReadInaccessibleFocus(
        stop: FocusNodeTree.FocusStop?,
        bounds: Rect,
        label: String,
        isImageNode: Boolean,
        isInteractive: Boolean
    ) {
        if (!currentVerbositySettings.readInaccessibleScreens) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (visionScanInProgress) return
        if (bounds.isEmpty || bounds.width() < 16 || bounds.height() < 16) return

        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels.coerceAtLeast(1)
        val screenH = metrics.heightPixels.coerceAtLeast(1)

        // Step C: Large custom canvas/piano/game view with no useful accessibility children
        val treeStops = cachedStops
        val canvasRect = findLargeInaccessibleCanvasRect(treeStops, screenW, screenH)
        if (canvasRect != null && isLargeCanvasBounds(bounds)) {
            val canvasSig = "${_currentAppPackage.value}|${_lastWindowTitle.value}|${canvasRect.left},${canvasRect.top},${canvasRect.right},${canvasRect.bottom}"
            if (canvasSig == lastAutoScannedCanvasSig && cachedVisionStops.isNotEmpty()) {
                visionStops = cachedVisionStops
                _visionReadActive.value = true
                return
            }
            lastAutoScannedCanvasSig = canvasSig
            readEverythingWithVision()
            return
        }

        // Step A & B: Focused item is an image or has an unlabeled/generic name
        val needsInspection = isImageNode || ScreenVisionMerger.isGenericOrUnknownLabel(label)
        if (!needsInspection) return

        val itemCacheKey = "${_currentAppPackage.value}|${bounds.toShortString()}"
        val cached = cachedItemOcrLabels[itemCacheKey]
        if (!cached.isNullOrBlank()) {
            lastFocusedText = cached
            app?.container?.ttsManager?.speak(cached, flushQueue = true)
            return
        }

        pendingAutoVisionJob?.cancel()
        val rectCopy = Rect(bounds)
        pendingAutoVisionJob = serviceScope.launch {
            // Speak a short cue ONLY if screenshot + OCR takes noticeable time (> 450ms)
            val noticeJob = launch {
                delay(450L)
                app?.container?.ttsManager?.speak("Reading picture", flushQueue = false)
            }
            try {
                captureScreenshotBitmap()?.let { bmp ->
                    val resultLabel = try {
                        val ocrText = screenVisionReader.scanRegionForText(
                            bitmap = bmp,
                            rectLeft = rectCopy.left,
                            rectTop = rectCopy.top,
                            rectRight = rectCopy.right,
                            rectBottom = rectCopy.bottom,
                            screenWidth = screenW,
                            screenHeight = screenH
                        )
                        if (ocrText.isNotBlank()) {
                            ocrText
                        } else if (isInteractive) {
                            screenVisionReader.classifyIconInRegion(
                                bitmap = bmp,
                                rectLeft = rectCopy.left,
                                rectTop = rectCopy.top,
                                rectRight = rectCopy.right,
                                rectBottom = rectCopy.bottom,
                                screenWidth = screenW,
                                screenHeight = screenH
                            ).orEmpty()
                        } else {
                            ""
                        }
                    } finally {
                        runCatching { bmp.recycle() }
                    }
                    noticeJob.cancel()
                    if (resultLabel.isNotBlank()) {
                        cachedItemOcrLabels[itemCacheKey] = resultLabel
                        if (lastFocusedBounds == rectCopy) {
                            lastFocusedText = resultLabel
                        }
                        app?.container?.ttsManager?.speak(resultLabel, flushQueue = true, recordAsLast = true)
                    } else if (isImageNode || ScreenVisionMerger.isGenericOrUnknownLabel(label)) {
                        val fallbackMsg = if (isInteractive) {
                            "No text found. Unlabeled button."
                        } else {
                            "No text found in this picture."
                        }
                        app?.container?.ttsManager?.speak(fallbackMsg, flushQueue = false)
                    }
                } ?: run {
                    noticeJob.cancel()
                }
            } catch (_: Throwable) {
                noticeJob.cancel()
            }
        }
    }

    private suspend fun captureScreenshotBitmap(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            try {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val bmp = try {
                                val hwBuffer = screenshot.hardwareBuffer
                                try {
                                    val wrapped = Bitmap.wrapHardwareBuffer(hwBuffer, screenshot.colorSpace)
                                    wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                                } finally {
                                    runCatching { hwBuffer.close() }
                                }
                            } catch (_: Throwable) {
                                null
                            }
                            if (cont.isActive) cont.resume(bmp)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            } catch (_: Throwable) {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private fun stepVisionStop(forward: Boolean) {
        val stops = visionStops
        if (stops.isEmpty()) {
            clearVisionStops()
            return
        }
        val next = if (visionIndex < 0) {
            0
        } else if (forward) {
            (visionIndex + 1).coerceAtMost(stops.lastIndex)
        } else {
            (visionIndex - 1).coerceAtLeast(0)
        }
        val hitEdge = (next == visionIndex && stops.size > 1) || stops.size == 1 && visionIndex == 0
        visionIndex = next
        val stop = stops[next]
        lastFocusedText = stop.label
        lastFocusedBounds = Rect(stop.left, stop.top, stop.right, stop.bottom)
        app?.container?.earconSoundEngine?.play(
            if (hitEdge) EarconType.BOUNDARY else if (forward) EarconType.FOCUS_NEXT else EarconType.FOCUS_PREV
        )
        val prefix = if (hitEdge) {
            if (forward) "Last item. " else "First item. "
        } else ""
        app?.container?.ttsManager?.speak(
            prefix + stop.spokenText,
            flushQueue = true,
            recordAsLast = true,
            delayMs = beforeSpeechDelayMs()
        )
    }

    fun readEverythingWithVision() {
        if (!currentVerbositySettings.readInaccessibleScreens) {
            app?.container?.ttsManager?.speak("Read inaccessible screens is turned off in Verbosity Settings.", flushQueue = true)
            return
        }
        if (visionScanInProgress) {
            app?.container?.ttsManager?.speak("Still scanning screen.", flushQueue = true)
            return
        }
        val treeStops = rebuildStops()
        val treeBoxes = treeStops.map { stop ->
            VisionBox(
                label = stop.label,
                left = stop.bounds.left,
                top = stop.bounds.top,
                right = stop.bounds.right,
                bottom = stop.bounds.bottom,
                source = VisionSource.TREE,
                isInteractive = stop.isButton || stop.isLink || stop.isControl || stop.isEditable,
                roleName = stop.roleName
            )
        }
        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels.coerceAtLeast(1)
        val screenH = metrics.heightPixels.coerceAtLeast(1)
        val sig = ScreenVisionMerger.computeScreenSignature(_currentAppPackage.value, _lastWindowTitle.value, treeBoxes)

        // Reuse cached result when the screen has not changed — do NOT re-run OCR on every swipe!
        if (sig == cachedVisionSignature && cachedVisionStops.isNotEmpty()) {
            applyVisionResults(cachedVisionStops, visionAvailable = true)
            return
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val fallbackMerged = ScreenVisionMerger.merge(treeBoxes, emptyList(), emptyList(), screenW, screenH)
            applyVisionResults(fallbackMerged, visionAvailable = false)
            return
        }

        val canvasRect = findLargeInaccessibleCanvasRect(treeStops, screenW, screenH)
        visionScanInProgress = true
        serviceScope.launch {
            val noticeJob = launch {
                delay(400L)
                app?.container?.ttsManager?.speak("Reading picture", flushQueue = true)
            }
            val copyBitmap = captureScreenshotBitmap()
            if (copyBitmap == null) {
                noticeJob.cancel()
                visionScanInProgress = false
                val fallbackMerged = ScreenVisionMerger.merge(treeBoxes, emptyList(), emptyList(), screenW, screenH)
                applyVisionResults(fallbackMerged, visionAvailable = false)
                return@launch
            }
            val merged = try {
                kotlinx.coroutines.withContext(Dispatchers.Default) {
                    screenVisionReader.scanBitmap(
                        bitmap = copyBitmap,
                        screenWidth = screenW,
                        screenHeight = screenH,
                        treeBoxes = treeBoxes,
                        largeInaccessibleRect = canvasRect
                    )
                }
            } catch (_: Throwable) {
                ScreenVisionMerger.merge(treeBoxes, emptyList(), emptyList(), screenW, screenH)
            } finally {
                runCatching { copyBitmap.recycle() }
                noticeJob.cancel()
            }
            visionScanInProgress = false
            cachedVisionSignature = sig
            cachedVisionStops = merged
            applyVisionResults(merged, visionAvailable = true)
        }
    }

    private fun applyVisionResults(results: List<ScreenVisionStop>, visionAvailable: Boolean) {
        if (results.isEmpty()) {
            clearVisionStops()
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            app?.container?.ttsManager?.speak(
                if (visionAvailable) "No text or visible items found on this screen."
                else "Screen vision is not available right now, and no screen items were found.",
                flushQueue = true
            )
            return
        }
        visionStops = results
        visionIndex = 0
        _visionReadActive.value = true
        val ocrCount = results.count { it.source == VisionSource.OCR_TEXT }
        val objCount = results.count { it.source == VisionSource.VISUAL_OBJECT }
        val regionCount = results.count { it.source == VisionSource.CANVAS_REGION }
        val zoneCount = results.count { it.source == VisionSource.GRID_ZONE }
        val first = results.first()
        lastFocusedText = first.label
        lastFocusedBounds = Rect(first.left, first.top, first.right, first.bottom)

        val summary = buildString {
            append("Found ${results.size} items")
            if (visionAvailable && (ocrCount > 0 || objCount > 0 || regionCount > 0 || zoneCount > 0)) {
                val extras = buildList {
                    if (ocrCount > 0) add("$ocrCount text in images")
                    if (objCount > 0) add("$objCount visible items")
                    if (regionCount > 0) add("$regionCount screen regions")
                    if (zoneCount > 0) add("$zoneCount screen zones")
                }
                append(", including ").append(extras.joinToString(" and "))
            } else if (!visionAvailable) {
                append(" from accessibility tree only. Screen image scan requires Android 11 or newer")
            }
            append(". Swipe right for next, double tap to press. First: ")
            append(first.spokenText)
        }
        app?.container?.earconSoundEngine?.play(EarconType.WINDOW_OPENED)
        app?.container?.ttsManager?.speak(summary, flushQueue = true, recordAsLast = true)
    }

    // ---- Navigation Modes (Reading Controls — kept compatible) ----
    fun setNavigationMode(mode: NavigationMode) {
        val prev = _dualControlState.value.controlA
        _currentNavMode.value = mode
        textUnitIndex = -1
        val mapped = when (mode) {
            NavigationMode.DEFAULT -> ReadingControlOption.SCROLL
            NavigationMode.CHARACTERS -> ReadingControlOption.CHARACTERS
            NavigationMode.WORDS -> ReadingControlOption.WORDS
            NavigationMode.LINES -> ReadingControlOption.LINES
            NavigationMode.PARAGRAPHS -> ReadingControlOption.PARAGRAPHS
            NavigationMode.HEADINGS,
            NavigationMode.HEADING_1,
            NavigationMode.HEADING_2,
            NavigationMode.HEADING_3 -> ReadingControlOption.HEADINGS
            NavigationMode.BUTTONS -> ReadingControlOption.BUTTONS
            NavigationMode.LINKS -> ReadingControlOption.LINKS
            NavigationMode.CONTROLS -> ReadingControlOption.CONTROLS
            NavigationMode.EDIT_BOXES -> ReadingControlOption.EDIT_BOXES
            else -> ReadingControlOption.SCROLL
        }
        val sourceText = currentReadingSourceText()
        readingPositionTracker.onControlChanged(
            isControlA = true,
            previous = prev,
            next = mapped,
            itemKey = currentReadingItemKey(sourceText),
            sourceText = sourceText
        )
        _dualControlState.value = _dualControlState.value.copy(controlA = mapped)
        app?.container?.earconSoundEngine?.play(EarconType.FOCUS_NEXT)
        app?.container?.ttsManager?.speak(
            "Control A: ${mapped.displayName}",
            flushQueue = true,
            delayMs = beforeSpeechDelayMs()
        )
    }

    fun cycleNavigationMode(forward: Boolean) {
        cycleControlA(forward)
    }

    fun setGranularity(newGranularity: ReadingGranularity) {
        val mode = when (newGranularity) {
            ReadingGranularity.CHARACTER -> NavigationMode.CHARACTERS
            ReadingGranularity.WORD -> NavigationMode.WORDS
            ReadingGranularity.LINE -> NavigationMode.LINES
            ReadingGranularity.PARAGRAPH -> NavigationMode.PARAGRAPHS
            ReadingGranularity.DEFAULT -> NavigationMode.DEFAULT
        }
        setNavigationMode(mode)
    }

    // ---- Screen Overview & Where Am I ----
    fun refreshScreenOverviewStops(): List<ScreenStopSummary> {
        val stops = rebuildStops()
        val summaries = stops.map { it.toSummary() }
        _screenOverviewStops.value = summaries
        return summaries
    }

    fun speakScreenOverview() {
        val stops = rebuildStops()
        val summary = FocusNodeTree.buildScreenOverviewSummary(stops)
        app?.container?.earconSoundEngine?.play(EarconType.WINDOW_OPENED)
        app?.container?.ttsManager?.speak(summary, flushQueue = true, delayMs = beforeSpeechDelayMs())
    }

    fun jumpToStop(summary: ScreenStopSummary) {
        val stops = rebuildStops()
        val match = stops.firstOrNull {
            it.bounds.left == summary.left && it.bounds.top == summary.top &&
                it.bounds.right == summary.right && it.bounds.bottom == summary.bottom
        } ?: stops.firstOrNull { it.label == summary.label }
        if (match == null) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            app?.container?.ttsManager?.speak("That item is no longer on screen.")
            return
        }
        focusedIndex = match.index
        focusAndSpeakStop(match, boundary = match.index == 0 || match.index == stops.lastIndex, directionEarcon = EarconType.FOCUS_NEXT)
    }

    fun speakWhereAmI() {
        val stops = rebuildStops()
        val pkg = _currentAppPackage.value
        val appLabel = if (pkg.isNotBlank()) resolveAppLabel(pkg) else "Unknown app"
        val title = _lastWindowTitle.value.ifBlank { stops.firstOrNull { it.headingLevel > 0 }?.label.orEmpty() }
        val focused = lastFocusedStop?.let { old -> stops.firstOrNull { it.bounds == old.bounds } ?: old }
            ?: stops.getOrNull(focusedIndex)

        val message = buildString {
            append("App: ").append(appLabel).append(". ")
            if (title.isNotBlank()) append("Screen: ").append(title).append(". ")
            if (focused != null) {
                append("Focused: ").append(focused.label).append(", ").append(focused.positionText).append(".")
            } else {
                append("No item focused yet. Total ${stops.size} items on screen.")
            }
        }
        app?.container?.earconSoundEngine?.play(EarconType.HEADING)
        app?.container?.ttsManager?.speak(message, flushQueue = true, delayMs = beforeSpeechDelayMs())
    }

    // ---- Global Navigation ----
    fun goHome(): Boolean {
        app?.container?.earconSoundEngine?.play(EarconType.BACK_HOME)
        return performGlobalAction(GLOBAL_ACTION_HOME)
    }

    fun goBack(): Boolean {
        app?.container?.earconSoundEngine?.play(EarconType.BACK_HOME)
        return performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun openRecents(): Boolean {
        app?.container?.earconSoundEngine?.play(EarconType.WINDOW_OPENED)
        return performGlobalAction(GLOBAL_ACTION_RECENTS)
    }

    fun openNotifications(): Boolean {
        app?.container?.earconSoundEngine?.play(EarconType.NOTIFICATION)
        return performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    }

    fun openQuickSettings(): Boolean {
        app?.container?.earconSoundEngine?.play(EarconType.WINDOW_OPENED)
        return performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
    }

    fun lockScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            app?.container?.earconSoundEngine?.play(EarconType.BACK_HOME)
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun takeScreenShot(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            app?.container?.earconSoundEngine?.play(EarconType.IMAGE)
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }
    }

    // ---- Unified Swipe Navigation ----
    private fun rebuildStops(): List<FocusNodeTree.FocusStop> {
        return try {
            val root = rootInActiveWindow ?: return emptyList()
            val stops = FocusNodeTree.buildStops(root, currentFocusSettings, currentVerbositySettings)
            cachedStops = stops
            _screenOverviewStops.value = stops.map { it.toSummary() }
            stops
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "screen scan", t, speak = false)
            emptyList()
        }
    }

    fun moveFocusNext() {
        performControlBAction(forward = true)
    }

    fun moveFocusPrevious() {
        performControlBAction(forward = false)
    }

    private fun moveFocusNextInMode(mode: NavigationMode) {
        val allStops = rebuildStops()
        val filtered = FocusNodeTree.filterByMode(allStops, mode)
        if (filtered.isEmpty()) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            app?.container?.ttsManager?.speak("No ${mode.pluralEmptyName} found on this screen.", delayMs = beforeSpeechDelayMs())
            return
        }
        val currentPos = filtered.indexOfFirst { it.index == focusedIndex }
        val targetPos = if (currentPos < 0) {
            filtered.indexOfFirst { it.index > focusedIndex }.takeIf { it >= 0 } ?: 0
        } else if (currentPos < filtered.lastIndex) {
            currentPos + 1
        } else {
            scrollAndFocus(
                forward = true,
                filterMode = mode,
                preferLastNew = false,
                isAutoScroll = true
            )
            return
        }
        val target = filtered[targetPos]
        focusedIndex = target.index
        focusAndSpeakStop(
            stop = target,
            boundary = false,
            directionEarcon = EarconType.FOCUS_NEXT
        )
    }

    private fun moveFocusPreviousInMode(mode: NavigationMode) {
        val allStops = rebuildStops()
        val filtered = FocusNodeTree.filterByMode(allStops, mode)
        if (filtered.isEmpty()) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            app?.container?.ttsManager?.speak("No ${mode.pluralEmptyName} found on this screen.", delayMs = beforeSpeechDelayMs())
            return
        }
        val currentPos = filtered.indexOfFirst { it.index == focusedIndex }
        val targetPos = if (currentPos < 0) {
            filtered.indexOfLast { it.index < focusedIndex }.takeIf { it >= 0 } ?: 0
        } else if (currentPos > 0) {
            currentPos - 1
        } else {
            scrollAndFocus(
                forward = false,
                filterMode = mode,
                preferLastNew = true,
                isAutoScroll = true
            )
            return
        }
        val target = filtered[targetPos]
        focusedIndex = target.index
        focusAndSpeakStop(
            stop = target,
            boundary = false,
            directionEarcon = EarconType.FOCUS_PREV
        )
    }

    fun moveFocusFirst() {
        val stops = rebuildStops()
        if (stops.isEmpty()) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            app?.container?.ttsManager?.speak("No items on screen", delayMs = beforeSpeechDelayMs())
            return
        }
        focusedIndex = stops.first().index
        focusAndSpeakStop(
            stop = stops.first(),
            boundary = true,
            directionEarcon = EarconType.FOCUS_PREV,
            spokenPrefix = "First item"
        )
    }

    fun moveFocusLast() {
        val stops = rebuildStops()
        if (stops.isEmpty()) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            app?.container?.ttsManager?.speak("No items on screen", delayMs = beforeSpeechDelayMs())
            return
        }
        focusedIndex = stops.last().index
        focusAndSpeakStop(
            stop = stops.last(),
            boundary = true,
            directionEarcon = EarconType.FOCUS_NEXT,
            spokenPrefix = "Last item"
        )
    }

    private fun isTextGranularityMode(mode: NavigationMode): Boolean {
        return mode == NavigationMode.CHARACTERS ||
            mode == NavigationMode.WORDS ||
            mode == NavigationMode.LINES ||
            mode == NavigationMode.PARAGRAPHS
    }

    private fun moveTextUnit(forward: Boolean, mode: NavigationMode) {
        val sourceText = lastFocusedText.ifBlank {
            rebuildStops().getOrNull(focusedIndex)?.label.orEmpty()
        }
        if (sourceText.isBlank()) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            app?.container?.ttsManager?.speak("Focus an item with text first.")
            return
        }
        val units = when (mode) {
            NavigationMode.CHARACTERS -> sourceText.toCharArray().map { DualReadingControlsEngine.speakCharacter(it) }
            NavigationMode.WORDS -> sourceText.split(Regex("\\s+")).filter { it.isNotBlank() }
            NavigationMode.LINES -> sourceText.split('\n').map { it.trim() }.filter { it.isNotBlank() }
            NavigationMode.PARAGRAPHS -> sourceText.split(Regex("\n\\s*\n|(?<=[.!?])\\s+")).map { it.trim() }.filter { it.isNotBlank() }
            else -> listOf(sourceText)
        }
        if (units.isEmpty()) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            return
        }
        val next = if (forward) textUnitIndex + 1 else textUnitIndex - 1
        if (next < 0 || next > units.lastIndex) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            app?.container?.ttsManager?.speak(if (forward) "End of text" else "Start of text", delayMs = beforeSpeechDelayMs())
            return
        }
        textUnitIndex = next
        app?.container?.earconSoundEngine?.play(if (forward) EarconType.FOCUS_NEXT else EarconType.FOCUS_PREV)
        app?.container?.ttsManager?.speak(units[next], flushQueue = true, delayMs = beforeSpeechDelayMs())
    }

    private fun focusAndSpeakStop(
        stop: FocusNodeTree.FocusStop,
        boundary: Boolean,
        directionEarcon: EarconType?,
        spokenPrefix: String? = null
    ) {
        lastFocusedNode = stop.node
        lastFocusedStop = stop
        lastFocusedBounds = Rect(stop.bounds)
        lastFocusedText = stop.label
        textUnitIndex = -1
        val now = System.currentTimeMillis()
        suppressNextFocusEventAtMs = now
        lastSpokenKey = "${stop.bounds.toShortString()}|${stop.spokenText}"
        lastSpokenAtMs = now
        runCatching { stop.node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS) }
        val fullText = if (!spokenPrefix.isNullOrBlank()) {
            "$spokenPrefix. ${stop.spokenText}"
        } else {
            stop.spokenText
        }
        announceStop(
            spokenText = fullText,
            earconType = stop.earconType,
            sliderFraction = stop.sliderFraction,
            boundary = boundary,
            directionEarcon = directionEarcon
        )
    }

    private fun announceStop(
        spokenText: String,
        earconType: EarconType,
        sliderFraction: Float?,
        boundary: Boolean,
        directionEarcon: EarconType?
    ) {
        val container = app?.container ?: return
        val earcons = container.earconSoundEngine
        if (directionEarcon != null) {
            earcons.play(directionEarcon)
        }
        if (boundary) {
            earcons.play(EarconType.BOUNDARY)
        }
        earcons.play(earconType, sliderValue = sliderFraction)

        if (!earcons.shouldMuteItemLabels()) {
            container.ttsManager.speak(
                text = spokenText,
                flushQueue = true,
                recordAsLast = true,
                delayMs = beforeSpeechDelayMs()
            )
        }
    }

    private fun beforeSpeechDelayMs(): Long {
        val mode = app?.container?.earconSoundEngine?.timingMode() ?: return 0L
        return if (mode == SoundTimingMode.BEFORE_SPEECH) 75L else 0L
    }

    fun activateFocused(): Boolean {
        return try {
            if (_visionReadActive.value && visionIndex in visionStops.indices) {
                val target = visionStops[visionIndex]
                app?.container?.earconSoundEngine?.play(EarconType.ACTIVATE)
                dispatchTapPx(target.centerX, target.centerY)
                app?.container?.ttsManager?.speak("Tapped ${target.label}", flushQueue = true)
                return true
            }
            val node = findCurrentNode() ?: return false
            app?.container?.earconSoundEngine?.play(EarconType.ACTIVATE)
            val clicked = node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            if (!clicked && !lastFocusedBounds.isEmpty) {
                dispatchTapPx(lastFocusedBounds.exactCenterX(), lastFocusedBounds.exactCenterY())
                return true
            }
            clicked
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "button click", t, "Sorry, could not tap that item.")
            false
        }
    }

    private fun dispatchTapPx(x: Float, y: Float, durationMs: Long = 70L) {
        val safeX = x.coerceAtLeast(1f)
        val safeY = y.coerceAtLeast(1f)
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val desc = GestureDescription.Builder().addStroke(stroke).build()
        runCatching { dispatchGesture(desc, null, null) }
    }

    fun longPressFocused(): Boolean {
        return try {
            val node = findCurrentNode() ?: return false
            app?.container?.earconSoundEngine?.play(EarconType.ACTIVATE)
            node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(this, "long press", t, "Sorry, could not long press that item.")
            false
        }
    }

    fun scrollScreen(
        forward: Boolean,
        motionSample: ScrollMotionSample? = null,
        speakFullDiagnostic: Boolean = false
    ): Boolean {
        return scrollAndFocus(
            forward = forward,
            filterMode = null,
            preferLastNew = false,
            isAutoScroll = false,
            motionSample = motionSample,
            speakFullDiagnostic = speakFullDiagnostic
        )
    }

    private fun scrollAndFocus(
        forward: Boolean,
        filterMode: NavigationMode?,
        preferLastNew: Boolean,
        isAutoScroll: Boolean,
        motionSample: ScrollMotionSample? = null,
        speakFullDiagnostic: Boolean = false
    ): Boolean {
        if (activeScrollJob?.isActive == true && !speakFullDiagnostic) {
            return false
        }
        activeScrollJob = serviceScope.launch {
            try {
                performSmartScroll(
                    forward = forward,
                    filterMode = filterMode,
                    preferLastNew = preferLastNew,
                    isAutoScroll = isAutoScroll,
                    motionSample = motionSample,
                    speakFullDiagnostic = speakFullDiagnostic
                )
            } catch (t: Throwable) {
                SafeErrorHandler.reportError(
                    this@ScreenReaderAccessibilityService,
                    "scrolling",
                    t,
                    "Swipe cancelled. Unexpected scrolling error."
                )
            }
        }
        return true
    }

    private suspend fun performSmartScroll(
        forward: Boolean,
        filterMode: NavigationMode?,
        preferLastNew: Boolean,
        isAutoScroll: Boolean,
        motionSample: ScrollMotionSample? = null,
        speakFullDiagnostic: Boolean = false
    ) {
        val gestureName = if (forward) "Swipe Down (Scroll Down)" else "Swipe Up (Scroll Up)"
        val dirWord = if (forward) "down" else "up"

        val beforeStops = rebuildStops()
        val beforeKeys = beforeStops.map { stopIdentityKey(it) }.toSet()
        val beforePositions = beforeStops.associate { stopIdentityKey(it) to it.bounds.top }
        val beforeScrollSeq = lastScrollEventSeq
        val anchorNode = findCurrentNode()

        val targetNode = findBestScrollableNode(anchorNode, forward)
        val scrollBounds = Rect()
        if (targetNode != null) {
            runCatching { targetNode.getBoundsInScreen(scrollBounds) }
        }
        if (scrollBounds.isEmpty) {
            val metrics = resources.displayMetrics
            scrollBounds.set(0, 0, metrics.widthPixels, metrics.heightPixels)
        }

        var afterStops = beforeStops
        var changed = false
        var primaryMethod = ScrollMethod.NONE
        var fallbackMethod: ScrollMethod? = null
        var finalOutcome = DispatchOutcome.UNAVAILABLE
        var finalReason = "no scroll method available"

        val hasRealMotion = motionSample != null && motionSample.distancePx >= 8f

        suspend fun runGestureAttempt(): DispatchResult {
            if (!isPerformGesturesCapable()) {
                return DispatchResult(
                    DispatchOutcome.UNAVAILABLE,
                    "gesture permission is off in Accessibility Settings"
                )
            }
            return dispatchProportionalScrollSwipeWithResult(scrollBounds, forward, motionSample)
        }

        suspend fun runNodeAttempt(): DispatchResult {
            val node = targetNode ?: return DispatchResult(
                DispatchOutcome.UNAVAILABLE,
                "no scrollable list found on screen"
            )
            val performed = performNodeScrollAction(node, forward)
            return if (performed) {
                DispatchResult(DispatchOutcome.COMPLETED)
            } else {
                DispatchResult(
                    DispatchOutcome.REJECTED,
                    "list rejected accessibility scroll action"
                )
            }
        }

        // Choose first method honestly:
        // - If user provided measured proportional finger motion -> try real finger drag first.
        // - Otherwise (Android < 14, voice, test button, or auto-scroll) -> try real scrollable node action first.
        // ALWAYS verify visible items before and after. If screen did NOT change, automatically try the OTHER method!
        val tryDragFirst = !isAutoScroll && hasRealMotion

        if (tryDragFirst) {
            primaryMethod = ScrollMethod.GESTURE_DRAG
            val firstRes = runGestureAttempt()
            finalOutcome = firstRes.outcome
            finalReason = firstRes.reason
            if (firstRes.succeeded) {
                afterStops = waitForScrollToSettle(beforeStops)
                changed = hasScrollChanged(
                    beforeStops, afterStops, beforeKeys, beforePositions, scrollBounds, forward, beforeScrollSeq
                )
            }
            if (ScrollDiagnosticFormatter.shouldTryAlternateMethod(changed, alternateAvailable = targetNode != null)) {
                fallbackMethod = ScrollMethod.ACCESSIBILITY_NODE
                val secondRes = runNodeAttempt()
                if (secondRes.succeeded) {
                    afterStops = waitForScrollToSettle(beforeStops)
                    changed = hasScrollChanged(
                        beforeStops, afterStops, beforeKeys, beforePositions, scrollBounds, forward, beforeScrollSeq
                    )
                    if (changed) {
                        finalOutcome = DispatchOutcome.COMPLETED
                        finalReason = ""
                    } else if (!firstRes.succeeded) {
                        finalOutcome = DispatchOutcome.COMPLETED
                        finalReason = ""
                    }
                } else if (!firstRes.succeeded) {
                    finalReason = "${firstRes.reason}; ${secondRes.reason}"
                }
            }
        } else {
            if (targetNode != null) {
                primaryMethod = ScrollMethod.ACCESSIBILITY_NODE
                val firstRes = runNodeAttempt()
                finalOutcome = firstRes.outcome
                finalReason = firstRes.reason
                if (firstRes.succeeded) {
                    afterStops = waitForScrollToSettle(beforeStops)
                    changed = hasScrollChanged(
                        beforeStops, afterStops, beforeKeys, beforePositions, scrollBounds, forward, beforeScrollSeq
                    )
                }
                if (ScrollDiagnosticFormatter.shouldTryAlternateMethod(changed, alternateAvailable = true)) {
                    fallbackMethod = ScrollMethod.GESTURE_DRAG
                    val secondRes = runGestureAttempt()
                    if (secondRes.succeeded) {
                        afterStops = waitForScrollToSettle(beforeStops)
                        changed = hasScrollChanged(
                            beforeStops, afterStops, beforeKeys, beforePositions, scrollBounds, forward, beforeScrollSeq
                        )
                        finalOutcome = DispatchOutcome.COMPLETED
                        finalReason = ""
                    } else if (!firstRes.succeeded) {
                        finalOutcome = secondRes.outcome
                        finalReason = "${firstRes.reason}; ${secondRes.reason}"
                    }
                }
            } else {
                primaryMethod = ScrollMethod.GESTURE_DRAG
                val onlyRes = runGestureAttempt()
                finalOutcome = onlyRes.outcome
                finalReason = onlyRes.reason
                if (onlyRes.succeeded) {
                    afterStops = waitForScrollToSettle(beforeStops)
                    changed = hasScrollChanged(
                        beforeStops, afterStops, beforeKeys, beforePositions, scrollBounds, forward, beforeScrollSeq
                    )
                }
            }
        }

        val diagnostic = ScrollExecutionDiagnostic(
            gestureName = gestureName,
            methodUsed = primaryMethod,
            fallbackMethodUsed = fallbackMethod,
            outcome = finalOutcome,
            reason = finalReason,
            screenChanged = changed,
            isDirectSwipe = false,
            directionLabel = dirWord
        )
        _lastScrollDiagnostic.value = diagnostic

        if (!changed) {
            app?.container?.earconSoundEngine?.play(EarconType.BOUNDARY)
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            val honestMsg = if (speakFullDiagnostic) {
                diagnostic.toDiagnosticSpeech()
            } else {
                ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(
                    diagnostic = diagnostic,
                    hadScrollableNode = targetNode != null
                )
            }
            app?.container?.ttsManager?.speak(honestMsg, flushQueue = true, delayMs = beforeSpeechDelayMs())
            return
        }

        val effectiveStops = if (filterMode != null && filterMode != NavigationMode.DEFAULT) {
            FocusNodeTree.filterByMode(afterStops, filterMode)
        } else {
            afterStops
        }

        val nextStop = findBestFocusAfterScroll(
            stops = effectiveStops,
            allStops = afterStops,
            beforeKeys = beforeKeys,
            beforePositions = beforePositions,
            scrollBounds = scrollBounds,
            forward = forward,
            preferLastNew = preferLastNew
        )

        if (speakFullDiagnostic) {
            app?.container?.earconSoundEngine?.play(if (forward) EarconType.FOCUS_NEXT else EarconType.FOCUS_PREV)
            val stopSuffix = nextStop?.let { " Stopped at ${it.label}." }.orEmpty()
            app?.container?.ttsManager?.speak(
                diagnostic.toDiagnosticSpeech() + stopSuffix,
                flushQueue = true,
                delayMs = beforeSpeechDelayMs()
            )
            return
        }

        if (nextStop == null) {
            app?.container?.earconSoundEngine?.play(if (forward) EarconType.FOCUS_NEXT else EarconType.FOCUS_PREV)
            val msg = if (isAutoScroll && filterMode != null && filterMode != NavigationMode.DEFAULT) {
                if (forward) "No more ${filterMode.pluralEmptyName}" else "No previous ${filterMode.pluralEmptyName}"
            } else {
                ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(diagnostic, hadScrollableNode = targetNode != null)
            }
            app?.container?.ttsManager?.speak(msg, flushQueue = true, delayMs = beforeSpeechDelayMs())
            return
        }

        focusedIndex = nextStop.index
        focusAndSpeakStop(
            stop = nextStop,
            boundary = false,
            directionEarcon = if (forward) EarconType.FOCUS_NEXT else EarconType.FOCUS_PREV,
            spokenPrefix = if (isAutoScroll) null else "Scrolled $dirWord. Stopped at"
        )
    }

    /**
     * Waits until scrolling/momentum settles so we speak the actual item where scrolling stopped.
     */
    private suspend fun waitForScrollToSettle(initialStops: List<FocusNodeTree.FocusStop>): List<FocusNodeTree.FocusStop> {
        var previousSignature = initialStops.take(12).joinToString("|") { "${stopIdentityKey(it)}@${it.bounds.top}" }
        var latest = initialStops
        var stablePolls = 0
        repeat(6) { attempt ->
            delay(if (attempt == 0) 200L else 150L)
            latest = rebuildStops()
            val sig = latest.take(12).joinToString("|") { "${stopIdentityKey(it)}@${it.bounds.top}" }
            if (sig == previousSignature && attempt >= 1) {
                stablePolls++
                if (stablePolls >= 1) return latest
            } else {
                stablePolls = 0
            }
            previousSignature = sig
        }
        return latest
    }

    private fun performNodeScrollAction(node: AccessibilityNodeInfo, forward: Boolean): Boolean {
        val primary = if (forward) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
        } else {
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        }
        val directional = if (forward) {
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
        } else {
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id
        }
        val primaryOk = runCatching { node.performAction(primary) }.getOrDefault(false)
        if (primaryOk) return true
        val supportsDirectional = node.actionList.any { it.id == directional }
        if (supportsDirectional) {
            return runCatching { node.performAction(directional) }.getOrDefault(false)
        }
        return false
    }

    private fun findBestScrollableNode(
        anchorNode: AccessibilityNodeInfo?,
        forward: Boolean
    ): AccessibilityNodeInfo? {
        // 1. Walk ancestors of the currently focused node (nearest scrollable ancestor first)
        var current = anchorNode
        var depth = 0
        var fallbackAncestor: AccessibilityNodeInfo? = null
        while (current != null && depth < 32) {
            runCatching { current.refresh() }
            val isVisible = runCatching { current.isVisibleToUser }.getOrDefault(false)
            if (isVisible) {
                val bounds = Rect().also { runCatching { current.getBoundsInScreen(it) } }
                val verticallySized = bounds.height() >= 140 && bounds.width() >= 100
                val supportsDir = supportsScrollInDirection(current, forward)
                val isScrollableContainer = current.isScrollable || supportsAnyScrollAction(current)
                if (supportsDir && verticallySized && isLikelyVerticalContainer(current, bounds)) {
                    return current
                }
                if (fallbackAncestor == null && isScrollableContainer && verticallySized) {
                    fallbackAncestor = current
                }
            }
            current = runCatching { current.parent }.getOrNull()
            depth++
        }
        if (fallbackAncestor != null) return fallbackAncestor

        // 2. Otherwise search rootInActiveWindow (and interactive windows if needed) for the largest scrollable area
        val roots = buildList {
            rootInActiveWindow?.let { add(it) }
            runCatching { windows }.getOrNull()?.forEach { win ->
                val winRoot = win.root
                if (winRoot != null && winRoot != rootInActiveWindow) {
                    add(winRoot)
                }
            }
        }

        val candidates = mutableListOf<Pair<AccessibilityNodeInfo, Rect>>()
        val supportsDirCandidates = mutableListOf<Pair<AccessibilityNodeInfo, Rect>>()
        for (root in roots) {
            collectScrollableCandidates(root, forward, 0, supportsDirCandidates, candidates)
            if (supportsDirCandidates.isNotEmpty()) break
        }
        val bestPool = if (supportsDirCandidates.isNotEmpty()) supportsDirCandidates else candidates
        return bestPool
            .sortedByDescending { (node, rect) ->
                val area = rect.width().toLong() * rect.height().toLong()
                val verticalBonus = if (isLikelyVerticalContainer(node, rect)) 1_000_000_000L else 0L
                verticalBonus + area
            }
            .firstOrNull()?.first
    }

    private fun collectScrollableCandidates(
        node: AccessibilityNodeInfo?,
        forward: Boolean,
        depth: Int,
        directionalOut: MutableList<Pair<AccessibilityNodeInfo, Rect>>,
        anyScrollOut: MutableList<Pair<AccessibilityNodeInfo, Rect>>
    ) {
        if (node == null || depth > 40) return
        val visible = runCatching { node.isVisibleToUser }.getOrDefault(false)
        if (!visible) return
        val bounds = Rect().also { runCatching { node.getBoundsInScreen(it) } }
        if (bounds.width() >= 100 && bounds.height() >= 120) {
            if (supportsScrollInDirection(node, forward)) {
                directionalOut.add(node to bounds)
            } else if (node.isScrollable || supportsAnyScrollAction(node)) {
                anyScrollOut.add(node to bounds)
            }
        }
        for (i in 0 until node.childCount) {
            collectScrollableCandidates(node.getChild(i), forward, depth + 1, directionalOut, anyScrollOut)
        }
    }

    private fun supportsScrollInDirection(node: AccessibilityNodeInfo, forward: Boolean): Boolean {
        val actions = runCatching { node.actionList }.getOrNull() ?: return false
        val primary = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val directional = if (forward) {
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
        } else {
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id
        }
        return actions.any { it.id == primary || it.id == directional }
    }

    private fun supportsAnyScrollAction(node: AccessibilityNodeInfo): Boolean {
        val actions = runCatching { node.actionList }.getOrNull() ?: return false
        val downId = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN.id
        val upId = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP.id
        return actions.any {
            it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD ||
                it.id == AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD ||
                it.id == downId ||
                it.id == upId
        }
    }

    private fun isLikelyVerticalContainer(node: AccessibilityNodeInfo, bounds: Rect): Boolean {
        val cls = node.className?.toString()?.lowercase().orEmpty()
        if (cls.contains("horizontalscrollview")) return false
        val collection = node.collectionInfo
        if (collection != null && collection.rowCount == 1 && collection.columnCount > 1) return false
        return bounds.height() >= (bounds.width() * 0.4f) ||
            cls.contains("recyclerview") ||
            cls.contains("listview") ||
            cls.contains("scrollview") ||
            cls.contains("webview")
    }

    private fun findBestHorizontalScrollableNode(
        anchorNode: AccessibilityNodeInfo?,
        forward: Boolean
    ): AccessibilityNodeInfo? {
        var current = anchorNode
        var depth = 0
        while (current != null && depth < 32) {
            runCatching { current.refresh() }
            if (runCatching { current.isVisibleToUser }.getOrDefault(false)) {
                val cls = current.className?.toString()?.lowercase().orEmpty()
                val looksHorizontal = cls.contains("viewpager") || cls.contains("horizontalscrollview") ||
                    cls.contains("carousel") || (current.collectionInfo?.let { it.rowCount == 1 && it.columnCount > 1 } == true)
                if ((looksHorizontal || current.isScrollable) && supportsHorizontalScrollInDirection(current, forward)) {
                    if (looksHorizontal) return current
                }
            }
            current = runCatching { current.parent }.getOrNull()
            depth++
        }
        val root = rootInActiveWindow ?: return null
        val found = mutableListOf<Pair<AccessibilityNodeInfo, Rect>>()
        collectHorizontalScrollableCandidates(root, forward, 0, found)
        return found.maxByOrNull { (_, r) -> r.width().toLong() * r.height().toLong() }?.first
    }

    private fun collectHorizontalScrollableCandidates(
        node: AccessibilityNodeInfo?,
        forward: Boolean,
        depth: Int,
        out: MutableList<Pair<AccessibilityNodeInfo, Rect>>
    ) {
        if (node == null || depth > 40) return
        if (!runCatching { node.isVisibleToUser }.getOrDefault(false)) return
        val bounds = Rect().also { runCatching { node.getBoundsInScreen(it) } }
        val cls = node.className?.toString()?.lowercase().orEmpty()
        val looksHorizontal = cls.contains("viewpager") || cls.contains("horizontalscrollview") ||
            (node.collectionInfo?.let { it.rowCount == 1 && it.columnCount > 1 } == true)
        if (looksHorizontal && bounds.width() >= 140 && bounds.height() >= 80 &&
            (node.isScrollable || supportsHorizontalScrollInDirection(node, forward))
        ) {
            out.add(node to bounds)
        }
        for (i in 0 until node.childCount) {
            collectHorizontalScrollableCandidates(node.getChild(i), forward, depth + 1, out)
        }
    }

    private fun supportsHorizontalScrollInDirection(node: AccessibilityNodeInfo, forward: Boolean): Boolean {
        val actions = runCatching { node.actionList }.getOrNull() ?: return false
        val primary = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val dir = if (forward) {
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id
        } else {
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id
        }
        return actions.any { it.id == primary || it.id == dir }
    }

    private fun performHorizontalNodeScrollAction(node: AccessibilityNodeInfo, forward: Boolean): Boolean {
        val dir = if (forward) {
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_RIGHT.id
        } else {
            AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_LEFT.id
        }
        val primary = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        if (node.actionList.any { it.id == dir } && runCatching { node.performAction(dir) }.getOrDefault(false)) {
            return true
        }
        return runCatching { node.performAction(primary) }.getOrDefault(false)
    }

    private suspend fun dispatchProportionalScrollSwipeWithResult(
        containerBounds: Rect,
        forward: Boolean,
        motion: ScrollMotionSample?
    ): DispatchResult {
        val metrics = resources.displayMetrics
        val screenW = metrics.widthPixels.toFloat().coerceAtLeast(320f)
        val screenH = metrics.heightPixels.toFloat().coerceAtLeast(480f)

        val left = containerBounds.left.toFloat().coerceIn(0f, screenW)
        val right = containerBounds.right.toFloat().coerceIn(0f, screenW)
        val top = containerBounds.top.toFloat().coerceIn(0f, screenH)
        val bottom = containerBounds.bottom.toFloat().coerceAtLeast(top + 160f).coerceIn(0f, screenH)

        val width = (right - left).coerceAtLeast(100f)
        val height = (bottom - top).coerceAtLeast(160f)

        val x = (left + width * 0.5f).coerceIn(screenW * 0.15f, screenW * 0.85f)
        val inset = maxOf(height * 0.12f, 32f)
        var startSafeTop = (top + inset).coerceIn(screenH * 0.10f, screenH * 0.84f)
        var startSafeBottom = (bottom - inset).coerceIn(screenH * 0.16f, screenH * 0.88f)
        if (startSafeBottom - startSafeTop < 120f) {
            startSafeTop = screenH * 0.22f
            startSafeBottom = screenH * 0.80f
        }

        val plan = ProportionalScrollCalculator.planStroke(
            safeTop = startSafeTop,
            safeBottom = startSafeBottom,
            forward = forward,
            motion = motion
        )

        val path = Path().apply {
            moveTo(x, plan.startY)
            lineTo(x, plan.endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, plan.durationMs)
        directTouchOverlayManager?.temporarilySetPassThrough(true, safetyRestoreMs = plan.durationMs + 900L)
        directGestureDispatchInProgress = true
        val steppedAside = setTouchInterceptionBypassed(true)
        return try {
            if (steppedAside) delay(45L)
            dispatchStrokeWithResult(stroke, timeoutMs = plan.durationMs + 1400L)
        } finally {
            directGestureDispatchInProgress = false
            if (!_directModeEnabled.value && !practiceBypassActive) {
                setTouchInterceptionBypassed(false)
            }
            directTouchOverlayManager?.temporarilySetPassThrough(false)
        }
    }

    private fun stopIdentityKey(stop: FocusNodeTree.FocusStop): String {
        return "${stop.label}|${stop.roleName}"
    }

    private fun hasAnyScreenChange(
        beforeStops: List<FocusNodeTree.FocusStop>,
        afterStops: List<FocusNodeTree.FocusStop>,
        beforeKeys: Set<String>,
        beforePositionsY: Map<String, Int>,
        beforePositionsX: Map<String, Int>,
        beforeTitle: String,
        beforeScrollSeq: Long,
        scrollBounds: Rect,
        direction: DirectSwipeDirection
    ): Boolean {
        if (lastScrollEventSeq != beforeScrollSeq) return true
        if (_lastWindowTitle.value != beforeTitle && _lastWindowTitle.value.isNotBlank()) return true
        if (direction == DirectSwipeDirection.LEFT || direction == DirectSwipeDirection.RIGHT) {
            if (afterStops.isEmpty() && beforeStops.isEmpty()) return false
            if (afterStops.any { stopIdentityKey(it) !in beforeKeys }) return true
            val hShifts = afterStops.mapNotNull { stop ->
                val oldLeft = beforePositionsX[stopIdentityKey(stop)] ?: return@mapNotNull null
                stop.bounds.left - oldLeft
            }
            val meaningfulH = if (direction == DirectSwipeDirection.LEFT) {
                hShifts.any { it <= -24 }
            } else {
                hShifts.any { it >= 24 }
            }
            if (meaningfulH) return true
            return afterStops.size == beforeStops.size &&
                afterStops.zip(beforeStops).any { (a, b) -> abs(a.bounds.left - b.bounds.left) >= 24 }
        }
        return hasScrollChanged(
            beforeStops = beforeStops,
            afterStops = afterStops,
            beforeKeys = beforeKeys,
            beforePositions = beforePositionsY,
            scrollBounds = scrollBounds,
            forward = direction == DirectSwipeDirection.UP,
            beforeScrollSeq = beforeScrollSeq
        )
    }

    private fun hasScrollChanged(
        beforeStops: List<FocusNodeTree.FocusStop>,
        afterStops: List<FocusNodeTree.FocusStop>,
        beforeKeys: Set<String>,
        beforePositions: Map<String, Int>,
        scrollBounds: Rect,
        forward: Boolean,
        beforeScrollSeq: Long = lastScrollEventSeq
    ): Boolean {
        if (lastScrollEventSeq != beforeScrollSeq) return true
        if (afterStops.isEmpty() && beforeStops.isEmpty()) return false
        val afterInArea = filterStopsInArea(afterStops, scrollBounds)
        val beforeInArea = filterStopsInArea(beforeStops, scrollBounds)

        // Check for any newly appeared item inside the scrollable area (or whole screen if empty)
        val pool = afterInArea.ifEmpty { afterStops }
        if (pool.any { stopIdentityKey(it) !in beforeKeys }) {
            return true
        }
        // Check if visible item count changed in the scrollable area
        if (afterInArea.size != beforeInArea.size && afterInArea.isNotEmpty() && beforeInArea.isNotEmpty()) {
            return true
        }
        // Check vertical position shift of shared items (handles identical/long WebView blocks)
        val shifts = pool.mapNotNull { stop ->
            val oldTop = beforePositions[stopIdentityKey(stop)] ?: return@mapNotNull null
            stop.bounds.top - oldTop
        }
        val meaningfulShift = if (forward) {
            shifts.any { it <= -20 }
        } else {
            shifts.any { it >= 20 }
        }
        if (meaningfulShift) return true
        // Last fallback: any stop's bounds shifted significantly in either direction
        return pool.size == beforeInArea.size &&
            pool.zip(beforeInArea).any { (a, b) -> abs(a.bounds.top - b.bounds.top) >= 24 }
    }

    private fun findBestFocusAfterScroll(
        stops: List<FocusNodeTree.FocusStop>,
        allStops: List<FocusNodeTree.FocusStop>,
        beforeKeys: Set<String>,
        beforePositions: Map<String, Int>,
        scrollBounds: Rect,
        forward: Boolean,
        preferLastNew: Boolean
    ): FocusNodeTree.FocusStop? {
        if (stops.isEmpty()) return null
        val inArea = filterStopsInArea(stops, scrollBounds).ifEmpty { stops }
        val newItems = inArea.filter { stopIdentityKey(it) !in beforeKeys }
        if (newItems.isNotEmpty()) {
            return if (preferLastNew) newItems.last() else newItems.first()
        }
        // No strictly new label appeared (e.g. shifted viewport or repeating items):
        val shifted = inArea.filter { stop ->
            val oldTop = beforePositions[stopIdentityKey(stop)]
            oldTop == null || (if (forward) stop.bounds.top < oldTop - 24 else stop.bounds.top > oldTop + 24)
        }
        if (shifted.isNotEmpty()) {
            return if (preferLastNew) shifted.last() else shifted.first()
        }
        // If we scrolled in a filtered mode and nothing new matched that filter, return null
        if (stops.size != allStops.size) return null
        return if (forward) inArea.firstOrNull() else inArea.firstOrNull()
    }

    private fun filterStopsInArea(
        stops: List<FocusNodeTree.FocusStop>,
        area: Rect
    ): List<FocusNodeTree.FocusStop> {
        if (area.isEmpty) return stops
        val pad = 40
        val padded = Rect(area.left - pad, area.top - pad, area.right + pad, area.bottom + pad)
        return stops.filter { stop ->
            padded.contains(stop.bounds.centerX(), stop.bounds.centerY()) || Rect.intersects(padded, stop.bounds)
        }
    }

    fun readFromTop() {
        val stops = rebuildStops()
        if (stops.isEmpty()) {
            app?.container?.ttsManager?.speak("This screen has no readable text.")
            return
        }
        app?.container?.ttsManager?.speakSequence(stops.map { it.spokenText }.take(40))
    }

    fun readFromHere() {
        val stops = rebuildStops()
        if (stops.isEmpty()) return
        val startIdx = focusedIndex.coerceIn(0, stops.lastIndex)
        app?.container?.ttsManager?.speakSequence(stops.drop(startIdx).map { it.spokenText }.take(40))
    }

    fun findAndClickByText(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = query.trim().lowercase()
        if (target.isEmpty()) return false
        val matches = root.findAccessibilityNodeInfosByText(query)
        val chosen = matches.firstOrNull { it.isVisibleToUser }
            ?: rebuildStops().firstOrNull { it.label.lowercase().contains(target) }?.node
            ?: return false
        return if (chosen.isClickable) {
            chosen.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } else {
            chosen.parent?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
        }
    }

    // ---- Text Editing (Copy & Append Copy) ----
    private fun readClipboardText(): String {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return ""
        return if (clip.itemCount > 0) clip.getItemAt(0).coerceToText(this)?.toString().orEmpty() else ""
    }

    private fun writeClipboardText(text: String, append: Boolean) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val finalValue = if (append) {
            ClipboardTextHelper.mergeForAppend(readClipboardText(), text)
        } else {
            text
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("MyScreenReader", finalValue))
        app?.container?.earconSoundEngine?.play(EarconType.ACTIVATE)
        app?.container?.ttsManager?.speak(if (append) "Appended" else "Copied", flushQueue = true)
    }

    private fun resolveActiveReadingUnitRaw(): String? {
        val lastRaw = readingPositionTracker.lastSpokenUnitRaw
        val sourceText = currentReadingSourceText()
        val itemKey = currentReadingItemKey(sourceText)
        val preferA = lastActiveTextControlIsA ?: true
        val state = _dualControlState.value
        val unitFromActive = if (preferA && state.controlA.isTextGranularity) {
            readingPositionTracker.getCurrentUnit(true, itemKey, sourceText, state.controlA)?.raw
        } else if (!preferA && state.controlB.isTextGranularity) {
            readingPositionTracker.getCurrentUnit(false, itemKey, sourceText, state.controlB)?.raw
        } else null
        return unitFromActive ?: lastRaw?.takeIf { it.isNotEmpty() }
    }

    fun copyFocusedText() {
        val node = findCurrentNode()
        val text = lastFocusedText.ifBlank { node?.text?.toString().orEmpty() }
        if (text.isNotEmpty()) {
            writeClipboardText(text, append = false)
        } else {
            node?.performAction(AccessibilityNodeInfo.ACTION_COPY)
            app?.container?.ttsManager?.speak("Nothing to copy.")
        }
    }

    fun appendCopyFocusedText() {
        val node = findCurrentNode()
        val text = lastFocusedText.ifBlank { node?.text?.toString().orEmpty() }
        if (text.isNotEmpty()) {
            writeClipboardText(text, append = true)
        } else {
            app?.container?.ttsManager?.speak("Nothing to append.")
        }
    }

    fun copyCurrentReadingUnit() {
        val unitRaw = resolveActiveReadingUnitRaw()
        val text = if (!unitRaw.isNullOrEmpty()) unitRaw else currentReadingSourceText()
        if (text.isNotEmpty()) {
            writeClipboardText(text, append = false)
        } else {
            app?.container?.ttsManager?.speak("Nothing to copy.")
        }
    }

    fun appendCopyCurrentReadingUnit() {
        val unitRaw = resolveActiveReadingUnitRaw()
        val text = if (!unitRaw.isNullOrEmpty()) unitRaw else currentReadingSourceText()
        if (text.isNotEmpty()) {
            writeClipboardText(text, append = true)
        } else {
            app?.container?.ttsManager?.speak("Nothing to append.")
        }
    }

    fun pasteText(): Boolean {
        val node = findActiveEditableNode() ?: return false
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        app?.container?.ttsManager?.speak(if (ok) "Pasted text" else "Could not paste here")
        return ok
    }

    fun selectAllText(): Boolean {
        val node = findActiveEditableNode() ?: return false
        val textLen = node.text?.length ?: 0
        val args = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, textLen)
        }
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, args)
        app?.container?.ttsManager?.speak(if (ok) "Selected all text" else "No text box selected")
        return ok
    }

    fun cutText(): Boolean {
        val node = findActiveEditableNode() ?: return false
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_CUT)
        app?.container?.ttsManager?.speak(if (ok) "Cut selected text" else "Could not cut text")
        return ok
    }

    fun insertText(text: String): Boolean {
        val node = findActiveEditableNode() ?: return false
        val current = node.text?.toString().orEmpty()
        val updated = if (current.isEmpty()) text else "$current $text"
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun moveCursor(delta: Int): Boolean {
        val node = findActiveEditableNode() ?: return false
        val args = Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_MOVEMENT_GRANULARITY_INT, AccessibilityNodeInfo.MOVEMENT_GRANULARITY_CHARACTER)
            putBoolean(AccessibilityNodeInfo.ACTION_ARGUMENT_EXTEND_SELECTION_BOOLEAN, false)
        }
        val action = if (delta >= 0) AccessibilityNodeInfo.ACTION_NEXT_AT_MOVEMENT_GRANULARITY
        else AccessibilityNodeInfo.ACTION_PREVIOUS_AT_MOVEMENT_GRANULARITY
        return node.performAction(action, args)
    }

    fun deleteCharacter(): Boolean {
        val node = findActiveEditableNode() ?: return false
        val current = node.text?.toString().orEmpty()
        if (current.isEmpty()) return false
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, current.dropLast(1))
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun deleteWord(): Boolean {
        val node = findActiveEditableNode() ?: return false
        val current = node.text?.toString()?.trimEnd().orEmpty()
        if (current.isEmpty()) return false
        val updated = current.substringBeforeLast(' ', "")
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    // ---- Gesture Replay for Automation ----
    suspend fun dispatchTapPercent(xPct: Float, yPct: Float, durationMs: Long = 80L): Boolean {
        val metrics = resources.displayMetrics
        val x = (xPct / 100f).coerceIn(0.01f, 0.99f) * metrics.widthPixels
        val y = (yPct / 100f).coerceIn(0.01f, 0.99f) * metrics.heightPixels
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchStroke(stroke)
    }

    suspend fun dispatchSwipePercent(
        startXPct: Float,
        startYPct: Float,
        endXPct: Float,
        endYPct: Float,
        durationMs: Long = 320L
    ): Boolean {
        val metrics = resources.displayMetrics
        val path = Path().apply {
            moveTo(
                (startXPct / 100f).coerceIn(0.02f, 0.98f) * metrics.widthPixels,
                (startYPct / 100f).coerceIn(0.02f, 0.98f) * metrics.heightPixels
            )
            lineTo(
                (endXPct / 100f).coerceIn(0.02f, 0.98f) * metrics.widthPixels,
                (endYPct / 100f).coerceIn(0.02f, 0.98f) * metrics.heightPixels
            )
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        return dispatchStroke(stroke)
    }

    private suspend fun dispatchStroke(stroke: GestureDescription.StrokeDescription): Boolean =
        dispatchStrokeWithResult(stroke, timeoutMs = 2000L).succeeded

    private suspend fun dispatchStrokeWithResult(
        stroke: GestureDescription.StrokeDescription,
        timeoutMs: Long = 2000L
    ): DispatchResult = suspendCancellableCoroutine { cont ->
        val resumed = AtomicBoolean(false)
        val timeoutJob = serviceScope.launch {
            delay(timeoutMs.coerceIn(1000L, 6500L))
            if (resumed.compareAndSet(false, true) && cont.isActive) {
                cont.resume(DispatchResult(DispatchOutcome.TIMEOUT, "system did not confirm gesture completion"))
            }
        }
        val desc = GestureDescription.Builder().addStroke(stroke).build()
        val dispatched = try {
            dispatchGesture(desc, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    timeoutJob.cancel()
                    if (resumed.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(DispatchResult(DispatchOutcome.COMPLETED))
                    }
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    timeoutJob.cancel()
                    if (resumed.compareAndSet(false, true) && cont.isActive) {
                        cont.resume(DispatchResult(DispatchOutcome.CANCELLED, "interrupted by touch or system"))
                    }
                }
            }, mainHandler)
        } catch (t: Throwable) {
            timeoutJob.cancel()
            if (resumed.compareAndSet(false, true) && cont.isActive) {
                cont.resume(
                    DispatchResult(
                        DispatchOutcome.CANCELLED,
                        t.message?.take(60).orEmpty().ifBlank { "gesture dispatch error" }
                    )
                )
            }
            return@suspendCancellableCoroutine
        }
        if (!dispatched) {
            timeoutJob.cancel()
            if (resumed.compareAndSet(false, true) && cont.isActive) {
                cont.resume(DispatchResult(DispatchOutcome.REJECTED, "system rejected gesture dispatch"))
            }
        }
        cont.invokeOnCancellation {
            timeoutJob.cancel()
        }
    }

    private fun findCurrentNode(): AccessibilityNodeInfo? {
        val cached = lastFocusedNode
        if (cached != null) {
            val refreshed = runCatching { cached.refresh() }.getOrDefault(false)
            if (refreshed) return cached
        }
        val sysFocused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        if (sysFocused != null) {
            lastFocusedNode = sysFocused
            return sysFocused
        }
        if (!lastFocusedBounds.isEmpty) {
            val match = rebuildStops().firstOrNull { it.bounds == lastFocusedBounds }?.node
            if (match != null) {
                lastFocusedNode = match
                return match
            }
        }
        return null
    }

    private fun resolveFocusableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        node ?: return null
        if (node.isClickable || node.isLongClickable || node.isCheckable || node.isEditable) return node
        val direct = describeNodeFallback(node, "")
        if (direct.isNotBlank()) return node
        var current = node.parent
        var depth = 0
        while (current != null && depth < 3) {
            if (current.isClickable || current.isLongClickable || current.isCheckable || current.isEditable) {
                return current
            }
            current = current.parent
            depth++
        }
        return node
    }

    private fun describeNodeFallback(node: AccessibilityNodeInfo?, eventText: String): String {
        val parts = mutableListOf<String>()
        node?.contentDescription?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(parts::add)
        node?.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let(parts::add)
        if (node != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { node.stateDescription?.toString()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let(parts::add)
        }
        if (node != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { node.hintText?.toString()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let(parts::add)
        }
        if (node != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { node.tooltipText?.toString()?.trim() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let(parts::add)
        }
        if (parts.isEmpty() && eventText.isNotBlank()) {
            parts.add(eventText.trim())
        }
        val base = LabelTransformer.joinUniqueLabelParts(parts)
        val isInteractive = node != null && (node.isClickable || node.isLongClickable || node.isCheckable || node.isEditable)
        val className = node?.className?.toString().orEmpty()
        val isImage = className.lowercase().let { it.contains("imageview") || it.contains("imagebutton") }
        val viewId = runCatching { node?.viewIdResourceName.orEmpty() }.getOrDefault("")
        val nodeRect = Rect().also { r -> runCatching { node?.getBoundsInScreen(r) } }
        val screenRect = Rect().also { r -> runCatching { rootInActiveWindow?.getBoundsInScreen(r) } }
        val resolved = LabelTransformer.resolveLabel(
            LabelTransformer.ContextHint(
                rawLabel = base,
                viewIdResourceName = viewId,
                className = className,
                bounds = if (!nodeRect.isEmpty) LabelTransformer.BoundsBox(nodeRect.left, nodeRect.top, nodeRect.right, nodeRect.bottom) else null,
                screenBounds = if (!screenRect.isEmpty) LabelTransformer.BoundsBox(screenRect.left, screenRect.top, screenRect.right, screenRect.bottom) else null,
                isInteractive = isInteractive,
                isEditable = node?.isEditable == true,
                isImage = isImage,
                includeCornerPosition = currentVerbositySettings.speakScreenCornerPosition
            )
        )
        return if (isInteractive && resolved.isBlank()) "Unlabeled button" else resolved
    }

    private fun findActiveEditableNode(): AccessibilityNodeInfo? {
        val inputFocused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (inputFocused?.isEditable == true) return inputFocused
        return rebuildStops().firstOrNull { it.isEditable }?.node
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(pkg)
    }
}
