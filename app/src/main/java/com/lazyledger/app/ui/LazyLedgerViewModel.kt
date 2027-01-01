package com.lazyledger.app.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lazyledger.app.data.local.AiScheduledTaskDao
import com.lazyledger.app.data.local.AiScheduledTaskEntity
import com.lazyledger.app.data.local.CaptureLogDao
import com.lazyledger.app.data.local.CaptureLogEntity
import com.lazyledger.app.data.local.SecretStatus
import com.lazyledger.app.data.local.SecretStore
import com.lazyledger.app.data.local.TransactionDao
import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.local.UserPreferences
import com.lazyledger.app.data.local.UserPreferencesRepository
import com.lazyledger.app.data.model.AiProvider
import com.lazyledger.app.data.model.CaptureStatus
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.data.model.ScheduleFrequency
import com.lazyledger.app.data.model.TransactionType
import com.lazyledger.app.data.remote.AiCallResult
import com.lazyledger.app.data.remote.AiGatewayClient
import com.lazyledger.app.data.remote.ExchangeRateClient
import com.lazyledger.app.domain.CsvExporter
import com.lazyledger.app.domain.CurrencyConverter
import com.lazyledger.app.domain.ImageEncoder
import com.lazyledger.app.domain.IngestionOutcome
import com.lazyledger.app.domain.LedgerContextBuilder
import com.lazyledger.app.domain.LocalInsightEngine
import com.lazyledger.app.domain.TransactionIngestionCoordinator
import com.lazyledger.app.service.PaymentNotificationListenerService
import com.lazyledger.app.service.PaymentScreenAccessibilityService
import com.lazyledger.app.service.ReportNotificationHelper
import com.lazyledger.app.worker.AiReportScheduler
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SimulatedNotificationPreset(
    val label: String,
    val packageName: String,
    val rawText: String,
    val channel: PaymentChannel
) {
    PAYPAY_CONVENIENCE(
        label = "PayPay 便利店 ¥480",
        packageName = "jp.ne.paypay.android.app",
        rawText = "PayPayでファミリーマートに480円支払いました",
        channel = PaymentChannel.PAYPAY
    ),
    WECHAT_DRINK(
        label = "微信 咖啡 CN¥19.90",
        packageName = "com.tencent.mm",
        rawText = "微信支付：已向瑞幸咖啡付款19.90元",
        channel = PaymentChannel.WECHAT_PAY
    ),
    ALIPAY_SHOP(
        label = "支付宝 日用 CN¥35.00",
        packageName = "com.eg.android.AlipayGphone",
        rawText = "支付宝成功付款35.00元 便利蜂日用",
        channel = PaymentChannel.ALIPAY
    ),
    CARD_DINING(
        label = "信用卡 拉面 ¥1,200",
        packageName = "com.smbc.card.vpass",
        rawText = "【三井住友カード】ご利用のお知らせ 1,200円 ラーメン屋",
        channel = PaymentChannel.CREDIT_CARD
    ),
    SUICA_AUTOCHARGE(
        label = "Suica 自动充值 ¥3,000",
        packageName = "com.mobilesuica.msb.android",
        rawText = "モバイルSuica オートチャージ 3,000円 完了",
        channel = PaymentChannel.SUICA_PASMO
    ),
    SUICA_TAP(
        label = "Suica 刷闸机 ¥210",
        packageName = "com.mobilesuica.msb.android",
        rawText = "モバイルSuica JR新宿駅 210円",
        channel = PaymentChannel.SUICA_PASMO
    ),
    DUPLICATE_TEST(
        label = "模拟重复扣款推送",
        packageName = "com.smbc.card.vpass",
        rawText = "【三井住友カード】ご利用のお知らせ 480円 PAYPAY*FAMILYMART",
        channel = PaymentChannel.CREDIT_CARD
    ),
    WECHAT_INCOME_AA(
        label = "微信收款/AA +CN¥50",
        packageName = "com.tencent.mm",
        rawText = "微信支付收款到账50.00元",
        channel = PaymentChannel.WECHAT_PAY
    ),
    BANK_OUTGOING_TRANSFER(
        label = "银行转出 CN¥200",
        packageName = "cmb.pb",
        rawText = "招商银行：您尾号8888银行卡转出200.00元",
        channel = PaymentChannel.CREDIT_CARD
    )
}

data class AiChatMessage(
    val id: Long,
    val isUser: Boolean,
    val text: String,
    val providerTag: String? = null
)

