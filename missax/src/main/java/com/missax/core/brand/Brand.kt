package com.missax.core.brand

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import com.missax.R
import com.missax.core.Prefs
import java.util.Calendar

/**
 * Logos et icône de l'appli (sections 16 et 21). Tous les écrans passent par [logo] :
 * aucun nom de fichier de logo ailleurs.
 */
object Brand {
    private const val XMAS_ICON = "brand_xmas_icon"

    /** Du 1er au 31 décembre (date locale). */
    fun isDecember(): Boolean = Calendar.getInstance().get(Calendar.MONTH) == Calendar.DECEMBER

    /** Logo « MX TV » détouré : bonnet de Père Noël en décembre. */
    @DrawableRes fun logo(): Int = if (isDecember()) R.drawable.logo_mx_noel else R.drawable.logo_mx

    /** Logo complet « MISSA X TV » (À propos, écran de blocage, Mon abonnement). */
    @DrawableRes val fullLogo: Int = R.drawable.logo_missax_complet

    /** Réglage « Icône de Noël en décembre » (activé par défaut). */
    var xmasIcon: Boolean
        get() = Prefs.getBoolean(XMAS_ICON, true)
        set(value) { Prefs.putBoolean(XMAS_ICON, value) }

    /**
     * Icône et bannière du lanceur : deux `activity-alias`, un seul activé. Appelé quand
     * l'appli passe en arrière-plan ; ne touche au système que si la période a changé
     * (au plus deux bascules par an : 1er décembre et 1er janvier).
     */
    fun syncLauncher(context: Context) {
        val pm = context.packageManager
        val normal = ComponentName(context, "com.missax.LanceurNormal")
        val noel = ComponentName(context, "com.missax.LanceurNoel")
        val wantNoel = xmasIcon && isDecember()
        fun enabled(c: ComponentName, default: Boolean) = when (pm.getComponentEnabledSetting(c)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
            else -> default
        }
        if (enabled(noel, false) == wantNoel && enabled(normal, true) == !wantNoel) return
        runCatching {
            // Activer d'abord le nouveau : il y a toujours une icône dans le lanceur.
            val (on, off) = if (wantNoel) noel to normal else normal to noel
            pm.setComponentEnabledSetting(on, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            pm.setComponentEnabledSetting(off, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
