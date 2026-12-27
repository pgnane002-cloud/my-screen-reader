package com.example.service

import com.example.data.model.VerbositySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VerbosityFormatterTest {

    @Test
    fun defaultSettings_allNineOptionsAreOn() {
        val defaults = VerbositySettings()
        assertTrue(defaults.speakDoubleTapHint)
        assertTrue(defaults.speakItemType)
        assertTrue(defaults.speakUnlabeledIcons)
        assertTrue(defaults.speakPosition)
        assertTrue(defaults.speakPercentage)
        assertTrue(defaults.speakHints)
        assertTrue(defaults.speakPunctuation)
        assertTrue(defaults.speakCapitals)
        assertTrue(defaults.speakDetailedDescription)
    }

    @Test
    fun allOn_includesEveryRequestedSpeechPart() {
        val input = VerbosityFormatter.ItemSpeechInput(
            label = "Volume!?",
            roleName = "Slider",
            stateSuffix = "75 percent",
            positionText = "3 of 10",
            hintText = "Swipe up or down",
            detailedDescription = "Media sound level",
            sliderPercent = 75,
            isInteractive = true,
            isControl = true
        )

        val spoken = VerbosityFormatter.formatItem(input, VerbositySettings())
        assertTrue(spoken.contains("exclamation mark"))
        assertTrue(spoken.contains("question mark"))
        assertTrue(spoken.contains("75 percent"))
        assertTrue(spoken.contains("Media sound level"))
        assertTrue(spoken.contains("Slider"))
        assertTrue(spoken.contains("3 of 10"))
        assertTrue(spoken.contains("Swipe up or down"))
        assertTrue(spoken.contains("Double tap to activate"))
    }

    @Test
    fun turningOffDoubleTapHint_removesOnlyDoubleTapHint() {
        val input = VerbosityFormatter.ItemSpeechInput(
            label = "Save",
            roleName = "Button",
            positionText = "2 of 5",
            hintText = "Saves your work",
            isInteractive = true
        )

        val spoken = VerbosityFormatter.formatItem(
            input,
            VerbositySettings(speakDoubleTapHint = false)
        )
        assertFalse(spoken.contains("Double tap"))
        assertTrue(spoken.contains("Save"))
        assertTrue(spoken.contains("Button"))
        assertTrue(spoken.contains("2 of 5"))
        assertTrue(spoken.contains("Saves your work"))
    }

    @Test
    fun turningOffItemType_position_percentage_hints_details_eachWorkIndependently() {
        val input = VerbosityFormatter.ItemSpeechInput(
            label = "Brightness",
            roleName = "Slider",
            stateSuffix = "40 percent",
            positionText = "4 of 8",
            hintText = "Slide to adjust",
            detailedDescription = "Screen light",
            sliderPercent = 40,
            isInteractive = true,
            isControl = true
        )

        assertFalse(
            VerbosityFormatter.formatItem(input, VerbositySettings(speakItemType = false))
                .contains("Slider")
        )
        assertFalse(
            VerbosityFormatter.formatItem(input, VerbositySettings(speakPosition = false))
                .contains("4 of 8")
        )
        assertFalse(
            VerbosityFormatter.formatItem(input, VerbositySettings(speakPercentage = false))
                .contains("40 percent")
        )
        assertFalse(
            VerbosityFormatter.formatItem(input, VerbositySettings(speakHints = false))
                .contains("Slide to adjust")
        )
        assertFalse(
            VerbosityFormatter.formatItem(input, VerbositySettings(speakDetailedDescription = false))
                .contains("Screen light")
        )
    }

    @Test
    fun turningOffUnlabeledIcons_suppressesUnknownButton() {
        val input = VerbosityFormatter.ItemSpeechInput(
            label = "Unknown button, top right",
            roleName = "Button",
            isInteractive = true,
            isUnlabeledIcon = true
        )
        assertEquals(
            "",
            VerbosityFormatter.formatItem(input, VerbositySettings(speakUnlabeledIcons = false))
        )
        assertTrue(
            VerbosityFormatter.formatItem(input, VerbositySettings(speakUnlabeledIcons = true))
                .contains("Unknown button")
        )
    }

    @Test
    fun punctuationOff_stripsMarksButPreservesTeluguAndDevanagariVowelMarks() {
        val mixed = "శ్రీరామ! నమస్తే? ॐ नमः शिवाय."
        val stripped = VerbosityFormatter.formatTextContent(
            mixed,
            VerbositySettings(speakPunctuation = false, speakCapitals = false)
        )
        assertFalse(stripped.contains("!"))
        assertFalse(stripped.contains("?"))
        assertFalse(stripped.contains("."))
        assertTrue(stripped.contains("శ్రీరామ"))
        assertTrue(stripped.contains("నమస్తే"))
        assertTrue(stripped.contains("नमः"))
        assertTrue(stripped.contains("शिवाय"))
    }

    @Test
    fun capitalsAndSpellWord_honorToggles() {
        val withCaps = VerbosityFormatter.formatTextContent(
            "Press OK A",
            VerbositySettings(speakCapitals = true, speakPunctuation = false)
        )
        assertTrue(withCaps.contains("all caps OK"))
        assertTrue(withCaps.contains("capital A"))

        val withoutCaps = VerbosityFormatter.formatTextContent(
            "Press OK A",
            VerbositySettings(speakCapitals = false, speakPunctuation = false)
        )
        assertFalse(withoutCaps.contains("all caps"))
        assertFalse(withoutCaps.contains("capital"))

        assertEquals(
            "capital A, b, exclamation mark",
            VerbosityFormatter.spellWord("Ab!", VerbositySettings(speakCapitals = true, speakPunctuation = true))
        )
        assertEquals(
            "a, b",
            VerbosityFormatter.spellWord("Ab!", VerbositySettings(speakCapitals = false, speakPunctuation = false))
        )
    }
}
