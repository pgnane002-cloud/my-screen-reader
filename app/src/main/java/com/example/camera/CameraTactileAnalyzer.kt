package com.example.camera

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.example.data.model.CameraExploreMode
import com.example.data.model.CapturedBookPage
import com.example.data.model.DetectedObjectItem
import com.example.data.model.OcrLineItem
import com.example.data.model.OcrWordItem
import com.example.data.model.ObstacleGuidance
import com.example.data.model.PageGuidance
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.label.ImageLabeling
import com.google.mlkit.vision.label.defaults.ImageLabelerOptions
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * On-device ML Kit analyzer for:
 * 1) Tactile Object Exploration (Object Detection + Image Labeling)
 * 2) Walking Obstacle Guidance (Left/Center/Right zones + box proximity + low-overhead wall contrast)
 * 3) Book Reading Mode (Page edge/corner guidance + ML Kit Text Recognition OCR with word bounding boxes)
 */
class CameraTactileAnalyzer(
    private val modeProvider: () -> CameraExploreMode,
    private val onObjectsDetected: (List<DetectedObjectItem>, String) -> Unit,
    private val onObstacleGuidance: (ObstacleGuidance) -> Unit,
    private val onPageGuidance: (PageGuidance) -> Unit
) : ImageAnalysis.Analyzer {

    private val isBusy = AtomicBoolean(false)
    private var frameCounter = 0
    @Volatile private var lastSceneLabel = ""

    private val objectDetector = ObjectDetection.getClient(
        ObjectDetectorOptions.Builder()
            .setDetectorMode(ObjectDetectorOptions.STREAM_MODE)
            .enableMultipleObjects()
            .enableClassification()
            .build()
    )

    private val imageLabeler = ImageLabeling.getClient(
        ImageLabelerOptions.Builder()
            .setConfidenceThreshold(0.55f)
            .build()
    )

    private val textRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null || !isBusy.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }

        frameCounter++
        val mode = modeProvider()
        val rotation = imageProxy.imageInfo.rotationDegrees
        val rotatedW = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
        val rotatedH = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height

        // Fast Y-plane sample for Book page framing and wall closeness estimate
        val yMetrics = if (mode == CameraExploreMode.BOOK_READER || mode == CameraExploreMode.OBSTACLE_GUIDE) {
            sampleLuminanceRegions(imageProxy.planes[0].buffer, imageProxy.width, imageProxy.height, imageProxy.planes[0].rowStride)
        } else null

        if (mode == CameraExploreMode.BOOK_READER) {
            if (yMetrics != null) {
                onPageGuidance(estimatePageGuidance(yMetrics))
            }
            isBusy.set(false)
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromMediaImage(mediaImage, rotation)

        // Refresh global scene label every 8 frames to keep analysis silky smooth
        if (frameCounter % 8 == 1) {
            imageLabeler.process(inputImage)
                .addOnSuccessListener { labels ->
                    lastSceneLabel = labels.maxByOrNull { it.confidence }?.text.orEmpty()
                }
        }

        objectDetector.process(inputImage)
            .addOnSuccessListener { objects ->
                val items = objects.mapIndexed { idx, obj ->
                    val b = obj.boundingBox
                    val norm = RectF(
                        (b.left.toFloat() / rotatedW).coerceIn(0f, 1f),
                        (b.top.toFloat() / rotatedH).coerceIn(0f, 1f),
                        (b.right.toFloat() / rotatedW).coerceIn(0f, 1f),
                        (b.bottom.toFloat() / rotatedH).coerceIn(0f, 1f)
                    )
                    val areaRatio = (norm.width() * norm.height()).coerceIn(0f, 1f)
                    val proximity = sqrt(areaRatio.toDouble()).toFloat().coerceIn(0.08f, 1f)
                    val rawLabel = obj.labels.maxByOrNull { it.confidence }?.text
                    val finalLabel = when {
                        !rawLabel.isNullOrBlank() && rawLabel != "Unknown" -> rawLabel
                        lastSceneLabel.isNotBlank() -> lastSceneLabel
                        else -> "Object ${idx + 1}"
                    }
                    DetectedObjectItem(
                        id = obj.trackingId ?: idx,
                        label = finalLabel,
                        confidence = obj.labels.maxByOrNull { it.confidence }?.confidence ?: 0.7f,
                        normalizedBox = norm,
                        estimatedProximity = proximity
                    )
                }

                onObjectsDetected(items, lastSceneLabel)

                if (mode == CameraExploreMode.OBSTACLE_GUIDE) {
                    onObstacleGuidance(buildObstacleGuidance(items, yMetrics))
                }
            }
            .addOnCompleteListener {
                isBusy.set(false)
                imageProxy.close()
            }
    }

    private fun buildObstacleGuidance(
        items: List<DetectedObjectItem>,
        yMetrics: LuminanceMetrics?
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
            if (cx in 0.30f..0.70f && item.estimatedProximity > centerMax) {
                centerMax = item.estimatedProximity
                centerLabel = item.label
            }
            if (cx > 0.62f && item.estimatedProximity > rightMax) {
                rightMax = item.estimatedProximity
                rightLabel = item.label
            }
        }

        // Low-texture uniform wall detection fallback (smooth bright/dark blob very close)
        if (yMetrics != null && items.isEmpty()) {
            if (yMetrics.centerFlatness > 0.90f && yMetrics.centerEdgeDensity < 0.08f) {
                centerMax = maxOf(centerMax, 0.58f)
                centerLabel = "Wall or flat surface"
            }
        }

        val status = when {
            centerMax >= 0.48f -> "Obstacle ahead: ${centerLabel.ifBlank { "Object" }}"
            leftMax >= 0.35f && rightMax >= 0.35f -> "Objects on both sides"
            leftMax >= 0.30f -> "Obstacle on left: ${leftLabel.ifBlank { "Object" }}"
            rightMax >= 0.30f -> "Obstacle on right: ${rightLabel.ifBlank { "Object" }}"
            else -> "Path appears clear"
        }

        return ObstacleGuidance(
            leftProximity = leftMax,
            centerProximity = centerMax,
            rightProximity = rightMax,
            leftLabel = leftLabel,
            centerLabel = centerLabel,
            rightLabel = rightLabel,
            statusMessage = status
        )
    }

    private data class LuminanceMetrics(
        val leftMean: Float,
        val rightMean: Float,
        val topMean: Float,
        val bottomMean: Float,
        val centerMean: Float,
        val centerFlatness: Float,
        val centerEdgeDensity: Float
    )

    private fun sampleLuminanceRegions(
        buffer: ByteBuffer,
        width: Int,
        height: Int,
        rowStride: Int
    ): LuminanceMetrics {
        val dup = buffer.duplicate()
        fun sampleRect(x0: Int, y0: Int, x1: Int, y1: Int): Triple<Float, Float, Float> {
            var sum = 0.0
            var sumSq = 0.0
            var edgeCount = 0
            var count = 0
            val stepX = ((x1 - x0) / 14).coerceAtLeast(1)
            val stepY = ((y1 - y0) / 14).coerceAtLeast(1)
            for (y in y0 until y1 step stepY) {
                var prev = -1
                for (x in x0 until x1 step stepX) {
                    val idx = y * rowStride + x
                    if (idx < dup.limit()) {
                        val lum = (dup.get(idx).toInt() and 0xFF)
                        sum += lum
                        sumSq += lum * lum
                        if (prev >= 0 && abs(lum - prev) > 28) edgeCount++
                        prev = lum
                        count++
                    }
                }
            }
            if (count == 0) return Triple(0f, 0f, 0f)
            val mean = (sum / count).toFloat()
            val variance = ((sumSq / count) - (mean * mean)).coerceAtLeast(0.0)
            val std = sqrt(variance).toFloat() / 255f
            val flatness = (1f - std * 2.2f).coerceIn(0f, 1f)
            val edgeDensity = (edgeCount.toFloat() / count).coerceIn(0f, 1f)
            return Triple(mean / 255f, flatness, edgeDensity)
        }

        val left = sampleRect(0, height / 4, width / 5, height * 3 / 4)
        val right = sampleRect(width * 4 / 5, height / 4, width - 1, height * 3 / 4)
        val top = sampleRect(width / 4, 0, width * 3 / 4, height / 5)
        val bottom = sampleRect(width / 4, height * 4 / 5, width * 3 / 4, height - 1)
        val center = sampleRect(width / 4, height / 4, width * 3 / 4, height * 3 / 4)

        return LuminanceMetrics(
            leftMean = left.first,
            rightMean = right.first,
            topMean = top.first,
            bottomMean = bottom.first,
            centerMean = center.first,
            centerFlatness = center.second,
            centerEdgeDensity = center.third
        )
    }

    private fun estimatePageGuidance(m: LuminanceMetrics): PageGuidance {
        val contrastVsEdges = m.centerMean - minOf(m.leftMean, m.rightMean, m.topMean, m.bottomMean)
        val hasBrightPage = m.centerMean > 0.42f && contrastVsEdges > 0.08f
        if (!hasBrightPage) {
            return PageGuidance(
                detected = false,
                cornersNormalized = emptyList(),
                instruction = "Point camera straight down at the printed page",
                isReadyToCapture = false
            )
        }

        val instruction = when {
            m.leftMean > m.rightMean + 0.14f -> "Move right"
            m.rightMean > m.leftMean + 0.14f -> "Move left"
            m.topMean > m.bottomMean + 0.14f -> "Move down"
            m.bottomMean > m.topMean + 0.14f -> "Move up"
            else -> "Page fully visible. Tap Capture Page."
        }
        val ready = instruction.startsWith("Page fully visible")
        val corners = listOf(
            0.12f to 0.12f,
            0.88f to 0.12f,
            0.88f to 0.88f,
            0.12f to 0.88f
        )
        return PageGuidance(
            detected = true,
            cornersNormalized = corners,
            instruction = instruction,
            isReadyToCapture = ready
        )
    }

    fun recognizeBookPage(
        bitmap: Bitmap,
        onResult: (CapturedBookPage) -> Unit,
        onError: (String) -> Unit
    ) {
        val input = InputImage.fromBitmap(bitmap, 0)
        textRecognizer.process(input)
            .addOnSuccessListener { visionText ->
                val w = bitmap.width.coerceAtLeast(1).toFloat()
                val h = bitmap.height.coerceAtLeast(1).toFloat()
                val words = mutableListOf<OcrWordItem>()
                val lines = mutableListOf<OcrLineItem>()
                var lineIdx = 0

                visionText.textBlocks.forEach { block ->
                    block.lines.forEach { line ->
                        val lb = line.boundingBox
                        if (lb != null) {
                            lines.add(
                                OcrLineItem(
                                    index = lineIdx,
                                    text = line.text,
                                    normalizedBox = RectF(
                                        (lb.left / w).coerceIn(0f, 1f),
                                        (lb.top / h).coerceIn(0f, 1f),
                                        (lb.right / w).coerceIn(0f, 1f),
                                        (lb.bottom / h).coerceIn(0f, 1f)
                                    )
                                )
                            )
                        }
                        line.elements.forEach { element ->
                            val eb = element.boundingBox
                            if (eb != null) {
                                words.add(
                                    OcrWordItem(
                                        text = element.text,
                                        normalizedBox = RectF(
                                            (eb.left / w).coerceIn(0f, 1f),
                                            (eb.top / h).coerceIn(0f, 1f),
                                            (eb.right / w).coerceIn(0f, 1f),
                                            (eb.bottom / h).coerceIn(0f, 1f)
                                        ),
                                        lineIndex = lineIdx
                                    )
                                )
                            }
                        }
                        lineIdx++
                    }
                }

                onResult(
                    CapturedBookPage(
                        fullText = visionText.text.trim(),
                        words = words,
                        lines = lines,
                        imageWidth = bitmap.width,
                        imageHeight = bitmap.height
                    )
                )
            }
            .addOnFailureListener { e ->
                onError(e.message ?: "Could not read text on the page.")
            }
    }

    fun close() {
        objectDetector.close()
        imageLabeler.close()
        textRecognizer.close()
    }
}
