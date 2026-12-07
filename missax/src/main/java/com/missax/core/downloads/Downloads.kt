package com.missax.core.downloads

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.StatFs
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.app
import com.missax.R
import com.missax.XActivity
import com.missax.XApp
import com.missax.core.Prefs
import com.missax.core.catalog.XItem
import com.missax.core.player.PlayMeta
import com.missax.core.player.XSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.Executors

/**
 * Téléchargements (cahier des charges, section 10) : moteur de téléchargement de Media3.
 * HLS, DASH et fichiers simples ; file d'attente, pause / reprise, annulation, nombre de
 * téléchargements simultanés, dossier au choix (mémoire interne ou carte SD), lecture hors
 * connexion (le lecteur lit directement depuis le dossier).
 */
@OptIn(UnstableApi::class)
object Downloads {
    const val CHANNEL = "downloads"
    private const val HEADERS_PREFS = "missax_dl_headers"
    /** Raison d'arrêt « mis en pause par l'utilisateur ». */
    private const val PAUSED = 1
    private const val NO_SPACE = 2
    /** Marge gardée libre sur le support (le système et l'appli en ont besoin). */
    private const val MARGIN = 300L * 1024 * 1024

    /** Ce qu'on garde d'un téléchargement pour l'afficher et le lire (rangé dans la demande). */
    data class Item(
        val id: String,
        val title: String,
        val poster: String?,
        val meta: PlayMeta?,
        val state: Int,
        val paused: Boolean,
        val noSpace: Boolean,
        val percent: Float,
        val bytes: Long,
        val total: Long,
        /** Direct enregistré : fichier lu tel quel. */
        val liveFile: String? = null,
        /** Direct en cours d'enregistrement. */
        val recording: Boolean = false,
    ) {
        val done get() = state == Download.STATE_COMPLETED
        val failed get() = state == Download.STATE_FAILED
    }

    private val _items = MutableStateFlow<List<Item>>(emptyList())

    /** Téléchargements Media3 et directs enregistrés ([LiveRecorder]), les plus récents d'abord. */
    val items: StateFlow<List<Item>> = kotlinx.coroutines.flow.combine(_items, LiveRecorder.recs) { dl, recs ->
        recs.map { r ->
            Item(
                id = r.id, title = r.title, poster = r.poster,
                meta = runCatching { metaFrom(JSONObject(r.meta)) }.getOrNull(),
                state = when (r.state) {
                    LiveRecorder.State.DONE -> Download.STATE_COMPLETED
                    LiveRecorder.State.FAILED -> Download.STATE_FAILED
                    LiveRecorder.State.RECORDING -> Download.STATE_DOWNLOADING
                },
                paused = false, noSpace = false, percent = 0f, bytes = r.bytes, total = 0L,
                liveFile = r.file, recording = r.state == LiveRecorder.State.RECORDING,
            )
        } + dl
    }.stateIn(XApp.scope, kotlinx.coroutines.flow.SharingStarted.Eagerly, emptyList<Item>())

    private var manager: DownloadManager? = null
    private var cache: SimpleCache? = null
    private var db: StandaloneDatabaseProvider? = null
    private lateinit var appContext: Context

    // ------------------------------------------------------------------ Dossier

    data class Folder(val path: String, val removable: Boolean, val free: Long)

    /** Dossiers possibles : mémoire interne de l'appli, puis cartes SD / clés USB. */
    fun folders(ctx: Context): List<Folder> {
        val internal = File(ctx.filesDir, "downloads")
        val external = ctx.getExternalFilesDirs(null).filterNotNull().drop(1).map { File(it, "downloads") }
        return (listOf(internal) + external).map { f ->
            val free = runCatching { f.mkdirs(); StatFs(f.path).availableBytes }.getOrDefault(0L)
            Folder(f.absolutePath, f != internal, free)
        }
    }

    fun folder(ctx: Context): File = File(Prefs.getString("dl_dir") ?: File(ctx.filesDir, "downloads").absolutePath)

    /** Change de dossier (seulement sans téléchargement en cours ou terminé). */
    fun setFolder(ctx: Context, path: String): Boolean {
        if (_items.value.isNotEmpty()) return false
        Prefs.putString("dl_dir", path)
        manager?.release(); manager = null
        cache?.release(); cache = null
        manager(ctx)
        return true
    }

    var parallel: Int
        get() = Prefs.getString("dl_parallel")?.toIntOrNull()?.coerceIn(1, 3) ?: 2
        set(v) { Prefs.putString("dl_parallel", v.toString()); manager?.maxParallelDownloads = v }

    // ------------------------------------------------------------------ Moteur

