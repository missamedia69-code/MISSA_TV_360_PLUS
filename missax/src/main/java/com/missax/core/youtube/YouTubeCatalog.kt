package com.missax.core.youtube

import android.content.Context
import android.util.Log
import androidx.annotation.StringRes
import com.lagradost.cloudstream3.TvType
import com.missax.R
import com.missax.XApp
import com.missax.core.catalog.XItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Rangées YouTube des univers Docs & Live et Enfants (requêtes reprises de MISSA TV 360 PLUS :
 * MissaDocsProviders, MissaKidsProviders). Deux requêtes tirées au hasard par rangée, la
 * sélection change donc à chaque mise à jour (toutes les 6 h, cache sur disque entre-temps).
 */
object YouTubeCatalog {
    private const val TAG = "MissaXYtCatalog"
    private const val REFRESH_MS = 6L * 60 * 60 * 1000

    data class Category(
        val id: String,
        val universe: String,
        val rank: Int,
        @StringRes val titleRes: Int,
        @StringRes val chipRes: Int,
        val queries: List<String>,
        val live: Boolean = false,
        val minSeconds: Long = 900,
        val maxSeconds: Long = 14_400,
        /** Vignettes 16:9 (vidéos) ; false = affiches carrées ou verticales (podcasts). */
        val horizontal: Boolean = true,
    )

    data class Row(val category: Category, val items: List<XItem>)

