package com.example.data.model

import com.squareup.moshi.JsonClass

enum class GestureCategory(val displayName: String) {
    SINGLE_TOUCH("One-Finger Touch"),
    SWIPE_PATTERNS("Back-and-Forth Swipes"),
    MULTI_FINGER("Multi-Finger Touches"),
    SHAPES("Drawn Shapes"),
    PHONE_MOTION("Phone Movement"),
    VOICE("Voice Command")
}

enum class GestureSensitivity(
    val id: String,
    val displayName: String,
    val description: String,
    val minSwipeDp: Float,
    val tapMaxTravelDp: Float,
    val multiTapWindowMs: Long,
    val longPressMs: Long
) {
    LOW(
        id = "low",
        displayName = "Low",
        description = "Needs longer swipes and steadier taps to avoid accidental triggers.",
        minSwipeDp = 50f,
        tapMaxTravelDp = 24f,
        multiTapWindowMs = 380L,
        longPressMs = 620L
    ),
    NORMAL(
        id = "normal",
        displayName = "Normal",
        description = "Balanced distance and timing. Best for everyday use.",
        minSwipeDp = 32f,
        tapMaxTravelDp = 28f,
        multiTapWindowMs = 480L,
        longPressMs = 500L
    ),
    HIGH(
        id = "high",
        displayName = "High",
        description = "Responds to shorter swipes and gives extra time for double or triple taps.",
        minSwipeDp = 20f,
        tapMaxTravelDp = 34f,
        multiTapWindowMs = 600L,
        longPressMs = 420L
    );

    companion object {
        fun fromId(id: String): GestureSensitivity = entries.find { it.id == id } ?: NORMAL
    }
}

/**
 * Complete catalog of customizable gestures. None are hardcoded to fixed actions.
 */
