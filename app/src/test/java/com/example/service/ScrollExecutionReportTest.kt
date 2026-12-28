package com.example.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScrollExecutionReportTest {

    @Test
    fun completedAndChanged_speaksScrolled() {
        val diag = ScrollExecutionDiagnostic(
            gestureName = "Swipe Down (Scroll Down)",
            methodUsed = ScrollMethod.ACCESSIBILITY_NODE,
            outcome = DispatchOutcome.COMPLETED,
            screenChanged = true,
            directionLabel = "down"
        )
        assertEquals("Scrolled down", ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(diag))
        val speech = diag.toDiagnosticSpeech()
        assertTrue(speech.contains("Gesture recognised: Swipe Down (Scroll Down)"))
        assertTrue(speech.contains("Method used: accessibility scroll"))
        assertTrue(speech.contains("Status: completed"))
        assertTrue(speech.contains("Screen changed: yes"))
    }

    @Test
    fun cancelled_alwaysSpeaksCancelledAndReason_neverStartOrEndOfList() {
        val diag = ScrollExecutionDiagnostic(
            gestureName = "Swipe Up (Scroll Up)",
            methodUsed = ScrollMethod.GESTURE_DRAG,
            outcome = DispatchOutcome.CANCELLED,
            reason = "interrupted by touch or system",
            screenChanged = false,
            directionLabel = "up"
        )
        val msg = ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(diag)
        assertTrue(msg.startsWith("Swipe cancelled"))
        assertTrue(msg.contains("interrupted by touch or system"))
        assertFalse(msg.lowercase().contains("end of list"))
        assertFalse(msg.lowercase().contains("start of list"))
    }

    @Test
    fun completedWithoutScreenChange_neverClaimsStartOrEndOfList() {
        val diag = ScrollExecutionDiagnostic(
            gestureName = "Swipe Down (Scroll Down)",
            methodUsed = ScrollMethod.GESTURE_DRAG,
            fallbackMethodUsed = ScrollMethod.ACCESSIBILITY_NODE,
            outcome = DispatchOutcome.COMPLETED,
            screenChanged = false,
            directionLabel = "down"
        )
        val msg = ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(diag, hadScrollableNode = true)
        assertEquals("Swipe completed, screen did not move", msg)
        assertFalse(msg.lowercase().contains("end of list"))
        assertFalse(msg.lowercase().contains("start of list"))

        val noNodeMsg = ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(diag, hadScrollableNode = false)
        assertEquals("Swipe completed, no scrollable area moved on this screen", noNodeMsg)

        val speech = diag.toDiagnosticSpeech()
        assertTrue(speech.contains("finger drag, then accessibility scroll"))
        assertTrue(speech.contains("Screen changed: no"))
    }

    @Test
    fun shouldTryAlternateMethod_onlyWhenScreenDidNotChangeAndAlternateExists() {
        assertTrue(ScrollDiagnosticFormatter.shouldTryAlternateMethod(screenChanged = false, alternateAvailable = true))
        assertFalse(ScrollDiagnosticFormatter.shouldTryAlternateMethod(screenChanged = true, alternateAvailable = true))
        assertFalse(ScrollDiagnosticFormatter.shouldTryAlternateMethod(screenChanged = false, alternateAvailable = false))
    }

    @Test
    fun rejectedAndTimeout_reportCancelledWithReason() {
        val rejected = ScrollExecutionDiagnostic(
            gestureName = "Direct Swipe Left",
            methodUsed = ScrollMethod.DIRECT_SWIPE,
            outcome = DispatchOutcome.REJECTED,
            reason = "system rejected gesture dispatch",
            screenChanged = false,
            isDirectSwipe = true,
            directionLabel = "left"
        )
        assertTrue(ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(rejected).startsWith("Swipe cancelled"))
        assertTrue(rejected.toDiagnosticSpeech().contains("cancelled (system rejected gesture dispatch)"))

        val timeout = ScrollExecutionDiagnostic(
            gestureName = "Direct Swipe Right",
            methodUsed = ScrollMethod.DIRECT_SWIPE,
            outcome = DispatchOutcome.TIMEOUT,
            reason = "system did not confirm gesture completion",
            screenChanged = false,
            isDirectSwipe = true,
            directionLabel = "right"
        )
        assertTrue(ScrollDiagnosticFormatter.formatScrollOutcomeSpeech(timeout).startsWith("Swipe cancelled"))
    }
}
