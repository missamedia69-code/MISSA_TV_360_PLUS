package com.missax.core.catalog

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageData
import com.lagradost.cloudstream3.MainPageRequest
import com.missax.XApp
import com.missax.core.plugins.Extensions
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.File

/**
 * « Récolte » des pages d'accueil de toutes les extensions, dédoublonnée et classée par univers.
 *
 * Démarrage instantané : la dernière récolte est relue depuis le disque, puis remplacée en
 * arrière-plan dès que la nouvelle est prête (rangée par rangée).
 */
object Catalog {
    private const val TAG = "MissaXCatalog"
    private const val PARALLEL = 12
    private const val SECTIONS_PER_SOURCE = 8
    private const val TIMEOUT_MS = 15_000L
    private const val REFRESH_AFTER_MS = 30L * 60 * 1000

    data class State(
        val rows: List<XRow> = emptyList(),
        val refreshing: Boolean = false,
        /** Heure de la dernière récolte terminée (0 = jamais). */
        val updatedAt: Long = 0L,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private lateinit var file: File
    private var job: Job? = null
    private var harvestJob: Job? = null
    private var lastKey: String? = null
    private var lastAt = 0L

    @OptIn(kotlinx.coroutines.FlowPreview::class)
    fun start(context: Context) {
        if (job != null) return
        file = File(context.filesDir, "catalogue.json")
        job = XApp.scope.launch {
            val t0 = System.currentTimeMillis()
            readCache()?.let {
                _state.value = State(it, updatedAt = file.lastModified())
                Log.i(TAG, "Cache : ${it.size} rangées en ${System.currentTimeMillis() - t0} ms")
            }
            // Une récolte en cours n'est remplacée que si la liste des sources a changé.
            Extensions.state.debounce(1500).collect { ext ->
                val usable = ext.providers.filter { it.hasMainPage }
                if (usable.isEmpty()) return@collect
                val key = usable.map { it.name }.sorted().joinToString()
                val stale = System.currentTimeMillis() - lastAt > REFRESH_AFTER_MS
                if (key != lastKey || (stale && harvestJob?.isActive != true)) {
                    lastKey = key
                    harvestJob?.cancel()
                    harvestJob = XApp.scope.launch { harvest(usable) }
                }
            }
        }
    }

    /** Relance la récolte (bouton « Actualiser »). */
    fun refresh() {
        val usable = Extensions.state.value.providers.filter { it.hasMainPage }
        if (usable.isEmpty() || harvestJob?.isActive == true) return
        harvestJob = XApp.scope.launch { harvest(usable) }
    }

    private suspend fun harvest(providers: List<MainAPI>) = try {
        harvestRows(providers)
    } finally {
        if (_state.value.refreshing) _state.value = _state.value.copy(refreshing = false)
    }

    private suspend fun harvestRows(providers: List<MainAPI>) {
        // Affichage progressif seulement quand il n'y a rien à montrer : sinon le cache reste à
        // l'écran jusqu'à la fin (des rangées partielles le videraient sous le focus, et chaque
        // envoi reclasse tous les univers pendant toute la récolte).
        val progressive = _state.value.rows.isEmpty()
        _state.value = _state.value.copy(refreshing = true)
        // Toutes les sections de toutes les sources en parallèle (au plus PARALLEL à la fois) :
        // une source lente ne retarde plus les autres.
        // Box 1 Go : 4 à la fois (chaque page analysée par une extension pèse plusieurs Mo).
        val semaphore = Semaphore(if (com.missax.core.Prefs.lightDevice) 4 else PARALLEL)
        val collected = ArrayList<XRow>()
        coroutineScope {
            providers.flatMap { api -> api.mainPage.take(SECTIONS_PER_SOURCE).map { api to it } }
                .map { (api, section) ->
                    async {
                        val rows = semaphore.withPermit { rowsOf(api, section) }
                        if (rows.isNotEmpty()) synchronized(collected) {
                            collected += rows
                            // Affichage progressif : toutes les 4 rangées reçues.
                            if (progressive && (_state.value.rows.isEmpty() || collected.size % 4 == 0)) {
                                _state.value = _state.value.copy(rows = arrange(collected.toList()), refreshing = true)
                            }
                        }
                    }
                }.awaitAll()
        }
        val rows = arrange(collected)
        if (rows.isNotEmpty()) {
            _state.value = State(rows, refreshing = false, updatedAt = System.currentTimeMillis())
            writeCache(rows)
        } else {
            _state.value = _state.value.copy(refreshing = false)
        }
        lastAt = System.currentTimeMillis()
        Log.i(TAG, "Récolte : ${rows.size} rangées, ${providers.size} sources")
    }

    private suspend fun rowsOf(api: MainAPI, section: MainPageData): List<XRow> {
        val page = withTimeoutOrNull(TIMEOUT_MS) {
            runCatching {
                api.getMainPage(1, MainPageRequest(section.name, section.data, section.horizontalImages))
            }.onFailure { Log.w(TAG, "${api.name} / ${section.name} : $it") }.getOrNull()
        } ?: return emptyList()
        return page.items.mapNotNull { list ->
            val items = list.list.map { XItem.from(it) }.filter { it.name.isNotBlank() }
            if (items.isEmpty()) return@mapNotNull null
            XRow(
                list.name.ifBlank { section.name.ifBlank { api.name } }, api.name, list.isHorizontalImages, items,
                types = api.supportedTypes, universes = Extensions.universesOf(api),
            )
        }
    }

    /** Les sources alternent (une rangée de chaque, à tour de rôle). Le dédoublonnage est fait par univers. */
    private fun arrange(rows: List<XRow>): List<XRow> {
        val bySource = rows.groupBy { it.source }.values.map { ArrayDeque(it) }
        val ordered = ArrayList<XRow>()
        while (bySource.any { it.isNotEmpty() }) {
            bySource.forEach { q -> q.removeFirstOrNull()?.let { ordered += it } }
        }
        return ordered
    }

    private fun readCache(): List<XRow>? = runCatching<List<XRow>?> {
        if (!file.isFile) return null
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { XRow.fromJson(arr.getJSONObject(it)) }
    }.onFailure { Log.w(TAG, "Cache illisible", it) }.getOrNull()

    private fun writeCache(rows: List<XRow>) = runCatching {
        val tmp = File(file.parentFile, file.name + ".part")
        tmp.writeText(JSONArray().apply { rows.forEach { put(it.toJson()) } }.toString())
        if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
    }
}
