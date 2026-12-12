package com.missax.core.sports

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.missax.R
import com.missax.XActivity
import com.missax.core.Prefs
import com.missax.core.catalog.XItem
import com.missax.core.live.Channel
import java.text.Normalizer
import java.util.concurrent.TimeUnit

/** « Mes équipes / Mes compétitions » (section 18) : leurs matchs remontent en tête. */
object SportsFavorites {
    private var tick by mutableIntStateOf(0)

    private fun set(key: String): Set<String> = Prefs.getString(key)?.split('\n')?.filter { it.isNotBlank() }?.toSet().orEmpty()

    private fun toggle(key: String, value: String) {
        val cur = set(key)
        Prefs.putString(key, (if (value in cur) cur - value else cur + value).joinToString("\n"))
        tick++
    }

    fun teams(): Set<String> { tick; return set("sports_fav_teams") }
    fun competitions(): Set<String> { tick; return set("sports_fav_comps") }
    fun toggleTeam(name: String) = toggle("sports_fav_teams", name)
    fun toggleCompetition(name: String) = toggle("sports_fav_comps", name)

    fun isFavorite(m: Sports.Match): Boolean {
        val t = teams()
        return m.competition in competitions() || (m.home?.name in t) || (m.away?.name in t)
    }
}

/** « Me prévenir » : notification 15 min avant un match à venir (WorkManager, appli fermée). */
object SportsReminders {
    private const val CHANNEL = "missax_sports"
    private const val LEAD_MS = 15 * 60_000L
    private var tick by mutableIntStateOf(0)

    private fun ids(): Set<String> = Prefs.getString("sports_reminders")?.split('\n')?.filter { it.isNotBlank() }?.toSet().orEmpty()

    fun isSet(m: Sports.Match): Boolean { tick; return m.id in ids() }

