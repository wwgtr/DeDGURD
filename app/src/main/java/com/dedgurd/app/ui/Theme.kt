package com.dedgurd.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF070B10)
val Surface1 = Color(0xFF0F151D)
val Surface2 = Color(0xFF151D28)
val Line = Color(0xFF1F2A37)
val Mint = Color(0xFF2EF2A6)
val Cyan = Color(0xFF4CC9F0)
val Danger = Color(0xFFFF4D6D)
val Warn = Color(0xFFFFB020)
val Violet = Color(0xFFA78BFA)
val TextHi = Color(0xFFE8EEF5)
val TextLo = Color(0xFF8A97A8)

private val scheme = darkColorScheme(
    primary = Mint, onPrimary = Color(0xFF00241A),
    secondary = Cyan, onSecondary = Color(0xFF001B26),
    tertiary = Violet,
    background = Bg, onBackground = TextHi,
    surface = Surface1, onSurface = TextHi,
    surfaceVariant = Surface2, onSurfaceVariant = TextLo,
    surfaceContainer = Surface1, surfaceContainerHigh = Surface2, surfaceContainerLow = Surface1,
    surfaceContainerHighest = Surface2,
    outline = Line, outlineVariant = Line,
    error = Danger
)

private val typo = Typography(
    titleLarge = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 15.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    bodySmall = TextStyle(fontSize = 12.5.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
    labelSmall = TextStyle(fontSize = 11.sp)
)

@Composable
fun DeDTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typo) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { content() }
    }
}
