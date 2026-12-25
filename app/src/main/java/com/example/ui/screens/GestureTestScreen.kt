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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.GestureSensitivity
import com.example.ui.MainViewModel
import com.example.ui.theme.StatusActiveGreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

/**
 * Full-screen gesture practice area.
 * - Tracks ALL pointers simultaneously (1, 2, 3, or 4+ fingers).
 * - Waits until ALL fingers are lifted, then classifies using max pointer count reached.
 * - Never triggers real assigned functions while open.
 * - Speaks exactly what was detected, what action it is assigned to, or why it wasn't recognised.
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
    val report by viewModel.lastTestGestureReport.collectAsStateWithLifecycle()
    val settings by viewModel.speechSettings.collectAsStateWithLifecycle()
    val sensitivity = GestureSensitivity.fromId(settings.gestureSensitivityId)

    var liveFingers by remember { mutableIntStateOf(0) }
    var maxFingersSeen by remember { mutableIntStateOf(0) }
    var drawVersion by remember { mutableIntStateOf(0) }
    val activeTrails = remember { mutableStateMapOf<Long, MutableList<Offset>>() }
    val pendingTapRef = remember { AtomicReference<Job?>(null) }

    DisposableEffect(Unit) {
        viewModel.setGestureTestMode(true)
        viewModel.speak("Gesture test mode open. Perform any 1, 2, 3, or 4 finger gesture on the screen. No real action will run.")
        onDispose {
            pendingTapRef.getAndSet(null)?.cancel()
            viewModel.setGestureTestMode(false)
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
                if (liveFingers > 0 || maxFingersSeen > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Fingers touching: $liveFingers • Max counted: $maxFingersSeen",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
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
                                        }
                                        activeTrails[idLong] = mutableListOf(pos)
                                        engine.beginPointer(idInt, pos.x, pos.y, now)
                                    }
                                    change.pressed && change.previousPressed -> {
                                        activeTrails.getOrPut(idLong) { mutableListOf() }.add(pos)
                                        engine.movePointer(idInt, pos.x, pos.y, now)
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
                                                    if (settled.gesture != null) {
                                                        viewModel.reportTestGestureRecognized(
                                                            settled.gesture,
                                                            detailSuffix = "${settled.maxFingerCount} finger(s)"
                                                        )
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
                                            viewModel.reportTestGestureRecognized(
                                                result.gesture,
                                                detailSuffix = "${result.maxFingerCount} finger(s), ${result.directionLabel}"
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
                        text = "Lift all fingers after swiping or tapping to hear what was detected.",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                }
            }
        }
    }
}
