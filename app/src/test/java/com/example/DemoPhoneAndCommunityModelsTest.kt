package com.example.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoPhoneAndCommunityModelsTest {

    @Test
    fun demoPhoneBuildsRoutineStepsAndDetectsSingleAction() {
        val single = listOf(
            DemoActionRecord("1", "Torch", StepKind.TOGGLE_TORCH, suggestedAction = BuiltInAction.TOGGLE_TORCH)
        )
        assertEquals(BuiltInAction.TOGGLE_TORCH, DemoPhoneCatalog.singleBuiltInActionOrNull(single))

        val multi = listOf(
            DemoActionRecord("1", "Open Messages", StepKind.OPEN_APP, displayValue = "Messages"),
            DemoActionRecord("2", "Scroll Down", StepKind.SWIPE_DIRECTION, displayValue = "Down", suggestedAction = BuiltInAction.SCROLL_DOWN)
        )
        assertNull(DemoPhoneCatalog.singleBuiltInActionOrNull(multi))

        val steps = DemoPhoneCatalog.buildRoutineSteps(multi)
        assertEquals(2, steps.size)
        assertEquals("open_app", steps[0].kindId)
        assertEquals("Messages", steps[0].displayValue)
        assertEquals("swipe_direction", steps[1].kindId)
        assertTrue(DemoPhoneCatalog.guidedLessons.size >= 8)
    }

    @Test
    fun communityIdsAreDeterministicAndMapsExcludeId() {
        assertEquals("a_b", CommunityIds.pairId("a", "b"))
        assertEquals("a_b", CommunityIds.pairId("b", "a"))
        assertEquals(listOf("a", "b"), CommunityIds.sortedMembers("b", "a"))
        assertEquals("from_to", CommunityIds.requestId("from", "to"))
        assertEquals("blocker_blocked", CommunityIds.blockId("blocker", "blocked"))
        assertTrue(CommunityIds.isSafeDisplayName("Rama"))
        assertFalse(CommunityIds.isSafeDisplayName("   "))

        val profile = CommunityProfile(
            id = "doc_123",
            uid = "u1",
            displayName = "Rama",
            visibility = "hidden",
            bio = "Learning",
            language = "te"
        )
        val createMap = profile.toCreateMap("u1")
        assertFalse(createMap.containsKey("id"))
        assertEquals("hidden", createMap["visibility"])
        assertEquals("rama", createMap["displayNameLower"])

        val updateMap = profile.toUpdateMap()
        assertFalse(updateMap.containsKey("id"))
        assertFalse(updateMap.containsKey("uid"))
        assertFalse(updateMap.containsKey("createdAt"))
    }
}