enum class GestureType(
    val id: String,
    val displayName: String,
    val description: String,
    val category: GestureCategory
) {
    // One-finger touch
    SINGLE_TAP("single_tap", "Single Tap", "Touch once quickly with one finger", GestureCategory.SINGLE_TOUCH),
    DOUBLE_TAP("double_tap", "Double Tap", "Tap twice quickly with one finger", GestureCategory.SINGLE_TOUCH),
    TRIPLE_TAP("triple_tap", "Triple Tap", "Tap three times quickly with one finger", GestureCategory.SINGLE_TOUCH),
    LONG_PRESS("long_press", "Long Press", "Press and hold with one finger", GestureCategory.SINGLE_TOUCH),
    DOUBLE_TAP_HOLD("double_tap_hold", "Double Tap and Hold", "Tap twice and keep your finger down", GestureCategory.SINGLE_TOUCH),
    SWIPE_RIGHT("swipe_right", "Swipe Right", "Slide one finger to the right", GestureCategory.SINGLE_TOUCH),
    SWIPE_LEFT("swipe_left", "Swipe Left", "Slide one finger to the left", GestureCategory.SINGLE_TOUCH),
    SWIPE_UP("swipe_up", "Swipe Up", "Slide one finger upward", GestureCategory.SINGLE_TOUCH),
    SWIPE_DOWN("swipe_down", "Swipe Down", "Slide one finger downward", GestureCategory.SINGLE_TOUCH),

    // Back-and-forth swipes
    SWIPE_UP_DOWN("swipe_up_down", "Swipe Up then Down", "Slide up and back down in one motion", GestureCategory.SWIPE_PATTERNS),
    SWIPE_DOWN_UP("swipe_down_up", "Swipe Down then Up", "Slide down and back up in one motion", GestureCategory.SWIPE_PATTERNS),
    SWIPE_LEFT_RIGHT("swipe_left_right", "Swipe Left then Right", "Slide left and back right in one motion", GestureCategory.SWIPE_PATTERNS),
    SWIPE_RIGHT_LEFT("swipe_right_left", "Swipe Right then Left", "Slide right and back left in one motion", GestureCategory.SWIPE_PATTERNS),

    // Multi-finger
    TWO_FINGER_TAP("two_tap", "Two-Finger Tap", "Tap once with two fingers", GestureCategory.MULTI_FINGER),
    TWO_FINGER_DOUBLE_TAP("two_double_tap", "Two-Finger Double Tap", "Tap twice with two fingers", GestureCategory.MULTI_FINGER),
    TWO_FINGER_TRIPLE_TAP("two_triple_tap", "Two-Finger Triple Tap", "Tap three times with two fingers", GestureCategory.MULTI_FINGER),
    TWO_FINGER_SWIPE_UP("two_swipe_up", "Two-Finger Swipe Up", "Slide two fingers upward together", GestureCategory.MULTI_FINGER),
    TWO_FINGER_SWIPE_DOWN("two_swipe_down", "Two-Finger Swipe Down", "Slide two fingers downward together", GestureCategory.MULTI_FINGER),
    TWO_FINGER_SWIPE_LEFT("two_swipe_left", "Two-Finger Swipe Left", "Slide two fingers left together", GestureCategory.MULTI_FINGER),
    TWO_FINGER_SWIPE_RIGHT("two_swipe_right", "Two-Finger Swipe Right", "Slide two fingers right together", GestureCategory.MULTI_FINGER),
    THREE_FINGER_TAP("three_tap", "Three-Finger Tap", "Tap once with three fingers", GestureCategory.MULTI_FINGER),
    THREE_FINGER_DOUBLE_TAP("three_double_tap", "Three-Finger Double Tap", "Tap twice with three fingers", GestureCategory.MULTI_FINGER),
    THREE_FINGER_TRIPLE_TAP("three_triple_tap", "Three-Finger Triple Tap", "Tap three times with three fingers", GestureCategory.MULTI_FINGER),
    THREE_FINGER_SWIPE_UP("three_swipe_up", "Three-Finger Swipe Up", "Slide three fingers upward together", GestureCategory.MULTI_FINGER),
    THREE_FINGER_SWIPE_DOWN("three_swipe_down", "Three-Finger Swipe Down", "Slide three fingers downward together", GestureCategory.MULTI_FINGER),
    THREE_FINGER_SWIPE_LEFT("three_swipe_left", "Three-Finger Swipe Left", "Slide three fingers left together", GestureCategory.MULTI_FINGER),
    THREE_FINGER_SWIPE_RIGHT("three_swipe_right", "Three-Finger Swipe Right", "Slide three fingers right together", GestureCategory.MULTI_FINGER),
    FOUR_FINGER_TAP("four_tap", "Four-Finger Tap", "Tap once with four fingers", GestureCategory.MULTI_FINGER),
    FOUR_FINGER_DOUBLE_TAP("four_double_tap", "Four-Finger Double Tap", "Tap twice with four fingers", GestureCategory.MULTI_FINGER),
    FOUR_FINGER_TRIPLE_TAP("four_triple_tap", "Four-Finger Triple Tap", "Tap three times with four fingers", GestureCategory.MULTI_FINGER),
    FOUR_FINGER_SWIPE_UP("four_swipe_up", "Four-Finger Swipe Up", "Slide four fingers upward together", GestureCategory.MULTI_FINGER),
    FOUR_FINGER_SWIPE_DOWN("four_swipe_down", "Four-Finger Swipe Down", "Slide four fingers downward together", GestureCategory.MULTI_FINGER),
    FOUR_FINGER_SWIPE_LEFT("four_swipe_left", "Four-Finger Swipe Left", "Slide four fingers left together", GestureCategory.MULTI_FINGER),
    FOUR_FINGER_SWIPE_RIGHT("four_swipe_right", "Four-Finger Swipe Right", "Slide four fingers right together", GestureCategory.MULTI_FINGER),
    FOUR_FINGER_SWIPE("four_swipe", "Four-Finger Swipe (Any Direction)", "Fallback when a directional four-finger swipe has no action", GestureCategory.MULTI_FINGER),

    // Shapes
    CIRCLE_CLOCKWISE("circle_cw", "Circle Clockwise", "Draw a circle to the right", GestureCategory.SHAPES),
    CIRCLE_COUNTER_CLOCKWISE("circle_ccw", "Circle Counter-Clockwise", "Draw a circle to the left", GestureCategory.SHAPES),
    L_SHAPE("l_shape", "L Shape", "Slide down then right like letter L", GestureCategory.SHAPES),
    REVERSE_L_SHAPE("reverse_l_shape", "Reverse L Shape", "Slide down then left", GestureCategory.SHAPES),
    V_SHAPE("v_shape", "V Shape", "Slide diagonally down then diagonally up", GestureCategory.SHAPES),
    CHECKMARK_SHAPE("checkmark_shape", "Checkmark Shape", "Draw a short down-right stroke then long up-right stroke", GestureCategory.SHAPES),

    // Phone motion sensors
    SHAKE_PHONE("shake_phone", "Shake Phone", "Shake your phone gently once", GestureCategory.PHONE_MOTION),
    DOUBLE_SHAKE("double_shake", "Double Shake", "Shake your phone twice quickly", GestureCategory.PHONE_MOTION),
    TILT_LEFT("tilt_left", "Tilt Left", "Lean your phone toward the left", GestureCategory.PHONE_MOTION),
    TILT_RIGHT("tilt_right", "Tilt Right", "Lean your phone toward the right", GestureCategory.PHONE_MOTION),
    FLIP_FACE_DOWN("flip_face_down", "Flip Face Down", "Turn your phone screen toward the floor", GestureCategory.PHONE_MOTION),

    // Voice trigger entry
    VOICE_COMMAND("voice_command", "Voice Wake Word", "Say wake word followed by your command", GestureCategory.VOICE);

    companion object {
        fun fromId(id: String): GestureType? = entries.find { it.id == id }
    }
}

