package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** When the bar may ask which map it is. */
class MapWaitTest {
    private fun board(map: String? = null, bans: List<Int> = emptyList()) = DraftReader.Board(
        draft = 1, bans = bans, allies = emptyList(), mine = null, enemies = emptyList(), mode = "gemGrab", map = map,
        banning = true, maybe = emptySet(), unit = 1080, left = 0, top = 0,
    )

    @Test
    fun `nothing is asked while the game loads`() = assertNull(DraftHelp.mapWait(board(), 0L, 60_000L))

    @Test
    fun `a draft without its map waits ten seconds, counted once`() {
        assertEquals(10_000L, DraftHelp.mapWait(board(bans = listOf(16000004)), 5_000L, 5_000L))
        assertEquals(4_000L, DraftHelp.mapWait(board(bans = listOf(16000004, 16000005)), 5_000L, 11_000L))
        assertEquals(200L, DraftHelp.mapWait(board(bans = listOf(16000004)), 5_000L, 30_000L))
    }

    @Test
    fun `a known map is answered at once`() = assertEquals(200L, DraftHelp.mapWait(board(map = "Undermine"), 0L, 0L))
}
