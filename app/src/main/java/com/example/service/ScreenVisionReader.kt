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
    VISUAL_OBJECT("Visible item")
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

    val spokenText: String
        get() = buildString {
            append(label)
            if (source == VisionSource.OCR_TEXT && !label.contains("text", ignoreCase = true)) {
                append(", text in screen image")
            } else if (source == VisionSource.VISUAL_OBJECT && !label.contains("item", ignoreCase = true)) {
                append(", visible item")
            }
            if (positionHint.isNotBlank() && !label.contains(positionHint, ignoreCase = true)) {
                append(", ").append(positionHint)
            }
            if (totalCount > 0) {
                append(", ").append(index + 1).append(" of ").append(totalCount)
            }
        }
}

/**
 * Pure Kotlin merger & deduplicator combining accessibility tree stops,
 * OCR text boxes, and visual object detections so every element on any screen
 * (including unlabeled icons, canvas, games, emulators, and images with text)
 * becomes a focusable, tappable stop with exact coordinates.
 */
object ScreenVisionMerger {

    fun merge(
        treeBoxes: List<VisionBox>,
        ocrBoxes: List<VisionBox>,
        objectBoxes: List<VisionBox>,
        screenWidth: Int,
        screenHeight: Int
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
                    val transformed = LabelTransformer.resolveLabel(
                        LabelTransformer.ContextHint(
                            rawLabel = overlappingOcr.label,
                            bounds = LabelTransformer.BoundsBox(tree.left, tree.top, tree.right, tree.bottom),
                            screenBounds = screenBounds,
                            isInteractive = tree.isInteractive
                        )
                    )
                    transformed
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

        // 4. Sort visually top-to-bottom, left-to-right by row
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
 * On-device ML Kit OCR + visual object scanner for reading screens that lack
 * complete accessibility labels (unlabeled icons, tiny items, canvas, games, emulators, images).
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
        treeBoxes: List<VisionBox>
    ): List<ScreenVisionStop> {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val scaleX = screenWidth.toFloat() / bitmap.width.coerceAtLeast(1).toFloat()
        val scaleY = screenHeight.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()

        val ocrBoxes = detectOcrLines(inputImage, scaleX, scaleY)
        val objectBoxes = detectObjects(inputImage, scaleX, scaleY)

        return ScreenVisionMerger.merge(
            treeBoxes = treeBoxes,
            ocrBoxes = ocrBoxes,
            objectBoxes = objectBoxes,
            screenWidth = screenWidth,
            screenHeight = screenHeight
        )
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
