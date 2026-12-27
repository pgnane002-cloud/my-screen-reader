package com.example.service

import com.example.data.model.VerbositySettings

/**
 * Applies all 9 VerbositySettings toggles consistently when turning an accessibility item
 * into spoken text. Pure Kotlin so it is easy to test and reuse in previews.
 */
object VerbosityFormatter {

    data class ItemSpeechInput(
        val label: String,
        val roleName: String,
        val stateSuffix: String = "",
        val positionText: String = "",
        val hintText: String = "",
        val detailedDescription: String = "",
        val sliderPercent: Int? = null,
        val isInteractive: Boolean = false,
        val isToggleable: Boolean = false,
        val isEditable: Boolean = false,
        val isDisabled: Boolean = false,
        val isUnlabeledIcon: Boolean = false,
        val isHeading: Boolean = false,
        val isControl: Boolean = false,
        val isLink: Boolean = false,
        val isImage: Boolean = false,
        val forceDetailed: Boolean = false
    )

    fun formatItem(input: ItemSpeechInput, settings: VerbositySettings): String {
        // Unlabeled icon toggle: if OFF, suppress placeholder "Unknown button" / "Unlabelled" text
        if (input.isUnlabeledIcon && !settings.speakUnlabeledIcons) {
            return ""
        }

        val parts = mutableListOf<String>()
        val cleanLabel = input.label.trim()
        if (cleanLabel.isNotEmpty()) {
            parts.add(formatTextContent(cleanLabel, settings))
        }

        // State & percentage handling
        val stateClean = input.stateSuffix.trim()
        if (stateClean.isNotEmpty()) {
            val looksLikePercent = stateClean.contains("percent", ignoreCase = true) || stateClean.contains('%')
            if (looksLikePercent) {
                if (settings.speakPercentage) {
                    val pctText = input.sliderPercent?.let { "$it percent" } ?: stateClean
                    if (!cleanLabel.contains(pctText, ignoreCase = true)) {
                        parts.add(pctText)
                    }
                }
            } else if (!cleanLabel.contains(stateClean, ignoreCase = true)) {
                parts.add(stateClean)
            }
        } else if (input.sliderPercent != null && settings.speakPercentage) {
            parts.add("${input.sliderPercent} percent")
        }

        // Detailed description (only if different from main label)
        if (settings.speakDetailedDescription && input.detailedDescription.isNotBlank()) {
            val detail = input.detailedDescription.trim()
            if (!detail.equals(cleanLabel, ignoreCase = true) && !cleanLabel.contains(detail, ignoreCase = true)) {
                parts.add(formatTextContent(detail, settings))
            }
        }

        // Item type / role
        if (settings.speakItemType) {
            val lowerLabel = cleanLabel.lowercase()
            val shouldAddRole = when {
                input.isHeading || input.isLink || input.isControl || input.isEditable || input.isImage || input.isDisabled -> true
                input.isInteractive && !lowerLabel.contains(input.roleName.lowercase()) -> true
                input.forceDetailed && input.roleName.isNotBlank() -> true
                else -> false
            }
            if (shouldAddRole && input.roleName.isNotBlank()) {
                parts.add(input.roleName)
            }
        }

        // Position like "3 of 10"
        if (settings.speakPosition && input.positionText.isNotBlank()) {
            val shouldAddPosition = input.isUnlabeledIcon || input.forceDetailed ||
                input.positionText.contains(" of ", ignoreCase = true)
            if (shouldAddPosition) {
                // Avoid repeating role name twice if item type was already spoken
                val posToSpeak = if (settings.speakItemType && input.roleName.isNotBlank()) {
                    input.positionText.removePrefix(input.roleName).trim().ifBlank { input.positionText }
                } else {
                    input.positionText
                }
                parts.add(posToSpeak)
            }
        }

        // Hints (hintText / placeholder / helper)
        if (settings.speakHints && input.hintText.isNotBlank()) {
            val hint = input.hintText.trim()
            if (!hint.equals(cleanLabel, ignoreCase = true) && !cleanLabel.contains(hint, ignoreCase = true)) {
                parts.add(formatTextContent(hint, settings))
            }
        }

        // Double tap to activate hint
        if (settings.speakDoubleTapHint && input.isInteractive && !input.isDisabled) {
            val actionHint = when {
                input.isEditable -> "Double tap to type"
                input.isToggleable -> "Double tap to toggle"
                else -> "Double tap to activate"
            }
            parts.add(actionHint)
        }

        return parts.filter { it.isNotBlank() }.joinToString(", ")
    }

