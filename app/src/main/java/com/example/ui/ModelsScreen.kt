package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Compress
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.BitNetConstants
import com.example.engine.FormatUtils
import com.example.engine.GgufEngineType
import com.example.engine.GgufModelState
import com.example.engine.Lfm2Constants
import com.example.engine.ModelArtifact
import com.example.engine.StoryUiState
import com.example.engine.TokenizerArtifact

@Composable
fun ModelsScreen(
    state: StoryUiState,
    onSelectEngine: (GgufEngineType) -> Unit,
    onDownloadGguf: () -> Unit,
    onCancelGgufDownload: () -> Unit,
    onImportGguf: (Uri) -> Unit,
    onDeleteGguf: () -> Unit,
    onDownloadBitnet: () -> Unit,
    onCancelBitnetDownload: () -> Unit,
    onImportBitnet: (Uri) -> Unit,
    onDeleteBitnet: () -> Unit,
    onImportModel: (Uri) -> Unit,
    onImportTokenizer: (Uri) -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectTokenizer: (String) -> Unit,
    onUpdateModelTemperature: (String, Float) -> Unit,
    onQuantizeModel: (ModelArtifact) -> Unit,
    onDeleteModel: (ModelArtifact) -> Unit,
    onDeleteTokenizer: (TokenizerArtifact) -> Unit,
) {
    val ggufPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) onImportGguf(uri) }

    val bitnetPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) onImportBitnet(uri) }

    val modelPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) onImportModel(uri) }

    val tokenizerPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri -> if (uri != null) onImportTokenizer(uri) }

    var pendingDeleteGguf by remember { mutableStateOf(false) }
    var pendingDeleteBitnet by remember { mutableStateOf(false) }
    var pendingDeleteModel by remember { mutableStateOf<ModelArtifact?>(null) }
    var pendingDeleteTokenizer by remember { mutableStateOf<TokenizerArtifact?>(null) }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SectionHeader(
                    title = "Offline Story Models (GGUF)",
                    meta = "Excluded from APK",
                )
            }

            item {
                GgufModelCard(
                    cardTag = "lfm2_gguf_card",
                    engineLabel = "LFM2-1.2B (llama.cpp)",
                    defaultFileName = Lfm2Constants.MODEL_FILE_NAME,
                    expectedBytes = Lfm2Constants.EXPECTED_MODEL_BYTES,
                    sizeSummary = "731 MB",
                    runtimeTag = "llama.cpp",
                    unavailableMessage = "Native llama.cpp library requires an arm64-v8a device.",
                    ggufState = state.ggufState,
                    isImporting = state.isImportingGguf,
                    engineAvailable = state.lfm2NativeAvailable,
                    isSelected = state.resolvedGgufEngine == GgufEngineType.LFM2,
                    isGenerating = state.isGenerating,
                    downloadTag = "download_gguf_button",
                    cancelTag = "cancel_gguf_download_button",
                    importTag = "import_gguf_button",
                    replaceTag = "replace_gguf_button",
                    deleteTag = "delete_gguf_button",
                    progressTag = "gguf_download_progress",
                    readyBadgeTag = "offline_model_ready_badge",
                    downloadCdRes = R.string.cd_download_model,
                    importCdRes = R.string.cd_import_gguf,
                    onSelect = { onSelectEngine(GgufEngineType.LFM2) },
                    onDownload = onDownloadGguf,
                    onCancelDownload = onCancelGgufDownload,
                    onImport = { ggufPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                    onDelete = { pendingDeleteGguf = true },
                )
            }

            item {
                GgufModelCard(
                    cardTag = "bitnet_gguf_card",
                    engineLabel = "BitNet b1.58-2B-4T (bitnet.cpp)",
                    defaultFileName = BitNetConstants.MODEL_FILE_NAME,
                    expectedBytes = BitNetConstants.EXPECTED_MODEL_BYTES,
                    sizeSummary = "1.19 GB",
                    runtimeTag = "bitnet.cpp · I2_S",
                    unavailableMessage = "Native bitnet.cpp library requires an arm64-v8a device.",
                    ggufState = state.bitnetState,
                    isImporting = state.isImportingBitnet,
                    engineAvailable = state.bitnetNativeAvailable,
                    isSelected = state.resolvedGgufEngine == GgufEngineType.BITNET,
                    isGenerating = state.isGenerating,
                    downloadTag = "download_bitnet_button",
                    cancelTag = "cancel_bitnet_download_button",
                    importTag = "import_bitnet_button",
                    replaceTag = "replace_bitnet_button",
                    deleteTag = "delete_bitnet_button",
                    progressTag = "bitnet_download_progress",
                    readyBadgeTag = "bitnet_model_ready_badge",
                    downloadCdRes = R.string.cd_download_bitnet,
                    importCdRes = R.string.cd_import_bitnet,
                    onSelect = { onSelectEngine(GgufEngineType.BITNET) },
                    onDownload = onDownloadBitnet,
                    onCancelDownload = onCancelBitnetDownload,
                    onImport = { bitnetPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                    onDelete = { pendingDeleteBitnet = true },
                )
            }

            // Legacy StoryPLE .bin Section Divider
            item {
                Spacer(modifier = Modifier.height(6.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(modifier = Modifier.height(6.dp))
                SectionHeader(
                    title = "Legacy .bin Models (Rust Engine)",
                    meta = "${state.models.size} model · ${state.tokenizers.size} tok",
                )
            }

            // Import Actions Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { modelPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                        enabled = !state.isImportingModel && !state.isGenerating && state.nativeAvailable,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .testTag("import_model_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        if (state.isImportingModel) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.UploadFile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import Model", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }

                    FilledTonalButton(
                        onClick = { tokenizerPicker.launch(arrayOf("application/octet-stream", "*/*")) },
                        enabled = !state.isImportingTokenizer && !state.isGenerating && state.nativeAvailable,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .testTag("import_tokenizer_button"),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        if (state.isImportingTokenizer) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.TextFields,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Import Tokenizer", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (state.hasVocabMismatch) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = "Active model vocab (${state.activeModel?.metadata?.vocabSize}) does not match active tokenizer vocab (${state.activeTokenizer?.metadata?.vocabSize}). Select a matching pair.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            // Models Section
            item {
                SectionHeader(
                    title = "Saved Models",
                    meta = "${state.models.size} · G4R_Q4_1",
                )
            }

            if (state.models.isEmpty()) {
                item {
                    EmptyLibraryCard(
                        icon = Icons.Outlined.Psychology,
                        title = "No model imported yet",
                        subtitle = "Pick a compatible .bin checkpoint from device storage. It will be validated by the Rust engine and copied privately into app storage.",
                    )
                }
            } else {
                items(state.models, key = { it.id }) { model ->
                    ModelArtifactCard(
                        model = model,
                        isActive = model.id == state.activeModelId,
                        isQuantizing = state.quantizingModelId == model.id,
                        temperature = state.temperatureFor(model.id),
                        busy = state.isGenerating || state.quantizingModelId != null,
                        onSelect = { onSelectModel(model.id) },
                        onTemperatureChange = { temp -> onUpdateModelTemperature(model.id, temp) },
                        onQuantize = { onQuantizeModel(model) },
                        onDelete = { pendingDeleteModel = model },
                    )
                }
            }

            // Tokenizers Section
            item {
                Spacer(modifier = Modifier.height(4.dp))
                SectionHeader(
                    title = "Saved Tokenizers",
                    meta = "${state.tokenizers.size} · G4T_SP01",
                )
            }

            if (state.tokenizers.isEmpty()) {
                item {
                    EmptyLibraryCard(
                        icon = Icons.Outlined.TextFields,
                        title = "No tokenizer imported yet",
                        subtitle = "Import the matching G4T_SP01 tokenizer (.bin) for your checkpoint to encode prompts and stream text offline.",
                    )
                }
            } else {
                items(state.tokenizers, key = { it.id }) { tok ->
                    TokenizerArtifactCard(
                        tokenizer = tok,
                        isActive = tok.id == state.activeTokenizerId,
                        busy = state.isGenerating,
                        onSelect = { onSelectTokenizer(tok.id) },
                        onDelete = { pendingDeleteTokenizer = tok },
                    )
                }
            }

            // Offline Runtime Diagnostics Card
            item {
                Spacer(modifier = Modifier.height(4.dp))
                RuntimeStatusCard(state = state)
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (pendingDeleteGguf) {
        val ready = state.ggufState as? GgufModelState.Ready
        AlertDialog(
            onDismissRequest = { pendingDeleteGguf = false },
            title = { Text("Remove offline LFM2 model?") },
            text = {
                Text("Delete \"${ready?.fileName ?: Lfm2Constants.MODEL_FILE_NAME}\" (${FormatUtils.formatBytes(ready?.sizeBytes ?: 0L)}) from app storage? You can download or import it again anytime.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteGguf()
                        pendingDeleteGguf = false
                    },
                    modifier = Modifier.testTag("confirm_delete_gguf_button"),
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteGguf = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (pendingDeleteBitnet) {
        val ready = state.bitnetState as? GgufModelState.Ready
        AlertDialog(
            onDismissRequest = { pendingDeleteBitnet = false },
            title = { Text("Remove offline BitNet model?") },
            text = {
                Text("Delete \"${ready?.fileName ?: BitNetConstants.MODEL_FILE_NAME}\" (${FormatUtils.formatBytes(ready?.sizeBytes ?: 0L)}) from app storage? You can download or import it again anytime.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteBitnet()
                        pendingDeleteBitnet = false
                    },
                    modifier = Modifier.testTag("confirm_delete_bitnet_button"),
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteBitnet = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    pendingDeleteModel?.let { model ->
        AlertDialog(
            onDismissRequest = { pendingDeleteModel = null },
            title = { Text("Remove model?") },
            text = {
                Text("Delete \"${model.displayName}\" (${FormatUtils.formatBytes(model.metadata.fileSizeBytes)}) from app storage? Your original file on the phone won't be touched.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteModel(model)
                        pendingDeleteModel = null
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteModel = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    pendingDeleteTokenizer?.let { tok ->
        AlertDialog(
            onDismissRequest = { pendingDeleteTokenizer = null },
            title = { Text("Remove tokenizer?") },
            text = {
                Text("Delete \"${tok.displayName}\" from app storage? Your original file on the phone won't be touched.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteTokenizer(tok)
                        pendingDeleteTokenizer = null
                    },
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteTokenizer = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SectionHeader(title: String, meta: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 2.dp, top = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = meta,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ModelArtifactCard(
    model: ModelArtifact,
    isActive: Boolean,
    isQuantizing: Boolean,
    temperature: Float,
    busy: Boolean,
    onSelect: () -> Unit,
    onTemperatureChange: (Float) -> Unit,
    onQuantize: () -> Unit,
    onDelete: () -> Unit,
) {
    val meta = model.metadata
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(enabled = !busy, onClick = onSelect)
            .testTag("model_card_${model.fileName}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        tonalElevation = if (isActive) 2.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = if (isActive) "Active model" else "Select model",
                    tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                    modifier = Modifier.size(22.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = model.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${FormatUtils.formatParams(meta.totalParams)} params · ${FormatUtils.formatBytes(meta.fileSizeBytes)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FormatPill(text = meta.format, isInt8 = meta.isInt8)
            }

            Text(
                text = "vocab=${meta.vocabSize}  d=${meta.dModel}  L=${meta.nLayers}  Q/KV=${meta.nQHeads}/${meta.nKvHeads}  ff=${meta.dFf}  ple=${meta.dPle}  ctx=${meta.maxSeqLen}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Thermostat,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                text = "Temperature",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = "${String.format(java.util.Locale.US, "%.2f", temperature)} · ${FormatUtils.temperatureLabel(temperature)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Slider(
                        value = temperature.coerceIn(0f, 1.5f),
                        onValueChange = { v -> onTemperatureChange(FormatUtils.normalizeTemperature(v)) },
                        valueRange = 0f..1.5f,
                        enabled = !busy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("model_temp_slider_${model.fileName}"),
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!meta.isInt8) {
                    FilledTonalButton(
                        onClick = onQuantize,
                        enabled = !busy,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("quantize_model_button"),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                    ) {
                        if (isQuantizing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Outlined.Compress,
                                contentDescription = stringResource(R.string.cd_quantize_model),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (isQuantizing) "Quantizing…" else "Quantize INT8")
                    }
                } else {
                    Text(
                        text = if (meta.isGemma4) {
                            "Q4 dense · INT8 emb · Disk-streamed PLE"
                        } else {
                            "Per-row symmetric INT8"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }

                IconButton(
                    onClick = onDelete,
                    enabled = !busy,
                    modifier = Modifier.testTag("delete_model_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_delete_file),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun TokenizerArtifactCard(
    tokenizer: TokenizerArtifact,
    isActive: Boolean,
    busy: Boolean,
    onSelect: () -> Unit,
    onDelete: () -> Unit,
) {
    val meta = tokenizer.metadata
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(enabled = !busy, onClick = onSelect)
            .testTag("tokenizer_card_${tokenizer.fileName}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isActive) 1.5.dp else 1.dp,
            color = if (isActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isActive) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (isActive) "Active tokenizer" else "Select tokenizer",
                tint = if (isActive) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = tokenizer.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (meta.format.equals("G4T_SP01", ignoreCase = true)) {
                        "G4T_SP01 · ${meta.vocabSize} vocab · ${FormatUtils.formatBytes(meta.fileSizeBytes)}"
                    } else {
                        "${meta.format} · ${meta.vocabSize} vocab · ${meta.mergesCount} merges · ${FormatUtils.formatBytes(meta.fileSizeBytes)}"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = onDelete,
                enabled = !busy,
                modifier = Modifier.testTag("delete_tokenizer_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteOutline,
                    contentDescription = stringResource(R.string.cd_delete_file),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun EmptyLibraryCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(28.dp),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun GgufModelCard(
    cardTag: String,
    engineLabel: String,
    defaultFileName: String,
    expectedBytes: Long,
    sizeSummary: String,
    runtimeTag: String,
    unavailableMessage: String,
    ggufState: GgufModelState,
    isImporting: Boolean,
    engineAvailable: Boolean,
    isSelected: Boolean,
    isGenerating: Boolean,
    downloadTag: String,
    cancelTag: String,
    importTag: String,
    replaceTag: String,
    deleteTag: String,
    progressTag: String,
    readyBadgeTag: String,
    downloadCdRes: Int,
    importCdRes: Int,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onImport: () -> Unit,
    onDelete: () -> Unit,
) {
    val isReady = ggufState is GgufModelState.Ready
    val isDownloading = ggufState is GgufModelState.Downloading

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .let { mod ->
                if (isReady && engineAvailable && !isSelected) {
                    mod.clickable(enabled = !isGenerating, onClick = onSelect)
                } else {
                    mod
                }
            }
            .testTag(cardTag),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isReady && isSelected) 2.dp else if (isReady) 1.25.dp else 1.dp,
            color = when {
                isReady && isSelected -> MaterialTheme.colorScheme.primary
                isReady -> MaterialTheme.colorScheme.secondary
                else -> MaterialTheme.colorScheme.outlineVariant
            },
        ),
        tonalElevation = if (isReady) 2.dp else 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = when {
                        isReady && isSelected -> Icons.Rounded.CheckCircle
                        isReady -> Icons.Rounded.OfflinePin
                        else -> Icons.Outlined.Memory
                    },
                    contentDescription = if (isSelected && isReady) "Active engine" else null,
                    tint = when {
                        isReady && isSelected -> MaterialTheme.colorScheme.primary
                        isReady -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.size(24.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = engineLabel,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = when (ggufState) {
                            is GgufModelState.Ready ->
                                "${ggufState.fileName} · ${FormatUtils.formatBytes(ggufState.sizeBytes)}"
                            is GgufModelState.Downloading ->
                                "Downloading from HuggingFace…"
                            is GgufModelState.Error ->
                                ggufState.message
                            is GgufModelState.NotInstalled ->
                                if (ggufState.partialBytes > 0L) {
                                    "Paused at ${FormatUtils.formatMegabytes(ggufState.partialBytes)} · tap to resume"
                                } else {
                                    "~$sizeSummary one-time download or import local .gguf"
                                }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ggufState is GgufModelState.Error) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (isReady) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        },
                        modifier = Modifier.testTag(readyBadgeTag),
                    ) {
                        Text(
                            text = if (isSelected) "Active · Offline Ready" else "Offline Model Ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            maxLines = 1,
                        )
                    }
                }
            }

            if (!engineAvailable) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                ) {
                    Text(
                        text = unavailableMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                    )
                }
            }

            when (ggufState) {
                is GgufModelState.Downloading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        LinearProgressIndicator(
                            progress = { ggufState.progress },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .testTag(progressTag),
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val totalBytes = ggufState.totalBytes.takeIf { it > 0L } ?: expectedBytes
                            Text(
                                text = "${FormatUtils.formatMegabytes(ggufState.downloadedBytes)} / ${FormatUtils.formatMegabytes(totalBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${(ggufState.progress * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        OutlinedButton(
                            onClick = onCancelDownload,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag(cancelTag),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(R.string.cd_cancel_download),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Cancel Download")
                        }
                    }
                }

                is GgufModelState.Ready -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (!isSelected && engineAvailable) {
                            FilledTonalButton(
                                onClick = onSelect,
                                enabled = !isGenerating && !isImporting,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("use_${cardTag}_button"),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                            ) {
                                Text("Use", maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = onImport,
                            enabled = !isImporting && !isGenerating && engineAvailable,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag(replaceTag),
                        ) {
                            if (isImporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = stringResource(importCdRes),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Replace .gguf", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(
                            onClick = onDelete,
                            enabled = !isGenerating && !isImporting,
                            modifier = Modifier.testTag(deleteTag),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = stringResource(R.string.cd_delete_file),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Text(
                        text = "$runtimeTag · 100% offline",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is GgufModelState.NotInstalled, is GgufModelState.Error -> {
                    val isError = ggufState is GgufModelState.Error
                    val partialBytes = when (ggufState) {
                        is GgufModelState.Error -> ggufState.partialBytes
                        is GgufModelState.NotInstalled -> ggufState.partialBytes
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onDownload,
                            enabled = !isImporting && !isDownloading && !isGenerating && engineAvailable,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag(downloadTag),
                        ) {
                            Icon(
                                imageVector = if (isError) Icons.Outlined.Refresh else Icons.Outlined.CloudDownload,
                                contentDescription = stringResource(
                                    if (isError) R.string.cd_retry_download else downloadCdRes,
                                ),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when {
                                    isError -> "Retry Download ($sizeSummary)"
                                    partialBytes > 0L -> "Resume Download ($sizeSummary)"
                                    else -> "Download $defaultFileName ($sizeSummary)"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        FilledTonalButton(
                            onClick = onImport,
                            enabled = !isImporting && !isDownloading && !isGenerating && engineAvailable,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag(importTag),
                        ) {
                            if (isImporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.FolderOpen,
                                    contentDescription = stringResource(importCdRes),
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Import Local .gguf File", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RuntimeStatusCard(state: StoryUiState) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Offline Native Runtime",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Text(
                text = "ABI: ${state.deviceAbi} (arm64-v8a) · llama.cpp: ${if (state.lfm2NativeAvailable) "loaded" else "unavailable"} · bitnet.cpp: ${if (state.bitnetNativeAvailable) "loaded" else "unavailable"} · Rust JNI: ${if (state.nativeAvailable) "loaded" else "unavailable"}",
                style = MaterialTheme.typography.labelSmall,
                color = if (state.lfm2NativeAvailable || state.bitnetNativeAvailable || state.nativeAvailable) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Private app storage used: ${FormatUtils.formatBytes(state.totalStorageBytes)} · 100% offline",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
