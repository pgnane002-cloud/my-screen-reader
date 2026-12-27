package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CallEnd
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.CommunityViewModel
import com.example.ui.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

@Composable
fun CommunityCallScreen(
    callId: String,
    communityVm: CommunityViewModel,
    mainViewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler {
        communityVm.updateCall(callId, status = "ended")
        onBack()
    }
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val myUid = remember { runCatching { Firebase.auth.currentUser?.uid.orEmpty() }.getOrDefault("") }
    val calls by communityVm.calls.collectAsStateWithLifecycle()
    val call = calls.firstOrNull { it.id == callId }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val camPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            mainViewModel.speak("Camera permission is needed to share video.")
        }
    }

    LaunchedEffect(call?.cameraOn) {
        if (call?.cameraOn == true && !hasCameraPermission) {
            camPermLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(call?.status) {
        if (call?.status == "ended" || call?.status == "rejected") {
            onBack()
        }
    }

    val otherName = call?.otherName(myUid) ?: "Member"
    val isIncomingRinging = call != null && call.calleeUid == myUid && call.status == "ringing"
    val cameraOn = call?.cameraOn == true
    val micMuted = call?.micMuted == true

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (call?.callType == "video") "Video Share Call" else "Voice Call",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.secondary
        )
        Text(
            text = otherName,
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = when (call?.status) {
                "ringing" -> if (isIncomingRinging) "Incoming call" else "Ringing..."
                "accepted" -> "Connected"
                "rejected" -> "Declined"
                "ended" -> "Call ended"
                else -> "Connecting..."
            },
            style = MaterialTheme.typography.titleMedium
        )

        // Honest live status + local CameraX preview when video share is enabled
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
        ) {
            if (cameraOn && hasCameraPermission) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val future = ProcessCameraProvider.getInstance(ctx)
                        future.addListener({
                            runCatching {
                                val provider = future.get()
                                val preview = Preview.Builder().build().also {
                                    it.setSurfaceProvider(previewView.surfaceProvider)
                                }
                                provider.unbindAll()
                                provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_FRONT_CAMERA,
                                    preview
                                )
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Call signaling, accept/decline, local camera preview, and voice notes work inside this app via Firebase.\n\nFor live remote audio/video streaming across different Wi-Fi or mobile networks, a free WebRTC/TURN server must be added.",
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (isIncomingRinging) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = { communityVm.updateCall(callId, status = "accepted") },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .testTag("call_accept")
                ) {
                    Icon(Icons.Rounded.Call, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Answer")
                }
                Button(
                    onClick = {
                        communityVm.updateCall(callId, status = "rejected")
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .testTag("call_reject")
                ) {
                    Icon(Icons.Rounded.CallEnd, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Decline")
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { communityVm.updateCall(callId, micMuted = !micMuted) },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                ) {
                    Icon(if (micMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (micMuted) "Unmute" else "Mute")
                }
                OutlinedButton(
                    onClick = {
                        if (!cameraOn && !hasCameraPermission) {
                            camPermLauncher.launch(Manifest.permission.CAMERA)
                        }
                        communityVm.updateCall(callId, cameraOn = !cameraOn)
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                ) {
                    Icon(if (cameraOn) Icons.Rounded.VideocamOff else Icons.Rounded.Videocam, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (cameraOn) "Cam Off" else "Cam On")
                }
            }
            Button(
                onClick = {
                    communityVm.updateCall(callId, status = "ended")
                    onBack()
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("call_end")
            ) {
                Icon(Icons.Rounded.CallEnd, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("End Call")
            }
        }
    }
}
