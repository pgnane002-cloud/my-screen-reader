package com.example.service

import com.example.data.model.BuiltInAction
import com.example.data.model.DefaultBindings
import com.example.data.model.GestureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DualReadingControlsTest {

    @Test
    fun defaultState_isScrollingAndItems() {
        val state = DualControlState()
        assertEquals(ReadingControlOption.SCROLL, state.controlA)
        assertEquals(ReadingControlOption.ITEMS, state.controlB)
        assertTrue(state.isDefault)
    }

    @Test
    fun cyclingControlA_andControlB_areIndependent() {
        val initial = DualControlState()
        val afterA = DualReadingControlsEngine.cycleControlA(initial, forward = true)
        assertEquals(ReadingControlOption.WORDS, afterA.controlA)
        assertEquals(ReadingControlOption.ITEMS, afterA.controlB)
        assertFalse(afterA.isDefault)

        val afterB = DualReadingControlsEngine.cycleControlB(afterA, forward = true)
        assertEquals(ReadingControlOption.WORDS, afterB.controlA)
        assertEquals(ReadingControlOption.CHARACTERS, afterB.controlB)

        assertEquals("Control A: Words", DualReadingControlsEngine.announceControlA(afterB))
        assertEquals("Control B: Characters", DualReadingControlsEngine.announceControlB(afterB))

        // Simultaneous word and character reading on same text
        val words = DualReadingControlsEngine.splitTextUnits("Hello world", afterB.controlA)
        val chars = DualReadingControlsEngine.splitTextUnits("Hi!", afterB.controlB)
        assertEquals(listOf("Hello", "world"), words)
        assertEquals(listOf("H", "i", "exclamation mark"), chars)
    }

    @Test
    fun resetToDefault_restoresScrollingAndItems() {
        val custom = DualControlState(
            controlA = ReadingControlOption.HEADINGS,
            controlB = ReadingControlOption.CHARACTERS
        )
        val reset = DualReadingControlsEngine.resetToDefault()
        assertFalse(custom.isDefault)
        assertTrue(reset.isDefault)
        assertEquals(ReadingControlOption.SCROLL, reset.controlA)
        assertEquals(ReadingControlOption.ITEMS, reset.controlB)
    }

    @Test
    fun defaultGestures_matchRequiredV4MappingAndEmptyThreeFingerSwipes() {
        val defaults = DefaultBindings.gestures()
        assertEquals(BuiltInAction.NEXT_ITEM.id, defaults[GestureType.SWIPE_RIGHT.id]?.actionId)
        assertEquals(BuiltInAction.PREVIOUS_ITEM.id, defaults[GestureType.SWIPE_LEFT.id]?.actionId)
        assertEquals(BuiltInAction.SCROLL_UP.id, defaults[GestureType.SWIPE_UP.id]?.actionId)
        assertEquals(BuiltInAction.SCROLL_DOWN.id, defaults[GestureType.SWIPE_DOWN.id]?.actionId)
        assertEquals(BuiltInAction.DIRECT_SWIPE_DOWN.id, defaults[GestureType.SWIPE_UP_DOWN.id]?.actionId)
        assertEquals(BuiltInAction.DIRECT_SWIPE_UP.id, defaults[GestureType.SWIPE_DOWN_UP.id]?.actionId)
        assertEquals(BuiltInAction.DIRECT_SWIPE_RIGHT.id, defaults[GestureType.SWIPE_LEFT_RIGHT.id]?.actionId)
        assertEquals(BuiltInAction.DIRECT_SWIPE_LEFT.id, defaults[GestureType.SWIPE_RIGHT_LEFT.id]?.actionId)

        assertEquals(BuiltInAction.PREV_CONTROL_A.id, defaults[GestureType.TWO_FINGER_SWIPE_UP.id]?.actionId)
        assertEquals(BuiltInAction.NEXT_CONTROL_A.id, defaults[GestureType.TWO_FINGER_SWIPE_DOWN.id]?.actionId)
        assertEquals(BuiltInAction.PREV_CONTROL_B.id, defaults[GestureType.TWO_FINGER_SWIPE_LEFT.id]?.actionId)
        assertEquals(BuiltInAction.NEXT_CONTROL_B.id, defaults[GestureType.TWO_FINGER_SWIPE_RIGHT.id]?.actionId)

        assertEquals(BuiltInAction.NONE.id, defaults[GestureType.THREE_FINGER_SWIPE_UP.id]?.actionId)
        assertEquals(BuiltInAction.NONE.id, defaults[GestureType.THREE_FINGER_SWIPE_DOWN.id]?.actionId)
        assertEquals(BuiltInAction.NONE.id, defaults[GestureType.THREE_FINGER_SWIPE_LEFT.id]?.actionId)
        assertEquals(BuiltInAction.NONE.id, defaults[GestureType.THREE_FINGER_SWIPE_RIGHT.id]?.actionId)
    }

    @Test
    fun labelTransformer_neverReturnsBareUnlabelledItem() {
        val labelDefault = LabelTransformer.resolveLabel(
            LabelTransformer.ContextHint(
                rawLabel = "",
                bounds = LabelTransformer.BoundsBox(820, 60, 1020, 200),
                screenBounds = LabelTransformer.BoundsBox(0, 0, 1080, 2400),
                isInteractive = false
            )
        )
        assertFalse(labelDefault.equals("Unlabelled item", ignoreCase = true))
        assertFalse(labelDefault.contains("top right", ignoreCase = true))

        val labelWithCorner = LabelTransformer.resolveLabel(
            LabelTransformer.ContextHint(
                rawLabel = "",
                bounds = LabelTransformer.BoundsBox(820, 60, 1020, 200),
                screenBounds = LabelTransformer.BoundsBox(0, 0, 1080, 2400),
                isInteractive = false,
                includeCornerPosition = true
            )
        )
        assertFalse(labelWithCorner.equals("Unlabelled item", ignoreCase = true))
        assertTrue(labelWithCorner.contains("top right", ignoreCase = true))
    }

    @Test
    fun readingPositionTracker_remembersPerItemAndPerControl_resetsOnlyOnDefault() {
        val tracker = ReadingPositionTracker()
        val textA = "One two three four"
        val textB = "Alpha beta gamma"

        // Read first two words of item A using Control A
        val a1 = tracker.step(true, "itemA", textA, ReadingControlOption.WORDS, forward = true) as ReadingPositionTracker.StepResult.Moved
        val a2 = tracker.step(true, "itemA", textA, ReadingControlOption.WORDS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("One", a1.unit.raw)
        assertEquals("two", a2.unit.raw)

        // Focus moves away to item B and reads first word
        val b1 = tracker.step(true, "itemB", textB, ReadingControlOption.WORDS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("Alpha", b1.unit.raw)

        // Control B reads first character of item A independently
        val cb1 = tracker.step(false, "itemA", textA, ReadingControlOption.CHARACTERS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("O", cb1.unit.raw)

        // Return focus to item A on Control A: MUST continue from "three", NOT restart at "One"
        val a3 = tracker.step(true, "itemA", textA, ReadingControlOption.WORDS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("three", a3.unit.raw)

        // Return to default on Control A ONLY -> resets A, keeps B!
        tracker.onControlChanged(true, ReadingControlOption.WORDS, ReadingControlOption.SCROLL, "itemA", textA)
        val aRestart = tracker.step(true, "itemA", textA, ReadingControlOption.WORDS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("One", aRestart.unit.raw)

        // Control B still continues from 'n'
        val cb2 = tracker.step(false, "itemA", textA, ReadingControlOption.CHARACTERS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("n", cb2.unit.raw)
    }

    @Test
    fun readingPositionTracker_nestedExploring_paragraphToWordsToCharactersAndBack() {
        val tracker = ReadingPositionTracker()
        val text = "First line.\n\nSecond paragraph here!"

        // Step through paragraphs to paragraph 2 ("Second paragraph here!")
        val p1 = tracker.step(true, "doc", text, ReadingControlOption.PARAGRAPHS, forward = true) as ReadingPositionTracker.StepResult.Moved
        val p2 = tracker.step(true, "doc", text, ReadingControlOption.PARAGRAPHS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("First line.", p1.unit.raw)
        assertEquals("Second paragraph here!", p2.unit.raw)

        // Switch from PARAGRAPHS -> WORDS: starts at first word of THAT paragraph ("Second")
        tracker.onControlChanged(true, ReadingControlOption.PARAGRAPHS, ReadingControlOption.WORDS, "doc", text)
        val w1 = tracker.step(true, "doc", text, ReadingControlOption.WORDS, forward = true) as ReadingPositionTracker.StepResult.Moved
        val w2 = tracker.step(true, "doc", text, ReadingControlOption.WORDS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("Second", w1.unit.raw)
        assertEquals("paragraph", w2.unit.raw)

        // Switch from WORDS -> CHARACTERS: starts at first character of THAT word ("p")
        tracker.onControlChanged(true, ReadingControlOption.WORDS, ReadingControlOption.CHARACTERS, "doc", text)
        val c1 = tracker.step(true, "doc", text, ReadingControlOption.CHARACTERS, forward = true) as ReadingPositionTracker.StepResult.Moved
        val c2 = tracker.step(true, "doc", text, ReadingControlOption.CHARACTERS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("p", c1.unit.raw)
        assertEquals("a", c2.unit.raw)

        // Going back to WORDS returns right where we stopped ("paragraph"), next forward is "here!"
        tracker.onControlChanged(true, ReadingControlOption.CHARACTERS, ReadingControlOption.WORDS, "doc", text)
        val wNext = tracker.step(true, "doc", text, ReadingControlOption.WORDS, forward = true) as ReadingPositionTracker.StepResult.Moved
        assertEquals("here!", wNext.unit.raw)
    }

    @Test
    fun characterMode_speaksPunctuationSpaceAndNewLine() {
        val spoken = DualReadingControlsEngine.splitTextUnits("a, b\nc?", ReadingControlOption.CHARACTERS)
        assertEquals(listOf("a", "comma", "space", "b", "new line", "c", "question mark"), spoken)
        assertEquals("period", DualReadingControlsEngine.speakCharacter('.'))
        assertEquals("colon", DualReadingControlsEngine.speakCharacter(':'))
        assertEquals("slash", DualReadingControlsEngine.speakCharacter('/'))
    }

    @Test
    fun clipboardAppend_addsSingleSpaceOnlyWhenNeeded() {
        assertEquals("Hello", ClipboardTextHelper.mergeForAppend("", "Hello"))
        assertEquals("Hello world", ClipboardTextHelper.mergeForAppend("Hello", "world"))
        assertEquals("Hello world", ClipboardTextHelper.mergeForAppend("Hello ", "world"))
        assertEquals("Hello\nworld", ClipboardTextHelper.mergeForAppend("Hello\n", "world"))
    }
}
