package com.missax.core.search

import android.util.Log
import com.missax.core.catalog.XItem
import com.missax.core.live.Channel
import com.missax.core.live.LiveTv
import com.missax.core.plugins.Extensions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import com.lagradost.cloudstream3.TvType
import com.missax.core.audio.Radio
import com.missax.core.universe.MediaUniverseClassifier
import com.missax.core.universe.Universes
import com.missax.core.universe.XUniverse

/**
 * Recherche : toutes les extensions + les chaînes TV, résultats au fil de l'eau. Avec un
 * univers choisi (« Rechercher dans »), seulement ce qui appartient à cet univers : titres déjà
 * classés dans l'univers, extensions autorisées dans l'univers (résultats triés par le même
 * classement que les pages), chaînes pour TV Direct, stations pour Radio.
 */
object Search {
    private const val TAG = "MissaXSearch"
    /** Clé de [Results.bySource] des titres déjà présents dans l'univers choisi. */
    const val LOCAL = "\u0000local"

    data class Results(
        val channels: List<Channel> = emptyList(),
        /** Résultats par source, dans l'ordre d'arrivée. */
        val bySource: List<Pair<String, List<XItem>>> = emptyList(),
        val pending: Int = 0,
    )

    /** Tout le travail (filtre des chaînes, extensions) se fait hors du fil de l'interface. */
    fun search(query: String, universe: XUniverse? = null): Flow<Results> = channelFlow {
        val q = query.trim()
        if (q.length < 2) { send(Results()); return@channelFlow }
        val needle = XItem.normalize(q)
        val u = universe?.takeIf { it != XUniverse.HOME }
        val wantsChannels = u == null || u == XUniverse.LIVE
        fun matching(all: List<Channel>) = all.filter { XItem.normalize(it.name).contains(needle) }.take(if (u == null) 40 else 200)
        val listReady = LiveTv.state.value.channels.isNotEmpty()
        val channels = if (wantsChannels) matching(LiveTv.state.value.channels) else emptyList()
        // Titres déjà classés dans l'univers (YouTube, podcasts, extensions) : immédiats.
        val local = when {
            u == XUniverse.LIVE || u == XUniverse.GAMES -> emptyList()
            // Box : les titres déjà récoltés s'affichent tout de suite (la recherche par lots est lente).
            u == null -> if (!Extensions.batchMode) emptyList() else com.missax.core.catalog.Catalog.state.value.rows
                .asSequence().flatMap { it.items }.filter { XItem.normalize(it.name).contains(needle) }
                .distinctBy { it.apiName + it.url }.take(60).toList()
            else -> Universes.state.value[u.id]?.tiles.orEmpty()
                .filter { XItem.normalize(it.item.name).contains(needle) }.take(60).map { it.item }
        }
        val providers = when (u) {
            null -> Extensions.state.value.providers.filter { it.name != "NONE" }
            XUniverse.LIVE, XUniverse.GAMES, XUniverse.RADIO -> emptyList()
            else -> Extensions.state.value.providers.filter { it.name != "NONE" && Universes.allowed(it, u.id) }
        }
        val radio = u == XUniverse.RADIO
        val batch = Extensions.batchMode && u != XUniverse.LIVE && u != XUniverse.GAMES && u != XUniverse.RADIO
        var current = Results(channels, if (local.isEmpty()) emptyList() else listOf(LOCAL to local),
            (if (batch) Extensions.installedCount() else providers.size) + (if (radio) 1 else 0))
        send(current)
        val lock = Any()
        fun publish(name: String, items: List<XItem>): Results = synchronized(lock) {
            current = current.copy(
                bySource = if (items.isEmpty()) current.bySource else current.bySource + (name to items),
                pending = current.pending - 1,
            )
            current
        }
        val semaphore = Semaphore(if (com.missax.core.Prefs.lightDevice) 4 else 8) // box 1 Go : 4
        coroutineScope {
            // Box : la liste des chaînes est lue en ouvrant la recherche ; elles s'ajoutent dès qu'elle est prête.
            if (wantsChannels && !listReady) launch {
                val all = withTimeoutOrNull(30_000) { LiveTv.state.first { it.channels.isNotEmpty() } }?.channels ?: return@launch
                val late = matching(all)
                send(synchronized(lock) { current = current.copy(channels = late); current })
            }
            if (radio) launch {
                val found = withTimeoutOrNull(20_000) { runCatching { Radio.search(q) }.getOrNull() }.orEmpty()
                send(publish(Radio.API_NAME, found))
            }
            suspend fun searchIn(api: com.lagradost.cloudstream3.MainAPI): List<XItem> = semaphore.withPermit {
                withTimeoutOrNull(20_000) {
                    runCatching { api.search(q, 1)?.items }
                        .onFailure { Log.w(TAG, "${api.name} : $it") }.getOrNull()
                }
            }.orEmpty().map { XItem.from(it) }
                .let { list -> if (u == null) list else list.filter { belongs(it, api, u) } }
            val found = java.util.Collections.synchronizedSet(HashSet<String>())
            if (batch) launch {
                // Box 2 Go : extensions chargées quelques-unes à la fois (une par fichier dans « pending »).
                Extensions.forEachBatch(prefer = hits()) { apis ->
                    val files = apis.mapNotNull { it.sourcePlugin }.toSet()
                    coroutineScope {
                        apis.filter { it.name != "NONE" && (u == null || Universes.allowed(it, u.id)) }
                            .map { api -> launch { val items = searchIn(api); synchronized(lock) {
                                if (items.isNotEmpty()) { current = current.copy(bySource = current.bySource + (api.name to items)); found += api.name }
                            } } }
                    }
                    // Extensions sans source (échec de chargement) comptées aussi : 6 par lot au plus.
                    synchronized(lock) { current = current.copy(pending = maxOf(0, current.pending - maxOf(files.size, 1))) }
                    send(current)
                }
                synchronized(lock) { current = current.copy(pending = 0) }
                send(current)
                if (found.isNotEmpty()) com.missax.core.Prefs.putString(HITS, (hits() + found).joinToString("\n"))
            } else providers.forEach { api ->
                launch { send(publish(api.name, searchIn(api))) }
            }
        }
    }.flowOn(Dispatchers.IO)

    private const val HITS = "search_hits"

    /** Sources qui ont déjà donné des résultats : interrogées en premier sur box. */
    private fun hits(): Set<String> = com.missax.core.Prefs.getString(HITS)?.split('\n')?.filter { it.isNotBlank() }?.toSet().orEmpty()

    /** Le résultat [item] de [api] appartient-il à l'univers [u] ? Même classement que les pages. */
    private fun belongs(item: XItem, api: com.lagradost.cloudstream3.MainAPI, u: XUniverse): Boolean {
        val auto = MediaUniverseClassifier.classifyAllUniverses(
            type = item.type, title = item.name, providerSupportedTypes = api.supportedTypes, url = item.url,
        )
        if (u.id in auto) return true
        // Classement inconnu : on se fie au type annoncé par l'extension.
        if (auto.isNotEmpty()) return false
        return when (u) {
            XUniverse.FILMS -> item.type in MOVIES
            XUniverse.SERIES -> item.type in SERIES
            else -> Extensions.universesOf(api).contains(u.id)
        }
    }

    private val MOVIES = setOf(TvType.Movie, TvType.AnimeMovie, TvType.Torrent, null)
    private val SERIES = setOf(TvType.TvSeries, TvType.Anime, TvType.AsianDrama, TvType.Cartoon, TvType.OVA)
}
