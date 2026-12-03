package com.missax.core.live

import androidx.compose.runtime.mutableStateOf
import com.missax.core.Prefs

/**
 * Ce que l'utilisateur fait des chaînes : favoris, récentes, dernière chaîne, et l'état de
 * chaque flux (« Souvent indisponible » après plusieurs échecs sans réussite).
 */
object Channels {
    private const val FAV = "tv_favorites"
    private const val RECENT = "tv_recent"
    private const val LAST = "tv_last"
    private const val HEALTH = "tv_health"

    /** Favoris, récentes et dernière chaîne sont propres au profil ; l'état des flux est commun. */
    private fun load(key: String) = Prefs.getString(if (key == HEALTH) key else com.missax.core.Profiles.key(key))
        ?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
    private fun put(key: String, v: String) = Prefs.putString(com.missax.core.Profiles.key(key), v)

    val favorites = mutableStateOf<Set<String>>(emptySet())
    val recent = mutableStateOf<List<String>>(emptyList())
    val last = mutableStateOf<String?>(null)
    /** url -> (échecs, réussites) */
    private val health = HashMap<String, Pair<Int, Int>>()
    val unreliable = mutableStateOf<Set<String>>(emptySet())
    private var loaded = false

    fun ensure() {
        if (loaded) return
        loaded = true
        favorites.value = load(FAV).toSet()
        recent.value = load(RECENT)
        last.value = load(LAST).firstOrNull()
        load(HEALTH).forEach { line ->
            val parts = line.split('\t')
            if (parts.size == 3) health[parts[0]] = (parts[1].toIntOrNull() ?: 0) to (parts[2].toIntOrNull() ?: 0)
        }
        unreliable.value = computeUnreliable()
    }

    /** Changement de profil : favoris et récentes du nouveau profil. */
    fun reload() {
        loaded = false
        ensure()
    }

    fun isFavorite(ch: Channel) = ch.url in favorites.value

    fun toggleFavorite(ch: Channel) {
        ensure()
        favorites.value = if (ch.url in favorites.value) favorites.value - ch.url else favorites.value + ch.url
        put(FAV, favorites.value.joinToString("\n"))
    }

    fun watched(ch: Channel) {
        ensure()
        recent.value = (listOf(ch.url) + recent.value.filter { it != ch.url }).take(40)
        last.value = ch.url
        put(RECENT, recent.value.joinToString("\n"))
        put(LAST, ch.url)
    }

    fun result(ch: Channel, ok: Boolean) {
        ensure()
        val (f, s) = health[ch.url] ?: (0 to 0)
        health[ch.url] = if (ok) f to (s + 1) else (f + 1) to s
        if (health.size > 3000) health.keys.take(500).forEach { health.remove(it) }
        unreliable.value = computeUnreliable()
        Prefs.putString(HEALTH, health.entries.joinToString("\n") { "${it.key}\t${it.value.first}\t${it.value.second}" })
    }

    private fun computeUnreliable() = health.filter { (_, v) -> v.first >= 2 && v.first > v.second * 2 }.keys.toSet()
}
