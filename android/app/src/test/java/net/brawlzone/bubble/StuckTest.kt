package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the "Why am I stuck?" report calls a problem, and the draft's score. */
class StuckTest {

    private val base = 16_000_000
    private val hour = 60 * 60 * 1000L

    private fun p(id: Int, you: Boolean = false) = Battles.Player(
        brawler = id, name = null, tag = null, rank = 5, ban = 0, kills = 1, deaths = 1, damage = 1, healing = 0, taken = 0, value = 0, you = you, star = false,
    )

    private fun match(n: Int, win: Boolean, me: Int = 1, map: String = "A", foe: Int = 50 + n, at: Long = n * 2 * hour) = Battles.Match(
        listOf(
            Battles.Game(
                t = "t%04d".format(n), at = at, ranked = true, win = win, place = 0, mode = "knockout", map = map, seconds = 90, trophies = null, counts = null,
                mine = listOf(p(base + me, true)), foes = listOf(p(base + foe)), bansMine = emptyList(), bansFoes = emptyList(), bansBoth = emptyList(),
            ),
        ),
    )

    private fun read(list: List<Battles.Match>) = Stuck.read(list.asReversed(), emptyMap())

    @Test
    fun theBrawlerThatLosesIsNamedWithTheOneThatWins() {
        val r = read((0 until 10).map { match(it, it % 5 != 0) } + (10 until 20).map { match(it, it % 5 == 0, me = 2) })
        val first = r.problems.first()
        assertEquals(Stuck.Kind.BRAWLER, first.kind)
        assertEquals(base + 2, first.id)
        assertEquals(2, first.here.wins)
        assertEquals(10, first.here.games)
        assertEquals(8, first.rest.wins)
        assertEquals(listOf(base + 1), first.better)
    }

    @Test
    fun aMapAndAnEnemyCountToo() {
        val r = read((0 until 12).map { match(it, it % 4 != 0, me = it) } + (12 until 20).map { match(it, it == 12, me = it, map = "B", foe = 9) })
        assertTrue(r.problems.any { it.kind == Stuck.Kind.MAP && it.map == "B" })
        assertTrue(r.problems.any { it.kind == Stuck.Kind.FOE && it.id == base + 9 })
    }

    @Test
    fun fewMatchesOrEvenOnesSayNothing() {
        assertTrue(read((0 until 9).map { match(it, false) }).problems.isEmpty())
        // Losing everywhere the same is no one thing's fault.
        assertTrue(read((0 until 40).map { match(it, it % 2 == 0, me = it / 10, map = "M${it / 10}") }).problems.isEmpty())
    }

    @Test
    fun playingOnAfterTwoLossesIsSeen() {
        // Won, lost, lost, then lost once more in the same sitting; a day between sittings.
        val list = (0 until 8).flatMap { d ->
            (0 until 4).map { i -> match(d * 4 + i, i == 0, me = d * 4 + i, map = "M${d * 4 + i}", at = d * 24 * hour + i * 5 * 60 * 1000L) }
        }
        val tilt = read(list).problems.first { it.kind == Stuck.Kind.TILT }
        assertEquals(8, tilt.here.games)
        assertEquals(0, tilt.here.wins)
    }

    @Test
    fun theDraftScoreIsWhatWasLeftBehind() {
        val worth = mapOf(1 to 0.60, 2 to 0.56, 3 to 0.30)
        assertEquals(100, DraftLog.score(1, worth))
        assertEquals(80, DraftLog.score(2, worth))
        assertEquals(0, DraftLog.score(3, worth))
        assertNull(DraftLog.score(9, worth))
    }
}
