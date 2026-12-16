package net.brawlzone.bubble

import net.brawlzone.bubble.Levels.Count
import net.brawlzone.bubble.Levels.Played
import net.brawlzone.bubble.Levels.Tier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class LevelsTest {
    private val edgar = 16000043
    private fun at(day: String) = LocalDate.parse(day).atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun games(day: String, wins: Int, losses: Int = 0) =
        List(wins) { Played(at(day) + it, edgar, true, it == 0) } + List(losses) { Played(at(day) + 1000 + it, edgar, false, false) }

    @Test
    fun levelsFollowTheWins() {
        assertEquals(0, Levels.level(0))
        assertEquals(1, Levels.level(1))
        assertEquals(4, Levels.level(7))
        assertEquals(5, Levels.level(8))
        assertEquals(20, Levels.level(180))
        assertEquals(20, Levels.level(209))
        assertEquals(21, Levels.level(210))
        for (l in 1..40) {
            assertEquals(l, Levels.level(Levels.winsFor(l)))
            assertEquals(l - 1, Levels.level(Levels.winsFor(l) - 1))
        }
    }

    @Test
    fun framesChangeAtFiveTenAndFifteen() {
        assertEquals(listOf(Tier.NONE, Tier.BRONZE, Tier.BRONZE, Tier.SILVER, Tier.GOLD, Tier.DIAMOND, Tier.DIAMOND), listOf(0, 1, 4, 5, 10, 15, 44).map { Tier.of(it) })
    }

    @Test
    fun theNextLevelIsSoManyWinsAway() {
        val s = Levels.Standing(edgar, Count(40, 9, 1))
        assertEquals(5, s.level)
        assertEquals(2, s.left)
        assertEquals(1.0 / 3, s.share, 1e-9)
        assertEquals(1, Levels.Standing(edgar, Count(3, 0)).left)
    }

    @Test
    fun aSeasonCountsTheMostOfPhoneAndSiteNeverBoth() {
        val site = mapOf("2026-11-26" to mapOf(edgar to Count(20, 12)))
        val all = Levels.count(emptyMap(), site.keys, games("2026-12-10", 5, 3), site)
        assertEquals(Count(20, 12, 1), Levels.totals(all)[edgar])
    }

    @Test
    fun gamesThePhoneForgotStayCounted() {
        val first = Levels.count(emptyMap(), listOf("2026-11-26"), games("2026-12-10", 5), emptyMap())
        val later = Levels.count(first, listOf("2026-11-26"), emptyList(), emptyMap())
        assertEquals(5, Levels.totals(later)[edgar]!!.wins)
    }

    @Test
    fun aNewSeasonAddsToTheOneBefore() {
        val first = Levels.count(emptyMap(), listOf("2026-11-26"), games("2026-12-10", 5), emptyMap())
        val next = Levels.count(first, listOf("2026-11-26", "2026-12-31"), games("2026-12-10", 5) + games("2027-01-02", 4), emptyMap())
        assertEquals(9, Levels.totals(next)[edgar]!!.wins)
    }

    @Test
    fun anOlderSeasonLearnedOfLaterIsNotCountedTwice() {
        val played = games("2026-11-10", 7) + games("2026-12-10", 5)
        val first = Levels.count(emptyMap(), listOf("2026-11-26"), played, emptyMap())
        assertEquals(12, Levels.totals(first)[edgar]!!.wins)
        val site = mapOf("2026-10-29" to mapOf(edgar to Count(30, 9)))
        val both = Levels.count(first, listOf("2026-10-29", "2026-11-26"), played, site)
        assertEquals(14, Levels.totals(both)[edgar]!!.wins)
        assertTrue(both[""].isNullOrEmpty())
    }

    @Test
    fun mapsHaveStepsOfTheirOwn() {
        assertEquals(5, Levels.Standing(0, Count(12, 6), "Hideout").level)
        assertEquals(10, Levels.Standing(0, Count(30, 18), "Hideout").level)
        assertEquals(15, Levels.Standing(0, Count(80, 40), "Hideout").level)
        assertEquals(21, Levels.Standing(0, Count(200, 95), "Hideout").level)
        assertEquals(7, Levels.Standing(edgar, Count(30, 18)).level)
        for (l in 1..40) assertEquals(l, Levels.MAPS.level(Levels.MAPS.winsFor(l)))
    }

    @Test
    fun mapsAreCountedWeekByWeekAndNeverForgotten() {
        fun on(day: String, map: String, wins: Int) = List(wins) { Played(at(day) + it, map, true, false) }
        val first = on("2026-12-15", "Hideout", 4) + on("2026-12-08", "Hideout", 3)
        assertEquals(setOf("2026-12-14", "2026-12-07"), Levels.weeks(first.map { it.at }))
        val one = Levels.count(emptyMap(), Levels.weeks(first.map { it.at }), first, emptyMap())
        // A week later the phone has only the newest games left.
        val later = on("2026-12-16", "Hideout", 2) + on("2026-12-22", "Hideout", 5) + on("2026-12-22", "Layer Cake", 1)
        val two = Levels.count(one, Levels.weeks(later.map { it.at }), later, emptyMap())
        assertEquals(12, Levels.totals(two)["Hideout"]!!.wins)
        assertEquals(1, Levels.totals(two)["Layer Cake"]!!.wins)
    }
}
