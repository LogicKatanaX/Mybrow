package com.mybrow.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Custom Deep Abyss & Electric Cyan palette specified for Mybrow browser chrome.
 */
object MybrowPalette {
    val DeepAbyss = Color(0xFF040A2E)       // Window & Frame: title bar, inactive tab strip, outer border
    val MidnightTrench = Color(0xFF0D1B4C)  // Surface / Toolbar: active tab background, URL bar, bookmarks bar
    val ElectricCyan = Color(0xFF23AFD3)    // Primary Accent: active tab indicator, loading bar, focus rings
    val NeonTentacle = Color(0xFFE482D9)    // Secondary Accent: notification badges, VPN/extension highlights
    val SeafoamMist = Color(0xFFE6EFFF)     // Primary Text: active tab titles, typed URLs, primary icons
    val PelagicSlate = Color(0xFF7C9FC5)    // Muted Text: inactive tab titles, placeholders, secondary icons
    val FrameBorder = Color(0xFF1A2D6B)     // Crisp hairline divider/border inside Deep Abyss chrome
}

private val MybrowColorScheme = darkColorScheme(
    primary = MybrowPalette.ElectricCyan,
    onPrimary = MybrowPalette.DeepAbyss,
    primaryContainer = MybrowPalette.MidnightTrench,
    onPrimaryContainer = MybrowPalette.SeafoamMist,
    secondary = MybrowPalette.NeonTentacle,
    onSecondary = MybrowPalette.DeepAbyss,
    secondaryContainer = Color(0xFF3A1C54),
    onSecondaryContainer = MybrowPalette.SeafoamMist,
    tertiary = MybrowPalette.NeonTentacle,
    onTertiary = MybrowPalette.DeepAbyss,
    background = MybrowPalette.DeepAbyss,
    onBackground = MybrowPalette.SeafoamMist,
    surface = MybrowPalette.MidnightTrench,
    onSurface = MybrowPalette.SeafoamMist,
    surfaceVariant = MybrowPalette.MidnightTrench,
    onSurfaceVariant = MybrowPalette.PelagicSlate,
    surfaceContainerLowest = MybrowPalette.DeepAbyss,
    surfaceContainerLow = Color(0xFF07113A),
    surfaceContainer = MybrowPalette.MidnightTrench,
    surfaceContainerHigh = Color(0xFF12235E),
    surfaceContainerHighest = Color(0xFF182C70),
    outline = MybrowPalette.FrameBorder,
    outlineVariant = Color(0xFF132258),
    error = Color(0xFFFF6B8B),
    onError = MybrowPalette.DeepAbyss
)

@Composable
fun MybrowTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MybrowColorScheme,
        content = content
    )
}
