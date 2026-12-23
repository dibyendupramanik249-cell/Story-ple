package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DownloadCancelledException
import com.example.data.GgufModelDownloader
import com.example.data.StoryRepository
import com.example.engine.AppTab
import com.example.engine.EngineLoadState
import com.example.engine.FormatUtils
import com.example.engine.GenerationCallback
import com.example.engine.GenerationStage
import com.example.engine.GenerationStats
import com.example.engine.GgufModelState
import com.example.engine.Lfm2Config
import com.example.engine.Lfm2Constants
import com.example.engine.Lfm2NativeBridge
import com.example.engine.ModelArtifact
import com.example.engine.SamplerConfig
import com.example.engine.StoryLanguage
import com.example.engine.StoryNativeBridge
import com.example.engine.StoryUiState
import com.example.engine.TokenizerArtifact
import com.example.engine.TranslationManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors
import kotlin.random.Random

class StoryViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = StoryRepository(application.applicationContext)
    private val ggufDownloader = GgufModelDownloader()
    private val translationManager = TranslationManager()

    // Single-threaded executors serialize native handle lifecycles cleanly
    private val rustExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "StoryPLE-RustEngine").apply { priority = Thread.NORM_PRIORITY }
    }
    private val rustDispatcher = rustExecutor.asCoroutineDispatcher()

    private val lfm2Executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "StoryPLE-LFM2Engine").apply { priority = Thread.NORM_PRIORITY }
    }
    private val lfm2Dispatcher = lfm2Executor.asCoroutineDispatcher()

    private var rustEngineHandle: Long = 0L
    private var loadedRustModelPath: String? = null
    private var loadedRustTokPath: String? = null
    private val rustStopFlag: Long = StoryNativeBridge.createStopFlag()

    private var lfm2EngineHandle: Long = 0L
    private var loadedGgufPath: String? = null
    private var loadedGgufCtxSize: Int = 0
    private val lfm2StopFlag: Long = Lfm2NativeBridge.createStopFlag()

    private var ggufDownloadJob: Job? = null
    private var generationJob: Job? = null

    private val _uiState = MutableStateFlow(StoryUiState())
    val uiState: StateFlow<StoryUiState> = _uiState.asStateFlow()

    init {
        val models = repository.loadModels()
        val tokenizers = repository.loadTokenizers()
        val activeModelId = repository.loadActiveModelId()?.takeIf { id -> models.any { it.id == id } }
            ?: models.firstOrNull()?.id
        val activeTokId = repository.loadActiveTokenizerId()?.takeIf { id -> tokenizers.any { it.id == id } }
            ?: tokenizers.firstOrNull()?.id

        val savedSampler = repository.loadSamplerConfig()
        val savedModelTemps = repository.loadModelTemperatures()
            .filterKeys { id -> models.any { it.id == id } }
        val activeTemp = activeModelId?.let { savedModelTemps[it] } ?: savedSampler.temperature

        val savedLfm2Config = repository.loadLfm2Config()
        val savedLanguage = repository.loadSelectedLanguage()

        val existingGguf = repository.resolveExistingGgufFile()
        val partialBytes = repository.getGgufPartFile().takeIf { it.exists() }?.length() ?: 0L
        val initialGgufState = if (existingGguf != null) {
            GgufModelState.Ready(
                fileName = existingGguf.name,
                path = existingGguf.absolutePath,
                sizeBytes = existingGguf.length(),
            )
        } else {
            GgufModelState.NotInstalled(partialBytes = partialBytes)
        }

        val hasAnyReadyModel = existingGguf != null || (models.isNotEmpty() && tokenizers.isNotEmpty())

        _uiState.value = StoryUiState(
            isDarkTheme = repository.loadDarkTheme(),
            nativeAvailable = StoryNativeBridge.isAvailable,
            nativeError = StoryNativeBridge.loadError,
            lfm2NativeAvailable = Lfm2NativeBridge.isAvailable,
            lfm2NativeError = Lfm2NativeBridge.loadError,
            deviceAbi = Lfm2NativeBridge.primaryAbi(),
            ggufState = initialGgufState,
            lfm2Config = savedLfm2Config,
            selectedLanguage = savedLanguage,
            models = models,
            tokenizers = tokenizers,
            activeModelId = activeModelId,
            activeTokenizerId = activeTokId,
            sampler = savedSampler.copy(temperature = activeTemp),
            modelTemperatures = savedModelTemps,
            currentTab = if (hasAnyReadyModel) AppTab.STUDIO else AppTab.MODELS,
        )

        // Refresh already-downloaded ML Kit packs locally (never auto-downloads anything)
        refreshDownloadedLanguagePacks()
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(currentTab = tab) }
    }

    fun toggleTheme() {
        val next = !_uiState.value.isDarkTheme
        repository.saveDarkTheme(next)
        _uiState.update { it.copy(isDarkTheme = next) }
    }

    fun updatePrompt(text: String) {
        _uiState.update { it.copy(prompt = text) }
    }

    fun setSamplerSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showSamplerSheet = visible) }
    }

    fun toggleShowOriginalEnglish() {
        _uiState.update { it.copy(showOriginalEnglish = !it.showOriginalEnglish) }
    }

    fun selectLanguage(language: StoryLanguage) {
        repository.saveSelectedLanguage(language)
        _uiState.update { it.copy(selectedLanguage = language) }
    }

    fun refreshDownloadedLanguagePacks() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { translationManager.getDownloadedLanguageCodes() }
                .onSuccess { codes ->
                    _uiState.update { it.copy(downloadedLanguageCodes = codes) }
                }
        }
    }

    fun downloadLanguagePack(language: StoryLanguage) {
        if (!language.requiresTranslation) return
        if (_uiState.value.downloadingLanguageCode != null) return
        _uiState.update {
            it.copy(downloadingLanguageCode = language.mlKitCode, errorMessage = null, statusMessage = null)
        }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { translationManager.downloadPack(language) }
            }.onSuccess {
                refreshDownloadedLanguagePacks()
                _uiState.update {
                    it.copy(
                        downloadingLanguageCode = null,
                        downloadedLanguageCodes = it.downloadedLanguageCodes + language.mlKitCode,
                        statusMessage = "${language.displayName} offline pack ready",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        downloadingLanguageCode = null,
                        errorMessage = "Could not download ${language.displayName} pack: ${err.message ?: "check internet connection"}",
                    )
                }
            }
        }
    }

    fun deleteLanguagePack(language: StoryLanguage) {
        if (!language.requiresTranslation) return
        if (_uiState.value.deletingLanguageCode != null) return
        _uiState.update { it.copy(deletingLanguageCode = language.mlKitCode, errorMessage = null) }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { translationManager.deletePack(language) }
            }.onSuccess {
                refreshDownloadedLanguagePacks()
                _uiState.update {
                    it.copy(
                        deletingLanguageCode = null,
                        downloadedLanguageCodes = it.downloadedLanguageCodes - language.mlKitCode,
                        statusMessage = "Deleted ${language.displayName} offline pack",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        deletingLanguageCode = null,
                        errorMessage = "Failed to delete ${language.displayName} pack: ${err.message}",
                    )
                }
            }
        }
    }

    fun updateLfm2Config(transform: (Lfm2Config) -> Lfm2Config) {
        val prev = _uiState.value.lfm2Config
        val raw = transform(prev)
        val updated = raw.copy(
            temperature = FormatUtils.normalizeTemperature(raw.temperature),
            minP = ((raw.minP.coerceIn(0f, 0.95f) * 100f).toInt() / 100f),
            repeatPenalty = ((raw.repeatPenalty.coerceIn(1.0f, 1.5f) * 100f).toInt() / 100f),
            ctxSize = if (raw.ctxSize == Lfm2Constants.EXTENDED_CTX_SIZE) {
                Lfm2Constants.EXTENDED_CTX_SIZE
            } else {
                Lfm2Constants.DEFAULT_CTX_SIZE
            },
            maxTokens = raw.maxTokens.coerceIn(64, raw.ctxSize - 64),
        )
        repository.saveLfm2Config(updated)
        _uiState.update { it.copy(lfm2Config = updated) }
    }

    fun updateActiveTemperature(temperature: Float) {
        val normalized = FormatUtils.normalizeTemperature(temperature)
        if (_uiState.value.isGgufReady) {
            updateLfm2Config { it.copy(temperature = normalized) }
        }
        updateSampler { it.copy(temperature = normalized) }
    }

    fun updateSampler(transform: (SamplerConfig) -> SamplerConfig) {
        val prev = _uiState.value
        val rawUpdated = transform(prev.sampler)
        val updated = rawUpdated.copy(temperature = FormatUtils.normalizeTemperature(rawUpdated.temperature))
        repository.saveSamplerConfig(updated)
        val activeId = prev.activeModelId
        val updatedTemps = if (activeId != null && updated.temperature != prev.sampler.temperature) {
            (prev.modelTemperatures + (activeId to updated.temperature)).also {
                repository.saveModelTemperatures(it)
            }
        } else {
            prev.modelTemperatures
        }
        _uiState.update { it.copy(sampler = updated, modelTemperatures = updatedTemps) }
    }

    fun updateModelTemperature(modelId: String, temperature: Float) {
        val normalized = FormatUtils.normalizeTemperature(temperature)
        val prev = _uiState.value
        val updatedTemps = prev.modelTemperatures + (modelId to normalized)
        repository.saveModelTemperatures(updatedTemps)
        if (prev.activeModelId == modelId) {
            val updatedSampler = prev.sampler.copy(temperature = normalized)
            repository.saveSamplerConfig(updatedSampler)
            _uiState.update {
                it.copy(modelTemperatures = updatedTemps, sampler = updatedSampler)
            }
        } else {
            _uiState.update { it.copy(modelTemperatures = updatedTemps) }
        }
    }

    fun randomizeSeed() {
        val seed = Random.nextLong(1L, 9_999_999L)
        updateLfm2Config { it.copy(seed = seed) }
        updateSampler { it.copy(seed = seed) }
    }

    fun clearStory() {
        _uiState.update {
            it.copy(
                generatedContinuation = "",
                generatedEnglishStory = "",
                generatedTranslatedStory = "",
                generatedLanguage = it.selectedLanguage,
                showOriginalEnglish = false,
                generationStage = GenerationStage.IDLE,
                stats = GenerationStats(),
            )
        }
    }

    fun dismissBannerMessages() {
        _uiState.update { it.copy(errorMessage = null, statusMessage = null) }
    }

    // ---- External GGUF Model Download & Import ----

    fun startGgufDownload() {
        if (_uiState.value.ggufState is GgufModelState.Downloading || _uiState.value.isImportingGguf) return
        val destFile = repository.getDefaultGgufFile()
        val startBytes = repository.getGgufPartFile().takeIf { it.exists() }?.length() ?: 0L
        _uiState.update {
            it.copy(
                ggufState = GgufModelState.Downloading(startBytes, Lfm2Constants.EXPECTED_MODEL_BYTES),
                errorMessage = null,
                statusMessage = null,
            )
        }

        ggufDownloadJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                ggufDownloader.download(
                    url = Lfm2Constants.MODEL_DOWNLOAD_URL,
                    destinationFile = destFile,
                    onProgress = { downloaded, total ->
                        _uiState.update {
                            it.copy(ggufState = GgufModelState.Downloading(downloaded, total))
                        }
                    },
                )
            }.onSuccess { file ->
                repository.saveGgufModelPath(file.absolutePath)
                _uiState.update {
                    it.copy(
                        ggufState = GgufModelState.Ready(
                            fileName = file.name,
                            path = file.absolutePath,
                            sizeBytes = file.length(),
                        ),
                        statusMessage = "Offline Model Ready (${FormatUtils.formatBytes(file.length())})",
                    )
                }
            }.onFailure { err ->
                val partial = repository.getGgufPartFile().takeIf { it.exists() }?.length() ?: 0L
                if (err is DownloadCancelledException || err is CancellationException) {
                    _uiState.update {
                        it.copy(
                            ggufState = GgufModelState.NotInstalled(partialBytes = partial),
                            statusMessage = "Download cancelled",
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            ggufState = GgufModelState.Error(
                                message = err.message ?: "Download failed. Check your connection and retry.",
                                partialBytes = partial,
                            ),
                            errorMessage = err.message ?: "Model download failed",
                        )
                    }
                }
            }
        }
    }

    fun cancelGgufDownload() {
        ggufDownloader.cancel()
        ggufDownloadJob?.cancel()
    }

    fun importGguf(uri: Uri) {
        if (_uiState.value.isImportingGguf || _uiState.value.ggufState is GgufModelState.Downloading) return
        _uiState.update { it.copy(isImportingGguf = true, errorMessage = null, statusMessage = null) }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { repository.importGgufFromUri(uri) }
            }.onSuccess { file ->
                scheduleLfm2Reset()
                _uiState.update {
                    it.copy(
                        isImportingGguf = false,
                        ggufState = GgufModelState.Ready(
                            fileName = file.name,
                            path = file.absolutePath,
                            sizeBytes = file.length(),
                        ),
                        statusMessage = "Imported ${file.name} — Offline Model Ready",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingGguf = false,
                        errorMessage = err.message ?: "Failed to import GGUF file",
                    )
                }
            }
        }
    }

    fun deleteGgufModel() {
        if (_uiState.value.isGenerating) return
        val currentPath = (_uiState.value.ggufState as? GgufModelState.Ready)?.path
        _uiState.update {
            it.copy(
                ggufState = GgufModelState.NotInstalled(0L),
                statusMessage = "Removed offline GGUF model",
            )
        }
        viewModelScope.launch(lfm2Dispatcher) {
            releaseLfm2EngineLocked()
            withContext(Dispatchers.IO) { repository.deleteGgufModel(currentPath) }
        }
    }

    // ---- Legacy StoryPLE .bin Model Management ----

    fun importModel(uri: Uri) {
        if (_uiState.value.isImportingModel) return
        _uiState.update { it.copy(isImportingModel = true, errorMessage = null, statusMessage = null) }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { repository.importModelFromUri(uri) }
            }.onSuccess { artifact ->
                val updated = listOf(artifact) + _uiState.value.models
                repository.saveModels(updated)
                repository.saveActiveModelId(artifact.id)
                _uiState.update {
                    it.copy(
                        isImportingModel = false,
                        models = updated,
                        activeModelId = artifact.id,
                        statusMessage = "Saved ${artifact.displayName} (${artifact.metadata.format})",
                    )
                }
                scheduleRustResetIfNeeded()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingModel = false,
                        errorMessage = err.message ?: "Failed to import model file",
                    )
                }
            }
        }
    }

    fun importTokenizer(uri: Uri) {
        if (_uiState.value.isImportingTokenizer) return
        _uiState.update { it.copy(isImportingTokenizer = true, errorMessage = null, statusMessage = null) }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { repository.importTokenizerFromUri(uri) }
            }.onSuccess { artifact ->
                val updated = listOf(artifact) + _uiState.value.tokenizers
                repository.saveTokenizers(updated)
                repository.saveActiveTokenizerId(artifact.id)
                _uiState.update {
                    it.copy(
                        isImportingTokenizer = false,
                        tokenizers = updated,
                        activeTokenizerId = artifact.id,
                        statusMessage = "Saved tokenizer ${artifact.displayName} (${artifact.metadata.vocabSize} vocab)",
                    )
                }
                scheduleRustResetIfNeeded()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingTokenizer = false,
                        errorMessage = err.message ?: "Failed to import tokenizer file",
                    )
                }
            }
        }
    }

    fun selectModel(id: String) {
        if (_uiState.value.isGenerating) return
        repository.saveActiveModelId(id)
        val state = _uiState.value
        val savedTemp = state.modelTemperatures[id]
        val nextSampler = if (savedTemp != null) {
            state.sampler.copy(temperature = savedTemp).also { repository.saveSamplerConfig(it) }
        } else {
            state.sampler
        }
        _uiState.update { it.copy(activeModelId = id, sampler = nextSampler, errorMessage = null) }
        scheduleRustResetIfNeeded()
    }

    fun selectTokenizer(id: String) {
        if (_uiState.value.isGenerating) return
        repository.saveActiveTokenizerId(id)
        _uiState.update { it.copy(activeTokenizerId = id, errorMessage = null) }
        scheduleRustResetIfNeeded()
    }

    fun deleteModel(model: ModelArtifact) {
        if (_uiState.value.isGenerating) return
        val updated = _uiState.value.models.filterNot { it.id == model.id }
        val newActiveId = if (_uiState.value.activeModelId == model.id) {
            updated.firstOrNull()?.id
        } else {
            _uiState.value.activeModelId
        }
        val updatedTemps = _uiState.value.modelTemperatures - model.id
        repository.saveModels(updated)
        repository.saveActiveModelId(newActiveId)
        repository.saveModelTemperatures(updatedTemps)
        _uiState.update {
            it.copy(
                models = updated,
                activeModelId = newActiveId,
                modelTemperatures = updatedTemps,
                statusMessage = "Removed ${model.displayName}",
            )
        }
        viewModelScope.launch(rustDispatcher) {
            if (loadedRustModelPath == model.absolutePath) releaseRustEngineLocked()
            withContext(Dispatchers.IO) { repository.deleteFile(model.absolutePath) }
        }
    }

    fun deleteTokenizer(tokenizer: TokenizerArtifact) {
        if (_uiState.value.isGenerating) return
        val updated = _uiState.value.tokenizers.filterNot { it.id == tokenizer.id }
        val newActiveId = if (_uiState.value.activeTokenizerId == tokenizer.id) {
            updated.firstOrNull()?.id
        } else {
            _uiState.value.activeTokenizerId
        }
        repository.saveTokenizers(updated)
        repository.saveActiveTokenizerId(newActiveId)
        _uiState.update {
            it.copy(
                tokenizers = updated,
                activeTokenizerId = newActiveId,
                statusMessage = "Removed ${tokenizer.displayName}",
            )
        }
        viewModelScope.launch(rustDispatcher) {
            if (loadedRustTokPath == tokenizer.absolutePath) releaseRustEngineLocked()
            withContext(Dispatchers.IO) { repository.deleteFile(tokenizer.absolutePath) }
        }
    }

    fun quantizeModel(model: ModelArtifact) {
        if (_uiState.value.quantizingModelId != null || _uiState.value.isGenerating) return
        if (model.metadata.isInt8) return
        _uiState.update {
            it.copy(quantizingModelId = model.id, errorMessage = null, statusMessage = null)
        }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { repository.quantizeModelToInt8(model) }
            }.onSuccess { q8Artifact ->
                val updated = listOf(q8Artifact) + _uiState.value.models
                repository.saveModels(updated)
                repository.saveActiveModelId(q8Artifact.id)
                _uiState.update {
                    it.copy(
                        quantizingModelId = null,
                        models = updated,
                        activeModelId = q8Artifact.id,
                        statusMessage = "Quantized & activated ${q8Artifact.displayName}",
                    )
                }
                scheduleRustResetIfNeeded()
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        quantizingModelId = null,
                        errorMessage = err.message ?: "Quantization failed",
                    )
                }
            }
        }
    }

    // ---- Multilingual Offline Story Generation Pipeline ----

    fun startGeneration() {
        val state = _uiState.value
        if (state.isGenerating) return

        val rawPrompt = state.prompt.trim()
        if (rawPrompt.isBlank()) {
            _uiState.update { it.copy(errorMessage = "Enter a story prompt to begin.") }
            return
        }

        val ggufReady = state.ggufState as? GgufModelState.Ready
        if (ggufReady != null && state.lfm2NativeAvailable) {
            startLfm2Pipeline(rawPrompt, ggufReady, state.selectedLanguage, state.lfm2Config)
            return
        }

        if (state.isLegacyReady) {
            startLegacyRustPipeline(rawPrompt, state)
            return
        }

        _uiState.update {
            it.copy(
                currentTab = AppTab.MODELS,
                errorMessage = "Download or import LFM2-1.2B-Q4_K_M.gguf in Models to write offline.",
            )
        }
    }

    private fun startLfm2Pipeline(
        rawPrompt: String,
        ggufReady: GgufModelState.Ready,
        language: StoryLanguage,
        config: Lfm2Config,
    ) {
        Lfm2NativeBridge.resetStop(lfm2StopFlag)
        _uiState.update {
            it.copy(
                isGenerating = true,
                generatedContinuation = "",
                generatedEnglishStory = "",
                generatedTranslatedStory = "",
                generatedLanguage = language,
                showOriginalEnglish = false,
                generationStage = if (language.requiresTranslation) {
                    GenerationStage.TRANSLATING_PROMPT
                } else {
                    GenerationStage.WRITING_STORY
                },
                stats = GenerationStats(),
                errorMessage = null,
                statusMessage = null,
            )
        }

        generationJob = viewModelScope.launch(Dispatchers.IO) {
            val englishBuilder = StringBuilder()
            var lastUiEmitMs = 0L
            var lastOutputBytes = 0
            var lastElapsedMs = 0L

            runCatching {
                // Step 1: Translate prompt -> English off main thread if non-English
                val englishPrompt = if (language.requiresTranslation) {
                    _uiState.update { it.copy(generationStage = GenerationStage.TRANSLATING_PROMPT) }
                    val translated = translationManager.translateToEnglish(rawPrompt, language)
                    refreshDownloadedLanguagePacks()
                    translated
                } else {
                    rawPrompt
                }

                // Step 2: Load LFM2 GGUF model via llama.cpp on dedicated single thread
                val totalTokens = withContext(lfm2Dispatcher) {
                    if (lfm2EngineHandle == 0L ||
                        loadedGgufPath != ggufReady.path ||
                        loadedGgufCtxSize != config.ctxSize
                    ) {
                        _uiState.update {
                            it.copy(
                                generationStage = GenerationStage.LOADING_MODEL,
                                engineState = EngineLoadState.Loading,
                            )
                        }
                        releaseLfm2EngineLocked()
                        lfm2EngineHandle = Lfm2NativeBridge.loadModel(ggufReady.path, config.ctxSize)
                        loadedGgufPath = ggufReady.path
                        loadedGgufCtxSize = config.ctxSize
                        _uiState.update {
                            it.copy(engineState = EngineLoadState.Ready(ggufReady.fileName, "llama.cpp"))
                        }
                    }

                    _uiState.update { it.copy(generationStage = GenerationStage.WRITING_STORY) }

                    Lfm2NativeBridge.generate(
                        engineHandle = lfm2EngineHandle,
                        stopHandle = lfm2StopFlag,
                        systemPrompt = Lfm2Constants.STORY_SYSTEM_PROMPT,
                        userPrompt = englishPrompt,
                        maxTokens = config.maxTokens,
                        temperature = config.temperature,
                        minP = config.minP,
                        repeatPenalty = config.repeatPenalty,
                        seed = config.seed,
                        callback = object : GenerationCallback {
                            override fun onToken(
                                text: String,
                                generatedTokens: Int,
                                outputBytes: Int,
                                elapsedMs: Long,
                            ) {
                                val cleaned = Lfm2Constants.stripControlTokens(text)
                                englishBuilder.append(cleaned)
                                lastOutputBytes = outputBytes
                                lastElapsedMs = elapsedMs
                                if (generatedTokens == 1 || elapsedMs - lastUiEmitMs >= 32L) {
                                    lastUiEmitMs = elapsedMs
                                    val snapshot = Lfm2Constants.stripControlTokens(englishBuilder.toString())
                                    _uiState.update {
                                        it.copy(
                                            generatedEnglishStory = snapshot,
                                            generatedContinuation = snapshot,
                                            stats = GenerationStats(generatedTokens, outputBytes, elapsedMs),
                                        )
                                    }
                                }
                            }
                        },
                    )
                }

                // Step 3: Clean final English prose
                val finalEnglish = Lfm2Constants.stripControlTokens(englishBuilder.toString()).trim()

                // Step 4: Translate English story -> target language off main thread if non-English
                val finalTranslated = if (language.requiresTranslation && finalEnglish.isNotEmpty()) {
                    _uiState.update {
                        it.copy(
                            generatedEnglishStory = finalEnglish,
                            generationStage = GenerationStage.TRANSLATING_STORY,
                            stats = GenerationStats(
                                tokensGenerated = totalTokens.coerceAtLeast(it.stats.tokensGenerated),
                                outputBytes = lastOutputBytes,
                                elapsedMs = lastElapsedMs,
                            ),
                        )
                    }
                    translationManager.translateFromEnglish(finalEnglish, language).trim()
                } else {
                    ""
                }

                Triple(totalTokens, finalEnglish, finalTranslated)
            }.onSuccess { (totalTokens, finalEnglish, finalTranslated) ->
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        generationStage = GenerationStage.IDLE,
                        generatedEnglishStory = finalEnglish,
                        generatedTranslatedStory = finalTranslated,
                        generatedContinuation = finalTranslated.ifEmpty { finalEnglish },
                        showOriginalEnglish = false,
                        stats = GenerationStats(
                            tokensGenerated = totalTokens.coerceAtLeast(it.stats.tokensGenerated),
                            outputBytes = lastOutputBytes,
                            elapsedMs = lastElapsedMs,
                        ),
                    )
                }
            }.onFailure { err ->
                val partialEnglish = Lfm2Constants.stripControlTokens(englishBuilder.toString()).trim()
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        generationStage = GenerationStage.IDLE,
                        generatedEnglishStory = partialEnglish,
                        generatedContinuation = partialEnglish,
                        engineState = EngineLoadState.Error(err.message ?: "Pipeline error"),
                        errorMessage = err.message ?: "Story generation failed",
                    )
                }
            }
        }
    }

    private fun startLegacyRustPipeline(rawPrompt: String, state: StoryUiState) {
        val model = state.activeModel ?: return
        val tokenizer = state.activeTokenizer ?: return
        val sampler = state.sampler
        val language = state.selectedLanguage

        StoryNativeBridge.resetStop(rustStopFlag)
        _uiState.update {
            it.copy(
                isGenerating = true,
                generatedContinuation = "",
                generatedEnglishStory = "",
                generatedTranslatedStory = "",
                generatedLanguage = language,
                showOriginalEnglish = false,
                generationStage = if (language.requiresTranslation) {
                    GenerationStage.TRANSLATING_PROMPT
                } else {
                    GenerationStage.WRITING_STORY
                },
                stats = GenerationStats(),
                errorMessage = null,
                statusMessage = null,
            )
        }

        generationJob = viewModelScope.launch(Dispatchers.IO) {
            val sb = StringBuilder()
            var lastUiEmitMs = 0L
            var lastOutputBytes = 0
            var lastElapsedMs = 0L
            runCatching {
                val englishPrompt = if (language.requiresTranslation) {
                    translationManager.translateToEnglish(rawPrompt, language)
                } else {
                    rawPrompt
                }

                val totalTokens = withContext(rustDispatcher) {
                    if (rustEngineHandle == 0L ||
                        loadedRustModelPath != model.absolutePath ||
                        loadedRustTokPath != tokenizer.absolutePath
                    ) {
                        _uiState.update {
                            it.copy(
                                generationStage = GenerationStage.LOADING_MODEL,
                                engineState = EngineLoadState.Loading,
                            )
                        }
                        releaseRustEngineLocked()
                        rustEngineHandle = StoryNativeBridge.loadEngine(
                            model.absolutePath,
                            tokenizer.absolutePath,
                        )
                        loadedRustModelPath = model.absolutePath
                        loadedRustTokPath = tokenizer.absolutePath
                        _uiState.update {
                            it.copy(engineState = EngineLoadState.Ready(model.displayName, tokenizer.displayName))
                        }
                    }

                    _uiState.update { it.copy(generationStage = GenerationStage.WRITING_STORY) }

                    StoryNativeBridge.generate(
                        engineHandle = rustEngineHandle,
                        stopHandle = rustStopFlag,
                        prompt = englishPrompt,
                        sampler = sampler,
                        callback = object : GenerationCallback {
                            override fun onToken(
                                text: String,
                                generatedTokens: Int,
                                outputBytes: Int,
                                elapsedMs: Long,
                            ) {
                                val cleaned = Lfm2Constants.stripControlTokens(text)
                                sb.append(cleaned)
                                lastOutputBytes = outputBytes
                                lastElapsedMs = elapsedMs
                                if (generatedTokens == 1 || elapsedMs - lastUiEmitMs >= 32L) {
                                    lastUiEmitMs = elapsedMs
                                    val snapshot = sb.toString()
                                    _uiState.update {
                                        it.copy(
                                            generatedEnglishStory = snapshot,
                                            generatedContinuation = snapshot,
                                            stats = GenerationStats(generatedTokens, outputBytes, elapsedMs),
                                        )
                                    }
                                }
                            }
                        },
                    )
                }

                val finalEnglish = Lfm2Constants.stripControlTokens(sb.toString()).trim()
                val finalTranslated = if (language.requiresTranslation && finalEnglish.isNotEmpty()) {
                    _uiState.update { it.copy(generationStage = GenerationStage.TRANSLATING_STORY) }
                    translationManager.translateFromEnglish(finalEnglish, language).trim()
                } else {
                    ""
                }
                Triple(totalTokens, finalEnglish, finalTranslated)
            }.onSuccess { (totalTokens, finalEnglish, finalTranslated) ->
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        generationStage = GenerationStage.IDLE,
                        generatedEnglishStory = finalEnglish,
                        generatedTranslatedStory = finalTranslated,
                        generatedContinuation = finalTranslated.ifEmpty { finalEnglish },
                        showOriginalEnglish = false,
                        stats = GenerationStats(
                            tokensGenerated = totalTokens.coerceAtLeast(it.stats.tokensGenerated),
                            outputBytes = lastOutputBytes,
                            elapsedMs = lastElapsedMs,
                        ),
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isGenerating = false,
                        generationStage = GenerationStage.IDLE,
                        engineState = EngineLoadState.Error(err.message ?: "Engine error"),
                        errorMessage = err.message ?: "Generation failed",
                    )
                }
            }
        }
    }

    fun stopGeneration() {
        Lfm2NativeBridge.triggerStop(lfm2StopFlag)
        StoryNativeBridge.triggerStop(rustStopFlag)
    }

    private fun scheduleLfm2Reset() {
        viewModelScope.launch(lfm2Dispatcher) {
            releaseLfm2EngineLocked()
        }
    }

    private fun releaseLfm2EngineLocked() {
        if (lfm2EngineHandle != 0L) {
            Lfm2NativeBridge.freeModel(lfm2EngineHandle)
            lfm2EngineHandle = 0L
        }
        loadedGgufPath = null
        loadedGgufCtxSize = 0
    }

    private fun scheduleRustResetIfNeeded() {
        val modelPath = _uiState.value.activeModel?.absolutePath
        val tokPath = _uiState.value.activeTokenizer?.absolutePath
        if (loadedRustModelPath != modelPath || loadedRustTokPath != tokPath) {
            _uiState.update { it.copy(engineState = EngineLoadState.Idle) }
            viewModelScope.launch(rustDispatcher) {
                if (loadedRustModelPath != modelPath || loadedRustTokPath != tokPath) {
                    releaseRustEngineLocked()
                }
            }
        }
    }

    private fun releaseRustEngineLocked() {
        if (rustEngineHandle != 0L) {
            StoryNativeBridge.freeEngine(rustEngineHandle)
            rustEngineHandle = 0L
        }
        loadedRustModelPath = null
        loadedRustTokPath = null
    }

    override fun onCleared() {
        super.onCleared()
        ggufDownloader.cancel()
        ggufDownloadJob?.cancel()
        generationJob?.cancel()
        Lfm2NativeBridge.triggerStop(lfm2StopFlag)
        StoryNativeBridge.triggerStop(rustStopFlag)
        translationManager.close()
        lfm2Executor.execute {
            releaseLfm2EngineLocked()
            Lfm2NativeBridge.freeStopFlag(lfm2StopFlag)
        }
        rustExecutor.execute {
            releaseRustEngineLocked()
            StoryNativeBridge.freeStopFlag(rustStopFlag)
        }
        lfm2Executor.shutdown()
        rustExecutor.shutdown()
    }
}
