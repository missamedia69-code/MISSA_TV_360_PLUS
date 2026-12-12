package com.missax.games

import android.content.Context
import android.os.Build
import android.util.Log
import com.missax.core.Content
import com.missax.core.account.Licence
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/**
 * Univers Jeux : jeux **Neo Geo**, catalogue et installation à la demande (même principe et
 * mêmes fichiers que MISSA TV 360 PLUS, `MissaGames.kt`).
 *
 * Rien de l'émulateur n'est dans l'APK. Le catalogue `game/catalogue.json` (site MISSA, sinon
 * GitHub, sinon la copie de l'APK) décrit le **moteur** (Geolith + LibretroDroid, un paquet
 * par processeur), le **BIOS** et les **jeux** (.neo). Chaque fichier est vérifié par son
 * SHA-256 avant d'être utilisé ; le moteur est rendu non modifiable puis chargé par
 * [NeoGeoActivity].
 *
 * Sur l'appareil (filesDir/missa-games) :
 * ```
 * neogeo/moteur/<abi>/liblibretrodroid.so, libgeolith.so, .version
 * neogeo/bios/neogeo.zip | aes.zip
 * neogeo/saves/<jeu>.srm, <jeu>.state
 * roms/neogeo/<fichier>.neo
 * ```
 */
object Games {

    private const val TAG = "MissaXGames"
    const val CATALOGUE_PATH = "game/catalogue.json"
    /** Les plus gros jeux Neo Geo font environ 120 Mo au format .neo. */
    private const val MAX_DOWNLOAD_BYTES = 160L * 1024L * 1024L
    private const val USER_AGENT = "MISSA-X-TV"

    const val SYSTEM = "neogeo"
    const val CORE_LIB = "libgeolith.so"
    const val FRONTEND_LIB = "liblibretrodroid.so"

    // ----------------------------------------------------------------------------- Modèle

    data class Package(val url: String, val sha256: String, val bytes: Long)
    data class BiosFile(val fileName: String, val pkg: Package, val licence: String)
    data class Engine(val abi: String, val version: String, val pkg: Package, val licence: String)

    data class Game(
        val id: String,
        val title: String,
        val genre: String,
        val author: String,
        val description: String,
        val fileName: String,
        val pkg: Package,
        val licence: String,
        val coverUrl: String? = null,
        val players: String = "",
    )

    data class Catalogue(
        val engines: Map<String, Engine>,
        val bios: List<BiosFile>,
        /** « mvs » (arcade, neogeo.zip) ou « aes » (console, aes.zip). */
        val mode: String,
        val games: List<Game>,
    ) {
        /** Moteur adapté à cet appareil : la première architecture qu'il sait exécuter. */
        fun engineForDevice(abis: Array<String> = Build.SUPPORTED_ABIS): Engine? =
            abis.firstNotNullOfOrNull { engines[it] }

        val requiredBiosName: String get() = if (mode == "aes") "aes.zip" else "neogeo.zip"
        val requiredBios: BiosFile? get() = bios.firstOrNull { it.fileName == requiredBiosName }
    }

    /** Ce qu'il reste à télécharger pour pouvoir lancer un jeu. */
    data class InstallPlan(val engine: Engine?, val bios: BiosFile?, val game: Boolean) {
        fun bytes(game: Game): Long =
            (engine?.pkg?.bytes ?: 0L) + (bios?.pkg?.bytes ?: 0L) + (if (this.game) game.pkg.bytes else 0L)
    }

    enum class Step { ENGINE, BIOS, GAME }

    data class Progress(val doneBytes: Long, val totalBytes: Long, val step: Step) {
        val percent: Int
            get() = if (totalBytes > 0) ((doneBytes * 100) / totalBytes).toInt().coerceIn(0, 100) else 0
    }

    // -------------------------------------------------------------------- Lecture (pure)

