package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AutomationRoutine
import com.example.data.model.GestureBinding
import com.example.data.model.GestureType
import com.example.data.model.RoutineStep
import com.example.data.model.StepKind
import com.example.data.model.TouchRecordAction
import com.example.ui.MainViewModel
import com.example.ui.components.AccessibleActionCard
import com.example.ui.components.SectionHeading
import java.util.UUID
import kotlin.math.hypot

@Composable
fun AutomationsScreen(
    viewModel: MainViewModel,
    onOpenExtensionBuilder: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecordingRoutine.collectAsStateWithLifecycle()
    val recordedEvents by viewModel.recordedEvents.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Record Mode, 1 = Build by Steps
    var routineNameInput by remember { mutableStateOf("") }
    var assignTargetRoutine by remember { mutableStateOf<AutomationRoutine?>(null) }

    // Step Builder state
    val draftSteps = remember { mutableStateListOf<RoutineStep>() }
    var stepPickerOpen by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "No-Code Routines",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Combine everyday actions into one custom shortcut—no coding needed. Assign it to any gesture or voice phrase.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            AccessibleActionCard(
                title = "Build Extension by Chat",
                subtitle = "Explain in simple Telugu or English. App builds, tests step by step, and saves—no code shown.",
                icon = Icons.Rounded.Chat,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenExtensionBuilder,
                testTag = "automations_open_extension_builder"
            )
        }

        // Mode switcher
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilterChip(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    label = { Text("A) Record Touches") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("automation_tab_record")
                )
                FilterChip(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    label = { Text("B) Build by Steps") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("automation_tab_steps")
                )
            }
        }

        // A) Record Mode
        item {
            AnimatedVisibility(visible = selectedTab == 0) {
                RecordModePanel(
                    isRecording = isRecording,
                    recordedCount = recordedEvents.size,
                    lastTouchText = recordedEvents.lastOrNull()?.let {
                        "${it.action.name} at ${it.startXPercent.toInt()}%, ${it.startYPercent.toInt()}% (${it.appLabel.ifBlank { "Screen" }})"
                    } ?: "No touches captured yet",
                    routineName = routineNameInput,
                    onNameChange = { routineNameInput = it },
                    onStart = { viewModel.startRecordingTouches() },
                    onCancel = { viewModel.cancelRecording() },
                    onSave = {
                        viewModel.saveRecordedRoutine(routineNameInput)
                        routineNameInput = ""
                    },
                    onPadTouch = { action, sx, sy, ex, ey ->
                        viewModel.recordPadTouch(action, sx, sy, ex, ey)
                    }
                )
            }
        }

        // B) Build by Steps
        item {
            AnimatedVisibility(visible = selectedTab == 1) {
                BuildByStepsPanel(
                    routineName = routineNameInput,
                    onNameChange = { routineNameInput = it },
                    steps = draftSteps,
                    onAddStepClick = { stepPickerOpen = true },
                    onRemoveStep = { index -> draftSteps.removeAt(index) },
                    onSave = {
                        viewModel.saveStepRoutine(routineNameInput, draftSteps.toList())
                        draftSteps.clear()
                        routineNameInput = ""
                    }
                )
            }
        }

        item { SectionHeading("My Saved Routines (${routines.size})") }

        if (routines.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "No routines saved yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Record your touches or add simple steps like \"Open App: Phone\" and \"Wait 2 seconds\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(routines, key = { it.id }) { routine ->
                SavedRoutineCard(
                    routine = routine,
                    onRun = { viewModel.runRoutine(routine) },
                    onAssignGesture = { assignTargetRoutine = routine },
                    onDelete = { viewModel.deleteRoutine(routine.id) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (stepPickerOpen) {
        StepPickerDialog(
            onDismiss = { stepPickerOpen = false },
            onAddStep = { step ->
                draftSteps.add(step)
                stepPickerOpen = false
            }
        )
    }

    assignTargetRoutine?.let { routine ->
        AssignRoutineToGestureDialog(
            routineName = routine.name,
            onDismiss = { assignTargetRoutine = null },
            onSelectGesture = { gesture ->
                viewModel.saveGestureBinding(
                    GestureBinding(
                        gestureId = gesture.id,
                        actionId = "custom_routine",
                        targetLabel = routine.name,
                        targetValue = routine.id,
                        isCustomRoutine = true
                    )
                )
                assignTargetRoutine = null
            }
        )
    }
}

@Composable
private fun RecordModePanel(
    isRecording: Boolean,
    recordedCount: Int,
    lastTouchText: String,
    routineName: String,
    onNameChange: (String) -> Unit,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onSave: () -> Unit,
    onPadTouch: (TouchRecordAction, Float, Float, Float, Float) -> Unit
) {
    var padSize by remember { mutableStateOf(IntSize(1, 1)) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isRecording) 2.dp else 1.dp,
            color = if (isRecording) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isRecording) "Recording in progress ($recordedCount touches)" else "Record Your Touches",
                style = MaterialTheme.typography.titleMedium,
                color = if (isRecording) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "Tap Start Recording, then tap/swipe on the pad below or switch to any app (while Accessibility Service is On) to record real clicks.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!isRecording) {
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .testTag("start_recording_button"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                ) {
                    Icon(Icons.Rounded.FiberManualRecord, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Start Recording")
                }
            } else {
                // Interactive Record Touch Pad
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(170.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .onSizeChanged { padSize = it }
                        .pointerInput(padSize) {
                            awaitPointerEventScope {
                                while (true) {
                                    val down = awaitPointerEvent()
                                    val first = down.changes.firstOrNull { it.pressed } ?: continue
                                    val sx = first.position.x
                                    val sy = first.position.y
                                    var ex = sx
                                    var ey = sy
                                    val t0 = System.currentTimeMillis()
                                    while (true) {
                                        val ev = awaitPointerEvent()
                                        val active = ev.changes.firstOrNull { it.pressed }
                                        if (active == null) break
                                        ex = active.position.x
                                        ey = active.position.y
                                        ev.changes.forEach { it.consume() }
                                    }
                                    val dur = System.currentTimeMillis() - t0
                                    val dist = hypot(ex - sx, ey - sy)
                                    val w = padSize.width.coerceAtLeast(1).toFloat()
                                    val h = padSize.height.coerceAtLeast(1).toFloat()
                                    val action = when {
                                        dist > 70f -> TouchRecordAction.SWIPE
                                        dur > 480L -> TouchRecordAction.LONG_PRESS
                                        else -> TouchRecordAction.TAP
                                    }
                                    onPadTouch(action, (sx / w) * 100f, (sy / h) * 100f, (ex / w) * 100f, (ey / h) * 100f)
                                }
                            }
                        }
                        .testTag("record_touch_pad"),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Rounded.TouchApp, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Tap, Hold, or Swipe Here",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = lastTouchText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedTextField(
                    value = routineName,
                    onValueChange = onNameChange,
                    label = { Text("Give this routine a simple name") },
                    placeholder = { Text("Example: Call Amma") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                    ) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = onSave,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .testTag("stop_save_recording_button"),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.tertiary)
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Stop & Save")
                    }
                }
            }
        }
    }
}

