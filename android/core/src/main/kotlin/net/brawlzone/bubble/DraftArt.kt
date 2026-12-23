package net.brawlzone.bubble

/**
 * The reference pictures cut the way the draft screen draws them (2.5).
 *
 * The first tables cut each picture in many sizes, none of them the game's,
 * so a brawler's best match was always a little off: every name was right,
 * but many stood too close to a second one to be shown. On this screen a
 * portrait, a card and a ban are each always drawn at one size, measured on
 * recorded drafts, and only where the face sits differs per brawler.
 *
 * With every brawler of the roster drawn into a draft at that size, the rows
 * named went from 172 to 288 of 336, the bans from 342 to 442 of 448 and the
 * cards from 320 to 336 of 336; with the right one taken out of the tables,
 * none was ever named wrong. The older tables stay as the second look.
 */
object DraftArt {
    private const val ROW_SIDE = 0.61f
    private val ROW_FX = floatArrayOf(0.32f, 0.38f, 0.44f, 0.50f, 0.56f, 0.62f, 0.68f)
    private val ROW_FY = floatArrayOf(0.36f, 0.42f, 0.48f, 0.54f)

    private const val CARD_SIDE = 0.88f
    private val CARD_AT = floatArrayOf(0.44f, 0.50f, 0.56f)

    private val BAN_SIDES = floatArrayOf(0.70f, 0.80f, 0.88f)
    private val BAN_FX = floatArrayOf(0.42f, 0.47f)
    private val BAN_FY = floatArrayOf(0.45f, 0.50f, 0.56f)

    /** The size of row crop these references are cut for. */
    private const val ROW_ZOOM = 0.60f

    val CARD_QUERIES = arrayOf(
        DraftCore.Crop(0.60f, 0.50f, 0.55f),
        DraftCore.Crop(0.60f, 0.54f, 0.59f),
        DraftCore.Crop(0.60f, 0.46f, 0.55f),
        DraftCore.Crop(0.60f, 0.54f, 0.51f),
    )

    fun row(art: DraftCore.Image): List<FloatArray> = DraftCore.variants(art, floatArrayOf(ROW_SIDE), ROW_FX, ROW_FY)

    fun card(art: DraftCore.Image): List<FloatArray> = DraftCore.variants(art, floatArrayOf(CARD_SIDE), CARD_AT, CARD_AT)

    /** A ban's head keeps its proportions on screen; the pictures are not all square. */
    fun ban(art: DraftCore.Image): List<FloatArray> = intArrayOf(DraftLayout.ROW_BLUE, DraftLayout.PANEL_RED).flatMap { bg ->
        DraftCore.variants(square(DraftLayout.over(art, bg), bg), BAN_SIDES, BAN_FX, BAN_FY, DraftLayout.ICON_N)
    }

    private fun square(image: DraftCore.Image, bg: Int): DraftCore.Image {
        if (image.width == image.height) return image
        val n = maxOf(image.width, image.height)
        val out = IntArray(n * n) { bg or (0xFF shl 24) }
        val dx = (n - image.width) / 2
        val dy = (n - image.height) / 2
        for (y in 0 until image.height) System.arraycopy(image.pixels, y * image.width, out, (y + dy) * n + dx, image.width)
        return DraftCore.Image(out, n, n)
    }

    /** A row's portrait; [queries] are the crops of it nothing of ours covers. */
    fun readRow(frame: DraftCore.Image, r: DraftCore.Rect, queries: Array<DraftCore.Crop>, exact: Map<Int, List<FloatArray>>, wide: Map<Int, List<FloatArray>>, step: Int): DraftCore.Match {
        if (DraftRows.nobody(frame, r)) return DraftCore.Match(null, 0f, 0f, DraftCore.Status.EMPTY, reason = "nobody yet")
        val qs = queries.filter { it.zoom == ROW_ZOOM }.toTypedArray()
        return both(
            if (qs.isEmpty() || exact.isEmpty()) null else DraftCore.identifyNear(frame, r, qs, exact, DraftRows.ROW_MIN_SCORE, DraftRows.ROW_MIN_MARGIN, step = step),
        ) { DraftCore.identifyNear(frame, r, queries, wide, DraftRows.ROW_MIN_SCORE, DraftRows.ROW_MIN_MARGIN, step = step) }
    }

    fun readCard(frame: DraftCore.Image, r: DraftCore.Rect, exact: Map<Int, List<FloatArray>>, wide: Map<Int, List<FloatArray>>, step: Int): DraftCore.Match = both(
        if (exact.isEmpty()) null else DraftCore.identifyNear(frame, r, CARD_QUERIES, exact, DraftRows.CARD_MIN_SCORE, DraftRows.CARD_MIN_MARGIN, step = step),
    ) { DraftCore.identifyNear(frame, r, DraftLayout.CARD_QUERIES, wide, DraftRows.CARD_MIN_SCORE, DraftRows.CARD_MIN_MARGIN, step = step) }

    fun readBan(frame: DraftCore.Image, r: DraftCore.Rect, exact: Map<Int, List<FloatArray>>, wide: Map<Int, List<FloatArray>>, step: Int): DraftCore.Match = both(
        if (exact.isEmpty()) null else DraftCore.identifyNear(frame, r, DraftLayout.BAN_QUERIES, exact, DraftRows.BAN_MIN_SCORE, DraftRows.BAN_MIN_MARGIN, DraftLayout.ICON_N, step),
    ) { DraftCore.identifyNear(frame, r, DraftLayout.BAN_QUERIES, wide, DraftRows.BAN_MIN_SCORE, DraftRows.BAN_MIN_MARGIN, DraftLayout.ICON_N, step) }

    /** The exact cut's answer; the wider one's only when that has no name and something is there. */
    private fun both(exact: DraftCore.Match?, wide: () -> DraftCore.Match): DraftCore.Match {
        if (exact != null && exact.status != DraftCore.Status.UNKNOWN) return exact
        val second = wide()
        return if (exact == null || second.status == DraftCore.Status.RECOGNIZED) second else exact
    }

    /** Below this a slot's best guess is nobody in particular: an empty one reaches 0.45. */
    private const val GUESS_SCORE = 0.50f

    /**
     * Who an unnamed slot most looks like: never shown as a name, only kept
     * out of the suggestions, where a banned brawler is worse than a missing one.
     */
    fun guess(m: DraftCore.Match): Int? = m.candidates.firstOrNull()?.takeIf { m.status == DraftCore.Status.UNKNOWN && it.score >= GUESS_SCORE }?.id
}
