package com.example.data.model

import com.squareup.moshi.JsonClass

/**
 * Per-category speech verbosity controls.
 * Every option defaults to ON and is persisted in DataStore.
 */
@JsonClass(generateAdapter = true)
data class VerbositySettings(
    val speakDoubleTapHint: Boolean = true,
    val speakItemType: Boolean = true,
    val speakUnlabeledIcons: Boolean = true,
    val speakPosition: Boolean = true,
    val speakPercentage: Boolean = true,
    val speakHints: Boolean = true,
    val speakPunctuation: Boolean = true,
    val speakCapitals: Boolean = true,
    val speakDetailedDescription: Boolean = true,
    val speakScreenCornerPosition: Boolean = false,
    val readInaccessibleScreens: Boolean = true
)

/**
 * Metadata for a user-created chat extension (no code shown to the user).
 * Execution uses the linked AutomationRoutine steps so gestures and voice commands work everywhere.
 */
@JsonClass(generateAdapter = true)
data class ChatBubbleItem(
    val id: String,
    val fromUser: Boolean,
    val text: String,
    val choices: List<String> = emptyList(),
    val timestampMs: Long = System.currentTimeMillis()
)

@JsonClass(generateAdapter = true)
data class CustomExtension(
    val id: String,
    val name: String,
    val originalGoal: String,
    val steps: List<RoutineStep> = emptyList(),
    val assignedGestureId: String = "",
    val assignedVoicePhrase: String = "",
    val testedAtMs: Long = 0L,
    val chatHistory: List<ChatBubbleItem> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)

/**
 * Optional user-supplied API keys stored locally on this phone only.
 * Never hardcoded, never logged, and masked in the UI.
 */
@JsonClass(generateAdapter = true)
data class ExtensionApiKeys(
    val youtubeApiKey: String = "",
    val geminiApiKey: String = ""
) {
    fun hasYouTubeKey(): Boolean = youtubeApiKey.isNotBlank()
    fun hasGeminiKey(): Boolean = geminiApiKey.isNotBlank()

    fun maskedYouTubeKey(): String = maskKey(youtubeApiKey)
    fun maskedGeminiKey(): String = maskKey(geminiApiKey)

    private fun maskKey(key: String): String {
        val clean = key.trim()
        if (clean.isEmpty()) return "Not added"
        return if (clean.length <= 4) "Saved" else "Saved (ends in ${clean.takeLast(4)})"
    }
}
