package com.example.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenVisionMergerTest {

    @Test
    fun merge_upgradesUnknownTreeButtonWithOcrTextAndKeepsUniqueCanvasItems() {
        val tree = listOf(
            VisionBox("Unknown button, top right", 820, 50, 1020, 180, VisionSource.TREE, isInteractive = true),
            VisionBox("Play", 100, 400, 320, 520, VisionSource.TREE, isInteractive = true)
        )
        val ocr = listOf(
            VisionBox("X", 840, 60, 1000, 170, VisionSource.OCR_TEXT),
            VisionBox("Start Game", 300, 900, 780, 1040, VisionSource.OCR_TEXT)
        )
        val objects = listOf(
            // Duplicate of Play button (should be deduplicated)
            VisionBox("Button", 110, 405, 315, 515, VisionSource.VISUAL_OBJECT),
            // Unique unlabeled game icon on canvas
            VisionBox("", 420, 1400, 640, 1620, VisionSource.VISUAL_OBJECT),
            // Full-screen background box (should be skipped)
            VisionBox("Screen", 0, 0, 1080, 2300, VisionSource.VISUAL_OBJECT)
        )

        val merged = ScreenVisionMerger.merge(
            treeBoxes = tree,
            ocrBoxes = ocr,
            objectBoxes = objects,
            screenWidth = 1080,
            screenHeight = 2400
        )

        assertEquals(4, merged.size)
        // Top-most row: tree "Unknown button" upgraded via OCR "X" -> "Close"
        assertEquals("Close", merged[0].label)
        assertEquals(920f, merged[0].centerX, 1f)
        // Second: existing tree "Play"
        assertEquals("Play", merged[1].label)
        // Third: unique OCR text on canvas/image
        assertEquals("Start Game", merged[2].label)
        assertEquals(VisionSource.OCR_TEXT, merged[2].source)
        // Fourth: unique unlabeled visual icon keeps descriptive position & exact tap center
        assertTrue(merged[3].label.contains("Visible item"))
        assertEquals(530f, merged[3].centerX, 1f)
        assertEquals(1510f, merged[3].centerY, 1f)
    }

    @Test
    fun merge_neverProducesEmptyLabel() {
        val merged = ScreenVisionMerger.merge(
            treeBoxes = emptyList(),
            ocrBoxes = emptyList(),
            objectBoxes = listOf(VisionBox("", 800, 1950, 980, 2150, VisionSource.VISUAL_OBJECT)),
            screenWidth = 1080,
            screenHeight = 2400
        )
        assertEquals(1, merged.size)
        assertTrue(merged[0].label.contains("bottom right", ignoreCase = true))
        assertTrue(merged[0].spokenText.contains("1 of 1"))
    }
}
