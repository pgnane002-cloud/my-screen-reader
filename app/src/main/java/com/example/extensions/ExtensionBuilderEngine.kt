package com.example.extensions

import com.example.data.model.ChatBubbleItem
import com.example.data.model.CustomExtension
import com.example.data.model.ExtensionApiKeys
import com.example.data.model.GestureType
import com.example.data.model.RoutineStep
import com.example.data.model.StepKind

enum class BuilderStage {
    ASK_GOAL,
    ASK_CLARIFICATION,
    ASK_HONEST_ALTERNATIVE,
    ASK_MORE_STEPS,
    ASK_NAME,
    ASK_TRIGGER,
    ASK_VOICE_PHRASE,
    ASK_GESTURE,
    READY_TO_SAVE
}

data class ExtensionDraftState(
    val editingId: String? = null,
    val stage: BuilderStage = BuilderStage.ASK_GOAL,
    val name: String = "",
    val originalGoal: String = "",
    val steps: List<RoutineStep> = emptyList(),
    val assignedGestureId: String = "",
    val assignedVoicePhrase: String = "",
    val pendingStepKind: StepKind? = null,
    val pendingAlternativeSteps: List<RoutineStep> = emptyList(),
    val testedAtMs: Long = 0L,
    val messages: List<ChatBubbleItem> = emptyList()
)

data class ExtensionReply(
    val draft: ExtensionDraftState,
    val speakText: String
)

/**
 * Pure Kotlin conversational builder that talks in simple Telugu or English,
 * asks one question at a time, never shows code, is honest about Android limits,
 * and produces real RoutineStep lists that run anywhere in the app.
 */
object ExtensionBuilderEngine {

    private data class ImpossibilityRule(
        val keywords: List<String>,
        val reason: String,
        val nearestDescription: String,
        val nearestSteps: List<RoutineStep>
    )

    private val impossibilityRules = listOf(
        ImpossibilityRule(
            keywords = listOf("hack", "crack", "steal password", "wifi password", "bypass lock", "unlock pin", "హ్యాక్", "పాస్‌వర్డ్ దొంగిలించు", "లాక్ బైపాస్"),
            reason = "Android security does not allow any app to bypass locks, crack passwords, or hack accounts.",
            nearestDescription = "I can open your phone Security Settings or Wi-Fi Settings safely instead.",
            nearestSteps = listOf(RoutineStep("alt_1", StepKind.OPEN_APP.id, "Settings"))
        ),
        ImpossibilityRule(
            keywords = listOf("record call", "call recording", "secret record", "spy", "కాల్ రికార్డ్", "రహస్యంగా రికార్డ్"),
            reason = "Android blocks apps from secretly recording phone calls or spying on other apps.",
            nearestDescription = "I can open your Phone Dialer and turn the volume up instead.",
            nearestSteps = listOf(
                RoutineStep("alt_1", StepKind.OPEN_APP.id, "Phone"),
                RoutineStep("alt_2", StepKind.VOLUME_UP.id)
            )
        ),
        ImpossibilityRule(
            keywords = listOf("bank transfer", "send money automatically", "auto pay", "upi without pin", "డబ్బు పంపు", "బ్యాంక్ ట్రాన్స్‌ఫర్"),
            reason = "For your safety, banking and UPI apps require your own PIN and cannot transfer money automatically in the background.",
            nearestDescription = "I can open your payment app so you can complete it safely yourself.",
            nearestSteps = listOf(RoutineStep("alt_1", StepKind.OPEN_APP.id, "PhonePe"))
        ),
        ImpossibilityRule(
            keywords = listOf("read whatsapp silently", "background whatsapp", "secretly read", "delete system app", "సిస్టమ్ యాప్ డిలీట్"),
            reason = "Android does not allow reading private chats secretly in the background or deleting built-in system apps.",
            nearestDescription = "I can open WhatsApp for you so MyScreenReader can read what is on screen.",
            nearestSteps = listOf(RoutineStep("alt_1", StepKind.OPEN_APP.id, "WhatsApp"))
        )
    )

