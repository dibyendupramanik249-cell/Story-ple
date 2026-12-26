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

    @Test
    fun scenePlanPromptRequestsStructuredStateAndPronounFreePlan() {
        val prompt = StoryCoherenceGuard.buildScenePlanPrompt(
            userPrompt = "  she told her she lost it  ",
            previousWorldState = "LOCATION: Harbor pier",
            bible = StoryBible(characters = "Maya, Leo"),
        )
        assertTrue(prompt.contains("CHARACTERS:"))
        assertTrue(prompt.contains("LOCATION:"))
        assertTrue(prompt.contains("OBJECTS:"))
        assertTrue(prompt.contains("PLAN:"))
        assertTrue(prompt.contains("Previous World State:"))
        assertTrue(prompt.contains("Idea: she told her she lost it"))
    }

    @Test
    fun extractWorldStateAndResolvePlanParseStructuredCard() {
        val card = """
            CHARACTERS: Maya (lantern maker), Leo (guard)
            LOCATION: Clocktower dock at dusk
            OBJECTS: Brass key held by Maya
            PLAN: Maya hands the brass key to Leo beside the wooden dock. Leo locks the iron gate.
        """.trimIndent()
        val worldState = StoryCoherenceGuard.extractWorldState(card)
        assertTrue(worldState.contains("CHARACTERS: Maya (lantern maker), Leo (guard)"))
        assertTrue(worldState.contains("LOCATION: Clocktower dock at dusk"))
        assertTrue(worldState.contains("OBJECTS: Brass key held by Maya"))

        assertEquals(
            "Maya hands the brass key to Leo beside the wooden dock. Leo locks the iron gate.",
            StoryCoherenceGuard.resolveScenePlan(card, "fallback"),
        )
    }

    @Test
    fun resolveScenePlanFallsBackWhenBlankOrShort() {
        val idea = "Maya gave Leo the brass key."
        assertEquals(idea, StoryCoherenceGuard.resolveScenePlan("", idea))
        assertEquals(idea, StoryCoherenceGuard.resolveScenePlan("   ", idea))
        assertEquals(idea, StoryCoherenceGuard.resolveScenePlan("Maya Leo.", idea))

        val plan = "Characters: Maya, Leo.\nMaya handed the brass key to Leo at the dock."
        assertEquals(plan, StoryCoherenceGuard.resolveScenePlan(plan, idea))
    }

    @Test
    fun constraintFooterPinsExplicitRulesRegisterAndCustomInstructions() {
        val prompt = StoryCoherenceGuard.buildGroundedPass2Prompt(
            resolvedPlan = "Maya opens the wooden box inside the shop.",
            originalUserPrompt = "Maya opens the box without magic, ending with silence.",
            bible = StoryBible(characters = "Maya, Leo"),
            worldState = "LOCATION: Quiet clock shop",
            previousEnglishStory = "",
            isContinuation = false,
            ctxSize = 1024,
            register = com.example.engine.StoryRegister.SIMPLE,
            isTranslationMode = false,
            customInstructions = "Keep every paragraph to two short sentences.",
        )
        assertTrue(prompt.contains("World State (do not contradict):"))
        assertTrue(prompt.contains("RULES TO OBEY:"))
        assertTrue(prompt.contains("Maya, Leo"))
        assertTrue(prompt.contains("without magic"))
        assertTrue(prompt.contains("System rule: Keep every paragraph to two short sentences."))
        assertTrue(prompt.contains("Register: Simple"))
    }

    @Test
    fun stripLeakedScaffoldHeadersRemovesPlannerPrefixes() {
        val leaked = """
            CHARACTERS: Maya, Leo
            LOCATION: Pier
            OBJECTS: Brass key
            PLAN: Maya walks to Leo.

            Maya walked down the wet stone pier toward Leo.
        """.trimIndent()
        assertEquals(
            "Maya walked down the wet stone pier toward Leo.",
            StoryCoherenceGuard.stripLeakedScaffoldHeaders(leaked),
        )
    }

    @Test
    fun trimToLastCompleteSentenceHandlesCutoffAndCompleteEndings() {
        assertEquals(
            "Maya opened the door. Cold air rushed inside.",
            StoryCoherenceGuard.trimToLastCompleteSentence(
                "Maya opened the door. Cold air rushed inside. Then Maya saw the",
            ),
        )
        assertEquals(
            "\"Watch out!\"",
            StoryCoherenceGuard.trimToLastCompleteSentence("\"Watch out!\""),
        )
        assertEquals(
            "Maya ran?",
            StoryCoherenceGuard.trimToLastCompleteSentence("Maya ran?   "),
        )
        assertEquals(
            "Fragment with no ending",
            StoryCoherenceGuard.trimToLastCompleteSentence("Fragment with no ending"),
        )
        assertEquals("", StoryCoherenceGuard.trimToLastCompleteSentence("   "))
    }

    @Test
    fun stripReasoningTagsRemovesCompleteAndUnclosedThinkBlocks() {
        val withComplete = """
            <think>
            Identify characters: Maya and Leo.
            Replace pronouns carefully.
            </think>
            CHARACTERS: Maya, Leo
            LOCATION: Pier
        """.trimIndent()
        assertEquals(
            "CHARACTERS: Maya, Leo\nLOCATION: Pier",
            StoryCoherenceGuard.stripReasoningTags(withComplete),
        )

        val withUnclosed = "Maya opened the gate. <think>Wait, she should not"
        assertEquals(
            "Maya opened the gate. ",
            StoryCoherenceGuard.stripReasoningTags(withUnclosed),
        )

        val onlyUnclosed = "<think>Thinking forever without closing"
        assertEquals("", StoryCoherenceGuard.stripReasoningTags(onlyUnclosed))

        val withMultiple = "<THINK>first</THINK>Maya ran. <think>second</think>Leo followed."
        assertEquals(
            "Maya ran. Leo followed.",
            StoryCoherenceGuard.stripReasoningTags(withMultiple),
        )

        val plain = "Maya lifted the brass lantern."
        assertEquals(plain, StoryCoherenceGuard.stripReasoningTags(plain))

        val orphanClose = "Quick mental plan here.\n</think>\n\nMaya opened the harbor gate."
        assertEquals(
            "Maya opened the harbor gate.",
            StoryCoherenceGuard.stripReasoningTags(orphanClose),
        )

        assertTrue(StoryCoherenceGuard.isInsideUnclosedThink("<think>Still reasoning..."))
        assertFalse(StoryCoherenceGuard.isInsideUnclosedThink("<think>Done.</think>Story here."))
        assertFalse(StoryCoherenceGuard.isInsideUnclosedThink("Plain story with no tags."))
    }
}
