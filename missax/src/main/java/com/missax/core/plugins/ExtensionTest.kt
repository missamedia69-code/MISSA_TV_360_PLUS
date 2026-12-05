package com.missax.core.plugins

import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.missax.core.player.PlayMeta
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * « Tester » une source (section 19) : accueil, recherche, lien vidéo. Chaque étape a son
 * propre délai ; le résultat dit ce qui marche (✓) et l'erreur de ce qui échoue (✗).
 */
object ExtensionTest {
    enum class Step { HOME, SEARCH, LINK }

    data class Result(val step: Step, val ok: Boolean, val detail: String)

    private const val STEP_MS = 25_000L

    suspend fun run(api: MainAPI, onStep: (Result) -> Unit) = withContext(Dispatchers.IO) {
        var sample: SearchResponse? = null

        // 1. Accueil : première rangée de la page d'accueil.
        if (api.hasMainPage && api.mainPage.isNotEmpty()) {
            val r = attempt(Step.HOME) {
                val section = api.mainPage.first()
                val page = api.getMainPage(1, MainPageRequest(section.name, section.data, section.horizontalImages))
                val items = page?.items?.flatMap { it.list }.orEmpty()
                sample = items.firstOrNull()
                if (items.isEmpty()) error("aucun titre") else "${items.size} titres"
            }
            onStep(r)
        } else onStep(Result(Step.HOME, true, "pas de page d'accueil"))

        // 2. Recherche : le premier titre de l'accueil, sinon un mot courant.
        val query = sample?.name?.split(' ')?.take(2)?.joinToString(" ")?.ifBlank { null } ?: "love"
        onStep(attempt(Step.SEARCH) {
            val results = api.search(query, 1)?.items.orEmpty()
            if (sample == null) sample = results.firstOrNull()
            if (results.isEmpty()) error("aucun résultat pour « $query »") else "${results.size} résultats pour « $query »"
        })

        // 3. Lien vidéo : fiche du titre trouvé, puis ses liens.
        val item = sample
        if (item == null) {
            onStep(Result(Step.LINK, false, "aucun titre à essayer"))
            return@withContext
        }
        onStep(attempt(Step.LINK) {
            val data = api.load(item.url) ?: error("fiche illisible")
            val ep = PlayMeta.episodesOf(data).firstOrNull() ?: error("aucun épisode")
            var links = 0
            api.loadLinks(ep.data, false, {}) { links++ }
            if (links == 0) error("aucun lien pour « ${item.name} »") else "$links liens pour « ${item.name} »"
        })
    }

    private suspend fun attempt(step: Step, block: suspend () -> String): Result =
        runCatching { withTimeout(STEP_MS) { block() } }.fold(
            onSuccess = { Result(step, true, it) },
            onFailure = { Result(step, false, (it.message ?: it.javaClass.simpleName).take(200)) },
        )
}