enum class ActionCategory(val displayName: String) {
    NAVIGATION("Moving Around"),
    READING("Reading & Text"),
    SYSTEM("Phone Controls"),
    EDITING("Typing & Editing"),
    EXPLORE("Camera & Location"),
    CUSTOM("My Saved Routines")
}

/**
 * Plain-language function library with zero technical jargon.
 */
enum class BuiltInAction(
    val id: String,
    val displayName: String,
    val plainDescription: String,
    val category: ActionCategory
) {
    NONE("none", "Do Nothing", "Turn off this gesture", ActionCategory.NAVIGATION),

    // Navigation
    GO_HOME("go_home", "Go Home", "Return to the main phone home screen", ActionCategory.NAVIGATION),
    GO_BACK("go_back", "Go Back", "Move back to the previous screen", ActionCategory.NAVIGATION),
    OPEN_RECENTS("open_recents", "Open Recent Apps", "Show the list of recently opened apps", ActionCategory.NAVIGATION),
    OPEN_NOTIFICATIONS("open_notifications", "Open Notifications", "Pull down your notifications shade", ActionCategory.NAVIGATION),
    OPEN_QUICK_SETTINGS("open_quick_settings", "Open Quick Settings", "Open Wi-Fi, flashlight, and quick tiles", ActionCategory.NAVIGATION),
    NEXT_ITEM("next_item", "Next Item", "Move focus to the next button or line", ActionCategory.NAVIGATION),
    PREVIOUS_ITEM("prev_item", "Previous Item", "Move focus to the previous button or line", ActionCategory.NAVIGATION),
    FIRST_ITEM("first_item", "First Item", "Jump to the very top item on screen", ActionCategory.NAVIGATION),
    LAST_ITEM("last_item", "Last Item", "Jump to the very bottom item on screen", ActionCategory.NAVIGATION),
    SCROLL_UP("scroll_up", "Accessibility Swipe Up", "Scroll the list or page upward with accessibility scroll", ActionCategory.NAVIGATION),
    SCROLL_DOWN("scroll_down", "Accessibility Swipe Down", "Scroll the list or page downward with accessibility scroll", ActionCategory.NAVIGATION),
    DIRECT_SWIPE_UP("direct_swipe_up", "Direct Swipe Up", "Real finger swipe upward (opens app list on Home screen)", ActionCategory.NAVIGATION),
    DIRECT_SWIPE_DOWN("direct_swipe_down", "Direct Swipe Down", "Real finger swipe downward on the screen", ActionCategory.NAVIGATION),
    DIRECT_SWIPE_LEFT("direct_swipe_left", "Direct Swipe Left", "Real finger swipe left (next Home page or next screen page)", ActionCategory.NAVIGATION),
    DIRECT_SWIPE_RIGHT("direct_swipe_right", "Direct Swipe Right", "Real finger swipe right (previous Home page or previous screen page)", ActionCategory.NAVIGATION),
    TOGGLE_DIRECT_MODE("toggle_direct_mode", "Direct Touch Mode On/Off", "Turn Direct Touch Mode on or off so swipes act like a real finger", ActionCategory.NAVIGATION),
    ACTIVATE_ITEM("activate_item", "Tap Focused Item", "Open or press the currently selected item", ActionCategory.NAVIGATION),
    LONG_PRESS_ITEM("long_press_item", "Press and Hold Item", "Open extra options on the selected item", ActionCategory.NAVIGATION),

    // Reading
    READ_FROM_TOP("read_from_top", "Read from Top", "Read every visible item from the start of the screen", ActionCategory.READING),
    READ_FROM_HERE("read_from_here", "Read from Here", "Read from the selected item to the bottom", ActionCategory.READING),
    STOP_SPEAKING("stop_speaking", "Stop Speaking", "Silence the voice immediately", ActionCategory.READING),
    REPEAT_LAST("repeat_last", "Repeat Last", "Say the last spoken sentence again", ActionCategory.READING),
    SPELL_WORD("spell_word", "Spell Word", "Read each letter of the current text", ActionCategory.READING),
    READ_BY_CHARACTER("read_by_char", "Read by Character", "Switch reading step to one letter at a time", ActionCategory.READING),
    READ_BY_WORD("read_by_word", "Read by Word", "Switch reading step to one word at a time", ActionCategory.READING),
    READ_BY_LINE("read_by_line", "Read by Line", "Switch reading step to one line at a time", ActionCategory.READING),
    READ_BY_PARAGRAPH("read_by_para", "Read by Paragraph", "Switch reading step to whole paragraphs", ActionCategory.READING),
    COPY_TEXT("copy_text", "Copy Text", "Copy the focused text", ActionCategory.READING),
    APPEND_COPY_TEXT("append_copy_text", "Append Copy Text", "Add the focused text after existing clipboard text", ActionCategory.READING),
    COPY_READING_UNIT("copy_reading_unit", "Copy Current Unit", "Copy the current word, character, line, or paragraph", ActionCategory.READING),
    APPEND_COPY_READING_UNIT("append_copy_reading_unit", "Append Copy Unit", "Add the current word, character, line, or paragraph after existing clipboard text", ActionCategory.READING),
    PASTE_TEXT("paste_text", "Paste Text", "Paste copied text into the box", ActionCategory.READING),
    SELECT_ALL("select_all", "Select All", "Select all text in the active box", ActionCategory.READING),
    CUT_TEXT("cut_text", "Cut Text", "Remove and copy the selected text", ActionCategory.READING),

    // System
    OPEN_APP("open_app", "Open an App", "Launch a chosen app on your phone", ActionCategory.SYSTEM),
    CALL_PERSON("call_person", "Call a Person", "Call a contact from your phonebook", ActionCategory.SYSTEM),
    SEND_WHATSAPP("send_whatsapp", "Send WhatsApp Message", "Open a WhatsApp chat with a message", ActionCategory.SYSTEM),
    TOGGLE_TORCH("toggle_torch", "Turn Flashlight On/Off", "Switch the rear camera torch on or off", ActionCategory.SYSTEM),
    VOLUME_UP("volume_up", "Volume Up", "Make sound louder", ActionCategory.SYSTEM),
    VOLUME_DOWN("volume_down", "Volume Down", "Make sound quieter", ActionCategory.SYSTEM),
    BRIGHTNESS_UP("brightness_up", "Brightness Up", "Make screen brighter", ActionCategory.SYSTEM),
    BRIGHTNESS_DOWN("brightness_down", "Brightness Down", "Make screen dimmer", ActionCategory.SYSTEM),
    LOCK_SCREEN("lock_screen", "Lock Screen", "Turn off and lock the phone screen", ActionCategory.SYSTEM),
    TAKE_SCREENSHOT("take_screenshot", "Take Screenshot", "Save a picture of the current screen", ActionCategory.SYSTEM),
    OPEN_CAMERA("open_camera", "Open Camera", "Open your phone camera app", ActionCategory.SYSTEM),
    CURRENT_TIME("current_time", "Speak Current Time", "Read today's date and exact time", ActionCategory.SYSTEM),
    BATTERY_LEVEL("battery_level", "Speak Battery Level", "Tell how much battery is left", ActionCategory.SYSTEM),
    LOCATION_ADDRESS("location_address", "Speak My Location", "Read your current street address and area", ActionCategory.SYSTEM),

    // Editing
    MOVE_CURSOR_LEFT("cursor_left", "Move Cursor Left", "Move typing position one letter left", ActionCategory.EDITING),
    MOVE_CURSOR_RIGHT("cursor_right", "Move Cursor Right", "Move typing position one letter right", ActionCategory.EDITING),
    DELETE_CHARACTER("delete_char", "Delete Letter", "Remove the letter before the cursor", ActionCategory.EDITING),
    DELETE_WORD("delete_word", "Delete Word", "Remove the whole word before the cursor", ActionCategory.EDITING),
    VOICE_TYPING("voice_typing", "Start Voice Typing", "Speak words to type them on screen", ActionCategory.EDITING),

    // Tactile Camera & Screen Exploration shortcuts
    OPEN_TACTILE_OBJECTS("open_tactile_objects", "Feel Objects Around Me", "Open camera touch mode to feel shapes", ActionCategory.EXPLORE),
    OPEN_OBSTACLE_GUIDE("open_obstacle_guide", "Start Walking Guide", "Warn left and right obstacles with sound", ActionCategory.EXPLORE),
    OPEN_BOOK_READER("open_book_reader", "Read a Printed Book", "Scan a page and read or touch words aloud", ActionCategory.EXPLORE),
    NEARBY_PLACES("nearby_places", "Speak Nearby Info", "Read area details around your location", ActionCategory.EXPLORE),
    NEXT_NAV_MODE("next_nav_mode", "Next Reading Control (A)", "Cycle Control A (used by one-finger swipe up and down)", ActionCategory.NAVIGATION),
    PREV_NAV_MODE("prev_nav_mode", "Previous Reading Control (A)", "Cycle Control A backward (used by one-finger swipe up and down)", ActionCategory.NAVIGATION),
    NEXT_CONTROL_A("next_control_a", "Next Control A (Up/Down)", "Change Control A used by one-finger swipe up and down", ActionCategory.NAVIGATION),
    PREV_CONTROL_A("prev_control_a", "Previous Control A (Up/Down)", "Change Control A backward for one-finger swipe up and down", ActionCategory.NAVIGATION),
    NEXT_CONTROL_B("next_control_b", "Next Control B (Left/Right)", "Change Control B used by one-finger swipe left and right", ActionCategory.NAVIGATION),
    PREV_CONTROL_B("prev_control_b", "Previous Control B (Left/Right)", "Change Control B backward for one-finger swipe left and right", ActionCategory.NAVIGATION),
    RESET_READING_CONTROLS("reset_reading_controls", "Reset Reading Controls", "Reset left/right to Items and up/down to Scrolling", ActionCategory.NAVIGATION),
    READ_EVERYTHING_OCR("read_everything_ocr", "Read Everything (Tree + Vision)", "Read unlabeled icons, canvas, games, and images with text using screen vision", ActionCategory.EXPLORE),
    SCREEN_OVERVIEW("screen_overview", "Screen Overview", "Speak counts of buttons, headings, links, and edit boxes without moving focus", ActionCategory.EXPLORE),
    OPEN_SCREEN_OVERVIEW_LIST("open_screen_overview", "Browse Screen List", "Open a simple list of all buttons and headings to jump directly", ActionCategory.EXPLORE),
    WHERE_AM_I("where_am_i", "Where Am I on Screen", "Speak app name, screen title, focused item, type, and position", ActionCategory.EXPLORE);

    companion object {
        fun fromId(id: String): BuiltInAction? = entries.find { it.id == id }
    }
}

