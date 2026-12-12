package com.missax.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.lagradost.cloudstream3.TvType
import com.missax.XApp
import com.missax.core.audio.Audio
import com.missax.core.audio.Podcasts
import com.missax.core.audio.Radio
import com.missax.core.player.AudioInfo
import com.missax.core.catalog.Details
import com.missax.core.catalog.XItem
import com.missax.core.db.HistoryEntry
import com.missax.core.db.Library
import com.missax.core.player.Ep
import com.missax.core.player.Links
import com.missax.core.player.PlayMeta
import com.missax.core.universe.Tile
import com.missax.core.universe.XUniverse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lancements de lecture communs (vignettes, carrousel, fiche, « Reprendre »). */
object Play {

    /** Univers où la lecture commence (la rangée « Reprendre » de cet univers la montrera). */
    val universe: String get() = if (Nav.page == Page.UNIVERSE) Nav.universe.id else XUniverse.HOME.id

    /**
     * Vignette : les vidéos YouTube se lisent tout de suite, la musique et la radio s'écoutent
     * (avec [queue] comme file d'attente), un podcast ouvre ses épisodes, le reste ouvre la fiche.
     */
    fun open(context: Context, tile: Tile, queue: List<Tile> = emptyList()) {
        if (audio(context, tile.item, queue.map { it.item })) return
        if (tile.item.isYouTube) youtube(context, tile.item) else Nav.openTile(tile)
    }

    fun open(context: Context, item: XItem, queue: List<XItem> = emptyList()) {
        if (audio(context, item, queue)) return
        if (item.isYouTube) youtube(context, item) else Nav.open(Screen.Detail(item))
    }

    fun isMusic(item: XItem) = item.isYouTube && item.type == TvType.Music

    /** Contenus audio : vrai si [item] a été pris en charge. */
    private fun audio(context: Context, item: XItem, queue: List<XItem>): Boolean {
        when {
            Podcasts.isShow(item) -> Nav.open(Screen.Podcast(item))
            item.apiName == Radio.API_NAME -> {
                val list = queue.filter { it.apiName == Radio.API_NAME }.ifEmpty { listOf(item) }
                Audio.play(context, list, list.indexOf(item).coerceAtLeast(0), AudioInfo.Kind.RADIO)
                openPlayerOnTv(context)
            }
            isMusic(item) -> {
                val list = queue.filter { isMusic(it) }.ifEmpty { listOf(item) }
                Audio.play(context, list, list.indexOf(item).coerceAtLeast(0), AudioInfo.Kind.MUSIC)
                openPlayerOnTv(context)
            }
            else -> return false
        }
        return true
    }

    /** « Voir le clip » : la vidéo du titre écouté. */
    fun clip(context: Context, item: XItem) {
        Audio.stop()
        youtube(context, item)
    }

    /** Vidéo YouTube, reprise à la position enregistrée. */
    fun youtube(context: Context, item: XItem) {
        if (Stage.accepts(context)) return Stage.play(context, item)
        val app = context.applicationContext
        val where = universe
        Nav.open(Screen.Player())
        XApp.scope.launch {
            val start = Library.position(item.apiName, item.url)?.takeIf { !it.watched }?.positionMs ?: 0L
            val meta = PlayMeta(item, where, item.url, item.name, startMs = start, episodes = listOf(Ep(item.url, item.name)))
            withContext(Dispatchers.Main) { Links.play(app, null, meta) }
        }
    }

    /** Lit [ep] de [item] (fiche) en reprenant à sa position enregistrée. */
    fun episode(context: Context, item: XItem, ep: Ep, episodes: List<Ep>, fromStart: Boolean = false) {
        val app = context.applicationContext
        val where = universe
        com.missax.core.player.XPlayer.loading(ep.title)
        Nav.open(Screen.Player())
        XApp.scope.launch {
            val start = if (fromStart) 0L
            else Library.position(item.apiName, ep.data)?.takeIf { !it.watched }?.positionMs ?: 0L
            val meta = PlayMeta(item, where, ep.data, ep.title, ep.season, ep.episode, start, episodes)
            val api = Details.resolve(item)
            // Lecteur refermé pendant la recherche de l'extension : on ne lance plus rien.
            withContext(Dispatchers.Main) { if (Nav.current is Screen.Player) Links.play(app, api, meta) }
        }
    }

    /** « Reprendre la lecture » : bon titre, bon épisode, bonne seconde. */
    fun resume(context: Context, entry: HistoryEntry) {
        val item = entry.xItem ?: return
        if (entry.audio) { Audio.resume(context, entry); openPlayerOnTv(context); return }
        if (item.isYouTube && Stage.accepts(context)) return Stage.play(context, item)
        val app = context.applicationContext
        Nav.open(Screen.Player())
        XApp.scope.launch {
            val episodes = if (item.isYouTube) emptyList()
            else com.missax.core.plugins.PluginPopups.userAction { Details.load(item, 20_000) }?.let { PlayMeta.episodesOf(it) }.orEmpty()
            val meta = PlayMeta(
                item, entry.universe, entry.dataUrl, entry.title, entry.season, entry.episode,
                if (entry.finished) 0L else entry.positionMs, episodes, entry.audio,
            )
            val api = if (item.isYouTube) null else Details.resolve(item)
            // Lecteur refermé pendant la recherche de l'extension : on ne lance plus rien.
            withContext(Dispatchers.Main) { if (Nav.current is Screen.Player) Links.play(app, api, meta) }
        }
    }

