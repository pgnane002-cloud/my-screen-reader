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

    val granularityRank: Int
        get() = when (this) {
            PARAGRAPHS -> 3
            LINES -> 2
            WORDS -> 1
            CHARACTERS -> 0
            else -> -1
        }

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

/**
 * One readable unit inside a text item with both its raw text (for exact clipboard copying)
 * and its spoken form (e.g. "space", "new line", "period") plus character offsets for nested exploring.
 */
data class TextUnit(
    val raw: String,
    val spoken: String,
    val startOffset: Int,
    val endOffset: Int
)

/**
 * Pure Kotlin helper for Copy and Append Copy clipboard merging.
 */
object ClipboardTextHelper {
    fun mergeForAppend(existing: String, addition: String): String {
        if (existing.isEmpty()) return addition
        if (addition.isEmpty()) return existing
        return if (existing.last().isWhitespace() || addition.first().isWhitespace()) {
            existing + addition
        } else {
            "$existing $addition"
        }
    }
}

/**
 * Remembers reading positions separately for Control A and Control B, separately for each
 * granularity (paragraphs, lines, words, characters), and separately for each focused item's text.
 *
 * - Moving focus away and returning later continues right where the user stopped.
 * - Positions reset ONLY when that control returns to default (SCROLL for A, ITEMS for B).
 * - Nested exploring: switching from a coarser unit (e.g. paragraph -> words, word -> characters)
 *   starts at the first finer unit inside THAT active coarser unit. Going back returns to where you were.
 */
class ReadingPositionTracker {

    private data class PositionKey(
        val itemKey: String,
        val option: ReadingControlOption
    )

    private data class SavedCursor(
        val index: Int,
        val startOffset: Int,
        val endOffset: Int,
        val pendingStartIndex: Int? = null
    )

    sealed class StepResult {
        data class Moved(val unit: TextUnit, val index: Int, val total: Int) : StepResult()
        data class Boundary(val atEnd: Boolean, val currentUnit: TextUnit?) : StepResult()
        data object Empty : StepResult()
    }

    private val controlACursors = mutableMapOf<PositionKey, SavedCursor>()
    private val controlBCursors = mutableMapOf<PositionKey, SavedCursor>()

    // Track the most recently active coarser unit per item so nested switching works smoothly across A/B.
    private val latestCoarserByItem = mutableMapOf<String, MutableMap<ReadingControlOption, SavedCursor>>()

    // Track the last spoken raw unit so Copy Unit / Append Copy Unit knows what was just read.
    var lastSpokenUnitRaw: String? = null
        private set
    var lastSpokenUnitLabel: String? = null
        private set

    private fun mapFor(isControlA: Boolean): MutableMap<PositionKey, SavedCursor> =
        if (isControlA) controlACursors else controlBCursors

    fun resetControl(isControlA: Boolean) {
        mapFor(isControlA).clear()
    }

    fun resetAll() {
        controlACursors.clear()
        controlBCursors.clear()
        latestCoarserByItem.clear()
        lastSpokenUnitRaw = null
        lastSpokenUnitLabel = null
    }

    /**
     * Call whenever Control A or Control B changes option.
     * - If [next] is the control's default (SCROLL / ITEMS), clears only that control's positions.
     * - If switching from a coarser text granularity to a finer one on [itemKey]/[sourceText],
     *   queues the finer granularity to start at the first unit of the active coarser unit.
     * - Going back to a coarser granularity keeps the saved position untouched.
     */
    fun onControlChanged(
        isControlA: Boolean,
        previous: ReadingControlOption,
        next: ReadingControlOption,
        itemKey: String,
        sourceText: String
    ) {
        val defaultOption = if (isControlA) ReadingControlOption.SCROLL else ReadingControlOption.ITEMS
        if (next == defaultOption) {
            resetControl(isControlA)
            return
        }
        if (!next.isTextGranularity || itemKey.isBlank() || sourceText.isEmpty()) return

        // Nested exploring: if previous (on this control) or latest coarser unit on this item is coarser than next,
        // start at the first finer unit inside that coarser unit!
        val parentOption = when {
            previous.isTextGranularity && previous.granularityRank > next.granularityRank -> previous
            else -> latestCoarserByItem[itemKey]
                ?.keys
                ?.filter { it.granularityRank > next.granularityRank }
                ?.minByOrNull { it.granularityRank }
        } ?: return

        val parentCursor = mapFor(isControlA)[PositionKey(itemKey, parentOption)]
            ?: latestCoarserByItem[itemKey]?.get(parentOption)
            ?: return

        val finerUnits = DualReadingControlsEngine.splitTextUnitsWithOffsets(sourceText, next)
        if (finerUnits.isEmpty()) return

        val firstInsideIdx = finerUnits.indexOfFirst { it.startOffset >= parentCursor.startOffset }
            .takeIf { it >= 0 }
            ?: 0

        val targetKey = PositionKey(itemKey, next)
        val existing = mapFor(isControlA)[targetKey]
        // Only jump to the start of the parent unit if we weren't already reading inside THAT exact parent unit!
        val alreadyInsideParent = existing != null &&
            existing.index in finerUnits.indices &&
            existing.startOffset >= parentCursor.startOffset &&
            existing.startOffset < parentCursor.endOffset
        if (!alreadyInsideParent) {
            mapFor(isControlA)[targetKey] = SavedCursor(
                index = (firstInsideIdx - 1).coerceAtLeast(-1),
                startOffset = parentCursor.startOffset,
                endOffset = parentCursor.startOffset,
                pendingStartIndex = firstInsideIdx
            )
        }
    }

