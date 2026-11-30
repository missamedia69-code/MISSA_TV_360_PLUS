package com.lagradost.cloudstream3.ui.activation

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lagradost.cloudstream3.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Remontée anonyme des plantages vers le serveur (page /admin/ → « Plantages de l'application »).
 *
 * Deux sources, lues au démarrage qui suit l'arrêt :
 *  - la trace d'une erreur Java, écrite par [com.lagradost.cloudstream3.ExceptionHandler] ;
 *  - sur Android 11 et plus, la raison donnée par Android quand il a fermé l'application lui-même
 *    (manque de mémoire, application bloquée, plantage natif). Ces arrêts-là ne laissent aucune
 *    trace Java : c'est le cas typique d'une box TV qui ferme l'appli pendant l'affichage des images.
 *
 * Envoyé : version de l'appli, modèle, version d'Android, écran ouvert et trace. Aucun identifiant
 * de l'appareil. Les rapports attendent sur le disque qu'il y ait du réseau.
 */
object MissaCrashReporter {
    private const val URL_CRASH = "https://missatv.pages.dev/api/crash"
    private const val DIR = "missa_crash_reports"
    private const val PREFS = "missa_crash_reporter"
    private const val KEY_LAST_EXIT_TS = "last_exit_ts"
    private const val KEY_SCREEN = "screen"
    private const val WORK_NAME = "missa_crash_upload"
    private const val MAX_PENDING = 10
    private const val MAX_TRACE = 12_000
    private const val MAX_ANR_READ = 400_000

    /**
     * Ne garde d'une trace de blocage (ANR) que ce qui sert à le corriger, dans [budget]
     * caractères : en-tête, état de la mémoire, pile du fil principal, puis les autres fils
     * bloqués ou qui passent par le code de l'application.
     *
     * Avant (4.9.7), les 12 000 premiers caractères partaient tels quels : la liste des
     * extensions chargées (une ligne par fichier .cs3) remplissait tout et la pile du fil
     * principal, qui montre où l'appli était bloquée, n'arrivait jamais au serveur.
     * Fonction PURE (testée sur la JVM).
     */
    internal fun summarizeAnrTrace(full: String, budget: Int): String {
        if (budget <= 0) return ""
        if (full.length <= budget) return full
        val lines = full.lines()
        val out = StringBuilder()
        fun room() = budget - out.length

        // 1. En-tête, sans la liste des chargeurs de classes.
        var i = 0
        var loaders = 0
        var inLoaders = false
        while (i < lines.size && !lines[i].startsWith("\"")) {
            val line = lines[i]
            when {
                line.startsWith("Dumping registered class loaders") -> inLoaders = true
                line.startsWith("Done dumping class loaders") -> {
                    inLoaders = false
                    out.append("[").append(loaders).append(" chargeurs de classes, liste omise]\n")
                }
                inLoaders -> loaders++
                line.startsWith("Libraries:") -> {} // longue liste de .so, inutile ici
                line.startsWith("Heap:") || line.startsWith("Total ") || line.startsWith("Mean ") ||
                    line.startsWith("Cmd line") || line.startsWith("----- pid") ||
                    line.startsWith("Build fingerprint") || line.startsWith("Classes initialized") ||
                    line.startsWith("Free memory") || line.startsWith("Max memory") -> out.append(line).append('\n')
            }
            i++
            if (room() < budget / 3) break
        }

        // 2. Blocs des fils (séparés par une ligne vide), le principal d'abord.
        val blocks = ArrayList<String>()
        val cur = StringBuilder()
        for (j in i until lines.size) {
            val line = lines[j]
            if (line.isBlank()) {
                if (cur.isNotEmpty()) blocks.add(cur.toString())
                cur.setLength(0)
            } else cur.append(line).append('\n')
        }
        if (cur.isNotEmpty()) blocks.add(cur.toString())
        val threads = blocks.filter { it.startsWith("\"") }
        val main = threads.firstOrNull { it.startsWith("\"main\"") }
        val others = threads.filter { it !== main }.sortedByDescending { b ->
            (if ("Blocked" in b || "waiting to lock" in b) 2 else 0) +
                (if ("lagradost" in b || "missatv" in b) 1 else 0)
        }.filter { "Blocked" in it || "waiting to lock" in it || "lagradost" in it || "missatv" in it }

        out.append('\n')
        for (b in listOfNotNull(main) + others) {
            if (room() <= 0) break
            out.append(b.take(room())).append('\n')
        }
        return out.toString().take(budget)
    }

    /** Écran affiché en ce moment (lu par le gestionnaire d'erreurs au moment d'un plantage). */
    @Volatile
    var currentScreen: String? = null
        private set

    /** À appeler à chaque changement d'écran : gardé aussi sur le disque pour les arrêts forcés. */
    fun noteScreen(context: Context, screen: String?) {
        if (screen.isNullOrBlank() || screen == currentScreen) return
        currentScreen = screen
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_SCREEN, screen).apply()
        }
    }

    /**
     * Au démarrage : met de côté la trace Java du dernier plantage ([lastError]) et les arrêts
     * forcés signalés par Android depuis la dernière fois, puis programme l'envoi.
     */
    fun collectAndSchedule(context: Context, lastError: String?) {
        runCatching {
            val app = context.applicationContext
            val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastScreen = prefs.getString(KEY_SCREEN, null)
            var queued = 0
            if (!lastError.isNullOrBlank()) {
                if (save(app, "java", screenFromTrace(lastError) ?: lastScreen, lastError)) queued++
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                queued += collectExitReasons(app, lastScreen)
            }
            if (queued > 0 || pendingFiles(app).isNotEmpty()) schedule(app)
        }
    }

    private fun screenFromTrace(trace: String): String? =
        trace.lineSequence().firstOrNull { it.startsWith(SCREEN_PREFIX) }
            ?.removePrefix(SCREEN_PREFIX)?.trim()?.takeIf { it.isNotEmpty() }

    /** Ligne ajoutée par le gestionnaire d'erreurs en tête de la trace. */
    const val SCREEN_PREFIX = "Écran : "

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    private fun collectExitReasons(context: Context, lastScreen: String?): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return 0
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val since = prefs.getLong(KEY_LAST_EXIT_TS, 0L)
        val exits = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 5) }
            .getOrNull().orEmpty()
            .filter { it.timestamp > since }
        if (exits.isEmpty()) return 0
        prefs.edit().putLong(KEY_LAST_EXIT_TS, exits.maxOf { it.timestamp }).apply()
        // Premier passage : on ne remonte pas l'historique d'avant l'installation de ce code.
        if (since == 0L) return 0
        var queued = 0
        for (exit in exits) {
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_LOW_MEMORY -> "memoire"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "natif"
                ApplicationExitInfo.REASON_ANR -> "bloquee"
                ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "memoire"
                else -> null // fermeture normale, erreur Java (déjà remontée), mise à jour…
            } ?: continue
            val text = buildString {
                append("Arrêt par Android : ").append(kind)
                append(" (raison ").append(exit.reason).append(")\n")
                exit.description?.let { append("Description : ").append(it).append('\n') }
                append("Mémoire utilisée : ").append(exit.pss / 1024).append(" Mo (PSS), ")
                append(exit.rss / 1024).append(" Mo (RSS)\n")
                append("Importance : ").append(exit.importance).append('\n')
                append(deviceSummary(context))
                if (exit.reason == ApplicationExitInfo.REASON_ANR) {
                    runCatching {
                        exit.traceInputStream?.bufferedReader()?.use { r ->
                            // La trace complète fait souvent plusieurs centaines de Ko : on en lit
                            // une bonne part puis on garde l'utile (voir summarizeAnrTrace).
                            val buf = CharArray(MAX_ANR_READ)
                            var total = 0
                            while (total < buf.size) {
                                val n = r.read(buf, total, buf.size - total)
                                if (n <= 0) break
                                total += n
                            }
                            if (total > 0) {
                                append('\n').append(summarizeAnrTrace(String(buf, 0, total), MAX_TRACE - length - 200))
                            }
                        }
                    }
                }
            }
            if (save(context, kind, lastScreen, text, exit.timestamp)) queued++
        }
        return queued
    }

    /**
     * Mémoire de l'appareil et nombre d'extensions chargées : sans cela, un arrêt « mémoire »
     * ne dit pas si c'est un petit appareil ou une application trop gourmande.
     */
    private fun deviceSummary(context: Context): String = runCatching {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val info = ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
        val extensions = runCatching { com.lagradost.cloudstream3.APIHolder.allProviders.size }.getOrDefault(-1)
        buildString {
            append("Appareil : ").append(info.totalMem / (1024 * 1024)).append(" Mo de mémoire")
            append(", limite appli ").append(am?.memoryClass ?: 0).append(" Mo")
            append(" (grande : ").append(am?.largeMemoryClass ?: 0).append(" Mo)")
            if (am?.isLowRamDevice == true) append(", appareil léger")
            append('\n')
            if (extensions >= 0) append("Sources chargées : ").append(extensions).append('\n')
        }
    }.getOrDefault("")

    private fun dir(context: Context) = File(context.filesDir, DIR)

    private fun pendingFiles(context: Context): List<File> =
        dir(context).listFiles { f -> f.isFile && f.name.endsWith(".json") }?.sortedBy { it.name }.orEmpty()

    private fun save(
        context: Context,
        kind: String,
        screen: String?,
        trace: String,
        at: Long = System.currentTimeMillis()
    ): Boolean = runCatching {
        val folder = dir(context).apply { mkdirs() }
        val pending = pendingFiles(context)
        if (pending.size >= MAX_PENDING) return false
        val body = JSONObject()
            .put("kind", kind)
            .put("version", BuildConfig.VERSION_NAME)
            .put("android", Build.VERSION.RELEASE ?: "")
            .put("model", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
            .put("screen", screen ?: "")
            .put("trace", trace.take(MAX_TRACE))
        File(folder, "$at-$kind.json").writeText(body.toString())
        true
    }.getOrDefault(false)

    private fun schedule(context: Context) {
        runCatching {
            val request = OneTimeWorkRequestBuilder<Upload>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.KEEP, request)
        }
    }

    /** Envoie les rapports en attente ; un rapport accepté (ou refusé comme invalide) est effacé. */
    class Upload(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
            var retry = false
            for (file in pendingFiles(applicationContext)) {
                val code = runCatching {
                    val bytes = file.readBytes()
                    val conn = URL(URL_CRASH).openConnection() as HttpURLConnection
                    try {
                        conn.requestMethod = "POST"
                        conn.connectTimeout = 15_000
                        conn.readTimeout = 15_000
                        conn.doOutput = true
                        conn.setRequestProperty("Content-Type", "application/json")
                        conn.outputStream.use { it.write(bytes) }
                        conn.responseCode
                    } finally {
                        conn.disconnect()
                    }
                }.getOrDefault(-1)
                if (code in 200..499) file.delete() else retry = true
            }
            if (retry && runAttemptCount < 5) Result.retry() else Result.success()
        }
    }
}
