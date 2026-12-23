package net.brawlzone.bubble

/*
 * The draft screen as the game draws it since late 2026: our team as three
 * rows down the left (each a big portrait, the player's name, and the
 * brawler that player banned at the row's right end), the enemy team as
 * three cards in a red panel below, their bans under the cards, the brawler
 * grid on the right and the mode/map plate at the top.
 *
 * Measured on a Pixel 10a (2424x1080, the game edge to edge) in Diamond
 * (bans, then a blind pick) and in Mythic (turn by turn). Everything inside
 * the column is in units of the game's height; where the column is, is found.
 *
 * Until 2.5 it was assumed: 2.4 read the draft only where a Pixel 10a held
 * one way round has it. The game leaves a strip free on the left as wide as
 * the phone's camera cut-out, so on a phone with another cut-out, or on the
 * same phone turned the other way, the whole column stands somewhere else,
 * and the reader said "waiting for a draft" all through one. Now [locate]
 * looks for the column's slanted right edge on six bands (three blue rows,
 * three heights of the red panel): they have to agree on one place, which
 * only this screen does. A screen of another shape (a tablet, a foldable)
 * also draws the column smaller; its size then comes from the two long lines
 * it has, where the first row starts and where the red panel does.
 *
 * On top of that come colour anchors (the red panel between the cards, the
 * blue rows past the names) and the card zone having detail. When the game
 * dims the screen for "YOUR BAN!" or "YOUR PICK!" the colours fail on
 * purpose: nothing is read through the banner.
 */
object DraftRows {
    /** Each row's top edge and height. */
    private val ROW_TOP = floatArrayOf(0.113f, 0.305f, 0.497f)
    private const val ROW_H = 0.187f

    /** The portrait box in a row: a square on the face, left of the level badge. */
    private const val FACE_X = 0.2235f
    private const val FACE_DY = 0.066f
    private const val FACE = 0.180f

    /** Our bans: one head at each row's right end, which leans left down the column. */
    private const val ALLY_BAN_X = 0.760f
    private const val ALLY_BAN_LEAN = 0.015f
    private val ALLY_BAN_Y = floatArrayOf(0.185f, 0.373f, 0.561f)
    private const val ALLY_BAN = 0.062f

    /** Enemy cards in the red panel, and their bans under them. */
    private val CARD_X = floatArrayOf(0.280f, 0.469f, 0.657f)
    private const val CARD_Y = 0.827f
    private const val CARD = 0.155f
    private val ENEMY_BAN_X = floatArrayOf(0.273f, 0.464f, 0.649f)
    private const val ENEMY_BAN_Y = 0.931f
    private const val ENEMY_BAN = 0.080f

    /** The plate: mode above, map below, right of the mode icon. */
    private const val PLATE_X0 = 0.955f
    private const val PLATE_X1 = 1.330f
    private const val PLATE_Y0 = 0.010f
    private const val PLATE_SPLIT = 0.058f
    private const val PLATE_Y1 = 0.100f
    /** The plate's right end, and heights just under its text where it is one flat colour. */
    private const val PLATE_RIGHT = 1.306f
    private val PLATE_FLAT = floatArrayOf(0.097f, 0.100f, 0.103f)

    /** The column's right edge, a slanted black line: where it is at [EDGE_Y], and its lean per unit down. */
    private const val EDGE_X = 0.8141f
    private const val EDGE_Y = 0.1325f
    private const val EDGE_LEAN = 0.0677f

    private fun edge(y: Float) = EDGE_X - EDGE_LEAN * (y - EDGE_Y)

    /** Where that edge is clean: the top of each row (over the ban and the pick number), the red panel beside its cards. */
    private class Band(val red: Boolean, val from: Float, val to: Float)

    private val BANDS = arrayOf(
        Band(false, 0.120f, 0.150f), Band(false, 0.318f, 0.336f), Band(false, 0.500f, 0.526f),
        Band(true, 0.702f, 0.742f), Band(true, 0.850f, 0.905f), Band(true, 0.955f, 0.990f),
    )
    private const val LINES = 5

    /** How far the column may stand from where a Pixel 10a has it: no cut-out at all to one twice as wide. */
    private const val MAX_SHIFT = 0.20f