    internal fun normalizeSha256(raw: String?): String? {
        val clean = raw?.trim()?.lowercase(Locale.ROOT) ?: return null
        return clean.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    internal fun safeFileName(raw: String): String? {
        val base = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('_', '.')
        return base.takeIf { it.isNotBlank() }
    }

    private fun parsePackage(obj: JSONObject?): Package? {
        obj ?: return null
        val url = obj.optString("url").trim()
        val sha = normalizeSha256(obj.optString("sha256")) ?: return null
        val bytes = obj.optLong("bytes", 0L)
        if (!url.startsWith("https://") || bytes <= 0L || bytes > MAX_DOWNLOAD_BYTES) return null
        return Package(url, sha, bytes)
    }

    /**
     * Lit le catalogue (version 2, Neo Geo). Toute entrée incomplète, sans empreinte ou dont
     * l'adresse n'est pas en HTTPS est ignorée : mieux vaut un jeu absent qu'un fichier
     * impossible à vérifier.
     */
    fun parseCatalogue(json: String): Catalogue? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.optString("console", SYSTEM) != SYSTEM) return null

        val engineObj = root.optJSONObject("moteur") ?: return null
        val version = engineObj.optString("version")
        val licence = engineObj.optString("licence")
        val engines = LinkedHashMap<String, Engine>()
        engineObj.optJSONObject("abis")?.let { abis ->
            for (abi in abis.keys()) {
                val pkg = parsePackage(abis.optJSONObject(abi)) ?: continue
                engines[abi] = Engine(abi, version, pkg, licence)
            }
        }
        if (engines.isEmpty()) return null