enum class ReadingGranularity(val displayName: String) {
    DEFAULT("Default Element"),
    CHARACTER("Character"),
    WORD("Word"),
    LINE("Line"),
    PARAGRAPH("Paragraph")
}

@JsonClass(generateAdapter = true)
data class GestureBinding(
    val gestureId: String,
    val actionId: String,
    val targetLabel: String = "",      // e.g. app name, contact name, or custom routine name
    val targetValue: String = "",      // e.g. package name, phone number, or custom routine id
    val isCustomRoutine: Boolean = false
)

@JsonClass(generateAdapter = true)
data class VoiceCommandBinding(
    val id: String,
    val phrase: String,
    val actionId: String,
    val targetLabel: String = "",
    val targetValue: String = "",
    val isCustomRoutine: Boolean = false,
    val isGesture: Boolean = false
)

object DefaultBindings {
    fun gestures(): Map<String, GestureBinding> = mapOf(
        GestureType.SINGLE_TAP.id to GestureBinding(GestureType.SINGLE_TAP.id, BuiltInAction.NONE.id),
        GestureType.DOUBLE_TAP.id to GestureBinding(GestureType.DOUBLE_TAP.id, BuiltInAction.ACTIVATE_ITEM.id),
        GestureType.TRIPLE_TAP.id to GestureBinding(GestureType.TRIPLE_TAP.id, BuiltInAction.SPELL_WORD.id),
        GestureType.LONG_PRESS.id to GestureBinding(GestureType.LONG_PRESS.id, BuiltInAction.LONG_PRESS_ITEM.id),
        GestureType.DOUBLE_TAP_HOLD.id to GestureBinding(GestureType.DOUBLE_TAP_HOLD.id, BuiltInAction.VOICE_TYPING.id),
        GestureType.SWIPE_RIGHT.id to GestureBinding(GestureType.SWIPE_RIGHT.id, BuiltInAction.NEXT_ITEM.id),
        GestureType.SWIPE_LEFT.id to GestureBinding(GestureType.SWIPE_LEFT.id, BuiltInAction.PREVIOUS_ITEM.id),
        GestureType.SWIPE_UP.id to GestureBinding(GestureType.SWIPE_UP.id, BuiltInAction.SCROLL_UP.id),
        GestureType.SWIPE_DOWN.id to GestureBinding(GestureType.SWIPE_DOWN.id, BuiltInAction.SCROLL_DOWN.id),
        GestureType.SWIPE_UP_DOWN.id to GestureBinding(GestureType.SWIPE_UP_DOWN.id, BuiltInAction.DIRECT_SWIPE_DOWN.id),
        GestureType.SWIPE_DOWN_UP.id to GestureBinding(GestureType.SWIPE_DOWN_UP.id, BuiltInAction.DIRECT_SWIPE_UP.id),
        GestureType.SWIPE_LEFT_RIGHT.id to GestureBinding(GestureType.SWIPE_LEFT_RIGHT.id, BuiltInAction.DIRECT_SWIPE_RIGHT.id),
        GestureType.SWIPE_RIGHT_LEFT.id to GestureBinding(GestureType.SWIPE_RIGHT_LEFT.id, BuiltInAction.DIRECT_SWIPE_LEFT.id),
        GestureType.TWO_FINGER_SWIPE_UP.id to GestureBinding(GestureType.TWO_FINGER_SWIPE_UP.id, BuiltInAction.PREV_CONTROL_A.id),
        GestureType.TWO_FINGER_SWIPE_DOWN.id to GestureBinding(GestureType.TWO_FINGER_SWIPE_DOWN.id, BuiltInAction.NEXT_CONTROL_A.id),
        GestureType.TWO_FINGER_SWIPE_LEFT.id to GestureBinding(GestureType.TWO_FINGER_SWIPE_LEFT.id, BuiltInAction.PREV_CONTROL_B.id),
        GestureType.TWO_FINGER_SWIPE_RIGHT.id to GestureBinding(GestureType.TWO_FINGER_SWIPE_RIGHT.id, BuiltInAction.NEXT_CONTROL_B.id),
        GestureType.TWO_FINGER_DOUBLE_TAP.id to GestureBinding(GestureType.TWO_FINGER_DOUBLE_TAP.id, BuiltInAction.STOP_SPEAKING.id),
        GestureType.TWO_FINGER_TRIPLE_TAP.id to GestureBinding(GestureType.TWO_FINGER_TRIPLE_TAP.id, BuiltInAction.CURRENT_TIME.id),
        GestureType.THREE_FINGER_SWIPE_UP.id to GestureBinding(GestureType.THREE_FINGER_SWIPE_UP.id, BuiltInAction.NONE.id),
        GestureType.THREE_FINGER_SWIPE_DOWN.id to GestureBinding(GestureType.THREE_FINGER_SWIPE_DOWN.id, BuiltInAction.NONE.id),
        GestureType.THREE_FINGER_SWIPE_LEFT.id to GestureBinding(GestureType.THREE_FINGER_SWIPE_LEFT.id, BuiltInAction.NONE.id),
        GestureType.THREE_FINGER_SWIPE_RIGHT.id to GestureBinding(GestureType.THREE_FINGER_SWIPE_RIGHT.id, BuiltInAction.NONE.id),
        GestureType.THREE_FINGER_DOUBLE_TAP.id to GestureBinding(GestureType.THREE_FINGER_DOUBLE_TAP.id, BuiltInAction.BATTERY_LEVEL.id),
        GestureType.TWO_FINGER_TAP.id to GestureBinding(GestureType.TWO_FINGER_TAP.id, BuiltInAction.NONE.id),
        GestureType.THREE_FINGER_TAP.id to GestureBinding(GestureType.THREE_FINGER_TAP.id, BuiltInAction.NONE.id),
        GestureType.THREE_FINGER_TRIPLE_TAP.id to GestureBinding(GestureType.THREE_FINGER_TRIPLE_TAP.id, BuiltInAction.NONE.id),
        GestureType.FOUR_FINGER_TAP.id to GestureBinding(GestureType.FOUR_FINGER_TAP.id, BuiltInAction.LOCATION_ADDRESS.id),
        GestureType.FOUR_FINGER_DOUBLE_TAP.id to GestureBinding(GestureType.FOUR_FINGER_DOUBLE_TAP.id, BuiltInAction.NONE.id),
        GestureType.FOUR_FINGER_TRIPLE_TAP.id to GestureBinding(GestureType.FOUR_FINGER_TRIPLE_TAP.id, BuiltInAction.NONE.id),
        GestureType.FOUR_FINGER_SWIPE_UP.id to GestureBinding(GestureType.FOUR_FINGER_SWIPE_UP.id, BuiltInAction.NONE.id),
        GestureType.FOUR_FINGER_SWIPE_DOWN.id to GestureBinding(GestureType.FOUR_FINGER_SWIPE_DOWN.id, BuiltInAction.NONE.id),
        GestureType.FOUR_FINGER_SWIPE_LEFT.id to GestureBinding(GestureType.FOUR_FINGER_SWIPE_LEFT.id, BuiltInAction.NONE.id),
        GestureType.FOUR_FINGER_SWIPE_RIGHT.id to GestureBinding(GestureType.FOUR_FINGER_SWIPE_RIGHT.id, BuiltInAction.NONE.id),
        GestureType.FOUR_FINGER_SWIPE.id to GestureBinding(GestureType.FOUR_FINGER_SWIPE.id, BuiltInAction.OPEN_RECENTS.id),
        GestureType.CIRCLE_CLOCKWISE.id to GestureBinding(GestureType.CIRCLE_CLOCKWISE.id, BuiltInAction.OPEN_TACTILE_OBJECTS.id),
        GestureType.CIRCLE_COUNTER_CLOCKWISE.id to GestureBinding(GestureType.CIRCLE_COUNTER_CLOCKWISE.id, BuiltInAction.OPEN_BOOK_READER.id),
        GestureType.L_SHAPE.id to GestureBinding(GestureType.L_SHAPE.id, BuiltInAction.GO_HOME.id),
        GestureType.REVERSE_L_SHAPE.id to GestureBinding(GestureType.REVERSE_L_SHAPE.id, BuiltInAction.GO_BACK.id),
        GestureType.V_SHAPE.id to GestureBinding(GestureType.V_SHAPE.id, BuiltInAction.TOGGLE_TORCH.id),
        GestureType.CHECKMARK_SHAPE.id to GestureBinding(GestureType.CHECKMARK_SHAPE.id, BuiltInAction.ACTIVATE_ITEM.id),
        GestureType.SHAKE_PHONE.id to GestureBinding(GestureType.SHAKE_PHONE.id, BuiltInAction.STOP_SPEAKING.id),
        GestureType.DOUBLE_SHAKE.id to GestureBinding(GestureType.DOUBLE_SHAKE.id, BuiltInAction.OPEN_OBSTACLE_GUIDE.id),
        GestureType.TILT_LEFT.id to GestureBinding(GestureType.TILT_LEFT.id, BuiltInAction.PREVIOUS_ITEM.id),
        GestureType.TILT_RIGHT.id to GestureBinding(GestureType.TILT_RIGHT.id, BuiltInAction.NEXT_ITEM.id),
        GestureType.FLIP_FACE_DOWN.id to GestureBinding(GestureType.FLIP_FACE_DOWN.id, BuiltInAction.STOP_SPEAKING.id),
        GestureType.VOICE_COMMAND.id to GestureBinding(GestureType.VOICE_COMMAND.id, BuiltInAction.VOICE_TYPING.id)
    )

