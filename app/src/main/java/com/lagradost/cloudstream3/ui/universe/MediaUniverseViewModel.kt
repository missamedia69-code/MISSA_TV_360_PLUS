package com.lagradost.cloudstream3.ui.universe

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lagradost.cloudstream3.APIHolder.apis
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.CloudStreamApp.Companion.context
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchQuality
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.player.MissaProviderHealth
import com.lagradost.cloudstream3.ui.home.HomeViewModel
import com.lagradost.cloudstream3.utils.AppContextUtils.filterProviderByPreferredMedia
import com.lagradost.cloudstream3.utils.DataStoreHelper
import com.lagradost.cloudstream3.utils.downloader.DownloadObjects
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

internal data class CachedCatalogSearchResponse(
    override val name: String,
    override val url: String,
    override val apiName: String,
    override var type: TvType?,
    override var posterUrl: String?,
    override var posterHeaders: Map<String, String>? = null,
    override var id: Int? = url.hashCode(),
    override var quality: SearchQuality? = null,
    override var score: Score? = null,
    /** Année et nombre d'épisodes de la réponse d'origine (copie gardée sur l'appareil). */
    val year: Int? = null,
    val episodes: Int? = null
) : SearchResponse

data class RawHarvestedItem(
    val response: SearchResponse,
    val sectionName: String,
    val isHorizontalSection: Boolean,
    val providerSupportedTypes: Set<TvType>,
    val isPreferredLanguage: Boolean,
    /** EXT-GROUPS : choix de l'utilisateur pour la source de cet item (null = Auto). */
    val forcedUniverses: Set<String>? = null
)

data class UnifiedCatalogSnapshot(
    val isLoading: Boolean = true,
    val hasError: Boolean = false,
    val isOffline: Boolean = false,
    val activeProviderCount: Int = 0,
    val loadedProvidersCount: Int = 0,
    val totalProvidersCount: Int = 0,
    val entries: List<UnifiedCatalogEntry> = emptyList(),
    val resumeWatching: List<DataStoreHelper.ResumeWatchingResult> = emptyList(),
    val updatedAtMs: Long = 0L,
    val isFromDiskCache: Boolean = false
)

data class UniverseScreenProjection(
    val definition: UniverseDefinition,
    val isLoading: Boolean,
    val hasError: Boolean,
    val isOffline: Boolean,
    val emptyReason: UniverseEmptyReason?,
    val activeProviderCount: Int,
    val loadedProvidersCount: Int,
    val totalProvidersCount: Int,
    val updatedAtMs: Long,
    val heroSlides: List<HeroBannerSlide>,
    val resumeItems: List<DataStoreHelper.ResumeWatchingResult>,
    val hubShortcuts: List<UniverseHubCardItem>,
    val availableCategories: List<CategoryFilterChip>,
    val availableSources: List<String>,
    val rows: List<UniverseCategoryRow>,
    val hiddenRowCount: Int,
    val totalItemCount: Int,
    val lastLiveChannel: SearchResponse? = null,
    /**
     * 4.9.8 : nombre de titres de chaque source dans cet univers (0 = réglée sur l'univers mais
     * rien de classé ici pour le moment), pour le filtre « Sources ».
     */
    val sourceTitleCounts: Map<String, Int> = emptyMap()
)

/**
 * Activity-scoped multi-plugin catalogue coordinator for MISSA TV 360 PLUS.
 *
 * Implements:
 * - HOME-04: Frozen hero slide order per universe until manual refresh.
 * - HOME-05: Streaming provider wave progress (loadedProvidersCount / totalProvidersCount).
 * - HOME-06: Explicit hasError, isOffline & 4-state UniverseEmptyReason.
 * - HOME-07: Progressive search progress, recent search chips, multi-source Set<String> filtering.
 * - HOME-08 / I18N-01: Stable MissaCategory enum keys + short chip labels + localized plurals.
 * - HOME-10: Deterministic editorial row ordering + 12-row fold.
 * - HOME-11: Resume item removal with Undo snapshot.
 * - HOME-12: Preferred source memory per title.
 * - HOME-13: Sub-second disk catalog snapshot cache + freshness timestamp.
 * - FLOW-02: Live channel favorites row + last watched live channel zapping.
 */
class MediaUniverseViewModel : ViewModel() {
    companion object {
        private const val TAG = "MissaCatalog"

        private const val PROVIDER_MAINPAGE_TIMEOUT_MS = 14_000L
        /** Rangée des contenus d'extensions dans les univers YouTube (Documentaires, Enfants, Musiques). */
        private const val EXT_ROW_KEY = "missa_from_extensions"
        /** Affichage progressif du catalogue pendant la récolte des extensions. */
        private const val PROGRESSIVE_PUBLISH_MS = 2_000L
        private const val SEARCH_PROVIDER_TIMEOUT_MS = 15_000L
        private const val DETAIL_TIMEOUT_MS = 3_200L
        /**
         * Nombre maximal d'extensions interrogées pour le catalogue et la recherche. Toutes les
         * extensions compatibles sont cumulées jusqu'à cette limite (les réglées et préférées
         * d'abord, en 1re vague affichée tout de suite, puis les autres). Appareil léger : moins.
         */
        private val MAX_PROVIDERS_TO_HARVEST: Int
            get() = if (MissaDeviceProfile.isLowRam()) 16 else 40
        // PERF-OOM (2026-11-04): the first catalogue load used to walk the heap from 54 MB to
        // 174/198 MB (12% free) in under two seconds and the app was killed while "loading".
        // The bulk of that was full LoadResponse objects (a single series carries thousands of
        // Episode objects, roughly 2 MB each) retained by detailsCache. Fewer, lighter and
        // less parallel detail loads keeps the heap far away from the OOM threshold.
        private const val MAX_HERO_ENRICH = 6
        private const val MAX_CLASSIFIER_ENRICH = 24
        /** Hard upper bound for [detailsCache]; unreferenced snapshots are dropped past it. */
        private const val MAX_DETAILS_CACHE = 96
        /** Concurrent details loads. 6 of them made the GC thrash every second. */
        private const val MAX_PARALLEL_DETAILS = 3
        /** Appareil léger : attente avant de mettre à jour les catalogues au démarrage. */
        private const val LOW_RAM_STARTUP_DELAY_MS = 6_000L
        /**
         * CRASH-01: heap that must stay free for the details enrichment to run at all.
         * A cold start has no disk snapshot, so it harvests every provider at once and the
         * heap is at its tightest when the enrichment begins. Measured on the TV emulator the
         * app settles around 24MB free, so anything above ~16MB still leaves room for the
         * 27 LoadResponse allocations the pass performs.
         */
        private const val MIN_FREE_MEMORY_FOR_ENRICHMENT = 16L * 1024L * 1024L
        private const val SNAPSHOT_TTL_MS = 5 * 60_000L
        private const val LEGACY_DISK_CACHE_FILE = "missa_catalog_cache_v1.json"
        private const val DISK_CACHE_FILE = "missa_catalog_cache_v2.json"
        private const val PREF_RECENT_SEARCHES = "missa_recent_searches_v1"
        private const val PREF_PREFERRED_SOURCE_PREFIX = "missa_pref_source_v1_"
        private const val PREF_FAVORITE_LIVE_URLS = "missa_fav_live_urls_v1"
        private const val PREF_LAST_LIVE_URL = "missa_last_live_url_v1"
        const val MAX_COLLAPSED_ROWS = 12
        /** Univers dont les rangées sont rangées par popularité (4.9.5). */
        private val POPULARITY_SORTED_UNIVERSES = setOf("home", "films", "series")
        private val titleYearRegex = Regex("""\(((?:19|20)\d{2})\)""")

        internal fun extractEpisodeCountHint(response: SearchResponse): Int? = when (response) {
            is TvSeriesSearchResponse -> response.episodes
            is AnimeSearchResponse -> response.episodes.values.maxOrNull()
            is CachedCatalogSearchResponse -> response.episodes
            else -> null
        }

        internal fun extractYearHint(response: SearchResponse): Int? = when (response) {
            is MovieSearchResponse -> response.year
            is TvSeriesSearchResponse -> response.year
            is AnimeSearchResponse -> response.year
            is CachedCatalogSearchResponse -> response.year
            else -> null
        } ?: titleYearRegex.find(response.name)?.groupValues?.getOrNull(1)?.toIntOrNull()

        internal fun resolveLoadResponseIsSeries(details: LoadResponse?): Boolean? = when (details) {
            is TvSeriesLoadResponse -> details.episodes.isNotEmpty() || details.type != TvType.Movie
            is AnimeLoadResponse -> !(details.type == TvType.AnimeMovie && details.episodes.values.sumOf { it.size } <= 1)
            is MovieLoadResponse -> false
            else -> null
        }

        private fun rawDomainBucket(effectiveType: TvType?): String = when (effectiveType) {
            TvType.Documentary -> "doc"
            TvType.AnimeMovie -> "manga_film"
            TvType.Anime, TvType.OVA -> "manga"
            TvType.TvSeries, TvType.Cartoon, TvType.AsianDrama -> "series"
            TvType.Music -> "music"
            TvType.Live -> "live"
            TvType.Podcast, TvType.Audio, TvType.AudioBook -> "audio"
            else -> "film"
        }

        private fun isVodComparableBucket(bucket: String): Boolean =
            bucket == "film" || bucket == "series" || bucket == "doc" || bucket == "manga" || bucket == "manga_film"

        /**
         * Normalizes, resolves cross-plugin type disagreements (e.g. a sloppy plugin stamping
         * TvType.Movie on a series while another plugin proves it is a TvSeries), and deduplicates
         * harvested items so the same work never splits across Films & Mangas and Series.
         */
        internal fun deduplicateHarvestedItems(
            rawItems: List<RawHarvestedItem>,
            detailsLookup: (SearchResponse) -> LoadResponse? = { null },
            onSourcesMerged: ((List<SearchResponse>) -> Unit)? = null
        ): List<UnifiedCatalogEntry> {
            data class PreparedRaw(
                val raw: RawHarvestedItem,
                val cachedDetails: LoadResponse?,
                val preliminaryType: TvType?,
                val preliminaryBucket: String,
                val baseTitleKey: String,
                val yearHint: Int?,
                val episodeCountHint: Int?,
                val isSeriesLoad: Boolean?
            )

            val prepared = ArrayList<PreparedRaw>(rawItems.size)
            for (raw in rawItems) {
                val item = raw.response
                if (item.type == TvType.NSFW || item.type == TvType.CustomMedia) continue
                val cachedDetails = detailsLookup(item)
                val epHint = extractEpisodeCountHint(item)
                val seriesLoad = resolveLoadResponseIsSeries(cachedDetails)
                val preliminaryType = MediaUniverseClassifier.inferEffectiveType(
                    rawType = cachedDetails?.type ?: item.type,
                    title = item.name,
                    sectionName = raw.sectionName,
                    providerSupportedTypes = raw.providerSupportedTypes,
                    url = item.url,
                    tags = cachedDetails?.tags.orEmpty(),
                    episodeCountHint = epHint,
                    isSeriesLoadResponse = seriesLoad
                )
                if (preliminaryType == TvType.NSFW || preliminaryType == TvType.CustomMedia) continue
                prepared.add(
                    PreparedRaw(
                        raw = raw,
                        cachedDetails = cachedDetails,
                        preliminaryType = preliminaryType,
                        preliminaryBucket = rawDomainBucket(preliminaryType),
                        baseTitleKey = MediaUniverseClassifier.normalizeTitleKey(item.name),
                        yearHint = cachedDetails?.year ?: extractYearHint(item),
                        episodeCountHint = epHint,
                        isSeriesLoad = seriesLoad
                    )
                )
            }

            // Group VOD items by normalized base title first to reconcile cross-plugin Movie vs Series conflicts
            val vodByTitle = prepared
                .filter { isVodComparableBucket(it.preliminaryBucket) }
                .groupBy { it.baseTitleKey }

            val canonicalVodBucketByTitle = HashMap<String, String>(vodByTitle.size)
            for ((titleKey, candidates) in vodByTitle) {
                val distinctBuckets = candidates.map { it.preliminaryBucket }.toSet()
                if (distinctBuckets.size <= 1) {
                    canonicalVodBucketByTitle[titleKey] = distinctBuckets.first()
                    continue
                }
                // Keep genuinely distinct adaptations separate only when explicit years differ (> 1 year)
                // AND both movie and series sides carry strong structural proof (e.g. Fargo 1996 film vs Fargo 2014 series)
                val movieYears = candidates.filter { it.preliminaryBucket == "film" }.mapNotNull { it.yearHint }
                val seriesYears = candidates.filter { it.preliminaryBucket == "series" }.mapNotNull { it.yearHint }
                val hasDistinctAdaptationYears = movieYears.isNotEmpty() &&
                    seriesYears.isNotEmpty() &&
                    movieYears.none { my -> seriesYears.any { sy -> kotlin.math.abs(my - sy) <= 1 } }
                val hasProvenMovie = candidates.any {
                    MediaUniverseClassifier.hasStrongMovieEvidence(
                        it.raw.response.type,
                        it.raw.response.name,
                        it.raw.sectionName,
                        it.raw.response.url,
                        it.isSeriesLoad
                    )
                }
                val hasProvenSeries = candidates.any {
                    MediaUniverseClassifier.hasStrongSeriesEvidence(
                        it.raw.response.type,
                        it.raw.response.name,
                        it.raw.sectionName,
                        it.raw.response.url,
                        it.episodeCountHint,
                        it.isSeriesLoad
                    )
                }
                if (hasDistinctAdaptationYears && hasProvenMovie && hasProvenSeries) {
                    continue
                }

                val resolvedBucket = when {
                    "doc" in distinctBuckets -> "doc"
                    "manga" in distinctBuckets -> "manga"
                    "manga_film" in distinctBuckets -> "manga_film"
                    "series" in distinctBuckets && hasProvenSeries -> "series"
                    else -> "film"
                }
                canonicalVodBucketByTitle[titleKey] = resolvedBucket
            }

            val grouped = LinkedHashMap<String, MutableList<PreparedRaw>>()
            for (p in prepared) {
                val finalBucket = if (isVodComparableBucket(p.preliminaryBucket)) {
                    canonicalVodBucketByTitle[p.baseTitleKey] ?: p.preliminaryBucket
                } else {
                    p.preliminaryBucket
                }
                val key = "${finalBucket}::${p.baseTitleKey}"
                grouped.getOrPut(key) { ArrayList() }.add(p)
            }

            val entries = ArrayList<UnifiedCatalogEntry>(grouped.size)
            for ((dedupKey, group) in grouped) {
                val resolvedBucket = dedupKey.substringBefore("::")
                // Prefer sources whose preliminary bucket already matches the resolved canonical bucket
                val sortedGroup = group.sortedWith(
                    compareByDescending<PreparedRaw> { it.preliminaryBucket == resolvedBucket }
                        .thenByDescending { it.raw.isPreferredLanguage }
                        .thenByDescending { !it.raw.response.posterUrl.isNullOrBlank() }
                        .thenByDescending { it.raw.response.score != null }
                )
                val bestPrepared = sortedGroup.first()
                val bestRaw = bestPrepared.raw
                val uniqueSources = sortedGroup
                    .map { it.raw.response }
                    .distinctBy { "${it.apiName.lowercase(Locale.ROOT)}|${it.url}" }

                onSourcesMerged?.invoke(uniqueSources)

                val sectionHints = sortedGroup
                    .map { it.raw.sectionName.trim() }
                    .filter { it.isNotBlank() }
                    .toSet()
                val combinedProviderTypes = sortedGroup.flatMap { it.raw.providerSupportedTypes }.toSet()
                val cachedDetails = sortedGroup.firstNotNullOfOrNull { it.cachedDetails }
                val mergedTags = cachedDetails?.tags.orEmpty()
                val maxEpisodeHint = sortedGroup.mapNotNull { it.episodeCountHint }.maxOrNull()
                val mergedSeriesLoad = sortedGroup.firstNotNullOfOrNull { it.isSeriesLoad }

                val inferred = MediaUniverseClassifier.inferEffectiveType(
                    rawType = cachedDetails?.type ?: bestRaw.response.type,
                    title = bestRaw.response.name,
                    sectionName = sectionHints.joinToString(" "),
                    providerSupportedTypes = combinedProviderTypes,
                    url = bestRaw.response.url,
                    tags = mergedTags,
                    episodeCountHint = maxEpisodeHint,
                    isSeriesLoadResponse = mergedSeriesLoad
                )
                val effectiveType = when (resolvedBucket) {
                    "doc" -> TvType.Documentary
                    "manga" -> if (inferred == TvType.OVA) TvType.OVA else TvType.Anime
                    "manga_film" -> TvType.AnimeMovie
                    "series" -> if (inferred == TvType.Cartoon || inferred == TvType.AsianDrama) inferred else TvType.TvSeries
                    else -> inferred
                }

                val autoUniverses = MediaUniverseClassifier.classifyAllUniverses(
                    type = effectiveType ?: bestRaw.response.type,
                    title = bestRaw.response.name,
                    tags = mergedTags,
                    contentRating = cachedDetails?.contentRating,
                    durationMinutes = cachedDetails?.duration,
                    sectionName = sectionHints.joinToString(" "),
                    providerSupportedTypes = combinedProviderTypes,
                    url = bestRaw.response.url,
                    episodeCountHint = maxEpisodeHint,
                    isSeriesLoadResponse = mergedSeriesLoad
                )
                // EXT-GROUPS : le crible trie le contenu parmi les groupes autorisés
                val universes = MissaExtensionGroups.mergeUniverses(
                    auto = autoUniverses,
                    forcedPerSource = sortedGroup.map { it.raw.forcedUniverses }
                )

                entries.add(
                    UnifiedCatalogEntry(
                        dedupKey = dedupKey,
                        primary = bestRaw.response,
                        sources = uniqueSources,
                        effectiveType = effectiveType,
                        sectionHints = sectionHints,
                        isHorizontalHint = sortedGroup.any { it.raw.isHorizontalSection },
                        universes = universes,
                        details = cachedDetails,
                        cachedTags = mergedTags,
                        cachedContentRating = cachedDetails?.contentRating,
                        cachedDuration = cachedDetails?.duration
                    )
                )
            }

            return entries
        }

        /**
         * Resolves the empty/error banner state for a universe screen.
         * When no plugin/extension is installed yet ([activeProviderCount] == 0), never display
         * a plugin-setup card on any universe page.
         */
        fun resolveEmptyReason(
            effectiveLoading: Boolean,
            hasVisibleRows: Boolean,
            hasActiveFilter: Boolean,
            isOffline: Boolean,
            hasError: Boolean,
            activeProviderCount: Int,
            isDirectProviderLoading: Boolean = false
        ): UniverseEmptyReason? = when {
            effectiveLoading || isDirectProviderLoading || hasVisibleRows -> null
            hasActiveFilter -> UniverseEmptyReason.EMPTY_SEARCH_OR_FILTER
            activeProviderCount == 0 -> null
            isOffline || hasError -> UniverseEmptyReason.OFFLINE_OR_ERROR
            else -> UniverseEmptyReason.EMPTY_UNIVERSE
        }
    }

