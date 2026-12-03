package com.missax.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.missax.R
import com.missax.core.Prefs

/** Couleurs reprises de MISSA TV 360 PLUS (cahier des charges, section 1). */
object XColors {
    /** missaYellowPrimary : sélection, boutons principaux. */
    val Accent = Color(0xFFF5BB00)
    val OnAccent = Color(0xFF111111)
    /** missaGreenNavigation : anneau de focus TV (3 dp, un seul style partout). */
    val Focus = Color(0xFF2FD37A)
    /** missaRedLive : badges « EN DIRECT ». */
    val Live = Color(0xFFE53935)

    val Background get() = if (Prefs.amoled) Color.Black else Color(0xFF0B0B0F)
    val Surface get() = if (Prefs.amoled) Color(0xFF0C0C0C) else Color(0xFF17171D)
    val SurfaceHigh get() = if (Prefs.amoled) Color(0xFF181818) else Color(0xFF24242C)
    val Text = Color(0xFFF2F2F5)
    val TextDim = Color(0xFF9C9CA8)
    val Shimmer = Color(0xFF2A2A33)
}

val GoogleSans = FontFamily(
    Font(R.font.google_sans_regular, FontWeight.Normal),
    Font(R.font.google_sans_medium, FontWeight.Medium),
    Font(R.font.google_sans_medium, FontWeight.SemiBold),
    Font(R.font.google_sans_bold, FontWeight.Bold),
    Font(R.font.google_sans_black, FontWeight.Black),
)

@Composable
fun XTheme(content: @Composable () -> Unit) {
    val base = Typography()
    fun TextStyle.g() = copy(fontFamily = GoogleSans)
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = XColors.Accent,
            onPrimary = XColors.OnAccent,
            background = XColors.Background,
            onBackground = XColors.Text,
            surface = XColors.Surface,
            onSurface = XColors.Text,
            surfaceVariant = XColors.SurfaceHigh,
            onSurfaceVariant = XColors.TextDim,
            error = XColors.Live,
        ),
        typography = Typography(
            displayLarge = base.displayLarge.g(), displayMedium = base.displayMedium.g(), displaySmall = base.displaySmall.g(),
            headlineLarge = base.headlineLarge.g(), headlineMedium = base.headlineMedium.g(), headlineSmall = base.headlineSmall.g(),
            titleLarge = base.titleLarge.g(), titleMedium = base.titleMedium.g(), titleSmall = base.titleSmall.g(),
            bodyLarge = base.bodyLarge.g(), bodyMedium = base.bodyMedium.g(), bodySmall = base.bodySmall.g(),
            labelLarge = base.labelLarge.g(), labelMedium = base.labelMedium.g(), labelSmall = base.labelSmall.g(),
        ),
        content = content,
    )
}