    const val CURRENT_GESTURE_DEFAULTS_VERSION = 4

    /**
     * Previous factory defaults for gestures updated in v2 so untouched bindings
     * upgrade cleanly without overwriting any gesture the user explicitly customized.
     */
    fun legacyV1GestureDefaults(): Map<String, String> = mapOf(
        GestureType.SWIPE_UP.id to BuiltInAction.PREV_NAV_MODE.id,
        GestureType.SWIPE_DOWN.id to BuiltInAction.NEXT_NAV_MODE.id,
        GestureType.TWO_FINGER_SWIPE_UP.id to BuiltInAction.READ_FROM_TOP.id,
        GestureType.TWO_FINGER_SWIPE_DOWN.id to BuiltInAction.READ_FROM_HERE.id,
        GestureType.THREE_FINGER_SWIPE_UP.id to BuiltInAction.OPEN_QUICK_SETTINGS.id,
        GestureType.THREE_FINGER_SWIPE_DOWN.id to BuiltInAction.GO_HOME.id
    )

    /**
     * Previous v2 defaults for back-and-forth swipes updated in v3 to Direct Page Swipes.
     */
    fun legacyV2GestureDefaults(): Map<String, String> = mapOf(
        GestureType.SWIPE_LEFT_RIGHT.id to BuiltInAction.READ_FROM_TOP.id,
        GestureType.SWIPE_RIGHT_LEFT.id to BuiltInAction.REPEAT_LAST.id
    )

