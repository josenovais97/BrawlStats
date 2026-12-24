package net.brawlzone.bubble

import net.brawlzone.bubble.PickWhy.Kind
import net.brawlzone.bubble.PickWhy.Option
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

    @Test
    fun theirsComesSecondWhenItIsCloseToTheBest() {
        val r = PickWhy.choose(list.take(6), list, best = listOf(7), safest = null, limit = 6)
        assertEquals(listOf(1, 7, 2, 3, 4, 5), ids(r))
        assertEquals(Why(Kind.YOURS), why(r, 7))
    }

    @Test
    fun theirsStaysOutWhenItIsFarBehindOrLosing() {
        val far = listOf(Option(1, 0.60)) + list.drop(1)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ids(PickWhy.choose(far.take(6), far, listOf(7), null, 6)))
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ids(PickWhy.choose(list.take(6), list, listOf(8), null, 6)))
    }

    @Test
    fun theNextOfTheirsIsTriedWhenTheFirstIsNotOpen() {
        // 9 is not in the list (banned or taken): 4 is next and already shown, so it moves up.
        val r = PickWhy.choose(list.take(6), list, best = listOf(9, 4), safest = null, limit = 6)
        assertEquals(listOf(1, 4, 2, 3, 5, 6), ids(r))
        assertEquals(Why(Kind.YOURS), why(r, 4))
    }

    @Test
    fun theBestPickBeingTheirsKeepsTheOrderAndItsBetterReason() {
        val first = Option(1, 0.58, map = 0.56, beats = 40, beatsBy = 0.03)
        val l = listOf(first) + list.drop(1)
        val r = PickWhy.choose(l.take(6), l, best = listOf(1), safest = null, limit = 6)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), ids(r))
        assertEquals(Why(Kind.COUNTERS, 40), why(r, 1))
        val plain = listOf(Option(1, 0.58)) + list.drop(1).map { it.copy(map = null) }
        assertEquals(Why(Kind.YOURS), why(PickWhy.choose(plain.take(6), plain, listOf(1), null, 6), 1))
        // Theirs says so before the map does, which most picks could say.
        val r2 = PickWhy.choose(list.take(6), list, listOf(1), null, 6)
        assertEquals(Why(Kind.YOURS), why(r2, 1))
        assertEquals(Why(Kind.MAP), why(r2, 2))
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
        val r = PickWhy.choose(l, l, best = emptyList(), safest = null, limit = 6)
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
        val r = PickWhy.choose(list.take(6), list, best = emptyList(), safest = 2, limit = 6)
        assertEquals(Why(Kind.MAP), why(r, 1))
        assertEquals(Why(Kind.SAFEST), why(r, 2))
        // 52% and up on the map: strong there, said by each.
        assertEquals(Why(Kind.MAP), why(r, 3))
        assertEquals(Why(Kind.MAP), why(r, 4))
        assertNull(why(r, 5))
        assertNull(why(r, 6))
        // No map number worth naming: no map reason.
        val weak = list.map { it.copy(map = 0.50) }
        assertNull(why(PickWhy.choose(weak.take(6), weak, emptyList(), null, 6), 1))
    }

    @Test
    fun aReasonGoesTheMomentItStopsHolding() {
        assertTrue(PickWhy.holds(Why(Kind.COUNTERS, 40), listOf(40, 41), emptyList()))
        // The enemy read as 40 was someone else: no more "Counters" him.
        assertFalse(PickWhy.holds(Why(Kind.COUNTERS, 40), listOf(41), emptyList()))
        assertTrue(PickWhy.holds(Why(Kind.FITS, 50), emptyList(), listOf(50)))
        assertFalse(PickWhy.holds(Why(Kind.FITS, 50), emptyList(), listOf(51)))
        // Safest only while the enemy has picked nobody.
        assertTrue(PickWhy.holds(Why(Kind.SAFEST), emptyList(), listOf(51)))
        assertFalse(PickWhy.holds(Why(Kind.SAFEST), listOf(40), emptyList()))
        assertTrue(PickWhy.holds(Why(Kind.MAP), listOf(40), listOf(50)))
        assertTrue(PickWhy.holds(Why(Kind.YOURS), listOf(40), listOf(50)))
        assertTrue(PickWhy.holds(null, listOf(40), listOf(50)))
    }

    @Test
    fun nothingToShowIsNothing() {
        assertEquals(emptyList<Pair<Option, Why?>>(), PickWhy.choose(emptyList(), list, listOf(1), 1, 6))
    }
}
