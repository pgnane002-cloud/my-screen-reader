package com.example.service

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class VisionSource(val spokenTag: String) {
    TREE(""),
    OCR_TEXT("Text in image"),
    VISUAL_OBJECT("Visible item"),
    CANVAS_REGION("Screen region"),
    GRID_ZONE("Screen zone")
}

data class VisionBox(
    val label: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val source: VisionSource,
    val isInteractive: Boolean = false,
    val roleName: String = ""
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val area: Long get() = width.toLong() * height.toLong()
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val isValid: Boolean get() = width >= 8 && height >= 8
}

data class ScreenVisionStop(
    val index: Int,
    val label: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val source: VisionSource,
    val positionHint: String,
    val totalCount: Int
) {
    val centerX: Float get() = ((left + right) / 2f).coerceAtLeast(1f)
    val centerY: Float get() = ((top + bottom) / 2f).coerceAtLeast(1f)

    fun containsPoint(x: Float, y: Float): Boolean =
        x >= left && x <= right && y >= top && y <= bottom

    val spokenText: String
        get() = buildString {
            append(label)
            if (source == VisionSource.OCR_TEXT && !label.contains("text", ignoreCase = true)) {
                append(", text in screen image")
            } else if (source == VisionSource.VISUAL_OBJECT && !label.contains("item", ignoreCase = true)) {
                append(", visible item")
            } else if (source == VisionSource.CANVAS_REGION &&
                !label.contains("key", ignoreCase = true) &&
                !label.contains("region", ignoreCase = true)
            ) {
                append(", region")
            }
            if (positionHint.isNotBlank() &&
                source != VisionSource.GRID_ZONE &&
                !label.contains(positionHint, ignoreCase = true)
            ) {
                append(", ").append(positionHint)
            }
            if (totalCount > 0) {
                append(", ").append(index + 1).append(" of ").append(totalCount)
            }
        }
}

/**
 * Pure Kotlin merger & deduplicator combining accessibility tree stops,
 * OCR text boxes, visual object detections, canvas regions, and grid zones
 * so every element on any screen becomes a focusable, tappable stop with exact coordinates.
 */
object ScreenVisionMerger {

    fun computeScreenSignature(
        packageName: String,
        windowTitle: String,
        treeBoxes: List<VisionBox>
    ): String {
        val sample = treeBoxes.take(24).joinToString(";") {
            "${it.label.trim().take(24)}@${it.left},${it.top},${it.right},${it.bottom}"
        }
        return "$packageName|$windowTitle|${treeBoxes.size}|${sample.hashCode()}"
    }