    /** Bands agree when they are this close; recorded drafts are all within 0.002. */
    private const val AGREE = 0.007f

    /** The first row's top line, and from there to the red panel's. */
    private const val FIRST_LINE = 0.1145f
    private const val LINE_SPAN = 0.5795f

    /** Red panel showing between and beside the cards. */
    private val RED_AT = arrayOf(floatArrayOf(0.170f, 0.725f), floatArrayOf(0.376f, 0.850f), floatArrayOf(0.564f, 0.850f))

    /** Blue row past the names. */
    private val BLUE_AT = arrayOf(floatArrayOf(0.680f, 0.270f), floatArrayOf(0.680f, 0.465f), floatArrayOf(0.680f, 0.655f))

    /**
     * The portrait in a row is the brawler's art drawn large and cut by the
     * row. Small crops on the face, as on the cards, match it (Spike 0.97);
     * crops of the whole box take in the row's edges and miss (0.41).
     */
    val ROW_QUERIES = arrayOf(
        DraftCore.Crop(0.60f, 0.65f, 0.65f),
        DraftCore.Crop(0.60f, 0.50f, 0.55f),
        DraftCore.Crop(0.60f, 0.40f, 0.60f),
        DraftCore.Crop(0.75f, 0.55f, 0.60f),
        DraftCore.Crop(0.90f, 0.50f, 0.50f),
    )

    /**
     * Box and thresholds tuned on 8 known portraits (Pixel 10a, Diamond and
     * Mythic): every right one scores 0.80-0.96 and leads the best wrong one
     * by 0.23 or more. A skin the tables do not know reaches about 0.62, an
     * empty seat 0.50: both stay empty.
     */
    const val ROW_MIN_SCORE = 0.78f
    const val ROW_MIN_MARGIN = 0.20f

    /**
     * Bans on this screen: right ones 0.60-0.90 with 0.23 or more to spare
     * (Rico, a blue head on the blue row, is the low one); an empty ban slot
     * 0.45. A lower score than the old screen, a wider margin.
     */
    const val BAN_MIN_SCORE = 0.58f
    const val BAN_MIN_MARGIN = 0.20f

    /** Enemy cards on this screen: Rico measured 0.82-0.89 with 0.35-0.40 to spare; the "?" card up to 0.61. */
    const val CARD_MIN_SCORE = 0.75f
    const val CARD_MIN_MARGIN = 0.25f

    /** How far to the side a nearly sure slot is looked at again (DraftCore.identifyNear), in pixels. */
    fun step(unit: Int): Int = Math.round(unit * 0.0028f).coerceAtLeast(1)

    private fun red(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        return r >= 100 && g <= 45 && b <= 45
    }

    private fun blue(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        return b >= 150 && b >= r + 100 && b >= g + 60
    }

    /** The column's black outline, and the header above it. */
    private fun black(p: Int): Boolean = ((p shr 16) and 0xFF) <= 40 && ((p shr 8) and 0xFF) <= 40 && (p and 0xFF) <= 48

    /** Most of a small patch around (x, y) passes [test]. */
    private fun patch(frame: DraftCore.Image, x: Int, y: Int, r: Int, test: (Int) -> Boolean): Boolean {
        var yes = 0
        var all = 0
        for (yy in (y - r)..(y + r)) for (xx in (x - r)..(x + r)) {
            if (xx < 0 || yy < 0 || xx >= frame.width || yy >= frame.height) continue
            all++
            if (test(frame.pixels[yy * frame.width + xx])) yes++
        }
        return all > 0 && yes * 10 >= all * 8
    }

    /**
     * Where the column is in a frame: [unit] is the height it is drawn for,
     * in pixels, and ([left], [top]) the corner everything is measured from.
     */
    class Place(val unit: Float, val left: Float, val top: Float) {
        fun x(u: Float) = Math.round(left + u * unit)
        fun y(u: Float) = Math.round(top + u * unit)

        /** The same place, give or take a pixel or two: the column does not move during a draft. */
        fun near(o: Place) = kotlin.math.abs(unit - o.unit) <= unit * 0.004f &&
            kotlin.math.abs(left - o.left) <= unit * 0.004f && kotlin.math.abs(top - o.top) <= unit * 0.004f
    }

