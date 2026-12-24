package com.example.core

import android.graphics.PointF
import com.example.data.model.GestureType
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Classifies single-finger taps/long-presses/swipes, back-and-forth swipes,
 * multi-finger taps/swipes, circular strokes (CW/CCW), L, Reverse-L, V, and Checkmark shapes.
 * Works both inside AccessibilityService gesture callbacks and inside in-app touch pads.
 */
class GestureRecognitionEngine {

    private var lastTapTimestampMs: Long = 0L
    private var tapCount: Int = 0
    private var lastTapFingerCount: Int = 0

    fun classifyPath(
        points: List<PointF>,
        fingerCount: Int,
        durationMs: Long,
        minSwipePx: Float = 95f
    ): GestureType? {
        if (points.isEmpty()) return null
        val start = points.first()
        val end = points.last()
        val totalDx = end.x - start.x
        val totalDy = end.y - start.y
        val totalDist = hypot(totalDx, totalDy)
        val pathLength = computePathLength(points)

        // Tap family (very short travel distance)
        if (pathLength < minSwipePx * 0.65f) {
            return classifyTap(fingerCount, durationMs)
        }

        // Four-finger swipe in any direction
        if (fingerCount >= 4) {
            resetTapCount()
            return GestureType.FOUR_FINGER_SWIPE
        }

        // Three-finger swipes
        if (fingerCount == 3) {
            resetTapCount()
            return cardinalSwipe(totalDx, totalDy)?.let { dir ->
                when (dir) {
                    Direction.UP -> GestureType.THREE_FINGER_SWIPE_UP
                    Direction.DOWN -> GestureType.THREE_FINGER_SWIPE_DOWN
                    Direction.LEFT -> GestureType.THREE_FINGER_SWIPE_LEFT
                    Direction.RIGHT -> GestureType.THREE_FINGER_SWIPE_RIGHT
                }
            }
        }

        // Two-finger swipes
        if (fingerCount == 2) {
            resetTapCount()
            return cardinalSwipe(totalDx, totalDy)?.let { dir ->
                when (dir) {
                    Direction.UP -> GestureType.TWO_FINGER_SWIPE_UP
                    Direction.DOWN -> GestureType.TWO_FINGER_SWIPE_DOWN
                    Direction.LEFT -> GestureType.TWO_FINGER_SWIPE_LEFT
                    Direction.RIGHT -> GestureType.TWO_FINGER_SWIPE_RIGHT
                }
            }
        }

        // Single-finger complex shapes & back-and-forth swipes
        resetTapCount()
        if (points.size >= 8) {
            classifyCircle(points)?.let { return it }
            classifyTwoSegmentGesture(points, minSwipePx)?.let { return it }
        }

        // Simple single-finger swipe
        if (totalDist >= minSwipePx) {
            return cardinalSwipe(totalDx, totalDy)?.let { dir ->
                when (dir) {
                    Direction.RIGHT -> GestureType.SWIPE_RIGHT
                    Direction.LEFT -> GestureType.SWIPE_LEFT
                    Direction.UP -> GestureType.SWIPE_UP
                    Direction.DOWN -> GestureType.SWIPE_DOWN
                }
            }
        }
        return null
    }

    private fun classifyTap(fingerCount: Int, durationMs: Long): GestureType? {
        val now = System.currentTimeMillis()
        if (fingerCount >= 4) {
            resetTapCount()
            return GestureType.FOUR_FINGER_TAP
        }
        val withinWindow = (now - lastTapTimestampMs) <= 450L && lastTapFingerCount == fingerCount
        tapCount = if (withinWindow) tapCount + 1 else 1
        lastTapTimestampMs = now
        lastTapFingerCount = fingerCount

        if (fingerCount == 3) {
            return if (tapCount >= 2) {
                resetTapCount()
                GestureType.THREE_FINGER_DOUBLE_TAP
            } else null
        }

        if (fingerCount == 2) {
            return when (tapCount) {
                2 -> GestureType.TWO_FINGER_DOUBLE_TAP
                3 -> {
                    resetTapCount()
                    GestureType.TWO_FINGER_TRIPLE_TAP
                }
                else -> null
            }
        }

        // Single finger
        if (durationMs >= 480L) {
            return if (tapCount >= 2) {
                resetTapCount()
                GestureType.DOUBLE_TAP_HOLD
            } else {
                resetTapCount()
                GestureType.LONG_PRESS
            }
        }

        return when (tapCount) {
            1 -> GestureType.SINGLE_TAP
            2 -> GestureType.DOUBLE_TAP
            3 -> {
                resetTapCount()
                GestureType.TRIPLE_TAP
            }
            else -> null
        }
    }

