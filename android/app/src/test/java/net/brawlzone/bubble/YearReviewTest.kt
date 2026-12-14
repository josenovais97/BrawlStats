package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class YearReviewTest {
    private val hour = 3_600_000L
    // 2026-12-01 00:00 UTC.
    private val start = 1_796_083_200_000L

    private fun p(brawler: Int, you: Boolean, tag: String? = null, star: Boolean = false) =
        Battles.Player(brawler, if (you) "Me" else "Mate", tag ?: if (you) "#ME" else "#MATE", 0, 0, 2, 1, 0, 0, 0, 0, you, star)

    private fun g(h: Long, win: Boolean, brawler: Int, foe: Int) = Battles.Game(
        t = "t$h", at = start + h * hour, ranked = true, win = win, place = 0, mode = "gemGrab", map = "m",
        seconds = 120, trophies = null, counts = null, mine = listOf(p(brawler, true, star = win), p(3, false)), foes = listOf(p(foe, false, "#F")),
        bansMine = emptyList(), bansFoes = emptyList(), bansBoth = emptyList(),
    )

    @Test
    fun theYearsNumbers() {
        // 24 games over two days: 16 with brawler 1, 8 with brawler 2; foe 50 beats us 6 times of 8.
        val games = (0 until 16).map { g(it.toLong(), it % 4 != 0, 1, 40) } + (0 until 8).map { g(30 + it.toLong(), it >= 6, 2, 50) }
        val y = YearReview.build(games + g(-24 * 400, true, 1, 40), 2026, ZoneOffset.UTC, peakElo = 4200)!!
        assertEquals(24, y.games) // the 2025 game is not counted
        assertEquals(14, y.wins)
        assertEquals(2, y.days)
        assertEquals(listOf(1, 2), y.top.map { it.brawler })
        assertEquals("Mate" to 24, y.mate)
        assertEquals(50, y.nemesis?.first)
        assertEquals(14, y.stars)
        assertEquals(48, y.kills)
        assertEquals(LocalDate.of(2026, 12, 1), java.time.Instant.ofEpochMilli(y.from).atZone(ZoneOffset.UTC).toLocalDate())
    }

    @Test
    fun tooFewGamesNoReview() {
        assertNull(YearReview.build((0 until 5).map { g(it.toLong(), true, 1, 40) }, 2026, ZoneOffset.UTC))
    }

    @Test
    fun outFromDecemberTenthToJanuary() {
        assertNull(YearReview.yearOn(LocalDate.of(2026, 12, 9)))
        assertEquals(2026, YearReview.yearOn(LocalDate.of(2026, 12, 10)))
        assertEquals(2026, YearReview.yearOn(LocalDate.of(2027, 1, 31)))
        assertNull(YearReview.yearOn(LocalDate.of(2027, 2, 1)))
    }

    @Test
    fun theMonthsStory() {
        // 12 games on December 1 and 9 in November (hours before the 1st): only December counts.
        val games = (0 until 12).map { g(it.toLong(), it % 3 != 0, 1, 40) } + (1..9).map { g(-it.toLong(), true, 2, 40) }
        val m = YearReview.build(games, 2026, ZoneOffset.UTC, month = 12)!!
        assertEquals(12, m.games)
        assertEquals(12, m.month)
        assertEquals(listOf(1), m.top.map { it.brawler })
        // Nine November games are too few for its story.
        assertNull(YearReview.build(games, 2026, ZoneOffset.UTC, month = 11))
    }

    @Test
    fun monthOutOnTheFirstTwoWeeksButNotBesideTheYear() {
        assertEquals(java.time.YearMonth.of(2027, 2), YearReview.monthOn(LocalDate.of(2027, 3, 1)))
        assertEquals(java.time.YearMonth.of(2027, 2), YearReview.monthOn(LocalDate.of(2027, 3, 14)))
        assertNull(YearReview.monthOn(LocalDate.of(2027, 3, 15)))
        assertEquals(java.time.YearMonth.of(2026, 11), YearReview.monthOn(LocalDate.of(2026, 12, 9)))
        // The year's review is out: no month beside it.
        assertNull(YearReview.monthOn(LocalDate.of(2026, 12, 10)))
        assertNull(YearReview.monthOn(LocalDate.of(2027, 1, 5)))
    }
}
