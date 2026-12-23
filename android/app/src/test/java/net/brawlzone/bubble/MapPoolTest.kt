package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which maps the player is ready for, and who to learn next. */
class MapPoolTest {

    private val maps = listOf("A" to listOf(1, 2, 3), "B" to listOf(2, 4), "C" to listOf(4, 2), "D" to listOf(9), "E" to emptyList())

    @Test
    fun aMapIsReadyOnlyWithSomebodyTheyPlay() {
        val r = MapPool.read(maps, played = setOf(1, 9)) { it in setOf(1, 2, 4) }
        assertEquals(listOf(MapPool.State.READY, MapPool.State.OWNED, MapPool.State.OWNED, MapPool.State.NONE), r.spots.map { it.state })
        assertEquals(1, r.ready)
        // The played one leads.
        assertEquals(listOf(1, 2), r.spots.first().fits)
    }

    @Test
    fun whoAddsTheMostMapsComesFirstAndOwnedBeforeNot() {
        val r = MapPool.read(maps, played = setOf(1)) { it in setOf(1, 2, 4) }
        // 2 and 4 both add B and C, each first on one and second on the other; then D needs somebody new.
        assertEquals(listOf("B", "C"), r.learn[0].maps)
        assertTrue(r.learn[0].owned)
        assertEquals(9, r.learn[1].id)
        assertEquals(listOf("D"), r.learn[1].maps)
        assertFalse(r.learn[1].owned)
        assertEquals(2, r.learn.size)
    }

    @Test
    fun onlyTheTopOfAMapCounts() {
        val long = listOf("A" to (1..MapPool.TOP + 1).toList())
        assertEquals(MapPool.State.NONE, MapPool.read(long, emptySet()) { it == MapPool.TOP + 1 }.spots.first().state)
        assertEquals(MapPool.State.OWNED, MapPool.read(long, emptySet()) { it == MapPool.TOP }.spots.first().state)
    }

    @Test
    fun readyEverywhereLeavesNothingToLearn() {
        val r = MapPool.read(listOf("A" to listOf(1), "B" to listOf(1, 2)), setOf(1)) { true }
        assertEquals(2, r.ready)
        assertTrue(r.learn.isEmpty())
    }
}
