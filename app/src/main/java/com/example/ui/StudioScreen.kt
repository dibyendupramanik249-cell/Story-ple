package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.EngineLoadState
import com.example.engine.FormatUtils
import com.example.engine.GenerationStage
import com.example.engine.GgufEngineType
import com.example.engine.GgufModelState
import com.example.engine.Lfm2Config
import com.example.engine.Lfm2Constants
import com.example.engine.SamplerConfig
import com.example.engine.StoryBible
import com.example.engine.StoryLanguage
import com.example.engine.StoryUiState
import com.example.ui.theme.StoryProseStyle
import java.util.Locale

private val StarterPrompts = listOf(
    "A lantern maker discovers a secret doorway beneath the old clocktower.",
    "The rain stopped right as Mira unfolded the silver map.",
    "Every night at midnight, the lighthouse blinked twice toward the forest.",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioScreen(
    state: StoryUiState,
    onPromptChange: (String) -> Unit,
    onGenerate: () -> Unit,
    onContinue: () -> Unit,
    onStop: () -> Unit,
    onClearStory: () -> Unit,
    onToggleStoryBible: () -> Unit,
    onUpdateStoryBible: ((StoryBible) -> StoryBible) -> Unit,
    onClearStoryBible: () -> Unit,
    onOpenModels: () -> Unit,
    onSelectEngine: (GgufEngineType) -> Unit,
    onOpenSampler: () -> Unit,
    onDismissSampler: () -> Unit,
    onUpdateTemperature: (Float) -> Unit,
    onUpdateSampler: ((SamplerConfig) -> SamplerConfig) -> Unit,
    onUpdateLfm2Config: ((Lfm2Config) -> Lfm2Config) -> Unit,
    onSelectLanguage: (StoryLanguage) -> Unit,
    onDownloadLanguagePack: (StoryLanguage) -> Unit,
    onToggleShowOriginalEnglish: () -> Unit,
    onRandomizeSeed: () -> Unit,
    onCopyFeedback: () -> Unit,
) {
    val context = LocalContext.current
    val storyScroll = rememberScrollState()

    LaunchedEffect(state.fullStoryText.length) {
        if (state.isGenerating) {
            storyScroll.animateScrollTo(storyScroll.maxValue)
        }
    }

    val hasStory = state.fullStoryText.isNotEmpty()
    val useGguf = state.resolvedGgufEngine != null
    val readyToRun = state.isAnyEngineReady
    val activeTemperature = if (useGguf) state.lfm2Config.temperature else state.sampler.temperature
    val activeMaxTokens = if (useGguf) state.lfm2Config.maxTokens else state.sampler.maxTokens

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ActiveEngineStrip(
                state = state,
                onClick = onOpenModels,
                onSelectEngine = onSelectEngine,
            )

            StoryBibleCard(
                bible = state.storyBible,
                expanded = state.showStoryBible,
                enabled = !state.isGenerating,
                onToggle = onToggleStoryBible,
                onUpdate = onUpdateStoryBible,
                onClear = onClearStoryBible,
            )

            // Main Story Reading Canvas
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 1.dp,
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    // Canvas header with live stage & telemetry
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            StatusDot(
                                active = state.isGenerating,
                                ready = readyToRun,
                            )
                            Text(
                                text = when {
                                    state.generationStage != GenerationStage.IDLE ->
                                        if (state.generationStage == GenerationStage.WRITING_STORY && state.stats.tokensGenerated > 0) {
                                            "${state.generationStage.label} · ${FormatUtils.formatTokPerSec(state.stats.tokensPerSecond)}"
                                        } else {
                                            state.generationStage.label
                                        }
                                    state.engineState is EngineLoadState.Loading -> "Loading model…"
                                    state.isGenerating -> "Writing story… · ${FormatUtils.formatTokPerSec(state.stats.tokensPerSecond)}"
                                    state.stats.tokensGenerated > 0 ->
                                        "${state.stats.tokensGenerated} TOK · ${FormatUtils.formatSeconds(state.stats.elapsedMs)} · ${FormatUtils.formatTokPerSec(state.stats.tokensPerSecond)}"
                                    else -> "STORY CANVAS · ${state.selectedLanguage.displayName.uppercase(Locale.US)}"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (hasStory) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        copyToClipboard(context, state.fullStoryText)
                                        onCopyFeedback()
                                    },
                                    modifier = Modifier.testTag("copy_story_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ContentCopy,
                                        contentDescription = stringResource(R.string.cd_copy_story),
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                IconButton(
                                    onClick = { shareStory(context, state.fullStoryText) },
                                    modifier = Modifier.testTag("share_story_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Share,
                                        contentDescription = stringResource(R.string.cd_share_story),
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (!state.isGenerating) {
                                    IconButton(
                                        onClick = onClearStory,
                                        modifier = Modifier.testTag("clear_story_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteSweep,
                                            contentDescription = stringResource(R.string.cd_clear_story),
                                            modifier = Modifier.size(20.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        } else {
                            Spacer(modifier = Modifier.height(48.dp))
                        }
                    }

                    // Toggle original English when viewing a translated story
                    AnimatedVisibility(visible = state.canToggleOriginalEnglish) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (state.showOriginalEnglish) {
                                    "Showing original English"
                                } else {
                                    "Translated to ${state.generatedLanguage.displayName}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            FilterChip(
                                selected = state.showOriginalEnglish,
                                onClick = onToggleShowOriginalEnglish,
                                label = {
                                    Text(
                                        text = "Show original English",
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("toggle_original_english_chip"),
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    if (!hasStory && !state.isGenerating) {
                        EmptyStoryCanvas(
                            readyToRun = readyToRun,
                            selectedLanguage = state.selectedLanguage,
                            onOpenModels = onOpenModels,
                            onPickStarter = onPromptChange,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(storyScroll)
                                .padding(horizontal = 20.dp, vertical = 18.dp),
                        ) {
                            StreamingStoryText(
                                text = state.fullStoryText,
                                isStreaming = state.isGenerating,
                                stage = state.generationStage,
                            )
                        }
                    }
                }
            }

            // Prompt Composer Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                tonalElevation = 1.dp,
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StoryLanguageRow(
                        selectedLanguage = state.selectedLanguage,
                        downloadedLanguageCodes = state.downloadedLanguageCodes,
                        downloadingLanguageCode = state.downloadingLanguageCode,
                        enabled = !state.isGenerating,
                        onSelectLanguage = onSelectLanguage,
                        onDownloadLanguagePack = onDownloadLanguagePack,
                    )

                    OutlinedTextField(
                        value = state.prompt,
                        onValueChange = onPromptChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 76.dp, max = 140.dp)
                            .testTag("prompt_input"),
                        placeholder = {
                            Text(
                                text = if (state.selectedLanguage.requiresTranslation) {
                                    "Write a story prompt in ${state.selectedLanguage.displayName}…"
                                } else {
                                    "Write an opening line for your story…"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                        ),
                        enabled = !state.isGenerating,
                        maxLines = 5,
                    )

                    InlineTemperatureControl(
                        temperature = activeTemperature,
                        enabled = !state.isGenerating,
                        onTemperatureChange = onUpdateTemperature,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onOpenSampler,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("open_sampler_button"),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Tune,
                                contentDescription = stringResource(R.string.cd_sampling_settings),
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (useGguf) {
                                    "ctx ${state.lfm2Config.ctxSize} · $activeMaxTokens tok"
                                } else {
                                    "Sampling · $activeMaxTokens tok"
                                },
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        if (state.isGenerating) {
                            Button(
                                onClick = onStop,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("stop_button"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                                contentPadding = PaddingValues(horizontal = 20.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Stop,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Stop")
                            }
                        } else {
                            if (state.canContinueStory) {
                                FilledTonalButton(
                                    onClick = onContinue,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("continue_story_button"),
                                    contentPadding = PaddingValues(horizontal = 14.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                                        contentDescription = stringResource(R.string.cd_continue_story),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Next Beat", maxLines = 1)
                                }
                            }
                            Button(
                                onClick = onGenerate,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("generate_button"),
                                enabled = state.prompt.isNotBlank() && readyToRun,
                                contentPadding = PaddingValues(horizontal = 18.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Send,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Generate", maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    if (state.showSamplerSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissSampler,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            if (useGguf) {
                Lfm2SamplerSheetContent(
                    config = state.lfm2Config,
                    onUpdate = onUpdateLfm2Config,
                    onRandomizeSeed = onRandomizeSeed,
                )
            } else {
                SamplerSheetContent(
                    sampler = state.sampler,
                    maxContextLen = state.activeModel?.metadata?.maxSeqLen ?: 512,
                    onUpdate = onUpdateSampler,
                    onRandomizeSeed = onRandomizeSeed,
                )
            }
        }
    }
}

@Composable
private fun StoryBibleCard(
    bible: StoryBible,
    expanded: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    onUpdate: ((StoryBible) -> StoryBible) -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (bible.hasContent) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .testTag("story_bible_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Book,
                    contentDescription = stringResource(R.string.cd_story_bible),
                    tint = if (bible.hasContent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = if (bible.hasContent) "Story Bible · ${bible.filledCount} pinned" else "Story Bible (optional memory)",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Pinned notes keep character names, pronouns, locations, and objects consistent across scenes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = bible.characters,
                        onValueChange = { txt -> onUpdate { it.copy(characters = txt) } },
                        label = { Text("Characters & pronouns") },
                        placeholder = { Text("Maya (lantern maker, she/her); Leo (brother, he/him)") },
                        singleLine = true,
                        enabled = enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bible_characters_input"),
                    )
                    OutlinedTextField(
                        value = bible.setting,
                        onValueChange = { txt -> onUpdate { it.copy(setting = txt) } },
                        label = { Text("Setting & location") },
                        placeholder = { Text("Clocktower harbor, midnight, heavy rain") },
                        singleLine = true,
                        enabled = enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bible_setting_input"),
                    )
                    OutlinedTextField(
                        value = bible.keyFacts,
                        onValueChange = { txt -> onUpdate { it.copy(keyFacts = txt) } },
                        label = { Text("Key objects & facts") },
                        placeholder = { Text("Silver map in Maya's coat; brass key missing") },
                        singleLine = true,
                        enabled = enabled,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("bible_facts_input"),
                    )
                    if (bible.hasContent) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            TextButton(
                                onClick = onClear,
                                enabled = enabled,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("clear_story_bible_button"),
                            ) {
                                Text("Clear notes")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryLanguageRow(
    selectedLanguage: StoryLanguage,
    downloadedLanguageCodes: Set<String>,
    downloadingLanguageCode: String?,
    enabled: Boolean,
    onSelectLanguage: (StoryLanguage) -> Unit,
    onDownloadLanguagePack: (StoryLanguage) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val isPackReady = !selectedLanguage.requiresTranslation ||
        downloadedLanguageCodes.contains(selectedLanguage.mlKitCode)
    val isDownloadingThis = downloadingLanguageCode == selectedLanguage.mlKitCode

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box {
            Surface(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = enabled) { expanded = true }
                    .testTag("story_language_selector"),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Translate,
                        contentDescription = stringResource(R.string.cd_language_selector),
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = selectedLanguage.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = Icons.Rounded.ArrowDropDown,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            DropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
            ) {
                StoryLanguage.entries.forEach { lang ->
                    val ready = !lang.requiresTranslation || downloadedLanguageCodes.contains(lang.mlKitCode)
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "${lang.displayName} (${lang.nativeName})",
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        },
                        trailingIcon = {
                            if (ready) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Ready offline",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        },
                        onClick = {
                            onSelectLanguage(lang)
                            expanded = false
                        },
                        modifier = Modifier.testTag("lang_option_${lang.code}"),
                    )
                }
            }
        }

        if (selectedLanguage.requiresTranslation) {
            if (isDownloadingThis) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Downloading pack…",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else if (!isPackReady) {
                TextButton(
                    onClick = { onDownloadLanguagePack(selectedLanguage) },
                    enabled = enabled && downloadingLanguageCode == null,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("studio_download_pack_button"),
                    contentPadding = PaddingValues(horizontal = 10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudDownload,
                        contentDescription = stringResource(R.string.cd_download_language_pack),
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Download pack",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OfflinePin,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.secondary,
                    )
                    Text(
                        text = "Pack ready",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveEngineStrip(
    state: StoryUiState,
    onClick: () -> Unit,
    onSelectEngine: (GgufEngineType) -> Unit,
) {
    val activeEngine = state.resolvedGgufEngine
    val ggufReady = when (activeEngine) {
        GgufEngineType.BITNET -> state.bitnetState as? GgufModelState.Ready
        GgufEngineType.LFM2 -> state.ggufState as? GgufModelState.Ready
        null -> null
    }
    val useGguf = activeEngine != null && ggufReady != null
    val bothReady = state.isLfm2ActiveReady && state.isBitnetActiveReady
    val model = state.activeModel
    val tok = state.activeTokenizer
    val hasIssue = !useGguf && (model == null || tok == null || state.hasVocabMismatch || !state.nativeAvailable)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onClick)
            .testTag("active_engine_strip"),
        shape = MaterialTheme.shapes.medium,
        color = if (hasIssue) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        },
        border = BorderStroke(
            1.dp,
            if (hasIssue) MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
            else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = when {
                        hasIssue -> Icons.Rounded.WarningAmber
                        useGguf -> Icons.Rounded.OfflinePin
                        else -> Icons.Outlined.Memory
                    },
                    contentDescription = stringResource(R.string.cd_engine_status),
                    tint = if (hasIssue) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    when {
                        useGguf && ggufReady != null -> {
                            Text(
                                text = ggufReady.fileName.removeSuffix(".gguf"),
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${activeEngine.runtimeName} · ${FormatUtils.formatBytes(ggufReady.sizeBytes)} · ctx ${state.lfm2Config.ctxSize}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        model != null && tok != null -> {
                            Text(
                                text = model.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = if (state.hasVocabMismatch) {
                                    "Vocab mismatch: model ${model.metadata.vocabSize} vs tok ${tok.metadata.vocabSize}"
                                } else {
                                    "${model.metadata.format} · ${FormatUtils.formatParams(model.metadata.totalParams)} · ${tok.metadata.format} ${tok.metadata.vocabSize} · ctx ${model.metadata.maxSeqLen}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.hasVocabMismatch) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        else -> {
                            Text(
                                text = "Offline model required",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = "Tap to download or import LFM2 or BitNet GGUF",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (useGguf) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = activeEngine.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            maxLines = 1,
                        )
                    }
                } else if (model != null && !state.hasVocabMismatch) {
                    FormatPill(
                        text = model.metadata.format,
                        isInt8 = model.metadata.isInt8,
                    )
                }
            }

            if (bothReady) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    GgufEngineType.entries.forEach { engine ->
                        FilterChip(
                            selected = activeEngine == engine,
                            onClick = { onSelectEngine(engine) },
                            enabled = !state.isGenerating,
                            label = {
                                Text(
                                    text = "${engine.label} (${engine.runtimeName})",
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                )
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("engine_chip_${engine.prefValue}"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStoryCanvas(
    readyToRun: Boolean,
    selectedLanguage: StoryLanguage,
    onOpenModels: () -> Unit,
    onPickStarter: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (readyToRun) Icons.Outlined.AutoStories else Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = if (readyToRun) "Ready to write offline" else "Load your offline story model",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (readyToRun) {
                if (selectedLanguage.requiresTranslation) {
                    "Write in ${selectedLanguage.displayName}. StoryPLE translates locally via ML Kit, generates with your offline model, and translates back."
                } else {
                    "Pick a starter below or write a prompt, then tap Generate to create a complete story offline."
                }
            } else {
                "Download LFM2-1.2B (731 MB) or BitNet b1.58-2B (1.19 GB), or import a local .gguf file in Models. No weights are bundled in the APK."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(20.dp))
        if (readyToRun) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StarterPrompts.forEachIndexed { idx, starter ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.medium)
                            .clickable { onPickStarter(starter) }
                            .testTag("starter_prompt_$idx"),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = "“$starter”",
                            style = StoryProseStyle.copy(
                                fontSize = MaterialTheme.typography.bodyMedium.fontSize,
                                lineHeight = MaterialTheme.typography.bodyMedium.lineHeight,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        )
                    }
                }
            }
        } else {
            Button(
                onClick = onOpenModels,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("go_to_models_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.FolderOpen,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Open Models Library")
            }
        }
    }
}

@Composable
private fun StreamingStoryText(
    text: String,
    isStreaming: Boolean,
    stage: GenerationStage,
) {
    val infinite = rememberInfiniteTransition(label = "cursor")
    val cursorAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
        label = "cursor_alpha",
    )

    val primaryColor = MaterialTheme.colorScheme.onSurface
    val cursorColor = MaterialTheme.colorScheme.primary

    val annotated = remember(text, isStreaming, primaryColor, cursorColor) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = primaryColor)) {
                append(text)
            }
            if (isStreaming) {
                withStyle(SpanStyle(color = cursorColor.copy(alpha = cursorAlpha))) {
                    append(if (text.isEmpty()) "▍" else " ▍")
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (text.isNotEmpty()) {
            Text(
                text = annotated,
                style = StoryProseStyle,
            )
        }
        AnimatedVisibility(
            visible = isStreaming && (
                text.isEmpty() ||
                    stage == GenerationStage.TRANSLATING_PROMPT ||
                    stage == GenerationStage.PLANNING_SCENE ||
                    stage == GenerationStage.TRANSLATING_STORY ||
                    stage == GenerationStage.LOADING_MODEL
                ),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = if (stage != GenerationStage.IDLE) stage.label else "Writing story…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusDot(active: Boolean, ready: Boolean) {
    val color = when {
        active -> MaterialTheme.colorScheme.primary
        ready -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outline
    }
    Box(
        modifier = Modifier
            .size(8.dp)
            .alpha(if (active) 1f else 0.9f)
            .background(color, CircleShape),
    )
}

@Composable
fun FormatPill(text: String, isInt8: Boolean) {
    val bg = if (isInt8) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.primaryContainer
    val fg = if (isInt8) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bg,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

private val TemperaturePresets = listOf(
    "Greedy" to 0.0f,
    "Focused" to 0.40f,
    "Balanced" to 0.65f,
    "Creative" to 1.00f,
)

@Composable
private fun InlineTemperatureControl(
    temperature: Float,
    enabled: Boolean,
    onTemperatureChange: (Float) -> Unit,
) {
    val label = FormatUtils.temperatureLabel(temperature)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Thermostat,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Temperature",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
            ) {
                Text(
                    text = "${String.format(Locale.US, "%.2f", temperature)} · $label",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                        .testTag("studio_temperature_value"),
                )
            }
        }

        Slider(
            value = temperature.coerceIn(0f, 1.5f),
            onValueChange = { v -> onTemperatureChange(FormatUtils.normalizeTemperature(v)) },
            valueRange = 0f..1.5f,
            enabled = enabled,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("studio_temperature_slider"),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            TemperaturePresets.forEach { (presetName, presetValue) ->
                val selected = kotlin.math.abs(temperature - presetValue) <= 0.02f
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(enabled = enabled) { onTemperatureChange(presetValue) }
                        .testTag("temp_preset_${presetName.lowercase(Locale.US)}"),
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                    },
                    border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Box(
                        modifier = Modifier.padding(vertical = 8.dp, horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = presetName,
                            style = MaterialTheme.typography.labelSmall,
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
    }
}

@Composable
private fun Lfm2SamplerSheetContent(
    config: Lfm2Config,
    onUpdate: ((Lfm2Config) -> Lfm2Config) -> Unit,
    onRandomizeSeed: () -> Unit,
) {
    val maxTokenUpper = (config.ctxSize - 64).coerceAtLeast(128).toFloat()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "LFM2 Story Parameters",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = "Passed directly to llama.cpp with creative fiction system prompt.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Context Window (ctx_size)",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    Lfm2Constants.DEFAULT_CTX_SIZE to "1024",
                    Lfm2Constants.EXTENDED_CTX_SIZE to "2048",
                ).forEach { (ctxValue, label) ->
                    val selected = config.ctxSize == ctxValue
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onUpdate { it.copy(ctxSize = ctxValue) } }
                            .testTag("sheet_ctx_$ctxValue"),
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
                        },
                        border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "$label tokens",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }

        SliderSettingRow(
            label = "Max Story Tokens",
            valueText = "${config.maxTokens}",
            value = config.maxTokens.toFloat().coerceIn(64f, maxTokenUpper),
            range = 64f..maxTokenUpper,
            onValueChange = { v -> onUpdate { it.copy(maxTokens = v.toInt()) } },
            testTag = "lfm2_slider_max_tokens",
        )

        SliderSettingRow(
            label = "Temperature",
            valueText = if (config.temperature <= 0.01f) "0.00 (Greedy)" else String.format(Locale.US, "%.2f", config.temperature),
            value = config.temperature,
            range = 0f..1.5f,
            onValueChange = { v -> onUpdate { it.copy(temperature = (v * 100).toInt() / 100f) } },
            testTag = "lfm2_slider_temperature",
        )

        SliderSettingRow(
            label = "Min-P",
            valueText = String.format(Locale.US, "%.2f", config.minP),
            value = config.minP,
            range = 0f..0.5f,
            onValueChange = { v -> onUpdate { it.copy(minP = (v * 100).toInt() / 100f) } },
            testTag = "lfm2_slider_min_p",
        )

        SliderSettingRow(
            label = "Repeat Penalty",
            valueText = String.format(Locale.US, "%.2f", config.repeatPenalty),
            value = config.repeatPenalty,
            range = 1.0f..1.35f,
            onValueChange = { v -> onUpdate { it.copy(repeatPenalty = (v * 100).toInt() / 100f) } },
            testTag = "lfm2_slider_rep_penalty",
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = config.seed.toString(),
                onValueChange = { txt ->
                    val parsed = txt.filter { it.isDigit() }.toLongOrNull() ?: 0L
                    onUpdate { it.copy(seed = parsed) }
                },
                label = { Text("RNG Seed") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .testTag("lfm2_seed_input"),
                textStyle = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
            )
            FilledTonalButton(
                onClick = onRandomizeSeed,
                modifier = Modifier
                    .heightIn(min = 52.dp)
                    .testTag("lfm2_randomize_seed_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Casino,
                    contentDescription = stringResource(R.string.cd_random_seed),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Shuffle")
            }
        }
    }
}

@Composable
private fun SamplerSheetContent(
    sampler: SamplerConfig,
    maxContextLen: Int,
    onUpdate: ((SamplerConfig) -> SamplerConfig) -> Unit,
    onRandomizeSeed: () -> Unit,
) {
    val maxTokenUpper = maxContextLen.coerceIn(64, 512).toFloat()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            text = "Sampling Parameters",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = "Passed directly to the Rust Xorshift64* + Top-K/Top-P sampler.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SliderSettingRow(
            label = "Max New Tokens",
            valueText = "${sampler.maxTokens}",
            value = sampler.maxTokens.toFloat().coerceIn(16f, maxTokenUpper),
            range = 16f..maxTokenUpper,
            onValueChange = { v -> onUpdate { it.copy(maxTokens = v.toInt()) } },
            testTag = "slider_max_tokens",
        )

        SliderSettingRow(
            label = "Temperature",
            valueText = if (sampler.temperature <= 0.01f) "0.00 (Greedy)" else String.format(Locale.US, "%.2f", sampler.temperature),
            value = sampler.temperature,
            range = 0f..1.5f,
            onValueChange = { v -> onUpdate { it.copy(temperature = (v * 100).toInt() / 100f) } },
            testTag = "slider_temperature",
        )

        SliderSettingRow(
            label = "Top-K",
            valueText = "${sampler.topK}",
            value = sampler.topK.toFloat(),
            range = 1f..128f,
            onValueChange = { v -> onUpdate { it.copy(topK = v.toInt()) } },
            testTag = "slider_top_k",
        )

        SliderSettingRow(
            label = "Top-P (Nucleus)",
            valueText = String.format(Locale.US, "%.2f", sampler.topP),
            value = sampler.topP,
            range = 0.1f..1.0f,
            onValueChange = { v -> onUpdate { it.copy(topP = (v * 100).toInt() / 100f) } },
            testTag = "slider_top_p",
        )

        SliderSettingRow(
            label = "Repetition Penalty",
            valueText = String.format(Locale.US, "%.2f", sampler.repetitionPenalty),
            value = sampler.repetitionPenalty,
            range = 1.0f..1.5f,
            onValueChange = { v -> onUpdate { it.copy(repetitionPenalty = (v * 100).toInt() / 100f) } },
            testTag = "slider_rep_penalty",
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = sampler.seed.toString(),
                onValueChange = { txt ->
                    val parsed = txt.filter { it.isDigit() }.toLongOrNull() ?: 0L
                    onUpdate { it.copy(seed = parsed) }
                },
                label = { Text("RNG Seed") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .weight(1f)
                    .testTag("seed_input"),
                textStyle = MaterialTheme.typography.labelMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
            )
            FilledTonalButton(
                onClick = onRandomizeSeed,
                modifier = Modifier
                    .heightIn(min = 52.dp)
                    .testTag("randomize_seed_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Casino,
                    contentDescription = stringResource(R.string.cd_random_seed),
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Shuffle")
            }
        }
    }
}

@Composable
private fun SliderSettingRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    testTag: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            modifier = Modifier.testTag(testTag),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}

private fun copyToClipboard(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("StoryPLE Output", text))
}

private fun shareStory(context: Context, text: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(intent, "Share Story"))
}
