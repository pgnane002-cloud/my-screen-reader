package com.example.service

import kotlin.math.abs

/**
 * Measured vertical finger motion captured from a real swipe gesture.
 */
data class ScrollMotionSample(
    val deltaYPx: Float,
    val durationMs: Long,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val distancePx: Float get() = abs(deltaYPx)
    val speedPxPerSec: Float get() = distancePx / (durationMs.coerceAtLeast(16L) / 1000f)
}

/**
 * Calculated stroke parameters for proportional, momentum-aware scrolling.
 */
data class ProportionalStrokePlan(
    val startY: Float,
    val endY: Float,
    val durationMs: Long,
    val usedMomentum: Boolean,
    val expectedTravelPx: Float
)

/**
 * Maps real finger drag distance and speed directly into scroll strokes:
 * - Slow, short move -> moves only that short distance slowly (no jumping, no fling).
 * - Fast flick -> moves proportionally farther with faster stroke speed so Android adds momentum.
 * - Never jumps a full screen by its own decision.
 */
object ProportionalScrollCalculator {

    private const val MIN_TRAVEL_PX = 24f
    private const val FALLBACK_FRACTION = 0.28f
    private const val FLICK_SPEED_THRESHOLD_PX_PER_SEC = 650f
    private const val MAX_MOMENTUM_BONUS = 0.85f

    fun planStroke(
        safeTop: Float,
        safeBottom: Float,
        forward: Boolean,
        motion: ScrollMotionSample?
    ): ProportionalStrokePlan {
        val top = minOf(safeTop, safeBottom)
        val bottom = maxOf(safeTop, safeBottom)
        val availableSpan = (bottom - top).coerceAtLeast(120f)
        val mid = (top + bottom) * 0.5f

        val travelPx: Float
        val durationMs: Long
        val usedMomentum: Boolean

        if (motion == null || motion.distancePx < 8f) {
            // No raw finger distance available (e.g. button/voice command): gentle short step, never full page jump
            travelPx = (availableSpan * FALLBACK_FRACTION).coerceIn(MIN_TRAVEL_PX, availableSpan)
            durationMs = 280L
            usedMomentum = false
        } else {
            val rawDist = motion.distancePx.coerceAtLeast(MIN_TRAVEL_PX)
            val speed = motion.speedPxPerSec
            if (speed >= FLICK_SPEED_THRESHOLD_PX_PER_SEC) {
                val momentumFactor = 1f + ((speed - FLICK_SPEED_THRESHOLD_PX_PER_SEC) / 2200f)
                    .coerceIn(0f, MAX_MOMENTUM_BONUS)
                travelPx = (rawDist * momentumFactor).coerceIn(rawDist, availableSpan)
                durationMs = (motion.durationMs * 0.62f).toLong().coerceIn(70L, 210L)
                usedMomentum = true
            } else {
                // Slow or deliberate drag: move 1:1 with the finger, slow stroke so the list stops right where user stopped
                travelPx = rawDist.coerceIn(MIN_TRAVEL_PX, availableSpan)
                durationMs = motion.durationMs.coerceIn(180L, 700L)
                usedMomentum = false
            }
        }

        val half = (travelPx * 0.5f).coerceAtMost(availableSpan * 0.5f)
        // Forward (reveal items below) => drag finger UP (endY < startY)
        // Backward (reveal items above) => drag finger DOWN (endY > startY)
        val startY = if (forward) mid + half else mid - half
        val endY = if (forward) mid - half else mid + half

        return ProportionalStrokePlan(
            startY = startY,
            endY = endY,
            durationMs = durationMs,
            usedMomentum = usedMomentum,
            expectedTravelPx = abs(endY - startY)
        )
    }

    /**
     * Returns a plain-language zone label for 1-finger exploration on a raw touch pad.
     */
    fun describePadZone(xFraction: Float, yFraction: Float): String {
        val row = when {
            yFraction < 0.33f -> "top"
            yFraction > 0.66f -> "bottom"
            else -> "middle"
        }
        val col = when {
            xFraction < 0.33f -> "left"
            xFraction > 0.66f -> "right"
            else -> "center"
        }
        return if (row == "middle" && col == "center") "center" else "$row $col"
    }
}