    val suggestedGestures: List<GestureType> = listOf(
        GestureType.L_SHAPE,
        GestureType.REVERSE_L_SHAPE,
        GestureType.V_SHAPE,
        GestureType.CHECKMARK_SHAPE,
        GestureType.CIRCLE_CLOCKWISE,
        GestureType.DOUBLE_SHAKE
    )

    fun startNew(): ExtensionDraftState {
        val welcome = "Tell me in simple Telugu or English what you want this extension to do. " +
            "For example: Open YouTube, Search web for weather, Ask Gemini, or Check battery and time."
        return ExtensionDraftState(
            stage = BuilderStage.ASK_GOAL,
            messages = listOf(
                botBubble(
                    text = welcome,
                    choices = listOf(
                        "Open YouTube",
                        "Search web",
                        "Search YouTube",
                        "Ask Gemini",
                        "Time and battery",
                        "Turn on flashlight"
                    )
                )
            )
        )
    }

    fun startEditing(existing: CustomExtension): ExtensionDraftState {
        val summary = if (existing.steps.isEmpty()) {
            "No steps yet."
        } else {
            existing.steps.mapIndexed { idx, s -> "${idx + 1}. ${s.plainSummary()}" }.joinToString("; ")
        }
        val prompt = "Editing ${existing.name}. Current steps: $summary. What would you like to change?"
        return ExtensionDraftState(
            editingId = existing.id,
            stage = BuilderStage.ASK_MORE_STEPS,
            name = existing.name,
            originalGoal = existing.originalGoal,
            steps = existing.steps,
            assignedGestureId = existing.assignedGestureId,
            assignedVoicePhrase = existing.assignedVoicePhrase,
            testedAtMs = existing.testedAtMs,
            messages = existing.chatHistory + botBubble(
                text = prompt,
                choices = listOf(
                    "Add another step",
                    "Remove last step",
                    "Change name",
                    "Change trigger",
                    "Test step by step",
                    "Save Extension"
                )
            )
        )
    }

    fun markTested(draft: ExtensionDraftState): ExtensionReply {
        val updated = draft.copy(
            testedAtMs = System.currentTimeMillis(),
            stage = BuilderStage.READY_TO_SAVE,
            messages = draft.messages + botBubble(
                text = "Step-by-step test finished. Do you want to save ${draft.name.ifBlank { "this extension" }} now?",
                choices = listOf("Save Extension", "Add another step", "Remove last step")
            )
        )
        return ExtensionReply(updated, "Step by step test finished. Ready to save.")
    }

