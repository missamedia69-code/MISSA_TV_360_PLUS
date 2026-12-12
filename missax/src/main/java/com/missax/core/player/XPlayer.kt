package com.missax.core.player

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer
import androidx.media3.session.MediaSession
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.app
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory
import com.missax.core.db.HistoryEntry
import com.missax.core.db.Library
import com.missax.core.db.ProgressEntry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Une adresse lisible (lien d'extension ou chaîne TV). */
data class XSource(
    val url: String,
    val label: String,
    val quality: Int = 0,
    val kind: Kind = Kind.AUTO,
    val headers: Map<String, String> = emptyMap(),
    val referer: String? = null,
    /** Son à lire en même temps que [url] (vidéos YouTube : image et son séparés). */
    val audioUrl: String? = null,
    /** Téléchargement terminé : [url] est son identifiant, lu depuis le dossier (hors connexion). */
    val offline: Boolean = false,
) {
    enum class Kind { AUTO, HLS, DASH, PROGRESSIVE }
}

/** Écoute audio (radio, musique, podcast) : notification, écran verrouillé, mini-lecteur. */
data class AudioInfo(val artist: String?, val artwork: String?, val kind: Kind) {
    enum class Kind { RADIO, MUSIC, PODCAST }
}

data class XSubtitle(val url: String, val lang: String, val headers: Map<String, String>? = null)

/**
 * LE moteur de lecture de MISSA X TV : un seul ExoPlayer pour la vidéo, le direct (et, à
 * l'étape 2, la radio, la musique et les podcasts). Décodeurs matériels d'abord, FFmpeg en
 * secours (AC3, E-AC3, DTS...). Si une source échoue, la suivante prend le relais.
 */
@OptIn(UnstableApi::class)
object XPlayer {
    private const val TAG = "MissaXPlayer"

    data class State(
        val title: String = "",
        val sources: List<XSource> = emptyList(),
        val index: Int = 0,
        /** Toutes les sources ont échoué. */
        val failed: Boolean = false,
        /** Message court affiché par-dessus l'image (« Source 2/5 »...). */
        val notice: String? = null,
        /** Titre en cours (reprise, historique, épisode suivant) ; null pour une chaîne TV. */
        val meta: PlayMeta? = null,
        /** Non nul pendant une écoute audio (mini-lecteur affiché). */
        val audio: AudioInfo? = null,
    ) {
        val current: XSource? get() = sources.getOrNull(index)
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var exo: ExoPlayer? = null
    var session: MediaSession? = null
        private set
    private var subtitles: List<XSubtitle> = emptyList()
    /** Titre annoncé par [loading], appliqué à la lecture qui suit. */
    private var pendingMeta: PlayMeta? = null
    private var pendingAudio: AudioInfo? = null
    /** Suivant / précédent de la notification et de l'écran verrouillé (file audio). */
    var onNext: (() -> Unit)? = null
    var onPrevious: (() -> Unit)? = null
    var hasQueue: () -> Boolean = { false }
    /** Position où reprendre au démarrage de la prochaine source. */
    private var pendingSeek = 0L
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun player(context: Context): ExoPlayer = exo ?: build(context.applicationContext).also { exo = it }

    private fun build(context: Context): ExoPlayer {
        val renderers = object : NextRenderersFactory(context) {
            // Le moteur de sous-titres de nextlib provoque ERROR_CODE_FAILED_RUNTIME_CHECK.
            override fun buildTextRenderers(
                context: Context, output: TextOutput, outputLooper: Looper,
                extensionRendererMode: Int, out: ArrayList<Renderer>,
            ) {
                out.add(TextRenderer(output, outputLooper))
            }
        }.apply {
            setEnableDecoderFallback(true)
            setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        }
        // Mémoire tampon (1.0.5, demande du propriétaire : moins de coupures ressenties) :
        // - réserve visée 25 à 80 s (box légère : 15 à 40 s, 32 Mo au plus : un MKV à 15 Mbit/s
        //   ferait 90 Mo en 50 s sur une box 1-2 Go) ;
        // - démarrage dès 1,5 s d'image (2,5 s par défaut) : le zapping reste rapide ;
        // - après une coupure, 4 s de réserve avant de repartir, pour ne pas hoqueter en boucle.
        val light = com.missax.core.Prefs.lightDevice
        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(if (light) 15_000 else 25_000, if (light) 40_000 else 80_000, 1_500, 4_000)
            .apply { if (light) setTargetBufferBytes(32 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(false) }
            .build()
        val player = ExoPlayer.Builder(context, renderers)
            .setLoadControl(loadControl)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(com.missax.ui.PlayerPrefs.seekMs)
            .setSeekForwardIncrementMs(com.missax.ui.PlayerPrefs.seekMs)
            .build()
        // Progression enregistrée toutes les 10 s (et à chaque pause).
        main.launch {
            while (true) {
                delay(10_000)
                if (player.isPlaying) saveProgress()
            }
        }
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) saveProgress()
            }

            override fun onPlayerError(error: PlaybackException) {
                // Direct : appareil ou réseau trop lent, les segments demandés ont quitté la liste
                // du serveur. La chaîne marche toujours : on rejoint le direct au lieu de l'abandonner.
                // (Au plus 5 fois par minute : au-delà, c'est la source qui est en cause.)
                val t = android.os.SystemClock.elapsedRealtime()
                liveReturns.removeAll { t - it > 60_000 }
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW && liveReturns.size < 5) {
                    liveReturns += t
                    Log.i(TAG, "Retour au direct (${_state.value.current?.label})")
                    exo?.run { seekToDefaultPosition(); prepare() }
                    return
                }
                val src = _state.value.current
                Log.w(TAG, "Source ${_state.value.index + 1} en échec (${src?.label}, " +
                    "${src?.url?.let { runCatching { Uri.parse(it).host }.getOrNull() }}) : " +
                    "${error.errorCodeName} / ${error.cause}" +
                    // Adresse réellement refusée (vidéo ou fichier de sous-titres ?)
                    ((error.cause as? androidx.media3.datasource.HttpDataSource.HttpDataSourceException)
                        ?.dataSpec?.uri?.let { " ← ${it.host}${it.path?.takeLast(40)}" } ?: "") +
                    " ; ${subtitles.size} sous-titres")
                // Serveur qui refuse (trop de requêtes, accès interdit) : ses autres liens
                // échoueraient aussi, on les saute au lieu de les essayer un par un.
                val http = error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
                if (http != null && http.responseCode in setOf(403, 429)) {
                    hostOf(src?.url)?.let { refusedHosts += it }
                }
                // La source suivante reprend où la précédente s'est arrêtée.
                exo?.currentPosition?.takeIf { it > 0 }?.let { pendingSeek = it }
                next(context)
            }
        })
        session = runCatching {
            val open = android.app.PendingIntent.getActivity(
                context, 0,
                android.content.Intent(context, com.missax.XActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            )
            MediaSession.Builder(context, QueuePlayer(player)).setSessionActivity(open).build()
        }.getOrNull()
        return player
    }

    /** Lit [sources] dans l'ordre (meilleure qualité d'abord) en basculant en cas d'échec. */
    fun play(context: Context, title: String, sources: List<XSource>, subs: List<XSubtitle> = emptyList()) {
        saveProgress() // titre précédent (chaîne -> film, film -> chaîne)
        // Box : pas de récolte du catalogue pendant la lecture (sinon tuée par le système).
        com.missax.core.catalog.Catalog.pauseForPlayback(true)
        val meta = pendingMeta
        val audio = pendingAudio
        pendingMeta = null
        pendingAudio = null
        pendingSeek = meta?.startMs ?: 0L
        subtitles = subs
        refusedHosts.clear()
        _state.value = State(title, sources, meta = meta, audio = audio)
        if (sources.isEmpty()) {
            _state.value = _state.value.copy(failed = true)
            gaveUp()
            return
        }
        com.missax.core.account.Contact.noteWatched()
        prepare(context, 0)
    }

    /** Sources trouvées après le début de la lecture (les extensions répondent au fil de l'eau). */
    fun addSources(context: Context, more: List<XSource>, subs: List<XSubtitle>) {
        if (subs.isNotEmpty()) subtitles = (subtitles + subs).distinctBy { it.url }
        val s = _state.value
        val merged = (s.sources + more).distinctBy { it.url }
        _state.value = s.copy(sources = merged)
        if (s.failed) {
            val i = usableFrom(merged, s.sources.size)
            if (i != null) {
                _state.value = _state.value.copy(failed = false)
                prepare(context, i)
            }
        }
    }

    /**
     * Relais quand le titre en cours n'a plus rien de lisible (Sports : un même match a
     * plusieurs diffusions ; si l'une ne donne aucun lien ou que tous échouent, on passe à la
     * suivante au lieu de laisser un écran d'erreur). Lié à [meta] : ne joue que pour ce titre-là.
     */
    private var giveUpFor: PlayMeta? = null
    private var giveUp: (() -> Unit)? = null

    fun onGiveUp(meta: PlayMeta, action: () -> Unit) { giveUpFor = meta; giveUp = action }

    /** Appelé quand plus aucune source ne viendra pour le titre en cours. */
    fun gaveUp() {
        val s = _state.value
        val action = giveUp ?: return
        if (!s.failed || s.meta == null || s.meta !== giveUpFor) return
        giveUp = null; giveUpFor = null
        main.launch { action() }
    }

    /** Heures des derniers retours au direct (voir onPlayerError). */
    private val liveReturns = ArrayList<Long>()

    /** Hôtes qui ont refusé la lecture (403 / 429) pour le contenu en cours. */
    private val refusedHosts = HashSet<String>()

    private fun hostOf(url: String?) = url?.let { runCatching { Uri.parse(it).host }.getOrNull() }

    /** Première source à partir de [from] dont le serveur n'a pas déjà refusé. */
    private fun usableFrom(sources: List<XSource>, from: Int): Int? =
        (from until sources.size).firstOrNull { hostOf(sources[it].url) !in refusedHosts }

    private fun next(context: Context) {
        val s = _state.value
        val i = usableFrom(s.sources, s.index + 1)
        if (i != null) {
            prepare(context, i)
        } else {
            // Index placé à la fin : les sources ajoutées ensuite reprendront à partir de là.
            _state.value = s.copy(index = s.sources.size - 1, failed = true, notice = null)
            if (!Links.searching) gaveUp()
        }
    }

    /** Choix d'une source dans le menu : la lecture reprend à la même position. */
    fun selectSource(context: Context, index: Int) {
        if (index !in _state.value.sources.indices) return
        exo?.currentPosition?.takeIf { it > 0 }?.let { pendingSeek = it }
        prepare(context, index)
    }

    private fun prepare(context: Context, index: Int) {
        val s = _state.value
        val src = s.sources[index]
        _state.value = s.copy(
            index = index, failed = false,
            notice = if (s.sources.size > 1) "${src.label} (${index + 1}/${s.sources.size})" else null,
        )
        val player = player(context)

        val headers = HashMap<String, String>()
        headers["User-Agent"] = USER_AGENT
        src.referer?.takeIf { it.isNotBlank() }?.let { headers["Referer"] = it }
        headers.putAll(src.headers)
        // DefaultDataSource : réseau (OkHttp) et fichiers locaux (directs enregistrés).
        val dataSource = androidx.media3.datasource.DefaultDataSource.Factory(
            context, OkHttpDataSource.Factory(app.baseClient).setDefaultRequestProperties(headers),
        )

        val item = MediaItem.Builder()
            .setUri(Uri.parse(src.url))
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(s.title)
                    .setArtist(s.audio?.artist ?: s.meta?.show?.name?.takeIf { it != s.title })
                    .setArtworkUri(s.audio?.artwork?.let { Uri.parse(it) } ?: s.meta?.show?.poster?.let { Uri.parse(it) })
                    .build()
            )
            .apply {
                when (src.kind) {
                    XSource.Kind.HLS -> setMimeType(MimeTypes.APPLICATION_M3U8)
                    XSource.Kind.DASH -> setMimeType(MimeTypes.APPLICATION_MPD)
                    else -> guessMime(src.url)?.let { setMimeType(it) }
                }
                // Directs (chaînes TV, flux HLS) : rester au moins 12 s derrière le direct (10 s sur
                // box légère), une réserve qui absorbe les ralentissements du réseau. Sans effet
                // sur les films et séries.
                setLiveConfiguration(
                    MediaItem.LiveConfiguration.Builder()
                        .setMinOffsetMs(if (com.missax.core.Prefs.lightDevice) 10_000 else 12_000)
                        .build()
                )
                setSubtitleConfigurations(subtitles.map { sub ->
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                        .setMimeType(subtitleMime(sub.url))
                        .setLanguage(sub.lang)
                        .setLabel(sub.lang)
                        .setSelectionFlags(0)
                        .build()
                })
            }.build()

        val offline = if (src.offline) com.missax.core.downloads.Downloads.mediaItem(context, src.url) else null
        val factory = DefaultMediaSourceFactory(
            if (offline != null) com.missax.core.downloads.Downloads.offlineFactory(context) else dataSource
        )
        val media = factory.createMediaSource(
            offline?.buildUpon()?.setMediaMetadata(item.mediaMetadata)?.build() ?: item
        )
        applyPreferences(player)
        val source = src.audioUrl?.let { audio ->
            androidx.media3.exoplayer.source.MergingMediaSource(
                media, factory.createMediaSource(MediaItem.fromUri(Uri.parse(audio))),
            )
        } ?: media
        player.setMediaSource(source)
        if (pendingSeek > 0) player.seekTo(pendingSeek)
        pendingSeek = 0L
        player.prepare()
        player.playWhenReady = true
    }

    /** Hauteur d'image maximale : le réglage de l'utilisateur, sinon 720p sur appareil léger. */
    fun heightLimit(): Int = com.missax.ui.PlayerPrefs.maxHeight.takeIf { it > 0 }
        ?: if (com.missax.core.Prefs.lightDevice) 720 else Int.MAX_VALUE

    /** Réglages du lecteur : qualité maximale, langues audio et sous-titres préférées. */
    private fun applyPreferences(player: ExoPlayer) {
        val max = heightLimit()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, max)
            .setPreferredAudioLanguage(com.missax.ui.PlayerPrefs.audioLang.ifBlank { null })
            .setPreferredTextLanguage(com.missax.ui.PlayerPrefs.subLang.ifBlank { null })
            .build()
    }

    private fun guessMime(url: String): String? {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".m3u8") || path.endsWith(".m3u") -> MimeTypes.APPLICATION_M3U8
            path.endsWith(".mpd") -> MimeTypes.APPLICATION_MPD
            else -> null
        }
    }

    private fun subtitleMime(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".srt") -> MimeTypes.APPLICATION_SUBRIP
            path.endsWith(".ass") || path.endsWith(".ssa") -> MimeTypes.TEXT_SSA
            path.endsWith(".ttml") || path.endsWith(".xml") -> MimeTypes.APPLICATION_TTML
            else -> MimeTypes.TEXT_VTT
        }
    }

    /** Nouveau titre en préparation : l'image précédente s'arrête, la roue de chargement s'affiche. */
    fun loading(title: String, meta: PlayMeta? = null, audio: AudioInfo? = null) {
        saveProgress()
        exo?.run { stop(); clearMediaItems() }
        pendingMeta = meta
        pendingAudio = audio
        exo?.volume = 1f // un aperçu de chaîne a pu couper le son
        _state.value = State(title, meta = meta, audio = audio)
    }

    fun pause() { exo?.pause() }
    fun toggle() { exo?.let { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } } }

    /**
     * Joueur vu par la notification et l'écran verrouillé : annonce « suivant / précédent »
     * quand une file audio est en cours (la lecture, elle, ne contient qu'un titre à la fois).
     */
    private class QueuePlayer(p: Player) : androidx.media3.common.ForwardingPlayer(p) {
        private val extra = listOf(
            Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        )
        override fun getAvailableCommands(): Player.Commands =
            if (hasQueue()) super.getAvailableCommands().buildUpon().addAll(*extra.toIntArray()).build()
            else super.getAvailableCommands()
        override fun isCommandAvailable(command: Int) = (command in extra && hasQueue()) || super.isCommandAvailable(command)
        override fun seekToNext() { onNext?.invoke() ?: super.seekToNext() }
        override fun seekToNextMediaItem() { onNext?.invoke() ?: super.seekToNextMediaItem() }
        override fun seekToPrevious() { onPrevious?.invoke() ?: super.seekToPrevious() }
        override fun seekToPreviousMediaItem() { onPrevious?.invoke() ?: super.seekToPreviousMediaItem() }
    }

    fun stop() {
        saveProgress()
        Links.cancel()
        exo?.run {
            stop()
            clearMediaItems()
        }
        _state.value = State()
        giveUp = null; giveUpFor = null
        com.missax.core.catalog.Catalog.pauseForPlayback(false)
    }

    fun isPlaying() = exo?.isPlaying == true

    fun position() = exo?.currentPosition ?: 0L
    fun ended() = exo?.playbackState == Player.STATE_ENDED
    fun duration() = exo?.duration?.takeIf { it > 0 } ?: 0L

    /**
     * Enregistre la position du titre en cours (historique + progression). Un épisode vu en
     * entier fait passer « Reprendre » à l'épisode suivant.
     */
    fun saveProgress() {
        val m = _state.value.meta ?: return
        val p = exo ?: return
        if (p.isCurrentMediaItemLive || p.mediaItemCount == 0) return
        val pos = p.currentPosition
        val dur = p.duration
        if (dur <= 0 || pos < 5_000) return
        val watched = pos.toFloat() / dur >= Library.WATCHED
        val next = m.next
        val entry = when {
            watched && next != null -> HistoryEntry(
                Library.keyOf(m.show), m.show.toJson().toString(), m.universe, next.data, next.title,
                next.season, next.episode, 0, 0, audio = m.audio,
            )
            else -> HistoryEntry(
                Library.keyOf(m.show), m.show.toJson().toString(), m.universe, m.dataUrl, m.title,
                m.season, m.episode, pos, dur, finished = watched, audio = m.audio,
            )
        }
        val progress = ProgressEntry(Library.dataKey(m.show.apiName, m.dataUrl), Library.keyOf(m.show), pos, dur)
        com.missax.XApp.scope.launch {
            runCatching {
                Library.dao.upsert(entry)
                Library.dao.upsert(progress)
            }
        }
    }

    fun seekTo(ms: Long) {
        val p = exo ?: return
        if (p.isCurrentMediaItemLive) return
        p.seekTo(ms.coerceIn(0, maxOf(p.duration, 0)))
    }

    fun seekBy(ms: Long) {
        val p = exo ?: return
        if (p.isCurrentMediaItemLive) return
        // Durée encore inconnue : pas de limite haute (l'ancienne borne faisait planter l'appli).
        val target = (p.currentPosition + ms).coerceAtLeast(0)
        p.seekTo(if (p.duration > 0) target.coerceAtMost(p.duration) else target)
    }
}
