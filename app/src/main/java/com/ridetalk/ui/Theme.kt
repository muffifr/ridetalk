package com.ridetalk.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val Orange = Color(0xFFE8590C)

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

@Composable
fun RideTalkTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme(primary = Color(0xFFFFB59A), secondary = Color(0xFFE7BDB0))
        else -> lightColorScheme(primary = Orange, secondary = Color(0xFF77574C))
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalStatusColors provides if (dark) DarkStatus else LightStatus) {
            content()
        }
    }
}
