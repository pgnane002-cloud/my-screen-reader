package com.example.camera

import android.graphics.RectF
import com.example.data.model.DetectedObjectItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ObstacleAnalysisEngineTest {

    @Test
    fun emptySpace_returnsQuietClearGuidance() {
        val guidance = ObstacleAnalysisEngine.buildGuidance(
            items = emptyList(),
            leftLum = ZoneLuminance(mean = 110f, flatness = 0.45f, edgeDensity = 0.04f),
            centerLum = ZoneLuminance(mean = 115f, flatness = 0.48f, edgeDensity = 0.05f),
            rightLum = ZoneLuminance(mean = 108f, flatness = 0.42f, edgeDensity = 0.04f)
        )
        assertTrue(guidance.isEmptySpaceAhead)
        assertFalse(guidance.isWallAhead)
        assertEquals("Empty space ahead", guidance.statusMessage)

        val cue = ObstacleAnalysisEngine.computeFeedbackCue(guidance)
        assertEquals(ObstacleSurfaceKind.EMPTY_SPACE, cue.surfaceKind)
        assertFalse(cue.shouldPlay)
    }

    @Test
    fun wallAhead_detectedEvenWhenObjectExistsOnRight() {
        val sideObject = DetectedObjectItem(
            id = 1,
            label = "Chair",
            confidence = 0.9f,
            normalizedBox = RectF(0.75f, 0.3f, 0.95f, 0.8f),
            estimatedProximity = 0.40f
        )
        val guidance = ObstacleAnalysisEngine.buildGuidance(
            items = listOf(sideObject),
            leftLum = ZoneLuminance(mean = 120f, flatness = 0.50f, edgeDensity = 0.05f),
            centerLum = ZoneLuminance(mean = 140f, flatness = 0.93f, edgeDensity = 0.02f),
            rightLum = ZoneLuminance(mean = 95f, flatness = 0.40f, edgeDensity = 0.12f)
        )
        assertTrue(guidance.isWallAhead)
        assertFalse(guidance.isEmptySpaceAhead)
        assertEquals("Wall", guidance.centerLabel)
        assertEquals("ahead", guidance.directionLabel)
        assertTrue(guidance.statusMessage.contains("Wall ahead"))
        assertTrue(guidance.statusMessage.contains("meters"))

        val cue = ObstacleAnalysisEngine.computeFeedbackCue(guidance)
        assertTrue(cue.shouldPlay)
        assertEquals(ObstacleSurfaceKind.WALL, cue.surfaceKind)
        assertEquals(0f, cue.pan, 0.01f)
        assertTrue(cue.frequencyHz <= 230f)
        assertEquals(4, cue.vibrationPattern.size)
    }

    @Test
    fun objectEdge_producesDistinctHighCrispCue() {
        val guidance = ObstacleAnalysisEngine.buildGuidance(
            items = emptyList(),
            leftLum = ZoneLuminance(mean = 110f, flatness = 0.45f, edgeDensity = 0.28f),
            centerLum = ZoneLuminance(mean = 112f, flatness = 0.50f, edgeDensity = 0.03f),
            rightLum = ZoneLuminance(mean = 110f, flatness = 0.48f, edgeDensity = 0.03f)
        )
        assertEquals("Object edge", guidance.leftLabel)
        assertEquals("left", guidance.directionLabel)

        val cue = ObstacleAnalysisEngine.computeFeedbackCue(guidance)
        assertTrue(cue.shouldPlay)
        assertEquals(ObstacleSurfaceKind.OBJECT_EDGE, cue.surfaceKind)
        assertEquals(-1f, cue.pan, 0.01f)
        assertTrue(cue.frequencyHz >= 500f)
        assertTrue(cue.durationMs <= 60)
    }

    @Test
    fun distanceInterval_isFasterWhenObjectIsCloser() {
        val nearObj = DetectedObjectItem(
            id = 1,
            label = "Door",
            confidence = 0.9f,
            normalizedBox = RectF(0.30f, 0.1f, 0.70f, 0.9f),
            estimatedProximity = 0.85f
        )
        val farObj = DetectedObjectItem(
            id = 2,
            label = "Door",
            confidence = 0.9f,
            normalizedBox = RectF(0.40f, 0.3f, 0.60f, 0.6f),
            estimatedProximity = 0.35f
        )
        val nearGuidance = ObstacleAnalysisEngine.buildGuidance(listOf(nearObj), null, null, null)
        val farGuidance = ObstacleAnalysisEngine.buildGuidance(listOf(farObj), null, null, null)

        assertTrue(nearGuidance.estimatedMeters < farGuidance.estimatedMeters)
        val nearCue = ObstacleAnalysisEngine.computeFeedbackCue(nearGuidance)
        val farCue = ObstacleAnalysisEngine.computeFeedbackCue(farGuidance)
        assertTrue(nearCue.intervalMs < farCue.intervalMs)
    }

    @Test
    fun describeZoneForTouch_reportsCorrectZoneContent() {
        val guidance = ObstacleAnalysisEngine.buildGuidance(
            items = listOf(
                DetectedObjectItem(
                    id = 1,
                    label = "Table",
                    confidence = 0.85f,
                    normalizedBox = RectF(0.70f, 0.4f, 0.96f, 0.85f),
                    estimatedProximity = 0.62f
                )
            ),
            leftLum = null,
            centerLum = null,
            rightLum = null
        )
        assertEquals("Left: empty space", ObstacleAnalysisEngine.describeZoneForTouch(guidance, 0.15f))
        assertEquals("Ahead: empty space", ObstacleAnalysisEngine.describeZoneForTouch(guidance, 0.50f))
        val rightText = ObstacleAnalysisEngine.describeZoneForTouch(guidance, 0.85f)
        assertTrue(rightText.startsWith("Right: Table"))
        assertTrue(rightText.contains("meters"))
    }
}
