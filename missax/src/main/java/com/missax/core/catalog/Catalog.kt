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
import kotlinx.coroutines.delay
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
    private const val RESUME_AFTER_MS = 20_000L
    private const val REFRESH_AFTER_MS = 30L * 60 * 1000

    data class State(
        val rows: List<XRow> = emptyList(),
        val refreshing: Boolean = false,
        /** Heure de la dernière récolte terminée (0 = jamais). */
        val updatedAt: Long = 0L,
        /** Faux tant que le catalogue gardé sur le disque n'a pas été relu (démarrage). */
        val loaded: Boolean = true,
    )

    private val _state = MutableStateFlow(State(loaded = false))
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
                // Box : cache récent gardé (une récolte par lots dure plusieurs minutes).
                if (Extensions.batchMode) lastAt = file.lastModified()
            }
            if (!_state.value.loaded) _state.value = _state.value.copy(loaded = true)
            // Une récolte en cours n'est remplacée que si la liste des sources a changé.
            Extensions.state.debounce(1500).collect { ext ->
                if (Extensions.batchMode) {
                    // Box : récolte par lots, une fois la synchronisation finie, puis toutes les 30 min.
                    val stale = System.currentTimeMillis() - lastAt > REFRESH_AFTER_MS
                    if (!ext.loading && stale && !playing && harvestJob?.isActive != true) {
                        harvestJob = XApp.scope.launch { harvest(emptyList()) }
                    }
                    return@collect
                }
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

    @Volatile private var playing = false
    @Volatile private var interrupted = false
    private var resumeJob: Job? = null

    /**
     * Box : pendant une lecture, la récolte par lots est arrêtée (elle charge 6 extensions à la
     * fois : la box tuerait l'appli). Une récolte interrompue reprend 20 s après la fin de la lecture.
     */
    fun pauseForPlayback(on: Boolean) {
        if (!Extensions.batchMode) return
        playing = on
        if (on && harvestJob?.isActive == true) {
            harvestJob?.cancel()
            lastAt = 0L // récolte interrompue : à refaire après la lecture
            interrupted = true
        }
        resumeJob?.cancel()
        if (!on && interrupted) resumeJob = XApp.scope.launch {
            delay(RESUME_AFTER_MS)
            if (!playing) { interrupted = false; refresh() }
        }
    }

    /** Relance la récolte (bouton « Actualiser »). */
    fun refresh() {
        if (Extensions.batchMode) {
            if (!playing && harvestJob?.isActive != true) harvestJob = XApp.scope.launch { harvest(emptyList()) }
            return
        }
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
        val before = _state.value.rows
        val progressive = before.isEmpty()
        _state.value = _state.value.copy(refreshing = true)
        // Toutes les sections de toutes les sources en parallèle (au plus PARALLEL à la fois) :
        // une source lente ne retarde plus les autres.
        // Box 1 Go : 4 à la fois (chaque page analysée par une extension pèse plusieurs Mo).
        val semaphore = Semaphore(if (com.missax.core.Prefs.tinyDevice) 2 else if (com.missax.core.Prefs.lightDevice) 4 else PARALLEL)
        val collected = ArrayList<XRow>()
        suspend fun harvestOf(apis: List<MainAPI>) = coroutineScope {
            apis.flatMap { api -> api.mainPage.take(SECTIONS_PER_SOURCE).map { api to it } }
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
        // Box 2 Go : quelques extensions à la fois, déchargées après leur récolte.
        val asked = java.util.Collections.synchronizedSet(HashSet<String>())
        var complete = !Extensions.batchMode
        // Récolte incomplète (mémoire basse, lecture) : le reçu remplace l'ancien, source par
        // source ; les sources pas encore interrogées gardent leurs rangées précédentes.
        fun merged() = synchronized(collected) { collected.toList() }.let { new ->
            if (complete) arrange(new)
            else { val got = new.mapTo(HashSet()) { it.source }; arrange(new + before.filter { it.source !in got && Extensions.hasSource(it.source) }) }
        }
        try {
            if (Extensions.batchMode) complete = Extensions.forEachBatch(background = true) {
                harvestOf(it.filter { a -> a.hasMainPage })
                it.forEach { a -> asked += a.name }
            } else harvestOf(providers)
        } catch (e: kotlinx.coroutines.CancellationException) {
            // Sans ça, chaque lecture faisait perdre toute la récolte en cours.
            if (Extensions.batchMode && asked.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                val rows = merged()
                if (rows.isNotEmpty()) { _state.value = State(rows, updatedAt = System.currentTimeMillis()); writeCache(rows) }
                Log.i(TAG, "Récolte interrompue, gardée : ${rows.size} rangées, ${asked.size} sources")
            }
            throw e
        }
        val rows = merged()
        if (rows.isNotEmpty()) {
            _state.value = State(rows, refreshing = false, updatedAt = System.currentTimeMillis())
            writeCache(rows)
        } else {
            _state.value = _state.value.copy(refreshing = false)
        }
        // Rien reçu (réseau en panne) : nouvel essai à la prochaine synchronisation, sans attendre 30 min.
        lastAt = if (rows.isEmpty()) 0L else System.currentTimeMillis()
        Log.i(TAG, "Récolte : ${rows.size} rangées, ${if (Extensions.batchMode) asked.size else providers.size} sources${if (complete) "" else " (partielle)"}")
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
        // Une rangée par ligne : lue au fur et à mesure (9 Mo d'un bloc pesaient ~60 Mo en mémoire).
        val lines = file.bufferedReader().use { r ->
            if (r.readLine() != "[") null
            else r.lineSequence().filter { it.startsWith("{") }.map { XRow.fromJson(org.json.JSONObject(it.removeSuffix(","))) }.toList()
        }
        if (lines != null) return lines
        val arr = JSONArray(file.readText())
        (0 until arr.length()).map { XRow.fromJson(arr.getJSONObject(it)) }
    }.onFailure { Log.w(TAG, "Cache illisible", it) }.getOrNull()

    private fun writeCache(rows: List<XRow>) = runCatching {
        val tmp = File(file.parentFile, file.name + ".part")
        tmp.bufferedWriter().use { w ->
            w.write("[\n")
            rows.forEachIndexed { i, r -> if (i > 0) w.write(",\n"); w.write(r.toJson().toString()) }
            w.write("\n]")
        }
        if (!tmp.renameTo(file)) { tmp.copyTo(file, true); tmp.delete() }
    }
}
