package com.missax.core.live

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.content.Context
import android.util.Log
import com.missax.XApp
import com.missax.core.Content
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Une chaîne de tv/chaines.m3u. [number] = position dans la liste complète (zapping). */
data class Channel(
    val number: Int,
    val name: String,
    val url: String,
    val logo: String?,
    val group: String,
    val country: String?,
    val headers: Map<String, String>,
    /** tvg-id : lien avec le guide des programmes. */
    val id: String? = null,
)

/**
 * TV en direct : tv/chaines.m3u (≈ 11 600 chaînes, iptv-org), copie de l'APK au premier
 * lancement puis version à jour du serveur.
 */
object LiveTv {
    private const val TAG = "MissaXLive"
    const val PATH = "tv/chaines.m3u"

    data class State(
        val channels: List<Channel> = emptyList(),
        val groups: List<String> = emptyList(),
        /** Adresse du guide des programmes (en-tête x-tvg-url), pour l'étape EPG. */
        val epgUrl: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()
    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        XApp.scope.launch {
            val known = Content.cached(context, PATH)?.let { publish(it); it.length to it.hashCode() }
            Content.download(context, PATH) { it.startsWith("#EXTM3U") && it.contains("#EXTINF") }
                // Même liste que la copie locale : pas de deuxième analyse ni de deuxième copie en mémoire.
                ?.takeIf { (it.length to it.hashCode()) != known }?.let { publish(it) }
        }
    }

    /** « Mettre à jour la liste » : relit la liste du serveur. */
    var updating by androidx.compose.runtime.mutableStateOf(false)
        private set

    fun refresh(context: Context) {
        if (updating) return
        updating = true
        XApp.scope.launch {
            Content.download(context, PATH) { it.startsWith("#EXTM3U") && it.contains("#EXTINF") }?.let { publish(it) }
            updating = false
        }
    }

    private fun publish(text: String) {
        val parsed = runCatching { parse(text) }.onFailure { Log.e(TAG, "Liste illisible", it) }.getOrNull() ?: return
        _state.value = parsed
        Log.i(TAG, "${parsed.channels.size} chaînes, ${parsed.groups.size} catégories")
    }

    /** Application généraliste, contenus d'abord en français : pays dont les chaînes passent en tête. */
    private val FRENCH = listOf("FR", "BE", "CH", "CA", "LU", "MC")

    /** 0 = France, 1 = Belgique... ; même dernier rang pour tous les autres pays. */
    fun frenchRank(country: String?): Int =
        FRENCH.indexOf(country?.substringBefore(';')?.uppercase()).let { if (it < 0) FRENCH.size else it }

    private val attr = Regex("""([\w-]+)="([^"]*)"""")

    fun parse(text: String): State {
        val channels = ArrayList<Channel>(12_000)
        var epg: String? = null
        var info: String? = null
        val headers = HashMap<String, String>()
        // Catégories, pays et en-têtes se répètent des milliers de fois : une seule copie de chaque.
        val shared = HashMap<String, String>()
        fun share(s: String) = shared.getOrPut(s) { s }
        val sharedHeaders = HashMap<Map<String, String>, Map<String, String>>()
        text.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.startsWith("#EXTM3U") ->
                    epg = attr.findAll(line).firstOrNull { it.groupValues[1] == "x-tvg-url" }?.groupValues?.get(2)
                line.startsWith("#EXTINF") -> { info = line; headers.clear() }
                line.startsWith("#EXTVLCOPT:http-user-agent=") ->
                    headers["User-Agent"] = line.substringAfter('=')
                line.startsWith("#EXTVLCOPT:http-referrer=") ->
                    headers["Referer"] = line.substringAfter('=')
                line.isEmpty() || line.startsWith("#") -> Unit
                info != null -> {
                    val extinf = info!!
                    // Le nom suit la première virgule après le dernier attribut (il peut en contenir).
                    val comma = extinf.indexOf(',', maxOf(extinf.lastIndexOf('"'), 0))
                    val attrs = attr.findAll(if (comma > 0) extinf.substring(0, comma) else extinf)
                        .associate { it.groupValues[1] to it.groupValues[2] }
                    val name = if (comma > 0) extinf.substring(comma + 1).trim() else ""
                    if (name.isNotEmpty()) channels += Channel(
                        number = channels.size + 1,
                        name = name,
                        url = line,
                        logo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() },
                        group = share(attrs["group-title"]?.takeIf { it.isNotBlank() } ?: "Autres"),
                        country = attrs["tvg-country"]?.takeIf { it.isNotBlank() }?.let(::share),
                        headers = if (headers.isEmpty()) emptyMap() else HashMap(headers).let { h -> sharedHeaders.getOrPut(h) { h } },
                        id = attrs["tvg-id"]?.takeIf { it.isNotBlank() },
                    )
                    info = null
                }
            }
        }
        // Tri stable : le reste garde l'ordre de la liste. Les numéros suivent (zapping).
        val sorted = channels.sortedBy { frenchRank(it.country) }.mapIndexed { i, c -> if (c.number == i + 1) c else c.copy(number = i + 1) }
        val groups = channels.groupingBy { it.group }.eachCount().entries
            .sortedByDescending { it.value }.map { it.key }
        return State(sorted, groups, epg)
    }
}
