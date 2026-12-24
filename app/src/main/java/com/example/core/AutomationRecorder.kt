package com.example.core

import com.example.data.model.AutomationRoutine
import com.example.data.model.RecordedTouchEvent
import com.example.data.model.TouchRecordAction
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Manages Record Mode state so AccessibilityService and the in-app Record Pad
 * can capture real touch percentages, tap/long-press/swipe, wait times, and app names.
 */
class AutomationRecorder {

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordedEvents = MutableStateFlow<List<RecordedTouchEvent>>(emptyList())
    val recordedEvents: StateFlow<List<RecordedTouchEvent>> = _recordedEvents.asStateFlow()

    private var lastEventTimestampMs: Long = 0L

    fun startRecording() {
        _recordedEvents.value = emptyList()
        lastEventTimestampMs = System.currentTimeMillis()
        _isRecording.value = true
    }

    fun recordTouch(
        action: TouchRecordAction,
        startXPercent: Float,
        startYPercent: Float,
        endXPercent: Float = startXPercent,
        endYPercent: Float = startYPercent,
        appPackage: String = "",
        appLabel: String = ""
    ) {
        if (!_isRecording.value) return
        val now = System.currentTimeMillis()
        val waitMs = (now - lastEventTimestampMs).coerceIn(250L, 10_000L)
        lastEventTimestampMs = now
        val event = RecordedTouchEvent(
            id = UUID.randomUUID().toString(),
            action = action,
            startXPercent = startXPercent.coerceIn(0f, 100f),
            startYPercent = startYPercent.coerceIn(0f, 100f),
            endXPercent = endXPercent.coerceIn(0f, 100f),
            endYPercent = endYPercent.coerceIn(0f, 100f),
            waitBeforeMs = waitMs,
            appPackage = appPackage,
            appLabel = appLabel
        )
        _recordedEvents.value = _recordedEvents.value + event
    }

    fun stopAndBuildRoutine(name: String): AutomationRoutine? {
        _isRecording.value = false
        val events = _recordedEvents.value
        if (events.isEmpty()) return null
        val routine = AutomationRoutine(
            id = "rt_${UUID.randomUUID().toString().take(8)}",
            name = name.trim().ifBlank { "My Recorded Routine" },
            isRecorded = true,
            recordedTouches = events
        )
        _recordedEvents.value = emptyList()
        return routine
    }

    fun cancel() {
        _isRecording.value = false
        _recordedEvents.value = emptyList()
    }
}
