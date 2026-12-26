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
     * explicit character names or roles before story generation.
     */
    fun buildScenePlanPrompt(userPrompt: String): String =
        "List the characters and rewrite the idea below in 2 short sentences using exact names or roles instead of pronouns like she, her, he, him, or it. Only output the rewritten plan.\n\nIdea: ${userPrompt.trim()}"

    /**
     * Returns the cleaned Pass 1 plan when usable, or falls back to the original
     * prompt if Pass 1 returned blank or overly short text.
     */
    fun resolveScenePlan(rawPlan: String, fallbackPrompt: String): String {
        val cleanPlan = rawPlan.trim()
        val wordCount = WORD_REGEX.findAll(cleanPlan).count()
        return if (cleanPlan.length >= 20 && wordCount >= 4) {
            cleanPlan
        } else {
            fallbackPrompt.trim()
        }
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