    val categories: List<Category> = listOf(
        // Docs & Live
        Category("docs_live_news", "documentaries", 5, R.string.missa_docs_row_live_news, R.string.missa_docs_chip_live_news,
            listOf("france 24 en direct", "info en direct 24h/24", "africanews en direct", "tv5monde info direct",
                "live news 24/7", "euronews en direct", "journal en direct afrique", "dw news live"), live = true),
        Category("docs_live_docs", "documentaries", 8, R.string.missa_docs_row_live_docs, R.string.missa_docs_chip_live_docs,
            listOf("documentaire en direct 24h/24", "documentary live 24/7", "nature live 24/7", "wildlife live camera africa",
                "space live nasa", "histoire documentaire direct", "documentaires en continu", "safari live"), live = true),
        Category("docs_africa", "documentaries", 10, R.string.missa_docs_row_africa, R.string.missa_docs_chip_africa,
            listOf("documentaire afrique", "histoire de l'afrique documentaire", "documentaire cameroun",
                "african history documentary", "royaumes africains documentaire", "africa documentary full")),
        Category("docs_history", "documentaries", 20, R.string.missa_docs_row_history, R.string.missa_docs_chip_history,
            listOf("documentaire histoire complet", "documentaire seconde guerre mondiale", "history documentary full",
                "ancient civilizations documentary", "documentaire égypte antique", "documentaire histoire de france")),
        Category("docs_nature", "documentaries", 30, R.string.missa_docs_row_nature, R.string.missa_docs_chip_nature,
            listOf("documentaire animaux sauvages", "documentaire nature complet", "wildlife documentary full",
                "documentaire océan", "nature documentary 4k", "documentaire savane afrique")),
        Category("docs_science", "documentaries", 40, R.string.missa_docs_row_science, R.string.missa_docs_chip_science,
            listOf("documentaire science univers", "documentaire espace", "space documentary full",
                "science documentary", "documentaire technologie", "documentaire santé corps humain")),
        Category("docs_society", "documentaries", 50, R.string.missa_docs_row_society, R.string.missa_docs_chip_society,
            listOf("documentaire enquête", "reportage complet société", "investigative documentary",
                "grand reportage documentaire", "documentaire économie", "documentaire sport")),
        Category("docs_travel", "documentaries", 60, R.string.missa_docs_row_travel, R.string.missa_docs_chip_travel,
            listOf("documentaire voyage découverte", "documentaire pays du monde", "travel documentary full",
                "documentaire culture traditions", "documentaire villes du monde", "documentaire peuples")),
        // Enfants
        Category("kids_movies", "kids", 10, R.string.missa_cat_kids_movies, R.string.missa_chip_kids_movies,
            listOf("film animation complet français enfants", "film jeunesse complet", "films pour enfants complets",
                "film familial animation complet", "full animated movie for kids", "family movie full movie"),
            minSeconds = 900, maxSeconds = 10_800),
        Category("kids_cartoons", "kids", 20, R.string.missa_cat_kids_cartoons, R.string.missa_chip_kids_cartoons,
            listOf("dessins animés pour enfants", "dessin animé français complet", "séries animées jeunesse",
                "histoires animées pour enfants", "cartoons for kids", "kids cartoon full episodes"),
            minSeconds = 60, maxSeconds = 7_200),
        Category("kids_songs", "kids", 30, R.string.missa_cat_kids_songs, R.string.missa_chip_kids_songs,
            listOf("comptines pour enfants", "chansons pour enfants", "comptines maternelle français",
                "chansons éducatives enfants", "nursery rhymes", "kids songs"),
            minSeconds = 25, maxSeconds = 1_800),
        Category("kids_learn", "kids", 40, R.string.missa_cat_kids_learn, R.string.missa_chip_kids_learn,
            listOf("apprendre les couleurs enfants", "apprendre les chiffres enfants", "éveil éducatif enfants",
                "apprendre les animaux enfants", "learn colors for kids", "educational videos for kids"),
            minSeconds = 45, maxSeconds = 3_600),
        Category("kids_magic", "kids", 50, R.string.missa_cat_kids_magic, R.string.missa_chip_kids_magic,
            listOf("contes pour enfants", "histoires du soir enfants", "contes et légendes animés",
                "aventures magiques enfants", "bedtime stories for kids", "fairy tales for children"),
            minSeconds = 60, maxSeconds = 5_400),
        // Musiques (5.9) : titres écoutés en audio, « Voir le clip » pour l'image.
        Category("yt_music_new", "music", 5, R.string.music_new, R.string.music_new_chip,
            listOf("nouveauté musique africaine 2026", "nouveau clip afrobeats", "nouveauté makossa", "new african music",
                "top hits afrique", "nouveaux sons camerounais"), minSeconds = 90, maxSeconds = 900),
        Category("yt_music_afro", "music", 10, R.string.music_afro, R.string.music_afro_chip,
            listOf("bikutsi clip officiel", "makossa clip officiel", "afrobeats official video", "musique camerounaise",
                "coupé décalé clip officiel", "ndombolo clip officiel", "afro pop clip"), minSeconds = 90, maxSeconds = 900),
        Category("yt_music_urban", "music", 20, R.string.music_urban, R.string.music_urban_chip,
            listOf("rap camerounais clip", "rap français clip officiel", "mboko rap", "hip hop africain", "drill clip officiel",
                "rap ivoirien clip"), minSeconds = 90, maxSeconds = 900),
        Category("yt_music_amapiano", "music", 30, R.string.music_amapiano, R.string.music_amapiano_chip,
            listOf("amapiano official video", "afro house mix", "amapiano 2026", "club afro hits", "kompa gouyad"),
            minSeconds = 90, maxSeconds = 1_200),
        Category("yt_music_pop_gospel", "music", 40, R.string.music_pop_gospel, R.string.music_pop_gospel_chip,
            listOf("gospel africain louange", "gospel camerounais", "pop française clip officiel", "zouk love clip",
                "louange et adoration", "pop internationale hits"), minSeconds = 90, maxSeconds = 900),
        Category("yt_music_jazz", "music", 50, R.string.music_jazz, R.string.music_jazz_chip,
            listOf("jazz africain", "manu dibango", "acoustic session africa", "jazz live concert", "musique acoustique guitare",
                "smooth jazz"), minSeconds = 120, maxSeconds = 1_500),
        Category("yt_music_clips", "music", 60, R.string.music_clips, R.string.music_clips_chip,
            listOf("clip officiel 2026", "official music video africa", "clip officiel afrique", "clip officiel zouk",
                "official video hits"), minSeconds = 90, maxSeconds = 720),
        Category("yt_music_albums", "music", 70, R.string.music_albums, R.string.music_albums_chip,
            listOf("album complet makossa", "full album afrobeats", "album complet bikutsi", "playlist gospel africain",
                "full album jazz", "compilation zouk"), minSeconds = 1_200, maxSeconds = 7_200),
    )

    private val _rows = MutableStateFlow<Map<String, List<Row>>>(emptyMap())
    val rows: StateFlow<Map<String, List<Row>>> = _rows.asStateFlow()

