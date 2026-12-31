package com.example.ui.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.VerbositySettings
import com.example.service.VerbosityFormatter
import com.example.ui.MainViewModel
import com.example.ui.components.SectionHeading

@Composable
fun VerbositySettingsScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val verbosity by viewModel.verbositySettings.collectAsStateWithLifecycle()

    val sampleOutput = VerbosityFormatter.formatItem(
        VerbosityFormatter.ItemSpeechInput(
            label = "Save DRAFT!",
            roleName = "Button",
            stateSuffix = "50 percent",
            positionText = "Button 3 of 10",
            hintText = "Keeps your note offline",
            detailedDescription = "Primary save button",
            sliderPercent = 50,
            isInteractive = true,
            isUnlabeledIcon = false
        ),
        verbosity
    )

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
                    modifier = Modifier.testTag("verbosity_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Settings"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Verbosity Settings",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Choose exactly what MyScreenReader speaks. All options start ON and save automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Live preview card so the user immediately hears every switch
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Live Preview", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = sampleOutput.ifBlank { "Nothing spoken for this sample." },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("verbosity_preview_text")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                viewModel.speak(sampleOutput.ifBlank { "Nothing spoken for this sample." })
                            },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .testTag("verbosity_test_button")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 3.dp))
                            Text("Hear Sample")
                        }
                        OutlinedButton(
                            onClick = {
                                viewModel.updateVerbositySettings { VerbositySettings() }
                                viewModel.speak("All verbosity options turned back on.")
                            },
                            modifier = Modifier
                                .heightIn(min = 50.dp)
                                .testTag("verbosity_reset_button")
                        ) {
                            Icon(Icons.Rounded.RestartAlt, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 2.dp))
                            Text("All ON")
                        }
                    }
                }
            }
        }

        item { SectionHeading("What Should Be Spoken?") }

        item {
            VerbosityToggleCard(
                title = "Double tap to activate hint",
                subtitle = "Say \"Double tap to activate\", \"Double tap to toggle\", or \"Double tap to type\".",
                checked = verbosity.speakDoubleTapHint,
                testTag = "verbosity_double_tap_hint",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakDoubleTapHint = on) }
                    viewModel.speak(if (on) "Double tap hint on" else "Double tap hint off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Item type",
                subtitle = "Say Button, Heading, Link, Switch, Checkbox, Slider, or Edit box.",
                checked = verbosity.speakItemType,
                testTag = "verbosity_item_type",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakItemType = on) }
                    viewModel.speak(if (on) "Item type on" else "Item type off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Unlabeled icons",
                subtitle = "Read buttons with no name as \"Unlabeled button\".",
                checked = verbosity.speakUnlabeledIcons,
                testTag = "verbosity_unlabeled_icons",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakUnlabeledIcons = on) }
                    viewModel.speak(if (on) "Unlabeled icons on" else "Unlabeled icons off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Position (like 3 of 10)",
                subtitle = "Announce where an item sits inside a screen or group.",
                checked = verbosity.speakPosition,
                testTag = "verbosity_position",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakPosition = on) }
                    viewModel.speak(if (on) "Position on" else "Position off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Screen corner position",
                subtitle = "Speak corner like \"bottom left\" on unlabeled buttons. Off by default.",
                checked = verbosity.speakScreenCornerPosition,
                testTag = "verbosity_corner_position",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakScreenCornerPosition = on) }
                    viewModel.speak(if (on) "Screen corner position on" else "Screen corner position off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Percentage",
                subtitle = "Say values like \"50 percent\" on sliders, battery, or text.",
                checked = verbosity.speakPercentage,
                testTag = "verbosity_percentage",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakPercentage = on) }
                    viewModel.speak(if (on) "Percentage on" else "Percentage off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Hints",
                subtitle = "Read helper hints and empty text-box instructions.",
                checked = verbosity.speakHints,
                testTag = "verbosity_hints",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakHints = on) }
                    viewModel.speak(if (on) "Hints on" else "Hints off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Punctuation",
                subtitle = "Speak symbols like comma, period, question mark, and exclamation mark.",
                checked = verbosity.speakPunctuation,
                testTag = "verbosity_punctuation",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakPunctuation = on) }
                    viewModel.speak(if (on) "Punctuation on" else "Punctuation off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Capitals",
                subtitle = "Say \"capital\" for single uppercase letters and \"all caps\" for uppercase words.",
                checked = verbosity.speakCapitals,
                testTag = "verbosity_capitals",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakCapitals = on) }
                    viewModel.speak(if (on) "Capitals on" else "Capitals off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Detailed description",
                subtitle = "Read extra descriptions attached to buttons, cards, or images.",
                checked = verbosity.speakDetailedDescription,
                testTag = "verbosity_detailed_description",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(speakDetailedDescription = on) }
                    viewModel.speak(if (on) "Detailed description on" else "Detailed description off")
                }
            )
        }
        item {
            VerbosityToggleCard(
                title = "Read inaccessible screens",
                subtitle = "Use on-device text recognition, icon shapes, and screen regions for images and custom screens. Works offline with no internet.",
                checked = verbosity.readInaccessibleScreens,
                testTag = "verbosity_read_inaccessible_screens",
                onCheckedChange = { on ->
                    viewModel.updateVerbositySettings { it.copy(readInaccessibleScreens = on) }
                    viewModel.speak(if (on) "Read inaccessible screens on" else "Read inaccessible screens off")
                }
            )
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun VerbosityToggleCard(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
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
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}
