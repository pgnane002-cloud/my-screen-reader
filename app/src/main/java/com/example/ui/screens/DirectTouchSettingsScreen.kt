package com.example.ui.screens

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.DirectTouchSettings
import com.example.service.DirectTouchHoldLogic
import com.example.service.HoldReleaseOutcome
import com.example.service.HoldStage
import com.example.ui.MainViewModel
import com.example.ui.components.SectionHeading
import com.example.ui.theme.StatusActiveGreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DirectTouchSettingsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val settings by viewModel.directTouchSettings.collectAsStateWithLifecycle()
    val directOn by viewModel.directModeEnabled.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    // Ensure raw press-and-hold on the test pad inside this screen isn't swallowed by Explore by Touch
    DisposableEffect(Unit) {
        viewModel.enterPracticeMode("direct_touch_test_pad")
        onDispose {
            viewModel.exitPracticeMode("direct_touch_test_pad")
        }
    }

    var testPadStatus by remember {
        mutableStateOf("Press and hold inside this box to feel the 2 vibrations safely.")
    }
    var testPadActiveJob by remember { mutableStateOf<Job?>(null) }
    var testPadStage by remember { mutableStateOf(HoldStage.IDLE) }

    val firstSecs = String.format("%.1f", settings.firstVibrationDelayMs / 1000f)
    val secondSecs = String.format("%.1f", settings.secondVibrationDelayMs / 1000f)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("direct_touch_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Settings"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Direct Touch Mode",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Real finger swipes, page turns, and icon dragging with exact 2-step hold safety.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Live ON / OFF status card
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
                shape = RoundedCornerShape(22.dp),
                color = if (directOn) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = if (directOn) 2.dp else 1.dp,
                    color = if (directOn) StatusActiveGreen else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = if (directOn) "Direct Touch Mode is ON" else "Direct Touch Mode is OFF",
                        style = MaterialTheme.typography.titleLarge,
                        color = if (directOn) StatusActiveGreen else MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Hold ${firstSecs}s for 1st vibration (release = normal long press only). " +
                            "Keep holding until ${secondSecs}s for 2nd vibration (release = turn Direct Mode ON or OFF).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = viewModel::toggleDirectMode,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("direct_touch_toggle_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (directOn) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(Icons.Rounded.TouchApp, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (directOn) "Turn Off Direct Mode" else "Turn On Direct Mode")
                    }
                }
            }
        }

        // Live Hold Test Pad
        item { SectionHeading("Practice Hold Safely Here") }

        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(148.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        when (testPadStage) {
                            HoldStage.SECOND_VIBRATION_FIRED -> StatusActiveGreen.copy(alpha = 0.25f)
                            HoldStage.FIRST_VIBRATION_FIRED -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.22f)
                            HoldStage.PRESSED -> MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else -> MaterialTheme.colorScheme.surfaceVariant
                        }
                    )
                    .pointerInput(settings) {
                        awaitPointerEventScope {
                            while (true) {
                                val down = awaitPointerEvent()
                                val firstDown = down.changes.firstOrNull { it.pressed } ?: continue
                                firstDown.consume()
                                val safe = settings.normalized()
                                val downAt = SystemClock.uptimeMillis()
                                testPadStage = HoldStage.PRESSED
                                testPadStatus = "Holding... keep finger down."
                                testPadActiveJob?.cancel()
                                testPadActiveJob = scope.launch {
                                    delay(safe.firstVibrationDelayMs)
                                    if (testPadStage == HoldStage.PRESSED) {
                                        testPadStage = HoldStage.FIRST_VIBRATION_FIRED
                                        testPadStatus = "1st vibration at ${String.format("%.1f", safe.firstVibrationDelayMs / 1000f)}s! Release now for long press only."
                                        viewModel.testFirstDirectVibration()
                                    }
                                    delay((safe.secondVibrationDelayMs - safe.firstVibrationDelayMs).coerceAtLeast(100L))
                                    if (testPadStage == HoldStage.FIRST_VIBRATION_FIRED) {
                                        testPadStage = HoldStage.SECOND_VIBRATION_FIRED
                                        testPadStatus = "2nd vibration at ${String.format("%.1f", safe.secondVibrationDelayMs / 1000f)}s! Release now to toggle Direct mode."
                                        viewModel.testSecondDirectVibration()
                                    }
                                }
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    if (ev.changes.none { it.pressed }) break
                                    ev.changes.forEach { it.consume() }
                                }
                                testPadActiveJob?.cancel()
                                val elapsed = SystemClock.uptimeMillis() - downAt
                                val outcome = DirectTouchHoldLogic.evaluateRelease(testPadStage)
                                val elapsedText = String.format("%.1f", elapsed / 1000f)
                                testPadStatus = when (outcome) {
                                    HoldReleaseOutcome.NORMAL_TAP -> "Released at ${elapsedText}s: Normal tap only. Direct mode did not change."
                                    HoldReleaseOutcome.NORMAL_LONG_PRESS -> "Released at ${elapsedText}s: Normal long press only. Direct mode did not change."
                                    HoldReleaseOutcome.TOGGLE_DIRECT_MODE -> "Released at ${elapsedText}s: Direct mode would toggle ON or OFF."
                                    HoldReleaseOutcome.NONE -> "Released."
                                }
                                viewModel.speak(testPadStatus)
                                testPadStage = HoldStage.IDLE
                            }
                        }
                    }
                    .testTag("direct_touch_test_pad"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Vibration,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = testPadStatus,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // Exact Timings
        item { SectionHeading("Exact Hold Timings") }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("First Vibration (Long Press Only): $firstSecs seconds", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = settings.firstVibrationDelayMs.toFloat(),
                        onValueChange = { ms ->
                            val snapped = ((ms / 100f).toInt() * 100L)
                            viewModel.updateDirectTouchSettings { it.copy(firstVibrationDelayMs = snapped) }
                        },
                        valueRange = 500f..6000f,
                        modifier = Modifier.testTag("direct_first_delay_slider")
                    )

                    Text("Second Vibration (Toggle Direct Mode): $secondSecs seconds", style = MaterialTheme.typography.titleMedium)
                    Slider(
                        value = settings.secondVibrationDelayMs.toFloat(),
                        onValueChange = { ms ->
                            val snapped = ((ms / 100f).toInt() * 100L)
                            viewModel.updateDirectTouchSettings { it.copy(secondVibrationDelayMs = snapped) }
                        },
                        valueRange = 1000f..10000f,
                        modifier = Modifier.testTag("direct_second_delay_slider")
                    )

                    Text(
                        "Drag Hold Threshold: ${settings.dragHoldThresholdMs} ms",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        "If you hold an app icon longer than this and move, Direct Mode replays a real hold-and-drag.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = settings.dragHoldThresholdMs.toFloat(),
                        onValueChange = { ms ->
                            val snapped = ((ms / 50f).toInt() * 50L)
                            viewModel.updateDirectTouchSettings { it.copy(dragHoldThresholdMs = snapped) }
                        },
                        valueRange = 200f..1200f,
                        modifier = Modifier.testTag("direct_drag_threshold_slider")
                    )
                }
            }
        }

        // First vibration customization
        item { SectionHeading("First Vibration (At $firstSecs s)") }

        item {
            VibrationTuningCard(
                enabled = settings.firstVibrationEnabled,
                onEnabledChange = { on -> viewModel.updateDirectTouchSettings { it.copy(firstVibrationEnabled = on) } },
                durationMs = settings.firstVibrationDurationMs,
                onDurationChange = { ms -> viewModel.updateDirectTouchSettings { it.copy(firstVibrationDurationMs = ms) } },
                strength = settings.firstVibrationStrength,
                onStrengthChange = { st -> viewModel.updateDirectTouchSettings { it.copy(firstVibrationStrength = st) } },
                doublePulse = null,
                onDoublePulseChange = null,
                testButtonLabel = "Test 1st Vibration",
                onTest = viewModel::testFirstDirectVibration,
                testTagPrefix = "direct_vib1"
            )
        }

        // Second vibration customization
        item { SectionHeading("Second Vibration (At $secondSecs s)") }

        item {
            VibrationTuningCard(
                enabled = settings.secondVibrationEnabled,
                onEnabledChange = { on -> viewModel.updateDirectTouchSettings { it.copy(secondVibrationEnabled = on) } },
                durationMs = settings.secondVibrationDurationMs,
                onDurationChange = { ms -> viewModel.updateDirectTouchSettings { it.copy(secondVibrationDurationMs = ms) } },
                strength = settings.secondVibrationStrength,
                onStrengthChange = { st -> viewModel.updateDirectTouchSettings { it.copy(secondVibrationStrength = st) } },
                doublePulse = settings.secondVibrationDoublePulse,
                onDoublePulseChange = { dbl -> viewModel.updateDirectTouchSettings { it.copy(secondVibrationDoublePulse = dbl) } },
                testButtonLabel = "Test 2nd Vibration",
                onTest = viewModel::testSecondDirectVibration,
                testTagPrefix = "direct_vib2"
            )
        }

        // Speech & Handle Options
        item { SectionHeading("Speech & Edge Handle") }

        item {
            DirectToggleRow(
                title = "Speak item under finger",
                subtitle = "Announce the button or icon your finger touches or slides over in Direct Mode.",
                checked = settings.speakUnderFingerInDirectMode,
                testTag = "direct_toggle_speak_finger",
                onCheckedChange = { on -> viewModel.updateDirectTouchSettings { it.copy(speakUnderFingerInDirectMode = on) } }
            )
        }
        item {
            DirectToggleRow(
                title = "Speak what changed on screen",
                subtitle = "Announce page changes, scrolled items, and opened screens after a direct swipe.",
                checked = settings.speakScreenChangesInDirectMode,
                testTag = "direct_toggle_speak_changes",
                onCheckedChange = { on -> viewModel.updateDirectTouchSettings { it.copy(speakScreenChangesInDirectMode = on) } }
            )
        }
        item {
            DirectToggleRow(
                title = "Show Direct Mode edge handle",
                subtitle = "Small right-edge button so you can hold 2s/4s on any app without changing normal Explore by Touch.",
                checked = settings.showFloatingHoldHandle,
                testTag = "direct_toggle_handle",
                onCheckedChange = { on -> viewModel.updateDirectTouchSettings { it.copy(showFloatingHoldHandle = on) } }
            )
        }

        item {
            OutlinedButton(
                onClick = {
                    viewModel.updateDirectTouchSettings { DirectTouchSettings() }
                    viewModel.speak("Direct touch settings reset to 2 seconds and 4 seconds defaults.")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .testTag("direct_touch_reset_button"),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Reset to 2s / 4s Defaults")
            }
        }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Text(
                    text = "Tip: Swipe Left then Right defaults to Direct Swipe Right, and Swipe Right then Left defaults to Direct Swipe Left. " +
                        "You can reassign Direct Swipes, Accessibility Swipes, and Direct Mode On/Off to any gesture in Gestures.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun VibrationTuningCard(
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    durationMs: Long,
    onDurationChange: (Long) -> Unit,
    strength: Int,
    onStrengthChange: (Int) -> Unit,
    doublePulse: Boolean?,
    onDoublePulseChange: ((Boolean) -> Unit)?,
    testButtonLabel: String,
    onTest: () -> Unit,
    testTagPrefix: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Vibration ON", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    modifier = Modifier.testTag("${testTagPrefix}_switch")
                )
            }
            if (doublePulse != null && onDoublePulseChange != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Double pulse (distinct feel)", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = doublePulse,
                        onCheckedChange = onDoublePulseChange,
                        modifier = Modifier.testTag("${testTagPrefix}_double")
                    )
                }
            }
            Text("Duration: $durationMs ms", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = durationMs.toFloat(),
                onValueChange = { onDurationChange(((it / 10f).toInt() * 10L)) },
                valueRange = 20f..400f,
                modifier = Modifier.testTag("${testTagPrefix}_duration")
            )
            Text("Strength: ${(strength * 100 / 255)}%", style = MaterialTheme.typography.bodyMedium)
            Slider(
                value = strength.toFloat(),
                onValueChange = { onStrengthChange(it.toInt().coerceIn(1, 255)) },
                valueRange = 25f..255f,
                modifier = Modifier.testTag("${testTagPrefix}_strength")
            )
            OutlinedButton(
                onClick = onTest,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("${testTagPrefix}_test"),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Rounded.Vibration, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(testButtonLabel)
            }
        }
    }
}

@Composable
private fun DirectToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}
