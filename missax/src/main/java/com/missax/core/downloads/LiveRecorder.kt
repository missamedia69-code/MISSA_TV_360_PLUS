package com.missax.core.downloads

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.app
import com.missax.R
import com.missax.XActivity
import com.missax.XApp
import com.missax.core.Prefs
import com.missax.core.player.PlayMeta
import com.missax.core.player.XSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/**
 * Téléchargement d'un DIRECT (demande du propriétaire) : le moteur de Media3 ne prend d'un
 * direct HLS que la fenêtre en mémoire (≈ 30 s). Ici, on enregistre le direct au fur et à
 * mesure : la liste de lecture est relue toutes les quelques secondes et chaque nouveau segment
 * est ajouté au fichier, jusqu'à la fin du direct (#EXT-X-ENDLIST, ou flux arrêté), un arrêt
 * demandé par l'utilisateur, ou 6 h d'enregistrement. Le fichier (.ts ou fMP4) se lit hors
 * connexion comme un téléchargement ordinaire.
 */
object LiveRecorder {
    private const val PREFS_KEY = "live_recordings"
    private const val MAX_MS = 6L * 3600 * 1000
    /** Lectures de la liste en échec d'affilée avant de considérer le direct terminé. */
    private const val MAX_FAILURES = 8

    enum class State { RECORDING, DONE, FAILED }

    data class Rec(
        val id: String,
        val title: String,
        val poster: String?,
        val meta: String,
        val file: String,
        val state: State,
        val bytes: Long,
        val startedAt: Long,
    ) {
        fun toJson() = JSONObject().put("id", id).put("title", title).put("poster", poster ?: JSONObject.NULL).put("meta", meta)
            .put("file", file).put("state", state.name).put("bytes", bytes).put("startedAt", startedAt)
    }

    private val _recs = MutableStateFlow(load())
    val recs: StateFlow<List<Rec>> = _recs.asStateFlow()
    private val jobs = HashMap<String, Job>()

    private fun load(): List<Rec> = runCatching {
        val arr = JSONArray(Prefs.getString(PREFS_KEY) ?: "[]")
        (0 until arr.length()).map { arr.getJSONObject(it) }.map { o ->
            val st = runCatching { State.valueOf(o.getString("state")) }.getOrDefault(State.FAILED)
            val bytes = o.optLong("bytes")
            Rec(
                o.getString("id"), o.optString("title"), o.optString("poster").takeIf { it.isNotBlank() && it != "null" },
                o.optString("meta"), o.getString("file"),
                // Appli fermée pendant l'enregistrement : ce qui est déjà enregistré reste lisible.
                if (st == State.RECORDING) (if (bytes > 0) State.DONE else State.FAILED) else st,
                bytes, o.optLong("startedAt"),
            )
        }.filter { File(it.file).exists() || it.state == State.FAILED }
    }.getOrDefault(emptyList())

    private fun save() {
        Prefs.putString(PREFS_KEY, JSONArray(_recs.value.map { it.toJson() }).toString())
    }

    private fun update(id: String, f: (Rec) -> Rec) {
        _recs.value = _recs.value.map { if (it.id == id) f(it) else it }
    }

    fun isRecording(id: String) = _recs.value.any { it.id == id && it.state == State.RECORDING }

    /** Lance l'enregistrement du direct [src] ([meta] : titre, affiche, pour la lecture hors connexion). */
    fun start(ctx: Context, meta: PlayMeta, src: XSource, metaJson: String) {
        val app = ctx.applicationContext
        val id = Downloads.idFor(meta) + "_live"
        if (isRecording(id)) return
        val dir = File(Downloads.folder(app), "live").apply { mkdirs() }
        val file = File(dir, "${System.currentTimeMillis()}.ts")
        val rec = Rec(id, meta.title, meta.show.poster, metaJson, file.absolutePath, State.RECORDING, 0L, System.currentTimeMillis())
        _recs.value = listOf(rec) + _recs.value.filter { it.id != id }
        save()
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = USER_AGENT
        src.referer?.takeIf { it.isNotBlank() }?.let { headers["Referer"] = it }
        headers.putAll(src.headers)
        runCatching {
            val i = Intent(app, LiveRecordService::class.java)
            if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(i) else app.startService(i)
        }
        jobs[id] = XApp.scope.launch(Dispatchers.IO) {
            val ok = runCatching { record(id, src.url, headers, file) }.isSuccess
            val bytes = file.length()
            update(id) { it.copy(state = if (bytes > 0 && ok) State.DONE else if (bytes > 0) State.DONE else State.FAILED, bytes = bytes) }
            save()
            jobs.remove(id)
            if (jobs.isEmpty()) runCatching { app.stopService(Intent(app, LiveRecordService::class.java)) }
        }
    }

