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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.engine.Lfm2Config
import com.example.engine.Lfm2Constants
import com.example.engine.SamplerConfig
import com.example.engine.StoryBible
import com.example.engine.StoryRegister
import com.example.engine.SystemInstructionPresets
import java.util.Locale

@Composable
internal fun InstructionsAndBibleSheetContent(
    customInstructions: String,
    selectedRegister: StoryRegister,
    bible: StoryBible,
    isTranslationMode: Boolean,
    enabled: Boolean,
    onUpdateInstructions: (String) -> Unit,
    onClearInstructions: () -> Unit,
    onSelectRegister: (StoryRegister) -> Unit,
    onUpdateBible: ((StoryBible) -> StoryBible) -> Unit,
    onClearBible: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Section 1: System Instructions
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.EditNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Text(
                        text = "System Instructions",
                        style = MaterialTheme.typography.titleLarge,
                    )
                }
                if (customInstructions.isNotBlank()) {
                    TextButton(
                        onClick = onClearInstructions,
                        enabled = enabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clear_system_instructions_button"),
                    ) {
                        Text("Reset")
                    }
                }
            }
            Text(
                text = "Pinned at the top and bottom of every generation so smaller offline models follow your tone, vocabulary, and story rules.",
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
                            .testTag("system_preset_${preset.id}"),
                    )
                }
            }
            OutlinedTextField(
                value = customInstructions,
                onValueChange = onUpdateInstructions,
                label = { Text("Custom rules (optional)") },
                placeholder = {
                    Text("Example: Keep sentences short. No magic. Always repeat Maya and Leo by name.")
                },
                enabled = enabled,
                minLines = 3,
                maxLines = 6,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("system_instructions_input"),
            )
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Section 2: Writing Style / Lexical Register
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = "Writing Style & Vocabulary",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = if (isTranslationMode) {
                    "Translation mode automatically uses Simple vocabulary so ML Kit translates accurately."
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
                            .testTag("register_chip_${reg.prefValue}"),
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Section 3: Story Bible (Pinned World State)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Book,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Story Bible (World State)",
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                if (bible.hasContent) {
                    TextButton(
                        onClick = onClearBible,
                        enabled = enabled,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("clear_story_bible_button"),
                    ) {
                        Text("Clear")
                    }
                }
            }
            Text(
                text = "Locks character names, pronouns, locations, and held objects across every turn.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = bible.characters,
                onValueChange = { txt -> onUpdateBible { it.copy(characters = txt) } },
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
                onValueChange = { txt -> onUpdateBible { it.copy(setting = txt) } },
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
                onValueChange = { txt -> onUpdateBible { it.copy(keyFacts = txt) } },
                label = { Text("Key objects & facts") },
                placeholder = { Text("Silver map in Maya's coat; brass key missing") },
                singleLine = true,
                enabled = enabled,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("bible_facts_input"),
            )
        }
    }
}

@Composable
internal fun Lfm2SamplerSheetContent(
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
            text = "Model Parameters",
            style = MaterialTheme.typography.titleLarge,
        )
        Text(
            text = "Controls context window, repetition guards, and sampling for llama.cpp / bitnet.cpp. Pass 1 stays locked at temp 0.20 for clean planning.",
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
            label = "Default Temperature",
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

        SeedRow(
            seed = config.seed,
            onSeedChange = { parsed -> onUpdate { it.copy(seed = parsed) } },
            onRandomizeSeed = onRandomizeSeed,
            inputTag = "lfm2_seed_input",
            buttonTag = "lfm2_randomize_seed_button",
        )
    }
}

@Composable
internal fun SamplerSheetContent(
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

        SeedRow(
            seed = sampler.seed,
            onSeedChange = { parsed -> onUpdate { it.copy(seed = parsed) } },
            onRandomizeSeed = onRandomizeSeed,
            inputTag = "seed_input",
            buttonTag = "randomize_seed_button",
        )
    }
}

@Composable
private fun SeedRow(
    seed: Long,
    onSeedChange: (Long) -> Unit,
    onRandomizeSeed: () -> Unit,
    inputTag: String,
    buttonTag: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = seed.toString(),
            onValueChange = { txt -> onSeedChange(txt.filter { it.isDigit() }.toLongOrNull() ?: 0L) },
            label = { Text("RNG Seed") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .weight(1f)
                .testTag(inputTag),
            textStyle = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurface,
            ),
        )
        FilledTonalButton(
            onClick = onRandomizeSeed,
            modifier = Modifier
                .heightIn(min = 52.dp)
                .testTag(buttonTag),
            contentPadding = PaddingValues(horizontal = 14.dp),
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
