package com.lazyledger.app.domain

import com.lazyledger.app.data.local.TransactionEntity
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.PaymentChannel
import java.math.BigDecimal
import java.math.RoundingMode

sealed interface DeduplicationDecision {
    /** No conflict; insert incoming as CONFIRMED. */
    data object AcceptAsNew : DeduplicationDecision

    /** Auto-ignore incoming (e.g., credit card alert duplicating an existing wallet record). */
    data class AutoIgnoreIncoming(
        val matchedExistingId: Long,
        val reason: String
    ) : DeduplicationDecision

    /** Incoming wallet record has richer merchant info than existing credit card record -> replace card with wallet. */
    data class AutoReplaceExistingWithIncoming(
        val existingCardId: Long,
        val reason: String
    ) : DeduplicationDecision

    /** Potential duplicate (e.g. same channel twice or auto-dedup off) -> flag for manual user confirmation. */
    data class FlagSuspectedDuplicate(
        val matchedExistingId: Long,
        val reason: String
    ) : DeduplicationDecision
}

/**
 * Pure decision engine for 15-minute duplicate resolution:
 * - Wallet (PayPay / WeChat / Alipay) + Credit Card exact match OR cross-currency within <= 4% FX tolerance:
 *   When autoDeduplicateWalletCard = true, keeps the Wallet record (richer merchant name) and silently archives the Card alert.
 * - Same-channel repeats (e.g. two PayPay purchases of the same price): always flagged as SUSPECTED_DUPLICATE so real repeat buys aren't lost.
 */
object DeduplicationPolicy {
    private val walletChannels = setOf(
        PaymentChannel.PAYPAY,
        PaymentChannel.WECHAT_PAY,
        PaymentChannel.ALIPAY
    )

    private val CROSS_CURRENCY_TOLERANCE = BigDecimal("0.04")

    fun evaluate(
        incoming: ParsedExpense,
        recentConfirmed: List<TransactionEntity>,
        jpyToCnyRate: Double,
        autoDeduplicateWalletCard: Boolean,
        incomingSourcePackage: String? = null,
        incomingTimestampMs: Long = System.currentTimeMillis()
    ): DeduplicationDecision {
        // 1. Exact same-type, same-currency & same-amount match (never dedup EXPENSE against INCOME/refund!)
        val exactMatch = recentConfirmed.firstOrNull { existing ->
            existing.type == incoming.type &&
                existing.currency == incoming.currency &&
                existing.amountMinor == incoming.amountMinor
        }
        if (exactMatch != null) {
            return resolvePair(
                existing = exactMatch,
                incoming = incoming,
                incomingSourcePackage = incomingSourcePackage,
                incomingTimestampMs = incomingTimestampMs,
                autoDeduplicateWalletCard = autoDeduplicateWalletCard,
                isCrossCurrency = false
            )
        }

        // 2. Cross-currency Wallet <-> Credit Card approximate match (same type within 4%)
        val crossMatch = recentConfirmed.firstOrNull { existing ->
            existing.type == incoming.type &&
                existing.currency != incoming.currency &&
                isWalletCardPair(existing.channel, incoming.channel) &&
                isWithinCrossCurrencyTolerance(existing, incoming, jpyToCnyRate)
        }
        if (crossMatch != null) {
            return resolvePair(
                existing = crossMatch,
                incoming = incoming,
                incomingSourcePackage = incomingSourcePackage,
                incomingTimestampMs = incomingTimestampMs,
                autoDeduplicateWalletCard = autoDeduplicateWalletCard,
                isCrossCurrency = true
            )
        }

        return DeduplicationDecision.AcceptAsNew
    }

    private val genericMerchantNames = setOf(
        "微信支付商户",
        "微信收款 / 转账",
        "微信退款到账",
        "微信转出 / 红包",
        "支付宝消费",
        "支付宝收款 / 回款",
        "支付宝退款",
        "支付宝转账",
        "PayPay 付款",
        "PayPay 收款/返金",
        "PayPay 转账送金",
        "信用卡消费",
        "银行卡入账 / 退款",
        "银行卡转出"
    )

