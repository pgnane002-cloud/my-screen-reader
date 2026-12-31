package com.example.service

import kotlin.math.abs

/**
 * Transforms raw icon characters, cryptic labels, resource IDs, position, and nearby text
 * into clear spoken meanings so MyScreenReader never says "X" for a close button or stays silent.
 * Pure Kotlin (no Android framework imports) for easy unit testing.
 */
object LabelTransformer {

    data class BoundsBox(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val width: Int get() = (right - left).coerceAtLeast(0)
        val height: Int get() = (bottom - top).coerceAtLeast(0)
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        val isValid: Boolean get() = width > 0 && height > 0
    }

    data class ContextHint(
        val rawLabel: String,
        val viewIdResourceName: String = "",
        val className: String = "",
        val bounds: BoundsBox? = null,
        val screenBounds: BoundsBox? = null,
        val nearbyTexts: List<String> = emptyList(),
        val isInteractive: Boolean = false,
        val isEditable: Boolean = false,
        val isImage: Boolean = false,
        val isInsideDialog: Boolean = false,
        val isInsideToolbar: Boolean = false,
        val includeCornerPosition: Boolean = false
    )

    data class PositionedText(
        val text: String,
        val bounds: BoundsBox
    )

    private val symbolToMeaning: Map<String, String> = mapOf(
        // Close
        "×" to "Close",
        "✕" to "Close",
        "✖" to "Close",
        "✗" to "Close",
        "✘" to "Close",
        "╳" to "Close",
        "⊗" to "Close",
        "⊘" to "Close",
        // More options
        "⋮" to "More options",
        "⋯" to "More options",
        "…" to "More options",
        "..." to "More options",
        "•••" to "More options",
        "···" to "More options",
        // Back / Previous / Next
        "←" to "Back",
        "⬅" to "Back",
        "⬅\uFE0F" to "Back",
        "⟵" to "Back",
        "‹" to "Back",
        "❮" to "Back",
        "◀" to "Back",
        "◀\uFE0F" to "Back",
        "→" to "Next",
        "➡" to "Next",
        "➡\uFE0F" to "Next",
        "⟶" to "Next",
        "›" to "Next",
        "❯" to "Next",
        // Menu
        "☰" to "Menu",
        "≡" to "Menu",
        "≣" to "Menu",
        "▤" to "Menu",
        // Search
        "🔍" to "Search",
        "🔎" to "Search",
        "⌕" to "Search",
        // Delete
        "🗑" to "Delete",
        "🗑\uFE0F" to "Delete",
        // Settings
        "⚙" to "Settings",
        "⚙\uFE0F" to "Settings",
        "🔧" to "Settings",
        "🛠" to "Settings",
        "🛠\uFE0F" to "Settings",
        // Share
        "📤" to "Share",
        "↗" to "Share",
        "⤴" to "Share",
        // Download
        "↓" to "Download",
        "⬇" to "Download",
        "⬇\uFE0F" to "Download",
        "⤓" to "Download",
        "📥" to "Download",
        // Send
        "➤" to "Send",
        "➢" to "Send",
        "➣" to "Send",
        "✈" to "Send",
        "✈\uFE0F" to "Send",
        "📨" to "Send",
        // Play / Pause / Stop
        "▶" to "Play",
        "▶\uFE0F" to "Play",
        "▷" to "Play",
        "►" to "Play",
        "⏵" to "Play",
        "⏸" to "Pause",
        "⏸\uFE0F" to "Pause",
        "‖" to "Pause",
        "■" to "Stop",
        "⏹" to "Stop",
        "⏹\uFE0F" to "Stop",
        // Common utility icons
        "+" to "Add",
        "＋" to "Add",
        "⊕" to "Add",
        "✎" to "Edit",
        "✏" to "Edit",
        "✏\uFE0F" to "Edit",
        "↻" to "Refresh",
        "🔄" to "Refresh",
        "⟳" to "Refresh",
        "⌂" to "Home",
        "🏠" to "Home",
        "🔔" to "Notifications",
        "♥" to "Favorite",
        "❤" to "Favorite",
        "❤\uFE0F" to "Favorite",
        "♡" to "Favorite",
        "★" to "Favorite",
        "☆" to "Favorite",
        "🔖" to "Bookmark",
        "📋" to "Copy",
        "🎤" to "Voice",
        "🎙" to "Voice",
        "📷" to "Camera",
        "📸" to "Camera",
        "📎" to "Attach",
        "🔊" to "Volume",
        "🔉" to "Volume",
        "🔇" to "Mute",
        "✓" to "Done",
        "✔" to "Done",
        "✔\uFE0F" to "Done",
        "▾" to "Expand",
        "▼" to "Expand",
        "⌄" to "Expand",
        "▴" to "Collapse",
        "▲" to "Collapse",
        "⌃" to "Collapse",
        "ℹ" to "Info",
        "ℹ\uFE0F" to "Info",
        "ⓘ" to "Info",
        "?" to "Help",
        "❓" to "Help"
    )

