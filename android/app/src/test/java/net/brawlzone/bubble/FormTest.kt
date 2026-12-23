package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The form line: the win rate of every ten matches in a row. */
class FormTest {
    @Test
    fun aLineNeedsMatches() {
        assertTrue(Form.line(List(18) { true }).isEmpty())
        assertEquals(10, Form.line(List(19) { true }).size)
    }

    @Test
    fun itEndsWithTheNewestMatches() {
        // Newest first: ten won, after ten lost.
        val line = Form.line(List(10) { true } + List(10) { false })
        assertEquals(0.0, line.first(), 0.0)
        assertEquals(1.0, line.last(), 0.0)
        assertEquals(11, line.size)
    }

    @Test
    fun oldMatchesFallOff() = assertEquals(60, Form.line(List(400) { it % 2 == 0 }).size)
}
