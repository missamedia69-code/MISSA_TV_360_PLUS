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

/**
 * Jetons de couleur de la consigne « pastilles » (docs/MISSA_X_TV_DESIGN_PASTILLES.md, section 9).
 * La couleur d'accent n'est utilisée que pour l'état actif et l'action principale.
 */
object XColors {
    /** Accent : onglet actif (soulignement), action principale, liseré de sélection, progression. */
    val Accent = Color(0xFFFACC15)
    val OnAccent = Color(0xFF0B0F17)
    /** Focus TV : contour fin blanc à 80 % (+ agrandissement 1,05), visible de loin, partout. */
    val Focus = Color(0xCCFFFFFF)
    /** Badge « EN DIRECT ». */
    val Live = Color(0xFFE53935)
    /** Éléments positifs (en direct, succès). */
    val Positive = Color(0xFF22C55E)

    val Background get() = if (Prefs.amoled) Color.Black else Color(0xFF0B0F17)
    val Surface get() = if (Prefs.amoled) Color(0xFF0B0F17) else Color(0xFF111827)
    val SurfaceHigh get() = if (Prefs.amoled) Color(0xFF161B26) else Color(0xFF1F2937)
    val Text = Color(0xFFF8FAFC)
    val TextDim = Color(0xFF94A3B8)
    val Shimmer = Color(0xFF1F2937)
    /** Filets (séparateur des utilitaires, lignes de liste). */
    val Divider = Color(0x24FFFFFF)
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
