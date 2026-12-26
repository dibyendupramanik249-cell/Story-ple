package com.example.engine

import java.util.Locale

data class StoryBible(
    val characters: String = "",
    val setting: String = "",
    val keyFacts: String = "",
) {
    val filledCount: Int
        get() = listOf(characters, setting, keyFacts).count { it.isNotBlank() }

    val hasContent: Boolean
        get() = filledCount > 0

    fun formatForPrompt(): String {
        if (!hasContent) return ""
        return buildString {
            append("Story Bible (keep consistent):\n")
            if (characters.isNotBlank()) {
                append("- Characters: ").append(characters.trim()).append('\n')
            }
            if (setting.isNotBlank()) {
                append("- Setting: ").append(setting.trim()).append('\n')
            }
            if (keyFacts.isNotBlank()) {
                append("- Key facts/objects: ").append(keyFacts.trim()).append('\n')
            }
        }.trimEnd()
    }
}

data class LoopCheckResult(
    val isLooping: Boolean,
    val trimmedText: String = "",
    val reason: String = "",
)

object StoryCoherenceGuard {
    private val WORD_REGEX = Regex("[\\p{L}\\p{N}']+")
    private val SENTENCE_SPLIT_REGEX = Regex("(?<=[.!?\\n])\\s+")
    private val THINK_BLOCK_REGEX = Regex(
        pattern = "<think>.*?</think>",
        options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )
    private val UNCLOSED_THINK_REGEX = Regex(
        pattern = "<think>.*",
        options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    private val ORPHAN_CLOSE_THINK_REGEX = Regex(
        pattern = ".*</think>",
        options = setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE),
    )

    /**
     * Strips complete `<think>...</think>` reasoning blocks, drops any orphan
     * prefix before a stray `</think>`, and drops any trailing unclosed `<think>...`
     * block if generation was cut off mid-thought.
     */
    fun stripReasoningTags(text: String): String {
        val hasOpen = text.contains("<think", ignoreCase = true)
        val hasClose = text.contains("</think>", ignoreCase = true)
        if (!hasOpen && !hasClose) return text
        var result = THINK_BLOCK_REGEX.replace(text, "")
        if (result.contains("</think>", ignoreCase = true)) {
            result = ORPHAN_CLOSE_THINK_REGEX.replace(result, "")
        }
        result = UNCLOSED_THINK_REGEX.replace(result, "")
        return result.trimStart()
    }

    /**
     * Returns true while a model has emitted an opening `<think>` tag that has
     * not yet been closed with `</think>`.
     */
    fun isInsideUnclosedThink(text: String): Boolean {
        if (!text.contains("<think", ignoreCase = true)) return false
        val withoutClosed = THINK_BLOCK_REGEX.replace(text, "")
        return withoutClosed.contains("<think", ignoreCase = true)
    }

