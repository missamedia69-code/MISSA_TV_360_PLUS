package com.missax.core.player

import android.util.Log
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.missax.core.live.Channel
import com.missax.XApp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Conversion des liens d'extensions et des chaînes TV en sources du lecteur. */
object Links {
    private const val TAG = "MissaXLinks"

    fun ExtractorLink.toSource(): XSource? {
        val kind = when (type) {
            ExtractorLinkType.M3U8 -> XSource.Kind.HLS
            ExtractorLinkType.DASH -> XSource.Kind.DASH
            ExtractorLinkType.VIDEO -> XSource.Kind.AUTO
            else -> return null // torrent, magnet : non pris en charge
        }
        val label = buildString {
            append(name.ifBlank { source })
            if (quality > 0) append(" · ${quality}p")
        }
        return XSource(url, label, quality, kind, headers, referer)
    }

    fun Channel.toSource() = XSource(
        url = url,
        label = name,
        kind = XSource.Kind.AUTO,
        headers = headers - "Referer",
        referer = headers["Referer"],
    )

    /**
     * Cherche les liens de [data] et lance la lecture dès que les premiers arrivent (au plus
     * 3 s d'attente après le premier, pour garder la meilleure qualité en tête). Les liens
     * suivants sont ajoutés à la file de secours du lecteur.
     */
    private var job: Job? = null

    /** Arrête la recherche de liens en cours (le lecteur se ferme). */
    fun cancel() { job?.cancel(); job = null; searching = false }

    /** Vrai tant que les extensions peuvent encore envoyer des liens pour le titre en cours. */
    @Volatile var searching = false
        private set

    /** Vidéo YouTube (Docs & Live, Enfants, bandes-annonces). */
    fun playYouTube(context: android.content.Context, videoId: String, title: String, meta: PlayMeta? = null) {
        cancel()
        lastApi = null
        XPlayer.loading(title, meta)
        job = XApp.scope.launch {
            val maxHeight = if (com.missax.core.Prefs.lightDevice) 720 else 1080
            val s = com.missax.core.youtube.YouTube.streams(videoId, maxHeight)
            val sources = buildList {
                s?.hls?.let { add(XSource(it, "YouTube · direct", kind = XSource.Kind.HLS)) }
                if (s?.video != null && s.audio != null) add(XSource(s.video, "YouTube · ${s.height}p", s.height, XSource.Kind.PROGRESSIVE, audioUrl = s.audio))
                s?.muxed?.let { add(XSource(it, "YouTube", kind = XSource.Kind.PROGRESSIVE)) }
            }
            withContext(Dispatchers.Main) { XPlayer.play(context, s?.title?.ifBlank { null } ?: title, sources) }
        }
    }

    fun loadAndPlay(
        context: android.content.Context,
        api: MainAPI,
        data: String,
        title: String,
        meta: PlayMeta? = null,
    ) {
        cancel()
        lastApi = api
        XPlayer.loading(title, meta)
        job = XApp.scope.launch {
            com.missax.core.plugins.PluginPopups.userAction { search(context, api, data, title) }
        }
    }

    /** Extension du titre en cours (épisode suivant, « Recharger les liens »). */
    var lastApi: MainAPI? = null
        private set

    fun play(context: android.content.Context, api: MainAPI?, meta: PlayMeta) {
        if (meta.show.isYouTube) {
            val id = com.missax.core.youtube.YouTube.videoId(meta.dataUrl) ?: return
            playYouTube(context, id, meta.title, meta)
        } else if (api != null) {
            loadAndPlay(context, api, meta.dataUrl, meta.title, meta)
        } else {
            // Extension absente (pas encore chargée, retirée) : échec visible au lieu d'une
            // attente sans fin ; « Recharger les liens » réessaie.
            XPlayer.loading(meta.title, meta)
            XPlayer.play(context, meta.title, emptyList())
        }
    }

    fun hasNext(): Boolean = XPlayer.state.value.meta?.next != null

    /** Épisode suivant de la série en cours. */
    fun playNext(context: android.content.Context): Boolean {
        val m = XPlayer.state.value.meta ?: return false
        val next = m.next ?: return false
        XPlayer.saveProgress()
        play(context, lastApi, m.with(next))
        return true
    }

    /** Relance la recherche des liens du titre en cours, à la même position. */
    fun reload(context: android.content.Context) {
        val m = XPlayer.state.value.meta ?: return
        val meta = m.copy(startMs = XPlayer.position())
        lastApi?.let { return play(context, it, meta) }
        XApp.scope.launch {
            val api = com.missax.core.catalog.Details.resolve(m.show)
            withContext(Dispatchers.Main) { play(context, api, meta) }
        }
    }

    /**
     * Ordre d'essai des liens : le meilleur d'abord. Avec une limite de qualité (réglage, ou 720p
     * sur box), les liens qui la respectent passent devant : un fichier 2160p n'a qu'une seule
     * image, le lecteur ne peut pas la réduire, et il faisait tuer l'appli sur une box de 2 Go.
     * Les liens trop grands restent en secours, du plus petit au plus grand.
     */
    private fun ordered(list: List<XSource>): List<XSource> {
        val max = XPlayer.heightLimit()
        val (ok, tooBig) = list.partition { it.quality <= max }
        return ok.sortedByDescending { it.quality } + tooBig.sortedBy { it.quality }
    }

    private suspend fun search(
        context: android.content.Context,
        api: MainAPI,
        data: String,
        title: String,
    ) = coroutineScope {
        val found = ArrayList<XSource>()
        val subs = ArrayList<XSubtitle>()
        var started = false
        val firstAt = java.util.concurrent.atomic.AtomicLong(0L)

        searching = true
        val lookup = launch(Dispatchers.IO) {
            withTimeoutOrNull(60_000) {
                runCatching {
                    api.loadLinks(data, false, { sub ->
                        synchronized(subs) { subs += XSubtitle(sub.url, sub.lang, sub.headers) }
                    }) { link ->
                        val src = link.toSource() ?: return@loadLinks
                        synchronized(found) {
                            found += src
                            firstAt.compareAndSet(0L, System.currentTimeMillis())
                        }
                    }
                }.onFailure { Log.w(TAG, "${api.name} : $it") }
            }
        }

        fun snapshot() = synchronized(found) { ordered(found.distinctBy { it.url }) }
        fun subsSnapshot() = synchronized(subs) { subs.distinctBy { it.url } }

        // Début de la lecture : 3 s après le premier lien, ou à la fin de la recherche.
        while (!started) {
            val now = System.currentTimeMillis()
            val first = firstAt.get()
            val ready = (first != 0L && now - first > 3_000) || (lookup.isCompleted && first != 0L)
            if (ready) {
                started = true
                withContext(Dispatchers.Main) { XPlayer.play(context, title, snapshot(), subsSnapshot()) }
            } else if (lookup.isCompleted) {
                searching = false
                withContext(Dispatchers.Main) { XPlayer.play(context, title, emptyList()) }
                return@coroutineScope
            } else delay(150)
        }
        lookup.join()
        searching = false
        withContext(Dispatchers.Main) {
            XPlayer.addSources(context, snapshot(), subsSnapshot())
            // Tous les liens ont déjà échoué pendant la recherche : relais éventuel.
            XPlayer.gaveUp()
        }
    }
}
