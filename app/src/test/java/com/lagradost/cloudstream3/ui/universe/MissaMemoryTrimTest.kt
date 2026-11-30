package com.lagradost.cloudstream3.ui.universe

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Niveaux Android traduits par [MissaMemoryTrim.levelFor] (4.9.8). */
@Suppress("DEPRECATION")
class MissaMemoryTrimTest {
    @Test
    fun hiddenAppTrimsHalfThenEverything() {
        assertEquals(MissaMemoryTrim.Level.HIDDEN, MissaMemoryTrim.levelFor(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
        assertEquals(MissaMemoryTrim.Level.FULL, MissaMemoryTrim.levelFor(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND))
        assertEquals(MissaMemoryTrim.Level.FULL, MissaMemoryTrim.levelFor(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
    }

    @Test
    fun foregroundPressure() {
        assertNull(MissaMemoryTrim.levelFor(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
        assertEquals(MissaMemoryTrim.Level.HIDDEN, MissaMemoryTrim.levelFor(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
        assertEquals(MissaMemoryTrim.Level.FULL, MissaMemoryTrim.levelFor(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL))
    }
}
