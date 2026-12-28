package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.BuiltInAction
import com.example.data.model.CameraExploreMode
import com.example.ui.MainViewModel
import com.example.ui.components.AccessibleActionCard
import com.example.ui.components.LiveSpeechBanner
import com.example.ui.components.SectionHeading
import com.example.ui.components.ServiceBeaconCard

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    onOpenCameraMode: (CameraExploreMode) -> Unit,
    onOpenPermissions: () -> Unit,
    onOpenGestures: () -> Unit,
    onOpenDemoPhone: () -> Unit = {},
    onOpenCommunity: () -> Unit = {},
    onOpenExtensionBuilder: () -> Unit = {},
    onOpenDirectTouch: () -> Unit = {},
    onOpenGuidedSetup: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isRunning by viewModel.isServiceRunning.collectAsStateWithLifecycle()
    val directOn by viewModel.directModeEnabled.collectAsStateWithLifecycle()
    val dualControls by viewModel.dualControlState.collectAsStateWithLifecycle()
    val lastSpoken by viewModel.lastSpokenText.collectAsStateWithLifecycle()
    val isSpeaking by viewModel.isSpeaking.collectAsStateWithLifecycle()
    val isListening by viewModel.isListeningVoice.collectAsStateWithLifecycle()
    val voiceStatus by viewModel.voiceStatusMessage.collectAsStateWithLifecycle()
    val ttsStatus by viewModel.ttsEngineStatus.collectAsStateWithLifecycle()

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
                    text = "MyScreenReader",
                    style = MaterialTheme.typography.displayLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = ttsStatus,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            ServiceBeaconCard(
                isRunning = isRunning,
                statusSubtitle = if (isRunning) {
                    "Touch exploration, gestures, and spoken feedback are active across your phone."
                } else {
                    "Enable MyScreenReader in Phone Settings under Accessibility to read every app aloud."
                },
                onOpenSettingsClick = {
                    val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(intent) }
                }
            )
        }

        item {
            LiveSpeechBanner(
                lastSpoken = lastSpoken,
                isSpeaking = isSpeaking,
                onRepeat = viewModel::repeatLast,
                onStop = viewModel::stopSpeaking
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        if (isListening) viewModel.stopVoiceCommandListener()
                        else viewModel.startVoiceCommandListener()
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 58.dp)
                        .testTag("home_voice_command_button"),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isListening) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(Icons.Rounded.Mic, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text(
                        text = if (isListening) "Listening..." else "Voice Cmd",
                        style = MaterialTheme.typography.labelLarge
                    )
                }

                OutlinedButton(
                    onClick = viewModel::speakTestPhrase,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 58.dp)
                        .testTag("home_test_speech_button"),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Rounded.VolumeUp, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text(
                        text = "Test Voice",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
            if (isListening || voiceStatus.startsWith("Heard") || voiceStatus.startsWith("Running")) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = voiceStatus,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }

        item { SectionHeading("Guided Start & People") }

        item {
            AccessibleActionCard(
                title = "Guided Setup (Telugu / English)",
                subtitle = "Step-by-step friend guide for restricted settings, accessibility, notifications, and battery.",
                icon = Icons.Rounded.AccessibilityNew,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenGuidedSetup,
                testTag = "home_open_guided_setup"
            )
        }

        item {
            AccessibleActionCard(
                title = "Read Everything (Tree + Vision)",
                subtitle = "Scan unlabeled icons, images with text, games, and canvas. Control A: ${dualControls.controlA.displayName}, B: ${dualControls.controlB.displayName}.",
                icon = Icons.Rounded.Visibility,
                accentColor = MaterialTheme.colorScheme.secondary,
                onClick = viewModel::readEverythingWithVision,
                testTag = "home_read_everything_vision"
            )
        }

        item {
            AccessibleActionCard(
                title = "Tutorial & Demo Phone",
                subtitle = "Practice gestures safely and record a work to save when you confirm.",
                icon = Icons.Rounded.School,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenDemoPhone,
                testTag = "home_open_demo_phone"
            )
        }

        item {
            AccessibleActionCard(
                title = "Community",
                subtitle = "Find real members, accept requests, message, voice call, and video share.",
                icon = Icons.Rounded.Groups,
                accentColor = MaterialTheme.colorScheme.secondary,
                onClick = onOpenCommunity,
                testTag = "home_open_community"
            )
        }

        item {
            AccessibleActionCard(
                title = "Extension Builder (Chat)",
                subtitle = "Describe what you want in Telugu or English. App asks simple questions, tests steps, and saves.",
                icon = Icons.Rounded.Chat,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenExtensionBuilder,
                testTag = "home_open_extension_builder"
            )
        }

        item {
            AccessibleActionCard(
                title = if (directOn) "Direct Touch Mode: ON" else "Direct Touch Mode",
                subtitle = if (directOn) {
                    "Real finger swipes are active. Tap to turn off or adjust 2s/4s hold settings."
                } else {
                    "Hold 2s for long press, 4s to turn on real finger swipes, page turns, and icon dragging."
                },
                icon = Icons.Rounded.TouchApp,
                accentColor = if (directOn) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                onClick = onOpenDirectTouch,
                testTag = "home_open_direct_touch"
            )
        }

        item { SectionHeading("Camera Tactile Modes") }

        item {
            AccessibleActionCard(
                title = "Feel Objects Around Me",
                subtitle = "Drag your finger on the camera image to feel shapes with continuous sound and vibration.",
                icon = Icons.Rounded.CameraAlt,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = { onOpenCameraMode(CameraExploreMode.TACTILE_OBJECTS) },
                testTag = "home_mode_tactile"
            )
        }

        item {
            AccessibleActionCard(
                title = "Walking Obstacle Guide",
                subtitle = "Left ear low beep for left obstacles, right ear high beep for right obstacles.",
                icon = Icons.Rounded.DirectionsWalk,
                accentColor = MaterialTheme.colorScheme.secondary,
                onClick = { onOpenCameraMode(CameraExploreMode.OBSTACLE_GUIDE) },
                testTag = "home_mode_obstacle"
            )
        }

        item {
            AccessibleActionCard(
                title = "Read a Printed Book",
                subtitle = "Guides page corners, scans text offline, and lets you touch any word to hear it.",
                icon = Icons.Rounded.MenuBook,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = { onOpenCameraMode(CameraExploreMode.BOOK_READER) },
                testTag = "home_mode_book"
            )
        }

        item { SectionHeading("Everyday Quick Checks") }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AccessibleActionCard(
                    title = "Time",
                    subtitle = "Speak date & clock",
                    icon = Icons.Rounded.Schedule,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    onClick = { viewModel.triggerBuiltIn(BuiltInAction.CURRENT_TIME) },
                    testTag = "home_quick_time",
                    modifier = Modifier.weight(1f)
                )
                AccessibleActionCard(
                    title = "Battery",
                    subtitle = "Speak charge %",
                    icon = Icons.Rounded.BatteryChargingFull,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onClick = { viewModel.triggerBuiltIn(BuiltInAction.BATTERY_LEVEL) },
                    testTag = "home_quick_battery",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AccessibleActionCard(
                    title = "Where Am I?",
                    subtitle = "Speak street address",
                    icon = Icons.Rounded.LocationOn,
                    accentColor = MaterialTheme.colorScheme.primary,
                    onClick = { viewModel.triggerBuiltIn(BuiltInAction.LOCATION_ADDRESS) },
                    testTag = "home_quick_location",
                    modifier = Modifier.weight(1f)
                )
                AccessibleActionCard(
                    title = "Flashlight",
                    subtitle = "Switch torch on/off",
                    icon = Icons.Rounded.FlashlightOn,
                    accentColor = MaterialTheme.colorScheme.secondary,
                    onClick = { viewModel.triggerBuiltIn(BuiltInAction.TOGGLE_TORCH) },
                    testTag = "home_quick_torch",
                    modifier = Modifier.weight(1f)
                )
            }
        }

        item { SectionHeading("Setup & Safety") }

        item {
            AccessibleActionCard(
                title = "Customize Any Gesture",
                subtitle = "Change any tap, swipe, shape, shake, or voice command freely.",
                icon = Icons.Rounded.TouchApp,
                accentColor = MaterialTheme.colorScheme.primary,
                onClick = onOpenGestures,
                testTag = "home_open_gestures"
            )
        }

        item {
            AccessibleActionCard(
                title = "Permissions & Android Limits",
                subtitle = "Plain-language guide explaining camera, mic, location, contacts, and phone limits.",
                icon = Icons.Rounded.Security,
                accentColor = MaterialTheme.colorScheme.secondary,
                onClick = onOpenPermissions,
                testTag = "home_open_permissions"
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}
