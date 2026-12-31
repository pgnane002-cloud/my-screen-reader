package com.example.service

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure Kotlin geometric icon shape recognizer for Step B (unlabeled icons).
 * Works strictly on-device on a small grayscale luma buffer — zero internet, zero app names.
 *
 * Returns a MEANING (never a shape name):
 * - X shape -> "Close"
 * - Back arrow / left chevron -> "Back"
 * - Three horizontal lines -> "Menu"
 * - Magnifying glass -> "Search"
 * - Gear -> "Settings"
 * - Plus -> "Add"
 * - Tick / checkmark -> "Done"
 * - Speaker -> "Sound"
 *
 * Returns null if the icon is ambiguous or does not match a known general icon clearly.
 */
object IconShapeClassifier {

    /**
     * Converts ARGB pixels (width * height) into normalized grayscale luma in 0f..1f and classifies.
     */
    fun classifyArgb(pixels: IntArray, width: Int, height: Int): String? {
        if (width < 12 || height < 12 || pixels.size < width * height) return null
        val luma = FloatArray(width * height)
        for (i in 0 until width * height) {
            val c = pixels[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            luma[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        }
        return classifyLuma(luma, width, height)
    }

    /**
     * Classifies a grayscale luma grid (0f..1f) into a general icon meaning, or null if unclear.
     */
    fun classifyLuma(luma: FloatArray, width: Int, height: Int): String? {
        if (width < 12 || height < 12 || luma.size < width * height) return null

        // Estimate background luma from the 4 border edges (median-like trimmed mean).
        val borderSamples = mutableListOf<Float>()
        for (x in 0 until width) {
            borderSamples.add(luma[x])
            borderSamples.add(luma[(height - 1) * width + x])
        }
        for (y in 1 until height - 1) {
            borderSamples.add(luma[y * width])
            borderSamples.add(luma[y * width + (width - 1)])
        }
        borderSamples.sort()
        val bg = borderSamples[borderSamples.size / 2]

        // Compute foreground mask: pixels clearly differing from background.
        val fg = BooleanArray(width * height)
        var fgCount = 0
        var minX = width
        var minY = height
        var maxX = -1
        var maxY = -1
        val threshold = 0.22f
        for (y in 0 until height) {
            for (x in 0 until width) {
                val diff = abs(luma[y * width + x] - bg)
                if (diff >= threshold) {
                    fg[y * width + x] = true
                    fgCount++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                }
            }
        }

        val total = width * height
        if (fgCount < (total * 0.04f) || fgCount > (total * 0.65f)) return null
        if (maxX <= minX + 4 || maxY <= minY + 4) return null

        // Crop and normalize foreground mask into a 21x21 canonical square.
        val size = 21
        val bw = (maxX - minX + 1).coerceAtLeast(1)
        val bh = (maxY - minY + 1).coerceAtLeast(1)
        val aspect = bw.toFloat() / bh.toFloat()
        if (aspect > 3.2f || aspect < 0.3f) return null

        val norm = BooleanArray(size * size)
        var normCount = 0
        for (ny in 0 until size) {
            val sy = minY + ((ny + 0.5f) / size * bh).toInt().coerceIn(0, bh - 1)
            for (nx in 0 until size) {
                val sx = minX + ((nx + 0.5f) / size * bw).toInt().coerceIn(0, bw - 1)
                if (fg[sy * width + sx]) {
                    norm[ny * size + nx] = true
                    normCount++
                }
            }
        }
        if (normCount < 16) return null

        // 1. Three horizontal lines -> "Menu"
        if (isThreeHorizontalLines(norm, size)) return "Menu"

        // 2. Plus shape -> "Add"
        if (isPlusShape(norm, size)) return "Add"

        // 3. X shape -> "Close"
        if (isXShape(norm, size)) return "Close"

        // 4. Tick / checkmark -> "Done"
        if (isCheckmark(norm, size)) return "Done"

        // 5. Back arrow / left chevron -> "Back"
        if (isBackArrow(norm, size)) return "Back"

        // 6. Magnifying glass -> "Search"
        if (isMagnifyingGlass(norm, size)) return "Search"

        // 7. Speaker / sound -> "Sound"
        if (isSpeaker(norm, size)) return "Sound"

        // 8. Gear -> "Settings"
        if (isGear(norm, size)) return "Settings"

        return null
    }

    private fun densityInRect(norm: BooleanArray, size: Int, x0: Int, y0: Int, x1: Int, y1: Int): Float {
        var hit = 0
        var total = 0
        for (y in y0.coerceAtLeast(0)..y1.coerceAtMost(size - 1)) {
            for (x in x0.coerceAtLeast(0)..x1.coerceAtMost(size - 1)) {
                total++
                if (norm[y * size + x]) hit++
            }
        }
        return if (total == 0) 0f else hit.toFloat() / total.toFloat()
    }

    private fun isThreeHorizontalLines(norm: BooleanArray, size: Int): Boolean {
        val rowFill = FloatArray(size) { y ->
            var cnt = 0
            for (x in 2 until size - 2) if (norm[y * size + x]) cnt++
            cnt.toFloat() / (size - 4)
        }
        // Count horizontal dark bands separated by clear empty gaps.
        var bands = 0
        var inBand = false
        for (y in 0 until size) {
            if (!inBand && rowFill[y] >= 0.55f) {
                bands++
                inBand = true
            } else if (inBand && rowFill[y] <= 0.18f) {
                inBand = false
            }
        }
        val midColSpread = rowFill.count { it <= 0.18f }
        return bands == 3 && midColSpread >= 4
    }

    private fun isPlusShape(norm: BooleanArray, size: Int): Boolean {
        val mid = size / 2
        val hBar = densityInRect(norm, size, 1, mid - 2, size - 2, mid + 2)
        val vBar = densityInRect(norm, size, mid - 2, 1, mid + 2, size - 2)
        val corners = (
            densityInRect(norm, size, 0, 0, 5, 5) +
                densityInRect(norm, size, size - 6, 0, size - 1, 5) +
                densityInRect(norm, size, 0, size - 6, 5, size - 1) +
                densityInRect(norm, size, size - 6, size - 6, size - 1, size - 1)
            ) / 4f
        val diagHit = (0 until size).count { i ->
            val farFromCenter = abs(i - mid) >= 4
            farFromCenter && (norm[i * size + i] || norm[i * size + (size - 1 - i)])
        }
        return hBar >= 0.42f && vBar >= 0.42f && corners <= 0.10f && diagHit <= 3
    }

    private fun isXShape(norm: BooleanArray, size: Int): Boolean {
        val mid = size / 2
        var diag1 = 0
        var diag2 = 0
        var diagTotal = 0
        for (i in 1 until size - 1) {
            diagTotal++
            val hit1 = (max(0, i - 1)..min(size - 1, i + 1)).any { j -> norm[i * size + j] }
            val k = size - 1 - i
            val hit2 = (max(0, k - 1)..min(size - 1, k + 1)).any { j -> norm[i * size + j] }
            if (hit1) diag1++
            if (hit2) diag2++
        }
        val d1Ratio = diag1.toFloat() / diagTotal
        val d2Ratio = diag2.toFloat() / diagTotal
        val cardinals = (
            densityInRect(norm, size, mid - 2, 0, mid + 2, 4) +
                densityInRect(norm, size, mid - 2, size - 5, mid + 2, size - 1) +
                densityInRect(norm, size, 0, mid - 2, 4, mid + 2) +
                densityInRect(norm, size, size - 5, mid - 2, size - 1, mid + 2)
            ) / 4f
        return d1Ratio >= 0.72f && d2Ratio >= 0.72f && cardinals <= 0.12f && norm[mid * size + mid]
    }

    private fun isCheckmark(norm: BooleanArray, size: Int): Boolean {
        val topLeftEmpty = densityInRect(norm, size, 0, 0, 7, 7)
        val botRightEmpty = densityInRect(norm, size, size - 6, size - 6, size - 1, size - 1)
        val topRightHit = densityInRect(norm, size, size - 8, 0, size - 1, 9)
        val midLeftHit = densityInRect(norm, size, 0, 8, 8, size - 4)
        val botMidHit = densityInRect(norm, size, 4, size - 8, 12, size - 1)
        val upperHollow = densityInRect(norm, size, 4, 2, 10, 8)
        // Diagonal rising from bottom-mid-left vertex toward top-right tip
        var rising = 0
        for (t in 0..8) {
            val x = (7 + (t * 12) / 8).coerceIn(0, size - 1)
            val y = (18 - (t * 16) / 8).coerceIn(0, size - 1)
            if (densityInRect(norm, size, x - 1, y - 1, x + 1, y + 1) > 0f) rising++
        }
        return topLeftEmpty <= 0.08f &&
            botRightEmpty <= 0.08f &&
            topRightHit >= 0.15f &&
            midLeftHit >= 0.15f &&
            botMidHit >= 0.15f &&
            upperHollow <= 0.10f &&
            rising >= 7
    }

    private fun isBackArrow(norm: BooleanArray, size: Int): Boolean {
        val mid = size / 2
        val leftTip = densityInRect(norm, size, 0, mid - 3, 4, mid + 3)
        val leftUpperDiag = densityInRect(norm, size, 2, 2, 9, mid - 1)
        val leftLowerDiag = densityInRect(norm, size, 2, mid + 1, 9, size - 3)
        val rightMidBar = densityInRect(norm, size, 9, mid - 2, size - 1, mid + 2)
        val rightTopEmpty = densityInRect(norm, size, 12, 0, size - 1, mid - 4)
        val rightBotEmpty = densityInRect(norm, size, 12, mid + 4, size - 1, size - 1)
        return leftTip >= 0.35f &&
            leftUpperDiag >= 0.18f &&
            leftLowerDiag >= 0.18f &&
            rightMidBar >= 0.32f &&
            rightTopEmpty <= 0.08f &&
            rightBotEmpty <= 0.08f
    }

    private fun isMagnifyingGlass(norm: BooleanArray, size: Int): Boolean {
        // Circle/ring centered around (8,8) with hollow inside + diagonal handle toward bottom-right
        var ringHit = 0
        var ringTotal = 0
        var insideHit = 0
        var insideTotal = 0
        val cx = 7.5f
        val cy = 7.5f
        for (y in 0..15) {
            for (x in 0..15) {
                val dx = x - cx
                val dy = y - cy
                val d = sqrt(dx * dx + dy * dy)
                if (d in 4.6f..7.2f) {
                    ringTotal++
                    if (norm[y * size + x]) ringHit++
                } else if (d <= 3.0f) {
                    insideTotal++
                    if (norm[y * size + x]) insideHit++
                }
            }
        }
        val ringRatio = if (ringTotal == 0) 0f else ringHit.toFloat() / ringTotal
        val insideRatio = if (insideTotal == 0) 0f else insideHit.toFloat() / insideTotal
        val handle = densityInRect(norm, size, 13, 13, size - 1, size - 1)
        val topRightHandleEmpty = densityInRect(norm, size, 15, 0, size - 1, 8)
        val botLeftEmpty = densityInRect(norm, size, 0, 15, 8, size - 1)
        return ringRatio >= 0.55f &&
            insideRatio <= 0.15f &&
            handle >= 0.25f &&
            topRightHandleEmpty <= 0.10f &&
            botLeftEmpty <= 0.10f
    }

    private fun isSpeaker(norm: BooleanArray, size: Int): Boolean {
        // Left compact block + expanding cone + right side sound arc(s)
        val leftBody = densityInRect(norm, size, 0, 6, 4, 14)
        val cone = densityInRect(norm, size, 5, 3, 11, 17)
        val rightWaves = densityInRect(norm, size, 13, 3, size - 1, 17)
        val topLeftEmpty = densityInRect(norm, size, 0, 0, 4, 4)
        val botLeftEmpty = densityInRect(norm, size, 0, size - 5, 4, size - 1)
        val gapBetweenConeAndWave = densityInRect(norm, size, 11, 4, 12, 16)
        return leftBody >= 0.45f &&
            cone >= 0.30f &&
            rightWaves >= 0.15f &&
            topLeftEmpty <= 0.12f &&
            botLeftEmpty <= 0.12f &&
            gapBetweenConeAndWave <= 0.28f
    }

    private fun isGear(norm: BooleanArray, size: Int): Boolean {
        // Hollow center + solid ring + radial edge variance (teeth around outer radius)
        val cx = (size - 1) / 2f
        val cy = (size - 1) / 2f
        var centerHit = 0
        var centerTotal = 0
        var midRingHit = 0
        var midRingTotal = 0
        val angleSamples = 24
        val outerRadii = FloatArray(angleSamples)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val d = sqrt((x - cx) * (x - cx) + (y - cy) * (y - cy))
                if (d <= 2.6f) {
                    centerTotal++
                    if (norm[y * size + x]) centerHit++
                } else if (d in 4.2f..6.8f) {
                    midRingTotal++
                    if (norm[y * size + x]) midRingHit++
                }
            }
        }
        val centerRatio = if (centerTotal == 0) 0f else centerHit.toFloat() / centerTotal
        val midRingRatio = if (midRingTotal == 0) 0f else midRingHit.toFloat() / midRingTotal
        if (centerRatio > 0.22f || midRingRatio < 0.62f) return false

        // Measure outer radius at 24 evenly spaced angles to detect alternating gear teeth.
        for (a in 0 until angleSamples) {
            val theta = (a * 2.0 * Math.PI) / angleSamples
            var maxR = 0f
            for (r in 5..10) {
                val px = (cx + r * kotlin.math.cos(theta)).toInt().coerceIn(0, size - 1)
                val py = (cy + r * kotlin.math.sin(theta)).toInt().coerceIn(0, size - 1)
                if (norm[py * size + px]) maxR = r.toFloat()
            }
            outerRadii[a] = maxR
        }
        val meanR = outerRadii.average().toFloat()
        var peaks = 0
        for (a in 0 until angleSamples) {
            val prev = outerRadii[(a + angleSamples - 1) % angleSamples]
            val curr = outerRadii[a]
            val next = outerRadii[(a + 1) % angleSamples]
            if (curr >= prev && curr >= next && curr >= meanR + 0.35f) peaks++
        }
        val spread = (outerRadii.maxOrNull() ?: 0f) - (outerRadii.minOrNull() ?: 0f)
        return peaks in 4..10 && spread >= 1.5f
    }
}
