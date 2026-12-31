package com.example.service

import kotlin.math.abs

/**
 * Pure Kotlin detector for custom canvas / drawing views with no separate accessibility items
 * (Step C: piano keyboards, button grids drawn on a single Canvas, emulators, games).
 *
 * Strategy:
 * 1. Check for repeated vertical/horizontal key bars (piano-like layouts) -> "Key 1", "Key 2", ...
 * 2. Otherwise detect distinct rectangular regions via strong edge/color-change projection splits.
 * 3. Overlay any OCR text found inside each region (for example, note name "C4" on a piano key).
 * 4. If nothing clear is detected, fall back to a 3x3 grid of zones so nothing on screen is silent.
 */
object CanvasRegionDetector {

    data class DetectedRegion(
        val label: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int,
        val isGridFallback: Boolean = false
    ) {
        val width: Int get() = (right - left).coerceAtLeast(0)
        val height: Int get() = (bottom - top).coerceAtLeast(0)
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
    }

    /**
     * Analyses an ARGB pixel buffer covering screen rect [offsetX, offsetY, offsetX + screenW, offsetY + screenH].
     */
    fun detectFromArgb(
        pixels: IntArray,
        sampleW: Int,
        sampleH: Int,
        offsetX: Int,
        offsetY: Int,
        screenW: Int,
        screenH: Int,
        ocrLabels: List<VisionBox> = emptyList()
    ): List<DetectedRegion> {
        if (sampleW < 16 || sampleH < 16 || pixels.size < sampleW * sampleH) {
            return buildGridFallback(offsetX, offsetY, screenW, screenH, ocrLabels)
        }
        val luma = FloatArray(sampleW * sampleH)
        for (i in 0 until sampleW * sampleH) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
        return detectFromLuma(luma, sampleW, sampleH, offsetX, offsetY, screenW, screenH, ocrLabels)
    }

    fun detectFromLuma(
        luma: FloatArray,
        sampleW: Int,
        sampleH: Int,
        offsetX: Int,
        offsetY: Int,
        screenW: Int,
        screenH: Int,
        ocrLabels: List<VisionBox> = emptyList()
    ): List<DetectedRegion> {
        if (sampleW < 16 || sampleH < 16 || luma.size < sampleW * sampleH || screenW < 40 || screenH < 40) {
            return buildGridFallback(offsetX, offsetY, screenW, screenH, ocrLabels)
        }
        val scaleX = screenW.toFloat() / sampleW.toFloat()
        val scaleY = screenH.toFloat() / sampleH.toFloat()

        // 1. Check for repeated vertical keys (e.g., piano keyboard strip inside canvas)
        val verticalKeys = detectVerticalKeys(luma, sampleW, sampleH, offsetX, offsetY, scaleX, scaleY, ocrLabels)
        if (verticalKeys.size >= 3) {
            return verticalKeys
        }

        // 2. General edge/color-change rectangular region segmentation (recursive X/Y projection cuts)
        val rawBoxes = segmentByEdges(luma, sampleW, sampleH, 0, 0, sampleW, sampleH, depth = 0)
        val filtered = rawBoxes.filter { box ->
            val bw = box.right - box.left
            val bh = box.bottom - box.top
            bw >= sampleW * 0.06f && bh >= sampleH * 0.06f &&
                (bw * bh) < (sampleW * sampleH * 0.85f)
        }

        if (filtered.size in 2..28) {
            val rowTol = (sampleH * 0.08f).coerceAtLeast(3f)
            val sorted = filtered.sortedWith { a, b ->
                val acy = (a.top + a.bottom) / 2f
                val bcy = (b.top + b.bottom) / 2f
                if (abs(acy - bcy) <= rowTol) a.left.compareTo(b.left) else a.top.compareTo(b.top)
            }
            return sorted.mapIndexed { idx, box ->
                val l = offsetX + (box.left * scaleX).toInt()
                val t = offsetY + (box.top * scaleY).toInt()
                val r = offsetX + (box.right * scaleX).toInt()
                val b = offsetY + (box.bottom * scaleY).toInt()
                val matchedOcr = findOcrInside(l, t, r, b, ocrLabels)
                DetectedRegion(
                    label = matchedOcr.ifBlank { "Region ${idx + 1}" },
                    left = l,
                    top = t,
                    right = r,
                    bottom = b,
                    isGridFallback = false
                )
            }
        }

        // 3. Fallback: divide area into a clear 3x3 grid so nothing on screen is silent or unreachable
        return buildGridFallback(offsetX, offsetY, screenW, screenH, ocrLabels)
    }

