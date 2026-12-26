package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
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
import com.example.engine.FormatUtils
import com.example.engine.Lfm2Config
import com.example.engine.Lfm2Constants
import com.example.engine.StoryLanguage
import com.example.engine.StoryRegister
import com.example.engine.StoryUiState
import com.example.engine.SystemInstructionPresets
import java.util.Locale

@Composable
fun SettingsScreen(
    state: StoryUiState,
    onSelectLanguage: (StoryLanguage) -> Unit,
    onDownloadLanguagePack: (StoryLanguage) -> Unit,
    onDeleteLanguagePack: (StoryLanguage) -> Unit,
    onRefreshLanguagePacks: () -> Unit,
    onUpdateLfm2Config: ((Lfm2Config) -> Lfm2Config) -> Unit,
    onUpdateCustomInstructions: (String) -> Unit,
    onClearCustomInstructions: () -> Unit,
    onSelectRegister: (StoryRegister) -> Unit,
) {
    var pendingDeletePack by remember { mutableStateOf<StoryLanguage?>(null) }
    val translatableLanguages = remember {
        StoryLanguage.entries.filter { it.requiresTranslation }
    }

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
            // System Instructions & Writing Style
            item {
                SystemInstructionsSettingsCard(
                    customInstructions = state.customSystemInstructions,
                    selectedRegister = state.storyRegister,
                    isTranslationMode = state.selectedLanguage.requiresTranslation,
                    enabled = !state.isGenerating,
                    onUpdateInstructions = onUpdateCustomInstructions,
                    onClearInstructions = onClearCustomInstructions,
                    onSelectRegister = onSelectRegister,
                )
            }

            // LFM2 Context & Generation Defaults
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "LFM2 Engine Settings",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    TextButton(
                        onClick = {
                            onUpdateLfm2Config {
                                Lfm2Config(
                                    temperature = Lfm2Constants.DEFAULT_TEMPERATURE,
                                    minP = Lfm2Constants.DEFAULT_MIN_P,
                                    repeatPenalty = Lfm2Constants.DEFAULT_REPEAT_PENALTY,
                                    ctxSize = Lfm2Constants.DEFAULT_CTX_SIZE,
                                    maxTokens = Lfm2Constants.DEFAULT_MAX_TOKENS,
                                    seed = it.seed,
                                )
                            }
                        },
                        enabled = !state.isGenerating,
                        modifier = Modifier.testTag("reset_lfm2_defaults_button"),
                    ) {
                        Text("Reset Defaults")
                    }
                }
            }

            item {
                Lfm2DefaultsCard(
                    config = state.lfm2Config,
                    enabled = !state.isGenerating,
                    onUpdate = onUpdateLfm2Config,
                )
            }

            // Offline Translation Packs Header
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Offline Language Packs",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                        )
                        Text(
                            text = "Google ML Kit on-device packs · ${state.downloadedLanguageCodes.count { code -> translatableLanguages.any { it.mlKitCode == code } }}/${translatableLanguages.size} downloaded",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = onRefreshLanguagePacks,
                        modifier = Modifier.testTag("refresh_language_packs_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh language packs",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            // English (built-in pivot language)
            item {
                EnglishPivotCard(
                    isSelected = state.selectedLanguage == StoryLanguage.ENGLISH,
                    onSelect = { onSelectLanguage(StoryLanguage.ENGLISH) },
                )
            }

            // Non-English downloadable ML Kit packs
            items(translatableLanguages, key = { it.code }) { language ->
                val isDownloaded = state.downloadedLanguageCodes.contains(language.mlKitCode)
                val isDownloading = state.downloadingLanguageCode == language.mlKitCode
                val isDeleting = state.deletingLanguageCode == language.mlKitCode
                val anyBusy = state.downloadingLanguageCode != null || state.deletingLanguageCode != null

                LanguagePackRowCard(
                    language = language,
                    isSelected = state.selectedLanguage == language,
                    isDownloaded = isDownloaded,
                    isDownloading = isDownloading,
                    isDeleting = isDeleting,
                    disableDownload = anyBusy || state.isGenerating,
                    onSelect = { onSelectLanguage(language) },
                    onDownload = { onDownloadLanguagePack(language) },
                    onDelete = { pendingDeletePack = language },
                )
            }

            // Runtime & Storage Diagnostics
            item {
                Spacer(modifier = Modifier.height(4.dp))
                SettingsRuntimeCard(state = state)
                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }

    pendingDeletePack?.let { lang ->
        AlertDialog(
            onDismissRequest = { pendingDeletePack = null },
            title = { Text("Delete ${lang.displayName} pack?") },
            text = {
                Text("Remove the downloaded on-device translation pack for ${lang.displayName} (${lang.nativeName}) to free up storage? You can download it again anytime when online.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteLanguagePack(lang)
                        pendingDeletePack = null
                    },
                    modifier = Modifier.testTag("confirm_delete_pack_button"),
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeletePack = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SystemInstructionsSettingsCard(
    customInstructions: String,
    selectedRegister: StoryRegister,
    isTranslationMode: Boolean,
    enabled: Boolean,
    onUpdateInstructions: (String) -> Unit,
    onClearInstructions: () -> Unit,
    onSelectRegister: (StoryRegister) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "System Instructions",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (customInstructions.isNotBlank()) {
                    TextButton(
                        onClick = onClearInstructions,
                        enabled = enabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("settings_clear_instructions_button"),
                    ) {
                        Text("Reset")
                    }
                }
            }
            Text(
                text = "Applied to every story and pinned at the end of the prompt to stop small offline models from dropping rules or drifting tone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SystemInstructionPresets.all.forEach { preset ->
                    FilterChip(
                        selected = customInstructions.trim() == preset.instructions.trim(),
                        onClick = { onUpdateInstructions(preset.instructions) },
                        enabled = enabled,
                        label = { Text(preset.label, maxLines = 1) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("settings_preset_${preset.id}"),
                    )
                }
            }
            OutlinedTextField(
                value = customInstructions,
                onValueChange = onUpdateInstructions,
                label = { Text("Custom instructions (optional)") },
                placeholder = { Text("Short sentences. No magic. Keep names explicit.") },
                enabled = enabled,
                minLines = 3,
                maxLines = 5,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_system_instructions_input"),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                text = "Writing Style & Vocabulary",
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                text = if (isTranslationMode) {
                    "Translation mode forces Simple vocabulary for cleaner ML Kit output."
                } else {
                    selectedRegister.subtitle
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StoryRegister.entries.forEach { reg ->
                    FilterChip(
                        selected = selectedRegister == reg,
                        onClick = { onSelectRegister(reg) },
                        enabled = enabled,
                        label = { Text(reg.label, maxLines = 1) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("settings_register_${reg.prefValue}"),
                    )
                }
            }
        }
    }
}

@Composable
private fun Lfm2DefaultsCard(
    config: Lfm2Config,
    enabled: Boolean,
    onUpdate: ((Lfm2Config) -> Lfm2Config) -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Context Window (ctx_size)",
                    style = MaterialTheme.typography.titleSmall,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                listOf(
                    Lfm2Constants.DEFAULT_CTX_SIZE to "1024 (Default)",
                    Lfm2Constants.EXTENDED_CTX_SIZE to "2048 (Extended)",
                ).forEach { (ctxValue, label) ->
                    val selected = config.ctxSize == ctxValue
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = enabled) {
                                onUpdate { it.copy(ctxSize = ctxValue) }
                            }
                            .testTag("settings_ctx_$ctxValue"),
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                        },
                        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Text(
                text = "2048 allows longer stories and prompts but uses more RAM on device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                SamplerStatChip("Temp", String.format(Locale.US, "%.2f", config.temperature))
                SamplerStatChip("Min-P", String.format(Locale.US, "%.2f", config.minP))
                SamplerStatChip("Repeat", String.format(Locale.US, "%.2f", config.repeatPenalty))
                SamplerStatChip("Max Tok", "${config.maxTokens}")
            }
        }
    }
}

@Composable
private fun SamplerStatChip(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
private fun EnglishPivotCard(
    isSelected: Boolean,
    onSelect: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onSelect)
            .testTag("settings_lang_en"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 58.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (isSelected) "Selected language" else "Select English",
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "English",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = "Direct generation · No translation pack needed",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OfflinePin,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        text = "Built-in",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun LanguagePackRowCard(
    language: StoryLanguage,
    isSelected: Boolean,
    isDownloaded: Boolean,
    isDownloading: Boolean,
    isDeleting: Boolean,
    disableDownload: Boolean,
    onSelect: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onSelect)
            .testTag("settings_lang_${language.code}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (isSelected) "Selected language" else "Select ${language.displayName}",
                tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${language.displayName} · ${language.nativeName}",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        isDownloading -> "Downloading offline pack…"
                        isDeleting -> "Removing offline pack…"
                        isDownloaded -> "Ready offline (English pivot)"
                        else -> "Download once (~30 MB) for offline use"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = when {
                        isDownloaded -> MaterialTheme.colorScheme.secondary
                        isDownloading -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            when {
                isDownloading || isDeleting -> {
                    Box(
                        modifier = Modifier.size(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                }
                isDownloaded -> {
                    IconButton(
                        onClick = onDelete,
                        enabled = !disableDownload,
                        modifier = Modifier.testTag("delete_pack_${language.code}"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.DeleteOutline,
                            contentDescription = stringResource(R.string.cd_delete_language_pack),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    FilledTonalButton(
                        onClick = onDownload,
                        enabled = !disableDownload,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("download_pack_${language.code}"),
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = stringResource(R.string.cd_download_language_pack),
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Get", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsRuntimeCard(state: StoryUiState) {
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
                    imageVector = Icons.Outlined.Translate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "100% Offline Multilingual Pipeline",
                    style = MaterialTheme.typography.titleSmall,
                )
            }
            Text(
                text = "Non-English prompts are translated locally to English via ML Kit, processed by LFM2 (llama.cpp) or BitNet (bitnet.cpp), then translated back to your chosen language — zero cloud APIs at runtime.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Memory,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "ABI: ${state.deviceAbi} (arm64-v8a) · llama.cpp: ${if (state.lfm2NativeAvailable) "ready" else "unavailable"} · bitnet.cpp: ${if (state.bitnetNativeAvailable) "ready" else "unavailable"} · Rust JNI: ${if (state.nativeAvailable) "ready" else "unavailable"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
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
                    text = "Models storage used: ${FormatUtils.formatBytes(state.totalStorageBytes)} (weights excluded from APK)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