    fun processUserMessage(
        draft: ExtensionDraftState,
        rawInput: String,
        apiKeys: ExtensionApiKeys,
        availableRoutineNames: List<String> = emptyList()
    ): ExtensionReply {
        val input = rawInput.trim()
        if (input.isEmpty()) {
            val reply = "Please say or type a short answer first."
            return ExtensionReply(draft.copy(messages = draft.messages + botBubble(reply)), reply)
        }
        val lower = input.lowercase()
        val withUser = draft.copy(
            messages = draft.messages + userBubble(input),
            originalGoal = draft.originalGoal.ifBlank { input }
        )

        // Handle quick navigation commands anytime
        when {
            lower == "save extension" || lower == "save changes" || lower == "సేవ్ చేయి" -> {
                if (withUser.steps.isEmpty()) {
                    return respond(withUser, "Add at least one step before saving.", listOf("Add another step"))
                }
                if (withUser.name.isBlank()) {
                    return respond(
                        withUser.copy(stage = BuilderStage.ASK_NAME),
                        "What simple name should I give this extension?"
                    )
                }
                val testedHint = if (withUser.testedAtMs == 0L) {
                    "You have not tested it yet. You can tap Test step by step first, or tap Confirm Save."
                } else {
                    "All set. Tap Save Extension to save ${withUser.name}."
                }
                return respond(
                    withUser.copy(stage = BuilderStage.READY_TO_SAVE),
                    testedHint,
                    listOf("Test step by step", "Save Extension")
                )
            }
            lower == "remove last step" || lower == "చివరిది తీసివేయి" -> {
                if (withUser.steps.isEmpty()) {
                    return respond(withUser.copy(stage = BuilderStage.ASK_GOAL), "There are no steps to remove yet. What should this extension do?")
                }
                val removed = withUser.steps.last()
                val remaining = withUser.steps.dropLast(1)
                return respond(
                    withUser.copy(steps = remaining, testedAtMs = 0L, stage = if (remaining.isEmpty()) BuilderStage.ASK_GOAL else BuilderStage.ASK_MORE_STEPS),
                    "Removed: ${removed.plainSummary()}. You now have ${remaining.size} step(s).",
                    if (remaining.isEmpty()) listOf("Open YouTube", "Search web", "Time and battery") else listOf("Add another step", "Test step by step", "Name & finish")
                )
            }
            lower == "change name" || lower == "పేరు మార్చు" -> {
                return respond(withUser.copy(stage = BuilderStage.ASK_NAME), "What new simple name do you want?")
            }
            lower == "change trigger" || lower == "ట్రిగ్గర్ మార్చు" -> {
                return respond(
                    withUser.copy(stage = BuilderStage.ASK_TRIGGER),
                    "How do you want to start this extension?",
                    listOf("Voice phrase", "Gesture", "Keep in list only")
                )
            }
            lower == "add another step" || lower == "మరో అడుగు జోడించు" -> {
                return respond(
                    withUser.copy(stage = BuilderStage.ASK_GOAL, pendingStepKind = null),
                    "Sure! What should the next step do?",
                    listOf("Open an app", "Search web", "Search YouTube", "Ask Gemini", "Speak time", "Wait 2 seconds")
                )
            }
            lower == "name & finish" || lower == "done adding" || lower == "finish" || lower == "అయిపోయింది" -> {
                return if (withUser.name.isBlank()) {
                    respond(withUser.copy(stage = BuilderStage.ASK_NAME), "What simple name should I give this extension?")
                } else {
                    respond(
                        withUser.copy(stage = BuilderStage.ASK_TRIGGER),
                        "Should I assign a voice phrase or gesture to ${withUser.name}?",
                        listOf("Voice phrase", "Gesture", "Keep in list only")
                    )
                }
            }
        }

        return when (withUser.stage) {
            BuilderStage.ASK_GOAL -> handleGoalInput(withUser, input, lower, apiKeys, availableRoutineNames)
            BuilderStage.ASK_CLARIFICATION -> handleClarificationInput(withUser, input, apiKeys)
            BuilderStage.ASK_HONEST_ALTERNATIVE -> handleAlternativeChoice(withUser, lower)
            BuilderStage.ASK_MORE_STEPS -> handleGoalInput(withUser, input, lower, apiKeys, availableRoutineNames)
            BuilderStage.ASK_NAME -> {
                val cleanName = input.take(40)
                respond(
                    withUser.copy(name = cleanName, stage = BuilderStage.ASK_TRIGGER),
                    "Named it $cleanName. How do you want to run it?",
                    listOf("Voice phrase", "Gesture", "Keep in list only")
                )
            }
            BuilderStage.ASK_TRIGGER -> handleTriggerChoice(withUser, lower)
            BuilderStage.ASK_VOICE_PHRASE -> {
                val phrase = input.trim()
                respond(
                    withUser.copy(assignedVoicePhrase = phrase, stage = BuilderStage.READY_TO_SAVE),
                    "Voice phrase set to \"$phrase\". Tap Test step by step to try it before saving.",
                    listOf("Test step by step", "Assign gesture too", "Save Extension")
                )
            }
            BuilderStage.ASK_GESTURE -> handleGestureChoice(withUser, input, lower)
            BuilderStage.READY_TO_SAVE -> {
                if (lower.contains("gesture")) {
                    respond(
                        withUser.copy(stage = BuilderStage.ASK_GESTURE),
                        "Pick a gesture to run this extension.",
                        suggestedGestures.map { it.displayName } + "Skip"
                    )
                } else if (lower.contains("voice")) {
                    respond(
                        withUser.copy(stage = BuilderStage.ASK_VOICE_PHRASE),
                        "Say or type the voice phrase (Telugu or English) to run this extension."
                    )
                } else {
                    handleGoalInput(withUser, input, lower, apiKeys, availableRoutineNames)
                }
            }
        }
    }

