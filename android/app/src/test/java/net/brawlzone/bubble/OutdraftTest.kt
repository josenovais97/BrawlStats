package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class OutdraftTest {
    private val ids = (1..12).toList()
    /** Brawler 12 wins most here and 1 least; 1 beats 12 by twelve points and nobody else matters. */
    private val board = Outdraft.Board("bounty", "Hideout", "Hideout", null, ids, ids.associateWith { 0.44 + it * 0.01 })
    private val data = Outdraft.Data(
        "masters", emptyMap(), emptyMap(), listOf(board), emptyMap(), ids.withIndex().associate { (i, id) -> id to i },
        Array(12) { r -> IntArray(12) { c -> if (r == 0 && c == 11) 120 else if (r == 11 && c == 0) -120 else 0 } },
    )

    @Test
    fun evenTeamsAreEvenAndTheSidesAddUp() {
        assertEquals(0.5, Outdraft.chance(data, board, listOf(5), listOf(5)), 1e-9)
        val a = Outdraft.chance(data, board, listOf(10, 9, 8), listOf(4, 3, 2))
        assertTrue(a > 0.6)
        assertEquals(1.0, a + Outdraft.chance(data, board, listOf(4, 3, 2), listOf(10, 9, 8)), 1e-9)
    }

    @Test
    fun aCounterMovesTheScore() {
        assertTrue(Outdraft.chance(data, board, listOf(1), listOf(12)) > 0.5)
        assertEquals(0.57, Outdraft.worth(data, board, 1, listOf(12)), 1e-9)
    }

    @Test
    fun ranksPickInRankedOrder() {
        assertEquals(listOf(true, false, false, true, true, false), Outdraft.order(true))
        assertEquals(listOf(false, true, true, false, false, true), Outdraft.order(false))
    }

    @Test
    fun mastersThinksOfTheAnswer() {
        // 12 is the strongest here, but 1 is still open and beats it: Masters leaves it alone, whatever the dice say.
        for (seed in 1..20) {
            val first = Outdraft.pick(data, board, "masters", emptyList(), emptyList(), ids, 3, Random(seed))
            assertTrue("$first", first == 11 || first == 10)
            // With nothing left to answer it, the last pick is one of the two best.
            val last = Outdraft.pick(data, board, "masters", listOf(5, 6), listOf(7, 8, 9), listOf(2, 3, 12), 0, Random(seed))
            assertTrue("$last", last == 12 || last == 3)
        }
    }

    @Test
    fun bansComeFromTheStrongest() {
        val bans = Outdraft.ban(board, "masters", Random(4))
        assertEquals(3, bans.distinct().size)
        assertTrue(bans.all { it >= 8 })
    }

    @Test
    fun theBestSwapIsNamedOrThereWasNone() {
        val b = Outdraft.better(data, board, listOf(2, 9, 10), listOf(5, 6, 7), listOf(3, 11))!!
        assertEquals(2 to 11, b.out to b.into)
        assertNull(Outdraft.better(data, board, listOf(10, 11, 12), listOf(5, 6, 7), listOf(2, 3)))
    }
}