@Composable
private fun BuildByStepsPanel(
    routineName: String,
    onNameChange: (String) -> Unit,
    steps: List<RoutineStep>,
    onAddStepClick: () -> Unit,
    onRemoveStep: (Int) -> Unit,
    onSave: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Build Step by Step",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            OutlinedTextField(
                value = routineName,
                onValueChange = onNameChange,
                label = { Text("Routine Name") },
                placeholder = { Text("Example: Open YouTube and play songs") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("step_routine_name_input")
            )

            steps.forEachIndexed { idx, step ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = step.plainSummary(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { onRemoveStep(idx) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Remove step ${idx + 1}", tint = MaterialTheme.colorScheme.tertiary)
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onAddStepClick,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("add_routine_step_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Add Step")
                }
                Button(
                    onClick = onSave,
                    enabled = steps.isNotEmpty(),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("save_step_routine_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text("Save Routine")
                }
            }
        }
    }
}

@Composable
private fun SavedRoutineCard(
    routine: AutomationRoutine,
    onRun: () -> Unit,
    onAssignGesture: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "${routine.name}. ${if (routine.isRecorded) "${routine.recordedTouches.size} recorded touches" else "${routine.steps.size} steps"}."
            },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = routine.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (routine.isRecorded) {
                            "Recorded • ${routine.recordedTouches.size} touches"
                        } else {
                            "Steps • ${routine.steps.size} actions"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Delete routine ${routine.name}", tint = MaterialTheme.colorScheme.tertiary)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onRun,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("run_routine_${routine.id}"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Run Now")
                }
                OutlinedButton(
                    onClick = onAssignGesture,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Set Gesture")
                }
            }
        }
    }
}

