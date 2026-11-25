package com.lagradost.cloudstream3.ui.universe

import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey

/**
 * 4.9.5 : extensions dont la page d'accueil échoue à chaque fois (Yakmov 4 sur 4 sur
 * téléphone et 5 sur 5 sur box, délais dépassés de 14 s…).
 *
 * Avant, chacune était réinterrogée à chaque chargement du catalogue : 14 s de délai, une
 * place parmi les requêtes simultanées et du processeur pour rien. Maintenant, après
 * 2 échecs de suite, l'extension est mise de côté pendant un temps qui grandit avec les
 * échecs (2 h, puis 6 h, puis 24 h). Elle n'est jamais retirée : passé ce délai elle est
 * réessayée, et une seule réussite efface tout. « Tirer pour actualiser » réessaie tout.
 *
 * Seuls les échecs « propres » comptent : application à l'écran et réseau disponible du début
 * à la fin de la demande (pas ceux causés par la mise en veille).
 */
object MissaMainPageHealth {

    private const val FOLDER = "missa_mainpage_health_v1"
    private const val MIN_FAILURES = 2

    /** [échecs de suite, heure du dernier échec en minutes]. */
    private fun read(apiName: String): LongArray =
        runCatching { getKey<LongArray>(FOLDER, apiName) }.getOrNull()?.takeIf { it.size == 2 }
            ?: longArrayOf(0L, 0L)

    fun recordSuccess(apiName: String) {
        if (read(apiName)[0] == 0L) return
        runCatching { setKey(FOLDER, apiName, longArrayOf(0L, 0L)) }
    }

    fun recordFailure(apiName: String, nowMs: Long = System.currentTimeMillis()) {
        val v = read(apiName)
        runCatching { setKey(FOLDER, apiName, longArrayOf(v[0] + 1, nowMs / 60_000L)) }
    }

    private fun pauseMs(failures: Long): Long = when {
        failures < MIN_FAILURES -> 0L
        failures == 2L -> 2L * 3_600_000L
        failures == 3L -> 6L * 3_600_000L
        else -> 24L * 3_600_000L
    }

    /** Vrai si l'extension est mise de côté en ce moment. */
    fun shouldSkip(apiName: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        val v = read(apiName)
        val pause = pauseMs(v[0])
        if (pause == 0L) return false
        val lastMs = v[1] * 60_000L
        return nowMs in lastMs until lastMs + pause
    }
}