    /**
     * Detects exact/near-exact repeated sentences, immediate phrase loops,
     * and stuck 6-word n-gram cycling during story streaming.
     * When looping is detected, returns the text trimmed cleanly before the loop.
     */
    fun checkForLoop(rawText: String): LoopCheckResult {
        if (rawText.length < 48) return LoopCheckResult(isLooping = false)

        // 1. Check completed/trailing sentences for exact normalized repeats (>= 5 words)
        val sentenceSpans = findSentenceSpans(rawText)
        val seenSentences = mutableMapOf<String, Int>()
        for (span in sentenceSpans) {
            val normalized = normalizeWords(rawText.substring(span.start, span.end))
            if (normalized.size >= 5) {
                val key = normalized.joinToString(" ")
                if (seenSentences.containsKey(key)) {
                    val trimmed = trimToCleanBoundary(rawText, span.start)
                    if (trimmed.isNotEmpty()) {
                        return LoopCheckResult(
                            isLooping = true,
                            trimmedText = trimmed,
                            reason = "Repeated sentence detected",
                        )
                    }
                } else {
                    seenSentences[key] = span.start
                }
            }
        }

        // 2. Tokenize words with original char offsets for phrase/n-gram loop detection
        val wordMatches = WORD_REGEX.findAll(rawText).toList()
        if (wordMatches.size >= 10) {
            val words = wordMatches.map { it.value.lowercase(Locale.US) }

            // 2a. Trailing repeated phrase (4..12 words), contiguous or separated by 1 connector word
            val maxPhraseLen = minOf(12, (words.size - 1) / 2)
            for (gap in 0..1) {
                for (len in maxPhraseLen downTo 4) {
                    val secondStart = words.size - len
                    val firstStart = secondStart - len - gap
                    if (firstStart < 0) continue
                    var allEqual = true
                    for (i in 0 until len) {
                        if (words[firstStart + i] != words[secondStart + i]) {
                            allEqual = false
                            break
                        }
                    }
                    if (allEqual) {
                        val cutWordIdx = if (gap == 1) secondStart - 1 else secondStart
                        val cutChar = wordMatches[cutWordIdx].range.first
                        val trimmed = trimToCleanBoundary(rawText, cutChar)
                        return LoopCheckResult(
                            isLooping = true,
                            trimmedText = trimmed.ifEmpty { rawText.substring(0, cutChar).trimEnd() },
                            reason = "Repeated phrase loop detected",
                        )
                    }
                }
            }

            // 2b. Stuck 5-word n-gram appearing 3+ times anywhere in the generated text
            val ngramSize = 5
            if (words.size >= ngramSize * 3) {
                val counts = mutableMapOf<String, Int>()
                for (i in 0..(words.size - ngramSize)) {
                    val gram = words.subList(i, i + ngramSize).joinToString(" ")
                    val nextCount = (counts[gram] ?: 0) + 1
                    if (nextCount >= 3) {
                        val cutChar = wordMatches[i].range.first
                        val trimmed = trimToCleanBoundary(rawText, cutChar)
                        return LoopCheckResult(
                            isLooping = true,
                            trimmedText = trimmed.ifEmpty { rawText.substring(0, cutChar).trimEnd() },
                            reason = "Repetitive phrasing cycle detected",
                        )
                    }
                    counts[gram] = nextCount
                }
            }
        }

        return LoopCheckResult(isLooping = false)
    }

    /**
     * Builds the structured user prompt combining the pinned Story Bible,
     * optional recent English story tail (for scene-by-scene continuation),
     * and the user's current prompt or scene direction.
     */
    fun buildUserPrompt(
        prompt: String,
        bible: StoryBible,
        previousEnglishStory: String = "",
        isContinuation: Boolean = false,
        ctxSize: Int = Lfm2Constants.DEFAULT_CTX_SIZE,
    ): String {
        val bibleBlock = bible.formatForPrompt()
        val maxPrevChars = if (ctxSize >= Lfm2Constants.EXTENDED_CTX_SIZE) 3200 else 1350
        val parts = mutableListOf<String>()

        if (bibleBlock.isNotEmpty()) {
            parts.add(bibleBlock)
        }

        if (isContinuation && previousEnglishStory.isNotBlank()) {
            val tail = trimStoryTail(previousEnglishStory.trim(), maxPrevChars)
            parts.add("Story so far:\n$tail")
            val direction = prompt.trim()
            if (direction.isNotEmpty()) {
                parts.add("Continue the story from the exact moment above. Next beat: $direction. Do not repeat earlier sentences.")
            } else {
                parts.add("Continue the story seamlessly from the exact moment above with the next scene. Do not restart or repeat earlier sentences.")
            }
        } else {
            val cleanPrompt = prompt.trim()
            if (bibleBlock.isNotEmpty()) {
                parts.add("Story prompt:\n$cleanPrompt")
            } else {
                parts.add(cleanPrompt)
            }
        }

        return parts.joinToString("\n\n")
    }

    /**
     * Stitches a newly generated continuation beat onto the existing story,
     * removing any accidental duplicated leading sentence echoed from the tail.
     */
    fun stitchContinuation(existing: String, nextBeat: String): String {
        val cleanExisting = existing.trimEnd()
        var cleanNext = nextBeat.trim()
        if (cleanExisting.isEmpty()) return cleanNext
        if (cleanNext.isEmpty()) return cleanExisting

        val existingSentences = findSentenceSpans(cleanExisting)
            .map { normalizeWords(cleanExisting.substring(it.start, it.end)).joinToString(" ") }
            .filter { it.isNotBlank() }
        val lastExisting = existingSentences.lastOrNull()
        if (!lastExisting.isNullOrBlank()) {
            val nextSpans = findSentenceSpans(cleanNext)
            val firstSpan = nextSpans.firstOrNull()
            if (firstSpan != null) {
                val firstNext = normalizeWords(cleanNext.substring(firstSpan.start, firstSpan.end))
                    .joinToString(" ")
                if (firstNext.isNotBlank() && firstNext == lastExisting) {
                    cleanNext = cleanNext.substring(firstSpan.end).trimStart()
                }
            }
        }

        if (cleanNext.isEmpty()) return cleanExisting
        return "$cleanExisting\n\n$cleanNext"
    }

