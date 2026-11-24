package com.lagradost.cloudstream3.ui.universe

import android.app.Activity
import android.widget.Toast
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.player.MissaQueuedVideo
import com.lagradost.cloudstream3.ui.player.OfflinePlaybackHelper
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * One rotated Kids selection for the current app launch.
 *
 * Built at most once per catalogue refresh, then reused for every re-render so the rows never
 * reshuffle while the user is browsing them.
 */
data class KidsCatalogSelection(
    val rows: LinkedHashMap<KidsCategory, List<MusicTrackPreset>>,
    val all: List<MusicTrackPreset>,
    val promotedIds: List<String>,
    val catalogStamp: Int
)

/**
 * Catalogue controller for the **Enfants** universe (`id = "kids"`) — **KIDS-01 / FRESH-01**.
 *
 * Mirrors [DirectMusicPlayerManager] on the streaming side (YouTube via NewPipe, lazy
 * `ytmusic://` urls, disk cache) but adds what the Kids universe requires:
 * - YouTube is the **single** source of the universe,
 * - the discovery plan and the promoted cards are **re-rolled on every app launch** thanks to
 *   [MissaCatalogRotation], so the same videos are never pushed twice in a row.
 */
object DirectKidsPlayerManager {

    private const val REMOTE_CACHE_KEY = "missa_yt_kids_catalog_v1"
    private const val REMOTE_UPDATED_AT_KEY = "missa_yt_kids_updated_at_v1"
    private const val PROMOTED_IDS_KEY = "missa_yt_kids_promoted_ids_v1"

    /** Disk cache lifetime: a launch always re-rolls the promoted selection anyway. */
    // DATA-01 : était 45 min. Maintenant 6 h en Wi-Fi, 12 h sur données mobiles.
    private val REMOTE_CACHE_TTL_MS: Long get() = MissaDataUsage.VIDEOS.maxAgeMs()
    private const val ROW_CAP = 24
    private const val ALL_ROW_CAP = 60
    private const val PROMOTED_MEMORY = 140

