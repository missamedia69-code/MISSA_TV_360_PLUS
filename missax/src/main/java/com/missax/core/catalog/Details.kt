package com.missax.core.catalog

import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Fiches complètes (LoadResponse) des extensions, gardées en mémoire (carrousel, fiche). */
object Details {
    private const val MAX = 60
    private val cache = object : LinkedHashMap<String, LoadResponse>(MAX, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LoadResponse>) = size > MAX
    }

    fun api(item: XItem): MainAPI? = APIHolder.getApiFromNameNull(item.apiName)
        ?: com.missax.core.plugins.Extensions.loadForApi(item.apiName)

    /**
     * Comme [api], hors du fil de l'interface : sur box, l'extension est rechargée depuis le disque
     * (environ 3 s), ce qui figeait l'écran. À utiliser partout dans l'interface.
     */
    suspend fun resolve(item: XItem): MainAPI? = withContext(Dispatchers.IO) { api(item) }

    /** Fiches oubliées (elles retiennent les classes de leur extension). */
    fun clear() = synchronized(cache) { cache.clear() }

    fun cached(item: XItem): LoadResponse? = synchronized(cache) { cache[item.apiName + item.url] }

    suspend fun load(item: XItem, timeoutMs: Long = 30_000): LoadResponse? {
        cached(item)?.let { return it }
        val api = resolve(item) ?: return null
        val data = withContext(Dispatchers.IO) {
            withTimeoutOrNull(timeoutMs) { runCatching { api.load(item.url) }.getOrNull() }
        } ?: return null
        synchronized(cache) { cache[item.apiName + item.url] = data }
        return data
    }
}
