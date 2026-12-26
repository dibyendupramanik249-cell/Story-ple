package com.example.engine

import java.util.Locale

data class ModelMetadata(
    val format: String,
    val vocabSize: Int,
    val dModel: Int,
    val nLayers: Int,
    val nQHeads: Int,
    val nKvHeads: Int,
    val headDim: Int,
    val dFf: Int,
    val dPle: Int,
    val maxSeqLen: Int,
    val tieEmbeddings: Boolean,
    val totalParams: Long,
    val denseParams: Long,
    val pleTableParams: Long,
    val pleProjParams: Long,
    val fileSizeBytes: Long,
) {
    val isInt8: Boolean get() = format.equals("INT8", ignoreCase = true) || format.equals("G4R_Q4_1", ignoreCase = true)
    val isGemma4: Boolean get() = format.equals("G4R_Q4_1", ignoreCase = true)
}

data class ModelArtifact(
    val id: String,
    val displayName: String,
    val fileName: String,
    val absolutePath: String,
    val addedAtMs: Long,
    val metadata: ModelMetadata,
)

data class TokenizerMetadata(
    val format: String,
    val vocabSize: Int,
    val mergesCount: Int,
    val fileSizeBytes: Long,
)

data class TokenizerArtifact(
    val id: String,
    val displayName: String,
    val fileName: String,
    val absolutePath: String,
    val addedAtMs: Long,
    val metadata: TokenizerMetadata,
)

data class SamplerConfig(
    val maxTokens: Int = Lfm2Constants.DEFAULT_MAX_TOKENS,
    val temperature: Float = Lfm2Constants.DEFAULT_TEMPERATURE,
    val topK: Int = 40,
    val topP: Float = 0.90f,
    val repetitionPenalty: Float = Lfm2Constants.DEFAULT_REPEAT_PENALTY,
    val seed: Long = 2026L,
)

data class Lfm2Config(
    val temperature: Float = Lfm2Constants.DEFAULT_TEMPERATURE,
    val minP: Float = Lfm2Constants.DEFAULT_MIN_P,
    val repeatPenalty: Float = Lfm2Constants.DEFAULT_REPEAT_PENALTY,
    val ctxSize: Int = Lfm2Constants.DEFAULT_CTX_SIZE,
    val maxTokens: Int = Lfm2Constants.DEFAULT_MAX_TOKENS,
    val seed: Long = 2026L,
)

data class GenerationStats(
    val tokensGenerated: Int = 0,
    val outputBytes: Int = 0,
    val elapsedMs: Long = 0L,
) {
    val tokensPerSecond: Float
        get() = if (elapsedMs > 0L) tokensGenerated * 1000f / elapsedMs.toFloat() else 0f
}

enum class AppTab {
    STUDIO,
    MODELS,
    SETTINGS,
}

enum class GgufEngineType(val prefValue: String, val label: String, val runtimeName: String) {
    LFM2("lfm2", "LFM2", "llama.cpp"),
    BITNET("bitnet", "BitNet", "bitnet.cpp");

    companion object {
        fun fromPref(value: String?): GgufEngineType =
            entries.firstOrNull { it.prefValue.equals(value, ignoreCase = true) } ?: LFM2
    }
}

enum class GenerationStage(val label: String) {
    IDLE(""),
    LOADING_MODEL("Loading model…"),
    TRANSLATING_PROMPT("Translating prompt…"),
    PLANNING_SCENE("Planning scene..."),
    THINKING("Thinking..."),
    WRITING_STORY("Writing story..."),
    TRANSLATING_STORY("Translating story…"),
}

