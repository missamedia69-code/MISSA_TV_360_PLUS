package com.missax.core.search

import android.util.Log
import com.missax.core.catalog.XItem
import com.missax.core.live.Channel
import com.missax.core.live.LiveTv
import com.missax.core.plugins.Extensions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

/** Recherche unique : toutes les extensions + les chaînes TV, résultats au fil de l'eau. */
object Search {
    private const val TAG = "MissaXSearch"

    data class Results(
        val channels: List<Channel> = emptyList(),
        /** Résultats par source, dans l'ordre d'arrivée. */
        val bySource: List<Pair<String, List<XItem>>> = emptyList(),
        val pending: Int = 0,
    )

    /** Tout le travail (filtre des chaînes, extensions) se fait hors du fil de l'interface. */
    fun search(query: String): Flow<Results> = channelFlow {
        val q = query.trim()
        if (q.length < 2) { send(Results()); return@channelFlow }
        val needle = XItem.normalize(q)
        val channels = LiveTv.state.value.channels
            .filter { XItem.normalize(it.name).contains(needle) }.take(40)
        val providers = Extensions.state.value.providers.filter { it.name != "NONE" }
        var current = Results(channels, emptyList(), providers.size)
        send(current)
        val lock = Any()
        val semaphore = Semaphore(if (com.missax.core.Prefs.lightDevice) 4 else 8) // box 1 Go : 4
        coroutineScope {
            providers.forEach { api ->
                launch {
                    val items = semaphore.withPermit {
                        withTimeoutOrNull(20_000) {
                            runCatching { api.search(q, 1)?.items }
                                .onFailure { Log.w(TAG, "${api.name} : $it") }.getOrNull()
                        }
                    }.orEmpty().map { XItem.from(it) }
                    val next = synchronized(lock) {
                        current = current.copy(
                            bySource = if (items.isEmpty()) current.bySource else current.bySource + (api.name to items),
                            pending = current.pending - 1,
                        )
                        current
                    }
                    send(next)
                }
            }
        }
    }.flowOn(Dispatchers.IO)
}
