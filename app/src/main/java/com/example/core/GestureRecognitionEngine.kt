package com.example.core

import android.graphics.PointF
import android.view.MotionEvent
import com.example.data.model.GestureSensitivity
import com.example.data.model.GestureType
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

data class GestureRecognitionResult(
    val gesture: GestureType?,
    val maxFingerCount: Int,
    val directionLabel: String, // "up", "down", "left", "right", "tap", "shape", or "none"
    val distancePx: Float,
    val durationMs: Long,
    val isPendingMultiTap: Boolean = false
)

/**
 * Multi-pointer gesture recognition engine.
 * - Tracks every pointer by ID: start position, end position, distance, direction, duration.
 * - NEVER decides on first fingers touching: waits until ALL fingers lift, then uses the
 *   maximum pointer count reached during the ENTIRE gesture.
 * - Uses forgiving tolerances for staggered finger landings/lifts and slight diagonals.
 * - Strictly distinguishes 1 vs 2 vs 3 vs 4 finger swipes (all 4 directions) and taps/double/triple taps.
 */
class GestureRecognitionEngine {

    @Volatile
    var sensitivity: GestureSensitivity = GestureSensitivity.NORMAL

    // Multi-tap state (waits for tap window to close before firing final count)
    private var pendingTapCount: Int = 0
    private var pendingTapFingerCount: Int = 0
    private var pendingTapLastUpMs: Long = 0L
    private var pendingTapDurationMs: Long = 0L

    // Per-gesture active pointer tracking
    private data class PointerTrack(
        val id: Int,
        val start: PointF,
        var last: PointF,
        val downTimeMs: Long,
        var upTimeMs: Long = 0L,
        var isActive: Boolean = true,
        val path: MutableList<PointF> = mutableListOf()
    )

    private val pointers = linkedMapOf<Int, PointerTrack>()
    private var gestureStartTimeMs: Long = 0L
    private var maxPointersInGesture: Int = 0
    private var currentActiveCount: Int = 0

    fun resetActiveTracking() {
        pointers.clear()
        gestureStartTimeMs = 0L
        maxPointersInGesture = 0
        currentActiveCount = 0
    }

    fun getCurrentActivePointerCount(): Int = currentActiveCount
    fun getMaxPointersInCurrentGesture(): Int = maxPointersInGesture

