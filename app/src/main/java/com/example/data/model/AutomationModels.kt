package com.example.data.model

import com.squareup.moshi.JsonClass

enum class StepKind(
    val id: String,
    val label: String,
    val hint: String,
    val needsTextValue: Boolean = false,
    val needsNumberValue: Boolean = false,
    val needsCoordinates: Boolean = false
) {
    OPEN_APP("open_app", "Open an App", "Example: Phone, YouTube, WhatsApp", needsTextValue = true),
    WAIT_SECONDS("wait_seconds", "Wait a Moment", "Seconds to pause before next step", needsNumberValue = true),
    TAP_PERCENT("tap_percent", "Tap a Spot on Screen", "Tap using screen percentage (50, 50 is center)", needsCoordinates = true),
    TAP_CENTER("tap_center", "Tap Center of Screen", "Press right in the middle of the screen"),
    LONG_PRESS_PERCENT("long_press_percent", "Press and Hold Spot", "Hold a spot on the screen for almost a second", needsCoordinates = true),
    SWIPE_DIRECTION("swipe_direction", "Swipe Screen", "Up, Down, Left, or Right", needsTextValue = true),
    TYPE_TEXT("type_text", "Type Words", "Write text into the selected typing box", needsTextValue = true),
    SPEAK_TEXT("speak_text", "Speak Message", "Read a custom message out loud", needsTextValue = true),
    CALL_NUMBER("call_number", "Call Phone Number", "Dial a saved phone number", needsTextValue = true),
    OPEN_LINK("open_link", "Open Web Link", "Example: https://youtube.com", needsTextValue = true),
    IF_TEXT_FOUND_TAP("if_text_found_tap", "If Words Found, Tap Them", "Search screen for text and tap it automatically", needsTextValue = true),
    GO_HOME("go_home", "Go Home", "Return to the home screen"),
    GO_BACK("go_back", "Go Back", "Move to previous screen"),
    TOGGLE_TORCH("toggle_torch", "Turn Flashlight On/Off", "Switch rear torch on or off"),
    VOLUME_UP("volume_up", "Volume Up", "Increase volume one step"),
    VOLUME_DOWN("volume_down", "Volume Down", "Decrease volume one step"),
    CURRENT_TIME("current_time", "Speak Current Time", "Read date and time out loud"),
    BATTERY_LEVEL("battery_level", "Speak Battery Level", "Read battery percentage out loud"),
    WEB_SEARCH("web_search", "Search the Web", "Find real answers online and read them aloud", needsTextValue = true),
    YOUTUBE_SEARCH("youtube_search", "Search YouTube", "Uses your own YouTube API key, or opens YouTube search", needsTextValue = true),
    GEMINI_ASK("gemini_ask", "Ask Gemini", "Uses your own Gemini API key to answer a prompt aloud", needsTextValue = true),
    RUN_ROUTINE("run_routine", "Run Saved Routine", "Run another saved routine by name", needsTextValue = true);

    companion object {
        fun fromId(id: String): StepKind? = entries.find { it.id == id }
    }
}

enum class TouchRecordAction {
    TAP,
    LONG_PRESS,
    SWIPE
}

@JsonClass(generateAdapter = true)
data class RecordedTouchEvent(
    val id: String,
    val action: TouchRecordAction,
    val startXPercent: Float,
    val startYPercent: Float,
    val endXPercent: Float = startXPercent,
    val endYPercent: Float = startYPercent,
    val waitBeforeMs: Long = 500L,
    val appPackage: String = "",
    val appLabel: String = ""
)

@JsonClass(generateAdapter = true)
data class RoutineStep(
    val id: String,
    val kindId: String,
    val displayValue: String = "",
    val numericValue: Int = 2,
    val xPercent: Float = 50f,
    val yPercent: Float = 50f
) {
    fun plainSummary(): String {
        val kind = StepKind.fromId(kindId) ?: return displayValue
        return when (kind) {
            StepKind.OPEN_APP -> "Open App: $displayValue"
            StepKind.WAIT_SECONDS -> "Wait $numericValue seconds"
            StepKind.TAP_PERCENT -> "Tap at ${xPercent.toInt()}%, ${yPercent.toInt()}%"
            StepKind.TAP_CENTER -> "Tap at center of screen"
            StepKind.LONG_PRESS_PERCENT -> "Press and hold at ${xPercent.toInt()}%, ${yPercent.toInt()}%"
            StepKind.SWIPE_DIRECTION -> "Swipe ${displayValue.ifBlank { "Down" }}"
            StepKind.TYPE_TEXT -> "Type text: \"$displayValue\""
            StepKind.SPEAK_TEXT -> "Speak: \"$displayValue\""
            StepKind.CALL_NUMBER -> "Call number: $displayValue"
            StepKind.OPEN_LINK -> "Open link: $displayValue"
            StepKind.IF_TEXT_FOUND_TAP -> "If \"$displayValue\" found, tap it"
            StepKind.WEB_SEARCH -> "Search web for: \"$displayValue\""
            StepKind.YOUTUBE_SEARCH -> "Search YouTube for: \"$displayValue\""
            StepKind.GEMINI_ASK -> "Ask Gemini: \"$displayValue\""
            StepKind.RUN_ROUTINE -> "Run saved routine: $displayValue"
            else -> kind.label
        }
    }
}

@JsonClass(generateAdapter = true)
data class AutomationRoutine(
    val id: String,
    val name: String,
    val isRecorded: Boolean,
    val steps: List<RoutineStep> = emptyList(),
    val recordedTouches: List<RecordedTouchEvent> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis()
)
