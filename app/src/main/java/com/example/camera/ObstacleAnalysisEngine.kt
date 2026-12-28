package com.example.camera

import com.example.data.model.DetectedObjectItem
import com.example.data.model.ObstacleGuidance
import kotlin.math.roundToInt

enum class ObstacleSurfaceKind {
    EMPTY_SPACE,
    WALL,
    OBJECT_EDGE,
    OBJECT
}

data class ZoneLuminance(
    val mean: Float = 0f,
    val flatness: Float = 0f,
    val edgeDensity: Float = 0f
)

data class ObstacleAudioCue(
    val surfaceKind: ObstacleSurfaceKind,
    val frequencyHz: Float,
    val pan: Float,
    val durationMs: Int,
    val intervalMs: Long,
    val vibrationPattern: LongArray,
    val vibrationAmplitudes: IntArray,
    val shouldPlay: Boolean
)

/**
 * Pure Kotlin obstacle & spatial feedback engine.
 * Distinguishes:
 * - Direction: left ear (-1), center (0), right ear (+1)
 * - Distance: proximity -> approximate meters & pulse interval
 * - Empty space: quiet clear signal
 * - Wall / flat surface: low resonant double-thump warning
 * - Object edges: crisp high-contrast edge tick
 */
object ObstacleAnalysisEngine {

    fun estimateDistanceMeters(proximity: Float): Float {
        val p = proximity.coerceIn(0f, 1f)
        if (p < 0.15f) return 4.0f
        // Smooth inverse curve: 0.90 -> ~0.4m, 0.60 -> ~1.0m, 0.35 -> ~2.0m
        val raw = (1.15f - p).coerceAtLeast(0.20f) * 2.6f
        return ((raw * 10f).roundToInt() / 10f).coerceIn(0.4f, 4.0f)
    }

    fun describeDistance(proximity: Float): String = when {
        proximity >= 0.72f -> "very close"
        proximity >= 0.48f -> "close"
        proximity >= 0.28f -> "ahead"
        else -> "clear"
    }

    fun buildGuidance(
        items: List<DetectedObjectItem>,
        leftLum: ZoneLuminance?,
        centerLum: ZoneLuminance?,
        rightLum: ZoneLuminance?
    ): ObstacleGuidance {
        var leftMax = 0f
        var centerMax = 0f
        var rightMax = 0f
        var leftLabel = ""
        var centerLabel = ""
        var rightLabel = ""

        items.forEach { item ->
            val cx = item.normalizedBox.centerX()
            if (cx < 0.38f && item.estimatedProximity > leftMax) {
                leftMax = item.estimatedProximity
                leftLabel = item.label
            }
            if (cx in 0.28f..0.72f && item.estimatedProximity > centerMax) {
                centerMax = item.estimatedProximity
                centerLabel = item.label
            }
            if (cx > 0.62f && item.estimatedProximity > rightMax) {
                rightMax = item.estimatedProximity
                rightLabel = item.label
            }
        }

        // Independent wall / flat surface detection per zone (even if other objects exist in frame!)
        var wallAhead = false
        if (centerLum != null && centerLum.flatness >= 0.86f && centerLum.edgeDensity < 0.08f) {
            if (centerMax < 0.56f) {
                centerMax = 0.56f + ((centerLum.flatness - 0.86f) * 1.4f).coerceIn(0f, 0.26f)
                centerLabel = "Wall"
            }
            wallAhead = true
        }
        if (leftLum != null && leftLum.flatness >= 0.89f && leftLum.edgeDensity < 0.07f && leftMax < 0.42f) {
            leftMax = 0.42f
            leftLabel = "Wall"
        }
        if (rightLum != null && rightLum.flatness >= 0.89f && rightLum.edgeDensity < 0.07f && rightMax < 0.42f) {
            rightMax = 0.42f
            rightLabel = "Wall"
        }

        // Strong edge-contrast detection catches doorways, table edges, steps, pillars
        val lEdge = leftLum?.edgeDensity ?: 0f
        val cEdge = centerLum?.edgeDensity ?: 0f
        val rEdge = rightLum?.edgeDensity ?: 0f

        if (cEdge >= 0.19f && centerMax < 0.42f) {
            centerMax = (0.36f + (cEdge - 0.19f) * 1.2f).coerceIn(0.36f, 0.68f)
            if (centerLabel.isBlank()) centerLabel = "Object edge"
        }
        if (lEdge >= 0.19f && leftMax < 0.36f) {
            leftMax = (0.32f + (lEdge - 0.19f) * 1.1f).coerceIn(0.32f, 0.60f)
            if (leftLabel.isBlank()) leftLabel = "Object edge"
        }
        if (rEdge >= 0.19f && rightMax < 0.36f) {
            rightMax = (0.32f + (rEdge - 0.19f) * 1.1f).coerceIn(0.32f, 0.60f)
            if (rightLabel.isBlank()) rightLabel = "Object edge"
        }

        val strongest = maxOf(leftMax, centerMax, rightMax)
        val isEmptyAhead = centerMax < 0.28f
        val isAllEmpty = strongest < 0.28f

        val direction: String
        val activeLabel: String
        when {
            isAllEmpty -> {
                direction = "ahead"
                activeLabel = ""
            }
            centerMax >= 0.40f && centerMax >= leftMax * 0.92f && centerMax >= rightMax * 0.92f -> {
                direction = "ahead"
                activeLabel = centerLabel.ifBlank { "Obstacle" }
            }
            leftMax >= 0.30f && rightMax >= 0.30f && kotlin.math.abs(leftMax - rightMax) < 0.08f -> {
                direction = "both sides"
                activeLabel = if (leftLabel == "Wall" && rightLabel == "Wall") "Walls" else "Objects"
            }
            leftMax >= rightMax -> {
                direction = "left"
                activeLabel = leftLabel.ifBlank { "Obstacle" }
            }
            else -> {
                direction = "right"
                activeLabel = rightLabel.ifBlank { "Obstacle" }
            }
        }

        val distanceWord = describeDistance(strongest)
        val meters = estimateDistanceMeters(strongest)
        val statusMessage = if (isAllEmpty) {
            "Empty space ahead"
        } else {
            val sideText = when (direction) {
                "left" -> "on left"
                "right" -> "on right"
                "both sides" -> "on both sides"
                else -> "ahead"
            }
            "$activeLabel $sideText, $distanceWord, about $meters meters"
        }

        return ObstacleGuidance(
            leftProximity = leftMax,
            centerProximity = centerMax,
            rightProximity = rightMax,
            leftLabel = leftLabel,
            centerLabel = centerLabel,
            rightLabel = rightLabel,
            leftEdgeDensity = lEdge,
            centerEdgeDensity = cEdge,
            rightEdgeDensity = rEdge,
            isWallAhead = wallAhead,
            isEmptySpaceAhead = isEmptyAhead,
            directionLabel = direction,
            distanceLabel = distanceWord,
            estimatedMeters = meters,
            statusMessage = statusMessage
        )
    }

