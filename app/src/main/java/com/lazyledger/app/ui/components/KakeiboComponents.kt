package com.lazyledger.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Coffee
import androidx.compose.material.icons.rounded.DirectionsTransit
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PieChartOutline
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lazyledger.app.data.model.CurrencyCode
import com.lazyledger.app.data.model.ExpenseCategory
import com.lazyledger.app.data.model.PaymentChannel
import com.lazyledger.app.ui.theme.CardWhite
import com.lazyledger.app.ui.theme.InkPrimary
import com.lazyledger.app.ui.theme.InkSecondary
import com.lazyledger.app.ui.theme.MatchaContainer
import com.lazyledger.app.ui.theme.MatchaPrimary
import com.lazyledger.app.ui.theme.PersimmonAccent
import com.lazyledger.app.ui.theme.WarmBorder
import com.lazyledger.app.ui.theme.WashiSurfaceVariant

enum class BottomTab(
    val label: String,
    val icon: ImageVector
) {
    OVERVIEW("总览", Icons.Rounded.PieChartOutline),
    CAPTURE("抓单", Icons.Rounded.NotificationsActive),
    LEDGER("明细", Icons.AutoMirrored.Rounded.ReceiptLong),
    AI_ADVISOR("AI顾问", Icons.Rounded.AutoAwesome)
}

fun ExpenseCategory.iconVector(): ImageVector = when (this) {
    ExpenseCategory.DINING_CONVENIENCE -> Icons.Rounded.Restaurant
    ExpenseCategory.DRINKS_SNACKS -> Icons.Rounded.Coffee
    ExpenseCategory.TRANSIT -> Icons.Rounded.DirectionsTransit
    ExpenseCategory.DAILY_SHOPPING -> Icons.Rounded.ShoppingBag
    ExpenseCategory.ENTERTAINMENT -> Icons.Rounded.Movie
    ExpenseCategory.TRANSFER_REDPACKET -> Icons.Rounded.CardGiftcard
    ExpenseCategory.INCOME_REFUND -> Icons.Rounded.Savings
    ExpenseCategory.OTHER -> Icons.Rounded.MoreHoriz
}

@Composable
fun KakeiboCard(
    modifier: Modifier = Modifier,
    containerColor: Color = CardWhite,
    borderColor: Color = WarmBorder,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            content = content
        )
    }
}

@Composable
fun CategoryAvatar(
    category: ExpenseCategory,
    sizeDp: Int = 40
) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(category.accentColor.copy(alpha = 0.13f)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = category.iconVector(),
            contentDescription = category.label,
            tint = category.accentColor,
            modifier = Modifier.size((sizeDp * 0.52f).dp)
        )
    }
}

@Composable
fun ChannelTag(
    channel: PaymentChannel,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(channel.accentColor.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = channel.label,
            style = MaterialTheme.typography.labelMedium,
            color = channel.accentColor,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
fun SimulatedBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(WashiSurfaceVariant)
            .border(1.dp, WarmBorder, RoundedCornerShape(999.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = "模拟",
            style = MaterialTheme.typography.labelMedium,
            color = InkSecondary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun IncomeBadge(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(MatchaContainer)
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = "收款",
            style = MaterialTheme.typography.labelMedium,
            color = MatchaPrimary,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
fun CurrencyTogglePill(
    selected: CurrencyCode,
    onSelect: (CurrencyCode) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(WashiSurfaceVariant)
            .border(1.dp, WarmBorder, RoundedCornerShape(999.dp))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CurrencyCode.entries.forEach { code ->
            val active = code == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (active) MatchaPrimary else Color.Transparent)
                    .clickable { onSelect(code) }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = code.code,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) Color.White else InkSecondary,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
fun FloatingCapsuleBottomBar(
    currentTab: BottomTab,
    duplicateBadgeCount: Int,
    onSelectTab: (BottomTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .shadow(
                elevation = 10.dp,
                shape = RoundedCornerShape(999.dp),
                ambientColor = Color(0x1F2D2A26),
                spotColor = Color(0x1F2D2A26)
            ),
        shape = RoundedCornerShape(999.dp),
        color = CardWhite.copy(alpha = 0.96f),
        border = BorderStroke(1.dp, WarmBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BottomTab.entries.forEach { tab ->
                val selected = tab == currentTab
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (selected) MatchaContainer else Color.Transparent)
                        .clickable { onSelectTab(tab) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) MatchaPrimary else InkSecondary,
                                modifier = Modifier.size(21.dp)
                            )
                            if (tab == BottomTab.CAPTURE && duplicateBadgeCount > 0) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(PersimmonAccent)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = tab.label,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) MatchaPrimary else InkSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = InkPrimary
            )
            if (subtitle != null) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = InkSecondary
                )
            }
        }
        if (trailing != null) {
            Spacer(modifier = Modifier.width(8.dp))
            trailing()
        }
    }
}
