package com.ridetalk.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.ridetalk.R

/** The bar and page around every screen: the logo, a large title and Settings on Home, a centred title and Back elsewhere. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppFrame(
    title: String,
    isHome: Boolean,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    // Also clear of a camera cutout, which sits at the side when the phone is held sideways.
    val clear = WindowInsets.safeDrawing
    val bar = clear.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)
    Scaffold(
        contentWindowInsets = clear,
        topBar = {
            if (isHome) TopAppBar(
                windowInsets = bar,
                title = { Text(title, style = MaterialTheme.typography.displaySmall, maxLines = 1) },
                navigationIcon = {
                    Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.padding(start = 12.dp, end = 4.dp).size(36.dp))
                },
                actions = {
                    IconButton(onClick = onOpenSettings) { Icon(Icons.Filled.Settings, contentDescription = "Settings") }
                },
            ) else CenterAlignedTopAppBar(
                windowInsets = bar,
                title = { Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Back", modifier = Modifier.size(32.dp))
                    }
                },
            )
        },
        content = content,
    )
}
