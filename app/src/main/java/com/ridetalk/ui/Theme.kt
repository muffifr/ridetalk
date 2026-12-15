package com.ridetalk.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Status colours that read the same in every theme: green ready, amber working, red needs you. */
@Immutable
data class StatusColors(val ready: Color, val onReady: Color, val busy: Color, val onBusy: Color, val attention: Color, val onAttention: Color, val tick: Color)

private val LightStatus = StatusColors(
    ready = Color(0xFFD3F5DC), onReady = Color(0xFF0B3D1C),
    busy = Color(0xFFFFE8B8), onBusy = Color(0xFF4A3300),
    attention = Color(0xFFFFDAD4), onAttention = Color(0xFF5C0F05),
    tick = Color(0xFF1E8E3E),
)
private val DarkStatus = StatusColors(
    ready = Color(0xFF1F4D2D), onReady = Color(0xFFC9F2D4),
    busy = Color(0xFF594100), onBusy = Color(0xFFFFE8B8),
    attention = Color(0xFF6E1E12), onAttention = Color(0xFFFFDAD4),
    tick = Color(0xFF81C995),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

// RideTalk's own colours, built around the logo's orange, so the app looks like the same product as its icon.
// (Android's wallpaper-based dynamic colours turned every screen blue, which fought the orange logo.)
private val LightScheme = lightColorScheme(
    primary = Color(0xFFB13E0B), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBCC), onPrimaryContainer = Color(0xFF3A0B00),
    secondary = Color(0xFF77574C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDBCF), onSecondaryContainer = Color(0xFF2C160D),
    background = Color(0xFFFFF8F5), onBackground = Color(0xFF231917),
    surface = Color(0xFFFFF8F5), onSurface = Color(0xFF231917),
    surfaceVariant = Color(0xFFF5DED6), onSurfaceVariant = Color(0xFF53433E),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFFF1EC),
    surfaceContainer = Color(0xFFFCEAE4), surfaceContainerHigh = Color(0xFFF6E4DE),
    surfaceContainerHighest = Color(0xFFF0DFD9),
    outline = Color(0xFF85736D), outlineVariant = Color(0xFFD8C2BB),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFFFB599), onPrimary = Color(0xFF5A1C00),
    primaryContainer = Color(0xFF7F2B00), onPrimaryContainer = Color(0xFFFFDBCC),
    secondary = Color(0xFFE7BDB0), onSecondary = Color(0xFF442A21),
    secondaryContainer = Color(0xFF5D4036), onSecondaryContainer = Color(0xFFFFDBCF),
    background = Color(0xFF1A110E), onBackground = Color(0xFFF1DFD9),
    surface = Color(0xFF1A110E), onSurface = Color(0xFFF1DFD9),
    surfaceVariant = Color(0xFF53433E), onSurfaceVariant = Color(0xFFD8C2BB),
    surfaceContainerLowest = Color(0xFF140C09), surfaceContainerLow = Color(0xFF231915),
    surfaceContainer = Color(0xFF271D19), surfaceContainerHigh = Color(0xFF322823),
    surfaceContainerHighest = Color(0xFF3D322E),
    outline = Color(0xFFA08D86), outlineVariant = Color(0xFF53433E),
)

@Composable
fun RideTalkTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme) {
        CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
            content()
        }
    }
}
