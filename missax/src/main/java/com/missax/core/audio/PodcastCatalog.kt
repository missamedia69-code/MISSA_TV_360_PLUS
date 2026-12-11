package com.missax.core.audio

import android.content.Context
import android.util.Log
import com.missax.R
import com.missax.XApp
import com.missax.core.catalog.XItem
import com.missax.core.youtube.YouTubeCatalog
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
 * Rangées de l'univers Podcasts (5.10) : À la une, Société, Culture (émissions en français) — requêtes de
 * l'annuaire iTunes reprises de MissaPodcastProviders. Cache sur disque, mise à jour par jour.
 */
object PodcastCatalog {
    private const val TAG = "MissaXPodCatalog"
    private const val REFRESH_MS = 24L * 60 * 60 * 1000

    private data class Query(val term: String, val country: String = "FR")

    private val groups: List<Pair<YouTubeCatalog.Category, List<Query>>> = listOf(
        cat("pod_top", 10, R.string.podcasts_top, R.string.podcasts_top_chip) to listOf(
            Query("podcast francais"), Query("radio france"), Query("france inter"), Query("rtl"), Query("europe 1"), Query("rmc"),
        ),
        cat("pod_society", 20, R.string.podcasts_society, R.string.podcasts_society_chip) to listOf(
            Query("podcast actualite"), Query("podcast societe"), Query("podcast economie"), Query("podcast faits divers"), Query("podcast interview"),
        ),
        cat("pod_culture", 30, R.string.podcasts_culture, R.string.podcasts_culture_chip) to listOf(
            Query("podcast culture"), Query("podcast histoire"), Query("podcast science"), Query("podcast cinema"), Query("podcast sport"), Query("podcast humour"),
        ),
    )

    private fun cat(id: String, rank: Int, title: Int, chip: Int) =
        YouTubeCatalog.Category(id, "podcasts", rank, title, chip, emptyList(), horizontal = false)

    private val _rows = MutableStateFlow<Map<String, List<YouTubeCatalog.Row>>>(emptyMap())
    val rows: StateFlow<Map<String, List<YouTubeCatalog.Row>>> = _rows.asStateFlow()

    private var started = false

    fun start(context: Context) {
        if (started) return
        started = true
        val file = File(context.filesDir, "podcasts_fr.json")
        File(context.filesDir, "podcasts.json").delete() // ancienne sélection
        XApp.scope.launch {
            read(file)?.let { publish(it) }
            if (!file.isFile || System.currentTimeMillis() - file.lastModified() > REFRESH_MS) refresh(file)
        }
    }

    private fun publish(list: List<YouTubeCatalog.Row>) {
        _rows.value = mapOf("podcasts" to list.sortedBy { it.category.rank })
    }

    private suspend fun refresh(file: File) = coroutineScope {
        val fetched = groups.map { (cat, queries) ->
            async {
                val items = queries.map { q -> async { Podcasts.search(q.term, q.country, 20) } }.awaitAll()
                // Une émission de chaque requête à tour de rôle : la rangée reste variée.
                val mixed = ArrayList<XItem>()
                val max = items.maxOfOrNull { it.size } ?: 0
                for (i in 0 until max) for (l in items) l.getOrNull(i)?.let { mixed += it }
                YouTubeCatalog.Row(cat, mixed.distinctBy { it.url }.take(40))
            }
        }.awaitAll().filter { it.items.size >= 3 }
        if (fetched.isNotEmpty()) {
            publish(fetched)
            runCatching {
                file.writeText(JSONArray().apply {
                    fetched.forEach { r ->
                        put(JSONObject().put("c", r.category.id).put("i", JSONArray().apply { r.items.forEach { put(it.toJson()) } }))
                    }
                }.toString())
            }
        }
        Log.i(TAG, "${fetched.size} rangées, ${fetched.sumOf { it.items.size }} émissions")
    }

    private fun read(file: File): List<YouTubeCatalog.Row>? = runCatching {
        if (!file.isFile) return null
        val arr = JSONArray(file.readText())
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val cat = groups.firstOrNull { it.first.id == o.getString("c") }?.first ?: return@mapNotNull null
            val items = o.getJSONArray("i")
            YouTubeCatalog.Row(cat, (0 until items.length()).map { XItem.fromJson(items.getJSONObject(it)) })
        }
    }.getOrNull()
}
