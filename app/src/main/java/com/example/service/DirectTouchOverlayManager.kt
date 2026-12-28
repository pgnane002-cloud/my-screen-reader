package com.example.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import com.example.core.HapticAudioEngine
import com.example.core.SafeErrorHandler
import com.example.data.model.DirectTouchSettings
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Manages the AccessibilityService overlay windows for Direct Touch Mode:
 *
 * 1) Direct Mode FULL-SCREEN transparent capture layer (attached ONLY when Direct Mode is ON):
 *    - Records exact raw finger path points, distance, and speed.
 *    - Runs the exact 2s / 4s two-stage press-and-hold timer with exact vibrations.
 *    - Speaks the item under the finger while touching/dragging.
 *    - On lift (if not a 4s toggle), temporarily marks itself NOT_TOUCHABLE and replays the
 *      exact recorded finger path (tap, long press, swipe, or hold-and-drag icon) via dispatchGesture.
 *
 * 2) Normal Mode EDGE HOLD HANDLE (small, optional, non-blocking pill on the right edge):
 *    - Lets a blind user press and hold 2s (long press only) or 4s (Direct Mode ON) on ANY app
 *      without interfering with Explore by Touch or normal Accessibility gestures.
 */
class DirectTouchOverlayManager(
    private val service: AccessibilityService,
    private val hapticAudioEngine: HapticAudioEngine,
    private val onToggleDirectMode: () -> Unit,
    private val onReplayDirectGesture: (DirectGestureSpec, () -> Unit) -> Unit,
    private val onFingerAtPoint: (Float, Float) -> Unit,
    private val onHandleShortTap: () -> Unit,
    private val onHandleLongPress: () -> Unit
) {
    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val touchSlopPx = ViewConfiguration.get(service).scaledTouchSlop.toFloat().coerceAtLeast(18f)

    @Volatile
    private var settings: DirectTouchSettings = DirectTouchSettings()

    @Volatile
    private var directModeActive: Boolean = false

    @Volatile
    private var practiceBypassActive: Boolean = false

    private var directOverlayView: View? = null
    private var directOverlayParams: WindowManager.LayoutParams? = null
    private var directOverlayTemporarilyPassThrough = false

    private var handleView: TextView? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var handleYOffsetPx: Int = 0

    // Two-stage hold state for active touch
    private var holdStage: HoldStage = HoldStage.IDLE
    private var downRawX: Float = 0f
    private var downRawY: Float = 0f
    private var downTimeMs: Long = 0L
    private var movedBeyondSlop: Boolean = false
    private val capturedPoints = mutableListOf<HoldPoint>()

    private var firstVibRunnable: Runnable? = null
    private var secondVibRunnable: Runnable? = null
    private var restoreTouchableRunnable: Runnable? = null

    fun updateState(
        directModeOn: Boolean,
        newSettings: DirectTouchSettings,
        practiceBypass: Boolean
    ) {
        mainHandler.post {
            settings = newSettings.normalized()
            directModeActive = directModeOn
            practiceBypassActive = practiceBypass
            reconcileOverlays()
        }
    }

    fun temporarilySetPassThrough(passThrough: Boolean, safetyRestoreMs: Long = 4500L) {
        mainHandler.post {
            setDirectOverlayPassThroughInternal(passThrough)
            restoreTouchableRunnable?.let { mainHandler.removeCallbacks(it) }
            if (passThrough) {
                val runnable = Runnable { setDirectOverlayPassThroughInternal(false) }
                restoreTouchableRunnable = runnable
                mainHandler.postDelayed(runnable, safetyRestoreMs.coerceIn(600L, 6000L))
            }
        }
    }

    fun destroy() {
        mainHandler.post {
            cancelHoldTimers()
            restoreTouchableRunnable?.let { mainHandler.removeCallbacks(it) }
            removeDirectOverlay()
            removeHandleOverlay()
        }
    }

    private fun reconcileOverlays() {
        try {
            if (practiceBypassActive) {
                removeDirectOverlay()
                removeHandleOverlay()
                return
            }
            if (directModeActive) {
                removeHandleOverlay()
                ensureDirectOverlayAttached()
            } else {
                removeDirectOverlay()
                if (settings.showFloatingHoldHandle) {
                    ensureHandleOverlayAttached()
                } else {
                    removeHandleOverlay()
                }
            }
        } catch (t: Throwable) {
            SafeErrorHandler.reportError(service, "direct touch overlay", t, speak = false)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureDirectOverlayAttached() {
        val wm = windowManager ?: return
        if (directOverlayView != null) return

        val overlay = View(service).apply {
            setBackgroundColor(Color.TRANSPARENT)
            contentDescription = "Direct Touch Mode layer"
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setOnTouchListener { _, event -> handleDirectOverlayTouch(event) }
        }

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        runCatching {
            wm.addView(overlay, params)
            directOverlayView = overlay
            directOverlayParams = params
            directOverlayTemporarilyPassThrough = false
        }.onFailure { err ->
            SafeErrorHandler.reportError(
                service,
                "direct mode overlay",
                err,
                "Direct mode could not attach its touch layer on this phone."
            )
        }
    }

    private fun removeDirectOverlay() {
        val view = directOverlayView ?: return
        directOverlayView = null
        directOverlayParams = null
        directOverlayTemporarilyPassThrough = false
        cancelHoldTimers()
        restoreTouchableRunnable?.let { mainHandler.removeCallbacks(it) }
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private fun setDirectOverlayPassThroughInternal(passThrough: Boolean) {
        val view = directOverlayView ?: return
        val params = directOverlayParams ?: return
        if (directOverlayTemporarilyPassThrough == passThrough) return
        directOverlayTemporarilyPassThrough = passThrough
        params.flags = if (passThrough) {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        runCatching { windowManager?.updateViewLayout(view, params) }
    }

    private fun handleDirectOverlayTouch(event: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelHoldTimers()
                downRawX = event.rawX
                downRawY = event.rawY
                downTimeMs = now
                movedBeyondSlop = false
                holdStage = HoldStage.PRESSED
                capturedPoints.clear()
                capturedPoints.add(HoldPoint(event.rawX, event.rawY, now))

                scheduleTwoStageHoldTimers()
                if (settings.speakUnderFingerInDirectMode) {
                    onFingerAtPoint(event.rawX, event.rawY)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dist = hypot(event.rawX - downRawX, event.rawY - downRawY)
                capturedPoints.add(HoldPoint(event.rawX, event.rawY, now))

                if (dist > touchSlopPx && !movedBeyondSlop) {
                    movedBeyondSlop = true
                    if (holdStage == HoldStage.PRESSED || holdStage == HoldStage.FIRST_VIBRATION_FIRED) {
                        cancelHoldTimers()
                        holdStage = HoldStage.CANCELLED_BY_MOVE
                    }
                }
                if (settings.speakUnderFingerInDirectMode) {
                    onFingerAtPoint(event.rawX, event.rawY)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                capturedPoints.add(HoldPoint(event.rawX, event.rawY, now))
                val releaseStage = holdStage
                cancelHoldTimers()
                holdStage = HoldStage.IDLE

                val outcome = DirectTouchHoldLogic.evaluateRelease(releaseStage)
                if (outcome == HoldReleaseOutcome.TOGGLE_DIRECT_MODE) {
                    onToggleDirectMode()
                    return true
                }

                val spec = when (outcome) {
                    HoldReleaseOutcome.NORMAL_LONG_PRESS -> DirectGestureSpec(
                        points = listOf(HoldPoint(downRawX, downRawY, downTimeMs)),
                        durationMs = (now - downTimeMs).coerceIn(600L, 1200L),
                        isTap = false,
                        isLongPress = true,
                        isDrag = false,
                        direction = null
                    )
                    HoldReleaseOutcome.NORMAL_TAP -> DirectGestureSpec(
                        points = listOf(HoldPoint(downRawX, downRawY, downTimeMs)),
                        durationMs = 70L,
                        isTap = true,
                        isLongPress = false,
                        isDrag = false,
                        direction = null
                    )
                    else -> DirectTouchPathPlanner.buildRecordedGesture(
                        rawPoints = capturedPoints.toList(),
                        tapSlopPx = touchSlopPx,
                        firstHoldMs = settings.firstVibrationDelayMs,
                        dragHoldThresholdMs = settings.dragHoldThresholdMs
                    )
                }

                capturedPoints.clear()
                if (spec.points.isNotEmpty()) {
                    setDirectOverlayPassThroughInternal(true)
                    restoreTouchableRunnable?.let { mainHandler.removeCallbacks(it) }
                    val safety = Runnable { setDirectOverlayPassThroughInternal(false) }
                    restoreTouchableRunnable = safety
                    mainHandler.postDelayed(safety, (spec.durationMs + 900L).coerceIn(1000L, 5500L))

                    onReplayDirectGesture(spec) {
                        mainHandler.post {
                            restoreTouchableRunnable?.let { mainHandler.removeCallbacks(it) }
                            setDirectOverlayPassThroughInternal(false)
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelHoldTimers()
                holdStage = HoldStage.IDLE
                capturedPoints.clear()
                return true
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureHandleOverlayAttached() {
        val wm = windowManager ?: return
        if (handleView != null) return

        val widthPx = dpToPx(48f)
        val heightPx = dpToPx(84f)
        val radiusPx = dpToPx(24f).toFloat()

        val pill = TextView(service).apply {
            text = "DM"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            contentDescription = "Direct Mode Hold Handle. Hold 2 seconds for long press, hold 4 seconds to turn Direct Mode on."
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadii = floatArrayOf(radiusPx, radiusPx, 0f, 0f, 0f, 0f, radiusPx, radiusPx)
                setColor(Color.argb(215, 18, 92, 124))
                setStroke(dpToPx(2f), Color.argb(240, 255, 214, 102))
            }
            setOnTouchListener { v, event -> handleEdgePillTouch(v, event) }
        }

        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

        val params = WindowManager.LayoutParams(
            widthPx,
            heightPx,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            y = handleYOffsetPx
        }

        runCatching {
            wm.addView(pill, params)
            handleView = pill
            handleParams = params
        }.onFailure { err ->
            SafeErrorHandler.reportError(service, "direct mode handle", err, speak = false)
        }
    }

    private fun removeHandleOverlay() {
        val view = handleView ?: return
        handleView = null
        handleParams = null
        cancelHoldTimers()
        runCatching { windowManager?.removeViewImmediate(view) }
    }

    private var handleDragStartY = 0
    private var handleTouchStartRawY = 0f

    private fun handleEdgePillTouch(view: View, event: MotionEvent): Boolean {
        val wm = windowManager ?: return false
        val params = handleParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                cancelHoldTimers()
                downRawX = event.rawX
                downRawY = event.rawY
                handleTouchStartRawY = event.rawY
                handleDragStartY = params.y
                movedBeyondSlop = false
                holdStage = HoldStage.PRESSED
                scheduleTwoStageHoldTimers()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.rawY - handleTouchStartRawY
                if (abs(dy) > touchSlopPx) {
                    movedBeyondSlop = true
                    cancelHoldTimers()
                    holdStage = HoldStage.CANCELLED_BY_MOVE
                    params.y = (handleDragStartY + dy.toInt()).coerceIn(-500, 500)
                    handleYOffsetPx = params.y
                    runCatching { wm.updateViewLayout(view, params) }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                val releaseStage = holdStage
                cancelHoldTimers()
                holdStage = HoldStage.IDLE
                when (DirectTouchHoldLogic.evaluateRelease(releaseStage)) {
                    HoldReleaseOutcome.NORMAL_TAP -> onHandleShortTap()
                    HoldReleaseOutcome.NORMAL_LONG_PRESS -> onHandleLongPress()
                    HoldReleaseOutcome.TOGGLE_DIRECT_MODE -> onToggleDirectMode()
                    HoldReleaseOutcome.NONE -> Unit
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelHoldTimers()
                holdStage = HoldStage.IDLE
                return true
            }
        }
        return false
    }

    private fun scheduleTwoStageHoldTimers() {
        val safe = settings.normalized()
        val firstRun = Runnable {
            if (holdStage == HoldStage.PRESSED && !movedBeyondSlop) {
                holdStage = HoldStage.FIRST_VIBRATION_FIRED
                hapticAudioEngine.playDirectModeFirstVibration(safe)
            }
        }
        val secondRun = Runnable {
            if (holdStage == HoldStage.FIRST_VIBRATION_FIRED && !movedBeyondSlop) {
                holdStage = HoldStage.SECOND_VIBRATION_FIRED
                hapticAudioEngine.playDirectModeSecondVibration(safe)
            }
        }
        firstVibRunnable = firstRun
        secondVibRunnable = secondRun
        mainHandler.postDelayed(firstRun, safe.firstVibrationDelayMs)
        mainHandler.postDelayed(secondRun, safe.secondVibrationDelayMs)
    }

    private fun cancelHoldTimers() {
        firstVibRunnable?.let { mainHandler.removeCallbacks(it) }
        secondVibRunnable?.let { mainHandler.removeCallbacks(it) }
        firstVibRunnable = null
        secondVibRunnable = null
    }

    private fun dpToPx(dp: Float): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            dp,
            service.resources.displayMetrics
        ).toInt()
    }
}
