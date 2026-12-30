package com.lazyledger.app.data.model

import androidx.compose.ui.graphics.Color
import com.lazyledger.app.ui.theme.ClayBrown
import com.lazyledger.app.ui.theme.HoneyAccent
import com.lazyledger.app.ui.theme.IndigoAccent
import com.lazyledger.app.ui.theme.MatchaPrimary
import com.lazyledger.app.ui.theme.MatchaSoft
import com.lazyledger.app.ui.theme.PersimmonAccent
import com.lazyledger.app.ui.theme.PlumMuted

enum class ExpenseCategory(
    val label: String,
    val jpSubtitle: String,
    val accentColor: Color
) {
    DINING_CONVENIENCE("餐饮便利店", "食費・コンビニ", MatchaPrimary),
    DRINKS_SNACKS("饮品零食", "カフェ・おやつ", PersimmonAccent),
    TRANSIT("交通通勤", "交通費", IndigoAccent),
    DAILY_SHOPPING("日用购物", "日用品", HoneyAccent),
    ENTERTAINMENT("娱乐订阅", "趣味・サブスク", PlumMuted),
    TRANSFER_REDPACKET("转账红包", "送金・お年玉", ClayBrown),
    INCOME_REFUND("收款回款", "受取・割勘・返金", MatchaSoft),
    OTHER("其他", "その他", ClayBrown)
}
