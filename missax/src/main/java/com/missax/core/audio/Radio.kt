package com.missax.core.audio

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.missax.core.catalog.XItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Radios : la « Sélection MISSA » (flux vérifiés, `assets/radio/selection.json`) et les
 * 51 000 stations de Radio Browser (miroirs essayés l'un après l'autre).
 */
object Radio {
    private const val TAG = "MissaXRadio"
    const val API_NAME = "Radio"
    private const val UA = "MISSA-X-TV/1.0 (Android)"

    private val mirrors = listOf(
        "https://de1.api.radio-browser.info", "https://fi1.api.radio-browser.info",
        "https://nl1.api.radio-browser.info", "https://at1.api.radio-browser.info",
    )
    @Volatile private var mirror = 0

    /** Adresses de secours des stations de la sélection (url -> secours). */
    private val backups = ConcurrentHashMap<String, List<String>>()
    private var selection: List<XItem>? = null

    fun fallbacks(item: XItem): List<String> = backups[item.url].orEmpty()

    /** Logos de secours (url de la station -> images) : beaucoup de logos déclarés sont absents ou morts. */
    private val logoBackups = ConcurrentHashMap<String, List<String>>()

    /** Images à essayer dans l'ordre pour le logo de [item] : le sien, puis les secours. */
    fun logos(item: XItem): List<String> =
        (listOfNotNull(item.poster) + logoBackups[item.url].orEmpty()).distinct()

    /** Icône du site de la station (service d'icônes de Google, 128 px). */
    private fun siteIcon(homepage: String?): String? {
        val host = runCatching { java.net.URI(homepage?.trim().orEmpty()).host }.getOrNull()?.removePrefix("www.")
        return host?.takeIf { it.contains('.') }?.let { "https://www.google.com/s2/favicons?domain=$it&sz=128" }
    }

    fun station(name: String, url: String, logo: String?, genre: String?) =
        XItem(name, url, API_NAME, logo?.takeIf { it.isNotBlank() }, TvType.Live, subtitle = genre?.takeIf { it.isNotBlank() }, live = true)

    fun selection(context: Context): List<XItem> = selection ?: runCatching {
        val arr = JSONArray(context.assets.open("radio/selection.json").bufferedReader().readText())
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val url = o.getString("streamUrl")
            o.optJSONArray("fallbackUrls")?.let { a -> backups[url] = (0 until a.length()).map { a.getString(it) } }
            o.optJSONArray("logoFallbackUrls")?.let { a -> logoBackups[url] = (0 until a.length()).map { a.getString(it) }.filter { it.isNotBlank() } }
            station(o.getString("name"), url, o.optString("logoUrl"), o.optString("genre"))
        }
    }.getOrElse { Log.w(TAG, "Sélection : $it"); emptyList() }.also { selection = it }

    private suspend fun get(path: String): String? = withContext(Dispatchers.IO) {
        for (n in mirrors.indices) {
            val i = (mirror + n) % mirrors.size
            val body = runCatching {
                app.baseClient.newCall(
                    Request.Builder().url(mirrors[i] + path).header("User-Agent", UA).build()
                ).execute().use { r -> if (r.isSuccessful) r.body.string() else null }
            }.getOrNull()
            if (body != null) {
                mirror = i
                return@withContext body
            }
        }
        null
    }

    private val cache = ConcurrentHashMap<String, List<XItem>>()

    private suspend fun stations(path: String): List<XItem> {
        cache[path]?.let { return it }
        val text = get(path) ?: return emptyList()
        val list = runCatching {
            val arr = JSONArray(text)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val url = o.optString("url_resolved").ifBlank { o.optString("url") }
                if (url.isBlank() || o.optInt("lastcheckok", 1) == 0) return@mapNotNull null
                val tags = o.optString("tags").split(',').map { it.trim() }.filter { it.isNotEmpty() }.take(3)
                val country = o.optString("countrycode")
                siteIcon(o.optString("homepage"))?.let { logoBackups[url] = listOf(it) }
                station(o.optString("name").trim(), url, o.optString("favicon"),
                    (listOfNotNull(country.takeIf { it.isNotBlank() }) + tags).joinToString(" · "))
            }.distinctBy { it.name.lowercase() }
        }.getOrElse { emptyList() }
        if (list.isNotEmpty()) cache[path] = list
        return list
    }

    private const val Q = "hidebroken=true&order=clickcount&reverse=true"

    suspend fun top() = stations("/json/stations/search?language=french&$Q&limit=120")
    suspend fun byCountry(code: String) = stations("/json/stations/bycountrycodeexact/$code?$Q&limit=300")
    suspend fun byTag(tag: String) = stations("/json/stations/bytagexact/${enc(tag)}?$Q&limit=300")
    suspend fun search(name: String) = stations("/json/stations/search?name=${enc(name)}&$Q&limit=150")

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Pays par continent, pays francophones d'abord. */
    val countries: List<Pair<String, List<String>>> = listOf(
        "europe" to listOf("FR", "BE", "CH", "LU", "MC", "GB", "DE", "ES", "IT", "PT", "NL"),
        "america" to listOf("CA", "HT", "US", "BR", "MQ", "GP", "GF", "MX", "CO", "JM"),
        "africa" to listOf("MA", "DZ", "TN", "CI", "SN", "CM", "CD", "CG", "GA", "BJ", "TG", "BF", "ML", "NE", "GN", "TD", "CF",
            "MG", "RW", "BI", "DJ", "KM", "NG", "GH", "KE", "ZA", "ET", "EG", "TZ", "UG", "AO", "MZ", "ZW"),
        "asia" to listOf("LB", "AE", "SA", "TR", "IN", "JP", "CN"),
        "oceania" to listOf("RE", "NC", "PF", "AU"),
    )

    /** Thèmes du cahier des charges (5.11) -> étiquette Radio Browser. */
    val themes: List<Pair<String, String>> = listOf(
        "Actualités" to "news", "Débats" to "talk", "Chanson française" to "chanson",
        "Gospel" to "gospel", "Chrétien" to "christian", "Islam" to "islamic", "Zouk & Kompa" to "zouk",
        "Reggae" to "reggae", "Hip-hop" to "hip-hop", "R&B" to "rnb", "Jazz" to "jazz", "Pop" to "pop",
        "Rock" to "rock", "Électro" to "electronic", "Classique" to "classical",
        "Rétro" to "oldies", "Détente" to "chillout", "Sport" to "sports", "Enfants" to "kids",
        "Afrobeats" to "afrobeats", "Musiques africaines" to "african",
    )
}
