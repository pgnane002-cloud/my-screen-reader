package com.example.service

import android.accessibilityservice.AccessibilityGestureEvent
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.MyScreenReaderApp
import com.example.data.model.EarconType
import com.example.data.model.FocusSettings
import com.example.data.model.GestureType
import com.example.data.model.NavigationMode
import com.example.data.model.ReadingGranularity
import com.example.data.model.ScreenStopSummary
import com.example.data.model.SoundTimingMode
import com.example.data.model.TouchRecordAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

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
    private var cachedStops: List<FocusNodeTree.FocusStop> = emptyList()

    @Volatile
    private var currentFocusSettings: FocusSettings = FocusSettings()

    private val app: MyScreenReaderApp?
        get() = application as? MyScreenReaderApp

    override fun onServiceConnected() {
        super.onServiceConnected()
        _activeService.value = this
        _isRunning.value = true
        app?.container?.let { container ->
            currentFocusSettings = container.currentFocusSettings.value
            applyExploreByTouchFlag(container.currentSpeechSettings.value.exploreByTouchEnabled)
            container.sensorGestureDetector.start()
            container.earconSoundEngine.play(EarconType.WINDOW_OPENED)
            container.ttsManager.speak(
                "MyScreenReader is now active and ready to read your screen.",
                delayMs = beforeSpeechDelayMs()
            )
        }
    }

    fun applyExploreByTouchFlag(enabled: Boolean) {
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
    }

    fun applyFocusSettings(settings: FocusSettings) {
        currentFocusSettings = settings
        refreshScreenOverviewStops()
    }

    override fun onDestroy() {
        super.onDestroy()
        _activeService.value = null
        _isRunning.value = false
        app?.container?.sensorGestureDetector?.stop()
        lastFocusedNode = null
        lastFocusedStop = null
        lastFocusedBounds.setEmpty()
    }

    override fun onInterrupt() {
        app?.container?.ttsManager?.stop()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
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
                val spokenText = matchedStop?.spokenText ?: describeNodeFallback(targetNode, fallbackText)
                val labelText = matchedStop?.label ?: fallbackText.ifBlank { spokenText }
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
            else -> Unit
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onGesture(gestureId: Int): Boolean {
        return handleSystemGesture(gestureId)
    }

    override fun onGesture(gestureEvent: AccessibilityGestureEvent): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (handleSystemGesture(gestureEvent.gestureId)) {
                return true
            }
        }
        return super.onGesture(gestureEvent)
    }

    private fun handleSystemGesture(gestureId: Int): Boolean {
        val now = System.currentTimeMillis()
        // Prevent double-triggering if both onGesture overloads fire for the same gesture
        if (gestureId == lastHandledGestureId && (now - lastHandledGestureAtMs) < 260L) {
            return true
        }
        lastHandledGestureId = gestureId
        lastHandledGestureAtMs = now

        val gestureType = mapSystemGestureId(gestureId)
        val container = app?.container ?: return false
        if (gestureType == null) {
            if (container.isGestureTestMode.value) {
                container.reportUnrecognizedTestGesture(
                    fingerCount = 0,
                    directionLabel = "unknown system gesture ($gestureId)",
                    distancePx = 0f
                )
            }
            return false
        }
        container.handleGesture(gestureType)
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

    // ---- Navigation Modes ----
    fun setNavigationMode(mode: NavigationMode) {
        _currentNavMode.value = mode
        textUnitIndex = -1
        app?.container?.earconSoundEngine?.play(EarconType.FOCUS_NEXT)
        app?.container?.ttsManager?.speak(mode.displayName, flushQueue = true, delayMs = beforeSpeechDelayMs())
    }

    fun cycleNavigationMode(forward: Boolean) {
        val modes = NavigationMode.entries
        val currentIdx = modes.indexOf(_currentNavMode.value).coerceAtLeast(0)
        val nextIdx = if (forward) {
            (currentIdx + 1) % modes.size
        } else {
            if (currentIdx == 0) modes.lastIndex else currentIdx - 1
        }
        setNavigationMode(modes[nextIdx])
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
        val root = rootInActiveWindow ?: return emptyList()
        val stops = FocusNodeTree.buildStops(root, currentFocusSettings)
        cachedStops = stops
        _screenOverviewStops.value = stops.map { it.toSummary() }
        return stops
    }

    fun moveFocusNext() {
        val mode = _currentNavMode.value
        if (isTextGranularityMode(mode)) {
            moveTextUnit(forward = true, mode = mode)
            return
        }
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
            // Already at last matching stop
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            if (mode != NavigationMode.DEFAULT) {
                app?.container?.ttsManager?.speak("No more ${mode.pluralEmptyName}", delayMs = beforeSpeechDelayMs())
            } else {
                app?.container?.earconSoundEngine?.play(EarconType.BOUNDARY)
                app?.container?.ttsManager?.speak("Last item", delayMs = beforeSpeechDelayMs())
            }
            return
        }
        val target = filtered[targetPos]
        focusedIndex = target.index
        focusAndSpeakStop(
            stop = target,
            boundary = (targetPos == filtered.lastIndex),
            directionEarcon = EarconType.FOCUS_NEXT
        )
    }

    fun moveFocusPrevious() {
        val mode = _currentNavMode.value
        if (isTextGranularityMode(mode)) {
            moveTextUnit(forward = false, mode = mode)
            return
        }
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
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            if (mode != NavigationMode.DEFAULT) {
                app?.container?.ttsManager?.speak("No previous ${mode.pluralEmptyName}", delayMs = beforeSpeechDelayMs())
            } else {
                app?.container?.earconSoundEngine?.play(EarconType.BOUNDARY)
                app?.container?.ttsManager?.speak("First item", delayMs = beforeSpeechDelayMs())
            }
            return
        }
        val target = filtered[targetPos]
        focusedIndex = target.index
        focusAndSpeakStop(
            stop = target,
            boundary = (targetPos == 0),
            directionEarcon = EarconType.FOCUS_PREV
        )
    }

    fun moveFocusFirst() {
        val stops = rebuildStops()
        if (stops.isEmpty()) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            return
        }
        focusedIndex = stops.first().index
        focusAndSpeakStop(stops.first(), boundary = true, directionEarcon = EarconType.FOCUS_PREV)
    }

    fun moveFocusLast() {
        val stops = rebuildStops()
        if (stops.isEmpty()) {
            app?.container?.earconSoundEngine?.play(EarconType.CANNOT_MOVE)
            return
        }
        focusedIndex = stops.last().index
        focusAndSpeakStop(stops.last(), boundary = true, directionEarcon = EarconType.FOCUS_NEXT)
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
            NavigationMode.CHARACTERS -> sourceText.toCharArray().map { if (it == ' ') "space" else it.toString() }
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
        directionEarcon: EarconType?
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
        announceStop(
            spokenText = stop.spokenText,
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
        val node = findCurrentNode() ?: return false
        app?.container?.earconSoundEngine?.play(EarconType.ACTIVATE)
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun longPressFocused(): Boolean {
        val node = findCurrentNode() ?: return false
        app?.container?.earconSoundEngine?.play(EarconType.ACTIVATE)
        return node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
    }

    fun scrollScreen(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        val ok = findScrollableNode(root)?.performAction(action) ?: false
        app?.container?.earconSoundEngine?.play(if (ok) EarconType.FOCUS_NEXT else EarconType.CANNOT_MOVE)
        return ok
    }

    private fun findScrollableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) {
            findScrollableNode(node.getChild(i))?.let { return it }
        }
        return null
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

    // ---- Text Editing ----
    fun copyFocusedText() {
        val node = findCurrentNode()
        val text = lastFocusedText.ifBlank { node?.text?.toString().orEmpty() }
        if (text.isNotBlank()) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("MyScreenReader", text))
            app?.container?.earconSoundEngine?.play(EarconType.ACTIVATE)
            app?.container?.ttsManager?.speak("Copied: $text")
        } else {
            node?.performAction(AccessibilityNodeInfo.ACTION_COPY)
            app?.container?.ttsManager?.speak("Nothing to copy.")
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
        suspendCancellableCoroutine { cont ->
            val desc = GestureDescription.Builder().addStroke(stroke).build()
            val dispatched = dispatchGesture(desc, object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    cont.resume(true)
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    cont.resume(false)
                }
            }, null)
            if (!dispatched) cont.resume(false)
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
        val desc = node?.contentDescription?.toString()?.trim().orEmpty()
        val text = node?.text?.toString()?.trim().orEmpty()
        val hint = if (node != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString()?.trim().orEmpty()
        } else ""
        val base = desc.ifBlank { text }.ifBlank { hint }.ifBlank { eventText }
        if (base.isNotBlank()) return base
        return if (node != null && (node.isClickable || node.isLongClickable) && currentFocusSettings.readUnlabelledButtons) {
            "Unlabelled button"
        } else {
            ""
        }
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