    @Synchronized
    fun manager(ctx: Context): DownloadManager {
        manager?.let { return it }
        appContext = ctx.applicationContext
        val provider = db ?: StandaloneDatabaseProvider(appContext).also { db = it }
        val dir = folder(appContext).apply { mkdirs() }
        val c = cache ?: SimpleCache(dir, NoOpCacheEvictor(), provider).also { cache = it }
        val m = DownloadManager(appContext, provider, c, networkFactory(), Executors.newFixedThreadPool(3))
        m.maxParallelDownloads = parallel
        m.addListener(object : DownloadManager.Listener {
            override fun onDownloadChanged(dm: DownloadManager, download: Download, finalException: Exception?) = publish()
            override fun onDownloadRemoved(dm: DownloadManager, download: Download) = publish()
            override fun onInitialized(dm: DownloadManager) = publish()
        })
        manager = m
        // Progression : relue chaque seconde tant qu'un téléchargement avance.
        XApp.scope.launch {
            while (true) {
                delay(1_000)
                if (m.currentDownloads.any { it.state == Download.STATE_DOWNLOADING }) {
                    checkSpace(m)
                    publish()
                }
            }
        }
        return m
    }

    /** Réseau avec les en-têtes demandés par la source (Referer, User-Agent...), par hôte. */
    private fun networkFactory(): DataSource.Factory {
        val http = OkHttpDataSource.Factory(app.baseClient).setUserAgent(USER_AGENT)
        return ResolvingDataSource.Factory(http) { spec ->
            val h = headersFor(spec.uri.host)
            if (h.isEmpty()) spec else spec.withAdditionalHeaders(h)
        }
    }

    private fun headersFor(host: String?): Map<String, String> {
        if (host == null) return emptyMap()
        val raw = appContext.getSharedPreferences(HEADERS_PREFS, Context.MODE_PRIVATE).getString(host, null) ?: return emptyMap()
        return runCatching { JSONObject(raw).let { o -> o.keys().asSequence().associateWith { o.getString(it) } } }.getOrDefault(emptyMap())
    }

    /** Lecture hors connexion : le lecteur lit depuis le dossier, sans réseau. */
    fun offlineFactory(ctx: Context): DataSource.Factory {
        manager(ctx)
        return CacheDataSource.Factory().setCache(cache!!).setUpstreamDataSourceFactory(null).setCacheWriteDataSinkFactory(null)
    }

    fun mediaItem(ctx: Context, id: String): MediaItem? =
        manager(ctx).downloadIndex.getDownload(id)?.request?.toMediaItem()

    private fun publish() {
        val m = manager ?: return
        val list = ArrayList<Download>()
        runCatching { m.downloadIndex.getDownloads().use { c -> while (c.moveToNext()) list += c.download } }
        _items.value = list.sortedByDescending { it.startTimeMs }.map { d ->
            val o = runCatching { JSONObject(String(d.request.data)) }.getOrNull()
            Item(
                id = d.request.id,
                title = o?.optString("title")?.takeIf { it.isNotBlank() } ?: d.request.id,
                poster = o?.optString("poster")?.takeIf { it.isNotBlank() && it != "null" },
                meta = o?.let { metaFrom(it) },
                state = d.state,
                paused = d.state == Download.STATE_STOPPED && d.stopReason != Download.STOP_REASON_NONE,
                noSpace = d.state == Download.STATE_STOPPED && d.stopReason == NO_SPACE,
                percent = d.percentDownloaded.takeIf { it >= 0 } ?: 0f,
                bytes = d.bytesDownloaded,
                total = d.contentLength,
            )
        }
    }

