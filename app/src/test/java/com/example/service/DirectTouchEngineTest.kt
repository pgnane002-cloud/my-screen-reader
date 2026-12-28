package com.example.service

import com.example.data.model.BuiltInAction
import com.example.data.model.DefaultBindings
import com.example.data.model.DirectTouchSettings
import com.example.data.model.GestureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectTouchEngineTest {

    @Test
    fun exactTwoStageHoldRule_default2sAnd4s() {
        val settings = DirectTouchSettings()
        assertEquals(2000L, settings.firstVibrationDelayMs)
        assertEquals(4000L, settings.secondVibrationDelayMs)

        // Released before 2 seconds -> normal tap only
        val stageUnder2s = DirectTouchHoldLogic.evaluateStageAt(1999L, movedBeyondSlop = false, settings)
        assertEquals(HoldStage.PRESSED, stageUnder2s)
        assertEquals(HoldReleaseOutcome.NORMAL_TAP, DirectTouchHoldLogic.evaluateRelease(stageUnder2s))

        // At 2 seconds / before 4 seconds -> first vibration fired, release = normal long press ONLY
        val stageAt2s = DirectTouchHoldLogic.evaluateStageAt(2000L, movedBeyondSlop = false, settings)
        val stageAt3999 = DirectTouchHoldLogic.evaluateStageAt(3999L, movedBeyondSlop = false, settings)
        assertEquals(HoldStage.FIRST_VIBRATION_FIRED, stageAt2s)
        assertEquals(HoldStage.FIRST_VIBRATION_FIRED, stageAt3999)
        assertEquals(HoldReleaseOutcome.NORMAL_LONG_PRESS, DirectTouchHoldLogic.evaluateRelease(stageAt2s))
        assertEquals(HoldReleaseOutcome.NORMAL_LONG_PRESS, DirectTouchHoldLogic.evaluateRelease(stageAt3999))

        // At/after 4 seconds -> second vibration fired, release toggles Direct Mode
        val stageAt4s = DirectTouchHoldLogic.evaluateStageAt(4000L, movedBeyondSlop = false, settings)
        val stageAt5s = DirectTouchHoldLogic.evaluateStageAt(5000L, movedBeyondSlop = false, settings)
        assertEquals(HoldStage.SECOND_VIBRATION_FIRED, stageAt4s)
        assertEquals(HoldStage.SECOND_VIBRATION_FIRED, stageAt5s)
        assertEquals(HoldReleaseOutcome.TOGGLE_DIRECT_MODE, DirectTouchHoldLogic.evaluateRelease(stageAt4s))
        assertEquals(HoldReleaseOutcome.TOGGLE_DIRECT_MODE, DirectTouchHoldLogic.evaluateRelease(stageAt5s))

        // Moving finger cancels hold toggle
        val movedStage = DirectTouchHoldLogic.evaluateStageAt(4500L, movedBeyondSlop = true, settings)
        assertEquals(HoldStage.CANCELLED_BY_MOVE, movedStage)
        assertEquals(HoldReleaseOutcome.NONE, DirectTouchHoldLogic.evaluateRelease(movedStage))
    }

    @Test
    fun customTimings_normalizedKeepsSecondAfterFirst() {
        val raw = DirectTouchSettings(firstVibrationDelayMs = 3000L, secondVibrationDelayMs = 2000L)
        val normalized = raw.normalized()
        assertEquals(3000L, normalized.firstVibrationDelayMs)
        assertTrue(normalized.secondVibrationDelayMs >= 3500L)

        val custom = DirectTouchSettings(firstVibrationDelayMs = 1500L, secondVibrationDelayMs = 3000L)
        assertEquals(
            HoldStage.FIRST_VIBRATION_FIRED,
            DirectTouchHoldLogic.evaluateStageAt(1600L, false, custom)
        )
        assertEquals(
            HoldStage.SECOND_VIBRATION_FIRED,
            DirectTouchHoldLogic.evaluateStageAt(3000L, false, custom)
        )
    }

    @Test
    fun recordedPath_preservesDistanceSpeedAndDetectsDrag() {
        // Quick swipe up (bottom -> top)
        val swipePoints = listOf(
            HoldPoint(540f, 1600f, 0L),
            HoldPoint(540f, 1100f, 120L),
            HoldPoint(540f, 600f, 220L)
        )
        val swipeSpec = DirectTouchPathPlanner.buildRecordedGesture(
            rawPoints = swipePoints,
            tapSlopPx = 24f,
            firstHoldMs = 2000L,
            dragHoldThresholdMs = 500L
        )
        assertFalse(swipeSpec.isTap)
        assertFalse(swipeSpec.isDrag)
        assertEquals(DirectSwipeDirection.UP, swipeSpec.direction)
        assertEquals(220L, swipeSpec.durationMs)
        assertEquals(1600f, swipeSpec.points.first().y, 0.1f)
        assertEquals(600f, swipeSpec.points.last().y, 0.1f)

        // Hold on an icon for 700ms then drag right
        val dragPoints = listOf(
            HoldPoint(200f, 800f, 0L),
            HoldPoint(205f, 802f, 650L),
            HoldPoint(450f, 810f, 900L),
            HoldPoint(700f, 820f, 1150L)
        )
        val dragSpec = DirectTouchPathPlanner.buildRecordedGesture(
            rawPoints = dragPoints,
            tapSlopPx = 24f,
            firstHoldMs = 2000L,
            dragHoldThresholdMs = 500L
        )
        assertTrue(dragSpec.isDrag)
        assertEquals(DirectSwipeDirection.RIGHT, dragSpec.direction)
        assertEquals(900L, dragSpec.holdBeforeDragMs)
        assertEquals(250L, dragSpec.dragDurationMs)
        assertEquals(1150L, dragSpec.durationMs)
    }

    @Test
    fun directionalSwipes_matchRealHumanDirections() {
        val up = DirectTouchPathPlanner.buildDirectionalSwipe(1080f, 2400f, DirectSwipeDirection.UP)
        assertTrue(up.points.last().y < up.points.first().y)
        // Starts above bottom gesture bar so launcher opens app list instead of Home
        assertTrue(up.points.first().y in 1900f..2150f)
        assertTrue(up.points.last().y <= 500f)

        val down = DirectTouchPathPlanner.buildDirectionalSwipe(1080f, 2400f, DirectSwipeDirection.DOWN)
        assertTrue(down.points.last().y > down.points.first().y)
        // Starts near top edge so notification shade / quick settings pulls down
        assertTrue(down.points.first().y <= 150f)
        assertTrue(down.points.last().y >= 1700f)

        val left = DirectTouchPathPlanner.buildDirectionalSwipe(1080f, 2400f, DirectSwipeDirection.LEFT)
        assertTrue(left.points.last().x < left.points.first().x)

        val right = DirectTouchPathPlanner.buildDirectionalSwipe(1080f, 2400f, DirectSwipeDirection.RIGHT)
        assertTrue(right.points.last().x > right.points.first().x)
    }

    @Test
    fun selectBestNodeIndex_prefersSmallestContainingInteractiveNode() {
        val candidates = listOf(
            NodeBoundsCandidate(0, 0, 1080, 2400, isInteractive = false),
            NodeBoundsCandidate(100, 200, 400, 400, isInteractive = true),
            NodeBoundsCandidate(100, 200, 900, 900, isInteractive = false)
        )
        assertEquals(1, DirectTouchPathPlanner.selectBestNodeIndex(candidates, 250f, 300f))
        assertEquals(2, DirectTouchPathPlanner.selectBestNodeIndex(candidates, 700f, 700f))
    }

    @Test
    fun defaultBindings_haveDirectPageSwipesAndSeparateAccessibilitySwipes() {
        val defaults = DefaultBindings.gestures()
        assertEquals(
            BuiltInAction.DIRECT_SWIPE_DOWN.id,
            defaults[GestureType.SWIPE_UP_DOWN.id]?.actionId
        )
        assertEquals(
            BuiltInAction.DIRECT_SWIPE_UP.id,
            defaults[GestureType.SWIPE_DOWN_UP.id]?.actionId
        )
        assertEquals(
            BuiltInAction.DIRECT_SWIPE_RIGHT.id,
            defaults[GestureType.SWIPE_LEFT_RIGHT.id]?.actionId
        )
        assertEquals(
            BuiltInAction.DIRECT_SWIPE_LEFT.id,
            defaults[GestureType.SWIPE_RIGHT_LEFT.id]?.actionId
        )
        assertEquals(
            BuiltInAction.SCROLL_UP.id,
            defaults[GestureType.SWIPE_UP.id]?.actionId
        )
        assertEquals(
            BuiltInAction.SCROLL_DOWN.id,
            defaults[GestureType.SWIPE_DOWN.id]?.actionId
        )
        assertTrue(BuiltInAction.entries.contains(BuiltInAction.DIRECT_SWIPE_UP))
        assertTrue(BuiltInAction.entries.contains(BuiltInAction.DIRECT_SWIPE_DOWN))
        assertTrue(BuiltInAction.entries.contains(BuiltInAction.DIRECT_SWIPE_LEFT))
        assertTrue(BuiltInAction.entries.contains(BuiltInAction.DIRECT_SWIPE_RIGHT))
        assertTrue(BuiltInAction.entries.contains(BuiltInAction.TOGGLE_DIRECT_MODE))
        assertTrue(DefaultBindings.voiceCommands().any { it.actionId == BuiltInAction.TOGGLE_DIRECT_MODE.id })
    }
}