    /**
     * Feed a raw Android MotionEvent. Returns a GestureRecognitionResult ONLY when
     * ALL fingers are lifted and the gesture is complete (or pending multi-tap confirmation).
     */
    fun onMotionEvent(event: MotionEvent, density: Float = 2.5f): GestureRecognitionResult? {
        val now = event.eventTime.takeIf { it > 0L } ?: System.currentTimeMillis()
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                resetActiveTracking()
                gestureStartTimeMs = now
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                addPointer(id, event.getX(idx), event.getY(idx), now)
                return null
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                addPointer(id, event.getX(idx), event.getY(idx), now)
                return null
            }
            MotionEvent.ACTION_MOVE -> {
                for (i in 0 until event.pointerCount) {
                    val id = event.getPointerId(i)
                    updatePointer(id, event.getX(i), event.getY(i), now)
                }
                return null
            }
            MotionEvent.ACTION_POINTER_UP -> {
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                liftPointer(id, event.getX(idx), event.getY(idx), now)
                // Do NOT decide yet — other fingers are still on the screen!
                return null
            }
            MotionEvent.ACTION_UP -> {
                val idx = event.actionIndex
                val id = event.getPointerId(idx)
                liftPointer(id, event.getX(idx), event.getY(idx), now)
                return finalizeGesture(now, density)
            }
            MotionEvent.ACTION_CANCEL -> {
                resetActiveTracking()
                return null
            }
            else -> return null
        }
    }

    /**
     * Platform-agnostic pointer tracking API for Jetpack Compose pointerInput scopes.
     */
    fun beginPointer(id: Int, x: Float, y: Float, timeMs: Long = System.currentTimeMillis()) {
        if (pointers.isEmpty()) {
            gestureStartTimeMs = timeMs
            maxPointersInGesture = 0
        }
        addPointer(id, x, y, timeMs)
    }

    fun movePointer(id: Int, x: Float, y: Float, timeMs: Long = System.currentTimeMillis()) {
        updatePointer(id, x, y, timeMs)
    }

    fun endPointer(id: Int, x: Float, y: Float, timeMs: Long = System.currentTimeMillis()) {
        liftPointer(id, x, y, timeMs)
    }

    /**
     * Call after updating/ending pointers. Returns null if any finger is still touching.
     * Once ALL fingers are lifted, classifies the entire gesture using maxPointersInGesture.
     */
    fun finalizeIfAllLifted(
        timeMs: Long = System.currentTimeMillis(),
        density: Float = 2.5f
    ): GestureRecognitionResult? {
        if (pointers.isEmpty() || currentActiveCount > 0) return null
        return finalizeGesture(timeMs, density)
    }

    private fun addPointer(id: Int, x: Float, y: Float, timeMs: Long) {
        val pt = PointF(x, y)
        val track = PointerTrack(
            id = id,
            start = pt,
            last = pt,
            downTimeMs = timeMs,
            isActive = true,
            path = mutableListOf(pt)
        )
        pointers[id] = track
        currentActiveCount = pointers.values.count { it.isActive }
        maxPointersInGesture = maxOf(maxPointersInGesture, currentActiveCount)
    }

    private fun updatePointer(id: Int, x: Float, y: Float, timeMs: Long) {
        val track = pointers[id] ?: run {
            addPointer(id, x, y, timeMs)
            return
        }
        val pt = PointF(x, y)
        track.last = pt
        val prev = track.path.lastOrNull()
        if (prev == null || hypot(pt.x - prev.x, pt.y - prev.y) >= 3f) {
            track.path.add(pt)
        }
        if (!track.isActive) {
            track.isActive = true
        }
        currentActiveCount = pointers.values.count { it.isActive }
        maxPointersInGesture = maxOf(maxPointersInGesture, currentActiveCount)
    }

    private fun liftPointer(id: Int, x: Float, y: Float, timeMs: Long) {
        val track = pointers[id] ?: return
        val pt = PointF(x, y)
        track.last = pt
        track.path.add(pt)
        track.upTimeMs = timeMs
        track.isActive = false
        currentActiveCount = pointers.values.count { it.isActive }
    }

    private fun finalizeGesture(nowMs: Long, density: Float): GestureRecognitionResult {
        val allTracks = pointers.values.toList()
        val maxFingers = maxPointersInGesture.coerceAtLeast(allTracks.size).coerceAtLeast(1)
        val durationMs = (nowMs - gestureStartTimeMs).coerceAtLeast(1L)
        resetActiveTracking()

        val safeDensity = density.coerceIn(1f, 5f)
        val minSwipePx = sensitivity.minSwipeDp * safeDensity
        val tapMaxTravelPx = sensitivity.tapMaxTravelDp * safeDensity

        // Compute forgiving average displacement across all pointers that participated.
        // If some fingers moved noticeably, weight/average the moving ones so one slightly
        // lagging finger doesn't cancel the whole swipe.
        val deltas = allTracks.map { t ->
            PointF(t.last.x - t.start.x, t.last.y - t.start.y)
        }
        val movingDeltas = deltas.filter { hypot(it.x, it.y) >= minSwipePx * 0.45f }
        val activeDeltas = if (movingDeltas.size >= (deltas.size + 1) / 2 && movingDeltas.isNotEmpty()) {
            movingDeltas
        } else {
            deltas
        }

        val avgDx = if (activeDeltas.isNotEmpty()) activeDeltas.map { it.x }.average().toFloat() else 0f
        val avgDy = if (activeDeltas.isNotEmpty()) activeDeltas.map { it.y }.average().toFloat() else 0f
        val avgDist = hypot(avgDx, avgDy)
        val maxPointerDist = deltas.maxOfOrNull { hypot(it.x, it.y) } ?: 0f

        val dominantDir = cardinalSwipe(avgDx, avgDy)
        val dirLabel = dominantDir?.label ?: "none"

        // Multi-finger gestures: ALWAYS use maxFingers so a 3-finger gesture NEVER fires a 2-finger action!
        if (maxFingers >= 2) {
            val isTap = avgDist <= tapMaxTravelPx && maxPointerDist <= tapMaxTravelPx * 1.65f
            if (isTap) {
                return registerTap(maxFingers, durationMs, nowMs)
            }

            // Clear any pending tap immediately because user performed a swipe
            clearPendingTap()

            if (avgDist < minSwipePx) {
                return GestureRecognitionResult(
                    gesture = null,
                    maxFingerCount = maxFingers,
                    directionLabel = dirLabel,
                    distancePx = avgDist,
                    durationMs = durationMs
                )
            }

            val gesture = when {
                maxFingers >= 4 -> when (dominantDir) {
                    Direction.UP -> GestureType.FOUR_FINGER_SWIPE_UP
                    Direction.DOWN -> GestureType.FOUR_FINGER_SWIPE_DOWN
                    Direction.LEFT -> GestureType.FOUR_FINGER_SWIPE_LEFT
                    Direction.RIGHT -> GestureType.FOUR_FINGER_SWIPE_RIGHT
                    null -> null
                }
                maxFingers == 3 -> when (dominantDir) {
                    Direction.UP -> GestureType.THREE_FINGER_SWIPE_UP
                    Direction.DOWN -> GestureType.THREE_FINGER_SWIPE_DOWN
                    Direction.LEFT -> GestureType.THREE_FINGER_SWIPE_LEFT
                    Direction.RIGHT -> GestureType.THREE_FINGER_SWIPE_RIGHT
                    null -> null
                }
                else -> when (dominantDir) {
                    Direction.UP -> GestureType.TWO_FINGER_SWIPE_UP
                    Direction.DOWN -> GestureType.TWO_FINGER_SWIPE_DOWN
                    Direction.LEFT -> GestureType.TWO_FINGER_SWIPE_LEFT
                    Direction.RIGHT -> GestureType.TWO_FINGER_SWIPE_RIGHT
                    null -> null
                }
            }

            return GestureRecognitionResult(
                gesture = gesture,
                maxFingerCount = maxFingers,
                directionLabel = dirLabel,
                distancePx = avgDist,
                durationMs = durationMs
            )
        }

        // ---- Single-finger gesture ----
        val mainPath = allTracks.firstOrNull()?.path.orEmpty()
        val pathLength = computePathLength(mainPath)

        // Check tap or long press
        if (pathLength <= tapMaxTravelPx * 1.35f && avgDist <= tapMaxTravelPx) {
            return registerTap(1, durationMs, nowMs)
        }

        // Non-tap movement clears pending tap count
        clearPendingTap()

        // Complex shapes & back-and-forth swipes
        if (mainPath.size >= 8) {
            classifyCircle(mainPath, minSwipePx)?.let { shape ->
                return GestureRecognitionResult(
                    gesture = shape,
                    maxFingerCount = 1,
                    directionLabel = "shape",
                    distancePx = pathLength,
                    durationMs = durationMs
                )
            }
            classifyTwoSegmentGesture(mainPath, minSwipePx)?.let { shape ->
                return GestureRecognitionResult(
                    gesture = shape,
                    maxFingerCount = 1,
                    directionLabel = "shape",
                    distancePx = pathLength,
                    durationMs = durationMs
                )
            }
        }

        // Simple single-finger swipe
        if (avgDist >= minSwipePx && dominantDir != null) {
            val swipe = when (dominantDir) {
                Direction.RIGHT -> GestureType.SWIPE_RIGHT
                Direction.LEFT -> GestureType.SWIPE_LEFT
                Direction.UP -> GestureType.SWIPE_UP
                Direction.DOWN -> GestureType.SWIPE_DOWN
            }
            return GestureRecognitionResult(
                gesture = swipe,
                maxFingerCount = 1,
                directionLabel = dominantDir.label,
                distancePx = avgDist,
                durationMs = durationMs
            )
        }

        return GestureRecognitionResult(
            gesture = null,
            maxFingerCount = 1,
            directionLabel = dirLabel,
            distancePx = avgDist,
            durationMs = durationMs
        )
    }

    private fun registerTap(fingerCount: Int, durationMs: Long, nowMs: Long): GestureRecognitionResult {
        val normalizedFingers = fingerCount.coerceIn(1, 4)
        val withinWindow = (nowMs - pendingTapLastUpMs) <= sensitivity.multiTapWindowMs &&
            pendingTapFingerCount == normalizedFingers

        if (withinWindow) {
            pendingTapCount++
        } else {
            pendingTapCount = 1
            pendingTapFingerCount = normalizedFingers
        }
        pendingTapLastUpMs = nowMs
        pendingTapDurationMs = durationMs

        // Single-finger long press or double-tap-and-hold resolves immediately
        if (normalizedFingers == 1 && durationMs >= sensitivity.longPressMs) {
            val gesture = if (pendingTapCount >= 2) GestureType.DOUBLE_TAP_HOLD else GestureType.LONG_PRESS
            clearPendingTap()
            return GestureRecognitionResult(
                gesture = gesture,
                maxFingerCount = 1,
                directionLabel = "hold",
                distancePx = 0f,
                durationMs = durationMs
            )
        }

        // Triple tap resolves immediately once count reaches 3
        if (pendingTapCount >= 3) {
            val gesture = when (normalizedFingers) {
                1 -> GestureType.TRIPLE_TAP
                2 -> GestureType.TWO_FINGER_TRIPLE_TAP
                3 -> GestureType.THREE_FINGER_TRIPLE_TAP
                else -> GestureType.FOUR_FINGER_TRIPLE_TAP
            }
            clearPendingTap()
            return GestureRecognitionResult(
                gesture = gesture,
                maxFingerCount = normalizedFingers,
                directionLabel = "triple tap",
                distancePx = 0f,
                durationMs = durationMs
            )
        }

        // Otherwise wait for the multi-tap window to expire before deciding single vs double tap!
        return GestureRecognitionResult(
            gesture = null,
            maxFingerCount = normalizedFingers,
            directionLabel = "tap",
            distancePx = 0f,
            durationMs = durationMs,
            isPendingMultiTap = true
        )
    }

    /**
     * Call after waiting sensitivity.multiTapWindowMs to finalize a single or double tap
     * without prematurely triggering single tap before a second/third tap arrives.
     */
    fun consumePendingTap(nowMs: Long = System.currentTimeMillis()): GestureRecognitionResult? {
        if (pendingTapCount <= 0) return null
        if ((nowMs - pendingTapLastUpMs) < sensitivity.multiTapWindowMs) return null

        val count = pendingTapCount
        val fingers = pendingTapFingerCount
        val dur = pendingTapDurationMs
        clearPendingTap()

        val gesture = when (fingers) {
            1 -> if (count >= 2) GestureType.DOUBLE_TAP else GestureType.SINGLE_TAP
            2 -> if (count >= 2) GestureType.TWO_FINGER_DOUBLE_TAP else GestureType.TWO_FINGER_TAP
            3 -> if (count >= 2) GestureType.THREE_FINGER_DOUBLE_TAP else GestureType.THREE_FINGER_TAP
            else -> if (count >= 2) GestureType.FOUR_FINGER_DOUBLE_TAP else GestureType.FOUR_FINGER_TAP
        }
        return GestureRecognitionResult(
            gesture = gesture,
            maxFingerCount = fingers,
            directionLabel = if (count >= 2) "double tap" else "tap",
            distancePx = 0f,
            durationMs = dur
        )
    }

    fun clearPendingTap() {
        pendingTapCount = 0
        pendingTapFingerCount = 0
        pendingTapLastUpMs = 0L
        pendingTapDurationMs = 0L
    }

    /**
     * Backwards-compatible single-path helper.
     */
    fun classifyPath(
        points: List<PointF>,
        fingerCount: Int,
        durationMs: Long,
        minSwipePx: Float = sensitivity.minSwipeDp * 2.5f
    ): GestureType? {
        if (points.isEmpty()) return null
        val start = points.first()
        val end = points.last()
        val dx = end.x - start.x
        val dy = end.y - start.y
        val dist = hypot(dx, dy)
        val dir = cardinalSwipe(dx, dy)
        if (fingerCount >= 2 && dist >= minSwipePx && dir != null) {
            return when {
                fingerCount >= 4 -> when (dir) {
                    Direction.UP -> GestureType.FOUR_FINGER_SWIPE_UP
                    Direction.DOWN -> GestureType.FOUR_FINGER_SWIPE_DOWN
                    Direction.LEFT -> GestureType.FOUR_FINGER_SWIPE_LEFT
                    Direction.RIGHT -> GestureType.FOUR_FINGER_SWIPE_RIGHT
                }
                fingerCount == 3 -> when (dir) {
                    Direction.UP -> GestureType.THREE_FINGER_SWIPE_UP
                    Direction.DOWN -> GestureType.THREE_FINGER_SWIPE_DOWN
                    Direction.LEFT -> GestureType.THREE_FINGER_SWIPE_LEFT
                    Direction.RIGHT -> GestureType.THREE_FINGER_SWIPE_RIGHT
                }
                else -> when (dir) {
                    Direction.UP -> GestureType.TWO_FINGER_SWIPE_UP
                    Direction.DOWN -> GestureType.TWO_FINGER_SWIPE_DOWN
                    Direction.LEFT -> GestureType.TWO_FINGER_SWIPE_LEFT
                    Direction.RIGHT -> GestureType.TWO_FINGER_SWIPE_RIGHT
                }
            }
        }
        if (fingerCount == 1 && points.size >= 8) {
            classifyCircle(points, minSwipePx)?.let { return it }
            classifyTwoSegmentGesture(points, minSwipePx)?.let { return it }
        }
        if (dist >= minSwipePx && dir != null) {
            return when (dir) {
                Direction.RIGHT -> GestureType.SWIPE_RIGHT
                Direction.LEFT -> GestureType.SWIPE_LEFT
                Direction.UP -> GestureType.SWIPE_UP
                Direction.DOWN -> GestureType.SWIPE_DOWN
            }
        }
        return null
    }

    private fun classifyCircle(points: List<PointF>, minSwipePx: Float): GestureType? {
        val start = points.first()
        val end = points.last()
        val pathLength = computePathLength(points)
        if (pathLength < minSwipePx * 2.8f) return null
        val closureDist = hypot(end.x - start.x, end.y - start.y)
        if (closureDist > pathLength * 0.44f) return null

        val cx = points.map { it.x }.average().toFloat()
        val cy = points.map { it.y }.average().toFloat()

        var signedAngleSum = 0.0
        for (i in 1 until points.size) {
            val a1 = atan2((points[i - 1].y - cy).toDouble(), (points[i - 1].x - cx).toDouble())
            val a2 = atan2((points[i].y - cy).toDouble(), (points[i].x - cx).toDouble())
            var delta = a2 - a1
            while (delta > Math.PI) delta -= 2 * Math.PI
            while (delta < -Math.PI) delta += 2 * Math.PI
            signedAngleSum += delta
        }
        val absAngle = abs(signedAngleSum)
        return when {
            absAngle >= Math.PI * 1.4 && signedAngleSum > 0 -> GestureType.CIRCLE_CLOCKWISE
            absAngle >= Math.PI * 1.4 && signedAngleSum < 0 -> GestureType.CIRCLE_COUNTER_CLOCKWISE
            else -> null
        }
    }

    private fun classifyTwoSegmentGesture(points: List<PointF>, minSwipePx: Float): GestureType? {
        val start = points.first()
        val end = points.last()
        val chordLen = hypot(end.x - start.x, end.y - start.y).coerceAtLeast(1f)
        var maxDist = 0f
        var pivotIdx = -1
        var maxFromStart = 0f
        var farIdx = -1

        for (i in 1 until points.lastIndex) {
            val p = points[i]
            val perp = abs((end.y - start.y) * p.x - (end.x - start.x) * p.y + end.x * start.y - end.y * start.x) / chordLen
            if (perp > maxDist) {
                maxDist = perp
                pivotIdx = i
            }
            val fs = hypot(p.x - start.x, p.y - start.y)
            if (fs > maxFromStart) {
                maxFromStart = fs
                farIdx = i
            }
        }

        // Back-and-forth swipes
        if (chordLen < maxFromStart * 0.58f && maxFromStart >= minSwipePx && farIdx > 0) {
            val mid = points[farIdx]
            val dir1 = cardinalSwipe(mid.x - start.x, mid.y - start.y)
            val dir2 = cardinalSwipe(end.x - mid.x, end.y - mid.y)
            if (dir1 == Direction.UP && dir2 == Direction.DOWN) return GestureType.SWIPE_UP_DOWN
            if (dir1 == Direction.DOWN && dir2 == Direction.UP) return GestureType.SWIPE_DOWN_UP
            if (dir1 == Direction.LEFT && dir2 == Direction.RIGHT) return GestureType.SWIPE_LEFT_RIGHT
            if (dir1 == Direction.RIGHT && dir2 == Direction.LEFT) return GestureType.SWIPE_RIGHT_LEFT
        }

        if (pivotIdx <= 0 || maxDist < minSwipePx * 0.45f) return null
        val pivot = points[pivotIdx]
        val v1x = pivot.x - start.x
        val v1y = pivot.y - start.y
        val v2x = end.x - pivot.x
        val v2y = end.y - pivot.y
        val len1 = hypot(v1x, v1y)
        val len2 = hypot(v2x, v2y)
        if (len1 < minSwipePx * 0.55f || len2 < minSwipePx * 0.55f) return null

        val dir1 = cardinalSwipe(v1x, v1y)
        val dir2 = cardinalSwipe(v2x, v2y)

        if (dir1 == Direction.DOWN && dir2 == Direction.RIGHT && abs(v2y) < len2 * 0.45f) {
            return GestureType.L_SHAPE
        }
        if (dir1 == Direction.DOWN && dir2 == Direction.LEFT && abs(v2y) < len2 * 0.45f) {
            return GestureType.REVERSE_L_SHAPE
        }
        if (v1x > 0 && v1y > 0 && v2x > 0 && v2y < 0 && len2 > len1 * 1.2f) {
            return GestureType.CHECKMARK_SHAPE
        }
        if (v1y > minSwipePx * 0.5f && v2y < -minSwipePx * 0.5f && v2x >= 0) {
            return GestureType.V_SHAPE
        }
        return null
    }

    private fun computePathLength(points: List<PointF>): Float {
        var total = 0f
        for (i in 1 until points.size) {
            total += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        }
        return total
    }

    private fun cardinalSwipe(dx: Float, dy: Float): Direction? {
        if (abs(dx) < 14f && abs(dy) < 14f) return null
        return if (abs(dx) >= abs(dy)) {
            if (dx > 0) Direction.RIGHT else Direction.LEFT
        } else {
            if (dy > 0) Direction.DOWN else Direction.UP
        }
    }

    private enum class Direction(val label: String) {
        UP("up"),
        DOWN("down"),
        LEFT("left"),
        RIGHT("right")
    }
}
