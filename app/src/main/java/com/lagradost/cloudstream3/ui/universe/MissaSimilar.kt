package com.lagradost.cloudstream3.ui.universe

import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.ui.search.MissaSearchMerge

/**
 * 4.9.8 : « Contenus similaires » de la fiche d'un film ou d'une série.
 *
 * Les extensions fournissent souvent leurs propres recommandations ; beaucoup n'en donnent
 * aucune. La section ne doit jamais rester vide : on prend alors, dans le catalogue déjà
 * chargé, les titres du même genre (même nature : film ou série) qui partagent le plus de
 * thèmes (tags) avec la fiche ouverte. Fonction PURE (testée sur la JVM).
 */
object MissaSimilar {

    private fun isSeries(type: TvType?): Boolean = type in setOf(
        TvType.TvSeries, TvType.Anime, TvType.AsianDrama, TvType.Cartoon, TvType.OVA
    )

    /**
     * Jusqu'à [limit] titres de [entries] proches de la fiche ([title], [type], [tags]).
     * Un titre qui ne partage aucun thème n'est gardé que si la fiche n'a pas de thèmes
     * connus (on prend alors la même nature, dans l'ordre du catalogue).
     */
    fun fromCatalog(
        entries: List<UnifiedCatalogEntry>,
        title: String,
        type: TvType?,
        tags: List<String>,
        limit: Int = 18,
    ): List<SearchResponse> {
        val self = MissaSearchMerge.normalize(title)
        val wanted = tags.map { MissaSearchMerge.normalize(it) }.filter { it.isNotEmpty() }.toSet()
        val series = isSeries(type)
        return entries.asSequence()
            .filter { MissaSearchMerge.normalize(it.primary.name) != self }
            .filter { it.effectiveType == null || type == null || isSeries(it.effectiveType) == series }
            .filter { it.effectiveType != TvType.Live && it.effectiveType != TvType.NSFW }
            .mapIndexed { index, e ->
                val theirTags = (e.details?.tags ?: e.cachedTags).map { MissaSearchMerge.normalize(it) }.toSet()
                val shared = if (wanted.isEmpty()) 0 else theirTags.count { it in wanted }
                Triple(e, shared, index)
            }
            .filter { wanted.isEmpty() || it.second > 0 }
            .sortedWith(compareByDescending<Triple<UnifiedCatalogEntry, Int, Int>> { it.second }.thenBy { it.third })
            .take(limit)
            .map { it.first.primary }
            .toList()
    }
}