    private val textAliasToMeaning: Map<String, String> = mapOf(
        // Close
        "x" to "Close",
        "close" to "Close",
        "close button" to "Close",
        "close icon" to "Close",
        "close dialog" to "Close",
        "close sheet" to "Close",
        "close panel" to "Close",
        "dismiss" to "Close",
        "cross" to "Close",
        "exit" to "Close",
        "clear query" to "Close",
        // Search
        "search" to "Search",
        "search icon" to "Search",
        "search button" to "Search",
        "magnifying glass" to "Search",
        "magnify" to "Search",
        "find" to "Search",
        "lookup" to "Search",
        // Back
        "back" to "Back",
        "navigate up" to "Back",
        "up" to "Back",
        "go back" to "Back",
        "back arrow" to "Back",
        "arrow back" to "Back",
        "return" to "Back",
        // Menu
        "menu" to "Menu",
        "hamburger" to "Menu",
        "drawer" to "Menu",
        "open navigation drawer" to "Menu",
        "close navigation drawer" to "Menu",
        "navigation menu" to "Menu",
        "nav menu" to "Menu",
        "side menu" to "Menu",
        "show menu" to "Menu",
        // More options
        "more" to "More options",
        "more options" to "More options",
        "options" to "More options",
        "overflow" to "More options",
        "action overflow" to "More options",
        "kebab" to "More options",
        "three dots" to "More options",
        "ellipsis" to "More options",
        "dots" to "More options",
        // Delete
        "delete" to "Delete",
        "trash" to "Delete",
        "trash can" to "Delete",
        "bin" to "Delete",
        "garbage" to "Delete",
        "erase" to "Delete",
        "discard" to "Delete",
        // Share
        "share" to "Share",
        "share button" to "Share",
        "share icon" to "Share",
        // Download
        "download" to "Download",
        "download button" to "Download",
        "download icon" to "Download",
        // Settings
        "settings" to "Settings",
        "setting" to "Settings",
        "gear" to "Settings",
        "cog" to "Settings",
        "preferences" to "Settings",
        "configure" to "Settings",
        // Send
        "send" to "Send",
        "send message" to "Send",
        "paper plane" to "Send",
        // Play / Pause / Stop
        "play" to "Play",
        "play button" to "Play",
        "resume" to "Play",
        "pause" to "Pause",
        "pause button" to "Pause",
        "stop" to "Stop",
        // Other common icons
        "add" to "Add",
        "plus" to "Add",
        "edit" to "Edit",
        "pencil" to "Edit",
        "refresh" to "Refresh",
        "reload" to "Refresh",
        "home" to "Home",
        "bell" to "Notifications",
        "notifications" to "Notifications",
        "heart" to "Favorite",
        "bookmark" to "Bookmark",
        "copy" to "Copy",
        "mic" to "Voice",
        "microphone" to "Voice",
        "camera" to "Camera",
        "attach" to "Attach",
        "paperclip" to "Attach",
        "mute" to "Mute",
        "unmute" to "Unmute",
        "volume" to "Volume",
        "speaker" to "Sound",
        "sound" to "Sound",
        "audio" to "Sound",
        "tick" to "Done",
        "check" to "Done",
        "checkmark" to "Done",
        "done" to "Done",
        "confirm" to "Done",
        "selected" to "Selected",
        "info" to "Info",
        "help" to "Help"
    )

