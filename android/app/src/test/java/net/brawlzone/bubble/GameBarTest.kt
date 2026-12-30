package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Test

/** 2.7: the stats bar's season record, and the draft reader's recap. */
class GameBarTest {
    private val min = 60_000L

    private fun b(at: Long, win: Boolean, bid: Int = 7, map: String = "Hideout") = Tally.Battle(at, win, "X", bid = bid, mapKey = map)
    private fun d(at: Long, mine: Int?, best: List<Int>) = DraftLog.Row(at, "Hideout", mine, listOf(7, 8, 9), listOf(1, 2, 3), 0.5, best)

    @Test
    fun theSeasonAddsOnlyGamesTheSiteHadNotSeen() {
        val battles = listOf(b(100, true), b(200, false), b(300, true), b(400, false))
        assertEquals(GameBar.Record(11, 10), GameBar.season(19, 10, 200, battles))
        assertEquals(GameBar.Record(10, 9), GameBar.season(19, 10, 400, battles))
    }

    @Test
    fun theWayRunsFromOneRankToTheNext() {
        assertEquals(0f, GameBar.way(2000))
        assertEquals(0.91f, GameBar.way(1955), 0.001f)
        assertEquals(0.11f, GameBar.way(2055), 0.001f)
        assertEquals(1f, GameBar.way(12000))
    }

    @Test
    fun theFormIsTodaysGamesInOrder() {
        assertEquals(listOf(false, true, true), GameBar.form(listOf(b(400, true), b(300, true), b(200, false), b(100, true)), 200))
    }

    @Test
    fun theRecapCountsEndedDraftsAndItsOwnPicks() {
        val rows = listOf(d(60 * min, 7, listOf(7)), d(40 * min, 7, listOf(5)), d(20 * min, 7, listOf(7, 5)), d(0, 7, emptyList()))
        val battles = listOf(b(64 * min, true), b(44 * min, true), b(24 * min, false))
        assertEquals(DraftLog.Recap(4, 3, 2, 2, 1), DraftLog.recap(rows, battles))
    }

    @Test
    fun aLongBreakEndsAStretch() {
        val rows = listOf(d(200 * min, 7, emptyList()), d(190 * min, 7, emptyList()), d(100 * min, 7, emptyList()), d(95 * min, 7, emptyList()))
        assertEquals(2, DraftLog.latest(rows).size)
        assertEquals(1, DraftLog.latest(rows.takeLast(1)).size)
        assertEquals(0, DraftLog.latest(emptyList()).size)
    }
}
