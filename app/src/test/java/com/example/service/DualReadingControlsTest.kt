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
        assertEquals(listOf("H", "i", "!"), chars)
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
}
