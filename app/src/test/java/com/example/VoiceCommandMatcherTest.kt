package com.example

import com.example.core.VoiceCommandManager
import com.example.data.model.BuiltInAction
import com.example.data.model.GestureType
import com.example.data.model.VoiceCommandBinding
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Verifies Telugu/English custom voice command normalization and matching priority.
 */
class VoiceCommandMatcherTest {

    private val commands = listOf(
        VoiceCommandBinding(
            id = "vc_home_te",
            phrase = "ఇంటికి వెళ్ళు",
            actionId = BuiltInAction.GO_HOME.id,
            targetLabel = BuiltInAction.GO_HOME.displayName
        ),
        VoiceCommandBinding(
            id = "vc_torch_te",
            phrase = "టార్చ్ ఆన్",
            actionId = BuiltInAction.TOGGLE_TORCH.id,
            targetLabel = BuiltInAction.TOGGLE_TORCH.displayName
        ),
        VoiceCommandBinding(
            id = "vc_torch_long_te",
            phrase = "టార్చ్ ఆన్ చేయి",
            actionId = BuiltInAction.TOGGLE_TORCH.id,
            targetLabel = "Flashlight On"
        ),
        VoiceCommandBinding(
            id = "vc_yt_te",
            phrase = "యూట్యూబ్ తెరువు",
            actionId = BuiltInAction.OPEN_APP.id,
            targetValue = "com.google.android.youtube",
            targetLabel = "Open App: YouTube"
        ),
        VoiceCommandBinding(
            id = "vc_gesture_en",
            phrase = "scroll down please",
            actionId = "run_gesture",
            targetValue = GestureType.SWIPE_DOWN.id,
            targetLabel = "Gesture: Swipe Down",
            isGesture = true
        )
    )

    @Test
    fun normalizePhrase_stripsPunctuationAndZeroWidthJoiners() {
        assertEquals("ఇంటికి వెళ్ళు", VoiceCommandManager.normalizePhrase("  ఇంటికి\u200C వెళ్ళు!  "))
        assertEquals("టార్చ్ ఆన్", VoiceCommandManager.normalizePhrase("టార్చ్\u200D ఆన్."))
        assertEquals("open home", VoiceCommandManager.normalizePhrase("Open, Home?!"))
    }

    @Test
    fun findBestMatch_matchesExactTeluguPhrases() {
        val m = VoiceCommandManager.findBestMatch(listOf("ఇంటికి వెళ్ళు"), commands)
        assertNotNull(m)
        assertEquals("vc_home_te", m?.id)
    }

    @Test
    fun findBestMatch_stripsWakeWordAndHandlesPunctuation() {
        val m = VoiceCommandManager.findBestMatch(listOf("reader, ఇంటికి వెళ్ళు!"), commands, wakeWord = "reader")
        assertNotNull(m)
        assertEquals("vc_home_te", m?.id)
    }

    @Test
    fun findBestMatch_prefersLongestSavedPhrase() {
        val m = VoiceCommandManager.findBestMatch(listOf("టార్చ్ ఆన్ చేయి"), commands)
        assertEquals("vc_torch_long_te", m?.id)

        val shortM = VoiceCommandManager.findBestMatch(listOf("టార్చ్ ఆన్"), commands)
        assertEquals("vc_torch_te", shortM?.id)
    }

    @Test
    fun findBestMatch_checksSecondaryRecognitionCandidates() {
        val m = VoiceCommandManager.findBestMatch(
            heardCandidates = listOf("youtube open", "యూట్యూబ్ తెరువు"),
            commands = commands
        )
        assertEquals("vc_yt_te", m?.id)
    }

    @Test
    fun findBestMatch_matchesGestureBindingAndReturnsNullWhenUnknown() {
        val g = VoiceCommandManager.findBestMatch(listOf("please scroll down please"), commands)
        assertEquals("vc_gesture_en", g?.id)
        assertEquals(true, g?.isGesture)

        val none = VoiceCommandManager.findBestMatch(listOf("సంబంధం లేని మాట"), commands)
        assertNull(none)
    }
}
