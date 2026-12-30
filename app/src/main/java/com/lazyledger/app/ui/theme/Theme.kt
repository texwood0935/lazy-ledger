package com.lazyledger.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val KakeiboLightColorScheme = lightColorScheme(
    primary = MatchaPrimary,
    onPrimary = Color.White,
    primaryContainer = MatchaContainer,
    onPrimaryContainer = MatchaPrimary,
    secondary = PersimmonAccent,
    onSecondary = Color.White,
    secondaryContainer = PersimmonContainer,
    onSecondaryContainer = PersimmonAccent,
    tertiary = IndigoAccent,
    onTertiary = Color.White,
    tertiaryContainer = IndigoContainer,
    onTertiaryContainer = IndigoAccent,
    background = WashiBackground,
    onBackground = InkPrimary,
    surface = CardWhite,
    onSurface = InkPrimary,
    surfaceVariant = WashiSurfaceVariant,
    onSurfaceVariant = InkSecondary,
    outline = WarmBorder,
    outlineVariant = SubtleDivider
)

@Composable
fun LazyLedgerTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = KakeiboLightColorScheme,
        typography = KakeiboTypography,
        content = content
    )
}