    /**
     * Builds the hidden Pass 1 scene-planning prompt that resolves pronouns into
     * explicit character names/roles AND extracts a compact world-state snapshot
     * (characters, location, held objects) before story generation.
     */
    fun buildScenePlanPrompt(
        userPrompt: String,
        previousWorldState: String = "",
        bible: StoryBible = StoryBible(),
    ): String = buildString {
        append("Read the idea below and output ONLY these 4 short lines (no story prose, no markdown):\n")
        append("CHARACTERS: exact names and roles\n")
        append("LOCATION: single place and time\n")
        append("OBJECTS: exact object and who holds it\n")
        append("PLAN: rewrite the idea in 2 short sentences using exact names or roles instead of pronouns like she, her, he, him, his, they, or it.")
        if (bible.hasContent) {
            append("\n\n").append(bible.formatForPrompt())
        }
        if (previousWorldState.isNotBlank()) {
            append("\n\nPrevious World State:\n").append(previousWorldState.trim())
        }
        append("\n\nIdea: ").append(userPrompt.trim())
    }

    /**
     * Extracts a compact, clean World State block (CHARACTERS, LOCATION, OBJECTS)
     * from the hidden Pass 1 output so subsequent turns keep consistent state
     * even after earlier prose slides out of the context window.
     */
    fun extractWorldState(rawPlan: String, previousWorldState: String = ""): String {
        val stateLines = mutableListOf<String>()
        rawPlan.lines().forEach { line ->
            val trimmed = line.trim().trimStart('-', '*', '•').trim()
            val upper = trimmed.uppercase(Locale.US)
            if (upper.startsWith("CHARACTERS:") ||
                upper.startsWith("LOCATION:") ||
                upper.startsWith("OBJECTS:")
            ) {
                val value = trimmed.substringAfter(':').trim()
                if (value.isNotEmpty() && !value.equals("none", ignoreCase = true)) {
                    val label = upper.substringBefore(':')
                    stateLines.add("$label: $value")
                }
            }
        }
        return if (stateLines.isNotEmpty()) {
            stateLines.take(3).joinToString("\n")
        } else {
            previousWorldState.trim()
        }
    }

    /**
     * Pulls only the clean PLAN line(s) from Pass 1 output when structured, or
     * falls back to the cleaned full plan or original user prompt if blank/short.
     */
    fun resolveScenePlan(rawPlan: String, fallbackPrompt: String): String {
        val cleanPlan = rawPlan.trim()
        val planMarker = Regex("(?im)^\\s*[-*•]?\\s*PLAN\\s*:\\s*(.+)$")
        val extractedPlan = planMarker.find(cleanPlan)?.groupValues?.getOrNull(1)?.trim()
        val candidate = when {
            !extractedPlan.isNullOrBlank() && extractedPlan.length >= 16 -> extractedPlan
            else -> cleanPlan
        }
        val wordCount = WORD_REGEX.findAll(candidate).count()
        return if (candidate.length >= 20 && wordCount >= 4) {
            candidate
        } else {
            fallbackPrompt.trim()
        }
    }

    /**
     * Builds the Pass 2 system prompt combining core coherence/coreference rules,
     * selected lexical register, optional custom user system instructions, and
     * translation safety rules when outputting a non-English language.
     */
    fun buildPass2SystemPrompt(
        isTranslationMode: Boolean,
        register: StoryRegister,
        customInstructions: String = "",
    ): String = buildString {
        val base = if (isTranslationMode) {
            Lfm2Constants.TRANSLATION_STORY_SYSTEM_PROMPT
        } else {
            Lfm2Constants.ENGLISH_STORY_SYSTEM_PROMPT
        }
        append(base)
        append("\nStyle rule: ").append(register.lexicalRule)
        val cleanCustom = customInstructions.trim()
        if (cleanCustom.isNotEmpty()) {
            append("\nCustom system instructions (MUST FOLLOW):\n").append(cleanCustom)
        }
    }

