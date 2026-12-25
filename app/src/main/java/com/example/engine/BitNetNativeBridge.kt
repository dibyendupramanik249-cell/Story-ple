package com.example.engine

import android.os.Build
import org.json.JSONObject

object BitNetConstants {
    const val MODEL_FILE_NAME = "ggml-model-i2_s.gguf"
    const val MODEL_DOWNLOAD_URL =
        "https://huggingface.co/microsoft/bitnet-b1.58-2B-4T-gguf/resolve/main/ggml-model-i2_s.gguf"
    const val EXPECTED_MODEL_BYTES = 1_187_801_280L

    private val CONTROL_TOKEN_REGEX = Regex(
        pattern = "<\\|eot_id\\|>|<\\|end_of_text\\|>|<\\|begin_of_text\\|>|<\\|start_header_id\\|>|<\\|end_header_id\\|>|<\\|im_start\\|>|<\\|im_end\\|>|<\\|startoftext\\|>|<\\|endoftext\\|>",
    )

    fun stripControlTokens(text: String): String =
        CONTROL_TOKEN_REGEX.replace(text, "")
}

object BitNetNativeBridge {
    val loadError: String?
    val isAvailable: Boolean

    init {
        var error: String? = null
        val loaded = try {
            System.loadLibrary("bitnet_jni")
            true
        } catch (t: UnsatisfiedLinkError) {
            error = "Native bitnet.cpp arm64-v8a library unavailable on ${primaryAbi()}: ${t.message}"
            false
        } catch (t: SecurityException) {
            error = "Native bitnet.cpp library blocked by security policy: ${t.message}"
            false
        }
        isAvailable = loaded
        loadError = error
    }

    fun primaryAbi(): String =
        Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" }

    private fun requireAvailable() {
        if (!isAvailable) {
            throw IllegalStateException(loadError ?: "BitNet bitnet.cpp engine unavailable on this ABI")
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
