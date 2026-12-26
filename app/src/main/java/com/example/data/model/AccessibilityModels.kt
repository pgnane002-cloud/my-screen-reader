package com.example.data.model

import com.squareup.moshi.JsonClass

enum class EarconType(
    val id: String,
    val displayName: String,
    val description: String,
    val category: String
) {
    BUTTON("button", "Button", "Short crisp click when landing on a button", "Items"),
    HEADING("heading", "Heading", "Deep soft tone for section headings", "Items"),
    LINK("link", "Link", "High bright ping for clickable links", "Items"),
    EDIT_EMPTY("edit_empty", "Empty Edit Box", "Light keyboard click for an empty typing box", "Items"),
    EDIT_FILLED("edit_filled", "Filled Edit Box", "Double keyboard tap when text is already typed", "Items"),
    CHECKBOX_CHECKED("checkbox_checked", "Checkbox Checked", "Rising two-note chime when checked", "Controls"),
    CHECKBOX_UNCHECKED("checkbox_unchecked", "Checkbox Unchecked", "Falling two-note tone when unchecked", "Controls"),
    SWITCH_ON("switch_on", "Switch On", "Rising toggle chime", "Controls"),
    SWITCH_OFF("switch_off", "Switch Off", "Falling toggle tone", "Controls"),
    RADIO_SELECTED("radio_selected", "Radio Selected", "Warm confirmed tick", "Controls"),
    RADIO_UNSELECTED("radio_unselected", "Radio Not Selected", "Muted hollow tick", "Controls"),
    SLIDER("slider", "Slider", "Pitch changes with the slider percentage", "Controls"),
    LIST_ITEM("list_item", "List Item", "Soft gentle tick for rows in a list", "Items"),
    TAB_SELECTED("tab_selected", "Selected Tab", "Bright resonant tone for active tab", "Controls"),
    TAB_UNSELECTED("tab_unselected", "Unselected Tab", "Dull soft tone for inactive tab", "Controls"),
    IMAGE("image", "Image", "Soft camera shutter sound", "Items"),
    DISABLED("disabled", "Disabled Item", "Low dull thud for dimmed controls", "Status"),
    BOUNDARY("boundary", "First / Last Item", "Double boundary chime at top or bottom", "Movement"),
    FOCUS_NEXT("focus_next", "Move Next", "Short tick pitched slightly upward", "Movement"),
    FOCUS_PREV("focus_prev", "Move Previous", "Short tick pitched slightly downward", "Movement"),
    ACTIVATE("activate", "Activate / Tap", "Crisp confirmation pop when pressing", "Movement"),
    BACK_HOME("back_home", "Back / Home", "Soft descending closing tone", "Movement"),
    CANNOT_MOVE("cannot_move", "Cannot Move Further", "Short bump warning at edge", "Movement"),
    WINDOW_OPENED("window_opened", "App / Window Opened", "Gentle ascending opening chord", "Status"),
    NOTIFICATION("notification", "Notification", "Gentle calming bell chime", "Status");

    companion object {
        fun fromId(id: String): EarconType? = entries.find { it.id == id }
    }
}

enum class SoundPresetScheme(val id: String, val displayName: String, val description: String) {
    DEFAULT("preset_default", "Default", "Balanced clear clicks and soft musical cues"),
    SOFT("preset_soft", "Soft", "Gentle warm low-fatigue sine tones"),
    SHARP("preset_sharp", "Sharp", "Bright high-clarity ticks for noisy places"),
    MUSICAL("preset_musical", "Musical", "Rich melodic harmonic chimes"),
    SOUND_ONLY("preset_sound_only", "Sound Only", "Expressive audio cues with no spoken item labels");

    companion object {
        fun fromId(id: String): SoundPresetScheme? = entries.find { it.id == id }
    }
}

enum class SoundTimingMode(val id: String, val displayName: String) {
    BEFORE_SPEECH("before", "Before Speech"),
    WITH_SPEECH("with", "With Speech"),
    SOUND_ONLY("sound_only", "Sound Only (Mute Labels)");

    companion object {
        fun fromId(id: String): SoundTimingMode = entries.find { it.id == id } ?: WITH_SPEECH
    }
}

enum class ToneWaveform(val id: String, val displayName: String) {
    SINE("sine", "Soft Sine"),
    TRIANGLE("triangle", "Warm Triangle"),
    SQUARE("square", "Crisp Square"),
    CLICK("click", "Sharp Click");

    companion object {
        fun fromId(id: String): ToneWaveform = entries.find { it.id == id } ?: SINE
    }
}

