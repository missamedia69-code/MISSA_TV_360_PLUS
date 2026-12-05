package com.missax.core.sports

import android.graphics.Color
import android.util.Log
import com.lagradost.cloudstream3.app
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Programme des matchs (cahier des charges 5.8) depuis l'API publique ESPN : football (ligues
 * suivies en Afrique francophone), NBA, UFC, F1. Repris de MissaSportsSchedule (MISSA TV 360 PLUS).
 */
object Sports {
    private const val TAG = "MissaXSports"
    private const val API = "https://site.api.espn.com/apis/site/v2/sports/"

    enum class Sport(val id: String) { FOOTBALL("football"), BASKET("basket"), COMBAT("combat"), MOTORS("f1") }

    enum class State { UPCOMING, LIVE, FINISHED }

    data class Side(val name: String, val shortName: String, val logo: String?, val score: String?, val color: Int?)

    data class Match(
        val id: String,
        val sport: Sport,
        val competition: String,
        val competitionLogo: String?,
        val competitionRank: Int,
        val startMs: Long,
        val state: State,
        val clock: String?,
        val home: Side?,
        val away: Side?,
        val title: String?,
    ) {
        val isTeamMatch: Boolean get() = home != null && away != null
        /** Texte utilisé pour chercher une diffusion. */
        val searchText: String
            get() = if (isTeamMatch) "${home!!.name} ${away!!.name}" else (title ?: competition)
    }

    private val FOOTBALL_LEAGUES: Map<String, Pair<String, Int>> = linkedMapOf(
        "775" to ("Ligue des champions" to 1),
        "3908" to ("Coupe d'Afrique des nations" to 2),
        "606" to ("Coupe du monde" to 3),
        "790" to ("Qualifications CDM — Afrique" to 4),
        "2391" to ("Ligue des champions CAF" to 5),
        "700" to ("Premier League" to 6),
        "740" to ("LaLiga" to 7),
        "710" to ("Ligue 1" to 8),
        "730" to ("Serie A" to 9),
        "720" to ("Bundesliga" to 10),
        "776" to ("Ligue Europa" to 11),
        "20296" to ("Ligue Conférence" to 12),
        "2395" to ("Ligue des nations" to 13),
        "5501" to ("Coupe du monde des clubs" to 14),
        "5462" to ("Supercoupe d'Europe" to 15),
        "18000" to ("Coupe de la Confédération CAF" to 16),
        "3952" to ("Coupe de France" to 17),
        "715" to ("Liga Portugal" to 18),
        "725" to ("Eredivisie" to 19),
        "21231" to ("Saudi Pro League" to 20),
        "3926" to ("Ligue 2" to 21),
        "3918" to ("FA Cup" to 22),
        "3920" to ("Carabao Cup" to 23),
        "3951" to ("Coupe du Roi" to 24),
        "3956" to ("Coupe d'Italie" to 25),
        "3954" to ("Coupe d'Allemagne" to 26),
        "3946" to ("Süper Lig" to 27),
        "3901" to ("Pro League belge" to 28),
        "770" to ("MLS" to 29),
        "3922" to ("Matchs amicaux internationaux" to 30),
    )

    private val mutex = Mutex()
    @Volatile private var cache: List<Match> = emptyList()
    @Volatile private var cacheTimeMs = 0L

    fun cached(): List<Match> = cache

