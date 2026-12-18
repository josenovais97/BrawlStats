package net.brawlzone.bubble

import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

/**
 * The draft screen since late 2026 (DraftRows), on captures from a Pixel 10a
 * at the app's capture size (1600 wide), player names scrambled:
 *
 * - draft-rows.jpg: Diamond, Gem Grab on Undermine, blind pick. Our rows
 *   Mortis, Shade and Thunder Frogs (newer than some rosters); our bans Rico, Edgar,
 *   Emz; theirs Emz, Lumi, Edgar; their cards still hidden.
 * - draft-rows-mythic.jpg: Mythic, Knockout on Goldarm Gulch, turn by turn.
 *   Lily, Spike, Brock; their first pick Rico; bans Hank, Edgar, Mico /
 *   Pierce, Pearl, Grom.
 * - draft-rows-prepick.jpg: the ban phase, a teammate's pre-pick (Edgar) in
 *   the first row, our ban so far Edgar.
 *
 * The rule under test is the one the reader ships on: every name it gives
 * is right. A slot it cannot name stays empty.
 */
class DraftRowsTest {
    companion object {
        const val RICO = 16000004
        const val EDGAR = 16000043
        const val EMZ = 16000030
        const val LUMI = 16000091
        const val MORTIS = 16000011
        const val SHADE = 16000086
        const val LILY = 16000081
        const val SPIKE = 16000005
        const val BROCK = 16000003
        const val HANK = 16000069
        const val MICO = 16000075
        const val PIERCE = 16000099
        const val PEARL = 16000072
        const val GROM = 16000048
        const val FROGS = 16000111

        private val MAPS = listOf(
            "Out in the Open", "Flaring Phoenix", "New Horizons", "Belle's Rock", "Goldarm Gulch",
            "Hideout", "Dry Season", "Shooting Star", "Layer Cake",
            "Center Stage", "Sneaky Fields", "Triple Dribble", "Pinball Dreams",
            "Gem Fort", "Hard Rock Mine", "Double Swoosh", "Undermine",
            "Hot Potato", "Bridge Too Far", "Kaboom Canyon", "Safe Zone",
            "Dueling Beetles", "Open Business", "Ring of Fire", "Parallel Plays",
        )

        private lateinit var names: Map<String, DraftText.Shape>

        @BeforeClass
        @JvmStatic
        fun setUp() {
            DraftCoreTest.buildTables()
            // The font the app ships, drawn the way the app draws it.
            val file = listOfNotNull(File("../app/src/main/assets/fonts/LilitaOne-Regular.ttf"), System.getProperty("font")?.let(::File)).first { it.exists() }
            val font = Font.createFont(Font.TRUETYPE_FONT, file).deriveFont(96f)
            val out = HashMap<String, DraftText.Shape>()
            for (name in MAPS) {
                val img = BufferedImage(96 * name.length, 160, BufferedImage.TYPE_INT_RGB)
                val g = img.createGraphics()
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g.font = font
                g.drawString(name, 10, 120)
                g.dispose()
                val px = IntArray(img.width * img.height)
                img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
                DraftText.drawn(FloatArray(px.size) { (px[it] and 0xFF) / 255f }, img.width, img.height)?.let { out[name] = it }
            }
            names = out
        }

        private fun ban(f: DraftCore.Image, at: DraftLayout.Located, i: Int) = DraftCore.identify(
            f, at.bans[i], DraftLayout.BAN_QUERIES, DraftCoreTest.icons(),
            DraftRows.BAN_MIN_SCORE, DraftRows.BAN_MIN_MARGIN, DraftLayout.ICON_N,
        )

        private fun ally(f: DraftCore.Image, at: DraftLayout.Located, i: Int) = DraftCore.identify(
            f, at.allies[i], DraftRows.ROW_QUERIES, DraftCoreTest.portraits(),
            DraftRows.ROW_MIN_SCORE, DraftRows.ROW_MIN_MARGIN,
        )

        private fun enemy(f: DraftCore.Image, at: DraftLayout.Located, i: Int) = DraftCore.identify(
            f, at.enemies[i], DraftLayout.CARD_QUERIES, DraftCoreTest.portraits(),
            DraftRows.CARD_MIN_SCORE, DraftRows.CARD_MIN_MARGIN,
        )
    }

    private fun located(name: String): Pair<DraftCore.Image, DraftLayout.Located> {
        val f = DraftCoreTest.frame(name)
        val at = DraftLayout.locate(f)
        assertTrue("$name: not detected (${at.reasons})", at.detected)
        assertTrue("$name: not read as the current screen", at.rows)
        return f to at
    }

    @Test
    fun theOldScreenIsStillTheOldScreen() {
        val f = DraftCoreTest.frame("draft-picked.jpg")
        val at = DraftLayout.locate(f)
        assertTrue(at.detected)
        assertFalse(at.rows)
    }

