package com.missax.core.plugins

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import android.util.Log
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.plugins.BasePlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.missax.XApp
import com.missax.core.Content
import dalvik.system.PathClassLoader
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.security.MessageDigest

/**
 * Chargement des extensions (.cs3) de extensions/config.json.
 *
 * 1. Au lancement, les extensions déjà téléchargées sont chargées tout de suite.
 * 2. En arrière-plan, la configuration est mise à jour (toutes les 15 min) : nouvelles
 *    extensions et nouvelles versions téléchargées et chargées, extensions retirées effacées.
 */
object Extensions {
    private const val TAG = "MissaXExt"
    private const val SYNC_EVERY_MS = 15L * 60 * 1000

    data class State(
        val providers: List<MainAPI> = emptyList(),
        val loading: Boolean = true,
        val message: String? = null,
        /** Incrémenté à chaque changement : l'accueil se recharge. */
        val generation: Int = 0,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    @Volatile
    var currentlyLoading: String? = null
        private set

    /** Univers de chaque extension chargée (par chemin du fichier .cs3). */
    private val universesByFile = HashMap<String, Set<String>>()
    private val loaded = HashMap<String, BasePlugin>()
    private val mutex = Mutex()
    private var job: Job? = null

    private lateinit var appContext: Context

    private fun folder() = File(appContext.filesDir, "extensions")
    private fun versionsFile() = File(folder(), "versions.json")

    fun universesOf(api: MainAPI): Set<String> =
        api.sourcePlugin?.let { file -> universeOverrides()[file] ?: synchronized(universesByFile) { universesByFile[file] } }.orEmpty()

    // ------------------------------------------------------------------ Réglages (code administrateur)

    /** Dernière configuration appliquée (pour l'export). */
    @Volatile
    private var lastConfig: List<ExtensionEntry> = emptyList()
    private val entryByFile = HashMap<String, ExtensionEntry>()

    /** « Ne plus synchroniser les extensions sur cet appareil » (appareil du responsable). */
    var syncDisabled: Boolean
        get() = com.missax.core.Prefs.getBoolean("ext_sync_disabled")
        set(v) = com.missax.core.Prefs.putBoolean("ext_sync_disabled", v)

    private fun universeOverrides(): Map<String, Set<String>> =
        com.missax.core.Prefs.getString("ext_universes")?.let { raw ->
            runCatching {
                val o = org.json.JSONObject(raw)
                o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }
            }.getOrNull()
        }.orEmpty()

    fun setUniverses(file: String, universes: Set<String>) {
        val all = universeOverrides().toMutableMap()
        all[file] = universes
        com.missax.core.Prefs.putString("ext_universes", org.json.JSONObject(all.mapValues { org.json.JSONArray(it.value.toList()) }).toString())
        publish()
    }

    private fun priorities(): Set<String> =
        com.missax.core.Prefs.getString("ext_priority")?.split('|')?.filter { it.isNotBlank() }?.toSet().orEmpty()

    fun isPriority(file: String) = file in priorities()

    fun setPriority(file: String, on: Boolean) {
        val p = if (on) priorities() + file else priorities() - file
        com.missax.core.Prefs.putString("ext_priority", p.joinToString("|"))
        publish()
    }

    data class Info(
        val file: String,
        val name: String,
        val version: Int,
        val sources: List<String>,
        val universes: Set<String>,
        val priority: Boolean,
        val openSettings: ((Context) -> Unit)?,
    )

    /** Extensions chargées, pour l'écran de réglages. */
    fun list(): List<Info> {
        val providers = _state.value.providers
        val versions = readVersions()
        return synchronized(loaded) { loaded.toMap() }.map { (file, plugin) ->
            val entry = synchronized(entryByFile) { entryByFile[file] }
            Info(
                file = file,
                name = entry?.name ?: entry?.internalName ?: File(file).nameWithoutExtension,
                version = versions[file] ?: 0,
                sources = providers.filter { it.sourcePlugin == file }.map { it.name },
                universes = universeOverrides()[file] ?: synchronized(universesByFile) { universesByFile[file] }.orEmpty(),
                priority = isPriority(file),
                openSettings = (plugin as? Plugin)?.openSettings,
            )
        }.sortedWith(compareByDescending<Info> { it.priority }.thenBy { it.name.lowercase() })
    }

