package com.example

import com.example.service.LabelTransformer
import com.example.service.LabelTransformer.BoundsBox
import com.example.service.LabelTransformer.ContextHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LabelTransformerTest {

    private val screen = BoundsBox(0, 0, 1080, 2400)

    @Test
    fun closeIcon_neverSpokenAsX() {
        assertEquals("Close", LabelTransformer.resolveLabel(ContextHint(rawLabel = "X", isInteractive = true)))
        assertEquals("Close", LabelTransformer.resolveLabel(ContextHint(rawLabel = "x", isInteractive = true)))
        assertEquals("Close", LabelTransformer.resolveLabel(ContextHint(rawLabel = "×", isInteractive = true)))
        assertEquals("Close", LabelTransformer.resolveLabel(ContextHint(rawLabel = "✕", isInteractive = true)))
        assertEquals("Close", LabelTransformer.resolveLabel(ContextHint(rawLabel = "dismiss", isInteractive = true)))
        // Plain non-interactive text "X" should stay "X"
        assertEquals("X", LabelTransformer.resolveLabel(ContextHint(rawLabel = "X", isInteractive = false)))
    }

    @Test
    fun allRequiredIconSymbols_transformToMeanings() {
        val cases = listOf(
            "🔍" to "Search",
            "←" to "Back",
            "Navigate up" to "Back",
            "☰" to "Menu",
            "Open navigation drawer" to "Menu",
            "⋮" to "More options",
            "..." to "More options",
            "More" to "More options",
            "🗑" to "Delete",
            "Trash" to "Delete",
            "📤" to "Share",
            "↓" to "Download",
            "⬇" to "Download",
            "⚙" to "Settings",
            "gear" to "Settings",
            "➤" to "Send",
            "▶" to "Play",
            "⏸" to "Pause"
        )
        for ((raw, expected) in cases) {
            val actual = LabelTransformer.resolveLabel(ContextHint(rawLabel = raw, isInteractive = true))
            assertEquals("Expected '$raw' -> '$expected'", expected, actual)
        }
    }

    @Test
    fun resourceIds_inferCorrectMeanings() {
        val cases = listOf(
            "com.example:id/btn_close" to "Close",
            "com.whatsapp:id/menuitem_search" to "Search",
            "android:id/home_as_up" to "Back",
            "com.app:id/icMenuDrawer" to "Menu",
            "com.app:id/action_more_vert" to "More options",
            "com.app:id/ic_delete_item" to "Delete",
            "com.app:id/btn_share" to "Share",
            "com.app:id/ic_download" to "Download",
            "com.app:id/toolbar_settings" to "Settings",
            "com.whatsapp:id/send" to "Send",
            "com.media:id/exo_play" to "Play",
            "com.media:id/exo_pause" to "Pause"
        )
        for ((resId, expected) in cases) {
            val actual = LabelTransformer.resolveLabel(
                ContextHint(
                    rawLabel = "",
                    viewIdResourceName = resId,
                    isInteractive = true
                )
            )
            assertEquals("Expected resId '$resId' -> '$expected'", expected, actual)
        }
    }

    @Test
    fun nearbyTextAndPosition_guessMeaningWhenLabelAndIdMissing() {
        // Right side next to a message input at bottom right -> Send
        val sendGuess = LabelTransformer.resolveLabel(
            ContextHint(
                rawLabel = "",
                bounds = BoundsBox(920, 2180, 1060, 2320),
                screenBounds = screen,
                nearbyTexts = listOf("Type a message"),
                isInteractive = true
            )
        )
        assertEquals("Send", sendGuess)

        // Top right inside a dialog -> Close
        val dialogClose = LabelTransformer.resolveLabel(
            ContextHint(
                rawLabel = "",
                bounds = BoundsBox(920, 100, 1050, 230),
                screenBounds = screen,
                isInteractive = true,
                isInsideDialog = true
            )
        )
        assertEquals("Close", dialogClose)

        // Top right next to search bar -> Search
        val searchGuess = LabelTransformer.resolveLabel(
            ContextHint(
                rawLabel = "",
                bounds = BoundsBox(920, 120, 1050, 240),
                screenBounds = screen,
                nearbyTexts = listOf("Search contacts"),
                isInteractive = true
            )
        )
        assertEquals("Search", searchGuess)
    }

    @Test
    fun trulyUnknownButton_speaksUnlabeledButton_cornerOnlyWhenEnabled() {
        val topRightDefault = LabelTransformer.resolveLabel(
            ContextHint(
                rawLabel = "",
                viewIdResourceName = "com.app:id/view_1234",
                bounds = BoundsBox(920, 100, 1060, 240),
                screenBounds = screen,
                isInteractive = true
            )
        )
        assertEquals("Unlabeled button", topRightDefault)

        val bottomLeftDefault = LabelTransformer.resolveLabel(
            ContextHint(
                rawLabel = "",
                bounds = BoundsBox(20, 2160, 160, 2300),
                screenBounds = screen,
                isInteractive = true
            )
        )
        assertEquals("Unlabeled button", bottomLeftDefault)

        val topRightWithCorner = LabelTransformer.resolveLabel(
            ContextHint(
                rawLabel = "",
                viewIdResourceName = "com.app:id/view_1234",
                bounds = BoundsBox(920, 100, 1060, 240),
                screenBounds = screen,
                isInteractive = true,
                includeCornerPosition = true
            )
        )
        assertEquals("Unlabeled button, top right", topRightWithCorner)

        val bottomLeftWithCorner = LabelTransformer.resolveLabel(
            ContextHint(
                rawLabel = "",
                bounds = BoundsBox(20, 2160, 160, 2300),
                screenBounds = screen,
                isInteractive = true,
                includeCornerPosition = true
            )
        )
        assertEquals("Unlabeled button, bottom left", bottomLeftWithCorner)
        assertTrue(topRightDefault.isNotBlank())
    }

    @Test
    fun unknownResourceId_cleanedToReadableWordsOrIgnoredIfGeneric() {
        assertEquals("export pdf", LabelTransformer.cleanResourceIdToWords("com.example:id/btn_export_pdf"))
        assertEquals("copy link", LabelTransformer.cleanResourceIdToWords("com.example:id/icCopyLink"))
        assertEquals(
            "export pdf",
            LabelTransformer.resolveLabel(
                ContextHint(
                    rawLabel = "",
                    viewIdResourceName = "com.example:id/btn_export_pdf",
                    isInteractive = true
                )
            )
        )
        assertEquals(null, LabelTransformer.cleanResourceIdToWords("com.app:id/view_1234"))
    }

    @Test
    fun joinUniqueLabelParts_deduplicatesAndReplacesWithRicherPhrase() {
        val joined = LabelTransformer.joinUniqueLabelParts(
            listOf("Share", "share", "unknown icon", "Share document", "PDF")
        )
        assertEquals("Share document, PDF", joined)

        val subsetDropped = LabelTransformer.joinUniqueLabelParts(
            listOf("Send message", "message", "Send", "Draft")
        )
        assertEquals("Send message, Draft", subsetDropped)
    }

    @Test
    fun findTextsInsideOrBelow_matchesInsideAndDirectlyBelowOnly() {
        val iconBox = BoundsBox(100, 1800, 260, 1960)
        val insideText = LabelTransformer.PositionedText("New", BoundsBox(140, 1830, 220, 1890))
        val directlyBelow = LabelTransformer.PositionedText("Nearby Share", BoundsBox(80, 1975, 280, 2030))
        val adjacentColumn = LabelTransformer.PositionedText("Bluetooth", BoundsBox(420, 1975, 620, 2030))
        val farBelow = LabelTransformer.PositionedText("Cancel", BoundsBox(100, 2250, 260, 2310))

        val matches = LabelTransformer.findTextsInsideOrBelow(
            targetBox = iconBox,
            candidates = listOf(farBelow, adjacentColumn, directlyBelow, insideText)
        )
        assertEquals(listOf("New", "Nearby Share"), matches.map { it.text })
    }
}