    /** « Regarder » depuis le carrousel : reprise, sinon premier épisode ; la fiche si rien n'est lisible. */
    fun watch(context: Context, tile: Tile) {
        val item = tile.item
        if (audio(context, item, listOf(item))) return
        if (item.isYouTube) return youtube(context, item)
        XApp.scope.launch {
            Library.historyOf(item)?.takeIf { !it.finished }?.let { entry ->
                withContext(Dispatchers.Main) { resume(context, entry) }
                return@launch
            }
            val episodes = com.missax.core.plugins.PluginPopups.userAction { Details.load(item, 20_000) }?.let { PlayMeta.episodesOf(it) }.orEmpty()
            val api = Details.resolve(item)
            withContext(Dispatchers.Main) {
                val first = episodes.firstOrNull()
                if (first == null || api == null) Nav.openTile(tile)
                else episode(context, item, first, episodes)
            }
        }
    }

    /**
     * Lecture directe, sans passer par la fiche (Sports, demande du propriétaire) : le lecteur
     * s'ouvre tout de suite sur « chargement », les liens du titre sont cherchés derrière ; la
     * fiche ne s'ouvre que si rien n'est lisible.
     */
    fun direct(context: Context, item: XItem) {
        if (audio(context, item, listOf(item))) return
        if (item.isYouTube) return youtube(context, item)
        val app = context.applicationContext
        val where = universe
        com.missax.core.player.XPlayer.loading(item.name)
        Nav.open(Screen.Player())
        XApp.scope.launch {
            val episodes = com.missax.core.plugins.PluginPopups.userAction { Details.load(item, 20_000) }?.let { PlayMeta.episodesOf(it) }.orEmpty()
            val api = Details.resolve(item)
            withContext(Dispatchers.Main) {
                val first = episodes.firstOrNull()
                if (first == null || api == null) {
                    if (Nav.current is Screen.Player) { com.missax.core.player.XPlayer.stop(); Nav.back() }
                    Nav.open(Screen.Detail(item))
                } else if (Nav.current is Screen.Player) {
                    Links.play(app, api, PlayMeta(item, where, first.data, first.title, first.season, first.episode, 0L, episodes))
                }
            }
        }
    }

    /**
     * Sports : lit la première diffusion de [items] qui marche. Une diffusion sans lien, ou dont
     * tous les liens échouent, passe la main à la suivante ; si aucune ne marche, le lecteur se
     * ferme sur un message clair (jamais une autre fiche ou une autre chaîne à la place du match).
     */
    fun firstWorking(context: Context, items: List<XItem>, title: String = items.firstOrNull()?.name.orEmpty()) {
        val list = items.filter { !it.isYouTube && it.apiName != Radio.API_NAME }
        if (list.isEmpty()) return
        val app = context.applicationContext
        val where = universe
        com.missax.core.player.XPlayer.loading(title)
        Nav.open(Screen.Player())
        fun attempt(i: Int) {
            if (Nav.current !is Screen.Player) return
            if (i >= list.size) {
                com.missax.core.player.XPlayer.stop()
                if (Nav.current is Screen.Player) Nav.back()
                android.widget.Toast.makeText(app, app.getString(com.missax.R.string.sports_none_working), android.widget.Toast.LENGTH_LONG).show()
                return
            }
            val item = list[i]
            com.missax.core.player.XPlayer.loading(item.name)
            XApp.scope.launch {
                val episodes = com.missax.core.plugins.PluginPopups.userAction { Details.load(item, 20_000) }?.let { PlayMeta.episodesOf(it) }.orEmpty()
                val api = Details.resolve(item)
                withContext(Dispatchers.Main) {
                    val first = episodes.firstOrNull()
                    if (Nav.current !is Screen.Player) return@withContext
                    if (first == null || api == null) {
                        android.util.Log.i("MissaXSports", "Diffusion ${i + 1}/${list.size} sans lien : ${item.apiName} · ${item.name}")
                        attempt(i + 1)
                    } else {
                        val meta = PlayMeta(item, where, first.data, first.title, first.season, first.episode, 0L, episodes)
                        com.missax.core.player.XPlayer.onGiveUp(meta) {
                            android.util.Log.i("MissaXSports", "Diffusion ${i + 1}/${list.size} illisible : ${item.apiName} · ${item.name}")
                            attempt(i + 1)
                        }
                        Links.play(app, api, meta)
                    }
                }
            }
        }
        attempt(0)
    }

    fun online(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }
}

/** « 1:02:15 » ou « 12:34 ». */
fun formatTime(ms: Long): String {
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