    fun merge(
        treeBoxes: List<VisionBox>,
        ocrBoxes: List<VisionBox>,
        objectBoxes: List<VisionBox>,
        screenWidth: Int,
        screenHeight: Int,
        extraCanvasBoxes: List<VisionBox> = emptyList()
    ): List<ScreenVisionStop> {
        val screenBounds = LabelTransformer.BoundsBox(
            0,
            0,
            screenWidth.coerceAtLeast(1),
            screenHeight.coerceAtLeast(1)
        )
        val merged = mutableListOf<VisionBox>()

        // 1. Seed with valid accessibility tree boxes, upgrading unknown labels with OCR if overlapping
        for (tree in treeBoxes.filter { it.isValid }) {
            val improvedLabel = if (isGenericOrUnknownLabel(tree.label)) {
                val overlappingOcr = ocrBoxes.firstOrNull {
                    it.isValid && !isGenericOrUnknownLabel(it.label) &&
                        (computeIoU(tree, it) >= 0.25f || containmentRatio(it, tree) >= 0.55f)
                }
                if (overlappingOcr != null) {
                    LabelTransformer.resolveLabel(
                        LabelTransformer.ContextHint(
                            rawLabel = overlappingOcr.label,
                            bounds = LabelTransformer.BoundsBox(tree.left, tree.top, tree.right, tree.bottom),
                            screenBounds = screenBounds,
                            isInteractive = tree.isInteractive
                        )
                    )
                } else {
                    tree.label
                }
            } else {
                tree.label
            }
            merged.add(tree.copy(label = improvedLabel))
        }

        // 2. Add unique OCR text boxes (images with text, canvas labels, games, emulator UI)
        for (ocr in ocrBoxes.filter { it.isValid && it.label.isNotBlank() }) {
            val normalizedText = ocr.label.trim().lowercase()
            if (normalizedText.isEmpty()) continue
            val alreadyRepresented = merged.any { existing ->
                val exNorm = existing.label.trim().lowercase()
                val sameText = exNorm == normalizedText || exNorm.contains(normalizedText)
                val overlaps = computeIoU(existing, ocr) >= 0.35f ||
                    (containmentRatio(ocr, existing) >= 0.65f && sameText)
                overlaps && !isGenericOrUnknownLabel(existing.label)
            }
            if (!alreadyRepresented) {
                val clean = LabelTransformer.resolveLabel(
                    LabelTransformer.ContextHint(
                        rawLabel = ocr.label,
                        bounds = LabelTransformer.BoundsBox(ocr.left, ocr.top, ocr.right, ocr.bottom),
                        screenBounds = screenBounds,
                        isInteractive = true
                    )
                )
                merged.add(ocr.copy(label = clean, source = VisionSource.OCR_TEXT, isInteractive = true))
            }
        }

        // 3. Add visual object boxes for unlabeled icons, shapes, game objects, tiny items
        val screenArea = (screenWidth.toLong().coerceAtLeast(1L) * screenHeight.toLong().coerceAtLeast(1L))
        for (obj in objectBoxes.filter { it.isValid }) {
            // Skip full-screen background bounding boxes
            if (obj.area > (screenArea * 0.78f)) continue
            val overlapsExisting = merged.any { existing ->
                computeIoU(existing, obj) >= 0.35f || containmentRatio(obj, existing) >= 0.70f
            }
            if (!overlapsExisting) {
                val corner = LabelTransformer.describeCorner(
                    LabelTransformer.BoundsBox(obj.left, obj.top, obj.right, obj.bottom),
                    screenBounds
                )
                val label = when {
                    obj.label.isNotBlank() && !isGenericOrUnknownLabel(obj.label) -> obj.label
                    corner.isNotBlank() -> "Visible item, $corner"
                    else -> "Visible item"
                }
                merged.add(obj.copy(label = label, source = VisionSource.VISUAL_OBJECT, isInteractive = true))
            }
        }

        // 4. Add Step C custom canvas regions or grid zones (piano keys, canvas buttons, game zones)
        for (region in extraCanvasBoxes.filter { it.isValid }) {
            merged.add(region)
        }

        // 5. Sort visually top-to-bottom, left-to-right by row
        val rowTolerance = (screenHeight * 0.045f).toInt().coerceIn(32, 96)
        val sorted = merged.sortedWith { a, b ->
            if (abs(a.centerY - b.centerY) <= rowTolerance) {
                a.left.compareTo(b.left)
            } else {
                a.top.compareTo(b.top)
            }
        }

        val total = sorted.size
        return sorted.mapIndexed { idx, box ->
            val corner = LabelTransformer.describeCorner(
                LabelTransformer.BoundsBox(box.left, box.top, box.right, box.bottom),
                screenBounds
            )
            ScreenVisionStop(
                index = idx,
                label = box.label.ifBlank {
                    if (corner.isNotBlank()) "Screen item, $corner" else "Screen item"
                },
                left = box.left,
                top = box.top,
                right = box.right,
                bottom = box.bottom,
                source = box.source,
                positionHint = corner,
                totalCount = total
            )
        }
    }

    fun isGenericOrUnknownLabel(label: String): Boolean {
        val lower = label.trim().lowercase()
        return lower.isEmpty() ||
            lower.startsWith("unknown button") ||
            lower.startsWith("unknown image") ||
            lower.startsWith("unknown item") ||
            lower.startsWith("unlabelled") ||
            lower.startsWith("unlabeled") ||
            lower.startsWith("screen item") ||
            lower == "image" ||
            lower == "button" ||
            lower == "item" ||
            lower == "object"
    }