    /**
     * Detects repeated tall vertical keys (piano keyboard style) using vertical edge density
     * and alternating column brightness/transitions across the horizontal axis.
     */
    private fun detectVerticalKeys(
        luma: FloatArray,
        sampleW: Int,
        sampleH: Int,
        offsetX: Int,
        offsetY: Int,
        scaleX: Float,
        scaleY: Float,
        ocrLabels: List<VisionBox>
    ): List<DetectedRegion> {
        val colEdge = FloatArray(sampleW)
        for (x in 1 until sampleW) {
            var sum = 0f
            for (y in 0 until sampleH) {
                sum += abs(luma[y * sampleW + x] - luma[y * sampleW + (x - 1)])
            }
            colEdge[x] = sum / sampleH
        }
        val avgEdge = colEdge.average().toFloat()
        val threshold = maxOf(0.18f, avgEdge * 2.1f)

        // Find peaks corresponding to vertical key divider lines.
        val dividers = mutableListOf<Int>()
        dividers.add(0)
        val minKeyWidth = maxOf(3, sampleW / 24)
        var x = minKeyWidth
        while (x < sampleW - minKeyWidth) {
            if (colEdge[x] >= threshold && colEdge[x] >= colEdge[x - 1] && colEdge[x] >= colEdge[x + 1]) {
                val last = dividers.last()
                if (x - last >= minKeyWidth) {
                    dividers.add(x)
                    x += minKeyWidth - 1
                }
            }
            x++
        }
        dividers.add(sampleW)

        val keyCount = dividers.size - 1
        if (keyCount !in 4..20) return emptyList()

        // Confirm keys are roughly uniform in width (characteristic of piano keys / keypad rows)
        val widths = (0 until keyCount).map { dividers[it + 1] - dividers[it] }
        val medianW = widths.sorted()[widths.size / 2].coerceAtLeast(1)
        val uniformCount = widths.count { it.toFloat() in (medianW * 0.55f)..(medianW * 1.55f) }
        if (uniformCount < (keyCount * 0.7f)) return emptyList()

        return (0 until keyCount).map { idx ->
            val l = offsetX + (dividers[idx] * scaleX).toInt()
            val r = offsetX + (dividers[idx + 1] * scaleX).toInt()
            val t = offsetY
            val b = offsetY + (sampleH * scaleY).toInt()
            val matchedOcr = findOcrInside(l, t, r, b, ocrLabels)
            val keyLabel = if (matchedOcr.isNotBlank()) {
                "Key ${idx + 1}, $matchedOcr"
            } else {
                "Key ${idx + 1}"
            }
            DetectedRegion(
                label = keyLabel,
                left = l,
                top = t,
                right = r,
                bottom = b,
                isGridFallback = false
            )
        }
    }

    private data class PixelBox(val left: Int, val top: Int, val right: Int, val bottom: Int)