    private val detailsCache = ConcurrentHashMap<String, LoadResponse>()
    private val sourcesByItemUrl = ConcurrentHashMap<String, List<SearchResponse>>()
    /**
     * PERF-OOM: per (universe, entry) memo of [MediaUniverseClassifier.categorizeForUniverse].
     * projectUniverse() re-runs a dozen regexes per entry on every recompute and it is called
     * for ~2000 entries several times per screen — that showed up as "Skipped 140 frames".
     */
    private val categoryMemo = ConcurrentHashMap<String, List<MissaCategory>>()

    /**
     * Strips the heavy payloads a catalogue row never reads (episodes, recommendations,
     * actors, trailers) from a freshly loaded [LoadResponse] before it is cached.
     * The universe screens only need metadata: tags, duration, rating, year, score, poster.
     */
    private fun trimLoadedDetails(response: LoadResponse): LoadResponse = response.apply {
        when (this) {
            is TvSeriesLoadResponse -> episodes = emptyList()
            is AnimeLoadResponse -> episodes.clear()
        }
        recommendations = null
        actors = null
        if (trailers.isNotEmpty()) trailers = mutableListOf()
    }

    /** Drops cached snapshots nobody points at any more, then hard-caps the map. */
    private fun trimDetailsCache(retain: Set<String> = emptySet()) {
        if (detailsCache.size <= MAX_DETAILS_CACHE) return
        detailsCache.keys.removeIf { key -> key !in retain }
        val overflow = detailsCache.size - MAX_DETAILS_CACHE
        if (overflow > 0) {
            detailsCache.keys.take(overflow).forEach { detailsCache.remove(it) }
        }
    }

    private fun clearCachesForReload() {
        categoryMemo.clear()
        trimDetailsCache()
        // 4.9.5 : cette table n'était jamais vidée et grossissait à chaque récolte (mémoire de
        // l'application qui ne redescendait jamais). La récolte qui commence la remplit à
        // nouveau ; au-delà de 4 000 titres, on repart de zéro.
        if (sourcesByItemUrl.size > 4_000) sourcesByItemUrl.clear()
    }
    private val frozenHeroKeysByUniverse = ConcurrentHashMap<String, List<String>>()

    private val _catalogSnapshot = MutableLiveData(UnifiedCatalogSnapshot())
    val catalogSnapshot: LiveData<UnifiedCatalogSnapshot> = _catalogSnapshot

    private var catalogJob: Job? = null

    /** Extensions changées pendant une récolte : une seule récolte de plus, à la fin. */
    @Volatile
    private var pendingReload = false

    /**
     * Dernière mise en page affichée de chaque univers (vue par défaut, sans recherche ni
     * filtre). Réaffichée immédiatement au retour sur l'univers (4.9.5, écran noir sur TV).
     */
    private val projectionCache = ConcurrentHashMap<String, UniverseScreenProjection>()

    fun cachedProjection(universeId: String): UniverseScreenProjection? = projectionCache[universeId]

    fun rememberProjection(universeId: String, projection: UniverseScreenProjection) {
        projectionCache[universeId] = projection
    }

    /** Titre normalisé d'une diffusion (Sports / TV Direct) et sa vignette. */
    class SportsStream(val text: String, val card: SearchResponse)

    /** Diffusions trouvées pour un match : [bothTeams] = les deux équipes sont citées. */
    class SportsStreamMatch(val streams: List<SearchResponse>, val bothTeams: Boolean)

    /**
     * 4.9.5 : index des diffusions des univers Sports et TV Direct (titres normalisés une seule
     * fois). À appeler hors du fil d'affichage.
     */
    fun sportsStreamIndex(): List<SportsStream> =
        _catalogSnapshot.value?.entries.orEmpty()
            .filter { it.universes.contains("sports") || it.universes.contains("live_tv") }
            // 4.9.8 : seules les sources réglées sur Sports / TV Direct (ou en Auto) donnent des
            // diffusions de match (voir MissaExtensionGroups.restrictToUniverse).
            .mapNotNull { MissaExtensionGroups.restrictToUniverse(it, setOf("sports", "live_tv")) }
            .map { e ->
                SportsStream(
                    " " + MissaTrending.normalize(e.primary.name + " " + e.sectionHints.joinToString(" ")) + " ",
                    e.primary
                )
            }

    private val sportsStopWords = setOf(
        "fc", "cf", "sc", "ac", "afc", "club", "de", "la", "le", "real", "city", "united", "sporting", "the", "vs"
    )

    private fun sportsTokens(name: String?): List<String> =
        MissaTrending.normalize(name ?: "").split(' ').filter { it.length >= 3 && it !in sportsStopWords }

    /**
     * Diffusions d'un match, de la meilleure à la moins bonne : les deux équipes citées passent
     * avant une seule ; pour un match en cours, un titre « live » passe avant un titre « upcoming ».
     */
    fun matchSportsStreams(match: MissaSportsSchedule.Match, index: List<SportsStream>): SportsStreamMatch {
        if (index.isEmpty()) return SportsStreamMatch(emptyList(), false)
        val groups: List<List<String>> = if (match.isTeamMatch) {
            listOf(
                (sportsTokens(match.home?.name) + sportsTokens(match.home?.shortName)).distinct(),
                (sportsTokens(match.away?.name) + sportsTokens(match.away?.shortName)).distinct()
            ).filter { it.isNotEmpty() }
        } else {
            listOf(sportsTokens(match.title).take(3))
        }.filter { it.isNotEmpty() }
        if (groups.isEmpty()) return SportsStreamMatch(emptyList(), false)
        val live = match.state == MissaSportsSchedule.State.LIVE
        data class Scored(val hits: Int, val bonus: Int, val card: SearchResponse)
        val scored = index.mapNotNull { st ->
            val hits = groups.count { g -> g.any { t -> st.text.contains(" $t ") } }
            if (hits == 0) return@mapNotNull null
            var bonus = 0
            if (st.text.contains(" live ")) bonus += if (live) 2 else 1
            if (st.text.contains(" upcoming ")) bonus -= if (live) 2 else 0
            Scored(hits, bonus, st.card)
        }
        val best = scored.maxOfOrNull { it.hits } ?: return SportsStreamMatch(emptyList(), false)
        val both = match.isTeamMatch && best >= 2
        // Une seule équipe citée : on ne garde que si c'est tout ce qu'on a (diffusions possibles).
        val kept = scored.filter { it.hits == best }
            .sortedByDescending { it.bonus }
            .map { it.card }
            .distinctBy { it.url }
            .take(8)
        return SportsStreamMatch(kept, both || !match.isTeamMatch)
    }

    // --- 4.9.5 : chargement univers par univers -------------------------------------------
    //
    // Avant, à chaque ouverture de l'application (Android l'ayant souvent fermée entre-temps),
    // tout le catalogue était retraité : 39 extensions relues, milliers de titres retriés,
    // fiches détaillées retéléchargées. L'application ramait à chaque retour.
    // Maintenant :
    //  1. ce qui est gardé sur l'appareil s'affiche et reste tant que c'est récent
    //     ([catalogFreshnessMs] : 6 h en Wi-Fi, 12 h en données mobiles) ;
    //  2. un rechargement ne retélécharge que les extensions de l'univers affiché ; les
    //     autres sont reprises telles quelles depuis leur copie (ou attendent qu'on ouvre
    //     leur univers) ; changer d'univers interrompt le chargement en cours ;
    //  4. Sports et TV Direct : copies de 30 min (liens des matchs du jour) ; tirer pour
    //     actualiser recharge tout de suite l'univers affiché.

    /** Univers affiché (celui dont les extensions sont rechargées en priorité). */
    @Volatile
    private var focusUniverse: String = "home"

    /** Univers de la récolte en cours. */
    @Volatile
    private var jobFocus: String = "home"

    private val liveUniverses = setOf("sports", "live_tv")

    private fun catalogFreshnessMs(): Long =
        if (MissaDataUsage.isMetered(context)) 12L * 3_600_000L else 6L * 3_600_000L

    private val liveFreshnessMs = 30L * 60_000L

    /** Univers d'une extension : choix de l'utilisateur ou de la configuration, sinon ses types. */
    private fun providerUniverses(api: MainAPI): Set<String> {
        MissaExtensionGroups.resolveForApi(api)?.takeIf { it.isNotEmpty() }?.let { return it }
        val t = api.supportedTypes
        val out = HashSet<String>()
        if (t.any { it == TvType.Movie || it == TvType.AnimeMovie || it == TvType.Torrent }) out.add("films")
        if (t.any { it == TvType.TvSeries || it == TvType.Anime || it == TvType.AsianDrama || it == TvType.Cartoon || it == TvType.OVA }) out.add("series")
        if (TvType.Live in t) {
            out.add("live_tv")
            out.add("sports")
        }
        if (TvType.Documentary in t) out.add("documentaries")
        if (out.isEmpty()) out.add("films")
        return out
    }

    /** L'extension nourrit-elle l'univers [focus] ? L'accueil les montre toutes. */
    private fun isInFocus(api: MainAPI, focus: String): Boolean {
        if (focus == "home") return true
        val u = providerUniverses(api)
        return focus in u || (focus in liveUniverses && u.any { it in liveUniverses })
    }

    /** Âge maximal accepté de la copie d'une extension pour cette récolte. */
    private fun maxAgeFor(api: MainAPI, focus: String, refetchOnline: Boolean): Long = when {
        !isInFocus(api, focus) -> Long.MAX_VALUE / 4 // hors de l'univers affiché : sa copie, quel que soit son âge
        refetchOnline -> 0L
        focus in liveUniverses && providerUniverses(api).any { it in liveUniverses } -> liveFreshnessMs
        else -> catalogFreshnessMs()
    }

    private val catalogSignatureKey = "missa_catalog_signature_v1"

    private fun savedCatalogSignature(): String? = runCatching { getKey<String>(catalogSignatureKey) }.getOrNull()

    /**
     * L'écran d'un univers vient de s'afficher. Si une récolte tourne pour un autre univers,
     * elle est interrompue (ce qui a déjà été lu reste gardé) ; puis l'univers affiché n'est
     * rechargé que si ses copies ont dépassé leur âge.
     */
    fun onUniverseVisible(universeId: String) {
        val previous = focusUniverse
        focusUniverse = universeId
        if (catalogJob?.isActive == true && jobFocus != "home" && jobFocus != universeId && previous != universeId) {
            Log.i(TAG, "Leaving $jobFocus for $universeId: harvest paused")
            catalogJob?.cancel()
        }
        ensureCatalogLoaded(forceReload = false)
    }

    /** Liste des titres de l'heure (TMDB), relue toutes les 12 h au plus (4.9.5). */
    private var trendingJob: Job? = null

    private fun refreshTrendingInBackground() {
        if (trendingJob?.isActive == true) return
        if (!MissaAppState.hasUsableNetwork(context)) return
        trendingJob = viewModelScope.launch {
            val changed = runCatching { MissaTrending.refreshIfNeeded() }.getOrDefault(false)
            if (!changed) return@launch
            // Nouvelle liste : le bandeau et les rangées sont recalculés dans le nouvel ordre.
            frozenHeroKeysByUniverse.remove("home")
            frozenHeroKeysByUniverse.remove("films")
            frozenHeroKeysByUniverse.remove("series")
            _catalogSnapshot.value?.let { snap ->
                if (snap.entries.isNotEmpty()) _catalogSnapshot.value = snap.copy(entries = ArrayList(snap.entries))
            }
        }
    }

    /** Attente des extensions au démarrage (une seule à la fois). */
    private var pluginWaitJob: Job? = null
    private var lastLoadedProviderSignature: String = ""

    /** Launch seed already used to re-roll the Musiques rows (FRESH-01). */
    @Volatile
    private var musicRotationLaunchSeed: Long = Long.MIN_VALUE

    // Extensions (re)chargées : la récolte est refaite, mais chaque extension déjà lue
    // récemment est reprise de sa copie (MissaMainPageCache) au lieu d'être retéléchargée.
    private val onPluginsLoadedListener: (Boolean) -> Unit = { force ->
        ensureCatalogLoaded(forceReload = force, refetchOnline = false)
    }
    private val onMainPluginsLoadedListener: (Boolean) -> Unit = {
        ensureCatalogLoaded(forceReload = false)
    }
    private val onReloadHomeListener: (Boolean) -> Unit = {
        ensureCatalogLoaded(forceReload = true, refetchOnline = false)
    }
    private val onBookmarksUpdatedListener: (Boolean) -> Unit = {
        refreshResumeWatching()
    }

    /**
     * 4.9.8 : application cachée ou mémoire basse (MissaMemoryTrim) : les fiches lues pour
     * l'enrichissement et les tris mémorisés sont vidés. Ils se recalculent au besoin ; le
     * catalogue affiché, lui, est gardé (pas d'écran vide au retour).
     */
    private val memoryTrimListener: (MissaMemoryTrim.Level) -> Unit = { level ->
        categoryMemo.clear()
        if (level == MissaMemoryTrim.Level.FULL || catalogJob?.isActive != true) detailsCache.clear()
    }

