package com.missax.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.missax.R
import com.missax.core.Prefs

/**
 * Couleur du thème (section 17) : six choix, enregistrés par profil, appliqués tout de suite.
 * [on] est la couleur du texte posé sur l'accent.
 */
enum class AccentColor(val key: String, val label: Int, val color: Color, val on: Color) {
    YELLOW("yellow", R.string.accent_yellow, Color(0xFFFACC15), Color(0xFF0B0F17)),
    RED("red", R.string.accent_red, Color(0xFFEF4444), Color.White),
    GREEN("green", R.string.accent_green, Color(0xFF22C55E), Color(0xFF0B0F17)),
    BLUE("blue", R.string.accent_blue, Color(0xFF3B82F6), Color.White),
    PURPLE("purple", R.string.accent_purple, Color(0xFFA855F7), Color.White),
    ORANGE("orange", R.string.accent_orange, Color(0xFFF97316), Color(0xFF0B0F17));

    /** « #RRGGBB » (page web de saisie depuis le téléphone). */
    fun hex(c: Color = color) = "#%06X".format(c.toArgb() and 0xFFFFFF)

    companion object {
        /** Choix du profil en cours. Lu pendant la composition : un changement redessine tout. */
        val current: AccentColor
            get() {
                tick
                val id = com.missax.core.Profiles.current.id
                return cache.getOrPut(id) { entries.firstOrNull { it.key == Prefs.getString("accent_$id") } ?: YELLOW }
            }

        fun set(value: AccentColor) {
            val id = com.missax.core.Profiles.current.id
            Prefs.putString("accent_$id", value.key)
            cache[id] = value
            tick++
        }

        private val cache = HashMap<Int, AccentColor>()
        private var tick by mutableIntStateOf(0)
    }
}

/**
 * Jetons de couleur de la consigne « pastilles » (docs/MISSA_X_TV_DESIGN_PASTILLES.md, section 9).
 * La couleur d'accent n'est utilisée que pour l'état actif et l'action principale ; c'est la
 * seule variable d'accent de l'appli (aucune autre couleur de thème écrite en dur).
 */
object XColors {
    /** Accent : onglet actif (soulignement), action principale, liseré de sélection, progression. */
    val Accent: Color get() = AccentColor.current.color
    val OnAccent: Color get() = AccentColor.current.on
    /** Le « X » du logo : ne suit pas la couleur du thème. */
    val Logo = Color(0xFFFACC15)
    /** Focus TV : contour fin blanc à 80 % (+ agrandissement 1,05), visible de loin, partout. */
    val Focus = Color(0xCCFFFFFF)
    /** Badge « EN DIRECT » : rouge ; rouge foncé si l'accent est déjà rouge, pour rester distinct. */
    val Live: Color get() = if (AccentColor.current == AccentColor.RED) Color(0xFF991B1B) else Color(0xFFE53935)
    /** Messages d'erreur. */
    val Error = Color(0xFFF87171)
    /** Éléments positifs (en direct, succès) : turquoise si l'accent est vert. */
    val Positive: Color get() = if (AccentColor.current == AccentColor.GREEN) Color(0xFF2DD4BF) else Color(0xFF22C55E)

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
            error = XColors.Error,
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
