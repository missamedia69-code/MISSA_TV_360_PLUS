package com.missax.core.catalog

import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import org.json.JSONArray
import org.json.JSONObject

/** Une affiche (film, série...) d'une extension. */
data class XItem(
    val name: String,
    val url: String,
    val apiName: String,
    val poster: String?,
    val type: TvType?,
    /** En-têtes exigés par certaines sources pour afficher l'affiche. */
    val posterHeaders: Map<String, String>? = null,
) {
    /** Clé de dédoublonnage : même titre et même genre de contenu. */
    val key: String get() = normalize(name) + "|" + Universe.of(type).id

    fun toJson(): JSONObject = JSONObject()
        .put("n", name).put("u", url).put("a", apiName)
        .put("p", poster ?: JSONObject.NULL).put("t", type?.name ?: JSONObject.NULL)
        .put("h", posterHeaders?.let { JSONObject(it) } ?: JSONObject.NULL)

    companion object {
        fun from(r: SearchResponse) = XItem(r.name, r.url, r.apiName, r.posterUrl, r.type, r.posterHeaders?.takeIf { it.isNotEmpty() })

        fun fromJson(o: JSONObject) = XItem(
            o.getString("n"), o.getString("u"), o.getString("a"),
            o.optString("p").takeIf { it.isNotBlank() && it != "null" },
            o.optString("t").let { t -> TvType.entries.firstOrNull { it.name == t } },
            o.optJSONObject("h")?.let { h -> h.keys().asSequence().associateWith { h.getString(it) } },
        )

        fun normalize(s: String) = s.lowercase()
            .replace(Regex("\\(\\d{4}\\)|\\[.*?]"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    }
}

/** Une rangée de l'accueil. */
data class XRow(
    val title: String,
    val source: String,
    val universe: Universe,
    val horizontal: Boolean,
    val items: List<XItem>,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("t", title).put("s", source).put("u", universe.id).put("h", horizontal)
        .put("i", JSONArray().apply { items.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): XRow {
            val arr = o.getJSONArray("i")
            return XRow(
                o.getString("t"), o.getString("s"), Universe.byId(o.getString("u")), o.getBoolean("h"),
                (0 until arr.length()).map { XItem.fromJson(arr.getJSONObject(it)) },
            )
        }
    }
}

/** Univers de l'accueil, d'après config.json et le genre des contenus. */
enum class Universe(val id: String) {
    MOVIES("films"), SERIES("series"), LIVE("direct"), OTHER("autres");

    companion object {
        fun byId(id: String) = entries.firstOrNull { it.id == id } ?: OTHER

        fun of(type: TvType?): Universe = when (type) {
            TvType.Movie, TvType.AnimeMovie, TvType.Documentary, TvType.Torrent -> MOVIES
            TvType.TvSeries, TvType.Anime, TvType.Cartoon, TvType.AsianDrama, TvType.OVA -> SERIES
            TvType.Live -> LIVE
            else -> OTHER
        }
    }
}
