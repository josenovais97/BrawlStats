package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DraftPhaseTest {
    /** Looks half a second apart: b ban, p pick, - cannot tell, e an enemy brawler is in. */
    private fun run(looks: String): List<Boolean?> {
        val phase = DraftPhase()
        return looks.mapIndexed { i, c ->
            phase.see(when (c) { 'b' -> true; 'p' -> false; else -> null }, i * 500L, c == 'e')
        }
    }

    @Test
    fun neverBackToBans() {
        val seen = run("bbbbbbpppppbbbbbb-b")
        assertEquals(true, seen[5])
        assertEquals(false, seen[10])
        assertEquals("picks stay picks", listOf(false), seen.drop(10).distinct())
    }

    @Test
    fun oneOddLookChangesNothing() {
        assertEquals(listOf(true), run("bbbpbbbb-bbb").drop(1).distinct())
    }

    @Test
    fun bansAfterAMomentWithoutThem() {
        val seen = run("ppbbbb")
        assertNull("not told yet", seen[1])
        assertEquals(true, seen.last())
        // Even when it took long enough to pass for picks.
        assertEquals(true, run("ppppppppbbb").last())
    }

    @Test
    fun aRankWithoutBans() = assertEquals(false, run("ppppp").last())

    @Test
    fun anEnemyInMeansPicks() = assertEquals(false, run("bbbebbbb").last())

    @Test
    fun aScreenThatCannotBeTold() = assertEquals(listOf(null, null, null, null, false), run("-----"))
}