    /**
     * Applies percentage, punctuation, and capitals preferences to text content.
     */
    fun formatTextContent(raw: String, settings: VerbositySettings): String {
        var text = raw.trim()
        if (text.isEmpty()) return text

        if (!settings.speakPercentage) {
            text = text
                .replace(Regex("""\b\d+(?:\.\d+)?\s*%"""), "")
                .replace(Regex("""\b\d+(?:\.\d+)?\s+percent\b""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
        }

        if (settings.speakCapitals) {
            text = annotateCapitals(text)
        }

        text = if (settings.speakPunctuation) {
            verbalizePunctuation(text)
        } else {
            stripPunctuation(text)
        }

        return text.replace(Regex("""\s{2,}"""), " ").trim()
    }

    /**
     * Announces capital letters cleanly for single uppercase letters or ALL-CAPS words
     * without making ordinary sentences painful to listen to.
     */
    private fun annotateCapitals(text: String): String {
        return text.split(" ").joinToString(" ") { token ->
            val letters = token.filter { it.isLetter() }
            when {
                letters.length == 1 && letters[0].isUpperCase() && token.length == 1 ->
                    "capital $token"
                letters.length >= 2 && letters.all { it.isUpperCase() } && letters.any { it in 'A'..'Z' } ->
                    "all caps $token"
                else -> token
            }
        }
    }

    private fun verbalizePunctuation(text: String): String {
        val sb = StringBuilder()
        for (i in text.indices) {
            val ch = text[i]
            val prevIsDigit = i > 0 && text[i - 1].isDigit()
            val nextIsDigit = i < text.lastIndex && text[i + 1].isDigit()
            when (ch) {
                '?' -> sb.append(" question mark ")
                '!' -> sb.append(" exclamation mark ")
                ';' -> sb.append(" semicolon ")
                ':' -> if (prevIsDigit && nextIsDigit) sb.append(":") else sb.append(" colon ")
                '(' -> sb.append(" open bracket ")
                ')' -> sb.append(" close bracket ")
                '"' -> sb.append(" quote ")
                '&' -> sb.append(" and ")
                '@' -> sb.append(" at ")
                '#' -> sb.append(" hash ")
                '/' -> sb.append(" slash ")
                ',' -> if (prevIsDigit && nextIsDigit) sb.append(",") else sb.append(" comma ")
                '.' -> if (prevIsDigit && nextIsDigit) sb.append(".") else sb.append(" period ")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun stripPunctuation(text: String): String {
        val sb = StringBuilder()
        for (i in text.indices) {
            val ch = text[i]
            val prevIsDigit = i > 0 && text[i - 1].isDigit()
            val nextIsDigit = i < text.lastIndex && text[i + 1].isDigit()
            if (ch == '.' && prevIsDigit && nextIsDigit) {
                sb.append(ch)
            } else if (ch == ':' && prevIsDigit && nextIsDigit) {
                sb.append(ch)
            } else if (ch.isLetterOrDigit() || ch.isWhitespace() || ch == '%' || isIndicMarkOrLetter(ch)) {
                sb.append(ch)
            } else {
                sb.append(' ')
            }
        }
        return sb.toString()
    }

    private fun isIndicMarkOrLetter(ch: Char): Boolean {
        val code = ch.code
        // Preserve Devanagari (0900..097F) and Telugu (0C00..0C7F) vowel marks/viramas
        return code in 0x0900..0x097F || code in 0x0C00..0x0C7F
    }

    /**
     * Used by Spell Word so capitals and punctuation follow the exact same user toggles.
     */
    fun spellWord(word: String, settings: VerbositySettings): String {
        return word.toList().mapNotNull { ch ->
            when {
                ch == ' ' -> "space"
                ch.isUpperCase() -> if (settings.speakCapitals) "capital $ch" else ch.lowercase()
                ch.isLetterOrDigit() || isIndicMarkOrLetter(ch) -> ch.toString()
                !settings.speakPunctuation -> null
                ch == '.' -> "period"
                ch == ',' -> "comma"
                ch == '?' -> "question mark"
                ch == '!' -> "exclamation mark"
                ch == ':' -> "colon"
                ch == ';' -> "semicolon"
                ch == '-' -> "dash"
                ch == '_' -> "underscore"
                ch == '@' -> "at"
                ch == '#' -> "hash"
                ch == '%' -> if (settings.speakPercentage) "percent" else null
                ch == '(' -> "open bracket"
                ch == ')' -> "close bracket"
                ch == '"' -> "quote"
                ch == '\'' -> "apostrophe"
                else -> ch.toString()
            }
        }.joinToString(", ")
    }
}