    /**
     * Previous v3 defaults updated in v4 to Dual Reading Controls, Direct Up/Down back-and-forth,
     * and empty Do Nothing 3-finger swipes.
     */
    fun legacyV3GestureDefaults(): Map<String, String> = mapOf(
        GestureType.SWIPE_UP_DOWN.id to BuiltInAction.SCREEN_OVERVIEW.id,
        GestureType.SWIPE_DOWN_UP.id to BuiltInAction.WHERE_AM_I.id,
        GestureType.TWO_FINGER_SWIPE_UP.id to BuiltInAction.PREV_NAV_MODE.id,
        GestureType.TWO_FINGER_SWIPE_DOWN.id to BuiltInAction.NEXT_NAV_MODE.id,
        GestureType.TWO_FINGER_SWIPE_LEFT.id to BuiltInAction.GO_BACK.id,
        GestureType.TWO_FINGER_SWIPE_RIGHT.id to BuiltInAction.OPEN_NOTIFICATIONS.id,
        GestureType.THREE_FINGER_SWIPE_UP.id to BuiltInAction.FIRST_ITEM.id,
        GestureType.THREE_FINGER_SWIPE_DOWN.id to BuiltInAction.LAST_ITEM.id,
        GestureType.THREE_FINGER_SWIPE_LEFT.id to BuiltInAction.READ_BY_WORD.id,
        GestureType.THREE_FINGER_SWIPE_RIGHT.id to BuiltInAction.READ_BY_CHARACTER.id
    )

