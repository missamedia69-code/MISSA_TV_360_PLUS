package com.lagradost.cloudstream3.ui.universe

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.OptIn
import androidx.core.view.isVisible
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.UIHelper.colorFromAttribute

/**
 * 4.9.8 : aperçu en direct de la chaîne sélectionnée, à droite de la liste (télévision).
 *
 * Pour rester léger :
 * - UN seul lecteur, réutilisé d'une chaîne à l'autre, créé au premier aperçu ;
 * - l'aperçu ne démarre qu'après [DELAY_MS] sur la même chaîne (défilement rapide : rien
 *   n'est chargé) ;
 * - son coupé, plus petite qualité proposée par le flux ;
 * - arrêté et libéré dès que l'écran est quitté ([stop], [release]).
 * Seules les chaînes de la liste du dépôt (flux direct) ont un aperçu ; celles qui passent
 * par une extension affichent leur logo (il faudrait interroger l'extension à chaque pas).
 */
@OptIn(UnstableApi::class)
class MissaLivePreview(private val context: Context) {

    companion object {
        private const val TAG = "MissaLivePreview"
        const val DELAY_MS = 1_000L
    }

    val root: LinearLayout
    private val screen: FrameLayout
    private val playerView: PlayerView
    private val placeholder: TextView
    private val nameView: TextView
    private val metaView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var pending: Runnable? = null
    private var currentUrl: String? = null

    init {
        val d = context.resources.displayMetrics.density
        root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * d).toInt(), (8 * d).toInt(), (24 * d).toInt(), (8 * d).toInt())
        }
        screen = FrameLayout(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = 16 * d
                setColor(context.colorFromAttribute(R.attr.missaSurfaceCard))
            }
            clipToOutline = true
            outlineProvider = android.view.ViewOutlineProvider.BACKGROUND
        }
        playerView = PlayerView(context).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShutterBackgroundColor(0)
            isFocusable = false
            isVisible = false
        }
        placeholder = TextView(context).apply {
            gravity = Gravity.CENTER
            setTextColor(context.colorFromAttribute(R.attr.grayTextColor))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            text = context.getString(R.string.live_tv_preview_hint)
        }
        screen.addView(playerView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        screen.addView(placeholder, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(screen, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0).apply { weight = 0f })
        nameView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(context.colorFromAttribute(R.attr.textColor))
            maxLines = 1
            setPadding(0, (14 * d).toInt(), 0, 0)
        }
        metaView = TextView(context).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(context.colorFromAttribute(R.attr.grayTextColor))
            maxLines = 2
        }
        root.addView(nameView)
        root.addView(metaView)
        // Hauteur de l'écran en 16:9 d'après sa largeur, dès qu'elle est connue.
        root.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val w = r - l - root.paddingLeft - root.paddingRight
            val h = w * 9 / 16
            val lp = screen.layoutParams
            if (w > 0 && lp.height != h) {
                lp.height = h
                screen.layoutParams = lp
            }
        }
    }

    /** Nouvelle chaîne sélectionnée : nom tout de suite, image après [DELAY_MS]. */
    fun select(channel: MissaLiveTv.Channel, meta: String) {
        nameView.text = channel.name
        metaView.text = meta
        pending?.let { handler.removeCallbacks(it) }
        // Chaîne d'extension seule : pas d'aperçu (il faudrait interroger l'extension).
        val direct = channel.allSources.firstOrNull { it.source == null }
        if (direct == null) {
            stopPlayback(context.getString(R.string.live_tv_preview_unavailable))
            return
        }
        if (direct.url == currentUrl && player?.isPlaying == true) return
        stopPlayback(context.getString(R.string.live_tv_preview_loading))
        val run = Runnable { start(direct) }
        pending = run
        handler.postDelayed(run, DELAY_MS)
    }

    private fun start(ch: MissaLiveTv.Channel) {
        pending = null
        try {
            val p = player ?: createPlayer().also { player = it }
            val headers = buildMap {
                ch.referer?.takeIf { it.isNotBlank() }?.let { put("Referer", it) }
            }
            val http = DefaultHttpDataSource.Factory()
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(8_000)
                .setReadTimeoutMs(8_000)
                .setDefaultRequestProperties(headers)
            ch.userAgent?.takeIf { it.isNotBlank() }?.let { http.setUserAgent(it) }
            val source = DefaultMediaSourceFactory(http).createMediaSource(MediaItem.fromUri(ch.url))
            currentUrl = ch.url
            p.setMediaSource(source)
            p.prepare()
            p.playWhenReady = true
        } catch (e: Throwable) {
            Log.w(TAG, "Aperçu impossible : $e")
            stopPlayback(context.getString(R.string.live_tv_preview_unavailable))
        }
    }

    private fun createPlayer(): ExoPlayer = ExoPlayer.Builder(context).build().apply {
        volume = 0f
        // Plus petite qualité : l'aperçu est petit, inutile de télécharger la HD.
        trackSelectionParameters = TrackSelectionParameters.Builder(context)
            .setForceLowestBitrate(true)
            .build()
        addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) {
                    playerView.isVisible = true
                    placeholder.isVisible = false
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                stopPlayback(context.getString(R.string.live_tv_preview_unavailable))
            }
        })
        playerView.player = this
    }

    private fun stopPlayback(message: String) {
        currentUrl = null
        player?.run {
            stop()
            clearMediaItems()
        }
        playerView.isVisible = false
        placeholder.isVisible = true
        placeholder.text = message
    }

    /** Écran quitté (lecteur plein écran, autre univers, appli cachée). */
    fun stop() {
        pending?.let { handler.removeCallbacks(it) }
        pending = null
        stopPlayback(context.getString(R.string.live_tv_preview_hint))
    }

    /** Vue détruite : le lecteur est libéré (mémoire). */
    fun release() {
        stop()
        playerView.player = null
        player?.release()
        player = null
    }

    fun isShown(): Boolean = root.parent != null && root.visibility == View.VISIBLE
}
