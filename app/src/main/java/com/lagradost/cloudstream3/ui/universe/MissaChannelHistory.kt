package com.lagradost.cloudstream3.ui.universe

import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey

/**
 * 4.9.8 : ce que l'appareil sait des chaînes de TV en direct, gardé sur l'appareil seulement.
 *
 * - Chaînes récentes : les dernières ouvertes, pour l'onglet « Récentes » et « Reprendre ».
 * - Chaînes souvent indisponibles : une chaîne dont TOUTES les sources ont échoué plusieurs
 *   fois de suite sur cet appareil passe en fin de liste, marquée « souvent indisponible ».
 *   Elle n'est jamais retirée (une chaîne coupée un soir peut revenir le lendemain, et la
 *   vérification hebdomadaire du dépôt ne voit pas ce que voit l'Afrique) ; la première
 *   lecture réussie efface son compteur.
 */
object MissaChannelHistory {
    private const val RECENT_KEY = "missa_live_recent_v1"
    private const val FAIL_KEY = "missa_live_fail_v1"
    private const val MAX_RECENT = 12
    /** Échecs complets d'affilée à partir desquels la chaîne passe en fin de liste. */
    const val FAIL_THRESHOLD = 3
    /** Un échec plus vieux que cela ne compte plus. */
    private const val FAIL_MEMORY_MS = 4L * 24 * 60 * 60 * 1000

    fun key(ch: MissaLiveTv.Channel): String = ch.mergeKey ?: ch.url

    // ---------------------------------------------------------------- récentes

    fun recentKeys(): List<String> = runCatching { getKey<Array<String>>(RECENT_KEY)?.toList() }.getOrNull().orEmpty()

    fun noteOpened(ch: MissaLiveTv.Channel) {
        runCatching { setKey(RECENT_KEY, pushRecent(recentKeys(), key(ch), MAX_RECENT).toTypedArray()) }
    }

    /** La chaîne en tête, sans doublon, au plus [max]. Fonction PURE. */
    internal fun pushRecent(current: List<String>, key: String, max: Int): List<String> =
        (listOf(key) + current.filter { it != key }).take(max)

    // ---------------------------------------------------------------- indisponibles

    private fun failures(): Map<String, Pair<Int, Long>> = runCatching {
        getKey<Array<String>>(FAIL_KEY)?.mapNotNull { line ->
            val parts = line.split('\u0001')
            if (parts.size != 3) null else parts[0] to (parts[1].toInt() to parts[2].toLong())
        }?.toMap()
    }.getOrNull().orEmpty()

    private fun save(map: Map<String, Pair<Int, Long>>) {
        runCatching {
            setKey(FAIL_KEY, map.entries.take(300).map { "${it.key}\u0001${it.value.first}\u0001${it.value.second}" }.toTypedArray())
        }
    }

    fun recordAllSourcesFailed(channelKey: String, now: Long = System.currentTimeMillis()) {
        val map = failures().toMutableMap()
        map[channelKey] = nextFailure(map[channelKey], now)
        save(map)
    }

    fun recordPlaying(channelKey: String) {
        val map = failures()
        if (channelKey in map) save(map - channelKey)
    }

    /** Compteur après un nouvel échec : remis à 1 si le précédent est trop vieux. Fonction PURE. */
    internal fun nextFailure(previous: Pair<Int, Long>?, now: Long): Pair<Int, Long> =
        if (previous == null || now - previous.second > FAIL_MEMORY_MS) 1 to now else (previous.first + 1) to now

    /** Clés des chaînes souvent indisponibles en ce moment. */
    fun oftenUnavailable(now: Long = System.currentTimeMillis()): Set<String> =
        failures().filter { (_, v) -> v.first >= FAIL_THRESHOLD && now - v.second <= FAIL_MEMORY_MS }.keys
}
