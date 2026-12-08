package com.missax.core.account

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import com.lagradost.cloudstream3.app
import kotlinx.coroutines.delay
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File

/**
 * Rapports de plantage anonymes vers /api/crash (page /admin/ → « Plantages »), comme MISSA TV
 * 360 PLUS : la trace Java du dernier plantage, et sur Android 11+ les arrêts forcés par Android
 * (mémoire, blocage, plantage natif). Envoyé : version (« X-… »), modèle, Android, écran, trace.
 * Aucun identifiant d'appareil. Les rapports attendent sur le disque qu'il y ait du réseau.
 */
object CrashReports {
    private const val PREFS = "missax_crash"
    private const val DIR = "crash_reports"
    private const val MAX_PENDING = 10
    private const val MAX_TRACE = 12_000
    const val SCREEN_PREFIX = "Écran : "

    @Volatile
    var screen: String? = null
        private set

    private lateinit var appContext: Context

    /** Écran affiché (noté aussi sur le disque pour les arrêts forcés par Android). */
    fun noteScreen(name: String) {
        if (name == screen) return
        screen = name
        if (::appContext.isInitialized) appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString("screen", name).apply()
    }

    private fun dir(ctx: Context) = File(ctx.filesDir, DIR)
    private fun pending(ctx: Context) = dir(ctx).listFiles { f -> f.isFile && f.name.endsWith(".json") }?.sortedBy { it.name }.orEmpty()

    /** Au démarrage : met de côté le dernier plantage et les arrêts forcés, puis envoie (10 s plus tard). */
    suspend fun collectAndSend(ctx: Context) {
        appContext = ctx.applicationContext
        runCatching {
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lastScreen = prefs.getString("screen", null)
            val last = File(ctx.filesDir, "last_error")
            if (last.isFile) {
                val trace = last.readText()
                last.delete()
                val scr = trace.lineSequence().firstOrNull { it.startsWith(SCREEN_PREFIX) }?.removePrefix(SCREEN_PREFIX)?.trim()
                save(ctx, "java", scr ?: lastScreen, trace, last.lastModified())
            }
            if (Build.VERSION.SDK_INT >= 30) collectExits(ctx, lastScreen)
        }
        if (pending(ctx).isEmpty()) return
        delay(10_000)
        upload(ctx)
    }

    @androidx.annotation.RequiresApi(30)
    private fun collectExits(ctx: Context, lastScreen: String?) {
        val am = ctx.getSystemService(ActivityManager::class.java) ?: return
        val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val since = prefs.getLong("lastExit", 0L)
        val exits = runCatching { am.getHistoricalProcessExitReasons(ctx.packageName, 0, 5) }.getOrNull().orEmpty()
            .filter { it.timestamp > since }
        if (exits.isEmpty()) return
        prefs.edit().putLong("lastExit", exits.maxOf { it.timestamp }).apply()
        if (since == 0L) return // premier passage : pas d'historique d'avant
        for (exit in exits) {
            val kind = when (exit.reason) {
                ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "memoire"
                ApplicationExitInfo.REASON_CRASH_NATIVE -> "natif"
                ApplicationExitInfo.REASON_ANR -> "bloquee"
                else -> null
            } ?: continue
            // Arrêt « mémoire » d'une appli en arrière-plan : fonctionnement normal d'Android.
            if (kind == "memoire" && exit.reason == ApplicationExitInfo.REASON_LOW_MEMORY && exit.importance >= 400) continue
            val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            val text = buildString {
                append("Arrêt par Android : ").append(kind).append(" (raison ").append(exit.reason).append(")\n")
                exit.description?.let { append("Description : ").append(it).append('\n') }
                append("Mémoire utilisée : ").append(exit.pss / 1024).append(" Mo (PSS), ").append(exit.rss / 1024).append(" Mo (RSS)\n")
                append("Importance : ").append(exit.importance).append('\n')
                append("Appareil : ").append(mem.totalMem / (1024 * 1024)).append(" Mo de mémoire, limite appli ")
                    .append(am.memoryClass).append(" Mo\n")
                if (exit.reason == ApplicationExitInfo.REASON_ANR) runCatching {
                    exit.traceInputStream?.bufferedReader()?.use { r ->
                        val all = r.readText()
                        val main = all.indexOf("\"main\"").takeIf { it >= 0 } ?: 0
                        append('\n').append(all.substring(main).take(MAX_TRACE - length - 200))
                    }
                }
            }
            save(ctx, kind, lastScreen, text, exit.timestamp)
        }
    }

    /**
     * Serveur d'images injoignable depuis cet appareil (voir ImageRelay) : signalé une fois par
     * serveur et par jour, envoyé au prochain démarrage (page Admin › Plantages, « Images »).
     */
    fun noteImageHost(host: String, why: String) {
        if (!::appContext.isInitialized) return
        runCatching {
            val prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val key = "img_" + host
            val day = System.currentTimeMillis() / 86_400_000L
            if (prefs.getLong(key, -1) == day) return
            prefs.edit().putLong(key, day).apply()
            save(appContext, "images", screen, "Serveur d'images injoignable : $host ($why). Images via le relais.", System.currentTimeMillis())
        }
    }

    private fun save(ctx: Context, kind: String, screen: String?, trace: String, at: Long) {
        runCatching {
            val folder = dir(ctx).apply { mkdirs() }
            if (pending(ctx).size >= MAX_PENDING) return
            val body = JSONObject()
                .put("kind", kind)
                .put("version", Licence.version)
                .put("android", Build.VERSION.RELEASE ?: "")
                .put("model", Licence.model())
                .put("screen", screen ?: "")
                .put("trace", trace.take(MAX_TRACE))
            File(folder, "$at-$kind.json").writeText(body.toString())
        }
    }

    private fun upload(ctx: Context) {
        val type = "application/json".toMediaType()
        for (file in pending(ctx)) {
            val code = runCatching {
                val req = Request.Builder().url(Licence.API_BASE + "crash").post(file.readText().toRequestBody(type)).build()
                app.baseClient.newCall(req).execute().use { it.code }
            }.getOrDefault(-1)
            // Accepté, ou refusé comme invalide : effacé. Réseau absent : réessayé au prochain démarrage.
            if (code in 200..499) file.delete() else return
        }
    }
}
