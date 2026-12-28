package com.example.data.model

import com.squareup.moshi.JsonClass

enum class SpeechLanguage(val code: String, val displayName: String) {
    ENGLISH("en", "English"),
    TELUGU("te", "Telugu (తెలుగు)");

    companion object {
        fun fromCode(code: String): SpeechLanguage =
            entries.find { it.code == code } ?: ENGLISH
    }
}

@JsonClass(generateAdapter = true)
data class SpeechSettings(
    val languageCode: String = SpeechLanguage.ENGLISH.code,
    val speechRate: Float = 1.0f,
    val speechPitch: Float = 1.0f,
    val hapticEnabled: Boolean = true,
    val soundFeedbackEnabled: Boolean = true,
    val motionGesturesEnabled: Boolean = true,
    val exploreByTouchEnabled: Boolean = true,
    val wakeWord: String = "reader",
    val forceHighContrastDark: Boolean = true,
    val obstacleSensitivity: Float = 0.65f,
    val ttsEnginePackage: String = "",
    val ttsVoiceName: String = "",
    val gestureSensitivityId: String = GestureSensitivity.NORMAL.id,
    val guidedSetupCompleted: Boolean = false
)

@JsonClass(generateAdapter = true)
data class UserProfileBackup(
    val version: Int = 2,
    val exportedAtMs: Long = System.currentTimeMillis(),
    val speechSettings: SpeechSettings = SpeechSettings(),
    val soundFeedbackSettings: SoundFeedbackSettings = SoundFeedbackSettings(),
    val focusSettings: FocusSettings = FocusSettings(),
    val verbositySettings: VerbositySettings = VerbositySettings(),
    val directTouchSettings: DirectTouchSettings = DirectTouchSettings(),
    val gestureBindings: List<GestureBinding> = emptyList(),
    val voiceCommands: List<VoiceCommandBinding> = emptyList(),
    val routines: List<AutomationRoutine> = emptyList(),
    val extensions: List<CustomExtension> = emptyList()
)

data class InstalledAppItem(
    val label: String,
    val packageName: String
)

data class ContactPersonItem(
    val name: String,
    val phoneNumber: String
)