    fun computeIoU(a: VisionBox, b: VisionBox): Float {
        val ix1 = max(a.left, b.left)
        val iy1 = max(a.top, b.top)
        val ix2 = min(a.right, b.right)
        val iy2 = min(a.bottom, b.bottom)
        val iw = (ix2 - ix1).coerceAtLeast(0)
        val ih = (iy2 - iy1).coerceAtLeast(0)
        val inter = iw.toLong() * ih.toLong()
        if (inter <= 0L) return 0f
        val union = (a.area + b.area - inter).coerceAtLeast(1L)
        return (inter.toFloat() / union.toFloat()).coerceIn(0f, 1f)
    }

    private fun containmentRatio(inner: VisionBox, outer: VisionBox): Float {
        if (inner.area <= 0L) return 0f
        val ix1 = max(inner.left, outer.left)
        val iy1 = max(inner.top, outer.top)
        val ix2 = min(inner.right, outer.right)
        val iy2 = min(inner.bottom, outer.bottom)
        val iw = (ix2 - ix1).coerceAtLeast(0)
        val ih = (iy2 - iy1).coerceAtLeast(0)
        val inter = iw.toLong() * ih.toLong()
        return (inter.toFloat() / inner.area.toFloat()).coerceIn(0f, 1f)
    }
}

/**
 * On-device ML Kit OCR + geometric icon classifier + custom canvas region detector
 * for reading screens that lack complete accessibility labels (strictly on-device, zero internet).
 */
class ScreenVisionReader {

    private val textRecognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private val objectDetector by lazy {
        ObjectDetection.getClient(
            ObjectDetectorOptions.Builder()
                .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
                .enableMultipleObjects()
                .enableClassification()
                .build()
        )
    }

    suspend fun scanBitmap(
        bitmap: Bitmap,
        screenWidth: Int,
        screenHeight: Int,
        treeBoxes: List<VisionBox>,
        largeInaccessibleRect: LabelTransformer.BoundsBox? = null
    ): List<ScreenVisionStop> {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val scaleX = screenWidth.toFloat() / bitmap.width.coerceAtLeast(1).toFloat()
        val scaleY = screenHeight.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()

        val ocrBoxes = detectOcrLines(inputImage, scaleX, scaleY)
        val objectBoxes = detectObjects(inputImage, scaleX, scaleY)

        // Step B: Try geometric icon shape detection on unlabeled interactive tree stops
        val shapeEnhancedTree = treeBoxes.map { box ->
            if (box.isInteractive && ScreenVisionMerger.isGenericOrUnknownLabel(box.label)) {
                val hasOcr = ocrBoxes.any { ocr ->
                    ocr.isValid && ScreenVisionMerger.computeIoU(box, ocr) >= 0.25f
                }
                if (!hasOcr) {
                    val guess = classifyIconInRegion(
                        bitmap = bitmap,
                        rectLeft = box.left,
                        rectTop = box.top,
                        rectRight = box.right,
                        rectBottom = box.bottom,
                        screenWidth = screenWidth,
                        screenHeight = screenHeight
                    )
                    if (!guess.isNullOrBlank()) box.copy(label = guess) else box
                } else {
                    box
                }
            } else {
                box
            }
        }

        // Step C: If screen has no useful accessibility children (or a huge custom canvas view),
        // run region detection (piano keys / edge-based rectangles) or 3x3 zone grid fallback.
        val canvasBoxes = if (largeInaccessibleRect != null || (treeBoxes.size <= 2 && ocrBoxes.isEmpty())) {
            val targetRect = largeInaccessibleRect ?: LabelTransformer.BoundsBox(0, 0, screenWidth, screenHeight)
            detectRegionsAsBoxes(
                bitmap = bitmap,
                target = targetRect,
                screenWidth = screenWidth,
                screenHeight = screenHeight,
                ocrBoxes = ocrBoxes
            )
        } else {
            emptyList()
        }

        return ScreenVisionMerger.merge(
            treeBoxes = shapeEnhancedTree,
            ocrBoxes = ocrBoxes,
            objectBoxes = objectBoxes,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            extraCanvasBoxes = canvasBoxes
        )
    }