    private fun classifyCircle(points: List<PointF>): GestureType? {
        val start = points.first()
        val end = points.last()
        val pathLength = computePathLength(points)
        if (pathLength < 320f) return null
        val closureDist = hypot(end.x - start.x, end.y - start.y)
        if (closureDist > pathLength * 0.42f) return null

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
            absAngle >= Math.PI * 1.45 && signedAngleSum > 0 -> GestureType.CIRCLE_CLOCKWISE
            absAngle >= Math.PI * 1.45 && signedAngleSum < 0 -> GestureType.CIRCLE_COUNTER_CLOCKWISE
            else -> null
        }
    }

    private fun classifyTwoSegmentGesture(points: List<PointF>, minSwipePx: Float): GestureType? {
        // Find vertex with maximum perpendicular deviation from start->end chord
        val start = points.first()
        val end = points.last()
        val chordLen = hypot(end.x - start.x, end.y - start.y).coerceAtLeast(1f)
        var maxDist = 0f
        var pivotIdx = -1

        // Also check farthest point from start (for back-and-forth swipes where end ~ start)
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

        // Back-and-forth swipes: start and end are close, middle went far
        if (chordLen < maxFromStart * 0.55f && maxFromStart >= minSwipePx && farIdx > 0) {
            val mid = points[farIdx]
            val d1x = mid.x - start.x
            val d1y = mid.y - start.y
            val d2x = end.x - mid.x
            val d2y = end.y - mid.y
            val dir1 = cardinalSwipe(d1x, d1y)
            val dir2 = cardinalSwipe(d2x, d2y)
            if (dir1 == Direction.UP && dir2 == Direction.DOWN) return GestureType.SWIPE_UP_DOWN
            if (dir1 == Direction.DOWN && dir2 == Direction.UP) return GestureType.SWIPE_DOWN_UP
            if (dir1 == Direction.LEFT && dir2 == Direction.RIGHT) return GestureType.SWIPE_LEFT_RIGHT
            if (dir1 == Direction.RIGHT && dir2 == Direction.LEFT) return GestureType.SWIPE_RIGHT_LEFT
        }

        // Angular shapes: L, Reverse L, V, Checkmark
        if (pivotIdx <= 0 || maxDist < minSwipePx * 0.48f) return null
        val pivot = points[pivotIdx]
        val v1x = pivot.x - start.x
        val v1y = pivot.y - start.y
        val v2x = end.x - pivot.x
        val v2y = end.y - pivot.y
        val len1 = hypot(v1x, v1y)
        val len2 = hypot(v2x, v2y)
        if (len1 < minSwipePx * 0.6f || len2 < minSwipePx * 0.6f) return null

        val dir1 = cardinalSwipe(v1x, v1y)
        val dir2 = cardinalSwipe(v2x, v2y)

        // L and Reverse L
        if (dir1 == Direction.DOWN && dir2 == Direction.RIGHT && abs(v2y) < len2 * 0.4f) {
            return GestureType.L_SHAPE
        }
        if (dir1 == Direction.DOWN && dir2 == Direction.LEFT && abs(v2y) < len2 * 0.4f) {
            return GestureType.REVERSE_L_SHAPE
        }

        // Checkmark: short down-right followed by longer up-right
        if (v1x > 0 && v1y > 0 && v2x > 0 && v2y < 0 && len2 > len1 * 1.25f) {
            return GestureType.CHECKMARK_SHAPE
        }

        // V-shape: goes down then goes up roughly symmetric
        if (v1y > minSwipePx * 0.55f && v2y < -minSwipePx * 0.55f && v2x >= 0) {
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
        if (abs(dx) < 20f && abs(dy) < 20f) return null
        return if (abs(dx) > abs(dy)) {
            if (dx > 0) Direction.RIGHT else Direction.LEFT
        } else {
            if (dy > 0) Direction.DOWN else Direction.UP
        }
    }

    private fun resetTapCount() {
        tapCount = 0
        lastTapTimestampMs = 0L
        lastTapFingerCount = 0
    }

    private enum class Direction { UP, DOWN, LEFT, RIGHT }
}