    /**
     * Builds a compact recency-pinned RULES TO OBEY footer placed at the very end
     * of the Pass 2 user prompt so small 1.2B–2B models stop dropping constraints,
     * losing character names, drifting register, or hallucinating state.
     */
    fun buildConstraintFooter(
        userPrompt: String,
        register: StoryRegister,
        isTranslationMode: Boolean,
        customInstructions: String,
        characterHint: String,
    ): String {
        val rules = mutableListOf<String>()
        if (characterHint.isNotBlank()) {
            rules.add("Keep exact character names/roles: $characterHint. Repeat names instead of he/she/him/her/it.")
        } else {
            rules.add("Repeat exact character names instead of ambiguous pronouns (he/she/him/her/it).")
        }
        rules.add("Keep locations and who holds each object strictly consistent.")
        if (isTranslationMode) {
            rules.add("Use simple everyday English words and short sentences only (no idioms or slang).")
        } else {
            rules.add("Register: ${register.label} — ${register.lexicalRule}")
        }
        val explicitConstraints = extractExplicitConstraints(userPrompt)
        explicitConstraints.take(3).forEach { rules.add(it) }
        val cleanCustom = customInstructions.trim().replace(Regex("\\s+"), " ")
        if (cleanCustom.isNotEmpty()) {
            rules.add("System rule: ${cleanCustom.take(220)}")
        }
        rules.add("Pure story prose only. End on a complete sentence.")
        return "RULES TO OBEY:\n" + rules.joinToString("\n") { "- $it" }
    }

    /**
     * Extracts short explicit user constraints (e.g. "no magic", "without dialogue",
     * "must include a storm", "in 3 paragraphs") so they get pinned near the end.
     */
    fun extractExplicitConstraints(prompt: String): List<String> {
        val cleaned = prompt.trim()
        if (cleaned.isEmpty()) return emptyList()
        val found = mutableListOf<String>()
        val patterns = listOf(
            Regex("\\b(no|without|avoid|never|do not|don't)\\s+[^.,;!?\\n]{2,42}", RegexOption.IGNORE_CASE),
            Regex("\\b(must|always|only|keep it|make it|end with|ending with)\\s+[^.,;!?\\n]{2,42}", RegexOption.IGNORE_CASE),
            Regex("\\bin\\s+\\d+\\s+(short\\s+)?(sentences?|paragraphs?|words?)\\b", RegexOption.IGNORE_CASE),
        )
        for (regex in patterns) {
            regex.findAll(cleaned).forEach { match ->
                val item = match.value.trim().replace(Regex("\\s+"), " ")
                if (item.length >= 6 && found.none { it.equals(item, ignoreCase = true) }) {
                    found.add(item)
                }
            }
        }
        return found.take(3)
    }

    /**
     * Strips accidental leaked Pass 1/scaffold headers from the start of Pass 2
     * prose so internal planning markers never appear in the user's story bubble.
     */
    fun stripLeakedScaffoldHeaders(text: String): String {
        val headerRegex = Regex(
            pattern = "^\\s*(?:[-*•]\\s*)?(?:CHARACTERS|LOCATION|OBJECTS|PLAN|WORLD STATE|RULES TO OBEY|STORY BIBLE|STORY SO FAR|IDEA)\\s*:\\s*.*$",
            option = RegexOption.IGNORE_CASE,
        )
        val lines = text.lines()
        val cleanedLines = lines.dropWhile { line ->
            line.isBlank() || headerRegex.matches(line)
        }
        return cleanedLines.joinToString("\n")
            .replace(Regex("(?im)^\\s*(?:RULES TO OBEY|WORLD STATE|STORY PROMPT)\\s*:.*\\n?"), "")
            .trimStart()
    }

