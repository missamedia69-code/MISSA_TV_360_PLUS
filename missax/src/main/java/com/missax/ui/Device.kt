package com.missax.ui

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.missax.core.Prefs

/**
 * Type d'appareil (demande du propriétaire) : détecté automatiquement, mais l'utilisateur peut le
 * corriger au premier lancement ou dans les Paramètres. Certaines box (S96 & co) déclarent un
 * écran tactile sans « leanback » : elles passaient pour des tablettes.
 */
object Device {
    enum class Kind(val id: String) { PHONE("phone"), TABLET("tablet"), TV("tv") }

    private const val KEY = "device_kind"
    const val ASKED = "device_kind_asked"

    /** Ce que l'appareil annonce de lui-même. */
    fun detected(context: Context): Kind {
        val pm = context.packageManager
        val tv = pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            pm.hasSystemFeature("android.hardware.type.television") ||
            (context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager)?.currentModeType ==
            Configuration.UI_MODE_TYPE_TELEVISION
        return when {
            tv -> Kind.TV
            context.resources.configuration.smallestScreenWidthDp >= 600 -> Kind.TABLET
            else -> Kind.PHONE
        }
    }

    /** Choix de l'utilisateur, sinon l'appareil détecté. */
    fun kind(context: Context): Kind =
        Prefs.getString(KEY)?.let { id -> Kind.entries.firstOrNull { it.id == id } } ?: detected(context)

    fun set(kind: Kind) = Prefs.putString(KEY, kind.id)

    fun isTv(context: Context) = kind(context) == Kind.TV

    /** Mise en page large : TV, tablette choisie, ou écran d'au moins 600 dp (comme avant). */
    @Composable
    fun wide(context: Context): Boolean = when (kind(context)) {
        Kind.TV, Kind.TABLET -> true
        Kind.PHONE -> LocalConfiguration.current.screenWidthDp >= 600
    }
}
