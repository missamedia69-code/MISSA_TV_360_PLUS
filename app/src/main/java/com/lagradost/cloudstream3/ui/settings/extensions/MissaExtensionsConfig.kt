package com.lagradost.cloudstream3.ui.settings.extensions

import android.app.Activity
import android.content.Context
import android.text.InputType
import android.util.Log
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.utils.BackupUtils
import com.lagradost.cloudstream3.utils.Coroutines.ioSafe
import com.lagradost.cloudstream3.utils.UIHelper.checkWrite
import com.lagradost.cloudstream3.utils.UIHelper.requestRW
import com.lagradost.cloudstream3.utils.txt
import com.lagradost.cloudstream3.CommonActivity.showToast
import java.text.SimpleDateFormat
import java.util.Date
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.plugins.ExcludedSources
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.plugins.RepositoryManager
import com.lagradost.cloudstream3.ui.universe.MissaContentSource
import com.lagradost.cloudstream3.ui.universe.MissaExtensionGroups
import com.lagradost.cloudstream3.ui.universe.MissaStartupLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Configuration des extensions tenue dans le dépôt : `extensions/config.json`.
 *
 * Le responsable de MISSA TV installe et règle ses extensions sur son appareil, puis
 * « Exporter la configuration » (écran Extensions, protégé par code) écrit ce fichier :
 * pour chaque extension, son dépôt, son nom interne et les univers où elle diffuse.
 *
 * À chaque démarrage, l'application lit le fichier sur GitHub (rien n'est téléchargé s'il n'a
 * pas changé) et s'y conforme : dépôts ajoutés, extensions installées, univers appliqués,
 * extensions et dépôts absents du fichier retirés. Le fichier s'impose : l'utilisateur ne peut
 * pas modifier les extensions (écrans verrouillés par [MissaAdminLock]).
 *
 * L'appareil du responsable peut être exclu de la synchronisation (menu de l'écran
 * Extensions), pour essayer de nouvelles extensions sans qu'elles soient retirées.
 */
object MissaExtensionsConfig {

    private const val TAG = "MissaExtConfig"
    private const val CONFIG_PATH = "extensions/config.json"
    private const val LOCAL_DIR = "missa-extensions"
    private const val LOCAL_FILE = "config.json"
    private const val ETAG_KEY = "missa_ext_config_etag_v1"
    private const val SYNC_DISABLED_KEY = "missa_ext_config_sync_disabled_v1"
    private const val LAST_CHECK_KEY = "missa_ext_config_last_check_v1"
    /** Le fichier est relu au plus toutes les 15 min (redémarrages rapprochés : pas de réseau). */
    private const val CHECK_EVERY_MS = 15L * 60 * 1000
    private const val MAX_BYTES = 1024 * 1024
    const val EXPORT_FILE_NAME = "missa_extensions_config"

    /** Adresses essayées dans l'ordre : site Cloudflare, puis GitHub. */
    val configUrls: List<String>
        get() = MissaContentSource.urls(CONFIG_PATH)

    data class Entry(
        val repositoryUrl: String,
        val repositoryName: String?,
        val internalName: String,
        val name: String?,
        /** null = Auto, vide = Aucun, sinon les univers (films, series, shorts, sports, podcasts). */
        val universes: Set<String>?
    )

    // ------------------------------------------------------------------ Format du fichier

    fun parse(text: String): List<Entry>? = runCatching {
        val root = JSONObject(text)
        val list = root.optJSONArray("extensions") ?: return@runCatching null
        (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val repo = o.optString("depot").trim()
            val internal = o.optString("extension").trim()
            if (!repo.startsWith("https://") || internal.isEmpty()) return@mapNotNull null
            val universes = o.optJSONArray("univers")?.let { arr ->
                MissaExtensionGroups.normalize((0 until arr.length()).map { arr.optString(it) })
            }
            Entry(
                repositoryUrl = repo,
                repositoryName = o.optString("nomDepot").takeIf { it.isNotBlank() },
                internalName = internal,
                name = o.optString("nom").takeIf { it.isNotBlank() },
                universes = universes
            )
        }.distinctBy { it.repositoryUrl to it.internalName }
    }.getOrNull()

