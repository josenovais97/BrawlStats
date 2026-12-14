package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class RecordsTest {
    private val hour = 3_600_000L
    // 2026-12-01 00:00 UTC.
    private val start = 1_796_083_200_000L

    private fun me(brawler: Int) = Battles.Player(brawler, "Me", "#ME", 0, 0, 1, 0, 0, 0, 0, 0, true, false)

    private fun g(h: Long, win: Boolean?, brawler: Int = 1) = Battles.Game(
        t = "t$h", at = start + h * hour, ranked = true, win = win, place = 0, mode = "gemGrab", map = "m",
        seconds = 120, trophies = null, counts = null, mine = listOf(me(brawler)), foes = emptyList(),
        bansMine = emptyList(), bansFoes = emptyList(), bansBoth = emptyList(),
    )

    @Test
    fun theLongestRunOfWinsSkipsDraws() {
        val r = BattleSums.records(listOf(g(0, true), g(1, true), g(2, null), g(3, true), g(4, false), g(5, true)), ZoneOffset.UTC)
        assertEquals(3, r.streak)
        assertEquals(start + 3 * hour, r.streakEnd)
    }

    @Test
    fun daysAndTheBestBrawler() {
        val games = (0 until 6).map { g(it.toLong(), it != 0, brawler = 7) } + // Dec 1: 5-1 with 7
            (0 until 9).map { g(24 + it.toLong(), it % 3 == 0, brawler = 7) } + // Dec 2: 3-6 with 7
            (0 until 15).map { g(48 + it.toLong(), it % 2 == 1, brawler = 9) } // Dec 3: 7-8 with 9
        val r = BattleSums.records(games, ZoneOffset.UTC)
        assertEquals(LocalDate.of(2026, 12, 3), r.busiest?.first)
        assertEquals(LocalDate.of(2026, 12, 1), r.bestDay?.first)
        assertEquals(7, r.bestBrawler?.first)
        assertEquals(15, r.bestBrawler?.second?.games)
        // Every game here is on map "m": 30 games, 15 wins.
        assertEquals("m", r.bestMap?.first)
        assertEquals(15, r.bestMap?.second?.wins)
    }

    @Test
    fun fewGamesMakeNoRecords() {
        val r = BattleSums.records(listOf(g(0, true)), ZoneOffset.UTC)
        assertFalse(r.any)
        assertNull(r.bestDay)
    }
}