    /**
     * Espace disque : un téléchargement qui ne tiendra pas (taille annoncée) ou un support
     * presque plein met la file en attente « espace insuffisant » au lieu de remplir l'appareil.
     */
    private fun checkSpace(m: DownloadManager) {
        val free = runCatching { StatFs(folder(appContext).path).availableBytes }.getOrDefault(Long.MAX_VALUE)
        var stopped = false
        m.currentDownloads.filter { it.state == Download.STATE_DOWNLOADING }.forEach { d ->
            val left = if (d.contentLength > 0) d.contentLength - d.bytesDownloaded else 0L
            if (free < MARGIN || left > free - MARGIN) {
                DownloadService.sendSetStopReason(appContext, XDownloadService::class.java, d.request.id, NO_SPACE, false)
                stopped = true
            }
        }
        if (stopped) XApp.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            android.widget.Toast.makeText(appContext, appContext.getString(R.string.dl_no_space), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    private fun metaFrom(o: JSONObject): PlayMeta? = runCatching {
        PlayMeta(
            show = XItem.fromJson(o.getJSONObject("show")),
            universe = o.optString("universe"),
            dataUrl = o.getString("dataUrl"),
            title = o.optString("title"),
            season = o.optInt("season", 0).takeIf { it > 0 },
            episode = o.optInt("episode", 0).takeIf { it > 0 },
        )
    }.getOrNull()

    fun idFor(meta: PlayMeta): String = MessageDigest.getInstance("SHA-1")
        .digest((meta.show.apiName + "|" + meta.dataUrl).toByteArray())
        .joinToString("") { "%02x".format(it) }

    /** Ce titre peut-il être téléchargé avec cette source ? (pas de direct, pas de son séparé) */
    fun canDownload(meta: PlayMeta?, src: XSource?) =
        meta != null && !meta.audio && src != null && src.audioUrl == null && !src.offline && src.url.startsWith("http")

    fun isDownloaded(meta: PlayMeta?) = meta != null && items.value.any { it.id == idFor(meta) || it.id == idFor(meta) + "_live" }

    /**
     * Ajoute [meta] à la file avec la source [src] (celle qui se lit en ce moment). [live] : un
     * direct, enregistré au fur et à mesure jusqu'à sa fin ([LiveRecorder]).
     */
    fun add(ctx: Context, meta: PlayMeta, src: XSource, live: Boolean = false) {
        if (live) {
            val data = JSONObject()
                .put("title", meta.title).put("show", meta.show.toJson()).put("universe", meta.universe).put("dataUrl", meta.dataUrl)
            return LiveRecorder.start(ctx, meta, src, data.toString())
        }
        manager(ctx)
        val uri = Uri.parse(src.url)
        val headers = LinkedHashMap<String, String>()
        src.referer?.takeIf { it.isNotBlank() }?.let { headers["Referer"] = it }
        headers.putAll(src.headers)
        if (headers.isNotEmpty() && uri.host != null) {
            appContext.getSharedPreferences(HEADERS_PREFS, Context.MODE_PRIVATE).edit()
                .putString(uri.host, JSONObject(headers as Map<*, *>).toString()).apply()
        }
        val data = JSONObject()
            .put("title", meta.title).put("poster", meta.show.poster ?: JSONObject.NULL)
            .put("show", meta.show.toJson()).put("universe", meta.universe).put("dataUrl", meta.dataUrl)
            .put("season", meta.season ?: 0).put("episode", meta.episode ?: 0)
        val mime = when (src.kind) {
            XSource.Kind.HLS -> MimeTypes.APPLICATION_M3U8
            XSource.Kind.DASH -> MimeTypes.APPLICATION_MPD
            else -> when {
                src.url.substringBefore('?').endsWith(".m3u8", true) -> MimeTypes.APPLICATION_M3U8
                src.url.substringBefore('?').endsWith(".mpd", true) -> MimeTypes.APPLICATION_MPD
                else -> null
            }
        }
        val request = DownloadRequest.Builder(idFor(meta), uri).setMimeType(mime).setData(data.toString().toByteArray()).build()
        DownloadService.sendAddDownload(ctx, XDownloadService::class.java, request, false)
    }

    fun pause(ctx: Context, id: String) = if (id.endsWith("_live")) LiveRecorder.stop(id) else DownloadService.sendSetStopReason(ctx, XDownloadService::class.java, id, PAUSED, false)
    fun resume(ctx: Context, id: String) = DownloadService.sendSetStopReason(ctx, XDownloadService::class.java, id, Download.STOP_REASON_NONE, false)
    fun remove(ctx: Context, id: String) = if (id.endsWith("_live")) LiveRecorder.remove(id) else DownloadService.sendRemoveDownload(ctx, XDownloadService::class.java, id, false)
    fun pauseAll(ctx: Context) = DownloadService.sendPauseDownloads(ctx, XDownloadService::class.java, false)
    fun resumeAll(ctx: Context) {
        _items.value.filter { it.paused }.forEach { resume(ctx, it.id) }
        DownloadService.sendResumeDownloads(ctx, XDownloadService::class.java, false)
    }

    /** Source du lecteur pour un téléchargement terminé. */
    fun source(item: Item) = item.liveFile?.let { XSource(android.net.Uri.fromFile(File(it)).toString(), "Hors connexion", kind = XSource.Kind.PROGRESSIVE) }
        ?: XSource(item.id, "Hors connexion", offline = true)

    fun start(ctx: Context) {
        manager(ctx)
        runCatching { DownloadService.start(ctx.applicationContext, XDownloadService::class.java) }
    }

    /**
     * Au lancement : Media3 ne reprend la file qu'avec son service. On le relance, après le
     * premier affichage, seulement si le dossier contient déjà des téléchargements.
     */
    fun resumeOnLaunch(ctx: Context) {
        val app = ctx.applicationContext
        XApp.scope.launch(kotlinx.coroutines.Dispatchers.Main) {
            delay(4_000)
            val pending = runCatching { folder(app).list()?.any { it != "cached_content_index.exi" } == true }.getOrDefault(false)
            if (pending) runCatching { DownloadService.start(app, XDownloadService::class.java) }
        }
    }

    fun notification(ctx: Context, downloads: List<Download>, notMet: Int): Notification {
        val open = PendingIntent.getActivity(
            ctx, 9, Intent(ctx, XActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return DownloadNotificationHelper(ctx, CHANNEL)
            .buildProgressNotification(ctx, R.drawable.ic_notification, open, null, downloads, notMet)
    }
}

/** Service de premier plan pendant les téléchargements (l'appli peut être fermée). */
@OptIn(UnstableApi::class)
class XDownloadService : DownloadService(
    21, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, Downloads.CHANNEL, R.string.nav_downloads, 0,
) {
    override fun getDownloadManager(): DownloadManager = Downloads.manager(this)
    override fun getScheduler(): Scheduler? = null
    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification =
        Downloads.notification(this, downloads, notMetRequirements)
}
