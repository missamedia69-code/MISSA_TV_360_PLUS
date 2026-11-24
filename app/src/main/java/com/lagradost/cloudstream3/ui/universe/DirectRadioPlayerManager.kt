package com.lagradost.cloudstream3.ui.universe

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.services.youtube.YoutubeParsingHelper
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class RadioPlaybackState(
    val station: RadioStationPreset? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val hasError: Boolean = false,
    val sleepTimerMinutes: Int = 0
)

/**
 * Direct-listening multi-provider audio stream controller for MISSA TV 360 PLUS (RAD-01..04).
 *
 * - Backed by Media3 [ExoPlayer] + [MissaRadioMediaService] for persistent mini-player,
 *   background listening, Bluetooth controls, and lockscreen media notification.
 * - Aggregates all integrated free providers via [MissaRadioProviders] (MISSA Bouquet Direct,
 *   Radio Browser 45k+, Zeno.FM Afrique, SomaFM, Laut.fm, GitHub M3U Playlists, Icecast Xiph).
 * - Automatic stream failover across [RadioStationPreset.fallbackUrls] and `.pls`/`.m3u` descriptors.
 * - Supports single stream or full `#EXTM3U` playlist import, favorites, and sleep timer.
 */
object DirectRadioPlayerManager {
    private const val CUSTOM_STATIONS_KEY = "missa_custom_radio_stations_v2"
    private const val LEGACY_CUSTOM_STATIONS_KEY = "missa_custom_radio_stations_v1"
    private const val REMOTE_STATIONS_CACHE_KEY = "missa_remote_radio_stations_v3"
    private const val LEGACY_REMOTE_STATIONS_CACHE_KEY = "missa_remote_radio_stations_v1"
    private const val REMOTE_STATIONS_UPDATED_AT_KEY = "missa_remote_radio_updated_at_v3"
    private const val FAVORITE_STATIONS_KEY = "missa_favorite_radio_ids_v1"
    /** Les stations favorites elles-mêmes : une station trouvée dans un pays ou un thème
     *  n'est pas dans le catalogue de départ, son identifiant seul ne suffit pas. */
    private const val FAVORITE_STATIONS_FULL_KEY = "missa_favorite_radio_stations_v2"
    private const val REMOTE_CACHE_TTL_MS = 12 * 60 * 60_000L

    val defaultStations: List<RadioStationPreset>
        get() = MissaRadioProviders.curatedInstantStations

