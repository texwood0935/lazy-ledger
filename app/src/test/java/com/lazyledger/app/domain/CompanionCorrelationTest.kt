package com.lazyledger.app.domain

import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class CompanionCorrelationTest {

    @Test
    fun meituanLiveIslandPreparing_matchesTakeoutDining() {
        val ctx = CompanionAppNotificationMatcher.match(
            packageName = "com.sankuai.meituan",
            title = "美团外卖",
            body = "商家已接单 · 备餐中 预计12:16送达"
        )
        assertNotNull(ctx)
        assertEquals("美团外卖", ctx!!.merchant)
        assertEquals(ExpenseCategory.DINING_CONVENIENCE, ctx.category)
        assertNull(ctx.amountMinor)
    }

    @Test
    fun meituanWithBracketShopName_extractsShopAndRefinesDrinkCategory() {
        val ctx = CompanionAppNotificationMatcher.match(
            packageName = "com.sankuai.meituan.takeoutnew",
            title = "【霸王茶姬】商家已接单",
            body = "正在制作中，支付成功24.30元"
        )
        assertNotNull(ctx)
        assertEquals("美团外卖 · 霸王茶姬", ctx!!.merchant)
        assertEquals(ExpenseCategory.DRINKS_SNACKS, ctx.category)
        assertEquals(CurrencyCode.CNY, ctx.currency)
        assertEquals(2430L, ctx.amountMinor)
    }

    @Test
    fun meituanLateDeliveryArrived_isRejectedSoItNeverHijacksNewPayment() {
        val ctx = CompanionAppNotificationMatcher.match(
            packageName = "com.sankuai.meituan",
            title = "美团外卖",
            body = "已到店 12:16，骑手已送达，请及时取餐"
        )
        assertNull(ctx)
    }

    @Test
    fun meituanPromoCouponSpam_isRejected() {
        val ctx = CompanionAppNotificationMatcher.match(
            packageName = "com.sankuai.meituan",
            title = "神券膨胀",
            body = "限时抢20元外卖大红包，快来下单领券！"
        )
        assertNull(ctx)
    }

    @Test
    fun amapNavigation_isRejected_whileAmapRideAccepted_isMatched() {
        val nav = CompanionAppNotificationMatcher.match(
            packageName = "com.autonavi.minimap",
            title = "高德地图",
            body = "正在导航前往科技园，前方500米右转"
        )
        assertNull(nav)

        val ride = CompanionAppNotificationMatcher.match(
            packageName = "com.autonavi.minimap",
            title = "高德打车",
            body = "司机已接单，正在前往上车点"
        )
        assertNotNull(ride)
        assertEquals("高德打车", ride!!.merchant)
        assertEquals(ExpenseCategory.TRANSIT, ride.category)
    }

    @Test
    fun luckinCoffeeAndJdOrders_matchRightCategories() {
        val luckin = CompanionAppNotificationMatcher.match(
            packageName = "com.lucky.luckyclient",
            title = "瑞幸咖啡",
            body = "订单已确认，正在制作中，取餐码 A042"
        )
        assertNotNull(luckin)
        assertEquals("瑞幸咖啡", luckin!!.merchant)
        assertEquals(ExpenseCategory.DRINKS_SNACKS, luckin.category)

        val jd = CompanionAppNotificationMatcher.match(
            packageName = "com.jingdong.app.mall",
            title = "京东订单",
            body = "您的订单已支付成功，等待发货"
        )
        assertNotNull(jd)
        assertEquals("京东", jd!!.merchant)
        assertEquals(ExpenseCategory.DAILY_SHOPPING, jd.category)
    }
}