@Composable
private fun StepPickerDialog(
    onDismiss: () -> Unit,
    onAddStep: (RoutineStep) -> Unit
) {
    var search by remember { mutableStateOf("") }
    var chosenKind by remember { mutableStateOf<StepKind?>(null) }
    var textInput by remember { mutableStateOf("") }
    var secondsInput by remember { mutableIntStateOf(2) }
    var xPct by remember { mutableFloatStateOf(50f) }
    var yPct by remember { mutableFloatStateOf(50f) }

    if (chosenKind != null) {
        val kind = chosenKind!!
        AlertDialog(
            onDismissRequest = { chosenKind = null },
            title = { Text(kind.label) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(kind.hint, style = MaterialTheme.typography.bodyMedium)
                    if (kind.needsTextValue) {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it },
                            label = { Text("Details") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (kind.needsNumberValue) {
                        Text("Wait: $secondsInput seconds")
                        Slider(
                            value = secondsInput.toFloat(),
                            onValueChange = { secondsInput = it.toInt() },
                            valueRange = 1f..15f,
                            steps = 13
                        )
                    }
                    if (kind.needsCoordinates) {
                        Text("Left to Right: ${xPct.toInt()}%")
                        Slider(value = xPct, onValueChange = { xPct = it }, valueRange = 5f..95f)
                        Text("Top to Bottom: ${yPct.toInt()}%")
                        Slider(value = yPct, onValueChange = { yPct = it }, valueRange = 5f..95f)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onAddStep(
                            RoutineStep(
                                id = UUID.randomUUID().toString(),
                                kindId = kind.id,
                                displayValue = textInput.trim(),
                                numericValue = secondsInput,
                                xPercent = xPct,
                                yPercent = yPct
                            )
                        )
                    }
                ) { Text("Add Step") }
            },
            dismissButton = {
                TextButton(onClick = { chosenKind = null }) { Text("Back") }
            }
        )
        return
    }

    val filtered = remember(search) {
        val q = search.trim().lowercase()
        StepKind.entries.filter {
            q.isEmpty() || it.label.lowercase().contains(q) || it.hint.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a Simple Step") },
        text = {
            Column(modifier = Modifier.heightIn(max = 380.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search steps") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(filtered, key = { it.id }) { kind ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    if (!kind.needsTextValue && !kind.needsNumberValue && !kind.needsCoordinates) {
                                        onAddStep(RoutineStep(id = UUID.randomUUID().toString(), kindId = kind.id))
                                    } else {
                                        textInput = ""
                                        chosenKind = kind
                                    }
                                },
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(kind.label, style = MaterialTheme.typography.titleMedium)
                                Text(kind.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun AssignRoutineToGestureDialog(
    routineName: String,
    onDismiss: () -> Unit,
    onSelectGesture: (GestureType) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Assign \"$routineName\" to Gesture") },
        text = {
            LazyColumn(
                modifier = Modifier.heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items(GestureType.entries, key = { it.id }) { gesture ->
                    TextButton(
                        onClick = { onSelectGesture(gesture) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                    ) {
                        Text(gesture.displayName, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