    private fun handleGoalInput(
        draft: ExtensionDraftState,
        input: String,
        lower: String,
        apiKeys: ExtensionApiKeys,
        availableRoutineNames: List<String>
    ): ExtensionReply {
        // 1. Honest check for impossible requests FIRST
        val impossible = impossibilityRules.firstOrNull { rule ->
            rule.keywords.any { kw -> lower.contains(kw) }
        }
        if (impossible != null) {
            val msg = "I cannot do that: ${impossible.reason} ${impossible.nearestDescription}"
            return respond(
                draft.copy(
                    stage = BuilderStage.ASK_HONEST_ALTERNATIVE,
                    pendingAlternativeSteps = impossible.nearestSteps
                ),
                msg,
                listOf("Yes, build nearest way", "Try something else")
            )
        }

        // 2. Parse supported steps in Telugu or English
        val parsed = parseStepsFromSentence(input, lower, availableRoutineNames)
        if (parsed.needsClarificationFor != null) {
            val kind = parsed.needsClarificationFor
            val extraNote = when {
                kind == StepKind.YOUTUBE_SEARCH && !apiKeys.hasYouTubeKey() ->
                    " Note: your YouTube API key is not added yet, so testing will offer opening YouTube search directly until you add your key."
                kind == StepKind.GEMINI_ASK && !apiKeys.hasGeminiKey() ->
                    " Note: your Gemini API key is not added yet. You can add it in My API Keys or use Web Search instead."
                else -> ""
            }
            val q = when (kind) {
                StepKind.OPEN_APP -> "Which app do you want to open? Say the app name."
                StepKind.WEB_SEARCH -> "What words should I search on the web?"
                StepKind.YOUTUBE_SEARCH -> "What video or song should I search on YouTube?$extraNote"
                StepKind.GEMINI_ASK -> "What should I ask Gemini?$extraNote"
                StepKind.CALL_NUMBER -> "Which phone number should I call?"
                StepKind.RUN_ROUTINE -> if (availableRoutineNames.isEmpty()) {
                    "You do not have any saved routines yet. Try another action like Open App or Search Web."
                } else {
                    "Which saved routine should I run?"
                }
                StepKind.SPEAK_TEXT -> "What message should I speak out loud?"
                StepKind.TYPE_TEXT -> "What words should I type?"
                StepKind.IF_TEXT_FOUND_TAP -> "What button or word on screen should I tap?"
                else -> "Please give me the detail for ${kind.label}."
            }
            val choices = if (kind == StepKind.RUN_ROUTINE) availableRoutineNames.take(5) else emptyList()
            return respond(
                draft.copy(
                    stage = if (kind == StepKind.RUN_ROUTINE && availableRoutineNames.isEmpty()) BuilderStage.ASK_GOAL else BuilderStage.ASK_CLARIFICATION,
                    pendingStepKind = if (kind == StepKind.RUN_ROUTINE && availableRoutineNames.isEmpty()) null else kind
                ),
                q,
                choices
            )
        }

        if (parsed.steps.isNotEmpty()) {
            val keyWarning = buildString {
                if (parsed.steps.any { it.kindId == StepKind.YOUTUBE_SEARCH.id } && !apiKeys.hasYouTubeKey()) {
                    append(" Note: YouTube API key is not added yet — add it in My API Keys for in-app results, or I will offer opening YouTube search.")
                }
                if (parsed.steps.any { it.kindId == StepKind.GEMINI_ASK.id } && !apiKeys.hasGeminiKey()) {
                    append(" Note: Gemini API key is not added yet — add it in My API Keys so this step can get real answers.")
                }
            }
            val newSteps = draft.steps + parsed.steps
            val addedSummary = parsed.steps.joinToString(", then ") { it.plainSummary() }
            return respond(
                draft.copy(steps = newSteps, testedAtMs = 0L, stage = BuilderStage.ASK_MORE_STEPS),
                "Added: $addedSummary.$keyWarning What next?",
                listOf("Add another step", "Test step by step", "Name & finish", "Remove last step")
            )
        }

        return respond(
            draft.copy(stage = BuilderStage.ASK_GOAL),
            "I am not sure which action you want yet. Tell me simply, like Open YouTube, Search web for news, Ask Gemini, Turn on flashlight, or Check time and battery.",
            listOf("Open an app", "Search web", "Search YouTube", "Ask Gemini", "Time and battery")
        )
    }

