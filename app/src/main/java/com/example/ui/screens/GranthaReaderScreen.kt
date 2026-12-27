package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.GranthaReaderMode
import com.example.data.model.GranthaVoiceChoice
import com.example.ui.GranthaViewModel
import kotlin.math.roundToInt

@Composable
fun GranthaReaderScreen(
    granthaViewModel: GranthaViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activeBook by granthaViewModel.activeBook.collectAsStateWithLifecycle()
    val currentIndex by granthaViewModel.currentShlokaIndex.collectAsStateWithLifecycle()
    val readerMode by granthaViewModel.readerMode.collectAsStateWithLifecycle()
    val settings by granthaViewModel.granthaSettings.collectAsStateWithLifecycle()
    val isPlaying by granthaViewModel.isPlaying.collectAsStateWithLifecycle()
    val isPaused by granthaViewModel.isPaused.collectAsStateWithLifecycle()
    val playerStatus by granthaViewModel.playerStatusLine.collectAsStateWithLifecycle()
    val searchMatches by granthaViewModel.inBookSearchResults.collectAsStateWithLifecycle()
    val availableVoices by granthaViewModel.availableVoices.collectAsStateWithLifecycle()

    var showChaptersDialog by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var showBookmarksDialog by remember { mutableStateOf(false) }
    var showVoiceDialog by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { granthaViewModel.closeReader() }
    }

    BackHandler {
        if (readerMode == GranthaReaderMode.POOJA) {
            granthaViewModel.setReaderMode(GranthaReaderMode.NORMAL)
        } else {
            granthaViewModel.closeReader()
            onBack()
        }
    }

    val book = activeBook
    if (book == null || book.shlokas.isEmpty()) {
        Column(
            modifier = modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("No book is open.", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Button(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                Text("Back to Library")
            }
        }
        return
    }

    val shloka = book.shlokas[currentIndex.coerceIn(0, book.shlokas.lastIndex)]
    val isBookmarked = currentIndex in book.meta.bookmarks

    // Full-screen calm Pooja Mode: tap anywhere OR volume key = next namam only, zero extra words
    if (readerMode == GranthaReaderMode.POOJA) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .clickable(
                    onClickLabel = "Next namam",
                    role = Role.Button
                ) { granthaViewModel.nextShloka() }
                .semantics {
                    contentDescription = "${shloka.text}. Tap anywhere or press volume key for next."
                }
                .testTag("grantha_pooja_surface")
                .padding(24.dp)
        ) {
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    text = shloka.text,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "${shloka.number} / ${book.shlokas.size}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            OutlinedButton(
                onClick = { granthaViewModel.setReaderMode(GranthaReaderMode.NORMAL) },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .testTag("grantha_exit_pooja")
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Exit Pooja Mode")
            }
        }
        return
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header + Bookmark
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        granthaViewModel.closeReader()
                        onBack()
                    },
                    modifier = Modifier.testTag("grantha_reader_back")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Library")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = book.meta.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "${shloka.chapterTitle} • Source: ${book.meta.source.shortName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                IconButton(
                    onClick = { granthaViewModel.toggleCurrentBookmark() },
                    modifier = Modifier.testTag("grantha_bookmark_toggle")
                ) {
                    Icon(
                        imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isBookmarked) "Remove bookmark" else "Bookmark this shloka",
                        tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Honest completeness warning banner if source had missing sections or verse gaps
        if (!book.meta.isComplete && book.meta.completenessWarning.isNotBlank()) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("grantha_incomplete_warning"),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = book.meta.completenessWarning,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                    )
                }
            }
        }

        // Reading Mode Selector (Normal / Vallaveyu Memorise / Pooja)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                GranthaReaderMode.entries.forEach { mode ->
                    FilterChip(
                        selected = readerMode == mode,
                        onClick = { granthaViewModel.setReaderMode(mode) },
                        label = { Text(mode.displayName, maxLines = 1) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("grantha_mode_${mode.id}")
                    )
                }
            }
        }

        // Vallaveyu / Memorise Controls (when selected)
        if (readerMode == GranthaReaderMode.MEMORISE) {
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Vallaveyu / Memorise Settings",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text("Silent gap to repeat aloud: ${settings.memoriseGapSeconds} seconds")
                        Slider(
                            value = settings.memoriseGapSeconds.toFloat(),
                            onValueChange = { v ->
                                granthaViewModel.updateSettings { it.copy(memoriseGapSeconds = v.roundToInt().coerceIn(2, 10)) }
                            },
                            valueRange = 2f..10f,
                            steps = 7
                        )
                        Text("Repeats per shloka:")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(1, 3, 5, 11).forEach { count ->
                                FilterChip(
                                    selected = settings.memoriseRepeats == count,
                                    onClick = { granthaViewModel.updateSettings { it.copy(memoriseRepeats = count) } },
                                    label = { Text("${count}x") },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // MAIN SHLOKA CARD (One shloka = one large button; swipe right next, left previous; double tap = slow pada-by-pada)
        item {
            var totalDrag by remember { mutableFloatStateOf(0f) }
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 190.dp)
                    .pointerInput(currentIndex) {
                        detectHorizontalDragGestures(
                            onDragStart = { totalDrag = 0f },
                            onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount },
                            onDragEnd = {
                                if (totalDrag > 90f) granthaViewModel.nextShloka()
                                else if (totalDrag < -90f) granthaViewModel.previousShloka()
                                totalDrag = 0f
                            }
                        )
                    }
                    .pointerInput(currentIndex) {
                        detectTapGestures(
                            onTap = { granthaViewModel.speakCurrentShloka(includeMeaning = false) },
                            onDoubleTap = { granthaViewModel.speakCurrentPadaByPadaSlow() }
                        )
                    }
                    .semantics {
                        contentDescription = "${shloka.label} of ${book.shlokas.size}. ${shloka.text}. Tap to read, double tap for slow pada by pada, swipe right next, swipe left previous."
                    }
                    .testTag("grantha_shloka_card"),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${shloka.label} of ${book.shlokas.size}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (isBookmarked) {
                            Text("Bookmarked", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                    Text(
                        text = shloka.text,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Tap: repeat • Double tap: slow pada by pada • Swipe right: next • Swipe left: previous",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (playerStatus.isNotBlank()) {
                        Text(
                            text = playerStatus,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }

        // Separate Swipe Stop for Meaning / Translation (ONLY if present in file — NEVER invented!)
        if (shloka.meaning.isNotBlank()) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) {
                            granthaViewModel.speakCurrentShloka(includeMeaning = true)
                        }
                        .semantics {
                            contentDescription = "Meaning from book file: ${shloka.meaning}. Tap to listen."
                        }
                        .testTag("grantha_meaning_card"),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Meaning (from source file)",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.semantics { heading() }
                        )
                        Text(
                            text = shloka.meaning,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }

        // Primary Playback Controls: Previous / Repeat / Next
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { granthaViewModel.previousShloka() },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("grantha_btn_prev"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.NavigateBefore, contentDescription = null)
                    Text("Prev")
                }
                Button(
                    onClick = { granthaViewModel.speakCurrentShloka(includeMeaning = false) },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("grantha_btn_repeat"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Replay, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Repeat")
                }
                OutlinedButton(
                    onClick = { granthaViewModel.nextShloka() },
                    modifier = Modifier.weight(1f).heightIn(min = 56.dp).testTag("grantha_btn_next"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("Next")
                    Icon(Icons.AutoMirrored.Rounded.NavigateNext, contentDescription = null)
                }
            }
        }

        // Secondary Playback Controls: Play All / Pause / Stop
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { granthaViewModel.playAll() },
                    modifier = Modifier.weight(1.2f).heightIn(min = 54.dp).testTag("grantha_btn_play_all"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (isPaused) "Resume" else "Play All", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = { granthaViewModel.pausePlayback() },
                    enabled = isPlaying,
                    modifier = Modifier.weight(1f).heightIn(min = 54.dp).testTag("grantha_btn_pause"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Pause, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Pause")
                }
                OutlinedButton(
                    onClick = { granthaViewModel.stopPlayback() },
                    modifier = Modifier.weight(1f).heightIn(min = 54.dp).testTag("grantha_btn_stop"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Stop")
                }
            }
        }

        // Quick Tools: Chapters / Jump # / Search / Bookmarks / Book Voice
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showChaptersDialog = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("grantha_btn_chapters")
                ) {
                    Icon(Icons.Rounded.FormatListBulleted, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Chapters (${book.chapters.size})")
                }
                OutlinedButton(
                    onClick = { showJumpDialog = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("grantha_btn_jump")
                ) {
                    Text("Jump to #")
                }
                OutlinedButton(
                    onClick = { showSearchDialog = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("grantha_btn_search_book")
                ) {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Search")
                }
                OutlinedButton(
                    onClick = { showBookmarksDialog = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("grantha_btn_bookmarks")
                ) {
                    Icon(Icons.Rounded.Bookmark, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Bookmarks (${book.meta.bookmarks.size})")
                }
                OutlinedButton(
                    onClick = { showVoiceDialog = true },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("grantha_btn_voice_settings")
                ) {
                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Book Voice & Speed")
                }
            }
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    // Chapters Dialog (headings)
    if (showChaptersDialog) {
        AlertDialog(
            onDismissRequest = { showChaptersDialog = false },
            title = { Text("Chapters / Sargas / Mayukhas") },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(book.chapters, key = { it.index }) { ch ->
                        TextButton(
                            onClick = {
                                granthaViewModel.jumpToShlokaIndex(ch.startShlokaIndex)
                                showChaptersDialog = false
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(ch.title, style = MaterialTheme.typography.titleMedium)
                                Text("Starts at #${ch.startShlokaIndex + 1} • ${ch.shlokaCount} items", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showChaptersDialog = false }) { Text("Close") } }
        )
    }

    // Jump to Shloka Number Dialog
    if (showJumpDialog) {
        var input by remember { mutableStateOf((currentIndex + 1).toString()) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("Jump to Shloka (1–${book.shlokas.size})") },
            text = {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it.filter { c -> c.isDigit() } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        input.toIntOrNull()?.let { granthaViewModel.jumpToShlokaNumber(it) }
                        showJumpDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Go") }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Search Inside Book Dialog
    if (showSearchDialog) {
        var q by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            title = { Text("Search Inside Book") },
            text = {
                Column(modifier = Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = q,
                        onValueChange = { q = it },
                        placeholder = { Text("Type word or shloka number") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { granthaViewModel.searchInsideBook(q) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) { Text("Search") }
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(searchMatches, key = { it.number }) { match ->
                            TextButton(
                                onClick = {
                                    granthaViewModel.jumpToShlokaIndex(match.number - 1)
                                    showSearchDialog = false
                                },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Text(match.label, style = MaterialTheme.typography.titleSmall)
                                    Text(match.text.take(90), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSearchDialog = false }) { Text("Close") } }
        )
    }

    // Bookmarks Dialog
    if (showBookmarksDialog) {
        AlertDialog(
            onDismissRequest = { showBookmarksDialog = false },
            title = { Text("Bookmarks") },
            text = {
                if (book.meta.bookmarks.isEmpty()) {
                    Text("No bookmarks yet. Tap the bookmark icon at the top to save a shloka.")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(book.meta.bookmarks, key = { it }) { idx ->
                            val item = book.shlokas.getOrNull(idx)
                            if (item != null) {
                                TextButton(
                                    onClick = {
                                        granthaViewModel.jumpToShlokaIndex(idx)
                                        showBookmarksDialog = false
                                    },
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                                ) {
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        Text(item.label, style = MaterialTheme.typography.titleSmall)
                                        Text(item.text.take(80), style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showBookmarksDialog = false }) { Text("Close") } }
        )
    }

    // Separate Book Speech Speed & Telugu/Sanskrit Voice Settings Dialog
    if (showVoiceDialog) {
        AlertDialog(
            onDismissRequest = { showVoiceDialog = false },
            title = { Text("Book Voice & Speed") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Book speech speed: ${"%.2f".format(settings.speechRate)}x (separate from screen reader)")
                    Slider(
                        value = settings.speechRate,
                        onValueChange = { r -> granthaViewModel.updateSettings { it.copy(speechRate = r) } },
                        valueRange = 0.4f..1.8f
                    )
                    Text("Voice language:")
                    GranthaVoiceChoice.entries.forEach { vc ->
                        FilterChip(
                            selected = settings.voiceChoiceId == vc.id,
                            onClick = {
                                granthaViewModel.updateSettings { it.copy(voiceChoiceId = vc.id, customVoiceName = "") }
                            },
                            label = { Text(vc.displayName) },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Dim screen in Pooja Mode")
                        Switch(
                            checked = settings.poojaDimScreen,
                            onCheckedChange = { checked ->
                                granthaViewModel.updateSettings { it.copy(poojaDimScreen = checked) }
                            }
                        )
                    }
                    if (availableVoices.any { it.isTelugu }) {
                        Text("Installed Telugu voice detected on this device.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showVoiceDialog = false
                        granthaViewModel.speakCurrentShloka(includeMeaning = false)
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Save & Test") }
            }
        )
    }
}
