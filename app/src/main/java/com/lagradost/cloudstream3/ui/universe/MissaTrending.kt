package com.lagradost.cloudstream3.ui.universe

import android.util.Log
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale

/**
 * 4.9.5 : les films et séries « de l'heure », pour organiser l'accueil.
 *
 * Avant, la rangée « Tendances & Nouveautés » était remplie dès qu'un mot comme « top » ou
 * « 2025 » apparaissait dans le nom d'une rubrique d'extension, et les vignettes restaient
 * dans l'ordre d'arrivée des extensions : un accueil « en vrac ».
 *
 * Une fois toutes les 12 h, on lit sur TMDB (base de films publique, déjà utilisée pour les
 * suggestions de recherche) les films et séries les plus regardés de la semaine, puis les plus
 * populaires du moment. Chaque titre du catalogue qui y figure reçoit un rang (0 = le plus
 * en vogue). Sans réseau ou si TMDB ne répond pas, la dernière liste reçue sert ; à défaut,
 * l'accueil se classe simplement par année (les plus récents d'abord).
 */
object MissaTrending {

    private const val TAG = "MissaTrending"
    private const val API = "https://api.themoviedb.org/3/"
    private const val API_KEY = "e6333b32409e02a4a6eba6fb7ff866bb"
    private const val KEY_LIST = "missa_trending_v1"
    private const val KEY_TIME = "missa_trending_time_v1"
    private const val REFRESH_MS = 12L * 3_600_000L

    /** Rang au-delà duquel un titre « populaire » n'est plus présenté comme tendance. */
    const val TRENDING_RANK_LIMIT = 80

    private val mutex = Mutex()

    @Volatile
    private var ranks: Map<String, Int>? = null

    private val listsInOrder = listOf(
        "trending/movie/week" to 1, "trending/tv/week" to 1,
        "trending/movie/week" to 2, "trending/tv/week" to 2,
        "movie/popular" to 1, "tv/popular" to 1,
        "movie/popular" to 2, "tv/popular" to 2,
    )

    /** Vrai si une nouvelle liste vient d'être reçue (l'accueil doit alors se réordonner). */
    suspend fun refreshIfNeeded(): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val last = runCatching { getKey<Long>(KEY_TIME) }.getOrNull() ?: 0L
            if (now - last in 0 until REFRESH_MS && loadRanks().isNotEmpty()) return@withLock false

