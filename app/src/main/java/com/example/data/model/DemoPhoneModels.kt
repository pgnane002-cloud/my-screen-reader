package com.example.data.model

/**
 * Pure models and helpers for the safe Tutorial & Demo Phone feature.
 * Nothing in this file changes real phone state until the user explicitly confirms.
 */
enum class DemoScreenKind(val title: String) {
    HOME("Demo Home"),
    MESSAGES("Demo Messages"),
    LIST_PRACTICE("Demo Long List"),
    SETTINGS("Demo Settings"),
    PHONE("Demo Phone")
}

data class DemoLesson(
    val id: String,
    val title: String,
    val simplePrompt: String,
    val whatItDoes: String,
    val expectedGesture: GestureType
)

data class DemoActionRecord(
    val id: String,
    val label: String,
    val stepKind: StepKind,
    val displayValue: String = "",
    val numericValue: Int = 2,
    val suggestedAction: BuiltInAction = BuiltInAction.NONE
) {
    fun toRoutineStep(): RoutineStep = RoutineStep(
        id = "ds_${id}",
        kindId = stepKind.id,
        displayValue = displayValue,
        numericValue = numericValue
    )
}

object DemoPhoneCatalog {

    val guidedLessons: List<DemoLesson> = listOf(
        DemoLesson(
            id = "lesson_single_tap",
            title = "Single tap to hear",
            simplePrompt = "Tap once with 1 finger.",
            whatItDoes = "In practice mode, single tap is recognized as a single tap and reads what you touched.",
            expectedGesture = GestureType.SINGLE_TAP
        ),
        DemoLesson(
            id = "lesson_next",
            title = "Move to next item",
            simplePrompt = "Slide 1 finger to the right.",
            whatItDoes = "Moves to the next button or line on screen.",
            expectedGesture = GestureType.SWIPE_RIGHT
        ),
        DemoLesson(
            id = "lesson_prev",
            title = "Move to previous item",
            simplePrompt = "Slide 1 finger to the left.",
            whatItDoes = "Moves back to the item before this one.",
            expectedGesture = GestureType.SWIPE_LEFT
        ),
        DemoLesson(
            id = "lesson_scroll_down",
            title = "Show more items below",
            simplePrompt = "Slide 1 finger down.",
            whatItDoes = "Scrolls down to show the next items in a list.",
            expectedGesture = GestureType.SWIPE_DOWN
        ),
        DemoLesson(
            id = "lesson_scroll_up",
            title = "Show items above",
            simplePrompt = "Slide 1 finger up.",
            whatItDoes = "Scrolls up to show earlier items in a list.",
            expectedGesture = GestureType.SWIPE_UP
        ),
        DemoLesson(
            id = "lesson_tap",
            title = "Open or press an item",
            simplePrompt = "Tap twice quickly with 1 finger.",
            whatItDoes = "Opens the selected app, button, or message.",
            expectedGesture = GestureType.DOUBLE_TAP
        ),
        DemoLesson(
            id = "lesson_reading_next",
            title = "Next reading control",
            simplePrompt = "Slide 2 fingers down together.",
            whatItDoes = "Changes reading step to Headings, Buttons, Links, Words, or Lines.",
            expectedGesture = GestureType.TWO_FINGER_SWIPE_DOWN
        ),
        DemoLesson(
            id = "lesson_reading_prev",
            title = "Previous reading control",
            simplePrompt = "Slide 2 fingers up together.",
            whatItDoes = "Goes back to the earlier reading step.",
            expectedGesture = GestureType.TWO_FINGER_SWIPE_UP
        ),
        DemoLesson(
            id = "lesson_first",
            title = "Jump to top",
            simplePrompt = "Slide 3 fingers up together.",
            whatItDoes = "Jumps straight to the first item on the screen.",
            expectedGesture = GestureType.THREE_FINGER_SWIPE_UP
        ),
        DemoLesson(
            id = "lesson_last",
            title = "Jump to bottom",
            simplePrompt = "Slide 3 fingers down together.",
            whatItDoes = "Jumps straight to the last item on the screen.",
            expectedGesture = GestureType.THREE_FINGER_SWIPE_DOWN
        ),
        DemoLesson(
            id = "lesson_back",
            title = "Go back one screen",
            simplePrompt = "Slide 2 fingers to the left together.",
            whatItDoes = "Goes back to the previous screen safely.",
            expectedGesture = GestureType.TWO_FINGER_SWIPE_LEFT
        )
    )

