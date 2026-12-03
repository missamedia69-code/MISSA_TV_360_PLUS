package com.missax.core.player

import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.missax.core.catalog.XItem

/** Un film, un direct ou un épisode lisible. */
data class Ep(val data: String, val title: String, val season: Int? = null, val episode: Int? = null)

/**
 * Ce qui se lit (pour la reprise, l'historique et l'épisode suivant).
 * [show] : le titre (la série, pas l'épisode) ; [episodes] : tous les épisodes, dans l'ordre.
 */
data class PlayMeta(
    val show: XItem,
    val universe: String,
    val dataUrl: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val startMs: Long = 0,
    val episodes: List<Ep> = emptyList(),
    val audio: Boolean = false,
) {
    val next: Ep?
        get() {
            val i = episodes.indexOfFirst { it.data == dataUrl }
            return if (i >= 0) episodes.getOrNull(i + 1) else null
        }

    fun with(ep: Ep, startMs: Long = 0) =
        copy(dataUrl = ep.data, title = ep.title, season = ep.season, episode = ep.episode, startMs = startMs)

    companion object {
        fun episodeTitle(show: String, ep: Episode): String {
            val number = listOfNotNull(ep.season?.let { "S$it" }, ep.episode?.let { "E$it" }).joinToString("")
            return listOf(show, number, ep.name.orEmpty()).filter { it.isNotBlank() }.joinToString(" · ")
        }

        /** Les épisodes d'une fiche, saison puis numéro (un film ou un direct = un seul). */
        fun episodesOf(data: LoadResponse): List<Ep> = when (data) {
            is MovieLoadResponse -> listOf(Ep(data.dataUrl, data.name))
            is LiveStreamLoadResponse -> listOf(Ep(data.dataUrl, data.name))
            is TvSeriesLoadResponse -> sorted(data.episodes).map { Ep(it.data, episodeTitle(data.name, it), it.season, it.episode) }
            is AnimeLoadResponse -> sorted(data.episodes.values.maxByOrNull { it.size }.orEmpty())
                .map { Ep(it.data, episodeTitle(data.name, it), it.season, it.episode) }
            else -> emptyList()
        }

        private fun sorted(list: List<Episode>) =
            list.sortedWith(compareBy({ it.season ?: 1 }, { it.episode ?: Int.MAX_VALUE }))
    }
}
