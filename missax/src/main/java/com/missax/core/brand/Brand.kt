package com.missax.core.brand

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import com.missax.R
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

    /**
     * Lanceur : l'appli ne bascule plus jamais d'icône (demande du propriétaire, 1.0.2). Sur
     * Android TV, désactiver l'entrée du lanceur effaçait la vignette de l'écran d'accueil (l'appli
     * semblait désinstallée) et certaines box fermaient l'appli. Au lancement, l'état d'origine
     * est rétabli une fois (icône normale active, icône de Noël désactivée), sans rien toucher
     * s'il est déjà bon.
     */
    fun ensureLauncher(context: Context) {
        runCatching {
            val pm = context.packageManager
            val normal = ComponentName(context, "com.missax.LanceurNormal")
            val noel = ComponentName(context, "com.missax.LanceurNoel")
            fun enabled(c: ComponentName, default: Boolean) = when (pm.getComponentEnabledSetting(c)) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> false
                else -> default
            }
            if (!enabled(normal, true)) {
                pm.setComponentEnabledSetting(normal, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
            }
            if (enabled(noel, false)) {
                pm.setComponentEnabledSetting(noel, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
            }
        }
    }
}
