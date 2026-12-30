package com.lazyledger.app.domain

import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import java.math.BigDecimal

data class CompanionOrderContext(
    val packageName: String,
    val appLabel: String,
    val merchant: String,
    val category: ExpenseCategory,
    val currency: CurrencyCode? = null,
    val amountMinor: Long? = null,
    val rawPreview: String
)

/**
 * Pure matcher for non-payment companion app notifications (e.g. Meituan takeout, Ele.me, Luckin,
 * Didi, Taobao, JD, 12306) that arrive right around a generic WeChat/Alipay payment notification
 * ("微信支付 已支付¥24.30").
 *
 * Safety invariants:
 * - NEVER creates a new expense on its own; strictly enriches an existing/incoming generic payment.
 * - Rejects marketing/coupon/navigation spam and late-delivery milestones ("已送达" / "已到店")
 *   so an older order arriving 40 minutes later never hijacks a new unrelated payment.
 */
object CompanionAppNotificationMatcher {

    private data class CompanionAppProfile(
        val appLabel: String,
        val defaultCategory: ExpenseCategory
    )

    private val knownCompanionApps: Map<String, CompanionAppProfile> = mapOf(
        // 外卖 / 餐饮 / 生鲜买菜
        "com.sankuai.meituan" to CompanionAppProfile("美团", ExpenseCategory.DINING_CONVENIENCE),
        "com.sankuai.meituan.takeoutnew" to CompanionAppProfile("美团外卖", ExpenseCategory.DINING_CONVENIENCE),
        "me.ele" to CompanionAppProfile("饿了么外卖", ExpenseCategory.DINING_CONVENIENCE),
        "com.dianping.v1" to CompanionAppProfile("大众点评", ExpenseCategory.DINING_CONVENIENCE),
        "com.wudaokou.hippo" to CompanionAppProfile("盒马", ExpenseCategory.DINING_CONVENIENCE),
        "com.yaya.zone" to CompanionAppProfile("叮咚买菜", ExpenseCategory.DINING_CONVENIENCE),
        "com.pupumall.customer" to CompanionAppProfile("朴朴超市", ExpenseCategory.DINING_CONVENIENCE),
        "cn.samsclub.app" to CompanionAppProfile("山姆会员店", ExpenseCategory.DAILY_SHOPPING),
        "com.yek.android.kfc.activitys" to CompanionAppProfile("肯德基", ExpenseCategory.DINING_CONVENIENCE),
        "com.mcdonalds.gma.cn" to CompanionAppProfile("麦当劳", ExpenseCategory.DINING_CONVENIENCE),
        "com.ubercab.eats" to CompanionAppProfile("Uber Eats", ExpenseCategory.DINING_CONVENIENCE),
        "jp.co.demaecan.android" to CompanionAppProfile("出前館", ExpenseCategory.DINING_CONVENIENCE),

        // 咖啡 / 奶茶 / 饮品
        "com.lucky.luckyclient" to CompanionAppProfile("瑞幸咖啡", ExpenseCategory.DRINKS_SNACKS),
        "com.starbucks.cn" to CompanionAppProfile("星巴克", ExpenseCategory.DRINKS_SNACKS),
        "com.starbucks.jp" to CompanionAppProfile("星巴克", ExpenseCategory.DRINKS_SNACKS),
        "com.heytea.tea" to CompanionAppProfile("喜茶", ExpenseCategory.DRINKS_SNACKS),
        "com.mxbc.mxsa" to CompanionAppProfile("蜜雪冰城", ExpenseCategory.DRINKS_SNACKS),
        "com.cotti.coffee" to CompanionAppProfile("库迪咖啡", ExpenseCategory.DRINKS_SNACKS),
        "com.chagee.app" to CompanionAppProfile("霸王茶姬", ExpenseCategory.DRINKS_SNACKS),
        "com.naixue.app" to CompanionAppProfile("奈雪的茶", ExpenseCategory.DRINKS_SNACKS),

        // 打车 / 交通 / 票务
        "com.sdu.didi.psnger" to CompanionAppProfile("滴滴出行", ExpenseCategory.TRANSIT),
        "com.autonavi.minimap" to CompanionAppProfile("高德打车", ExpenseCategory.TRANSIT),
        "cn.caocaokeji.user" to CompanionAppProfile("曹操出行", ExpenseCategory.TRANSIT),
        "com.t3go.passenger" to CompanionAppProfile("T3出行", ExpenseCategory.TRANSIT),
        "com.jingyao.easybike" to CompanionAppProfile("哈啰出行", ExpenseCategory.TRANSIT),
        "com.MobileTicket" to CompanionAppProfile("铁路12306", ExpenseCategory.TRANSIT),
        "ctrip.android.view" to CompanionAppProfile("携程旅行", ExpenseCategory.TRANSIT),
        "com.Qunar" to CompanionAppProfile("去哪儿", ExpenseCategory.TRANSIT),
        "com.taobao.trip" to CompanionAppProfile("飞猪旅行", ExpenseCategory.TRANSIT),
        "com.ubercab" to CompanionAppProfile("Uber", ExpenseCategory.TRANSIT),
        "com.dena.automotive.taxibell" to CompanionAppProfile("GO Taxi", ExpenseCategory.TRANSIT),

        // 网购 / 零售
        "com.taobao.taobao" to CompanionAppProfile("淘宝", ExpenseCategory.DAILY_SHOPPING),
        "com.tmall.wireless" to CompanionAppProfile("天猫", ExpenseCategory.DAILY_SHOPPING),
        "com.jingdong.app.mall" to CompanionAppProfile("京东", ExpenseCategory.DAILY_SHOPPING),
        "com.xunmeng.pinduoduo" to CompanionAppProfile("拼多多", ExpenseCategory.DAILY_SHOPPING),
        "com.shizhuang.duapp" to CompanionAppProfile("得物", ExpenseCategory.DAILY_SHOPPING),
        "com.xingin.xhs" to CompanionAppProfile("小红书", ExpenseCategory.DAILY_SHOPPING),
        "com.taobao.idlefish" to CompanionAppProfile("闲鱼", ExpenseCategory.DAILY_SHOPPING),
        "com.amazon.mShop.android.shopping" to CompanionAppProfile("Amazon", ExpenseCategory.DAILY_SHOPPING),

        // 娱乐 / 电影 / 会员
        "com.sankuai.movie" to CompanionAppProfile("猫眼电影", ExpenseCategory.ENTERTAINMENT),
        "com.taobao.movie.android" to CompanionAppProfile("淘票票", ExpenseCategory.ENTERTAINMENT),
        "cn.damai" to CompanionAppProfile("大麦", ExpenseCategory.ENTERTAINMENT),
        "tv.danmaku.bili" to CompanionAppProfile("哔哩哔哩", ExpenseCategory.ENTERTAINMENT),
        "tv.danmaku.bilibilihd" to CompanionAppProfile("哔哩哔哩", ExpenseCategory.ENTERTAINMENT),
        "com.netease.cloudmusic" to CompanionAppProfile("网易云音乐", ExpenseCategory.ENTERTAINMENT),
        "com.tencent.qqmusic" to CompanionAppProfile("QQ音乐", ExpenseCategory.ENTERTAINMENT)
    )