    fun write(entries: List<Entry>): String {
        val list = JSONArray()
        entries.forEach { e ->
            list.put(JSONObject().apply {
                put("depot", e.repositoryUrl)
                e.repositoryName?.let { put("nomDepot", it) }
                put("extension", e.internalName)
                e.name?.let { put("nom", it) }
                val groups = when {
                    e.universes == null -> emptyList()
                    e.universes.isEmpty() -> listOf(MissaExtensionGroups.GROUP_NONE)
                    else -> e.universes.sorted()
                }
                put("univers", JSONArray(groups))
            })
        }
        return JSONObject().apply {
            put("version", 1)
            // Export complet depuis l'appareil du responsable : il décrit toutes les extensions.
            put("exclusif", true)
            put("extensions", list)
        }.toString(2) + "\n"
    }

    // ------------------------------------------------------------------ Export

    /** Extensions installées sur cet appareil, avec leur dépôt et leurs univers. */
    suspend fun collect(context: Context): List<Entry> = withContext(Dispatchers.IO) {
        RepositoryManager.getRepositories().flatMap { repo ->
            val plugins = runCatching { RepositoryManager.getRepoPlugins(repo) }.getOrNull().orEmpty()
            plugins.mapNotNull { wrapper ->
                val plugin = wrapper.plugin
                val file = PluginManager.getPluginPath(context, plugin.internalName, repo.url)
                if (!file.exists()) return@mapNotNull null
                Entry(
                    repositoryUrl = repo.url,
                    repositoryName = repo.name,
                    internalName = plugin.internalName,
                    name = plugin.name,
                    universes = MissaExtensionGroups.getForExtension(file.absolutePath)
                )
            }
        }.distinctBy { it.repositoryUrl to it.internalName }
    }

    /**
     * Écrit la configuration de cet appareil dans le dossier de sauvegarde (Téléchargements
     * par défaut) : `missa_extensions_config_<date>.json`, à déposer dans `extensions/config.json`.
     */
    fun export(activity: Activity) = ioSafe {
        try {
            if (!activity.checkWrite()) {
                showToast(R.string.backup_failed, Toast.LENGTH_LONG)
                activity.requestRW()
                return@ioSafe
            }
            val entries = collect(activity)
            if (entries.isEmpty()) {
                showToast(R.string.missa_ext_config_export_empty, Toast.LENGTH_LONG)
                return@ioSafe
            }
            val date = SimpleDateFormat("yyyy_MM_dd_HH_mm", Locale.ROOT).format(Date())
            BackupUtils.writeToBackupFolder(activity, "${EXPORT_FILE_NAME}_$date", "json", write(entries))
            showToast(txt(R.string.missa_ext_config_export_done, entries.size), Toast.LENGTH_LONG)
        } catch (e: Exception) {
            logError(e)
            showToast(txt(R.string.backup_failed_error_format, e.toString()), Toast.LENGTH_LONG)
        }
    }

