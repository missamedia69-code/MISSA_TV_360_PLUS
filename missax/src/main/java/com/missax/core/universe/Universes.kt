package com.missax.core.universe

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.TvType
import com.missax.R
import com.missax.XApp
import com.missax.core.catalog.Catalog
import com.missax.core.catalog.XItem
import com.missax.core.catalog.XRow
import com.missax.core.plugins.Extensions
import com.missax.core.youtube.YouTubeCatalog
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield

/** Les univers, dans l'ordre de la barre (cahier des charges, section 2). */
enum class XUniverse(
    val id: String,
    @StringRes val title: Int,
    @StringRes val shortTitle: Int,
    @StringRes val subtitle: Int,
    /** Icône fournie par le propriétaire (section 21.3), blanche : à teinter selon l'état. */
    @DrawableRes val icon: Int,
) {
    HOME("home", R.string.universe_home_title, R.string.universe_home_title, R.string.universe_shortcuts_title, R.drawable.ic_univers_home),
    FILMS("films", R.string.universe_films_title, R.string.universe_films_title_short, R.string.universe_card_films_sub, R.drawable.ic_univers_films),
    SERIES("series", R.string.universe_series_title, R.string.universe_series_title, R.string.universe_card_series_sub, R.drawable.ic_univers_series),
    DOCS("documentaries", R.string.universe_documentaries_title_short, R.string.universe_documentaries_title_short, R.string.universe_card_documentaries_sub, R.drawable.ic_univers_documentaries),
    SHORTS("shorts", R.string.universe_shorts_title, R.string.universe_shorts_title, R.string.universe_card_shorts_sub, R.drawable.ic_univers_shorts),
    KIDS("kids", R.string.universe_kids_title, R.string.universe_kids_title, R.string.universe_card_kids_sub, R.drawable.ic_univers_kids),
    LIVE("live_tv", R.string.universe_live_tv_title, R.string.universe_live_tv_title, R.string.universe_card_live_tv_sub, R.drawable.ic_univers_live_tv),
    SPORTS("sports", R.string.universe_sports_title, R.string.universe_sports_title, R.string.universe_card_sports_sub, R.drawable.ic_univers_sports),
    MUSIC("music", R.string.universe_music_title, R.string.universe_music_title, R.string.universe_card_music_sub, R.drawable.ic_univers_music),
    PODCASTS("podcasts", R.string.universe_podcasts_title, R.string.universe_podcasts_title, R.string.universe_card_podcasts_sub, R.drawable.ic_univers_podcasts),
    RADIO("radio", R.string.universe_radio_title, R.string.universe_radio_title, R.string.universe_card_radio_sub, R.drawable.ic_univers_radio),
    GAMES("games", R.string.universe_games_title, R.string.universe_games_title_short, R.string.universe_card_games_sub, R.drawable.ic_univers_games);

    companion object {
        fun byId(id: String) = entries.firstOrNull { it.id == id }
        /** Les 11 univers de contenu (cartes « Explorer les univers »). */
        val content get() = entries.filter { it != HOME }
    }
}

/** Un titre affiché, avec toutes les extensions qui le proposent. */
data class Tile(
    val item: XItem,
    val sources: List<XItem>,
    val categories: List<String>,
) {
    val key: String get() = item.apiName + "|" + item.url
}

/** Une rangée d'un univers : une catégorie (id stable) et son titre. */
data class URow(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val chipRes: Int,
    val rank: Int,
    val tiles: List<Tile>,
    val horizontal: Boolean = false,
)

data class UniverseContent(
    val rows: List<URow> = emptyList(),
    /** Toutes les tuiles de l'univers (grilles « Voir tout », filtres). */
    val tiles: List<Tile> = emptyList(),
    /** Sources présentes, avec leur nombre de titres. */
    val sources: Map<String, Int> = emptyMap(),
    /** Sources autorisées dans l'univers mais sans page d'accueil (« recherche seulement »). */
    val searchOnly: List<String> = emptyList(),
)

/**
 * Classement de la récolte par univers et par catégorie (MediaUniverseClassifier repris de
 * MISSA TV 360 PLUS), dédoublonnage entre extensions, rangées par rang éditorial.
 * Recalculé en arrière-plan à chaque nouvelle récolte.
 */
object Universes {
    private val _state = MutableStateFlow<Map<String, UniverseContent>>(emptyMap())
    val state: StateFlow<Map<String, UniverseContent>> = _state.asStateFlow()

    /** Univers alimentés par YouTube : seules les extensions réglées explicitement s'y ajoutent. */
    /** Dernières rangées du catalogue déjà classées : différentes du catalogue = tri en cours. */
    private val _sorted = MutableStateFlow<List<XRow>?>(null)
    val sorted: StateFlow<List<XRow>?> = _sorted.asStateFlow()