    /** Arrête l'enregistrement : ce qui est déjà enregistré reste lisible. */
    fun stop(id: String) { jobs[id]?.cancel() }

    fun remove(id: String) {
        jobs[id]?.cancel()
        _recs.value.firstOrNull { it.id == id }?.let { runCatching { File(it.file).delete() } }
        _recs.value = _recs.value.filter { it.id != id }
        save()
    }

    private fun get(url: String, headers: Map<String, String>): okhttp3.Response {
        val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        return app.baseClient.newCall(req).execute()
    }

    private fun text(url: String, headers: Map<String, String>): String? =
        get(url, headers).use { if (it.isSuccessful) it.body.string() else null }

    private fun resolve(base: String, ref: String): String = java.net.URI(base).resolve(ref.trim()).toString()

    /** Liste maîtresse : la variante la plus haute ne dépassant pas 720p (sinon la plus basse). */
    private fun pickVariant(master: String, text: String): String {
        val lines = text.lines()
        data class V(val url: String, val height: Int, val bw: Long)
        val variants = ArrayList<V>()
        lines.forEachIndexed { i, l ->
            if (l.startsWith("#EXT-X-STREAM-INF")) {
                val uri = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") } ?: return@forEachIndexed
                val h = Regex("RESOLUTION=\\d+x(\\d+)").find(l)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val bw = Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0
                variants += V(resolve(master, uri), h, bw)
            }
        }
        val fit = variants.filter { it.height in 1..720 }.maxByOrNull { it.height * 10_000_000L + it.bw }
        return (fit ?: variants.minByOrNull { it.bw } ?: return master).url
    }

    private suspend fun record(id: String, url: String, headers: Map<String, String>, file: File) {
        val first = text(url, headers) ?: error("liste illisible")
        val media = if ("#EXT-X-STREAM-INF" in first) pickVariant(url, first) else url
        val started = System.currentTimeMillis()
        var lastSeq = -1L
        var failures = 0
        var mapWritten = false
        var writes = 0
        FileOutputStream(file, true).use { out ->
            while (kotlin.coroutines.coroutineContext.isActive && System.currentTimeMillis() - started < MAX_MS) {
                val pl = runCatching { text(media, headers) }.getOrNull()
                if (pl == null) {
                    if (++failures >= MAX_FAILURES) return
                    delay(4_000); continue
                }
                failures = 0
                val lines = pl.lines()
                if (lines.any { it.startsWith("#EXT-X-KEY") && !it.contains("METHOD=NONE") }) error("flux chiffré")
                var seq = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE:") }?.substringAfter(':')?.trim()?.toLongOrNull() ?: 0L
                val target = lines.firstOrNull { it.startsWith("#EXT-X-TARGETDURATION:") }?.substringAfter(':')?.trim()?.toIntOrNull() ?: 6
                if (!mapWritten) lines.firstOrNull { it.startsWith("#EXT-X-MAP:") }?.let { m ->
                    Regex("URI=\"([^\"]+)\"").find(m)?.groupValues?.get(1)?.let { u ->
                        get(resolve(media, u), headers).use { r -> r.body.byteStream().copyTo(out) }
                    }
                    mapWritten = true
                }
                for (l in lines) {
                    if (l.isBlank() || l.startsWith("#")) continue
                    if (seq > lastSeq) {
                        val ok = runCatching {
                            get(resolve(media, l), headers).use { r -> if (r.isSuccessful) { r.body.byteStream().copyTo(out); true } else false }
                        }.getOrDefault(false)
                        if (ok) {
                            lastSeq = seq
                            if (++writes % 3 == 0) { out.flush(); update(id) { it.copy(bytes = file.length()) } }
                        }
                    }
                    seq++
                }
                if (lines.any { it.startsWith("#EXT-X-ENDLIST") }) return // direct terminé
                delay((target * 1000L / 2).coerceIn(2_000, 6_000))
            }
        }
    }
}

/** Service de premier plan pendant l'enregistrement d'un direct (l'appli peut être fermée). */
class LiveRecordService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val open = PendingIntent.getActivity(this, 11, Intent(this, XActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n: Notification = NotificationCompat.Builder(this, Downloads.CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.dl_live_recording_notif))
            .setContentText(LiveRecorder.recs.value.firstOrNull { it.state == LiveRecorder.State.RECORDING }?.title ?: "")
            .setContentIntent(open).setOngoing(true).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(22, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        else startForeground(22, n)
        return START_NOT_STICKY
    }
}