    /** A place the column could be, and how many bands and lines said so. */
    private class Guess(val place: Place, val bands: Int, val lines: Int)

    /**
     * The column in this frame, or null. The phone's own size first (the game
     * edge to edge, whatever the cut-out), then any size its lines allow; the
     * colours between the cards and past the names have to be there as well.
     */
    fun find(frame: DraftCore.Image): Place? {
        if (frame.width < 64 || frame.height < 64) return null
        val content = DraftLayout.contentRect(frame)
        val h = content.height.toFloat()
        if (h < 64 || content.width < h * 1.05f) return null
        fun sure(g: Guess) = anchors(frame, g.place, RED_AT, ::red) >= 2 && anchors(frame, g.place, BLUE_AT, ::blue) >= 2
        var best = if (content.width < h * 1.2f) null else column(frame, content, h, content.top.toFloat())?.takeIf { it.bands >= 4 && sure(it) }
        if (best != null && best.bands >= 5) return best.place
        for ((unit, top) in lines(frame, content)) {
            if (kotlin.math.abs(unit - h) <= h * 0.012f) continue
            val g = column(frame, content, unit, top) ?: continue
            if (g.bands < 5 || !sure(g)) continue
            if (best == null || g.bands > best.bands || (g.bands == best.bands && g.lines > best.lines)) best = g
        }
        return best?.place
    }

    /**
     * The column's right edge at one size: every band's lines say how far from
     * its usual place they meet panel colour and then black, and the shift most
     * bands agree on is the column's. Two of the blue and two of the red ones
     * at the very least.
     */
    private fun column(frame: DraftCore.Image, content: DraftCore.Rect, unit: Float, top: Float): Guess? {
        val w = frame.width
        val shifts = FloatArray(400)
        val band = IntArray(400)
        var n = 0
        val inside = (unit * 0.012f).toInt().coerceAtLeast(3)
        val outline = (unit * 0.016f).toInt().coerceAtLeast(3)
        val dark = (unit * 0.008f).toInt().coerceAtLeast(3)
        for ((b, at) in BANDS.withIndex()) for (l in 0 until LINES) {
            val v = at.from + (at.to - at.from) * l / (LINES - 1)
            val y = Math.round(top + v * unit)
            if (y < 0 || y >= frame.height) continue
            val row = y * w
            val from = Math.round(content.left + (edge(v) - MAX_SHIFT) * unit).coerceAtLeast(content.left + inside)
            val to = Math.round(content.left + (edge(v) + MAX_SHIFT) * unit).coerceAtMost(content.right - outline - dark - 1)
            var x = from
            while (x < to && n < shifts.size) {
                fun panel(xx: Int): Boolean { val p = frame.pixels[row + xx]; return if (at.red) red(p) else blue(p) }
                if (!panel(x) || panel(x + 1)) { x++; continue }
                // Panel colour up to here,
                var yes = 0
                for (k in 0 until inside) if (panel(x - k)) yes++
                if (yes * 100 < inside * 85) { x++; continue }
                // then black, right away or past the outline of the player's own row.
                var e = x + 1
                while (e <= x + outline && !black(frame.pixels[row + e])) e++
                var blacks = 0
                for (k in 0 until dark) if (black(frame.pixels[row + e + k])) blacks++
                if (e <= x + outline && blacks * 10 >= dark * 8) {
                    shifts[n] = (x - content.left) / unit - edge(v)
                    band[n] = b
                    n++
                }
                x++
            }
        }
        var best: FloatArray? = null
        var bestBands = 0
        for (i in 0 until n) {
            var seen = 0
            var count = 0
            for (j in 0 until n) if (kotlin.math.abs(shifts[j] - shifts[i]) <= AGREE) { seen = seen or (1 shl band[j]); count++ }
            val blues = Integer.bitCount(seen and 0b000111)
            val reds = Integer.bitCount(seen and 0b111000)
            if (blues < 2 || reds < 2) continue
            if (blues + reds > bestBands || (blues + reds == bestBands && count > (best?.size ?: 0))) {
                bestBands = blues + reds
                val same = FloatArray(count)
                var k = 0
                for (j in 0 until n) if (kotlin.math.abs(shifts[j] - shifts[i]) <= AGREE) same[k++] = shifts[j]
                best = same
            }
        }
        val same = best ?: return null
        same.sort()
        val shift = same[same.size / 2].let { if (kotlin.math.abs(it) < 0.003f) 0f else it }
        return Guess(Place(unit, content.left + shift * unit, top), bestBands, same.size)
    }