    // Early-stage order/payment/fulfillment keywords fired RIGHT AFTER a real purchase
    private val earlyOrderSignalKeywords = listOf(
        "支付成功", "付款成功", "已付款", "下单成功", "已下单", "提交订单", "订单已确认", "订单确认",
        "商家已接单", "已接单", "接单成功", "等待商家接单", "等待接单", "正在备餐", "备餐中", "备餐", "骑手正在赶往商家",
        "正在制作", "制作中", "取餐码", "取茶码", "待取餐", "待取茶", "排号", "出餐",
        "预约成功", "出票成功", "购票成功", "订票成功", "待发货", "打包中", "分拣中",
        "司机已接单", "已叫车", "等待接驾", "正在派单", "派单中", "已应答", "正在前往上车点",
        "核销成功", "购买成功", "开通成功", "充值成功",
        "注文が確定", "注文を受け付け", "調理中", "order confirmed", "preparing your order"
    )

    // Strong payment-confirmation words that override soft promo words if both appear (e.g. "下单成功，赠券")
    private val strongConfirmationKeywords = listOf(
        "支付成功", "付款成功", "已付款", "下单成功", "已下单", "商家已接单", "购票成功", "出票成功"
    )

    // Late-stage milestones that happen 20-60 minutes AFTER paying -> MUST NOT hijack a newer payment!
    private val lateDeliveryOnlyKeywords = listOf(
        "已送达", "已到店", "即将送达", "已签收", "已取货", "已取餐", "已完成", "骑手已取货",
        "评价", "好评", "打赏", "确认收货", "已下车", "行程结束", "到达目的地"
    )

    // Marketing / navigation / non-order noise
    private val noiseKeywords = listOf(
        "红包", "优惠券", "神券", "满减", "秒杀", "特价", "领券", "抽奖", "签到", "免费领",
        "开会员", "膨胀", "限时", "精选", "推荐", "直播", "种草", "关注了你", "赞了你", "回复了你",
        "正在导航", "前方", "限速", "路况", "语音播报", "后台定位", "预计拥堵", "已为您规划"
    )

    private val bracketShopPatterns = listOf(
        Regex("""【([^】]{2,20})】"""),
        Regex("""「([^」]{2,20})」"""),
        Regex("""您在\s*([^，,。.\s的]{2,18}?)\s*(?:的订单|下单|购买)""")
    )

