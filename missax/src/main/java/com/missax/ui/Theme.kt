package com.missax.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object XColors {
    val Background = Color(0xFF0A0A0D)
    val Surface = Color(0xFF16161C)
    val SurfaceHigh = Color(0xFF22222A)
    val Accent = Color(0xFFE10600) // rouge course
    val Text = Color(0xFFF2F2F5)
    val TextDim = Color(0xFF9C9CA8)
}

@Composable
fun XTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = XColors.Accent,
            onPrimary = Color.White,
            background = XColors.Background,
            onBackground = XColors.Text,
            surface = XColors.Surface,
            onSurface = XColors.Text,
            surfaceVariant = XColors.SurfaceHigh,
            onSurfaceVariant = XColors.TextDim,
        ),
        content = content,
    )
}
