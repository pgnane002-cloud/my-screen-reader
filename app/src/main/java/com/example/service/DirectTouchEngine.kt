package com.example.service

import com.example.data.model.DirectTouchSettings
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Pure Kotlin state & geometry helpers for Direct Touch Mode.
 * Unit-testable without Android Framework dependencies.
 */
enum class HoldStage {
    IDLE,
    PRESSED,
    FIRST_VIBRATION_FIRED,
    SECOND_VIBRATION_FIRED,
    CANCELLED_BY_MOVE
}

enum class HoldReleaseOutcome {
    NORMAL_TAP,
    NORMAL_LONG_PRESS,
    TOGGLE_DIRECT_MODE,
    NONE
}

data class HoldPoint(
    val x: Float,
    val y: Float,
    val timeMs: Long
)

enum class DirectSwipeDirection(val displayName: String) {
    UP("Up"),
    DOWN("Down"),
    LEFT("Left"),
    RIGHT("Right")
}

data class DirectGestureSpec(
    val points: List<HoldPoint>,
    val durationMs: Long,
    val isTap: Boolean,
    val isLongPress: Boolean,
    val isDrag: Boolean,
    val direction: DirectSwipeDirection?,
    val holdBeforeDragMs: Long = 0L,
    val dragDurationMs: Long = durationMs
)

data class NodeBoundsCandidate(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val isInteractive: Boolean
) {
    val area: Long get() = (right - left).coerceAtLeast(0).toLong() * (bottom - top).coerceAtLeast(0).toLong()
    fun contains(x: Float, y: Float): Boolean = x >= left && x <= right && y >= top && y <= bottom
}

object DirectTouchHoldLogic {

    fun evaluateStageAt(
        elapsedMs: Long,
        movedBeyondSlop: Boolean,
        settings: DirectTouchSettings
    ): HoldStage {
        if (movedBeyondSlop) return HoldStage.CANCELLED_BY_MOVE
        val safe = settings.normalized()
        return when {
            elapsedMs >= safe.secondVibrationDelayMs -> HoldStage.SECOND_VIBRATION_FIRED
            elapsedMs >= safe.firstVibrationDelayMs -> HoldStage.FIRST_VIBRATION_FIRED
            else -> HoldStage.PRESSED
        }
    }

    /**
     * Exact toggle rule:
     * - Released before 1st vibration (default < 2s): normal tap only, Direct Mode unchanged.
     * - Released between 1st and 2nd vibration (default 2s..4s): normal long press only, Direct Mode unchanged.
     * - Released after 2nd vibration (default >= 4s): toggle Direct Mode ON/OFF.
     */
    fun evaluateRelease(stage: HoldStage): HoldReleaseOutcome {
        return when (stage) {
            HoldStage.PRESSED -> HoldReleaseOutcome.NORMAL_TAP
            HoldStage.FIRST_VIBRATION_FIRED -> HoldReleaseOutcome.NORMAL_LONG_PRESS
            HoldStage.SECOND_VIBRATION_FIRED -> HoldReleaseOutcome.TOGGLE_DIRECT_MODE
            HoldStage.IDLE, HoldStage.CANCELLED_BY_MOVE -> HoldReleaseOutcome.NONE
        }
    }
}

object DirectTouchPathPlanner {

    private const val MAX_PATH_POINTS = 64