    fun step(
        isControlA: Boolean,
        itemKey: String,
        sourceText: String,
        option: ReadingControlOption,
        forward: Boolean
    ): StepResult {
        val units = DualReadingControlsEngine.splitTextUnitsWithOffsets(sourceText, option)
        if (units.isEmpty()) return StepResult.Empty

        val key = PositionKey(itemKey, option)
        val map = mapFor(isControlA)
        val saved = map[key]

        val nextIdx = if (saved == null) {
            if (forward) 0 else units.lastIndex
        } else if (saved.pendingStartIndex != null) {
            // Right after nested switch (e.g. Paragraph -> Words), first step reads the first unit of THAT parent.
            if (forward) {
                saved.pendingStartIndex.coerceIn(0, units.lastIndex)
            } else {
                (saved.pendingStartIndex - 1).coerceIn(-1, units.lastIndex)
            }
        } else {
            val base = saved.index.coerceIn(-1, units.lastIndex)
            if (forward) base + 1 else base - 1
        }

        if (nextIdx < 0 || nextIdx > units.lastIndex) {
            val currentUnit = saved?.index?.takeIf { it in units.indices }?.let { units[it] }
            return StepResult.Boundary(atEnd = forward, currentUnit = currentUnit)
        }

        val unit = units[nextIdx]
        val newCursor = SavedCursor(
            index = nextIdx,
            startOffset = unit.startOffset,
            endOffset = unit.endOffset,
            pendingStartIndex = null
        )
        map[key] = newCursor
        val byItem = latestCoarserByItem.getOrPut(itemKey) { mutableMapOf() }
        byItem[option] = newCursor

        lastSpokenUnitRaw = unit.raw
        lastSpokenUnitLabel = unit.spoken
        return StepResult.Moved(unit = unit, index = nextIdx, total = units.size)
    }

    fun getCurrentIndex(isControlA: Boolean, itemKey: String, option: ReadingControlOption): Int? =
        mapFor(isControlA)[PositionKey(itemKey, option)]?.index?.takeIf { it >= 0 }

    fun getCurrentUnit(
        isControlA: Boolean,
        itemKey: String,
        sourceText: String,
        option: ReadingControlOption
    ): TextUnit? {
        if (!option.isTextGranularity) return null
        val units = DualReadingControlsEngine.splitTextUnitsWithOffsets(sourceText, option)
        val idx = mapFor(isControlA)[PositionKey(itemKey, option)]?.index ?: return null
        return units.getOrNull(idx)
    }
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

    fun speakCharacter(ch: Char): String = when (ch) {
        ' ' -> "space"
        '\n' -> "new line"
        '\r' -> "new line"
        '\t' -> "tab"
        '.' -> "period"
        ',' -> "comma"
        '?' -> "question mark"
        '!' -> "exclamation mark"
        ':' -> "colon"
        ';' -> "semicolon"
        '-' -> "dash"
        '_' -> "underscore"
        '(' -> "open bracket"
        ')' -> "close bracket"
        '[' -> "open square bracket"
        ']' -> "close square bracket"
        '{' -> "open curly bracket"
        '}' -> "close curly bracket"
        '"' -> "quote"
        '\'' -> "apostrophe"
        '/' -> "slash"
        '\\' -> "backslash"
        '@' -> "at"
        '#' -> "hash"
        '$' -> "dollar"
        '%' -> "percent"
        '^' -> "caret"
        '&' -> "ampersand"
        '*' -> "star"
        '+' -> "plus"
        '=' -> "equals"
        '<' -> "less than"
        '>' -> "greater than"
        '~' -> "tilde"
        '`' -> "backtick"
        '|' -> "vertical bar"
        else -> ch.toString()
    }