    @Test
    fun mythicIsReadWhole() {
        val (f, at) = located("draft-rows-mythic.jpg")
        assertEquals(listOf(HANK, EDGAR, MICO, PIERCE, PEARL, GROM), (0 until 6).map { ban(f, at, it).id })
        assertEquals(listOf(LILY, SPIKE, BROCK), (0 until 3).map { ally(f, at, it).id })
        assertEquals(RICO, enemy(f, at, 0).id)
        // The next card says NEXT over a "?", the last is a "?": nobody yet.
        assertNull(enemy(f, at, 1).id)
        assertNull(enemy(f, at, 2).id)
        assertEquals(1, DraftLayout.selfIndex(f, at))
    }

    @Test
    fun diamondBlindPick() {
        val (f, at) = located("draft-rows.jpg")
        val bans = (0 until 6).map { ban(f, at, it).id }
        // Rico, a blue head on the blue row, is the weakest read: named or left empty, never another.
        assertTrue("first ban ${bans[0]}", bans[0] == RICO || bans[0] == null)
        assertEquals(listOf(EDGAR, EMZ, EMZ, LUMI, EDGAR), bans.drop(1))
        assertEquals(MORTIS, ally(f, at, 0).id)
        assertEquals(SHADE, ally(f, at, 1).id)
        // Thunder Frogs: named when the roster has it and the read is sure, else empty. Never another.
        val third = ally(f, at, 2).id
        assertTrue("third row $third", third == null || third == FROGS)
        for (i in 0 until 3) assertNull("blind pick: card $i", enemy(f, at, i).id)
        assertEquals(1, DraftLayout.selfIndex(f, at))
    }

    @Test
    fun aPrePickDuringTheBans() {
        val (f, at) = located("draft-rows-prepick.jpg")
        assertEquals(EDGAR, ally(f, at, 0).id)
        assertNull(ally(f, at, 1).id)
        assertNull(ally(f, at, 2).id)
        assertEquals(listOf(null, EDGAR, null), (0 until 3).map { ban(f, at, it).id })
        assertEquals(1, DraftLayout.selfIndex(f, at))
    }

    @Test
    fun theMapByItsName() {
        for ((file, map) in listOf("draft-rows.jpg" to "Undermine", "draft-rows-mythic.jpg" to "Goldarm Gulch", "draft-rows-prepick.jpg" to "Undermine")) {
            val (f, at) = located(file)
            val line = DraftText.mask(f, at.plateMap)
            assertTrue("$file: no text on the plate", line != null)
            val m = DraftText.best(line!!, names)
            assertEquals("$file (%.2f/%.2f)".format(m.best, m.margin), map, m.name)
        }
    }

    /** The same screens as a phone with a smaller screen captures them: anything named is right. */
    @Test
    fun smallerCapturesNeverNameWrong() {
        val cases = listOf(
            Triple("draft-rows.jpg", setOf(RICO, EDGAR, EMZ, LUMI, MORTIS, SHADE, FROGS), "Undermine"),
            Triple("draft-rows-mythic.jpg", setOf(HANK, EDGAR, MICO, PIERCE, PEARL, GROM, LILY, SPIKE, BROCK, RICO), "Goldarm Gulch"),
            Triple("draft-rows-prepick.jpg", setOf(EDGAR), "Undermine"),
        )
        for ((file, right, map) in cases) for (h in intArrayOf(640, 680)) {
            val f = scaled(DraftCoreTest.frame(file), h)
            val at = DraftLayout.locate(f)
            if (!at.detected || !at.rows) continue
            val ids = (0 until 6).map { ban(f, at, it).id } + (0 until 3).map { ally(f, at, it).id } + (0 until 3).map { enemy(f, at, it).id }
            val wrong = ids.filterNotNull().filter { it !in right }
            assertTrue("$file at $h: wrong $wrong", wrong.isEmpty())
            DraftText.mask(f, at.plateMap)?.let { line ->
                val m = DraftText.best(line, names)
                assertTrue("$file at $h: map ${m.name}", m.name == null || m.name == map)
            }
        }
    }

    private fun scaled(src: DraftCore.Image, h: Int): DraftCore.Image {
        val img = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_RGB)
        img.setRGB(0, 0, src.width, src.height, src.pixels, 0, src.width)
        val w = Math.round(src.width * h.toFloat() / src.height)
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(img, 0, 0, w, h, null)
        g.dispose()
        val px = IntArray(w * h)
        out.getRGB(0, 0, w, h, px, 0, w)
        return DraftCore.Image(px, w, h)
    }

    @Test
    fun aMapNotInTheListIsNotGuessed() {
        val (f, at) = located("draft-rows-mythic.jpg")
        val m = DraftText.best(DraftText.mask(f, at.plateMap)!!, names - "Goldarm Gulch")
        assertNull("matched %s at %.2f/%.2f".format(m.name, m.best, m.margin), m.name)
    }
}