    // Ordered from most specific to broader token matches
    private val resourceIdRules: List<Pair<List<String>, String>> = listOf(
        listOf("more_vert", "more_horiz", "overflow", "kebab", "three_dot", "more_option", "action_more", "btn_more", "ic_more") to "More options",
        listOf("navigate_up", "home_as_up", "arrow_back", "back_btn", "btn_back", "ic_back", "nav_back", "toolbar_back", "up_button") to "Back",
        listOf("close", "dismiss", "cancel_btn", "btn_cancel", "clear_btn", "clear_button", "ic_x", "btn_x", "ic_cross", "exit_btn") to "Close",
        listOf("search", "magnif", "find_btn", "btn_find", "query_btn") to "Search",
        listOf("drawer", "hamburger", "nav_menu", "open_menu", "btn_menu", "ic_menu", "menu_icon") to "Menu",
        listOf("delete", "trash", "discard", "erase", "remove_item", "btn_del", "ic_del", "bin_btn") to "Delete",
        listOf("share", "ic_share", "btn_share") to "Share",
        listOf("download", "save_offline", "btn_dl", "ic_dl") to "Download",
        listOf("settings", "setting", "gear", "cog", "prefs", "pref", "preferences", "config") to "Settings",
        listOf("send", "paper_plane", "btn_send", "ic_send", "submit_msg") to "Send",
        listOf("pause", "exo_pause", "ic_pause", "btn_pause") to "Pause",
        listOf("play", "exo_play", "resume", "ic_play", "btn_play") to "Play",
        listOf("stop", "exo_stop", "ic_stop", "btn_stop") to "Stop",
        listOf("refresh", "reload", "sync_btn") to "Refresh",
        listOf("bookmark", "btn_save") to "Bookmark",
        listOf("copy", "clipboard") to "Copy",
        listOf("edit", "pencil", "rename") to "Edit",
        listOf("attach", "attachment", "paperclip") to "Attach",
        listOf("camera", "shutter", "scan_btn") to "Camera",
        listOf("microphone", "mic_btn", "ic_mic", "voice_btn", "voice_search") to "Voice",
        listOf("notifications", "notification", "notif", "bell", "alerts", "alert_btn") to "Notifications",
        listOf("favorites", "favorite", "favourites", "favourite", "heart", "like_btn", "star_btn") to "Favorite",
        listOf("filters", "filter", "sort_btn") to "Filter",
        listOf("unmute") to "Unmute",
        listOf("mute") to "Mute",
        listOf("volume", "speaker") to "Volume",
        listOf("expand") to "Expand",
        listOf("collapse") to "Collapse",
        listOf("next", "arrow_right", "chevron_right") to "Next",
        listOf("previous", "prev", "arrow_left", "chevron_left") to "Previous",
        listOf("add", "plus", "compose", "fab", "create_btn", "new_btn") to "Add",
        listOf("info", "about_btn") to "Info",
        listOf("help", "faq_btn") to "Help",
        listOf("home_btn", "ic_home") to "Home",
        // Single-word fallbacks after compound matches
        listOf("back") to "Back",
        listOf("more", "option") to "More options",
        listOf("menu") to "Menu",
        listOf("cancel") to "Close",
        listOf("remove") to "Delete",
        listOf("save") to "Save",
        listOf("mic") to "Voice",
        listOf("home") to "Home"
    )

    private val nonMeaningfulPlaceholders = setOf(
        "", "unlabelled button", "unlabeled button", "unlabelled item", "unlabeled item",
        "unknown button", "unknown icon", "unknown image", "unknown item",
        "button", "image", "imagebutton", "imageview", "icon", "img", "btn",
        "clickable", "null", "none", "action"
    )

    private val genericResourceTokens = setOf(
        "btn", "button", "ic", "icon", "img", "image", "iv", "tv", "ib", "fab",
        "action", "menu", "menuitem", "view", "item", "container", "layout",
        "wrapper", "holder", "root", "row", "col", "cell", "id", "text", "label",
        "title", "subtitle", "content", "area", "box", "panel", "card", "tile"
    )

    private val camelSplitRegex = Regex("(?<=[a-z])(?=[A-Z])")
    private val nonWordRegex = Regex("[^a-z0-9]+")
    private val repeatedSpacesRegex = Regex("\\s+")