            // Les listes sont entrelacées : 1er film tendance, 1re série tendance, 2e film…
            val pages = listsInOrder.map { (path, page) -> fetch(path, page) }
            if (pages.all { it.isEmpty() }) return@withLock false
            val merged = JSONArray()
            val seen = HashSet<String>()
            val maxLen = pages.maxOf { it.size }
            // Ordre : tendances de la semaine (films/séries alternés), puis populaires.
            for (group in listOf(pages.subList(0, 4), pages.subList(4, 8))) {
                for (i in 0 until maxLen) {
                    for (list in group) {
                        val item = list.getOrNull(i) ?: continue
                        val key = item.optString("k")
                        if (key.isNotBlank() && seen.add(key)) merged.put(item)
                    }
                }
            }
            runCatching {
                setKey(KEY_LIST, merged.toString())
                setKey(KEY_TIME, now)
            }
            ranks = buildRanks(merged)
            rankMemo = java.util.concurrent.ConcurrentHashMap()
            Log.i(TAG, "Trending titles: ${merged.length()}")
            true
        }
    }

    /** Une page d'une liste TMDB, en objets {k: clé du titre, o: clé du titre original}. */
    private fun fetch(path: String, page: Int): List<JSONObject> {
        val url = "$API$path?api_key=$API_KEY&language=fr-FR&page=$page"
        val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull()
            ?: return emptyList()
        return try {
            conn.connectTimeout = 6_000
            conn.readTimeout = 8_000
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return emptyList()
            val body = conn.inputStream.use { it.readBytes() }.toString(Charsets.UTF_8)
            val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
            (0 until results.length()).mapNotNull { i ->
                val r = results.optJSONObject(i) ?: return@mapNotNull null
                val title = r.optString("title").ifBlank { r.optString("name") }
                val original = r.optString("original_title").ifBlank { r.optString("original_name") }
                val k = normalize(title)
                if (k.isBlank()) return@mapNotNull null
                JSONObject().put("k", k).put("o", normalize(original))
            }
        } catch (e: Exception) {
            Log.w(TAG, "TMDB $path p$page : ${e.message}")
            emptyList()
        } finally {
            conn.disconnect()
        }
    }

    private fun buildRanks(list: JSONArray): Map<String, Int> {
        val map = HashMap<String, Int>(list.length() * 2)
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            o.optString("k").takeIf { it.isNotBlank() }?.let { map.putIfAbsent(it, i) }
            o.optString("o").takeIf { it.isNotBlank() }?.let { map.putIfAbsent(it, i) }
        }
        return map
    }

    private fun loadRanks(): Map<String, Int> {
        ranks?.let { return it }
        val text = runCatching { getKey<String>(KEY_LIST) }.getOrNull()
        val built = text?.let { runCatching { buildRanks(JSONArray(it)) }.getOrNull() } ?: emptyMap()
        ranks = built
        return built
    }

    fun hasData(): Boolean = loadRanks().isNotEmpty()

    /** Rang de popularité du titre (0 = le plus en vogue), null s'il n'est pas dans la liste. */
    fun rankOf(name: String?): Int? {
        if (name.isNullOrBlank()) return null
        val map = loadRanks()
        if (map.isEmpty()) return null
        // Mémo par titre : l'accueil est recalculé souvent, et normaliser ~2 000 titres à
        // chaque fois coûte sur une box de 512 Mo. -1 = absent de la liste.
        val memo = rankMemo
        memo[name]?.let { return it.takeIf { r -> r >= 0 } }
        val r = map[normalize(name)] ?: -1
        if (memo.size < 20_000) memo[name] = r
        return r.takeIf { it >= 0 }
    }

    @Volatile
    private var rankMemo = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private val accents = Regex("\\p{Mn}+")
    private val bracketed = Regex("[(\\[][^)\\]]*[)\\]]")
    private val noise = Regex(
        "\\b(vostfr|vf|vff|vfq|french|truefrench|multi|hdrip|hdcam|webrip|bluray|1080p|720p|4k|uhd|hd|" +
            "streaming|film complet|saison \\d+|season \\d+|s\\d{1,2}|(19|20)\\d{2})\\b"
    )
    private val nonAlnum = Regex("[^a-z0-9]+")

    /** « Avengers : Doomsday (2026) VF » → « avengers doomsday ». */
    fun normalize(raw: String): String {
        val lower = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(accents, "")
            .lowercase(Locale.ROOT)
            .replace('&', ' ')
        return lower
            .replace(bracketed, " ")
            .replace(noise, " ")
            .replace(nonAlnum, " ")
            .trim()
            .replace(Regex(" +"), " ")
    }

    /**
     * Titre surtout écrit dans un autre alphabet que le latin (arabe, chinois, coréen…).
     * Audit TV : le grand bandeau et les premières vignettes de l'accueil étaient en arabe dans
     * une interface française. Ces titres restent disponibles, mais passent après les autres.
     */
    fun isMostlyNonLatin(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        var latin = 0
        var other = 0
        for (ch in name) {
            if (!ch.isLetter()) continue
            if (isLatinLetter(ch)) latin++ else other++
        }
        return other > latin
    }

    /**
     * Lettre de l'alphabet latin (avec accents). Sans Character.UnicodeScript, qui n'existe
     * qu'à partir d'Android 7 : sur Android 6 (minimum de l'appli) l'appel faisait échouer le
     * tri de l'accueil.
     */
    private fun isLatinLetter(ch: Char): Boolean {
        val c = ch.code
        return c < 0x0250 || // latin de base, Latin-1, Latin étendu A et B
            c in 0x1E00..0x1EFF || // Latin étendu additionnel (vietnamien…)
            c in 0x2C60..0x2C7F || c in 0xA720..0xA7FF || // Latin étendu C et D
            c in 0xFF21..0xFF5A // lettres latines pleine chasse
    }

    private val episodeMarker = Regex(
        "(الحلقة|الموسم|مسلسل|episode|épisode|saison|season|\\bep\\b|\\bs\\d+e\\d+)",
        RegexOption.IGNORE_CASE
    )
    private val digits = Regex("\\d+")

    /**
     * Clé pour repérer les doublons d'une même rangée : « مسلسل Billions الموسم السابع
     * الحلقة 3 » et « … الحلقة 4 » donnent la même clé (« billions »). Les numéros ne sont
     * retirés que pour les épisodes : « Avatar » et « Avatar 2 » restent deux films.
     */
    fun duplicateKey(name: String?): String {
        if (name.isNullOrBlank()) return ""
        val base = normalize(name)
        return if (episodeMarker.containsMatchIn(name)) {
            base.replace(digits, " ").trim().replace(Regex(" +"), " ")
        } else {
            base
        }
    }

    private val seoLead = Regex("^\\s*(résumé|resume|synopsis|regarder|voir|télécharger|telecharger)", RegexOption.IGNORE_CASE)
    private val seoWords = Regex(
        "\\b(streaming|complet|vf|vostfr|hd|vod|gratuit|gratuitement|sans limite|sans inscription|en ligne|full hd)\\b",
        RegexOption.IGNORE_CASE
    )

    /**
     * Retire l'accroche publicitaire que certains sites mettent devant le résumé (audit TV) :
     * « Résumé du film Avatar en streaming complet vf et vostfr hd vod gratuit sans limite et
     * sans inscription Un marine paraplégique… » → « Un marine paraplégique… ».
     */
    fun cleanPlot(plot: String?): String? {
        if (plot.isNullOrBlank()) return plot
        val head = plot.take(240)
        if (!seoLead.containsMatchIn(head)) return plot
        val hits = seoWords.findAll(head).toList()
        if (hits.size < 2) return plot
        val rest = plot.substring(hits.last().range.last + 1)
            .trimStart(' ', ',', '.', ':', ';', '-', '–', '—', '!', '\n')
        return if (rest.length >= 30) rest else plot
    }

    /** Année d'une vignette d'extension, si l'extension l'a donnée. */
    fun yearOf(card: SearchResponse): Int? = when (card) {
        is MovieSearchResponse -> card.year
        is TvSeriesSearchResponse -> card.year
        is AnimeSearchResponse -> card.year
        else -> null
    }

    /** Sorti cette année ou l'an dernier. */
    fun isRecent(card: SearchResponse): Boolean {
        val year = yearOf(card) ?: return false
        val now = Calendar.getInstance().get(Calendar.YEAR)
        return year >= now - 1 && year <= now + 1
    }

    /**
     * Ordre d'affichage : titres en vogue d'abord (du plus au moins populaire), puis les plus
     * récents, puis le reste dans l'ordre d'origine (tri stable).
     */
    fun <T> sortByPopularity(items: List<T>, card: (T) -> SearchResponse): List<T> {
        if (items.size < 2) return items
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)
        // Rang et année calculés une seule fois par vignette (pas à chaque comparaison).
        data class Keyed<T>(val value: T, val rank: Int, val foreign: Boolean, val year: Int, val index: Int)
        return items.mapIndexed { i, item ->
            val c = card(item)
            Keyed(
                item,
                rankOf(c.name) ?: Int.MAX_VALUE,
                isMostlyNonLatin(c.name),
                (yearOf(c) ?: 0).coerceAtMost(currentYear + 1),
                i
            )
        }.sortedWith(
            compareBy<Keyed<T>> { it.rank }
                .thenBy { it.foreign }
                .thenByDescending { it.year }
                .thenBy { it.index }
        ).map { it.value }
    }
}