    /** Mettre à jour maintenant (bouton des réglages). */
    fun syncNow() {
        XApp.scope.launch {
            publish(loading = true)
            runCatching { sync(force = true) }.onFailure { Log.e(TAG, "Synchronisation", it) }
            publish(loading = false)
        }
    }

    /** Configuration de cet appareil, au format de extensions/config.json (univers modifiés compris). */
    fun exportJson(): String {
        val over = universeOverrides()
        val arr = org.json.JSONArray()
        lastConfig.forEach { e ->
            val file = fileFor(e).absolutePath
            arr.put(
                org.json.JSONObject().put("depot", e.repositoryUrl).put("extension", e.internalName)
                    .apply { e.name?.let { put("nom", it) } }
                    .put("univers", org.json.JSONArray((over[file] ?: e.universes).toList()))
            )
        }
        return org.json.JSONObject().put("extensions", arr).toString(2)
    }

    fun start(context: Context) {
        if (job != null) return
        appContext = context.applicationContext
        // Une extension demande à recharger l'accueil (après un changement de réglage).
        MainActivity.reloadHomeEvent += { publish() }
        job = XApp.scope.launch {
            val config = Content.cached(appContext, ExtensionConfig.PATH)?.let { ExtensionConfig.parse(it) }.orEmpty()
            val t0 = System.currentTimeMillis()
            mutex.withLock { loadLocal(config) }
            Log.i(TAG, "Extensions locales : ${loaded.size} en ${System.currentTimeMillis() - t0} ms")
            publish(loading = true)
            while (true) {
                runCatching { sync() }.onFailure { Log.e(TAG, "Synchronisation", it) }
                publish(loading = false)
                delay(SYNC_EVERY_MS)
            }
        }
    }

    private fun publish(loading: Boolean = _state.value.loading, message: String? = null) {
        val prio = priorities()
        // Extensions prioritaires d'abord : récoltées et cherchées en premier.
        val providers = APIHolder.allProviders.withLock { APIHolder.allProviders.toList() }
            .sortedByDescending { it.sourcePlugin in prio }
        _state.value = State(providers, loading, message, _state.value.generation + 1)
    }

