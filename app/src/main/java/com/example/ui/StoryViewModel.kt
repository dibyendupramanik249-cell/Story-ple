package com.example.ui

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DownloadCancelledException
import com.example.data.GgufModelDownloader
import com.example.data.StoryRepository
import com.example.engine.AppTab
import com.example.engine.BitNetConstants
import com.example.engine.BitNetNativeBridge
import com.example.engine.ChatMessage
import com.example.engine.ChatRole
import com.example.engine.EngineLoadState
import com.example.engine.FormatUtils
import com.example.engine.GenerationCallback
import com.example.engine.GenerationStage
import com.example.engine.GenerationStats
import com.example.engine.GgufEngineType
import com.example.engine.GgufModelState
import com.example.engine.Lfm2Config
import com.example.engine.Lfm2Constants
import com.example.engine.Lfm2NativeBridge
import com.example.engine.ModelArtifact
import com.example.engine.SamplerConfig
import com.example.engine.StoryBible
import com.example.engine.StoryCoherenceGuard
import com.example.engine.StoryLanguage
import com.example.engine.StoryNativeBridge
import com.example.engine.StoryRegister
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
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.random.Random

class StoryViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = StoryRepository(application.applicationContext)
    private val ggufDownloader = GgufModelDownloader()
    private val bitnetDownloader = GgufModelDownloader()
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

    private val bitnetExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "StoryPLE-BitNetEngine").apply { priority = Thread.NORM_PRIORITY }
    }
    private val bitnetDispatcher = bitnetExecutor.asCoroutineDispatcher()

    private var rustEngineHandle: Long = 0L
    private var loadedRustModelPath: String? = null
    private var loadedRustTokPath: String? = null
    private val rustStopFlag: Long = StoryNativeBridge.createStopFlag()

    private var lfm2EngineHandle: Long = 0L
    private var loadedGgufPath: String? = null
    private var loadedGgufCtxSize: Int = 0
    private val lfm2StopFlag: Long = Lfm2NativeBridge.createStopFlag()

    private var bitnetEngineHandle: Long = 0L
    private var loadedBitnetPath: String? = null
    private var loadedBitnetCtxSize: Int = 0
    private val bitnetStopFlag: Long = BitNetNativeBridge.createStopFlag()

    private var ggufDownloadJob: Job? = null
    private var bitnetDownloadJob: Job? = null
    private var generationJob: Job? = null
    @Volatile
    private var generationStopRequested: Boolean = false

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
        val savedStoryBible = repository.loadStoryBible()
        val savedSystemInstructions = repository.loadCustomSystemInstructions()
        val savedRegister = repository.loadStoryRegister()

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

        val existingBitnet = repository.resolveExistingBitnetFile()
        val bitnetPartialBytes = repository.getBitnetPartFile().takeIf { it.exists() }?.length() ?: 0L
        val initialBitnetState = if (existingBitnet != null) {
            GgufModelState.Ready(
                fileName = existingBitnet.name,
                path = existingBitnet.absolutePath,
                sizeBytes = existingBitnet.length(),
            )
        } else {
            GgufModelState.NotInstalled(partialBytes = bitnetPartialBytes)
        }

        val savedActiveEngine = repository.loadActiveGgufEngine()
        val hasAnyReadyModel = existingGguf != null ||
            existingBitnet != null ||
            (models.isNotEmpty() && tokenizers.isNotEmpty())

        _uiState.value = StoryUiState(
            isDarkTheme = repository.loadDarkTheme(),
            nativeAvailable = StoryNativeBridge.isAvailable,
            nativeError = StoryNativeBridge.loadError,
            lfm2NativeAvailable = Lfm2NativeBridge.isAvailable,
            lfm2NativeError = Lfm2NativeBridge.loadError,
            bitnetNativeAvailable = BitNetNativeBridge.isAvailable,
            bitnetNativeError = BitNetNativeBridge.loadError,
            deviceAbi = Lfm2NativeBridge.primaryAbi(),
            activeGgufEngine = savedActiveEngine,
            ggufState = initialGgufState,
            bitnetState = initialBitnetState,
            lfm2Config = savedLfm2Config,
            selectedLanguage = savedLanguage,
            storyBible = savedStoryBible,
            customSystemInstructions = savedSystemInstructions,
            storyRegister = savedRegister,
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

    fun toggleStoryBible() {
        _uiState.update { it.copy(showStoryBible = !it.showStoryBible) }
    }

    fun updateStoryBible(transform: (StoryBible) -> StoryBible) {
        val updated = transform(_uiState.value.storyBible)
        repository.saveStoryBible(updated)
        _uiState.update { it.copy(storyBible = updated) }
    }

    fun clearStoryBible() {
        val empty = StoryBible()
        repository.saveStoryBible(empty)
        _uiState.update { it.copy(storyBible = empty, statusMessage = "Story Bible cleared") }
    }

    fun setInstructionsSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showInstructionsSheet = visible) }
    }

    fun updateCustomSystemInstructions(text: String) {
        repository.saveCustomSystemInstructions(text)
        _uiState.update { it.copy(customSystemInstructions = text) }
    }

    fun clearCustomSystemInstructions() {
        repository.saveCustomSystemInstructions("")
        _uiState.update {
            it.copy(
                customSystemInstructions = "",
                statusMessage = "System instructions reset to default",
            )
        }
    }

    fun selectStoryRegister(register: StoryRegister) {
        repository.saveStoryRegister(register)
        _uiState.update { it.copy(storyRegister = register) }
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
        if (_uiState.value.resolvedGgufEngine != null) {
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
        if (_uiState.value.isGenerating) return
        _uiState.update {
            it.copy(
                chatMessages = emptyList(),
                activeStreamingMessageId = null,
                hiddenWorldState = "",
                generatedContinuation = "",
                generatedEnglishStory = "",
                generatedTranslatedStory = "",
                generatedLanguage = it.selectedLanguage,
                showOriginalEnglish = false,
                loopGuardTriggered = false,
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
                statusMessage = "Removed offline LFM2 GGUF model",
            )
        }
        viewModelScope.launch(lfm2Dispatcher) {
            releaseLfm2EngineLocked()
            withContext(Dispatchers.IO) { repository.deleteGgufModel(currentPath) }
        }
    }

    // ---- External BitNet 1.58-bit GGUF Model Download & Import ----

    fun selectActiveGgufEngine(engine: GgufEngineType) {
        if (_uiState.value.isGenerating) return
        repository.saveActiveGgufEngine(engine)
        _uiState.update {
            it.copy(
                activeGgufEngine = engine,
                statusMessage = "Active engine: ${engine.label} (${engine.runtimeName})",
            )
        }
    }

    fun startBitnetDownload() {
        if (_uiState.value.bitnetState is GgufModelState.Downloading || _uiState.value.isImportingBitnet) return
        val destFile = repository.getDefaultBitnetFile()
        val startBytes = repository.getBitnetPartFile().takeIf { it.exists() }?.length() ?: 0L
        _uiState.update {
            it.copy(
                bitnetState = GgufModelState.Downloading(startBytes, BitNetConstants.EXPECTED_MODEL_BYTES),
                errorMessage = null,
                statusMessage = null,
            )
        }

        bitnetDownloadJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                bitnetDownloader.download(
                    url = BitNetConstants.MODEL_DOWNLOAD_URL,
                    destinationFile = destFile,
                    onProgress = { downloaded, total ->
                        _uiState.update {
                            it.copy(bitnetState = GgufModelState.Downloading(downloaded, total))
                        }
                    },
                )
            }.onSuccess { file ->
                repository.saveBitnetModelPath(file.absolutePath)
                repository.saveActiveGgufEngine(GgufEngineType.BITNET)
                _uiState.update {
                    it.copy(
                        activeGgufEngine = GgufEngineType.BITNET,
                        bitnetState = GgufModelState.Ready(
                            fileName = file.name,
                            path = file.absolutePath,
                            sizeBytes = file.length(),
                        ),
                        statusMessage = "BitNet Offline Model Ready (${FormatUtils.formatBytes(file.length())})",
                    )
                }
            }.onFailure { err ->
                val partial = repository.getBitnetPartFile().takeIf { it.exists() }?.length() ?: 0L
                if (err is DownloadCancelledException || err is CancellationException) {
                    _uiState.update {
                        it.copy(
                            bitnetState = GgufModelState.NotInstalled(partialBytes = partial),
                            statusMessage = "BitNet download cancelled",
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            bitnetState = GgufModelState.Error(
                                message = err.message ?: "Download failed. Check your connection and retry.",
                                partialBytes = partial,
                            ),
                            errorMessage = err.message ?: "BitNet download failed",
                        )
                    }
                }
            }
        }
    }

    fun cancelBitnetDownload() {
        bitnetDownloader.cancel()
        bitnetDownloadJob?.cancel()
    }

    fun importBitnet(uri: Uri) {
        if (_uiState.value.isImportingBitnet || _uiState.value.bitnetState is GgufModelState.Downloading) return
        _uiState.update { it.copy(isImportingBitnet = true, errorMessage = null, statusMessage = null) }
        viewModelScope.launch {
            runCatching {
                withContext(Dispatchers.IO) { repository.importBitnetFromUri(uri) }
            }.onSuccess { file ->
                scheduleBitnetReset()
                repository.saveActiveGgufEngine(GgufEngineType.BITNET)
                _uiState.update {
                    it.copy(
                        isImportingBitnet = false,
                        activeGgufEngine = GgufEngineType.BITNET,
                        bitnetState = GgufModelState.Ready(
                            fileName = file.name,
                            path = file.absolutePath,
                            sizeBytes = file.length(),
                        ),
                        statusMessage = "Imported ${file.name} — BitNet Offline Model Ready",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isImportingBitnet = false,
                        errorMessage = err.message ?: "Failed to import BitNet GGUF file",
                    )
                }
            }
        }
    }

    fun deleteBitnetModel() {
        if (_uiState.value.isGenerating) return
        val currentPath = (_uiState.value.bitnetState as? GgufModelState.Ready)?.path
        _uiState.update {
            it.copy(
                bitnetState = GgufModelState.NotInstalled(0L),
                statusMessage = "Removed offline BitNet GGUF model",
            )
        }
        viewModelScope.launch(bitnetDispatcher) {
            releaseBitnetEngineLocked()
            withContext(Dispatchers.IO) { repository.deleteBitnetModel(currentPath) }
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

        val resolvedEngine = state.resolvedGgufEngine
        val readyModel = when (resolvedEngine) {
            GgufEngineType.BITNET -> state.bitnetState as? GgufModelState.Ready
            GgufEngineType.LFM2 -> state.ggufState as? GgufModelState.Ready
            null -> null
        }
        if (resolvedEngine != null && readyModel != null) {
            startGgufPipeline(
                engine = resolvedEngine,
                rawPrompt = rawPrompt,
                ggufReady = readyModel,
                language = state.selectedLanguage,
                config = state.lfm2Config,
                storyBible = state.storyBible,
                previousEnglishStory = "",
                isContinuation = false,
            )
            return
        }

        if (state.isLegacyReady) {
            startLegacyRustPipeline(
                rawPrompt = rawPrompt,
                state = state,
                previousEnglishStory = "",
                isContinuation = false,
            )
            return
        }

        _uiState.update {
            it.copy(
                currentTab = AppTab.MODELS,
                errorMessage = "Download or import LFM2 or BitNet GGUF in Models to write offline.",
            )
        }
    }

    fun continueStory() {
        val state = _uiState.value
        if (state.isGenerating) return
        val existingEnglish = state.generatedEnglishStory.ifBlank { state.generatedContinuation }.trim()
        if (existingEnglish.isEmpty()) {
            startGeneration()
            return
        }

        val direction = state.prompt.trim()
        val resolvedEngine = state.resolvedGgufEngine
        val readyModel = when (resolvedEngine) {
            GgufEngineType.BITNET -> state.bitnetState as? GgufModelState.Ready
            GgufEngineType.LFM2 -> state.ggufState as? GgufModelState.Ready
            null -> null
        }
        if (resolvedEngine != null && readyModel != null) {
            startGgufPipeline(
                engine = resolvedEngine,
                rawPrompt = direction,
                ggufReady = readyModel,
                language = state.selectedLanguage,
                config = state.lfm2Config,
                storyBible = state.storyBible,
                previousEnglishStory = existingEnglish,
                isContinuation = true,
            )
            return
        }

        if (state.isLegacyReady) {
            startLegacyRustPipeline(
                rawPrompt = direction,
                state = state,
                previousEnglishStory = existingEnglish,
                isContinuation = true,
            )
            return
        }
    }

    private suspend fun translateBibleToEnglish(
        bible: StoryBible,
        language: StoryLanguage,
    ): StoryBible {
        if (!language.requiresTranslation || !bible.hasContent) return bible
        return StoryBible(
            characters = if (bible.characters.isNotBlank()) {
                translationManager.translateToEnglish(bible.characters, language)
            } else "",
            setting = if (bible.setting.isNotBlank()) {
                translationManager.translateToEnglish(bible.setting, language)
            } else "",
            keyFacts = if (bible.keyFacts.isNotBlank()) {
                translationManager.translateToEnglish(bible.keyFacts, language)
            } else "",
        )
    }

    private fun stripTokensFor(engine: GgufEngineType, text: String): String =
        if (engine == GgufEngineType.BITNET) {
            BitNetConstants.stripControlTokens(text)
        } else {
            Lfm2Constants.stripControlTokens(text)
        }

    private fun startGgufPipeline(
        engine: GgufEngineType,
        rawPrompt: String,
        ggufReady: GgufModelState.Ready,
        language: StoryLanguage,
        config: Lfm2Config,
        storyBible: StoryBible,
        previousEnglishStory: String,
        isContinuation: Boolean,
    ) {
        val isBitnet = engine == GgufEngineType.BITNET
        val activeStopFlag = if (isBitnet) bitnetStopFlag else lfm2StopFlag
        val activeDispatcher = if (isBitnet) bitnetDispatcher else lfm2Dispatcher
        if (isBitnet) {
            BitNetNativeBridge.resetStop(activeStopFlag)
        } else {
            Lfm2NativeBridge.resetStop(activeStopFlag)
        }
        generationStopRequested = false

        val snapshotState = _uiState.value
        val previousWorldState = if (isContinuation) snapshotState.hiddenWorldState else ""
        val previousTranslatedStory = if (isContinuation) snapshotState.generatedTranslatedStory else ""
        val customInstructions = snapshotState.customSystemInstructions
        val register = snapshotState.storyRegister
        val willRunScenePlan = rawPrompt.isNotBlank()

        val userBubbleText = when {
            rawPrompt.isNotBlank() -> rawPrompt
            isContinuation -> "Continue with the next beat"
            else -> ""
        }
        val userMsgId = UUID.randomUUID().toString()
        val assistantMsgId = UUID.randomUUID().toString()
        val initialMessages = buildList {
            if (isContinuation) addAll(snapshotState.chatMessages)
            if (userBubbleText.isNotBlank()) {
                add(
                    ChatMessage(
                        id = userMsgId,
                        role = ChatRole.USER,
                        text = userBubbleText,
                        language = language,
                        isContinuation = isContinuation,
                    ),
                )
            }
            add(
                ChatMessage(
                    id = assistantMsgId,
                    role = ChatRole.ASSISTANT,
                    text = "",
                    language = language,
                    isStreaming = true,
                    engineLabel = "${engine.label} (${engine.runtimeName})",
                    isContinuation = isContinuation,
                ),
            )
        }

        _uiState.update {
            it.copy(
                prompt = "",
                isGenerating = true,
                chatMessages = initialMessages,
                activeStreamingMessageId = assistantMsgId,
                hiddenWorldState = previousWorldState,
                generatedContinuation = if (isContinuation) it.generatedContinuation else "",
                generatedEnglishStory = if (isContinuation) previousEnglishStory else "",
                generatedTranslatedStory = if (isContinuation) previousTranslatedStory else "",
                generatedLanguage = language,
                showOriginalEnglish = false,
                loopGuardTriggered = false,
                generationStage = when {
                    language.requiresTranslation && (rawPrompt.isNotBlank() || storyBible.hasContent) ->
                        GenerationStage.TRANSLATING_PROMPT
                    willRunScenePlan ->
                        GenerationStage.PLANNING_SCENE
                    else ->
                        GenerationStage.WRITING_STORY
                },
                stats = GenerationStats(),
                errorMessage = null,
                statusMessage = null,
            )
        }

        generationJob = viewModelScope.launch(Dispatchers.IO) {
            val beatBuilder = StringBuilder()
            var lastUiEmitMs = 0L
            var lastLoopCheckMs = 0L
            var lastOutputBytes = 0
            var lastElapsedMs = 0L
            var loopStopped = false
            var trimmedLoopBeat: String? = null
            var updatedWorldState = previousWorldState
            var sawUnclosedThink = false
            var lastRawGenerated = 0

            runCatching {
                val englishPrompt = if (language.requiresTranslation && rawPrompt.isNotBlank()) {
                    _uiState.update { it.copy(generationStage = GenerationStage.TRANSLATING_PROMPT) }
                    val translated = translationManager.translateToEnglish(rawPrompt, language)
                    refreshDownloadedLanguagePacks()
                    translated
                } else {
                    rawPrompt
                }

                val englishBible = if (language.requiresTranslation && storyBible.hasContent) {
                    _uiState.update { it.copy(generationStage = GenerationStage.TRANSLATING_PROMPT) }
                    val translatedBible = translateBibleToEnglish(storyBible, language)
                    refreshDownloadedLanguagePacks()
                    translatedBible
                } else {
                    storyBible
                }

                if (isBitnet && lfm2EngineHandle != 0L) {
                    withContext(lfm2Dispatcher) { releaseLfm2EngineLocked() }
                } else if (!isBitnet && bitnetEngineHandle != 0L) {
                    withContext(bitnetDispatcher) { releaseBitnetEngineLocked() }
                }

                val totalTokens = withContext(activeDispatcher) {
                    val needsLoad = if (isBitnet) {
                        bitnetEngineHandle == 0L ||
                            loadedBitnetPath != ggufReady.path ||
                            loadedBitnetCtxSize != config.ctxSize
                    } else {
                        lfm2EngineHandle == 0L ||
                            loadedGgufPath != ggufReady.path ||
                            loadedGgufCtxSize != config.ctxSize
                    }
                    if (needsLoad) {
                        _uiState.update {
                            it.copy(
                                generationStage = GenerationStage.LOADING_MODEL,
                                engineState = EngineLoadState.Loading,
                            )
                        }
                        if (isBitnet) {
                            releaseBitnetEngineLocked()
                            bitnetEngineHandle = BitNetNativeBridge.loadModel(ggufReady.path, config.ctxSize)
                            loadedBitnetPath = ggufReady.path
                            loadedBitnetCtxSize = config.ctxSize
                        } else {
                            releaseLfm2EngineLocked()
                            lfm2EngineHandle = Lfm2NativeBridge.loadModel(ggufReady.path, config.ctxSize)
                            loadedGgufPath = ggufReady.path
                            loadedGgufCtxSize = config.ctxSize
                        }
                        _uiState.update {
                            it.copy(engineState = EngineLoadState.Ready(ggufReady.fileName, engine.runtimeName))
                        }
                    }

                    fun runNativeGenerate(
                        systemPrompt: String,
                        userPrompt: String,
                        maxTokens: Int,
                        temperature: Float,
                        minP: Float,
                        repeatPenalty: Float,
                        callback: GenerationCallback,
                    ): Int = if (isBitnet) {
                        BitNetNativeBridge.generate(
                            engineHandle = bitnetEngineHandle,
                            stopHandle = activeStopFlag,
                            systemPrompt = systemPrompt,
                            userPrompt = userPrompt,
                            maxTokens = maxTokens,
                            temperature = temperature,
                            minP = minP,
                            repeatPenalty = repeatPenalty,
                            seed = config.seed,
                            callback = callback,
                        )
                    } else {
                        Lfm2NativeBridge.generate(
                            engineHandle = lfm2EngineHandle,
                            stopHandle = activeStopFlag,
                            systemPrompt = systemPrompt,
                            userPrompt = userPrompt,
                            maxTokens = maxTokens,
                            temperature = temperature,
                            minP = minP,
                            repeatPenalty = repeatPenalty,
                            seed = config.seed,
                            callback = callback,
                        )
                    }

                    // Pass 1 (hidden): extract World State card + pronoun-free 2-sentence plan
                    val effectivePrompt = englishPrompt.ifBlank { rawPrompt }
                    val resolvedPrompt = if (effectivePrompt.isNotBlank()) {
                        _uiState.update { it.copy(generationStage = GenerationStage.PLANNING_SCENE) }
                        val planBuilder = StringBuilder()
                        val planCallback = object : GenerationCallback {
                            override fun onToken(
                                text: String,
                                generatedTokens: Int,
                                outputBytes: Int,
                                elapsedMs: Long,
                            ) {
                                // Keep Pass 1 strictly hidden from UI state and chat bubbles
                                planBuilder.append(stripTokensFor(engine, text))
                            }
                        }
                        val pass1Prompt = StoryCoherenceGuard.buildScenePlanPrompt(
                            userPrompt = effectivePrompt,
                            previousWorldState = previousWorldState,
                            bible = englishBible,
                        )
                        Log.d("StoryPLE", "PASS1_PROMPT: $pass1Prompt")
                        runNativeGenerate(
                            systemPrompt = Lfm2Constants.SCENE_PLAN_SYSTEM_PROMPT,
                            userPrompt = pass1Prompt,
                            maxTokens = Lfm2Constants.SCENE_PLAN_MAX_TOKENS.coerceAtMost(config.ctxSize - 64),
                            temperature = Lfm2Constants.SCENE_PLAN_TEMPERATURE,
                            minP = Lfm2Constants.SCENE_PLAN_MIN_P,
                            repeatPenalty = Lfm2Constants.SCENE_PLAN_REPEAT_PENALTY,
                            callback = planCallback,
                        )
                        if (generationStopRequested) {
                            return@withContext 0
                        }
                        val cleanPlan = StoryCoherenceGuard.stripReasoningTags(
                            stripTokensFor(engine, planBuilder.toString()),
                        )
                        updatedWorldState = StoryCoherenceGuard.extractWorldState(cleanPlan, previousWorldState)
                        StoryCoherenceGuard.resolveScenePlan(
                            rawPlan = cleanPlan,
                            fallbackPrompt = effectivePrompt,
                        )
                    } else {
                        effectivePrompt
                    }

                    val isTranslationMode = language.requiresTranslation
                    val effectiveRegister = if (isTranslationMode) StoryRegister.SIMPLE else register
                    val pass2SystemPrompt = StoryCoherenceGuard.buildPass2SystemPrompt(
                        isTranslationMode = isTranslationMode,
                        register = effectiveRegister,
                        customInstructions = customInstructions,
                    )
                    val structuredPrompt = StoryCoherenceGuard.buildGroundedPass2Prompt(
                        resolvedPlan = resolvedPrompt,
                        originalUserPrompt = effectivePrompt,
                        bible = englishBible,
                        worldState = updatedWorldState,
                        previousEnglishStory = previousEnglishStory,
                        isContinuation = isContinuation,
                        ctxSize = config.ctxSize,
                        register = effectiveRegister,
                        isTranslationMode = isTranslationMode,
                        customInstructions = customInstructions,
                    )
                    val pass2Temperature = if (isTranslationMode) {
                        Lfm2Constants.TRANSLATION_STORY_TEMPERATURE
                    } else {
                        Lfm2Constants.ENGLISH_STORY_TEMPERATURE
                    }
                    val pass2MaxTokens = Lfm2Constants.TWO_PASS_THINKING_MAX_TOKENS
                        .coerceAtMost((config.ctxSize - 64).coerceAtLeast(64))

                    // Pass 2 (visible): stream grounded story into the assistant chat bubble
                    _uiState.update { it.copy(generationStage = GenerationStage.WRITING_STORY) }

                    val callback = object : GenerationCallback {
                        override fun onToken(
                            text: String,
                            generatedTokens: Int,
                            outputBytes: Int,
                            elapsedMs: Long,
                        ) {
                            val cleaned = stripTokensFor(engine, text)
                            beatBuilder.append(cleaned)
                            lastOutputBytes = outputBytes
                            lastElapsedMs = elapsedMs
                            lastRawGenerated = generatedTokens

                            val fullStrippedTokens = stripTokensFor(engine, beatBuilder.toString())
                            val thinkingNow = StoryCoherenceGuard.isInsideUnclosedThink(fullStrippedTokens)
                            val withoutThink = StoryCoherenceGuard.stripReasoningTags(fullStrippedTokens)

                            if (!loopStopped && elapsedMs - lastLoopCheckMs >= 160L && withoutThink.length >= 64) {
                                lastLoopCheckMs = elapsedMs
                                val check = StoryCoherenceGuard.checkForLoop(withoutThink)
                                if (check.isLooping) {
                                    loopStopped = true
                                    trimmedLoopBeat = check.trimmedText
                                    if (isBitnet) {
                                        BitNetNativeBridge.triggerStop(activeStopFlag)
                                    } else {
                                        Lfm2NativeBridge.triggerStop(activeStopFlag)
                                    }
                                    return
                                }
                            }

                            if (generatedTokens == 1 || elapsedMs - lastUiEmitMs >= 32L) {
                                lastUiEmitMs = elapsedMs
                                val beatSnapshot = StoryCoherenceGuard.stripLeakedScaffoldHeaders(withoutThink)
                                val combinedSnapshot = if (isContinuation) {
                                    StoryCoherenceGuard.stitchContinuation(previousEnglishStory, beatSnapshot)
                                } else {
                                    beatSnapshot
                                }
                                val nextStage = if (thinkingNow && beatSnapshot.isEmpty()) {
                                    GenerationStage.THINKING
                                } else {
                                    GenerationStage.WRITING_STORY
                                }
                                _uiState.update { current ->
                                    current.copy(
                                        generationStage = nextStage,
                                        chatMessages = current.chatMessages.map { msg ->
                                            if (msg.id == assistantMsgId) {
                                                msg.copy(
                                                    text = beatSnapshot,
                                                    englishText = beatSnapshot,
                                                    tokensGenerated = generatedTokens,
                                                    elapsedMs = elapsedMs,
                                                )
                                            } else {
                                                msg
                                            }
                                        },
                                        generatedEnglishStory = combinedSnapshot,
                                        generatedContinuation = combinedSnapshot,
                                        stats = GenerationStats(generatedTokens, outputBytes, elapsedMs),
                                    )
                                }
                            }
                        }
                    }

                    val firstPassTokens = runNativeGenerate(
                        systemPrompt = pass2SystemPrompt,
                        userPrompt = structuredPrompt,
                        maxTokens = pass2MaxTokens,
                        temperature = pass2Temperature,
                        minP = config.minP,
                        repeatPenalty = config.repeatPenalty,
                        callback = callback,
                    )

                    val firstPassRaw = stripTokensFor(engine, beatBuilder.toString())
                    val firstPassVisible = StoryCoherenceGuard.stripLeakedScaffoldHeaders(
                        StoryCoherenceGuard.stripReasoningTags(firstPassRaw),
                    ).trim()
                    sawUnclosedThink = StoryCoherenceGuard.isInsideUnclosedThink(firstPassRaw)
                    Log.d(
                        "StoryPLE",
                        "PASS2_DONE tokens=$firstPassTokens rawLen=${firstPassRaw.length} visibleLen=${firstPassVisible.length} unclosedThink=$sawUnclosedThink",
                    )

                    // If Pass 2 spent its budget inside <think> and produced no visible story,
                    // retry once with a compact prompt to free context tokens for the story.
                    if (firstPassVisible.isEmpty() && !generationStopRequested && firstPassRaw.isNotBlank()) {
                        beatBuilder.setLength(0)
                        lastUiEmitMs = 0L
                        lastLoopCheckMs = 0L
                        loopStopped = false
                        trimmedLoopBeat = null
                        _uiState.update { it.copy(generationStage = GenerationStage.WRITING_STORY) }
                        val compactPrompt = if (effectivePrompt.isNotBlank()) {
                            "Write a short grounded story ending on a complete sentence about: $effectivePrompt"
                        } else {
                            "Continue the story in a few grounded sentences ending on a complete sentence."
                        }
                        val retryTokens = runNativeGenerate(
                            systemPrompt = "You are a concise grounded storyteller. Keep any internal thinking very brief (under 2 short lines), then immediately write the story prose.",
                            userPrompt = compactPrompt,
                            maxTokens = pass2MaxTokens,
                            temperature = pass2Temperature,
                            minP = config.minP,
                            repeatPenalty = config.repeatPenalty,
                            callback = callback,
                        )
                        val retryRaw = stripTokensFor(engine, beatBuilder.toString())
                        sawUnclosedThink = StoryCoherenceGuard.isInsideUnclosedThink(retryRaw)
                        Log.d(
                            "StoryPLE",
                            "PASS2_RETRY_DONE tokens=$retryTokens rawLen=${retryRaw.length} unclosedThink=$sawUnclosedThink",
                        )
                        retryTokens
                    } else {
                        firstPassTokens
                    }
                }

                val cleanedAfterStrip = StoryCoherenceGuard.stripReasoningTags(
                    stripTokensFor(engine, beatBuilder.toString()),
                ).trim()
                if (generationStopRequested && cleanedAfterStrip.isEmpty()) {
                    return@runCatching Triple(0, "", "")
                }

                val rawBeat = trimmedLoopBeat ?: cleanedAfterStrip
                val headerCleanedBeat = StoryCoherenceGuard.stripLeakedScaffoldHeaders(rawBeat)
                val finalBeatCheck = if (!loopStopped) StoryCoherenceGuard.checkForLoop(headerCleanedBeat) else null
                val loopTrimmedBeat = when {
                    finalBeatCheck != null && finalBeatCheck.isLooping -> {
                        loopStopped = true
                        finalBeatCheck.trimmedText
                    }
                    else -> headerCleanedBeat
                }.trim()
                val cleanBeat = StoryCoherenceGuard.trimToLastCompleteSentence(loopTrimmedBeat)

                val beatTranslated = if (language.requiresTranslation && cleanBeat.isNotEmpty()) {
                    _uiState.update { current ->
                        val stitchedEnglishPreview = if (isContinuation) {
                            StoryCoherenceGuard.stitchContinuation(previousEnglishStory, cleanBeat)
                        } else {
                            cleanBeat
                        }
                        current.copy(
                            generatedEnglishStory = stitchedEnglishPreview,
                            generationStage = GenerationStage.TRANSLATING_STORY,
                            chatMessages = current.chatMessages.map { msg ->
                                if (msg.id == assistantMsgId) {
                                    msg.copy(text = cleanBeat, englishText = cleanBeat)
                                } else {
                                    msg
                                }
                            },
                            stats = GenerationStats(
                                tokensGenerated = totalTokens.coerceAtLeast(current.stats.tokensGenerated),
                                outputBytes = lastOutputBytes,
                                elapsedMs = lastElapsedMs,
                            ),
                        )
                    }
                    translationManager.translateFromEnglish(cleanBeat, language).trim()
                } else {
                    ""
                }

                Triple(totalTokens, cleanBeat, beatTranslated)
            }.onSuccess { (totalTokens, cleanBeat, beatTranslated) ->
                val stoppedEmpty = generationStopRequested && cleanBeat.isEmpty()
                val failedEmpty = !generationStopRequested && cleanBeat.isEmpty()
                val dropEmptyBubble = stoppedEmpty || failedEmpty
                val emptyError = if (failedEmpty) {
                    if (sawUnclosedThink) {
                        "Model spent all tokens inside <think> before writing the story ($lastRawGenerated tok). Raise Context Size to 2048 in sampler settings or switch to a non-thinking model."
                    } else {
                        "Model returned blank output ($lastRawGenerated tok). Try generating again or raising Context Size in sampler settings."
                    }
                } else {
                    null
                }
                val finalEnglish = when {
                    dropEmptyBubble -> if (isContinuation) previousEnglishStory else ""
                    isContinuation -> StoryCoherenceGuard.stitchContinuation(previousEnglishStory, cleanBeat)
                    else -> cleanBeat
                }
                val finalTranslated = when {
                    dropEmptyBubble -> previousTranslatedStory
                    isContinuation && previousTranslatedStory.isNotBlank() && beatTranslated.isNotBlank() ->
                        "$previousTranslatedStory\n\n$beatTranslated"
                    else -> beatTranslated
                }
                _uiState.update { current ->
                    val updatedMsgs = if (dropEmptyBubble) {
                        current.chatMessages.filterNot {
                            it.id == assistantMsgId || (stoppedEmpty && it.id == userMsgId)
                        }
                    } else {
                        current.chatMessages.map { msg ->
                            if (msg.id == assistantMsgId) {
                                msg.copy(
                                    text = beatTranslated.ifEmpty { cleanBeat },
                                    englishText = cleanBeat,
                                    translatedText = beatTranslated,
                                    isStreaming = false,
                                    loopTrimmed = loopStopped,
                                    tokensGenerated = totalTokens.coerceAtLeast(current.stats.tokensGenerated),
                                    elapsedMs = lastElapsedMs,
                                )
                            } else {
                                msg
                            }
                        }
                    }
                    current.copy(
                        isGenerating = false,
                        activeStreamingMessageId = null,
                        generationStage = GenerationStage.IDLE,
                        hiddenWorldState = if (dropEmptyBubble) previousWorldState else updatedWorldState,
                        chatMessages = updatedMsgs,
                        generatedEnglishStory = finalEnglish,
                        generatedTranslatedStory = finalTranslated,
                        generatedContinuation = finalTranslated.ifEmpty { finalEnglish },
                        showOriginalEnglish = false,
                        loopGuardTriggered = loopStopped,
                        errorMessage = emptyError,
                        statusMessage = if (loopStopped) "Loop guard trimmed repetition cleanly" else null,
                        stats = GenerationStats(
                            tokensGenerated = totalTokens.coerceAtLeast(current.stats.tokensGenerated),
                            outputBytes = lastOutputBytes,
                            elapsedMs = lastElapsedMs,
                        ),
                    )
                }
            }.onFailure { err ->
                val rawBeat = StoryCoherenceGuard.stripLeakedScaffoldHeaders(
                    trimmedLoopBeat ?: StoryCoherenceGuard.stripReasoningTags(
                        stripTokensFor(engine, beatBuilder.toString()),
                    ).trim(),
                )
                val fallbackEnglish = if (isContinuation) {
                    StoryCoherenceGuard.stitchContinuation(previousEnglishStory, rawBeat)
                } else {
                    rawBeat
                }
                _uiState.update { current ->
                    current.copy(
                        isGenerating = false,
                        activeStreamingMessageId = null,
                        generationStage = GenerationStage.IDLE,
                        chatMessages = current.chatMessages.mapNotNull { msg ->
                            when {
                                msg.id == assistantMsgId && rawBeat.isBlank() -> null
                                msg.id == assistantMsgId -> msg.copy(
                                    text = rawBeat,
                                    englishText = rawBeat,
                                    isStreaming = false,
                                    loopTrimmed = loopStopped,
                                )
                                else -> msg
                            }
                        },
                        generatedEnglishStory = fallbackEnglish,
                        generatedContinuation = fallbackEnglish,
                        loopGuardTriggered = loopStopped,
                        engineState = EngineLoadState.Error(err.message ?: "Pipeline error"),
                        errorMessage = err.message ?: "Story generation failed",
                    )
                }
            }
        }
    }

    private fun startLegacyRustPipeline(
        rawPrompt: String,
        state: StoryUiState,
        previousEnglishStory: String,
        isContinuation: Boolean,
    ) {
        val model = state.activeModel ?: return
        val tokenizer = state.activeTokenizer ?: return
        val sampler = state.sampler
        val language = state.selectedLanguage
        val storyBible = state.storyBible

        StoryNativeBridge.resetStop(rustStopFlag)
        val previousTranslatedStory = if (isContinuation) state.generatedTranslatedStory else ""
        val userBubbleText = when {
            rawPrompt.isNotBlank() -> rawPrompt
            isContinuation -> "Continue with the next beat"
            else -> ""
        }
        val userMsgId = UUID.randomUUID().toString()
        val assistantMsgId = UUID.randomUUID().toString()
        val initialMessages = buildList {
            if (isContinuation) addAll(state.chatMessages)
            if (userBubbleText.isNotBlank()) {
                add(
                    ChatMessage(
                        id = userMsgId,
                        role = ChatRole.USER,
                        text = userBubbleText,
                        language = language,
                        isContinuation = isContinuation,
                    ),
                )
            }
            add(
                ChatMessage(
                    id = assistantMsgId,
                    role = ChatRole.ASSISTANT,
                    text = "",
                    language = language,
                    isStreaming = true,
                    engineLabel = model.displayName,
                    isContinuation = isContinuation,
                ),
            )
        }
        _uiState.update {
            it.copy(
                prompt = "",
                isGenerating = true,
                chatMessages = initialMessages,
                activeStreamingMessageId = assistantMsgId,
                generatedContinuation = if (isContinuation) it.generatedContinuation else "",
                generatedEnglishStory = if (isContinuation) previousEnglishStory else "",
                generatedTranslatedStory = if (isContinuation) previousTranslatedStory else "",
                generatedLanguage = language,
                showOriginalEnglish = false,
                loopGuardTriggered = false,
                generationStage = if (language.requiresTranslation && (rawPrompt.isNotBlank() || storyBible.hasContent)) {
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
            var lastLoopCheckMs = 0L
            var lastOutputBytes = 0
            var lastElapsedMs = 0L
            var loopStopped = false
            var trimmedLoopBeat: String? = null

            runCatching {
                val englishPrompt = if (language.requiresTranslation && rawPrompt.isNotBlank()) {
                    translationManager.translateToEnglish(rawPrompt, language)
                } else {
                    rawPrompt
                }
                val englishBible = translateBibleToEnglish(storyBible, language)
                val structuredPrompt = StoryCoherenceGuard.buildUserPrompt(
                    prompt = englishPrompt,
                    bible = englishBible,
                    previousEnglishStory = previousEnglishStory,
                    isContinuation = isContinuation,
                    ctxSize = model.metadata.maxSeqLen,
                )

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
                        prompt = structuredPrompt,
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

                                if (!loopStopped && elapsedMs - lastLoopCheckMs >= 160L && sb.length >= 64) {
                                    lastLoopCheckMs = elapsedMs
                                    val check = StoryCoherenceGuard.checkForLoop(
                                        StoryCoherenceGuard.stripReasoningTags(sb.toString()),
                                    )
                                    if (check.isLooping) {
                                        loopStopped = true
                                        trimmedLoopBeat = check.trimmedText
                                        StoryNativeBridge.triggerStop(rustStopFlag)
                                        return
                                    }
                                }

                                if (generatedTokens == 1 || elapsedMs - lastUiEmitMs >= 32L) {
                                    lastUiEmitMs = elapsedMs
                                    val beatSnapshot = StoryCoherenceGuard.stripReasoningTags(sb.toString())
                                    val combined = if (isContinuation) {
                                        StoryCoherenceGuard.stitchContinuation(previousEnglishStory, beatSnapshot)
                                    } else {
                                        beatSnapshot
                                    }
                                    _uiState.update { current ->
                                        current.copy(
                                            chatMessages = current.chatMessages.map { msg ->
                                                if (msg.id == assistantMsgId) {
                                                    msg.copy(
                                                        text = beatSnapshot,
                                                        englishText = beatSnapshot,
                                                        tokensGenerated = generatedTokens,
                                                        elapsedMs = elapsedMs,
                                                    )
                                                } else {
                                                    msg
                                                }
                                            },
                                            generatedEnglishStory = combined,
                                            generatedContinuation = combined,
                                            stats = GenerationStats(generatedTokens, outputBytes, elapsedMs),
                                        )
                                    }
                                }
                            }
                        },
                    )
                }

                val rawBeat = trimmedLoopBeat ?: StoryCoherenceGuard.stripReasoningTags(
                    Lfm2Constants.stripControlTokens(sb.toString()),
                ).trim()
                val finalBeatCheck = if (!loopStopped) StoryCoherenceGuard.checkForLoop(rawBeat) else null
                val loopTrimmedBeat = when {
                    finalBeatCheck != null && finalBeatCheck.isLooping -> {
                        loopStopped = true
                        finalBeatCheck.trimmedText
                    }
                    else -> rawBeat
                }.trim()
                val cleanBeat = StoryCoherenceGuard.trimToLastCompleteSentence(loopTrimmedBeat)

                val beatTranslated = if (language.requiresTranslation && cleanBeat.isNotEmpty()) {
                    _uiState.update { it.copy(generationStage = GenerationStage.TRANSLATING_STORY) }
                    translationManager.translateFromEnglish(cleanBeat, language).trim()
                } else {
                    ""
                }
                Triple(totalTokens, cleanBeat, beatTranslated)
            }.onSuccess { (totalTokens, cleanBeat, beatTranslated) ->
                val finalEnglish = if (isContinuation) {
                    StoryCoherenceGuard.stitchContinuation(previousEnglishStory, cleanBeat)
                } else {
                    cleanBeat
                }
                val finalTranslated = if (isContinuation && previousTranslatedStory.isNotBlank() && beatTranslated.isNotBlank()) {
                    "$previousTranslatedStory\n\n$beatTranslated"
                } else {
                    beatTranslated
                }
                _uiState.update { current ->
                    current.copy(
                        isGenerating = false,
                        activeStreamingMessageId = null,
                        generationStage = GenerationStage.IDLE,
                        chatMessages = current.chatMessages.map { msg ->
                            if (msg.id == assistantMsgId) {
                                msg.copy(
                                    text = beatTranslated.ifEmpty { cleanBeat },
                                    englishText = cleanBeat,
                                    translatedText = beatTranslated,
                                    isStreaming = false,
                                    loopTrimmed = loopStopped,
                                    tokensGenerated = totalTokens.coerceAtLeast(current.stats.tokensGenerated),
                                    elapsedMs = lastElapsedMs,
                                )
                            } else {
                                msg
                            }
                        },
                        generatedEnglishStory = finalEnglish,
                        generatedTranslatedStory = finalTranslated,
                        generatedContinuation = finalTranslated.ifEmpty { finalEnglish },
                        showOriginalEnglish = false,
                        loopGuardTriggered = loopStopped,
                        statusMessage = if (loopStopped) "Loop guard trimmed repetition cleanly" else null,
                        stats = GenerationStats(
                            tokensGenerated = totalTokens.coerceAtLeast(current.stats.tokensGenerated),
                            outputBytes = lastOutputBytes,
                            elapsedMs = lastElapsedMs,
                        ),
                    )
                }
            }.onFailure { err ->
                _uiState.update { current ->
                    current.copy(
                        isGenerating = false,
                        activeStreamingMessageId = null,
                        generationStage = GenerationStage.IDLE,
                        chatMessages = current.chatMessages.filterNot { it.id == assistantMsgId && it.text.isBlank() }
                            .map { msg -> if (msg.id == assistantMsgId) msg.copy(isStreaming = false) else msg },
                        loopGuardTriggered = loopStopped,
                        engineState = EngineLoadState.Error(err.message ?: "Engine error"),
                        errorMessage = err.message ?: "Generation failed",
                    )
                }
            }
        }
    }

    fun stopGeneration() {
        generationStopRequested = true
        Lfm2NativeBridge.triggerStop(lfm2StopFlag)
        BitNetNativeBridge.triggerStop(bitnetStopFlag)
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

    private fun scheduleBitnetReset() {
        viewModelScope.launch(bitnetDispatcher) {
            releaseBitnetEngineLocked()
        }
    }

    private fun releaseBitnetEngineLocked() {
        if (bitnetEngineHandle != 0L) {
            BitNetNativeBridge.freeModel(bitnetEngineHandle)
            bitnetEngineHandle = 0L
        }
        loadedBitnetPath = null
        loadedBitnetCtxSize = 0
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
        bitnetDownloader.cancel()
        ggufDownloadJob?.cancel()
        bitnetDownloadJob?.cancel()
        generationJob?.cancel()
        Lfm2NativeBridge.triggerStop(lfm2StopFlag)
        BitNetNativeBridge.triggerStop(bitnetStopFlag)
        StoryNativeBridge.triggerStop(rustStopFlag)
        translationManager.close()
        lfm2Executor.execute {
            releaseLfm2EngineLocked()
            Lfm2NativeBridge.freeStopFlag(lfm2StopFlag)
        }
        bitnetExecutor.execute {
            releaseBitnetEngineLocked()
            BitNetNativeBridge.freeStopFlag(bitnetStopFlag)
        }
        rustExecutor.execute {
            releaseRustEngineLocked()
            StoryNativeBridge.freeStopFlag(rustStopFlag)
        }
        lfm2Executor.shutdown()
        bitnetExecutor.shutdown()
        rustExecutor.shutdown()
    }
}