    private fun handleClarificationInput(
        draft: ExtensionDraftState,
        input: String,
        apiKeys: ExtensionApiKeys
    ): ExtensionReply {
        val kind = draft.pendingStepKind ?: return respond(draft.copy(stage = BuilderStage.ASK_GOAL), "What should this extension do?")
        val newStep = RoutineStep(
            id = "ext_${System.currentTimeMillis()}_${draft.steps.size}",
            kindId = kind.id,
            displayValue = input.trim()
        )
        val extra = when {
            kind == StepKind.YOUTUBE_SEARCH && !apiKeys.hasYouTubeKey() ->
                " (Add your YouTube key in My API Keys anytime to read results inside the app.)"
            kind == StepKind.GEMINI_ASK && !apiKeys.hasGeminiKey() ->
                " (Add your Gemini key in My API Keys before running this step.)"
            else -> ""
        }
        return respond(
            draft.copy(
                steps = draft.steps + newStep,
                pendingStepKind = null,
                testedAtMs = 0L,
                stage = BuilderStage.ASK_MORE_STEPS
            ),
            "Added: ${newStep.plainSummary()}.$extra Do you want to add another step or finish?",
            listOf("Add another step", "Test step by step", "Name & finish", "Remove last step")
        )
    }

    private fun handleAlternativeChoice(draft: ExtensionDraftState, lower: String): ExtensionReply {
        return if (lower.contains("yes") || lower.contains("nearest") || lower.contains("అవును")) {
            val alt = draft.pendingAlternativeSteps
            if (alt.isEmpty()) {
                return respond(draft.copy(stage = BuilderStage.ASK_GOAL), "Tell me what else you would like to build.")
            }
            val added = alt.mapIndexed { idx, s -> s.copy(id = "ext_${System.currentTimeMillis()}_$idx") }
            respond(
                draft.copy(
                    steps = draft.steps + added,
                    pendingAlternativeSteps = emptyList(),
                    testedAtMs = 0L,
                    stage = BuilderStage.ASK_MORE_STEPS
                ),
                "Okay, added the nearest real option: ${added.joinToString(", ") { it.plainSummary() }}. What next?",
                listOf("Add another step", "Test step by step", "Name & finish")
            )
        } else {
            respond(
                draft.copy(pendingAlternativeSteps = emptyList(), stage = BuilderStage.ASK_GOAL),
                "No problem. Tell me another task you want to build.",
                listOf("Open an app", "Search web", "Time and battery", "Turn on flashlight")
            )
        }
    }

    private fun handleTriggerChoice(draft: ExtensionDraftState, lower: String): ExtensionReply {
        return when {
            lower.contains("voice") || lower.contains("వాయిస్") -> {
                respond(
                    draft.copy(stage = BuilderStage.ASK_VOICE_PHRASE),
                    "Say or type the voice phrase in Telugu or English that should start ${draft.name.ifBlank { "this extension" }}."
                )
            }
            lower.contains("gesture") || lower.contains("సంజ్ఞ") -> {
                respond(
                    draft.copy(stage = BuilderStage.ASK_GESTURE),
                    "Choose a gesture to run ${draft.name.ifBlank { "this extension" }}.",
                    suggestedGestures.map { it.displayName } + "Skip"
                )
            }
            else -> {
                respond(
                    draft.copy(stage = BuilderStage.READY_TO_SAVE),
                    "Okay, saved in your extensions list. Let us test it step by step before saving!",
                    listOf("Test step by step", "Save Extension")
                )
            }
        }
    }