    // Une erreur imprévue pendant un chargement (réseau, flux mal formé, mémoire) est notée et
    // ignorée : sans ce gestionnaire, elle remontait jusqu'au système et fermait l'application.
    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
            android.util.Log.e("MissaRadio", "Erreur en arrière-plan", e)
        }
    )
    private var player: ExoPlayer? = null
    private var controllerFuture: Future<MediaController>? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private const val CONNECT_TIMEOUT_MS = 20_000L
    private var sleepRunnable: Runnable? = null
    private var activeSleepMinutes: Int = 0

    @Volatile
    private var remoteRefreshInFlight = false

    @Volatile
    internal var isOwningPlayback: Boolean = false
    private var activeFallbackCandidates: List<String> = emptyList()
    private var currentFallbackIndex: Int = 0
    private var triedPlaylistUnwrapForUrl: String? = null

    private val discoveredSearchStations = ConcurrentHashMap<String, RadioStationPreset>()

    /**
     * État de lecture. [latest] est toujours le dernier état écrit, même s'il n'est pas encore
     * livré à l'écran (postValue est différé) : les rappels du lecteur partent de lui. Avant,
     * ils relisaient `value`, encore ancienne : l'état « erreur » d'une station morte était
     * écrasé et l'écran restait sur « Connexion au flux audio… » (rapport 4.9.5).
     */
    private class RadioStateLiveData : MutableLiveData<RadioPlaybackState>(RadioPlaybackState()) {
        @Volatile
        var latest: RadioPlaybackState = RadioPlaybackState()
            private set

        override fun setValue(value: RadioPlaybackState?) {
            latest = value ?: RadioPlaybackState()
            super.setValue(value)
        }

        override fun postValue(value: RadioPlaybackState?) {
            latest = value ?: RadioPlaybackState()
            super.postValue(value)
        }
    }

    private val _state = RadioStateLiveData()
    val state: LiveData<RadioPlaybackState> = _state

    private val _stationsUpdated = MutableLiveData(0L)
    /** Emits after a remote catalogue refresh or online search so visible radio screens re-project. */
    val stationsUpdated: LiveData<Long> = _stationsUpdated

    /**
     * PERF A4 : dernier catalogue fusionné, gardé en mémoire. Les chemins d'interface
     * (station suivante, play, favori) lisent ce snapshot au lieu de re-parser les JSON
     * des catalogues sur le thread principal. Invalidé dès que le catalogue change.
     */
    @Volatile
    private var mergedStationsSnapshot: List<RadioStationPreset>? = null

    /** Dernier catalogue connu, sans toucher aux préférences : chemins UI synchrones. */
    fun snapshotStations(): List<RadioStationPreset> = mergedStationsSnapshot.orEmpty()

    private fun invalidateStationSnapshot() {
        mergedStationsSnapshot = null
    }

    suspend fun customStations(): List<RadioStationPreset> = withContext(Dispatchers.IO) {
        val v2 = runCatching {
            getKey<Array<RadioStationPreset>>(CUSTOM_STATIONS_KEY)?.toList()
        }.getOrNull()
        if (v2 != null) {
            return@withContext v2.map {
                it.copy(
                    isCustom = true,
                    providerName = MissaRadioProviders.PROVIDER_CUSTOM
                )
            }
        }

        return@withContext runCatching {
            getKey<Array<RadioStationPreset>>(LEGACY_CUSTOM_STATIONS_KEY)?.toList().orEmpty()
        }.getOrDefault(emptyList()).map {
            it.copy(
                isCustom = true,
                providerName = MissaRadioProviders.PROVIDER_CUSTOM
            )
        }
    }

    fun favoriteIds(): Set<String> = runCatching {
        getKey<Array<String>>(FAVORITE_STATIONS_KEY)?.toSet().orEmpty()
    }.getOrDefault(emptySet())

    fun isFavorite(stationId: String): Boolean = favoriteIds().contains(stationId)

    /** Stations favorites enregistrées en entier (voir [FAVORITE_STATIONS_FULL_KEY]). */
    fun savedFavoriteStations(): List<RadioStationPreset> = runCatching {
        getKey<Array<RadioStationPreset>>(FAVORITE_STATIONS_FULL_KEY)?.toList().orEmpty()
    }.getOrDefault(emptyList())

    /** Ajoute ou retire une station des favoris, en gardant la station entière. */
    fun toggleFavoriteStation(preset: RadioStationPreset): Boolean {
        val nowFav = toggleFavorite(preset.id)
        val saved = savedFavoriteStations().filter { it.id != preset.id }.toMutableList()
        if (nowFav) saved.add(0, preset)
        runCatching { setKey(FAVORITE_STATIONS_FULL_KEY, saved.toTypedArray()) }
        return nowFav
    }

    /**
     * Liste que l'utilisateur parcourt (un pays, un thème, ses favoris...). Station suivante
     * et précédente suivent cette liste tant que la station en cours en fait partie.
     */
    @Volatile
    var browseQueue: List<RadioStationPreset> = emptyList()

    private fun navigationList(): List<RadioStationPreset> {
        val currentUrl = _state.value?.station?.streamUrl
        val queue = browseQueue
        if (queue.isNotEmpty() && queue.any { it.streamUrl == currentUrl }) return queue
        return snapshotStations()
    }

    fun toggleFavorite(stationId: String): Boolean {
        val mutable = favoriteIds().toMutableSet()
        val nowFav = if (mutable.contains(stationId)) {
            mutable.remove(stationId)
            false
        } else {
            mutable.add(stationId)
            true
        }
        runCatching { setKey(FAVORITE_STATIONS_KEY, mutable.toTypedArray()) }
        invalidateStationSnapshot()
        return nowFav
    }

    private suspend fun cachedRemoteStations(): List<RadioStationPreset> = withContext(Dispatchers.IO) {
        val v3 = runCatching {
            // PERF A5 : ce catalogue vit dans son propre fichier, plus dans rebuild_preference.
            MissaCatalogueCache.read<Array<RadioStationPreset>>(REMOTE_STATIONS_CACHE_KEY)?.toList()
        }.getOrNull()
        if (!v3.isNullOrEmpty()) return@withContext v3

        return@withContext runCatching {
            getKey<Array<RadioStationPreset>>(LEGACY_REMOTE_STATIONS_CACHE_KEY)?.toList().orEmpty()
        }.getOrDefault(emptyList())
    }

    suspend fun allPresetStations(): List<RadioStationPreset> {
        val custom = customStations()
        val remote = cachedRemoteStations()
        val onlineDiscovered = discoveredSearchStations.values.toList()
        // Curated instant bouquets come first so flagship African/Cameroonian/FIP/SomaFM streams stay prominent,
        // while alternate mirrors discovered in remote providers fold into fallbackUrls automatically.
        val combined = custom + defaultStations + remote + onlineDiscovered
        val favorites = withContext(Dispatchers.IO) { favoriteIds() }
        // La fusion trie et déduplique ~1000 stations : sur Default, pas sur le thread appelant.
        return withContext(Dispatchers.Default) {
            val merged = MissaRadioProviders.mergeStationCatalogues(combined, favorites)
            mergedStationsSnapshot = merged
            merged
        }
    }

    /**
     * Refreshes the multi-provider free radio catalogue in the background if the cached snapshot
     * is absent/expired or [force] is requested.
     */
    suspend fun refreshRemotePresetsIfNeeded(force: Boolean = false) {
        if (remoteRefreshInFlight) return
        val now = System.currentTimeMillis()
        val lastUpdated = runCatching { getKey<Long>(REMOTE_STATIONS_UPDATED_AT_KEY) ?: 0L }.getOrDefault(0L)
        val hasCached = cachedRemoteStations().isNotEmpty()
        if (!force && hasCached && now - lastUpdated in 1 until REMOTE_CACHE_TTL_MS) {
            return
        }

        remoteRefreshInFlight = true
        try {
            val harvested = MissaRadioProviders.harvestAllFreeProviders()
            if (harvested.isNotEmpty()) {
                runCatching {
                    MissaCatalogueCache.write(REMOTE_STATIONS_CACHE_KEY, harvested.toTypedArray())
                    setKey(REMOTE_STATIONS_UPDATED_AT_KEY, System.currentTimeMillis())
                }
                invalidateStationSnapshot()
                // Re-remplit le snapshot tout de suite : sinon la station suivante demandée
                // depuis la notification ne verrait rien avant le prochain rendu.
                try {
                    allPresetStations()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Le snapshot sera rempli au prochain rendu.
                }
                _stationsUpdated.postValue(System.currentTimeMillis())
            }
        } finally {
            remoteRefreshInFlight = false
        }
    }

    /**
     * Queries online free radio directories (45,000+ Radio Browser stations by name, tag & country)
     * in real time and merges discovered stations into the active session pool.
     */
    suspend fun searchStationsOnline(query: String): List<RadioStationPreset> {
        val found = MissaRadioProviders.searchOnlineProviders(query)
        if (found.isNotEmpty()) {
            for (st in found) {
                val key = st.streamUrl.trim().lowercase(Locale.ROOT)
                if (discoveredSearchStations.size < 300 || discoveredSearchStations.containsKey(key)) {
                    discoveredSearchStations[key] = st
                }
            }
            invalidateStationSnapshot()
            _stationsUpdated.postValue(System.currentTimeMillis())
        }
        return found
    }

    fun isValidStreamUrl(url: String): Boolean = MissaRadioProviders.isValidStreamUrl(url)

    suspend fun saveCustomStation(
        context: Context,
        name: String,
        streamUrl: String,
        genre: String = "",
        country: String = "WEB",
        existingId: String? = null
    ): RadioStationPreset {
        val fallbackName = context.getString(R.string.universe_radio_custom_name_default)
        val fallbackGenre = context.getString(R.string.universe_radio_custom_genre_default)
        val trimmedName = name.trim().ifBlank { fallbackName }
        val trimmedUrl = streamUrl.trim()
        val cleanCountry = country.trim().uppercase(Locale.ROOT).take(4).ifBlank { "WEB" }
        val id = existingId ?: "custom_${trimmedUrl.hashCode()}"
        val preset = RadioStationPreset(
            id = id,
            name = trimmedName,
            genre = genre.trim().ifBlank { fallbackGenre },
            country = cleanCountry,
            streamUrl = trimmedUrl,
            isCustom = true,
            providerName = MissaRadioProviders.PROVIDER_CUSTOM
        )
        val existing = customStations().toMutableList()
        existing.removeAll { it.id == id || it.streamUrl.equals(trimmedUrl, ignoreCase = true) }
        existing.add(0, preset)
        runCatching { setKey(CUSTOM_STATIONS_KEY, existing.take(160).toTypedArray()) }
        invalidateStationSnapshot()
        _stationsUpdated.postValue(System.currentTimeMillis())
        return preset
    }

    /**
     * Smart custom radio importer: if [streamOrPlaylistUrl] points to a multi-station `#EXTM3U` / `.m3u` / `.pls`
     * playlist, imports all stations at once; otherwise saves it as a single direct custom stream.
     */
    suspend fun importCustomStationOrPlaylist(
        context: Context,
        name: String,
        streamOrPlaylistUrl: String,
        country: String = "WEB",
        existingId: String? = null
    ): List<RadioStationPreset> {
        val trimmedUrl = streamOrPlaylistUrl.trim()
        if (existingId == null) {
            val playlistStations = MissaRadioProviders.fetchRemotePlaylistIfAny(
                url = trimmedUrl,
                defaultName = name.trim(),
                defaultCountry = country.trim().uppercase(Locale.ROOT).take(4).ifBlank { "WEB" },
                isCustom = true
            )
            if (playlistStations.isNotEmpty()) {
                val existing = customStations().toMutableList()
                val newUrls = playlistStations.map { it.streamUrl.lowercase(Locale.ROOT) }.toSet()
                existing.removeAll { it.streamUrl.lowercase(Locale.ROOT) in newUrls }
                val updated = (playlistStations + existing).take(160)
                runCatching { setKey(CUSTOM_STATIONS_KEY, updated.toTypedArray()) }
                invalidateStationSnapshot()
                _stationsUpdated.postValue(System.currentTimeMillis())
                return playlistStations
            }
        }
        val single = withContext(Dispatchers.Main) {
            saveCustomStation(
                context = context,
                name = name,
                streamUrl = trimmedUrl,
                country = country,
                existingId = existingId
            )
        }
        return listOf(single)
    }

    suspend fun deleteCustomStation(stationIdOrUrl: String) {
        val existing = customStations().toMutableList()
        existing.removeAll {
            it.id == stationIdOrUrl || it.streamUrl.equals(stationIdOrUrl, ignoreCase = true)
        }
        runCatching { setKey(CUSTOM_STATIONS_KEY, existing.toTypedArray()) }
        invalidateStationSnapshot()
        _stationsUpdated.postValue(System.currentTimeMillis())
        if (_state.value?.station?.let { it.id == stationIdOrUrl || it.streamUrl == stationIdOrUrl } == true) {
            stop()
        }
    }

    fun scheduleSleepTimer(minutes: Int) {
        sleepRunnable?.let { mainHandler.removeCallbacks(it) }
        sleepRunnable = null
        activeSleepMinutes = minutes.coerceAtLeast(0)
        if (activeSleepMinutes > 0) {
            val runnable = Runnable {
                activeSleepMinutes = 0
                stop()
            }
            sleepRunnable = runnable
            mainHandler.postDelayed(runnable, activeSleepMinutes * 60_000L)
        }
        val current = _state.latest
        _state.postValue(current.copy(sleepTimerMinutes = activeSleepMinutes))
    }

    private const val STREAM_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    private const val YOUTUBE_ORIGIN_URL = "https://www.youtube.com"
    private val YT_VIDEOPLAYBACK_POST_BODY = byteArrayOf(0x78, 0x00)
    private val ytRequestCounter = AtomicLong(1L)

    private const val MUSIC_AUDIO_DISK_CACHE_BYTES = 128L * 1024L * 1024L // 128 MB LRU cache for on-demand music
    private val musicCacheLock = Any()

    @UnstableApi
    @Volatile
    private var musicSimpleCache: SimpleCache? = null

    /**
     * Aligns `googlevideo.com/videoplayback` requests with YouTube's client signature rules
     * (Android / iOS / visionOS / Web User-Agent, `&rn=` sequence number, and automatic fallback
     * to `POST` `{0x78, 0x00}` if a CDN edge rejects `GET` with HTTP 400/403).
     */
    private val youTubePlaybackInterceptor = Interceptor { chain ->
        val original = chain.request()
        val host = original.url.host.lowercase(Locale.ROOT)
        val isGoogleVideo = host.contains("googlevideo.com")
        if (!isGoogleVideo) {
            return@Interceptor chain.proceed(original)
        }

        val rawUrl = original.url.toString()
        val isVideoPlayback = original.url.encodedPath.startsWith("/videoplayback") &&
            original.url.query != null &&
            !rawUrl.contains(".m3u8", ignoreCase = true)

        val effectiveUrl = if (isVideoPlayback && !rawUrl.contains("&rn=") && !rawUrl.contains("?rn=")) {
            "$rawUrl&rn=${ytRequestCounter.getAndIncrement()}"
        } else {
            rawUrl
        }

        val matchedUa = runCatching {
            when {
                YoutubeParsingHelper.isVisionOsStreamingUrl(rawUrl) || rawUrl.contains("/c/VISIONOS/", ignoreCase = true) ->
                    YoutubeParsingHelper.getVisionOsUserAgent(null)
                YoutubeParsingHelper.isIosStreamingUrl(rawUrl) || rawUrl.contains("/c/IOS/", ignoreCase = true) ->
                    YoutubeParsingHelper.getIosUserAgent(null)
                YoutubeParsingHelper.isAndroidStreamingUrl(rawUrl) || rawUrl.contains("/c/ANDROID", ignoreCase = true) ->
                    YoutubeParsingHelper.getAndroidUserAgent(null)
                else -> STREAM_USER_AGENT
            }
        }.getOrDefault(STREAM_USER_AGENT)

        val builder = original.newBuilder()
            .url(effectiveUrl)
            .header("User-Agent", matchedUa)

        if (runCatching { YoutubeParsingHelper.isWebStreamingUrl(rawUrl) }.getOrDefault(false)) {
            builder.header("Origin", YOUTUBE_ORIGIN_URL)
            builder.header("Referer", YOUTUBE_ORIGIN_URL)
        }

        val firstResponse = chain.proceed(builder.build())
        if (isVideoPlayback &&
            original.method.equals("GET", ignoreCase = true) &&
            (firstResponse.code == 403 || firstResponse.code == 400)
        ) {
            firstResponse.close()
            val postReq = builder
                .post(YT_VIDEOPLAYBACK_POST_BODY.toRequestBody(null, 0, YT_VIDEOPLAYBACK_POST_BODY.size))
                .build()
            return@Interceptor chain.proceed(postReq)
        }
        firstResponse
    }

    private val audioOkHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .retryOnConnectionFailure(true)
            .addInterceptor(youTubePlaybackInterceptor)
            .build()
    }

    @OptIn(UnstableApi::class)
    private fun createUpstreamHttpDataSourceFactory(): OkHttpDataSource.Factory =
        OkHttpDataSource.Factory(audioOkHttpClient)
            .setUserAgent(STREAM_USER_AGENT)

    @OptIn(UnstableApi::class)
    private fun getOrCreateMusicSimpleCache(appContext: Context): SimpleCache? {
        musicSimpleCache?.let { return it }
        synchronized(musicCacheLock) {
            musicSimpleCache?.let { return it }
            return runCatching {
                val cacheDir = File(appContext.cacheDir, "missa_yt_music_audio_cache")
                if (!cacheDir.exists()) cacheDir.mkdirs()
                SimpleCache(
                    cacheDir,
                    LeastRecentlyUsedCacheEvictor(MUSIC_AUDIO_DISK_CACHE_BYTES),
                    StandaloneDatabaseProvider(appContext)
                ).also { created ->
                    musicSimpleCache = created
                }
            }.getOrNull()
        }
    }

    /**
     * Builds a disk-cached [MediaSource] dedicated to finite on-demand music tracks (so seeking and
     * replays hit the 128 MB disk cache in 0 ms without polluting it with infinite live radio streams).
     */
    @OptIn(UnstableApi::class)
    fun createCachedMusicMediaSource(context: Context, mediaItem: MediaItem): MediaSource {
        val appContext = context.applicationContext
        val upstream = DefaultDataSource.Factory(appContext, createUpstreamHttpDataSourceFactory())
        val simpleCache = getOrCreateMusicSimpleCache(appContext)
        val factory = if (simpleCache != null) {
            CacheDataSource.Factory()
                .setCache(simpleCache)
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            upstream
        }
        return DefaultMediaSourceFactory(factory).createMediaSource(mediaItem)
    }

    /**
     * Streams a progressive muxed video clip (`360p..720p` MP4) over the pooled HTTP/2 client
     * without evicting pure audio tracks from the 128 MB audio disk cache.
     */
    @OptIn(UnstableApi::class)
    fun createVideoClipMediaSource(context: Context, mediaItem: MediaItem): MediaSource {
        val appContext = context.applicationContext
        val upstream = DefaultDataSource.Factory(appContext, createUpstreamHttpDataSourceFactory())
        return DefaultMediaSourceFactory(upstream).createMediaSource(mediaItem)
    }

    /**
     * Merges a `360p..720p` progressive H.264 video-only YouTube stream with a disk-cached
     * M4A/Opus audio stream for live video clip playback inside the top MP3 player console.
     */
    @OptIn(UnstableApi::class)
    fun createMergedClipMediaSource(
        context: Context,
        audioMediaItem: MediaItem,
        videoUri: String
    ): MediaSource {
        val appContext = context.applicationContext
        val videoFactory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(appContext, createUpstreamHttpDataSourceFactory())
        )
        val videoItem = MediaItem.Builder()
            .setMediaId("${audioMediaItem.mediaId}_video")
            .setUri(videoUri)
            .build()
        val videoSource = videoFactory.createMediaSource(videoItem)
        val audioSource = createCachedMusicMediaSource(appContext, audioMediaItem)
        return MergingMediaSource(videoSource, audioSource)
    }

    fun peekPlayer(): ExoPlayer? = player

    @OptIn(UnstableApi::class)
    fun getOrCreatePlayer(context: Context): ExoPlayer {
        player?.let { return it }
        val appContext = context.applicationContext
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val dataSourceFactory = DefaultDataSource.Factory(appContext, createUpstreamHttpDataSourceFactory())
        val fastAudioLoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 10_000,
                /* maxBufferMs = */ 36_000,
                /* bufferForPlaybackMs = */ 300,
                /* bufferForPlaybackAfterRebufferMs = */ 800
            )
            .build()
        return ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(fastAudioLoadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { exo ->
                exo.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (!isOwningPlayback) return
                        val current = _state.latest
                        _state.postValue(
                            current.copy(
                                isPlaying = isPlaying,
                                isBuffering = exo.playbackState == Player.STATE_BUFFERING,
                                sleepTimerMinutes = activeSleepMinutes
                            )
                        )
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (!isOwningPlayback) return
                        val current = _state.latest
                        _state.postValue(
                            current.copy(
                                isPlaying = exo.isPlaying,
                                isBuffering = playbackState == Player.STATE_BUFFERING,
                                hasError = if (playbackState == Player.STATE_READY) false else current.hasError,
                                sleepTimerMinutes = activeSleepMinutes
                            )
                        )
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (!isOwningPlayback) return
                        val current = _state.latest
                        val station = current.station
                        // 1. Try next mirror URL automatically if available
                        if (station != null && currentFallbackIndex < activeFallbackCandidates.size) {
                            val nextMirrorUrl = activeFallbackCandidates[currentFallbackIndex++]
                            startExoStreamUri(appContext, exo, station, nextMirrorUrl)
                            return
                        }
                        // 2. If the primary URL was a .pls / .m3u descriptor wrapper, unwrap it once asynchronously
                        val failedUrl = station?.streamUrl
                        if (station != null &&
                            failedUrl != null &&
                            triedPlaylistUnwrapForUrl != failedUrl &&
                            (failedUrl.contains(".pls", ignoreCase = true) || failedUrl.contains(".m3u", ignoreCase = true))
                        ) {
                            triedPlaylistUnwrapForUrl = failedUrl
                            ioScope.launch {
                                val unwrapped = MissaRadioProviders.fetchRemotePlaylistIfAny(failedUrl)
                                if (unwrapped.isNotEmpty()) {
                                    val first = unwrapped.first()
                                    mainHandler.post {
                                        activeFallbackCandidates = first.fallbackUrls
                                        currentFallbackIndex = 0
                                        startExoStreamUri(appContext, exo, station, first.streamUrl)
                                    }
                                } else {
                                    _state.postValue(
                                        current.copy(
                                            isPlaying = false,
                                            isBuffering = false,
                                            hasError = true,
                                            sleepTimerMinutes = activeSleepMinutes
                                        )
                                    )
                                }
                            }
                            return
                        }

                        _state.postValue(
                            current.copy(
                                isPlaying = false,
                                isBuffering = false,
                                hasError = true,
                                sleepTimerMinutes = activeSleepMinutes
                            )
                        )
                    }
                })
                player = exo
            }
    }

    internal fun ensureMediaSessionBound(appContext: Context) {
        val existing = controllerFuture
        if (existing != null && !existing.isCancelled) return
        runCatching {
            val token = SessionToken(appContext, ComponentName(appContext, MissaRadioMediaService::class.java))
            controllerFuture = MediaController.Builder(appContext, token).buildAsync()
        }
    }

    /**
     * Met en pause ce qui joue dans le lecteur audio partagé (radio, musique ou podcast), par
     * exemple à l'ouverture d'un jeu : sinon les deux sons se superposent (rapport 4.9.5).
     */
    fun pauseForOtherAudio() {
        runCatching { player?.takeIf { it.isPlaying || it.playWhenReady }?.pause() }
    }

    internal fun yieldPlaybackToMusic() {
        sleepRunnable?.let { mainHandler.removeCallbacks(it) }
        sleepRunnable = null
        activeSleepMinutes = 0
        isOwningPlayback = false
        _state.postValue(RadioPlaybackState())
    }

    private var connectTimeout: Runnable? = null

    /**
     * Une station qui ne répond pas (serveur muet, connexion qui traîne) laissait l'écran sur
     * « Connexion au flux audio… » sans fin. Au bout de [CONNECT_TIMEOUT_MS] sans son, la
     * station est marquée en erreur : l'utilisateur voit un message et peut en choisir une autre.
     */
    private fun scheduleConnectTimeout(exo: ExoPlayer, preset: RadioStationPreset) {
        connectTimeout?.let { mainHandler.removeCallbacks(it) }
        val runnable = Runnable {
            val current = _state.latest
            if (isOwningPlayback &&
                current.station?.id == preset.id &&
                exo.playbackState != Player.STATE_READY &&
                !exo.isPlaying
            ) {
                runCatching { exo.stop() }
                _state.postValue(
                    current.copy(
                        isPlaying = false,
                        isBuffering = false,
                        hasError = true,
                        sleepTimerMinutes = activeSleepMinutes
                    )
                )
            }
        }
        connectTimeout = runnable
        mainHandler.postDelayed(runnable, CONNECT_TIMEOUT_MS)
    }

    private fun startExoStreamUri(
        appContext: Context,
        exo: ExoPlayer,
        preset: RadioStationPreset,
        targetStreamUrl: String
    ) {
        runCatching {
            ensureMediaSessionBound(appContext)
            val metadataBuilder = MediaMetadata.Builder()
                .setTitle(preset.name)
                .setArtist("${preset.providerName} • ${preset.genre}")
                .setStation(preset.name)
            preset.logoUrl?.takeIf { it.isNotBlank() }?.let { logo ->
                runCatching { metadataBuilder.setArtworkUri(Uri.parse(logo)) }
            }
            val mediaItem = MediaItem.Builder()
                .setMediaId(preset.id)
                .setUri(targetStreamUrl)
                .setMediaMetadata(metadataBuilder.build())
                .build()
            exo.stop()
            exo.setMediaItem(mediaItem)
            exo.prepare()
            exo.playWhenReady = true
            scheduleConnectTimeout(exo, preset)
        }.onFailure {
            _state.value = RadioPlaybackState(
                station = preset,
                isPlaying = false,
                isBuffering = false,
                hasError = true,
                sleepTimerMinutes = activeSleepMinutes
            )
        }
    }

    fun playStation(context: Context, preset: RadioStationPreset) {
        val appContext = context.applicationContext
        DirectMusicPlayerManager.yieldPlaybackToRadio()
        isOwningPlayback = true
        val exo = getOrCreatePlayer(appContext)
        activeFallbackCandidates = preset.fallbackUrls.filter {
            isValidStreamUrl(it) && !it.equals(preset.streamUrl, ignoreCase = true)
        }
        currentFallbackIndex = 0
        triedPlaylistUnwrapForUrl = null
        _state.value = RadioPlaybackState(
            station = preset,
            isPlaying = false,
            isBuffering = true,
            hasError = false,
            sleepTimerMinutes = activeSleepMinutes
        )
        startExoStreamUri(appContext, exo, preset, preset.streamUrl)
        ioScope.launch {
            MissaRadioProviders.pingRadioBrowserClickIfApplicable(preset.id)
        }
    }

    fun playDirectResponse(context: Context, response: DirectRadioSearchResponse) {
        val fallbackGenre = context.getString(R.string.universe_radio_live_genre_default)
        val preset = snapshotStations().firstOrNull { it.streamUrl.equals(response.url, ignoreCase = true) }
            ?: RadioStationPreset(
                id = response.url.hashCode().toString(),
                name = response.name,
                genre = response.genre.ifBlank { fallbackGenre },
                country = response.country,
                streamUrl = response.url,
                logoUrl = response.logoUrl ?: response.posterUrl,
                providerName = response.apiName.ifBlank { DIRECT_RADIO_API_NAME },
                logoFallbackUrls = response.logoFallbacks
            )
        playStation(context, preset)
    }

    fun togglePlayPause(context: Context) {
        val current = _state.value ?: return
        val station = current.station ?: snapshotStations().firstOrNull() ?: return
        if (!isOwningPlayback) {
            playStation(context, station)
            return
        }
        val exo = getOrCreatePlayer(context)
        if (exo.isPlaying) {
            exo.pause()
        } else if (current.hasError || exo.playbackState == Player.STATE_IDLE || exo.playbackState == Player.STATE_ENDED) {
            playStation(context, station)
        } else {
            exo.play()
        }
    }

    fun nextStation(context: Context) {
        val stations = navigationList()
        if (stations.isEmpty()) return
        val currentUrl = _state.value?.station?.streamUrl
        val currentIndex = stations.indexOfFirst { it.streamUrl == currentUrl }
        val next = stations[(currentIndex + 1).mod(stations.size)]
        playStation(context, next)
    }

    fun previousStation(context: Context) {
        val stations = navigationList()
        if (stations.isEmpty()) return
        val currentUrl = _state.value?.station?.streamUrl
        val currentIndex = stations.indexOfFirst { it.streamUrl == currentUrl }.let { if (it < 0) 0 else it }
        val prev = stations[(currentIndex - 1).mod(stations.size)]
        playStation(context, prev)
    }

    fun stop() {
        sleepRunnable?.let { mainHandler.removeCallbacks(it) }
        sleepRunnable = null
        activeSleepMinutes = 0
        if (isOwningPlayback) {
            isOwningPlayback = false
            runCatching {
                player?.stop()
                player?.clearMediaItems()
            }
        }
        _state.value = RadioPlaybackState()
    }

    fun release() {
        stop()
        DirectMusicPlayerManager.onSharedPlayerReleased()
        controllerFuture?.let { future ->
            runCatching { MediaController.releaseFuture(future) }
        }
        controllerFuture = null
        runCatching {
            player?.release()
        }
        player = null
    }
}
