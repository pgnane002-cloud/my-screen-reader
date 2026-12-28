package com.example.service

/**
 * Pure Kotlin models & honest spoken formatting for scroll and direct-swipe execution.
 */
enum class ScrollMethod(val spokenName: String) {
    ACCESSIBILITY_NODE("accessibility scroll"),
    GESTURE_DRAG("finger drag"),
    DIRECT_SWIPE("direct swipe"),
    PRACTICE_PAD("practice raw touch"),
    NONE("none")
}

enum class DispatchOutcome(val spokenName: String) {
    COMPLETED("completed"),
    CANCELLED("cancelled"),
    REJECTED("cancelled"),
    TIMEOUT("cancelled"),
    UNAVAILABLE("cancelled")
}

data class DispatchResult(
    val outcome: DispatchOutcome,
    val reason: String = ""
) {
    val succeeded: Boolean get() = outcome == DispatchOutcome.COMPLETED
}

data class ScrollExecutionDiagnostic(
    val gestureName: String,
    val methodUsed: ScrollMethod,
    val fallbackMethodUsed: ScrollMethod? = null,
    val outcome: DispatchOutcome,
    val reason: String = "",
    val screenChanged: Boolean,
    val isDirectSwipe: Boolean = false,
    val directionLabel: String = "",
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun methodsSummary(): String {
        return if (fallbackMethodUsed != null) {
            "${methodUsed.spokenName}, then ${fallbackMethodUsed.spokenName}"
        } else {
            methodUsed.spokenName
        }
    }

    fun statusSummary(): String {
        return if (outcome == DispatchOutcome.COMPLETED) {
            "completed"
        } else {
            if (reason.isNotBlank()) "cancelled ($reason)" else "cancelled"
        }
    }

    fun toDiagnosticSpeech(): String {
        val changedWord = if (screenChanged) "yes" else "no"
        return "Gesture recognised: $gestureName. Method used: ${methodsSummary()}. " +
            "Status: ${statusSummary()}. Screen changed: $changedWord."
    }

    fun toShortCardDetail(): String {
        val changedWord = if (screenChanged) "Yes" else "No"
        return "Method: ${methodsSummary()} • Status: ${statusSummary()} • Screen changed: $changedWord"
    }
}

object ScrollDiagnosticFormatter {

    /**
     * Honest spoken outcome after a list scroll or direct page swipe.
     * Rules:
     * - If cancelled/rejected/timed out/unavailable -> ALWAYS say "Swipe cancelled" + reason.
     * - If screen actually changed -> say "Scrolled <direction>".
     * - If completed without screen movement -> NEVER falsely claim "Start/End of list".
     *   Report honestly that the swipe completed but the screen did not move.
     */
    fun formatScrollOutcomeSpeech(
        diagnostic: ScrollExecutionDiagnostic,
        hadScrollableNode: Boolean = true
    ): String {
        if (diagnostic.outcome != DispatchOutcome.COMPLETED && !diagnostic.screenChanged) {
            val detail = diagnostic.reason.ifBlank { "system interrupted the gesture" }
            return "Swipe cancelled. $detail"
        }
        if (diagnostic.screenChanged) {
            return if (diagnostic.directionLabel.isNotBlank()) {
                "Scrolled ${diagnostic.directionLabel}"
            } else {
                "Scrolled"
            }
        }
        return if (hadScrollableNode) {
            "Swipe completed, screen did not move"
        } else {
            "Swipe completed, no scrollable area moved on this screen"
        }
    }

    /**
     * Decides whether a fallback scroll method should automatically be tried.
     * Always tries the alternate method if the screen did not visibly change.
     */
    fun shouldTryAlternateMethod(
        screenChanged: Boolean,
        alternateAvailable: Boolean
    ): Boolean = !screenChanged && alternateAvailable
}
