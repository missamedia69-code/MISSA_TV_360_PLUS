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
                if (exit.reason == ApplicationExitInfo.REASON_ANR) {
                    runCatching {
                        exit.traceInputStream?.bufferedReader()?.use { r ->
                            val buf = CharArray(MAX_TRACE - 500)
                            val n = r.read(buf)
                            if (n > 0) append('\n').append(buf, 0, n)
                        }
                    }
                }
            }
            if (save(context, kind, lastScreen, text, exit.timestamp)) queued++
        }
        return queued
    }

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
