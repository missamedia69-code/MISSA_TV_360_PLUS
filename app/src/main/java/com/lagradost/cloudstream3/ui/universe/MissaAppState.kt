package com.lagradost.cloudstream3.ui.universe

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.NetworkInfo
import android.os.Build
import android.os.Bundle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import java.util.concurrent.atomic.AtomicInteger

/**
 * 4.9.5 : l'application est-elle à l'écran, et a-t-elle le droit d'utiliser le réseau ?
 *
 * Rapport sur téléphone : le catalogue continuait de se charger écran éteint (40 extensions,
 * processeur à 317 %). Android coupait alors le réseau de l'application (économie d'énergie)
 * et chaque extension interrogée à ce moment-là échouait, sans être réessayée au retour.
 * Le chargement attend maintenant que l'application revienne à l'écran, et une extension qui
 * a échoué pendant que l'application était cachée (ou sans réseau) est réessayée une fois.
 */
object MissaAppState {

    private val startedActivities = AtomicInteger(0)
    private val _foreground = MutableStateFlow(false)
    val foreground: StateFlow<Boolean> = _foreground

    /** Augmente à chaque passage en arrière-plan : une tâche qui l'a vu changer a été dérangée. */
    @Volatile
    var backgroundEpoch: Int = 0
        private set

    /** Sans enregistrement (cas imprévu), on se comporte comme avant : jamais d'attente. */
    @Volatile
    private var registered = false

    val isForeground: Boolean get() = !registered || _foreground.value

    fun register(app: Application) {
        if (registered) return
        registered = true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) {
                if (startedActivities.incrementAndGet() > 0) _foreground.value = true
            }

            override fun onActivityStopped(activity: Activity) {
                if (startedActivities.decrementAndGet() <= 0) {
                    startedActivities.set(0)
                    backgroundEpoch++
                    _foreground.value = false
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** Réseau utilisable par CETTE application (Android peut le bloquer écran éteint). */
    fun hasUsableNetwork(context: Context?): Boolean {
        val cm = context?.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        return runCatching {
            @Suppress("DEPRECATION")
            val info = cm.activeNetworkInfo
            @Suppress("DEPRECATION")
            if (info?.detailedState == NetworkInfo.DetailedState.BLOCKED) return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val net = cm.activeNetwork ?: return false
                val caps = cm.getNetworkCapabilities(net) ?: return false
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                @Suppress("DEPRECATION")
                info?.isConnected == true
            }
        }.getOrDefault(true)
    }

    /**
     * Attend que l'application soit à l'écran avec un réseau utilisable. Le réseau est revérifié
     * toutes les 2 s (30 s au plus : au-delà on continue, l'échec sera simplement constaté).
     */
    suspend fun awaitForegroundAndNetwork(context: Context?) {
        if (!registered) return
        if (!_foreground.value) foreground.first { it }
        var waited = 0
        while (!hasUsableNetwork(context) && waited < 15) {
            delay(2_000)
            waited++
            if (!_foreground.value) foreground.first { it }
        }
    }
}