    /** Partie de jeu en cours : le moteur a besoin du processeur, le tri attend. */
    private val held = MutableStateFlow(false)

    /** Attend que le catalogue gardé soit relu et classé (tout de suite s'il est vide). */
    suspend fun awaitSorted() {
        combine(sorted, Catalog.state) { rows, c -> c.loaded && rows === c.rows }.first { it }
    }
    fun hold(on: Boolean) { held.value = on }

    private val EXPLICIT_ONLY = setOf("documentaries", "kids", "music")
    private const val ROW_MAX = 40

    private var savedSort: SavedSort? = null

    @OptIn(FlowPreview::class)
    private class Inputs(
        val rows: List<XRow>,
        val yt: Map<String, List<YouTubeCatalog.Row>>,
        val pod: Map<String, List<YouTubeCatalog.Row>>,
        val providers: List<MainAPI>,
    )

    private var started = false

    fun start(context: android.content.Context) {
        // Activité recréée (choix de la langue, rotation) : sans ça, tout était classé en double.
        if (started) return
        started = true
        java.io.File(context.filesDir, "classement.txt").delete() // ancien format
        val saved = SavedSort(java.io.File(context.filesDir, "tri.txt")).also { savedSort = it }
        XApp.scope.launch {
            saved.load()
            combine(Catalog.state, YouTubeCatalog.rows, com.missax.core.audio.PodcastCatalog.rows, Extensions.state) { c, yt, pod, e ->
                Inputs(c.rows, yt, pod, e.providers)
            }
                // « Actualisation en cours » ou un message d'extension ne changent pas les listes :
                // pas de reclassement (1 à 3 s de calcul sur une box) pour rien.
                .distinctUntilChanged { a, b -> a.rows === b.rows && a.yt === b.yt && a.pod === b.pod && a.providers === b.providers }
                // Pendant une récolte les données changent sans cesse : on reclasse au plus une fois
                // par seconde, toujours avec la dernière version (jamais d'attente sans fin).
                .conflate()
                .collect { i ->
                    held.first { !it }
                    val t0 = System.currentTimeMillis()
                    val built = withContext(Dispatchers.Default) { build(i.rows, i.yt + i.pod, i.providers) }
                    _state.value = built
                    _sorted.value = i.rows
                    android.util.Log.i("MissaXUniverses", "${System.currentTimeMillis() - t0} ms : " +
                        built.entries.sortedBy { it.key }.joinToString { "${it.key}=${it.value.tiles.size}/${it.value.rows.size}" })
                    // Catalogue entièrement classé : le tri relu du disque ne sert plus.
                    if (Catalog.state.value.loaded) saved.release()
                    saved.save(placedRows, harvesting = Catalog.state.value.refreshing)
                    // Box : le tri ne prend jamais plus d'un tiers du temps pendant une récolte.
                    val took = System.currentTimeMillis() - t0
                    delay(if (com.missax.core.Prefs.lightDevice) (took * 2).coerceIn(1_000, 45_000) else 1_000)
                }
        }
    }

    /** Place d'un titre : son univers, sa clé de dédoublonnage et ses catégories. */
    internal class Placed(val universe: String, val item: XItem, val key: String, val categories: List<String>)

    /**
     * Places déjà calculées, rangée par rangée (même objet, mêmes univers réglés) : pendant une
     * récolte, seules les nouvelles rangées sont classées. Mesuré sur une TV : 60 s par passage sinon.
     */
    private var placedRows = java.util.IdentityHashMap<XRow, Pair<Set<String>, List<Placed>>>()

