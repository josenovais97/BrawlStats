package net.brawlzone.bubble

/*
 * The draft screen as the game draws it since late 2026: our team as three
 * rows down the left (each a big portrait, the player's name, and the
 * brawler that player banned at the row's right end), the enemy team as
 * three cards in a red panel below, their bans under the cards, the brawler
 * grid on the right and the mode/map plate at the top.
 *
 * Measured on a Pixel 10a (2424x1080, the game edge to edge) in Diamond
 * (bans, then a blind pick) and in Mythic (turn by turn). Everything is in
 * units of the game's height from its left edge: the left column is pinned
 * to the left and scales with height, and the grid takes the rest.
 *
 * Detection is a set of colour anchors (the red enemy panel between the
 * cards, the blue rows past the names) plus the card zone having detail.
 * When the game dims the screen for "YOUR BAN!" or "YOUR PICK!" the anchors
 * fail on purpose: nothing is read through the banner.
 */
object DraftRows {
    /** Each row's top edge and height. */
    private val ROW_TOP = floatArrayOf(0.113f, 0.305f, 0.497f)
    private const val ROW_H = 0.187f

    /** The portrait box in a row: a square on the face, left of the level badge. */
    private const val FACE_X = 0.225f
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

    /** The new draft screen, or null when the frame is not one. */
    fun locate(frame: DraftCore.Image): DraftLayout.Located? {
        if (frame.width < 64 || frame.height < 64) return null
        val content = DraftLayout.contentRect(frame)
        val h = content.height.toFloat()
        if (h < 64 || content.width < h * 1.2f) return null
        val left = content.left.toFloat()
        val top = content.top.toFloat()
        fun px(u: Float) = Math.round(left + u * h)
        fun py(u: Float) = Math.round(top + u * h)
        val r = (h * 0.006f).toInt().coerceAtLeast(2)

        for (a in RED_AT) if (!patch(frame, px(a[0]), py(a[1]), r, ::red)) return null
        for (a in BLUE_AT) if (!patch(frame, px(a[0]), py(a[1]), r, ::blue)) return null

        fun box(cx: Float, cy: Float, side: Float): DraftCore.Rect {
            val half = side * h / 2f
            val x = left + cx * h
            val y = top + cy * h
            return DraftCore.Rect(Math.round(x - half), Math.round(y - half), Math.round(x + half), Math.round(y + half))
        }

        val allies = ROW_TOP.map { box(FACE_X, it + FACE_DY, FACE) }
        val enemies = CARD_X.map { box(it, CARD_Y, CARD) }
        val bans = ArrayList<DraftCore.Rect>(6)
        for (i in 0 until 3) bans += box(ALLY_BAN_X - i * ALLY_BAN_LEAN, ALLY_BAN_Y[i], ALLY_BAN)
        for (i in 0 until 3) bans += box(ENEMY_BAN_X[i], ENEMY_BAN_Y, ENEMY_BAN)
        // The row's top and bottom edges: where the game outlines the player's own row.
        val edges = ROW_TOP.map {
            DraftCore.Rect(px(0.30f), py(it), px(0.70f), py(it + ROW_H))
        }

        val reasons = ArrayList<String>()
        var textured = 0
        for (rect in allies + enemies) if (DraftCore.detail(frame, rect) >= DraftCore.MIN_DETAIL) textured++
        if (textured < 2) reasons += "card zone is flat ($textured/6 textured)"

        val plateText = DraftCore.Rect(px(PLATE_X0), py(PLATE_Y0), px(PLATE_X1), py(PLATE_Y1))
        val plateMode = DraftCore.Rect(px(PLATE_X0), py(PLATE_Y0), px(PLATE_X1), py(PLATE_SPLIT))
        val plateMap = DraftCore.Rect(px(PLATE_X0), py(PLATE_SPLIT), px(PLATE_X1), py(PLATE_Y1))

        return DraftLayout.Located(
            bans = bans,
            allies = allies,
            enemies = enemies,
            allyLabels = edges,
            plateText = plateText,
            plateMode = plateMode,
            plateMap = plateMap,
            content = content,
            unit = h.toInt(),
            seam = 0,
            plateFound = DraftText.mask(frame, plateMap) != null,
            detected = reasons.isEmpty(),
            confidence = if (reasons.isEmpty()) 1f else 0.8f,
            reasons = reasons,
            rows = true,
        )
    }

    private fun cream(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        return r >= 200 && g >= 200 && b in 110..235 && kotlin.math.abs(r - g) <= 30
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
}
