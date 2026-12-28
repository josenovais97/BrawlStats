package net.brawlzone.bubble

import net.brawlzone.bubble.PickWhy.Kind
import net.brawlzone.bubble.PickWhy.Option
import net.brawlzone.bubble.PickWhy.Played
import net.brawlzone.bubble.PickWhy.Record
import net.brawlzone.bubble.PickWhy.Why
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PickWhyTest {
    /** Best first; 7 is seventh but within three points of the best, 8 is losing. */
    private val list = listOf(
        Option(1, 0.58, map = 0.56),
        Option(2, 0.575, map = 0.54),
        Option(3, 0.57, map = 0.53),
        Option(4, 0.565, map = 0.52),
        Option(5, 0.56, map = 0.51),
        Option(6, 0.555, map = 0.50),
        Option(7, 0.552, map = 0.50),
        Option(8, 0.49, map = 0.48),
    )

    private fun ids(r: List<Pair<Option, Why?>>) = r.map { it.first.id }
    private fun why(r: List<Pair<Option, Why?>>, id: Int) = r.first { it.first.id == id }.second
    private fun record(won: Int, of: Int) = Why(Kind.YOURS, count = won, of = of)

    @Test
    fun theirsComesSecondWhenItIsCloseToTheBest() {
        val r = PickWhy.choose(list.take(6), list, mapOf(7 to Record(7, 10)), safest = null, limit = 6)
        assertEquals(listOf(1, 7, 2, 3, 4, 5), ids(r))
        assertEquals(record(7, 10), why(r, 7))
    }

    @Test
    fun theirsStaysOutWhenItIsFarBehindOrLosing() {
        val far = listOf(Option(1, 0.60)) + list.drop(1)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ids(PickWhy.choose(far.take(6), far, mapOf(7 to Record(7, 10)), null, 6)))
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ids(PickWhy.choose(list.take(6), list, mapOf(8 to Record(9, 10)), null, 6)))
    }

    @Test
    fun aRecordSaysNothingUntilItIsLongAndGoodEnough() {
        // Four games, or half of them won: not "good with it".
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ids(PickWhy.choose(list.take(6), list, mapOf(7 to Record(4, 4)), null, 6)))
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ids(PickWhy.choose(list.take(6), list, mapOf(7 to Record(5, 10)), null, 6)))
        assertTrue(PickWhy.good(Record(3, 5)))
        assertFalse(PickWhy.good(Record(2, 5)))
    }

    @Test
    fun theBestRecordIsTriedFirstAndTheNextWhenItIsNotOpen() {
        // 9 is not in the list (banned or taken): 4 is next and already shown, so it moves up.
        val r = PickWhy.choose(list.take(6), list, mapOf(9 to Record(9, 10), 4 to Record(6, 10)), safest = null, limit = 6)
        assertEquals(listOf(1, 4, 2, 3, 5, 6), ids(r))
        assertEquals(record(6, 10), why(r, 4))
        // 21 of 30 is surer than 5 of 5, so it is the one brought in.
        val both = PickWhy.choose(list.take(6), list, mapOf(6 to Record(5, 5), 7 to Record(21, 30)), null, 6)
        assertEquals(listOf(1, 7, 2, 3, 4, 5), ids(both))
    }

    @Test
    fun theBestPickBeingTheirsKeepsTheOrderAndItsBetterReason() {
        val first = Option(1, 0.58, map = 0.56, beats = 40, beatsBy = 0.03)
        val l = listOf(first) + list.drop(1)
        val r = PickWhy.choose(l.take(6), l, mapOf(1 to Record(8, 10)), safest = null, limit = 6)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ids(r))
        assertEquals(Why(Kind.COUNTERS, 40), why(r, 1))
        // Their record before the map, which most picks could say.
        val r2 = PickWhy.choose(list.take(6), list, mapOf(1 to Record(8, 10)), null, 6)
        assertEquals(record(8, 10), why(r2, 1))
        assertEquals(Why(Kind.MAP), why(r2, 2))
    }

    @Test
    fun anyPickTheyWinWithSaysSo() {
        // 2 is the one brought in (it is second already); 3 is theirs too and says so before the map.
        val r = PickWhy.choose(list.take(6), list, mapOf(2 to Record(8, 10), 3 to Record(6, 8)), null, 6)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ids(r))
        assertEquals(record(8, 10), why(r, 2))
        assertEquals(record(6, 8), why(r, 3))
    }

    @Test
    fun aNewReasonComesFirstAndOneSaidIsSaidAgainRatherThanNothing() {
        val l = listOf(
            Option(1, 0.58, map = 0.56, beats = 40, beatsBy = 0.025),
            Option(2, 0.57, map = 0.50, beats = 40, beatsBy = 0.03, fits = 50, fitsBy = 0.021),
            Option(3, 0.56, map = 0.53, beats = 40, beatsBy = 0.04),
            Option(4, 0.555, map = 0.50, beats = 40, beatsBy = 0.05),
            Option(5, 0.55, map = 0.50, fits = 50, fitsBy = 0.019),
        )
        val r = PickWhy.choose(l, l, emptyMap(), safest = null, limit = 6)
        assertEquals(Why(Kind.COUNTERS, 40), why(r, 1))
        // Its counter is said already: its fit is new.
        assertEquals(Why(Kind.FITS, 50), why(r, 2))
        assertEquals(Why(Kind.MAP), why(r, 3))
        // Nothing new to say: it does counter him, so it says so again.
        assertEquals(Why(Kind.COUNTERS, 40), why(r, 4))
        // Under two points and an even map: nothing to name.
        assertNull(why(r, 5))
    }

    @Test
    fun theSafestAndStrongOnTheMap() {
        val r = PickWhy.choose(list.take(6), list, emptyMap(), safest = 2, limit = 6)
        assertEquals(Why(Kind.MAP), why(r, 1))
        assertEquals(Why(Kind.SAFEST), why(r, 2))
        // 52% and up on the map: strong there, said by each.
        assertEquals(Why(Kind.MAP), why(r, 3))
        assertEquals(Why(Kind.MAP), why(r, 4))
        assertNull(why(r, 5))
        assertNull(why(r, 6))
        // No map number worth naming: no map reason.
        val weak = list.map { it.copy(map = 0.50) }
        assertNull(why(PickWhy.choose(weak.take(6), weak, emptyMap(), null, 6), 1))
    }

    @Test
    fun aWordOnTheBrawlerTheyAreAboutToLock() {
        // Near the best: a good pick, and theirs says their record instead.
        assertEquals(Why(Kind.GOOD), PickWhy.check(Option(9, 0.565), 0.58, null))
        assertEquals(record(7, 10), PickWhy.check(Option(9, 0.555), 0.58, Record(7, 10)))
        // Theirs, but far behind here: no record, and the warning if there is one.
        val far = Option(9, 0.53, map = 0.50, losesTo = 40, losesBy = -0.035)
        assertEquals(Why(Kind.COUNTERED, 40), PickWhy.check(far, 0.58, Record(7, 10)))
        // A small matchup is not named; a weak map is.
        assertEquals(Why(Kind.WEAK), PickWhy.check(Option(9, 0.50, map = 0.47, losesTo = 40, losesBy = -0.015), 0.58, null))
        assertNull(PickWhy.check(Option(9, 0.54, map = 0.50), 0.58, null))
        assertNull(PickWhy.check(null, 0.58, Record(7, 10)))
        // Better than all the rest: good.
        assertEquals(Why(Kind.GOOD), PickWhy.check(Option(9, 0.61), 0.58, null))
        // From the phone's own numbers: warnings only, never "Good pick".
        assertNull(PickWhy.warn(Option(9, 0.61, map = 0.55)))
        assertEquals(Why(Kind.WEAK), PickWhy.warn(Option(9, 0.45, map = 0.45)))
        assertEquals(Why(Kind.COUNTERED, 41), PickWhy.warn(Option(9, 0.50, map = 0.45, losesTo = 41, losesBy = -0.03)))
        assertNull(PickWhy.warn(null))
    }

    @Test
    fun theBrawlerThatBeatsThemIsSecondAmongTheBans() {
        val map = listOf(30 to 0.08, 31 to 0.06, 32 to 0.05)
        val against = mapOf(50 to Record(2, 8), 51 to Record(1, 3), 52 to Record(5, 9))
        val r = PickWhy.bans(map, against) { true }
        assertEquals(listOf(30, 50, 31, 32), r.map { it.first })
        // Lost 6 of the 8: said that way round.
        assertEquals(Why(Kind.BEATS_YOU, count = 6, of = 8), r[1].third)
        assertNull(r[1].second)
        assertEquals(0.08, r[0].second!!, 1e-9)
        // Already among the map's bans: it keeps its place and gets the words.
        val there = PickWhy.bans(listOf(30 to 0.08, 50 to 0.06), against) { true }
        assertEquals(listOf(30, 50), there.map { it.first })
        assertEquals(Why(Kind.BEATS_YOU, count = 6, of = 8), there[1].third)
        // Banned or picked already: nothing to add.
        assertEquals(listOf(30, 31, 32), PickWhy.bans(map, against) { it != 50 }.map { it.first })
        // The map has no bans worth showing: theirs alone.
        assertEquals(listOf(50), PickWhy.bans(emptyList(), against) { true }.map { it.first })
        assertEquals(listOf(30, 31, 32), PickWhy.bans(map, emptyMap()) { true }.map { it.first })
    }

    @Test
    fun recordsFromTheirGames() {
        val games = listOf(
            Played(1, listOf(40, 41, 42), won = true),
            Played(1, listOf(40, 43, 44), won = false),
            Played(2, listOf(40, 41, 45), won = true),
            Played(0, listOf(40), won = false),
        )
        val (with, against) = PickWhy.records(games)
        assertEquals(Record(1, 2), with[1])
        assertEquals(Record(1, 1), with[2])
        assertNull(with[0])
        assertEquals(Record(2, 4), against[40])
        assertEquals(Record(2, 2), against[41])
    }

    @Test
    fun aReasonGoesTheMomentItStopsHolding() {
        assertTrue(PickWhy.holds(Why(Kind.COUNTERS, 40), listOf(40, 41), emptyList()))
        // The enemy read as 40 was someone else: no more "Counters" him.
        assertFalse(PickWhy.holds(Why(Kind.COUNTERS, 40), listOf(41), emptyList()))
        assertFalse(PickWhy.holds(Why(Kind.COUNTERED, 40), listOf(41), emptyList()))
        assertTrue(PickWhy.holds(Why(Kind.FITS, 50), emptyList(), listOf(50)))
        assertFalse(PickWhy.holds(Why(Kind.FITS, 50), emptyList(), listOf(51)))
        // Safest only while the enemy has picked nobody.
        assertTrue(PickWhy.holds(Why(Kind.SAFEST), emptyList(), listOf(51)))
        assertFalse(PickWhy.holds(Why(Kind.SAFEST), listOf(40), emptyList()))
        assertTrue(PickWhy.holds(Why(Kind.MAP), listOf(40), listOf(50)))
        assertTrue(PickWhy.holds(record(7, 10), listOf(40), listOf(50)))
        assertTrue(PickWhy.holds(Why(Kind.BEATS_YOU, count = 6, of = 8), listOf(40), listOf(50)))
        assertTrue(PickWhy.holds(null, listOf(40), listOf(50)))
    }

    @Test
    fun nothingToShowIsNothing() {
        assertEquals(emptyList<Pair<Option, Why?>>(), PickWhy.choose(emptyList(), list, mapOf(1 to Record(8, 10)), 1, 6))
    }
}
