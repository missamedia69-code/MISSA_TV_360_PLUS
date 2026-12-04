package com.missax

import android.util.Log
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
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

        // Client HTTP partagé avec les extensions (app.get / app.post).
        app.baseClient = buildDefaultClient(this)
        @Suppress("OPT_IN_USAGE")
        insecureApp.baseClient = buildDefaultClient(this, ignoreSSL = true)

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
            }.build()
        return ImageLoader.Builder(context)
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