    /**
     * Resolves a human-friendly spoken label using priority:
     * 1) Explicit meaningful symbol/text transformation ("X" -> "Close", "⋮" -> "More options", etc.)
     * 2) Meaningful content/text label (cleaning noisy prefixes like "ic_")
     * 3) Resource ID inference (e.g., com.app:id/btn_search -> "Search")
     * 4) Nearby text & context inference (e.g., icon next to "Search" bar -> "Search")
     * 5) Honest unknown fallback with screen corner for buttons ("Unknown button, top right")
     */
    fun resolveLabel(ctx: ContextHint): String {
        val raw = ctx.rawLabel.trim()
        val isActionable = ctx.isInteractive || ctx.isImage || ctx.isInsideToolbar || ctx.isInsideDialog

        // 1. Direct symbol transformation (works for emojis, unicode arrows, ×, ✕, ⋮, ☰, etc.)
        symbolToMeaning[raw]?.let { return it }
        if (raw == "<" && isActionable) return "Back"
        if (raw == ">" && isActionable) return "Next"
        if (raw == "||" && isActionable) return "Pause"

        val lowerRaw = raw.lowercase().replace(repeatedSpacesRegex, " ").trim()

        // 2. Exact word/alias transformation ("x" -> "Close", "navigate up" -> "Back", "more" -> "More options")
        if (lowerRaw == "x") {
            // Only transform lone "X" when interactive/icon/image/toolbar so math/alphabet text stays intact
            if (isActionable) return "Close"
        } else {
            textAliasToMeaning[lowerRaw]?.let { return it }
        }

        // Check resource ID early if raw label is empty, placeholder, single punctuation, or cryptic short string
        val looksLikePlaceholder = lowerRaw in nonMeaningfulPlaceholders ||
            isOnlyPunctuationOrSymbol(raw) ||
            looksLikeRawResourceName(raw)

        val resIdGuess = guessFromResourceId(ctx.viewIdResourceName)

        if (!looksLikePlaceholder && raw.isNotEmpty()) {
            // If raw label looks like "ic_close" or "btn_search", transform it cleanly
            val cleaned = cleanReadableLabel(raw, isActionable)
            if (cleaned.isNotBlank() && cleaned.lowercase() !in nonMeaningfulPlaceholders) {
                return cleaned
            }
        }

        // 3. Resource ID meaning guess
        if (resIdGuess != null) {
            return resIdGuess
        }

        // 4. Contextual guess from nearby text + position
        if (ctx.isEditable) {
            return "Empty text box"
        }

        if (isActionable) {
            val nearbyGuess = guessFromNearbyText(ctx.nearbyTexts, ctx.bounds, ctx.screenBounds, ctx.isInsideDialog)
            if (nearbyGuess != null) {
                return nearbyGuess
            }

            // 5. Truly unknown button -> speak "Unlabeled button" (never "unknown icon").
            // Corner position like "bottom left" is ONLY spoken if the verbosity setting asks for it.
            val corner = if (ctx.includeCornerPosition) describeCorner(ctx.bounds, ctx.screenBounds) else ""
            return if (ctx.isInteractive) {
                if (corner.isNotBlank()) "Unlabeled button, $corner" else "Unlabeled button"
            } else if (ctx.isImage) {
                if (corner.isNotBlank()) "Image, $corner" else "Image"
            } else {
                if (corner.isNotBlank()) "Screen item, $corner" else "Screen item"
            }
        }

        if (raw.isNotBlank()) return raw
        val corner = if (ctx.includeCornerPosition) describeCorner(ctx.bounds, ctx.screenBounds) else ""
        return if (corner.isNotBlank()) "Screen item, $corner" else "Screen item"
    }

    fun guessFromResourceId(viewIdResourceName: String?): String? {
        if (viewIdResourceName.isNullOrBlank()) return null
        val idPart = viewIdResourceName.substringAfter(":id/", viewIdResourceName)
            .substringAfterLast('/')
            .trim()
        if (idPart.isBlank()) return null

        val normalized = idPart
            .replace(camelSplitRegex, "_")
            .lowercase()
            .replace(nonWordRegex, "_")
            .trim('_')
        if (normalized.isBlank()) return null

        val tokens = normalized.split('_').filter { it.isNotBlank() }.toSet()

        for ((keywords, meaning) in resourceIdRules) {
            for (kw in keywords) {
                if (kw.contains('_')) {
                    if (normalized.contains(kw)) return meaning
                } else {
                    if (kw in tokens) return meaning
                }
            }
        }
        return cleanResourceIdToWords(viewIdResourceName)
    }