    // Erreur imprévue en arrière-plan : notée et ignorée, jamais de fermeture de l'application.
    private val ioScope = CoroutineScope(
        SupervisorJob() + Dispatchers.IO + kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
            android.util.Log.e("MissaJeunesse", "Erreur en arrière-plan", e)
        }
    )

    private val _videosUpdated = MutableLiveData(0L)
    val videosUpdated: LiveData<Long> = _videosUpdated

    @Volatile
    private var inMemoryVideos: List<MusicTrackPreset> = emptyList()

    @Volatile
    private var refreshInFlight: Boolean = false

    @Volatile
    private var selection: KidsCatalogSelection? = null

    private var refreshJob: Job? = null

    private val discoveredSearchVideos = ConcurrentHashMap<String, MusicTrackPreset>()
    private val onlineSearchLock = Any()
    private val onlineSearchByQuery = LinkedHashMap<String, List<MusicTrackPreset>>(16, 0.75f, true)

    // -------------------------------------------------------------------------
    // Catalogue access
    // -------------------------------------------------------------------------

    private suspend fun cachedRemoteVideos(): List<MusicTrackPreset> = withContext(Dispatchers.IO) {
        val mem = inMemoryVideos
        if (mem.isNotEmpty()) return@withContext mem
        val persisted = runCatching {
            // PERF A5 : ce catalogue vit dans son propre fichier, plus dans rebuild_preference.
            MissaCatalogueCache.read<Array<MusicTrackPreset>>(REMOTE_CACHE_KEY)?.toList().orEmpty()
        }.getOrDefault(emptyList())
        if (persisted.isNotEmpty()) {
            inMemoryVideos = persisted
        }
        return@withContext persisted
    }

    /** Every Kids video currently known (cached catalogue + on-demand searches). */
    suspend fun allPresetVideos(): List<MusicTrackPreset> {
        val cached = cachedRemoteVideos()
        val discovered = discoveredSearchVideos.values.toList()
        if (cached.isEmpty() && discovered.isEmpty()) return emptyList()
        // La fusion parcourt tout le catalogue : sur Default, pas sur le thread appelant.
        return withContext(Dispatchers.Default) {
            val merged = ArrayList<MusicTrackPreset>(cached.size + discovered.size)
            val seenIds = HashSet<String>()
            for (video in cached + discovered) {
                if (video.title.isBlank() || video.streamUrl.isBlank()) continue
                if (seenIds.add(video.id)) merged.add(video)
            }
            merged
        }
    }

    /** Ids promoted during the previous launches; they are demoted by the next rotation. */
    fun promotedIds(): Set<String> = runCatching {
        getKey<Array<String>>(PROMOTED_IDS_KEY)?.toSet().orEmpty()
    }.getOrDefault(emptySet())

    private fun persistPromotedIds(newlyPromoted: Collection<String>) {
        if (newlyPromoted.isEmpty()) return
        val merged = MissaCatalogRotation.mergeRecentIds(
            previous = promotedIds(),
            newlyPromoted = newlyPromoted,
            keep = PROMOTED_MEMORY
        )
        runCatching { setKey(PROMOTED_IDS_KEY, merged.toTypedArray()) }
    }

    /**
     * Returns the rotated selection for this launch, rebuilding it only when the underlying
     * catalogue changed (or on the very first call of the process).
     */
    suspend fun currentSelection(): KidsCatalogSelection {
        val videos = allPresetVideos()
        val stamp = MissaCatalogRotation.catalogueStamp(videos) { (it as? MusicTrackPreset)?.id }
        val cached = selection
        if (cached != null && cached.catalogStamp == stamp) return cached
        val built = buildSelection(videos, stamp)
        selection = built
        persistPromotedIds(built.promotedIds)
        return built
    }

    /**
     * `true` while the very first Kids catalogue of the process is still being fetched, so the
     * universe can show the shimmer instead of an "empty universe" card (KIDS-01).
     */
    suspend fun isAwaitingFirstCatalogue(): Boolean =
        allPresetVideos().isEmpty() && (refreshInFlight || refreshJob?.isActive == true)

    /** Drops the cached rotation (called after a refresh so the new catalogue is re-rolled). */
    fun invalidateSelection() {
        selection = null
    }

    private fun buildSelection(videos: List<MusicTrackPreset>, stamp: Int): KidsCatalogSelection {
        val random = MissaCatalogRotation.currentRandom()
        val recent = promotedIds()
        val grouped = MissaKidsProviders.groupByCategory(videos)

        val rows = LinkedHashMap<KidsCategory, List<MusicTrackPreset>>()
        for ((category, items) in grouped) {
            val rotated = MissaCatalogRotation.rotateAvoidingRecent(items, recent, random) { it.id }
            rows[category] = rotated.take(ROW_CAP)
        }

        val all = MissaCatalogRotation
            .rotateAvoidingRecent(videos, recent, random) { it.id }
            .take(ALL_ROW_CAP)

        val promoted = ArrayList<String>()
        for (row in rows.values) {
            for (item in row.take(4)) promoted.add(item.id)
        }
        for (item in all.take(6)) promoted.add(item.id)

        return KidsCatalogSelection(
            rows = rows,
            all = all,
            promotedIds = promoted.distinct(),
            catalogStamp = stamp
        )
    }

    // -------------------------------------------------------------------------
    // Refresh
    // -------------------------------------------------------------------------

    /**
     * Fetches a fresh Kids catalogue from YouTube.
     *
     * [force] bypasses the disk cache TTL: it is what the app uses on every cold start so that
     * the YouTube surfaces (Kids **and** Musiques) renew themselves at each launch.
     */
    suspend fun refreshRemoteVideosIfNeeded(force: Boolean = false) {
        val now = System.currentTimeMillis()
        val lastUpdated = runCatching { getKey<Long>(REMOTE_UPDATED_AT_KEY) ?: 0L }.getOrDefault(0L)
        val hasCached = cachedRemoteVideos().isNotEmpty()

        if (!force && hasCached && (now - lastUpdated) < REMOTE_CACHE_TTL_MS) {
            return
        }
        if (refreshInFlight && !force) return
        if (force) refreshJob?.cancel()
        refreshInFlight = true
        try {
            MissaMusicProviders.warmUpYouTubeEngine()
            val plan = MissaKidsProviders.buildKidsQueryPlan()
            val catalog = MissaKidsProviders.fetchKidsCatalog(plan) { firstWave ->
                if (firstWave.isNotEmpty()) {
                    inMemoryVideos = firstWave
                    selection = null
                    _videosUpdated.postValue(System.currentTimeMillis())
                }
            }
            if (catalog.isNotEmpty()) {
                inMemoryVideos = catalog
                selection = null
                runCatching {
                    MissaCatalogueCache.write(REMOTE_CACHE_KEY, catalog.toTypedArray())
                    setKey(REMOTE_UPDATED_AT_KEY, System.currentTimeMillis())
                }
                _videosUpdated.postValue(System.currentTimeMillis())
                // Warm up the first streams so the very first tap plays instantly (KIDS-03).
                prefetchTopVideos(count = 2)
            }
        } finally {
            refreshInFlight = false
        }
    }

    /** Fire-and-forget refresh used by pull-to-refresh and by the app cold start. */
    fun forceRefreshCatalog() {
        refreshJob?.cancel()
        refreshJob = ioScope.launch {
            refreshRemoteVideosIfNeeded(force = true)
        }
    }

    // -------------------------------------------------------------------------
    // Playback (KIDS-02): Kids content is video-first, never routed to the audio player
    // -------------------------------------------------------------------------

    /**
     * Resolves the best playable YouTube url for a Kids card: progressive muxed (audio+video)
     * first, then HLS, then video-only, and finally audio-only as a last resort.
     */
    suspend fun resolvePlayableVideoUrl(card: DirectKidsSearchResponse): String? =
        withContext(Dispatchers.IO) {
            runCatching {
                val media = MissaMusicProviders.resolvePlayableYouTubeMedia(card.url, emptyList())
                pickBestVideoUrl(media)
            }.getOrNull()
        }

    internal fun pickBestVideoUrl(media: MissaMusicProviders.ResolvedYouTubeMedia): String? {
        val muxed = media.videoCandidates
            .firstOrNull { it.kind == MissaMusicProviders.VideoClipSourceKind.MUXED_PROGRESSIVE }
            ?.url
        val hls = media.videoCandidates
            .firstOrNull { it.kind == MissaMusicProviders.VideoClipSourceKind.HLS_ADAPTIVE }
            ?.url
        return media.muxedVideoUrl
            ?: muxed
            ?: media.hlsVideoUrl
            ?: hls
            ?: media.videoOnlyUrl
            ?: media.audioUrls.firstOrNull()
    }

    /** Nombre maximal de vidéos enchaînées après celle choisie. */
    private const val QUEUE_CAP = 40

    /**
     * Opens a Kids (or Docs & Live) video in the full video player. Resolution happens on IO;
     * a short toast is shown while YouTube streams are extracted, then the player is pushed on
     * the nav stack.
     *
     * [queue] : les vidéos à enchaîner ensuite (la rangée de la vignette choisie, puis les autres
     * rangées). Quand une vidéo se termine, le lecteur passe à la suivante au lieu de s'arrêter.
     */
    fun playDirectResponse(
        activity: Activity,
        card: DirectKidsSearchResponse,
        queue: List<DirectKidsSearchResponse> = emptyList(),
    ) {
        Toast.makeText(
            activity,
            activity.getString(R.string.missa_kids_opening_video),
            Toast.LENGTH_SHORT
        ).show()
        val ordered = buildPlaybackQueue(card, queue)
        ioScope.launch {
            val url = resolvePlayableVideoUrl(card)
            withContext(Dispatchers.Main) {
                if (activity.isFinishing || activity.isDestroyed) return@withContext
                if (url.isNullOrBlank()) {
                    Toast.makeText(
                        activity,
                        activity.getString(R.string.missa_kids_playback_error),
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    val byUrl = ordered.associateBy { it.url }
                    OfflinePlaybackHelper.playQueue(
                        activity,
                        ordered.map { MissaQueuedVideo(pageUrl = it.url, title = it.name) },
                        url
                    ) { next ->
                        byUrl[next.pageUrl]?.let { resolvePlayableVideoUrl(it) }
                    }
                }
            }
        }
    }

    /**
     * La vidéo choisie d'abord, puis celles qui la suivent dans [queue], puis celles d'avant
     * (on boucle sur la rangée). Sans doublons, limité à [QUEUE_CAP] vidéos de plus.
     */
    internal fun buildPlaybackQueue(
        card: DirectKidsSearchResponse,
        queue: List<DirectKidsSearchResponse>,
    ): List<DirectKidsSearchResponse> {
        val start = queue.indexOfFirst { it.url == card.url }
        val rotated = if (start >= 0) queue.drop(start + 1) + queue.take(start) else queue
        val seen = hashSetOf(card.url)
        val out = arrayListOf(card)
        for (item in rotated) {
            if (out.size > QUEUE_CAP) break
            if (item.url.isBlank() || !seen.add(item.url)) continue
            out.add(item)
        }
        return out
    }

    /** Resolves the first [count] streams in the background so playback starts instantly. */
    suspend fun prefetchTopVideos(count: Int = 2) {
        // DATA-01 : préchargement de confort, seulement hors données mobiles.
        if (!MissaDataUsage.allowPrefetch()) return
        val top = currentSelection().all.take(count)
        if (top.isEmpty()) return
        ioScope.launch {
            for (video in top) {
                runCatching {
                    resolvePlayableVideoUrl(MissaKidsProviders.toKidsSearchResponse(video))
                }
            }
        }
    }

    /**
     * Highlights a few titles the way Films & Mangas does: one per row first (so the banner
     * mixes a nursery rhyme, a cartoon, a family movie…), then completed from the whole
     * selection. The order follows the per-launch rotation (FRESH-01).
     */
    suspend fun heroVideos(max: Int = 5): List<MusicTrackPreset> {
        val selection = currentSelection()
        if (selection.all.isEmpty()) return emptyList()
        val picked = ArrayList<MusicTrackPreset>(max)
        val seenIds = HashSet<String>()
        for (items in selection.rows.values) {
            val first = items.firstOrNull { it.id !in seenIds } ?: continue
            picked.add(first)
            seenIds.add(first.id)
            if (picked.size >= max) break
        }
        if (picked.size < max) {
            for (video in selection.all) {
                if (video.id in seenIds) continue
                picked.add(video)
                seenIds.add(video.id)
                if (picked.size >= max) break
            }
        }
        return picked.sortedByDescending { !it.artworkUrl.isNullOrBlank() }.take(max)
    }

    // -------------------------------------------------------------------------
    // In-universe search
    // -------------------------------------------------------------------------

    fun getOnlineSearchResults(query: String): List<MusicTrackPreset> {
        val normKey = MissaMusicProviders.normalizeForMatch(query.trim().lowercase())
        if (normKey.isEmpty()) return emptyList()
        return synchronized(onlineSearchLock) {
            onlineSearchByQuery[normKey].orEmpty()
        }
    }

    /** Searches YouTube for kids-safe videos matching [query] (bilingual FR/EN). */
    suspend fun searchVideosOnline(query: String): List<MusicTrackPreset> {
        val clean = query.trim()
        if (clean.length < 2) return emptyList()
        val plan = listOf(
            KidsQuery(category = KidsCategory.CARTOONS, query = "$clean pour enfants", language = "fr"),
            KidsQuery(category = KidsCategory.CARTOONS, query = "$clean for kids", language = "en"),
            KidsQuery(category = KidsCategory.SONGS, query = "comptines $clean", language = "fr"),
            KidsQuery(category = KidsCategory.STORIES, query = "histoire $clean enfants", language = "fr")
        )
        val found = MissaKidsProviders.fetchKidsCatalog(plan)
        if (found.isNotEmpty()) {
            val normKey = MissaMusicProviders.normalizeForMatch(clean.lowercase())
            synchronized(onlineSearchLock) {
                if (onlineSearchByQuery.size >= 16) {
                    onlineSearchByQuery.entries.firstOrNull()?.key?.let { onlineSearchByQuery.remove(it) }
                }
                onlineSearchByQuery[normKey] = found
            }
            found.forEach { video -> discoveredSearchVideos[video.id] = video }
            _videosUpdated.postValue(System.currentTimeMillis())
        }
        return found
    }
}