    private fun handleGestureChoice(draft: ExtensionDraftState, input: String, lower: String): ExtensionReply {
        if (lower == "skip" || lower.contains("వద్దు")) {
            return respond(
                draft.copy(stage = BuilderStage.READY_TO_SAVE),
                "Skipped gesture. Tap Test step by step to check your extension before saving.",
                listOf("Test step by step", "Save Extension")
            )
        }
        val matched = suggestedGestures.firstOrNull {
            it.displayName.equals(input, ignoreCase = true) ||
                lower.contains(it.displayName.lowercase())
        } ?: suggestedGestures.first()
        return respond(
            draft.copy(assignedGestureId = matched.id, stage = BuilderStage.READY_TO_SAVE),
            "Gesture set to ${matched.displayName}. Tap Test step by step to check it before saving.",
            listOf("Test step by step", "Voice phrase", "Save Extension")
        )
    }

    private data class ParseResult(
        val steps: List<RoutineStep> = emptyList(),
        val needsClarificationFor: StepKind? = null
    )

    private fun parseStepsFromSentence(
        input: String,
        lower: String,
        availableRoutineNames: List<String>
    ): ParseResult {
        val steps = mutableListOf<RoutineStep>()
        val now = System.currentTimeMillis()
        fun add(kind: StepKind, value: String = "", num: Int = 2) {
            steps.add(RoutineStep("ext_${now}_${steps.size}", kind.id, value, num))
        }

        // Exact quick buttons / common intents
        when {
            lower == "open an app" || lower == "యాప్ తెరువు" -> return ParseResult(needsClarificationFor = StepKind.OPEN_APP)
            lower == "search web" || lower == "వెబ్ సెర్చ్" -> return ParseResult(needsClarificationFor = StepKind.WEB_SEARCH)
            lower == "search youtube" || lower == "యూట్యూబ్ సెర్చ్" -> return ParseResult(needsClarificationFor = StepKind.YOUTUBE_SEARCH)
            lower == "ask gemini" || lower == "జెమినిని అడుగు" -> return ParseResult(needsClarificationFor = StepKind.GEMINI_ASK)
            lower == "run routine" || lower == "రూటీన్ నడుపు" -> return ParseResult(needsClarificationFor = StepKind.RUN_ROUTINE)
        }

        if (lower.contains("time") || lower.contains("సమయం") || lower.contains("టైమ్")) {
            add(StepKind.CURRENT_TIME)
        }
        if (lower.contains("battery") || lower.contains("బ్యాటరీ")) {
            add(StepKind.BATTERY_LEVEL)
        }
        if (lower.contains("flashlight") || lower.contains("torch") || lower.contains("లైట్") || lower.contains("టార్చ్") || lower.contains("ఫ్లాష్")) {
            add(StepKind.TOGGLE_TORCH)
        }
        if (lower.contains("volume up") || lower.contains("louder") || lower.contains("శబ్దం పెంచు")) {
            add(StepKind.VOLUME_UP)
        } else if (lower.contains("volume down") || lower.contains("quieter") || lower.contains("శబ్దం తగ్గించు")) {
            add(StepKind.VOLUME_DOWN)
        }
        if (lower.contains("go home") || lower == "home" || lower.contains("హోమ్")) {
            add(StepKind.GO_HOME)
        }
        if (lower.contains("go back") || lower == "back" || lower.contains("వెనక్కి")) {
            add(StepKind.GO_BACK)
        }
        if (lower.contains("wait") || lower.contains("ఆగు")) {
            val sec = Regex("""(\d+)""").find(lower)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 30) ?: 2
            add(StepKind.WAIT_SECONDS, num = sec)
        }

        // Open known apps
        val openAppMatch = Regex("""(?:open|launch|start)\s+([a-zA-Z0-9\s]+?)(?:\s+and\s+|\s*,|$)""", RegexOption.IGNORE_CASE).find(input)
        val knownApps = listOf("youtube", "whatsapp", "phone", "camera", "settings", "chrome", "maps", "gmail", "spotify", "telegram", "messages")
        if (openAppMatch != null && !lower.contains("search youtube")) {
            val appName = openAppMatch.groupValues[1].trim()
            if (appName.isNotBlank() && !appName.equals("an app", true)) {
                add(StepKind.OPEN_APP, appName)
            }
        } else if ((lower.contains("తెరువు") || lower.contains("ఓపెన్")) && !lower.contains("వెతుకు")) {
            val appFound = knownApps.firstOrNull { lower.contains(it) }
            if (appFound != null) add(StepKind.OPEN_APP, appFound.replaceFirstChar { it.uppercase() })
            else if (steps.isEmpty()) return ParseResult(needsClarificationFor = StepKind.OPEN_APP)
        }