enum class StoryRegister(
    val prefValue: String,
    val label: String,
    val subtitle: String,
    val lexicalRule: String,
) {
    EVERYDAY(
        prefValue = "everyday",
        label = "Everyday",
        subtitle = "Clear modern words, balanced tone",
        lexicalRule = "Use natural, clear everyday English. Avoid archaic words, slang, and purple prose.",
    ),
    SIMPLE(
        prefValue = "simple",
        label = "Simple",
        subtitle = "Short sentences, plain words (best for translation)",
        lexicalRule = "Use only basic common words and short sentences (6 to 12 words). No idioms, slang, or metaphors.",
    ),
    LITERARY(
        prefValue = "literary",
        label = "Vivid",
        subtitle = "Concrete sensory prose, still grounded",
        lexicalRule = "Use vivid, literal sensory details with precise concrete nouns and verbs. Avoid clichés and vague abstractions.",
    ),
    GENTLE(
        prefValue = "gentle",
        label = "Gentle",
        subtitle = "Warm, comforting, easy-to-follow tone",
        lexicalRule = "Use warm, calm, friendly everyday language suitable for all ages. Keep conflict mild and comforting.",
    );

    companion object {
        fun fromPref(value: String?): StoryRegister =
            entries.firstOrNull { it.prefValue.equals(value, ignoreCase = true) } ?: EVERYDAY
    }
}

data class SystemInstructionPreset(
    val id: String,
    val label: String,
    val instructions: String,
)

object SystemInstructionPresets {
    val all: List<SystemInstructionPreset> = listOf(
        SystemInstructionPreset(
            id = "grounded",
            label = "Grounded",
            instructions = "Write realistic cause-and-effect scenes. Keep character roles, positions, and held objects consistent throughout. Always name characters instead of using he, she, or it.",
        ),
        SystemInstructionPreset(
            id = "simple_clear",
            label = "Simple & Clear",
            instructions = "Use short sentences and everyday words only. No idioms or slang. Repeat character names clearly and end with a complete, calm final sentence.",
        ),
        SystemInstructionPreset(
            id = "cozy",
            label = "Cozy Bedtime",
            instructions = "Write in a warm, soothing tone with gentle pacing and vivid comforting details. End on a peaceful, complete sentence.",
        ),
        SystemInstructionPreset(
            id = "mystery",
            label = "Mystery",
            instructions = "Focus on physical clues, exact object locations, and sharp observations. Never contradict who saw or touched an object.",
        ),
    )
}

enum class ChatRole {
    USER,
    ASSISTANT,
}

data class ChatMessage(
    val id: String,
    val role: ChatRole,
    val text: String,
    val englishText: String = "",
    val translatedText: String = "",
    val language: StoryLanguage = StoryLanguage.ENGLISH,
    val isStreaming: Boolean = false,
    val loopTrimmed: Boolean = false,
    val tokensGenerated: Int = 0,
    val elapsedMs: Long = 0L,
    val engineLabel: String = "",
    val isContinuation: Boolean = false,
) {
    val canToggleOriginalEnglish: Boolean
        get() = role == ChatRole.ASSISTANT &&
            language.requiresTranslation &&
            englishText.isNotEmpty() &&
            translatedText.isNotEmpty()

    fun displayText(showOriginalEnglish: Boolean): String = when {
        role == ChatRole.USER -> text
        language.requiresTranslation && !showOriginalEnglish && translatedText.isNotEmpty() -> translatedText
        language.requiresTranslation && showOriginalEnglish && englishText.isNotEmpty() -> englishText
        englishText.isNotEmpty() -> englishText
        else -> text
    }
}