    val demoLongListItems: List<String> = (1..18).map { idx ->
        when (idx) {
            1 -> "Top of list — Item 1: Morning weather"
            2 -> "Item 2: Today's calendar"
            3 -> "Item 3: Family message"
            4 -> "Item 4: Medicine reminder"
            5 -> "Item 5: News headlines"
            6 -> "Item 6: Grocery list"
            7 -> "Item 7: Radio station"
            8 -> "Item 8: Audio book chapter 1"
            9 -> "Item 9: Train timing note"
            10 -> "Item 10: Bank balance alert"
            11 -> "Item 11: Temple pooja timings"
            12 -> "Item 12: Phone battery tip"
            13 -> "Item 13: Evening walk reminder"
            14 -> "Item 14: Voice note from friend"
            15 -> "Item 15: Saved recipe"
            16 -> "Item 16: Bus route helper"
            17 -> "Item 17: Study shloka note"
            else -> "End of list — Item 18: Sleep alarm"
        }
    }

    val customizableGestureChoices: List<GestureType> = listOf(
        GestureType.SWIPE_UP_DOWN,
        GestureType.SWIPE_DOWN_UP,
        GestureType.SWIPE_LEFT_RIGHT,
        GestureType.SWIPE_RIGHT_LEFT,
        GestureType.TWO_FINGER_DOUBLE_TAP,
        GestureType.THREE_FINGER_DOUBLE_TAP,
        GestureType.L_SHAPE,
        GestureType.REVERSE_L_SHAPE,
        GestureType.V_SHAPE,
        GestureType.CHECKMARK_SHAPE,
        GestureType.CIRCLE_CLOCKWISE,
        GestureType.DOUBLE_SHAKE
    )

    fun simpleExplanationForGesture(gesture: GestureType): String {
        return when (gesture) {
            GestureType.SWIPE_RIGHT -> "You swiped right with 1 finger. Moves to the next item."
            GestureType.SWIPE_LEFT -> "You swiped left with 1 finger. Moves to the previous item."
            GestureType.SWIPE_UP -> "You swiped up with 1 finger. Scrolls up to earlier items."
            GestureType.SWIPE_DOWN -> "You swiped down with 1 finger. Scrolls down to next items."
            GestureType.DOUBLE_TAP -> "You double tapped. Opens the selected item."
            GestureType.SINGLE_TAP -> "You tapped once. Selects and reads an item aloud."
            GestureType.LONG_PRESS -> "You pressed and held. Opens more options."
            GestureType.TWO_FINGER_SWIPE_UP -> "You swiped up with 2 fingers. Previous reading control."
            GestureType.TWO_FINGER_SWIPE_DOWN -> "You swiped down with 2 fingers. Next reading control."
            GestureType.TWO_FINGER_SWIPE_LEFT -> "You swiped left with 2 fingers. Goes back."
            GestureType.TWO_FINGER_SWIPE_RIGHT -> "You swiped right with 2 fingers. Opens notifications."
            GestureType.TWO_FINGER_DOUBLE_TAP -> "You double tapped with 2 fingers. Stops speaking."
            GestureType.THREE_FINGER_SWIPE_UP -> "You swiped up with 3 fingers. Jumps to the first item."
            GestureType.THREE_FINGER_SWIPE_DOWN -> "You swiped down with 3 fingers. Jumps to the last item."
            else -> "You performed ${gesture.displayName}."
        }
    }

    /**
     * Converts recorded demo actions into real RoutineSteps only after the user confirms.
     */
    fun buildRoutineSteps(records: List<DemoActionRecord>): List<RoutineStep> {
        return records.mapIndexed { index, record ->
            record.toRoutineStep().copy(id = "demo_step_${index}_${record.id}")
        }
    }

    /**
     * Picks a single BuiltInAction if the recorded work is a single simple action,
     * making it easy to assign directly as a function OR a gesture.
     */
    fun singleBuiltInActionOrNull(records: List<DemoActionRecord>): BuiltInAction? {
        if (records.size != 1) return null
        val candidate = records.first().suggestedAction
        return if (candidate != BuiltInAction.NONE) candidate else null
    }
}
