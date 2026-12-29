package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.ui.screens.DiscoverScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StudioScreen
import com.example.ui.theme.BrandDeepPurple
import com.example.ui.theme.BrandGoldYellow
import com.example.viewmodel.AppTab
import com.example.viewmodel.ClipperViewModel

private data class NavDestination(
    val tab: AppTab,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String,
)

private val NAV_DESTINATIONS = listOf(
    NavDestination(
        tab = AppTab.DISCOVER,
        labelRes = R.string.nav_discover,
        selectedIcon = Icons.Rounded.AutoAwesome,
        unselectedIcon = Icons.Outlined.AutoAwesome,
        testTag = "nav_discover",
    ),
    NavDestination(
        tab = AppTab.STUDIO,
        labelRes = R.string.nav_studio,
        selectedIcon = Icons.Rounded.ContentCut,
        unselectedIcon = Icons.Outlined.ContentCut,
        testTag = "nav_studio",
    ),
    NavDestination(
        tab = AppTab.HISTORY,
        labelRes = R.string.nav_history,
        selectedIcon = Icons.Rounded.History,
        unselectedIcon = Icons.Outlined.History,
        testTag = "nav_history",
    ),
    NavDestination(
        tab = AppTab.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Key,
        unselectedIcon = Icons.Outlined.Key,
        testTag = "nav_settings",
    ),
)

@Composable
fun ClipperKitRoot(viewModel: ClipperViewModel) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val historyList by viewModel.historyList.collectAsStateWithLifecycle()
    val limitEvents by viewModel.limitEvents.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiState.snackbarMessage) {
        val message = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeSnackbar()
    }

    // Secondary tabs navigate cleanly back to Discover on system back
    BackHandler(enabled = uiState.currentTab != AppTab.DISCOVER) {
        viewModel.selectTab(AppTab.DISCOVER)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        NAV_DESTINATIONS.forEach { dest ->
                            val selected = uiState.currentTab == dest.tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        CurrentTabContent(
                            uiState = uiState,
                            themeMode = themeMode,
                            historyList = historyList,
                            limitEvents = limitEvents,
                            viewModel = viewModel,
                        )
                    }
                }
            }
        } else {
            Scaffold(
                snackbarHost = { SnackbarHost(snackbarHostState) },
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        NAV_DESTINATIONS.forEach { dest ->
                            val selected = uiState.currentTab == dest.tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(dest.tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = stringResource(dest.labelRes),
                                    )
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    indicatorColor = BrandGoldYellow,
                                    selectedIconColor = BrandDeepPurple,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                                modifier = Modifier.testTag(dest.testTag),
                            )
                        }
                    }
                },
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .windowInsetsPadding(WindowInsets(0.dp)),
                ) {
                    CurrentTabContent(
                        uiState = uiState,
                        themeMode = themeMode,
                        historyList = historyList,
                        limitEvents = limitEvents,
                        viewModel = viewModel,
                    )
                }
            }
        }
    }
}

@Composable
private fun CurrentTabContent(
    uiState: com.example.viewmodel.ClipperUiState,
    themeMode: com.example.ui.theme.ThemeMode,
    historyList: List<com.example.data.model.ClipAnalysisResult>,
    limitEvents: List<com.example.data.model.LimitEvent>,
    viewModel: ClipperViewModel,
) {
    when (uiState.currentTab) {
        AppTab.DISCOVER -> DiscoverScreen(
            uiState = uiState,
            onUrlChange = viewModel::updateYoutubeUrl,
            onStyleSelect = viewModel::selectStyle,
            onDurationChange = viewModel::updateTargetDuration,
            onFindMoments = { viewModel.findMoments() },
            onConfirmHardWarning = viewModel::confirmHardWarningAndSend,
            onDismissHardWarning = viewModel::dismissHardWarningDialog,
            onSwitchBackupKey = viewModel::switchToBackupKey,
            onSwitchAlternateProvider = viewModel::switchToAlternateFreeProvider,
            onOpenKeySettings = { viewModel.selectTab(AppTab.SETTINGS) },
            onCutInStudio = viewModel::openMomentInStudio,
            onShowMessage = viewModel::showSnackbar,
        )

        AppTab.STUDIO -> StudioScreen(
            uiState = uiState,
            onVideoPicked = viewModel::onLocalVideoSelected,
            onTrimRangeChange = viewModel::updateTrimRange,
            onClearActiveMoment = viewModel::clearActiveMoment,
            onExportClick = viewModel::exportClipToGallery,
            onCancelExport = viewModel::cancelExport,
            onShowMessage = viewModel::showSnackbar,
        )

        AppTab.HISTORY -> HistoryScreen(
            historyList = historyList,
            onOpenItem = viewModel::openHistoryItem,
            onDeleteItem = viewModel::deleteHistoryItem,
            onClearAll = viewModel::clearAllHistory,
        )

        AppTab.SETTINGS -> SettingsScreen(
            uiState = uiState,
            themeMode = themeMode,
            limitEvents = limitEvents,
            onSelectProvider = viewModel::selectProvider,
            onSelectKeySlot = viewModel::selectKeySlot,
            onKeyDraftChange = viewModel::updateKeyDraft,
            onVerifySaveKey = viewModel::verifyAndSaveKey,
            onTestConnection = viewModel::testConnectionLight,
            onRefreshModels = viewModel::refreshModels,
            onDeleteKey = viewModel::deleteStoredKey,
            onSelectModel = viewModel::selectModel,
            onCustomModelDraftChange = viewModel::updateCustomModelDraft,
            onApplyCustomModel = viewModel::applyCustomModelId,
            onToggleFreeModelsOnly = viewModel::toggleFreeModelsOnly,
            onBaseUrlDraftChange = viewModel::updateBaseUrlDraft,
            onSaveBaseUrl = viewModel::saveProviderBaseUrl,
            onDailyLimitChange = viewModel::updateDailyLimit,
            onCooldownChange = viewModel::updateCooldownSeconds,
            onResetQuota = viewModel::resetTodayQuota,
            onClearCache = viewModel::clearResponseCache,
            onClearLimitEvents = viewModel::clearLimitEvents,
            onSelectTheme = viewModel::setThemeMode,
        )
    }
}