    /**
     * Sizes the column could be drawn at on a screen of another shape: from
     * where the first row starts under the black header to where the red panel
     * does, both of them lines most of the column wide. Best first.
     */
    private fun lines(frame: DraftCore.Image, content: DraftCore.Rect): List<Pair<Float, Float>> {
        val h = content.height
        val x0 = content.left + h / 20
        val x1 = (content.left + h).coerceAtMost(content.right)
        val step = (h / 100).coerceAtLeast(1)
        val blues = IntArray(h)
        val reds = IntArray(h)
        fun starts(out: IntArray, before: Int, after: Int, test: (Int) -> Boolean) {
            val gap = (h * 0.004f).toInt().coerceAtLeast(1)
            var x = x0
            while (x < x1) {
                var y = before + gap
                while (y < h - after) {
                    fun p(v: Int) = frame.pixels[(content.top + v) * frame.width + x]
                    if (!test(p(y)) || test(p(y - 1))) { y++; continue }
                    var yes = 0
                    for (k in 0 until after) if (test(p(y + k))) yes++
                    var dark = 0
                    for (k in 1..before) if (black(p(y - gap - k))) dark++
                    if (yes * 10 >= after * 9 && dark * 10 >= before * 8) { out[y]++; y += after } else y++
                }
                x += step
            }
        }
        starts(blues, (h * 0.02f).toInt().coerceAtLeast(2), (h * 0.02f).toInt().coerceAtLeast(2)) { blue(it) || cream(it) }
        starts(reds, (h * 0.006f).toInt().coerceAtLeast(2), (h * 0.03f).toInt().coerceAtLeast(2), ::red)
        fun strongest(v: IntArray): List<Pair<Int, Int>> = (1 until h - 1)
            .map { it to v[it - 1] + v[it] + v[it + 1] }
            .filter { it.second >= 8 }
            .sortedByDescending { it.second }
            .take(6)
        val found = ArrayList<Triple<Float, Float, Int>>()
        for ((a, na) in strongest(blues)) for ((b, nb) in strongest(reds)) {
            val unit = (b - a) / LINE_SPAN
            if (unit < 0.55f * h || unit > 1.06f * h) continue
            found += Triple(unit, content.top + a - FIRST_LINE * unit, na + nb)
        }
        return found.sortedByDescending { it.third }.take(8).map { it.first to it.second }
    }

    /** The mode and map plate: how far right of its usual place it is, in units, and its colour. */
    class Plate(val shift: Float, val color: Int?)

    /**
     * The plate hangs off the column on every phone seen so far; its flat
     * strip under the text says so, or says where it is instead. That strip
     * is also the mode's own colour, whatever language the game is in.
     */
    fun plate(frame: DraftCore.Image, at: Place): Plate {
        PLATE_FLAT.toList().mapNotNull { flat(frame, at, it) }.takeIf { it.size >= 2 }?.let { return Plate(0f, it[it.size / 2]) }
        val ends = ArrayList<Pair<Float, Int>>(3)
        val from = at.x(0.80f).coerceAtLeast(0)
        val to = at.x(2.20f).coerceAtMost(frame.width - 1)
        for (v in PLATE_FLAT) {
            val y = at.y(v)
            if (y < 0 || y >= frame.height) continue
            val row = y * frame.width
            var x = from
            var bestLength = 0
            var bestEnd = 0
            while (x < to) {
                val c = frame.pixels[row + x]
                if (!vivid(c)) { x++; continue }
                var e = x
                while (e < to && close(c, frame.pixels[row + e + 1])) e++
                if (e - x > bestLength) { bestLength = e - x; bestEnd = e }
                x = e + 1
            }
            if (bestLength >= at.unit * 0.30f && bestLength <= at.unit * 0.60f) {
                ends += (bestEnd - at.left) / at.unit to frame.pixels[row + bestEnd - bestLength / 2]
            }
        }
        if (ends.size < 2) return Plate(0f, null)
        ends.sortBy { it.first }
        if (ends.last().first - ends.first().first > 0.012f) return Plate(0f, null)
        val (end, color) = ends[ends.size / 2]
        val shift = end - PLATE_RIGHT
        return Plate(if (kotlin.math.abs(shift) < 0.006f) 0f else shift, color)
    }