    init {
        MissaMemoryTrim.register(memoryTrimListener)
        MainActivity.afterPluginsLoadedEvent += onPluginsLoadedListener
        MainActivity.mainPluginsLoadedEvent += onMainPluginsLoadedListener
        MainActivity.reloadHomeEvent += onReloadHomeListener
        MainActivity.bookmarksUpdatedEvent += onBookmarksUpdatedListener
        // PERF A6 : à froid, l'un des trois refreshes ci-dessous était forcé (FRESH-01
        // consommait un ticket de lancement pour re-télécharger intégralement les catalogues
        // YouTube), et les deux autres aussi, en plus du harvest des ~28 providers lancé
        // juste après par hydrateDiskCacheAndLoad(). Le démarrage empilait donc trois
        // téléchargements réseau concurrents de la moisson.
        //
        // On laisse chaque manager décider : ils ne vont sur le réseau que si leur cache a
        // expiré. Un refresh forcé reste déclenché par l'utilisateur (pull-to-refresh,
        // reloadHomeEvent) ou après installation d'une extension.
        if (MissaDeviceProfile.isLowRam(context)) {
            // Appareil léger : l'accueil s'affiche d'abord, puis les quatre catalogues se
            // mettent à jour l'un après l'autre (et non plus tous en même temps).
            viewModelScope.launch {
                delay(LOW_RAM_STARTUP_DELAY_MS)
                val steps: List<suspend () -> Unit> = listOf(
                    { DirectPodcastPlayerManager.refreshRemotePresetsIfNeeded() },
                    { DirectRadioPlayerManager.refreshRemotePresetsIfNeeded() },
                    { DirectKidsPlayerManager.refreshRemoteVideosIfNeeded() },
                    { DirectDocsPlayerManager.refreshRemoteVideosIfNeeded() },
                    { DirectMusicPlayerManager.refreshRemoteTracksIfNeeded() }
                )
                for (step in steps) {
                    try {
                        step()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (e: Exception) {
                        Log.w(TAG, "Startup refresh failed: ${e.message}")
                    }
                }
            }
        } else {
            viewModelScope.launch {
                DirectRadioPlayerManager.refreshRemotePresetsIfNeeded()
            }
            viewModelScope.launch {
                DirectMusicPlayerManager.refreshRemoteTracksIfNeeded()
            }
            viewModelScope.launch {
                DirectKidsPlayerManager.refreshRemoteVideosIfNeeded()
            }
            viewModelScope.launch {
                DirectDocsPlayerManager.refreshRemoteVideosIfNeeded()
            }
            viewModelScope.launch {
                DirectPodcastPlayerManager.refreshRemotePresetsIfNeeded()
            }
        }
        hydrateDiskCacheAndLoad()
    }

    /**
     * 4.9.8 : titres du catalogue proches d'une fiche (repli des « Contenus similaires »
     * quand l'extension n'en fournit pas). Voir MissaSimilar.
     */
    fun similarTitles(title: String, type: TvType?, tags: List<String>, limit: Int = 18): List<SearchResponse> =
        MissaSimilar.fromCatalog(_catalogSnapshot.value?.entries.orEmpty(), title, type, tags, limit)

    override fun onCleared() {
        // PERF A3 : sans cela les threads de projection survivent au ViewModel.
        projectionExecutor.shutdownNow()
        MissaMemoryTrim.unregister(memoryTrimListener)
        MainActivity.afterPluginsLoadedEvent -= onPluginsLoadedListener
        MainActivity.mainPluginsLoadedEvent -= onMainPluginsLoadedListener
        MainActivity.reloadHomeEvent -= onReloadHomeListener
        MainActivity.bookmarksUpdatedEvent -= onBookmarksUpdatedListener
        super.onCleared()
    }

    private fun hydrateDiskCacheAndLoad() {
        viewModelScope.launch {
            val cached = loadCatalogFromDiskCache()
            val resume = loadResumeListSafe()
            if (cached != null && cached.first.isNotEmpty() && (_catalogSnapshot.value?.entries.isNullOrEmpty())) {
                _catalogSnapshot.value = UnifiedCatalogSnapshot(
                    isLoading = true,
                    hasError = false,
                    isOffline = !isNetworkConnected(),
                    activeProviderCount = countActiveProviders(),
                    entries = cached.first,
                    resumeWatching = resume,
                    updatedAtMs = cached.second,
                    isFromDiskCache = true
                )
            }
            ensureCatalogLoaded(forceReload = false)
        }
    }

    fun refreshResumeWatching() {
        viewModelScope.launch {
            val resume = loadResumeListSafe()
            val current = _catalogSnapshot.value ?: UnifiedCatalogSnapshot()
            _catalogSnapshot.value = current.copy(resumeWatching = resume)
        }
    }

    // --- Resume Watching Management (HOME-11) ---

    /**
     * HOME-11, corrigé : la clé de stockage d'un « Reprendre » est le **parentId**.
     * [DataStoreHelper.ResumeWatchingResult.id] est l'id de l'épisode (et il peut être null) :
     * supprimer avec l'id ne supprimait aucune clé, donc le dialogue se fermait et la carte
     * restait là. On prend maintenant l'item entier pour que la confusion soit impossible.
     */
    fun removeSingleResumeItem(item: DataStoreHelper.ResumeWatchingResult): DownloadObjects.ResumeWatching? {
        val parentId = item.parentId ?: return null
        val snapshot = DataStoreHelper.getLastWatched(parentId)
        DataStoreHelper.removeLastWatched(parentId)
        refreshResumeWatching()
        return snapshot
    }

    fun restoreResumeItem(saved: DownloadObjects.ResumeWatching) {
        DataStoreHelper.setLastWatched(
            parentId = saved.parentId,
            episodeId = saved.episodeId,
            episode = saved.episode,
            season = saved.season,
            isFromDownload = saved.isFromDownload,
            updateTime = saved.updateTime
        )
        refreshResumeWatching()
    }

    fun clearResumeItems(items: List<DataStoreHelper.ResumeWatchingResult>) {
        items.forEach { item ->
            // même piège qu'au-dessus : item.id est l'id de l'épisode, pas la clé
            DataStoreHelper.removeLastWatched(item.parentId)
        }
        refreshResumeWatching()
    }

    // --- Preferred Source per Title (HOME-12) ---

    fun getAlternateSourcesFor(card: SearchResponse): List<SearchResponse> {
        return sourcesByItemUrl[itemIdentity(card)] ?: listOf(card)
    }

    fun resolvePreferredCard(card: SearchResponse, allSources: List<SearchResponse> = getAlternateSourcesFor(card)): SearchResponse {
        if (allSources.size <= 1) return card
        val key = PREF_PREFERRED_SOURCE_PREFIX + MediaUniverseClassifier.normalizeTitleKey(card.name)
        val preferredApi = getKey<String>(key)
        return allSources.firstOrNull { it.apiName.equals(preferredApi, ignoreCase = true) } ?: card
    }

    fun rememberPreferredSource(card: SearchResponse) {
        val key = PREF_PREFERRED_SOURCE_PREFIX + MediaUniverseClassifier.normalizeTitleKey(card.name)
        setKey(key, card.apiName)
    }

    // --- Recent Searches (HOME-07) ---

    fun getRecentSearches(): List<String> = runCatching {
        getKey<Array<String>>(PREF_RECENT_SEARCHES)?.toList().orEmpty()
    }.getOrDefault(emptyList())

    fun recordRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        val updated = getRecentSearches().toMutableList().apply {
            removeAll { it.equals(trimmed, ignoreCase = true) }
            add(0, trimmed)
        }.take(8)
        setKey(PREF_RECENT_SEARCHES, updated.toTypedArray())
    }

    fun clearRecentSearches() {
        setKey(PREF_RECENT_SEARCHES, emptyArray<String>())
    }

    // --- Live TV Favorites & Last Channel Zapping (FLOW-02) ---

    fun favoriteLiveUrls(): Set<String> = runCatching {
        getKey<Array<String>>(PREF_FAVORITE_LIVE_URLS)?.toSet().orEmpty()
    }.getOrDefault(emptySet())

    fun isFavoriteLiveChannel(url: String): Boolean = favoriteLiveUrls().contains(url)

    fun toggleFavoriteLiveChannel(url: String): Boolean {
        val mutable = favoriteLiveUrls().toMutableSet()
        val added = if (mutable.contains(url)) {
            mutable.remove(url)
            false
        } else {
            mutable.add(url)
            true
        }
        setKey(PREF_FAVORITE_LIVE_URLS, mutable.toTypedArray())
        return added
    }

    fun recordLastLiveChannel(card: SearchResponse) {
        setKey(PREF_LAST_LIVE_URL, card.url)
    }

    fun getLastLiveChannelUrl(): String? = getKey<String>(PREF_LAST_LIVE_URL)

    // --- Catalog Harvesting & Enrichment ---

