package com.missax.core.audio

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.missax.core.player.XPlayer

/**
 * Service média unique : garde la lecture en vie en arrière-plan et affiche la notification
 * (et les commandes de l'écran verrouillé) pour le moteur [XPlayer].
 */
@OptIn(UnstableApi::class)
class XMediaService : MediaSessionService() {

    override fun onCreate() {
        super.onCreate()
        XPlayer.player(this)
        XPlayer.session?.let { runCatching { addSession(it) } }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = XPlayer.session

    /** Appli balayée des récentes : on s'arrête si rien ne joue. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!XPlayer.isPlaying()) stopSelf()
    }

    override fun onDestroy() {
        XPlayer.session?.let { runCatching { removeSession(it) } }
        super.onDestroy()
    }
}