sealed interface GgufModelState {
    data class NotInstalled(val partialBytes: Long = 0L) : GgufModelState
    data class Downloading(val downloadedBytes: Long, val totalBytes: Long) : GgufModelState {
        val progress: Float
            get() = if (totalBytes > 0L) (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    }
    data class Ready(val fileName: String, val path: String, val sizeBytes: Long) : GgufModelState
    data class Error(val message: String, val partialBytes: Long = 0L) : GgufModelState
}

sealed interface EngineLoadState {
    data object Idle : EngineLoadState
    data object Loading : EngineLoadState
    data class Ready(val modelName: String, val tokenizerName: String) : EngineLoadState
    data class Error(val message: String) : EngineLoadState
}

data class StoryUiState(
    val currentTab: AppTab = AppTab.STUDIO,
    val isDarkTheme: Boolean = true,
    val nativeAvailable: Boolean = true,
    val nativeError: String? = null,
    val lfm2NativeAvailable: Boolean = true,
    val lfm2NativeError: String? = null,
    val bitnetNativeAvailable: Boolean = true,
    val bitnetNativeError: String? = null,
    val deviceAbi: String = "",
    // Primary offline GGUF models (excluded from APK)
    val activeGgufEngine: GgufEngineType = GgufEngineType.LFM2,
    val ggufState: GgufModelState = GgufModelState.NotInstalled(),
    val isImportingGguf: Boolean = false,
    val bitnetState: GgufModelState = GgufModelState.NotInstalled(),
    val isImportingBitnet: Boolean = false,
    val lfm2Config: Lfm2Config = Lfm2Config(),
    // Offline ML Kit pivot translation
    val selectedLanguage: StoryLanguage = StoryLanguage.ENGLISH,
    val downloadedLanguageCodes: Set<String> = emptySet(),
    val downloadingLanguageCode: String? = null,
    val deletingLanguageCode: String? = null,
    // Legacy StoryPLE Rust .bin models (kept compatible)
    val models: List<ModelArtifact> = emptyList(),
    val tokenizers: List<TokenizerArtifact> = emptyList(),
    val activeModelId: String? = null,
    val activeTokenizerId: String? = null,
    val engineState: EngineLoadState = EngineLoadState.Idle,
    val isImportingModel: Boolean = false,
    val isImportingTokenizer: Boolean = false,
    val quantizingModelId: String? = null,
    // Story composer, system instructions & chatbot state
    val prompt: String = "",
    val storyBible: StoryBible = StoryBible(),
    val customSystemInstructions: String = "",
    val storyRegister: StoryRegister = StoryRegister.EVERYDAY,
    val hiddenWorldState: String = "",
    val showStoryBible: Boolean = false,
    val showInstructionsSheet: Boolean = false,
    val chatMessages: List<ChatMessage> = emptyList(),
    val activeStreamingMessageId: String? = null,
    val generatedContinuation: String = "",
    val generatedEnglishStory: String = "",
    val generatedTranslatedStory: String = "",
    val generatedLanguage: StoryLanguage = StoryLanguage.ENGLISH,
    val showOriginalEnglish: Boolean = false,
    val generationStage: GenerationStage = GenerationStage.IDLE,
    val isGenerating: Boolean = false,
    val loopGuardTriggered: Boolean = false,
    val stats: GenerationStats = GenerationStats(),
    val sampler: SamplerConfig = SamplerConfig(),
    val modelTemperatures: Map<String, Float> = emptyMap(),
    val showSamplerSheet: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
) {
    val activeModel: ModelArtifact?
        get() = models.firstOrNull { it.id == activeModelId }

    val activeTokenizer: TokenizerArtifact?
        get() = tokenizers.firstOrNull { it.id == activeTokenizerId }

    val isGgufReady: Boolean
        get() = ggufState is GgufModelState.Ready

    val isBitnetReady: Boolean
        get() = bitnetState is GgufModelState.Ready

    val isLfm2ActiveReady: Boolean
        get() = isGgufReady && lfm2NativeAvailable

    val isBitnetActiveReady: Boolean
        get() = isBitnetReady && bitnetNativeAvailable

    val resolvedGgufEngine: GgufEngineType?
        get() = when (activeGgufEngine) {
            GgufEngineType.BITNET -> when {
                isBitnetActiveReady -> GgufEngineType.BITNET
                isLfm2ActiveReady -> GgufEngineType.LFM2
                else -> null
            }
            GgufEngineType.LFM2 -> when {
                isLfm2ActiveReady -> GgufEngineType.LFM2
                isBitnetActiveReady -> GgufEngineType.BITNET
                else -> null
            }
        }

    val isLegacyReady: Boolean
        get() = activeModel != null && activeTokenizer != null && !hasVocabMismatch && nativeAvailable

    val isAnyEngineReady: Boolean
        get() = resolvedGgufEngine != null || isLegacyReady

    val isSelectedLanguageReady: Boolean
        get() = !selectedLanguage.requiresTranslation ||
            downloadedLanguageCodes.contains(selectedLanguage.mlKitCode)

    val canToggleOriginalEnglish: Boolean
        get() = generatedLanguage.requiresTranslation &&
            generatedEnglishStory.isNotEmpty() &&
            generatedTranslatedStory.isNotEmpty()

    val canContinueStory: Boolean
        get() = !isGenerating && isAnyEngineReady &&
            (generatedEnglishStory.isNotBlank() || generatedContinuation.isNotBlank())

    fun temperatureFor(modelId: String?): Float =
        if (modelId != null) modelTemperatures[modelId] ?: sampler.temperature else sampler.temperature

    val hasVocabMismatch: Boolean
        get() {
            val m = activeModel ?: return false
            val t = activeTokenizer ?: return false
            return m.metadata.vocabSize != t.metadata.vocabSize
        }

    val totalStorageBytes: Long
        get() {
            val ggufBytes = (ggufState as? GgufModelState.Ready)?.sizeBytes ?: 0L
            val bitnetBytes = (bitnetState as? GgufModelState.Ready)?.sizeBytes ?: 0L
            return ggufBytes +
                bitnetBytes +
                models.sumOf { it.metadata.fileSizeBytes } +
                tokenizers.sumOf { it.metadata.fileSizeBytes }
        }

    val fullStoryText: String
        get() = when {
            generatedLanguage.requiresTranslation && !showOriginalEnglish && generatedTranslatedStory.isNotEmpty() ->
                generatedTranslatedStory
            generatedLanguage.requiresTranslation && showOriginalEnglish && generatedEnglishStory.isNotEmpty() ->
                generatedEnglishStory
            else -> generatedContinuation
        }
}

object FormatUtils {
    fun formatBytes(bytes: Long): String {
        val b = bytes.coerceAtLeast(0L).toDouble()
        return when {
            b >= 1_073_741_824.0 -> String.format(Locale.US, "%.2f GB", b / 1_073_741_824.0)
            b >= 1_048_576.0 -> String.format(Locale.US, "%.1f MB", b / 1_048_576.0)
            b >= 1_024.0 -> String.format(Locale.US, "%.1f KB", b / 1_024.0)
            else -> "${bytes.coerceAtLeast(0L)} B"
        }
    }