    /**
     * Demande une confirmation, puis le jeton administrateur serveur avant de publier.
     * Le code local déverrouille l'écran ; seul le jeton serveur autorise l'écriture sur GitHub.
     */
    fun promptPublish(activity: Activity) = ioSafe {
        try {
            val entries = collect(activity)
            if (entries.isEmpty()) {
                showToast(R.string.missa_ext_config_export_empty, Toast.LENGTH_LONG)
                return@ioSafe
            }
            val repositoryCount = entries.map { it.repositoryUrl }.distinct().size
            withContext(Dispatchers.Main) {
                if (!activity.isFinishing) {
                    AlertDialog.Builder(activity, R.style.AlertDialogCustom)
                        .setTitle(R.string.missa_ext_config_publish_confirm_title)
                        .setMessage(
                            activity.getString(
                                R.string.missa_ext_config_publish_confirm_message,
                                entries.size,
                                repositoryCount
                            )
                        )
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.missa_ext_config_publish_continue) { _, _ ->
                            promptServerToken(activity, entries)
                        }
                        .show()
                }
            }
        } catch (e: Exception) {
            logError(e)
            showToast(txt(R.string.missa_ext_config_publish_failed, -1), Toast.LENGTH_LONG)
        }
    }

    private fun promptServerToken(activity: Activity, entries: List<Entry>) {
        val input = EditText(activity).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = activity.getString(R.string.missa_ext_config_publish_token_hint)
            setSingleLine()
        }
        val dialog = AlertDialog.Builder(activity, R.style.AlertDialogCustom)
            .setTitle(R.string.missa_ext_config_publish_token_title)
            .setView(input)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.missa_ext_config_publish, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val token = input.text?.toString()?.trim().orEmpty()
                if (token.isBlank()) {
                    showToast(R.string.missa_ext_config_publish_token_required, Toast.LENGTH_SHORT)
                } else {
                    dialog.dismiss()
                    publish(activity, token, entries)
                }
            }
        }
        dialog.show()
    }

    /** Envoie le JSON au serveur ; le secret GitHub est conservé uniquement côté Cloudflare. */
    private fun publish(activity: Activity, adminToken: String, entries: List<Entry>) = ioSafe {
        var connection: HttpURLConnection? = null
        try {
            val configText = write(entries)
            if (configText.toByteArray(Charsets.UTF_8).size > MAX_BYTES) {
                showToast(R.string.missa_ext_config_publish_too_large, Toast.LENGTH_LONG)
                return@ioSafe
            }

            val endpoint = URL(MissaContentSource.SITE + "api/admin/extensions/config")
            connection = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 25_000
                doOutput = true
                useCaches = false
                setRequestProperty("User-Agent", "MISSA-TV-360")
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Authorization", "Bearer $adminToken")
            }
            val payload = JSONObject().put("config", configText).toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }

            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.use { it.readBytes().toString(Charsets.UTF_8) }
                .orEmpty()
            val response = runCatching { JSONObject(responseText) }.getOrNull()
            when {
                status in 200..299 && response?.optBoolean("ok") == true -> {
                    val count = response.optInt("extensionCount", entries.size)
                    showToast(txt(R.string.missa_ext_config_publish_done, count), Toast.LENGTH_LONG)
                }
                status == 401 || status == 403 ->
                    showToast(R.string.missa_ext_config_publish_auth_failed, Toast.LENGTH_LONG)
                status == 503 && response?.optString("error") == "github_not_configured" ->
                    showToast(R.string.missa_ext_config_publish_server_setup, Toast.LENGTH_LONG)
                status == 409 ->
                    showToast(R.string.missa_ext_config_publish_conflict, Toast.LENGTH_LONG)
                else -> {
                    Log.w(TAG, "Publication de la configuration refusée : HTTP $status")
                    showToast(txt(R.string.missa_ext_config_publish_failed, status), Toast.LENGTH_LONG)
                }
            }
        } catch (e: Exception) {
            logError(e)
            showToast(txt(R.string.missa_ext_config_publish_failed, -1), Toast.LENGTH_LONG)
        } finally {
            connection?.disconnect()
        }
    }

    // ------------------------------------------------------------------ Synchronisation

    fun isSyncDisabled(): Boolean = getKey<Boolean>(SYNC_DISABLED_KEY) == true

    fun setSyncDisabled(disabled: Boolean) = setKey(SYNC_DISABLED_KEY, disabled)

    private val mutex = Mutex()

    private fun localFile(context: Context) = File(File(context.filesDir, LOCAL_DIR), LOCAL_FILE)

    /**
     * Télécharge le fichier s'il a changé, puis applique la configuration. Appelé au démarrage,
     * avant le chargement des extensions. Vrai si au moins une extension a été installée ou retirée.
     */
    suspend fun sync(activity: Activity): Boolean = withContext(Dispatchers.IO) {
        if (isSyncDisabled()) return@withContext false
        mutex.withLock {
            // Ce passage retarde le chargement des extensions : on ne va sur le réseau que si la
            // dernière vérification date de plus de 15 min, avec des délais courts.
            val now = System.currentTimeMillis()
            val last = getKey<Long>(LAST_CHECK_KEY) ?: 0L
            if (now - last > CHECK_EVERY_MS || now < last) {
                download(activity)
                setKey(LAST_CHECK_KEY, now)
            }
            val text = localFile(activity).takeIf { it.isFile }?.readText()
            if (text == null) {
                MissaStartupLoader.onOffline()
                return@withLock false
            }
            MissaStartupLoader.onConfigReady()
            val entries = parse(text) ?: return@withLock false
            // Une liste vide (fichier abîmé, mal rempli) ne doit pas tout désinstaller.
            if (entries.isEmpty()) return@withLock false
            // « exclusif » : le fichier décrit TOUTES les extensions (export complet) et ce qui
            // n'y figure pas est retiré. Sinon (par défaut) : ajout seulement, rien n'est retiré.
            val exclusive = runCatching { JSONObject(text).optBoolean("exclusif", false) }.getOrDefault(false)
            apply(activity, entries, exclusive)
        }
    }

    private fun download(context: Context) {
        for (url in configUrls) {
            if (download(context, url)) return
        }
    }

    /** Vrai si ce serveur a répondu (fichier à jour ou nouveau fichier enregistré). */
    private fun download(context: Context, url: String): Boolean {
        val file = localFile(context)
        val etagKey = ETAG_KEY + ":" + (runCatching { URL(url).host }.getOrNull() ?: "")
        val etag = if (file.exists()) getKey<String>(etagKey) else null
        val conn = runCatching { URL(url).openConnection() as HttpURLConnection }.getOrNull() ?: return false
        try {
            conn.connectTimeout = 4_000
            conn.readTimeout = 8_000
            conn.setRequestProperty("User-Agent", "MISSA-TV-360")
            com.lagradost.cloudstream3.ui.activation.MissaContentAccess.authorize(conn, context)
            if (etag != null) conn.setRequestProperty("If-None-Match", etag)
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_NOT_MODIFIED) return true
            if (code != HttpURLConnection.HTTP_OK) return false
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size > MAX_BYTES) return false
            val text = bytes.toString(Charsets.UTF_8)
            if (parse(text) == null) return false
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "$LOCAL_FILE.part")
            tmp.writeText(text)
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
            conn.getHeaderField("ETag")?.let { setKey(etagKey, it) }
            return true
        } catch (e: Exception) {
            Log.w(TAG, "Configuration non téléchargée depuis $url : $e")
            return false
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun apply(activity: Activity, entries: List<Entry>, exclusive: Boolean): Boolean {
        val changed = AtomicBoolean(false)
        val wantedRepos = entries.map { it.repositoryUrl }.distinct()

        // 0. Univers de chaque extension, AVANT son installation : dès qu'elle est chargée, le
        // catalogue la range au bon endroit (avant, les univers n'étaient écrits qu'après toutes
        // les installations, et le premier catalogue pouvait partir avec des univers « Auto »).
        // Écrits seulement s'ils diffèrent ; le fichier de l'extension n'a pas besoin d'exister.
        entries.forEach { entry ->
            val path = PluginManager.getPluginPath(activity, entry.internalName, entry.repositoryUrl).absolutePath
            if (MissaExtensionGroups.getForExtension(path) != entry.universes) {
                MissaExtensionGroups.setForExtension(path, entry.universes)
            }
        }

        // 1. Dépôts : ajout de ceux du fichier, retrait des autres (et de leurs extensions).
        val current = RepositoryManager.getRepositories()
        current.filter { exclusive && it.url !in wantedRepos }.forEach { repo ->
            RepositoryManager.removeRepository(activity, repo)
            changed.set(true)
        }
        wantedRepos.forEach { url ->
            if (current.none { it.url == url }) {
                val name = entries.firstOrNull { it.repositoryUrl == url }?.repositoryName
                    ?: runCatching { RepositoryManager.parseRepository(url)?.name }.getOrNull()
                    ?: url
                RepositoryManager.addRepository(RepositoryData(name, url))
            }
        }

        // Les extensions autonomes explicitement exclues ne doivent plus rester installées.
        // On ne touche pas aux autres fichiers d'un dépôt : une source rejetée peut aussi
        // faire partie d'une extension qui fournit plusieurs sources utiles.
        PluginManager.getPluginsOnline().filter { ExcludedSources.contains(it.internalName) }
            .forEach { installed ->
                val file = File(installed.filePath)
                if (file.isFile && PluginManager.deletePlugin(file)) changed.set(true)
            }

        // 2. Extensions : installation de celles qui manquent, retrait des autres.
        // Plusieurs dépôts et plusieurs extensions à la fois (au premier démarrage, une
        // configuration complète en compte des dizaines : une par une, l'installation
        // prenait plusieurs minutes avant que le moindre contenu n'apparaisse).
        // Premier démarrage : les univers restent vides le temps de l'installation. On le dit,
        // pour que l'utilisateur n'en conclue pas que l'application est vide ou bloquée.
        val toInstall = entries.count {
            !PluginManager.getPluginPath(activity, it.internalName, it.repositoryUrl).exists()
        }
        MissaStartupLoader.onInstallProgress(0, toInstall)
        if (toInstall > 0) {
            withContext(Dispatchers.Main) {
                runCatching {
                    Toast.makeText(
                        activity,
                        activity.resources.getQuantityString(R.plurals.missa_ext_installing, toInstall, toInstall),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        val repoSlots = Semaphore(3)
        val downloadSlots = Semaphore(4)
        var installed = 0
        var failed = 0
        val counterLock = Any()
        coroutineScope {
            wantedRepos.map { repoUrl ->
                async(Dispatchers.IO) {
                    repoSlots.withPermit {
                        val wanted = entries.filter { it.repositoryUrl == repoUrl }
                        val wantedNames = wanted.map { it.internalName.lowercase(Locale.ROOT) }.toSet()
                        val missing = wanted.filter {
                            !PluginManager.getPluginPath(activity, it.internalName, repoUrl).exists()
                        }
                        val repoData = RepositoryManager.getRepositories().firstOrNull { it.url == repoUrl }
                            ?: return@withPermit
                        val online = if (missing.isEmpty()) emptyList()
                        else runCatching { RepositoryManager.getRepoPlugins(repoData) }.getOrNull().orEmpty()
                        if (missing.isNotEmpty() && online.isEmpty()) {
                            Log.w(TAG, "Dépôt injoignable ou vide, nouvel essai au prochain démarrage : $repoUrl")
                        }

                        missing.map { entry ->
                            async {
                                val plugin = online.firstOrNull {
                                    it.plugin.internalName.equals(entry.internalName, true)
                                }?.plugin
                                if (plugin == null) {
                                    Log.w(TAG, "Extension introuvable dans ${entry.repositoryUrl} : ${entry.internalName}")
                                    val done = synchronized(counterLock) { failed++; installed + failed }
                                    MissaStartupLoader.onInstallProgress(done, toInstall)
                                    return@async
                                }
                                val ok = downloadSlots.withPermit {
                                    PluginManager.downloadPlugin(
                                        activity, plugin.url, plugin.fileHash, plugin.internalName, repoUrl, true
                                    )
                                }
                                val done = synchronized(counterLock) { if (ok) installed++ else failed++; installed + failed }
                                MissaStartupLoader.onInstallProgress(done, toInstall)
                                if (ok) changed.set(true)
                            }
                        }.awaitAll()

                        // Migration ciblée : MediaTri remplace MultiSources FR-EN uniquement dans le
                        // dépôt MISSA. Ne retirer l'ancienne extension qu'après installation de la nouvelle.
                        if (shouldRetireLegacyMissaPlugin(repoUrl, wantedNames,
                                PluginManager.getPluginPath(activity, "MediaTri", repoUrl).isFile)) {
                            val legacy = PluginManager.getPluginPath(activity, "MultiSources FR-EN", repoUrl)
                            if (legacy.isFile && PluginManager.deletePlugin(legacy)) changed.set(true)
                        }

                        // Fichiers d'extension de ce dépôt qui ne figurent plus dans la configuration.
                        val folder = PluginManager.getPluginPath(activity, "x", repoUrl).parentFile
                        folder?.listFiles { f -> f.extension == "cs3" }?.forEach { file ->
                            val keep = wanted.any {
                                PluginManager.getPluginPath(activity, it.internalName, repoUrl).absolutePath == file.absolutePath
                            }
                            if (exclusive && !keep && wantedNames.isNotEmpty()) {
                                if (PluginManager.deletePlugin(file)) changed.set(true)
                            }
                        }
                    }
                }
            }.awaitAll()
        }
        Log.i(TAG, "Configuration appliquée : ${entries.size} extension(s), $installed installée(s), " +
            "$failed en échec (nouvel essai au prochain démarrage)")
        if (toInstall > 0 && installed > 0) {
            withContext(Dispatchers.Main) {
                runCatching {
                    Toast.makeText(activity, R.string.missa_ext_installed, Toast.LENGTH_LONG).show()
                }
            }
        }
        return changed.get()
    }

    /** Une seule migration contrôlée, jamais un nettoyage général des extensions locales. */
    internal fun shouldRetireLegacyMissaPlugin(
        repositoryUrl: String,
        wantedNames: Set<String>,
        newPluginInstalled: Boolean
    ): Boolean = repositoryUrl == MissaContentSource.SITE + "extensions/depot/repo.json" &&
        "MediaTri".lowercase(Locale.ROOT) in wantedNames &&
        "MultiSources FR-EN".lowercase(Locale.ROOT) !in wantedNames && newPluginInstalled
}
