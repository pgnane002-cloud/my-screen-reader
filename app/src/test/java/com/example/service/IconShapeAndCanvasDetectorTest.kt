package com.example.service

import com.example.data.model.VerbositySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconShapeAndCanvasDetectorTest {

    private fun blankCanvas(w: Int = 36, h: Int = 36, bg: Float = 1f): FloatArray =
        FloatArray(w * h) { bg }

    private fun drawLine(buf: FloatArray, w: Int, h: Int, x0: Int, y0: Int, x1: Int, y1: Int, thick: Int = 2) {
        val steps = maxOf(kotlin.math.abs(x1 - x0), kotlin.math.abs(y1 - y0)).coerceAtLeast(1)
        for (i in 0..steps) {
            val x = x0 + (x1 - x0) * i / steps
            val y = y0 + (y1 - y0) * i / steps
            for (dy in -thick / 2..thick / 2) {
                for (dx in -thick / 2..thick / 2) {
                    val px = x + dx
                    val py = y + dy
                    if (px in 0 until w && py in 0 until h) {
                        buf[py * w + px] = 0f
                    }
                }
            }
        }
    }

    @Test
    fun iconShapeClassifier_recognizesCommonGeneralIconsByMeaning() {
        val size = 36

        // Three horizontal lines -> Menu
        val menu = blankCanvas(size, size)
        drawLine(menu, size, size, 6, 10, 30, 10, thick = 3)
        drawLine(menu, size, size, 6, 18, 30, 18, thick = 3)
        drawLine(menu, size, size, 6, 26, 30, 26, thick = 3)
        assertEquals("Menu", IconShapeClassifier.classifyLuma(menu, size, size))

        // Plus -> Add
        val plus = blankCanvas(size, size)
        drawLine(plus, size, size, 6, 18, 30, 18, thick = 3)
        drawLine(plus, size, size, 18, 6, 18, 30, thick = 3)
        assertEquals("Add", IconShapeClassifier.classifyLuma(plus, size, size))

        // X -> Close
        val close = blankCanvas(size, size)
        drawLine(close, size, size, 7, 7, 29, 29, thick = 3)
        drawLine(close, size, size, 29, 7, 7, 29, thick = 3)
        assertEquals("Close", IconShapeClassifier.classifyLuma(close, size, size))

        // Checkmark -> Done
        val tick = blankCanvas(size, size)
        drawLine(tick, size, size, 6, 20, 14, 28, thick = 3)
        drawLine(tick, size, size, 14, 28, 30, 8, thick = 3)
        assertEquals("Done", IconShapeClassifier.classifyLuma(tick, size, size))

        // Back arrow -> Back
        val back = blankCanvas(size, size)
        drawLine(back, size, size, 7, 18, 18, 7, thick = 3)
        drawLine(back, size, size, 7, 18, 18, 29, thick = 3)
        drawLine(back, size, size, 7, 18, 29, 18, thick = 3)
        assertEquals("Back", IconShapeClassifier.classifyLuma(back, size, size))

        // Blank image -> null (never invents meaning)
        val blank = blankCanvas(size, size)
        assertNull(IconShapeClassifier.classifyLuma(blank, size, size))
    }

    @Test
    fun canvasRegionDetector_detectsPianoKeysAndOverlaysOcrNoteNames() {
        val w = 70
        val h = 40
        val luma = FloatArray(w * h) { 1f }
        // Draw 7 uniform vertical key dividers across width 70 (keys of width 10)
        for (x in listOf(10, 20, 30, 40, 50, 60)) {
            for (y in 0 until h) {
                luma[y * w + x] = 0f
            }
        }
        val ocrNotes = listOf(
            VisionBox("C4", 20, 200, 80, 260, VisionSource.OCR_TEXT),
            VisionBox("D4", 120, 200, 180, 260, VisionSource.OCR_TEXT)
        )
        val regions = CanvasRegionDetector.detectFromLuma(
            luma = luma,
            sampleW = w,
            sampleH = h,
            offsetX = 0,
            offsetY = 0,
            screenW = 700,
            screenH = 400,
            ocrLabels = ocrNotes
        )
        assertEquals(7, regions.size)
        assertEquals("Key 1, C4", regions[0].label)
        assertEquals("Key 2, D4", regions[1].label)
        assertEquals("Key 5", regions[4].label)
    }

    @Test
    fun canvasRegionDetector_emptyCanvasFallsBackToNineZones() {
        val w = 60
        val h = 60
        val flat = FloatArray(w * h) { 0.8f }
        val regions = CanvasRegionDetector.detectFromLuma(flat, w, h, 0, 0, 900, 900)
        assertEquals(9, regions.size)
        assertTrue(regions.all { it.isGridFallback })
        assertEquals("Top left zone", regions.first().label)
        assertEquals("Center zone", regions[4].label)
        assertEquals("Bottom right zone", regions.last().label)
    }

    @Test
    fun screenCacheSignature_andReadInaccessibleDefault() {
        assertTrue(VerbositySettings().readInaccessibleScreens)
        val a = listOf(VisionBox("Home", 0, 0, 100, 100, VisionSource.TREE))
        val b = listOf(VisionBox("Settings", 0, 0, 100, 100, VisionSource.TREE))
        val sigA1 = ScreenVisionMerger.computeScreenSignature("com.app", "Main", a)
        val sigA2 = ScreenVisionMerger.computeScreenSignature("com.app", "Main", a)
        val sigB = ScreenVisionMerger.computeScreenSignature("com.app", "Main", b)
        assertEquals(sigA1, sigA2)
        assertNotEquals(sigA1, sigB)
    }
}