    private suspend fun build(
        raw: List<XRow>,
        yt: Map<String, List<YouTubeCatalog.Row>>,
        providers: List<MainAPI>,
    ): Map<String, UniverseContent> {
        val apis = providers.associateBy { it.name }
        // univers -> clé de dédoublonnage -> (tuile en construction)
        val buckets = HashMap<String, LinkedHashMap<String, MutableTile>>()

        val known = placedRows
        val kept = java.util.IdentityHashMap<XRow, Pair<Set<String>, List<Placed>>>()
        for (row in raw) {
            yield()
            held.first { !it }
            val api = apis[row.source]
            val configured = api?.let { Extensions.universesOf(it) } ?: row.universes
            val forced: Set<String>? = configured.takeIf { it.isNotEmpty() }
            known[row]?.takeIf { it.first == configured }?.let { done ->
                kept[row] = done
                done.second.forEach { add(buckets, it) }
                continue
            }
            savedSort?.find(row, configured)?.let { done ->
                kept[row] = configured to done
                done.forEach { add(buckets, it) }
                continue
            }
            val placed = ArrayList<Placed>(row.items.size * 2)
            for (item in row.items) {
                val auto = MediaUniverseClassifier.classifyAllUniverses(
                    type = item.type,
                    title = item.name,
                    sectionName = row.title,
                    providerSupportedTypes = api?.supportedTypes ?: row.types,
                    url = item.url,
                )
                val universes = if (forced == null) auto - EXPLICIT_ONLY else MissaContentSieve.sift(forced, auto)
                for (u in universes) {
                    val cats = MediaUniverseClassifier.categorizeForUniverse(
                        universeId = u, title = item.name, sectionName = row.title,
                        effectiveType = item.type, url = item.url,
                    ).map { it.id }.ifEmpty { listOf(catalogCategory(u)) }
                    placed += place(u, item, cats)
                }
                // Accueil (demande du propriétaire) : chaque rangée ne montre que ce qui vient
                // vraiment de son univers. Une seule rangée par titre, d'après son type et ses
                // univers ; jamais de « Musiques, Podcasts & Radio » pour un titre d'extension
                // (ces rangées viennent des catalogues audio et YouTube).
                homeCategoryOf(item.type, universes)?.let { cat ->
                    val trending = cat == MissaCategory.HOME_MOVIES.id || cat == MissaCategory.HOME_SERIES.id
                    val extra = if (trending && MediaUniverseClassifier.categorizeForUniverse(
                            universeId = "home", title = item.name, sectionName = row.title,
                            effectiveType = item.type, url = item.url,
                        ).contains(MissaCategory.HOME_TRENDING)) listOf(MissaCategory.HOME_TRENDING.id) else emptyList()
                    placed += place("home", item, extra + cat)
                }
            }
            placed.forEach { add(buckets, it) }
            kept[row] = configured to placed
        }
        placedRows = kept
        // YouTube (Docs & Live, Enfants).
        for ((u, rows) in yt) for (r in rows) for (item in r.items) {
            add(buckets, u, item, listOf(r.category.id))
            if (u == "kids") add(buckets, "home", item, listOf(MissaCategory.HOME_FAMILY.id))
            if (u == "music" || u == "podcasts") add(buckets, "home", item, listOf(MissaCategory.HOME_AUDIO.id))
        }

        val out = HashMap<String, UniverseContent>()
        for ((u, map) in buckets) {
            val tiles = map.values.map { it.toTile() }
            out[u] = UniverseContent(
                rows = rowsOf(u, tiles, yt[u].orEmpty()),
                tiles = tiles,
                sources = tiles.flatMap { t -> t.sources.map { it.apiName }.distinct() }
                    .groupingBy { it }.eachCount(),
                searchOnly = providers.filter { !it.hasMainPage && allowed(it, u) }.map { it.name },
            )
        }
        return out
    }

    /** L'extension [api] a-t-elle sa place dans l'univers [universe] ? (aussi pour la recherche) */
    fun allowed(api: MainAPI, universe: String): Boolean {
        val configured = Extensions.universesOf(api)
        if (configured.isEmpty()) return universe !in EXPLICIT_ONLY
        return universe in configured
    }

    private class MutableTile(var primary: XItem) {
        val sources = ArrayList<XItem>()
        val categories = LinkedHashSet<String>()
        fun toTile() = Tile(primary, sources.distinctBy { it.apiName }, categories.toList())
    }

    private fun place(u: String, item: XItem, cats: List<String>) =
        Placed(u, item, MediaUniverseClassifier.normalizeTitleKey(item.name, u) + "|" + groupOf(item.type), cats)

    private fun add(buckets: HashMap<String, LinkedHashMap<String, MutableTile>>, u: String, item: XItem, cats: List<String>) =
        add(buckets, place(u, item, cats))

    private fun add(buckets: HashMap<String, LinkedHashMap<String, MutableTile>>, p: Placed) {
        val item = p.item
        val map = buckets.getOrPut(p.universe) { LinkedHashMap() }
        val tile = map.getOrPut(p.key) { MutableTile(item) }
        tile.sources += item
        tile.categories += p.categories
        // L'affiche la plus complète devient la principale.
        if (tile.primary.poster == null && item.poster != null) tile.primary = item
    }

    internal fun groupOf(type: TvType?) = when (type) {
        TvType.TvSeries, TvType.Anime, TvType.Cartoon, TvType.AsianDrama, TvType.OVA -> "s"
        TvType.Live -> "l"
        else -> "m"
    }

    private fun catalogCategory(u: String) = when (u) {
        "films" -> MissaCategory.FILMS_CATALOG.id
        "series" -> MissaCategory.SERIES_CATALOG.id
        "documentaries" -> MissaCategory.DOCS_ALL.id
        "shorts" -> MissaCategory.SHORTS_ALL.id
        "kids" -> MissaCategory.KIDS_ALL.id
        "live_tv" -> MissaCategory.LIVE_ALL.id
        "sports" -> MissaCategory.SPORTS_ALL.id
        "music" -> MissaCategory.MUSIC_ALL.id
        "podcasts" -> MissaCategory.PODCASTS_ALL.id
        "radio" -> MissaCategory.RADIO_ALL.id
        else -> MissaCategory.HOME_SELECTION.id
    }

