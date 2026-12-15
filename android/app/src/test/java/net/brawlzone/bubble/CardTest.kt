package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 2.0: the card's line, the road of ranks, the calendar and the people met before. */
class CardTest {
    private val hour = 3_600_000L
    private val start = 1_796_083_200_000L

    private fun p(tag: String?, you: Boolean = false, brawler: Int = 1) =
        Battles.Player(brawler, if (you) "Me" else "N$tag", tag, 0, 0, 2, 1, 0, 0, 0, 0, you, false)

    private fun g(h: Long, win: Boolean?, mates: List<String>, foes: List<String>) = Battles.Game(
        t = "t$h", at = start + h * hour, ranked = false, win = win, place = 0, mode = "gemGrab", map = "m",
        seconds = 120, trophies = null, counts = null, mine = listOf(p("ME", true)) + mates.map { p(it) }, foes = foes.map { p(it) },
        bansMine = emptyList(), bansFoes = emptyList(), bansBoth = emptyList(),
    )

    @Test
    fun aDayKeepsItsLastOverall() {
        val days = Rating.withDay(Rating.withDay(Rating.withDay(emptyList(), 100, 70), 101, 72), 101, 74)
        assertEquals(listOf(100L to 70, 101L to 74), days)
    }

    @Test
    fun theChangeIsAgainstAWeekAgo() {
        assertNull(Rating.change(emptyList()))
        assertNull(Rating.change(listOf(100L to 70)))
        // Less than a week of days: against the first one.
        assertEquals(3, Rating.change(listOf(100L to 70, 103L to 73)))
        assertEquals(-2, Rating.change(listOf(90L to 60, 98L to 75, 101L to 80, 106L to 73)))
    }

    @Test
    fun theRoadGoesUpWithElo() {
        assertEquals(0f, ClimbView.place(0), 0.001f)
        assertEquals(ClimbView.LAST.toFloat(), ClimbView.place(Ranks.FLOORS.last() + 900), 0.001f)
        for (i in 0 until ClimbView.LAST) {
            assertEquals(i.toFloat(), ClimbView.place(Ranks.FLOORS[i]), 0.001f)
            val half = (Ranks.FLOORS[i] + Ranks.FLOORS[i + 1]) / 2
            assertTrue(ClimbView.place(half) > i && ClimbView.place(half) < i + 1)
        }
    }

    @Test
    fun theCalendarCountsDecidedGamesByDay() {
        val days = HeatView.days(listOf(g(0, true, emptyList(), emptyList()), g(1, false, emptyList(), emptyList()), g(2, null, emptyList(), emptyList()), g(24 * 5, null, emptyList(), emptyList())))
        // The draw counts for neither side, so the second day has no square of its own.
        assertEquals(1, days.size)
        assertEquals(2, days.values.first().games)
        assertEquals(1, days.values.first().wins)
        assertTrue(days.keys.first() >= LocalDate.of(2026, 11, 30))
    }

    @Test
    fun metBeforeKnowsTheSideAndLeavesOutTheSquad() {
        val old = listOf(
            g(0, true, listOf("A", "B"), listOf("C", "D", "E")),
            g(5, false, listOf("C", "B"), listOf("A", "X", "Y")),
        )
        val now = g(10, true, listOf("A", "F"), listOf("C", "G", "H"))
        val later = g(20, true, listOf("F", "B"), listOf("G", "H", "X"))
        val all = (old + now + later).map { Battles.Match(listOf(it)) }
        val met = Met.of(all, all[2], setOf("ME"))
        assertEquals(listOf("A", "C"), met.map { it.tag })
        val a = met[0]
        assertEquals(1 to 1, a.with.games to a.with.wins)
        assertEquals(1 to 0, a.against.games to a.against.wins)
        val c = met[1]
        assertEquals(1 to 0, c.with.games to c.with.wins)
        assertEquals(1 to 1, c.against.games to c.against.wins)
        // A friend is not news.
        assertEquals(listOf("C"), Met.of(all, all[2], setOf("ME", "A")).map { it.tag })
    }
}
