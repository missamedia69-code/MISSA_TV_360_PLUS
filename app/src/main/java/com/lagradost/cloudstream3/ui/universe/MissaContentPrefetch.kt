package com.lagradost.cloudstream3.ui.universe

import android.content.Context
import android.util.Log
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.ui.APIRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

/**
 * 4.9.8 : préparation des contenus au premier lancement (et quand la configuration des
 * extensions change), pendant l'écran de chargement.
 *
 * La page d'accueil de chaque extension réglée est téléchargée DEUX PAR DEUX, écrite sur
 * l'appareil (MissaMainPageCache) et aussitôt relâchée de la mémoire vive : même avec 40
 * extensions, la mémoire reste basse. Ensuite chaque univers lit ses copies depuis l'appareil
 * et s'affiche tout de suite, sans attendre le réseau.
 *
 * Jamais bloquant : [TOTAL_TIMEOUT_MS] au plus ; une extension lente ou en panne est
 * abandonnée après [PER_PROVIDER_TIMEOUT_MS] (l'univers la rechargera plus tard).
 */
object MissaContentPrefetch {
    private const val TAG = "MissaContentPrefetch"
    const val TOTAL_TIMEOUT_MS = 120_000L
    private const val PER_PROVIDER_TIMEOUT_MS = 15_000L
    /** Une copie plus récente que cela est gardée telle quelle. */
    private const val FRESH_MS = 6L * 60 * 60 * 1000

    /**
     * Prépare les copies manquantes ou anciennes. [onProgress] (fait, total) est appelé au fil
     * de l'eau. Renvoie le nombre de copies écrites.
     */
    suspend fun run(context: Context, onProgress: (done: Int, total: Int) -> Unit): Int = withContext(Dispatchers.IO) {
        val ctx = context.applicationContext
        val providers = APIHolder.apis.withLock {
            APIHolder.apis.filter { api ->
                api.hasMainPage &&
                    MissaExtensionGroups.hasAssignment(api) &&
                    !MissaExtensionGroups.isDisabled(api)
            }
        }.filter { api ->
            val age = MissaMainPageCache.ageMs(ctx, api.name)
            age == null || age > FRESH_MS
        }.sortedByDescending { MissaExtensionGroups.isPriority(it) }

        val total = providers.size
        if (total == 0) return@withContext 0
        val done = AtomicInteger(0)
        val written = AtomicInteger(0)
        onProgress(0, total)
        val semaphore = Semaphore(2)
        withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
            coroutineScope {
                providers.map { api ->
                    async {
                        semaphore.withPermit {
                            val items = withTimeoutOrNull(PER_PROVIDER_TIMEOUT_MS) {
                                runCatching {
                                    when (val r = APIRepository(api).getMainPage(1, null)) {
                                        is Resource.Success -> r.value.filterNotNull()
                                            .flatMap { page -> page.items }
                                            .flatMap { section ->
                                                section.list.map { item ->
                                                    MissaMainPageCache.Item(item, section.name, section.isHorizontalImages)
                                                }
                                            }
                                        else -> emptyList()
                                    }
                                }.getOrDefault(emptyList())
                            }.orEmpty()
                            if (items.isNotEmpty()) {
                                MissaMainPageCache.put(ctx, api.name, items, keepInMemory = false)
                                written.incrementAndGet()
                            }
                            onProgress(done.incrementAndGet(), total)
                        }
                    }
                }.awaitAll()
            }
        }
        Log.i(TAG, "Copies préparées : ${written.get()} sur $total")
        written.get()
    }
}
