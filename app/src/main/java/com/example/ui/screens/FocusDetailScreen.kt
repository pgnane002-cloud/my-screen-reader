package com.example.ui.screens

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
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.PlayArrow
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.EarconType
import com.example.data.model.FocusDetailLevel
import com.example.ui.MainViewModel
import com.example.ui.components.SectionHeading
import com.example.ui.theme.StatusActiveGreen

@Composable
fun FocusDetailScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val focus by viewModel.focusSettings.collectAsStateWithLifecycle()
    val currentLevel = FocusDetailLevel.fromId(focus.detailLevelId)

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
                    modifier = Modifier.testTag("focus_detail_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Settings"
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Focus Detail",
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Applies immediately without restarting. Swipe and touch share the exact same stop list.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item { SectionHeading("How Detailed Should Swipe Stops Be?") }

        items(FocusDetailLevel.entries) { level ->
            val selected = currentLevel == level
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.RadioButton) {
                        viewModel.updateFocusSettings { it.copy(detailLevelId = level.id) }
                        viewModel.playEarconPreview(EarconType.TAB_SELECTED)
                        viewModel.speak("Focus detail set to ${level.displayName}. ${level.description}")
                    }
                    .testTag("focus_level_${level.id}"),
                shape = RoundedCornerShape(20.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Row(
                    modifier = Modifier.padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(level.displayName, style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            level.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selected) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = "Selected level",
                            tint = StatusActiveGreen
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = {
                    val sample = when (currentLevel) {
                        FocusDetailLevel.SIMPLE -> "Simple preview: Collapse button, View code button, Copy code button. Skips minor labels."
                        FocusDetailLevel.NORMAL -> "Normal preview: Code snippet heading, Collapse button, View code button, Copy code button, and meaningful text."
                        FocusDetailLevel.DETAILED -> "Detailed preview: Code snippet heading level 2, Collapse button 1 of 3, View code button 2 of 3, Copy code button 3 of 3, line count label, decorative icon."
                    }
                    viewModel.speak(sample)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .testTag("focus_detail_test_button"),
                shape = RoundedCornerShape(16.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text("Test Focus Preview")
            }
        }

        item { SectionHeading("Extra Focus Controls") }

        item {
            FocusToggleRow(
                title = "Read Unlabelled Buttons",
                subtitle = "Still stop on small icon buttons without a name and say \"Unlabelled button\" with position.",
                checked = focus.readUnlabelledButtons,
                testTag = "focus_toggle_unlabelled",
                onCheckedChange = { checked ->
                    viewModel.updateFocusSettings { it.copy(readUnlabelledButtons = checked) }
                }
            )
        }
        item {
            FocusToggleRow(
                title = "Group Similar Items",
                subtitle = "Combine repeated identical text rows into one stop to move faster through long lists.",
                checked = focus.groupSimilarItems,
                testTag = "focus_toggle_group",
                onCheckedChange = { checked ->
                    viewModel.updateFocusSettings { it.copy(groupSimilarItems = checked) }
                }
            )
        }
        item {
            FocusToggleRow(
                title = "Read Decorative Images",
                subtitle = "Stop on images that do not have a description. Leave off to skip visual clutter.",
                checked = focus.readDecorativeImages,
                testTag = "focus_toggle_decorative",
                onCheckedChange = { checked ->
                    viewModel.updateFocusSettings { it.copy(readDecorativeImages = checked) }
                }
            )
        }

        // Interactive real-world test box (proves Collapse, View code, Copy code are separate swipe stops!)
        item { SectionHeading("Try Separate Small Buttons") }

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
                        text = "Example Code Box",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Swipe right or left across the three buttons below. Each button is its own separate focus stop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.speak("Collapse button activated") },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .semantics { contentDescription = "Collapse" }
                                .testTag("demo_collapse_button")
                        ) {
                            Icon(Icons.Rounded.ExpandLess, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 2.dp))
                            Text("Collapse", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { viewModel.speak("View code button activated") },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .semantics { contentDescription = "View code" }
                                .testTag("demo_view_code_button")
                        ) {
                            Icon(Icons.Rounded.Code, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 2.dp))
                            Text("View", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { viewModel.copySampleText("Copy code", append = false) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .semantics { contentDescription = "Copy code" }
                                .testTag("demo_copy_code_button")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                            Spacer(Modifier.padding(horizontal = 2.dp))
                            Text("Copy", maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { viewModel.copySampleText("Copy code", append = true) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = "Append copy code" }
                            .testTag("demo_append_copy_code_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text("Append copy", maxLines = 1)
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun FocusToggleRow(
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
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(testTag)
            )
        }
    }
}
