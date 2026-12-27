package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.community.VoiceNoteHelper
import com.example.ui.CommunityViewModel
import com.example.ui.MainViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

@Composable
fun CommunityChatScreen(
    otherUid: String,
    otherName: String,
    communityVm: CommunityViewModel,
    mainViewModel: MainViewModel,
    onBack: () -> Unit,
    onOpenCall: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val myUid = remember { runCatching { Firebase.auth.currentUser?.uid.orEmpty() }.getOrDefault("") }
    val messages by communityVm.messages.collectAsStateWithLifecycle()
    val voiceHelper = remember(context) { VoiceNoteHelper(context) }

    var draftText by remember { mutableStateOf("") }
    var isRecordingVoice by remember { mutableStateOf(false) }

    DisposableEffect(otherUid) {
        communityVm.openConversation(otherUid)
        onDispose {
            voiceHelper.release()
            communityVm.closeConversation()
        }
    }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            val started = voiceHelper.startRecording()
            isRecordingVoice = started
            mainViewModel.speak(
                if (started) "Recording voice note. Tap Stop & Send when done."
                else "Could not start microphone."
            )
        } else {
            mainViewModel.speak("Microphone permission is needed to record a voice message.")
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("chat_back")) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Text(
                text = otherName,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = { communityVm.startCall(otherUid, otherName, "voice") { onOpenCall(it) } },
                modifier = Modifier.testTag("chat_voice_call")
            ) {
                Icon(Icons.Rounded.Call, contentDescription = "Start voice call")
            }
            IconButton(
                onClick = { communityVm.startCall(otherUid, otherName, "video") { onOpenCall(it) } },
                modifier = Modifier.testTag("chat_video_call")
            ) {
                Icon(Icons.Rounded.Videocam, contentDescription = "Start video share")
            }
            IconButton(
                onClick = {
                    communityVm.blockUser(otherUid, otherName)
                    onBack()
                },
                modifier = Modifier.testTag("chat_block")
            ) {
                Icon(Icons.Rounded.Block, contentDescription = "Block $otherName")
            }
        }

        // Messages
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (messages.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Text(
                            text = "Connected with $otherName. Send a text or voice message below.",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
            items(messages, key = { it.id }) { msg ->
                val isMine = msg.senderUid == myUid
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isMine) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isMine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (msg.type == "voice") "Voice note: ${msg.text}" else msg.text,
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val audioData = msg.audioBase64
                                if (msg.type == "voice" && !audioData.isNullOrBlank()) {
                                    OutlinedButton(
                                        onClick = {
                                            voiceHelper.playBase64(
                                                audioData,
                                                onError = { mainViewModel.speak("Could not play that voice note.") }
                                            )
                                        },
                                        modifier = Modifier.heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                        Spacer(Modifier.width(4.dp))
                                        Text("Play")
                                    }
                                }
                                IconButton(onClick = { mainViewModel.speak(msg.text) }) {
                                    Icon(Icons.Rounded.VolumeUp, contentDescription = "Read message aloud")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Composer
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = draftText,
                onValueChange = { draftText = it.take(2000) },
                label = { Text("Type message") },
                modifier = Modifier
                    .weight(1f)
                    .testTag("chat_input")
            )
            Button(
                onClick = {
                    val toSend = draftText.trim()
                    if (toSend.isNotEmpty()) {
                        communityVm.sendTextMessage(otherUid, toSend) {
                            draftText = ""
                        }
                    }
                },
                modifier = Modifier
                    .heightIn(min = 52.dp)
                    .testTag("chat_send_text")
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send text message")
            }
        }

        Button(
            onClick = {
                if (!isRecordingVoice) {
                    val granted = ContextCompat.checkSelfPermission(
                        context, Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                        val started = voiceHelper.startRecording()
                        isRecordingVoice = started
                        mainViewModel.speak(
                            if (started) "Recording voice note. Tap again to stop and send."
                            else "Could not start microphone."
                        )
                    } else {
                        micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                } else {
                    isRecordingVoice = false
                    val (encoded, durationMs) = voiceHelper.stopRecording()
                    val label = if (draftText.isNotBlank()) draftText.trim() else "Voice message (${(durationMs / 1000).coerceAtLeast(1)}s)"
                    communityVm.sendVoiceMessage(otherUid, label, encoded, durationMs) {
                        draftText = ""
                    }
                }
            },
            colors = ButtonDefaults.buttonColors(
                containerColor = if (isRecordingVoice) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("chat_record_voice")
        ) {
            Icon(if (isRecordingVoice) Icons.Rounded.Stop else Icons.Rounded.Mic, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isRecordingVoice) "Stop & Send Voice Note" else "Record Voice Note")
        }
    }
}