    /** Programme d'hier à dans 6 jours ; relu toutes les 15 min (2 min si un match est en cours). */
    suspend fun load(force: Boolean = false): List<Match> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val now = System.currentTimeMillis()
            val maxAge = if (cache.any { it.state == State.LIVE }) 2 * 60_000L else 15 * 60_000L
            if (!force && cache.isNotEmpty() && now - cacheTimeMs < maxAge) return@withLock cache
            val days = (-1..6).map { offset ->
                val c = Calendar.getInstance()
                c.add(Calendar.DAY_OF_YEAR, offset)
                SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(c.time)
            }
            val requests = buildList<Pair<String, Sport>> {
                days.forEach { add("soccer/all/scoreboard?limit=400&dates=$it" to Sport.FOOTBALL) }
                days.forEach { add("basketball/nba/scoreboard?dates=$it" to Sport.BASKET) }
                add("mma/ufc/scoreboard" to Sport.COMBAT)
                add("racing/f1/scoreboard" to Sport.MOTORS)
            }
            val limiter = Semaphore(4)
            val results = coroutineScope {
                requests.map { (path, sport) ->
                    async { limiter.withPermit { fetch(path)?.let { parse(it, sport) }.orEmpty() } }
                }.awaitAll()
            }
            val from = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, -1)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            }.timeInMillis
            val until = now + 7L * 24 * 3_600_000L
            val all = results.flatten().filter { it.startMs in from..until }.distinctBy { it.id }.sortedBy { it.startMs }
            if (all.isNotEmpty() || cache.isEmpty()) {
                cache = all
                cacheTimeMs = now
            }
            Log.i(TAG, "${cache.size} matchs (${cache.count { it.state == State.LIVE }} en direct)")
            cache
        }
    }

    /**
     * Scores du jour seulement (deux requêtes pour le football et la NBA, plus UFC et F1) :
     * appelé toutes les 60 s pendant que l'écran Sports est affiché.
     */
    suspend fun refreshToday(): List<Match> = withContext(Dispatchers.IO) {
        if (cache.isEmpty()) return@withContext load()
        val today = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Calendar.getInstance().time)
        val requests = listOf(
            "soccer/all/scoreboard?limit=400&dates=$today" to Sport.FOOTBALL,
            "basketball/nba/scoreboard?dates=$today" to Sport.BASKET,
            "mma/ufc/scoreboard" to Sport.COMBAT,
            "racing/f1/scoreboard" to Sport.MOTORS,
        )
        val fresh = coroutineScope {
            requests.map { (path, sport) -> async { fetch(path)?.let { parse(it, sport) }.orEmpty() } }.awaitAll()
        }.flatten().associateBy { it.id }
        mutex.withLock {
            if (fresh.isNotEmpty()) cache = cache.map { fresh[it.id] ?: it }
            cache
        }
    }

    private fun fetch(path: String): JSONObject? = runCatching {
        app.baseClient.newCall(Request.Builder().url(API + path).build()).execute().use { r ->
            if (!r.isSuccessful) null else JSONObject(r.body.string())
        }
    }.onFailure { Log.w(TAG, "$path : ${it.message}") }.getOrNull()

    private val isoFormats = listOf("yyyy-MM-dd'T'HH:mm'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'")

    private fun parseDate(value: String?): Long? {
        if (value.isNullOrBlank()) return null
        for (pattern in isoFormats) {
            val f = SimpleDateFormat(pattern, Locale.ROOT).apply { timeZone = TimeZone.getTimeZone("UTC") }
            runCatching { return f.parse(value)?.time }
        }
        return null
    }

    private fun parseColor(hex: String?): Int? {
        if (hex.isNullOrBlank() || hex.length != 6) return null
        return runCatching { Color.parseColor("#$hex") }.getOrNull()
    }

    private fun parse(root: JSONObject, sport: Sport): List<Match> {
        val events = root.optJSONArray("events") ?: return emptyList()
        val league = root.optJSONArray("leagues")?.optJSONObject(0)
        val leagueName = league?.optString("name").orEmpty()
        val leagueLogo = league?.optJSONArray("logos")?.optJSONObject(0)?.optString("href")
        val out = ArrayList<Match>(events.length())
        for (i in 0 until events.length()) {
            val e = events.optJSONObject(i) ?: continue
            runCatching { parseEvent(e, sport, leagueName, leagueLogo) }.getOrNull()?.let { out.add(it) }
        }
        return out
    }

    private fun parseEvent(e: JSONObject, sport: Sport, leagueName: String, leagueLogo: String?): Match? {
        val uid = e.optString("uid")
        val leagueId = Regex("l:(\\d+)").find(uid)?.groupValues?.get(1)
        val (competition, rank, compLogo) = when (sport) {
            Sport.FOOTBALL -> {
                val known = FOOTBALL_LEAGUES[leagueId] ?: return null
                Triple(known.first, known.second, "https://a.espncdn.com/i/leaguelogos/soccer/500/$leagueId.png")
            }
            Sport.BASKET -> Triple("NBA", 3, leagueLogo)
            Sport.COMBAT -> Triple("UFC", 20, leagueLogo)
            Sport.MOTORS -> Triple("Formule 1", 10, leagueLogo)
        }
        val comp = e.optJSONArray("competitions")?.optJSONObject(0) ?: return null
        val status = (e.optJSONObject("status") ?: comp.optJSONObject("status"))?.optJSONObject("type")
        val state = when (status?.optString("state")) {
            "in" -> State.LIVE
            "post" -> State.FINISHED
            else -> State.UPCOMING
        }
        val startMs = parseDate(comp.optString("date").ifBlank { e.optString("date") }) ?: return null
        val shortDetail = status?.optString("shortDetail").orEmpty()
        val clock = when (state) {
            State.LIVE -> when {
                shortDetail.equals("HT", true) || shortDetail.contains("Half", true) -> "MT"
                else -> shortDetail.ifBlank { null }
            }
            else -> null
        }
        val competitors = comp.optJSONArray("competitors")
        var home: Side? = null
        var away: Side? = null
        if (sport == Sport.FOOTBALL || sport == Sport.BASKET) {
            if (competitors == null || competitors.length() < 2) return null
            for (k in 0 until competitors.length()) {
                val c = competitors.optJSONObject(k) ?: continue
                val team = c.optJSONObject("team") ?: continue
                val full = frenchTeamName(team.optString("displayName").ifBlank { team.optString("name") })
                val short = frenchNames[team.optString("displayName")]
                    ?: team.optString("shortDisplayName").ifBlank { full }
                val side = Side(
                    name = full,
                    shortName = short,
                    logo = team.optString("logo").ifBlank { null },
                    score = c.optString("score").ifBlank { null }?.takeIf { state != State.UPCOMING },
                    color = parseColor(team.optString("color"))
                )
                if (c.optString("homeAway") == "away") away = side else if (home == null) home = side else away = side
            }
            if (home == null || away == null) return null
        }
        val title = if (home == null) {
            e.optString("name").ifBlank { e.optString("shortName") }.ifBlank { leagueName }
        } else null
        return Match(
            id = e.optString("id").ifBlank { uid },
            sport = sport,
            competition = competition,
            competitionLogo = compLogo,
            competitionRank = rank,
            startMs = startMs,
            state = state,
            clock = clock,
            home = home,
            away = away,
            title = title
        )
    }

    /** Quelques noms d'équipes nationales en français (le reste est gardé tel quel). */
    private val frenchNames = mapOf(
        "Ivory Coast" to "Côte d'Ivoire", "Cameroon" to "Cameroun", "Morocco" to "Maroc",
        "Algeria" to "Algérie", "Tunisia" to "Tunisie", "Egypt" to "Égypte", "Senegal" to "Sénégal",
        "Guinea" to "Guinée", "Equatorial Guinea" to "Guinée équatoriale", "Benin" to "Bénin",
        "Gabon" to "Gabon", "Congo DR" to "RD Congo", "DR Congo" to "RD Congo", "Congo" to "Congo",
        "South Africa" to "Afrique du Sud", "Nigeria" to "Nigeria", "Ghana" to "Ghana",
        "Burkina Faso" to "Burkina Faso", "Mali" to "Mali", "Togo" to "Togo", "Niger" to "Niger",
        "Chad" to "Tchad", "Central African Republic" to "Centrafrique", "Mauritania" to "Mauritanie",
        "Cape Verde" to "Cap-Vert", "Comoros" to "Comores", "Madagascar" to "Madagascar",
        "France" to "France", "Belgium" to "Belgique", "Switzerland" to "Suisse", "Germany" to "Allemagne",
        "Spain" to "Espagne", "Italy" to "Italie", "England" to "Angleterre", "Netherlands" to "Pays-Bas",
        "Brazil" to "Brésil", "Argentina" to "Argentine", "Portugal" to "Portugal",
    )

    private fun frenchTeamName(name: String): String = frenchNames[name] ?: name

}