        // YouTube search
        if (lower.contains("youtube") && (lower.contains("search") || lower.contains("find") || lower.contains("video") || lower.contains("song") || lower.contains("వెతుకు") || lower.contains("పాట") || lower.contains("వీడియో"))) {
            val q = extractQueryAfter(input, listOf("youtube for", "youtube", "search for", "for", "గురించి"))
            if (q.isNotBlank()) add(StepKind.YOUTUBE_SEARCH, q)
            else return ParseResult(needsClarificationFor = StepKind.YOUTUBE_SEARCH)
        } else if (lower.contains("gemini") || lower.contains("జెమిని")) {
            val q = extractQueryAfter(input, listOf("ask gemini to", "ask gemini", "gemini to", "gemini"))
            if (q.isNotBlank()) add(StepKind.GEMINI_ASK, q)
            else return ParseResult(needsClarificationFor = StepKind.GEMINI_ASK)
        } else if (lower.contains("search") || lower.contains("google") || lower.contains("వెతుకు") || lower.contains("శోధన")) {
            val q = extractQueryAfter(input, listOf("search web for", "search for", "search", "google", "వెతుకు"))
            if (q.isNotBlank()) add(StepKind.WEB_SEARCH, q)
            else return ParseResult(needsClarificationFor = StepKind.WEB_SEARCH)
        }

        // Saved routine match
        if (lower.contains("routine") || lower.contains("రూటీన్")) {
            val match = availableRoutineNames.firstOrNull { lower.contains(it.lowercase()) }
            if (match != null) add(StepKind.RUN_ROUTINE, match)
            else if (steps.isEmpty()) return ParseResult(needsClarificationFor = StepKind.RUN_ROUTINE)
        }

        // Call number
        if (lower.contains("call") || lower.contains("కాల్")) {
            val digits = input.filter { it.isDigit() || it == '+' }
            if (digits.length >= 3) add(StepKind.CALL_NUMBER, digits)
            else if (steps.isEmpty()) return ParseResult(needsClarificationFor = StepKind.CALL_NUMBER)
        }

        // Speak custom message
        if ((lower.startsWith("say ") || lower.startsWith("speak ")) && steps.isEmpty()) {
            val msg = input.substringAfter(" ").trim()
            if (msg.isNotBlank()) add(StepKind.SPEAK_TEXT, msg)
            else return ParseResult(needsClarificationFor = StepKind.SPEAK_TEXT)
        }

        // Tap word on screen
        if ((lower.startsWith("tap ") || lower.startsWith("press ")) && steps.isEmpty()) {
            val target = input.substringAfter(" ").trim()
            if (target.isNotBlank()) add(StepKind.IF_TEXT_FOUND_TAP, target)
            else return ParseResult(needsClarificationFor = StepKind.IF_TEXT_FOUND_TAP)
        }

        return ParseResult(steps = steps)
    }

    private fun extractQueryAfter(input: String, markers: List<String>): String {
        val lower = input.lowercase()
        for (marker in markers) {
            val idx = lower.indexOf(marker)
            if (idx >= 0) {
                val tail = input.substring(idx + marker.length).trim(' ', ':', ',', '"', '.')
                if (tail.isNotBlank() && !tail.equals("for", true)) {
                    return tail
                }
            }
        }
        return ""
    }

    private fun respond(
        draft: ExtensionDraftState,
        text: String,
        choices: List<String> = emptyList()
    ): ExtensionReply {
        return ExtensionReply(
            draft = draft.copy(messages = draft.messages + botBubble(text, choices)),
            speakText = text
        )
    }

    private fun botBubble(text: String, choices: List<String> = emptyList()): ChatBubbleItem =
        ChatBubbleItem(
            id = "bot_${System.nanoTime()}",
            fromUser = false,
            text = text,
            choices = choices
        )

    private fun userBubble(text: String): ChatBubbleItem =
        ChatBubbleItem(
            id = "usr_${System.nanoTime()}",
            fromUser = true,
            text = text
        )
}