        val bios = ArrayList<BiosFile>()
        root.optJSONArray("bios")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = safeFileName(o.optString("fileName")) ?: continue
                if (name != "neogeo.zip" && name != "aes.zip") continue
                val pkg = parsePackage(o) ?: continue
                bios.add(BiosFile(name, pkg, o.optString("licence")))
            }
        }

        val games = ArrayList<Game>()
        val seen = HashSet<String>()
        root.optJSONArray("jeux")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val pkg = parsePackage(o) ?: continue
                val fileName = safeFileName(o.optString("fileName")) ?: continue
                if (id.isBlank() || !seen.add(id) || !fileName.endsWith(".neo", ignoreCase = true)) continue
                games.add(
                    Game(
                        id = id,
                        title = o.optString("title", fileName),
                        genre = o.optString("genre"),
                        author = o.optString("author"),
                        description = o.optString("description"),
                        fileName = fileName,
                        pkg = pkg,
                        licence = o.optString("licence"),
                        coverUrl = (o.optString("bannerUrl").ifBlank { o.optString("coverUrl") })
                            .trim().takeIf { it.startsWith("https://") },
                        players = o.optString("players"),
                    )
                )
            }
        }
        val mode = root.optString("mode", "mvs").lowercase(Locale.ROOT).takeIf { it == "aes" } ?: "mvs"
        return Catalogue(engines, bios, mode, games)
    }

    // ------------------------------------------------------------------ Fichiers locaux

    fun rootDir(context: Context): File = File(context.filesDir, "missa-games").apply { mkdirs() }
    private fun neoGeoDir(context: Context): File = File(rootDir(context), "neogeo")
    fun engineDir(context: Context, abi: String): File = File(File(neoGeoDir(context), "moteur"), abi)
    fun biosDir(context: Context): File = File(neoGeoDir(context), "bios").apply { mkdirs() }
    fun savesDir(context: Context): File = File(neoGeoDir(context), "saves").apply { mkdirs() }
    private fun romsDir(context: Context): File = File(File(rootDir(context), "roms"), SYSTEM).apply { mkdirs() }
    private fun engineMarker(context: Context, abi: String): File = File(engineDir(context, abi), ".version")

    fun gameFile(context: Context, game: Game): File = File(romsDir(context), game.fileName)
    private fun biosFile(context: Context, bios: BiosFile): File = File(biosDir(context), bios.fileName)
    fun coreFile(context: Context, engine: Engine): File = File(engineDir(context, engine.abi), CORE_LIB)
    fun frontendFile(context: Context, engine: Engine): File = File(engineDir(context, engine.abi), FRONTEND_LIB)

    private fun markerMatches(marker: File, sha: String): Boolean =
        marker.isFile && runCatching { marker.readText().trim() }.getOrNull() == sha

    private fun isEngineInstalled(context: Context, engine: Engine): Boolean =
        markerMatches(engineMarker(context, engine.abi), engine.pkg.sha256) &&
            coreFile(context, engine).isFile && frontendFile(context, engine).isFile

    private fun isBiosInstalled(context: Context, bios: BiosFile): Boolean {
        val file = biosFile(context, bios)
        return file.isFile && file.length() == bios.pkg.bytes
    }

    fun isGameFilePresent(context: Context, game: Game): Boolean {
        val file = gameFile(context, game)
        return file.isFile && file.length() == game.pkg.bytes
    }

    /** Un jeu est prêt si lui, le moteur de l'appareil et le BIOS sont présents et entiers. */
    fun isGameInstalled(context: Context, catalogue: Catalogue, game: Game): Boolean {
        val engine = catalogue.engineForDevice() ?: return false
        val bios = catalogue.requiredBios ?: return false
        return isGameFilePresent(context, game) && isEngineInstalled(context, engine) && isBiosInstalled(context, bios)
    }

    fun planInstall(context: Context, catalogue: Catalogue, game: Game): InstallPlan = InstallPlan(
        engine = catalogue.engineForDevice()?.takeIf { !isEngineInstalled(context, it) },
        bios = catalogue.requiredBios?.takeIf { !isBiosInstalled(context, it) },
        game = !isGameFilePresent(context, game),
    )

    fun deleteGame(context: Context, game: Game): Boolean = gameFile(context, game).delete()

    // --------------------------------------------------------------------- Catalogue

    /** Dernier catalogue connu (téléchargé, sinon celui de l'APK), sans réseau. */
    fun cachedCatalogue(context: Context): Catalogue? =
        Content.cached(context, CATALOGUE_PATH)?.let { parseCatalogue(it) }

    /** Catalogue à jour (site MISSA, puis GitHub) ; garde le dernier connu si aucun ne répond. */
    suspend fun refreshCatalogue(context: Context): Catalogue? = withContext(Dispatchers.IO) {
        Content.download(context, CATALOGUE_PATH) { parseCatalogue(it)?.games?.isNotEmpty() == true }
            ?.let { parseCatalogue(it) } ?: cachedCatalogue(context)
    }

    // ------------------------------------------------------------------- Installation

    /**
     * Installe tout ce qu'il manque pour [game], dans l'ordre : moteur, BIOS, jeu.
     * Lève une exception si un téléchargement échoue ou si une empreinte ne correspond pas :
     * rien de partiel n'est considéré comme installé.
     */
    suspend fun install(context: Context, catalogue: Catalogue, game: Game, onProgress: (Progress) -> Unit) =
        withContext(Dispatchers.IO) {
            if (catalogue.engineForDevice() == null) throw IOException("No Neo Geo engine for ${Build.SUPPORTED_ABIS.joinToString()}")
            if (catalogue.requiredBios == null) throw IOException("Neo Geo BIOS missing from catalogue")
            val plan = planInstall(context, catalogue, game)
            val total = plan.bytes(game)
            var done = 0L
            val tmp = File(rootDir(context), "tmp").apply { mkdirs() }
            val token = Licence.contentToken(context) ?: run { Licence.refresh(context); Licence.contentToken(context) }

            plan.engine?.let { engine ->
                val zip = File(tmp, "moteur-${engine.abi}.zip")
                download(engine.pkg, zip, token) { n -> onProgress(Progress(done + n, total, Step.ENGINE)) }
                val dir = engineDir(context, engine.abi)
                // Un fichier non modifiable ne peut pas être écrasé : on repart d'un dossier vide.
                dir.listFiles()?.forEach { it.setWritable(true); it.delete() }
                dir.mkdirs()
                unzipSafely(zip, dir)
                zip.delete()
                // Android 14 et plus : un code chargé dynamiquement doit être en lecture seule.
                listOf(coreFile(context, engine), frontendFile(context, engine)).forEach {
                    if (!it.isFile) throw IOException("Engine package incomplete: ${it.name}")
                    it.setReadOnly()
                }
                engineMarker(context, engine.abi).writeText(engine.pkg.sha256)
                done += engine.pkg.bytes
            }
            plan.bios?.let { bios ->
                val target = biosFile(context, bios)
                val part = File(target.parentFile, target.name + ".part")
                download(bios.pkg, part, token) { n -> onProgress(Progress(done + n, total, Step.BIOS)) }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) throw IOException("Could not finalize ${target.name}")
                done += bios.pkg.bytes
            }
            if (plan.game) {
                val target = gameFile(context, game)
                val part = File(target.parentFile, target.name + ".part")
                download(game.pkg, part, token) { n -> onProgress(Progress(done + n, total, Step.GAME)) }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) throw IOException("Could not finalize ${target.name}")
                done += game.pkg.bytes
            }
            onProgress(Progress(total, total, Step.GAME))
        }

    /** Télécharge [pkg] dans [dest] et vérifie taille et SHA-256 ; supprime le fichier sinon. */
    private suspend fun download(pkg: Package, dest: File, token: String?, onBytes: (Long) -> Unit) {
        val conn = (URL(pkg.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            // Jeton de licence : seulement pour le site MISSA (jamais journalisé).
            if (pkg.url.startsWith(Content.SITE) && token != null) setRequestProperty("X-Missa-Token", token)
        }
        val digest = MessageDigest.getInstance("SHA-256")
        var written = 0L
        try {
            if (conn.responseCode !in 200..299) throw IOException("HTTP ${conn.responseCode}")
            conn.inputStream.buffered().use { input ->
                FileOutputStream(dest).buffered().use { out ->
                    val buffer = ByteArray(32 * 1024)
                    var lastTick = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read < 0) break
                        written += read
                        if (written > pkg.bytes || written > MAX_DOWNLOAD_BYTES) throw IOException("Unexpected size")
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                        val now = System.currentTimeMillis()
                        if (now - lastTick > 120) {
                            lastTick = now
                            onBytes(written)
                        }
                    }
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            if (written != pkg.bytes || sha != pkg.sha256) throw IOException("Checksum mismatch")
            onBytes(written)
        } catch (e: Throwable) {
            dest.delete()
            // Cause précise (HTTP 401/404, taille, empreinte) ; le jeton n'apparaît jamais dans le message.
            Log.w(TAG, "Download failed: ${dest.name} (${e.javaClass.simpleName}: ${e.message})")
            throw e
        } finally {
            conn.disconnect()
        }
    }

    /** Dézippe en refusant tout chemin qui sortirait de [destDir] (« zip slip »). */
    private fun unzipSafely(zip: File, destDir: File) {
        zip.inputStream().use { unzipSafely(it, destDir) }
    }

    private fun unzipSafely(input: InputStream, destDir: File) {
        val root = destDir.canonicalFile
        ZipInputStream(input.buffered()).use { zin ->
            while (true) {
                val entry = zin.nextEntry ?: break
                val out = File(root, entry.name).canonicalFile
                if (!out.path.startsWith(root.path + File.separator)) throw IOException("Unsafe zip entry: ${entry.name}")
                if (entry.isDirectory) out.mkdirs() else {
                    out.parentFile?.mkdirs()
                    FileOutputStream(out).use { zin.copyTo(it) }
                }
                zin.closeEntry()
            }
        }
    }
}