    fun toggle(context: Context, m: Sports.Match, label: String) {
        val wm = WorkManager.getInstance(context)
        val name = "sports_" + m.id
        val cur = ids()
        if (m.id in cur) {
            wm.cancelUniqueWork(name)
            Prefs.putString("sports_reminders", (cur - m.id).joinToString("\n"))
        } else {
            val delay = (m.startMs - LEAD_MS - System.currentTimeMillis()).coerceAtLeast(0)
            val req = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf("title" to label, "id" to m.id))
                .build()
            wm.enqueueUniqueWork(name, ExistingWorkPolicy.REPLACE, req)
            Prefs.putString("sports_reminders", (cur + m.id).joinToString("\n"))
        }
        tick++
    }

    internal fun notify(ctx: Context, title: String, id: String) {
        Prefs.putString("sports_reminders", (ids() - id).joinToString("\n"))
        if (Build.VERSION.SDK_INT >= 33 &&
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, ctx.getString(R.string.sports_reminder_channel), NotificationManager.IMPORTANCE_HIGH))
        }
        val open = PendingIntent.getActivity(
            ctx, id.hashCode(), Intent(ctx, XActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(ctx.getString(R.string.sports_reminder_text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(id.hashCode(), n) }
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        SportsReminders.notify(applicationContext, inputData.getString("title").orEmpty(), inputData.getString("id").orEmpty())
        return Result.success()
    }
}

/**
 * Lien match ↔ diffusions (repris de MISSA TV 360 PLUS, matchSportsStreams) : titres des
 * extensions qui citent les équipes, et chaînes sportives qui détiennent la compétition.
 */
object SportsLinks {
    private val stopWords = setOf("fc", "cf", "sc", "ac", "afc", "club", "de", "la", "le", "real", "city", "united", "sporting", "the", "vs")

    // Construites une seule fois : refaites à chaque titre, elles occupaient un cœur entier
    // pendant plus de 10 minutes sur une TV après un passage dans Sports (jeux ralentis).
    private val marks = Regex("\\p{M}+")
    private val others = Regex("[^a-z0-9]+")

    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(marks, "").replace(others, " ").trim()

    /** Titre prêt à comparer : « mots normalisés » entourés d'espaces, calculé une fois pour tous les matchs. */
    class Indexed(val item: XItem, val text: String)

    fun index(items: List<XItem>): List<Indexed> = items.map { Indexed(it, " " + normalize(it.name) + " ") }

    private fun tokens(name: String?): List<String> =
        normalize(name.orEmpty()).split(' ').filter { it.length >= 3 && it !in stopWords }

    /** Mots trop courants pour désigner une équipe seuls (villes, adjectifs). */
    private val generic = setOf(
        "new", "york", "los", "angeles", "san", "saint", "st", "golden", "state", "trail", "north", "south", "east", "west",
        "athletic", "atletico", "inter", "olympique", "borussia", "sport", "sports", "live", "club", "town", "rovers", "county",
    )

    /** Façons de citer une équipe : nom complet, nom court, ou un mot propre à elle (« raptors », « madrid »). */
    private fun keys(s: Sports.Side?): List<String> {
        if (s == null) return emptyList()
        val full = listOf(normalize(s.name), normalize(s.shortName.orEmpty())).filter { it.length >= 3 }
        return (full + tokens(s.name).filter { it.length >= 4 && it !in generic }).distinct()
    }

    /**
     * Titres d'extensions qui citent le match. Match d'équipes : les DEUX équipes doivent être
     * citées (une seule donnait de faux liens, « New York » trouvait n'importe quoi). Autre
     * épreuve : au moins deux mots du titre. Les diffusions en direct passent d'abord.
     */
    fun items(m: Sports.Match, items: List<XItem>): List<XItem> = linked(m, index(items))

    /** Titres qui ne sont pas le direct (résumés, rediffusions) : jamais proposés pour un match pas encore fini. */
    private val notLive = Regex(" (replay|replays|highlights?|resume|rediff|rediffusion|full match|full game|extended|condensed|recap|temps forts) ")

    fun linked(m: Sports.Match, items: List<Indexed>): List<XItem> {
        val live = m.state == Sports.State.LIVE
        val finished = m.state == Sports.State.FINISHED
        val match: (String) -> Boolean = if (m.isTeamMatch) {
            val h = keys(m.home); val a = keys(m.away)
            if (h.isEmpty() || a.isEmpty()) return emptyList();
            { text: String -> h.any { text.contains(" $it ") } && a.any { text.contains(" $it ") } }
        } else {
            val t = tokens(m.title).filter { it !in generic }.take(4)
            if (t.size < 2) return emptyList();
            { text: String -> t.count { text.contains(" $it ") } >= 2 }
        }
        return items.mapNotNull { x ->
            val it = x.item
            val text = x.text
            if (!match(text)) return@mapNotNull null
            val replay = notLive.containsMatchIn(text)
            if (replay && !finished) return@mapNotNull null
            // Le type annoncé par l'extension compte ; le mot « LIVE » dans un titre, non : certaines
            // extensions l'écrivent partout, même quand leur flux n'est qu'une image d'attente.
            var bonus = 0
            if (it.live) bonus += if (finished) 0 else 2
            if (replay) bonus += 1
            if (text.contains(" upcoming ") && live) bonus -= 3
            bonus to it
        }.sortedByDescending { it.first }.map { it.second }.distinctBy { it.apiName + it.url }.take(12)
    }

    /** Chaînes qui diffusent habituellement la compétition (détenteurs des droits). */
    private val holders: List<Pair<Regex, List<String>>> = listOf(
        Regex("ligue des champions|ligue europa|ligue conference|supercoupe") to listOf("canal", "bein", "rmc sport", "cbs", "tnt sport"),
        Regex("afrique|caf|cdm|coupe du monde|nations") to listOf("canal", "bein", "new world", "supersport", "rti", "crtv", "ortm", "rts", "tfm", "2m", "arryadia"),
        Regex("premier league|fa cup|carabao") to listOf("canal", "supersport", "sky sport", "bein"),
        Regex("ligue 1|ligue 2|coupe de france") to listOf("bein", "ligue 1", "dazn", "canal"),
        Regex("laliga|coupe du roi") to listOf("bein", "dazn", "movistar", "canal"),
        Regex("serie a|coupe d italie") to listOf("bein", "dazn", "sky sport", "canal"),
        Regex("bundesliga|coupe d allemagne") to listOf("bein", "sky sport", "dazn", "canal"),
        Regex("nba") to listOf("nba", "bein", "espn", "canal"),
        Regex("ufc") to listOf("ufc", "rmc sport", "bein"),
        Regex("formule 1") to listOf("canal", "f1", "sky sport", "espn"),
    )

    fun channels(m: Sports.Match, sport: List<Channel>, unreliable: Set<String>): List<Channel> {
        val comp = normalize(m.competition)
        val names = holders.filter { it.first.containsMatchIn(comp) }.flatMap { it.second }.distinct()
        if (names.isEmpty()) return emptyList()
        return sport.mapNotNull { ch ->
            val n = normalize(ch.name)
            val rank = names.indexOfFirst { n.contains(it) }
            if (rank < 0) null else Triple(ch, rank, ch.url in unreliable)
        }.sortedWith(compareBy({ it.third }, { it.second })).map { it.first }.take(12)
    }
}
