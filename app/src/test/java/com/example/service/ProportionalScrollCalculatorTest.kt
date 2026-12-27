package com.example.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProportionalScrollCalculatorTest {

    @Test
    fun slowShortDragMovesProportionallyWithoutMomentum() {
        val motion = ScrollMotionSample(deltaYPx = -120f, durationMs = 450L)
        val plan = ProportionalScrollCalculator.planStroke(
            safeTop = 200f,
            safeBottom = 1800f,
            forward = true,
            motion = motion
        )

        assertFalse("Slow drag should not trigger momentum fling", plan.usedMomentum)
        assertEquals(120f, plan.expectedTravelPx, 1f)
        assertTrue("Forward scroll must drag UP (endY < startY)", plan.endY < plan.startY)
        assertTrue("Slow drag should keep a calm duration", plan.durationMs in 180L..700L)
    }

    @Test
    fun fastFlickAddsMomentumAndMovesFartherAndFaster() {
        val slow = ProportionalScrollCalculator.planStroke(
            safeTop = 200f,
            safeBottom = 1800f,
            forward = true,
            motion = ScrollMotionSample(deltaYPx = -300f, durationMs = 600L)
        )
        val fast = ProportionalScrollCalculator.planStroke(
            safeTop = 200f,
            safeBottom = 1800f,
            forward = true,
            motion = ScrollMotionSample(deltaYPx = -300f, durationMs = 150L)
        )

        assertFalse(slow.usedMomentum)
        assertTrue("Fast flick should trigger momentum", fast.usedMomentum)
        assertTrue("Fast flick should travel farther than slow drag of same raw distance", fast.expectedTravelPx > slow.expectedTravelPx)
        assertTrue("Fast flick should finish in a shorter stroke duration", fast.durationMs < slow.durationMs)
    }

    @Test
    fun backwardScrollDragsDown() {
        val plan = ProportionalScrollCalculator.planStroke(
            safeTop = 200f,
            safeBottom = 1800f,
            forward = false,
            motion = ScrollMotionSample(deltaYPx = 200f, durationMs = 400L)
        )

        assertTrue("Backward scroll must drag DOWN (endY > startY)", plan.endY > plan.startY)
        assertEquals(200f, plan.expectedTravelPx, 1f)
    }

    @Test
    fun nullMotionUsesGentleStepNeverFullPageJump() {
        val safeTop = 200f
        val safeBottom = 1800f
        val span = safeBottom - safeTop
        val plan = ProportionalScrollCalculator.planStroke(
            safeTop = safeTop,
            safeBottom = safeBottom,
            forward = true,
            motion = null
        )

        assertFalse(plan.usedMomentum)
        assertTrue("Fallback step must be <= 30% of safe span", plan.expectedTravelPx <= span * 0.30f + 1f)
    }

    @Test
    fun describePadZoneMapsCornersAndCenter() {
        assertEquals("top left", ProportionalScrollCalculator.describePadZone(0.1f, 0.1f))
        assertEquals("top right", ProportionalScrollCalculator.describePadZone(0.9f, 0.1f))
        assertEquals("center", ProportionalScrollCalculator.describePadZone(0.5f, 0.5f))
        assertEquals("bottom left", ProportionalScrollCalculator.describePadZone(0.1f, 0.9f))
        assertEquals("bottom right", ProportionalScrollCalculator.describePadZone(0.9f, 0.9f))
        assertEquals("middle left", ProportionalScrollCalculator.describePadZone(0.1f, 0.5f))
    }
}
