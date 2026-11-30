package com.lagradost.cloudstream3.ui.search

import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.ui.universe.CachedCatalogSearchResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rangée « Meilleurs résultats » de la recherche (4.9.8). */
class MissaSearchMergeTest {

    private fun item(name: String, api: String, type: TvType = TvType.Movie) = CachedCatalogSearchResponse(
        name = name, url = "https://exemple.test/$api/${name.hashCode()}", apiName = api,
        type = type, posterUrl = null, year = null
    )

    @Test
    fun sameTitleFromSeveralExtensionsAppearsOnce() {
        val rows = listOf(
            listOf(item("Spider-Man", "A"), item("Spider-Man 2", "A")),
            listOf(item("Spider Man", "B"), item("Spider-Man: No Way Home", "B")),
            listOf(item("SPIDER-MAN", "C")),
        )
        val best = MissaSearchMerge.bestResults(rows, "spider-man")
        assertEquals(3, best.size)
        assertEquals("Spider-Man", best.first().name)
        assertEquals("A", best.first().apiName)
    }

    @Test
    fun movieAndSeriesOfSameNameAreKept() {
        val rows = listOf(
            listOf(item("Arcane", "A", TvType.Movie)),
            listOf(item("Arcane", "B", TvType.TvSeries)),
        )
        assertEquals(2, MissaSearchMerge.bestResults(rows, "arcane").size)
    }

    @Test
    fun closestTitlesFirst() {
        val rows = listOf(
            listOf(item("Le retour de Batman", "A"), item("Batman", "A")),
            listOf(item("Batman Begins", "B")),
        )
        val names = MissaSearchMerge.bestResults(rows, "batman").map { it.name }
        assertEquals(listOf("Batman", "Batman Begins", "Le retour de Batman"), names)
    }

    @Test
    fun noRowWhenOnlyOneExtensionAnswered() {
        assertTrue(MissaSearchMerge.bestResults(listOf(listOf(item("X", "A"))), "x").isEmpty())
    }

    @Test
    fun accentsAndPunctuationIgnored() {
        assertEquals("les miserables", MissaSearchMerge.normalize("Les Misérables !"))
        assertEquals(0, MissaSearchMerge.closeness("Amélie", "amelie"))
    }
}