    private fun fileFor(entry: ExtensionEntry): File {
        fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9._-]"), "_").take(40) + "." + s.hashCode()
        return File(folder(), safe(entry.repositoryUrl) + "/" + safe(entry.internalName) + ".cs3")
    }

    private fun readVersions(): MutableMap<String, Int> =
        versionsFile().takeIf { it.isFile }?.let { tryParseJson<HashMap<String, Int>>(it.readText()) }
            ?: HashMap()

    private suspend fun loadLocal(config: List<ExtensionEntry>) = coroutineScope {
        config.map { entry -> entry to fileFor(entry) }
            .filter { (_, file) -> file.isFile }
            .forEach { (entry, file) -> load(file, entry) }
    }

    private suspend fun sync(force: Boolean = false) {
        if (syncDisabled && !force) {
            lastConfig = Content.cached(appContext, ExtensionConfig.PATH)?.let { ExtensionConfig.parse(it) }.orEmpty()
            return
        }
        val text = Content.download(appContext, ExtensionConfig.PATH) { ExtensionConfig.parse(it) != null }
            ?: Content.cached(appContext, ExtensionConfig.PATH)
        val config = text?.let { ExtensionConfig.parse(it) } ?: return
        lastConfig = config
        val versions = readVersions()
        var changed = false

        coroutineScope {
            config.groupBy { it.repositoryUrl }.map { (repoUrl, entries) ->
                async {
                    val available = Repositories.plugins(repoUrl)
                    for (entry in entries) {
                        val plugin = available.firstOrNull { it.internalName.equals(entry.internalName, true) }
                            ?: available.firstOrNull { it.name.equals(entry.internalName, true) }
                        if (plugin == null) {
                            Log.w(TAG, "Introuvable dans $repoUrl : ${entry.internalName}")
                            continue
                        }
                        if (plugin.status == 0) continue // désactivée par son auteur
                        val file = fileFor(entry)
                        val key = file.absolutePath
                        val upToDate = file.isFile && versions[key] == plugin.version
                        if (upToDate) {
                            if (!mutex.withLock { loaded.containsKey(key) }) {
                                mutex.withLock { load(file, entry) }
                                changed = true
                            }
                            continue
                        }
                        if (download(plugin, file)) {
                            synchronized(versions) { versions[key] = plugin.version }
                            mutex.withLock {
                                unload(key)
                                load(file, entry)
                            }
                            changed = true
                        }
                    }
                }
            }.awaitAll()
        }

        // Extensions retirées de la configuration : fichiers effacés (déchargées au prochain lancement).
        val wanted = config.map { fileFor(it).absolutePath }.toSet()
        folder().walkTopDown().filter { it.isFile && it.extension == "cs3" && it.absolutePath !in wanted }
            .forEach {
                Log.i(TAG, "Retirée : ${it.name}")
                mutex.withLock { unload(it.absolutePath) }
                it.setWritable(true)
                it.delete()
                changed = true
            }

        versionsFile().parentFile?.mkdirs()
        versionsFile().writeText(versions.toJson())
        if (changed) MainActivity.afterPluginsLoadedEvent.invoke(true)
    }

    private suspend fun download(plugin: SitePlugin, file: File): Boolean = runCatching {
        val res = app.get(plugin.url, timeout = 60L)
        if (!res.isSuccessful) return false
        val bytes = res.body.bytes()
        // Empreinte SHA-256 (« sha256-<hex> » ou 64 caractères hexadécimaux) ; autres formats ignorés.
        plugin.fileHash?.trim()?.lowercase()?.removePrefix("sha256-")
            ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }?.let { expected ->
            val actual = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
            if (!actual.equals(expected, true)) {
                Log.w(TAG, "Empreinte différente pour ${plugin.internalName}, fichier ignoré")
                return false
            }
        }
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".part")
        tmp.writeBytes(bytes)
        if (file.exists()) { file.setWritable(true); file.delete() }
        tmp.renameTo(file)
    }.onFailure { Log.w(TAG, "Téléchargement ${plugin.url} : $it") }.getOrDefault(false)

    /** Charge un fichier .cs3 : ses sources (MainAPI) rejoignent APIHolder.allProviders. */
    private fun load(file: File, entry: ExtensionEntry): Boolean {
        val path = file.absolutePath
        if (loaded.containsKey(path)) return true
        currentlyLoading = file.nameWithoutExtension
        return try {
            // Android 14+ refuse de charger un fichier de code modifiable.
            file.setReadOnly()
            val loader = PathClassLoader(path, appContext.classLoader)
            val manifest = loader.getResourceAsStream("manifest.json")?.use { stream ->
                parseJson<BasePlugin.Manifest>(stream.bufferedReader().readText())
            } ?: run {
                Log.e(TAG, "Pas de manifest.json : ${file.name}")
                return false
            }
            val instance = loader.loadClass(manifest.pluginClassName)
                .getDeclaredConstructor().newInstance() as BasePlugin
            instance.filename = path
            if (manifest.requiresResources && instance is Plugin) {
                val assets = AssetManager::class.java.getDeclaredConstructor().newInstance()
                AssetManager::class.java.getMethod("addAssetPath", String::class.java).invoke(assets, path)
                @Suppress("DEPRECATION")
                instance.resources = Resources(assets, appContext.resources.displayMetrics, appContext.resources.configuration)
            }
            synchronized(universesByFile) { universesByFile[path] = entry.universes }
            synchronized(entryByFile) { entryByFile[path] = entry }
            loaded[path] = instance
            // Certaines extensions (LIVETVProvider...) attendent l'activité, comme dans l'appli actuelle.
            if (instance is Plugin) instance.load(CommonActivity.activity ?: appContext) else instance.load()
            Log.i(TAG, "Chargée : ${entry.name ?: entry.internalName} (${manifest.version})")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Échec du chargement de ${file.name}", t)
            false
        } finally {
            currentlyLoading = null
        }
    }

    private fun unload(path: String) {
        val plugin = loaded.remove(path) ?: return
        runCatching { plugin.beforeUnload() }
        APIHolder.allProviders.withLock {
            APIHolder.allProviders.filter { it.sourcePlugin == path }.forEach {
                APIHolder.allProviders.remove(it)
                APIHolder.removePluginMapping(it)
            }
        }
    }
}