data class LazyLedgerUiState(
    val confirmedTransactions: List<TransactionEntity> = emptyList(),
    val suspectedDuplicates: List<TransactionEntity> = emptyList(),
    val scheduledTasks: List<AiScheduledTaskEntity> = emptyList(),
    val captureLogs: List<CaptureLogEntity> = emptyList(),
    val isListenerServiceConnected: Boolean = false,
    val isAccessibilityServiceConnected: Boolean = false,
    val preferences: UserPreferences = UserPreferences(),
    val secretStatus: SecretStatus = SecretStatus(),
    val isAiBusy: Boolean = false,
    val isRefreshingRate: Boolean = false,
    val aiStatusBanner: String? = null,
    val chatMessages: List<AiChatMessage> = emptyList()
) {
    fun isActiveProviderConfigured(): Boolean = isProviderConfigured(preferences.activeAiProvider)

    fun isProviderConfigured(provider: AiProvider): Boolean = when (provider) {
        AiProvider.CLOUD_AGY, AiProvider.CLOUD_CODEX ->
            secretStatus.hasCloudBridgeToken && preferences.cloudBridgeUrl.isNotBlank()
        AiProvider.DEEPSEEK -> secretStatus.hasDeepSeekKey
        AiProvider.GEMINI -> secretStatus.hasGeminiKey
    }
}

private data class CoreLedgerBundle(
    val confirmed: List<TransactionEntity>,
    val duplicates: List<TransactionEntity>,
    val tasks: List<AiScheduledTaskEntity>,
    val logs: List<CaptureLogEntity>,
    val listenerConnected: Boolean,
    val a11yConnected: Boolean
)

private data class AiRuntimeState(
    val isBusy: Boolean = false,
    val isRefreshingRate: Boolean = false,
    val statusBanner: String? = null,
    val messages: List<AiChatMessage> = listOf(
        AiChatMessage(
            id = 1L,
            isUser = false,
            text = "你好，我是你的日系家計簿 AI 顾问。点上方「配置连接」填入 DeepSeek / Gemini API Key（或自建云端桥接地址与口令），即可开启真实 AI 分析；定时任务已接入 WorkManager 后台自动推送。",
            providerTag = "AI 顾问"
        )
    )
)

