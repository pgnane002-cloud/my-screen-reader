package com.example.service

/**
 * Pure Kotlin Dual Reading Controls engine.
 *
 * Two independent controls can be active at the same time:
 * - Control A (vertical): cycled by 2-finger swipe up/down, used by 1-finger swipe up/down.
 *   Default = SCROLL (proportional list scrolling only).
 * - Control B (horizontal): cycled by 2-finger swipe left/right, used by 1-finger swipe left/right.
 *   Default = ITEMS (next/previous item).
 *
 * Example: Set Control A = Words and Control B = Characters to navigate word-by-word vertically
 * AND character-by-character horizontally without switching!
 * When nothing is focused or reading stops, both reset to defaults automatically.
 */
enum class ReadingControlOption(
    val id: String,
    val displayName: String,
    val pluralEmptyName: String,
    val isTextGranularity: Boolean
) {
    SCROLL("scroll", "Scrolling", "scrollable areas", false),
    ITEMS("items", "Items", "items", false),
    WORDS("words", "Words", "words", true),
    CHARACTERS("characters", "Characters", "characters", true),
    LINES("lines", "Lines", "lines", true),
    PARAGRAPHS("paragraphs", "Paragraphs", "paragraphs", true),
    HEADINGS("headings", "Headings", "headings", false),
    BUTTONS("buttons", "Buttons", "buttons", false),
    LINKS("links", "Links", "links", false),
    CONTROLS("controls", "Controls", "controls", false),
    EDIT_BOXES("edit_boxes", "Edit boxes", "edit boxes", false);

    companion object {
        val controlAOptions: List<ReadingControlOption> = listOf(
            SCROLL,
            WORDS,
            CHARACTERS,
            LINES,
            PARAGRAPHS,
            HEADINGS,
            BUTTONS,
            LINKS,
            CONTROLS,
            EDIT_BOXES
        )

        val controlBOptions: List<ReadingControlOption> = listOf(
            ITEMS,
            CHARACTERS,
            WORDS,
            LINES,
            PARAGRAPHS,
            HEADINGS,
            BUTTONS,
            LINKS,
            CONTROLS,
            EDIT_BOXES
        )
    }
}

data class DualControlState(
    val controlA: ReadingControlOption = ReadingControlOption.SCROLL,
    val controlB: ReadingControlOption = ReadingControlOption.ITEMS
) {
    val isDefault: Boolean
        get() = controlA == ReadingControlOption.SCROLL && controlB == ReadingControlOption.ITEMS
}

object DualReadingControlsEngine {

    fun cycleControlA(current: DualControlState, forward: Boolean): DualControlState {
        val list = ReadingControlOption.controlAOptions
        val idx = list.indexOf(current.controlA).coerceAtLeast(0)
        val nextIdx = if (forward) (idx + 1) % list.size else if (idx == 0) list.lastIndex else idx - 1
        return current.copy(controlA = list[nextIdx])
    }

    fun cycleControlB(current: DualControlState, forward: Boolean): DualControlState {
        val list = ReadingControlOption.controlBOptions
        val idx = list.indexOf(current.controlB).coerceAtLeast(0)
        val nextIdx = if (forward) (idx + 1) % list.size else if (idx == 0) list.lastIndex else idx - 1
        return current.copy(controlB = list[nextIdx])
    }

    fun resetToDefault(): DualControlState = DualControlState()

    fun splitTextUnits(sourceText: String, option: ReadingControlOption): List<String> {
        val clean = sourceText.trim()
        if (clean.isEmpty()) return emptyList()
        return when (option) {
            ReadingControlOption.CHARACTERS -> clean.toList().map { ch ->
                if (ch == ' ') "space" else ch.toString()
            }
            ReadingControlOption.WORDS -> clean.split(Regex("\\s+")).filter { it.isNotBlank() }
            ReadingControlOption.LINES -> clean.split('\n').map { it.trim() }.filter { it.isNotBlank() }
            ReadingControlOption.PARAGRAPHS -> clean.split(Regex("\n\\s*\n|(?<=[.!?])\\s+"))
                .map { it.trim() }.filter { it.isNotBlank() }
            else -> listOf(clean)
        }
    }

    /**
     * Resolves an announcement when either control changes.
     */
    fun announceControlA(state: DualControlState): String =
        "Control A: ${state.controlA.displayName}"

    fun announceControlB(state: DualControlState): String =
        "Control B: ${state.controlB.displayName}"
}
