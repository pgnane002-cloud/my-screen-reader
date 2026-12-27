package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Chat
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.ChatBubbleItem
import com.example.data.model.CustomExtension
import com.example.data.model.ExtensionApiKeys
import com.example.data.model.GestureType
import com.example.data.model.SpeechLanguage
import com.example.extensions.ExtensionBuilderEngine
import com.example.extensions.ExtensionDraftState
import com.example.ui.MainViewModel
import com.example.ui.theme.StatusActiveGreen
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtensionBuilderScreen(
    viewModel: MainViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val savedExtensions by viewModel.extensions.collectAsStateWithLifecycle()
    val apiKeys by viewModel.extensionApiKeys.collectAsStateWithLifecycle()
    val routines by viewModel.routines.collectAsStateWithLifecycle()
    val speechSettings by viewModel.speechSettings.collectAsStateWithLifecycle()

    // 0 = Chat Builder, 1 = My Extensions
    var activeTab by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf(ExtensionBuilderEngine.startNew()) }
    var messageInput by remember { mutableStateOf("") }
    val chatListState = rememberLazyListState()

    // Dialog states
    var showApiKeysDialog by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<CustomExtension?>(null) }

    // Step-by-step live test state
    var testingActive by remember { mutableStateOf(false) }
    var testStepIndex by remember { mutableIntStateOf(0) }
    var testStepRunning by remember { mutableStateOf(false) }
    var testStepStatus by remember { mutableStateOf("") }
    var testStepOk by remember { mutableStateOf<Boolean?>(null) }
    var testFallbackUrl by remember { mutableStateOf("") }

    fun saveDraftNow() {
        val cleanName = draft.name.trim().ifBlank { "My Extension" }
        val extId = draft.editingId ?: "ext_${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()
        val ext = CustomExtension(
            id = extId,
            name = cleanName,
            originalGoal = draft.originalGoal,
            steps = draft.steps,
            assignedGestureId = draft.assignedGestureId,
            assignedVoicePhrase = draft.assignedVoicePhrase,
            testedAtMs = draft.testedAtMs,
            chatHistory = draft.messages.takeLast(20),
            createdAtMs = savedExtensions.firstOrNull { it.id == extId }?.createdAtMs ?: now,
            updatedAtMs = now
        )
        viewModel.saveExtension(ext)
        draft = ExtensionBuilderEngine.startNew()
        activeTab = 1
    }

    fun startStepByStepTest() {
        if (draft.steps.isEmpty()) {
            viewModel.speak("Add at least one step before testing.")
            return
        }
        testingActive = true
        testStepIndex = 0
        testStepStatus = "Ready to test step 1 of ${draft.steps.size}: ${draft.steps.first().plainSummary()}"
        testStepOk = null
        testFallbackUrl = ""
        viewModel.speak(testStepStatus)
    }

    fun runCurrentTestStep() {
        val step = draft.steps.getOrNull(testStepIndex) ?: return
        scope.launch {
            testStepRunning = true
            testStepStatus = "Running step ${testStepIndex + 1}: ${step.plainSummary()}..."
            testFallbackUrl = ""
            val result = viewModel.runSingleExtensionStep(step)
            testStepRunning = false
            testStepOk = result.ok
            testStepStatus = result.spokenMessage
            testFallbackUrl = result.fallbackUrl
            viewModel.speak(result.spokenMessage)
        }
    }

    fun submitText(raw: String) {
        val clean = raw.trim()
        if (clean.isEmpty()) return
        val lower = clean.lowercase()
        when {
            lower == "test step by step" || lower == "పరీక్షించు" -> {
                startStepByStepTest()
                return
            }
            (lower == "save extension" || lower == "save changes") && draft.steps.isNotEmpty() && draft.name.isNotBlank() -> {
                saveDraftNow()
                return
            }
        }
        val reply = ExtensionBuilderEngine.processUserMessage(
            draft = draft,
            rawInput = clean,
            apiKeys = apiKeys,
            availableRoutineNames = routines.map { it.name }
        )
        draft = reply.draft
        messageInput = ""
        viewModel.speak(reply.speakText)
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val heard = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (heard.isNotEmpty()) {
                submitText(heard)
            }
        }
    }

    fun launchSpeechInput() {
        val lang = SpeechLanguage.fromCode(speechSettings.languageCode)
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (lang == SpeechLanguage.TELUGU) "te-IN" else "en-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak in Telugu or English")
        }
        runCatching { speechLauncher.launch(intent) }.onFailure {
            viewModel.speak("Voice typing is not available right now. Please type your message instead.")
        }
    }

    LaunchedEffect(draft.messages.size) {
        if (draft.messages.isNotEmpty()) {
            chatListState.animateScrollToItem(draft.messages.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 680.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("ext_builder_back")
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Extension Builder",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() }
                )
                Text(
                    text = "Chat in Telugu or English. No coding ever shown.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = { showApiKeysDialog = true },
                modifier = Modifier.testTag("ext_api_keys_button")
            ) {
                Icon(Icons.Rounded.Key, contentDescription = "My API Keys")
            }
        }

        // Tabs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = activeTab == 0,
                onClick = { activeTab = 0 },
                label = { Text(if (draft.editingId != null) "Editing Chat" else "Build by Chat") },
                leadingIcon = { Icon(Icons.Rounded.Chat, contentDescription = null) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("ext_tab_chat")
            )
            FilterChip(
                selected = activeTab == 1,
                onClick = { activeTab = 1 },
                label = { Text("My Extensions (${savedExtensions.size})") },
                leadingIcon = { Icon(Icons.Rounded.CheckCircle, contentDescription = null) },
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("ext_tab_list")
            )
        }

        if (activeTab == 0) {
            // Compact summary strip for the draft being built
            if (draft.steps.isNotEmpty() || draft.name.isNotBlank()) {
                DraftSummaryCard(
                    draft = draft,
                    onTest = ::startStepByStepTest,
                    onSave = {
                        if (draft.name.isBlank()) {
                            submitText("Name & finish")
                        } else {
                            saveDraftNow()
                        }
                    }
                )
            }

            // Chat messages
            LazyColumn(
                state = chatListState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                items(draft.messages, key = { it.id }) { bubble ->
                    ExtensionChatBubble(
                        bubble = bubble,
                        onChoiceClick = ::submitText
                    )
                }
            }

            // Voice + text input row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(
                    onClick = ::launchSpeechInput,
                    modifier = Modifier.testTag("ext_mic_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Speak in Telugu or English",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                OutlinedTextField(
                    value = messageInput,
                    onValueChange = { messageInput = it },
                    placeholder = { Text("Say or type in Telugu or English...") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ext_chat_input")
                )
                Button(
                    onClick = { submitText(messageInput) },
                    enabled = messageInput.isNotBlank(),
                    modifier = Modifier
                        .heightIn(min = 52.dp)
                        .testTag("ext_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send message")
                }
            }
        } else {
            // Saved Extensions List
            if (savedExtensions.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("No extensions yet", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Tell the chat builder in simple Telugu or English what you want, test it step by step, and save it here.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = {
                                draft = ExtensionBuilderEngine.startNew()
                                activeTab = 0
                            },
                            modifier = Modifier.heightIn(min = 50.dp)
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Create First Extension")
                        }
                    }
                }
            } else {
                Button(
                    onClick = {
                        draft = ExtensionBuilderEngine.startNew()
                        activeTab = 0
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("ext_create_new_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Build New Extension by Chat")
                }

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(savedExtensions, key = { it.id }) { ext ->
                        SavedExtensionCard(
                            ext = ext,
                            onRun = { viewModel.runExtension(ext) },
                            onEditByChat = {
                                draft = ExtensionBuilderEngine.startEditing(ext)
                                activeTab = 0
                                viewModel.speak("Editing ${ext.name}. Tell me what to change.")
                            },
                            onDelete = { deleteCandidate = ext }
                        )
                    }
                }
            }
        }
    }

    // Step-by-step test dialog before saving
    if (testingActive && draft.steps.isNotEmpty()) {
        val currentStep = draft.steps[testStepIndex.coerceIn(0, draft.steps.lastIndex)]
        val isLast = testStepIndex >= draft.steps.lastIndex
        AlertDialog(
            onDismissRequest = { testingActive = false },
            title = { Text("Test Step ${testStepIndex + 1} of ${draft.steps.size}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = currentStep.plainSummary(),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = testStepStatus,
                        style = MaterialTheme.typography.bodyMedium,
                        color = when (testStepOk) {
                            true -> StatusActiveGreen
                            false -> MaterialTheme.colorScheme.error
                            null -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    if (testFallbackUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(testFallbackUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        ) {
                            Text("Open Nearest Option in App/Browser")
                        }
                    }
                }
            },
            confirmButton = {
                if (testStepOk == null) {
                    Button(
                        onClick = ::runCurrentTestStep,
                        enabled = !testStepRunning,
                        modifier = Modifier.heightIn(min = 48.dp).testTag("ext_test_run_step")
                    ) {
                        Text(if (testStepRunning) "Testing..." else "Run This Step")
                    }
                } else if (!isLast) {
                    Button(
                        onClick = {
                            testStepIndex++
                            testStepOk = null
                            testFallbackUrl = ""
                            val nextStep = draft.steps[testStepIndex]
                            testStepStatus = "Ready for step ${testStepIndex + 1}: ${nextStep.plainSummary()}"
                            viewModel.speak(testStepStatus)
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("ext_test_next_step")
                    ) {
                        Text("Next Step")
                    }
                } else {
                    Button(
                        onClick = {
                            testingActive = false
                            val done = ExtensionBuilderEngine.markTested(draft)
                            draft = done.draft
                            viewModel.speak(done.speakText)
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("ext_test_finish")
                    ) {
                        Text("Finish Test")
                    }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (testStepOk != null) {
                        TextButton(
                            onClick = ::runCurrentTestStep,
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Retry")
                        }
                    }
                    TextButton(
                        onClick = { testingActive = false },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Stop")
                    }
                }
            }
        )
    }

    // Optional user-supplied API keys dialog
    if (showApiKeysDialog) {
        ApiKeysDialog(
            currentKeys = apiKeys,
            onDismiss = { showApiKeysDialog = false },
            onSave = { updated ->
                viewModel.saveExtensionApiKeys(updated)
                showApiKeysDialog = false
            }
        )
    }

    // Delete confirmation
    deleteCandidate?.let { ext ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text("Delete Extension?") },
            text = { Text("Delete \"${ext.name}\" and its linked voice phrase?") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteExtension(ext.id)
                        deleteCandidate = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(
                    onClick = { deleteCandidate = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) { Text("Cancel") }
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExtensionChatBubble(
    bubble: ChatBubbleItem,
    onChoiceClick: (String) -> Unit
) {
    val bgColor = if (bubble.fromUser) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (bubble.fromUser) Alignment.End else Alignment.Start
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = bgColor,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.widthIn(max = 520.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (bubble.fromUser) "You" else "Helper",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = bubble.text,
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
        if (bubble.choices.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                bubble.choices.forEach { choice ->
                    OutlinedButton(
                        onClick = { onChoiceClick(choice) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(choice)
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftSummaryCard(
    draft: ExtensionDraftState,
    onTest: () -> Unit,
    onSave: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.6f))
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "${draft.name.ifBlank { "Untitled Extension" }} • ${draft.steps.size} step(s)" +
                    if (draft.testedAtMs > 0L) " • Tested" else "",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = draft.steps.joinToString(" → ") { it.plainSummary() },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onTest,
                    enabled = draft.steps.isNotEmpty(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ext_draft_test_button")
                ) {
                    Icon(Icons.Rounded.Science, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Test Steps")
                }
                Button(
                    onClick = onSave,
                    enabled = draft.steps.isNotEmpty(),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("ext_draft_save_button")
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(if (draft.name.isBlank()) "Name & Save" else "Save")
                }
            }
        }
    }
}

@Composable
private fun SavedExtensionCard(
    ext: CustomExtension,
    onRun: () -> Unit,
    onEditByChat: () -> Unit,
    onDelete: () -> Unit
) {
    val gestureLabel = GestureType.fromId(ext.assignedGestureId)?.displayName.orEmpty()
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
            Text(ext.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                text = ext.steps.joinToString(" → ") { it.plainSummary() },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val triggers = buildList {
                if (ext.assignedVoicePhrase.isNotBlank()) add("Voice: \"${ext.assignedVoicePhrase}\"")
                if (gestureLabel.isNotBlank()) add("Gesture: $gestureLabel")
            }
            if (triggers.isNotEmpty()) {
                Text(
                    text = triggers.joinToString(" • "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRun,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Run")
                }
                OutlinedButton(
                    onClick = onEditByChat,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Rounded.Edit, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Edit Chat")
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Rounded.Delete,
                        contentDescription = "Delete ${ext.name}",
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun ApiKeysDialog(
    currentKeys: ExtensionApiKeys,
    onDismiss: () -> Unit,
    onSave: (ExtensionApiKeys) -> Unit
) {
    var youtubeInput by remember { mutableStateOf("") }
    var geminiInput by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("My API Keys (Optional)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Add your own YouTube or Gemini key to run live API extensions inside the app. Keys stay only on this phone and are never shown in full again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text("YouTube Key: ${currentKeys.maskedYouTubeKey()}", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = youtubeInput,
                    onValueChange = { youtubeInput = it },
                    label = { Text("New YouTube Data API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("ext_youtube_key_input")
                )
                if (currentKeys.hasYouTubeKey()) {
                    TextButton(
                        onClick = { onSave(currentKeys.copy(youtubeApiKey = "")) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Clear YouTube Key") }
                }

                Text("Gemini Key: ${currentKeys.maskedGeminiKey()}", style = MaterialTheme.typography.labelLarge)
                OutlinedTextField(
                    value = geminiInput,
                    onValueChange = { geminiInput = it },
                    label = { Text("New Gemini API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("ext_gemini_key_input")
                )
                if (currentKeys.hasGeminiKey()) {
                    TextButton(
                        onClick = { onSave(currentKeys.copy(geminiApiKey = "")) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Clear Gemini Key") }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val next = ExtensionApiKeys(
                        youtubeApiKey = if (youtubeInput.isNotBlank()) youtubeInput.trim() else currentKeys.youtubeApiKey,
                        geminiApiKey = if (geminiInput.isNotBlank()) geminiInput.trim() else currentKeys.geminiApiKey
                    )
                    onSave(next)
                },
                modifier = Modifier.heightIn(min = 48.dp).testTag("ext_save_keys_button")
            ) { Text("Save Keys") }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) { Text("Close") }
        }
    )
}