    /**
     * The plate's colour along one line of its strip, at its usual place: one
     * vivid colour over nearly all of it (a pixel here and there is off in a
     * compressed frame), and another one right after its end.
     */
    private fun flat(frame: DraftCore.Image, at: Place, v: Float): Int? {
        val y = at.y(v)
        val x0 = at.x(PLATE_RIGHT - 0.34f)
        val x1 = at.x(PLATE_RIGHT - 0.012f)
        val past = at.x(PLATE_RIGHT + 0.016f)
        if (y < 0 || y >= frame.height || x0 < 0 || past >= frame.width) return null
        val row = y * frame.width
        // The strip's middle pixel by brightness: a real one of its pixels, never a stray.
        val c = (x0..x1 step 3).map { frame.pixels[row + it] }.sortedBy { ((it shr 16) and 0xFF) * 3 + ((it shr 8) and 0xFF) * 6 + (it and 0xFF) }.let { it[it.size / 2] }
        if (!vivid(c) || close(c, frame.pixels[row + past])) return null
        val same = (x0..x1).count { close(c, frame.pixels[row + it]) }
        return c.takeIf { same >= (x1 - x0 + 1) * 0.92f }
    }

    /** Each mode's plate colour as a hue, measured on drafts and on the matchmaking wheel: 28 degrees apart or more. */
    private val MODE_HUES = mapOf(
        "knockout" to 28f, "bounty" to 192f, "brawlBall" to 230f, "gemGrab" to 270f, "heist" to 300f, "hotZone" to 346f,
    )

    /**
     * The mode by its plate's colour (2.5): the map's name is only read in
     * Latin letters, but the colour says which four or five maps it can be in
     * a game in any language. Null when the colour is nobody's.
     */
    fun modeOf(color: Int?): String? {
        if (color == null) return null
        val r = ((color shr 16) and 0xFF) / 255f
        val g = ((color shr 8) and 0xFF) / 255f
        val b = (color and 0xFF) / 255f
        val top = maxOf(r, g, b)
        val d = top - minOf(r, g, b)
        if (d < 0.2f) return null
        val hue = 60f * when (top) {
            r -> ((g - b) / d + 6f) % 6f
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        }
        val (mode, away) = MODE_HUES.map { (m, h) -> m to kotlin.math.abs(hue - h).let { minOf(it, 360f - it) } }.minBy { it.second }
        return mode.takeIf { away <= 12f }
    }

    /** The backdrop round the brawler grid while bans are made (dark red), and while brawlers are picked (slate blue). */
    private const val BAN_BACK = 0x410E13
    private const val PICK_BACK = 0x2A2F4C

    /**
     * Whether bans are being made now, or picks: the game turns the whole
     * backdrop red for the bans. Null when too little of it is in sight.
     */
    fun banning(frame: DraftCore.Image, at: Place, shift: Float = 0f): Boolean? {
        var ban = 0
        var pick = 0
        fun look(x: Int, y: Int) {
            if (x < 0 || y < 0 || x >= frame.width || y >= frame.height) return
            val c = frame.pixels[y * frame.width + x]
            fun near(o: Int) = kotlin.math.abs(((c shr 16) and 0xFF) - ((o shr 16) and 0xFF)) <= 14 &&
                kotlin.math.abs(((c shr 8) and 0xFF) - ((o shr 8) and 0xFF)) <= 14 &&
                kotlin.math.abs((c and 0xFF) - (o and 0xFF)) <= 14
            if (near(BAN_BACK)) ban++ else if (near(PICK_BACK)) pick++
        }
        // Between the plate and the search, and between the column and the grid.
        for (i in 0 until 8) for (v in floatArrayOf(0.02f, 0.05f, 0.09f)) look(at.x(1.36f + 0.04f * i + shift), at.y(v))
        for (i in 0 until 8) {
            val v = 0.30f + 0.08f * i
            val edge = EDGE_X - EDGE_LEAN * (v - EDGE_Y)
            look(at.x(edge + 0.03f), at.y(v))
            look(at.x(edge + 0.06f), at.y(v))
        }
        return when {
            ban >= 4 && ban >= 3 * pick -> true
            pick >= 4 && pick >= 3 * ban -> false
            else -> null
        }
    }

