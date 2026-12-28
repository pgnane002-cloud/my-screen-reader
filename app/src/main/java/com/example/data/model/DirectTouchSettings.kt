package com.example.data.model

import com.squareup.moshi.JsonClass

/**
 * Customisable timing, vibration, and speech preferences for Direct Touch Mode.
 * Default timing: 2.0s first vibration (release = normal long press only),
 * 4.0s second vibration (release = toggle Direct Mode on/off).
 */
@JsonClass(generateAdapter = true)
data class DirectTouchSettings(
    val firstVibrationDelayMs: Long = 2000L,
    val secondVibrationDelayMs: Long = 4000L,
    val firstVibrationEnabled: Boolean = true,
    val firstVibrationDurationMs: Long = 80L,
    val firstVibrationStrength: Int = 180,
    val secondVibrationEnabled: Boolean = true,
    val secondVibrationDurationMs: Long = 160L,
    val secondVibrationStrength: Int = 255,
    val secondVibrationDoublePulse: Boolean = true,
    val speakUnderFingerInDirectMode: Boolean = true,
    val speakScreenChangesInDirectMode: Boolean = true,
    val showFloatingHoldHandle: Boolean = true,
    val dragHoldThresholdMs: Long = 500L
) {
    /**
     * Ensures safe, ordered timings so the second vibration always follows the first.
     */
    fun normalized(): DirectTouchSettings {
        val first = firstVibrationDelayMs.coerceIn(500L, 6000L)
        val second = secondVibrationDelayMs.coerceIn(first + 500L, 10000L)
        return copy(
            firstVibrationDelayMs = first,
            secondVibrationDelayMs = second,
            firstVibrationDurationMs = firstVibrationDurationMs.coerceIn(20L, 400L),
            firstVibrationStrength = firstVibrationStrength.coerceIn(1, 255),
            secondVibrationDurationMs = secondVibrationDurationMs.coerceIn(20L, 500L),
            secondVibrationStrength = secondVibrationStrength.coerceIn(1, 255),
            dragHoldThresholdMs = dragHoldThresholdMs.coerceIn(200L, 1200L)
        )
    }
}
