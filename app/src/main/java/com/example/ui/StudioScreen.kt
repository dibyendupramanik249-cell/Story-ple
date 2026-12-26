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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteSweep
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.OfflinePin
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.engine.ChatMessage
import com.example.engine.ChatRole
import com.example.engine.FormatUtils
import com.example.engine.GenerationStage
import com.example.engine.GgufEngineType
import com.example.engine.GgufModelState
import com.example.engine.Lfm2Config
import com.example.engine.SamplerConfig
import com.example.engine.StoryBible
import com.example.engine.StoryLanguage
import com.example.engine.StoryRegister
import com.example.engine.StoryUiState
import com.example.ui.theme.StoryProseStyle

private val StarterPrompts = listOf(
    "A lantern maker finds a brass key hidden inside an old clocktower.",
    "Maya hands Leo a silver map before the harbor storm begins.",
    "At midnight, the lighthouse blinks twice toward the quiet pine forest.",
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
    onOpenInstructions: () -> Unit,
    onDismissInstructions: () -> Unit,
    onUpdateCustomInstructions: (String) -> Unit,
    onClearCustomInstructions: () -> Unit,
    onSelectRegister: (StoryRegister) -> Unit,
    onUpdateStoryBible: ((StoryBible) -> StoryBible) -> Unit,
    onClearStoryBible: () -> Unit,
    onOpenModels: () -> Unit,
    onSelectEngine: (GgufEngineType) -> Unit,
    onOpenSampler: () -> Unit,
    onDismissSampler: () -> Unit,
    onUpdateSampler: ((SamplerConfig) -> SamplerConfig) -> Unit,
    onUpdateLfm2Config: ((Lfm2Config) -> Lfm2Config) -> Unit,
    onSelectLanguage: (StoryLanguage) -> Unit,
    onDownloadLanguagePack: (StoryLanguage) -> Unit,
    onToggleShowOriginalEnglish: () -> Unit,
    onRandomizeSeed: () -> Unit,
    onCopyFeedback: () -> Unit,
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val useGguf = state.resolvedGgufEngine != null
    val readyToRun = state.isAnyEngineReady
    val hasMessages = state.chatMessages.isNotEmpty()
    val lastMessageTextLen = state.chatMessages.lastOrNull()?.text?.length ?: 0

    LaunchedEffect(state.chatMessages.size, lastMessageTextLen, state.generationStage) {
        if (state.chatMessages.isNotEmpty()) {
            val targetIdx = state.chatMessages.lastIndex
            if (state.isGenerating) {
                listState.scrollToItem(targetIdx)
            } else {
                listState.animateScrollToItem(targetIdx)
            }
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 780.dp),
        ) {
            // Compact single-row chatbot top strip
            StudioTopBarStrip(
                state = state,
                onOpenModels = onOpenModels,
                onSelectEngine = onSelectEngine,
                onSelectLanguage = onSelectLanguage,
                onOpenInstructions = onOpenInstructions,
                onClearStory = onClearStory,
            )

            HorizontalDivider(
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
            )

            // Main spacious chat thread
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                if (!hasMessages) {
                    EmptyChatWelcome(
                        readyToRun = readyToRun,
                        selectedLanguage = state.selectedLanguage,
                        hasCustomInstructions = state.customSystemInstructions.isNotBlank(),
                        onOpenModels = onOpenModels,
                        onOpenInstructions = onOpenInstructions,
                        onPickStarter = onPromptChange,
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        items(state.chatMessages, key = { it.id }) { message ->
                            if (message.role == ChatRole.USER) {
                                UserChatBubble(text = message.text)
                            } else {
                                AssistantChatBubble(
                                    message = message,
                                    stage = if (message.isStreaming) state.generationStage else GenerationStage.IDLE,
                                    showOriginalEnglish = state.showOriginalEnglish,
                                    onToggleOriginalEnglish = onToggleShowOriginalEnglish,
                                    onCopy = {
                                        copyToClipboard(
                                            context,
                                            message.displayText(state.showOriginalEnglish),
                                        )
                                        onCopyFeedback()
                                    },
                                    onShare = {
                                        shareStory(
                                            context,
                                            message.displayText(state.showOriginalEnglish),
                                        )
                                    },
                                )
                            }
                        }
                        item(key = "bottom_spacer") {
                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }
                }
            }

            // Slim quick-action chips row (only shown when useful)
            StudioQuickChipsRow(
                state = state,
                onContinue = onContinue,
                onOpenInstructions = onOpenInstructions,
                onDownloadLanguagePack = onDownloadLanguagePack,
            )

            // Minimal rounded chatbot composer
            ChatComposerBar(
                prompt = state.prompt,
                isGenerating = state.isGenerating,
                readyToRun = readyToRun,
                hasConversation = hasMessages,
                selectedLanguage = state.selectedLanguage,
                onPromptChange = onPromptChange,
                onOpenSampler = onOpenSampler,
                onSend = onGenerate,
                onStop = onStop,
            )
        }
    }

    if (state.showInstructionsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismissInstructions,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            InstructionsAndBibleSheetContent(
                customInstructions = state.customSystemInstructions,
                selectedRegister = state.storyRegister,
                bible = state.storyBible,
                isTranslationMode = state.selectedLanguage.requiresTranslation,
                enabled = !state.isGenerating,
                onUpdateInstructions = onUpdateCustomInstructions,
                onClearInstructions = onClearCustomInstructions,
                onSelectRegister = onSelectRegister,
                onUpdateBible = onUpdateStoryBible,
                onClearBible = onClearStoryBible,
            )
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
private fun StudioTopBarStrip(
    state: StoryUiState,
    onOpenModels: () -> Unit,
    onSelectEngine: (GgufEngineType) -> Unit,
    onSelectLanguage: (StoryLanguage) -> Unit,
    onOpenInstructions: () -> Unit,
    onClearStory: () -> Unit,
) {
    var engineMenuExpanded by remember { mutableStateOf(false) }
    var langMenuExpanded by remember { mutableStateOf(false) }

    val activeEngine = state.resolvedGgufEngine
    val ggufReady = when (activeEngine) {
        GgufEngineType.BITNET -> state.bitnetState as? GgufModelState.Ready
        GgufEngineType.LFM2 -> state.ggufState as? GgufModelState.Ready
        null -> null
    }
    val bothReady = state.isLfm2ActiveReady && state.isBitnetActiveReady
    val hasRulesActive = state.customSystemInstructions.isNotBlank() || state.storyBible.hasContent

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Active engine pill (switches engines if both installed, else opens Models)
        Box {
            Surface(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(enabled = !state.isGenerating) {
                        if (bothReady) engineMenuExpanded = true else onOpenModels()
                    }
                    .testTag("active_engine_strip"),
                shape = RoundedCornerShape(24.dp),
                color = if (state.isAnyEngineReady) {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                },
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatusDot(
                        active = state.isGenerating,
                        ready = state.isAnyEngineReady,
                    )
                    Text(
                        text = when {
                            activeEngine != null && ggufReady != null -> activeEngine.label
                            state.isLegacyReady -> state.activeModel?.displayName?.take(12) ?: "Legacy"
                            else -> "Load model"
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (bothReady) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = stringResource(R.string.cd_select_engine),
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            DropdownMenu(
                expanded = engineMenuExpanded,
                onDismissRequest = { engineMenuExpanded = false },
            ) {
                GgufEngineType.entries.forEach { engine ->
                    DropdownMenuItem(
                        text = { Text("${engine.label} (${engine.runtimeName})") },
                        trailingIcon = {
                            if (activeEngine == engine) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = "Active",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                        onClick = {
                            onSelectEngine(engine)
                            engineMenuExpanded = false
                        },
                        modifier = Modifier.testTag("engine_chip_${engine.prefValue}"),
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Manage models…") },
                    onClick = {
                        engineMenuExpanded = false
                        onOpenModels()
                    },
                )
            }
        }

        // Compact language dropdown pill
        Box {
            Surface(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(enabled = !state.isGenerating) { langMenuExpanded = true }
                    .testTag("story_language_selector"),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Translate,
                        contentDescription = stringResource(R.string.cd_language_selector),
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = state.selectedLanguage.displayName,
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
                expanded = langMenuExpanded,
                onDismissRequest = { langMenuExpanded = false },
            ) {
                StoryLanguage.entries.forEach { lang ->
                    val ready = !lang.requiresTranslation ||
                        state.downloadedLanguageCodes.contains(lang.mlKitCode)
                    DropdownMenuItem(
                        text = {
                            Text(
                                text = "${lang.displayName} (${lang.nativeName})",
                                style = MaterialTheme.typography.bodyMedium,
                            )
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
                            langMenuExpanded = false
                        },
                        modifier = Modifier.testTag("lang_option_${lang.code}"),
                    )
                }
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        // System Instructions & Story Bible button with active dot
        Box {
            IconButton(
                onClick = onOpenInstructions,
                modifier = Modifier.testTag("system_instructions_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.EditNote,
                    contentDescription = stringResource(R.string.cd_system_instructions),
                    tint = if (hasRulesActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(24.dp),
                )
            }
            if (hasRulesActive) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 10.dp, end = 10.dp)
                        .size(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape),
                )
            }
        }

        if (state.chatMessages.isNotEmpty() && !state.isGenerating) {
            IconButton(
                onClick = onClearStory,
                modifier = Modifier.testTag("clear_story_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.DeleteSweep,
                    contentDescription = stringResource(R.string.cd_new_chat),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
private fun UserChatBubble(text: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.End,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 310.dp),
            shape = RoundedCornerShape(
                topStart = 20.dp,
                topEnd = 20.dp,
                bottomStart = 20.dp,
                bottomEnd = 6.dp,
            ),
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(
                1.dp,
                MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
            ),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
        }
    }
}

@Composable
private fun AssistantChatBubble(
    message: ChatMessage,
    stage: GenerationStage,
    showOriginalEnglish: Boolean,
    onToggleOriginalEnglish: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    val displayed = message.displayText(showOriginalEnglish)
    val useSerif = !message.language.requiresTranslation || showOriginalEnglish
    val proseStyle = if (useSerif) {
        StoryProseStyle.copy(color = MaterialTheme.colorScheme.onSurface)
    } else {
        MaterialTheme.typography.bodyLarge.copy(
            fontSize = 16.5.sp,
            lineHeight = 29.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }

    val cursorColor = MaterialTheme.colorScheme.primary
    val infinite = rememberInfiniteTransition(label = "chat_cursor")
    val cursorAlpha by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 0.15f,
        animationSpec = infiniteRepeatable(tween(520), RepeatMode.Reverse),
        label = "chat_cursor_alpha",
    )

    val bodyText = remember(displayed, message.isStreaming, cursorColor, cursorAlpha, MaterialTheme.colorScheme.onSurface) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = proseStyle.color)) {
                append(displayed)
            }
            if (message.isStreaming && displayed.isNotEmpty()) {
                withStyle(SpanStyle(color = cursorColor.copy(alpha = cursorAlpha))) {
                    append(" ▍")
                }
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.Start,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Subtle assistant identity line
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(start = 4.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(22.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.AutoStories,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }
            Text(
                text = if (message.engineLabel.isNotBlank()) "StoryPLE · ${message.engineLabel}" else "StoryPLE",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(
                topStart = 6.dp,
                topEnd = 20.dp,
                bottomStart = 20.dp,
                bottomEnd = 20.dp,
            ),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            tonalElevation = 1.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (displayed.isNotEmpty()) {
                    Text(
                        text = bodyText,
                        style = proseStyle,
                    )
                }

                AnimatedVisibility(
                    visible = message.isStreaming && (
                        displayed.isEmpty() ||
                            stage == GenerationStage.TRANSLATING_PROMPT ||
                            stage == GenerationStage.PLANNING_SCENE ||
                            stage == GenerationStage.THINKING ||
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
                        val stageLabel = if (stage != GenerationStage.IDLE) stage.label else "Writing story..."
                        Text(
                            text = if (displayed.isEmpty() && message.tokensGenerated > 0) {
                                "$stageLabel · ${message.tokensGenerated} tok"
                            } else {
                                stageLabel
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Clean action bar beneath completed story bubbles
        if (!message.isStreaming && displayed.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.testTag("copy_story_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.ContentCopy,
                        contentDescription = stringResource(R.string.cd_copy_story),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = onShare,
                    modifier = Modifier.testTag("share_story_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Share,
                        contentDescription = stringResource(R.string.cd_share_story),
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (message.canToggleOriginalEnglish) {
                    FilterChip(
                        selected = showOriginalEnglish,
                        onClick = onToggleOriginalEnglish,
                        label = {
                            Text(
                                text = if (showOriginalEnglish) "English" else "Show English",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("toggle_original_english_chip"),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                if (message.loopTrimmed) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = "Loop guard trimmed repetition",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(16.dp),
                    )
                }
                if (message.tokensGenerated > 0) {
                    Text(
                        text = "${message.tokensGenerated} tok · ${FormatUtils.formatSeconds(message.elapsedMs)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StudioQuickChipsRow(
    state: StoryUiState,
    onContinue: () -> Unit,
    onOpenInstructions: () -> Unit,
    onDownloadLanguagePack: (StoryLanguage) -> Unit,
) {
    val needsPack = state.selectedLanguage.requiresTranslation && !state.isSelectedLanguageReady
    val isDownloadingThis = state.downloadingLanguageCode == state.selectedLanguage.mlKitCode
    val showNextBeat = state.canContinueStory
    val showRulesChip = state.customSystemInstructions.isNotBlank() || state.storyBible.hasContent

    if (!needsPack && !showNextBeat && !showRulesChip) return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showNextBeat) {
            FilterChip(
                selected = false,
                onClick = onContinue,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = stringResource(R.string.cd_continue_story),
                        modifier = Modifier.size(18.dp),
                    )
                },
                label = { Text("Next Beat", maxLines = 1) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("continue_story_button"),
            )
        }
        if (showRulesChip) {
            FilterChip(
                selected = true,
                onClick = onOpenInstructions,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                },
                label = { Text("Instructions on", maxLines = 1) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
        if (needsPack) {
            FilterChip(
                selected = false,
                onClick = { onDownloadLanguagePack(state.selectedLanguage) },
                enabled = !state.isGenerating && state.downloadingLanguageCode == null,
                leadingIcon = {
                    if (isDownloadingThis) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Outlined.CloudDownload,
                            contentDescription = stringResource(R.string.cd_download_language_pack),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                },
                label = {
                    Text(
                        text = if (isDownloadingThis) {
                            "Downloading ${state.selectedLanguage.displayName}…"
                        } else {
                            "Get ${state.selectedLanguage.displayName} pack"
                        },
                        maxLines = 1,
                    )
                },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("studio_download_pack_button"),
            )
        }
    }
}

@Composable
private fun ChatComposerBar(
    prompt: String,
    isGenerating: Boolean,
    readyToRun: Boolean,
    hasConversation: Boolean,
    selectedLanguage: StoryLanguage,
    onPromptChange: (String) -> Unit,
    onOpenSampler: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        tonalElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(
                onClick = onOpenSampler,
                enabled = !isGenerating,
                modifier = Modifier.testTag("open_sampler_button"),
            ) {
                Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = stringResource(R.string.cd_sampling_settings),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp, max = 132.dp)
                    .padding(vertical = 12.dp, horizontal = 4.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (prompt.isEmpty()) {
                    Text(
                        text = when {
                            selectedLanguage.requiresTranslation ->
                                "Write a story idea in ${selectedLanguage.displayName}…"
                            hasConversation ->
                                "Add a twist or write a new idea…"
                            else ->
                                "Message StoryPLE…"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = prompt,
                    onValueChange = onPromptChange,
                    enabled = !isGenerating,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    maxLines = 5,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("prompt_input"),
                )
            }

            if (isGenerating) {
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onStop)
                        .testTag("stop_button"),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.error,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = stringResource(R.string.cd_stop_generation),
                            tint = MaterialTheme.colorScheme.onError,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            } else {
                val canSend = prompt.isNotBlank() && readyToRun
                Surface(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = canSend, onClick = onSend)
                        .testTag("generate_button"),
                    shape = CircleShape,
                    color = if (canSend) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = stringResource(R.string.cd_send_prompt),
                            tint = if (canSend) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                            },
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyChatWelcome(
    readyToRun: Boolean,
    selectedLanguage: StoryLanguage,
    hasCustomInstructions: Boolean,
    onOpenModels: () -> Unit,
    onOpenInstructions: () -> Unit,
    onPickStarter: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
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
            text = if (readyToRun) "What story should we write?" else "Load an offline model",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = if (readyToRun) {
                if (selectedLanguage.requiresTranslation) {
                    "Type naturally in ${selectedLanguage.displayName}. StoryPLE silently plans characters and state before writing in clear, translatable prose."
                } else {
                    "Type any messy or short idea below. StoryPLE silently locks names, objects, and rules before writing."
                }
            } else {
                "Download LFM2-1.2B (731 MB) or BitNet b1.58-2B (1.19 GB), or import a local .gguf file in Models."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(modifier = Modifier.height(22.dp))

        if (readyToRun) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StarterPrompts.forEachIndexed { idx, starter ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onPickStarter(starter) }
                            .testTag("starter_prompt_$idx"),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Text(
                            text = starter,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    FilterChip(
                        selected = hasCustomInstructions,
                        onClick = onOpenInstructions,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.EditNote,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        label = {
                            Text(
                                text = if (hasCustomInstructions) {
                                    "Edit system instructions"
                                } else {
                                    "Add system instructions"
                                },
                            )
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    )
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
private fun StatusDot(active: Boolean, ready: Boolean) {
    val color = when {
        active -> MaterialTheme.colorScheme.primary
        ready -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outline
    }
    Box(
        modifier = Modifier
            .size(8.dp)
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
