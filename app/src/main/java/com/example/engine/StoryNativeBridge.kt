package com.example.engine

import android.os.Build
import org.json.JSONObject

interface GenerationCallback {
    fun onToken(text: String, generatedTokens: Int, outputBytes: Int, elapsedMs: Long)
}

object StoryNativeBridge {
    val loadError: String?
    val isAvailable: Boolean

    init {
        var error: String? = null
        val loaded = try {
            System.loadLibrary("story_jni")
            true
        } catch (t: UnsatisfiedLinkError) {
            error = "Native arm64-v8a library could not be loaded on ${primaryAbi()}: ${t.message}"
            false
        } catch (t: SecurityException) {
            error = "Native library blocked by system security policy: ${t.message}"
            false
        }
        isAvailable = loaded
        loadError = error
    }

    fun primaryAbi(): String =
        Build.SUPPORTED_ABIS.firstOrNull().orEmpty().ifBlank { "unknown" }

    private fun requireAvailable() {
        if (!isAvailable) {
            throw IllegalStateException(loadError ?: "Native engine unavailable on this device ABI")
        }
    }

    fun inspectModel(path: String): ModelMetadata {
        requireAvailable()
        val json = JSONObject(nativeInspectModel(path))
        return ModelMetadata(
            format = json.getString("format"),
            vocabSize = json.getInt("vocabSize"),
            dModel = json.getInt("dModel"),
            nLayers = json.getInt("nLayers"),
            nQHeads = json.getInt("nQHeads"),
            nKvHeads = json.getInt("nKvHeads"),
            headDim = json.getInt("headDim"),
            dFf = json.getInt("dFf"),
            dPle = json.getInt("dPle"),
            maxSeqLen = json.getInt("maxSeqLen"),
            tieEmbeddings = json.getBoolean("tieEmbeddings"),
            totalParams = json.getLong("totalParams"),
            denseParams = json.getLong("denseParams"),
            pleTableParams = json.getLong("pleTableParams"),
            pleProjParams = json.getLong("pleProjParams"),
            fileSizeBytes = json.getLong("fileSizeBytes"),
        )
    }

    fun inspectTokenizer(path: String): TokenizerMetadata {
        requireAvailable()
        val json = JSONObject(nativeInspectTokenizer(path))
        return TokenizerMetadata(
            format = json.getString("format"),
            vocabSize = json.getInt("vocabSize"),
            mergesCount = json.getInt("mergesCount"),
            fileSizeBytes = json.getLong("fileSizeBytes"),
        )
    }

    fun quantizeModel(inputPath: String, outputPath: String) {
        requireAvailable()
        nativeQuantizeModel(inputPath, outputPath)
    }

    fun loadEngine(modelPath: String, tokenizerPath: String): Long {
        requireAvailable()
        return nativeLoadEngine(modelPath, tokenizerPath)
    }

    fun freeEngine(handle: Long) {
        if (isAvailable && handle != 0L) {
            nativeFreeEngine(handle)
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
        prompt: String,
        sampler: SamplerConfig,
        callback: GenerationCallback,
    ): Int {
        requireAvailable()
        return nativeGenerate(
            engineHandle,
            stopHandle,
            prompt,
            sampler.maxTokens,
            sampler.temperature,
            sampler.topK,
            sampler.topP,
            sampler.repetitionPenalty,
            sampler.seed,
            callback,
        )
    }

    private external fun nativeInspectModel(modelPath: String): String
    private external fun nativeInspectTokenizer(tokPath: String): String
    private external fun nativeQuantizeModel(inPath: String, outPath: String)
    private external fun nativeLoadEngine(modelPath: String, tokPath: String): Long
    private external fun nativeFreeEngine(handle: Long)
    private external fun nativeCreateStopFlag(): Long
    private external fun nativeTriggerStop(stopHandle: Long)
    private external fun nativeResetStop(stopHandle: Long)
    private external fun nativeFreeStopFlag(stopHandle: Long)
    private external fun nativeGenerate(
        handle: Long,
        stopHandle: Long,
        prompt: String,
        maxTokens: Int,
        temperature: Float,
        topK: Int,
        topP: Float,
        repPenalty: Float,
        seed: Long,
        listener: GenerationCallback,
    ): Int
}