    private fun resolvePair(
        existing: TransactionEntity,
        incoming: ParsedExpense,
        incomingSourcePackage: String?,
        incomingTimestampMs: Long,
        autoDeduplicateWalletCard: Boolean,
        isCrossCurrency: Boolean
    ): DeduplicationDecision {
        val incomingChannel = incoming.channel
        val walletCardPair = isWalletCardPair(existing.channel, incomingChannel)
        val crossLabel = if (isCrossCurrency) "跨币折算近似" else "同币同额"

        // Same-channel notification arriving right after Accessibility screen capture (or vice versa):
        // if one has a real merchant name and the other is generic (e.g. "微信支付商户"), auto-deduplicate keeping the real merchant!
        val sameChannelGenericPair = !isCrossCurrency &&
            existing.channel == incomingChannel &&
            kotlin.math.abs(incomingTimestampMs - existing.timestampEpochMs) <= DUAL_CARD_APP_WINDOW_MS &&
            (existing.merchant in genericMerchantNames) != (incoming.merchant in genericMerchantNames)

        if (sameChannelGenericPair) {
            return if (existing.merchant in genericMerchantNames) {
                DeduplicationDecision.AutoReplaceExistingWithIncoming(
                    existingCardId = existing.id,
                    reason = "同笔${incomingChannel.label}已从付款页补全真实商户「${incoming.merchant}」"
                )
            } else {
                DeduplicationDecision.AutoIgnoreIncoming(
                    matchedExistingId = existing.id,
                    reason = "已有带商户名记录「${existing.merchant}」，自动忽略无商户名泛称通知"
                )
            }
        }

        if (autoDeduplicateWalletCard && walletCardPair) {
            return if (existing.channel in walletChannels && incomingChannel == PaymentChannel.CREDIT_CARD) {
                // If wallet only has generic merchant ("微信支付商户") while bank card carries a real merchant name, keep the richer card record!
                if (existing.merchant in genericMerchantNames && incoming.merchant !in genericMerchantNames) {
                    DeduplicationDecision.AutoReplaceExistingWithIncoming(
                        existingCardId = existing.id,
                        reason = "微信通知无商户名，已自动采用银行卡商户详情「${incoming.merchant}」"
                    )
                } else {
                    DeduplicationDecision.AutoIgnoreIncoming(
                        matchedExistingId = existing.id,
                        reason = "15分钟内与${existing.channel.label}（${existing.merchant}）$crossLabel，已自动保留钱包明细并归档银行卡提醒"
                    )
                }
            } else {
                if (incoming.merchant in genericMerchantNames && existing.merchant !in genericMerchantNames) {
                    DeduplicationDecision.AutoIgnoreIncoming(
                        matchedExistingId = existing.id,
                        reason = "银行卡已记录真实商户「${existing.merchant}」，自动归档无商户名钱包通知"
                    )
                } else {
                    DeduplicationDecision.AutoReplaceExistingWithIncoming(
                        existingCardId = existing.id,
                        reason = "15分钟内与银行卡（${existing.merchant}）$crossLabel，已自动替换为更准确的${incomingChannel.label}明细"
                    )
                }
            }
        }

        // Dual bank-app push for the same card swipe within 2 minutes (e.g., 掌上生活 + 招商银行 simultaneously)
        val dualCardAppPush = autoDeduplicateWalletCard &&
            !isCrossCurrency &&
            existing.channel == PaymentChannel.CREDIT_CARD &&
            incomingChannel == PaymentChannel.CREDIT_CARD &&
            !existing.sourcePackage.isNullOrBlank() &&
            !incomingSourcePackage.isNullOrBlank() &&
            existing.sourcePackage != incomingSourcePackage &&
            kotlin.math.abs(incomingTimestampMs - existing.timestampEpochMs) <= DUAL_CARD_APP_WINDOW_MS

        if (dualCardAppPush) {
            val existingGeneric = existing.merchant in genericMerchantNames
            val incomingGeneric = incoming.merchant in genericMerchantNames
            return if (existingGeneric && !incomingGeneric) {
                DeduplicationDecision.AutoReplaceExistingWithIncoming(
                    existingCardId = existing.id,
                    reason = "同笔刷卡/退款收到双银行 App 推送，已自动替换为带商户名的记录（${incoming.merchant}）"
                )
            } else {
                DeduplicationDecision.AutoIgnoreIncoming(
                    matchedExistingId = existing.id,
                    reason = "同笔刷卡/退款收到双银行 App 推送，已自动保留「${existing.merchant}」并归档重复提醒"
                )
            }
        }

        return DeduplicationDecision.FlagSuspectedDuplicate(
            matchedExistingId = existing.id,
            reason = "15分钟内与${existing.channel.label}（${existing.merchant}）$crossLabel"
        )
    }

    private const val DUAL_CARD_APP_WINDOW_MS = 2L * 60L * 1000L

    private fun isWalletCardPair(a: PaymentChannel, b: PaymentChannel): Boolean =
        (a in walletChannels && b == PaymentChannel.CREDIT_CARD) ||
            (b in walletChannels && a == PaymentChannel.CREDIT_CARD)

    private fun isWithinCrossCurrencyTolerance(
        existing: TransactionEntity,
        incoming: ParsedExpense,
        jpyToCnyRate: Double
    ): Boolean {
        val existingJpy = CurrencyConverter.convertToMajor(
            amountMinor = existing.amountMinor,
            from = existing.currency,
            to = CurrencyCode.JPY,
            jpyToCnyRate = jpyToCnyRate
        )
        val incomingJpy = CurrencyConverter.convertToMajor(
            amountMinor = incoming.amountMinor,
            from = incoming.currency,
            to = CurrencyCode.JPY,
            jpyToCnyRate = jpyToCnyRate
        )
        val maxVal = existingJpy.max(incomingJpy)
        if (maxVal <= BigDecimal.ZERO) return false
        val diffRatio = existingJpy.subtract(incomingJpy).abs().divide(maxVal, 4, RoundingMode.HALF_UP)
        return diffRatio <= CROSS_CURRENCY_TOLERANCE
    }
}
