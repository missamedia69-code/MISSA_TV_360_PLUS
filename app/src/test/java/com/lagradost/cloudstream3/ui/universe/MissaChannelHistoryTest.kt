package com.lagradost.cloudstream3.ui.universe

import org.junit.Assert.assertEquals
import org.junit.Test

/** Chaînes récentes et « souvent indisponibles » (4.9.8). */
class MissaChannelHistoryTest {
    @Test
    fun recentPutsChannelFirstWithoutDuplicates() {
        assertEquals(listOf("b", "a", "c"), MissaChannelHistory.pushRecent(listOf("a", "b", "c"), "b", 12))
        assertEquals(listOf("d", "a"), MissaChannelHistory.pushRecent(listOf("a", "b", "c"), "d", 2))
    }

    @Test
    fun failuresCountUpThenResetWhenOld() {
        val day = 24L * 60 * 60 * 1000
        val first = MissaChannelHistory.nextFailure(null, 10 * day)
        assertEquals(1, first.first)
        val second = MissaChannelHistory.nextFailure(first, 11 * day)
        assertEquals(2, second.first)
        // Plus de 4 jours sans nouvel échec : on repart de 1.
        assertEquals(1, MissaChannelHistory.nextFailure(second, 20 * day).first)
    }
}
