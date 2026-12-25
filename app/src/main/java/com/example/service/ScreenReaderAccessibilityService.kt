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
import com.example.data.model.GestureType
import com.example.data.model.ReadingGranularity
import com.example.data.model.TouchRecordAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

class ScreenReaderAccessibilityService : AccessibilityService() {

    companion object {
        private val _activeService = MutableStateFlow<ScreenReaderAccessibilityService?>(null)
        val activeService: StateFlow<ScreenReaderAccessibilityService?> = _activeService.asStateFlow()

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _currentAppPackage = MutableStateFlow("")
        val currentAppPackage: StateFlow<String> = _currentAppPackage.asStateFlow()
    }

    private var focusedIndex: Int = -1
    private var lastFocusedText: String = ""
    private var lastFocusedBounds: Rect = Rect()
    private var lastFocusedNode: AccessibilityNodeInfo? = null
    private var lastSpokenKey: String = ""
    private var lastSpokenAtMs: Long = 0L
    private var suppressNextFocusEventAtMs: Long = 0L
    private var granularity: ReadingGranularity = ReadingGranularity.DEFAULT

    private val app: MyScreenReaderApp?
        get() = application as? MyScreenReaderApp

    override fun onServiceConnected() {
        super.onServiceConnected()
        _activeService.value = this
        _isRunning.value = true
        app?.container?.let { container ->
            applyExploreByTouchFlag(container.currentSpeechSettings.value.exploreByTouchEnabled)
            container.sensorGestureDetector.start()
            container.ttsManager.speak("MyScreenReader is now active and ready to read your screen.")
        }
    }

