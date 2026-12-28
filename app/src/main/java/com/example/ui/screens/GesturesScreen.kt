package com.example.ui.screens

import android.content.Intent
import android.graphics.PointF
import android.net.Uri
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.ActionCategory
import com.example.data.model.AutomationRoutine
import com.example.data.model.BuiltInAction
import com.example.data.model.ContactPersonItem
import com.example.data.model.GestureBinding
import com.example.data.model.GestureCategory
import com.example.data.model.GestureSensitivity
import com.example.data.model.GestureType
import com.example.data.model.InstalledAppItem
import com.example.data.model.VoiceCommandBinding
import com.example.ui.MainViewModel
import com.example.ui.components.AccessibleActionCard
import com.example.ui.components.SectionHeading
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference

@Composable
fun GesturesScreen(
    viewModel: MainViewModel,
    onOpenGestureTest: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bindings by viewModel.gestureBindings.collectAsStateWithLifecycle()
    val speechSettings by viewModel.speechSettings.collectAsStateWithLifecycle()
    val voiceCommands by viewModel.voiceCommands.collectAsStateWithLifecycle()
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val installedApps by viewModel.installedApps.collectAsStateWithLifecycle()
    val contacts by viewModel.contacts.collectAsStateWithLifecycle()
    val lastDetected by viewModel.lastDetectedGestureLabel.collectAsStateWithLifecycle()
    val sensitivity = GestureSensitivity.fromId(speechSettings.gestureSensitivityId)

    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf<GestureCategory?>(null) }
    var showOnlyEmpty by remember { mutableStateOf(false) }
    var editingGesture by remember { mutableStateOf<GestureType?>(null) }
    var showAddVoiceDialog by remember { mutableStateOf(false) }
    var editingVoiceCommand by remember { mutableStateOf<VoiceCommandBinding?>(null) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val content = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
            }
            if (!content.isNullOrBlank()) {
                viewModel.importProfileJson(content)
            }
        }
    }

    fun isBindingEmpty(binding: GestureBinding?): Boolean {
        return binding == null || (!binding.isCustomRoutine &&
            (binding.actionId.isBlank() || binding.actionId == BuiltInAction.NONE.id))
    }

    val emptyGestureCount = remember(bindings) {
        GestureType.entries.count { isBindingEmpty(bindings[it.id]) }
    }

    val filteredGestures = remember(searchQuery, selectedCategory, showOnlyEmpty, bindings) {
        GestureType.entries.filter { gesture ->
            val emptyMatch = !showOnlyEmpty || isBindingEmpty(bindings[gesture.id])
            val catMatch = selectedCategory == null || gesture.category == selectedCategory
            val q = searchQuery.trim().lowercase()
            val actionName = viewModel.bindingLabel(bindings[gesture.id]).lowercase()
            val queryMatch = q.isEmpty() ||
                gesture.displayName.lowercase().contains(q) ||
                gesture.description.lowercase().contains(q) ||
                actionName.contains(q)
            emptyMatch && catMatch && queryMatch
        }
    }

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
                    text = "Custom Gestures",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "No gesture is fixed. Pick any touch, shape, shake, or voice phrase and choose what it does.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Import / Export / Reset controls
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { viewModel.shareExportedJson() },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("gestures_export_json"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Export", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("gestures_import_json"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Import", maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = {
                        viewModel.speak("Reset gestures to default? Please confirm.")
                        showResetConfirmDialog = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("gestures_reset_defaults"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Reset gestures to default", maxLines = 1)
                }
            }
        }

        // Full-Screen Gesture Practice / Test Mode entry
        item {
            AccessibleActionCard(
                title = "Test My Gestures",
                subtitle = "Full-screen practice pad. Speaks fingers counted & assigned action without running it.",
                icon = Icons.Rounded.TouchApp,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenGestureTest,
                testTag = "gestures_open_test_mode"
            )
        }

        // Gesture Sensitivity Selector
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Gesture Sensitivity", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = sensitivity.description,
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
                                    viewModel.speak("Gesture sensitivity set to ${option.displayName}. ${option.description}")
                                },
                                label = { Text(option.displayName) },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("gestures_sensitivity_${option.id}")
                            )
                        }
                    }
                }
            }
        }

        // Interactive live Gesture Test Pad
        item {
            GestureTestPad(
                lastResult = lastDetected,
                sensitivity = sensitivity,
                onGestureClassified = { viewModel.triggerDetectedGesture(it) },
                viewModel = viewModel
            )
        }

        // Search bar
        item {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("gestures_search_input"),
                placeholder = { Text("Search gestures or actions") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )
        }

        // Category chips
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == null && !showOnlyEmpty,
                    onClick = {
                        selectedCategory = null
                        showOnlyEmpty = false
                    },
                    label = { Text("All (${GestureType.entries.size})") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
                FilterChip(
                    selected = showOnlyEmpty,
                    onClick = {
                        showOnlyEmpty = !showOnlyEmpty
                        if (showOnlyEmpty) selectedCategory = null
                    },
                    label = { Text("Empty ($emptyGestureCount)") },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("gestures_filter_empty")
                )
                FilterChip(
                    selected = selectedCategory == GestureCategory.MULTI_FINGER,
                    onClick = {
                        showOnlyEmpty = false
                        selectedCategory = GestureCategory.MULTI_FINGER
                    },
                    label = { Text("Multi-Finger") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == GestureCategory.SINGLE_TOUCH,
                    onClick = {
                        showOnlyEmpty = false
                        selectedCategory = GestureCategory.SINGLE_TOUCH
                    },
                    label = { Text("1-Finger") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
                FilterChip(
                    selected = selectedCategory == GestureCategory.SWIPE_PATTERNS,
                    onClick = {
                        showOnlyEmpty = false
                        selectedCategory = GestureCategory.SWIPE_PATTERNS
                    },
                    label = { Text("Back & Forth") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
                FilterChip(
                    selected = selectedCategory == GestureCategory.SHAPES,
                    onClick = {
                        showOnlyEmpty = false
                        selectedCategory = GestureCategory.SHAPES
                    },
                    label = { Text("Shapes") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedCategory == GestureCategory.PHONE_MOTION,
                    onClick = {
                        showOnlyEmpty = false
                        selectedCategory = GestureCategory.PHONE_MOTION
                    },
                    label = { Text("Motion") },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        item { SectionHeading("Gesture Assignments (${filteredGestures.size})") }

        items(filteredGestures, key = { it.id }) { gesture ->
            val currentBinding = bindings[gesture.id]
            val isEmpty = isBindingEmpty(currentBinding)
            val assignedLabel = viewModel.bindingLabel(currentBinding)
            val dashColor = MaterialTheme.colorScheme.primary
            val cardShape = RoundedCornerShape(18.dp)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 68.dp)
                    .then(
                        if (isEmpty) {
                            Modifier.drawBehind {
                                drawRoundRect(
                                    color = dashColor.copy(alpha = 0.65f),
                                    cornerRadius = CornerRadius(18.dp.toPx(), 18.dp.toPx()),
                                    style = Stroke(
                                        width = 2.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f), 0f)
                                    )
                                )
                            }
                        } else {
                            Modifier
                        }
                    )
                    .clip(cardShape)
                    .clickable(role = Role.Button) {
                        viewModel.refreshContacts()
                        if (isEmpty) {
                            viewModel.speak("Empty box for ${gesture.displayName}. Choose what you want this gesture to do.")
                        }
                        editingGesture = gesture
                    }
                    .semantics {
                        contentDescription = if (isEmpty) {
                            "${gesture.displayName}. Empty box, not assigned yet. Double tap to pick what you want this gesture to do."
                        } else {
                            "${gesture.displayName}. Currently runs $assignedLabel. Tap to change."
                        }
                    }
                    .testTag("gesture_row_${gesture.id}"),
                color = if (isEmpty) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = if (isEmpty) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = cardShape
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isEmpty) Icons.Rounded.Add else Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = if (isEmpty) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = gesture.displayName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = gesture.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (isEmpty) {
                                "Empty box — tap to assign what you want"
                            } else {
                                "Runs: $assignedLabel"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isEmpty) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Voice Commands Section
        item {
            Spacer(Modifier.height(8.dp))
            SectionHeading("Voice Commands (${voiceCommands.size})")
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Assign any Telugu or English phrase to a function, routine, gesture, or app. Example: \"ఇంటికి వెళ్ళు\", \"టార్చ్ ఆన్\", \"యూట్యూబ్ తెరువు\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        viewModel.refreshContacts()
                        viewModel.refreshInstalledApps()
                        editingVoiceCommand = null
                        showAddVoiceDialog = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("add_voice_command_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Add Phrase")
                }
                OutlinedButton(
                    onClick = { viewModel.startVoiceCommandListener() },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("listen_voice_command_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Listen Now")
                }
            }
        }

        items(voiceCommands, key = { it.id }) { vc ->
            val actionText = viewModel.voiceCommandActionLabel(vc)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "\"${vc.phrase}\"",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Runs: $actionText",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = {
                            viewModel.refreshContacts()
                            viewModel.refreshInstalledApps()
                            editingVoiceCommand = vc
                            showAddVoiceDialog = true
                        },
                        modifier = Modifier.testTag("edit_voice_${vc.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit voice command ${vc.phrase}",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = { viewModel.deleteVoiceCommand(vc.id) },
                        modifier = Modifier.testTag("delete_voice_${vc.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = "Delete voice command ${vc.phrase}",
                            tint = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    editingGesture?.let { gesture ->
        ActionPickerDialog(
            title = "Choose action for ${gesture.displayName}",
            routines = routines,
            installedApps = installedApps,
            contacts = contacts,
            onDismiss = { editingGesture = null },
            onSelectBuiltIn = { action, targetValue, targetLabel ->
                viewModel.saveGestureBinding(
                    GestureBinding(
                        gestureId = gesture.id,
                        actionId = action.id,
                        targetLabel = targetLabel,
                        targetValue = targetValue,
                        isCustomRoutine = false
                    )
                )
                editingGesture = null
            },
            onSelectRoutine = { routine ->
                viewModel.saveGestureBinding(
                    GestureBinding(
                        gestureId = gesture.id,
                        actionId = "custom_routine",
                        targetLabel = routine.name,
                        targetValue = routine.id,
                        isCustomRoutine = true
                    )
                )
                editingGesture = null
            }
        )
    }

    if (showAddVoiceDialog) {
        val currentEdit = editingVoiceCommand
        VoiceCommandDialog(
            existing = currentEdit,
            languageCode = speechSettings.languageCode,
            routines = routines,
            installedApps = installedApps,
            contacts = contacts,
            gestureBindings = bindings,
            viewModel = viewModel,
            onDismiss = {
                showAddVoiceDialog = false
                editingVoiceCommand = null
            },
            onSave = { phrase, actionId, targetVal, targetLbl, isRoutine, isGesture ->
                val isEdit = currentEdit != null
                viewModel.saveVoiceCommand(
                    VoiceCommandBinding(
                        id = currentEdit?.id ?: "vc_${UUID.randomUUID().toString().take(8)}",
                        phrase = phrase.trim(),
                        actionId = actionId,
                        targetValue = targetVal,
                        targetLabel = targetLbl,
                        isCustomRoutine = isRoutine,
                        isGesture = isGesture
                    ),
                    isEdit = isEdit
                )
                showAddVoiceDialog = false
                editingVoiceCommand = null
            }
        )
    }

    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            title = { Text("Reset gestures to default?") },
            text = {
                Text(
                    "All gestures will return to their default actions (1-finger right/left items, up/down scrolling, up-then-down Direct Swipe Down, down-then-up Direct Swipe Up, left-then-right/right-then-left page scroll, 2-finger dual reading controls A and B, and 3-finger swipes empty). Your saved routines and voice commands will be kept."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.resetGestures()
                        showResetConfirmDialog = false
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("gestures_reset_confirm")
                ) {
                    Text("Reset")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetConfirmDialog = false },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("gestures_reset_cancel")
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun GestureTestPad(
    lastResult: String,
    sensitivity: GestureSensitivity,
    onGestureClassified: (GestureType) -> Unit,
    viewModel: MainViewModel
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current.density
    val activePathPoints = remember { mutableStateListOf<Offset>() }
    var pathVersion by remember { mutableStateOf(0) }
    val pendingTapRef = remember { AtomicReference<Job?>(null) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val surfaceColor = MaterialTheme.colorScheme.surfaceVariant

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = surfaceColor,
        border = BorderStroke(1.5.dp, primaryColor.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = "Quick Trigger Pad",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = lastResult,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.background)
                    .pointerInput(sensitivity, density) {
                        val engine = viewModel.gestureRecognitionEngine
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
                                            engine.beginPointer(idInt, pos.x, pos.y, now)
                                        }
                                        change.pressed && change.previousPressed -> {
                                            engine.movePointer(idInt, pos.x, pos.y, now)
                                        }
                                        !change.pressed && change.previousPressed -> {
                                            engine.endPointer(idInt, pos.x, pos.y, now)
                                        }
                                    }
                                    if (change.pressed) {
                                        anyPressed = true
                                        activePathPoints.add(pos)
                                    }
                                    change.consume()
                                }
                                pathVersion++

                                // Strictly wait until ALL fingers are lifted before deciding
                                if (!anyPressed) {
                                    val result = engine.finalizeIfAllLifted(now, density)
                                    if (result != null) {
                                        if (result.isPendingMultiTap) {
                                            pendingTapRef.getAndSet(null)?.cancel()
                                            pendingTapRef.set(scope.launch {
                                                delay(sensitivity.multiTapWindowMs + 25L)
                                                val settled = engine.consumePendingTap(System.currentTimeMillis())
                                                settled?.gesture?.let(onGestureClassified)
                                            })
                                        } else {
                                            pendingTapRef.getAndSet(null)?.cancel()
                                            result.gesture?.let(onGestureClassified)
                                        }
                                    }
                                    activePathPoints.clear()
                                    pathVersion++
                                }
                            }
                        }
                    }
                    .testTag("gesture_test_pad"),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    // Read pathVersion so Canvas redraws live
                    @Suppress("UNUSED_EXPRESSION")
                    pathVersion
                    if (activePathPoints.size >= 2) {
                        val p = Path().apply {
                            moveTo(activePathPoints.first().x, activePathPoints.first().y)
                            for (i in 1 until activePathPoints.size) {
                                lineTo(activePathPoints[i].x, activePathPoints[i].y)
                            }
                        }
                        drawPath(
                            path = p,
                            color = primaryColor,
                            style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }
                }
                if (activePathPoints.isEmpty()) {
                    Text(
                        text = "Tap, swipe, draw Circle, L, V, or Checkmark here",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun ActionPickerDialog(
    title: String,
    routines: List<AutomationRoutine>,
    installedApps: List<InstalledAppItem>,
    contacts: List<ContactPersonItem>,
    onDismiss: () -> Unit,
    onSelectBuiltIn: (BuiltInAction, String, String) -> Unit,
    onSelectRoutine: (AutomationRoutine) -> Unit,
    gestureBindings: Map<String, GestureBinding>? = null,
    onSelectGesture: ((GestureType) -> Unit)? = null
) {
    var query by remember { mutableStateOf("") }
    var pendingAppPickFor by remember { mutableStateOf<BuiltInAction?>(null) }
    var pendingContactPickFor by remember { mutableStateOf<BuiltInAction?>(null) }
    var whatsappMessage by remember { mutableStateOf("Hello") }

    if (pendingAppPickFor != null) {
        val action = pendingAppPickFor!!
        val apps = remember(query, installedApps) {
            installedApps.filter { query.isBlank() || it.label.contains(query, ignoreCase = true) }
        }
        AlertDialog(
            onDismissRequest = { pendingAppPickFor = null },
            title = { Text("Pick an App to Open") },
            text = {
                Column(modifier = Modifier.heightIn(max = 360.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search installed apps") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(apps, key = { it.packageName }) { app ->
                            TextButton(
                                onClick = {
                                    onSelectBuiltIn(action, app.packageName, app.label)
                                    pendingAppPickFor = null
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Text(app.label, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingAppPickFor = null }) { Text("Back") }
            }
        )
        return
    }

    if (pendingContactPickFor != null) {
        val action = pendingContactPickFor!!
        val filteredContacts = remember(query, contacts) {
            contacts.filter {
                query.isBlank() || it.name.contains(query, ignoreCase = true) || it.phoneNumber.contains(query)
            }
        }
        AlertDialog(
            onDismissRequest = { pendingContactPickFor = null },
            title = { Text(if (action == BuiltInAction.SEND_WHATSAPP) "Pick Person for WhatsApp" else "Pick Person to Call") },
            text = {
                Column(modifier = Modifier.heightIn(max = 380.dp)) {
                    if (action == BuiltInAction.SEND_WHATSAPP) {
                        OutlinedTextField(
                            value = whatsappMessage,
                            onValueChange = { whatsappMessage = it },
                            label = { Text("Message to send") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = { Text("Search name or phone number") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    if (filteredContacts.isEmpty()) {
                        Text(
                            text = "No contacts loaded. Allow Contacts permission in Permissions & Help, or tap Use Number below.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (query.any { it.isDigit() }) {
                            Spacer(Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    onSelectBuiltIn(
                                        action,
                                        query,
                                        if (action == BuiltInAction.SEND_WHATSAPP) whatsappMessage else query
                                    )
                                    pendingContactPickFor = null
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Use $query")
                            }
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            items(filteredContacts, key = { "${it.name}|${it.phoneNumber}" }) { person ->
                                TextButton(
                                    onClick = {
                                        onSelectBuiltIn(
                                            action,
                                            person.phoneNumber,
                                            if (action == BuiltInAction.SEND_WHATSAPP) whatsappMessage else person.name
                                        )
                                        pendingContactPickFor = null
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text(person.name, style = MaterialTheme.typography.titleMedium)
                                        Text(person.phoneNumber, style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pendingContactPickFor = null }) { Text("Back") }
            }
        )
        return
    }

    val filteredActions = remember(query) {
        val q = query.trim().lowercase()
        BuiltInAction.entries.filter {
            q.isEmpty() || it.displayName.lowercase().contains(q) || it.plainDescription.lowercase().contains(q)
        }
    }
    val filteredRoutines = remember(query, routines) {
        val q = query.trim().lowercase()
        routines.filter { q.isEmpty() || it.name.lowercase().contains(q) }
    }

    val filteredGestures = remember(query, onSelectGesture) {
        if (onSelectGesture == null) emptyList()
        else {
            val q = query.trim().lowercase()
            GestureType.entries.filter {
                it != GestureType.VOICE_COMMAND && (q.isEmpty() || it.displayName.lowercase().contains(q))
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(modifier = Modifier.heightIn(max = 420.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search functions, routines, apps, or gestures") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (filteredRoutines.isNotEmpty()) {
                        item {
                            Text(
                                text = ActionCategory.CUSTOM.displayName,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                        items(filteredRoutines, key = { "rt_${it.id}" }) { routine ->
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectRoutine(routine) },
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(routine.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        if (routine.isRecorded) "Recorded touch routine" else "${routine.steps.size} steps",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }
                        item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }
                    }

                    if (filteredGestures.isNotEmpty() && onSelectGesture != null) {
                        item {
                            Text(
                                text = "Run a Saved Gesture",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                        items(filteredGestures, key = { "gs_${it.id}" }) { gesture ->
                            val assigned = gestureBindings?.get(gesture.id)?.let { b ->
                                if (b.isCustomRoutine) "Routine: ${b.targetLabel}"
                                else BuiltInAction.fromId(b.actionId)?.displayName ?: "Do Nothing"
                            } ?: "Do Nothing"
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectGesture(gesture) },
                                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(gesture.displayName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Currently runs: $assigned",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        item { HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp)) }
                    }

                    items(filteredActions, key = { it.id }) { action ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    when (action) {
                                        BuiltInAction.OPEN_APP -> {
                                            query = ""
                                            pendingAppPickFor = action
                                        }
                                        BuiltInAction.CALL_PERSON,
                                        BuiltInAction.SEND_WHATSAPP -> {
                                            query = ""
                                            pendingContactPickFor = action
                                        }
                                        else -> onSelectBuiltIn(action, "", "")
                                    }
                                },
                            color = MaterialTheme.colorScheme.surface
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)) {
                                Text(action.displayName, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    action.plainDescription,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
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
private fun VoiceCommandDialog(
    existing: VoiceCommandBinding?,
    languageCode: String,
    routines: List<AutomationRoutine>,
    installedApps: List<InstalledAppItem>,
    contacts: List<ContactPersonItem>,
    gestureBindings: Map<String, GestureBinding>,
    viewModel: MainViewModel,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Boolean, Boolean) -> Unit
) {
    val context = LocalContext.current
    var phrase by remember(existing) { mutableStateOf(existing?.phrase.orEmpty()) }
    var chosenActionId by remember(existing) { mutableStateOf(existing?.actionId ?: BuiltInAction.GO_HOME.id) }
    var chosenLabel by remember(existing) {
        mutableStateOf(
            if (existing != null) viewModel.voiceCommandActionLabel(existing) else BuiltInAction.GO_HOME.displayName
        )
    }
    var chosenValue by remember(existing) { mutableStateOf(existing?.targetValue.orEmpty()) }
    var isRoutine by remember(existing) { mutableStateOf(existing?.isCustomRoutine ?: false) }
    var isGesture by remember(existing) { mutableStateOf(existing?.isGesture ?: false) }
    var showPicker by remember { mutableStateOf(false) }
    var isListeningPhrase by remember { mutableStateOf(false) }
    var recognizerRef by remember { mutableStateOf<SpeechRecognizer?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            runCatching {
                recognizerRef?.stopListening()
                recognizerRef?.destroy()
            }
            recognizerRef = null
        }
    }

    fun startSpeakPhraseCapture() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            viewModel.speak("Voice typing is not available on this phone. Please type your phrase.")
            return
        }
        runCatching {
            recognizerRef?.stopListening()
            recognizerRef?.destroy()
            val sr = SpeechRecognizer.createSpeechRecognizer(context)
            recognizerRef = sr
            sr.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListeningPhrase = true
                }
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    isListeningPhrase = false
                }
                override fun onError(error: Int) {
                    isListeningPhrase = false
                    viewModel.speak("Could not hear clearly. Please tap Speak Phrase again.")
                }
                override fun onResults(results: Bundle?) {
                    isListeningPhrase = false
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull().orEmpty().trim()
                    if (spoken.isNotBlank()) {
                        phrase = spoken
                        viewModel.speak("Heard: $spoken")
                    } else {
                        viewModel.speak("Nothing heard.")
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (languageCode.startsWith("te")) "te-IN" else "en-US")
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your Telugu or English command phrase")
            }
            sr.startListening(intent)
        }.onFailure {
            isListeningPhrase = false
            viewModel.speak("Could not open microphone.")
        }
    }

    if (showPicker) {
        ActionPickerDialog(
            title = "Choose what this phrase runs",
            routines = routines,
            installedApps = installedApps,
            contacts = contacts,
            gestureBindings = gestureBindings,
            onDismiss = { showPicker = false },
            onSelectBuiltIn = { action, value, label ->
                chosenActionId = action.id
                chosenValue = value
                chosenLabel = if (label.isNotBlank()) "${action.displayName}: $label" else action.displayName
                isRoutine = false
                isGesture = false
                showPicker = false
            },
            onSelectRoutine = { routine ->
                chosenActionId = "custom_routine"
                chosenValue = routine.id
                chosenLabel = "Routine: ${routine.name}"
                isRoutine = true
                isGesture = false
                showPicker = false
            },
            onSelectGesture = { gesture ->
                chosenActionId = "run_gesture"
                chosenValue = gesture.id
                chosenLabel = "Gesture: ${gesture.displayName}"
                isRoutine = false
                isGesture = true
                showPicker = false
            }
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing != null) "Edit Voice Command" else "New Voice Command") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = phrase,
                    onValueChange = { phrase = it },
                    label = { Text("Say this phrase (Telugu or English)") },
                    placeholder = { Text("Example: ఇంటికి వెళ్ళు") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_command_phrase_input")
                )
                OutlinedButton(
                    onClick = { startSpeakPhraseCapture() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("voice_command_speak_phrase_button")
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (isListeningPhrase) "Listening…" else "Speak Phrase")
                }
                OutlinedButton(
                    onClick = { showPicker = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("voice_command_pick_action_button")
                ) {
                    Text("Runs: $chosenLabel")
                }
                Text(
                    text = "You can pick any Function, Routine, Gesture, or Open an App.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (phrase.isNotBlank()) {
                        onSave(phrase, chosenActionId, chosenValue, chosenLabel, isRoutine, isGesture)
                    }
                },
                enabled = phrase.isNotBlank(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("voice_command_save_button")
            ) {
                Text(if (existing != null) "Update" else "Save")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Cancel")
            }
        }
    )
}
