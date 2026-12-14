package net.brawlzone.bubble

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class MonthlyRingsTest {
    @Test
    fun oneComesEachMonth() {
        assertEquals("glacier" to LocalDate.of(2027, 1, 1), Rings.next(LocalDate.of(2026, 12, 14))?.let { it.first.id to it.second })
        assertEquals("rose", Rings.next(LocalDate.of(2027, 1, 1))?.first?.id)
        assertEquals("jade", Rings.next(LocalDate.of(2027, 2, 28))?.first?.id)
        assertNull(Rings.next(LocalDate.of(2027, 3, 1)))
    }

    @Test
    fun aRingNotOutStillResolves() {
        // Worn by id from a later phone or a restore: it must never vanish.
        assertNotNull(Rings.byId("jade"))
    }
}
