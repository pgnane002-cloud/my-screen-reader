package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.camera.CameraTactileAnalyzer
import com.example.camera.ObstacleAnalysisEngine
import com.example.data.model.CameraExploreMode
import com.example.data.model.CapturedBookPage
import com.example.data.model.DetectedObjectItem
import com.example.data.model.ObstacleGuidance
import com.example.data.model.PageGuidance
import com.example.ui.MainViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot

@Composable
fun CameraTactileScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activeMode by viewModel.activeCameraMode.collectAsStateWithLifecycle()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) {
            viewModel.speak("Camera ready. Drag your finger on the screen to feel objects.")
        } else {
            viewModel.speak("Camera permission was denied.")
        }
    }

    // Live ML Kit results
    var detectedObjects by remember { mutableStateOf<List<DetectedObjectItem>>(emptyList()) }
    var sceneLabel by remember { mutableStateOf("") }
    var obstacleGuidance by remember { mutableStateOf(ObstacleGuidance()) }
    var pageGuidance by remember { mutableStateOf(PageGuidance()) }
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var capturedPage by remember { mutableStateOf<CapturedBookPage?>(null) }
    var touchedStatus by remember { mutableStateOf("Drag finger on screen to feel") }
    var lastSpokenWord by remember { mutableStateOf("") }
    var lastSpokenObject by remember { mutableStateOf("") }
    var lastSpokenGuide by remember { mutableStateOf("") }
    var lastGuideSpokenAtMs by remember { mutableStateOf(0L) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
    var overlaySize by remember { mutableStateOf(IntSize(1, 1)) }
    var fingerPoint by remember { mutableStateOf<Offset?>(null) }

    val analyzerExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember {
        CameraTactileAnalyzer(
            modeProvider = { viewModel.activeCameraMode.value },
            onObjectsDetected = { items, label ->
                detectedObjects = items
                sceneLabel = label
            },
            onObstacleGuidance = { guidance ->
                obstacleGuidance = guidance
            },
            onPageGuidance = { guidance ->
                pageGuidance = guidance
            }
        )
    }

    // Stop tones cleanly when leaving screen or switching modes
    LaunchedEffect(activeMode) {
        viewModel.hapticAudioEngine.stopAll()
        if (activeMode != CameraExploreMode.BOOK_READER) {
            capturedBitmap = null
            capturedPage = null
        }
        val intro = when (activeMode) {
            CameraExploreMode.TACTILE_OBJECTS -> "Feel Objects mode. Drag your finger across the camera image."
            CameraExploreMode.OBSTACLE_GUIDE -> "Walking Obstacle Guide started. Keep phone facing forward."
            CameraExploreMode.BOOK_READER -> "Book Reading mode. Hold phone above a printed page."
        }
        touchedStatus = intro
        viewModel.speak(intro)
    }

    // Trigger stereo obstacle beeps & vibration (distance, direction, wall, edge, empty space)
    LaunchedEffect(activeMode, obstacleGuidance) {
        if (activeMode == CameraExploreMode.OBSTACLE_GUIDE && hasCameraPermission) {
            viewModel.hapticAudioEngine.updateObstacleFeedback(obstacleGuidance)
            val now = System.currentTimeMillis()
            if (obstacleGuidance.statusMessage != lastSpokenGuide &&
                !obstacleGuidance.statusMessage.startsWith("Empty space") &&
                now - lastGuideSpokenAtMs > 2600L
            ) {
                lastSpokenGuide = obstacleGuidance.statusMessage
                lastGuideSpokenAtMs = now
                viewModel.speak(obstacleGuidance.statusMessage)
            }
        }
    }

    // Speak page framing guidance periodically in Book Mode
    LaunchedEffect(activeMode, pageGuidance, capturedPage) {
        if (activeMode == CameraExploreMode.BOOK_READER && capturedPage == null && hasCameraPermission) {
            val now = System.currentTimeMillis()
            if (pageGuidance.instruction != lastSpokenGuide && now - lastGuideSpokenAtMs > 2400L) {
                lastSpokenGuide = pageGuidance.instruction
                lastGuideSpokenAtMs = now
                viewModel.speak(pageGuidance.instruction)
            }
        }
    }

    // Bypass Explore-by-Touch & double-tap-to-activate so one finger stays raw one finger
    DisposableEffect(lifecycleOwner) {
        viewModel.enterPracticeMode("camera_tactile")
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.enterPracticeMode("camera_tactile")
                Lifecycle.Event.ON_PAUSE -> {
                    viewModel.exitPracticeMode("camera_tactile")
                    viewModel.hapticAudioEngine.stopAll()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.exitPracticeMode("camera_tactile")
            viewModel.hapticAudioEngine.stopAll()
            analyzer.close()
            analyzerExecutor.shutdown()
        }
    }

    if (!hasCameraPermission) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(56.dp)
                    )
                    Text(
                        text = "Camera Needed for Tactile Mode",
                        style = MaterialTheme.typography.headlineMedium,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "MyScreenReader uses your camera on this phone (no photos uploaded) to help you feel objects, avoid obstacles while walking, and read printed books.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("camera_grant_permission_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Allow Camera")
                    }
                }
            }
        }
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Live CameraX preview OR Captured Book Bitmap
        val frozenBmp = capturedBitmap
        if (frozenBmp != null && activeMode == CameraExploreMode.BOOK_READER) {
            Image(
                bitmap = frozenBmp.asImageBitmap(),
                contentDescription = "Captured book page. Drag finger across page to hear words.",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds
            )
        } else {
            AndroidView(
                factory = { ctx ->
                    val pv = PreviewView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    previewViewRef = pv
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener({
                        val provider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(pv.surfaceProvider)
                        }
                        val imageAnalysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { it.setAnalyzer(analyzerExecutor, analyzer) }
                        runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                imageAnalysis
                            )
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    pv
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. Full-screen tactile touch layer + visual bounding overlay
        val amber = MaterialTheme.colorScheme.primary
        val teal = MaterialTheme.colorScheme.secondary
        val coral = MaterialTheme.colorScheme.tertiary

        val latestDetectedObjects by rememberUpdatedState(detectedObjects)
        val latestCapturedPage by rememberUpdatedState(capturedPage)
        val latestPageGuidance by rememberUpdatedState(pageGuidance)
        val latestObstacleGuidance by rememberUpdatedState(obstacleGuidance)
        val latestOverlaySize by rememberUpdatedState(overlaySize)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { overlaySize = it }
                .pointerInput(activeMode) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitPointerEvent()
                            val first = down.changes.firstOrNull { it.pressed } ?: continue
                            val activePointerId = first.id
                            val startPos = first.position
                            var currentPos = startPos
                            var maxTravelPx = 0f
                            var hoveredObject: DetectedObjectItem? = null
                            var prevObjectId: Int? = null
                            var hoveredWord = ""
                            var lastZoneMsg = ""

                            while (true) {
                                fingerPoint = currentPos
                                val currentSize = latestOverlaySize
                                val nx = (currentPos.x / currentSize.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val ny = (currentPos.y / currentSize.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val pan = (nx * 2f - 1f).coerceIn(-1f, 1f)

                                when (activeMode) {
                                    CameraExploreMode.TACTILE_OBJECTS -> {
                                        val hit = latestDetectedObjects.firstOrNull { item ->
                                            item.normalizedBox.contains(nx, ny)
                                        }
                                        val hitId = hit?.id
                                        if (hit != null) {
                                            hoveredObject = hit
                                            val pitch = viewModel.hapticAudioEngine.pitchForObjectLabel(hit.label) +
                                                (hit.estimatedProximity * 90f)
                                            viewModel.hapticAudioEngine.startOrUpdateContinuousTone(pitch, pan)
                                            if (hitId != prevObjectId) {
                                                // Crossed an object edge! Give crisp tactile + audio edge cue
                                                viewModel.hapticAudioEngine.vibrateObjectEdgeCrossing(pan)
                                                val side = when {
                                                    nx < 0.34f -> "left"
                                                    nx > 0.66f -> "right"
                                                    else -> "center"
                                                }
                                                val dist = ObstacleAnalysisEngine.describeDistance(hit.estimatedProximity)
                                                touchedStatus = "${hit.label} ($side, $dist)"
                                                lastSpokenObject = hit.label
                                                viewModel.speak("${hit.label}, $side, $dist")
                                                prevObjectId = hitId
                                            }
                                        } else {
                                            if (prevObjectId != null) {
                                                // Leaving object edge into empty space
                                                viewModel.hapticAudioEngine.vibrateEdge()
                                                viewModel.speak("Empty space")
                                            }
                                            hoveredObject = null
                                            prevObjectId = null
                                            lastSpokenObject = ""
                                            viewModel.hapticAudioEngine.stopContinuousTone()
                                            touchedStatus = "Empty space"
                                        }
                                    }

                                    CameraExploreMode.BOOK_READER -> {
                                        val page = latestCapturedPage
                                        val livePageGuidance = latestPageGuidance
                                        if (page != null) {
                                            val wordHit = page.words.firstOrNull { it.normalizedBox.contains(nx, ny) }
                                            if (wordHit != null && wordHit.text != hoveredWord) {
                                                hoveredWord = wordHit.text
                                                lastSpokenWord = wordHit.text
                                                touchedStatus = "Word: ${wordHit.text}"
                                                viewModel.hapticAudioEngine.vibrateWordPulse()
                                                viewModel.hapticAudioEngine.playShortBeep(600f, 45, pan)
                                                viewModel.speak(wordHit.text)
                                            }
                                        } else if (livePageGuidance.detected) {
                                            val onEdge = abs(nx - 0.12f) < 0.045f ||
                                                abs(nx - 0.88f) < 0.045f ||
                                                abs(ny - 0.12f) < 0.045f ||
                                                abs(ny - 0.88f) < 0.045f
                                            if (onEdge) {
                                                viewModel.hapticAudioEngine.startOrUpdateContinuousTone(580f, pan)
                                                viewModel.hapticAudioEngine.vibrateEdge()
                                                touchedStatus = "Page border edge"
                                            } else {
                                                viewModel.hapticAudioEngine.stopContinuousTone()
                                                touchedStatus = livePageGuidance.instruction
                                            }
                                        }
                                    }

                                    CameraExploreMode.OBSTACLE_GUIDE -> {
                                        val liveGuidance = latestObstacleGuidance
                                        val zoneMsg = ObstacleAnalysisEngine.describeZoneForTouch(liveGuidance, nx)
                                        touchedStatus = zoneMsg
                                        if (zoneMsg != lastZoneMsg) {
                                            lastZoneMsg = zoneMsg
                                            val zoneProx = when {
                                                nx < 0.34f -> liveGuidance.leftProximity
                                                nx > 0.66f -> liveGuidance.rightProximity
                                                else -> liveGuidance.centerProximity
                                            }
                                            if (zoneProx >= 0.25f) {
                                                viewModel.hapticAudioEngine.vibrateObjectTouch(zoneProx)
                                                viewModel.hapticAudioEngine.playShortBeep(
                                                    frequencyHz = 280f + (zoneProx * 380f),
                                                    durationMs = 60,
                                                    pan = pan
                                                )
                                            }
                                            viewModel.speak(zoneMsg)
                                        }
                                    }
                                }

                                val nextEv = awaitPointerEvent()
                                val updated = nextEv.changes.firstOrNull { it.id == activePointerId }
                                if (updated == null || !updated.pressed) {
                                    viewModel.hapticAudioEngine.stopContinuousTone()
                                    val isSingleTap = maxTravelPx < 24f
                                    if (activeMode == CameraExploreMode.TACTILE_OBJECTS && isSingleTap) {
                                        val obj = hoveredObject
                                        if (obj != null) {
                                            val meters = ObstacleAnalysisEngine.estimateDistanceMeters(obj.estimatedProximity)
                                            val dist = ObstacleAnalysisEngine.describeDistance(obj.estimatedProximity)
                                            viewModel.speak("${obj.label}, $dist, about $meters meters")
                                        } else {
                                            viewModel.speak("Empty space")
                                        }
                                    }
                                    fingerPoint = null
                                    break
                                } else {
                                    currentPos = updated.position
                                    val d = hypot(currentPos.x - startPos.x, currentPos.y - startPos.y)
                                    if (d > maxTravelPx) maxTravelPx = d
                                    nextEv.changes.forEach { it.consume() }
                                }
                            }
                        }
                    }
                }
                .testTag("camera_tactile_touch_surface")
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height

                when (activeMode) {
                    CameraExploreMode.TACTILE_OBJECTS -> {
                        detectedObjects.forEach { item ->
                            val r = item.normalizedBox
                            drawRect(
                                color = amber,
                                topLeft = Offset(r.left * w, r.top * h),
                                size = Size(r.width() * w, r.height() * h),
                                style = Stroke(width = 6f)
                            )
                        }
                    }
                    CameraExploreMode.OBSTACLE_GUIDE -> {
                        // Draw 3 clear walking zones (Left, Center, Right)
                        val leftAlpha = obstacleGuidance.leftProximity.coerceIn(0f, 0.5f)
                        val centerAlpha = obstacleGuidance.centerProximity.coerceIn(0f, 0.5f)
                        val rightAlpha = obstacleGuidance.rightProximity.coerceIn(0f, 0.5f)
                        drawRect(coral.copy(alpha = leftAlpha), Offset.Zero, Size(w * 0.34f, h))
                        drawRect(amber.copy(alpha = centerAlpha), Offset(w * 0.34f, 0f), Size(w * 0.32f, h))
                        drawRect(teal.copy(alpha = rightAlpha), Offset(w * 0.66f, 0f), Size(w * 0.34f, h))
                        drawLine(Color.White.copy(alpha = 0.45f), Offset(w * 0.34f, 0f), Offset(w * 0.34f, h), 3f)
                        drawLine(Color.White.copy(alpha = 0.45f), Offset(w * 0.66f, 0f), Offset(w * 0.66f, h), 3f)
                    }
                    CameraExploreMode.BOOK_READER -> {
                        val page = capturedPage
                        if (page != null) {
                            page.words.forEach { word ->
                                val r = word.normalizedBox
                                drawRect(
                                    color = teal.copy(alpha = 0.7f),
                                    topLeft = Offset(r.left * w, r.top * h),
                                    size = Size(r.width() * w, r.height() * h),
                                    style = Stroke(width = 3f)
                                )
                            }
                        } else if (pageGuidance.detected) {
                            drawRect(
                                color = if (pageGuidance.isReadyToCapture) teal else amber,
                                topLeft = Offset(0.12f * w, 0.12f * h),
                                size = Size(0.76f * w, 0.76f * h),
                                style = Stroke(width = 8f)
                            )
                        }
                    }
                }

                // Draw finger contact beacon
                fingerPoint?.let { fp ->
                    drawCircle(
                        color = amber.copy(alpha = 0.35f),
                        radius = 44f,
                        center = fp
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 12f,
                        center = fp
                    )
                }
            }
        }

        // 3. Top Mode Switcher Strip
        Surface(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color.Black.copy(alpha = 0.78f)
        ) {
            Column(modifier = Modifier.padding(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = activeMode == CameraExploreMode.TACTILE_OBJECTS,
                        onClick = { viewModel.setActiveCameraMode(CameraExploreMode.TACTILE_OBJECTS) },
                        label = { Text("Objects", maxLines = 1) },
                        leadingIcon = { Icon(Icons.Rounded.CameraAlt, null, Modifier.size(16.dp)) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = activeMode == CameraExploreMode.OBSTACLE_GUIDE,
                        onClick = { viewModel.setActiveCameraMode(CameraExploreMode.OBSTACLE_GUIDE) },
                        label = { Text("Walk", maxLines = 1) },
                        leadingIcon = { Icon(Icons.Rounded.DirectionsWalk, null, Modifier.size(16.dp)) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = activeMode == CameraExploreMode.BOOK_READER,
                        onClick = { viewModel.setActiveCameraMode(CameraExploreMode.BOOK_READER) },
                        label = { Text("Book", maxLines = 1) },
                        leadingIcon = { Icon(Icons.Rounded.MenuBook, null, Modifier.size(16.dp)) },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    )
                }
            }
        }

        // 4. Bottom Status & Action Bar
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(12.dp),
            shape = RoundedCornerShape(22.dp),
            color = Color.Black.copy(alpha = 0.84f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = when (activeMode) {
                        CameraExploreMode.TACTILE_OBJECTS ->
                            if (detectedObjects.isEmpty() && sceneLabel.isNotBlank()) "Scene: $sceneLabel • $touchedStatus"
                            else "${detectedObjects.size} objects detected • $touchedStatus"
                        CameraExploreMode.OBSTACLE_GUIDE -> obstacleGuidance.statusMessage
                        CameraExploreMode.BOOK_READER ->
                            if (capturedPage != null) "Scanned ${capturedPage!!.words.size} words • $touchedStatus"
                            else pageGuidance.instruction
                    },
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )

                if (activeMode == CameraExploreMode.BOOK_READER) {
                    val page = capturedPage
                    if (page == null) {
                        Button(
                            onClick = {
                                val bmp = previewViewRef?.bitmap
                                if (bmp == null) {
                                    viewModel.speak("Camera is still warming up. Please try again.")
                                    return@Button
                                }
                                capturedBitmap = bmp
                                viewModel.speak("Reading page now...")
                                analyzer.recognizeBookPage(
                                    bitmap = bmp,
                                    onResult = { result ->
                                        capturedPage = result
                                        if (result.fullText.isBlank()) {
                                            viewModel.speak("No printed text found. Retake with better light.")
                                        } else {
                                            viewModel.speak("Page scanned with ${result.words.size} words. Drag your finger to touch any word, or tap Read Full Page.")
                                        }
                                    },
                                    onError = { msg ->
                                        viewModel.speak(msg)
                                    }
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .testTag("book_capture_page_button"),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Icon(Icons.Rounded.CameraAlt, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Capture & Read Page")
                        }
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    if (page.fullText.isNotBlank()) viewModel.speak(page.fullText)
                                    else viewModel.speak("No text was found on that page.")
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 52.dp)
                                    .testTag("book_read_all_button"),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Icon(Icons.Rounded.VolumeUp, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Read Full Page")
                            }
                            OutlinedButton(
                                onClick = {
                                    capturedBitmap = null
                                    capturedPage = null
                                    lastSpokenWord = ""
                                    viewModel.speak("Ready to scan another page.")
                                },
                                modifier = Modifier
                                    .heightIn(min = 52.dp)
                                    .testTag("book_retake_button"),
                                shape = RoundedCornerShape(16.dp),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Retake page")
                            }
                        }
                    }
                } else if (activeMode == CameraExploreMode.TACTILE_OBJECTS) {
                    Text(
                        text = "Touch & drag over objects for continuous pitch tone + vibration. Empty space stays silent.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray
                    )
                } else {
                    Text(
                        text = "Left/right stereo tone = side • Faster = closer • Low double-thump = wall • Crisp tick = edge",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.LightGray
                    )
                }
            }
        }
    }
}
