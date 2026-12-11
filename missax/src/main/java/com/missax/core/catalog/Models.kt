package com.missax.core.catalog

import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvType
import org.json.JSONArray
import org.json.JSONObject

/** Une affiche (film, série, vidéo YouTube...) d'une extension ou d'un fournisseur intégré. */
data class XItem(
    val name: String,
    val url: String,
    val apiName: String,
    val poster: String?,
    val type: TvType?,
    /** En-têtes exigés par certaines sources pour afficher l'affiche. */
    val posterHeaders: Map<String, String>? = null,
    /** Note sur 10 (0 = inconnue). */
    val score: Double = 0.0,
    val year: Int? = null,
    /** Durée en minutes (vidéos YouTube). */
    val minutes: Int? = null,
    /** Texte secondaire (chaîne YouTube...). */
    val subtitle: String? = null,
    val live: Boolean = false,
) {
    val isYouTube: Boolean get() = url.startsWith(YT_PREFIX)

    fun toJson(): JSONObject = JSONObject()
        .put("n", name).put("u", url).put("a", apiName)
        .put("p", poster ?: JSONObject.NULL).put("t", type?.name ?: JSONObject.NULL)
        .put("h", posterHeaders?.let { JSONObject(it) } ?: JSONObject.NULL)
        .put("s", score).put("y", year ?: JSONObject.NULL).put("m", minutes ?: JSONObject.NULL)
        .put("st", subtitle ?: JSONObject.NULL).put("l", live)

    companion object {
        const val YT_PREFIX = "yt:"

        /** Texte de recherche : minuscules, sans année ni ponctuation. */
        fun normalize(s: String) = s.lowercase()
            .replace(YEAR_TAGS, "")
            .replace(PUNCTUATION, " ").trim()

        // Compilées une fois : la recherche locale normalise des dizaines de milliers de titres.
        private val YEAR_TAGS = Regex("""\(\d{4}\)|\[.*?]""")
        private val PUNCTUATION = Regex("""[^\p{L}\p{N}]+""")

        fun from(r: SearchResponse) = XItem(
            r.name, r.url, r.apiName, r.posterUrl, r.type,
            r.posterHeaders?.takeIf { it.isNotEmpty() },
            score = runCatching { r.score?.toDouble(10) }.getOrNull() ?: 0.0,
        )

        private fun JSONObject.str(k: String) = optString(k).takeIf { it.isNotBlank() && it != "null" }

        fun fromJson(o: JSONObject) = XItem(
            o.getString("n"), o.getString("u"), o.getString("a"),
            o.str("p"),
            o.optString("t").let { t -> TvType.entries.firstOrNull { it.name == t } },
            o.optJSONObject("h")?.let { h -> h.keys().asSequence().associateWith { h.getString(it) } },
            score = o.optDouble("s", 0.0).takeIf { !it.isNaN() } ?: 0.0,
            year = o.optInt("y", 0).takeIf { it > 0 },
            minutes = o.optInt("m", 0).takeIf { it > 0 },
            subtitle = o.str("st"),
            live = o.optBoolean("l", false),
        )
    }
}

/** Une rangée brute de la page d'accueil d'une source (avant classement par univers). */
data class XRow(
    val title: String,
    val source: String,
    val horizontal: Boolean,
    val items: List<XItem>,
    /** Types annoncés par la source et univers réglés pour elle (classement sans attendre les extensions). */
    val types: Set<TvType> = emptySet(),
    val universes: Set<String> = emptySet(),
) {
    fun toJson(): JSONObject = JSONObject()
        .put("t", title).put("s", source).put("h", horizontal)
        .put("ty", JSONArray().apply { types.forEach { put(it.name) } })
        .put("un", JSONArray().apply { universes.forEach { put(it) } })
        .put("i", JSONArray().apply { items.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): XRow {
            val arr = o.getJSONArray("i")
            val ty = o.optJSONArray("ty")
            val un = o.optJSONArray("un")
            return XRow(
                o.getString("t"), o.getString("s"), o.optBoolean("h"),
                (0 until arr.length()).map { XItem.fromJson(arr.getJSONObject(it)) },
                types = ty?.let { a -> (0 until a.length()).mapNotNull { i -> TvType.entries.firstOrNull { it.name == a.getString(i) } }.toSet() }.orEmpty(),
                universes = un?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty(),
            )
        }
    }
}