    /**
     * Step A helper: runs on-device OCR on a cropped area of the screenshot for a single focused item/image.
     */
    suspend fun scanRegionForText(
        bitmap: Bitmap,
        rectLeft: Int,
        rectTop: Int,
        rectRight: Int,
        rectBottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): String {
        val cropped = cropSafely(bitmap, rectLeft, rectTop, rectRight, rectBottom, screenWidth, screenHeight)
            ?: return ""
        return try {
            val input = InputImage.fromBitmap(cropped, 0)
            val lines = detectOcrLines(input, 1f, 1f)
                .sortedWith(compareBy({ it.top }, { it.left }))
            lines.joinToString(" ") { it.label.trim() }.trim()
        } finally {
            if (cropped !== bitmap) runCatching { cropped.recycle() }
        }
    }

    /**
     * Step B helper: classifies a cropped icon region into a general meaning (Close, Back, Menu, etc.).
     */
    fun classifyIconInRegion(
        bitmap: Bitmap,
        rectLeft: Int,
        rectTop: Int,
        rectRight: Int,
        rectBottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): String? {
        val cropped = cropSafely(bitmap, rectLeft, rectTop, rectRight, rectBottom, screenWidth, screenHeight)
            ?: return null
        val targetSize = 36
        val scaled = try {
            if (cropped.width != targetSize || cropped.height != targetSize) {
                Bitmap.createScaledBitmap(cropped, targetSize, targetSize, true)
            } else {
                cropped
            }
        } catch (_: Throwable) {
            if (cropped !== bitmap) runCatching { cropped.recycle() }
            return null
        }
        return try {
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            IconShapeClassifier.classifyArgb(pixels, scaled.width, scaled.height)
        } finally {
            if (scaled !== cropped) runCatching { scaled.recycle() }
            if (cropped !== bitmap) runCatching { cropped.recycle() }
        }
    }

    /**
     * Step C helper: detects piano-like keys, rectangular sub-regions, or a 3x3 grid fallback
     * inside a large inaccessible canvas view.
     */
    fun detectRegionsAsBoxes(
        bitmap: Bitmap,
        target: LabelTransformer.BoundsBox,
        screenWidth: Int,
        screenHeight: Int,
        ocrBoxes: List<VisionBox>
    ): List<VisionBox> {
        val cropped = cropSafely(
            bitmap,
            target.left,
            target.top,
            target.right,
            target.bottom,
            screenWidth,
            screenHeight
        ) ?: return CanvasRegionDetector.buildGridFallback(
            target.left, target.top, target.width, target.height, ocrBoxes
        ).map {
            VisionBox(it.label, it.left, it.top, it.right, it.bottom, VisionSource.GRID_ZONE, true, "Zone")
        }

        val sampleW = 96
        val sampleH = (96f * cropped.height.coerceAtLeast(1) / cropped.width.coerceAtLeast(1))
            .toInt()
            .coerceIn(48, 160)
        val scaled = try {
            Bitmap.createScaledBitmap(cropped, sampleW, sampleH, true)
        } catch (_: Throwable) {
            if (cropped !== bitmap) runCatching { cropped.recycle() }
            return emptyList()
        }

        return try {
            val pixels = IntArray(scaled.width * scaled.height)
            scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
            CanvasRegionDetector.detectFromArgb(
                pixels = pixels,
                sampleW = scaled.width,
                sampleH = scaled.height,
                offsetX = target.left,
                offsetY = target.top,
                screenW = target.width,
                screenH = target.height,
                ocrLabels = ocrBoxes
            ).map { region ->
                VisionBox(
                    label = region.label,
                    left = region.left,
                    top = region.top,
                    right = region.right,
                    bottom = region.bottom,
                    source = if (region.isGridFallback) VisionSource.GRID_ZONE else VisionSource.CANVAS_REGION,
                    isInteractive = true,
                    roleName = if (region.isGridFallback) "Zone" else "Region"
                )
            }
        } finally {
            if (scaled !== cropped) runCatching { scaled.recycle() }
            if (cropped !== bitmap) runCatching { cropped.recycle() }
        }
    }

