package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** The site plays every weekly draft again (src/lib/weekly-draft.ts); these are the five its own test holds. */
class WeeklyTest {
    private val week = "2026-12-14"
    private val base = 16_000_000

    /** Forty brawlers and five maps made of nothing but the hash, as weekly-draft.test.ts makes them. */
    private val data: Outdraft.Data = run {
        val ids = List(40) { base + it }
        val boards = List(5) { m ->
            val pool = ids.sortedBy { Weekly.hash("p|$m|$it") }.take(24)
            Outdraft.Board("mode$m", "Map $m", "Map $m", null, pool, pool.associateWith { (455 + Weekly.hash("r|$m|$it") % 91) / 1000.0 })
        }
        Outdraft.Data(
            "mythic", emptyMap(), emptyMap(), boards, emptyMap(), ids.withIndex().associate { (i, id) -> id to i },
            Array(40) { a -> IntArray(40) { b -> if (a == b) 0 else (Weekly.hash("v|${ids[a]}|${ids[b]}") % 81).toInt() - 40 } },
        )
    }

    @Test
    fun theSameDraftsAndPointsAsOnTheSite() {
        val pinned = listOf(
            Triple(listOf(39, 24, 34), listOf(21, 8, 26), 448),
            Triple(listOf(4, 10, 35), listOf(0, 13, 27), 529),
            Triple(listOf(27, 26, 9), listOf(3, 10, 11), 294),
            Triple(listOf(26, 1, 20), listOf(24, 11, 12), 533),
            Triple(listOf(26, 25, 39), listOf(11, 30, 32), 473),
        )
        for ((map, want) in pinned.withIndex()) {
            val b = data.boards[map]
            val mine = want.first.map { base + it }
            val theirs = Weekly.play(week, data, b, map, b.pool.take(3), mine)
            assertEquals("map $map", want.second, theirs.map { it - base })
            assertEquals("map $map", want.third, Weekly.points(data, b, mine, theirs))
        }
    }

    @Test
    fun aDraftLeftInTheMiddleGoesOnAsItWas() {
        for (map in 0 until 5) {
            val b = data.boards[map]
            val bans = b.pool.take(3)
            val gone = (bans + Weekly.bans(week, b, map)).toMutableSet()
            val mine = ArrayList<Int>()
            var before = Weekly.play(week, data, b, map, bans, mine)
            assertEquals(if (Weekly.youFirst(map)) 0 else 1, before.size)
            while (mine.size < 3) {
                mine += b.pool.first { it !in gone && it !in mine && it !in before }
                val now = Weekly.play(week, data, b, map, bans, mine)
                assertEquals(before, now.take(before.size))
                before = now
            }
            assertEquals(3, before.size)
            assertEquals(6, (mine + before).toSet().size)
            assertTrue((mine + before).none { it in gone })
        }
    }

    @Test
    fun theWeekStartsOnMonday() {
        assertEquals("2026-12-14", Weekly.monday(LocalDate.parse("2026-12-14")))
        assertEquals("2026-12-14", Weekly.monday(LocalDate.parse("2026-12-20")))
        assertEquals("2026-12-21", Weekly.monday(LocalDate.parse("2026-12-21")))
    }
}
