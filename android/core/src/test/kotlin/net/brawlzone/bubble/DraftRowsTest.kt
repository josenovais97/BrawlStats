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
            font = Font.createFont(Font.TRUETYPE_FONT, file).deriveFont(96f)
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

        private fun ban(f: DraftCore.Image, at: DraftLayout.Located, i: Int) =
            DraftArt.readBan(f, at.bans[i], DraftCoreTest.banArt, DraftCoreTest.icons(), DraftRows.step(at.unit))

        private fun ally(f: DraftCore.Image, at: DraftLayout.Located, i: Int) =
            DraftArt.readRow(f, at.allies[i], DraftRows.ROW_QUERIES, DraftCoreTest.rowArt, DraftCoreTest.portraits(), DraftRows.step(at.unit))

        private fun enemy(f: DraftCore.Image, at: DraftLayout.Located, i: Int) =
            DraftArt.readCard(f, at.enemies[i], DraftCoreTest.cardArt, DraftCoreTest.portraits(), DraftRows.step(at.unit))

        /** A name as the app draws it to look for it. */
        private fun drawn(name: String): DraftText.Shape = lines(name).let { (ink, w, h) -> DraftText.drawn(ink, w, h)!! }

        private lateinit var font: Font

        private fun lines(name: String, size: Float = 96f): Triple<FloatArray, Int, Int> {
            val img = BufferedImage((size * (name.length + 1)).toInt(), (size * 1.7f).toInt(), BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            g.font = font.deriveFont(size)
            g.drawString(name, 10, (size * 1.25f).toInt())
            g.dispose()
            val px = IntArray(img.width * img.height)
            img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
            return Triple(FloatArray(px.size) { (px[it] and 0xFF) / 255f }, img.width, img.height)
        }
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

    /**
     * The same drafts as other phones show them (2.5). The game leaves a strip
     * free on the left as wide as the camera cut-out, so the whole column
     * stands further left or right, and 2.4, which read fixed places, found no
     * draft on any phone but the one it was measured on. Every shape has to be
     * read like the first, with nobody named wrong.
     */
    @Test
    fun everyPhoneShape() {
        class Shape(val name: String, val cut: Float = 0f, val barX: Float = 0f, val barY: Float = 0f, val tall: Float = 0f)
        val shapes = listOf(
            Shape("the camera on the other side", cut = 0.128f),
            Shape("a small cut-out", cut = 0.045f),
            Shape("a middling cut-out", cut = 0.085f),
            Shape("a wider cut-out", cut = -0.030f),
            Shape("one app shared, with bars", cut = 0.128f, barX = 0.05f, barY = 0.10f),
            Shape("a tablet", cut = 0.128f, tall = 0.11f),
            Shape("a foldable", cut = 0.100f, tall = 0.25f),
        )
        for (shape in shapes) {
            val mythic = shaped("draft-rows-mythic.jpg", shape.cut, shape.barX, shape.barY, shape.tall)
            val at = DraftLayout.locate(mythic)
            assertTrue("${shape.name}: no draft found (${at.reasons})", at.detected && at.rows)
            assertEquals(shape.name, listOf(HANK, EDGAR, MICO, PIERCE, PEARL, GROM), (0 until 6).map { ban(mythic, at, it).id })
            assertEquals(shape.name, listOf(LILY, SPIKE, BROCK), (0 until 3).map { ally(mythic, at, it).id })
            assertEquals(shape.name, listOf(RICO, null, null), (0 until 3).map { enemy(mythic, at, it).id })
            assertEquals(shape.name, 1, DraftLayout.selfIndex(mythic, at))
            assertEquals(shape.name, "Goldarm Gulch", DraftText.best(DraftText.mask(mythic, at.plateMap)!!, names).name)

            for ((file, right) in listOf("draft-rows.jpg" to setOf(RICO, EDGAR, EMZ, LUMI, MORTIS, SHADE, FROGS), "draft-rows-prepick.jpg" to setOf(EDGAR))) {
                val f = shaped(file, shape.cut, shape.barX, shape.barY, shape.tall)
                val there = DraftLayout.locate(f)
                assertTrue("${shape.name}, $file: no draft found", there.detected && there.rows)
                val ids = (0 until 6).map { ban(f, there, it).id } + (0 until 3).map { ally(f, there, it).id } + (0 until 3).map { enemy(f, there, it).id }
                assertTrue("${shape.name}, $file: wrong ${ids.filter { it != null && it !in right }}", ids.all { it == null || it in right })
                assertTrue("${shape.name}, $file: only ${ids.count { it != null }} named", ids.count { it != null } >= if (right.size > 1) 7 else 2)
            }
        }
    }

    /** The plate's colour is the mode, in a game in any language. */
    @Test
    fun theModeByItsColour() {
        assertEquals("gemGrab", located("draft-rows.jpg").second.colorMode)
        assertEquals("knockout", located("draft-rows-mythic.jpg").second.colorMode)
        // Measured on other drafts and on the matchmaking wheel.
        for ((color, mode) in listOf(
            0xFF00CCFD to "bounty", 0xFFCC46CC to "heist", 0xFFD870D8 to "heist", 0xFFDC5070 to "hotZone", 0xFFE06080 to "hotZone",
            0xFF909CDA to "brawlBall", 0xFF8998D3 to "brawlBall", 0xFF753BBD to "gemGrab", 0xFF22AA44 to null, 0xFF3C4048 to null,
        )) assertEquals("%08X".format(color), mode, DraftRows.modeOf(color.toInt()))
    }

    /** Bans or picks, by the colour the game gives the whole backdrop. */
    @Test
    fun bansOrPicks() {
        for ((name, ban) in listOf("draft-rows.jpg" to false, "draft-rows-mythic.jpg" to false, "draft-rows-prepick.jpg" to true)) {
            assertEquals(name, ban, located(name).second.banning)
        }
    }

    /** Where the column was last is kept while it has not moved, and trusted while something hides its edge. */
    @Test
    fun theColumnStaysPut() {
        val f = shaped("draft-rows-mythic.jpg", 0.085f, 0f, 0f, 0f)
        val place = DraftLayout.locate(f).place!!
        assertTrue("the same place object is kept", DraftLayout.locate(f, place).place === place)
        // A window of ours over the column's right edge, all the way down.
        val covered = f.pixels.copyOf()
        for (y in 0 until f.height) for (x in place.x(0.73f)..place.x(0.95f)) covered[y * f.width + x] = 0xFF203060.toInt()
        val hidden = DraftCore.Image(covered, f.width, f.height)
        assertNull("nothing to find it by", DraftRows.locate(hidden))
        assertTrue("known from the frame before", DraftLayout.locate(hidden, place).rows)
        // Another screen altogether is not a draft, wherever the last one was.
        val other = DraftCore.Image(IntArray(f.pixels.size) { 0xFF1E2A44.toInt() }, f.width, f.height)
        assertNull(DraftRows.locate(other, place))
    }

    /** A fixture cut or grown at its left edge, with black bars, or on a squarer screen. */
    private fun shaped(file: String, cut: Float, barX: Float, barY: Float, tall: Float): DraftCore.Image {
        val src = DraftCoreTest.frame(file)
        var img = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_RGB)
        img.setRGB(0, 0, src.width, src.height, src.pixels, 0, src.width)
        val h = src.height
        fun canvas(w: Int, high: Int, draw: (java.awt.Graphics2D) -> Unit): BufferedImage {
            val out = BufferedImage(w, high, BufferedImage.TYPE_INT_RGB)
            val g = out.createGraphics()
            draw(g)
            g.dispose()
            return out
        }
        val c = Math.round(cut * h)
        if (c > 0) img = img.getSubimage(c, 0, img.width - c, h)
        if (c < 0) img = canvas(img.width - c, h) { g ->
            g.drawImage(img, -c, 0, null)
            g.drawImage(img.getSubimage(0, 0, 1, h), 0, 0, -c, h, null)
        }
        if (tall > 0f) {
            val above = Math.round(tall * h * 0.4f)
            val below = Math.round(tall * h * 0.6f)
            img = canvas(img.width, h + above + below) { g ->
                g.drawImage(img.getSubimage(0, 0, img.width, 1), 0, 0, img.width, above, null)
                g.drawImage(img, 0, above, null)
                g.drawImage(img.getSubimage(0, h - 1, img.width, 1), 0, above + h, img.width, below, null)
            }
        }
        if (barX > 0f || barY > 0f) {
            val bx = Math.round(barX * h)
            val by = Math.round(barY * h)
            img = canvas(img.width + 2 * bx, img.height + 2 * by) { g -> g.drawImage(img, bx, by, null) }
        }
        val px = IntArray(img.width * img.height)
        img.getRGB(0, 0, img.width, img.height, px, 0, img.width)
        return DraftCore.Image(px, img.width, img.height)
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

    /** Another language's name for the same map does not make the map unsure; another map's near twin does. */
    @Test
    fun twoNamesOfOneMap() {
        fun shape(tail: Int) = DraftText.shape(FloatArray(200 * 20) { i -> if ((i % 200) / 10 % 2 == 0 && (i % 200) < tail) 1f else 0f }, 200, 20, 10)!!
        val names = mapOf("Mina Rocosa" to shape(200), "Mina Rochosa" to shape(192))
        assertEquals("Mina Rocosa", DraftText.best(shape(200), names) { "Hard Rock Mine" }.name)
        assertEquals(null, DraftText.best(shape(200), names).name)
    }

    /** A row nobody has chosen in is empty, not something unread; one with a brawler never is. */
    @Test
    fun anEmptyRowIsEmpty() {
        val (f, at) = located("draft-rows-prepick.jpg")
        assertEquals(listOf(false, true, true), at.allies.map { DraftRows.nobody(f, it) })
        for (file in listOf("draft-rows.jpg", "draft-rows-mythic.jpg")) {
            val (g, there) = located(file)
            assertTrue(file, there.allies.none { DraftRows.nobody(g, it) })
        }
    }

    /** The player's nickname, in white or in one of the game's name colours, says which row is theirs. */
    @Test
    fun theRowWithThePlayersName() {
        val names = listOf("Bravo Sam", "xKiraOnTop", "Milo77")
        for (color in intArrayOf(0xFFFFFF, 0xFFCE33, 0xF98AC8)) for ((mine, name) in names.withIndex()) {
            val src = DraftCoreTest.frame("draft-rows-mythic.jpg")
            val at = DraftLayout.locate(src)
            val img = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_RGB)
            img.setRGB(0, 0, src.width, src.height, src.pixels, 0, src.width)
            val g = img.createGraphics()
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            for ((i, n) in names.withIndex()) {
                val box = DraftRows.nameBox(at.place!!, i)
                g.color = java.awt.Color(0x1A52F5)
                g.fillRect(box.left, box.top, box.width, box.height)
                g.font = font.deriveFont(at.unit * 0.040f)
                g.color = java.awt.Color(color)
                g.drawString(n, (box.left + box.right) / 2 - g.fontMetrics.stringWidth(n) / 2, box.bottom - box.height / 4)
            }
            g.dispose()
            val px = IntArray(src.width * src.height)
            img.getRGB(0, 0, src.width, src.height, px, 0, src.width)
            val f = DraftCore.Image(px, src.width, src.height)
            assertEquals("$name in %06X".format(color), mine, DraftRows.nameIndex(f, at, drawn(name)))
            assertNull("nobody by that name", DraftRows.nameIndex(f, at, drawn("Someone Else")))
        }
    }
}
