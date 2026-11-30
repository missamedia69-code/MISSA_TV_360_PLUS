package com.lagradost.cloudstream3.ui.universe

import android.content.ComponentCallbacks2
import android.content.Context
import android.util.Log
import coil3.SingletonImageLoader
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Libère la mémoire quand Android le demande, surtout quand l'application passe en
 * arrière-plan.
 *
 * Rapports 4.9.7 : 14 arrêts « mémoire » sur 15 sont arrivés application cachée (importance
 * 400) : Android ferme d'abord les applications cachées qui occupent le plus de mémoire, et
 * MISSA TV gardait tout (images décodées, fiches lues, tris en cache) jusqu'à 300 Mo. En
 * vidant ces caches dès que l'écran est quitté, l'application cachée pèse beaucoup moins :
 * elle est fermée moins souvent, et le retour sur l'application la retrouve telle quelle.
 * Ce qui est vidé ici se recharge tout seul (les images depuis le disque, sans réseau).
 */
object MissaMemoryTrim {
    private const val TAG = "MissaMemoryTrim"

    /** Niveau de nettoyage demandé aux caches de l'application. */
    enum class Level {
        /** Écran quitté : on vide ce qui se reconstruit vite. */
        HIDDEN,
        /** Application cachée depuis un moment ou appareil à court de mémoire : on vide tout. */
        FULL
    }

    private val listeners = CopyOnWriteArrayList<(Level) -> Unit>()

    /** Un cache s'inscrit ici pour être vidé ; à retirer avec [unregister]. */
    fun register(listener: (Level) -> Unit) {
        listeners.add(listener)
    }

    fun unregister(listener: (Level) -> Unit) {
        listeners.remove(listener)
    }

    /** Traduit le niveau Android en [Level] ; null = rien à faire. Fonction PURE. */
    @Suppress("DEPRECATION")
    internal fun levelFor(androidLevel: Int): Level? = when {
        androidLevel >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> Level.FULL
        androidLevel >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> Level.HIDDEN
        // Application à l'écran mais appareil presque à court : on vide tout (les affiches
        // visibles se relisent depuis le disque) ; un peu juste : la moitié.
        androidLevel >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> Level.FULL
        androidLevel >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> Level.HIDDEN
        else -> null
    }

    /** Appelé par l'application (onTrimMemory / onLowMemory). */
    fun onTrim(context: Context, androidLevel: Int) {
        val level = levelFor(androidLevel) ?: return
        Log.i(TAG, "Trim $level (android level $androidLevel)")
        runCatching {
            val cache = SingletonImageLoader.get(context).memoryCache
            if (cache != null) {
                // Images affichées : moitié gardée quand on quitte juste l'écran (retour rapide),
                // tout vidé ensuite. Le cache disque reste : rien n'est retéléchargé.
                if (level == Level.FULL) cache.clear() else cache.trimToSize(cache.maxSize / 2)
            }
        }
        for (l in listeners) runCatching { l(level) }
    }
}