    private fun cropSafely(
        bitmap: Bitmap,
        rectLeft: Int,
        rectTop: Int,
        rectRight: Int,
        rectBottom: Int,
        screenWidth: Int,
        screenHeight: Int
    ): Bitmap? {
        if (bitmap.isRecycled || bitmap.width < 4 || bitmap.height < 4) return null
        val sx = bitmap.width.toFloat() / screenWidth.coerceAtLeast(1).toFloat()
        val sy = bitmap.height.toFloat() / screenHeight.coerceAtLeast(1).toFloat()
        val x0 = (rectLeft * sx).toInt().coerceIn(0, bitmap.width - 1)
        val y0 = (rectTop * sy).toInt().coerceIn(0, bitmap.height - 1)
        val x1 = (rectRight * sx).toInt().coerceIn(x0 + 1, bitmap.width)
        val y1 = (rectBottom * sy).toInt().coerceIn(y0 + 1, bitmap.height)
        val w = x1 - x0
        val h = y1 - y0
        if (w < 8 || h < 8) return null
        return runCatching { Bitmap.createBitmap(bitmap, x0, y0, w, h) }.getOrNull()
    }

    private suspend fun detectOcrLines(
        inputImage: InputImage,
        scaleX: Float,
        scaleY: Float
    ): List<VisionBox> = suspendCancellableCoroutine { cont ->
        runCatching {
            textRecognizer.process(inputImage)
                .addOnSuccessListener { result ->
                    val boxes = mutableListOf<VisionBox>()
                    for (block in result.textBlocks) {
                        for (line in block.lines) {
                            val rect = line.boundingBox ?: continue
                            val text = line.text.trim()
                            if (text.isEmpty()) continue
                            boxes.add(
                                VisionBox(
                                    label = text,
                                    left = (rect.left * scaleX).toInt(),
                                    top = (rect.top * scaleY).toInt(),
                                    right = (rect.right * scaleX).toInt(),
                                    bottom = (rect.bottom * scaleY).toInt(),
                                    source = VisionSource.OCR_TEXT,
                                    isInteractive = true
                                )
                            )
                        }
                    }
                    if (cont.isActive) cont.resume(boxes)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }.onFailure {
            if (cont.isActive) cont.resume(emptyList())
        }
    }

    private suspend fun detectObjects(
        inputImage: InputImage,
        scaleX: Float,
        scaleY: Float
    ): List<VisionBox> = suspendCancellableCoroutine { cont ->
        runCatching {
            objectDetector.process(inputImage)
                .addOnSuccessListener { objects ->
                    val boxes = objects.mapNotNull { obj ->
                        val rect = obj.boundingBox
                        val bestLabel = obj.labels
                            .sortedByDescending { it.confidence }
                            .firstOrNull { it.text.isNotBlank() && it.confidence >= 0.45f }
                            ?.text
                            ?.trim()
                            .orEmpty()
                        VisionBox(
                            label = bestLabel,
                            left = (rect.left * scaleX).toInt(),
                            top = (rect.top * scaleY).toInt(),
                            right = (rect.right * scaleX).toInt(),
                            bottom = (rect.bottom * scaleY).toInt(),
                            source = VisionSource.VISUAL_OBJECT,
                            isInteractive = true
                        ).takeIf { it.isValid }
                    }
                    if (cont.isActive) cont.resume(boxes)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(emptyList())
                }
        }.onFailure {
            if (cont.isActive) cont.resume(emptyList())
        }
    }
}