    private lateinit var dir: File
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        dir = File(context.filesDir, "youtube").apply { mkdirs() }
        XApp.scope.launch {
            val byUniverse = categories.groupBy { it.universe }
            // Cache d'abord (affichage immédiat), puis mise à jour si trop ancien.
            byUniverse.keys.forEach { u -> read(u)?.let { publish(u, it) } }
            byUniverse.forEach { (u, cats) ->
                val f = File(dir, "$u.json")
                if (!f.isFile || System.currentTimeMillis() - f.lastModified() > REFRESH_MS) {
                    launch { refresh(u, cats) }
                }
            }
        }
    }

    fun refreshAll() {
        XApp.scope.launch { categories.groupBy { it.universe }.forEach { (u, c) -> launch { refresh(u, c) } } }
    }

    private fun publish(universe: String, list: List<Row>) {
        _rows.value = _rows.value + (universe to list.sortedBy { it.category.rank })
    }

    private suspend fun refresh(universe: String, cats: List<Category>) = coroutineScope {
        val fetched = cats.map { cat ->
            async {
                val items = cat.queries.shuffled().take(2).map { q ->
                    async {
                        YouTube.search(q, cat.live, cat.minSeconds, cat.maxSeconds, accept = { v ->
                            if (universe == "kids") Safety.kidsSafe(v.title, v.channel) else !Safety.blocked(v.title)
                        })
                    }
                }.awaitAll().flatten().distinctBy { it.id }.shuffled()
                Row(cat, items.map {
                    it.toItem(when (universe) { "kids" -> TvType.Cartoon; "music" -> TvType.Music; else -> TvType.Documentary })
                })
            }
        }.awaitAll().filter { it.items.size >= 3 }
        if (fetched.isNotEmpty()) {
            publish(universe, fetched)
            write(universe, fetched)
        }
        Log.i(TAG, "$universe : ${fetched.size} rangées, ${fetched.sumOf { it.items.size }} vidéos")
    }

    private fun write(universe: String, list: List<Row>) = runCatching {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().put("c", r.category.id).put("i", JSONArray().apply { r.items.forEach { put(it.toJson()) } }))
        }
        File(dir, "$universe.json").writeText(arr.toString())
    }

    private fun read(universe: String): List<Row>? = runCatching {
        val f = File(dir, "$universe.json")
        if (!f.isFile) return null
        val arr = JSONArray(f.readText())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val cat = categories.firstOrNull { it.id == o.getString("c") } ?: return@mapNotNull null
            val items = o.getJSONArray("i")
            Row(cat, (0 until items.length()).map { XItem.fromJson(items.getJSONObject(it)) })
        }
    }.getOrNull()

    /** Filtres de sécurité (repris de MissaKidsProviders / MissaDocsProviders). */
    object Safety {
        private val blockedRegex = Regex(
            listOf(
                "bande[\\s-]?annonce", "trailer", "teaser", "\\breact", "r[eé]action", "#shorts",
                "porn", "sexe", "sexy", "nude", "18\\s*\\+", "gore", "casino", "betting", "paris sportifs",
                "asmr", "prank", "gameplay", "walkthrough",
            ).joinToString("|"), RegexOption.IGNORE_CASE,
        )
        private val kidsBlocked = Regex(
            listOf(
                "horreur", "horror", "gore", "sanglant", "bloody", "blood", "zombie", "scary",
                "effrayant", "faire peur", "pegi\\s*1[268]", "interdit aux moins", "18\\s*\\+",
                "adulte", "adult only", "sexe", "sexy", "nude", "nudity",
                "arme", "weapon", "gun", "fusil", "pistolet", "tuer", "kill", "meurtre",
                "guerre", "war\\b", "crash", "accident", "d[eé]c[eè]s",
                "journal t[eé]l[eé]vis[eé]", "news", "actualit[eé]", "politique", "[eé]lection",
                "covid", "complot", "conspiration", "divorce", "paris sportifs", "betting", "casino", "crypto",
            ).joinToString("|"), RegexOption.IGNORE_CASE,
        )
        private val kidsPositive = Regex(
            listOf(
                "enfant", "kids?\\b", "children", "jeunesse", "comptine", "nursery", "rhymes",
                "cartoon", "dessin[s]?\\s+anim", "animation", "anim[eé]", "toddler", "baby",
                "b[eé]b[eé]", "maternelle", "[eé]veil", "apprendre", "learn(ing)?", "education",
                "[eé]ducatif", "family", "famille", "conte", "tales?", "stories", "story",
                "chanson", "songs?", "peppa", "pat[\\s']?patrouille", "paw patrol",
                "disney", "pixar", "dreamworks", "nickelodeon", "tiji", "gulli", "okoo",
                "piwi\\+", "boomerang", "for kids", "pour enfants", "tout public", "jeune public",
            ).joinToString("|"), RegexOption.IGNORE_CASE,
        )

        fun blocked(title: String) = blockedRegex.containsMatchIn(title)

        fun kidsSafe(title: String, channel: String?): Boolean {
            val text = "$title ${channel.orEmpty()}"
            return !kidsBlocked.containsMatchIn(text) && kidsPositive.containsMatchIn(text)
        }

        fun kidsBlocked(title: String) = kidsBlocked.containsMatchIn(title)
    }
}