    fun applyExploreByTouchFlag(enabled: Boolean) {
        val info = serviceInfo ?: return
        val newFlags = if (enabled) {
            info.flags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
        } else {
            info.flags and AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE.inv()
        }
        if (newFlags != info.flags) {
            info.flags = newFlags
            serviceInfo = info
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        _activeService.value = null
        _isRunning.value = false
        app?.container?.sensorGestureDetector?.stop()
        lastFocusedNode = null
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
                val targetNode = resolveFocusableNode(rawNode)
                val text = describeNodeWithFallback(targetNode).ifBlank {
                    event.contentDescription?.toString()?.trim().orEmpty()
                }.ifBlank {
                    event.text.joinToString(" ").trim()
                }
                if (text.isNotBlank()) {
                    val now = System.currentTimeMillis()
                    val bounds = Rect()
                    targetNode?.getBoundsInScreen(bounds)
                    val eventKey = "${bounds.toShortString()}|$text"

                    // Move accessibility focus indicator to follow finger on hover
                    if (event.eventType == AccessibilityEvent.TYPE_VIEW_HOVER_ENTER &&
                        targetNode != null &&
                        !targetNode.isAccessibilityFocused
                    ) {
                        targetNode.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
                    }

                    // Keep swipe index synced with where the user touched
                    lastFocusedNode = targetNode
                    lastFocusedText = text
                    lastFocusedBounds = Rect(bounds)
                    syncFocusedIndex(bounds, text)

                    // Avoid double-speaking when both hover + focus or programmatic focus fire together
                    val suppressedBySwipe = event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED &&
                        (now - suppressNextFocusEventAtMs) < 350L
                    val isDuplicate = eventKey == lastSpokenKey && (now - lastSpokenAtMs) < 550L
                    if (!suppressedBySwipe && !isDuplicate) {
                        lastSpokenKey = eventKey
                        lastSpokenAtMs = now
                        container.hapticAudioEngine.vibrateTick()
                        speakByGranularity(text)
                    }
                }
            }
            AccessibilityEvent.TYPE_VIEW_CLICKED -> {
                val label = event.contentDescription?.toString()
                    ?: event.text.joinToString(" ").trim()
                if (label.isNotBlank()) {
                    container.hapticAudioEngine.vibrateGestureConfirmed()
                    container.ttsManager.speak("Opened $label", flushQueue = true, recordAsLast = true)
                }
            }
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                focusedIndex = -1
                lastFocusedNode = null
                lastFocusedBounds.setEmpty()
                lastSpokenKey = ""
                val title = event.text.joinToString(" ").trim()
                if (title.isNotBlank() && pkg != packageName) {
                    container.ttsManager.speak(title, flushQueue = true)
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
        val gestureType = mapSystemGestureId(gestureId) ?: return false
        app?.container?.handleGesture(gestureType)
        return true
    }

    override fun onGesture(gestureEvent: AccessibilityGestureEvent): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val gestureType = mapSystemGestureId(gestureEvent.gestureId)
            if (gestureType != null) {
                app?.container?.handleGesture(gestureType)
                return true
            }
        }
        return super.onGesture(gestureEvent)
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
                        GESTURE_2_FINGER_DOUBLE_TAP -> GestureType.TWO_FINGER_DOUBLE_TAP
                        GESTURE_2_FINGER_TRIPLE_TAP -> GestureType.TWO_FINGER_TRIPLE_TAP
                        GESTURE_2_FINGER_SWIPE_UP -> GestureType.TWO_FINGER_SWIPE_UP
                        GESTURE_2_FINGER_SWIPE_DOWN -> GestureType.TWO_FINGER_SWIPE_DOWN
                        GESTURE_2_FINGER_SWIPE_LEFT -> GestureType.TWO_FINGER_SWIPE_LEFT
                        GESTURE_2_FINGER_SWIPE_RIGHT -> GestureType.TWO_FINGER_SWIPE_RIGHT
                        GESTURE_3_FINGER_DOUBLE_TAP -> GestureType.THREE_FINGER_DOUBLE_TAP
                        GESTURE_3_FINGER_SWIPE_UP -> GestureType.THREE_FINGER_SWIPE_UP
                        GESTURE_3_FINGER_SWIPE_DOWN -> GestureType.THREE_FINGER_SWIPE_DOWN
                        GESTURE_3_FINGER_SWIPE_LEFT -> GestureType.THREE_FINGER_SWIPE_LEFT
                        GESTURE_3_FINGER_SWIPE_RIGHT -> GestureType.THREE_FINGER_SWIPE_RIGHT
                        GESTURE_4_FINGER_SINGLE_TAP -> GestureType.FOUR_FINGER_TAP
                        GESTURE_4_FINGER_SWIPE_UP,
                        GESTURE_4_FINGER_SWIPE_DOWN,
                        GESTURE_4_FINGER_SWIPE_LEFT,
                        GESTURE_4_FINGER_SWIPE_RIGHT -> GestureType.FOUR_FINGER_SWIPE
                        else -> null
                    }
                } else null
            }
        }
    }

    fun setGranularity(newGranularity: ReadingGranularity) {
        granularity = newGranularity
        app?.container?.ttsManager?.speak("Reading by ${newGranularity.displayName}")
    }

    private fun speakByGranularity(text: String) {
        val tts = app?.container?.ttsManager ?: return
        when (granularity) {
            ReadingGranularity.CHARACTER -> {
                val spelled = text.take(24).toCharArray().joinToString(", ") {
                    if (it == ' ') "space" else it.toString()
                }
                tts.speak(spelled)
            }
            ReadingGranularity.WORD -> {
                tts.speakSequence(text.split(Regex("\\s+")).take(16))
            }
            ReadingGranularity.LINE -> {
                tts.speakSequence(text.split('\n').filter { it.isNotBlank() }.take(8))
            }
            ReadingGranularity.PARAGRAPH,
            ReadingGranularity.DEFAULT -> tts.speak(text)
        }
    }

    // ---- Global Navigation ----
    fun goHome(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun goBack(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun openRecents(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun openNotifications(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
    fun openQuickSettings(): Boolean = performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)

    fun lockScreen(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        } else {
            false
        }
    }

    fun takeScreenShot(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } else {
            false
        }
    }

    // ---- Node Traversal ----
    private fun collectReadableNodes(node: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>) {
        if (node == null || !node.isVisibleToUser) return
        val label = describeNode(node)
        val interactive = node.isClickable || node.isLongClickable || node.isEditable || node.isCheckable
        if (label.isNotBlank() || interactive) {
            if (label.isNotBlank()) out.add(node)
        }
        for (i in 0 until node.childCount) {
            collectReadableNodes(node.getChild(i), out)
        }
    }

    private fun getReadableNodes(): List<AccessibilityNodeInfo> {
        val root = rootInActiveWindow ?: return emptyList()
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        collectReadableNodes(root, nodes)
        return nodes
    }

    fun moveFocusNext() {
        val nodes = getReadableNodes()
        if (nodes.isEmpty()) {
            app?.container?.ttsManager?.speak("No items found on this screen.")
            return
        }
        focusedIndex = (focusedIndex + 1).coerceIn(0, nodes.lastIndex)
        focusAndSpeak(nodes[focusedIndex])
    }

    fun moveFocusPrevious() {
        val nodes = getReadableNodes()
        if (nodes.isEmpty()) {
            app?.container?.ttsManager?.speak("No items found on this screen.")
            return
        }
        focusedIndex = if (focusedIndex <= 0) 0 else focusedIndex - 1
        focusAndSpeak(nodes[focusedIndex])
    }

    fun moveFocusFirst() {
        val nodes = getReadableNodes()
        if (nodes.isEmpty()) return
        focusedIndex = 0
        focusAndSpeak(nodes.first())
    }

    fun moveFocusLast() {
        val nodes = getReadableNodes()
        if (nodes.isEmpty()) return
        focusedIndex = nodes.lastIndex
        focusAndSpeak(nodes.last())
    }

    private fun syncFocusedIndex(bounds: Rect, text: String) {
        val nodes = getReadableNodes()
        if (nodes.isEmpty()) return
        val rect = Rect()
        val exact = nodes.indexOfFirst { n ->
            n.getBoundsInScreen(rect)
            rect == bounds && !bounds.isEmpty
        }
        if (exact >= 0) {
            focusedIndex = exact
            return
        }
        val byText = nodes.indexOfFirst { describeNode(it) == text }
        if (byText >= 0) {
            focusedIndex = byText
        }
    }

    private fun focusAndSpeak(node: AccessibilityNodeInfo) {
        lastFocusedNode = node
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        lastFocusedBounds = Rect(bounds)
        val desc = describeNodeWithFallback(node)
        lastFocusedText = desc
        val now = System.currentTimeMillis()
        suppressNextFocusEventAtMs = now
        lastSpokenKey = "${bounds.toShortString()}|$desc"
        lastSpokenAtMs = now
        node.performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
        app?.container?.hapticAudioEngine?.vibrateTick()
        speakByGranularity(desc)
    }

    fun activateFocused(): Boolean {
        val node = findCurrentNode() ?: return false
        return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    fun longPressFocused(): Boolean {
        val node = findCurrentNode() ?: return false
        return node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
    }

    fun scrollScreen(forward: Boolean): Boolean {
        val root = rootInActiveWindow ?: return false
        val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
        return findScrollableNode(root)?.performAction(action) ?: false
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
        val nodes = getReadableNodes()
        if (nodes.isEmpty()) {
            app?.container?.ttsManager?.speak("This screen has no readable text.")
            return
        }
        val lines = nodes.map { describeNode(it) }.filter { it.isNotBlank() }.distinct()
        app?.container?.ttsManager?.speakSequence(lines.take(40))
    }

    fun readFromHere() {
        val nodes = getReadableNodes()
        if (nodes.isEmpty()) return
        val startIdx = focusedIndex.coerceIn(0, nodes.lastIndex)
        val lines = nodes.drop(startIdx).map { describeNode(it) }.filter { it.isNotBlank() }.distinct()
        app?.container?.ttsManager?.speakSequence(lines.take(40))
    }

    fun findAndClickByText(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = query.trim().lowercase()
        if (target.isEmpty()) return false
        val matches = root.findAccessibilityNodeInfosByText(query)
        val chosen = matches.firstOrNull { it.isVisibleToUser }
            ?: getReadableNodes().firstOrNull { describeNode(it).lowercase().contains(target) }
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
            val rect = Rect()
            val match = getReadableNodes().firstOrNull { n ->
                n.getBoundsInScreen(rect)
                rect == lastFocusedBounds
            }
            if (match != null) {
                lastFocusedNode = match
                return match
            }
        }
        return null
    }

    private fun resolveFocusableNode(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        node ?: return null
        if (describeNode(node).isNotBlank()) return node
        // Walk up one or two parents if user touched an unlabeled inner child of a labeled button/card
        var current = node.parent
        var depth = 0
        while (current != null && depth < 3) {
            if (describeNode(current).isNotBlank() || current.isClickable || current.isLongClickable) {
                return current
            }
            current = current.parent
            depth++
        }
        return node
    }

    private fun describeNodeWithFallback(node: AccessibilityNodeInfo?): String {
        node ?: return ""
        val direct = describeNode(node)
        if (direct.isNotBlank()) return direct
        // If hovering over an unlabeled clickable card/container, gather child text once
        val parts = mutableListOf<String>()
        fun gather(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || depth > 3 || parts.size >= 5) return
            val d = n.contentDescription?.toString()?.trim().orEmpty()
            val t = n.text?.toString()?.trim().orEmpty()
            when {
                d.isNotEmpty() -> parts.add(d)
                t.isNotEmpty() -> parts.add(t)
                else -> {
                    for (i in 0 until n.childCount) {
                        gather(n.getChild(i), depth + 1)
                    }
                }
            }
        }
        gather(node, 0)
        val combined = parts.distinct().joinToString(", ")
        if (combined.isBlank()) return ""
        return if (node.isClickable) "$combined, button" else combined
    }

    private fun findActiveEditableNode(): AccessibilityNodeInfo? {
        val inputFocused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (inputFocused?.isEditable == true) return inputFocused
        return getReadableNodes().firstOrNull { it.isEditable }
    }

    private fun describeNode(node: AccessibilityNodeInfo?): String {
        node ?: return ""
        val desc = node.contentDescription?.toString()?.trim().orEmpty()
        val text = node.text?.toString()?.trim().orEmpty()
        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString()?.trim().orEmpty()
        } else ""
        val base = when {
            desc.isNotEmpty() -> desc
            text.isNotEmpty() -> text
            hint.isNotEmpty() -> hint
            else -> ""
        }
        if (base.isEmpty()) return ""
        val suffix = when {
            node.isCheckable && node.isChecked -> ", checked"
            node.isCheckable && !node.isChecked -> ", unchecked"
            node.isEditable -> ", text box"
            node.isClickable -> ", button"
            else -> ""
        }
        return base + suffix
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrDefault(pkg)
    }
}