class LazyLedgerViewModel(
    private val appContext: Context,
    private val transactionDao: TransactionDao,
    private val taskDao: AiScheduledTaskDao,
    private val captureLogDao: CaptureLogDao,
    private val prefsRepo: UserPreferencesRepository,
    private val secretStore: SecretStore,
    private val aiClient: AiGatewayClient,
    private val exchangeRateClient: ExchangeRateClient,
    private val ingestionCoordinator: TransactionIngestionCoordinator
) : ViewModel() {

    private val _aiRuntime = MutableStateFlow(AiRuntimeState())

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val snackbarEvents = _snackbarEvents.asSharedFlow()

    private val serviceConnectedFlow = combine(
        PaymentNotificationListenerService.isConnected,
        PaymentScreenAccessibilityService.isConnected
    ) { nls, a11y -> nls to a11y }

    private val coreBundleFlow = combine(
        transactionDao.observeConfirmed(),
        transactionDao.observeSuspectedDuplicates(),
        taskDao.observeAll(),
        captureLogDao.observeRecent(),
        serviceConnectedFlow
    ) { confirmed, duplicates, tasks, logs, (nls, a11y) ->
        CoreLedgerBundle(confirmed, duplicates, tasks, logs, nls, a11y)
    }

    val uiState: StateFlow<LazyLedgerUiState> = combine(
        coreBundleFlow,
        prefsRepo.preferencesFlow,
        secretStore.statusFlow,
        _aiRuntime
    ) { bundle, prefs, secrets, aiRuntime ->
        LazyLedgerUiState(
            confirmedTransactions = bundle.confirmed,
            suspectedDuplicates = bundle.duplicates,
            scheduledTasks = bundle.tasks,
            captureLogs = bundle.logs,
            isListenerServiceConnected = bundle.listenerConnected,
            isAccessibilityServiceConnected = bundle.a11yConnected,
            preferences = prefs,
            secretStatus = secrets,
            isAiBusy = aiRuntime.isBusy,
            isRefreshingRate = aiRuntime.isRefreshingRate,
            aiStatusBanner = aiRuntime.statusBanner,
            chatMessages = aiRuntime.messages
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LazyLedgerUiState()
    )

    fun notifyUser(message: String) {
        viewModelScope.launch { _snackbarEvents.emit(message) }
    }

    fun setDisplayCurrency(currency: CurrencyCode) {
        viewModelScope.launch { prefsRepo.setDisplayCurrency(currency) }
    }

    fun updateExchangeRate(jpyToCnyRate: Double) {
        viewModelScope.launch {
            prefsRepo.setJpyToCnyRate(jpyToCnyRate, source = "手动设置")
            _snackbarEvents.emit("已手动设定汇率：100 JPY = ${"%.2f".format(jpyToCnyRate * 100)} CNY")
        }
    }

    fun refreshLiveExchangeRate() {
        val bridgeUrl = uiState.value.preferences.cloudBridgeUrl
        viewModelScope.launch {
            _aiRuntime.update { it.copy(isRefreshingRate = true) }
            val result = exchangeRateClient.fetchLatestJpyToCny(bridgeUrl)
            _aiRuntime.update { it.copy(isRefreshingRate = false) }
            result.onSuccess { live ->
                prefsRepo.setJpyToCnyRate(
                    rate = live.jpyToCny,
                    source = live.source,
                    updatedAtMs = live.fetchedAtEpochMs
                )
                _snackbarEvents.emit("已更新实时汇率：100 JPY = ${"%.2f".format(live.jpyToCny * 100)} CNY（${live.source}）")
            }.onFailure { err ->
                _snackbarEvents.emit("刷新实时汇率失败：${err.message ?: "请检查网络"}")
            }
        }
    }

    fun parseScreenshotUri(uri: Uri, readerContext: Context = appContext) {
        val state = uiState.value
        val provider = state.preferences.activeAiProvider
        val secret = secretFor(provider)
        if (secret.isBlank()) {
            viewModelScope.launch {
                _snackbarEvents.emit("请先到「AI顾问」→「配置连接」填入云服务器口令或 Gemini Key，再使用截图识图")
            }
            return
        }

        viewModelScope.launch {
            _aiRuntime.update { it.copy(isBusy = true, statusBanner = "正在压缩并识别付款截图…") }
            val b64Result = ImageEncoder.encodeUriToBase64Jpeg(readerContext, uri)
            if (b64Result.isFailure) {
                _aiRuntime.update { it.copy(isBusy = false, statusBanner = null) }
                _snackbarEvents.emit("读取图片失败：${b64Result.exceptionOrNull()?.message ?: "请重试"}")
                return@launch
            }

            val parsedResult = aiClient.parseScreenshotWithAi(
                provider = provider,
                cloudBridgeUrl = state.preferences.cloudBridgeUrl,
                secret = secret,
                imageBase64 = b64Result.getOrThrow(),
                defaultCurrency = state.preferences.displayCurrency
            )
            _aiRuntime.update { it.copy(isBusy = false, statusBanner = null) }

            parsedResult.onSuccess { items ->
                if (items.isEmpty()) {
                    _snackbarEvents.emit("未在截图中识别出支出消费记录（收入/余额会自动跳过）")
                    return@onSuccess
                }
                var captured = 0
                var enriched = 0
                var autoDedup = 0
                var suspected = 0
                items.forEach { expense ->
                    when (
                        ingestionCoordinator.ingestAlreadyParsed(
                            expense = expense,
                            sourcePackage = "screenshot_${provider.name.lowercase()}",
                            recordDiagnosticLog = true,
                            preferEnrichGenericWindowMs = TransactionIngestionCoordinator.SCREENSHOT_ENRICH_WINDOW_MS
                        )
                    ) {
                        is IngestionOutcome.Captured -> captured++
                        is IngestionOutcome.EnrichedExisting -> enriched++
                        is IngestionOutcome.AutoDeduplicated -> autoDedup++
                        is IngestionOutcome.SuspectedDuplicate -> suspected++
                        is IngestionOutcome.Skipped -> Unit
                    }
                }
                val summary = buildString {
                    append("截图识别完成：")
                    val parts = buildList {
                        if (captured > 0) add("入账 $captured 笔")
                        if (enriched > 0) add("补全已有账单 $enriched 笔")
                        if (autoDedup > 0) add("自动去重 $autoDedup 笔")
                        if (suspected > 0) add("待确认重复 $suspected 笔")
                    }
                    append(parts.ifEmpty { listOf("无新增记录") }.joinToString("，"))
                }
                _snackbarEvents.emit(summary)
            }.onFailure { err ->
                _snackbarEvents.emit("截图识图失败：${err.message ?: "请检查网络或配置"}")
            }
        }
    }

    fun setAutoCaptureEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAutoCaptureEnabled(enabled)
            _snackbarEvents.emit(if (enabled) "已开启后台自动抓单" else "已暂停后台自动抓单")
        }
    }

    fun setAutoDeduplicateWalletCard(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAutoDeduplicateWalletCard(enabled)
            _snackbarEvents.emit(if (enabled) "已开启钱包+银行卡自动去重" else "已切回手动确认疑似重复")
        }
    }

    fun setAccessibilityEnrichEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAccessibilityEnrichEnabled(enabled)
            _snackbarEvents.emit(if (enabled) "已开启微信/支付宝付款页商户补全" else "已暂停付款页商户补全")
        }
    }

    fun setAccessibilityDiagnosticEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAccessibilityDiagnosticEnabled(enabled)
            _snackbarEvents.emit(
                if (enabled) "已开启无障碍自检日志，切去微信支付/账单页即可查看读到的节点数" else "已关闭无障碍自检日志"
            )
        }
    }

    fun setSuicaAutoChargeOnly(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setSuicaAutoChargeOnly(enabled) }
    }

    fun setGenericKeywordFallbackEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setGenericKeywordFallbackEnabled(enabled) }
    }

    fun setActiveAiProvider(provider: AiProvider) {
        viewModelScope.launch { prefsRepo.setActiveAiProvider(provider) }
    }

    fun saveAiConfiguration(
        cloudBridgeUrl: String,
        cloudBridgeToken: String?,
        deepSeekKey: String?,
        geminiKey: String?
    ) {
        viewModelScope.launch {
            prefsRepo.setCloudBridgeUrl(cloudBridgeUrl)
            if (cloudBridgeToken != null) secretStore.saveCloudBridgeToken(cloudBridgeToken)
            if (deepSeekKey != null) secretStore.saveDeepSeekApiKey(deepSeekKey)
            if (geminiKey != null) secretStore.saveGeminiApiKey(geminiKey)
            _snackbarEvents.emit("已加密保存 AI 连接配置（Android Keystore）")
        }
    }

    fun testActiveAiConnection() {
        val state = uiState.value
        val provider = state.preferences.activeAiProvider
        val secret = secretFor(provider)
        viewModelScope.launch {
            _aiRuntime.update { it.copy(isBusy = true, statusBanner = "正在测试 ${provider.displayName} 连通性…") }
            val result = aiClient.testConnection(
                provider = provider,
                cloudBridgeUrl = state.preferences.cloudBridgeUrl,
                secret = secret
            )
            when (result) {
                is AiCallResult.Success -> {
                    val msg = "${result.text}（${result.elapsedMs}ms）"
                    _aiRuntime.update { it.copy(isBusy = false, statusBanner = msg) }
                    _snackbarEvents.emit(msg)
                }

                is AiCallResult.Error -> {
                    _aiRuntime.update { it.copy(isBusy = false, statusBanner = result.message) }
                    _snackbarEvents.emit(result.message)
                }
            }
        }
    }

    fun submitQuickOrRawText(rawInput: String, sourceLabel: String = "随手记") {
        viewModelScope.launch {
            val prefs = uiState.value.preferences
            val outcome = ingestionCoordinator.ingestManualOrSimulated(
                rawInput = rawInput,
                sourcePackage = null,
                defaultCurrency = prefs.displayCurrency,
                suicaAutoChargeOnly = prefs.suicaAutoChargeOnly,
                recordDiagnosticLog = false
            )
            emitOutcomeFeedback(outcome, sourceLabel)
        }
    }

    fun submitWithAiFallbackParser(rawInput: String) {
        val cleaned = rawInput.trim()
        if (cleaned.isEmpty()) return
        val state = uiState.value
        val provider = state.preferences.activeAiProvider
        val secret = secretFor(provider)
        if (secret.isBlank()) {
            viewModelScope.launch {
                _snackbarEvents.emit("请先到「AI 顾问」→「配置连接」填入云服务器口令或 API Key")
            }
            return
        }
        viewModelScope.launch {
            _aiRuntime.update { it.copy(isBusy = true) }
            val parsedResult = aiClient.parseExpenseWithAi(
                provider = provider,
                cloudBridgeUrl = state.preferences.cloudBridgeUrl,
                secret = secret,
                rawText = cleaned,
                defaultCurrency = state.preferences.displayCurrency
            )
            _aiRuntime.update { it.copy(isBusy = false) }
            parsedResult.onSuccess { parsed ->
                val outcome = ingestionCoordinator.ingestAlreadyParsed(
                    expense = parsed,
                    sourcePackage = "ai_fallback_${provider.name.lowercase()}",
                    recordDiagnosticLog = true
                )
                emitOutcomeFeedback(outcome, "AI 兜底解析")
            }.onFailure { err ->
                _snackbarEvents.emit("AI 解析失败：${err.message ?: "请检查网络连接"}")
            }
        }
    }

    fun simulateNotification(preset: SimulatedNotificationPreset) {
        viewModelScope.launch {
            val prefs = uiState.value.preferences
            val outcome = ingestionCoordinator.ingestManualOrSimulated(
                rawInput = preset.rawText,
                sourcePackage = preset.packageName,
                defaultCurrency = prefs.displayCurrency,
                suicaAutoChargeOnly = prefs.suicaAutoChargeOnly,
                recordDiagnosticLog = true,
                isSimulated = true
            )
            emitOutcomeFeedback(outcome, "模拟抓单")
        }
    }

    private suspend fun emitOutcomeFeedback(outcome: IngestionOutcome, sourceLabel: String) {
        when (outcome) {
            is IngestionOutcome.Captured -> {
                val formatted = CurrencyConverter.formatOriginal(outcome.expense.amountMinor, outcome.expense.currency)
                val sign = if (outcome.expense.type == TransactionType.INCOME) "+" else ""
                _snackbarEvents.emit("$sourceLabel 已入账：${outcome.expense.merchant} $sign$formatted")
            }

            is IngestionOutcome.EnrichedExisting -> {
                val formatted = CurrencyConverter.formatOriginal(outcome.expense.amountMinor, outcome.expense.currency)
                _snackbarEvents.emit("已补全已有账单：${outcome.previousMerchant} → ${outcome.expense.merchant} $formatted")
            }

            is IngestionOutcome.AutoDeduplicated -> {
                _snackbarEvents.emit("已自动去重：${outcome.detail}")
            }

            is IngestionOutcome.SuspectedDuplicate -> {
                val formatted = CurrencyConverter.formatOriginal(outcome.expense.amountMinor, outcome.expense.currency)
                _snackbarEvents.emit("检测到 15 分钟内同币同额（$formatted），已拦截至疑似重复")
            }

            is IngestionOutcome.Skipped -> {
                _snackbarEvents.emit(outcome.reason)
            }
        }
    }

    fun simulateQuickRandomPayment() {
        val pool = listOf(
            SimulatedNotificationPreset.PAYPAY_CONVENIENCE,
            SimulatedNotificationPreset.WECHAT_DRINK,
            SimulatedNotificationPreset.ALIPAY_SHOP,
            SimulatedNotificationPreset.CARD_DINING,
            SimulatedNotificationPreset.SUICA_AUTOCHARGE
        )
        simulateNotification(pool.random())
    }

    fun clearCaptureLogs() {
        viewModelScope.launch {
            captureLogDao.clearAll()
            _snackbarEvents.emit("已清空抓单诊断日志")
        }
    }

    fun keepDuplicate(txId: Long) {
        viewModelScope.launch {
            transactionDao.updateStatus(txId, CaptureStatus.CONFIRMED)
            _snackbarEvents.emit("已保留两笔交易并计入总览")
        }
    }

    fun ignoreDuplicate(txId: Long) {
        viewModelScope.launch {
            transactionDao.updateStatus(txId, CaptureStatus.IGNORED)
            _snackbarEvents.emit("已忽略重复通知")
        }
    }

    fun updateCategory(txId: Long, category: ExpenseCategory) {
        viewModelScope.launch {
            val newType = if (category == ExpenseCategory.INCOME_REFUND) {
                TransactionType.INCOME
            } else {
                TransactionType.EXPENSE
            }
            transactionDao.updateCategoryAndType(txId, category, newType)
            _snackbarEvents.emit("分类已更新为「${category.label}」（${newType.label}）")
        }
    }

    fun deleteTransaction(txId: Long) {
        viewModelScope.launch {
            transactionDao.deleteById(txId)
            _snackbarEvents.emit("已删除该笔记录")
        }
    }

    fun clearAllTransactions() {
        viewModelScope.launch {
            transactionDao.deleteAll()
            _snackbarEvents.emit("已清空全部账单记录")
        }
    }

    fun clearSimulatedTransactions() {
        viewModelScope.launch {
            transactionDao.deleteSimulatedOnly()
            _snackbarEvents.emit("已清除全部带「模拟」标签的测试账单")
        }
    }

    fun suggestedCsvFileName(): String = CsvExporter.suggestedFileName()

    fun buildCsvExportContent(): String {
        val state = uiState.value
        return CsvExporter.buildCsv(
            transactions = state.confirmedTransactions,
            displayCurrency = state.preferences.displayCurrency,
            jpyToCnyRate = state.preferences.jpyToCnyRate
        )
    }

    fun runQuickAiPrompt(prompt: LocalInsightEngine.QuickPrompt) {
        val state = uiState.value
        val provider = state.preferences.activeAiProvider
        val secret = secretFor(provider)

        if (secret.isBlank()) {
            val localReply = LocalInsightEngine.generateQuickInsight(
                prompt = prompt,
                transactions = state.confirmedTransactions,
                displayCurrency = state.preferences.displayCurrency,
                jpyToCnyRate = state.preferences.jpyToCnyRate,
                provider = provider
            )
            appendUserAndAi(prompt.label, localReply, "${provider.displayName} · 本地预览")
            return
        }

        val instruction = when (prompt) {
            LocalInsightEngine.QuickPrompt.WEEKLY_REPORT ->
                "请帮我生成一份本周消费周报，重点指出最大类目、小额消费占比与双币构成。"
            LocalInsightEngine.QuickPrompt.SMALL_ASSASSINS ->
                "请帮我揪出账本里的零碎“刺客”消费，找出最容易不知不觉花超的小额场景。"
            LocalInsightEngine.QuickPrompt.DUAL_CURRENCY_CHANNELS ->
                "请对比我的 JPY 与 CNY 双币支出结构以及不同支付渠道的使用习惯。"
            LocalInsightEngine.QuickPrompt.SAVING_TIPS ->
                "结合我的消费记录，给我 3 条温和、零负担、马上能做到的省钱微调建议。"
        }
        dispatchLiveAiQuestion(displayUserText = prompt.label, promptInstruction = instruction)
    }

    fun askAiQuestion(question: String) {
        val cleaned = question.trim()
        if (cleaned.isEmpty()) return
        val state = uiState.value
        val provider = state.preferences.activeAiProvider
        val secret = secretFor(provider)

        if (secret.isBlank()) {
            val localReply = LocalInsightEngine.answerQuestion(
                question = cleaned,
                transactions = state.confirmedTransactions,
                displayCurrency = state.preferences.displayCurrency,
                jpyToCnyRate = state.preferences.jpyToCnyRate,
                provider = provider
            )
            appendUserAndAi(cleaned, localReply, "${provider.displayName} · 本地预览")
            return
        }

        dispatchLiveAiQuestion(displayUserText = cleaned, promptInstruction = cleaned)
    }

    private fun dispatchLiveAiQuestion(displayUserText: String, promptInstruction: String) {
        val state = uiState.value
        val provider = state.preferences.activeAiProvider
        val secret = secretFor(provider)
        val nowMs = System.currentTimeMillis()
        val detectedSlice = LedgerContextBuilder.sliceForQuestion(
            allTransactions = state.confirmedTransactions,
            question = "$displayUserText $promptInstruction",
            nowEpochMs = nowMs
        )
        val targetTxs = detectedSlice?.transactions ?: state.confirmedTransactions.filter { !it.isSimulated }
        val contextSummary = LedgerContextBuilder.buildAnonymizedSummary(
            transactions = targetTxs,
            displayCurrency = state.preferences.displayCurrency,
            jpyToCnyRate = state.preferences.jpyToCnyRate,
            periodLabel = detectedSlice?.periodLabel,
            nowEpochMs = nowMs
        )
        val userMsgId = System.currentTimeMillis()
        _aiRuntime.update {
            it.copy(
                isBusy = true,
                statusBanner = "正在请求 ${provider.shortBadge}…",
                messages = it.messages + AiChatMessage(userMsgId, isUser = true, text = displayUserText)
            )
        }

        viewModelScope.launch {
            val fullPrompt = "$contextSummary\n\n【用户问题】\n$promptInstruction"
            when (
                val res = aiClient.ask(
                    provider = provider,
                    cloudBridgeUrl = state.preferences.cloudBridgeUrl,
                    secret = secret,
                    systemPrompt = LedgerContextBuilder.ADVISOR_SYSTEM_PROMPT,
                    userPrompt = fullPrompt
                )
            ) {
                is AiCallResult.Success -> {
                    val tag = "${res.sourceLabel} · ${"%.1f".format(res.elapsedMs / 1000.0)}s"
                    _aiRuntime.update {
                        it.copy(
                            isBusy = false,
                            statusBanner = "已收到 $tag 回复",
                            messages = it.messages + AiChatMessage(
                                id = System.currentTimeMillis(),
                                isUser = false,
                                text = res.text,
                                providerTag = tag
                            )
                        )
                    }
                }

                is AiCallResult.Error -> {
                    _aiRuntime.update {
                        it.copy(
                            isBusy = false,
                            statusBanner = res.message,
                            messages = it.messages + AiChatMessage(
                                id = System.currentTimeMillis(),
                                isUser = false,
                                text = "调用 ${provider.displayName} 失败：${res.message}\n（可检查网络连接、端口放行或口令配置）",
                                providerTag = "调用失败"
                            )
                        )
                    }
                }
            }
        }
    }

    private fun appendUserAndAi(userText: String, aiText: String, providerTag: String) {
        val baseId = System.currentTimeMillis()
        _aiRuntime.update {
            it.copy(
                messages = it.messages +
                    AiChatMessage(baseId, isUser = true, text = userText) +
                    AiChatMessage(baseId + 1, isUser = false, text = aiText, providerTag = providerTag)
            )
        }
    }

    fun addScheduledTask(
        title: String,
        promptGoal: String,
        frequency: ScheduleFrequency,
        hour: Int,
        minute: Int,
        provider: AiProvider
    ) {
        viewModelScope.launch {
            val entity = AiScheduledTaskEntity(
                title = title.trim().ifEmpty { "自定义定时分析" },
                promptGoal = promptGoal.trim().ifEmpty { "汇总近期零碎消费并给出省钱建议" },
                frequency = frequency,
                hour = hour.coerceIn(0, 23),
                minute = minute.coerceIn(0, 59),
                provider = provider,
                enabled = true
            )
            val id = taskDao.insert(entity)
            AiReportScheduler.scheduleTask(appContext, entity.copy(id = id))
            _snackbarEvents.emit("已注册 WorkManager 定时任务：${entity.formattedSchedule()}")
        }
    }

    fun updateScheduledTask(
        taskId: Long,
        title: String,
        promptGoal: String,
        frequency: ScheduleFrequency,
        hour: Int,
        minute: Int,
        provider: AiProvider
    ) {
        viewModelScope.launch {
            val safeTitle = title.trim().ifEmpty { "自定义定时分析" }
            val safeGoal = promptGoal.trim().ifEmpty { "汇总近期零碎消费并给出省钱建议" }
            val safeHour = hour.coerceIn(0, 23)
            val safeMinute = minute.coerceIn(0, 59)
            taskDao.updateDefinition(
                id = taskId,
                title = safeTitle,
                promptGoal = safeGoal,
                frequency = frequency,
                hour = safeHour,
                minute = safeMinute,
                provider = provider
            )
            val updated = taskDao.getById(taskId)
            if (updated != null) {
                AiReportScheduler.scheduleTask(appContext, updated)
                _snackbarEvents.emit("已更新定时任务：${updated.formattedSchedule()}")
            }
        }
    }

    fun toggleScheduledTask(taskId: Long, enabled: Boolean) {
        viewModelScope.launch {
            taskDao.setEnabled(taskId, enabled)
            val updated = taskDao.getById(taskId)
            if (updated != null) {
                AiReportScheduler.scheduleTask(appContext, updated)
            } else if (!enabled) {
                AiReportScheduler.cancelTask(appContext, taskId)
            }
            _snackbarEvents.emit(if (enabled) "已启用 WorkManager 后台调度" else "已暂停该定时任务")
        }
    }

    fun deleteScheduledTask(taskId: Long) {
        viewModelScope.launch {
            AiReportScheduler.cancelTask(appContext, taskId)
            taskDao.deleteById(taskId)
            _snackbarEvents.emit("已删除并取消后台定时任务")
        }
    }

    fun testRunScheduledTask(task: AiScheduledTaskEntity) {
        viewModelScope.launch {
            val state = uiState.value
            val nowMs = System.currentTimeMillis()
            val slice = LedgerContextBuilder.sliceForSchedule(
                allTransactions = state.confirmedTransactions,
                frequency = task.frequency,
                nowEpochMs = nowMs
            )
            val scopedTxs = slice.transactions

            if (scopedTxs.isEmpty()) {
                val emptySummary = "**统计区间：${slice.periodLabel}**\n\n该区间内暂无已确认收支记录（零消费），稳稳守住了钱包，继续保持轻松节奏！"
                taskDao.recordRun(task.id, nowMs, emptySummary)
                val pushed = ReportNotificationHelper.showReportNotification(appContext, task, emptySummary)
                _snackbarEvents.emit(
                    if (pushed) "「${slice.periodLabel}」暂无消费，已推送零支出小结" else "「${slice.periodLabel}」暂无消费记录"
                )
                return@launch
            }

            val secret = secretFor(task.provider)
            if (secret.isBlank()) {
                val preview = "【统计区间：${slice.periodLabel}】\n" +
                    LocalInsightEngine.runScheduledTaskPreview(
                        taskTitle = task.title,
                        promptGoal = task.promptGoal,
                        transactions = scopedTxs,
                        displayCurrency = state.preferences.displayCurrency,
                        jpyToCnyRate = state.preferences.jpyToCnyRate,
                        provider = task.provider
                    )
                taskDao.recordRun(task.id, nowMs, preview)
                val pushed = ReportNotificationHelper.showReportNotification(appContext, task, preview)
                _snackbarEvents.emit(
                    if (pushed) "试跑完成并已推送通知栏（本地预览）" else "试跑完成（本地预览；开启通知权限后可收推送）"
                )
                return@launch
            }

            _aiRuntime.update { it.copy(isBusy = true, statusBanner = "正在试跑「${task.title}」（${slice.periodLabel}）…") }
            val summaryPayload = LedgerContextBuilder.buildAnonymizedSummary(
                transactions = scopedTxs,
                displayCurrency = state.preferences.displayCurrency,
                jpyToCnyRate = state.preferences.jpyToCnyRate,
                periodLabel = slice.periodLabel,
                nowEpochMs = nowMs
            )
            val prompt = "$summaryPayload\n\n【定时分析任务：${task.title}】\n请严格只针对「${slice.periodLabel}」区间内的账单进行分析：${task.promptGoal}"
            when (
                val res = aiClient.ask(
                    provider = task.provider,
                    cloudBridgeUrl = state.preferences.cloudBridgeUrl,
                    secret = secret,
                    systemPrompt = LedgerContextBuilder.ADVISOR_SYSTEM_PROMPT,
                    userPrompt = prompt
                )
            ) {
                is AiCallResult.Success -> {
                    val reportWithHeader = "**统计区间：${slice.periodLabel}（共 ${scopedTxs.size} 笔）**\n\n${res.text}"
                    taskDao.recordRun(task.id, System.currentTimeMillis(), reportWithHeader)
                    val pushed = ReportNotificationHelper.showReportNotification(appContext, task, reportWithHeader)
                    _aiRuntime.update { it.copy(isBusy = false, statusBanner = "「${task.title}」试跑完成") }
                    _snackbarEvents.emit(
                        if (pushed) "真 AI 试跑完成，已推送系统通知栏" else "真 AI 试跑完成（开启通知权限后可推送摘要）"
                    )
                }

                is AiCallResult.Error -> {
                    _aiRuntime.update { it.copy(isBusy = false, statusBanner = res.message) }
                    _snackbarEvents.emit("试跑失败：${res.message}")
                }
            }
        }
    }

    private fun secretFor(provider: AiProvider): String = when (provider) {
        AiProvider.CLOUD_AGY, AiProvider.CLOUD_CODEX -> secretStore.getCloudBridgeToken()
        AiProvider.DEEPSEEK -> secretStore.getDeepSeekApiKey()
        AiProvider.GEMINI -> secretStore.getGeminiApiKey()
    }

    class Factory(
        private val appContext: Context,
        private val transactionDao: TransactionDao,
        private val taskDao: AiScheduledTaskDao,
        private val captureLogDao: CaptureLogDao,
        private val prefsRepo: UserPreferencesRepository,
        private val secretStore: SecretStore,
        private val aiClient: AiGatewayClient,
        private val exchangeRateClient: ExchangeRateClient,
        private val ingestionCoordinator: TransactionIngestionCoordinator
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LazyLedgerViewModel(
                appContext = appContext.applicationContext,
                transactionDao = transactionDao,
                taskDao = taskDao,
                captureLogDao = captureLogDao,
                prefsRepo = prefsRepo,
                secretStore = secretStore,
                aiClient = aiClient,
                exchangeRateClient = exchangeRateClient,
                ingestionCoordinator = ingestionCoordinator
            ) as T
        }
    }
}
