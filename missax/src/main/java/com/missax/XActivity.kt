package com.missax

import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.lagradost.cloudstream3.CommonActivity
import com.missax.core.catalog.Catalog
import com.missax.core.universe.Universes
import com.missax.core.youtube.YouTubeCatalog
import com.missax.core.plugins.Extensions
import com.missax.core.live.LiveTv
import com.missax.ui.XRoot
import com.missax.ui.XWindow
import com.missax.ui.Nav
import com.missax.ui.Screen
import com.missax.core.player.XPlayer

/**
 * La seule activité de MISSA X TV. AppCompatActivity : certaines extensions ouvrent leurs
 * écrans de réglages (Fragment, Material) par-dessus l'activité en cours.
 */
class XActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        // Une activité recréée (langue, rotation) restaure les fenêtres ouvertes par les extensions
        // (ex. DonationDialogFragment de CNCVerse). Leur classe est dans l'extension, pas dans
        // l'appli : sans ce garde-fou, plantage. On les remplace par un fragment vide.
        supportFragmentManager.fragmentFactory = object : androidx.fragment.app.FragmentFactory() {
            override fun instantiate(classLoader: ClassLoader, className: String): androidx.fragment.app.Fragment =
                try {
                    super.instantiate(classLoader, className)
                } catch (e: androidx.fragment.app.Fragment.InstantiationException) {
                    android.util.Log.w("XActivity", "Fragment d'extension non restauré : $className")
                    androidx.fragment.app.Fragment()
                }
        }
        super.onCreate(savedInstanceState)
        com.missax.core.plugins.PluginPopups.install()
        CommonActivity.allowsToast = com.missax.core.plugins.PluginPopups::allowsToast
        com.missax.core.brand.Brand.ensureLauncher(applicationContext)
        CommonActivity.setActivityInstance(this)
        // Fond toujours sombre : icônes claires dans les barres système, quel que soit le thème du téléphone.
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        com.missax.ui.LiveZap.appContext = applicationContext
        // L'accueil ne lit que le catalogue et les univers (caches locaux) : ils partent tout de suite.
        Catalog.start(this)
        Universes.start(this)
        setContent { XRoot() }
        // Le reste (extensions, 11 000 chaînes, guide, YouTube, podcasts) attend la première image :
        // lu en même temps, il prend le processeur et la mémoire du démarrage (cible 1,5 s).
        android.view.Choreographer.getInstance().postFrameCallback {
            window.decorView.postDelayed({
                if (isDestroyed) return@postDelayed
                Extensions.start(this) // une fois l'activité prête : certaines extensions la demandent
                // Box : les 11 600 chaînes et le guide ne sont lus qu'en ouvrant TV Direct, Sports ou
                // la recherche (voir XRoot) : ils occupaient la mémoire même sans servir.
                if (!com.missax.core.Prefs.lightDevice) {
                    LiveTv.start(this)
                    com.missax.core.live.Epg.start(this)
                }
                com.missax.core.downloads.Downloads.resumeOnLaunch(this)
                // Box 1 Go : YouTube et podcasts 20 s plus tard, pour ne pas tout lire en même
                // temps que les extensions et les 11 000 chaînes.
                window.decorView.postDelayed({
                    if (isDestroyed) return@postDelayed
                    YouTubeCatalog.start(this)
                    com.missax.core.audio.PodcastCatalog.start(this)
                }, if (com.missax.core.Prefs.lightDevice) 20_000L else 0L)
            }, 400)
        }
    }

    /** Un Dialog vient de prendre le focus : popups promotionnels des extensions retirés. */
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus) com.missax.core.plugins.PluginPopups.check(this)
    }

    override fun onResume() {
        super.onResume()
        CommonActivity.setActivityInstance(this)
        com.missax.core.plugins.PluginPopups.watch(this)
    }

    override fun onPause() {
        super.onPause()
        com.missax.core.plugins.PluginPopups.unwatch(this)
    }

    // Une extension ne peut pas quitter l'appli d'elle-même (page de dons, Telegram…).
    @Deprecated("Deprecated in Java")
    override fun startActivityForResult(intent: android.content.Intent, requestCode: Int, options: Bundle?) {
        if (com.missax.core.plugins.PluginPopups.blocksStart(intent)) return
        @Suppress("DEPRECATION")
        super.startActivityForResult(intent, requestCode, options)
    }

    override fun onStop() {
        super.onStop()
        XPlayer.saveProgress()
        // Vidéo : pause en quittant l'appli (sauf image dans l'image). L'audio continue.
        if (XPlayer.state.value.audio == null && !XWindow.pip && !isChangingConfigurations) XPlayer.pause()
    }

    /** Touche Accueil pendant une vidéo : image dans l'image. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= 26 && Nav.current is Screen.Player && XPlayer.isPlaying() &&
            !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        ) {
            runCatching {
                enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        XWindow.pip = isInPictureInPictureMode
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Le lecteur (zapping, avance rapide) passe avant la navigation de l'interface.
        if (XKeys.handler?.invoke(event) == true) return true
        return super.dispatchKeyEvent(event)
    }
}

/** Raccourcis télécommande de l'écran en cours (lecteur). */
object XKeys {
    var handler: ((KeyEvent) -> Boolean)? = null
}
