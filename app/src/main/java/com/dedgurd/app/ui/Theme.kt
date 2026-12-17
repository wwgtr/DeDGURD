package com.dedgurd.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection

val Green = Color(0xFF00E08A)
val RedBlock = Color(0xFFFF4D5E)
val Amber = Color(0xFFFFB547)

private val scheme = darkColorScheme(
    primary = Green, onPrimary = Color(0xFF00210F),
    secondary = Color(0xFF7AD9FF),
    background = Color(0xFF0B0F14), onBackground = Color(0xFFE6EDF3),
    surface = Color(0xFF121821), onSurface = Color(0xFFE6EDF3),
    surfaceVariant = Color(0xFF1A2230), onSurfaceVariant = Color(0xFF9AA7B4),
    surfaceContainer = Color(0xFF121821),
    error = RedBlock
)

@Composable
fun DeDTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) { content() }
    }
}
