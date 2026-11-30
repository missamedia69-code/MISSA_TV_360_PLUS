package com.lagradost.cloudstream3.ui.search

import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import java.text.Normalizer
import java.util.Locale

/**
 * 4.9.8 : rangée « Meilleurs résultats » en tête de la recherche.
 *
 * Les résultats arrivent extension par extension : le même film apparaissait dans 5 rangées
 * (une par extension) et il fallait faire défiler pour trouver le bon. Cette rangée réunit
 * les titres de toutes les extensions, **une seule fois chacun**, les plus proches du texte
 * cherché d'abord. Les rangées par extension restent en dessous (pour choisir une source).
 * Fonctions PURES (testées sur la JVM).
 */
object MissaSearchMerge {

    /** Titre ramené à sa forme simple : minuscules, sans accents ni ponctuation. */
    internal fun normalize(title: String): String {
        val noAccents = Normalizer.normalize(title, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return noAccents.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    /** Film ou série : un film et une série du même nom ne sont pas fusionnés. */
    private fun kind(type: TvType?): String = when (type) {
        TvType.TvSeries, TvType.Anime, TvType.AsianDrama, TvType.Cartoon, TvType.OVA -> "s"
        TvType.Live -> "l"
        else -> "f"
    }

    /** Proximité avec le texte cherché : 0 = identique, 1 = commence par, 2 = contient, 3 = autre. */
    internal fun closeness(title: String, query: String): Int {
        val t = normalize(title)
        val q = normalize(query)
        if (q.isEmpty()) return 3
        return when {
            t == q -> 0
            t.startsWith(q) -> 1
            t.contains(q) -> 2
            q.split(' ').all { it.isNotEmpty() && t.contains(it) } -> 2
            else -> 3
        }
    }

    /**
     * Titres des [rows] (dans l'ordre des extensions), sans doublon, les plus proches de
     * [query] d'abord, au plus [limit]. Vide quand une seule extension a répondu : la rangée
     * n'apporterait rien.
     */
    fun bestResults(rows: List<List<SearchResponse>>, query: String, limit: Int = 30): List<SearchResponse> {
        if (rows.count { it.isNotEmpty() } < 2) return emptyList()
        val seen = HashSet<String>()
        val unique = ArrayList<Pair<SearchResponse, Int>>()
        var order = 0
        // Une rangée après l'autre, mais en alternant : le 1er résultat de chaque extension,
        // puis le 2e… pour qu'une seule extension bavarde ne remplisse pas tout.
        val maxLen = rows.maxOf { it.size }
        for (i in 0 until maxLen) {
            for (row in rows) {
                val item = row.getOrNull(i) ?: continue
                val key = normalize(item.name) + "|" + kind(item.type)
                if (key.startsWith("|") || !seen.add(key)) continue
                unique.add(item to order++)
            }
        }
        return unique
            .sortedWith(compareBy<Pair<SearchResponse, Int>> { closeness(it.first.name, query) }.thenBy { it.second })
            .take(limit)
            .map { it.first }
    }
}
