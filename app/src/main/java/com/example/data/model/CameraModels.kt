package com.example.data.model

import android.graphics.RectF

enum class CameraExploreMode(val displayName: String) {
    TACTILE_OBJECTS("Feel Objects"),
    OBSTACLE_GUIDE("Walking Guide"),
    BOOK_READER("Read Book")
}

/**
 * Coordinates normalized 0f..1f in screen/preview orientation.
 */
data class DetectedObjectItem(
    val id: Int,
    val label: String,
    val confidence: Float,
    val normalizedBox: RectF,
    val estimatedProximity: Float // 0 = far, 1 = very close (derived from relative box coverage + contrast cue)
)

data class ObstacleGuidance(
    val leftProximity: Float = 0f,
    val centerProximity: Float = 0f,
    val rightProximity: Float = 0f,
    val leftLabel: String = "",
    val centerLabel: String = "",
    val rightLabel: String = "",
    val leftEdgeDensity: Float = 0f,
    val centerEdgeDensity: Float = 0f,
    val rightEdgeDensity: Float = 0f,
    val isWallAhead: Boolean = false,
    val isEmptySpaceAhead: Boolean = true,
    val directionLabel: String = "ahead",
    val distanceLabel: String = "clear",
    val estimatedMeters: Float = 4.0f,
    val statusMessage: String = "Empty space ahead"
)

data class PageGuidance(
    val detected: Boolean = false,
    val cornersNormalized: List<Pair<Float, Float>> = emptyList(),
    val instruction: String = "Hold phone above the page",
    val isReadyToCapture: Boolean = false
)

data class OcrWordItem(
    val text: String,
    val normalizedBox: RectF,
    val lineIndex: Int
)

data class OcrLineItem(
    val index: Int,
    val text: String,
    val normalizedBox: RectF
)

data class CapturedBookPage(
    val fullText: String,
    val words: List<OcrWordItem>,
    val lines: List<OcrLineItem>,
    val imageWidth: Int,
    val imageHeight: Int
)