    fun voiceCommands(): List<VoiceCommandBinding> = listOf(
        VoiceCommandBinding("vc_home", "go home", BuiltInAction.GO_HOME.id),
        VoiceCommandBinding("vc_back", "go back", BuiltInAction.GO_BACK.id),
        VoiceCommandBinding("vc_time", "what time is it", BuiltInAction.CURRENT_TIME.id),
        VoiceCommandBinding("vc_battery", "battery level", BuiltInAction.BATTERY_LEVEL.id),
        VoiceCommandBinding("vc_location", "where am i", BuiltInAction.LOCATION_ADDRESS.id),
        VoiceCommandBinding("vc_torch", "flashlight", BuiltInAction.TOGGLE_TORCH.id),
        VoiceCommandBinding("vc_stop", "stop", BuiltInAction.STOP_SPEAKING.id),
        VoiceCommandBinding("vc_read", "read screen", BuiltInAction.READ_FROM_TOP.id),
        VoiceCommandBinding("vc_read_all", "read everything", BuiltInAction.READ_EVERYTHING_OCR.id),
        VoiceCommandBinding("vc_walk", "walking mode", BuiltInAction.OPEN_OBSTACLE_GUIDE.id),
        VoiceCommandBinding("vc_book", "read book", BuiltInAction.OPEN_BOOK_READER.id),
        VoiceCommandBinding("vc_feel", "feel objects", BuiltInAction.OPEN_TACTILE_OBJECTS.id),
        VoiceCommandBinding("vc_direct_mode", "direct mode", BuiltInAction.TOGGLE_DIRECT_MODE.id)
    )
}
