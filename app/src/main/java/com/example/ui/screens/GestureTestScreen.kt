package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.GestureSensitivity
import com.example.data.model.GestureType
import com.example.service.DirectSwipeDirection
import com.example.service.ProportionalScrollCalculator
import com.example.ui.MainViewModel
import com.example.ui.theme.StatusActiveGreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.hypot

/**
 * Full-screen gesture practice area.
 * - Bypasses accessibility double-tap-to-activate ONLY while visible (restored on stop/exit).
 * - Tracks ALL pointers simultaneously (1, 2, 3, or 4+ fingers).
 * - Single tap is recognized as single tap; double tap as double tap; 1-finger drag explores zones live.
 * - Never triggers real assigned functions while open.
 */
@Composable
fun GestureTestScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val report by viewModel.lastTestGestureReport.collectAsStateWithLifecycle()
    val scrollDiag by viewModel.lastScrollDiagnostic.collectAsStateWithLifecycle()
    val settings by viewModel.speechSettings.collectAsStateWithLifecycle()
    val sensitivity = GestureSensitivity.fromId(settings.gestureSensitivityId)

    var liveFingers by remember { mutableIntStateOf(0) }
    var maxFingersSeen by remember { mutableIntStateOf(0) }
    var drawVersion by remember { mutableIntStateOf(0) }
    var liveDragInfo by remember { mutableStateOf("") }
    var introSpoken by remember { mutableStateOf(false) }
    var showScrollTestArea by remember { mutableStateOf(false) }
    var showHorizontalPager by remember { mutableStateOf(false) }
    val activeTrails = remember { mutableStateMapOf<Long, MutableList<Offset>>() }
    val pendingTapRef = remember { AtomicReference<Job?>(null) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.enterPracticeMode("gesture_test")
                    if (!introSpoken) {
                        introSpoken = true
                        viewModel.speak(
                            "Gesture practice open. Single tap is single tap, double tap is double tap, " +
                                "and dragging 1 finger explores zones. No real action will run."
                        )
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    pendingTapRef.getAndSet(null)?.cancel()
                    viewModel.exitPracticeMode("gesture_test")
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.enterPracticeMode("gesture_test")
            if (!introSpoken) {
                introSpoken = true
                viewModel.speak(
                    "Gesture practice open. Single tap is single tap, double tap is double tap, " +
                        "and dragging 1 finger explores zones. No real action will run."
                )
            }
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            pendingTapRef.getAndSet(null)?.cancel()
            viewModel.exitPracticeMode("gesture_test")
        }
    }

    val fingerColors = remember {
        listOf(
            Color(0xFFFFC857),
            Color(0xFF4ECDC4),
            Color(0xFFFF6B6B),
            Color(0xFFB388FF)
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Top header with back button
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("gesture_test_back")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back"
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Test My Gestures",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "Practice mode — real actions are paused.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Sensitivity selector right inside test mode
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Sensitivity: ${sensitivity.displayName} — ${sensitivity.description}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GestureSensitivity.entries.forEach { option ->
                        FilterChip(
                            selected = sensitivity == option,
                            onClick = {
                                viewModel.updateSpeechSettings { it.copy(gestureSensitivityId = option.id) }
                                viewModel.speak("Gesture sensitivity set to ${option.displayName}")
                            },
                            label = { Text(option.displayName) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("test_sensitivity_${option.id}")
                        )
                    }
                }
            }
        }

        // Large Result Readout
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Assertive },
            shape = RoundedCornerShape(20.dp),
            color = if (report.recognized) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
            },
            border = BorderStroke(
                width = 2.dp,
                color = if (report.recognized) StatusActiveGreen else MaterialTheme.colorScheme.error
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = report.headline,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.testTag("gesture_test_result_headline")
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = report.detail,
                    style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("gesture_test_result_detail")
                )
                if (liveFingers > 0 || maxFingersSeen > 0 || liveDragInfo.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = buildString {
                            append("Fingers touching: $liveFingers • Max counted: $maxFingersSeen")
                            if (liveDragInfo.isNotEmpty()) {
                                append(" • $liveDragInfo")
                            }
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // Live Real Scroll Diagnostic strip (checks gesture, method, completed/cancelled, screen changed)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = scrollDiag?.let {
                            "Last scroll: ${it.gestureName} • ${it.toShortCardDetail()}"
                        } ?: "Real Scroll Check: test list or page scrolling with spoken diagnostic.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("scroll_diagnostic_summary")
                    )
                    if (scrollDiag != null) {
                        IconButton(
                            onClick = { viewModel.speak(scrollDiag!!.toDiagnosticSpeech()) },
                            modifier = Modifier.testTag("scroll_diagnostic_repeat_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VolumeUp,
                                contentDescription = "Speak last scroll diagnostic"
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = {
                            val needsComposeWait = !showScrollTestArea || showHorizontalPager
                            showScrollTestArea = true
                            showHorizontalPager = false
                            if (needsComposeWait) {
                                scope.launch {
                                    delay(180L)
                                    viewModel.runScrollDiagnosticTest(forward = true)
                                }
                            } else {
                                viewModel.runScrollDiagnosticTest(forward = true)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("test_scroll_down_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Scroll Down", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = {
                            val needsComposeWait = !showScrollTestArea || showHorizontalPager
                            showScrollTestArea = true
                            showHorizontalPager = false
                            if (needsComposeWait) {
                                scope.launch {
                                    delay(180L)
                                    viewModel.runScrollDiagnosticTest(forward = false)
                                }
                            } else {
                                viewModel.runScrollDiagnosticTest(forward = false)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("test_scroll_up_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Scroll Up", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(
                        onClick = {
                            val needsComposeWait = !showScrollTestArea || !showHorizontalPager
                            showScrollTestArea = true
                            showHorizontalPager = true
                            if (needsComposeWait) {
                                scope.launch {
                                    delay(180L)
                                    viewModel.runPageScrollDiagnosticTest(DirectSwipeDirection.LEFT)
                                }
                            } else {
                                viewModel.runPageScrollDiagnosticTest(DirectSwipeDirection.LEFT)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("test_page_scroll_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Page Left", maxLines = 1, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (showScrollTestArea) {
                    val rows = remember { (1..18).map { "Test item $it — scroll check row" } }
                    val pages = remember { (1..4).map { "Test page $it of 4 — sideways page check" } }
                    if (showHorizontalPager) {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp)
                                .testTag("diagnostic_page_row"),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(pages) { pageLabel ->
                                Surface(
                                    modifier = Modifier
                                        .fillParentMaxWidth(0.92f)
                                        .height(64.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = pageLabel,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(112.dp)
                                .testTag("diagnostic_scroll_list"),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            items(rows) { rowLabel ->
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        Text(
                                            text = rowLabel,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full remaining screen interactive practice surface
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(24.dp))
                .pointerInput(sensitivity, density) {
                    val engine = viewModel.gestureRecognitionEngine
                    var singleFingerStart: Offset? = null
                    var singleFingerStartTime = 0L
                    var lastAnnouncedZone = ""
                    var lastZoneSpeakMs = 0L
                    var multiFingerInStroke = false
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent()
                            val now = System.currentTimeMillis()
                            var anyPressed = false

                            for (change in event.changes) {
                                val idLong = change.id.value
                                val idInt = idLong.toInt()
                                val pos = change.position
                                when {
                                    change.pressed && !change.previousPressed -> {
                                        pendingTapRef.getAndSet(null)?.cancel()
                                        if (activeTrails.isEmpty()) {
                                            maxFingersSeen = 0
                                            singleFingerStart = pos
                                            singleFingerStartTime = now
                                            lastAnnouncedZone = ""
                                            multiFingerInStroke = false
                                            liveDragInfo = ""
                                        } else {
                                            multiFingerInStroke = true
                                        }
                                        activeTrails[idLong] = mutableListOf(pos)
                                        engine.beginPointer(idInt, pos.x, pos.y, now)
                                    }
                                    change.pressed && change.previousPressed -> {
                                        activeTrails.getOrPut(idLong) { mutableListOf() }.add(pos)
                                        engine.movePointer(idInt, pos.x, pos.y, now)
                                        if (activeTrails.size == 1 && !multiFingerInStroke) {
                                            val start = singleFingerStart
                                            if (start != null) {
                                                val dist = hypot(pos.x - start.x, pos.y - start.y)
                                                if (dist >= 20f * density) {
                                                    val elapsed = (now - singleFingerStartTime).coerceAtLeast(16L)
                                                    val speed = (dist / (elapsed / 1000f)).toInt()
                                                    val xFrac = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                    val yFrac = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                    val zone = ProportionalScrollCalculator.describePadZone(xFrac, yFrac)
                                                    liveDragInfo = "$zone • ${dist.toInt()} px • $speed px/s"
                                                    if (zone != lastAnnouncedZone && (now - lastZoneSpeakMs) >= 400L) {
                                                        lastAnnouncedZone = zone
                                                        lastZoneSpeakMs = now
                                                        viewModel.hapticAudioEngine.vibrateTick()
                                                        viewModel.speak(zone)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    !change.pressed && change.previousPressed -> {
                                        activeTrails.getOrPut(idLong) { mutableListOf() }.add(pos)
                                        engine.endPointer(idInt, pos.x, pos.y, now)
                                    }
                                }
                                if (change.pressed) anyPressed = true
                                change.consume()
                            }

                            liveFingers = engine.getCurrentActivePointerCount()
                            maxFingersSeen = maxOf(maxFingersSeen, engine.getMaxPointersInCurrentGesture())
                            drawVersion++

                            // Wait strictly until ALL fingers are lifted before deciding!
                            if (!anyPressed) {
                                val result = engine.finalizeIfAllLifted(now, density)
                                if (result != null) {
                                    when {
                                        result.isPendingMultiTap -> {
                                            pendingTapRef.getAndSet(null)?.cancel()
                                            pendingTapRef.set(scope.launch {
                                                delay(sensitivity.multiTapWindowMs + 25L)
                                                val settled = engine.consumePendingTap(System.currentTimeMillis())
                                                if (settled != null) {
                                                    val g = settled.gesture
                                                    if (g != null) {
                                                        val detail = when (g) {
                                                            GestureType.SINGLE_TAP -> "1 finger • Single Tap"
                                                            GestureType.DOUBLE_TAP -> "1 finger • Double Tap"
                                                            else -> "${settled.maxFingerCount} finger(s)"
                                                        }
                                                        viewModel.reportTestGestureRecognized(g, detailSuffix = detail)
                                                    } else {
                                                        viewModel.reportTestGestureUnrecognized(
                                                            settled.maxFingerCount,
                                                            settled.directionLabel,
                                                            settled.distancePx
                                                        )
                                                    }
                                                }
                                            })
                                        }
                                        result.gesture != null -> {
                                            pendingTapRef.getAndSet(null)?.cancel()
                                            val speed = (result.distancePx / (result.durationMs.coerceAtLeast(16L) / 1000f)).toInt()
                                            val detail = if (result.distancePx > 12f) {
                                                "${result.maxFingerCount} finger(s), ${result.directionLabel}, ${result.distancePx.toInt()} px, $speed px/s"
                                            } else {
                                                "${result.maxFingerCount} finger(s), ${result.directionLabel}"
                                            }
                                            viewModel.reportTestGestureRecognized(
                                                result.gesture,
                                                detailSuffix = detail
                                            )
                                        }
                                        else -> {
                                            pendingTapRef.getAndSet(null)?.cancel()
                                            viewModel.reportTestGestureUnrecognized(
                                                result.maxFingerCount,
                                                result.directionLabel,
                                                result.distancePx
                                            )
                                        }
                                    }
                                }
                                activeTrails.clear()
                                singleFingerStart = null
                                liveFingers = 0
                                drawVersion++
                            }
                        }
                    }
                }
                .testTag("gesture_test_fullscreen_pad"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                @Suppress("UNUSED_EXPRESSION")
                drawVersion
                activeTrails.entries.forEachIndexed { idx, (_, pts) ->
                    val color = fingerColors[idx % fingerColors.size]
                    if (pts.size >= 2) {
                        val path = Path().apply {
                            moveTo(pts.first().x, pts.first().y)
                            for (i in 1 until pts.size) {
                                lineTo(pts[i].x, pts[i].y)
                            }
                        }
                        drawPath(
                            path = path,
                            color = color,
                            style = Stroke(width = 12f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                    pts.lastOrNull()?.let { p ->
                        drawCircle(color = color, radius = 26f, center = p)
                    }
                }
            }

            if (liveFingers == 0) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f),
                        modifier = Modifier.height(48.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = "Touch anywhere here with 1, 2, 3, or 4 fingers",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Raw touch is active here: single tap is single tap, double tap is double tap, and dragging 1 finger explores zones.",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}
