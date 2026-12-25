package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.CustomSoundScheme
import com.example.data.model.EarconToneSpec
import com.example.data.model.EarconType
import com.example.data.model.SoundPresetScheme
import com.example.data.model.SoundTimingMode
import com.example.data.model.ToneWaveform
import com.example.data.model.VibrationStyle
import com.example.ui.MainViewModel
import com.example.ui.components.SectionHeading
import com.example.ui.theme.StatusActiveGreen

@Composable
fun SoundFeedbackScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val settings by viewModel.soundFeedbackSettings.collectAsStateWithLifecycle()

    var showCreateDialog by remember { mutableStateOf(false) }
    var renameSchemeTarget by remember { mutableStateOf<CustomSoundScheme?>(null) }
    var newSchemeName by remember { mutableStateOf("") }
    var editingEarcon by remember { mutableStateOf<EarconType?>(null) }
    var pendingAudioEarcon by remember { mutableStateOf<EarconType?>(null) }

    val activeCustom = settings.customSchemes.find { it.id == settings.activeSchemeId }

    val importSchemeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()?.let { json ->
                viewModel.importSoundSchemeJson(json)
            }
        }
    }

    val pickAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        val earcon = pendingAudioEarcon
        if (uri != null && earcon != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val targetScheme = activeCustom ?: CustomSoundScheme(
                id = "scheme_${System.currentTimeMillis()}",
                name = "My Custom Sounds"
            )
            val updated = targetScheme.copy(
                customAudioUris = targetScheme.customAudioUris + (earcon.id to uri.toString())
            )
            viewModel.saveCustomSoundScheme(updated, makeActive = true)
            viewModel.previewCustomAudioUri(uri.toString())
        }
        pendingAudioEarcon = null
    }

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
                    modifier = Modifier.testTag("sound_feedback_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Settings"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Sound Feedback",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Distinct offline sounds for every button, heading, link, and control.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Main Enable + Volume + Timing Card
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Item Sounds (Earcons)", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Play short audio cues when focus lands on items.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = settings.enabled,
                            onCheckedChange = { enabled ->
                                viewModel.updateSoundFeedbackSettings { it.copy(enabled = enabled) }
                                if (enabled) viewModel.playEarconPreview(EarconType.ACTIVATE)
                            },
                            modifier = Modifier.testTag("sound_feedback_toggle")
                        )
                    }

                    Text(
                        text = "Sound Volume: ${(settings.volume * 100).toInt()}%",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = settings.volume,
                        onValueChange = { vol ->
                            viewModel.updateSoundFeedbackSettings { it.copy(volume = vol) }
                        },
                        valueRange = 0.1f..1.0f,
                        onValueChangeFinished = {
                            viewModel.playEarconPreview(EarconType.BUTTON)
                        },
                        modifier = Modifier.testTag("sound_volume_slider")
                    )

                    Text("When Sound Plays", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SoundTimingMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.timingModeId == mode.id,
                                onClick = {
                                    viewModel.updateSoundFeedbackSettings { it.copy(timingModeId = mode.id) }
                                    viewModel.playEarconPreview(EarconType.TAB_SELECTED)
                                },
                                label = { Text(mode.displayName) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("sound_timing_${mode.id}")
                            )
                        }
                    }
                }
            }
        }

        // Preset Schemes
        item { SectionHeading("Sound Schemes") }

        items(SoundPresetScheme.entries) { preset ->
            val selected = settings.activeSchemeId == preset.id
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.RadioButton) {
                        viewModel.updateSoundFeedbackSettings { it.copy(activeSchemeId = preset.id) }
                        viewModel.playEarconPreview(EarconType.WINDOW_OPENED)
                    }
                    .testTag("sound_preset_${preset.id}"),
                shape = RoundedCornerShape(18.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(preset.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            preset.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Selected scheme",
                            tint = StatusActiveGreen
                        )
                    }
                }
            }
        }

        // Custom Schemes CRUD
        if (settings.customSchemes.isNotEmpty()) {
            item { SectionHeading("My Custom Schemes") }
            items(settings.customSchemes, key = { it.id }) { scheme ->
                val selected = settings.activeSchemeId == scheme.id
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.RadioButton) {
                            viewModel.updateSoundFeedbackSettings { it.copy(activeSchemeId = scheme.id) }
                            viewModel.playEarconPreview(EarconType.BUTTON)
                        }
                        .testTag("sound_custom_${scheme.id}"),
                    shape = RoundedCornerShape(18.dp),
                    color = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(scheme.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${scheme.toneOverrides.size} custom tones • ${scheme.customAudioUris.size} audio files",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (selected) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = "Active", tint = StatusActiveGreen)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    newSchemeName = scheme.name
                                    renameSchemeTarget = scheme
                                },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null)
                                Spacer(Modifier.padding(horizontal = 2.dp))
                                Text("Rename")
                            }
                            OutlinedButton(
                                onClick = { viewModel.shareSoundScheme(scheme) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null)
                                Spacer(Modifier.padding(horizontal = 2.dp))
                                Text("Export")
                            }
                            IconButton(
                                onClick = { viewModel.deleteCustomSoundScheme(scheme.id) },
                                modifier = Modifier.testTag("delete_scheme_${scheme.id}")
                            ) {
                                Icon(
                                    Icons.Rounded.Delete,
                                    contentDescription = "Delete scheme ${scheme.name}",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }
                }
            }
        }

        // Create / Import Buttons
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        newSchemeName = ""
                        showCreateDialog = true
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("create_sound_scheme_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 2.dp))
                    Text("New Scheme")
                }
                OutlinedButton(
                    onClick = { importSchemeLauncher.launch(arrayOf("application/json", "*/*")) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("import_sound_scheme_button"),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 2.dp))
                    Text("Import Scheme")
                }
            }
        }

        // All 25 Earcon Types
        item { SectionHeading("Sounds & Vibration Per Item Type") }

        items(EarconType.entries, key = { it.id }) { earcon ->
            val hasCustomAudio = activeCustom?.customAudioUris?.containsKey(earcon.id) == true
            val vibStyle = viewModel.earconSoundEngine.resolveVibrationStyle(earcon)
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(earcon.displayName, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${earcon.description} • Vibration: ${vibStyle.displayName}" +
                                    if (hasCustomAudio) " • Custom audio file" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(
                            onClick = {
                                val sliderVal = if (earcon == EarconType.SLIDER) 0.65f else null
                                viewModel.playEarconPreview(earcon, sliderValue = sliderVal)
                            },
                            modifier = Modifier
                                .semantics { contentDescription = "Test sound for ${earcon.displayName}" }
                                .testTag("test_earcon_${earcon.id}")
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { editingEarcon = earcon },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("edit_earcon_${earcon.id}")
                        ) {
                            Icon(Icons.Rounded.Edit, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 2.dp))
                            Text("Customize Tone")
                        }
                        OutlinedButton(
                            onClick = {
                                pendingAudioEarcon = earcon
                                pickAudioLauncher.launch(arrayOf("audio/*"))
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("pick_audio_${earcon.id}")
                        ) {
                            Icon(Icons.Rounded.AudioFile, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 2.dp))
                            Text(if (hasCustomAudio) "Change File" else "Audio File")
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showCreateDialog) {
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            title = { Text("Create Sound Scheme") },
            text = {
                OutlinedTextField(
                    value = newSchemeName,
                    onValueChange = { newSchemeName = it },
                    label = { Text("Scheme Name") },
                    placeholder = { Text("Example: Quiet Night") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = newSchemeName.trim().ifBlank { "My Scheme" }
                        val newScheme = CustomSoundScheme(
                            id = "scheme_${System.currentTimeMillis()}",
                            name = name
                        )
                        viewModel.saveCustomSoundScheme(newScheme, makeActive = true)
                        showCreateDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showCreateDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    renameSchemeTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameSchemeTarget = null },
            title = { Text("Rename Sound Scheme") },
            text = {
                OutlinedTextField(
                    value = newSchemeName,
                    onValueChange = { newSchemeName = it },
                    label = { Text("New Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val renamed = target.copy(name = newSchemeName.trim().ifBlank { target.name })
                        viewModel.saveCustomSoundScheme(renamed, makeActive = false)
                        renameSchemeTarget = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    onClick = { renameSchemeTarget = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }

    editingEarcon?.let { earcon ->
        val currentSpec = viewModel.earconSoundEngine.resolveToneSpec(earcon)
        val currentVib = viewModel.earconSoundEngine.resolveVibrationStyle(earcon)
        var waveform by remember(earcon) { mutableStateOf(ToneWaveform.fromId(currentSpec.waveformId)) }
        var startFreq by remember(earcon) { mutableFloatStateOf(currentSpec.startFreqHz) }
        var endFreq by remember(earcon) { mutableFloatStateOf(currentSpec.endFreqHz) }
        var duration by remember(earcon) { mutableFloatStateOf(currentSpec.durationMs.toFloat()) }
        var vibration by remember(earcon) { mutableStateOf(currentVib) }

        AlertDialog(
            onDismissRequest = { editingEarcon = null },
            title = { Text("Customize: ${earcon.displayName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tone Style", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ToneWaveform.entries.forEach { wf ->
                            FilterChip(
                                selected = waveform == wf,
                                onClick = { waveform = wf },
                                label = { Text(wf.displayName) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    Text("Start Pitch: ${startFreq.toInt()} Hz", style = MaterialTheme.typography.bodyMedium)
                    Slider(value = startFreq, onValueChange = { startFreq = it }, valueRange = 120f..2000f)

                    Text("End Pitch: ${endFreq.toInt()} Hz", style = MaterialTheme.typography.bodyMedium)
                    Slider(value = endFreq, onValueChange = { endFreq = it }, valueRange = 120f..2200f)

                    Text("Length: ${duration.toInt()} ms", style = MaterialTheme.typography.bodyMedium)
                    Slider(value = duration, onValueChange = { duration = it }, valueRange = 20f..240f)

                    Text("Vibration Pattern", style = MaterialTheme.typography.titleSmall)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        VibrationStyle.entries.forEach { v ->
                            FilterChip(
                                selected = vibration == v,
                                onClick = { vibration = v },
                                label = { Text(v.displayName) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = {
                            val spec = EarconToneSpec(
                                waveformId = waveform.id,
                                startFreqHz = startFreq,
                                endFreqHz = endFreq,
                                durationMs = duration.toInt(),
                                secondFreqHz = currentSpec.secondFreqHz,
                                secondDelayMs = currentSpec.secondDelayMs
                            )
                            viewModel.previewToneSpec(spec, vibration)
                        },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 2.dp))
                        Text("Test Sound & Vibration")
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val spec = EarconToneSpec(
                            waveformId = waveform.id,
                            startFreqHz = startFreq,
                            endFreqHz = endFreq,
                            durationMs = duration.toInt(),
                            secondFreqHz = currentSpec.secondFreqHz,
                            secondDelayMs = currentSpec.secondDelayMs
                        )
                        val baseScheme = activeCustom ?: CustomSoundScheme(
                            id = "scheme_${System.currentTimeMillis()}",
                            name = "My Custom Sounds"
                        )
                        val updatedScheme = baseScheme.copy(
                            toneOverrides = baseScheme.toneOverrides + (earcon.id to spec),
                            customAudioUris = baseScheme.customAudioUris - earcon.id,
                            vibrationOverrides = baseScheme.vibrationOverrides + (earcon.id to vibration.id)
                        )
                        viewModel.saveCustomSoundScheme(updatedScheme, makeActive = true)
                        viewModel.updateSoundFeedbackSettings {
                            it.copy(vibrationByType = it.vibrationByType + (earcon.id to vibration.id))
                        }
                        editingEarcon = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(
                    onClick = { editingEarcon = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }
}
