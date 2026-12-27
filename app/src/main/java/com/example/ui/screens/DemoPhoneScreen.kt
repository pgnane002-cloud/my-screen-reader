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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
import com.example.ui.MainViewModel
import com.example.ui.theme.StatusActiveGreen
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicReference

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
    val settings by viewModel.speechSettings.collectAsStateWithLifecycle()
    val sensitivity = GestureSensitivity.fromId(settings.gestureSensitivityId)

    // Dedicated gesture engine so demo practice never interferes with live accessibility service
    val demoEngine = remember { GestureRecognitionEngine() }
    demoEngine.sensitivity = sensitivity
    val pendingTapRef = remember { AtomicReference<Job?>(null) }

    // 0 = Guided Gesture Tutorial, 1 = Practice Phone & Record
    var activeTab by remember { mutableIntStateOf(0) }
    var lessonIndex by remember { mutableIntStateOf(0) }
    val completedLessonIds = remember { mutableStateListOf<String>() }
    var lastSpokenFeedback by remember { mutableStateOf("Tap Read Lesson or try the gesture in the box below.") }

    // Mock phone safe state (changes NOTHING on the real phone)
    var demoScreen by remember { mutableStateOf(DemoScreenKind.HOME) }
    var demoTorchOn by remember { mutableStateOf(false) }
    var demoWifiOn by remember { mutableStateOf(true) }
    var demoSoundOn by remember { mutableStateOf(true) }
    var demoListOffset by remember { mutableIntStateOf(0) }
    var demoMessageSentCount by remember { mutableIntStateOf(0) }

    // Recording state
    var isRecording by remember { mutableStateOf(false) }
    val recordedActions = remember { mutableStateListOf<DemoActionRecord>() }
    var showConfirmDialog by remember { mutableStateOf(false) }
    var routineNameInput by remember { mutableStateOf("My Demo Routine") }
    var assignMode by remember { mutableStateOf("routine") } // "routine" or "gesture"
    var selectedGestureForAssign by remember { mutableStateOf(GestureType.L_SHAPE) }

    DisposableEffect(Unit) {
        viewModel.speak("Tutorial and Demo Phone opened. Safe practice mode. Nothing real changes until you confirm.")
        onDispose {
            pendingTapRef.getAndSet(null)?.cancel()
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

            // Interactive Gesture Practice Pad
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .pointerInput(sensitivity, density, lessonIndex) {
                        awaitPointerEventScope {
                            while (true) {
                                val event = awaitPointerEvent()
                                val now = System.currentTimeMillis()
                                var anyPressed = false
                                for (change in event.changes) {
                                    val idInt = change.id.value.toInt()
                                    val pos = change.position
                                    when {
                                        change.pressed && !change.previousPressed -> {
                                            pendingTapRef.getAndSet(null)?.cancel()
                                            demoEngine.beginPointer(idInt, pos.x, pos.y, now)
                                        }
                                        change.pressed && change.previousPressed -> {
                                            demoEngine.movePointer(idInt, pos.x, pos.y, now)
                                        }
                                        !change.pressed && change.previousPressed -> {
                                            demoEngine.endPointer(idInt, pos.x, pos.y, now)
                                        }
                                    }
                                    if (change.pressed) anyPressed = true
                                    change.consume()
                                }
                                if (!anyPressed) {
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
                    Text(
                        text = "Safe zone — real phone actions will not run.",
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

                    // Mock Screen Body
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentPadding = PaddingValues(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        when (demoScreen) {
                            DemoScreenKind.HOME -> {
                                item {
                                    Text(
                                        text = "Tap any demo button below. Real phone settings never change.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                item {
                                    DemoButtonRow("Open Messages", Icons.Rounded.Message, "demo_btn_messages") {
                                        demoScreen = DemoScreenKind.MESSAGES
                                        recordDemoStep("Open Messages", StepKind.OPEN_APP, "Messages")
                                    }
                                }
                                item {
                                    DemoButtonRow("Open Phone Dialer", Icons.Rounded.Phone, "demo_btn_phone") {
                                        demoScreen = DemoScreenKind.PHONE
                                        recordDemoStep("Open Phone", StepKind.OPEN_APP, "Phone")
                                    }
                                }
                                item {
                                    DemoButtonRow("Practice Scrolling List", Icons.AutoMirrored.Rounded.List, "demo_btn_list") {
                                        demoScreen = DemoScreenKind.LIST_PRACTICE
                                        demoListOffset = 0
                                        recordDemoStep("Open List", StepKind.SPEAK_TEXT, "Opened list")
                                    }
                                }
                                item {
                                    DemoButtonRow("Open Demo Settings", Icons.Rounded.Settings, "demo_btn_settings") {
                                        demoScreen = DemoScreenKind.SETTINGS
                                        recordDemoStep("Open Settings", StepKind.OPEN_APP, "Settings")
                                    }
                                }
                                item {
                                    DemoButtonRow(
                                        if (demoTorchOn) "Turn Flashlight Off (Demo: ON)" else "Turn Flashlight On (Demo: OFF)",
                                        Icons.Rounded.FlashlightOn,
                                        "demo_btn_torch"
                                    ) {
                                        demoTorchOn = !demoTorchOn
                                        recordDemoStep(
                                            "Turn Flashlight On/Off",
                                            StepKind.TOGGLE_TORCH,
                                            suggestedAction = BuiltInAction.TOGGLE_TORCH
                                        )
                                    }
                                }
                                item {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                recordDemoStep(
                                                    "Speak Time",
                                                    StepKind.CURRENT_TIME,
                                                    suggestedAction = BuiltInAction.CURRENT_TIME
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Rounded.Schedule, contentDescription = null)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Time")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                recordDemoStep(
                                                    "Speak Battery",
                                                    StepKind.BATTERY_LEVEL,
                                                    suggestedAction = BuiltInAction.BATTERY_LEVEL
                                                )
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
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
                                    Text("Sample friend chat (fake practice message, not real).", style = MaterialTheme.typography.bodySmall)
                                }
                                item {
                                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                                        Text(
                                            text = "Friend: Hello! Try pressing Send Practice Message below.",
                                            modifier = Modifier.padding(14.dp)
                                        )
                                    }
                                }
                                item {
                                    Button(
                                        onClick = {
                                            demoMessageSentCount++
                                            recordDemoStep("Speak Message", StepKind.SPEAK_TEXT, "Hello from demo")
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                    ) {
                                        Text("Send Practice Message (Sent: $demoMessageSentCount)")
                                    }
                                }
                            }

                            DemoScreenKind.PHONE -> {
                                item {
                                    Text("Practice calling safely. No real phone call is placed.", style = MaterialTheme.typography.bodySmall)
                                }
                                item {
                                    DemoButtonRow("Practice Ring Sound", Icons.Rounded.PlayArrow, "demo_btn_ring") {
                                        recordDemoStep("Speak Hello", StepKind.SPEAK_TEXT, "Calling practice friend")
                                    }
                                }
                            }

                            DemoScreenKind.LIST_PRACTICE -> {
                                item {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(
                                            onClick = {
                                                demoListOffset = (demoListOffset - 4).coerceAtLeast(0)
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
                                        ) { Text("Scroll Up") }
                                        Button(
                                            onClick = {
                                                val maxOffset = (DemoPhoneCatalog.demoLongListItems.size - 5).coerceAtLeast(0)
                                                demoListOffset = (demoListOffset + 4).coerceAtMost(maxOffset)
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
                                        ) { Text("Scroll Down") }
                                    }
                                }
                                val slice = DemoPhoneCatalog.demoLongListItems.drop(demoListOffset).take(5)
                                itemsIndexed(slice) { idx, itemText ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 52.dp)
                                            .clickable(role = Role.Button) {
                                                announce("Selected $itemText")
                                            },
                                        shape = RoundedCornerShape(12.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant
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
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Demo Wi-Fi Switch", modifier = Modifier.weight(1f))
                                        Switch(
                                            checked = demoWifiOn,
                                            onCheckedChange = {
                                                demoWifiOn = it
                                                recordDemoStep("Wait 1 second", StepKind.WAIT_SECONDS, numericValue = 1)
                                            }
                                        )
                                    }
                                }
                                item {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text("Demo Sound Switch", modifier = Modifier.weight(1f))
                                        Switch(
                                            checked = demoSoundOn,
                                            onCheckedChange = {
                                                demoSoundOn = it
                                                recordDemoStep(
                                                    "Volume Up",
                                                    StepKind.VOLUME_UP,
                                                    suggestedAction = BuiltInAction.VOLUME_UP
                                                )
                                            }
                                        )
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
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
