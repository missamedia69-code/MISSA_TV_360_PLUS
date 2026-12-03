package com.missax.core.audio

import android.util.Log
import android.util.Xml
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.app
import com.missax.core.catalog.XItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale

/** Podcasts : annuaire iTunes (émissions) et flux RSS (épisodes, lus à l'ouverture). */
object Podcasts {
    private const val TAG = "MissaXPodcasts"
    const val API_NAME = "Podcasts"
    const val PREFIX = "pod:"

    fun isShow(item: XItem) = item.url.startsWith(PREFIX)

    private suspend fun fetch(url: String): String? = withContext(Dispatchers.IO) {
        runCatching {
            app.baseClient.newCall(Request.Builder().url(url).header("User-Agent", "MISSA-X-TV/1.0").build())
                .execute().use { if (it.isSuccessful) it.body.string() else null }
        }.onFailure { Log.w(TAG, "${it.javaClass.simpleName} : ${url.substringBefore('?').takeLast(40)}") }.getOrNull()
    }

    /** Émissions trouvées par l'annuaire iTunes pour [term]. */
    suspend fun search(term: String, country: String = "FR", limit: Int = 25): List<XItem> {
        val text = fetch("https://itunes.apple.com/search?term=${URLEncoder.encode(term, "UTF-8")}" +
            "&media=podcast&entity=podcast&limit=$limit&country=$country") ?: return emptyList()
        return runCatching {
            val arr = JSONObject(text).getJSONArray("results")
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.getJSONObject(i)
                val feed = o.optString("feedUrl").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                XItem(
                    o.optString("collectionName").trim(), PREFIX + feed, API_NAME,
                    o.optString("artworkUrl600").ifBlank { o.optString("artworkUrl100") }.takeIf { it.isNotBlank() },
                    TvType.Podcast, subtitle = o.optString("artistName").takeIf { it.isNotBlank() },
                )
            }
        }.getOrElse { emptyList() }
    }

    data class Episode(val item: XItem, val date: String?, val seconds: Long)
    data class Feed(val title: String, val author: String?, val image: String?, val description: String?, val episodes: List<XItem>, val details: List<Episode>)

    private val feeds = HashMap<String, Feed>()

    /** Épisodes du flux RSS de [show] (du plus récent au plus ancien). */
    suspend fun episodes(show: XItem): Feed? {
        val url = show.url.removePrefix(PREFIX)
        synchronized(feeds) { feeds[url] }?.let { return it }
        val text = fetch(url) ?: return null
        return withContext(Dispatchers.Default) { runCatching { parse(text, show) }.onFailure { Log.w(TAG, "RSS : $it") }.getOrNull() }
            ?.also { synchronized(feeds) { feeds[url] = it } }
    }

    private fun parse(xml: String, show: XItem): Feed {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(xml.reader())
        var title = show.name
        var author: String? = show.subtitle
        var image: String? = show.poster
        var description: String? = null
        val eps = ArrayList<Episode>()
        var inItem = false
        var eTitle = ""; var eUrl: String? = null; var eImage: String? = null; var eDate: String? = null; var eDur = 0L
        var depth = 0
        while (p.next() != XmlPullParser.END_DOCUMENT) {
            when (p.eventType) {
                XmlPullParser.START_TAG -> {
                    depth++
                    when (p.name) {
                        "item" -> { inItem = true; eTitle = ""; eUrl = null; eImage = null; eDate = null; eDur = 0 }
                        "enclosure" -> if (inItem) eUrl = p.getAttributeValue(null, "url")
                        "itunes:image" -> p.getAttributeValue(null, "href")?.let { if (inItem) eImage = it else if (image == null || image == show.poster) image = it }
                        "title" -> { val t = p.nextText().trim(); depth--; if (inItem) eTitle = t else if (depth <= 3 && t.isNotBlank()) title = t }
                        "itunes:author" -> { val t = p.nextText().trim(); depth--; if (!inItem && t.isNotBlank()) author = t }
                        "description", "itunes:summary" -> { val t = p.nextText(); depth--; if (!inItem && description == null) description = clean(t) }
                        "pubDate" -> { eDate = date(p.nextText().trim()); depth-- }
                        "itunes:duration" -> { eDur = seconds(p.nextText().trim()); depth-- }
                    }
                }
                XmlPullParser.END_TAG -> {
                    depth--
                    if (p.name == "item") {
                        inItem = false
                        val u = eUrl
                        if (u != null && eps.size < 400) {
                            val item = XItem(eTitle.ifBlank { title }, u, API_NAME, eImage ?: image, TvType.Podcast,
                                minutes = (eDur / 60).toInt().takeIf { it > 0 }, subtitle = title)
                            eps += Episode(item, eDate, eDur)
                        }
                    }
                }
            }
        }
        return Feed(title, author, image, description, eps.map { it.item }, eps)
    }

    private fun clean(html: String) = html.replace(Regex("<[^>]+>"), " ").replace("&nbsp;", " ")
        .replace("&amp;", "&").replace(Regex("\\s+"), " ").trim().take(600)

    private fun seconds(s: String): Long {
        if (s.isBlank()) return 0
        val parts = s.split(':').mapNotNull { it.trim().toLongOrNull() }
        return parts.fold(0L) { acc, v -> acc * 60 + v }
    }

    private val inFormat = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss Z", Locale.ENGLISH)
    private val outFormat = SimpleDateFormat("d MMM yyyy", Locale.getDefault())

    private fun date(s: String): String? = runCatching {
        synchronized(inFormat) { inFormat.parse(s) }?.let { synchronized(outFormat) { outFormat.format(it) } }
    }.getOrNull() ?: s.take(16).takeIf { it.isNotBlank() }
}
