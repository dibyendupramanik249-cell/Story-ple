package com.example.engine

import android.os.Build
import org.json.JSONObject

data class GgufMetadata(
    val format: String,
    val version: Int,
    val tensorCount: Long,
    val kvCount: Long,
    val fileSizeBytes: Long,
)

object Lfm2Constants {
    const val MODEL_FILE_NAME = "LFM2-1.2B-Q4_K_M.gguf"
    const val MODEL_DOWNLOAD_URL =
        "https://huggingface.co/LiquidAI/LFM2-1.2B-GGUF/resolve/main/LFM2-1.2B-Q4_K_M.gguf"
    const val EXPECTED_MODEL_BYTES = 730_893_248L

    const val SCENE_PLAN_SYSTEM_PROMPT =
        "You are a careful scene planner. Output only the requested character list and rewritten 2-sentence plan. Do not write the story."

    const val ENGLISH_STORY_SYSTEM_PROMPT =
        "You are a grounded creative storyteller. Write vivid, engaging, cohesive story prose based on the scene plan. Keep every character explicitly named instead of using ambiguous pronouns (he/she/they/it) whenever two or more characters or objects share a scene. Describe physical objects literally and consistently, maintain clear cause and effect, never repeat sentences or phrases, and finish with a complete ending sentence. Output pure story prose only. No explanations, no notes, no markdown headers, no code."

    const val TRANSLATION_STORY_SYSTEM_PROMPT =
        "You are a clear, grounded storyteller writing for translation. Use simple everyday English words and short sentences. Repeat character names clearly instead of pronouns like he, she, her, him, or it. Describe objects literally and keep every fact consistent. Avoid idioms, metaphors, and repeated sentences. Finish with a complete ending sentence. Output pure story prose only. No explanations, no notes, no markdown headers, no code."

    const val STORY_SYSTEM_PROMPT = ENGLISH_STORY_SYSTEM_PROMPT

    const val SCENE_PLAN_MAX_TOKENS = 120
    const val SCENE_PLAN_TEMPERATURE = 0.2f
    const val SCENE_PLAN_MIN_P = 0.05f
    const val SCENE_PLAN_REPEAT_PENALTY = 1.10f

    const val ENGLISH_STORY_TEMPERATURE = 0.55f
    const val TRANSLATION_STORY_TEMPERATURE = 0.35f
    const val TWO_PASS_STORY_MAX_TOKENS = 450

    const val DEFAULT_TEMPERATURE = 0.55f
    const val DEFAULT_MIN_P = 0.12f
    const val DEFAULT_REPEAT_PENALTY = 1.14f
    const val DEFAULT_CTX_SIZE = 1024
    const val EXTENDED_CTX_SIZE = 2048
    const val DEFAULT_MAX_TOKENS = 450

    private val CONTROL_TOKEN_REGEX = Regex(
        pattern = "<\\|im_start\\|>|<\\|im_end\\|>|<\\|startoftext\\|>|<\\|endoftext\\|>",
    )

    fun stripControlTokens(text: String): String =
        CONTROL_TOKEN_REGEX.replace(text, "")
}

object Lfm2NativeBridge {
    val loadError: String?
    val isAvailable: Boolean

    init {
        var error: String? = null
        val loaded = try {
            System.loadLibrary("lfm2_jni")
            true
        } catch (t: UnsatisfiedLinkError) {
            error = "Native llama.cpp arm64-v8a library unavailable on ${primaryAbi()}: ${t.message}"
            false
        } catch (t: SecurityException) {
            error = "Native llama.cpp library blocked by security policy: ${t.message}"
            false
        }
        isAvailable = loaded
        loadError = error
    }

    fun primaryAbi(): String =
        Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" }

    private fun requireAvailable() {
        if (!isAvailable) {
            throw IllegalStateException(loadError ?: "LFM2 llama.cpp engine unavailable on this ABI")
        }
    }

    fun inspectGguf(path: String): GgufMetadata {
        requireAvailable()
        val json = JSONObject(nativeInspectGguf(path))
        return GgufMetadata(
            format = json.getString("format"),
            version = json.getInt("version"),
            tensorCount = json.getLong("tensorCount"),
            kvCount = json.getLong("kvCount"),
            fileSizeBytes = json.getLong("fileSizeBytes"),
        )
    }

    fun loadModel(path: String, ctxSize: Int): Long {
        requireAvailable()
        return nativeLoadModel(path, ctxSize)
    }

    fun freeModel(handle: Long) {
        if (isAvailable && handle != 0L) {
            nativeFreeModel(handle)
        }
    }

    fun createStopFlag(): Long =
        if (isAvailable) nativeCreateStopFlag() else 0L

    fun triggerStop(stopHandle: Long) {
        if (isAvailable && stopHandle != 0L) {
            nativeTriggerStop(stopHandle)
        }
    }

    fun resetStop(stopHandle: Long) {
        if (isAvailable && stopHandle != 0L) {
            nativeResetStop(stopHandle)
        }
    }

    fun freeStopFlag(stopHandle: Long) {
        if (isAvailable && stopHandle != 0L) {
            nativeFreeStopFlag(stopHandle)
        }
    }

    fun generate(
        engineHandle: Long,
        stopHandle: Long,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        temperature: Float,
        minP: Float,
        repeatPenalty: Float,
        seed: Long,
        callback: GenerationCallback,
    ): Int {
        requireAvailable()
        return nativeGenerate(
            engineHandle,
            stopHandle,
            systemPrompt,
            userPrompt,
            maxTokens,
            temperature,
            minP,
            repeatPenalty,
            seed,
            callback,
        )
    }

    private external fun nativeInspectGguf(modelPath: String): String
    private external fun nativeLoadModel(modelPath: String, ctxSize: Int): Long
    private external fun nativeFreeModel(handle: Long)
    private external fun nativeCreateStopFlag(): Long
    private external fun nativeTriggerStop(stopHandle: Long)
    private external fun nativeResetStop(stopHandle: Long)
    private external fun nativeFreeStopFlag(stopHandle: Long)
    private external fun nativeGenerate(
        handle: Long,
        stopHandle: Long,
        systemPrompt: String,
        userPrompt: String,
        maxTokens: Int,
        temperature: Float,
        minP: Float,
        repeatPenalty: Float,
        seed: Long,
        listener: GenerationCallback,
    ): Int
}
