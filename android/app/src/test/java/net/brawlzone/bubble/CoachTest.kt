package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which games the coach and the redraft read, and how a game is written for the site. */
class CoachTest {

    private val base = 16_000_000

    private fun p(brawler: Int, you: Boolean = false) = Battles.Player(
        brawler = brawler, name = null, tag = null, rank = 14, ban = 0, kills = 1, deaths = 1, damage = 1, healing = 0, taken = 0, value = 0, you = you, star = false,
    )

    private fun game(mine: List<Int>, foes: List<Int>, bans: List<Int> = emptyList()) = Battles.Game(
        t = "20261216T100000.000Z", at = 1L, ranked = true, win = false, place = 0, mode = "knockout", map = "Belle's Rock", seconds = 90, trophies = null, counts = null,
        mine = mine.mapIndexed { i, b -> p(b, i == 0) }, foes = foes.map { p(it) }, bansMine = bans, bansFoes = emptyList(), bansBoth = emptyList(),
    )

    @Test
    fun shellyIsABrawlerToo() {
        // Her id is the first one, 16000000: until 2.2 every game with her in it was left out.
        val g = game(listOf(base, base + 4, base + 11), listOf(base + 2, base + 60, base + 9), bans = listOf(base, base + 71, 0))
        assertTrue(Coach.can(g))
        assertEquals("Belle's Rock~14~0,4,11~2,60,9~0,71", Coach.line(g))
        assertTrue(Coach.can(game(listOf(base + 1, base + 4, base + 11), listOf(base, base + 60, base + 9))))
    }

    @Test
    fun aPickNobodyKnowsIsNoDraft() {
        assertFalse(Coach.can(game(listOf(base + 1, 0, base + 11), listOf(base + 2, base + 60, base + 9))))
        assertFalse(Coach.can(game(listOf(base + 1, base + 4), listOf(base + 2, base + 60))))
    }

    @Test
    fun theLostPickCardIsForAFreshLossAClearlyBetterPickWouldHaveHelped() {
        val g = game(listOf(base + 1, base + 4, base + 11), listOf(base + 2, base + 60, base + 9)).copy(at = 1_000_000L)
        // A set below Mythic is one game, so the loss stands on its own.
        val m = Battles.Match(listOf(g.copy(mine = g.mine.map { it.copy(rank = 5) })))
        assertEquals(m, LostPick.last(listOf(m), 1_000_000L + 60_000))
        assertEquals(null, LostPick.last(listOf(m), 1_000_000L + LostPick.FRESH_MS + 1))
        val won = Battles.Match(listOf(m.first.copy(at = 2_000_000L, win = true)))
        assertEquals(null, LostPick.last(listOf(m, won), 2_100_000L))
        fun pick(id: Int, chance: Double) = Coach.Pick(id, chance, null, emptyList(), null)
        fun read(vararg better: Coach.Pick) = Coach.Read(44.0, pick(base + 1, 44.0), null, better.toList(), null)
        assertEquals(base + 3, LostPick.better(read(pick(base + 8, 50.0), pick(base + 3, 58.0)))?.id)
        assertEquals(null, LostPick.better(read(pick(base + 8, 46.0))))
        assertEquals(null, LostPick.better(read()))
    }
}