    /**
     * Last-resort generic cleaner for viewIdResourceName when no known rule matches.
     * Example: "com.example:id/btn_export_pdf" -> "export pdf", "com.app:id/view_1234" -> null.
     */
    fun cleanResourceIdToWords(viewIdResourceName: String?): String? {
        if (viewIdResourceName.isNullOrBlank()) return null
        val idPart = viewIdResourceName.substringAfter(":id/", viewIdResourceName)
            .substringAfterLast('/')
            .trim()
        if (idPart.isBlank()) return null

        val rawTokens = idPart
            .replace(camelSplitRegex, " ")
            .lowercase()
            .replace(nonWordRegex, " ")
            .split(repeatedSpacesRegex)
            .filter { it.isNotBlank() }

        val meaningful = rawTokens.filter { tok ->
            tok.length >= 2 && tok !in genericResourceTokens && tok.any { it.isLetter() }
        }
        if (meaningful.isEmpty()) return null
        return meaningful.joinToString(" ")
    }

    /**
     * Joins label parts in order without repeating duplicate phrases or duplicate words.
     */
    fun joinUniqueLabelParts(parts: List<String>): String {
        val chosen = mutableListOf<String>()
        val seenWords = mutableSetOf<String>()

        for (raw in parts) {
            val clean = raw.trim().replace(repeatedSpacesRegex, " ")
            if (clean.isEmpty()) continue
            val lower = clean.lowercase()
            if (lower in nonMeaningfulPlaceholders) continue
            if (chosen.any { it.equals(clean, ignoreCase = true) }) continue

            val words = lower.split(nonWordRegex).filter { it.isNotBlank() }
            if (words.isNotEmpty() && words.all { it in seenWords }) {
                continue
            }
            // If a previously added part is strictly contained in this richer part, replace it in place.
            val containedIdx = chosen.indexOfFirst { existing ->
                val exWords = existing.lowercase().split(nonWordRegex).filter { it.isNotBlank() }
                exWords.isNotEmpty() && exWords.size < words.size && exWords.all { it in words }
            }
            if (containedIdx >= 0) {
                chosen[containedIdx] = clean
            } else {
                chosen.add(clean)
            }
            seenWords.addAll(words)
        }
        return chosen.joinToString(", ")
    }

    /**
     * Finds non-clickable text nodes whose bounds are INSIDE or DIRECTLY UNDER targetBox.
     * Covers share sheets and grid tiles where the icon is clickable and its name sits right beneath it.
     */
    fun findTextsInsideOrBelow(
        targetBox: BoundsBox,
        candidates: List<PositionedText>,
        maxGapBelowPx: Int = -1
    ): List<PositionedText> {
        if (!targetBox.isValid || candidates.isEmpty()) return emptyList()
        val allowedGap = if (maxGapBelowPx >= 0) maxGapBelowPx else maxOf(targetBox.height, 140)
        val centerTolerance = maxOf((targetBox.width * 0.65f).toInt(), 64)

        return candidates.filter { item ->
            val box = item.bounds
            if (!box.isValid || item.text.isBlank()) return@filter false
            val hOverlap = minOf(targetBox.right, box.right) - maxOf(targetBox.left, box.left)
            val minWidth = minOf(targetBox.width, box.width).coerceAtLeast(1)
            val overlapsHorizontally = hOverlap >= (minWidth * 0.25f)
            val centersClose = abs(box.centerX - targetBox.centerX) <= centerTolerance
            if (!overlapsHorizontally && !centersClose) return@filter false

            val isInside = box.centerX in targetBox.left..targetBox.right &&
                box.centerY in targetBox.top..targetBox.bottom
            val isDirectlyBelow = box.top >= (targetBox.bottom - 16) &&
                (box.top - targetBox.bottom) <= allowedGap
            isInside || isDirectlyBelow
        }.sortedWith(compareBy({ it.bounds.top }, { it.bounds.left }))
    }