    private fun segmentByEdges(
        luma: FloatArray,
        sampleW: Int,
        sampleH: Int,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        depth: Int
    ): List<PixelBox> {
        val w = right - left
        val h = bottom - top
        if (depth >= 3 || w < 8 || h < 8) {
            return listOf(PixelBox(left, top, right, bottom))
        }

        // Compute horizontal (row-boundary) and vertical (column-boundary) edge strengths.
        val rowScores = FloatArray(h)
        for (y in top + 1 until bottom) {
            var diff = 0f
            for (x in left until right) {
                diff += abs(luma[y * sampleW + x] - luma[(y - 1) * sampleW + x])
            }
            rowScores[y - top] = diff / w
        }
        val colScores = FloatArray(w)
        for (x in left + 1 until right) {
            var diff = 0f
            for (y in top until bottom) {
                diff += abs(luma[y * sampleW + x] - luma[y * sampleW + (x - 1)])
            }
            colScores[x - left] = diff / h
        }

        val hCuts = findStrongCuts(rowScores, minGap = maxOf(4, h / 6), minStrength = 0.14f)
        val vCuts = findStrongCuts(colScores, minGap = maxOf(4, w / 6), minStrength = 0.14f)

        return when {
            hCuts.isNotEmpty() && (hCuts.size >= vCuts.size) -> {
                val bounds = listOf(0) + hCuts + listOf(h)
                bounds.zipWithNext().flatMap { (y0, y1) ->
                    segmentByEdges(luma, sampleW, sampleH, left, top + y0, right, top + y1, depth + 1)
                }
            }
            vCuts.isNotEmpty() -> {
                val bounds = listOf(0) + vCuts + listOf(w)
                bounds.zipWithNext().flatMap { (x0, x1) ->
                    segmentByEdges(luma, sampleW, sampleH, left + x0, top, left + x1, bottom, depth + 1)
                }
            }
            else -> listOf(PixelBox(left, top, right, bottom))
        }
    }

    private fun findStrongCuts(scores: FloatArray, minGap: Int, minStrength: Float): List<Int> {
        val cuts = mutableListOf<Int>()
        var i = minGap
        while (i < scores.size - minGap) {
            val s = scores[i]
            if (s >= minStrength && s >= scores[i - 1] && s >= scores[i + 1]) {
                if (cuts.isEmpty() || i - cuts.last() >= minGap) {
                    cuts.add(i)
                    i += minGap - 1
                }
            }
            i++
        }
        return cuts.take(5)
    }

    fun buildGridFallback(
        offsetX: Int,
        offsetY: Int,
        screenW: Int,
        screenH: Int,
        ocrLabels: List<VisionBox> = emptyList()
    ): List<DetectedRegion> {
        val rows = listOf("Top", "Middle", "Bottom")
        val cols = listOf("left", "center", "right")
        val cellW = (screenW / 3f).coerceAtLeast(1f)
        val cellH = (screenH / 3f).coerceAtLeast(1f)
        val out = mutableListOf<DetectedRegion>()
        for (r in 0..2) {
            for (c in 0..2) {
                val l = offsetX + (c * cellW).toInt()
                val t = offsetY + (r * cellH).toInt()
                val ri = offsetX + ((c + 1) * cellW).toInt()
                val bo = offsetY + ((r + 1) * cellH).toInt()
                val zoneName = if (r == 1 && c == 1) "Center zone" else "${rows[r]} ${cols[c]} zone"
                val matchedOcr = findOcrInside(l, t, ri, bo, ocrLabels)
                out.add(
                    DetectedRegion(
                        label = if (matchedOcr.isNotBlank()) "$matchedOcr ($zoneName)" else zoneName,
                        left = l,
                        top = t,
                        right = ri,
                        bottom = bo,
                        isGridFallback = true
                    )
                )
            }
        }
        return out
    }

    private fun findOcrInside(
        left: Int,
        top: Int,
        right: Int,
        bottom: Int,
        ocrLabels: List<VisionBox>
    ): String {
        val hits = ocrLabels.filter { box ->
            box.label.isNotBlank() && box.centerX in left..right && box.centerY in top..bottom
        }.sortedWith(compareBy({ it.top }, { it.left }))
        return hits.joinToString(" ") { it.label.trim() }.trim()
    }
}