    private val genericShopNoise = setOf(
        "美团", "美团外卖", "饿了么", "饿了么外卖", "淘宝", "天猫", "京东", "拼多多",
        "滴滴", "滴滴出行", "高德", "高德打车", "订单通知", "温馨提示", "系统通知", "取餐提醒", "外卖提醒"
    )

    private val explicitCnyRegex = Regex(
        """(?:(?:CN¥|RMB|￥|¥)\s*([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?))|(?:([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)\s*(?:元|人民币|CNY))""",
        RegexOption.IGNORE_CASE
    )
    private val explicitJpyRegex = Regex(
        """([0-9]{1,3}(?:,[0-9]{3})+|[0-9]+(?:\.[0-9]{1,2})?)\s*(?:円|日元|JPY)""",
        RegexOption.IGNORE_CASE
    )

    fun isKnownCompanionPackage(packageName: String): Boolean =
        packageName in knownCompanionApps

    fun match(
        packageName: String,
        title: String?,
        body: String?,
        subText: String? = null
    ): CompanionOrderContext? {
        val profile = knownCompanionApps[packageName] ?: return null
        val combined = listOfNotNull(title?.trim(), body?.trim(), subText?.trim())
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString(" ")
            .trim()
        if (combined.isEmpty()) return null

        val hasStrongConfirm = strongConfirmationKeywords.any { combined.contains(it, ignoreCase = true) }
        val hasEarlyOrderSignal = earlyOrderSignalKeywords.any { combined.contains(it, ignoreCase = true) }

        if (!hasEarlyOrderSignal) return null

        // Reject spam/navigation noise unless strong explicit payment/order confirmation is present
        if (!hasStrongConfirm && noiseKeywords.any { combined.contains(it, ignoreCase = true) }) {
            return null
        }

        // Extra guard: if a message mentions late delivery without strong confirmation, skip
        if (!hasStrongConfirm &&
            lateDeliveryOnlyKeywords.any { combined.contains(it, ignoreCase = true) } &&
            !combined.contains("备餐") &&
            !combined.contains("接单") &&
            !combined.contains("制作中")
        ) {
            return null
        }

        val refinedAppLabel = when {
            packageName == "com.sankuai.meituan" &&
                listOf("外卖", "备餐", "骑手", "出餐", "取餐", "商家已接单").any { combined.contains(it) } ->
                "美团外卖"
            else -> profile.appLabel
        }

        val shopName = extractShopName(combined)
        val merchant = if (shopName != null && !shopName.equals(refinedAppLabel, ignoreCase = true)) {
            "$refinedAppLabel · $shopName".take(26)
        } else {
            refinedAppLabel
        }

        // Refine category using extracted merchant (e.g., Meituan ordering Luckin/Chagee -> DRINKS_SNACKS)
        val inferred = QuickEntryParser.inferCategory("$merchant $combined", PaymentChannel.WECHAT_PAY)
        val finalCategory = if (inferred != ExpenseCategory.OTHER) inferred else profile.defaultCategory

        val (currency, amountMinor) = extractOptionalAmount(combined)

        return CompanionOrderContext(
            packageName = packageName,
            appLabel = refinedAppLabel,
            merchant = merchant,
            category = finalCategory,
            currency = currency,
            amountMinor = amountMinor,
            rawPreview = combined.take(180)
        )
    }

    private fun extractShopName(text: String): String? {
        for (regex in bracketShopPatterns) {
            val candidate = regex.find(text)?.groupValues?.getOrNull(1)?.trim() ?: continue
            if (candidate.length in 2..18 &&
                candidate !in genericShopNoise &&
                !noiseKeywords.any { candidate.contains(it) } &&
                !candidate.all { it.isDigit() }
            ) {
                return candidate
            }
        }
        return null
    }

    private fun extractOptionalAmount(text: String): Pair<CurrencyCode?, Long?> {
        val jpy = explicitJpyRegex.find(text)?.groupValues?.get(1)?.replace(",", "")?.toBigDecimalOrNull()
        if (jpy != null && jpy > BigDecimal.ZERO && jpy <= BigDecimal("500000")) {
            return CurrencyCode.JPY to CurrencyConverter.majorToMinor(jpy, CurrencyCode.JPY)
        }
        val cnyMatch = explicitCnyRegex.find(text)
        if (cnyMatch != null) {
            val raw = (cnyMatch.groupValues[1].ifEmpty { cnyMatch.groupValues[2] }).replace(",", "")
            val cny = raw.toBigDecimalOrNull()
            if (cny != null && cny > BigDecimal.ZERO && cny <= BigDecimal("500000")) {
                return CurrencyCode.CNY to CurrencyConverter.majorToMinor(cny, CurrencyCode.CNY)
            }
        }
        return null to null
    }
}
