package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Message
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.GestureRecognitionEngine
import com.example.data.model.BuiltInAction
import com.example.data.model.DemoActionRecord
import com.example.data.model.DemoPhoneCatalog
import com.example.data.model.DemoScreenKind
import com.example.data.model.GestureBinding
import com.example.data.model.GestureSensitivity
import com.example.data.model.GestureType
import com.example.data.model.StepKind
import com.example.service.ProportionalScrollCalculator
import com.example.ui.MainViewModel
import com.example.ui.theme.StatusActiveGreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Safe Tutorial & Demo Phone inside MyScreenReader.
 * - Practice gestures step by step with plain-language spoken explanations.
 * - Practice inside a safe mock phone (Home, Messages, List, Settings, Phone).
 * - Record actions on the demo phone and ONLY save to the real phone after user confirms.
 */
@Composable
fun DemoPhoneScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val lifecycleOwner = LocalLifecycleOwner.current
    val settings by viewModel.speechSettings.collectAsStateWithLifecycle()
    val sensitivity = GestureSensitivity.fromId(settings.gestureSensitivityId)

    // Dedicated gesture engine so demo practice never interferes with live accessibility service
    val demoEngine = remember { GestureRecognitionEngine() }
    demoEngine.sensitivity = sensitivity
    val pendingTapRef = remember { AtomicReference<Job?>(null) }
    val pendingPhoneTapRef = remember { AtomicReference<Job?>(null) }
    val flingJobRef = remember { AtomicReference<Job?>(null) }

    // 0 = Guided Gesture Tutorial, 1 = Practice Phone & Record
    var activeTab by remember { mutableIntStateOf(0) }
    var lessonIndex by remember { mutableIntStateOf(0) }
    val completedLessonIds = remember { mutableStateListOf<String>() }
    var lastSpokenFeedback by remember { mutableStateOf("Raw touch active. Tap once for single tap, twice for double tap, or drag 1 finger to explore.") }
    var livePadZoneText by remember { mutableStateOf("") }
    var introSpoken by remember { mutableStateOf(false) }

    // Mock phone safe state (changes NOTHING on the real phone)
    var demoScreen by remember { mutableStateOf(DemoScreenKind.HOME) }
    var demoTorchOn by remember { mutableStateOf(false) }
    var demoWifiOn by remember { mutableStateOf(true) }
    var demoSoundOn by remember { mutableStateOf(true) }
    var demoMessageSentCount by remember { mutableIntStateOf(0) }
    var highlightedItemId by remember { mutableStateOf<String?>(null) }
    var bodyOffsetInRoot by remember { mutableStateOf(Offset.Zero) }
    val itemBounds = remember { mutableStateMapOf<String, Rect>() }
    val itemLabels = remember { mutableStateMapOf<String, String>() }
    val itemActions = remember { mutableStateMapOf<String, () -> Unit>() }
    val demoListState = rememberLazyListState()
    val splineDecay = rememberSplineBasedDecay<Float>()

    LaunchedEffect(demoScreen) {
        itemBounds.clear()
        itemLabels.clear()
        itemActions.clear()
        highlightedItemId = null
        pendingPhoneTapRef.getAndSet(null)?.cancel()
        flingJobRef.getAndSet(null)?.cancel()
    }

    // Recording state
    var isRecording by remember { mutableStateOf(false) }
    val recordedActions = remember { mutableStateListOf<DemoActionRecord>() }
    var showConfirmDialog by remember { mutableStateOf(false) }
    var routineNameInput by remember { mutableStateOf("My Demo Routine") }
    var assignMode by remember { mutableStateOf("routine") } // "routine" or "gesture"
    var selectedGestureForAssign by remember { mutableStateOf(GestureType.L_SHAPE) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.enterPracticeMode("demo_phone")
                    if (!introSpoken) {
                        introSpoken = true
                        viewModel.speak(
                            "Tutorial and Demo Phone opened. Raw touch is active here: single tap is single tap, " +
                                "double tap is double tap, and dragging 1 finger explores items. Nothing real changes until you confirm."
                        )
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    pendingTapRef.getAndSet(null)?.cancel()
                    pendingPhoneTapRef.getAndSet(null)?.cancel()
                    flingJobRef.getAndSet(null)?.cancel()
                    viewModel.exitPracticeMode("demo_phone")
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            viewModel.enterPracticeMode("demo_phone")
            if (!introSpoken) {
                introSpoken = true
                viewModel.speak(
                    "Tutorial and Demo Phone opened. Raw touch is active here: single tap is single tap, " +
                        "double tap is double tap, and dragging 1 finger explores items. Nothing real changes until you confirm."
                )
            }
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            pendingTapRef.getAndSet(null)?.cancel()
            pendingPhoneTapRef.getAndSet(null)?.cancel()
            flingJobRef.getAndSet(null)?.cancel()
            viewModel.exitPracticeMode("demo_phone")
        }
    }

    fun announce(message: String) {
        lastSpokenFeedback = message
        viewModel.speak(message)
    }

    fun recordDemoStep(
        label: String,
        stepKind: StepKind,
        displayValue: String = "",
        numericValue: Int = 2,
        suggestedAction: BuiltInAction = BuiltInAction.NONE
    ) {
        if (isRecording) {
            recordedActions.add(
                DemoActionRecord(
                    id = "${System.currentTimeMillis()}_${recordedActions.size}",
                    label = label,
                    stepKind = stepKind,
                    displayValue = displayValue,
                    numericValue = numericValue,
                    suggestedAction = suggestedAction
                )
            )
            announce("Demo: $label. Recorded step ${recordedActions.size}.")
        } else {
            announce("Demo only: $label. Nothing real changed.")
        }
    }

    fun handleTutorialGesture(gesture: GestureType) {
        val lesson = DemoPhoneCatalog.guidedLessons[lessonIndex]
        val explanation = DemoPhoneCatalog.simpleExplanationForGesture(gesture)
        viewModel.hapticAudioEngine.vibrateGestureConfirmed()
        if (gesture == lesson.expectedGesture) {
            if (!completedLessonIds.contains(lesson.id)) {
                completedLessonIds.add(lesson.id)
            }
            announce("Great job! $explanation Lesson complete.")
        } else {
            announce("$explanation To finish this lesson, ${lesson.simplePrompt}")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("demo_phone_back")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Tutorial & Demo Phone",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "Safe practice — nothing real changes until you confirm.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }

        // Mode switcher
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeTab == 0,
                onClick = {
                    activeTab = 0
                    val lesson = DemoPhoneCatalog.guidedLessons[lessonIndex]
                    announce("Learn Gestures. Lesson ${lessonIndex + 1}: ${lesson.title}. ${lesson.simplePrompt}")
                },
                label = { Text("Learn Gestures (${completedLessonIds.size}/${DemoPhoneCatalog.guidedLessons.size})") },
                leadingIcon = { Icon(Icons.Rounded.School, contentDescription = null) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("demo_tab_tutorial")
            )
            FilterChip(
                selected = activeTab == 1,
                onClick = {
                    activeTab = 1
                    announce("Practice Phone open. Tap Start Recording to record your work safely.")
                },
                label = { Text("Practice Phone") },
                leadingIcon = { Icon(Icons.Rounded.TouchApp, contentDescription = null) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("demo_tab_phone")
            )
        }

        // Last spoken box
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = lastSpokenFeedback,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("demo_feedback_text")
                )
            }
        }

        if (activeTab == 0) {
            val lesson = DemoPhoneCatalog.guidedLessons[lessonIndex]
            val isDone = completedLessonIds.contains(lesson.id)

            // Current Lesson Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.5.dp, if (isDone) StatusActiveGreen else MaterialTheme.colorScheme.primary)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Lesson ${lessonIndex + 1} of ${DemoPhoneCatalog.guidedLessons.size}: ${lesson.title}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        if (isDone) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Lesson completed",
                                tint = StatusActiveGreen
                            )
                        }
                    }
                    Text(
                        text = "Try this: ${lesson.simplePrompt}",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = lesson.whatItDoes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                if (lessonIndex > 0) lessonIndex--
                                val prev = DemoPhoneCatalog.guidedLessons[lessonIndex]
                                announce("Lesson ${lessonIndex + 1}: ${prev.title}. ${prev.simplePrompt}")
                            },
                            enabled = lessonIndex > 0,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_prev_lesson")
                        ) { Text("Previous") }

                        OutlinedButton(
                            onClick = {
                                announce("${lesson.title}. ${lesson.simplePrompt} ${lesson.whatItDoes}")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_repeat_lesson")
                        ) { Text("Read Again") }

                        Button(
                            onClick = {
                                if (lessonIndex < DemoPhoneCatalog.guidedLessons.lastIndex) {
                                    lessonIndex++
                                } else {
                                    lessonIndex = 0
                                }
                                val next = DemoPhoneCatalog.guidedLessons[lessonIndex]
                                announce("Lesson ${lessonIndex + 1}: ${next.title}. ${next.simplePrompt}")
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_next_lesson")
                        ) { Text("Next") }
                    }
                }
            }

            // Interactive Gesture Practice Pad (raw touch: 1-finger drag explores zones, single tap != double tap)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerInput(sensitivity, density, lessonIndex) {
                        var dragStart: Offset? = null
                        var lastZone = ""
                        var lastZoneSpeakMs = 0L
                        var activeCount = 0
                        var sawMulti = false
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val now = System.currentTimeMillis()
                                var anyPressed = false
                                activeCount = 0
                                for (change in event.changes) {
                                    val idInt = change.id.value.toInt()
                                    val pos = change.position
                                    if (change.pressed) activeCount++
                                    when {
                                        change.pressed && !change.previousPressed -> {
                                            pendingTapRef.getAndSet(null)?.cancel()
                                            if (activeCount == 1 && !sawMulti) {
                                                dragStart = pos
                                                lastZone = ""
                                                livePadZoneText = ""
                                            } else {
                                                sawMulti = true
                                            }
                                            demoEngine.beginPointer(idInt, pos.x, pos.y, now)
                                        }
                                        change.pressed && change.previousPressed -> {
                                            demoEngine.movePointer(idInt, pos.x, pos.y, now)
                                            if (activeCount == 1 && !sawMulti) {
                                                val start = dragStart
                                                if (start != null) {
                                                    val dist = hypot(pos.x - start.x, pos.y - start.y)
                                                    if (dist >= 20f * density) {
                                                        val xFrac = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                        val yFrac = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                        val zone = ProportionalScrollCalculator.describePadZone(xFrac, yFrac)
                                                        livePadZoneText = "$zone • ${dist.toInt()} px"
                                                        if (zone != lastZone && (now - lastZoneSpeakMs) >= 400L) {
                                                            lastZone = zone
                                                            lastZoneSpeakMs = now
                                                            viewModel.hapticAudioEngine.vibrateTick()
                                                            viewModel.speak(zone)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        !change.pressed && change.previousPressed -> {
                                            demoEngine.endPointer(idInt, pos.x, pos.y, now)
                                        }
                                    }
                                    if (change.pressed) anyPressed = true
                                    change.consume()
                                }
                                if (!anyPressed) {
                                    dragStart = null
                                    sawMulti = false
                                    val result = demoEngine.finalizeIfAllLifted(now, density)
                                    if (result != null) {
                                        when {
                                            result.isPendingMultiTap -> {
                                                pendingTapRef.getAndSet(null)?.cancel()
                                                pendingTapRef.set(scope.launch {
                                                    delay(sensitivity.multiTapWindowMs + 25L)
                                                    val settled = demoEngine.consumePendingTap(System.currentTimeMillis())
                                                    if (settled?.gesture != null) {
                                                        handleTutorialGesture(settled.gesture)
                                                    }
                                                })
                                            }
                                            result.gesture != null -> {
                                                pendingTapRef.getAndSet(null)?.cancel()
                                                handleTutorialGesture(result.gesture)
                                            }
                                            else -> {
                                                pendingTapRef.getAndSet(null)?.cancel()
                                                announce("Not clear yet. ${lesson.simplePrompt}")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    .semantics {
                        contentDescription = "Safe gesture practice area. ${lesson.simplePrompt}"
                    }
                    .testTag("demo_gesture_pad"),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Practice Here",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = lesson.simplePrompt,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (livePadZoneText.isNotEmpty()) {
                        Text(
                            text = livePadZoneText,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = "Raw touch active — single tap, double tap, and 1-finger drag work directly. Real phone actions never run.",
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        } else {
            // Tab 1: Interactive Demo Phone + Work Recorder
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isRecording) {
                    Button(
                        onClick = {
                            recordedActions.clear()
                            isRecording = true
                            announce("Recording started in demo phone. Tap mock buttons to record steps safely.")
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("demo_start_recording")
                    ) {
                        Icon(Icons.Rounded.FiberManualRecord, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Record a Work")
                    }
                } else {
                    Button(
                        onClick = {
                            isRecording = false
                            if (recordedActions.isEmpty()) {
                                announce("No demo actions recorded yet.")
                            } else {
                                routineNameInput = "My Demo Work (${recordedActions.size} steps)"
                                showConfirmDialog = true
                                announce("Recording stopped. Review your ${recordedActions.size} steps and confirm before saving to your real phone.")
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("demo_stop_recording")
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Stop & Review (${recordedActions.size})")
                    }
                }
            }

            // Mock Phone Frame
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(2.dp, if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline)
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Mock Status bar inside demo phone
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = demoScreen.title + if (isRecording) " • REC" else " • SAFE",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "Demo 10:30 • 85%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Helper to find item under root coordinates
                    fun hitTestItem(rootPoint: Offset): String? {
                        val visibleListIds = if (demoScreen == DemoScreenKind.LIST_PRACTICE) {
                            demoListState.layoutInfo.visibleItemsInfo.map { "list_${it.index}" }.toSet()
                        } else {
                            null
                        }
                        return itemBounds.entries.firstOrNull { (id, rect) ->
                            (visibleListIds == null || !id.startsWith("list_") || id in visibleListIds) &&
                                rect.contains(rootPoint)
                        }?.key
                    }

                    fun registerTarget(id: String, label: String, onActivate: () -> Unit): Modifier {
                        itemLabels[id] = label
                        itemActions[id] = onActivate
                        return Modifier.onGloballyPositioned { coords ->
                            itemBounds[id] = coords.boundsInRoot()
                        }
                    }

                    fun announceStoppedListItem() {
                        val visible = demoListState.layoutInfo.visibleItemsInfo
                        if (visible.isEmpty()) return
                        val viewportMid = (demoListState.layoutInfo.viewportStartOffset + demoListState.layoutInfo.viewportEndOffset) / 2
                        val nearest = visible.minByOrNull { abs((it.offset + it.size / 2) - viewportMid) } ?: visible.first()
                        val idx = nearest.index.coerceIn(0, DemoPhoneCatalog.demoLongListItems.lastIndex)
                        val label = DemoPhoneCatalog.demoLongListItems[idx]
                        highlightedItemId = "list_$idx"
                        announce("Stopped at $label")
                    }

                    val currentDemoScreen by rememberUpdatedState(demoScreen)

                    // For List Practice, keep quick Up/Down step buttons pinned above the raw proportional scrolling list
                    if (demoScreen == DemoScreenKind.LIST_PRACTICE) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        demoListState.animateScrollBy(-160f * density)
                                        announceStoppedListItem()
                                    }
                                    recordDemoStep(
                                        "Scroll Up",
                                        StepKind.SWIPE_DIRECTION,
                                        "Up",
                                        suggestedAction = BuiltInAction.SCROLL_UP
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("demo_list_scroll_up")
                            ) { Text("Scroll Up") }
                            Button(
                                onClick = {
                                    scope.launch {
                                        demoListState.animateScrollBy(160f * density)
                                        announceStoppedListItem()
                                    }
                                    recordDemoStep(
                                        "Scroll Down",
                                        StepKind.SWIPE_DIRECTION,
                                        "Down",
                                        suggestedAction = BuiltInAction.SCROLL_DOWN
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("demo_list_scroll_down")
                            ) { Text("Scroll Down") }
                        }
                    }

                    // Raw-touch Mock Screen Body:
                    // - 1-finger drag explores and announces items under finger (no two fingers needed)
                    // - Single tap speaks the item (does NOT activate)
                    // - Double tap activates the item safely
                    // - On Demo Long List, vertical drag scrolls proportionally 1:1 with finger + momentum fling
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .onGloballyPositioned { coords ->
                                bodyOffsetInRoot = coords.positionInRoot()
                            }
                            .pointerInput(sensitivity, density) {
                                val touchSlopPx = 14f * density
                                val listDragSlopPx = 18f * density
                                var downPos = Offset.Zero
                                var lastPos = Offset.Zero
                                var downTime = 0L
                                var lastTapTime = 0L
                                var lastTapItemId: String? = null
                                var isDragging = false
                                var isListScrolling = false
                                var lastExploredId: String? = null
                                var lastExploreSpeakMs = 0L
                                val velocityTracker = VelocityTracker()

                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent(PointerEventPass.Initial)
                                        val now = System.currentTimeMillis()
                                        val change = event.changes.firstOrNull() ?: continue
                                        val pos = change.position
                                        val rootPos = pos + bodyOffsetInRoot

                                        when {
                                            change.pressed && !change.previousPressed -> {
                                                flingJobRef.getAndSet(null)?.cancel()
                                                downPos = pos
                                                lastPos = pos
                                                downTime = now
                                                isDragging = false
                                                isListScrolling = false
                                                lastExploredId = null
                                                velocityTracker.resetTracking()
                                                velocityTracker.addPosition(change.uptimeMillis, pos)
                                                val hit = hitTestItem(rootPos)
                                                if (hit != null) {
                                                    highlightedItemId = hit
                                                }
                                                change.consume()
                                            }
                                            change.pressed && change.previousPressed -> {
                                                val deltaY = pos.y - lastPos.y
                                                val distFromDown = hypot(pos.x - downPos.x, pos.y - downPos.y)
                                                velocityTracker.addPosition(change.uptimeMillis, pos)

                                                if (currentDemoScreen == DemoScreenKind.LIST_PRACTICE) {
                                                    if (!isListScrolling && abs(pos.y - downPos.y) >= listDragSlopPx &&
                                                        abs(pos.y - downPos.y) > abs(pos.x - downPos.x) * 1.15f
                                                    ) {
                                                        isListScrolling = true
                                                        isDragging = true
                                                        pendingPhoneTapRef.getAndSet(null)?.cancel()
                                                    }
                                                    if (isListScrolling) {
                                                        scope.launch {
                                                            demoListState.scrollBy(-deltaY)
                                                        }
                                                    } else if (distFromDown >= touchSlopPx) {
                                                        isDragging = true
                                                        val hit = hitTestItem(rootPos)
                                                        if (hit != null && hit != lastExploredId && (now - lastExploreSpeakMs) >= 220L) {
                                                            lastExploredId = hit
                                                            lastExploreSpeakMs = now
                                                            highlightedItemId = hit
                                                            val label = itemLabels[hit].orEmpty()
                                                            if (label.isNotEmpty()) {
                                                                viewModel.hapticAudioEngine.vibrateTick()
                                                                announce(label)
                                                            }
                                                        }
                                                    }
                                                } else if (distFromDown >= touchSlopPx) {
                                                    isDragging = true
                                                    pendingPhoneTapRef.getAndSet(null)?.cancel()
                                                    val hit = hitTestItem(rootPos)
                                                    if (hit != null && hit != lastExploredId && (now - lastExploreSpeakMs) >= 200L) {
                                                        lastExploredId = hit
                                                        lastExploreSpeakMs = now
                                                        highlightedItemId = hit
                                                        val label = itemLabels[hit].orEmpty()
                                                        if (label.isNotEmpty()) {
                                                            viewModel.hapticAudioEngine.vibrateTick()
                                                            announce(label)
                                                        }
                                                    }
                                                }
                                                lastPos = pos
                                                change.consume()
                                            }
                                            !change.pressed && change.previousPressed -> {
                                                change.consume()
                                                if (isListScrolling) {
                                                    val velY = velocityTracker.calculateVelocity().y
                                                    if (abs(velY) >= 220f) {
                                                        flingJobRef.getAndSet(null)?.cancel()
                                                        flingJobRef.set(scope.launch {
                                                            var lastValue = 0f
                                                            AnimationState(
                                                                initialValue = 0f,
                                                                initialVelocity = -velY
                                                            ).animateDecay(splineDecay) {
                                                                val delta = value - lastValue
                                                                lastValue = value
                                                                val consumed = demoListState.dispatchRawDelta(delta)
                                                                if (abs(delta) > 1f && abs(consumed) < 0.5f) {
                                                                    cancelAnimation()
                                                                }
                                                            }
                                                            announceStoppedListItem()
                                                        })
                                                    } else {
                                                        announceStoppedListItem()
                                                    }
                                                } else if (!isDragging && (now - downTime) < sensitivity.longPressMs) {
                                                    val hit = hitTestItem(rootPos)
                                                    if (hit != null) {
                                                        highlightedItemId = hit
                                                        val label = itemLabels[hit].orEmpty()
                                                        val isDoubleTap = hit == lastTapItemId &&
                                                            (now - lastTapTime) <= sensitivity.multiTapWindowMs
                                                        if (isDoubleTap) {
                                                            pendingPhoneTapRef.getAndSet(null)?.cancel()
                                                            lastTapItemId = null
                                                            lastTapTime = 0L
                                                            viewModel.hapticAudioEngine.vibrateGestureConfirmed()
                                                            val action = itemActions[hit]
                                                            if (action != null) {
                                                                action()
                                                            } else {
                                                                announce("Double tap: $label")
                                                            }
                                                        } else {
                                                            lastTapItemId = hit
                                                            lastTapTime = now
                                                            pendingPhoneTapRef.getAndSet(null)?.cancel()
                                                            pendingPhoneTapRef.set(scope.launch {
                                                                delay(sensitivity.multiTapWindowMs + 20L)
                                                                lastTapItemId = null
                                                                viewModel.hapticAudioEngine.vibrateTick()
                                                                announce("Single tap: $label. Double tap to open.")
                                                            })
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            .testTag("demo_phone_raw_surface")
                    ) {
                        LazyColumn(
                            state = demoListState,
                            modifier = Modifier.fillMaxSize(),
                            userScrollEnabled = false,
                            contentPadding = PaddingValues(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            when (demoScreen) {
                                DemoScreenKind.HOME -> {
                                    item {
                                        Text(
                                            text = "Drag 1 finger to explore. Single tap reads item. Double tap opens it.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    item {
                                        DemoButtonRow(
                                            label = "Open Messages",
                                            icon = Icons.Rounded.Message,
                                            testTag = "demo_btn_messages",
                                            highlighted = highlightedItemId == "home_messages",
                                            modifier = registerTarget("home_messages", "Open Messages") {
                                                demoScreen = DemoScreenKind.MESSAGES
                                                recordDemoStep("Open Messages", StepKind.OPEN_APP, "Messages")
                                            }
                                        )
                                    }
                                    item {
                                        DemoButtonRow(
                                            label = "Open Phone Dialer",
                                            icon = Icons.Rounded.Phone,
                                            testTag = "demo_btn_phone",
                                            highlighted = highlightedItemId == "home_phone",
                                            modifier = registerTarget("home_phone", "Open Phone Dialer") {
                                                demoScreen = DemoScreenKind.PHONE
                                                recordDemoStep("Open Phone", StepKind.OPEN_APP, "Phone")
                                            }
                                        )
                                    }
                                    item {
                                        DemoButtonRow(
                                            label = "Practice Scrolling List",
                                            icon = Icons.AutoMirrored.Rounded.List,
                                            testTag = "demo_btn_list",
                                            highlighted = highlightedItemId == "home_list",
                                            modifier = registerTarget("home_list", "Practice Scrolling List") {
                                                demoScreen = DemoScreenKind.LIST_PRACTICE
                                                recordDemoStep("Open List", StepKind.SPEAK_TEXT, "Opened list")
                                            }
                                        )
                                    }
                                    item {
                                        DemoButtonRow(
                                            label = "Open Demo Settings",
                                            icon = Icons.Rounded.Settings,
                                            testTag = "demo_btn_settings",
                                            highlighted = highlightedItemId == "home_settings",
                                            modifier = registerTarget("home_settings", "Open Demo Settings") {
                                                demoScreen = DemoScreenKind.SETTINGS
                                                recordDemoStep("Open Settings", StepKind.OPEN_APP, "Settings")
                                            }
                                        )
                                    }
                                    item {
                                        val torchLabel = if (demoTorchOn) "Turn Flashlight Off (Demo: ON)" else "Turn Flashlight On (Demo: OFF)"
                                        DemoButtonRow(
                                            label = torchLabel,
                                            icon = Icons.Rounded.FlashlightOn,
                                            testTag = "demo_btn_torch",
                                            highlighted = highlightedItemId == "home_torch",
                                            modifier = registerTarget("home_torch", torchLabel) {
                                                demoTorchOn = !demoTorchOn
                                                recordDemoStep(
                                                    "Turn Flashlight On/Off",
                                                    StepKind.TOGGLE_TORCH,
                                                    suggestedAction = BuiltInAction.TOGGLE_TORCH
                                                )
                                            }
                                        )
                                    }
                                    item {
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedButton(
                                                onClick = {},
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .then(
                                                        registerTarget("home_time", "Speak Time") {
                                                            recordDemoStep(
                                                                "Speak Time",
                                                                StepKind.CURRENT_TIME,
                                                                suggestedAction = BuiltInAction.CURRENT_TIME
                                                            )
                                                        }
                                                    )
                                            ) {
                                                Icon(Icons.Rounded.Schedule, contentDescription = null)
                                                Spacer(Modifier.width(6.dp))
                                                Text("Time")
                                            }
                                            OutlinedButton(
                                                onClick = {},
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 48.dp)
                                                    .then(
                                                        registerTarget("home_battery", "Speak Battery") {
                                                            recordDemoStep(
                                                                "Speak Battery",
                                                                StepKind.BATTERY_LEVEL,
                                                                suggestedAction = BuiltInAction.BATTERY_LEVEL
                                                            )
                                                        }
                                                    )
                                            ) {
                                                Icon(Icons.Rounded.BatteryChargingFull, contentDescription = null)
                                                Spacer(Modifier.width(6.dp))
                                                Text("Battery")
                                            }
                                        }
                                    }
                                }

                                DemoScreenKind.MESSAGES -> {
                                    item {
                                        Text("Drag 1 finger to hear. Double tap to send a fake practice message.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    item {
                                        val msgText = "Friend: Hello! Try double tapping Send Practice Message below."
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = if (highlightedItemId == "msg_incoming") {
                                                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                            } else {
                                                null
                                            },
                                            modifier = registerTarget("msg_incoming", msgText) {
                                                announce(msgText)
                                            }
                                        ) {
                                            Text(text = msgText, modifier = Modifier.padding(14.dp))
                                        }
                                    }
                                    item {
                                        val sendLabel = "Send Practice Message (Sent: $demoMessageSentCount)"
                                        Button(
                                            onClick = {},
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 52.dp)
                                                .then(
                                                    registerTarget("msg_send", sendLabel) {
                                                        demoMessageSentCount++
                                                        recordDemoStep("Speak Message", StepKind.SPEAK_TEXT, "Hello from demo")
                                                    }
                                                )
                                        ) {
                                            Text(sendLabel)
                                        }
                                    }
                                }

                                DemoScreenKind.PHONE -> {
                                    item {
                                        Text("Practice calling safely. No real phone call is placed.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    item {
                                        DemoButtonRow(
                                            label = "Practice Ring Sound",
                                            icon = Icons.Rounded.PlayArrow,
                                            testTag = "demo_btn_ring",
                                            highlighted = highlightedItemId == "phone_ring",
                                            modifier = registerTarget("phone_ring", "Practice Ring Sound") {
                                                recordDemoStep("Speak Hello", StepKind.SPEAK_TEXT, "Calling practice friend")
                                            }
                                        )
                                    }
                                }

                                DemoScreenKind.LIST_PRACTICE -> {
                                    item {
                                        Text(
                                            text = "Drag slowly to move a little, flick fast to coast with momentum. Stops where you lift.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    itemsIndexed(DemoPhoneCatalog.demoLongListItems) { idx, itemText ->
                                        val itemId = "list_$idx"
                                        val isHighlighted = highlightedItemId == itemId
                                        Surface(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 56.dp)
                                                .then(
                                                    registerTarget(itemId, itemText) {
                                                        announce("Opened $itemText")
                                                    }
                                                ),
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isHighlighted) {
                                                MaterialTheme.colorScheme.primaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.surfaceVariant
                                            },
                                            border = if (isHighlighted) {
                                                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                            } else {
                                                BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                            }
                                        ) {
                                            Text(
                                                text = itemText,
                                                modifier = Modifier.padding(14.dp),
                                                style = MaterialTheme.typography.bodyLarge
                                            )
                                        }
                                    }
                                }

                                DemoScreenKind.SETTINGS -> {
                                    item {
                                        val wifiLabel = "Demo Wi-Fi Switch, ${if (demoWifiOn) "ON" else "OFF"}"
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = if (highlightedItemId == "set_wifi") {
                                                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                            } else {
                                                null
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 56.dp)
                                                .then(
                                                    registerTarget("set_wifi", wifiLabel) {
                                                        demoWifiOn = !demoWifiOn
                                                        recordDemoStep("Wait 1 second", StepKind.WAIT_SECONDS, numericValue = 1)
                                                    }
                                                )
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("Demo Wi-Fi Switch", modifier = Modifier.weight(1f))
                                                Switch(checked = demoWifiOn, onCheckedChange = null)
                                            }
                                        }
                                    }
                                    item {
                                        val soundLabel = "Demo Sound Switch, ${if (demoSoundOn) "ON" else "OFF"}"
                                        Surface(
                                            shape = RoundedCornerShape(14.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = if (highlightedItemId == "set_sound") {
                                                BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
                                            } else {
                                                null
                                            },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 56.dp)
                                                .then(
                                                    registerTarget("set_sound", soundLabel) {
                                                        demoSoundOn = !demoSoundOn
                                                        recordDemoStep(
                                                            "Volume Up",
                                                            StepKind.VOLUME_UP,
                                                            suggestedAction = BuiltInAction.VOLUME_UP
                                                        )
                                                    }
                                                )
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text("Demo Sound Switch", modifier = Modifier.weight(1f))
                                                Switch(checked = demoSoundOn, onCheckedChange = null)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Mock Bottom Navigation Bar (Back & Home)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                demoScreen = DemoScreenKind.HOME
                                recordDemoStep("Go Back", StepKind.GO_BACK, suggestedAction = BuiltInAction.GO_BACK)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_nav_back")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Back")
                        }
                        OutlinedButton(
                            onClick = {
                                demoScreen = DemoScreenKind.HOME
                                recordDemoStep("Go Home", StepKind.GO_HOME, suggestedAction = BuiltInAction.GO_HOME)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("demo_nav_home")
                        ) {
                            Icon(Icons.Rounded.Home, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Home")
                        }
                    }
                }
            }
        }
    }

    // Confirm, Customise & Assign Dialog
    if (showConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showConfirmDialog = false },
            title = { Text("Save to Real Phone?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Nothing real is changed until you press Confirm. You can rename, reorder, or remove steps below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                    OutlinedTextField(
                        value = routineNameInput,
                        onValueChange = { routineNameInput = it },
                        label = { Text("Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = assignMode == "routine",
                            onClick = { assignMode = "routine" },
                            label = { Text("As Routine") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                        FilterChip(
                            selected = assignMode == "gesture",
                            onClick = { assignMode = "gesture" },
                            label = { Text("Assign Gesture") },
                            modifier = Modifier.heightIn(min = 48.dp)
                        )
                    }
                    if (assignMode == "gesture") {
                        Text("Pick gesture to run this work:", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val choices = DemoPhoneCatalog.customizableGestureChoices.take(3)
                            choices.forEach { g ->
                                FilterChip(
                                    selected = selectedGestureForAssign == g,
                                    onClick = { selectedGestureForAssign = g },
                                    label = { Text(g.displayName.take(12)) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                    recordedActions.forEachIndexed { index, rec ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${index + 1}. ${rec.label}",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    if (index > 0) {
                                        val moved = recordedActions.removeAt(index)
                                        recordedActions.add(index - 1, moved)
                                    }
                                },
                                enabled = index > 0
                            ) {
                                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move step up")
                            }
                            IconButton(
                                onClick = {
                                    if (index < recordedActions.lastIndex) {
                                        val moved = recordedActions.removeAt(index)
                                        recordedActions.add(index + 1, moved)
                                    }
                                },
                                enabled = index < recordedActions.lastIndex
                            ) {
                                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move step down")
                            }
                            IconButton(onClick = { recordedActions.removeAt(index) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Remove step")
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val finalSteps = DemoPhoneCatalog.buildRoutineSteps(recordedActions)
                        if (finalSteps.isNotEmpty()) {
                            val cleanName = routineNameInput.trim().ifBlank { "My Demo Routine" }
                            val routineId = "rt_demo_${System.currentTimeMillis()}"
                            val savedId = viewModel.saveStepRoutine(cleanName, finalSteps, explicitId = routineId) ?: routineId
                            if (assignMode == "gesture") {
                                val singleAction = DemoPhoneCatalog.singleBuiltInActionOrNull(recordedActions)
                                if (singleAction != null) {
                                    viewModel.saveGestureBinding(
                                        GestureBinding(
                                            gestureId = selectedGestureForAssign.id,
                                            actionId = singleAction.id
                                        )
                                    )
                                } else {
                                    viewModel.saveGestureBinding(
                                        GestureBinding(
                                            gestureId = selectedGestureForAssign.id,
                                            actionId = BuiltInAction.NONE.id,
                                            targetLabel = cleanName,
                                            targetValue = savedId,
                                            isCustomRoutine = true
                                        )
                                    )
                                }
                            }
                            announce("Confirmed and saved $cleanName to your real phone.")
                        }
                        recordedActions.clear()
                        showConfirmDialog = false
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("demo_confirm_save")
                ) {
                    Text("Confirm & Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showConfirmDialog = false
                        announce("Cancelled. Nothing real was changed.")
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun DemoButtonRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    testTag: String,
    highlighted: Boolean = false,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        color = if (highlighted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        border = BorderStroke(
            width = if (highlighted) 2.dp else 1.dp,
            color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(label, style = MaterialTheme.typography.titleSmall)
        }
    }
}
