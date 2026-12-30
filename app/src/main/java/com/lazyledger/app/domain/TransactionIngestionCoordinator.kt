package com.lazyledger.app.domain

import com.lazyledger.app.data.local.CaptureLogDao
import com.lazyledger.app.data.local.CaptureLogEntity
import com.lazyledger.app.data.local.CaptureLogOutcome
import com.lazyledger.app.data.local.TransactionDao
import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.local.UserPreferencesRepository
import com.lazyledger.app.data.model.CaptureStatus
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.PaymentChannel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

sealed interface IngestionOutcome {
    data class Captured(val txId: Long, val expense: ParsedExpense) : IngestionOutcome
    data class EnrichedExisting(
        val txId: Long,
        val expense: ParsedExpense,
        val previousMerchant: String
    ) : IngestionOutcome
    data class AutoDeduplicated(val expense: ParsedExpense, val detail: String) : IngestionOutcome
    data class SuspectedDuplicate(val txId: Long, val expense: ParsedExpense, val duplicateOfId: Long) : IngestionOutcome
    data class Skipped(val reason: String) : IngestionOutcome
}

/**
 * Single source of truth for ingesting expenses from:
 * 1. Real Android NotificationListenerService pushes
 * 2. Optional WeChat/Alipay Accessibility screen enrichment (per-window isolated)
 * 3. Screenshot AI imports (smart-merging into existing generic records when matched)
 * 4. Quick-entry / pasted raw notifications / sandbox simulator
 */
