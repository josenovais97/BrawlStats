package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Test

class ClubTest {
    private fun club(n: Int, you: Int) = Club.Data("Club", (1..n).map { Club.Member("m$it", "P$it", 9000 - it, null, null) }, "m$you")

    @Test
    fun showsTheFirstFiveAndThePlayerBelow() {
        assertEquals(listOf(1, 2, 3, 4, 5, 17), Club.rows(club(30, 17), all = false).map { it.first })
        assertEquals(listOf(1, 2, 3, 4, 5), Club.rows(club(30, 3), all = false).map { it.first })
    }

    @Test
    fun aSmallClubIsShownWhole() {
        assertEquals(6, Club.rows(club(6, 6), all = false).size)
        assertEquals(30, Club.rows(club(30, 17), all = true).size)
    }
}
