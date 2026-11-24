package com.lagradost.cloudstream3.ui.universe

import org.junit.Assert.assertEquals
import org.junit.Test

class MissaVideoQueueTest {

    private fun card(id: String) = DirectKidsSearchResponse(name = "Vidéo $id", url = "yt://$id")

    @Test
    fun `chosen video first, then the rest of its row, then the videos before it`() {
        val row = listOf("a", "b", "c", "d").map(::card)
        val queue = DirectKidsPlayerManager.buildPlaybackQueue(card("c"), row)
        assertEquals(listOf("c", "d", "a", "b"), queue.map { it.url.removePrefix("yt://") })
    }

    @Test
    fun `no duplicates and works when the card is not in the list`() {
        val list = listOf("a", "b", "a", "x", "b").map(::card)
        val queue = DirectKidsPlayerManager.buildPlaybackQueue(card("z"), list)
        assertEquals(listOf("z", "a", "b", "x"), queue.map { it.url.removePrefix("yt://") })
    }

    @Test
    fun `queue is capped`() {
        val list = (1..200).map { card("v$it") }
        val queue = DirectKidsPlayerManager.buildPlaybackQueue(card("v1"), list)
        assertEquals(41, queue.size)
        assertEquals("yt://v1", queue.first().url)
        assertEquals("yt://v2", queue[1].url)
    }

    @Test
    fun `single card plays alone`() {
        val queue = DirectKidsPlayerManager.buildPlaybackQueue(card("solo"), emptyList())
        assertEquals(listOf("yt://solo"), queue.map { it.url })
    }
}
