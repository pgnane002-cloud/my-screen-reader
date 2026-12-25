package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SettingsVoice
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.SpeechLanguage
import com.example.ui.MainViewModel
import com.example.ui.components.SectionHeading
import com.example.ui.theme.StatusActiveGreen

@Composable
fun VoiceEngineScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val settings by viewModel.speechSettings.collectAsStateWithLifecycle()
    val engines by viewModel.availableTtsEngines.collectAsStateWithLifecycle()
    val voices by viewModel.availableTtsVoices.collectAsStateWithLifecycle()
    val engineLabel by viewModel.currentTtsEngineLabel.collectAsStateWithLifecycle()
    val engineStatus by viewModel.ttsEngineStatus.collectAsStateWithLifecycle()
    val teluguAvailable by viewModel.teluguAvailable.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        viewModel.refreshTtsEngines()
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
                    modifier = Modifier.testTag("voice_engine_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Settings"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Voice & TTS Engine",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "$engineStatus • Active: $engineLabel",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { viewModel.refreshTtsEngines() },
                    modifier = Modifier.testTag("voice_engine_refresh")
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh installed engines and voices")
                }
            }
        }

        // Bilingual Test + Rate & Pitch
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
                        modifier = Modifier.testTag("voice_rate_slider")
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
                        modifier = Modifier.testTag("voice_pitch_slider")
                    )

                    Button(
                        onClick = viewModel::speakBilingualTtsTest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .testTag("voice_test_bilingual_button"),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Rounded.VolumeUp, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text("Test English & Telugu Voice")
                    }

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
            }
        }

        // Installed TTS Engines
        item { SectionHeading("Installed Speech Engines") }

        item {
            val isDefaultSelected = settings.ttsEnginePackage.isBlank()
            EngineChoiceCard(
                title = "System Default Engine",
                subtitle = "Use the phone's default text-to-speech engine",
                selected = isDefaultSelected,
                testTag = "tts_engine_default",
                onClick = {
                    viewModel.updateSpeechSettings { it.copy(ttsEnginePackage = "", ttsVoiceName = "") }
                }
            )
        }

        items(engines, key = { it.packageName }) { engine ->
            val selected = settings.ttsEnginePackage == engine.packageName
            EngineChoiceCard(
                title = engine.label,
                subtitle = engine.packageName,
                selected = selected,
                testTag = "tts_engine_${engine.packageName}",
                onClick = {
                    viewModel.updateSpeechSettings { it.copy(ttsEnginePackage = engine.packageName, ttsVoiceName = "") }
                }
            )
        }

        // Available Voices (Telugu highlighted first!)
        item {
            SectionHeading(
                if (teluguAvailable) "Voices (Telugu Available)" else "Voices (No Telugu Found on This Engine)"
            )
        }

        if (voices.isEmpty()) {
            item {
                Text(
                    text = "Voices are still loading or this engine does not list individual voices. Tap Refresh above after switching engines.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            items(voices, key = { it.name }) { voice ->
                val selected = settings.ttsVoiceName == voice.name
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.RadioButton) {
                            val nextLang = when {
                                voice.isTelugu -> SpeechLanguage.TELUGU.code
                                voice.isEnglish -> SpeechLanguage.ENGLISH.code
                                else -> settings.languageCode
                            }
                            viewModel.updateSpeechSettings {
                                it.copy(ttsVoiceName = voice.name, languageCode = nextLang)
                            }
                            viewModel.speak("Selected voice ${voice.displayName}")
                        }
                        .testTag("tts_voice_${voice.name}"),
                    shape = RoundedCornerShape(16.dp),
                    color = when {
                        selected -> MaterialTheme.colorScheme.primaryContainer
                        voice.isTelugu -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                        else -> MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        width = if (selected || voice.isTelugu) 1.5.dp else 1.dp,
                        color = when {
                            selected -> MaterialTheme.colorScheme.primary
                            voice.isTelugu -> MaterialTheme.colorScheme.secondary
                            else -> MaterialTheme.colorScheme.outlineVariant
                        }
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RecordVoiceOver,
                            contentDescription = null,
                            tint = if (voice.isTelugu) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.padding(horizontal = 6.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (voice.isTelugu) "Telugu • ${voice.displayName}" else voice.displayName,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = "${voice.localeTag} • ${if (voice.isOffline) "Offline" else "Needs Internet"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = "Selected voice",
                                tint = StatusActiveGreen
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun EngineChoiceCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag(testTag),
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
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Selected engine",
                    tint = StatusActiveGreen
                )
            }
        }
    }
}