    /**
     * Rangée de l'Accueil d'un titre d'extension, d'après son type et les univers où il est
     * classé : films → Films, séries → Séries, chaînes → En direct, dessins animés de l'univers
     * Enfants → Famille. Documentaires, audio et le reste : pas sur l'Accueil.
     */
    private fun homeCategoryOf(type: TvType?, universes: Set<String>): String? = when {
        type == TvType.Live -> MissaCategory.HOME_LIVE.id.takeIf { "live_tv" in universes || "sports" in universes }
        "kids" in universes && type == TvType.Cartoon -> MissaCategory.HOME_FAMILY.id
        type == TvType.Movie || type == TvType.AnimeMovie -> MissaCategory.HOME_MOVIES.id.takeIf { "films" in universes }
        type == TvType.TvSeries || type == TvType.Anime || type == TvType.AsianDrama || type == TvType.Cartoon || type == TvType.OVA ->
            MissaCategory.HOME_SERIES.id.takeIf { "series" in universes || "kids" in universes }
        else -> null
    }

    /** Rangées de l'Accueil (5.1) d'après l'univers d'origine d'un titre. */
    private fun homeCategory(u: String) = when (u) {
        "films" -> MissaCategory.HOME_MOVIES.id
        "series" -> MissaCategory.HOME_SERIES.id
        "live_tv", "sports" -> MissaCategory.HOME_LIVE.id
        "kids" -> MissaCategory.HOME_FAMILY.id
        "music", "podcasts", "radio" -> MissaCategory.HOME_AUDIO.id
        else -> MissaCategory.HOME_SELECTION.id
    }

    /**
     * Fraîcheur d'un titre pour l'Accueil (demande du propriétaire : des contenus récents, « de
     * l'heure ») : année de sortie (cette année > l'an dernier > ...) et rubrique « nouveautés /
     * tendances » de l'extension. Plus c'est grand, plus c'est récent.
     */
    private fun freshness(t: Tile, thisYear: Int): Int {
        val year = t.sources.mapNotNull { it.year }.maxOrNull() ?: t.item.year
        val byYear = when {
            year == null -> 0
            year >= thisYear -> 4
            year == thisYear - 1 -> 3
            year == thisYear - 2 -> 1
            else -> -3
        }
        return byYear + if (MissaCategory.HOME_TRENDING.id in t.categories) 2 else 0
    }

    private fun rowsOf(u: String, tiles: List<Tile>, yt: List<YouTubeCatalog.Row>): List<URow> {
        val ytById = yt.associateBy { it.category.id }
        val byCat = LinkedHashMap<String, MutableList<Tile>>()
        tiles.forEach { t -> t.categories.forEach { byCat.getOrPut(it) { ArrayList() } += t } }
        if (u == "home") {
            // Accueil : les plus récents d'abord dans chaque rangée (tri stable : à fraîcheur
            // égale, l'ordre des extensions est gardé) ; les titres anciens (plus de 3 ans) sont
            // retirés tant qu'il en reste assez.
            val thisYear = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR)
            for ((id, list) in byCat.entries.toList()) {
                val sorted = list.sortedByDescending { freshness(it, thisYear) }
                val recent = sorted.filter { t ->
                    val y = t.sources.mapNotNull { it.year }.maxOrNull() ?: t.item.year
                    y == null || y >= thisYear - 3
                }
                byCat[id] = (if (recent.size >= 8) recent else sorted).toMutableList()
            }
        }
        val rows = byCat.mapNotNull { (id, list) ->
            if (list.size < 3) return@mapNotNull null
            val missa = MissaCategory.fromId(id)
            val ytCat = ytById[id]?.category
            when {
                missa != null -> URow(id, missa.rowTitleRes, missa.chipLabelRes, missa.editorialRank, list.take(ROW_MAX))
                ytCat != null -> URow(id, ytCat.titleRes, ytCat.chipRes, ytCat.rank, list.take(ROW_MAX), horizontal = ytCat.horizontal)
                else -> null
            }
        }
        // Accueil : ordre imposé par le cahier des charges (5.1).
        if (u == "home") {
            val order = listOf(
                MissaCategory.HOME_TRENDING, MissaCategory.HOME_MOVIES, MissaCategory.HOME_SERIES,
                MissaCategory.HOME_LIVE, MissaCategory.HOME_FAMILY, MissaCategory.HOME_AUDIO,
                MissaCategory.HOME_SELECTION,
            ).map { it.id }
            return rows.filter { it.id in order }.sortedBy { order.indexOf(it.id) }
        }
        return rows.sortedBy { it.rank }
    }
}
