package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsVoice
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.UpdateUiState
import com.example.data.model.SpeechLanguage
import com.example.ui.MainViewModel
import com.example.ui.components.AccessibleActionCard
import com.example.ui.components.SectionHeading
import com.example.ui.theme.StatusActiveGreen

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onOpenPermissions: () -> Unit,
    onOpenSoundFeedback: () -> Unit,
    onOpenFocusDetail: () -> Unit,
    onOpenVerbosity: () -> Unit = {},
    onOpenDirectTouch: () -> Unit = {},
    onOpenVoiceEngine: () -> Unit,
    onOpenScreenOverview: () -> Unit,
    onOpenGestureTest: () -> Unit,
    onOpenGuidedSetup: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings by viewModel.speechSettings.collectAsStateWithLifecycle()
    val teluguAvailable by viewModel.teluguAvailable.collectAsStateWithLifecycle()
    val ttsStatus by viewModel.ttsEngineStatus.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val currentLang = SpeechLanguage.fromCode(settings.languageCode)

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
                    text = "Settings",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "${viewModel.currentVersionLabel} • $ttsStatus",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item { SectionHeading("App Updates") }

        item {
            AppUpdateCard(
                currentVersionLabel = viewModel.currentVersionLabel,
                state = updateState,
                onCheckForUpdate = viewModel::checkForUpdate,
                onDownloadAndInstall = viewModel::downloadAndInstallUpdate,
                onOpenInstallPermission = viewModel::openInstallUnknownAppsSettings,
                onInstallFile = viewModel::installDownloadedApk
            )
        }

        item { SectionHeading("Sounds, Focus & Voice") }

        item {
            AccessibleActionCard(
                title = "Guided Setup Wizard",
                subtitle = "Run the step-by-step Telugu/English setup for restricted settings, accessibility, notifications, and battery.",
                icon = Icons.Rounded.AccessibilityNew,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenGuidedSetup,
                testTag = "settings_open_guided_setup"
            )
        }

        item {
            AccessibleActionCard(
                title = "Sound Feedback (Earcons)",
                subtitle = "Schemes, custom sounds, audio files, volume, timing, and vibration per item type.",
                icon = Icons.Rounded.GraphicEq,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenSoundFeedback,
                testTag = "settings_open_sound_feedback"
            )
        }
        item {
            AccessibleActionCard(
                title = "Focus Detail",
                subtitle = "Choose Simple, Normal, or Detailed stops so small buttons are never skipped.",
                icon = Icons.Rounded.CenterFocusStrong,
                accentColor = MaterialTheme.colorScheme.secondary,
                onClick = onOpenFocusDetail,
                testTag = "settings_open_focus_detail"
            )
        }
        item {
            AccessibleActionCard(
                title = "Verbosity Settings",
                subtitle = "Choose what is spoken: hints, item type, unlabeled icons, position, %, punctuation, capitals, details.",
                icon = Icons.Rounded.Tune,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenVerbosity,
                testTag = "settings_open_verbosity"
            )
        }
        item {
            AccessibleActionCard(
                title = "Direct Touch Mode",
                subtitle = "2s/4s hold vibrations, real finger swipes, page turns, and icon dragging settings.",
                icon = Icons.Rounded.TouchApp,
                accentColor = MaterialTheme.colorScheme.secondary,
                onClick = onOpenDirectTouch,
                testTag = "settings_open_direct_touch"
            )
        }
        item {
            AccessibleActionCard(
                title = "Voice & TTS Engine",
                subtitle = "Choose installed speech engines, Telugu/English voices, and test both languages.",
                icon = Icons.Rounded.RecordVoiceOver,
                accentColor = MaterialTheme.colorScheme.tertiary,
                onClick = onOpenVoiceEngine,
                testTag = "settings_open_voice_engine"
            )
        }
        item {
            AccessibleActionCard(
                title = "Browse Screen Overview",
                subtitle = "See headings, buttons, links, controls, and switch reading mode.",
                icon = Icons.Rounded.FormatListBulleted,
                accentColor = StatusActiveGreen,
                onClick = onOpenScreenOverview,
                testTag = "settings_open_screen_overview"
            )
        }
        item {
            AccessibleActionCard(
                title = "Test My Gestures",
                subtitle = "Practice 1, 2, 3, and 4-finger gestures safely and hear what is detected.",
                icon = Icons.Rounded.TouchApp,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenGestureTest,
                testTag = "settings_open_gesture_test"
            )
        }

        item { SectionHeading("Quick Speech Voice & Language") }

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
                    Text("Speaking Language", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilterChip(
                            selected = currentLang == SpeechLanguage.ENGLISH,
                            onClick = {
                                viewModel.updateSpeechSettings { it.copy(languageCode = SpeechLanguage.ENGLISH.code) }
                            },
                            label = { Text("English") },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_lang_english")
                        )
                        FilterChip(
                            selected = currentLang == SpeechLanguage.TELUGU,
                            onClick = {
                                viewModel.updateSpeechSettings { it.copy(languageCode = SpeechLanguage.TELUGU.code) }
                            },
                            label = { Text("Telugu (తెలుగు)") },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("settings_lang_telugu")
                        )
                    }

                    if (!teluguAvailable && currentLang == SpeechLanguage.TELUGU) {
                        Text(
                            text = "Telugu voice data is not installed yet on this phone. Open Phone Speech Settings to download Telugu.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent("com.android.settings.TTS_SETTINGS")
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Rounded.SettingsVoice, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 4.dp))
                            Text("Open Phone TTS Voice Packs")
                        }
                    }

                    Text(
                        text = "Speaking Speed: ${String.format("%.1f", settings.speechRate)}x",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = settings.speechRate,
                        onValueChange = { rate ->
                            viewModel.updateSpeechSettings { it.copy(speechRate = rate) }
                        },
                        valueRange = 0.5f..2.0f,
                        steps = 14,
                        modifier = Modifier.testTag("settings_speech_rate_slider")
                    )

                    Text(
                        text = "Voice Pitch: ${String.format("%.1f", settings.speechPitch)}x",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Slider(
                        value = settings.speechPitch,
                        onValueChange = { pitch ->
                            viewModel.updateSpeechSettings { it.copy(speechPitch = pitch) }
                        },
                        valueRange = 0.6f..1.8f,
                        steps = 11,
                        modifier = Modifier.testTag("settings_speech_pitch_slider")
                    )

                    Button(
                        onClick = viewModel::speakTestPhrase,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .testTag("settings_test_voice_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text("Test Voice Now")
                    }
                }
            }
        }

        item { SectionHeading("Touch, Sound & Sensors") }

        item {
            ToggleCard(
                title = "Explore by Touch",
                subtitle = "Speak every button or line when you drag your finger across the screen.",
                checked = settings.exploreByTouchEnabled,
                onCheckedChange = { checked ->
                    viewModel.updateSpeechSettings { it.copy(exploreByTouchEnabled = checked) }
                }
            )
        }
        item {
            ToggleCard(
                title = "Vibration Feedback",
                subtitle = "Feel gentle taps for items, page edges, objects, and obstacle warnings.",
                checked = settings.hapticEnabled,
                onCheckedChange = { checked ->
                    viewModel.updateSpeechSettings { it.copy(hapticEnabled = checked) }
                }
            )
        }
        item {
            ToggleCard(
                title = "Tactile Sound Tones",
                subtitle = "Play stereo pitch tones when feeling objects or walking near obstacles.",
                checked = settings.soundFeedbackEnabled,
                onCheckedChange = { checked ->
                    viewModel.updateSpeechSettings { it.copy(soundFeedbackEnabled = checked) }
                }
            )
        }
        item {
            ToggleCard(
                title = "Phone Motion Gestures",
                subtitle = "Allow Shake, Double Shake, Tilt Left/Right, and Flip Face Down actions.",
                checked = settings.motionGesturesEnabled,
                onCheckedChange = { checked ->
                    viewModel.updateSpeechSettings { it.copy(motionGesturesEnabled = checked) }
                }
            )
        }
        item {
            ToggleCard(
                title = "High-Contrast Dark Screen",
                subtitle = "Keep deep dark background with bright gold and teal buttons for low vision.",
                checked = settings.forceHighContrastDark,
                onCheckedChange = { checked ->
                    viewModel.updateSpeechSettings { it.copy(forceHighContrastDark = checked) }
                }
            )
        }

        item { SectionHeading("Voice Wake Word") }

        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    OutlinedTextField(
                        value = settings.wakeWord,
                        onValueChange = { word ->
                            viewModel.updateSpeechSettings { it.copy(wakeWord = word) }
                        },
                        label = { Text("Wake Word") },
                        placeholder = { Text("Example: reader") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Example: Say \"${settings.wakeWord.ifBlank { "reader" }} what time is it\" when voice listening is active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            AccessibleActionCard(
                title = "Permissions & Android Limits",
                subtitle = "Check granted permissions and see why each one is used.",
                icon = Icons.Rounded.Security,
                accentColor = MaterialTheme.colorScheme.secondary,
                onClick = onOpenPermissions,
                testTag = "settings_open_permissions"
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun AppUpdateCard(
    currentVersionLabel: String,
    state: UpdateUiState,
    onCheckForUpdate: () -> Unit,
    onDownloadAndInstall: (UpdateUiState.UpdateAvailable) -> Unit,
    onOpenInstallPermission: () -> Unit,
    onInstallFile: (java.io.File) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite },
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (state is UpdateUiState.UpdateAvailable || state is UpdateUiState.NeedsInstallPermission) 2.dp else 1.dp,
            color = when (state) {
                is UpdateUiState.UpdateAvailable -> MaterialTheme.colorScheme.primary
                is UpdateUiState.UpToDate -> StatusActiveGreen.copy(alpha = 0.6f)
                is UpdateUiState.Error -> MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (state) {
                        is UpdateUiState.UpToDate -> Icons.Rounded.CheckCircle
                        is UpdateUiState.Error -> Icons.Rounded.ErrorOutline
                        else -> Icons.Rounded.SystemUpdate
                    },
                    contentDescription = null,
                    tint = when (state) {
                        is UpdateUiState.UpToDate -> StatusActiveGreen
                        is UpdateUiState.Error -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
                Spacer(Modifier.padding(horizontal = 6.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "MyScreenReader Update",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Installed: $currentVersionLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            when (state) {
                UpdateUiState.Idle -> {
                    Text(
                        text = "Check GitHub Releases directly to download and install the newest version.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                UpdateUiState.Checking -> {
                    Text(
                        text = "Checking for updates...",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                is UpdateUiState.UpToDate -> {
                    Text(
                        text = "You are up to date (Version ${state.currentVersionName}, Build ${state.currentVersionCode}).",
                        style = MaterialTheme.typography.titleMedium,
                        color = StatusActiveGreen
                    )
                }
                is UpdateUiState.UpdateAvailable -> {
                    Text(
                        text = "New version available: ${state.tagName}",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (state.releaseNotes.isNotBlank()) {
                        Text(
                            text = state.releaseNotes.take(240),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (state.sizeBytes > 0L) {
                        val mb = state.sizeBytes / (1024f * 1024f)
                        Text(
                            text = "Download size: ${String.format("%.1f", mb)} MB",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Button(
                        onClick = { onDownloadAndInstall(state) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .testTag("settings_download_install_update_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text(
                            text = "Download and Install Update",
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
                is UpdateUiState.Downloading -> {
                    Text(
                        text = "Downloading update: ${state.percent}%",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    LinearProgressIndicator(
                        progress = { (state.percent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                    )
                    Text(
                        text = "Progress is spoken aloud at 25%, 50%, 75%, and 100%.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                is UpdateUiState.NeedsInstallPermission -> {
                    Text(
                        text = "Permission needed: Allow MyScreenReader to install app updates.",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "Tap Open Install Permission below, switch Allow from this source ON, then come back and tap Install Update.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onOpenInstallPermission,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("settings_open_install_permission_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Open Install Permission", style = MaterialTheme.typography.labelLarge)
                    }
                    OutlinedButton(
                        onClick = { onInstallFile(state.apkFile) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("settings_retry_install_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Install Update", style = MaterialTheme.typography.labelLarge)
                    }
                }
                is UpdateUiState.ReadyToInstall -> {
                    Text(
                        text = "Update downloaded! Follow the Android screen to tap Update or Install.",
                        style = MaterialTheme.typography.titleMedium,
                        color = StatusActiveGreen
                    )
                    Button(
                        onClick = { onInstallFile(state.apkFile) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("settings_install_downloaded_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Open Installer Again", style = MaterialTheme.typography.labelLarge)
                    }
                }
                is UpdateUiState.Error -> {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            }

            if (state !is UpdateUiState.Checking && state !is UpdateUiState.Downloading) {
                if (state is UpdateUiState.UpdateAvailable) {
                    OutlinedButton(
                        onClick = onCheckForUpdate,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 54.dp)
                            .testTag("settings_check_update_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Check Again", style = MaterialTheme.typography.labelLarge)
                    }
                } else {
                    Button(
                        onClick = onCheckForUpdate,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 58.dp)
                            .testTag("settings_check_update_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text("Check for Update", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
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
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
