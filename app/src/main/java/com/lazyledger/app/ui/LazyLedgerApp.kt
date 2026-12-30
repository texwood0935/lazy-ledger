package com.lazyledger.app.ui

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lazyledger.app.ui.components.BottomTab
import com.lazyledger.app.ui.components.FloatingCapsuleBottomBar
import com.lazyledger.app.ui.screens.AiAdvisorScreen
import com.lazyledger.app.ui.screens.CaptureScreen
import com.lazyledger.app.ui.screens.LedgerScreen
import com.lazyledger.app.ui.screens.OverviewScreen
import com.lazyledger.app.ui.theme.WashiBackground

@Composable
fun LazyLedgerApp(
    viewModel: LazyLedgerViewModel,
    pendingReportTaskId: Long? = null,
    onConsumePendingReportTask: () -> Unit = {},
    pendingSharedImageUri: Uri? = null,
    onConsumePendingSharedImage: () -> Unit = {}
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(BottomTab.OVERVIEW) }
    var activeReportTaskId by remember { mutableStateOf<Long?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(pendingReportTaskId) {
        if (pendingReportTaskId != null) {
            currentTab = BottomTab.AI_ADVISOR
            activeReportTaskId = pendingReportTaskId
            onConsumePendingReportTask()
        }
    }

    LaunchedEffect(pendingSharedImageUri) {
        if (pendingSharedImageUri != null) {
            currentTab = BottomTab.CAPTURE
            viewModel.parseScreenshotUri(pendingSharedImageUri, context)
            onConsumePendingSharedImage()
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(WashiBackground),
        containerColor = WashiBackground,
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(bottom = 84.dp)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .statusBarsPadding()
        ) {
            when (currentTab) {
                BottomTab.OVERVIEW -> OverviewScreen(
                    uiState = uiState,
                    onSelectCurrency = viewModel::setDisplayCurrency,
                    onUpdateRate = viewModel::updateExchangeRate,
                    onRefreshLiveRate = viewModel::refreshLiveExchangeRate,
                    onQuickAddExpense = { text -> viewModel.submitQuickOrRawText(text, sourceLabel = "随手记") },
                    onPickScreenshot = { uri -> viewModel.parseScreenshotUri(uri, context) },
                    onJumpToCapture = { currentTab = BottomTab.CAPTURE },
                    onJumpToLedger = { currentTab = BottomTab.LEDGER }
                )

                BottomTab.CAPTURE -> CaptureScreen(
                    uiState = uiState,
                    onToggleAutoCapture = viewModel::setAutoCaptureEnabled,
                    onToggleAutoDeduplicate = viewModel::setAutoDeduplicateWalletCard,
                    onToggleAccessibilityEnrich = viewModel::setAccessibilityEnrichEnabled,
                    onToggleAccessibilityDiagnostic = viewModel::setAccessibilityDiagnosticEnabled,
                    onToggleSuicaAutoChargeOnly = viewModel::setSuicaAutoChargeOnly,
                    onToggleGenericFallback = viewModel::setGenericKeywordFallbackEnabled,
                    onSimulatePreset = viewModel::simulateNotification,
                    onClearSimulatedTransactions = viewModel::clearSimulatedTransactions,
                    onPickScreenshot = { uri -> viewModel.parseScreenshotUri(uri, context) },
                    onSubmitQuickEntry = { text -> viewModel.submitQuickOrRawText(text) },
                    onSubmitAiFallback = { text -> viewModel.submitWithAiFallbackParser(text) },
                    onKeepDuplicate = viewModel::keepDuplicate,
                    onIgnoreDuplicate = viewModel::ignoreDuplicate,
                    onClearCaptureLogs = viewModel::clearCaptureLogs
                )

                BottomTab.LEDGER -> LedgerScreen(
                    uiState = uiState,
                    onUpdateCategory = viewModel::updateCategory,
                    onDeleteTransaction = viewModel::deleteTransaction,
                    onClearSimulatedTransactions = viewModel::clearSimulatedTransactions,
                    onClearAllTransactions = viewModel::clearAllTransactions,
                    onSuggestedCsvFileName = viewModel::suggestedCsvFileName,
                    onBuildCsvContent = viewModel::buildCsvExportContent,
                    onShowMessage = viewModel::notifyUser
                )

                BottomTab.AI_ADVISOR -> AiAdvisorScreen(
                    uiState = uiState,
                    highlightedReportTaskId = activeReportTaskId,
                    onDismissHighlightedReport = { activeReportTaskId = null },
                    onSelectProvider = viewModel::setActiveAiProvider,
                    onSaveAiConfig = viewModel::saveAiConfiguration,
                    onTestConnection = viewModel::testActiveAiConnection,
                    onRunQuickPrompt = viewModel::runQuickAiPrompt,
                    onAskQuestion = viewModel::askAiQuestion,
                    onToggleTask = viewModel::toggleScheduledTask,
                    onTestRunTask = viewModel::testRunScheduledTask,
                    onDeleteTask = viewModel::deleteScheduledTask,
                    onAddTask = viewModel::addScheduledTask,
                    onUpdateTask = viewModel::updateScheduledTask,
                    onShowMessage = viewModel::notifyUser
                )
            }

            FloatingCapsuleBottomBar(
                currentTab = currentTab,
                duplicateBadgeCount = uiState.suspectedDuplicates.size,
                onSelectTab = { currentTab = it },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            )
        }
    }
}
