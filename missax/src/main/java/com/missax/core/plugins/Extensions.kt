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

    // ------------------------------------------------------------------ Appareil léger : lecture

    /** Nom de source -> fichier .cs3, pour recharger une extension déchargée à la demande. */
    private val fileByApi = HashMap<String, String>()

    /** Box : extension d'une source rechargée à la demande (fiche, lecture). */
    fun loadForApi(apiName: String): MainAPI? {
        if (!batchMode) return null
        val path = synchronized(fileByApi) { fileByApi[apiName] } ?: return null
        val entry = config.firstOrNull { fileFor(it).absolutePath == path } ?: return null
        kotlinx.coroutines.runBlocking {
            mutex.withLock {
                load(File(path), entry)
                // Box : au plus 3 extensions gardées à la demande (fiche, lecture, épisode suivant).
                synchronized(onDemand) {
                    onDemand.remove(path); onDemand.add(path)
                    while (onDemand.size > 3) unload(onDemand.removeAt(0))
                }
            }
        }
        return APIHolder.getApiFromNameNull(apiName)
    }

    // ------------------------------------------------------------------ Appareil léger : par lots

    /** Box 2 Go : jamais toutes les extensions en mémoire ; récolte et recherche par lots. */
    val batchMode: Boolean get() = com.missax.core.Prefs.lightDevice

    private val onDemand = ArrayList<String>()
    private val batchLock = kotlinx.coroutines.sync.Mutex()
    private const val BATCH_BYTES = 4L * 1024 * 1024

    /** Nombre d'extensions installées (fichiers présents et activées). */
    fun installedCount(): Int = config.count { e -> fileFor(e).let { it.isFile && isEnabled(it.absolutePath) } }

    /**
     * Charge les extensions [size] par [size], passe leurs sources à [block], puis les décharge
     * (sauf celles déjà chargées avant : lecture, fiche). Mémoire bornée à un lot.
     */
    suspend fun forEachBatch(
        size: Int = 3, background: Boolean = false, prefer: Set<String> = emptySet(),
        block: suspend (List<MainAPI>) -> Unit,
    ): Boolean {
        if (!background) foreground.incrementAndGet()
        return try { batches(size, background, prefer, block) } finally { if (!background) foreground.decrementAndGet() }
    }

    /** Recherches en cours : la récolte (en arrière-plan) leur laisse la place. */
    private val foreground = java.util.concurrent.atomic.AtomicInteger()

    private suspend fun batches(size: Int, background: Boolean, prefer: Set<String>, block: suspend (List<MainAPI>) -> Unit): Boolean {
        // Sources préférées (ex. celles qui ont déjà répondu à une recherche) en premier.
        val first = synchronized(fileByApi) { prefer.mapNotNull { fileByApi[it] }.toSet() }
        var files = config.map { it to fileFor(it) }.filter { (_, f) -> f.isFile && isEnabled(f.absolutePath) }
            .sortedBy { (_, f) -> if (f.absolutePath in first) 0 else 1 }
        // Récolte arrêtée la dernière fois (mémoire, lecture) : elle reprend à cette extension.
        if (background) com.missax.core.Prefs.getString(RESUME_FROM)?.let { name ->
            val i = files.indexOfFirst { it.second.name == name }
            if (i > 0) files = files.drop(i) + files.take(i)
        }
        // Récolte et recherche se relaient lot par lot : jamais deux lots en mémoire à la fois.
        // Lots bornés en nombre et en taille : 6 grosses extensions (jeux GBA, 4 à 8 Mo) font tuer l'appli.
        val chunks = ArrayList<List<Pair<ExtensionEntry, File>>>()
        var cur = ArrayList<Pair<ExtensionEntry, File>>(); var bytes = 0L
        for (pf in files) {
            val len = pf.second.length()
            if (cur.isNotEmpty() && (cur.size >= size || bytes + len > BATCH_BYTES)) { chunks += cur; cur = ArrayList(); bytes = 0 }
            cur += pf; bytes += len
        }
        if (cur.isNotEmpty()) chunks += cur
        for (chunk in chunks) {
            if (background) {
                while (foreground.get() > 0) delay(500)
                com.missax.core.Prefs.putString(RESUME_FROM, chunk.first().second.name)
                if (!enoughMemory()) {
                    Log.i(TAG, "Récolte arrêtée avant ${chunk.first().second.name} : mémoire basse")
                    return false
                }
            }
            batchLock.withLock {
            checkGhosts()
            val fresh = ArrayList<String>()
            try {
                mutex.withLock {
                    for ((entry, file) in chunk) {
                        val path = file.absolutePath
                        if (!loaded.containsKey(path) && load(file, entry)) fresh += path
                    }
                }
                val paths = chunk.map { it.second.absolutePath }.toSet()
                val apis = APIHolder.allProviders.withLock { APIHolder.allProviders.filter { it.sourcePlugin in paths } }
                rememberApis(apis)
                block(apis)
            } finally {
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    mutex.withLock {
                        fresh.forEach { path ->
                            if (File(path).name in sticky || synchronized(onDemand) { path in onDemand }) return@forEach
                            loaded[path]?.javaClass?.classLoader?.let { synchronized(ghosts) { ghosts[path] = java.lang.ref.WeakReference(it) to 0 } }
                            unload(path)
                        }
                    }
                    releaseCaches()
                }
            }
        }
        }
        if (background) com.missax.core.Prefs.putString(RESUME_FROM, null)
        System.gc()
        return true
    }

    /** Faux si l'extension de cette source a été retirée de la configuration en ligne (ou désactivée). */
    fun hasSource(apiName: String): Boolean {
        val path = synchronized(fileByApi) { fileByApi[apiName] } ?: return false
        return config.any { fileFor(it).absolutePath == path } && isEnabled(path) && File(path).isFile
    }

    private const val RESUME_FROM = "harvest_resume_from"
    private const val MIN_FREE_MB = 60L

    /**
     * Assez de mémoire pour le lot suivant ? Mesuré le 11/12 sur une TV de 437 Mo : la récolte
     * complète la faisait descendre à 20 Mo libres, toute la TV ramait. Les extensions gardées
     * chargées sont d'abord rendues, et on laisse 10 s au système.
     */
    private suspend fun enoughMemory(): Boolean {
        val am = appContext.getSystemService(android.app.ActivityManager::class.java) ?: return true
        fun low() = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            .let { it.lowMemory || it.availMem < MIN_FREE_MB * 1024 * 1024 }
        if (!low()) return true
        mutex.withLock { loaded.keys.toList().filter { synchronized(onDemand) { it !in onDemand } }.forEach { unload(it) } }
        releaseCaches()
        System.gc(); System.runFinalization()
        repeat(5) { delay(2_000); if (!low()) return true }
        return false
    }

    /**
     * Extensions qui fuient (récepteurs, threads, clients HTTP enregistrés dans le système) : une
     * fois déchargées, leur code reste en mémoire. Les recharger à chaque lot ferait fuir une
     * copie de plus à chaque fois (box tuée au bout de quelques minutes). Elles sont repérées
     * (chargeur de classes encore vivant 3 lots après le déchargement) puis gardées chargées.
     */
    private val sticky: MutableSet<String> = java.util.Collections.synchronizedSet(
        com.missax.core.Prefs.getString(STICKY)?.split('\n')?.filter { it.isNotBlank() }?.toHashSet() ?: HashSet())
    private const val MAX_STICKY = 15
    /** Nouveau nom : l'ancienne liste accusait des extensions retenues en fait par l'appli. */
    private const val STICKY = "ext_sticky_2"
    private val ghosts = HashMap<String, Pair<java.lang.ref.WeakReference<ClassLoader>, Int>>()

    private fun checkGhosts() {
        if (synchronized(ghosts) { ghosts.isEmpty() }) return
        System.gc(); System.runFinalization()
        val leaked = ArrayList<String>()
        synchronized(ghosts) {
            val it = ghosts.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                val (ref, n) = e.value
                when {
                    ref.get() == null -> it.remove()
                    n >= 3 -> { leaked += e.key; it.remove() }
                    else -> e.setValue(ref to n + 1)
                }
            }
        }
        if (leaked.isNotEmpty()) {
            // Plafond : au-delà, garder tout chargé coûterait plus que les fuites (mémoire au repos).
            leaked.forEach { if (sticky.size < MAX_STICKY) sticky += File(it).name }
            com.missax.core.Prefs.putString(STICKY, synchronized(sticky) { sticky.joinToString("\n") })
            Log.i(TAG, "Extensions qui fuient, gardées chargées : ${leaked.joinToString { File(it).name }}")
        }
    }

    /**
     * Caches globaux qui retiennent les classes des extensions déchargées (vidage du tas : 130 types
     * Jackson, 19 modules kotlin-reflect) : sans ça, une extension déchargée n'est jamais libérée.
     */
    @Suppress("DEPRECATION_ERROR", "DEPRECATION") // DataStore.mapper : seul moyen de vider son cache
    private fun releaseCaches() {
        releaseMapper(com.lagradost.cloudstream3.mapper)
        releaseMapper(com.lagradost.cloudstream3.utils.DataStore.mapper) // celui de parseJson / getKey
        for ((cls, fn) in listOf("kotlin.reflect.jvm.internal.CachesKt" to "clearCaches", // kotlin-reflect 2.x
            "kotlin.reflect.jvm.internal.ModuleByClassLoaderKt" to "clearModuleByClassLoaderCache")) {
            runCatching { Class.forName(cls).getMethod(fn).invoke(null) }
                .onFailure { Log.w(TAG, "$fn : $it") }
        }
    }

    private fun releaseMapper(m: com.fasterxml.jackson.databind.ObjectMapper) {
        runCatching { m.typeFactory.clearCache() }
        runCatching { m.serializerProviderInstance.let { (it as com.fasterxml.jackson.databind.ser.DefaultSerializerProvider).flushCachedSerializers() } }
        runCatching { (m.serializerProvider as com.fasterxml.jackson.databind.ser.DefaultSerializerProvider).flushCachedSerializers() }
        runCatching {
            val f = com.fasterxml.jackson.databind.ObjectMapper::class.java.getDeclaredField("_rootDeserializers")
            f.isAccessible = true; (f.get(m) as MutableMap<*, *>).clear()
        }
        runCatching {
            val ctx = com.fasterxml.jackson.databind.ObjectMapper::class.java.getDeclaredField("_deserializationContext")
                .apply { isAccessible = true }.get(m)
            val cache = com.fasterxml.jackson.databind.DeserializationContext::class.java.getDeclaredField("_cache")
                .apply { isAccessible = true }.get(ctx) as com.fasterxml.jackson.databind.deser.DeserializerCache
            cache.flushCachedDeserializers()
        }
        // Module Kotlin de Jackson : son cache de réflexion retenait chaque classe lue par une extension
        // (vidage du tas du 11/12 : 79 extensions « déchargées » encore en mémoire, surtout par lui).
        runCatching {
            for (ai in m.deserializationConfig.annotationIntrospector.allIntrospectors()) {
                val cache = ai.javaClass.declaredFields.firstOrNull { it.type.simpleName == "ReflectionCache" }
                    ?.apply { isAccessible = true }?.get(ai) ?: continue
                cache.javaClass.declaredFields.filter { it.type == com.fasterxml.jackson.databind.util.LRUMap::class.java }
                    .forEach { it.isAccessible = true; (it.get(cache) as? com.fasterxml.jackson.databind.util.LRUMap<*, *>)?.clear() }
            }
        }.onFailure { Log.w(TAG, "Cache Kotlin de Jackson : $it") }
    }

    /** Nom de source -> fichier, gardé d'un lancement à l'autre (fiche ouverte depuis le cache). */
    private fun rememberApis(apis: List<MainAPI>) {
        var changed = false
        synchronized(fileByApi) {
            apis.forEach { p -> p.sourcePlugin?.let { if (fileByApi.put(p.name, it) != it) changed = true } }
            if (changed) com.missax.core.Prefs.putString("ext_api_index", org.json.JSONObject(fileByApi as Map<*, *>).toString())
        }
    }

    private fun restoreApiIndex() {
        val raw = com.missax.core.Prefs.getString("ext_api_index") ?: return
        runCatching {
            val o = org.json.JSONObject(raw)
            synchronized(fileByApi) { o.keys().forEach { fileByApi[it] = o.getString(it) } }
        }
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    /** Écran de chargement (section 20.1) : extensions prêtes / à préparer. */
    private val _progress = MutableStateFlow(0 to 0)
    val progress: StateFlow<Pair<Int, Int>> = _progress.asStateFlow()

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

    /**
     * Univers d'une source : réglage de la source (Auto = vide, Aucun = [NONE]), sinon celui de
     * l'extension entière. Vide = classement automatique.
     */
    fun universesOf(api: MainAPI): Set<String> {
        val file = api.sourcePlugin ?: return emptySet()
        sourceSetting(file, api.name)?.let { return it }
        return extensionUniverses(file)
    }

    fun extensionUniverses(file: String): Set<String> =
        universeOverrides()[file] ?: synchronized(universesByFile) { universesByFile[file] }.orEmpty()

    /** Univers impossible : la source n'apparaît dans aucun univers (« Aucun »). */
    const val NONE = "__aucun__"

    // ------------------------------------------------------------------ Réglages (code administrateur)

    /** Dernière configuration appliquée (pour l'export). */
    @Volatile
    private var lastConfig: List<ExtensionEntry> = emptyList()
    private val entryByFile = HashMap<String, ExtensionEntry>()

    /** « Ne plus synchroniser les extensions sur cet appareil » (appareil du responsable). */
    var syncDisabled: Boolean
        get() = com.missax.core.Prefs.getBoolean("ext_sync_disabled")
        set(v) = com.missax.core.Prefs.putBoolean("ext_sync_disabled", v)

    // ------------------------------------------------------------------ Configuration de l'appareil

    /** Configuration gérée sur cet appareil (synchronisation désactivée). */
    fun localConfig(): List<ExtensionEntry> =
        com.missax.core.Prefs.getString("ext_local_config")?.let { ExtensionConfig.parseList(it) }.orEmpty()

    private fun saveLocal(list: List<ExtensionEntry>) =
        com.missax.core.Prefs.putString("ext_local_config", ExtensionConfig.toJson(list))

    /** Configuration appliquée : celle de MISSA, ou celle de l'appareil si la synchronisation est coupée. */
    val config: List<ExtensionEntry> get() = if (syncDisabled) localConfig() else lastConfig

    /** Modifie la configuration appliquée (celle de MISSA en mémoire seulement : annulée à la prochaine synchronisation). */
    private fun mutate(change: (List<ExtensionEntry>) -> List<ExtensionEntry>) {
        if (syncDisabled) saveLocal(change(localConfig())) else lastConfig = change(lastConfig)
    }

    /** Synchroniser avec la configuration MISSA (désactivé : l'appareil garde sa configuration). */
    fun setSync(on: Boolean) {
        if (on == !syncDisabled) return
        if (!on) {
            saveLocal(lastConfig.map { e -> e.copy(universes = universeOverrides()[fileFor(e).absolutePath] ?: e.universes) })
            syncDisabled = true
            publish()
        } else {
            syncDisabled = false
            syncNow()
        }
    }

    /** « Revenir à la configuration MISSA » : réglages de l'appareil effacés, synchronisation réactivée. */
    fun revertToMissa() {
        listOf("ext_universes", "ext_source_universes", "ext_disabled", "ext_local_config").forEach { com.missax.core.Prefs.putString(it, null) }
        syncDisabled = false
        syncNow()
    }

    /** Applique une configuration importée sur cet appareil (synchronisation coupée). */
    fun import(list: List<ExtensionEntry>) {
        saveLocal(list)
        syncDisabled = true
        com.missax.core.Prefs.putString("ext_universes", null)
        syncNow()
    }

    /** Dernière vérification de la configuration MISSA (ms), 0 si jamais. */
    var lastCheck: Long
        get() = com.missax.core.Prefs.getString("ext_last_check")?.toLongOrNull() ?: 0L
        private set(v) = com.missax.core.Prefs.putString("ext_last_check", v.toString())

    /** Dépôts connus : ajoutés à la main, plus ceux des extensions de la configuration. */
    fun repositories(): List<String> =
        (com.missax.core.Prefs.getString("ext_repos")?.split('\n')?.filter { it.isNotBlank() }.orEmpty() + config.map { it.repositoryUrl }).distinct()

    fun addRepository(url: String) {
        val list = com.missax.core.Prefs.getString("ext_repos")?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        if (url !in list) com.missax.core.Prefs.putString("ext_repos", (list + url).joinToString("\n"))
        publish()
    }

    /** Retire le dépôt et désinstalle ses extensions. */
    suspend fun removeRepository(url: String) {
        config.filter { it.repositoryUrl == url }.forEach { uninstall(fileFor(it).absolutePath) }
        val list = com.missax.core.Prefs.getString("ext_repos")?.split('\n')?.filter { it.isNotBlank() && it != url }.orEmpty()
        com.missax.core.Prefs.putString("ext_repos", list.joinToString("\n"))
        publish()
    }

    fun pathOf(entry: ExtensionEntry): String = fileFor(entry).absolutePath

    private fun entryFor(path: String): ExtensionEntry? = config.firstOrNull { fileFor(it).absolutePath == path }

    /** Installe (ou réinstalle) [plugin] du dépôt [repoUrl], sans redémarrer l'appli. */
    suspend fun install(repoUrl: String, plugin: SitePlugin): Boolean {
        val entry = config.firstOrNull { it.repositoryUrl == repoUrl && it.internalName.equals(plugin.internalName, true) }
            ?: ExtensionEntry(repoUrl, plugin.internalName, plugin.name, emptySet())
        val file = fileFor(entry)
        if (!download(plugin, file)) return false
        val versions = readVersions()
        versions[file.absolutePath] = plugin.version
        writeVersions(versions)
        mutate { list -> list.filterNot { it.repositoryUrl == repoUrl && it.internalName.equals(entry.internalName, true) } + entry }
        mutex.withLock {
            unload(file.absolutePath)
            load(file, entry)
        }
        changed()
        return true
    }

    /** Désinstalle sans redémarrer : sources retirées tout de suite, fichier effacé. */
    suspend fun uninstall(path: String) {
        mutate { list -> list.filterNot { fileFor(it).absolutePath == path } }
        mutex.withLock { unload(path) }
        File(path).apply { setWritable(true); delete() }
        writeVersions(readVersions().apply { remove(path) })
        synchronized(errors) { errors.remove(path) }
        changed()
    }

    enum class UpdateResult { UPDATED, UP_TO_DATE, FAILED }

    /** Met à jour une extension si son dépôt publie une version plus récente. */
    suspend fun update(path: String, available: List<SitePlugin>? = null): UpdateResult {
        val entry = entryFor(path) ?: return UpdateResult.FAILED
        val plugin = (available ?: Repositories.plugins(entry.repositoryUrl)).firstOrNull { it.internalName.equals(entry.internalName, true) }
            ?: return UpdateResult.FAILED
        val current = readVersions()[path]
        if (File(path).isFile && current != null && current >= plugin.version) return UpdateResult.UP_TO_DATE
        return if (install(entry.repositoryUrl, plugin)) UpdateResult.UPDATED else UpdateResult.FAILED
    }

    /** Version installée d'une extension (0 si inconnue). */
    fun installedVersion(entry: ExtensionEntry): Int = readVersions()[fileFor(entry).absolutePath] ?: 0

    private fun disabled(): Set<String> =
        com.missax.core.Prefs.getString("ext_disabled")?.split('\n')?.filter { it.isNotBlank() }?.toSet().orEmpty()

    fun isEnabled(path: String) = path !in disabled()

    /** Active / désactive une extension sans redémarrer. */
    suspend fun setEnabled(path: String, on: Boolean) {
        val set = if (on) disabled() - path else disabled() + path
        com.missax.core.Prefs.putString("ext_disabled", set.joinToString("\n"))
        val entry = entryFor(path)
        mutex.withLock {
            if (!on) unload(path) else if (entry != null && File(path).isFile) load(File(path), entry)
        }
        changed()
    }

    /** Réglage d'univers d'une source : null = hérité de l'extension, vide = Auto, [NONE] = Aucun. */
    fun sourceSetting(file: String, source: String): Set<String>? =
        sourceOverrides()[file + "|" + source]

    fun setSourceSetting(file: String, source: String, value: Set<String>?) {
        val all = sourceOverrides().toMutableMap()
        if (value == null) all.remove(file + "|" + source) else all[file + "|" + source] = value
        com.missax.core.Prefs.putString("ext_source_universes", org.json.JSONObject(all.mapValues { org.json.JSONArray(it.value.toList()) }).toString())
        publish()
    }

    private fun sourceOverrides(): Map<String, Set<String>> =
        com.missax.core.Prefs.getString("ext_source_universes")?.let { raw ->
            runCatching {
                val o = org.json.JSONObject(raw)
                o.keys().asSequence().associateWith { k -> o.getJSONArray(k).let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } }
            }.getOrNull()
        }.orEmpty()

    /** Différences entre la configuration de l'appareil et celle de MISSA en ligne. */
    data class Diff(val added: List<String>, val removed: List<String>, val universes: List<String>)

    suspend fun compareWithOnline(): Diff? {
        val text = Content.download(appContext, ExtensionConfig.PATH) { ExtensionConfig.parse(it) != null } ?: return null
        val online = ExtensionConfig.parse(text) ?: return null
        fun key(e: ExtensionEntry) = e.repositoryUrl + "|" + e.internalName.lowercase()
        val mine = config.associateBy(::key)
        val theirs = online.associateBy(::key)
        val over = universeOverrides()
        fun label(e: ExtensionEntry) = e.name ?: e.internalName
        return Diff(
            added = mine.filterKeys { it !in theirs }.values.map(::label),
            removed = theirs.filterKeys { it !in mine }.values.map(::label),
            universes = mine.filterKeys { it in theirs }.values.filter { e ->
                (over[fileFor(e).absolutePath] ?: e.universes) != theirs.getValue(key(e)).universes
            }.map(::label),
        )
    }

    private val errors = HashMap<String, String>()

    /** Après un ajout / retrait : liste des sources et accueil rechargés. */
    private fun changed() {
        publish()
        MainActivity.afterPluginsLoadedEvent.invoke(true)
    }

    private fun writeVersions(versions: Map<String, Int>) {
        versionsFile().parentFile?.mkdirs()
        versionsFile().writeText(versions.toJson())
    }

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
        val internalName: String,
        val repository: String,
        val version: Int,
        val sources: List<String>,
        val universes: Set<String>,
        val priority: Boolean,
        val enabled: Boolean,
        val loaded: Boolean,
        /** Dernière erreur de chargement (null si aucune). */
        val error: String?,
        val openSettings: ((Context) -> Unit)?,
    )

    /** Extensions de la configuration (chargées ou non), pour le gestionnaire d'extensions. */
    fun list(): List<Info> {
        val providers = _state.value.providers
        val versions = readVersions()
        val plugins = synchronized(loaded) { loaded.toMap() }
        return config.map { entry ->
            val file = fileFor(entry).absolutePath
            val plugin = plugins[file]
            Info(
                file = file,
                name = entry.name ?: entry.internalName,
                internalName = entry.internalName,
                repository = entry.repositoryUrl,
                version = versions[file] ?: 0,
                sources = providers.filter { it.sourcePlugin == file }.map { it.name },
                universes = universeOverrides()[file] ?: entry.universes,
                priority = isPriority(file),
                enabled = isEnabled(file),
                loaded = plugin != null,
                error = synchronized(errors) { errors[file] } ?: if (plugin == null && isEnabled(file) && !File(file).isFile) "Fichier absent" else null,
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
        return ExtensionConfig.toJson(config) { e -> over[fileFor(e).absolutePath] ?: e.universes }
    }

    fun start(context: Context) {
        if (job != null) return
        appContext = context.applicationContext
        // Une extension demande à recharger l'accueil (après un changement de réglage).
        MainActivity.reloadHomeEvent += { publish() }
        job = XApp.scope.launch {
            lastConfig = Content.cached(appContext, ExtensionConfig.PATH)?.let { ExtensionConfig.parse(it) }.orEmpty()
            val t0 = System.currentTimeMillis()
            restoreApiIndex()
            // Box 2 Go : rien n'est chargé d'avance (voir forEachBatch).
            // Toute première ouverture : rien n'est encore téléchargé, la progression suit sync().
            if (batchMode) { if (installedCount() > 0) _progress.value = config.size to config.size }
            else mutex.withLock { loadLocal(config) }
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
        synchronized(fileByApi) { providers.forEach { p -> p.sourcePlugin?.let { fileByApi[p.name] = it } } }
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
        val local = config.map { entry -> entry to fileFor(entry) }.filter { (_, file) -> file.isFile }
        _progress.value = 0 to local.size
        local.forEachIndexed { i, (entry, file) -> load(file, entry); _progress.value = (i + 1) to local.size }
    }

    private suspend fun sync(force: Boolean = false) {
        val config: List<ExtensionEntry>
        // Synchronisation coupée : la configuration de l'appareil, mises à jour seulement à la main
        // (« Mettre à jour maintenant » = force).
        val autoUpdate: Boolean
        if (syncDisabled) {
            config = localConfig()
            autoUpdate = force
        } else {
            val text = Content.download(appContext, ExtensionConfig.PATH) { ExtensionConfig.parse(it) != null }
                ?: Content.cached(appContext, ExtensionConfig.PATH)
            config = text?.let { ExtensionConfig.parse(it) } ?: return
            lastConfig = config
            lastCheck = System.currentTimeMillis()
            autoUpdate = true
        }
        val off = disabled()
        val versions = readVersions()
        var changed = false
        // Première installation : la progression suit les téléchargements.
        val done = java.util.concurrent.atomic.AtomicInteger(0)
        val track = _progress.value.second == 0
        if (track) _progress.value = 0 to config.size
        fun step() { if (track) _progress.value = done.incrementAndGet() to config.size }

        coroutineScope {
            config.groupBy { it.repositoryUrl }.map { (repoUrl, entries) ->
                async {
                    val available = Repositories.plugins(repoUrl)
                    // Compté une fois l'extension traitée : « 141/141 » s'affichait dès la première seconde.
                    var started = false
                    for (entry in entries) {
                        if (started) step()
                        started = true
                        val plugin = available.firstOrNull { it.internalName.equals(entry.internalName, true) }
                            ?: available.firstOrNull { it.name.equals(entry.internalName, true) }
                        if (plugin == null) {
                            Log.w(TAG, "Introuvable dans $repoUrl : ${entry.internalName}")
                            continue
                        }
                        if (plugin.status == 0) continue // désactivée par son auteur
                        val file = fileFor(entry)
                        val key = file.absolutePath
                        if (key in off) continue
                        val upToDate = file.isFile && (versions[key] == plugin.version || !autoUpdate)
                        if (upToDate) {
                            if (!batchMode && !mutex.withLock { loaded.containsKey(key) }) {
                                mutex.withLock { load(file, entry) }
                                changed = true
                            }
                            continue
                        }
                        if (download(plugin, file)) {
                            synchronized(versions) { versions[key] = plugin.version }
                            mutex.withLock {
                                unload(key)
                                if (!batchMode) load(file, entry)
                            }
                            changed = true
                        }
                    }
                    if (started) step()
                    // Noté dépôt par dépôt : appli fermée avant la fin, seul le reste est à télécharger.
                    synchronized(versions) { writeVersions(versions) }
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

        writeVersions(versions)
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
        if (path in disabled()) return false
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
            synchronized(errors) { errors.remove(path) }
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Échec du chargement de ${file.name}", t)
            synchronized(errors) { errors[path] = t.javaClass.simpleName + ": " + (t.message ?: "") }
            false
        } finally {
            currentlyLoading = null
        }
    }

    private fun unload(path: String) {
        synchronized(onDemand) { onDemand.remove(path) }
        val plugin = loaded.remove(path) ?: return
        runCatching { plugin.beforeUnload() }
        APIHolder.allProviders.withLock {
            APIHolder.allProviders.filter { it.sourcePlugin == path }.forEach {
                APIHolder.allProviders.remove(it)
                APIHolder.removePluginMapping(it)
            }
        }
        // Ses extracteurs et ses écouteurs d'activité restaient inscrits dans l'appli : l'extension
        // n'était jamais libérée, et ses extracteurs s'ajoutaient en double à chaque rechargement.
        val loader = plugin.javaClass.classLoader ?: return
        val extractors = com.lagradost.cloudstream3.utils.extractorApis
        extractors.withLock { extractors.filter { it.javaClass.classLoader === loader }.forEach { extractors.remove(it) } }
        (appContext as? XApp)?.releaseCallbacks(loader)
    }
}
