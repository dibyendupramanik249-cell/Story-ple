package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.engine.AppTab
import com.example.ui.ModelsScreen
import com.example.ui.SettingsScreen
import com.example.ui.StoryViewModel
import com.example.ui.StudioScreen
import com.example.ui.theme.StoryPleTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val vm: StoryViewModel = viewModel()
            val state by vm.uiState.collectAsStateWithLifecycle()

            StoryPleTheme(darkTheme = state.isDarkTheme) {
                StoryPleApp(vm = vm, state = state)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StoryPleApp(
    vm: StoryViewModel,
    state: com.example.engine.StoryUiState,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    BackHandler(enabled = state.currentTab != AppTab.STUDIO) {
        vm.selectTab(AppTab.STUDIO)
    }

    LaunchedEffect(state.errorMessage, state.statusMessage) {
        val msg = state.errorMessage ?: state.statusMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.dismissBannerMessages()
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                    title = {
                        Row {
                            Text(
                                text = "StoryPLE",
                                style = MaterialTheme.typography.headlineSmall,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = vm::toggleTheme,
                            modifier = Modifier.testTag("theme_toggle_button"),
                        ) {
                            Icon(
                                imageVector = if (state.isDarkTheme) {
                                    Icons.Outlined.LightMode
                                } else {
                                    Icons.Outlined.DarkMode
                                },
                                contentDescription = stringResource(R.string.cd_theme_toggle),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    },
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        NavigationBarItem(
                            selected = state.currentTab == AppTab.STUDIO,
                            onClick = { vm.selectTab(AppTab.STUDIO) },
                            icon = {
                                Icon(
                                    imageVector = if (state.currentTab == AppTab.STUDIO) {
                                        Icons.Rounded.AutoStories
                                    } else {
                                        Icons.Outlined.AutoStories
                                    },
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_studio)) },
                            modifier = Modifier.testTag("nav_studio"),
                        )
                        NavigationBarItem(
                            selected = state.currentTab == AppTab.MODELS,
                            onClick = { vm.selectTab(AppTab.MODELS) },
                            icon = {
                                Icon(
                                    imageVector = if (state.currentTab == AppTab.MODELS) {
                                        Icons.Rounded.FolderOpen
                                    } else {
                                        Icons.Outlined.FolderOpen
                                    },
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_models)) },
                            modifier = Modifier.testTag("nav_models"),
                        )
                        NavigationBarItem(
                            selected = state.currentTab == AppTab.SETTINGS,
                            onClick = { vm.selectTab(AppTab.SETTINGS) },
                            icon = {
                                Icon(
                                    imageVector = if (state.currentTab == AppTab.SETTINGS) {
                                        Icons.Rounded.Settings
                                    } else {
                                        Icons.Outlined.Settings
                                    },
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_settings)) },
                            modifier = Modifier.testTag("nav_settings"),
                        )
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        NavigationRailItem(
                            selected = state.currentTab == AppTab.STUDIO,
                            onClick = { vm.selectTab(AppTab.STUDIO) },
                            icon = {
                                Icon(
                                    imageVector = if (state.currentTab == AppTab.STUDIO) {
                                        Icons.Rounded.AutoStories
                                    } else {
                                        Icons.Outlined.AutoStories
                                    },
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_studio)) },
                            modifier = Modifier.testTag("rail_studio"),
                        )
                        NavigationRailItem(
                            selected = state.currentTab == AppTab.MODELS,
                            onClick = { vm.selectTab(AppTab.MODELS) },
                            icon = {
                                Icon(
                                    imageVector = if (state.currentTab == AppTab.MODELS) {
                                        Icons.Rounded.FolderOpen
                                    } else {
                                        Icons.Outlined.FolderOpen
                                    },
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_models)) },
                            modifier = Modifier.testTag("rail_models"),
                        )
                        NavigationRailItem(
                            selected = state.currentTab == AppTab.SETTINGS,
                            onClick = { vm.selectTab(AppTab.SETTINGS) },
                            icon = {
                                Icon(
                                    imageVector = if (state.currentTab == AppTab.SETTINGS) {
                                        Icons.Rounded.Settings
                                    } else {
                                        Icons.Outlined.Settings
                                    },
                                    contentDescription = null,
                                )
                            },
                            label = { Text(stringResource(R.string.nav_settings)) },
                            modifier = Modifier.testTag("rail_settings"),
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when (state.currentTab) {
                        AppTab.STUDIO -> StudioScreen(
                            state = state,
                            onPromptChange = vm::updatePrompt,
                            onGenerate = vm::startGeneration,
                            onContinue = vm::continueStory,
                            onStop = vm::stopGeneration,
                            onClearStory = vm::clearStory,
                            onOpenInstructions = { vm.setInstructionsSheetVisible(true) },
                            onDismissInstructions = { vm.setInstructionsSheetVisible(false) },
                            onUpdateCustomInstructions = vm::updateCustomSystemInstructions,
                            onClearCustomInstructions = vm::clearCustomSystemInstructions,
                            onSelectRegister = vm::selectStoryRegister,
                            onUpdateStoryBible = vm::updateStoryBible,
                            onClearStoryBible = vm::clearStoryBible,
                            onOpenModels = { vm.selectTab(AppTab.MODELS) },
                            onSelectEngine = vm::selectActiveGgufEngine,
                            onOpenSampler = { vm.setSamplerSheetVisible(true) },
                            onDismissSampler = { vm.setSamplerSheetVisible(false) },
                            onUpdateSampler = vm::updateSampler,
                            onUpdateLfm2Config = vm::updateLfm2Config,
                            onSelectLanguage = vm::selectLanguage,
                            onDownloadLanguagePack = vm::downloadLanguagePack,
                            onToggleShowOriginalEnglish = vm::toggleShowOriginalEnglish,
                            onRandomizeSeed = vm::randomizeSeed,
                            onCopyFeedback = {
                                scope.launch { snackbarHostState.showSnackbar("Story copied to clipboard") }
                            },
                        )

                        AppTab.MODELS -> ModelsScreen(
                            state = state,
                            onSelectEngine = vm::selectActiveGgufEngine,
                            onDownloadGguf = vm::startGgufDownload,
                            onCancelGgufDownload = vm::cancelGgufDownload,
                            onImportGguf = vm::importGguf,
                            onDeleteGguf = vm::deleteGgufModel,
                            onDownloadBitnet = vm::startBitnetDownload,
                            onCancelBitnetDownload = vm::cancelBitnetDownload,
                            onImportBitnet = vm::importBitnet,
                            onDeleteBitnet = vm::deleteBitnetModel,
                            onImportModel = vm::importModel,
                            onImportTokenizer = vm::importTokenizer,
                            onSelectModel = vm::selectModel,
                            onSelectTokenizer = vm::selectTokenizer,
                            onUpdateModelTemperature = vm::updateModelTemperature,
                            onQuantizeModel = vm::quantizeModel,
                            onDeleteModel = vm::deleteModel,
                            onDeleteTokenizer = vm::deleteTokenizer,
                        )

                        AppTab.SETTINGS -> SettingsScreen(
                            state = state,
                            onSelectLanguage = vm::selectLanguage,
                            onDownloadLanguagePack = vm::downloadLanguagePack,
                            onDeleteLanguagePack = vm::deleteLanguagePack,
                            onRefreshLanguagePacks = vm::refreshDownloadedLanguagePacks,
                            onUpdateLfm2Config = vm::updateLfm2Config,
                            onUpdateCustomInstructions = vm::updateCustomSystemInstructions,
                            onClearCustomInstructions = vm::clearCustomSystemInstructions,
                            onSelectRegister = vm::selectStoryRegister,
                        )
                    }
                }
            }
        }
    }
}