enum class VibrationStyle(val id: String, val displayName: String) {
    NONE("none", "No Vibration"),
    LIGHT_TICK("light_tick", "Light Tick"),
    DOUBLE_TAP("double_tap", "Double Tap"),
    MEDIUM_PULSE("medium_pulse", "Medium Pulse"),
    HEAVY_THUD("heavy_thud", "Heavy Thud"),
    RISING("rising", "Rising Pattern"),
    FALLING("falling", "Falling Pattern");

    companion object {
        fun fromId(id: String): VibrationStyle = entries.find { it.id == id } ?: LIGHT_TICK
    }
}

@JsonClass(generateAdapter = true)
data class EarconToneSpec(
    val waveformId: String = ToneWaveform.SINE.id,
    val startFreqHz: Float = 520f,
    val endFreqHz: Float = 520f,
    val durationMs: Int = 55,
    val secondFreqHz: Float = 0f,
    val secondDelayMs: Int = 0
)

@JsonClass(generateAdapter = true)
data class CustomSoundScheme(
    val id: String,
    val name: String,
    val toneOverrides: Map<String, EarconToneSpec> = emptyMap(),
    val customAudioUris: Map<String, String> = emptyMap(),
    val vibrationOverrides: Map<String, String> = emptyMap()
)

@JsonClass(generateAdapter = true)
data class SoundFeedbackSettings(
    val enabled: Boolean = true,
    val volume: Float = 0.75f,
    val activeSchemeId: String = SoundPresetScheme.DEFAULT.id,
    val timingModeId: String = SoundTimingMode.WITH_SPEECH.id,
    val customSchemes: List<CustomSoundScheme> = emptyList(),
    val vibrationByType: Map<String, String> = emptyMap()
)

enum class FocusDetailLevel(val id: String, val displayName: String, val description: String) {
    SIMPLE(
        "simple",
        "Simple",
        "Only main buttons, headings, links, edit boxes, and controls. Skips small text pieces."
    ),
    NORMAL(
        "normal",
        "Normal (Default)",
        "All clickable items separately (including small buttons like Copy code) plus meaningful text."
    ),
    DETAILED(
        "detailed",
        "Detailed",
        "Every text piece and every small element, even inside containers."
    );

    companion object {
        fun fromId(id: String): FocusDetailLevel = entries.find { it.id == id } ?: NORMAL
    }
}

@JsonClass(generateAdapter = true)
data class FocusSettings(
    val detailLevelId: String = FocusDetailLevel.NORMAL.id,
    val readUnlabelledButtons: Boolean = true,
    val groupSimilarItems: Boolean = false,
    val readDecorativeImages: Boolean = false
)

enum class NavigationMode(
    val id: String,
    val displayName: String,
    val pluralEmptyName: String,
    val readingControlLabel: String = displayName
) {
    DEFAULT("default", "Default Items", "items", "Default"),
    HEADINGS("headings", "Headings", "headings", "Headings"),
    HEADING_1("heading_1", "Heading Level 1", "level 1 headings"),
    HEADING_2("heading_2", "Heading Level 2", "level 2 headings"),
    HEADING_3("heading_3", "Heading Level 3", "level 3 headings"),
    BUTTONS("buttons", "Buttons", "buttons", "Buttons"),
    LINKS("links", "Links", "links", "Links"),
    CONTROLS("controls", "Controls", "controls", "Controls"),
    EDIT_BOXES("edit_boxes", "Edit Boxes", "edit boxes", "Edit boxes"),
    IMAGES("images", "Images", "images"),
    LISTS("lists", "Lists", "lists"),
    LANDMARKS("landmarks", "Landmarks", "sections"),
    CHARACTERS("characters", "Characters", "characters", "Characters"),
    WORDS("words", "Words", "words", "Words"),
    LINES("lines", "Lines", "lines", "Lines"),
    PARAGRAPHS("paragraphs", "Paragraphs", "paragraphs");

    companion object {
        val readingControls: List<NavigationMode> = listOf(
            DEFAULT,
            HEADINGS,
            BUTTONS,
            LINKS,
            CONTROLS,
            EDIT_BOXES,
            CHARACTERS,
            WORDS,
            LINES
        )

        fun fromId(id: String): NavigationMode = entries.find { it.id == id } ?: DEFAULT
    }
}

data class ScreenStopSummary(
    val index: Int,
    val label: String,
    val roleName: String,
    val earconType: EarconType,
    val positionText: String,
    val category: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

data class TtsEngineOption(
    val packageName: String,
    val label: String
)

data class TtsVoiceOption(
    val name: String,
    val localeTag: String,
    val displayName: String,
    val isTelugu: Boolean,
    val isEnglish: Boolean,
    val isOffline: Boolean
)
