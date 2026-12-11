package com.missax.core.live

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import android.util.Xml
import com.lagradost.cloudstream3.app
import com.missax.XApp
import com.missax.core.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.zip.GZIPInputStream

/**
 * Guide des programmes (cahier des charges, section 9) : XMLTV gzippé indiqué par l'en-tête
 * `x-tvg-url` de la liste des chaînes, associé par `tvg-id`. Téléchargé au plus une fois toutes
 * les 12 h, en arrière-plan, et seulement en Wi-Fi quand Économie de données est actif.
 */
object Epg {
    private const val TAG = "MissaXEpg"
    private const val MAX_AGE = 12L * 60 * 60 * 1000

    data class Program(val start: Long, val end: Long, val title: String, val description: String?) {
        fun fraction(now: Long = System.currentTimeMillis()) =
            if (end <= start) 0f else ((now - start).toFloat() / (end - start)).coerceIn(0f, 1f)
    }

    private val _guide = MutableStateFlow<Map<String, List<Program>>>(emptyMap())
    /** tvg-id normalisé -> programmes triés. */
    val guide: StateFlow<Map<String, List<Program>>> = _guide.asStateFlow()

    private var started = false

    /** « ACNTV.cm@SD » et « acntv.cm » désignent la même chaîne. */
    fun key(id: String?) = id?.substringBefore('@')?.lowercase()?.takeIf { it.isNotBlank() }

    fun programs(ch: Channel?): List<Program> = key(ch?.id)?.let { _guide.value[it] }.orEmpty()

    /** Programme en cours et suivant. */
    fun nowNext(ch: Channel?, now: Long = System.currentTimeMillis()): Pair<Program?, Program?> {
        val list = programs(ch)
        val i = list.indexOfFirst { now >= it.start && now < it.end }
        if (i < 0) return null to list.firstOrNull { it.start > now }
        return list[i] to list.getOrNull(i + 1)
    }

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        val file = File(app.filesDir, "epg/guide.xml.gz")
        XApp.scope.launch(Dispatchers.IO) {
            val state = LiveTv.state.filter { it.channels.isNotEmpty() }.first()
            val ids = state.channels.mapNotNullTo(HashSet()) { key(it.id) }
            if (file.isFile) load(file, ids)
            val url = state.epgUrl?.split(',', ' ')?.firstOrNull { it.startsWith("http") } ?: return@launch
            val old = System.currentTimeMillis() - file.lastModified() > MAX_AGE
            if ((!file.isFile || old) && allowed(app) && download(url, file)) load(file, ids)
        }
    }

    private fun allowed(context: Context): Boolean {
        if (!Prefs.dataSaver) return true
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    private suspend fun download(url: String, file: File): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".part")
            app.baseClient.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return@runCatching false
                tmp.outputStream().use { out -> r.body.byteStream().copyTo(out) }
            }
            if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
            Log.i(TAG, "Guide téléchargé : ${file.length() / 1024} Ko")
            true
        }.onFailure { Log.w(TAG, "Téléchargement : $it") }.getOrDefault(false)
    }

    private val format = SimpleDateFormat("yyyyMMddHHmmss Z", Locale.ROOT)

    private fun time(s: String?): Long? = s?.trim()?.let { t ->
        runCatching { format.parse(if (t.length > 14 && !t.contains(' ')) t.substring(0, 14) + " " + t.substring(14) else t)?.time }.getOrNull()
            ?: runCatching { format.parse(t.take(14) + " +0000")?.time }.getOrNull()
    }

    /** Lecture en flux : seules les chaînes de la liste et les 2 h passées / 30 h à venir (8 h sur box) sont gardées. */
    private fun load(file: File, ids: Set<String>) {
        val t0 = System.currentTimeMillis()
        val from = t0 - 2 * 3_600_000L
        // Box : 8 h à venir et des résumés plus courts (le guide reste en mémoire).
        val light = Prefs.lightDevice
        val until = t0 + (if (light) 8 else 30) * 3_600_000L
        val descMax = if (light) 120 else 300
        val out = HashMap<String, MutableList<Program>>()
        runCatching {
            GZIPInputStream(file.inputStream().buffered(64 * 1024)).use { input ->
                val p = Xml.newPullParser()
                p.setInput(input.reader())
                var channel: String? = null
                var start = 0L
                var end = 0L
                var title: String? = null
                var desc: String? = null
                var keep = false
                while (p.next() != XmlPullParser.END_DOCUMENT) {
                    if (p.eventType == XmlPullParser.START_TAG) when (p.name) {
                        "programme" -> {
                            channel = key(p.getAttributeValue(null, "channel"))
                            start = time(p.getAttributeValue(null, "start")) ?: 0
                            end = time(p.getAttributeValue(null, "stop")) ?: 0
                            keep = channel != null && channel in ids && end > from && start < until
                            title = null; desc = null
                        }
                        "title" -> if (keep && title == null) title = p.nextText()
                        "desc" -> if (keep && desc == null) desc = p.nextText().take(descMax)
                    } else if (p.eventType == XmlPullParser.END_TAG && p.name == "programme" && keep) {
                        val t = title
                        if (t != null) out.getOrPut(channel!!) { ArrayList() } += Program(start, end, t, desc)
                    }
                }
            }
        }.onFailure { Log.w(TAG, "Guide illisible : $it") }
        out.values.forEach { it.sortBy { p -> p.start } }
        if (out.isNotEmpty()) _guide.value = out
        Log.i(TAG, "${out.size} chaînes avec programmes, ${out.values.sumOf { it.size }} programmes en ${System.currentTimeMillis() - t0} ms")
    }
}