class TransactionIngestionCoordinator(
    private val transactionDao: TransactionDao,
    private val captureLogDao: CaptureLogDao,
    private val prefsRepo: UserPreferencesRepository
) {
    private val recentNotificationFingerprints = ConcurrentHashMap<String, Long>()
    private val recentDiagnosticFingerprints = ConcurrentHashMap<String, Long>()
    /** Tracks first-seen time of companion live notification keys (e.g. Meituan live island) so old orders never hijack new payments. */
    private val seenCompanionKeyFirstMs = ConcurrentHashMap<String, Long>()
    /** Tracks companion notification keys already used to enrich a transaction so status updates ("已到店") never re-trigger. */
    private val consumedCompanionKeys = ConcurrentHashMap<String, Long>()
    /** Short-lived in-memory cache of merchant names seen on WeChat/Alipay payment confirmation sheets (before fingerprint tap). */
    private val pendingConfirmations = ArrayDeque<PendingMerchantHint>()
    /** Short-lived in-memory cache of fresh companion order notifications (Meituan/Luckin/Didi/JD) arriving slightly before WeChat notification. */
    private val pendingCompanionHints = ArrayDeque<PendingCompanionHint>()
    /** Serializes DB check-then-insert so simultaneous notifications (e.g. 掌上生活 + 招商银行 in the same ms) never race. */
    private val ingestionMutex = Mutex()

    private data class PendingMerchantHint(
        val channel: PaymentChannel,
        val currency: CurrencyCode,
        val amountMinor: Long,
        val merchant: String,
        val category: com.lazyledger.app.data.model.ExpenseCategory,
        val seenAtMs: Long
    )

    private data class PendingCompanionHint(
        val notificationKey: String,
        val context: CompanionOrderContext,
        val seenAtMs: Long
    )

    suspend fun ingestSystemNotification(
        packageName: String,
        title: String?,
        body: String?,
        postTimeMs: Long = System.currentTimeMillis(),
        subText: String? = null,
        notificationKey: String? = null
    ): IngestionOutcome {
        val prefs = prefsRepo.preferencesFlow.first()
        if (!prefs.autoCaptureEnabled) {
            return IngestionOutcome.Skipped("后台自动抓单已暂停")
        }

        // Companion order apps (Meituan / Ele.me / Luckin / Didi / JD / Taobao...) NEVER create new expenses;
        // they strictly enrich nearby generic WeChat/Alipay/Card payments within a tight time window.
        if (CompanionAppNotificationMatcher.isKnownCompanionPackage(packageName)) {
            return handleCompanionNotification(
                packageName = packageName,
                title = title,
                body = body,
                subText = subText,
                notificationKey = notificationKey,
                postTimeMs = postTimeMs
            )
        }

        val combinedRaw = listOfNotNull(title?.trim(), body?.trim())
            .filter { it.isNotEmpty() }
            .joinToString(" ")
        if (combinedRaw.isBlank()) {
            return IngestionOutcome.Skipped("通知内容为空")
        }

        // Suppress identical Android notification updates fired within 10 seconds
        val fingerprint = "$packageName|$combinedRaw"
        val prevTime = recentNotificationFingerprints[fingerprint]
        if (prevTime != null && kotlin.math.abs(postTimeMs - prevTime) <= REPOST_SUPPRESS_WINDOW_MS) {
            return IngestionOutcome.Skipped("忽略系统重复刷新通知")
        }
        recentNotificationFingerprints[fingerprint] = postTimeMs
        pruneOldFingerprints(postTimeMs)

        return when (
            val parsed = PaymentNotificationParser.parseNotification(
                packageName = packageName,
                title = title,
                body = body,
                suicaAutoChargeOnly = prefs.suicaAutoChargeOnly,
                allowGenericFallback = prefs.genericKeywordFallbackEnabled
            )
        ) {
            is NotificationParseResult.Skipped -> {
                if (PaymentNotificationParser.isKnownPaymentPackage(packageName)) {
                    recordLog(
                        timestampMs = postTimeMs,
                        sourcePackage = packageName,
                        rawText = combinedRaw.take(180),
                        channel = parsed.channelHint,
                        outcome = CaptureLogOutcome.SKIPPED,
                        detail = parsed.reason
                    )
                }
                IngestionOutcome.Skipped(parsed.reason)
            }

            is NotificationParseResult.Matched -> {
                persistParsedExpense(
                    expense = parsed.expense,
                    sourcePackage = packageName,
                    timestampMs = postTimeMs,
                    jpyToCnyRate = prefs.jpyToCnyRate,
                    autoDeduplicateWalletCard = prefs.autoDeduplicateWalletCard,
                    recordDiagnosticLog = true,
                    isSimulated = false
                )
            }
        }
    }

    suspend fun ingestManualOrSimulated(
        rawInput: String,
        sourcePackage: String? = null,
        defaultCurrency: CurrencyCode,
        suicaAutoChargeOnly: Boolean,
        timestampMs: Long = System.currentTimeMillis(),
        recordDiagnosticLog: Boolean = false,
        isSimulated: Boolean = false
    ): IngestionOutcome {
        val prefs = prefsRepo.preferencesFlow.first()
        val parsedExpense = if (!sourcePackage.isNullOrBlank()) {
            when (
                val res = PaymentNotificationParser.parseNotification(
                    packageName = sourcePackage,
                    title = null,
                    body = rawInput,
                    suicaAutoChargeOnly = suicaAutoChargeOnly,
                    allowGenericFallback = true
                )
            ) {
                is NotificationParseResult.Matched -> res.expense
                is NotificationParseResult.Skipped -> {
                    if (recordDiagnosticLog) {
                        recordLog(
                            timestampMs = timestampMs,
                            sourcePackage = sourcePackage,
                            rawText = rawInput.take(180),
                            channel = res.channelHint,
                            outcome = CaptureLogOutcome.SKIPPED,
                            detail = res.reason
                        )
                    }
                    return IngestionOutcome.Skipped(res.reason)
                }
            }
        } else {
            val quick = QuickEntryParser.parse(rawInput, defaultCurrency)
                ?: return IngestionOutcome.Skipped("未能识别金额，试试输入如「便利店饭团 380日元」或「奶茶 16元」")
            if (quick.isSuicaTapNotAutoCharge && suicaAutoChargeOnly) {
                return IngestionOutcome.Skipped("已按策略跳过 Suica 单次刷卡通知（仅抓 Auto-Charge 自动充值）")
            }
            quick
        }

        return persistParsedExpense(
            expense = parsedExpense,
            sourcePackage = sourcePackage,
            timestampMs = timestampMs,
            jpyToCnyRate = prefs.jpyToCnyRate,
            autoDeduplicateWalletCard = prefs.autoDeduplicateWalletCard,
            recordDiagnosticLog = recordDiagnosticLog,
            isSimulated = isSimulated
        )
    }

    /**
     * Processes per-window Accessibility snapshots collected from WeChat or Alipay.
     * Each window is parsed independently so background chat windows never poison payment dialogs.
     */
    suspend fun processScreenSnapshots(
        packageName: String,
        windowTextLists: List<List<String>>,
        triggerTag: String = "SCAN",
        className: String? = null,
        eventTimeMs: Long = System.currentTimeMillis()
    ): IngestionOutcome = ingestionMutex.withLock {
        val prefs = prefsRepo.preferencesFlow.first()
        if (!prefs.autoCaptureEnabled || !prefs.accessibilityEnrichEnabled) {
            return@withLock IngestionOutcome.Skipped("付款页无障碍补全已暂停")
        }

        val channelHint = when (packageName) {
            in PaymentNotificationParser.WECHAT_PACKAGES -> PaymentChannel.WECHAT_PAY
            in PaymentNotificationParser.ALIPAY_PACKAGES -> PaymentChannel.ALIPAY
            else -> null
        }

        val inspected = PaymentScreenTextParser.inspectWindowSnapshots(packageName, windowTextLists)
        if (inspected == null) {
            if (prefs.accessibilityDiagnosticEnabled) {
                logAccessibilityDiagnosticMiss(
                    packageName = packageName,
                    channelHint = channelHint,
                    windowTextLists = windowTextLists,
                    triggerTag = triggerTag,
                    className = className,
                    eventTimeMs = eventTimeMs
                )
            }
            return@withLock IngestionOutcome.Skipped("非付款页面")
        }

        // Case A: Payment confirmation / password / fingerprint sheet BEFORE payment finishes -> memory hint only!
        if (inspected is ScreenParseResult.PendingConfirmation) {
            pruneExpiredPendingHints(eventTimeMs)
            val alreadyCached = pendingConfirmations.any {
                it.currency == inspected.currency &&
                    it.amountMinor == inspected.amountMinor &&
                    it.merchant == inspected.merchant
            }
            if (!alreadyCached) {
                pendingConfirmations.addLast(
                    PendingMerchantHint(
                        channel = inspected.channel,
                        currency = inspected.currency,
                        amountMinor = inspected.amountMinor,
                        merchant = inspected.merchant,
                        category = inspected.category,
                        seenAtMs = eventTimeMs
                    )
                )
                val formatted = CurrencyConverter.formatOriginal(inspected.amountMinor, inspected.currency)
                recordLog(
                    timestampMs = eventTimeMs,
                    sourcePackage = "$packageName (付款弹窗)",
                    rawText = inspected.rawPreview.take(180),
                    channel = inspected.channel,
                    outcome = CaptureLogOutcome.SKIPPED,
                    detail = "已预缓存商户「${inspected.merchant}」$formatted（${inspected.category.label}），等待扣款通知"
                )
            }
            return@withLock IngestionOutcome.Skipped("已预缓存付款弹窗商户")
        }

        // Case B: Bill Detail / Payment Voucher page -> STRICTLY ENRICH-ONLY (NEVER inserts new duplicate!)
        if (inspected is ScreenParseResult.BillDetail) {
            val detailFingerprint = "DETAIL|$packageName|${inspected.merchant}|${inspected.currency.code}|${inspected.amountMinor}"
            val prevTime = recentNotificationFingerprints[detailFingerprint]
            if (prevTime != null && kotlin.math.abs(eventTimeMs - prevTime) <= SCREEN_SUPPRESS_WINDOW_MS) {
                return@withLock IngestionOutcome.Skipped("忽略同账单详情页重复扫描")
            }
            recentNotificationFingerprints[detailFingerprint] = eventTimeMs
            pruneOldFingerprints(eventTimeMs)

            val (minWindow, maxWindow) = if (inspected.billTimestampEpochMs != null) {
                (inspected.billTimestampEpochMs - BILL_DETAIL_EXACT_TIME_TOLERANCE_MS) to
                    (inspected.billTimestampEpochMs + BILL_DETAIL_EXACT_TIME_TOLERANCE_MS)
            } else {
                (eventTimeMs - BILL_DETAIL_FALLBACK_WINDOW_MS) to (eventTimeMs + 5L * 60L * 1000L)
            }

            val candidates = transactionDao.findConfirmedInTimeWindow(minWindow, maxWindow)
            val target = findBestGenericMatch(
                candidates = candidates,
                type = inspected.type,
                currency = inspected.currency,
                amountMinor = inspected.amountMinor,
                preferredChannel = inspected.channel
            )
            val formatted = CurrencyConverter.formatOriginal(inspected.amountMinor, inspected.currency)
            if (target != null) {
                transactionDao.enrichMerchantAndCategory(
                    id = target.id,
                    merchant = inspected.merchant,
                    category = inspected.category,
                    note = "账单详情自动补全商户"
                )
                recordLog(
                    timestampMs = eventTimeMs,
                    sourcePackage = "$packageName (账单详情)",
                    rawText = inspected.rawPreview.take(180),
                    channel = inspected.channel,
                    outcome = CaptureLogOutcome.CAPTURED,
                    detail = "账单详情已回填商户：${target.merchant} → ${inspected.merchant} $formatted · ${inspected.category.label}"
                )
                val enrichedExpense = ParsedExpense(
                    amountMinor = inspected.amountMinor,
                    currency = inspected.currency,
                    merchant = inspected.merchant,
                    category = inspected.category,
                    channel = inspected.channel,
                    note = "账单详情自动补全商户",
                    rawText = inspected.rawPreview,
                    type = inspected.type
                )
                return@withLock IngestionOutcome.EnrichedExisting(target.id, enrichedExpense, target.merchant)
            }

            if (prefs.accessibilityDiagnosticEnabled) {
                val diagKey = "DETAIL_MISS|${inspected.merchant}|${inspected.amountMinor}"
                if (allowDiagnosticLog(diagKey, eventTimeMs)) {
                    recordLog(
                        timestampMs = eventTimeMs,
                        sourcePackage = "$packageName (无障碍自检)",
                        rawText = inspected.rawPreview.take(180),
                        channel = inspected.channel,
                        outcome = CaptureLogOutcome.SKIPPED,
                        detail = "已读到账单详情「${inspected.merchant}」$formatted，但账本中无对应待补全通用记录（安全跳过，绝不重复记账）"
                    )
                }
            }
            return@withLock IngestionOutcome.Skipped("账单详情未匹配到待补全通用记录（不重复记账）")
        }

        // Case C: Real-time Payment Success page ("支付成功" / "付款成功") -> enrich recent generic tx OR insert cleanly
        val parsed = (inspected as ScreenParseResult.PaymentSuccess).expense

        val fingerprint = "SCREEN|$packageName|${parsed.merchant}|${parsed.currency.code}|${parsed.amountMinor}"
        val prevTime = recentNotificationFingerprints[fingerprint]
        if (prevTime != null && kotlin.math.abs(eventTimeMs - prevTime) <= SCREEN_SUPPRESS_WINDOW_MS) {
            return@withLock IngestionOutcome.Skipped("忽略同页重复渲染")
        }
        recentNotificationFingerprints[fingerprint] = eventTimeMs
        pruneOldFingerprints(eventTimeMs)

        val recentConfirmed = transactionDao.findConfirmedInTimeWindow(
            minTimestampMs = eventTimeMs - SCREEN_ENRICH_WINDOW_MS,
            maxTimestampMs = eventTimeMs + SCREEN_ENRICH_WINDOW_MS
        )
        val genericTarget = findBestGenericMatch(
            candidates = recentConfirmed,
            type = parsed.type,
            currency = parsed.currency,
            amountMinor = parsed.amountMinor,
            preferredChannel = parsed.channel
        )
        if (genericTarget != null) {
            transactionDao.enrichMerchantAndCategory(
                id = genericTarget.id,
                merchant = parsed.merchant,
                category = parsed.category,
                note = "付款页自动补全商户"
            )
            val formatted = CurrencyConverter.formatOriginal(parsed.amountMinor, parsed.currency)
            recordLog(
                timestampMs = eventTimeMs,
                sourcePackage = "$packageName (无障碍)",
                rawText = parsed.rawText.take(180),
                channel = parsed.channel,
                outcome = CaptureLogOutcome.CAPTURED,
                detail = "已补全商户：${parsed.merchant} $formatted · ${parsed.category.label}"
            )
            return@withLock IngestionOutcome.EnrichedExisting(genericTarget.id, parsed, genericTarget.merchant)
        }

        val alreadySameMerchant = recentConfirmed.any { tx ->
            tx.type == parsed.type &&
                tx.currency == parsed.currency &&
                tx.amountMinor == parsed.amountMinor &&
                tx.merchant.equals(parsed.merchant, ignoreCase = true)
        }
        if (alreadySameMerchant) {
            return@withLock IngestionOutcome.Skipped("该笔商户记录已存在，跳过重复页面")
        }

        persistParsedExpenseUnlocked(
            expense = parsed,
            sourcePackage = "$packageName#screen",
            timestampMs = eventTimeMs,
            jpyToCnyRate = prefs.jpyToCnyRate,
            autoDeduplicateWalletCard = prefs.autoDeduplicateWalletCard,
            recordDiagnosticLog = true,
            isSimulated = false
        )
    }

    /**
     * Ingests an already-parsed expense (from Screenshot AI or text AI fallback).
     * When [preferEnrichGenericWindowMs] > 0 and the incoming item has a concrete merchant name,
     * it first attempts to enrich an existing recent generic transaction (e.g. "微信支付商户")
     * with the same amount & type instead of creating a duplicate!
     */
    suspend fun ingestAlreadyParsed(
        expense: ParsedExpense,
        sourcePackage: String = "ai_fallback",
        timestampMs: Long = System.currentTimeMillis(),
        recordDiagnosticLog: Boolean = true,
        preferEnrichGenericWindowMs: Long = 0L
    ): IngestionOutcome = ingestionMutex.withLock {
        val prefs = prefsRepo.preferencesFlow.first()

        if (preferEnrichGenericWindowMs > 0L && expense.merchant !in GENERIC_MERCHANTS) {
            val candidates = transactionDao.findConfirmedInTimeWindow(
                minTimestampMs = timestampMs - preferEnrichGenericWindowMs,
                maxTimestampMs = timestampMs + 5L * 60L * 1000L
            ).filter { !it.isSimulated }
            val genericTarget = findBestGenericMatch(
                candidates = candidates,
                type = expense.type,
                currency = expense.currency,
                amountMinor = expense.amountMinor,
                preferredChannel = expense.channel
            )
            if (genericTarget != null) {
                transactionDao.enrichMerchantAndCategory(
                    id = genericTarget.id,
                    merchant = expense.merchant,
                    category = expense.category,
                    note = "截图 AI 补全商户"
                )
                if (recordDiagnosticLog) {
                    val formatted = CurrencyConverter.formatOriginal(expense.amountMinor, expense.currency)
                    recordLog(
                        timestampMs = timestampMs,
                        sourcePackage = sourcePackage,
                        rawText = expense.rawText.take(180),
                        channel = expense.channel,
                        outcome = CaptureLogOutcome.CAPTURED,
                        detail = "截图已补全已有账单：${genericTarget.merchant} → ${expense.merchant} $formatted · ${expense.category.label}"
                    )
                }
                return@withLock IngestionOutcome.EnrichedExisting(genericTarget.id, expense, genericTarget.merchant)
            }
        }

        persistParsedExpenseUnlocked(
            expense = expense,
            sourcePackage = sourcePackage,
            timestampMs = timestampMs,
            jpyToCnyRate = prefs.jpyToCnyRate,
            autoDeduplicateWalletCard = prefs.autoDeduplicateWalletCard,
            recordDiagnosticLog = recordDiagnosticLog,
            isSimulated = false
        )
    }

    private suspend fun logAccessibilityDiagnosticMiss(
        packageName: String,
        channelHint: PaymentChannel?,
        windowTextLists: List<List<String>>,
        triggerTag: String,
        className: String?,
        eventTimeMs: Long
    ) {
        val totalNodes = windowTextLists.sumOf { it.size }
        val clsSuffix = className?.takeIf { it.isNotBlank() }?.let { " / $it" } ?: ""

        if (totalNodes == 0) {
            val key = "ZERO|$packageName|${windowTextLists.size}|$className"
            if (!allowDiagnosticLog(key, eventTimeMs)) return
            recordLog(
                timestampMs = eventTimeMs,
                sourcePackage = "$packageName (无障碍自检)",
                rawText = "trigger=$triggerTag$clsSuffix · windows=${windowTextLists.size} · nodes=0",
                channel = channelHint,
                outcome = CaptureLogOutcome.SKIPPED,
                detail = "收到页面事件但读到 0 个文字节点 → 微信 8.0+ 可能已对该账号屏蔽无障碍内容"
            )
            return
        }

        val nonChatWindows = windowTextLists.filterNot { PaymentScreenTextParser.isLikelyChatWindow(it) }
        if (nonChatWindows.isEmpty()) {
            // Respect privacy: never log chat text even in diagnostic mode
            val key = "CHAT|$packageName"
            if (!allowDiagnosticLog(key, eventTimeMs)) return
            recordLog(
                timestampMs = eventTimeMs,
                sourcePackage = "$packageName (无障碍自检)",
                rawText = "trigger=$triggerTag$clsSuffix · windows=${windowTextLists.size}",
                channel = channelHint,
                outcome = CaptureLogOutcome.SKIPPED,
                detail = "无障碍工作正常（识别到普通聊天页，按隐私策略已跳过不读取内容）"
            )
            return
        }

        val previewTokens = nonChatWindows.first()
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(10)
            .map { token -> token.replace(Regex("""\d{6,}"""), "***") }
            .joinToString(" | ")
            .take(150)

        val key = "MISS|$packageName|${previewTokens.take(40)}"
        if (!allowDiagnosticLog(key, eventTimeMs)) return
        recordLog(
            timestampMs = eventTimeMs,
            sourcePackage = "$packageName (无障碍自检)",
            rawText = "节点预览: $previewTokens",
            channel = channelHint,
            outcome = CaptureLogOutcome.SKIPPED,
            detail = "读到 ${nonChatWindows.size} 窗口共 $totalNodes 个节点，未命中支付规则（$triggerTag$clsSuffix）"
        )
    }

    private fun allowDiagnosticLog(key: String, nowMs: Long): Boolean {
        val prev = recentDiagnosticFingerprints[key]
        if (prev != null && kotlin.math.abs(nowMs - prev) < DIAGNOSTIC_LOG_MIN_INTERVAL_MS) {
            return false
        }
        recentDiagnosticFingerprints[key] = nowMs
        if (recentDiagnosticFingerprints.size > 48) {
            val cutoff = nowMs - DIAGNOSTIC_LOG_MIN_INTERVAL_MS * 4
            recentDiagnosticFingerprints.entries.removeIf { it.value < cutoff }
        }
        return true
    }

    private fun findBestGenericMatch(
        candidates: List<TransactionEntity>,
        type: com.lazyledger.app.data.model.TransactionType,
        currency: CurrencyCode,
        amountMinor: Long,
        preferredChannel: PaymentChannel
    ): TransactionEntity? {
        val eligible = candidates.filter { tx ->
            tx.type == type &&
                tx.currency == currency &&
                tx.amountMinor == amountMinor &&
                tx.merchant in GENERIC_MERCHANTS
        }
        if (eligible.isEmpty()) return null
        return eligible.firstOrNull { it.channel == preferredChannel }
            ?: eligible.firstOrNull { it.channel == PaymentChannel.CREDIT_CARD }
            ?: eligible.firstOrNull()
    }

    private suspend fun handleCompanionNotification(
        packageName: String,
        title: String?,
        body: String?,
        subText: String?,
        notificationKey: String?,
        postTimeMs: Long
    ): IngestionOutcome = ingestionMutex.withLock {
        val effectiveKey = notificationKey?.takeIf { it.isNotBlank() }
            ?: "$packageName|${title?.trim().orEmpty()}|${body?.trim().orEmpty()}"

        // Once a live notification key has already enriched a transaction, never reuse it on later updates ("已到店"/"已送达")
        if (consumedCompanionKeys.containsKey(effectiveKey)) {
            return@withLock IngestionOutcome.Skipped("该伴随订单通知已关联过")
        }

        val firstSeenMs = seenCompanionKeyFirstMs.putIfAbsent(effectiveKey, postTimeMs) ?: postTimeMs
        pruneCompanionTrackingMaps(postTimeMs)
        // If this live notification has been alive for >3 minutes already, ignore later status transitions
        if (postTimeMs - firstSeenMs > COMPANION_LIVE_MAX_AGE_MS) {
            return@withLock IngestionOutcome.Skipped("忽略持续超过 3 分钟的旧订单状态更新")
        }

        val ctx = CompanionAppNotificationMatcher.match(
            packageName = packageName,
            title = title,
            body = body,
            subText = subText
        ) ?: return@withLock IngestionOutcome.Skipped("非早期下单/备餐状态通知")

        // Path 1: Companion notification arrived AFTER a generic payment (e.g. WeChat "已支付¥24.30" 5 seconds ago)
        val recentConfirmed = transactionDao.findConfirmedInTimeWindow(
            minTimestampMs = postTimeMs - COMPANION_CORRELATION_WINDOW_MS,
            maxTimestampMs = postTimeMs + 30_000L
        )
        val genericTarget = recentConfirmed.firstOrNull { tx ->
            !tx.isSimulated &&
                tx.type == com.lazyledger.app.data.model.TransactionType.EXPENSE &&
                tx.merchant in GENERIC_MERCHANTS &&
                (ctx.amountMinor == null || ctx.currency == null ||
                    (tx.currency == ctx.currency && tx.amountMinor == ctx.amountMinor))
        }

        if (genericTarget != null) {
            transactionDao.enrichMerchantAndCategory(
                id = genericTarget.id,
                merchant = ctx.merchant,
                category = ctx.category,
                note = "关联「${ctx.appLabel}」通知自动补全"
            )
            consumedCompanionKeys[effectiveKey] = postTimeMs
            val formatted = CurrencyConverter.formatOriginal(genericTarget.amountMinor, genericTarget.currency)
            recordLog(
                timestampMs = postTimeMs,
                sourcePackage = "$packageName (关联补全)",
                rawText = ctx.rawPreview,
                channel = genericTarget.channel,
                outcome = CaptureLogOutcome.CAPTURED,
                detail = "关联「${ctx.appLabel}」补全商户：${genericTarget.merchant} → ${ctx.merchant} $formatted · ${ctx.category.label}"
            )
            val enrichedExpense = ParsedExpense(
                amountMinor = genericTarget.amountMinor,
                currency = genericTarget.currency,
                merchant = ctx.merchant,
                category = ctx.category,
                channel = genericTarget.channel,
                note = "关联「${ctx.appLabel}」通知自动补全",
                rawText = ctx.rawPreview,
                type = genericTarget.type
            )
            return@withLock IngestionOutcome.EnrichedExisting(genericTarget.id, enrichedExpense, genericTarget.merchant)
        }

        // Path 2: Companion notification arrived slightly BEFORE WeChat/Alipay payment push -> cache briefly for 2 min
        pruneExpiredCompanionHints(postTimeMs)
        val alreadyQueued = pendingCompanionHints.any { it.notificationKey == effectiveKey }
        if (!alreadyQueued) {
            pendingCompanionHints.addLast(
                PendingCompanionHint(
                    notificationKey = effectiveKey,
                    context = ctx,
                    seenAtMs = postTimeMs
                )
            )
        }
        IngestionOutcome.Skipped("已暂存「${ctx.merchant}」订单上下文，等待扣款通知")
    }

    private fun consumeMatchingCompanionHint(
        currency: CurrencyCode,
        amountMinor: Long,
        nowMs: Long
    ): PendingCompanionHint? {
        pruneExpiredCompanionHints(nowMs)
        val idx = pendingCompanionHints.indexOfLast { hint ->
            !consumedCompanionKeys.containsKey(hint.notificationKey) &&
                (hint.context.amountMinor == null || hint.context.currency == null ||
                    (hint.context.currency == currency && hint.context.amountMinor == amountMinor))
        }
        if (idx < 0) return null
        val matched = pendingCompanionHints.removeAt(idx)
        consumedCompanionKeys[matched.notificationKey] = nowMs
        return matched
    }

    private fun pruneExpiredCompanionHints(nowMs: Long) {
        while (pendingCompanionHints.isNotEmpty() &&
            nowMs - pendingCompanionHints.first().seenAtMs > COMPANION_PRECACHE_WINDOW_MS
        ) {
            pendingCompanionHints.removeFirst()
        }
        while (pendingCompanionHints.size > 10) {
            pendingCompanionHints.removeFirst()
        }
    }

    private fun pruneCompanionTrackingMaps(nowMs: Long) {
        val cutoff = nowMs - 2L * 60L * 60L * 1000L
        if (seenCompanionKeyFirstMs.size > 128) {
            seenCompanionKeyFirstMs.entries.removeIf { it.value < cutoff }
        }
        if (consumedCompanionKeys.size > 128) {
            consumedCompanionKeys.entries.removeIf { it.value < cutoff }
        }
    }

    private suspend fun persistParsedExpense(
        expense: ParsedExpense,
        sourcePackage: String?,
        timestampMs: Long,
        jpyToCnyRate: Double,
        autoDeduplicateWalletCard: Boolean,
        recordDiagnosticLog: Boolean,
        isSimulated: Boolean
    ): IngestionOutcome = ingestionMutex.withLock {
        persistParsedExpenseUnlocked(
            expense = expense,
            sourcePackage = sourcePackage,
            timestampMs = timestampMs,
            jpyToCnyRate = jpyToCnyRate,
            autoDeduplicateWalletCard = autoDeduplicateWalletCard,
            recordDiagnosticLog = recordDiagnosticLog,
            isSimulated = isSimulated
        )
    }

    private suspend fun persistParsedExpenseUnlocked(
        expense: ParsedExpense,
        sourcePackage: String?,
        timestampMs: Long,
        jpyToCnyRate: Double,
        autoDeduplicateWalletCard: Boolean,
        recordDiagnosticLog: Boolean,
        isSimulated: Boolean
    ): IngestionOutcome {
        val enrichedExpense = if (!isSimulated && expense.merchant in GENERIC_MERCHANTS) {
            val a11yHint = consumeMatchingPendingHint(expense.currency, expense.amountMinor, timestampMs)
            if (a11yHint != null) {
                expense.copy(
                    merchant = a11yHint.merchant,
                    category = a11yHint.category,
                    note = "付款弹窗自动补全商户"
                )
            } else if (expense.type == com.lazyledger.app.data.model.TransactionType.EXPENSE) {
                val companionHint = consumeMatchingCompanionHint(expense.currency, expense.amountMinor, timestampMs)
                if (companionHint != null) {
                    expense.copy(
                        merchant = companionHint.context.merchant,
                        category = companionHint.context.category,
                        note = "关联「${companionHint.context.appLabel}」通知自动补全"
                    )
                } else {
                    expense
                }
            } else {
                expense
            }
        } else {
            expense
        }

        val recentConfirmed = transactionDao.findConfirmedInTimeWindow(
            minTimestampMs = timestampMs - QuickEntryParser.DUPLICATE_WINDOW_MS,
            maxTimestampMs = timestampMs + QuickEntryParser.DUPLICATE_WINDOW_MS
        )

        val decision = DeduplicationPolicy.evaluate(
            incoming = enrichedExpense,
            recentConfirmed = recentConfirmed,
            jpyToCnyRate = jpyToCnyRate,
            autoDeduplicateWalletCard = autoDeduplicateWalletCard,
            incomingSourcePackage = sourcePackage,
            incomingTimestampMs = timestampMs
        )
        val formatted = CurrencyConverter.formatOriginal(enrichedExpense.amountMinor, enrichedExpense.currency)

        return when (decision) {
            is DeduplicationDecision.AcceptAsNew -> {
                val txId = transactionDao.insert(
                    TransactionEntity(
                        amountMinor = enrichedExpense.amountMinor,
                        currency = enrichedExpense.currency,
                        merchant = enrichedExpense.merchant,
                        category = enrichedExpense.category,
                        channel = enrichedExpense.channel,
                        timestampEpochMs = timestampMs,
                        note = enrichedExpense.note,
                        rawNotificationText = enrichedExpense.rawText,
                        sourcePackage = sourcePackage,
                        status = CaptureStatus.CONFIRMED,
                        isSimulated = isSimulated,
                        type = enrichedExpense.type
                    )
                )
                if (recordDiagnosticLog) {
                    val simPrefix = if (isSimulated) "[模拟] " else ""
                    recordLog(
                        timestampMs = timestampMs,
                        sourcePackage = sourcePackage ?: "manual",
                        rawText = enrichedExpense.rawText.take(180),
                        channel = enrichedExpense.channel,
                        outcome = CaptureLogOutcome.CAPTURED,
                        detail = "$simPrefix${enrichedExpense.merchant} $formatted · ${enrichedExpense.category.label}"
                    )
                }
                IngestionOutcome.Captured(txId, enrichedExpense)
            }

            is DeduplicationDecision.AutoIgnoreIncoming -> {
                transactionDao.insert(
                    TransactionEntity(
                        amountMinor = enrichedExpense.amountMinor,
                        currency = enrichedExpense.currency,
                        merchant = enrichedExpense.merchant,
                        category = enrichedExpense.category,
                        channel = enrichedExpense.channel,
                        timestampEpochMs = timestampMs,
                        note = enrichedExpense.note,
                        rawNotificationText = enrichedExpense.rawText,
                        sourcePackage = sourcePackage,
                        status = CaptureStatus.IGNORED,
                        duplicateOfId = decision.matchedExistingId,
                        isSimulated = isSimulated,
                        type = enrichedExpense.type
                    )
                )
                if (recordDiagnosticLog) {
                    val simPrefix = if (isSimulated) "[模拟] " else ""
                    recordLog(
                        timestampMs = timestampMs,
                        sourcePackage = sourcePackage ?: "manual",
                        rawText = enrichedExpense.rawText.take(180),
                        channel = enrichedExpense.channel,
                        outcome = CaptureLogOutcome.AUTO_DEDUPLICATED,
                        detail = "$simPrefix${decision.reason}"
                    )
                }
                IngestionOutcome.AutoDeduplicated(enrichedExpense, decision.reason)
            }

            is DeduplicationDecision.AutoReplaceExistingWithIncoming -> {
                transactionDao.updateStatus(decision.existingCardId, CaptureStatus.IGNORED)
                val txId = transactionDao.insert(
                    TransactionEntity(
                        amountMinor = enrichedExpense.amountMinor,
                        currency = enrichedExpense.currency,
                        merchant = enrichedExpense.merchant,
                        category = enrichedExpense.category,
                        channel = enrichedExpense.channel,
                        timestampEpochMs = timestampMs,
                        note = enrichedExpense.note,
                        rawNotificationText = enrichedExpense.rawText,
                        sourcePackage = sourcePackage,
                        status = CaptureStatus.CONFIRMED,
                        isSimulated = isSimulated,
                        type = enrichedExpense.type
                    )
                )
                if (recordDiagnosticLog) {
                    val simPrefix = if (isSimulated) "[模拟] " else ""
                    recordLog(
                        timestampMs = timestampMs,
                        sourcePackage = sourcePackage ?: "manual",
                        rawText = enrichedExpense.rawText.take(180),
                        channel = enrichedExpense.channel,
                        outcome = CaptureLogOutcome.AUTO_DEDUPLICATED,
                        detail = "$simPrefix${decision.reason}"
                    )
                }
                IngestionOutcome.Captured(txId, enrichedExpense)
            }

            is DeduplicationDecision.FlagSuspectedDuplicate -> {
                val txId = transactionDao.insert(
                    TransactionEntity(
                        amountMinor = enrichedExpense.amountMinor,
                        currency = enrichedExpense.currency,
                        merchant = enrichedExpense.merchant,
                        category = enrichedExpense.category,
                        channel = enrichedExpense.channel,
                        timestampEpochMs = timestampMs,
                        note = enrichedExpense.note,
                        rawNotificationText = enrichedExpense.rawText,
                        sourcePackage = sourcePackage,
                        status = CaptureStatus.SUSPECTED_DUPLICATE,
                        duplicateOfId = decision.matchedExistingId,
                        isSimulated = isSimulated,
                        type = enrichedExpense.type
                    )
                )
                if (recordDiagnosticLog) {
                    val simPrefix = if (isSimulated) "[模拟] " else ""
                    recordLog(
                        timestampMs = timestampMs,
                        sourcePackage = sourcePackage ?: "manual",
                        rawText = enrichedExpense.rawText.take(180),
                        channel = enrichedExpense.channel,
                        outcome = CaptureLogOutcome.SUSPECTED_DUPLICATE,
                        detail = "$simPrefix${enrichedExpense.merchant} $formatted（${decision.reason}）"
                    )
                }
                IngestionOutcome.SuspectedDuplicate(txId, enrichedExpense, decision.matchedExistingId)
            }
        }
    }

    private fun consumeMatchingPendingHint(
        currency: CurrencyCode,
        amountMinor: Long,
        nowMs: Long
    ): PendingMerchantHint? {
        pruneExpiredPendingHints(nowMs)
        val idx = pendingConfirmations.indexOfLast {
            it.currency == currency && it.amountMinor == amountMinor
        }
        return if (idx >= 0) pendingConfirmations.removeAt(idx) else null
    }

    private fun pruneExpiredPendingHints(nowMs: Long) {
        while (pendingConfirmations.isNotEmpty() &&
            nowMs - pendingConfirmations.first().seenAtMs > SCREEN_ENRICH_WINDOW_MS
        ) {
            pendingConfirmations.removeFirst()
        }
        while (pendingConfirmations.size > 12) {
            pendingConfirmations.removeFirst()
        }
    }

    private suspend fun recordLog(
        timestampMs: Long,
        sourcePackage: String,
        rawText: String,
        channel: PaymentChannel?,
        outcome: CaptureLogOutcome,
        detail: String
    ) {
        captureLogDao.insert(
            CaptureLogEntity(
                timestampEpochMs = timestampMs,
                sourcePackage = sourcePackage,
                rawText = rawText,
                channel = channel,
                outcome = outcome,
                detail = detail
            )
        )
        captureLogDao.trimOldLogs()
    }

    private fun pruneOldFingerprints(nowMs: Long) {
        if (recentNotificationFingerprints.size > 64) {
            val cutoff = nowMs - REPOST_SUPPRESS_WINDOW_MS * 3
            recentNotificationFingerprints.entries.removeIf { it.value < cutoff }
        }
    }

    companion object {
        private const val REPOST_SUPPRESS_WINDOW_MS = 10_000L
        private const val SCREEN_SUPPRESS_WINDOW_MS = 25_000L
        private const val SCREEN_ENRICH_WINDOW_MS = 3L * 60L * 1000L
        private const val BILL_DETAIL_EXACT_TIME_TOLERANCE_MS = 10L * 60L * 1000L
        private const val BILL_DETAIL_FALLBACK_WINDOW_MS = 48L * 60L * 60L * 1000L
        private const val COMPANION_CORRELATION_WINDOW_MS = 3L * 60L * 1000L
        private const val COMPANION_PRECACHE_WINDOW_MS = 2L * 60L * 1000L
        private const val COMPANION_LIVE_MAX_AGE_MS = 3L * 60L * 1000L
        private const val DIAGNOSTIC_LOG_MIN_INTERVAL_MS = 2_500L
        const val SCREENSHOT_ENRICH_WINDOW_MS = 48L * 60L * 60L * 1000L

        private val GENERIC_MERCHANTS = setOf(
            "微信支付商户",
            "微信收款 / 转账",
            "微信退款到账",
            "支付宝消费",
            "支付宝收款 / 回款",
            "PayPay 付款",
            "信用卡消费",
            "银行卡入账 / 退款",
            "银行卡转出"
        )
    }
}