    fun splitTextUnitsWithOffsets(sourceText: String, option: ReadingControlOption): List<TextUnit> {
        if (sourceText.isEmpty()) return emptyList()
        return when (option) {
            ReadingControlOption.CHARACTERS -> {
                val result = mutableListOf<TextUnit>()
                var i = 0
                while (i < sourceText.length) {
                    val ch = sourceText[i]
                    if (ch == '\r' && i + 1 < sourceText.length && sourceText[i + 1] == '\n') {
                        result.add(TextUnit(raw = "\r\n", spoken = "new line", startOffset = i, endOffset = i + 2))
                        i += 2
                    } else {
                        result.add(TextUnit(raw = ch.toString(), spoken = speakCharacter(ch), startOffset = i, endOffset = i + 1))
                        i += 1
                    }
                }
                result
            }
            ReadingControlOption.WORDS -> {
                Regex("\\S+").findAll(sourceText).map { m ->
                    TextUnit(raw = m.value, spoken = m.value, startOffset = m.range.first, endOffset = m.range.last + 1)
                }.toList()
            }
            ReadingControlOption.LINES -> {
                val result = mutableListOf<TextUnit>()
                var start = 0
                while (start <= sourceText.length) {
                    val nl = sourceText.indexOf('\n', start)
                    val end = if (nl >= 0) nl else sourceText.length
                    val rawLine = sourceText.substring(start, end)
                    val trimmed = rawLine.trim()
                    if (trimmed.isNotEmpty()) {
                        val lead = rawLine.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                        val realStart = start + lead
                        val realEnd = realStart + trimmed.length
                        result.add(TextUnit(raw = trimmed, spoken = trimmed, startOffset = realStart, endOffset = realEnd))
                    }
                    if (nl < 0) break
                    start = nl + 1
                }
                result
            }
            ReadingControlOption.PARAGRAPHS -> {
                val sepRegex = Regex("\n\\s*\n|(?<=[.!?])\\s+")
                val result = mutableListOf<TextUnit>()
                var cursor = 0
                for (sep in sepRegex.findAll(sourceText)) {
                    val rawPart = sourceText.substring(cursor, sep.range.first)
                    val trimmed = rawPart.trim()
                    if (trimmed.isNotEmpty()) {
                        val lead = rawPart.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                        val realStart = cursor + lead
                        result.add(TextUnit(raw = trimmed, spoken = trimmed, startOffset = realStart, endOffset = realStart + trimmed.length))
                    }
                    cursor = sep.range.last + 1
                }
                if (cursor < sourceText.length) {
                    val rawPart = sourceText.substring(cursor)
                    val trimmed = rawPart.trim()
                    if (trimmed.isNotEmpty()) {
                        val lead = rawPart.indexOfFirst { !it.isWhitespace() }.coerceAtLeast(0)
                        val realStart = cursor + lead
                        result.add(TextUnit(raw = trimmed, spoken = trimmed, startOffset = realStart, endOffset = realStart + trimmed.length))
                    }
                }
                result
            }
            else -> {
                val clean = sourceText.trim()
                if (clean.isEmpty()) emptyList()
                else listOf(TextUnit(raw = clean, spoken = clean, startOffset = 0, endOffset = sourceText.length))
            }
        }
    }

    fun splitTextUnits(sourceText: String, option: ReadingControlOption): List<String> {
        val clean = if (option == ReadingControlOption.CHARACTERS) sourceText else sourceText.trim()
        return splitTextUnitsWithOffsets(clean, option).map { it.spoken }
    }

    /**
     * Resolves an announcement when either control changes.
     */
    fun announceControlA(state: DualControlState): String =
        "Control A: ${state.controlA.displayName}"

    fun announceControlB(state: DualControlState): String =
        "Control B: ${state.controlB.displayName}"
}