    /**
     * [forceReload] : refaire la récolte même si le catalogue affiché est récent.
     * [refetchOnline] : ignorer les copies gardées sur l'appareil et tout retélécharger
     * (seulement quand l'utilisateur tire pour actualiser). Sans lui, une extension lue depuis
     * moins de [MissaDataUsage.CATALOGUE] n'est pas réinterrogée.
     *
     * DATA-01 : les catalogues Radio, Musique, Enfants, Documentaires et Podcasts ne sont plus
     * retéléchargés ici à chaque rechargement (ils l'étaient aussi quand une extension se
     * rechargeait) : chaque écran les actualise lui-même quand on tire pour actualiser.
     */
    fun ensureCatalogLoaded(forceReload: Boolean = false, refetchOnline: Boolean = forceReload) {
        if (forceReload) {
            frozenHeroKeysByUniverse.clear()
            // Force the next projection to re-roll the promoted YouTube cards (FRESH-01).
            musicRotationLaunchSeed = Long.MIN_VALUE
        }
        refreshTrendingInBackground()
        val current = _catalogSnapshot.value ?: UnifiedCatalogSnapshot()
        val now = System.currentTimeMillis()
        val providerSignature = computeProviderSignature()

        if (!forceReload && catalogJob?.isActive == true) {
            // Une récolte est en cours : on la laisse finir au lieu de l'annuler et de tout
            // recommencer. Si les extensions ont changé entre-temps, une seule nouvelle récolte
            // suivra (voir la fin de la tâche).
            if (providerSignature != lastLoadedProviderSignature) pendingReload = true
            return
        }

        if (!forceReload &&
            current.entries.isNotEmpty() &&
            !current.isFromDiskCache &&
            providerSignature == lastLoadedProviderSignature &&
            // Sports / TV Direct : on vérifie quand même l'âge (30 min) de leurs copies.
            focusUniverse !in liveUniverses &&
            // 4.9.5 : catalogue gardé 6 h (Wi-Fi) ou 12 h (données mobiles) avant d'être
            // retraité ; avant, il l'était à chaque retour, avec gels et processeur saturé.
            now - current.updatedAtMs < catalogFreshnessMs()
        ) {
            refreshResumeWatching()
            return
        }

        lastLoadedProviderSignature = providerSignature
        catalogJob?.cancel()
        val focus = focusUniverse
        jobFocus = focus
        catalogJob = viewModelScope.launch {
            val existingEntries = _catalogSnapshot.value?.entries.orEmpty()
            val resume = loadResumeListSafe()
            val online = isNetworkConnected()

            var progressivePublisher: Job? = null
            try {
                clearCachesForReload()
                // 4.9.5 : extensions en échec à chaque fois mises de côté un temps (voir
                // MissaMainPageHealth). « Tirer pour actualiser » (refetchOnline) les réessaie.
                val allSelected = selectProvidersForCatalog(requireMainPage = true)
                val selectedProviders = if (refetchOnline) allSelected else {
                    val now0 = System.currentTimeMillis()
                    allSelected.filterNot { MissaMainPageHealth.shouldSkip(it.first.name, now0) }
                }
                if (selectedProviders.size < allSelected.size) {
                    Log.i(
                        TAG,
                        "Providers set aside after repeated failures: " +
                            (allSelected - selectedProviders.toSet()).joinToString { it.first.name }
                    )
                }
                // 4.9.5 : extensions encore en cours de chargement et catalogue déjà affiché
                // (copie de l'appareil) : on attend qu'elles soient toutes là au lieu de
                // lancer une récolte partielle, relancée à chaque lot.
                if (!forceReload && existingEntries.isNotEmpty() && !PluginManager.loadedLocalPlugins &&
                    selectedProviders.isNotEmpty()
                ) {
                    lastLoadedProviderSignature = ""
                    if (pluginWaitJob?.isActive != true) {
                        pluginWaitJob = viewModelScope.launch {
                            repeat(40) {
                                delay(3_000)
                                if (PluginManager.loadedLocalPlugins) {
                                    ensureCatalogLoaded(forceReload = false)
                                    return@launch
                                }
                            }
                        }
                    }
                    return@launch
                }

                // 4.9.5 : rien à recharger pour l'univers affiché (mêmes extensions que lors de
                // la dernière récolte, copies encore récentes) : le catalogue gardé reste affiché,
                // sans retraitement.
                if (!forceReload && existingEntries.isNotEmpty() && selectedProviders.isNotEmpty() &&
                    providerSignature == savedCatalogSignature()
                ) {
                    val ctx0 = context
                    val stale = selectedProviders.map { it.first }.filter { api ->
                        if (!isInFocus(api, focus)) return@filter false
                        val age = MissaMainPageCache.ageMs(ctx0, api.name)
                        age == null || age >= maxAgeFor(api, focus, refetchOnline = false)
                    }
                    if (stale.isEmpty()) {
                        Log.i(TAG, "Catalog kept: focus=$focus, every copy still fresh")
                        val snap = _catalogSnapshot.value ?: current
                        _catalogSnapshot.value = snap.copy(
                            isLoading = false,
                            isFromDiskCache = false,
                            resumeWatching = resume
                        )
                        return@launch
                    }
                    Log.i(TAG, "Catalog reload for $focus: ${stale.size} stale (${stale.joinToString { it.name }})")
                }

                // 4.9.8 : la mémoire vive ne garde que les copies des extensions de cette récolte.
                MissaMainPageCache.retainInMemory(selectedProviders.map { it.first.name }.toSet())
                val activeCount = countActiveProviders()
                val totalSelected = selectedProviders.size
                Log.i(
                    TAG,
                    "Catalog load start: focus=$focus activeApis=$activeCount selected=$totalSelected " +
                        "(${selectedProviders.joinToString { it.first.name }}) online=$online"
                )

                _catalogSnapshot.value = UnifiedCatalogSnapshot(
                    isLoading = true,
                    hasError = false,
                    isOffline = !online,
                    activeProviderCount = activeCount,
                    loadedProvidersCount = 0,
                    totalProvidersCount = totalSelected,
                    entries = existingEntries,
                    resumeWatching = resume,
                    updatedAtMs = if (existingEntries.isNotEmpty()) current.updatedAtMs else now
                )

                if (selectedProviders.isEmpty()) {
                    // Au démarrage, les extensions ne sont pas encore chargées : aucune n'est
                    // sélectionnée. Avant, le catalogue gardé sur l'appareil (affiché tout de
                    // suite par hydrateDiskCacheAndLoad) était alors effacé, et l'accueil restait
                    // noir jusqu'à la fin du chargement des extensions. On le garde affiché ;
                    // la récolte reprendra quand les extensions seront prêtes.
                    val pluginsStillLoading = !PluginManager.loadedLocalPlugins
                    _catalogSnapshot.value = UnifiedCatalogSnapshot(
                        isLoading = pluginsStillLoading,
                        hasError = false,
                        isOffline = !online,
                        activeProviderCount = activeCount,
                        loadedProvidersCount = 0,
                        totalProvidersCount = 0,
                        entries = existingEntries,
                        resumeWatching = resume,
                        updatedAtMs = if (existingEntries.isNotEmpty()) current.updatedAtMs else now,
                        isFromDiskCache = existingEntries.isNotEmpty()
                    )
                    // Signature vide : le prochain chargement d'extensions relance la récolte.
                    lastLoadedProviderSignature = ""
                    // Et si l'événement « extensions chargées » arrive avant cet écran (ou se
                    // perd), on vérifie nous-mêmes toutes les 3 s pendant 2 min au plus : avant,
                    // l'accueil pouvait attendre près d'une minute (rapport 4.9.5, téléphone).
                    if (pluginsStillLoading && pluginWaitJob?.isActive != true) {
                        pluginWaitJob = viewModelScope.launch {
                            repeat(40) {
                                delay(3_000)
                                if (countActiveProviders() > 0) {
                                    ensureCatalogLoaded(forceReload = false)
                                    return@launch
                                }
                            }
                        }
                    }
                    return@launch
                }

                if (!online && existingEntries.isEmpty()) {
                    _catalogSnapshot.value = UnifiedCatalogSnapshot(
                        isLoading = false,
                        hasError = true,
                        isOffline = true,
                        activeProviderCount = activeCount,
                        loadedProvidersCount = 0,
                        totalProvidersCount = totalSelected,
                        entries = emptyList(),
                        resumeWatching = resume,
                        updatedAtMs = System.currentTimeMillis()
                    )
                    return@launch
                }

                val completedCounter = AtomicInteger(0)
                val preferredWave = selectedProviders.filter { it.second }.map { it.first }
                val secondaryWave = selectedProviders.filterNot { it.second }.map { it.first }

                val harvested = ArrayList<RawHarvestedItem>(256)

                // MISSA : affichage progressif. Toutes les extensions compatibles sont
                // cumulées (jusqu'à 40) : attendre la plus lente avant d'afficher quoi que ce
                // soit pouvait prendre près de 2 minutes (40 extensions, 5 à la fois, 14 s
                // de délai chacune). Le catalogue se remplit maintenant au fil des réponses,
                // toutes les 2 secondes, dès la première extension qui répond.
                val liveItems = java.util.Collections.synchronizedList(ArrayList<RawHarvestedItem>(256))
                val onItems: (List<RawHarvestedItem>) -> Unit = { items -> liveItems.addAll(items) }
                var publishedRaw = 0
                progressivePublisher = launch {
                    var publishCount = 0
                    while (true) {
                        // 4.9.5 : chaque affichage intermédiaire retrie TOUT ce qui a été reçu.
                        // Les 3 premiers vont vite (écran rempli tout de suite), ensuite toutes
                        // les 5 s seulement : sur téléphone, 40 extensions retriées toutes les
                        // 2 s faisaient monter le processeur à 500 % et la mémoire de 200 Mo.
                        delay(if (publishCount < 3) PROGRESSIVE_PUBLISH_MS else 5_000L)
                        // Rien à afficher application cachée (écran éteint) : on attend.
                        if (!MissaAppState.isForeground) continue
                        val copy = synchronized(liveItems) { ArrayList(liveItems) }
                        if (copy.size == publishedRaw) continue
                        publishedRaw = copy.size
                        publishCount++
                        val partial = withContext(Dispatchers.Default) { normalizeAndDeduplicate(copy) }
                        // Un catalogue déjà affiché (cache) n'est remplacé que par plus riche.
                        if (partial.isEmpty() || partial.size < existingEntries.size) continue
                        _catalogSnapshot.value = UnifiedCatalogSnapshot(
                            isLoading = true,
                            hasError = false,
                            isOffline = false,
                            activeProviderCount = activeCount,
                            loadedProvidersCount = completedCounter.get(),
                            totalProvidersCount = totalSelected,
                            entries = partial,
                            resumeWatching = resume,
                            updatedAtMs = System.currentTimeMillis()
                        )
                    }
                }

                if (preferredWave.isNotEmpty()) {
                    harvested.addAll(
                        harvestProvidersMainPages(preferredWave, isPreferred = true, maxAgeFor = { maxAgeFor(it, focus, refetchOnline) }, deferIfNoCopy = { !isInFocus(it, focus) }, onProviderItems = onItems) {
                            val done = completedCounter.incrementAndGet()
                            val prev = _catalogSnapshot.value ?: return@harvestProvidersMainPages
                            _catalogSnapshot.postValue(
                                prev.copy(
                                    loadedProvidersCount = done,
                                    totalProvidersCount = totalSelected
                                )
                            )
                        }
                    )
                    if (harvested.isNotEmpty() && secondaryWave.isNotEmpty()) {
                        // PERF A2 : la déduplication de ~2000 entrées prend ~0,5-1 s. Fait
                        // sur le Main, c'est un freeze garanti à la fin de la 1re vague.
                        val quickEntries = withContext(Dispatchers.Default) {
                            normalizeAndDeduplicate(harvested)
                        }
                        _catalogSnapshot.value = UnifiedCatalogSnapshot(
                            isLoading = true,
                            hasError = false,
                            isOffline = false,
                            activeProviderCount = activeCount,
                            loadedProvidersCount = completedCounter.get(),
                            totalProvidersCount = totalSelected,
                            entries = quickEntries,
                            resumeWatching = resume,
                            updatedAtMs = System.currentTimeMillis()
                        )
                        // CRASH-01: persist this partial harvest immediately. When the process
                        // is killed during the secondary wave or the enrichment — which only
                        // happens on a cold start, when no snapshot exists yet — the next launch
                        // still boots from disk instead of harvesting everything again from
                        // scratch. That is why the app used to need two or three attempts.
                        if (quickEntries.isNotEmpty()) {
                            saveCatalogToDiskCache(quickEntries, System.currentTimeMillis())
                        }
                    }
                }
                if (secondaryWave.isNotEmpty()) {
                    harvested.addAll(
                        harvestProvidersMainPages(secondaryWave, isPreferred = false, maxAgeFor = { maxAgeFor(it, focus, refetchOnline) }, deferIfNoCopy = { !isInFocus(it, focus) }, onProviderItems = onItems) {
                            val done = completedCounter.incrementAndGet()
                            val prev = _catalogSnapshot.value ?: return@harvestProvidersMainPages
                            _catalogSnapshot.postValue(
                                prev.copy(
                                    loadedProvidersCount = done,
                                    totalProvidersCount = totalSelected
                                )
                            )
                        }
                    )
                }

                progressivePublisher?.cancelAndJoin()

                // PERF A2 : idem, sur le rendu complet.
                val baseEntries = withContext(Dispatchers.Default) {
                    normalizeAndDeduplicate(harvested)
                }
                if (harvested.isEmpty() || baseEntries.isEmpty()) {
                    // Every provider is harvested inside per-provider try/catch + withTimeoutOrNull,
                    // so a total miss is silent. Surface it: zero here means getMainPage() failed,
                    // returned no sections, or exceeded PROVIDER_MAINPAGE_TIMEOUT_MS for all providers.
                    Log.w(
                        TAG,
                        "Catalog harvest produced nothing: rawItems=${harvested.size} entries=${baseEntries.size} " +
                            "selected=$totalSelected activeApis=$activeCount"
                    )
                } else {
                    val perUniverse = MissaUniverses.HUB_SHORTCUTS
                        .associate { it.id to baseEntries.count { entry -> entry.universes.contains(it.id) } }
                        .filterValues { count -> count > 0 }
                    Log.i(
                        TAG,
                        "Catalog harvest ok: rawItems=${harvested.size} entries=${baseEntries.size} " +
                            "perUniverse=$perUniverse"
                    )
                }
                val finalEntriesIfEmpty = if (baseEntries.isEmpty() && existingEntries.isNotEmpty()) {
                    existingEntries
                } else {
                    baseEntries
                }
                val hasHarvestError = baseEntries.isEmpty() && activeCount > 0 && !isNetworkConnected()
                val updatedAt = System.currentTimeMillis()

                _catalogSnapshot.value = UnifiedCatalogSnapshot(
                    isLoading = false,
                    hasError = hasHarvestError,
                    isOffline = !isNetworkConnected(),
                    activeProviderCount = activeCount,
                    loadedProvidersCount = totalSelected,
                    totalProvidersCount = totalSelected,
                    entries = finalEntriesIfEmpty,
                    resumeWatching = resume,
                    updatedAtMs = updatedAt
                )

                if (baseEntries.isNotEmpty()) {
                    saveCatalogToDiskCache(baseEntries, updatedAt)
                    val ctx = context
                    // Appareil léger : moins de fiches détaillées (chacune est un objet lourd).
                    val dataSaver = ctx != null &&
                        (MissaUiFactory.isDataSaverActive(ctx) || MissaDeviceProfile.isLowRam(ctx))
                    // CRASH-01: never start allocating one LoadResponse per card when the
                    // harvest has already eaten the heap — the catalogue still renders from the
                    // raw harvest, it just gets fewer enriched tags on this pass.
                    val enriched = if (hasEnrichmentHeadroom()) {
                        enrichEntriesWithDetails(
                            baseEntries,
                            // DATA-01 : sur données mobiles, le bandeau garde l'affiche seule
                            // plutôt que de télécharger 6 fiches complètes à chaque ouverture.
                            maxHero = when {
                                MissaDataUsage.isMetered(ctx) -> 0
                                dataSaver -> 3
                                else -> MAX_HERO_ENRICH
                            },
                            maxClassifier = if (dataSaver) 16 else MAX_CLASSIFIER_ENRICH
                        )
                    } else {
                        Log.w(
                            TAG,
                            "Enrichment skipped: only ${freeHeapMb()}MB of heap left " +
                                "(need ${MIN_FREE_MEMORY_FOR_ENRICHMENT / (1024 * 1024)}MB)"
                        )
                        baseEntries
                    }
                    val enrichedAt = System.currentTimeMillis()
                    saveCatalogToDiskCache(enriched, enrichedAt)
                    _catalogSnapshot.value = UnifiedCatalogSnapshot(
                        isLoading = false,
                        hasError = false,
                        isOffline = false,
                        activeProviderCount = activeCount,
                        loadedProvidersCount = totalSelected,
                        totalProvidersCount = totalSelected,
                        entries = enriched,
                        resumeWatching = loadResumeListSafe(),
                        updatedAtMs = enrichedAt
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (oom: OutOfMemoryError) {
                // CRASH-01: OutOfMemoryError is an Error, not an Exception, so it escaped the
                // catch below and killed the whole app — always on a cold start, because that
                // is the only launch that has no disk snapshot and harvests everything at once.
                // Keep whatever the harvest already produced instead of dying.
                Log.e(
                    TAG,
                    "Catalog load ran out of memory, keeping " +
                        "${_catalogSnapshot.value?.entries?.size ?: 0} harvested entries",
                    oom
                )
                publishHarvestFallback(resume)
            } catch (e: Exception) {
                // Was a bare catch(_) - a crashing catalog load looked exactly like an empty one.
                Log.e(TAG, "Catalog load failed, keeping ${_catalogSnapshot.value?.entries?.size ?: 0} cached entries", e)
                publishHarvestFallback(resume)
            } finally {
                // Jamais de publication partielle après la fin (ou l'échec) de la récolte.
                progressivePublisher?.cancel()
                if (pendingReload) {
                    pendingReload = false
                    // Après la fin de cette tâche (le finally s'exécute encore à l'intérieur).
                    viewModelScope.launch { ensureCatalogLoaded(forceReload = false) }
                }
            }
        }
    }

    /**
     * CRASH-01: after a failed harvest, show whatever is already in the snapshot instead of
     * blanking the screen (or the process, for an OutOfMemoryError).
     */
    private fun publishHarvestFallback(resumeWatching: List<DataStoreHelper.ResumeWatchingResult>) {
        val fallback = _catalogSnapshot.value?.entries.orEmpty()
        _catalogSnapshot.value = UnifiedCatalogSnapshot(
            isLoading = false,
            hasError = fallback.isEmpty(),
            isOffline = !isNetworkConnected(),
            activeProviderCount = countActiveProviders(),
            entries = fallback,
            resumeWatching = resumeWatching,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    /** Free heap in MB, for the CRASH-01 guards and their logs. */
    private fun freeHeapMb(): Long {
        val runtime = Runtime.getRuntime()
        return (runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())) / (1024 * 1024)
    }

    private fun hasEnrichmentHeadroom(): Boolean = freeHeapMb() * 1024 * 1024 >= MIN_FREE_MEMORY_FOR_ENRICHMENT

    suspend fun searchUnified(
        query: String,
        onProgress: ((done: Int, total: Int) -> Unit)? = null
    ): List<UnifiedCatalogEntry> {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return _catalogSnapshot.value?.entries.orEmpty()

        val providers = selectProvidersForCatalog(requireMainPage = false)
            .take(MAX_PROVIDERS_TO_HARVEST)
        if (providers.isEmpty()) return emptyList()

        val total = providers.size
        val doneCounter = AtomicInteger(0)
        onProgress?.invoke(0, total)

        val semaphore = Semaphore(MissaDeviceProfile.parallelism(normal = 6, light = 3))
        val rawResults = coroutineScope {
            providers.map { (api, isPreferred) ->
                async(Dispatchers.IO) {
                    val items = semaphore.withPermit {
                        withTimeoutOrNull(SEARCH_PROVIDER_TIMEOUT_MS) {
                            try {
                                val repo = APIRepository(api)
                                val forcedUniverses = MissaExtensionGroups.resolveForApi(api)
                                when (val res = repo.search(trimmed, 1)) {
                                    is Resource.Success -> res.value.items.map { item ->
                                        RawHarvestedItem(
                                            response = item,
                                            sectionName = "",
                                            isHorizontalSection = api.supportedTypes.contains(TvType.Live),
                                            providerSupportedTypes = api.supportedTypes.toSet(),
                                            isPreferredLanguage = isPreferred,
                                            forcedUniverses = forcedUniverses
                                        )
                                    }
                                    else -> emptyList()
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }.orEmpty()
                    }
                    val done = doneCounter.incrementAndGet()
                    onProgress?.invoke(done, total)
                    items
                }
            }.awaitAll().flatten()
        }

        // PERF A2 : idem sur la recherche, appelée depuis le thread principal.
        val normalized = withContext(Dispatchers.Default) {
            normalizeAndDeduplicate(rawResults)
        }
        return enrichEntriesWithDetails(normalized, maxHero = 3, maxClassifier = 10)
    }

    /**
     * PERF-OOM: memoized [MediaUniverseClassifier.categorizeForUniverse]. The classifier walks
     * a dozen regexes per call and projectUniverse() runs it for every entry of a ~2000 entry
     * catalogue on each recompute (source change, favourite change, rotation tick...), which
     * was stalling the main thread ("Skipped 140 frames", "Davey! duration=2497ms").
     * The key embeds [UnifiedCatalogEntry.dedupKey], which changes whenever the entry is
     * re-classified with fresh details, so the memo is invalidated with the data it derives from.
     */
    private fun categorizeEntry(
        universeId: String,
        entry: UnifiedCatalogEntry,
        sectionName: String,
        tags: List<String>?,
        durationMinutes: Int?
    ): List<MissaCategory> {
        val key = "$universeId|${entry.dedupKey}"
        categoryMemo[key]?.let { return it }
        if (categoryMemo.size > 20_000) categoryMemo.clear()
        return MediaUniverseClassifier.categorizeForUniverse(
            universeId = universeId,
            title = entry.primary.name,
            sectionName = sectionName,
            tags = tags.orEmpty(),
            effectiveType = entry.effectiveType,
            durationMinutes = durationMinutes,
            url = entry.primary.url
        ).also { categoryMemo[key] = it }
    }

    /**
     * PERF A3 : [projectUniverse] trie, groupe et projette ~2000 entrées sur le thread
     * appelant. Appelé depuis le Main, c'est le pic de latence de chaque changement
     * d'onglet. Deux threads au minimum : les univers Musiques et Radio projettent en
     * parallèle quand l'utilisateur zappe.
     */
    private val projectionExecutor = Executors.newFixedThreadPool(2) { runnable ->
        Thread(runnable, "missa-projection").apply { isDaemon = true }
    }
    private val projectionDispatcher = projectionExecutor.asCoroutineDispatcher()

    suspend fun projectUniverseAsync(
        universeId: String,
        snapshot: UnifiedCatalogSnapshot,
        overrideEntries: List<UnifiedCatalogEntry>? = null,
        searchQuery: String = "",
        selectedCategoryKey: String? = null,
        selectedSources: Set<String> = emptySet(),
        showAllRows: Boolean = false,
        localizedContext: Context? = null
    ): UniverseScreenProjection = withContext(projectionDispatcher) {
        projectUniverse(
            universeId = universeId,
            snapshot = snapshot,
            overrideEntries = overrideEntries,
            searchQuery = searchQuery,
            selectedCategoryKey = selectedCategoryKey,
            selectedSources = selectedSources,
            showAllRows = showAllRows,
            localizedContext = localizedContext
        )
    }

    suspend fun projectUniverse(
        universeId: String,
        snapshot: UnifiedCatalogSnapshot,
        overrideEntries: List<UnifiedCatalogEntry>? = null,
        searchQuery: String = "",
        selectedCategoryKey: String? = null,
        selectedSources: Set<String> = emptySet(),
        showAllRows: Boolean = false,
        localizedContext: Context? = null
    ): UniverseScreenProjection {
        val ctx = localizedContext ?: context
        val definition = MissaUniverses.byId(universeId)
        val baseSourceEntries = overrideEntries ?: snapshot.entries

        // Match entries belonging to this universe + filter local query if overrideEntries not provided.
        // "music" is 100% exclusively powered by YouTube (DirectMusicPlayerManager) and "kids" is
        // 100% exclusively powered by YouTube Kids (DirectKidsPlayerManager) — zero plugin entries.
        // "documentaries" (Documentaires & Live) est lui aussi 100 % YouTube (DirectDocsPlayerManager).
        // MISSA : ces trois univers restent alimentés par YouTube ; s'y ajoute le contenu des
        // extensions que l'utilisateur a RÉGLÉES EXPLICITEMENT sur cet univers (jamais celles en
        // Auto : aucun contenu deviné dans Enfants). Voir MissaExtensionGroups.
        val explicitOnly = universeId in MissaExtensionGroups.EXPLICIT_ONLY_GROUPS
        val universeEntries = if (explicitOnly) {
            val explicitNames = MissaExtensionGroups.explicitApiNames(universeId)
            if (explicitNames.isEmpty()) {
                emptyList()
            } else {
                baseSourceEntries.mapNotNull { entry ->
                    val mine = entry.sources.filter { it.apiName in explicitNames }
                    if (mine.isEmpty()) return@mapNotNull null
                    val matchesLocalFilter = overrideEntries != null || searchQuery.isBlank() ||
                        entry.primary.name.contains(searchQuery.trim(), ignoreCase = true)
                    if (!matchesLocalFilter) return@mapNotNull null
                    if (entry.primary.apiName in explicitNames) entry.copy(sources = mine)
                    else entry.copy(primary = mine.first(), sources = mine)
                }
            }
        } else {
            baseSourceEntries.filter { entry ->
                val inUniverse = universeId == "home" || entry.universes.contains(universeId)
                val matchesLocalFilter = overrideEntries != null || searchQuery.isBlank() ||
                    entry.primary.name.contains(searchQuery.trim(), ignoreCase = true) ||
                    entry.sectionHints.any { it.contains(searchQuery.trim(), ignoreCase = true) }
                inUniverse && matchesLocalFilter
            }.let { list ->
                // 4.9.8 : dans un univers, une tuile ne garde que les sources réglées sur lui.
                if (universeId == "home") list
                else list.mapNotNull { MissaExtensionGroups.restrictToUniverse(it, setOf(universeId)) }
            }
        }

        val normalizedSelectedSources = selectedSources.map { it.lowercase(Locale.ROOT) }.toSet()

        val builtInProviderSources = when (universeId) {
            "radio" -> DirectRadioPlayerManager.allPresetStations()
                .map { it.providerName.ifBlank { DIRECT_RADIO_API_NAME } }
            "music" -> listOf(MissaMusicProviders.PROVIDER_YOUTUBE_MUSIC)
            "kids" -> listOf(MissaKidsProviders.PROVIDER_YOUTUBE_KIDS)
            "documentaries" -> listOf(MissaDocsProviders.PROVIDER_YOUTUBE)
            "podcasts" -> DirectPodcastPlayerManager.allPresetShows()
                .map { it.providerName.ifBlank { DIRECT_PODCAST_API_NAME } }
            else -> emptyList()
        }

        // 4.9.8 : les extensions réglées sur cet univers figurent TOUJOURS dans le filtre
        // « Sources », même avant d'avoir apporté un titre (chargement en cours, mise de côté
        // après des échecs, contenu classé dans un autre univers par le crible). Avant, la liste
        // n'était faite que du contenu déjà chargé : une extension qu'on venait de régler sur
        // Films n'apparaissait pas dans le tri de Films.
        val assignedSources: Set<String> =
            if (universeId == "home") emptySet() else MissaExtensionGroups.explicitApiNames(universeId)

        val availableSources = when (universeId) {
            "music" -> (listOf(MissaMusicProviders.PROVIDER_YOUTUBE_MUSIC) +
                universeEntries.flatMap { e -> e.sources.map { it.apiName } } + assignedSources).distinct()
            "kids" -> (listOf(MissaKidsProviders.PROVIDER_YOUTUBE_KIDS) +
                universeEntries.flatMap { e -> e.sources.map { it.apiName } } + assignedSources).distinct()
            "documentaries" -> (listOf(MissaDocsProviders.PROVIDER_YOUTUBE) +
                universeEntries.flatMap { e -> e.sources.map { it.apiName } } + assignedSources).distinct()
            else -> (
                (overrideEntries ?: snapshot.entries)
                    .filter { universeId == "home" || it.universes.contains(universeId) }
                    .mapNotNull {
                        if (universeId == "home") it else MissaExtensionGroups.restrictToUniverse(it, setOf(universeId))
                    }
                    .flatMap { entry -> entry.sources.map { it.apiName } } +
                    builtInProviderSources +
                    assignedSources
                )
                .distinct()
                .sortedBy { it.lowercase(Locale.ROOT) }
        }

        // 4.9.8 : titres par source dans cet univers (affichés dans le filtre « Sources »).
        val sourceTitleCounts = HashMap<String, Int>().apply {
            universeEntries.forEach { e -> e.sources.map { it.apiName }.distinct().forEach { merge(it, 1, Int::plus) } }
            availableSources.forEach { putIfAbsent(it, 0) }
        }

        val sourceFilteredEntries = if (normalizedSelectedSources.isEmpty()) {
            universeEntries
        } else {
            universeEntries.mapNotNull { entry ->
                val matching = entry.sources.firstOrNull {
                    it.apiName.lowercase(Locale.ROOT) in normalizedSelectedSources
                } ?: return@mapNotNull null
                entry.copy(primary = matching)
            }
        }

        data class BucketData(
            val key: String,
            val rowTitle: String,
            val chipLabel: String,
            val rank: Int,
            val items: MutableList<SearchResponse> = ArrayList(),
            var isHorizontal: Boolean = definition.isHorizontalCards,
            /** 4.9.5 : nombre de vignettes « direct » (paysage) dans la rangée. */
            var liveItems: Int = 0
        )

        val buckets = LinkedHashMap<String, BucketData>()

        // Radio multi-provider presets & categorize them into Favorites / Africa / Francophone / News / Afro-Urban / Music / Relax / All
        if (universeId == "radio") {
            val presets = DirectRadioPlayerManager.allPresetStations()
                .filter { station ->
                    val providerOk = normalizedSelectedSources.isEmpty() ||
                        station.providerName.ifBlank { DIRECT_RADIO_API_NAME }.lowercase(Locale.ROOT) in normalizedSelectedSources
                    val queryOk = MissaRadioProviders.matchesStationQuery(station, searchQuery)
                    providerOk && queryOk
                }
            val favRadioIds = DirectRadioPlayerManager.favoriteIds()
            val favPresets = presets.filter { favRadioIds.contains(it.id) }.map { it.toSearchResponse() }
            if (favPresets.isNotEmpty()) {
                val favCat = MissaCategory.FAVORITES
                buckets[favCat.id] = BucketData(
                    key = favCat.id,
                    rowTitle = resolveStr(ctx, favCat.rowTitleRes, "Favorites"),
                    chipLabel = resolveStr(ctx, favCat.chipLabelRes, "Favorites"),
                    rank = favCat.editorialRank,
                    items = favPresets.toMutableList(),
                    isHorizontal = true
                )
            }
            for (station in presets) {
                val resp = station.toSearchResponse()
                val cats = MediaUniverseClassifier.categorizeForUniverse(
                    universeId = "radio",
                    title = "${station.name} ${RadioOrigin.displayLabel(station.country, context)}",
                    sectionName = station.genre,
                    tags = listOf("country:${station.country}", station.providerName),
                    effectiveType = TvType.Audio
                )
                for (cat in cats) {
                    val bucket = buckets.getOrPut(cat.id) {
                        BucketData(
                            key = cat.id,
                            rowTitle = resolveStr(ctx, cat.rowTitleRes, cat.id),
                            chipLabel = resolveStr(ctx, cat.chipLabelRes, cat.id),
                            rank = cat.editorialRank
                        )
                    }
                    val rowCap = when {
                        searchQuery.isNotBlank() -> 240
                        cat == MissaCategory.RADIO_ALL -> 180
                        else -> 80
                    }
                    if (bucket.items.size < rowCap && bucket.items.none { it.url == resp.url }) {
                        bucket.items.add(resp)
                    }
                }
            }
        }

        // Dedicated Podcasts universe (PODCASTS-01): the free RSS catalogue is the source of the
        // whole universe, and the rows are ordered Africa first (PODCASTS-02).
        if (universeId == "podcasts") {
            val podcastShows = DirectPodcastPlayerManager.allPresetShows().filter { show ->
                normalizedSelectedSources.isEmpty() ||
                    show.providerName.ifBlank { DIRECT_PODCAST_API_NAME }
                        .lowercase(Locale.ROOT) in normalizedSelectedSources
            }
            val favShowIds = DirectPodcastPlayerManager.favoriteIds()
            val favShows = podcastShows.filter { favShowIds.contains(it.id) }
                .map { it.toSearchResponse() }
            if (favShows.isNotEmpty()) {
                val favCat = MissaCategory.FAVORITES
                buckets[favCat.id] = BucketData(
                    key = favCat.id,
                    rowTitle = resolveStr(ctx, favCat.rowTitleRes, "Favorites"),
                    chipLabel = resolveStr(ctx, favCat.chipLabelRes, "Favorites"),
                    rank = favCat.editorialRank,
                    items = favShows.toMutableList(),
                    isHorizontal = true
                )
            }
            // En recherche, on montre d'abord ce qui correspond vraiment, puis le reste.
            val showsToRender = if (searchQuery.isNotBlank()) {
                (DirectPodcastPlayerManager.localMatches(searchQuery) + podcastShows)
                    .distinctBy { it.id }
            } else {
                podcastShows
            }
            for (show in showsToRender) {
                val resp = show.toSearchResponse()
                val cats = MediaUniverseClassifier.categorizeForUniverse(
                    universeId = "podcasts",
                    title = "${show.title} ${show.author}",
                    sectionName = show.genre,
                    tags = listOf("region:${show.region.name}", show.providerName),
                    effectiveType = TvType.Podcast
                )
                for (cat in cats) {
                    val bucket = buckets.getOrPut(cat.id) {
                        BucketData(
                            key = cat.id,
                            rowTitle = resolveStr(ctx, cat.rowTitleRes, cat.id),
                            chipLabel = resolveStr(ctx, cat.chipLabelRes, cat.id),
                            rank = cat.editorialRank
                        )
                    }
                    val rowCap = when {
                        searchQuery.isNotBlank() -> 240
                        cat == MissaCategory.PODCASTS_ALL -> 120
                        else -> 80
                    }
                    if (bucket.items.size < rowCap && bucket.items.none { it.url == resp.url }) {
                        bucket.items.add(resp)
                    }
                }
            }
        }

        // Dedicated 100%-YouTube Kids universe (KIDS-01): YouTube is the single source of the
        // Enfants universe, and the selection is re-rolled on every launch (FRESH-01).
        if (universeId == "kids") {
            val kidsSearchHits = if (searchQuery.isNotBlank()) {
                DirectKidsPlayerManager.getOnlineSearchResults(searchQuery)
            } else {
                emptyList()
            }
            val localKidsMatches = if (searchQuery.isNotBlank()) {
                DirectKidsPlayerManager.allPresetVideos()
                    .filter { MissaKidsProviders.matchesKidsQuery(it, searchQuery) }
            } else {
                emptyList()
            }
            val kidsSearchResults = (kidsSearchHits + localKidsMatches)
                .distinctBy { it.id }
                .filter { video ->
                    normalizedSelectedSources.isEmpty() ||
                        video.providerName.ifBlank { DIRECT_KIDS_API_NAME }
                            .lowercase(Locale.ROOT) in normalizedSelectedSources
                }

            if (searchQuery.isNotBlank()) {
                if (kidsSearchResults.isNotEmpty()) {
                    val resultsTitle = ctx?.getString(
                        R.string.universe_search_results_for,
                        searchQuery.trim()
                    ) ?: searchQuery.trim()
                    buckets["kids_search_results"] = BucketData(
                        key = "kids_search_results",
                        rowTitle = resultsTitle,
                        chipLabel = resultsTitle,
                        rank = 1,
                        items = kidsSearchResults.map { MissaKidsProviders.toKidsSearchResponse(it) }
                            .toMutableList(),
                        isHorizontal = false
                    )
                }
            } else {
                val selection = DirectKidsPlayerManager.currentSelection()
                for ((category, items) in selection.rows) {
                    if (items.isEmpty()) continue
                    buckets[category.id] = BucketData(
                        key = category.id,
                        rowTitle = resolveStr(ctx, category.rowTitleRes, category.id),
                        chipLabel = resolveStr(ctx, category.chipLabelRes, category.id),
                        rank = category.editorialRank,
                        items = items.map { MissaKidsProviders.toKidsSearchResponse(it) }.toMutableList(),
                        isHorizontal = false
                    )
                }
                if (selection.all.isNotEmpty()) {
                    buckets["kids_all"] = BucketData(
                        key = "kids_all",
                        rowTitle = resolveStr(ctx, R.string.missa_cat_kids_all, "kids_all"),
                        chipLabel = resolveStr(ctx, R.string.missa_chip_kids_all, "kids_all"),
                        rank = 900,
                        items = selection.all.map { MissaKidsProviders.toKidsSearchResponse(it) }
                            .toMutableList(),
                        isHorizontal = false
                    )
                }
            }
        }

        // Univers Documentaires & Live 100 % YouTube : directs en cours puis documentaires,
        // sélection renouvelée à chaque lancement.
        if (universeId == "documentaries") {
            // Vignettes YouTube au format 16:9 : cartes horizontales.
            if (searchQuery.isNotBlank()) {
                val hits = (DirectDocsPlayerManager.getOnlineSearchResults(searchQuery) +
                    DirectDocsPlayerManager.allPresetVideos().filter { MissaDocsProviders.matchesQuery(it, searchQuery) })
                    .distinctBy { it.id }
                if (hits.isNotEmpty()) {
                    val resultsTitle = ctx?.getString(R.string.universe_search_results_for, searchQuery.trim())
                        ?: searchQuery.trim()
                    buckets["docs_search_results"] = BucketData(
                        key = "docs_search_results",
                        rowTitle = resultsTitle,
                        chipLabel = resultsTitle,
                        rank = 1,
                        items = hits.map { MissaDocsProviders.toSearchResponse(it) }.toMutableList(),
                        isHorizontal = true
                    )
                }
            } else {
                val selection = DirectDocsPlayerManager.currentSelection()
                for ((category, items) in selection.rows) {
                    if (items.isEmpty()) continue
                    buckets[category.id] = BucketData(
                        key = category.id,
                        rowTitle = resolveStr(ctx, category.rowTitleRes, category.id),
                        chipLabel = resolveStr(ctx, category.chipLabelRes, category.id),
                        rank = category.editorialRank,
                        items = items.map { MissaDocsProviders.toSearchResponse(it) }.toMutableList(),
                        isHorizontal = true
                    )
                }
                if (selection.all.isNotEmpty()) {
                    buckets["docs_all"] = BucketData(
                        key = "docs_all",
                        rowTitle = resolveStr(ctx, R.string.missa_docs_row_all, "docs_all"),
                        chipLabel = resolveStr(ctx, R.string.missa_docs_chip_all, "docs_all"),
                        rank = 900,
                        items = selection.all.map { MissaDocsProviders.toSearchResponse(it) }.toMutableList(),
                        isHorizontal = true
                    )
                }
            }
        }

        // Dedicated 100%-YouTube Music universe: newest clips, singles, official albums & playlists (zero long mixes)
        var musicSearchSections: MissaMusicProviders.MusicSearchSections? = null
        val rankedMusicSearchResponses: List<DirectMusicSearchResponse> = if (universeId == "music") {
            val musicTracks = if (searchQuery.isNotBlank()) {
                val directOnline = DirectMusicPlayerManager.getOnlineSearchResults(searchQuery)
                val localMatches = DirectMusicPlayerManager.allPresetTracks()
                    .filter { MissaMusicProviders.matchesTrackQuery(it, searchQuery) }
                val combinedForQuery = (directOnline + localMatches)
                    .distinctBy { it.id }
                    .filter { track ->
                        normalizedSelectedSources.isEmpty() ||
                            track.providerName.ifBlank { DIRECT_MUSIC_API_NAME }.lowercase(Locale.ROOT) in normalizedSelectedSources
                    }
                val sections = MissaMusicProviders.partitionMusicSearchResults(combinedForQuery, searchQuery)
                musicSearchSections = sections
                sections.allRanked
            } else {
                DirectMusicPlayerManager.allPresetTracks()
                    .filter { track ->
                        normalizedSelectedSources.isEmpty() ||
                            track.providerName.ifBlank { DIRECT_MUSIC_API_NAME }.lowercase(Locale.ROOT) in normalizedSelectedSources
                    }
            }
            val favMusicIds = DirectMusicPlayerManager.favoriteIds()
            val favTracks = musicTracks.filter { favMusicIds.contains(it.id) }.map { it.toSearchResponse() }
            if (favTracks.isNotEmpty()) {
                val favCat = MissaCategory.FAVORITES
                buckets[favCat.id] = BucketData(
                    key = favCat.id,
                    rowTitle = resolveStr(ctx, favCat.rowTitleRes, favCat.id),
                    chipLabel = resolveStr(ctx, favCat.chipLabelRes, favCat.id),
                    rank = favCat.editorialRank,
                    isHorizontal = false,
                    items = favTracks.toMutableList()
                )
            }
            val rowCap = if (searchQuery.isNotBlank()) 240 else 80
            // `Nouveautés` (`MUSIC_TRENDING`) strictly contains ONLY fresh individual clips — NEVER playlists or albums
            val nouveautesClips = MissaMusicProviders.selectNouveautesClips(musicTracks, maxItems = rowCap)
            if (nouveautesClips.isNotEmpty()) {
                val trendingCat = MissaCategory.MUSIC_TRENDING
                buckets[trendingCat.id] = BucketData(
                    key = trendingCat.id,
                    rowTitle = resolveStr(ctx, trendingCat.rowTitleRes, trendingCat.id),
                    chipLabel = resolveStr(ctx, trendingCat.chipLabelRes, trendingCat.id),
                    rank = trendingCat.editorialRank,
                    isHorizontal = false,
                    items = nouveautesClips.map { it.toSearchResponse() }.toMutableList()
                )
            }
            for (track in musicTracks) {
                val resp = track.toSearchResponse()
                val thematicCats = MediaUniverseClassifier.categorizeForUniverse(
                    universeId = "music",
                    title = "${track.artist} ${track.title} ${track.album}",
                    sectionName = track.genre,
                    tags = listOf(track.genre, track.album).filter { it.isNotBlank() },
                    isTrending = false,
                    effectiveType = TvType.Music
                ).filter { it != MissaCategory.MUSIC_TRENDING }
                val formatCat = if (track.isAlbumOrPlaylist()) {
                    MissaCategory.MUSIC_STREAMS
                } else {
                    MissaCategory.MUSIC_CLIPS_LIVE
                }
                val targetCats = (listOf(formatCat) + thematicCats).distinct()
                for (cat in targetCats) {
                    val bucket = buckets.getOrPut(cat.id) {
                        BucketData(
                            key = cat.id,
                            rowTitle = resolveStr(ctx, cat.rowTitleRes, cat.id),
                            chipLabel = resolveStr(ctx, cat.chipLabelRes, cat.id),
                            rank = cat.editorialRank,
                            isHorizontal = false
                        )
                    }
                    if (bucket.items.size < rowCap && bucket.items.none { it.url == resp.url }) {
                        bucket.items.add(resp)
                    }
                }
            }
            // FRESH-01: re-roll the promoted YouTube cards once per app launch so the Musiques
            // rows never open twice in a row on the very same clips.
            val musicLaunchSeed = MissaCatalogRotation.currentLaunchSeed()
            if (musicRotationLaunchSeed != musicLaunchSeed) {
                musicRotationLaunchSeed = musicLaunchSeed
                val rotationRandom = MissaCatalogRotation.currentRandom()
                val recentMusicIds = DirectMusicPlayerManager.promotedIds()
                val promotedNow = ArrayList<String>()
                for (bucket in buckets.values) {
                    if (bucket.key == MissaCategory.FAVORITES.id) continue
                    if (bucket.items.size < 2) continue
                    val rotated = MissaCatalogRotation.rotateAvoidingRecent(
                        items = bucket.items.toList(),
                        recentIds = recentMusicIds,
                        random = rotationRandom,
                        keySelector = { it.url }
                    )
                    bucket.items.clear()
                    bucket.items.addAll(rotated)
                    promotedNow.addAll(rotated.take(3).map { it.url })
                }
                DirectMusicPlayerManager.notePromotedIds(promotedNow)
            }

            if (searchQuery.isNotBlank()) musicTracks.map { it.toSearchResponse() } else emptyList()
        } else {
            emptyList()
        }

        // Home universe live radio showcase + music audio search hits alongside podcasts/audio entries
        if (universeId == "home" && normalizedSelectedSources.isEmpty()) {
            val homeMusicHits = if (searchQuery.isNotBlank()) {
                val directOnline = DirectMusicPlayerManager.getOnlineSearchResults(searchQuery)
                val localMatches = DirectMusicPlayerManager.allPresetTracks()
                    .filter { MissaMusicProviders.matchesTrackQuery(it, searchQuery) }
                MissaMusicProviders.partitionMusicSearchResults(
                    (directOnline + localMatches).distinctBy { it.id },
                    searchQuery
                ).allRanked.take(60)
            } else {
                emptyList()
            }
            val homeStations = DirectRadioPlayerManager.allPresetStations()
                .filter { station -> MissaRadioProviders.matchesStationQuery(station, searchQuery) }
                .take(16)
            if (homeMusicHits.isNotEmpty() || homeStations.isNotEmpty()) {
                val homeAudioCat = MissaCategory.HOME_AUDIO
                val audioBucket = buckets.getOrPut(homeAudioCat.id) {
                    BucketData(
                        key = homeAudioCat.id,
                        rowTitle = resolveStr(ctx, homeAudioCat.rowTitleRes, homeAudioCat.id),
                        chipLabel = resolveStr(ctx, homeAudioCat.chipLabelRes, homeAudioCat.id),
                        rank = homeAudioCat.editorialRank,
                        isHorizontal = homeMusicHits.isEmpty()
                    )
                }
                for (track in homeMusicHits) {
                    val resp = track.toSearchResponse()
                    if (audioBucket.items.size < 64 && audioBucket.items.none { it.url == resp.url }) {
                        audioBucket.items.add(resp)
                    }
                }
                for (station in homeStations) {
                    val resp = station.toSearchResponse()
                    if (audioBucket.items.size < 72 && audioBucket.items.none { it.url == resp.url }) {
                        audioBucket.items.add(resp)
                    }
                }
            }
        }

        // Live TV / Sports favorite channels row (FLOW-02)
        val favLiveSet = if (universeId == "live_tv" || universeId == "sports") favoriteLiveUrls() else emptySet()
        if (favLiveSet.isNotEmpty()) {
            val favMatches = sourceFilteredEntries
                .map { it.primary }
                .filter { favLiveSet.contains(it.url) }
            if (favMatches.isNotEmpty()) {
                val favCat = MissaCategory.FAVORITES
                buckets[favCat.id] = BucketData(
                    key = favCat.id,
                    rowTitle = resolveStr(ctx, favCat.rowTitleRes, "Favorites"),
                    chipLabel = resolveStr(ctx, favCat.chipLabelRes, "Favorites"),
                    rank = favCat.editorialRank,
                    items = favMatches.toMutableList(),
                    isHorizontal = true
                )
            }
        }

        // 4.9.5 : accueil, Films et Séries rangés par popularité (titres « de l'heure » d'abord,
        // puis les plus récents) au lieu de l'ordre d'arrivée des extensions. Chaque rangée est
        // remplie dans cet ordre, donc ses premières vignettes sont les plus en vogue.
        val popularityOrdered = universeId in POPULARITY_SORTED_UNIVERSES && searchQuery.isBlank()
        val orderedEntries = if (popularityOrdered) {
            MissaTrending.sortByPopularity(sourceFilteredEntries) { it.primary }
        } else {
            sourceFilteredEntries
        }

        val seenTitlesByBucket = HashMap<String, HashSet<String>>()
        for (entry in orderedEntries) {
            val entryUrl = entry.primary.url
            // DOC-LIVE-01: live channels & streams detected in plugin feeds (url, section, tags)
            // even when the plugin never stamped TvType.Live on the item.
            val sectionName = entry.sectionHints.joinToString(" ")
            val tags = entry.details?.tags ?: entry.cachedTags
            val durationMinutes = entry.details?.duration ?: entry.cachedDuration
            val entryIsLive = MediaUniverseClassifier.isLiveStreamSignal(
                effectiveOrRawType = entry.effectiveType ?: entry.primary.type,
                title = entry.primary.name,
                sectionName = sectionName,
                tags = tags,
                url = entryUrl
            )
            val categories = categorizeEntry(universeId, entry, sectionName, tags, durationMinutes)
            // Univers YouTube : un contenu d'extension que les rangées de l'univers ne savent
            // pas classer va dans « Depuis vos extensions » au lieu de disparaître.
            if (categories.isEmpty() && explicitOnly) {
                val bucket = buckets.getOrPut(EXT_ROW_KEY) {
                    BucketData(
                        key = EXT_ROW_KEY,
                        rowTitle = resolveStr(ctx, R.string.universe_row_from_extensions, "Extensions"),
                        chipLabel = resolveStr(ctx, R.string.universe_chip_from_extensions, "Extensions"),
                        rank = 850,
                        isHorizontal = universeId == "documentaries"
                    )
                }
                if (bucket.items.size < 60 && bucket.items.none { it.url == entry.primary.url }) {
                    bucket.items.add(entry.primary)
                }
            }
            for (cat in categories) {
                val bucket = buckets.getOrPut(cat.id) {
                    BucketData(
                        key = cat.id,
                        rowTitle = resolveStr(ctx, cat.rowTitleRes, cat.id),
                        chipLabel = resolveStr(ctx, cat.chipLabelRes, cat.id),
                        rank = cat.editorialRank
                    )
                }
                // 4.9.5 (audit TV) : une même série n'apparaît qu'une fois par rangée (avant,
                // « Billions » 6 fois de suite, un épisode par vignette).
                val dupKey = if (popularityOrdered) MissaTrending.duplicateKey(entry.primary.name) else ""
                val seen = if (dupKey.isNotEmpty()) seenTitlesByBucket.getOrPut(cat.id) { HashSet() } else null
                var added = false
                if (bucket.items.size < 40 && bucket.items.none { it.url == entry.primary.url } &&
                    (seen == null || seen.add(dupKey))
                ) {
                    bucket.items.add(entry.primary)
                    added = true
                }
                if (definition.isHorizontalCards ||
                    cat == MissaCategory.HOME_LIVE ||
                    cat == MissaCategory.DOCS_LIVE
                ) {
                    bucket.isHorizontal = true
                } else if (added && (entryIsLive || entry.effectiveType == TvType.Live)) {
                    // 4.9.5 : avant, UN seul titre « direct » (mot « live » dans un titre, rubrique
                    // « En direct », lien YouTube…) faisait passer TOUTE la rangée en paysage, et
                    // les affiches de films y étaient recadrées. Décision à la majorité (plus bas).
                    bucket.liveItems++
                }
            }
        }

        // 4.9.5 : une rangée ne passe en paysage que si la majorité de ses vignettes sont des
        // directs (chaînes, flux) ; sinon les affiches restent en portrait.
        for (bucket in buckets.values) {
            if (!bucket.isHorizontal && bucket.items.isNotEmpty() && bucket.liveItems * 2 > bucket.items.size) {
                bucket.isHorizontal = true
            }
        }

        // 4.9.5 : « Tendances & Nouveautés » de l'accueil = vrais titres de l'heure (TMDB), du
        // plus au moins populaire, complétés par les sorties de cette année et de l'an dernier.
        // Avant : tout titre dont la rubrique contenait « top », « 2025 »… (un accueil en vrac).
        if (universeId == "home" && searchQuery.isBlank()) {
            val trendCat = MissaCategory.HOME_TRENDING
            val picked = LinkedHashMap<String, SearchResponse>()
            val videoEntries = orderedEntries.filter { e ->
                e.effectiveType != TvType.Live && (e.universes.contains("films") || e.universes.contains("series"))
            }
            for (e in videoEntries) {
                val rank = MissaTrending.rankOf(e.primary.name) ?: continue
                if (rank < MissaTrending.TRENDING_RANK_LIMIT) {
                    picked.putIfAbsent(MissaTrending.duplicateKey(e.primary.name).ifEmpty { e.primary.url }, e.primary)
                }
                if (picked.size >= 40) break
            }
            if (picked.size < 12) {
                for (e in videoEntries) {
                    if (picked.size >= 24) break
                    if (MissaTrending.isRecent(e.primary) && !MissaTrending.isMostlyNonLatin(e.primary.name)) {
                        picked.putIfAbsent(MissaTrending.duplicateKey(e.primary.name).ifEmpty { e.primary.url }, e.primary)
                    }
                }
            }
            if (picked.isEmpty()) {
                buckets.remove(trendCat.id)
            } else {
                val bucket = buckets.getOrPut(trendCat.id) {
                    BucketData(
                        key = trendCat.id,
                        rowTitle = resolveStr(ctx, trendCat.rowTitleRes, trendCat.id),
                        chipLabel = resolveStr(ctx, trendCat.chipLabelRes, trendCat.id),
                        rank = trendCat.editorialRank
                    )
                }
                bucket.items.clear()
                bucket.items.addAll(picked.values)
            }
        }

        val sortedBuckets = buckets.values
            .filter { it.items.isNotEmpty() }
            .sortedBy { it.rank }

        val availableCategories = sortedBuckets.map { bucket ->
            CategoryFilterChip(
                key = bucket.key,
                shortLabel = bucket.chipLabel,
                fullTitle = bucket.rowTitle
            )
        }

        val allMatchingRows = if (searchQuery.isNotBlank()) {
            val cleanDisplayQuery = MissaMusicProviders.sanitizeMusicQuery(searchQuery).ifBlank { searchQuery.trim() }
            if (universeId == "music" && musicSearchSections != null) {
                val sections = musicSearchSections!!
                if (!selectedCategoryKey.isNullOrBlank()) {
                    val scopedBucket = sortedBuckets.firstOrNull { it.key == selectedCategoryKey }
                    val scopedItems = (scopedBucket?.items ?: sections.allRanked.map { it.toSearchResponse() })
                        .distinctBy { "${it.apiName}|${it.url}" }
                    if (scopedItems.isEmpty()) {
                        emptyList()
                    } else {
                        val scopedTitle = scopedBucket?.rowTitle
                            ?: ctx?.getString(R.string.universe_search_results_for, cleanDisplayQuery)
                            ?: cleanDisplayQuery
                        listOf(
                            UniverseCategoryRow(
                                id = "search_results_grid",
                                title = scopedTitle,
                                items = scopedItems,
                                isHorizontalCards = false,
                                editorialRank = 1,
                                renderAsGridInSearch = true
                            )
                        )
                    }
                } else if (sections.allRanked.isEmpty()) {
                    emptyList()
                } else {
                    buildList {
                        if (sections.trendingClips.isNotEmpty()) {
                            add(
                                UniverseCategoryRow(
                                    id = "music_search_trending_clips",
                                    title = ctx?.getString(R.string.universe_music_search_trending_clips, cleanDisplayQuery)
                                        ?: cleanDisplayQuery,
                                    items = sections.trendingClips.map { it.toSearchResponse() },
                                    isHorizontalCards = false,
                                    editorialRank = 1,
                                    renderAsGridInSearch = false
                                )
                            )
                        }
                        if (sections.recentClips.isNotEmpty()) {
                            add(
                                UniverseCategoryRow(
                                    id = "music_search_recent_clips",
                                    title = ctx?.getString(R.string.universe_music_search_recent_clips, cleanDisplayQuery)
                                        ?: cleanDisplayQuery,
                                    items = sections.recentClips.map { it.toSearchResponse() },
                                    isHorizontalCards = false,
                                    editorialRank = 2,
                                    renderAsGridInSearch = false
                                )
                            )
                        }
                        if (sections.playlistsAndAlbums.isNotEmpty()) {
                            add(
                                UniverseCategoryRow(
                                    id = "music_search_playlists_albums",
                                    title = ctx?.getString(R.string.universe_music_search_playlists_albums, cleanDisplayQuery)
                                        ?: cleanDisplayQuery,
                                    items = sections.playlistsAndAlbums.map { it.toSearchResponse() },
                                    isHorizontalCards = false,
                                    editorialRank = 3,
                                    renderAsGridInSearch = false
                                )
                            )
                        }
                        if (sections.songsAndSingles.isNotEmpty()) {
                            add(
                                UniverseCategoryRow(
                                    id = "music_search_singles",
                                    title = ctx?.getString(R.string.universe_music_search_singles, cleanDisplayQuery)
                                        ?: cleanDisplayQuery,
                                    items = sections.songsAndSingles.map { it.toSearchResponse() },
                                    isHorizontalCards = false,
                                    editorialRank = 4,
                                    renderAsGridInSearch = false
                                )
                            )
                        }
                        add(
                            UniverseCategoryRow(
                                id = "search_results_grid",
                                title = ctx?.getString(R.string.universe_music_search_all_results, cleanDisplayQuery)
                                    ?: cleanDisplayQuery,
                                items = sections.allRanked.map { it.toSearchResponse() },
                                isHorizontalCards = false,
                                editorialRank = 5,
                                renderAsGridInSearch = true
                            )
                        )
                    }
                }
            } else {
                // Group search results cleanly by relevance; if a category pill yields 0 hits for the query, fall back to all universe hits
                val categoryScoped = if (!selectedCategoryKey.isNullOrBlank()) {
                    sortedBuckets.filter { it.key == selectedCategoryKey }.ifEmpty { sortedBuckets }
                } else {
                    sortedBuckets
                }
                val bucketFlat = categoryScoped.flatMap { it.items }
                val flatUnique = (if (selectedCategoryKey.isNullOrBlank()) rankedMusicSearchResponses + bucketFlat else bucketFlat)
                    .distinctBy { "${it.apiName}|${it.url}" }
                if (flatUnique.isEmpty()) {
                    emptyList()
                } else {
                    val title = ctx?.getString(R.string.universe_search_results_for, cleanDisplayQuery)
                        ?: cleanDisplayQuery
                    listOf(
                        UniverseCategoryRow(
                            id = "search_results_grid",
                            title = title,
                            items = flatUnique,
                            isHorizontalCards = definition.isHorizontalCards,
                            editorialRank = 1
                        )
                    )
                }
            }
        } else {
            sortedBuckets
                .filter { selectedCategoryKey.isNullOrBlank() || it.key == selectedCategoryKey }
                .map { bucket ->
                    UniverseCategoryRow(
                        id = bucket.key,
                        title = bucket.rowTitle,
                        items = bucket.items,
                        isHorizontalCards = bucket.isHorizontal,
                        editorialRank = bucket.rank
                    )
                }
        }

        val visibleRows = if (!showAllRows && selectedCategoryKey.isNullOrBlank() && allMatchingRows.size > MAX_COLLAPSED_ROWS) {
            allMatchingRows.take(MAX_COLLAPSED_ROWS)
        } else {
            allMatchingRows
        }
        val hiddenCount = (allMatchingRows.size - visibleRows.size).coerceAtLeast(0)

        val heroSlides = if (searchQuery.isNotBlank()) {
            emptyList()
        } else {
            buildHeroSlides(ctx, universeId, definition, sourceFilteredEntries, normalizedSelectedSources)
        }

        val resumeItems = if (searchQuery.isNotBlank()) {
            emptyList()
        } else {
            filterResumeForUniverse(universeId, snapshot.resumeWatching)
        }

        val hubShortcuts = if (universeId == "home" && searchQuery.isBlank()) {
            MissaUniverses.HUB_SHORTCUTS.map { uni ->
                when (uni.id) {
                    "games" -> {
                        // Nombre de jeux du dernier catalogue lu ; rien tant qu'il n'a jamais été lu.
                        val total = ctx?.let { MissaGames.cachedCatalogue(it)?.games?.size } ?: 0
                        UniverseHubCardItem(
                            definition = uni,
                            itemCount = total,
                            countBadge = if (total > 0) {
                                ctx?.resources?.getQuantityString(R.plurals.missa_games_count, total, total)
                            } else {
                                null
                            },
                            hasLiveNow = false
                        )
                    }
                    "music" -> {
                        val total = DirectMusicPlayerManager.allPresetTracks().size
                        val badge = if (total > 0) {
                            ctx?.resources?.getQuantityString(R.plurals.missa_tracks_count, total, total)
                        } else {
                            null
                        }
                        UniverseHubCardItem(
                            definition = uni,
                            itemCount = total,
                            countBadge = badge,
                            hasLiveNow = false
                        )
                    }
                    "radio" -> {
                        val pluginCount = snapshot.entries.count { it.universes.contains("radio") }
                        val total = pluginCount + DirectRadioPlayerManager.allPresetStations().size
                        // AUDIT H10 : pendant la récolte, snapshot.entries n'est qu'un minimum.
                        // MISSA : on l'affiche quand même, suivi de « + » (« 302+ stations »),
                        // au lieu d'une carte vide pendant tout le chargement des extensions.
                        val badge = when {
                            total <= 0 -> null
                            snapshot.isLoading && pluginCount > 0 ->
                                ctx?.resources?.getQuantityString(R.plurals.missa_stations_count_partial, total, total)
                            else -> ctx?.resources?.getQuantityString(R.plurals.missa_stations_count, total, total)
                        }
                        UniverseHubCardItem(
                            definition = uni,
                            itemCount = total,
                            countBadge = badge,
                            hasLiveNow = DirectRadioPlayerManager.state.value?.isPlaying == true
                        )
                    }
                    else -> {
                        val pluginCount = snapshot.entries.count { it.universes.contains(uni.id) }
                        // 4.9.5 : Docs & Live, Jeunesse et Podcasts viennent surtout de YouTube et
                        // des flux RSS : leur carte n'avait jamais de nombre (tuile plus basse).
                        val ownCount = when (uni.id) {
                            "documentaries" -> runCatching { DirectDocsPlayerManager.allPresetVideos().size }.getOrDefault(0)
                            "kids" -> runCatching { DirectKidsPlayerManager.allPresetVideos().size }.getOrDefault(0)
                            "podcasts" -> runCatching { DirectPodcastPlayerManager.allPresetShows().size }.getOrDefault(0)
                            else -> 0
                        }
                        val count = pluginCount + ownCount
                        val unitPlural = when (uni.id) {
                            "documentaries", "kids" -> R.plurals.missa_videos_count
                            "podcasts" -> R.plurals.missa_shows_count
                            else -> R.plurals.missa_titles_count
                        }
                        // AUDIT H10 : même règle que la carte Radio, voir plus haut (« 1 992+ titres »).
                        val badge = when {
                            count <= 0 -> null
                            snapshot.isLoading && unitPlural == R.plurals.missa_titles_count ->
                                ctx?.resources?.getQuantityString(R.plurals.missa_titles_count_partial, count, count)
                            else -> ctx?.resources?.getQuantityString(unitPlural, count, count)
                        }
                        UniverseHubCardItem(
                            definition = uni,
                            itemCount = count,
                            countBadge = badge,
                            hasLiveNow = false
                        )
                    }
                }
            }
        } else {
            emptyList()
        }

        val totalUniqueCount = allMatchingRows.flatMap { it.items }.distinctBy { it.url }.size
        // A YouTube-only universe (Enfants) must not flash an "empty universe" card while its
        // first catalogue is still downloading (KIDS-01).
        val directProviderLoading = visibleRows.isEmpty() && when (universeId) {
            "kids" -> DirectKidsPlayerManager.isAwaitingFirstCatalogue()
            "documentaries" -> DirectDocsPlayerManager.isAwaitingFirstCatalogue()
            "podcasts" -> DirectPodcastPlayerManager.isAwaitingFirstCatalogue()
            else -> false
        }
        val effectiveLoading = (snapshot.isLoading || directProviderLoading) && visibleRows.isEmpty()

        // Compute explicit empty/error reason without ever showing a plugin-missing card when no plugin is installed
        val hasActiveFilter = searchQuery.isNotBlank() ||
            !selectedCategoryKey.isNullOrBlank() ||
            selectedSources.isNotEmpty()
        // Univers 100 % YouTube : ils ne dépendent d'aucune extension. Vides hors chargement,
        // c'est que YouTube n'a pas répondu (connexion) : on le dit au lieu d'un écran vide.
        val youTubeOnly = universeId == "kids" || universeId == "documentaries"
        val emptyReason: UniverseEmptyReason? = resolveEmptyReason(
            effectiveLoading = effectiveLoading,
            hasVisibleRows = visibleRows.isNotEmpty(),
            hasActiveFilter = hasActiveFilter,
            isOffline = snapshot.isOffline || youTubeOnly,
            hasError = snapshot.hasError,
            activeProviderCount = if (youTubeOnly) 1 else snapshot.activeProviderCount,
            isDirectProviderLoading = directProviderLoading
        )

        val lastLiveUrl = if (universeId == "live_tv" || universeId == "sports") getLastLiveChannelUrl() else null
        val lastLiveCard = if (!lastLiveUrl.isNullOrBlank()) {
            sourceFilteredEntries.firstOrNull { it.primary.url == lastLiveUrl }?.primary
        } else {
            null
        }

        return UniverseScreenProjection(
            definition = definition,
            isLoading = effectiveLoading,
            hasError = snapshot.hasError,
            isOffline = snapshot.isOffline,
            emptyReason = emptyReason,
            activeProviderCount = snapshot.activeProviderCount,
            loadedProvidersCount = snapshot.loadedProvidersCount,
            totalProvidersCount = snapshot.totalProvidersCount,
            updatedAtMs = snapshot.updatedAtMs,
            heroSlides = heroSlides,
            resumeItems = resumeItems,
            hubShortcuts = hubShortcuts,
            availableCategories = availableCategories,
            availableSources = availableSources,
            sourceTitleCounts = sourceTitleCounts,
            rows = visibleRows,
            hiddenRowCount = hiddenCount,
            totalItemCount = totalUniqueCount,
            lastLiveChannel = lastLiveCard
        )
    }

    private fun resolveStr(ctx: Context?, resId: Int, fallback: String): String =
        ctx?.getString(resId) ?: fallback

    private suspend fun buildHeroSlides(
        ctx: Context?,
        universeId: String,
        definition: UniverseDefinition,
        entries: List<UnifiedCatalogEntry>,
        normalizedSelectedSources: Set<String> = emptySet()
    ): List<HeroBannerSlide> {
        val eyebrowText = resolveStr(ctx, definition.eyebrowRes, "")
        val liveBadge = resolveStr(ctx, R.string.universe_live_badge, "LIVE")

        if (universeId == "podcasts" && entries.isEmpty()) {
            val basePool = DirectPodcastPlayerManager.allPresetShows()
            val presetPool = if (normalizedSelectedSources.isEmpty()) {
                basePool
            } else {
                basePool.filter {
                    it.providerName.ifBlank { DIRECT_PODCAST_API_NAME }.lowercase(Locale.ROOT) in normalizedSelectedSources
                }
            }
            return presetPool.take(5).map { show ->
                HeroBannerSlide(
                    card = show.toSearchResponse(),
                    details = null,
                    allSources = listOf(show.toSearchResponse()),
                    eyebrow = eyebrowText,
                    plot = show.genre.takeIf { it.isNotBlank() },
                    yearText = null,
                    durationText = null,
                    scoreText = null,
                    tags = listOf(show.author).filter { it.isNotBlank() },
                    isDirectStream = true
                )
            }
        }

        if (universeId == "radio" && entries.isEmpty()) {
            val basePool = DirectRadioPlayerManager.allPresetStations()
            val presetPool = if (normalizedSelectedSources.isEmpty()) {
                basePool
            } else {
                basePool.filter {
                    it.providerName.ifBlank { DIRECT_RADIO_API_NAME }.lowercase(Locale.ROOT) in normalizedSelectedSources
                }
            }
            return presetPool.take(5).map { station ->
                HeroBannerSlide(
                    card = station.toSearchResponse(),
                    details = null,
                    allSources = listOf(station.toSearchResponse()),
                    eyebrow = eyebrowText,
                    // Country and provider already feed the (deduplicated) meta line, so
                    // the plot only carries the genre — printed exactly once.
                    plot = station.genre.takeIf { it.isNotBlank() },
                    yearText = null,
                    durationText = liveBadge,
                    scoreText = null,
                    tags = listOf(RadioOrigin.displayLabel(station.country, context))
                        .filter { it.isNotBlank() },
                    isDirectStream = true
                )
            }
        }

        // KIDS-02: the Enfants universe highlights a few rotated titles in a hero banner, the
        // same way Films & Mangas does, instead of opening on a flat list of rows.
        if (universeId == "kids") {
            val heroKids = DirectKidsPlayerManager.heroVideos(max = 5)
            if (heroKids.isNotEmpty()) {
                return heroKids.map { video ->
                    val resp = MissaKidsProviders.toKidsSearchResponse(video)
                    val categoryLabel = KidsCategory.byId(video.genre)?.let {
                        resolveStr(ctx, it.chipLabelRes, it.id)
                    }
                    HeroBannerSlide(
                        card = resp,
                        details = null,
                        allSources = listOf(resp),
                        eyebrow = eyebrowText,
                        plot = video.artist.takeIf { it.isNotBlank() },
                        yearText = resp.apiName,
                        durationText = resp.formattedDuration(),
                        scoreText = null,
                        tags = listOfNotNull(categoryLabel),
                        isDirectStream = true
                    )
                }
            }
        }

        if (universeId == "documentaries") {
            val heroDocs = DirectDocsPlayerManager.heroVideos(max = 5)
            if (heroDocs.isNotEmpty()) {
                return heroDocs.map { video ->
                    val resp = MissaDocsProviders.toSearchResponse(video)
                    val categoryLabel = DocsCategory.byId(video.genre)?.let {
                        resolveStr(ctx, it.chipLabelRes, it.id)
                    }
                    HeroBannerSlide(
                        card = resp,
                        details = null,
                        allSources = listOf(resp),
                        eyebrow = eyebrowText,
                        plot = video.artist.takeIf { it.isNotBlank() },
                        yearText = resp.apiName,
                        durationText = resp.formattedDuration(),
                        scoreText = null,
                        tags = listOfNotNull(categoryLabel),
                        isDirectStream = true
                    )
                }
            }
        }

        if (universeId == "music") {
            val baseTracks = DirectMusicPlayerManager.allPresetTracks()
            val filteredTracks = if (normalizedSelectedSources.isEmpty()) {
                baseTracks
            } else {
                baseTracks.filter {
                    it.providerName.ifBlank { DIRECT_MUSIC_API_NAME }.lowercase(Locale.ROOT) in normalizedSelectedSources
                }
            }
            val prioritizedTracks = filteredTracks.sortedByDescending { !it.artworkUrl.isNullOrBlank() }
            if (prioritizedTracks.isNotEmpty()) {
                return prioritizedTracks.take(5).map { track ->
                    val resp = track.toSearchResponse()
                    val plotParts = listOf(track.artist, track.album, track.genre)
                        .filter { it.isNotBlank() }
                    HeroBannerSlide(
                        card = resp,
                        details = null,
                        allSources = listOf(resp),
                        eyebrow = eyebrowText,
                        plot = plotParts.joinToString(" • "),
                        yearText = track.providerName,
                        durationText = resp.formattedDuration(),
                        scoreText = null,
                        tags = listOf(track.providerName, track.genre).filter { it.isNotBlank() },
                        isDirectStream = false
                    )
                }
            }
        }

        val eligible = entries.filter { entry ->
            if (universeId == "home") {
                entry.universes.contains("films") ||
                    entry.universes.contains("series") ||
                    entry.universes.contains("documentaries") ||
                    !entry.primary.posterUrl.isNullOrBlank()
            } else {
                true
            }
        }
        if (eligible.isEmpty()) return emptyList()

        // Freeze initial hero slide order per universe so late detail enrichment only enriches metadata
        // in place without jumping slides under the user's thumb (HOME-04).
        val byKey = eligible.associateBy { it.dedupKey }
        val frozenKeys = frozenHeroKeysByUniverse[universeId]
        val orderedCandidates: List<UnifiedCatalogEntry> = if (
            !frozenKeys.isNullOrEmpty() && frozenKeys.any { byKey.containsKey(it) }
        ) {
            frozenKeys.mapNotNull { byKey[it] }
        } else {
            // 4.9.5 : le grand bandeau présente d'abord les titres de l'heure (TMDB).
            val heroRank = eligible.associate { e ->
                e.dedupKey to (MissaTrending.rankOf(e.primary.name) ?: Int.MAX_VALUE)
            }
            val ranked = eligible.sortedWith(
                compareBy<UnifiedCatalogEntry> { heroRank[it.dedupKey] ?: Int.MAX_VALUE }
                    // Audit TV : pas de titre en arabe/chinois/coréen en tête du bandeau.
                    .thenBy { MissaTrending.isMostlyNonLatin(it.primary.name) }
                    .thenByDescending { !it.primary.posterUrl.isNullOrBlank() }
                    .thenByDescending { it.details != null }
                    .thenByDescending { !it.details?.backgroundPosterUrl.isNullOrBlank() }
                    .thenByDescending { it.sources.size }
            ).take(6)
            if (ranked.isNotEmpty()) {
                frozenHeroKeysByUniverse[universeId] = ranked.map { it.dedupKey }
            }
            ranked
        }

        return orderedCandidates.map { entry ->
            val details = entry.details
            val scoreText = details?.score?.toStringNull(0.1, 10, 1, false)
                ?: entry.primary.score?.toStringNull(0.1, 10, 1, false)
            val durationMin = details?.duration ?: entry.cachedDuration
            val durationFormatted = when {
                entry.effectiveType == TvType.Live -> liveBadge
                durationMin != null && durationMin >= 60 -> "${durationMin / 60}h %02dm".format(Locale.ROOT, durationMin % 60)
                durationMin != null && durationMin > 0 -> "$durationMin min"
                else -> null
            }
            HeroBannerSlide(
                card = resolvePreferredCard(entry.primary, entry.sources),
                details = details,
                allSources = entry.sources,
                eyebrow = eyebrowText,
                plot = MissaTrending.cleanPlot(details?.plot)?.takeIf { it.isNotBlank() }
                    ?: entry.sectionHints.take(2).joinToString(" • ").ifBlank { null },
                yearText = details?.year?.toString(),
                durationText = durationFormatted,
                scoreText = scoreText?.let { "★ $it" },
                tags = (details?.tags ?: entry.cachedTags).take(4),
                isDirectStream = definition.directPlayOnClick || entry.effectiveType == TvType.Live
            )
        }
    }

    private fun filterResumeForUniverse(
        universeId: String,
        allResume: List<DataStoreHelper.ResumeWatchingResult>
    ): List<DataStoreHelper.ResumeWatchingResult> {
        if (allResume.isEmpty()) return emptyList()
        return when (universeId) {
            "home" -> allResume.take(24)
            "films" -> allResume.filter { MediaUniverseClassifier.matches("films", it.type, it.name) }.take(20)
            "series" -> allResume.filter { MediaUniverseClassifier.matches("series", it.type, it.name) }.take(20)
            "documentaries" -> allResume.filter { MediaUniverseClassifier.matches("documentaries", it.type, it.name) }.take(20)
            "kids" -> allResume.filter { MediaUniverseClassifier.matches("kids", it.type, it.name) }.take(20)
            "music" -> allResume.filter { MediaUniverseClassifier.matches("music", it.type, it.name) }.take(20)
            "podcasts" -> allResume.filter {
                it.type == TvType.Podcast || it.type == TvType.Audio || it.type == TvType.AudioBook
            }.take(20)
            else -> emptyList()
        }
    }

    private suspend fun loadResumeListSafe(): List<DataStoreHelper.ResumeWatchingResult> =
        withContext(Dispatchers.IO) {
            try {
                HomeViewModel.getResumeWatching().orEmpty().take(30)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }

    private fun isNetworkConnected(): Boolean {
        val ctx = context ?: return true
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            cm.activeNetworkInfo?.isConnected == true
        }
    }

    private fun computeProviderSignature(): String {
        // Triée : les extensions se chargent par lots, dans un ordre qui varie. Sans tri, la même
        // liste donnait une signature différente et relançait toute la récolte (rapport 4.9.5 :
        // catalogue rechargé à chaque retour à l'accueil, chargements qui se chevauchent).
        val base = apis.withLock {
            apis.filter { !it.supportedTypes.all { t -> t == TvType.NSFW } }
                .map { "${it.name}:${it.lang}:${it.hasMainPage}" }
                .sorted()
                .joinToString("|")
        }
        // EXT-GROUPS : un changement de groupe doit relancer la moisson. 4.9.8 : sur appareil
        // léger, chaque univers a sa propre sélection d'extensions : changer d'univers relance
        // la récolte (depuis les copies de l'appareil, donc vite).
        val perUniverse = if (MissaDeviceProfile.isLowRam() && focusUniverse != "home") "#u=$focusUniverse" else ""
        return "$base#${MissaExtensionGroups.signature()}$perUniverse"
    }

    private fun countActiveProviders(): Int {
        return apis.withLock {
            apis.count { api ->
                api.name != "None" &&
                    api.name != "Random" &&
                    !api.supportedTypes.all { it == TvType.NSFW }
            }
        }
    }

    private suspend fun selectProvidersForCatalog(requireMainPage: Boolean): List<Pair<MainAPI, Boolean>> =
        withContext(Dispatchers.IO) {
            val ctx = context
            val preferredNames = runCatching {
                ctx?.filterProviderByPreferredMedia(hasHomePageIsRequired = requireMainPage)
                    ?.map { it.name }
                    ?.toSet()
                    .orEmpty()
            }.getOrDefault(emptySet())

            val allCompatible = apis.withLock {
                apis.filter { api ->
                    api.name != "None" &&
                        api.name != "Random" &&
                        (!requireMainPage || api.hasMainPage) &&
                        !api.supportedTypes.all { it == TvType.NSFW || it == TvType.CustomMedia } &&
                        // EXT-GROUPS : "Aucun" = jamais chargé
                        !MissaExtensionGroups.isDisabled(api)
                }
            }

            // EXT-GROUPS : ce que l'utilisateur a réglé explicitement passe TOUJOURS en premier.
            // 4.9.8 : et parmi elles, celles de l'univers ouvert d'abord. Au-delà de
            // MAX_PROVIDERS_TO_HARVEST extensions réglées (40, 16 sur appareil léger), les
            // dernières installées n'étaient jamais chargées : elles restaient « vides » même
            // dans leur propre univers.
            val focusNow = focusUniverse
            // 4.9.8 : appareil léger, univers ouvert (autre que l'accueil) : on ne charge que
            // les extensions de cet univers (jusqu'à MAX_PROVIDERS_TO_HARVEST par univers au
            // lieu de ce nombre au total). Elles se lisent depuis leurs copies sur l'appareil :
            // changer d'univers reste rapide, et la mémoire ne garde qu'un univers à la fois.
            val pool = if (MissaDeviceProfile.isLowRam() && focusNow != "home") {
                allCompatible.filter { isInFocus(it, focusNow) }
            } else allCompatible
            // Classement : « Prioritaire » (case du responsable), puis univers ouvert, puis
            // bulletin de santé de l'appareil (vidéos qui se lancent), puis nombre de titres.
            val rank = compareByDescending<MainAPI> { MissaExtensionGroups.isPriority(it) }
                .thenBy { if (focusNow != "home" && isInFocus(it, focusNow)) 0 else 1 }
                .thenByDescending { MissaProviderHealth.score(it.name) }
                .thenByDescending { MissaMainPageCache.copySize(context, it.name) }
            val assigned = pool
                .filter { MissaExtensionGroups.hasAssignment(it) }
                .sortedWith(rank)
                .map { it to true }
            val assignedNames = assigned.map { it.first.name }.toSet()

            // MISSA : à l'intérieur de chaque groupe, les extensions qui lisent bien sur cet
            // appareil passent d'abord (bulletin de santé, MissaProviderHealth).
            val preferred = pool
                .filter { it.name in preferredNames && it.name !in assignedNames }
                .sortedByDescending { MissaProviderHealth.score(it.name) }
                .map { it to true }

            // MISSA : toutes les autres extensions compatibles sont cumulées (2e vague). Avant,
            // dès 8 extensions réglées/préférées, les autres étaient écartées sauf Live/Audio :
            // installer une nouvelle extension de films ou séries n'ajoutait alors rien.
            val remaining = pool
                .filterNot { it.name in preferredNames || it.name in assignedNames }
                .sortedByDescending { MissaProviderHealth.score(it.name) }
                .map { it to false }

            (assigned + preferred + remaining).take(MAX_PROVIDERS_TO_HARVEST)
        }

    private suspend fun harvestProvidersMainPages(
        providers: List<MainAPI>,
        isPreferred: Boolean,
        maxAgeFor: (MainAPI) -> Long,
        deferIfNoCopy: (MainAPI) -> Boolean = { false },
        onProviderItems: (List<RawHarvestedItem>) -> Unit = {},
        onProviderFinished: () -> Unit
    ): List<RawHarvestedItem> = coroutineScope {
        val semaphore = Semaphore(MissaDeviceProfile.parallelism(normal = 5, light = 2))
        val ctx = context
        val fromCopy = AtomicInteger(0)
        val result = providers.map { api ->
            async(Dispatchers.IO) {
                // DATA-01 : copie récente de cette extension = aucune page téléchargée.
                val cached = MissaMainPageCache.get(ctx, api.name, maxAgeFor(api))
                // 4.9.5 : extension d'un autre univers, jamais lue : elle attend qu'on ouvre
                // son univers (rien n'est téléchargé pour un univers qu'on ne regarde pas).
                if (cached == null && deferIfNoCopy(api)) {
                    onProviderFinished()
                    return@async emptyList<RawHarvestedItem>()
                }
                if (cached != null) {
                    val supportedTypes = api.supportedTypes.toSet()
                    val forcedUniverses = MissaExtensionGroups.resolveForApi(api)
                    val items = cached.map { item ->
                        RawHarvestedItem(
                            response = item.response,
                            sectionName = item.sectionName,
                            isHorizontalSection = item.isHorizontalSection,
                            providerSupportedTypes = supportedTypes,
                            isPreferredLanguage = isPreferred,
                            forcedUniverses = forcedUniverses
                        )
                    }
                    fromCopy.incrementAndGet()
                    if (items.isNotEmpty()) onProviderItems(items)
                    onProviderFinished()
                    return@async items
                }
                // The permit block must evaluate to the item list: a trailing statement here
                // silently turns the whole block into Unit and breaks awaitAll().flatten().
                suspend fun fetch(): List<RawHarvestedItem> = semaphore.withPermit {
                    withTimeoutOrNull(PROVIDER_MAINPAGE_TIMEOUT_MS) {
                        try {
                            val repository = APIRepository(api)
                            val supportedTypes = api.supportedTypes.toSet()
                            val forcedUniverses = MissaExtensionGroups.resolveForApi(api)
                            when (val response = repository.getMainPage(1, null)) {
                                is Resource.Success -> response.value
                                    .filterNotNull()
                                    .flatMap { page -> page.items }
                                    .flatMap { section ->
                                        section.list.map { item ->
                                            RawHarvestedItem(
                                                response = item,
                                                sectionName = section.name,
                                                isHorizontalSection = section.isHorizontalImages,
                                                providerSupportedTypes = supportedTypes,
                                                isPreferredLanguage = isPreferred,
                                                forcedUniverses = forcedUniverses
                                            )
                                        }
                                    }
                                else -> {
                                    Log.w(
                                        TAG,
                                        "Provider '${api.name}' main page failed: ${response::class.simpleName}"
                                    )
                                    emptyList()
                                }
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (e: Exception) {
                            Log.w(TAG, "Provider '${api.name}' main page threw: ${e::class.simpleName}: ${e.message}")
                            emptyList()
                        }
                    }.orEmpty()
                }

                // 4.9.5 : jamais de requête écran éteint (Android coupe alors le réseau de
                // l'application et toutes les extensions échouaient). On attend le retour à
                // l'écran ; une extension qui a échoué pendant une mise en veille ou sans réseau
                // est réessayée une fois. Seuls les échecs « propres » la mettent de côté.
                MissaAppState.awaitForegroundAndNetwork(ctx)
                var items: List<RawHarvestedItem> = emptyList()
                for (attempt in 0..1) {
                    val epoch = MissaAppState.backgroundEpoch
                    items = fetch()
                    if (items.isNotEmpty()) {
                        MissaMainPageHealth.recordSuccess(api.name)
                        break
                    }
                    val disturbed = epoch != MissaAppState.backgroundEpoch ||
                        !MissaAppState.isForeground ||
                        !MissaAppState.hasUsableNetwork(ctx)
                    if (!disturbed) {
                        MissaMainPageHealth.recordFailure(api.name)
                        break
                    }
                    if (attempt == 0) {
                        Log.i(TAG, "Provider '${api.name}' failed while hidden or offline: retry when back")
                        MissaAppState.awaitForegroundAndNetwork(ctx)
                    }
                }
                // A provider that resolves but returns nothing is the most common silent
                // failure: site moved, selector broke, geo-block, or the 14s timeout hit.
                if (items.isEmpty()) {
                    Log.w(TAG, "Provider '${api.name}' yielded no items (empty response or timeout)")
                } else {
                    MissaMainPageCache.put(
                        ctx,
                        api.name,
                        items.map { MissaMainPageCache.Item(it.response, it.sectionName, it.isHorizontalSection) }
                    )
                    onProviderItems(items)
                }
                onProviderFinished()
                items
            }
        }.awaitAll().flatten()
        Log.i(TAG, "Main pages: ${providers.size - fromCopy.get()} downloaded, ${fromCopy.get()} from local copy")
        result
    }

    private fun normalizeAndDeduplicate(rawItems: List<RawHarvestedItem>): List<UnifiedCatalogEntry> {
        return deduplicateHarvestedItems(
            rawItems = rawItems,
            detailsLookup = { card -> detailsCache[itemIdentity(card)] },
            onSourcesMerged = { uniqueSources ->
                uniqueSources.forEach { src ->
                    sourcesByItemUrl[itemIdentity(src)] = uniqueSources
                }
            }
        )
    }

    private suspend fun enrichEntriesWithDetails(
        entries: List<UnifiedCatalogEntry>,
        maxHero: Int = MAX_HERO_ENRICH,
        maxClassifier: Int = MAX_CLASSIFIER_ENRICH
    ): List<UnifiedCatalogEntry> = withContext(Dispatchers.Default) {
        // ANR 4.9.5 (box S96 Mini) : ce travail tournait sur le fil de l'interface (la tâche du
        // catalogue est lancée dans viewModelScope, donc sur le fil principal). Le tri ci-dessous
        // y prenait plusieurs secondes : « l'application ne répond pas ». Il tourne maintenant
        // sur un fil de calcul.
        val apisByName = apis.withLock { apis.associateBy { it.name } }
        val ctx = context
        // DATA-01 : fiche déjà lue lors d'une ouverture précédente (version légère gardée).
        fun memoFor(entry: UnifiedCatalogEntry): MissaDetailsMemo.Lite? =
            entry.sources.firstNotNullOfOrNull { MissaDetailsMemo.get(ctx, itemIdentity(it)) }

        val heroTargets = entries
            .filter { it.details == null && !it.primary.posterUrl.isNullOrBlank() }
            .take(maxHero)

        val heroKeys = heroTargets.mapTo(HashSet()) { it.dedupKey }
        val classifierTargets = entries
            .filter { entry ->
                val sec = entry.sectionHints.joinToString(" ")
                val curType = entry.effectiveType ?: entry.primary.type
                val url = entry.primary.url
                entry.details == null &&
                    entry.dedupKey !in heroKeys &&
                    memoFor(entry) == null &&
                    (MediaUniverseClassifier.shouldLoadDetails("shorts", curType, entry.primary.name, sec, url) ||
                        MediaUniverseClassifier.shouldLoadDetails("kids", curType, entry.primary.name, sec, url) ||
                        MediaUniverseClassifier.shouldLoadDetails("documentaries", curType, entry.primary.name, sec, url) ||
                        MediaUniverseClassifier.shouldLoadDetails("disambiguate", curType, entry.primary.name, sec, url))
            }
            // Priorité calculée UNE fois par titre (sortedByDescending la recalculait à chaque
            // comparaison du tri : des milliers de recherches par expressions régulières).
            .map { entry ->
                val sec = entry.sectionHints.joinToString(" ")
                val url = entry.primary.url
                entry to maxOf(
                    MediaUniverseClassifier.detailPriority("shorts", entry.primary.name, sec, url),
                    MediaUniverseClassifier.detailPriority("kids", entry.primary.name, sec, url),
                    MediaUniverseClassifier.detailPriority("documentaries", entry.primary.name, sec, url),
                    MediaUniverseClassifier.detailPriority("disambiguate", entry.primary.name, sec, url)
                )
            }
            .sortedByDescending { it.second }
            .take(maxClassifier)
            .map { it.first }

        val toFetch = (heroTargets + classifierTargets).distinctBy { it.dedupKey }
        val hasMemo = entries.any { it.details == null && memoFor(it) != null }
        if (toFetch.isEmpty() && !hasMemo) {
            Log.d(TAG, "Enrichment skipped: nothing needs details (${entries.size} entries)")
            return@withContext entries
        }
        val enrichOk = AtomicInteger(0)
        val enrichFail = AtomicInteger(0)
        val newMemo = ConcurrentHashMap<String, MissaDetailsMemo.Lite>()

        val semaphore = Semaphore(MAX_PARALLEL_DETAILS)
        toFetch.map { entry ->
            async(Dispatchers.IO) {
                val id = itemIdentity(entry.primary)
                val api = apisByName[entry.primary.apiName] ?: return@async
                semaphore.withPermit {
                    withTimeoutOrNull(DETAIL_TIMEOUT_MS) {
                        try {
                            // PERF-OOM: the provider is called directly instead of going
                            // through APIRepository.load(), because the repository keeps the
                            // response it returns in its own 20-entry cache — trimming the
                            // episodes out of that shared instance would empty the episode
                            // list of the detail page. Going direct gives us an object we own.
                            val loaded = api.load(api.fixUrl(entry.primary.url))
                            if (loaded == null) {
                                enrichFail.incrementAndGet()
                                Log.w(TAG, "Details null for '${entry.primary.name}' via ${api.name}")
                            } else {
                                detailsCache[id] = trimLoadedDetails(loaded)
                                newMemo[id] = MissaDetailsMemo.Lite(
                                    type = loaded.type,
                                    tags = loaded.tags.orEmpty().take(12),
                                    contentRating = loaded.contentRating,
                                    duration = loaded.duration,
                                    isSeries = resolveLoadResponseIsSeries(loaded)
                                )
                                enrichOk.incrementAndGet()
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (t: Throwable) {
                            // Throwable, not Exception: APIRepository.safeApiCall used to catch
                            // those for us (a plugin can throw NotImplementedError/Error and that
                            // used to be swallowed) — a single rogue provider must never take the
                            // whole census down while the catalogue is loading.
                            enrichFail.incrementAndGet()
                            Log.w(TAG, "Details threw for '${entry.primary.name}' via ${api.name}: ${t.message}")
                        }
                    }
                }
            }
        }.awaitAll()

        // PERF-OOM: release the snapshots that are no longer referenced so a long session
        // cannot slowly grow the heap back up to the kill threshold.
        trimDetailsCache(toFetch.mapTo(HashSet()) { itemIdentity(it.primary) })

        withContext(Dispatchers.IO) { MissaDetailsMemo.putAll(ctx, newMemo) }

        Log.i(
            TAG,
            "Enrichment done: ok=${enrichOk.get()} failed=${enrichFail.get()} " +
                "skipped=${toFetch.size - enrichOk.get() - enrichFail.get()} " +
                "(per-call timeout ${DETAIL_TIMEOUT_MS}ms)"
        )

        val refreshed = entries.map { entry ->
            val details = entry.details ?: entry.sources.firstNotNullOfOrNull { src -> detailsCache[itemIdentity(src)] }
            // Sans fiche complète en mémoire : la version légère d'une ouverture précédente.
            val lite = if (details != null) {
                MissaDetailsMemo.Lite(
                    type = details.type,
                    tags = details.tags.orEmpty(),
                    contentRating = details.contentRating,
                    duration = details.duration,
                    isSeries = resolveLoadResponseIsSeries(details)
                )
            } else {
                memoFor(entry)
            }
            if (lite == null) {
                entry
            } else {
                val seriesLoad = lite.isSeries
                val epHint = entry.sources.mapNotNull { extractEpisodeCountHint(it) }.maxOrNull()
                val sec = entry.sectionHints.joinToString(" ")
                val tags = lite.tags
                val updatedType = MediaUniverseClassifier.inferEffectiveType(
                    rawType = lite.type,
                    title = entry.primary.name,
                    sectionName = sec,
                    url = entry.primary.url,
                    tags = tags,
                    episodeCountHint = epHint,
                    isSeriesLoadResponse = seriesLoad
                ) ?: entry.effectiveType
                val newBucket = rawDomainBucket(updatedType)
                val updatedKey = MediaUniverseClassifier.normalizeTitleKey(entry.primary.name, newBucket)
                val autoUniverses = MediaUniverseClassifier.classifyAllUniverses(
                    type = updatedType,
                    title = entry.primary.name,
                    tags = tags,
                    contentRating = lite.contentRating,
                    durationMinutes = lite.duration,
                    sectionName = sec,
                    url = entry.primary.url,
                    episodeCountHint = epHint,
                    isSeriesLoadResponse = seriesLoad
                )
                // EXT-GROUPS : on réapplique le choix de l'utilisateur, trié par le crible
                val updatedUniverses = MissaExtensionGroups.mergeUniversesForSources(
                    auto = autoUniverses,
                    sourceApiNames = entry.sources.map { it.apiName }.distinct()
                )
                entry.copy(
                    dedupKey = updatedKey,
                    effectiveType = updatedType,
                    universes = updatedUniverses,
                    details = details,
                    cachedTags = tags,
                    cachedContentRating = lite.contentRating,
                    cachedDuration = lite.duration
                )
            }
        }

        // Merge any entries whose canonical dedupKey converged after LoadResponse disambiguation
        refreshed.groupBy { it.dedupKey }.values.map { sameKeyEntries ->
            if (sameKeyEntries.size == 1) {
                sameKeyEntries.first()
            } else {
                val primaryEntry = sameKeyEntries.firstOrNull { it.details != null } ?: sameKeyEntries.first()
                val mergedSources = sameKeyEntries
                    .flatMap { it.sources }
                    .distinctBy { "${it.apiName.lowercase(Locale.ROOT)}|${it.url}" }
                mergedSources.forEach { src ->
                    sourcesByItemUrl[itemIdentity(src)] = mergedSources
                }
                // EXT-GROUPS : la règle "films XOR séries" ne s'applique pas aux sources réglées par l'utilisateur
                val hasForcedSource = mergedSources.any {
                    MissaExtensionGroups.resolveForApiName(it.apiName) != null
                }
                primaryEntry.copy(
                    sources = mergedSources,
                    sectionHints = sameKeyEntries.flatMap { it.sectionHints }.toSet(),
                    universes = sameKeyEntries.flatMap { it.universes }.toSet().let { combined ->
                        if (!hasForcedSource && "films" in combined && "series" in combined) {
                            if (primaryEntry.effectiveType == TvType.TvSeries ||
                                primaryEntry.effectiveType == TvType.Cartoon ||
                                primaryEntry.effectiveType == TvType.AsianDrama
                            ) {
                                combined - "films"
                            } else {
                                combined - "series"
                            }
                        } else {
                            combined
                        }
                    }
                )
            }
        }
    }

    // --- Lightweight Disk Cache for Instant Cold Start (HOME-13) ---

    private suspend fun saveCatalogToDiskCache(entries: List<UnifiedCatalogEntry>, updatedAtMs: Long) {
        // 4.9.5 : extensions de cette récolte, pour savoir à la prochaine ouverture si le
        // catalogue gardé correspond encore aux extensions installées.
        runCatching { setKey(catalogSignatureKey, lastLoadedProviderSignature) }
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = context?.cacheDir ?: return@withContext
                File(dir, LEGACY_DISK_CACHE_FILE).takeIf { it.exists() }?.delete()
                val arr = JSONArray()
                for (entry in entries.take(220)) {
                    val obj = JSONObject()
                    obj.put("dedupKey", entry.dedupKey)
                    obj.put("name", entry.primary.name)
                    obj.put("url", entry.primary.url)
                    obj.put("apiName", entry.primary.apiName)
                    obj.put("type", entry.effectiveType?.name ?: entry.primary.type?.name ?: "")
                    obj.put("posterUrl", entry.primary.posterUrl ?: "")
                    obj.put("isHorizontalHint", entry.isHorizontalHint)
                    obj.put("sectionHints", JSONArray(entry.sectionHints.take(4).toList()))
                    obj.put("universes", JSONArray(entry.universes.toList()))
                    // EXT-GROUPS : mémorise si l'entrée vient d'une source réglée par l'utilisateur
                    obj.put(
                        "forced",
                        entry.sources.any { MissaExtensionGroups.resolveForApiName(it.apiName) != null }
                    )
                    val tags = entry.details?.tags ?: entry.cachedTags
                    if (tags.isNotEmpty()) {
                        obj.put("tags", JSONArray(tags.take(8)))
                    }
                    val rating = entry.details?.contentRating ?: entry.cachedContentRating
                    if (!rating.isNullOrBlank()) {
                        obj.put("contentRating", rating)
                    }
                    val duration = entry.details?.duration ?: entry.cachedDuration
                    if (duration != null && duration > 0) {
                        obj.put("duration", duration)
                    }
                    arr.put(obj)
                }
                val root = JSONObject().apply {
                    put("updatedAtMs", updatedAtMs)
                    put("entries", arr)
                }
                File(dir, DISK_CACHE_FILE).writeText(root.toString())
            }
        }
    }

    private suspend fun loadCatalogFromDiskCache(): Pair<List<UnifiedCatalogEntry>, Long>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = context?.cacheDir ?: return@withContext null
                File(dir, LEGACY_DISK_CACHE_FILE).takeIf { it.exists() }?.delete()
                val file = File(dir, DISK_CACHE_FILE)
                if (!file.exists()) return@withContext null
                val root = JSONObject(file.readText())
                val updatedAt = root.optLong("updatedAtMs", 0L)
                val arr = root.optJSONArray("entries") ?: return@withContext null
                val restored = ArrayList<UnifiedCatalogEntry>(arr.length())
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val name = obj.optString("name")
                    val url = obj.optString("url")
                    val apiName = obj.optString("apiName")
                    if (name.isBlank() || url.isBlank()) continue
                    val tvType = obj.optString("type").takeIf { it.isNotBlank() }?.let { raw ->
                        runCatching { TvType.valueOf(raw) }.getOrNull()
                    }
                    val card = CachedCatalogSearchResponse(
                        name = name,
                        url = url,
                        apiName = apiName,
                        type = tvType,
                        posterUrl = obj.optString("posterUrl").ifBlank { null }
                    )
                    sourcesByItemUrl[itemIdentity(card)] = listOf(card)
                    val hints = LinkedHashSet<String>()
                    obj.optJSONArray("sectionHints")?.let { ha ->
                        for (j in 0 until ha.length()) ha.optString(j).takeIf { it.isNotBlank() }?.let { hints.add(it) }
                    }
                    val tags = ArrayList<String>()
                    obj.optJSONArray("tags")?.let { ta ->
                        for (j in 0 until ta.length()) ta.optString(j).takeIf { it.isNotBlank() }?.let { tags.add(it) }
                    }
                    val contentRating = obj.optString("contentRating").ifBlank { null }
                    val duration = obj.optInt("duration", -1).takeIf { it > 0 }
                    val recomputedUniverses = MediaUniverseClassifier.classifyAllUniverses(
                        type = tvType,
                        title = name,
                        tags = tags,
                        contentRating = contentRating,
                        durationMinutes = duration,
                        sectionName = hints.joinToString(" "),
                        url = url
                    )
                    // EXT-GROUPS : si l'entrée était "forcée", on garde ses univers sauvegardés
                    val savedUniverses = LinkedHashSet<String>()
                    obj.optJSONArray("universes")?.let { ua ->
                        for (j in 0 until ua.length()) {
                            ua.optString(j).takeIf { it.isNotBlank() }?.let { savedUniverses.add(it) }
                        }
                    }
                    val restoredUniverses: Set<String> =
                        if (obj.optBoolean("forced", false) && savedUniverses.isNotEmpty()) {
                            savedUniverses
                        } else {
                            recomputedUniverses
                        }
                    restored.add(
                        UnifiedCatalogEntry(
                            dedupKey = obj.optString("dedupKey").ifBlank { url },
                            primary = card,
                            sources = listOf(card),
                            effectiveType = tvType,
                            sectionHints = hints,
                            isHorizontalHint = obj.optBoolean("isHorizontalHint", false),
                            universes = restoredUniverses,
                            cachedTags = tags,
                            cachedContentRating = contentRating,
                            cachedDuration = duration
                        )
                    )
                }
                restored to updatedAt
            }.getOrNull()
        }

    private fun itemIdentity(card: SearchResponse): String =
        "${card.apiName.lowercase(Locale.ROOT)}|${card.url}"
}