    /**
     * Builds the full grounded Pass 2 prompt using World State, Story Bible,
     * recent story tail (for continuations), scene plan, and recency-pinned rules.
     */
    fun buildGroundedPass2Prompt(
        resolvedPlan: String,
        originalUserPrompt: String,
        bible: StoryBible,
        worldState: String,
        previousEnglishStory: String,
        isContinuation: Boolean,
        ctxSize: Int,
        register: StoryRegister,
        isTranslationMode: Boolean,
        customInstructions: String,
    ): String {
        val parts = mutableListOf<String>()
        val baseBody = buildUserPrompt(
            prompt = resolvedPlan,
            bible = bible,
            previousEnglishStory = previousEnglishStory,
            isContinuation = isContinuation,
            ctxSize = ctxSize,
        )
        if (worldState.isNotBlank()) {
            parts.add("World State (do not contradict):\n${worldState.trim()}")
        }
        parts.add(baseBody)

        val characterHint = bible.characters.trim().ifBlank {
            worldState.lines()
                .firstOrNull { it.uppercase(Locale.US).startsWith("CHARACTERS:") }
                ?.substringAfter(':')
                ?.trim()
                .orEmpty()
        }
        parts.add(
            buildConstraintFooter(
                userPrompt = originalUserPrompt,
                register = register,
                isTranslationMode = isTranslationMode,
                customInstructions = customInstructions,
                characterHint = characterHint.take(120),
            ),
        )
        return parts.joinToString("\n\n")
    }

    /**
     * Trims generated story text back to the last '.', '!', or '?' if it cuts off
     * mid-sentence (keeping an immediately trailing closing quote/paren).
     * Leaves text intact if no sentence-ending punctuation is present.
     */
    fun trimToLastCompleteSentence(text: String): String {
        val trimmed = text.trimEnd()
        if (trimmed.isEmpty()) return ""
        val lastEnd = maxOf(
            trimmed.lastIndexOf('.'),
            trimmed.lastIndexOf('!'),
            trimmed.lastIndexOf('?'),
        )
        if (lastEnd < 0) return trimmed
        if (lastEnd == trimmed.lastIndex) return trimmed
        if (lastEnd == trimmed.lastIndex - 1) {
            val closing = trimmed.last()
            if (closing == '"' || closing == '\'' || closing == '\u201D' || closing == '\u2019' || closing == ')') {
                return trimmed
            }
        }
        return trimmed.substring(0, lastEnd + 1).trimEnd()
    }

    private fun trimStoryTail(story: String, maxChars: Int): String {
        if (story.length <= maxChars) return story
        val roughStart = story.length - maxChars
        val candidate = story.substring(roughStart)
        // Prefer starting cleanly at a paragraph or sentence boundary
        val paraBreak = candidate.indexOf("\n\n")
        if (paraBreak in 0..(candidate.length / 2)) {
            return candidate.substring(paraBreak + 2).trimStart()
        }
        val match = SENTENCE_SPLIT_REGEX.find(candidate)
        if (match != null && match.range.last < candidate.length / 2) {
            return candidate.substring(match.range.last + 1).trimStart()
        }
        val space = candidate.indexOf(' ')
        return if (space in 0..40) candidate.substring(space + 1).trimStart() else candidate
    }

    private fun trimToCleanBoundary(text: String, cutChar: Int): String {
        val safeCut = cutChar.coerceIn(0, text.length)
        val prefix = text.substring(0, safeCut).trimEnd()
        if (prefix.isEmpty()) return ""
        val lastEnd = maxOf(
            prefix.lastIndexOf('.'),
            prefix.lastIndexOf('!'),
            prefix.lastIndexOf('?'),
            prefix.lastIndexOf('\n'),
        )
        return if (lastEnd >= prefix.length / 3) {
            prefix.substring(0, lastEnd + 1).trimEnd()
        } else {
            prefix
        }
    }

    private data class CharSpan(val start: Int, val end: Int)

    private fun findSentenceSpans(text: String): List<CharSpan> {
        val spans = mutableListOf<CharSpan>()
        var start = 0
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '.' || c == '!' || c == '?' || c == '\n') {
                val end = i + 1
                if (end > start) {
                    val slice = text.substring(start, end)
                    if (slice.any { it.isLetterOrDigit() }) {
                        spans.add(CharSpan(start, end))
                    }
                }
                start = end
            }
            i++
        }
        if (start < text.length) {
            val tail = text.substring(start)
            if (tail.any { it.isLetterOrDigit() }) {
                spans.add(CharSpan(start, text.length))
            }
        }
        return spans
    }

    private fun normalizeWords(text: String): List<String> =
        WORD_REGEX.findAll(text).map { it.value.lowercase(Locale.US) }.toList()
}
