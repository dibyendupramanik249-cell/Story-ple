package com.example

import com.example.engine.StoryBible
import com.example.engine.StoryCoherenceGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StoryCoherenceGuardTest {

    @Test
    fun cleanStoryDoesNotTriggerLoopGuard() {
        val story = "Maya climbed the narrow spiral stairs of the old clocktower. " +
            "Wind rattled the leaded glass above her shoulders. " +
            "She raised the brass lantern and spotted Leo waiting by the arch."
        val result = StoryCoherenceGuard.checkForLoop(story)
        assertFalse(result.isLooping)
    }

    @Test
    fun repeatedSentenceIsDetectedAndTrimmedCleanly() {
        val story = "Maya opened the wooden door beneath the clocktower stairs. " +
            "Cold air poured across the stone floor. " +
            "Maya opened the wooden door beneath the clocktower stairs."
        val result = StoryCoherenceGuard.checkForLoop(story)
        assertTrue(result.isLooping)
        assertEquals(
            "Maya opened the wooden door beneath the clocktower stairs. Cold air poured across the stone floor.",
            result.trimmedText,
        )
    }

    @Test
    fun immediatePhraseLoopIsDetected() {
        val story = "The lantern flared brightly across the dark harbor wall and the dark harbor wall."
        val result = StoryCoherenceGuard.checkForLoop(story)
        assertTrue(result.isLooping)
        assertFalse(result.trimmedText.endsWith("and the dark harbor wall."))
    }

    @Test
    fun repeatedSixWordNgramThreeTimesTriggersGuard() {
        val story = "Mira walked down the quiet cobblestone alley toward the old pier. " +
            "She heard waves crashing down the quiet cobblestone alley at dusk. " +
            "Soon silence fell down the quiet cobblestone alley as fog rose."
        val result = StoryCoherenceGuard.checkForLoop(story)
        assertTrue(result.isLooping)
    }

    @Test
    fun storyBibleFormatsAndInjectsIntoContinuationPrompt() {
        val bible = StoryBible(
            characters = "Maya (she/her), Leo (he/him)",
            setting = "Clocktower harbor at midnight",
            keyFacts = "Silver map in Maya's coat",
        )
        val prompt = StoryCoherenceGuard.buildUserPrompt(
            prompt = "Maya opens the hidden hatch.",
            bible = bible,
            previousEnglishStory = "Rain beat against the stone quay. Maya clutched her lantern tightly.",
            isContinuation = true,
            ctxSize = 1024,
        )
        assertTrue(prompt.contains("Story Bible (keep consistent):"))
        assertTrue(prompt.contains("Maya (she/her), Leo (he/him)"))
        assertTrue(prompt.contains("Story so far:"))
        assertTrue(prompt.contains("Next beat: Maya opens the hidden hatch."))
    }

    @Test
    fun stitchContinuationRemovesDuplicateLeadingSentence() {
        val existing = "Maya stepped onto the iron bridge. Fog swallowed the river below."
        val next = "Fog swallowed the river below. A bell tolled from the far bank."
        val stitched = StoryCoherenceGuard.stitchContinuation(existing, next)
        assertEquals(
            "Maya stepped onto the iron bridge. Fog swallowed the river below.\n\nA bell tolled from the far bank.",
            stitched,
        )
    }
}
