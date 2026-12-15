package com.ridetalk.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Status colours that read the same in every theme: green ready, amber working, red needs you.
 * Each has a soft container (pills, tiles) and a strong tone (dots, icons, the live ring).
 */
@Immutable
data class StatusColors(
    val ready: Color, val onReady: Color,
    val busy: Color, val onBusy: Color,
    val attention: Color, val onAttention: Color,
    val tick: Color,
    val readyStrong: Color, val busyStrong: Color, val attentionStrong: Color,
)

private val LightStatus = StatusColors(
    ready = Color(0xFFDDF5E3), onReady = Color(0xFF0B3D1C),
    busy = Color(0xFFFFEFC7), onBusy = Color(0xFF4A3300),
    attention = Color(0xFFFFE1DC), onAttention = Color(0xFF6A1205),
    tick = Color(0xFF1E8E3E),
    readyStrong = Color(0xFF1E8E3E), busyStrong = Color(0xFFB7791F), attentionStrong = Color(0xFFC62828),
)
private val DarkStatus = StatusColors(
    ready = Color(0xFF16351F), onReady = Color(0xFFB8F0C8),
    busy = Color(0xFF3A2C08), onBusy = Color(0xFFFFE2A0),
    attention = Color(0xFF4A1610), onAttention = Color(0xFFFFC9BF),
    tick = Color(0xFF6FD08C),
    readyStrong = Color(0xFF4CC46F), busyStrong = Color(0xFFF2B84B), attentionStrong = Color(0xFFFF6B5A),
)

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

// RideTalk's own colours: the logo's lime as the one accent, on calm neutral surfaces, the way
// rider apps like Cardo Connect and Sena keep the brand colour for the actions that matter.
// Lime is too light for text on white, so light mode uses a deep lime-green for text and icons
// and keeps the bright lime for filled shapes with dark ink on them.
val BrandLime = Color(0xFFA6E22E)
val BrandInk = Color(0xFF121412)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF3F6212), onPrimary = Color.White,
    primaryContainer = BrandLime, onPrimaryContainer = BrandInk,
    secondary = Color(0xFF5B5F66), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE6E8EC), onSecondaryContainer = Color(0xFF1B1D21),
    tertiary = Color(0xFF1E8E3E), onTertiary = Color.White,
    background = Color(0xFFF4F5F7), onBackground = Color(0xFF15171A),
    surface = Color(0xFFF4F5F7), onSurface = Color(0xFF15171A),
    surfaceVariant = Color(0xFFE4E6EA), onSurfaceVariant = Color(0xFF5A5F67),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFFAFAFB),
    surfaceContainer = Color.White, surfaceContainerHigh = Color(0xFFECEEF1),
    surfaceContainerHighest = Color(0xFFE4E6EA),
    outline = Color(0xFF8A8F98), outlineVariant = Color(0xFFDADDE2),
    error = Color(0xFFC62828), onError = Color.White,
)

private val DarkScheme = darkColorScheme(
    primary = BrandLime, onPrimary = BrandInk,
    primaryContainer = Color(0xFF2B3A10), onPrimaryContainer = Color(0xFFD6F2A3),
    secondary = Color(0xFFB9BDC5), onSecondary = Color(0xFF1E2024),
    secondaryContainer = Color(0xFF2C2F34), onSecondaryContainer = Color(0xFFE2E4E8),
    tertiary = Color(0xFF4CC46F), onTertiary = Color(0xFF00210B),
    background = Color(0xFF0E0F11), onBackground = Color(0xFFE9EAED),
    surface = Color(0xFF0E0F11), onSurface = Color(0xFFE9EAED),
    surfaceVariant = Color(0xFF2A2D32), onSurfaceVariant = Color(0xFFA9AEB7),
    surfaceContainerLowest = Color(0xFF0A0B0C), surfaceContainerLow = Color(0xFF15161A),
    surfaceContainer = Color(0xFF1A1C20), surfaceContainerHigh = Color(0xFF23262B),
    surfaceContainerHighest = Color(0xFF2C2F35),
    outline = Color(0xFF6E737C), outlineVariant = Color(0xFF33363C),
    error = Color(0xFFFF6B5A), onError = Color(0xFF3A0700),
)

private val Base = Typography()

/** Bolder, larger headings so the status reads at a glance (Android for Cars asks for big, high-contrast text). */
private val RideType = Base.copy(
    displaySmall = Base.displaySmall.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineMedium = Base.headlineMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
    headlineSmall = Base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = Base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    titleSmall = Base.titleSmall.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = Base.labelLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
)

private val RideShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun RideTalkTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, typography = RideType, shapes = RideShapes) {
        CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
            content()
        }
    }
}
