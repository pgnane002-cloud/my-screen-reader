package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MainViewModel
import com.example.ui.components.SectionHeading
import com.example.ui.theme.StatusActiveGreen
import com.example.ui.theme.StatusWarningAmber

@Composable
fun PermissionsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    val isServiceOn by viewModel.isServiceRunning.collectAsStateWithLifecycle()
    var refreshTick by remember { mutableIntStateOf(0) }

    val multiLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        refreshTick++
        viewModel.refreshContacts()
    }

    fun isGranted(perm: String): Boolean {
        @Suppress("UNUSED_EXPRESSION")
        refreshTick
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("permissions_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Go back"
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Permissions & Limits",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        item {
            Text(
                text = "Everything stays on your phone. Here is why each permission helps MyScreenReader work for you.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            PermissionInfoCard(
                title = "Accessibility Service",
                reason = "Needed to read buttons and text on any app, tap/swipe for your routines, and navigate Home/Back/Recents.",
                isGranted = isServiceOn,
                buttonLabel = if (isServiceOn) "Open Settings" else "Turn On",
                onAction = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
        }

        item {
            PermissionInfoCard(
                title = "Camera",
                reason = "Needed to feel nearby objects with sound and vibration, warn obstacles while walking, and scan printed books.",
                isGranted = isGranted(Manifest.permission.CAMERA),
                buttonLabel = "Allow Camera",
                onAction = { multiLauncher.launch(arrayOf(Manifest.permission.CAMERA)) }
            )
        }

        item {
            PermissionInfoCard(
                title = "Microphone",
                reason = "Needed for voice commands and voice typing when you speak aloud.",
                isGranted = isGranted(Manifest.permission.RECORD_AUDIO),
                buttonLabel = "Allow Microphone",
                onAction = { multiLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
            )
        }

        item {
            PermissionInfoCard(
                title = "Location",
                reason = "Needed only when you ask \"Where Am I?\" to speak your current street address and area.",
                isGranted = isGranted(Manifest.permission.ACCESS_FINE_LOCATION) ||
                    isGranted(Manifest.permission.ACCESS_COARSE_LOCATION),
                buttonLabel = "Allow Location",
                onAction = {
                    multiLauncher.launch(
                        arrayOf(
                            Manifest.permission.ACCESS_FINE_LOCATION,
                            Manifest.permission.ACCESS_COARSE_LOCATION
                        )
                    )
                }
            )
        }

        item {
            PermissionInfoCard(
                title = "Contacts & Direct Calls",
                reason = "Needed so you can search people by name and set one-gesture Call or WhatsApp actions.",
                isGranted = isGranted(Manifest.permission.READ_CONTACTS) &&
                    isGranted(Manifest.permission.CALL_PHONE),
                buttonLabel = "Allow Contacts & Call",
                onAction = {
                    multiLauncher.launch(
                        arrayOf(
                            Manifest.permission.READ_CONTACTS,
                            Manifest.permission.CALL_PHONE
                        )
                    )
                }
            )
        }

        item {
            val canWrite = Settings.System.canWrite(context)
            PermissionInfoCard(
                title = "System Brightness Control",
                reason = "Optional. Without this, Brightness Up/Down adjusts MyScreenReader's own screen brightness safely.",
                isGranted = canWrite,
                buttonLabel = "Open System Setting",
                onAction = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                                data = Uri.parse("package:${context.packageName}")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    }
                }
            )
        }

        item {
            val canInstall = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                context.packageManager.canRequestPackageInstalls()
            } else true
            PermissionInfoCard(
                title = "Install App Updates",
                reason = "Needed only when you tap Check for Update in Settings to install a newer MyScreenReader.apk directly.",
                isGranted = canInstall,
                buttonLabel = "Open Install Setting",
                onAction = { viewModel.openInstallUnknownAppsSettings() }
            )
        }

        item { SectionHeading("Android Restrictions & Our Alternatives") }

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
                    LimitationRow(
                        "Custom drawn shapes (Circle, V, Checkmark) across other apps",
                        "Android only passes standard Accessibility gestures (1/2/3/4-finger taps, swipes, L-shapes) from other apps. Full custom shape drawing works inside the Gesture Test Pad, while system gestures & phone motion work everywhere."
                    )
                    LimitationRow(
                        "Always-on wake word in background",
                        "Android restricts continuous background microphone recording to save battery and protect privacy. Use the Voice Command button, Shake, or Double-Tap gesture to trigger listening immediately."
                    )
                    LimitationRow(
                        "True hardware depth camera",
                        "Most Android phones do not expose a LiDAR depth stream to apps. We estimate closeness using live ML Kit object box size plus wall smoothness analysis."
                    )
                    LimitationRow(
                        "Offline Telugu speech & OCR",
                        "Speech uses installed Android TTS voice packs (download Telugu once in Phone TTS Settings). Book OCR works offline for Latin text out of the box."
                    )
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun PermissionInfoCard(
    title: String,
    reason: String,
    isGranted: Boolean,
    buttonLabel: String,
    onAction: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, if (isGranted) StatusActiveGreen.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (isGranted) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                    contentDescription = if (isGranted) "Allowed" else "Not allowed yet",
                    tint = if (isGranted) StatusActiveGreen else StatusWarningAmber
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (isGranted) "On" else "Needed",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isGranted) StatusActiveGreen else StatusWarningAmber
                )
            }
            Text(
                text = reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (isGranted) {
                OutlinedButton(
                    onClick = onAction,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(buttonLabel)
                }
            } else {
                Button(
                    onClick = onAction,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(buttonLabel)
                }
            }
        }
    }
}

@Composable
private fun LimitationRow(title: String, detail: String) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = Icons.Rounded.Info,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 2.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
