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
        super.onCreate(savedInstanceState)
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
                LiveTv.start(this)
                com.missax.core.live.Epg.start(this)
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

    override fun onResume() {
        super.onResume()
        CommonActivity.setActivityInstance(this)
    }

    override fun onStop() {
        super.onStop()
        XPlayer.saveProgress()
        // Vidéo : pause en quittant l'appli (sauf image dans l'image). L'audio continue.
        if (XPlayer.state.value.audio == null && !XWindow.pip && !isChangingConfigurations) XPlayer.pause()
        // Icône de Noël : bascule seulement en arrière-plan, et seulement si la période a changé.
        if (!isChangingConfigurations) com.missax.core.brand.Brand.syncLauncher(applicationContext)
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