    fun formatMegabytes(bytes: Long): String =
        String.format(Locale.US, "%.1f MB", bytes.coerceAtLeast(0L).toDouble() / 1_048_576.0)

    fun formatParams(params: Long): String {
        val p = params.coerceAtLeast(0L).toDouble()
        return when {
            p >= 1_000_000_000.0 -> String.format(Locale.US, "%.2fB", p / 1_000_000_000.0)
            p >= 1_000_000.0 -> String.format(Locale.US, "%.2fM", p / 1_000_000.0)
            p >= 1_000.0 -> String.format(Locale.US, "%.1fK", p / 1_000.0)
            else -> params.toString()
        }
    }

    fun formatSeconds(ms: Long): String =
        String.format(Locale.US, "%.2fs", ms.coerceAtLeast(0L) / 1000.0)

    fun formatTokPerSec(tps: Float): String =
        String.format(Locale.US, "%.1f tok/s", tps.coerceAtLeast(0f))

    fun normalizeTemperature(temp: Float): Float =
        (temp.coerceIn(0f, 1.5f) * 100f).toInt() / 100f

    fun temperatureLabel(temp: Float): String = when {
        temp <= 0.01f -> "Greedy"
        temp < 0.45f -> "Focused"
        temp < 0.85f -> "Balanced"
        temp < 1.15f -> "Creative"
        else -> "Wild"
    }
}
