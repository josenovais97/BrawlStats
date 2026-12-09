package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetsTest {
    private val min = 60_000L

    private fun g(at: Long, win: Boolean, map: String, rk: Int = 17, brawler: String = "Bull") =
        Tally.Battle(at * min, win, brawler, mode = "gemGrab", map = map, mapKey = map, rk = rk)

    @Test
    fun groupsAMythicSessionLikeTheSamplersGames() {
        // 2026-12-07, a Legendary player (times in minutes): L-W-W, then 2-0, then 0-2.
        val games = listOf(
            g(0, false, "Double Swoosh"), g(2, true, "Double Swoosh"), g(4, true, "Double Swoosh"),
            g(11, true, "Hot Potato"), g(13, true, "Hot Potato"),
            g(17, false, "Layer Cake"), g(19, false, "Layer Cake"),
        )
        val sets = Sets.group(games)
        assertEquals(listOf(3, 2, 2), sets.map { it.games.size })
        assertTrue(sets[0].won && sets[0].comeback)
        assertTrue(sets[1].sweep)
        assertFalse(sets[2].won)
        val s = Sets.summary(sets)
        assertEquals(3, s.sets)
        assertEquals(2, s.won)
        assertEquals(1, s.deciders)
        assertEquals(1, s.decidersWon)
    }

    @Test
    fun aDecidedSetNeverTakesTheNextGameOnTheSameMap() {
        val sets = Sets.group(listOf(g(0, true, "Hot Potato"), g(2, true, "Hot Potato"), g(5, true, "Hot Potato"), g(7, false, "Hot Potato")))
        assertEquals(listOf(2, 2), sets.map { it.games.size })
    }

    @Test
    fun belowMythicEveryGameIsItsOwnMatch() {
        val sets = Sets.group(listOf(g(0, true, "Sneaky Fields", rk = 10), g(3, true, "Sneaky Fields", rk = 10)))
        assertEquals(2, sets.size)
        assertFalse(sets[0].bo3)
        assertTrue(sets[0].decided && sets[0].won)
        assertEquals(0, Sets.summary(sets).sets)
    }

    @Test
    fun aLongBreakOrAnotherMapStartsANewSet() {
        val sets = Sets.group(listOf(g(0, true, "Center Stage"), g(20, true, "Center Stage"), g(22, false, "Belle's Rock")))
        assertEquals(3, sets.size)
    }

    @Test
    fun oldRowsWithoutATierStillGroupByMapAndTime() {
        val sets = Sets.group(listOf(g(0, false, "Hideout", rk = 0), g(2, true, "Hideout", rk = 0), g(4, true, "Hideout", rk = 0)))
        assertEquals(1, sets.size)
        assertTrue(sets[0].won)
    }

    @Test
    fun sessionsSplitOnAFortyFiveMinuteBreak() {
        val s = Sets.sessions(listOf(g(0, true, "A"), g(30, true, "B"), g(80, false, "C")))
        assertEquals(listOf(2, 1), s.map { it.size })
    }
}
