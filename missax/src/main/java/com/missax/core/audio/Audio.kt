package com.missax.core.audio

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.media3.common.Player
import com.missax.XApp
import com.missax.core.catalog.XItem
import com.missax.core.db.HistoryEntry
import com.missax.core.db.Library
import com.missax.core.player.AudioInfo
import com.missax.core.player.Ep
import com.missax.core.player.PlayMeta
import com.missax.core.player.XPlayer
import com.missax.core.player.XSource
import com.missax.core.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Écoute audio de MISSA X TV (radio, musique, podcasts) : une file d'attente jouée par le
 * moteur unique [XPlayer], exposée au service média (notification, écran verrouillé).
 */
object Audio {
    private const val TAG = "MissaXAudio"

    data class State(
        val queue: List<XItem> = emptyList(),
        val index: Int = 0,
        val kind: AudioInfo.Kind = AudioInfo.Kind.RADIO,
        /** Podcast en cours (épisodes = [queue]). */
        val show: XItem? = null,
        /** Heure d'arrêt de la minuterie (0 = aucune). */
        val sleepAt: Long = 0L,
    ) {
        val current: XItem? get() = queue.getOrNull(index)
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private lateinit var app: Context
    private var job: Job? = null
    private var sleepJob: Job? = null
    private var hooked = false

    private fun hook(context: Context) {
        app = context.applicationContext
        if (hooked) return
        hooked = true
        XPlayer.onNext = { next() }
        XPlayer.onPrevious = { previous() }
        XPlayer.hasQueue = { XPlayer.state.value.audio != null && _state.value.queue.size > 1 }
        XPlayer.player(app).addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                // Fin d'un titre ou d'un épisode : le suivant de la file.
                if (playbackState == Player.STATE_ENDED && XPlayer.state.value.audio != null &&
                    _state.value.kind != AudioInfo.Kind.RADIO
                ) next(auto = true)
            }
        })
    }

    /** Démarre le service média : la lecture continue écran éteint ou appli en arrière-plan. */
    private fun startService() {
        runCatching { app.startService(Intent(app, XMediaService::class.java)) }
            .onFailure { Log.w(TAG, "Service média : $it") }
    }

    /** Joue [queue] à partir de [index] (radios, titres YouTube). */
    fun play(context: Context, queue: List<XItem>, index: Int, kind: AudioInfo.Kind) {
        hook(context)
        _state.value = _state.value.copy(queue = queue, index = index.coerceIn(0, maxOf(queue.size - 1, 0)), kind = kind, show = null)
        start()
    }

    /** Épisodes d'un podcast ([episodes] dans l'ordre de la liste, [index] = celui choisi). */
    fun podcast(context: Context, show: XItem, episodes: List<XItem>, index: Int, startMs: Long? = null) {
        hook(context)
        _state.value = _state.value.copy(queue = episodes, index = index, kind = AudioInfo.Kind.PODCAST, show = show)
        start(startMs)
    }

    /** « Reprendre » d'un podcast : la liste des épisodes est relue pour l'épisode suivant. */
    fun resume(context: Context, entry: HistoryEntry) {
        val show = entry.xItem ?: return
        hook(context)
        XApp.scope.launch {
            val episodes = Podcasts.episodes(show)?.episodes.orEmpty()
            val list = episodes.ifEmpty {
                listOf(XItem(entry.title, entry.dataUrl, Podcasts.API_NAME, show.poster, show.type, subtitle = show.name))
            }
            val i = list.indexOfFirst { it.url == entry.dataUrl }.coerceAtLeast(0)
            withContext(Dispatchers.Main) { podcast(context, show, list, i, if (entry.finished) 0L else entry.positionMs) }
        }
    }

    fun next(auto: Boolean = false) {
        val s = _state.value
        if (s.queue.isEmpty()) return
        if (s.index + 1 >= s.queue.size) {
            // Musique en lecture continue (demande du propriétaire) : à la fin de la rangée, on
            // enchaîne avec les autres titres de l'univers Musique, puis on reprend au début.
            if (s.kind == AudioInfo.Kind.MUSIC && continuous) {
                val known = s.queue.mapTo(HashSet()) { it.url }
                val more = com.missax.core.universe.Universes.state.value[com.missax.core.universe.XUniverse.MUSIC.id]
                    ?.tiles.orEmpty().map { it.item }
                    .filter { it.isYouTube && it.type == com.lagradost.cloudstream3.TvType.Music && it.url !in known }
                    .take(50)
                _state.value = if (more.isNotEmpty()) s.copy(queue = s.queue + more, index = s.index + 1) else s.copy(index = 0)
            } else if (auto) return
            else _state.value = s.copy(index = 0)
        } else _state.value = s.copy(index = s.index + 1)
        start()
    }

    /** Musique : enchaîner les titres sans s'arrêter (activé par défaut). */
    var continuous: Boolean
        get() = com.missax.core.Prefs.getBoolean("music_continuous", true)
        set(v) { com.missax.core.Prefs.putBoolean("music_continuous", v) }

    fun previous() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        // Plus de 5 s écoutées : retour au début du titre.
        if (s.kind != AudioInfo.Kind.RADIO && XPlayer.position() > 5_000) return XPlayer.seekTo(0)
        _state.value = s.copy(index = (s.index - 1).mod(s.queue.size))
        start()
    }

    fun select(index: Int) {
        if (index !in _state.value.queue.indices) return
        _state.value = _state.value.copy(index = index)
        start()
    }

    private fun start(startMs: Long? = null) {
        val s = _state.value
        val item = s.current ?: return
        job?.cancel()
        val info = AudioInfo(item.subtitle ?: s.show?.name, item.poster ?: s.show?.poster, s.kind)
        startService()
        when {
            item.isYouTube -> {
                XPlayer.loading(item.name, audio = info)
                job = XApp.scope.launch {
                    val id = item.url.removePrefix(XItem.YT_PREFIX)
                    // Musique : l'image (petite qualité) est chargée avec le son, pour passer de
                    // l'écoute à la vidéo sans aucune attente (demande du propriétaire). Mode
                    // économie de données : le son seul.
                    val saver = com.missax.core.Prefs.dataSaver
                    val s = YouTube.streams(id, if (saver) 0 else if (com.missax.core.Prefs.lightDevice) 360 else 480)
                    val sources = buildList {
                        if (!saver && s?.video != null && s.audio != null) {
                            add(XSource(s.video, "YouTube · ${s.height}p", s.height, XSource.Kind.PROGRESSIVE, audioUrl = s.audio))
                        }
                        (s?.audio ?: s?.muxed ?: s?.hls)?.let { add(XSource(it, "YouTube")) }
                    }
                    withContext(Dispatchers.Main) {
                        XPlayer.loading(item.name, audio = info)
                        XPlayer.play(app, item.name, sources)
                    }
                }
            }
            s.kind == AudioInfo.Kind.PODCAST && s.show != null -> {
                val show = s.show
                job = XApp.scope.launch {
                    val start = startMs ?: Library.position(show.apiName, item.url)?.takeIf { !it.watched }?.positionMs ?: 0L
                    val eps = s.queue.map { Ep(it.url, it.name) }
                    val meta = PlayMeta(show, "podcasts", item.url, item.name, startMs = start, episodes = eps, audio = true)
                    withContext(Dispatchers.Main) {
                        XPlayer.loading(item.name, meta, info)
                        XPlayer.play(app, item.name, listOf(XSource(item.url, show.name)))
                    }
                }
            }
            else -> {
                XPlayer.loading(item.name, audio = info)
                val urls = listOf(item.url) + Radio.fallbacks(item)
                XPlayer.play(app, item.name, urls.distinct().map { XSource(it, item.name) })
            }
        }
    }

    /** Minuterie d'arrêt : 0 = annuler. */
    fun sleep(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _state.value = _state.value.copy(sleepAt = 0L)
            return
        }
        val at = System.currentTimeMillis() + minutes * 60_000L
        _state.value = _state.value.copy(sleepAt = at)
        sleepJob = XApp.scope.launch(Dispatchers.Main) {
            delay(minutes * 60_000L)
            XPlayer.pause()
            _state.value = _state.value.copy(sleepAt = 0L)
        }
    }

    fun speed(v: Float) { if (::app.isInitialized) XPlayer.player(app).setPlaybackSpeed(v) }

    fun stop() {
        job?.cancel()
        sleep(0)
        XPlayer.stop()
        _state.value = State()
        if (::app.isInitialized) runCatching { app.stopService(Intent(app, XMediaService::class.java)) }
    }
}