    /**
     * Converts a captured raw finger sequence into a real gesture spec preserving exact path,
     * distance, speed/duration, and distinguishing tap, long press, swipe, and icon hold-and-drag.
     */
    fun buildRecordedGesture(
        rawPoints: List<HoldPoint>,
        tapSlopPx: Float,
        firstHoldMs: Long,
        dragHoldThresholdMs: Long
    ): DirectGestureSpec {
        if (rawPoints.isEmpty()) {
            return DirectGestureSpec(emptyList(), 0L, isTap = false, isLongPress = false, isDrag = false, direction = null)
        }
        val first = rawPoints.first()
        val last = rawPoints.last()
        val totalDuration = (last.timeMs - first.timeMs).coerceAtLeast(16L)

        var maxDisplacement = 0f
        var firstMoveTimeMs: Long? = null
        for (pt in rawPoints) {
            val d = hypot(pt.x - first.x, pt.y - first.y)
            if (d > maxDisplacement) maxDisplacement = d
            if (firstMoveTimeMs == null && d > tapSlopPx) {
                firstMoveTimeMs = pt.timeMs
            }
        }

        if (maxDisplacement <= tapSlopPx) {
            val isLong = totalDuration >= firstHoldMs.coerceAtLeast(400L)
            return DirectGestureSpec(
                points = listOf(first),
                durationMs = if (isLong) totalDuration.coerceIn(550L, 1200L) else totalDuration.coerceIn(45L, 120L),
                isTap = !isLong,
                isLongPress = isLong,
                isDrag = false,
                direction = null
            )
        }

        val initialHoldMs = ((firstMoveTimeMs ?: last.timeMs) - first.timeMs).coerceAtLeast(0L)
        val isDrag = initialHoldMs >= dragHoldThresholdMs.coerceAtLeast(200L)
        val dx = last.x - first.x
        val dy = last.y - first.y
        val direction = if (abs(dx) >= abs(dy)) {
            if (dx >= 0f) DirectSwipeDirection.RIGHT else DirectSwipeDirection.LEFT
        } else {
            if (dy >= 0f) DirectSwipeDirection.DOWN else DirectSwipeDirection.UP
        }

        val movePoints = if (isDrag && firstMoveTimeMs != null) {
            rawPoints.dropWhile { it.timeMs < firstMoveTimeMs }.ifEmpty { rawPoints }
        } else {
            rawPoints
        }
        val sampled = downsamplePoints(movePoints, MAX_PATH_POINTS)
        val totalClamped = totalDuration.coerceIn(50L, 4000L)
        val holdMs = if (isDrag) initialHoldMs.coerceIn(320L, 1900L) else 0L
        val moveDurMs = if (isDrag) {
            (last.timeMs - (firstMoveTimeMs ?: first.timeMs)).coerceIn(120L, 3000L)
        } else {
            totalClamped
        }

        return DirectGestureSpec(
            points = sampled,
            durationMs = if (isDrag) (holdMs + moveDurMs).coerceIn(440L, 4500L) else totalClamped,
            isTap = false,
            isLongPress = false,
            isDrag = isDrag,
            direction = direction,
            holdBeforeDragMs = holdMs,
            dragDurationMs = moveDurMs
        )
    }

    /**
     * Generates a natural direct screen swipe matching normal human finger trajectories:
     * - UP: slides finger from lower-screen (above gesture bar) toward top (opens app list on Home).
     * - DOWN: slides finger from near top edge toward bottom (opens notification shade / quick settings).
     * - LEFT: slides finger from right toward left (next Home page / carousel page).
     * - RIGHT: slides finger from left toward right (previous Home page / carousel page).
     */
    fun buildDirectionalSwipe(
        screenWidthPx: Float,
        screenHeightPx: Float,
        direction: DirectSwipeDirection,
        motion: ScrollMotionSample? = null
    ): DirectGestureSpec {
        val w = screenWidthPx.coerceAtLeast(320f)
        val h = screenHeightPx.coerceAtLeast(480f)
        val midX = w * 0.5f
        val midY = h * 0.52f

        val (startX, startY, endX, endY, baseDuration) = when (direction) {
            DirectSwipeDirection.UP -> SwipeCoords(midX, h * 0.86f, midX, h * 0.16f, 220L)
            DirectSwipeDirection.DOWN -> SwipeCoords(midX, h * 0.04f, midX, h * 0.78f, 260L)
            DirectSwipeDirection.LEFT -> SwipeCoords(w * 0.88f, midY, w * 0.12f, midY, 210L)
            DirectSwipeDirection.RIGHT -> SwipeCoords(w * 0.12f, midY, w * 0.88f, midY, 210L)
        }

        val durationMs = if (motion != null && motion.durationMs > 0L) {
            motion.durationMs.coerceIn(90L, 480L)
        } else {
            baseDuration
        }

        val start = HoldPoint(startX, startY, 0L)
        val end = HoldPoint(endX, endY, durationMs)
        return DirectGestureSpec(
            points = listOf(start, end),
            durationMs = durationMs,
            isTap = false,
            isLongPress = false,
            isDrag = false,
            direction = direction
        )
    }

    /**
     * Picks the smallest visible node under the finger, preferring interactive controls on close ties.
     */
    fun selectBestNodeIndex(
        candidates: List<NodeBoundsCandidate>,
        touchX: Float,
        touchY: Float
    ): Int {
        var bestIdx = -1
        var bestScore = Long.MAX_VALUE
        for (i in candidates.indices) {
            val c = candidates[i]
            if (!c.contains(touchX, touchY) || c.area <= 0L) continue
            // Smaller area wins; interactive elements get a slight preference when areas are close
            val score = c.area - if (c.isInteractive) 5000L else 0L
            if (score < bestScore) {
                bestScore = score
                bestIdx = i
            }
        }
        return bestIdx
    }

    private fun downsamplePoints(points: List<HoldPoint>, maxCount: Int): List<HoldPoint> {
        if (points.size <= maxCount) return points
        val result = ArrayList<HoldPoint>(maxCount)
        val step = (points.size - 1).toFloat() / (maxCount - 1).toFloat()
        for (i in 0 until maxCount - 1) {
            result.add(points[(i * step).toInt().coerceIn(0, points.lastIndex)])
        }
        result.add(points.last())
        return result
    }

    private data class SwipeCoords(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val baseDuration: Long
    )
}
