package com.example.extensions

import com.example.data.model.CustomExtension
import com.example.data.model.ExtensionApiKeys
import com.example.data.model.GestureType
import com.example.data.model.RoutineStep
import com.example.data.model.StepKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtensionBuilderEngineTest {

    @Test
    fun impossibleRequest_explainsHonestlyAndOffersNearestRealAlternative() {
        val start = ExtensionBuilderEngine.startNew()
        val reply = ExtensionBuilderEngine.processUserMessage(
            draft = start,
            rawInput = "Hack wifi password automatically",
            apiKeys = ExtensionApiKeys()
        )
        assertEquals(BuilderStage.ASK_HONEST_ALTERNATIVE, reply.draft.stage)
        assertTrue(reply.speakText.contains("cannot", ignoreCase = true))
        assertTrue(reply.draft.pendingAlternativeSteps.isNotEmpty())

        val accepted = ExtensionBuilderEngine.processUserMessage(
            draft = reply.draft,
            rawInput = "Yes, build nearest way",
            apiKeys = ExtensionApiKeys()
        )
        assertEquals(BuilderStage.ASK_MORE_STEPS, accepted.draft.stage)
        assertEquals(StepKind.OPEN_APP.id, accepted.draft.steps.first().kindId)
    }

    @Test
    fun teluguGoal_parsesTimeAndBatteryAndFlashlight() {
        val start = ExtensionBuilderEngine.startNew()
        val reply = ExtensionBuilderEngine.processUserMessage(
            draft = start,
            rawInput = "సమయం మరియు బ్యాటరీ చెప్పి టార్చ్ ఆన్ చేయి",
            apiKeys = ExtensionApiKeys()
        )
        val kinds = reply.draft.steps.map { it.kindId }
        assertTrue(kinds.contains(StepKind.CURRENT_TIME.id))
        assertTrue(kinds.contains(StepKind.BATTERY_LEVEL.id))
        assertTrue(kinds.contains(StepKind.TOGGLE_TORCH.id))
    }

    @Test
    fun missingApiKey_isHonestForYouTubeAndGemini() {
        val start = ExtensionBuilderEngine.startNew()
        val ytReply = ExtensionBuilderEngine.processUserMessage(
            draft = start,
            rawInput = "Search YouTube for classical music",
            apiKeys = ExtensionApiKeys()
        )
        assertTrue(ytReply.speakText.contains("YouTube API key", ignoreCase = true))
        assertEquals(StepKind.YOUTUBE_SEARCH.id, ytReply.draft.steps.first().kindId)

        val gemReply = ExtensionBuilderEngine.processUserMessage(
            draft = ExtensionBuilderEngine.startNew(),
            rawInput = "Ask Gemini for today weather tip",
            apiKeys = ExtensionApiKeys()
        )
        assertTrue(gemReply.speakText.contains("Gemini API key", ignoreCase = true))
        assertEquals(StepKind.GEMINI_ASK.id, gemReply.draft.steps.first().kindId)
    }

    @Test
    fun clarificationFlow_asksOneQuestionThenAssignsNameAndVoiceAndGesture() {
        val s0 = ExtensionBuilderEngine.startNew()
        val s1 = ExtensionBuilderEngine.processUserMessage(s0, "Search web", ExtensionApiKeys())
        assertEquals(BuilderStage.ASK_CLARIFICATION, s1.draft.stage)
        assertEquals(StepKind.WEB_SEARCH, s1.draft.pendingStepKind)

        val s2 = ExtensionBuilderEngine.processUserMessage(s1.draft, "Hyderabad weather", ExtensionApiKeys())
        assertEquals(1, s2.draft.steps.size)
        assertEquals("Hyderabad weather", s2.draft.steps.first().displayValue)

        val s3 = ExtensionBuilderEngine.processUserMessage(s2.draft, "Name & finish", ExtensionApiKeys())
        assertEquals(BuilderStage.ASK_NAME, s3.draft.stage)

        val s4 = ExtensionBuilderEngine.processUserMessage(s3.draft, "Weather Helper", ExtensionApiKeys())
        assertEquals("Weather Helper", s4.draft.name)
        assertEquals(BuilderStage.ASK_TRIGGER, s4.draft.stage)

        val s5 = ExtensionBuilderEngine.processUserMessage(s4.draft, "Voice phrase", ExtensionApiKeys())
        assertEquals(BuilderStage.ASK_VOICE_PHRASE, s5.draft.stage)

        val s6 = ExtensionBuilderEngine.processUserMessage(s5.draft, "వాతావరణం చెప్పు", ExtensionApiKeys())
        assertEquals("వాతావరణం చెప్పు", s6.draft.assignedVoicePhrase)

        val s7 = ExtensionBuilderEngine.processUserMessage(s6.draft, "Assign gesture too", ExtensionApiKeys())
        assertEquals(BuilderStage.ASK_GESTURE, s7.draft.stage)

        val s8 = ExtensionBuilderEngine.processUserMessage(s7.draft, GestureType.L_SHAPE.displayName, ExtensionApiKeys())
        assertEquals(GestureType.L_SHAPE.id, s8.draft.assignedGestureId)

        val tested = ExtensionBuilderEngine.markTested(s8.draft)
        assertTrue(tested.draft.testedAtMs > 0L)
        assertEquals(BuilderStage.READY_TO_SAVE, tested.draft.stage)
    }

    @Test
    fun editExisting_canRemoveLastStepAndClearTestedFlag() {
        val existing = CustomExtension(
            id = "ext_1",
            name = "Morning",
            originalGoal = "Morning check",
            steps = listOf(
                RoutineStep("s1", StepKind.CURRENT_TIME.id),
                RoutineStep("s2", StepKind.BATTERY_LEVEL.id)
            ),
            testedAtMs = 12345L
        )
        val draft = ExtensionBuilderEngine.startEditing(existing)
        assertEquals("ext_1", draft.editingId)
        assertEquals(2, draft.steps.size)

        val removed = ExtensionBuilderEngine.processUserMessage(draft, "Remove last step", ExtensionApiKeys())
        assertEquals(1, removed.draft.steps.size)
        assertEquals(0L, removed.draft.testedAtMs)
        assertFalse(removed.speakText.contains("code", ignoreCase = true))
    }
}
