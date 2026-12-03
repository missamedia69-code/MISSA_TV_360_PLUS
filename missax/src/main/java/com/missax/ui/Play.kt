package com.missax.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.missax.XApp
import com.missax.core.catalog.Details
import com.missax.core.catalog.XItem
import com.missax.core.player.Links
import com.missax.core.universe.Tile
import com.missax.core.youtube.YouTube
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lancements de lecture communs (vignettes, carrousel, fiche). */
object Play {

    /** Vignette : les vidéos YouTube se lisent tout de suite, le reste ouvre la fiche. */
    fun open(context: Context, tile: Tile) {
        if (tile.item.isYouTube) youtube(context, tile.item) else Nav.openTile(tile)
    }

    fun open(context: Context, item: XItem) {
        if (item.isYouTube) youtube(context, item) else Nav.open(Screen.Detail(item))
    }

    fun youtube(context: Context, item: XItem) {
        val id = YouTube.videoId(item.url) ?: return
        Links.playYouTube(context.applicationContext, id, item.name)
        Nav.open(Screen.Player())
    }

    /** Ce que « Regarder » lit d'une fiche : le film, le direct ou le premier épisode. */
    fun firstData(data: LoadResponse): Pair<String, String>? = when (data) {
        is MovieLoadResponse -> data.dataUrl to data.name
        is LiveStreamLoadResponse -> data.dataUrl to data.name
        is TvSeriesLoadResponse -> data.episodes.minWithOrNull(compareBy({ it.season ?: 1 }, { it.episode ?: 0 }))
            ?.let { it.data to episodeTitle(data.name, it) }
        is AnimeLoadResponse -> data.episodes.values.maxByOrNull { it.size }
            ?.minWithOrNull(compareBy({ it.season ?: 1 }, { it.episode ?: 0 }))
            ?.let { it.data to episodeTitle(data.name, it) }
        else -> null
    }

    /** « Regarder » depuis le carrousel : lecture directe, la fiche si rien n'est lisible. */
    fun watch(context: Context, tile: Tile) {
        val item = tile.item
        if (item.isYouTube) return youtube(context, item)
        val app = context.applicationContext
        XApp.scope.launch {
            val data = Details.load(item, 20_000)
            val api = Details.api(item)
            val first = data?.let { firstData(it) }
            withContext(Dispatchers.Main) {
                if (api == null || first == null) Nav.openTile(tile)
                else {
                    Links.loadAndPlay(app, api, first.first, first.second)
                    Nav.open(Screen.Player())
                }
            }
        }
    }

    fun online(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

fun episodeTitle(show: String, ep: com.lagradost.cloudstream3.Episode): String {
    val number = listOfNotNull(ep.season?.let { "S$it" }, ep.episode?.let { "E$it" }).joinToString("")
    return listOf(show, number, ep.name.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
}
