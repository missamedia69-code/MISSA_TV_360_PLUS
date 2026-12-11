package com.missax

import android.util.Log
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.allowRgb565
import coil3.svg.SvgDecoder
import com.lagradost.cloudstream3.USER_AGENT
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.insecureApp
import com.lagradost.cloudstream3.network.buildDefaultClient
import com.missax.core.plugins.Extensions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.conscrypt.Conscrypt
import java.security.Security

/**
 * Application MISSA X TV. Hérite de [CloudStreamApp] : les extensions lisent
 * CloudStreamApp.context et y rangent leurs réglages.
 */
class XApp : CloudStreamApp(), SingletonImageLoader.Factory {

    override fun onCreate() {
        super.onCreate()
        // TLS 1.3 sur les vieux Android (box TV, Android 6 à 9) ; Android 10 et plus l’ont déjà.
        if (android.os.Build.VERSION.SDK_INT < 29) runCatching { Security.insertProviderAt(Conscrypt.newProvider(), 1) }

        // Client HTTP partagé avec les extensions (app.get / app.post). Vers le serveur MISSA :
        // app=missax et jeton de contenu ajoutés à chaque requête (section 22.1).
        com.missax.core.net.MissaServer.init(this)
        // Android 6 à 7.0 : racines Let's Encrypt ajoutées (ExtraRoots).
        app.baseClient = com.missax.core.net.ExtraRoots.apply(this, buildDefaultClient(this).newBuilder())
            .addInterceptor(com.missax.core.net.MissaServer).build()
        @Suppress("OPT_IN_USAGE")
        insecureApp.baseClient = buildDefaultClient(this, ignoreSSL = true).newBuilder()
            .addInterceptor(com.missax.core.net.MissaServer).build()

        com.missax.core.Prefs.init(this)
        com.missax.core.Profiles.init()
        com.missax.core.db.Library.init(this, com.missax.core.Profiles.current.id)

        Thread.setDefaultUncaughtExceptionHandler(CrashLog(this, Thread.getDefaultUncaughtExceptionHandler()))

        // Licence (état gardé : jamais d'attente réseau au démarrage), plantages, signe de vie.
        com.missax.core.account.Licence.init(this)
        scope.launch { com.missax.core.account.CrashReports.collectAndSend(this@XApp) }
        com.missax.core.account.HeartbeatWorker.schedule(this)

        Log.i(TAG, "MISSA X TV ${BuildConfig.VERSION_NAME} démarrée")
    }

    /** Une extension ne peut pas quitter l'appli d'elle-même (page de dons, Telegram…). */
    override fun startActivity(intent: android.content.Intent?, options: android.os.Bundle?) {
        if (!com.missax.core.plugins.PluginPopups.blocksStart(intent)) super.startActivity(intent, options)
    }

    override fun startActivity(intent: android.content.Intent?) {
        if (!com.missax.core.plugins.PluginPopups.blocksStart(intent)) super.startActivity(intent)
    }

    /** Écouteurs d'activité posés par les extensions : retirés avec elles (voir Extensions.unload). */
    private val callbacks = java.util.concurrent.CopyOnWriteArrayList<ActivityLifecycleCallbacks>()

    override fun registerActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks?) {
        super.registerActivityLifecycleCallbacks(callback)
        if (callback != null && callback.javaClass.classLoader !== XApp::class.java.classLoader) callbacks += callback
    }

    override fun unregisterActivityLifecycleCallbacks(callback: ActivityLifecycleCallbacks?) {
        super.unregisterActivityLifecycleCallbacks(callback)
        callbacks.remove(callback)
    }

    fun releaseCallbacks(loader: ClassLoader) =
        callbacks.filter { it.javaClass.classLoader === loader }.forEach { unregisterActivityLifecycleCallbacks(it) }

    /** Mémoire basse : le cache d'images (24 à 48 Mo) est vidé avant que le système ne tue l'appli. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            Log.i(TAG, "onTrimMemory($level) : cache d'images vidé")
            runCatching { SingletonImageLoader.get(this).memoryCache?.clear() }
        }
    }

    /**
     * Images : même client HTTP que les extensions (DNS Cloudflare) avec un User-Agent de
     * navigateur (Wikimedia refuse celui d'OkHttp : 1 200 logos de chaînes), plus le SVG.
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader {
        val client = app.baseClient.newBuilder()
            .addInterceptor { chain ->
                val req = chain.request()
                chain.proceed(
                    if (req.header("User-Agent") != null) req
                    else req.newBuilder().header("User-Agent", USER_AGENT).build()
                )
            }
            // Serveur d'images injoignable depuis ce réseau : relais (affiches vides sinon).
            .addInterceptor(com.missax.core.net.ImageRelay)
            .build()
        // Cache d'images en mémoire borné : avec largeHeap, Coil le laisserait grossir jusqu'à
        // ~100 Mo (objectif PSS < 250 Mo après tous les univers, section 15).
        val cacheMb = if (com.missax.core.Prefs.lightDevice) 24L else 48L
        return ImageLoader.Builder(context)
            .memoryCache { coil3.memory.MemoryCache.Builder().maxSizeBytes(cacheMb * 1024 * 1024).build() }
            // Box 1 Go : images sans transparence en RGB_565 (2 octets par pixel au lieu de 4). Avant Android 8,
            // les images comptent dans le tas Java : c'est là que l'appli manque de mémoire.
            .allowRgb565(com.missax.core.Prefs.lightDevice)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { client }))
                add(SvgDecoder.Factory())
            }
            .build()
    }

    companion object {
        const val TAG = "MissaX"

        /** Tâches de fond de l'application (jamais GlobalScope). */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}

/** Garde la dernière erreur fatale (et l'extension en cours de chargement) pour le diagnostic. */
private class CrashLog(
    private val app: XApp,
    private val next: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {
    override fun uncaughtException(t: Thread, e: Throwable) {
        runCatching {
            app.filesDir.resolve("last_error").printWriter().use { out ->
                out.println(com.missax.core.account.CrashReports.SCREEN_PREFIX + (com.missax.core.account.CrashReports.screen ?: ""))
                out.println("Extension en cours de chargement : ${Extensions.currentlyLoading ?: "aucune"}")
                e.printStackTrace(out)
            }
        }
        next?.uncaughtException(t, e)
    }
}
