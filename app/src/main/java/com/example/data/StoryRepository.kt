package com.example.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.engine.BitNetConstants
import com.example.engine.BitNetNativeBridge
import com.example.engine.GgufEngineType
import com.example.engine.Lfm2Config
import com.example.engine.Lfm2Constants
import com.example.engine.Lfm2NativeBridge
import com.example.engine.ModelArtifact
import com.example.engine.ModelMetadata
import com.example.engine.SamplerConfig
import com.example.engine.StoryBible
import com.example.engine.StoryLanguage
import com.example.engine.StoryRegister
import com.example.engine.StoryNativeBridge
import com.example.engine.TokenizerArtifact
import com.example.engine.TokenizerMetadata
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

class StoryRepository(private val context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
    private val bitnetDir = File(modelsDir, "bitnet").apply { mkdirs() }
    private val tokenizersDir = File(context.filesDir, "tokenizers").apply { mkdirs() }

    fun getDefaultGgufFile(): File = File(modelsDir, Lfm2Constants.MODEL_FILE_NAME)

    fun getGgufPartFile(): File = File(modelsDir, "${Lfm2Constants.MODEL_FILE_NAME}.part")

    fun resolveExistingGgufFile(): File? {
        val savedPath = prefs.getString(KEY_GGUF_PATH, null)
        if (!savedPath.isNullOrBlank()) {
            val savedFile = File(savedPath)
            if (savedFile.exists() && GgufModelDownloader.hasValidGgufMagic(savedFile)) {
                return savedFile
            }
        }
        val defaultFile = getDefaultGgufFile()
        if (defaultFile.exists() && GgufModelDownloader.hasValidGgufMagic(defaultFile)) {
            prefs.edit().putString(KEY_GGUF_PATH, defaultFile.absolutePath).apply()
            return defaultFile
        }
        val anyGguf = modelsDir.listFiles()?.firstOrNull {
            it.isFile && it.name.endsWith(".gguf", ignoreCase = true) &&
                GgufModelDownloader.hasValidGgufMagic(it)
        }
        if (anyGguf != null) {
            prefs.edit().putString(KEY_GGUF_PATH, anyGguf.absolutePath).apply()
        }
        return anyGguf
    }

    fun saveGgufModelPath(path: String?) {
        prefs.edit().putString(KEY_GGUF_PATH, path).apply()
    }

    fun importGgufFromUri(uri: Uri): File {
        val originalName = resolveDisplayName(uri) ?: Lfm2Constants.MODEL_FILE_NAME
        val safeName = sanitizeGgufFileName(originalName)
        val targetFile = File(modelsDir, safeName)
        val tempFile = File(modelsDir, ".tmp_${UUID.randomUUID()}.gguf")
        try {
            copyUriToFile(uri, tempFile)
            if (!GgufModelDownloader.hasValidGgufMagic(tempFile)) {
                throw IllegalArgumentException("Selected file is not a valid GGUF model (missing GGUF header).")
            }
            if (Lfm2NativeBridge.isAvailable) {
                Lfm2NativeBridge.inspectGguf(tempFile.absolutePath)
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            saveGgufModelPath(targetFile.absolutePath)
            return targetFile
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    fun deleteGgufModel(path: String?) {
        if (!path.isNullOrBlank()) {
            deleteFile(path)
        }
        val part = getGgufPartFile()
        if (part.exists()) part.delete()
        saveGgufModelPath(null)
    }

    fun getDefaultBitnetFile(): File = File(bitnetDir, BitNetConstants.MODEL_FILE_NAME)

    fun getBitnetPartFile(): File = File(bitnetDir, "${BitNetConstants.MODEL_FILE_NAME}.part")

    fun resolveExistingBitnetFile(): File? {
        val savedPath = prefs.getString(KEY_BITNET_PATH, null)
        if (!savedPath.isNullOrBlank()) {
            val savedFile = File(savedPath)
            if (savedFile.exists() && GgufModelDownloader.hasValidGgufMagic(savedFile)) {
                return savedFile
            }
        }
        val defaultFile = getDefaultBitnetFile()
        if (defaultFile.exists() && GgufModelDownloader.hasValidGgufMagic(defaultFile)) {
            prefs.edit().putString(KEY_BITNET_PATH, defaultFile.absolutePath).apply()
            return defaultFile
        }
        val anyBitnet = bitnetDir.listFiles()?.firstOrNull {
            it.isFile && it.name.endsWith(".gguf", ignoreCase = true) &&
                GgufModelDownloader.hasValidGgufMagic(it)
        }
        if (anyBitnet != null) {
            prefs.edit().putString(KEY_BITNET_PATH, anyBitnet.absolutePath).apply()
        }
        return anyBitnet
    }

    fun saveBitnetModelPath(path: String?) {
        prefs.edit().putString(KEY_BITNET_PATH, path).apply()
    }

    fun importBitnetFromUri(uri: Uri): File {
        val originalName = resolveDisplayName(uri) ?: BitNetConstants.MODEL_FILE_NAME
        val safeName = sanitizeGgufFileName(originalName, fallback = BitNetConstants.MODEL_FILE_NAME)
        val targetFile = File(bitnetDir, safeName)
        val tempFile = File(bitnetDir, ".tmp_${UUID.randomUUID()}.gguf")
        try {
            copyUriToFile(uri, tempFile)
            if (!GgufModelDownloader.hasValidGgufMagic(tempFile)) {
                throw IllegalArgumentException("Selected file is not a valid BitNet GGUF model (missing GGUF header).")
            }
            if (BitNetNativeBridge.isAvailable) {
                BitNetNativeBridge.inspectGguf(tempFile.absolutePath)
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            saveBitnetModelPath(targetFile.absolutePath)
            return targetFile
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    fun deleteBitnetModel(path: String?) {
        if (!path.isNullOrBlank()) {
            deleteFile(path)
        }
        val part = getBitnetPartFile()
        if (part.exists()) part.delete()
        saveBitnetModelPath(null)
    }

    fun loadActiveGgufEngine(): GgufEngineType =
        GgufEngineType.fromPref(prefs.getString(KEY_ACTIVE_GGUF_ENGINE, GgufEngineType.LFM2.prefValue))

    fun saveActiveGgufEngine(engine: GgufEngineType) {
        prefs.edit().putString(KEY_ACTIVE_GGUF_ENGINE, engine.prefValue).apply()
    }

    fun loadSelectedLanguage(): StoryLanguage =
        StoryLanguage.fromCode(prefs.getString(KEY_STORY_LANGUAGE, StoryLanguage.ENGLISH.code))

    fun saveSelectedLanguage(language: StoryLanguage) {
        prefs.edit().putString(KEY_STORY_LANGUAGE, language.code).apply()
    }

    fun loadLfm2Config(): Lfm2Config {
        val savedCtx = prefs.getInt(KEY_LFM2_CTX, Lfm2Constants.DEFAULT_CTX_SIZE)
        val ctx = if (savedCtx == Lfm2Constants.EXTENDED_CTX_SIZE) {
            Lfm2Constants.EXTENDED_CTX_SIZE
        } else {
            Lfm2Constants.DEFAULT_CTX_SIZE
        }
        return Lfm2Config(
            temperature = prefs.getFloat(KEY_LFM2_TEMP, Lfm2Constants.DEFAULT_TEMPERATURE),
            minP = prefs.getFloat(KEY_LFM2_MIN_P, Lfm2Constants.DEFAULT_MIN_P),
            repeatPenalty = prefs.getFloat(KEY_LFM2_REP_PEN, Lfm2Constants.DEFAULT_REPEAT_PENALTY),
            ctxSize = ctx,
            maxTokens = prefs.getInt(KEY_LFM2_MAX_TOKENS, Lfm2Constants.DEFAULT_MAX_TOKENS),
            seed = prefs.getLong(KEY_LFM2_SEED, 2026L),
        )
    }

    fun saveLfm2Config(cfg: Lfm2Config) {
        prefs.edit()
            .putFloat(KEY_LFM2_TEMP, cfg.temperature)
            .putFloat(KEY_LFM2_MIN_P, cfg.minP)
            .putFloat(KEY_LFM2_REP_PEN, cfg.repeatPenalty)
            .putInt(KEY_LFM2_CTX, cfg.ctxSize)
            .putInt(KEY_LFM2_MAX_TOKENS, cfg.maxTokens)
            .putLong(KEY_LFM2_SEED, cfg.seed)
            .apply()
    }

    fun loadStoryBible(): StoryBible = StoryBible(
        characters = prefs.getString(KEY_BIBLE_CHARACTERS, "").orEmpty(),
        setting = prefs.getString(KEY_BIBLE_SETTING, "").orEmpty(),
        keyFacts = prefs.getString(KEY_BIBLE_FACTS, "").orEmpty(),
    )

    fun saveStoryBible(bible: StoryBible) {
        prefs.edit()
            .putString(KEY_BIBLE_CHARACTERS, bible.characters)
            .putString(KEY_BIBLE_SETTING, bible.setting)
            .putString(KEY_BIBLE_FACTS, bible.keyFacts)
            .apply()
    }

    fun loadCustomSystemInstructions(): String =
        prefs.getString(KEY_SYSTEM_INSTRUCTIONS, "").orEmpty()

    fun saveCustomSystemInstructions(instructions: String) {
        prefs.edit().putString(KEY_SYSTEM_INSTRUCTIONS, instructions).apply()
    }

    fun loadStoryRegister(): StoryRegister =
        StoryRegister.fromPref(prefs.getString(KEY_STORY_REGISTER, StoryRegister.EVERYDAY.prefValue))

    fun saveStoryRegister(register: StoryRegister) {
        prefs.edit().putString(KEY_STORY_REGISTER, register.prefValue).apply()
    }

    fun loadModels(): List<ModelArtifact> {
        val raw = prefs.getString(KEY_MODELS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = o.getString("absolutePath")
                    if (!File(path).exists()) continue
                    val m = o.getJSONObject("metadata")
                    add(
                        ModelArtifact(
                            id = o.getString("id"),
                            displayName = o.getString("displayName"),
                            fileName = o.getString("fileName"),
                            absolutePath = path,
                            addedAtMs = o.getLong("addedAtMs"),
                            metadata = ModelMetadata(
                                format = m.getString("format"),
                                vocabSize = m.getInt("vocabSize"),
                                dModel = m.getInt("dModel"),
                                nLayers = m.getInt("nLayers"),
                                nQHeads = m.getInt("nQHeads"),
                                nKvHeads = m.getInt("nKvHeads"),
                                headDim = m.getInt("headDim"),
                                dFf = m.getInt("dFf"),
                                dPle = m.getInt("dPle"),
                                maxSeqLen = m.getInt("maxSeqLen"),
                                tieEmbeddings = m.getBoolean("tieEmbeddings"),
                                totalParams = m.getLong("totalParams"),
                                denseParams = m.getLong("denseParams"),
                                pleTableParams = m.getLong("pleTableParams"),
                                pleProjParams = m.getLong("pleProjParams"),
                                fileSizeBytes = m.getLong("fileSizeBytes"),
                            ),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun loadTokenizers(): List<TokenizerArtifact> {
        val raw = prefs.getString(KEY_TOKENIZERS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val path = o.getString("absolutePath")
                    if (!File(path).exists()) continue
                    val m = o.getJSONObject("metadata")
                    add(
                        TokenizerArtifact(
                            id = o.getString("id"),
                            displayName = o.getString("displayName"),
                            fileName = o.getString("fileName"),
                            absolutePath = path,
                            addedAtMs = o.getLong("addedAtMs"),
                            metadata = TokenizerMetadata(
                                format = m.getString("format"),
                                vocabSize = m.getInt("vocabSize"),
                                mergesCount = m.getInt("mergesCount"),
                                fileSizeBytes = m.getLong("fileSizeBytes"),
                            ),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveModels(models: List<ModelArtifact>) {
        val arr = JSONArray()
        models.forEach { item ->
            val m = item.metadata
            val meta = JSONObject()
                .put("format", m.format)
                .put("vocabSize", m.vocabSize)
                .put("dModel", m.dModel)
                .put("nLayers", m.nLayers)
                .put("nQHeads", m.nQHeads)
                .put("nKvHeads", m.nKvHeads)
                .put("headDim", m.headDim)
                .put("dFf", m.dFf)
                .put("dPle", m.dPle)
                .put("maxSeqLen", m.maxSeqLen)
                .put("tieEmbeddings", m.tieEmbeddings)
                .put("totalParams", m.totalParams)
                .put("denseParams", m.denseParams)
                .put("pleTableParams", m.pleTableParams)
                .put("pleProjParams", m.pleProjParams)
                .put("fileSizeBytes", m.fileSizeBytes)
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("displayName", item.displayName)
                    .put("fileName", item.fileName)
                    .put("absolutePath", item.absolutePath)
                    .put("addedAtMs", item.addedAtMs)
                    .put("metadata", meta),
            )
        }
        prefs.edit().putString(KEY_MODELS, arr.toString()).apply()
    }

    fun saveTokenizers(tokenizers: List<TokenizerArtifact>) {
        val arr = JSONArray()
        tokenizers.forEach { item ->
            val m = item.metadata
            val meta = JSONObject()
                .put("format", m.format)
                .put("vocabSize", m.vocabSize)
                .put("mergesCount", m.mergesCount)
                .put("fileSizeBytes", m.fileSizeBytes)
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("displayName", item.displayName)
                    .put("fileName", item.fileName)
                    .put("absolutePath", item.absolutePath)
                    .put("addedAtMs", item.addedAtMs)
                    .put("metadata", meta),
            )
        }
        prefs.edit().putString(KEY_TOKENIZERS, arr.toString()).apply()
    }

    fun loadActiveModelId(): String? = prefs.getString(KEY_ACTIVE_MODEL, null)
    fun saveActiveModelId(id: String?) {
        prefs.edit().putString(KEY_ACTIVE_MODEL, id).apply()
    }

    fun loadActiveTokenizerId(): String? = prefs.getString(KEY_ACTIVE_TOK, null)
    fun saveActiveTokenizerId(id: String?) {
        prefs.edit().putString(KEY_ACTIVE_TOK, id).apply()
    }

    fun loadDarkTheme(): Boolean = prefs.getBoolean(KEY_DARK_THEME, true)
    fun saveDarkTheme(dark: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_THEME, dark).apply()
    }

    fun loadSamplerConfig(): SamplerConfig = SamplerConfig(
        maxTokens = prefs.getInt(KEY_MAX_TOKENS, 200),
        temperature = prefs.getFloat(KEY_TEMP, 0.65f),
        topK = prefs.getInt(KEY_TOP_K, 40),
        topP = prefs.getFloat(KEY_TOP_P, 0.90f),
        repetitionPenalty = prefs.getFloat(KEY_REP_PEN, 1.12f),
        seed = prefs.getLong(KEY_SEED, 2026L),
    )

    fun loadModelTemperatures(): Map<String, Float> {
        val raw = prefs.getString(KEY_MODEL_TEMPS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, obj.getDouble(key).toFloat().coerceIn(0f, 1.5f))
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun saveModelTemperatures(temps: Map<String, Float>) {
        val obj = JSONObject()
        temps.forEach { (id, temp) ->
            obj.put(id, temp.coerceIn(0f, 1.5f).toDouble())
        }
        prefs.edit().putString(KEY_MODEL_TEMPS, obj.toString()).apply()
    }

    fun saveSamplerConfig(cfg: SamplerConfig) {
        prefs.edit()
            .putInt(KEY_MAX_TOKENS, cfg.maxTokens)
            .putFloat(KEY_TEMP, cfg.temperature)
            .putInt(KEY_TOP_K, cfg.topK)
            .putFloat(KEY_TOP_P, cfg.topP)
            .putFloat(KEY_REP_PEN, cfg.repetitionPenalty)
            .putLong(KEY_SEED, cfg.seed)
            .apply()
    }

    fun importModelFromUri(uri: Uri): ModelArtifact {
        val originalName = resolveDisplayName(uri) ?: "story_model.bin"
        val id = UUID.randomUUID().toString()
        val safeFileName = sanitizeFileName(originalName, fallback = "model.bin")
        val targetFile = uniqueTargetFile(modelsDir, safeFileName)
        val tempFile = File(modelsDir, ".tmp_${id}.bin")
        try {
            copyUriToFile(uri, tempFile)
            val metadata = StoryNativeBridge.inspectModel(tempFile.absolutePath)
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            return ModelArtifact(
                id = id,
                displayName = originalName,
                fileName = targetFile.name,
                absolutePath = targetFile.absolutePath,
                addedAtMs = System.currentTimeMillis(),
                metadata = metadata,
            )
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    fun importTokenizerFromUri(uri: Uri): TokenizerArtifact {
        val originalName = resolveDisplayName(uri) ?: "tokenizer.bin"
        val id = UUID.randomUUID().toString()
        val safeFileName = sanitizeFileName(originalName, fallback = "tokenizer.bin")
        val targetFile = uniqueTargetFile(tokenizersDir, safeFileName)
        val tempFile = File(tokenizersDir, ".tmp_${id}.bin")
        try {
            copyUriToFile(uri, tempFile)
            val metadata = StoryNativeBridge.inspectTokenizer(tempFile.absolutePath)
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            return TokenizerArtifact(
                id = id,
                displayName = originalName,
                fileName = targetFile.name,
                absolutePath = targetFile.absolutePath,
                addedAtMs = System.currentTimeMillis(),
                metadata = metadata,
            )
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    fun quantizeModelToInt8(source: ModelArtifact): ModelArtifact {
        val base = source.displayName.removeSuffix(".bin")
        val newDisplayName = "${base}_q8.bin"
        val id = UUID.randomUUID().toString()
        val targetFile = uniqueTargetFile(modelsDir, sanitizeFileName(newDisplayName, "model_q8.bin"))
        val tempFile = File(modelsDir, ".tmp_q8_${id}.bin")
        try {
            StoryNativeBridge.quantizeModel(source.absolutePath, tempFile.absolutePath)
            val metadata = StoryNativeBridge.inspectModel(tempFile.absolutePath)
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            return ModelArtifact(
                id = id,
                displayName = newDisplayName,
                fileName = targetFile.name,
                absolutePath = targetFile.absolutePath,
                addedAtMs = System.currentTimeMillis(),
                metadata = metadata,
            )
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    fun deleteFile(path: String) {
        runCatching {
            val file = File(path)
            val canonicalBase = context.filesDir.canonicalPath
            if (file.canonicalPath.startsWith(canonicalBase) && file.exists()) {
                file.delete()
            }
        }
    }

    private fun copyUriToFile(uri: Uri, dest: File) {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Could not open selected file stream")
        input.use { src ->
            FileOutputStream(dest).use { out ->
                val buffer = ByteArray(1024 * 1024)
                while (true) {
                    val read = src.read(buffer)
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                }
                out.flush()
            }
        }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            return cursor.getString(idx)?.takeIf { it.isNotBlank() }
                        }
                    }
                }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    private fun sanitizeFileName(raw: String, fallback: String): String {
        val cleaned = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
        val name = cleaned.ifBlank { fallback }
        return if (name.endsWith(".bin", ignoreCase = true)) name else "$name.bin"
    }

    private fun sanitizeGgufFileName(raw: String, fallback: String = Lfm2Constants.MODEL_FILE_NAME): String {
        val cleaned = raw
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_')
        val name = cleaned.ifBlank { fallback }
        return if (name.endsWith(".gguf", ignoreCase = true)) name else "$name.gguf"
    }

    private fun uniqueTargetFile(dir: File, preferredName: String): File {
        var candidate = File(dir, preferredName)
        if (!candidate.exists()) return candidate
        val stem = preferredName.substringBeforeLast('.')
        val ext = preferredName.substringAfterLast('.', "bin")
        var idx = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$idx.$ext")
            idx++
        }
        return candidate
    }

    companion object {
        private const val PREFS_NAME = "storyple_prefs"
        private const val KEY_MODELS = "saved_models_json"
        private const val KEY_TOKENIZERS = "saved_tokenizers_json"
        private const val KEY_ACTIVE_MODEL = "active_model_id"
        private const val KEY_ACTIVE_TOK = "active_tokenizer_id"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_MAX_TOKENS = "sampler_max_tokens"
        private const val KEY_TEMP = "sampler_temp"
        private const val KEY_TOP_K = "sampler_top_k"
        private const val KEY_TOP_P = "sampler_top_p"
        private const val KEY_REP_PEN = "sampler_rep_pen"
        private const val KEY_SEED = "sampler_seed"
        private const val KEY_MODEL_TEMPS = "model_temperatures_json"
        private const val KEY_GGUF_PATH = "gguf_model_path"
        private const val KEY_BITNET_PATH = "bitnet_model_path"
        private const val KEY_ACTIVE_GGUF_ENGINE = "active_gguf_engine"
        private const val KEY_STORY_LANGUAGE = "story_language_code"
        private const val KEY_LFM2_TEMP = "lfm2_temp"
        private const val KEY_LFM2_MIN_P = "lfm2_min_p"
        private const val KEY_LFM2_REP_PEN = "lfm2_rep_pen"
        private const val KEY_LFM2_CTX = "lfm2_ctx_size"
        private const val KEY_LFM2_MAX_TOKENS = "lfm2_max_tokens"
        private const val KEY_LFM2_SEED = "lfm2_seed"
        private const val KEY_BIBLE_CHARACTERS = "story_bible_characters"
        private const val KEY_BIBLE_SETTING = "story_bible_setting"
        private const val KEY_BIBLE_FACTS = "story_bible_facts"
        private const val KEY_SYSTEM_INSTRUCTIONS = "custom_system_instructions"
        private const val KEY_STORY_REGISTER = "story_register_mode"
    }
}