    private fun vivid(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val top = maxOf(r, g, b)
        return top >= 100 && top - minOf(r, g, b) >= 60
    }

    private fun close(a: Int, b: Int): Boolean =
        kotlin.math.abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)) <= 36 &&
            kotlin.math.abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)) <= 36 &&
            kotlin.math.abs((a and 0xFF) - (b and 0xFF)) <= 36

    /** How many of [spots] show [test]'s colour. */
    private fun anchors(frame: DraftCore.Image, at: Place, spots: Array<FloatArray>, test: (Int) -> Boolean): Int {
        val r = (at.unit * 0.006f).toInt().coerceAtLeast(2)
        return spots.count { patch(frame, at.x(it[0]), at.y(it[1]), r, test) }
    }

    /**
     * The new draft screen, or null when the frame is not one. [last] is where
     * the column was in the frame before (same capture): kept when it has not
     * really moved, so the slots stay on the same pixels, and good enough by
     * itself while a window of ours hides the edge, if every anchor shows.
     */
    fun locate(frame: DraftCore.Image, last: Place? = null): DraftLayout.Located? {
        val found = find(frame)
        val at = when {
            found == null -> last ?: return null
            last != null && last.near(found) -> last
            else -> found
        }
        if (found == null && (anchors(frame, at, RED_AT, ::red) < RED_AT.size || anchors(frame, at, BLUE_AT, ::blue) < BLUE_AT.size)) return null

        fun box(cx: Float, cy: Float, side: Float): DraftCore.Rect {
            val half = side * at.unit / 2f
            val x = at.left + cx * at.unit
            val y = at.top + cy * at.unit
            return DraftCore.Rect(Math.round(x - half), Math.round(y - half), Math.round(x + half), Math.round(y + half))
        }

        val allies = ROW_TOP.map { box(FACE_X, it + FACE_DY, FACE) }
        val enemies = CARD_X.map { box(it, CARD_Y, CARD) }
        val bans = ArrayList<DraftCore.Rect>(6)
        for (i in 0 until 3) bans += box(ALLY_BAN_X - i * ALLY_BAN_LEAN, ALLY_BAN_Y[i], ALLY_BAN)
        for (i in 0 until 3) bans += box(ENEMY_BAN_X[i], ENEMY_BAN_Y, ENEMY_BAN)
        // The row's top and bottom edges: where the game outlines the player's own row.
        val edges = ROW_TOP.map {
            DraftCore.Rect(at.x(0.30f), at.y(it), at.x(0.70f), at.y(it + ROW_H))
        }

        val reasons = ArrayList<String>()
        var textured = 0
        for (rect in allies + enemies) if (DraftCore.detail(frame, rect) >= DraftCore.MIN_DETAIL) textured++
        if (textured < 2) reasons += "card zone is flat ($textured/6 textured)"

        val plate = plate(frame, at)
        fun line(y0: Float, y1: Float) = DraftCore.Rect(at.x(PLATE_X0 + plate.shift), at.y(y0), at.x(PLATE_X1 + plate.shift), at.y(y1))
        val plateMap = line(PLATE_SPLIT, PLATE_Y1)

        return DraftLayout.Located(
            bans = bans,
            allies = allies,
            enemies = enemies,
            allyLabels = edges,
            plateText = line(PLATE_Y0, PLATE_Y1),
            plateMode = line(PLATE_Y0, PLATE_SPLIT),
            plateMap = plateMap,
            content = DraftLayout.contentRect(frame),
            unit = at.unit.toInt(),
            seam = 0,
            plateFound = DraftText.mask(frame, plateMap) != null,
            detected = reasons.isEmpty(),
            confidence = if (reasons.isEmpty()) 1f else 0.8f,
            reasons = reasons,
            rows = true,
            place = at,
            colorMode = modeOf(plate.color),
            banning = banning(frame, at, plate.shift),
        )
    }

    /** The outline glows from yellow to white and back. */
    private fun cream(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        return r >= 200 && g >= 190 && b >= 90 && kotlin.math.abs(r - g) <= 30
    }

    /**
     * The row the game outlines in cream: the player's own. Both its top and
     * bottom edge must be cream, and only one row may be.
     */
    fun selfIndex(frame: DraftCore.Image, at: DraftLayout.Located): Int? {
        if (!at.detected || !at.rows) return null
        val h = at.unit.toFloat()
        var found: Int? = null
        for ((i, row) in at.allyLabels.withIndex()) {
            val inset = (h * 0.0035f).toInt().coerceAtLeast(1)
            val lines = intArrayOf(row.top + inset, row.bottom - inset)
            var ok = true
            for (y in lines) {
                if (y < 0 || y >= frame.height) { ok = false; break }
                var yes = 0
                var all = 0
                // A band a few pixels deep, since the edge is not exactly where it was measured.
                for (dy in -inset..inset) {
                    val yy = (y + dy).coerceIn(0, frame.height - 1)
                    var x = row.left
                    while (x < row.right) {
                        if (x in 0 until frame.width) {
                            all++
                            if (cream(frame.pixels[yy * frame.width + x])) yes++
                        }
                        x += 3
                    }
                }
                // The best line in the band decides; a third of a line is enough under the names' shadows.
                if (all == 0 || yes * 3 < all / (2 * inset + 1)) { ok = false; break }
            }
            if (!ok) continue
            if (found != null) return null
            found = i
        }
        return found
    }

    /** Where a row writes its player's name: under the build, up to the pick number. */
    private const val NAME_X0 = 0.335f
    private const val NAME_X1 = 0.645f
    private const val NAME_Y0 = 0.122f
    private const val NAME_Y1 = 0.181f

    fun nameBox(at: Place, row: Int): DraftCore.Rect =
        DraftCore.Rect(at.x(NAME_X0), at.y(ROW_TOP[row] + NAME_Y0), at.x(NAME_X1), at.y(ROW_TOP[row] + NAME_Y1))

    /**
     * The row with the player's own nickname, [name] as the game's font draws
     * it: for the moments the outline cannot be seen. Only when one row is
     * clearly it; a name in letters the font does not have matches none.
     */
    fun nameIndex(frame: DraftCore.Image, at: DraftLayout.Located, name: DraftText.Shape): Int? {
        val place = at.place ?: return null
        val scores = ROW_TOP.indices.map { i -> DraftText.light(frame, nameBox(place, i))?.let { DraftText.score(it, name) } ?: 0f }
        val best = scores.indices.maxBy { scores[it] }
        val second = scores.filterIndexed { i, _ -> i != best }.max()
        return best.takeIf { scores[it] >= NAME_MIN_SCORE && scores[it] - second >= NAME_MIN_MARGIN }
    }

    private const val NAME_MIN_SCORE = 0.74f
    private const val NAME_MIN_MARGIN = 0.20f

    /**
     * Nobody has chosen in this row: the "?" is drawn in the row's own blues,
     * and every brawler brings black, white or another colour. Looked at below
     * the league badge that can hang over the row's corner.
     */
    fun nobody(frame: DraftCore.Image, r: DraftCore.Rect): Boolean {
        var blues = 0
        var all = 0
        val step = (r.width / 24).coerceAtLeast(1)
        var y = r.top + r.height * 56 / 100
        while (y < r.bottom - r.height / 12) {
            var x = r.left + r.width / 10
            while (x < r.right) {
                if (x in 0 until frame.width && y in 0 until frame.height) {
                    val c = frame.pixels[y * frame.width + x]
                    val b = c and 0xFF
                    all++
                    if (b >= 80 && b >= ((c shr 16) and 0xFF) + 50 && b >= ((c shr 8) and 0xFF) + 40) blues++
                }
                x += step
            }
            y += step
        }
        return all > 0 && blues * 100 >= all * 97
    }
}