    fun guessFromNearbyText(
        nearbyTexts: List<String>,
        bounds: BoundsBox?,
        screenBounds: BoundsBox?,
        isInsideDialog: Boolean
    ): String? {
        if (nearbyTexts.isEmpty() && !isInsideDialog) return null
        val combined = nearbyTexts.joinToString(" ").lowercase()
        val corner = describeCorner(bounds, screenBounds)
        val isRightSide = corner.contains("right")
        val isTop = corner.contains("top")
        val isBottom = corner.contains("bottom")

        // Dialog/sheet header corner with clear dialog wording
        if (isInsideDialog && isTop && isRightSide) {
            return "Close"
        }

        // Next to a search input
        if (combined.contains("search") || combined.contains("find ") || combined.contains("query")) {
            if (isRightSide || isTop) return "Search"
        }

        // Next to a message/chat input at bottom right
        if (isBottom && isRightSide && (
                combined.contains("message") || combined.contains("type a") ||
                    combined.contains("reply") || combined.contains("comment") ||
                    combined.contains("write a") || combined.contains("chat")
                )
        ) {
            return "Send"
        }

        // Next to media playback controls / timer
        if (combined.contains("playing") || combined.contains("now playing")) {
            return "Pause"
        }
        if (combined.contains("paused") || (combined.contains("00:") && isBottom)) {
            return "Play"
        }

        return null
    }

    fun describeCorner(bounds: BoundsBox?, screenBounds: BoundsBox?): String {
        if (bounds == null || !bounds.isValid) return ""
        val screen = screenBounds?.takeIf { it.isValid } ?: BoundsBox(0, 0, 1080, 2400)
        val sw = screen.width.coerceAtLeast(1).toFloat()
        val sh = screen.height.coerceAtLeast(1).toFloat()
        val rx = ((bounds.centerX - screen.left) / sw).coerceIn(0f, 1f)
        val ry = ((bounds.centerY - screen.top) / sh).coerceIn(0f, 1f)

        val v = when {
            ry < 0.22f -> "top"
            ry > 0.78f -> "bottom"
            else -> ""
        }
        val h = when {
            rx < 0.34f -> "left"
            rx > 0.66f -> "right"
            else -> ""
        }
        return when {
            v.isNotEmpty() && h.isNotEmpty() -> "$v $h"
            v.isNotEmpty() -> "$v center"
            h.isNotEmpty() -> "middle $h"
            else -> "center"
        }
    }

    private fun cleanReadableLabel(raw: String, isActionable: Boolean): String {
        val trimmed = raw.trim()
        // Strip trailing/leading icon symbols like "× Close" or "Search 🔍"
        val strippedSymbols = trimmed.trim { ch ->
            val s = ch.toString()
            symbolToMeaning.containsKey(s)
        }.trim()

        if (strippedSymbols.isNotEmpty()) {
            val lower = strippedSymbols.lowercase()
            if (lower == "x") {
                return if (isActionable) "Close" else strippedSymbols
            }
            textAliasToMeaning[lower]?.let { return it }
            // If raw text had a leading/trailing known icon AND meaningful words, keep the meaningful words
            if (strippedSymbols.length >= 2) return strippedSymbols
        }

        // Convert snake_case or ic_ prefixed labels like "ic_close_white" -> "Close"
        if (looksLikeRawResourceName(trimmed)) {
            return guessFromResourceId(trimmed).orEmpty()
        }

        // Single uppercase/lowercase letter "X" checked earlier; single unknown symbol -> empty so fallback triggers
        if (isOnlyPunctuationOrSymbol(trimmed)) return ""
        return trimmed
    }

    private fun isOnlyPunctuationOrSymbol(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return true
        return t.none { it.isLetterOrDigit() }
    }

    private fun looksLikeRawResourceName(text: String): Boolean {
        val t = text.trim()
        if (t.contains(":id/")) return true
        if (t.contains('_') && !t.contains(' ')) return true
        val lower = t.lowercase()
        return lower.startsWith("ic ") || lower.startsWith("btn ") || lower.startsWith("img ")
    }

    /**
     * Checks whether two vertical bounds belong to roughly the same horizontal row,
     * used for collecting nearby sibling/row text clues.
     */
    fun isNearby(target: BoundsBox, other: BoundsBox, maxVerticalGapPx: Int = 180): Boolean {
        if (!target.isValid || !other.isValid) return false
        val dy = abs(target.centerY - other.centerY)
        return dy <= maxVerticalGapPx
    }
}