    fun computeFeedbackCue(guidance: ObstacleGuidance): ObstacleAudioCue {
        val strongest = maxOf(guidance.leftProximity, guidance.centerProximity, guidance.rightProximity)
        if (strongest < 0.25f) {
            return ObstacleAudioCue(
                surfaceKind = ObstacleSurfaceKind.EMPTY_SPACE,
                frequencyHz = 0f,
                pan = 0f,
                durationMs = 0,
                intervalMs = 900L,
                vibrationPattern = longArrayOf(),
                vibrationAmplitudes = intArrayOf(),
                shouldPlay = false
            )
        }

        val isCenter = guidance.centerProximity >= guidance.leftProximity * 0.92f &&
            guidance.centerProximity >= guidance.rightProximity * 0.92f
        val isLeft = !isCenter && guidance.leftProximity >= guidance.rightProximity
        val pan = when {
            isCenter -> 0f
            isLeft -> -1f
            else -> 1f
        }
        val activeLabel = when {
            isCenter -> guidance.centerLabel
            isLeft -> guidance.leftLabel
            else -> guidance.rightLabel
        }.lowercase()

        val surfaceKind = when {
            activeLabel.contains("wall") || (isCenter && guidance.isWallAhead) -> ObstacleSurfaceKind.WALL
            activeLabel.contains("edge") -> ObstacleSurfaceKind.OBJECT_EDGE
            else -> ObstacleSurfaceKind.OBJECT
        }

        val strengthAmp = (95 + (strongest * 155)).toInt().coerceIn(80, 255)
        val intervalMs = (880L - (strongest * 660L)).toLong().coerceIn(170L, 880L)

        val (freq, duration, pattern, amps) = when (surfaceKind) {
            ObstacleSurfaceKind.WALL -> {
                // Deep low resonant warning + firm double thump
                val f = when {
                    isLeft -> 165f
                    isCenter -> 195f
                    else -> 225f
                }
                CueSpec(f, 150, longArrayOf(0, 110, 45, 110), intArrayOf(0, strengthAmp, 0, strengthAmp))
            }
            ObstacleSurfaceKind.OBJECT_EDGE -> {
                // Crisp sharp high edge tick
                val f = when {
                    isLeft -> 520f
                    isCenter -> 690f
                    else -> 880f
                }
                CueSpec(f, 55, longArrayOf(0, 32, 28, 32), intArrayOf(0, strengthAmp, 0, strengthAmp))
            }
            else -> {
                // Stereo directional object tone: low left, mid center, high right
                val f = when {
                    isLeft -> 260f
                    isCenter -> 430f
                    else -> 740f
                }
                val pat = if (isLeft) longArrayOf(0, 45, 45, 45) else if (isCenter) longArrayOf(0, 85, 50, 85) else longArrayOf(0, 105)
                val am = if (pat.size == 4) intArrayOf(0, strengthAmp, 0, strengthAmp) else intArrayOf(0, strengthAmp)
                CueSpec(f, 100, pat, am)
            }
        }

        return ObstacleAudioCue(
            surfaceKind = surfaceKind,
            frequencyHz = freq,
            pan = pan,
            durationMs = duration,
            intervalMs = intervalMs,
            vibrationPattern = pattern,
            vibrationAmplitudes = amps,
            shouldPlay = true
        )
    }

    private data class CueSpec(
        val freq: Float,
        val durationMs: Int,
        val pattern: LongArray,
        val amps: IntArray
    )

    fun describeZoneForTouch(guidance: ObstacleGuidance, normalizedX: Float): String {
        val (zone, prox, label) = when {
            normalizedX < 0.34f -> Triple("Left", guidance.leftProximity, guidance.leftLabel)
            normalizedX > 0.66f -> Triple("Right", guidance.rightProximity, guidance.rightLabel)
            else -> Triple("Ahead", guidance.centerProximity, guidance.centerLabel)
        }
        if (prox < 0.25f) return "$zone: empty space"
        val dist = describeDistance(prox)
        val meters = estimateDistanceMeters(prox)
        val name = label.ifBlank { "Obstacle" }
        return "$zone: $name, $dist, about $meters meters"
    }
}
