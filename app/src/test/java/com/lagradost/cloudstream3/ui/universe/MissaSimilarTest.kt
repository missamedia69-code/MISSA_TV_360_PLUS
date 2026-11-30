package com.lagradost.cloudstream3.ui.universe

import com.lagradost.cloudstream3.TvType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Repli des « Contenus similaires » de la fiche (4.9.8). */
class MissaSimilarTest {

    private fun entry(name: String, type: TvType, tags: List<String>) = UnifiedCatalogEntry(
        dedupKey = name,
        primary = CachedCatalogSearchResponse(
            name = name, url = "https://exemple.test/${name.hashCode()}", apiName = "A",
            type = type, posterUrl = null
        ),
        sources = emptyList(),
        effectiveType = type,
        sectionHints = emptySet(),
        isHorizontalHint = false,
        universes = emptySet(),
        cachedTags = tags,
    )

    private val catalog = listOf(
        entry("Horizon Rouge", TvType.Movie, listOf("Action", "Guerre")),
        entry("La Promesse", TvType.Movie, listOf("Romance")),
        entry("Code Zéro", TvType.Movie, listOf("Action", "Thriller", "Policier")),
        entry("Les Gardiens", TvType.TvSeries, listOf("Action", "Thriller")),
        entry("Nuit Blanche", TvType.Movie, listOf("Thriller", "Policier")),
    )

    @Test
    fun mostSharedThemesFirstSameKindOnlyAndNotItself() {
        val names = MissaSimilar.fromCatalog(catalog, "Nuit Blanche", TvType.Movie, listOf("Thriller", "Policier"))
            .map { it.name }
        assertEquals(listOf("Code Zéro"), names)
    }

    @Test
    fun seriesGetSeries() {
        val names = MissaSimilar.fromCatalog(catalog, "Autre série", TvType.TvSeries, listOf("action"))
            .map { it.name }
        assertEquals(listOf("Les Gardiens"), names)
    }

    @Test
    fun withoutKnownThemesSameKindInCatalogOrder() {
        val names = MissaSimilar.fromCatalog(catalog, "Inconnu", TvType.Movie, emptyList(), limit = 2)
            .map { it.name }
        assertEquals(listOf("Horizon Rouge", "La Promesse"), names)
    }

    @Test
    fun emptyCatalogGivesNothing() {
        assertTrue(MissaSimilar.fromCatalog(emptyList(), "X", TvType.Movie, listOf("Action")).isEmpty())
    }
}
